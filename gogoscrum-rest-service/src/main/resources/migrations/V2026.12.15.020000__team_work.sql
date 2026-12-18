-- Historical executions remain unassigned. Only a new execution can verify a new round.
ALTER TABLE test_run ADD COLUMN issue_id BIGINT NULL, ADD COLUMN issue_round INT NULL,
 ADD INDEX ix_run_issue_round (issue_id,issue_round,test_case_id,id);
UPDATE issue_group SET label='待开始' WHERE stage='TODO';
UPDATE issue_group SET label='处理中' WHERE stage='DEV';
ALTER TABLE issue_blocker ADD COLUMN resolved_by BIGINT NULL, ADD COLUMN resolution TEXT NULL;
-- Preserve old labels with ambiguous meaning for manual reconciliation.
UPDATE tag t SET name=CONCAT('旧标记·',t.name)
 WHERE t.name IN ('阻塞','紧急')
 AND NOT EXISTS (SELECT 1 FROM (SELECT DISTINCT project_id,name FROM tag) names_used
                 WHERE names_used.project_id=t.project_id AND names_used.name=CONCAT('旧标记·',t.name));
