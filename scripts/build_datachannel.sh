#!/bin/bash
set -euo pipefail

# Builds libdatachannel (data channels only) with Mbed TLS from pinned, checksummed upstream
# source archives, for the Android ABIs the app ships. Nothing is installed outside this repo.
# Requires the Android NDK (local.properties sdk.dir or ANDROID_NDK_HOME), CMake, Ninja, Python 3.
# Output: build/datachannel/android/<abi>/{include,lib}, linked by app/src/main/cpp/CMakeLists.txt.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK="$ROOT/build/datachannel"
SRC="$WORK/src"
DOWNLOADS="$WORK/downloads"
OUT="$WORK/android"
JOBS="${DATACHANNEL_JOBS:-$(sysctl -n hw.ncpu 2>/dev/null || nproc)}"
ABIS=(${DATACHANNEL_ABIS:-arm64-v8a x86_64})
ANDROID_PLATFORM=android-26

# Same pins as the iOS app (checked against upstream stable releases on 2026-11-04). Dependency
# commits are the gitlinks in libdatachannel v0.24.6, not independently moving branches.
LIBDATACHANNEL_VERSION=v0.24.6
LIBDATACHANNEL_SHA256=22a66aebebd8dae561d8e5181da96f2fcc203e067c5b2186c07b39af913464c0
LIBJUICE_COMMIT=b89c792e3612faf2f12cf35bcc56857313a06be3
LIBJUICE_SHA256=713b22174e8cb2e06538fa9bac2650bda21b83c86f5128813ab4dcf8f5bea9ed
USRSCTP_COMMIT=fec583d54493f879d2ae44a743423bf8a04371ab
USRSCTP_SHA256=e5c114afe73c9a0ec419fab5f5b3f63f3ce57b09b90d06ea85e63dca8aed3e7c
PLOG_COMMIT=94899e0b926ac1b0f4750bfbd495167b4a6ae9ef
PLOG_SHA256=92a08bce559b5f28aa88d3fd9071567414b9f43a83fe2a05a6dd14f1da536072
MBEDTLS_VERSION=3.6.7
MBEDTLS_SHA256=a7e8bcbec0e6f761b4af24f25677626b35f762f68eef79c08677a363212d11f6

ndk() {
    if [[ -n "${ANDROID_NDK_HOME:-}" && -d "$ANDROID_NDK_HOME" ]]; then echo "$ANDROID_NDK_HOME"; return; fi
    local sdk
    sdk="$(sed -n 's/^sdk\.dir=//p' "$ROOT/local.properties" 2>/dev/null | head -1)"
    sdk="${sdk:-${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}}"
    [[ -n "$sdk" ]] || { echo "Set ANDROID_NDK_HOME or sdk.dir in local.properties." >&2; exit 1; }
    local found
    found="$(ls -d "$sdk"/ndk/*/ 2>/dev/null | sort -V | tail -1)"
    [[ -n "$found" ]] || { echo "No NDK under $sdk/ndk. Install one with the SDK manager." >&2; exit 1; }
    echo "${found%/}"
}
NDK="$(ndk)"
TOOLCHAIN="$NDK/build/cmake/android.toolchain.cmake"
[[ -f "$TOOLCHAIN" ]] || { echo "Missing $TOOLCHAIN" >&2; exit 1; }
for tool in cmake ninja python3 curl; do
    command -v "$tool" >/dev/null || { echo "Missing prerequisite: $tool" >&2; exit 1; }
done
sha256() { if command -v shasum >/dev/null; then shasum -a 256 "$1" | awk '{print $1}'; else sha256sum "$1" | awk '{print $1}'; fi; }
mkdir -p "$DOWNLOADS" "$SRC" "$WORK/logs"
START=$SECONDS

fetch() {
    local archive="$DOWNLOADS/$1" url="$2" expected="$3" destination="$4"
    if [[ ! -f "$archive" ]]; then
        echo "Fetching $1"
        curl --fail --location --retry 3 --connect-timeout 30 --max-time 600 \
            --silent --show-error "$url" -o "$archive.part"
        [[ "$(sha256 "$archive.part")" == "$expected" ]] || { echo "SHA256 mismatch: $archive.part" >&2; exit 1; }
        mv "$archive.part" "$archive"
    fi
    [[ "$(sha256 "$archive")" == "$expected" ]] || { echo "SHA256 mismatch: $archive (remove it to download again)" >&2; exit 1; }
    if [[ ! -f "$destination/.source-sha256" ]] || [[ "$(cat "$destination/.source-sha256")" != "$expected" ]]; then
        rm -rf "$destination.extracting"
        mkdir -p "$destination.extracting"
        tar -xf "$archive" --strip-components=1 -C "$destination.extracting"
        printf '%s\n' "$expected" > "$destination.extracting/.source-sha256"
        rm -rf "$destination"
        mv "$destination.extracting" "$destination"
    fi
}

run_logged() {
    local logfile="$1"
    shift
    if ! "$@" > "$logfile" 2>&1; then
        cat "$logfile" >&2
        return 1
    fi
}

build_abi() {
    local abi="$1" began=$SECONDS
    local dir="$WORK/build/android-$abi"
    # Both libraries must see the same Mbed TLS structure layout. PSA crypto and libdatachannel's
    # worker threads require Mbed TLS's pthread support. Upstream's Mbed TLS DTLS wrapper
    # references the SRTP handshake extension even with NO_MEDIA (no media transport is built).
    local flags='-DMBEDTLS_THREADING_C -DMBEDTLS_THREADING_PTHREAD -DMBEDTLS_SSL_DTLS_SRTP'
    local common=(
        -G Ninja -DCMAKE_BUILD_TYPE=Release
        "-DCMAKE_TOOLCHAIN_FILE=$TOOLCHAIN" "-DANDROID_ABI=$abi" "-DANDROID_PLATFORM=$ANDROID_PLATFORM"
        -DANDROID_STL=c++_static
        "-DCMAKE_C_FLAGS=$flags" "-DCMAKE_CXX_FLAGS=$flags"
        -DCMAKE_POSITION_INDEPENDENT_CODE=ON -DBUILD_SHARED_LIBS=OFF
    )
    echo "Building $abi"
    run_logged "$WORK/logs/$abi-mbedtls-configure.log" \
        cmake -S "$SRC/mbedtls" -B "$dir/mbedtls" "${common[@]}" \
        -DENABLE_PROGRAMS=OFF -DENABLE_TESTING=OFF -DGEN_FILES=OFF \
        -DUSE_STATIC_MBEDTLS_LIBRARY=ON -DUSE_SHARED_MBEDTLS_LIBRARY=OFF
    run_logged "$WORK/logs/$abi-mbedtls-build.log" cmake --build "$dir/mbedtls" --parallel "$JOBS"
    run_logged "$WORK/logs/$abi-datachannel-configure.log" \
        cmake -S "$SRC/libdatachannel" -B "$dir/datachannel" "${common[@]}" \
        -DUSE_MBEDTLS=ON -DUSE_GNUTLS=OFF -DUSE_NICE=OFF -DUSE_NETTLE=OFF \
        -DNO_MEDIA=ON -DNO_WEBSOCKET=ON -DNO_EXAMPLES=ON -DNO_TESTS=ON \
        -DBUILD_SHARED_DEPS_LIBS=OFF -DPREFER_SYSTEM_LIB=OFF \
        -DUSE_SYSTEM_JUICE=OFF -DUSE_SYSTEM_USRSCTP=OFF -DUSE_SYSTEM_PLOG=OFF \
        -Dsctp_build_shared_lib=OFF -Dsctp_build_programs=OFF -Dsctp_debug=OFF \
        -Dsctp_inet=OFF -Dsctp_inet6=OFF -Dsctp_werror=OFF \
        -DCMAKE_DISABLE_FIND_PACKAGE_PkgConfig=ON \
        "-DMbedTLS_INCLUDE_DIR=$SRC/mbedtls/include" \
        "-DMbedTLS_LIBRARY=$dir/mbedtls/library/libmbedtls.a" \
        "-DMbedX509_LIBRARY=$dir/mbedtls/library/libmbedx509.a" \
        "-DMbedCrypto_LIBRARY=$dir/mbedtls/library/libmbedcrypto.a"
    run_logged "$WORK/logs/$abi-datachannel-build.log" \
        cmake --build "$dir/datachannel" --target datachannel --parallel "$JOBS"
    local lib="$OUT/$abi/lib"
    rm -rf "$OUT/$abi"
    mkdir -p "$lib" "$OUT/$abi/include/rtc"
    # plog is header-only; the other six archives travel together.
    cp "$dir/datachannel/libdatachannel.a" "$lib/"
    cp "$dir/datachannel/deps/libjuice/libjuice.a" "$lib/"
    cp "$dir/datachannel/deps/usrsctp/usrsctplib/libusrsctp.a" "$lib/"
    cp "$dir/mbedtls/library/libmbedtls.a" "$dir/mbedtls/library/libmbedx509.a" "$dir/mbedtls/library/libmbedcrypto.a" "$lib/"
    cp "$SRC/libdatachannel/include/rtc/rtc.h" "$SRC/libdatachannel/include/rtc/version.h" "$OUT/$abi/include/rtc/"
    # Keep the C API's advertised features consistent with this build. The header remains MPL-2.0;
    # upstream implementation files are unmodified.
    python3 - "$OUT/$abi/include/rtc/rtc.h" <<'PY'
import pathlib, sys
path = pathlib.Path(sys.argv[1])
text = path.read_text()
for feature in ('MEDIA', 'WEBSOCKET'):
    old = f'#define RTC_ENABLE_{feature} 1'
    if text.count(old) != 1:
        raise SystemExit(f'Unexpected upstream header: {old}')
    text = text.replace(old, f'#define RTC_ENABLE_{feature} 0 // Data-channel-only build')
path.write_text(text)
PY
    printf '%s\n' "$LIBDATACHANNEL_VERSION mbedtls-$MBEDTLS_VERSION $abi" > "$OUT/$abi/.built"
    echo "$abi: $((SECONDS - began))s"
}

fetch "libdatachannel-$LIBDATACHANNEL_VERSION.tar.gz" \
    "https://codeload.github.com/paullouisageneau/libdatachannel/tar.gz/refs/tags/$LIBDATACHANNEL_VERSION" \
    "$LIBDATACHANNEL_SHA256" "$SRC/libdatachannel"
fetch "libjuice-$LIBJUICE_COMMIT.tar.gz" \
    "https://codeload.github.com/paullouisageneau/libjuice/tar.gz/$LIBJUICE_COMMIT" \
    "$LIBJUICE_SHA256" "$SRC/libdatachannel/deps/libjuice"
fetch "usrsctp-$USRSCTP_COMMIT.tar.gz" \
    "https://codeload.github.com/paullouisageneau/usrsctp/tar.gz/$USRSCTP_COMMIT" \
    "$USRSCTP_SHA256" "$SRC/libdatachannel/deps/usrsctp"
fetch "plog-$PLOG_COMMIT.tar.gz" \
    "https://codeload.github.com/SergiusTheBest/plog/tar.gz/$PLOG_COMMIT" \
    "$PLOG_SHA256" "$SRC/libdatachannel/deps/plog"
fetch "mbedtls-$MBEDTLS_VERSION.tar.bz2" \
    "https://github.com/Mbed-TLS/mbedtls/releases/download/mbedtls-$MBEDTLS_VERSION/mbedtls-$MBEDTLS_VERSION.tar.bz2" \
    "$MBEDTLS_SHA256" "$SRC/mbedtls"

for abi in "${ABIS[@]}"; do build_abi "$abi"; done
echo "libdatachannel for Android built in $((SECONDS - START))s: $OUT"
