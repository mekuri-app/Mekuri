#!/usr/bin/env bash
# Build a working JDK 21 from the AOSP prebuilt.
#
# Why this is needed: the AOSP JDK prebuilt stores its runtime image
# (lib/modules, a ~141 MB jimage) in Git LFS, and the LFS CDN is not
# reachable from this environment.  Everything else in the prebuilt is a
# normal git blob, including all 69 .jmod files.
#
# Fix: regenerate lib/modules with jlink.
#   * jlink itself lives in the jdk.jlink module, which is shipped as a .jmod.
#   * The Temurin JRE (from PyPI: jdk4py) is used as the bootstrap launcher.
#   * jlink cannot be run from the module path (boot-layer modules must come
#     from a runtime image, and exploded modules fail module hashing), so it is
#     run from the *classpath* (unnamed module) with --add-exports for the
#     java.base internal packages it needs.
#
# The resulting image contains the AOSP java.base, so it is paired with the
# AOSP JVM (libjvm.so) rather than the Temurin one.
#
# Usage: build_jdk.sh [aosp_jdk_dir] [bootstrap_java]
set -euo pipefail

AOSP_JDK="${1:-$HOME/opt/jdk-21}"
BOOT_JAVA="${2:-/tmp/jre4py/jdk4py/java-runtime/bin/java}"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

if [ ! -x "$BOOT_JAVA" ]; then
  echo "bootstrap JVM missing: $BOOT_JAVA" >&2
  exit 1
fi

CP="$WORK/cp"
mkdir -p "$CP"
echo "==> exploding .jmod files onto the classpath"
python3 - "$AOSP_JDK/jmods" "$CP" <<'PY'
import sys, zipfile, os, glob, shutil
jmod_dir, dest = sys.argv[1], sys.argv[2]
for jmod in glob.glob(os.path.join(jmod_dir, '*.jmod')):
    z = zipfile.ZipFile(jmod)
    for n in z.namelist():
        if n.startswith('classes/') and not n.endswith('/'):
            rel = n[len('classes/'):]
            if not rel: continue
            out = os.path.join(dest, rel)
            if os.path.exists(out): continue
            os.makedirs(os.path.dirname(out), exist_ok=True)
            with z.open(n) as src, open(out, 'wb') as dst:
                shutil.copyfileobj(src, dst)
PY

echo "==> collecting --add-exports for java.base internals"
"$BOOT_JAVA" --describe-module java.base > "$WORK/dm.txt"
{ grep '^contains' "$WORK/dm.txt" | awk '{print $2}'
  grep '^qualified exports' "$WORK/dm.txt" | awk '{print $3}'; } | sort -u > "$WORK/pkgs.txt"
EXPORTS=""
while read -r p; do EXPORTS="$EXPORTS --add-exports java.base/$p=ALL-UNNAMED"; done < "$WORK/pkgs.txt"

echo "==> running jlink"
# shellcheck disable=SC2086
"$BOOT_JAVA" -cp "$CP" $EXPORTS jdk.tools.jlink.internal.Main \
  --module-path "$AOSP_JDK/jmods" \
  --add-modules ALL-MODULE-PATH \
  --output "$WORK/rt"

echo "==> installing runtime image into $AOSP_JDK"
cp "$WORK/rt/lib/modules" "$AOSP_JDK/lib/modules.new"
mv "$AOSP_JDK/lib/modules.new" "$AOSP_JDK/lib/modules"
# stale CDS archives no longer match the regenerated image
rm -f "$AOSP_JDK/lib/server/classes.jsa" "$AOSP_JDK/lib/server/classes_nocoops.jsa"

cat > "$AOSP_JDK/bin/javac" <<'EOF'
#!/bin/sh
exec "$(dirname "$0")/java" -m jdk.compiler/com.sun.tools.javac.Main "$@"
EOF
chmod +x "$AOSP_JDK/bin/javac"

echo "==> verifying"
"$AOSP_JDK/bin/java" -version
"$AOSP_JDK/bin/javac" -version
echo "modules: $("$AOSP_JDK/bin/java" --list-modules | wc -l)"
echo "OK: $AOSP_JDK"
