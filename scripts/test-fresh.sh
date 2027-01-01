#!/usr/bin/env bash
source "$(dirname "$0")/env.sh"
bash scripts/db.sh
tmp=$(mktemp -d "$D/isolated.XXXXXX")
mkdir -p "$tmp/.local" "$tmp/files"
dbName="delivery_test_$(date +%Y%m%d%H%M%S)"
printf '[client]\nuser=root\npassword=%s\nsocket=%s\n' "$ROOTPASS" "$D/m.sock" > "$tmp/root.cnf"
root_sql(){ mysql --defaults-file="$tmp/root.cnf" "$@"; }
root_sql -e "CREATE DATABASE $dbName CHARACTER SET utf8mb4; GRANT ALL ON $dbName.* TO 'delivery'@'127.0.0.1'"
export SPRING_DATASOURCE_URL="jdbc:mysql://127.0.0.1:13306/$dbName?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF8" LFS_BASE_DIR="$tmp/files"
export BOOTSTRAP_PASSWORD=$(openssl rand -hex 18) SERVER_PORT=18090 SPRING_SESSION_REDIS_NAMESPACE="$dbName" DELIVERY_FIXTURE=isolated
export DELIVERY_HOST=http://127.0.0.1:18090
cd "$tmp"
java -Xmx640m -jar "$ROOT/gogoscrum-rest-service/target/gogoscrum-2.1.0-SNAPSHOT.jar" > server.log 2>&1 &
pid=$!
fronts=()
finish(){
  for child in "${fronts[@]:-}"; do
    if [[ -n "$child" ]]; then kill "$child" 2>/dev/null || true; wait "$child" || true; fi
  done
  kill "$pid" 2>/dev/null || true
  wait "$pid" || true
  if [[ $dbName =~ ^delivery_test_[0-9]+$ ]]; then
    root_sql -e "REVOKE ALL ON $dbName.* FROM 'delivery'@'127.0.0.1'; DROP DATABASE $dbName"
  fi
  rm -f "$tmp/root.cnf" "$tmp/.local/accounts.json"
}
trap finish EXIT
for step in {1..75}; do
  kill -0 "$pid" || { tail -25 server.log; exit 1; }
  if curl -fsS "$DELIVERY_HOST/health" >/dev/null 2>&1; then break; fi
  sleep 1
done
curl -fsS "$DELIVERY_HOST/health" >/dev/null
kill -0 "$pid"
for test in ${INTEGRATION_TESTS:-fixtures/seed integration/flow integration/general-task integration/team integration/permissions integration/release integration/milestones integration/resources integration/developer integration/bailian integration/workflow integration/technology integration/events}; do node "$ROOT/tests/$test.mjs"; done

if [[ ${BROWSER_TEST:-0} == 1 ]]; then
  # Vite receives no independent database credentials.
  for ui in client admin; do
    port=18083
    [[ $ui == client ]] || port=18084
    (
      cd "$ROOT/gogoscrum-web-$ui"
      unset BOOTSTRAP_PASSWORD SPRING_DATASOURCE_PASSWORD SECURITY_CONFIG_REMEMBERMEKEY
      export LOCAL_API_PORT=18090
      exec node node_modules/vite/bin/vite.js --port "$port" --strictPort
    ) > "$tmp/$ui.log" 2>&1 &
    fronts+=("$!")
    waiturl "http://127.0.0.1:$port/"
    kill -0 "$!"
  done
  for test in first-login login-timeout login-entry smoke v3 task-timeline general-task sync permissions discussions project-cases knowledge resources work-setup developer workflow technology events; do node "$ROOT/tests/e2e/$test.mjs"; done
  if [[ -z "${INTEGRATION_TESTS:-}" || " $INTEGRATION_TESTS " == *" integration/bailian "* ]]; then
    node "$ROOT/tests/e2e/bailian.mjs"
  fi
fi
