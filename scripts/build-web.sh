#!/usr/bin/env bash
# Builds the website into tasker-frontend/build/web, ready to be opened offline later.
set -euo pipefail
cd "$(dirname "$0")/../tasker-frontend"
# Flutter's build cache can keep an old list of plugins, and then a new plugin silently does nothing.
rm -rf .dart_tool/flutter_build
flutter build web --release --no-web-resources-cdn --no-wasm-dry-run "$@"
node ../scripts/web/fill-service-worker.mjs build/web
