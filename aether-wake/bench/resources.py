"""Benchmark resource helpers: RSS and real-time streaming CPU %."""
from __future__ import annotations

import os
from pathlib import Path


def cpu_seconds() -> float:
    if os.name == "nt":
        import ctypes
        from ctypes import wintypes

        class FILETIME(ctypes.Structure):
            _fields_ = [("dwLowDateTime", wintypes.DWORD), ("dwHighDateTime", wintypes.DWORD)]

        kernel = FILETIME()
        user = FILETIME()
        dummy = FILETIME()
        handle = ctypes.windll.kernel32.GetCurrentProcess()
        ctypes.windll.kernel32.GetProcessTimes(
            handle, ctypes.byref(dummy), ctypes.byref(dummy), ctypes.byref(kernel), ctypes.byref(user)
        )

        def _to_s(ft: FILETIME) -> float:
            val = (ft.dwHighDateTime << 32) | ft.dwLowDateTime
            return val / 10_000_000.0

        return _to_s(kernel) + _to_s(user)

    stat = Path("/proc/self/stat").read_text(encoding="utf-8").split()
    ticks = os.sysconf("SC_CLK_TCK")
    return (int(stat[13]) + int(stat[14])) / float(ticks)


def rss_mb() -> float:
    if os.name == "nt":
        import ctypes
        from ctypes import wintypes

        class PROCESS_MEMORY_COUNTERS(ctypes.Structure):
            _fields_ = [
                ("cb", wintypes.DWORD),
                ("PageFaultCount", wintypes.DWORD),
                ("PeakWorkingSetSize", ctypes.c_size_t),
                ("WorkingSetSize", ctypes.c_size_t),
                ("QuotaPeakPagedPoolUsage", ctypes.c_size_t),
                ("QuotaPagedPoolUsage", ctypes.c_size_t),
                ("QuotaPeakNonPagedPoolUsage", ctypes.c_size_t),
                ("QuotaNonPagedPoolUsage", ctypes.c_size_t),
                ("PagefileUsage", ctypes.c_size_t),
                ("PeakPagefileUsage", ctypes.c_size_t),
            ]

        counters = PROCESS_MEMORY_COUNTERS()
        counters.cb = ctypes.sizeof(PROCESS_MEMORY_COUNTERS)
        ctypes.windll.psapi.GetProcessMemoryInfo(
            ctypes.windll.kernel32.GetCurrentProcess(), ctypes.byref(counters), counters.cb
        )
        return counters.WorkingSetSize / (1024.0 * 1024.0)

    status = Path("/proc/self/status").read_text(encoding="utf-8")
    for line in status.splitlines():
        if line.startswith("VmRSS:"):
            return float(line.split()[1]) / 1024.0
    return 0.0


def realtime_cpu_percent(cpu_delta_s: float, audio_duration_s: float) -> tuple[float, float]:
    """Return (single-core-equivalent %, total multi-core %).

    Real-time streaming CPU % = 100 * cpu_seconds / audio_duration_seconds
    = RTF * 100. This is not offline wall-clock saturation.
    """
    ncpu = os.cpu_count() or 1
    if audio_duration_s <= 0:
        return 0.0, 0.0
    single = 100.0 * max(0.0, cpu_delta_s) / audio_duration_s
    return single, single / float(ncpu)
