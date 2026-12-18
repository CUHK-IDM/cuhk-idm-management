package com.shimi.gogoscrum.testing.service;

import com.shimi.gogoscrum.common.service.BaseServiceImpl;
import static com.shimi.gogoscrum.delivery.Delivery.require;
import java.util.Objects;
import com.shimi.gogoscrum.project.service.ProjectService;
import com.shimi.gogoscrum.project.utils.ProjectMemberUtils;
import com.shimi.gogoscrum.testing.model.TestRun;
import com.shimi.gogoscrum.testing.model.TestRunFilter;
import com.shimi.gogoscrum.testing.repository.TestRunRepository;
import com.shimi.gogoscrum.testing.repository.TestRunSpecs;
import com.shimi.gogoscrum.user.model.User;
import com.shimi.gsf.core.exception.BadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

@Service
public class TestRunServiceImpl extends BaseServiceImpl<TestRun, TestRunFilter> implements TestRunService {
    @Autowired private com.shimi.gogoscrum.delivery.Delivery access;
    @Override public TestRun get(Long id){
        var entity=super.get(id);
        if(getCurrentUser()!=null)access.member(entity.getProjectId());
        return entity;
    }
    private static final Logger log = LoggerFactory.getLogger(TestRunServiceImpl.class);
    @Autowired
    private TestRunRepository repository;
    @Autowired
    private ProjectService projectService;

    @Override
    protected void beforeCreate(TestRun testRun) {
        require(testRun.getProjectId() != null, "请选择项目");
        access.write(testRun.getProjectId());
        this.validateTestRun(testRun);
        if (testRun.getIssueId() != null) {
            // Serialize a card execution with acceptance or return of that same round.
            Long caseId = testRun.getTestCase().getId();
            Long planId = testRun.getTestPlan() == null ? null : testRun.getTestPlan().getId();
            var card = access.one("""
                SELECT i.test_case_id,i.test_plan_id,e.round_no,g.stage FROM issue i
                JOIN issue_delivery e ON i.id=e.issue_id JOIN issue_group g ON i.issue_group_id=g.id
                WHERE i.id=? AND i.project_id=? AND i.type<>'REQUIREMENT' AND e.submitted_at IS NOT NULL FOR UPDATE
                """, testRun.getIssueId(), testRun.getProjectId());
            require("TEST".equals(card.get("stage")) && Objects.equals(card.get("round_no"),testRun.getIssueRound()), "提测轮次已更改，请重新打开任务");
            require((card.get("test_case_id")==null || Objects.equals(card.get("test_case_id"),caseId))
                && (card.get("test_plan_id")==null || Objects.equals(card.get("test_plan_id"),planId)),
                "请选择任务指定的用例和计划");
            require(access.any("SELECT 1 FROM test_case WHERE id=? AND deleted=0 AND latest_details_id=?",
                caseId, testRun.getTestCaseDetailsId()), "用例已更新，请重新执行");
            access.signal(testRun.getProjectId(), "ISSUE", testRun.getIssueId());
        } else require(testRun.getIssueRound()==null, "测试轮次必须关联任务");
        ProjectMemberUtils.checkDeveloper(projectService.get(testRun.getProjectId()), getCurrentUser());
    }

    @Override
    protected void beforeUpdate(Long id, TestRun oldTestRun, TestRun newTestRun) {
        require(oldTestRun.getIssueId()==null && newTestRun.getIssueId()==null && newTestRun.getIssueRound()==null,
                "任务执行记录保留原结果，请重新执行");
        newTestRun.setProjectId(oldTestRun.getProjectId());
        this.validateTestRun(newTestRun);
        ProjectMemberUtils.checkDeveloper(projectService.get(newTestRun.getProjectId()), getCurrentUser());
    }

    @Override
    protected void beforeDelete(TestRun testRun) {
        require(testRun.getIssueId()==null, "任务执行记录不可删除，请重新执行");
        ProjectMemberUtils.checkDeveloper(projectService.get(testRun.getProjectId()), getCurrentUser());
    }

    private void validateTestRun(TestRun testRun) {
        if (testRun.getProjectId() == null) {
            throw new BadRequestException("Project ID must be provided for the test run");
        }

        if (testRun.getTestCase() == null || testRun.getTestCaseDetailsId() == null
                || testRun.getTestCaseVersion() == null) {
            throw new BadRequestException("Test Case, Details ID and version must be all provided for the test run");
        }

        access.same("test_case",testRun.getProjectId(),testRun.getTestCase().getId());
        if(testRun.getTestPlan()!=null)access.same("test_plan",testRun.getProjectId(),testRun.getTestPlan().getId());
        com.shimi.gogoscrum.delivery.Delivery.require(access.any("SELECT 1 FROM test_case_details WHERE id=? AND test_case_id=? AND version=?",testRun.getTestCaseDetailsId(),testRun.getTestCase().getId(),testRun.getTestCaseVersion()),"测试用例版本不匹配");
        if(testRun.getTestPlan()!=null)
            require(access.any("SELECT 1 FROM test_plan_item x JOIN test_plan p ON p.id=x.test_plan_id WHERE p.deleted=0 AND x.test_plan_id=? AND x.test_case_id=?",testRun.getTestPlan().getId(),testRun.getTestCase().getId()),"用例不属于该测试计划");
        if (testRun.getStatus() == null) {
            throw new BadRequestException("Test run status must be provided");
        }
    }

    @Override
    protected Specification<TestRun> toSpec(TestRunFilter filter) {
        if(filter.getProjectId()!=null)access.member(filter.getProjectId());
        else com.shimi.gogoscrum.delivery.Delivery.allow(getCurrentUser().isAdmin());

        User currentUser = getCurrentUser();
        Specification<TestRun> querySpec = TestRunSpecs.caseDeletedEquals(Boolean.FALSE);

        if (filter.getProjectId() != null) {
            querySpec = querySpec.and(TestRunSpecs.projectIdEquals(filter.getProjectId()));
        } else if (!currentUser.isAdmin()) {
            // Non-admin user must have project ID specified
            throw new BadRequestException("Project ID is required to query test runs");
        }

        if (StringUtils.hasText(filter.getKeyword())) {
            String keyword = filter.getKeyword();
            Specification<TestRun> nameLikeOrCodeEquals = TestRunSpecs.caseNameLike(keyword);

            try {
                // Try to parse the keyword as a Long to match it as a code
                Long code = Long.valueOf(keyword);
                nameLikeOrCodeEquals = TestRunSpecs.caseCodeEquals(code).or(nameLikeOrCodeEquals);
            } catch (NumberFormatException e) {
                // If it is not a number, we will not try to match it as a code
            }

            querySpec = querySpec.and(nameLikeOrCodeEquals);
        }

        if (filter.getCaseId() != null) {
            Specification<TestRun> testCaseIdEquals = TestRunSpecs.caseIdEquals(filter.getCaseId());
            querySpec = querySpec.and(testCaseIdEquals);
        }

        if (filter.getCaseDetailsId() != null) {
            Specification<TestRun> testCaseDetailsIdEquals = TestRunSpecs.caseDetailsIdEquals(filter.getCaseDetailsId());
            querySpec = querySpec.and(testCaseDetailsIdEquals);
        }

        if (filter.getVersion() != null) {
            Specification<TestRun> versionEquals = TestRunSpecs.caseVersionEquals(filter.getVersion());
            querySpec = querySpec.and(versionEquals);
        }

        if (filter.getStatus() != null) {
            Specification<TestRun> statusEquals = TestRunSpecs.statusEquals(filter.getStatus());
            querySpec = querySpec.and(statusEquals);
        } else if (!CollectionUtils.isEmpty(filter.getStatuses())) {
            Specification<TestRun> statusIn = TestRunSpecs.statusIn(filter.getStatuses());
            querySpec = querySpec.and(statusIn);
        }

        if (filter.getPlanId() != null) {
            Specification<TestRun> testPlanIdEquals = TestRunSpecs.planIdEquals(filter.getPlanId());
            querySpec = querySpec.and(testPlanIdEquals);
        } else if (!CollectionUtils.isEmpty(filter.getPlanIds())) {
            Specification<TestRun> planIdIn = TestRunSpecs.planIdIn(filter.getPlanIds());
            querySpec = querySpec.and(planIdIn);
        }

        if (!CollectionUtils.isEmpty(filter.getCreators())) {
            Specification<TestRun> creatorIdIn = TestRunSpecs.creatorIdIn(filter.getCreators());
            querySpec = querySpec.and(creatorIdIn);
        }

        return querySpec;
    }

    @Override
    protected TestRunRepository getRepository() {
        return repository;
    }
}
