ALTER TABLE project ADD COLUMN design_review_enabled BOOLEAN NOT NULL DEFAULT FALSE;

-- Unverified repository addresses are never consumed by the GitHub reader or by webhooks.
CREATE TABLE project_repository_reference (
  project_id BIGINT UNSIGNED NOT NULL,
  repo VARCHAR(180) NOT NULL,
  created_by BIGINT UNSIGNED NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY(project_id,repo),
  FOREIGN KEY(project_id) REFERENCES project(id) ON DELETE CASCADE
);
