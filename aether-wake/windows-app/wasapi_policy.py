"""Platform-independent WASAPI open/read policy.

A user-selected endpoint is opened only by ID. Any failure raises
WasapiDeviceError and never calls GetDefaultAudioEndpoint.
"""
from __future__ import annotations

from typing import Any, Optional, Protocol

import numpy as np

from wasapi_decode import validate_mix_format
from wasapi_errors import WasapiDeviceError, hresult_from_exception

DEFAULT_LABEL = "Default"
RESOLVE_HRESULT = 0x80070490


def is_default_selection(value: Optional[str]) -> bool:
    if value is None:
        return True
    text = str(value).strip()
    return text == "" or text.lower() == "default"


def short_endpoint_suffix(device_id: str) -> str:
    cleaned = "".join(ch for ch in device_id if ch.isalnum())
    if len(cleaned) >= 8:
        return cleaned[-8:]
    return cleaned or "unknown"


def resolve_capture_selection(
    label: Optional[str],
    device_id: Optional[str],
    devices: Optional[list[dict]] = None,
) -> tuple[Optional[str], str]:
    """Resolve a capture selection.

    Default opens only when both the label and the ID are Default or empty.
    A non-default label with a missing ID is resolved against enumerated
    endpoints. If that lookup fails, raise at the resolve step.
    """
    selected_label = (label or "").strip() or DEFAULT_LABEL
    selected_id = None if device_id is None else str(device_id).strip()
    label_default = is_default_selection(selected_label)
    id_default = is_default_selection(selected_id)

    if label_default and id_default:
        return None, DEFAULT_LABEL

    if not id_default:
        return selected_id, selected_label if not label_default else selected_id

    catalog = list(devices or [])
    if catalog and "label" not in catalog[0]:
        catalog = decorate_device_choices(catalog)
    matches = [
        item
        for item in catalog
        if selected_label in {item.get("label"), item.get("id"), item.get("name")}
    ]
    unique_ids = []
    for item in matches:
        endpoint_id = str(item.get("id") or "").strip()
        if endpoint_id and endpoint_id not in unique_ids:
            unique_ids.append(endpoint_id)
    if len(unique_ids) == 1:
        return unique_ids[0], selected_label
    raise WasapiDeviceError(
        selected_label,
        "resolve",
        RESOLVE_HRESULT,
        device_id=None,
        selected=True,
    )


def decorate_device_choices(devices: list[dict]) -> list[dict]:
    """Always append a short endpoint-ID suffix so duplicate names stay distinct."""
    choices = []
    for item in devices:
        device_id = str(item.get("id") or "")
        name = str(item.get("name") or device_id or "Capture device")
        label = f"{name} [{short_endpoint_suffix(device_id)}]"
        choices.append({"id": device_id, "name": name, "label": label})
    return choices


class WasapiBackend(Protocol):
    default_opened: bool
    selected_opened_ids: list[str]

    def create_enumerator(self) -> Any: ...
    def get_device(self, device_id: str) -> Any: ...
    def get_default_endpoint(self, capture: bool) -> Any: ...
    def activate_client(self, device: Any) -> Any: ...
    def get_mix_format(self, client: Any) -> dict: ...
    def initialize(self, client: Any, mix: dict, loopback: bool) -> None: ...
    def get_capture_service(self, client: Any) -> Any: ...
    def start(self, client: Any) -> None: ...
    def get_next_packet_size(self, capture: Any) -> int: ...
    def get_buffer(self, capture: Any) -> tuple[np.ndarray, int]: ...
    def release_buffer(self, capture: Any, frames: int) -> None: ...
    def stop(self, client: Any) -> None: ...
    def close_stream(self, stream: "OpenedStream") -> None: ...
    def release_partial(self, device: Any, client: Any, capture: Any) -> None: ...


class OpenedStream:
    def __init__(
        self,
        backend: WasapiBackend,
        client: Any,
        capture: Any,
        mix: dict,
        device_label: str,
        device_id: Optional[str],
        selected: bool,
        loopback: bool,
    ) -> None:
        self.backend = backend
        self.client = client
        self.capture = capture
        self.sample_rate = int(mix.get("sample_rate", 48000))
        self.channels = int(mix.get("channels", 2))
        self.bits = int(mix.get("bits", 32))
        self.is_float = bool(mix.get("is_float", True))
        self.device_label = device_label
        self.device_id = device_id
        self.selected = selected
        self.loopback = loopback
        self._opened = True
        self._pending = np.zeros(0, dtype=np.int16)

    def _fail(self, step: str, hr: int, hresult_known: bool = True) -> None:
        raise WasapiDeviceError(
            self.device_label,
            step,
            hr,
            device_id=self.device_id,
            selected=self.selected,
            hresult_known=hresult_known,
        )

    def read_available(self) -> np.ndarray:
        if not self._opened:
            self._fail("GetNextPacketSize", 0x88890004)
        chunks: list[np.ndarray] = []
        while True:
            try:
                packet = int(self.backend.get_next_packet_size(self.capture))
            except WasapiDeviceError:
                raise
            except Exception as exc:  # noqa: BLE001
                hr, known = hresult_from_exception(exc)
                self._fail("GetNextPacketSize", hr, known)
            if packet <= 0:
                break
            try:
                pcm, frames = self.backend.get_buffer(self.capture)
            except WasapiDeviceError:
                raise
            except Exception as exc:  # noqa: BLE001
                hr, known = hresult_from_exception(exc)
                self._fail("GetBuffer", hr, known)
            if frames > 0 and pcm.size:
                chunks.append(np.asarray(pcm, dtype=np.int16).reshape(-1))
            try:
                self.backend.release_buffer(self.capture, frames)
            except WasapiDeviceError:
                raise
            except Exception as exc:  # noqa: BLE001
                hr, known = hresult_from_exception(exc)
                self._fail("ReleaseBuffer", hr, known)
        if not chunks:
            return np.zeros(0, dtype=np.int16)
        return np.concatenate(chunks)

    def read_16k(self, n: int) -> np.ndarray:
        import time

        deadline = time.time() + 0.5
        while self._pending.size < n and time.time() < deadline:
            more = self.read_available()
            if more.size:
                if self.sample_rate != 16000:
                    from aether_wake_core.resample import resample_linear

                    more = resample_linear(more, self.sample_rate, 16000)
                self._pending = np.concatenate((self._pending, more))
            else:
                time.sleep(0.005)
        if self._pending.size < n:
            pad = np.zeros(n, dtype=np.int16)
            pad[: self._pending.size] = self._pending
            self._pending = np.zeros(0, dtype=np.int16)
            return pad
        out = self._pending[:n]
        self._pending = self._pending[n:]
        return out

    def close(self) -> None:
        if not self._opened:
            return
        try:
            self.backend.stop(self.client)
        except Exception:
            pass
        try:
            self.backend.close_stream(self)
        except Exception:
            pass
        self._opened = False


def _raise_step(label: str, step: str, exc: Exception, device_id: Optional[str], selected: bool) -> None:
    if isinstance(exc, WasapiDeviceError):
        raise exc
    hr, known = hresult_from_exception(exc)
    raise WasapiDeviceError(
        label,
        step,
        hr,
        device_id=device_id,
        selected=selected,
        hresult_known=known,
    ) from exc


def open_endpoint(
    backend: WasapiBackend,
    *,
    selection_id: Optional[str],
    selection_label: str,
    loopback: bool = False,
) -> OpenedStream:
    selected = (not loopback) and (not is_default_selection(selection_id))
    label = selection_label or (selection_id or DEFAULT_LABEL)
    device_id = None if is_default_selection(selection_id) else str(selection_id)

    try:
        backend.create_enumerator()
    except Exception as exc:  # noqa: BLE001
        _raise_step(label, "CoCreateInstance", exc, device_id, selected)

    device = None
    if loopback or not selected:
        try:
            device = backend.get_default_endpoint(capture=not loopback)
        except Exception as exc:  # noqa: BLE001
            try:
                backend.release_partial(None, None, None)
            except Exception:
                pass
            _raise_step(DEFAULT_LABEL if not loopback else "Default loopback", "GetDefaultAudioEndpoint", exc, None, False)
        label = DEFAULT_LABEL if not loopback else "Default loopback"
        selected = False
        device_id = None
    else:
        try:
            device = backend.get_device(device_id or "")
        except Exception as exc:  # noqa: BLE001
            try:
                backend.release_partial(None, None, None)
            except Exception:
                pass
            _raise_step(label, "GetDevice", exc, device_id, True)
        # Selected path must never call GetDefaultAudioEndpoint.

    client = None
    mix = None
    capture = None
    steps = (
        ("Activate", lambda: backend.activate_client(device)),
        ("GetMixFormat", lambda: backend.get_mix_format(client)),
        ("Initialize", lambda: backend.initialize(client, mix, loopback)),
        ("GetService", lambda: backend.get_capture_service(client)),
        ("Start", lambda: backend.start(client)),
    )
    for step, action in steps:
        try:
            result = action()
        except Exception as exc:  # noqa: BLE001
            try:
                backend.release_partial(device, client, capture)
            except Exception:
                pass
            _raise_step(label, step, exc, device_id, selected)
        if step == "Activate":
            client = result
        elif step == "GetMixFormat":
            mix = dict(result or {})
            mix["device_label"] = label
            mix["device_id"] = device_id
            mix["selected"] = selected
            try:
                validate_mix_format(mix, "GetMixFormat")
            except WasapiDeviceError:
                try:
                    backend.release_partial(device, client, capture)
                except Exception:
                    pass
                raise
            if hasattr(backend, "store_mix"):
                backend.store_mix(mix)
            elif hasattr(backend, "_mix"):
                backend._mix = mix
        elif step == "GetService":
            capture = result

    return OpenedStream(
        backend=backend,
        client=client,
        capture=capture,
        mix=mix or {},
        device_label=label,
        device_id=device_id,
        selected=selected,
        loopback=loopback,
    )
