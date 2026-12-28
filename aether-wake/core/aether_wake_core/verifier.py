"""Deterministic Stage-2 acoustic-temporal verification gate."""
from __future__ import annotations

from dataclasses import dataclass
from typing import Optional

import numpy as np

from .constants import (
    CLIP_RATIO_REJECT,
    COOLDOWN_MS,
    LOW_LEVEL_DBFS,
    MAX_INTERWORD_GAP_MS,
    MAX_PHRASE_MS,
    MIN_PHRASE_MS,
    PHRASE_LABELS,
    SENSITIVITY_PRESETS,
    TARGET_ACE_ONLINE,
    TARGET_ACE_SEVEN,
)
from .frontend import clipped_ratio, pcm16_rms_dbfs
from .grammar import phrase_is_partial_token


@dataclass
class WordSpan:
    word: str
    start_s: float
    end_s: float
    conf: float


@dataclass
class Candidate:
    text: str
    words: list[WordSpan]
    stream_time_ms: int


@dataclass
class VerifyResult:
    accepted: bool
    reason_code: Optional[str]
    detail: str
    phrase_label: Optional[str] = None
    score: float = 0.0
    min_word_score: float = 0.0
    threshold: float = 0.0
    trigger_start_s: float = 0.0
    trigger_end_s: float = 0.0


class Stage2Verifier:
    def __init__(
        self,
        sensitivity: str = "Balanced",
        enable_ace_online: bool = True,
        enable_ace_seven: bool = True,
        cooldown_ms: int = COOLDOWN_MS,
    ) -> None:
        if sensitivity not in SENSITIVITY_PRESETS:
            raise ValueError(f"unknown sensitivity preset {sensitivity}")
        self.sensitivity = sensitivity
        self.preset = SENSITIVITY_PRESETS[sensitivity]
        self.enable_ace_online = enable_ace_online
        self.enable_ace_seven = enable_ace_seven
        self.cooldown_ms = cooldown_ms
        self.last_wake_ms: Optional[int] = None
        self.last_confirmed_end_s: Optional[float] = None

    def set_sensitivity(self, sensitivity: str) -> None:
        if sensitivity not in SENSITIVITY_PRESETS:
            raise ValueError(f"unknown sensitivity preset {sensitivity}")
        self.sensitivity = sensitivity
        self.preset = SENSITIVITY_PRESETS[sensitivity]

    def enabled_targets(self) -> set[str]:
        out = set()
        if self.enable_ace_online:
            out.add(TARGET_ACE_ONLINE)
        if self.enable_ace_seven:
            out.add(TARGET_ACE_SEVEN)
        return out

    def classify_text(self, text: str) -> str:
        cleaned = " ".join(tok for tok in text.lower().split() if tok != "[unk]").strip()
        if cleaned in self.enabled_targets():
            return "target"
        if phrase_is_partial_token(cleaned):
            return "partial"
        if cleaned:
            return "confusable"
        return "empty"

    def verify(
        self,
        candidate: Candidate,
        phrase_pcm: np.ndarray,
        stream_ms: int,
        playback_suppressed: bool,
        listening: bool,
    ) -> VerifyResult:
        text = " ".join(tok for tok in candidate.text.lower().split() if tok != "[unk]").strip()
        kind = self.classify_text(text)

        if not listening:
            return VerifyResult(False, "MIC_STOPPED", "Ignored: microphone listening is stopped.")

        if kind == "empty":
            return VerifyResult(False, None, "no candidate")

        if kind == "partial":
            return VerifyResult(
                False,
                "PARTIAL_MATCH",
                f'Heard partial "{text}" without a complete target phrase.',
            )

        if kind == "confusable":
            label = "Aether" if text in {"ether", "either", "aether"} else text
            return VerifyResult(
                False,
                "CONFUSABLE_REJECTED",
                f'Rejected confusable phrase "{label}" (competing path won).',
            )

        # Target candidate: apply all 6 gates in spec order.
        if playback_suppressed:
            return VerifyResult(
                False,
                "PLAYBACK_SUPPRESSED",
                "Suppressed: active system playback matched mic.",
            )

        rms = pcm16_rms_dbfs(phrase_pcm)
        if rms < LOW_LEVEL_DBFS:
            return VerifyResult(
                False,
                "LOW_LEVEL",
                f"Input too quiet ({rms:.1f} dBFS) for reliable wake verification.",
            )

        ratio = clipped_ratio(phrase_pcm)
        if ratio >= CLIP_RATIO_REJECT:
            return VerifyResult(
                False,
                "CLIPPED",
                f"Input clipped ({ratio * 100:.1f}% saturated samples); lower mic gain.",
            )

        if self.last_wake_ms is not None:
            elapsed = stream_ms - self.last_wake_ms
            if elapsed < self.cooldown_ms:
                remain = self.cooldown_ms - elapsed
                return VerifyResult(
                    False,
                    "COOLDOWN_ACTIVE",
                    f"Ignored during post-wake refractory cooldown ({remain} ms remaining).",
                )

        words = [w for w in candidate.words if w.word != "[unk]"]
        if len(words) < 2:
            return VerifyResult(
                False,
                "PARTIAL_MATCH",
                f'Heard partial "{text}" without a complete target phrase.',
            )

        min_conf = min(w.conf for w in words[:2])
        mean_conf = sum(w.conf for w in words[:2]) / 2.0
        min_word_thr = self.preset["min_word_conf"]
        phrase_thr = self.preset["phrase_mean_conf"]
        if min_conf < min_word_thr or mean_conf < phrase_thr:
            return VerifyResult(
                False,
                "BELOW_THRESHOLD",
                (
                    f'Candidate "{text}" scored min={min_conf:.2f} mean={mean_conf:.2f} '
                    f"(min {min_word_thr:.2f} / mean {phrase_thr:.2f})."
                ),
                score=mean_conf,
                min_word_score=min_conf,
                threshold=phrase_thr,
            )

        gap_ms = (words[1].start_s - words[0].end_s) * 1000.0
        dur_ms = (words[1].end_s - words[0].start_s) * 1000.0
        if gap_ms > MAX_INTERWORD_GAP_MS or dur_ms < MIN_PHRASE_MS or dur_ms > MAX_PHRASE_MS:
            return VerifyResult(
                False,
                "BELOW_THRESHOLD",
                (
                    f'Candidate "{text}" temporal gate failed: gap {gap_ms:.0f} ms '
                    f"(max {MAX_INTERWORD_GAP_MS:.0f}), duration {dur_ms:.0f} ms "
                    f"(need {MIN_PHRASE_MS:.0f}-{MAX_PHRASE_MS:.0f})."
                ),
                score=mean_conf,
                min_word_score=min_conf,
                threshold=phrase_thr,
            )

        if self.last_confirmed_end_s is not None and abs(words[1].end_s - self.last_confirmed_end_s) < 0.12:
            return VerifyResult(
                False,
                "COOLDOWN_ACTIVE",
                "Ignored duplicate span of a single utterance.",
            )

        return VerifyResult(
            True,
            None,
            "accepted",
            phrase_label=PHRASE_LABELS[text],
            score=mean_conf,
            min_word_score=min_conf,
            threshold=phrase_thr,
            trigger_start_s=words[0].start_s,
            trigger_end_s=words[1].end_s,
        )

    def mark_wake(self, stream_ms: int, end_s: float) -> None:
        self.last_wake_ms = stream_ms
        self.last_confirmed_end_s = end_s
