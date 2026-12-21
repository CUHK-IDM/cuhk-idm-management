-- 更新列名，保留阶段键
--    TODO→未开始，DEV→进行中，TEST→待验证，DONE→已完成
UPDATE issue_group SET label='未开始' WHERE stage='TODO';
UPDATE issue_group SET label='进行中' WHERE stage='DEV';
UPDATE issue_group SET label='待验证' WHERE stage='TEST';
UPDATE issue_group SET label='已完成' WHERE stage='DONE';

-- 2. 任务计划开始时间（计划完成复用现有 due_time 字段）
ALTER TABLE issue ADD planned_start DATETIME NULL;

-- 3. 验证方式（CASE_RUN=用例验证 / REVIEW=评审确认 / CONFIRM=负责人确认）
ALTER TABLE issue ADD verify_mode VARCHAR(16) NOT NULL DEFAULT 'CASE_RUN';

-- 4. 协助成员
CREATE TABLE issue_collaborator (
  issue_id   BIGINT NOT NULL,
  user_id    BIGINT NOT NULL,
  added_by   BIGINT NOT NULL,
  added_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (issue_id, user_id), KEY(user_id)
);

-- 5. 时间线节点
CREATE TABLE issue_milestone (
  id           BIGINT       NOT NULL AUTO_INCREMENT,
  issue_id     BIGINT       NOT NULL,
  name         VARCHAR(100) NOT NULL,
  planned_date DATE         NULL,
  done_at      DATETIME     NULL,
  note         TEXT,
  created_by   BIGINT       NOT NULL,
  created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY (issue_id, planned_date)
);

-- 6. 节点模板（按验证方式预置，管理人员可维护）
CREATE TABLE milestone_template (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  project_id  BIGINT       NOT NULL,
  verify_mode VARCHAR(16)  NOT NULL,
  name        VARCHAR(100) NOT NULL,
  revision INT NOT NULL DEFAULT 0,
  seq         INT          NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY (project_id, verify_mode, name)
);

-- 7. 延期申请
CREATE TABLE issue_delay_request (
  id              BIGINT       NOT NULL AUTO_INCREMENT,
  issue_id        BIGINT       NOT NULL,
  project_id      BIGINT       NOT NULL,
  requester       BIGINT       NOT NULL,
  original_due    DATETIME     NOT NULL,
  requested_due   DATETIME     NOT NULL,
  reason          TEXT         NOT NULL,
  state           VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING|APPROVED|REJECTED',
  reviewer        BIGINT       NULL,
  reviewed_at     DATETIME     NULL,
  review_note     VARCHAR(500) NULL,
  delay_count_at  INT          NOT NULL DEFAULT 0 COMMENT '申请时已延期次数',
  created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY (project_id, state),
  KEY (issue_id)
);

-- 8. 任务历史延期次数（供"曾延期 N 次"显示）
ALTER TABLE issue ADD delay_count INT NOT NULL DEFAULT 0;

INSERT INTO milestone_template(project_id,verify_mode,name,seq) SELECT id,'CASE_RUN','方案完成',0 FROM project;
INSERT INTO milestone_template(project_id,verify_mode,name,seq) SELECT id,'CASE_RUN','编码完成',1 FROM project;
INSERT INTO milestone_template(project_id,verify_mode,name,seq) SELECT id,'CASE_RUN','自测完成',2 FROM project;
INSERT INTO milestone_template(project_id,verify_mode,name,seq) SELECT id,'REVIEW','初稿完成',3 FROM project;
INSERT INTO milestone_template(project_id,verify_mode,name,seq) SELECT id,'REVIEW','评审通过',4 FROM project;
INSERT INTO milestone_template(project_id,verify_mode,name,seq) SELECT id,'CONFIRM','操作完成',5 FROM project;
