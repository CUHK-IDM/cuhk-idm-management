package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;
import static com.shimi.gogoscrum.delivery.TaskFlow.text;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class TaskOutputs {
  private final Delivery d;
  final OutputVisibility visibility;
  TaskOutputs(Delivery d, OutputVisibility visibility) {
    this.d = d;
    this.visibility = visibility;
  }

  public record Input(String title, String url, String kind, JsonNode commit) {
    public Input(String title, String url, String kind) { this(title, url, kind, null); }
  }

  // Only a project-visible note. Never use these fields for attribution or GitHub authorization.
  static String submission(JsonNode note, GitHubClient.Link link) {
    if (note == null) return null;
    require(link != null && note.isObject(), "仅 GitHub 提交链接可附提交概览");
    note.fieldNames().forEachRemaining(k -> require(
        Set.of("message","additions","deletions").contains(k), "提交概览包含不支持的字段"));
    var msg = note.path("message");
    require(msg.isTextual() && !msg.asText().isBlank() && msg.asText().length() <= 500, "请填写 1 至 500 字的提交摘要");
    require(note.has("additions") == note.has("deletions"), "请同时提供新增及删除行数");
    for (String k : List.of("additions", "deletions")) {
      var v = note.path(k);
      require(!note.has(k) || v.isIntegralNumber() && v.canConvertToInt() && v.asInt() >= 0, "行数必须为非负整数");
    }
    return note.toString();
  }

  static String classify(String url, String kind) {
    URI uri;
    try {
      uri = URI.create(url);
    } catch (IllegalArgumentException ex) {
      require(false, "成果地址格式有误");
      throw ex;
    }
    require(uri.getHost() != null && uri.getRawUserInfo() == null
        && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme())),
        "请填写不含登录凭据的 HTTP 或 HTTPS 链接");
    if ("github.com".equalsIgnoreCase(uri.getHost())) {
      String path = uri.getPath();
      if (path.matches("(?i)/[^/]+/[^/]+/commit/[a-f0-9]{7,40}/?")) return "COMMIT";
      if (path.matches("/[^/]+/[^/]+/pull/[0-9]+(/.*)?")) return "PR";
      if (path.matches("/[^/]+/[^/]+/?")) return "REPO";
    }
    if (kind == null || kind.isBlank()) return "OTHER";
    require(Set.of("DEMO","DESIGN","DOC","OTHER").contains(kind), "成果类型有误");
    return kind;
  }

  // 调用方已锁定任务行。同一任务的同一地址只能登记一次，提测时可多次引用。
  private long add(long p, long task, Long progress, Input in, boolean legacy) {
    require(in != null, "请填写成果");
    String url = text(in.url(), 500, "成果链接", true);
    String title = text(in.title(), 120, "成果名称", false);
    String kind = legacy && !url.contains(":") ? "LEGACY" : classify(url, in.kind());
    var commit = GitHubClient.parse(url);
    String submitted = submission(in.commit(), commit);
    if (commit != null) {
      var ids = d.db.queryForList("""
          SELECT o.id FROM task_output o LEFT JOIN issue_progress x ON x.id=o.progress_id
          WHERE o.project_id=? AND o.issue_id=? AND o.github_repo=? AND x.withdrawn_at IS NULL
            AND (o.github_ref=? OR LEFT(o.github_ref,LENGTH(?))=? OR LEFT(?,LENGTH(o.github_ref))=o.github_ref)
          """,Long.class,p,task,commit.repo(),commit.ref(),commit.ref(),commit.ref(),commit.ref());
      if (!ids.isEmpty()) {
        require(progress == null && ids.size()==1,"提交已登记或短 SHA 不唯一，请在提测时直接勾选");
        return ids.getFirst();
      }
    }
    var existing = d.db.queryForList(
        "SELECT o.id FROM task_output o LEFT JOIN issue_progress x ON x.id=o.progress_id"
        + " WHERE o.project_id=? AND o.issue_id=? AND o.url=? AND x.withdrawn_at IS NULL",
        Long.class, p, task, url);
    if (!existing.isEmpty()) {
      require(progress == null, "该成果已登记，请在提测时直接勾选");
      return existing.getFirst();
    }
    d.db.update("""
        INSERT INTO task_output(project_id,issue_id,progress_id,author_id,kind,title,url,github_repo,github_ref,submitted_commit)
        VALUES(?,?,?,?,?,?,?,?,?,?)
        """, p,task,progress,d.uid(),kind,title,url,
        commit == null ? null : commit.repo(), commit == null ? null : commit.ref(), submitted);
    return d.db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
  }

  void progress(long p, long task, long pid, List<Input> inputs) {
    if (inputs == null) return;
    require(inputs.size() <= 10, "每次最多 10 项成果");
    for (var in : inputs) add(p,task,pid,in,false);
  }

  Map<Long,String> select(long p, long task, List<Long> selected, List<Input> inputs, List<String> legacy) {
    var ids = new ArrayList<Long>();
    if (selected != null) ids.addAll(selected);
    int total = ids.size() + (inputs == null ? 0 : inputs.size()) + (legacy == null ? 0 : legacy.size());
    require(total <= 10, "成果链接最多 10 条");
    if (inputs != null) for (var in : inputs) ids.add(add(p,task,null,in,false));
    if (legacy != null) for (String l : legacy)
      if (l != null && !l.isBlank()) ids.add(add(p,task,null,new Input(null,l,null),true));
    var links = new LinkedHashMap<Long,String>();
    for (Long id : ids) {
      var row = d.one("SELECT o.url FROM task_output o LEFT JOIN issue_progress x ON x.id=o.progress_id"
          + " WHERE o.id=? AND o.project_id=? AND o.issue_id=? AND x.withdrawn_at IS NULL", id,p,task);
      require(links.put(id, row.get("url").toString()) == null, "请勿重复选择成果");
    }
    return links;
  }

  List<Map<String,Object>> rows(long p, Long task) {
    String sql = """
        SELECT o.*,u.nickname author_name,i.name task_name,CONCAT(p.code,'-',i.code) task_code,
          i.sprint_id,s.name sprint_name,m.name milestone_name,x.milestone_id,r.round_no,r.conclusion
        FROM task_output o JOIN issue i ON i.id=o.issue_id AND i.project_id=o.project_id
        JOIN project p ON p.id=o.project_id
        LEFT JOIN user u ON u.id=o.author_id LEFT JOIN sprint s ON s.id=i.sprint_id
        LEFT JOIN issue_progress x ON x.id=o.progress_id
        LEFT JOIN issue_milestone m ON m.id=x.milestone_id AND m.issue_id=i.id
        LEFT JOIN issue_test_round r ON r.id=(SELECT rr.id FROM round_output ro JOIN issue_test_round rr
          ON rr.id=ro.round_id WHERE ro.output_id=o.id ORDER BY rr.round_no DESC LIMIT 1)
        WHERE o.project_id=? AND x.withdrawn_at IS NULL
        """;
    return visibility.filter(p,Access.out(d.db.queryForList(sql + (task == null ? " AND i.type<>'REQUIREMENT' AND COALESCE(i.sub_status,'')<>'CANCELLED'" : " AND o.issue_id=?")
        + " ORDER BY o.created_at DESC,o.id DESC", task == null ? new Object[]{p} : new Object[]{p,task})));
  }
}
