#!/usr/bin/env bash
# Install and cold-launch both signed release APK variants on an ARM64 Android emulator.
set -euo pipefail

apk_dir=${1:?Usage: $0 <directory-containing-test-signed-apks>}
stage='querying emulator ABI'
abis='unknown'
report_failure() {
    status=$?
    printf 'Stage: %s\nExit: %s\nABI list: %s\n' "$stage" "$status" "$abis" > "${RUNNER_TEMP:-/tmp}/arm64-smoke-failure.txt"
    echo "::error title=ARM64 release smoke failure::${stage} failed (exit ${status}); ABI list: ${abis}" >&2
    adb devices -l >&2 || true
    adb logcat -d -t 500 >&2 || true
    exit "$status"
}
trap report_failure ERR

abis=$(adb shell getprop ro.product.cpu.abilist | tr -d '\r')
[[ ",$abis," == *,arm64-v8a,* ]] || {
    echo "Expected an ARM64 emulator, found ABI list: $abis" >&2
    exit 1
}

for variant in arm64-v8a universal; do
    apk="$apk_dir/Mekuri-$variant-r1.apk"
    stage="checking $variant APK exists"
    [[ -f $apk ]] || { echo "Missing APK: $apk" >&2; exit 1; }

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
    [[ -n $pid ]] || {
        echo "Mekuri did not remain running after launching the $variant APK." >&2
        adb logcat -d -t 500 >&2
        exit 1
    }
    adb shell am force-stop app.mekka
    echo "$variant APK installed and cold-launched (pid $pid)."
done
