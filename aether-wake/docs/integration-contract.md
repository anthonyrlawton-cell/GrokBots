# AETHER integration contract

Schema version: **`1.0`**

Detecting a wake phrase emits a pure local event only. The engine never invokes an LLM, never sends a prompt, never executes an OS command, and never opens an outbound network socket.

## Wake event

```json
{
  "schema_version": "1.0",
  "event": "wake",
  "phrase": "ACE Online",
  "timestamp_utc": "2026-12-28T19:30:12.418Z",
  "monotonic_ms": 482910,
  "score": 0.91,
  "min_word_score": 0.87,
  "threshold": 0.80,
  "detection_latency_ms": 145,
  "preroll_ms": 2000,
  "trigger_start_offset_ms": 1180,
  "capture_snr_db": 18.4,
  "source": "live_mic",
  "recording_type": "real_human"
}
```

| Field | Rule |
|---|---|
| `phrase` | `"ACE Online"` or `"ACE Seven"` |
| `source` | `"live_mic"` or `"file_benchmark"` |
| `recording_type` | `"real_human"` or `"synthetic"` |
| `threshold` | Active phrase-mean threshold (`0.86` Strict / `0.80` Balanced / `0.72` Sensitive) |

## Rejection event

Same envelope with `"event": "rejection"`, plus `reason_code`, `candidate_text`, and `detail`.

| Code | Meaning |
|---|---|
| `BELOW_THRESHOLD` | Word/phrase confidence below the active preset, or inter-word gap / duration out of bounds |
| `PARTIAL_MATCH` | Standalone `"ace"`, `"online"`, or `"seven"` without a complete target phrase |
| `CONFUSABLE_REJECTED` | Competing anti-target path won (including `"Aether"` via `ether`/`either` fallback) |
| `PLAYBACK_SUPPRESSED` | Loopback/AEC self-playback gate active |
| `LOW_LEVEL` | Candidate window RMS below `-48 dBFS` |
| `CLIPPED` | `>= 2.0%` saturated samples in the candidate window |
| `COOLDOWN_ACTIVE` | Candidate inside the `1,500 ms` post-wake cooldown, or duplicate span |
| `MIC_STOPPED` | Frame arrived while listening is stopped |
| `INVALID_AUDIO` | Empty/corrupt/wrong-rate WAV, empty buffer, or zero-length frame |

## Local outputs

1. **stdout NDJSON** — one JSON object per line, flushed immediately. CLI default; desktop app prints wakes.
2. **Local IPC only**
   - Windows: `\\.\pipe\aether-wake-v1` (current-user named pipe, no TCP bind)
   - Linux/macOS: `/tmp/aether-wake-v1.sock` mode `0600`
   - Non-blocking bounded queue; oldest event dropped if a consumer stalls
3. **In-process callbacks** on `aether_wake_core.WakeEngine`:
   - `on_wake(WakeEvent, preroll_pcm16)`
   - `on_rejection(RejectionEvent)`
   - `on_diagnostic(DiagnosticFrame)`
   - `read_preroll_pcm16()` returns the retained 16 kHz PCM16 snapshot

A documented C ABI surface lives in `include/aether_wake.h` for future native hosts. The reference implementation is the Python core.

## Sensitivity presets

| Preset | `min_word_conf` | `phrase_mean_conf` |
|---|---|---|
| Strict | 0.80 | 0.86 |
| Balanced (default) | 0.72 | 0.80 |
| Sensitive | 0.62 | 0.72 |

Temporal gates: inter-word gap `<= 350 ms`, phrase duration `350–1,800 ms`.
