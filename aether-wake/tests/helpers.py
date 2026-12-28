from __future__ import annotations

import subprocess
from pathlib import Path

import numpy as np

from aether_wake_core.wav_io import write_wav

ROOT = Path(__file__).resolve().parents[1]
MODEL = ROOT / "models" / "vosk-model-small-en-us-0.15"


def synth(text: str, dest: Path, engine: str = "espeak", voice: str = "en-us", speed: int = 140) -> Path:
    dest.parent.mkdir(parents=True, exist_ok=True)
    raw = dest.with_suffix(".raw.wav")
    if engine == "espeak":
        subprocess.check_call(
            ["espeak-ng", "-v", voice, "-s", str(speed), "-w", str(raw), text],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
    else:
        subprocess.check_call(
            ["flite", "-voice", voice, "-t", text, "-o", str(raw)],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
    subprocess.check_call(
        ["sox", str(raw), "-r", "16000", "-c", "1", "-b", "16", str(dest), "pad", "2.0", "0.6"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    raw.unlink(missing_ok=True)
    return dest


def silence(ms: int = 500) -> np.ndarray:
    return np.zeros(int(16 * ms), dtype=np.int16)
