package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;
import static com.shimi.gogoscrum.delivery.GitHubClient.*;
import com.shimi.gsf.util.SnowflakeIdGenerator;
import java.util.*;
import java.util.regex.Pattern;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class GitHubIntake {
  final Delivery d;
  final Access a;
  final GitHubClient github;
  final TransactionTemplate tx;
  private final AtomicBoolean busy=new AtomicBoolean();
  private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(GitHubIntake.class);

  public GitHubIntake(Delivery d,Access a,GitHubClient github,TransactionTemplate tx) {
    this.d=d; this.a=a; this.github=github; this.tx=tx;
  }

  @Transactional
  public void identity(long p,long user,Long previous,Long next,String login,Long requestId) {
    allow(a.managesMembers(a.read(p)));
    var member=d.one("SELECT id,role FROM project_member WHERE project_id=? AND user_id=? FOR UPDATE",p,user);
    require(next==null || a.who(p,user,false).formal(),"只能绑定在职正式成员");
    var bound=d.db.queryForList("SELECT github_id FROM github_identity WHERE project_id=? AND user_id=?",Long.class,p,user);
    if(!Objects.equals(previous,bound.isEmpty()?null:bound.getFirst())) throw conflict();
    if(requestId!=null && (previous!=null || !d.any("""
        SELECT 1 FROM github_identity_request WHERE id=? AND project_id=? AND user_id=? AND github_id=? FOR UPDATE
        """,requestId,p,user,next))) throw conflict();
    d.db.update("DELETE FROM github_identity WHERE project_id=? AND user_id=?",p,user);
    if(next!=null) {
      d.db.update("DELETE FROM github_identity_request WHERE project_id=? AND (user_id=? OR github_id=?)",p,user,next);
      d.db.update("""
        INSERT INTO github_identity(project_id,member_id,user_id,github_id,login,verified_by) VALUES(?,?,?,?,?,?)
        """,p,member.get("id"),user,next,login,d.uid());
    }
    d.db.update("""
        INSERT INTO github_identity_history(project_id,user_id,old_github_id,new_github_id,actor) VALUES(?,?,?,?,?)
        """,p,user,previous,next,d.uid());
    if(!Objects.equals(previous,next)) {
      d.db.update("""
          UPDATE github_capture q JOIN github_repository_binding b ON q.binding_id=b.id
          SET q.state='UNKNOWN',q.author_id=NULL,q.revision=q.revision+1,q.reason='账号绑定已变更'
          WHERE b.project_id=? AND q.author_id=? AND q.state='PENDING'
          """,p,user);
      if(next!=null) d.db.update("""
          UPDATE github_capture q JOIN github_repository_binding b ON q.binding_id=b.id
          JOIN github_commit_cache c ON c.binding_id=q.binding_id AND c.sha=q.sha
          SET q.state='QUEUED',q.reason=NULL,q.revision=q.revision+1
          WHERE b.project_id=? AND q.state='UNKNOWN' AND c.metadata->>'$.authorId'=?
          """,p,next.toString());
    }
    d.signal(p,"GITHUB",p);
  }

  static final String FEEDS="""
      SELECT b.*,f.branch,f.head_sha,f.revision,f.secret FROM github_feed f
      JOIN github_repository_binding b ON b.id=f.binding_id
      """;

  int poll(Map<String,Object> row,boolean manual) {
    var repo=GitHubCommits.repo(row);
    long id=num(row.get("id"));
    String branch=row.get("branch").toString();
    boolean first=row.get("head_sha")==null;
    var commits=github.recent(repo,branch,manual?20:first?1:100);
    if(commits.isEmpty()) throw new Failure("MISSING",0);
    String head=commits.get(0).path("sha").asText();
    var ids=new ArrayList<String>();
    boolean reached=first;
    for(var c:commits) {
      String sha=c.path("sha").asText();
      if(!sha.matches("[a-f0-9]{40}")) throw new Failure("MISSING",0);
      if(!manual && (first||sha.equals(row.get("head_sha")))) { reached=true; break; }
      ids.add(sha);
    }
    Collections.reverse(ids);
    String gap=(!manual && !reached)?"CHECK_HISTORY":null;
    return tx.execute(status->{
      if(manual) allow(a.managesMembers(a.read(repo.project())));
      if(!d.any("SELECT 1 FROM github_feed WHERE binding_id=? AND secret=? FOR UPDATE",id,row.get("secret"))) throw conflict();
      int count=0;
      for(var sha:ids) count+=d.db.update("""
          INSERT IGNORE INTO github_capture(binding_id,sha,branch,source) VALUES(?,?,?,?)
          """,id,sha,branch,manual?"BACKFILL":"POLL");
      if(!manual) d.db.update("""
          UPDATE github_feed SET head_sha=?,last_poll=NOW(),last_error=?,next_poll=DATE_ADD(NOW(),INTERVAL 15 MINUTE)
          WHERE binding_id=?
          """,head,gap,id);
      if(count>0) d.signalAs(repo.project(),"GITHUB",repo.project(),0);
      return count;
    });
  }

  @Async("asyncExecutor")
  @Scheduled(fixedDelay=4000,initialDelay=6000)
  public void sync() {
    if (!ScheduledJobOwner.active()) return;
    if(!busy.compareAndSet(false,true)) return;
    try {
      for(var feed:d.db.queryForList(FEEDS+" WHERE f.polling=1 AND f.next_poll<=NOW() ORDER BY f.next_poll LIMIT 2")) {
        if(d.db.update("""
            UPDATE github_feed SET next_poll=DATE_ADD(NOW(),INTERVAL 2 MINUTE)
            WHERE binding_id=? AND polling=1 AND next_poll<=NOW() AND secret=?
            """,feed.get("id"),feed.get("secret"))==0) continue;
        try { poll(feed,false); }
        catch(Failure e) {
          d.db.update("UPDATE github_feed SET last_error=?,next_poll=TIMESTAMPADD(SECOND,?,NOW()) WHERE binding_id=? AND secret=?",
              e.state,Math.max(900,e.delay),feed.get("id"),feed.get("secret"));
        }
      }
      for(long id:d.db.queryForList("""
          SELECT q.id FROM github_capture q
          JOIN github_feed f ON f.binding_id=q.binding_id AND BINARY f.branch=BINARY q.branch
          JOIN github_commit_cache c ON c.binding_id=q.binding_id AND c.sha=q.sha
          WHERE q.state='QUEUED' ORDER BY q.id LIMIT 50
          """,Long.class)) {
        try { tx.executeWithoutResult(status->match(id)); }
        catch(RuntimeException ex) { LOG.warn("GitHub capture {} deferred ({})",id,ex.getClass().getSimpleName()); }
      }
    } finally { busy.set(false); }
  }

  private static final Pattern CODE=Pattern.compile("(?i)\\[([a-z0-9_-]+)-T([1-9][0-9]{0,8})\\]");
  static Integer number(String project,String message,String branch) {
    var m=CODE.matcher(message);
    if(!m.find() || !project.equalsIgnoreCase(m.group(1))) return null;
    int n=Integer.parseInt(m.group(2));
    if(m.find()) return null;
    var hint=Pattern.compile("(?i)(?:^|/)("+Pattern.quote(project)+")-T([0-9]+)(?![0-9])").matcher(branch);
    if(hint.find() && !Integer.toString(n).equals(hint.group(2))) return null;
    return n;
  }

  static final String CAPTURE="""
      SELECT q.*,b.project_id,b.repo,p.code project_code,c.metadata->>'$.authorId' github_author,
             c.metadata->>'$.message' message
      FROM github_capture q JOIN github_repository_binding b ON b.id=q.binding_id
      JOIN project p ON p.id=b.project_id AND p.deleted=0
      JOIN github_commit_cache c ON c.binding_id=q.binding_id AND c.sha=q.sha
      """;

  private Long owner(Map<String,Object> q) {
    var users=d.db.queryForList("""
        SELECT h.user_id FROM github_identity h JOIN project_member m ON m.id=h.member_id
          AND m.project_id=h.project_id AND m.user_id=h.user_id
        JOIN user u ON u.id=h.user_id AND u.enabled=1
        WHERE h.project_id=? AND h.github_id=? AND m.role<>'GUEST' FOR UPDATE
        """,Long.class,q.get("project_id"),q.get("github_author"));
    return users.isEmpty()?null:users.getFirst();
  }

  private void match(long id) {
    var rows=d.db.queryForList(CAPTURE+"""
        JOIN github_feed f ON f.binding_id=q.binding_id AND BINARY f.branch=BINARY q.branch
        WHERE q.id=? AND q.state='QUEUED' FOR UPDATE
        """,id);
    if(rows.isEmpty()) return;
    var q=rows.getFirst();
    long p=num(q.get("project_id"));
    Long user=owner(q);
    if(user==null) {
      pending(q,null,"未找到已核验的作者账号");
      return;
    }
    Integer code=number(q.get("project_code").toString(),Objects.toString(q.get("message"),""),q.get("branch").toString());
    if(code!=null) {
      var tasks=d.db.queryForList(TASK+" AND i.code=? FOR UPDATE",p,code);
      if(tasks.size()==1 && eligible(p,user,tasks.getFirst())) {
        attach(q,tasks.getFirst(),user,null,"AUTO",null);
        return;
      }
    }
    pending(q,user,code==null?"请核对提交中的任务编号":"任务不存在、不可写或无执行权限");
  }

  private void pending(Map<String,Object> q,Long user,String reason) {
    d.db.update("UPDATE github_capture SET state=?,author_id=?,reason=?,revision=revision+1 WHERE id=?",
        user==null?"UNKNOWN":"PENDING",user,reason,q.get("id"));
    long p=num(q.get("project_id"));
    d.signalAs(p,"GITHUB",p,0);
  }

  static final String TASK="""
      SELECT i.id,i.owner_id,i.team_id,g.stage FROM issue i JOIN issue_group g ON g.id=i.issue_group_id
      WHERE i.project_id=? AND i.type<>'REQUIREMENT'
      """;
  private boolean eligible(long p,long author,Map<String,Object> task) {
    var who=a.who(p,author,false);
    return who.formal() && Set.of("TODO","DEV").contains(task.get("stage")) && a.executes(who,task);
  }

  @Transactional
  public void change(long p,long id,GitHubCaptureApi.Change in) {
    var actor=a.readOutputs(p);
    var q=d.one(CAPTURE+" WHERE q.id=? AND b.project_id=? FOR UPDATE",id,p);
    if(num(q.get("revision"))!=in.revision()) throw conflict();
    Long author=owner(q);
    allow(author!=null && Access.is(q.get("author_id"),author));
    boolean mine=actor.user()==author;
    boolean moving="LINKED".equals(q.get("state"));
    require(Set.of("LINKED","PENDING","IGNORED").contains(q.get("state")),"当前提交不可修改");
    if("IGNORE".equals(in.action()) || "RESTORE".equals(in.action())) {
      allow(mine && !moving);
      d.db.update("UPDATE github_capture SET state=?,revision=revision+1 WHERE id=?",
          "IGNORE".equals(in.action())?"IGNORED":"PENDING",id);
      audit(q,null,actor.user(),in.action(),null);
      d.signal(p,"GITHUB",p);
      return;
    }
    require("LINK".equals(in.action()) && in.taskId()!=null,"请选择目标任务");
    var task=d.one(TASK+" AND i.id=? FOR UPDATE",p,in.taskId());
    allow(eligible(p,author,task));
    String reason=Objects.toString(in.reason(),"").strip();
    if(moving) {
      require(!Access.is(q.get("issue_id"),in.taskId()),"已关联此任务");
      var old=d.one(TASK+" AND i.id=? FOR UPDATE",p,q.get("issue_id"));
      allow(Set.of("TODO","DEV").contains(old.get("stage")));
      allow((mine && a.executes(actor,old)) || a.managesMembers(actor) ||
          (actor.has("LEAD") && scoped(actor,old) && scoped(actor,task)));
      require(!reason.isBlank() && reason.length()<=200,"请填写更正原因，最多 200 字");
      var output=d.one("""
          SELECT o.progress_id,x.kind FROM task_output o JOIN issue_progress x ON x.id=o.progress_id
          WHERE o.id=? AND o.issue_id=? AND o.project_id=? AND x.withdrawn_at IS NULL FOR UPDATE
          """,q.get("output_id"),old.get("id"),p);
      require("GITHUB".equals(output.get("kind")) && !d.any("SELECT 1 FROM round_output WHERE output_id=?",q.get("output_id")),
          "已有手工进展或提测快照的关联不可覆盖");
      d.db.update("UPDATE issue_progress SET withdrawn_at=NOW() WHERE id=?",output.get("progress_id"));
      bump(p,num(old.get("id")),actor.user());
    } else allow(mine && "PENDING".equals(q.get("state")));
    attach(q,task,author,actor.user(),moving?"MOVE":"CLAIM",reason);
  }

  private static boolean scoped(Access.Who actor,Map<String,Object> task) {
    return task.get("team_id")!=null && actor.leadTeams().contains(num(task.get("team_id")));
  }

  private void attach(Map<String,Object> q,Map<String,Object> task,long author,Long actor,String action,String reason) {
    long p=num(q.get("project_id")),id=num(task.get("id"));
    String sha=q.get("sha").toString(),repo=q.get("repo").toString();
    var existing=d.db.queryForList("""
        SELECT o.id,o.author_id FROM task_output o LEFT JOIN issue_progress x ON x.id=o.progress_id
        LEFT JOIN github_commit_lookup l ON l.binding_id=? AND l.ref_key=o.github_ref
        WHERE o.project_id=? AND o.issue_id=? AND o.github_repo=? AND x.withdrawn_at IS NULL
          AND (o.github_ref=? OR l.sha=? OR (l.sha IS NULL AND LEFT(?,LENGTH(o.github_ref))=o.github_ref))
        """,q.get("binding_id"),p,id,repo,sha,sha,sha);
    long output;
    String state="LINKED";
    if(!existing.isEmpty()) {
      require(!"MOVE".equals(action),"目标任务已登记此提交");
      output=num(existing.getFirst().get("id"));
      state="EXISTING";
      reason=Access.is(existing.getFirst().get("author_id"),author)?"已有手工成果，保留原记录":"已有其他成员登记，请核对归属";
    } else {
      long progress=SnowflakeIdGenerator.nextId();
      d.db.update("""
          INSERT INTO issue_progress(id,project_id,issue_id,author_id,kind,content) VALUES(?,?,?,?,'GITHUB',?)
          """,progress,p,id,author,switch(action){
            case "AUTO" -> "根据提交中的任务编号自动关联";
            case "MOVE" -> "已更正提交关联";
            default -> "成员认领后关联";
          });
      d.db.update("""
          INSERT INTO task_output(project_id,issue_id,progress_id,author_id,kind,url,github_repo,github_ref)
          VALUES(?,?,?,?,'COMMIT',?,?,?)
          """,p,id,progress,author,"https://github.com/"+repo+"/commit/"+sha,repo,sha);
      output=d.db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
      bump(p,id,actor==null?0:actor);
    }
    d.db.update("""
        UPDATE github_capture SET state=?,author_id=?,output_id=?,issue_id=?,reason=?,revision=revision+1 WHERE id=?
        """,state,author,output,id,"EXISTING".equals(state)?reason:null,q.get("id"));
    audit(q,id,actor,action,reason);
    d.signalAs(p,"GITHUB",p,actor==null?0:actor);
  }

  private void bump(long p,long id,long actor) {
    d.db.update("UPDATE issue SET revision=revision+1 WHERE id=? AND project_id=?",id,p);
    d.signalAs(p,"ISSUE",id,actor);
  }

  private void audit(Map<String,Object> q,Long target,Long actor,String action,String reason) {
    d.db.update("""
        INSERT INTO github_capture_history(project_id,capture_id,old_issue_id,new_issue_id,actor,action,reason)
        VALUES(?,?,?,?,?,?,?)
        """,q.get("project_id"),q.get("id"),q.get("issue_id"),target,actor,action,reason);
  }
}
