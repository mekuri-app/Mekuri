#!/usr/bin/env python3
"""Extract Macrobenchmark JSON results into a CI-readable Markdown summary."""

from __future__ import annotations

import argparse
import json
from pathlib import Path
from typing import Any


def benchmark_results(root: Path, class_name: str) -> list[tuple[Path, dict[str, Any], dict[str, Any]]]:
    matches: list[tuple[Path, dict[str, Any], dict[str, Any]]] = []
    for path in sorted(root.rglob("*.json")):
        try:
            document = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, UnicodeDecodeError, json.JSONDecodeError):
            continue
        if not isinstance(document, dict) or not isinstance(document.get("benchmarks"), list):
            continue
        for result in document["benchmarks"]:
            if isinstance(result, dict) and result.get("className") == class_name:
                matches.append((path, document.get("context", {}), result))
    return matches


def format_value(value: Any) -> str:
    if isinstance(value, (int, float)):
        return f"{value:.2f}"
    return "—"


def render_summary(
    label: str,
    class_name: str,
    matches: list[tuple[Path, dict[str, Any], dict[str, Any]]],
) -> tuple[str, dict[str, Any]]:
    if not matches:
        raise ValueError(f"No Macrobenchmark JSON result found for {class_name}")

    context = next((ctx for _, ctx, _ in matches if isinstance(ctx, dict)), {})
    build = context.get("build", {}) if isinstance(context, dict) else {}
    version = build.get("version", {}) if isinstance(build, dict) else {}
    device = build.get("model", "unknown device") if isinstance(build, dict) else "unknown device"
    sdk = version.get("sdk", "unknown API") if isinstance(version, dict) else "unknown API"

    lines = [
        f"## {label.title()} startup benchmark",
        "",
        f"- Benchmark class: `{class_name}`",
        f"- Emulator: `{device}`, API `{sdk}`",
        "- Compilation: `CompilationMode.None` (no compilation applied by the benchmark)",
        "",
        "| Metric | Median | Min | Max | P50 | P90 | P95 | P99 |",
        "| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |",
    ]
    raw_results: list[dict[str, Any]] = []
    for source, result_context, result in matches:
        raw_results.append({"source": str(source), "context": result_context, "benchmark": result})
        for metric_name, values in sorted((result.get("metrics") or {}).items()):
            if not isinstance(values, dict):
                continue
            lines.append(
                "| `{}` | {} | {} | {} | — | — | — | — |".format(
                    metric_name,
                    format_value(values.get("median")),
                    format_value(values.get("minimum")),
                    format_value(values.get("maximum")),
                ),
            )
        for metric_name, values in sorted((result.get("sampledMetrics") or {}).items()):
            if not isinstance(values, dict):
                continue
            lines.append(
                "| `{}` | — | — | — | {} | {} | {} | {} |".format(
                    metric_name,
                    format_value(values.get("P50")),
                    format_value(values.get("P90")),
                    format_value(values.get("P95")),
                    format_value(values.get("P99")),
                ),
            )

    if len(lines) == 8:
        lines.append(
            "| No metric values were included in the result file. | — | — | — | — | — | — | — |",
        )
    lines.extend([
        "",
        "Values are Macrobenchmark output for this emulator run, not real-device measurements. "
        "Trace-section values are in milliseconds; other units are encoded in each metric name.",
        "",
    ])
    return "\n".join(lines), {"context": context, "benchmarks": raw_results}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True, help="Macrobenchmark JSON output directory")
    parser.add_argument("--class-name", required=True, help="Fully qualified Macrobenchmark class")
    parser.add_argument("--label", required=True, help="Cold or warm label")
    parser.add_argument("--json-output", type=Path, required=True, help="Copy of selected raw benchmark data")
    parser.add_argument("--markdown-output", type=Path, required=True, help="Rendered Markdown summary")
    args = parser.parse_args()

    matches = benchmark_results(args.root, args.class_name)
    try:
        markdown, raw = render_summary(args.label, args.class_name, matches)
    except ValueError as error:
        print(f"ERROR: {error}; searched {args.root}")
        return 1

    args.json_output.parent.mkdir(parents=True, exist_ok=True)
    args.markdown_output.parent.mkdir(parents=True, exist_ok=True)
    args.json_output.write_text(json.dumps(raw, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    args.markdown_output.write_text(markdown, encoding="utf-8")
    print(markdown)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
