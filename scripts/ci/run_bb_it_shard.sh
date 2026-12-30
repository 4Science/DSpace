#!/usr/bin/env bash
set -euo pipefail

shard_index="${1:?usage: $0 <shard-index>}"
export MAVEN_ARGS="${MAVEN_ARGS:--Dorg.slf4j.simpleLogger.showDateTime=true -Dorg.slf4j.simpleLogger.dateTimeFormat=HH:mm:ss,SSS}"

bash scripts/ci/ensure_python3.sh
mkdir -p target/runner-perf
bash scripts/ci/runner_perf_probe.sh --snapshot "target/runner-perf/shard-${shard_index}-environment.txt"
mkdir -p "$HOME/.m2/repository"
cp -rf target/local-repo/. "$HOME/.m2/repository/"
bash scripts/ci/ensure_incremental_extension.sh
bash scripts/ci/incremental_cache.sh restore

matrix="target/it-shard-matrix.json"
it_test="$(python3 scripts/ci/select_it_shard.py --matrix "$matrix" --shard "$shard_index" --field it_test)"
it_modules="$(python3 scripts/ci/select_it_shard.py --matrix "$matrix" --shard "$shard_index" --field modules)"
estimated_seconds="$(python3 scripts/ci/select_it_shard.py --matrix "$matrix" --shard "$shard_index" --field estimated_seconds)"
estimated_test_seconds="$(python3 scripts/ci/select_it_shard.py --matrix "$matrix" --shard "$shard_index" --field estimated_test_seconds)"
estimated_overhead_seconds="$(python3 scripts/ci/select_it_shard.py --matrix "$matrix" --shard "$shard_index" --field estimated_overhead_seconds)"

echo "Shard ${shard_index}: modules=${it_modules}"
echo "Shard ${shard_index} estimated duration: ${estimated_seconds}s (tests ${estimated_test_seconds}s + overhead ${estimated_overhead_seconds}s)"
echo "Shard ${shard_index} test classes: ${it_test}"

repo_root="$(pwd)"
gc_log="${repo_root}/target/runner-perf/shard-${shard_index}-gc.log"
jvm_args="${IT_JVM_ARGS:--XX:MaxMetaspaceSize=2g -Xmx3g -Xms1g -XX:+UseG1GC -XX:MaxGCPauseMillis=1000 -XX:+HeapDumpOnOutOfMemoryError -Xlog:gc*:file=${gc_log}:time,uptime,level,tags}"
echo "Shard ${shard_index} JVM args: ${jvm_args}"

start_ms="$(date +%s%3N)"
status=0
python3 scripts/ci/run_with_perf.py \
  --label "it-shard-${shard_index}" \
  --output "target/runner-perf/shard-${shard_index}-runtime.json" -- \
  mvn verify -pl "$it_modules" -nsu -ntp -Dmaven.main.skip -DuseIncrementalCompilation=true \
    -Dit.test="$it_test" -DskipUnitTests=true -DskipIntegrationTests=false -B \
    -Denforcer.skip=true -Dcheckstyle.skip=true -Dlicense.skip=true -Dxml.skip=true \
    -Djacoco.skip=true -Dmaven.source.skip=true -Dmaven.javadoc.skip=true \
    -Dsurefire.rerunFailingTestsCount=2 \
    -Dtest.argLine="$jvm_args" \
    $MAVEN_ARGS || status=$?
end_ms="$(date +%s%3N)"

actual_seconds=$(( (end_ms - start_ms) / 1000 ))
echo "Shard ${shard_index} actual duration: ${actual_seconds}s (estimated ${estimated_seconds}s)"
mkdir -p target
echo "${actual_seconds}" > target/maven-seconds.txt
python3 scripts/ci/collect_it_timings.py \
  --reports-root . \
  --output "target/it-timings-shard-${shard_index}.json" \
  --maven-seconds-file target/maven-seconds.txt || true
exit "$status"
