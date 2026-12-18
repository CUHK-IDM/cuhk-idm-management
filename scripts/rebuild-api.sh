#!/usr/bin/env bash
source "$(dirname "$0")/env.sh"
mvn -B -ntp -f gogoscrum-rest-service/pom.xml verify -Dmaven.test.skip=false > "$D/logs/build.log" 2>&1 || { tail -32 "$D/logs/build.log"; exit 1; }
if alive api; then
  ps -p "$(cat "$D/api.pid")" -o command= | grep -q gogoscrum-2.1.0-SNAPSHOT.jar
  kill -TERM "$(cat "$D/api.pid")"
  for i in {1..25}; do alive api || break; sleep 1; done
fi
bash scripts/start-local.sh
