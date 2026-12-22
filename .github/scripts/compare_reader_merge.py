#!/usr/bin/env python3
"""Compare generated high-resolution double-page reader workloads for R7 and R8."""

# KMK -->
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
from statistics import median


def compare(baseline: dict, candidate: dict) -> dict:
    same_workload = all(
        baseline.get(key) == candidate.get(key)
        for key in ("scenario", "repetitions", "page_width_px", "page_height_px", "center_margin_px")
    )

    def metrics(payload: dict) -> dict:
        return {
            "merge_median_ms": median(payload["merge_durations_ms"]),
            "encoded_page_bytes_median": median(payload["encoded_page_bytes"]),
            "pss_peak_observed_kb": payload["process_pss_peak_observed_kb"],
            "pss_peak_observed_delta_kb": payload["process_pss_peak_observed_delta_kb"],
            "native_heap_peak_observed_bytes": payload["native_heap_peak_observed_bytes"],
            "native_heap_peak_observed_delta_bytes": payload["native_heap_peak_observed_delta_bytes"],
        }

    r7 = metrics(baseline)
    r8 = metrics(candidate)
    return {
        "same_workload": same_workload,
        "r7_repetitions": baseline.get("repetitions"),
        "r8_repetitions": candidate.get("repetitions"),
        "r7_page_dimensions_px": [baseline.get("page_width_px"), baseline.get("page_height_px")],
        "r8_page_dimensions_px": [candidate.get("page_width_px"), candidate.get("page_height_px")],
        "r7": r7,
        "r8": r8,
        "image_quality_validated": bool(
            baseline.get("image_quality")
            and baseline.get("image_quality") == candidate.get("image_quality")
        ),
        "merge_time_delta_percent": percent_delta(r7["merge_median_ms"], r8["merge_median_ms"]),
        "pss_peak_observed_delta_percent": percent_delta(
            r7["pss_peak_observed_delta_kb"], r8["pss_peak_observed_delta_kb"]
        ),
        "native_heap_peak_observed_delta_percent": percent_delta(
            r7["native_heap_peak_observed_delta_bytes"], r8["native_heap_peak_observed_delta_bytes"]
        ),
    }


def percent_delta(baseline: float, candidate: float) -> float | None:
    if baseline == 0:
        return None
    return round((candidate / baseline - 1) * 100, 2)


def render(result: dict, r7_sha: str, r8_sha: str) -> str:
    def fmt(value: float | int | None, unit: str = "") -> str:
        return "n/a" if value is None else f"{value:g}{unit}"

    lines = [
        "# R7 vs R8 generated reader double-page workload",
        "",
        "The shared Android instrumentation harness generated three pairs of 1600×2400 ARGB pages per version, JPEG-merged each pair with a 24-pixel gutter, decoded the output, and checked output dimensions and representative color regions. This profiles CPU/memory behavior of the merge-and-decode path, not the full reader UI, page navigation, network loading, or GPU presentation.",
        "",
        f"- R7 commit: `{r7_sha}`; R8 commit: `{r8_sha}`.",
        f"- Same page dimensions and repetition count: `{str(result['same_workload']).lower()}`; image integrity checks passed on both versions: `{str(result['image_quality_validated']).lower()}`.",
        "- Each R7/R8 value is one test invocation with three sequential generated-page repetitions on the same CI emulator. PSS/native-heap values are sampled snapshots at test stages; they are not a guaranteed peak or device-independent memory attribution.",
        "",
        "| Metric | R7 | R8 | R8 vs R7 |",
        "|---|---:|---:|---:|",
        f"| Median merge time | {fmt(result['r7']['merge_median_ms'], ' ms')} | {fmt(result['r8']['merge_median_ms'], ' ms')} | {fmt(result['merge_time_delta_percent'], '%')} |",
        f"| Median encoded page size | {fmt(result['r7']['encoded_page_bytes_median'], ' bytes')} | {fmt(result['r8']['encoded_page_bytes_median'], ' bytes')} | n/a |",
        f"| Observed PSS high-water | {fmt(result['r7']['pss_peak_observed_kb'], ' KB')} | {fmt(result['r8']['pss_peak_observed_kb'], ' KB')} | n/a |",
        f"| PSS increase from test start | {fmt(result['r7']['pss_peak_observed_delta_kb'], ' KB')} | {fmt(result['r8']['pss_peak_observed_delta_kb'], ' KB')} | {fmt(result['pss_peak_observed_delta_percent'], '%')} |",
        f"| Native heap observed high-water | {fmt(result['r7']['native_heap_peak_observed_bytes'], ' bytes')} | {fmt(result['r8']['native_heap_peak_observed_bytes'], ' bytes')} | n/a |",
        f"| Native heap increase from test start | {fmt(result['r7']['native_heap_peak_observed_delta_bytes'], ' bytes')} | {fmt(result['r8']['native_heap_peak_observed_delta_bytes'], ' bytes')} | {fmt(result['native_heap_peak_observed_delta_percent'], '%')} |",
        "",
        "Generated pages contain no personal or user library data. The synthetic test exercises the existing bitmap merge implementation and output decoder; it does not establish a sustained real-chapter reader benchmark or production-device benefit.",
        "",
    ]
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

    result = compare(
        json.loads(args.baseline.read_text(encoding="utf-8")),
        json.loads(args.candidate.read_text(encoding="utf-8")),
    )
    args.json_output.parent.mkdir(parents=True, exist_ok=True)
    args.json_output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    markdown = render(result, args.baseline_sha, args.candidate_sha)
    args.markdown_output.parent.mkdir(parents=True, exist_ok=True)
    args.markdown_output.write_text(markdown, encoding="utf-8")
    print(markdown)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with Path(os.environ["GITHUB_STEP_SUMMARY"]).open("a", encoding="utf-8") as summary:
            summary.write(markdown)
    merge = result["r7"]["merge_median_ms"], result["r8"]["merge_median_ms"]
    pss = result["r7"]["pss_peak_observed_kb"], result["r8"]["pss_peak_observed_kb"]
    print(
        "::notice title=R7-R8 generated reader merge::"
        f"same_workload={str(result['same_workload']).lower()}; "
        f"merge_median_ms=R7 {merge[0]:g} / R8 {merge[1]:g}; "
        f"observed_peak_pss_kb=R7 {pss[0]:g} / R8 {pss[1]:g}; "
        f"image_quality_validated={str(result['image_quality_validated']).lower()}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
# KMK <--
