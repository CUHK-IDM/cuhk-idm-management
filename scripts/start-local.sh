#!/usr/bin/env bash
source "$(dirname "$0")/env.sh"
[[ -f "$ROOT/gogoscrum-rest-service/target/gogoscrum-2.1.0-SNAPSHOT.jar" && -d node_modules && -e gogoscrum-web-client/node_modules/vite/bin/vite.js && -e gogoscrum-web-admin/node_modules/vite/bin/vite.js ]] || bash scripts/setup-local.sh
bash scripts/db.sh
if [[ $(db delivery -Nse "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='delivery' AND table_name='user'") == 0 ]]; then
  if [[ ! -f "$D/initial-password" ]]; then openssl rand -hex 14 > "$D/initial-password"; fi
  export BOOTSTRAP_PASSWORD="$(cat "$D/initial-password")"
fi
cd "$D"
# Keep the running JVM independent of subsequent Maven builds.
if ! alive api; then
  cp "$ROOT/gogoscrum-rest-service/target/gogoscrum-2.1.0-SNAPSHOT.jar" "$D/gogoscrum-2.1.0-SNAPSHOT.jar"
  launch api java -Xmx768m -jar "$D/gogoscrum-2.1.0-SNAPSHOT.jar"
fi
waiturl http://127.0.0.1:18080/health
unset BOOTSTRAP_PASSWORD SPRING_DATASOURCE_PASSWORD SECURITY_CONFIG_REMEMBERMEKEY LOCAL_API_PORT
for dir in client admin; do
 cd "$ROOT/gogoscrum-web-$dir"
 launch "$dir" node node_modules/vite/bin/vite.js
done
waiturl http://127.0.0.1:18081/login
waiturl http://127.0.0.1:18082/admin/
echo "成员端 http://127.0.0.1:18081/login   管理端 http://127.0.0.1:18082/admin/"
[[ ! -f "$D/initial-password" ]] || echo "管理员 deliveryadmin 的初始密码在 $D/initial-password，首次修改后请删除此文件。"
