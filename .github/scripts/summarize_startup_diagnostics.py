#!/usr/bin/env python3
"""Summarize ActivityManager and frame diagnostics collected from an Android emulator."""

from __future__ import annotations

import argparse
import json
import os
import re
import statistics
from pathlib import Path


DURATION = re.compile(r"\+(?:(\d+)s)?(?:(\d+)ms)?")
SUMMARY_METRICS = (
    "am_total_time_ms",
    "am_wait_time_ms",
    "displayed_ms",
    "fully_drawn_ms",
    "main_interface_ready_ms",
    "migration_await_ms",
    "migration_step_count",
    "migration_duration_ms",
    "total_pss_kb",
    "total_rss_kb",
    "total_frames",
    "janky_frames",
    "frame_p50_ms",
    "frame_p90_ms",
    "frame_p95_ms",
    "frame_p99_ms",
)


def duration_ms(value: str) -> int | None:
    match = DURATION.search(value)
    if match is None or not any(match.groups()):
        return None
    seconds = int(match.group(1) or 0)
    millis = int(match.group(2) or 0)
    return seconds * 1000 + millis


def read_int(pattern: str, text: str) -> int | None:
    match = re.search(pattern, text, re.MULTILINE | re.IGNORECASE)
    if match is None:
        return None
    return int(match.group(1).replace(",", ""))


def parse_run(path: Path) -> dict:
    start = (path / "am-start.txt").read_text(encoding="utf-8", errors="replace")
    logcat_path = path / "logcat.txt"
    logcat = logcat_path.read_text(encoding="utf-8", errors="replace") if logcat_path.exists() else ""
    meminfo_path = path / "meminfo.txt"
    meminfo = meminfo_path.read_text(encoding="utf-8", errors="replace") if meminfo_path.exists() else ""
    gfxinfo_path = path / "gfxinfo.txt"
    gfxinfo = gfxinfo_path.read_text(encoding="utf-8", errors="replace") if gfxinfo_path.exists() else ""
    started = read_int(r"^(\d+)$", (path / "start-uptime-ms.txt").read_text().strip())
    ready = read_int(r"Mekuri\.MainInterfaceReady uptimeMs=(\d+)", logcat)
    displayed = None
    fully_drawn = None
    for line in logcat.splitlines():
        if "Displayed app.mekka.dev/" in line:
            displayed = duration_ms(line)
        if "Fully drawn app.mekka.dev/" in line:
            fully_drawn = duration_ms(line)
    status_match = re.search(r"^Status:\s*(\S+)", start, re.MULTILINE)
    launch_state_match = re.search(r"^LaunchState:\s*(\S+)", start, re.MULTILINE)
    migration_steps = [
        {"version": version, "duration_ms": int(duration)}
        for version, duration in re.findall(
            r"Mekuri\.Migration\.StepComplete version=([-\d.]+) durationMs=(\d+)",
            logcat,
        )
    ]
    return {
        "sample": path.name,
        "status": status_match.group(1) if status_match else None,
        "launch_state": launch_state_match.group(1) if launch_state_match else None,
        "am_total_time_ms": read_int(r"^TotalTime:\s*(\d+)", start),
        "am_wait_time_ms": read_int(r"^WaitTime:\s*(\d+)", start),
        "displayed_ms": displayed,
        "fully_drawn_ms": fully_drawn,
        "main_interface_ready_ms": ready - started if ready is not None and started is not None else None,
        "migration_await_ms": read_int(r"Mekuri\.Migration\.WaitComplete durationMs=(\d+)", logcat),
        "migration_steps": migration_steps,
        "migration_step_count": len(migration_steps),
        "migration_duration_ms": sum(step["duration_ms"] for step in migration_steps),
        "total_pss_kb": read_int(r"^\s*TOTAL\s+PSS:\s*([\d,]+)", meminfo),
        "total_rss_kb": read_int(r"^\s*TOTAL\s+RSS:\s*([\d,]+)", meminfo),
        "total_frames": read_int(r"^\s*Total frames rendered:\s*(\d+)", gfxinfo),
        "janky_frames": read_int(r"^\s*Janky frames:\s*(\d+)", gfxinfo),
        "frame_percentiles_ms": {
            f"p{percentile}": int(value)
            for percentile, value in re.findall(r"^\s*(50|90|95|99)th percentile:\s*(\d+)ms", gfxinfo, re.MULTILINE)
        },
        "frame_p50_ms": read_int(r"^\s*50th percentile:\s*(\d+)ms", gfxinfo),
        "frame_p90_ms": read_int(r"^\s*90th percentile:\s*(\d+)ms", gfxinfo),
        "frame_p95_ms": read_int(r"^\s*95th percentile:\s*(\d+)ms", gfxinfo),
        "frame_p99_ms": read_int(r"^\s*99th percentile:\s*(\d+)ms", gfxinfo),
        "fatal_or_anr": bool(re.search(r"FATAL EXCEPTION|ANR in |Input dispatching timed out", logcat)),
        "start_output": start.strip(),
    }


def summarize(samples: list[dict], metric: str) -> dict:
    values = [(sample["sample"], sample.get(metric)) for sample in samples if sample.get(metric) is not None]
    numbers = [value for _, value in values]
    return {
        "n": len(numbers),
        "samples": values,
        "median": statistics.median(numbers) if numbers else None,
        "min": min(numbers) if numbers else None,
        "max": max(numbers) if numbers else None,
        "population_stdev": round(statistics.pstdev(numbers), 2) if len(numbers) > 1 else 0 if numbers else None,
    }


def annotation_metric(samples: list[dict], metric: str, unit: str = "") -> str:
    result = summarize(samples, metric)
    if result["n"] == 0:
        return "n/a (n=0)"
    return f"{result['median']:g}{unit} (n={result['n']})"


def github_notice(label: str, samples: list[dict]) -> str:
    metrics = (
        ("AM TotalTime", "am_total_time_ms", "ms"),
        ("AM WaitTime", "am_wait_time_ms", "ms"),
        ("Displayed", "displayed_ms", "ms"),
        ("Fully drawn", "fully_drawn_ms", "ms"),
        ("Interface-ready proxy", "main_interface_ready_ms", "ms"),
        ("Migration await", "migration_await_ms", "ms"),
        ("Migration steps", "migration_step_count", ""),
        ("Migration wall time", "migration_duration_ms", "ms"),
        ("PSS", "total_pss_kb", "KB"),
        ("Janky frames", "janky_frames", ""),
        ("Frame p95", "frame_p95_ms", "ms"),
        ("Frame p99", "frame_p99_ms", "ms"),
    )
    values = [f"{name}={annotation_metric(samples, metric, unit)}" for name, metric, unit in metrics]
    fatal_count = sum(sample["fatal_or_anr"] for sample in samples)
    return f"samples={len(samples)}; " + "; ".join(values) + f"; crash/ANR samples={fatal_count}"


def markdown_section(title: str, samples: list[dict]) -> list[str]:
    metrics = (
        ("ActivityManager TotalTime", "am_total_time_ms"),
        ("ActivityManager WaitTime", "am_wait_time_ms"),
        ("ActivityManager first Displayed frame", "displayed_ms"),
        ("Platform fully-drawn report", "fully_drawn_ms"),
        ("Mekuri main-interface-ready marker (proxy, not input-latency proof)", "main_interface_ready_ms"),
        ("Migration await wall time (ms)", "migration_await_ms"),
        ("Migration steps run", "migration_step_count"),
        ("Migration wall time summed across steps (ms)", "migration_duration_ms"),
        ("Total PSS", "total_pss_kb"),
        ("Total RSS", "total_rss_kb"),
        ("Rendered frames in sample", "total_frames"),
        ("Janky frames in sample", "janky_frames"),
        ("Frame duration p50 (ms)", "frame_p50_ms"),
        ("Frame duration p90 (ms)", "frame_p90_ms"),
        ("Frame duration p95 (ms)", "frame_p95_ms"),
        ("Frame duration p99 (ms)", "frame_p99_ms"),
    )
    lines = [f"### {title}", "", "| Metric | N | Median | Min–max | Population SD |", "|---|---:|---:|---:|---:|"]
    for label, metric in metrics:
        result = summarize(samples, metric)
        median = "n/a" if result["median"] is None else f"{result['median']}"
        spread = "n/a" if result["min"] is None else f"{result['min']}–{result['max']}"
        stdev = "n/a" if result["population_stdev"] is None else str(result["population_stdev"])
        lines.append(f"| {label} | {result['n']} | {median} | {spread} | {stdev} |")
    lines.extend(["", "Raw per-launch values are listed in the attached JSON.", ""])
    return lines


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--json-output", type=Path, required=True)
    parser.add_argument("--markdown-output", type=Path, required=True)
    args = parser.parse_args()

    runs_root = args.root / "runs"
    runs = [parse_run(path) for path in sorted(runs_root.iterdir()) if (path / "am-start.txt").is_file()]
    initial = [run for run in runs if run["sample"] == "initial-launch"]
    cold = [run for run in runs if re.fullmatch(r"cold-\d+", run["sample"])]
    resume = [run for run in runs if re.fullmatch(r"resume-\d+", run["sample"])]
    stress = [run for run in runs if run["sample"] == "rapid-tap-stress"]

    metadata = (args.root / "device.txt").read_text(encoding="utf-8", errors="replace") if (args.root / "device.txt").exists() else ""
    report = {
        "method": "adb shell am start -W and Android ActivityTaskManager/logcat/gfxinfo/meminfo diagnostics",
        "classification_note": "resume samples bring the existing activity/task to foreground and are not claimed to be Macrobenchmark WARM launches",
        "emulator_metadata": metadata,
        "initial_launch_after_ci_install": initial,
        "cold_process_launches": cold,
        "home_resumes": resume,
        "rapid_tap_stress": stress,
        "summaries": {
            "initial_launch_after_ci_install": {
                metric: summarize(initial, metric) for metric in SUMMARY_METRICS
            },
            "cold_process_launches": {metric: summarize(cold, metric) for metric in SUMMARY_METRICS},
            "home_resumes": {metric: summarize(resume, metric) for metric in SUMMARY_METRICS},
        },
        "fatal_or_anr_detected": any(run["fatal_or_anr"] for run in runs),
    }
    args.json_output.parent.mkdir(parents=True, exist_ok=True)
    args.json_output.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")

    lines = [
        "# Mekuri startup diagnostics (Android emulator)",
        "",
        "This is a CI emulator diagnostic, not an AndroidX Macrobenchmark or a physical-device performance claim.",
        "AndroidX Macrobenchmark refuses emulator measurements with unsuppressed `ERROR: EMULATOR`; this workflow therefore records ActivityManager timings and system/UI evidence without suppressing that accuracy guard.",
        "A home-resume is labeled separately and is not presented as a Macrobenchmark warm launch. Main-interface-ready is a proxy marker and does not independently prove input responsiveness.",
        "",
        "## Environment",
        "",
        "```text",
        metadata.strip(),
        "```",
        "",
        f"Initial post-install launch samples (not a guaranteed fresh-data install): {len(initial)}; repeated cold-process launches: {len(cold)}; home-resume samples: {len(resume)}; rapid-tap stress samples: {len(stress)}.",
        "",
    ]
    if initial:
        lines.extend(markdown_section("Initial launch after CI APK install (data state not forcibly reset)", initial))
    lines.extend(markdown_section("Cold process launches", cold))
    lines.extend(markdown_section("Home resumes (HOT/HOME lifecycle; not WARM startup)", resume))
    if stress:
        lines.extend(markdown_section("Rapid-tap stress launch (excluded from timing summaries)", stress))
    lines.extend(["## Profiling artifacts", "", "See the run directory for ActivityManager output, filtered logcat, meminfo, gfxinfo, screenshots and the optional atrace capture.", ""])
    args.markdown_output.parent.mkdir(parents=True, exist_ok=True)
    args.markdown_output.write_text("\n".join(lines), encoding="utf-8")
    print("\n".join(lines))
    if os.environ.get("MEKURI_EMIT_GITHUB_NOTICES") == "1":
        for label, samples in (
            ("Initial launch after CI install", initial),
            ("Cold process launches", cold),
            ("HOME resumes (not Macrobenchmark warm launches)", resume),
            ("Rapid-tap stress", stress),
        ):
            print(f"::notice title=Startup diagnostics: {label}::{github_notice(label, samples)}")
    return 1 if report["fatal_or_anr_detected"] else 0


if __name__ == "__main__":
    raise SystemExit(main())
