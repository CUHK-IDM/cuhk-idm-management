-- V3：工作任务执行、测试轮次、用例与进展
ALTER TABLE issue
  ADD sub_status VARCHAR(16) NULL COMMENT 'WAIT_TEST | TESTING | WAIT_ARCHIVE | ARCHIVED | CANCELLED',
  ADD internal BOOLEAN NOT NULL DEFAULT FALSE COMMENT '内部安排（不属于需求）',
  ADD tester_id BIGINT NULL,
  ADD baseline_due DATETIME NULL COMMENT '首次截止时间',
  ADD archived_by BIGINT NULL,
  ADD archived_at DATETIME NULL,
  ADD cancel_reason VARCHAR(500) NULL,
  ADD last_progress_at DATETIME NULL,
  ADD design_changed_from INT NULL COMMENT '所属需求设计已变更：变更前的版本号',
  ADD test_round INT NOT NULL DEFAULT 0,
  ADD KEY ix_issue_tester (tester_id),
  ADD KEY ix_issue_requirement (requirement_id);

UPDATE issue i JOIN issue_group g ON g.id = i.issue_group_id
SET i.sub_status = CASE g.stage WHEN 'TEST' THEN 'WAIT_TEST' WHEN 'DONE' THEN 'ARCHIVED' ELSE NULL END,
    i.archived_at = IF(g.stage = 'DONE', COALESCE(i.completed_time, i.updated_time), NULL)
WHERE i.type <> 'REQUIREMENT';

UPDATE issue SET internal = TRUE WHERE type <> 'REQUIREMENT' AND requirement_id IS NULL;
UPDATE issue SET baseline_due = due_time WHERE type <> 'REQUIREMENT';
UPDATE issue i SET i.test_round = COALESCE((SELECT d.round_no FROM issue_delivery d WHERE d.issue_id = i.id), 0)
WHERE i.type <> 'REQUIREMENT';

-- 任务用例：每条用例只属于一个任务
CREATE TABLE issue_case (
  id BIGINT NOT NULL PRIMARY KEY,
  project_id BIGINT NOT NULL,
  issue_id BIGINT NOT NULL,
  name VARCHAR(255) NOT NULL,
  precondition TEXT NULL,
  steps JSON NOT NULL,
  expected TEXT NOT NULL,
  importance VARCHAR(8) NOT NULL DEFAULT 'NORMAL' COMMENT 'CORE | NORMAL',
  added_in_test BOOLEAN NOT NULL DEFAULT FALSE,
  seq INT NOT NULL DEFAULT 0,
  deleted BOOLEAN NOT NULL DEFAULT FALSE,
  created_by BIGINT NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_by BIGINT NULL,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  revision INT NOT NULL DEFAULT 0,
  KEY ix_case_issue (issue_id, deleted, seq),
  KEY ix_case_project (project_id)
);

-- 旧的用例绑定（issue.test_case_id 与 issue_test_case）复制为任务用例
INSERT INTO issue_case(id, project_id, issue_id, name, precondition, steps, expected, created_by, created_at)
SELECT UUID_SHORT(), i.project_id, i.id, LEFT(d.name, 255), d.preconditions,
  COALESCE(d.steps, JSON_ARRAY()), '按旧用例步骤中的预期结果', COALESCE(d.created_by_user_id, i.created_by_user_id), NOW()
FROM (SELECT i2.id issue_id, i2.test_case_id case_id FROM issue i2 WHERE i2.test_case_id IS NOT NULL
      UNION SELECT b.issue_id, b.test_case_id FROM issue_test_case b) x
JOIN issue i ON i.id = x.issue_id
JOIN test_case c ON c.id = x.case_id AND c.project_id = i.project_id
JOIN test_case_details d ON d.id = c.latest_details_id;

CREATE TABLE issue_test_round (
  id BIGINT NOT NULL PRIMARY KEY,
  project_id BIGINT NOT NULL,
  issue_id BIGINT NOT NULL,
  round_no INT NOT NULL,
  submitter_id BIGINT NOT NULL,
  summary TEXT NOT NULL,
  links JSON NULL,
  tester_id BIGINT NOT NULL,
  auto_assigned BOOLEAN NOT NULL DEFAULT FALSE,
  case_snapshot JSON NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  started_at DATETIME NULL,
  concluded_at DATETIME NULL,
  conclusion VARCHAR(8) NULL COMMENT 'PASS | FAIL',
  UNIQUE KEY uq_round (issue_id, round_no),
  KEY ix_round_tester (tester_id, concluded_at)
);

CREATE TABLE issue_round_file (
  round_id BIGINT NOT NULL,
  file_id BIGINT NOT NULL,
  PRIMARY KEY (round_id, file_id)
);

CREATE TABLE issue_case_result (
  round_id BIGINT NOT NULL,
  case_id BIGINT NOT NULL,
  result VARCHAR(8) NOT NULL COMMENT 'PASS | FAIL | BLOCKED',
  actual TEXT NULL,
  files JSON NULL,
  tester_id BIGINT NOT NULL,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (round_id, case_id)
);

CREATE TABLE issue_progress (
  id BIGINT NOT NULL PRIMARY KEY,
  project_id BIGINT NOT NULL,
  issue_id BIGINT NOT NULL,
  author_id BIGINT NOT NULL,
  kind VARCHAR(16) NOT NULL COMMENT 'PROGRESS | COMMENT',
  content TEXT NOT NULL,
  milestone_id BIGINT NULL,
  withdrawn_at DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY ix_progress_issue (issue_id, created_at)
);

CREATE TABLE issue_progress_file (
  progress_id BIGINT NOT NULL,
  file_id BIGINT NOT NULL,
  PRIMARY KEY (progress_id, file_id)
);

-- 信息变更记录：截止时间、负责人等，带原因
CREATE TABLE issue_change (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  issue_id BIGINT NOT NULL,
  actor BIGINT NOT NULL,
  field VARCHAR(32) NOT NULL,
  old_value VARCHAR(500) NULL,
  new_value VARCHAR(500) NULL,
  reason VARCHAR(500) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY ix_change_issue (issue_id, created_at)
);

ALTER TABLE issue_milestone ADD done_by BIGINT NULL, ADD progress_id BIGINT NULL;

-- 需求：全部未取消任务已归档时为已完成；有未归档任务时为实施中
UPDATE issue r SET r.requirement_status = 'DONE'
WHERE r.type = 'REQUIREMENT' AND r.requirement_status = 'IN_PROGRESS'
  AND EXISTS (SELECT 1 FROM (SELECT requirement_id FROM issue WHERE type <> 'REQUIREMENT') t WHERE t.requirement_id = r.id)
  AND NOT EXISTS (SELECT 1 FROM (SELECT requirement_id, sub_status FROM issue WHERE type <> 'REQUIREMENT') t
                  WHERE t.requirement_id = r.id AND COALESCE(t.sub_status, '') NOT IN ('ARCHIVED', 'CANCELLED'));
UPDATE issue r SET r.requirement_status = 'DESIGNED'
WHERE r.type = 'REQUIREMENT' AND r.requirement_status = 'IN_PROGRESS'
  AND NOT EXISTS (SELECT 1 FROM (SELECT requirement_id FROM issue WHERE type <> 'REQUIREMENT') t WHERE t.requirement_id = r.id);
