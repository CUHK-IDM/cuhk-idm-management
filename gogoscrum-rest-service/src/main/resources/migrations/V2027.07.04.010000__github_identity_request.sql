-- 申请仅用于项目经理核实身份。一个成员同时只保留一条申请。
CREATE TABLE github_identity_request (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id BIGINT NOT NULL, member_id BIGINT UNSIGNED NOT NULL, user_id BIGINT NOT NULL,
  github_id BIGINT NOT NULL, login VARCHAR(39) NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE(project_id,user_id), KEY ix_request_author(project_id,github_id),
  FOREIGN KEY(member_id) REFERENCES project_member(id) ON DELETE CASCADE
);
