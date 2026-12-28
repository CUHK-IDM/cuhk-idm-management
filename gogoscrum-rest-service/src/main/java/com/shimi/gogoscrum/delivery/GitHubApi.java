package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;
import static com.shimi.gogoscrum.delivery.GitHubClient.*;

import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/projects/{p}/github")
public class GitHubApi {
  private final Delivery d;
  private final Access a;
  private final GitHubClient github;
  private final TransactionTemplate tx;

  public GitHubApi(Delivery d, Access a, GitHubClient github, TransactionTemplate tx) {
    this.d = d;
    this.a = a;
    this.github = github;
    this.tx = tx;
  }

  private void manager(long p) {
    allow(a.managesMembers(a.read(p)));
  }

  @GetMapping("/repositories")
  public List<Map<String,Object>> bindings(@PathVariable long p) {
    manager(p);
    return Access.out(d.db.queryForList("""
        SELECT b.id,b.repo,b.is_private,b.installation_id>0 app,b.created_at,f.branch,
          f.revision,f.polling,f.last_event,f.last_poll,f.last_error
        FROM github_repository_binding b LEFT JOIN github_feed f ON f.binding_id=b.id WHERE b.project_id=? ORDER BY b.repo
        """,p));
  }

  public record Input(String repository) {}

  static String repository(String raw) {
    String name = Objects.toString(raw, "").trim().toLowerCase(Locale.ROOT)
        .replaceFirst("^https://github[.]com/", "").replaceFirst("/$", "").replaceFirst("[.]git$", "");
    require(valid(name), "请填写 owner/repo、GitHub 仓库主页或 HTTPS 克隆地址");
    return name;
  }

  @GetMapping("/repository-references")
  public List<String> references(@PathVariable long p) {
    manager(p);
    return d.db.queryForList("SELECT repo FROM project_repository_reference WHERE project_id=? ORDER BY repo", String.class, p);
  }

  // An explicit address-only registration never grants collection or commit visibility.
  @Transactional
  @PostMapping("/repository-references")
  public void register(@PathVariable long p, @RequestBody Input input) {
    manager(p);
    String name = repository(input.repository());
    d.one("SELECT id FROM project WHERE id=? FOR UPDATE", p);
    require(!d.any("SELECT 1 FROM github_repository_binding WHERE project_id=? AND repo=?", p, name), "此项目已关联该仓库");
    require(d.db.update("INSERT IGNORE INTO project_repository_reference(project_id,repo,created_by) VALUES(?,?,?)",
        p, name, d.uid()) == 1, "此项目已登记该仓库");
    d.log("GITHUB_REGISTER", p);
    d.signal(p, "GITHUB", p);
  }

  @Transactional
  @DeleteMapping("/repository-references")
  public void removeReference(@PathVariable long p, @RequestParam String repository) {
    manager(p);
    require(d.db.update("DELETE FROM project_repository_reference WHERE project_id=? AND repo=?",
        p, repository(repository)) == 1, "未找到待授权地址");
    d.log("GITHUB_UNREGISTER", p);
    d.signal(p, "GITHUB", p);
  }

  @PostMapping("/repositories")
  public void bind(@PathVariable long p, @RequestBody Input input) {
    manager(p);
    String name = repository(input.repository());
    require(!d.any("SELECT 1 FROM github_repository_binding WHERE project_id=? AND repo=?",p,name),
        "此项目已关联该仓库");
    Repo repo;
    try {
      repo = github.inspect(p,name);
    } catch (Failure ex) {
      require(false,switch (ex.state) {
        case "LIMIT" -> "GitHub 请求达到限额，请在 "+ex.delay+" 秒后重试";
        case "UNAVAILABLE" -> "暂时无法连接 GitHub，请检查网络和代理";
        default -> "无法核实仓库。私有仓库可先登记地址，再配置 GitHub App 安装范围和只读授权";
      });
      return;
    }
    try {
      tx.executeWithoutResult(status -> {
        manager(p);
        d.one("SELECT id FROM project WHERE id=? FOR UPDATE", p);
        d.db.update("DELETE FROM project_repository_reference WHERE project_id=? AND repo=?", p, name);
        d.db.update("""
            INSERT INTO github_repository_binding(project_id,repo,repository_id,installation_id,is_private,created_by)
            VALUES(?,?,?,?,?,?)
            """,p,name,repo.id(),repo.installation(),repo.restricted(),d.uid());
        // Older links can include a diff anchor, a trailing slash or query parameters.
        for (var output : d.db.queryForList("""
            SELECT id,url FROM task_output WHERE project_id=? AND github_ref IS NULL
              AND (kind='COMMIT' OR kind='LEGACY') AND LOWER(url) LIKE '%github.com/%/commit/%'
            """,p)) {
          var link = GitHubClient.parse(output.get("url").toString());
          if (link != null && name.equals(link.repo()))
            d.db.update("UPDATE task_output SET github_repo=?,github_ref=? WHERE project_id=? AND id=?",
                name,link.ref(),p,output.get("id"));
        }
        d.log("GITHUB_BIND",p);
        d.signal(p,"GITHUB",p);
      });
    } catch (DuplicateKeyException ex) {
      require(false,"此项目已关联该仓库");
    }
  }

  @Transactional
  @DeleteMapping("/repositories/{id}")
  public void unbind(@PathVariable long p,@PathVariable long id) {
    manager(p);
    require(d.db.update("DELETE FROM github_repository_binding WHERE project_id=? AND id=?",p,id)==1,
        "项目未关联该仓库");
    d.log("GITHUB_UNBIND",p);
    d.signal(p,"GITHUB",p);
  }

  @Transactional
  @PostMapping("/repositories/{id}/retry")
  public void retry(@PathVariable long p,@PathVariable long id) {
    manager(p);
    d.db.update("""
        UPDATE github_commit_lookup l JOIN github_repository_binding b ON b.id=l.binding_id
        SET l.attempts=0,l.retry_at=NOW(),l.state='PENDING'
        WHERE b.project_id=? AND b.id=? AND l.state NOT IN ('READY','PENDING','LIMIT')
        """,p,id);
    d.signal(p,"GITHUB",p);
  }

  // Separate endpoint so GitHub outages cannot delay viewing a task or submitting a test round.
  @GetMapping("/commits")
  public Map<String,Object> commits(@PathVariable long p,@RequestParam(required=false) Long task)
      throws java.io.IOException {
    var viewer = task == null ? a.readOutputs(p) : a.read(p);
    var rows = d.db.queryForList("""
        SELECT b.*,o.id output_id,l.state,l.retry_at,
               TIMESTAMPDIFF(SECOND,NOW(),l.retry_at) retry_seconds,c.metadata
        """ + GitHubCommits.JOIN + """
        LEFT JOIN github_commit_cache c ON c.binding_id=b.id AND c.sha=l.sha
        WHERE b.project_id=? AND x.withdrawn_at IS NULL
        """ + (task == null ? "" : " AND o.issue_id=?"),
        task == null ? new Object[]{p} : new Object[]{p,task});
    var data = new LinkedHashMap<String,Object>();
    var checked = new HashMap<Long,Map<String,Object>>();
    for (var row : rows) {
      String key = row.get("output_id").toString();
      String state = Objects.toString(row.get("state"),"PENDING");
      long binding = num(row.get("id"));
      if (GitHubCommits.repo(row).restricted() || "READY".equals(state)) {
        var error = checked.computeIfAbsent(binding, id -> {
          try {
            github.authorize(GitHubCommits.repo(row),viewer.user());
            return Map.of();
          } catch (Failure ex) {
            return Map.of("state",ex.state,"retry",true,"retryAfter",Math.max(30,ex.delay));
          }
        });
        if (!error.isEmpty()) {
          data.put(key,error);
          continue;
        }
      }
      if ("READY".equals(state) && row.get("metadata") != null) {
        data.put(key,Map.of("state",state,"commit",TaskApi.JSON.readTree(row.get("metadata").toString())));
      } else {
        long seconds = row.get("retry_seconds") == null ? 0 : num(row.get("retry_seconds"));
        data.put(key,Map.of("state",state,"retry",true,
            "retryAfter","PENDING".equals(state) ? 3 : Math.max(3,seconds)));
      }
    }
    // Revocation during a GitHub call takes precedence over the snapshot above.
    if (!data.isEmpty()) {
      if (task == null) a.readOutputs(p); else a.read(p);
      var active = d.db.queryForList("SELECT id FROM github_repository_binding WHERE project_id=?",Long.class,p);
      for (var row : rows)
        if (!active.contains(num(row.get("id")))) data.remove(row.get("output_id").toString());
    }
    return data;
  }
}
