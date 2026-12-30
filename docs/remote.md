# Remote for Android

Remote is a **3DoF motion controller**, like a VR hand controller's rotation tracking, plus a pointer and swing/flick gestures. It tracks rotation 1:1; it does not track or integrate position. Choose **MENU → Shape → Remote**. It works before joining a game too.

![Rally Court on the shared screen with two players at opposite ends of the tennis court](images/tennis.webp)

[Try the Remote in Rally Court](https://controller.plus/play#game=rally-court).

The face has two light olive LCDs and one physical key row: **CENTER · VIEW · MOTION · MENU**. The status LCD says REMOTE and shows the actual game/player and measured connection information. Without a game it says `NO GAME CONNECTED` and `MENU → SCAN QR`. A connection or game notice (a full room, a game that stopped responding, reconnecting, an approval code, the game's own words) covers the status rows with its code and full text, what happened and what to do, as on the other controllers; tap it for the next page or Connection details. Motion problems stay on the motion LCD. Connection details, Scan QR and Disconnect are in MENU; while the game is not responding the notice says MENU → DISCONNECT leaves the room.

**CENTER** sets the current heading as forward and returns the pointer to the middle. Pitch and roll stay visible. A tap fires on release. A 500 ms hold fires once before release, suppresses the following tap and never repeats. Cancellation or sliding off the key cancels a pending action. One short tick plays if button haptics are enabled. CENTER works locally without a game and sends one `remote-center` per connected action. It leaves the current page and measured graph history unchanged.

**VIEW** cycles exactly three pages on the motion LCD:

1. **PHONE 3D:** a phone with screen, speaker, bezel, thickness and rear camera follows the transmitted centred quaternion directly. The red X / green Y / blue Z tripod starts at its centre. A fixed orthographic camera, floor and down marker provide world references. The footer says `CENTER SETS FORWARD`.
2. **TURN SPEED °/s:** four seconds of X/Y/Z turn speed, with signed current values to one decimal. °/s means degrees turned in one second.
3. **ACCELERATION g:** four seconds of gravity-free X/Y/Z acceleration, with signed current values to two decimals. g means acceleration compared with gravity; a resting phone reads about zero.

X is right across the portrait screen, Y is toward the physical top, Z is out of the screen. Landscape and left hand do not change these axes or mirror the object. The camera uses screen x = `0.8660254 X + 0.5 Y`, screen y = `0.25 X − 0.4330127 Y − 0.8660254 Z`, and depth = `0.4330127 X − 0.75 Y + 0.5 Z`. The phone half dimensions are `0.43 × 0.86 × 0.075`. Its pose has no added filter, perspective or pointer scaling.

**MOTION** is always visible. Tap it to turn tracking off, or to start/retry when off or stopped. It shares the Motion preference in MENU. A retry restarts sensor registration. Off, starting, blocked, missing and stopped states replace telemetry with instructions; dragging the LCD still aims. MENU → Controls → Motion help explains the units and recovery: if you enabled **Sensors off** in Android's Quick Settings, turn that tile off, return to the app and tap MOTION. Some phones do not provide that tile. A/B and the optional stick remain usable.

**MENU** has Scan QR and Disconnect on its first page, Motion and Motion help under Controls, and Connection details under Help and more. Closing MENU restores the selected motion page. Remote follows Android's rotation setting and allows portrait and landscape on phones and tablets; opening MENU preserves the current orientation. Portrait stacks status LCD → keys → motion LCD → deck. Landscape places that rail beside the deck. Hand mirrors the rail, keys and thumb controls, with upright text.

The graphs keep real display samples for four seconds, bounded to 512 readings, and leave gaps over 250 ms. All axes share the smallest symmetric range containing their largest absolute sample in that window. Turn-speed steps are ±90, 180, 360, 720, 1440, 2880 and 5760 °/s; acceleration steps are ±0.5, 1, 2, 5, 10, 20, 50 and 100 g. The range, unit, zero and four-second duration remain visible. Display conversion is `rad/s × 180/π`; wire gyro and gesture speeds stay rad/s. Turning motion off or exceeding the 1.2-second freshness deadline clears the pose/history and omits motion from input. No artificial sensor zeros are sent.

The shell, raised deck, collars, gradients and rail use the public browser Remote's geometry and materials. The deck keeps at least 16 dp clear beyond every collar. Landscape keeps the same face-key sizes and legend weights as portrait, flattening the control arrangement when needed. Cutouts and gesture areas are reserved. Physical key targets are at least 44×44 dp. Current graph readings are at least 12 dp, with separate X/Y/Z cells; essential units, scales, page numbers and instructions are at least 10 dp. Motion redraws only the motion LCD, preserving the cached shell and keys.

Off, blocked and stopped PHONE 3D pages keep their title and page number, a 24 dp boxed reticle that follows touch aim, and three recovery lines at the lower left. TURN SPEED and ACCELERATION retain their live X/Y/Z positions with `--` readings and place recovery immediately below; they have no reticle. Both LCDs use the browser's soft scan lines.

A game's first supported mode takes precedence over an older saved mode. A supported mode the player chooses during the game remains selected until leaving. Hand, Buttons and Stick keep the player's Remote preferences. Initial touches on plastic are ignored; buttons stay held through a slide until release or cancellation. Focus loss, menus, disconnects and mode changes release input. Swing strength appears briefly on the glass, including when Android animations are disabled.

## Input and motion

A/B use standard `buttons[0]` and `[1]`. The optional stick uses `axes[0:2]`; the pointer uses `axes[2:4]`, right/down positive, clamped to −1…1. CENTER and MENU never press a game button. CENTER also sends `remote-center` with monotonic uptime milliseconds, the same clock as `input-time`.

Remote uses Android's game rotation vector, gyroscope and linear acceleration sensors at up to 200 Hz, without an extra permission. Samples are processed on the motion thread. Gyro is device-frame rad/s; linear acceleration is divided by exactly 9.80665 to obtain g. Quaternion order is xyzw, active device-to-world, with world Z up. CENTER chooses heading from whichever phone axis lies flatter: `f = rotate(q, [0,1,0])` or `g = rotate(q, [0,0,-1])`. Use `f` when `hypot(f.x,f.y) >= hypot(g.x,g.y)`, otherwise `g`, then `h = atan2(v.x,v.y)`. The centred orientation is `unit(zRotation(h_center) × q)`. Pointer pitch still comes from the top edge. This handles upright grips and leaning toward the player while preserving gravity and tilt. Device axes are x right across the portrait screen, y toward the top, z out of the glass.

The detector implements SDK Remote algorithm 1: pointer full scale at 25° yaw / 18° pitch, 25 ms exponential smoothing, swing start at 3 rad/s and transverse aim speed 2 rad/s, peak at least 4.5 rad/s, low speed below 2 for 40 ms, and a 500 ms maximum candidate. Flick thresholds are 0.8 g start / 1.2 g peak / 0.35 g low for 20 ms, with a 180 ms maximum. Both share a 300 ms cooldown and require 100 ms of quiet to rearm. Gaps over 250 ms cancel candidates. See `RemoteMotion.kt` and the portable fixture in `app/src/test/resources/motion-vectors/` for the complete contract.

Sensor events are detected before display/network coalescing and sent on the reliable event channel. Ordinary input remains on InputPacer's negotiated cadence. Every sensor-backed Remote frame includes motion. After 1.2 seconds without fresh samples, motion is omitted and touch aim remains available. Turning motion off clears the last sample immediately. No artificial sensor zeros are sent. The negotiated `motion-state` status reports readiness.

A game can ask for:

```json
{"kind":"remote","hand":"right","stick":false,"buttons":[{"id":"face.south","label":"Swing"},{"id":"face.east","label":"Lob"}]}
```

Labels are limited to 12 UTF-16 code units. Without a Remote view, the defaults are Right / Two / Off and A/B. Android's Motion setting can turn sensors off while keeping A/B, touch aim and the optional stick usable. M3 means required sensors are missing, M4 means readings stopped, M5 means motion is off. Android's system Sensors off switch and sensor alignment/noise need real-device checks. Game vibration uses the existing feedback player and Game rumble setting.

Both `gamepad` and `remote` views accept `instruments.lcd`: up to three printable ASCII lines of at most 20 characters each. The Remote keeps every supplied line beneath the heading and route.

When a `gamepad` or `remote` view lists the active mode in `modes`, Android sends `controller-mode`, for example `{ "mode": "remote" }`. The mode is `gamepad`, `wheel`, `flight` or `remote`. It reports a mode chosen in MENU or selected by a new game mode list, suppresses repeated reports from unchanged views, and reports once again after a join or reconnect. Other view kinds and unlisted modes do not produce the event.

After a welcome, the mode report can precede the next view so the host can choose the view for that mode. Private game actions stay suspended while waiting for that view.

## Checks

`RemoteReferenceTest` checks browser-exported layout fixtures across 128 size/hand/button/stick combinations and portrait/landscape face-key equality. `RemotePhoneGeometryTest` checks 44 label layouts captured from the browser SVG. These fixtures are included in the repository; JVM tests require no other checkout.

`RemoteV4Instrumentation` renders 390×844, 844×390, 320×568 and 932×430 dp in both hands, with Swing/Feed, no stick, PLAYER · P1 and three game rows. It covers every motion page in live/off/blocked/stopped states, plus touch-aim reticles. It checks the browser shell path, painted-shell containment, 16 dp deck clearance, key colours, collar colours, soft scan lines, text fit and recovery positions. It also writes separate native shape masks for shell, deck, keys and both glasses so a browser comparison can measure each edge without text or shadows.

```sh
./gradlew --no-daemon --max-workers=2 -PanalyticsUrl= \
  :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <serial> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s <serial> shell am instrument -w \
  debug.controller.plus.test/controller.plus.RemoteV4Instrumentation
```

Retrieve `remote-v4-results.json` and its listed PNG files with `adb -s <serial> exec-out run-as debug.controller.plus cat files/<name>`. These are native Canvas fixtures using an injected four-second motion stream, not physical sensor readings. Use a disposable, silent emulator. The face runner does not start an Activity or contact a server.

`RemoteV3Instrumentation -e part transport` checks `controller-mode` over a loopback WebSocket game, including MENU changes, game-selected changes, repeated views, repeated welcomes and a socket reconnect. It also verifies incoming game rows and a route before RTT. Its older face and matrix groups retain the previous containment contract; use `RemoteV4Instrumentation` for the current browser face. Paired text and the motion stream in these images are drawing fixtures, not measured telemetry.

```sh
./gradlew --no-daemon --max-workers=2 -PanalyticsUrl= \
  :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <serial> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s <serial> shell am instrument -w -e part transport \
  debug.controller.plus.test/controller.plus.RemoteV3Instrumentation
```

Retrieve `remote-v3-results-transport.json` and the PNG filenames it lists from the debug app's files directory. The older `regressions` and `matrix` groups remain available for their historical face checks. Images are native rasters at the emulator's density; viewport sizes are logical dp. Use a disposable, silent emulator. The loopback fixture uses port 49560 and contacts no external service.

For behavior checks, use the Remote v2 `motion` and `off` groups. They inject real-format samples through a debug-gated sensor hook and use the same detector, recentring, input and drawing paths as the app. They check all six shared upright CENTER vectors, release/500 ms hold/cancel, G2, unpaired drag, motion toggle/retry, stale clearing and off/starting/blocked/missing/stopped motion. It verifies MENU preserves page and orientation without overriding the Activity orientation policy. Its local game listens on emulator loopback port 49560. It opens no external link.

```sh
./gradlew --no-daemon --max-workers=2 \
  -PtestRunner=controller.plus.RemoteV2Instrumentation \
  :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <serial> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s <serial> shell am instrument -w -r -e part motion \
  debug.controller.plus.test/controller.plus.RemoteV2Instrumentation
adb -s <serial> shell am instrument -w -r -e part off \
  debug.controller.plus.test/controller.plus.RemoteV2Instrumentation
```

Use a disposable, silent emulator: the runner changes display size/density and animation settings. `-e part matrix`, `motion` or `off` selects a subset. PNGs and `remote-v2-polish-results-<part>.json` go to the debug app's files directory; retrieve them with `adb exec-out run-as debug.controller.plus cat files/<name>`. `RemoteMotionTest` covers the six vectors in `motion-vectors/center.json`, both vertical poles, preserved gravity/tilt and unclamped 1:1 orientation, alongside the shared algorithm vectors. `RemotePhoneGeometryTest` checks the shared camera, model dimensions and label fit through full rotations. `RemoteTelemetryTest` checks measured-axis history, paging, gaps and clearing. `RemoteLayoutTest` checks mirrored geometry, keys, wells and panel bounds across phone/tablet configurations. Emulator samples do not validate real sensor noise, grip comfort or physical haptics.

The following runners cover earlier connection, reporting and controller features.

Run `./gradlew testDebugUnitTest`. `RemoteMotionTest` runs the SDK's 23 synthesized streams with 0.000001 tolerance and tests the Android unit/axis conversion. The fixture is vendored so tests do not depend on another checkout. Android device QA uses `RemoteTransparencyInstrumentation`, built with `-PtestRunner=controller.plus.RemoteTransparencyInstrumentation` and a local fixture on ports 48401/48402 (48403 supplies an expired certificate). The fixture must be explicitly trusted with `-PtrustedRelayOrigins=http://10.0.2.2:48401`. The test APK includes a mail target that only displays the draft and checks temporary screenshot access; it does not send mail. Never use real pairing material in tests.


The offline visual checks run without a game or network fixture:

```sh
./gradlew --no-daemon --max-workers=2 \
  -PtestRunner=controller.plus.ControllerLookAndroidInstrumentation \
  :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <serial> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s <serial> shell am instrument -w -e part all \
  debug.controller.plus.test/controller.plus.ControllerLookAndroidInstrumentation
```

`part` can also be `matrix`, `notices`, `panels`, `input` or `bars`. For panel captures, `-e device small`, `standard`, `large` or `tablet` selects one profile; restart the debug app between profiles. Landscape checks rotate the disposable emulator display, including on tablets. Native PNGs and result files are written to the debug app's files directory with the `look-android-` prefix. The matrix covers 320×568, 320×640, 390×844, 430×932 and 800×1280 dp. It subtracts padded circles from the actual Android deck path, checks console bounds, types into the report with the controller keyboard, checks Copy, and injects A/B and stick touches. These are offline layout and input checks; they do not validate sensors, real-network latency or grip comfort.

Round 2 checks use a WebSocket fixture built into the test APK, on emulator loopback port 49124. No other checkout or running server is required:

```sh
./gradlew --no-daemon --max-workers=2 \
  -PtestRunner=controller.plus.ControllerLookRound2Instrumentation \
  :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <serial> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s <serial> shell am instrument -w -e device standard \
  debug.controller.plus.test/controller.plus.ControllerLookRound2Instrumentation
```

`device` selects small (320×640), standard (390×844), large (430×932) or tablet (800×1280), in dp. `modes` can select a comma-separated subset of `gamepad,remote,surface,wheel,flight`; `-e part variants` runs only the additional layouts. Use a disposable emulator: the runner changes its display size and density. Files use the `look-round2-` prefix. It checks hardware and game-part bounds, compares every pixel outside the LCDs and their connection lamps before/during/after notices, receives real host and admission frames, and taps DISCONNECT through Android input. It checks the close reason, neutral controls, absence of retries, and a fresh seat after another scan. Compact pads, game surfaces with SELECT, surfaces without a game LCD, and older game views are also covered. These checks cover local protocol behavior, not a production relay or physical-device networking.


Round 3 uses the same local fixture on emulator loopback port 49124:

```sh
./gradlew --no-daemon --max-workers=1 \
  -PtestRunner=controller.plus.ControllerLookRound3Instrumentation \
  :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <serial> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s <serial> shell am instrument -w -e device standard \
  debug.controller.plus.test/controller.plus.ControllerLookRound3Instrumentation
```

Use a disposable, silent emulator. The runner changes its display size/density and rotates the emulator display. It disables the emulator's first-run fullscreen prompt. Profiles are small (320×568), standard (390×844), large (430×932) and tablet (800×1280), in dp. `part` may select `modes`, `codes`, `catalog` or `matrix`. `phase=before` captures the earlier APK without asserting new behavior. Native screenshots, LCD-only stress captures and `look-round3-results-<device>.json` are saved in the debug app's files directory. The runner supplies long names, Developer server, Mobile data and 9999 ms on purpose, measures actual LCD glyph outlines, checks complete values and resting text lines, drops a real local WebSocket and verifies suspended private actions and recovery. Dummy secret screens have screenshot protection cleared only by instrumentation to record evidence. Full controller images use their supported orientations: landscape hardware modes, portrait Remote, and both orientations on the tablet where supported. Extra forced portrait phone cases capture only the LCD as a narrow-slot stress test. Camera-unavailable checks do not establish real camera scanning.


## Controller-look review regressions

The Guide keeps every explanation on a framed LCD, with physical scroll, Back, Next and Close keys. Its mode page previews Gamepad, Wheel, Flight and Remote. The supported older `desktop` view uses one fixed controller viewport: a recessed trackpad, connection LCD, text LCD, bundled keyboard and physical system keys. It retains the existing `system` and `desktop-mode` events and the computer's permission checks. `textInput: false` omits text entry. No system keyboard or scrolling app form is used.

```sh
./gradlew --no-daemon --max-workers=1 \
  -PtestRunner=controller.plus.ControllerLookFixesInstrumentation \
  :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <serial> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s <serial> shell am instrument -w -r -e device standard \
  debug.controller.plus.test/controller.plus.ControllerLookFixesInstrumentation
```

Use one disposable, silent emulator. Set its density to 320 and its physical size to twice the selected dp profile before launching: small 320×568, standard 390×844, large 430×932, tablet 768×1024. The runner uses a local WebSocket fixture on port 49126. `part` can select `guide`, `remote` or `desktop`; the default runs all three. Native PNGs and `fixes-<device>-results.json` are saved in the debug app's files directory. The checks cover all Guide pages and desktop layouts in both orientations, all eight Remote configurations, actual key input, tablet rotation, and the fixed CENTER slot through game loss and return. `baseline=true` records the previous APK without asserting the corrected presentation.

## Controller polish checks

Game surfaces keep keyboard and action-key proportions in portrait. Rows of key groups can place their single actions below the grids; spare height goes to the LCD. Event IDs and paths stay the same. Declarative surfaces use the whole portrait tablet viewport, while the traditional landscape controllers keep their existing tablet framing.

Notices advance every 2.5 seconds, matching the browser and iPhone. A code badge and page count stay on the glass; narrow LCDs omit NEXT when only the counter fits. Body type is at least 10 dp, with no horizontal compression. Tap the glass for the next page; the last page wraps to the first. A one-page status opens Connection details. Remote notices now use the status LCD and MENU; VIEW only cycles its three motion pages. Changing network attempt or ping samples keeps the current page. Transient messages wait for every page to be drawn, then give the final page at least 2.5 seconds before expiry. Paging never changes controller geometry.

Get Pro is a controller console with LOOKS, PLANS and ACCOUNT keys. All three pages keep the live finish preview and manual finish keys. Benefits, Play prices, renewal terms, ownership and errors appear on framed LCDs with physical scroll keys. Plan, purchase, restore, subscription and legal-link actions use physical keys. The existing debug price preview is an offline fixture and cannot start a purchase.

```sh
./gradlew --no-daemon --max-workers=1 \
  -PtestRunner=controller.plus.ControllerLookPolishInstrumentation \
  :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <serial> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s <serial> shell am instrument -w -r -e device standard \
  debug.controller.plus.test/controller.plus.ControllerLookPolishInstrumentation
```

Use the same four display profiles and density as the fixes checks above. This runner needs no server and does not open store, download, mail or legal links. It replays saved SDK Ink Heist and Signal Vault surface packets, takes native screenshots in both orientations, sends real key and paging touches, checks notice glyphs and every rendered character, checks transient expiry, and verifies all three Pro pages. Geometry captures disable Android animations; the standard profile briefly enables them to verify that the Pro colour wash changes native pixels. The physical finish keys are checked too. `baseline=true` captures the prior APK without asserting the fixes. `part=full` isolates the full gamepad notice. It saves `polish-<device>-results.json` and PNGs in the debug app's files directory. JVM checks also cover every bundled keyboard's proportions, event/path preservation, notice wrapping and network-sample page retention.
