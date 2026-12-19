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
    while IFS= read -r metric_line; do
      metric_line=${metric_line//$'\r'/}
      metric_line=${metric_line//'%'/'%25'}
      metric_line=${metric_line//$'\n'/'%0A'}
      printf '::notice title=%s-startup-metrics::%s\n' "$label" "$metric_line"
    done < <(grep -E 'timeToInitialDisplayMs|timeToFullDisplayMs|TimeToMainInterfaceReady|Migration.await|Extensions.load|CoverMetadata.load|Application.onCreate|frame(DurationCpu|Overrun)Ms|memory.*MaxKb' "$log" || true)
    {
      printf '\n## %s startup benchmark output\n\n' "$label"
      printf '```text\n'
      tail -n 120 "$log"
      printf '\n```\n'
    } >> "$GITHUB_STEP_SUMMARY"
  else
    local status=$?
    echo "Startup benchmark $label failed (exit $status). Full Gradle output is in the benchmark artifact." >> "$GITHUB_STEP_SUMMARY"
    while IFS= read -r line; do
      printf '::error::%s\n' "${line//%/%25}"
    done < <(tail -n 80 "$log")
    return "$status"
  fi
}

run_benchmark tachiyomi.macrobenchmark.ColdStartupBenchmark cold
run_benchmark tachiyomi.macrobenchmark.WarmStartupBenchmark warm
