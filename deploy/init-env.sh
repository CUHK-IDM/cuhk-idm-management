#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
umask 077
set -C
{ echo "BIND_IP=127.0.0.1"; for key in MYSQL_ROOT_PASSWORD MYSQL_PASSWORD REMEMBER_KEY BOOTSTRAP_PASSWORD; do echo "$key=$(openssl rand -hex 24)"; done; } > .env
mkdir -p certs
echo '密钥保存在 deploy/.env。请补齐 TLS 证书，并在首次改密后清空 BOOTSTRAP_PASSWORD。'
