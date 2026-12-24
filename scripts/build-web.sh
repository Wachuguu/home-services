#!/usr/bin/env bash
# Builds the website into tasker-frontend/build/web, ready to be opened offline later.
set -euo pipefail
cd "$(dirname "$0")/../tasker-frontend"
flutter build web --release --no-web-resources-cdn --no-wasm-dry-run "$@"
node ../scripts/web/fill-service-worker.mjs build/web
