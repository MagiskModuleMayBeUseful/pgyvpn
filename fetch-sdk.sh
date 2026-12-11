#!/usr/bin/env bash
# Provision sdk/libpgysdwanclient.so from a PgyVisitor APK.
#
# The Oray SDK is proprietary. It is NOT part of this repository and must not
# be committed or redistributed. Fetch the APK yourself, point this script at
# the file (or a URL), and the extracted .so stays local for the build.
#
# Usage:
#   ./fetch-sdk.sh /path/to/PgyVisitor.apk
#   ./fetch-sdk.sh https://example.invalid/PgyVisitor.apk   (your own mirror)
#   PGY_APK=/path/to/PgyVisitor.apk ./fetch-sdk.sh
#   ./fetch-sdk.sh --strict /path/to/PgyVisitor.apk         (fail on unknown hash)
#
# Known-good: PgyVisitor 6.17.1 (SDK 1.1.1.6), arm64-v8a.
set -euo pipefail

ROOT=$(cd "$(dirname "$0")" && pwd)
SDK_DIR="$ROOT/sdk"
DEST="$SDK_DIR/libpgysdwanclient.so"
KNOWN_SHA256=f745fea05edf77d2acecd1186b249dc10de8f798a9cab1612de50985fbf72b1c

STRICT=0
SRC=
for arg in "$@"; do
    case "$arg" in
        --strict) STRICT=1 ;;
        -h|--help) sed -n '2,16p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
        *) SRC=$arg ;;
    esac
done

if [ -z "$SRC" ] && [ -n "${PGY_APK:-}" ]; then
    SRC=$PGY_APK
fi
if [ -z "$SRC" ]; then
    for f in "$ROOT"/*.apk "$ROOT"/../pkgs/PgyVisitor*.apk "$ROOT"/../pkgs/pgy_android_*.apk; do
        [ -f "$f" ] && { SRC=$f; break; }
    done
fi
if [ -z "$SRC" ]; then
    cat >&2 <<'EOF'
No APK given. Download the official PgyVisitor APK from:
  https://pgy.oray.com/download/
then run:  ./fetch-sdk.sh /path/to/PgyVisitor.apk
EOF
    exit 2
fi

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

case "$SRC" in
    http://*|https://*)
        echo "downloading $SRC"
        curl -fL --retry 3 --connect-timeout 20 -o "$TMP/PgyVisitor.apk" "$SRC"
        APK="$TMP/PgyVisitor.apk"
        ;;
    *)
        [ -f "$SRC" ] || { echo "no such file: $SRC" >&2; exit 2; }
        APK=$SRC
        ;;
esac

unzip -l "$APK" >/dev/null 2>&1 || { echo "not a zip/apk: $APK" >&2; exit 2; }
unzip -p "$APK" lib/arm64-v8a/libpgysdwanclient.so > "$TMP/libpgysdwanclient.so" || {
    echo "APK does not contain lib/arm64-v8a/libpgysdwanclient.so" >&2
    echo "Is this an official PgyVisitor APK? Only the arm64-v8a SDK is shipped." >&2
    exit 1
}
[ "$(head -c 4 "$TMP/libpgysdwanclient.so" | od -An -tx1 | tr -d ' \n')" = "7f454c46" ] || {
    echo "extracted file is not an ELF library" >&2
    exit 1
}

GOT=$(sha256sum "$TMP/libpgysdwanclient.so" | cut -d' ' -f1)
APK_SHA=$(sha256sum "$APK" | cut -d' ' -f1)
echo "sdk sha256: $GOT ($(wc -c < "$TMP/libpgysdwanclient.so") bytes)"
if [ "$GOT" = "$KNOWN_SHA256" ]; then
    echo "matches the known-good SDK (1.1.1.6 from PgyVisitor 6.17.1)"
elif [ "$STRICT" = 1 ]; then
    echo "unknown SDK sha256 (known-good: $KNOWN_SHA256); refusing --strict" >&2
    exit 1
else
    echo "WARNING: unknown SDK sha256; expected $KNOWN_SHA256" >&2
    echo "         The com.oray.vpnnativelib wrappers target 1.1.1.6." >&2
    echo "         If login or the JNI callbacks break, re-check the wrapper signatures." >&2
fi

mkdir -p "$SDK_DIR"
cp -f "$TMP/libpgysdwanclient.so" "$DEST"
chmod 644 "$DEST"

# Local provenance record (gitignored); never commit the APK or this file.
{
    echo "fetched_utc=$(date -u '+%Y-%m-%dT%H:%M:%SZ')"
    echo "source=$SRC"
    echo "apk_sha256=$APK_SHA"
    echo "sdk_sha256=$GOT"
} > "$SDK_DIR/.source"

echo "installed: $DEST"
echo "next:      ./build.sh"
