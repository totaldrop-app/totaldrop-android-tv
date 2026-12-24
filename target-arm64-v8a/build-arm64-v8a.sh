#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 The TotalDrop Contributors
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Isolated Android TV build recipe for 64-bit ARM Android TV (arm64-v8a / aarch64-linux-android) (API 31+).

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MODULE_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
RUST_TARGET="aarch64-linux-android"
ANDROID_ABI="arm64-v8a"
API_LEVEL="${ANDROID_API_LEVEL:-31}"
export SOURCE_DATE_EPOCH="${SOURCE_DATE_EPOCH:-1760000000}"

RUST_ONLY=0
BUILD_BUNDLE=0
BUNDLE_ONLY=0
OUT_DIR="${SCRIPT_DIR}/out"

while [[ $# -gt 0 ]]; do
    case "$1" in
        --rust-only) RUST_ONLY=1; shift ;;
        --bundle) BUILD_BUNDLE=1; shift ;;
        --bundle-only) BUILD_BUNDLE=1; BUNDLE_ONLY=1; shift ;;
        --out-dir)
            [[ $# -ge 2 ]] || { echo "Error: --out-dir requires a path" >&2; exit 2; }
            OUT_DIR="$2"
            shift 2
            ;;
        *)
            echo "Unknown argument: $1" >&2
            exit 2
            ;;
    esac
done

resolve_ndk() {
    for candidate in "${ANDROID_NDK_HOME:-}" "${ANDROID_NDK_LATEST_HOME:-}" "${ANDROID_NDK_ROOT:-}"; do
        if [[ -n "${candidate}" && -d "${candidate}" ]]; then
            printf '%s\n' "${candidate}"
            return 0
        fi
    done
    local sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
    if [[ -n "${sdk}" && -d "${sdk}/ndk" ]]; then
        local latest
        latest="$(find "${sdk}/ndk" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
        if [[ -n "${latest}" ]]; then
            printf '%s\n' "${latest}"
            return 0
        fi
    fi
    echo "Error: ANDROID_NDK_HOME (or ANDROID_SDK_ROOT/ndk/<version>) is not set." >&2
    exit 1
}

NDK_DIR="$(resolve_ndk)"
case "$(uname -s)-$(uname -m)" in
    Linux-x86_64) HOST_TAG="linux-x86_64" ;;
    Darwin-arm64|Darwin-x86_64) HOST_TAG="darwin-x86_64" ;;
    *)
        echo "Unsupported NDK host platform: $(uname -s)-$(uname -m)" >&2
        exit 1
        ;;
esac

TOOLCHAIN_BIN="${NDK_DIR}/toolchains/llvm/prebuilt/${HOST_TAG}/bin"
CLANG_BIN="${TOOLCHAIN_BIN}/aarch64-linux-android${API_LEVEL}-clang"
CLANGXX_BIN="${TOOLCHAIN_BIN}/aarch64-linux-android${API_LEVEL}-clang++"
AR_BIN="${TOOLCHAIN_BIN}/llvm-ar"
RANLIB_BIN="${TOOLCHAIN_BIN}/llvm-ranlib"
READELF_BIN="${TOOLCHAIN_BIN}/llvm-readelf"

[[ -x "${CLANG_BIN}" ]] || { echo "Error: missing NDK Clang wrapper ${CLANG_BIN}" >&2; exit 1; }

WORK_DIR="${SCRIPT_DIR}/work"
JNI_OUT="${OUT_DIR}/jniLibs/${ANDROID_ABI}"
mkdir -p "${WORK_DIR}/libgcc_workaround" "${JNI_OUT}"
printf 'INPUT(-lunwind)\n' > "${WORK_DIR}/libgcc_workaround/libgcc.a"

export PATH="${TOOLCHAIN_BIN}:${PATH}"
export CC_aarch64_linux_android="${CLANG_BIN}"
export CXX_aarch64_linux_android="${CLANGXX_BIN}"
export AR_aarch64_linux_android="${AR_BIN}"
export RANLIB_aarch64_linux_android="${RANLIB_BIN}"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="${CLANG_BIN}"
export CARGO_ENCODED_RUSTFLAGS="--remap-path-prefix=${MODULE_ROOT}=/src$(printf '\x1f')-L$(printf '\x1f')${WORK_DIR}/libgcc_workaround$(printf '\x1f')-C$(printf '\x1f')link-arg=-Wl,--hash-style=both$(printf '\x1f')-C$(printf '\x1f')link-arg=-Wl,-z,max-page-size=16384$(printf '\x1f')-C$(printf '\x1f')link-arg=-Wl,-z,common-page-size=16384$(printf '\x1f')-C$(printf '\x1f')link-arg=-Wl,--build-id=sha1"

echo "==> [android-tv/${ANDROID_ABI}] Building audited Rust JNI bridge (${RUST_TARGET})..."
(
    cd "${MODULE_ROOT}"
    cargo build \
        --locked \
        --release \
        -p totaldrop-tv-jni \
        --target "${RUST_TARGET}" \
        --config "${SCRIPT_DIR}/cargo-config.toml"
)

BUILT_SO="${MODULE_ROOT}/target/${RUST_TARGET}/release/libtotaldrop_app_rust.so"
cp -f "${BUILT_SO}" "${JNI_OUT}/libtotaldrop_app_rust.so"

if [[ ! -x "${READELF_BIN}" ]]; then
    READELF_BIN="$(command -v readelf || true)"
fi
[[ -n "${READELF_BIN}" && -x "${READELF_BIN}" ]] || { echo "Error: missing llvm-readelf/readelf for 16 KB ELF verification" >&2; exit 1; }
echo "==> [android-tv/${ANDROID_ABI}] Verifying 16 KB ELF PT_LOAD alignment..."
LOAD_ALIGNS="$("${READELF_BIN}" -lW "${JNI_OUT}/libtotaldrop_app_rust.so" | awk '$1 == "LOAD" { print $NF }')"
[[ -n "${LOAD_ALIGNS}" ]] || { echo "Error: no PT_LOAD segments found!" >&2; exit 1; }
for align in ${LOAD_ALIGNS}; do
    bytes=$((align))
    if (( bytes < 16384 || bytes % 16384 != 0 )); then
        echo "Error: PT_LOAD alignment ${align} (${bytes} B) < 16 KB!" >&2
        exit 1
    fi
done

mkdir -p "${MODULE_ROOT}/ui-android-tv/src/main/jniLibs/${ANDROID_ABI}"
cp -f "${JNI_OUT}/libtotaldrop_app_rust.so" "${MODULE_ROOT}/ui-android-tv/src/main/jniLibs/${ANDROID_ABI}/libtotaldrop_app_rust.so"

if [[ "${RUST_ONLY}" -eq 0 ]]; then
    command -v gradle >/dev/null 2>&1 || { echo "Error: gradle is not on PATH (pass --rust-only for native-only builds)" >&2; exit 1; }
    (
        cd "${MODULE_ROOT}/ui-android-tv"
        if [[ "${BUNDLE_ONLY}" -eq 0 ]]; then
            gradle --no-daemon assembleRelease -PtargetAbi="${ANDROID_ABI}"
            apk="$(find build/outputs/apk/release -maxdepth 2 -type f -name "*${ANDROID_ABI}*.apk" | sort | head -n 1 || true)"
            [[ -n "${apk}" && -f "${apk}" ]] || { echo "Error: expected release APK for ${ANDROID_ABI} not found" >&2; exit 1; }
            cp -f "${apk}" "${OUT_DIR}/totaldrop-tv-0.3.0-beta.7-${ANDROID_ABI}.apk"
        fi
        if [[ "${BUILD_BUNDLE}" -eq 1 ]]; then
            gradle --no-daemon bundleRelease
            aab="build/outputs/bundle/release/totaldrop-android-tv-release.aab"
            [[ -f "${aab}" ]] || { echo "Error: expected release AAB ${aab} not found" >&2; exit 1; }
            cp -f "${aab}" "${OUT_DIR}/totaldrop-tv-0.3.0-beta.7-universal.aab"
        fi
    )
fi

(
    cd "${OUT_DIR}"
    find . -maxdepth 3 -type f \( -name '*.so' -o -name '*.apk' -o -name '*.aab' \) -print0 \
        | sort -z \
        | xargs -0 sha256sum > SHA256SUMS
)
echo "==> [android-tv/${ANDROID_ABI}] Build complete. Artifacts and SHA256SUMS written to ${OUT_DIR}"
