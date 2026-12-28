#!/usr/bin/env bash
# Run after production builds, from a clean checkout. Never copy local config.
set -euo pipefail
cd "$(dirname "$0")/../.."
umask 077
sha=$(git rev-parse --verify HEAD)
git diff --quiet HEAD -- || { echo "存在未提交的改动，请先核对发布版本。" >&2; exit 1; }
jar=gogoscrum-rest-service/target/gogoscrum-2.1.0-SNAPSHOT.jar
test -s "$jar"
test -s gogoscrum-web-client/dist/index.html
test -s gogoscrum-web-admin/dist/index.html
listing=$(unzip -Z1 "$jar")
grep -q '^BOOT-INF/classes/application-docker.properties$' <<< "$listing"
if grep -q '^BOOT-INF/classes/application-dev.properties$' <<< "$listing"; then
  echo "检测到本地开发配置，请使用 clean verify -Pdocker 重新构建。" >&2
  exit 1
fi
dest="$PWD/.local/edge/$sha"
mkdir -p "$dest"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/web/admin"
cp "$jar" "$tmp/app.jar"
cp -R gogoscrum-web-client/dist/. "$tmp/web/"
cp -R gogoscrum-web-admin/dist/. "$tmp/web/admin/"
# Keep original files for identity requests. OpenResty negotiates the compressed
# representation and sends Vary: Accept-Encoding for both.
find "$tmp/web/assets" "$tmp/web/admin/assets" -type f \
  \( -name '*.css' -o -name '*.js' -o -name '*.svg' \) -size +1k -exec gzip -9 -n -k {} +
find "$tmp/web" -name .DS_Store -delete
if find "$tmp/web" \( -type l -o -name '.env*' -o -name '*.key' -o -name '*.pem' -o -name '*.map' \) -print | grep .; then
  echo "静态资源含非预期文件，发布已停止。" >&2
  exit 1
fi
printf '%s\n' "$sha" > "$tmp/REVISION"
COPYFILE_DISABLE=1 tar -czf "$dest/artifacts.tgz" -C "$tmp" app.jar web REVISION
(cd "$dest" && shasum -a 256 artifacts.tgz > artifacts.sha256)
echo "$dest"
