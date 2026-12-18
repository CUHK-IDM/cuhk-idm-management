-- Keep external shares separate from uploaded files. Only link metadata is stored here.
CREATE TABLE knowledge_link (
    id BIGINT NOT NULL PRIMARY KEY,
    project_id BIGINT NOT NULL,
    name VARCHAR(128) NOT NULL,
    url VARCHAR(2048) NOT NULL,
    access_code VARCHAR(64),
    created_by BIGINT NOT NULL,
    updated_by BIGINT NOT NULL,
    updated_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    revision INT NOT NULL DEFAULT 0,
    INDEX ix_knowledge_link_project (project_id, updated_time, id)
);
