#!/usr/bin/env python3
"""Persist Integration Test timing artifacts for the dynamic shard planner.

The shard steps upload ``target/it-timings-shard-N.json``. This collector copies
those artifacts into ``.ci-cache/it-timings/run-<run-id>-shard-<N>.json`` and
keeps only the newest ``--keep`` pipeline runs. ``plan_it_shards.py`` reads that
directory via ``--timings-dir`` on the next pipeline run.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
import time
from collections import defaultdict
from pathlib import Path


SHARD_RE = re.compile(r"^it-timings-shard-(\d+)\.json$")
STORED_RE = re.compile(r"^run-(.+)-shard-(\d+)\.json$")


def sanitize_run_id(run_id: str) -> str:
    sanitized = re.sub(r"[^A-Za-z0-9._-]+", "_", run_id.strip())
    return sanitized or time.strftime("%Y%m%d%H%M%S")


def default_run_id() -> str:
    return os.environ.get("BITBUCKET_BUILD_NUMBER") or time.strftime("%Y%m%d%H%M%S")


def discover_artifacts(artifacts_dir: Path) -> list[tuple[int, dict, Path]]:
    found: list[tuple[int, dict, Path]] = []
    if not artifacts_dir.is_dir():
        print(f"warning: artifact directory does not exist: {artifacts_dir}", file=sys.stderr)
        return found
    for path in sorted(artifacts_dir.glob("it-timings-shard-*.json")):
        match = SHARD_RE.match(path.name)
        if not match:
            continue
        try:
            payload = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError) as exc:
            print(f"warning: ignoring unreadable timing artifact {path}: {exc}", file=sys.stderr)
            continue
        timings = payload.get("timings") if isinstance(payload, dict) else None
        if not isinstance(timings, dict) or not timings:
            print(f"warning: ignoring timing artifact without timings: {path}", file=sys.stderr)
            continue
        found.append((int(match.group(1)), payload, path))
    return found


def stored_runs(timings_dir: Path) -> dict[str, list[Path]]:
    grouped: dict[str, list[Path]] = defaultdict(list)
    for path in timings_dir.glob("run-*-shard-*.json"):
        match = STORED_RE.match(path.name)
        if match:
            grouped[match.group(1)].append(path)
    return grouped


def run_sort_key(run_id: str, paths: list[Path]) -> tuple[int, int, float]:
    if run_id.isdigit():
        return (0, int(run_id), 0.0)
    try:
        latest_mtime = max(path.stat().st_mtime for path in paths)
    except OSError:
        latest_mtime = 0.0
    return (1, 0, latest_mtime)


def prune_runs(timings_dir: Path, keep: int) -> int:
    grouped = stored_runs(timings_dir)
    ordered = sorted(grouped.items(), key=lambda item: run_sort_key(item[0], item[1]))
    remove = ordered[:-keep] if keep > 0 else ordered
    removed = 0
    for run_id, paths in remove:
        for path in paths:
            try:
                path.unlink()
                removed += 1
            except OSError as exc:
                print(f"warning: cannot remove old timing file {path}: {exc}", file=sys.stderr)
        print(f"Pruned old timing run {run_id}")
    return removed


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--artifacts-dir", type=Path, default=Path("target"))
    parser.add_argument("--timings-dir", type=Path, default=Path(".ci-cache/it-timings"))
    parser.add_argument("--run-id", default=default_run_id())
    parser.add_argument("--keep", type=int, default=5)
    args = parser.parse_args()

    if args.keep < 1:
        parser.error("--keep must be >= 1")

    run_id = sanitize_run_id(args.run_id)
    artifacts = discover_artifacts(args.artifacts_dir)
    if not artifacts:
        print(
            f"No IT timing artifacts found in {args.artifacts_dir}; keeping existing timings history.",
            file=sys.stderr,
        )
        return 0

    timings_dir = args.timings_dir
    timings_dir.mkdir(parents=True, exist_ok=True)

    # A rerun with the same build number replaces all of its shard snapshots.
    for old in timings_dir.glob(f"run-{run_id}-shard-*.json"):
        old.unlink()

    for shard, payload, source in artifacts:
        target = timings_dir / f"run-{run_id}-shard-{shard}.json"
        target.write_text(json.dumps(payload, indent=2, sort_keys=True) + "\n", encoding="utf-8")
        print(f"Stored shard {shard} timing artifact from {source} -> {target}")

    prune_runs(timings_dir, args.keep)
    grouped = stored_runs(timings_dir)
    total_files = sum(len(paths) for paths in grouped.values())
    print(
        f"Stored {len(artifacts)} shard timing artifact(s) for run {run_id}; "
        f"retained {len(grouped)} run(s) with {total_files} file(s) in {timings_dir}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
