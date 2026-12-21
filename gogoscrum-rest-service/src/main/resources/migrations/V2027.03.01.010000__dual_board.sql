ALTER TABLE project ADD template_type VARCHAR(16) NOT NULL DEFAULT 'SPRINT', ADD test_pending_days INT NOT NULL DEFAULT 3, ADD overview_revision INT NOT NULL DEFAULT 0;
ALTER TABLE issue ADD review_user_id BIGINT NULL, ADD KEY ix_issue_review_user(review_user_id);
