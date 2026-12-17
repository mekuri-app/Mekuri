#!/usr/bin/env bash
# Install and cold-launch both signed release APK variants on an ARM64 Android emulator.
set -euo pipefail

apk_dir=${1:?Usage: $0 <directory-containing-test-signed-apks>}
stage='querying emulator ABI'
abis='unknown'
write_failure_report() {
    printf 'Stage: %s\nReason: %s\nABI list: %s\n' "$stage" "$1" "$abis" > "${RUNNER_TEMP:-/tmp}/arm64-smoke-failure.txt"
    echo "::error title=ARM64 release smoke failure::${stage}: $1 (ABI list: ${abis})" >&2
}
report_failure() {
    status=$?
    write_failure_report "command failed with exit ${status}"
    adb devices -l >&2 || true
    adb logcat -d -t 500 >&2 || true
    exit "$status"
}
fail() {
    reason=$1
    write_failure_report "$reason"
    adb logcat -d -t 500 >&2 || true
    exit 1
}
trap report_failure ERR

abis=$(adb shell getprop ro.product.cpu.abilist | tr -d '\r')
[[ ",$abis," == *,arm64-v8a,* ]] || fail "Expected an ARM64 emulator, found ABI list $abis"

for variant in arm64-v8a universal; do
    apk="$apk_dir/Mekuri-$variant-r1.apk"
    stage="checking $variant APK exists"
    [[ -f $apk ]] || fail "Missing APK: $apk"

    stage="uninstalling any previous app before $variant"
    adb uninstall app.mekka >/dev/null 2>&1 || true
    stage="installing $variant APK"
    adb install "$apk"
    stage="launching $variant APK"
    adb shell monkey -p app.mekka -c android.intent.category.LAUNCHER 1
    stage="waiting for $variant process"
    sleep 5
    stage="checking $variant process"
    pid=$(adb shell pidof app.mekka | tr -d '\r')
    [[ -n $pid ]] || fail "Mekuri did not remain running after launching the $variant APK."
    adb shell am force-stop app.mekka
    echo "$variant APK installed and cold-launched (pid $pid)."
done
