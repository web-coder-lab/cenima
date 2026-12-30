#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
command -v node >/dev/null || { echo "Node.js 20.12 or newer is required."; exit 1; }
command -v npm >/dev/null || { echo "npm was not found."; exit 1; }
if [[ ! -f .env ]]; then
  cp .env.example .env
  echo "Created .env. Edit DATABASE_URL, OWNER_PASSWORD and STREAM_SIGNING_SECRET, then run this script again."
  exit 1
fi
if [[ ! -d node_modules ]]; then npm install --no-audit --no-fund; fi
npm run verify
npm start
