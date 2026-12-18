#!/bin/sh
set -eu
[ "${RENEWED_LINEAGE:-}" = /etc/letsencrypt/live/management.cuhkidm.com ] || exit 0
dir=/opt/1panel/www/sites/management.cuhkidm.com/ssl
install -m 644 "$RENEWED_LINEAGE/fullchain.pem" "$dir/fullchain.pem"
install -m 600 "$RENEWED_LINEAGE/privkey.pem" "$dir/privkey.pem"
container=${OPENRESTY_CONTAINER:-$(docker ps --format '{{.Names}}' | grep '^1Panel-openresty-' | head -1)}
test -n "$container"
docker exec "$container" nginx -t
docker exec "$container" nginx -s reload
