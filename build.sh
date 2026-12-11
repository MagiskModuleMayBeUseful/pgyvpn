#!/usr/bin/env bash
# Builds the Magisk module zip: host dex + arm64 JNI helper + the Oray SDK.
# The SDK library is taken from the user's own PgyVisitor APK; the official
# app does not need to be installed on the device at runtime. Keep the
# generated zip private (the SDK is Oray proprietary software).
set -euo pipefail

ROOT=$(cd "$(dirname "$0")" && pwd)
SDK=${ANDROID_HOME:-$HOME/Android/Sdk}
BUILD_TOOLS=${BUILD_TOOLS:-$SDK/build-tools/36.0.0}
PLATFORM=${PLATFORM:-$SDK/platforms/android-36/android.jar}
NDK=${NDK:-$SDK/ndk/29.0.14206865}
CLANG=${CLANG:-$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android24-clang}
MIN_API=${MIN_API:-26}
# Proprietary SDK extracted from the user's own PgyVisitor APK. Keep the
# resulting module zip private; do not redistribute it.
SDK_SO=${PGY_SDK_SO:-$ROOT/sdk/libpgysdwanclient.so}
if [ ! -s "$SDK_SO" ]; then
    echo "error: libpgysdwanclient.so not found at $SDK_SO" >&2
    echo "run ./fetch-sdk.sh /path/to/PgyVisitor.apk first," >&2
    echo "or set PGY_SDK_SO=/path/to/libpgysdwanclient.so" >&2
    exit 1
fi

OUT=$ROOT/out
STAGE=$OUT/module
rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" "$STAGE" "$ROOT/module/host" "$ROOT/module/lib"

echo "==> javac"
find "$ROOT/host/src" -name '*.java' > "$OUT/sources.txt"
javac -source 1.8 -target 1.8 -Xlint:-options -bootclasspath "$PLATFORM" \
    -d "$OUT/classes" @"$OUT/sources.txt"

echo "==> d8"
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
bash "$BUILD_TOOLS/d8" --release --min-api "$MIN_API" --lib "$PLATFORM" \
    --output "$OUT/dex" @"$OUT/classes.txt"
cp "$OUT/dex/classes.dex" "$ROOT/module/host/pgy-host.dex"

echo "==> ndk"
CLANG_CMD=("$CLANG")
if ! "$CLANG" --version >/dev/null 2>&1 && command -v steam-run >/dev/null 2>&1; then
    # NixOS cannot execute the generic-linux NDK binaries directly
    CLANG_CMD=(steam-run "$CLANG")
fi
"${CLANG_CMD[@]}" -shared -fPIC -O2 -Wall -Wextra \
    -Wl,-z,noexecstack -Wl,-z,max-page-size=16384 \
    -o "$ROOT/module/lib/libpgyhost.so" "$ROOT/native/pgyhost.c"

echo "==> stage"
cp -a "$ROOT/module/." "$STAGE/"
cp -f "$SDK_SO" "$STAGE/lib/libpgysdwanclient.so"
chmod 755 "$STAGE/service.sh" "$STAGE/post-fs-data.sh" "$STAGE/uninstall.sh" \
    "$STAGE/bin/pgyctl.sh"
chmod 755 "$STAGE/META-INF/com/google/android/update-binary"
chmod 644 "$STAGE/module.prop" "$STAGE/defaults.env" \
    "$STAGE/host/pgy-host.dex" "$STAGE/lib/libpgysdwanclient.so" "$STAGE/lib/libpgyhost.so" \
    "$STAGE/webroot/index.html"
chmod 755 "$STAGE/lib/libpgyhost.so"

echo "==> zip"
cd "$STAGE"
zip -r -q "$OUT/pgyvpn-0.2.0.zip" .
cd "$ROOT"
sha256sum "$OUT/pgyvpn-0.2.0.zip"
ls -la "$OUT/pgyvpn-0.2.0.zip" "$STAGE/host/pgy-host.dex" \
    "$STAGE/lib/libpgyhost.so"
