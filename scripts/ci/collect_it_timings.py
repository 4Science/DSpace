#!/usr/bin/env python3
"""Collect per-class Integration Test durations from Failsafe XML reports."""

from __future__ import annotations

import argparse
import json
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


REPORT_MARKER = "/target/failsafe-reports/"


def collect(reports_root: Path) -> dict[str, float]:
    timings: dict[str, float] = {}
    for path in reports_root.rglob("TEST-*.xml"):
        posix = path.as_posix()
        if REPORT_MARKER not in posix:
            continue
        module = posix.split(REPORT_MARKER, 1)[0]
        # Keep the module relative to the repository root even when the
        # reports root is absolute.
        try:
            rel = path.relative_to(reports_root).as_posix()
            module = rel.split(REPORT_MARKER, 1)[0]
        except ValueError:
            pass
        fqn = path.name[len("TEST-"):-len(".xml")]
        try:
            root = ET.parse(path).getroot()
        except ET.ParseError as exc:
            print(f"warning: cannot parse {path}: {exc}", file=sys.stderr)
            continue
        seconds = 0.0
        for testcase in root.iter("testcase"):
            try:
                seconds += float(testcase.attrib.get("time", "0") or 0)
            except ValueError:
                continue
        key = f"{module}::{fqn}"
        timings[key] = round(timings.get(key, 0.0) + seconds, 3)
    return timings


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--reports-root", type=Path, default=Path("."))
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()

    timings = collect(args.reports_root.resolve())
    args.output.parent.mkdir(parents=True, exist_ok=True)
    payload = {"source": "failsafe-xml", "timings": timings}
    args.output.write_text(json.dumps(payload, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print(f"Collected {len(timings)} class/module timings into {args.output}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
