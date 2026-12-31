package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** Administrative removal of a task, or a requirement and exactly its current tasks. */
@RestController
@RequestMapping("/projects/{p}/removal/{kind}/{id}")
@Transactional
public class IssueRemoval {
  private final Access access;
  private final Delivery d;
  private final TaskFlow flow;

  public IssueRemoval(Access access, Delivery d, TaskFlow flow) {
    this.access = access;
    this.d = d;
    this.flow = flow;
  }

  private record Plan(boolean requirement, Long parent, List<Long> ids, String name, String version) {}

  private Plan plan(long p, String kind, long id, boolean lock) {
    allow(access.read(p).admin());
    require(Set.of("requirements","tasks").contains(kind), "无效的删除对象");
    boolean requirement = "requirements".equals(kind);
    String suffix = lock ? " FOR UPDATE" : "";
    var row = d.one("SELECT name,revision,type,requirement_id FROM issue WHERE id=? AND project_id=?" + suffix,id,p);
    require(requirement == "REQUIREMENT".equals(row.get("type")), "对象类型不匹配");
    var ids = new ArrayList<Long>();
    ids.add(id);
    StringBuilder signature = new StringBuilder().append(id).append(':').append(row.get("revision"));
    if (requirement) {
      for (var t : d.db.queryForList(
          "SELECT id,revision FROM issue WHERE project_id=? AND requirement_id=? AND type<>'REQUIREMENT' ORDER BY id" + suffix,p,id)) {
        ids.add(num(t.get("id")));
        signature.append(',').append(t.get("id")).append(':').append(t.get("revision"));
      }
    }
    return new Plan(requirement, TaskApi.num0(row.get("requirement_id")), ids, ""+row.get("name"), PersonalTokens.hash(signature.toString()));
  }

  @GetMapping
  public Map<String,Object> preview(@PathVariable long p,@PathVariable String kind,@PathVariable long id) {
    Plan x = plan(p,kind,id,false);
    return Map.of("name",x.name(),"tasks",x.ids().size() - (x.requirement()?1:0),"version",x.version());
  }

  @DeleteMapping
  public void remove(@PathVariable long p,@PathVariable String kind,@PathVariable long id,@RequestParam String version) {
    Plan x = plan(p,kind,id,true);
    if (!x.version().equals(version)) throw conflict();
    // Only server-selected numeric IDs enter this list. Keep original shared documents and repository commits.
    String ids = "(" + String.join(",",x.ids().stream().map(String::valueOf).toList()) + ")";
    var sprints = d.db.queryForList("SELECT DISTINCT sprint_id FROM issue WHERE sprint_id IS NOT NULL AND id IN "+ids, Long.class);
    d.db.update("DELETE FROM discussion_ref WHERE (kind IN ('REQ','TASK') AND target_id IN "+ids+
        ") OR (kind='NODE' AND target_id IN (SELECT id FROM issue_milestone WHERE issue_id IN "+ids+"))");
    d.db.update("DELETE FROM notification WHERE project_id=? AND target_type IN ('REQUIREMENT','ISSUE','TASK') AND target_id IN "+ids,p);
    d.db.update("UPDATE github_capture SET issue_id=NULL,output_id=NULL,state=IF(author_id IS NULL,'UNKNOWN','PENDING')," +
        "reason='原任务已删除',revision=revision+1 WHERE issue_id IN "+ids);
    d.db.update("DELETE FROM requirement_design_file WHERE design_id IN (SELECT id FROM requirement_design WHERE requirement_id IN "+ids+")");
    d.db.update("DELETE FROM issue_progress_file WHERE progress_id IN (SELECT id FROM issue_progress WHERE issue_id IN "+ids+")");
    d.db.update("DELETE FROM test_run_file WHERE test_run_id IN (SELECT id FROM test_run WHERE issue_id IN "+ids+")");
    for (String table : List.of("issue_case_result","issue_round_file","round_output"))
      d.db.update("DELETE FROM "+table+" WHERE round_id IN (SELECT id FROM issue_test_round WHERE issue_id IN "+ids+")");
    d.db.update("DELETE FROM round_output WHERE output_id IN (SELECT id FROM task_output WHERE issue_id IN "+ids+")");
    d.db.update("DELETE FROM issue_link WHERE linked_issue_id IN "+ids);
    d.db.update("UPDATE issue_suggestion SET created_issue_id=NULL WHERE created_issue_id IN "+ids);
    d.db.update("UPDATE issue SET source_issue_id=NULL WHERE project_id=? AND source_issue_id IN "+ids,p);
    for (String table : List.of("task_output","developer_attachment","developer_receipt","issue_test_round","issue_progress",
        "issue_milestone","issue_case","issue_collaborator","issue_blocker","issue_file","comment","issue_stage_history",
        "issue_change","issue_tag","issue_link","issue_suggestion","issue_test_case","issue_delay_request","issue_acceptance",
        "issue_delivery","issue_review","test_run","submission_history","release_issue"))
      d.db.update("DELETE FROM "+table+" WHERE issue_id IN "+ids);
    d.db.update("DELETE FROM requirement_design WHERE requirement_id IN "+ids);
    d.db.update("DELETE FROM requirement_acceptance WHERE requirement_id IN "+ids);
    if (d.db.update("DELETE FROM issue WHERE project_id=? AND id IN "+ids,p)!=x.ids().size()) throw conflict();
    for (Long sprint : sprints)
      d.db.update("""
          UPDATE sprint s SET total_issue_count=(SELECT COUNT(*) FROM issue i WHERE i.sprint_id=s.id AND i.type<>'REQUIREMENT'),
          done_issue_count=(SELECT COUNT(*) FROM issue i WHERE i.sprint_id=s.id AND i.type<>'REQUIREMENT' AND i.sub_status='ARCHIVED')
          WHERE s.id=? AND s.project_id=?
          """,sprint,p);
    if (!x.requirement() && x.parent()!=null && d.any("SELECT 1 FROM issue WHERE project_id=? AND id=?",p,x.parent()))
      flow.refreshRequirement(x.parent());
    d.log(x.requirement() ? "DELETE_REQUIREMENT" : "DELETE_TASK",id);
    d.signal(p, x.requirement() ? "REQUIREMENT" : "ISSUE",id);
  }
}
