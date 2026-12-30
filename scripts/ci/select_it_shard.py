#!/usr/bin/env python3
"""Print a field of one integration-test shard from plan_it_shards.py output."""
import argparse
import json
import pathlib
import sys


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--matrix", required=True)
    parser.add_argument("--shard", required=True, type=int)
    parser.add_argument(
        "--field",
        default="it_test",
        choices=(
            "it_test",
            "modules",
            "label",
            "estimated_seconds",
            "estimated_test_seconds",
            "estimated_overhead_seconds",
        ),
    )
    args = parser.parse_args()

    entries = json.loads(pathlib.Path(args.matrix).read_text())
    entry = next((item for item in entries if int(item["shard"]) == args.shard), None)
    if entry is None:
        print(f"Shard {args.shard} not found in {args.matrix}", file=sys.stderr)
        return 1

    value = entry[args.field]
    if isinstance(value, list):
        print(",".join(value))
    else:
        print(value)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
