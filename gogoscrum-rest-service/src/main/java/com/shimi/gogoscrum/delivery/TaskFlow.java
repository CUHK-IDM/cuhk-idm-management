package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import java.util.*;
import org.springframework.stereotype.Service;

/** V3 任务与需求状态流转的公共逻辑。所有流转都在调用方的事务内执行，并锁定任务行。 */
@Service
public class TaskFlow {
  final Delivery d;
  final Notifier n;

  public TaskFlow(Delivery d, Notifier n) {
    this.d = d;
    this.n = n;
  }

  public static final Map<String, String> STATUS_NAMES =
      Map.of(
          "TODO", "未开始",
          "DEV", "执行中",
          "WAIT_TEST", "待测试",
          "TESTING", "测试中",
          "WAIT_ARCHIVE", "待归档",
          "ARCHIVED", "已归档",
          "CANCELLED", "已取消");

  public static final Map<String, String> REQ_NAMES =
      Map.of(
          "DESIGNING", "待设计",
          "REVIEWING", "待评审",
          "DESIGNED", "设计已归档",
          "IN_PROGRESS", "实施中",
          "DONE", "已完成",
          "CLOSED", "已关闭");

  /** 读取任务（不含需求），可选择加行锁。 */
  public Map<String, Object> task(long id, boolean lock) {
    return d.one(
        "SELECT i.*,g.stage,p.testing_enabled FROM issue i JOIN project p ON p.id=i.project_id JOIN issue_group g ON g.id=i.issue_group_id"
            + " WHERE i.id=? AND i.type<>'REQUIREMENT'"
            + (lock ? " FOR UPDATE" : ""),
        id);
  }

  public Map<String, Object> requirement(long id, boolean lock) {
    return d.one(
        "SELECT * FROM issue WHERE id=? AND type='REQUIREMENT'" + (lock ? " FOR UPDATE" : ""), id);
  }

  public static String status(Map<String, Object> t) {
    String stage = "" + t.get("stage");
    Object sub = t.get("sub_status");
    if (("TEST".equals(stage) || "DONE".equals(stage)) && sub != null) return "" + sub;
    return switch (stage) {
      case "TEST" -> "WAIT_TEST";
      case "DONE" -> "ARCHIVED";
      default -> stage;
    };
  }

  public static void revision(Map<String, Object> row, Integer revision) {
    if (revision == null || !Objects.equals(revision, ((Number) row.get("revision")).intValue()))
      throw conflict();
  }

  public long project(Map<String, Object> row) {
    return num(row.get("project_id"));
  }

  /** 把任务移动到目标阶段和子状态，记录流转并刷新所属需求。 */
  public void move(Map<String, Object> t, String to, String sub, String note) {
    long id = num(t.get("id")), p = project(t);
    String from = "" + t.get("stage");
    boolean wasArchived = "DONE".equals(from) && "ARCHIVED".equals(status(t));
    boolean archived = "DONE".equals(to) && "ARCHIVED".equals(sub);
    int changed =
        d.db.update(
            """
UPDATE issue i JOIN issue_group g ON g.project_id=i.project_id AND g.stage=?
SET i.issue_group_id=g.id,i.sub_status=?,i.stage_since=IF(?<>?,NOW(),i.stage_since),
i.completed_time=IF(?,NOW(),NULL),i.revision=i.revision+1,i.updated_time=NOW(),i.updated_by_user_id=?
WHERE i.id=?
""",
            to,
            sub,
            from,
            to,
            archived,
            d.uid(),
            id);
    if (changed != 1) throw conflict();
    int delta = (archived ? 1 : 0) - (wasArchived ? 1 : 0);
    if (delta != 0)
      d.db.update(
          "UPDATE sprint SET done_issue_count=GREATEST(0,done_issue_count+?) WHERE id=?",
          delta,
          t.get("sprint_id"));
    history(id, from, to, note);
    if (t.get("requirement_id") != null) refreshRequirement(num(t.get("requirement_id")));
    d.signal(p, "ISSUE", id);
  }

  public void history(long id, String from, String to, String note) {
    d.db.update(
        "INSERT INTO issue_stage_history(issue_id,actor,old_stage,new_stage,note) VALUES(?,?,?,?,?)",
        id,
        d.uid(),
        from,
        to,
        note);
  }

  public void change(long id, String field, Object before, Object after, String reason) {
    d.db.update(
        "INSERT INTO issue_change(issue_id,actor,field,old_value,new_value,reason) VALUES(?,?,?,?,?,?)",
        id,
        d.uid(),
        field,
        before == null ? null : cut("" + before),
        after == null ? null : cut("" + after),
        reason == null ? null : cut(reason));
  }

  static String cut(String s) {
    return s.length() > 500 ? s.substring(0, 500) : s;
  }

  /** 需求状态：设计已归档后由任务汇总得出。 */
  public void refreshRequirement(long rid) {
    var r = requirement(rid, true);
    String status = "" + r.get("requirement_status");
    if (!Set.of("DESIGNED", "IN_PROGRESS", "DONE").contains(status)) return;
    var c =
        d.db.queryForMap(
            "SELECT COUNT(*) total,COALESCE(SUM(i.sub_status='ARCHIVED' AND g.stage='DONE'),0) done"
                + " FROM issue i JOIN issue_group g ON g.id=i.issue_group_id"
                + " WHERE i.requirement_id=? AND i.type<>'REQUIREMENT' AND COALESCE(i.sub_status,'')<>'CANCELLED'",
            rid);
    long total = ((Number) c.get("total")).longValue(), done = ((Number) c.get("done")).longValue();
    String next = total == 0 ? "DESIGNED" : done == total ? "DONE" : "IN_PROGRESS";
    if (next.equals(status)) return;
    d.db.update(
        "UPDATE issue SET requirement_status=?,completed_time=IF(?='DONE',NOW(),NULL),revision=revision+1,updated_time=NOW() WHERE id=?",
        next,
        next,
        rid);
    d.db.update(
        "INSERT INTO issue_stage_history(issue_id,actor,old_stage,new_stage,note) VALUES(?,?,?,?,?)",
        rid,
        d.uid(),
        status,
        next,
        "DONE".equals(next) ? "全部任务已归档，需求自动完成" : "任务变化，需求状态自动更新");
    if ("DONE".equals(next))
      n.emit(
          "N11",
          project(r),
          "REQUIREMENT",
          rid,
          "需求已完成：" + r.get("name"),
          "全部任务已归档",
          List.of(r.get("created_by_user_id"), r.get("review_user_id") == null ? r.get("owner_id") : r.get("review_user_id")));
  }

  /** 正式成员（非访客、账号启用）。 */
  public boolean formalMember(long p, Object user) {
    if (user == null) return false;
    return d.any(
        "SELECT 1 FROM project_member m JOIN user u ON u.id=m.user_id AND u.enabled=1"
            + " WHERE m.project_id=? AND m.user_id=? AND m.role<>'GUEST'",
        p,
        num(user));
  }

  public boolean hasRole(long p, Object user, String role) {
    if (user == null) return false;
    return d.any(
        "SELECT 1 FROM project_member m JOIN project_member_role r ON r.member_id=m.id"
            + " JOIN user u ON u.id=m.user_id AND u.enabled=1 WHERE m.project_id=? AND m.user_id=? AND r.role=?",
        p,
        num(user),
        role);
  }

  /** 校验并返回附件 ID：须属于本项目，且由当前用户上传。 */
  public List<Long> files(long p, List<Long> ids) {
    if (ids == null) return List.of();
    var list = new ArrayList<>(new LinkedHashSet<>(ids));
    require(list.size() <= 20, "附件最多 20 个");
    for (Long f : list)
      require(
          f != null
              && d.any(
                  "SELECT 1 FROM file WHERE id=? AND project_id=? AND folder=0 AND created_by_user_id=?",
                  f,
                  p,
                  d.uid()),
          "附件不存在或不属于本项目");
    return list;
  }

  public List<Map<String, Object>> fileRows(String table, String key, Object id) {
    return Access.out(
        d.db.queryForList(
            "SELECT f.id,f.name,f.size,f.type,CONCAT(COALESCE(f.url_prefix,''),f.full_path) url FROM "
                + table
                + " x JOIN file f ON f.id=x.file_id WHERE x."
                + key
                + "=? ORDER BY f.id",
            id));
  }

  public int caseCount(long issueId) {
    return d.count("SELECT COUNT(*) FROM issue_case WHERE issue_id=? AND deleted=0", issueId);
  }

  public static String text(String s, int max, String label, boolean required) {
    if (s == null || s.isBlank()) {
      require(!required, "请填写" + label);
      return null;
    }
    s = s.trim();
    require(s.length() <= max, label + "最多 " + max + " 字");
    return s;
  }
}
