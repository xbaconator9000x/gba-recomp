#!/usr/bin/env bash
# Build the same dynamically loaded LGPL TinyCC used by upstream, for Android.
set -euo pipefail
: "${ANDROID_NDK_HOME:?}"
: "${TCC_BUILD_DIR:?Use a fresh directory outside the checkout}"
mkdir -p "$TCC_BUILD_DIR"
TCC_BUILD_DIR="$(cd "$TCC_BUILD_DIR" && pwd)"
NDK="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
PIN=a338258d309c888bde96b2d1f206299231a54ddf
for ABI in ${TCC_ANDROID_ABIS:-arm64-v8a}; do
  case "$ABI" in
    arm64-v8a) CPU=arm64; TARGET=aarch64-linux-android26;;
    x86_64) CPU=x86_64; TARGET=x86_64-linux-android26;;
    *) echo "unsupported ABI $ABI" >&2; exit 1;;
  esac
  SRC="$TCC_BUILD_DIR/source-$ABI"
  if [ ! -d "$SRC/.git" ]; then
    git clone https://github.com/TinyCC/tinycc "$SRC"
    git -C "$SRC" checkout --detach "$PIN"
  fi
  [ "$(git -C "$SRC" rev-parse HEAD)" = "$PIN" ]
  (cd "$SRC"
    ./configure --cpu="$CPU" --targetos=Android --cc="$NDK/$TARGET-clang" --ar="$NDK/llvm-ar" --disable-static --disable-rpath --config-backtrace=no --config-bcheck=no
    # c2str is a host build helper; do not try to execute Android code.
    "${HOST_CC:-cc}" -DC2STR conftest.c -o c2str.exe
    make -j3 libtcc.so LIBS='-lm -ldl -Wl,-z,max-page-size=16384'
  )
  mkdir -p "$TCC_BUILD_DIR/$ABI"
  cp "$SRC/libtcc.so" "$TCC_BUILD_DIR/$ABI/"
  cp "$SRC/COPYING" "$TCC_BUILD_DIR/$ABI/TinyCC-COPYING"
done
