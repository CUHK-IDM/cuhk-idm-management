-- V3：站内通知
CREATE TABLE notification (
  id BIGINT NOT NULL PRIMARY KEY,
  project_id BIGINT NOT NULL,
  recipient_id BIGINT NOT NULL,
  event_code VARCHAR(8) NOT NULL,
  target_type VARCHAR(16) NOT NULL COMMENT 'REQUIREMENT | ISSUE',
  target_id BIGINT NOT NULL,
  title VARCHAR(200) NOT NULL,
  body VARCHAR(1000) NULL,
  actor_id BIGINT NULL,
  day_key DATE NULL COMMENT '定时提醒去重：同一目标同一事件每天一条',
  read_at DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY ix_notice_recipient (recipient_id, read_at, created_at),
  KEY ix_notice_target (project_id, target_type, target_id),
  UNIQUE KEY uq_notice_daily (recipient_id, event_code, target_id, day_key)
);
