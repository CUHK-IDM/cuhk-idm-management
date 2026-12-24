-- The original MySQL schema restricts project_member.role to three values.
ALTER TABLE project_member MODIFY COLUMN role ENUM('OWNER','DEVELOPER','GUEST','MANAGER') NOT NULL DEFAULT 'GUEST' COMMENT 'Member role';
