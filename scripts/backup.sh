#!/usr/bin/env bash
source "$(dirname "$0")/env.sh"
key="${BACKUP_KEY_FILE:-$D/backup.key}"
if [[ ! -e "$key" ]]; then openssl rand 32 > "$key"; fi
tmp=$(mktemp -d "$D/backup.XXXXXX")
trap 'rm -rf "$tmp"' EXIT
dir="${BACKUP_DIR:-$D/backups}"
mkdir -p "$dir"
mysqldump --defaults-file="$D/mysql.cnf" --single-transaction --no-tablespaces --set-gtid-purged=OFF --hex-blob delivery > "$tmp/db.sql"
tar -czf "$tmp/export.tgz" -C "$tmp" db.sql -C "$D" files
dest="$dir/delivery-$(date +%Y%m%d-%H%M%S).aes"
node scripts/archive.mjs encrypt "$key" "$tmp/export.tgz" "$tmp/encrypted"
mv "$tmp/encrypted" "$dest"
python3 scripts/retention.py "$dir"
echo "$dest"
