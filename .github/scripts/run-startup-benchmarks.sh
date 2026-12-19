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
    "-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.output.enable=true" \
    --stacktrace --console=plain >"$log" 2>&1; then
    cat "$log"
    # AndroidX writes JSON under the target app's external media directory; pull it explicitly
    # because connectedBenchmarkAndroidTest does not reliably copy additional files on CI.
    local device_results
    device_results=$(adb shell 'find /sdcard/Android/media -type f -name "*-benchmarkData.json" -print' | tr -d '\r' || true)
    if [[ -z $device_results ]]; then
      local device_files benchmark_logs
      device_files=$(adb shell 'find /sdcard/Android/media -type f -print 2>&1' | tail -n 80 || true)
      benchmark_logs=$(adb logcat -d -s Benchmark:D | tail -n 80 || true)
      local diagnostic="No benchmarkData JSON found. Device files: $device_files. Benchmark log: $benchmark_logs"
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
