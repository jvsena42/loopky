#!/usr/bin/env bash
# Downloads the debug symbols of the libpubkycore.so files in an APK or a bundle, and fails if they
# are not from the same build.
#
#     .github/scripts/native-symbols.sh OUTPUT.zip APP.apk|APP.aab
#
# The libraries are published stripped, so AGP has no symbols to put in the bundle and Play has to be
# given them. They are on the same pubky-core-ffi-fork release as the library.
set -euo pipefail

readonly OUTPUT="${1:?OUTPUT.zip}" APP="${2:?APP.apk or APP.aab}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
readonly ROOT
readonly PINS="$ROOT/gradle/pubky-core-ffi.sha256" SYMBOLS=android-native-debug-symbols.zip

version="$(sed -n 's/^pubkyCoreFfi = "\(.*\)"$/\1/p' "$ROOT/gradle/libs.versions.toml")"
pinned="$(awk -v name="$SYMBOLS" '$2 == name { print $1 }' "$PINS")"
[[ -n "$version" && -n "$pinned" ]] || { echo "::error::no version, or no pin for $SYMBOLS" >&2; exit 1; }
readonly TAG="fork-v$version"

build_id() { readelf -n "$1" | sed -n 's/.*Build ID: *//p'; }

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

curl -fsSL --retry 3 -o "$work/symbols.zip" \
    "https://github.com/jvsena42/pubky-core-ffi-fork/releases/download/$TAG/$SYMBOLS"
actual="$(sha256sum "$work/symbols.zip" | cut -d' ' -f1)"
if [[ "$actual" != "$pinned" ]]; then
    echo "::error::the symbols of $TAG hash to $actual, not what $PINS pins" >&2
    exit 1
fi
unzip -q "$work/symbols.zip" -d "$work/symbols"

case "$APP" in
    *.aab) libraries=base/lib ;;
    *) libraries=lib ;;
esac
unzip -q "$APP" "$libraries/*/libpubkycore.so" -d "$work/app"

for abi in arm64-v8a armeabi-v7a x86 x86_64; do
    id="$(build_id "$work/app/$libraries/$abi/libpubkycore.so")"
    if [[ -z "$id" || "$id" != "$(build_id "$work/symbols/$abi/libpubkycore.so.dbg")" ]]; then
        echo "::error::the $abi symbols of $TAG are not from the build of the packaged library" >&2
        exit 1
    fi
    echo "ok: $abi $id"
done
cp "$work/symbols.zip" "$OUTPUT"
