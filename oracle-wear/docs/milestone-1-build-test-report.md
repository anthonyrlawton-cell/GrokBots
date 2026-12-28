# Milestone 1 Build & Test Report

**Environment honesty:** Every result below is labeled. Nothing in this report is a physical Pixel Watch Gen 1 measurement. Nothing is a Wear OS emulator measurement.

| Label | Meaning |
|---|---|
| `[SIMULATED — Unit/Mock]` | JVM unit / state-machine / mock-gateway tests |
| `[SIMULATED — Robolectric UI]` | Robolectric Compose UI tests on the build VM |
| `[SIMULATED — Wear OS Emulator]` | Not run |
| `[PHYSICAL — Pixel Watch 1]` | Not run |

## Build

| Item | Result |
|---|---|
| Command | `./gradlew :app:testDebugUnitTest :app:assembleRelease` |
| `minSdk` / `targetSdk` / `compileSdk` | 30 / 35 / 35 |
| Unsigned APK | `app/build/outputs/apk/release/app-release-unsigned.apk` |
| Artifact copy | `/opt/cursor/artifacts/oracle-wear-unsigned.apk` |
| APK size | 1,958,711 bytes (~1.87 MiB), under the 12 MB proposal |
| APK SHA-256 | `6ed30559dee5f73a07ad82d7dbd216c67d8d3c99c47c258ed8c86075811c2b77` |
| Signing | Unsigned. `unzip -l` shows no `META-INF/*.RSA`, `*.DSA`, or `*.EC`. `apksigner verify` fails with missing `META-INF/MANIFEST.MF`. |
| Package | `com.oracle.wear`, `versionName 1.0.0-m1` |
| Permissions | `RECORD_AUDIO`, `VIBRATE`, plus the AndroidX `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` signature permission. No `INTERNET`. |

Release signing, Play distribution, and production install are blocked pending user approval and physical Pixel Watch 1 testing.

## Automated tests

Command:

```bash
cd oracle-wear
./gradlew :app:testDebugUnitTest
```

| Suite | Label | Tests | Failed | Skipped |
|---|---|---|---|---|
| `OracleControllerTest` | `[SIMULATED — Unit/Mock]` | 17 | 0 | 0 |
| `OracleAuditTest` | `[SIMULATED — Unit/Mock]` | 5 | 0 | 0 |
| `OracleUiTest` | `[SIMULATED — Robolectric UI]` | 9 | 0 | 0 |
| **Total** | | **31** | **0** | **0** |

Covered scenarios: MOCK-01 happy path 400 ms, MOCK-02 1500 ms, MOCK-03 cancel + stale discard + Stop Speech, MOCK-04 drop/reconnect with `sendUtterance` count remaining 1 until explicit Retry, MOCK-05 timeout -> `error`, MOCK-06 pair/unpair, MOCK-07 gateway error and empty speech.

## Latency

| Measurement | Label | Result |
|---|---|---|
| MOCK-01 simulated round trip | `[SIMULATED — Unit/Mock]` | 400 ms configured; reported on `ResponseReady.latencyMs` |
| MOCK-02 simulated round trip | `[SIMULATED — Unit/Mock]` | 1,500 ms configured; `thinking` held past 400 ms |
| MOCK-05 timeout | `[SIMULATED — Unit/Mock]` | 2,000 ms test override; transitions to `error`, never `ready` |
| Stop Speech halt | `[SIMULATED — Unit/Mock]` | Fake player `stop()` is immediate; controller records halt and returns to `ready` with text kept. Physical `<= 100 ms` speaker halt is **not** measured. |
| Cold start | `[PHYSICAL — Pixel Watch 1]` | Not measured |

## Reconnect and no-duplicate proof

`[SIMULATED — Unit/Mock]` MOCK-04:

1. Paired client reaches `ready`.
2. Talk + Stop sends one utterance.
3. Mock drops the link 500 ms later and fails the request.
4. UI enters `error` with `Not resent automatically`.
5. Mock reconnects after 1,500 ms.
6. Assertion: `sendUtterance` count remains **1**.
7. Explicit Retry mints a **new** `requestId` and count becomes 2.

## Cancellation proof

`[SIMULATED — Unit/Mock]` MOCK-03:

- Cancel during `thinking` calls `transport.cancel(requestId)`, returns to `ready`, and a late `ResponseReady` increments `staleResponsesDropped` / `stale_response_dropped`.
- Stop Speech during `speaking` stops the fake player, cancels the request, and keeps response text.

## Failure recovery

- MOCK-05 timeout -> `error` with `Request timed out` / `Not resent automatically`. `[SIMULATED — Unit/Mock]`
- MOCK-07A gateway error shows `ORACLE laptop unavailable`. `[SIMULATED — Unit/Mock]`
- MOCK-07B silent audio is rejected locally with `Didn't catch that` and `sendUtterance` count 0. `[SIMULATED — Unit/Mock]`

## Accessibility

| Check | Label | Result |
|---|---|---|
| Touch targets `>= 48 dp` | `[SIMULATED — Robolectric UI]` | Talk, Mute, Volume, Cancel, Status/Bridge, Retry, Confirm Pair/Unpair assert min 48 dp |
| `192 dp` InlineCopy room | `[SIMULATED — Robolectric UI]` | InlineCopy unclipped bounds height `>= 32 dp` for 1-line, 2-line, and ERROR copy |
| Pair/Unpair confirm scroll | `[SIMULATED — Robolectric UI]` | Confirm screens use `ScalingLazyColumn` and scroll to action buttons |
| TalkBack labels | `[SIMULATED — Robolectric UI]` | Orb, mute, volume, bridge, cancel labels present |
| Live regions | code inspection + UI model | State announcements use polite / assertive live regions |
| Reduced motion / 0 fps orb | `[SIMULATED — Robolectric UI]` | READY / DISCONNECTED / reduced-motion orbs report `static`; `waitForIdle` succeeds with no infinite transition |
| Rotary crown | code inspection | Primary/reader/confirm scroll and volume overlay consume rotary events |
| Contrast | design tokens | OFFLINE pill uses `#94A3B8` on `#161A20`; selected scenario uses black text on `#A78BFA` |

## Resource estimates (not device measurements)

| Metric | Estimate | Notes |
|---|---|---|
| Unsigned APK | 1,958,711 bytes / SHA-256 `6ed30559dee5f73a07ad82d7dbd216c67d8d3c99c47c258ed8c86075811c2b77` | Measured from the rebuilt release artifact |
| Idle RAM PSS | ~28–35 MB | Estimate for Compose Wear idle; **not** `dumpsys meminfo` |
| Active RAM PSS listening/speaking | ~40–55 MB | Estimate; proposal budget 65 MB |
| Ready / disconnected / error orb | 0 fps | Static canvas; no idle animation loop |
| Connecting / thinking | 24 fps proposal | Disabled when reduced motion is on |
| Listening / speaking | 30 fps proposal | Driven by mic RMS / playback envelope |
| Battery | Low idle draw expected | True black, no background mic, no poll service. **Not** measured on the 294 mAh cell. |
| Background mic / services | None in manifest | No `<service>`, no boot receiver, no wake lock |

## Manifest / isolation audit

- `[SIMULATED — Unit/Mock]` manifest has `RECORD_AUDIO` and no `INTERNET`, foreground service, or boot receiver.
- Source audit found no invented production URLs or IPv4 literals in Kotlin.
- Pairing prefs store only `pairingId`, `bridgeDisplayName`, `isSimulated`.
- Git isolation: only `oracle-wear/` is added.

## Deviations

1. Wear Compose 1.6.2 is used instead of 1.7.x so `compileSdk` stays 35 for Pixel Watch 1.
2. Physical Pixel Watch 1 and Wear OS emulator tests were not available in this VM.
3. RAM / battery / cold-start figures are estimates.
4. Mock spoken audio is a local sine tone.

## Unsigned artifact instructions

```bash
cd oracle-wear
./gradlew :app:assembleRelease
# output: app/build/outputs/apk/release/app-release-unsigned.apk
```

Do not sign with a release key, publish, or distribute until approved and physically tested.
