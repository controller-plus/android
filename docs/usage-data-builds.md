# Usage data in self-built and first party builds

Usage counts, app health and performance summaries, crash and exit reports, and Play campaign
labels all need an endpoint. Without one the app records nothing, keeps no queue file and no
install ID, and sends nothing. The player's Menu > Help and more > Usage data choice still decides at run
time in every build, and turning it off drops whatever was waiting. App health and crash reports
also need Menu > Help and more > Crash reports, which starts off in every build, upgrades included.

| Build | Endpoint |
| --- | --- |
| Debug or release, no options (a self-built copy) | none |
| Release with `-PfirstPartyBuild=true` | `https://controller.plus/api/events` |
| Debug with `-PfirstPartyBuild=true` | none |
| Any build with `-PanalyticsUrl=<url>` | `<url>` (http or https) |
| Any build with `-PanalyticsUrl=` (empty) | none, also in a first party release |

The official address is compiled only into first party releases (`BuildConfig.OFFICIAL_ANALYTICS_URL`
is empty otherwise). `UsageBuild.endpoint` resolves the options; `UsageBuildTest` covers each row.

Examples:

```sh
# A personal build: no usage data at all.
./gradlew --offline assembleDebug assembleRelease

# Try your own collector.
./gradlew --offline -PanalyticsUrl=http://127.0.0.1:8787/api/events assembleDebug

# The vendor's store build.
./gradlew --offline -PfirstPartyBuild=true assembleRelease
```

Version numbers, the relay directory (`-PrelayDirectoryUrl=`) and trusted relays
(`-PtrustedRelayOrigins=`) are unchanged by these options.

To check a built bundle, read its own `BuildConfig` with `dexdump` from the Android SDK
build-tools: `unzip -o app-release.aab 'base/dex/*' -d bundle` and then
`dexdump bundle/base/dex/classes.dex | grep -A4 "name *: 'OFFICIAL_ANALYTICS_URL'"`. A first party
release shows `value : "https://controller.plus/api/events"`; every other build shows `""`.
