#!/usr/bin/env python3
"""Deterministic headless benchmark runner for AETHER wake engine."""
from __future__ import annotations

import argparse
import json
import statistics
import sys
import time
from collections import defaultdict
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "core"))

from aether_wake_core.engine import EngineConfig, WakeEngine  # noqa: E402
from aether_wake_core.protocol import validate_wake_event  # noqa: E402
from aether_wake_core.resources import ResourceMonitor  # noqa: E402
from aether_wake_core.wav_io import InvalidAudioError, read_wav  # noqa: E402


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
    engine.preroll = engine.preroll.__class__()
    engine.frontend = engine.frontend.__class__()
    engine.suppressor.reset()
    engine.verifier.last_wake_ms = None
    engine.verifier.last_confirmed_end_s = None
    engine.stream_samples = 0
    engine.stream_ms = 0
    engine._rebuild_recognizer()
    engine.feed_wav_samples(samples, ref)
    return list(engine.wakes), list(engine.rejections)


def main() -> int:
    parser = argparse.ArgumentParser(description="AETHER wake benchmark")
    parser.add_argument("--manifest", required=True)
    parser.add_argument("--out-json", default=str(ROOT / "reports" / "benchmark.json"))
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
    monitor = ResourceMonitor()
    rss_start = monitor.rss_mb()
    cpu_samples: list[float] = []
    rss_samples: list[float] = [rss_start]

    suite_stats = {
        "positive": {"n": 0, "hits": 0, "by_condition": defaultdict(lambda: {"n": 0, "hits": 0}), "latencies": [], "preroll_ok": 0},
        "confusable": {"n": 0, "false_accepts": 0, "reason_counts": defaultdict(int)},
        "conversation": {"n": 0, "false_accepts": 0, "seconds": 0.0},
        "noise": {"n": 0, "false_accepts": 0, "seconds": 0.0},
        "replay_control": {"on_wakes": 0, "off_wakes": 0, "on_suppressed": 0, "n_on": 0, "n_off": 0},
    }
    per_clip = []
    t0 = time.perf_counter()

    for clip in clips:
        wav = read_wav(base / clip["path"])
        ref = None
        suppression = True
        if clip.get("playback_ref_path"):
            ref = read_wav(base / clip["playback_ref_path"]).samples
        if clip.get("suite") == "replay_control":
            suppression = clip.get("suppression", "on") == "on"
        engine.set_playback_suppression(suppression)
        engine.config.recording_type = "synthetic" if clip.get("source_type") == "synthetic" else "real_human"

        wakes, rejections = run_clip(engine, wav.samples, ref)
        cpu_s, _, rss = monitor.sample()
        cpu_samples.append(cpu_s)
        rss_samples.append(rss)
        duration_s = wav.samples.size / 16000.0
        rec = {
            "id": clip["id"],
            "suite": clip["suite"],
            "condition": clip.get("condition"),
            "wakes": [w.to_dict() for w in wakes],
            "rejections": [r.reason_code for r in rejections],
            "duration_s": duration_s,
            "source_type": clip.get("source_type"),
        }
        per_clip.append(rec)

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
        elif clip["suite"] == "noise":
            suite_stats["noise"]["n"] += 1
            suite_stats["noise"]["false_accepts"] += len(wakes)
            suite_stats["noise"]["seconds"] += duration_s
        elif clip["suite"] == "replay_control":
            if suppression:
                suite_stats["replay_control"]["n_on"] += 1
                suite_stats["replay_control"]["on_wakes"] += len(wakes)
                suite_stats["replay_control"]["on_suppressed"] += sum(
                    1 for r in rejections if r.reason_code == "PLAYBACK_SUPPRESSED"
                )
            else:
                suite_stats["replay_control"]["n_off"] += 1
                suite_stats["replay_control"]["off_wakes"] += len(wakes)

    elapsed = time.perf_counter() - t0
    rss_end = monitor.rss_mb()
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
            "avg": round(float(statistics.mean(cpu_samples)), 2) if cpu_samples else 0.0,
            "peak": round(float(max(cpu_samples)), 2) if cpu_samples else 0.0,
        },
        "ram_mb": {
            "start": round(rss_start, 2),
            "end": round(rss_end, 2),
            "peak": round(float(max(rss_samples)), 2) if rss_samples else rss_end,
            "delta": round(rss_end - rss_start, 2),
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


def render_md(report: dict) -> str:
    lines = [
        f"# AETHER benchmark report",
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
        f"- CPU % avg/peak: {report['cpu_percent']['avg']} / {report['cpu_percent']['peak']}",
        f"- RAM RSS MB start/end/peak: {report['ram_mb']['start']} / {report['ram_mb']['end']} / {report['ram_mb']['peak']}",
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
        "## Suite 4 noise",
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
