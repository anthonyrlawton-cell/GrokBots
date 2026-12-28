# Project ORACLE — Wear OS Companion (Milestone 2B)

Authorized integration **candidate** for the original Google Pixel Watch (Gen 1). The watch stays a thin client with zero `INTERNET` permission and zero PC secrets. A reviewable `:phone-bridge` library speaks the confirmed PC Gateway v0.5 contract over HTTPS with a pinned certificate. Tests use a disposable loopback gateway and synthetic audio/text only.

This directory is strictly isolated. Milestone 2B does not change any other project in this repository. It does not pair with Anthony's active PC session, does not install a production APK, and is not approved for merge.

## Requirements

- JDK 17 or 21
- Android SDK with `platforms;android-35` and `build-tools;35.0.0`
- Watch: `minSdk 30`, `targetSdk 35`, `compileSdk 35`

## Modules

| Module | Role |
|---|---|
| `:app` | Watch UI, `MockOracleTransport`, `PhoneBridgeOracleTransport`. No `INTERNET`. Does not depend on `:phone-bridge`. |
| `:bridge-core` | Shared `/oracle/v1/*` protocol, WAV codec, limits. |
| `:phone-bridge` | Android **library**. No `applicationId`, no signing config. `OracleGatewayClient`, session manager, turn runner. |
| `:phone-fixture` | Debug wrapper, `applicationId = com.oracle.wear`, debug signing only. Default mode is the M2A simulated fixture (`FIX-01`–`FIX-13`). Optional debug mode talks to the disposable gateway. |
| `:disposable-gateway` | JVM-only test server. Never packaged in an APK. Loopback HTTPS, ephemeral self-signed cert, synthetic token. |

## Build

Unsigned watch release (no signing config):

```bash
cd oracle-wear
./gradlew :app:assembleRelease
```

Gradle writes `app/build/outputs/apk/release/app-release-unsigned.apk`.

Matching-ID debug phone fixture:

```bash
./gradlew :phone-fixture:assembleDebug
```

The fixture is **not** `com.projectoracle.mobile`. Do not install it over the real phone app. Do not sign, publish, or distribute artifacts until physical Pixel Watch 1 testing and explicit approval.

Disposable gateway CLI (loopback only; pins written to a temp file outside the repo):

```bash
./gradlew :disposable-gateway:run --args="18443 18080"
```

## Test

```bash
cd oracle-wear
./gradlew testDebugUnitTest :disposable-gateway:test
```

These are simulated JVM / Robolectric / in-process Data Layer stand-in tests against the real `OracleGatewayClient` and disposable HTTPS gateway. They are not physical Pixel Watch 1 results and not paired Wear OS emulator results.

## Architecture

- UI and `OracleController` depend on `OracleTransport`.
- `MockOracleTransport` remains the default (`MOCK-01`–`MOCK-07`).
- `PhoneBridgeOracleTransport` speaks `/oracle/v1/*` to the phone. The phone owns the gateway session.
- `:phone-bridge` `OracleGatewayClient` is HTTPS-only, private/loopback hosts only, `Proxy.NO_PROXY`, no redirects, TLS 1.2+, pinned leaf/SPKI, single attempt.
- `GET /status` requires `status == "paired"`, `version == "0.5"`, and a non-empty string `epoch`.
- Missing/null/blank `speech_id` skips `/speak` and shows `"Text only"`. `/speak` failure keeps reply text.
- Utterances are 16 kHz mono PCM16 LE WAV, max 12 s / 192,000 frames / 385,000 bytes.
- Reply WAVs are parsed by walking chunks and played at 16 kHz or 24 kHz.
- Pairing stores only non-secret `pairingId`, `bridgeDisplayName`, and authorized node ID. `sessionHandle` is in-memory only.
- Failed or timed-out requests go to `error` and are never replayed automatically.

See:

- `docs/oracle-transport-contract.md`
- `docs/gateway-api-contract-checklist.md`
- `docs/milestone-1-build-test-report.md`
- `docs/milestone-2a-build-test-report.md`
- `docs/milestone-2b-build-test-report.md`

## Known limitations

- No physical Pixel Watch Gen 1 hardware run in this milestone build environment.
- Paired Wear OS + phone emulator E2E-1–E2E-6 were not run: this VM has no `/dev/kvm`, no emulator binary, and no Wear/phone system images.
- JVM integration uses an in-process Message/Channel stand-in for the Data Layer, labeled `[SIMULATED — In-process Data Layer stand-in]`.
- Shared production `applicationId` and signing certificate are not chosen in M2B.
- Real gateway auth header name/scheme remains unverified; tests use `Authorization: Bearer <synthetic-token>` as a test convention only.
- Wear Compose is pinned to 1.6.2 so `compileSdk` can stay 35.
