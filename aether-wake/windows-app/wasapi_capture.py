"""Windows WASAPI capture + loopback. Imported only on Windows live mode.

On non-Windows hosts this module refuses to open devices unless a mock
backend is injected for tests. The Linux CI path uses --mic / --playback-ref
WAV feeding instead.
"""
from __future__ import annotations

import os
from typing import Optional

import numpy as np

from wasapi_errors import WasapiDeviceError
from wasapi_policy import decorate_device_choices, open_endpoint, resolve_capture_selection


class WasapiUnavailable(RuntimeError):
    pass


class WasapiSession:
    """Opt-in capture session. Constructing this class does not open devices."""

    def __init__(
        self,
        device_name: str = "Default",
        device_id: Optional[str] = None,
        backend=None,
    ) -> None:
        self.mic_open = False
        self.loopback_open = False
        self.sample_rate = 16000
        self.device_name = device_name or "Default"
        self.device_id = device_id
        self.backend = backend
        self._mic = None
        self._loop = None
        self._loop_backend = None

    def _enumerated_devices(self) -> list[dict]:
        if self.backend is not None and hasattr(self.backend, "list_capture_devices"):
            return list(self.backend.list_capture_devices())
        if os.name == "nt":
            from wasapi_ctypes import list_capture_devices

            return list_capture_devices()
        return []

    def open(self) -> None:
        if self.backend is None:
            if os.name != "nt":
                raise WasapiUnavailable("WASAPI is available only on Windows")
            from wasapi_ctypes import CtypesWasapiBackend

            self.backend = CtypesWasapiBackend()

        selected_id, selected_label = resolve_capture_selection(
            self.device_name,
            self.device_id,
            self._enumerated_devices(),
        )
        self.device_id = selected_id
        self.device_name = selected_label

        self._mic = open_endpoint(
            self.backend,
            selection_id=selected_id,
            selection_label=selected_label,
            loopback=False,
        )
        loop_backend = self.backend
        if os.name == "nt" and self.backend.__class__.__name__ == "CtypesWasapiBackend":
            from wasapi_ctypes import CtypesWasapiBackend

            loop_backend = CtypesWasapiBackend()
        self._loop_backend = loop_backend
        self._loop = open_endpoint(
            loop_backend,
            selection_id=None,
            selection_label="Default loopback",
            loopback=True,
        )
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
        self._loop_backend = None
        self.mic_open = False
        self.loopback_open = False


def list_decorated_capture_devices() -> list[dict]:
    if os.name != "nt":
        return []
    from wasapi_ctypes import list_capture_devices

    return decorate_device_choices(
        [{"id": item.get("id"), "name": item.get("name")} for item in list_capture_devices()]
    )
