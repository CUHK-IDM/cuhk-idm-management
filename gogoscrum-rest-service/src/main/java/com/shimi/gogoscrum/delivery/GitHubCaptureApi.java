package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;
import static com.shimi.gogoscrum.delivery.GitHubClient.*;
import java.util.*;
import java.security.SecureRandom;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/projects/{p}/github")
public class GitHubCaptureApi {
  private final Delivery d;
  private final Access a;
  private final GitHubClient github;
  private final GitHubIntake intake;

  public GitHubCaptureApi(Delivery d,Access a,GitHubClient github,GitHubIntake intake) {
    this.d=d; this.a=a; this.github=github; this.intake=intake;
  }

  private void manager(long p) { allow(a.managesMembers(a.read(p))); }

  @GetMapping("/identities")
  public List<Map<String,Object>> identities(@PathVariable long p) {
    manager(p);
    return Access.out(d.db.queryForList("SELECT user_id,login,github_id,verified_at FROM github_identity WHERE project_id=?",p));
  }

  public record Identity(String login, Long previousId, Long requestId) {}

  static String parseLogin(String raw) {
    String input=Objects.toString(raw,"").strip();
    require(!input.isEmpty(),"请输入 GitHub 用户名或个人主页地址");
    String prefix="https://github.com/";
    boolean url=input.regionMatches(true,0,prefix,0,prefix.length());
    String login=url ? input.substring(prefix.length()).replaceFirst("/$","") : input.replaceFirst("^@","");
    require(!login.contains("/") && !login.contains(":") && !login.contains("?") && !login.contains("#"),
        "只支持个人主页 https://github.com/用户名，请勿填写仓库、提交或其他网站链接");
    require(!login.contains("@"),"请填写 GitHub 用户名，不要填写邮箱或多个账号");
    require(login.length()<=39 && login.matches("[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*"),
        "用户名须为 1 至 39 位英文字母或数字，可在中间使用单个连字符");
    return login;
  }

  @PutMapping("/identities/{user}")
  public void bind(@PathVariable long p,@PathVariable long user,@RequestBody Identity in) {
    manager(p);
    String login=parseLogin(in.login());
    try {
      var profile=github.profile(login);
      intake.identity(p,user,in.previousId(),profile.path("id").asLong(),profile.path("login").asText(),in.requestId());
    } catch(Failure e) {
      require(false,switch(e.state){
        case "LIMIT" -> "GitHub 限流，请约 "+Math.max(1,(e.delay+59)/60)+" 分钟后重试";
        case "MISSING" -> "未找到该 GitHub 账号，请核对用户名";
        case "NOT_PERSON" -> "该账号不是 GitHub 个人账号，请勿绑定组织或机器人";
        case "DENIED", "AUTH" -> "GitHub 拒绝了账号查询，请检查授权和访问限制";
        default -> "暂时无法核验 GitHub 账号，请稍后重试";
      });
    } catch(DuplicateKeyException e) {
      require(false,"该 GitHub 账号已绑定其他项目成员");
    }
  }

  @DeleteMapping("/identities/{user}")
  public void unbind(@PathVariable long p,@PathVariable long user,@RequestParam long previousId) {
    intake.identity(p,user,previousId,null,null,null);
  }

  public record Feed(String branch, boolean polling, Integer revision) {}

  @PutMapping("/repositories/{id}/feed")
  @Transactional
  public Map<String,Object> enable(@PathVariable long p,@PathVariable long id,@RequestBody Feed in) {
    manager(p);
    String branch=Objects.toString(in.branch(),"").trim();
    require(branch.matches("[a-zA-Z0-9_][a-zA-Z0-9._/-]{0,159}") && !branch.contains("..") && !branch.endsWith("/"),
        "请填写一个有效分支名称，例如 develop");
    d.one("SELECT id FROM github_repository_binding WHERE project_id=? AND id=? FOR UPDATE",p,id);
    byte[] bytes=new byte[32];
    new SecureRandom().nextBytes(bytes);
    String secret=HexFormat.of().formatHex(bytes);
    if(in.revision()==null) {
      if(d.any("SELECT 1 FROM github_feed WHERE binding_id=?",id)) throw conflict();
      d.db.update("""
          INSERT INTO github_feed(binding_id,branch,secret,polling,next_poll) VALUES(?,?,?,?,NOW())
          """,id,branch,secret,in.polling());
    } else if(d.db.update("""
        UPDATE github_feed SET branch=?,secret=?,polling=?,next_poll=NOW(),head_sha=NULL,last_error=NULL,
          last_event=NULL,last_poll=NULL,revision=revision+1 WHERE binding_id=? AND revision=?
        """,branch,secret,in.polling(),id,in.revision())!=1) throw conflict();
    d.log("GITHUB_FEED",id);
    d.signal(p,"GITHUB",p);
    return Map.of("secret",secret);
  }

  @DeleteMapping("/repositories/{id}/feed")
  @Transactional
  public void disable(@PathVariable long p,@PathVariable long id,@RequestParam int revision) {
    manager(p);
    if(d.db.update("""
        DELETE f FROM github_feed f JOIN github_repository_binding b ON b.id=f.binding_id
        WHERE f.binding_id=? AND b.project_id=? AND f.revision=?
        """,id,p,revision)!=1) throw conflict();
    d.log("GITHUB_PAUSE",id);
    d.signal(p,"GITHUB",p);
  }

  @PostMapping("/repositories/{id}/backfill")
  public Map<String,Integer> backfill(@PathVariable long p,@PathVariable long id) {
    manager(p);
    var row=d.one(GitHubIntake.FEEDS+" WHERE b.project_id=? AND b.id=?",p,id);
    try {
      return Map.of("added",intake.poll(row,true));
    } catch(Failure e) {
      require(false,"补采失败，请检查分支、GitHub 授权或限流状态");
      return Map.of();
    }
  }

  @PostMapping("/captures/{id}/claim")
  @Transactional
  public void claim(@PathVariable long p,@PathVariable long id) {
    var w=a.formal(p);
    var row=d.one("""
        SELECT b.*,c.metadata->>'$.authorId' actor,c.metadata->>'$.login' login
        FROM github_capture q JOIN github_repository_binding b ON b.id=q.binding_id
        JOIN github_commit_cache c ON c.binding_id=b.id AND c.sha=q.sha
        WHERE q.id=? AND b.project_id=? AND q.state='UNKNOWN'
        """,id,p);
    try { github.authorize(GitHubCommits.repo(row),w.user()); }
    catch(Failure ex) { allow(false); }
    String login=parseLogin(Objects.toString(row.get("login"),""));
    String actor=Objects.toString(row.get("actor"),"");
    require(actor.matches("[1-9][0-9]{0,17}"),"提交没有可核验的 GitHub 作者");
    var member=d.one("SELECT id FROM project_member WHERE project_id=? AND user_id=? FOR UPDATE",p,w.user());
    a.formal(p);
    require(!d.any("SELECT 1 FROM github_identity WHERE project_id=? AND (user_id=? OR github_id=?) FOR UPDATE",
        p,w.user(),actor),"账号已绑定，请刷新后核对");
    require(!d.any("SELECT 1 FROM github_identity_request WHERE project_id=? AND user_id=?",p,w.user()),"已有申请待核实");
    d.db.update("""
        INSERT INTO github_identity_request(project_id,member_id,user_id,github_id,login) VALUES(?,?,?,?,?)
        """,p,member.get("id"),w.user(),actor,login);
    d.signal(p,"GITHUB",p);
  }

  @DeleteMapping("/requests/{id}")
  @Transactional
  public void dismiss(@PathVariable long p,@PathVariable long id) {
    var w=a.readOutputs(p);
    if(d.db.update("DELETE FROM github_identity_request WHERE id=? AND project_id=? AND (user_id=? OR ?)",
        id,p,w.user(),a.managesMembers(w))!=1) throw conflict();
    d.signal(p,"GITHUB",p);
  }

  @GetMapping("/captures")
  public Map<String,Object> inbox(@PathVariable long p,@RequestParam(defaultValue="false") boolean manage,
      @RequestParam(defaultValue="false") boolean unbound) {
    var w=a.readOutputs(p);
    boolean manager=a.managesMembers(w);
    if(manage) allow(manager||w.has("LEAD"));
    // Include pending project rows for the manager's badge, never in another author's personal list.
    boolean projectCount=manager && (manage || unbound);
    String scope=manage ? "" : projectCount ? " AND (q.author_id=? OR q.state IN ('UNKNOWN','PENDING'))"
        : unbound ? " AND (q.author_id=? OR (q.state='UNKNOWN' AND q.author_id IS NULL))" : " AND q.author_id=?";
    var rows=d.db.queryForList("""
        SELECT q.id,q.sha,q.source,q.issue_id,q.author_id,q.state,q.reason,q.revision,q.created_at,
          q.binding_id,q.branch,b.repo,b.project_id,b.repository_id,b.installation_id,b.is_private,
          c.metadata,i.team_id,i.name task_name,CONCAT(p.code,'-',i.code) task_code,u.nickname author_name,
          l.state lookup_state
        FROM github_capture q JOIN github_repository_binding b ON b.id=q.binding_id
        JOIN project p ON p.id=b.project_id
        LEFT JOIN github_commit_cache c ON c.binding_id=q.binding_id AND c.sha=q.sha
        LEFT JOIN github_commit_lookup l ON l.binding_id=q.binding_id AND l.ref_key=q.sha
        LEFT JOIN issue i ON i.id=q.issue_id AND i.project_id=p.id
        LEFT JOIN user u ON u.id=q.author_id
        WHERE b.project_id=?
        """+scope+" ORDER BY q.id DESC",
        manage ? new Object[]{p} : new Object[]{p,w.user()});
    var permissions=new HashMap<Long,Boolean>();
    int unlinked=0;
    List<Map<String,Object>> list=new ArrayList<>();
    for(var row:rows) {
      if(manage && !a.managesMembers(w) && (row.get("team_id")==null || !w.leadTeams().contains(num(row.get("team_id"))))) continue;
      boolean readable=permissions.computeIfAbsent(num(row.get("binding_id")),key->{
        var repo=GitHubCommits.repo(row);
        try { github.authorize(repo,w.user()); return true; }
        catch(Failure e) { return false; }
      });
      if(projectCount && readable && ("UNKNOWN".equals(row.get("state")) || "PENDING".equals(row.get("state")))) unlinked++;
      if(!manage && !Access.is(row.get("author_id"),w.user())
          && !(unbound && row.get("author_id")==null && "UNKNOWN".equals(row.get("state")))) continue;
      if(!readable) {
        if(!manage && row.get("author_id")==null) continue;
        list.add(Map.of("id",row.get("id").toString(),"state","RESTRICTED","reason",
            "暂时无法核实仓库权限，已隐藏内容。系统将按计划重试。"));
        continue;
      }
      Object meta=row.remove("metadata");
      if(meta!=null) row.put("commit",TaskApi.parse(meta));
      row.keySet().removeAll(Set.of("installation_id","is_private","repository_id","project_id","team_id"));
      list.add(Access.out(row));
    }
    var current=a.readOutputs(p);
    allow(current.roles().equals(w.roles()) && current.leadTeams().equals(w.leadTeams()) && current.admin()==w.admin());
    var tasks=d.db.queryForList("""
        SELECT i.id,i.owner_id,i.team_id,CONCAT(p.code,'-',i.code) code,i.name
        FROM issue i JOIN project p ON p.id=i.project_id JOIN issue_group g ON g.id=i.issue_group_id
        WHERE i.project_id=? AND i.type<>'REQUIREMENT' AND g.stage IN ('TODO','DEV')
        ORDER BY i.id DESC
        """,p);
    tasks.removeIf(t-> manage ? !a.managesMembers(w) && !w.leadTeams().contains(num(t.get("team_id")==null?0:t.get("team_id"))) : !a.executes(w,t));
    var requests=Access.out(d.db.queryForList("""
        SELECT r.id,r.login,r.user_id,u.nickname,r.created_at FROM github_identity_request r
        JOIN user u ON u.id=r.user_id WHERE r.project_id=? AND (r.user_id=? OR ?) ORDER BY r.id DESC
        """,p,w.user(),a.managesMembers(current)));
    return Map.of("projectUnlinkedCount",unlinked,"unavailable",permissions.containsValue(false),
        "requests",requests,"items",list,"tasks",Access.out(tasks),"bound",d.any(
        "SELECT 1 FROM github_identity WHERE project_id=? AND user_id=?",p,w.user()));
  }

  public record Change(Long taskId, int revision, String action,String reason) {}

  @PostMapping("/captures/{id}")
  public void change(@PathVariable long p,@PathVariable long id,@RequestBody Change in) {
    var w=a.readOutputs(p);
    var row=d.one("SELECT b.* FROM github_repository_binding b JOIN github_capture q ON b.id=q.binding_id WHERE q.id=? AND b.project_id=?",id,p);
    try { github.authorize(GitHubCommits.repo(row),w.user()); }
    catch(Failure ex) { allow(false); }
    intake.change(p,id,in);
  }
}
