package com.shimi.gogoscrum.delivery;

import com.shimi.gogoscrum.user.model.User;
import com.shimi.gsf.core.exception.BaseServiceException;
import com.shimi.gsf.util.SnowflakeIdGenerator;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
public class Delivery {
  public final JdbcTemplate db;

  public Delivery(JdbcTemplate db) {
    this.db = db;
  }

  public static final List<String> STAGES = List.of("TODO", "DEV", "TEST", "DONE");
  public static final List<String> NAMES = List.of("未开始", "执行中", "测试", "已归档");
  public static final List<String> DUTIES = List.of("PRODUCT", "DEV", "QA", "RELEASE");

  public static BaseServiceException conflict() {
    return new BaseServiceException(
        "deliveryConflict", "其他成员已修改此记录，请保留草稿并刷新后核对。", HttpStatus.CONFLICT);
  }

  public static void require(boolean ok, String msg) {
    if (!ok) throw new BaseServiceException("deliveryRule", msg, HttpStatus.UNPROCESSABLE_ENTITY);
  }

  public static void allow(boolean ok) {
    if (!ok) throw new BaseServiceException("deliveryDenied", "当前账号没有这项操作权限", HttpStatus.FORBIDDEN);
  }

  public static boolean filled(Object s) {
    return s != null && !s.toString().isBlank();
  }

  public static long num(Object s) {
    return Long.parseLong(s.toString());
  }

  public long uid() {
    return ((User) SecurityContextHolder.getContext().getAuthentication().getPrincipal()).getId();
  }

  public int count(String sql, Object... args) {
    return db.queryForObject(sql, Integer.class, args);
  }

  // 删除预览不代替真正删除时的校验。小组只检查非 DONE 工作，迭代须包括全部历史记录。
  List<Map<String, Object>> deletionIssues(long project, long id, boolean team) {
    var rows = db.queryForList("""
        SELECT i.id,IF(i.type='REQUIREMENT','REQUIREMENT','TASK') kind,
          CONCAT(p.code,'-',i.code) code,i.name,u.nickname owner_name,
          i.requirement_status status,g.stage,i.sub_status,s.name sprint_name
        FROM issue i JOIN project p ON p.id=i.project_id
        LEFT JOIN issue_group g ON g.id=i.issue_group_id
        LEFT JOIN user u ON u.id=i.owner_id LEFT JOIN sprint s ON s.id=i.sprint_id AND s.project_id=i.project_id
        WHERE i.project_id=? AND
        """ + (team ? "i.team_id=? AND g.stage<>'DONE'" : "i.sprint_id=?")
        + " ORDER BY i.type='REQUIREMENT' DESC,i.code", project, id);
    for (var row : rows) {
      if ("TASK".equals(row.get("kind"))) row.put("status", TaskFlow.status(row));
      row.remove("stage");
      row.remove("sub_status");
    }
    return Access.out(rows);
  }

  public boolean any(String sql, Object... args) {
    return count("SELECT EXISTS(" + sql + ")", args) == 1;
  }

  public Map<String, Object> one(String sql, Object... args) {
    var rows = db.queryForList(sql, args);
    require(!rows.isEmpty(), "记录不存在或已被移除");
    return rows.getFirst();
  }

  public String role(long p, long u) {
    var r =
        db.queryForList(
            "SELECT m.role FROM project_member m JOIN user u ON m.user_id=u.id AND u.enabled=1 JOIN"
                + " project p ON p.id=m.project_id WHERE p.deleted=0 AND m.project_id=? AND"
                + " m.user_id=?",
            String.class,
            p,
            u);
    return r.isEmpty() ? "" : r.getFirst();
  }

  public void member(long p) {
    allow(!role(p, uid()).isEmpty());
  }

  public void owner(long p) {
    allow("OWNER".equals(role(p, uid())));
  }

  public boolean canWrite(long p, long user) {
    return List.of("OWNER", "MANAGER", "DEVELOPER").contains(role(p, user));
  }

  public boolean tiered(long p) {
    return Boolean.TRUE.equals(db.queryForObject(
        "SELECT tiered_permission FROM project WHERE id=?", Boolean.class, p));
  }

  public boolean manages(long p, long teamId) {
    return managesIssue(p, teamId);
  }

  public boolean managesIssue(long p, Long teamId) {
    String role = role(p, uid());
    if ("OWNER".equals(role)) return true;
    return teamId != null && "MANAGER".equals(role) && any("""
        SELECT 1 FROM project_member m JOIN project_member_scope s ON s.member_id=m.id
        JOIN project_team t ON t.id=s.team_id AND t.project_id=m.project_id
        WHERE m.project_id=? AND m.user_id=? AND s.team_id=?
        """, p, uid(), teamId);
  }

  public static Long nullableId(Object value) {
    return value == null ? null : num(value);
  }

  public Long mainTeam(long p, Long user) {
    if (user == null) return null;
    return db.queryForList("""
        SELECT tm.team_id FROM project_team_member tm JOIN project_team t ON t.id=tm.team_id
        WHERE tm.user_id=? AND t.project_id=? AND tm.is_main=1 LIMIT 1
        """, Long.class, user, p).stream().findFirst().orElse(null);
  }

  public static void unchanged(Object before, Object after, String field) {
    if (!Objects.equals(before, after))
      throw new BaseServiceException("deliveryDenied", "无权修改字段：" + field, HttpStatus.FORBIDDEN);
  }

  public void write(long p) {
    allow(canWrite(p, uid()));
  }

  public void log(String action, long target) {
    db.update(
        "INSERT INTO operation_log(actor,action,target_id) VALUES(?,?,?)", uid(), action, target);
  }

  public void same(String table, long p, Long id) {
    if (id != null)
      require(
          any("SELECT 1 FROM " + table + " WHERE project_id=? AND id=?", p, id), "关联数据必须属于当前项目");
  }

  public void initialize(long p, long user) {
    for (String name : List.of("研发一组", "研发二组", "公共支持组"))
      db.update("INSERT IGNORE INTO project_team(project_id,name) VALUES(?,?)", p, name);
    for (String name :
        List.of("01 项目说明", "02 产品需求", "03 技术设计", "04 开发规范", "05 部署运维", "06 版本记录", "07 会议与决策"))
      db.update("INSERT IGNORE INTO doc_category(project_id,name) VALUES(?,?)", p, name);
    folders(p, user);
    String[] tags = {"技术债", "运维", "性能优化", "客户反馈"};
    String[] colors = {"#8763c6", "#3184cb", "#138878", "#4572ad"};
    for (int i = 0; i < tags.length; i++)
      if (!any("SELECT 1 FROM tag WHERE project_id=? AND name=?", p, tags[i]))
        db.update(
            "INSERT INTO tag(id,project_id,name,color,created_by_user_id,updated_by_user_id)"
                + " VALUES(?,?,?,?,?,?)",
            SnowflakeIdGenerator.nextId(),
            p,
            tags[i],
            colors[i],
            user,
            user);
  }

  public void signal(long p, String type, long id) {
    signalAs(p,type,id,uid());
  }

  void signalAs(long p, String type, long id, long actor) {
    Runnable r =
        () -> com.shimi.gogoscrum.socket.WebSocketServer.deliveryEvent(this, p, actor, type, id);
    if (org.springframework.transaction.support.TransactionSynchronizationManager
        .isSynchronizationActive())
      org.springframework.transaction.support.TransactionSynchronizationManager
          .registerSynchronization(
              new org.springframework.transaction.support.TransactionSynchronization() {
                public void afterCommit() {
                  r.run();
                }
              });
    else r.run();
  }

  public void invalidate(long id) {
    db.update(
        """
UPDATE project_release v JOIN release_issue l ON l.release_id=v.id
SET v.state='PLANNED', v.approved_by=NULL, v.revision=v.revision+1
WHERE l.issue_id=? AND v.state IN ('READY','PLANNED') AND (v.approved_by IS NOT NULL OR v.state='READY')
""",
        id);
  }

  void folders(long p, long user) {
    for (var c :
        db.queryForList("SELECT * FROM doc_category WHERE project_id=? AND folder_id IS NULL", p)) {
      var found =
          db.queryForList(
              "SELECT id FROM file WHERE project_id=? AND target_type='PROJECT_FILE' AND folder=1"
                  + " AND parent_id IS NULL AND name=? ORDER BY id LIMIT 1",
              Long.class,
              p,
              c.get("name"));
      long id = found.isEmpty() ? SnowflakeIdGenerator.nextId() : found.getFirst();
      if (found.isEmpty())
        db.update(
            "INSERT INTO"
                + " file(id,project_id,name,folder,target_type,created_by_user_id,updated_by_user_id)"
                + " VALUES(?,?,?,1,'PROJECT_FILE',?,?)",
            id,
            p,
            c.get("name"),
            user,
            user);
      db.update(
          "UPDATE doc SET folder_id=? WHERE project_id=? AND category_id=? AND folder_id IS NULL",
          id,
          p,
          c.get("id"));
      db.update("UPDATE doc_category SET folder_id=? WHERE id=?", id, c.get("id"));
    }
  }

  public void upgrade() {
    for (var row :
        db.queryForList(
            "SELECT id,created_by_user_id actor FROM project WHERE EXISTS(SELECT 1 FROM"
                + " doc_category c WHERE c.project_id=project.id AND c.folder_id IS NULL)"))
      folders(num(row.get("id")), num(row.get("actor")));

    for (var project :
        db.queryForList(
            "SELECT p.id,p.created_by_user_id actor FROM project p WHERE NOT EXISTS(SELECT 1 FROM"
                + " doc_category c WHERE c.project_id=p.id)")) {
      long p = num(project.get("id")), user = num(project.get("actor"));
      initialize(p, user);
      for (int i = 0; i < STAGES.size(); i++) {
        var stage = STAGES.get(i);
        if (!any("SELECT 1 FROM issue_group WHERE project_id=? AND stage=?", p, stage))
          db.update(
              "INSERT INTO"
                  + " issue_group(id,project_id,label,built_in,seq,status,stage,created_by_user_id,updated_by_user_id)"
                  + " VALUES(?,?,?,1,?,?,?,?,?)",
              SnowflakeIdGenerator.nextId(),
              p,
              NAMES.get(i),
              i,
              i == 0 ? "TO_DO" : stage.equals("DONE") ? "DONE" : "IN_PROGRESS",
              stage,
              user,
              user);
        db.update(
            "UPDATE issue_group SET seq=?,built_in=1,label=IF(label IN ('TO DO','IN"
                + " PROGRESS','DONE'),?,label) WHERE project_id=? AND stage=?",
            i,
            NAMES.get(i),
            p,
            stage);
      }
    }
  }
}
