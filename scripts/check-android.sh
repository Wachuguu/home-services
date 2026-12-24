#!/usr/bin/env bash
# Checks that the Android app builds. Needs the Android SDK.
set -euo pipefail
cd "$(dirname "$0")/../tasker-frontend"
flutter pub get --enforce-lockfile
flutter build apk --debug
