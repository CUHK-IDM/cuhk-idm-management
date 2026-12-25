package com.shimi.gogoscrum.sprint.service;

import com.shimi.gogoscrum.common.exception.ErrorCode;
import com.shimi.gogoscrum.common.service.BaseServiceImpl;
import com.shimi.gogoscrum.common.util.DateTimeUtil;
import com.shimi.gogoscrum.issue.dto.CumulativeFlowDiagramDto;
import com.shimi.gogoscrum.issue.model.Issue;
import com.shimi.gogoscrum.issue.repository.IssueRepository;
import com.shimi.gogoscrum.issue.service.IssueService;
import com.shimi.gogoscrum.project.model.Project;
import com.shimi.gogoscrum.project.service.ProjectService;
import com.shimi.gogoscrum.project.utils.ProjectMemberUtils;
import com.shimi.gogoscrum.sprint.model.Sprint;
import com.shimi.gogoscrum.sprint.model.SprintFilter;
import com.shimi.gogoscrum.sprint.model.SprintIssueCount;
import com.shimi.gogoscrum.sprint.repository.SprintIssueCountRepository;
import com.shimi.gogoscrum.sprint.repository.SprintRepository;
import com.shimi.gsf.core.exception.BaseServiceException;
import com.shimi.gsf.core.exception.NoPermissionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Map;

@Service
public class SprintServiceImpl extends BaseServiceImpl<Sprint, SprintFilter> implements SprintService {
    private static final Logger log = LoggerFactory.getLogger(SprintServiceImpl.class);
    @Autowired
    private SprintRepository repository;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate boardDb;
    @Autowired
    private IssueRepository issueRepository;
    @Autowired @Lazy private com.shimi.gogoscrum.delivery.Access access;

    @Autowired private com.shimi.gogoscrum.delivery.Delivery delivery;

    private void guardClosed(Sprint sprint) {
        var row = delivery.one("SELECT closed_at FROM sprint WHERE id=? FOR UPDATE", sprint.getId());
        com.shimi.gogoscrum.delivery.Delivery.require(row.get("closed_at") == null, "已结束的迭代仅可补充节点展示");
    }
    /** 迭代计划由项目经理维护。 */
    private void managesSprints(Sprint sprint) {
        if (Boolean.TRUE.equals(sprint.getBacklog())) return;
        var w = access.formal(sprint.getProject().getId());
        com.shimi.gogoscrum.delivery.Delivery.allow(access.managesSprints(w));
    }
    @Autowired
    private SprintIssueCountRepository sprintIssueCountRepository;
    @Autowired
    private ProjectService projectService;
    @Autowired
    @Lazy
    private IssueService issueService;

    @Override
    protected SprintRepository getRepository() {
        return repository;
    }

    @Override
    public Sprint get(Long id) {
        Sprint sprint = super.get(id);
        ProjectMemberUtils.checkMember(sprint.getProject(), getCurrentUser());
        return sprint;
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public com.shimi.gogoscrum.sprint.dto.SprintDto board(Long id) {
        Sprint sprint = get(id);
        var dto = sprint.toDto(true, false);
        dto.setProject(sprint.getProject().toDto());
        var cards = issueRepository.boardCards(id);
        cards.sort(java.util.Comparator.comparing(Issue::getSeq)
            .thenComparing(Issue::getPriority, java.util.Comparator.reverseOrder())
            .thenComparing(Issue::getId));
        var blocked = new java.util.HashSet<>(boardDb.queryForList(
                "SELECT b.issue_id FROM issue_blocker b JOIN issue i ON i.id=b.issue_id WHERE i.sprint_id=? AND b.closed_at IS NULL", Long.class, id));
        var releases = new java.util.HashMap<Long, java.util.List<String>>();
        boardDb.query("SELECT l.issue_id,l.release_id FROM release_issue l JOIN issue i ON i.id=l.issue_id "
                + "JOIN project_release v ON v.id=l.release_id AND v.project_id=i.project_id WHERE i.sprint_id=?",
                (org.springframework.jdbc.core.RowCallbackHandler) row -> releases
                    .computeIfAbsent(row.getLong(1), key -> new java.util.ArrayList<>()).add(row.getString(2)), id);
        dto.setIssues(cards.stream().map(card -> {

            var result = card.toDtoForList();
            result.setBlocked(blocked.contains(card.getId()));
            result.setReleaseIds(releases.getOrDefault(card.getId(), java.util.List.of()));
            return result;
        }).toList());
        return dto;
    }

    @Override
    protected void beforeCreate(Sprint sprint) {
        ProjectMemberUtils.checkDeveloper(projectService.get(sprint.getProject().getId()), getCurrentUser());
        managesSprints(sprint);
        this.validate(sprint);
    }

    private void validate(Sprint sprint) {
        if (StringUtils.hasText(sprint.getName())) {
            if (sprint.getStartDate() != null && sprint.getEndDate() != null) {
                sprint.setStartDate(DateTimeUtil.getBeginningOfDay(sprint.getStartDate()));
                sprint.setEndDate(DateTimeUtil.getEndingOfDay(sprint.getEndDate()));
            }
        } else {
            throw new BaseServiceException(ErrorCode.INVALID_REQUEST_DATA, "The sprint name cannot be empty", HttpStatus.BAD_REQUEST);
        }
    }

    @Override
    protected void beforeDelete(Sprint sprint) {
        ProjectMemberUtils.checkDeveloper(projectService.get(sprint.getProject().getId()), getCurrentUser());
        if (Boolean.TRUE.equals(sprint.getBacklog()))
            throw new BaseServiceException("backlogCannotBeDeleted", "Project backlog cannot be deleted.", HttpStatus.PRECONDITION_FAILED);
        managesSprints(sprint);
        guardClosed(sprint);
        com.shimi.gogoscrum.delivery.Delivery.require(!delivery.any(
            "SELECT 1 FROM project_event WHERE sprint_id=? UNION ALL SELECT 1 FROM milestone_story m WHERE sprint_id=? AND (summary<>'' OR demo_url<>'' OR EXISTS(SELECT 1 FROM milestone_photo WHERE story_id=m.id) OR EXISTS(SELECT 1 FROM milestone_attachment WHERE story_id=m.id))",
            sprint.getId(), sprint.getId()), "请先移走关联事件并清空节点展示");
        if (!sprint.getIssues().isEmpty())
            throw new BaseServiceException("sprintHasWork", "迭代中还有需求或任务，只能删除空迭代", HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Override
    public Sprint createBacklog(Project project) {
        Sprint backLog = new Sprint();

        backLog.setName("Backlog");
        backLog.setBacklog(true);
        backLog.setProject(project);

        Sprint savedBacklog = this.create(backLog);
        project.getSprints().add(savedBacklog);
        return savedBacklog;
    }

    @Override
    protected void beforeUpdate(Long id, Sprint existingEntity, Sprint newEntity) {
        ProjectMemberUtils.checkDeveloper(projectService.get(existingEntity.getProject().getId()), getCurrentUser());
        managesSprints(existingEntity);
        guardClosed(existingEntity);
        this.validate(newEntity);
    }

    @Override
    public List<Sprint> findAllActiveSprints() {
        Date endingOfYesterday = DateTimeUtil.getEndingOfYesterday();
        return this.repository.findAllActiveSprints(endingOfYesterday);
    }

    @Override
    public SprintIssueCount getSprintIssueCount(Long sprintId) {
        return this.sprintIssueCountRepository.findBySprintId(sprintId);
    }

    @Override
    public CumulativeFlowDiagramDto getSprintCumulativeFlowDiagram(Long sprintId) {
        SprintIssueCount sprintIssueCount = this.getSprintIssueCount(sprintId);

        Sprint sprint = this.get(sprintId);

        CumulativeFlowDiagramDto cumulativeFlowDiagramDto = this.initCumulativeFlowDiagramDto(sprint);

        if (sprintIssueCount != null) {
            // Append today's counts if it doesn't contain
            if (sprint.isActive()) {
                String todayDateLabel = new SimpleDateFormat("yyyy-MM-dd").format(new Date());
                sprintIssueCount.getDailyCounts().put(todayDateLabel, issueService.countIssueByStatus(sprintId));
            }

            this.fillInDailyCounts(sprintIssueCount, cumulativeFlowDiagramDto);
        }

        return cumulativeFlowDiagramDto;
    }

    private CumulativeFlowDiagramDto initCumulativeFlowDiagramDto (Sprint sprint) {
        CumulativeFlowDiagramDto cumulativeFlowDiagramDto = new CumulativeFlowDiagramDto(sprint.getId());
        Project project = sprint.getProject();

        Map<Long, CumulativeFlowDiagramDto.StatusGroupLineDto> groupLines =
                cumulativeFlowDiagramDto.getGroupLines();

        project.getIssueGroups().forEach(group -> groupLines.put(group.getId(), new CumulativeFlowDiagramDto.StatusGroupLineDto(group.getId(), group.getLabel())));

        return cumulativeFlowDiagramDto;
    }

    private void fillInDailyCounts(SprintIssueCount sprintIssueCount, CumulativeFlowDiagramDto cumulativeFlowDiagramDto) {
        sprintIssueCount.getDailyCounts().forEach((key, countsByGroup) -> {
            Map<Long, CumulativeFlowDiagramDto.StatusGroupLineDto> groupLines =
                    cumulativeFlowDiagramDto.getGroupLines();

            if (!CollectionUtils.isEmpty(countsByGroup)) {
                countsByGroup.forEach(groupCount -> {
                    Long groupId = groupCount.getIssueGroupId();
                    CumulativeFlowDiagramDto.StatusGroupLineDto groupLineDto = groupLines.computeIfAbsent(groupId,k->new CumulativeFlowDiagramDto.StatusGroupLineDto(k,"历史评审"));
                    Map<String, CumulativeFlowDiagramDto.DailyCountDto> dailyCounts = groupLineDto.getDailyCounts();
                    dailyCounts.put(key, new CumulativeFlowDiagramDto.DailyCountDto(groupCount.getCount(), groupCount.getStoryPoints()));
                });
            }
        });
    }

    @Override
    public SprintIssueCount saveSprintIssueCount(SprintIssueCount sprintIssueCount) {
        return this.sprintIssueCountRepository.save(sprintIssueCount);
    }

    public void refreshSprintIssueCount(Long sprintId) {
        Sprint sprint = repository.getReferenceById(sprintId);
        long oldTotalIssueCount = sprint.getTotalIssueCount();
        long oldDoneIssueCount = sprint.getDoneIssueCount();

        List<Issue> issues = issueService.findBySprintId(sprintId);
        long totalIssueCount = issues.size();
        long doneIssueCount = issues.stream().filter(Issue::isDone).count();

        if (totalIssueCount != oldTotalIssueCount || doneIssueCount != oldDoneIssueCount) {
            sprint.setTotalIssueCount(totalIssueCount);
            sprint.setDoneIssueCount(doneIssueCount);
            repository.save(sprint);

            if (log.isDebugEnabled()) {
                log.debug("Updated issue count of sprint {}: total {} -> {}, done {} -> {}",
                        sprintId, oldTotalIssueCount, totalIssueCount, oldDoneIssueCount, doneIssueCount);
            }
        }
    }

    @Override
    protected Specification<Sprint> toSpec(SprintFilter filter) {
        throw new UnsupportedOperationException("Not implemented yet");
    }
}
