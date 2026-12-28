from __future__ import annotations

import pytest

from self_playback import list_input_device_choices
from wasapi_capture import WasapiSession
from wasapi_errors import AUDCLNT_E_DEVICE_INVALIDATED, WasapiDeviceError
from wasapi_mock import MockWasapiBackend
from wasapi_policy import decorate_device_choices, open_endpoint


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
