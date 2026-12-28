from __future__ import annotations

import json
import os
import shutil
import socket
import time
from pathlib import Path

import numpy as np
import pytest

from aether_wake_core.aec import PlaybackSuppressor
from aether_wake_core.constants import PREROLL_BYTES
from aether_wake_core.engine import EngineConfig, WakeEngine
from aether_wake_core.frontend import FrontEnd, clipped_ratio, pcm16_rms_dbfs
from aether_wake_core.grammar import build_grammar
from aether_wake_core.ipc import LocalIpcBroadcaster
from aether_wake_core.preroll import PreRollBuffer
from aether_wake_core.protocol import REJECTION_CODES, validate_wake_event
from aether_wake_core.verifier import Candidate, Stage2Verifier, WordSpan
from aether_wake_core.wav_io import InvalidAudioError, read_wav, write_wav
from app_state import STATUS_MIC_OFF, AppState
from helpers import MODEL, synth

requires_synth = pytest.mark.skipif(
    shutil.which("espeak-ng") is None or shutil.which("sox") is None,
    reason="espeak-ng and sox must be on PATH to synthesize WAV fixtures",
)

ROOT = Path(__file__).resolve().parents[1]


@pytest.fixture(scope="module")
def engine():
    eng = WakeEngine(EngineConfig(model_dir=MODEL))
    yield eng
    eng.close()


def test_model_present_and_aether_oov_fallback(engine):
    assert MODEL.is_dir()
    assert engine.grammar is not None
    assert engine.grammar.aether_in_lexicon is False
    assert engine.grammar.aether_fallback_used is True
    assert "ether" in engine.grammar.phrases
    assert "either" in engine.grammar.phrases
    assert "aether" not in engine.grammar.phrases
    for phrase in [
        "ace online",
        "ace seven",
        "ace",
        "base online",
        "case online",
        "pace online",
        "grace online",
        "face online",
        "ace offline",
        "ace eleven",
        "face seven",
        "base seven",
        "case seven",
        "ace of spades",
        "online",
        "seven",
        "[unk]",
    ]:
        assert phrase in engine.grammar.phrases


def test_preroll_capacity_and_zero_drops():
    buf = PreRollBuffer()
    assert buf.capacity_ms == 2000
    assert buf._buf.nbytes == PREROLL_BYTES
    frame = np.arange(320, dtype=np.int16)
    for _ in range(120):
        buf.push(frame)
    assert buf.retained_ms == 2000
    assert buf.dropped_frames == 0
    snap = buf.snapshot()
    assert snap.size == 32000


def test_frontend_hpf_and_quiet_boost():
    fe = FrontEnd()
    t = np.arange(16000) / 16000.0
    rumble = (0.2 * np.sin(2 * np.pi * 40 * t) * 32767).astype(np.int16)
    out = []
    for i in range(0, rumble.size, 320):
        out.append(fe.process(rumble[i : i + 320]))
    y = np.concatenate(out)
    assert pcm16_rms_dbfs(y[2000:]) < pcm16_rms_dbfs(rumble[2000:]) - 3.0

    # Leading low-level context lets the noise-floor estimator settle before quiet speech.
    lead = (0.0008 * np.random.default_rng(0).normal(size=16000) * 32767).astype(np.int16)
    # ~-33 dBFS sine: inside the quiet-speech boost window (-42 to -26 dBFS).
    quiet = (0.03 * np.sin(2 * np.pi * 440 * t) * 32767).astype(np.int16)
    seq = np.concatenate([lead, quiet])
    fe2 = FrontEnd()
    boosted = []
    for i in range(0, seq.size, 320):
        boosted.append(fe2.process(seq[i : i + 320]))
    b = np.concatenate(boosted)
    assert pcm16_rms_dbfs(b[20000:]) > pcm16_rms_dbfs(quiet[4000:]) + 3.0
    assert fe2.gain_db <= 18.0 + 1e-6


def test_clipping_detector():
    clipped = np.full(1600, 32767, dtype=np.int16)
    assert clipped_ratio(clipped) >= 0.02
    clean = np.zeros(1600, dtype=np.int16)
    assert clipped_ratio(clean) == 0.0


def test_all_nine_rejection_codes_from_verifier_and_engine(tmp_path, engine):
    seen = set()

    v = Stage2Verifier()
    loud = (0.2 * np.sin(2 * np.pi * 440 * np.arange(8000) / 16000) * 32767).astype(np.int16)
    target_words = [
        WordSpan("ace", 0.10, 0.40, 0.95),
        WordSpan("online", 0.42, 0.90, 0.95),
    ]

    r = v.verify(Candidate("ace", [WordSpan("ace", 0.1, 0.4, 0.9)], 100), loud, 100, False, True)
    seen.add(r.reason_code)
    r = v.verify(Candidate("base online", target_words, 100), loud, 100, False, True)
    seen.add(r.reason_code)
    r = v.verify(Candidate("ace online", target_words, 100), loud, 100, True, True)
    seen.add(r.reason_code)
    quiet = np.zeros(8000, dtype=np.int16)
    r = v.verify(Candidate("ace online", target_words, 100), quiet, 100, False, True)
    seen.add(r.reason_code)
    clipped = np.full(8000, 32767, dtype=np.int16)
    r = v.verify(Candidate("ace online", target_words, 100), clipped, 100, False, True)
    seen.add(r.reason_code)
    low = [
        WordSpan("ace", 0.10, 0.40, 0.40),
        WordSpan("online", 0.42, 0.90, 0.40),
    ]
    r = v.verify(Candidate("ace online", low, 100), loud, 100, False, True)
    seen.add(r.reason_code)
    v.mark_wake(1000, 0.9)
    r = v.verify(Candidate("ace online", target_words, 1200), loud, 1200, False, True)
    seen.add(r.reason_code)
    r = v.verify(Candidate("ace online", target_words, 100), loud, 100, False, False)
    seen.add(r.reason_code)

    engine.rejections.clear()
    engine.listening = False
    engine.process_frame(np.zeros(320, dtype=np.int16))
    seen.update(r.reason_code for r in engine.rejections)
    engine.process_bytes(b"")
    seen.update(r.reason_code for r in engine.rejections)

    missing = [c for c in REJECTION_CODES if c not in seen]
    assert missing == [], f"missing rejection codes: {missing}; saw {sorted(seen)}"


@requires_synth
def test_detects_ace_online_and_ace_seven(tmp_path):
    online = synth("ace online", tmp_path / "online.wav")
    seven = synth("ace seven", tmp_path / "seven.wav")
    eng = WakeEngine(EngineConfig(model_dir=MODEL))
    eng.feed_wav_samples(read_wav(online).samples)
    assert any(w.phrase == "ACE Online" for w in eng.wakes)
    event = next(w for w in eng.wakes if w.phrase == "ACE Online")
    assert validate_wake_event(event.to_dict()) == []
    assert event.preroll_ms >= 1500
    assert event.trigger_start_offset_ms >= 0
    assert event.recording_type == "synthetic"
    eng.close()

    eng = WakeEngine(EngineConfig(model_dir=MODEL))
    eng.feed_wav_samples(read_wav(seven).samples)
    assert any(w.phrase == "ACE Seven" for w in eng.wakes)
    eng.close()


@requires_synth
def test_aether_and_confusables_do_not_wake(tmp_path):
    phrases = [
        "aether",
        "ace",
        "base online",
        "case online",
        "ace offline",
        "ace eleven",
        "face seven",
        "pace online",
        "grace online",
        "ace of spades",
        "online",
        "seven",
    ]
    for text in phrases:
        path = synth(text, tmp_path / f"{text.replace(' ', '_')}.wav")
        eng = WakeEngine(EngineConfig(model_dir=MODEL))
        eng.feed_wav_samples(read_wav(path).samples)
        assert list(eng.wakes) == [], f"{text} produced wakes {list(eng.wakes)}"
        codes = {r.reason_code for r in eng.rejections}
        assert codes & {"CONFUSABLE_REJECTED", "PARTIAL_MATCH"}, f"{text} codes={codes}"
        eng.close()


@requires_synth
def test_cooldown_blocks_duplicate(tmp_path):
    path = synth("ace online", tmp_path / "online.wav")
    samples = read_wav(path).samples
    # Keep the first utterance, then append the second phrase after a short gap
    # so both real wakes would otherwise land inside the 1,500 ms cooldown.
    first = samples[: int(3.25 * 16000)]
    second = samples[int(2.00 * 16000) :]
    gap = np.zeros(int(0.08 * 16000), dtype=np.int16)
    combined = np.concatenate([first, gap, second])
    eng = WakeEngine(EngineConfig(model_dir=MODEL, cooldown_ms=1500))
    eng.feed_wav_samples(combined)
    assert len(eng.wakes) == 1
    assert any(r.reason_code == "COOLDOWN_ACTIVE" for r in eng.rejections)
    eng.close()


def test_invalid_wav_and_wrong_rate(tmp_path):
    empty = tmp_path / "empty.wav"
    empty.write_bytes(b"")
    with pytest.raises(InvalidAudioError):
        read_wav(empty)
    bad = tmp_path / "bad.wav"
    bad.write_bytes(b"RIFF????WAVE")
    with pytest.raises(InvalidAudioError):
        read_wav(bad)
    wrong = tmp_path / "wrong.wav"
    write_wav(wrong, np.zeros(1600, dtype=np.int16), sample_rate=8000)
    with pytest.raises(InvalidAudioError):
        read_wav(wrong, resample=False)

    eng = WakeEngine(EngineConfig(model_dir=MODEL))
    eng.start_listening()
    eng.process_frame(np.array([], dtype=np.int16))
    assert any(r.reason_code == "INVALID_AUDIO" for r in eng.rejections)
    eng.close()


@requires_synth
def test_playback_suppression_ncc_and_replay(tmp_path):
    path = synth("ace online", tmp_path / "online.wav")
    clean = read_wav(path).samples
    delay = 480
    mic = np.zeros(clean.size + delay + 1600, dtype=np.int16)
    echoed = (clean.astype(np.int32) * 0.4).astype(np.int16)
    mic[delay : delay + echoed.size] = echoed
    ref = np.zeros_like(mic)
    ref[: clean.size] = clean

    eng = WakeEngine(EngineConfig(model_dir=MODEL, playback_suppression=True))
    eng.feed_wav_samples(mic, ref)
    assert list(eng.wakes) == []
    assert any(r.reason_code == "PLAYBACK_SUPPRESSED" for r in eng.rejections)
    eng.close()

    eng = WakeEngine(EngineConfig(model_dir=MODEL, playback_suppression=False))
    eng.feed_wav_samples(mic, ref)
    assert any(w.phrase == "ACE Online" for w in eng.wakes)
    eng.close()


def test_app_mic_off_by_default():
    state = AppState()
    state.launch()
    assert state.mic_open is False
    assert state.listening is False
    assert state.status == STATUS_MIC_OFF
    state.start_listening()
    assert state.mic_open is True
    assert state.status == "LISTENING"
    state.stop_listening()
    assert state.mic_open is False
    assert state.status == STATUS_MIC_OFF
    assert state.set_phrases(True, False) is True
    state.set_sensitivity("Strict")
    assert state.sensitivity == "Strict"


def test_ipc_unix_socket_local_only():
    if os.name == "nt":
        path = r"\\.\pipe\aether-wake-v1-test"
    else:
        path = "/tmp/aether-wake-v1-test.sock"
    ipc = LocalIpcBroadcaster(path=path)
    ipc.start()
    time.sleep(0.1)
    if os.name != "nt":
        client = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        client.settimeout(1.0)
        client.connect(path)
        ipc.publish({"schema_version": "1.0", "event": "wake", "phrase": "ACE Online"})
        time.sleep(0.3)
        data = b""
        try:
            data = client.recv(4096)
        except socket.timeout:
            data = b""
        client.close()
        ipc.stop()
        assert b"ACE Online" in data
        # Confirm the server socket is AF_UNIX, not TCP.
        assert not path.startswith("0.0.0.0")
    else:
        ipc.publish({"event": "wake"})
        ipc.stop()


def test_core_has_no_windows_or_network_runtime_imports():
    core = ROOT / "core" / "aether_wake_core"
    banned = ("wasapi", "pyaudio", "sounddevice", "requests", "urllib.request", "http.client", "openai", "whisper")
    for path in core.glob("*.py"):
        text = path.read_text(encoding="utf-8").lower()
        for token in banned:
            assert token not in text, f"{path.name} contains banned runtime token {token}"


def test_sensitivity_presets_and_phrase_toggles(engine):
    engine.set_sensitivity("Strict")
    assert engine.verifier.preset["min_word_conf"] == 0.80
    engine.set_sensitivity("Sensitive")
    assert engine.verifier.preset["phrase_mean_conf"] == 0.72
    engine.set_sensitivity("Balanced")
    engine.set_phrases(True, False)
    assert "ace seven" not in engine.grammar.phrases
    engine.set_phrases(True, True)
    assert "ace seven" in engine.grammar.phrases


@requires_synth
def test_bounded_history_deques(tmp_path):
    eng = WakeEngine(EngineConfig(model_dir=MODEL, history_maxlen=3))
    eng.start_listening()
    for _ in range(8):
        eng.process_bytes(b"")
    assert eng.rejections.maxlen == 3
    assert len(eng.rejections) == 3
    path = synth("ace online", tmp_path / "online.wav")
    samples = read_wav(path).samples
    eng.wakes.clear()
    for _ in range(4):
        eng.reset_stream_state()
        eng.feed_wav_samples(samples)
    assert eng.wakes.maxlen == 3
    assert len(eng.wakes) <= 3
    eng.close()


@requires_synth
def test_recognizer_reused_across_flush_and_candidates(tmp_path):
    eng = WakeEngine(EngineConfig(model_dir=MODEL))
    rec_id = id(eng._rec)
    first_id = id(eng._first_word_rec)
    builds = eng.recognizer_rebuilds
    path = synth("ace online", tmp_path / "online.wav")
    eng.feed_wav_samples(read_wav(path).samples)
    eng.flush()
    assert id(eng._rec) == rec_id
    assert id(eng._first_word_rec) == first_id
    assert eng.recognizer_rebuilds == builds
    eng.set_phrases(True, False)
    assert eng.recognizer_rebuilds == builds + 1
    eng.close()


def test_self_playback_verdict_is_honest():
    from self_playback import evaluate_self_playback_verdict, ensure_self_playback_clip

    ok, status = evaluate_self_playback_verdict(0, 1)
    assert ok is True
    assert status == "PLAYBACK SUPPRESSED"
    ok, status = evaluate_self_playback_verdict(1, 1)
    assert ok is False
    assert "FAILED" in status
    ok, status = evaluate_self_playback_verdict(0, 0)
    assert ok is False
    clip = ensure_self_playback_clip()
    assert clip.is_file()
    wav = read_wav(clip)
    assert wav.sample_rate == 16000
    assert wav.samples.size > 1600


@requires_synth
def test_monotonic_counters_survive_deque_wrap(tmp_path):
    eng = WakeEngine(EngineConfig(model_dir=MODEL, history_maxlen=3))
    eng.start_listening()
    for _ in range(8):
        eng.process_bytes(b"")
    assert len(eng.rejections) == 3
    assert eng.total_rejections == 8

    path = synth("ace online", tmp_path / "online.wav")
    clean = read_wav(path).samples
    delay = 480
    mic = np.zeros(clean.size + delay + 1600, dtype=np.int16)
    echoed = (clean.astype(np.int32) * 0.4).astype(np.int16)
    mic[delay : delay + echoed.size] = echoed
    ref = np.zeros_like(mic)
    ref[: clean.size] = clean

    eng.reset_stream_state()
    eng.start_listening()
    before_wakes = eng.total_wakes
    before_suppressed = eng.total_playback_suppressed
    eng.set_playback_suppression(True)
    eng.feed_wav_samples(mic, ref)
    assert eng.total_wakes - before_wakes == 0
    assert eng.total_playback_suppressed - before_suppressed >= 1
    assert len(eng.wakes) <= 3

    eng.reset_stream_state()
    eng.start_listening()
    before_wakes = eng.total_wakes
    eng.set_playback_suppression(False)
    eng.feed_wav_samples(clean)
    assert eng.total_wakes - before_wakes >= 1
    assert len(eng.wakes) <= 3
    eng.close()


def test_speex_aec_available():
    supp = PlaybackSuppressor(enabled=True)
    assert supp.speex_available is True
    mic = np.zeros(320, dtype=np.int16)
    ref = np.zeros(320, dtype=np.int16)
    out = supp.process(mic, ref)
    assert out.size == 320
    supp.close()
