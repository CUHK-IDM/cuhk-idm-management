CREATE TABLE project_resource_version (
  project_id BIGINT NOT NULL,
  env_code VARCHAR(12) NOT NULL,
  revision INT NOT NULL,
  published BOOLEAN NOT NULL,
  payload MEDIUMTEXT NOT NULL,
  author_id BIGINT NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (project_id,env_code,revision),
  INDEX ix_resource_published (project_id,env_code,published,revision)
);
