-- Keep session import receipts with their event, separate from personal API tokens.
ALTER TABLE project_event
  ADD COLUMN import_request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
  ADD COLUMN import_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
  ADD UNIQUE KEY uq_meeting_import (project_id, created_by, import_request_id);
