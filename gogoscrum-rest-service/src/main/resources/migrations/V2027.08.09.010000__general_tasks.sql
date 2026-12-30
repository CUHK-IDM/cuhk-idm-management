-- Historic internal work may already have cases and test rounds. Keep its original workflow.
ALTER TABLE issue ADD COLUMN task_mode VARCHAR(16) NOT NULL DEFAULT 'DEVELOPMENT';
