#!/usr/bin/env bash
source "$(dirname "$0")/env.sh"
for label in client admin api redis mysql; do
 if alive "$label"; then
    pid=$(cat "$D/$label.pid")
    name=$(ps -p "$pid" -o command=)
    case "$label:$name" in
       client:*vite*|admin:*vite*|api:*gogoscrum-2.1.0-SNAPSHOT.jar*|redis:*redis-server*16379*|mysql:*"$D/mysql"*) kill -TERM "$pid" ;;
       *) echo "跳过不匹配进程 $pid";continue ;;
    esac
    for i in {1..30}; do alive "$label" || break; sleep 0.5; done
 fi
done
