#!/usr/bin/env bash
# Downloads the debug symbols of the committed libpubkycore.so files, and fails if they are not from
# the same build.
#
#     .github/scripts/native-symbols.sh OUTPUT.zip [BUNDLE.aab]
#
# The libraries are committed stripped, so AGP has no symbols to put in the bundle and Play has to be
# given them. The release they came from is in shared/pubkycore-android.release. With a bundle, the
# libraries inside it are compared instead of the committed ones.
set -euo pipefail

readonly OUTPUT="${1:?OUTPUT.zip}" BUNDLE="${2:-}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
readonly ROOT
readonly PIN="$ROOT/shared/pubkycore-android.release"

pinned() { sed -n "s/^$1=//p" "$PIN"; }
build_id() { readelf -n "$1" | sed -n 's/.*Build ID: *//p'; }

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

curl -fsSL --retry 3 -o "$work/symbols.zip" \
    "https://github.com/jvsena42/pubky-core-ffi-fork/releases/download/$(pinned TAG)/android-native-debug-symbols.zip"
actual="$(sha256sum "$work/symbols.zip" | cut -d' ' -f1)"
if [[ "$actual" != "$(pinned SYMBOLS_SHA256)" ]]; then
    echo "::error::the symbols of $(pinned TAG) hash to $actual, not what $PIN pins" >&2
    exit 1
fi
unzip -q "$work/symbols.zip" -d "$work/symbols"

libraries="$ROOT/shared/src/androidMain/jniLibs"
if [[ -n "$BUNDLE" ]]; then
    unzip -q "$BUNDLE" 'base/lib/*/libpubkycore.so' -d "$work/bundle"
    libraries="$work/bundle/base/lib"
fi

for abi in arm64-v8a armeabi-v7a x86 x86_64; do
    id="$(build_id "$libraries/$abi/libpubkycore.so")"
    if [[ -z "$id" || "$id" != "$(build_id "$work/symbols/$abi/libpubkycore.so.dbg")" ]]; then
        echo "::error::the $abi symbols of $(pinned TAG) are not from the build of the shipped library" >&2
        exit 1
    fi
    echo "ok: $abi $id"
done
cp "$work/symbols.zip" "$OUTPUT"
