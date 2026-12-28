"""Process CPU% and RSS sampling without third-party monitors."""
from __future__ import annotations

import os
import time
from pathlib import Path


class ResourceMonitor:
    def __init__(self) -> None:
        self._last_wall = time.perf_counter()
        self._last_cpu = self._cpu_seconds()
        self.ncpu = os.cpu_count() or 1

    def _cpu_seconds(self) -> float:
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
        utime = int(stat[13])
        stime = int(stat[14])
        return (utime + stime) / float(ticks)

    def rss_mb(self) -> float:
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
                kb = float(line.split()[1])
                return kb / 1024.0
        return 0.0

    def sample(self) -> tuple[float, float, float]:
        now = time.perf_counter()
        cpu = self._cpu_seconds()
        dt = max(1e-6, now - self._last_wall)
        dcpu = max(0.0, cpu - self._last_cpu)
        self._last_wall = now
        self._last_cpu = cpu
        total_pct = 100.0 * dcpu / dt
        single_pct = total_pct  # process percent of one core-equivalent wall
        return single_pct, total_pct / self.ncpu, self.rss_mb()
