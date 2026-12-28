"""Decode WASAPI capture buffers to mono PCM16.

This module is importable on Linux so tests can feed ctypes buffers through
the same decoder the Windows backend uses.
"""
from __future__ import annotations

from ctypes import POINTER, c_ubyte, cast
from typing import Any, Optional

import numpy as np

from wasapi_errors import AUDCLNT_E_UNSUPPORTED_FORMAT, WasapiDeviceError

WAVE_FORMAT_PCM = 0x0001
WAVE_FORMAT_IEEE_FLOAT = 0x0003
WAVE_FORMAT_EXTENSIBLE = 0xFFFE
AUDCLNT_BUFFERFLAGS_SILENT = 0x00000002

# KSDATAFORMAT_SUBTYPE_PCM / IEEE_FLOAT GUIDs in little-endian byte order.
SUBTYPE_PCM = bytes.fromhex("0100000000001000800000aa00389b71")
SUBTYPE_IEEE_FLOAT = bytes.fromhex("0300000000001000800000aa00389b71")


def format_details(mix: dict) -> str:
    tag = int(mix.get("format_tag") or 0)
    subtype = mix.get("subtype") or "none"
    return (
        f"tag=0x{tag:04X} subformat={subtype} bits={mix.get('bits')} "
        f"valid_bits={mix.get('valid_bits', mix.get('bits'))} "
        f"block_align={mix.get('block_align')} channels={mix.get('channels')} "
        f"rate={mix.get('sample_rate')}"
    )


def _raise_format(mix: dict, step: str) -> None:
    label = str(mix.get("device_label") or "").strip() or "unknown device"
    raise WasapiDeviceError(
        label,
        step,
        AUDCLNT_E_UNSUPPORTED_FORMAT,
        device_id=mix.get("device_id"),
        selected=bool(mix.get("selected", True)),
        extra=format_details(mix),
    )


def parse_mix_format_bytes(raw: bytes) -> dict:
    if len(raw) < 18:
        raise ValueError("WAVEFORMATEX is truncated")
    format_tag = int.from_bytes(raw[0:2], "little")
    channels = int.from_bytes(raw[2:4], "little")
    sample_rate = int.from_bytes(raw[4:8], "little")
    block_align = int.from_bytes(raw[12:14], "little")
    bits = int.from_bytes(raw[14:16], "little")
    cb_size = int.from_bytes(raw[16:18], "little")
    valid_bits = bits
    is_float = format_tag == WAVE_FORMAT_IEEE_FLOAT
    subtype = None
    subtype_known = format_tag in (WAVE_FORMAT_PCM, WAVE_FORMAT_IEEE_FLOAT)
    if format_tag == WAVE_FORMAT_EXTENSIBLE and cb_size >= 22 and len(raw) >= 40:
        valid_bits = int.from_bytes(raw[18:20], "little") or bits
        subtype = raw[24:40]
        if subtype == SUBTYPE_IEEE_FLOAT:
            is_float = True
            subtype_known = True
        elif subtype == SUBTYPE_PCM:
            is_float = False
            subtype_known = True
        else:
            subtype_known = False
    return {
        "format_tag": format_tag,
        "channels": max(1, channels),
        "sample_rate": sample_rate or 48000,
        "block_align": block_align,
        "bits": bits,
        "valid_bits": valid_bits,
        "cb_size": cb_size,
        "is_float": is_float,
        "subtype": subtype.hex() if subtype else None,
        "subtype_known": subtype_known,
        "raw": raw,
    }


def _format_allowed(mix: dict) -> bool:
    tag = int(mix.get("format_tag") or 0)
    if tag == WAVE_FORMAT_PCM:
        return not bool(mix.get("is_float"))
    if tag == WAVE_FORMAT_IEEE_FLOAT:
        return True
    if tag != WAVE_FORMAT_EXTENSIBLE:
        return False
    subtype = mix.get("subtype")
    if isinstance(subtype, bytes):
        subtype_hex = subtype.hex()
    else:
        subtype_hex = str(subtype or "")
    return subtype_hex in {SUBTYPE_PCM.hex(), SUBTYPE_IEEE_FLOAT.hex()}


def classify_mix_format(mix: dict) -> Optional[str]:
    """Return a supported decoder name, or None if the format must be rejected."""
    if not _format_allowed(mix):
        return None
    channels = int(mix.get("channels") or 0)
    bits = int(mix.get("bits") or 0)
    valid_bits = int(mix.get("valid_bits") or bits)
    block_align = int(mix.get("block_align") or 0)
    is_float = bool(mix.get("is_float"))
    if channels <= 0 or block_align <= 0 or block_align % channels != 0:
        return None
    container_bytes = block_align // channels
    if is_float and bits == 32 and valid_bits in (0, 32) and container_bytes == 4:
        return "float32"
    if is_float:
        return None
    if bits == 16 and valid_bits in (0, 16) and container_bytes == 2:
        return "pcm16"
    if bits == 24 and valid_bits in (0, 24) and container_bytes == 3:
        return "pcm24"
    if bits == 32 and valid_bits == 24 and container_bytes == 4:
        return "pcm24in32"
    if bits == 32 and valid_bits in (0, 32) and container_bytes == 4:
        return "pcm32"
    if bits == 64 and valid_bits == 24 and container_bytes == 8:
        return "pcm24in64"
    return None


def validate_mix_format(mix: dict, step: str = "GetMixFormat") -> str:
    kind = classify_mix_format(mix)
    if kind is None:
        _raise_format(mix, step)
    return kind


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


def _pcm16_from_float(mono: np.ndarray) -> np.ndarray:
    clean = np.nan_to_num(mono, nan=0.0, posinf=1.0, neginf=-1.0)
    return np.clip(np.rint(clean * 32767.0), -32768, 32767).astype(np.int16)


def _mix_channels(samples: np.ndarray, frames: int, channels: int) -> np.ndarray:
    shaped = samples.reshape(frames, channels).astype(np.float64)
    return shaped.mean(axis=1)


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
    kind = classify_mix_format(mix)
    if kind is None:
        _raise_format(mix, "decode")
    if int(flags) & AUDCLNT_BUFFERFLAGS_SILENT:
        return np.zeros(frames, dtype=np.int16)

    channels = int(mix["channels"])
    block_align = int(mix["block_align"])
    expected = frames * block_align
    blob = raw[:expected] if raw else b""
    if len(blob) < expected:
        blob = blob + b"\x00" * (expected - len(blob))

    if kind == "float32":
        samples = np.frombuffer(blob, dtype="<f4")
        return _pcm16_from_float(_mix_channels(samples, frames, channels))
    if kind == "pcm16":
        samples = np.frombuffer(blob, dtype="<i2")
        mono = _mix_channels(samples, frames, channels)
        return np.clip(np.rint(mono), -32768, 32767).astype(np.int16)
    if kind == "pcm32":
        samples = np.frombuffer(blob, dtype="<i4").astype(np.float64) / 65536.0
        mono = _mix_channels(samples, frames, channels)
        return np.clip(np.rint(mono), -32768, 32767).astype(np.int16)
    if kind in {"pcm24", "pcm24in32", "pcm24in64"}:
        container_bytes = block_align // channels
        valid_bits = int(mix.get("valid_bits") or 24)
        shift = max(0, container_bytes * 8 - valid_bits)
        pcm = np.zeros(frames, dtype=np.int16)
        for i in range(frames):
            acc = 0
            base = i * block_align
            for ch in range(channels):
                off = base + ch * container_bytes
                raw_val = int.from_bytes(blob[off : off + container_bytes], "little", signed=True)
                acc += raw_val >> shift
            pcm[i] = int(np.clip(round((acc / channels) / 256.0), -32768, 32767))
        return pcm
    _raise_format(mix, "decode")
    return np.zeros(0, dtype=np.int16)


def decode_capture_pointer(
    data_ptr: Any,
    frames: int,
    flags: int,
    mix: dict,
) -> np.ndarray:
    block_align = int(mix.get("block_align") or 0)
    if block_align <= 0:
        _raise_format(mix, "decode")
    nbytes = int(frames) * block_align
    raw = b"" if (int(flags) & AUDCLNT_BUFFERFLAGS_SILENT) else copy_capture_bytes(data_ptr, nbytes)
    return decode_wasapi_frames(raw, frames, flags, mix)
