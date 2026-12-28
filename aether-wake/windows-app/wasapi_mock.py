"""Mock COM/WASAPI backend for Linux CI tests. Never opens real audio devices."""
from __future__ import annotations

from typing import Any, Optional

import numpy as np

from wasapi_errors import AUDCLNT_E_DEVICE_INVALIDATED, WasapiDeviceError


class MockHrError(Exception):
    def __init__(self, hr: int, step: str = "") -> None:
        self.hr = int(hr) & 0xFFFFFFFF
        self.step = step
        super().__init__(f"{step} hr=0x{self.hr:08X}")


class MockWasapiBackend:
    def __init__(self) -> None:
        self.default_opened = False
        self.default_loopback_opened = False
        self.selected_opened_ids: list[str] = []
        self.default_open_count = 0
        self.get_device_calls: list[str] = []
        self.fail_get_device: Optional[int] = None
        self.fail_step: Optional[str] = None
        self.fail_hr: int = 0x80070005
        self.fail_read_step: Optional[str] = None
        self.fail_read_hr: int = AUDCLNT_E_DEVICE_INVALIDATED
        self.devices = {
            "{mic-usb-aaaa1111}": "USB Microphone",
            "{mic-usb-bbbb2222}": "USB Microphone",
            "{mic-realtek-cccc3333}": "Microphone (Realtek)",
        }
        self.freed_ids: list[str] = []
        self._started = False
        self._reads = 0

    def create_enumerator(self) -> Any:
        return "enumerator"

    def list_capture_devices(self) -> list[dict]:
        listed = []
        for device_id, name in self.devices.items():
            # Simulate GetId allocation + CoTaskMemFree.
            allocated = device_id
            listed.append({"id": allocated, "name": name})
            self.freed_ids.append(allocated)
        return listed

    def get_device(self, device_id: str) -> Any:
        self.get_device_calls.append(device_id)
        if self.fail_get_device is not None:
            raise MockHrError(self.fail_get_device, "GetDevice")
        if device_id not in self.devices:
            raise MockHrError(0x80070490, "GetDevice")
        self.selected_opened_ids.append(device_id)
        return {"id": device_id, "kind": "selected"}

    def get_default_endpoint(self, capture: bool) -> Any:
        if capture:
            self.default_opened = True
            self.default_open_count += 1
            return {"id": "{default-capture}", "kind": "default-capture"}
        self.default_loopback_opened = True
        return {"id": "{default-render}", "kind": "default-render"}

    def activate_client(self, device: Any) -> Any:
        if self.fail_step == "Activate":
            raise MockHrError(self.fail_hr, "Activate")
        return {"device": device, "kind": "client"}

    def get_mix_format(self, client: Any) -> dict:
        if self.fail_step == "GetMixFormat":
            raise MockHrError(self.fail_hr, "GetMixFormat")
        return {"sample_rate": 16000, "channels": 1, "bits": 16, "is_float": False}

    def initialize(self, client: Any, mix: dict, loopback: bool) -> None:
        if self.fail_step == "Initialize":
            raise MockHrError(self.fail_hr, "Initialize")

    def get_capture_service(self, client: Any) -> Any:
        if self.fail_step == "GetService":
            raise MockHrError(self.fail_hr, "GetService")
        return {"kind": "capture", "client": client}

    def start(self, client: Any) -> None:
        if self.fail_step == "Start":
            raise MockHrError(self.fail_hr, "Start")
        self._started = True

    def get_next_packet_size(self, capture: Any) -> int:
        if self.fail_read_step == "GetNextPacketSize":
            raise MockHrError(self.fail_read_hr, "GetNextPacketSize")
        self._reads += 1
        return 320 if self._reads == 1 else 0

    def get_buffer(self, capture: Any) -> tuple[np.ndarray, int]:
        if self.fail_read_step == "GetBuffer":
            raise MockHrError(self.fail_read_hr, "GetBuffer")
        return np.zeros(320, dtype=np.int16), 320

    def release_buffer(self, capture: Any, frames: int) -> None:
        return None

    def stop(self, client: Any) -> None:
        self._started = False

    def close_stream(self, stream: Any) -> None:
        return None
