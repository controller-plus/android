# Android reference

[Overview](../README.md) · [Build from source](build.md) · [Support and security](../SECURITY.md)

- [Joining from the phone camera](#joining-from-the-phone-camera)
- [Use](#use)
- [Control modes](#control-modes)
- [Reaching a computer from another network](#reaching-a-computer-from-another-network)
- [Bluetooth controller (Android 9+)](#bluetooth-controller-android-9)
- [Children (Google Play's Families policy)](#children-google-plays-families-policy)
- [Languages](#languages)
- [Validation](#validation)

## Keyboard layouts

The drawn keyboard includes 90 letter layouts. It follows the language selected on the phone unless the game or the computer requests a specific layout. The globe cycles through that layout, the phone's and English, skipping duplicates. On the same screen an updated layout keeps the text so far. New screens still begin with an empty field.

The phone includes the layouts locally. Long-press a key for its alternatives. Indic vowels include dependent signs. Chinese provides Pinyin letters without a candidate list. Changing the phone layout never changes a computer's system keyboard.

## Joining from the phone camera

The game QR opens https://controller.plus/g and the desktop QR uses https://controller.plus/j. The invitation stays after the hash. Open in Controller+ on the website uses https://www.controller.plus/open/g or https://www.controller.plus/open/j. The app maps these two handoffs back to the original host before pairing. The browser controller stays at https://controller.plus/join.

System delivery requires verified App Links. The hosted association lists the Play signing certificate. Personal and locally signed builds can use Scan QR or Enter Code in the app. No additional permission or camera scan in the app is needed when Android hands it a verified link.

## Use

![How to choose between a game QR and the desktop app QR](images/two-paths.png)

Open a computer companion or integrated game's host screen, then scan its QR. Without a working camera, press **ENTER CODE** on the scan screen (or choose **Enter code** on the pairing menu) and type the six characters shown under the computer's QR on the controller's own keyboard (digits and capitals on one board; 0, 1, I, L, O, S and Z, which codes never use, are dimmed; a hardware keyboard types too, its S as 5 and its Z as 2). JOIN looks the code up at `https://controller.plus/api/join-codes/<CODE>` (five seconds at most) and uses the join link it returns exactly as a scanned QR code: the same parsing, trust checks and pairing. Only the code is sent, and it is not saved. Read the live connection type and measured ping on the controller's LCD. **Menu > Help and more > Connection details** shows the last 100 timestamped steps. Status codes explain the current step and what to do. **Report a problem** opens an editable email to hello@controller.plus, with Copy report available without a mail app. See [connection details and privacy](connection-details.md).

**Menu → Shape → Remote** is a one-handed 3DoF controller with 1:1 rotation, a live 3D phone, XYZ motion graphs, pointer aim, swing/flick events, A/B and an optional stick. CENTER always resets heading; VIEW pages the motion LCD. Hand mirrors the controls. Touch aim and buttons keep working without sensors. See [Remote and its motion units](remote.md). Controller+ for Mac, Windows and Linux turns the phone into a controller for any game on the computer; get it at [controller.plus/downloads](https://controller.plus/downloads).

Input uses wire format 1. These are a few bytes per change, identical to the SDK's `src/wire.mjs`, and are paced per route: buttons at once, analog coalesced. When the game offers one, input travels over a direct WebRTC data channel (libdatachannel through a small JNI bridge). The WebSocket relay remains the fallback. If the direct link fails, the hosted service may assign a nearby relay. libjuice relays over UDP only, so networks that block UDP stay on the WebSocket. Native companion connections verify the certificate fingerprint carried in the QR and the normal hostname.

**Menu > Sound and vibration** has the sound and vibration of the buttons apart from those of a game. Verified custom PCM WAVs are cached; built-in effects cover missing downloads. SoundPool preloads cues. Vibration strength depends on hardware amplitude support. Data Saver suppresses custom downloads. Losing focus (the notification shade, a dialog) releases every control and pauses input but keeps the connection, so play resumes at once. Going to the background stops effects and disconnects; coming back reconnects.

Mouse/keyboard access requires an encrypted native route and approval on the computer. A new connection or resumed seat requires approval again. Google Play Billing queries the lifetime product `pro.controller.plus` (purchase option `lifetime`) and subscriptions `pro.controller.plus.monthly` / `pro.controller.plus.annual` (base plans `monthly` / `yearly`). Any current purchased, unsuspended plan unlocks Pro; lifetime takes precedence. The Pro page offers all three plans, starting with Monthly, using Play's formatted prices and billing periods. It includes restore, subscription management, Terms and Privacy. New purchases are acknowledged and recorded once; the server proof includes the provider, purchase token and product ID, plus Play's signed purchase (`purchaseJson`, exactly as signed, and `signature`) so a server can verify it offline. Real purchases and server verification still need Play testing; debug capture prices never enter release builds.

The app loads the last plan confirmed by Google Play before it draws the controller. Lifetime purchases have no local time limit. If Play is offline, a subscription can unlock local features for up to seven days after its last successful check. A failed query never extends that window. A successful subscription query updates only subscriptions. The lifetime purchase is checked separately. Confirmed loss of access turns Pro off without deleting the saved colors, effects or sound pack.

On the first launch after updating from an older version, an existing Pro finish can stay on screen until the store responds. A saved finish cannot unlock new paid choices. The local plan cache contains no purchase proof. Premium relay access still requires a purchase verified by the server.

System Back closes an open LCD menu or settings first. While a game has a menu open, Back is the red back key: the game gets button 1 and decides what closes. It also leaves Practice or Bluetooth mode. With nothing open it leaves the app (predictive back on Android 13 and later).

### Practice

Press the orange **PRACTICE** key before you join a game. Each kind of controller has four small pixel games:

| Gamepad | Wheel | Flight | Remote |
| --- | --- | --- | --- |
| Gem Rush | Coast Run | Sky Rings | Stack Up |
| Tiny Punch | Hill Hopper | Water Bomber | Marble Run |
| Boom Buddy | Lawn King | Ace Patrol | Home Run |
| Star Swarm | Tiny Drift | Moon Lander | Gone Fishing |

Tap the left or right edge of the display to choose a game and the middle to play. The games show the signs and colors of your own buttons. **BACK** goes back to the games, and from there to the controller. Android's own Back does the same. Your best score in each game stays on the phone.

![Tiny Punch on the gamepad, with a cross, circle, square and triangle on the round keys](images/tiny-punch.webp)

The games are plain C in `app/src/main/cpp/pocket`, the same files as in the SDK. A game draws 192 x 128 pixels (160 x 144 on the Remote), 60 times a second.

### Versions and networks

The hello tells the game which app and version this is (`app: { platform: "android", version }`) and the phone's network (`wifi`, `cellular`, `ethernet`, `other` or `unknown`, from the default network). A phone with volume buttons lists `input.volume-keys` in the hello's capabilities. A gamepad, Remote or surface view can then carry `volumeKeys: { up, down }` with the name of a button or the id of a surface's key; the keys press only what the controller draws (`VolumeKeys.kt`). A server that says `status: 1` in its welcome also gets `status` frames when the network changes. A game that needs a newer Controller+ shows an update prompt that names the game and both versions; **Update** always opens `https://controller.plus/update?platform=android`, never a link a server sent, and the app stops reconnecting to that game. The LCD border shows three signal dots, lit from the bottom: three up to 40 ms, two up to 100 ms or before the first measurement, and one above that or when slow. Lit dots are green, or orange on mobile data. The status light is green when connected, amber while connecting or slow (including round trips of 250 ms or more), red when the connection needs a new pairing, and dark in home or practice mode. Bluetooth uses the same light but has no signal dots because it has no round-trip measurement. Once per launch, after joining on mobile data, a 3-second line says Wi-Fi is faster. **Settings → Version** shows the version, build and install ID.

### Usage data

In a build with a usage endpoint (the official store release), the app creates a random install ID (32 hexadecimal characters) and sends batched events every 30 seconds and when it goes to the background: opens, QR scans, typed join codes (found, not found or too many tries; never the code), joins, play and practice minutes, Pro screen views, purchases, update prompts and mode changes. Purchase events include product, price/currency, order ID and purchase token. Events exclude names and controller input; the service can associate an install's country with the request. These records are linked to the installation, not anonymous. The Play install referrer supplies only campaign labels (`utm_source`, `utm_medium`, `utm_campaign`, `utm_content`, `utm_term`). Device advertising identifiers, click IDs, website visitor IDs and the full referrer are not sent. The manifest explicitly removes the advertising-ID permission so a dependency cannot restore it. The referrer library uses `com.google.android.finsky.permission.BIND_GET_INSTALL_REFERRER_SERVICE`; network status uses `ACCESS_NETWORK_STATE`. **Menu > Help and more > Usage data** set to Off stops usage and attribution, clears queued events and cancels pending analytics requests. It cannot recall data already received, stop Pro verification or stop store renewal/refund notifications. Upgrades clean saved attribution before sending. Capture and test runs send nothing, including Firebase Test Lab and Play's pre-launch report. A join is counted once per new pairing, and play and practice minutes keep their progress across a pause or reconnect.

Events are captured on the calling thread and built, saved and sent on one low-priority worker. The queue (at most 300 events, kept in the app's private files) is written at most once every two seconds while events arrive and at once when the app goes to the background. A batch holds at most 50 events and 32,768 bytes. Each event keeps the version and process it was recorded under, so events saved before an update are sent with their own version. After a failed send the next try waits 30 seconds, doubling to at most 10 minutes. Each process adds a random session to its batches, which a later run never reuses.

### Visits and games

These events say where people stop on their way to a game (`VisitLog.kt`). Screens, modes and reasons come from fixed lists. A game's name, an address, a typed code and anything a person wrote are never part of them.

| Event | When | Fields |
| --- | --- | --- |
| `visit_end` | the app leaves the front | `s` seconds in front, `last` screen, `path` (up to 12 screen names), `joins`, `first` (the first visit after installing) |
| `join` | a game or computer answers a new connection | `by` (`qr`, `code`, `link`, `again` for a saved computer), `ms` from the scan or tap (or from the answer, when the phone asked for a name) to the controller, `route` (`local`, `direct`, `relay`), `kind` (`desktop` or `game`) |
| `join_fail` | somebody gives up before a game or computer answered | `by`, `kind`, `s` seconds, `code`: the status code on the screen, `name` or `age` when they stopped at that question, `none` while it was still connecting |
| `play_end` | the connection is over | `mode`, `kind`, `s` seconds connected, `why` (`left`, `lost`, `closed`, or `app` when the app was put away), `back` (times it reconnected), `input` (whether anything was pressed in this game at all), `code` when a status code was on the screen |
| `worked` | "Did it work?" was answered: one question on the controller's screen when somebody's first game is over. Skip sends nothing | `yes`, and the game's `mode` and `kind` |
| `join_code` | a typed code was looked up | `result` (`ok`, `miss`, `limited`), and of a code that was not found its `len` and `shape` (`digits`, `letters`, `mixed`) |

The screen in front is read every 0.4 seconds and only a change is kept, in memory. A visit ends when the app leaves the screen. Its events are saved and sent at that moment.

### App health

With Menu > Help and more > Crash reports on, the app also sends small health summaries (`perf_*` events, implemented in `Performance.kt`). Crash reports is off until the player turns it on, on new installs and upgrades alike, and it needs Usage data: switching Usage data off switches it off too, and it stays off when Usage data comes back on. They carry counts and times only, never a URL, code, name, address, controller input, exception text or stack. Each one also carries the build number, how the app was installed (`play`, `sideload`, `debug` or `emulator`), `os: android`, the major Android version, the device class (`phone`, `tablet`, `computer` for ChromeOS, `other` for TV), the interface language chosen through L10n and the screen in front. Opens carry the same fields. Each summary has a random record ID so a resent batch can be counted once.

- `perf_launch`: milliseconds from the process start to the first frame of the first window, once per process. A process that started more than five seconds before the activity (started for another reason) reports no launch.
- `perf_frames`: Android's frame metrics for the visible window, counted on a background thread. A frame is late past Android's own deadline (Android 12 and later) or one display refresh (earlier versions, from the refresh rate read when the window becomes visible). Slow is over 50 ms and frozen is 700 ms or more. Missed refreshes are estimated from the refresh interval. Lost metric reports are counted separately as `dropped`. A summary is sent after 30 seconds of visible time or when the window stops, and windows under five seconds carry into the next. The window's first frame is not counted. UI stalls are not measured.
- `perf_visit`: visible time, reported when the app goes to the background (`background`), when it closes (`close`) and every 10 minutes (`interval`). A gap of more than three minutes between checkpoints is not counted. A language change, which recreates the screen, continues the same visit.
- `perf_link`: round trips from the connection's existing ping probes while a game is connected, per route (`local`, `direct`, `relay`, `pro` or `game`), with the count, sum, peak, round trips of 150 ms or more, and reconnects after a working connection dropped. A summary closes when the route changes, every 10 minutes, on leaving a game and in the background. Bluetooth has no round-trip measurement and reports none.
- `perf_exit`: on Android 11 and later, the next start reads Android's record of earlier exits (`ApplicationExitInfo`). Only crashes (`crash`), native crashes (`native`, with the signal number), ANRs (`anr`) and low-memory kills while the app was visible (`memory`) count. Force stops, swipes from recents, updates and background memory reclaim are never reported. Each process tags itself with its version and build as its process state summary, and only tagged exits are reported, under the build they happened in. No trace or description is read. An exit is reported once. Exits from before Crash reports (or Usage data) was switched on are never reported. Android 8 to 10 report no exits, because the app installs no crash handler of its own.

Switching Crash reports or Usage data off removes the frame listener, discards anything counted and deletes the queued health summaries. Health summaries queued by an earlier release are deleted at launch unless Crash reports is on. Nothing is collected while either is off, and capture and test runs collect nothing.

## Control modes

**Menu → Shape** switches between Gamepad, Wheel, Flight and Remote. The menu's first page has the ways into and out of a game, **Mouse & keys** while a computer is connected, Shape and four short lists: **Controls** (buttons, sticks, letters, tilt and language), **Look**, **Sound and vibration**, and **Help and more** (name, connection details, contact, guide, privacy and version). The back key leads from a list to the first page, and from there out of the menu. The chosen mode is the controller everywhere, including the home screen: pairing and messages run on its own LCD. The menu hands over to the console shape while it is open, and a new shape appears when it closes. Each mode is drawn like the pad, in every finish, and games see a standard controller:

- **Wheel.** A leather flat-bottom rim with shift lights, brake and gas at the edges, a D-pad and A B X Y under the thumbs, and L and R at the ends of the dash. The gas stays where the thumb leaves it: slide it down to slow. The brake takes over while it is pressed, and the gas goes on from its level afterwards. The menu, START, a pause, a new round, a lost connection or another controller drops it to zero. With **Gas pedal** set to Returns it springs back, and the four buttons change sides with the D-pad. The dash row has MENU and SELECT on the left, START and CENTER on the right. Tilt the phone to steer. Straight ahead is level for the way the screen is turned; CENTER makes the way you hold the phone straight ahead and keeps it (pressed while level, it goes back to level). With **Steering** set to Drag, drag the rim instead; the hub straightens the wheel. Left stick X steers, RT is gas, LT is brake, L and R are LB and RB, the D-pad is buttons 12 to 15, and Select and Start are buttons 8 and 9.
- **Flight.** An attitude instrument, a throttle lever that stays where it is left, a D-pad beside it, L and R at the ends of the dash, LINK, MAX and STALL lamps, and a guarded FIRE button with B X Y. Pulled below zero the lever brakes, and springs back to zero. The dash row has MENU and SELECT on the left, START and LEVEL on the right. Tilt the phone to roll, measured from the horizon, and pitch, measured from the way you held the phone at launch; LEVEL makes the current hold level. With **Flying** set to Drag, drag the instrument instead. The left stick rolls and pitches, the right stick Y and RT are throttle, LT is the brake, A is FIRE, L and R are LB and RB, the D-pad is buttons 12 to 15, and Select and Start are buttons 8 and 9.

A game can put big buttons of its own on the wheel and the flight stick, one or two on each side, such as **DRIFT** beside the brake and **BOOST** beside the gas. The D-pad, the four buttons, L, R and SELECT are away then, the display is wider and START is a round key with a thin red line. You don't have to aim: anywhere beside the pedal presses the big button there. A button that uses up a charge has a thin red line around it that shows how much is left, and a small mark where it starts to work. Up to that mark the lights are grey. When the game is gone, START says DISCONNECT.

When a game opens a menu, the phone shows the same list. The arrows move, the green check key picks, the red back key goes back, and a tap picks a row. MENU is still the phone's own menu. On a gamepad connected to the phone, the arrows or the left stick move, the bottom button picks and the right one goes back. The game hears nothing else from it until the list closes.

The wheel's LCD has a live steering gauge; the flight stick's belongs to the game. Tilt reads the gravity sensor at up to 200 Hz on its own thread, and each display frame takes the newest reading: the wheel turns in the frame being drawn and never trails the hands. Steering only turns the wheel's (or the attitude ball's) own render node; the rest of the controller is not re-recorded, and phones with partial screen updates repaint only that region. Raw sensor readings are not sent. While steering or flying by tilt, touches on the rim, hub or instrument do nothing, so a resting thumb never holds the steering. **Smoothing** is Off by default; Light, Normal or Strong apply a one-euro filter that steadies a still hand while keeping fast turns sharp. The wheel has a small **Dead zone** around straight ahead (2% by default, rescaled so full lock is still reached). Its centre and lock clicks have hysteresis, so a steady hand does not make them chatter. Flight **Sensitivity** sets the tilt for full deflection: Low 60°, Normal 40° or High 25° of roll; pitch uses seven-eighths of that.

## Recognize the controls

| Two sticks | Flight |
| --- | --- |
| ![The dual-stick layout includes a D-pad and two analog sticks](images/dual-stick.webp) | ![The regular flight stick: a throttle and a D-pad on the left, the horizon in the middle, X, Y and A and a large FIRE button on the right](images/flight-regular.webp) |

Open **Menu > Controls > Layout** on your phone to choose a layout. The same screen changes for games with custom controls.

![A gamepad whose four round keys say DASH, FIRE, SWAP and JUMP](images/key-words.webp)

A game can print its own words on the round keys of the gamepad, wheel and flight stick, so you see what each key does. Your choice under **Button letters** applies again when the game ends. Making a game? [Name the keys with `faceLabels`](https://controller.plus/docs/input-api#gamepad-wheel-flight-and-remote).

The phone's volume buttons change the volume until a game gives them a job. The controller's screen then says it once, such as `VOL+ JUMP` and `VOL- DASH`, and each one works like the button of that name on the screen: press it, hold it, let go. Android passes a volume press on up to 0.15 seconds later than a touch, so use the screen when every moment counts. **Menu > Controls > Volume buttons** can also make them L and L2 in every game, or keep them for the volume. In the menu, on the home screen and in the background they always change the volume.

A game with several players can give you a name and a color. The name, such as `P1 TEAL`, appears on the controller's screen, and the edge around the gamepad, wheel, flight stick or Remote glows in the color. Both end when you leave the game. Making a game? [Send the name and the color with your view](https://controller.plus/docs/private-views).

![Two controllers with the same camo pattern: Pixel Camo in green and brown, and the same finish painted teal and orange with a matte body](images/own-colors.webp)

**Menu > Look > Colours** paints the body, buttons, D-pad and accent in your own colors, on any finish. Hold left or right to move along a bar. **Reset** brings the original color back. **Surface**, the next row, makes the body glossy or matte. The controller behind the menu changes as you go. Your own colors and Matte stay when you have Pro.

## Reaching a computer from another network

The desktop app's QR code carries its relay room (`relay=<room>~<token>`, plus `relayorigin` when the relay is not controller.plus). If the computer's local address does not answer within about 2.5 seconds, the app joins that room through the relay instead.

A computer this phone paired with over the encrypted local link is remembered with its relay address. From another network, the app asks the relay for the computer by address. The computer proves it holds the pairing first; then the phone answers with its own proof. Both proofs are HMAC-SHA256 keyed by the SHA-256 of the pairing key's text. The relay only sees nonces and proofs, and the phone keeps its seat.

controller.plus is the app's own relay. The app learns the others (in other regions) from `https://controller.plus/api/relays`, so a new relay needs no app update. Only that address, over HTTPS, can add a relay: never a QR code, a computer, a game or another relay. The list is saved and fetched again when it is older than its `maxAgeSeconds` (6 hours by default), and at once, at most once a minute, when a QR code, a remembered computer or a relay's `relay-moved` answer names a relay the app does not trust yet. A failed fetch keeps the saved list. The request carries no install ID or other data. A relay may answer a phone's hello with `relay-moved` and another relay's origin when the room or computer lives there; the app follows that once per connection attempt, only to a trusted relay, and remembers it for that computer. Pro purchase proofs go only to trusted relays over HTTPS.

Self-builds can list more relays at build time: `-PtrustedRelayOrigins=https://relay.example` (comma-separated). `-PrelayDirectoryUrl=https://relays.example/api/relays` reads the list from another address, and `-PrelayDirectoryUrl=` turns it off.

## Bluetooth controller (Android 9+)

On supported phones, use Controller+ as a standard Bluetooth HID gamepad without Wi-Fi or the desktop companion. Allow Bluetooth access (Nearby devices on Android 12+) and turn on Bluetooth, then open **Bluetooth controller**. The option appears only when Android's HID Device profile is available; otherwise the app explains why it is unavailable.

Open Bluetooth settings on the computer, Steam Deck or Android TV so it can be found, then tap **Choose computer**. The computer is picked in Android's own device list (the Companion Device Manager, as Google Play's Families policy requires for apps whose audience includes children), the phone pairs with it (accept the code on both screens) and connects. The app sees only the computers picked this way, listed under **Your computers** with **Connect**; it never lists the phone's other paired devices and never makes the phone discoverable, so it needs only `BLUETOOTH_CONNECT` (Nearby devices) on Android 12+, plus `BLUETOOTH` and `BLUETOOTH_ADMIN` up to Android 11. Some phones need Location turned on while Android's list searches. Keep Controller+ open while playing. Android's Back action returns to Bluetooth settings and releases held inputs; **Disconnect** ends the connection.

## Children (Google Play's Families policy)

The app's audience includes children. A typed name, typed words and drawings reach the game and the other players, so the phone asks a birth year once (and the month only when the year alone cannot tell), the first time someone types their own name or a game asks them to type or draw. It never asks at launch and never for the generated nickname the name box starts with. Under 13, the phone sends its nickname, typing and drawing stay off until an adult turns **Menu > Help and more > Sharing** on with their own year of birth, usage data starts off, and the install referrer's campaign labels are never read; from 13, the typed name goes and the campaign labels are read once. The answer stays on the phone. **Menu > Help and more > Privacy** and the name box open `https://controller.plus/privacy`. The rules live in `Sharing.kt`; `SharingTest` checks them.

Compatible hosts see a generic gamepad whose HID service is named **Controller+**, with two sticks, independent analog trigger reports, an eight-way D-pad and A/B/X/Y, LB/RB, Back/Start and stick-click buttons. The existing touch pad's trigger buttons send released/fully pressed values. This is not an Xbox/XInput controller: some games may need Steam Input or manual mapping, and Chrome may expose a non-standard mapping. Rumble, motion and background play are not supported. Phone manufacturers can omit the required profile, and compatibility and mapping on Windows, macOS, SteamOS and Android TV still require real-device testing.

## Languages

Open **Menu** and tap the globe above **Website / App**. Search by the language’s own name, its English name or its code, then tap a result. The change takes effect right away. Choose **Auto** to follow the phone again. This setting stays on the phone. On the upright remote, use the globe below the screen. You can also open **Language** in **Menu > Controls**.

By default, the app follows Android's ordered language list and shows the first language it has, so nobody has to pick one. It ships 56 languages including English, offered as 61 choices because Chinese (Simplified, Traditional, Hong Kong), French (France, Canada), Spanish (Spain, Latin America) and Portuguese (Brazil, Portugal) come in variants. Auto also respects the system's per-app language on Android 13 and later. When no listed language is available the app uses English, and any message missing from a catalog shows in English on its own.

English is the source and lives in code. Each other language is `app/src/main/assets/Localization/cp-<tag>.json`, a flat JSON object from the exact English literal to its translation. Code writes `tr("Scan QR code")` or `tr("Forgot {0}", name)`; the English string, including capitals and punctuation, is the key, so changing it means adding the new key to every catalog. Values go into numbered placeholders `{0}`, `{1}` that a translation may reorder but must keep, each the same number of times. When sending new keys for translation, say where each one appears and how much room it has (a button face, an LCD row, a title).

Game text, player names, finish and game names, codes, key letters and diagnostics sent to support stay exactly as supplied. Supported languages are listed in `app/src/main/res/xml/locales_config.xml` and `LocaleMatch.TAGS`, which must match.

To test, run `python3 scripts/check_catalogs.py` (standard library only). It checks that every listed language other than English has a catalog, that catalogs share the same keys, and that values are nonempty strings with matching placeholders and no duplicate keys. It also refuses a vowel sign written directly after an independent vowel in any Indian script: Marathi ॲ must be the one letter U+0972, because Android draws a dotted circle inside the two-character form U+0905 U+0945. Then run `./gradlew --no-daemon :app:testDebugUnitTest --tests controller.plus.L10nTest --tests controller.plus.L10nTextTest` and switch the app's language in Android settings to look at long and right-to-left text.

## Validation

The debug app and unsigned release APK compile. Unit tests check the wire encoder byte-for-byte against SDK vectors, route classification and TURN URL flattening. They also check the input pacer against a fake clock (a real move never waits behind a pending jitter hold-back), the tilt filter, the dead zone and the wheel's click hysteresis. Motion tests check where level is in every screen rotation (from Android's gravity convention), that turning the phone clockwise steers right, that CENTER saves an offset and clears within 4° of level, and that smoothing defaults to Off under its new setting key. Analytics tests check version strings, the update prompt's text, network kinds, the event queue (cap, batches, which answers complete a batch, persistence) and install-referrer parsing. The instrumentation fixture exercises native TLS pairing, an actual touch on the drawn A button and its release. It also exercises a feedback response, unless the fixture skips it. It expects a local development fixture on the emulator host; it is not a standalone production endpoint. On the emulator, a WebRTC peer link to a browser host opened, and a held button reached the game over it. Physical camera, sensors, gamepad drivers, real-network peer routes and haptic feel require hardware validation.

### Surface captures and tests

Surface v1 descriptions are drawn by `GameSurfaceView`: a cached shell, native key sprites and a live LCD/drawing layer. Keyboard layouts come from the SDK export in `app/src/main/assets/surfaces/keyboards.json`. The demo descriptions live in the debug source set and are absent from release assets. The gear opens the existing settings LCD; closing settings restores the surface's local input state.

On an emulator, after installing the debug APK:

```sh
adb shell am start -n debug.controller.plus/controller.plus.MainActivity --es screen surface --es demo guess
adb shell am start -S -n debug.controller.plus/controller.plus.MainActivity --es screen surface --es demo artist --el surface-time 1100
```

`surface-time` freezes the captured surface at that many milliseconds after receipt. Omit it for live timers and animation. Capture mode uses English as the device language and the reference's 24 dp side insets; the demo can still select another keyboard language.

Without `screen surface`, `demo` shows the wheel or the flight stick with a game's own buttons, or a game's open menu, without a game:

```sh
adb shell am start -S -n debug.controller.plus/controller.plus.MainActivity --es mode wheel --es demo car
adb shell am start -S -n debug.controller.plus/controller.plus.MainActivity --es mode wheel --es demo car-held
adb shell am start -S -n debug.controller.plus/controller.plus.MainActivity --es mode flight --es demo slalom
adb shell am start -S -n debug.controller.plus/controller.plus.MainActivity --es mode wheel --es demo menu
```

Their views are in `app/src/debug/assets/cockpit/demos.json`. `demo` also takes the JSON of a view, as `{"view": {...}}`, with or without `screen surface`; a surface then has this device's own insets. `--ei ping 1` sets the milliseconds on the display. A capture sends no usage data.

```sh
./gradlew --no-daemon :app:testDebugUnitTest --tests controller.plus.GameSurfaceModelTest --tests controller.plus.SurfaceKeyboardTest
./gradlew --no-daemon :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e surfaces true debug.controller.plus.test/controller.plus.ControllerSmokeTest
```

The surface instrumentation injects real touches, checks serialized events at the session's WebSocket boundary with an in-process test socket, and saves `files/surface-<demo>.png` inside the debug app. It covers typing/submission, drawing/undo, role covers, held buttons, the settings return, and trackpad gestures. It does not require a host or send input to a computer. The keyboard test fixture contains 344 editing cases from the SDK tests; its Unicode strings are stored as code points and built at test runtime.

The same instrumentation checks computer settings and face letters. A welcome with numeric `settings: 1` enables settings reports and remote changes; other servers receive none. Reports use the LCD menu's titles, options and help, with only the rows visible for the current mode and layout and only usable finishes. Changes use the menu's handlers, persist, update the controller and report after a 100 ms debounce. Every new welcome reports again. `ControllerSettingTest` and `FaceButtonLabelsTest` cover validation, locked finish previews, conditional rows and face-label overrides.

Button letters offers Follow the game, A at the bottom, B at the bottom and Shapes (PlayStation style); the last option in the settings report is how a computer learns that the phone draws shapes. Follow the game takes a view's `labels` (`standard`, `classic` or `playstation`). A gamepad view's complete `faceLabels` map says what each face button sends, so its letters or words replace the player's own. Each name has one to eight characters from A to Z, digits, spaces and hyphens and starts with a letter or digit. With shapes shown, A, B, X and Y are drawn as Cross, Circle, Square and Triangle and anything else stays as written. Secret LCD surfaces keep Android's `FLAG_SECURE` enabled, including while held and across settings-menu visits. The tests verify that system screenshots omit a revealed secret; the covered-role comparison image is drawn from the native View into a test bitmap without clearing that flag.

Gamepad views may supply `instruments`: numeric `rpm` from 0 to 1 replaces the wheel's gas lamp level, boolean `shift: true` flashes those lamps, and boolean `stall: true` enables the flight STALL lamp. MAX lights at full throttle. Missing or invalid fields use gas, no shift flash and no STALL; new views and disconnects clear old telemetry. The start screen keeps its idle chase.

`cockpit` gives the wheel and the flight stick a game's own big buttons: `left` and `right` each hold one `{ button, label, look, needs }` or a list of two, the main one first. `button` is any button but a trigger, START and the D-pad, `label` has at most 10 characters, `look` is `plain`, `boost`, `tire` or `fire`, and `needs`, from 0 to 1, puts the mark on the ring. `instruments.charge` fills the rings, such as `{ "face.south": 0.74 }`. `menu` is the list the game has open: `title`, up to 12 `rows` (a text, or `{ label, value, help }`) and `at`, the chosen row. The phone sends the arrows, button 0 for the check key, button 1 for the back key and START, and a tap sends the event `menu` with `{ row }`. A wrong button, value or help is left out, and a list with an unusable row is not shown. `CockpitTest`, `BigKeysTest` and `BoundedSurfaceTest` check these rules, the sizes and the touches.

Run `GamepadInstrumentsTest` for parsing checks and `adb shell am instrument -w -e instruments after debug.controller.plus.test/controller.plus.ControllerSmokeTest` for received-view integration and native lamp pixel checks. Use a disposable emulator: this runner resets test preferences and saves `files/instruments-*-after.png`. It requires no paired host. `-e instruments before` captures the same no-data poses without running the telemetry assertions.

Third-party notices for the bundled native libraries are in `app/src/main/assets/ThirdParty/`. The OFL licences for the Nunito and Silkscreen fonts are in `app/src/main/assets/fonts/`.
