#!/usr/bin/env bash
set -Eeuo pipefail

# KMK -->
repo_root="${GITHUB_WORKSPACE:-$(git rev-parse --show-toplevel)}"
cd "$repo_root"

# The R7 branch head merged into main; pin it so later main changes cannot silently move the baseline.
r7_sha="8d82dc34483c329f981aa55f2bb5715469e5046d"
r8_sha="${GITHUB_SHA:-$(git rev-parse HEAD)}"
r7_worktree="${RUNNER_TEMP:-/tmp}/mekuri-r7-baseline-${GITHUB_RUN_ID:-local}"
output_root="$repo_root/macrobenchmark/build/startup-diagnostics"
comparison_root="$output_root/r7-r8-comparison"

cleanup() {
  git worktree remove --force "$r7_worktree" >/dev/null 2>&1 || true
}
trap cleanup EXIT

mkdir -p "$comparison_root"
exec > >(tee "$comparison_root/comparison.log") 2>&1
report_failure() {
  local status=$?
  local diagnostic
  diagnostic="$(tail -n 18 "$comparison_root/comparison.log")"
  diagnostic+=$'\nAndroid instrumentation test failures:\n'
  diagnostic+="$(python3 - "$repo_root" "$r7_worktree" <<'PY'
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

for root in (Path(sys.argv[1]) / "app/build", Path(sys.argv[2]) / "app/build"):
    if not root.exists():
        continue
    for result_file in root.rglob("TEST-*.xml"):
        try:
            xml = ET.parse(result_file).getroot()
        except (ET.ParseError, OSError):
            continue
        for case in xml.iter("testcase"):
            failure = case.find("failure")
            if failure is None:
                failure = case.find("error")
            if failure is None:
                continue
            message = " ".join((failure.get("message", ""), " ".join(failure.itertext()))).strip()
            print(f"{case.get('classname', 'test')} > {case.get('name', 'unknown')}: {' '.join(message.split())[:1800]}")
PY
)"
  if command -v adb >/dev/null 2>&1; then
    diagnostic+=$'\nRecent Android runtime errors:\n'
    diagnostic+="$(adb logcat -d -s AndroidRuntime:E TestRunner:E R8PerformanceJourney:I 2>/dev/null | tail -n 24 || true)"
  fi
  diagnostic=${diagnostic//'%'/'%25'}
  diagnostic=${diagnostic//$'\r'/}
  diagnostic=${diagnostic//$'\n'/'%0A'}
  echo "::error title=R7-R8-comparison::Failure at script line ${BASH_LINENO[0]:-unknown} (exit $status): $diagnostic"
  exit "$status"
}
trap report_failure ERR

journey_root="$comparison_root/populated-library-journey"
mkdir -p "$journey_root/r7" "$journey_root/r8"

# Build the candidate before installing either version; run identical fixture code on both APKs.
./gradlew :app:assembleDebug --console=plain
candidate_apk="app/build/outputs/apk/debug/app-x86_64-debug.apk"
[[ -f $candidate_apk ]] || { echo "Missing R8 debug APK: $candidate_apk" >&2; exit 1; }

# Build the exact merged R7 source revision and add only the shared test harness to its test source set.
git worktree add --detach "$r7_worktree" "$r7_sha"
mkdir -p "$r7_worktree/app/src/androidTest/java/eu/kanade/tachiyomi/ui"
cp app/src/androidTest/java/eu/kanade/tachiyomi/ui/PerformanceJourneyTest.kt \
  "$r7_worktree/app/src/androidTest/java/eu/kanade/tachiyomi/ui/PerformanceJourneyTest.kt"
cp app/src/androidTest/java/eu/kanade/tachiyomi/ui/ReaderPerformanceJourneyTest.kt \
  "$r7_worktree/app/src/androidTest/java/eu/kanade/tachiyomi/ui/ReaderPerformanceJourneyTest.kt"
python3 - "$r7_worktree/app/build.gradle.kts" <<'PY'
from pathlib import Path
import sys

path = Path(sys.argv[1])
text = path.read_text(encoding="utf-8")
needle = "    testRuntimeOnly(libs.junit.platform.launcher)\n"
addition = (
    needle
    + "    androidTestImplementation(libs.androidx.test.junit)\n"
    + '    androidTestImplementation("androidx.test:runner:1.6.2")\n'
    + "    androidTestImplementation(libs.androidx.test.uiautomator)\n"
)
if needle not in text:
    raise SystemExit("Could not add the shared journey test dependencies to the R7 worktree")
path.write_text(text.replace(needle, addition, 1), encoding="utf-8")
PY

pull_journey_result() {
  local version="$1"
  local remote="/sdcard/Android/data/app.mekka.dev/files/r8-performance/library-journey.json"
  local destination="$journey_root/$version/library-journey.json"
  echo "Pulling $version populated-library journey metrics from $remote"
  adb pull "$remote" "$destination" || true
  if [[ ! -s $destination ]]; then
    echo "External-files pull unavailable; recovering the test's JSON result from logcat"
    local logcat_file
    logcat_file="$(mktemp)"
    adb logcat -d -v raw -s R8PerformanceJourney:I > "$logcat_file"
    python3 - "$logcat_file" "$destination" <<'PY'
import json
from pathlib import Path
import sys

log = Path(sys.argv[1]).read_text(encoding="utf-8", errors="replace")
destination = Path(sys.argv[2])
lines = log.splitlines()

# Logcat truncates individual records around 4 KB, so large journey JSON is
# Base64-encoded and emitted as bounded, indexed records. Prefer the newest
# complete chunk group while keeping compatibility with older single-line logs.
chunks_by_id = {}
for line in lines:
    marker = "R8_PERF_RESULT_PART:"
    if marker not in line:
        continue
    try:
        result_id, index, count, chunk = line.split(marker, 1)[1].split(":", 3)
        index, count = int(index), int(count)
    except ValueError:
        continue
    group = chunks_by_id.setdefault(result_id, {"count": count, "parts": {}})
    if group["count"] == count and 0 <= index < count:
        group["parts"][index] = chunk

encoded_result = None
for group in reversed(list(chunks_by_id.values())):
    if len(group["parts"]) == group["count"]:
        encoded_result = "".join(group["parts"][index] for index in range(group["count"]))
        break

result = None
if encoded_result is not None:
    import base64
    result = json.loads(base64.b64decode(encoded_result).decode("utf-8"))
else:
    for line in reversed(lines):
        marker = "R8_PERF_RESULT:"
        if marker not in line:
            continue
        result = json.loads(line.split(marker, 1)[1].strip())
        break

if result is None:
    raise SystemExit("No complete R8_PERF_RESULT JSON record was found in Android logcat")
destination.parent.mkdir(parents=True, exist_ok=True)
destination.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
PY
    rm -f "$logcat_file"
  fi
  [[ -s $destination ]] || { echo "Missing or empty $version journey metrics: $destination" >&2; return 1; }
}

run_populated_journey_with_perfetto() {
  local version="$1"
  shift
  local trace_dir="$comparison_root/$version/scroll-trace"
  local remote_trace="/data/misc/perfetto-traces/mekuri-${version}-scroll-perfetto.pftrace"
  mkdir -p "$trace_dir"
  cat > "$trace_dir/perfetto-config.pbtxt" <<'EOF'
buffers { size_kb: 32768 fill_policy: RING_BUFFER }
data_sources {
  config { name: "android.surfaceflinger.frametimeline" }
}
data_sources {
  config {
    name: "linux.ftrace"
    ftrace_config {
      atrace_categories: "gfx"
      atrace_categories: "view"
      atrace_categories: "input"
      atrace_categories: "sched"
      atrace_categories: "freq"
      atrace_apps: "app.mekka.dev"
    }
  }
}
duration_ms: 60000
EOF
  adb shell rm -f "$remote_trace"
  adb logcat -c
  (
    trap - ERR
    set +e
    timeout 90s adb logcat -v raw -s R8PerformanceJourney:I |
      while IFS= read -r line; do
        if [[ $line == *"library_visible; starting_interaction_measurements"* ]]; then
          printf 'Perfetto capture started at library_visible for %s\n' "$version" > "$trace_dir/capture-status.txt"
          if adb shell perfetto -c - --txt -o "$remote_trace" < "$trace_dir/perfetto-config.pbtxt" > "$trace_dir/perfetto.log" 2>&1; then
            printf 'Perfetto command completed successfully\n' >> "$trace_dir/capture-status.txt"
          else
            printf 'Perfetto command failed with exit code %s; see perfetto.log\n' "$?" >> "$trace_dir/capture-status.txt"
          fi
          break
        fi
      done
  ) &
  local watcher_pid=$!

  local test_status=0
  if "$@"; then
    test_status=0
  else
    test_status=$?
  fi
  wait "$watcher_pid" || true
  if adb pull "$remote_trace" "$trace_dir/populated-library.pftrace" >> "$trace_dir/perfetto.log" 2>&1 && [[ -s $trace_dir/populated-library.pftrace ]]; then
    local trace_bytes
    trace_bytes=$(wc -c < "$trace_dir/populated-library.pftrace" | tr -d ' ')
    printf 'trace pulled; inspect with Perfetto UI, Android 14 FrameTimeline, sched and gfx tracks; bytes=%s\n' "$trace_bytes" >> "$trace_dir/capture-status.txt"
    echo "::notice title=Perfetto $version scroll trace::captured=true; bytes=$trace_bytes; artifact=$version/scroll-trace/populated-library.pftrace"
  else
    printf 'Perfetto unavailable or trace did not finish; see perfetto.log\n' > "$trace_dir/capture-status.txt"
    local trace_diagnostic
    trace_diagnostic=$(tail -n 4 "$trace_dir/perfetto.log" 2>/dev/null | tr '\n' ';' | cut -c1-700)
    echo "::notice title=Perfetto $version scroll trace::captured=false; details=$trace_diagnostic; see $version/scroll-trace/perfetto.log in the CI artifact"
  fi
  adb shell rm -f "$remote_trace" >/dev/null 2>&1 || true
  return "$test_status"
}

pull_reader_result() {
  local version="$1"
  local remote="/sdcard/Android/data/app.mekka.dev/files/r8-performance/reader-merge.json"
  local destination="$journey_root/$version/reader-merge.json"
  echo "Pulling $version synthetic reader merge metrics from $remote"
  adb pull "$remote" "$destination" || true
  if [[ ! -s $destination ]]; then
    echo "External-files pull unavailable; recovering reader metrics from logcat"
    local logcat_file
    logcat_file="$(mktemp)"
    adb logcat -d -v raw -s R8PerformanceJourney:I > "$logcat_file"
    python3 - "$logcat_file" "$destination" <<'PY'
import json
from pathlib import Path
import sys

log = Path(sys.argv[1]).read_text(encoding="utf-8", errors="replace")
destination = Path(sys.argv[2])
for line in reversed(log.splitlines()):
    marker = "R8_READER_RESULT:"
    if marker not in line:
        continue
    result = json.loads(line.split(marker, 1)[1].strip())
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    break
else:
    raise SystemExit("No R8_READER_RESULT JSON marker was found in Android logcat")
PY
    rm -f "$logcat_file"
  fi
  [[ -s $destination ]] || { echo "Missing or empty $version reader metrics: $destination" >&2; return 1; }
}

adb uninstall app.mekka.dev >/dev/null 2>&1 || true
echo "Running the populated-library journey against R7 ($r7_sha)"
(
  cd "$r7_worktree"
  ./gradlew :app:connectedDebugAndroidTest --console=plain --stacktrace
)
pull_journey_result r7
pull_reader_result r7
(
  cd "$r7_worktree"
  run_populated_journey_with_perfetto r7 ./gradlew :app:connectedDebugAndroidTest --console=plain --stacktrace \
    "-Pandroid.testInstrumentationRunnerArguments.class=eu.kanade.tachiyomi.ui.PerformanceJourneyTest#populatedLibraryScrollDetailsNavigationAndResume" \
    "-Pandroid.testInstrumentationRunnerArguments.traceOnly=true"
)
r7_apk="$r7_worktree/app/build/outputs/apk/debug/app-x86_64-debug.apk"
[[ -f $r7_apk ]] || { echo "Missing R7 debug APK after connected test: $r7_apk" >&2; exit 1; }

run_diagnostics() {
  local version="$1"
  local apk="$2"
  local output="$comparison_root/$version"

  # Give both versions an empty, equivalent app-data state on the same emulator.
  adb uninstall app.mekka.dev >/dev/null 2>&1 || true
  MEKURI_EMIT_GITHUB_NOTICES=0 \
    MEKURI_STARTUP_DIAGNOSTICS_APK="$apk" \
    MEKURI_STARTUP_DIAGNOSTICS_DIR="$output" \
    MEKURI_SKIP_READER_TESTS=true \
    bash .github/scripts/run-startup-diagnostics.sh
}

run_diagnostics r7 "$r7_apk"
echo "Running R8 instrumentation regressions and the populated-library journey ($r8_sha)"
./gradlew :app:connectedDebugAndroidTest --console=plain --stacktrace
pull_journey_result r8
pull_reader_result r8
run_populated_journey_with_perfetto r8 ./gradlew :app:connectedDebugAndroidTest --console=plain --stacktrace \
  "-Pandroid.testInstrumentationRunnerArguments.class=eu.kanade.tachiyomi.ui.PerformanceJourneyTest#populatedLibraryScrollDetailsNavigationAndResume" \
  "-Pandroid.testInstrumentationRunnerArguments.traceOnly=true"
run_diagnostics r8 "$candidate_apk"

python3 .github/scripts/compare_populated_journey.py \
  --baseline "$journey_root/r7/library-journey.json" \
  --candidate "$journey_root/r8/library-journey.json" \
  --baseline-sha "$r7_sha" \
  --candidate-sha "$r8_sha" \
  --json-output "$journey_root/comparison.json" \
  --markdown-output "$journey_root/comparison.md"
python3 .github/scripts/compare_reader_merge.py \
  --baseline "$journey_root/r7/reader-merge.json" \
  --candidate "$journey_root/r8/reader-merge.json" \
  --baseline-sha "$r7_sha" \
  --candidate-sha "$r8_sha" \
  --json-output "$journey_root/reader-merge-comparison.json" \
  --markdown-output "$journey_root/reader-merge-comparison.md"
python3 .github/scripts/compare_startup_diagnostics.py \
  --baseline "$comparison_root/r7/startup-summary.json" \
  --candidate "$comparison_root/r8/startup-summary.json" \
  --baseline-sha "$r7_sha" \
  --candidate-sha "$r8_sha" \
  --json-output "$comparison_root/comparison.json" \
  --markdown-output "$comparison_root/comparison.md"

if ! bash .github/scripts/analyze-perfetto-traces.sh "$output_root"; then
  echo "::warning title=Perfetto SQL analysis::Trace analysis failed; original traces and journey verification remain available"
fi

if [[ -n ${GITHUB_STEP_SUMMARY:-} ]]; then
  cat "$journey_root/comparison.md" >> "$GITHUB_STEP_SUMMARY"
  cat "$comparison_root/comparison.md" >> "$GITHUB_STEP_SUMMARY"
  if [[ -f $output_root/perfetto-analysis/summary.md ]]; then
    cat "$output_root/perfetto-analysis/summary.md" >> "$GITHUB_STEP_SUMMARY"
  fi
fi
# KMK <--
