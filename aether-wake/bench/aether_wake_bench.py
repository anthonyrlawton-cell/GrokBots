#!/usr/bin/env python3
"""Deterministic headless benchmark runner for AETHER wake engine."""
from __future__ import annotations

import argparse
import json
import os
import statistics
import sys
import time
from collections import defaultdict
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "core"))
sys.path.insert(0, str(ROOT / "bench"))

from aether_wake_core.constants import FRAME_SAMPLES  # noqa: E402
from aether_wake_core.engine import EngineConfig, WakeEngine  # noqa: E402
from aether_wake_core.protocol import validate_wake_event  # noqa: E402
from aether_wake_core.wav_io import read_wav  # noqa: E402
from resources import cpu_seconds, realtime_cpu_percent, rss_mb  # noqa: E402


def percentile(values: list[float], p: float) -> float | None:
    if not values:
        return None
    ordered = sorted(values)
    if len(ordered) == 1:
        return float(ordered[0])
    k = (len(ordered) - 1) * (p / 100.0)
    lo = int(np.floor(k))
    hi = int(np.ceil(k))
    if lo == hi:
        return float(ordered[lo])
    return float(ordered[lo] * (hi - k) + ordered[hi] * (k - lo))


def run_clip(engine: WakeEngine, samples: np.ndarray, ref: np.ndarray | None) -> tuple[list, list]:
    engine.wakes.clear()
    engine.rejections.clear()
    engine.reset_stream_state()
    engine.feed_wav_samples(samples, ref)
    return list(engine.wakes), list(engine.rejections)


def stream_frames(engine: WakeEngine, samples: np.ndarray) -> None:
    """Feed PCM frames without flush() so file boundaries do not end the stream."""
    pcm = np.asarray(samples, dtype=np.int16).reshape(-1)
    for i in range(0, pcm.size, FRAME_SAMPLES):
        engine.process_frame(pcm[i : i + FRAME_SAMPLES])


def main() -> int:
    parser = argparse.ArgumentParser(description="AETHER wake benchmark")
    parser.add_argument("--manifest", required=True)
    parser.add_argument("--out-json", default=str(ROOT / "reports" / "benchmark-synthetic-v1.json"))
    parser.add_argument("--out-md", default=str(ROOT / "reports" / "benchmark.md"))
    parser.add_argument("--sensitivity", default="Balanced")
    parser.add_argument("--model", default=None)
    args = parser.parse_args()

    manifest_path = Path(args.manifest)
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    base = manifest_path.parent
    clips = manifest["clips"]

    cfg = EngineConfig(sensitivity=args.sensitivity, source="file_benchmark", recording_type="synthetic")
    if args.model:
        cfg.model_dir = Path(args.model)
    engine = WakeEngine(cfg)

    suite_stats = {
        "positive": {"n": 0, "hits": 0, "by_condition": defaultdict(lambda: {"n": 0, "hits": 0}), "latencies": [], "preroll_ok": 0},
        "confusable": {"n": 0, "false_accepts": 0, "reason_counts": defaultdict(int)},
        "conversation": {"n": 0, "false_accepts": 0, "seconds": 0.0},
        "noise": {"n": 0, "false_accepts": 0, "seconds": 0.0},
        "replay_control": {"on_wakes": 0, "off_wakes": 0, "on_suppressed": 0, "n_on": 0, "n_off": 0},
    }
    per_clip = []
    cpu_single_samples: list[float] = []
    cpu_total_samples: list[float] = []
    total_cpu_s = 0.0
    total_audio_s = 0.0
    wall0 = time.perf_counter()

    non_noise = [c for c in clips if c.get("suite") != "noise"]
    noise_clips = [c for c in clips if c.get("suite") == "noise"]

    for clip in non_noise:
        wav = read_wav(base / clip["path"])
        ref = None
        suppression = True
        if clip.get("playback_ref_path"):
            ref = read_wav(base / clip["playback_ref_path"]).samples
        if clip.get("suite") == "replay_control":
            suppression = clip.get("suppression", "on") == "on"
        engine.set_playback_suppression(suppression)
        engine.config.recording_type = "synthetic" if clip.get("source_type") == "synthetic" else "real_human"

        cpu0 = cpu_seconds()
        wakes, rejections = run_clip(engine, wav.samples, ref)
        cpu1 = cpu_seconds()
        duration_s = wav.samples.size / 16000.0
        single, total = realtime_cpu_percent(cpu1 - cpu0, duration_s)
        cpu_single_samples.append(single)
        cpu_total_samples.append(total)
        total_cpu_s += max(0.0, cpu1 - cpu0)
        total_audio_s += duration_s

        rec = {
            "id": clip["id"],
            "suite": clip["suite"],
            "condition": clip.get("condition"),
            "wakes": [w.to_dict() for w in wakes],
            "rejections": [r.reason_code for r in rejections],
            "duration_s": duration_s,
            "source_type": clip.get("source_type"),
            "cpu_single_core_pct": round(single, 2),
        }
        per_clip.append(rec)
        _accumulate_clip(clip, wakes, rejections, duration_s, rec, suite_stats)

    # Continuous 1-hour negative noise challenge on one persistent engine.
    engine.set_playback_suppression(True)
    engine.reset_stream_state()
    engine.wakes.clear()
    engine.rejections.clear()
    engine.start_listening()
    rss_start = rss_mb()
    rss_peak = rss_start
    rss_mid = rss_start
    rss_series: list[dict] = []
    noise_audio_s = sum(read_wav(base / c["path"]).samples.size / 16000.0 for c in noise_clips)
    noise_seen_s = 0.0
    mid_target = noise_audio_s / 2.0
    noise_cpu0 = cpu_seconds()
    noise_wake0 = engine.total_wakes

    for clip in noise_clips:
        wav = read_wav(base / clip["path"])
        cpu0 = cpu_seconds()
        wakes_before = engine.total_wakes
        # Boundary-free: process_frame only. Rolling 30 s Reset() stays inside the engine.
        stream_frames(engine, wav.samples)
        cpu1 = cpu_seconds()
        duration_s = wav.samples.size / 16000.0
        single, total = realtime_cpu_percent(cpu1 - cpu0, duration_s)
        cpu_single_samples.append(single)
        cpu_total_samples.append(total)
        total_cpu_s += max(0.0, cpu1 - cpu0)
        total_audio_s += duration_s
        noise_seen_s += duration_s
        rss_now = rss_mb()
        rss_peak = max(rss_peak, rss_now)
        if rss_mid == rss_start and noise_seen_s >= mid_target:
            rss_mid = rss_now
        new_wakes = engine.total_wakes - wakes_before
        rss_series.append(
            {
                "minute": int(round(noise_seen_s / 60.0)),
                "clip_id": clip["id"],
                "rss_mb": round(rss_now, 2),
                "elapsed_noise_s": round(noise_seen_s, 3),
            }
        )
        rec = {
            "id": clip["id"],
            "suite": "noise",
            "condition": clip.get("condition"),
            "wakes": [],
            "rejections": [],
            "new_wakes": new_wakes,
            "duration_s": duration_s,
            "source_type": clip.get("source_type"),
            "cpu_single_core_pct": round(single, 2),
            "rss_mb": round(rss_now, 2),
        }
        per_clip.append(rec)
        suite_stats["noise"]["n"] += 1
        suite_stats["noise"]["false_accepts"] += new_wakes
        suite_stats["noise"]["seconds"] += duration_s

    engine.flush()
    suite_stats["noise"]["false_accepts"] = engine.total_wakes - noise_wake0
    noise_cpu1 = cpu_seconds()
    rss_end = rss_mb()
    rss_peak = max(rss_peak, rss_end)
    if rss_mid == rss_start:
        rss_mid = rss_end

    elapsed = time.perf_counter() - wall0
    pos = suite_stats["positive"]
    recall = 100.0 * pos["hits"] / pos["n"] if pos["n"] else 0.0
    neg_fa = (
        suite_stats["confusable"]["false_accepts"]
        + suite_stats["conversation"]["false_accepts"]
        + suite_stats["noise"]["false_accepts"]
    )
    neg_seconds = (
        suite_stats["conversation"]["seconds"]
        + suite_stats["noise"]["seconds"]
        + sum(c["duration_s"] for c in per_clip if c["suite"] == "confusable")
    )
    fa_per_hr = (neg_fa / neg_seconds) * 3600.0 if neg_seconds else 0.0
    lat = pos["latencies"]
    preroll_rate = 100.0 * pos["preroll_ok"] / pos["hits"] if pos["hits"] else 0.0
    avg_single, avg_total = realtime_cpu_percent(total_cpu_s, total_audio_s)
    noise_single, noise_total = realtime_cpu_percent(noise_cpu1 - noise_cpu0, noise_audio_s)
    wall_rtf = (elapsed / total_audio_s) if total_audio_s else 0.0

    by_cond = {}
    for cond, st in pos["by_condition"].items():
        by_cond[cond] = {
            "n": st["n"],
            "hits": st["hits"],
            "recall_pct": round(100.0 * st["hits"] / st["n"], 2) if st["n"] else 0.0,
        }

    report = {
        "provenance": manifest.get("provenance", "[SYNTHETIC / TTS]"),
        "banner": "[SYNTHETIC / TTS BENCHMARK]",
        "production_ready": False,
        "sensitivity": args.sensitivity,
        "recall_pct": round(recall, 2),
        "false_activations": neg_fa,
        "negative_hours": round(neg_seconds / 3600.0, 4),
        "fa_per_hr": round(fa_per_hr, 4),
        "latency_ms": {
            "p50": None if not lat else round(percentile(lat, 50), 1),
            "p95": None if not lat else round(percentile(lat, 95), 1),
            "max": None if not lat else round(max(lat), 1),
        },
        "cpu_percent": {
            "metric": "real_time_streaming_cpu_percent = 100 * cpu_seconds / audio_duration_seconds",
            "single_core_eq_avg": round(avg_single, 2),
            "single_core_eq_peak": round(float(max(cpu_single_samples)), 2) if cpu_single_samples else 0.0,
            "total_multicore_avg": round(avg_total, 2),
            "total_multicore_peak": round(float(max(cpu_total_samples)), 2) if cpu_total_samples else 0.0,
            "noise_1h_single_core_eq": round(noise_single, 2),
            "noise_1h_total_multicore": round(noise_total, 2),
            "ncpu": os.cpu_count() or 1,
        },
        "offline_wall_clock": {
            "elapsed_s": round(elapsed, 2),
            "rtf": round(wall_rtf, 4),
            "note": "Offline unpaced batch RTF is reported separately and is not real-time streaming CPU %.",
        },
        "ram_mb": {
            "continuous_1h_noise": True,
            "start": round(rss_start, 2),
            "mid": round(rss_mid, 2),
            "end": round(rss_end, 2),
            "peak": round(rss_peak, 2),
            "delta_end_minus_start": round(rss_end - rss_start, 2),
            "samples_5min": rss_series,
            "stream_mode": "boundary_free_process_frame_single_flush_at_end",
        },
        "preroll_preservation_pct": round(preroll_rate, 2),
        "positive": {"n": pos["n"], "hits": pos["hits"], "by_condition": by_cond},
        "confusable": {
            "n": suite_stats["confusable"]["n"],
            "false_accepts": suite_stats["confusable"]["false_accepts"],
            "reason_counts": dict(suite_stats["confusable"]["reason_counts"]),
        },
        "conversation": suite_stats["conversation"],
        "noise": suite_stats["noise"],
        "replay_control": suite_stats["replay_control"],
        "elapsed_s": round(elapsed, 2),
        "targets": {
            "recall_ge_95": recall >= 95.0,
            "fa_per_hr_eq_0": fa_per_hr == 0.0 and neg_seconds >= 3600.0,
            "replay_on_zero_wakes": suite_stats["replay_control"]["on_wakes"] == 0,
            "replay_off_detects": suite_stats["replay_control"]["off_wakes"] > 0,
        },
        "human_hardware_gate": (
            "Remaining Human & Hardware Verification Gate: these numbers are "
            "[SYNTHETIC / TTS] only. Real human recordings and live Windows WASAPI "
            "mic/speaker hardware testing are required before any production sign-off."
        ),
        "clips": per_clip,
    }

    out_json = Path(args.out_json)
    out_md = Path(args.out_md)
    out_json.parent.mkdir(parents=True, exist_ok=True)
    out_json.write_text(json.dumps(report, indent=2), encoding="utf-8")
    out_md.write_text(render_md(report), encoding="utf-8")
    print(render_md(report))
    engine.close()
    return 0


def _accumulate_clip(clip, wakes, rejections, duration_s, rec, suite_stats) -> None:
    if clip["suite"] == "positive":
        suite_stats["positive"]["n"] += 1
        cond = clip.get("condition") or "normal"
        suite_stats["positive"]["by_condition"][cond]["n"] += 1
        expected = clip.get("expected_phrase")
        hit = any(w.phrase == expected for w in wakes)
        if hit:
            suite_stats["positive"]["hits"] += 1
            suite_stats["positive"]["by_condition"][cond]["hits"] += 1
            matched = next(w for w in wakes if w.phrase == expected)
            phrase_end = clip.get("phrase_end_ms")
            if phrase_end is not None:
                suite_stats["positive"]["latencies"].append(max(0, matched.monotonic_ms - int(phrase_end)))
            if matched.preroll_ms >= 1500 and matched.trigger_start_offset_ms >= 0:
                suite_stats["positive"]["preroll_ok"] += 1
            errs = validate_wake_event(matched.to_dict())
            if errs:
                rec["schema_errors"] = errs
    elif clip["suite"] == "confusable":
        suite_stats["confusable"]["n"] += 1
        if wakes:
            suite_stats["confusable"]["false_accepts"] += len(wakes)
        for r in rejections:
            suite_stats["confusable"]["reason_counts"][r.reason_code] += 1
    elif clip["suite"] == "conversation":
        suite_stats["conversation"]["n"] += 1
        suite_stats["conversation"]["false_accepts"] += len(wakes)
        suite_stats["conversation"]["seconds"] += duration_s
    elif clip["suite"] == "replay_control":
        suppression = clip.get("suppression", "on") == "on"
        if suppression:
            suite_stats["replay_control"]["n_on"] += 1
            suite_stats["replay_control"]["on_wakes"] += len(wakes)
            suite_stats["replay_control"]["on_suppressed"] += sum(
                1 for r in rejections if r.reason_code == "PLAYBACK_SUPPRESSED"
            )
        else:
            suite_stats["replay_control"]["n_off"] += 1
            suite_stats["replay_control"]["off_wakes"] += len(wakes)


def render_md(report: dict) -> str:
    cpu = report["cpu_percent"]
    ram = report["ram_mb"]
    lines = [
        "# AETHER benchmark report",
        "",
        f"**{report['banner']}**",
        "",
        "Production readiness: **NOT CLAIMED**. Synthetic/TTS results are engineering evidence only.",
        "",
        f"- Sensitivity: {report['sensitivity']}",
        f"- Recall: {report['recall_pct']}% ({report['positive']['hits']}/{report['positive']['n']})",
        f"- False activations: {report['false_activations']} over {report['negative_hours']} h negative audio",
        f"- FA/hr: {report['fa_per_hr']}",
        f"- Latency p50/p95/max ms: {report['latency_ms']['p50']} / {report['latency_ms']['p95']} / {report['latency_ms']['max']}",
        (
            f"- Real-time CPU % single-core-eq avg/peak: {cpu['single_core_eq_avg']} / {cpu['single_core_eq_peak']}"
        ),
        (
            f"- Real-time CPU % total multi-core avg/peak: {cpu['total_multicore_avg']} / {cpu['total_multicore_peak']}"
        ),
        (
            f"- Continuous 1h noise RAM RSS MB start/mid/end/peak: "
            f"{ram['start']} / {ram['mid']} / {ram['end']} / {ram['peak']}"
        ),
        "",
        "## Continuous 1-hour RSS samples (machine-generated)",
        "",
        "| Minute | Clip | RSS MB |",
        "|---|---|---|",
    ]
    for sample in ram.get("samples_5min") or []:
        lines.append(f"| {sample['minute']} | {sample['clip_id']} | {sample['rss_mb']} |")
    lines += [
        "",
        f"- Offline wall-clock RTF (not streaming CPU %): {report['offline_wall_clock']['rtf']}",
        f"- Pre-roll preservation: {report['preroll_preservation_pct']}%",
        "",
        "## Suite 1 positives by condition",
    ]
    for cond, st in report["positive"]["by_condition"].items():
        lines.append(f"- {cond}: {st['recall_pct']}% ({st['hits']}/{st['n']})")
    lines += [
        "",
        "## Suite 2 confusables",
        f"- clips: {report['confusable']['n']}, false accepts: {report['confusable']['false_accepts']}",
        f"- rejection counts: {report['confusable']['reason_counts']}",
        "",
        "## Suite 3 conversation",
        f"- seconds: {report['conversation']['seconds']}, false accepts: {report['conversation']['false_accepts']}",
        "",
        "## Suite 4 noise (continuous 1-hour stream)",
        f"- seconds: {report['noise']['seconds']}, false accepts: {report['noise']['false_accepts']}",
        "",
        "## Suite 5 replay control",
        f"- suppression ON wakes: {report['replay_control']['on_wakes']} (suppressed logs: {report['replay_control']['on_suppressed']})",
        f"- suppression OFF wakes: {report['replay_control']['off_wakes']}",
        "",
        "## Remaining Human & Hardware Verification Gate",
        report["human_hardware_gate"],
        "",
    ]
    return "\n".join(lines) + "\n"


if __name__ == "__main__":
    raise SystemExit(main())
