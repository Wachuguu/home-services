#!/usr/bin/env bash
# Builds the demo. "website": only the website part, into tasker-frontend/build/web. Otherwise the whole container zeidi-demo.
set -euo pipefail
cd "$(dirname "$0")/.."
if [ "${1:-}" != website ]; then
  exec docker build -f demo/Dockerfile -t zeidi-demo .
fi
rm -rf tasker-frontend/build/web # old compressed copies would stay
scripts/build-web.sh --dart-define=DEMO=true
cd tasker-frontend/build/web
sed -i 's|<title>Zeidi</title>|<title>Zeidi demo</title>\n  <meta name="robots" content="noindex, nofollow">|' index.html
sed -i 's|Zeidi. Get more done.</p>|Zeidi. Get more done.</p>\n    <p>Demo. No real money.</p>|' index.html
sed -i 's|"name": "Zeidi"|"name": "Zeidi demo"|; s|"short_name": "Zeidi"|"short_name": "Zeidi demo"|' manifest.json
grep -q 'Demo. No real money' index.html && grep -q noindex index.html && grep -q 'Zeidi demo' manifest.json
# Small copies made once, so the small server does not have to.
find . -type f \( -name '*.js' -o -name '*.wasm' -o -name '*.json' -o -name '*.html' -o -name '*.otf' -o -name '*.ttf' \) ! -name sw.js -size +1k -exec gzip -9 -k -f {} +
