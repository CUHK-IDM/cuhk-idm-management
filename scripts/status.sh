#!/usr/bin/env bash
source "$(dirname "$0")/env.sh"
out=0
probe() {
  local label="$1"
  shift
  if "$@" >/dev/null 2>&1; then
    echo "✓ $label"
  else
    echo "✗ $label"
    out=1
  fi
}
probe 'MySQL 13306' db delivery -Nse 'SELECT 1'
probe 'Redis 16379' redis-cli -p 16379 ping
probe 'API 18080' curl --max-time 5 -fsS http://127.0.0.1:18080/health
probe '成员端及代理 18081' curl --max-time 5 -fsS http://127.0.0.1:18081/api/health
probe '管理端及代理 18082' curl --max-time 5 -fsS http://127.0.0.1:18082/api/health
exit "$out"
