#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
# SPDX-License-Identifier: AGPL-3.0-or-later
"""
Compares Macrobenchmark results (*-benchmarkData.json of :benchmark) with the performance budgets of SPEC §13 and
prints a Markdown table (also to $GITHUB_STEP_SUMMARY on GitHub Actions).

    scripts/benchmark/check-budgets.py [--enforce] <benchmarkData.json or directory>...

Budgets only mean something on a real mid-range phone (Pixel 7a class). On an emulator without GPU (CI) the table is
for information; there the script always exits 0. With --enforce (scripts/benchmark/run.sh on a device) it exits 1
when a measured budget is exceeded. Budgets whose benchmark did not run are listed as "not measured".
"""
import argparse
import json
import os
import re
import sys
from pathlib import Path

# SPEC §13. "benchmark" is a regular expression over "Class.test[parameters]" (the parameters as JUnit prints them,
# for example "100,000" with the device's grouping); "statistic" is median/minimum/maximum of a metric or
# P50/P90/P95/P99 of a sampled metric; "max" is in the metric's unit.
BUDGETS = [
    {
        "title": "Cold start → cached timeline (100 000 photos, Baseline Profile)",
        "benchmark": r"^StartupBenchmark\.startup\[COLD_BaselineProfile\]$",
        "metric": "timeToFullDisplayMs",
        "statistic": "median",
        "max": 1000,
    },
    {
        "title": "Timeline fling: frame CPU time P95 (100 000 photos)",
        "benchmark": r"^GridBenchmark\.fling\[RECYCLER_VIEW_100\D?000\]$",
        "metric": "frameDurationCpuMs",
        "statistic": "P95",
        "max": 8,
    },
    {
        "title": "Timeline pinch: frame CPU time P95 (100 000 photos)",
        "benchmark": r"^GridBenchmark\.pinch\[RECYCLER_VIEW_100\D?000\]$",
        "metric": "frameDurationCpuMs",
        "statistic": "P95",
        "max": 8,
    },
    {
        # Macrobenchmark has no PSS; anonymous RSS (Java and native heap, no mapped files) is the closest.
        "title": "Memory while scrolling: anonymous RSS in MB (100 000 photos)",
        "benchmark": r"^GridBenchmark\.fling\[RECYCLER_VIEW_100\D?000\]$",
        "metric": "memoryRssAnonMaxKb",
        "statistic": "median",
        "max": 300 * 1024,
        "scale": 1 / 1024,
    },
    {
        "title": "Tap → viewer shows the 1024 preview, cached (Baseline Profile)",
        "benchmark": r"^ViewerBenchmark\.open\[BaselineProfile\]$",
        "metric": "PhotosViewerOpenMaxMs",
        "statistic": "median",
        "max": 150,
    },
]


def result_files(paths):
    for path in map(Path, paths):
        if path.is_dir():
            yield from sorted(path.rglob("*benchmarkData.json"))
        elif path.is_file():
            yield path


def load(paths):
    """{"Class.test[params]": benchmark} over all files; the device model of the last file."""
    results, device = {}, None
    for path in result_files(paths):
        data = json.loads(path.read_text(encoding="utf-8"))
        device = data.get("context", {}).get("build", {}).get("model", device)
        for benchmark in data.get("benchmarks", []):
            name = benchmark["className"].rsplit(".", 1)[-1] + "." + benchmark["name"]
            results[name] = benchmark
    return results, device


def value(benchmark, metric, statistic):
    for group in ("metrics", "sampledMetrics"):
        stats = benchmark.get(group, {}).get(metric)
        if stats is not None and statistic in stats:
            return stats[statistic]
    return None


def check(results):
    """Rows of (title, benchmark, measured, budget, ok) for every budget; measured is None when it did not run."""
    rows = []
    for budget in BUDGETS:
        pattern = re.compile(budget["benchmark"])
        matches = [name for name in results if pattern.search(name)]
        scale = budget.get("scale", 1)
        limit = budget["max"] * scale
        if not matches:
            rows.append((budget["title"], budget["benchmark"], None, limit, None))
            continue
        for name in matches:
            measured = value(results[name], budget["metric"], budget["statistic"])
            if measured is None:
                rows.append((budget["title"], name, None, limit, None))
            else:
                rows.append((budget["title"], name, measured * scale, limit, measured * scale <= limit))
    return rows


def table(rows, device):
    lines = [
        f"### Performance budgets (SPEC §13) on {device or 'unknown device'}",
        "",
        "| Budget | Benchmark | Measured | Budget | |",
        "|---|---|---|---|---|",
    ]
    for title, name, measured, limit, ok in rows:
        shown = "not measured" if measured is None else f"{measured:.1f}"
        mark = "" if ok is None else ("✅" if ok else "❌")
        lines.append(f"| {title} | `{name}` | {shown} | < {limit:g} | {mark} |")
    return "\n".join(lines) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--enforce", action="store_true", help="exit 1 when a measured budget is exceeded")
    parser.add_argument("results", nargs="+", help="benchmarkData.json files or directories with them")
    args = parser.parse_args()

    results, device = load(args.results)
    if not results:
        print("No Macrobenchmark results found in " + " ".join(args.results), file=sys.stderr)
        return 1 if args.enforce else 0
    rows = check(results)
    output = table(rows, device)
    print(output)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as file:
            file.write(output)
    failed = [row for row in rows if row[4] is False]
    return 1 if args.enforce and failed else 0


if __name__ == "__main__":
    sys.exit(main())
