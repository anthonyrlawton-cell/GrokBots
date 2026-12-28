"""Deterministic linear resampler to 16 kHz mono PCM16."""
from __future__ import annotations

import numpy as np

from .constants import SAMPLE_RATE


def to_mono_pcm16(samples: np.ndarray, channels: int) -> np.ndarray:
    x = np.asarray(samples)
    if channels <= 1:
        return x.astype(np.int16).reshape(-1)
    frames = x.reshape(-1, channels).astype(np.int32)
    mono = np.mean(frames, axis=1)
    return np.clip(mono, -32768, 32767).astype(np.int16)


def resample_linear(samples: np.ndarray, src_rate: int, dst_rate: int = SAMPLE_RATE) -> np.ndarray:
    x = np.asarray(samples, dtype=np.float64).reshape(-1)
    if src_rate == dst_rate or x.size == 0:
        return np.clip(x, -32768, 32767).astype(np.int16)
    duration = x.size / float(src_rate)
    dst_n = max(1, int(round(duration * dst_rate)))
    src_idx = np.linspace(0.0, x.size - 1, dst_n)
    left = np.floor(src_idx).astype(np.int64)
    right = np.minimum(left + 1, x.size - 1)
    frac = src_idx - left
    y = x[left] * (1.0 - frac) + x[right] * frac
    return np.clip(np.rint(y), -32768, 32767).astype(np.int16)
