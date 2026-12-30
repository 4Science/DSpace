#!/usr/bin/env python3
import argparse
import json
import os
import resource
import subprocess
import sys
import time


def read_cpu_quota():
    try:
        with open('/sys/fs/cgroup/cpu.max', encoding='utf-8') as f:
            return f.read().strip()
    except OSError:
        pass
    try:
        with open('/sys/fs/cgroup/cpu/cpu.cfs_quota_us', encoding='utf-8') as f:
            quota = f.read().strip()
        with open('/sys/fs/cgroup/cpu/cpu.cfs_period_us', encoding='utf-8') as f:
            period = f.read().strip()
        return f'{quota} {period}'
    except OSError:
        return 'unknown'


def read_cgroup_stats():
    stats = {}
    try:
        with open('/sys/fs/cgroup/cpu.stat', encoding='utf-8') as f:
            for line in f:
                parts = line.split()
                if len(parts) == 2 and parts[1].isdigit():
                    stats[parts[0]] = int(parts[1])
    except OSError:
        pass
    for name, path in (
        ('memory_current_bytes', '/sys/fs/cgroup/memory.current'),
        ('memory_peak_bytes', '/sys/fs/cgroup/memory.peak'),
    ):
        try:
            with open(path, encoding='utf-8') as f:
                value = f.read().strip()
            if value.isdigit():
                stats[name] = int(value)
        except OSError:
            pass
    return stats


def main():
    parser = argparse.ArgumentParser(description='Run a command and record CPU/wall time and peak RSS.')
    parser.add_argument('--output', required=True, help='Path to the JSON metrics report')
    parser.add_argument('--label', default='command', help='Label included in logs and report')
    parser.add_argument('command', nargs=argparse.REMAINDER, help='Command to run (after --)')
    args = parser.parse_args()

    command = args.command
    if command and command[0] == '--':
        command = command[1:]
    if not command:
        parser.error('missing command to run')

    output_dir = os.path.dirname(args.output)
    if output_dir:
        os.makedirs(output_dir, exist_ok=True)

    try:
        load_before = os.getloadavg()
    except OSError:
        load_before = None

    usage_before = resource.getrusage(resource.RUSAGE_CHILDREN)
    cgroup_before = read_cgroup_stats()
    started = time.monotonic()
    exit_code = 1
    try:
        exit_code = subprocess.run(command).returncode
    finally:
        wall_seconds = time.monotonic() - started
        usage_after = resource.getrusage(resource.RUSAGE_CHILDREN)
        cgroup_after = read_cgroup_stats()

    cgroup_delta = {}
    for key, after in cgroup_after.items():
        before = cgroup_before.get(key)
        if key != 'memory_peak_bytes' and isinstance(before, int) and isinstance(after, int):
            cgroup_delta[key] = after - before

    user_seconds = usage_after.ru_utime - usage_before.ru_utime
    sys_seconds = usage_after.ru_stime - usage_before.ru_stime
    cpu_seconds = user_seconds + sys_seconds
    cpu_percent = (cpu_seconds / wall_seconds * 100.0) if wall_seconds > 0 else 0.0
    try:
        load_after = os.getloadavg()
    except OSError:
        load_after = None

    report = {
        'label': args.label,
        'command': command,
        'exit_code': exit_code,
        'wall_seconds': round(wall_seconds, 3),
        'user_seconds': round(user_seconds, 3),
        'sys_seconds': round(sys_seconds, 3),
        'cpu_seconds': round(cpu_seconds, 3),
        'cpu_percent': round(cpu_percent, 1),
        'max_rss_mb': round(usage_after.ru_maxrss / 1024.0, 1),
        'cpu_count': os.cpu_count(),
        'cpu_quota': read_cpu_quota(),
        'loadavg_before': load_before,
        'loadavg_after': load_after,
        'cgroup_delta': cgroup_delta,
        'cgroup_before': cgroup_before,
        'cgroup_after': cgroup_after,
    }
    with open(args.output, 'w', encoding='utf-8') as f:
        json.dump(report, f, indent=2)
        f.write('\n')

    throttled_ms = cgroup_delta.get('throttled_usec', 0) / 1000.0
    print(
        f"PERF {args.label}: wall={wall_seconds:.2f}s user={user_seconds:.2f}s "
        f"sys={sys_seconds:.2f}s cpu={cpu_seconds:.2f}s ({cpu_percent:.0f}%) "
        f"max_rss={usage_after.ru_maxrss / 1024.0:.1f}MB "
        f"throttled={throttled_ms:.0f}ms nr_throttled={cgroup_delta.get('nr_throttled', 0)} "
        f"exit={exit_code}",
        flush=True,
    )
    if exit_code < 0:
        return 128 - exit_code
    return exit_code


if __name__ == '__main__':
    sys.exit(main())
