#!/usr/bin/env bash
# Assemble the Android SDK from the components fetched into /tmp/dl.
set -euo pipefail

SDK="${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}"
DL=/tmp/dl

mkdir -p "$SDK"/{cmdline-tools,platforms,build-tools,emulator,licenses}

# cmdline-tools (official SDK cmdline-tools 7.0)
if [ ! -d "$SDK/cmdline-tools/latest" ]; then
  cp -a "$DL/sdk-misc/linux/cmdline-tools/8512546" "$SDK/cmdline-tools/latest"
fi

# platform-tools (adb, fastboot, ...)
cp -a "$DL/sdk-misc/linux/platform-tools/." "$SDK/platform-tools/"

# licenses
cp -a "$DL/sdk-misc/linux/licenses/." "$SDK/licenses/"

# platform android-36
if [ ! -d "$SDK/platforms/android-36" ]; then
  cp -a "$DL/platforms/android-36" "$SDK/platforms/android-36"
fi

# build-tools
if [ ! -d "$SDK/build-tools/30.0.3" ]; then
  cp -a "$DL/build-tools/30.0.3" "$SDK/build-tools/30.0.3"
fi

# emulator (linux-x86_64 payload)
if [ ! -x "$SDK/emulator/emulator" ]; then
  cp -a "$DL/emulator/linux-x86_64/." "$SDK/emulator/"
fi

chmod +x "$SDK"/cmdline-tools/latest/bin/* "$SDK"/platform-tools/* "$SDK"/build-tools/30.0.3/* 2>/dev/null || true
chmod +x "$SDK"/emulator/emulator* "$SDK"/emulator/qemu/linux-x86_64/* 2>/dev/null || true

echo "SDK assembled at $SDK"
ls "$SDK"
