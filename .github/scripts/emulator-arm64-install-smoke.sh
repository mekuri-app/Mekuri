#!/usr/bin/env bash
# Install and cold-launch both signed release APK variants on an ARM64 Android emulator.
set -euo pipefail

apk_dir=${1:?Usage: $0 <directory-containing-test-signed-apks>}

abis=$(adb shell getprop ro.product.cpu.abilist | tr -d '\r')
[[ ",$abis," == *,arm64-v8a,* ]] || {
    echo "Expected an ARM64 emulator, found ABI list: $abis" >&2
    exit 1
}

for variant in arm64-v8a universal; do
    apk="$apk_dir/Mekuri-$variant-r1.apk"
    [[ -f $apk ]] || { echo "Missing APK: $apk" >&2; exit 1; }

    adb uninstall app.mekka >/dev/null 2>&1 || true
    adb install "$apk"
    adb shell monkey -p app.mekka -c android.intent.category.LAUNCHER 1
    sleep 5
    pid=$(adb shell pidof app.mekka | tr -d '\r')
    [[ -n $pid ]] || {
        echo "Mekuri did not remain running after launching the $variant APK." >&2
        adb logcat -d -t 500 >&2
        exit 1
    }
    adb shell am force-stop app.mekka
    echo "$variant APK installed and cold-launched (pid $pid)."
done
