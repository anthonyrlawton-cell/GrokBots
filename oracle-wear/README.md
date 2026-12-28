# Project ORACLE — Wear OS Companion (Milestone 2A)

Mock-backed and synthetic-fixture-backed native Wear OS thin client for the original Google Pixel Watch (Gen 1). The watch captures speech only after an explicit tap, shows the ORACLE orb / transcript / short reply, and plays a short spoken response. Inference, memory, and neural voice stay off-watch.

This directory is strictly isolated. Milestone 2A does not change any other project in this repository. It does not pair with a live phone or PC.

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

Debug install of the watch app:

```bash
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Matching-ID debug phone fixture (synthetic only):

```bash
./gradlew :phone-fixture:assembleDebug
```

The fixture uses debug `applicationId` `com.oracle.wear` so a future emulator Data Layer test can share the watch debug ID. It is **not** `com.projectoracle.mobile`. Do not install it over the real phone app.

## Test

```bash
cd oracle-wear
./gradlew testDebugUnitTest
```

These are **simulated JVM / Robolectric / in-process fixture tests**. They are not physical Pixel Watch 1 results and not Wear OS emulator results.

## Run on a watch or emulator

1. Pair / start the Wear OS device or emulator.
2. Install the debug APK.
3. Launch **ORACLE**.
4. Default transport is **Mock Gateway (Simulated)**. The Bridge screen can switch to **Phone Bridge Fixture (Synthetic)**.
5. Tap **Pair Bridge**, confirm pairing.
6. Tap **Tap to Talk**, speak, then **Stop**. Recording hard-stops at 12.0 s.
7. Mock QA drawer still offers MOCK-01 through MOCK-07.

Microphone permission is requested on the first Talk tap, never at launch.

## Architecture

- UI and `OracleController` depend on `OracleTransport`.
- `MockOracleTransport` remains the default simulated gateway (`MOCK-01`–`MOCK-07`).
- `PhoneBridgeOracleTransport` implements the proposed Watch ↔ Phone bridge (`oracle_phone_bridge_v1`) against a synthetic fixture.
- Utterances are 16 kHz mono PCM16 LE WAV, max 12 s / 192,000 frames / 385,000 bytes.
- Reply WAVs are parsed by walking chunks and played at 16 kHz or 24 kHz.
- Pairing stores only non-secret `pairingId`, `bridgeDisplayName`, and authorized node ID. `sessionHandle` is in-memory only.
- Failed or timed-out requests go to `error` and are never replayed automatically.

See:

- `docs/oracle-transport-contract.md`
- `docs/gateway-api-contract-checklist.md`
- `docs/milestone-1-build-test-report.md`
- `docs/milestone-2a-build-test-report.md`

## Known limitations

- No physical Pixel Watch Gen 1 hardware run in this milestone build environment.
- No Wear OS emulator or emulator-to-emulator Data Layer run in this environment.
- Live phone/PC integration is blocked (B-1 through B-5).
- Debug bridge mode in this VM uses an in-process synthetic fixture. Wear OS `MessageClient` / `ChannelClient` wiring is compiled in for a matching-ID fixture install.
- Wear Compose is pinned to 1.6.2 so `compileSdk` can stay 35.
