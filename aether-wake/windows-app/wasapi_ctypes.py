"""Windows WASAPI shared-mode capture and render-loopback via ctypes COM.

Microphone and loopback handles are opened only when open_*() is called.
Importing this module does not touch audio devices.
A user-selected capture endpoint is opened only by ID and never falls back
to the default device.
"""
from __future__ import annotations

import os
from ctypes import (
    HRESULT,
    POINTER,
    Structure,
    byref,
    c_uint32,
    c_uint64,
    c_void_p,
    c_wchar_p,
    cast,
    windll,
    WINFUNCTYPE,
    c_int,
    c_long,
)
from ctypes import c_ubyte
from ctypes.wintypes import DWORD, WORD, UINT

BYTE = c_ubyte
from typing import Any, Optional

import numpy as np

from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "core"))
from aether_wake_core.resample import resample_linear, to_mono_pcm16  # noqa: E402

from wasapi_errors import WasapiDeviceError  # noqa: E402
from wasapi_policy import OpenedStream, open_endpoint  # noqa: E402

AUDCLNT_SHAREMODE_SHARED = 0
AUDCLNT_STREAMFLAGS_LOOPBACK = 0x00020000
CLSCTX_ALL = 23
COINIT_MULTITHREADED = 0x0
eRender = 0
eCapture = 1
eConsole = 0
WAVE_FORMAT_PCM = 1
WAVE_FORMAT_IEEE_FLOAT = 3
WAVE_FORMAT_EXTENSIBLE = 0xFFFE

ole32 = windll.ole32 if os.name == "nt" else None


class GUID(Structure):
    _fields_ = [
        ("Data1", DWORD),
        ("Data2", WORD),
        ("Data3", WORD),
        ("Data4", BYTE * 8),
    ]

    def __init__(self, guid: str = "") -> None:
        super().__init__()
        if guid:
            ole32.CLSIDFromString(c_wchar_p(guid), byref(self))


class WAVEFORMATEX(Structure):
    _fields_ = [
        ("wFormatTag", WORD),
        ("nChannels", WORD),
        ("nSamplesPerSec", DWORD),
        ("nAvgBytesPerSec", DWORD),
        ("nBlockAlign", WORD),
        ("wBitsPerSample", WORD),
        ("cbSize", WORD),
    ]


def _vtbl(punk, index, restype, *argtypes):
    func = WINFUNCTYPE(restype, c_void_p, *argtypes)(cast(punk, POINTER(c_void_p))[0][index])
    return func


DEVICE_STATE_ACTIVE = 0x00000001
STGM_READ = 0


class PROPERTYKEY(Structure):
    _fields_ = [("fmtid", GUID), ("pid", DWORD)]


class PROPVARIANT(Structure):
    _fields_ = [
        ("vt", WORD),
        ("wReserved1", WORD),
        ("wReserved2", WORD),
        ("wReserved3", WORD),
        ("data", c_void_p),
        ("pad", c_void_p),
    ]


class CtypesHrError(Exception):
    def __init__(self, hr: int, step: str) -> None:
        self.hr = int(hr) & 0xFFFFFFFF
        self.step = step
        super().__init__(f"{step} failed hr=0x{self.hr:08X}")


def _create_enumerator():
    ole32.CoInitializeEx(None, COINIT_MULTITHREADED)
    enumerator = c_void_p()
    clsid = GUID("{BCDE0395-E52F-467C-8E3D-C4579291692E}")
    iid_enum = GUID("{A95664D2-9614-4F35-A746-DE8DB63617E6}")
    hr = ole32.CoCreateInstance(byref(clsid), None, CLSCTX_ALL, byref(iid_enum), byref(enumerator))
    if hr:
        raise CtypesHrError(hr, "CoCreateInstance")
    return enumerator


def _release(punk) -> None:
    if punk:
        try:
            release = _vtbl(punk, 2, c_long)
            release(punk)
        except Exception:
            pass


def list_capture_devices() -> list[dict]:
    """Return Windows capture endpoints as {id, name, label}. Empty on non-Windows."""
    if os.name != "nt":
        return []
    enumerator = _create_enumerator()
    devices: list[dict] = []
    collection = c_void_p()
    try:
        enum_eps = _vtbl(enumerator, 3, HRESULT, c_int, DWORD, POINTER(c_void_p))
        hr = enum_eps(enumerator, eCapture, DEVICE_STATE_ACTIVE, byref(collection))
        if hr:
            return devices
        get_count = _vtbl(collection, 3, HRESULT, POINTER(c_uint32))
        item = _vtbl(collection, 4, HRESULT, c_uint32, POINTER(c_void_p))
        count = c_uint32(0)
        get_count(collection, byref(count))
        for i in range(int(count.value)):
            dev = c_void_p()
            if item(collection, i, byref(dev)):
                continue
            get_id = _vtbl(dev, 5, HRESULT, POINTER(c_wchar_p))
            dev_id = c_wchar_p()
            allocated = None
            try:
                hr_id = get_id(dev, byref(dev_id))
                if hr_id == 0 and dev_id.value:
                    allocated = dev_id.value
                    name = _device_friendly_name(dev) or allocated
                    devices.append({"id": allocated, "name": name})
            finally:
                if dev_id:
                    ole32.CoTaskMemFree(dev_id)
                _release(dev)
        _release(collection)
    finally:
        _release(enumerator)
    return devices


def _device_friendly_name(device) -> str:
    store = c_void_p()
    open_store = _vtbl(device, 4, HRESULT, DWORD, POINTER(c_void_p))
    if open_store(device, STGM_READ, byref(store)):
        return ""
    key = PROPERTYKEY()
    key.fmtid = GUID("{A45C254E-DF1C-4EFD-8020-67D146A850E0}")
    key.pid = 14
    get_value = _vtbl(store, 5, HRESULT, POINTER(PROPERTYKEY), POINTER(PROPVARIANT))
    pv = PROPVARIANT()
    name = ""
    if get_value(store, byref(key), byref(pv)) == 0 and pv.data:
        name = c_wchar_p(pv.data).value or ""
    _release(store)
    return name


class CtypesWasapiBackend:
    """Real Windows COM backend used by the shared open/read policy."""

    def __init__(self) -> None:
        if os.name != "nt":
            raise RuntimeError("WASAPI ctypes backend requires Windows")
        self.default_opened = False
        self.selected_opened_ids: list[str] = []
        self._enumerator = c_void_p()
        self._mix_ptr = None
        self._device = c_void_p()

    def create_enumerator(self) -> Any:
        if self._enumerator:
            return self._enumerator
        self._enumerator = _create_enumerator()
        return self._enumerator

    def get_device(self, device_id: str) -> Any:
        device = c_void_p()
        get_device = _vtbl(self._enumerator, 5, HRESULT, c_wchar_p, POINTER(c_void_p))
        hr = get_device(self._enumerator, device_id, byref(device))
        if hr:
            raise CtypesHrError(hr, "GetDevice")
        self.selected_opened_ids.append(device_id)
        self._device = device
        return device

    def get_default_endpoint(self, capture: bool) -> Any:
        device = c_void_p()
        data_flow = eCapture if capture else eRender
        get_default = _vtbl(self._enumerator, 4, HRESULT, c_int, c_int, POINTER(c_void_p))
        hr = get_default(self._enumerator, data_flow, eConsole, byref(device))
        if hr:
            raise CtypesHrError(hr, "GetDefaultAudioEndpoint")
        self.default_opened = True
        self._device = device
        return device

    def activate_client(self, device: Any) -> Any:
        client = c_void_p()
        iid_client = GUID("{1CB9AD4C-DBFA-4c32-B178-C2F568A703B2}")
        activate = _vtbl(device, 3, HRESULT, POINTER(GUID), DWORD, c_void_p, POINTER(c_void_p))
        hr = activate(device, byref(iid_client), CLSCTX_ALL, None, byref(client))
        if hr:
            raise CtypesHrError(hr, "Activate")
        return client

    def get_mix_format(self, client: Any) -> dict:
        get_mix = _vtbl(client, 8, HRESULT, POINTER(POINTER(WAVEFORMATEX)))
        mix = POINTER(WAVEFORMATEX)()
        hr = get_mix(client, byref(mix))
        if hr:
            raise CtypesHrError(hr, "GetMixFormat")
        self._mix_ptr = mix
        fmt = mix.contents
        bits = int(fmt.wBitsPerSample)
        return {
            "sample_rate": int(fmt.nSamplesPerSec),
            "channels": int(fmt.nChannels),
            "bits": bits,
            "is_float": fmt.wFormatTag in (WAVE_FORMAT_IEEE_FLOAT, WAVE_FORMAT_EXTENSIBLE) and bits == 32,
            "format_ptr": mix,
        }

    def initialize(self, client: Any, mix: dict, loopback: bool) -> None:
        flags = AUDCLNT_STREAMFLAGS_LOOPBACK if loopback else 0
        initialize = _vtbl(
            client, 3, HRESULT, c_int, DWORD, c_uint64, c_uint64, POINTER(WAVEFORMATEX), c_void_p
        )
        hr = initialize(client, AUDCLNT_SHAREMODE_SHARED, flags, 2_000_000, 0, mix["format_ptr"], None)
        if self._mix_ptr is not None:
            ole32.CoTaskMemFree(self._mix_ptr)
            self._mix_ptr = None
        if hr:
            raise CtypesHrError(hr, "Initialize")

    def get_capture_service(self, client: Any) -> Any:
        capture = c_void_p()
        iid_cap = GUID("{C8ADBD64-E71E-48a0-A4DE-185C395CD317}")
        get_service = _vtbl(client, 14, HRESULT, POINTER(GUID), POINTER(c_void_p))
        hr = get_service(client, byref(iid_cap), byref(capture))
        if hr:
            raise CtypesHrError(hr, "GetService")
        return capture

    def start(self, client: Any) -> None:
        start = _vtbl(client, 10, HRESULT)
        hr = start(client)
        if hr:
            raise CtypesHrError(hr, "Start")

    def get_next_packet_size(self, capture: Any) -> int:
        next_packet = _vtbl(capture, 5, HRESULT, POINTER(c_uint32))
        packet = c_uint32(0)
        hr = next_packet(capture, byref(packet))
        if hr:
            raise CtypesHrError(hr, "GetNextPacketSize")
        return int(packet.value)

    def get_buffer(self, capture: Any) -> tuple[np.ndarray, int]:
        get_buffer = _vtbl(
            capture, 3, HRESULT, POINTER(POINTER(BYTE)), POINTER(c_uint32), POINTER(DWORD), POINTER(c_uint64), POINTER(c_uint64)
        )
        data = POINTER(BYTE)()
        frames = c_uint32(0)
        flags = DWORD(0)
        hr = get_buffer(capture, byref(data), byref(frames), byref(flags), None, None)
        if hr:
            raise CtypesHrError(hr, "GetBuffer")
        n = int(frames.value)
        # Decode is finished by WasapiStream wrapper; return raw placeholder via stored format.
        self._last_raw = (data, n, int(flags.value))
        return np.zeros(0, dtype=np.int16), n

    def release_buffer(self, capture: Any, frames: int) -> None:
        release = _vtbl(capture, 4, HRESULT, c_uint32)
        hr = release(capture, frames)
        if hr:
            raise CtypesHrError(hr, "ReleaseBuffer")

    def stop(self, client: Any) -> None:
        try:
            stop = _vtbl(client, 11, HRESULT)
            stop(client)
        except Exception:
            pass

    def close_stream(self, stream: OpenedStream) -> None:
        for punk in (stream.capture, stream.client, self._device, self._enumerator):
            _release(punk)
        self._enumerator = c_void_p()
        self._device = c_void_p()


class WasapiStream:
    """Compatibility wrapper around the shared open policy."""

    def __init__(
        self,
        loopback: bool = False,
        device_id: Optional[str] = None,
        device_label: str = "Default",
        backend: Optional[CtypesWasapiBackend] = None,
    ) -> None:
        if backend is None and os.name != "nt":
            raise RuntimeError("WASAPI ctypes backend requires Windows")
        self.loopback = loopback
        self.device_id = device_id
        self.device_label = device_label
        self.backend = backend or CtypesWasapiBackend()
        self._stream = open_endpoint(
            self.backend,
            selection_id=device_id,
            selection_label=device_label,
            loopback=loopback,
        )
        self.sample_rate = self._stream.sample_rate
        self.channels = self._stream.channels
        self.bits = self._stream.bits
        self.is_float = self._stream.is_float
        self._opened = True

    def read_available(self) -> np.ndarray:
        if not self._opened:
            raise WasapiDeviceError(self.device_label, "GetNextPacketSize", 0x88890004, self.device_id, True)
        if isinstance(self.backend, CtypesWasapiBackend):
            return self._read_ctypes()
        return self._stream.read_available()

    def _read_ctypes(self) -> np.ndarray:
        chunks: list[np.ndarray] = []
        while True:
            packet = self.backend.get_next_packet_size(self._stream.capture)
            if packet <= 0:
                break
            _pcm, frames = self.backend.get_buffer(self._stream.capture)
            data, n, _flags = self.backend._last_raw
            if n > 0 and data:
                nbytes = n * self.channels * (self.bits // 8)
                raw = np.frombuffer(bytes(cast(data, POINTER(BYTE * nbytes)).contents), dtype=np.uint8)
                chunks.append(self._decode(raw, n))
            self.backend.release_buffer(self._stream.capture, frames)
        if not chunks:
            return np.zeros(0, dtype=np.int16)
        mono = np.concatenate(chunks)
        if self.sample_rate != 16000:
            mono = resample_linear(mono, self.sample_rate, 16000)
        return mono

    def _decode(self, raw: np.ndarray, frames: int) -> np.ndarray:
        if self.is_float:
            f = np.frombuffer(raw.tobytes(), dtype="<f4")
            f = f.reshape(-1, self.channels)
            mono = np.mean(f, axis=1)
            pcm = np.clip(np.rint(mono * 32767.0), -32768, 32767).astype(np.int16)
            return pcm
        if self.bits == 16:
            s = np.frombuffer(raw.tobytes(), dtype="<i2")
            return to_mono_pcm16(s, self.channels)
        if self.bits == 32:
            s = np.frombuffer(raw.tobytes(), dtype="<i4").astype(np.float64) / 65536.0
            s = s.reshape(-1, self.channels).mean(axis=1)
            return np.clip(np.rint(s), -32768, 32767).astype(np.int16)
        return np.zeros(frames, dtype=np.int16)

    def read_16k(self, n: int) -> np.ndarray:
        import time

        buf = np.zeros(0, dtype=np.int16)
        deadline = time.time() + 0.5
        while buf.size < n and time.time() < deadline:
            more = self.read_available()
            if more.size:
                buf = np.concatenate((buf, more))
            else:
                time.sleep(0.005)
        if buf.size < n:
            pad = np.zeros(n, dtype=np.int16)
            pad[: buf.size] = buf
            return pad
        return buf[:n]

    def close(self) -> None:
        if not self._opened:
            return
        self._stream.close()
        self._opened = False


def open_default_capture() -> WasapiStream:
    return WasapiStream(loopback=False, device_id=None, device_label="Default")


def open_capture(device_id: Optional[str] = None, device_label: str = "Default") -> WasapiStream:
    if not device_id or str(device_id).strip() in ("", "Default", "default"):
        return WasapiStream(loopback=False, device_id=None, device_label="Default")
    return WasapiStream(loopback=False, device_id=device_id, device_label=device_label or device_id)


def open_default_loopback() -> WasapiStream:
    return WasapiStream(loopback=True, device_id=None, device_label="Default loopback")
