package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import com.shimi.gogoscrum.issue.model.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class Flow {
  public final Delivery delivery;

  public Flow(Delivery d) {
    delivery = d;
  }

  public void validate(Issue old, Issue item, long p) {
    var d = delivery;
    d.write(p);
    if (old != null && !Objects.equals(old.getRevision(), item.getRevision())) throw conflict();
    d.same("project_team", p, item.getTeamId());
    if (item.getComponent() != null) d.same("component", p, item.getComponent().getId());
    if (item.getTestCase() != null) d.same("test_case", p, item.getTestCase().getId());
    if (item.getTestPlan() != null) d.same("test_plan", p, item.getTestPlan().getId());
    if (item.getTags() != null) for (var tag : item.getTags()) d.same("tag", p, tag.getId());
    if (item.getOwner() != null)
      require(
          List.of("DEVELOPER", "OWNER").contains(d.role(p, item.getOwner().getId())),
          "负责人必须为本项目可写成员");
    if (item.getType() == IssueType.BUG) {
      if (!filled(item.getSeverity())) item.setSeverity("NORMAL");
      require(
          Set.of("BLOCKER", "MAJOR", "NORMAL", "MINOR").contains(item.getSeverity()), "请选择有效的缺陷等级");
    }
    if (item.getAcceptorId() != null)
      require(d.canWrite(p, item.getAcceptorId()), "请选择本项目成员验收");
    require(filled(item.getName()) && item.getType() != null, "请填写标题和类型");
    require(old == null || item.getType() == old.getType(), "不能修改工作类型");
    require(item.getSprint() != null && item.getIssueGroup() != null, "缺少迭代或阶段");
    long sprint = item.getSprint().getId();
    d.same("sprint", p, sprint);
    boolean backlog = d.any("SELECT 1 FROM sprint WHERE id=? AND backlog=1", sprint);
    var group =
        d.one(
            "SELECT stage,status FROM issue_group WHERE project_id=? AND id=?",
            p,
            item.getIssueGroup().getId());
    String target = "" + group.get("stage");
    item.getIssueGroup().setStage(target);
    item.getIssueGroup().setStatus(IssueGroupStatus.valueOf("" + group.get("status")));
    item.setReviewerId(old == null ? null : old.getReviewerId());
    item.setStoryPoints(old == null ? null : old.getStoryPoints());
    item.setEstimatedHours(old == null ? null : old.getEstimatedHours());
    item.setActualHours(old == null ? null : old.getActualHours());
    item.setStageSince(old == null ? new Date() : old.getStageSince());
    item.setCompletedTime(old == null ? null : old.getCompletedTime());
    if (old == null) {
      require("TODO".equals(target), "新建工作请从待开始开始");
      item.setRevision(0);
    }
    if (item.getType() == IssueType.REQUIREMENT) {
      require(
          item.getRequirementId() == null
              && (item.getOwner() == null
                  || old != null
                      && old.getOwner() != null
                      && Objects.equals(item.getOwner().getId(), old.getOwner().getId())),
          "请在需求详情拆分任务后分配");
      if (old == null) {
        require(backlog, "请在需求详情中安排迭代并拆分任务");
        item.setRequirementStatus("UNPLANNED");
        if (!filled(item.getSource())) item.setSource("内部需求");
      } else {
        require(
            Objects.equals(old.getSprint().getId(), sprint)
                && Objects.equals(old.getIssueGroup().getId(), item.getIssueGroup().getId()),
            "需求不能直接移列或排期");
        item.setRequirementStatus(old.getRequirementStatus());
        if (!backlog)
          require(filled(item.getCriteria()) && item.getAcceptorId() != null, "请填写验收条件和验收人");
        if (!Objects.equals(old.getCriteria(), item.getCriteria())
            || !Objects.equals(old.getAcceptorId(), item.getAcceptorId())
            || !Objects.equals(old.getName(), item.getName())
            || !Objects.equals(old.getDescription(), item.getDescription())) {
          if (!backlog) {
            item.setRequirementStatus(d.ready(old.getId()) ? "PENDING" : "ACTIVE");
            item.setCompletedTime(null);
            d.invalidate(old.getId());
          }
        }
      }
      return;
    }
    item.setRequirementStatus(null);
    item.setAcceptorId(old == null ? null : old.getAcceptorId());
    if (old != null && !"TODO".equals(old.getIssueGroup().getStage()))
      require(item.getOwner() != null, "已开始工作请保留负责人");
    if (item.getRequirementId() != null) {
      require(
          d.any(
              "SELECT 1 FROM issue WHERE id=? AND project_id=? AND type='REQUIREMENT' AND"
                  + " requirement_status<>'UNPLANNED'",
              item.getRequirementId(),
              p),
          "请选择已排期的本项目需求");
    }
    if (item.getOwner() != null && item.getTeamId() == null) {
      var teams =
          d.db.queryForList(
              "SELECT tm.team_id FROM project_team_member tm JOIN project_team t ON t.id=tm.team_id"
                  + " WHERE tm.user_id=? AND t.project_id=? AND tm.is_main=1",
              Long.class,
              item.getOwner().getId(),
              p);
      if (!teams.isEmpty()) item.setTeamId(teams.getFirst());
    }
    if (old == null) return;
    String from = old.getIssueGroup().getStage();
    if (!"TODO".equals(from))
      require(
          Objects.equals(old.getSprint().getId(), sprint)
              && Objects.equals(old.getRequirementId(), item.getRequirementId()),
          "只允许调整未开始任务的排期或归属");
    if ("TEST".equals(from) || "DONE".equals(from)) {
      require(
          Objects.equals(old.getName(), item.getName())
              && Objects.equals(old.getDescription(), item.getDescription())
              && Objects.equals(old.getSeverity(), item.getSeverity())
              && Objects.equals(old.getBugDetails(), item.getBugDetails())
              && Objects.equals(
                  old.getTestCase() == null ? null : old.getTestCase().getId(),
                  item.getTestCase() == null ? null : item.getTestCase().getId())
              && Objects.equals(
                  old.getTestPlan() == null ? null : old.getTestPlan().getId(),
                  item.getTestPlan() == null ? null : item.getTestPlan().getId())
              && Objects.equals(
                  old.getOwner() == null ? null : old.getOwner().getId(),
                  item.getOwner() == null ? null : item.getOwner().getId()),
          "请先退回开发再修改交付内容");
    }
    if (from.equals(target)) return;
    require("TODO".equals(from) && "DEV".equals(target), "请使用提交测试、测试通过或退回修改");
    require(!backlog && item.getOwner() != null, "请先选择迭代、负责人");
    require(
        !d.any("SELECT 1 FROM issue_blocker WHERE issue_id=? AND closed_at IS NULL", old.getId()),
        "请先解除阻塞");
    item.setStageSince(new Date());
    d.db.update(
        "INSERT INTO issue_stage_history(issue_id,actor,old_stage,new_stage,note)"
            + " VALUES(?,?,?,?,?)",
        old.getId(),
        d.uid(),
        from,
        target,
        "开始处理");
  }
}
