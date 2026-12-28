"""Windows WASAPI shared-mode capture and render-loopback via ctypes COM.

Microphone and loopback handles are opened only when open_*() is called.
Importing this module does not touch audio devices.
A user-selected capture endpoint is opened only by ID and never falls back
to the default device.
"""
from __future__ import annotations

import os
from ctypes import (
    POINTER,
    Structure,
    byref,
    c_uint32,
    c_uint64,
    c_void_p,
    c_wchar_p,
    cast,
    CFUNCTYPE,
    c_int,
    c_long,
)

try:
    from ctypes import HRESULT, WINFUNCTYPE, windll
except ImportError:  # Linux CI imports this module only for the vtable tests.
    HRESULT = c_long
    WINFUNCTYPE = CFUNCTYPE
    windll = None
from ctypes import c_ubyte
from ctypes.wintypes import DWORD, WORD, UINT

BYTE = c_ubyte
from typing import Any, Optional

import numpy as np

from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "core"))
from wasapi_decode import decode_capture_pointer, parse_mix_format_bytes  # noqa: E402
from wasapi_policy import OpenedStream  # noqa: E402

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


_COMFUNC = WINFUNCTYPE if os.name == "nt" else CFUNCTYPE


def com_this(punk) -> c_void_p:
    """Normalize a COM interface pointer from int, c_void_p, or another pointer."""
    if punk is None:
        raise ValueError("null COM pointer")
    if isinstance(punk, int):
        if punk == 0:
            raise ValueError("null COM pointer")
        return c_void_p(punk)
    if isinstance(punk, c_void_p):
        if not punk.value:
            raise ValueError("null COM pointer")
        return punk
    value = getattr(punk, "value", None)
    if isinstance(value, int) and value:
        return c_void_p(value)
    addr = cast(punk, c_void_p).value
    if not addr:
        raise ValueError("null COM pointer")
    return c_void_p(addr)


def _vtbl(punk, index, restype, *argtypes):
    this = com_this(punk)
    vtbl = cast(this, POINTER(POINTER(c_void_p)))[0]
    addr = vtbl[index]
    if isinstance(addr, c_void_p):
        addr = addr.value
    if not addr:
        raise ValueError(f"COM vtable slot {index} is null")
    return _COMFUNC(restype, c_void_p, *argtypes)(addr)


def _com_free(ptr) -> None:
    if ole32 is None or not ptr:
        return
    ole32.CoTaskMemFree(com_this(ptr) if not isinstance(ptr, (int, c_void_p)) else ptr)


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
            release(com_this(punk))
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
        hr = enum_eps(com_this(enumerator), eCapture, DEVICE_STATE_ACTIVE, byref(collection))
        if hr:
            raise CtypesHrError(hr, "EnumAudioEndpoints")
        get_count = _vtbl(collection, 3, HRESULT, POINTER(c_uint32))
        item = _vtbl(collection, 4, HRESULT, c_uint32, POINTER(c_void_p))
        count = c_uint32(0)
        hr_count = get_count(com_this(collection), byref(count))
        if hr_count:
            raise CtypesHrError(hr_count, "IMMDeviceCollection.GetCount")
        for i in range(int(count.value)):
            dev = c_void_p()
            hr_item = item(com_this(collection), i, byref(dev))
            if hr_item:
                raise CtypesHrError(hr_item, "IMMDeviceCollection.Item")
            get_id = _vtbl(dev, 5, HRESULT, POINTER(c_wchar_p))
            dev_id = c_wchar_p()
            allocated = None
            try:
                hr_id = get_id(com_this(dev), byref(dev_id))
                if hr_id:
                    raise CtypesHrError(hr_id, "IMMDevice.GetId")
                if dev_id.value:
                    allocated = dev_id.value
                    name = _device_friendly_name(dev) or allocated
                    devices.append({"id": allocated, "name": name})
            finally:
                if dev_id:
                    _com_free(dev_id)
                _release(dev)
        _release(collection)
    finally:
        _release(enumerator)
    return devices


def _device_friendly_name(device) -> str:
    store = c_void_p()
    open_store = _vtbl(device, 4, HRESULT, DWORD, POINTER(c_void_p))
    if open_store(com_this(device), STGM_READ, byref(store)):
        return ""
    key = PROPERTYKEY()
    key.fmtid = GUID("{A45C254E-DF1C-4EFD-8020-67D146A850E0}")
    key.pid = 14
    get_value = _vtbl(store, 5, HRESULT, POINTER(PROPERTYKEY), POINTER(PROPVARIANT))
    pv = PROPVARIANT()
    name = ""
    if get_value(com_this(store), byref(key), byref(pv)) == 0 and pv.data:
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
        self._mix: dict = {}

    def create_enumerator(self) -> Any:
        if self._enumerator:
            return self._enumerator
        self._enumerator = _create_enumerator()
        return self._enumerator

    def get_device(self, device_id: str) -> Any:
        device = c_void_p()
        get_device = _vtbl(self._enumerator, 5, HRESULT, c_wchar_p, POINTER(c_void_p))
        hr = get_device(com_this(self._enumerator), device_id, byref(device))
        if hr:
            raise CtypesHrError(hr, "GetDevice")
        self.selected_opened_ids.append(device_id)
        self._device = device
        return device

    def get_default_endpoint(self, capture: bool) -> Any:
        device = c_void_p()
        data_flow = eCapture if capture else eRender
        get_default = _vtbl(self._enumerator, 4, HRESULT, c_int, c_int, POINTER(c_void_p))
        hr = get_default(com_this(self._enumerator), data_flow, eConsole, byref(device))
        if hr:
            raise CtypesHrError(hr, "GetDefaultAudioEndpoint")
        self.default_opened = True
        self._device = device
        return device

    def activate_client(self, device: Any) -> Any:
        client = c_void_p()
        iid_client = GUID("{1CB9AD4C-DBFA-4c32-B178-C2F568A703B2}")
        activate = _vtbl(device, 3, HRESULT, POINTER(GUID), DWORD, c_void_p, POINTER(c_void_p))
        hr = activate(com_this(device), byref(iid_client), CLSCTX_ALL, None, byref(client))
        if hr:
            raise CtypesHrError(hr, "Activate")
        return client

    def get_mix_format(self, client: Any) -> dict:
        get_mix = _vtbl(client, 8, HRESULT, POINTER(POINTER(WAVEFORMATEX)))
        mix = POINTER(WAVEFORMATEX)()
        hr = get_mix(com_this(client), byref(mix))
        if hr:
            raise CtypesHrError(hr, "GetMixFormat")
        self._mix_ptr = mix
        fmt = mix.contents
        nbytes = 18 + int(fmt.cbSize)
        raw = bytes(cast(mix, POINTER(BYTE * nbytes)).contents)
        parsed = parse_mix_format_bytes(raw)
        parsed["format_ptr"] = mix
        self._mix = parsed
        return parsed

    def initialize(self, client: Any, mix: dict, loopback: bool) -> None:
        flags = AUDCLNT_STREAMFLAGS_LOOPBACK if loopback else 0
        initialize = _vtbl(
            client, 3, HRESULT, c_int, DWORD, c_uint64, c_uint64, POINTER(WAVEFORMATEX), c_void_p
        )
        hr = initialize(com_this(client), AUDCLNT_SHAREMODE_SHARED, flags, 2_000_000, 0, mix["format_ptr"], None)
        if self._mix_ptr is not None:
            _com_free(self._mix_ptr)
            self._mix_ptr = None
        if hr:
            raise CtypesHrError(hr, "Initialize")

    def get_capture_service(self, client: Any) -> Any:
        capture = c_void_p()
        iid_cap = GUID("{C8ADBD64-E71E-48a0-A4DE-185C395CD317}")
        get_service = _vtbl(client, 14, HRESULT, POINTER(GUID), POINTER(c_void_p))
        hr = get_service(com_this(client), byref(iid_cap), byref(capture))
        if hr:
            raise CtypesHrError(hr, "GetService")
        return capture

    def start(self, client: Any) -> None:
        start = _vtbl(client, 10, HRESULT)
        hr = start(com_this(client))
        if hr:
            raise CtypesHrError(hr, "Start")

    def get_next_packet_size(self, capture: Any) -> int:
        next_packet = _vtbl(capture, 5, HRESULT, POINTER(c_uint32))
        packet = c_uint32(0)
        hr = next_packet(com_this(capture), byref(packet))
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
        hr = get_buffer(com_this(capture), byref(data), byref(frames), byref(flags), None, None)
        if hr:
            raise CtypesHrError(hr, "GetBuffer")
        n = int(frames.value)
        pcm = decode_capture_pointer(data, n, int(flags.value), self._mix)
        return pcm, n

    def release_buffer(self, capture: Any, frames: int) -> None:
        release = _vtbl(capture, 4, HRESULT, c_uint32)
        hr = release(com_this(capture), frames)
        if hr:
            raise CtypesHrError(hr, "ReleaseBuffer")

    def stop(self, client: Any) -> None:
        try:
            stop = _vtbl(client, 11, HRESULT)
            stop(com_this(client))
        except Exception:
            pass

    def close_stream(self, stream: OpenedStream) -> None:
        self.release_partial(self._device, stream.client, stream.capture)

    def release_partial(self, device: Any, client: Any, capture: Any) -> None:
        for punk in (capture, client, device if device is not None else self._device, self._enumerator):
            _release(punk)
        self._enumerator = c_void_p()
        self._device = c_void_p()
        if self._mix_ptr is not None and ole32 is not None:
            try:
                _com_free(self._mix_ptr)
            except Exception:
                pass
            self._mix_ptr = None
