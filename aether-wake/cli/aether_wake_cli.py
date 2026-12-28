#!/usr/bin/env python3
"""Headless AETHER wake CLI. Runtime is fully offline."""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "core"))

from aether_wake_core.engine import EngineConfig, WakeEngine  # noqa: E402
from aether_wake_core.ipc import LocalIpcBroadcaster  # noqa: E402
from aether_wake_core.wav_io import InvalidAudioError, read_wav  # noqa: E402


def main() -> int:
    parser = argparse.ArgumentParser(description="AETHER offline wake engine CLI")
    parser.add_argument("--mic", help="16 kHz mono PCM16 WAV used as the microphone stream")
    parser.add_argument("--playback-ref", help="Optional 16 kHz mono PCM16 WAV playback reference")
    parser.add_argument("--sensitivity", default="Balanced", choices=["Strict", "Balanced", "Sensitive"])
    parser.add_argument("--ace-online", action="store_true", default=True)
    parser.add_argument("--ace-seven", action="store_true", default=True)
    parser.add_argument("--no-ace-online", action="store_true")
    parser.add_argument("--no-ace-seven", action="store_true")
    parser.add_argument("--suppression-off", action="store_true")
    parser.add_argument("--emit-stdout", action="store_true", default=True)
    parser.add_argument("--ipc", action="store_true", help="Broadcast events on the local IPC endpoint")
    parser.add_argument("--model", default=None)
    args = parser.parse_args()

    if not args.mic:
        print("INVALID_AUDIO: --mic WAV path is required in headless mode", file=sys.stderr)
        return 2

    ipc = LocalIpcBroadcaster() if args.ipc else None
    if ipc:
        ipc.start()

    def on_wake(event, preroll):
        line = event.to_json()
        if args.emit_stdout:
            print(line, flush=True)
        if ipc:
            ipc.publish(event.to_dict())

    def on_rejection(event):
        line = event.to_json()
        if args.emit_stdout:
            print(line, flush=True)
        if ipc:
            ipc.publish(event.to_dict())

    cfg = EngineConfig(
        enable_ace_online=not args.no_ace_online,
        enable_ace_seven=not args.no_ace_seven,
        sensitivity=args.sensitivity,
        playback_suppression=not args.suppression_off,
        source="file_benchmark",
        recording_type="synthetic",
    )
    if args.model:
        cfg.model_dir = Path(args.model)

    try:
        engine = WakeEngine(cfg, on_wake=on_wake, on_rejection=on_rejection)
    except FileNotFoundError as exc:
        print(str(exc), file=sys.stderr)
        return 3

    try:
        mic = read_wav(args.mic, resample=False)
        ref = read_wav(args.playback_ref, resample=False).samples if args.playback_ref else None
    except InvalidAudioError as exc:
        event = {
            "schema_version": "1.0",
            "event": "rejection",
            "reason_code": "INVALID_AUDIO",
            "candidate_text": "",
            "detail": exc.detail,
        }
        print(json.dumps(event), flush=True)
        engine.close()
        if ipc:
            ipc.stop()
        return 4

    engine.feed_wav_samples(mic.samples, ref)
    engine.close()
    if ipc:
        ipc.stop()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
