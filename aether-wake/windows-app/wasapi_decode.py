"""Decode WASAPI capture buffers to mono PCM16.

This module is importable on Linux so tests can feed ctypes buffers through
the same decoder the Windows backend uses.
"""
from __future__ import annotations

from ctypes import POINTER, c_ubyte, cast
from typing import Any, Optional

import numpy as np

WAVE_FORMAT_PCM = 0x0001
WAVE_FORMAT_IEEE_FLOAT = 0x0003
WAVE_FORMAT_EXTENSIBLE = 0xFFFE
AUDCLNT_BUFFERFLAGS_SILENT = 0x00000002

# KSDATAFORMAT_SUBTYPE_PCM / IEEE_FLOAT GUIDs in little-endian byte order.
SUBTYPE_PCM = bytes.fromhex("0100000000001000800000aa00389b71")
SUBTYPE_IEEE_FLOAT = bytes.fromhex("0300000000001000800000aa00389b71")


def parse_mix_format_bytes(raw: bytes) -> dict:
    if len(raw) < 18:
        raise ValueError("WAVEFORMATEX is truncated")
    format_tag = int.from_bytes(raw[0:2], "little")
    channels = int.from_bytes(raw[2:4], "little")
    sample_rate = int.from_bytes(raw[4:8], "little")
    block_align = int.from_bytes(raw[12:14], "little")
    bits = int.from_bytes(raw[14:16], "little")
    cb_size = int.from_bytes(raw[16:18], "little")
    is_float = format_tag == WAVE_FORMAT_IEEE_FLOAT
    subtype = None
    if format_tag == WAVE_FORMAT_EXTENSIBLE and cb_size >= 22 and len(raw) >= 40:
        subtype = raw[24:40]
        if subtype == SUBTYPE_IEEE_FLOAT:
            is_float = True
        elif subtype == SUBTYPE_PCM:
            is_float = False
        elif bits == 32:
            is_float = True
    elif format_tag == WAVE_FORMAT_EXTENSIBLE and bits == 32:
        is_float = True
    if block_align <= 0:
        block_align = max(1, channels * max(1, bits // 8))
    return {
        "format_tag": format_tag,
        "channels": max(1, channels),
        "sample_rate": sample_rate or 48000,
        "block_align": block_align,
        "bits": bits,
        "cb_size": cb_size,
        "is_float": is_float,
        "subtype": subtype.hex() if subtype else None,
        "raw": raw,
    }


def copy_capture_bytes(data_ptr: Any, nbytes: int) -> bytes:
    """Copy a WASAPI capture pointer into owned bytes before ReleaseBuffer."""
    if nbytes <= 0 or not data_ptr:
        return b""
    if isinstance(data_ptr, (bytes, bytearray, memoryview)):
        return bytes(data_ptr)[:nbytes]
    ptr = data_ptr
    if not isinstance(ptr, POINTER(c_ubyte)) and not hasattr(ptr, "contents"):
        ptr = cast(data_ptr, POINTER(c_ubyte))
    return bytes(cast(ptr, POINTER(c_ubyte * nbytes)).contents)


def decode_wasapi_frames(
    raw: bytes,
    frames: int,
    flags: int,
    mix: dict,
) -> np.ndarray:
    """Return mono PCM16 at the mix-format sample rate."""
    frames = int(frames)
    if frames <= 0:
        return np.zeros(0, dtype=np.int16)
    if int(flags) & AUDCLNT_BUFFERFLAGS_SILENT:
        return np.zeros(frames, dtype=np.int16)

    channels = int(mix.get("channels") or 1)
    bits = int(mix.get("bits") or 16)
    is_float = bool(mix.get("is_float"))
    expected = frames * channels * max(1, bits // 8)
    blob = raw[:expected] if raw else b""
    if len(blob) < expected:
        blob = blob + b"\x00" * (expected - len(blob))

    if is_float and bits == 32:
        samples = np.frombuffer(blob, dtype="<f4").reshape(-1, channels)
        mono = samples.mean(axis=1)
        return np.clip(np.rint(mono * 32767.0), -32768, 32767).astype(np.int16)
    if bits == 16:
        samples = np.frombuffer(blob, dtype="<i2")
        if channels <= 1:
            return samples.astype(np.int16).reshape(-1)
        mixed = samples.reshape(-1, channels).astype(np.int32).mean(axis=1)
        return np.clip(mixed, -32768, 32767).astype(np.int16)
    if bits == 32 and not is_float:
        samples = np.frombuffer(blob, dtype="<i4").astype(np.float64) / 65536.0
        mono = samples.reshape(-1, channels).mean(axis=1)
        return np.clip(np.rint(mono), -32768, 32767).astype(np.int16)
    if bits == 24:
        pcm = np.zeros(frames, dtype=np.int16)
        width = channels * 3
        for i in range(frames):
            acc = 0
            for ch in range(channels):
                off = i * width + ch * 3
                val = int.from_bytes(blob[off : off + 3], "little", signed=True)
                acc += val
            pcm[i] = int(np.clip(round((acc / channels) / 256.0), -32768, 32767))
        return pcm
    return np.zeros(frames, dtype=np.int16)


def decode_capture_pointer(
    data_ptr: Any,
    frames: int,
    flags: int,
    mix: dict,
) -> np.ndarray:
    channels = int(mix.get("channels") or 1)
    bits = int(mix.get("bits") or 16)
    nbytes = int(frames) * channels * max(1, bits // 8)
    raw = b"" if (int(flags) & AUDCLNT_BUFFERFLAGS_SILENT) else copy_capture_bytes(data_ptr, nbytes)
    return decode_wasapi_frames(raw, frames, flags, mix)
