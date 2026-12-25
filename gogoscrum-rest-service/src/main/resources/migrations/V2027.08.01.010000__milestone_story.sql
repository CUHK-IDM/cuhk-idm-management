ALTER TABLE sprint ADD planned_end_date DATETIME NULL, ADD closed_at DATETIME NULL;
CREATE TABLE milestone_story (
  id BIGINT PRIMARY KEY,
  project_id BIGINT NOT NULL,
  sprint_id BIGINT UNSIGNED UNIQUE,
  event_id BIGINT UNIQUE,
  summary VARCHAR(800) NOT NULL DEFAULT '',
  demo_url VARCHAR(1024) NOT NULL DEFAULT '',
  revision INT NOT NULL DEFAULT 0,
  updated_by BIGINT NOT NULL,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  INDEX ix_story_project(project_id),
  FOREIGN KEY (sprint_id) REFERENCES sprint(id) ON DELETE CASCADE,
  FOREIGN KEY (event_id) REFERENCES project_event(id) ON DELETE CASCADE
);
CREATE TABLE milestone_photo (
  id BIGINT PRIMARY KEY,
  story_id BIGINT NOT NULL,
  mime VARCHAR(20) NOT NULL,
  content MEDIUMBLOB NOT NULL,
  uploaded_by BIGINT NOT NULL,
  FOREIGN KEY (story_id) REFERENCES milestone_story(id) ON DELETE CASCADE
);
