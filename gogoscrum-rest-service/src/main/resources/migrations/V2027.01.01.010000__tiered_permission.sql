ALTER TABLE project ADD tiered_permission BOOLEAN NOT NULL DEFAULT FALSE,
  ADD permission_revision INT NOT NULL DEFAULT 0;
CREATE TABLE project_member_scope (
  member_id BIGINT NOT NULL, team_id BIGINT NOT NULL,
  PRIMARY KEY (member_id,team_id), KEY(team_id)
);
ALTER TABLE issue_stage_history ADD old_owner BIGINT NULL, ADD new_owner BIGINT NULL,
  ADD change_reason VARCHAR(500) NULL;
CREATE TABLE issue_suggestion (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, project_id BIGINT NOT NULL,
  issue_id BIGINT NULL, submitter BIGINT NOT NULL, title VARCHAR(255) NOT NULL,
  reason TEXT, state VARCHAR(16) NOT NULL DEFAULT 'PENDING', reviewer BIGINT NULL,
  reviewed_at DATETIME NULL, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  revision INT NOT NULL DEFAULT 0, review_reason TEXT, created_issue_id BIGINT NULL,
  KEY(project_id,state), KEY(issue_id), KEY(submitter), KEY(reviewer), KEY(created_issue_id)
);
