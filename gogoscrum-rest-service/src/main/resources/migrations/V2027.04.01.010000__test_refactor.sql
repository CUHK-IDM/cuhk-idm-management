CREATE TABLE issue_test_case (issue_id BIGINT NOT NULL,test_case_id BIGINT NOT NULL,bound_by BIGINT NOT NULL,bound_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,PRIMARY KEY(issue_id,test_case_id),KEY(test_case_id));
ALTER TABLE issue ADD source_issue_id BIGINT NULL, ADD source_run_id BIGINT NULL, ADD KEY ix_issue_source_issue(source_issue_id), ADD KEY ix_issue_source_run(source_run_id);
