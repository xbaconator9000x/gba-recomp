#!/usr/bin/env bash
# Build a ROM-free engineering APK. NDK 27c, build-tools 35 and Android 35
# platform are known inputs. The SDK/NDK/signing key are not part of the repo.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_NDK_HOME:?Android NDK root required}"
: "${ANDROID_BUILD_TOOLS:?Android build-tools directory required}"
: "${ANDROID_PLATFORM_JAR:?android.jar path required}"
: "${JAVA_HOME:?JDK path required}"
: "${ANDROID_PREVIEW_KEYSTORE:?Existing private preview keystore required}"
: "${ANDROID_PREVIEW_KEY_ALIAS:?Key alias required}"
: "${ANDROID_PREVIEW_KEYSTORE_PASSWORD:?Key password required}"
export PATH="$JAVA_HOME/bin:$PATH"
NDK="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$NDK/aarch64-linux-android26-clang"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"
export CARGO_TARGET_X86_64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"
export CARGO_PROFILE_RELEASE_DEBUG=0
export CARGO_PROFILE_RELEASE_LTO=false
export CARGO_PROFILE_RELEASE_CODEGEN_UNITS=8
OUT="${ANDROID_PREVIEW_OUTPUT:-$(pwd)/android/out}"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/apk"
rm -rf "$OUT/apk/lib"
for ABI in ${ANDROID_PREVIEW_ABIS:-arm64-v8a}; do
  case "$ABI" in
    arm64-v8a) TARGET=aarch64-linux-android;;
    x86_64) TARGET=x86_64-linux-android; export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="$NDK/x86_64-linux-android26-clang";;
    *) echo "unsupported ABI $ABI" >&2; exit 1;;
  esac
  mkdir -p "$OUT/apk/lib/$ABI"
  cargo build --locked --release -p gba-android-player --target "$TARGET"
  cp "target/$TARGET/release/libgba_android_player.so" "$OUT/apk/lib/$ABI/"
  "$NDK/llvm-strip" --strip-debug "$OUT/apk/lib/$ABI/libgba_android_player.so"
  if [ -n "${TCC_BUILD_DIR:-}" ]; then
    test -f "$TCC_BUILD_DIR/$ABI/libtcc.so"
    cp "$TCC_BUILD_DIR/$ABI/libtcc.so" "$OUT/apk/lib/$ABI/"
  fi
done
SOURCE=android/app/src/main
mapfile -t SOURCES < <(find "$SOURCE/java" -type f -name "*.java")
"$JAVA_HOME/bin/javac" --release 8 -classpath "$ANDROID_PLATFORM_JAR" -d "$OUT/classes" "${SOURCES[@]}"
mapfile -t CLASSES < <(find "$OUT/classes" -name '*.class' -type f)
"$ANDROID_BUILD_TOOLS/d8" --min-api 26 --lib "$ANDROID_PLATFORM_JAR" --output "$OUT/dex" "${CLASSES[@]}"
"$ANDROID_BUILD_TOOLS/aapt2" link -I "$ANDROID_PLATFORM_JAR" --manifest "$SOURCE/AndroidManifest.xml" --min-sdk-version 26 --target-sdk-version 34 --version-code 8 --version-name 0.4.8-android-hd-preview -o "$OUT/base.apk"
cp "$OUT/dex/classes.dex" "$OUT/apk/classes.dex"
mkdir -p "$OUT/apk/assets/licenses"
cp LICENSE-MIT LICENSE-APACHE THIRD-PARTY.md "$OUT/apk/assets/licenses/"
if [ -n "${TCC_BUILD_DIR:-}" ]; then
  cp "$TCC_BUILD_DIR/arm64-v8a/TinyCC-COPYING" "$OUT/apk/assets/licenses/"
  printf "%s\n" "TinyCC source (LGPL-2.1): https://github.com/TinyCC/tinycc/tree/a338258d309c888bde96b2d1f206299231a54ddf" > "$OUT/apk/assets/licenses/TinyCC-SOURCE.txt"
fi
(cd "$OUT/apk" && zip -q -r "$OUT/base.apk" classes.dex lib assets)
"$ANDROID_BUILD_TOOLS/zipalign" -f -p 4 "$OUT/base.apk" "$OUT/aligned.apk"
"$ANDROID_BUILD_TOOLS/apksigner" sign --ks "$ANDROID_PREVIEW_KEYSTORE" --ks-key-alias "$ANDROID_PREVIEW_KEY_ALIAS" --ks-pass env:ANDROID_PREVIEW_KEYSTORE_PASSWORD --out "$OUT/GBA-Recomp-Android-Preview.apk" "$OUT/aligned.apk"
"$ANDROID_BUILD_TOOLS/apksigner" verify --verbose --print-certs "$OUT/GBA-Recomp-Android-Preview.apk"
"$ANDROID_BUILD_TOOLS/aapt2" dump badging "$OUT/GBA-Recomp-Android-Preview.apk"
