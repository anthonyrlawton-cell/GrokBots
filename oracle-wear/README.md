# Project ORACLE — Wear OS Companion (Milestone 1)

Mock-backed native Wear OS thin client for the original Google Pixel Watch (Gen 1). The watch captures speech only after an explicit tap, shows the ORACLE orb / transcript / short reply, and plays a short spoken response. Inference, memory, and neural voice stay off-watch.

This directory is strictly isolated. Milestone 1 does not change any other project in this repository.

## Requirements

- JDK 17 or 21
- Android SDK with `platforms;android-35` and `build-tools;35.0.0`
- `minSdk 30`, `targetSdk 35`, `compileSdk 35`

## Build

```bash
cd oracle-wear
./gradlew :app:assembleRelease
```

The release build has **no signing config**. Gradle writes:

`app/build/outputs/apk/release/app-release-unsigned.apk`

Do not sign, publish, or distribute this artifact until physical Pixel Watch 1 testing and explicit approval.

Debug install (local only):

```bash
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Test

```bash
cd oracle-wear
./gradlew :app:testDebugUnitTest
```

These are **simulated JVM / Robolectric tests**. They are not physical Pixel Watch 1 results and not Wear OS emulator results.

## Run on a watch or emulator

1. Pair / start the Wear OS device or emulator.
2. Install the debug APK.
3. Launch **ORACLE**.
4. Tap **Pair Bridge**, confirm **Pair Mock Bridge (Simulated)**.
5. Tap **Tap to Talk**, speak, then **Stop**.
6. Use the Bridge screen **SIMULATED QA** drawer to pick MOCK-01 through MOCK-07.

Microphone permission is requested on the first Talk tap, never at launch.

## Architecture

- UI and `OracleController` depend on `OracleTransport`. Optional simulated QA controls use `SimulationTransport`.
- Milestone 1 binds in-process `MockOracleTransport` (zero network).
- All `(proposal)` timings and budgets live in `OracleConfig`.
- Pairing stores only a non-secret `pairingId` and `bridgeDisplayName`.
- Failed or timed-out requests go to `error` and are never replayed automatically.

See:

- `docs/oracle-transport-contract.md`
- `docs/gateway-api-contract-checklist.md`
- `docs/milestone-1-build-test-report.md`

## Known limitations

- No physical Pixel Watch Gen 1 hardware run in this milestone build environment.
- No Wear OS emulator run in this environment.
- Production phone-bridge / laptop protocol is intentionally unimplemented.
- Mock speech is a local PCM tone, not ORACLE neural voice.
- RAM, battery, and cold-start numbers in the report are estimates until measured on device.
- Wear Compose is pinned to 1.6.2 so `compileSdk` can stay 35. Wear Compose 1.7.x requires compileSdk 37, which this Pixel Watch 1 baseline does not take.
