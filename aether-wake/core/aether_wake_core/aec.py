"""SpeexDSP AEC + NCC / loopback-energy self-playback suppression."""
from __future__ import annotations

import ctypes
import math
import os
from collections import deque
from pathlib import Path
from typing import Optional

import numpy as np

from .constants import (
    AEC_FILTER_SAMPLES,
    ECHO_CORR_THRESHOLD,
    FRAME_SAMPLES,
    LOOPBACK_ACTIVE_DBFS,
    NCC_MAX_LAG_MS,
    NCC_WINDOW_MS,
    PLAYBACK_HANGOVER_MS,
    SAMPLE_RATE,
)
from .frontend import pcm16_rms_dbfs


def _load_speexdsp() -> Optional[ctypes.CDLL]:
    candidates = []
    if os.name == "nt":
        candidates.extend(["libspeexdsp.dll", "speexdsp.dll"])
    else:
        candidates.extend(
            [
                "libspeexdsp.so.1",
                "libspeexdsp.so",
                "/usr/lib/x86_64-linux-gnu/libspeexdsp.so.1",
            ]
        )
    env = os.environ.get("AETHER_SPEEXDSP_LIB")
    if env:
        candidates.insert(0, env)
    for name in candidates:
        try:
            lib = ctypes.CDLL(name)
            lib.speex_echo_state_init.restype = ctypes.c_void_p
            lib.speex_echo_state_init.argtypes = [ctypes.c_int, ctypes.c_int]
            lib.speex_echo_cancellation.argtypes = [
                ctypes.c_void_p,
                ctypes.POINTER(ctypes.c_int16),
                ctypes.POINTER(ctypes.c_int16),
                ctypes.POINTER(ctypes.c_int16),
            ]
            lib.speex_echo_state_destroy.argtypes = [ctypes.c_void_p]
            lib.speex_echo_ctl.argtypes = [ctypes.c_void_p, ctypes.c_int, ctypes.c_void_p]
            return lib
        except OSError:
            continue
    return None


class SpeexAEC:
    SPEEX_ECHO_SET_SAMPLING_RATE = 24

    def __init__(self, frame_size: int = FRAME_SAMPLES, filter_length: int = AEC_FILTER_SAMPLES) -> None:
        self.frame_size = frame_size
        self.filter_length = filter_length
        self._lib = _load_speexdsp()
        self._state = None
        self.available = self._lib is not None
        if self._lib is not None:
            self._state = self._lib.speex_echo_state_init(frame_size, filter_length)
            rate = ctypes.c_int(SAMPLE_RATE)
            self._lib.speex_echo_ctl(self._state, self.SPEEX_ECHO_SET_SAMPLING_RATE, ctypes.byref(rate))

    def process(self, mic: np.ndarray, ref: np.ndarray) -> np.ndarray:
        mic_i = np.asarray(mic, dtype=np.int16).reshape(-1)
        ref_i = np.asarray(ref, dtype=np.int16).reshape(-1)
        if mic_i.size != self.frame_size:
            return mic_i
        if ref_i.size != self.frame_size:
            padded = np.zeros(self.frame_size, dtype=np.int16)
            padded[: min(self.frame_size, ref_i.size)] = ref_i[: self.frame_size]
            ref_i = padded
        if not self.available or not self._state:
            return mic_i
        out = np.zeros(self.frame_size, dtype=np.int16)
        self._lib.speex_echo_cancellation(
            self._state,
            mic_i.ctypes.data_as(ctypes.POINTER(ctypes.c_int16)),
            ref_i.ctypes.data_as(ctypes.POINTER(ctypes.c_int16)),
            out.ctypes.data_as(ctypes.POINTER(ctypes.c_int16)),
        )
        return out

    def close(self) -> None:
        if self._lib is not None and self._state:
            self._lib.speex_echo_state_destroy(self._state)
            self._state = None


def _ncc(a: np.ndarray, b: np.ndarray) -> float:
    if a.size == 0 or b.size == 0 or a.size != b.size:
        return 0.0
    x = a.astype(np.float64)
    y = b.astype(np.float64)
    x -= x.mean()
    y -= y.mean()
    denom = math.sqrt(float(np.dot(x, x) * np.dot(y, y)))
    if denom <= 1e-9:
        return 0.0
    return float(np.dot(x, y) / denom)


class PlaybackSuppressor:
    def __init__(self, enabled: bool = True, strict_mute: bool = False) -> None:
        self.enabled = enabled
        self.strict_mute = strict_mute
        self.aec = SpeexAEC()
        self.window = int(SAMPLE_RATE * NCC_WINDOW_MS / 1000)
        self.max_lag = int(SAMPLE_RATE * NCC_MAX_LAG_MS / 1000)
        self._mic_hist: deque[int] = deque(maxlen=self.window + self.max_lag)
        self._ref_hist: deque[int] = deque(maxlen=self.window + self.max_lag)
        self.loopback_dbfs = -120.0
        self.echo_corr = 0.0
        self.active = False
        self._hangover_ms = 0
        self.speex_available = self.aec.available

    def reset(self) -> None:
        self._mic_hist.clear()
        self._ref_hist.clear()
        self.active = False
        self._hangover_ms = 0
        self.echo_corr = 0.0
        self.loopback_dbfs = -120.0

    def process(self, mic_frame: np.ndarray, ref_frame: Optional[np.ndarray], frame_ms: int = 20) -> np.ndarray:
        mic = np.asarray(mic_frame, dtype=np.int16).reshape(-1)
        if not self.enabled or ref_frame is None:
            self.active = False
            self.loopback_dbfs = -120.0
            self.echo_corr = 0.0
            return mic

        ref = np.asarray(ref_frame, dtype=np.int16).reshape(-1)
        cleaned = self.aec.process(mic, ref) if mic.size == FRAME_SAMPLES else mic
        self.loopback_dbfs = pcm16_rms_dbfs(ref)
        self._mic_hist.extend(int(v) for v in mic.tolist())
        self._ref_hist.extend(int(v) for v in ref.tolist())
        self.echo_corr = self._lag_ncc()

        loopback_hot = self.loopback_dbfs >= LOOPBACK_ACTIVE_DBFS
        correlated = self.echo_corr >= ECHO_CORR_THRESHOLD
        trigger = loopback_hot and (correlated or self.strict_mute)
        if trigger:
            self.active = True
            self._hangover_ms = PLAYBACK_HANGOVER_MS
        elif self._hangover_ms > 0:
            self._hangover_ms -= frame_ms
            self.active = True
        else:
            self.active = False
        return cleaned

    def _lag_ncc(self) -> float:
        if len(self._mic_hist) < self.window or len(self._ref_hist) < self.window:
            return 0.0
        mic = np.fromiter(self._mic_hist, dtype=np.int16)
        ref = np.fromiter(self._ref_hist, dtype=np.int16)
        mic_win = mic[-self.window :]
        best = 0.0
        max_lag = min(self.max_lag, max(0, ref.size - self.window))
        for lag in range(0, max_lag + 1, 8):
            start = ref.size - self.window - lag
            if start < 0:
                break
            ref_win = ref[start : start + self.window]
            best = max(best, abs(_ncc(mic_win, ref_win)))
        return best

    def close(self) -> None:
        self.aec.close()
