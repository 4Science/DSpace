#!/usr/bin/env bash
set -euo pipefail

if command -v python3 >/dev/null 2>&1; then
  exit 0
fi

if command -v apt-get >/dev/null 2>&1; then
  apt-get update -qq
  DEBIAN_FRONTEND=noninteractive apt-get install -y -qq python3
elif command -v apk >/dev/null 2>&1; then
  apk add --no-cache python3
fi

command -v python3 >/dev/null 2>&1
