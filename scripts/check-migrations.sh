#!/usr/bin/env bash
# Starts the finished server on an empty database, the way it runs when deployed.
# Passes only if every migration runs and the server says it is healthy.
# Needs Docker, and tasker-backend/target/app.jar (scripts/check-backend.sh makes it).
set -euo pipefail
cd "$(dirname "$0")/.."
jar=tasker-backend/target/app.jar
[ -f "$jar" ] || { echo "Build the server first: scripts/check-backend.sh"; exit 1; }

port=${CHECK_PORT:-18080}
if curl -s -o /dev/null "http://127.0.0.1:$port/"; then
  echo "Port $port is already in use. Set CHECK_PORT to another number."; exit 1
fi

name="hs-migrations-$$"
log=$(mktemp)
server=
# shellcheck disable=SC2329  # called by trap
stop() {
  if [ -n "$server" ]; then kill "$server" 2>/dev/null || true; fi
  docker rm -f "$name" >/dev/null 2>&1 || true
  rm -f "$log"
}
trap stop EXIT

docker run -d --name "$name" --tmpfs /var/lib/postgresql/data -e POSTGRES_PASSWORD=check -e POSTGRES_DB=check \
  -p 127.0.0.1::5432 postgis/postgis:16-3.4 >/dev/null
dbport=$(docker port "$name" 5432/tcp | head -1 | sed 's/.*://')
for _ in $(seq 60); do
  # Over TCP: the image starts a temporary server first that only listens on a socket.
  docker exec "$name" pg_isready -h 127.0.0.1 -U postgres -d check >/dev/null 2>&1 && break
  sleep 1
done

secret() { head -c 32 /dev/urandom | base64 | tr -d '\n'; }
start() {
  # exec: the server replaces this step, so that stopping it later really stops the server.
  exec env SPRING_DATASOURCE_URL="jdbc:postgresql://127.0.0.1:$dbport/check" SPRING_DATASOURCE_USERNAME=postgres \
    SPRING_DATASOURCE_PASSWORD=check JWT_SECRET="$(secret)" DATA_KEY="$(secret)" SUPPORT_PHONE=0722123456 SMS_USERNAME=sandbox SMS_API_KEY="$(secret)" MPESA_CONSUMER_KEY="$(secret)" \
    MPESA_CONSUMER_SECRET="$(secret)" MPESA_PASSKEY="$(secret)" MPESA_SHORTCODE=174379 \
    MPESA_INITIATOR_NAME=check MPESA_SECURITY_CREDENTIAL="$(secret)" \
    MPESA_CALLBACK_BASE_URL=https://check.invalid PORT="$port" "$@"
}
# The demo is another build. This server must refuse to be one, and before it touches the database.
if (start SPRING_PROFILES_ACTIVE=demo timeout 60 java -Xmx384m -jar "$jar") >"$log" 2>&1 || ! grep -q "it never runs as a demo" "$log" || grep -q "Migrating schema" "$log"; then
  echo "The real server did not refuse demo mode:"; tail -20 "$log"; exit 1
fi
echo "The real server refuses demo mode."
start java -Xmx384m -jar "$jar" >"$log" 2>&1 &
server=$!

for _ in $(seq 90); do
  if curl -fs "http://127.0.0.1:$port/actuator/health" 2>/dev/null | grep -q '"UP"'; then
    echo "Server is healthy. Migrations that ran on the empty database:"
    docker exec "$name" psql -h 127.0.0.1 -U postgres -d check -Atc \
      "select '  V' || version || ' ' || description from flyway_schema_history where success and version is not null order by installed_rank"
    exit 0
  fi
  kill -0 "$server" 2>/dev/null || break
  sleep 1
done
echo "The server did not start:"
tail -40 "$log"
exit 1
