"""Mock COM/WASAPI backend for Linux CI tests. Never opens real audio devices."""
from __future__ import annotations

import ctypes
from typing import Any, Optional

import numpy as np

from wasapi_decode import decode_capture_pointer, decode_wasapi_frames, parse_mix_format_bytes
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
        self._packets: dict[int, int] = {}
        self.released: list[str] = []
        self.mix = {
            "format_tag": 1,
            "sample_rate": 16000,
            "channels": 1,
            "bits": 16,
            "valid_bits": 16,
            "block_align": 2,
            "is_float": False,
            "subtype_known": True,
        }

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
        return dict(self.mix)

    def store_mix(self, mix: dict) -> None:
        self.mix = dict(mix)

    def initialize(self, client: Any, mix: dict, loopback: bool) -> None:
        if self.fail_step == "Initialize":
            raise MockHrError(self.fail_hr, "Initialize")

    def get_capture_service(self, client: Any) -> Any:
        if self.fail_step == "GetService":
            raise MockHrError(self.fail_hr, "GetService")
        return {"kind": "capture", "client": client, "mix": dict(self.mix)}

    def start(self, client: Any) -> None:
        if self.fail_step == "Start":
            raise MockHrError(self.fail_hr, "Start")
        self._started = True

    def get_next_packet_size(self, capture: Any) -> int:
        if self.fail_read_step == "GetNextPacketSize":
            raise MockHrError(self.fail_read_hr, "GetNextPacketSize")
        key = id(capture)
        seen = self._packets.get(key, 0)
        self._packets[key] = seen + 1
        return 320 if seen == 0 else 0

    def get_buffer(self, capture: Any) -> tuple[np.ndarray, int]:
        if self.fail_read_step == "GetBuffer":
            raise MockHrError(self.fail_read_hr, "GetBuffer")
        frames = 320
        mix = capture.get("mix", self.mix) if isinstance(capture, dict) else self.mix
        block_align = int(mix.get("block_align") or 2)
        raw = b"\x00" * (frames * max(1, block_align))
        pcm = decode_wasapi_frames(raw, frames, 0, mix)
        return pcm, frames

    def release_buffer(self, capture: Any, frames: int) -> None:
        return None

    def stop(self, client: Any) -> None:
        self._started = False

    def close_stream(self, stream: Any) -> None:
        self.release_partial(getattr(stream, "device", None), getattr(stream, "client", None), getattr(stream, "capture", None))

    def release_partial(self, device: Any, client: Any, capture: Any) -> None:
        if capture is not None:
            self.released.append("capture")
        if client is not None:
            self.released.append("client")
        if device is not None:
            self.released.append("device")
        self.released.append("enumerator")


def build_extensible_float32_stereo_48k() -> bytes:
    """WAVEFORMATEXTENSIBLE bytes for 48 kHz float32 stereo."""
    channels = 2
    rate = 48000
    bits = 32
    block_align = channels * (bits // 8)
    avg = rate * block_align
    header = (
        (0xFFFE).to_bytes(2, "little")
        + channels.to_bytes(2, "little")
        + rate.to_bytes(4, "little")
        + avg.to_bytes(4, "little")
        + block_align.to_bytes(2, "little")
        + bits.to_bytes(2, "little")
        + (22).to_bytes(2, "little")
        + bits.to_bytes(2, "little")
        + (0x3).to_bytes(4, "little")
        + bytes.fromhex("0300000000001000800000aa00389b71")
    )
    return header


class FakeCtypesWasapiBackend(MockWasapiBackend):
    """Mirrors the real ctypes GetBuffer contract: raw pointer + mix-format bytes."""

    def __init__(self, amplitude: float = 0.25) -> None:
        super().__init__()
        self.amplitude = float(amplitude)
        self.mix_bytes = build_extensible_float32_stereo_48k()
        self.mix = parse_mix_format_bytes(self.mix_bytes)
        self.packet_frames = 960
        self._buffers: dict[int, Any] = {}
        self.decoded_packets = 0

    def get_mix_format(self, client: Any) -> dict:
        if self.fail_step == "GetMixFormat":
            raise MockHrError(self.fail_hr, "GetMixFormat")
        return dict(self.mix)

    def get_next_packet_size(self, capture: Any) -> int:
        if self.fail_read_step == "GetNextPacketSize":
            raise MockHrError(self.fail_read_hr, "GetNextPacketSize")
        key = id(capture)
        seen = self._packets.get(key, 0)
        self._packets[key] = seen + 1
        return self.packet_frames if seen == 0 else 0

    def get_buffer(self, capture: Any) -> tuple[np.ndarray, int]:
        if self.fail_read_step == "GetBuffer":
            raise MockHrError(self.fail_read_hr, "GetBuffer")
        frames = self.packet_frames
        mix = capture.get("mix", self.mix) if isinstance(capture, dict) else self.mix
        channels = int(mix["channels"])
        samples = np.full(frames * channels, self.amplitude, dtype="<f4")
        raw = samples.tobytes()
        buf = (ctypes.c_ubyte * len(raw)).from_buffer_copy(raw)
        self._buffers[id(capture)] = buf
        ptr = ctypes.cast(buf, ctypes.POINTER(ctypes.c_ubyte))
        pcm = decode_capture_pointer(ptr, frames, 0, mix)
        self.decoded_packets += 1
        return pcm, frames
