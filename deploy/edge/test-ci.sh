#!/usr/bin/env bash
# Run only against the disposable service containers in management-ci.yml.
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && ${RUNNER_ENVIRONMENT:-} == github-hosted ]]
root=$(cd "$(dirname "$0")/../.." && pwd)
umask 077
work=$(mktemp -d "$RUNNER_TEMP/management.XXXXXXXX")
cd "$work"
mkdir .local files
export SPRING_PROFILES_ACTIVE=docker SERVER_ADDRESS=127.0.0.1 SERVER_PORT=18090
export SPRING_DATASOURCE_URL='jdbc:mysql://127.0.0.1:13306/delivery_ci?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF8&connectionTimeZone=Asia/Shanghai'
export SPRING_DATASOURCE_USERNAME=delivery SPRING_DATASOURCE_PASSWORD=ci-only
export SPRING_DATA_REDIS_HOST=127.0.0.1 SPRING_DATA_REDIS_PORT=16379
export LFS_BASE_DIR="$work/files" DELIVERY_HOST=http://127.0.0.1:18090 DELIVERY_FIXTURE=isolated
BOOTSTRAP_PASSWORD=$(openssl rand -hex 18)
SECURITY_CONFIG_REMEMBERMEKEY=$(openssl rand -hex 32)
export BOOTSTRAP_PASSWORD SECURITY_CONFIG_REMEMBERMEKEY
echo "::add-mask::$BOOTSTRAP_PASSWORD"
echo "::add-mask::$SECURITY_CONFIG_REMEMBERMEKEY"
java -Xmx640m -jar "$root/gogoscrum-rest-service/target/gogoscrum-2.1.0-SNAPSHOT.jar" >server.log 2>&1 &
pid=$!
finish() {
  kill "$pid" 2>/dev/null || true
  wait "$pid" || true
  rm -f .local/accounts.json
}
trap finish EXIT
for step in {1..90}; do
  kill -0 "$pid" 2>/dev/null || break
  if curl -fsS --max-time 3 "$DELIVERY_HOST/health" >/dev/null 2>&1; then break; fi
  sleep 1
done
if ! kill -0 "$pid" || ! curl -fsS --max-time 5 "$DELIVERY_HOST/health" >/dev/null; then
  tail -40 server.log
  exit 1
fi
# The original main snapshot predates the V3 permissions and release suites.
tests=(fixtures/seed integration/flow)
if [[ -f "$root/tests/integration/general-task.mjs" ]]; then tests+=(integration/general-task); fi
tests+=(integration/team)
if [[ -d "$root/gogoscrum-web-client/src/v3" || -f "$root/tests/integration/permissions.mjs" || -f "$root/tests/integration/release.mjs" ]]; then
  tests+=(integration/permissions integration/release)
  if [[ -f "$root/tests/integration/milestones.mjs" ]]; then tests+=(integration/milestones); fi
  if [[ -f "$root/tests/integration/resources.mjs" ]]; then tests+=(integration/resources); fi
  if [[ -f "$root/tests/integration/developer.mjs" ]]; then tests+=(integration/developer); fi
  if [[ -f "$root/tests/integration/bailian.mjs" ]]; then tests+=(integration/bailian); fi
fi
if [[ -f "$root/tests/integration/workflow.mjs" ]]; then tests+=(integration/workflow); fi
if [[ -f "$root/tests/integration/technology.mjs" ]]; then tests+=(integration/technology); fi
if [[ -f "$root/tests/integration/events.mjs" ]]; then tests+=(integration/events); fi
for test in "${tests[@]}"; do
  node "$root/tests/$test.mjs"
done
