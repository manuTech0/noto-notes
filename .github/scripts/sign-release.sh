#!/usr/bin/env bash
set -euo pipefail

: "${ANDROID_HOME:?Android SDK location is required}"
: "${ANDROID_KEYSTORE_BASE64:?Configure the ANDROID_KEYSTORE_BASE64 secret}"
: "${ANDROID_KEYSTORE_PASSWORD:?Configure the ANDROID_KEYSTORE_PASSWORD secret}"
: "${ANDROID_KEY_ALIAS:?Configure the ANDROID_KEY_ALIAS secret}"
: "${ANDROID_KEY_PASSWORD:?Configure the ANDROID_KEY_PASSWORD secret}"

input_dir=app/build/outputs/apk/release
output_dir=release-apks
tools="$ANDROID_HOME/build-tools/36.0.0"
scratch="$(mktemp -d)"
cleanup() {
    if [[ -f "$scratch/release.keystore" ]]; then
        rm -- "$scratch/release.keystore"
    fi
    rmdir -- "$scratch"
}
trap cleanup EXIT
umask 077
printf '%s' "$ANDROID_KEYSTORE_BASE64" | base64 --decode > "$scratch/release.keystore"
unset ANDROID_KEYSTORE_BASE64
mkdir -p "$output_dir"

sign() {
    local source="$input_dir/app-$1-release-unsigned.apk"
    local target="$output_dir/noto-notes-$2.apk"
    "$tools/zipalign" -P 16 -c 4 "$source"
    "$tools/apksigner" sign \
        --ks "$scratch/release.keystore" \
        --ks-key-alias "$ANDROID_KEY_ALIAS" \
        --ks-pass env:ANDROID_KEYSTORE_PASSWORD \
        --key-pass env:ANDROID_KEY_PASSWORD \
        --v4-signing-enabled false \
        --out "$target" "$source"
    "$tools/apksigner" verify --verbose "$target"
}

sign universal universal
sign armeabi-v7a arm32
sign arm64-v8a arm64

cd "$output_dir"
sha256sum noto-notes-universal.apk noto-notes-arm32.apk noto-notes-arm64.apk > SHA256SUMS.txt
