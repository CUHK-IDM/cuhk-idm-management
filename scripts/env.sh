#!/usr/bin/env bash
set -euo pipefail
umask 077
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
export PATH="/opt/homebrew/opt/mysql@8.4/bin:/opt/homebrew/bin:/usr/local/bin:$PATH"
D="${LOCAL_RUNTIME_DIR:-$ROOT/.local}"
mkdir -p "$D"/{tools,logs,files,redis,backups}
chmod 700 "$D"
for j in "$D"/tools/*/Contents/Home; do
  if [[ -x "$j/bin/java" ]]; then export JAVA_HOME="$j"; export PATH="$j/bin:$PATH"; fi
done
export PATH="$D/tools/apache-maven-3.9.11/bin:$PATH"
if [[ ! -f "$D/settings" ]]; then
  printf 'DBPASS=%s\nROOTPASS=%s\nSECURITY_CONFIG_REMEMBERMEKEY=%s\n' "$(openssl rand -hex 24)" "$(openssl rand -hex 24)" "$(openssl rand -hex 32)" > "$D/settings"
fi
source "$D/settings"
export SECURITY_CONFIG_REMEMBERMEKEY
export SERVER_ADDRESS=127.0.0.1 SERVER_PORT=18080 SPRING_DATA_REDIS_HOST=127.0.0.1 SPRING_DATA_REDIS_PORT=16379
export SPRING_DATASOURCE_URL='jdbc:mysql://127.0.0.1:13306/delivery?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF8&connectionTimeZone=Asia/Shanghai'
export SPRING_DATASOURCE_USERNAME=delivery SPRING_DATASOURCE_PASSWORD="$DBPASS" LFS_BASE_DIR="$D/files"
export SPRING_PROFILES_ACTIVE=dev
export TZ=Asia/Shanghai
db() { mysql --defaults-file="$D/mysql.cnf" --default-character-set=utf8mb4 "$@"; }
alive() { [[ -s "$D/$1.pid" ]] && kill -0 "$(cat "$D/$1.pid")" 2>/dev/null; }
launch() {
  local label="$1"; shift
  if ! alive "$label"; then
    python3 - "$D" "$label" "$@" <<'PYTHON'
import sys,subprocess,pathlib
d,label=pathlib.Path(sys.argv[1]),sys.argv[2]
with open(d/'logs'/(label+'.log'),'ab') as f:
 p=subprocess.Popen(sys.argv[3:],stdin=subprocess.DEVNULL,stdout=f,stderr=f,start_new_session=True)
 (d/(label+'.pid')).write_text(str(p.pid)+'\n')
PYTHON
  fi
}
waiturl() { for i in {1..90}; do if curl -fsS --max-time 3 "$1" >/dev/null 2>&1; then return 0; fi; sleep 1; done; echo "未能连接 $1，请检查 $D/logs"; return 1; }
