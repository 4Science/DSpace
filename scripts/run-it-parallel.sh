#!/usr/bin/env bash
# Run integration tests with isolated Failsafe forks, each with an isolated copy
# of the DSpace test environment (embedded Solr cores use on-disk data dirs).
# Parallel forks are opt-in via -Dit.parallel=true (root profile parallel-it: 2 forks);
# dspace-server-webapp keeps its POM override of 1 fork.
# Usage: [MVN=mvn] scripts/run-it-parallel.sh [forkCount] <itPattern> [extra maven args...]
# If <forkCount> is omitted, POM per-module values are used; if provided, it overrides all modules.
set -euo pipefail
if [ "$#" -lt 1 ]; then
  echo "Usage: $0 [forkCount] <itPattern> [extra maven args...]" >&2
  exit 2
fi
if [[ "$1" =~ ^[0-9]+$ ]] && [ "$#" -ge 2 ]; then
  FORK_COUNT="$1"
  IT_PATTERN="$2"
  shift 2
  OVERRIDE_ARG=(-Dit.forkCount="$FORK_COUNT")
else
  FORK_COUNT=""
  IT_PATTERN="$1"
  shift
  OVERRIDE_ARG=()
fi
MAX_FORKS="${FORK_COUNT:-${IT_MAX_FORKS:-2}}"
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
for i in $(seq 1 "$MAX_FORKS"); do
  rm -rf "$TESTING/fork-$i"
  mkdir -p "$TESTING/fork-$i"
  cp -a "$DSPACE" "$TESTING/fork-$i/dspace"
  find "$TESTING/fork-$i/dspace" -name write.lock -delete
done
cd "$ROOT"
exec "${MVN:-mvn}" -o -Pfast verify \
  -DskipUnitTests=true -DskipIntegrationTests=false \
  -Dit.test="$IT_PATTERN" \
  -Dit.parallel=true \
  "${OVERRIDE_ARG[@]}" \
  -Dit.dspace.dir="$TESTING/fork-\${surefire.forkNumber}/dspace" \
  -Dassembly.skipAssembly=true \
  "-Dtest.argLine=-Xmx1024m -Djava.security.manager=allow" \
  "$@"
