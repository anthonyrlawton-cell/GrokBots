"""Local-only IPC: Unix domain socket or Windows named pipe. Never binds TCP."""
from __future__ import annotations

import json
import os
import queue
import socket
import threading
from typing import Optional

from .constants import UNIX_SOCKET_PATH, WINDOWS_PIPE_NAME


class LocalIpcBroadcaster:
    def __init__(self, path: Optional[str] = None, max_queue: int = 64) -> None:
        self.path = path or (WINDOWS_PIPE_NAME if os.name == "nt" else UNIX_SOCKET_PATH)
        self.max_queue = max_queue
        self._q: queue.Queue[str] = queue.Queue(maxsize=max_queue)
        self._stop = threading.Event()
        self._thread: Optional[threading.Thread] = None
        self._clients: list = []
        self.dropped = 0
        self._sock: Optional[socket.socket] = None

    def start(self) -> None:
        if self._thread and self._thread.is_alive():
            return
        self._stop.clear()
        if os.name != "nt":
            if os.path.exists(self.path):
                os.unlink(self.path)
            sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
            sock.bind(self.path)
            os.chmod(self.path, 0o600)
            sock.listen(8)
            sock.settimeout(0.2)
            self._sock = sock
        self._thread = threading.Thread(target=self._run, name="aether-ipc", daemon=True)
        self._thread.start()

    def publish(self, payload: dict) -> None:
        line = json.dumps(payload, separators=(",", ":"))
        try:
            self._q.put_nowait(line)
        except queue.Full:
            try:
                self._q.get_nowait()
            except queue.Empty:
                pass
            self.dropped += 1
            try:
                self._q.put_nowait(line)
            except queue.Full:
                self.dropped += 1

    def stop(self) -> None:
        self._stop.set()
        if self._thread:
            self._thread.join(timeout=1.0)
        if self._sock:
            try:
                self._sock.close()
            except OSError:
                pass
            self._sock = None
        if os.name != "nt" and os.path.exists(self.path):
            try:
                os.unlink(self.path)
            except OSError:
                pass
        for client in list(self._clients):
            self._close_client(client)
        self._clients.clear()

    def _run(self) -> None:
        if os.name == "nt":
            self._run_windows()
        else:
            self._run_unix()

    def _run_unix(self) -> None:
        assert self._sock is not None
        while not self._stop.is_set():
            try:
                conn, _ = self._sock.accept()
                conn.setblocking(False)
                self._clients.append(conn)
            except socket.timeout:
                pass
            except OSError:
                if self._stop.is_set():
                    break
            self._flush()

    def _run_windows(self) -> None:
        import ctypes
        from ctypes import wintypes

        kernel32 = ctypes.windll.kernel32
        PIPE_ACCESS_OUTBOUND = 0x00000002
        FILE_FLAG_OVERLAPPED = 0x40000000
        PIPE_TYPE_BYTE = 0x00000000
        PIPE_NOWAIT = 0x00000001
        INVALID_HANDLE_VALUE = ctypes.c_void_p(-1).value

        while not self._stop.is_set():
            handle = kernel32.CreateNamedPipeW(
                self.path,
                PIPE_ACCESS_OUTBOUND,
                PIPE_TYPE_BYTE | PIPE_NOWAIT,
                8,
                65536,
                65536,
                0,
                None,
            )
            if handle == INVALID_HANDLE_VALUE or handle is None:
                self._stop.wait(0.2)
                continue
            kernel32.ConnectNamedPipe(handle, None)
            self._clients.append(handle)
            self._flush()
            # Keep serving until stop; additional clients accepted on next loop if disconnected.
            while not self._stop.is_set():
                self._flush()
                self._stop.wait(0.05)
            kernel32.CloseHandle(handle)

    def _flush(self) -> None:
        pending = []
        while True:
            try:
                pending.append(self._q.get_nowait())
            except queue.Empty:
                break
        if not pending:
            return
        blob = ("\n".join(pending) + "\n").encode("utf-8")
        alive = []
        for client in self._clients:
            try:
                if os.name == "nt":
                    written = ctypes_write(client, blob)
                    if written:
                        alive.append(client)
                    else:
                        self._close_client(client)
                else:
                    client.sendall(blob)
                    alive.append(client)
            except OSError:
                self._close_client(client)
        self._clients = alive

    def _close_client(self, client) -> None:
        try:
            if os.name == "nt":
                import ctypes

                ctypes.windll.kernel32.CloseHandle(client)
            else:
                client.close()
        except Exception:
            pass


def ctypes_write(handle, blob: bytes) -> bool:
    import ctypes
    from ctypes import wintypes

    written = wintypes.DWORD(0)
    ok = ctypes.windll.kernel32.WriteFile(handle, blob, len(blob), ctypes.byref(written), None)
    return bool(ok)
