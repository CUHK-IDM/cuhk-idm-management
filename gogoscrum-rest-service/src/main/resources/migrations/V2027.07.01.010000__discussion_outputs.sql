-- 每次提交的成果不可变。引用轮次与归属分开，沿用原有 links 作为轮次快照。
CREATE TABLE task_output (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  project_id BIGINT NOT NULL,
  issue_id BIGINT NOT NULL,
  progress_id BIGINT NULL,
  author_id BIGINT NOT NULL,
  kind VARCHAR(16) NOT NULL,
  title VARCHAR(120) NULL,
  url VARCHAR(500) COLLATE utf8mb4_bin NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY ix_output_issue(issue_id, url),
  KEY ix_output_project(project_id, created_at),
  KEY ix_output_progress(progress_id)
) DEFAULT CHARACTER SET utf8mb4;

CREATE TABLE round_output (
  round_id BIGINT NOT NULL,
  output_id BIGINT NOT NULL,
  PRIMARY KEY (round_id,output_id),
  KEY ix_output_round(output_id,round_id)
);

-- 保留旧版自由文本，历史轮次相同任务、相同链接记在第一次提交者名下。
INSERT INTO task_output(project_id,issue_id,author_id,kind,url,created_at)
SELECT project_id,issue_id,submitter_id,'LEGACY',url,created_at FROM (
 SELECT r.*,j.url,ROW_NUMBER() OVER (PARTITION BY r.issue_id, BINARY j.url ORDER BY r.round_no) rn
 FROM issue_test_round r JOIN JSON_TABLE(r.links,'$[*]' COLUMNS(url VARCHAR(500) PATH '$')) j
 WHERE j.url IS NOT NULL AND TRIM(j.url)<>''
) old_links WHERE rn=1;
INSERT INTO round_output(round_id,output_id)
SELECT DISTINCT r.id,o.id FROM issue_test_round r
JOIN JSON_TABLE(r.links,'$[*]' COLUMNS(url VARCHAR(500) PATH '$')) j
JOIN task_output o ON o.issue_id=r.issue_id AND o.project_id=r.project_id AND BINARY o.url=BINARY j.url;

CREATE TABLE discussion_topic (
  id BIGINT PRIMARY KEY,
  project_id BIGINT NOT NULL,
  author_id BIGINT NOT NULL,
  category VARCHAR(20) NOT NULL,
  title VARCHAR(120) NOT NULL,
  pinned TINYINT(1) NOT NULL DEFAULT 0,
  closed TINYINT(1) NOT NULL DEFAULT 0,
  accepted_id BIGINT NULL,
  revision INT NOT NULL DEFAULT 0,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY ix_topics(project_id,pinned,updated_at)
);
CREATE TABLE discussion_post (
  id BIGINT PRIMARY KEY,
  topic_id BIGINT NOT NULL,
  author_id BIGINT NOT NULL,
  parent_id BIGINT NULL,
  body TEXT NOT NULL,
  deleted_by BIGINT NULL,
  delete_reason VARCHAR(300) NULL,
  deleted_at DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY ix_posts(topic_id,created_at,id)
);
CREATE TABLE discussion_ref (
  post_id BIGINT NOT NULL,
  kind VARCHAR(16) NOT NULL,
  target_id BIGINT NOT NULL,
  PRIMARY KEY(post_id,kind,target_id),
  KEY ix_backrefs(kind,target_id)
);
CREATE TABLE discussion_mention (
  post_id BIGINT NOT NULL, user_id BIGINT NOT NULL, PRIMARY KEY(post_id,user_id)
);
CREATE TABLE discussion_file (
  post_id BIGINT NOT NULL, file_id BIGINT NOT NULL, PRIMARY KEY(post_id,file_id)
);
