package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import com.shimi.gogoscrum.user.model.User;
import java.math.BigInteger;
import java.util.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/**
 * V3 授权入口。所有业务授权都经过这里；业务代码不直接读取"按角色限制权限"开关。
 *
 * <p>开关关闭时，所有正式成员（非访客）拥有项目经理、产品经理、组长、开发、测试的全部业务权限；
 * 维护成员角色和切换开关仍只限项目经理或系统管理员。
 */
@Service
public class Access {
  public static final List<String> ROLES = List.of("PM", "ASSISTANT", "PRODUCT", "LEAD", "DEV", "TEST", "GUEST");
  public static final Map<String, String> ROLE_NAMES =
      Map.of("PM", "项目经理", "ASSISTANT", "项目助理", "PRODUCT", "产品经理", "LEAD", "组长", "DEV", "开发", "TEST", "测试", "GUEST", "访客");

  final Delivery d;

  public Access(Delivery d) {
    this.d = d;
  }

  /** 当前用户在某项目中的身份。 */
  public record Who(
      long project,
      long user,
      boolean member,
      boolean admin,
      boolean restricted,
      Set<String> roles,
      Set<Long> leadTeams) {
    public boolean formal() {
      return member && !roles.contains("GUEST") && !roles.isEmpty();
    }

    boolean eff(String role) {
      if (!formal()) return false;
      return !restricted || roles.contains(role);
    }

    public boolean pm() {
      return eff("PM");
    }

    /** 知识库管理仅认真实项目经理和系统管理员。关闭分级也不扩大修改范围。 */
    public boolean editsKnowledge(Object creator) {
      return admin || realPm() || (formal() && is(creator, user));
    }

    public boolean product() {
      return eff("PRODUCT");
    }

    public boolean lead() {
      return eff("LEAD");
    }

    public boolean tester() {
      return eff("TEST");
    }

    /** 真实持有项目经理角色（不受开关影响），用于成员管理。 */
    public boolean realPm() {
      return member && roles.contains("PM");
    }

    /** 真实持有某角色（不受分级开关影响），用于菜单和管理入口。 */
    public boolean curatesMilestones() {
      return realPm() || has("ASSISTANT");
    }

    public boolean has(String role) {
      return member && roles.contains(role);
    }

    public boolean leads(Object teamId) {
      if (!formal()) return false;
      if (!restricted) return true;
      return roles.contains("LEAD") && teamId != null && leadTeams.contains(num(teamId));
    }

    public boolean readable() {
      return member || admin;
    }
  }

  public long uid() {
    return d.uid();
  }

  boolean admin() {
    var p = SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    return p instanceof User u && u.isAdmin();
  }

  public Who who(long p) {
    return who(p, uid(), admin());
  }

  /**
   * 角色表与项目身份（project_member.role）保持一致。邀请加入、设为访客、移交项目等旧入口只改项目身份，
   * 这里在发现不一致时补齐：没有角色的按身份补默认角色；访客只保留访客；非访客去掉访客；所有者必有项目经理。
   */
  public void syncRoles(long p) {
    boolean mismatch =
        d.any(
            """
SELECT 1 FROM project_member m WHERE m.project_id=? AND (
 NOT EXISTS(SELECT 1 FROM project_member_role r WHERE r.member_id=m.id)
 OR (m.role='GUEST' AND EXISTS(SELECT 1 FROM project_member_role r WHERE r.member_id=m.id AND r.role<>'GUEST'))
 OR (m.role<>'GUEST' AND EXISTS(SELECT 1 FROM project_member_role r WHERE r.member_id=m.id AND r.role='GUEST'))
 OR (m.role='OWNER' AND NOT EXISTS(SELECT 1 FROM project_member_role r WHERE r.member_id=m.id AND r.role='PM')))
""",
            p);
    if (!mismatch) return;
    d.db.update(
        "DELETE r FROM project_member_role r JOIN project_member m ON m.id=r.member_id WHERE m.project_id=? AND m.role='GUEST' AND r.role<>'GUEST'",
        p);
    d.db.update(
        "DELETE r FROM project_member_role r JOIN project_member m ON m.id=r.member_id WHERE m.project_id=? AND m.role<>'GUEST' AND r.role='GUEST'",
        p);
    d.db.update(
        "DELETE s FROM project_member_scope s JOIN project_member m ON m.id=s.member_id WHERE m.project_id=? AND m.role='GUEST'", p);
    d.db.update(
        "INSERT IGNORE INTO project_member_role(member_id,role) SELECT m.id,CASE m.role WHEN 'OWNER' THEN 'PM'"
            + " WHEN 'GUEST' THEN 'GUEST' WHEN 'MANAGER' THEN 'LEAD' ELSE 'DEV' END FROM project_member m"
            + " WHERE m.project_id=? AND NOT EXISTS(SELECT 1 FROM project_member_role r WHERE r.member_id=m.id)",
        p);
    d.db.update(
        "INSERT IGNORE INTO project_member_role(member_id,role) SELECT m.id,'PM' FROM project_member m WHERE m.project_id=? AND m.role='OWNER'",
        p);
  }

  public Who who(long p, long u, boolean admin) {
    syncRoles(p);
    var rows =
        d.db.queryForList(
            "SELECT m.id,m.role FROM project_member m JOIN user u ON u.id=m.user_id AND u.enabled=1"
                + " JOIN project p ON p.id=m.project_id AND p.deleted=0 WHERE m.project_id=? AND m.user_id=?",
            p,
            u);
    boolean restricted =
        Boolean.TRUE.equals(
            d.db
                .queryForList(
                    "SELECT tiered_permission FROM project WHERE id=? AND deleted=0", Boolean.class, p)
                .stream()
                .findFirst()
                .orElse(false));
    if (rows.isEmpty()) return new Who(p, u, false, admin, restricted, Set.of(), Set.of());
    long mid = num(rows.getFirst().get("id"));
    var roles = new LinkedHashSet<>(roles(mid, "" + rows.getFirst().get("role")));
    var teams =
        new HashSet<>(
            d.db.queryForList(
                "SELECT s.team_id FROM project_member_scope s JOIN project_team t ON t.id=s.team_id"
                    + " WHERE s.member_id=? AND t.project_id=?",
                Long.class,
                mid,
                p));
    return new Who(p, u, true, admin, restricted || roles.contains("ASSISTANT"), roles, teams);
  }

  /** 读取成员角色；没有角色记录的老成员按项目身份推断。 */
  public List<String> roles(long memberId, String legacy) {
    var list =
        d.db.queryForList(
            "SELECT role FROM project_member_role WHERE member_id=?", String.class, memberId);
    if (!list.isEmpty()) return list.stream().sorted(Comparator.comparingInt(ROLES::indexOf)).toList();
    // 通过邀请、批量导入等旧入口加入的成员还没有角色记录，按项目身份补齐并保存
    String role =
        switch (legacy) {
          case "OWNER" -> "PM";
          case "GUEST" -> "GUEST";
          case "MANAGER" -> "LEAD";
          default -> "DEV";
        };
    d.db.update("INSERT IGNORE INTO project_member_role(member_id,role) VALUES(?,?)", memberId, role);
    return List.of(role);
  }

  public Who read(long p) {
    var w = who(p);
    allow(w.readable());
    return w;
  }

  public Who readOutputs(long p) {
    var w = read(p);
    allow(w.formal() || w.admin());
    return w;
  }

  public Who formal(long p) {
    var w = who(p);
    allow(w.formal());
    return w;
  }

  // ---------- 需求 ----------

  public boolean seesRequirements(Who w) {
    return w.admin() || w.pm() || w.product() || w.lead();
  }

  public boolean seesRequirement(Who w, Map<String, Object> r) {
    if (w.admin() || w.pm() || w.product()) return true;
    return w.lead() && num(r.get("design_version")) > 0;
  }

  public boolean createsRequirement(Who w) {
    return w.pm() || w.product();
  }

  public boolean editsRequirement(Who w, Map<String, Object> r) {
    return w.pm() || (w.product() && (!w.restricted() || is(r.get("created_by_user_id"), w.user())));
  }

  public boolean writesDesign(Who w, Map<String, Object> r) {
    if (!w.formal()) return false;
    return !w.restricted() || is(r.get("owner_id"), w.user());
  }

  public boolean reviewsDesign(Who w, Map<String, Object> r) {
    if (!w.formal() || w.has("ASSISTANT")) return false;
    return !w.restricted() || w.pm() || is(r.get("review_user_id"), w.user());
  }

  // ---------- 任务 ----------

  public boolean participant(long issueId, long user, Object ownerId) {
    return is(ownerId, user)
        || d.any("SELECT 1 FROM issue_collaborator WHERE issue_id=? AND user_id=?", issueId, user);
  }

  /** 创建任务：项目经理；产品经理（自己创建的需求下）；组长（所管小组）。 */
  public boolean createsTask(Who w, Object teamId, Map<String, Object> requirement) {
    if (w.pm()) return true;
    if (!w.formal()) return false;
    if (!w.restricted()) return true;
    if (w.product() && requirement != null && is(requirement.get("created_by_user_id"), w.user()))
      return true;
    return w.leads(teamId);
  }

  /** 修改任务信息、负责人、协助人、截止时间、用例。 */
  public boolean editsTask(Who w, Map<String, Object> t) {
    if (w.pm()) return true;
    if (!w.formal()) return false;
    if (!w.restricted()) return true;
    if (w.product() && is(t.get("created_by_user_id"), w.user())) return true;
    return w.leads(t.get("team_id"));
  }

  /** 开始、提交进展、确认完成：参与者或项目经理。 */
  public boolean executes(Who w, Map<String, Object> t) {
    if (w.pm()) return true;
    if (!w.formal()) return false;
    if (!w.restricted()) return true;
    return participant(num(t.get("id")), w.user(), t.get("owner_id"));
  }

  public boolean blocks(Who w, Map<String, Object> t) {
    return executes(w, t) || (w.formal() && w.restricted() && w.leads(t.get("team_id")));
  }

  public boolean tests(Who w, Map<String, Object> t) {
    if (w.pm()) return true;
    if (!w.formal()) return false;
    if (!w.restricted()) return true;
    return is(t.get("tester_id"), w.user());
  }

  public boolean assignsTester(Who w, Map<String, Object> t) {
    return w.pm() || (w.formal() && w.leads(t.get("team_id")));
  }

  public boolean archives(Who w) {
    return w.pm();
  }

  public boolean cancels(Who w, Map<String, Object> t) {
    return w.pm() || (w.formal() && w.leads(t.get("team_id")));
  }

  public boolean testing(long p) {
    return d.any("SELECT 1 FROM project WHERE id=? AND deleted=0 AND testing_enabled=1", p);
  }

  public boolean developer(Who w) {
    return w.formal() && (managesMembers(w) ||
        d.any("SELECT 1 FROM project WHERE id=? AND deleted=0 AND member_api_enabled=1", w.project()));
  }

  public boolean managesMembers(Who w) {
    return w.realPm() || w.admin();
  }

  public boolean managesSprints(Who w) {
    return w.realPm();
  }

  public static boolean is(Object id, long user) {
    return id != null && num(id) == user;
  }

  // ---------- 输出 ----------

  /** 把 ID 类字段转成字符串，避免前端精度丢失；计数保持数字。 */
  public static Map<String, Object> out(Map<String, Object> row) {
    var m = new LinkedHashMap<String, Object>();
    for (var e : row.entrySet()) {
      Object v = e.getValue();
      String k = e.getKey();
      boolean idKey = k.equals("id") || k.endsWith("_id") || k.endsWith("Id") || k.endsWith("_by");
      if (v instanceof java.math.BigDecimal b) v = b.scale() == 0 ? (Object) b.toBigInteger() : (Object) b.doubleValue();
      if ((v instanceof Long || v instanceof BigInteger) && (idKey || Math.abs(((Number) v).doubleValue()) > 2e9))
        v = v.toString();
      // 全局把 Long 序列化为字符串（保护雪花 ID）；计数等小数字转成 Integer，前端按数字使用
      else if (v instanceof Long || v instanceof BigInteger) v = ((Number) v).intValue();
      else if (v instanceof Boolean || v == null) {
      } else if (k.startsWith("is_") || k.endsWith("_flag")) v = num(v) == 1;
      m.put(k, v);
    }
    return m;
  }

  public static List<Map<String, Object>> out(List<Map<String, Object>> rows) {
    return rows.stream().map(Access::out).toList();
  }
}
