#!/usr/bin/env bash
# Install the Gradle distribution that the project's wrapper expects.
#
# The wrapper (gradle/wrapper/gradle-wrapper.properties) pins:
#   gradle-9.8.2-bin.zip
# Its sha256 is verified against Gradle's published transparency log
# (https://github.com/f-droid/gradle-transparency-log).
#
# NOTE: services.gradle.org is not reachable from this sandbox (the egress
# allow-list only covers github.com, codeload.github.com, api.github.com,
# registry.npmjs.org, pypi.org and files.pythonhosted.org), so this script
# must be run from an environment that can reach services.gradle.org, or with
# a pre-downloaded zip passed as $1.
#
# Usage:
#   tools/install_gradle.sh                       # download + verify + install
#   tools/install_gradle.sh /path/to/gradle.zip   # install a local copy
set -euo pipefail

VERSION="9.8.2"
SHA256="21bd5da2de49b642904077f38c0efdc7778e92b3ed0889392dca61b97e389607"
DEST="${GRADLE_HOME:-$HOME/opt/gradle-$VERSION}"
URL="https://services.gradle.org/distributions/gradle-$VERSION-bin.zip"

if [ $# -ge 1 ]; then
  ZIP="$1"
else
  ZIP="$(mktemp -d)/gradle-$VERSION-bin.zip"
  echo "==> downloading $URL"
  if ! curl -fL --retry 3 -o "$ZIP" "$URL"; then
    cat >&2 <<EOF

ERROR: could not download $URL

This sandbox only allows egress to github.com / codeload.github.com /
api.github.com / registry.npmjs.org / pypi.org / files.pythonhosted.org.
Run this script from a machine that can reach services.gradle.org, or pass a
pre-downloaded gradle-$VERSION-bin.zip as the first argument:

    tools/install_gradle.sh ~/Downloads/gradle-$VERSION-bin.zip

EOF
    exit 1
  fi
fi

echo "==> verifying sha256"
echo "$SHA256  $ZIP" | sha256sum -c -

echo "==> installing to $DEST"
rm -rf "$DEST"
mkdir -p "$DEST"
unzip -q "$ZIP" -d "$DEST"
mv "$DEST/gradle-$VERSION" "$DEST/current" 2>/dev/null || true

cat > "$HOME/.gradle-wrapper.properties.local" <<EOF
distributionUrl=file\://$ZIP
EOF

echo "Gradle $VERSION installed at $DEST/current"
"$DEST/current/bin/gradle" --version
