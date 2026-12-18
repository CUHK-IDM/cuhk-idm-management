#!/usr/bin/env bash
source "$(dirname "$0")/env.sh"
archive="${1:?用法: scripts/restore.sh <备份.aes>}"
key="${BACKUP_KEY_FILE:-$D/backup.key}"
test -s "$archive" && test -s "$key"
tmp=$(mktemp -d "$D/restore.XXXXXX")
trap 'rm -rf "$tmp"' EXIT
node scripts/archive.mjs decrypt "$key" "$archive" "$tmp/export.tgz"
tar -xzf "$tmp/export.tgz" -C "$tmp"
dbName="delivery_restore_$(date +%Y%m%d%H%M%S)"
printf '[client]\nuser=root\npassword=%s\nsocket=%s\n' "$ROOTPASS" "$D/m.sock" > "$tmp/root.cnf"
root_sql(){ mysql --defaults-file="$tmp/root.cnf" "$@"; }
root_sql -e "CREATE DATABASE $dbName CHARACTER SET utf8mb4"
root_sql "$dbName" < "$tmp/db.sql"
root_sql "$dbName" -e "SELECT (SELECT COUNT(*) FROM user) users,(SELECT COUNT(*) FROM issue) issues,(SELECT COUNT(*) FROM project_release) releases,(SELECT COUNT(*) FROM doc) docs"
mv "$tmp/files" "$D/$dbName-files"
echo "已恢复至独立库 ${dbName}，附件位于 $D/$dbName-files。原库未改动。"
