package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import com.shimi.gogoscrum.user.model.User;
import com.shimi.gogoscrum.user.service.UserService;
import com.shimi.gsf.util.SnowflakeIdGenerator;
import jakarta.annotation.security.RolesAllowed;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@Transactional
public class TeamApi {
  private final Delivery d;
  private final UserService users;
  private final Access a;

  public TeamApi(Delivery d, UserService users, Access a) {
    this.d = d;
    this.users = users;
    this.a = a;
  }

  /** 维护小组：项目经理、系统管理员；未按角色限制时所有正式成员。 */
  void teamsWritable(long p) {
    var w = a.who(p);
    allow(a.managesMembers(w) || (!w.restricted() && w.formal()));
  }

  record Account(String username, String nickname, String team, String role, List<String> duties, List<String> roles) {}

  record Batch(Long projectId, List<Account> rows) {}

  @PostMapping("/users/batch")
  @RolesAllowed(User.ROLE_ADMIN)
  public List<Map<String, String>> create(@RequestBody Batch input) {
    require(
        input.rows() != null && !input.rows().isEmpty() && input.rows().size() <= 200,
        "一次导入 1 至 200 人");
    var list = new ArrayList<Map<String, String>>();
    Long p = input.projectId();
    if (p != null) allow(a.managesMembers(a.who(p)));
    boolean testing = p != null && a.testing(p);
    for (var row : input.rows()) {
      require(
          row.username() != null
              && row.username().matches("[a-zA-Z0-9_.@-]{2,40}")
              && filled(row.nickname())
              && row.nickname().length() <= 40,
          "请核对用户名和昵称");
      require(
          !d.any("SELECT 1 FROM user WHERE username=?", row.username()),
          "重复的用户名 " + row.username());
      require(!filled(row.role()) || Set.of("DEVELOPER", "GUEST").contains(row.role()), "无效的项目角色");
      var u = new User();
      u.setUsername(row.username());
      u.setNickname(row.nickname());
      String password = UUID.randomUUID().toString().replace("-", "").substring(0, 20);
      u.setPassword(password);
      long id = users.create(u).getId();
      if (p != null) {
        long mid = SnowflakeIdGenerator.nextId();
        String role = "GUEST".equals(row.role()) ? "GUEST" : "DEVELOPER";
        d.db.update(
            "INSERT INTO"
                + " project_member(id,project_id,user_id,role,join_channel,created_by_user_id,updated_by_user_id)"
                + " VALUES(?,?,?,?,'MANUAL',?,?)",
            mid,
            p,
            id,
            role,
            d.uid(),
            d.uid());
        if (filled(row.team())) {
          long team =
              num(
                  d.one("SELECT id FROM project_team WHERE project_id=? AND name=?", p, row.team())
                      .get("id"));
          add(p, team, id, true);
        }
        var roles = new LinkedHashSet<String>();
        if ("GUEST".equals(role)) roles.add("GUEST");
        else if (row.roles() != null && !row.roles().isEmpty()) roles.addAll(row.roles());
        else roles.add("DEV");
        require(testing || !roles.contains("TEST"), "该项目未开放此角色，请核对导入文件");
        require(Access.ROLES.containsAll(roles) && !roles.contains("PM") && !roles.contains("LEAD") && !roles.contains("ASSISTANT")
            && (!roles.contains("GUEST") || roles.size() == 1), "请核对导入角色，项目经理和组长请在项目成员中设置");
        for (String r : roles) d.db.update("INSERT INTO project_member_role(member_id,role) VALUES(?,?)", mid, r);
      }
      d.log("CREATE_ACCOUNT", id);
      list.add(
          Map.of(
              "username",
              row.username(),
              "nickname",
              row.nickname(),
              "password",
              password,
              "id",
              "" + id));
    }
    return list;
  }

  record Enrollment(Long userId, String username, String nickname, String password) {}

  @GetMapping("/projects/{p}/member-candidates")
  public List<Map<String,Object>> candidates(@PathVariable long p) {
    allow(a.managesMembers(a.read(p)));
    return Access.out(d.db.queryForList("""
        SELECT u.id,u.username,u.nickname FROM user u WHERE u.enabled=1
          AND NOT EXISTS (SELECT 1 FROM project_member m WHERE m.project_id=? AND m.user_id=u.id)
        ORDER BY u.nickname,u.username
        """,p));
  }

  @PostMapping("/projects/{p}/enroll")
  public Map<String,String> enroll(@PathVariable long p, @RequestBody Enrollment in) {
    allow(a.managesMembers(a.read(p)));
    d.one("SELECT id FROM project WHERE id=? AND deleted=0 FOR UPDATE", p);
    long uid;
    if (in.userId() != null) {
      require(in.username()==null && in.password()==null && in.nickname()==null, "请选择一种添加方式");
      uid = in.userId();
      require(d.any("SELECT 1 FROM user WHERE id=? AND enabled=1",uid), "账号不存在或已停用");
    } else {
      require(in.username()!=null && in.username().matches("[a-zA-Z0-9_.@-]{2,40}"), "请核对用户名格式");
      require(filled(in.password()) && in.password().length()>=6
          && in.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=72, "初始密码至少 6 位，最多 72 字节");
      require(!d.any("SELECT 1 FROM user WHERE username=?",in.username()), "用户名已存在，请选择已有账号");
      var user = new User();
      user.setUsername(in.username());
      user.setNickname(filled(in.nickname()) ? TaskFlow.text(in.nickname(),40,"昵称",true) : in.username());
      user.setPassword(in.password());
      uid = users.create(user).getId();
      d.log("CREATE_ACCOUNT", uid);
    }
    require(!d.any("SELECT 1 FROM project_member WHERE project_id=? AND user_id=?",p,uid),"该账号已是项目成员");
    long mid = SnowflakeIdGenerator.nextId();
    d.db.update("""
        INSERT INTO project_member(id,project_id,user_id,role,join_channel,created_by_user_id,updated_by_user_id)
        VALUES(?,?,?,'DEVELOPER','MANUAL',?,?)
        """,mid,p,uid,d.uid(),d.uid());
    d.db.update("INSERT INTO project_member_role(member_id,role) VALUES(?,'DEV')",mid);
    d.db.update("UPDATE project SET permission_revision=permission_revision+1 WHERE id=?",p);
    d.log("ADD_MEMBER", mid);
    d.signal(p, "PERMISSION", p);
    return Map.of("memberId", ""+mid,"userId",""+uid);
  }

  @GetMapping("/projects/{p}/teams")
  public Map<String, Object> teams(@PathVariable long p) {
    var w = a.read(p);
    return Map.of(
        "actions", Map.of("testing", a.testing(p), "memberApi", d.any("SELECT 1 FROM project WHERE id=? AND member_api_enabled=1",p), "tiered", w.restricted(), "designReview", d.any("SELECT 1 FROM project WHERE id=? AND design_review_enabled=1",p), "canConfigure", a.managesMembers(w),
            "canEditTeams", a.managesMembers(w) || (!w.restricted() && w.formal()),
            "canCreate", w.formal(),
            "revision", d.count("SELECT permission_revision FROM project WHERE id=?",p)),
        "teams",
        d.db.queryForList("SELECT id,name FROM project_team WHERE project_id=? ORDER BY id", p),
        "members",
        d.db.queryForList(
            """
SELECT CAST(m.id AS CHAR) id,m.user_id,u.nickname,u.username,u.enabled,m.role,
(SELECT GROUP_CONCAT(s.team_id) FROM project_member_scope s JOIN project_team t ON t.id=s.team_id WHERE s.member_id=m.id AND t.project_id=m.project_id) scopes,
(SELECT GROUP_CONCAT(d.duty) FROM project_member_duty d WHERE d.member_id=m.id) duties,
(SELECT GROUP_CONCAT(r.role ORDER BY FIELD(r.role,'PM','ASSISTANT','PRODUCT','LEAD','DEV','TEST','GUEST')) FROM project_member_role r WHERE r.member_id=m.id) roles,
(SELECT GROUP_CONCAT(tm.team_id ORDER BY tm.is_main DESC) FROM project_team_member tm JOIN project_team t ON tm.team_id=t.id WHERE tm.user_id=u.id AND t.project_id=m.project_id) teams
FROM project_member m JOIN user u ON m.user_id=u.id WHERE m.project_id=? ORDER BY FIELD(m.role,'OWNER','MANAGER','DEVELOPER','GUEST'),u.nickname
""",
            p),
        "categories",
        d.db.queryForList("SELECT id,name FROM doc_category WHERE project_id=? ORDER BY name", p));
  }

  record Team(String name) {}

  @PostMapping("/projects/{p}/teams")
  public void createTeam(@PathVariable long p, @RequestBody Team team) {
    teamsWritable(p);
    require(filled(team.name()), "请输入小组名称");
    d.db.update("INSERT INTO project_team(project_id,name) VALUES(?,?)", p, team.name().trim());
    d.log("NEW_TEAM", p);
  }

  @PutMapping("/projects/{p}/teams/{id}")
  public void rename(@PathVariable long p, @PathVariable long id, @RequestBody Team team) {
    teamsWritable(p);
    require(filled(team.name()), "请输入小组名称");
    d.same("project_team", p, id);
    d.db.update("UPDATE project_team SET name=? WHERE id=?", team.name().trim(), id);
    d.log("RENAME_TEAM", id);
  }

  @GetMapping("/projects/{p}/teams/{id}/deletion-blockers")
  public List<Map<String,Object>> deletionBlockers(@PathVariable long p, @PathVariable long id) {
    teamsWritable(p);
    d.same("project_team", p, id);
    return d.deletionIssues(p, id, true);
  }

  @DeleteMapping("/projects/{p}/teams/{id}")
  public void remove(@PathVariable long p, @PathVariable long id) {
    teamsWritable(p);
    d.same("project_team", p, id);
    require(
        !d.any("SELECT 1 FROM issue i JOIN issue_group g ON g.id=i.issue_group_id WHERE i.team_id=? AND g.stage<>'DONE'", id), "请先转移未完成工作");
    d.db.update("DELETE FROM project_member_scope WHERE team_id=?", id);
    d.db.update("DELETE FROM project_team_member WHERE team_id=?", id);
    d.db.update("DELETE FROM project_team WHERE id=?", id);
    d.log("DELETE_TEAM", id);
  }

  void add(long p, long team, long user, boolean main) {
    if (main)
      d.db.update(
          "UPDATE project_team_member tm JOIN project_team t ON t.id=tm.team_id SET tm.is_main=0"
              + " WHERE tm.user_id=? AND t.project_id=?",
          user,
          p);
    d.db.update(
        "INSERT INTO project_team_member(team_id,user_id,is_main) VALUES(?,?,?) ON DUPLICATE KEY"
            + " UPDATE is_main=?",
        team,
        user,
        main,
        main);
  }

  record Member(long userId, boolean main) {}

  @PostMapping("/teams/{id}/members")
  public void join(@PathVariable long id, @RequestBody Member m) {
    long p = num(d.one("SELECT project_id FROM project_team WHERE id=?", id).get("project_id"));
    teamsWritable(p);
    require(filled(d.role(p, m.userId())), "成员不属于此项目");
    add(p, id, m.userId(), m.main());
    d.log("TEAM_MEMBER", m.userId());
  }

  @DeleteMapping("/teams/{id}/members/{u}")
  public void leave(@PathVariable long id, @PathVariable long u) {
    teamsWritable(num(d.one("SELECT project_id FROM project_team WHERE id=?", id).get("project_id")));
    d.db.update("DELETE FROM project_team_member WHERE team_id=? AND user_id=?", id, u);
    d.log("TEAM_REMOVE", u);
  }

  void setDuties(long id, List<String> values) {
    require(values != null && DUTIES.containsAll(values), "无效职责");
    d.db.update("DELETE FROM project_member_duty WHERE member_id=?", id);
    for (var name : new HashSet<>(values))
      d.db.update("INSERT INTO project_member_duty VALUES(?,?)", id, name);
    d.log("DUTIES", id);
  }

}
