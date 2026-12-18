#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
umask 077
: "${BACKUP_DIR:?请指定独立备份目录}"
: "${BACKUP_KEY_FILE:?请指定备份密钥路径}"
mkdir -p "$BACKUP_DIR"
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysqldump -u delivery --single-transaction --no-tablespaces --set-gtid-purged=OFF --hex-blob delivery' > "$temp/db.sql"
docker compose cp api:/lfs "$temp/files"
tar -C "$temp" -czf "$temp/export.tgz" db.sql files
node ../scripts/archive.mjs encrypt "$BACKUP_KEY_FILE" "$temp/export.tgz" "$temp/out"
mv "$temp/out" "$BACKUP_DIR/delivery-$(date +%Y%m%d-%H%M%S).aes"
python3 ../scripts/retention.py "$BACKUP_DIR"
