package com.shimi.gogoscrum.issue.repository;

import com.shimi.gogoscrum.issue.dto.IssueCountDto;
import com.shimi.gogoscrum.issue.model.Issue;
import com.shimi.gsf.core.repository.GeneralRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface IssueRepository extends GeneralRepository<Issue> {
    @Query("select max(seq) from Issue i where (i.issueGroup.id = :groupId and i.sprint.id = :sprintId)")
    Integer getLastSeq(Long groupId, Long sprintId);

    // Limit the board query to the relations rendered by a card. Traversing
    // Sprint.issues eagerly joins the complete graph of nested test data.
    @Query("""
        select i from Issue i where i.sprint.id = :sprintId and i.type <> 'REQUIREMENT'
        """)
    List<Issue> boardCards(Long sprintId);

    List<Issue> findBySprintId(Long sprintId);

    // Start with the sprint's own columns, so that even empty columns get a zero.
    @Query("""
            select new com.shimi.gogoscrum.issue.dto.IssueCountDto(g.id, count(i.id), 0.0D)
            from Sprint s join s.project p join p.issueGroups g
            left join Issue i on i.sprint = s and i.project = p and i.issueGroup = g and i.type <> 'REQUIREMENT'
            where s.id = :sprintId
            group by g.id, g.seq order by g.seq, g.id
            """)
    List<IssueCountDto> countIssueByStatus(Long sprintId);

    /**
     * Creates a link between an issue and a file in the issue_file junction table. Use native insert to avoid racing conditions.
     * @param issueId the ID of the issue
     * @param fileId the ID of the file
     */
    @Modifying
    @Query(value = "insert into issue_file (issue_id, file_id) values (:issueId, :fileId)", nativeQuery = true)
    void addIssueFileLink(Long issueId, Long fileId);
}
