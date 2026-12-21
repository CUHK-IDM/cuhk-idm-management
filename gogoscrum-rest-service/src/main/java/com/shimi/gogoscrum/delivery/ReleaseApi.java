package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@Transactional
public class ReleaseApi {
  private final Delivery d;
  private final ObjectMapper json;
  private final Access a;

  public ReleaseApi(Delivery d, ObjectMapper json, Access a) {
    this.d = d;
    this.json = json;
    this.a = a;
  }

  public record Version(
      String versionNo,
      String name,
      Long ownerId,
      LocalDateTime plannedAt,
      String buildNo,
      String notes,
      String risks,
      String rollbackPlan,
      List<Long> issues,
      List<Long> reports,
      Integer revision) {}

  public record Action(String note, Integer revision) {}

  public record Regression(String name, Long ownerId) {}

  @GetMapping("/projects/{p}/releases")
  public List<Map<String, Object>> list(@PathVariable long p) {
    readable(p);
    return d.db.queryForList(
        """
SELECT v.*,u.nickname owner_name,EXISTS(SELECT 1 FROM release_event e WHERE e.release_id=v.id AND e.action='VERIFY') verified,(SELECT COUNT(*) FROM release_issue l WHERE l.release_id=v.id) item_count
FROM project_release v JOIN user u ON u.id=v.owner_id WHERE v.project_id=? ORDER BY v.id DESC
""",
        p);
  }

  @GetMapping("/projects/{p}/catalog")
  public Map<String, Object> catalog(@PathVariable long p) {
    // V3：需求只对管理员、项目经理、产品经理可见，组长只看设计已归档的需求
    var w = readable(p);
    String hide = !a.seesRequirements(w) ? " AND i.type<>'REQUIREMENT'"
        : (w.admin() || w.pm() || w.product()) ? "" : " AND (i.type<>'REQUIREMENT' OR i.design_version>0)";
    return Map.of(
        "reports",
        d.db.queryForList(
            "SELECT id,name,test_plan_id FROM test_report WHERE project_id=? ORDER BY id DESC", p),
        "items",
        d.db.queryForList(
            """
SELECT i.id,i.name,i.type,i.requirement_id,i.requirement_status,i.team_id,i.priority,i.owner_id,i.acceptor_id,i.reviewer_id,i.sprint_id,i.source,i.severity,i.stage_since,
i.created_time,i.completed_time,g.stage,g.label,CONCAT(p.code,'-',i.code) code,u.nickname,
EXISTS(SELECT 1 FROM issue_blocker b WHERE b.issue_id=i.id AND b.closed_at IS NULL) blocked,
(SELECT GROUP_CONCAT(r.release_id) FROM release_issue r WHERE r.issue_id=i.id) versions
FROM issue i JOIN project p ON p.id=i.project_id JOIN issue_group g ON i.issue_group_id=g.id
LEFT JOIN user u ON i.owner_id=u.id WHERE i.project_id=? AND COALESCE(i.sub_status,'')<>'CANCELLED'"""
                + hide
                + " ORDER BY i.code DESC",
            p));
  }

  Map<String, Object> get(long id, boolean locked) {
    var v = d.one("SELECT * FROM project_release WHERE id=?" + (locked ? " FOR UPDATE" : ""), id);
    readable(num(v.get("project_id")));
    return v;
  }

  /** 版本包含需求，按需求可见范围读取：管理员、项目经理、产品经理、组长；关闭按角色限制时正式成员均可。 */
  Access.Who readable(long p) {
    d.member(p);
    var w = a.read(p);
    allow(a.seesRequirements(w));
    return w;
  }

  /** 发布由项目经理、产品经理管理；关闭按角色限制时，正式成员均可操作。服务端校验，不依赖菜单隐藏。 */
  void manage(long p) {
    d.write(p);
    var w = a.formal(p);
    allow(!w.restricted() || w.pm() || w.product());
  }

  void editable(Map<String, Object> v, Integer revision) {
    long p = num(v.get("project_id"));
    manage(p);
    require(Set.of("PLANNED", "READY").contains(v.get("state")), "已发布版本不可修改");
    checkRevision(v, revision);
  }

  void checkRevision(Map<String, Object> v, Integer revision) {
    if (revision == null || num(v.get("revision")) != revision) throw conflict();
  }

  @PostMapping("/projects/{p}/releases")
  public Map<String, Object> create(@PathVariable long p, @RequestBody Version v) {
    manage(p);
    validate(p, v);
    d.db.update(
        "INSERT INTO project_release(project_id,version_no,name,owner_id) VALUES(?,?,?,?)",
        p,
        v.versionNo().trim(),
        v.name(),
        v.ownerId());
    long id = d.db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    return save(p, id, v);
  }

  void validate(long p, Version v) {
    require(
        filled(v.versionNo())
            && filled(v.name())
            && v.ownerId() != null
            && d.canWrite(p, v.ownerId()),
        "请填写版本号、名称，并选择项目成员负责发布");
  }

  @PutMapping("/releases/{id}")
  public Map<String, Object> update(@PathVariable long id, @RequestBody Version data) {
    var v = get(id, true);
    editable(v, data.revision());
    long p = num(v.get("project_id"));
    validate(p, data);
    return save(p, id, data);
  }

  private Set<Long> associations(long id, boolean issues) {
    return new HashSet<>(
        d.db.queryForList(
            issues
                ? "SELECT issue_id FROM release_issue WHERE release_id=?"
                : "SELECT report_id FROM release_test_report WHERE release_id=?",
            Long.class,
            id));
  }

  Map<String, Object> save(long p, long id, Version v) {
    var old = get(id, true);
    boolean changed = v.issues() != null && links(p, id, true, v.issues());
    boolean needsCheck = v.reports() != null && links(p, id, false, v.reports());
    needsCheck |=
        !Objects.equals(old.get("build_no"), v.buildNo())
            || !Objects.equals(old.get("rollback_plan"), v.rollbackPlan())
            || !Objects.equals(old.get("version_no"), v.versionNo().trim())
            || !Objects.equals(old.get("risks"), v.risks());
    d.db.update(
        """
UPDATE project_release SET version_no=?,name=?,owner_id=?,planned_at=?,build_no=?,notes=?,risks=?,rollback_plan=?,
state=IF(?,'PLANNED',state),approved_by=IF(?,NULL,approved_by),revision=revision+1 WHERE id=?
""",
        v.versionNo().trim(),
        v.name(),
        v.ownerId(),
        v.plannedAt(),
        v.buildNo(),
        v.notes(),
        v.risks(),
        v.rollbackPlan(),
        changed || needsCheck,
        changed,
        id);
    event(p, id, "EDIT", changed ? "交付清单已变更，请重新确认范围" : needsCheck ? "发布材料已更新，请重新检查" : "保存版本信息");
    return detail(id);
  }

  boolean links(long p, long id, boolean isIssue, List<Long> values) {
    String table = isIssue ? "release_issue" : "release_test_report";
    require(values != null, "缺少关联清单");
    var unique = new LinkedHashSet<Long>(values);
    if (isIssue)
      for (Long key : new ArrayList<>(unique)) {
        var row =
            d.one(
                "SELECT requirement_id,type,requirement_status,completed_time FROM issue WHERE"
                    + " project_id=? AND id=?",
                p,
                key);
        if ("REQUIREMENT".equals(row.get("type"))) {
          require("DONE".equals(row.get("requirement_status")), "需求尚未完成：全部任务归档后才能纳入版本");
          unique.addAll(
              d.db.queryForList(
                  "SELECT id FROM issue WHERE project_id=? AND requirement_id=? AND COALESCE(sub_status,'')<>'CANCELLED'",
                  Long.class,
                  p,
                  key));
        } else {
          require(row.get("completed_time") != null, "请先完成任务或缺陷");
          require(
              row.get("requirement_id") == null || unique.contains(num(row.get("requirement_id"))),
              "请通过所属需求选择发布范围");
        }
      }
    if (unique.equals(associations(id, isIssue))) return false;
    d.db.update("DELETE FROM " + table + " WHERE release_id=?", id);
    for (Long key : unique) {
      require(key != null, "请选择关联记录");
      d.same(isIssue ? "issue" : "test_report", p, key);
      if (!isIssue) require(d.any("SELECT 1 FROM test_report r JOIN test_plan t ON t.id=r.test_plan_id WHERE r.id=? AND t.release_id=? AND t.project_id=? AND r.project_id=?", key, id, p, p), "测试报告必须来自当前版本的回归计划");
      d.db.update("INSERT INTO " + table + " VALUES(?,?)", id, key);
    }
    return true;
  }

  public record LinkSet(Integer revision, List<Long> ids) {}

  @PostMapping("/releases/{id}/{kind:issues|reports}")
  public void set(@PathVariable long id, @PathVariable String kind, @RequestBody LinkSet links) {
    var v = get(id, true);
    editable(v, links.revision());
    long p = num(v.get("project_id"));
    if (!links(p, id, kind.equals("issues"), links.ids())) return;
    d.db.update(
        "UPDATE project_release SET"
            + " revision=revision+1,state='PLANNED',approved_by=IF(?,NULL,approved_by) WHERE id=?",
        kind.equals("issues"),
        id);
    event(p, id, "EDIT", "更新关联记录");
  }

  @PostMapping("/releases/{id}/regression")
  public Map<String, Object> createRegression(@PathVariable long id, @RequestBody Regression request) {
    var release = get(id, true);
    long p = num(release.get("project_id"));
    manage(p);
    require(Set.of("PLANNED", "READY").contains(release.get("state")), "已发布版本不可新建回归计划");
    require(filled(request.name()) && request.ownerId() != null && d.canWrite(p, request.ownerId()), "请填写计划名称并选择项目成员负责人");
    d.db.update("INSERT INTO test_plan(project_id,name,owner_id,release_id,created_by_user_id,updated_by_user_id) VALUES(?,?,?,?,?,?)", p, request.name().trim(), request.ownerId(), id, d.uid(), d.uid());
    long plan = d.db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    d.db.update("INSERT IGNORE INTO test_plan_item(test_plan_id,test_case_id,created_by_user_id,updated_by_user_id) SELECT ?,x.test_case_id,?,? FROM release_issue ri JOIN issue_test_case x ON x.issue_id=ri.issue_id JOIN test_case c ON c.id=x.test_case_id AND c.project_id=? AND c.deleted=0 WHERE ri.release_id=? AND c.core_case=1", plan, d.uid(), d.uid(), p, id);
    require(d.any("SELECT 1 FROM test_plan_item WHERE test_plan_id=?", plan), "当前版本交付工作项没有已绑定的核心测试用例");
    event(p, id, "EDIT", "创建回归测试计划");
    return detail(id);
  }

  @GetMapping("/releases/{id}")
  public Map<String, Object> detail(@PathVariable long id) {
    var v = get(id, false);
    v.put(
        "issues",
        d.db.queryForList(
            "SELECT i.id,i.code,i.type,i.requirement_id,i.name,i.severity,i.completed_time FROM"
                + " release_issue l JOIN issue i ON i.id=l.issue_id WHERE l.release_id=?",
            id));
    v.put(
        "regressionTests",
        d.db.queryForList("SELECT t.id,t.name,t.owner_id,t.case_count,t.executed_count,t.success_count,t.failed_count,t.blocked_count,t.created_time FROM test_plan t WHERE t.project_id=? AND t.release_id=? AND t.deleted=0 ORDER BY t.id DESC", v.get("project_id"), id));
    v.put(
        "reports",
        d.db.queryForList(
            "SELECT r.id,r.name,r.created_time,r.test_plan_id,r.case_summary,r.bug_summary FROM"
                + " release_test_report l JOIN test_report r ON r.id=l.report_id WHERE"
                + " l.release_id=?",
            id));
    v.put(
        "events",
        d.db.queryForList(
            "SELECT e.*,u.nickname FROM release_event e JOIN user u ON u.id=e.actor WHERE"
                + " release_id=? ORDER BY e.id DESC",
            id));
    if (v.get("published_at") == null) {
      v.put(
          "reruns",
          d.db.queryForList(
              """
SELECT tr.id report_id,tr.name report_name,tr.test_plan_id,c.code,x.name,a.updated_time
FROM release_test_report l JOIN test_report tr ON tr.id=l.report_id
JOIN test_plan_item it ON it.test_plan_id=tr.test_plan_id
JOIN test_run a ON it.latest_run_id=a.id JOIN test_case c ON a.test_case_id=c.id
JOIN test_case_details x ON x.id=a.test_case_details_id
WHERE l.release_id=? AND tr.project_id=? AND c.project_id=? AND a.updated_time>tr.created_time
ORDER BY a.updated_time DESC
""",
              id,
              v.get("project_id"),
              v.get("project_id")));
    }
    v.put("checks", check(v));
    return v;
  }

  @GetMapping("/releases/{id}/checks")
  public Map<String, Boolean> checkApi(@PathVariable long id) {
    return check(get(id, false));
  }

  Map<String, Boolean> check(Map<String, Object> v) {
    long id = num(v.get("id")), p = num(v.get("project_id"));
    Map<String, Boolean> flags = new LinkedHashMap<>();
    flags.put(
        "实际交付工作项全部完成",
        !d.any(
                """
SELECT 1 FROM release_issue l JOIN issue i ON i.id=l.issue_id WHERE l.release_id=? AND
 ((i.requirement_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM release_issue a WHERE a.release_id=l.release_id AND a.issue_id=i.requirement_id))
 OR (i.type='REQUIREMENT' AND (i.requirement_status<>'DONE' OR EXISTS(
    SELECT 1 FROM issue c WHERE c.requirement_id=i.id AND COALESCE(c.sub_status,'')<>'CANCELLED' AND (c.completed_time IS NULL OR NOT EXISTS(
        SELECT 1 FROM release_issue z WHERE z.release_id=l.release_id AND z.issue_id=c.id))))))
""",
                id)
            && d.any("SELECT 1 FROM release_issue WHERE release_id=?", id)
            && !d.any(
                "SELECT 1 FROM release_issue l LEFT JOIN issue i ON i.id=l.issue_id WHERE"
                    + " l.release_id=? AND (i.completed_time IS NULL OR i.project_id<>?)",
                id,
                p));
    // V3：测试证据来自任务自身的测试轮次。交付任务的核心用例在最近一轮全部通过；旧版测试报告改为选填材料。
    String scope =
        """
FROM release_issue l JOIN issue i ON i.id=l.issue_id JOIN issue_case c ON c.issue_id=i.id AND c.deleted=0 AND c.importance='CORE'
WHERE l.release_id=? AND i.type<>'REQUIREMENT'
""";
    flags.put(
        "核心用例在最近一轮测试中全部通过",
        d.any("SELECT 1 " + scope, id)
            && !d.any(
                "SELECT 1 "
                    + scope
                    + " AND NOT EXISTS(SELECT 1 FROM issue_test_round r JOIN issue_case_result x ON x.round_id=r.id AND x.case_id=c.id"
                    + " WHERE r.issue_id=i.id AND r.round_no=i.test_round AND x.result='PASS')",
                id));
    flags.put(
        "项目无未关闭阻断缺陷",
        !d.any(
            "SELECT 1 FROM issue WHERE project_id=? AND type='BUG' AND severity='BLOCKER' AND"
                + " completed_time IS NULL",
            p));
    flags.put(
        "本次重要缺陷完成复测",
        !d.any(
            """
SELECT 1 FROM release_issue l JOIN issue i ON i.id=l.issue_id WHERE l.release_id=? AND i.type='BUG' AND i.severity IN ('BLOCKER','MAJOR')
AND NOT EXISTS(SELECT 1 FROM issue_test_round t WHERE t.issue_id=i.id AND t.round_no=i.test_round AND t.conclusion='PASS')
""",
            id));
    flags.put(
        "已确认本次发布范围", v.get("approved_by") != null && d.canWrite(p, num(v.get("approved_by"))));
    flags.put("已填写构建编号", filled(v.get("build_no")));
    flags.put("已填写回退方案", filled(v.get("rollback_plan")));
    return flags;
  }

  void event(long p, long id, String kind, String note) {
    d.db.update(
        "INSERT INTO release_event(release_id,actor,action,note) VALUES(?,?,?,?)",
        id,
        d.uid(),
        kind,
        note);
    d.signal(p, "RELEASE", id);
  }

  @PostMapping("/releases/{id}/{action:approve|ready|publish|rollback|verify|plan}")
  public Map<String, Object> action(
      @PathVariable long id, @PathVariable String action, @RequestBody Action request)
      throws com.fasterxml.jackson.core.JsonProcessingException {
    var v = get(id, true);
    long p = num(v.get("project_id"));
    String state = "" + v.get("state");
    manage(p);
    checkRevision(v, request.revision());
    if (action.equals("approve")) {
      require(state.equals("PLANNED"), "只能确认计划中的发布范围");
      require(check(v).get("实际交付工作项全部完成"), "请选择已完成的交付范围");
      d.db.update("UPDATE project_release SET approved_by=? WHERE id=?", d.uid(), id);
    } else {
      if (action.equals("verify") || action.equals("rollback")) {
        require(state.equals("PUBLISHED") && filled(request.note()), "已上线版本需要填写验证或回退结果");
        if (action.equals("rollback")) state = "ROLLED_BACK";
      } else if (action.equals("plan")) {
        require(state.equals("READY"), "仅可发布的版本允许撤回");
        state = "PLANNED";
        // Withdrawing readiness leaves an unchanged delivery scope intact.
      } else {
        boolean publish = action.equals("publish");
        require(state.equals(publish ? "READY" : "PLANNED"), "版本当前状态无法执行此操作");
        var flags = check(v);
        flags.forEach((key, ok) -> require(ok, "请先确认「" + key + "」"));
        d.db.update(
            "INSERT INTO release_check(release_id,actor,details) VALUES(?,?,?)",
            id,
            d.uid(),
            json.writeValueAsString(flags));
        if (publish) {
          require(filled(request.note()), "请填写实际部署结果");
          d.db.update(
              "UPDATE project_release SET published_at=NOW(),snapshot=? WHERE id=?",
              json.writeValueAsString(detail(id)),
              id);
        }
        state = publish ? "PUBLISHED" : "READY";
      }
    }
    d.db.update("UPDATE project_release SET state=?,revision=revision+1 WHERE id=?", state, id);
    event(p, id, action.toUpperCase(), request.note());
    return detail(id);
  }
}
