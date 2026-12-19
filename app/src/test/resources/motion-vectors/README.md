# Shared Remote vectors

`vectors.json` is the SDK's portable, synthesized Remote algorithm 1 fixture, copied on 6 November 2026. `RemoteMotionTest` runs all 23 cases with a tolerance of 0.000001. It covers pointer smoothing, yaw/pitch, quaternion sign, centering, both hands, all gesture directions, debounce, spikes, competing gestures, gaps and backwards times. It contains no phone recordings or user data.

Source: Controller+ SDK `testing/motion-vectors/vectors.json` and `docs/remote.md`. Keep the fixture and algorithm synchronized across the browser, Android and iOS clients. See `docs/remote.md` in this repository for Android's adapter and rates.

`center.json` contains the six upright/flat/tilted CENTER vectors from the shared Remote v2 polish convention. Quaternion order is xyzw. Heading uses the flatter of device +Y and device −Z, choosing +Y on ties; pitch stays from +Y. The tolerance is 1e-5 because the supplied quaternions are rounded to six decimals. The source fixture is vendored for independent builds.
