cmake_minimum_required(VERSION 3.22.1)
project(controllerplus_rtc C CXX)

# libdatachannel + Mbed TLS, built from pinned upstream source by scripts/build_datachannel.sh
# (Gradle runs it before the first native build).
set(DATACHANNEL "${CMAKE_CURRENT_SOURCE_DIR}/../../../../build/datachannel/android/${ANDROID_ABI}")
if(NOT EXISTS "${DATACHANNEL}/lib/libdatachannel.a")
  message(FATAL_ERROR "libdatachannel for ${ANDROID_ABI} is missing. Run scripts/build_datachannel.sh.")
endif()

add_library(controllerplus_rtc SHARED rtc_jni.cpp)
target_include_directories(controllerplus_rtc PRIVATE "${DATACHANNEL}/include")
target_compile_features(controllerplus_rtc PRIVATE cxx_std_17)
# Order matters for static archives: users before their dependencies.
target_link_libraries(controllerplus_rtc PRIVATE
  "${DATACHANNEL}/lib/libdatachannel.a"
  "${DATACHANNEL}/lib/libjuice.a"
  "${DATACHANNEL}/lib/libusrsctp.a"
  "${DATACHANNEL}/lib/libmbedtls.a"
  "${DATACHANNEL}/lib/libmbedx509.a"
  "${DATACHANNEL}/lib/libmbedcrypto.a"
  log)
# Keep only the JNI entry points visible; strip the rest.
target_link_options(controllerplus_rtc PRIVATE "-Wl,--exclude-libs,ALL" "-Wl,--gc-sections" "-Wl,-z,max-page-size=16384")

# The catalog controls shelf order. New games arrive as individual C translation units.
file(GLOB POCKET_GAMES CONFIGURE_DEPENDS pocket/games/*.c)
add_library(pocket SHARED pocket_jni.c pocket/pocket.c pocket/catalog.c ${POCKET_GAMES})
target_compile_features(pocket PRIVATE c_std_11)
target_compile_options(pocket PRIVATE -fvisibility=hidden)
target_link_options(pocket PRIVATE "-Wl,--gc-sections" "-Wl,-z,max-page-size=16384")
