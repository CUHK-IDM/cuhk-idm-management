-- 原始成果及其归属不变。仅保存通过格式校验的 GitHub 坐标，绑定仓库后才允许查询。
ALTER TABLE task_output
  ADD COLUMN github_repo VARCHAR(140) CHARACTER SET ascii COLLATE ascii_bin NULL,
  ADD COLUMN github_ref VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL,
  ADD INDEX ix_output_github(project_id,github_repo,github_ref);

UPDATE task_output
SET github_repo=LOWER(SUBSTRING_INDEX(SUBSTRING_INDEX(url,'/',5),'/',-2)),
    github_ref=LOWER(REGEXP_SUBSTR(SUBSTRING_INDEX(url,'/',-1),'^[a-fA-F0-9]{7,40}'))
WHERE REGEXP_LIKE(url,'^https?://github[.]com/[a-z0-9][a-z0-9-]{0,38}/[a-z0-9_.-]{1,100}/commit/[a-f0-9]{7,40}$','i')
  AND SUBSTRING_INDEX(SUBSTRING_INDEX(url,'/',5),'/',-1) NOT IN ('.','..');

CREATE TABLE github_repository_binding (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id BIGINT NOT NULL,
  repo VARCHAR(140) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  repository_id BIGINT NOT NULL,
  installation_id BIGINT NOT NULL DEFAULT 0,
  is_private BOOLEAN NOT NULL,
  created_by BIGINT NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE(project_id,repo),
  UNIQUE(project_id,repository_id)
);

-- 绑定 ID 是授权边界。解绑同步移除缓存，包括旧项目或旧安装的请求。
CREATE TABLE github_commit_cache (
  binding_id BIGINT NOT NULL,
  sha CHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  metadata JSON NOT NULL,
  fetched_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY(binding_id,sha),
  FOREIGN KEY (binding_id) REFERENCES github_repository_binding(id) ON DELETE CASCADE
);
CREATE TABLE github_commit_lookup (
  binding_id BIGINT NOT NULL,
  ref_key VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  sha CHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL,
  state VARCHAR(16) NOT NULL,
  attempts INT NOT NULL DEFAULT 0,
  retry_at DATETIME NULL,
  PRIMARY KEY(binding_id,ref_key),
  FOREIGN KEY (binding_id) REFERENCES github_repository_binding(id) ON DELETE CASCADE
);
