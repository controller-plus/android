# Android integration checks

Run the unit suite with Java 17 or newer and the Android SDK configured:

```sh
./gradlew --no-daemon :app:testDebugUnitTest
python3 app/src/test/mutations/mutate.py android
```

The unit suite includes the 3,000-seed upgrade model. The mutation runner requires
a passing baseline and an assertion failure for every mutation; compilation errors
do not count. See [the mutation instructions](../app/src/test/mutations/README.md).

Build and install the debug app and its native checks on an emulator:

```sh
./gradlew --no-daemon :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell pm grant debug.controller.plus android.permission.CAMERA
```

Use `adb -s SERIAL` when more than one device is listed. These checks use local
fixtures and silence button sounds. Run one instrumentation at a time:

```sh
adb shell am instrument -w -r debug.controller.plus.test/controller.plus.IntegrationFixesInstrumentation
adb shell am instrument -w -r debug.controller.plus.test/controller.plus.ReviewerIntegrationInstrumentation
adb shell am instrument -w -r debug.controller.plus.test/controller.plus.AppIntegrationInstrumentation
adb shell am instrument -w -r debug.controller.plus.test/controller.plus.ControllerLookRound3Instrumentation
adb shell am instrument -w -r debug.controller.plus.test/controller.plus.ControllerLookPolishInstrumentation
```

The playtest checks need no host, browser or paired computer:

```sh
adb -s SERIAL shell am instrument -w debug.controller.plus.test/controller.plus.PlaytestInstrumentation
adb -s SERIAL exec-out run-as debug.controller.plus tar -cf - files/pt-android > native-playtest.tar
```

The runner checks drawing, voting, guessing, keypads and held keys at 390×844,
844×390, 320×568 and 932×430 dp. Portrait captures must equal their landscape
counterparts after a quarter turn. Touch events and accessibility bounds use
the same rotation. It also checks feedback migration, received view hints,
fallback cue warnings and delivery to the native feedback player. It saves
PNG captures and `native-results.json` under `files/pt-android`. A portrait-locked
activity check exercises the actual game screen and its LCD notices. Button
sounds are disabled; mute the emulator's media output before running it.

These checks do not establish vibration strength or sensor behavior on hardware.

`IntegrationFixesInstrumentation` joins a real room on the emulator's loopback
port 49138. It checks older role, drawing, guess and keypad packets in both
orientations, long names, offline privacy, fresh-view recovery, and actual input
packets. It captures the controller directly, so private-screen protection remains
enabled. Pass `-e phase before` to capture an older compatible app without running
the new assertions. Screenshots and JSON results are written to the debug app's
files directory. The other room fixtures use ports 49124 and 49128.

`RelayDirectoryInstrumentation` checks the relay list in the running app: the launch
fetch and its saved copy, a remembered computer whose relay only the list names, and
`relay-moved` between relays inside the emulator (followed once, only to a trusted relay).
Build it with `-PrelayDirectoryUrl=http://10.0.2.2:49470/api/relays
-PtrustedRelayOrigins=http://127.0.0.1:49472,http://127.0.0.1:49474`, serve the contract's
list on the host's `127.0.0.1:49470` (`/api/relays`, naming `https://na.relay.test`, and
`/count`, the number of list requests so far), then run
`adb shell am instrument -w -r debug.controller.plus.test/controller.plus.RelayDirectoryInstrumentation`.

For the real pinned TLS checks, start this fixture in a separate terminal:

```sh
python3 scripts/integration_tls_fixture.py --directory /tmp/controller-plus-local-tls
```

It requires Python 3 and OpenSSL with `req -not_before` support, generates a disposable certificate outside the
repository, and listens only on loopback ports 49131 and 49132. Forward those two
ports to the emulator and run the test:

```sh
adb reverse tcp:49131 tcp:49131
adb reverse tcp:49132 tcp:49132
adb shell am instrument -w -r debug.controller.plus.test/controller.plus.ReviewerRealTransportInstrumentation
```

The fixture verifies the test hello before sending its welcome. The native check
pins its certificate, exercises all three terminal candidate closes, tests J1's
input gate and tests desktop admission and direct recovery with a state packet
that omits `room.host`. Matching codes are hidden in its saved screenshots.

Stop the fixture with Ctrl+C, remove the two `adb reverse` rules, and delete its
temporary directory after testing. These are emulator/protocol checks. They do
not establish physical sensor, haptic, purchase, driver or store-release behavior.
