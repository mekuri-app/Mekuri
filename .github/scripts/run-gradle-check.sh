#!/usr/bin/env bash
# Keep CI failures readable in GitHub check annotations as well as full logs.
set -euo pipefail
log=$(mktemp "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/mekka-gradle.XXXXXXXX")
trap 'rm -f "$log"' EXIT
# Maven Central occasionally throttles the shared GitHub-hosted runner address.
# Retry only that explicit transient error; compiler/test and other failures stay fatal.
for attempt in 1 2 3; do
    if ./gradlew "$@" 2>&1 | tee "$log"; then
        exit 0
    fi
    if [[ "$attempt" -eq 3 ]] ||
        ! grep -Eq 'Received status code 429|HTTP 429' "$log" ||
        ! grep -Eq 'Could not resolve|Could not download|Could not get resource' "$log"; then
        break
    fi
    echo "::warning::Maven rate limit; retrying Gradle (attempt $((attempt + 1)) of 3)." >&2
    sleep "$((attempt * 15))"
done
# Prioritize the actual Gradle error instead of spending annotation space on task progress.
message=$(sed -n '/^\* What went wrong:/,/^\* Try:/p' "$log" | head -120 | tr '\n' '|' | cut -c1-20000)
if [[ -z "$message" ]]; then
    message=$(tail -80 "$log" | tr '\n' '|' | cut -c1-20000)
fi
message=${message//'%'/'%25'}
echo "::error::Gradle check failed: $message" >&2
exit 1
