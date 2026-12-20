#!/usr/bin/env python3
"""Compare equivalent R7/R8 startup diagnostics without treating missing metrics as zero."""

# KMK -->
from __future__ import annotations

import argparse
import json
from pathlib import Path


METRICS = (
    ("AM TotalTime", "am_total_time_ms"),
    ("First displayed frame", "displayed_ms"),
    ("Main-interface-ready proxy", "main_interface_ready_ms"),
    ("Total PSS", "total_pss_kb"),
    ("Janky frames", "janky_frames"),
    ("Frame duration p95", "frame_p95_ms"),
)
GROUPS = (
    ("Cold process launches", "cold_process_launches"),
    ("Home resumes (not Macrobenchmark WARM launches)", "home_resumes"),
)


def read_report(path: Path) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))


def metric_value(report: dict, group: str, metric: str) -> tuple[int, float | int | None]:
    result = report.get("summaries", {}).get(group, {}).get(metric, {})
    return int(result.get("n", 0)), result.get("median")


def format_value(n: int, value: float | int | None) -> str:
    return "n/a (n=0)" if n == 0 or value is None else f"{value:g} (n={n})"


def compare(baseline: dict, candidate: dict) -> dict:
    output = {"method": "same Android 14 x86_64 emulator; fresh app install for each version", "groups": {}}
    for group_label, group_key in GROUPS:
        group = {}
        for label, metric in METRICS:
            base_n, base_value = metric_value(baseline, group_key, metric)
            candidate_n, candidate_value = metric_value(candidate, group_key, metric)
            delta_percent = None
            if base_value not in (None, 0) and candidate_value is not None:
                delta_percent = round((candidate_value / base_value - 1) * 100, 2)
            group[metric] = {
                "label": label,
                "baseline_n": base_n,
                "baseline_median": base_value,
                "candidate_n": candidate_n,
                "candidate_median": candidate_value,
                "candidate_vs_baseline_percent": delta_percent,
            }
        output["groups"][group_key] = {"label": group_label, "metrics": group}
    output["baseline_device"] = baseline.get("emulator_metadata", "")
    output["candidate_device"] = candidate.get("emulator_metadata", "")
    output["same_emulator_metadata"] = output["baseline_device"] == output["candidate_device"]
    return output


def render_markdown(result: dict, baseline_sha: str, candidate_sha: str) -> str:
    lines = [
        "# R7 vs R8 startup diagnostics (Android emulator)",
        "",
        "This comparison uses the same CI Android 14 x86_64 emulator, the same diagnostic script, and a fresh install for each version. It is emulator-only evidence, not a physical-device performance claim or an AndroidX Macrobenchmark result. R7 is installed and measured first; it is then uninstalled before R8 is installed, so these runs do not test an in-place user-data upgrade.",
        "",
        f"- R7 baseline commit: `{baseline_sha}`",
        f"- R8 candidate commit: `{candidate_sha}`",
        f"- Identical device metadata: `{str(result['same_emulator_metadata']).lower()}`",
        "- Negative change percentages indicate lower values for R8; they are descriptive only and do not establish statistical significance.",
        "",
    ]
    for _, group_key in GROUPS:
        group = result["groups"][group_key]
        lines.extend([f"## {group['label']}", "", "| Metric | R7 median | R8 median | R8 vs R7 |", "|---|---:|---:|---:|"])
        for metric in group["metrics"].values():
            percent = metric["candidate_vs_baseline_percent"]
            delta = "n/a" if percent is None else f"{percent:+.2f}%"
            lines.append(
                f"| {metric['label']} | {format_value(metric['baseline_n'], metric['baseline_median'])} | "
                f"{format_value(metric['candidate_n'], metric['candidate_median'])} | {delta} |",
            )
        lines.append("")
    lines.extend(
        [
            "Main-interface-ready is a tracing proxy, not proof of input latency. Missing values are reported as n/a, never as zero. The raw JSON and individual per-launch artifacts should be reviewed alongside this summary; emulator timing can be noisy and must not be generalized to physical devices.",
            "",
        ],
    )
    return "\n".join(lines)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", type=Path, required=True)
    parser.add_argument("--candidate", type=Path, required=True)
    parser.add_argument("--baseline-sha", required=True)
    parser.add_argument("--candidate-sha", required=True)
    parser.add_argument("--json-output", type=Path, required=True)
    parser.add_argument("--markdown-output", type=Path, required=True)
    args = parser.parse_args()

    result = compare(read_report(args.baseline), read_report(args.candidate))
    args.json_output.parent.mkdir(parents=True, exist_ok=True)
    args.json_output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    markdown = render_markdown(result, args.baseline_sha, args.candidate_sha)
    args.markdown_output.parent.mkdir(parents=True, exist_ok=True)
    args.markdown_output.write_text(markdown, encoding="utf-8")
    print(markdown)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
# KMK <--
