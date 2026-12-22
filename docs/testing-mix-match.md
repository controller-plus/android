# Mix and match checks

`ControllerLook` validates four phone-owned settings values and resolves a whole
settings frame before applying any part. `LookStore` keeps the committed look and
six named slots in SharedPreferences. A free preview changes only the live look
and expires after four seconds. Original whole finishes keep their palettes.

![Crystal finish with two sticks, shoulder buttons and a D-pad](images/crystal.webp)

Use the same layout when comparing finishes. Check stick positions, button labels and shoulder keys separately.

Rows are `look-body`, `look-buttons`, `look-screen`, `look-effect`, `look-surprise`
and `look-save`. Own body colours use lowercase `#rrggbb`. Own buttons use four
colours separated by commas, in north, east, south, west order. The two colour
rows advertise `custom: color` and `custom: colors4`. Saved slots are reported
in `finish.looks`. Unknown rows are ignored; the existing negotiated settings
channel continues to gate reports and changes.

Run `./gradlew --offline testDebugUnitTest` for the full JVM suite. Build the two
debug APKs and install them on one disposable, silent emulator, then run:

```
adb -s SERIAL shell am instrument -w -r debug.controller.plus.test/controller.plus.MixMatchInstrumentation
```

The native runner checks storage, LCD contrast, the numbered menu, and real
four-second expiry. It samples the even-parity half of the 48 × 48 body/button
grid on the pad, Wheel, Flight and Remote painters. Every body and button set
appears. Rendered button letters and separation from surrounding pixels are
checked, including D-pad and stick edges. Offscreen bitmaps use no density
scaling, so native software-layer keys keep their measured size. `-e only ui` or `-e only matrix` narrows a diagnostic rerun.

PNGs, the settings report and a JSON result are written to `files/MixMatchEvidence`.
The older `LooksInstrumentation` effect-isolation matrix remains in the suite.
Capture runs disable network analytics and audio. No store purchase is performed.

The historical Remote and transport runners use the current moulded rim,
column spacing, menu names and helper tap/edit commands. The V2 runner restores
animation settings after its timing checks. The pinned TLS fixture must use
`adb reverse`; keep hostname and certificate verification enabled. Do not bind
a reverse rule to port 49560 while Remote V3 owns that emulator-local port.
