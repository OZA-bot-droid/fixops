#!/bin/sh
set -eu
cd "$(dirname "$0")"
docker compose -f compose.yml -f compose.observability.yml config --quiet
exec docker compose -f compose.yml -f compose.observability.yml up -d --build "$@"
