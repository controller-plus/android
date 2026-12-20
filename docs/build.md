# Build Controller+ for Android

[Overview](../README.md) · [Platform reference](reference.md) · [License](../LICENSE.md)

After cloning, install Gitleaks and run `python3 scripts/setup_git.py` to turn on the repository’s Git hooks. All commands below run at the repository root.

## Build

Install JDK 17 or later and the Android SDK with Platform 36, NDK `27.1.12297006` (the `ndkVersion` in `app/build.gradle.kts`) and SDK CMake 3.22.1. The native library script also needs Bash, `cmake`, `ninja`, `python3`, `curl` and `shasum` or `sha256sum` on the `PATH`. Set `ANDROID_HOME` or `sdk.dir` in an ignored local.properties file. The script takes the newest NDK under the SDK, so if several are installed set `ANDROID_NDK_HOME` to the `27.1.12297006` folder. The first build runs `scripts/build_datachannel.sh`. It downloads pinned, checksummed releases of libdatachannel, libjuice, usrsctp, plog and Mbed TLS, and compiles them for arm64-v8a and x86_64 under `build/`. Then run:

```sh
./gradlew --no-daemon --max-workers=2 assembleDebug
./gradlew --no-daemon --max-workers=2 assembleRelease
```

The project targets SDK36 and supports API26+. APKs appear under `app/build/outputs/apk/`. Release output is unsigned unless you sign it with your own key: set the environment variable `CONTROLLER_PLUS_UPLOAD_PROPERTIES` to a properties file outside the repository with `storeFile`, `storePassword`, `keyAlias` and `keyPassword` (`storeFile` may be relative to that file). Then `./gradlew bundleRelease` writes a signed `app/build/outputs/bundle/release/app-release.aab`. Never commit a keystore, its properties or store credentials. Debug installs as `debug.controller.plus` beside release and enables cosmetic Pro previews; release uses `controller.plus` and store entitlements.

Self-built debug and release copies record and send no usage data. Only the vendor's store release, built with `-PfirstPartyBuild=true`, reports to `https://controller.plus/api/events`, and the player can turn it off (see Usage data below). `-PanalyticsUrl=…` sends to your own endpoint, and `-PanalyticsUrl=` sends nothing in any build. The options are listed in [Usage data builds](usage-data-builds.md). A computer reads or changes the phone's settings only when it is remembered or the player allows it; see [Player settings and game requests](settings-consent.md).

## Usage data

Personal builds start with usage reporting off. See [build switches](usage-data-builds.md) for the settings that distinguish a self-build from an official release.
