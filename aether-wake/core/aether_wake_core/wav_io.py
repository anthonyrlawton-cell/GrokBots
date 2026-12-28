"""WAV I/O with safe invalid-audio handling."""
from __future__ import annotations

import wave
from dataclasses import dataclass
from pathlib import Path
from typing import Optional

import numpy as np

from .constants import SAMPLE_RATE
from .resample import resample_linear, to_mono_pcm16


class InvalidAudioError(ValueError):
    def __init__(self, detail: str) -> None:
        super().__init__(detail)
        self.detail = detail


@dataclass
class WavData:
    samples: np.ndarray
    sample_rate: int
    channels: int
    sampwidth: int


def read_wav(path: str | Path, resample: bool = False) -> WavData:
    path = Path(path)
    if not path.is_file():
        raise InvalidAudioError(f"WAV path does not exist: {path}")
    if path.stat().st_size == 0:
        raise InvalidAudioError("empty WAV file")
    try:
        with wave.open(str(path), "rb") as wf:
            channels = wf.getnchannels()
            sampwidth = wf.getsampwidth()
            rate = wf.getframerate()
            nframes = wf.getnframes()
            comptype = wf.getcomptype()
            raw = wf.readframes(nframes)
    except Exception as exc:  # noqa: BLE001
        raise InvalidAudioError(f"corrupt WAV header: {exc}") from exc

    if comptype != "NONE":
        raise InvalidAudioError(f"unsupported WAV compression {comptype}")
    if sampwidth != 2:
        raise InvalidAudioError(f"expected PCM16, got sample width {sampwidth}")
    if nframes <= 0 or not raw:
        raise InvalidAudioError("zero-length WAV audio")
    samples = np.frombuffer(raw, dtype="<i2")
    if samples.size == 0:
        raise InvalidAudioError("zero-length WAV audio")
    samples = to_mono_pcm16(samples, channels)
    if rate != SAMPLE_RATE:
        if not resample:
            raise InvalidAudioError(f"sample rate {rate} Hz is not 16 kHz")
        samples = resample_linear(samples, rate, SAMPLE_RATE)
        rate = SAMPLE_RATE
    return WavData(samples=samples, sample_rate=rate, channels=1, sampwidth=2)


def write_wav(path: str | Path, samples: np.ndarray, sample_rate: int = SAMPLE_RATE) -> None:
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    pcm = np.asarray(samples, dtype=np.int16).reshape(-1)
    with wave.open(str(path), "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(sample_rate)
        wf.writeframes(pcm.tobytes())


def validate_frame(frame: Optional[bytes | np.ndarray]) -> np.ndarray:
    if frame is None:
        raise InvalidAudioError("empty buffer")
    if isinstance(frame, (bytes, bytearray)):
        if len(frame) == 0:
            raise InvalidAudioError("zero-length frame")
        if len(frame) % 2 != 0:
            raise InvalidAudioError("odd PCM byte length")
        samples = np.frombuffer(frame, dtype="<i2")
    else:
        samples = np.asarray(frame)
        if samples.size == 0:
            raise InvalidAudioError("zero-length frame")
        if np.issubdtype(samples.dtype, np.floating) and not np.isfinite(samples).all():
            raise InvalidAudioError("NaN/Inf audio frame")
        samples = samples.astype(np.int16).reshape(-1)
    if samples.size == 0:
        raise InvalidAudioError("zero-length frame")
    return samples
