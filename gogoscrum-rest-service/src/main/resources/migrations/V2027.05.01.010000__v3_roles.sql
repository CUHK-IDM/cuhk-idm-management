-- V3：项目成员多角色。project_member.role 保留，供旧代码路径和"正式成员 / 访客"判断使用。
CREATE TABLE project_member_role (
  member_id BIGINT NOT NULL COMMENT 'project_member.id',
  role VARCHAR(16) NOT NULL COMMENT 'PM | PRODUCT | LEAD | DEV | TEST | GUEST',
  PRIMARY KEY (member_id, role)
);

INSERT INTO project_member_role(member_id, role)
SELECT id, CASE role WHEN 'OWNER' THEN 'PM' WHEN 'MANAGER' THEN 'LEAD' WHEN 'GUEST' THEN 'GUEST' ELSE 'DEV' END
FROM project_member;

-- 旧职责：QA 视为测试，PRODUCT 视为产品经理（仅对正式成员）
INSERT IGNORE INTO project_member_role(member_id, role)
SELECT d.member_id, 'TEST' FROM project_member_duty d JOIN project_member m ON m.id = d.member_id
WHERE d.duty = 'QA' AND m.role <> 'GUEST';
INSERT IGNORE INTO project_member_role(member_id, role)
SELECT d.member_id, 'PRODUCT' FROM project_member_duty d JOIN project_member m ON m.id = d.member_id
WHERE d.duty = 'PRODUCT' AND m.role <> 'GUEST';

-- 组长统一写回 DEVELOPER，管理范围由 project_member_role + project_member_scope 表达
UPDATE project_member SET role = 'DEVELOPER' WHERE role = 'MANAGER';

ALTER TABLE project
  ADD due_soon_days INT NOT NULL DEFAULT 2 COMMENT '即将到期提醒天数',
  ADD stale_days INT NOT NULL DEFAULT 3 COMMENT '执行中多少个工作日无进展视为停滞';
