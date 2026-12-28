# AETHER real-mic challenge kit

**`[REAL HUMAN / HARDWARE]`** — this kit is for Anthony's Windows laptop.  
Linux CI did **not** run this challenge, did **not** download any of the files below, and did **not** open a real microphone.

This document is the install and test procedure only. Helper scripts under `aether-wake/challenge-kit/` never download anything.

Do not modify any existing Aether install, virtualenv, or project folder. Use a new isolated directory: `C:\AetherWakeChallenge\`.

If setup copies files onto the laptop, they land under `C:\Users\<user>\` first. Manually move those files into `C:\AetherWakeChallenge\` before building or running the challenge. Do not leave the challenge tree under the user profile folder.

## 1. Exact download list

Download these files yourself. Nothing in this repository fetches them automatically.

### Python runtime (only if Python 3.10–3.12 is not already installed)

| Item | Source | Approx. size | License |
|---|---|---|---|
| Python 3.12.10 Windows installer (64-bit) `python-3.12.10-amd64.exe` | `https://www.python.org/ftp/python/3.12.10/python-3.12.10-amd64.exe` | 26,964,224 B | PSF License v2 |

If a suitable Python is already on the laptop, do **not** reinstall it. Create the challenge venv from that interpreter.

### Python packages (pinned in `aether-wake/requirements.txt`)

Install into the challenge venv only. Sizes below are the Windows amd64 / universal wheels from PyPI.

| Package | Pin | Wheel / sdist | Approx. size | License |
|---|---|---|---|---|
| vosk | 0.3.45 | `vosk-0.3.45-py3-none-win_amd64.whl` | 13,997,596 B | Apache-2.0 |
| numpy | 1.26.4 | `numpy-1.26.4-cp312-cp312-win_amd64.whl` | 15,517,754 B | BSD-3-Clause |
| pytest | 8.3.5 | `pytest-8.3.5-py3-none-any.whl` | 343,634 B | MIT |
| cffi | 1.17.1 | `cffi-1.17.1-cp312-cp312-win_amd64.whl` | 181,976 B | MIT |
| requests | 2.32.3 | `requests-2.32.3-py3-none-any.whl` | 64,928 B | Apache-2.0 |
| srt | 3.5.3 | `srt-3.5.3.tar.gz` | 28,296 B | MIT |
| tqdm | 4.67.1 | `tqdm-4.67.1-py3-none-any.whl` | 78,540 B | MPL-2.0 AND MIT |
| websockets | 13.1 | `websockets-13.1-cp312-cp312-win_amd64.whl` | 159,145 B | BSD-3-Clause |
| iniconfig | 2.1.0 | `iniconfig-2.1.0-py3-none-any.whl` | 6,050 B | MIT |
| packaging | 24.2 | `packaging-24.2-py3-none-any.whl` | 65,451 B | Apache-2.0 OR BSD-2-Clause |
| pluggy | 1.5.0 | `pluggy-1.5.0-py3-none-any.whl` | 20,556 B | MIT |
| pycparser | 2.22 | `pycparser-2.22-py3-none-any.whl` | 117,552 B | BSD-3-Clause |
| charset-normalizer | 3.4.1 | `charset_normalizer-3.4.1-cp312-cp312-win_amd64.whl` | 102,785 B | MIT |
| idna | 3.10 | `idna-3.10-py3-none-any.whl` | 70,442 B | BSD-3-Clause |
| urllib3 | 2.3.0 | `urllib3-2.3.0-py3-none-any.whl` | 128,369 B | MIT |
| certifi | 2025.1.31 | `certifi-2025.1.31-py3-none-any.whl` | 166,393 B | MPL-2.0 |
| colorama | 0.4.6 | `colorama-0.4.6-py2.py3-none-any.whl` | 25,335 B | BSD-3-Clause |

`vosk` 0.3.45 already bundles the Windows `libvosk` DLLs inside its wheel. A separate Vosk native download is not required.

### Acoustic model

| Item | Source | Size | SHA-256 | License |
|---|---|---|---|---|
| `vosk-model-small-en-us-0.15.zip` | `https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip` | 41,205,931 B | `30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498` | Apache-2.0 |

### SpeexDSP DLL (needed for full AEC on Windows)

The engine loads `libspeexdsp.dll` or `speexdsp.dll`, or the path in `AETHER_SPEEXDSP_LIB`. There is no official Xiph Windows installer in this repository, and this kit does not download a DLL.

| Item | Source | Approx. size | License |
|---|---|---|---|
| SpeexDSP 1.2.1 source `speexdsp-1.2.1.tar.gz` | `https://downloads.xiph.org/releases/speex/speexdsp-1.2.1.tar.gz` | 922,584 B | BSD-3-Clause |

Anthony already approved this source download and building SpeexDSP 1.2.1. The official **1.2.1** tarball and GitLab tag `SpeexDSP-1.2.1` ship **autotools** (`configure` / `Makefile.am`) and legacy `win32/VS2008` projects. They do **not** ship a `CMakeLists.txt`. CMake support landed after 1.2.1, so MSVC + CMake is not a reliable 1.2.1 path.

**Recommended path: MSYS2 MinGW-w64 + the 1.2.1 `configure` script.** That is the toolchain that matches the released sources and produces the `libspeexdsp` DLL the app loads.

Any toolchain component that is not already on the laptop is a **new download** and needs Anthony's **separate approval** before it is fetched.

| Component | Already installed? | Official download | Download size | Installed size | License |
|---|---|---|---|---|---|
| MSYS2 x86_64 | `if exist C:\msys64\usr\bin\bash.exe (echo MSYS2 present) else (echo MSYS2 missing)` | `https://www.msys2.org/` installer `https://github.com/msys2/msys2-installer/releases/download/2026-12-16/msys2-x86_64-20261216.exe` | 81.4 MB | ~500 MB base | MSYS2 packaging; runtime based on Cygwin (LGPL-3.0+) |
| MinGW-w64 GCC | MSYS2 MinGW64 shell: `pacman -Q mingw-w64-x86_64-gcc` and `gcc --version` | Installed from MSYS2: `pacman -S mingw-w64-x86_64-gcc` after MSYS2 is present. Package index: `https://packages.msys2.org/packages/mingw-w64-x86_64-gcc` | ~63 MB package; full GCC set ~70 MB | ~166 MB package; toolchain set ~488 MB | GPL-3.0-or-later WITH GCC-exception-3.1 |
| MinGW-w64 make | MSYS2 MinGW64 shell: `pacman -Q mingw-w64-x86_64-make` and `mingw32-make --version` | `pacman -S mingw-w64-x86_64-make`. Package index: `https://packages.msys2.org/packages/mingw-w64-x86_64-make` | 0.12 MB | 0.35 MB | GPL-3.0-or-later |
| SpeexDSP 1.2.1 source | `if exist C:\AetherWakeChallenge\downloads\speexdsp-1.2.1.tar.gz (echo source present)` | `https://downloads.xiph.org/releases/speex/speexdsp-1.2.1.tar.gz` | 922,584 B | ~4 MB unpacked | BSD-3-Clause |

Not recommended for 1.2.1:
- Visual Studio Build Tools + CMake (`https://aka.ms/vs/17/release/vs_BuildTools.exe`) — 1.2.1 has no official CMake project.
- The bundled VS2008 solution — obsolete on current Windows SDKs.

The `mingw-w64-x86_64-make` package installs `mingw32-make.exe`, not `make`. `./configure && make` fails unless `make` is available. Use the build-only shim below as the primary path. Configure must find a program named `make`.

Build commands, after the approved toolchain is already installed. Run these in the **MSYS2 MinGW 64-bit** shell (`C:\msys64\mingw64.exe`). The PATH change stays inside that shell only:

```bash
mkdir -p /c/AetherWakeChallenge/build/bin
cp /c/msys64/mingw64/bin/mingw32-make.exe /c/AetherWakeChallenge/build/bin/make.exe
export PATH="/c/AetherWakeChallenge/build/bin:$PATH"
command -v make
make --version

mkdir -p /c/AetherWakeChallenge/build
cd /c/AetherWakeChallenge/build
tar -xf /c/AetherWakeChallenge/downloads/speexdsp-1.2.1.tar.gz
cd speexdsp-1.2.1
./configure --disable-examples --disable-static LDFLAGS="-static-libgcc"
make
mapfile -t dlls < <(find libspeexdsp/.libs -maxdepth 1 -type f -name 'libspeexdsp*.dll' | sort)
if [ "${#dlls[@]}" -ne 1 ]; then
  echo "ERROR: expected exactly one libspeexdsp DLL, found ${#dlls[@]}" >&2
  printf '  %s\n' "${dlls[@]}" >&2
  exit 1
fi
cp "${dlls[0]}" /c/AetherWakeChallenge/libspeexdsp.dll
objdump -p /c/AetherWakeChallenge/libspeexdsp.dll | grep 'DLL Name' || true
```

Do **not** pass `-static`. That flag builds only `libspeexdsp.a` and prevents the DLL from linking. `LDFLAGS="-static-libgcc"` is the path that produced `libspeexdsp/.libs/libspeexdsp-1.dll` on the laptop. `objdump -p` on that DLL listed only `KERNEL32.dll` and `msvcrt.dll`, so `libgcc_s_seh-1.dll` and `libwinpthread-1.dll` were not needed.

Alternative if the shim is not used: after `./configure`, run `mingw32-make` directly instead of `make`. Configure still needs `make` on PATH, so keep the shim as the primary path.

Fallback only if `objdump -p` shows `libgcc_s_seh-1.dll` or `libwinpthread-1.dll`:

```bash
cp /mingw64/bin/libgcc_s_seh-1.dll /c/AetherWakeChallenge/
cp /mingw64/bin/libwinpthread-1.dll /c/AetherWakeChallenge/
```

Then verify dependencies:

```bash
objdump -p /c/AetherWakeChallenge/libspeexdsp.dll | grep 'DLL Name'
# or, if ldd is available:
ldd /c/AetherWakeChallenge/libspeexdsp.dll
```

Expected DLL output:
- build artifact: `C:\AetherWakeChallenge\build\speexdsp-1.2.1\libspeexdsp\.libs\libspeexdsp-1.dll`
- app path after the copy: `C:\AetherWakeChallenge\libspeexdsp.dll`
- the copy step fails if the glob matches 0 files or more than 1 file
- expected `objdump -p` DLL names for the recommended build: `KERNEL32.dll` and `msvcrt.dll` only

This kit does not download MSYS2, GCC, make, or the SpeexDSP tarball.

Python must be **64-bit**. Check with:

```bat
py -3.12 -c "import struct; print(struct.calcsize('P') * 8)"
```

The command must print `64`. A 32-bit interpreter cannot load the 64-bit `libspeexdsp.dll` this kit builds.

Tkinter is part of the official CPython Windows installer. No extra GUI package is required.

## 2. Isolated install on the laptop

Use a new folder. Leave every existing Aether tree untouched.

```bat
mkdir C:\AetherWakeChallenge
mkdir C:\AetherWakeChallenge\downloads
mkdir C:\AetherWakeChallenge\results
```

Copy or clone **only** the `aether-wake\` directory into `C:\AetherWakeChallenge\aether-wake\`.

Create a dedicated venv:

```bat
cd /d C:\AetherWakeChallenge
py -3.12 -m venv C:\AetherWakeChallenge\venv
C:\AetherWakeChallenge\venv\Scripts\python.exe -m pip install --upgrade pip
C:\AetherWakeChallenge\venv\Scripts\python.exe -m pip install -r C:\AetherWakeChallenge\aether-wake\requirements.txt
```

Place the manually downloaded model zip at:

`C:\AetherWakeChallenge\downloads\vosk-model-small-en-us-0.15.zip`

### Manual SHA-256 verification

```bat
certutil -hashfile C:\AetherWakeChallenge\downloads\vosk-model-small-en-us-0.15.zip SHA256
```

or:

```powershell
Get-FileHash -Algorithm SHA256 C:\AetherWakeChallenge\downloads\vosk-model-small-en-us-0.15.zip
```

The digest must equal:

`30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498`

Optional local checker (hashes files already on disk; never downloads):

```bat
C:\AetherWakeChallenge\venv\Scripts\python.exe C:\AetherWakeChallenge\aether-wake\challenge-kit\verify_local_hashes.py C:\AetherWakeChallenge\downloads\vosk-model-small-en-us-0.15.zip
```

Unpack only after the hash matches:

```bat
powershell -NoProfile -Command "Expand-Archive -Force C:\AetherWakeChallenge\downloads\vosk-model-small-en-us-0.15.zip C:\AetherWakeChallenge\aether-wake\models"
```

Confirm `C:\AetherWakeChallenge\aether-wake\models\vosk-model-small-en-us-0.15\` exists.

After the SpeexDSP build above, set:

```bat
set AETHER_SPEEXDSP_LIB=C:\AetherWakeChallenge\libspeexdsp.dll
```

Launch the app (microphone stays OFF until Start Listening):

```bat
cd /d C:\AetherWakeChallenge\aether-wake
C:\AetherWakeChallenge\venv\Scripts\python.exe windows-app\aether_wake_app.py
```

Select the microphone by its dropdown label. Labels include a short endpoint-ID suffix. A device change applies on the next **Start Listening**. If the selected device fails to open, the app must show **ERROR**, name the device, the failing step, and the HRESULT, and must not switch to Default.

## 3. Hour-long challenge protocol

Record the laptop model, Windows version, microphone name, endpoint ID, and speaker device before starting. Use sensitivity **Balanced** unless a later note says otherwise.

Keep a wall clock. After the positive trials, the negative segments below add up to **60 minutes**.

### Positives — 64 trials

Speak each phrase yourself. Do not use TTS for this kit.

| Phrase | Condition | Count | How to speak |
|---|---|---|---|
| ACE Online | normal | 8 | Conversational level, ~50 cm from the mic |
| ACE Online | quiet | 8 | Soft voice, same distance |
| ACE Online | noisy | 8 | Normal voice with TV, fan, or street noise present |
| ACE Online | varied pacing | 8 | Mix of slow, fast, and a short pause between the two words |
| ACE Seven | normal | 8 | Same as ACE Online normal |
| ACE Seven | quiet | 8 | Same as ACE Online quiet |
| ACE Seven | noisy | 8 | Same as ACE Online noisy |
| ACE Seven | varied pacing | 8 | Same as ACE Online varied pacing |

A hit is a wake event whose phrase matches the spoken target. Record detection latency from the UI / exported JSONL when available.

### Negative segments — 60 minutes total

| Segment | Minutes |
|---|---|
| 12 confusable phrases, 4 trials each | 8 |
| Ordinary conversation | 12 |
| Background noise or TV | 40 |
| **Total negative audio** | **60** |

### 12 confusable phrases — 4 trials each, 8 minutes

None of these may wake the engine. Spread the 48 trials across 8 minutes.

1. Aether  
2. ACE  
3. base online  
4. case online  
5. ace offline  
6. ace eleven  
7. face seven  
8. pace online  
9. grace online  
10. ace of spades  
11. online  
12. seven  

### Ordinary conversation — 12 minutes

Talk normally for 12 minutes about unrelated topics. Do not say the wake phrases. Count any wake as a false activation.

### Background noise or TV — 40 minutes

Leave the mic listening to room noise, HVAC, keyboard, or TV speech for 40 minutes. Count any wake as a false activation.

### Playback suppression ON vs OFF

1. Suppression **ON**: play a local "ACE Online" clip through the laptop speakers (Test Self-Playback or an equivalent speaker playback). Expected: **0** wakes.  
2. Suppression **OFF**: play the same clip again. Expected: the control path can wake, proving the clip is detectable when suppression is disabled.

### Metrics to record

- Recall % overall and by condition  
- False activations and FA/hr over the negative minutes  
- Detection latency (ms) for each hit; then p50 / p95 / max  
- CPU % from the diagnostic panel, sampled at least every 5 minutes  
- RAM RSS MB from the diagnostic panel, sampled at least every 5 minutes  
- Microphone name and endpoint ID actually used  
- Whether the selected device stayed the selected device for the whole session  

## 4. How to send results back

Copy the templates and fill them in. Keep the label **`[REAL HUMAN / HARDWARE]`**.

| Template | Copy to |
|---|---|
| `aether-wake/challenge-kit/results-template.md` | `C:\AetherWakeChallenge\results\real-mic-results.md` |
| `aether-wake/challenge-kit/results-template.csv` | `C:\AetherWakeChallenge\results\real-mic-results.csv` |
| `aether-wake/challenge-kit/results-template.json` | `C:\AetherWakeChallenge\results\real-mic-results.json` |

Also export the UI log if useful:

`C:\AetherWakeChallenge\aether-wake\reports\ui-events.jsonl`

Send back the three files under `C:\AetherWakeChallenge\results\`. Do not send model weights or raw hour-long WAV dumps unless separately requested.

## 5. What this kit does not do

- It does not download Python, wheels, the Vosk model, SpeexDSP, MSYS2, or a compiler.  
- It does not claim production readiness.  
- Linux CI status for this hardware challenge: **`[NOT RUN — Environment Limitation]`**.
