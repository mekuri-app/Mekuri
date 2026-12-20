#!/usr/bin/env bash
# Keep CI failures readable in GitHub check annotations as well as full logs.
set -euo pipefail
log=$(mktemp "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/mekka-gradle.XXXXXXXX")
trap 'rm -f "$log"' EXIT
if ./gradlew "$@" 2>&1 | tee "$log"; then
    exit 0
fi
message=$(tail -35 "$log" | tr '\n' '|' | cut -c1-6000)
message=${message//'%'/'%25'}
echo "::error::Gradle check failed: $message" >&2

if [[ " $* " == *" testDebugUnitTest "* ]]; then
    python3 - <<'PY'
import glob
import xml.etree.ElementTree as ET

failures = []
for file in glob.glob("app/build/test-results/testDebugUnitTest/TEST-*.xml"):
    try:
        root = ET.parse(file).getroot()
    except ET.ParseError:
        continue
    for case in root.iter("testcase"):
        failure = case.find("failure")
        if failure is None:
            failure = case.find("error")
        if failure is None:
            continue
        detail = " ".join((failure.get("message", ""), " ".join(failure.itertext()))).strip()
        detail = " ".join(detail.split())[:3000]
        failures.append(f"{case.get('classname', 'test')} > {case.get('name', 'unknown')}: {detail}")

for failure in failures:
    failure = failure.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
    print(f"::error title=Unit test failure::{failure}")
PY
fi
exit 1
