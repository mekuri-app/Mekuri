#!/usr/bin/env bash
set -Eeuo pipefail

# Generate a compact, reproducible first-pass analysis for the paired Android 14 scroll traces.
# Full traces remain available as CI artifacts for interactive Perfetto UI inspection.

output_root="${1:-macrobenchmark/build/startup-diagnostics}"
trace_processor_version="v60.0"
trace_processor_sha256="62c848fba22e66fb870e2832f697ba0a6a7ce91305b2b16454dadf20051d8e10"
analysis_dir="$output_root/perfetto-analysis"
mkdir -p "$analysis_dir"

warn() {
  echo "::warning title=Perfetto SQL analysis::$*"
}

if ! command -v curl >/dev/null 2>&1 || ! command -v unzip >/dev/null 2>&1; then
  warn "curl or unzip is unavailable; raw traces are retained without SQL analysis"
  exit 0
fi

tmp_dir="$(mktemp -d)"
trap 'rm -rf "$tmp_dir"' EXIT
archive="$tmp_dir/linux-amd64.zip"
if ! curl --fail --location --silent --show-error \
  "https://github.com/google/perfetto/releases/download/${trace_processor_version}/linux-amd64.zip" \
  --output "$archive"; then
  warn "Could not download pinned Perfetto Trace Processor ${trace_processor_version}; raw traces are retained"
  exit 0
fi
if ! printf '%s  %s\n' "$trace_processor_sha256" "$archive" | sha256sum --check --status; then
  warn "Perfetto Trace Processor archive checksum mismatch; skipping analysis"
  exit 0
fi
unzip -q "$archive" -d "$tmp_dir/bin"
trace_processor="$(find "$tmp_dir/bin" -type f -name trace_processor_shell -print -quit)"
if [[ -z $trace_processor ]]; then
  warn "Pinned Perfetto archive did not contain trace_processor_shell"
  exit 0
fi
chmod +x "$trace_processor"

cat > "$tmp_dir/frame-summary.sql" <<'SQL'
WITH frames AS (
  SELECT
    timeline.upid,
    timeline.name AS vsync,
    max(timeline.dur) AS dur,
    max(process.name) AS process_name,
    max(timeline.layer_name) AS layer_name,
    max(timeline.jank_type GLOB '*App Deadline Missed*' OR timeline.jank_type GLOB '*App Resynced Jitter*') AS app_deadline_missed,
    max(timeline.jank_type GLOB '*SurfaceFlinger CPU Deadline Missed*') AS sf_cpu_deadline_missed,
    max(timeline.jank_type GLOB '*SurfaceFlinger GPU Deadline Missed*') AS sf_gpu_deadline_missed,
    max(timeline.jank_type GLOB '*SurfaceFlinger Scheduling*') AS sf_scheduling_jank,
    max(timeline.jank_type GLOB '*Prediction Error*') AS prediction_error,
    max(timeline.jank_type GLOB '*Display HAL*') AS display_hal_jank,
    max(timeline.jank_type GLOB '*DequeueBuffer Delay*') AS dequeue_buffer_delay,
    max(timeline.jank_type GLOB '*Buffer Stuffing*') AS buffer_stuffing,
    max(timeline.jank_type GLOB '*Dropped Frame*') AS dropped_frame
  FROM actual_frame_timeline_slice AS timeline
  LEFT JOIN process ON process.upid = timeline.upid
  WHERE process.name GLOB 'app.mekka.dev*'
    OR timeline.layer_name GLOB '*app.mekka.dev*'
    OR timeline.layer_name GLOB '*mekka*'
  GROUP BY timeline.upid, timeline.name
)
SELECT
  max(process_name) AS process_name,
  max(layer_name) AS layer_name,
  count(*) AS frames,
  round(avg(frames.dur) / 1e6, 3) AS mean_frame_ms,
  round(percentile(frames.dur, 95) / 1e6, 3) AS p95_frame_ms,
  round(max(frames.dur) / 1e6, 3) AS max_frame_ms,
  sum(CASE WHEN frames.dur > 16666667 THEN 1 ELSE 0 END) AS over_16_67ms,
  sum(CASE WHEN frames.dur > 33333333 THEN 1 ELSE 0 END) AS over_33_33ms,
  sum(frames.app_deadline_missed) AS app_deadline_missed,
  sum(frames.sf_cpu_deadline_missed) AS sf_cpu_deadline_missed,
  sum(frames.sf_gpu_deadline_missed) AS sf_gpu_deadline_missed,
  sum(frames.sf_scheduling_jank) AS sf_scheduling_jank,
  sum(frames.prediction_error) AS prediction_error,
  sum(frames.display_hal_jank) AS display_hal_jank,
  sum(frames.dequeue_buffer_delay) AS dequeue_buffer_delay,
  sum(frames.buffer_stuffing) AS buffer_stuffing,
  sum(frames.dropped_frame) AS dropped_frame
FROM frames;
SQL

cat > "$tmp_dir/frame-process-summary.sql" <<'SQL'
SELECT
  process.name AS process_name,
  timeline.layer_name,
  count(DISTINCT timeline.name) AS frames,
  round(max(timeline.dur) / 1e6, 3) AS max_frame_ms
FROM actual_frame_timeline_slice AS timeline
LEFT JOIN process ON process.upid = timeline.upid
GROUP BY process.name, timeline.layer_name
ORDER BY frames DESC
LIMIT 20;
SQL

cat > "$tmp_dir/jank-breakdown.sql" <<'SQL'
SELECT
  coalesce(process.name, 'unknown process') AS process_name,
  timeline.layer_name,
  timeline.jank_type,
  timeline.present_type,
  count(DISTINCT timeline.name) AS frames,
  round(percentile(timeline.dur, 95) / 1e6, 3) AS p95_frame_ms
FROM actual_frame_timeline_slice AS timeline
LEFT JOIN process ON process.upid = timeline.upid
WHERE process.name GLOB 'app.mekka.dev*'
  OR timeline.layer_name GLOB '*app.mekka.dev*'
  OR timeline.layer_name GLOB '*mekka*'
GROUP BY process.name, timeline.layer_name, timeline.jank_type, timeline.present_type
ORDER BY frames DESC
LIMIT 40;
SQL

cat > "$tmp_dir/slow-slices.sql" <<'SQL'
INCLUDE PERFETTO MODULE slices.with_context;
SELECT
  thread_name,
  name AS slice_name,
  round(dur / 1e6, 3) AS duration_ms,
  round(thread_dur / 1e6, 3) AS thread_cpu_ms,
  round(ts / 1e6, 3) AS start_ms
FROM thread_slice
WHERE (process_name GLOB 'app.mekka.dev*' OR process_name IS NULL)
  AND dur >= 3000000
  AND (thread_name = 'main' OR lower(thread_name) GLOB '*renderthread*')
ORDER BY dur DESC
LIMIT 200;
SQL

cat > "$tmp_dir/thread-states.sql" <<'SQL'
SELECT
  process.name AS process_name,
  thread.name AS thread_name,
  thread_state.state AS scheduler_state,
  count(*) AS intervals,
  round(sum(thread_state.dur) / 1e6, 3) AS total_ms,
  round(max(thread_state.dur) / 1e6, 3) AS longest_interval_ms
FROM thread_state
JOIN thread USING (utid)
JOIN process USING (upid)
WHERE (process.name GLOB 'app.mekka.dev*' OR process.name IS NULL)
  AND (thread.name = 'main' OR lower(thread.name) GLOB '*renderthread*')
GROUP BY process.name, thread.name, thread_state.state
ORDER BY thread.name, total_ms DESC;
SQL

cat > "$tmp_dir/graphics-sync-slices.sql" <<'SQL'
INCLUDE PERFETTO MODULE slices.with_context;
SELECT
  process_name,
  coalesce(thread_name, track_name) AS thread_or_track,
  name AS slice_name,
  round(dur / 1e6, 3) AS duration_ms,
  round(ts / 1e6, 3) AS start_ms
FROM thread_or_process_slice
WHERE (process_name GLOB 'app.mekka.dev*' OR lower(process_name) GLOB '*surfaceflinger*' OR process_name IS NULL)
  AND (
    lower(name) GLOB '*swap*'
    OR lower(name) GLOB '*buffer*'
    OR lower(name) GLOB '*present*'
    OR lower(name) GLOB '*gpu*'
    OR lower(name) GLOB '*drawframe*'
    OR lower(name) GLOB '*frametimeline*'
  )
  AND dur >= 1000000
ORDER BY dur DESC
LIMIT 200;
SQL

summary="$analysis_dir/summary.md"
{
  echo '# Perfetto scroll trace analysis (Android 14 emulator)'
  echo
  echo "Trace Processor: ${trace_processor_version} (SHA-256 verified). This automated summary is a triage aid; inspect the raw traces in Perfetto UI before attributing causality."
  echo
  for version in r7 r8; do
    trace="$output_root/r7-r8-comparison/$version/scroll-trace/populated-library.pftrace"
    echo "## ${version^^}"
    echo
    if [[ ! -s $trace ]]; then
      echo 'Trace unavailable; see the corresponding capture-status.txt and perfetto.log.'
      echo
      continue
    fi
    echo "Trace bytes: $(wc -c < "$trace" | tr -d ' ')"
    for query in frame-summary frame-process-summary jank-breakdown slow-slices thread-states graphics-sync-slices; do
      csv="$analysis_dir/$version-$query.csv"
      log="$analysis_dir/$version-$query.log"
      if ! "$trace_processor" query --format csv -f "$tmp_dir/$query.sql" "$trace" > "$csv" 2> "$log"; then
        warn "$version $query query failed; see $log in the CI artifact"
        echo "- $query query failed; see $(basename "$log")."
        continue
      fi
      echo
      echo "### $query"
      echo
      echo '```csv'
      if [[ -s $csv ]]; then
        head -n 13 "$csv"
      else
        echo '(no rows)'
      fi
      echo '```'
    done
    echo
  done
} > "$summary"

python3 - "$analysis_dir" "$summary" <<'PY'
import csv
from pathlib import Path
import sys

analysis_dir = Path(sys.argv[1])
summary = Path(sys.argv[2])
for version in ("r7", "r8"):
    frame_file = analysis_dir / f"{version}-frame-summary.csv"
    processes_file = analysis_dir / f"{version}-frame-process-summary.csv"
    jank_file = analysis_dir / f"{version}-jank-breakdown.csv"
    slices_file = analysis_dir / f"{version}-slow-slices.csv"
    states_file = analysis_dir / f"{version}-thread-states.csv"
    sync_file = analysis_dir / f"{version}-graphics-sync-slices.csv"
    if not frame_file.is_file() or not processes_file.is_file() or not slices_file.is_file():
        continue
    try:
        with frame_file.open(encoding="utf-8", newline="") as stream:
            frames = next(csv.DictReader(stream), {})
        with processes_file.open(encoding="utf-8", newline="") as stream:
            frame_processes = list(csv.DictReader(stream))
        with jank_file.open(encoding="utf-8", newline="") as stream:
            jank = list(csv.DictReader(stream))
        with slices_file.open(encoding="utf-8", newline="") as stream:
            slices = list(csv.DictReader(stream))
        with states_file.open(encoding="utf-8", newline="") as stream:
            states = list(csv.DictReader(stream))
        with sync_file.open(encoding="utf-8", newline="") as stream:
            sync_slices = list(csv.DictReader(stream))
    except (OSError, csv.Error, StopIteration):
        continue
    slow = sorted(
        (row for row in slices if row.get("thread_name") == "main"),
        key=lambda row: float(row.get("duration_ms") or 0),
        reverse=True,
    )[:4]
    render = sorted(
        (row for row in slices if row.get("thread_name", "").lower().find("renderthread") >= 0),
        key=lambda row: float(row.get("duration_ms") or 0),
        reverse=True,
    )[:3]
    main_states = [row for row in states if row.get("thread_name") == "main"]
    render_states = [row for row in states if "renderthread" in row.get("thread_name", "").lower()]
    app_layers = [
        row for row in frame_processes
        if "mekka" in (row.get("layer_name") or "").lower()
        or (row.get("process_name") or "").startswith("app.mekka")
    ][:3]
    details = (
        f"app_frames={frames.get('frames', 'n/a')}; frame_p95_ms={frames.get('p95_frame_ms', 'n/a')}; "
        f"over_16.67ms={frames.get('over_16_67ms', 'n/a')}; over_33.33ms={frames.get('over_33_33ms', 'n/a')}; "
        f"app_deadline_missed={frames.get('app_deadline_missed', 'n/a')}; "
        f"sf_cpu={frames.get('sf_cpu_deadline_missed', 'n/a')}; sf_gpu={frames.get('sf_gpu_deadline_missed', 'n/a')}; "
        f"sf_schedule={frames.get('sf_scheduling_jank', 'n/a')}; dequeue_delay={frames.get('dequeue_buffer_delay', 'n/a')}; "
        f"buffer_stuffing={frames.get('buffer_stuffing', 'n/a')}; dropped={frames.get('dropped_frame', 'n/a')}"
    )
    if app_layers:
        details += "; app_layers=" + ",".join(
            f"{row.get('layer_name') or row.get('process_name')}:{row.get('frames', '0')}"
            for row in app_layers
        )
    if jank:
        details += "; top_jank_types=" + " | ".join(
            f"{row.get('jank_type') or 'None'} / {row.get('present_type') or 'unknown'}:{row.get('frames')}"
            for row in sorted(jank, key=lambda item: int(item.get("frames") or 0), reverse=True)[:3]
        )
    if slow:
        details += "; slow_main_slices=" + " | ".join(
            f"{row.get('slice_name', '?')}:{row.get('duration_ms', '?')}ms/cpu{row.get('thread_cpu_ms', '?')}ms"
            for row in slow
        )
    else:
        details += "; slow_main_slices=none>=3ms"
    if render:
        details += "; slow_render_slices=" + " | ".join(
            f"{row.get('slice_name', '?')}:{row.get('duration_ms', '?')}ms/cpu{row.get('thread_cpu_ms', '?')}ms"
            for row in render
        )
    for label, thread_states in (("main", main_states), ("render", render_states)):
        if thread_states:
            details += f"; {label}_sched=" + ",".join(
                f"{row.get('scheduler_state')}:{row.get('total_ms')}ms"
                for row in sorted(thread_states, key=lambda item: float(item.get("total_ms") or 0), reverse=True)[:3]
            )
    if sync_slices:
        details += "; graphics_sync=" + " | ".join(
            f"{row.get('slice_name', '?')}:{row.get('duration_ms', '?')}ms"
            for row in sorted(sync_slices, key=lambda item: float(item.get("duration_ms") or 0), reverse=True)[:3]
        )
    details = details.replace("%", "%25").replace("\r", "").replace("\n", "%0A")
    print(f"::notice title=Perfetto {version.upper()} scroll analysis::{details}")
PY

echo "Perfetto SQL analysis saved to $summary"
