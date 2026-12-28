"""Cross-platform self-playback clip generation and honest verdict logic."""
from __future__ import annotations

import os
import shutil
import subprocess
import sys
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "core"))

from aether_wake_core.resample import resample_linear, to_mono_pcm16  # noqa: E402
from aether_wake_core.wav_io import read_wav, write_wav  # noqa: E402


class SelfPlaybackClipError(RuntimeError):
    """Raised when no local synthesizer can produce the test clip."""


def evaluate_self_playback_verdict(new_wakes: int, suppressed_count: int) -> tuple[bool, str]:
    """Pass only when the engine emitted 0 wakes and >=1 real PLAYBACK_SUPPRESSED."""
    if new_wakes == 0 and suppressed_count >= 1:
        return True, "PLAYBACK SUPPRESSED"
    if new_wakes > 0:
        return False, "SELF-PLAYBACK TEST FAILED"
    return False, "SELF-PLAYBACK TEST FAILED"


def list_input_device_choices() -> list[dict]:
    choices = [{"id": "Default", "name": "Default", "label": "Default"}]
    if os.name != "nt":
        choices.append(
            {
                "id": "linux-ci",
                "name": "Linux CI / no live capture",
                "label": "Linux CI / no live capture",
            }
        )
        return choices
    try:
        from wasapi_ctypes import list_capture_devices
        from wasapi_policy import decorate_device_choices

        choices.extend(decorate_device_choices(list_capture_devices()))
    except Exception:
        try:
            names = _windows_capture_devices()
            for i, name in enumerate(names):
                choices.append({"id": f"winmm-{i}", "name": name, "label": f"{name} [winmm-{i}]"})
        except Exception:
            pass
    return choices


def list_input_devices() -> list[str]:
    return [item["label"] for item in list_input_device_choices()]


def _windows_capture_devices() -> list[str]:
    import ctypes
    from ctypes import wintypes

    winmm = ctypes.windll.winmm

    class WAVEINCAPS(ctypes.Structure):
        _fields_ = [
            ("wMid", wintypes.WORD),
            ("wPid", wintypes.WORD),
            ("vDriverVersion", wintypes.UINT),
            ("szPname", wintypes.WCHAR * 32),
            ("dwFormats", wintypes.DWORD),
            ("wChannels", wintypes.WORD),
            ("wReserved1", wintypes.WORD),
        ]

    names = []
    count = int(winmm.waveInGetNumDevs())
    for i in range(count):
        caps = WAVEINCAPS()
        if winmm.waveInGetDevCapsW(i, ctypes.byref(caps), ctypes.sizeof(caps)) == 0:
            names.append(str(caps.szPname))
    return names


def ensure_self_playback_clip() -> Path:
    assets = ROOT / "assets"
    assets.mkdir(parents=True, exist_ok=True)
    path = assets / "self_playback_ace_online.wav"
    if path.is_file() and path.stat().st_size > 44:
        return path

    errors: list[str] = []
    if os.name == "nt":
        try:
            _synthesize_windows_sapi(path)
            return path
        except Exception as exc:  # noqa: BLE001
            errors.append(f"Windows SAPI: {exc}")

    if shutil.which("espeak-ng"):
        try:
            _synthesize_espeak(path)
            return path
        except Exception as exc:  # noqa: BLE001
            errors.append(f"espeak-ng: {exc}")

    detail = "; ".join(errors) if errors else "no local synthesizer available"
    raise SelfPlaybackClipError(
        "Cannot create the self-playback test clip. "
        "On Windows, System.Speech SAPI is required; on Linux, espeak-ng is the fallback. "
        f"Details: {detail}"
    )


def _synthesize_espeak(path: Path) -> None:
    raw = path.with_suffix(".raw.wav")
    subprocess.check_call(
        ["espeak-ng", "-v", "en-us", "-s", "140", "-w", str(raw), "ace online"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    wav = read_wav(raw, resample=True)
    write_wav(path, wav.samples, 16000)
    raw.unlink(missing_ok=True)


def _synthesize_windows_sapi(path: Path) -> None:
    raw = path.with_suffix(".sapi.wav")
    script = f"""
Add-Type -AssemblyName System.Speech
$synth = New-Object System.Speech.Synthesis.SpeechSynthesizer
$fmt = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(
    16000,
    [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen,
    [System.Speech.AudioFormat.AudioChannel]::Mono
)
$synth.SetOutputToWaveFile('{str(raw).replace("'", "''")}', $fmt)
$synth.Speak('ace online')
$synth.Dispose()
"""
    subprocess.check_call(
        ["powershell", "-NoProfile", "-NonInteractive", "-Command", script],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    wav = read_wav(raw, resample=True)
    samples = wav.samples
    if wav.sample_rate != 16000:
        samples = resample_linear(to_mono_pcm16(samples, wav.channels), wav.sample_rate, 16000)
    write_wav(path, samples, 16000)
    raw.unlink(missing_ok=True)


def build_replay_pair(clip: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    delay = 480
    mic = np.zeros(clip.size + delay + 1600, dtype=np.int16)
    attenuated = (clip.astype(np.int32) * 0.35).astype(np.int16)
    mic[delay : delay + attenuated.size] = attenuated
    ref = np.zeros_like(mic)
    ref[: clip.size] = clip
    return mic, ref
