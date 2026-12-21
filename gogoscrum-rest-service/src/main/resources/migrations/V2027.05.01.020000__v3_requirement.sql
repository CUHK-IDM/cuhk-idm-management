-- V3：需求设计与评审
CREATE TABLE requirement_design (
  id BIGINT NOT NULL PRIMARY KEY,
  requirement_id BIGINT NOT NULL,
  project_id BIGINT NOT NULL,
  version INT NOT NULL,
  content MEDIUMTEXT NOT NULL,
  change_note VARCHAR(500) NULL,
  state VARCHAR(16) NOT NULL COMMENT 'DRAFT | SUBMITTED | APPROVED | REJECTED',
  author_id BIGINT NOT NULL,
  submitted_at DATETIME NULL,
  reviewer_id BIGINT NULL,
  reviewed_at DATETIME NULL,
  review_note VARCHAR(1000) NULL,
  revision INT NOT NULL DEFAULT 0,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uq_design_version (requirement_id, version),
  KEY ix_design_project (project_id, state)
);

CREATE TABLE requirement_design_file (
  design_id BIGINT NOT NULL,
  file_id BIGINT NOT NULL,
  PRIMARY KEY (design_id, file_id)
);

ALTER TABLE issue
  ADD design_due DATETIME NULL COMMENT '需求：设计截止',
  ADD design_public BOOLEAN NOT NULL DEFAULT FALSE COMMENT '需求：向执行成员公开已归档设计',
  ADD design_version INT NOT NULL DEFAULT 0 COMMENT '需求：当前已归档设计版本，0 表示尚无';

-- 旧需求：评审人默认取创建者，需求负责人为空时取创建者
UPDATE issue SET review_user_id = COALESCE(review_user_id, acceptor_id, created_by_user_id),
  owner_id = COALESCE(owner_id, created_by_user_id)
WHERE type = 'REQUIREMENT';

-- 已排期的旧需求视为设计已归档：以说明和验收条件生成 v1 设计
INSERT INTO requirement_design(id, requirement_id, project_id, version, content, change_note, state, author_id,
  submitted_at, reviewer_id, reviewed_at, review_note)
SELECT i.id, i.id, i.project_id, 1,
  CONCAT(COALESCE(i.description, ''),
         IF(i.criteria IS NULL OR i.criteria = '', '', CONCAT('\n\n验收条件：\n', i.criteria))),
  'V3 升级自动生成', 'APPROVED', i.owner_id, i.updated_time, i.review_user_id, i.updated_time, '升级前已排期，视为设计已归档'
FROM issue i WHERE i.type = 'REQUIREMENT' AND i.requirement_status IN ('ACTIVE', 'PENDING', 'ACCEPTED');

UPDATE issue SET design_version = 1 WHERE type = 'REQUIREMENT' AND requirement_status IN ('ACTIVE', 'PENDING', 'ACCEPTED');

UPDATE issue SET requirement_status = CASE requirement_status
    WHEN 'UNPLANNED' THEN 'DESIGNING'
    WHEN 'ACCEPTED' THEN 'DONE'
    ELSE 'IN_PROGRESS' END
WHERE type = 'REQUIREMENT';
UPDATE issue SET requirement_status = 'DESIGNING' WHERE type = 'REQUIREMENT' AND requirement_status IS NULL;
