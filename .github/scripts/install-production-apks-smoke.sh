#!/usr/bin/env bash
# Install and cold-launch already-verified production APKs on a compatible emulator.
set -euo pipefail

if [[ $# -lt 3 ]]; then
    echo "Usage: $0 <apk-directory> r6 <variant> [variant ...]" >&2
    exit 2
fi
apk_dir=$1
tag=$2
shift 2
[[ $tag == r6 ]] || { echo "This audit is scoped to r6." >&2; exit 2; }

abis=$(adb shell getprop ro.product.cpu.abilist | tr -d '\r')
[[ -n $abis ]] || { echo "Could not read emulator ABI list." >&2; exit 1; }
echo "Emulator ABIs: $abis"

for variant in "$@"; do
    case "$variant" in
        arm64-v8a|x86_64|armeabi-v7a|x86) required_abi=$variant ;;
        universal) required_abi='' ;;
        *) echo "Unsupported APK variant: $variant" >&2; exit 2 ;;
    esac
    if [[ -n $required_abi && ",$abis," != *",$required_abi,"* ]]; then
        echo "Emulator does not advertise $required_abi; ABIs: $abis" >&2
        exit 1
    fi
    apk="$apk_dir/Mekuri-$variant-$tag.apk"
    [[ -s $apk ]] || { echo "Missing APK: $apk" >&2; exit 1; }

    adb uninstall app.mekka >/dev/null 2>&1 || true
    adb install "$apk"
    adb shell monkey -p app.mekka -c android.intent.category.LAUNCHER 1
    sleep 5
    pid=$(adb shell pidof app.mekka | tr -d '\r')
    [[ -n $pid ]] || { echo "Mekuri did not remain running after $variant cold launch." >&2; exit 1; }
    adb shell am force-stop app.mekka
    echo "$variant production APK installed and cold-launched (pid $pid)."
done
