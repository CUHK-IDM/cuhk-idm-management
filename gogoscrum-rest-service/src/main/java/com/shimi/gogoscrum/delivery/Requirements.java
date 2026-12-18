package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import com.shimi.gsf.util.SnowflakeIdGenerator;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
public class Requirements {
  private final Delivery d;

  public Requirements(Delivery d) {
    this.d = d;
  }

  static final String BASE =
      """
SELECT i.id,i.project_id,i.name,i.type,i.priority,i.description,i.criteria,i.source,i.acceptor_id,
i.requirement_id,i.requirement_status,i.sprint_id,i.owner_id,i.team_id,i.revision,i.completed_time,
i.severity,i.stage_since,CONCAT(p.code,'-',i.code) code,u.nickname,s.backlog,s.name sprint_name,
g.stage,g.label,
(SELECT b.reason FROM issue_blocker b WHERE b.issue_id=i.id AND b.closed_at IS NULL ORDER BY b.id DESC LIMIT 1) block_reason,
(SELECT b.helper_id FROM issue_blocker b WHERE b.issue_id=i.id AND b.closed_at IS NULL ORDER BY b.id DESC LIMIT 1) helper_id,
(SELECT b.until_at FROM issue_blocker b WHERE b.issue_id=i.id AND b.closed_at IS NULL ORDER BY b.id DESC LIMIT 1) until_at,
(SELECT IFNULL(e.code_change,1) FROM issue_delivery e WHERE e.issue_id=i.id) code_change,
(SELECT h.note FROM issue_stage_history h WHERE h.issue_id=i.id AND h.old_stage IN ('TEST','DONE') AND h.new_stage='DEV' ORDER BY h.id DESC LIMIT 1) return_note,
EXISTS(SELECT 1 FROM issue_blocker b WHERE b.issue_id=i.id AND b.closed_at IS NULL) blocked,
(SELECT GROUP_CONCAT(l.release_id) FROM release_issue l WHERE l.issue_id=i.id) versions
FROM issue i JOIN project p ON p.id=i.project_id JOIN sprint s ON s.id=i.sprint_id
JOIN issue_group g ON i.issue_group_id=g.id LEFT JOIN user u ON u.id=i.owner_id
""";

  @GetMapping("/projects/{p}/label-conflicts")
  public List<Map<String, Object>> labelConflicts(@PathVariable long p) {
    d.member(p);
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

  @GetMapping("/projects/{p}/requirements")
  public List<Map<String, Object>> list(
      @PathVariable long p,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) String source,
      @RequestParam(required = false) String priority,
      @RequestParam(required = false) Long sprintId,
      @RequestParam(required = false) String keyword) {
    d.member(p);
    return d.db.queryForList(
        """
SELECT r.*,IF(r.requirement_status='UNPLANNED' AND EXISTS(SELECT 1 FROM legacy_requirement l WHERE l.id=r.id),1,0) needs_cleanup,COALESCE(t.total,0) total,COALESCE(t.done,0) done FROM (
"""
            + BASE
            + """
WHERE i.project_id=? AND i.type='REQUIREMENT') r LEFT JOIN
(SELECT requirement_id,COUNT(*) total,SUM(completed_time IS NOT NULL) done FROM issue
WHERE project_id=? AND requirement_id IS NOT NULL GROUP BY requirement_id)t ON t.requirement_id=r.id
WHERE (? IS NULL OR r.requirement_status=?) AND (? IS NULL OR r.source=?)
AND (? IS NULL OR IF(r.priority='TRIVIAL','LOW',r.priority)=?) AND (? IS NULL OR r.sprint_id=?)
AND (? IS NULL OR LOCATE(?,CONCAT(r.code,' ',r.name))>0)
ORDER BY r.id DESC
""",
        p,
        p,
        status,
        status,
        source,
        source,
        priority,
        "TRIVIAL".equals(priority) ? "LOW" : priority,
        sprintId,
        sprintId,
        keyword,
        keyword);
  }

  @GetMapping("/projects/{p}/work-queue")
  public List<Map<String, Object>> queue(@PathVariable long p, @RequestParam String mode) {
    d.member(p);
    String cond =
        switch (mode) {
          case "mine" -> " AND i.owner_id=" + d.uid() + " AND i.completed_time IS NULL";
          case "test" -> " AND g.stage='TEST'";
          case "bugs" -> " AND i.type='BUG'";
          case "blocked" ->
              " AND EXISTS(SELECT 1 FROM issue_blocker b WHERE b.issue_id=i.id AND b.closed_at IS"
                  + " NULL)";
          case "accept" -> " AND i.acceptor_id=" + d.uid() + " AND i.requirement_status='PENDING'";
          case "all" -> "";
          default -> throw new IllegalArgumentException("未知工作列表");
        };
    if ("test".equals(mode) && !d.canWrite(p, d.uid())) return List.of();
    return d.db.queryForList(
        BASE
            + " WHERE i.project_id=? AND i.type"
            + ("accept".equals(mode) ? "=" : "<>")
            + "'REQUIREMENT'"
            + cond
            + ("test".equals(mode) ? " ORDER BY i.stage_since,i.code" : " ORDER BY i.code DESC"),
        p);
  }

  private Map<String, Object> parent(long id, Integer revision, boolean write) {
    var r =
        d.one(
            "SELECT * FROM issue WHERE id=? AND type='REQUIREMENT'" + (write ? " FOR UPDATE" : ""),
            id);
    long p = num(r.get("project_id"));
    d.member(p);
    if (write) {
      d.write(p);
      if (!Objects.equals(revision, r.get("revision"))) throw conflict();
    }
    return r;
  }

  @GetMapping("/issues/{id}/children")
  public Map<String, Object> children(@PathVariable long id) {
    var r = parent(id, null, false);
    return Map.of(
        "items",
        d.db.queryForList(
            BASE + " WHERE i.requirement_id=? AND i.project_id=? ORDER BY i.code",
            id,
            r.get("project_id")),
        "versions",
        d.db.queryForList(
            """
SELECT v.id,v.version_no,v.state FROM project_release v JOIN release_issue l ON l.release_id=v.id
WHERE l.issue_id=? AND v.project_id=? ORDER BY v.id DESC
""",
            id,
            r.get("project_id")),
        "blocking",
        d.db.queryForList(
            """
SELECT i.id,i.name FROM issue_link l JOIN issue i ON i.id=IF(l.issue_id=?,l.linked_issue_id,l.issue_id)
WHERE (l.issue_id=? OR l.linked_issue_id=?) AND i.project_id=? AND i.type='BUG' AND i.severity='BLOCKER' AND i.completed_time IS NULL
""",
            id,
            id,
            id,
            r.get("project_id")),
        "history",
        d.db.queryForList(
            "SELECT a.*,u.nickname FROM requirement_acceptance a LEFT JOIN user u ON u.id=a.actor"
                + " WHERE requirement_id=? ORDER BY a.id DESC",
            id));
  }

  public record Task(String name, Long ownerId) {}

  public record Plan(
      Integer revision, Long sprintId, Long acceptorId, String criteria, List<Task> tasks) {}

  @PostMapping("/issues/{id}/plan")
  public Map<String, Object> plan(@PathVariable long id, @RequestBody Plan a) {
    var r = parent(id, a.revision(), true);
    long p = num(r.get("project_id")), u = d.uid();
    require(a.tasks() != null && !a.tasks().isEmpty(), "请至少添加一条任务");
    require(
        a.sprintId() != null
            && d.any(
                "SELECT 1 FROM sprint WHERE id=? AND project_id=? AND backlog=0", a.sprintId(), p),
        "请选择本项目迭代");
    boolean append = !"UNPLANNED".equals(r.get("requirement_status"));
    if (!append)
      require(
          a.acceptorId() != null && d.canWrite(p, a.acceptorId()) && filled(a.criteria()),
          "请填写验收条件并指定验收人");
    long group =
        num(
            d.one(
                    "SELECT id FROM issue_group WHERE project_id=? AND stage='TODO' ORDER BY seq"
                        + " LIMIT 1",
                    p)
                .get("id"));
    long seq =
        num(
            d.one("SELECT last_issue_seq FROM project WHERE id=? FOR UPDATE", p)
                .get("last_issue_seq"));
    for (var t : a.tasks()) {
      require(t != null && filled(t.name()) && t.name().length() <= 500, "任务标题不能为空或超过 500 字");
      if (t.ownerId() != null)
        require(List.of("OWNER", "DEVELOPER").contains(d.role(p, t.ownerId())), "负责人不属于本项目可写成员");
      d.db.update(
          """
INSERT INTO issue(id,name,code,type,project_id,sprint_id,issue_group_id,owner_id,team_id,requirement_id,created_by_user_id,updated_by_user_id)
VALUES(?,?,?,'TASK',?,?,?,?,(SELECT tm.team_id FROM project_team_member tm JOIN project_team t ON t.id=tm.team_id
  WHERE tm.is_main=1 AND tm.user_id=? AND t.project_id=? LIMIT 1),?,?,?)
""",
          SnowflakeIdGenerator.nextId(),
          t.name().trim(),
          ++seq,
          p,
          a.sprintId(),
          group,
          t.ownerId(),
          t.ownerId(),
          p,
          id,
          u,
          u);
    }
    d.db.update("UPDATE project SET last_issue_seq=? WHERE id=?", seq, p);
    // A later task may belong to another sprint. Keep the product target intact.
    if (append) {
      d.db.update(
          "UPDATE issue SET"
              + " requirement_status='ACTIVE',completed_time=NULL,revision=revision+1,updated_time=NOW(),updated_by_user_id=?"
              + " WHERE id=?",
          u,
          id);
    } else
      d.db.update(
          "UPDATE issue SET"
              + " sprint_id=?,criteria=?,acceptor_id=?,requirement_status='ACTIVE',completed_time=NULL,revision=revision+1,updated_time=NOW(),updated_by_user_id=?"
              + " WHERE id=?",
          a.sprintId(),
          a.criteria(),
          a.acceptorId(),
          u,
          id);
    d.db.update(
        "UPDATE sprint SET total_issue_count=total_issue_count+? WHERE id=?",
        a.tasks().size(),
        a.sprintId());
    d.invalidate(id);
    d.log(append ? "ADD_TASKS" : "PLAN", id);
    d.signal(p, "ISSUE", id);
    return children(id);
  }

  public record Verdict(Integer revision, boolean passed, String note, List<Long> returnedIds) {}

  @PostMapping("/issues/{id}/requirement-acceptance")
  public void decide(@PathVariable long id, @RequestBody Verdict a) {
    var r = parent(id, a.revision(), true);
    long p = num(r.get("project_id"));
    require("PENDING".equals(r.get("requirement_status")) && d.ready(id), "归属任务尚未全部完成或仍有阻断缺陷");
    var ids = new LinkedHashSet<Long>();
    if (!a.passed()) {
      require(
          filled(a.note()) && a.returnedIds() != null && !a.returnedIds().isEmpty(), "选择返工任务并填写原因");
      ids.addAll(a.returnedIds());
      for (Long child : ids) {
        require(
            child != null
                && d.any(
                    "SELECT 1 FROM issue WHERE id=? AND requirement_id=? AND project_id=? AND"
                        + " completed_time IS NOT NULL",
                    child,
                    id,
                    p),
            "只能退回当前需求的已完成工作");
        d.transition(child, p, "DONE", "DEV", a.note());
      }
    }
    d.db.update(
        "INSERT INTO requirement_acceptance(requirement_id,actor,passed,note,returned_ids)"
            + " VALUES(?,?,?,?,?)",
        id,
        d.uid(),
        a.passed(),
        filled(a.note()) ? a.note() : "验收通过",
        ids.toString());
    d.db.update(
        "UPDATE issue SET"
            + " requirement_status=?,completed_time=IF(?,NOW(),NULL),revision=revision+1,updated_time=NOW(),updated_by_user_id=?"
            + " WHERE id=?",
        a.passed() ? "ACCEPTED" : "ACTIVE",
        a.passed(),
        d.uid(),
        id);
    d.invalidate(id);
    d.log("REQUIREMENT_ACCEPTANCE", id);
    d.signal(p, "ISSUE", id);
  }
}
