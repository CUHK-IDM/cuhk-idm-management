package com.shimi.gogoscrum.issue.service;

import com.shimi.gogoscrum.issue.dto.IssueCountDto;
import com.shimi.gogoscrum.issue.repository.IssueRepository;
import com.shimi.gogoscrum.sprint.model.Sprint;
import com.shimi.gogoscrum.sprint.model.SprintIssueCount;
import com.shimi.gogoscrum.sprint.service.SprintService;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class IssueTaskSchedulerTest {
    private final IssueRepository issues = mock(IssueRepository.class);
    private final SprintService sprints = mock(SprintService.class);

    @Test
    void jobNeedsNoWebUserAndUpdatesOnlyItsDailyEntry() {
        Sprint active = new Sprint(42L);
        active.setStartDate(new Date(0));
        active.setEndDate(new Date(86400000));
        when(sprints.findAllActiveSprints()).thenReturn(List.of(active));
        var rows = List.of(new IssueCountDto(1L, 0L, 0D), new IssueCountDto(2L, 3L, 0D));
        when(issues.countIssueByStatus(42L)).thenReturn(rows);
        var history = new SprintIssueCount(42L);
        history.getDailyCounts().put("2020-01-01", List.of());
        when(sprints.getSprintIssueCount(42L)).thenReturn(history);
        var scheduler = new IssueTaskScheduler(issues, sprints);
        scheduler.countDailyIssueByStatus();
        scheduler.countDailyIssueByStatus();
        verify(sprints, times(2)).saveSprintIssueCount(history);
        verify(sprints, never()).get(anyLong());
        assertEquals(2, history.getDailyCounts().size());
        assertTrue(history.getDailyCounts().containsValue(rows));
    }

    @Test
    void interactiveReportStillChecksAccessBeforeReadingCounts() {
        var service = new IssueServiceImpl();
        ReflectionTestUtils.setField(service, "sprintService", sprints);
        ReflectionTestUtils.setField(service, "repository", issues);
        when(sprints.get(42L)).thenThrow(new SecurityException());
        assertThrows(SecurityException.class, () -> service.countIssueByStatus(42L));
        verifyNoInteractions(issues);
    }
}
