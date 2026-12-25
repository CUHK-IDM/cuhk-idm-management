CREATE TABLE milestone_attachment (
  id BIGINT PRIMARY KEY,
  story_id BIGINT NOT NULL,
  name VARCHAR(180) NOT NULL,
  mime VARCHAR(64) NOT NULL,
  content MEDIUMBLOB NOT NULL,
  uploaded_by BIGINT NOT NULL,
  FOREIGN KEY (story_id) REFERENCES milestone_story(id) ON DELETE CASCADE
);
