#!/usr/bin/env python3
"""Generate reproducible offline [SYNTHETIC / TTS] benchmark datasets.

Uses only local espeak-ng, flite, sox, and NumPy DSP. Zero cloud APIs.
WAV outputs are gitignored; the manifest records provenance and ground truth.
"""
from __future__ import annotations

import argparse
import json
import math
import subprocess
import sys
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "core"))
from aether_wake_core.wav_io import read_wav, write_wav  # noqa: E402

SR = 16000
RNG = np.random.default_rng(20261228)


def run(cmd: list[str]) -> None:
    subprocess.check_call(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def synth_tts(text: str, dest: Path, engine: str, voice: str, speed: int = 140) -> None:
    raw = dest.with_suffix(".raw.wav")
    dest.parent.mkdir(parents=True, exist_ok=True)
    if engine == "espeak":
        run(["espeak-ng", "-v", voice, "-s", str(speed), "-w", str(raw), text])
    elif engine == "flite":
        run(["flite", "-voice", voice, "-t", text, "-o", str(raw)])
    else:
        raise ValueError(engine)
    # 2.0 s leading context lets the 2,000 ms pre-roll fill before ACE onset.
    run(["sox", str(raw), "-r", "16000", "-c", "1", "-b", "16", str(dest), "pad", "2.0", "0.6"])
    raw.unlink(missing_ok=True)


def load(path: Path) -> np.ndarray:
    return read_wav(path).samples


def scale_to_dbfs(samples: np.ndarray, target_dbfs: float) -> np.ndarray:
    x = samples.astype(np.float64)
    rms = math.sqrt(float(np.mean(x * x))) / 32768.0
    if rms <= 1e-12:
        return samples
    current = 20.0 * math.log10(rms)
    gain = 10.0 ** ((target_dbfs - current) / 20.0)
    y = x * gain
    peak = float(np.max(np.abs(y))) if y.size else 0.0
    # Keep headroom so RMS targeting cannot clip ACE onsets into confusable paths.
    if peak > 32000.0:
        y *= 32000.0 / peak
    return np.clip(np.rint(y), -32768, 32767).astype(np.int16)


def phrase_end_ms(samples: np.ndarray) -> int:
    frame = 320
    energies = []
    for i in range(0, samples.size, frame):
        hop = samples[i : i + frame].astype(np.float64)
        energies.append(math.sqrt(float(np.mean(hop * hop))) if hop.size else 0.0)
    if not energies:
        return 0
    thr = max(energies) * 0.12
    last = 0
    for i, e in enumerate(energies):
        if e >= thr:
            last = i
    return int((last + 1) * 20)


def mix_snr(speech: np.ndarray, noise: np.ndarray, snr_db: float) -> np.ndarray:
    if noise.size < speech.size:
        reps = int(math.ceil(speech.size / noise.size))
        noise = np.tile(noise, reps)
    noise = noise[: speech.size]
    s = speech.astype(np.float64)
    n = noise.astype(np.float64)
    s_rms = math.sqrt(float(np.mean(s * s))) + 1e-9
    n_rms = math.sqrt(float(np.mean(n * n))) + 1e-9
    target_n = s_rms / (10.0 ** (snr_db / 20.0))
    n = n * (target_n / n_rms)
    y = np.clip(np.rint(s + n), -32768, 32767).astype(np.int16)
    return y


def make_noise(kind: str, seconds: float, seed: int) -> np.ndarray:
    rng = np.random.default_rng(seed)
    n = int(seconds * SR)
    t = np.arange(n) / SR
    if kind == "hvac":
        x = 0.04 * rng.normal(size=n) + 0.03 * np.sin(2 * np.pi * 90 * t) + 0.02 * np.sin(2 * np.pi * 120 * t)
    elif kind == "fan":
        x = 0.05 * rng.normal(size=n)
        # crude lowpass
        kernel = np.ones(32) / 32.0
        x = np.convolve(x, kernel, mode="same")
    elif kind == "keyboard":
        x = 0.005 * rng.normal(size=n)
        clicks = rng.integers(0, n, size=int(seconds * 6))
        for c in clicks:
            width = int(0.012 * SR)
            env = np.hanning(width)
            end = min(n, c + width)
            x[c:end] += 0.25 * env[: end - c] * rng.normal()
    elif kind == "traffic":
        x = 0.03 * rng.normal(size=n)
        x += 0.02 * np.sin(2 * np.pi * (40 + 8 * np.sin(2 * np.pi * 0.07 * t)) * t)
        kernel = np.ones(48) / 48.0
        x = np.convolve(x, kernel, mode="same")
    elif kind == "music":
        x = (
            0.04 * np.sin(2 * np.pi * 220 * t)
            + 0.03 * np.sin(2 * np.pi * 277 * t)
            + 0.02 * np.sin(2 * np.pi * 330 * t)
            + 0.01 * rng.normal(size=n)
        )
    else:
        x = 0.02 * rng.normal(size=n)
    peak = np.max(np.abs(x)) + 1e-9
    x = 0.2 * x / peak
    return np.clip(np.rint(x * 32767.0), -32768, 32767).astype(np.int16)


def add_clip(manifest: list, **kwargs) -> None:
    manifest.append(kwargs)


def generate(out_dir: Path, noise_seconds: float) -> Path:
    wav_dir = out_dir / "wav"
    wav_dir.mkdir(parents=True, exist_ok=True)
    manifest: list[dict] = []

    voices = [
        ("espeak", "en-us", 140),
        ("espeak", "en-us+f3", 120),
        ("espeak", "en-us+m3", 140),
        ("espeak", "en-gb", 135),
        ("flite", "slt", 140),
        ("flite", "kal", 140),
        ("flite", "awb", 140),
        ("flite", "rms", 140),
    ]
    positives = [("ace online", "ACE Online"), ("ace seven", "ACE Seven")]

    clip_id = 0
    for phrase, label in positives:
        for engine, voice, speed in voices:
            for condition, dbfs, pace in (
                ("normal", -20.0, speed),
                ("quiet", -32.0, speed),
                ("noisy", -20.0, speed),
                ("varied_pacing", -21.0, 125 if speed < 160 else 165),
            ):
                clip_id += 1
                cid = f"pos_{clip_id:04d}"
                path = wav_dir / f"{cid}.wav"
                use_speed = pace if engine == "espeak" else speed
                synth_tts(phrase, path, engine, voice, use_speed)
                samples = scale_to_dbfs(load(path), dbfs)
                if condition == "noisy":
                    noise = make_noise("traffic", samples.size / SR + 0.1, seed=clip_id)
                    samples = mix_snr(samples, noise, snr_db=10.0)
                    samples = scale_to_dbfs(samples, -20.0)
                if condition == "varied_pacing" and engine == "flite":
                    # Time-stretch via sox tempo for flite pacing variety.
                    write_wav(path, samples)
                    stretched = path.with_suffix(".stretch.wav")
                    tempo = "0.92" if clip_id % 2 == 0 else "1.12"
                    run(["sox", str(path), str(stretched), "tempo", tempo])
                    samples = load(stretched)
                    stretched.unlink(missing_ok=True)
                    samples = scale_to_dbfs(samples, dbfs)
                write_wav(path, samples)
                add_clip(
                    manifest,
                    id=cid,
                    path=str(path.relative_to(out_dir)),
                    suite="positive",
                    expected_phrase=label,
                    condition=condition,
                    playback_ref_path=None,
                    phrase_end_ms=phrase_end_ms(samples),
                    source_type="synthetic",
                    provenance="[SYNTHETIC / TTS]",
                    tts_engine=engine,
                    tts_voice=voice,
                    text=phrase,
                )

    confusables = [
        ("aether", "Aether"),
        ("ace", "ACE"),
        ("base online", "base online"),
        ("case online", "case online"),
        ("ace offline", "ace offline"),
        ("ace eleven", "ace eleven"),
        ("face seven", "face seven"),
        ("pace online", "pace online"),
        ("grace online", "grace online"),
        ("ace of spades", "ace of spades"),
        ("online", "online"),
        ("seven", "seven"),
    ]
    for text, label in confusables:
        for engine, voice, speed in (("espeak", "en-us", 140), ("flite", "slt", 140), ("flite", "kal", 140)):
            clip_id += 1
            cid = f"conf_{clip_id:04d}"
            path = wav_dir / f"{cid}.wav"
            synth_tts(text, path, engine, voice, speed)
            samples = scale_to_dbfs(load(path), -20.0)
            write_wav(path, samples)
            add_clip(
                manifest,
                id=cid,
                path=str(path.relative_to(out_dir)),
                suite="confusable",
                expected_phrase=None,
                condition="confusable",
                playback_ref_path=None,
                phrase_end_ms=phrase_end_ms(samples),
                source_type="synthetic",
                provenance="[SYNTHETIC / TTS]",
                tts_engine=engine,
                tts_voice=voice,
                text=text,
                confusable_label=label,
            )

    conversation_lines = [
        "good morning everyone thanks for joining the call",
        "please send the notes after lunch if you have time",
        "the weather looks calm and the trains are running",
        "i left the documents on the kitchen table",
        "we should review the budget before friday afternoon",
        "could you open the window it is a little warm",
        "the museum closes early on sunday evening",
        "let us walk through the checklist one more time",
        "her presentation covered the quarterly results",
        "remember to water the plants near the front door",
    ]
    conv_audio = []
    for i, line in enumerate(conversation_lines * 8):
        tmp = wav_dir / f"_conv_{i}.wav"
        engine, voice, speed = voices[i % len(voices)]
        synth_tts(line, tmp, engine, voice, speed if engine == "espeak" else 140)
        conv_audio.append(scale_to_dbfs(load(tmp), -21.0))
        tmp.unlink(missing_ok=True)
        gap = np.zeros(int(0.35 * SR), dtype=np.int16)
        conv_audio.append(gap)
    conv = np.concatenate(conv_audio)
    conv_path = wav_dir / "conversation_01.wav"
    write_wav(conv_path, conv)
    add_clip(
        manifest,
        id="conversation_01",
        path=str(conv_path.relative_to(out_dir)),
        suite="conversation",
        expected_phrase=None,
        condition="conversation",
        playback_ref_path=None,
        phrase_end_ms=None,
        source_type="synthetic",
        provenance="[SYNTHETIC / TTS]",
        duration_s=round(conv.size / SR, 3),
    )

    # Background noise totaling the requested duration, split into 5-minute files.
    remaining = float(noise_seconds)
    noise_idx = 0
    kinds = ["hvac", "fan", "keyboard", "traffic", "music"]
    while remaining > 0.5:
        noise_idx += 1
        dur = min(300.0, remaining)
        kind = kinds[(noise_idx - 1) % len(kinds)]
        samples = make_noise(kind, dur, seed=1000 + noise_idx)
        path = wav_dir / f"noise_{noise_idx:02d}_{kind}.wav"
        write_wav(path, samples)
        add_clip(
            manifest,
            id=f"noise_{noise_idx:02d}",
            path=str(path.relative_to(out_dir)),
            suite="noise",
            expected_phrase=None,
            condition="noise",
            playback_ref_path=None,
            phrase_end_ms=None,
            source_type="synthetic",
            provenance="[SYNTHETIC / TTS]",
            noise_kind=kind,
            duration_s=round(dur, 3),
        )
        remaining -= dur

    # Suite 5 replay controls
    for phrase, label in positives:
        clip_id += 1
        src = wav_dir / f"replay_src_{phrase.replace(' ', '_')}.wav"
        synth_tts(phrase, src, "flite", "slt", 140)
        clean = scale_to_dbfs(load(src), -18.0)
        write_wav(src, clean)
        delay_ms = 40
        delay = int(SR * delay_ms / 1000)
        atten = 10.0 ** (-8.0 / 20.0)
        mic = np.zeros(clean.size + delay + SR // 2, dtype=np.int16)
        echoed = np.clip(np.rint(clean.astype(np.float64) * atten), -32768, 32767).astype(np.int16)
        mic[delay : delay + echoed.size] = echoed
        ref = np.zeros_like(mic)
        ref[: clean.size] = clean
        mic_path = wav_dir / f"replay_mic_{phrase.replace(' ', '_')}.wav"
        ref_path = wav_dir / f"replay_ref_{phrase.replace(' ', '_')}.wav"
        write_wav(mic_path, mic)
        write_wav(ref_path, ref)
        for supp in ("on", "off"):
            add_clip(
                manifest,
                id=f"replay_{phrase.replace(' ', '_')}_{supp}",
                path=str(mic_path.relative_to(out_dir)),
                suite="replay_control",
                expected_phrase=label if supp == "off" else None,
                condition="self_playback",
                playback_ref_path=str(ref_path.relative_to(out_dir)),
                phrase_end_ms=phrase_end_ms(mic),
                source_type="synthetic",
                provenance="[SYNTHETIC / TTS]",
                suppression=supp,
                text=phrase,
            )

    man_path = out_dir / "manifest.json"
    payload = {
        "schema_version": "1.0",
        "provenance": "[SYNTHETIC / TTS]",
        "generator": "aether-wake/scripts/generate_dataset.py",
        "seed": 20261228,
        "noise_seconds_requested": noise_seconds,
        "clips": manifest,
    }
    man_path.write_text(json.dumps(payload, indent=2), encoding="utf-8")
    print(f"Wrote {len(manifest)} clips to {man_path}")
    return man_path


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", default=str(ROOT / "datasets" / "synthetic_v1"))
    parser.add_argument("--noise-seconds", type=float, default=3600.0)
    args = parser.parse_args()
    generate(Path(args.out), args.noise_seconds)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
