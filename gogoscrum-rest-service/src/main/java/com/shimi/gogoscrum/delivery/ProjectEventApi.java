package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import com.shimi.gsf.util.SnowflakeIdGenerator;
import java.time.LocalDate;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** 项目推进事件（会议、评审、里程碑等），显示在甘特图事件行。 */
@RestController
@RequestMapping("/projects/{p}/events")
@Transactional
public class ProjectEventApi {
  private final Delivery d;
  private final Access a;

  private final MeetingArchive archive;

  public ProjectEventApi(Delivery d, Access a, MeetingArchive archive) {
    this.archive = archive;
    this.d = d;
    this.a = a;
  }

  public record EventForm(String name, String eventType, LocalDate plannedDate, Long sprintId, LocalDate actualDate, boolean clearActual, String notes) {}

  private void checkDates(EventForm f) {
    require(f.notes()==null || f.notes().length()<=2000, "事件说明不能超过 2000 字");
    require(f.plannedDate() != null, "请选择日期");
    require(f.actualDate() == null || d.any("SELECT 1 WHERE ? <= CURDATE()",f.actualDate()), "实际发生日不能晚于今天");
  }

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
    require(w.curatesMilestones() || w.pm() || w.product() || w.lead() || w.admin(), "无权管理项目事件");
    return w;
  }

  @PostMapping
  public Map<String, Object> create(@PathVariable long p, @RequestBody EventForm f) {
    canWrite(p);
    if (f.sprintId()!=null) require(d.any("SELECT 1 FROM sprint WHERE id=? AND project_id=? AND backlog=0", f.sprintId(),p),"请选择本项目的迭代");
    require(filled(f.name()) && f.name().length() <= 100, "名称长度应为 1 至 100 字");
    checkDates(f);
    String type = f.eventType() == null ? "MEETING" : f.eventType();
    require(Set.of("MEETING","TRAINING","SIGNING","REVIEW","MILESTONE","RELEASE","OTHER").contains(type), "无效事件类型");
    return insert(p,f,type);
  }

  // Only the session-based importer can create a completed meeting as an ordinary member.
  Map<String, Object> createMeeting(long p, String name,String type,LocalDate day,String detail) {
    a.formal(p);
    d.write(p);
    require(Set.of("MEETING","TRAINING","REVIEW").contains(type), "无效的会议类型");
    var f=new EventForm(name,type,day,null,day,false,detail);
    checkDates(f);
    return insert(p,f,type);
  }

  private Map<String, Object> insert(long p,EventForm f,String type) {
    long id = SnowflakeIdGenerator.nextId();
    d.db.update(
        "INSERT INTO project_event(id,project_id,sprint_id,name,event_type,planned_date,created_by,done_at,notes)"
            + " VALUES(?,?,?,?,?,?,?,?,?)",
        id, p, f.sprintId(), f.name().trim(), type, f.plannedDate(), d.uid(), f.actualDate(), Objects.toString(f.notes(),"").trim());
    d.signal(p,"EVENT",id);
    return Access.out(d.db.queryForMap(
        "SELECT id,name,event_type,planned_date,done_at,sprint_id FROM project_event WHERE id=?", id));
  }

  @PostMapping(value="/{id}/with-originals", consumes="multipart/form-data")
  public Map<String, Object> saveWithOriginals(@PathVariable long p,@PathVariable long id,
      @RequestPart EventForm event,@RequestParam("originals") List<MultipartFile> files) {
    a.formal(p);
    archive.lockProject(p);
    if(id==0) id=num(create(p,event).get("id"));
    else update(p,id,event);
    archive.save(p,id,MeetingArchive.inspect(files));
    return Map.of("id",""+id);
  }

  @PutMapping("/{id}")
  public void update(@PathVariable long p, @PathVariable long id, @RequestBody EventForm f) {
    canWrite(p);
    d.one("SELECT id FROM project_event WHERE project_id=? AND id=? FOR UPDATE", p, id);
    if (f.sprintId()!=null) require(d.any("SELECT 1 FROM sprint WHERE id=? AND project_id=? AND backlog=0", f.sprintId(),p),"请选择本项目的迭代");
    require(filled(f.name()) && f.name().length() <= 100, "名称长度应为 1 至 100 字");
    checkDates(f);
    String type = f.eventType() == null ? "MEETING" : f.eventType();
    require(Set.of("MEETING","TRAINING","SIGNING","REVIEW","MILESTONE","RELEASE","OTHER").contains(type), "无效事件类型");
    d.db.update(
        "UPDATE project_event SET name=?,event_type=?,planned_date=?,sprint_id=?,done_at=IF(?,NULL,COALESCE(?,done_at)),notes=COALESCE(?,notes) WHERE id=?",
        f.name().trim(), type, f.plannedDate(), f.sprintId(), f.clearActual(), f.actualDate(), f.notes(), id);
    d.signal(p,"EVENT",id);
  }

  @PostMapping("/{id}/done")
  public void done(@PathVariable long p, @PathVariable long id) {
    canWrite(p);
    d.one("SELECT id FROM project_event WHERE project_id=? AND id=? FOR UPDATE", p, id);
    d.db.update("UPDATE project_event SET done_at=IF(done_at IS NULL,NOW(),NULL) WHERE id=?", id);
    d.signal(p,"EVENT",id);
  }

  @DeleteMapping("/{id}")
  public void delete(@PathVariable long p, @PathVariable long id) {
    canWrite(p);
    d.one("SELECT id FROM project_event WHERE project_id=? AND id=? FOR UPDATE", p, id);
    allow(!a.read(p).has("ASSISTANT"));
    require(!d.any("SELECT 1 FROM milestone_story WHERE event_id=? AND (summary<>'' OR demo_url<>'' OR EXISTS(SELECT 1 FROM milestone_photo WHERE story_id=milestone_story.id) OR EXISTS(SELECT 1 FROM milestone_attachment WHERE story_id=milestone_story.id))",id), "请先清空节点展示");
    d.db.update("DELETE FROM project_event WHERE id=? AND project_id=?", id,p);
    d.signal(p,"EVENT",id);
  }
}
