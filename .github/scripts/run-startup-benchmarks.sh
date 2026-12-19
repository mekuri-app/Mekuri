#!/usr/bin/env bash
set -euo pipefail

repo_root="${GITHUB_WORKSPACE:-$(git rev-parse --show-toplevel)}"
cd "$repo_root"

log_dir="macrobenchmark/build/startup-benchmark-logs"
mkdir -p "$log_dir"

run_benchmark() {
  local benchmark_class="$1"
  local label="$2"
  local log="$log_dir/$label.log"

  if ./gradlew :macrobenchmark:connectedBenchmarkAndroidTest \
    "-Pandroid.testInstrumentationRunnerArguments.class=$benchmark_class#startupNoCompilation" \
    --stacktrace --console=plain >"$log" 2>&1; then
    cat "$log"
    # AndroidX writes JSON to the target app's external media directory; pull it explicitly
    # because connectedBenchmarkAndroidTest does not reliably copy additional files on CI.
    local device_results="/sdcard/Android/media/app.mekka.benchmark/app.mekka.benchmark-benchmarkData.json"
    if ! adb pull "$device_results" "$log_dir/$label-benchmarkData.json"; then
      local device_files
      device_files=$(adb shell "find /sdcard/Android/media/app.mekka.benchmark -maxdepth 2 -type f -print 2>&1" || true)
      device_files=${device_files//$'\r'/}
      device_files=${device_files//'%'/'%25'}
      device_files=${device_files//$'\n'/'%0A'}
      echo "::error title=$label-benchmark-data-missing::Could not pull $device_results. Device files: $device_files"
      return 1
    fi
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
    local status=$?
    if [[ -n ${GITHUB_STEP_SUMMARY:-} ]]; then
      echo "Startup benchmark $label failed (exit $status). Full Gradle output is in the benchmark artifact." >> "$GITHUB_STEP_SUMMARY"
    fi
    while IFS= read -r line; do
      printf '::error::%s\n' "${line//%/%25}"
    done < <(tail -n 80 "$log")
    return "$status"
  fi
}

run_benchmark tachiyomi.macrobenchmark.ColdStartupBenchmark cold
run_benchmark tachiyomi.macrobenchmark.WarmStartupBenchmark warm
