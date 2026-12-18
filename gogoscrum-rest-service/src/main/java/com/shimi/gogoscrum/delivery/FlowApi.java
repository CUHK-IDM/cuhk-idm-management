package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import com.shimi.gogoscrum.issue.service.IssueService;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/issues/{id}")
@Transactional
public class FlowApi {
  private final Delivery d;
  private final IssueService issues;

  public FlowApi(Delivery d, IssueService issues) {
    this.d = d;
    this.issues = issues;
  }

  Map<String, Object> ticket(long id, boolean edit) {
    var i =
        d.one(
            "SELECT i.*,g.stage FROM issue i JOIN issue_group g ON g.id=i.issue_group_id WHERE"
                + " i.id=?"
                + (edit ? " FOR UPDATE" : ""),
            id);
    long p = num(i.get("project_id"));
    if (edit) d.write(p);
    else d.member(p);
    return i;
  }

  @GetMapping("/delivery")
  public Map<String, Object> info(@PathVariable long id) {
    var t = ticket(id, false);
    long p = num(t.get("project_id"));
    Map<String, Object> out = new LinkedHashMap<>();
    for (String table :
        List.of(
            "issue_delivery",
            "issue_review",
            "submission_history",
            "issue_acceptance",
            "issue_stage_history",
            "issue_blocker"))
      out.put(
          table,
          d.db.queryForList(
              "SELECT * FROM "
                  + table
                  + " WHERE issue_id=?"
                  + (table.equals("issue_delivery") ? "" : " ORDER BY id DESC"),
              id));
    out.put(
        "runs",
        d.db.queryForList(
            "SELECT r.id,r.test_case_id,r.test_plan_id,r.result,r.status,r.created_time,c.code "
                + ELIGIBLE
                + " ORDER BY r.created_time DESC LIMIT 200",
            id));
    if ("TEST".equals(t.get("stage")) && d.canWrite(p, d.uid())) {
      out.put(
          "latestExecution",
          d.db.queryForList(
              """
SELECT r.id,r.result,r.status,r.created_time,c.code,x.name FROM test_run r
JOIN issue_delivery e ON r.issue_id=e.issue_id AND r.issue_round=e.round_no
JOIN test_case c ON c.id=r.test_case_id JOIN test_case_details x ON x.id=r.test_case_details_id
WHERE r.issue_id=? AND r.project_id=? ORDER BY r.id DESC LIMIT 1
""",
              id,
              p));
    }
    out.put(
        "versions",
        d.db.queryForList(
            "SELECT v.id,v.version_no,v.state FROM project_release v JOIN release_issue l ON"
                + " v.id=l.release_id WHERE l.issue_id=? AND v.project_id=?",
            id,
            p));
    return out;
  }

  @GetMapping("/test-options")
  public Map<String, Object> options(@PathVariable long id) {
    var t = ticket(id, false);
    long p = num(t.get("project_id"));
    d.write(p);
    require("TEST".equals(t.get("stage")), "任务尚未提交测试");
    return Map.of(
        "cases",
            d.db.queryForList(
                """
SELECT c.id,c.code,x.name FROM test_case c JOIN test_case_details x ON x.id=c.latest_details_id
JOIN issue i ON i.id=? WHERE c.project_id=? AND c.deleted=0 AND (i.test_case_id IS NULL OR i.test_case_id=c.id)
AND (i.test_plan_id IS NULL OR EXISTS(SELECT 1 FROM test_plan_item y WHERE y.test_plan_id=i.test_plan_id AND y.test_case_id=c.id))
ORDER BY c.code DESC
""",
                id,
                p),
        "plans",
            d.db.queryForList(
                """
SELECT p.id,p.name,x.test_case_id FROM test_plan p JOIN test_plan_item x ON x.test_plan_id=p.id
JOIN issue i ON i.id=? WHERE p.project_id=? AND p.deleted=0 AND (i.test_plan_id IS NULL OR i.test_plan_id=p.id)
ORDER BY p.id DESC
""",
                id,
                p));
  }

  private static final String ELIGIBLE =
      """
FROM test_run r JOIN issue i ON i.id=? JOIN issue_delivery e ON e.issue_id=i.id
JOIN test_case c ON c.id=r.test_case_id AND c.deleted=0 AND c.latest_version=r.test_case_version
WHERE r.issue_id=i.id AND r.issue_round=e.round_no
  AND NOT EXISTS(SELECT 1 FROM test_run newer WHERE newer.issue_id=i.id AND newer.issue_round=e.round_no
      AND newer.id>r.id AND (newer.test_case_id=r.test_case_id OR newer.status<>'SUCCESS'))
  AND r.status='SUCCESS' AND r.project_id=i.project_id AND c.project_id=i.project_id
  AND (i.test_case_id IS NULL OR i.test_case_id=r.test_case_id)
  AND (i.test_plan_id IS NULL OR i.test_plan_id=r.test_plan_id)
  AND r.created_time>=e.submitted_at
  AND (r.test_plan_id IS NULL OR EXISTS(
    SELECT 1 FROM test_plan_item x JOIN test_plan t ON t.id=x.test_plan_id
    WHERE x.test_plan_id=r.test_plan_id AND x.test_case_id=c.id AND x.latest_run_id=r.id
    AND t.deleted=0 AND t.project_id=i.project_id))
""";

  public record Decision(
      String kind,
      String note,
      boolean passed,
      Boolean codeChange,
      String artifact,
      boolean checksPassed,
      String buildNo,
      Long runId,
      Long helperId,
      LocalDateTime untilAt,
      Integer revision) {}

  @PostMapping({"/delivery", "/reviews", "/acceptances", "/return", "/blockers"})
  public void act(
      @PathVariable long id,
      @RequestBody Decision a,
      jakarta.servlet.http.HttpServletRequest request) {
    var t = ticket(id, true);
    long p = num(t.get("project_id")), u = d.uid();
    String stage = t.get("stage").toString();
    if (!Objects.equals(a.revision(), ((Number) t.get("revision")).intValue())) throw conflict();
    String action = request.getRequestURI().substring(request.getRequestURI().lastIndexOf('/') + 1);
    require(filled(a.note()), "请填写操作说明或验证结论");
    d.db.update("INSERT IGNORE INTO issue_delivery(issue_id) VALUES(?)", id);
    var data = d.one("SELECT * FROM issue_delivery WHERE issue_id=?", id);
    long round = num(data.get("round_no"));
    require(!"REQUIREMENT".equals(t.get("type")), "需求不参与看板流转");
    switch (action) {
      case "delivery" -> {
        require("DEV".equals(stage), "请先进入处理中");
        require(a.codeChange() != null, "请明确是否为代码变更");
        require(
            !a.codeChange() || (filled(a.artifact()) && a.checksPassed()), "代码变更请填写成果链接并确认自动检查通过");
        d.db.update(
            "UPDATE issue_delivery SET"
                + " self_test=?,code_change=?,artifact=?,checks_passed=?,submitter=?,submitted_at=NOW(),build_no=?"
                + " WHERE issue_id=?",
            a.note(),
            a.codeChange(),
            a.artifact(),
            a.checksPassed(),
            u,
            a.buildNo(),
            id);
        d.db.update(
            """
INSERT INTO submission_history(issue_id,round_no,submitter,submitted_at,self_test,artifact,build_no,code_change,checks_passed)
SELECT issue_id,round_no,submitter,submitted_at,self_test,artifact,build_no,code_change,checks_passed FROM issue_delivery WHERE issue_id=?
ON DUPLICATE KEY UPDATE submitted_at=NOW(),self_test=?,artifact=?,build_no=?,code_change=?,checks_passed=?,submitter=?
""",
            id,
            a.note(),
            a.artifact(),
            a.buildNo(),
            a.codeChange(),
            a.checksPassed(),
            u);
        d.transition(id, p, stage, "TEST", a.note());
      }
      case "reviews" -> require(false, "独立评审已停用");
      case "acceptances" -> {
        require("TEST".equals(stage) && "QA".equals(a.kind()), "请在测试中确认任务，业务验收在需求详情进行");
        require(data.get("submitter") != null, "请先提交测试");
        if (a.passed()) {
          require(!d.blockedByBug(id), "仍有关联阻断缺陷");
          if (Boolean.TRUE.equals(data.get("code_change"))
              || "BUG".equals(t.get("type"))
              || a.runId() != null)
            require(
                a.runId() != null && d.any("SELECT 1 " + ELIGIBLE + " AND r.id=?", id, a.runId()),
                "请在本任务本轮提测中执行匹配的用例，并选择最新通过的记录");
        }
        d.db.update(
            "INSERT INTO issue_acceptance(issue_id,round_no,actor,kind,passed,note,run_id)"
                + " VALUES(?,?,?,'QA',?,?,?)",
            id,
            round,
            u,
            a.passed(),
            a.note(),
            a.passed() ? a.runId() : null);
        d.transition(id, p, stage, a.passed() ? "DONE" : "DEV", a.note());
      }
      case "return" -> {
        require(Set.of("TEST", "DONE").contains(stage), "当前阶段不能退回");
        d.transition(id, p, stage, "DEV", a.note());
      }
      case "blockers" -> {
        require(!"DONE".equals(stage), "已完成工作不能阻塞");
        d.db.update("UPDATE issue SET revision=revision+1 WHERE id=?", id);
        boolean blocked =
            d.any("SELECT 1 FROM issue_blocker WHERE issue_id=? AND closed_at IS NULL", id);
        require(a.passed() == blocked, blocked ? "请先解除已有阻塞" : "当前没有阻塞");
        if (a.passed()) {
          d.db.update(
              "UPDATE issue_blocker SET closed_at=NOW(),resolved_by=?,resolution=? WHERE issue_id=?"
                  + " AND closed_at IS NULL",
              u,
              a.note(),
              id);
        } else {
          require(
              a.helperId() != null && d.canWrite(p, a.helperId()) && a.untilAt() != null,
              "请设置协助人和预计解决时间");
          d.db.update(
              "INSERT INTO issue_blocker(issue_id,actor,reason,helper_id,until_at)"
                  + " VALUES(?,?,?,?,?)",
              id,
              u,
              a.note(),
              a.helperId(),
              a.untilAt());
        }
      }
    }
    d.log("ISSUE_" + action, id);
    if (action.equals("blockers")) d.signal(p, "ISSUE", id);
  }
}
