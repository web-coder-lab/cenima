#!/usr/bin/env bash
set -euo pipefail
if [[ -z "${SERVER_URL:-}" ]]; then
  echo "Set SERVER_URL to the deployed Cenima HTTPS URL before building."
  exit 2
fi
case "$SERVER_URL" in https://*) ;; *) echo "SERVER_URL must use HTTPS."; exit 2 ;; esac
cd "$(dirname "$0")/android"
gradle :app:assembleDebug -PserverUrl="$SERVER_URL"
echo "APK: android/app/build/outputs/apk/debug/app-debug.apk"
