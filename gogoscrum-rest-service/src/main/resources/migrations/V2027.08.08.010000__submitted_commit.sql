-- Member notes are separate from the GitHub API cache.
ALTER TABLE task_output ADD COLUMN submitted_commit JSON NULL;
CREATE INDEX idx_progress_my_history ON issue_progress(project_id,author_id,kind,withdrawn_at,created_at,id);
