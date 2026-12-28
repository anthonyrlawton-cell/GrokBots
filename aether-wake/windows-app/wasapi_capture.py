"""Windows WASAPI capture + loopback. Imported only on Windows live mode.

On non-Windows hosts this module refuses to open devices. The Linux CI path
uses --mic / --playback-ref WAV feeding instead.
"""
from __future__ import annotations

import os
import sys
from typing import Optional

import numpy as np


class WasapiUnavailable(RuntimeError):
    pass


class WasapiSession:
    """Opt-in capture session. Constructing this class does not open devices."""

    def __init__(self, device_name: str = "Default") -> None:
        self.mic_open = False
        self.loopback_open = False
        self.sample_rate = 16000
        self.device_name = device_name or "Default"
        self._mic = None
        self._loop = None

    def open(self) -> None:
        if os.name != "nt":
            raise WasapiUnavailable("WASAPI is available only on Windows")
        # Prefer a ctypes WASAPI path so the app does not require paid SDKs.
        self._open_ctypes_wasapi()

    def _open_ctypes_wasapi(self) -> None:
        # Device open is deferred to a dedicated Windows helper so Linux CI
        # never touches audio hardware. The helper is implemented with COM
        # IAudioClient / AUDCLNT_STREAMFLAGS_LOOPBACK.
        from wasapi_ctypes import list_capture_devices, open_capture, open_default_loopback

        device_id = None
        selected = (self.device_name or "Default").strip()
        if selected and selected not in ("Default", "default"):
            for item in list_capture_devices():
                if item.get("name") == selected or item.get("id") == selected:
                    device_id = item.get("id")
                    break
        self._mic = open_capture(device_id)
        self._loop = open_default_loopback()
        self.mic_open = True
        self.loopback_open = True
        self.sample_rate = int(self._mic.sample_rate)

    def read_frames(self, frame_samples_16k: int = 320) -> tuple[np.ndarray, Optional[np.ndarray]]:
        if not self.mic_open:
            raise WasapiUnavailable("microphone is closed")
        mic = self._mic.read_16k(frame_samples_16k)
        ref = self._loop.read_16k(frame_samples_16k) if self.loopback_open else None
        return mic, ref

    def close(self) -> None:
        if self._mic is not None:
            self._mic.close()
        if self._loop is not None:
            self._loop.close()
        self._mic = None
        self._loop = None
        self.mic_open = False
        self.loopback_open = False
