# Milestone 2B Build & Test Report

**Environment honesty:** Every result below is labeled. Nothing in this report is a physical Pixel Watch Gen 1 measurement. Nothing is a paired Wear OS + phone emulator measurement. JVM integration uses an in-process Data Layer stand-in.

| Label | Meaning |
|---|---|
| `[SIMULATED — Unit/Fixture]` | JVM unit / protocol / synthetic phone-fixture tests |
| `[SIMULATED — Robolectric]` | Robolectric Compose UI tests on the build VM |
| `[SIMULATED — JVM Integration, Disposable HTTPS Gateway]` | Watch controller + `:phone-bridge` + real `OracleGatewayClient` + `:disposable-gateway` over loopback TLS |
| `[SIMULATED — In-process Data Layer stand-in]` | Message/Channel stand-in, not emulator-to-emulator |
| `[SIMULATED — Paired Wear OS + Phone Emulators]` | Not run |
| `[NOT RUN — Environment Limitation]` | Paired emulator suite |
| `[PHYSICAL — Pixel Watch 1]` | Not run |

## Build

| Item | Result |
|---|---|
| Test command | `cd oracle-wear && ./gradlew testDebugUnitTest :disposable-gateway:test` |
| APK command | `cd oracle-wear && ./gradlew :app:assembleRelease` |
| Fixture command | `cd oracle-wear && ./gradlew :phone-fixture:assembleDebug` |
| `minSdk` / `targetSdk` / `compileSdk` | 30 / 35 / 35 |
| Unsigned APK | `app/build/outputs/apk/release/app-release-unsigned.apk` |
| Artifact copy | `/opt/cursor/artifacts/oracle-wear-m2b-unsigned.apk` |
| APK size | 2,550,232 bytes |
| APK SHA-256 | `6c7b714f618dd1e5cb1e978731628d2a281f5e74eb1dcc9765291d0b99b87db2` |
| Signing | Unsigned. `unzip -l` shows `AndroidManifest.xml` and `classes.dex`, and no `META-INF/*.RSA`, `*.DSA`, or `*.EC`. `apksigner verify` fails with missing `META-INF/MANIFEST.MF`. |
| Package | `com.oracle.wear`, `versionName 1.0.0-m2b` |
| Watch permissions | `RECORD_AUDIO`, `VIBRATE`, plus the AndroidX `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` signature permission. No `INTERNET`. |
| Fixture debug APK | `phone-fixture/build/outputs/apk/debug/phone-fixture-debug.apk` assembled successfully (debug-signed by the standard debug keystore). |
| `:disposable-gateway` in APKs | Absent from watch and fixture APKs. |

Release signing, Play distribution, live pairing, production install, and merge are blocked.

## Automated tests

Command:

```bash
cd oracle-wear
./gradlew testDebugUnitTest :disposable-gateway:test
```

| Suite | Label | Tests | Failed | Skipped |
|---|---|---|---|---|
| `OracleControllerTest` | `[SIMULATED — Unit/Fixture]` | 17 | 0 | 0 |
| `OracleAuditTest` | `[SIMULATED — Unit/Fixture]` | 8 | 0 | 0 |
| `OracleUiTest` | `[SIMULATED — Robolectric]` | 13 | 0 | 0 |
| `PhoneBridgeTransportTest` | `[SIMULATED — Unit/Fixture]` | 23 | 0 | 0 |
| `MediaPlaybackTest` | `[SIMULATED — Unit/Fixture]` | 2 | 0 | 0 |
| `WavAndGuardTest` (`:bridge-core`) | `[SIMULATED — Unit/Fixture]` | 8 | 0 | 0 |
| `GatewayClientTest` (`:phone-bridge`) | `[SIMULATED — JVM Integration, Disposable HTTPS Gateway]` | 9 | 0 | 0 |
| `DisposableGatewaySelfTest` | `[SIMULATED — Unit/Fixture]` | 3 | 0 | 0 |
| `M2bGatewayIntegrationTest` | `[SIMULATED — JVM Integration, Disposable HTTPS Gateway]` + `[SIMULATED — In-process Data Layer stand-in]` | 27 | 0 | 0 |
| **Total** | | **110** | **0** | **0** |

MOCK-01–MOCK-07 still pass on `MockOracleTransport`. FIX-01–FIX-13 still pass on `SyntheticPhoneFixture`.

## Paired emulator status

`[NOT RUN — Environment Limitation]`

Exact reason: this VM has no `/dev/kvm` (`ls /dev/kvm` → No such file or directory). The Android emulator binary is not installed, and no Wear OS or phone system images are present (`~/android-sdk/system-images` does not exist). Headless paired Wear OS + Android emulators cannot boot here. E2E-1–E2E-6 on paired emulators are **not** marked passed.

Equivalent JVM scenarios ran under `[SIMULATED — JVM Integration, Disposable HTTPS Gateway]` with `[SIMULATED — In-process Data Layer stand-in]`.

## Disposable gateway counters (happy 12 s turn)

`DG-NORMAL-12S` / `e2e1Complete12sTurn` `[SIMULATED — JVM Integration, Disposable HTTPS Gateway]`:

| Counter | Value |
|---|---|
| `statusCount` | ≥ 1 (hello + pre-turn) |
| `transcribeCount` | 1 |
| `chatCount` | 1 |
| `speakCount` | 1 |
| watch `sendCount` | 1 |
| reply sample rate | 24,000 Hz |

Single-attempt modes (`DG-DROP-AFTER-CHAT`, timeouts, HTTP faults, `/speak` failures) keep each reached stage counter ≤ 1. User Retry is the only path that mints a new `requestId` (M2A regression).

## TLS results

| Check | Label | Result |
|---|---|---|
| Pin match `/status` | `[SIMULATED — JVM Integration, Disposable HTTPS Gateway]` | Pass. Negotiated TLS 1.2 or 1.3. |
| `DG-WRONG-CERT` | same | Handshake fails, `statusCount = 0`, watch copy `"Secure connection to ORACLE failed"` |
| `DG-EXPIRED-CERT` | same | Handshake fails, `statusCount = 0` |
| `DG-TLS11-ONLY` | same | Client handshake fails, `statusCount = 0` |
| Cleartext `http://` config | `[SIMULATED — Unit/Fixture]` | `CONFIG_CLEARTEXT_REJECTED` before any socket |
| Public host / public IP | `[SIMULATED — Unit/Fixture]` | `CONFIG_HOST_REJECTED`. `https://127.0.0.1` and `https://10.0.2.2` accepted |
| `DG-REDIRECT-302` | `[SIMULATED — JVM Integration, Disposable HTTPS Gateway]` | `GATEWAY_REDIRECT_REJECTED`, redirect-target hits 0 |
| Proxy properties | same | Dummy proxy received 0 connections; gateway `statusCount = 1` |
| Missing/wrong token | same | HTTP 401, stage counter for that call = 1 unauthorized |

## Media results

| Item | Label | Result |
|---|---|---|
| Utterance WAV | `[SIMULATED — Unit/Fixture]` | RIFF/WAVE, format tag 1, 1 channel, 16,000 Hz, 16-bit LE PCM. Canonical 12.0 s file is 384,044 bytes. |
| 12 s boundary | `[SIMULATED — Unit/Fixture]` | 192,000 frames accepted; 192,001 frames or > 385,000 bytes rejected. |
| Reply parser | `[SIMULATED — Unit/Fixture]` | Chunk walker accepts 16 kHz and 24 kHz mono PCM16. |
| 24 kHz playback path | `[SIMULATED — JVM Integration, Disposable HTTPS Gateway]` | Disposable `/speak` returns 96,044-byte 24 kHz WAV. Watch parser reports 24,000 Hz. Physical speaker path was **not** run. |
| Corrupt / wrong-rate / oversize `/speak` | same | Audio discarded, reply text retained, `"Voice unavailable — text shown"` |

## B-4 / B-5

| Case | Result |
|---|---|
| Confirmed paired `/status` schema | Pass. Epoch cached and sent in `POST /chat`. |
| `DG-STATUS-UNPAIRED` | Watch `"ORACLE session expired — re-authorize on phone"`; `transcribeCount = 0` |
| `DG-STATUS-VERSION-04` | Watch `"ORACLE gateway version mismatch"`; `transcribeCount = 0` |
| Blank / missing / non-string epoch, malformed JSON, wrong-typed fields | Watch `"ORACLE session unavailable"`; `transcribeCount = 0` |
| `DG-SPEECH-NULL` / `MISSING` / `BLANK` | `speakCount = 0`, `"Text only"`, `ready` |
| `DG-SPEAK-503/401/429/DROP/CORRUPT/OVERSIZE` | Text retained, `"Voice unavailable — text shown"`, `chatCount = 1`, `speakCount = 1` |
| `DG-SPEAK-TIMEOUT` | Text retained, `"Voice timed out — text shown"`, `chatCount = 1`, `speakCount = 1` |

## Latency (synthetic, disposable gateway)

Happy-path JVM turn completed in about 1.0 s wall time in `e2e1Complete12sTurn` (includes 12 s synthetic PCM encode, loopback TLS, and fake 40 ms playback). Live stage defaults remain 90 s / 150 s / 120 s. Test overrides are injectable.

## Resource estimates (not device measurements)

| Metric | Estimate | Notes |
|---|---|---|
| Unsigned watch APK | 2,550,232 bytes | Measured from the rebuilt release artifact |
| Fixture debug APK | ~11.0 MiB | Debug assemble only; not a production artifact |
| Max reply buffer | 4 MiB cap | Client aborts above 4,194,304 bytes |
| 12 s utterance | 384,044 WAV bytes | Held in memory |

## Files changed

Exact lists are recorded after commit. Every path is under `oracle-wear/`. No `.apk` is committed.

### `git diff --name-only 5dd39e4eec56ab6620ac895ce211fdd2710e104c...HEAD`

```
oracle-wear/.gitignore
oracle-wear/README.md
oracle-wear/app/build.gradle.kts
oracle-wear/app/proguard-rules.pro
oracle-wear/app/src/main/java/com/oracle/wear/config/OracleConfig.kt
oracle-wear/app/src/main/java/com/oracle/wear/state/OracleController.kt
oracle-wear/app/src/main/java/com/oracle/wear/transport/OracleTransport.kt
oracle-wear/app/src/main/java/com/oracle/wear/transport/PhoneBridgeOracleTransport.kt
oracle-wear/app/src/main/java/com/oracle/wear/ui/screens/OracleApp.kt
oracle-wear/app/src/test/java/com/oracle/wear/M2bGatewayIntegrationTest.kt
oracle-wear/app/src/test/java/com/oracle/wear/OracleAuditTest.kt
oracle-wear/app/src/test/java/com/oracle/wear/OracleUiTest.kt
oracle-wear/app/src/test/java/com/oracle/wear/TestFakes.kt
oracle-wear/build.gradle.kts
oracle-wear/disposable-gateway/build.gradle.kts
oracle-wear/disposable-gateway/src/main/kotlin/com/oracle/wear/disposablegateway/DisposableGateway.kt
oracle-wear/disposable-gateway/src/main/kotlin/com/oracle/wear/disposablegateway/GatewayCerts.kt
oracle-wear/disposable-gateway/src/main/kotlin/com/oracle/wear/disposablegateway/GatewayMode.kt
oracle-wear/disposable-gateway/src/main/kotlin/com/oracle/wear/disposablegateway/Main.kt
oracle-wear/disposable-gateway/src/main/kotlin/com/oracle/wear/disposablegateway/SyntheticWav.kt
oracle-wear/disposable-gateway/src/test/kotlin/com/oracle/wear/disposablegateway/DisposableGatewaySelfTest.kt
oracle-wear/docs/milestone-2b-build-test-report.md
oracle-wear/phone-bridge/build.gradle.kts
oracle-wear/phone-bridge/consumer-rules.pro
oracle-wear/phone-bridge/src/main/AndroidManifest.xml
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/PhoneBridgeRuntime.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/PhoneBridgeSessionManager.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/PhoneBridgeTurnRunner.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/PhoneBridgeWearableService.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/audio/BoundedBuffers.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/gateway/GatewayConfig.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/gateway/GatewayErrors.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/gateway/GatewayStatus.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/gateway/OracleGatewayClient.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/gateway/PinnedTls.kt
oracle-wear/phone-bridge/src/main/res/values/wear.xml
oracle-wear/phone-bridge/src/main/res/xml/network_security_config.xml
oracle-wear/phone-bridge/src/test/java/com/oracle/wear/phonebridge/GatewayClientTest.kt
oracle-wear/phone-fixture/build.gradle.kts
oracle-wear/phone-fixture/src/main/AndroidManifest.xml
oracle-wear/phone-fixture/src/main/java/com/oracle/wear/fixture/FixtureActivity.kt
oracle-wear/phone-fixture/src/main/java/com/oracle/wear/fixture/FixtureGatewayHookActivity.kt
oracle-wear/phone-fixture/src/main/java/com/oracle/wear/fixture/FixtureWearableService.kt
oracle-wear/phone-fixture/src/main/res/xml/network_security_config.xml
oracle-wear/settings.gradle.kts
```

### `git diff --name-only main...HEAD`

```
oracle-wear/.gitignore
oracle-wear/README.md
oracle-wear/app/build.gradle.kts
oracle-wear/app/proguard-rules.pro
oracle-wear/app/src/main/java/com/oracle/wear/MainActivity.kt
oracle-wear/app/src/main/java/com/oracle/wear/audio/AndroidAudio.kt
oracle-wear/app/src/main/java/com/oracle/wear/audio/AudioPorts.kt
oracle-wear/app/src/main/java/com/oracle/wear/audio/PcmAudio.kt
oracle-wear/app/src/main/java/com/oracle/wear/bridge/WearOsBridgeLink.kt
oracle-wear/app/src/main/java/com/oracle/wear/config/OracleConfig.kt
oracle-wear/app/src/main/java/com/oracle/wear/pairing/AndroidPairingStore.kt
oracle-wear/app/src/main/java/com/oracle/wear/state/OracleController.kt
oracle-wear/app/src/main/java/com/oracle/wear/state/OracleUiModel.kt
oracle-wear/app/src/main/java/com/oracle/wear/state/RequestTracker.kt
oracle-wear/app/src/main/java/com/oracle/wear/transport/MockOracleTransport.kt
oracle-wear/app/src/main/java/com/oracle/wear/transport/OracleTransport.kt
oracle-wear/app/src/main/java/com/oracle/wear/transport/PhoneBridgeOracleTransport.kt
oracle-wear/app/src/main/java/com/oracle/wear/ui/orb/OracleOrb.kt
oracle-wear/app/src/main/java/com/oracle/wear/ui/screens/OracleApp.kt
oracle-wear/app/src/main/res/values/wear.xml
oracle-wear/app/src/test/java/com/oracle/wear/M2bGatewayIntegrationTest.kt
oracle-wear/app/src/test/java/com/oracle/wear/MediaPlaybackTest.kt
oracle-wear/app/src/test/java/com/oracle/wear/OracleAuditTest.kt
oracle-wear/app/src/test/java/com/oracle/wear/OracleUiTest.kt
oracle-wear/app/src/test/java/com/oracle/wear/PhoneBridgeTransportTest.kt
oracle-wear/app/src/test/java/com/oracle/wear/TestFakes.kt
oracle-wear/bridge-core/build.gradle.kts
oracle-wear/bridge-core/consumer-rules.pro
oracle-wear/bridge-core/src/main/AndroidManifest.xml
oracle-wear/bridge-core/src/main/java/com/oracle/wear/bridge/BridgeEnvelope.kt
oracle-wear/bridge-core/src/main/java/com/oracle/wear/bridge/BridgeLimits.kt
oracle-wear/bridge-core/src/main/java/com/oracle/wear/bridge/BridgeLink.kt
oracle-wear/bridge-core/src/main/java/com/oracle/wear/bridge/ChannelFraming.kt
oracle-wear/bridge-core/src/main/java/com/oracle/wear/bridge/FixtureScenario.kt
oracle-wear/bridge-core/src/main/java/com/oracle/wear/bridge/InProcessBridge.kt
oracle-wear/bridge-core/src/main/java/com/oracle/wear/bridge/JsonLite.kt
oracle-wear/bridge-core/src/main/java/com/oracle/wear/bridge/StageTimeouts.kt
oracle-wear/bridge-core/src/main/java/com/oracle/wear/bridge/SyntheticAudio.kt
oracle-wear/bridge-core/src/main/java/com/oracle/wear/bridge/SyntheticPhoneFixture.kt
oracle-wear/bridge-core/src/main/java/com/oracle/wear/bridge/UtteranceGuard.kt
oracle-wear/bridge-core/src/main/java/com/oracle/wear/bridge/WavCodec.kt
oracle-wear/bridge-core/src/test/java/com/oracle/wear/bridge/WavAndGuardTest.kt
oracle-wear/build.gradle.kts
oracle-wear/disposable-gateway/build.gradle.kts
oracle-wear/disposable-gateway/src/main/kotlin/com/oracle/wear/disposablegateway/DisposableGateway.kt
oracle-wear/disposable-gateway/src/main/kotlin/com/oracle/wear/disposablegateway/GatewayCerts.kt
oracle-wear/disposable-gateway/src/main/kotlin/com/oracle/wear/disposablegateway/GatewayMode.kt
oracle-wear/disposable-gateway/src/main/kotlin/com/oracle/wear/disposablegateway/Main.kt
oracle-wear/disposable-gateway/src/main/kotlin/com/oracle/wear/disposablegateway/SyntheticWav.kt
oracle-wear/disposable-gateway/src/test/kotlin/com/oracle/wear/disposablegateway/DisposableGatewaySelfTest.kt
oracle-wear/docs/milestone-2a-build-test-report.md
oracle-wear/docs/milestone-2b-build-test-report.md
oracle-wear/phone-bridge/build.gradle.kts
oracle-wear/phone-bridge/consumer-rules.pro
oracle-wear/phone-bridge/src/main/AndroidManifest.xml
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/PhoneBridgeRuntime.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/PhoneBridgeSessionManager.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/PhoneBridgeTurnRunner.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/PhoneBridgeWearableService.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/audio/BoundedBuffers.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/gateway/GatewayConfig.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/gateway/GatewayErrors.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/gateway/GatewayStatus.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/gateway/OracleGatewayClient.kt
oracle-wear/phone-bridge/src/main/java/com/oracle/wear/phonebridge/gateway/PinnedTls.kt
oracle-wear/phone-bridge/src/main/res/values/wear.xml
oracle-wear/phone-bridge/src/main/res/xml/network_security_config.xml
oracle-wear/phone-bridge/src/test/java/com/oracle/wear/phonebridge/GatewayClientTest.kt
oracle-wear/phone-fixture/build.gradle.kts
oracle-wear/phone-fixture/src/main/AndroidManifest.xml
oracle-wear/phone-fixture/src/main/java/com/oracle/wear/fixture/FixtureActivity.kt
oracle-wear/phone-fixture/src/main/java/com/oracle/wear/fixture/FixtureGatewayHookActivity.kt
oracle-wear/phone-fixture/src/main/java/com/oracle/wear/fixture/FixtureWearableService.kt
oracle-wear/phone-fixture/src/main/res/values/wear.xml
oracle-wear/phone-fixture/src/main/res/xml/network_security_config.xml
oracle-wear/settings.gradle.kts
```

## Per-AC results — M2A regression

| ID | Result | Evidence |
|---|---|---|
| AC-M2A-01 | Pass `[SIMULATED — Unit/Fixture]` | `minSdk 30`, `targetSdk 35`, `compileSdk 35` |
| AC-M2A-02 | Pass `[SIMULATED — Unit/Fixture]` | MOCK-01–07 still pass |
| AC-M2A-03 | Pass `[SIMULATED — Unit/Fixture]` | 16 kHz WAV encode |
| AC-M2A-04 | Pass `[SIMULATED — Unit/Fixture]` | 12 s boundary |
| AC-M2A-05 | Pass `[SIMULATED — Robolectric]` for countdown; physical haptic **not run** | |
| AC-M2A-06 | Pass `[SIMULATED — Unit/Fixture]` | Silence rejection |
| AC-M2A-07 | Pass `[SIMULATED — Unit/Fixture]` | Tap-to-talk only |
| AC-M2A-08 | Pass `[SIMULATED — Unit/Fixture]` | Reply parser |
| AC-M2A-09 | Pass `[SIMULATED — Unit/Fixture]` for parser; physical `AudioTrack` **not run** | |
| AC-M2A-10 | Pass `[SIMULATED — Unit/Fixture]` | Channel caps |
| AC-M2A-11 | Pass `[SIMULATED — Unit/Fixture]` | Protocol mismatch |
| AC-M2A-12 | Pass `[SIMULATED — Unit/Fixture]` | Unauthorized node |
| AC-M2A-13 | Pass `[SIMULATED — Unit/Fixture]` | Unknown session |
| AC-M2A-14 | Pass `[SIMULATED — Unit/Fixture]` | Action command rejection |
| AC-M2A-15 | Pass `[SIMULATED — Unit/Fixture]` | 401 mapping |
| AC-M2A-16 | Pass `[SIMULATED — Unit/Fixture]` | 409 mapping |
| AC-M2A-17 | Pass `[SIMULATED — Unit/Fixture]` | 429 mapping |
| AC-M2A-18 | Pass `[SIMULATED — Unit/Fixture]` | 400 mapping |
| AC-M2A-19 | Pass `[SIMULATED — Unit/Fixture]` | 503 mapping |
| AC-M2A-20 | Pass `[SIMULATED — Unit/Fixture]` | Stage timeouts |
| AC-M2A-21 | Pass `[SIMULATED — Unit/Fixture]` | Disconnect mid-request |
| AC-M2A-22 | Pass `[SIMULATED — Unit/Fixture]` | Local cancel |
| AC-M2A-23 | Pass `[SIMULATED — Unit/Fixture]` | Late/stale packets |
| AC-M2A-24 | Pass `[SIMULATED — Unit/Fixture]` | No automatic retry |
| AC-M2A-25 | Pass `[SIMULATED — Unit/Fixture]` | Idempotency |
| AC-M2A-26 | Pass `[SIMULATED — Unit/Fixture]` | Mute/volume |
| AC-M2A-27 | Pass `[SIMULATED — Unit/Fixture]` | Stop speech |
| AC-M2A-28 | Pass `[SIMULATED — Unit/Fixture]` | No DataClient/DataItem/PutDataRequest |
| AC-M2A-29 | Pass `[SIMULATED — Unit/Fixture]` | Zero PC secrets on watch |
| AC-M2A-30 | Pass `[SIMULATED — Unit/Fixture]` | Honest states |
| AC-M2A-31 | Pass `[SIMULATED — Unit/Fixture]` | No fake partials |
| AC-M2A-32 | Pass `[SIMULATED — Unit/Fixture]` | Stage honesty |
| AC-M2A-33 | Pass `[SIMULATED — Unit/Fixture]` | Matching-ID debug fixture |
| AC-M2A-34 | Pass | Isolation under `oracle-wear/` |
| AC-M2A-35 | Pass `[SIMULATED — Unit/Fixture]` | Synthetic data; no local-only claims |
| AC-M2A-36 | Pass `[SIMULATED — Unit/Fixture]` | Watch has no PC HTTP client |
| AC-M2A-37 | Pass `[SIMULATED — Robolectric]` | Accessibility |
| AC-M2A-38 | Pass | Unsigned watch APK |
| AC-M2A-39 | Pass | M2A report remains; this M2B report is additive |
| AC-M2A-40 | Pass `[SIMULATED — Unit/Fixture]` | requestId correlation |

## Per-AC results — M2B

| ID | Result | Evidence |
|---|---|---|
| AC-M2B-01 | Pass | M2A suites + MOCK-01–07 + FIX-01–13 still pass |
| AC-M2B-02 | Pass | Branch starts at `5dd39e4e`; diffs only `oracle-wear/`; PR unmerged |
| AC-M2B-03 | Pass | settings include all five modules; `:app` does not depend on `:phone-bridge`; gateway not in APKs |
| AC-M2B-04 | Pass | `:phone-bridge` has no `applicationId` / signing config; fixture keeps `com.oracle.wear` |
| AC-M2B-05 | Pass | No `com.projectoracle.mobile` files changed; no signing key transfer; release unsigned |
| AC-M2B-06 | Pass | No production APK install |
| AC-M2B-07 | Pass | Watch `minSdk 30` / `targetSdk 35`, no `INTERNET`, no PC secrets |
| AC-M2B-08 | Pass | MessageClient/ChannelClient only; audit finds no DataClient/PutDataRequest/DataItem/Asset |
| AC-M2B-09 | Pass | No cloud inference/STT/TTS/paid API; synthetic data only |
| AC-M2B-10 | Pass `[SIMULATED — JVM Integration, Disposable HTTPS Gateway]` | Debug logs contain no token, pin, URL, or IP |
| AC-M2B-11 | Pass | Buffers released; no disk writes of audio/transcript/reply in bridge code |
| AC-M2B-12 | Pass | Cleartext rejected; network security config disallows cleartext |
| AC-M2B-13 | Pass | Private/loopback hosts only |
| AC-M2B-14 | Pass | `Proxy.NO_PROXY`; dummy proxy hits 0 |
| AC-M2B-15 | Pass | Redirect rejected; target hits 0 |
| AC-M2B-16 | Pass | TLS 1.2/1.3 success; TLS 1.1 refused |
| AC-M2B-17 | Pass | Correct pin → paired `/status` |
| AC-M2B-18 | Pass | Wrong/expired cert fail with no fallback |
| AC-M2B-19 | Pass | Wrong token → 401; credential injected at runtime; no pairing endpoint |
| AC-M2B-20 | Pass | B-4 paired schema |
| AC-M2B-21 | Pass | Unpaired status |
| AC-M2B-22 | Pass | Version mismatch |
| AC-M2B-23 | Pass | Epoch/type validation |
| AC-M2B-24 | Pass | Epoch bump 409, chat count 1 |
| AC-M2B-25 | Pass | Transcribe contract + 12 s WAV |
| AC-M2B-26 | Pass | Chat `{message, request_id, epoch}` |
| AC-M2B-27 | Pass `[SIMULATED — JVM Integration, Disposable HTTPS Gateway]` | 12 s turn, counters 1, 24 kHz playback path |
| AC-M2B-28 | Pass | Phone and watch validate reply WAV; corrupt/wrong-rate/oversize keep text |
| AC-M2B-29 | Pass | Null/missing/blank `speech_id` |
| AC-M2B-30 | Pass | `/speak` failures keep text |
| AC-M2B-31 | Pass | `/speak` timeout keeps text |
| AC-M2B-32 | Pass | Defaults 90/150/120; injectable |
| AC-M2B-33 | Pass | HTTP fault copy + not resent |
| AC-M2B-34 | Pass | Single attempt |
| AC-M2B-35 | Pass | Disconnect without replay |
| AC-M2B-36 | Pass | Cancel / late responses; no remote cancel endpoint |
| AC-M2B-37 | Pass | M2A reused-once/twice still pass; client never resends |
| AC-M2B-38 | Pass | Protocol preserved against `:phone-bridge` runtime |
| AC-M2B-39 | Pass | Disposable server loopback, ephemeral cert, four endpoints, counters, fault modes |
| AC-M2B-40 | Pass | Honest states |
| AC-M2B-41 | Pass | Mute on disposable-gateway path shows `"Muted — text shown"` |
| AC-M2B-42 | `[NOT RUN — Environment Limitation]` | No `/dev/kvm`, no emulator, no system images |
| AC-M2B-43 | Pass `[SIMULATED — JVM Integration, Disposable HTTPS Gateway]` | E2E-1–E2E-6 equivalents |
| AC-M2B-44 | Pass | Physical checklist pending below |
| AC-M2B-45 | Pass `[SIMULATED — Robolectric]` | New copy has TalkBack contentDescription |
| AC-M2B-46 | Pass | No spend, publication, or distribution |
| AC-M2B-47 | Pass | This report |
| AC-M2B-48 | Pass | Only the disposable loopback gateway was contacted |

## Pending physical Original Pixel Watch (Gen 1) checklist

Run **only after** Anthony approves the shared production app ID and signing certificate and approves physical installation. Not part of M2B completion. No physical test is claimed.

1. Install the approved debug/test builds signed with the approved shared identity; confirm Data Layer pairing with the real phone.
2. Real microphone: tap-to-talk permission prompt on first tap; 12.0 s hard cap; silence thresholds tuned for the Pixel Watch 1 mic; 16 kHz capture confirmed.
3. Real speaker: 24 kHz reply plays at correct pitch and speed; mute silences immediately; volume buttons and rotary crown adjust in 10% steps; `Stop Speech` halts within ≤ 100 ms (proposal).
4. Haptics for listen start/stop, reply, error, and cancel are felt and match v1.0.
5. Data Layer handoff: turn works over Bluetooth; repeat with watch on Wi-Fi and Bluetooth off, recording which path was used without claiming local-only transport.
6. Disconnect/reconnect on real radios without replay (gateway counters).
7. Battery and thermal check on the 294 mAh cell: proposal — 20 consecutive turns, record battery percentage drop and watch temperature; no thermal warning.
8. Round-screen layout at 192 dp: no clipping; TalkBack reads new copy.
9. Unpair clears pairing and returns to `disconnected`.

## Remaining pre-physical-install gates

- Shared production `applicationId` and signing certificate selection by Anthony
- Production watch-node authorization UX
- Real gateway auth header confirmation **[UNVERIFIED]**
- Physical Pixel Watch Gen 1 checklist
- Merge approval

## Non-occurrence confirmation

- No live pairing
- No contact with Anthony's active PC session
- No production secrets committed
- No production APK install
- No signing key copy, export, or transfer
- No release signing
- No paid usage or overage
- No publication or distribution
- No merge of PR #5 or this Milestone 2B PR
- `com.projectoracle.mobile` was not replaced, modified, or re-signed

## Deviations

1. JVM integration used an in-process Message/Channel stand-in, not Wear OS emulator-to-emulator Data Layer.
2. Paired emulator E2E-1–E2E-6 were not run because `/dev/kvm` is absent.
3. Test auth uses `Authorization: Bearer <synthetic-token>` as a disposable-gateway convention only.
4. JDK default hostname verifier rejected the disposable cert's IP SAN on this JVM; the client uses a SAN-matching verifier and still requires the configured pin. There is no trust-all fallback.
5. Wear Compose remains 1.6.2 so `compileSdk` stays 35.
