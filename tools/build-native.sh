#!/usr/bin/env bash
# Build arm64-v8a librental_llama.so with llama.cpp.
# Requires: Android NDK r27+ (ANDROID_NDK_HOME), CMake, Git.
# llama.cpp is fetched at a pinned commit into .deps/llama.cpp unless LLAMA_CPP_DIR is set.
set -euo pipefail
cd "$(dirname "$0")/.."

LLAMA_COMMIT="7bbd213072979b31829186d401fdfd8bd917e655"
LLAMA_CPP_DIR="${LLAMA_CPP_DIR:-$PWD/.deps/llama.cpp}"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [ -z "$NDK" ] && [ -d "$HOME/workspace/android-ndk/android-ndk-r27c" ]; then
  NDK="$HOME/workspace/android-ndk/android-ndk-r27c"
fi
if [ -z "$NDK" ] || [ ! -f "$NDK/build/cmake/android.toolchain.cmake" ]; then
  echo "error: Android NDK not found. Set ANDROID_NDK_HOME to NDK r27+." >&2
  exit 1
fi
command -v cmake >/dev/null || { echo "error: cmake not found" >&2; exit 1; }

if [ ! -d "$LLAMA_CPP_DIR/.git" ]; then
  mkdir -p "$(dirname "$LLAMA_CPP_DIR")"
  git clone https://github.com/ggml-org/llama.cpp.git "$LLAMA_CPP_DIR"
fi
if [ "$(git -C "$LLAMA_CPP_DIR" rev-parse HEAD)" != "$LLAMA_COMMIT" ]; then
  git -C "$LLAMA_CPP_DIR" fetch --depth 1 origin "$LLAMA_COMMIT" || git -C "$LLAMA_CPP_DIR" fetch origin
  git -C "$LLAMA_CPP_DIR" checkout "$LLAMA_COMMIT"
fi

BUILD_DIR="$PWD/build/native-arm64"
cmake -S native -B "$BUILD_DIR" \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-23 \
  -DLLAMA_CPP_DIR="$LLAMA_CPP_DIR"
cmake --build "$BUILD_DIR" --config Release -j"${JOBS:-4}"

mkdir -p app/lib/arm64-v8a
cp "$BUILD_DIR/librental_llama.so" app/lib/arm64-v8a/librental_llama.so
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" app/lib/arm64-v8a/librental_llama.so || true
ls -lh app/lib/arm64-v8a/librental_llama.so
