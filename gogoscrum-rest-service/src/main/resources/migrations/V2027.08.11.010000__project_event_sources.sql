-- A manual event has no import key. Deleting a node releases the key for an explicit re-import.
ALTER TABLE project_event
  ADD COLUMN source_key CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
  ADD UNIQUE KEY uq_project_event_source (project_id, source_key);
