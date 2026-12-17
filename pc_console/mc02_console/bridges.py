"""External tool bridges: TCP raw CLI stream, Linux POSIX PTY, VOFA+ (JustFloat/FireWater), PlotJuggler."""

from __future__ import annotations

import asyncio
import json
import os
import socket
import struct
import time
from typing import Dict, List, Optional, Sequence, Set, Tuple

from .kinematics import ClosedChainLegPose
from .protocol import TelemetryExtFrame, TelemetryFrame

JUSTFLOAT_TAIL = b"\x00\x00\x80\x7f"

VOFA_PRESETS: Dict[str, Tuple[str, ...]] = {
    "att_imu": ("roll_deg", "pitch_deg", "yaw_deg", "gyro_x", "gyro_y", "gyro_z", "acc_norm"),
    "hips": ("q_lf", "q_lr", "q_rf", "q_rr", "tau_lf", "tau_lr", "tau_rf", "tau_rr"),
    "wheels_vel": ("dq_wl", "dq_wr", "tau_wl", "tau_wr", "v_est", "stagger_mm", "l0_l", "l0_r"),
    "rl_gimbal": (
        "rl_act_0", "rl_act_1", "rl_act_2", "rl_act_3", "rl_act_4", "rl_act_5",
        "gimbal_yaw_deg", "gimbal_pitch_deg", "infer_last_us",
    ),
    "all_core": (
        "roll_deg", "pitch_deg", "yaw_deg",
        "q_lf", "q_lr", "q_rf", "q_rr",
        "dq_wl", "dq_wr", "v_est",
        "battery_v", "bus_current_a", "infer_last_us",
    ),
}


def extract_vofa_channels(
    preset: str,
    tlm: TelemetryFrame,
    ext: Optional[TelemetryExtFrame],
    left_pose: Optional[ClosedChainLegPose],
    right_pose: Optional[ClosedChainLegPose],
) -> List[float]:
    import math

    values: Dict[str, float] = {
        "roll_deg": tlm.roll_deg,
        "pitch_deg": tlm.pitch_deg,
        "yaw_deg": tlm.yaw_deg,
        "gyro_x": tlm.gyro_rad_s[0],
        "gyro_y": tlm.gyro_rad_s[1],
        "gyro_z": tlm.gyro_rad_s[2],
        "acc_norm": tlm.acc_norm_mps2,
        "q_lf": tlm.q_hip_rad[0],
        "q_lr": tlm.q_hip_rad[1],
        "q_rf": tlm.q_hip_rad[2],
        "q_rr": tlm.q_hip_rad[3],
        "tau_lf": tlm.tau_hip_nm[0],
        "tau_lr": tlm.tau_hip_nm[1],
        "tau_rf": tlm.tau_hip_nm[2],
        "tau_rr": tlm.tau_hip_nm[3],
        "dq_wl": tlm.dq_wheel_rad_s[0],
        "dq_wr": tlm.dq_wheel_rad_s[1],
        "tau_wl": tlm.tau_wheel_nm[0],
        "tau_wr": tlm.tau_wheel_nm[1],
        "infer_last_us": float(tlm.infer_last_us),
        "v_est": ext.v_est_mps if ext else 0.0,
        "stagger_mm": ext.stagger_mm if ext else 0.0,
        "l0_l": (ext.l0_m[0] if ext else (left_pose.virtual_length_m if left_pose else 0.0)),
        "l0_r": (ext.l0_m[1] if ext else (right_pose.virtual_length_m if right_pose else 0.0)),
        "battery_v": ext.battery_v if ext else 0.0,
        "bus_current_a": ext.bus_current_a if ext else 0.0,
        "gimbal_yaw_deg": math.degrees(ext.gimbal_yaw_rad) if ext else 0.0,
        "gimbal_pitch_deg": math.degrees(ext.gimbal_pitch_rad) if ext else 0.0,
        "rl_act_0": ext.rl_action[0] if ext else 0.0,
        "rl_act_1": ext.rl_action[1] if ext else 0.0,
        "rl_act_2": ext.rl_action[2] if ext else 0.0,
        "rl_act_3": ext.rl_action[3] if ext else 0.0,
        "rl_act_4": ext.rl_action[4] if ext else 0.0,
        "rl_act_5": ext.rl_action[5] if ext else 0.0,
    }
    cols = VOFA_PRESETS.get(preset, VOFA_PRESETS["att_imu"])
    return [float(values.get(c, 0.0)) for c in cols]


def encode_vofa_justfloat(channels: Sequence[float]) -> bytes:
    if not channels:
        return JUSTFLOAT_TAIL
    return struct.pack(f"<{len(channels)}f", *channels) + JUSTFLOAT_TAIL


def encode_vofa_firewater(channels: Sequence[float]) -> bytes:
    line = ",".join(f"{v:.5f}" for v in channels) + "\n"
    return line.encode("ascii")


class TcpBroadcastServer:
    """Non-blocking asyncio TCP broadcast server for raw CLI bytes or VOFA+ stream."""

    def __init__(self, name: str) -> None:
        self.name = name
        self.host = "127.0.0.1"
        self.port = 0
        self.running = False
        self.error: str = ""
        self.bytes_sent = 0
        self._server: Optional[asyncio.AbstractServer] = None
        self._clients: Set[asyncio.StreamWriter] = set()

    @property
    def client_count(self) -> int:
        return len(self._clients)

    async def start(self, host: str, port: int) -> bool:
        await self.stop()
        try:
            self._server = await asyncio.start_server(self._on_client, host, port)
            sockets = self._server.sockets
            self.host = host
            self.port = sockets[0].getsockname()[1] if sockets else port
            self.running = True
            self.error = ""
            return True
        except OSError as exc:
            self.error = str(exc)
            self.running = False
            return False

    async def _on_client(self, reader: asyncio.StreamReader, writer: asyncio.StreamWriter) -> None:
        self._clients.add(writer)
        try:
            while True:
                data = await reader.read(1024)
                if not data:
                    break
        except (OSError, asyncio.CancelledError):
            pass
        finally:
            self._clients.discard(writer)
            try:
                writer.close()
                await writer.wait_closed()
            except Exception:
                pass

    def broadcast(self, data: bytes) -> None:
        if not self.running or not data or not self._clients:
            return
        dead: List[asyncio.StreamWriter] = []
        for w in list(self._clients):
            try:
                if w.is_closing() or w.transport.get_write_buffer_size() > 262144:
                    dead.append(w)
                    continue
                w.write(data)
                self.bytes_sent += len(data)
            except Exception:
                dead.append(w)
        for w in dead:
            self._clients.discard(w)
            try:
                w.close()
            except Exception:
                pass

    async def stop(self) -> None:
        self.running = False
        for w in list(self._clients):
            try:
                w.close()
            except Exception:
                pass
        self._clients.clear()
        if self._server is not None:
            self._server.close()
            try:
                await self._server.wait_closed()
            except Exception:
                pass
            self._server = None

    def status_dict(self) -> Dict[str, object]:
        return {
            "enabled": self.running,
            "host": self.host,
            "port": self.port,
            "clients": self.client_count,
            "bytes_sent": self.bytes_sent,
            "error": self.error,
        }


class LinuxPtyBridge:
    """POSIX PTY virtual serial bridge for Ubuntu 22.04 NUC (minicom / screen / VOFA+)."""

    DEFAULT_SYMLINK = "/tmp/mc02-wireless-uart"

    def __init__(self) -> None:
        self.supported = os.name == "posix"
        self.enabled = False
        self.pts_path = ""
        self.symlink_path = self.DEFAULT_SYMLINK
        self.error = "" if self.supported else "Windows 不支援 POSIX PTY，請使用 TCP 串口橋接"
        self.bytes_sent = 0
        self._master_fd: Optional[int] = None
        self._slave_fd: Optional[int] = None

    def start(self, symlink_path: Optional[str] = None) -> bool:
        if not self.supported:
            return False
        self.stop()
        try:
            import pty  # type: ignore
            import tty  # type: ignore

            master_fd, slave_fd = pty.openpty()
            tty.setraw(slave_fd)
            os.set_blocking(master_fd, False)
            pts_name = os.ttyname(slave_fd)

            link_target = symlink_path or self.DEFAULT_SYMLINK
            try:
                if os.path.islink(link_target) or os.path.exists(link_target):
                    os.unlink(link_target)
                os.symlink(pts_name, link_target)
                self.symlink_path = link_target
            except OSError:
                self.symlink_path = pts_name

            self._master_fd = master_fd
            self._slave_fd = slave_fd
            self.pts_path = pts_name
            self.enabled = True
            self.error = ""
            return True
        except Exception as exc:
            self.error = f"無法建立 PTY: {exc}"
            self.stop()
            return False

    def write(self, data: bytes) -> None:
        if not self.enabled or self._master_fd is None or not data:
            return
        try:
            written = os.write(self._master_fd, data)
            self.bytes_sent += max(0, written)
        except BlockingIOError:
            # Drop when no terminal reader is attached to prevent event loop stall.
            pass
        except OSError as exc:
            self.error = str(exc)

    def stop(self) -> None:
        self.enabled = False
        if self.symlink_path and self.pts_path and self.symlink_path != self.pts_path:
            try:
                if os.path.islink(self.symlink_path) and os.readlink(self.symlink_path) == self.pts_path:
                    os.unlink(self.symlink_path)
            except OSError:
                pass
        for fd in (self._master_fd, self._slave_fd):
            if fd is not None:
                try:
                    os.close(fd)
                except OSError:
                    pass
        self._master_fd = None
        self._slave_fd = None
        self.pts_path = ""

    def status_dict(self) -> Dict[str, object]:
        return {
            "supported": self.supported,
            "enabled": self.enabled,
            "pts_path": self.pts_path,
            "symlink_path": self.symlink_path if self.enabled else "",
            "bytes_sent": self.bytes_sent,
            "error": self.error,
        }


class VofaBridge:
    """VOFA+ JustFloat / FireWater bridge over TCP Server and optional UDP push."""

    def __init__(self) -> None:
        self.tcp = TcpBroadcastServer("vofa")
        self.protocol = "justfloat"  # "justfloat" | "firewater"
        self.preset = "att_imu"
        self.udp_enabled = False
        self.udp_host = "127.0.0.1"
        self.udp_port = 1347
        self._udp_sock: Optional[socket.socket] = None
        self.frames_sent = 0
        self.error = ""

    async def start(
        self,
        tcp_enabled: bool = True,
        tcp_host: str = "127.0.0.1",
        tcp_port: int = 14552,
        protocol: str = "justfloat",
        preset: str = "att_imu",
        udp_target: Optional[Tuple[str, int]] = None,
    ) -> None:
        if protocol in ("justfloat", "firewater"):
            self.protocol = protocol
        if preset in VOFA_PRESETS:
            self.preset = preset

        if tcp_enabled:
            await self.tcp.start(tcp_host, tcp_port)
            self.error = self.tcp.error
        else:
            await self.tcp.stop()

        if udp_target is not None:
            self.set_udp_target(True, udp_target[0], udp_target[1])

    def set_udp_target(self, enabled: bool, host: str = "127.0.0.1", port: int = 1347) -> None:
        if self._udp_sock is not None:
            try:
                self._udp_sock.close()
            except OSError:
                pass
            self._udp_sock = None
        self.udp_enabled = enabled
        self.udp_host = host
        self.udp_port = port
        if enabled:
            try:
                sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
                sock.setblocking(False)
                self._udp_sock = sock
                self.error = ""
            except OSError as exc:
                self.error = str(exc)
                self.udp_enabled = False

    def publish(
        self,
        tlm: TelemetryFrame,
        ext: Optional[TelemetryExtFrame],
        left_pose: Optional[ClosedChainLegPose],
        right_pose: Optional[ClosedChainLegPose],
        wpm_sample: Optional[Dict[str, Optional[float]]] = None,
    ) -> None:
        if not self.tcp.running and not self.udp_enabled:
            return
        vals = extract_vofa_channels(self.preset, tlm, ext, left_pose, right_pose)
        payload = (
            encode_vofa_justfloat(vals)
            if self.protocol == "justfloat"
            else encode_vofa_firewater(vals)
        )
        if self.tcp.running:
            self.tcp.broadcast(payload)
        if self.udp_enabled and self._udp_sock is not None:
            try:
                self._udp_sock.sendto(payload, (self.udp_host, self.udp_port))
            except OSError:
                pass
        self.frames_sent += 1

    async def stop(self) -> None:
        await self.tcp.stop()
        self.set_udp_target(False)

    def status_dict(self) -> Dict[str, object]:
        return {
            "enabled": self.tcp.running or self.udp_enabled,
            "tcp_enabled": self.tcp.running,
            "tcp_host": self.tcp.host,
            "tcp_port": self.tcp.port,
            "tcp_clients": self.tcp.client_count,
            "udp_enabled": self.udp_enabled,
            "udp_host": self.udp_host,
            "udp_port": self.udp_port,
            "protocol": self.protocol,
            "preset": self.preset,
            "presets": list(VOFA_PRESETS.keys()),
            "channels": list(VOFA_PRESETS.get(self.preset, ())),
            "frames_sent": self.frames_sent,
            "error": self.error or self.tcp.error,
        }


class PlotJugglerBridge:
    """Streams hierarchical JSON telemetry over UDP for PlotJuggler's UDP Server plugin."""

    def __init__(self) -> None:
        self.enabled = False
        self.host = "127.0.0.1"
        self.port = 9870
        self.frames_sent = 0
        self.error = ""
        self._sock: Optional[socket.socket] = None
        self._t0 = time.monotonic()

    def start(self, host: str = "127.0.0.1", port: int = 9870) -> bool:
        self.stop()
        try:
            sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            sock.setblocking(False)
            self._sock = sock
            self.host = host
            self.port = int(port)
            self.enabled = True
            self.error = ""
            self._t0 = time.monotonic()
            return True
        except OSError as exc:
            self.error = str(exc)
            self.enabled = False
            return False

    def publish(
        self,
        tlm: TelemetryFrame,
        ext: Optional[TelemetryExtFrame],
        left_pose: Optional[ClosedChainLegPose],
        right_pose: Optional[ClosedChainLegPose],
        wpm_sample: Optional[Dict[str, Optional[float]]] = None,
    ) -> None:
        if not self.enabled or self._sock is None:
            return
        doc: Dict[str, object] = {
            "timestamp": round(time.monotonic() - self._t0, 6),
            "mc02_uptime_s": round(tlm.uptime_ms * 0.001, 4),
            "imu": {
                "roll_deg": round(tlm.roll_deg, 4),
                "pitch_deg": round(tlm.pitch_deg, 4),
                "yaw_deg": round(tlm.yaw_deg, 4),
                "gyro_x": round(tlm.gyro_rad_s[0], 5),
                "gyro_y": round(tlm.gyro_rad_s[1], 5),
                "gyro_z": round(tlm.gyro_rad_s[2], 5),
                "acc_norm": round(tlm.acc_norm_mps2, 4),
            },
            "hip": {
                "q_lf": round(tlm.q_hip_rad[0], 5),
                "q_lr": round(tlm.q_hip_rad[1], 5),
                "q_rf": round(tlm.q_hip_rad[2], 5),
                "q_rr": round(tlm.q_hip_rad[3], 5),
                "tau_lf": round(tlm.tau_hip_nm[0], 4),
                "tau_lr": round(tlm.tau_hip_nm[1], 4),
                "tau_rf": round(tlm.tau_hip_nm[2], 4),
                "tau_rr": round(tlm.tau_hip_nm[3], 4),
            },
            "wheel": {
                "dq_l": round(tlm.dq_wheel_rad_s[0], 4),
                "dq_r": round(tlm.dq_wheel_rad_s[1], 4),
                "tau_l": round(tlm.tau_wheel_nm[0], 4),
                "tau_r": round(tlm.tau_wheel_nm[1], 4),
            },
            "leg": {
                "l0_left": round(left_pose.virtual_length_m, 5) if left_pose else 0.0,
                "l0_right": round(right_pose.virtual_length_m, 5) if right_pose else 0.0,
                "diff_left": round(tlm.q_hip_rad[0] - tlm.q_hip_rad[1], 5),
                "diff_right": round(tlm.q_hip_rad[2] - tlm.q_hip_rad[3], 5),
            },
            "timing": {
                "loop_hz": tlm.loop_hz,
                "infer_last_us": tlm.infer_last_us,
                "infer_max_us": tlm.infer_max_us,
            },
        }
        if ext is not None:
            doc["gimbal"] = {
                "yaw_rad": round(ext.gimbal_yaw_rad, 5),
                "pitch_rad": round(ext.gimbal_pitch_rad, 5),
                "tau_yaw": round(ext.gimbal_tau_nm[0], 4),
                "tau_pitch": round(ext.gimbal_tau_nm[1], 4),
            }
            doc["power"] = {
                "battery_v": round(ext.battery_v, 3),
                "bus_current_a": round(ext.bus_current_a, 3),
                "power_w": round(ext.battery_v * ext.bus_current_a, 2),
            }
            doc["rl"] = {
                "v_est": round(ext.v_est_mps, 4),
                "stagger_mm": round(ext.stagger_mm, 2),
                "actions": [round(x, 4) for x in ext.rl_action],
            }
        if wpm_sample:
            wpm_clean: Dict[str, object] = {}
            for k, v in wpm_sample.items():
                if isinstance(v, bool):
                    wpm_clean[k] = 1 if v else 0
                elif isinstance(v, (int, float)):
                    wpm_clean[k] = v
            if wpm_clean:
                doc["wpm_pro"] = wpm_clean
        try:
            raw = json.dumps(doc, separators=(",", ":")).encode("utf-8")
            self._sock.sendto(raw, (self.host, self.port))
            self.frames_sent += 1
        except OSError:
            pass

    def stop(self) -> None:
        self.enabled = False
        if self._sock is not None:
            try:
                self._sock.close()
            except OSError:
                pass
            self._sock = None

    def status_dict(self) -> Dict[str, object]:
        return {
            "enabled": self.enabled,
            "host": self.host,
            "port": self.port,
            "frames_sent": self.frames_sent,
            "error": self.error,
        }
