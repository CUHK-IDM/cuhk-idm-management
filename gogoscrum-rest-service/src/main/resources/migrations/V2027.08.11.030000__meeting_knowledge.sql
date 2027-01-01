-- Existing events and files are preserved. Only an actual upload creates the archive.
ALTER TABLE project_event
  ADD COLUMN knowledge_folder_id BIGINT UNSIGNED NULL,
  ADD UNIQUE KEY uq_event_knowledge_folder (knowledge_folder_id);

ALTER TABLE file ADD COLUMN meeting_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL;
