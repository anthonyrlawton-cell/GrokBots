from __future__ import annotations

import numpy as np
import pytest

from self_playback import list_input_device_choices
from app_state import STATUS_ERROR, AppState
from wasapi_capture import WasapiSession
from wasapi_errors import AUDCLNT_E_DEVICE_INVALIDATED, WasapiDeviceError
from wasapi_decode import AUDCLNT_BUFFERFLAGS_SILENT, decode_wasapi_frames, parse_mix_format_bytes
from wasapi_mock import FakeCtypesWasapiBackend, MockWasapiBackend, build_extensible_float32_stereo_48k
from wasapi_policy import decorate_device_choices, open_endpoint, resolve_capture_selection


SELECTED_ID = "{mic-usb-aaaa1111}"
SELECTED_LABEL = "USB Microphone [aaaa1111]"


def test_failed_selected_device_never_opens_default():
    backend = MockWasapiBackend()
    backend.fail_get_device = 0x80070490
    session = WasapiSession(device_name=SELECTED_LABEL, device_id=SELECTED_ID, backend=backend)
    with pytest.raises(WasapiDeviceError) as caught:
        session.open()
    err = caught.value
    assert err.step == "GetDevice"
    assert err.device_label == SELECTED_LABEL
    assert "0x80070490" in err.detail()
    assert backend.default_opened is False
    assert backend.default_open_count == 0
    assert session.mic_open is False


@pytest.mark.parametrize("step", ["Activate", "GetMixFormat", "Initialize", "GetService", "Start"])
def test_selected_device_later_step_failure_never_falls_back(step):
    backend = MockWasapiBackend()
    backend.fail_step = step
    backend.fail_hr = 0x88890008
    session = WasapiSession(device_name=SELECTED_LABEL, device_id=SELECTED_ID, backend=backend)
    with pytest.raises(WasapiDeviceError) as caught:
        session.open()
    err = caught.value
    assert err.step == step
    assert SELECTED_LABEL in err.detail()
    assert "0x88890008" in err.detail()
    assert backend.default_opened is False
    assert backend.get_device_calls == [SELECTED_ID]
    assert session.mic_open is False


def test_default_selection_opens_default_endpoint():
    backend = MockWasapiBackend()
    session = WasapiSession(device_name="Default", device_id="Default", backend=backend)
    session.open()
    assert session.mic_open is True
    assert backend.default_opened is True
    assert backend.get_device_calls == []
    frames, _ref = session.read_frames(320)
    assert frames.size == 320
    session.close()
    assert session.mic_open is False


def test_empty_selection_opens_default_endpoint():
    backend = MockWasapiBackend()
    stream = open_endpoint(backend, selection_id="", selection_label="", loopback=False)
    assert backend.default_opened is True
    assert backend.get_device_calls == []
    stream.close()


def test_mid_session_device_loss_stops_without_reroute():
    backend = MockWasapiBackend()
    session = WasapiSession(device_name=SELECTED_LABEL, device_id=SELECTED_ID, backend=backend)
    session.open()
    assert session.mic_open is True
    assert backend.default_opened is False
    backend.fail_read_step = "GetNextPacketSize"
    backend.fail_read_hr = AUDCLNT_E_DEVICE_INVALIDATED
    with pytest.raises(WasapiDeviceError) as caught:
        session.read_frames(320)
    err = caught.value
    assert err.step == "GetNextPacketSize"
    assert "0x88890004" in err.detail()
    assert SELECTED_LABEL in err.detail()
    assert backend.default_opened is False
    assert backend.default_open_count == 0
    session.close()
    assert session.mic_open is False


def test_mid_session_getbuffer_failure_does_not_reroute():
    backend = MockWasapiBackend()
    session = WasapiSession(device_name=SELECTED_LABEL, device_id=SELECTED_ID, backend=backend)
    session.open()
    backend.fail_read_step = "GetBuffer"
    backend.fail_read_hr = AUDCLNT_E_DEVICE_INVALIDATED
    with pytest.raises(WasapiDeviceError) as caught:
        session.read_frames(320)
    assert caught.value.step == "GetBuffer"
    assert backend.default_opened is False
    session.close()


def test_duplicate_friendly_names_are_distinguishable():
    backend = MockWasapiBackend()
    raw = backend.list_capture_devices()
    decorated = decorate_device_choices(raw)
    labels = [item["label"] for item in decorated]
    assert len(labels) == len(set(labels))
    usb = [item for item in decorated if item["name"] == "USB Microphone"]
    assert len(usb) == 2
    assert usb[0]["id"] != usb[1]["id"]
    assert usb[0]["label"] != usb[1]["label"]
    assert backend.freed_ids == [item["id"] for item in raw]


def test_linux_dropdown_includes_default_choice():
    labels = [item["label"] for item in list_input_device_choices()]
    assert labels[0] == "Default"


def test_ctypes_contract_delivers_nonzero_pcm_for_mic_and_loopback():
    backend = FakeCtypesWasapiBackend(amplitude=0.25)
    session = WasapiSession(device_name="Default", device_id="Default", backend=backend)
    session.open()
    mic, ref = session.read_frames(320)
    assert mic.size == 320
    assert ref is not None and ref.size == 320
    assert np.max(np.abs(mic)) > 0
    assert np.max(np.abs(ref)) > 0
    assert backend.decoded_packets >= 2
    session.close()


def test_float32_stereo_48k_converts_to_int16_mono_16k():
    mix = parse_mix_format_bytes(build_extensible_float32_stereo_48k())
    assert mix["sample_rate"] == 48000
    assert mix["channels"] == 2
    assert mix["is_float"] is True
    backend = FakeCtypesWasapiBackend(amplitude=0.5)
    session = WasapiSession(device_name="Default", device_id="Default", backend=backend)
    session.open()
    mic, ref = session.read_frames(320)
    expected = int(round(0.5 * 32767.0))
    assert mic.dtype == np.int16
    assert mic.size == 320
    assert ref is not None and ref.size == 320
    assert abs(int(np.median(mic)) - expected) <= 2
    assert abs(int(np.median(ref)) - expected) <= 2
    session.close()


def test_silent_buffer_flag_decodes_to_zeros():
    mix = parse_mix_format_bytes(build_extensible_float32_stereo_48k())
    mix["subtype_known"] = True
    pcm = decode_wasapi_frames(b"\xff" * 64, 8, AUDCLNT_BUFFERFLAGS_SILENT, mix)
    assert pcm.size == 8
    assert np.all(pcm == 0)


@pytest.mark.parametrize("missing_id", [None, ""])
def test_label_only_selection_raises_resolve_and_never_opens_default(monkeypatch, missing_id):
    monkeypatch.setattr("wasapi_capture.os.name", "nt")
    backend = MockWasapiBackend()
    session = WasapiSession(device_name="Ghost Microphone", device_id=missing_id, backend=backend)
    with pytest.raises(WasapiDeviceError) as caught:
        session.open()
    err = caught.value
    assert err.step == "resolve"
    assert "Ghost Microphone" in err.detail()
    assert backend.default_opened is False
    assert backend.default_open_count == 0
    assert backend.get_device_calls == []
    assert session.mic_open is False


def test_default_label_and_empty_id_still_open_default(monkeypatch):
    monkeypatch.setattr("wasapi_capture.os.name", "nt")
    backend = MockWasapiBackend()
    selected_id, label = resolve_capture_selection("Default", "", backend.list_capture_devices())
    assert selected_id is None
    assert label == "Default"
    session = WasapiSession(device_name="Default", device_id="", backend=backend)
    session.open()
    assert backend.default_opened is True
    session.close()


def _pcm8_mix() -> dict:
    raw = (
        (1).to_bytes(2, "little")
        + (1).to_bytes(2, "little")
        + (16000).to_bytes(4, "little")
        + (16000).to_bytes(4, "little")
        + (1).to_bytes(2, "little")
        + (8).to_bytes(2, "little")
        + (0).to_bytes(2, "little")
    )
    return parse_mix_format_bytes(raw)


def _unknown_subformat_mix() -> dict:
    raw = bytearray(build_extensible_float32_stereo_48k())
    raw[24:40] = bytes.fromhex("ffffffff00001000800000aa00389b71")
    return parse_mix_format_bytes(bytes(raw))


def test_8bit_format_raises_at_open():
    backend = MockWasapiBackend()
    backend.mix = _pcm8_mix()
    session = WasapiSession(device_name=SELECTED_LABEL, device_id=SELECTED_ID, backend=backend)
    with pytest.raises(WasapiDeviceError) as caught:
        session.open()
    err = caught.value
    assert err.step == "GetMixFormat"
    assert "bits=8" in err.detail()
    assert SELECTED_LABEL in err.detail()
    assert backend.default_opened is False
    assert session.mic_open is False


def test_unknown_extensible_subformat_raises_at_open():
    backend = MockWasapiBackend()
    backend.mix = _unknown_subformat_mix()
    session = WasapiSession(device_name="Default", device_id="Default", backend=backend)
    with pytest.raises(WasapiDeviceError) as caught:
        session.open()
    err = caught.value
    assert err.step == "GetMixFormat"
    assert "subformat=" in err.detail()
    assert session.mic_open is False


def test_padded_24in64_stereo_decodes_correctly():
    mix = {
        "format_tag": 0xFFFE,
        "channels": 2,
        "sample_rate": 16000,
        "bits": 64,
        "valid_bits": 24,
        "block_align": 16,
        "is_float": False,
        "subtype_known": True,
        "subtype": "0100000000001000800000aa00389b71",
        "device_label": "Default",
        "selected": False,
    }
    sample_24 = 0x123400
    left = (sample_24 << 40).to_bytes(8, "little", signed=True)
    right = (sample_24 << 40).to_bytes(8, "little", signed=True)
    raw = (left + right) * 4
    pcm = decode_wasapi_frames(raw, 4, 0, mix)
    assert pcm.size == 4
    expected = int(round(sample_24 / 256.0))
    assert np.all(np.abs(pcm.astype(np.int32) - expected) <= 1)


def test_nan_float_input_emits_no_warning():
    import warnings

    mix = parse_mix_format_bytes(build_extensible_float32_stereo_48k())
    samples = np.array([np.nan, 0.25, np.nan, -0.25], dtype="<f4")
    with warnings.catch_warnings():
        warnings.simplefilter("error")
        pcm = decode_wasapi_frames(samples.tobytes(), 2, 0, mix)
    assert pcm.size == 2
    assert np.all(np.isfinite(pcm))


def test_unsupported_format_surfaces_as_error_state():
    import tkinter as tk

    from aether_wake_app import AetherWakeApp

    backend = MockWasapiBackend()
    backend.mix = _pcm8_mix()
    session = WasapiSession(device_name=SELECTED_LABEL, device_id=SELECTED_ID, backend=backend)
    root = tk.Tk()
    root.withdraw()
    app = AetherWakeApp(root)
    try:
        session.open()
        raise AssertionError("unsupported format must not open")
    except WasapiDeviceError as exc:
        app.session = session
        app._fail_start(exc.detail())
        detail = exc.detail()
    try:
        assert app.state.status == STATUS_ERROR
        assert app.state.listening is False
        assert app.state.mic_open is False
        assert app.status_var.get() == STATUS_ERROR
        assert "GetMixFormat" in detail
        assert "bits=8" in detail
        assert any("GetMixFormat" in str(item.get("detail", "")) for item in app._events)
        assert backend.default_opened is False
    finally:
        root.destroy()


def _mp3_mix() -> dict:
    raw = (
        (0x0055).to_bytes(2, "little")
        + (2).to_bytes(2, "little")
        + (16000).to_bytes(4, "little")
        + (64000).to_bytes(4, "little")
        + (4).to_bytes(2, "little")
        + (16).to_bytes(2, "little")
        + (0).to_bytes(2, "little")
    )
    return parse_mix_format_bytes(raw)


def test_mp3_tag_rejected_at_getmixformat():
    backend = MockWasapiBackend()
    backend.mix = _mp3_mix()
    session = WasapiSession(device_name=SELECTED_LABEL, device_id=SELECTED_ID, backend=backend)
    with pytest.raises(WasapiDeviceError) as caught:
        session.open()
    err = caught.value
    assert err.step == "GetMixFormat"
    assert "tag=0x0055" in err.detail()
    assert SELECTED_LABEL in err.detail()
    assert backend.default_opened is False
    assert session.mic_open is False


def test_midstream_decode_error_names_selected_usb_mic():
    backend = MockWasapiBackend()
    session = WasapiSession(device_name=SELECTED_LABEL, device_id=SELECTED_ID, backend=backend)
    session.open()
    mic_capture = session._mic.capture
    mic_capture["mix"]["format_tag"] = 0x0055
    mic_capture["mix"]["subtype_known"] = False
    with pytest.raises(WasapiDeviceError) as caught:
        session.read_frames(320)
    err = caught.value
    detail = err.detail()
    assert err.step == "decode"
    assert SELECTED_LABEL in detail
    assert SELECTED_ID in detail
    assert "Default" not in detail
    assert backend.default_opened is False
    session.close()


def test_padded_24bit_stereo_blockalign_8_is_rejected():
    mix = {
        "format_tag": 1,
        "channels": 2,
        "sample_rate": 16000,
        "bits": 24,
        "valid_bits": 24,
        "block_align": 8,
        "is_float": False,
        "device_label": SELECTED_LABEL,
        "device_id": SELECTED_ID,
        "selected": True,
    }
    with pytest.raises(WasapiDeviceError) as caught:
        decode_wasapi_frames(b"\x00" * 32, 4, 0, mix)
    assert caught.value.step == "decode"
    assert SELECTED_LABEL in caught.value.detail()


def _open_with_get_device_error(exc: BaseException) -> WasapiDeviceError:
    backend = MockWasapiBackend()

    def boom(device_id: str):
        backend.get_device_calls.append(device_id)
        raise exc

    backend.get_device = boom  # type: ignore[method-assign]
    session = WasapiSession(device_name=SELECTED_LABEL, device_id=SELECTED_ID, backend=backend)
    with pytest.raises(WasapiDeviceError) as caught:
        session.open()
    assert backend.default_opened is False
    return caught.value


def test_getdevice_oserror_winerror_reports_element_not_found():
    err = OSError("Element not found")
    err.winerror = -2147023728
    caught = _open_with_get_device_error(err)
    detail = caught.detail()
    assert caught.step == "GetDevice"
    assert caught.hr == 0x80070490
    assert "0x80070490" in detail
    assert SELECTED_LABEL in detail
    assert SELECTED_ID in detail


def test_getdevice_oserror_args_reports_element_not_found():
    caught = _open_with_get_device_error(OSError(-2147023728, "Element not found"))
    detail = caught.detail()
    assert caught.step == "GetDevice"
    assert caught.hr == 0x80070490
    assert "0x80070490" in detail
    assert SELECTED_LABEL in detail
    assert SELECTED_ID in detail


def test_getdevice_plain_exception_reports_unknown_fallback():
    caught = _open_with_get_device_error(RuntimeError("no HRESULT on this failure"))
    detail = caught.detail()
    assert caught.step == "GetDevice"
    assert caught.hr == 0x80004005
    assert "0x80004005 unknown" in detail
    assert SELECTED_LABEL in detail


def test_failed_open_releases_acquired_com_objects():
    backend = MockWasapiBackend()
    backend.fail_step = "Start"
    backend.fail_hr = 0x88890008
    session = WasapiSession(device_name=SELECTED_LABEL, device_id=SELECTED_ID, backend=backend)
    with pytest.raises(WasapiDeviceError):
        session.open()
    assert "capture" in backend.released
    assert "client" in backend.released
    assert "device" in backend.released
    assert "enumerator" in backend.released
    assert backend.default_opened is False
