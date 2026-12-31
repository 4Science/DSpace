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
# Bitbucket runners expose a 7 GiB cgroup (memory.max=7516192768). With the
# per-fork JVM (Xms1g + up to 1g metaspace) 4 forks push the shard including
# Maven over that limit and the kernel OOM-kills forked JVMs (exit 137).
# 2 forks leave headroom within the memory budget while still parallelising the shard.
fork_count="${IT_FORK_COUNT:-2}"
if ! [[ "$fork_count" =~ ^[1-9][0-9]*$ ]]; then
  echo "ERROR: IT_FORK_COUNT must be a positive integer, got '${fork_count}'" >&2
  exit 2
fi

maven_fork_args=("-Dit.forkCount=${fork_count}")
if [ "$fork_count" -gt 1 ]; then
  # Failsafe runs each fork in its own JVM, but the test environment (H2 DB,
  # embedded Solr cores and uploads) lives on disk. Give every fork an
  # isolated copy of the testEnvironment.zip content and point dspace.dir at
  # the copy matching ${surefire.forkNumber}.
  testing_root="${repo_root}/target/it-forks"
  rm -rf "$testing_root"
  mkdir -p "${testing_root}/base"
  find_test_env_zip() {
    local root="$1"
    [ -d "$root" ] || return 0
    find "$root" -type f -name 'dspace-parent-*-testEnvironment.zip' -printf '%T@ %p\n' 2>/dev/null \
      | sort -n | tail -n 1 | cut -d' ' -f2- || true
  }
  test_env_zip="$(find_test_env_zip "${repo_root}/target/local-repo/org/dspace/dspace-parent")"
  if [ -z "$test_env_zip" ]; then
    test_env_zip="$(find_test_env_zip "$HOME/.m2/repository/org/dspace/dspace-parent")"
  fi
  if [ -z "$test_env_zip" ] || [ ! -f "$test_env_zip" ]; then
    echo "ERROR: testEnvironment.zip not found in target/local-repo or ~/.m2" >&2
    exit 1
  fi
  python3 - "$test_env_zip" "${testing_root}/base" <<'PY'
import os
import shutil
import sys
import zipfile

zip_path, dest = sys.argv[1], sys.argv[2]
os.makedirs(dest, exist_ok=True)
dest_real = os.path.realpath(dest)
with zipfile.ZipFile(zip_path) as zf:
    for info in zf.infolist():
        target = os.path.realpath(os.path.join(dest, info.filename))
        if os.path.commonpath([dest_real, target]) != dest_real:
            raise SystemExit(f"unsafe path in zip: {info.filename}")
        mode = (info.external_attr >> 16) & 0o777
        if info.is_dir():
            os.makedirs(target, exist_ok=True)
            if mode:
                os.chmod(target, mode)
            continue
        os.makedirs(os.path.dirname(target), exist_ok=True)
        with zf.open(info) as src, open(target, "wb") as dst:
            shutil.copyfileobj(src, dst)
        if mode:
            os.chmod(target, mode)
PY
  if [ ! -d "${testing_root}/base/dspace" ]; then
    echo "ERROR: ${test_env_zip} does not contain a dspace/ directory" >&2
    exit 1
  fi
  IFS=',' read -r -a it_module_array <<< "$it_modules"
  copy_pids=()
  echo "Preparing ${fork_count} isolated DSpace test environments per fork for modules: ${it_modules}"
  for module in "${it_module_array[@]}"; do
    module_dir="${repo_root}/${module}"
    if [ ! -d "$module_dir" ]; then
      echo "ERROR: shard module directory not found: ${module_dir}" >&2
      exit 1
    fi
    rm -rf "${module_dir}/target/it-forks"
    for ((fork = 1; fork <= fork_count; fork++)); do
      fork_dir="${module_dir}/target/it-forks/fork-${fork}"
      mkdir -p "$fork_dir"
      (
        cp -a --reflink=auto "${testing_root}/base/dspace" "${fork_dir}/dspace"
        find "${fork_dir}/dspace" -name 'write.lock' -delete 2>/dev/null || true
      ) &
      copy_pids+=("$!")
    done
  done
  copy_failed=0
  for pid in "${copy_pids[@]}"; do
    wait "$pid" || copy_failed=1
  done
  if [ "$copy_failed" -ne 0 ]; then
    echo "ERROR: failed to prepare isolated DSpace test environments" >&2
    exit 1
  fi
  rm -rf "$testing_root"
  it_dspace_dir='${project.build.directory}/it-forks/fork-${surefire.forkNumber}/dspace'
  maven_fork_args+=("-Dit.dspace.dir=${it_dspace_dir}")
fi

perf_dir="${repo_root}/target/runner-perf"
if [ "$fork_count" -gt 1 ]; then
  default_jvm_args="-XX:MaxMetaspaceSize=1g -Xmx2g -Xms1g -XX:+UseG1GC -XX:MaxGCPauseMillis=1000 -XX:+HeapDumpOnOutOfMemoryError -Xlog:gc*:file=${perf_dir}/shard-${shard_index}-gc-%p.log:time,uptime,level,tags"
else
  default_jvm_args="-XX:MaxMetaspaceSize=2g -Xmx3g -Xms1g -XX:+UseG1GC -XX:MaxGCPauseMillis=1000 -XX:+HeapDumpOnOutOfMemoryError -Xlog:gc*:file=${perf_dir}/shard-${shard_index}-gc-%p.log:time,uptime,level,tags"
fi
jvm_args="${IT_JVM_ARGS:-$default_jvm_args}"
rerun_failing_tests="${IT_RERUN_FAILING_TESTS:-2}"
if ! [[ "$rerun_failing_tests" =~ ^[0-9]+$ ]]; then
  echo "ERROR: IT_RERUN_FAILING_TESTS must be a non-negative integer, got '${rerun_failing_tests}'" >&2
  exit 2
fi
echo "Shard ${shard_index} fork count: ${fork_count}"
echo "Shard ${shard_index} JVM args: ${jvm_args}"
echo "Shard ${shard_index} rerun failing tests: ${rerun_failing_tests}"

start_ms="$(date +%s%3N)"
status=0
python3 scripts/ci/run_with_perf.py \
  --label "it-shard-${shard_index}" \
  --output "target/runner-perf/shard-${shard_index}-runtime.json" -- \
  mvn verify -pl "$it_modules" -nsu -ntp -Dmaven.main.skip -DuseIncrementalCompilation=true \
    -Dit.test="$it_test" -DskipUnitTests=true -DskipIntegrationTests=false -B \
    "${maven_fork_args[@]}" \
    -Denforcer.skip=true -Dcheckstyle.skip=true -Dlicense.skip=true -Dxml.skip=true \
    -Djacoco.skip=true -Dmaven.source.skip=true -Dmaven.javadoc.skip=true \
    -Dfailsafe.rerunFailingTestsCount="${rerun_failing_tests}" \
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
