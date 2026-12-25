#!/bin/bash
# Starts the demo. Every round begins with a copy of the empty database and new secrets, and ends when the
# server stops (every night at 3:00, or when it breaks). So nothing of a visitor outlives the day.
set -uo pipefail
data=/tmp/db
server=
stop() { trap - TERM INT; [ -n "$server" ] && kill "$server" 2>/dev/null && wait "$server"; pg_ctl -D $data -m fast -s stop; exit 0; }
trap stop TERM INT
secret() { head -c 36 /dev/urandom | base64 | tr -d '\n'; }

while true; do
  rm -rf $data /tmp/tomcat* /tmp/upload*
  cp -r /app/db $data && chmod 700 $data
  pg_ctl -D $data -s -w -l /dev/null start || exit 1
  # The secrets go into this one process and are written down nowhere.
  JWT_SECRET="$(secret)" DATA_KEY="$(secret)" SPRING_PROFILES_ACTIVE=demo SERVER_PORT="${PORT:-10000}" \
    java -XX:SharedArchiveFile=/app/server/app.jsa ${JAVA_OPTS:-} -jar /app/server/demo.jar &
  server=$!
  wait "$server"
  server=
  pg_ctl -D $data -m immediate -s stop
  sleep 1
done
