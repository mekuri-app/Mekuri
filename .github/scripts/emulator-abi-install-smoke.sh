#!/usr/bin/env bash
# Install and cold-launch release APKs on an emulator that supports their ABI.
set -euo pipefail

apk_dir=${1:?Usage: $0 <apk-directory> <variant> [variant ...]}
shift
(( $# > 0 )) || { echo "Specify at least one APK variant." >&2; exit 2; }

stage='querying emulator ABIs'
abis=$(adb shell getprop ro.product.cpu.abilist | tr -d '\r')
[[ -n $abis ]] || { echo "Could not read emulator ABI list." >&2; exit 1; }
echo "Emulator ABIs: $abis"

fail() {
    reason=$1
    echo "::error title=APK install smoke failure::${stage}: ${reason}; emulator ABIs: ${abis}" >&2
    adb logcat -d -t 500 >&2 || true
    exit 1
}

for variant in "$@"; do
    case "$variant" in
        arm64-v8a|x86_64|armeabi-v7a|x86) required_abi=$variant ;;
        universal) required_abi='' ;;
        *) fail "Unsupported requested variant ${variant}" ;;
    esac
    stage="checking device support for $variant ABI"
    if [[ -n $required_abi && ",$abis," != *",$required_abi,"* ]]; then
        fail "The emulator does not advertise ABI ${required_abi}"
    fi

    apk="$apk_dir/Mekuri-$variant-r1.apk"
    stage="checking for $variant APK"
    [[ -f $apk ]] || fail "Missing APK ${apk}"

    stage="uninstalling previous Mekuri package before $variant"
    adb uninstall app.mekka >/dev/null 2>&1 || true
    stage="installing $variant APK"
    adb install "$apk" || fail "adb install rejected ${apk}"
    stage="launching $variant APK"
    adb shell monkey -p app.mekka -c android.intent.category.LAUNCHER 1 || fail "launcher command failed for ${variant}"
    stage="checking $variant process after cold launch"
    sleep 5
    pid=$(adb shell pidof app.mekka | tr -d '\r')
    [[ -n $pid ]] || fail "Mekuri did not remain running from ${variant} APK"
    adb shell am force-stop app.mekka
    echo "$variant APK installed and cold-launched (pid $pid)."
done
