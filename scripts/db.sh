#!/usr/bin/env bash
source "$(dirname "$0")/env.sh"
if [[ ! -e "$D/mysql/mysql" ]]; then
  mysqld --no-defaults --initialize-insecure --datadir="$D/mysql" --log-error="$D/logs/init.log"
fi
if [[ ! -f "$D/mysql.cnf" ]]; then
  # Initial setup is socket-only. No empty-password server is exposed over TCP.
  mysqld --no-defaults --datadir="$D/mysql" --skip-networking --mysqlx=OFF --socket="$D/m.sock" --pid-file="$D/mysql.pid" --log-error="$D/logs/mysql.log" --daemonize
  mysql --no-defaults -uroot -S "$D/m.sock" <<SQL
ALTER USER 'root'@'localhost' IDENTIFIED BY '$ROOTPASS';
CREATE DATABASE delivery CHARACTER SET utf8mb4;
CREATE USER 'delivery'@'127.0.0.1' IDENTIFIED BY '$DBPASS';
GRANT ALL ON delivery.* TO 'delivery'@'127.0.0.1';
SHUTDOWN;
SQL
  for i in {1..20}; do alive mysql || break; sleep 1; done
  printf '[client]\nuser=delivery\npassword=%s\nhost=127.0.0.1\nport=13306\nprotocol=TCP\n' "$DBPASS" > "$D/mysql.cnf"
fi
if ! alive mysql; then
  mysqld --no-defaults --datadir="$D/mysql" --bind-address=127.0.0.1 --port=13306 --mysqlx=OFF --socket="$D/m.sock" --pid-file="$D/mysql.pid" --log-error="$D/logs/mysql.log" --daemonize
fi
db delivery -e 'SELECT VERSION()'
launch redis redis-server --bind 127.0.0.1 --port 16379 --dir "$D/redis" --save "" --appendonly no
sleep 1
alive redis && redis-cli -p 16379 ping
