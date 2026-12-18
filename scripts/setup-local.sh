#!/usr/bin/env bash
source "$(dirname "$0")/env.sh"
for executable in node npm tar curl mysql mysqld redis-server redis-cli mysqldump shasum python3; do
 command -v "$executable" >/dev/null || { echo "需要先安装 $executable，详见 docs/本地运行手册.md"; exit 1; }
done
fetch_tool(){
 local url="$1" sha="$2" file="$D/tools/$3"
 curl --fail --retry 3 --location --continue-at - "$url" -o "$file"
 echo "$sha  $file" | shasum -a 256 -c -
 tar -xzf "$file" -C "$D/tools"
}
if ! java -version 2>&1 | grep -E 'version "21\.' >/dev/null; then
 [[ "$(uname -sm)" == 'Darwin arm64' ]] || { echo "请配置 JDK 21"; exit 1; }
 fetch_tool 'https://corretto.aws/downloads/resources/21.0.13.1.2/amazon-corretto-21.0.13.1.2-macosx-aarch64.tar.gz' 3e566c5b2760dc4f2199ac68b09a1b7c5381f228a336f3514a1aad4c113d474a corretto-21.tgz
fi
if [[ ! -x "$D/tools/apache-maven-3.9.11/bin/mvn" ]]; then
 fetch_tool 'https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.11/apache-maven-3.9.11-bin.tar.gz' 4b7195b6a4f5c81af4c0212677a32ee8143643401bc6e1e8412e6b06ea82beac maven.tgz
fi
source scripts/env.sh
cp -n gogoscrum-rest-service/src/main/resources/{dist.application-dev.properties,application-dev.properties} || true
mvn -ntp -B -f gsf-core-service/pom.xml clean install -Dmaven.test.skip=false
mvn -ntp -B -f gogoscrum-rest-service/pom.xml clean verify -Pdev -Dmaven.test.skip=false
for dir in . gogoscrum-web-client gogoscrum-web-admin; do
 npm ci --prefix "$dir" --no-fund --no-audit --registry=https://registry.npmjs.org
done
echo '本机依赖已准备好。'
