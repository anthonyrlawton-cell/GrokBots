"""AETHER independent wake engine core (portable, zero OS audio coupling)."""

from .engine import WakeEngine, EngineConfig
from .protocol import (
    REJECTION_CODES,
    SCHEMA_VERSION,
    DiagnosticFrame,
    RejectionEvent,
    WakeEvent,
)

__all__ = [
    "WakeEngine",
    "EngineConfig",
    "WakeEvent",
    "RejectionEvent",
    "DiagnosticFrame",
    "REJECTION_CODES",
    "SCHEMA_VERSION",
]
