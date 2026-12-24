-- 账号只用于项目内成果归属，不授予 GitHub 读取权限。
CREATE TABLE github_identity (
  project_id BIGINT NOT NULL, member_id BIGINT UNSIGNED NOT NULL, user_id BIGINT NOT NULL,
  github_id BIGINT NOT NULL, login VARCHAR(39) NOT NULL, verified_by BIGINT NOT NULL,
  verified_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY(project_id,user_id), UNIQUE(project_id,github_id),
  FOREIGN KEY(member_id) REFERENCES project_member(id) ON DELETE CASCADE
);
CREATE TABLE github_identity_history (
  id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT NOT NULL, user_id BIGINT NOT NULL,
  old_github_id BIGINT, new_github_id BIGINT, actor BIGINT NOT NULL, created_at DATETIME DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE github_feed (
  binding_id BIGINT PRIMARY KEY,
  branch VARCHAR(160) NOT NULL, secret VARCHAR(64) CHARACTER SET ascii NOT NULL,
  polling BOOLEAN NOT NULL DEFAULT FALSE, head_sha CHAR(40), next_poll DATETIME,
  last_event DATETIME, last_poll DATETIME, last_error VARCHAR(32),
  revision INT NOT NULL DEFAULT 0,
  FOREIGN KEY(binding_id) REFERENCES github_repository_binding(id) ON DELETE CASCADE
);
CREATE TABLE github_delivery (
  binding_id BIGINT NOT NULL, delivery_id VARCHAR(80) NOT NULL, received_at DATETIME DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY(binding_id,delivery_id),
  FOREIGN KEY(binding_id) REFERENCES github_repository_binding(id) ON DELETE CASCADE
);
CREATE TABLE github_capture (
  id BIGINT AUTO_INCREMENT PRIMARY KEY, binding_id BIGINT NOT NULL,
  sha CHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, branch VARCHAR(160) NOT NULL,
  source VARCHAR(16) NOT NULL, sender_id BIGINT, state VARCHAR(16) NOT NULL DEFAULT 'QUEUED',
  reason VARCHAR(100), author_id BIGINT, output_id BIGINT, issue_id BIGINT,
  revision INT NOT NULL DEFAULT 0, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE(binding_id,sha), KEY ix_capture_pending(state,id),
  FOREIGN KEY(binding_id) REFERENCES github_repository_binding(id) ON DELETE CASCADE
);
CREATE TABLE github_capture_history (
  id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT NOT NULL, capture_id BIGINT NOT NULL,
  old_issue_id BIGINT, new_issue_id BIGINT, actor BIGINT, action VARCHAR(16) NOT NULL,
  reason VARCHAR(200), created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
