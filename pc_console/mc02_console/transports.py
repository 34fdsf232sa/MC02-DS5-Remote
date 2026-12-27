"""Transport backends: Wi-Fi UDP 14550 (stdlib), Demo Simulator, and optional USB-UART (pyserial)."""

from __future__ import annotations

import asyncio
import errno
import glob
import os
import socket
import threading
import time
from typing import Any, Callable, Dict, List, Optional, Tuple

from . import protocol as proto
from .demo_sim import DemoSimulator

try:
    import serial  # type: ignore
    import serial.tools.list_ports  # type: ignore
except ImportError:
    serial = None  # type: ignore


def is_pyserial_available() -> bool:
    return serial is not None


async def sock_recvfrom_compat(
    loop: asyncio.AbstractEventLoop,
    sock: socket.socket,
    bufsize: int,
) -> Tuple[bytes, Any]:
    """Receive a UDP datagram across Python 3.8-3.14 (SelectorEventLoop <3.11 lacks sock_recvfrom)."""
    native = getattr(loop, "sock_recvfrom", None)
    if callable(native):
        return await native(sock, bufsize)

    try:
        return sock.recvfrom(bufsize)
    except (BlockingIOError, InterruptedError):
        pass

    fd = sock.fileno()
    if fd < 0:
        raise OSError(errno.EBADF, "Bad file descriptor")

    fut: asyncio.Future = loop.create_future()

    def _on_readable() -> None:
        if fut.done():
            return
        try:
            result = sock.recvfrom(bufsize)
        except (BlockingIOError, InterruptedError):
            return
        except Exception as exc:
            try:
                loop.remove_reader(fd)
            except Exception:
                pass
            if not fut.done():
                fut.set_exception(exc)
            return
        try:
            loop.remove_reader(fd)
        except Exception:
            pass
        if not fut.done():
            fut.set_result(result)

    try:
        loop.add_reader(fd, _on_readable)
    except (NotImplementedError, AttributeError):
        fut.cancel()
        while True:
            try:
                return sock.recvfrom(bufsize)
            except (BlockingIOError, InterruptedError):
                await asyncio.sleep(0.005)

    try:
        return await fut
    finally:
        try:
            loop.remove_reader(fd)
        except Exception:
            pass


def list_serial_ports() -> List[Dict[str, str]]:
    ports: List[Dict[str, str]] = []
    if serial is not None:
        try:
            for p in serial.tools.list_ports.comports():
                ports.append(
                    {
                        "device": str(p.device),
                        "description": str(p.description or ""),
                        "hwid": str(p.hwid or ""),
                    }
                )
            return ports
        except Exception:
            pass
    if os.name == "posix":
        for pattern in ("/dev/ttyACM*", "/dev/ttyUSB*", "/dev/pts/*"):
            for dev in sorted(glob.glob(pattern)):
                ports.append({"device": dev, "description": "POSIX serial device", "hwid": ""})
    return ports


class BaseTransport:
    mode_name = "disconnected"

    async def start(self) -> None:
        raise NotImplementedError

    async def stop(self) -> None:
        raise NotImplementedError

    def send_raw(self, data: bytes) -> None:
        raise NotImplementedError


class UdpPicoTransport(BaseTransport):
    """Non-blocking UDP client for Pico 2 W SoftAP (`192.168.4.1:14550`)."""

    mode_name = "udp"
    _SIO_UDP_CONNRESET = 0x9800000C

    def __init__(
        self,
        host: str,
        port: int,
        on_rx_bytes: Callable[[bytes], None],
        on_connection_changed: Callable[[bool, str], None],
        broadcast_host: str = proto.DEFAULT_BROADCAST_HOST,
    ) -> None:
        self.host = host or proto.DEFAULT_WIFI_HOST
        self.port = int(port or proto.DEFAULT_UDP_PORT)
        self.broadcast_host = broadcast_host
        self._on_rx = on_rx_bytes
        self._on_conn = on_connection_changed
        self._sock: Optional[socket.socket] = None
        self._task: Optional[asyncio.Task] = None
        self._hello_task: Optional[asyncio.Task] = None
        self._running = False
        self._connected = False
        self._hello_seq = 0
        self._target_addr: Tuple[str, int] = (self.host, self.port)
        self._last_rx_mono = 0.0

    async def start(self) -> None:
        await self.stop()
        self._running = True
        self._connected = False
        self._target_addr = (self.host, self.port)
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        if os.name == "nt":
            try:
                sock.ioctl(self._SIO_UDP_CONNRESET, False)  # type: ignore[arg-type]
            except (OSError, AttributeError, ValueError):
                pass
        sock.setblocking(False)
        sock.bind(("0.0.0.0", 0))
        self._sock = sock
        self._last_rx_mono = time.monotonic()
        self._on_conn(False, f"Wi-Fi UDP 正在連接 {self.host}:{self.port} (發送 0x03 訂閱心跳)...")
        self._task = asyncio.create_task(self._rx_loop())
        self._hello_task = asyncio.create_task(self._hello_loop())

    async def _hello_loop(self) -> None:
        while self._running and self._sock is not None:
            hello = proto.encode_app_hello(self._hello_seq, subscribe_telemetry=True)
            self._hello_seq = (self._hello_seq + 1) & 0xFF
            try:
                self._sock.sendto(hello, self._target_addr)
            except OSError:
                pass
            if not self._connected and self.broadcast_host and self.broadcast_host != self._target_addr[0]:
                try:
                    self._sock.sendto(hello, (self.broadcast_host, self.port))
                except OSError:
                    pass
            if self._connected and (time.monotonic() - self._last_rx_mono) > 2.5:
                self._connected = False
                self._on_conn(False, "Wi-Fi UDP 心跳逾時，等待 Pico 2 W 重連")
            await asyncio.sleep(0.5)

    async def _rx_loop(self) -> None:
        loop = asyncio.get_running_loop()
        while self._running and self._sock is not None:
            try:
                data, sender = await sock_recvfrom_compat(loop, self._sock, 2048)
                if not self._running:
                    break
                if data:
                    self._last_rx_mono = time.monotonic()
                    if not self._connected:
                        self._connected = True
                        self._target_addr = (sender[0], self.port)
                        self._on_conn(True, f"Wi-Fi UDP 已連線 Pico 2 W ({sender[0]}:{self.port})")
                    self._on_rx(data)
            except ConnectionResetError:
                await asyncio.sleep(0.05)
            except asyncio.CancelledError:
                break
            except OSError:
                if not self._running:
                    break
                await asyncio.sleep(0.1)

    def send_raw(self, data: bytes) -> None:
        if not self._running or self._sock is None:
            return
        try:
            self._sock.sendto(data, self._target_addr)
        except OSError:
            pass

    async def stop(self) -> None:
        self._running = False
        for t in (self._hello_task, self._task):
            if t is not None:
                t.cancel()
                try:
                    await t
                except asyncio.CancelledError:
                    pass
        self._hello_task = None
        self._task = None
        if self._sock is not None:
            try:
                self._sock.close()
            except OSError:
                pass
            self._sock = None
        self._connected = False


class DemoTransport(BaseTransport):
    """Offline 50 Hz closed-loop simulator transport."""

    mode_name = "demo"

    def __init__(
        self,
        on_rx_bytes: Callable[[bytes], None],
        on_connection_changed: Callable[[bool, str], None],
    ) -> None:
        self._sim = DemoSimulator(on_rx_bytes)
        self._on_conn = on_connection_changed
        self._task: Optional[asyncio.Task] = None
        self._running = False

    @property
    def simulator(self) -> DemoSimulator:
        return self._sim

    async def start(self) -> None:
        await self.stop()
        self._running = True
        self._sim.reset_clock()
        self._on_conn(True, "離線物理模擬器已啟動 (50 Hz 輪腿閉環 + 0x85 CLI)")
        self._task = asyncio.create_task(self._loop())

    async def _loop(self) -> None:
        next_t = time.monotonic()
        try:
            while self._running:
                self._sim.step()
                next_t += 0.02
                sleep_s = next_t - time.monotonic()
                if sleep_s > 0:
                    await asyncio.sleep(sleep_s)
                else:
                    next_t = time.monotonic()
                    await asyncio.sleep(0)
        except asyncio.CancelledError:
            pass

    def send_raw(self, data: bytes) -> None:
        if self._running:
            self._sim.handle_upstream(data)

    async def stop(self) -> None:
        self._running = False
        if self._task is not None:
            self._task.cancel()
            try:
                await self._task
            except asyncio.CancelledError:
                pass
            self._task = None


class SerialTransport(BaseTransport):
    """Optional USB-UART transport using `pyserial` when installed."""

    mode_name = "serial"

    def __init__(
        self,
        port_name: str,
        baudrate: int,
        on_rx_bytes: Callable[[bytes], None],
        on_connection_changed: Callable[[bool, str], None],
    ) -> None:
        self.port_name = port_name
        self.baudrate = int(baudrate or proto.DEFAULT_BAUDRATE)
        self._on_rx = on_rx_bytes
        self._on_conn = on_connection_changed
        self._ser = None
        self._thread: Optional[threading.Thread] = None
        self._stop_evt = threading.Event()
        self._loop: Optional[asyncio.AbstractEventLoop] = None
        self._tx_lock = threading.Lock()

    async def start(self) -> None:
        await self.stop()
        if serial is None:
            self._on_conn(
                False,
                "未安裝 pyserial（請執行 pip install pyserial，或改用 Wi-Fi UDP / Demo 模式）",
            )
            return
        if not self.port_name:
            self._on_conn(False, "請選擇有效的串口裝置 (如 COM5 或 /dev/ttyACM0)")
            return
        try:
            self._ser = serial.Serial(self.port_name, self.baudrate, timeout=0.05)
        except Exception as exc:
            self._ser = None
            self._on_conn(False, f"無法開啟串口 {self.port_name}: {exc}")
            return

        self._loop = asyncio.get_running_loop()
        self._stop_evt.clear()
        self._on_conn(True, f"USB-UART 已連線 {self.port_name} @ {self.baudrate} bps")
        self._thread = threading.Thread(target=self._reader_thread, name="mc02-serial-rx", daemon=True)
        self._thread.start()

    def _reader_thread(self) -> None:
        while not self._stop_evt.is_set() and self._ser is not None:
            try:
                waiting = getattr(self._ser, "in_waiting", 0) or 1
                chunk = self._ser.read(min(512, max(1, waiting)))
                if chunk and self._loop is not None:
                    self._loop.call_soon_threadsafe(self._on_rx, chunk)
            except Exception as exc:
                if not self._stop_evt.is_set() and self._loop is not None:
                    self._loop.call_soon_threadsafe(
                        self._on_conn, False, f"串口讀取中斷 ({self.port_name}): {exc}"
                    )
                break

    def send_raw(self, data: bytes) -> None:
        if self._ser is None or self._stop_evt.is_set():
            return
        with self._tx_lock:
            try:
                self._ser.write(data)
            except Exception:
                pass

    async def stop(self) -> None:
        self._stop_evt.set()
        if self._ser is not None:
            try:
                self._ser.close()
            except Exception:
                pass
            self._ser = None
        if self._thread is not None:
            self._thread.join(timeout=0.5)
            self._thread = None
