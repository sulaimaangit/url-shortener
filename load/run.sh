#!/usr/bin/env bash
# Checks the limit across both instances, measures redirects with and without the cache, then
# stops Redis in the middle of a run. Takes about 4 minutes. Leaves the stack running with its normal settings.
set -euo pipefail
cd "$(dirname "$0")/.."
export MSYS_NO_PATHCONV=1   # stops Git Bash on Windows from rewriting /scripts

k6() { docker compose run --rm -T "${@:2}" k6 run --quiet "/scripts/$1" 2>&1 | grep -E 'RESULT|level=error'; }
start() { docker compose --progress quiet up -d --wait; }

start
docker compose exec -T db psql -q -U shortener -c \
  "insert into links (code, url) select 'load-' || n, 'https://example.com/' || n from generate_series(0, 999) n on conflict do nothing"
k6 limits.js

# The limiter stays on, with a limit nobody reaches, so its cost is part of the result.
export READ_BURST=1000000 READ_PER_SECOND=1000000
for cache in true false; do
  CACHE_ENABLED=$cache start
  k6 redirects.js -e MODE=max -e LABEL=warm-up >/dev/null
  k6 redirects.js -e MODE=rate -e LABEL="cache=$cache"
  k6 redirects.js -e MODE=max -e LABEL="cache=$cache"
done

CACHE_ENABLED=true start
k6 redirects.js -e MODE=max -e LABEL=warm-up >/dev/null
k6 redirects.js -e MODE=rate -e LABEL="redis-stopped-halfway" &
sleep 11; docker compose --progress quiet stop -t 1 redis; wait
k6 redirects.js -e MODE=rate -e LABEL="redis-down"

unset READ_BURST READ_PER_SECOND
start
