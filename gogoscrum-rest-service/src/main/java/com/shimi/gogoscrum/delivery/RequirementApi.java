package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;
import static com.shimi.gogoscrum.delivery.TaskFlow.text;

import com.shimi.gsf.util.SnowflakeIdGenerator;
import java.util.*;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** V3 需求：创建即排期 → 需求设计 → 评审 → 归档设计 → 拆解任务 → 任务全部归档后自动完成。 */
@RestController
@Transactional(isolation = Isolation.READ_COMMITTED)
public class RequirementApi {
  final Delivery d;
  final Access a;
  final TaskFlow f;
  final Notifier n;
  final TaskApi tasks;

  public RequirementApi(Delivery d, Access a, TaskFlow f, Notifier n, TaskApi tasks) {
    this.d = d;
    this.a = a;
    this.f = f;
    this.n = n;
    this.tasks = tasks;
  }

  static final String LIST =
      """
SELECT r.id,r.code seq,CONCAT(p.code,'-',r.code) code,r.name,r.priority,r.source,r.requirement_status status,
r.sprint_id,s.name sprint_name,s.start_date sprint_start,s.end_date sprint_end,s.backlog,r.owner_id,ou.nickname owner_name,
r.review_user_id reviewer_id,ru.nickname reviewer_name,r.design_due,r.due_time,r.design_version,r.design_public,
r.created_by_user_id,cu.nickname creator_name,r.created_time,r.completed_time,r.revision,
(SELECT COUNT(*) FROM issue t WHERE t.requirement_id=r.id AND t.type<>'REQUIREMENT' AND COALESCE(t.sub_status,'')<>'CANCELLED') task_total,
(SELECT COUNT(*) FROM issue t WHERE t.requirement_id=r.id AND t.type<>'REQUIREMENT' AND t.sub_status='ARCHIVED') task_done,
(SELECT COUNT(*) FROM issue t JOIN issue_group g ON g.id=t.issue_group_id WHERE t.requirement_id=r.id AND t.type<>'REQUIREMENT'
  AND g.stage IN ('TODO','DEV') AND t.due_time<NOW()) task_overdue,
((p.design_review_enabled OR r.requirement_status='REVIEWING') AND r.requirement_status IN ('DESIGNING','REVIEWING') AND r.design_due<NOW()) design_overdue
FROM issue r JOIN project p ON p.id=r.project_id JOIN sprint s ON s.id=r.sprint_id
LEFT JOIN user ou ON ou.id=r.owner_id LEFT JOIN user ru ON ru.id=r.review_user_id LEFT JOIN user cu ON cu.id=r.created_by_user_id
""";

  @GetMapping("/projects/{p}/requirements")
  public List<Map<String, Object>> list(
      @PathVariable long p,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) Long sprintId,
      @RequestParam(required = false) String keyword) {
    var w = a.read(p);
    allow(a.seesRequirements(w));
    boolean leadOnly = !(w.admin() || w.pm() || w.product());
    return Access.out(
        d.db.queryForList(
            LIST
                + " WHERE r.project_id=? AND r.type='REQUIREMENT' AND (? IS NULL OR r.requirement_status=?)"
                + " AND (? IS NULL OR r.sprint_id=?) AND (? IS NULL OR LOCATE(?,CONCAT(p.code,'-',r.code,' ',r.name))>0)"
                + (leadOnly ? " AND r.design_version>0" : "")
                + " ORDER BY FIELD(r.requirement_status,'REVIEWING','DESIGNING','DESIGNED','IN_PROGRESS','DONE','CLOSED'),r.code DESC",
            p,
            status,
            status,
            sprintId,
            sprintId,
            keyword,
            keyword));
  }

  public record Input(
      Integer revision,
      String name,
      Long sprintId,
      Long ownerId,
      Long reviewerId,
      Date designDue,
      Date dueTime,
      String priority,
      String source,
      String description,
      Boolean designPublic,
      List<Long> fileIds) {}

  static final Set<String> PRIORITIES = Set.of("CRITICAL", "MAJOR", "NORMAL", "LOW");
  static final Set<String> SOURCES = Set.of("客户沟通", "项目需要", "产品迭代", "其他");

  private boolean reviewEnabled(long p) {
    return d.any("SELECT 1 FROM project WHERE id=? AND design_review_enabled=1", p);
  }

  void validate(long p, Input in, Access.Who w, boolean review) {
    text(in.name(), 500, "需求名称", true);
    require(
        in.sprintId() != null
            && d.any("SELECT 1 FROM sprint WHERE id=? AND project_id=? AND backlog=0", in.sprintId(), p),
        "请选择所属迭代。还没有迭代时，请先到「迭代计划」新建");
    for (var pair : List.of(List.of("需求负责人", in.ownerId() == null ? 0L : in.ownerId()), List.of("评审人", in.reviewerId() == null ? 0L : in.reviewerId()))) {
      if (!review && pair.get(0).equals("评审人")) continue;
      Long u = (Long) pair.get(1);
      require(u != 0L && f.formalMember(p, u), "请选择" + pair.get(0));
      if (w.restricted())
        require(f.hasRole(p, u, "PM") || f.hasRole(p, u, "PRODUCT"), pair.get(0) + "须为项目经理或产品经理");
    }
    if (review) require(in.designDue() != null, "请选择设计截止日期");
    if (review) require(in.dueTime() == null || !in.dueTime().before(in.designDue()), "需求截止不能早于设计截止");
    require(in.priority() == null || PRIORITIES.contains(in.priority()), "请选择优先级");
    require(in.source() == null || SOURCES.contains(in.source()), "请选择需求来源");
    text(in.description(), 60000, "需求描述", false);
  }

  @PostMapping("/projects/{p}/requirements")
  public Map<String, Object> create(@PathVariable long p, @RequestBody Input in) {
    var w = a.formal(p);
    allow(a.createsRequirement(w));
    boolean review = reviewEnabled(p);
    validate(p, in, w, review);
    var files = f.files(p, in.fileIds());
    long id = SnowflakeIdGenerator.nextId(), u = d.uid();
    long seq = num(d.one("SELECT last_issue_seq FROM project WHERE id=? FOR UPDATE", p).get("last_issue_seq")) + 1;
    long group = num(d.one("SELECT id FROM issue_group WHERE project_id=? AND stage='TODO' ORDER BY seq LIMIT 1", p).get("id"));
    d.db.update(
        """
INSERT INTO issue(id,name,code,type,project_id,sprint_id,issue_group_id,owner_id,review_user_id,priority,source,description,
design_due,due_time,design_public,requirement_status,created_by_user_id,updated_by_user_id)
VALUES(?,?,?,'REQUIREMENT',?,?,?,?,?,?,?,?,?,?,?,'DESIGNING',?,?)
""",
        id,
        in.name().trim(),
        seq,
        p,
        in.sprintId(),
        group,
        in.ownerId(),
        review ? in.reviewerId() : null,
        in.priority() == null ? "NORMAL" : in.priority(),
        in.source() == null ? "项目需要" : in.source(),
        in.description(),
        review ? in.designDue() : null,
        review ? in.dueTime() : null,
        Boolean.TRUE.equals(in.designPublic()),
        u,
        u);
    d.db.update("UPDATE project SET last_issue_seq=? WHERE id=?", seq, p);
    for (Long file : files) d.db.update("INSERT IGNORE INTO issue_file(issue_id,file_id) VALUES(?,?)", id, file);
    f.history(id, null, "DESIGNING", "创建需求");
    n.emit("N01", p, "REQUIREMENT", id, "请编写需求设计：" + in.name().trim(), review ? "设计截止 " + in.designDue() : null, List.of(in.ownerId()));
    d.signal(p, "REQUIREMENT", id);
    return detail(id);
  }

  Map<String, Object> load(long id, boolean lock) {
    var r = f.requirement(id, lock);
    var w = a.read(f.project(r));
    allow(a.seesRequirement(w, r));
    return r;
  }

  @GetMapping("/requirements/{id}")
  public Map<String, Object> detail(@PathVariable long id) {
    var raw = load(id, false);
    long p = f.project(raw);
    var w = a.who(p);
    var r = new LinkedHashMap<>(Access.out(d.db.queryForMap(LIST + " WHERE r.id=?", id)));
    r.put("description", raw.get("description"));
    r.put("status_name", TaskFlow.REQ_NAMES.get("" + raw.get("requirement_status")));
    r.put("files", f.fileRows("issue_file", "issue_id", id));
    boolean leadOnly = !(w.admin() || w.pm() || w.product());
    var designs =
        d.db.queryForList(
            "SELECT x.*,au.nickname author_name,vu.nickname reviewer_name FROM requirement_design x"
                + " LEFT JOIN user au ON au.id=x.author_id LEFT JOIN user vu ON vu.id=x.reviewer_id"
                + " WHERE x.requirement_id=?"
                + (leadOnly ? " AND x.state='APPROVED'" : "")
                + " ORDER BY x.version DESC",
            id);
    var list = new ArrayList<Map<String, Object>>();
    for (var x : designs) {
      var m = new LinkedHashMap<>(Access.out(x));
      m.put("files", f.fileRows("requirement_design_file", "design_id", x.get("id")));
      list.add(m);
    }
    r.put("designs", list);
    r.put(
        "tasks",
        Access.out(
            d.db.queryForList(
                """
SELECT t.id,CONCAT(p.code,'-',t.code) code,t.name,t.owner_id,u.nickname owner_name,g.stage,t.sub_status,t.due_time,t.planned_start,
(g.stage IN ('TODO','DEV') AND t.due_time<NOW()) is_overdue,t.design_changed_from,s.name sprint_name
FROM issue t JOIN issue_group g ON g.id=t.issue_group_id JOIN project p ON p.id=t.project_id JOIN sprint s ON s.id=t.sprint_id
LEFT JOIN user u ON u.id=t.owner_id WHERE t.requirement_id=? AND t.type<>'REQUIREMENT' ORDER BY t.code
""",
                id)));
    r.put(
        "history",
        Access.out(
            d.db.queryForList(
                "SELECT h.id,h.old_stage,h.new_stage,h.note,h.created_at,u.nickname actor_name FROM issue_stage_history h"
                    + " LEFT JOIN user u ON u.id=h.actor WHERE h.issue_id=? ORDER BY h.id DESC",
                id)));
    r.put("actions", actions(w, raw));
    return r;
  }

  Map<String, Object> actions(Access.Who w, Map<String, Object> r) {
    String s = "" + r.get("requirement_status");
    boolean edit = a.editsRequirement(w, r), write = a.writesDesign(w, r), review = a.reviewsDesign(w, r);
    var m = new LinkedHashMap<String, Object>();
    m.put("edit", edit && !"CLOSED".equals(s));
    m.put("writeDesign", write && "DESIGNING".equals(s));
    m.put("reviewEnabled", "REVIEWING".equals(s) || reviewEnabled(w.project()));
    m.put("selfReview", is(r.get("owner_id"), w.user()) && is(r.get("review_user_id"), w.user()));
    m.put("review", review && "REVIEWING".equals(s));
    m.put("change", edit && Set.of("DESIGNED", "IN_PROGRESS", "DONE").contains(s));
    m.put("close", w.pm() && !Set.of("DONE", "CLOSED").contains(s));
    m.put("split", (w.pm() || (w.product() && (!w.restricted() || is(r.get("created_by_user_id"), w.user())))) && Set.of("DESIGNED", "IN_PROGRESS", "DONE").contains(s));
    m.put("backlog", d.any("SELECT 1 FROM sprint WHERE id=? AND backlog=1", r.get("sprint_id")));
    return m;
  }

  static boolean is(Object id, long u) {
    return Access.is(id, u);
  }

  @PutMapping("/requirements/{id}")
  public Map<String, Object> update(@PathVariable long id, @RequestBody Input in) {
    var r = load(id, true);
    long p = f.project(r);
    var w = a.formal(p);
    allow(a.editsRequirement(w, r));
    require(!"CLOSED".equals(r.get("requirement_status")), "需求已关闭");
    TaskFlow.revision(r, in.revision());
    boolean review = reviewEnabled(p) || "REVIEWING".equals(r.get("requirement_status"));
    validate(p, in, w, review);
    d.db.update(
        """
UPDATE issue SET name=?,sprint_id=?,owner_id=?,review_user_id=?,design_due=?,due_time=?,priority=?,source=?,description=?,design_public=?,
revision=revision+1,updated_time=NOW(),updated_by_user_id=? WHERE id=?
""",
        in.name().trim(),
        in.sprintId(),
        in.ownerId(),
        review ? in.reviewerId() : r.get("review_user_id"),
        review ? in.designDue() : r.get("design_due"),
        review ? in.dueTime() : r.get("due_time"),
        in.priority() == null ? "NORMAL" : in.priority(),
        in.source() == null ? "项目需要" : in.source(),
        in.description(),
        Boolean.TRUE.equals(in.designPublic()),
        d.uid(),
        id);
    if (!Objects.equals(num0(r.get("owner_id")), in.ownerId()))
      n.emit("N01", p, "REQUIREMENT", id, "请编写需求设计：" + in.name().trim(), null, List.of(in.ownerId()));
    d.signal(p, "REQUIREMENT", id);
    return detail(id);
  }

  static Long num0(Object o) {
    return o == null ? null : num(o);
  }

  public record Design(Integer revision, String content, String changeNote, List<Long> fileIds) {}

  /** 当前在编辑的版本：最新的草稿或被打回的版本之后的新版本。 */
  Map<String, Object> draft(long id, long p, Design in) {
    var last =
        d.db.queryForList("SELECT * FROM requirement_design WHERE requirement_id=? ORDER BY version DESC LIMIT 1 FOR UPDATE", id);
    String content = text(in.content(), 1_000_000, "设计说明", false);
    String note = text(in.changeNote(), 500, "本次修改说明", false);
    var files = f.files(p, in.fileIds());
    long designId;
    int version;
    if (!last.isEmpty() && "DRAFT".equals(last.getFirst().get("state"))) {
      designId = num(last.getFirst().get("id"));
      version = ((Number) last.getFirst().get("version")).intValue();
      d.db.update(
          "UPDATE requirement_design SET content=?,change_note=?,author_id=?,updated_at=NOW(),revision=revision+1 WHERE id=?",
          content == null ? "" : content,
          note,
          d.uid(),
          designId);
      d.db.update("DELETE FROM requirement_design_file WHERE design_id=?", designId);
    } else {
      designId = SnowflakeIdGenerator.nextId();
      version = last.isEmpty() ? 1 : ((Number) last.getFirst().get("version")).intValue() + 1;
      d.db.update(
          "INSERT INTO requirement_design(id,requirement_id,project_id,version,content,change_note,state,author_id) VALUES(?,?,?,?,?,?,'DRAFT',?)",
          designId,
          id,
          p,
          version,
          content == null ? "" : content,
          note,
          d.uid());
    }
    for (Long file : files)
      d.db.update("INSERT IGNORE INTO requirement_design_file(design_id,file_id) VALUES(?,?)", designId, file);
    return Map.of("id", designId, "version", version, "content", content == null ? "" : content, "note", note == null ? "" : note);
  }

  @PutMapping("/requirements/{id}/design")
  public Map<String, Object> save(@PathVariable long id, @RequestBody Design in) {
    var r = load(id, true);
    long p = f.project(r);
    var w = a.formal(p);
    allow(a.writesDesign(w, r));
    require("DESIGNING".equals(r.get("requirement_status")), "当前状态不能编辑设计");
    TaskFlow.revision(r, in.revision());
    draft(id, p, in);
    bump(id);
    return detail(id);
  }

  void bump(long id) {
    d.db.update("UPDATE issue SET revision=revision+1,updated_time=NOW(),updated_by_user_id=? WHERE id=?", d.uid(), id);
  }

  @PostMapping("/requirements/{id}/design/submit")
  public Map<String, Object> submit(@PathVariable long id, @RequestBody Design in) {
    var r = load(id, true);
    long p = f.project(r);
    var w = a.formal(p);
    allow(a.writesDesign(w, r));
    require("DESIGNING".equals(r.get("requirement_status")), "当前状态不能提交设计");
    require(!d.any("SELECT 1 FROM sprint WHERE id=? AND backlog=1", r.get("sprint_id")), "请先为需求选择迭代");
    TaskFlow.revision(r, in.revision());
    var x = draft(id, p, in);
    require(!((String) x.get("content")).replaceAll("<[^>]*>", "").isBlank(), "请填写设计说明");
    int version = (Integer) x.get("version");
    require(version == 1 || !((String) x.get("note")).isBlank(), "从第 2 版起请填写本次修改说明");
    long designId = num(x.get("id"));
    d.db.update("UPDATE requirement_design SET state='SUBMITTED',submitted_at=NOW() WHERE id=?", designId);
    boolean review = reviewEnabled(p);
    if (!review) {
      approveDesign(r, designId, version, null);
      f.history(id, "DESIGNING", "" + d.one("SELECT requirement_status FROM issue WHERE id=?", id).get("requirement_status"),
          "提交第 " + version + " 版设计并直接归档（未开启评审）");
    } else if (is(r.get("review_user_id"), d.uid())) {
      approveDesign(r, designId, version, "自评审通过");
      f.history(id, "DESIGNING", "" + d.one("SELECT requirement_status FROM issue WHERE id=?", id).get("requirement_status"), "提交第 " + version + " 版设计并自评审通过");
    } else {
      require(r.get("review_user_id") != null && r.get("design_due") != null, "项目已开启评审，请先编辑需求并补充评审人和设计截止日期");
      d.db.update("UPDATE issue SET requirement_status='REVIEWING',revision=revision+1,updated_time=NOW() WHERE id=?", id);
      f.history(id, "DESIGNING", "REVIEWING", "提交第 " + version + " 版设计");
      n.emit("N02", p, "REQUIREMENT", id, "需求设计待评审：" + r.get("name"), "第 " + version + " 版", List.of(r.get("review_user_id")));
    }
    d.signal(p, "REQUIREMENT", id);
    return detail(id);
  }

  void approveDesign(Map<String, Object> r, long designId, int version, String note) {
    long id = num(r.get("id")), p = f.project(r);
    int previous = ((Number) r.get("design_version")).intValue();
    d.db.update("UPDATE requirement_design SET state='APPROVED',reviewer_id=?,reviewed_at=IF(? IS NULL,NULL,NOW()),review_note=? WHERE id=?",
        note == null ? null : d.uid(), note, note, designId);
    d.db.update("UPDATE issue SET design_version=?,requirement_status='DESIGNED',revision=revision+1,updated_time=NOW() WHERE id=?", version, id);
    f.refreshRequirement(id);
    var notify = new ArrayList<Object>(n.pms(p));
    notify.add(r.get("owner_id"));
    notify.add(r.get("created_by_user_id"));
    n.emit("N04", p, "REQUIREMENT", id, "需求设计已归档：" + r.get("name"), "第 " + version + " 版，可以拆解任务", notify);
    if (previous > 0) {
      var affected =
          d.db.queryForList(
              "SELECT t.id,t.owner_id,t.created_by_user_id FROM issue t JOIN issue_group g ON g.id=t.issue_group_id"
                  + " WHERE t.requirement_id=? AND t.type<>'REQUIREMENT' AND g.stage<>'DONE'",
              id);
      for (var t : affected) {
        d.db.update("UPDATE issue SET design_changed_from=COALESCE(design_changed_from,?),revision=revision+1 WHERE id=?", previous, t.get("id"));
        n.emit("N14", p, "ISSUE", num(t.get("id")), "所属需求设计已变更（v" + previous + " → v" + version + "）", "请核对任务内容", List.of(t.get("owner_id") == null ? 0L : t.get("owner_id"), t.get("created_by_user_id")));
      }
    }
  }

  public record Verdict(Integer revision, String note) {}

  @PostMapping("/requirements/{id}/design/approve")
  public Map<String, Object> approve(@PathVariable long id, @RequestBody Verdict in) {
    var r = load(id, true);
    long p = f.project(r);
    var w = a.formal(p);
    allow(a.reviewsDesign(w, r));
    require("REVIEWING".equals(r.get("requirement_status")), "需求不在待评审状态");
    TaskFlow.revision(r, in.revision());
    var x = d.one("SELECT id,version FROM requirement_design WHERE requirement_id=? AND state='SUBMITTED' ORDER BY version DESC LIMIT 1 FOR UPDATE", id);
    String note = text(in.note(), 1000, "评审意见", false);
    approveDesign(r, num(x.get("id")), ((Number) x.get("version")).intValue(), note == null ? "评审通过" : note);
    f.history(id, "REVIEWING", "" + d.one("SELECT requirement_status FROM issue WHERE id=?", id).get("requirement_status"), "评审通过第 " + x.get("version") + " 版" + (note == null ? "" : "：" + note));
    d.signal(p, "REQUIREMENT", id);
    return detail(id);
  }

  @PostMapping("/requirements/{id}/design/reject")
  public Map<String, Object> reject(@PathVariable long id, @RequestBody Verdict in) {
    var r = load(id, true);
    long p = f.project(r);
    var w = a.formal(p);
    allow(a.reviewsDesign(w, r));
    require("REVIEWING".equals(r.get("requirement_status")), "需求不在待评审状态");
    TaskFlow.revision(r, in.revision());
    String note = text(in.note(), 1000, "打回原因", true);
    require(note.length() >= 5, "打回原因至少 5 个字");
    var x = d.one("SELECT id,version FROM requirement_design WHERE requirement_id=? AND state='SUBMITTED' ORDER BY version DESC LIMIT 1 FOR UPDATE", id);
    d.db.update("UPDATE requirement_design SET state='REJECTED',reviewer_id=?,reviewed_at=NOW(),review_note=? WHERE id=?", d.uid(), note, x.get("id"));
    d.db.update("UPDATE issue SET requirement_status='DESIGNING',revision=revision+1,updated_time=NOW() WHERE id=?", id);
    f.history(id, "REVIEWING", "DESIGNING", "打回第 " + x.get("version") + " 版：" + note);
    n.emit("N03", p, "REQUIREMENT", id, "需求设计被打回：" + r.get("name"), note, List.of(r.get("owner_id")));
    d.signal(p, "REQUIREMENT", id);
    return detail(id);
  }

  public record Reason(Integer revision, String reason) {}

  @PostMapping("/requirements/{id}/change")
  public Map<String, Object> change(@PathVariable long id, @RequestBody Reason in) {
    var r = load(id, true);
    long p = f.project(r);
    var w = a.formal(p);
    allow(a.editsRequirement(w, r));
    String s = "" + r.get("requirement_status");
    require(Set.of("DESIGNED", "IN_PROGRESS", "DONE").contains(s), "当前状态不能发起需求变更");
    TaskFlow.revision(r, in.revision());
    String reason = text(in.reason(), 500, "变更原因", true);
    var last = d.one("SELECT content,version FROM requirement_design WHERE requirement_id=? AND state='APPROVED' ORDER BY version DESC LIMIT 1", id);
    int version = d.count("SELECT COALESCE(MAX(version),0) FROM requirement_design WHERE requirement_id=?", id) + 1;
    d.db.update(
        "INSERT INTO requirement_design(id,requirement_id,project_id,version,content,change_note,state,author_id) VALUES(?,?,?,?,?,?,'DRAFT',?)",
        SnowflakeIdGenerator.nextId(), id, p, version, last.get("content"), reason, d.uid());
    d.db.update("UPDATE issue SET requirement_status='DESIGNING',completed_time=NULL,revision=revision+1,updated_time=NOW() WHERE id=?", id);
    f.history(id, s, "DESIGNING", "发起需求变更：" + reason);
    n.emit("N01", p, "REQUIREMENT", id, "需求变更，请修改需求设计：" + r.get("name"), reason, List.of(r.get("owner_id")));
    d.signal(p, "REQUIREMENT", id);
    return detail(id);
  }

  @PostMapping("/requirements/{id}/close")
  public Map<String, Object> close(@PathVariable long id, @RequestBody Reason in) {
    var r = load(id, true);
    long p = f.project(r);
    var w = a.formal(p);
    allow(w.pm());
    String s = "" + r.get("requirement_status");
    require(!Set.of("DONE", "CLOSED").contains(s), "需求已完成或已关闭");
    TaskFlow.revision(r, in.revision());
    String reason = text(in.reason(), 500, "关闭原因", true);
    for (long t : d.db.queryForList(
        "SELECT t.id FROM issue t JOIN issue_group g ON g.id=t.issue_group_id WHERE t.requirement_id=? AND t.type<>'REQUIREMENT' AND g.stage<>'DONE'",
        Long.class, id)) {
      var task = f.task(t, true);
      d.db.update("UPDATE issue SET cancel_reason=? WHERE id=?", "需求关闭：" + reason, t);
      f.move(task, "DONE", "CANCELLED", "需求关闭，任务取消：" + reason);
    }
    d.db.update("UPDATE issue SET requirement_status='CLOSED',revision=revision+1,updated_time=NOW() WHERE id=?", id);
    f.history(id, s, "CLOSED", "关闭需求：" + reason);
    d.signal(p, "REQUIREMENT", id);
    return detail(id);
  }

  public record Row(
      String name, Long ownerId, List<Long> collaboratorIds, Date plannedStart, Date dueTime, String criteria, Long teamId, Long sprintId) {}

  public record Batch(List<Row> tasks) {}

  /** 拆解任务：整批原子创建，任一行出错都不创建。 */
  @PostMapping("/requirements/{id}/tasks/batch")
  public Map<String, Object> batch(@PathVariable long id, @RequestBody Batch in) {
    var r = load(id, true);
    long p = f.project(r);
    require(in.tasks() != null && !in.tasks().isEmpty(), "请至少填写一行任务");
    require(in.tasks().size() <= 50, "一次最多拆解 50 项任务");
    int i = 0;
    for (var row : in.tasks()) {
      i++;
      try {
        tasks.create(
            p,
            new TaskApi.TaskInput(
                row.name(), id, row.sprintId() == null ? num(r.get("sprint_id")) : row.sprintId(), row.ownerId(), row.collaboratorIds(),
                row.teamId(), null, row.plannedStart(), row.dueTime(), "NORMAL", null, row.criteria(), null, null, null, "DEVELOPMENT"),
            true);
      } catch (com.shimi.gsf.core.exception.BaseServiceException e) {
        throw new com.shimi.gsf.core.exception.BaseServiceException(
            e.getCode() == null ? "deliveryRule" : e.getCode(), "第 " + i + " 行：" + e.getMessage(), e.getStatus());
      }
    }
    return detail(id);
  }

  @GetMapping("/projects/{p}/label-conflicts")
  public List<Map<String, Object>> labelConflicts(@PathVariable long p) {
    a.read(p);
    return d.db.queryForList(
        """
SELECT i.id,i.type,i.name,CONCAT(pr.code,'-',i.code) code,t.name label FROM issue i
JOIN issue_tag it ON it.issue_id=i.id JOIN tag t ON t.id=it.tag_id AND t.project_id=i.project_id
JOIN project pr ON pr.id=i.project_id
WHERE i.project_id=? AND ((t.name IN ('旧标记·紧急','紧急') AND i.priority<>'CRITICAL')
     OR (t.name IN ('旧标记·阻塞','阻塞') AND NOT EXISTS(SELECT 1 FROM issue_blocker b WHERE b.issue_id=i.id)))
ORDER BY i.code
""",
        p);
  }
}
