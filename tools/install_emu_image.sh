#!/usr/bin/env bash
# Download an emulator system image and create a matching AVD.
#
# The system images are only published on dl.google.com, which is not reachable
# from this sandbox (see DEVELOPMENT_SETUP.md).  Run this script from an
# environment that can reach dl.google.com; everything else (cmdline-tools,
# platform-tools, the emulator itself) is already installed locally.
#
# Usage: tools/install_emu_image.sh [api-level] [system-image-id]
set -euo pipefail

API="${1:-36}"
# default: Google APIs x86_64 image; override with e.g. "default;x86_64"
IMAGE="${2:-google_apis;x86_64}"
PKG="system-images;android-${API};${IMAGE}"
AVD_NAME="${AVD_NAME:-mekuri_api${API}}"

SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
export ANDROID_HOME="$SDK"
export ANDROID_SDK_ROOT="$SDK"
export PATH="$SDK/cmdline-tools/latest/bin:$SDK/platform-tools:$PATH"

echo "==> installing $PKG"
if ! yes | sdkmanager --licenses >/dev/null 2>&1; then
  echo "    (license acceptance skipped / offline)"
fi
sdkmanager "$PKG" || {
  cat >&2 <<EOF

ERROR: sdkmanager could not download $PKG.

dl.google.com is not reachable from this sandbox. Run this script where
dl.google.com is reachable, or copy an already-downloaded image into
$SDK/system-images/android-${API}/${IMAGE//;/\\/}.

EOF
  exit 1
}

echo "==> creating AVD '$AVD_NAME'"
echo "no" | avdmanager create avd \
  --force \
  --name "$AVD_NAME" \
  --package "$PKG" \
  --device "pixel_6"

echo
echo "AVD '$AVD_NAME' created. Start it headless with:"
echo "  emulator -avd $AVD_NAME -no-window -no-audio -gpu swiftshader_indirect \\"
echo "           -no-snapshot -accel off -memory 2048"
