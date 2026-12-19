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
    python3 .github/scripts/summarize_startup_benchmarks.py \
      --root macrobenchmark/build/outputs/connected_android_test_additional_output/benchmark \
      --class-name "$benchmark_class" \
      --label "$label" \
      --json-output "$log_dir/$label-results.json" \
      --markdown-output "$log_dir/$label-summary.md" || return $?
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
