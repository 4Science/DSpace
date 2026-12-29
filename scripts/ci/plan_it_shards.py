#!/usr/bin/env python3
"""Plan balanced Integration Test shards from previous test timings.

The planner models the cost of a shard as:

    sum(test durations in shard) + sum(module startup for modules in shard)

so putting tests from two different modules in one shard pays the module
startup cost for both modules, while multiple tests from the same module only
pay it once. It uses a longest-processing-time initial assignment followed by
local moves/swaps to minimize the slowest shard.

The output is a JSON array suitable for GitHub Actions' matrix ``include``.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path


DEFAULT_MODULE_STARTUP_SECONDS = {
    "dspace-api": 20.0,
    "dspace-server-webapp": 30.0,
    "dspace/modules/server": 30.0,
    "dspace/modules/additions": 20.0,
}
DEFAULT_UNKNOWN_MODULE_STARTUP_SECONDS = 20.0
DEFAULT_CLASS_SECONDS = 1.0

PACKAGE_RE = re.compile(r"^\s*package\s+([A-Za-z_][\w.]*)\s*;", re.M)


def is_it_source(filename: str) -> bool:
    if not filename.endswith(".java"):
        return False
    stem = filename[:-5]
    if stem.startswith("Abstract"):
        return False
    return stem.startswith("IT") or stem.endswith("IT") or stem.endswith("ITCase")


def discover_tests(repo_root: Path) -> dict[str, tuple[str, ...]]:
    """Return FQN -> sorted tuple of modules containing that IT class."""
    classes: dict[str, set[str]] = defaultdict(set)
    for path in repo_root.rglob("*.java"):
        if "target" in path.parts or ".git" in path.parts:
            continue
        if not is_it_source(path.name):
            continue
        rel = path.relative_to(repo_root).as_posix()
        marker = "/src/test/java/"
        if marker not in rel:
            continue
        module = rel.split(marker, 1)[0]
        text = path.read_text(encoding="utf-8", errors="ignore")
        match = PACKAGE_RE.search(text)
        if not match:
            continue
        fqn = f"{match.group(1)}.{path.stem}"
        classes[fqn].add(module)
    return {fqn: tuple(sorted(modules)) for fqn, modules in sorted(classes.items())}


def load_timing_file(path: Path) -> dict[tuple[str, str], float]:
    """Load timings from our compact JSON format: module::fqn -> seconds."""
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        print(f"warning: ignoring timing file {path}: {exc}", file=sys.stderr)
        return {}
    raw = data.get("timings", {}) if isinstance(data, dict) else {}
    result: dict[tuple[str, str], float] = {}
    if not isinstance(raw, dict):
        return result
    for key, value in raw.items():
        if "::" not in key:
            continue
        module, fqn = key.split("::", 1)
        try:
            seconds = float(value)
        except (TypeError, ValueError):
            continue
        if seconds >= 0:
            result[(module, fqn)] = seconds
    return result


def load_timings(
    baseline: Path, timings_dir: Path | None
) -> dict[tuple[str, str], float]:
    merged = load_timing_file(baseline) if baseline.exists() else {}
    previous: dict[tuple[str, str], float] = {}
    if timings_dir and timings_dir.is_dir():
        for path in sorted(timings_dir.rglob("*.json")):
            for key, value in load_timing_file(path).items():
                previous[key] = max(previous.get(key, 0.0), value)
    merged.update(previous)
    return merged


def parse_module_startup(values: list[str] | None) -> dict[str, float]:
    startup = dict(DEFAULT_MODULE_STARTUP_SECONDS)
    for item in values or []:
        for pair in item.split(","):
            if not pair.strip():
                continue
            if "=" not in pair:
                raise SystemExit(f"invalid --module-startup entry: {pair!r}")
            module, seconds = pair.split("=", 1)
            startup[module.strip()] = float(seconds)
    return startup


def startup_for(module: str, startup: dict[str, float]) -> float:
    return startup.get(module, DEFAULT_UNKNOWN_MODULE_STARTUP_SECONDS)


def plan_shards(
    units: list[dict],
    shard_count: int,
    startup: dict[str, float],
) -> list[dict]:
    count = len(units)
    if count == 0:
        return [{"unit_ids": [], "load": 0.0} for _ in range(shard_count)]
    shard_count = max(1, min(shard_count, count))

    durations = [u["duration"] for u in units]
    module_times = [u["module_times"] for u in units]
    modules = [tuple(mt.keys()) for mt in module_times]

    shard_of = [0] * count
    shard_units: list[set[int]] = [set() for _ in range(shard_count)]
    module_counts: list[Counter] = [Counter() for _ in range(shard_count)]
    loads = [0.0] * shard_count

    def add_delta(unit_id: int, shard: int) -> float:
        delta = durations[unit_id]
        counts = module_counts[shard]
        for module in modules[unit_id]:
            if counts[module] == 0:
                delta += startup_for(module, startup)
        return delta

    def remove_delta(unit_id: int, shard: int) -> float:
        delta = -durations[unit_id]
        counts = module_counts[shard]
        for module in modules[unit_id]:
            if counts[module] == 1:
                delta -= startup_for(module, startup)
        return delta

    # Longest-processing-time initialization, charging module startup when the
    # first test of a module enters a shard.
    order = sorted(range(count), key=lambda i: (-durations[i], units[i]["fqn"]))
    for unit_id in order:
        best_shard = 0
        best_key = None
        for shard in range(shard_count):
            candidate = loads[shard] + add_delta(unit_id, shard)
            key = (candidate, len(shard_units[shard]), shard)
            if best_key is None or key < best_key:
                best_key = key
                best_shard = shard
        delta = add_delta(unit_id, best_shard)
        shard_units[best_shard].add(unit_id)
        shard_of[unit_id] = best_shard
        for module in modules[unit_id]:
            module_counts[best_shard][module] += 1
        loads[best_shard] += delta

    def objective(current_loads: list[float]) -> tuple[float, float, float]:
        high = max(current_loads)
        return (
            round(high, 6),
            round(sum(load * load for load in current_loads), 6),
            round(high - min(current_loads), 6),
        )

    def swap_loads(a: int, b: int, i: int, j: int) -> tuple[float, float]:
        # Remove i from a and add j; remove j from b and add i.
        delta_a = -durations[i] + durations[j]
        set_i = set(modules[i])
        set_j = set(modules[j])
        for module in set_i | set_j:
            old_a = module_counts[a][module]
            new_a = old_a - (1 if module in set_i else 0) + (1 if module in set_j else 0)
            if new_a > 0 and old_a == 0:
                delta_a += startup_for(module, startup)
            elif new_a == 0 and old_a > 0:
                delta_a -= startup_for(module, startup)

        delta_b = -durations[j] + durations[i]
        for module in set_i | set_j:
            old_b = module_counts[b][module]
            new_b = old_b - (1 if module in set_j else 0) + (1 if module in set_i else 0)
            if new_b > 0 and old_b == 0:
                delta_b += startup_for(module, startup)
            elif new_b == 0 and old_b > 0:
                delta_b -= startup_for(module, startup)
        return loads[a] + delta_a, loads[b] + delta_b

    def apply_swap(a: int, b: int, i: int, j: int, new_a: float, new_b: float) -> None:
        shard_units[a].remove(i)
        shard_units[b].remove(j)
        shard_units[a].add(j)
        shard_units[b].add(i)
        shard_of[i] = b
        shard_of[j] = a
        for module in modules[i]:
            module_counts[a][module] -= 1
            module_counts[b][module] += 1
        for module in modules[j]:
            module_counts[b][module] -= 1
            module_counts[a][module] += 1
        loads[a] = new_a
        loads[b] = new_b

    while True:
        current = objective(loads)
        best_kind = None
        best_data = None

        # Single-unit moves.
        for i in range(count):
            source = shard_of[i]
            remove = remove_delta(i, source)
            for target in range(shard_count):
                if target == source:
                    continue
                add = add_delta(i, target)
                new_source = loads[source] + remove
                new_target = loads[target] + add
                candidate_loads = list(loads)
                candidate_loads[source] = new_source
                candidate_loads[target] = new_target
                candidate = objective(candidate_loads)
                if candidate < current and (best_kind is None or candidate < best_data[0]):
                    best_kind = "move"
                    best_data = (candidate, i, source, target, new_source, new_target)
        if best_kind == "move":
            _, i, source, target, new_source, new_target = best_data
            shard_units[source].remove(i)
            shard_units[target].add(i)
            shard_of[i] = target
            for module in modules[i]:
                module_counts[source][module] -= 1
                module_counts[target][module] += 1
            loads[source] = new_source
            loads[target] = new_target
            continue

        # Pairwise swaps.
        for i in range(count):
            a = shard_of[i]
            for j in range(i + 1, count):
                b = shard_of[j]
                if a == b:
                    continue
                new_a, new_b = swap_loads(a, b, i, j)
                candidate_loads = list(loads)
                candidate_loads[a] = new_a
                candidate_loads[b] = new_b
                candidate = objective(candidate_loads)
                if candidate < current and (best_kind is None or candidate < best_data[0]):
                    best_kind = "swap"
                    best_data = (candidate, i, j, a, b, new_a, new_b)
        if best_kind == "swap":
            _, i, j, a, b, new_a, new_b = best_data
            apply_swap(a, b, i, j, new_a, new_b)
            continue
        break

    result = []
    for shard in range(shard_count):
        unit_ids = sorted(shard_units[shard], key=lambda idx: units[idx]["fqn"])
        result.append({"unit_ids": unit_ids, "load": loads[shard]})
    return result


def build_matrix(
    classes: dict[str, tuple[str, ...]],
    timings: dict[tuple[str, str], float],
    shard_count: int,
    startup: dict[str, float],
    default_seconds: float,
) -> list[dict]:
    units: list[dict] = []
    missing_timing: list[tuple[str, str]] = []
    for fqn, modules in sorted(classes.items()):
        module_times: dict[str, float] = {}
        for module in modules:
            key = (module, fqn)
            if key in timings:
                module_times[module] = round(timings[key], 3)
            else:
                module_times[module] = default_seconds
                missing_timing.append(key)
        units.append(
            {
                "fqn": fqn,
                "modules": modules,
                "module_times": module_times,
                "duration": round(sum(module_times.values()), 3),
            }
        )

    if missing_timing:
        print(
            f"warning: {len(missing_timing)} class/module timing(s) missing; "
            f"using {default_seconds}s fallback",
            file=sys.stderr,
        )

    planned = plan_shards(units, shard_count, startup)
    planned = sorted(planned, key=lambda shard: (-round(shard["load"], 6),
                                                  [units[i]["fqn"] for i in shard["unit_ids"]]))

    total = len(planned)
    matrix: list[dict] = []
    for index, shard in enumerate(planned, start=1):
        unit_ids = shard["unit_ids"]
        module_seconds: dict[str, float] = defaultdict(float)
        for unit_id in unit_ids:
            for module, seconds in units[unit_id]["module_times"].items():
                module_seconds[module] += seconds
        module_startup = {
            module: startup_for(module, startup)
            for module in sorted(module_seconds)
        }
        test_seconds = round(sum(module_seconds.values()), 3)
        startup_seconds = round(sum(module_startup.values()), 3)
        estimated_seconds = round(test_seconds + startup_seconds, 3)
        matrix.append(
            {
                "shard": index,
                "shard_count": total,
                "label": f"{index}/{total}",
                "it_test": ",".join(units[i]["fqn"] for i in unit_ids),
                "test_count": len(unit_ids),
                "estimated_seconds": estimated_seconds,
                "estimated_test_seconds": test_seconds,
                "estimated_startup_seconds": startup_seconds,
                "module_times": {
                    module: round(seconds, 3)
                    for module, seconds in sorted(module_seconds.items())
                },
                "module_startup": module_startup,
                "modules": sorted(module_seconds),
            }
        )

    assert sorted(
        fqn for entry in matrix for fqn in entry["it_test"].split(",")
    ) == sorted(classes), "planning error: IT classes were omitted or duplicated"
    return matrix


def print_summary(matrix: list[dict], shard_count: int) -> None:
    print(f"Planned {shard_count} integration-test shard(s):")
    for entry in matrix:
        modules = ", ".join(
            f"{module}={entry['module_times'][module]:.1f}s"
            f"+{entry['module_startup'][module]:.1f}s"
            for module in entry["modules"]
        )
        print(
            f"- shard {entry['label']}: est {entry['estimated_seconds']:.1f}s "
            f"(tests {entry['estimated_test_seconds']:.1f}s + "
            f"startup {entry['estimated_startup_seconds']:.1f}s), "
            f"{entry['test_count']} classes [{modules}]"
        )


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo-root", type=Path, default=Path("."))
    parser.add_argument("--baseline", type=Path, default=Path("scripts/ci/it-timings-baseline.json"))
    parser.add_argument("--timings-dir", type=Path, default=None)
    parser.add_argument("--shard-count", type=int, default=2)
    parser.add_argument("--output", type=Path, default=Path("/tmp/it-shard-matrix.json"))
    parser.add_argument(
        "--module-startup",
        action="append",
        help="Override module startup seconds, e.g. dspace-api=20,dspace-server-webapp=30",
    )
    parser.add_argument("--default-seconds", type=float, default=DEFAULT_CLASS_SECONDS)
    args = parser.parse_args()

    if args.shard_count < 1:
        parser.error("--shard-count must be >= 1")

    repo_root = args.repo_root.resolve()
    classes = discover_tests(repo_root)
    if not classes:
        parser.error(f"no IT classes found under {repo_root}")

    timings = load_timings(
        args.baseline if args.baseline.is_absolute() else repo_root / args.baseline,
        args.timings_dir,
    )
    matrix = build_matrix(
        classes,
        timings,
        args.shard_count,
        parse_module_startup(args.module_startup),
        args.default_seconds,
    )
    output = args.output
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(matrix, separators=(",", ":")), encoding="utf-8")
    print_summary(matrix, args.shard_count)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
