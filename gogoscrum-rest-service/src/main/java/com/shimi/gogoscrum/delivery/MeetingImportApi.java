package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;
import static com.shimi.gogoscrum.delivery.DeveloperApi.*;
import static com.shimi.gogoscrum.delivery.PersonalTokens.hash;

import java.text.Normalizer;
import java.nio.charset.StandardCharsets;
import org.springframework.web.multipart.MultipartFile;
import java.time.*;
import java.util.*;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

/** Uses the member's normal session and CSRF protection. Never accepts a personal API token. */
@RestController
@RequestMapping("/meeting-import")
@Transactional(isolation = Isolation.READ_COMMITTED)
public class MeetingImportApi {
  private final Delivery d;
  private final Access access;
  private final ProjectEventApi events;
  private final MeetingArchive archive;

  public MeetingImportApi(Delivery d, Access access, ProjectEventApi events, MeetingArchive archive) {
    this.d = d;
    this.access = access;
    this.events = events;
    this.archive = archive;
  }

  private static String normalized(String value) {
    return Normalizer.normalize(value, Normalizer.Form.NFKC)
        .toLowerCase(Locale.ROOT).replaceAll("(?U)\\s+", "");
  }

  @GetMapping("/projects")
  public Object match(@RequestParam String query) {
    String q = normalized(query);
    valid(!q.isEmpty() && query.length() <= 150, "/query", "请输入项目编号、代号或名称");
    var exact = new ArrayList<Map<String,String>>();
    var partial = new ArrayList<Map<String,String>>();
    // Membership first. Compare literal substrings, never SQL LIKE patterns from the client.
    for (var row : d.db.queryForList("""
        SELECT p.id,p.name,p.code FROM project p
        JOIN project_member m ON m.project_id=p.id
        JOIN user u ON u.id=m.user_id
        WHERE m.user_id=? AND u.enabled=1 AND m.role IN ('OWNER','MANAGER','DEVELOPER')
          AND p.deleted=0 AND p.archived=0
          AND NOT EXISTS (SELECT 1 FROM project_member_role r WHERE r.member_id=m.id AND r.role='GUEST')
        ORDER BY p.name,p.id
        """, d.uid())) {
      String id = row.get("id").toString(), code = Objects.toString(row.get("code"), "");
      String name = row.get("name").toString(), label = normalized(name);
      var item = Map.of("id", id, "code", code, "name", name);
      if (id.equals(q) || normalized(code).equals(q) || label.equals(q)) exact.add(item);
      else if (!q.matches("[0-9]+") && label.contains(q)) partial.add(item);
    }
    var results = exact.isEmpty() ? partial : exact;
    return Map.of("matches",results, "status", results.isEmpty() ? "NOT_FOUND"
        : results.size()>1 ? "AMBIGUOUS" : exact.isEmpty() ? "PARTIAL" : "EXACT");
  }

  private void member(long p, boolean lock) {
    // Serialize writes with changes to project and membership before the final deduplication.
    allow(d.any("SELECT 1 FROM project WHERE id=? AND deleted=0 AND archived=0"
        + (lock ? " FOR UPDATE" : ""),p));
    allow(d.any("SELECT 1 FROM project_member WHERE project_id=? AND user_id=?"
        + " AND role IN ('OWNER','MANAGER','DEVELOPER')" + (lock ? " FOR UPDATE" : ""),p,d.uid()));
    access.formal(p);
  }

  @PostMapping(value="/projects/{p}/events", consumes="application/json")
  public Object publish(@PathVariable long p, @RequestParam(defaultValue="true") boolean preview,
      @RequestHeader(value="Idempotency-Key", required=false) UUID key, @RequestBody byte[] body) {
    return process(p,preview,key,body,List.of());
  }

  @PostMapping(value="/projects/{p}/events", consumes="multipart/form-data", params="preview=false")
  public Object importWithFiles(@PathVariable long p, @RequestHeader("Idempotency-Key") UUID key,
      @RequestParam String event, @RequestParam("files") List<MultipartFile> files) {
    member(p,false);
    return process(p,false,key,event.getBytes(StandardCharsets.UTF_8),MeetingArchive.inspect(files));
  }

  @PostMapping(value="/projects/{p}/events/{id}/originals",consumes="multipart/form-data")
  public Object supplement(@PathVariable long p,@PathVariable long id,
      @RequestParam("files") List<MultipartFile> files) {
    member(p,true);
    return archive.save(p,id,MeetingArchive.inspect(files));
  }

  private Object process(long p,boolean preview,UUID key,byte[] body,List<MeetingArchive.Original> files) {
    member(p, !preview);
    valid(body.length <= 32768, "", "请逐场提交精炼后的纪要");
    var x = parse(body);
    fields(x, "", "date eventType name summary notes sourceKey");
    String type = text(x,"eventType",true), name = text(x,"name",true);
    String source = text(x,"sourceKey",true), summary = text(x,"summary",true);
    String notes = text(x,"notes",false), date = text(x,"date",true);
    valid(Set.of("TRAINING","MEETING","REVIEW").contains(type),"/eventType","请选择培训、会议或评审");
    valid(source.matches("[0-9a-f]{64}"),"/sourceKey","请传场次标识的 SHA-256 小写十六进制摘要");
    valid(name.length()<=100 && name.lines().count()==1,"/name","标题限一行、100 字");
    valid(summary.length()<=200 && summary.lines().count()==1,"/summary","概览限一行、200 字");
    String detail = summary + (notes==null ? "" : "\n"+notes);
    valid(detail.length()<=2000,"/notes","概览和事件说明合计不能超过 2000 字");
    LocalDate day;
    try { day=LocalDate.parse(date); }
    catch (DateTimeException ex) { throw new ApiProblem(422,"INVALID_FIELD","/date","请使用 YYYY-MM-DD"); }
    valid(day.getYear()>=1000 && day.getYear()<=9999 && d.any("SELECT 1 WHERE ? <= CURDATE()",day),
        "/date","只可登记已发生的事件");
    if (preview) {
      var sameDay = Access.out(d.db.queryForList("""
          SELECT e.id,e.name,e.event_type FROM project_event e
          WHERE e.project_id=? AND COALESCE(DATE(e.done_at),e.planned_date)=?
            AND NOT EXISTS (SELECT 1 FROM milestone_story m WHERE m.event_id=e.id AND m.hidden=1)
          ORDER BY e.id LIMIT 100
          """,p,day));
      var matches = d.db.queryForList("""
          SELECT e.id,e.name FROM project_event e WHERE e.project_id=? AND e.event_type=?
          AND COALESCE(DATE(e.done_at),e.planned_date)=?
          AND ((e.source_key IS NULL AND e.name=?) OR e.source_key=?)
          AND NOT EXISTS (SELECT 1 FROM milestone_story m WHERE m.event_id=e.id AND m.hidden=1)
          LIMIT 2
          """,p,type,day,name,source);
      return Map.of("projectId",""+p,"date",date,"name",name,"eventType",type,"summary",summary,
          "existingEventId",matches.size()==1 ? matches.getFirst().get("id").toString() : "",
          "existingName",matches.size()==1 ? matches.getFirst().get("name").toString() : "",
          "notes",Objects.toString(notes,""),"sameDay",sameDay,
          "status",existsEvent(p,source,day,name) ? "DUPLICATE" : "PREVIEW");
    }
    valid(key!=null,"Idempotency-Key","请传入本场次的 UUID");
    String digest=hash(body);
    for(var file:files) digest=hash(digest+file.digest()+file.name());
    var previous = received(p,key,digest);
    if(previous!=null) return previous;
    if (existsEvent(p,source,day,name)) throw stale("已登记同一来源或同日同名事件，请核对原节点");
    var created = events.createMeeting(p, name,type,day,detail);
    long id = num(created.get("id"));
    d.db.update("""
        UPDATE project_event SET source_key=?,import_request_id=?,import_digest=?
        WHERE project_id=? AND id=?
        """,source,key.toString(),digest,p,id);
    if(!files.isEmpty()) archive.save(p,id,files);
    return result(p,id,key,date,name);
  }

  @GetMapping("/projects/{p}/receipts/{key}")
  public Object receipt(@PathVariable long p,@PathVariable UUID key) {
    member(p,false);
    var result=received(p,key,null);
    if (result==null) throw missing();
    return result;
  }

  private Map<String,Object> received(long p,UUID key,String digest) {
    var rows=d.db.queryForList("""
        SELECT id,name,planned_date,import_digest FROM project_event
        WHERE project_id=? AND created_by=? AND import_request_id=?
        """,p,d.uid(),key.toString());
    if (rows.isEmpty()) return null;
    var row=rows.getFirst();
    if(digest!=null && !digest.equals(row.get("import_digest"))) throw stale("请求号已用于其他内容");
    return result(p,num(row.get("id")),key,row.get("planned_date").toString(),row.get("name").toString());
  }

  private Map<String,Object> result(long p,long id,UUID key,String day,String name) {
    var response=new LinkedHashMap<String,Object>(Map.of("status","EVENT_PUBLISHED","eventId",""+id,"projectId",""+p,
        "date",day,"name",name,"requestId",key.toString()));
    var folders=d.db.queryForList("""
        SELECT f.id FROM project_event e JOIN file f ON f.id=e.knowledge_folder_id AND f.project_id=e.project_id
        WHERE e.id=? AND e.project_id=? AND f.folder=1 AND f.target_type='PROJECT_FILE'
        """,Long.class,id,p);
    if(!folders.isEmpty()){
      response.put("folderId",folders.getFirst().toString());
      response.put("archived",d.count("SELECT COUNT(*) FROM file WHERE project_id=? AND parent_id=? AND target_type='PROJECT_FILE' AND folder=0",p,folders.getFirst()));
    }
    return response;
  }

  private boolean existsEvent(long p,String source,LocalDate day,String name) {
    return d.any("""
        SELECT 1 FROM project_event WHERE project_id=? AND
          (source_key=? OR (COALESCE(DATE(done_at),planned_date)=? AND name=?))
        """,p,source,day,name);
  }
}
