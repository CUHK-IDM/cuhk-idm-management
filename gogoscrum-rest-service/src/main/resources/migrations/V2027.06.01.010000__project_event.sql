-- V3.1：项目推进事件节点（会议、评审、里程碑等），显示在甘特图顶部
CREATE TABLE project_event (
  id          BIGINT       NOT NULL PRIMARY KEY,
  project_id  BIGINT       NOT NULL,
  sprint_id   BIGINT       NULL COMMENT '关联迭代（可选）',
  name        VARCHAR(100) NOT NULL,
  event_type  VARCHAR(16)  NOT NULL DEFAULT 'MEETING'
                COMMENT 'MEETING | REVIEW | MILESTONE | RELEASE | OTHER',
  planned_date DATE        NOT NULL,
  done_at     DATETIME     NULL,
  created_by  BIGINT       NOT NULL,
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY ix_pe_project (project_id, planned_date)
);
