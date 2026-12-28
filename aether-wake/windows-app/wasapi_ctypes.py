"""Windows WASAPI shared-mode capture and render-loopback via ctypes COM.

Microphone and loopback handles are opened only when open_*() is called.
Importing this module does not touch audio devices.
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
from typing import Optional

import numpy as np

from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "core"))
from aether_wake_core.resample import resample_linear, to_mono_pcm16  # noqa: E402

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


def _create_enumerator():
    ole32.CoInitializeEx(None, COINIT_MULTITHREADED)
    enumerator = c_void_p()
    clsid = GUID("{BCDE0395-E52F-467C-8E3D-C4579291692E}")
    iid_enum = GUID("{A95664D2-9614-4F35-A746-DE8DB63617E6}")
    hr = ole32.CoCreateInstance(byref(clsid), None, CLSCTX_ALL, byref(iid_enum), byref(enumerator))
    if hr:
        raise RuntimeError(f"CoCreateInstance MMDeviceEnumerator failed hr=0x{hr:08X}")
    return enumerator


def list_capture_devices() -> list[dict]:
    """Return Windows capture endpoints as {id, name}. Empty on non-Windows."""
    if os.name != "nt":
        return []
    enumerator = _create_enumerator()
    devices: list[dict] = []
    try:
        collection = c_void_p()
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
            name = f"Capture {i}"
            if get_id(dev, byref(dev_id)) == 0 and dev_id.value:
                name = _device_friendly_name(dev) or dev_id.value
                devices.append({"id": dev_id.value, "name": name})
            release = _vtbl(dev, 2, c_long)
            release(dev)
        rel_col = _vtbl(collection, 2, c_long)
        rel_col(collection)
    finally:
        rel_enum = _vtbl(enumerator, 2, c_long)
        rel_enum(enumerator)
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
    rel_store = _vtbl(store, 2, c_long)
    rel_store(store)
    return name


class WasapiStream:
    def __init__(self, loopback: bool = False, device_id: Optional[str] = None) -> None:
        if os.name != "nt":
            raise RuntimeError("WASAPI ctypes backend requires Windows")
        self.loopback = loopback
        self.device_id = device_id
        self.sample_rate = 48000
        self.channels = 2
        self.bits = 32
        self.is_float = True
        self._client = c_void_p()
        self._capture = c_void_p()
        self._enumerator = c_void_p()
        self._device = c_void_p()
        self._opened = False
        self._open()

    def _open(self) -> None:
        ole32.CoInitializeEx(None, COINIT_MULTITHREADED)
        clsid = GUID("{BCDE0395-E52F-467C-8E3D-C4579291692E}")
        iid_enum = GUID("{A95664D2-9614-4F35-A746-DE8DB63617E6}")
        hr = ole32.CoCreateInstance(byref(clsid), None, CLSCTX_ALL, byref(iid_enum), byref(self._enumerator))
        if hr:
            raise RuntimeError(f"CoCreateInstance MMDeviceEnumerator failed hr=0x{hr:08X}")

        data_flow = eRender if self.loopback else eCapture
        opened = False
        if (not self.loopback) and self.device_id:
            get_device = _vtbl(self._enumerator, 5, HRESULT, c_wchar_p, POINTER(c_void_p))
            hr = get_device(self._enumerator, self.device_id, byref(self._device))
            opened = hr == 0
        if not opened:
            get_default = _vtbl(self._enumerator, 4, HRESULT, c_int, c_int, POINTER(c_void_p))
            hr = get_default(self._enumerator, data_flow, eConsole, byref(self._device))
            if hr:
                raise RuntimeError(f"GetDefaultAudioEndpoint failed hr=0x{hr:08X}")

        iid_client = GUID("{1CB9AD4C-DBFA-4c32-B178-C2F568A703B2}")
        activate = _vtbl(self._device, 3, HRESULT, POINTER(GUID), DWORD, c_void_p, POINTER(c_void_p))
        hr = activate(self._device, byref(iid_client), CLSCTX_ALL, None, byref(self._client))
        if hr:
            raise RuntimeError(f"IAudioClient Activate failed hr=0x{hr:08X}")

        get_mix = _vtbl(self._client, 8, HRESULT, POINTER(POINTER(WAVEFORMATEX)))
        mix = POINTER(WAVEFORMATEX)()
        hr = get_mix(self._client, byref(mix))
        if hr:
            raise RuntimeError(f"GetMixFormat failed hr=0x{hr:08X}")
        fmt = mix.contents
        self.sample_rate = int(fmt.nSamplesPerSec)
        self.channels = int(fmt.nChannels)
        self.bits = int(fmt.wBitsPerSample)
        self.is_float = fmt.wFormatTag in (WAVE_FORMAT_IEEE_FLOAT, WAVE_FORMAT_EXTENSIBLE) and self.bits == 32

        flags = AUDCLNT_STREAMFLAGS_LOOPBACK if self.loopback else 0
        initialize = _vtbl(
            self._client, 3, HRESULT, c_int, DWORD, c_uint64, c_uint64, POINTER(WAVEFORMATEX), c_void_p
        )
        # 100-ns units: 200 ms buffer
        hr = initialize(self._client, AUDCLNT_SHAREMODE_SHARED, flags, 2_000_000, 0, mix, None)
        ole32.CoTaskMemFree(mix)
        if hr:
            raise RuntimeError(f"IAudioClient Initialize failed hr=0x{hr:08X}")

        iid_cap = GUID("{C8ADBD64-E71E-48a0-A4DE-185C395CD317}")
        get_service = _vtbl(self._client, 14, HRESULT, POINTER(GUID), POINTER(c_void_p))
        hr = get_service(self._client, byref(iid_cap), byref(self._capture))
        if hr:
            raise RuntimeError(f"GetService IAudioCaptureClient failed hr=0x{hr:08X}")

        start = _vtbl(self._client, 10, HRESULT)
        hr = start(self._client)
        if hr:
            raise RuntimeError(f"IAudioClient Start failed hr=0x{hr:08X}")
        self._opened = True

    def read_available(self) -> np.ndarray:
        if not self._opened:
            return np.zeros(0, dtype=np.int16)
        next_packet = _vtbl(self._capture, 5, HRESULT, POINTER(c_uint32))
        get_buffer = _vtbl(
            self._capture, 3, HRESULT, POINTER(POINTER(BYTE)), POINTER(c_uint32), POINTER(DWORD), POINTER(c_uint64), POINTER(c_uint64)
        )
        release = _vtbl(self._capture, 4, HRESULT, c_uint32)
        chunks: list[np.ndarray] = []
        while True:
            packet = c_uint32(0)
            hr = next_packet(self._capture, byref(packet))
            if hr or packet.value == 0:
                break
            data = POINTER(BYTE)()
            frames = c_uint32(0)
            flags = DWORD(0)
            hr = get_buffer(self._capture, byref(data), byref(frames), byref(flags), None, None)
            if hr:
                break
            n = int(frames.value)
            if n > 0 and data:
                nbytes = n * self.channels * (self.bits // 8)
                raw = np.frombuffer(bytes(cast(data, POINTER(BYTE * nbytes)).contents), dtype=np.uint8)
                chunks.append(self._decode(raw, n))
            release(self._capture, frames)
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
        buf = np.zeros(0, dtype=np.int16)
        # Busy-wait briefly for enough samples; GUI thread uses a worker in the app.
        import time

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
        try:
            stop = _vtbl(self._client, 11, HRESULT)
            stop(self._client)
        except Exception:
            pass
        for punk in (self._capture, self._client, self._device, self._enumerator):
            if punk:
                try:
                    release = _vtbl(punk, 2, c_long)
                    release(punk)
                except Exception:
                    pass
        self._opened = False


def open_default_capture() -> WasapiStream:
    return WasapiStream(loopback=False)


def open_capture(device_id: Optional[str] = None) -> WasapiStream:
    if not device_id or device_id in ("Default", "default"):
        return WasapiStream(loopback=False)
    return WasapiStream(loopback=False, device_id=device_id)


def open_default_loopback() -> WasapiStream:
    return WasapiStream(loopback=True)
