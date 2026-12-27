#!/usr/bin/env bash
# Development environment for the Mekuri Android app.
# Usage:  source tools/env.sh
#
# Layout produced by tools/install_sdk.sh, tools/build_jdk.sh and
# tools/build_lib_stubs.sh:
#   $HOME/opt/jdk-21          JDK 21 (javac + full module set)
#   $HOME/opt/gradle-*        Gradle (see tools/install_gradle.sh)
#   $HOME/Android/Sdk         Android SDK (platform-tools, platforms, build-tools, emulator)

export JAVA_HOME="${JAVA_HOME:-$HOME/opt/jdk-21}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.gradle}"

# The emulator ships its own Qt/Mesa/libstdc++ builds; the container has no
# X11/terminfo/PulseAudio, so tiny stubs live in emulator/lib64/stubs.
_EM="$ANDROID_HOME/emulator"
export LD_LIBRARY_PATH="$_EM/lib64:$_EM/lib64/qt/lib:$_EM/lib64/gles_mesa:$_EM/lib64/libstdc++:$_EM/lib64/stubs${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
export QT_QPA_PLATFORM="${QT_QPA_PLATFORM:-offscreen}"

export PATH="$JAVA_HOME/bin:$HOME/opt/gradle-9.8.2/current/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/emulator:$ANDROID_HOME/build-tools/30.0.3:$PATH"

# Android tools write here; keep it out of the repo.
export ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-$HOME/.android/avd}"

if [ -n "${MEKURI_ENV_VERBOSE:-}" ]; then
  echo "JAVA_HOME=$JAVA_HOME"
  echo "ANDROID_HOME=$ANDROID_HOME"
fi
