# Finish checks

The finish palettes and shelves come from the shared SDK table in
`design/finish-catalogue.mjs`. After updating that snapshot, run
`node scripts/generate_finish_catalog.mjs`. Use `--check` to verify that the
Kotlin data still matches. The chooser uses the generated shelf order.

![Three reference finishes in the same layout, Classic, Mint and Atomic](images/finishes.png)

Run the JVM suite with `./gradlew --offline testDebugUnitTest`. Build both debug
APKs and install them on a disposable, silent emulator. Run:

```
adb -s SERIAL shell am instrument -w -r debug.controller.plus.test/controller.plus.LooksInstrumentation
```

The runner draws the real Canvas painters at a fixed clock, comparing the same
held controls with only the body effect pass hidden. Control lighting and LCD
backlighting remain enabled. It covers every effect finish, pad shape, trigger
position, wheel, flight and both Remote hands. Its render context uses one pixel
per dp, so the portrait fixtures represent usable phone sizes. It also opens
the app's numbered finish chooser, checks every shelf, saves Sand, and returns
to Settings. PNGs are saved under `files/LooksEvidence` in the debug app.

`-e finish ID -e mode MODE` narrows the surface checks when investigating a
failure. `-e captures true` exports only the painted examples. These flags do
not change the normal full run.
