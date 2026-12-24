package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import com.shimi.gsf.util.SnowflakeIdGenerator;
import java.time.LocalDate;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** 项目推进事件（会议、评审、里程碑等），显示在甘特图事件行。 */
@RestController
@RequestMapping("/projects/{p}/events")
@Transactional
public class ProjectEventApi {
  private final Delivery d;
  private final Access a;

  public ProjectEventApi(Delivery d, Access a) {
    this.d = d;
    this.a = a;
  }

  public record EventForm(String name, String eventType, LocalDate plannedDate, Long sprintId) {}

  @GetMapping
  public List<Map<String, Object>> list(
      @PathVariable long p,
      @RequestParam(required = false) String sprintId) {
    a.read(p);
    if (sprintId != null && !sprintId.isBlank()) {
      return Access.out(d.db.queryForList(
          "SELECT id,name,event_type,planned_date,done_at,sprint_id FROM project_event"
              + " WHERE project_id=? AND sprint_id=? ORDER BY planned_date,id",
          p, num(sprintId)));
    }
    return Access.out(d.db.queryForList(
        "SELECT id,name,event_type,planned_date,done_at,sprint_id FROM project_event"
            + " WHERE project_id=? ORDER BY planned_date,id",
        p));
  }

  private Access.Who canWrite(long p) {
    d.write(p);
    var w = a.read(p);
    require(w.pm() || w.product() || w.lead() || w.admin(), "无权管理项目事件");
    return w;
  }

  @PostMapping
  public Map<String, Object> create(@PathVariable long p, @RequestBody EventForm f) {
    canWrite(p);
    require(filled(f.name()) && f.name().length() <= 100, "名称长度应为 1 至 100 字");
    require(f.plannedDate() != null, "请选择日期");
    String type = f.eventType() == null ? "MEETING" : f.eventType();
    require(Set.of("MEETING","REVIEW","MILESTONE","RELEASE","OTHER").contains(type), "无效事件类型");
    long id = SnowflakeIdGenerator.nextId();
    d.db.update(
        "INSERT INTO project_event(id,project_id,sprint_id,name,event_type,planned_date,created_by)"
            + " VALUES(?,?,?,?,?,?,?)",
        id, p, f.sprintId(), f.name().trim(), type, f.plannedDate(), d.uid());
    return d.db.queryForMap(
        "SELECT id,name,event_type,planned_date,done_at,sprint_id FROM project_event WHERE id=?", id);
  }

  @PutMapping("/{id}")
  public void update(@PathVariable long p, @PathVariable long id, @RequestBody EventForm f) {
    canWrite(p);
    d.one("SELECT id FROM project_event WHERE project_id=? AND id=?", p, id);
    require(filled(f.name()) && f.name().length() <= 100, "名称长度应为 1 至 100 字");
    require(f.plannedDate() != null, "请选择日期");
    String type = f.eventType() == null ? "MEETING" : f.eventType();
    require(Set.of("MEETING","REVIEW","MILESTONE","RELEASE","OTHER").contains(type), "无效事件类型");
    d.db.update(
        "UPDATE project_event SET name=?,event_type=?,planned_date=?,sprint_id=? WHERE id=?",
        f.name().trim(), type, f.plannedDate(), f.sprintId(), id);
  }

  @PostMapping("/{id}/done")
  public void done(@PathVariable long p, @PathVariable long id) {
    canWrite(p);
    d.one("SELECT id FROM project_event WHERE project_id=? AND id=?", p, id);
    d.db.update("UPDATE project_event SET done_at=IF(done_at IS NULL,NOW(),NULL) WHERE id=?", id);
  }

  @DeleteMapping("/{id}")
  public void delete(@PathVariable long p, @PathVariable long id) {
    canWrite(p);
    d.one("SELECT id FROM project_event WHERE project_id=? AND id=?", p, id);
    d.db.update("DELETE FROM project_event WHERE id=?", id);
  }
}
