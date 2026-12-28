"""Windows test-app state machine. Microphone stays OFF until explicit Start Listening."""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Optional


STATUS_MIC_OFF = "MIC OFF"
STATUS_LISTENING = "LISTENING"
STATUS_PLAYBACK = "PLAYBACK SUPPRESSED"
STATUS_WAKE = "WAKE DETECTED"
STATUS_ERROR = "ERROR"


@dataclass
class AppState:
    mic_open: bool = False
    listening: bool = False
    status: str = STATUS_MIC_OFF
    ace_online: bool = True
    ace_seven: bool = True
    sensitivity: str = "Balanced"
    suppression_enabled: bool = True
    error_message: str = ""
    last_wake_phrase: Optional[str] = None
    events: list = field(default_factory=list)

    def launch(self) -> None:
        """Called at process start. Must not open any capture device."""
        self.mic_open = False
        self.listening = False
        self.status = STATUS_MIC_OFF
        self.error_message = ""

    def start_listening(self) -> None:
        if not self.ace_online and not self.ace_seven:
            self.status = STATUS_ERROR
            self.error_message = "At least one activation phrase must remain checked."
            return
        self.mic_open = True
        self.listening = True
        self.status = STATUS_LISTENING

    def stop_listening(self) -> None:
        self.listening = False
        self.mic_open = False
        self.status = STATUS_MIC_OFF

    def set_phrases(self, ace_online: bool, ace_seven: bool) -> bool:
        if self.listening and not ace_online and not ace_seven:
            return False
        self.ace_online = ace_online
        self.ace_seven = ace_seven
        return True

    def set_sensitivity(self, preset: str) -> None:
        if preset not in ("Strict", "Balanced", "Sensitive"):
            raise ValueError(preset)
        self.sensitivity = preset

    def mark_playback_suppressed(self) -> None:
        if self.listening:
            self.status = STATUS_PLAYBACK

    def mark_wake(self, phrase: str) -> None:
        self.last_wake_phrase = phrase
        self.status = STATUS_WAKE

    def mark_error(self, message: str) -> None:
        self.status = STATUS_ERROR
        self.error_message = message
        self.stop_listening()
        self.status = STATUS_ERROR
