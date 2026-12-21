![Controller+ for Android with a phone controller](docs/images/cover.png)

# Controller+ for Android

Turn your Android phone into a controller. Steer by tilting, play with two sticks, or use the phone as a Bluetooth gamepad with a compatible computer.

**[Get the Android app](https://play.google.com/store/apps/details?id=controller.plus)** · [Desktop companion](https://controller.plus/downloads) · [Build your own](#build-your-own) · [Documentation](docs/README.md)

[Source-available under PolyForm Noncommercial 1.0.0](LICENSE.md). You can build and modify the app for personal, noncommercial use.

## Ways to play

| What you want to do | How it works |
| --- | --- |
| **A game with a Controller+ QR** | Tap **Scan QR code**. If the game shows a six-character code, **Enter code** works too. |
| **An existing PC game** | Open the [desktop companion](https://controller.plus/downloads), scan its QR, then choose gamepad input or map the keys the game expects. |
| **Bluetooth without a desktop app** | On supported devices running Android 9 or later, open Bluetooth mode, choose the computer and confirm the pairing. This mode needs no Wi-Fi or desktop app. The host sees a generic gamepad. Compatibility varies by device. |

![The Android racing layout with a wheel, brake and accelerator](docs/images/wheel.webp)

Choose **Wheel** to steer by tilting the phone. The brake and accelerator stay under your thumbs.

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
