package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;
import static com.shimi.gogoscrum.delivery.TaskFlow.text;

import com.shimi.gsf.util.SnowflakeIdGenerator;
import java.util.*;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/projects/{p}/discussions")
@Transactional(isolation = Isolation.READ_COMMITTED)
public class DiscussionApi {
  final Delivery d;
  final Access a;
  final TaskFlow f;
  final Notifier n;

  public DiscussionApi(Delivery d, Access a, TaskFlow f, Notifier n) {
    this.d = d;
    this.a = a;
    this.f = f;
    this.n = n;
  }

  public record Reference(String kind, Long id) {}
  public record Post(String title, String category, String body, Long parentId,
      List<Reference> refs, List<Long> mentions, List<Long> fileIds) {}
  public record Change(Integer revision, String action, Long postId, String reason) {}

  static boolean moderator(Access.Who w) {
    return w.realPm() || w.admin();
  }

  // 选择、写入、展示和反向查询均按当前权限解析，不把需求标题复制到讨论或通知。
  @GetMapping("/references")
  public List<Map<String,Object>> references(@PathVariable long p) {
    var w = a.read(p);
    var rows = d.db.queryForList("""
        SELECT IF(i.type='REQUIREMENT','REQ','TASK') kind,i.id,i.id issue_id,
          CONCAT(pr.code,'-',i.code,' · ',i.name) label,i.design_version
        FROM issue i JOIN project pr ON pr.id=i.project_id WHERE i.project_id=?
        UNION ALL
        SELECT 'NODE',m.id,i.id,CONCAT(i.name,' · ',m.name),0 FROM issue_milestone m
          JOIN issue i ON i.id=m.issue_id WHERE i.project_id=? AND i.type<>'REQUIREMENT'
        UNION ALL
        SELECT 'EVENT',id,NULL,CONCAT(planned_date,' · ',name),0 FROM project_event WHERE project_id=?
        """,p,p,p);
    rows.removeIf(row -> "REQ".equals(row.get("kind")) && !a.seesRequirement(w,row));
    rows.forEach(row -> row.remove("design_version"));
    return Access.out(rows);
  }

  Map<Reference,Map<String,Object>> visible(long p) {
    var result = new HashMap<Reference,Map<String,Object>>();
    for (var r : references(p)) result.put(new Reference((String)r.get("kind"),num(r.get("id"))),r);
    return result;
  }

  @GetMapping
  public List<Map<String,Object>> list(@PathVariable long p,
      @RequestParam(required=false) String kind, @RequestParam(required=false) Long target,
      @RequestParam(defaultValue="") String keyword) {
    a.read(p);
    String sql = """
        SELECT t.*,u.nickname author_name,
          (SELECT COUNT(*) FROM discussion_post x WHERE x.topic_id=t.id AND x.id<>t.id AND x.deleted_at IS NULL) replies
        FROM discussion_topic t JOIN user u ON u.id=t.author_id WHERE t.project_id=?
        """;
    var args = new ArrayList<Object>();
    args.add(p);
    if (kind != null || target != null) {
      allow(visible(p).containsKey(new Reference(kind,target)));
      sql += " AND EXISTS(SELECT 1 FROM discussion_post x JOIN discussion_ref r ON r.post_id=x.id"
          + " WHERE x.topic_id=t.id AND x.deleted_at IS NULL AND r.kind=? AND r.target_id=?)";
      args.add(kind);
      args.add(target);
    }
    if (!keyword.isBlank()) {
      String term = text(keyword,120,"搜索词",true);
      sql += " AND (LOCATE(?,t.title)>0 OR EXISTS(SELECT 1 FROM discussion_post x"
          + " WHERE x.topic_id=t.id AND x.deleted_at IS NULL AND LOCATE(?,x.body)>0))";
      args.add(term);
      args.add(term);
    }
    return Access.out(d.db.queryForList(sql+" ORDER BY t.pinned DESC,t.updated_at DESC,t.id DESC", args.toArray()));
  }

  private Map<String,Object> topic(long p, long id, boolean lock) {
    return d.one("SELECT * FROM discussion_topic WHERE project_id=? AND id=?"+(lock ? " FOR UPDATE":""),p,id);
  }

  @GetMapping("/{id}")
  public Map<String,Object> detail(@PathVariable long p,@PathVariable long id) {
    a.read(p);
    var result = Access.out(topic(p,id,false));
    var posts = Access.out(d.db.queryForList("""
        SELECT x.id,x.author_id,u.nickname author_name,x.created_at,x.parent_id,
          IF(x.deleted_at IS NULL,x.body,NULL) body,x.deleted_at
        FROM discussion_post x JOIN user u ON u.id=x.author_id
        WHERE x.topic_id=? ORDER BY x.id<>x.topic_id,x.created_at,x.id
        """,id));
    var visible = visible(p);
    var byPost = new HashMap<Long,Map<String,Object>>();
    for (var x : posts) if (x.get("deleted_at")==null) byPost.put(num(x.get("id")),x);
    var refs = new HashMap<Long,List<Map<String,Object>>>();
    for (var r : d.db.queryForList("SELECT r.* FROM discussion_ref r JOIN discussion_post x ON x.id=r.post_id WHERE x.topic_id=?",id)) {
      var ref = new Reference((String)r.get("kind"),num(r.get("target_id")));
      refs.computeIfAbsent(num(r.get("post_id")),k->new ArrayList<>())
          .add(visible.getOrDefault(ref,Map.of("restricted",true)));
    }
    var mentions = new HashMap<Long,List<String>>();
    for (var m : d.db.queryForList("SELECT m.post_id,u.nickname FROM discussion_mention m JOIN user u ON u.id=m.user_id"
        + " JOIN discussion_post x ON x.id=m.post_id WHERE x.topic_id=?",id))
      mentions.computeIfAbsent(num(m.get("post_id")),k->new ArrayList<>()).add((String)m.get("nickname"));
    var files = new HashMap<Long,List<Map<String,Object>>>();
    for (var file : d.db.queryForList("SELECT df.post_id,f.id,f.name,f.size,f.type,CONCAT(COALESCE(f.url_prefix,''),f.full_path) url"
        + " FROM discussion_file df JOIN file f ON f.id=df.file_id JOIN discussion_post x ON x.id=df.post_id"
        + " WHERE x.topic_id=? AND f.project_id=?",id,p))
      files.computeIfAbsent(num(file.get("post_id")),k->new ArrayList<>()).add(Access.out(file));
    byPost.forEach((pid,x)-> {
      x.put("refs",refs.getOrDefault(pid,List.of()));
      x.put("mentions",mentions.getOrDefault(pid,List.of()));
      x.put("files",files.getOrDefault(pid,List.of()));
    });
    result.put("posts",posts);
    return result;
  }

  @PostMapping
  public Map<String,String> create(@PathVariable long p,@RequestBody Post in) {
    var w = a.read(p);
    allow(w.formal() || w.admin());
    require(in.parentId()==null,"新话题不能指定回复对象");
    String title = text(in.title(),120,"标题",true);
    String category = text(in.category(),20,"分类",true);
    require(Set.of("需求讨论","技术方案","项目协调","意见建议","问答").contains(category),"分类不存在");
    long id = SnowflakeIdGenerator.nextId();
    d.db.update("INSERT INTO discussion_topic(id,project_id,author_id,category,title) VALUES(?,?,?,?,?)",id,p,w.user(),category,title);
    insert(p,id,id,in,new HashSet<>());
    return Map.of("id",String.valueOf(id));
  }

  @PostMapping("/{id}/posts")
  public void reply(@PathVariable long p,@PathVariable long id,@RequestBody Post in) {
    var w = a.read(p);
    allow(w.formal() || w.admin());
    var t = topic(p,id,true);
    require(!Boolean.TRUE.equals(t.get("closed")), "讨论已关闭");
    var recipients = new HashSet<Long>();
    recipients.add(num(t.get("author_id")));
    if (in.parentId()!=null) {
      var parent = d.one("SELECT author_id FROM discussion_post WHERE topic_id=? AND id=? AND deleted_at IS NULL",id,in.parentId());
      recipients.add(num(parent.get("author_id")));
    }
    recipients.removeIf(u -> d.role(p,u).isBlank());
    insert(p,id,SnowflakeIdGenerator.nextId(),in,recipients);
    bump(id);
  }

  private void insert(long p,long id,long post,Post in,Set<Long> recipients) {
    d.db.update("INSERT INTO discussion_post(id,topic_id,author_id,parent_id,body) VALUES(?,?,?,?,?)",
        post,id,d.uid(),in.parentId(),text(in.body(),5000,"内容",true));
    if (in.refs()!=null && !in.refs().isEmpty()) {
      require(in.refs().size()<=10,"最多引用 10 项");
      var allowed = visible(p);
      for (var r : new LinkedHashSet<>(in.refs())) {
        require(allowed.containsKey(r),"引用不可用或无权访问");
        d.db.update("INSERT INTO discussion_ref(post_id,kind,target_id) VALUES(?,?,?)",post,r.kind(),r.id());
      }
    }
    for (long file : f.files(p,in.fileIds()))
      d.db.update("INSERT INTO discussion_file(post_id,file_id) VALUES(?,?)",post,file);
    var mentioned = in.mentions()==null ? Set.<Long>of() : new LinkedHashSet<>(in.mentions());
    require(mentioned.size()<=20,"一次最多提醒 20 人");
    for (Long u : mentioned) {
      require(u!=null && !d.role(p,u).isBlank(),"只能提醒本项目成员");
      d.db.update("INSERT INTO discussion_mention(post_id,user_id) VALUES(?,?)",post,u);
    }
    recipients.removeAll(mentioned);
    n.emit("N17",p,"DISCUSSION",id,"有人在项目讨论中提到了你",null,mentioned);
    n.emit("N18",p,"DISCUSSION",id,"你的讨论有新回复",null,recipients);
    d.signal(p,"DISCUSSION",id);
  }

  void bump(long id) {
    d.db.update("UPDATE discussion_topic SET revision=revision+1,updated_at=NOW() WHERE id=?",id);
  }

  @PostMapping("/{id}/manage")
  public void manage(@PathVariable long p,@PathVariable long id,@RequestBody Change in) {
    var w = a.read(p);
    var t = topic(p,id,true);
    String action = text(in.action(),16,"操作",true);
    boolean resolve = Set.of("accept","unaccept").contains(action);
    allow(moderator(w) || (resolve && w.formal() && Access.is(t.get("author_id"),w.user())));
    TaskFlow.revision(t,in.revision());
    switch (action) {
      case "pin","unpin" -> d.db.update("UPDATE discussion_topic SET pinned=? WHERE id=?",action.equals("pin"),id);
      case "close","reopen" -> d.db.update("UPDATE discussion_topic SET closed=? WHERE id=?",action.equals("close"),id);
      case "unaccept" -> d.db.update("UPDATE discussion_topic SET accepted_id=NULL WHERE id=?",id);
      case "accept","delete" -> {
        var x = d.one("SELECT author_id FROM discussion_post WHERE topic_id=? AND id=? AND id<>topic_id AND deleted_at IS NULL",id,in.postId());
        if ("accept".equals(action)) {
          d.db.update("UPDATE discussion_topic SET accepted_id=? WHERE id=?",in.postId(),id);
          n.emit("N19",p,"DISCUSSION",id,"你的回复被采纳",null,List.of(x.get("author_id")));
        } else {
          d.db.update("UPDATE discussion_post SET deleted_at=NOW(),deleted_by=?,delete_reason=? WHERE id=?",
              w.user(),text(in.reason(),300,"删除原因",true),in.postId());
          d.db.update("UPDATE discussion_topic SET accepted_id=NULL WHERE id=? AND accepted_id=?",id,in.postId());
          d.log("DISCUSSION_DELETE",in.postId());
        }
      }
      default -> require(false,"未知操作");
    }
    bump(id);
    d.signal(p,"DISCUSSION",id);
  }
}
