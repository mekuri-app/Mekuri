#!/usr/bin/env bash
# Verify that the local Android development environment is complete and working.
# Exit code 0 = everything essential is present.
set -uo pipefail

SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
JDK="${JAVA_HOME:-$HOME/opt/jdk-21}"
GRADLE="$HOME/opt/gradle-9.8.2/current"

fail=0
ok()   { printf '  \033[32mOK\033[0m   %s\n' "$1"; }
warn() { printf '  \033[33mWARN\033[0m %s\n' "$1"; }
bad()  { printf '  \033[31mFAIL\033[0m %s\n' "$1"; fail=1; }

echo "== JDK =="
if [ -x "$JDK/bin/java" ]; then
  ok "$("$JDK/bin/java" -version 2>&1 | head -1)"
else
  bad "no JDK at $JDK"
fi
if [ -x "$JDK/bin/javac" ]; then
  ok "$("$JDK/bin/javac" -version 2>&1 | head -1)"
else
  bad "no javac at $JDK/bin/javac"
fi

echo "== Gradle =="
if [ -x "$GRADLE/bin/gradle" ]; then
  ok "$("$GRADLE/bin/gradle" --version 2>/dev/null | grep -m1 '^Gradle ')"
else
  bad "no Gradle at $GRADLE (run tools/install_gradle_local.sh or tools/install_gradle.sh)"
fi
if [ -f "$HOME/.gradle/wrapper/dists/gradle-9.8.2-bin"/*/gradle-9.8.2/bin/gradle ]; then
  ok "Gradle wrapper distribution registered"
else
  warn "Gradle wrapper cannot find a local distribution"
fi

echo "== Android SDK =="
for pkg in \
  "cmdline-tools/latest/bin/sdkmanager" \
  "cmdline-tools/latest/bin/avdmanager" \
  "platform-tools/adb" \
  "platforms/android-36/android.jar" \
  "build-tools/30.0.3/aapt2" \
  "build-tools/30.0.3/d8" \
  "emulator/emulator" \
  "licenses/android-sdk-license"; do
  if [ -e "$SDK/$pkg" ]; then ok "$pkg"; else bad "missing $SDK/$pkg"; fi
done

echo "== Emulator runtime =="
if [ -x "$SDK/emulator/emulator" ]; then
  ver=$(LD_LIBRARY_PATH="$SDK/emulator/lib64:$SDK/emulator/lib64/qt/lib:$SDK/emulator/lib64/gles_mesa:$SDK/emulator/lib64/libstdc++:$SDK/emulator/lib64/stubs" \
        "$SDK/emulator/emulator" -version 2>&1 | head -1)
  if [ -n "$ver" ]; then ok "$ver"; else bad "emulator does not start"; fi
else
  bad "emulator missing"
fi

echo "== AVDs =="
avds=$(ANDROID_HOME="$SDK" LD_LIBRARY_PATH="$SDK/emulator/lib64:$SDK/emulator/lib64/qt/lib:$SDK/emulator/lib64/gles_mesa:$SDK/emulator/lib64/libstdc++:$SDK/emulator/lib64/stubs" \
       "$SDK/emulator/emulator" -list-avds 2>/dev/null)
if [ -n "$avds" ]; then
  while read -r a; do [ -n "$a" ] && ok "AVD $a"; done <<<"$avds"
else
  warn "no AVD (needs a system image: tools/install_emu_image.sh)"
fi

echo "== Project =="
if [ -f "/home/user/Mekuri/local.properties" ] || [ -f "local.properties" ]; then
  ok "local.properties present"
else
  warn "local.properties missing (sdk.dir not set)"
fi

echo
if [ "$fail" -eq 0 ]; then
  echo "Environment ready."
else
  echo "Some components are missing (see FAIL lines above)."
fi
exit "$fail"
