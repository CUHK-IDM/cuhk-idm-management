package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import java.time.*;
import java.util.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** V3 看板、任务列表、项目总览、时间轴、我的任务和站内通知。 */
@RestController
@Transactional(isolation = Isolation.READ_COMMITTED)
public class WorkApi {
  final Delivery d;
  final Access a;
  final TaskApi tasks;
  final Notifier n;

  public WorkApi(Delivery d, Access a, TaskApi tasks, Notifier n) {
    this.d = d;
    this.a = a;
    this.tasks = tasks;
    this.n = n;
  }

  // ---------- 迭代 ----------

  List<Map<String, Object>> sprints(long p) {
    return Access.out(
        d.db.queryForList(
            "SELECT id,name,goal,start_date,end_date,"
                + " CASE WHEN start_date IS NULL OR start_date>NOW() THEN 'PLANNED' WHEN end_date IS NOT NULL AND end_date<NOW() THEN 'ENDED' ELSE 'ACTIVE' END state"
                + " FROM sprint WHERE project_id=? AND backlog=0 ORDER BY start_date IS NULL,start_date,id",
            p));
  }

  /** 当前迭代：进行中里开始最早的；没有则取下一个未开始的；再没有取最后一个。 */
  static String current(List<Map<String, Object>> sprints) {
    for (var s : sprints) if ("ACTIVE".equals(s.get("state"))) return "" + s.get("id");
    for (var s : sprints) if ("PLANNED".equals(s.get("state"))) return "" + s.get("id");
    return sprints.isEmpty() ? null : "" + sprints.getLast().get("id");
  }

  /** 表单下拉：迭代、当前迭代、小组、可拆解任务的需求（有权限时）。 */
  @GetMapping("/projects/{p}/options")
  public Map<String, Object> options(@PathVariable long p) {
    var w = a.read(p);
    var sprints = sprints(p);
    var m = new LinkedHashMap<String, Object>();
    m.put("sprints", sprints);
    m.put("currentSprintId", current(sprints));
    m.put("canGeneral", a.createsTask(w, null, null) || (w.formal() && w.lead()));
    m.put("projectCode", d.one("SELECT code FROM project WHERE id=?", p).get("code"));
    m.put("teams", Access.out(d.db.queryForList("SELECT id,name FROM project_team WHERE project_id=? ORDER BY name", p)));
    m.put(
        "requirements",
        a.seesRequirements(w)
            ? Access.out(
                d.db.queryForList(
                    "SELECT r.id,CONCAT(p.code,'-',r.code) code,r.name,r.requirement_status status,r.sprint_id,r.created_by_user_id,r.due_time"
                        + " FROM issue r JOIN project p ON p.id=r.project_id WHERE r.project_id=? AND r.type='REQUIREMENT'"
                        + " AND r.requirement_status IN ('DESIGNED','IN_PROGRESS','DONE') ORDER BY r.code DESC",
                    p))
            : List.of());
    m.put("settings", tasks.settings(p));
    return m;
  }

  /** 全部用例：只读汇总，可按迭代、需求筛选。 */
  @GetMapping("/projects/{p}/cases")
  public List<Map<String, Object>> cases(
      @PathVariable long p, @RequestParam(required = false) Long sprintId, @RequestParam(required = false) String requirementId) {
    var w=a.read(p);
    allow(a.testing(p));
    if(requirementId!=null) {
      allow(a.seesRequirements(w));
      if(!"INTERNAL".equals(requirementId))
        allow(a.seesRequirement(w,d.one("SELECT design_version FROM issue WHERE project_id=? AND type='REQUIREMENT' AND id=?",p,num(requirementId))));
    }
    var list = new ArrayList<Map<String, Object>>();
    for (var r : d.db.queryForList(
        """
SELECT c.id,c.name,c.precondition,c.steps,c.expected,c.importance,c.added_in_test,t.id task_id,CONCAT(p.code,'-',t.code) task_code,t.name task_name,
r.name requirement_name,r.design_version,s.name sprint_name,
(SELECT x.result FROM issue_case_result x JOIN issue_test_round o ON o.id=x.round_id WHERE x.case_id=c.id ORDER BY o.round_no DESC LIMIT 1) last_result
FROM issue_case c JOIN issue t ON t.id=c.issue_id AND t.project_id=c.project_id AND t.type<>'REQUIREMENT'
JOIN project p ON p.id=t.project_id JOIN sprint s ON s.id=t.sprint_id AND s.project_id=t.project_id
LEFT JOIN issue r ON r.id=t.requirement_id AND r.project_id=t.project_id
WHERE c.project_id=? AND c.deleted=0 AND COALESCE(t.sub_status,'')<>'CANCELLED' AND (? IS NULL OR t.sprint_id=?)
AND (? IS NULL OR (?='INTERNAL' AND t.requirement_id IS NULL) OR t.requirement_id=?)
ORDER BY t.code DESC,c.seq LIMIT 3000
""",
        p, sprintId, sprintId, requirementId, requirementId, "INTERNAL".equals(requirementId) || requirementId == null ? null : num(requirementId))) {
      var m = new LinkedHashMap<>(Access.out(r));
      if (r.get("design_version")==null || !a.seesRequirement(w,r)) m.remove("requirement_name");
      m.remove("design_version");
      m.put("steps", TaskApi.parse(r.get("steps")));
      list.add(m);
    }
    return list;
  }

  // ---------- 任务列表与看板 ----------

  @GetMapping("/projects/{p}/tasks")
  public Map<String, Object> list(
      @PathVariable long p,
      @RequestParam(required = false) Long sprintId,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) Long ownerId,
      @RequestParam(required = false) Long teamId,
      @RequestParam(required = false) String requirementId,
      @RequestParam(required = false) Boolean mine,
      @RequestParam(required = false) String flag,
      @RequestParam(required = false) String keyword) {
    var w = a.read(p);
    var where = new StringBuilder("t.project_id=? AND t.type<>'REQUIREMENT'");
    var args = new ArrayList<Object>(List.of(p));
    if (sprintId != null) {
      where.append(" AND t.sprint_id=?");
      args.add(sprintId);
    }
    if (ownerId != null) {
      where.append(" AND t.owner_id=?");
      args.add(ownerId);
    }
    if (teamId != null) {
      where.append(" AND t.team_id=?");
      args.add(teamId);
    }
    if ("INTERNAL".equals(requirementId)) where.append(" AND t.requirement_id IS NULL");
    else if (requirementId != null && !requirementId.isBlank()) {
      where.append(" AND t.requirement_id=?");
      args.add(num(requirementId));
    }
    if (Boolean.TRUE.equals(mine)) {
      where.append(" AND (t.owner_id=? OR t.tester_id=? OR EXISTS(SELECT 1 FROM issue_collaborator c WHERE c.issue_id=t.id AND c.user_id=?))");
      args.addAll(List.of(w.user(), w.user(), w.user()));
    }
    if (keyword != null && !keyword.isBlank()) {
      where.append(" AND LOCATE(?,CONCAT(p.code,'-',t.code,' ',t.name))>0");
      args.add(keyword.trim());
    }
    where.append(" ORDER BY t.code DESC LIMIT 2000");
    var rows = tasks.previewRows(p, where.toString(), args.toArray());
    var out = new ArrayList<Map<String, Object>>();
    for (var r : rows) {
      if (status != null && !status.isBlank() && !Arrays.asList(status.split(",")).contains("" + r.get("status"))) continue;
      if (flag != null && !flag(r, flag)) continue;
      out.add(r);
    }
    return Map.of("tasks", out, "sprints", sprints(p));
  }

  static boolean flag(Map<String, Object> r, String flag) {
    return switch (flag) {
      case "overdue" -> num(r.get("overdue_days")) > 0;
      case "dueSoon" -> num(r.get("due_in_days")) >= 0;
      case "blocked" -> Boolean.TRUE.equals(r.get("blocked"));
      case "stale" -> num(r.get("stale_days")) > 0;
      case "noCase" -> !TaskApi.direct(r) && num(r.get("case_count")) == 0 && TaskApi.OPEN.contains("" + r.get("status"));
      case "risk" -> num(r.get("overdue_days")) > 0 || Boolean.TRUE.equals(r.get("blocked")) || num(r.get("stale_days")) > 0;
      default -> true;
    };
  }

  /** 一轮一个报告。按实际录入人统计贡献，改派不覆盖历史执行人。 */
  @GetMapping("/projects/{p}/output-feed")
  public Map<String,Object> outputFeed(@PathVariable long p) {
    a.readOutputs(p);
    if (!a.testing(p)) return Map.of("outputs", tasks.outputs(p), "reports", List.of());
    var reports = Access.out(d.db.queryForList("""
        SELECT r.id,r.issue_id,r.round_no,r.concluded_at created_at,r.conclusion,
          t.sprint_id,s.name sprint_name,t.name task_name,CONCAT(p.code,'-',t.code) task_code,
          r.tester_id,u.nickname tester_name,JSON_LENGTH(r.case_snapshot) total,
          cr.tester_id author_id,v.nickname author_name,COUNT(cr.case_id) executed,
          SUM(cr.result='PASS') passed,SUM(cr.result='BLOCKED') blocked
        FROM issue_test_round r JOIN issue t ON t.id=r.issue_id AND t.project_id=r.project_id
        JOIN project p ON p.id=t.project_id LEFT JOIN sprint s ON s.id=t.sprint_id AND s.project_id=t.project_id
        LEFT JOIN user u ON u.id=r.tester_id LEFT JOIN issue_case_result cr ON cr.round_id=r.id
        LEFT JOIN user v ON v.id=cr.tester_id
        WHERE r.project_id=? AND t.type<>'REQUIREMENT' AND COALESCE(t.sub_status,'')<>'CANCELLED'
          AND r.concluded_at IS NOT NULL AND r.conclusion IN ('PASS','FAIL')
        GROUP BY r.id,cr.tester_id,v.nickname
        ORDER BY r.concluded_at DESC,r.id DESC
        """,p));
    return Map.of("outputs",tasks.outputs(p),"reports",reports);
  }

  @GetMapping("/projects/{p}/output-feed/reports/{id}")
  public Map<String,Object> report(@PathVariable long p, @PathVariable long id) {
    a.readOutputs(p);
    allow(a.testing(p));
    var round = d.one("""
        SELECT r.case_snapshot FROM issue_test_round r
        JOIN issue t ON t.id=r.issue_id AND t.project_id=r.project_id
        WHERE r.project_id=? AND r.id=? AND t.type<>'REQUIREMENT' AND COALESCE(t.sub_status,'')<>'CANCELLED'
          AND r.concluded_at IS NOT NULL AND r.conclusion IN ('PASS','FAIL')
        """,p,id);
    var rows = d.db.queryForList("""
        SELECT cr.case_id,cr.result,cr.actual,u.nickname tester_name
        FROM issue_case_result cr LEFT JOIN user u ON u.id=cr.tester_id WHERE cr.round_id=?
        """,id);
    return Map.of("case_snapshot",TaskApi.parse(round.get("case_snapshot")),"results",Access.out(rows));
  }

  /** 只读交付视图。从可见任务出发，零链接任务也保留，不加载需求、测试正文和附件。 */
  @GetMapping("/projects/{p}/output-summary")
  public Map<String,Object> outputSummary(@PathVariable long p) {
    var w = a.readOutputs(p);
    allow(w.admin() || w.realPm() || w.has("LEAD"));
    var plan = sprints(p);
    var result = new LinkedHashMap<String,Object>();
    result.put("sprints",plan);
    result.put("currentSprintId",current(plan));
    result.put("tasks",Access.out(d.db.queryForList("""
        SELECT t.id,CONCAT(p.code,'-',t.code) code,t.name,t.team_id,t.owner_id,u.nickname owner_name,
          IF(s.backlog=1,NULL,s.id) sprint_id,s.name sprint_name,g.stage,t.sub_status,
          (SELECT GROUP_CONCAT(c.user_id) FROM issue_collaborator c WHERE c.issue_id=t.id) collaborator_ids
        FROM issue t JOIN project p ON p.id=t.project_id JOIN issue_group g ON g.id=t.issue_group_id
        JOIN sprint s ON s.id=t.sprint_id AND s.project_id=t.project_id LEFT JOIN user u ON u.id=t.owner_id
        WHERE t.project_id=? AND t.type<>'REQUIREMENT' AND COALESCE(t.sub_status,'')<>'CANCELLED'
        ORDER BY t.last_progress_at DESC,t.id DESC
        """,p)));
    result.put("outputs",tasks.outputs(p));
    if (!a.testing(p)) {
      result.put("rounds", List.of());
      result.put("executions", List.of());
      return result;
    }
    result.put("rounds",Access.out(d.db.queryForList("""
        SELECT r.id,r.issue_id,r.round_no,r.tester_id,u.nickname tester_name,r.created_at,r.started_at,
          r.concluded_at,r.conclusion,JSON_LENGTH(r.case_snapshot) total,
          (SELECT GROUP_CONCAT(ro.output_id) FROM round_output ro JOIN task_output o
            ON o.id=ro.output_id AND o.project_id=r.project_id AND o.issue_id=r.issue_id
            WHERE ro.round_id=r.id) output_ids
        FROM issue_test_round r JOIN issue t ON t.id=r.issue_id AND t.project_id=r.project_id
        LEFT JOIN user u ON u.id=r.tester_id
        WHERE r.project_id=? AND t.type<>'REQUIREMENT' AND COALESCE(t.sub_status,'')<>'CANCELLED'
        ORDER BY r.round_no DESC
        """,p)));
    result.put("executions",Access.out(d.db.queryForList("""
        SELECT cr.round_id,cr.tester_id,u.nickname tester_name,COUNT(*) executed,
          SUM(cr.result='PASS') passed,SUM(cr.result='BLOCKED') blocked
        FROM issue_case_result cr JOIN issue_test_round r ON r.id=cr.round_id
        JOIN issue t ON t.id=r.issue_id AND t.project_id=r.project_id LEFT JOIN user u ON u.id=cr.tester_id
        WHERE r.project_id=? AND t.type<>'REQUIREMENT' AND COALESCE(t.sub_status,'')<>'CANCELLED'
        GROUP BY cr.round_id,cr.tester_id,u.nickname
        """,p)));
    return result;
  }

  @GetMapping("/projects/{p}/board")
  public Map<String, Object> board(
      @PathVariable long p, @RequestParam(required = false) String sprintId, @RequestParam(required = false) Boolean allArchived) {
    var w = a.read(p);
    var sprints = sprints(p);
    String sid = sprintId == null || sprintId.isBlank() ? current(sprints) : sprintId;
    var m = new LinkedHashMap<String, Object>();
    m.put("sprints", sprints);
    m.put("sprintId", sid == null ? "ALL" : sid);
    String where =
        "t.project_id=? AND t.type<>'REQUIREMENT' AND COALESCE(t.sub_status,'')<>'CANCELLED'"
            + (sid == null || "ALL".equals(sid) ? "" : " AND (s.backlog=1 OR t.sprint_id=" + num(sid) + ")")
            + (Boolean.TRUE.equals(allArchived) ? "" : " AND (g.stage<>'DONE' OR t.archived_at IS NULL OR t.archived_at>=DATE_SUB(NOW(),INTERVAL 7 DAY))")
            + " ORDER BY t.priority='CRITICAL' DESC,t.due_time IS NULL,t.due_time,t.code";
    var cards = tasks.previewRows(p, where, p);
    for (var card : cards) {
      boolean participant = Access.is(card.get("owner_id"), w.user())
          || ((List<?>) card.get("collaborator_ids")).contains(String.valueOf(w.user()));
      card.put("can_finish", TaskApi.direct(card) && Set.of("TODO", "DEV").contains(card.get("status"))
          && w.formal() && (w.pm() || !w.restricted() || participant));
    }
    m.put("tasks", cards);
    m.put("canCreate", a.createsTask(w, null, null) || (w.formal() && (w.lead() || w.product())));
    m.put("teams", Access.out(d.db.queryForList("SELECT id,name FROM project_team WHERE project_id=? ORDER BY name", p)));
    return m;
  }

  // ---------- 项目总览 ----------

  @GetMapping("/projects/{p}/overview")
  public Map<String, Object> overview(@PathVariable long p, @RequestParam(required = false) String sprintId) {
    var w = a.read(p);
    allow(a.seesRequirements(w));
    var sprints = sprints(p);
    String sid = sprintId == null || sprintId.isBlank() ? current(sprints) : sprintId;
    var all = tasks.rows(p, "t.project_id=? AND t.type<>'REQUIREMENT' AND COALESCE(t.sub_status,'')<>'CANCELLED' ORDER BY t.due_time", p);
    var o = new LinkedHashMap<String, Object>();
    o.put("sprints", sprints);
    o.put("sprintId", sid);
    // ① 指标
    var sprint = sprints.stream().filter(s -> ("" + s.get("id")).equals(sid)).findFirst().orElse(null);
    var inSprint = all.stream().filter(t -> ("" + t.get("sprint_id")).equals(sid)).toList();
    long archived = inSprint.stream().filter(t -> "ARCHIVED".equals(t.get("status"))).count();
    double timePct = 0;
    if (sprint != null && sprint.get("start_date") != null && sprint.get("end_date") != null) {
      var st = TaskApi.time(sprint.get("start_date"));
      var en = TaskApi.time(sprint.get("end_date"));
      long total = Math.max(1, Duration.between(st, en).toHours());
      timePct = Math.max(0, Math.min(1, Duration.between(st, LocalDateTime.now()).toHours() / (double) total));
    }
    var metrics = new LinkedHashMap<String, Object>();
    metrics.put("sprintTotal", inSprint.size());
    metrics.put("sprintArchived", archived);
    metrics.put("timePct", Math.round(timePct * 100));
    metrics.put("overdue", all.stream().filter(t -> num(t.get("overdue_days")) > 0).count());
    metrics.put("dueSoon", all.stream().filter(t -> num(t.get("due_in_days")) >= 0).count());
    metrics.put("waitTest", all.stream().filter(t -> "WAIT_TEST".equals(t.get("status"))).count());
    metrics.put("testing", all.stream().filter(t -> "TESTING".equals(t.get("status"))).count());
    metrics.put("testWaitLong", all.stream().filter(t -> "WAIT_TEST".equals(t.get("status")) && waited(t) >= 2).count());
    metrics.put("waitArchive", all.stream().filter(t -> "WAIT_ARCHIVE".equals(t.get("status"))).count());
    var req = d.db.queryForMap(
        "SELECT COALESCE(SUM(requirement_status='DESIGNING'),0) designing,COALESCE(SUM(requirement_status='REVIEWING'),0) reviewing,"
            + " COALESCE(SUM((p.design_review_enabled OR requirement_status='REVIEWING') AND requirement_status IN ('DESIGNING','REVIEWING') AND design_due<NOW()),0) design_overdue"
            + " FROM issue JOIN project p ON p.id=issue.project_id WHERE project_id=? AND type='REQUIREMENT'",
        p);
    metrics.putAll(Access.out(req));
    metrics.put("generalTotal", all.stream().filter(TaskApi::general).count());
    metrics.put("generalDone", all.stream().filter(t -> TaskApi.general(t) && "ARCHIVED".equals(t.get("status"))).count());
    o.put("metrics", Access.out(metrics));
    o.put("activity", recentActivity(p, null));
    // ③ 风险与待办
    var risks = new ArrayList<Map<String, Object>>();
    for (var t : all) {
      String s = "" + t.get("status");
      if (num(t.get("overdue_days")) > 0) risks.add(risk("OVERDUE", 1, t, "延期 " + t.get("overdue_days") + " 天"));
      if (Boolean.TRUE.equals(t.get("blocked"))) risks.add(risk("BLOCKED", 3, t, "存在未解除的阻塞"));
      if ("WAIT_ARCHIVE".equals(s)) risks.add(risk("WAIT_ARCHIVE", 2, t, "测试已通过，等待归档"));
      if ("WAIT_TEST".equals(s) && waited(t) >= 2) risks.add(risk("WAIT_TEST", 4, t, "待测试 " + waited(t) + " 天，测试人：" + t.get("tester_name")));
      if (!TaskApi.direct(t) && num(t.get("case_count")) == 0 && Set.of("TODO", "DEV").contains(s) && num(t.get("due_in_days")) >= 0)
        risks.add(risk("NO_CASE", 5, t, "没有测试用例，即将到期；创建者：" + t.get("creator_name")));
      if (num(t.get("stale_days")) > 0) risks.add(risk("STALE", 6, t, t.get("stale_days") + " 个工作日无进展"));
    }
    boolean leadOnly = !(w.admin() || w.pm() || w.product());
    for (var r : Access.out(d.db.queryForList(
        "SELECT r.id,CONCAT(p.code,'-',r.code) code,r.name,u.nickname owner_name,r.requirement_status,r.design_due,"
            + " DATEDIFF(NOW(),r.design_due) late_days FROM issue r JOIN project p ON p.id=r.project_id LEFT JOIN user u ON u.id=r.owner_id"
            + " WHERE r.project_id=? AND r.type='REQUIREMENT' AND r.requirement_status IN ('DESIGNING','REVIEWING')"
            + " AND ((p.design_review_enabled AND r.design_due<NOW()) OR r.requirement_status='REVIEWING')",
        p))) {
      if (leadOnly) break;
      var m = new LinkedHashMap<String, Object>();
      boolean late = r.get("design_due") != null && num(r.get("late_days")) > 0;
      m.put("kind", late ? "DESIGN_LATE" : "REVIEWING");
      m.put("level", late ? 1 : 2);
      m.put("target", "REQUIREMENT");
      m.put("id", r.get("id"));
      m.put("code", r.get("code"));
      m.put("name", r.get("name"));
      m.put("owner_name", r.get("owner_name"));
      m.put("text", late ? "需求设计逾期 " + r.get("late_days") + " 天" : "需求设计待评审");
      risks.add(m);
    }
    risks.sort(Comparator.comparingInt(x -> ((Number) x.get("level")).intValue()));
    o.put("risks", risks);
    // 本周日程
    LocalDate monday = LocalDate.now().with(DayOfWeek.MONDAY);
    var week = new ArrayList<Map<String, Object>>();
    for (int i = 0; i < 7; i++) {
      LocalDate day = monday.plusDays(i);
      var items = new ArrayList<Map<String, Object>>();
      for (var t : all) {
        var due = TaskApi.time(t.get("due_time"));
        if (due != null && due.toLocalDate().equals(day) && !"ARCHIVED".equals(t.get("status")))
          items.add(Map.of("kind", "TASK", "id", t.get("id"), "code", t.get("code"), "name", t.get("name"), "owner_name", String.valueOf(t.get("owner_name")), "status", t.get("status")));
      }
      for (var x : Access.out(d.db.queryForList(
          "SELECT m.id,m.name,m.done_at,t.id task_id,t.name task_name FROM issue_milestone m JOIN issue t ON t.id=m.issue_id"
              + " WHERE t.project_id=? AND m.planned_date=? AND COALESCE(t.sub_status,'')<>'CANCELLED'",
          p, day)))
        items.add(Map.of("kind", "NODE", "id", x.get("task_id"), "name", x.get("name") + "（" + x.get("task_name") + "）", "done", x.get("done_at") != null));
      week.add(Map.of("date", day.toString(), "items", items));
    }
    o.put("week", week);
    // ④ 人员负载
    var load = new ArrayList<Map<String, Object>>();
    for (var u : Access.out(d.db.queryForList(
        "SELECT m.user_id,u.nickname FROM project_member m JOIN user u ON u.id=m.user_id AND u.enabled=1 WHERE m.project_id=? AND m.role<>'GUEST' ORDER BY u.nickname",
        p))) {
      String uid = "" + u.get("user_id");
      var mine = all.stream().filter(t -> uid.equals("" + t.get("owner_id"))).toList();
      var m = new LinkedHashMap<String, Object>(u);
      m.put("todo", mine.stream().filter(t -> "TODO".equals(t.get("status"))).count());
      m.put("dev", mine.stream().filter(t -> "DEV".equals(t.get("status"))).count());
      m.put("testing", all.stream().filter(t -> uid.equals("" + t.get("tester_id")) && Set.of("WAIT_TEST", "TESTING").contains(t.get("status"))).count());
      m.put("overdue", mine.stream().filter(t -> num(t.get("overdue_days")) > 0).count());
      load.add(Access.out(m));
    }
    o.put("load", load);
    o.put("requirements", requirementProgress(p, leadOnly));
    return o;
  }

  static long waited(Map<String, Object> t) {
    var since = TaskApi.time(t.get("stage_since"));
    return since == null ? 0 : Duration.between(since, LocalDateTime.now()).toDays();
  }

  static Map<String, Object> risk(String kind, int level, Map<String, Object> t, String text) {
    var m = new LinkedHashMap<String, Object>();
    m.put("kind", kind);
    m.put("level", level);
    m.put("target", "ISSUE");
    m.put("id", t.get("id"));
    m.put("code", t.get("code"));
    m.put("name", t.get("name"));
    m.put("owner_name", t.get("owner_name"));
    m.put("tester_name", t.get("tester_name"));
    m.put("revision", t.get("revision"));
    m.put("text", text);
    return m;
  }

  List<Map<String, Object>> requirementProgress(long p, boolean leadOnly) {
    return Access.out(
        d.db.queryForList(
            """
SELECT r.id,CONCAT(p.code,'-',r.code) code,r.name,r.requirement_status status,IF((p.design_review_enabled OR r.requirement_status='REVIEWING'),r.due_time,NULL) due_time,IF((p.design_review_enabled OR r.requirement_status='REVIEWING'),r.design_due,NULL) design_due,r.created_time,r.sprint_id,
u.nickname owner_name,
(SELECT COUNT(*) FROM issue t WHERE t.requirement_id=r.id AND t.type<>'REQUIREMENT' AND COALESCE(t.sub_status,'')<>'CANCELLED') total,
(SELECT COUNT(*) FROM issue t WHERE t.requirement_id=r.id AND t.type<>'REQUIREMENT' AND t.sub_status='ARCHIVED') done,
(SELECT COUNT(*) FROM issue t JOIN issue_group g ON g.id=t.issue_group_id WHERE t.requirement_id=r.id AND t.type<>'REQUIREMENT'
  AND g.stage IN ('TODO','DEV') AND t.due_time<NOW()) overdue,
((p.design_review_enabled OR r.requirement_status='REVIEWING') AND r.requirement_status IN ('DESIGNING','REVIEWING') AND r.design_due<NOW()) design_overdue
FROM issue r JOIN project p ON p.id=r.project_id LEFT JOIN user u ON u.id=r.owner_id
WHERE r.project_id=? AND r.type='REQUIREMENT' AND r.requirement_status<>'CLOSED'
"""
                + (leadOnly ? " AND r.design_version>0" : "")
                + " ORDER BY FIELD(r.requirement_status,'REVIEWING','DESIGNING','IN_PROGRESS','DESIGNED','DONE'),r.code",
            p));
  }

  // ---------- 时间轴（甘特） ----------

  @GetMapping("/projects/{p}/timeline")
  public Map<String, Object> timeline(
      @PathVariable long p,
      @RequestParam(required = false) String sprintId,
      @RequestParam(required = false) Long teamId,
      @RequestParam(required = false) Long ownerId,
      @RequestParam(required = false) Long afterId) {
    var w = a.read(p);
    allow(a.seesRequirements(w));
    boolean leadOnly = !(w.admin() || w.pm() || w.product());
    // 总览默认覆盖全部迭代。按 ID 续读批次，避免较大的项目丢失后续任务。
    var where = new StringBuilder("t.project_id=? AND t.type<>'REQUIREMENT' AND COALESCE(t.sub_status,'')<>'CANCELLED'");
    var args = new ArrayList<Object>(List.of(p));
    if (sprintId != null && !sprintId.isBlank() && !"ALL".equals(sprintId)) {
      where.append(" AND (s.backlog=1 OR t.sprint_id=?)");
      args.add(num(sprintId));
    }
    if (teamId != null) {
      where.append(" AND t.team_id=?");
      args.add(teamId);
    }
    if (ownerId != null) {
      where.append(" AND t.owner_id=?");
      args.add(ownerId);
    }
    if (afterId != null) {
      where.append(" AND t.id>?");
      args.add(afterId);
    }
    where.append(" ORDER BY t.id LIMIT 301");
    var list = tasks.previewRows(p, where.toString(), args.toArray());
    var o = new LinkedHashMap<String, Object>();
    o.put("truncated", list.size() > 300);
    if (list.size() > 300) {
      list = list.subList(0, 300);
      o.put("nextAfterId", "" + list.getLast().get("id"));
    }
    var ids = list.stream().map(t -> "" + t.get("id")).toList();
    var nodes = new HashMap<String, List<Map<String, Object>>>();
    var points = new HashMap<String, List<Map<String, Object>>>();
    var fails = new HashMap<String, List<Map<String, Object>>>();
    if (!ids.isEmpty()) {
      String in = String.join(",", Collections.nCopies(ids.size(), "?"));
      Object[] idArgs = ids.toArray();
      for (var x : Access.out(d.db.queryForList(
          "SELECT issue_id,id,name,planned_date,done_at FROM issue_milestone WHERE issue_id IN (" + in + ") ORDER BY planned_date", idArgs)))
        nodes.computeIfAbsent("" + x.get("issue_id"), k -> new ArrayList<>()).add(x);
      for (var x : Access.out(d.db.queryForList(
          "SELECT x.issue_id,x.created_at,x.milestone_id,LEFT(x.content,120) content,u.nickname FROM issue_progress x LEFT JOIN user u ON u.id=x.author_id"
              + " WHERE x.kind='PROGRESS' AND x.withdrawn_at IS NULL AND x.issue_id IN (" + in + ") ORDER BY x.created_at,x.id", idArgs)))
        points.computeIfAbsent("" + x.get("issue_id"), k -> new ArrayList<>()).add(x);
      if (a.testing(p)) for (var x : Access.out(d.db.queryForList(
          "SELECT issue_id,round_no,concluded_at FROM issue_test_round WHERE conclusion='FAIL' AND issue_id IN (" + in + ")", idArgs)))
        fails.computeIfAbsent("" + x.get("issue_id"), k -> new ArrayList<>()).add(x);
    }
    var rows = new ArrayList<Map<String, Object>>();
    for (var t : list) {
      var m = new LinkedHashMap<>(t);
      String id = "" + t.get("id");
      m.put("nodes", nodes.getOrDefault(id, List.of()));
      m.put("points", points.getOrDefault(id, List.of()));
      m.put("fails", fails.getOrDefault(id, List.of()));
      rows.add(m);
    }
    o.put("tasks", rows);
    if (afterId != null && afterId > 0) return o;
    if (afterId == null) o.put("requirements", requirementProgress(p, leadOnly));
    o.put("project", Access.out(d.one("SELECT start_date,end_date,created_time FROM project WHERE id=?",p)));
    o.put("sprints", sprints(p));
    o.put("teams", Access.out(d.db.queryForList("SELECT id,name FROM project_team WHERE project_id=? ORDER BY name", p)));
    // 项目推进事件（会议/评审/里程碑等）
    if (sprintId != null && !sprintId.isBlank() && !"ALL".equals(sprintId)) {
      o.put("events", Access.out(d.db.queryForList(
          "SELECT id,name,event_type,planned_date,done_at,sprint_id FROM project_event"
              + " WHERE project_id=? AND (sprint_id=? OR sprint_id IS NULL) ORDER BY planned_date,id",
          p, num(sprintId))));
    } else {
      o.put("events", Access.out(d.db.queryForList(
          "SELECT id,name,event_type,planned_date,done_at,sprint_id FROM project_event"
              + " WHERE project_id=? ORDER BY planned_date,id", p)));
    }
    return o;
  }

  // ---------- 我的任务 ----------

  private static final String MY_PROGRESS = """
      FROM issue_progress h JOIN issue t ON t.project_id=h.project_id AND t.id=h.issue_id
      WHERE h.project_id=? AND h.author_id=? AND h.kind='PROGRESS' AND h.withdrawn_at IS NULL
        AND t.type<>'REQUIREMENT' AND COALESCE(t.sub_status,'')<>'CANCELLED'
      """;

  // 总览仅展示任务事件。个人页沿用本人负责、协助、创建或测试的范围。
  private List<Map<String, Object>> recentActivity(long p, Long user) {
    return Access.out(d.db.queryForList("""
      SELECT kind, issue_id, task_name, actor_name, content, at FROM (
        SELECT x.kind,x.issue_id,t.name task_name,u.nickname actor_name,LEFT(x.content,120) content,x.created_at at,
               x.id event_id, 0 finished
        FROM issue_progress x JOIN issue t ON t.id=x.issue_id AND t.project_id=x.project_id
        LEFT JOIN user u ON u.id=x.author_id
        WHERE t.project_id=? AND t.type<>'REQUIREMENT' AND x.withdrawn_at IS NULL
          AND (? IS NULL OR t.owner_id=? OR t.tester_id=? OR t.created_by_user_id=?
            OR EXISTS(SELECT 1 FROM issue_collaborator c WHERE c.issue_id=t.id AND c.user_id=?))
        UNION ALL
        SELECT 'FLOW',h.issue_id,t.name,u.nickname,LEFT(h.note,120),h.created_at,h.id,h.new_stage='DONE'
        FROM issue_stage_history h JOIN issue t ON t.id=h.issue_id AND t.type<>'REQUIREMENT'
        LEFT JOIN user u ON u.id=h.actor
        WHERE t.project_id=? AND (EXISTS (SELECT 1 FROM project pr WHERE pr.id=t.project_id AND pr.testing_enabled=1)
          OR (COALESCE(h.old_stage,'')<>'TEST' AND h.new_stage<>'TEST'))
          AND (? IS NULL OR t.owner_id=? OR t.tester_id=? OR t.created_by_user_id=?
            OR EXISTS(SELECT 1 FROM issue_collaborator c WHERE c.issue_id=t.id AND c.user_id=?))
      ) x ORDER BY at DESC,issue_id DESC,finished DESC,event_id DESC LIMIT 20
      """, p,user,user,user,user,user,p,user,user,user,user,user));
  }

  @GetMapping("/projects/{p}/my-work/progress")
  public List<Map<String,Object>> myProgress(@PathVariable long p, @RequestParam(defaultValue="1") int page) {
    var w = a.formal(p);
    require(page >= 1 && page <= 1000000, "页码无效");
    return Access.out(d.db.queryForList("""
        SELECT h.id,h.issue_id,CONCAT((SELECT code FROM project WHERE id=h.project_id),'-',t.code) code,
          t.name,h.created_at,LEFT(h.content,500) content,
          (SELECT COUNT(*) FROM task_output o WHERE o.project_id=h.project_id AND o.issue_id=h.issue_id
            AND o.progress_id=h.id AND o.author_id=h.author_id) output_count,
          (SELECT COUNT(*) FROM issue_progress_file f WHERE f.progress_id=h.id) file_count
        """ + MY_PROGRESS + " ORDER BY h.created_at DESC,h.id DESC LIMIT 20 OFFSET ?",p,w.user(),(page-1)*20));
  }

  @GetMapping("/projects/{p}/my-work")
  public Map<String, Object> myWork(@PathVariable long p) {
    var w = a.read(p);
    long u = w.user();
    var mine = tasks.rows(
        p,
        "t.project_id=? AND t.type<>'REQUIREMENT' AND COALESCE(t.sub_status,'')<>'CANCELLED'"
            + " AND (t.owner_id=? OR t.tester_id=? OR t.created_by_user_id=? OR EXISTS(SELECT 1 FROM issue_collaborator c WHERE c.issue_id=t.id AND c.user_id=?)"
            + " OR (t.sub_status='WAIT_ARCHIVE' AND ?))"
            + " AND (g.stage<>'DONE' OR t.archived_at>=DATE_SUB(NOW(),INTERVAL 14 DAY)) ORDER BY t.due_time",
        p, u, u, u, u, w.pm());
    var out = new ArrayList<Map<String, Object>>();
    LocalDate today = LocalDate.now();
    for (var t : mine) {
      var m = new LinkedHashMap<>(t);
      String us = "" + u;
      boolean participant = us.equals("" + t.get("owner_id")) || ((List<?>) t.get("collaborator_ids")).contains(us);
      String s = "" + t.get("status");
      var due = TaskApi.time(t.get("due_time"));
      boolean returned = "DEV".equals(s) && num(t.get("test_round")) > 0;
      var buckets = new ArrayList<String>();
      if (participant && Set.of("TODO", "DEV").contains(s)) {
        buckets.add("doing");
        if (returned || num(t.get("overdue_days")) > 0 || (due != null && due.toLocalDate().equals(today))) buckets.add("todo");
      }
      if (us.equals("" + t.get("tester_id")) && Set.of("WAIT_TEST", "TESTING").contains(s)) {
        buckets.add("test");
        if (due != null && !due.toLocalDate().isAfter(today)) buckets.add("todo");
      }
      if (w.pm() && "WAIT_ARCHIVE".equals(s)) buckets.add("archive");
      if (participant && buckets.isEmpty() && Set.of("WAIT_TEST", "TESTING", "WAIT_ARCHIVE").contains(s)) buckets.add("waiting");
      if (buckets.isEmpty()) continue;
      m.put("returned", returned);
      m.put("participant", participant);
      m.put("buckets", buckets);
      var last = d.db.queryForList(
          "SELECT x.content,x.created_at,u.nickname FROM issue_progress x LEFT JOIN user u ON u.id=x.author_id"
              + " WHERE x.issue_id=? AND x.kind='PROGRESS' AND x.withdrawn_at IS NULL ORDER BY x.created_at DESC LIMIT 1",
          t.get("id"));
      m.put("last_progress", last.isEmpty() ? null : Access.out(last.getFirst()));
      m.put("nodes", Access.out(d.db.queryForList("SELECT id,name,planned_date,done_at FROM issue_milestone WHERE issue_id=? ORDER BY planned_date", t.get("id"))));
      out.add(m);
    }
    out.sort(
        Comparator.comparing((Map<String, Object> m) -> !Boolean.TRUE.equals(m.get("returned")))
            .thenComparing(m -> num(m.get("overdue_days")) == 0)
            .thenComparing(m -> TaskApi.time(m.get("due_time")), Comparator.nullsLast(Comparator.naturalOrder())));
    var o = new LinkedHashMap<String, Object>();
    o.put("tasks", out);
    o.put("progressCount", d.db.queryForObject("SELECT COUNT(*) " + MY_PROGRESS, Integer.class, p,u));
    // 每项任务只计一次，测试完成以本人执行且本轮已出结论为准。
    o.put("completed", Access.out(d.db.queryForList("""
        SELECT t.id,CONCAT(p.code,'-',t.code) code,t.name,t.task_mode,
          IF(g.stage='DONE',t.archived_at,NULL) archived_at,x.tested_at,x.rounds,
          COALESCE(h.progress_count,0) progress_count,h.last_submitted_at,
          GREATEST(COALESCE(x.tested_at,t.archived_at),COALESCE(t.archived_at,x.tested_at)) completed_at
        FROM issue t JOIN project p ON p.id=t.project_id JOIN issue_group g ON g.id=t.issue_group_id
        LEFT JOIN (
          SELECT r.issue_id,MAX(r.concluded_at) tested_at,COUNT(DISTINCT r.id) rounds
          FROM issue_test_round r JOIN issue_case_result cr ON cr.round_id=r.id
          WHERE r.project_id=? AND cr.tester_id=? AND r.concluded_at IS NOT NULL
          GROUP BY r.issue_id
        ) x ON x.issue_id=t.id AND p.testing_enabled=1
        LEFT JOIN (
          SELECT issue_id,COUNT(*) progress_count,MAX(created_at) last_submitted_at
          FROM issue_progress WHERE project_id=? AND author_id=? AND kind='PROGRESS' AND withdrawn_at IS NULL
          GROUP BY issue_id
        ) h ON h.issue_id=t.id
        WHERE t.project_id=? AND t.type<>'REQUIREMENT' AND COALESCE(t.sub_status,'')<>'CANCELLED'
          AND (x.tested_at IS NOT NULL OR (g.stage='DONE' AND (t.owner_id=? OR EXISTS(
            SELECT 1 FROM issue_collaborator c WHERE c.issue_id=t.id AND c.user_id=?))))
        ORDER BY completed_at DESC,t.id DESC
        """,p,u,p,u,p,u,u)));
    if (w.pm() || w.product() || !w.restricted() && w.formal()) {
      o.put(
          "requirements",
          Access.out(
              d.db.queryForList(
                  "SELECT r.id,CONCAT(p.code,'-',r.code) code,r.name,r.requirement_status status,IF((p.design_review_enabled OR r.requirement_status='REVIEWING'),r.design_due,NULL) design_due,"
                      + " IF(r.requirement_status='DESIGNING','DESIGN','REVIEW') todo FROM issue r JOIN project p ON p.id=r.project_id"
                      + " WHERE r.project_id=? AND r.type='REQUIREMENT' AND ((r.requirement_status='DESIGNING' AND r.owner_id=?)"
                      + " OR (r.requirement_status='REVIEWING' AND r.review_user_id=?)) ORDER BY r.design_due",
                  p, u, u)));
    } else o.put("requirements", List.of());
    o.put("activity", recentActivity(p, u));
    o.put("roles", w.roles());
    return o;
  }

  // ---------- 通知 ----------

  @GetMapping("/notifications")
  public Map<String, Object> notifications(@RequestParam(required = false) Long projectId) {
    long u = d.uid();
    var m = new LinkedHashMap<String, Object>();
    String visible = " AND (event_code NOT IN ('N07','N08','N09','N10') OR project_id IN (SELECT id FROM project WHERE testing_enabled=1))";
    m.put(
        "items",
        Access.out(
            d.db.queryForList(
                "SELECT x.id,x.project_id,x.event_code,x.target_type,x.target_id,x.title,x.body,x.read_at,x.created_at,u.nickname actor_name"
                    + " FROM notification x LEFT JOIN user u ON u.id=x.actor_id WHERE x.recipient_id=? AND (? IS NULL OR x.project_id=?)" + visible
                    + " ORDER BY x.created_at DESC LIMIT 20",
                u, projectId, projectId)));
    m.put("unread", d.count("SELECT COUNT(*) FROM notification WHERE recipient_id=? AND read_at IS NULL AND (? IS NULL OR project_id=?)" + visible, u, projectId, projectId));
    return m;
  }

  public record Read(List<Long> ids, Boolean all) {}

  @PostMapping("/notifications/read")
  public Map<String, Object> read(@RequestBody Read in) {
    long u = d.uid();
    if (Boolean.TRUE.equals(in.all())) d.db.update("UPDATE notification SET read_at=NOW() WHERE recipient_id=? AND read_at IS NULL", u);
    else if (in.ids() != null)
      for (Long id : in.ids()) d.db.update("UPDATE notification SET read_at=NOW() WHERE id=? AND recipient_id=? AND read_at IS NULL", id, u);
    return notifications(null);
  }

  // ---------- 每日提醒（N05、N12、N13） ----------

  @Scheduled(cron = "${delivery.reminder-cron:0 0 9 * * *}")
  public void daily() {
    if (!ScheduledJobOwner.active()) return;
    remind();
  }

  public int remind() {
    int sent = 0;
    for (var r : d.db.queryForList(
        "SELECT r.id,r.project_id,r.name,r.owner_id,r.created_by_user_id,r.design_due<NOW() late FROM issue r JOIN project p ON p.id=r.project_id AND p.deleted=0"
            + " WHERE r.type='REQUIREMENT' AND r.requirement_status='DESIGNING' AND p.design_review_enabled AND r.design_due<DATE_ADD(NOW(),INTERVAL 1 DAY)")) {
      boolean late = num(r.get("late")) == 1;
      n.emit("N05", num(r.get("project_id")), "REQUIREMENT", num(r.get("id")), (late ? "需求设计已逾期：" : "需求设计明天截止：") + r.get("name"), null,
          List.of(r.get("owner_id") == null ? 0L : r.get("owner_id"), r.get("created_by_user_id")), true, null);
      sent++;
    }
    for (var p : d.db.queryForList("SELECT id FROM project WHERE deleted=0", Long.class)) {
      for (var t : tasks.rows(p, "t.project_id=? AND t.type<>'REQUIREMENT' AND g.stage IN ('TODO','DEV')", p)) {
        long id = num(t.get("id"));
        var people = new ArrayList<Object>(n.participants(id));
        long overdue = num(t.get("overdue_days")), dueIn = num(t.get("due_in_days")), stale = num(t.get("stale_days"));
        if (overdue > 0 || (dueIn >= 0 && dueIn <= 1)) {
          var to = new ArrayList<>(people);
          if (overdue > 0) to.add(t.get("created_by_user_id"));
          n.emit("N12", p, "ISSUE", id, (overdue > 0 ? "任务已延期 " + overdue + " 天：" : "任务即将到期：") + t.get("name"), null, to, true, null);
          sent++;
        }
        if (stale > 0) {
          var to = new ArrayList<Object>();
          to.add(t.get("owner_id"));
          int limit = ((Number) tasks.settings(p).get("stale_days")).intValue();
          if (stale >= limit * 2L) to.add(t.get("created_by_user_id"));
          n.emit("N13", p, "ISSUE", id, "任务 " + stale + " 个工作日没有进展：" + t.get("name"), null, to, true, null);
          sent++;
        }
      }
    }
    return sent;
  }
}
