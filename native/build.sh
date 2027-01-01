#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
rev=caecfc07cc1ebc5cc13337642ae7641c56455a6d
base="$PWD/app/build/tinyasr"
src="$base/source"
assets="$base/assets/tinyasr"
mkdir -p "$assets" "$base/jni"
if [[ ! -d "$src/.git" ]]; then
  git init -q "$src"
  git -C "$src" remote add origin https://github.com/dkaraush/tinyasr.git
  git -C "$src" sparse-checkout set --no-cone '/src/' '/include/' '/Cargo.toml' '/LICENSE' '/models/hi-mr-ur.tzf.gz' '/models/en-ru-uk.tzf.gz' '/models/silero_vad.onnx.gz'
fi
if ! git -C "$src" cat-file -e "$rev^{commit}" 2>/dev/null; then
  git -C "$src" fetch --depth=1 --filter=blob:none origin "$rev"
fi
git -C "$src" checkout -q --detach "$rev"
git -C "$src" diff --quiet "$rev" --
(
  cd "$src/models"
  sha256sum -c <<'HASHES'
5f537351717b1770462a9d5b5c073e02a8f861b7610afcf517f7b7127cff3840  hi-mr-ur.tzf.gz
5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53  en-ru-uk.tzf.gz
4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13  silero_vad.onnx.gz
HASHES
  gzip -dc hi-mr-ur.tzf.gz > "$assets/hi.tzf"
  gzip -dc en-ru-uk.tzf.gz > "$assets/en.tzf"
  gzip -dc silero_vad.onnx.gz > "$assets/vad.onnx"
)
cp "$src/LICENSE" "$assets/TinyASR-LICENSE"
cp native/Silero-LICENSE "$assets/"
ndk="${ANDROID_NDK_HOME:-${ANDROID_HOME:?Set ANDROID_HOME}/ndk/27.2.12479018}"
bin="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
build() {
  local target="$1" abi="$2" cc="$3"
  mkdir -p "$base/jni/$abi"
  if [[ "$abi" == armeabi-v7a ]]; then export CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_RUSTFLAGS="-C target-feature=+neon"; fi
  rustup target add "$target"
  cargo build --manifest-path "$src/Cargo.toml" --offline --release --features c-api --target "$target" --target-dir "$base/rust"
  "$bin/${cc}33-clang" -std=c11 -shared -fPIC -O3 -Wl,-z,max-page-size=16384 -Wl,--no-undefined \
    -Wl,--exclude-libs,ALL -I"$src/include" native/tiny.c "$base/rust/$target/release/libtinyasr.a" \
    -lm -ldl -llog -lunwind -latomic -o "$base/jni/$abi/libdot_speech.so"
}
build aarch64-linux-android arm64-v8a aarch64-linux-android
build armv7-linux-androideabi armeabi-v7a armv7a-linux-androideabi
