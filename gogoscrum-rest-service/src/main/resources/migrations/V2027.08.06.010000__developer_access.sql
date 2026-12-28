CREATE TABLE personal_access_token (
 id BIGINT PRIMARY KEY, user_id BIGINT NOT NULL, session_epoch INT NOT NULL,
 name VARCHAR(80) NOT NULL, prefix VARCHAR(12) NOT NULL, digest CHAR(64) CHARACTER SET ascii NOT NULL UNIQUE,
 project_ids TEXT NOT NULL, scopes VARCHAR(255) NOT NULL,
 expires_ms BIGINT NOT NULL, revoked BOOLEAN NOT NULL DEFAULT FALSE, last_used_ms BIGINT,
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 KEY owner_tokens(user_id,created_at)
);

CREATE TABLE developer_receipt (
 user_id BIGINT NOT NULL, project_id BIGINT NOT NULL, request_id CHAR(36) NOT NULL,
 token_id BIGINT NOT NULL, issue_id BIGINT NOT NULL, operation VARCHAR(32) NOT NULL,
 digest CHAR(64) NOT NULL, response MEDIUMTEXT,
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 PRIMARY KEY(user_id,project_id,request_id), KEY receipt_age(created_at)
);

CREATE TABLE developer_attachment (
 id BIGINT PRIMARY KEY, user_id BIGINT NOT NULL, project_id BIGINT NOT NULL,
 issue_id BIGINT NOT NULL, name VARCHAR(128) NOT NULL, expires_ms BIGINT NOT NULL,
 payload LONGBLOB NOT NULL, KEY attachment_expiry(expires_ms)
);
