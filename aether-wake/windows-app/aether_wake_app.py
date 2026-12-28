#!/usr/bin/env python3
"""Standalone Windows test app for the AETHER independent wake engine.

Microphone is OFF at launch. No capture device is opened until Start Listening.
"""
from __future__ import annotations

import json
import os
import queue
import sys
import threading
import time
import tkinter as tk
from collections import deque
from pathlib import Path
from tkinter import ttk

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "core"))
sys.path.insert(0, str(ROOT / "windows-app"))

from aether_wake_core.constants import SENSITIVITY_PRESETS  # noqa: E402
from aether_wake_core.engine import EngineConfig, WakeEngine  # noqa: E402
from aether_wake_core.ipc import LocalIpcBroadcaster  # noqa: E402
from aether_wake_core.wav_io import read_wav  # noqa: E402
from app_state import (  # noqa: E402
    STATUS_ERROR,
    STATUS_LISTENING,
    STATUS_MIC_OFF,
    STATUS_PLAYBACK,
    STATUS_WAKE,
    AppState,
)
from self_playback import (  # noqa: E402
    SelfPlaybackClipError,
    build_replay_pair,
    ensure_self_playback_clip,
    evaluate_self_playback_verdict,
    list_input_device_choices,
)
from wasapi_errors import WasapiDeviceError, hr_hex, hresult_from_exception

BG = "#0D1117"
CARD = "#161B22"
FG = "#F0F6FC"
SLATE = "#6E7681"
EMERALD = "#2EA043"
AMBER = "#D29922"
CYAN = "#39C5CF"
CRIMSON = "#F85149"


class AetherWakeApp:
    def __init__(self, root: tk.Tk) -> None:
        self.root = root
        self.state = AppState()
        self.state.launch()
        self.engine: WakeEngine | None = None
        self.ipc = LocalIpcBroadcaster()
        self.session = None
        self.worker: threading.Thread | None = None
        self.stop_flag = threading.Event()
        self.ui_q: queue.Queue = queue.Queue(maxsize=256)
        self.engine_lock = threading.Lock()
        self.wake_hold_until = 0.0
        self.selected_device = "Default"
        self.selected_device_id = "Default"
        self._device_list_error = ""
        try:
            self._device_choices = list_input_device_choices()
        except Exception as exc:  # noqa: BLE001
            self._device_choices = [{"id": "Default", "name": "Default", "label": "Default"}]
            hr, known = hresult_from_exception(exc)
            hr_text = hr_hex(hr) if known else f"{hr_hex(hr)} unknown"
            self._device_list_error = f"EnumAudioEndpoints failed (HRESULT {hr_text}): {exc}"
        self._device_by_label = {item["label"]: item for item in self._device_choices}
        self._build()
        if self._device_list_error:
            self.health.set(self._health_text({}) + f"\nDEVICE LIST ERROR  {self._device_list_error}")
            self._append_event(
                {
                    "event": "rejection",
                    "reason_code": "INVALID_AUDIO",
                    "detail": self._device_list_error,
                }
            )
        self.root.after(50, self._poll_ui)
        self.root.protocol("WM_DELETE_WINDOW", self._on_close)
        # Explicit: do not open the microphone at launch.
        assert self.state.mic_open is False
        assert self.state.status == STATUS_MIC_OFF

    def _build(self) -> None:
        self.root.title("AETHER Independent Wake Engine")
        self.root.configure(bg=BG)
        self.root.geometry("920x680")
        self.root.minsize(760, 560)

        banner = tk.Frame(self.root, bg=CARD, padx=16, pady=12)
        banner.pack(fill="x", padx=12, pady=12)
        self.status_var = tk.StringVar(value=STATUS_MIC_OFF)
        self.status_lbl = tk.Label(
            banner, textvariable=self.status_var, font=("Segoe UI", 22, "bold"), bg=CARD, fg=SLATE
        )
        self.status_lbl.pack(side="left")
        self.control_warn = tk.Label(banner, text="", font=("Segoe UI", 10, "bold"), bg=CARD, fg=AMBER)
        self.control_warn.pack(side="right")

        controls = tk.Frame(self.root, bg=BG)
        controls.pack(fill="x", padx=12)
        self.toggle_btn = tk.Button(
            controls,
            text="Start Listening",
            command=self._toggle,
            font=("Segoe UI", 14, "bold"),
            height=2,
            bg=EMERALD,
            fg=FG,
            activebackground=EMERALD,
        )
        self.toggle_btn.pack(side="left", padx=(0, 12))
        self.root.bind("<space>", lambda e: self._toggle())
        self.root.bind("<Control-l>", lambda e: self._toggle())

        phrase_box = tk.LabelFrame(controls, text="Active phrases", bg=CARD, fg=FG)
        phrase_box.pack(side="left", padx=8)
        self.var_online = tk.BooleanVar(value=True)
        self.var_seven = tk.BooleanVar(value=True)
        tk.Checkbutton(
            phrase_box, text="ACE Online", variable=self.var_online, command=self._phrases_changed,
            bg=CARD, fg=FG, selectcolor=BG, activebackground=CARD, activeforeground=FG,
        ).pack(anchor="w")
        tk.Checkbutton(
            phrase_box, text="ACE Seven", variable=self.var_seven, command=self._phrases_changed,
            bg=CARD, fg=FG, selectcolor=BG, activebackground=CARD, activeforeground=FG,
        ).pack(anchor="w")

        sens_box = tk.LabelFrame(controls, text="Sensitivity", bg=CARD, fg=FG)
        sens_box.pack(side="left", padx=8)
        self.sens_var = tk.StringVar(value="Balanced")
        for name in ("Strict", "Balanced", "Sensitive"):
            tk.Radiobutton(
                sens_box, text=name, value=name, variable=self.sens_var, command=self._sens_changed,
                bg=CARD, fg=FG, selectcolor=BG, activebackground=CARD, activeforeground=FG,
            ).pack(anchor="w")
        self.thr_lbl = tk.Label(sens_box, text=self._thr_text(), bg=CARD, fg=SLATE)
        self.thr_lbl.pack(anchor="w")

        extra = tk.Frame(controls, bg=BG)
        extra.pack(side="left", padx=8)
        tk.Label(extra, text="Input device", bg=BG, fg=FG).pack(anchor="w")
        self.device_var = tk.StringVar(value="Default")
        self.device_combo = ttk.Combobox(
            extra,
            textvariable=self.device_var,
            values=[item["label"] for item in self._device_choices],
            state="readonly",
            width=36,
        )
        self.device_combo.pack(anchor="w", pady=(0, 2))
        self.device_combo.bind("<<ComboboxSelected>>", self._device_changed)
        self.device_note = tk.Label(
            extra,
            text="Device change applies on the next Start Listening.",
            bg=BG,
            fg=SLATE,
            font=("Segoe UI", 8),
        )
        self.device_note.pack(anchor="w", pady=(0, 6))
        self.supp_var = tk.BooleanVar(value=True)
        tk.Checkbutton(
            extra, text="Self-playback suppression", variable=self.supp_var, command=self._supp_changed,
            bg=BG, fg=FG, selectcolor=CARD, activebackground=BG, activeforeground=FG,
        ).pack(anchor="w")
        tk.Button(extra, text="Test Self-Playback", command=self._test_self_playback, bg=CARD, fg=FG).pack(
            anchor="w", pady=6
        )

        panels = tk.Frame(self.root, bg=BG)
        panels.pack(fill="both", expand=True, padx=12, pady=12)
        left = tk.LabelFrame(panels, text="Capture quality & pipeline health", bg=CARD, fg=FG)
        left.pack(side="left", fill="both", expand=True, padx=(0, 8))
        self.health = tk.StringVar(value=self._health_text({}))
        tk.Label(left, textvariable=self.health, justify="left", bg=CARD, fg=FG, font=("Consolas", 10)).pack(
            anchor="nw", padx=8, pady=8
        )

        right = tk.LabelFrame(panels, text="Live event & rejection log", bg=CARD, fg=FG)
        right.pack(side="left", fill="both", expand=True)
        filt = tk.Frame(right, bg=CARD)
        filt.pack(fill="x")
        self.filter_var = tk.StringVar(value="All")
        for name in ("All", "Wakes", "Rejections"):
            tk.Radiobutton(
                filt, text=name, value=name, variable=self.filter_var, command=self._refresh_log,
                bg=CARD, fg=FG, selectcolor=BG, activebackground=CARD,
            ).pack(side="left")
        tk.Button(filt, text="Clear", command=self._clear_log, bg=BG, fg=FG).pack(side="right", padx=4)
        tk.Button(filt, text="Export JSONL", command=self._export_log, bg=BG, fg=FG).pack(side="right")
        self.log = tk.Listbox(right, bg=BG, fg=FG, font=("Consolas", 9))
        self.log.pack(fill="both", expand=True, padx=6, pady=6)
        self._events: deque[dict] = deque(maxlen=400)

    def _thr_text(self) -> str:
        p = SENSITIVITY_PRESETS[self.sens_var.get()]
        return f"min_word {p['min_word_conf']:.2f}  phrase_mean {p['phrase_mean_conf']:.2f}"

    def _health_text(self, d: dict) -> str:
        return (
            f"RMS {d.get('rms_dbfs', -120):6.1f} dBFS    Peak {d.get('peak_dbfs', -120):6.1f} dBFS\n"
            f"Clipping {'CLIPPED' if d.get('clipped') else 'OK'}    clipped windows {d.get('clipped_windows', 0)}\n"
            f"Noise floor {d.get('noise_floor_dbfs', -120):6.1f} dBFS    SNR {d.get('snr_db', 0):5.1f} dB    "
            f"gain +{d.get('gain_db', 0):4.1f} dB\n"
            f"Pre-roll {d.get('preroll_fill_percent', 0):5.1f}%   {d.get('preroll_retained_ms', 0)} / 2000 ms   "
            f"dropped_frames {d.get('preroll_dropped_frames', 0)}\n"
            f"Playback {'Active' if d.get('playback_suppression_active') else 'Inactive'}   "
            f"loopback {d.get('loopback_dbfs', -120):6.1f} dBFS   corr {d.get('echo_corr', 0):.2f}\n"
            f"CPU {d.get('cpu_percent', 0):5.1f}%    RAM {d.get('ram_mb', 0):6.1f} MB    mic_open={self.state.mic_open}"
        )

    def _set_status(self, status: str) -> None:
        colors = {
            STATUS_MIC_OFF: SLATE,
            STATUS_LISTENING: EMERALD,
            STATUS_PLAYBACK: AMBER,
            STATUS_WAKE: CYAN,
            STATUS_ERROR: CRIMSON,
        }
        self.status_var.set(status)
        self.status_lbl.configure(fg=colors.get(status, FG))

    def _toggle(self) -> None:
        if self.state.listening:
            self._stop()
        else:
            self._start()

    def _start(self) -> None:
        self.state.set_phrases(self.var_online.get(), self.var_seven.get())
        if not self.state.ace_online and not self.state.ace_seven:
            self.state.mark_error("At least one activation phrase must remain checked.")
            self._set_status(STATUS_ERROR)
            return
        try:
            cfg = EngineConfig(
                enable_ace_online=self.state.ace_online,
                enable_ace_seven=self.state.ace_seven,
                sensitivity=self.state.sensitivity,
                playback_suppression=self.state.suppression_enabled,
                source="live_mic",
                recording_type="real_human",
            )
            self.engine = WakeEngine(cfg, on_wake=self._on_wake, on_rejection=self._on_rej, on_diagnostic=self._on_diag)
            with self.engine_lock:
                self.engine.start_listening()
                self.engine.mic_open = True
            if os.name == "nt":
                from wasapi_capture import WasapiSession

                self.session = WasapiSession(
                    device_name=self.selected_device,
                    device_id=self.selected_device_id,
                )
                self.session.open()
            else:
                self.session = None
            self.state.start_listening()
            self.ipc.start()
            self.stop_flag.clear()
            self.worker = threading.Thread(target=self._audio_loop, daemon=True)
            self.worker.start()
            self.toggle_btn.configure(text="Stop Listening", bg=CRIMSON)
            self._set_status(STATUS_LISTENING)
        except WasapiDeviceError as exc:
            self._fail_start(exc.detail())
        except Exception as exc:  # noqa: BLE001
            self._fail_start(str(exc))

    def _fail_start(self, detail: str) -> None:
        self.stop_flag.set()
        if self.worker:
            self.worker.join(timeout=1.0)
            self.worker = None
        if self.session:
            self.session.close()
            self.session = None
        if self.engine:
            with self.engine_lock:
                self.engine.stop_listening()
                self.engine.close()
                self.engine = None
        self.ipc.stop()
        self.state.mark_error(detail)
        self.toggle_btn.configure(text="Start Listening", bg=EMERALD)
        self._set_status(STATUS_ERROR)
        self.health.set(self._health_text({}) + f"\nCAPTURE ERROR  {detail}")
        self._append_event({"event": "rejection", "reason_code": "INVALID_AUDIO", "detail": detail})

    def _stop(self) -> None:
        self.stop_flag.set()
        if self.worker:
            self.worker.join(timeout=1.0)
        if self.session:
            self.session.close()
            self.session = None
        if self.engine:
            with self.engine_lock:
                self.engine.stop_listening()
                self.engine.close()
                self.engine = None
        self.ipc.stop()
        self.state.stop_listening()
        self.toggle_btn.configure(text="Start Listening", bg=EMERALD)
        self._set_status(STATUS_MIC_OFF)

    def _audio_loop(self) -> None:
        pending = np.zeros(0, dtype=np.int16)
        pending_ref = np.zeros(0, dtype=np.int16)
        while not self.stop_flag.is_set():
            if os.name == "nt" and self.session is not None:
                try:
                    mic, ref = self.session.read_frames(320)
                except WasapiDeviceError as exc:
                    self._enqueue_ui(("capture_error", {"detail": exc.detail()}))
                    self.stop_flag.set()
                    break
            else:
                # Linux GUI smoke path: feed silence so the UI can be inspected
                # without claiming a real microphone benchmark.
                mic = np.zeros(320, dtype=np.int16)
                ref = np.zeros(320, dtype=np.int16)
                time.sleep(0.02)
            if self.engine is None:
                break
            with self.engine_lock:
                if self.engine is not None:
                    self.engine.process_frame(mic, ref)

    def _enqueue_ui(self, item) -> None:
        try:
            self.ui_q.put_nowait(item)
        except queue.Full:
            try:
                self.ui_q.get_nowait()
            except queue.Empty:
                pass
            try:
                self.ui_q.put_nowait(item)
            except queue.Full:
                pass

    def _on_wake(self, event, preroll) -> None:
        self._enqueue_ui(("wake", event.to_dict()))
        self.ipc.publish(event.to_dict())
        print(event.to_json(), flush=True)

    def _on_rej(self, event) -> None:
        self._enqueue_ui(("rej", event.to_dict()))

    def _on_diag(self, frame) -> None:
        self._enqueue_ui(("diag", frame.to_dict()))

    def _poll_ui(self) -> None:
        try:
            while True:
                kind, payload = self.ui_q.get_nowait()
                if kind == "diag":
                    self.health.set(self._health_text(payload))
                    if payload.get("playback_suppression_active") and self.state.listening:
                        self._set_status(STATUS_PLAYBACK)
                    elif self.state.listening and time.time() > self.wake_hold_until:
                        self._set_status(STATUS_LISTENING)
                elif kind == "wake":
                    self.wake_hold_until = time.time() + 1.5
                    self._set_status(STATUS_WAKE)
                    self._append_event(payload)
                elif kind == "capture_error":
                    detail = payload.get("detail", "capture device failed")
                    self._fail_start(detail)
                else:
                    self._append_event(payload)
        except queue.Empty:
            pass
        self.root.after(50, self._poll_ui)

    def _append_event(self, payload: dict) -> None:
        self._events.append(payload)
        self._refresh_log()

    def _refresh_log(self) -> None:
        self.log.delete(0, "end")
        mode = self.filter_var.get()
        for item in list(self._events)[-400:]:
            if mode == "Wakes" and item.get("event") != "wake":
                continue
            if mode == "Rejections" and item.get("event") != "rejection":
                continue
            if item.get("event") == "wake":
                line = f"WAKE {item.get('phrase')} score={item.get('score')} latency={item.get('detection_latency_ms')} ms"
            else:
                line = f"{item.get('reason_code')}  {item.get('candidate_text', '')}  {item.get('detail', '')}"
            self.log.insert("end", line)
        self.log.see("end")

    def _clear_log(self) -> None:
        self._events.clear()
        self._refresh_log()

    def _export_log(self) -> None:
        out = ROOT / "reports" / "ui-events.jsonl"
        out.parent.mkdir(parents=True, exist_ok=True)
        with out.open("w", encoding="utf-8") as handle:
            for item in self._events:
                handle.write(json.dumps(item) + "\n")

    def _phrases_changed(self) -> None:
        ok = self.state.set_phrases(self.var_online.get(), self.var_seven.get())
        if not ok:
            self.var_online.set(self.state.ace_online)
            self.var_seven.set(self.state.ace_seven)
            return
        if self.engine:
            with self.engine_lock:
                if self.engine is not None:
                    self.engine.set_phrases(self.state.ace_online, self.state.ace_seven)

    def _sens_changed(self) -> None:
        self.state.set_sensitivity(self.sens_var.get())
        self.thr_lbl.configure(text=self._thr_text())
        if self.engine:
            with self.engine_lock:
                if self.engine is not None:
                    self.engine.set_sensitivity(self.state.sensitivity)

    def _supp_changed(self) -> None:
        self.state.suppression_enabled = bool(self.supp_var.get())
        if self.engine:
            with self.engine_lock:
                if self.engine is not None:
                    self.engine.set_playback_suppression(self.state.suppression_enabled)
        self.control_warn.configure(
            text="" if self.state.suppression_enabled else "[CONTROL MODE: SUPPRESSION OFF]"
        )

    def _device_changed(self, _event=None) -> None:
        label = self.device_var.get() or "Default"
        choice = self._device_by_label.get(label) or {"id": "Default", "label": "Default", "name": "Default"}
        self.selected_device = choice.get("label") or "Default"
        self.selected_device_id = choice.get("id") or "Default"
        if self.state.listening:
            self.device_note.configure(text="Device change applies on the next Start Listening.")
        else:
            self.device_note.configure(text="Selected device will be used when you Start Listening.")

    def _test_self_playback(self) -> None:
        if not self.state.listening or self.engine is None:
            self._append_event(
                {
                    "event": "rejection",
                    "reason_code": "MIC_STOPPED",
                    "detail": "Start Listening before Test Self-Playback.",
                }
            )
            return
        try:
            clip = read_wav(ensure_self_playback_clip()).samples
        except SelfPlaybackClipError as exc:
            self._stop()
            self.state.mark_error(str(exc))
            self._set_status(STATUS_ERROR)
            self._append_event({"event": "rejection", "reason_code": "INVALID_AUDIO", "detail": str(exc)})
            return
        mic, ref = build_replay_pair(clip)
        with self.engine_lock:
            if self.engine is None:
                return
            before_wakes = self.engine.total_wakes
            before_suppressed = self.engine.total_playback_suppressed
            self.engine.set_playback_suppression(True)
            for i in range(0, mic.size, 320):
                self.engine.process_frame(mic[i : i + 320], ref[i : i + 320])
            self.engine.flush()
            new_wakes = self.engine.total_wakes - before_wakes
            suppressed = self.engine.total_playback_suppressed - before_suppressed
        passed, verdict = evaluate_self_playback_verdict(new_wakes, suppressed)
        if passed:
            self._set_status(STATUS_PLAYBACK)
            self._append_event(
                {
                    "event": "rejection",
                    "reason_code": "PLAYBACK_SUPPRESSED",
                    "detail": f"{verdict}: wakes_emitted={new_wakes}, suppressed_logs={suppressed}",
                }
            )
        else:
            self._set_status(STATUS_ERROR)
            self._append_event(
                {
                    "event": "self_playback_result",
                    "passed": False,
                    "detail": f"{verdict}: wakes_emitted={new_wakes}, suppressed_logs={suppressed}",
                }
            )

    def _on_close(self) -> None:
        if self.state.listening:
            self._stop()
        self.root.destroy()


def main() -> int:
    root = tk.Tk()
    AetherWakeApp(root)
    root.mainloop()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
