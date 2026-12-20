#!/usr/bin/env bash
set -euo pipefail

repo_root="${GITHUB_WORKSPACE:-$(git rev-parse --show-toplevel)}"
cd "$repo_root"

log_dir="macrobenchmark/build/startup-benchmark-logs"
mkdir -p "$log_dir"

collect_benchmark_diagnostics() {
  local label="$1"
  local benchmark_class="$2"
  local report_root="macrobenchmark/build/outputs/androidTest-results/connected/benchmark"
  adb logcat -d -v threadtime -s Benchmark:D TestRunner:I AndroidRuntime:E \
    > "$log_dir/$label-device.log" 2>&1 || true
  adb shell 'find /sdcard/Android/media -print 2>&1' \
    > "$log_dir/$label-device-media-tree.txt" 2>&1 || true
  find macrobenchmark/build/outputs -type f -print 2>/dev/null | sort \
    > "$log_dir/$label-host-output-files.txt" || true
  python3 .github/scripts/inspect_startup_benchmark_run.py \
    --root "$report_root" \
    --class-name "$benchmark_class" \
    --method startupNoCompilation \
    --output "$log_dir/$label-instrumentation.txt"
}

run_benchmark() {
  local benchmark_class="$1"
  local label="$2"
  local log="$log_dir/$label.log"

  adb logcat -c || true
  if ./gradlew :macrobenchmark:connectedBenchmarkAndroidTest \
    "-Pandroid.testInstrumentationRunnerArguments.class=$benchmark_class#startupNoCompilation" \
    "-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.output.enable=true" \
    --info --stacktrace --console=plain >"$log" 2>&1; then
    cat "$log"
    if ! collect_benchmark_diagnostics "$label" "$benchmark_class"; then
      local instrumentation_report
      instrumentation_report=$(cat "$log_dir/$label-instrumentation.txt" 2>/dev/null || true)
      instrumentation_report=${instrumentation_report//'%'/'%25'}
      instrumentation_report=${instrumentation_report//$'\r'/'%0D'}
      instrumentation_report=${instrumentation_report//$'\n'/'%0A'}
      echo "::error title=$label-instrumentation-result-missing::$instrumentation_report"
      return 1
    fi
    # Prefer Gradle's runner-managed copies, then pull the device media files as a fallback.
    local device_results host_results index=0 host_file
    host_results=$(find macrobenchmark/build/outputs -type f -name '*-benchmarkData.json' -print 2>/dev/null || true)
    while IFS= read -r host_file; do
      [[ -n $host_file ]] || continue
      cp "$host_file" "$log_dir/$label-host-$index-benchmarkData.json"
      index=$((index + 1))
    done <<< "$host_results"
    device_results=$(adb shell 'find /sdcard/Android/media -type f -name "*-benchmarkData.json" -print' | tr -d '\r' || true)
    if [[ -z $device_results && -z $host_results ]]; then
      local device_files benchmark_logs
      device_files=$(cat "$log_dir/$label-device-media-tree.txt" "$log_dir/$label-host-output-files.txt" 2>/dev/null | tail -n 120 || true)
      benchmark_logs=$(cat "$log_dir/$label-device.log" 2>/dev/null | tail -n 80 || true)
      local diagnostic="Instrumentation passed but no benchmarkData JSON was found. Collected file lists and device logs are in the startup benchmark artifact. Device and host files: $device_files. Benchmark log: $benchmark_logs"
      diagnostic=${diagnostic//$'\r'/}
      diagnostic=${diagnostic//'%'/'%25'}
      diagnostic=${diagnostic//$'\n'/'%0A'}
      echo "::error title=$label-benchmark-data-missing::$diagnostic"
      return 1
    fi
    local device_file index=0
    while IFS= read -r device_file; do
      [[ -n $device_file ]] || continue
      if ! adb pull "$device_file" "$log_dir/$label-device-$index-benchmarkData.json"; then
        echo "::error title=$label-benchmark-data-pull-failed::Could not copy $device_file from the emulator"
        return 1
      fi
      index=$((index + 1))
    done <<< "$device_results"
    python3 .github/scripts/summarize_startup_benchmarks.py \
      --root "$log_dir" \
      --class-name "$benchmark_class" \
      --label "$label" \
      --json-output "$log_dir/$label-results.json" \
      --markdown-output "$log_dir/$label-summary.md" \
      --github-annotations || return $?
    if [[ -n ${GITHUB_STEP_SUMMARY:-} ]]; then
      cat "$log_dir/$label-summary.md" >> "$GITHUB_STEP_SUMMARY"
      {
        printf '\n<details><summary>%s raw Gradle output</summary>\n\n```text\n' "$label"
        tail -n 80 "$log"
        printf '\n```\n</details>\n'
      } >> "$GITHUB_STEP_SUMMARY"
    fi
  else
    local status=$? instrumentation_report gradle_failure
    collect_benchmark_diagnostics "$label" "$benchmark_class" || true
    instrumentation_report=$(cat "$log_dir/$label-instrumentation.txt" 2>/dev/null || true)
    gradle_failure=$(sed -n '/^\* What went wrong:/,/^\* Try:/p' "$log" | head -n 100 || true)
    if [[ -z $gradle_failure ]]; then
      gradle_failure=$(grep -E -i 'Caused by:|Execution failed|Exception|Error|Unable|AssumptionViolated|failed' "$log" | tail -n 60 || true)
    fi
    if [[ -n ${GITHUB_STEP_SUMMARY:-} ]]; then
      {
        echo "Startup benchmark $label failed (exit $status). Full Gradle output and captured device diagnostics are in the benchmark artifact."
        echo
        echo 'Instrumentation report:'
        printf '%s\n' "$instrumentation_report"
        echo 'Gradle failure summary:'
        printf '%s\n' "$gradle_failure"
      } >> "$GITHUB_STEP_SUMMARY"
    fi
    for diagnostic in "$instrumentation_report" "$gradle_failure"; do
      diagnostic=${diagnostic//'%'/'%25'}
      diagnostic=${diagnostic//$'\r'/'%0D'}
      diagnostic=${diagnostic//$'\n'/'%0A'}
      [[ -z $diagnostic ]] || echo "::error title=$label-diagnostic::$diagnostic"
    done
    return "$status"
  fi
}

run_benchmark tachiyomi.macrobenchmark.ColdStartupBenchmark cold
run_benchmark tachiyomi.macrobenchmark.WarmStartupBenchmark warm
