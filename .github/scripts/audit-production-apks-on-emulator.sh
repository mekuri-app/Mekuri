#!/usr/bin/env bash
# Run verification and emulator smoke checks with actionable, sanitized failure output.
set -euo pipefail

if [[ $# -lt 3 ]]; then
    echo "Usage: $0 <apk-directory> r6 <variant> [variant ...]" >&2
    exit 2
fi
apk_dir=$1
tag=$2
shift 2

run_checked() {
    local label=$1
    shift
    local log_file="$RUNNER_TEMP/$label.log"
    local result details
    if "$@" >"$log_file" 2>&1; then
        cat "$log_file"
    else
        result=$?
        details=$(tail -n 12 "$log_file" | sed -E 's#https?://[^ ]+#<URL>#g' | tr '\n' ';' | cut -c1-700)
        echo "::error title=$label::$details"
        exit "$result"
    fi
}

run_checked verify-production-apks bash "$GITHUB_WORKSPACE/.github/scripts/verify-production-apks.sh" "$tag" "$apk_dir"
run_checked install-production-apks-smoke bash "$GITHUB_WORKSPACE/.github/scripts/install-production-apks-smoke.sh" "$apk_dir" "$tag" "$@"
