"""Canonical audio, grammar, and Stage-2 defaults from the AETHER spec."""

SAMPLE_RATE = 16000
FRAME_MS = 20
FRAME_SAMPLES = 320
FRAME_BYTES = 640
PCM_DTYPE_WIDTH = 2

PREROLL_MS_DEFAULT = 2000
PREROLL_SAMPLES = SAMPLE_RATE * PREROLL_MS_DEFAULT // 1000  # 32000
PREROLL_BYTES = PREROLL_SAMPLES * PCM_DTYPE_WIDTH  # 64000

HPF_HZ = 80.0
TARGET_RMS_DBFS = -20.0
MAX_GAIN_DB = 18.0
NOISE_GUARD_DB = 4.0
ABSOLUTE_QUIET_DBFS = -52.0
ATTACK_MS = 15.0
RELEASE_MS = 250.0
NOISE_WINDOW_S = 3.0

CLIP_ABS = 32700
CLIP_RATIO_REJECT = 0.02
LOW_LEVEL_DBFS = -48.0

COOLDOWN_MS = 1500
MAX_INTERWORD_GAP_MS = 350.0
MIN_PHRASE_MS = 350.0
MAX_PHRASE_MS = 1800.0

RESET_INTERVAL_MS = 30000
RESET_DEFER_MS = 2000

AEC_FILTER_SAMPLES = 3200  # 200 ms
NCC_WINDOW_MS = 100
NCC_MAX_LAG_MS = 150
LOOPBACK_ACTIVE_DBFS = -40.0
ECHO_CORR_THRESHOLD = 0.35
PLAYBACK_HANGOVER_MS = 250

TARGET_ACE_ONLINE = "ace online"
TARGET_ACE_SEVEN = "ace seven"
PHRASE_LABELS = {
    TARGET_ACE_ONLINE: "ACE Online",
    TARGET_ACE_SEVEN: "ACE Seven",
}

# Competing anti-target attractors required by the spec. "aether" is OOV in
# vosk-model-small-en-us-0.15 and is replaced at runtime by ether/either.
SPEC_ANTI_TARGETS = [
    "aether",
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
]

AETHER_FALLBACKS = ["ether", "either"]

MANDATORY_CONFUSABLES = [
    "Aether",
    "ACE",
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

SENSITIVITY_PRESETS = {
    "Strict": {"min_word_conf": 0.80, "phrase_mean_conf": 0.86},
    "Balanced": {"min_word_conf": 0.72, "phrase_mean_conf": 0.80},
    "Sensitive": {"min_word_conf": 0.62, "phrase_mean_conf": 0.72},
}

UNIX_SOCKET_PATH = "/tmp/aether-wake-v1.sock"
WINDOWS_PIPE_NAME = r"\\.\pipe\aether-wake-v1"
