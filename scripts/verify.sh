#!/usr/bin/env bash
source "$(dirname "$0")/env.sh"
for f in scripts/*.sh deploy/*.sh *.command; do bash -n "$f"; done
mvn -B -ntp -f gsf-core-service/pom.xml install -Dmaven.test.skip=false > "$D/logs/check-core.log"
mvn -B -ntp -f gogoscrum-rest-service/pom.xml verify -Pdev -Dmaven.test.skip=false > "$D/logs/check-api.log"
npm test
for ui in client admin; do
  npm run build --prefix "gogoscrum-web-$ui" -- --mode docker > "$D/logs/check-$ui.log" 2>&1 || { tail -20 "$D/logs/check-$ui.log"; exit 1; }
done
BROWSER_TEST="${BROWSER_TEST:-1}" bash scripts/test-fresh.sh
echo '构建与隔离环境回归通过。'
