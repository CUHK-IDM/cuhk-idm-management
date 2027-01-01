package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;
import static com.shimi.gogoscrum.delivery.DeveloperApi.*;

import com.shimi.gogoscrum.file.service.FileStorage;
import com.shimi.gsf.util.SnowflakeIdGenerator;
import java.io.*;
import java.security.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.*;
import org.springframework.web.multipart.MultipartFile;

@Service
class MeetingArchive {
  private static final String ROOT = "会议交流";
  private final Delivery d;
  private final FileStorage storage;

  MeetingArchive(Delivery d, FileStorage storage) {
    this.d = d;
    this.storage = storage;
  }

  record Original(MultipartFile file, String name, String ext, String type, String digest) {}

  static List<Original> inspect(List<MultipartFile> files) {
    valid(files != null && !files.isEmpty() && files.size() <= 20 &&
        files.stream().mapToLong(MultipartFile::getSize).sum() <= 45L * 1024 * 1024,
        "/files","每场请选择 1 至 20 个文件，总计不超过 45 MB");
    var result = new ArrayList<Original>();
    for (var file : files) {
      String name = Objects.toString(file.getOriginalFilename(),"").strip();
      valid(!file.isEmpty() && name.length()<=128 && name.matches("[^/\\\\\\p{Cntrl}]+\\.[a-zA-Z0-9]+"),
          "/files","文件不能为空，文件名最长 128 字且不能包含路径");
      String ext = name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
      try (InputStream input = file.getInputStream()) {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        byte[] header = input.readNBytes(8);
        String magic = HexFormat.of().formatHex(header);
        String type = switch (ext) {
          case "pdf" -> magic.startsWith("255044462d") ? "PDF" : null;
          case "doc" -> magic.equals("d0cf11e0a1b11ae1") ? "WORD" : null;
          case "docx" -> magic.startsWith("504b0304") ? "WORD" : null;
          case "xlsx" -> magic.startsWith("504b0304") ? "EXCEL" : null;
          case "pptx" -> magic.startsWith("504b0304") ? "PPT" : null;
          case "png" -> magic.equals("89504e470d0a1a0a") ? "IMAGE" : null;
          case "jpg", "jpeg" -> magic.startsWith("ffd8ff") ? "IMAGE" : null;
          case "txt", "md" -> "OTHER";
          default -> null;
        };
        valid(type!=null,"/files","文件格式不支持或内容与扩展名不符，请核对 "+name);
        sha.update(header);
        new DigestInputStream(input,sha).transferTo(OutputStream.nullOutputStream());
        result.add(new Original(file,name,ext,type,HexFormat.of().formatHex(sha.digest())));
      } catch(IOException | NoSuchAlgorithmException ex) {
        throw new IllegalStateException("无法读取会议附件",ex);
      }
    }
    return result;
  }

  void lockProject(long project) {
    allow(d.any("SELECT 1 FROM project WHERE id=? AND deleted=0 AND archived=0 FOR UPDATE",project));
  }

  private long folder(long p,Long parent,String name) {
    var ids = d.db.queryForList("""
        SELECT id FROM file WHERE project_id=? AND parent_id <=> ? AND folder=1
        AND target_type='PROJECT_FILE' AND name=? FOR UPDATE
        """, Long.class, p,parent,name);
    if (ids.size()>1) throw stale("知识库存在重名目录，请先核对「"+name+"」");
    if (!ids.isEmpty()) return ids.getFirst();
    long id = SnowflakeIdGenerator.nextId();
    d.db.update("""
        INSERT INTO file(id,project_id,name,folder,parent_id,target_type,created_by_user_id,updated_by_user_id)
        VALUES(?,?,?,1,?,'PROJECT_FILE',?,?)
        """,id,p,name,parent,d.uid(),d.uid());
    return id;
  }

  private long directory(long p,long event) {
    var row = d.one("""
        SELECT e.knowledge_folder_id,e.name,DATE_FORMAT(COALESCE(e.done_at,e.planned_date),'%Y-%m-%d') day
        FROM project_event e WHERE e.project_id=? AND e.id=? AND e.event_type IN ('MEETING','REVIEW','TRAINING')
        AND NOT EXISTS (SELECT 1 FROM milestone_story m WHERE m.project_id=e.project_id AND m.event_id=e.id AND m.hidden=1)
        FOR UPDATE
        """,p,event);
    long root=folder(p,null,ROOT);
    if (row.get("knowledge_folder_id")!=null) {
      long id=num(row.get("knowledge_folder_id"));
      if (d.any("SELECT 1 FROM file WHERE id=?",id)) {
        if (!d.any("SELECT 1 FROM file WHERE id=? AND project_id=? AND parent_id=? AND folder=1 AND target_type='PROJECT_FILE' FOR UPDATE",id,p,root))
          throw stale("归档目录已移动，请先移回会议交流目录");
        return id;
      }
    }
    String name = row.get("day")+" "+row.get("name").toString().replaceAll("[/\\\\\\p{Cntrl}]","、");
    long id=folder(p,root,name);
    if (d.any("SELECT 1 FROM project_event WHERE knowledge_folder_id=? AND id<>?",id,event))
      id=folder(p,root,name.substring(0,Math.min(name.length(),107))+"-"+event);
    d.db.update("UPDATE project_event SET knowledge_folder_id=? WHERE project_id=? AND id=?",id,p,event);
    return id;
  }

  // Called while holding the project lock. Save bytes and register them in the normal knowledge tree.
  Map<String,Object> save(long p,long event,List<Original> files) {
    long parent = directory(p,event);
    int added=0;
    for (var item:files) {
      if (d.any("""
          SELECT 1 FROM file WHERE parent_id=? AND project_id=? AND target_type='PROJECT_FILE'
          AND folder=0 AND meeting_digest=?
          """,parent,p,item.digest())) continue;
      String name = item.name();
      String stem = name.substring(0,name.lastIndexOf('.'));
      for(int suffix=2; d.any("SELECT 1 FROM file WHERE project_id=? AND parent_id=? AND name=?",p,parent,name); suffix++){
        String tail = " ("+suffix+")."+item.ext();
        name=stem.substring(0,Math.min(stem.length(),128-tail.length()))+tail;
      }
      String path="/projects/"+p+"/project_file";
      String filename=UUID.randomUUID()+"."+item.ext();
      String prefix=storage.generateUploadToken(name,path,filename).getUrlPrefix();
      try(InputStream in=item.file().getInputStream()){
        String stored=storage.upload(in,path,filename);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
          public void afterCompletion(int status){
            if(status==STATUS_ROLLED_BACK) storage.delete(stored);
          }
        });
        long id=SnowflakeIdGenerator.nextId();
        d.db.update("""
            INSERT INTO file(id,project_id,parent_id,name,folder,full_path,url_prefix,type,target_type,
              size,storage_provider,created_by_user_id,updated_by_user_id,meeting_digest)
            VALUES(?,?,?,?,0,?,?,?,'PROJECT_FILE',?,?,?,?,?)
            """,id,p,parent,name,stored,prefix,item.type(),item.file().getSize(),storage.getProvider(),
            d.uid(),d.uid(),item.digest());
        d.log("MEETING_ORIGINAL",id);
        added++;
      } catch(IOException ex) {
        throw new UncheckedIOException(ex);
      }
    }
    if(added>0) d.signal(p,"KNOWLEDGE",parent);
    return Map.of("eventId",""+event,"projectId",""+p,"folderId",""+parent,
        "added",added,"skipped",files.size()-added);
  }
}
