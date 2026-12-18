ALTER TABLE user ADD must_change_password BOOLEAN NOT NULL DEFAULT FALSE, ADD session_epoch INT NOT NULL DEFAULT 0;
UPDATE setting SET allow_signup=FALSE;
ALTER TABLE issue_group ADD stage VARCHAR(16);
UPDATE issue_group SET stage=CASE WHEN status='TO_DO' THEN 'TODO' WHEN status='DONE' THEN 'DONE'
  WHEN label LIKE '%评审%' OR LOWER(label) LIKE '%review%' THEN 'REVIEW'
  WHEN label LIKE '%测试%' OR label LIKE '%验收%' OR LOWER(label) LIKE '%test%' THEN 'TEST' ELSE 'DEV' END;
CREATE TABLE project_team(id BIGINT PRIMARY KEY AUTO_INCREMENT,project_id BIGINT NOT NULL,name VARCHAR(80) NOT NULL,UNIQUE(project_id,name));
CREATE TABLE project_team_member(team_id BIGINT NOT NULL,user_id BIGINT NOT NULL,is_main BOOLEAN NOT NULL DEFAULT FALSE, PRIMARY KEY(team_id,user_id), KEY(user_id));
CREATE TABLE project_member_duty(member_id BIGINT NOT NULL,duty VARCHAR(15) NOT NULL,PRIMARY KEY(member_id,duty));
ALTER TABLE issue ADD team_id BIGINT, ADD source VARCHAR(64), ADD severity VARCHAR(24), ADD revision INT NOT NULL DEFAULT 0,
 ADD criteria TEXT, ADD acceptor_id BIGINT, ADD reviewer_id BIGINT, ADD affected_version VARCHAR(80), ADD bug_details TEXT,
 ADD stage_since TIMESTAMP DEFAULT CURRENT_TIMESTAMP, ADD INDEX(project_id,team_id);
ALTER TABLE issue_filter ADD team_id BIGINT, ADD release_id BIGINT;
CREATE TABLE issue_delivery(issue_id BIGINT PRIMARY KEY,round_no INT NOT NULL DEFAULT 1,code_change BOOLEAN NOT NULL DEFAULT TRUE,
  self_test TEXT,artifact TEXT,checks_passed BOOLEAN,submitter BIGINT,build_no VARCHAR(150),submitted_at DATETIME);
CREATE TABLE issue_review(id BIGINT PRIMARY KEY AUTO_INCREMENT,issue_id BIGINT NOT NULL,round_no INT NOT NULL,actor BIGINT NOT NULL,passed BOOLEAN NOT NULL,note TEXT,created_at DATETIME DEFAULT CURRENT_TIMESTAMP,UNIQUE(issue_id,round_no));
CREATE TABLE issue_acceptance(id BIGINT PRIMARY KEY AUTO_INCREMENT,issue_id BIGINT NOT NULL,round_no INT NOT NULL,actor BIGINT NOT NULL,kind VARCHAR(16) NOT NULL,run_id BIGINT,passed BOOLEAN NOT NULL,note TEXT,created_at DATETIME DEFAULT CURRENT_TIMESTAMP,UNIQUE(issue_id,round_no,kind));
CREATE TABLE issue_stage_history(id BIGINT PRIMARY KEY AUTO_INCREMENT,issue_id BIGINT NOT NULL,actor BIGINT NOT NULL,old_stage VARCHAR(16),new_stage VARCHAR(16),note TEXT,created_at DATETIME DEFAULT CURRENT_TIMESTAMP,KEY(issue_id,created_at));
CREATE TABLE issue_blocker(id BIGINT PRIMARY KEY AUTO_INCREMENT,issue_id BIGINT NOT NULL,actor BIGINT NOT NULL,reason TEXT,helper_id BIGINT,until_at DATETIME,created_at DATETIME DEFAULT CURRENT_TIMESTAMP,closed_at DATETIME,KEY(issue_id,closed_at));
CREATE TABLE project_release(id BIGINT PRIMARY KEY AUTO_INCREMENT,project_id BIGINT NOT NULL,version_no VARCHAR(80) NOT NULL,name VARCHAR(255) NOT NULL,owner_id BIGINT NOT NULL,
  state VARCHAR(16) NOT NULL DEFAULT 'PLANNED',planned_at DATETIME,published_at DATETIME,build_no VARCHAR(150),notes TEXT,risks TEXT,rollback_plan TEXT,
  approved_by BIGINT,snapshot JSON,revision INT NOT NULL DEFAULT 0,UNIQUE(project_id,version_no));
CREATE TABLE release_issue(release_id BIGINT NOT NULL,issue_id BIGINT NOT NULL,PRIMARY KEY(release_id,issue_id),KEY(issue_id));
CREATE TABLE release_test_report(release_id BIGINT NOT NULL,report_id BIGINT NOT NULL,PRIMARY KEY(release_id,report_id));
CREATE TABLE release_check(id BIGINT PRIMARY KEY AUTO_INCREMENT,release_id BIGINT NOT NULL,actor BIGINT NOT NULL,details JSON,created_at DATETIME DEFAULT CURRENT_TIMESTAMP,KEY(release_id));
CREATE TABLE release_event(id BIGINT PRIMARY KEY AUTO_INCREMENT,release_id BIGINT NOT NULL,actor BIGINT NOT NULL,action VARCHAR(32) NOT NULL,note TEXT,created_at DATETIME DEFAULT CURRENT_TIMESTAMP,KEY(release_id));
ALTER TABLE test_case ADD core_case BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE test_plan ADD sprint_id BIGINT, ADD release_id BIGINT;
CREATE TABLE doc_category(id BIGINT PRIMARY KEY AUTO_INCREMENT,project_id BIGINT NOT NULL,name VARCHAR(80) NOT NULL,UNIQUE(project_id,name));
ALTER TABLE doc ADD category_id BIGINT, ADD revision INT NOT NULL DEFAULT 0;
CREATE TABLE operation_log(id BIGINT PRIMARY KEY AUTO_INCREMENT,actor BIGINT,action VARCHAR(64),target_id BIGINT,created_at DATETIME DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE delivery_upload(full_path VARCHAR(512) PRIMARY KEY,user_id BIGINT NOT NULL, project_id BIGINT,created_at DATETIME DEFAULT CURRENT_TIMESTAMP);
