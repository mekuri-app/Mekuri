#!/usr/bin/env python3
"""Compare R7/R8 frame and memory metrics from the same populated-library journey."""

# KMK -->
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path


METRICS = (
    ("Frame p50", "frame_p50_ms", "frame_p50_ms", "ms", None),
    ("Frame p90", "frame_p90_ms", "frame_p90_ms", "ms", None),
    ("Frame p95", "frame_p95_ms", "frame_p95_ms", "ms", None),
    ("Frame p99", "frame_p99_ms", "frame_p99_ms", "ms", None),
    ("Android frame deadline p50", "frame_android_deadline_p50_ms", "frame_android_deadline_p50_ms", "ms", None),
    ("Android frame deadline p95", "frame_android_deadline_p95_ms", "frame_android_deadline_p95_ms", "ms", None),
    ("Frames over nominal budget but within Android deadline", "frames_over_nominal_budget_within_android_deadline_percent", "frames_over_nominal_budget_within_android_deadline_percent", "%", None),
    ("Frame unknown-delay p95", "frame_unknown_delay_p95_ms", "frame_unknown_delay_p95_ms", "ms", None),
    ("Frame input-handling p95", "frame_input_handling_p95_ms", "frame_input_handling_p95_ms", "ms", None),
    ("Frame animation p95", "frame_animation_p95_ms", "frame_animation_p95_ms", "ms", None),
    ("Frame layout/measure p95", "frame_layout_measure_p95_ms", "frame_layout_measure_p95_ms", "ms", None),
    ("Frame draw p95", "frame_draw_p95_ms", "frame_draw_p95_ms", "ms", None),
    ("Frame sync p95", "frame_sync_p95_ms", "frame_sync_p95_ms", "ms", None),
    ("Frame command-issue p95", "frame_command_issue_p95_ms", "frame_command_issue_p95_ms", "ms", None),
    ("Frame swap-buffers p95", "frame_swap_buffers_p95_ms", "frame_swap_buffers_p95_ms", "ms", None),
    ("Frames over nominal refresh budget", "frames_over_refresh_budget_percent", "frames_over_refresh_budget_percent", "%", None),
    ("Android deadline janky frames", "android_deadline_janky_percent", "android_deadline_janky_percent", "%", None),
    ("Process PSS at end", "process_pss_kb", "process_pss_kb", "KB", None),
    ("Native heap allocated at end", "native_heap_allocated_bytes", "native_heap_allocated_bytes", "bytes", None),
    ("Library scroll workload", "phase_library_scroll_ms", "phase_library_scroll_ms", "ms", None),
    ("Manga details workload", "phase_details_ms", "phase_details_ms", "ms", None),
    ("Tab navigation workload", "phase_navigation_ms", "phase_navigation_ms", "ms", None),
    ("Background resume", "phase_background_resume_ms", "phase_background_resume_ms", "ms", None),
    ("Activity recreation", "phase_activity_recreation_ms", "phase_activity_recreation_ms", "ms", None),
    ("Library scroll frame p95", "phase_library_scroll_frame_p95_ms", "frame_p95_ms", "ms", "library_scroll"),
    ("Library scroll deadline jank", "phase_library_scroll_android_deadline_janky_percent", "android_deadline_janky_percent", "%", "library_scroll"),
    ("Library scroll Android deadline p95", "phase_library_scroll_frame_android_deadline_p95_ms", "frame_android_deadline_p95_ms", "ms", "library_scroll"),
    ("Library scroll nominal overrun within deadline", "phase_library_scroll_frames_over_nominal_budget_within_android_deadline_percent", "frames_over_nominal_budget_within_android_deadline_percent", "%", "library_scroll"),
    ("Manga details frame p95", "phase_details_frame_p95_ms", "frame_p95_ms", "ms", "details"),
    ("Manga details deadline jank", "phase_details_android_deadline_janky_percent", "android_deadline_janky_percent", "%", "details"),
    ("Navigation frame p95", "phase_navigation_frame_p95_ms", "frame_p95_ms", "ms", "navigation"),
    ("Navigation deadline jank", "phase_navigation_android_deadline_janky_percent", "android_deadline_janky_percent", "%", "navigation"),
    ("Background/resume frame p95", "phase_background_resume_frame_p95_ms", "frame_p95_ms", "ms", "background_resume"),
    ("Background/resume deadline jank", "phase_background_resume_android_deadline_janky_percent", "android_deadline_janky_percent", "%", "background_resume"),
    ("Activity recreation frame p95", "phase_activity_recreation_frame_p95_ms", "frame_p95_ms", "ms", "activity_recreation"),
    ("Activity recreation deadline jank", "phase_activity_recreation_android_deadline_janky_percent", "android_deadline_janky_percent", "%", "activity_recreation"),
)

FRAME_STAGE_METRICS = (
    ("unknown_delay", "Unknown-delay"),
    ("input_handling", "Input-handling"),
    ("animation", "Animation"),
    ("layout_measure", "Layout/measure"),
    ("draw", "Draw"),
    ("sync", "Sync"),
    ("command_issue", "Command-issue"),
    ("swap_buffers", "Swap-buffers"),
)
METRICS += tuple(
    (
        f"{phase_label} {stage_label.lower()} p95",
        f"phase_{phase}_{field}_p95_ms",
        f"frame_{field}_p95_ms",
        "ms",
        phase,
    )
    for phase, phase_label in (("library_scroll", "Library scroll"), ("details", "Manga details"))
    for field, stage_label in FRAME_STAGE_METRICS
)

PHASE_LABELS = {
    "library_scroll": "Library scroll",
    "details": "Manga details",
    "navigation": "Navigation",
    "background_resume": "Background/resume",
    "activity_recreation": "Activity recreation",
}
METRICS += tuple(
    (f"{label} frame samples", f"phase_{phase}_frame_count", "frame_count", "frames", phase)
    for phase, label in PHASE_LABELS.items()
) + tuple(
    (f"{label} frame {percentile.upper()}", f"phase_{phase}_frame_{percentile}_ms", f"frame_{percentile}_ms", "ms", phase)
    for phase, label in PHASE_LABELS.items()
    for percentile in ("p50", "p90", "p99")
)


def metric_value(payload: dict, key: str, phase: str | None = None):
    if phase is not None:
        return payload.get("phase_frame_metrics", {}).get(phase, {}).get(key)
    if key.startswith("phase_"):
        phase_name = key.removeprefix("phase_").removesuffix("_ms") + "_ms"
        return payload.get("phase_timings_ms", {}).get(phase_name)
    return payload.get(key)


def compare(baseline: dict, candidate: dict) -> dict:
    baseline_hz = baseline.get("refresh_rate_hz")
    candidate_hz = candidate.get("refresh_rate_hz")
    results = {}
    for label, result_key, source_key, unit, phase in METRICS:
        base = metric_value(baseline, source_key, phase)
        current = metric_value(candidate, source_key, phase)
        delta_percent = None
        if base not in (None, 0) and current is not None:
            delta_percent = round((current / base - 1) * 100, 2)
        results[result_key] = {
            "label": label,
            "unit": unit,
            "r7": base,
            "r8": current,
            "r8_vs_r7_percent": delta_percent,
        }
    same_workload = all(
        baseline.get(key) == candidate.get(key)
        for key in ("scenario", "fixture_manga_count", "fixture_chapter_count", "journey_repetitions")
    )
    return {
        "method": "Android FrameMetrics during three repetitions of one identical instrumented journey per version on the same CI emulator",
        "scenario": baseline.get("scenario"),
        "fixture_manga_count": baseline.get("fixture_manga_count"),
        "r8_fixture_manga_count": candidate.get("fixture_manga_count"),
        "fixture_chapter_count": baseline.get("fixture_chapter_count"),
        "r8_fixture_chapter_count": candidate.get("fixture_chapter_count"),
        "r7_journey_repetitions": baseline.get("journey_repetitions"),
        "r8_journey_repetitions": candidate.get("journey_repetitions"),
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
        f"android_deadline_jank={metric('android_deadline_janky_percent')}; "
        f"deadline_p95={metric('frame_android_deadline_p95_ms')}; "
        f"nominal_overrun_within_deadline={metric('frames_over_nominal_budget_within_android_deadline_percent')}; "
        f"scroll_p95={metric('phase_library_scroll_frame_p95_ms')}; "
        f"scroll_deadline_jank={metric('phase_library_scroll_android_deadline_janky_percent')}; "
        f"scroll_deadline_p95={metric('phase_library_scroll_frame_android_deadline_p95_ms')}; "
        f"scroll_nominal_overrun_within_deadline={metric('phase_library_scroll_frames_over_nominal_budget_within_android_deadline_percent')}; "
        f"scroll_layout_draw_p95={metric('phase_library_scroll_layout_measure_p95_ms')} / {metric('phase_library_scroll_draw_p95_ms')}; "
        f"scroll_sync_swap_p95={metric('phase_library_scroll_sync_p95_ms')} / {metric('phase_library_scroll_swap_buffers_p95_ms')}; "
        f"phase_frame_p95_ms="
        + ",".join(
            f"{phase}=R7 {display(metrics[f'phase_{phase}_frame_p95_ms']['r7'], 'ms')} / "
            f"R8 {display(metrics[f'phase_{phase}_frame_p95_ms']['r8'], 'ms')}"
            for phase in ("library_scroll", "details", "navigation", "background_resume", "activity_recreation")
        )
        + "; phase_deadline_jank="
        + ",".join(
            f"{phase}=R7 {display(metrics[f'phase_{phase}_android_deadline_janky_percent']['r7'], '%')} / "
            f"R8 {display(metrics[f'phase_{phase}_android_deadline_janky_percent']['r8'], '%')}"
            for phase in ("library_scroll", "details", "navigation", "background_resume", "activity_recreation")
        )
        + "; "
        f"end_pss={metric('process_pss_kb')}; "
        f"scroll={metric('phase_library_scroll_ms')}; "
        f"navigation={metric('phase_navigation_ms')}"
    )


def render(result: dict, r7_sha: str, r8_sha: str) -> str:
    lines = [
        "# R7 vs R8 populated-library interaction profile",
        "",
        "Each app version seeded the same disposable 160-manga / 2,240-chapter library with generated local covers and completed three consecutive interaction repetitions on the same CI emulator. Library scrolling, tab navigation, background/resume, and activity recreation were measured every repetition. Manga details open/back was measured once per process to avoid destabilizing the subsequent repeated activity/task lifecycle workload. Android `Window.FrameMetrics` were collected only inside these action windows; phase wall times are the median of three UI Automator action durations. This is repeated within one app install/process per version, not three independent installs or a statistically powered physical-device result.",
        "",
        f"- R7 commit: `{r7_sha}`; frame samples: {result['r7_frame_count']}.",
        f"- R8 commit: `{r8_sha}`; frame samples: {result['r8_frame_count']}.",
        f"- Emulator refresh rate: R7 {result['r7_refresh_rate_hz']} Hz; R8 {result['r8_refresh_rate_hz']} Hz; same rate: `{str(result['same_refresh_rate']).lower()}`.",
        f"- Fixture/repetition workload matches: `{str(result['same_workload']).lower()}` (R7 {result['fixture_manga_count']} manga / {result['fixture_chapter_count']} chapters / {result['r7_journey_repetitions']} repetitions; R8 {result['r8_fixture_manga_count']} manga / {result['r8_fixture_chapter_count']} chapters / {result['r8_journey_repetitions']} repetitions).",
        "- Frame p50/p90/p95/p99 use nearest-rank percentiles over positive `FrameMetrics.TOTAL_DURATION` samples captured between phase callback barriers. Frames outside the timed interaction phases are excluded; system/UI Automator wait and input overhead within phases remain included. Per-phase samples from the three repetitions are pooled; only wall-clock phase times are medians across repetitions.",
        "- Nominal-budget exceedance is `TOTAL_DURATION > 1 / reported_refresh_rate`; Android deadline jank is `TOTAL_DURATION > FrameMetrics.DEADLINE` when the API 31+ metric is available. Deadline p50/p95 and frames that exceed the nominal budget but remain within Android's reported deadline are shown separately; this explains the metric gap but does not prove on-screen presentation timing. FrameMetrics layout/measure, draw, sync, command-issue and swap-buffers are per-window stage durations, not thread-attributed CPU/GPU timings.",
        "- Separate diagnostic-only Perfetto captures are attempted for R7 and R8 with SurfaceFlinger FrameTimeline plus sched/gfx/view events; they run after the paired FrameMetrics measurements to keep tracing overhead out of those numbers. See the CI artifact's `r7/scroll-trace` and `r8/scroll-trace` directories. Emulator-only; not a physical-device result.",
        "- Dropped FrameMetrics callbacks are instrumentation sample loss, not dropped display frames. Emulator GPU/display emulation and test automation can dominate results; callback instrumentation and repeated journeys add overhead.",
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
