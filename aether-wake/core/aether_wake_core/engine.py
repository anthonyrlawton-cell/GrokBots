"""Two-stage streaming wake engine: Vosk competing-grammar WFST + Stage-2 verifier."""
from __future__ import annotations

import json
import os
from collections import deque
from dataclasses import dataclass, field
from pathlib import Path
from typing import Callable, Optional

import numpy as np

from .aec import PlaybackSuppressor
from .constants import (
    COOLDOWN_MS,
    FRAME_SAMPLES,
    PHRASE_LABELS,
    RESET_DEFER_MS,
    RESET_INTERVAL_MS,
    SAMPLE_RATE,
    TARGET_ACE_ONLINE,
    TARGET_ACE_SEVEN,
)
from .frontend import FrontEnd, pcm16_rms_dbfs
from .grammar import GrammarPlan, build_grammar, confusable_labels, phrase_is_partial_token
from .preroll import PreRollBuffer
from .protocol import DiagnosticFrame, RejectionEvent, WakeEvent
from .resources import ResourceMonitor
from .verifier import Candidate, Stage2Verifier, WordSpan
from .wav_io import InvalidAudioError, validate_frame

OnWake = Callable[[WakeEvent, np.ndarray], None]
OnRejection = Callable[[RejectionEvent], None]
OnDiagnostic = Callable[[DiagnosticFrame], None]


def default_model_dir() -> Path:
    env = os.environ.get("AETHER_VOSK_MODEL")
    if env:
        return Path(env)
    return Path(__file__).resolve().parents[2] / "models" / "vosk-model-small-en-us-0.15"


@dataclass
class EngineConfig:
    model_dir: Path = field(default_factory=default_model_dir)
    enable_ace_online: bool = True
    enable_ace_seven: bool = True
    sensitivity: str = "Balanced"
    playback_suppression: bool = True
    strict_playback_mute: bool = False
    source: str = "file_benchmark"
    recording_type: str = "synthetic"
    cooldown_ms: int = COOLDOWN_MS
    emit_diagnostics_every_frames: int = 5
    history_maxlen: int = 500


class WakeEngine:
    """Portable wake engine. Microphone capture is never opened by this class."""

    def __init__(
        self,
        config: Optional[EngineConfig] = None,
        on_wake: Optional[OnWake] = None,
        on_rejection: Optional[OnRejection] = None,
        on_diagnostic: Optional[OnDiagnostic] = None,
    ) -> None:
        self.config = config or EngineConfig()
        self.on_wake = on_wake
        self.on_rejection = on_rejection
        self.on_diagnostic = on_diagnostic

        self.listening = False
        self.mic_open = False  # engine itself never opens a device
        self._vosk = None
        self._model = None
        self._rec = None
        self._first_word_rec = None
        self.grammar: Optional[GrammarPlan] = None
        self._confusables: set[str] = set()
        self.recognizer_rebuilds = 0
        self._grammar_key: Optional[tuple[bool, bool]] = None

        self.frontend = FrontEnd()
        self.preroll = PreRollBuffer()
        self.suppressor = PlaybackSuppressor(
            enabled=self.config.playback_suppression,
            strict_mute=self.config.strict_playback_mute,
        )
        self.verifier = Stage2Verifier(
            sensitivity=self.config.sensitivity,
            enable_ace_online=self.config.enable_ace_online,
            enable_ace_seven=self.config.enable_ace_seven,
            cooldown_ms=self.config.cooldown_ms,
        )
        self.resources = ResourceMonitor()

        self.stream_samples = 0
        self.stream_ms = 0
        self._epoch_samples = 0
        self._vosk_fed_samples = 0
        self._timestamp_origin_samples = 0
        self._frames = 0
        self._last_reset_ms = 0
        self._reset_defer_until_ms = 0
        self._last_partial = ""
        self._partial_stable_ms = 0
        self._partial_first_ms = 0
        self._last_handled_partial = ""
        self._suppress_latch_until_ms = 0
        self.last_preroll = np.zeros(0, dtype=np.int16)
        maxlen = max(1, int(self.config.history_maxlen))
        self.wakes: deque[WakeEvent] = deque(maxlen=maxlen)
        self.rejections: deque[RejectionEvent] = deque(maxlen=maxlen)
        self.total_wakes = 0
        self.total_rejections = 0
        self.total_playback_suppressed = 0
        self.rejection_counts: dict[str, int] = {}
        self.status = "MIC OFF"
        self._load_vosk()

    def _load_vosk(self) -> None:
        model_dir = Path(self.config.model_dir)
        if not model_dir.is_dir():
            raise FileNotFoundError(
                f"Vosk model missing at {model_dir}. Run scripts/fetch_model.py first."
            )
        from vosk import KaldiRecognizer, Model, SetLogLevel

        SetLogLevel(-1)
        self._vosk = (Model, KaldiRecognizer)
        self._model = Model(str(model_dir))
        self._rebuild_recognizer()
        self._ensure_first_word_recognizer()

    def _rebuild_recognizer(self) -> None:
        Model, KaldiRecognizer = self._vosk
        self.grammar = build_grammar(
            self._model.vosk_model_find_word,
            enable_ace_online=self.config.enable_ace_online,
            enable_ace_seven=self.config.enable_ace_seven,
        )
        self._confusables = confusable_labels(self.grammar)
        rec = KaldiRecognizer(self._model, SAMPLE_RATE, json.dumps(self.grammar.phrases))
        rec.SetWords(True)
        rec.SetPartialWords(True)
        self._rec = rec
        self.recognizer_rebuilds += 1
        self._grammar_key = (self.config.enable_ace_online, self.config.enable_ace_seven)
        self._vosk_fed_samples = 0
        self._timestamp_origin_samples = 0
        self._reset_decoder_bookkeeping()

    def _ensure_first_word_recognizer(self) -> None:
        if self._first_word_rec is not None:
            return
        _, KaldiRecognizer = self._vosk
        rec = KaldiRecognizer(
            self._model,
            SAMPLE_RATE,
            json.dumps(["ace", "pace", "base", "case", "face", "grace", "[unk]"]),
        )
        rec.SetWords(True)
        self._first_word_rec = rec

    def _reset_decoder_bookkeeping(self) -> None:
        # Vosk Reset()/FinalResult() do not rewind word timestamps; they stay
        # cumulative from recognizer creation. Clip-relative time subtracts origin.
        self._epoch_samples = self._timestamp_origin_samples
        self._last_partial = ""
        self._partial_stable_ms = 0
        self._last_handled_partial = ""

    def _reset_decoder(self) -> None:
        """Reuse the primary WFST. Rebuild only when phrase configuration changes."""
        if self._rec is None:
            self._rebuild_recognizer()
            return
        self._rec.Reset()
        self._rec.SetWords(True)
        self._rec.SetPartialWords(True)
        self._reset_decoder_bookkeeping()

    def reset_stream_state(self) -> None:
        """Reset per-clip audio state without reconstructing the Kaldi WFST."""
        self.preroll = PreRollBuffer()
        self.frontend = FrontEnd()
        self.suppressor.reset()
        self.verifier.last_wake_ms = None
        self.verifier.last_confirmed_end_s = None
        self.stream_samples = 0
        self.stream_ms = 0
        self._frames = 0
        self._last_reset_ms = 0
        self._reset_defer_until_ms = 0
        self._suppress_latch_until_ms = 0
        self._timestamp_origin_samples = self._vosk_fed_samples
        self._reset_decoder()

    def start_listening(self) -> None:
        self.listening = True
        self.status = "LISTENING"
        self._last_reset_ms = self.stream_ms

    def stop_listening(self) -> None:
        self.listening = False
        self.mic_open = False
        self.status = "MIC OFF"
        self.suppressor.reset()

    def set_phrases(self, ace_online: bool, ace_seven: bool) -> None:
        if not ace_online and not ace_seven:
            raise ValueError("At least one activation phrase must remain enabled")
        self.config.enable_ace_online = ace_online
        self.config.enable_ace_seven = ace_seven
        self.verifier.enable_ace_online = ace_online
        self.verifier.enable_ace_seven = ace_seven
        key = (ace_online, ace_seven)
        if key != self._grammar_key:
            self._rebuild_recognizer()

    def set_sensitivity(self, preset: str) -> None:
        self.config.sensitivity = preset
        self.verifier.set_sensitivity(preset)

    def set_playback_suppression(self, enabled: bool) -> None:
        self.config.playback_suppression = enabled
        self.suppressor.enabled = enabled
        if not enabled:
            self.suppressor.reset()

    def read_preroll_pcm16(self) -> np.ndarray:
        return self.preroll.snapshot()

    def process_bytes(self, frame: bytes, playback_ref: Optional[bytes] = None) -> None:
        try:
            raw = validate_frame(frame)
            ref = None if playback_ref is None else validate_frame(playback_ref)
        except InvalidAudioError as exc:
            self._reject("INVALID_AUDIO", "", exc.detail)
            return
        self.process_frame(raw, ref)

    def process_frame(self, frame, playback_ref=None) -> None:
        try:
            raw = validate_frame(frame)
        except InvalidAudioError as exc:
            self._reject("INVALID_AUDIO", "", exc.detail)
            return

        if raw.size == 0:
            self._reject("INVALID_AUDIO", "", "zero-length frame")
            return

        if not self.listening:
            self._reject("MIC_STOPPED", "", "Ignored: microphone listening is stopped.")
            return

        # Consume in 20 ms hops; leftover tail is still processed as a short frame.
        offset = 0
        ref_all = None if playback_ref is None else np.asarray(playback_ref, dtype=np.int16).reshape(-1)
        while offset < raw.size:
            hop = raw[offset : offset + FRAME_SAMPLES]
            ref_hop = None
            if ref_all is not None:
                ref_hop = ref_all[offset : offset + hop.size]
                if ref_hop.size < hop.size:
                    pad = np.zeros(hop.size, dtype=np.int16)
                    pad[: ref_hop.size] = ref_hop
                    ref_hop = pad
            self._process_hop(hop, ref_hop)
            offset += hop.size

    def flush(self) -> None:
        if self._rec is None:
            return
        try:
            payload = json.loads(self._rec.FinalResult())
        except Exception:
            return
        text = (payload.get("text") or "").strip()
        words = payload.get("result") or []
        if text:
            self._handle_hypothesis(text, words, flushed=True)
        self._reset_decoder()

    def close(self) -> None:
        self.suppressor.close()
        self._rec = None
        self._first_word_rec = None
        self._model = None

    def _process_hop(self, hop: np.ndarray, ref_hop: Optional[np.ndarray]) -> None:
        raw = np.asarray(hop, dtype=np.int16).reshape(-1)
        self.preroll.push(raw)
        cleaned = self.suppressor.process(raw, ref_hop, frame_ms=max(1, int(round(1000.0 * raw.size / SAMPLE_RATE))))
        decoded = self.frontend.process(cleaned if cleaned.size == raw.size else raw)

        self.stream_samples += raw.size
        self.stream_ms = int(round(1000.0 * self.stream_samples / SAMPLE_RATE))
        if self.suppressor.active:
            # Hold the gate across the Stage-1 completion delay so a wake cannot
            # fire a few frames after loopback energy drops.
            self._suppress_latch_until_ms = self.stream_ms + 600
        self._frames += 1

        if self.suppressor.active:
            self.status = "PLAYBACK SUPPRESSED"
        elif self.listening and self.status != "WAKE DETECTED":
            self.status = "LISTENING"

        accepted = bool(self._rec.AcceptWaveform(decoded.tobytes()))
        self._vosk_fed_samples += int(decoded.size)
        best_text = self._best_path_partial()
        aligned = self._aligned_partial()

        if best_text == self._last_partial and best_text:
            self._partial_stable_ms += 20
        else:
            if best_text:
                self._partial_first_ms = self.stream_ms
            self._partial_stable_ms = 20 if best_text else 0
            self._last_partial = best_text

        handled = False
        if accepted:
            payload = json.loads(self._rec.Result())
            text = (payload.get("text") or "").strip()
            words = payload.get("result") or []
            if text:
                self._handle_hypothesis(text, words, flushed=False)
                handled = True
            self._after_utterance_boundary()
        else:
            handled = self._maybe_early_complete(best_text, aligned)

        if not handled:
            self._maybe_reset()

        if self._frames % self.config.emit_diagnostics_every_frames == 0:
            self._emit_diagnostic()

    def _best_path_partial(self) -> str:
        # Word-aligned partials stay empty on vosk-model-small-en-us-0.15 until an
        # utterance boundary. Best-path partial text is therefore read as well so
        # triggers can fire without waiting for trailing silence.
        self._rec.SetPartialWords(False)
        payload = json.loads(self._rec.PartialResult())
        self._rec.SetPartialWords(True)
        return (payload.get("partial") or "").strip()

    def _aligned_partial(self) -> dict:
        self._rec.SetPartialWords(True)
        return json.loads(self._rec.PartialResult())

    def _maybe_early_complete(self, best_text: str, aligned: dict) -> bool:
        cleaned = " ".join(tok for tok in best_text.split() if tok != "[unk]").strip()
        if not cleaned or cleaned == self._last_handled_partial:
            return False

        targets = self.verifier.enabled_targets()
        two_word = cleaned in targets or (cleaned in self._confusables and " " in cleaned)
        standalone_confusable = cleaned in self._confusables and " " not in cleaned

        # Early-complete targets only after the traceback has caught up.
        # Do not early-reject "ace …" confusables: Vosk often visits
        # "ace offline" before settling on "ace online".
        if cleaned in targets and self._partial_stable_ms >= 300:
            payload = json.loads(self._rec.FinalResult())
            text = (payload.get("text") or cleaned).strip()
            words = payload.get("result") or aligned.get("partial_result") or []
            final_clean = " ".join(tok for tok in text.lower().split() if tok != "[unk]").strip()
            use_text = final_clean if final_clean in targets else cleaned
            self._handle_hypothesis(use_text, words, flushed=True)
            self._last_handled_partial = cleaned
            self._reset_decoder()
            return True

        confusable_two = cleaned in self._confusables and " " in cleaned and not cleaned.startswith("ace ")
        if confusable_two and self._partial_stable_ms >= 160:
            payload = json.loads(self._rec.FinalResult())
            words = payload.get("result") or []
            self._handle_hypothesis(cleaned, words, flushed=True)
            self._last_handled_partial = cleaned
            self._reset_decoder()
            return True

        ace_confusable = cleaned in {"ace offline", "ace eleven", "ace of spades"}
        if ace_confusable and self._partial_stable_ms >= 450:
            payload = json.loads(self._rec.FinalResult())
            words = payload.get("result") or []
            self._handle_hypothesis(cleaned, words, flushed=True)
            self._last_handled_partial = cleaned
            self._reset_decoder()
            return True

        if standalone_confusable and self._partial_stable_ms >= 280:
            # Allow "ace" to grow into "ace online" / "ace seven" before rejecting.
            if cleaned == "ace" and (self.config.enable_ace_online or self.config.enable_ace_seven):
                if self.stream_ms - self._partial_first_ms < 1100:
                    return False
            payload = json.loads(self._rec.FinalResult())
            text = (payload.get("text") or cleaned).strip()
            words = payload.get("result") or []
            self._handle_hypothesis(text if text else cleaned, words, flushed=True)
            self._last_handled_partial = cleaned
            self._reset_decoder()
            return True
        return False

    def _after_utterance_boundary(self) -> None:
        self._last_partial = ""
        self._partial_stable_ms = 0
        self._last_handled_partial = ""

    def _maybe_reset(self) -> None:
        if self.stream_ms - self._last_reset_ms < RESET_INTERVAL_MS:
            return
        partial = self._last_partial
        if partial.startswith("ace") or partial.startswith("base") or partial.startswith("case"):
            if self._reset_defer_until_ms == 0:
                self._reset_defer_until_ms = self.stream_ms + RESET_DEFER_MS
            if self.stream_ms < self._reset_defer_until_ms:
                return
        self._rec.Reset()
        self._epoch_samples = self._timestamp_origin_samples
        self._last_reset_ms = self.stream_ms
        self._reset_defer_until_ms = 0
        self._last_partial = ""

    def _handle_hypothesis(self, text: str, words_json: list, flushed: bool) -> None:
        cleaned = " ".join(tok for tok in text.lower().split() if tok != "[unk]").strip()
        if not cleaned:
            return
        spans = [
            WordSpan(
                word=str(item.get("word", "")),
                start_s=float(item.get("start", 0.0)) - (self._timestamp_origin_samples / SAMPLE_RATE),
                end_s=float(item.get("end", 0.0)) - (self._timestamp_origin_samples / SAMPLE_RATE),
                conf=float(item.get("conf", 0.0)),
            )
            for item in words_json
        ]
        candidate = Candidate(text=cleaned, words=spans, stream_time_ms=self.stream_ms)
        start_s = spans[0].start_s if spans else max(0.0, self.stream_ms / 1000.0 - 1.0)
        end_s = spans[-1].end_s if spans else self.stream_ms / 1000.0
        start_abs = int(start_s * SAMPLE_RATE)
        end_abs = int(end_s * SAMPLE_RATE)
        phrase_pcm = self.preroll.window_for_span(start_abs, end_abs)
        if phrase_pcm.size == 0:
            phrase_pcm = self.preroll.snapshot()

        suppressed_now = self.config.playback_suppression and (
            self.suppressor.active or self.stream_ms <= self._suppress_latch_until_ms
        )
        result = self.verifier.verify(
            candidate,
            phrase_pcm,
            self.stream_ms,
            playback_suppressed=suppressed_now,
            listening=self.listening,
        )
        if result.accepted and not self._first_word_is_ace(phrase_pcm, spans, start_abs):
            self._reject(
                "CONFUSABLE_REJECTED",
                cleaned,
                'Rejected confusable phrase: first-word competing decode did not confirm "ace".',
            )
            return

        if result.accepted:
            trigger_start_abs = int(result.trigger_start_s * SAMPLE_RATE)
            latency = max(0, self.stream_ms - int(round(result.trigger_end_s * 1000.0)))
            event = WakeEvent(
                phrase=result.phrase_label or PHRASE_LABELS.get(cleaned, cleaned),
                monotonic_ms=self.stream_ms,
                score=result.score,
                min_word_score=result.min_word_score,
                threshold=result.threshold,
                detection_latency_ms=latency,
                preroll_ms=self.preroll.retained_ms,
                trigger_start_offset_ms=self.preroll.trigger_offset_ms(trigger_start_abs),
                capture_snr_db=self.frontend.last_snr_db,
                source=self.config.source,
                recording_type=self.config.recording_type,
            )
            self.verifier.mark_wake(self.stream_ms, result.trigger_end_s)
            self.last_preroll = self.preroll.snapshot()
            self.wakes.append(event)
            self.total_wakes += 1
            self.status = "WAKE DETECTED"
            if self.on_wake:
                self.on_wake(event, self.last_preroll)
            return

        if result.reason_code:
            self._reject(result.reason_code, cleaned, result.detail)

    def _first_word_is_ace(self, phrase_pcm: np.ndarray, spans: list[WordSpan], start_abs: int) -> bool:
        ace = next((w for w in spans if w.word == "ace"), None)
        if ace is None:
            return True
        raw = self.preroll.snapshot()
        if raw.size == 0:
            raw = phrase_pcm
        # Decode the ACE span against competing onsets. A true "pace/base/..."
        # utterance can leak into "ace online" when the margin is tiny.
        onset = max(0, int(ace.start_s * SAMPLE_RATE) - int(0.05 * SAMPLE_RATE))
        offset = int(ace.end_s * SAMPLE_RATE) + int(0.08 * SAMPLE_RATE)
        # snapshot is relative to preroll start; convert absolute sample index.
        retained = raw.size
        buffer_start_abs = max(0, self.preroll.total_samples_written - retained)
        rel_a = max(0, onset - buffer_start_abs)
        rel_b = min(retained, max(rel_a + 1, offset - buffer_start_abs))
        chunk = raw[rel_a:rel_b]
        if chunk.size < 160:
            return True
        self._ensure_first_word_recognizer()
        rec = self._first_word_rec
        rec.Reset()
        rec.SetWords(True)
        pad = np.zeros(3200, dtype=np.int16)
        audio = np.concatenate([pad, chunk, pad])
        for i in range(0, audio.size, FRAME_SAMPLES):
            rec.AcceptWaveform(audio[i : i + FRAME_SAMPLES].tobytes())
        text = (json.loads(rec.FinalResult()).get("text") or "").strip()
        rec.Reset()
        tokens = [tok for tok in text.split() if tok and tok != "[unk]"]
        if not tokens:
            return True
        return tokens[0] == "ace"

    def _reject(self, code: str, candidate: str, detail: str) -> None:
        event = RejectionEvent(
            reason_code=code,
            candidate_text=candidate,
            detail=detail,
            monotonic_ms=self.stream_ms,
            source=self.config.source,
            recording_type=self.config.recording_type,
        )
        self.rejections.append(event)
        self.total_rejections += 1
        self.rejection_counts[code] = self.rejection_counts.get(code, 0) + 1
        if code == "PLAYBACK_SUPPRESSED":
            self.total_playback_suppressed += 1
        if self.on_rejection:
            self.on_rejection(event)

    def _emit_diagnostic(self) -> None:
        cpu_single, _cpu_total, ram = self.resources.sample()
        frame = DiagnosticFrame(
            monotonic_ms=self.stream_ms,
            rms_dbfs=self.frontend.last_rms_dbfs,
            peak_dbfs=self.frontend.last_peak_dbfs,
            clipped=self.frontend.last_clipped,
            clipped_windows=self.frontend.clipped_windows,
            noise_floor_dbfs=self.frontend.noise_floor_dbfs,
            snr_db=self.frontend.last_snr_db,
            gain_db=self.frontend.gain_db,
            preroll_fill_percent=self.preroll.fill_percent,
            preroll_retained_ms=self.preroll.retained_ms,
            preroll_dropped_frames=self.preroll.dropped_frames,
            playback_suppression_active=self.suppressor.active,
            loopback_dbfs=self.suppressor.loopback_dbfs,
            echo_corr=self.suppressor.echo_corr,
            cpu_percent=cpu_single,
            ram_mb=ram,
            status=self.status,
            mic_open=self.mic_open,
        )
        if self.on_diagnostic:
            self.on_diagnostic(frame)

    def feed_wav_samples(self, samples: np.ndarray, playback_ref: Optional[np.ndarray] = None) -> None:
        pcm = np.asarray(samples, dtype=np.int16).reshape(-1)
        ref = None if playback_ref is None else np.asarray(playback_ref, dtype=np.int16).reshape(-1)
        self.start_listening()
        for i in range(0, pcm.size, FRAME_SAMPLES):
            hop = pcm[i : i + FRAME_SAMPLES]
            ref_hop = None if ref is None else ref[i : i + hop.size]
            self.process_frame(hop, ref_hop)
        self.flush()
