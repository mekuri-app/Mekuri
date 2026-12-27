#!/usr/bin/env bash
# Build tiny stub shared libraries for the few system libraries the Android
# emulator needs but that are not installed in this minimal container:
#
#   libXdamage.so.1, libXfixes.so.3   - DT_NEEDED by the bundled Mesa libGL,
#                                        but no symbol from them is ever used
#   libncurses.so.5                    - terminfo; only setupterm/set_curterm/
#                                        del_curterm are referenced
#   libpulse.so.0                      - PulseAudio; the emulator is always run
#                                        with -no-audio, but QEMU links it
#
# See stubs/libpulse_stub.c for the PulseAudio stub implementation.
set -euo pipefail

SDK="${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}"
OUT="$SDK/emulator/lib64/stubs"
HERE="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$OUT"

cat > "$OUT/stub_term.c" <<'EOF'
/* Minimal terminfo stubs: the emulator's bundled Mesa libGL only calls
 * setupterm()/set_curterm()/del_curterm() and never reads terminfo data. */
static char *fake_term = (char *)"xterm";
static int fake_err = 0;

int setupterm(const char *term, int filedes, int *errret) {
    (void)term; (void)filedes;
    if (errret) *errret = 0;
    return 0;
}
int set_curterm(const char *term) { (void)term; return 0; }
int del_curterm(void) { (void)fake_term; (void)fake_err; return 0; }
EOF

cat > "$OUT/stub_empty.c" <<'EOF'
/* Intentionally empty: the emulator never calls into libXdamage/libXfixes,
 * but the dynamic linker still requires the SONAMEs to resolve. */
int __stub_placeholder(void) { return 0; }
EOF

# qemu expects the PulseAudio symbols to carry the "PULSE_0" version node.
cat > "$OUT/pulse.map" <<'EOF'
PULSE_0 {
  global:
    pa_*;
  local:
    *;
};
EOF

gcc -shared -fPIC -O2 -Wl,-soname,libncurses.so.5 -o "$OUT/libncurses.so.5" "$OUT/stub_term.c"
gcc -shared -fPIC -O2 -Wl,-soname,libXdamage.so.1 -o "$OUT/libXdamage.so.1" "$OUT/stub_empty.c"
gcc -shared -fPIC -O2 -Wl,-soname,libXfixes.so.3  -o "$OUT/libXfixes.so.3"  "$OUT/stub_empty.c"
gcc -shared -fPIC -O2 -Wl,-soname,libpulse.so.0 \
    -Wl,--version-script="$OUT/pulse.map" \
    -o "$OUT/libpulse.so.0" "$HERE/stubs/libpulse_stub.c"

rm -f "$OUT/stub_term.c" "$OUT/stub_empty.c" "$OUT/pulse.map"
ls -la "$OUT"
echo "stubs installed in $OUT"
