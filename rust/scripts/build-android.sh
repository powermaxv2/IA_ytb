#!/usr/bin/env bash
# Builds the Gulp Rust core (`libgulp_core.so`) for host JVM tests and Android ABIs,
# and generates UniFFI Kotlin bindings into `android/app/src/main/java`.
#
# Usage:
#   ./rust/scripts/build-android.sh [options]
#
# Options:
#   --profile <release|debug>   Cargo build profile (default: release; env: GULP_RUST_PROFILE)
#   --abis "<abi1 abi2 ...>"    Space-separated Android ABIs (default: "arm64-v8a armeabi-v7a x86_64 x86")
#   --host-only                 Build only the host cdylib + Kotlin bindings (skip Android NDK build)
#   --android-only              Build only the Android jniLibs (skip host build + bindings)
#   --bindings-only             Only regenerate Kotlin bindings from an existing host cdylib
#   --out-jni-dir <path>        Override Android jniLibs output directory
#   --out-kt-dir <path>         Override Kotlin bindings output directory
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RUST_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
REPO_ROOT="$(cd "$RUST_DIR/.." && pwd)"
ANDROID_DIR="$REPO_ROOT/android"

PROFILE="${GULP_RUST_PROFILE:-release}"
MIN_SDK="${GULP_ANDROID_MIN_SDK:-24}"
NDK_VERSION="${GULP_ANDROID_NDK_VERSION:-28.2.13676358}"
ABIS="${GULP_ANDROID_ABIS:-arm64-v8a armeabi-v7a x86_64 x86}"
JNI_OUT_DIR="$ANDROID_DIR/app/src/main/jniLibs"
KT_OUT_DIR="$ANDROID_DIR/app/src/main/java"

DO_HOST=1
DO_BINDINGS=1
DO_ANDROID=1

while [[ $# -gt 0 ]]; do
  case "$1" in
    --profile)
      PROFILE="$2"
      shift 2
      ;;
    --abis)
      ABIS="$2"
      shift 2
      ;;
    --host-only)
      DO_ANDROID=0
      shift
      ;;
    --android-only)
      DO_HOST=0
      DO_BINDINGS=0
      shift
      ;;
    --bindings-only)
      DO_HOST=0
      DO_ANDROID=0
      shift
      ;;
    --out-jni-dir)
      JNI_OUT_DIR="$2"
      shift 2
      ;;
    --out-kt-dir)
      KT_OUT_DIR="$2"
      shift 2
      ;;
    -h|--help)
      sed -n '2,15p' "$0"
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      exit 2
      ;;
  esac
done

CARGO_PROFILE_ARGS=()
if [[ "$PROFILE" == "release" ]]; then
  CARGO_PROFILE_ARGS+=(--release)
elif [[ "$PROFILE" != "debug" ]]; then
  echo "Invalid profile: $PROFILE (expected 'release' or 'debug')" >&2
  exit 2
fi

case "$(uname -s)" in
  Darwin*) HOST_EXT="dylib" ;;
  MINGW*|MSYS*|CYGWIN*) HOST_EXT="dll" ;;
  *) HOST_EXT="so" ;;
esac
HOST_CDYLIB="$RUST_DIR/target/$PROFILE/libgulp_core.$HOST_EXT"
# Pass the .rlib to uniffi-bindgen: release cdylibs use `strip = "symbols"`, which strips the
# static UNIFFI_META_* symbols from .symtab while keeping all runtime FFI exports in .dynsym.
HOST_RLIB="$RUST_DIR/target/$PROFILE/libgulp_core.rlib"

resolve_ndk() {
  if [[ -n "${ANDROID_NDK_HOME:-}" && -d "${ANDROID_NDK_HOME}" ]]; then
    echo "$ANDROID_NDK_HOME"
    return 0
  fi
  local sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  if [[ -n "$sdk" && -d "$sdk/ndk/$NDK_VERSION" ]]; then
    echo "$sdk/ndk/$NDK_VERSION"
    return 0
  fi
  if [[ -n "${ANDROID_NDK_LATEST_HOME:-}" && -d "${ANDROID_NDK_LATEST_HOME}" ]]; then
    echo "$ANDROID_NDK_LATEST_HOME"
    return 0
  fi
  if [[ -n "$sdk" && -d "$sdk/ndk" ]]; then
    local latest
    latest="$(ls -1d "$sdk/ndk"/* 2>/dev/null | sort -V | tail -n 1 || true)"
    if [[ -n "$latest" && -d "$latest" ]]; then
      echo "$latest"
      return 0
    fi
  fi
  return 1
}

if [[ "$DO_HOST" -eq 1 ]]; then
  echo "==> Building host libgulp_core.$HOST_EXT ($PROFILE)"
  cargo build --manifest-path "$RUST_DIR/Cargo.toml" -p gulp-ffi "${CARGO_PROFILE_ARGS[@]}"
  echo "    Host cdylib ready for JVM/Robolectric tests: $HOST_CDYLIB"
fi

if [[ "$DO_BINDINGS" -eq 1 ]]; then
  if [[ ! -f "$HOST_RLIB" ]]; then
    echo "Host rlib not found at $HOST_RLIB; build host first." >&2
    exit 1
  fi
  echo "==> Generating UniFFI Kotlin bindings into $KT_OUT_DIR"
  mkdir -p "$KT_OUT_DIR"
  (
    cd "$RUST_DIR"
    cargo run -p uniffi-bindgen -- \
      generate \
      --library "$HOST_RLIB" \
      --language kotlin \
      --no-format \
      --out-dir "$KT_OUT_DIR"
  )
fi

if [[ "$DO_ANDROID" -eq 1 ]]; then
  NDK_DIR="$(resolve_ndk || true)"
  if [[ -z "$NDK_DIR" ]]; then
    echo "Android NDK not found. Install 'ndk;$NDK_VERSION' via sdkmanager or set ANDROID_NDK_HOME." >&2
    exit 1
  fi
  export ANDROID_NDK_HOME="$NDK_DIR"
  echo "==> Building Android jniLibs ($PROFILE, minSdk=$MIN_SDK, NDK=$ANDROID_NDK_HOME)"
  echo "    ABIs: $ABIS"
  mkdir -p "$JNI_OUT_DIR"

  NDK_TARGET_ARGS=()
  for abi in $ABIS; do
    NDK_TARGET_ARGS+=(-t "$abi")
  done

  (
    cd "$RUST_DIR"
    cargo ndk "${NDK_TARGET_ARGS[@]}" --platform "$MIN_SDK" -o "$JNI_OUT_DIR" \
      build -p gulp-ffi "${CARGO_PROFILE_ARGS[@]}"
  )

  # Sanity-check 16 KB ELF page alignment (0x4000) on 64-bit Android ABIs when readelf is available.
  if command -v readelf >/dev/null 2>&1; then
    for abi64 in arm64-v8a x86_64; do
      so="$JNI_OUT_DIR/$abi64/libgulp_core.so"
      if [[ -f "$so" ]]; then
        bad_align="$(readelf -lW "$so" | awk '$1 == "LOAD" && $NF != "0x4000" && $NF != "0x10000" { print $0 }')"
        if [[ -n "$bad_align" ]]; then
          echo "ERROR: $so has LOAD segment(s) without >=16 KB alignment:" >&2
          echo "$bad_align" >&2
          exit 1
        fi
        echo "    Verified 16 KB ELF alignment: $so"
      fi
    done
  fi
fi

echo "==> Done."
