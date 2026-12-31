package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** 当前用户在项目中的身份、菜单，以及成员角色维护。 */
@RestController
@Transactional
public class MemberApi {
  final Delivery d;
  final Access a;

  public MemberApi(Delivery d, Access a) {
    this.d = d;
    this.a = a;
  }

  @GetMapping("/projects/{p}/me")
  public Map<String, Object> me(@PathVariable long p) {
    var w = a.read(p);
    var menus = new ArrayList<String>();
    // 菜单与管理入口一律看真实角色，不受分级权限开关影响，避免关闭开关后普通成员出现总览等管理菜单。
    boolean manager = w.has("PM") || w.has("PRODUCT") || w.has("LEAD") || w.admin();
    if (manager) menus.add("overview");
    if (w.formal()) menus.add("my");
    menus.add("board");
    if (w.formal() || w.admin()) menus.add("sprints");
    if (a.seesRequirements(w)) menus.add("requirements");
    menus.add("tasks");
    boolean testing = a.testing(p);
    if (testing) menus.add("cases");
    // 成果继续登记，暂时不展示独立汇总页。
    menus.add("discussions");
    if (w.formal() || w.admin()) menus.add("resources");
    menus.add("knowledge");
    if (a.managesMembers(w)) menus.add("settings");
    String home =
        (w.has("PM") || w.has("PRODUCT")) ? "overview" : w.formal() ? "my" : manager ? "overview" : "board";
    var m = new LinkedHashMap<String, Object>();
    m.put("userId", "" + w.user());
    m.put("member", w.member());
    m.put("admin", w.admin());
    m.put("restricted", w.restricted());
    m.put("roles", w.roles());
    m.put("roleNames", w.roles().stream().map(Access.ROLE_NAMES::get).toList());
    m.put("leadTeams", w.leadTeams().stream().map(String::valueOf).toList());
    m.put(
        "can",
        Map.ofEntries(
            Map.entry("pm", w.pm()),
            Map.entry("product", w.product()),
            Map.entry("lead", w.lead()),
            Map.entry("tester", testing && w.tester()),
            Map.entry("developer", a.developer(w)),
            Map.entry("formal", w.formal()),
            Map.entry("manageMembers", a.managesMembers(w)),
            Map.entry("manageSettings", w.realPm() || w.admin()),
            Map.entry("manageSprints", a.managesSprints(w)),
            Map.entry("curateMilestones", w.curatesMilestones()),
            Map.entry("seeRequirements", a.seesRequirements(w)),
            Map.entry("createRequirement", a.createsRequirement(w)),
            Map.entry("createTask", w.pm() || (w.formal() && (!w.restricted() || w.product() || !w.leadTeams().isEmpty() && w.roles().contains("LEAD"))))));
    m.put("menus", menus);
    m.put("home", home);
    m.put(
        "settings",
        d.db.queryForMap(
            "SELECT due_soon_days,stale_days,permission_revision,design_review_enabled,testing_enabled,member_api_enabled FROM project WHERE id=?", p));
    return m;
  }

  @org.springframework.beans.factory.annotation.Autowired private DeveloperGuide developerGuide;

  @GetMapping("/projects/{p}/help-scope")
  public Map<String,Object> help(@PathVariable long p) {
    var w=a.read(p);
    var scope=me(p);
    scope.put("participates", w.formal() && (w.pm() || d.any("""
        SELECT 1 FROM issue i WHERE i.project_id=? AND i.type<>'REQUIREMENT'
        AND (i.owner_id=? OR EXISTS (SELECT 1 FROM issue_collaborator c WHERE c.issue_id=i.id AND c.user_id=?))
        """,p,w.user(),w.user())));
    scope.put("tests", a.testing(p) && w.formal() && (w.pm() || w.tester() || d.any(
        "SELECT 1 FROM issue WHERE project_id=? AND tester_id=?",p,w.user())));
    scope.put("designs", a.seesRequirements(w) && w.formal() && (!w.restricted() || d.any(
        "SELECT 1 FROM issue WHERE project_id=? AND type='REQUIREMENT' AND owner_id=?",p,w.user())));
    boolean reviewActive = d.any("SELECT 1 FROM project WHERE id=? AND design_review_enabled=1",p)
        || d.any("SELECT 1 FROM issue WHERE project_id=? AND requirement_status='REVIEWING'",p);
    scope.put("reviews", reviewActive && a.seesRequirements(w) && w.formal() && !w.has("ASSISTANT") && (w.pm() || d.any(
        "SELECT 1 FROM issue WHERE project_id=? AND type='REQUIREMENT' AND review_user_id=?",p,w.user())));
    // Only project managers receive unverified or private repository names.
    if (w.formal() || w.admin()) {
      boolean manager = a.managesMembers(w);
      var repositories = d.db.queryForList(
          "SELECT repo FROM github_repository_binding WHERE project_id=? AND (is_private=0 OR ?) ORDER BY repo", String.class, p, manager);
      if (manager) repositories.addAll(d.db.queryForList(
          "SELECT repo FROM project_repository_reference WHERE project_id=? ORDER BY repo", String.class, p));
      scope.put("codeRepositories", repositories);
      scope.put("projectCode", d.one("SELECT code FROM project WHERE id=?", p).get("code"));
    }
    if (a.developer(w)) {
      // Managers can prepare templates before work is assigned. Actual writes still require the issue action.
      boolean manager = a.managesMembers(w);
      scope.put("developer", developerGuide.chapters(w,
          manager || Boolean.TRUE.equals(scope.get("designs")),
          manager || Boolean.TRUE.equals(scope.get("participates"))));
    }
    return scope;
  }

  /** 可被选择的成员：按角色过滤，供负责人、协助人、测试人、评审人下拉使用。 */
  @GetMapping("/projects/{p}/people")
  public List<Map<String, Object>> people(@PathVariable long p) {
    a.read(p);
    return Access.out(
        d.db.queryForList(
            """
SELECT CAST(m.id AS CHAR) member_id,CAST(u.id AS CHAR) user_id,u.nickname,u.username,m.role legacy_role,
COALESCE((SELECT GROUP_CONCAT(r.role ORDER BY FIELD(r.role,'PM','ASSISTANT','PRODUCT','LEAD','DEV','TEST','GUEST')) FROM project_member_role r WHERE r.member_id=m.id),
  CASE m.role WHEN 'OWNER' THEN 'PM' WHEN 'GUEST' THEN 'GUEST' WHEN 'MANAGER' THEN 'LEAD' ELSE 'DEV' END) roles,
(SELECT GROUP_CONCAT(s.team_id) FROM project_member_scope s JOIN project_team t ON t.id=s.team_id WHERE s.member_id=m.id AND t.project_id=m.project_id) lead_teams,
(SELECT CAST(tm.team_id AS CHAR) FROM project_team_member tm JOIN project_team t ON t.id=tm.team_id WHERE tm.user_id=u.id AND t.project_id=m.project_id AND tm.is_main=1 LIMIT 1) main_team_id,
(SELECT GROUP_CONCAT(tm.team_id ORDER BY tm.is_main DESC) FROM project_team_member tm JOIN project_team t ON t.id=tm.team_id WHERE tm.user_id=u.id AND t.project_id=m.project_id) team_ids
FROM project_member m JOIN user u ON u.id=m.user_id AND u.enabled=1
WHERE m.project_id=? ORDER BY FIELD(m.role,'OWNER','MANAGER','DEVELOPER','GUEST'),u.nickname
""",
            p));
  }

  public record Roles(Integer revision, List<String> roles, List<Long> teamIds) {}

  /** 设置成员角色（多选）和组长管辖小组。项目经理或系统管理员。 */
  @PutMapping("/projects/{p}/members/{mid}/roles")
  public void roles(@PathVariable long p, @PathVariable long mid, @RequestBody Roles in) {
    var w = a.who(p);
    allow(a.managesMembers(w));
    if (in.revision() == null
        || d.db.update(
                "UPDATE project SET permission_revision=permission_revision+1 WHERE id=? AND permission_revision=?",
                p,
                in.revision())
            != 1) throw conflict();
    var row = d.one("SELECT user_id,role FROM project_member WHERE id=? AND project_id=? FOR UPDATE", mid, p);
    require(in.roles() != null && !in.roles().isEmpty(), "请至少选择一个角色");
    require(Access.ROLES.containsAll(in.roles()), "无效的角色");
    var roles = new TreeSet<String>(Comparator.comparingInt(Access.ROLES::indexOf));
    roles.addAll(in.roles());
    if (!a.testing(p) && roles.contains("TEST"))
      require(a.roles(mid, "" + row.get("role")).contains("TEST"), "当前项目未开启测试流程");
    require(!roles.contains("GUEST") || roles.size() == 1, "访客不能同时拥有其他角色");
    require(!roles.contains("ASSISTANT") || Collections.disjoint(roles, Set.of("PM","PRODUCT","LEAD")),
        "项目助理可兼任开发、测试，不能兼任审批和管理角色");
    var teams = in.teamIds() == null ? List.<Long>of() : in.teamIds();
    require(roles.contains("LEAD") || teams.isEmpty(), "只有组长需要设置管辖小组");
    require(!roles.contains("LEAD") || !teams.isEmpty(), "请为组长选择至少一个管辖小组");
    require(!"OWNER".equals(row.get("role")) || roles.contains("PM"), "项目所有者必须保留项目经理角色；如需调整，请先移交项目");
    boolean wasPm = a.roles(mid, "" + row.get("role")).contains("PM");
    if (wasPm && !roles.contains("PM"))
      require(
          d.count(
                  "SELECT COUNT(*) FROM project_member m JOIN project_member_role r ON r.member_id=m.id AND r.role='PM'"
                      + " JOIN user u ON u.id=m.user_id AND u.enabled=1 WHERE m.project_id=? AND m.id<>?",
                  p,
                  mid)
              > 0,
          "项目至少需要保留一位项目经理");
    d.db.update("DELETE FROM project_member_role WHERE member_id=?", mid);
    for (String r : roles) d.db.update("INSERT INTO project_member_role(member_id,role) VALUES(?,?)", mid, r);
    d.db.update("DELETE FROM project_member_scope WHERE member_id=?", mid);
    for (Long t : new TreeSet<>(teams)) {
      d.one("SELECT id FROM project_team WHERE project_id=? AND id=?", p, t);
      d.db.update("INSERT INTO project_member_scope(member_id,team_id) VALUES(?,?)", mid, t);
    }
    // 项目所有者唯一，由「移交项目」维护；其余成员按是否访客写入旧的项目身份
    String legacy = "OWNER".equals(row.get("role")) ? "OWNER" : roles.contains("GUEST") ? "GUEST" : "DEVELOPER";
    d.db.update("UPDATE project_member SET role=? WHERE id=?", legacy, mid);
    d.log("MEMBER_ROLES", mid);
    d.signal(p, "PERMISSION", mid);
  }

  public record Switch(Integer revision, Boolean enabled) {}

  /** 按角色限制权限的开关。 */
  @PutMapping("/projects/{p}/role-restriction")
  public void restriction(@PathVariable long p, @RequestBody Switch in) {
    var w = a.who(p);
    allow(a.managesMembers(w));
    require(in.enabled() != null, "请选择权限模式");
    if (in.revision() == null
        || d.db.update(
                "UPDATE project SET permission_revision=permission_revision+1,tiered_permission=? WHERE id=? AND permission_revision=?",
                in.enabled(),
                p,
                in.revision())
            != 1) throw conflict();
    d.log(in.enabled() ? "ROLE_RESTRICTION_ON" : "ROLE_RESTRICTION_OFF", p);
    d.signal(p, "PERMISSION", p);
  }

  @PutMapping("/projects/{p}/design-review")
  public void designReview(@PathVariable long p, @RequestBody Switch in) {
    var w = a.who(p);
    allow(w.realPm() || w.admin());
    require(in.enabled() != null, "请选择需求设计评审模式");
    if (in.revision() == null || d.db.update(
        "UPDATE project SET design_review_enabled=?, permission_revision=permission_revision+1 WHERE id=? AND permission_revision=?",
        in.enabled(), p, in.revision()) != 1) throw conflict();
    d.log(in.enabled() ? "DESIGN_REVIEW_ON" : "DESIGN_REVIEW_OFF", p);
    d.signal(p, "PERMISSION", p);
  }

  @PutMapping("/projects/{p}/workflow/{feature}")
  public void workflow(@PathVariable long p, @PathVariable String feature, @RequestBody Switch in) {
    allow(a.managesMembers(a.who(p)));
    require(in.enabled() != null && Set.of("testing","member-api").contains(feature), "请核对开关");
    boolean testing = feature.equals("testing");
    String column = testing ? "testing_enabled" : "member_api_enabled";
    if (in.revision() == null || d.db.update(
        "UPDATE project SET " + column + "=?, permission_revision=permission_revision+1"
            + " WHERE id=? AND deleted=0 AND permission_revision=?",
        in.enabled(), p, in.revision()) != 1) throw conflict();
    if (testing && !in.enabled()) {
      // Return ongoing reviews to the owner, retaining prior rounds and case evidence.
      d.db.update("""
UPDATE issue i
JOIN issue_group g ON g.id=i.issue_group_id AND g.project_id=i.project_id
JOIN issue_group dev ON dev.project_id=i.project_id AND dev.stage='DEV'
SET i.issue_group_id=IF(g.stage='TEST',dev.id,i.issue_group_id),
    i.sub_status=IF(g.stage='TEST',NULL,i.sub_status),
    i.stage_since=IF(g.stage='TEST',NOW(),i.stage_since),
    i.tester_id=NULL, i.revision=i.revision+1
WHERE i.type<>'REQUIREMENT' AND g.stage<>'DONE' AND i.project_id=? AND (g.stage='TEST' OR i.tester_id IS NOT NULL)
""", p);
    }
    d.log((testing ? "TESTING_" : "MEMBER_API_") + (in.enabled() ? "ON" : "OFF"), p);
    d.signal(p, "PERMISSION", p);
  }

  public record Settings(Integer revision, Integer dueSoonDays, Integer staleDays) {}

  @PutMapping("/projects/{p}/delivery-settings")
  public void settings(@PathVariable long p, @RequestBody Settings in) {
    var w = a.who(p);
    allow(w.realPm() || w.admin());
    require(in.dueSoonDays() != null && in.dueSoonDays() >= 0 && in.dueSoonDays() <= 30, "即将到期天数为 0～30");
    require(in.staleDays() != null && in.staleDays() >= 1 && in.staleDays() <= 30, "无进展天数为 1～30");
    if (in.revision() == null
        || d.db.update(
                "UPDATE project SET permission_revision=permission_revision+1,due_soon_days=?,stale_days=? WHERE id=? AND permission_revision=?",
                in.dueSoonDays(),
                in.staleDays(),
                p,
                in.revision())
            != 1) throw conflict();
  }
}
