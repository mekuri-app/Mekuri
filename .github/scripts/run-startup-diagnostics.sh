#!/usr/bin/env bash
set -euo pipefail

repo_root="${GITHUB_WORKSPACE:-$(git rev-parse --show-toplevel)}"
cd "$repo_root"

# KMK -->
# Run Android-backed reader image-memory regression tests on this CI emulator before collecting diagnostics.
if [[ ${MEKURI_SKIP_READER_TESTS:-false} != true ]]; then
  ./gradlew :app:connectedDebugAndroidTest --console=plain
fi
# KMK <--

output_dir="${MEKURI_STARTUP_DIAGNOSTICS_DIR:-macrobenchmark/build/startup-diagnostics}"
runs_dir="$output_dir/runs"
mkdir -p "$runs_dir"
package="app.mekka.dev"
activity="eu.kanade.tachiyomi.ui.main.MainActivity"
apk="${MEKURI_STARTUP_DIAGNOSTICS_APK:-app/build/outputs/apk/debug/app-x86_64-debug.apk}"

[[ -f $apk ]] || { echo "Missing verified debug APK: $apk" >&2; exit 1; }
adb install -r "$apk"
{
  printf 'model=%s\n' "$(adb shell getprop ro.product.model | tr -d '\r')"
  printf 'device=%s\n' "$(adb shell getprop ro.product.device | tr -d '\r')"
  printf 'android_release=%s\n' "$(adb shell getprop ro.build.version.release | tr -d '\r')"
  printf 'sdk=%s\n' "$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
  printf 'abi=%s\n' "$(adb shell getprop ro.product.cpu.abi | tr -d '\r')"
  printf 'build_fingerprint=%s\n' "$(adb shell getprop ro.build.fingerprint | tr -d '\r')"
  printf 'screen=%s\n' "$(adb shell wm size | tail -n 1 | tr -d '\r')"
} > "$output_dir/device.txt"

screen_size=$(adb shell wm size | sed -n 's/.*: //p' | tail -n 1 | tr -d '\r')
screen_width=${screen_size%x*}
screen_height=${screen_size#*x}
tap_x=$((screen_width / 2))
tap_y=$((screen_height / 2))

run_launch() {
  local sample="$1"
  local launch_mode="$2"
  local stress_taps="${3:-false}"
  local run_dir="$runs_dir/$sample"
  mkdir -p "$run_dir"

  case "$launch_mode" in
    cold) adb shell am force-stop "$package" ;;
    resume) adb shell input keyevent KEYCODE_HOME; sleep 1 ;;
    *) echo "Unknown launch mode: $launch_mode" >&2; return 2 ;;
  esac

  adb logcat -c
  adb shell dumpsys gfxinfo "$package" reset >/dev/null 2>&1 || true
  local start_uptime_ms
  start_uptime_ms=$(adb shell cat /proc/uptime | cut -d' ' -f1 | awk '{printf "%.0f", $1 * 1000}' | tr -d '\r')
  printf '%s\n' "$start_uptime_ms" > "$run_dir/start-uptime-ms.txt"

  timeout 120s adb shell am start -W -a android.intent.action.MAIN \
    -c android.intent.category.LAUNCHER -n "$package/$activity" \
    > "$run_dir/am-start.txt" 2>&1 &
  local launch_pid=$!
  local tap_pid=""
  if [[ $stress_taps == true ]]; then
    (
      for _ in {1..16}; do
        adb shell input tap "$tap_x" "$tap_y" >/dev/null 2>&1 || true
      done
    ) &
    tap_pid=$!
  fi

  local launch_status=0
  if wait "$launch_pid"; then
    launch_status=0
  else
    launch_status=$?
  fi
  if [[ -n $tap_pid ]]; then wait "$tap_pid" || true; fi

  local ready=false
  for _ in {1..120}; do
    adb logcat -d -v threadtime > "$run_dir/logcat.txt"
    if [[ $launch_mode == resume ]]; then
      if grep -Eq '^Status: ok' "$run_dir/am-start.txt" && adb shell pidof "$package" >/dev/null; then
        ready=true
        break
      fi
    elif grep -Fq 'Mekuri.MainInterfaceReady uptimeMs=' "$run_dir/logcat.txt"; then
      ready=true
      break
    fi
    sleep 1
  done

  adb shell dumpsys meminfo "$package" > "$run_dir/meminfo.txt" 2>&1 || true
  adb shell dumpsys gfxinfo "$package" > "$run_dir/gfxinfo.txt" 2>&1 || true
  grep -E 'Displayed app\.mekka\.dev/|Fully drawn app\.mekka\.dev/|Mekuri\.MainInterfaceReady|Mekuri\.Migration\.(StepComplete|WaitComplete)|ANR in |Input dispatching timed out|FATAL EXCEPTION' \
    "$run_dir/logcat.txt" > "$run_dir/startup-events.txt" || true
  printf 'launch_exit=%s\nready=%s\nstress_taps=%s\n' "$launch_status" "$ready" "$stress_taps" > "$run_dir/outcome.txt"

  if [[ $sample == initial-launch || $sample == cold-01 ]]; then
    adb exec-out screencap -p > "$output_dir/$sample-main-screen.png"
  fi
  if [[ $ready != true || ! $launch_status -eq 0 ]]; then
    echo "Startup did not reach the expected state for $sample (exit=$launch_status, ready=$ready)." >&2
    cat "$run_dir/am-start.txt" >&2 || true
    cat "$run_dir/startup-events.txt" >&2 || true
    return 1
  fi
  if grep -Eq 'ANR in |Input dispatching timed out|FATAL EXCEPTION' "$run_dir/logcat.txt"; then
    echo "Crash or ANR evidence detected in $sample." >&2
    cat "$run_dir/startup-events.txt" >&2 || true
    return 1
  fi
}

# Record the first launch after CI installs the verified APK; no app data is cleared or reset.
run_launch initial-launch cold
# A dedicated first-frame-trace launch keeps tracing overhead out of timing samples.
adb shell am force-stop "$package"
adb logcat -c
trace_dir="$runs_dir/atrace-cold"
mkdir -p "$trace_dir"
trace_started=false
atrace_categories_file="$trace_dir/atrace-categories.txt"
adb shell atrace --list_categories > "$atrace_categories_file" 2>&1 || true
requested_atrace_categories=(am wm gfx view app input sched freq idle binder_driver dalvik disk database)
selected_atrace_categories=()
for category in "${requested_atrace_categories[@]}"; do
  if awk -v category="$category" '$1 == category { found = 1 } END { exit !found }' "$atrace_categories_file"; then
    selected_atrace_categories+=("$category")
  fi
done
printf '%s\n' "${selected_atrace_categories[@]}" > "$trace_dir/atrace-selected-categories.txt"
if ((${#selected_atrace_categories[@]} > 0)) && adb shell atrace --async_start -b 32768 "${selected_atrace_categories[@]}" > "$trace_dir/atrace-start.txt" 2>&1; then
  trace_started=true
fi
run_launch atrace-cold cold
if [[ $trace_started == true ]]; then
  adb shell atrace --async_stop -z > "$trace_dir/startup.atrace" 2> "$trace_dir/atrace-stop.txt" || true
fi

# Repeated process-cold launches exercise initialized app data without deleting it.
for sample in {1..5}; do
  run_launch "cold-0$sample" cold
done

# HOME followed by relaunch records a process/activity resume. LaunchState is preserved;
# these are not labeled as AndroidX Macrobenchmark WARM measurements.
for sample in {1..5}; do
  run_launch "resume-0$sample" resume
done

# Rapid taps target the empty center of a fresh CI library while launch is in progress.
run_launch rapid-tap-stress cold true

MEKURI_EMIT_GITHUB_NOTICES="${MEKURI_EMIT_GITHUB_NOTICES:-1}" python3 .github/scripts/summarize_startup_diagnostics.py \
  --root "$output_dir" \
  --json-output "$output_dir/startup-summary.json" \
  --markdown-output "$output_dir/startup-summary.md"
if [[ -n ${GITHUB_STEP_SUMMARY:-} ]]; then
  cat "$output_dir/startup-summary.md" >> "$GITHUB_STEP_SUMMARY"
fi
