#!/usr/bin/env python3
"""Compare R7/R8 frame and memory metrics from the same populated-library journey."""

# KMK -->
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path


METRICS = (
    ("Frame p50", "frame_p50_ms", "ms"),
    ("Frame p95", "frame_p95_ms", "ms"),
    ("Frame p99", "frame_p99_ms", "ms"),
    ("Frames over refresh budget", "frames_over_refresh_budget_percent", "%"),
    ("Process PSS at end", "process_pss_kb", "KB"),
    ("Native heap allocated at end", "native_heap_allocated_bytes", "bytes"),
    ("Library scroll workload", "phase_library_scroll_ms", "ms"),
    ("Manga details workload", "phase_details_ms", "ms"),
    ("Tab navigation workload", "phase_navigation_ms", "ms"),
    ("Background / resume", "phase_background_resume_ms", "ms"),
    ("Activity recreation", "phase_activity_recreation_ms", "ms"),
    ("Journey elapsed", "elapsed_ms", "ms"),
)


def metric_value(payload: dict, key: str):
    if key.startswith("phase_"):
        phase_name = key.removeprefix("phase_").removesuffix("_ms") + "_ms"
        return payload.get("phase_timings_ms", {}).get(phase_name)
    return payload.get(key)


def compare(baseline: dict, candidate: dict) -> dict:
    baseline_hz = baseline.get("refresh_rate_hz")
    candidate_hz = candidate.get("refresh_rate_hz")
    results = {}
    for label, key, unit in METRICS:
        base = metric_value(baseline, key)
        current = metric_value(candidate, key)
        delta_percent = None
        if base not in (None, 0) and current is not None:
            delta_percent = round((current / base - 1) * 100, 2)
        results[key] = {
            "label": label,
            "unit": unit,
            "r7": base,
            "r8": current,
            "r8_vs_r7_percent": delta_percent,
        }
    same_workload = all(
        baseline.get(key) == candidate.get(key)
        for key in ("scenario", "fixture_manga_count", "fixture_chapter_count")
    )
    return {
        "method": "Android FrameMetrics during one identical instrumented journey per version on the same CI emulator",
        "scenario": baseline.get("scenario"),
        "fixture_manga_count": baseline.get("fixture_manga_count"),
        "r8_fixture_manga_count": candidate.get("fixture_manga_count"),
        "fixture_chapter_count": baseline.get("fixture_chapter_count"),
        "r8_fixture_chapter_count": candidate.get("fixture_chapter_count"),
        "same_workload": same_workload,
        "r7_refresh_rate_hz": baseline_hz,
        "r8_refresh_rate_hz": candidate_hz,
        "same_refresh_rate": baseline_hz == candidate_hz,
        "r7_frame_count": baseline.get("frame_count"),
        "r8_frame_count": candidate.get("frame_count"),
        "metrics": results,
    }


def display(value: int | float | None, unit: str) -> str:
    return "n/a" if value is None else f"{value:g} {unit}".strip()


def compact_notice(result: dict) -> str:
    metrics = result["metrics"]

    def metric(key: str) -> str:
        item = metrics[key]
        return f"R7 {display(item['r7'], item['unit'])} / R8 {display(item['r8'], item['unit'])}"

    return (
        f"same_workload={str(result['same_workload']).lower()}; "
        f"refresh_hz=R7 {result['r7_refresh_rate_hz']} / R8 {result['r8_refresh_rate_hz']}; "
        f"frames=R7 {result['r7_frame_count']} / R8 {result['r8_frame_count']}; "
        f"frame_p95={metric('frame_p95_ms')}; "
        f"over_refresh_budget={metric('frames_over_refresh_budget_percent')}; "
        f"end_pss={metric('process_pss_kb')}; "
        f"scroll={metric('phase_library_scroll_ms')}; "
        f"navigation={metric('phase_navigation_ms')}"
    )


def render(result: dict, r7_sha: str, r8_sha: str) -> str:
    lines = [
        "# R7 vs R8 populated-library interaction profile",
        "",
        "The same Android instrumentation journey seeded a disposable 160-manga / 2,240-chapter library with generated local covers, scrolled the library, opened a manga detail, navigated Library/Updates/Browse/More, backgrounded and resumed, and recreated the activity. Android `Window.FrameMetrics` were collected during the journey on the CI emulator. This is one run per version, not a physical-device or statistically powered result.",
        "",
        f"- R7 commit: `{r7_sha}`; frame samples: {result['r7_frame_count']}.",
        f"- R8 commit: `{r8_sha}`; frame samples: {result['r8_frame_count']}.",
        f"- Emulator refresh rate: R7 {result['r7_refresh_rate_hz']} Hz; R8 {result['r8_refresh_rate_hz']} Hz; same rate: `{str(result['same_refresh_rate']).lower()}`.",
        f"- Fixture workload matches: `{str(result['same_workload']).lower()}` (R7 {result['fixture_manga_count']} manga / {result['fixture_chapter_count']} chapters; R8 {result['r8_fixture_manga_count']} manga / {result['r8_fixture_chapter_count']} chapters).",
        "- Phase timings are end-to-end UI Automator action durations (including automation and idle waits), not isolated app CPU or rendering durations.",
        "- A frame over the refresh budget is a simple `TOTAL_DURATION > 1 / refresh_rate` count, not Android's full FrameTimeline jank classification.",
        "- Process PSS and native-heap allocation are end-of-journey snapshots; they are not peak memory or retained-heap attribution.",
        "",
        "| Metric | R7 | R8 | R8 vs R7 |",
        "|---|---:|---:|---:|",
    ]
    for metric in result["metrics"].values():
        delta = metric["r8_vs_r7_percent"]
        lines.append(
            f"| {metric['label']} | {display(metric['r7'], metric['unit'])} | "
            f"{display(metric['r8'], metric['unit'])} | {'n/a' if delta is None else f'{delta:+.2f}%'} |",
        )
    lines.extend(
        [
            "",
            "The fixture is generated only in the `.dev` test app and removed by the test; it does not modify production data. This synthetic journey does not replace testing with owner-provided real libraries, installed APK extensions, actual reader chapters, or physical 60/90/120 Hz devices.",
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
        message = compact_notice(result)
        message = message.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
        print(f"::notice title=R7-R8 populated-library journey::{message}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
# KMK <--
