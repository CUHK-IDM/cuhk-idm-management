ALTER TABLE project
  ADD COLUMN testing_enabled TINYINT(1) NOT NULL DEFAULT 0,
  ADD COLUMN member_api_enabled TINYINT(1) NOT NULL DEFAULT 0;

-- Keep historical rounds and cases. Never turn unfinished work into completed work.
UPDATE issue i
JOIN issue_group g ON g.id=i.issue_group_id AND g.project_id=i.project_id
JOIN issue_group dev ON dev.project_id=i.project_id AND dev.stage='DEV'
SET i.issue_group_id=IF(g.stage='TEST',dev.id,i.issue_group_id),
    i.sub_status=IF(g.stage='TEST',NULL,i.sub_status),
    i.stage_since=IF(g.stage='TEST',NOW(),i.stage_since),
    i.tester_id=NULL, i.revision=i.revision+1
WHERE i.type<>'REQUIREMENT' AND g.stage<>'DONE' AND (g.stage='TEST' OR i.tester_id IS NOT NULL);
