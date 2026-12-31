package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;
import static com.shimi.gogoscrum.delivery.TaskFlow.text;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shimi.gsf.util.SnowflakeIdGenerator;
import java.time.*;
import java.util.*;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/**
 * V3 工作任务：创建 → 执行（进展）→ 确认完成 → 测试 → 待归档 → 归档。
 *
 * <p>每个写操作都锁定任务行、核对 revision，并在事务提交后推送。
 */
@RestController
@Transactional(isolation = Isolation.READ_COMMITTED)
public class TaskApi {
  static final ObjectMapper JSON = new ObjectMapper();
  static final Set<String> PRIORITIES = Set.of("CRITICAL", "MAJOR", "NORMAL", "LOW");
  static final Set<String> OPEN = Set.of("TODO", "DEV", "WAIT_TEST", "TESTING", "WAIT_ARCHIVE");

  final Delivery d;
  final Access a;
  final TaskFlow f;
  final Notifier n;
  final TaskOutputs outputs;

  public TaskApi(Delivery d, Access a, TaskFlow f, Notifier n, TaskOutputs outputs) {
    this.outputs = outputs;
    this.d = d;
    this.a = a;
    this.f = f;
    this.n = n;
  }

  // ======================= 输入 =======================

  public record Node(Long id, String name, LocalDate plannedDate) {}

  public record CaseInput(
      Integer revision, String name, String precondition, List<String> steps, String expected, String importance) {}

  public record TaskInput(
      String name,
      Long requirementId,
      Long sprintId,
      Long ownerId,
      List<Long> collaboratorIds,
      Long teamId,
      Long testerId,
      Date plannedStart,
      Date dueTime,
      String priority,
      String description,
      String criteria,
      List<Node> milestones,
      List<CaseInput> cases,
      List<Long> fileIds, String taskMode) {}

  public record TaskEdit(
      Integer revision,
      String name,
      Long requirementId,
      Long sprintId,
      Long ownerId,
      List<Long> collaboratorIds,
      Long teamId,
      Long testerId,
      Date plannedStart,
      Date dueTime,
      String priority,
      String description,
      String criteria,
      List<Node> milestones,
      String reason, String taskMode) {}

  public record Rev(Integer revision) {}

  public record Reason(Integer revision, String reason) {}

  public record Note(Integer revision, String note) {}

  // ======================= 公共校验 =======================

  /** 读取任务及当前用户身份。 */
  record Ctx(Map<String, Object> t, Access.Who w, long id, long p) {
    String status() {
      return TaskFlow.status(t);
    }
  }

  Ctx ctx(long id, boolean lock) {
    var t = f.task(id, lock);
    long p = f.project(t);
    var w = a.read(p);
    return new Ctx(t, w, id, p);
  }

  Ctx write(long id, Integer revision) {
    var c = ctx(id, true);
    allow(c.w().formal());
    TaskFlow.revision(c.t(), revision);
    return c;
  }

  void owner(long p, Access.Who w, Long u, String label) {
    require(u != null && f.formalMember(p, u), "请选择" + label);
    if (w.restricted())
      require(
          f.hasRole(p, u, "DEV") || f.hasRole(p, u, "TEST") || f.hasRole(p, u, "LEAD") || f.hasRole(p, u, "PM"),
          label + "须为开发、测试、组长或项目经理");
  }

  List<Long> collaborators(long p, Long owner, List<Long> ids) {
    if (ids == null) return List.of();
    var list = new ArrayList<>(new LinkedHashSet<>(ids));
    require(list.size() <= 10, "协助人最多 10 人");
    for (Long u : list) {
      require(u != null && f.formalMember(p, u), "协助人须为本项目正式成员");
      require(!Objects.equals(u, owner), "负责人不能同时是协助人");
    }
    return list;
  }

  void tester(long p, Access.Who w, Long u, Long owner, List<Long> collaborators) {
    if (u == null) return;
    require(f.formalMember(p, u), "测试人须为本项目正式成员");
    if (w.restricted()) {
      boolean participant = Objects.equals(u, owner) || collaborators.contains(u);
      require(f.hasRole(p, u, "TEST") || (participant && f.hasRole(p, u, "DEV")),
          "请指定测试角色成员，或选择本任务的开发人员自测");
    }
  }

  Map<String, Object> requirementFor(long p, Long rid) {
    if (rid == null) return null;
    var rows = d.db.queryForList("SELECT * FROM issue WHERE id=? AND project_id=? AND type='REQUIREMENT' FOR UPDATE", rid, p);
    require(!rows.isEmpty(), "所属需求不存在或不属于本项目");
    var r = rows.getFirst();
    require(
        Set.of("DESIGNED", "IN_PROGRESS", "DONE").contains("" + r.get("requirement_status")),
        "需求设计归档后才能拆解任务");
    return r;
  }

  Long team(long p, Long teamId, Long owner) {
    if (teamId != null) {
      d.same("project_team", p, teamId);
      return teamId;
    }
    return d.mainTeam(p, owner);
  }

  static boolean general(Map<String, Object> task) {
    return "GENERAL".equals(task.get("task_mode"));
  }

  static boolean direct(Map<String, Object> task) {
    return general(task) || Boolean.FALSE.equals(task.get("testing_enabled"))
        || "0".equals(String.valueOf(task.get("testing_enabled")));
  }

  private void requireTesting(Ctx c) {
    allow(a.testing(c.p()));
  }

  private long taskSprint(long p, boolean general, Long sprintId) {
    if (!general || sprintId != null) {
      sprint(p, sprintId);
      return sprintId;
    }
    // 无迭代时仍可建事务，待办区仅作为存储容器。
    return num(d.one("SELECT id FROM sprint WHERE project_id=? AND backlog=1 LIMIT 1", p).get("id"));
  }

  private void validateGeneral(long p, Long owner, Long requirement, Long tester, String criteria) {
    require(owner != null && f.formalMember(p, owner), "请选择本项目正式成员作为负责人");
    require(requirement == null && tester == null && (criteria == null || criteria.isBlank()), "事务任务不关联需求、测试人或通过条件");
  }

  void sprint(long p, Long sprintId) {
    require(
        sprintId != null && d.any("SELECT 1 FROM sprint WHERE id=? AND project_id=? AND backlog=0", sprintId, p),
        "请选择所属迭代");
  }

  static LocalDate day(Date dt) {
    if (dt == null) return null;
    return dt.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
  }

  void nodes(List<Node> list, Date start, Date due) {
    if (list == null) return;
    require(list.size() <= 20, "计划节点最多 20 个");
    for (var x : list) {
      text(x.name(), 100, "节点名称", true);
      require(x.plannedDate() != null, "请选择节点「" + x.name().trim() + "」的计划日期");
      require(due == null || !x.plannedDate().isAfter(day(due)), "节点「" + x.name().trim() + "」不能晚于截止时间");
      require(start == null || !x.plannedDate().isBefore(day(start)), "节点「" + x.name().trim() + "」不能早于计划开始");
    }
  }

  record CaseRow(String name, String precondition, String steps, String expected, String importance) {}

  CaseRow caseRow(CaseInput c) {
    String name = text(c.name(), 255, "用例名称", true);
    String pre = text(c.precondition(), 5000, "前置条件", false);
    var steps = new ArrayList<String>();
    if (c.steps() != null) for (String s : c.steps()) if (s != null && !s.isBlank()) steps.add(text(s, 1000, "测试步骤", true));
    require(!steps.isEmpty(), "用例「" + name + "」请至少填写 1 个测试步骤");
    require(steps.size() <= 50, "测试步骤最多 50 步");
    String expected = text(c.expected(), 5000, "预期结果", true);
    String imp = c.importance() == null ? "NORMAL" : c.importance();
    require(Set.of("CORE", "NORMAL").contains(imp), "请选择用例重要程度");
    try {
      return new CaseRow(name, pre, JSON.writeValueAsString(steps), expected, imp);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  long insertCase(long p, long issueId, CaseRow c, boolean addedInTest) {
    long id = SnowflakeIdGenerator.nextId();
    int seq = d.count("SELECT COALESCE(MAX(seq),0)+1 FROM issue_case WHERE issue_id=?", issueId);
    d.db.update(
        "INSERT INTO issue_case(id,project_id,issue_id,name,precondition,steps,expected,importance,added_in_test,seq,created_by)"
            + " VALUES(?,?,?,?,?,?,?,?,?,?,?)",
        id, p, issueId, c.name(), c.precondition(), c.steps(), c.expected(), c.importance(), addedInTest, seq, d.uid());
    return id;
  }

  // ======================= 创建 =======================

  @PostMapping("/projects/{p}/tasks")
  public Map<String, Object> create(@PathVariable long p, @RequestBody TaskInput in) {
    return detail(create(p, in, false));
  }

  /** batch=true 时来自需求拆解，任务描述可以为空。返回新任务 ID。 */
  public long create(long p, TaskInput in, boolean batch) {
    var w = a.formal(p);
    boolean testing = Boolean.TRUE.equals(d.db.queryForObject(
        "SELECT testing_enabled FROM project WHERE id=? FOR UPDATE", Boolean.class, p));
    require(testing || (in.testerId() == null && (in.cases() == null || in.cases().isEmpty())), "本项目未启用测试流程");
    String name = text(in.name(), 500, "任务名称", true);
    // 未传模式的旧客户端保留原有测试流程，避免把已有内部开发工作降级为事务。
    boolean general = "GENERAL".equals(in.taskMode());
    require(general || in.taskMode() == null || "DEVELOPMENT".equals(in.taskMode()), "请选择任务类型");
    if (general) {
      validateGeneral(p, in.ownerId(), in.requirementId(), in.testerId(), in.criteria());
      require(in.cases() == null || in.cases().isEmpty(), "事务任务不能绑定测试用例");
    } else {
      require(in.taskMode() == null || in.requirementId() != null, "开发任务须选择已归档设计的需求");
      owner(p, w, in.ownerId(), "负责人");
    }
    var r = requirementFor(p, in.requirementId());
    long sprintId = taskSprint(p, general, in.sprintId());
    var collabs = collaborators(p, in.ownerId(), in.collaboratorIds());
    Long team = team(p, in.teamId(), in.ownerId());
    allow(a.createsTask(w, team, r));
    tester(p, w, in.testerId(), in.ownerId(), collabs);
    require(general || in.dueTime() != null, "请选择截止时间");
    require(in.plannedStart() == null || in.dueTime() == null || !in.dueTime().before(in.plannedStart()), "截止时间不能早于计划开始");
    String priority = in.priority() == null ? "NORMAL" : in.priority();
    require(PRIORITIES.contains(priority), "请选择优先级");
    String description = text(in.description(), 60000, "任务描述", !batch && !general);
    String criteria = text(in.criteria(), 5000, "通过条件", !general);
    nodes(in.milestones(), in.plannedStart(), in.dueTime());
    var cases = new ArrayList<CaseRow>();
    if (in.cases() != null) {
      require(in.cases().size() <= 50, "一次最多添加 50 条用例");
      for (var c : in.cases()) cases.add(caseRow(c));
    }
    var files = f.files(p, in.fileIds());
    long id = SnowflakeIdGenerator.nextId(), u = d.uid();
    long seq = num(d.one("SELECT last_issue_seq FROM project WHERE id=? FOR UPDATE", p).get("last_issue_seq")) + 1;
    long group = num(d.one("SELECT id FROM issue_group WHERE project_id=? AND stage='TODO' ORDER BY seq LIMIT 1", p).get("id"));
    d.db.update(
        """
INSERT INTO issue(id,name,code,type,project_id,sprint_id,issue_group_id,owner_id,team_id,requirement_id,internal,tester_id,
planned_start,due_time,baseline_due,priority,description,criteria,stage_since,created_by_user_id,updated_by_user_id,task_mode)
VALUES(?,?,?,'TASK',?,?,?,?,?,?,?,?,?,?,?,?,?,?,NOW(),?,?,?)
""",
        id, name, seq, p, sprintId, group, in.ownerId(), team, in.requirementId(), r == null, in.testerId(),
        in.plannedStart(), in.dueTime(), in.dueTime(), priority, description, criteria, u, u, general ? "GENERAL" : "DEVELOPMENT");
    d.db.update("UPDATE project SET last_issue_seq=? WHERE id=?", seq, p);
    d.db.update("UPDATE sprint SET total_issue_count=total_issue_count+1 WHERE id=?", sprintId);
    for (Long c : collabs) d.db.update("INSERT INTO issue_collaborator(issue_id,user_id,added_by) VALUES(?,?,?)", id, c, u);
    if (in.milestones() != null)
      for (var x : in.milestones())
        d.db.update("INSERT INTO issue_milestone(issue_id,name,planned_date,created_by) VALUES(?,?,?,?)", id, x.name().trim(), x.plannedDate(), u);
    for (var c : cases) insertCase(p, id, c, false);
    for (Long file : files) d.db.update("INSERT IGNORE INTO issue_file(issue_id,file_id) VALUES(?,?)", id, file);
    f.history(id, null, "TODO", "创建任务");
    var people = new ArrayList<Object>(collabs);
    people.add(in.ownerId());
    n.emit("N06", p, "ISSUE", id, "你被分配了任务：" + name, in.dueTime() == null ? null : "截止 " + in.dueTime(), people);
    if (testing && !general && cases.isEmpty())
      n.emit("N07", p, "ISSUE", id, "请为任务补充测试用例：" + name, "没有用例时执行成员无法确认完成", List.of(u), false, null);
    if (r != null) f.refreshRequirement(num(r.get("id")));
    d.signal(p, "ISSUE", id);
    return id;
  }

  // ======================= 详情 =======================

  static final String ROW =
      """
t.id,CONCAT(p.code,'-',t.code) code,t.code seq,t.name,t.type,t.task_mode,p.testing_enabled,t.priority,g.stage,t.sub_status,t.internal,t.requirement_id,
r.name requirement_name,CONCAT(p.code,'-',r.code) requirement_code,r.design_version requirement_design_version,
IF(s.backlog,NULL,t.sprint_id) sprint_id,IF(s.backlog,NULL,s.name) sprint_name,s.start_date sprint_start,s.end_date sprint_end,
t.owner_id,ou.nickname owner_name,t.team_id,tm.name team_name,t.tester_id,tu.nickname tester_name,
t.planned_start,t.due_time,t.baseline_due,t.stage_since,t.last_progress_at,t.test_round,t.design_changed_from,
t.created_by_user_id,cu.nickname creator_name,t.created_time,t.archived_at,au.nickname archived_by_name,t.cancel_reason,t.revision,
(SELECT GROUP_CONCAT(c.user_id) FROM issue_collaborator c WHERE c.issue_id=t.id) collaborator_ids,
(SELECT GROUP_CONCAT(uu.nickname ORDER BY c.added_at SEPARATOR '、') FROM issue_collaborator c JOIN user uu ON uu.id=c.user_id WHERE c.issue_id=t.id) collaborator_names,
(SELECT COUNT(*) FROM issue_case c WHERE c.issue_id=t.id AND c.deleted=0) case_count,
(SELECT COUNT(*) FROM issue_blocker b WHERE b.issue_id=t.id AND b.closed_at IS NULL) open_blockers,
(SELECT MIN(x.created_at) FROM issue_test_round x WHERE x.issue_id=t.id) first_completed_at,
(SELECT COUNT(*) FROM issue_milestone m WHERE m.issue_id=t.id) node_total,
(SELECT COUNT(*) FROM issue_milestone m WHERE m.issue_id=t.id AND m.done_at IS NOT NULL) node_done,
(SELECT COUNT(*) FROM issue_progress x WHERE x.issue_id=t.id AND x.kind='PROGRESS' AND x.withdrawn_at IS NULL) progress_count,
(SELECT x.conclusion FROM issue_test_round x WHERE x.issue_id=t.id AND x.concluded_at IS NOT NULL ORDER BY x.round_no DESC LIMIT 1) last_conclusion
FROM issue t JOIN issue_group g ON g.id=t.issue_group_id JOIN project p ON p.id=t.project_id JOIN sprint s ON s.id=t.sprint_id
LEFT JOIN issue r ON r.id=t.requirement_id LEFT JOIN user ou ON ou.id=t.owner_id LEFT JOIN user tu ON tu.id=t.tester_id
LEFT JOIN user cu ON cu.id=t.created_by_user_id LEFT JOIN user au ON au.id=t.archived_by LEFT JOIN project_team tm ON tm.id=t.team_id
""";

  /** 项目设置：即将到期天数、停滞天数。 */
  public Map<String, Object> settings(long p) {
    return d.db.queryForMap("SELECT due_soon_days,stale_days FROM project WHERE id=?", p);
  }

  /** 计算延期、即将到期、停滞、曾延期等标记，并补充显示状态。 */
  public static Map<String, Object> decorate(Map<String, Object> raw, Map<String, Object> settings) {
    var m = Access.out(raw);
    String status = TaskFlow.status(raw);
    m.put("status", status);
    m.put("status_name", direct(raw) && "ARCHIVED".equals(status) ? "已完成" : TaskFlow.STATUS_NAMES.get(status));
    m.put("direct_finish", direct(raw));
    if (direct(raw)) {
      m.put("case_count", 0);
      m.put("tester_id", null);
      m.put("tester_name", null);
      m.put("test_round", 0);
      m.put("last_conclusion", null);
      m.put("first_completed_at", m.get("archived_at"));
    }
    LocalDateTime now = LocalDateTime.now();
    LocalDateTime due = time(raw.get("due_time"));
    boolean open = Set.of("TODO", "DEV").contains(status);
    long overdue = 0, dueIn = -1, stale = 0;
    if (due != null && open && now.isAfter(due)) overdue = Math.max(1, Duration.between(due, now).toDays() + (Duration.between(due, now).toHours() % 24 > 0 ? 1 : 0));
    int soon = settings == null ? 2 : ((Number) settings.get("due_soon_days")).intValue();
    if (due != null && open && !now.isAfter(due)) {
      long days = java.time.temporal.ChronoUnit.DAYS.between(now.toLocalDate(), due.toLocalDate());
      if (days <= soon) dueIn = days;
    }
    if ("DEV".equals(status)) {
      LocalDateTime last = time(raw.get("last_progress_at"));
      LocalDateTime since = time(raw.get("stage_since"));
      LocalDateTime from = last == null || (since != null && since.isAfter(last)) ? since : last;
      int limit = settings == null ? 3 : ((Number) settings.get("stale_days")).intValue();
      if (from != null) {
        long w = workdays(from.toLocalDate(), now.toLocalDate());
        if (w >= limit) stale = w;
      }
    }
    LocalDateTime first = time(raw.get(direct(raw) ? "archived_at" : "first_completed_at"));
    LocalDateTime baseline = time(raw.get("baseline_due"));
    m.put("overdue_days", (int) overdue);
    m.put("due_in_days", (int) dueIn);
    m.put("stale_days", (int) stale);
    m.put("was_overdue", !open && first != null && due != null && first.isAfter(due));
    m.put("delay_days", baseline != null && due != null && due.isAfter(baseline) ? (int) Duration.between(baseline, due).toDays() : 0);
    m.put("blocked", raw.get("open_blockers") != null && num(raw.get("open_blockers")) > 0);
    Object ids = raw.get("collaborator_ids");
    m.put("collaborator_ids", ids == null ? List.of() : Arrays.asList(ids.toString().split(",")));
    return m;
  }

  static LocalDateTime time(Object o) {
    if (o == null) return null;
    if (o instanceof LocalDateTime t) return t;
    if (o instanceof java.sql.Timestamp t) return t.toLocalDateTime();
    if (o instanceof java.util.Date t) return LocalDateTime.ofInstant(t.toInstant(), ZoneId.systemDefault());
    if (o instanceof LocalDate t) return t.atStartOfDay();
    return null;
  }

  static long workdays(LocalDate from, LocalDate to) {
    long n = 0;
    for (var x = from.plusDays(1); !x.isAfter(to); x = x.plusDays(1))
      if (x.getDayOfWeek() != DayOfWeek.SATURDAY && x.getDayOfWeek() != DayOfWeek.SUNDAY) n++;
    return n;
  }

  public List<Map<String, Object>> rows(long p, String where, Object... args) {
    var s = settings(p);
    return d.db.queryForList("SELECT " + ROW + " WHERE " + where, args).stream().map(r -> decorate(r, s)).toList();
  }

  List<Map<String, Object>> previewRows(long p, String where, Object... args) {
    // 只给看板和任务列表取预览，避免在每张卡上单独请求详情和进展。
    String preview = """
      SELECT LEFT(t.description,1500) description_preview,
        (SELECT LEFT(h.content,280) FROM issue_progress h
         WHERE h.project_id=t.project_id AND h.issue_id=t.id AND h.kind='PROGRESS' AND h.withdrawn_at IS NULL
         ORDER BY h.created_at DESC,h.id DESC LIMIT 1) progress_preview,
      """;
    var settings = settings(p);
    return d.db.queryForList(preview + ROW + " WHERE " + where, args)
        .stream().map(row -> decorate(row, settings)).toList();
  }

  @GetMapping("/projects/{p}/outputs")
  public List<Map<String,Object>> outputs(@PathVariable long p) {
    a.readOutputs(p);
    return outputs.rows(p,null);
  }

  @GetMapping("/tasks/{id}")
  public Map<String, Object> detail(@PathVariable long id) {
    var c = ctx(id, false);
    var t = c.t();
    var m = new LinkedHashMap<>(rows(c.p(), "t.id=?", id).getFirst());
    m.put("description", t.get("description"));
    m.put("criteria", t.get("criteria"));
    boolean seesReq = t.get("requirement_id") != null && a.seesRequirement(c.w(), d.one("SELECT design_version FROM issue WHERE id=?", t.get("requirement_id")));
    m.put("can_view_requirement", seesReq);
    m.put(
        "can_view_design",
        t.get("requirement_id") != null
            && (seesReq || d.any("SELECT 1 FROM issue WHERE id=? AND design_public=1 AND design_version>0", t.get("requirement_id"))));
    m.put(
        "milestones",
        Access.out(
            d.db.queryForList(
                "SELECT m.id,m.name,m.planned_date,m.done_at,u.nickname done_by_name,(m.done_at IS NULL AND m.planned_date<CURDATE()) is_late"
                    + " FROM issue_milestone m LEFT JOIN user u ON u.id=m.done_by WHERE m.issue_id=? ORDER BY m.planned_date,m.id",
                id)));
    m.put("files", f.fileRows("issue_file", "issue_id", id));
    m.put(
        "blockers",
        Access.out(
            d.db.queryForList(
                "SELECT b.id,b.reason,b.helper_id,hu.nickname helper_name,b.until_at,b.created_at,au.nickname actor_name"
                    + " FROM issue_blocker b LEFT JOIN user hu ON hu.id=b.helper_id LEFT JOIN user au ON au.id=b.actor"
                    + " WHERE b.issue_id=? AND b.closed_at IS NULL ORDER BY b.id",
                id)));
    m.put("outputs", outputs.rows(c.p(), id));
    m.put("current_round", direct(t) ? null : currentRound(id, num(t.get("test_round"))));
    m.put("actions", actions(c));
    return m;
  }

  Map<String, Object> currentRound(long id, long round) {
    if (round == 0) return null;
    var rows = d.db.queryForList(
        "SELECT x.*,su.nickname submitter_name,tu.nickname tester_name FROM issue_test_round x"
            + " LEFT JOIN user su ON su.id=x.submitter_id LEFT JOIN user tu ON tu.id=x.tester_id WHERE x.issue_id=? AND x.round_no=?",
        id, round);
    return rows.isEmpty() ? null : round(rows.getFirst());
  }

  Map<String, Object> round(Map<String, Object> x) {
    var m = new LinkedHashMap<>(Access.out(x));
    long project = num(x.get("project_id"));
    Object links = parse(x.get("links"));
    m.put("links", links instanceof List<?> list
        ? list.stream().filter(link -> outputs.visibility.visible(project,link)).toList() : List.of());
    m.put("outputs", outputs.visibility.filter(project, Access.out(d.db.queryForList(
        "SELECT o.id,o.url,o.title,o.kind,o.submitted_commit,o.author_id,u.nickname author_name FROM round_output ro"
        + " JOIN task_output o ON o.id=ro.output_id LEFT JOIN user u ON u.id=o.author_id WHERE ro.round_id=? AND o.project_id=? AND o.issue_id=? ORDER BY o.id", x.get("id"),project,x.get("issue_id")))));
    m.put("case_snapshot", parse(x.get("case_snapshot")));
    m.put("files", f.fileRows("issue_round_file", "round_id", x.get("id")));
    var results = new ArrayList<Map<String, Object>>();
    for (var r : d.db.queryForList("SELECT case_id,result,actual,files,updated_at FROM issue_case_result WHERE round_id=?", x.get("id"))) {
      var o = new LinkedHashMap<>(Access.out(r));
      List<?> ids = (List<?>) parse(r.get("files"));
      o.put("files", ids == null || ids.isEmpty() ? List.of() : Access.out(d.db.queryForList(
          "SELECT f.id,f.name,f.size,f.type,CONCAT(COALESCE(f.url_prefix,''),f.full_path) url FROM file f WHERE f.id IN ("
              + String.join(",", Collections.nCopies(ids.size(), "?")) + ")", ids.stream().map(Object::toString).toArray())));
      results.add(o);
    }
    m.put("results", results);
    return m;
  }

  static Object parse(Object json) {
    if (json == null) return null;
    try {
      return JSON.readValue(json.toString(), Object.class);
    } catch (Exception e) {
      return null;
    }
  }

  /** 可用动作。值为空字符串表示可用，否则为禁用原因；不在结果里表示不显示。 */
  Map<String, String> actions(Ctx c) {
    var t = c.t();
    var w = c.w();
    String s = c.status();
    var m = new LinkedHashMap<String, String>();
    if (w.admin()) m.put("delete", "");
    if (!w.formal()) return m;
    boolean exec = a.executes(w, t), edit = a.editsTask(w, t) || Access.is(t.get("created_by_user_id"), w.user());
    boolean blocked = d.any("SELECT 1 FROM issue_blocker WHERE issue_id=? AND closed_at IS NULL", c.id());
    boolean general = direct(t);
    int cases = general ? 0 : f.caseCount(c.id());
    if (edit && OPEN.contains(s)) m.put("edit", "");
    if (!general && edit && OPEN.contains(s)) m.put("editCases", "");
    if (exec && "TODO".equals(s)) m.put("start", blocked ? "请先解除阻塞" : "");
    if (exec && Set.of("TODO", "DEV").contains(s)) m.put("progress", "");
    m.put("comment", "");
    if (general && exec && Set.of("TODO", "DEV").contains(s))
      m.put("finish", blocked ? "请先解除阻塞" : "");
    if (!general && exec && "DEV".equals(s))
      m.put("complete", cases == 0 ? "请先创建测试用例" : blocked ? "请先解除阻塞" : "");
    if (!general && exec && Set.of("TODO", "DEV").contains(s) && cases == 0) m.put("remindCases", "");
    if (a.blocks(w, t) && Set.of("TODO", "DEV").contains(s)) m.put("block", "");
    boolean testerSelf = Access.is(t.get("tester_id"), w.user());
    if (a.tests(w, t) && "WAIT_TEST".equals(s)) m.put("startTest", testerSelf || w.pm() ? "" : "只有本轮测试人可以开始测试");
    if (a.tests(w, t) && "TESTING".equals(s)) m.put("test", testerSelf || w.pm() ? "" : "只有本轮测试人可以录入结果");
    if (supplement(w,t,s)) m.put("addCaseInTest", "");
    if (a.assignsTester(w, t) && Set.of("WAIT_TEST", "TESTING").contains(s)) m.put("changeTester", "");
    if (a.archives(w) && "WAIT_ARCHIVE".equals(s)) {
      m.put("archive", "");
      m.put("reject", "");
    }
    if (a.archives(w) && "ARCHIVED".equals(s)) m.put("reopen", "");
    if (a.cancels(w, t) && OPEN.contains(s)) m.put("cancel", "");
    if (t.get("design_changed_from") != null && (exec || edit)) m.put("designChecked", "");
    if ((exec || edit) && OPEN.contains(s)) m.put("files", "");
    return m;
  }

  // ======================= 修改 =======================

  @PutMapping("/tasks/{id}")
  public Map<String, Object> update(@PathVariable long id, @RequestBody TaskEdit in) {
    var c = write(id, in.revision());
    var t = c.t();
    var w = c.w();
    long p = c.p();
    String s = c.status();
    allow(a.editsTask(w, t) || Access.is(t.get("created_by_user_id"), w.user()));
    require(OPEN.contains(s), "已归档或已取消的任务不能修改");
    String name = text(in.name(), 500, "任务名称", true);
    boolean general = general(t);
    require(!direct(t) || in.testerId() == null, "当前任务不能指定测试人");
    require(in.taskMode() == null || in.taskMode().equals(t.get("task_mode")), "创建后不能更改任务类型");
    if (general) validateGeneral(p, in.ownerId(), in.requirementId(), in.testerId(), in.criteria());
    else {
      owner(p, w, in.ownerId(), "负责人");
      require(t.get("requirement_id") == null || in.requirementId() != null, "开发任务不能解除需求关联");
    }
    var collabs = collaborators(p, in.ownerId(), in.collaboratorIds());
    Long team = team(p, in.teamId(), in.ownerId());
    if (!Objects.equals(TeamOf(t), team)) allow(w.pm() || w.leads(team) || !w.restricted());
    long sprintId = taskSprint(p, general, in.sprintId());
    Long oldReq = t.get("requirement_id") == null ? null : num(t.get("requirement_id"));
    var r = Objects.equals(oldReq, in.requirementId()) ? null : requirementFor(p, in.requirementId());
    if (!Objects.equals(oldReq, in.requirementId())) {
      require("TODO".equals(s), "只有未开始的任务能更换所属需求");
      if (in.requirementId() != null) allow(a.createsTask(w, team, r));
    }
    if (!Objects.equals(num0(t.get("sprint_id")), sprintId)) require(Set.of("TODO", "DEV").contains(s), "测试中的任务不能更换迭代");
    if (Set.of("TODO", "DEV").contains(s)) tester(p, w, in.testerId(), in.ownerId(), collabs);
    else require(Objects.equals(num0(t.get("tester_id")), in.testerId()), "测试阶段请使用「改派测试人」");
    require(general || in.dueTime() != null, "请选择截止时间");
    require(in.plannedStart() == null || in.dueTime() == null || !in.dueTime().before(in.plannedStart()), "截止时间不能早于计划开始");
    String priority = in.priority() == null ? "NORMAL" : in.priority();
    require(PRIORITIES.contains(priority), "请选择优先级");
    String description = text(in.description(), 60000, "任务描述", false);
    String criteria = text(in.criteria(), 5000, "通过条件", !general);
    nodes(in.milestones() == null ? null : in.milestones().stream().filter(x -> x.id() == null || !nodeDone(id, x.id())).toList(), in.plannedStart(), in.dueTime());
    boolean dueChanged = !sameTime(t.get("due_time"), in.dueTime());
    boolean ownerChanged = !Objects.equals(num0(t.get("owner_id")), in.ownerId());
    String reason = text(in.reason(), 500, "修改原因", !general && (dueChanged || ownerChanged));
    if (dueChanged) f.change(id, "due_time", t.get("due_time"), in.dueTime(), reason);
    if (ownerChanged) f.change(id, "owner", nick(t.get("owner_id")), nick(in.ownerId()), reason);
    if (!Objects.equals(num0(t.get("sprint_id")), sprintId)) {
      f.change(id, "sprint", t.get("sprint_id"), in.sprintId(), reason);
      d.db.update("UPDATE sprint SET total_issue_count=GREATEST(0,total_issue_count-1) WHERE id=?", t.get("sprint_id"));
      d.db.update("UPDATE sprint SET total_issue_count=total_issue_count+1 WHERE id=?", sprintId);
    }
    d.db.update(
        """
UPDATE issue SET name=?,requirement_id=?,internal=?,sprint_id=?,owner_id=?,team_id=?,tester_id=?,planned_start=?,due_time=?,
baseline_due=COALESCE(baseline_due,?),priority=?,description=?,criteria=?,revision=revision+1,updated_time=NOW(),updated_by_user_id=? WHERE id=?
""",
        name, in.requirementId(), in.requirementId() == null, sprintId, in.ownerId(), team, in.testerId(), in.plannedStart(),
        in.dueTime(), t.get("due_time"), priority, description, criteria, d.uid(), id);
    var before = new HashSet<>(d.db.queryForList("SELECT user_id FROM issue_collaborator WHERE issue_id=?", Long.class, id));
    d.db.update("DELETE FROM issue_collaborator WHERE issue_id=?", id);
    for (Long u : collabs) d.db.update("INSERT INTO issue_collaborator(issue_id,user_id,added_by) VALUES(?,?,?)", id, u, d.uid());
    if (in.milestones() != null) saveNodes(id, in.milestones());
    var added = new ArrayList<Object>();
    for (Long u : collabs) if (!before.contains(u)) added.add(u);
    if (ownerChanged) added.add(in.ownerId());
    n.emit("N06", p, "ISSUE", id, "你被分配了任务：" + name, null, added);
    if (dueChanged || ownerChanged)
      n.emit("N15", p, "ISSUE", id, "任务" + (dueChanged ? "截止时间" : "负责人") + "已修改：" + name, reason,
          List.of(t.get("owner_id") == null ? 0L : t.get("owner_id"), in.ownerId()));
    if (oldReq != null && !Objects.equals(oldReq, in.requirementId())) f.refreshRequirement(oldReq);
    if (in.requirementId() != null && !Objects.equals(oldReq, in.requirementId())) f.refreshRequirement(in.requirementId());
    d.signal(p, "ISSUE", id);
    return detail(id);
  }

  static Long TeamOf(Map<String, Object> t) {
    return num0(t.get("team_id"));
  }

  static Long num0(Object o) {
    return o == null ? null : num(o);
  }

  static boolean sameTime(Object a, Date b) {
    if (a == null || b == null) return a == null && b == null;
    var x = time(a);
    var y = time(b);
    return x != null && Math.abs(Duration.between(x, y).toMillis()) < 1000;
  }

  String nick(Object u) {
    if (u == null) return "（无）";
    var rows = d.db.queryForList("SELECT nickname FROM user WHERE id=?", String.class, num(u));
    return rows.isEmpty() ? "" + u : rows.getFirst();
  }

  boolean nodeDone(long issueId, long nodeId) {
    return d.any("SELECT 1 FROM issue_milestone WHERE id=? AND issue_id=? AND done_at IS NOT NULL", nodeId, issueId);
  }

  void saveNodes(long id, List<Node> list) {
    var keep = new HashSet<Long>();
    for (var x : list) {
      if (x.id() != null) {
        require(d.any("SELECT 1 FROM issue_milestone WHERE id=? AND issue_id=?", x.id(), id), "计划节点不属于本任务");
        keep.add(x.id());
        if (!nodeDone(id, x.id()))
          d.db.update("UPDATE issue_milestone SET name=?,planned_date=? WHERE id=?", x.name().trim(), x.plannedDate(), x.id());
      } else {
        d.db.update("INSERT INTO issue_milestone(issue_id,name,planned_date,created_by) VALUES(?,?,?,?)", id, x.name().trim(), x.plannedDate(), d.uid());
        keep.add(d.db.queryForObject("SELECT LAST_INSERT_ID()", Long.class));
      }
    }
    for (long old : d.db.queryForList("SELECT id FROM issue_milestone WHERE issue_id=? AND done_at IS NULL", Long.class, id))
      if (!keep.contains(old)) d.db.update("DELETE FROM issue_milestone WHERE id=?", old);
  }

  public record Files(Integer revision, List<Long> fileIds) {}

  @PostMapping("/tasks/{id}/files")
  public Map<String, Object> addFiles(@PathVariable long id, @RequestBody Files in) {
    var c = write(id, in.revision());
    allow(a.executes(c.w(), c.t()) || a.editsTask(c.w(), c.t()));
    require(OPEN.contains(c.status()), "已归档或已取消的任务不能添加附件");
    for (Long file : f.files(c.p(), in.fileIds()))
      d.db.update("INSERT IGNORE INTO issue_file(issue_id,file_id) VALUES(?,?)", id, file);
    bump(c);
    return detail(id);
  }

  @DeleteMapping("/tasks/{id}/files/{fileId}")
  public Map<String, Object> removeFile(@PathVariable long id, @PathVariable long fileId, @RequestParam Integer revision) {
    var c = write(id, revision);
    allow(a.editsTask(c.w(), c.t()) || d.any("SELECT 1 FROM file WHERE id=? AND created_by_user_id=?", fileId, d.uid()));
    require(OPEN.contains(c.status()), "已归档或已取消的任务不能删除附件");
    require(d.db.update("DELETE FROM issue_file WHERE issue_id=? AND file_id=?", id, fileId) == 1, "附件不存在");
    bump(c);
    return detail(id);
  }

  void bump(Ctx c) {
    d.db.update("UPDATE issue SET revision=revision+1,updated_time=NOW(),updated_by_user_id=? WHERE id=?", d.uid(), c.id());
    d.signal(c.p(), "ISSUE", c.id());
  }

  // ======================= 执行 =======================

  @PostMapping("/tasks/{id}/start")
  public Map<String, Object> start(@PathVariable long id, @RequestBody Rev in) {
    var c = write(id, in.revision());
    allow(a.executes(c.w(), c.t()));
    require("TODO".equals(c.status()), "任务不在未开始状态");
    noBlocker(id);
    f.move(c.t(), "DEV", null, "开始任务");
    return detail(id);
  }

  void noBlocker(long id) {
    require(!d.any("SELECT 1 FROM issue_blocker WHERE issue_id=? AND closed_at IS NULL", id), "请先解除阻塞");
  }

  public record Progress(String kind, String content, Long milestoneId, List<Long> fileIds, List<TaskOutputs.Input> outputs) {}

  @PostMapping("/tasks/{id}/progress")
  public Map<String, Object> progress(@PathVariable long id, @RequestBody Progress in) {
    recordProgress(id, in);
    return detail(id);
  }

  long recordProgress(long id, Progress in) {
    var c = ctx(id, true);
    allow(c.w().formal());
    String kind = in.kind() == null ? "PROGRESS" : in.kind();
    require(Set.of("PROGRESS", "COMMENT").contains(kind), "记录类型不正确");
    boolean progress = "PROGRESS".equals(kind);
    if (progress) {
      allow(a.executes(c.w(), c.t()));
      require(Set.of("TODO", "DEV").contains(c.status()), "只有未开始或执行中的任务可以提交进展");
    }
    String content = text(in.content(), 5000, progress ? "进展内容" : "评论内容", true);
    var files = f.files(c.p(), in.fileIds());
    if (in.milestoneId() != null) {
      require(progress, "评论不能完成节点");
      require(
          d.any("SELECT 1 FROM issue_milestone WHERE id=? AND issue_id=? AND done_at IS NULL", in.milestoneId(), id),
          "节点不存在或已完成");
    }
    long pid = SnowflakeIdGenerator.nextId();
    d.db.update(
        "INSERT INTO issue_progress(id,project_id,issue_id,author_id,kind,content,milestone_id) VALUES(?,?,?,?,?,?,?)",
        pid, c.p(), id, d.uid(), kind, content, in.milestoneId());
    if (progress) outputs.progress(c.p(),id,pid,in.outputs());
    else require(in.outputs() == null || in.outputs().isEmpty(), "评论不能登记成果");
    for (Long file : files) d.db.update("INSERT INTO issue_progress_file(progress_id,file_id) VALUES(?,?)", pid, file);
    if (in.milestoneId() != null)
      d.db.update("UPDATE issue_milestone SET done_at=NOW(),done_by=?,progress_id=? WHERE id=?", d.uid(), pid, in.milestoneId());
    if (progress) {
      d.db.update("UPDATE issue SET last_progress_at=NOW() WHERE id=?", id);
      if ("TODO".equals(c.status())) {
        noBlocker(id);
        f.move(f.task(id, true), "DEV", null, "提交第一条进展，开始执行");
      } else bump(c);
    } else d.signal(c.p(), "ISSUE", id);
    return pid;
  }

  @PostMapping("/progress/{pid}/withdraw")
  public Map<String, Object> withdraw(@PathVariable long pid) {
    var x = d.one("SELECT * FROM issue_progress WHERE id=? FOR UPDATE", pid);
    long id = num(x.get("issue_id"));
    var c = ctx(id, true);
    allow(Access.is(x.get("author_id"), d.uid()));
    require(!"GITHUB".equals(x.get("kind")), "请从 GitHub 提交中更正关联");
    require(x.get("withdrawn_at") == null, "该记录已撤回");
    LocalDateTime at = time(x.get("created_at"));
    require(at != null && Duration.between(at, LocalDateTime.now()).toMinutes() < 10, "提交超过 10 分钟，不能撤回");
    require(!d.any("SELECT 1 FROM task_output o JOIN round_output r ON r.output_id=o.id WHERE o.progress_id=?",pid),
        "成果已用于提测，不能撤回该进展");
    d.db.update("UPDATE issue_progress SET withdrawn_at=NOW() WHERE id=?", pid);
    d.db.update("UPDATE issue_milestone SET done_at=NULL,done_by=NULL,progress_id=NULL WHERE progress_id=?", pid);
    if ("PROGRESS".equals(x.get("kind")))
      d.db.update(
          "UPDATE issue SET last_progress_at=(SELECT MAX(created_at) FROM issue_progress WHERE issue_id=? AND kind='PROGRESS' AND withdrawn_at IS NULL) WHERE id=?",
          id, id);
    bump(c);
    return detail(id);
  }

  public record Blocker(String reason, Long helperId, Date untilAt) {}

  @PostMapping("/tasks/{id}/blockers")
  public Map<String, Object> block(@PathVariable long id, @RequestBody Blocker in) {
    var c = ctx(id, true);
    allow(a.blocks(c.w(), c.t()));
    require(Set.of("TODO", "DEV").contains(c.status()), "只有未开始或执行中的任务可以登记阻塞");
    String reason = text(in.reason(), 1000, "阻塞原因", true);
    if (in.helperId() != null) require(f.formalMember(c.p(), in.helperId()), "协调人须为本项目正式成员");
    d.db.update("INSERT INTO issue_blocker(issue_id,actor,reason,helper_id,until_at) VALUES(?,?,?,?,?)", id, d.uid(), reason, in.helperId(), in.untilAt());
    if (in.helperId() != null)
      n.emit("N06", c.p(), "ISSUE", id, "需要你协助解除阻塞：" + c.t().get("name"), reason, List.of(in.helperId()));
    bump(c);
    return detail(id);
  }

  public record Resolve(String resolution) {}

  @PostMapping("/tasks/{id}/blockers/{bid}/resolve")
  public Map<String, Object> resolve(@PathVariable long id, @PathVariable long bid, @RequestBody Resolve in) {
    var c = ctx(id, true);
    allow(a.blocks(c.w(), c.t()) || Access.is(d.one("SELECT helper_id FROM issue_blocker WHERE id=? AND issue_id=?", bid, id).get("helper_id"), d.uid()));
    String res = text(in.resolution(), 1000, "解除说明", true);
    require(
        d.db.update("UPDATE issue_blocker SET closed_at=NOW(),resolved_by=?,resolution=? WHERE id=? AND issue_id=? AND closed_at IS NULL", d.uid(), res, bid, id) == 1,
        "阻塞不存在或已解除");
    bump(c);
    return detail(id);
  }

  @PostMapping("/tasks/{id}/remind-cases")
  public Map<String, Object> remindCases(@PathVariable long id) {
    var c = ctx(id, false);
    requireTesting(c);
    allow(a.executes(c.w(), c.t()));
    require(!general(c.t()), "事务任务无需测试用例");
    require(f.caseCount(id) == 0, "任务已有测试用例");
    n.emit("N07", c.p(), "ISSUE", id, "请为任务补充测试用例：" + c.t().get("name"), "执行成员需要用例才能确认完成",
        List.of(c.t().get("created_by_user_id")), true, d.uid());
    return Map.of("ok", true);
  }

  @PostMapping("/tasks/{id}/design-checked")
  public Map<String, Object> designChecked(@PathVariable long id, @RequestBody Rev in) {
    var c = write(id, in.revision());
    allow(a.executes(c.w(), c.t()) || a.editsTask(c.w(), c.t()));
    require(c.t().get("design_changed_from") != null, "没有需要核对的设计变更");
    d.db.update("UPDATE issue SET design_changed_from=NULL WHERE id=?", id);
    f.history(id, c.t().get("stage").toString(), c.t().get("stage").toString(), "已核对需求设计变更");
    bump(c);
    return detail(id);
  }

  // ======================= 用例 =======================

  @GetMapping("/tasks/{id}/cases")
  public List<Map<String, Object>> cases(@PathVariable long id) {
    var c = ctx(id, false);
    requireTesting(c);
    return cases0(id);
  }

  List<Map<String, Object>> cases0(long id) {
    var list = new ArrayList<Map<String, Object>>();
    for (var r : d.db.queryForList(
        "SELECT c.id,c.name,c.precondition,c.steps,c.expected,c.importance,c.added_in_test,c.seq,c.revision,c.created_at,u.nickname created_by_name"
            + " FROM issue_case c LEFT JOIN user u ON u.id=c.created_by WHERE c.issue_id=? AND c.deleted=0 ORDER BY c.seq,c.id",
        id)) {
      var m = new LinkedHashMap<>(Access.out(r));
      m.put("steps", parse(r.get("steps")));
      list.add(m);
    }
    return list;
  }

  private boolean editsCases(Access.Who w,Map<String,Object> task) {
    return !general(task) && w.formal() && (a.editsTask(w,task) || Access.is(task.get("created_by_user_id"),w.user()));
  }

  boolean editsCases(Ctx c) {
    return editsCases(c.w(),c.t());
  }

  private boolean supplement(Access.Who w,Map<String,Object> task,String status) {
    return w.formal() && Set.of("WAIT_TEST","TESTING").contains(status) && Access.is(task.get("tester_id"),w.user());
  }

  /** 用例仍挂在已有任务上，包含尚无用例的任务，不下发需求信息。 */
  @GetMapping("/projects/{p}/case-targets")
  public List<Map<String,Object>> caseTargets(@PathVariable long p) {
    var w=a.read(p);
    allow(a.testing(p));
    if (!w.formal()) return List.of();
    var targets=new ArrayList<Map<String,Object>>();
    for (var row:d.db.queryForList("""
        SELECT t.id,t.name,CONCAT(p.code,'-',t.code) code,t.sprint_id,s.name sprint_name,
          t.team_id,t.created_by_user_id,t.tester_id,g.stage,t.sub_status,
          (SELECT COUNT(*) FROM issue_case c WHERE c.project_id=t.project_id AND c.issue_id=t.id AND c.deleted=0) case_count
        FROM issue t JOIN project p ON p.id=t.project_id JOIN issue_group g ON g.id=t.issue_group_id
        JOIN sprint s ON s.id=t.sprint_id AND s.project_id=t.project_id
        WHERE t.project_id=? AND t.type<>'REQUIREMENT' AND t.task_mode<>'GENERAL' AND g.stage<>'DONE'
        ORDER BY t.code DESC
        """,p)) {
      String status=TaskFlow.status(row);
      boolean current=supplement(w,row,status);
      if (!OPEN.contains(status) || (!current && !editsCases(w,row)) || num(row.get("case_count"))>=100) continue;
      var item=Access.out(row);
      item.keySet().retainAll(Set.of("id","name","code","sprint_id","sprint_name","case_count"));
      item.put("currentRound",current);
      item.put("status",status);
      targets.add(item);
    }
    return targets;
  }

  @PostMapping("/tasks/{id}/cases")
  public List<Map<String, Object>> addCase(@PathVariable long id, @RequestBody CaseInput in) {
    var c = ctx(id, true);
    requireTesting(c);
    allow(c.w().formal());
    String s = c.status();
    require(OPEN.contains(s), "已归档或已取消的任务不能添加用例");
    var row = caseRow(in);
    boolean addedInTest=supplement(c.w(),c.t(),s);
    allow(editsCases(c) || addedInTest);
    require(d.count("SELECT COUNT(*) FROM issue_case WHERE issue_id=? AND deleted=0", id) < 100, "每个任务最多 100 条用例");
    long caseId = insertCase(c.p(), id, row, addedInTest);
    if (addedInTest) {
      appendToSnapshot(id, num(c.t().get("test_round")), caseId);
      n.emit("N07", c.p(), "ISSUE", id, "测试人补充了用例：" + row.name(), "任务：" + c.t().get("name"), List.of(c.t().get("created_by_user_id")));
    }
    bump(c);
    return cases0(id);
  }

  void appendToSnapshot(long id, long roundNo, long caseId) {
    var round = d.one("SELECT id,case_snapshot FROM issue_test_round WHERE issue_id=? AND round_no=? FOR UPDATE", id, roundNo);
    try {
      List<Object> snap = JSON.readValue(round.get("case_snapshot").toString(), new TypeReference<List<Object>>() {});
      snap.add(snapshotOf(caseId));
      d.db.update("UPDATE issue_test_round SET case_snapshot=? WHERE id=?", JSON.writeValueAsString(snap), round.get("id"));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  Map<String, Object> snapshotOf(long caseId) {
    var r = d.db.queryForMap("SELECT id,name,precondition,steps,expected,importance,added_in_test FROM issue_case WHERE id=?", caseId);
    var m = new LinkedHashMap<String, Object>();
    m.put("id", r.get("id").toString());
    m.put("name", r.get("name"));
    m.put("precondition", r.get("precondition"));
    m.put("steps", parse(r.get("steps")));
    m.put("expected", r.get("expected"));
    m.put("importance", r.get("importance"));
    m.put("added_in_test", Boolean.TRUE.equals(r.get("added_in_test")) || "1".equals("" + r.get("added_in_test")));
    return m;
  }

  @PutMapping("/tasks/{id}/cases/{cid}")
  public List<Map<String, Object>> updateCase(@PathVariable long id, @PathVariable long cid, @RequestBody CaseInput in) {
    var c = ctx(id, true);
    requireTesting(c);
    allow(editsCases(c));
    require(OPEN.contains(c.status()), "已归档或已取消的任务不能修改用例");
    var cur = d.one("SELECT revision FROM issue_case WHERE id=? AND issue_id=? AND deleted=0 FOR UPDATE", cid, id);
    if (in.revision() == null || in.revision() != ((Number) cur.get("revision")).intValue()) throw conflict();
    var row = caseRow(in);
    d.db.update(
        "UPDATE issue_case SET name=?,precondition=?,steps=?,expected=?,importance=?,updated_by=?,updated_at=NOW(),revision=revision+1 WHERE id=?",
        row.name(), row.precondition(), row.steps(), row.expected(), row.importance(), d.uid(), cid);
    bump(c);
    return cases0(id);
  }

  @DeleteMapping("/tasks/{id}/cases/{cid}")
  public List<Map<String, Object>> deleteCase(@PathVariable long id, @PathVariable long cid) {
    var c = ctx(id, true);
    requireTesting(c);
    allow(editsCases(c));
    require(OPEN.contains(c.status()), "已归档或已取消的任务不能删除用例");
    require(d.db.update("UPDATE issue_case SET deleted=1,updated_by=?,updated_at=NOW(),revision=revision+1 WHERE id=? AND issue_id=? AND deleted=0", d.uid(), cid, id) == 1, "用例不存在");
    bump(c);
    return cases0(id);
  }

  public record Copy(Long fromTaskId, List<Long> caseIds) {}

  @PostMapping("/tasks/{id}/cases/copy")
  public List<Map<String, Object>> copyCases(@PathVariable long id, @RequestBody Copy in) {
    var c = ctx(id, true);
    requireTesting(c);
    allow(editsCases(c));
    require(OPEN.contains(c.status()), "已归档或已取消的任务不能添加用例");
    require(in.fromTaskId() != null && d.any("SELECT 1 FROM issue WHERE id=? AND project_id=?", in.fromTaskId(), c.p()), "来源任务不属于本项目");
    var source = d.db.queryForList("SELECT * FROM issue_case WHERE issue_id=? AND deleted=0 ORDER BY seq,id", in.fromTaskId());
    int copied = 0;
    for (var x : source) {
      if (in.caseIds() != null && !in.caseIds().contains(num(x.get("id")))) continue;
      insertCase(c.p(), id, new CaseRow("" + x.get("name"), (String) x.get("precondition"), "" + x.get("steps"), "" + x.get("expected"), "" + x.get("importance")), false);
      copied++;
    }
    require(copied > 0, "请选择要复制的用例");
    bump(c);
    return cases0(id);
  }

  // ======================= 确认完成与测试 =======================

  /** 自动分配候选人：测试角色、未停用、不是本任务参与者；按待测数量、最久未分配排序。 */
  public List<Map<String, Object>> testers(long p, long issueId, Object owner) {
    return Access.out(
        d.db.queryForList(
            """
SELECT u.id user_id,u.nickname,
(SELECT COUNT(*) FROM issue i WHERE i.tester_id=u.id AND i.project_id=? AND i.sub_status IN ('WAIT_TEST','TESTING')) load_count,
(SELECT MAX(x.created_at) FROM issue_test_round x WHERE x.tester_id=u.id AND x.project_id=?) last_assigned
FROM project_member m JOIN user u ON u.id=m.user_id AND u.enabled=1 JOIN project_member_role r ON r.member_id=m.id AND r.role='TEST'
WHERE m.project_id=? AND u.id<>COALESCE(?,0) AND NOT EXISTS(SELECT 1 FROM issue_collaborator c WHERE c.issue_id=? AND c.user_id=u.id)
ORDER BY load_count,last_assigned IS NOT NULL,last_assigned,u.id
""",
            p, p, p, owner == null ? null : num(owner), issueId));
  }

  @GetMapping("/tasks/{id}/tester-options")
  public Map<String, Object> testerOptions(@PathVariable long id) {
    var c = ctx(id, false);
    requireTesting(c);
    require(!general(c.t()), "事务任务无需分配测试人员");
    var auto = testers(c.p(), id, c.t().get("owner_id"));
    var all = Access.out(
        d.db.queryForList(
            """
SELECT u.id user_id,u.nickname,
(SELECT COUNT(*) FROM issue i WHERE i.tester_id=u.id AND i.project_id=? AND i.sub_status IN ('WAIT_TEST','TESTING')) load_count,
EXISTS(SELECT 1 FROM project_member_role r WHERE r.member_id=m.id AND r.role='TEST') is_tester,
EXISTS(SELECT 1 FROM project_member_role r WHERE r.member_id=m.id AND r.role='DEV') is_dev
FROM project_member m JOIN user u ON u.id=m.user_id AND u.enabled=1 WHERE m.project_id=? AND m.role<>'GUEST' ORDER BY is_tester DESC,u.nickname
""",
            c.p(), c.p()));
    var participants = new HashSet<String>();
    for (Long u : n.participants(id)) participants.add(u.toString());
    var options = new ArrayList<Map<String, Object>>();
    for (var o : all) {
      boolean part = participants.contains("" + o.get("user_id"));
      boolean tester = o.get("is_tester") instanceof Number x ? x.intValue() > 0 : Boolean.TRUE.equals(o.get("is_tester"));
      boolean developer = o.get("is_dev") instanceof Number x ? x.intValue() > 0 : Boolean.TRUE.equals(o.get("is_dev"));
      if (c.w().restricted() && !tester && !(part && developer)) continue;
      var m = new LinkedHashMap<>(o);
      m.put("participant", part);
      options.add(m);
    }
    return Map.of("auto", auto.isEmpty() ? Map.of() : auto.getFirst(), "autoAvailable", !auto.isEmpty(), "options", options,
        "preset", c.t().get("tester_id") == null ? "" : c.t().get("tester_id").toString());
  }

  public record Complete(Integer revision, String summary, List<String> links, List<Long> fileIds, Long testerId, Boolean auto,
      List<Long> outputIds, List<TaskOutputs.Input> outputs) {}

  @PostMapping("/tasks/{id}/finish")
  public Map<String, Object> finish(@PathVariable long id, @RequestBody Rev in) {
    return finishGeneral(id, in, null);
  }

  Map<String, Object> finishGeneral(long id, Rev in, String summary) {
    var c = write(id, in.revision());
    allow(a.executes(c.w(), c.t()));
    require(direct(c.t()), "本任务需走提测流程");
    require(Set.of("TODO", "DEV").contains(c.status()), "只有未开始或执行中的任务可以完成");
    noBlocker(id);
    d.db.update("UPDATE issue SET archived_by=?,archived_at=NOW() WHERE id=?", d.uid(), id);
    String note = general(c.t()) ? "完成事务任务" : "完成任务";
    f.move(c.t(), "DONE", "ARCHIVED", summary == null ? note : note + "：" + summary);
    n.emit("N11", c.p(), "ISSUE", id, "任务已完成：" + c.t().get("name"), null, notifyAll(c));
    return detail(id);
  }

  @PostMapping("/tasks/{id}/complete")
  public Map<String, Object> complete(@PathVariable long id, @RequestBody Complete in) {
    var c = write(id, in.revision());
    requireTesting(c);
    var t = c.t();
    allow(a.executes(c.w(), t));
    require(!general(t), "事务任务请直接完成，无需提测");
    require("DEV".equals(c.status()), "只有执行中的任务可以确认完成");
    if (f.caseCount(id) == 0) {
      require(false, "请先创建测试用例");
    }
    noBlocker(id);
    String summary = text(in.summary(), 5000, "完成说明", true);
    var chosen = outputs.select(c.p(),id,in.outputIds(),in.outputs(),in.links());
    var links = chosen.values();
    var files = f.files(c.p(), in.fileIds());
    Long tester = in.testerId();
    boolean auto = Boolean.TRUE.equals(in.auto()) || tester == null;
    if (auto) {
      var list = testers(c.p(), id, t.get("owner_id"));
      require(!list.isEmpty(), "项目中没有可分配的测试人员，请指定");
      tester = num(list.getFirst().get("user_id"));
    } else {
      var collabs = d.db.queryForList("SELECT user_id FROM issue_collaborator WHERE issue_id=?", Long.class, id);
      tester(c.p(), c.w(), tester, num0(t.get("owner_id")), collabs);
    }
    int round = ((Number) t.get("test_round")).intValue() + 1;
    var snapshot = new ArrayList<Object>();
    for (long cid : d.db.queryForList("SELECT id FROM issue_case WHERE issue_id=? AND deleted=0 ORDER BY seq,id", Long.class, id))
      snapshot.add(snapshotOf(cid));
    long rid = SnowflakeIdGenerator.nextId();
    try {
      d.db.update(
          "INSERT INTO issue_test_round(id,project_id,issue_id,round_no,submitter_id,summary,links,tester_id,auto_assigned,case_snapshot)"
              + " VALUES(?,?,?,?,?,?,?,?,?,?)",
          rid, c.p(), id, round, d.uid(), summary, JSON.writeValueAsString(links), tester, auto, JSON.writeValueAsString(snapshot));
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
    for (Long oid : chosen.keySet())
      d.db.update("INSERT INTO round_output(round_id,output_id) VALUES(?,?)",rid,oid);
    for (Long file : files) d.db.update("INSERT INTO issue_round_file(round_id,file_id) VALUES(?,?)", rid, file);
    d.db.update("UPDATE issue SET test_round=?,tester_id=? WHERE id=?", round, tester, id);
    f.move(f.task(id, true), "TEST", "WAIT_TEST", "确认完成，第 " + round + " 轮测试，测试人：" + nick(tester) + (auto ? "（自动分配）" : ""));
    n.emit("N08", c.p(), "ISSUE", id, "任务等待你测试：" + t.get("name"), "第 " + round + " 轮", List.of(tester));
    return detail(id);
  }

  @PostMapping("/tasks/{id}/test/start")
  public Map<String, Object> startTest(@PathVariable long id, @RequestBody Rev in) {
    var c = write(id, in.revision());
    requireTesting(c);
    allow(a.tests(c.w(), c.t()) && (Access.is(c.t().get("tester_id"), d.uid()) || c.w().pm()));
    require("WAIT_TEST".equals(c.status()), "任务不在待测试状态");
    d.db.update("UPDATE issue_test_round SET started_at=NOW() WHERE issue_id=? AND round_no=?", id, c.t().get("test_round"));
    f.move(c.t(), "TEST", "TESTING", "开始第 " + c.t().get("test_round") + " 轮测试");
    return detail(id);
  }

  public record Result(Long caseId, String result, String actual, List<Long> fileIds) {}

  public record Results(Integer revision, List<Result> results) {}

  Map<String, Object> testing(Ctx c) {
    allow(a.tests(c.w(), c.t()) && (Access.is(c.t().get("tester_id"), d.uid()) || c.w().pm()));
    require("TESTING".equals(c.status()), "任务不在测试中");
    return d.one("SELECT * FROM issue_test_round WHERE issue_id=? AND round_no=? FOR UPDATE", c.id(), c.t().get("test_round"));
  }

  Set<String> snapshotIds(Map<String, Object> round) {
    var ids = new HashSet<String>();
    var list = (List<?>) parse(round.get("case_snapshot"));
    if (list != null) for (Object o : list) ids.add("" + ((Map<?, ?>) o).get("id"));
    return ids;
  }

  void saveResults(Ctx c, Map<String, Object> round, List<Result> results) {
    if (results == null) return;
    var ids = snapshotIds(round);
    // 改派后表单会回传整轮结果。保留未改动用例的原执行人。
    var saved = new HashMap<Long,Map<String,Object>>();
    for (var old : d.db.queryForList("SELECT case_id,result,actual,files FROM issue_case_result WHERE round_id=?", round.get("id")))
      saved.put(num(old.get("case_id")), old);
    for (var r : results) {
      require(r.caseId() != null && ids.contains(r.caseId().toString()), "用例不在本轮测试范围内");
      if (r.result() == null) continue;
      require(Set.of("PASS", "FAIL", "BLOCKED").contains(r.result()), "请选择测试结果");
      String actual = text(r.actual(), 5000, "实际结果", !"PASS".equals(r.result()));
      var files = f.files(c.p(), r.fileIds());
      var old = saved.remove(r.caseId());
      var fileIds = files.stream().map(Object::toString).toList();
      if (old != null && r.result().equals(old.get("result")) && Objects.equals(actual,old.get("actual"))
          && fileIds.equals(parse(old.get("files")))) continue;
      try {
        d.db.update(
            "REPLACE INTO issue_case_result(round_id,case_id,result,actual,files,tester_id,updated_at) VALUES(?,?,?,?,?,?,NOW())",
            round.get("id"), r.caseId(), r.result(), actual, JSON.writeValueAsString(fileIds), d.uid());
      } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
        throw new IllegalStateException(e);
      }
    }
  }

  @PutMapping("/tasks/{id}/test/results")
  public Map<String, Object> saveTest(@PathVariable long id, @RequestBody Results in) {
    var c = write(id, in.revision());
    requireTesting(c);
    var round = testing(c);
    saveResults(c, round, in.results());
    bump(c);
    return detail(id);
  }

  @PostMapping("/tasks/{id}/test/conclude")
  public Map<String, Object> conclude(@PathVariable long id, @RequestBody Results in) {
    var c = write(id, in.revision());
    requireTesting(c);
    var t = c.t();
    var round = testing(c);
    saveResults(c, round, in.results());
    var ids = snapshotIds(round);
    var results = d.db.queryForList("SELECT r.case_id,r.result,r.actual FROM issue_case_result r WHERE r.round_id=?", round.get("id"));
    var done = new HashSet<String>();
    for (var r : results) done.add("" + r.get("case_id"));
    require(done.containsAll(ids), "还有 " + ids.stream().filter(x -> !done.contains(x)).count() + " 条用例没有填写结果");
    var failed = results.stream().filter(r -> ids.contains("" + r.get("case_id")) && !"PASS".equals(r.get("result"))).toList();
    boolean pass = failed.isEmpty();
    d.db.update("UPDATE issue_test_round SET conclusion=?,concluded_at=NOW() WHERE id=?", pass ? "PASS" : "FAIL", round.get("id"));
    int no = ((Number) t.get("test_round")).intValue();
    if (pass) {
      f.move(t, "TEST", "WAIT_ARCHIVE", "第 " + no + " 轮测试通过");
      var to = new ArrayList<Object>(n.pms(c.p()));
      n.emit("N10", c.p(), "ISSUE", id, "任务测试通过，等待归档：" + t.get("name"), "第 " + no + " 轮", to);
      n.emit("N10", c.p(), "ISSUE", id, "任务测试通过：" + t.get("name"), "第 " + no + " 轮，等待项目经理归档", n.participants(id));
    } else {
      var names = new StringBuilder();
      for (var r : failed) {
        var name = d.db.queryForList("SELECT name FROM issue_case WHERE id=?", String.class, r.get("case_id"));
        names.append("\n· ").append(name.isEmpty() ? r.get("case_id") : name.getFirst()).append("（")
            .append("FAIL".equals(r.get("result")) ? "不通过" : "受阻").append("）：").append(r.get("actual"));
      }
      String summary = "第 " + no + " 轮测试不通过，共 " + failed.size() + " 条：" + names;
      f.move(t, "DEV", null, summary.length() > 2000 ? summary.substring(0, 2000) : summary);
      var to = new ArrayList<Object>(n.participants(id));
      to.add(t.get("created_by_user_id"));
      n.emit("N09", c.p(), "ISSUE", id, "任务测试不通过：" + t.get("name"), summary, to);
    }
    return detail(id);
  }

  public record Tester(Integer revision, Long testerId, String reason) {}

  @PostMapping("/tasks/{id}/tester")
  public Map<String, Object> changeTester(@PathVariable long id, @RequestBody Tester in) {
    var c = write(id, in.revision());
    requireTesting(c);
    allow(a.assignsTester(c.w(), c.t()));
    require(Set.of("WAIT_TEST", "TESTING").contains(c.status()), "只有待测试或测试中的任务可以改派测试人");
    var collabs = d.db.queryForList("SELECT user_id FROM issue_collaborator WHERE issue_id=?", Long.class, id);
    require(in.testerId() != null, "请选择测试人");
    tester(c.p(), c.w(), in.testerId(), num0(c.t().get("owner_id")), collabs);
    require(!Objects.equals(num0(c.t().get("tester_id")), in.testerId()), "新测试人与当前测试人相同");
    String reason = text(in.reason(), 500, "改派原因", true);
    f.change(id, "tester", nick(c.t().get("tester_id")), nick(in.testerId()), reason);
    d.db.update("UPDATE issue SET tester_id=? WHERE id=?", in.testerId(), id);
    d.db.update("UPDATE issue_test_round SET tester_id=?,auto_assigned=0 WHERE issue_id=? AND round_no=?", in.testerId(), id, c.t().get("test_round"));
    n.emit("N08", c.p(), "ISSUE", id, "任务等待你测试：" + c.t().get("name"), "测试人改派：" + reason, List.of(in.testerId()));
    bump(c);
    return detail(id);
  }

  // ======================= 归档、驳回、重开、取消 =======================

  List<Object> notifyAll(Ctx c) {
    var to = new ArrayList<Object>(n.participants(c.id()));
    to.add(c.t().get("created_by_user_id"));
    return to;
  }

  @PostMapping("/tasks/{id}/archive")
  public Map<String, Object> archive(@PathVariable long id, @RequestBody Note in) {
    var c = write(id, in.revision());
    requireTesting(c);
    allow(a.archives(c.w()));
    require("WAIT_ARCHIVE".equals(c.status()), "任务不在待归档状态");
    String note = text(in.note(), 1000, "归档意见", false);
    d.db.update("UPDATE issue SET archived_by=?,archived_at=NOW() WHERE id=?", d.uid(), id);
    f.move(c.t(), "DONE", "ARCHIVED", note == null ? "归档" : "归档：" + note);
    n.emit("N11", c.p(), "ISSUE", id, "任务已归档：" + c.t().get("name"), note, notifyAll(c));
    return detail(id);
  }

  @PostMapping("/tasks/{id}/reject")
  public Map<String, Object> reject(@PathVariable long id, @RequestBody Reason in) {
    var c = write(id, in.revision());
    requireTesting(c);
    allow(a.archives(c.w()));
    require("WAIT_ARCHIVE".equals(c.status()), "任务不在待归档状态");
    String reason = text(in.reason(), 1000, "驳回原因", true);
    f.move(c.t(), "DEV", null, "驳回：" + reason);
    n.emit("N11", c.p(), "ISSUE", id, "任务被驳回：" + c.t().get("name"), reason, notifyAll(c));
    return detail(id);
  }

  @PostMapping("/tasks/{id}/reopen")
  public Map<String, Object> reopen(@PathVariable long id, @RequestBody Reason in) {
    var c = write(id, in.revision());
    allow(a.archives(c.w()));
    require("ARCHIVED".equals(c.status()), "只有已归档的任务可以重新打开");
    String reason = text(in.reason(), 1000, "重新打开原因", true);
    d.db.update("UPDATE issue SET archived_by=NULL,archived_at=NULL WHERE id=?", id);
    d.invalidate(id);
    f.move(c.t(), "DEV", null, "重新打开：" + reason);
    n.emit("N11", c.p(), "ISSUE", id, "任务被重新打开：" + c.t().get("name"), reason, notifyAll(c));
    return detail(id);
  }

  @PostMapping("/tasks/{id}/cancel")
  public Map<String, Object> cancel(@PathVariable long id, @RequestBody Reason in) {
    var c = write(id, in.revision());
    allow(a.cancels(c.w(), c.t()));
    require(OPEN.contains(c.status()), "任务已归档或已取消");
    String reason = text(in.reason(), 500, "取消原因", true);
    d.db.update("UPDATE issue SET cancel_reason=? WHERE id=?", reason, id);
    f.move(c.t(), "DONE", "CANCELLED", "取消：" + reason);
    n.emit("N11", c.p(), "ISSUE", id, "任务已取消：" + c.t().get("name"), reason, notifyAll(c));
    return detail(id);
  }

  /** 任务详情中的「需求设计」页签：需求公开设计，或当前用户能查看需求时返回最新归档版本。 */
  @GetMapping("/tasks/{id}/design")
  public Map<String, Object> design(@PathVariable long id) {
    var c = ctx(id, false);
    require(c.t().get("requirement_id") != null, "内部安排没有需求设计");
    var r = d.one("SELECT id,name,design_version,design_public FROM issue WHERE id=?", c.t().get("requirement_id"));
    boolean pub = Boolean.TRUE.equals(r.get("design_public")) || "1".equals("" + r.get("design_public"));
    allow(pub || a.seesRequirement(c.w(), r));
    var m = new LinkedHashMap<String, Object>();
    m.put("requirement_name", r.get("name"));
    m.put("version", r.get("design_version"));
    m.put("changed_from", c.t().get("design_changed_from"));
    var rows = d.db.queryForList(
        "SELECT x.id,x.version,x.content,x.change_note,x.reviewed_at,u.nickname author_name FROM requirement_design x"
            + " LEFT JOIN user u ON u.id=x.author_id WHERE x.requirement_id=? AND x.state='APPROVED' ORDER BY x.version DESC LIMIT 1",
        r.get("id"));
    if (!rows.isEmpty()) {
      m.putAll(Access.out(rows.getFirst()));
      m.put("files", f.fileRows("requirement_design_file", "design_id", rows.getFirst().get("id")));
    }
    return m;
  }

  // ======================= 时间轴与测试记录 =======================

  @GetMapping("/tasks/{id}/rounds")
  public List<Map<String, Object>> rounds(@PathVariable long id) {
    var c = ctx(id, false);
    requireTesting(c);
    var list = new ArrayList<Map<String, Object>>();
    for (var x : d.db.queryForList(
        "SELECT x.*,su.nickname submitter_name,tu.nickname tester_name FROM issue_test_round x LEFT JOIN user su ON su.id=x.submitter_id"
            + " LEFT JOIN user tu ON tu.id=x.tester_id WHERE x.issue_id=? ORDER BY x.round_no DESC",
        id)) list.add(round(x));
    return list;
  }

  static Map<String, Object> item(String kind, Object at, Object actor, Object actorId, Object... kv) {
    var m = new LinkedHashMap<String, Object>();
    m.put("kind", kind);
    m.put("at", at);
    m.put("actor_name", actor);
    m.put("actor_id", actorId == null ? null : actorId.toString());
    for (int i = 0; i + 1 < kv.length; i += 2) m.put("" + kv[i], kv[i + 1]);
    return m;
  }

  @GetMapping("/tasks/{id}/timeline")
  public List<Map<String, Object>> timeline(@PathVariable long id) {
    var timelineCtx = ctx(id, false);
    var list = new ArrayList<Map<String, Object>>();
    for (var r : d.db.queryForList(
        "SELECT x.*,u.nickname,m.name milestone_name FROM issue_progress x LEFT JOIN user u ON u.id=x.author_id"
            + " LEFT JOIN issue_milestone m ON m.id=x.milestone_id WHERE x.issue_id=?", id)) {
      boolean withdrawn = r.get("withdrawn_at") != null;
      list.add(item(r.get("kind").toString(), r.get("created_at"), r.get("nickname"), r.get("author_id"),
          "id", r.get("id").toString(), "content", withdrawn ? null : r.get("content"), "milestone_name", r.get("milestone_name"),
          "withdrawn", withdrawn, "files", withdrawn ? List.of() : f.fileRows("issue_progress_file", "progress_id", r.get("id"))));
    }
    for (var r : d.db.queryForList(
        "SELECT c.content,c.created_time,c.created_by_user_id,u.nickname FROM comment c LEFT JOIN user u ON u.id=c.created_by_user_id WHERE c.issue_id=?", id))
      list.add(item("COMMENT", r.get("created_time"), r.get("nickname"), r.get("created_by_user_id"), "content", r.get("content"), "legacy", true));
    for (var r : d.db.queryForList(
        "SELECT h.*,u.nickname FROM issue_stage_history h LEFT JOIN user u ON u.id=h.actor WHERE h.issue_id=?", id))
      list.add(item("FLOW", r.get("created_at"), r.get("nickname"), r.get("actor"), "from", r.get("old_stage"), "to", r.get("new_stage"), "note", r.get("note")));
    for (var r : d.db.queryForList("SELECT c.*,u.nickname FROM issue_change c LEFT JOIN user u ON u.id=c.actor WHERE c.issue_id=?", id))
      list.add(item("CHANGE", r.get("created_at"), r.get("nickname"), r.get("actor"), "field", r.get("field"), "old_value", r.get("old_value"),
          "new_value", r.get("new_value"), "reason", r.get("reason")));
    for (var r : d.db.queryForList(
        "SELECT x.id,x.round_no,x.conclusion,x.concluded_at,x.tester_id,u.nickname FROM issue_test_round x LEFT JOIN user u ON u.id=x.tester_id"
            + " WHERE x.issue_id=? AND x.concluded_at IS NOT NULL", id))
      list.add(item("TEST", r.get("concluded_at"), r.get("nickname"), r.get("tester_id"), "round_id", r.get("id").toString(),
          "round_no", r.get("round_no"), "conclusion", r.get("conclusion")));
    for (var r : d.db.queryForList(
        "SELECT b.*,u.nickname,ru.nickname resolver FROM issue_blocker b LEFT JOIN user u ON u.id=b.actor LEFT JOIN user ru ON ru.id=b.resolved_by WHERE b.issue_id=?", id)) {
      list.add(item("BLOCK", r.get("created_at"), r.get("nickname"), r.get("actor"), "content", r.get("reason")));
      if (r.get("closed_at") != null)
        list.add(item("UNBLOCK", r.get("closed_at"), r.get("resolver"), r.get("resolved_by"), "content", r.get("resolution")));
    }
    if (direct(timelineCtx.t())) list.removeIf(x -> "TEST".equals(x.get("kind"))
        || "TEST".equals(x.get("from")) || "TEST".equals(x.get("to")) || "tester".equals(x.get("field")));
    list.sort(Comparator.comparing((Map<String, Object> m) -> time(m.get("at")), Comparator.nullsLast(Comparator.naturalOrder())).reversed());
    return list;
  }
}
