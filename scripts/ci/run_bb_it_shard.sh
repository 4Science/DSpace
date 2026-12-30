#!/usr/bin/env bash
set -euo pipefail

shard_index="${1:?usage: $0 <shard-index>}"
export MAVEN_ARGS="${MAVEN_ARGS:--Dorg.slf4j.simpleLogger.showDateTime=true -Dorg.slf4j.simpleLogger.dateTimeFormat=HH:mm:ss,SSS}"

bash scripts/ci/ensure_python3.sh
mkdir -p "$HOME/.m2/repository"
cp -rf target/local-repo/. "$HOME/.m2/repository/"
bash scripts/ci/ensure_incremental_extension.sh

matrix="target/it-shard-matrix.json"
it_test="$(python3 scripts/ci/select_it_shard.py --matrix "$matrix" --shard "$shard_index" --field it_test)"
it_modules="$(python3 scripts/ci/select_it_shard.py --matrix "$matrix" --shard "$shard_index" --field modules)"

echo "Shard ${shard_index}: modules=${it_modules}"
echo "Shard ${shard_index} test classes: ${it_test}"

start_ms="$(date +%s%3N)"
status=0
mvn verify -pl "$it_modules" -nsu -ntp -Dmaven.main.skip -DuseIncrementalCompilation=true \
  -Dit.test="$it_test" -DskipUnitTests=true -DskipIntegrationTests=false -B \
  -Dsurefire.rerunFailingTestsCount=2 \
  -Dtest.argLine="-XX:MaxMetaspaceSize=2g -Xmx2g -XX:+UseG1GC -XX:MaxGCPauseMillis=1000 -XX:+HeapDumpOnOutOfMemoryError -XX:+UseStringDeduplication -XX:+UseCompressedOops -XX:+UnlockExperimentalVMOptions -XX:+UseContainerSupport" \
  $MAVEN_ARGS || status=$?
end_ms="$(date +%s%3N)"

mkdir -p target
echo $(( (end_ms - start_ms) / 1000 )) > target/maven-seconds.txt
python3 scripts/ci/collect_it_timings.py \
  --reports-root . \
  --output "target/it-timings-shard-${shard_index}.json" \
  --maven-seconds-file target/maven-seconds.txt || true
exit "$status"
