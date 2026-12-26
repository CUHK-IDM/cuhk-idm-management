package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import java.util.*;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** V3 迭代：结束迭代时把未归档任务移到下一迭代。 */
@RestController
@Transactional(isolation = Isolation.READ_COMMITTED)
public class SprintApi {
  final Delivery d;
  final Access a;
  final TaskFlow f;

  public SprintApi(Delivery d, Access a, TaskFlow f) {
    this.d = d;
    this.a = a;
    this.f = f;
  }

  Map<String, Object> sprint(long id) {
    return d.one("SELECT * FROM sprint WHERE id=? AND backlog=0 FOR UPDATE", id);
  }

  @GetMapping("/projects/{p}/sprints/{id}/deletion-blockers")
  public List<Map<String,Object>> deletionBlockers(@PathVariable long p, @PathVariable long id) {
    allow(a.managesSprints(a.formal(p)));
    var sprint = d.one("SELECT closed_at FROM sprint WHERE id=? AND project_id=? AND backlog=0", id,p);
    require(sprint.get("closed_at")==null,"已结束的迭代仅可补充节点展示");
    var rows = new ArrayList<>(d.deletionIssues(p,id,false));
    rows.addAll(Access.out(d.db.queryForList(
        "SELECT id,'EVENT' kind,name FROM project_event WHERE project_id=? AND sprint_id=? ORDER BY planned_date,id",p,id)));
    if (d.any("""
        SELECT 1 FROM milestone_story m WHERE project_id=? AND sprint_id=? AND
          (summary<>'' OR demo_url<>'' OR EXISTS(SELECT 1 FROM milestone_photo WHERE story_id=m.id)
           OR EXISTS(SELECT 1 FROM milestone_attachment WHERE story_id=m.id))
        """,p,id)) {
      rows.add(Map.of("kind","STORY","name","迭代节点仍有文字概览、演示地址、图片或附件"));
    }
    return rows;
  }

  /** 结束前预览：本迭代未归档、未取消的任务和需求。 */
  @GetMapping("/sprints/{id}/close-preview")
  public Map<String, Object> preview(@PathVariable long id) {
    var s = sprint(id);
    long p = num(s.get("project_id"));
    allow(a.managesSprints(a.formal(p)));
    var m = new LinkedHashMap<String, Object>();
    m.put(
        "tasks",
        Access.out(
            d.db.queryForList(
                "SELECT t.id,CONCAT(p.code,'-',t.code) code,t.name,g.stage,t.sub_status,u.nickname owner_name,r.name requirement_name"
                    + " FROM issue t JOIN issue_group g ON g.id=t.issue_group_id JOIN project p ON p.id=t.project_id"
                    + " LEFT JOIN user u ON u.id=t.owner_id LEFT JOIN issue r ON r.id=t.requirement_id"
                    + " WHERE t.sprint_id=? AND t.type<>'REQUIREMENT' AND g.stage<>'DONE' ORDER BY t.code",
                id)));
    m.put(
        "requirements",
        Access.out(
            d.db.queryForList(
                "SELECT r.id,CONCAT(p.code,'-',r.code) code,r.name,r.requirement_status status FROM issue r JOIN project p ON p.id=r.project_id"
                    + " WHERE r.sprint_id=? AND r.type='REQUIREMENT' AND r.requirement_status NOT IN ('DONE','CLOSED') ORDER BY r.code",
                id)));
    m.put(
        "targets",
        Access.out(
            d.db.queryForList(
                "SELECT id,name,start_date,end_date FROM sprint WHERE project_id=? AND backlog=0 AND id<>? AND closed_at IS NULL AND (end_date IS NULL OR end_date>=NOW())"
                    + " ORDER BY start_date IS NULL,start_date,id",
                p, id)));
    return m;
  }

  public record Close(Long targetSprintId, List<Long> taskIds, List<Long> requirementIds) {}

  @PostMapping("/sprints/{id}/close")
  public Map<String, Object> close(@PathVariable long id, @RequestBody Close in) {
    var s = sprint(id);
    long p = num(s.get("project_id"));
    allow(a.managesSprints(a.formal(p)));
    if (s.get("closed_at")!=null) throw conflict();
    require(d.any("SELECT 1 FROM sprint WHERE id=? AND (start_date IS NULL OR start_date<=NOW())",id),"尚未开始的迭代不能结束");
    boolean moving = (in.taskIds() != null && !in.taskIds().isEmpty()) || (in.requirementIds() != null && !in.requirementIds().isEmpty());
    if (moving)
      require(
          in.targetSprintId() != null && in.targetSprintId() != id
              && d.any("SELECT 1 FROM sprint WHERE id=? AND project_id=? AND backlog=0 AND closed_at IS NULL", in.targetSprintId(), p),
          "请选择要移入的迭代");
    int moved = 0;
    if (in.taskIds() != null)
      for (Long t : in.taskIds()) {
        var row = f.task(t, true);
        require(Objects.equals(num(row.get("sprint_id")), id) && !"DONE".equals(row.get("stage")), "只能移动本迭代未归档的任务");
        d.db.update("UPDATE issue SET sprint_id=?,revision=revision+1,updated_time=NOW() WHERE id=?", in.targetSprintId(), t);
        f.change(t, "sprint", s.get("name"), d.one("SELECT name FROM sprint WHERE id=?", in.targetSprintId()).get("name"), "结束迭代，移到下一迭代");
        d.db.update("UPDATE sprint SET total_issue_count=GREATEST(0,total_issue_count-1) WHERE id=?", id);
        d.db.update("UPDATE sprint SET total_issue_count=total_issue_count+1 WHERE id=?", in.targetSprintId());
        d.signal(p, "ISSUE", t);
        moved++;
      }
    if (in.requirementIds() != null)
      for (Long r : in.requirementIds()) {
        var row = f.requirement(r, true);
        require(Objects.equals(num(row.get("sprint_id")), id), "只能移动本迭代的需求");
        d.db.update("UPDATE issue SET sprint_id=?,revision=revision+1,updated_time=NOW() WHERE id=?", in.targetSprintId(), r);
        f.history(r, "" + row.get("requirement_status"), "" + row.get("requirement_status"), "结束迭代，移到下一迭代");
        d.signal(p, "REQUIREMENT", r);
      }
    d.db.update("UPDATE sprint SET planned_end_date=end_date,closed_at=NOW(),end_date=NOW(),updated_time=NOW(),updated_by_user_id=? WHERE id=?", d.uid(), id);
    d.log("closeSprint", id);
    d.signal(p,"SPRINT",id);
    return Map.of("moved", moved);
  }
}
