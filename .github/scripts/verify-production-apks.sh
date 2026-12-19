#!/usr/bin/env bash
# Audit already-generated production APKs in a draft release. This script never signs APKs.
set -euo pipefail

if [[ $# != 2 || $1 != r6 ]]; then
    echo "Usage: $0 r6 <apk-directory>" >&2
    exit 2
fi

tag=$1
apk_dir=$2
repo=${GITHUB_REPOSITORY:?GITHUB_REPOSITORY is required}
mkdir -p "$apk_dir"

release_id=$(gh api "/repos/$repo/releases?per_page=100" \
    --jq ".[] | select(.tag_name == \"$tag\" and .draft == true) | .id" | head -n 1)
[[ -n $release_id ]] || { echo "No draft release found for $tag." >&2; exit 1; }
r5_release_id=$(gh api "/repos/$repo/releases?per_page=100" \
    --jq '.[] | select(.tag_name == "r5" and .draft == false) | .id' | head -n 1)
[[ -n $r5_release_id ]] || { echo "No published R5 baseline release found." >&2; exit 1; }

fetch_asset() {
    local release=$1 name=$2 destination=$3
    local asset_record asset_id expected_digest actual_digest
    asset_record=$(gh api "/repos/$repo/releases/$release/assets?per_page=100" \
        --jq ".[] | select(.name == \"$name\") | [.id, .digest] | @tsv" | head -n 1)
    [[ -n $asset_record ]] || { echo "Missing release asset: $name" >&2; exit 1; }
    IFS=$'\t' read -r asset_id expected_digest <<< "$asset_record"
    [[ $expected_digest == sha256:* ]] || { echo "GitHub did not report a SHA-256 digest for $name." >&2; exit 1; }
    gh api -H 'Accept: application/octet-stream' "/repos/$repo/releases/assets/$asset_id" > "$destination"
    [[ -s $destination ]] || { echo "Downloaded asset is empty: $name" >&2; exit 1; }
    actual_digest="sha256:$(sha256sum "$destination" | cut -d' ' -f1)"
    [[ $actual_digest == "$expected_digest" ]] || {
        echo "Downloaded asset digest mismatch for $name." >&2
        exit 1
    }
    echo "$name: downloaded bytes match GitHub release digest."
}

for abi in arm64-v8a x86_64 universal armeabi-v7a x86; do
    filename="Mekuri-$abi-$tag.apk"
    fetch_asset "$release_id" "$filename" "$apk_dir/$filename"
done
fetch_asset "$r5_release_id" Mekuri-universal-r5.apk "$apk_dir/Mekuri-universal-r5.apk"

build_tools=$(find "${ANDROID_HOME:?ANDROID_HOME is required}/build-tools" -mindepth 1 -maxdepth 1 -type d -printf '%f\n' | sort -V | tail -n 1)
zipalign="$ANDROID_HOME/build-tools/$build_tools/zipalign"
apksigner="$ANDROID_HOME/build-tools/$build_tools/apksigner"
aapt="$ANDROID_HOME/build-tools/$build_tools/aapt"
for tool in "$zipalign" "$apksigner" "$aapt"; do
    [[ -x $tool ]] || { echo "Missing Android build tool: $tool" >&2; exit 1; }
done

fingerprint() {
    local verification line
    if ! verification=$("$apksigner" verify --verbose --print-certs "$1" 2>&1); then
        echo "apksigner verification failed for $(basename "$1"): $verification" >&2
        return 1
    fi
    while IFS= read -r line; do
        case $line in
            *"certificate SHA-256 digest:"*)
                local digest=${line#*certificate SHA-256 digest:}
                digest=${digest# }
                if [[ -n $digest ]]; then
                    printf '%s\n' "$digest"
                    return 0
                fi
                ;;
        esac
    done <<< "$verification"
    echo "Could not find the SHA-256 signer fingerprint in apksigner output for $(basename "$1")." >&2
    return 1
}

r5_fingerprint=$(fingerprint "$apk_dir/Mekuri-universal-r5.apk") || { echo "Could not read R5 certificate fingerprint." >&2; exit 1; }
[[ -n $r5_fingerprint ]] || { echo "R5 certificate fingerprint is empty." >&2; exit 1; }

for abi in arm64-v8a x86_64 universal armeabi-v7a x86; do
    apk="$apk_dir/Mekuri-$abi-$tag.apk"
    stage="verifying signature for $abi"
    current_fingerprint=$(fingerprint "$apk") || { echo "Could not read $abi certificate fingerprint." >&2; exit 1; }
    [[ -n $current_fingerprint && $current_fingerprint == "$r5_fingerprint" ]] || {
        echo "$abi certificate does not match the R5 universal baseline." >&2
        exit 1
    }
    stage="checking alignment for $abi"
    "$zipalign" -c -P 16 4 "$apk"
    stage="checking package and version metadata for $abi"
    badging=$("$aapt" dump badging "$apk")
    package_line=${badging%%$'\n'*}
    [[ $package_line == "package: name='app.mekka' versionCode='6' versionName='0.1.6' "* ]] || {
        echo "Unexpected package/version metadata for $abi: $package_line" >&2
        exit 1
    }
    echo "$abi: signature matches R5; package and version metadata verified; alignment verified."
done

python3 "$(dirname "$0")/verify-apk-contents.py" "$tag" "$apk_dir"
sha256sum "$apk_dir"/Mekuri-*-"$tag".apk
