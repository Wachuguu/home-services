#!/usr/bin/env bash
# Builds the server and runs every backend test.
set -euo pipefail
cd "$(dirname "$0")/../tasker-backend"
mvn -B -ntp clean verify
