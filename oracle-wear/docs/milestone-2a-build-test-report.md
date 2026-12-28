# Milestone 2A Build & Test Report

**Environment honesty:** Every result below is labeled. Nothing in this report is a physical Pixel Watch Gen 1 measurement. Nothing is a Wear OS emulator measurement. Nothing is an emulator-to-emulator Data Layer measurement.

| Label | Meaning |
|---|---|
| `[SIMULATED — Unit/Fixture]` | JVM unit / protocol / synthetic phone-fixture tests |
| `[SIMULATED — Robolectric UI]` | Robolectric Compose UI tests on the build VM |
| `[SIMULATED — Wear OS Emulator]` | Not run |
| `[SIMULATED — Emulator-to-Emulator Data Layer]` | Not run |
| `[PHYSICAL — Pixel Watch 1]` | Not run |

## Build

| Item | Result |
|---|---|
| Test command | `cd oracle-wear && ./gradlew testDebugUnitTest` |
| APK command | `cd oracle-wear && ./gradlew :app:assembleRelease` |
| `minSdk` / `targetSdk` / `compileSdk` | 30 / 35 / 35 |
| Unsigned APK | `app/build/outputs/apk/release/app-release-unsigned.apk` |
| Artifact copy | `/opt/cursor/artifacts/oracle-wear-m2a-unsigned.apk` |
| APK size | 2,550,232 bytes (~2.43 MiB), under the 12 MB proposal |
| APK SHA-256 | `e7735283224b23f2f0a6a29829dffc1190778d31badb688bfab54d86fb02a66f` |
| Signing | Unsigned. `unzip -l` shows `AndroidManifest.xml` and `classes.dex`, and no `META-INF/*.RSA`, `*.DSA`, or `*.EC`. `apksigner verify` fails with missing `META-INF/MANIFEST.MF`. |
| Package | `com.oracle.wear`, `versionName 1.0.0-m2a` |
| Permissions | `RECORD_AUDIO`, `VIBRATE`, plus the AndroidX `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` signature permission. No `INTERNET`. |

Release signing, Play distribution, live pairing, and production install are blocked.

## Automated tests

Command:

```bash
cd oracle-wear
./gradlew testDebugUnitTest
```

| Suite | Label | Tests | Failed | Skipped |
|---|---|---|---|---|
| `OracleControllerTest` | `[SIMULATED — Unit/Fixture]` | 17 | 0 | 0 |
| `OracleAuditTest` | `[SIMULATED — Unit/Fixture]` | 8 | 0 | 0 |
| `OracleUiTest` | `[SIMULATED — Robolectric UI]` | 12 | 0 | 0 |
| `PhoneBridgeTransportTest` | `[SIMULATED — Unit/Fixture]` | 23 | 0 | 0 |
| `MediaPlaybackTest` | `[SIMULATED — Unit/Fixture]` | 2 | 0 | 0 |
| `WavAndGuardTest` (`:bridge-core`) | `[SIMULATED — Unit/Fixture]` | 8 | 0 | 0 |
| **Total** | | **70** | **0** | **0** |

MOCK-01–MOCK-07 still pass on `MockOracleTransport`. FIX-01–FIX-13 are covered by `PhoneBridgeTransportTest` plus WAV/guard tests. Bridge tests used an in-process Message/Channel stand-in for the proposed Data Layer paths. They did not open a real Wear OS radio link.

## Latency, reconnect, cancel, stale discard, send counts

| Measurement | Label | Result |
|---|---|---|
| FIX-01 synthetic stages | `[SIMULATED — Unit/Fixture]` | Fixture handshake 5 ms, stage delay 15 ms in tests. Live defaults remain transcribe 90 s / chat 150 s / speak 120 s. |
| FIX-04 transcribe timeout | `[SIMULATED — Unit/Fixture]` | Test override 2 s → `error`, send count 1 |
| FIX-04 chat timeout | `[SIMULATED — Unit/Fixture]` | Test override 3 s → `error`, send count 1 |
| FIX-04 speak timeout | `[SIMULATED — Unit/Fixture]` | Text stays visible, `ready`, `"Voice timed out — text shown"`, `/speak` not re-requested |
| FIX-05 disconnect | `[SIMULATED — Unit/Fixture]` | `error`, send count remains 1 after reconnect |
| FIX-06 late after cancel | `[SIMULATED — Unit/Fixture]` | Late reply discarded, `stale_response_dropped` |
| MOCK-04 reconnect | `[SIMULATED — Unit/Fixture]` | `sendUtterance` count remains 1 until explicit Retry |
| Automatic retry | `[SIMULATED — Unit/Fixture]` | HTTP 401/409/429/400/503 and timeouts keep send count 1 |

## Media results

| Item | Label | Result |
|---|---|---|
| Utterance WAV | `[SIMULATED — Unit/Fixture]` | RIFF/WAVE, format tag 1, 1 channel, 16,000 Hz, 16-bit LE PCM. Canonical 12.0 s file is 384,044 bytes. |
| 12 s boundary | `[SIMULATED — Unit/Fixture]` | 192,000 frames accepted; 192,001 frames or > 385,000 bytes rejected. Capture loop caps at 192,000 frames. |
| Silence / short clip | `[SIMULATED — Unit/Fixture]` | < 300 ms, RMS < 150, or peak < 400 → `"Didn't catch that — tap to try again"`; fixture `/transcribe` count stays 0 |
| Reply parser | `[SIMULATED — Unit/Fixture]` | Chunk walker accepts 16 kHz and 24 kHz mono PCM16; rejects non-RIFF, stereo, truncated, data beyond buffer, and > 4,194,304 bytes |
| 24 kHz playback path | `[SIMULATED — Unit/Fixture]` | Parser reports 24,000 Hz. `AndroidSpeechPlayer` configures `AudioTrack` at the header rate. Deterministic resampler to 16 kHz exists if `AudioTrack` rejects 24 kHz. Physical speaker path was **not** run. |
| Channel caps | `[SIMULATED — Unit/Fixture]` | Utterance cap 385,000 and reply cap 4,194,304 abort when exceeded |

## Accessibility

| Check | Label | Result |
|---|---|---|
| Touch targets `>= 48 dp` | `[SIMULATED — Robolectric UI]` | Talk, Mute, Volume, Cancel, Status/Bridge, Retry, Confirm Pair/Unpair |
| 192 dp inline copy | `[SIMULATED — Robolectric UI]` | Inline slot height `>= 32 dp` |
| New countdown | `[SIMULATED — Robolectric UI]` | `"3s"` with TalkBack `"Recording time remaining 3 seconds"` |
| Listening copy | `[SIMULATED — Robolectric UI]` | `"Listening..."`; partial transcripts are not shown |
| TalkBack / live regions | code + UI model | State announcements remain polite / assertive |

## Resource estimates (not device measurements)

| Metric | Estimate | Notes |
|---|---|---|
| Unsigned APK | 2,550,232 bytes | Measured from the rebuilt release artifact |
| Max reply buffer | 4 MiB cap | Channel reader aborts at the cap; physical PSS not measured |
| 12 s utterance | 384,000 PCM bytes | Held in memory |
| Background mic / services | None in watch manifest | No `<service>`, no boot receiver, no wake lock |

## Files changed

Exact `git diff --name-only main...HEAD` after the QA fix commit. Every path is under `oracle-wear/`. No `.apk` is committed. 0 files outside `oracle-wear/`.

```
oracle-wear/.gitignore
oracle-wear/README.md
oracle-wear/app/build.gradle.kts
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
oracle-wear/docs/milestone-2a-build-test-report.md
oracle-wear/phone-fixture/build.gradle.kts
oracle-wear/phone-fixture/src/main/AndroidManifest.xml
oracle-wear/phone-fixture/src/main/java/com/oracle/wear/fixture/FixtureActivity.kt
oracle-wear/phone-fixture/src/main/java/com/oracle/wear/fixture/FixtureWearableService.kt
oracle-wear/phone-fixture/src/main/res/values/wear.xml
oracle-wear/settings.gradle.kts
```

## Per-AC results

| ID | Result | Evidence |
|---|---|---|
| AC-M2A-01 | Pass `[SIMULATED — Unit/Fixture]` | `minSdk 30`, `targetSdk 35`, `compileSdk 35` |
| AC-M2A-02 | Pass `[SIMULATED — Unit/Fixture]` | MOCK-01–07 still pass; Bridge selector can choose mock or fixture |
| AC-M2A-03 | Pass `[SIMULATED — Unit/Fixture]` | Utterance WAV header fields asserted |
| AC-M2A-04 | Pass `[SIMULATED — Unit/Fixture]` | 192,000 / 385,000 boundary tests; capture cap in `AndroidMicCapture` |
| AC-M2A-05 | Pass `[SIMULATED — Robolectric UI]` for countdown label; physical haptic **not run** | Ring uses captured frames; final 3 s warning color |
| AC-M2A-06 | Pass `[SIMULATED — Unit/Fixture]` | Silence test: send count 0, transcribe count 0 |
| AC-M2A-07 | Pass `[SIMULATED — Unit/Fixture]` | No mic before tap; cancel/background release mic; manifest has no background service |
| AC-M2A-08 | Pass `[SIMULATED — Unit/Fixture]` | Chunk-walking reply parser tests |
| AC-M2A-09 | Pass `[SIMULATED — Unit/Fixture]` for parser/resampler; physical `AudioTrack` **not run** | 24 kHz WAV parsed; native path implemented |
| AC-M2A-10 | Pass `[SIMULATED — Unit/Fixture]` | Cap abort tests |
| AC-M2A-11 | Pass `[SIMULATED — Unit/Fixture]` | FIX-08 handshake, mid-session packet, UI copy `"Bridge version mismatch"`; unauthorized hello shows `"This phone isn't authorized"`; reconnect halted; send count 0 |
| AC-M2A-12 | Pass `[SIMULATED — Unit/Fixture]` | FIX-09 |
| AC-M2A-13 | Pass `[SIMULATED — Unit/Fixture]` | FIX-10 / FIX-13 |
| AC-M2A-14 | Pass `[SIMULATED — Unit/Fixture]` | FIX-12 |
| AC-M2A-15 | Pass `[SIMULATED — Unit/Fixture]` | FIX-03 401, session cleared, CTA Bridge |
| AC-M2A-16 | Pass `[SIMULATED — Unit/Fixture]` | FIX-03 409 epoch and conflict; Retry mints new ID |
| AC-M2A-17 | Pass `[SIMULATED — Unit/Fixture]` | FIX-03 429 |
| AC-M2A-18 | Pass `[SIMULATED — Unit/Fixture]` | FIX-03 400 plus local requestId / text guards |
| AC-M2A-19 | Pass `[SIMULATED — Unit/Fixture]` | FIX-03 503 |
| AC-M2A-20 | Pass `[SIMULATED — Unit/Fixture]` | Live defaults 90/150/120; test overrides; speak timeout keeps text |
| AC-M2A-21 | Pass `[SIMULATED — Unit/Fixture]` | FIX-05 send count 1 |
| AC-M2A-22 | Pass `[SIMULATED — Unit/Fixture]` | Cancel listening sends nothing; cancel hint path exists |
| AC-M2A-23 | Pass `[SIMULATED — Unit/Fixture]` | FIX-06 stale discard |
| AC-M2A-24 | Pass `[SIMULATED — Unit/Fixture]` | Send counts stay 1 until explicit Retry |
| AC-M2A-25 | Pass `[SIMULATED — Unit/Fixture]` | FIX-07 reused once/twice; UUID v4 request IDs |
| AC-M2A-26 | Pass `[SIMULATED — Unit/Fixture]` | Mute keeps text; volume steps remain 10% |
| AC-M2A-27 | Pass `[SIMULATED — Unit/Fixture]` | MOCK-03 Stop Speech still passes |
| AC-M2A-28 | Pass `[SIMULATED — Unit/Fixture]` | Source audit finds no DataClient / DataItem / PutDataRequest |
| AC-M2A-29 | Pass `[SIMULATED — Unit/Fixture]` | No PC token/cert/IP/pairing code; sessionHandle not persisted |
| AC-M2A-30 | Pass `[SIMULATED — Unit/Fixture]` | Mock and bridge happy paths reach speaking/ready with final transcript |
| AC-M2A-31 | Pass `[SIMULATED — Unit/Fixture]` | Partials ignored; thinking uses indeterminate arcs |
| AC-M2A-32 | Pass `[SIMULATED — Unit/Fixture]` | Transcribe timeout shows no transcript; malformed reply plays no audio |
| AC-M2A-33 | Pass `[SIMULATED — Unit/Fixture]` | Fixture module inside `oracle-wear/`, debug ID `com.oracle.wear` |
| AC-M2A-34 | Pass | Isolation checked after commit |
| AC-M2A-35 | Pass `[SIMULATED — Unit/Fixture]` | Synthetic copy only; no “local only” / Bluetooth-only claims |
| AC-M2A-36 | Pass `[SIMULATED — Unit/Fixture]` | No public URL, proxy, or cleartext PC client |
| AC-M2A-37 | Pass `[SIMULATED — Robolectric UI]` | 48 dp targets, countdown label, 192 dp layout |
| AC-M2A-38 | Pass | Unsigned APK at `/opt/cursor/artifacts/oracle-wear-m2a-unsigned.apk` |
| AC-M2A-39 | Pass | This report lists exact `git diff --name-only main...HEAD` paths, test counts, APK hash, and B-1–B-5 |
| AC-M2A-40 | Pass `[SIMULATED — Unit/Fixture]` | Path/metadata requestId mismatch rejected |

`[SIMULATED — Wear OS Emulator]`, `[SIMULATED — Emulator-to-Emulator Data Layer]`, and `[PHYSICAL — Pixel Watch 1]` were **not run**.

## Unresolved integration blockers

- **B-1:** App-ID/signing mismatch between `com.oracle.wear` and `com.projectoracle.mobile`; awaiting Anthony's decision before Milestone 2B.
- **B-2:** Data Layer may relay through Google servers; transport model needs Anthony's approval before any real audio, text, or credentials. This report never claims strictly local or Bluetooth-only transport.
- **B-3:** Live PC gateway integration deferred; the real phone bridge contract is unverified, and the §3 protocol is a proposal.
- **B-4:** Literal `status` value meaning "paired" and field types in `GET /status` not confirmed. The fixture uses `syntheticPaired: Boolean` only.
- **B-5:** Behavior when `speech_id` is absent or voice is unavailable not confirmed. Design default: show text and go to `ready` with `"Text only"`.

Confirmation: no live pairing, no production secrets, no release APK install, no paid usage, no publication.

## Deviations

1. Bridge unit tests used an in-process Message/Channel stand-in, not Wear OS emulator-to-emulator Data Layer.
2. Debug watch bridge mode in this VM binds the in-process synthetic fixture because no paired phone is present. `WearOsBridgeLink` is compiled for a matching-ID fixture install.
3. Physical 24 kHz speaker playback and 12 s haptic were not measured.
4. Wear Compose remains 1.6.2 so `compileSdk` stays 35.
5. QA follow-up on `9fd2def`: protocol-mismatch UI copy, exact file list, payloadFormat exact match, zero-length WAV chunk advance, invalid-input send copy, unmute volume restore, and oversize reply-channel notify.

## Unsigned artifact instructions

```bash
cd oracle-wear
./gradlew :app:assembleRelease
# output: app/build/outputs/apk/release/app-release-unsigned.apk
```

Do not sign with a release key, publish, or distribute until approved and physically tested.
