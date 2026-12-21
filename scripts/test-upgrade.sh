#!/usr/bin/env bash
source "$(dirname "$0")/env.sh"
archive="${1:?请指定加密备份}"
test -s "$archive"
bash scripts/db.sh
tmp=$(mktemp -d "$D/upgrade.XXXXXX")
mkdir -p "$tmp/.local" "$tmp/files"
dbName="delivery_test_$(date +%Y%m%d%H%M%S)"
printf '[client]\nuser=root\npassword=%s\nsocket=%s\n' "$ROOTPASS" "$D/m.sock" > "$tmp/root.cnf"
root_sql(){ mysql --defaults-file="$tmp/root.cnf" "$@"; }
root_sql -e "CREATE DATABASE $dbName CHARACTER SET utf8mb4; GRANT ALL ON $dbName.* TO 'delivery'@'127.0.0.1'"
export SPRING_DATASOURCE_URL="jdbc:mysql://127.0.0.1:13306/$dbName?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF8" LFS_BASE_DIR="$tmp/files"
export BOOTSTRAP_PASSWORD=$(openssl rand -hex 18) SERVER_PORT=18091 SPRING_SESSION_REDIS_NAMESPACE="$dbName" DELIVERY_FIXTURE=isolated
export DELIVERY_HOST=http://127.0.0.1:18091
pid=""
finish(){
  if [[ -n "$pid" ]]; then kill "$pid" 2>/dev/null || true; wait "$pid" || true; fi
  if [[ $dbName =~ ^delivery_test_[0-9]+$ ]]; then
    root_sql -e "REVOKE ALL ON $dbName.* FROM 'delivery'@'127.0.0.1'; DROP DATABASE $dbName"
  fi
  rm -f "$tmp/root.cnf" "$tmp/export.tgz" "$tmp/db.sql" "$tmp/before.txt" "$tmp/after.txt"
  rm -rf "$tmp/files"
}
trap finish EXIT
node scripts/archive.mjs decrypt "${BACKUP_KEY_FILE:-$D/backup.key}" "$archive" "$tmp/export.tgz"
tar -xzf "$tmp/export.tgz" -C "$tmp"
root_sql "$dbName" < "$tmp/db.sql"
cd "$tmp"
signature(){ root_sql -N "$dbName" -e "SELECT id,code,type FROM issue ORDER BY id; SELECT id FROM doc ORDER BY id; SELECT id,full_path FROM file WHERE folder=0 ORDER BY id; SELECT * FROM issue_review ORDER BY id; SELECT * FROM issue_acceptance ORDER BY id; SELECT id,SHA2(snapshot,256) FROM project_release ORDER BY id; SELECT * FROM issue_link ORDER BY issue_id,linked_issue_id; SELECT id FROM user ORDER BY id; SELECT id FROM project_member ORDER BY id;"; }
signature > before.txt
java -Xmx640m -jar "$ROOT/gogoscrum-rest-service/target/gogoscrum-2.1.0-SNAPSHOT.jar" > server.log 2>&1 &
pid=$!
for step in {1..75}; do
  kill -0 "$pid" || { tail -25 server.log; exit 1; }
  if curl -fsS "$DELIVERY_HOST/health" >/dev/null 2>&1; then break; fi
  sleep 1
done
curl -fsS "$DELIVERY_HOST/health" >/dev/null
kill -0 "$pid"

signature > after.txt
test "$(root_sql "$dbName" -Nse "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='project_member' AND column_name='role' AND column_type LIKE '%MANAGER%'")" = 1
test "$(root_sql "$dbName" -Nse "SELECT COUNT(*) FROM project WHERE tiered_permission<>0 OR permission_revision<>0")" = 0
test "$(root_sql "$dbName" -Nse "SELECT COUNT(*) FROM issue_group WHERE (stage='TODO' AND label<>'未开始') OR (stage='DEV' AND label<>'进行中')")" = 0
test "$(root_sql "$dbName" -Nse "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='test_run' AND column_name IN ('issue_id','issue_round')")" = 2
cmp before.txt after.txt
root_sql "$dbName" -e "SELECT i.type,g.stage,COUNT(*) n FROM issue i JOIN issue_group g ON g.id=i.issue_group_id WHERE i.type<>'REQUIREMENT' GROUP BY i.type,g.stage;SELECT requirement_status,COUNT(*) n FROM issue WHERE type='REQUIREMENT' GROUP BY requirement_status;SELECT COUNT(*) directories FROM doc_category WHERE folder_id IS NOT NULL; SELECT COUNT(*) releases_with_snapshot FROM project_release WHERE snapshot IS NOT NULL;"
test "$(root_sql "$dbName" -Nse "SELECT COUNT(*) FROM issue_group WHERE stage='REVIEW'")" = 0
test "$(root_sql "$dbName" -Nse "SELECT COUNT(*) FROM doc d WHERE category_id IS NOT NULL AND folder_id IS NULL")" = 0
test "$(root_sql "$dbName" -Nse "SELECT COUNT(*) FROM issue i LEFT JOIN issue_group g ON i.issue_group_id=g.id WHERE g.id IS NULL OR i.project_id<>g.project_id")" = 0
test "$(root_sql "$dbName" -Nse "SELECT COUNT(*) FROM sprint s WHERE s.total_issue_count<>(SELECT COUNT(*) FROM issue i WHERE i.sprint_id=s.id AND i.type<>'REQUIREMENT')")" = 0
test "$(root_sql "$dbName" -Nse "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='knowledge_link'")" = 1
echo 'Verified migration: IDs, links, docs, files, reviews, acceptances and release snapshot digests'
