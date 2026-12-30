#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${1:-}"
if [[ -z "$BASE_URL" ]]; then
  echo "Usage: ./scripts/smoke-test.sh https://your-cenima-domain.example"
  exit 2
fi
BASE_URL="${BASE_URL%/}"

expect_status() {
  local expected="$1" url="$2" method="${3:-GET}" data="${4:-}"
  local actual
  if [[ "$method" == "POST" ]]; then
    actual="$(curl -sS -o /tmp/cenima-smoke-body.txt -w '%{http_code}' -X POST "$url" -H 'content-type: application/json' --data "$data")"
  else
    actual="$(curl -sS -o /tmp/cenima-smoke-body.txt -w '%{http_code}' "$url")"
  fi
  if [[ "$actual" != "$expected" ]]; then
    echo "FAIL $method $url: expected $expected, received $actual"
    cat /tmp/cenima-smoke-body.txt
    exit 1
  fi
  echo "PASS $method $url -> $actual"
}

expect_status 200 "$BASE_URL/"
grep -q 'Cenima' /tmp/cenima-smoke-body.txt || { echo 'FAIL public page branding'; exit 1; }
echo 'PASS public page branding'
expect_status 200 "$BASE_URL/assets/brand/cenima-mark-48.png"
expect_status 200 "$BASE_URL/assets/features/auto-duck.png"
expect_status 200 "$BASE_URL/assets/features/continue-watching.png"
expect_status 200 "$BASE_URL/assets/features/subtitles-cc.png"
expect_status 200 "$BASE_URL/assets/features/person-volume.png"
expect_status 200 "$BASE_URL/assets/features/movie-queue.png"
expect_status 200 "$BASE_URL/assets/features/countdown-curtain-left.png"
expect_status 200 "$BASE_URL/Administration_panel"
grep -q 'Cenima Administration' /tmp/cenima-smoke-body.txt || { echo 'FAIL owner page branding'; exit 1; }
echo 'PASS owner page branding'
expect_status 200 "$BASE_URL/health"
grep -q '"database":"connected"' /tmp/cenima-smoke-body.txt || { echo 'FAIL database health'; cat /tmp/cenima-smoke-body.txt; exit 1; }
echo 'PASS database health'
expect_status 401 "$BASE_URL/api/owner/status"
expect_status 401 "$BASE_URL/api/owner/members" POST '{"name":"unauthorized","password":"not-allowed"}'

echo 'All Cenima smoke tests passed.'
