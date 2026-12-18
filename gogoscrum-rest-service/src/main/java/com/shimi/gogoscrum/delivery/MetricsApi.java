package com.shimi.gogoscrum.delivery;

import java.time.LocalDate;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class MetricsApi {
  private final Delivery d;

  public MetricsApi(Delivery d) {
    this.d = d;
  }

  @GetMapping("/projects/{p}/metrics")
  public Map<String, Object> overview(
      @PathVariable long p,
      @RequestParam(required = false) Long sprintId,
      @RequestParam(required = false) Long teamId,
      @RequestParam(required = false) Long releaseId,
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to) {
    d.member(p);
    var params = new ArrayList<Object>();
    params.add(p);
    String where = " WHERE i.project_id=?";
    if (teamId != null) {
      where += " AND i.team_id=?";
      params.add(teamId);
    }
    if (sprintId != null) {
      where += " AND i.sprint_id=?";
      params.add(sprintId);
    }
    if (releaseId != null) {
      where +=
          " AND EXISTS(SELECT 1 FROM release_issue l WHERE l.issue_id=i.id AND l.release_id=?)";
      params.add(releaseId);
    }
    if (from != null) {
      where += " AND i.created_time>=?";
      params.add(from);
    }
    if (to != null) {
      where += " AND i.created_time<?";
      params.add(to.plusDays(1));
    }
    var result =
        d.one(
            """
SELECT COUNT(*) total,SUM(i.completed_time IS NOT NULL) done,SUM(g.stage='TEST') testing,
SUM(i.type='BUG') bugs,SUM(i.type='BUG' AND i.completed_time IS NOT NULL) closed,
SUM(EXISTS(SELECT 1 FROM issue_blocker b WHERE b.issue_id=i.id AND b.closed_at IS NULL)) blocked,
ROUND(AVG(TIMESTAMPDIFF(MINUTE,(SELECT MIN(h.created_at) FROM issue_stage_history h WHERE h.issue_id=i.id AND h.new_stage='DEV'),i.completed_time))/60,1) hours,
ROUND(AVG(IF(g.stage='TEST',TIMESTAMPDIFF(MINUTE,i.stage_since,NOW()),NULL))/60,1) test_hours
FROM issue i JOIN issue_group g ON g.id=i.issue_group_id
"""
                + where
                + " AND i.type<>'REQUIREMENT'",
            params.toArray());
    result.putAll(
        d.one(
            "SELECT COUNT(*) requirements,SUM(i.requirement_status='ACCEPTED') accepted FROM issue"
                + " i"
                + where
                + " AND i.type='REQUIREMENT'",
            params.toArray()));
    String ids = "SELECT i.id FROM issue i" + where;
    String scope =
        teamId != null || sprintId != null || releaseId != null
            ? " AND EXISTS(SELECT 1 FROM release_issue z WHERE z.release_id=e.release_id AND"
                + " z.issue_id IN ("
                + ids
                + "))"
            : "";
    var args = new ArrayList<Object>();
    args.add(p);
    if (!scope.isEmpty()) args.addAll(params);
    if (from != null) {
      scope += " AND e.created_at>=?";
      args.add(from);
    }
    if (to != null) {
      scope += " AND e.created_at<?";
      args.add(to.plusDays(1));
    }
    result.putAll(
        d.one(
            "SELECT SUM(e.action='PUBLISH') published,SUM(e.action='ROLLBACK') rolled FROM"
                + " release_event e JOIN project_release v ON v.id=e.release_id WHERE"
                + " v.project_id=?"
                + scope,
            args.toArray()));
    var tests = new ArrayList<Object>();
    tests.add(p);
    String tw = " WHERE t.project_id=? AND t.deleted=0";
    if (teamId != null) {
      tw += " AND EXISTS(SELECT 1 FROM issue i WHERE i.test_plan_id=t.id AND i.team_id=?)";
      tests.add(teamId);
    }
    if (sprintId != null) {
      tw += " AND t.sprint_id=?";
      tests.add(sprintId);
    }
    if (releaseId != null) {
      tw += " AND t.release_id=?";
      tests.add(releaseId);
    }
    if (from != null) {
      tw += " AND t.created_time>=?";
      tests.add(from);
    }
    if (to != null) {
      tw += " AND t.created_time<?";
      tests.add(to.plusDays(1));
    }
    result.putAll(
        d.one(
            "SELECT COUNT(*) cases,SUM(r.status='SUCCESS') passed FROM test_plan t JOIN"
                + " test_plan_item x ON x.test_plan_id=t.id LEFT JOIN test_run r ON"
                + " r.id=x.latest_run_id"
                + tw,
            tests.toArray()));
    return result;
  }
}
