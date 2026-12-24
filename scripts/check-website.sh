#!/usr/bin/env bash
# Builds the website and tries it in a real Chrome.
# Set CHROME_EXECUTABLE if Chrome is not called google-chrome.
set -euo pipefail
cd "$(dirname "$0")/.."
[ "${1:-}" = "--built" ] || scripts/build-web.sh
node scripts/web/check-website.mjs tasker-frontend/build/web
