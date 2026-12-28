#!/usr/bin/env bash
# Run unit tests with isolated Surefire forks, each with an isolated copy of the
# DSpace test environment (embedded Solr cores use on-disk data dirs).
# Usage: [MVN=mvn] scripts/run-unit-parallel.sh [forkCount] <testPattern> [extra maven args...]
# If <forkCount> is omitted, defaults to UNIT_MAX_FORKS or 2.
set -euo pipefail
if [ "$#" -lt 1 ]; then
  echo "Usage: $0 [forkCount] <testPattern> [extra maven args...]" >&2
  exit 2
fi
if [[ "$1" =~ ^[0-9]+$ ]] && [ "$#" -ge 2 ]; then
  FORK_COUNT="$1"
  TEST_PATTERN="$2"
  shift 2
else
  FORK_COUNT="${UNIT_MAX_FORKS:-2}"
  TEST_PATTERN="$1"
  shift
fi
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TESTING="$ROOT/dspace-api/target/testing"
DSPACE="$TESTING/dspace"
if [ ! -d "$DSPACE" ]; then
  ZIP="$(ls "$HOME"/.m2/repository/org/dspace/dspace-parent/*/dspace-parent-*-testEnvironment.zip 2>/dev/null | head -n 1 || true)"
  if [ -z "$ZIP" ]; then
    echo "Missing $DSPACE and no installed testEnvironment.zip; run a build first." >&2
    exit 1
  fi
  mkdir -p "$TESTING"
  unzip -q -o "$ZIP" -d "$TESTING"
fi
for i in $(seq 1 "$FORK_COUNT"); do
  rm -rf "$TESTING/fork-$i"
  mkdir -p "$TESTING/fork-$i"
  cp -a "$DSPACE" "$TESTING/fork-$i/dspace"
  find "$TESTING/fork-$i/dspace" -name write.lock -delete
done
cd "$ROOT"
exec "${MVN:-mvn}" -o -Pfast test \
  -DskipUnitTests=false -DskipIntegrationTests=true \
  -Dtest="$TEST_PATTERN" \
  -DforkCount="$FORK_COUNT" \
  -Dit.dspace.dir="$TESTING/fork-\${surefire.forkNumber}/dspace" \
  -Dassembly.skipAssembly=true \
  "-Dtest.argLine=-Xmx1024m -Djava.security.manager=allow" \
  "$@"
