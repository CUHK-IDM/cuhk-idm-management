package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import com.shimi.gsf.util.SnowflakeIdGenerator;
import java.io.*;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/projects/{p}/milestones")
public class MilestoneApi {
  final Delivery d;
  final Access access;
  final ProjectEventApi events;

  final MeetingArchive archive;

  public MilestoneApi(Delivery d, Access access, ProjectEventApi events, MeetingArchive archive) {
    this.archive=archive;
    this.d = d;
    this.access = access;
    this.events = events;
  }

  @GetMapping
  @Transactional
  public Map<String,Object> board(@PathVariable long p) {
    boolean curator = access.readOutputs(p).curatesMilestones();
    var nodes = d.db.queryForList("""
        SELECT s.id,s.name,'SPRINT' kind,s.goal,DATE_FORMAT(s.start_date,'%Y-%m-%d') start_day,
          DATE_FORMAT(COALESCE(s.planned_end_date,s.end_date),'%Y-%m-%d') plan_day,
          DATE_FORMAT(s.closed_at,'%Y-%m-%d') actual_day,
          COUNT(i.id) total,COALESCE(SUM(i.sub_status='ARCHIVED'),0) finished
        FROM sprint s LEFT JOIN issue i ON i.sprint_id=s.id AND i.project_id=s.project_id
          AND i.type<>'REQUIREMENT' AND COALESCE(i.sub_status,'')<>'CANCELLED'
        WHERE s.project_id=? AND s.backlog=0
          AND (? OR NOT EXISTS (SELECT 1 FROM milestone_story m WHERE m.sprint_id=s.id AND m.hidden=1))
        GROUP BY s.id
        """,p,curator);
    nodes.addAll(d.db.queryForList("""
        SELECT id,name,notes,event_type kind,sprint_id,DATE_FORMAT(planned_date,'%Y-%m-%d') plan_day,
          DATE_FORMAT(done_at,'%Y-%m-%d') actual_day FROM project_event e WHERE project_id=?
          AND (? OR NOT EXISTS (SELECT 1 FROM milestone_story m WHERE m.event_id=e.id AND m.hidden=1))
        """,p,curator));
    var stories = d.db.queryForList("""
        SELECT m.sprint_id,m.event_id,m.summary,m.demo_url,m.revision,m.hidden,
          GROUP_CONCAT(f.id ORDER BY f.id) photo_ids
        FROM milestone_story m LEFT JOIN milestone_photo f ON f.story_id=m.id
        WHERE m.project_id=? AND (? OR m.hidden=0) GROUP BY m.id
        """,p,curator);
    var attachments = d.db.queryForList("""
        SELECT f.id,f.name,f.mime,m.event_id,m.sprint_id
        FROM milestone_attachment f JOIN milestone_story m ON m.id=f.story_id
        WHERE m.project_id=? AND (? OR m.hidden=0) ORDER BY f.id
        """,p,curator);
    var originals=d.db.queryForList("""
        SELECT e.id event_id,dir.id folder_id,dir.name folder_name,f.id,f.name,f.size,f.type,f.full_path,f.url_prefix
        FROM project_event e JOIN file dir ON dir.id=e.knowledge_folder_id AND dir.project_id=e.project_id
          AND dir.target_type='PROJECT_FILE' AND dir.folder=1
        LEFT JOIN file f ON f.parent_id=dir.id AND f.project_id=e.project_id AND f.folder=0
          AND f.target_type='PROJECT_FILE'
        WHERE e.project_id=? AND (? OR NOT EXISTS (SELECT 1 FROM milestone_story m WHERE m.event_id=e.id AND m.hidden=1))
        ORDER BY e.id,f.id
        """,p,curator);
    return Map.of("nodes",Access.out(nodes),"stories",Access.out(stories),"attachments",Access.out(attachments),"originals",Access.out(originals),
        "today",d.one("SELECT DATE_FORMAT(CURDATE(),'%Y-%m-%d') day_key").get("day_key"));
  }

  @GetMapping("/photos/{photo}")
  public ResponseEntity<byte[]> photo(@PathVariable long p,@PathVariable long photo) {
    boolean curator = access.readOutputs(p).curatesMilestones();
    var row=d.one("""
        SELECT f.mime,f.content FROM milestone_photo f JOIN milestone_story m ON m.id=f.story_id
        WHERE f.id=? AND m.project_id=? AND (? OR m.hidden=0)
        """,photo,p,curator);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .header("X-Content-Type-Options","nosniff")
        .contentType(MediaType.parseMediaType((String)row.get("mime"))).body((byte[])row.get("content"));
  }

  @GetMapping("/attachments/{file}")
  public ResponseEntity<byte[]> attachment(@PathVariable long p, @PathVariable long file) {
    boolean curator = access.readOutputs(p).curatesMilestones();
    var row = d.one("""
        SELECT f.mime,f.name,f.content FROM milestone_attachment f JOIN milestone_story m ON m.id=f.story_id
        WHERE f.id=? AND m.project_id=? AND (? OR m.hidden=0)
        """, file,p,curator);
    var disposition = ContentDisposition.attachment()
        .filename((String)row.get("name"), StandardCharsets.UTF_8).build();
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .header("X-Content-Type-Options","nosniff")
        .header(HttpHeaders.CONTENT_DISPOSITION,disposition.toString())
        .contentType(MediaType.parseMediaType((String)row.get("mime"))).body((byte[])row.get("content"));
  }

  private static String attachmentType(String name, byte[] bytes) {
    String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
    if ("pdf".equals(ext)) {
      int len=Math.min(bytes.length,1024);
      require(bytes.length>10 && new String(bytes,0,5,StandardCharsets.US_ASCII).equals("%PDF-")
          && new String(bytes,bytes.length-len,len,StandardCharsets.US_ASCII).contains("%%EOF"),
          "PDF 文件无法识别，请核对文件内容");
      return "application/pdf";
    }
    if (Set.of("txt","md").contains(ext)) {
      try {
        var text=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes));
        require(text.chars().noneMatch(c->c==0),"文本附件不能包含二进制内容");
      } catch (java.nio.charset.CharacterCodingException ex) {
        require(false,"请使用 UTF-8 编码的文本附件");
      }
      return "text/plain";
    }
    require(Set.of("jpg","jpeg","png").contains(ext),"附件只支持 PDF、TXT、MD、JPG 和 PNG");
    var mime=imageType(bytes);
    require(mime.equals("png".equals(ext)?"image/png":"image/jpeg"),"图片内容与扩展名不符");
    return mime;
  }

  private void updateFiles(long story,List<Long> keepFiles,List<MultipartFile> files) throws IOException {
    var prior=d.db.queryForList("SELECT id FROM milestone_attachment WHERE story_id=?",Long.class,story);
    // Older clients omit the entire attachment section. Preserve their existing files.
    var keep=keepFiles==null ? prior : keepFiles;
    var added=files==null ? List.<MultipartFile>of() : files;
    require(keep.size()+added.size()<=3,"每个节点最多 3 个附件");
    require(prior.containsAll(keep),"附件不属于当前节点");
    for(long id:prior) if(!keep.contains(id))
      d.db.update("DELETE FROM milestone_attachment WHERE story_id=? AND id=?",story,id);
    for(var file:added) {
      String name=Objects.toString(file.getOriginalFilename(),"").trim();
      require(name.length()<=180 && name.lastIndexOf('.')>0 && !name.contains("/") && !name.contains("\\")
          && name.chars().noneMatch(Character::isISOControl),"附件文件名无效");
      require(file.getSize()>0 && file.getSize()<=5242880,"附件不能为空且不能超过 5 MB");
      var bytes=file.getBytes();
      d.db.update("INSERT INTO milestone_attachment(id,story_id,name,mime,content,uploaded_by) VALUES(?,?,?,?,?,?)",
          SnowflakeIdGenerator.nextId(),story,name,attachmentType(name,bytes),bytes,d.uid());
    }
  }

  static String imageType(byte[] bytes) {
    try(var input=new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
      var readers=ImageIO.getImageReaders(input);
      require(readers.hasNext(),"请选择有效的 JPG 或 PNG 图片");
      var reader=readers.next();
      try {
        String format=reader.getFormatName().toLowerCase(Locale.ROOT);
        require(Set.of("png","jpeg").contains(format),"只支持 JPG 和 PNG");
        reader.setInput(input,true,true);
        require((long)reader.getWidth(0)*reader.getHeight(0)<=24000000,"图片分辨率超过 2400 万像素");
        // Decode a small preview to reject truncated or malformed image data.
        var param=reader.getDefaultReadParam();
        param.setSourceSubsampling(8,8,0,0);
        reader.read(0,param).flush();
        return "image/"+format;
      } finally { reader.dispose(); }
    } catch(IOException | IllegalArgumentException ex) {
      require(false,"图片无法读取，请重新选择"); return null;
    }
  }

  public record Plan(java.time.LocalDate start, java.time.LocalDate end) {}

  @PostMapping("/{kind}/{id}")
  @Transactional(rollbackFor=Exception.class)
  public Map<String,String> save(@PathVariable long p,@PathVariable String kind,@PathVariable long id,
      @RequestParam int revision,@RequestParam(defaultValue="") String summary,
      @RequestParam(defaultValue="") String demoUrl,
      @RequestParam(required=false) Boolean hidden,
      @RequestPart(required=false) ProjectEventApi.EventForm event,
      @RequestPart(required=false) Plan plan,
      @RequestParam(required=false) List<Long> keepFiles,
      @RequestParam(required=false) List<MultipartFile> files,
      @RequestParam(required=false) List<MultipartFile> originals,
      @RequestParam(required=false) List<Long> keep,
      @RequestParam(required=false) List<MultipartFile> images) throws IOException {
    var who = access.formal(p);
    allow(who.curatesMilestones());
    require(Set.of("sprint","event").contains(kind),"节点类型无效");
    boolean sprint=kind.equals("sprint");
    require(event == null || !sprint, "只能在事件中填写事件资料");
    require(plan == null || sprint, "只能在迭代中修改计划");
    if(originals!=null) {
      require(!sprint && !Boolean.TRUE.equals(hidden),"请先核对事件类型和展示状态");
      archive.lockProject(p);
    }
    if (id == 0 && event != null) {
      id = num(events.create(p,event).get("id"));
    } else if (event != null) {
      events.update(p,id,event);
    }
    d.one(sprint?"SELECT id FROM sprint WHERE project_id=? AND id=? AND backlog=0 FOR UPDATE":
        "SELECT id FROM project_event WHERE project_id=? AND id=? FOR UPDATE",p,id);
    if (plan != null) {
      allow(access.managesSprints(who));
      require(plan.start()!=null && plan.end()!=null && !plan.end().isBefore(plan.start()),"请核对迭代的起止日期");
      require(d.db.update("""
          UPDATE sprint SET start_date=?, end_date=?, updated_time=NOW(), updated_by_user_id=?
          WHERE id=? AND project_id=? AND closed_at IS NULL
          """,plan.start().atStartOfDay(),plan.end().atTime(23,59,59),who.user(),id,p)==1,"已结束的迭代不能调整计划");
      d.signal(p,"SPRINT",id);
    }
    summary=summary.trim();
    demoUrl=demoUrl.trim();
    require(summary.length()<=800 && demoUrl.length()<=1024,"概览或链接过长");
    if(!demoUrl.isEmpty()) {
      URI link;
      try { link=URI.create(demoUrl); }
      catch(IllegalArgumentException ex) { link=null; }
      require(link!=null && link.getHost()!=null && link.getUserInfo()==null
          && ("https".equalsIgnoreCase(link.getScheme()) || "http".equalsIgnoreCase(link.getScheme())),
          "请输入完整的 HTTP 或 HTTPS 演示地址");
    }
    if(images==null) images=List.of();
    if(keep==null) keep=List.of();
    require(keep.size()+images.size()<=6,"每个节点最多保留 6 张图片");
    String column=sprint?"sprint_id":"event_id";
    var ids=d.db.queryForList("SELECT id FROM milestone_story WHERE project_id=? AND "+column+"=? FOR UPDATE",Long.class,p,id);
    long story=ids.isEmpty()?SnowflakeIdGenerator.nextId():ids.getFirst();
    if(ids.isEmpty()) d.db.update("INSERT INTO milestone_story(id,project_id,"+column+",updated_by) VALUES(?,?,?,?)",story,p,id,d.uid());
    if(d.db.update("UPDATE milestone_story SET summary=?,demo_url=?,hidden=COALESCE(?,hidden),updated_by=?,revision=revision+1 WHERE id=? AND revision=?",
        summary,demoUrl,hidden,d.uid(),story,revision)!=1) throw conflict();
    var prior=d.db.queryForList("SELECT id FROM milestone_photo WHERE story_id=?",Long.class,story);
    require(prior.containsAll(keep),"照片不属于当前节点");
    for(long photo:prior) if(!keep.contains(photo)) d.db.update("DELETE FROM milestone_photo WHERE story_id=? AND id=?",story,photo);
    for(var file:images) {
      require(file.getSize()>0 && file.getSize()<=5242880,"单张图片不能超过 5 MB");
      byte[] content=file.getBytes();
      d.db.update("INSERT INTO milestone_photo(id,story_id,mime,content,uploaded_by) VALUES(?,?,?,?,?)",
          SnowflakeIdGenerator.nextId(),story,imageType(content),content,d.uid());
    }
    updateFiles(story,keepFiles,files);
    if(originals!=null) archive.save(p,id,MeetingArchive.inspect(originals));
    d.log("MILESTONE_EDIT",story);
    d.signal(p,"MILESTONE",id);
    return Map.of("id",Long.toString(id));
  }
}
