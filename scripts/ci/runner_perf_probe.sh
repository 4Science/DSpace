#!/usr/bin/env bash
set -euo pipefail

mode="full"
if [ "${1:-}" = "--snapshot" ]; then
  mode="snapshot"
  shift
fi
out="${1:-target/runner-perf/runner-report.txt}"
mkdir -p "$(dirname "$out")"

{
  echo "== Runner performance probe ($mode) =="
  date -u +"timestamp_utc=%Y-%m-%dT%H:%M:%SZ"
  echo "uname=$(uname -a)"
  echo "arch=$(uname -m)"
  for f in \
    /sys/fs/cgroup/cpu.max \
    /sys/fs/cgroup/cpu/cpu.cfs_quota_us \
    /sys/fs/cgroup/cpu/cpu.cfs_period_us \
    /sys/fs/cgroup/memory.max \
    /sys/fs/cgroup/memory/memory.limit_in_bytes; do
    if [ -r "$f" ]; then
      echo "$f=$(cat "$f")"
    fi
  done
  echo "nproc=$(nproc 2>/dev/null || getconf _NPROCESSORS_ONLN 2>/dev/null || echo unknown)"
  echo "loadavg=$(cat /proc/loadavg 2>/dev/null || true)"
  cpu_model="$(grep -m1 -E 'model name|Processor' /proc/cpuinfo 2>/dev/null | cut -d: -f2- | sed 's/^ *//' || true)"
  echo "cpu_model=${cpu_model:-unknown}"
  if command -v lscpu >/dev/null 2>&1; then
    echo "--- lscpu ---"
    lscpu | sed -n '1,25p'
  fi
  if [ -r /proc/meminfo ]; then
    echo "--- meminfo ---"
    grep -E '^(MemTotal|MemAvailable|SwapTotal):' /proc/meminfo || true
  fi
  for f in /sys/fs/cgroup/cpu.stat /sys/fs/cgroup/memory.current /sys/fs/cgroup/memory.peak; do
    if [ -r "$f" ]; then
      echo "--- $f ---"
      cat "$f"
    fi
  done
  if command -v systemd-detect-virt >/dev/null 2>&1; then
    echo "virt=$(systemd-detect-virt 2>/dev/null || true)"
  fi
  echo "java_version=$(java -version 2>&1 | tr '\n' ' ')"
  echo "--- JVM flags of interest ---"
  java -XX:+PrintFlagsFinal -version 2>&1 | grep -E ' (ActiveProcessorCount|UseContainerSupport|UseG1GC|UseStringDeduplication|UseCompressedOops|ParallelGCThreads|ConcGCThreads|CICompilerCount|UseLSE) ' || true

  if [ "$mode" = "full" ]; then
    echo "--- workspace disk I/O (128 MiB) ---"
    df -T . 2>/dev/null | tail -n 1 || true
    io_file="$(dirname "$out")/.io-probe.bin"
    dd if=/dev/zero of="$io_file" bs=1M count=128 conv=fdatasync 2>&1 | tail -n 1 || true
    dd if="$io_file" of=/dev/null bs=1M 2>&1 | tail -n 1 || true
    rm -f "$io_file"
    tmpdir="$(mktemp -d)"
    trap 'rm -rf "$tmpdir"' EXIT
    cat > "$tmpdir/PerfProbe.java" <<'JAVA'
public class PerfProbe {
    public static void main(String[] args) {
        long iterations = Long.parseLong(args[0]);
        long x = 0x9e3779b97f4a7c15L;
        for (long i = 0; i < 10_000_000L; i++) {
            x = x * 6364136223846793005L + 1442695040888963407L;
        }
        long start = System.nanoTime();
        for (long i = 0; i < iterations; i++) {
            x ^= x * 6364136223846793005L + 1442695040888963407L;
        }
        long elapsedNs = System.nanoTime() - start;
        double opsPerSec = iterations / (elapsedNs / 1e9);
        System.out.printf("cpu_benchmark_ops_per_sec=%.0f iterations=%d elapsed_ms=%.1f checksum=%d%n",
                opsPerSec, iterations, elapsedNs / 1e6, x);
    }
}
JAVA
    echo "--- JVM CPU microbenchmark ---"
    java "$tmpdir/PerfProbe.java" "${PERF_PROBE_ITERATIONS:-200000000}"
  fi
} | tee "$out"
