# AETHER — Independent Wake Engine

100% offline wake-word engine for **"ACE Online"** (primary) and **"ACE Seven"** (alternative). **"Aether"** never activates.

This directory is isolated from every other project in `GrokBots`. Runtime makes no network connections, invokes no LLM, and performs no OS action beyond emitting a local wake event.

**Production readiness is not claimed.** Benchmark numbers in this tree are `[SYNTHETIC / TTS]` only.

## Architecture

```
mic / WAV 16 kHz PCM16
    -> optional SpeexDSP AEC + NCC playback gate
    -> 80 Hz HPF + bounded RMS normalization (no silence endpointing)
    -> 2,000 ms pre-roll ring buffer
    -> Vosk / Kaldi TDNN-F competing-grammar WFST
    -> Stage-2 verifier (playback, level, clip, cooldown, confidence, timing, dedupe)
    -> WakeEvent schema_version 1.0
```

- Model: `vosk-model-small-en-us-0.15` (Apache-2.0)
- Grammar includes competing anti-targets (`base online`, `case online`, `ace offline`, …) plus `[unk]`
- `"aether"` is OOV in this model; startup falls back to lexicon entries `ether` / `either` while diagnostics still label the negative case **Aether**
- Word-aligned partials stay empty on this small model until an utterance boundary, so the engine also reads best-path partials and flushes with `FinalResult()` to obtain word timings without waiting for a long trailing silence

## Setup (Linux CI / developer machine)

```bash
cd aether-wake
python3 -m pip install -r requirements.txt
# System packages used by dataset generation and SpeexDSP AEC:
#   espeak-ng flite sox libspeexdsp1
python3 scripts/fetch_model.py
```

`scripts/fetch_model.py` downloads:

- URL: `https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip`
- License: Apache-2.0
- SHA-256: `30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498`
- Size: 41,205,931 bytes

The zip and unpacked model stay in the gitignored `models/` cache. Runtime never downloads anything.

## Build / test / benchmark

```bash
cd aether-wake
python3 -m pytest tests/test_engine.py
python3 scripts/generate_dataset.py --out datasets/synthetic_v1 --noise-seconds 3600
python3 bench/aether_wake_bench.py --manifest datasets/synthetic_v1/manifest.json
python3 cli/aether_wake_cli.py --mic datasets/synthetic_v1/wav/pos_0001.wav
python3 cli/aether_wake_cli.py --mic datasets/synthetic_v1/wav/replay_mic_ace_online.wav \
    --playback-ref datasets/synthetic_v1/wav/replay_ref_ace_online.wav
```

Headless `--playback-ref` runs the same SpeexDSP + NCC suppression path used by the Windows app.

## Windows test app

On Anthony's Windows laptop, after the model has been fetched with explicit approval:

```bat
cd aether-wake
py -3 -m pip install -r requirements.txt
py -3 scripts\fetch_model.py
py -3 windows-app\aether_wake_app.py
```

Launch state is **MIC OFF**. The microphone and WASAPI loopback (`AUDCLNT_STREAMFLAGS_LOOPBACK`) open only after **Start Listening**. **Stop Listening** releases both handles. **Test Self-Playback** replays a local `"ACE Online"` clip through the playback-reference path and must emit zero wakes.

If a non-default microphone is selected and that endpoint fails to open or later disappears, Start/capture fails with the device name, failing step, and HRESULT. The app does not switch to Default. A device change applies on the next Start Listening.

Linux CI cannot open WASAPI devices or the Windows GUI: `[NOT RUN — Environment Limitation]`.

The isolated Windows hardware procedure is in `docs/real-mic-challenge-kit.md`. That kit does not download anything by itself.

## Integration

See `docs/integration-contract.md` for the `schema_version: "1.0"` JSON schema, stdout NDJSON, Named Pipe / Unix socket, library callbacks, and all 9 rejection codes.

## Portability

See `docs/portability-android-wearos.md` for the Android / Wear OS path, RAM/battery envelope, and foreground opt-in rules.
