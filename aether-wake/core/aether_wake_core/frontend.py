"""Deterministic HPF + bounded RMS normalization. No adaptive silence detection."""
from __future__ import annotations

import math
from collections import deque

import numpy as np

from .constants import (
    ABSOLUTE_QUIET_DBFS,
    ATTACK_MS,
    CLIP_ABS,
    FRAME_MS,
    HPF_HZ,
    MAX_GAIN_DB,
    NOISE_GUARD_DB,
    NOISE_WINDOW_S,
    RELEASE_MS,
    SAMPLE_RATE,
    TARGET_RMS_DBFS,
)


def pcm16_rms_dbfs(samples: np.ndarray) -> float:
    if samples.size == 0:
        return -120.0
    x = samples.astype(np.float64)
    rms = math.sqrt(float(np.mean(x * x))) / 32768.0
    if rms <= 1e-12:
        return -120.0
    return 20.0 * math.log10(rms)


def pcm16_peak_dbfs(samples: np.ndarray) -> float:
    if samples.size == 0:
        return -120.0
    peak = float(np.max(np.abs(samples.astype(np.int32)))) / 32768.0
    if peak <= 1e-12:
        return -120.0
    return 20.0 * math.log10(peak)


def clipped_ratio(samples: np.ndarray) -> float:
    if samples.size == 0:
        return 0.0
    return float(np.mean(np.abs(samples.astype(np.int32)) >= CLIP_ABS))


class HighPassFilter:
    """2nd-order Butterworth high-pass at ~80 Hz."""

    def __init__(self, cutoff_hz: float = HPF_HZ, sample_rate: int = SAMPLE_RATE) -> None:
        wc = math.tan(math.pi * cutoff_hz / sample_rate)
        k = math.sqrt(2.0)
        norm = 1.0 / (1.0 + k * wc + wc * wc)
        self.b0 = 1.0 * norm
        self.b1 = -2.0 * norm
        self.b2 = 1.0 * norm
        self.a1 = 2.0 * (wc * wc - 1.0) * norm
        self.a2 = (1.0 - k * wc + wc * wc) * norm
        self.x1 = self.x2 = 0.0
        self.y1 = self.y2 = 0.0

    def process(self, samples: np.ndarray) -> np.ndarray:
        x = samples.astype(np.float64)
        y = np.empty_like(x)
        b0, b1, b2, a1, a2 = self.b0, self.b1, self.b2, self.a1, self.a2
        x1, x2, y1, y2 = self.x1, self.x2, self.y1, self.y2
        for i, xn in enumerate(x):
            yn = b0 * xn + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            y[i] = yn
            x2, x1 = x1, xn
            y2, y1 = y1, yn
        self.x1, self.x2, self.y1, self.y2 = x1, x2, y1, y2
        return y


class FrontEnd:
    def __init__(self) -> None:
        self.hpf = HighPassFilter()
        self.gain_db = 0.0
        self.noise_floor_dbfs = -60.0
        self._slow_rms_dbfs = None
        self._noise_hist: deque[float] = deque(maxlen=max(1, int(NOISE_WINDOW_S * 1000 / FRAME_MS)))
        attack = math.exp(-1.0 / max(1.0, ATTACK_MS / FRAME_MS))
        release = math.exp(-1.0 / max(1.0, RELEASE_MS / FRAME_MS))
        self._attack = attack
        self._release = release
        self.last_rms_dbfs = -120.0
        self.last_peak_dbfs = -120.0
        self.last_snr_db = 0.0
        self.last_clipped = False
        self.clipped_windows = 0

    def process(self, raw_pcm16: np.ndarray) -> np.ndarray:
        raw = np.asarray(raw_pcm16, dtype=np.int16).reshape(-1)
        self.last_rms_dbfs = pcm16_rms_dbfs(raw)
        self.last_peak_dbfs = pcm16_peak_dbfs(raw)
        ratio = clipped_ratio(raw)
        self.last_clipped = ratio >= 0.02
        if self.last_clipped:
            self.clipped_windows += 1

        self._noise_hist.append(self.last_rms_dbfs)
        # Slow minimum-statistics style floor: 20th percentile of recent frames.
        ordered = sorted(self._noise_hist)
        idx = max(0, int(0.20 * (len(ordered) - 1)))
        self.noise_floor_dbfs = ordered[idx]
        self.last_snr_db = self.last_rms_dbfs - self.noise_floor_dbfs

        filtered = self.hpf.process(raw)
        # Slow envelope (~200 ms) so consonant frames inside normal speech are
        # not slammed with +15 dB and remapped onto confusable paths.
        if self.last_rms_dbfs >= ABSOLUTE_QUIET_DBFS:
            if self._slow_rms_dbfs is None or self.last_rms_dbfs > self._slow_rms_dbfs + 6.0:
                # Fast attack on speech onset so leading silence cannot keep the
                # envelope "quiet" and over-boost the first syllable of ACE.
                self._slow_rms_dbfs = self.last_rms_dbfs
            else:
                self._slow_rms_dbfs = 0.85 * self._slow_rms_dbfs + 0.15 * self.last_rms_dbfs
        elif self._slow_rms_dbfs is None:
            self._slow_rms_dbfs = self.last_rms_dbfs
        desired = 0.0
        near_floor = self.last_rms_dbfs <= (self.noise_floor_dbfs + NOISE_GUARD_DB)
        too_quiet = self.last_rms_dbfs < ABSOLUTE_QUIET_DBFS
        # Boost only sustained quiet speech. Normal-level onsets must not be
        # slammed with gain or ACE is remapped onto pace/base confusable paths.
        quiet_speech = (
            self._slow_rms_dbfs is not None
            and -42.0 <= self.last_rms_dbfs < -26.0
            and self._slow_rms_dbfs < -28.0
        )
        if not near_floor and not too_quiet and quiet_speech:
            desired = TARGET_RMS_DBFS - self._slow_rms_dbfs
            desired = max(0.0, min(MAX_GAIN_DB, desired))
        if self.last_rms_dbfs > -24.0:
            desired = 0.0
        coeff = self._attack if desired > self.gain_db else self._release
        if desired == 0.0 and self.gain_db > 0.0:
            coeff = self._attack  # drop leftover onset gain quickly once speech is loud
        self.gain_db = coeff * self.gain_db + (1.0 - coeff) * desired

        gain_lin = 10.0 ** (self.gain_db / 20.0)
        boosted = np.clip(filtered * gain_lin, -32768, 32767).astype(np.int16)
        return boosted
