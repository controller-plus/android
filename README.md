![Controller+ for Android with a phone controller](docs/images/cover.png)

# Controller+ for Android

Your friend takes the gamepad. You scan the game’s QR code and play on your Android phone. You can also pair as a Bluetooth gamepad on supported devices.

**[Get the Android app](https://play.google.com/store/apps/details?id=controller.plus)** · [Desktop companion](https://controller.plus/downloads) · [Build your own](#build-your-own) · [Documentation](docs/README.md)

[Source-available under PolyForm Noncommercial 1.0.0](LICENSE.md). You can build and modify the app for personal, noncommercial use.

| **[Draw in Ink Heist](https://controller.plus/play#game=ink-heist)** | **[Crack Signal Vault](https://controller.plus/play#game=signal-vault)** |
| --- | --- |
| ![The artist sees the secret word umbrella and sketches it using a private drawing pad](docs/images/draw.webp) | ![Signal Vault: four symbols with their numbers on the display, four dials under it, a keypad, and the keys OPEN and SCAN on the right](docs/images/vault.webp) |
| Only the artist sees the word. Everyone else gets the drawing. | Compare clues with your friends, turn the dials and try the code. |

## Ways to play

| What you want to do | How it works |
| --- | --- |
| **A game with a Controller+ QR** | Tap **Scan QR code**. If the game shows a six-character code, **Enter code** works too. |
| **An existing PC game** | Open the [desktop companion](https://controller.plus/downloads), scan its QR, then choose gamepad input or map the keys the game expects. |
| **Bluetooth without a desktop app** | On supported devices running Android 9 or later, open Bluetooth mode, choose the computer and confirm the pairing. This mode needs no Wi-Fi or desktop app. The host sees a generic gamepad. Compatibility varies by device. |

## No computer? Play on the phone

| Press **PRACTICE** | Pick a game |
| --- | --- |
| ![The first screen of the gamepad with an orange PRACTICE key between L and R](docs/images/practice.webp) | ![Coast Run on the wheel: a red car on a coast road, with DRIFT beside the brake and BOOST beside the gas](docs/images/coast-run.webp) |
| The orange key is on the first screen of the gamepad, the wheel, the flight stick and the Remote. | Each one has four small pixel games, like Coast Run on the wheel. They work without an internet connection, and your best scores stay on the phone. |

## Go from the track to the sky

| **[Bumper Circuit](https://controller.plus/play#game=bumper-circuit)** | **[Sky Slalom](https://controller.plus/play#game=sky-slalom)** |
| --- | --- |
| ![The steering wheel in Bumper Circuit: the brake and a large black DRIFT button on the left, a large BOOST button with a thin red line that shows its charge and the gas on the right](docs/images/wheel.webp) | ![The flight controls in Sky Slalom: the throttle and a large BOOST button on the left, a horizon in the middle, a small STEADY button and a large red FIRE button on the right](docs/images/flight.webp) |
| Tilt to steer and slide the gas up. It stays where you leave it. Hold **DRIFT** with your left thumb through a bend, and press **BOOST** with your right thumb on the straight. | Slide the throttle up and bank through the rings. **BOOST** is right beside it, **FIRE** pops the balloons and **STEADY** levels the wings. Pull the throttle below zero to brake. |

## See whose phone is whose

![Four phones in one game: a gamepad with a teal edge, a steering wheel with an orange edge, a flight stick with a lime edge and a gamepad with a violet edge](docs/images/player-colors.webp)

A game can give every player a color. The edge around your controller glows in it, and the screen on your controller says who you are.

## Pick a finish

![Classic in gray, Mint in green and Atomic in purple](docs/images/finishes.png)

Start with Classic, one of the free finishes. [See the Pro finishes](https://controller.plus/pro) or [learn how to change layouts](docs/reference.md).

![Two controllers with the same camo pattern: Pixel Camo in green and brown, and the same finish painted teal and orange with a matte body](docs/images/own-colors.webp)

Or paint it yourself. Open **Menu > Look > Colours** and pick a color for the body, buttons, D-pad and accent. **Surface** makes the body glossy or matte. Try any mix for free. Keeping it needs [Pro](https://controller.plus/pro).

## Build your own

Use JDK 17 or newer, Android SDK 36, NDK `27.1.12297006`, SDK CMake 3.22.1 and Bash. [Set up the native tools](docs/build.md) first.

```sh
./gradlew --no-daemon --max-workers=2 assembleDebug
```

Find the debug APK under `app/build/outputs/apk/debug/`. It installs alongside the store app. You supply your own key for a signed release.

Personal builds start with usage reporting off. [Full build instructions](docs/build.md) · [Platform reference](docs/reference.md)

## Explore

[Bluetooth setup](docs/reference.md#bluetooth-controller-android-9) · [Player consent](docs/settings-consent.md) · [Usage data in personal builds](docs/usage-data-builds.md) · [Connection details](docs/connection-details.md)

## Contribute

We welcome bug reports and ideas. Include the app version, your device and what you expected to happen. By submitting a pull request, you agree to the [contributor license](CONTRIBUTING.md). You keep ownership and allow All Blue LLC to use and relicense your contribution commercially.

[Report a security issue privately](SECURITY.md) · [Email support](mailto:hello@controller.plus)

## License

**[PolyForm Noncommercial 1.0.0](LICENSE.md)** covers this app. Keep required notices with copies you share. Commercial use and commercial distribution of the app code require separate permission. Third-party components keep their own licenses.

Building a commercial game? The [Controller+ SDK](https://controller.plus/developers) has a separate license that permits commercial game integration.
