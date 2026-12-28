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
from wasapi_policy import decorate_device_choices, is_default_selection, open_endpoint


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

    def open(self) -> None:
        if self.backend is None:
            if os.name != "nt":
                raise WasapiUnavailable("WASAPI is available only on Windows")
            from wasapi_ctypes import CtypesWasapiBackend, list_capture_devices

            self.backend = CtypesWasapiBackend()
            selected_id = self.device_id
            selected_label = self.device_name or "Default"
            if not is_default_selection(selected_id) and not is_default_selection(selected_label):
                if not selected_id:
                    selected_id = self._resolve_id(selected_label, list_capture_devices())
            elif is_default_selection(selected_label) and is_default_selection(selected_id):
                selected_id = None
            self.device_id = selected_id
        else:
            selected_id = self.device_id
            selected_label = self.device_name or "Default"
            if is_default_selection(selected_id) and is_default_selection(selected_label):
                selected_id = None
            elif not selected_id and not is_default_selection(selected_label):
                # Tests pass an explicit ID. A leftover friendly name without an ID
                # is treated as a selected device that cannot be opened.
                selected_id = selected_label

        self._mic_backend = self.backend
        self._mic = open_endpoint(
            self.backend,
            selection_id=selected_id,
            selection_label=selected_label if selected_id else "Default",
            loopback=False,
        )
        # Loopback uses a fresh backend instance on Windows so enumerator state
        # is independent. Mock backends can be reused.
        loop_backend = self.backend
        if os.name == "nt" and self.backend.__class__.__name__ == "CtypesWasapiBackend":
            from wasapi_ctypes import CtypesWasapiBackend

            loop_backend = CtypesWasapiBackend()
        self._loop = open_endpoint(
            loop_backend,
            selection_id=None,
            selection_label="Default loopback",
            loopback=True,
        )
        self.mic_open = True
        self.loopback_open = True
        self.sample_rate = int(self._mic.sample_rate)

    def _resolve_id(self, label: str, devices: list[dict]) -> str:
        matches = [item for item in devices if item.get("label") == label or item.get("id") == label]
        if len(matches) == 1:
            return str(matches[0]["id"])
        if len(matches) > 1:
            raise WasapiDeviceError(label, "GetDevice", 0x80070057, device_id=None, selected=True)
        # Do not fall back to default when the selected label is missing.
        raise WasapiDeviceError(label, "GetDevice", 0x80070490, device_id=None, selected=True)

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


def list_decorated_capture_devices() -> list[dict]:
    if os.name != "nt":
        return []
    from wasapi_ctypes import list_capture_devices

    return decorate_device_choices(
        [{"id": item.get("id"), "name": item.get("name")} for item in list_capture_devices()]
    )
