#!/usr/bin/env bash
# Three safety checks: committed secrets, unsafe libraries, fakes in the finished server.
# Needs Docker and Maven. The third check needs tasker-backend/target/app.jar.
# Library names are compared on this computer. Nothing is sent to a scanning service.
set -euo pipefail
cd "$(dirname "$0")/.."
failed=0

echo "== Committed secrets"
docker run --rm -v "$PWD:/repo:ro" ghcr.io/gitleaks/gitleaks:v8.30.1 \
  git /repo --no-banner --redact || failed=1

echo "== Unsafe libraries"
out="$PWD/tasker-backend/target/sbom"
cache="${OSV_CACHE:-$HOME/.cache/osv-scanner}"
mkdir -p "$out" "$cache"
(cd tasker-backend && mvn -q -B -ntp org.cyclonedx:cyclonedx-maven-plugin:makeAggregateBom \
  -DoutputFormat=json -DoutputDirectory="$out" -DoutputName=bom -DincludeTestScope=false)
docker run --rm --user "$(id -u):$(id -g)" \
  -e OSV_SCANNER_LOCAL_DB_CACHE_DIRECTORY=/db -v "$cache:/db" -v "$PWD:/repo:ro" \
  ghcr.io/google/osv-scanner:v2.8.1 scan source --no-resolve \
  --offline-vulnerabilities --download-offline-databases \
  --config /repo/scripts/osv-scanner.toml \
  -L /repo/tasker-backend/target/sbom/bom.json \
  -L /repo/tasker-frontend/pubspec.lock || failed=1

echo "== Fakes in the finished server"
jar=tasker-backend/target/app.jar
[ -f "$jar" ] || { echo "Build the server first: scripts/check-backend.sh"; exit 1; }
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
unzip -q "$jar" 'BOOT-INF/classes/*' -d "$work"
if find "$work" -iname '*fake*' -o -iname '*mock*' -o -iname '*stub*' | grep .; then
  echo "Test code is inside the finished server."; failed=1
elif find "$work" -path '*db/dev*' -o -path '*com/tasker/dev/*' -o -name 'application-dev*' -o -path '*db/demo*' -o -path '*com/tasker/demo/*' -o -name 'application-demo*' | grep .; then
  echo "Development settings, test accounts or the demo are inside the finished server."; failed=1
elif grep -rlE 'dummy-|DUMMY_' "$work"; then
  echo "These files contain made-up answers."; failed=1
else
  echo "None."
fi
exit $failed
