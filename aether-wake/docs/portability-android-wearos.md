# Android & Wear OS portability path

`aether-wake-core` has no WASAPI or Windows headers. Hosts supply 16 kHz mono PCM16 frames.

## Module boundary

| Layer | Windows (implemented) | Android phone | Wear OS Pixel Watch Gen 1 class |
|---|---|---|---|
| Core | `aether-wake-core` + Vosk | same core via JNI + `vosk-android` AAR | same core via JNI + `vosk-android` AAR (ARM64/ARMv7) |
| Mic | WASAPI shared-mode capture, resampled to 16 kHz | `AudioRecord` `VOICE_RECOGNITION`, 16 kHz mono PCM16 | `AudioRecord` `VOICE_RECOGNITION`, 16 kHz mono PCM16 |
| Playback ref | WASAPI `AUDCLNT_STREAMFLAGS_LOOPBACK` + SpeexDSP + NCC | `AcousticEchoCanceler` + playback-state hook | local `AudioTrack` / TTS playback-state gate |
| Output | stdout NDJSON + named pipe + callbacks | in-process Kotlin callback / local Binder | in-process Kotlin callback only |
| Mic policy | explicit Start/Stop, mic OFF at launch | explicit opt-in foreground service with visible mic notification | **explicit foreground opt-in only** |

## RAM / battery envelope

- Measured Linux CI RSS for the Python+Vosk process was about **174–236 MB** during the synthetic 1-hour run. Native hosts should land closer to the spec envelope of ~65–110 MB once the Python runtime is removed.
- Pixel Watch Gen 1 has 2 GB RAM. The Vosk small model is acceptable only while the watch app is in the **foreground** and the user has opted in.
- Pixel Watch Gen 1 battery is 294 mAh. Always-on background listening is out of scope. A future ultra-low-RAM fallback is PocketSphinx (~20 MB) behind the same `WakeEngine` interface, and only if always-on is ever explored.

## Foreground opt-in rules

1. Microphone stays closed until the user explicitly starts listening.
2. Wear OS must show a persistent foreground indication while capturing.
3. No Data Layer or network streaming of wake audio or wake events.
4. Stopping the foreground session must release `AudioRecord` immediately.
5. Synthetic/TTS CI results do not authorize production use on a watch or phone. Real-device mic testing is required.
