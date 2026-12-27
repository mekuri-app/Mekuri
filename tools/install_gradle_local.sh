#!/usr/bin/env bash
# Install a Gradle distribution that was recovered from a public repository
# (the extracted distribution tree) into the layout the Gradle wrapper expects,
# so that ./gradlew works without downloading anything.
#
# The wrapper looks for the distribution in
#   $GRADLE_USER_HOME/wrapper/dists/<dist-name>/<md5(distributionUrl)>/
# and skips the download when the "<dist-name>.zip.ok" marker is present.
#
# Usage: install_gradle_local.sh <extracted-gradle-dir> <version> [distribution-url]
set -euo pipefail

SRC="${1:?usage: install_gradle_local.sh <extracted-gradle-dir> <version> [url]}"
VERSION="${2:?missing version}"
URL="${3:-https://services.gradle.org/distributions/gradle-$VERSION-bin.zip}"

GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.gradle}"
DEST_ROOT="$HOME/opt/gradle-$VERSION"

# 1. install the distribution itself
if [ ! -d "$DEST_ROOT/current" ]; then
  rm -rf "$DEST_ROOT"
  mkdir -p "$DEST_ROOT"
  cp -a "$SRC" "$DEST_ROOT/current"
fi

# 2. provide bin/gradle (the recovered tree ships only lib/)
if [ ! -x "$DEST_ROOT/current/bin/gradle" ]; then
  mkdir -p "$DEST_ROOT/current/bin"
  cat > "$DEST_ROOT/current/bin/gradle" <<'EOF'
#!/bin/sh
#
# Minimal Gradle launcher: equivalent to the bin/gradle script shipped in the
# official distribution, minus the platform-specific tweaks.
APP_HOME=$(cd "$(dirname "$0")/.." >/dev/null && pwd -P)
APP_BASE_NAME=${0##*/}

# Gradle 9 ships org.gradle.launcher.GradleMain in gradle-gradle-cli-main-*.jar
# (Gradle 8 used gradle-launcher-*.jar).  The jar's manifest carries the
# Class-Path for the rest of the distribution.
for candidate in "$APP_HOME"/lib/gradle-gradle-cli-main-*.jar "$APP_HOME"/lib/gradle-launcher-*.jar; do
    if [ -f "$candidate" ]; then
        CLASSPATH="$candidate"
        break
    fi
done

if [ -z "${CLASSPATH:-}" ]; then
    echo "gradle: cannot locate the launcher jar in $APP_HOME/lib" >&2
    exit 1
fi

if [ -n "${JAVA_HOME:-}" ] ; then
    JAVACMD="$JAVA_HOME/bin/java"
else
    JAVACMD=java
fi

exec "$JAVACMD" $JAVA_OPTS $GRADLE_OPTS \
    "-Dorg.gradle.appname=$APP_BASE_NAME" \
    -classpath "$CLASSPATH" \
    org.gradle.launcher.GradleMain "$@"
EOF
  chmod +x "$DEST_ROOT/current/bin/gradle"
fi

# 3. register it with the wrapper
# Gradle's PathAssembler names the directory with the MD5 of the distribution
# URL rendered in base 36 (not hex).
HASH="$(python3 -c "
import hashlib, sys
digest = hashlib.md5(sys.argv[1].encode()).digest()
n = int.from_bytes(digest, 'big')
digits = '0123456789abcdefghijklmnopqrstuvwxyz'
out = ''
while n:
    n, r = divmod(n, 36)
    out = digits[r] + out
print(out or '0')
" "$URL")"
DIST_NAME="gradle-$VERSION-bin"
DIST_DIR="$GRADLE_USER_HOME/wrapper/dists/$DIST_NAME/$HASH"
mkdir -p "$DIST_DIR"
rm -rf "$DIST_DIR/gradle-$VERSION"
cp -a "$DEST_ROOT/current" "$DIST_DIR/gradle-$VERSION"
touch "$DIST_DIR/$DIST_NAME.zip.ok"

echo "Gradle $VERSION installed:"
echo "  distribution : $DEST_ROOT/current"
echo "  wrapper entry: $DIST_DIR"
"$DEST_ROOT/current/bin/gradle" --version 2>&1 | head -8
