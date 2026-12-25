#!/usr/bin/env bash
# Analyses the Flutter app and runs its tests.
set -euo pipefail
cd "$(dirname "$0")/../tasker-frontend"
flutter pub get --enforce-lockfile
flutter analyze --no-fatal-infos
flutter test
flutter test --dart-define=DEMO=true test/demo_test.dart
