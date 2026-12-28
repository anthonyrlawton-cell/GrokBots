"""WASAPI device-open and capture errors. Importable on Linux for tests."""
from __future__ import annotations

AUDCLNT_E_DEVICE_INVALIDATED = 0x88890004
AUDCLNT_E_UNSUPPORTED_FORMAT = 0x88890008
E_FAIL = 0x80004005


def hr_hex(hr: int) -> str:
    return f"0x{(int(hr) & 0xFFFFFFFF):08X}"


class WasapiDeviceError(RuntimeError):
    """A selected or default endpoint failed. Never implies a silent reroute."""

    def __init__(
        self,
        device_label: str,
        step: str,
        hr: int,
        device_id: str | None = None,
        selected: bool = True,
        extra: str = "",
    ) -> None:
        self.device_label = device_label or "Default"
        self.step = step
        self.hr = int(hr) & 0xFFFFFFFF
        self.device_id = device_id
        self.selected = selected
        self.extra = extra
        super().__init__(self.detail())

    def detail(self) -> str:
        kind = "Selected device" if self.selected else "Default device"
        ident = f" id={self.device_id}" if self.device_id else ""
        text = (
            f"{kind} '{self.device_label}'{ident} failed at {self.step} "
            f"(HRESULT {hr_hex(self.hr)})"
        )
        if self.extra:
            return f"{text} {self.extra}"
        return text
