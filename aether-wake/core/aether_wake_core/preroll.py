"""Bounded 2,000 ms pre-roll ring buffer. Allocated once; zero per-frame heap growth."""
from __future__ import annotations

import numpy as np

from .constants import FRAME_SAMPLES, PREROLL_MS_DEFAULT, PREROLL_SAMPLES, SAMPLE_RATE


class PreRollBuffer:
    def __init__(self, capacity_ms: int = PREROLL_MS_DEFAULT) -> None:
        self.capacity_samples = int(SAMPLE_RATE * capacity_ms / 1000)
        self.capacity_ms = capacity_ms
        self._buf = np.zeros(self.capacity_samples, dtype=np.int16)
        self._write = 0
        self._filled = 0
        self.dropped_frames = 0
        self.total_samples_written = 0

    def push(self, frame: np.ndarray) -> None:
        samples = np.asarray(frame, dtype=np.int16).reshape(-1)
        n = samples.size
        if n == 0:
            return
        if n > self.capacity_samples:
            samples = samples[-self.capacity_samples :]
            n = samples.size
        end = self._write + n
        if end <= self.capacity_samples:
            self._buf[self._write : end] = samples
        else:
            first = self.capacity_samples - self._write
            self._buf[self._write :] = samples[:first]
            self._buf[: n - first] = samples[first:]
        self._write = (self._write + n) % self.capacity_samples
        self._filled = min(self.capacity_samples, self._filled + n)
        self.total_samples_written += n

    def snapshot(self) -> np.ndarray:
        if self._filled == 0:
            return np.zeros(0, dtype=np.int16)
        if self._filled < self.capacity_samples:
            return self._buf[: self._filled].copy()
        return np.concatenate((self._buf[self._write :], self._buf[: self._write]))

    @property
    def retained_ms(self) -> int:
        return int(round(1000.0 * self._filled / SAMPLE_RATE))

    @property
    def fill_percent(self) -> float:
        return 100.0 * self._filled / float(self.capacity_samples)

    def trigger_offset_ms(self, trigger_start_sample_abs: int) -> int:
        """Offset from the start of the retained pre-roll to the ACE onset."""
        retained = self._filled
        buffer_start_abs = max(0, self.total_samples_written - retained)
        offset_samples = max(0, trigger_start_sample_abs - buffer_start_abs)
        offset_samples = min(offset_samples, retained)
        return int(round(1000.0 * offset_samples / SAMPLE_RATE))

    def window_for_span(self, start_sample_abs: int, end_sample_abs: int) -> np.ndarray:
        snap = self.snapshot()
        retained = snap.size
        buffer_start_abs = max(0, self.total_samples_written - retained)
        start = max(0, start_sample_abs - buffer_start_abs)
        end = min(retained, max(start, end_sample_abs - buffer_start_abs))
        return snap[start:end]
