"""Wake / rejection / diagnostic event schema v1.0."""
from __future__ import annotations

import json
from dataclasses import asdict, dataclass, field
from datetime import datetime, timezone
from typing import Any, Optional

SCHEMA_VERSION = "1.0"

REJECTION_CODES = (
    "BELOW_THRESHOLD",
    "PARTIAL_MATCH",
    "CONFUSABLE_REJECTED",
    "PLAYBACK_SUPPRESSED",
    "LOW_LEVEL",
    "CLIPPED",
    "COOLDOWN_ACTIVE",
    "MIC_STOPPED",
    "INVALID_AUDIO",
)

WAKE_REQUIRED_FIELDS = (
    "schema_version",
    "event",
    "phrase",
    "timestamp_utc",
    "monotonic_ms",
    "score",
    "min_word_score",
    "threshold",
    "detection_latency_ms",
    "preroll_ms",
    "trigger_start_offset_ms",
    "capture_snr_db",
    "source",
    "recording_type",
)


def utc_now_iso() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3] + "Z"


@dataclass
class WakeEvent:
    phrase: str
    monotonic_ms: int
    score: float
    min_word_score: float
    threshold: float
    detection_latency_ms: int
    preroll_ms: int
    trigger_start_offset_ms: int
    capture_snr_db: float
    source: str
    recording_type: str
    timestamp_utc: str = field(default_factory=utc_now_iso)
    schema_version: str = SCHEMA_VERSION
    event: str = "wake"

    def to_dict(self) -> dict[str, Any]:
        payload = asdict(self)
        payload["score"] = round(float(self.score), 4)
        payload["min_word_score"] = round(float(self.min_word_score), 4)
        payload["threshold"] = round(float(self.threshold), 4)
        payload["capture_snr_db"] = round(float(self.capture_snr_db), 2)
        return payload

    def to_json(self) -> str:
        return json.dumps(self.to_dict(), separators=(",", ":"))


@dataclass
class RejectionEvent:
    reason_code: str
    candidate_text: str
    detail: str
    monotonic_ms: int
    source: str = "file_benchmark"
    recording_type: str = "synthetic"
    timestamp_utc: str = field(default_factory=utc_now_iso)
    schema_version: str = SCHEMA_VERSION
    event: str = "rejection"
    phrase: Optional[str] = None

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)

    def to_json(self) -> str:
        return json.dumps(self.to_dict(), separators=(",", ":"))


@dataclass
class DiagnosticFrame:
    monotonic_ms: int
    rms_dbfs: float
    peak_dbfs: float
    clipped: bool
    clipped_windows: int
    noise_floor_dbfs: float
    snr_db: float
    gain_db: float
    preroll_fill_percent: float
    preroll_retained_ms: int
    preroll_dropped_frames: int
    playback_suppression_active: bool
    loopback_dbfs: float
    echo_corr: float
    cpu_percent: float
    ram_mb: float
    status: str
    mic_open: bool

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


def validate_wake_event(payload: dict[str, Any]) -> list[str]:
    errors: list[str] = []
    for key in WAKE_REQUIRED_FIELDS:
        if key not in payload:
            errors.append(f"missing {key}")
    if payload.get("schema_version") != SCHEMA_VERSION:
        errors.append("schema_version must be 1.0")
    if payload.get("event") != "wake":
        errors.append("event must be wake")
    if payload.get("phrase") not in ("ACE Online", "ACE Seven"):
        errors.append("phrase must be ACE Online or ACE Seven")
    if payload.get("source") not in ("live_mic", "file_benchmark"):
        errors.append("invalid source")
    if payload.get("recording_type") not in ("real_human", "synthetic"):
        errors.append("invalid recording_type")
    return errors
