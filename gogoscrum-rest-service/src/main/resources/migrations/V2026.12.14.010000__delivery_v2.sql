ALTER TABLE issue ADD requirement_id BIGINT, ADD requirement_status VARCHAR(16),
 ADD INDEX ix_children (project_id,requirement_id), ADD INDEX ix_parent(requirement_id);
CREATE TABLE requirement_acceptance (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, requirement_id BIGINT NOT NULL, actor BIGINT NOT NULL,
 passed BOOLEAN NOT NULL,note TEXT NOT NULL,returned_ids JSON,created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
 INDEX(requirement_id,id));
ALTER TABLE doc ADD folder_id BIGINT, ADD INDEX ix_doc_folder(project_id,folder_id);
ALTER TABLE doc_category ADD folder_id BIGINT;
CREATE TABLE submission_history (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,issue_id BIGINT NOT NULL,round_no INT NOT NULL,
 submitter BIGINT, submitted_at DATETIME, self_test TEXT, artifact TEXT, build_no VARCHAR(150),
 code_change BOOLEAN,checks_passed BOOLEAN, UNIQUE(issue_id,round_no));
INSERT INTO submission_history(issue_id,round_no,submitter,submitted_at,self_test,artifact,build_no,code_change,checks_passed)
 SELECT issue_id,round_no,submitter,submitted_at,self_test,artifact,build_no,code_change,checks_passed
 FROM issue_delivery WHERE submitter IS NOT NULL;
-- Keep the original assignments of incomplete V1 requirements for reconciliation.
CREATE TABLE legacy_requirement AS
 SELECT id,project_id,owner_id,sprint_id,issue_group_id FROM issue WHERE type='REQUIREMENT' AND completed_time IS NULL;
ALTER TABLE legacy_requirement ADD PRIMARY KEY (id);
CREATE TABLE legacy_review_duty AS SELECT * FROM project_member_duty WHERE duty='REVIEW';
UPDATE issue SET requirement_status=IF(completed_time IS NULL,'UNPLANNED','ACCEPTED')
 WHERE type='REQUIREMENT';
INSERT INTO requirement_acceptance(requirement_id,actor,passed,note,created_at)
 SELECT i.id,a.actor,a.passed,a.note,a.created_at FROM issue_acceptance a JOIN issue i ON i.id=a.issue_id
 WHERE i.type='REQUIREMENT' AND a.kind='PRODUCT';
UPDATE issue i JOIN sprint s ON s.project_id=i.project_id AND s.backlog=1
 JOIN issue_group g ON g.project_id=i.project_id AND g.stage='TODO'
 SET i.sprint_id=s.id,i.issue_group_id=g.id,i.owner_id=NULL,i.revision=i.revision+1
 WHERE i.requirement_status='UNPLANNED';
-- Preserve old review IDs so historical cumulative charts can display their original series.
CREATE TABLE legacy_review_group AS SELECT id,project_id,label FROM issue_group WHERE stage='REVIEW';
CREATE TEMPORARY TABLE transition_v2 AS
 SELECT i.id,IF(e.submitter IS NOT NULL AND e.submitted_at IS NOT NULL AND LENGTH(TRIM(e.self_test))>0
 AND (e.code_change=0 OR (e.checks_passed=1 AND LENGTH(TRIM(e.artifact))>0))
 AND NOT EXISTS(SELECT 1 FROM issue_blocker b WHERE b.issue_id=i.id AND b.closed_at IS NULL),
 'TEST','DEV') target_stage
 FROM issue i JOIN legacy_review_group g ON i.issue_group_id=g.id LEFT JOIN issue_delivery e ON e.issue_id=i.id;
INSERT INTO issue_stage_history(issue_id,actor,old_stage,new_stage,note)
 SELECT id,0,'REVIEW',target_stage,'V2 系统迁移，按本轮自测记录调整阶段' FROM transition_v2;
UPDATE issue i JOIN transition_v2 t ON i.id=t.id JOIN issue_group g
 ON g.project_id=i.project_id AND g.stage=t.target_stage
 SET i.issue_group_id=g.id,i.revision=i.revision+1,i.stage_since=NOW();
DROP TEMPORARY TABLE transition_v2;
DELETE FROM issue_group WHERE stage='REVIEW' AND NOT EXISTS(SELECT 1 FROM issue WHERE issue.issue_group_id=issue_group.id);
UPDATE issue_group SET seq=FIELD(stage,'TODO','DEV','TEST','DONE')-1,
 label=ELT(FIELD(stage,'TODO','DEV','TEST','DONE'),'本轮待办','开发中','测试中','已完成')
 WHERE stage IN ('TODO','DEV','TEST','DONE');
UPDATE sprint s SET total_issue_count=(SELECT COUNT(*) FROM issue i WHERE i.sprint_id=s.id AND i.type<>'REQUIREMENT'),
 done_issue_count=(SELECT COUNT(*) FROM issue i WHERE i.sprint_id=s.id AND i.type<>'REQUIREMENT' AND i.completed_time IS NOT NULL);
DELETE FROM project_member_duty WHERE duty='REVIEW';

-- The V1 product check had a different meaning. Keep archived releases unchanged.
UPDATE project_release SET approved_by=NULL,state='PLANNED',revision=revision+1
 WHERE state IN ('PLANNED','READY') AND (approved_by IS NOT NULL OR state='READY');
