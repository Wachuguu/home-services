#!/bin/bash
# Runs while the image is built: makes the empty demo database, and a start-up list for Java, so that waking up is quicker.
set -euo pipefail
initdb -D /app/db -U postgres --auth=trust -E UTF8 --locale=C >/dev/null
cat >> /app/db/postgresql.conf <<'C'
# Only this container can connect. Everything is thrown away daily, so it need not survive a crash.
listen_addresses = 'localhost'
unix_socket_directories = '/tmp'
max_connections = 12
shared_buffers = 16MB
work_mem = 2MB
maintenance_work_mem = 16MB
max_parallel_workers = 0
max_worker_processes = 1
autovacuum_max_workers = 1
fsync = off
synchronous_commit = off
full_page_writes = off
wal_level = minimal
max_wal_senders = 0
max_wal_size = 64MB
min_wal_size = 32MB
jit = off
C
pg_ctl -D /app/db -s -w -l /tmp/pg.log start || { cat /tmp/pg.log; exit 1; }
psql -h localhost -U postgres -q -c "CREATE ROLE demo LOGIN" -c "CREATE DATABASE zeidi_demo OWNER demo"
psql -h localhost -U postgres -q -d zeidi_demo -c "CREATE EXTENSION postgis" -c "CREATE EXTENSION IF NOT EXISTS pgcrypto"
cd /app/server
java -Djarmode=tools -jar /tmp/demo.jar extract --destination /app/server
JWT_SECRET=only-while-building-0123456789abcdef DATA_KEY=only-while-building-0123456789abcdef SPRING_PROFILES_ACTIVE=demo \
  java -Xmx160m -XX:+UseSerialGC -XX:ArchiveClassesAtExit=/app/server/app.jsa -Xlog:cds=error -Xlog:cds+dynamic=error -Dspring.context.exit=onRefresh -jar demo.jar
pg_ctl -D /app/db -m fast -s -w stop
[ -s app.jsa ]
rm -rf /tmp/hsperfdata* /tmp/tomcat* /tmp/pg.log
