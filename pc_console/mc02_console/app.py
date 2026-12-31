"""Main coordinator wiring transports, protocol parser, kinematics, recorder, bridges, and web server."""

from __future__ import annotations

import asyncio
import json
import secrets
import time
from datetime import datetime
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence, Tuple
from urllib.parse import parse_qs, unquote

from . import PROTOCOL_TAG, VERSION
from . import keymap as km
from . import kinematics as kin
from . import protocol as proto
from .bridges import (
    VOFA_PRESETS,
    LinuxPtyBridge,
    PlotJugglerBridge,
    TcpBroadcastServer,
    VofaBridge,
)
from .cli_stream import CliStreamProcessor, ConsoleEvent
from .recorder import LinkDiagnosticsLogger, SessionRecorder
from .transports import (
    BaseTransport,
    DemoTransport,
    SerialTransport,
    UdpPicoTransport,
    is_pyserial_available,
    list_serial_ports,
)
from .wpm_pro import WpmProPoller
from .ws_server import (
    HttpRequest,
    HttpResponse,
    HttpWsServer,
    WebSocketClient,
    build_content_disposition,
)


class Mc02ConsoleApp:
    """Orchestrates live telemetry, wireless CLI, external bridges, disk recording, and Web UI."""

    def __init__(
        self,
        web_dir: Path,
        assets_dir: Optional[Path],
        data_dir: Path,
        bind_host: str = "127.0.0.1",
        http_port: int = 8765,
        initial_mode: str = "udp",
        pico_host: str = proto.DEFAULT_WIFI_HOST,
        pico_port: int = proto.DEFAULT_UDP_PORT,
        serial_port: str = "",
        baudrate: int = proto.DEFAULT_BAUDRATE,
        enable_tcp_cli: bool = False,
        tcp_cli_port: int = 14551,
        enable_pty: bool = False,
        enable_vofa: bool = False,
        vofa_port: int = 14552,
        vofa_proto: str = "justfloat",
        plotjuggler_target: Optional[Tuple[str, int]] = None,
        wpm_url: str = "",
        wpm_hz: float = 2.0,
        wpm_auto: bool = False,
        auto_sync_on_connect: bool = True,
        auto_sync_delay_s: float = 0.25,
        auto_sync_pace_s: float = 0.10,
    ) -> None:
        self.web_dir = Path(web_dir)
        self.assets_dir = Path(assets_dir) if assets_dir else None
        self.data_dir = Path(data_dir)
        self.bind_host = bind_host
        self.http_port = int(http_port)

        self.initial_mode = initial_mode
        self.pico_host = pico_host
        self.pico_port = int(pico_port)
        self.serial_port = serial_port
        self.baudrate = int(baudrate)

        self._init_tcp_cli = enable_tcp_cli
        self._init_tcp_cli_port = int(tcp_cli_port)
        self._init_pty = enable_pty
        self._init_vofa = enable_vofa
        self._init_vofa_port = int(vofa_port)
        self._init_vofa_proto = vofa_proto
        self._init_pj_target = plotjuggler_target
        self._init_wpm_url = (wpm_url or "").strip()
        self._init_wpm_hz = float(wpm_hz)
        self._init_wpm_auto = bool(wpm_auto) or (self._init_wpm_url.lower() == "auto")
        self._auto_sync_on_connect = bool(auto_sync_on_connect)
        self._auto_sync_delay_s = max(0.0, float(auto_sync_delay_s))
        self._auto_sync_pace_s = max(0.0, float(auto_sync_pace_s))

        self.parser = proto.StreamFrameParser()
        self.cli = CliStreamProcessor()
        self.recorder = SessionRecorder(self.data_dir)
        self.link_diag = LinkDiagnosticsLogger(self.data_dir)

        self.tcp_cli_bridge = TcpBroadcastServer("cli")
        self.pty_bridge = LinuxPtyBridge()
        self.vofa_bridge = VofaBridge()
        self.pj_bridge = PlotJugglerBridge()
        self.wpm_poller = WpmProPoller(on_update=self._on_wpm_update)

        self.server = HttpWsServer(
            web_dir=self.web_dir,
            assets_dir=self.assets_dir,
            api_handler=self._handle_http_api,
            on_ws_connect=self._on_ws_connect,
            on_ws_message=self._on_ws_message,
            on_ws_disconnect=self._on_ws_disconnect,
        )
        # Intercept /assets/chassis/p2_guide.json so missing guide returns 404 JSON gracefully
        # and newly synced p2_guide.json is served immediately without stale caching.
        self._orig_route_http = self.server._route_http
        self.server._route_http = self._route_http_with_guide  # type: ignore[method-assign]

        self.transport: Optional[BaseTransport] = None
        self.link_mode: str = "disconnected"
        self.link_connected: bool = False
        self.link_message: str = "尚未連線"
        self.is_stale: bool = False
        self.telemetry_hz: int = 0
        self.rx_tlm_count: int = 0
        self.rx_ext_count: int = 0
        self.has_ext_stream: bool = False
        self.tx_cmd_count: int = 0
        self._rx_hz_window: int = 0
        self._last_tlm_rx_mono: Optional[float] = None
        self._cmd_seq: int = 1
        self._cli_tx_seq: int = 1
        self._pending_requests: Dict[Tuple[int, int], int] = {}
        self._ack_waiters: Dict[Tuple[int, int], asyncio.Future] = {}
        self._probe_requests: set[Tuple[int, int]] = set()
        self._pending_profile_queries: set[int] = set()
        self._pending_preflight: Optional[Dict[str, Any]] = None
        self._last_preflight_sent_mono: float = 0.0
        self._used_preflight_nonces: set[int] = set()
        self.last_preflight: Optional[Dict[str, Any]] = None
        self.last_safe_profile: Optional[Dict[str, object]] = None
        self.last_buzzer: Optional[Dict[str, object]] = None
        self.last_precrouch: Optional[Dict[str, object]] = None
        self.last_hip_comp: Dict[int, Dict[str, object]] = {}
        self.last_wheel_tune: Optional[Dict[str, object]] = None
        self.last_pico_version: Optional[Dict[str, object]] = None
        self.last_hip_offsets_mrad: Optional[List[int]] = None
        self.last_hip_zero_ack: Optional[Dict[str, object]] = None
        self._hip_wrap_busy: bool = False
        self._teleop_busy: bool = False
        self.estop_latched_hint: bool = False
        self._estop_generation: int = 0
        self._conn_generation: int = 0
        self._pending_disarm_seqs: set[int] = set()
        self._ds5_last_online: Optional[bool] = None
        self._ds5_bt_dropped_alert: bool = False
        self._ds5_bt_dropped_detail: str = ""
        self._ds5_last_battery_raw: int = 0
        self._ds5_online_live: bool = False
        self._ds5_battery_raw_live: int = 0
        self._ds5_last_low_battery_broadcast: bool = False
        self.last_teleop_limits: Tuple[float, float, float] = (
            proto.TELEOP_DEFAULT_VX_MPS,
            proto.TELEOP_DEFAULT_WZ_RAD_S,
            proto.TELEOP_DEFAULT_DZ_M,
        )
        self._sync_task: Optional[asyncio.Task] = None
        self._sync_triggered_for_conn: bool = False

        self.last_tlm: Optional[proto.TelemetryFrame] = None
        self.last_ext: Optional[proto.TelemetryExtFrame] = None
        self.last_standup_mode: int = proto.STANDUP_MODE_RL_UNIFIED_HEADLESS
        self.last_left_pose: Optional[kin.ClosedChainLegPose] = None
        self.last_right_pose: Optional[kin.ClosedChainLegPose] = None
        self.last_bridge: Optional[proto.BridgeStatusFrame] = None
        self.last_ack: Optional[Dict[str, object]] = None
        self.active_keymap: km.GamepadProfile = km.MC02_DEFAULT
        self.presets: List[km.GamepadProfile] = list(km.TEAM_PRESETS)

        self._cli_batch: List[Dict[str, object]] = []
        self._bg_task: Optional[asyncio.Task] = None
        self._cli_flush_task: Optional[asyncio.Task] = None
        self._stopping = False

    async def start(self) -> Tuple[str, int]:
        host, port = await self.server.start(self.bind_host, self.http_port)
        self.bind_host = host
        self.http_port = port

        if self._init_tcp_cli:
            await self.tcp_cli_bridge.start(self.bind_host, self._init_tcp_cli_port)
        if self._init_pty and self.pty_bridge.supported:
            self.pty_bridge.start()
        if self._init_vofa:
            await self.vofa_bridge.start(
                tcp_enabled=True,
                tcp_host=self.bind_host,
                tcp_port=self._init_vofa_port,
                protocol=self._init_vofa_proto,
            )
        if self._init_pj_target is not None:
            self.pj_bridge.start(self._init_pj_target[0], self._init_pj_target[1])
        if self._init_wpm_auto:
            asyncio.create_task(self.wpm_poller.discover_and_start(poll_hz=self._init_wpm_hz))
        elif self._init_wpm_url:
            await self.wpm_poller.start(self._init_wpm_url, self._init_wpm_hz)

        self._bg_task = asyncio.create_task(self._maintenance_loop())
        self._cli_flush_task = asyncio.create_task(self._cli_batch_loop())

        if self.initial_mode in ("udp", "demo", "serial"):
            await self.connect(
                self.initial_mode,
                host=self.pico_host,
                port=self.pico_port,
                serial_port=self.serial_port,
                baud=self.baudrate,
            )
        return host, port

    async def stop(self) -> None:
        self._stopping = True
        for t in (self._sync_task, self._cli_flush_task, self._bg_task):
            if t is not None:
                t.cancel()
                try:
                    await t
                except asyncio.CancelledError:
                    pass
        self._sync_task = None
        await self.disconnect(reason="Server shutting down")
        self.recorder.stop()
        self.link_diag.close()
        await self.tcp_cli_bridge.stop()
        self.pty_bridge.stop()
        await self.vofa_bridge.stop()
        self.pj_bridge.stop()
        await self.wpm_poller.stop()
        await self.server.stop()

    async def connect(
        self,
        mode: str,
        host: Optional[str] = None,
        port: Optional[int] = None,
        serial_port: Optional[str] = None,
        baud: Optional[int] = None,
    ) -> None:
        await self.disconnect()
        mode_clean = (mode or "udp").lower()
        if host:
            self.pico_host = host.strip()
        if port:
            self.pico_port = int(port)
        if serial_port is not None:
            self.serial_port = serial_port.strip()
        if baud:
            self.baudrate = int(baud)

        self.parser.reset()
        self.cli.reset(keep_events=True)
        self.rx_tlm_count = 0
        self.rx_ext_count = 0
        self.has_ext_stream = False
        self.last_ext = None
        self.last_safe_profile = None
        self.last_buzzer = None
        self.last_precrouch = None
        self.last_hip_comp = {}
        self.last_wheel_tune = None
        self.last_pico_version = None
        self.last_hip_offsets_mrad = None
        self.last_hip_zero_ack = None
        self.estop_latched_hint = False
        self._conn_generation += 1
        self._pending_disarm_seqs.clear()
        self._ds5_last_online = None
        self._ds5_bt_dropped_alert = False
        self._ds5_bt_dropped_detail = ""
        self._ds5_last_battery_raw = 0
        self._ds5_online_live = False
        self._ds5_battery_raw_live = 0
        self._ds5_last_low_battery_broadcast = False
        self._clear_ack_waiters()
        self._probe_requests.clear()
        self._pending_profile_queries.clear()
        self._sync_triggered_for_conn = False
        self._rx_hz_window = 0
        self._last_tlm_rx_mono = None
        self.is_stale = False
        self.telemetry_hz = 0
        self.link_mode = mode_clean

        if mode_clean == "udp":
            self.transport = UdpPicoTransport(
                self.pico_host,
                self.pico_port,
                on_rx_bytes=self._on_rx_bytes,
                on_connection_changed=self._on_connection_changed,
            )
        elif mode_clean == "demo":
            self.transport = DemoTransport(
                on_rx_bytes=self._on_rx_bytes,
                on_connection_changed=self._on_connection_changed,
            )
        elif mode_clean == "serial":
            self.transport = SerialTransport(
                self.serial_port,
                self.baudrate,
                on_rx_bytes=self._on_rx_bytes,
                on_connection_changed=self._on_connection_changed,
            )
        else:
            self.link_mode = "disconnected"
            self.link_connected = False
            self.link_message = "已斷開連線"
            self._broadcast_status()
            return

        await self.transport.start()
        self._broadcast_status()

    async def disconnect(self, reason: str = "已中斷連線") -> None:
        old_mode = self.link_mode
        if self._sync_task is not None:
            self._sync_task.cancel()
            try:
                await self._sync_task
            except asyncio.CancelledError:
                pass
            self._sync_task = None
        if self.transport is not None:
            await self.transport.stop()
            self.transport = None
        self.link_mode = "disconnected"
        self.link_connected = False
        self.is_stale = False
        self.telemetry_hz = 0
        self.rx_ext_count = 0
        self.has_ext_stream = False
        self.last_ext = None
        self.last_safe_profile = None
        self.last_buzzer = None
        self.last_precrouch = None
        self.last_hip_comp = {}
        self.last_wheel_tune = None
        self.last_pico_version = None
        self.last_hip_offsets_mrad = None
        self.last_hip_zero_ack = None
        self.estop_latched_hint = False
        self._conn_generation += 1
        self._pending_disarm_seqs.clear()
        self._ds5_last_online = None
        self._ds5_bt_dropped_alert = False
        self._ds5_bt_dropped_detail = ""
        self._ds5_last_battery_raw = 0
        self._ds5_online_live = False
        self._ds5_battery_raw_live = 0
        self._ds5_last_low_battery_broadcast = False
        self._clear_ack_waiters()
        self._probe_requests.clear()
        self._pending_profile_queries.clear()
        self._sync_triggered_for_conn = False
        self._rx_hz_window = 0
        self._last_tlm_rx_mono = None
        self.link_message = reason
        if old_mode != "disconnected":
            ev = self.cli.add_event("LINK", f"{old_mode.upper()} {reason}")
            self._cli_batch.append(ev.to_dict())
            self.recorder.record_event_line(f"LINK {old_mode} disconnected")
        self._broadcast_status()

    def _on_connection_changed(self, connected: bool, message: str) -> None:
        self.link_connected = connected
        self.link_message = message
        if not connected:
            self._last_tlm_rx_mono = None
            self.is_stale = False
            self.telemetry_hz = 0
        elif self.recorder.should_auto_record(self.link_mode) and self.recorder.state_dict()["active"] is None:
            self.recorder.start(self.link_mode)
        ev = self.cli.add_event("LINK", message, level="INFO" if connected else "WARN")
        self._cli_batch.append(ev.to_dict())
        self.recorder.record_event_line(f"LINK {self.link_mode} {message}")
        self._broadcast_status()

    def _ds5_status_fields(self) -> Dict[str, Any]:
        ds5_online = bool(self._ds5_online_live) and self.link_connected and not self.is_stale
        bat_raw = int(self._ds5_battery_raw_live) if (self.link_connected and not self.is_stale) else 0
        low_bat = proto.is_ds5_low_battery(ds5_online, bat_raw)
        return {
            "ds5_online": ds5_online,
            "ds5_low_battery": low_bat,
            "ds5_battery_raw": bat_raw,
            "ds5_battery_pct": proto.ds5_battery_pct(bat_raw),
            "ds5_battery_label": proto.format_ds5_battery_label(bat_raw),
            "ds5_low_battery_message": proto.format_ds5_low_battery_message(bat_raw) if low_bat else "",
            "ds5_low_battery_arm_hint": proto.format_ds5_low_battery_arm_hint(bat_raw) if low_bat else "",
            "ds5_bt_dropped_alert": self._ds5_bt_dropped_alert,
            "ds5_bt_dropped_banner": proto.DS5_BT_DROPPED_BANNER if self._ds5_bt_dropped_alert else "",
            "ds5_bt_dropped_detail": self._ds5_bt_dropped_detail,
        }

    def _observe_ds5_link(
        self,
        *,
        source: str,
        ds5_online: bool,
        battery_raw: int,
        pico_flags: Optional[int] = None,
    ) -> None:
        bat_raw = max(0, min(255, int(battery_raw)))
        prev_online = self._ds5_last_online
        last_bat = self._ds5_last_battery_raw
        online_now = bool(ds5_online)

        self._ds5_online_live = online_now
        self._ds5_battery_raw_live = bat_raw
        if online_now and bat_raw > 0:
            self._ds5_last_battery_raw = bat_raw
        self._ds5_last_online = online_now

        need_broadcast = False
        if prev_online is True and not online_now:
            armed = bool(self.last_tlm is not None and self.last_tlm.is_armed)
            rl_mode = int(self.last_tlm.rl_mode) if self.last_tlm is not None else 0
            pf = (
                (int(pico_flags) & 0xFF)
                if pico_flags is not None
                else ((int(self.last_bridge.bridge_flags) & 0xFF) if self.last_bridge is not None else 0)
            )
            if (armed or rl_mode == 2) and not self._ds5_bt_dropped_alert:
                self._ds5_bt_dropped_alert = True
                detail = (
                    f"{proto.DS5_BT_DROPPED_MARKER} source={source} armed={int(armed)} "
                    f"rl_mode={rl_mode} last_bat={last_bat} pico_flags=0x{pf:02X}"
                )
                self._ds5_bt_dropped_detail = detail
                self.recorder.record_event_line(detail)
                self.recorder.add_marker(proto.DS5_BT_DROPPED_MARKER)
                ev = self.cli.add_event("WARN", detail, level="FAULT")
                self._cli_batch.append(ev.to_dict())
                need_broadcast = True

        low_now = proto.is_ds5_low_battery(online_now, bat_raw)
        if low_now != self._ds5_last_low_battery_broadcast:
            self._ds5_last_low_battery_broadcast = low_now
            need_broadcast = True

        if need_broadcast:
            self._broadcast_status()

    def _on_rx_bytes(self, data: bytes) -> None:
        err_before = self.parser.crc_errors
        frames = self.parser.feed(data)
        self.link_diag.on_rx(len(data), len(frames))
        if self.parser.crc_errors > err_before:
            delta = self.parser.crc_errors - err_before
            ev = self.cli.add_event(
                "SYS",
                f"幀解析校驗失敗 +{delta} (累計 {self.parser.crc_errors})",
                level="WARN",
            )
            self._cli_batch.append(ev.to_dict())

        has_tlm_update = False
        for frame in frames:
            if isinstance(frame, proto.TelemetryFrame):
                self.last_tlm = frame
                if frame.is_hw_enabled:
                    self.estop_latched_hint = False
                elif not frame.is_armed and frame.rl_fault == proto.RL_FAULT_EMERGENCY_STOP:
                    self.estop_latched_hint = True
                self.last_left_pose = kin.solve_left(frame.q_hip_rad[0], frame.q_hip_rad[1])
                self.last_right_pose = kin.solve_right(frame.q_hip_rad[2], frame.q_hip_rad[3])
                self.recorder.update_kinematics(self.last_left_pose, self.last_right_pose)
                self.rx_tlm_count += 1
                self._rx_hz_window += 1
                self._last_tlm_rx_mono = time.monotonic()
                if not self.link_connected:
                    self.link_connected = True
                self.is_stale = False
                self._observe_ds5_link(
                    source="0x82",
                    ds5_online=frame.is_ds5_online,
                    battery_raw=frame.ds5_battery,
                )
                self.recorder.append_frame(frame)
                has_tlm_update = True
                if self._auto_sync_on_connect and not self._sync_triggered_for_conn:
                    self._schedule_auto_sync(silent=True)

                self.vofa_bridge.publish(frame, self.last_ext, self.last_left_pose, self.last_right_pose)
                self.pj_bridge.publish(
                    frame,
                    self.last_ext,
                    self.last_left_pose,
                    self.last_right_pose,
                    self.wpm_poller.sample,
                )

            elif isinstance(frame, proto.TelemetryExtFrame):
                self.last_ext = frame
                self.rx_ext_count += 1
                self.has_ext_stream = True
                self.last_standup_mode = frame.standup_mode
                self.recorder.append_frame(frame)
                has_tlm_update = True

            elif isinstance(frame, proto.BridgeStatusFrame):
                self.last_bridge = frame
                if not self.link_connected:
                    self.link_connected = True
                self._observe_ds5_link(
                    source="0x84",
                    ds5_online=frame.is_bt_connected,
                    battery_raw=frame.ds5_battery,
                    pico_flags=frame.bridge_flags,
                )
                self.recorder.append_frame(frame)
                self.server.broadcast_json({"type": "bridge", "data": frame.to_dict()}, droppable=True)

            elif isinstance(frame, proto.TerminalChunk):
                self.tcp_cli_bridge.broadcast(frame.data)
                self.pty_bridge.write(frame.data)
                new_events = self.cli.feed_chunk(frame)
                for ev in new_events:
                    self._cli_batch.append(ev.to_dict())
                    self.recorder.record_event_line(f"{ev.source} {ev.text}")

            elif isinstance(frame, proto.AckFrame):
                req_key = (frame.seq, frame.cmd_id)
                req_ns = self._pending_requests.pop(req_key, None)
                is_silent_probe = req_key in self._probe_requests
                self._probe_requests.discard(req_key)
                rtt_ms = round((time.monotonic_ns() - req_ns) / 1e6, 1) if req_ns else None
                ack_dict = frame.to_dict()
                ack_dict["rtt_ms"] = rtt_ms
                ack_dict["silent_sync"] = is_silent_probe
                ack_dict["ts"] = datetime.now().strftime("%H:%M:%S.%f")[:-3]
                if frame.cmd_id == proto.ACT_STAND_PREFLIGHT:
                    pend = self._pending_preflight
                    if pend is not None and frame.seq == pend["seq"]:
                        self._pending_preflight = None
                        elapsed_ms = (time.monotonic() - pend["sent_mono"]) * 1000.0
                        parsed = proto.parse_stand_preflight_ack(frame, pend["nonce"])
                        if elapsed_ms >= 500.0 or elapsed_ms < 0.0:
                            parsed["passed"] = False
                            parsed["detail"] = "只讀預檢應答已超過 500 ms 有效期，請重新執行預檢"
                        parsed["elapsed_ms"] = round(elapsed_ms, 1)
                        parsed["ts"] = ack_dict["ts"]
                        ack_dict["preflight"] = parsed
                        ack_dict["ok"] = bool(parsed["passed"])
                        ack_dict["detail_message"] = str(parsed["detail"])
                        self.last_preflight = parsed
                    else:
                        ack_dict["preflight"] = proto.parse_stand_preflight_ack(frame, frame.detail_u32)
                        ack_dict["preflight"]["passed"] = False
                        ack_dict["preflight"]["detail"] = "收到未匹配待處理請求的 0x17 應答（已忽略）"
                self.last_ack = ack_dict
                self.recorder.append_frame(frame)
                if frame.is_ok and frame.cmd_id == proto.ACT_SET_STANDUP_MODE:
                    self.last_standup_mode = int(frame.result_i16[0])
                elif frame.is_ok and frame.cmd_id == proto.ACT_SET_MODEL_AND_MIT:
                    self.last_standup_mode = int(frame.result_i16[2])
                elif frame.cmd_id == proto.ACT_SET_SAFE_PROFILE:
                    was_query = frame.seq in self._pending_profile_queries
                    self._pending_profile_queries.discard(frame.seq)
                    if frame.is_ok:
                        parsed_prof = proto.parse_safe_profile_ack(frame)
                        ack_dict["safe_profile"] = parsed_prof
                        self.last_safe_profile = parsed_prof
                        self.last_standup_mode = int(parsed_prof["standup_mode"])
                        if (
                            self.last_precrouch is not None
                            and self.last_precrouch.get("supported") is True
                            and int(parsed_prof["profile_idx"]) >= 0
                        ):
                            self.last_precrouch = {
                                **self.last_precrouch,
                                "enabled": int(parsed_prof["profile_idx"]) != 1,
                            }
                    elif was_query and frame.status == proto.ACK_ERR_INVALID_ARG:
                        ack_dict["graceful_fallback"] = True
                        ack_dict["probe_ignored"] = True
                        ack_dict["detail_message"] = "舊版韌體不支援 0x18(0xFF) 只讀查詢（已平滑忽略）"
                elif frame.is_ok and frame.cmd_id == proto.ACT_SET_BUZZER_CFG:
                    parsed_buz = proto.parse_buzzer_cfg_ack(frame)
                    ack_dict["buzzer"] = parsed_buz
                    self.last_buzzer = parsed_buz
                elif frame.cmd_id == proto.ACT_SET_PRECROUCH_CFG:
                    parsed_pc = proto.parse_precrouch_cfg_ack(frame)
                    ack_dict["precrouch"] = parsed_pc
                    if frame.is_ok:
                        self.last_precrouch = parsed_pc
                    elif frame.status == proto.ACK_ERR_UNSUPPORTED:
                        ack_dict["graceful_fallback"] = True
                        ack_dict["detail_message"] = proto.PRECROUCH_UNSUPPORTED_FALLBACK_MSG
                        self.last_precrouch = parsed_pc
                elif frame.cmd_id == proto.ACT_SET_HIP_COMP:
                    parsed_hc = proto.parse_hip_comp_ack(frame)
                    ack_dict["hip_comp"] = parsed_hc
                    if frame.is_ok:
                        self.last_hip_comp[int(parsed_hc["hip_idx"])] = parsed_hc
                    elif frame.status == proto.ACK_ERR_UNSUPPORTED:
                        ack_dict["graceful_fallback"] = True
                elif frame.cmd_id == proto.ACT_SET_WHEEL_TUNE_CFG:
                    parsed_wt = proto.parse_wheel_tune_ack(frame)
                    ack_dict["wheel_tune"] = parsed_wt
                    if frame.is_ok:
                        self.last_wheel_tune = parsed_wt
                    elif frame.status == proto.ACK_ERR_UNSUPPORTED:
                        ack_dict["graceful_fallback"] = True
                        ack_dict["detail_message"] = proto.WHEEL_TUNE_UNSUPPORTED_FALLBACK_MSG
                        self.last_wheel_tune = parsed_wt
                elif frame.is_ok and frame.cmd_id == proto.ACT_PICO_GET_VERSION:
                    parsed_ver = proto.parse_pico_version_ack(frame)
                    ack_dict["pico_version"] = parsed_ver
                    self.last_pico_version = parsed_ver
                elif frame.is_ok and frame.cmd_id == proto.ACT_PING_SENSORS:
                    parsed_ps = proto.parse_ping_sensors_ack(frame)
                    ack_dict["ping_sensors"] = parsed_ps
                    if parsed_ps["ok"]:
                        self.last_hip_offsets_mrad = list(parsed_ps["offsets_mrad"])  # type: ignore[arg-type]
                elif frame.is_ok and frame.cmd_id == proto.ACT_SET_HIP_ZERO_CUSTOM:
                    parsed_hz = proto.parse_hip_zero_custom_ack(frame)
                    ack_dict["hip_zero_custom"] = parsed_hz
                    if parsed_hz["ok"]:
                        self.last_hip_offsets_mrad = list(parsed_hz["offsets_mrad"])  # type: ignore[arg-type]
                        self.last_hip_zero_ack = parsed_hz
                elif frame.is_ok and frame.cmd_id == proto.ACT_ZERO_HIPS_MEASURED and len(frame.result_i16) >= 4:
                    self.last_hip_offsets_mrad = [int(frame.result_i16[i]) for i in range(4)]
                elif frame.cmd_id == proto.ACT_ARM_TELEOP:
                    was_disarm = frame.seq in self._pending_disarm_seqs
                    self._pending_disarm_seqs.discard(frame.seq)
                    if frame.is_ok and (was_disarm or (len(frame.result_i16) > 0 and int(frame.result_i16[0]) == 0)):
                        self.estop_latched_hint = False
                    elif not frame.is_ok and len(frame.result_i16) > 0 and int(frame.result_i16[0]) == proto.RL_FAULT_EMERGENCY_STOP:
                        self.estop_latched_hint = True
                elif (
                    frame.cmd_id == proto.ACT_TIMED_RUN
                    and not frame.is_ok
                    and len(frame.result_i16) > 0
                    and int(frame.result_i16[0]) == proto.RL_FAULT_EMERGENCY_STOP
                ):
                    self.estop_latched_hint = True
                waiter = self._ack_waiters.pop(req_key, None)
                if waiter is not None and not waiter.done():
                    waiter.set_result(ack_dict)
                rtt_txt = f" ({rtt_ms} ms)" if rtt_ms is not None else ""
                detail_txt = str(ack_dict.get("detail_message") or "")
                detail_suffix = f" [{detail_txt}]" if detail_txt else ""
                ev_lvl = "INFO" if (ack_dict.get("ok") or ack_dict.get("graceful_fallback")) else "FAULT"
                ev = self.cli.add_event(
                    "ACK",
                    f"seq={frame.seq} {ack_dict['cmd_name']} -> {ack_dict['status_message']}{detail_suffix}{rtt_txt}",
                    level=ev_lvl,
                )
                self._cli_batch.append(ev.to_dict())
                self.server.broadcast_json({"type": "ack", "data": ack_dict}, droppable=False)

            elif isinstance(frame, proto.KeymapWirePayload):
                decoded = km.GamepadProfile.from_wire_frame(frame.payload64, self.presets)
                if decoded is not None:
                    self.active_keymap = decoded
                    ev = self.cli.add_event(
                        "SYS",
                        f"已同步鍵位：{decoded.name} (#{decoded.compute_hash():04X})",
                    )
                    self._cli_batch.append(ev.to_dict())
                    self.server.broadcast_json(
                        {"type": "keymap", "data": decoded.to_dict()}, droppable=False
                    )

        if has_tlm_update and self.last_tlm is not None:
            self.server.broadcast_json(self._build_tlm_packet(), droppable=True)

    def _build_tlm_packet(self) -> Dict[str, Any]:
        return {
            "type": "tlm",
            "tlm": self.last_tlm.to_dict() if self.last_tlm else None,
            "ext": self.last_ext.to_dict() if self.last_ext else None,
            "left_leg": self.last_left_pose.to_dict() if self.last_left_pose else None,
            "right_leg": self.last_right_pose.to_dict() if self.last_right_pose else None,
        }

    def _next_seq(self) -> int:
        seq = self._cmd_seq
        self._cmd_seq = 1 if seq >= 255 else seq + 1
        return seq

    def _dispatch_raw(
        self, raw: bytes, seq: int, cmd_id: int, label: str, *, silent: bool = False
    ) -> bool:
        if self.transport is None:
            ev = self.cli.add_event("SYS", f"未連線，無法發送 {label}", level="WARN")
            self._cli_batch.append(ev.to_dict())
            self.server.broadcast_json(
                {
                    "type": "ack",
                    "data": {
                        "seq": seq,
                        "cmd_id": cmd_id,
                        "cmd_name": label,
                        "status": -1,
                        "status_message": "尚未連線目標設備（請先啟動 UDP / 串口 / Demo 模擬器）",
                        "ok": False,
                        "rtt_ms": None,
                        "silent_sync": silent,
                    },
                },
                droppable=False,
            )
            return False

        req_key = (seq & 0xFF, cmd_id & 0xFF)
        self._pending_requests[req_key] = time.monotonic_ns()
        if silent:
            self._probe_requests.add(req_key)
        self.tx_cmd_count += 1
        self.link_diag.on_tx(1)
        self.recorder.record_request(seq, cmd_id, label)
        ev = self.cli.add_event("REQ", f"seq={seq} 0x{cmd_id:02X} {label}")
        self._cli_batch.append(ev.to_dict())
        self.transport.send_raw(raw)
        return True

    def _reject_local_ack(self, cmd_id: int, label: str, message: str, status: int = -1) -> bool:
        ev = self.cli.add_event("SYS", f"已攔截 {label}: {message}", level="WARN")
        self._cli_batch.append(ev.to_dict())
        self.server.broadcast_json(
            {
                "type": "ack",
                "data": {
                    "seq": 0,
                    "cmd_id": cmd_id,
                    "cmd_name": label,
                    "status": status,
                    "status_message": message,
                    "detail_message": message,
                    "ok": False,
                    "rtt_ms": None,
                },
            },
            droppable=False,
        )
        return False

    def _is_live_armed_or_enabled(self) -> bool:
        t = self.last_tlm
        return bool(t is not None and (t.is_armed or t.is_hw_enabled or t.is_ds5_deadman))

    def _require_disarmed(self, cmd_id: int, label: str) -> bool:
        if self._is_live_armed_or_enabled():
            return self._reject_local_ack(
                cmd_id,
                label,
                "底盤處於解鎖 / 使能 / L1 按下狀態，請先急停鎖定後再執行",
                status=proto.ACK_ERR_ARMED,
            )
        return True

    def _next_cli_tx_seq(self) -> int:
        seq = self._cli_tx_seq
        self._cli_tx_seq = 1 if seq >= 255 else seq + 1
        return seq

    def _check_clear_hip_safety(self, hip_index: int) -> Tuple[bool, str, int]:
        """Guard 0x15 against online MIT 0xFB killing healthy Xiaomi 1.5 Hz heartbeats."""
        if isinstance(hip_index, bool) or not isinstance(hip_index, int) or not (
            0 <= hip_index <= 3 or hip_index == 0xFF
        ):
            return (False, f"無效的髖關節目標索引: {hip_index!r}（僅允許 0..3 或 0xFF）", proto.ACK_ERR_INVALID_ARG)
        if self.last_tlm is None or self.is_stale:
            return (False, "無新鮮遙測（未連線或 >500 ms 逾時），無法確認目標髖離線，已安全鎖定 0x15", -1)
        targets = (0, 1, 2, 3) if hip_index == 0xFF else (hip_index,)
        healthy_online: List[str] = []
        for idx in targets:
            online = self.last_tlm.is_hip_motor_online(idx)
            has_fault = self.last_ext is not None and self.last_ext.hip_fault_state[idx] != 0
            if online and not has_fault:
                healthy_online.append(proto.HIP_NAMES[idx])
        if healthy_online:
            return (
                False,
                f"目標髖在線且健康（{', '.join(healthy_online)}），已鎖定 0x15（防 online MIT 0xFB 中斷小米 1.5 Hz 心跳）",
                -1,
            )
        return (True, "", proto.ACK_OK)

    def send_cli_text(self, text: str, append_newline: bool = True) -> bool:
        if not isinstance(text, str) or not text.strip("\r\n"):
            return self._reject_local_ack(
                proto.MSG_CLI_TX_UP,
                "CLI TX 0x05",
                "不可發送空字串",
                status=proto.ACK_ERR_INVALID_ARG,
            )
        if self.transport is None:
            return self._reject_local_ack(
                proto.MSG_CLI_TX_UP,
                "CLI TX 0x05",
                "尚未連線目標設備（請先啟動 UDP / 串口 / Demo 模擬器）",
                status=-1,
            )
        chunks = proto.encode_cli_tx_text(text, seq_start=self._cli_tx_seq, append_newline=append_newline)
        if not chunks:
            return False
        for seq, raw in chunks:
            self._cli_tx_seq = 1 if seq >= 255 else seq + 1
            self.tx_cmd_count += 1
            self.link_diag.on_tx(1)
            self.transport.send_raw(raw)
        clean_preview = text.replace("\r", "").replace("\n", " ").strip()
        ev = self.cli.add_event("TX", f"0x05 ({len(chunks)} chunk): {clean_preview}")
        self._cli_batch.append(ev.to_dict())
        return True

    def send_safe_profile(self, profile_idx: int, *, silent: bool = False) -> bool:
        label = proto.cmd_name(proto.ACT_SET_SAFE_PROFILE)
        is_query = profile_idx == proto.SAFE_PROFILE_QUERY
        if not is_query and not self._require_disarmed(proto.ACT_SET_SAFE_PROFILE, label):
            return False
        try:
            seq = self._next_seq()
            raw = proto.encode_set_safe_profile(seq, profile_idx)
        except (TypeError, ValueError) as exc:
            return self._reject_local_ack(
                proto.ACT_SET_SAFE_PROFILE, label, str(exc), status=proto.ACK_ERR_INVALID_ARG
            )
        if is_query:
            self._pending_profile_queries.add(seq & 0xFF)
        return self._dispatch_raw(raw, seq, proto.ACT_SET_SAFE_PROFILE, label, silent=silent)

    def send_buzzer_cfg(self, op: int, tone_id: int = 0) -> bool:
        label = proto.cmd_name(proto.ACT_SET_BUZZER_CFG)
        if op == proto.BUZZER_OP_TEST_TONE and not self._require_disarmed(proto.ACT_SET_BUZZER_CFG, label):
            return False
        try:
            seq = self._next_seq()
            raw = proto.encode_set_buzzer_cfg(seq, op, tone_id)
        except (TypeError, ValueError) as exc:
            return self._reject_local_ack(
                proto.ACT_SET_BUZZER_CFG, label, str(exc), status=proto.ACK_ERR_INVALID_ARG
            )
        return self._dispatch_raw(raw, seq, proto.ACT_SET_BUZZER_CFG, label)

    def send_precrouch_cfg(
        self,
        op: int,
        ramp_ms: int = 0,
        max_tau_cnm: int = 0,
        ff_scale_pct: int = 0,
        timeout_ms: int = 0,
        *,
        silent: bool = False,
    ) -> bool:
        label = proto.cmd_name(proto.ACT_SET_PRECROUCH_CFG)
        if op in (proto.PRECROUCH_OP_DISABLE, proto.PRECROUCH_OP_ENABLE) and not self._require_disarmed(
            proto.ACT_SET_PRECROUCH_CFG, label
        ):
            return False
        try:
            seq = self._next_seq()
            raw = proto.encode_set_precrouch_cfg(
                seq,
                op,
                ramp_ms=ramp_ms,
                max_tau_cnm=max_tau_cnm,
                ff_scale_pct=ff_scale_pct,
                timeout_ms=timeout_ms,
            )
        except (TypeError, ValueError) as exc:
            return self._reject_local_ack(
                proto.ACT_SET_PRECROUCH_CFG, label, str(exc), status=proto.ACK_ERR_INVALID_ARG
            )
        return self._dispatch_raw(raw, seq, proto.ACT_SET_PRECROUCH_CFG, label, silent=silent)

    def send_hip_comp(
        self,
        hip_idx: int,
        kp_scale_pct: int = 0,
        ff_scale_pct: int = 0,
        coulomb_cnm: int = 0,
        max_tau_cnm: int = 0,
        *,
        silent: bool = False,
    ) -> bool:
        label = proto.cmd_name(proto.ACT_SET_HIP_COMP)
        is_query = (kp_scale_pct, ff_scale_pct, coulomb_cnm, max_tau_cnm) == (0, 0, 0, 0)
        if not is_query and not self._require_disarmed(proto.ACT_SET_HIP_COMP, label):
            return False
        try:
            seq = self._next_seq()
            raw = proto.encode_hip_comp(
                seq,
                hip_idx,
                kp_scale_pct=kp_scale_pct,
                ff_scale_pct=ff_scale_pct,
                coulomb_cnm=coulomb_cnm,
                max_tau_cnm=max_tau_cnm,
            )
        except (TypeError, ValueError) as exc:
            return self._reject_local_ack(
                proto.ACT_SET_HIP_COMP, label, str(exc), status=proto.ACK_ERR_INVALID_ARG
            )
        return self._dispatch_raw(raw, seq, proto.ACT_SET_HIP_COMP, label, silent=silent)

    def send_wheel_tune_cfg(
        self,
        op: int,
        wheel_gain_pct: int = 0,
        dqw_obs_scale_pct: int = 0,
        fir_alpha_pct: int = 0,
        pitch_bias_cdeg: int = 0,
        *,
        silent: bool = False,
    ) -> bool:
        label = proto.cmd_name(proto.ACT_SET_WHEEL_TUNE_CFG)
        if op in (proto.WHEEL_TUNE_OP_RESET, proto.WHEEL_TUNE_OP_APPLY) and not self._require_disarmed(
            proto.ACT_SET_WHEEL_TUNE_CFG, label
        ):
            return False
        try:
            seq = self._next_seq()
            raw = proto.encode_set_wheel_tune_cfg(
                seq,
                op,
                wheel_gain_pct=wheel_gain_pct,
                dqw_obs_scale_pct=dqw_obs_scale_pct,
                fir_alpha_pct=fir_alpha_pct,
                pitch_bias_cdeg=pitch_bias_cdeg,
            )
        except (TypeError, ValueError) as exc:
            return self._reject_local_ack(
                proto.ACT_SET_WHEEL_TUNE_CFG, label, str(exc), status=proto.ACK_ERR_INVALID_ARG
            )
        return self._dispatch_raw(raw, seq, proto.ACT_SET_WHEEL_TUNE_CFG, label, silent=silent)

    def _clear_ack_waiters(self) -> None:
        waiters = list(self._ack_waiters.values())
        self._ack_waiters.clear()
        for fut in waiters:
            if not fut.done():
                fut.cancel()

    async def _send_and_wait_ack(
        self,
        raw: bytes,
        seq: int,
        cmd_id: int,
        label: str,
        timeout_s: float = 2.0,
    ) -> Optional[Dict[str, Any]]:
        if self.transport is None:
            return None
        loop = asyncio.get_running_loop()
        req_key = (seq & 0xFF, cmd_id & 0xFF)
        fut: asyncio.Future = loop.create_future()
        self._ack_waiters[req_key] = fut
        if not self._dispatch_raw(raw, seq, cmd_id, label):
            self._ack_waiters.pop(req_key, None)
            if not fut.done():
                fut.cancel()
            return None
        try:
            return await asyncio.wait_for(fut, timeout=timeout_s)
        except asyncio.TimeoutError:
            self._ack_waiters.pop(req_key, None)
            return None
        except asyncio.CancelledError:
            self._ack_waiters.pop(req_key, None)
            raise

    def send_ping_sensors(self, *, silent: bool = False) -> bool:
        label = proto.cmd_name(proto.ACT_PING_SENSORS)
        seq = self._next_seq()
        raw = proto.encode_ping_sensors(seq)
        return self._dispatch_raw(raw, seq, proto.ACT_PING_SENSORS, label, silent=silent)

    def send_hip_zero_custom(self, offsets_mrad: Sequence[int], *, silent: bool = False) -> bool:
        label = proto.cmd_name(proto.ACT_SET_HIP_ZERO_CUSTOM)
        if not self._require_disarmed(proto.ACT_SET_HIP_ZERO_CUSTOM, label):
            return False
        try:
            seq = self._next_seq()
            raw = proto.encode_hip_zero_custom(seq, offsets_mrad)
        except (TypeError, ValueError) as exc:
            return self._reject_local_ack(
                proto.ACT_SET_HIP_ZERO_CUSTOM, label, str(exc), status=proto.ACK_ERR_INVALID_ARG
            )
        return self._dispatch_raw(raw, seq, proto.ACT_SET_HIP_ZERO_CUSTOM, label, silent=silent)

    async def recover_hip_wrap(
        self,
        turns_by_hip: Dict[int, int],
        *,
        timeout_s: float = 2.0,
    ) -> Dict[str, Any]:
        """Execute safe disarmed 0x02 (read live offsets) -> 0x07 (shift target hip(s))."""
        def _finish(result: Dict[str, Any]) -> Dict[str, Any]:
            ev = self.cli.add_event(
                "SYS",
                f"0x02->0x07 髖零點跳圈修正: {result['message']}",
                level="INFO" if result.get("ok") else "WARN",
            )
            self._cli_batch.append(ev.to_dict())
            self.server.broadcast_json({"type": "hip_wrap_result", "data": result}, droppable=False)
            self._broadcast_status()
            return result

        if self._hip_wrap_busy:
            return _finish({"ok": False, "stage": "busy", "message": "已有進行中的 0x02→0x07 修正任務，請稍候"})
        if self.transport is None:
            return _finish({"ok": False, "stage": "offline", "message": "尚未連線目標設備，無法執行 0x02→0x07"})
        if self._is_live_armed_or_enabled() or (self.last_tlm is not None and self.last_tlm.rl_mode != 0):
            return _finish(
                {
                    "ok": False,
                    "stage": "armed",
                    "message": "僅允許在失能且 rl_mode=0 狀態執行 0x02→0x07 修正，請先急停鎖定",
                }
            )
        if not isinstance(turns_by_hip, dict) or not turns_by_hip:
            return _finish({"ok": False, "stage": "invalid_arg", "message": "未指定需要修正的髖關節與圈數"})
        clean_turns: Dict[int, int] = {}
        for k_raw, m_raw in turns_by_hip.items():
            if isinstance(k_raw, bool) or not isinstance(k_raw, int) or not (0 <= k_raw <= 3):
                return _finish({"ok": False, "stage": "invalid_arg", "message": f"無效的髖關節索引: {k_raw!r}"})
            if isinstance(m_raw, bool) or not isinstance(m_raw, int) or m_raw == 0 or abs(m_raw) > 4:
                return _finish({"ok": False, "stage": "invalid_arg", "message": f"無效的圈數修正值: {m_raw!r}"})
            clean_turns[k_raw] = m_raw

        self._hip_wrap_busy = True
        try:
            seq02 = self._next_seq()
            raw02 = proto.encode_ping_sensors(seq02)
            ack02 = await self._send_and_wait_ack(
                raw02, seq02, proto.ACT_PING_SENSORS, proto.cmd_name(proto.ACT_PING_SENSORS), timeout_s=timeout_s
            )
            if ack02 is None:
                return _finish({"ok": False, "stage": "0x02_timeout", "message": "等待 0x02 讀取四髖零點 ACK 逾時（未發送 0x07）"})
            if not ack02.get("ok"):
                return _finish(
                    {
                        "ok": False,
                        "stage": "0x02_rejected",
                        "message": f"0x02 讀取失敗: {ack02.get('status_message', '')}（未發送 0x07）",
                        "ack_02": ack02,
                    }
                )
            base_offsets = [int(v) for v in list(ack02.get("result_i16") or [])[:4]]
            if len(base_offsets) != 4:
                return _finish({"ok": False, "stage": "0x02_bad_payload", "message": "0x02 ACK 缺少四髖零點資料"})

            target_offsets = list(base_offsets)
            delta_offsets = [0, 0, 0, 0]
            for h_idx, remove_m in clean_turns.items():
                delta = proto.hip_wrap_delta_offset_mrad(h_idx, remove_m)
                delta_offsets[h_idx] = delta
                target_offsets[h_idx] = base_offsets[h_idx] + delta
                if not (-proto.HIP_ZERO_CUSTOM_LIMIT_MRAD <= target_offsets[h_idx] <= proto.HIP_ZERO_CUSTOM_LIMIT_MRAD):
                    self._reject_local_ack(
                        proto.ACT_SET_HIP_ZERO_CUSTOM,
                        proto.cmd_name(proto.ACT_SET_HIP_ZERO_CUSTOM),
                        f"{proto.HIP_COMP_CODES[h_idx]} 修正後零點 {target_offsets[h_idx]} mrad 超出 ±12500",
                        status=proto.ACK_ERR_INVALID_ARG,
                    )
                    return _finish(
                        {
                            "ok": False,
                            "stage": "out_of_range",
                            "message": f"{proto.HIP_COMP_CODES[h_idx]} 修正後零點 {target_offsets[h_idx]} mrad 超出 ±12500（未發送 0x07）",
                            "base_offsets_mrad": base_offsets,
                            "target_offsets_mrad": target_offsets,
                            "delta_offsets_mrad": delta_offsets,
                            "ack_02": ack02,
                        }
                    )

            if self._is_live_armed_or_enabled() or (self.last_tlm is not None and self.last_tlm.rl_mode != 0):
                return _finish(
                    {
                        "ok": False,
                        "stage": "armed",
                        "message": "寫入 0x07 前偵測到設備已解鎖或進入運行態，已中止",
                        "base_offsets_mrad": base_offsets,
                        "ack_02": ack02,
                    }
                )

            seq07 = self._next_seq()
            raw07 = proto.encode_hip_zero_custom(seq07, target_offsets)
            ack07 = await self._send_and_wait_ack(
                raw07,
                seq07,
                proto.ACT_SET_HIP_ZERO_CUSTOM,
                proto.cmd_name(proto.ACT_SET_HIP_ZERO_CUSTOM),
                timeout_s=timeout_s,
            )
            if ack07 is None:
                return _finish(
                    {
                        "ok": False,
                        "stage": "0x07_timeout",
                        "message": "等待 0x07 寫入四髖零點 ACK 逾時",
                        "base_offsets_mrad": base_offsets,
                        "target_offsets_mrad": target_offsets,
                        "delta_offsets_mrad": delta_offsets,
                        "ack_02": ack02,
                    }
                )
            parsed07 = ack07.get("hip_zero_custom") or {}
            if not ack07.get("ok"):
                return _finish(
                    {
                        "ok": False,
                        "stage": "0x07_rejected",
                        "message": f"0x07 寫入失敗: {ack07.get('status_message', '')} {ack07.get('detail_message', '')}".strip(),
                        "base_offsets_mrad": base_offsets,
                        "target_offsets_mrad": target_offsets,
                        "delta_offsets_mrad": delta_offsets,
                        "ack_02": ack02,
                        "ack_07": ack07,
                    }
                )
            applied = list(parsed07.get("offsets_mrad") or target_offsets)
            flash_label = str(parsed07.get("flash_label") or "legacy RAM-only")
            changes = ", ".join(
                f"{proto.HIP_COMP_CODES[h]} {base_offsets[h]:+d}→{applied[h]:+d} ({delta_offsets[h]:+d} mrad)"
                for h in sorted(clean_turns)
            )
            return _finish(
                {
                    "ok": True,
                    "stage": "done",
                    "message": f"{changes} | {flash_label}",
                    "base_offsets_mrad": base_offsets,
                    "target_offsets_mrad": target_offsets,
                    "applied_offsets_mrad": applied,
                    "delta_offsets_mrad": delta_offsets,
                    "flash_persisted": bool(parsed07.get("flash_persisted")),
                    "flash_error": bool(parsed07.get("flash_error")),
                    "flash_status": str(parsed07.get("flash_status") or "ram_only"),
                    "flash_label": flash_label,
                    "config_version": int(parsed07.get("config_version") or 0),
                    "ack_02": ack02,
                    "ack_07": ack07,
                }
            )
        finally:
            self._hip_wrap_busy = False

    def _current_stage0_context(self) -> Tuple[bool, int]:
        if self.last_safe_profile is not None:
            raw_idx = int(self.last_safe_profile.get("profile_idx", proto.PRIMARY_DEFAULT_PROFILE_IDX))  # type: ignore[arg-type]
            profile_idx = raw_idx if raw_idx == -1 or (0 <= raw_idx <= 5) else proto.PRIMARY_DEFAULT_PROFILE_IDX
        else:
            profile_idx = proto.PRIMARY_DEFAULT_PROFILE_IDX
        if self.last_precrouch is not None and self.last_precrouch.get("supported") is True and isinstance(
            self.last_precrouch.get("enabled"), bool
        ):
            stage0_active = bool(self.last_precrouch.get("enabled"))
        else:
            stage0_active = profile_idx != 1
        return (stage0_active, profile_idx)

    async def enter_teleop_mode(
        self,
        max_vx: Optional[float] = None,
        max_wz: Optional[float] = None,
        max_dz: Optional[float] = None,
        *,
        timeout_s: float = 2.0,
        start_feedback_retry_delay_s: float = proto.TELEOP_START_FEEDBACK_RETRY_DELAY_S,
    ) -> Dict[str, Any]:
        """1-tap unlimited DS5 teleop: validate -> clamp 0x0B -> 0x0C(1) (single 350ms fault=13 retry)."""
        def _finish(result: Dict[str, Any]) -> Dict[str, Any]:
            ev = self.cli.add_event(
                "SYS",
                f"一鍵進入遙控 [0x0B→0x0C]: {result['message']}",
                level="INFO" if result.get("ok") else "WARN",
            )
            self._cli_batch.append(ev.to_dict())
            self.server.broadcast_json({"type": "teleop_result", "data": result}, droppable=False)
            self._broadcast_status()
            return result

        if self._teleop_busy:
            return _finish({"ok": False, "stage": "busy", "retried": False, "message": "已有進行中的遙控切換流程，請稍候"})

        stage0_active, profile_idx = self._current_stage0_context()
        readiness = proto.evaluate_teleop_readiness(
            self.last_tlm,
            connected=bool(self.link_connected and self.transport is not None),
            fresh=not self.is_stale,
            stage0_active=stage0_active,
            profile_idx=profile_idx,
            live_profile=self.last_safe_profile,
            known_offsets_mrad=self.last_hip_offsets_mrad,
            ds5_battery_raw=(
                self._ds5_battery_raw_live
                if self._ds5_online_live
                else (self.last_tlm.ds5_battery if self.last_tlm is not None else 0)
            ),
        )
        if not readiness["ready"]:
            return _finish(
                {
                    "ok": False,
                    "stage": "not_ready",
                    "retried": False,
                    "message": " / ".join(readiness["blockers"]) or "尚未滿足遙控進入條件",
                    "readiness": readiness,
                }
            )

        try:
            vx_in = self.last_teleop_limits[0] if max_vx is None else max_vx
            wz_in = self.last_teleop_limits[1] if max_wz is None else max_wz
            dz_in = self.last_teleop_limits[2] if max_dz is None else max_dz
            clamped = proto.clamp_teleop_limits(vx_in, wz_in, dz_in)
        except ValueError as exc:
            return _finish({"ok": False, "stage": "invalid_arg", "retried": False, "message": str(exc), "readiness": readiness})

        start_estop_gen = self._estop_generation
        start_conn_gen = self._conn_generation
        self._teleop_busy = True
        retried = False
        try:
            seq0b = self._next_seq()
            raw0b, clamped = proto.encode_set_teleop_limits(seq0b, clamped[0], clamped[1], clamped[2])
            ack0b = await self._send_and_wait_ack(
                raw0b,
                seq0b,
                proto.ACT_SET_TELEOP_LIMITS,
                proto.cmd_name(proto.ACT_SET_TELEOP_LIMITS),
                timeout_s=timeout_s,
            )
            if ack0b is None:
                return _finish({"ok": False, "stage": "0x0B_timeout", "retried": False, "message": "等待 0x0B 遙控限幅 ACK 逾時（未發送 0x0C）", "readiness": readiness})
            if not ack0b.get("ok"):
                return _finish(
                    {
                        "ok": False,
                        "stage": "0x0B_rejected",
                        "retried": False,
                        "message": f"0x0B 設定失敗: {ack0b.get('status_message', '')}（未發送 0x0C）",
                        "readiness": readiness,
                        "ack_0b": ack0b,
                    }
                )
            self.last_teleop_limits = clamped

            seq0c = self._next_seq()
            raw0c = proto.encode_app_command(seq0c, proto.ACT_ARM_TELEOP, 1, (0, 0, 0, 0), (0.0, 0.0, 0.0))
            ack0c = await self._send_and_wait_ack(
                raw0c,
                seq0c,
                proto.ACT_ARM_TELEOP,
                proto.cmd_name(proto.ACT_ARM_TELEOP),
                timeout_s=timeout_s,
            )
            if ack0c is not None and proto.is_teleop_start_feedback_retryable(ack0c):
                ev_r = self.cli.add_event(
                    "SYS",
                    f"0x0C(1) 遇到 StartWindow 重填 (fault=13)，{round(start_feedback_retry_delay_s * 1000)} ms 後自動重試一次",
                    level="WARN",
                )
                self._cli_batch.append(ev_r.to_dict())
                await asyncio.sleep(max(0.0, float(start_feedback_retry_delay_s)))
                if (
                    self._stopping
                    or self.transport is None
                    or self._conn_generation != start_conn_gen
                    or self._estop_generation != start_estop_gen
                ):
                    return _finish(
                        {
                            "ok": False,
                            "stage": "0x0C_retry_aborted",
                            "retried": False,
                            "message": "等待重試期間連線中斷或觸發急停，已中止重試 0x0C(1)",
                            "limits": list(clamped),
                            "readiness": readiness,
                            "ack_0b": ack0b,
                            "ack_0c": ack0c,
                        }
                    )
                retried = True
                seq0c = self._next_seq()
                raw0c = proto.encode_app_command(seq0c, proto.ACT_ARM_TELEOP, 1, (0, 0, 0, 0), (0.0, 0.0, 0.0))
                ack0c = await self._send_and_wait_ack(
                    raw0c,
                    seq0c,
                    proto.ACT_ARM_TELEOP,
                    proto.cmd_name(proto.ACT_ARM_TELEOP),
                    timeout_s=timeout_s,
                )

            if ack0c is None:
                return _finish(
                    {
                        "ok": False,
                        "stage": "0x0C_timeout",
                        "retried": retried,
                        "message": "0x0B 已套用，但等待 0x0C 解鎖 ACK 逾時",
                        "limits": list(clamped),
                        "readiness": readiness,
                        "ack_0b": ack0b,
                    }
                )
            res_i16 = list(ack0c.get("result_i16") or [])
            armed_confirmed = bool(ack0c.get("ok")) and (not res_i16 or int(res_i16[0]) == 1)
            if not armed_confirmed:
                return _finish(
                    {
                        "ok": False,
                        "stage": "0x0C_rejected",
                        "retried": retried,
                        "message": f"0x0C 解鎖失敗: {ack0c.get('status_message', '')} {ack0c.get('detail_message', '')}".strip(),
                        "limits": list(clamped),
                        "readiness": readiness,
                        "ack_0b": ack0b,
                        "ack_0c": ack0c,
                    }
                )
            if bool(readiness.get("ds5_online")):
                self._ds5_bt_dropped_alert = False
                self._ds5_bt_dropped_detail = ""
            ds5_suffix = f" · {readiness['ds5_warning_message']}" if readiness["ds5_warning"] else ""
            retry_suffix = " (StartWindow 350ms 自動重試成功)" if retried else ""
            msg = (
                f"限幅 vx≤{clamped[0]:.2f} / wz≤{clamped[1]:.2f} / dz≤{clamped[2]:.2f} 已套用，"
                f"已進入無線遙控待命 (0x0C=1){retry_suffix}{ds5_suffix}"
            )
            return _finish(
                {
                    "ok": True,
                    "stage": "armed",
                    "retried": retried,
                    "limits": list(clamped),
                    "ds5_warning": bool(readiness["ds5_warning"]),
                    "ds5_warning_message": str(readiness["ds5_warning_message"]),
                    "banner_text": proto.TELEOP_BANNER_STANDBY_MSG,
                    "message": msg,
                    "readiness": readiness,
                    "ack_0b": ack0b,
                    "ack_0c": ack0c,
                }
            )
        finally:
            self._teleop_busy = False

    async def exit_teleop_mode(self, *, timeout_s: float = 2.0) -> Dict[str, Any]:
        """Exit unlimited DS5 teleop & clear floor_estop_ latch via 0x0C arg_u8=0."""
        def _finish(result: Dict[str, Any]) -> Dict[str, Any]:
            ev = self.cli.add_event(
                "SYS",
                f"退出遙控/解除急停 [0x0C=0]: {result['message']}",
                level="INFO" if result.get("ok") else "WARN",
            )
            self._cli_batch.append(ev.to_dict())
            self.server.broadcast_json({"type": "teleop_result", "data": result}, droppable=False)
            self._broadcast_status()
            return result

        if self.transport is None:
            return _finish({"ok": False, "stage": "offline", "message": "尚未連線目標設備"})
        seq0c = self._next_seq()
        self._pending_disarm_seqs.add(seq0c & 0xFF)
        raw0c = proto.encode_app_command(seq0c, proto.ACT_ARM_TELEOP, 0, (0, 0, 0, 0), (0.0, 0.0, 0.0))
        ack0c = await self._send_and_wait_ack(
            raw0c,
            seq0c,
            proto.ACT_ARM_TELEOP,
            proto.cmd_name(proto.ACT_ARM_TELEOP),
            timeout_s=timeout_s,
        )
        if ack0c is None:
            self._pending_disarm_seqs.discard(seq0c & 0xFF)
            return _finish({"ok": False, "stage": "0x0C_timeout", "message": "等待 0x0C=0 退出/解除急停 ACK 逾時"})
        if not ack0c.get("ok"):
            return _finish({"ok": False, "stage": "0x0C_rejected", "message": f"退出/解除急停失敗: {ack0c.get('status_message', '')}", "ack_0c": ack0c})
        self.estop_latched_hint = False
        return _finish({"ok": True, "stage": "disarmed", "message": "已退出遙控模式並清除急停鎖存 (0x0C=0)", "ack_0c": ack0c})

    def send_pico_get_version(self, *, silent: bool = False) -> bool:
        label = proto.cmd_name(proto.ACT_PICO_GET_VERSION)
        seq = self._next_seq()
        raw = proto.encode_pico_get_version(seq)
        return self._dispatch_raw(raw, seq, proto.ACT_PICO_GET_VERSION, label, silent=silent)

    def _schedule_auto_sync(self, *, silent: bool = True) -> None:
        if self._stopping:
            return
        if self._sync_task is not None and not self._sync_task.done():
            return
        if silent:
            self._sync_triggered_for_conn = True
        try:
            loop = asyncio.get_running_loop()
        except RuntimeError:
            return
        self._sync_task = loop.create_task(self._run_auto_sync_probe(silent=silent))

    async def _run_auto_sync_probe(self, *, silent: bool = True) -> None:
        try:
            if silent and self._auto_sync_delay_s > 0.0:
                await asyncio.sleep(self._auto_sync_delay_s)
            if self._stopping or self.transport is None:
                return
            steps = (
                lambda: self.send_pico_get_version(silent=silent),
                lambda: self.send_safe_profile(proto.SAFE_PROFILE_QUERY, silent=silent),
                lambda: self.send_precrouch_cfg(proto.PRECROUCH_OP_QUERY, silent=silent),
                lambda: self.send_hip_comp(0, silent=silent),
                lambda: self.send_hip_comp(1, silent=silent),
                lambda: self.send_hip_comp(2, silent=silent),
                lambda: self.send_hip_comp(3, silent=silent),
                lambda: self.send_wheel_tune_cfg(proto.WHEEL_TUNE_OP_QUERY, silent=silent),
            )
            for idx, fn in enumerate(steps):
                if self._stopping or self.transport is None:
                    return
                fn()
                if idx + 1 < len(steps) and self._auto_sync_pace_s > 0.0:
                    await asyncio.sleep(self._auto_sync_pace_s)
        except asyncio.CancelledError:
            pass

    def _resolve_p2_guide_path(self) -> Optional[Path]:
        candidates: List[Path] = []
        if self.assets_dir is not None:
            candidates.append(self.assets_dir / "p2_guide.json")
        candidates.append(self.web_dir.parent / "assets" / "chassis" / "p2_guide.json")
        for cand in candidates:
            if cand.is_file():
                return cand
        return None

    async def _route_http_with_guide(self, req: HttpRequest) -> HttpResponse:
        if req.path == "/assets/chassis/p2_guide.json" and req.method in ("GET", "HEAD"):
            guide_path = self._resolve_p2_guide_path()
            if guide_path is None:
                expected = str(
                    (self.assets_dir / "p2_guide.json")
                    if self.assets_dir is not None
                    else (self.web_dir.parent / "assets" / "chassis" / "p2_guide.json")
                )
                return HttpResponse(
                    status=404,
                    reason="Not Found",
                    content_type="application/json; charset=utf-8",
                    body=json.dumps(
                        {
                            "ok": False,
                            "error": "p2_guide.json not found",
                            "expected_path": expected,
                        },
                        ensure_ascii=False,
                    ).encode("utf-8"),
                    headers={"Cache-Control": "no-store, max-age=0"},
                )
            return HttpResponse(
                status=200,
                reason="OK",
                content_type="application/json; charset=utf-8",
                file_path=guide_path,
                headers={
                    "Cache-Control": "no-store, max-age=0",
                    "X-Content-Type-Options": "nosniff",
                },
            )
        return await self._orig_route_http(req)

    def send_stand_preflight(self, nonce: Optional[int] = None) -> bool:
        now = time.monotonic()
        if self._pending_preflight is not None and (now - self._pending_preflight["sent_mono"]) >= 0.5:
            self._pending_preflight = None
        if self._pending_preflight is not None:
            return self._reject_local_ack(
                proto.ACT_STAND_PREFLIGHT,
                proto.cmd_name(proto.ACT_STAND_PREFLIGHT),
                "已有進行中的 0x17 只讀預檢請求，請稍候",
            )
        if self._last_preflight_sent_mono > 0.0 and (now - self._last_preflight_sent_mono) < 0.2:
            return self._reject_local_ack(
                proto.ACT_STAND_PREFLIGHT,
                proto.cmd_name(proto.ACT_STAND_PREFLIGHT),
                "0x17 預檢請求間隔須 ≥ 200 ms",
            )
        if nonce is None:
            nonce = secrets.randbelow(0xFFFFFFFF) + 1
            while nonce in self._used_preflight_nonces:
                nonce = secrets.randbelow(0xFFFFFFFF) + 1
        elif isinstance(nonce, bool) or not isinstance(nonce, int) or not (1 <= nonce <= 0xFFFFFFFF):
            return self._reject_local_ack(
                proto.ACT_STAND_PREFLIGHT,
                proto.cmd_name(proto.ACT_STAND_PREFLIGHT),
                f"無效 nonce: {nonce!r}",
                status=proto.ACK_ERR_INVALID_ARG,
            )
        elif nonce in self._used_preflight_nonces:
            return self._reject_local_ack(
                proto.ACT_STAND_PREFLIGHT,
                proto.cmd_name(proto.ACT_STAND_PREFLIGHT),
                f"nonce 不可重複使用: 0x{nonce:08X}",
                status=proto.ACK_ERR_INVALID_ARG,
            )
        seq = self._next_seq()
        raw = proto.encode_stand_preflight(seq, nonce)
        ok = self._dispatch_raw(raw, seq, proto.ACT_STAND_PREFLIGHT, proto.cmd_name(proto.ACT_STAND_PREFLIGHT))
        if ok:
            self._used_preflight_nonces.add(nonce)
            if len(self._used_preflight_nonces) > 2048:
                self._used_preflight_nonces.clear()
                self._used_preflight_nonces.add(nonce)
            self._last_preflight_sent_mono = now
            self._pending_preflight = {"seq": seq & 0xFF, "nonce": nonce, "sent_mono": now}
        return ok

    def send_app_command(
        self,
        cmd_id: int,
        arg_u8: int = 0,
        arg_i16: Tuple[int, int, int, int] = (0, 0, 0, 0),
        arg_f32: Tuple[float, float, float] = (0.0, 0.0, 0.0),
    ) -> bool:
        if cmd_id in proto.DEPRECATED_ACT_IDS:
            ev = self.cli.add_event(
                "SYS", f"已拒絕對廢棄校準指令 0x{cmd_id:02X} 的上行調用", level="WARN"
            )
            self._cli_batch.append(ev.to_dict())
            return False
        if cmd_id in proto.RETIRED_ACT_IDS:
            return self._reject_local_ack(
                cmd_id,
                proto.cmd_name(cmd_id),
                "0x12 已退役：STM32H723xG_flash.ld 無 HZC1 Flash 分區，請改用 0x14 實測/垂直歸零",
                status=proto.ACK_ERR_UNSUPPORTED,
            )
        if cmd_id == proto.ACT_PING_SENSORS:
            if arg_u8 != 0 or tuple(arg_i16) != (0, 0, 0, 0) or tuple(float(v) for v in arg_f32) != (0.0, 0.0, 0.0):
                return self._reject_local_ack(
                    cmd_id,
                    proto.cmd_name(cmd_id),
                    "0x02 所有參數欄位 [5..25] 必須全部為 0x00",
                    status=proto.ACK_ERR_INVALID_ARG,
                )
            return self.send_ping_sensors()
        if cmd_id == proto.ACT_SET_HIP_ZERO_CUSTOM:
            if arg_u8 != 0 or tuple(float(v) for v in arg_f32) != (0.0, 0.0, 0.0):
                return self._reject_local_ack(
                    cmd_id,
                    proto.cmd_name(cmd_id),
                    "0x07 arg_u8 與 arg_f32[0..2] 必須全部為 0x00",
                    status=proto.ACK_ERR_INVALID_ARG,
                )
            return self.send_hip_zero_custom(arg_i16)
        if cmd_id == proto.ACT_SET_SAFE_PROFILE:
            if tuple(arg_i16) != (0, 0, 0, 0) or tuple(float(v) for v in arg_f32) != (0.0, 0.0, 0.0):
                return self._reject_local_ack(
                    cmd_id,
                    proto.cmd_name(cmd_id),
                    "0x18 保留欄位 [6..25] 必須全部為 0x00",
                    status=proto.ACK_ERR_INVALID_ARG,
                )
            return self.send_safe_profile(arg_u8)
        if cmd_id == proto.ACT_SET_BUZZER_CFG:
            if tuple(arg_i16[1:]) != (0, 0, 0) or tuple(float(v) for v in arg_f32) != (0.0, 0.0, 0.0):
                return self._reject_local_ack(
                    cmd_id,
                    proto.cmd_name(cmd_id),
                    "0x19 保留欄位必須全部為 0x00",
                    status=proto.ACK_ERR_INVALID_ARG,
                )
            return self.send_buzzer_cfg(arg_u8, arg_i16[0])
        if cmd_id == proto.ACT_SET_PRECROUCH_CFG:
            if tuple(float(v) for v in arg_f32) != (0.0, 0.0, 0.0):
                return self._reject_local_ack(
                    cmd_id,
                    proto.cmd_name(cmd_id),
                    "0x1A arg_f32[0..2] 保留欄位必須全部為 0x00",
                    status=proto.ACK_ERR_INVALID_ARG,
                )
            return self.send_precrouch_cfg(
                arg_u8,
                ramp_ms=arg_i16[0],
                max_tau_cnm=arg_i16[1],
                ff_scale_pct=arg_i16[2],
                timeout_ms=arg_i16[3],
            )
        if cmd_id == proto.ACT_SET_WHEEL_TUNE_CFG:
            if tuple(float(v) for v in arg_f32) != (0.0, 0.0, 0.0):
                return self._reject_local_ack(
                    cmd_id,
                    proto.cmd_name(cmd_id),
                    "0x1B arg_f32[0..2] 保留欄位必須全部為 0x00",
                    status=proto.ACK_ERR_INVALID_ARG,
                )
            return self.send_wheel_tune_cfg(
                arg_u8,
                wheel_gain_pct=arg_i16[0],
                dqw_obs_scale_pct=arg_i16[1],
                fir_alpha_pct=arg_i16[2],
                pitch_bias_cdeg=arg_i16[3],
            )
        if cmd_id == proto.ACT_SET_HIP_COMP:
            if tuple(float(v) for v in arg_f32) != (0.0, 0.0, 0.0):
                return self._reject_local_ack(
                    cmd_id,
                    proto.cmd_name(cmd_id),
                    "0x1F arg_f32[0..2] 保留欄位必須全部為 0x00",
                    status=proto.ACK_ERR_INVALID_ARG,
                )
            return self.send_hip_comp(
                arg_u8,
                kp_scale_pct=arg_i16[0],
                ff_scale_pct=arg_i16[1],
                coulomb_cnm=arg_i16[2],
                max_tau_cnm=arg_i16[3],
            )
        if cmd_id == proto.ACT_PICO_GET_VERSION:
            if arg_u8 != 0 or tuple(arg_i16) != (0, 0, 0, 0) or tuple(float(v) for v in arg_f32) != (0.0, 0.0, 0.0):
                return self._reject_local_ack(
                    cmd_id,
                    proto.cmd_name(cmd_id),
                    "0x25 所有參數欄位 [5..25] 必須全部為 0x00",
                    status=proto.ACK_ERR_INVALID_ARG,
                )
            return self.send_pico_get_version()
        if cmd_id == proto.ACT_SET_TELEOP_LIMITS:
            try:
                clamped = proto.clamp_teleop_limits(arg_f32[0], arg_f32[1], arg_f32[2])
            except ValueError as exc:
                return self._reject_local_ack(
                    cmd_id,
                    proto.cmd_name(cmd_id),
                    str(exc),
                    status=proto.ACK_ERR_INVALID_ARG,
                )
            self.last_teleop_limits = clamped
            seq = self._next_seq()
            raw = proto.encode_app_command(seq, cmd_id, 0, (0, 0, 0, 0), clamped)
            return self._dispatch_raw(raw, seq, cmd_id, proto.cmd_name(cmd_id))
        if cmd_id == proto.ACT_CLEAR_HIP_ERROR:
            label = proto.cmd_name(cmd_id)
            if not self._require_disarmed(cmd_id, label):
                return False
            safe_ok, safe_msg, safe_status = self._check_clear_hip_safety(arg_u8)
            if not safe_ok:
                return self._reject_local_ack(cmd_id, label, safe_msg, status=safe_status)
        elif cmd_id == proto.ACT_SET_IDLE_HIP_POLL:
            if not self._require_disarmed(cmd_id, proto.cmd_name(cmd_id)):
                return False
        elif cmd_id == proto.ACT_ZERO_HIPS_MEASURED and (arg_u8 in (1, 3)):
            if not self._require_disarmed(cmd_id, proto.cmd_name(cmd_id)):
                return False
        seq = self._next_seq()
        if cmd_id == proto.ACT_EMERGENCY_STOP:
            was_latched = self.estop_latched_hint
            self.estop_latched_hint = True
            self._estop_generation += 1
            if not was_latched:
                self._broadcast_status()
        elif cmd_id == proto.ACT_ARM_TELEOP and arg_u8 == 0:
            self._pending_disarm_seqs.add(seq & 0xFF)
        raw = proto.encode_app_command(seq, cmd_id, arg_u8, arg_i16, arg_f32)
        return self._dispatch_raw(raw, seq, cmd_id, proto.cmd_name(cmd_id))

    async def trigger_estop(self) -> None:
        """Dispatches 3 high-priority E-STOP frames spaced by 15 ms."""
        for idx in range(3):
            self.send_app_command(proto.ACT_EMERGENCY_STOP)
            if idx < 2:
                await asyncio.sleep(0.015)

    def push_keymap(self, profile_dict: Dict[str, Any], persist: bool = True) -> bool:
        try:
            profile = km.GamepadProfile.from_dict(profile_dict)
        except ValueError as exc:
            ev = self.cli.add_event("SYS", f"鍵位格式錯誤: {exc}", level="FAULT")
            self._cli_batch.append(ev.to_dict())
            return False
        errors = [c for c in profile.detect_conflicts() if c.severity == "ERROR"]
        if errors:
            ev = self.cli.add_event("SYS", f"鍵位安全衝突已攔截: {errors[0].message}", level="FAULT")
            self._cli_batch.append(ev.to_dict())
            return False
        from dataclasses import replace

        to_send = replace(profile, persist_to_flash=bool(persist))
        seq = self._next_seq()
        raw = to_send.to_wire_frame(seq)
        return self._dispatch_raw(raw, seq, proto.ACT_PICO_GET_KEYMAP, f"下發鍵位 ({to_send.name})")

    def status_dict(self) -> Dict[str, Any]:
        return {
            "version": VERSION,
            "protocol": PROTOCOL_TAG,
            "bind_host": self.bind_host,
            "http_port": self.http_port,
            "link_mode": self.link_mode,
            "link_connected": self.link_connected,
            "link_message": self.link_message,
            "is_stale": self.is_stale,
            "telemetry_hz": self.telemetry_hz,
            "rx_tlm_count": self.rx_tlm_count,
            "rx_ext_count": self.rx_ext_count,
            "has_ext": self.has_ext_stream,
            "last_standup_mode": self.last_standup_mode,
            "last_safe_profile": self.last_safe_profile,
            "last_buzzer": self.last_buzzer,
            "last_precrouch": self.last_precrouch,
            "last_hip_comp": {str(k): v for k, v in sorted(self.last_hip_comp.items())},
            "last_wheel_tune": self.last_wheel_tune,
            "last_hip_offsets_mrad": list(self.last_hip_offsets_mrad) if self.last_hip_offsets_mrad is not None else None,
            "last_hip_zero_ack": self.last_hip_zero_ack,
            "last_teleop_limits": list(self.last_teleop_limits),
            "estop_latched_hint": self.estop_latched_hint,
            **self._ds5_status_fields(),
            "primary_default_profile_idx": proto.PRIMARY_DEFAULT_PROFILE_IDX,
            "teleop_specs": {
                "defaults": {
                    "max_vx": proto.TELEOP_DEFAULT_VX_MPS,
                    "max_wz": proto.TELEOP_DEFAULT_WZ_RAD_S,
                    "max_dz": proto.TELEOP_DEFAULT_DZ_M,
                },
                "hard_caps": {
                    "max_vx": proto.TELEOP_HARD_CAP_VX_MPS,
                    "max_wz": proto.TELEOP_HARD_CAP_WZ_RAD_S,
                    "max_dz": proto.TELEOP_HARD_CAP_DZ_M,
                },
                "gyro_max_rad_s": proto.TELEOP_STATIONARY_GYRO_MAX_RAD_S,
                "ds5_warning_msg": proto.TELEOP_DS5_WARNING_MSG,
                "banner_standby": proto.TELEOP_BANNER_STANDBY_MSG,
                "banner_active": proto.TELEOP_BANNER_ACTIVE_MSG,
            },
            "pico_version": self.last_pico_version,
            "tx_cmd_count": self.tx_cmd_count,
            "crc_errors": self.parser.crc_errors,
            "valid_frames": self.parser.valid_frames,
            "pico_host": self.pico_host,
            "pico_port": self.pico_port,
            "serial_port": self.serial_port,
            "baudrate": self.baudrate,
            "pyserial_available": is_pyserial_available(),
            "ws_clients": self.server.client_count,
            "cli_stats": {
                "chunks": self.cli.total_chunks,
                "lines": self.cli.total_lines,
                "bytes": self.cli.total_bytes,
                "seq_gaps": self.cli.seq_gaps,
                "buses": self.cli.snapshot_buses(),
                "rl_dump": self.cli.snapshot_rl_dump(),
            },
            "recorder": self.recorder.state_dict(),
            "bridges": {
                "tcp_cli": self.tcp_cli_bridge.status_dict(),
                "pty": self.pty_bridge.status_dict(),
                "vofa": self.vofa_bridge.status_dict(),
                "plotjuggler": self.pj_bridge.status_dict(),
            },
            "wpm_pro": self.wpm_poller.status_dict(),
        }

    def _on_wpm_update(self, snapshot: Dict[str, Any]) -> None:
        self.recorder.update_wpm(snapshot.get("sample"), snapshot.get("sag_pct"))
        self.server.broadcast_json({"type": "wpm", "data": snapshot}, droppable=True)

    def _broadcast_status(self) -> None:
        self.server.broadcast_json({"type": "status", "data": self.status_dict()}, droppable=False)

    async def _cli_batch_loop(self) -> None:
        try:
            while not self._stopping:
                await asyncio.sleep(0.05)
                if self._cli_batch:
                    batch = self._cli_batch[:80]
                    del self._cli_batch[:80]
                    self.server.broadcast_json(
                        {
                            "type": "cli",
                            "events": batch,
                            "buses": self.cli.snapshot_buses(),
                            "rl_dump": self.cli.snapshot_rl_dump(),
                            "stats": {
                                "chunks": self.cli.total_chunks,
                                "lines": self.cli.total_lines,
                                "bytes": self.cli.total_bytes,
                                "seq_gaps": self.cli.seq_gaps,
                            },
                        },
                        droppable=False,
                    )
        except asyncio.CancelledError:
            pass

    async def _maintenance_loop(self) -> None:
        tick = 0
        try:
            while not self._stopping:
                await asyncio.sleep(0.25)
                tick += 1
                now = time.monotonic()
                stale_now = (
                    self.link_connected
                    and self._last_tlm_rx_mono is not None
                    and (now - self._last_tlm_rx_mono) > 0.5
                )
                if stale_now and not self.is_stale:
                    ev = self.cli.add_event("LINK", "遙測接收逾時 (>500 ms)", level="WARN")
                    self._cli_batch.append(ev.to_dict())
                self.is_stale = stale_now
                self.link_diag.check_gap(self.link_connected)

                if tick % 4 == 0:
                    self.telemetry_hz = self._rx_hz_window
                    self._rx_hz_window = 0
                    self.recorder.flush_and_update_rates()
                    self._broadcast_status()
                if tick % 20 == 0:
                    self.link_diag.flush_summary(
                        self.link_mode, self.telemetry_hz, self.parser.crc_errors
                    )
        except asyncio.CancelledError:
            pass

    async def _on_ws_connect(self, client: WebSocketClient) -> None:
        init_payload = {
            "type": "init",
            "status": self.status_dict(),
            "tlm": self.last_tlm.to_dict() if self.last_tlm else None,
            "ext": self.last_ext.to_dict() if self.last_ext else None,
            "left_leg": self.last_left_pose.to_dict() if self.last_left_pose else None,
            "right_leg": self.last_right_pose.to_dict() if self.last_right_pose else None,
            "bridge": self.last_bridge.to_dict() if self.last_bridge else None,
            "ack": self.last_ack,
            "keymap": self.active_keymap.to_dict(),
            "presets": [p.to_dict() for p in self.presets],
            "standup_modes": [
                {"id": mid, "code": code, "label": lbl, "desc": desc}
                for mid, code, lbl, desc in proto.STANDUP_MODES
            ],
            "ground_profiles": list(proto.GROUND_PROFILES),
            "screening_thresholds": dict(proto.SCREENING_THRESHOLDS),
            "rl_dump": self.cli.snapshot_rl_dump(),
            "v63_specs": {
                "obs_dim": proto.OBS_DIM_V63,
                "obs_stack": proto.OBS_STACK_V63,
                "obs_step_dim": proto.OBS_STEP_DIM_V63,
                "hip_q_limit_rad": proto.HIP_Q_LIMIT_RAD,
                "pair_diff_min_rad": proto.HIP_PAIR_DIFF_MIN_RAD,
                "pair_diff_max_rad": proto.HIP_PAIR_DIFF_MAX_RAD,
                "hip_torque_limit_nm": proto.HIP_TORQUE_LIMIT_NM,
                "wheel_torque_limit_nm": proto.WHEEL_TORQUE_LIMIT_NM,
                "firmware_sync_tag": proto.FIRMWARE_SYNC_TAG,
                "bus_fdcan1_summary": proto.BUS_FDCAN1_SUMMARY,
                "bus_fdcan2_summary": proto.BUS_FDCAN2_SUMMARY,
                "p2_guide_available": self._resolve_p2_guide_path() is not None,
            },
            "last_preflight": self.last_preflight,
            "last_safe_profile": self.last_safe_profile,
            "last_buzzer": self.last_buzzer,
            "last_precrouch": self.last_precrouch,
            "last_hip_comp": {str(k): v for k, v in sorted(self.last_hip_comp.items())},
            "last_wheel_tune": self.last_wheel_tune,
            "last_hip_offsets_mrad": list(self.last_hip_offsets_mrad) if self.last_hip_offsets_mrad is not None else None,
            "last_hip_zero_ack": self.last_hip_zero_ack,
            "last_teleop_limits": list(self.last_teleop_limits),
            "estop_latched_hint": self.estop_latched_hint,
            **self._ds5_status_fields(),
            "primary_default_profile_idx": proto.PRIMARY_DEFAULT_PROFILE_IDX,
            "stage0_specs": {
                "default_enabled_profiles": sorted(proto.STAGE0_DEFAULT_ENABLED_PROFILES),
                "hip_q_limit_rad": proto.STAGE0_HIP_Q_LIMIT_RAD,
                "pair_diff_min_rad": proto.STAGE0_PAIR_DIFF_MIN_RAD,
                "pair_diff_max_rad": proto.STAGE0_PAIR_DIFF_MAX_RAD,
                "min_up_z": proto.STAGE0_MIN_UP_Z,
                "max_tilt_deg": proto.STAGE0_MAX_TILT_DEG,
                "strict_hip_q_limit_rad": proto.HIP_Q_LIMIT_RAD,
                "strict_pair_diff_min_rad": proto.HIP_PAIR_DIFF_MIN_RAD,
                "strict_pair_diff_max_rad": proto.HIP_PAIR_DIFF_MAX_RAD,
                "strict_min_up_z": proto.STRICT_RL_MIN_UP_Z,
                "strict_max_tilt_deg": proto.STRICT_RL_MAX_TILT_DEG,
                "crouch_fold_min_rad": proto.CROUCH_FOLD_MIN_RAD,
                "crouch_fold_max_rad": proto.CROUCH_FOLD_MAX_RAD,
                "crouch_swing_min_rad": proto.CROUCH_SWING_MIN_RAD,
                "crouch_swing_max_rad": proto.CROUCH_SWING_MAX_RAD,
                "crouch_asym_max_rad": proto.CROUCH_ASYM_MAX_RAD,
                "launch_duration_presets_s": list(proto.LAUNCH_DURATION_PRESETS_S),
                "battery_recommended_min_v": proto.BATTERY_RECOMMENDED_MIN_V,
                "defaults": {
                    "ramp_ms": proto.PRECROUCH_RAMP_MS_DEFAULT,
                    "max_tau_cnm": proto.PRECROUCH_MAX_TAU_CNM_DEFAULT,
                    "ff_scale_pct": proto.PRECROUCH_FF_SCALE_PCT_DEFAULT,
                    "timeout_ms": proto.PRECROUCH_TIMEOUT_MS_DEFAULT,
                },
                "bounds": {
                    "ramp_ms": [proto.PRECROUCH_RAMP_MS_MIN, proto.PRECROUCH_RAMP_MS_MAX],
                    "max_tau_cnm": [proto.PRECROUCH_MAX_TAU_CNM_MIN, proto.PRECROUCH_MAX_TAU_CNM_MAX],
                    "ff_scale_pct": [proto.PRECROUCH_FF_SCALE_PCT_MIN, proto.PRECROUCH_FF_SCALE_PCT_MAX],
                    "timeout_ms": [proto.PRECROUCH_TIMEOUT_MS_MIN, proto.PRECROUCH_TIMEOUT_MS_MAX],
                },
                "unsupported_fallback_msg": proto.PRECROUCH_UNSUPPORTED_FALLBACK_MSG,
            },
            "teleop_specs": {
                "defaults": {
                    "max_vx": proto.TELEOP_DEFAULT_VX_MPS,
                    "max_wz": proto.TELEOP_DEFAULT_WZ_RAD_S,
                    "max_dz": proto.TELEOP_DEFAULT_DZ_M,
                },
                "hard_caps": {
                    "max_vx": proto.TELEOP_HARD_CAP_VX_MPS,
                    "max_wz": proto.TELEOP_HARD_CAP_WZ_RAD_S,
                    "max_dz": proto.TELEOP_HARD_CAP_DZ_M,
                },
                "gyro_max_rad_s": proto.TELEOP_STATIONARY_GYRO_MAX_RAD_S,
                "ds5_warning_msg": proto.TELEOP_DS5_WARNING_MSG,
                "banner_standby": proto.TELEOP_BANNER_STANDBY_MSG,
                "banner_active": proto.TELEOP_BANNER_ACTIVE_MSG,
            },
            "pico_version": self.last_pico_version,
            "wpm_pro": self.wpm_poller.status_dict(),
            "cli_events": self.cli.recent_events(250),
            "cli_buses": self.cli.snapshot_buses(),
            "serial_ports": list_serial_ports(),
            "vofa_presets": {k: list(v) for k, v in VOFA_PRESETS.items()},
        }
        client.send_text(json.dumps(init_payload, ensure_ascii=False, separators=(",", ":")))

    async def _on_ws_disconnect(self, client: WebSocketClient) -> None:
        pass

    async def _on_ws_message(self, client: WebSocketClient, text: str) -> None:
        try:
            msg = json.loads(text)
        except json.JSONDecodeError:
            return
        if not isinstance(msg, dict):
            return
        mtype = msg.get("type")

        if mtype == "ping":
            client.send_text(json.dumps({"type": "pong", "ts": msg.get("ts")}))
            return
        if mtype == "estop":
            asyncio.create_task(self.trigger_estop())
            return
        if mtype == "connect":
            await self.connect(
                str(msg.get("mode", "udp")),
                host=msg.get("host"),
                port=msg.get("port"),
                serial_port=msg.get("serial_port"),
                baud=msg.get("baud"),
            )
            return
        if mtype == "disconnect":
            await self.disconnect()
            return
        if mtype == "refresh_serial":
            client.send_text(
                json.dumps(
                    {
                        "type": "serial_ports",
                        "pyserial": is_pyserial_available(),
                        "ports": list_serial_ports(),
                    },
                    ensure_ascii=False,
                )
            )
            return
        if mtype == "cmd":
            cmd_id = int(msg.get("cmd_id", 0))
            arg_u8 = int(msg.get("arg_u8", 0))
            i16 = list(msg.get("arg_i16") or [])
            f32 = list(msg.get("arg_f32") or [])
            arg_i16 = tuple(int(i16[k]) if k < len(i16) else 0 for k in range(4))
            arg_f32 = tuple(float(f32[k]) if k < len(f32) else 0.0 for k in range(3))
            self.send_app_command(cmd_id, arg_u8, arg_i16, arg_f32)  # type: ignore[arg-type]
            return
        if mtype == "stand_preflight":
            raw_nonce = msg.get("nonce")
            nonce_val = int(raw_nonce) if raw_nonce is not None else None
            self.send_stand_preflight(nonce=nonce_val)
            return
        if mtype == "zero_measured":
            label = proto.cmd_name(proto.ACT_ZERO_HIPS_MEASURED)
            try:
                op = int(msg.get("op", 2))
                if op in (1, 3) and not self._require_disarmed(proto.ACT_ZERO_HIPS_MEASURED, label):
                    return
                seq = self._next_seq()
                raw = proto.encode_zero_hips_measured(seq, op)
            except (TypeError, ValueError) as exc:
                self._reject_local_ack(proto.ACT_ZERO_HIPS_MEASURED, label, str(exc), status=proto.ACK_ERR_INVALID_ARG)
                return
            self._dispatch_raw(raw, seq, proto.ACT_ZERO_HIPS_MEASURED, label)
            return
        if mtype == "hip_diag":
            label = proto.cmd_name(proto.ACT_READ_HIP_DIAG)
            try:
                subcode = int(msg.get("subcode", 0))
                seq = self._next_seq()
                raw = proto.encode_read_hip_diag(seq, subcode)
            except (TypeError, ValueError) as exc:
                self._reject_local_ack(proto.ACT_READ_HIP_DIAG, label, str(exc), status=proto.ACK_ERR_INVALID_ARG)
                return
            self._dispatch_raw(raw, seq, proto.ACT_READ_HIP_DIAG, label)
            return
        if mtype == "clear_hip_error":
            label = proto.cmd_name(proto.ACT_CLEAR_HIP_ERROR)
            if not self._require_disarmed(proto.ACT_CLEAR_HIP_ERROR, label):
                return
            try:
                hip_index = int(msg.get("hip_index", 0xFF))
            except (TypeError, ValueError) as exc:
                self._reject_local_ack(proto.ACT_CLEAR_HIP_ERROR, label, str(exc), status=proto.ACK_ERR_INVALID_ARG)
                return
            safe_ok, safe_msg, safe_status = self._check_clear_hip_safety(hip_index)
            if not safe_ok:
                self._reject_local_ack(proto.ACT_CLEAR_HIP_ERROR, label, safe_msg, status=safe_status)
                return
            try:
                seq = self._next_seq()
                raw = proto.encode_clear_hip_error(seq, hip_index)
            except (TypeError, ValueError) as exc:
                self._reject_local_ack(proto.ACT_CLEAR_HIP_ERROR, label, str(exc), status=proto.ACK_ERR_INVALID_ARG)
                return
            self._dispatch_raw(raw, seq, proto.ACT_CLEAR_HIP_ERROR, label)
            return
        if mtype == "cli_tx":
            self.send_cli_text(str(msg.get("text", "")), append_newline=bool(msg.get("newline", True)))
            return
        if mtype == "set_safe_profile":
            label = proto.cmd_name(proto.ACT_SET_SAFE_PROFILE)
            try:
                profile_idx = int(msg.get("profile_idx", -1))
            except (TypeError, ValueError) as exc:
                self._reject_local_ack(proto.ACT_SET_SAFE_PROFILE, label, str(exc), status=proto.ACK_ERR_INVALID_ARG)
                return
            self.send_safe_profile(profile_idx)
            return
        if mtype == "buzzer_cfg":
            label = proto.cmd_name(proto.ACT_SET_BUZZER_CFG)
            try:
                op = int(msg.get("op", 0))
                tone_id = int(msg.get("tone_id", 0))
            except (TypeError, ValueError) as exc:
                self._reject_local_ack(proto.ACT_SET_BUZZER_CFG, label, str(exc), status=proto.ACK_ERR_INVALID_ARG)
                return
            self.send_buzzer_cfg(op, tone_id)
            return
        if mtype == "precrouch_cfg":
            label = proto.cmd_name(proto.ACT_SET_PRECROUCH_CFG)
            try:
                op = int(msg.get("op", 0))
                ramp_ms = int(msg.get("ramp_ms", 0) or 0)
                max_tau_cnm = int(msg.get("max_tau_cnm", 0) or 0)
                ff_scale_pct = int(msg.get("ff_scale_pct", 0) or 0)
                timeout_ms = int(msg.get("timeout_ms", 0) or 0)
            except (TypeError, ValueError) as exc:
                self._reject_local_ack(
                    proto.ACT_SET_PRECROUCH_CFG, label, str(exc), status=proto.ACK_ERR_INVALID_ARG
                )
                return
            self.send_precrouch_cfg(
                op,
                ramp_ms=ramp_ms,
                max_tau_cnm=max_tau_cnm,
                ff_scale_pct=ff_scale_pct,
                timeout_ms=timeout_ms,
            )
            return
        if mtype == "hip_comp":
            label = proto.cmd_name(proto.ACT_SET_HIP_COMP)
            try:
                hip_idx = int(msg.get("hip_idx", 2))
                kp = int(msg.get("kp_scale_pct", 0) or 0)
                ff = int(msg.get("ff_scale_pct", 0) or 0)
                coulomb = int(msg.get("coulomb_cnm", 0) or 0)
                max_tau = int(msg.get("max_tau_cnm", 0) or 0)
            except (TypeError, ValueError) as exc:
                self._reject_local_ack(
                    proto.ACT_SET_HIP_COMP, label, str(exc), status=proto.ACK_ERR_INVALID_ARG
                )
                return
            self.send_hip_comp(hip_idx, kp, ff, coulomb, max_tau)
            return
        if mtype == "hip_comp_query_all":
            for idx in range(4):
                self.send_hip_comp(idx, 0, 0, 0, 0)
            return
        if mtype == "wheel_tune_cfg":
            label = proto.cmd_name(proto.ACT_SET_WHEEL_TUNE_CFG)
            try:
                op = int(msg.get("op", 0))
                if op in (proto.WHEEL_TUNE_OP_QUERY, proto.WHEEL_TUNE_OP_RESET):
                    gain = dqw = fir = pitch = 0
                else:
                    gain = int(msg.get("wheel_gain_pct", proto.WHEEL_TUNE_UNCHANGED_I16))
                    dqw = int(msg.get("dqw_obs_scale_pct", proto.WHEEL_TUNE_UNCHANGED_I16))
                    fir = int(msg.get("fir_alpha_pct", proto.WHEEL_TUNE_UNCHANGED_I16))
                    pitch = int(msg.get("pitch_bias_cdeg", proto.WHEEL_TUNE_PITCH_UNCHANGED))
            except (TypeError, ValueError) as exc:
                self._reject_local_ack(
                    proto.ACT_SET_WHEEL_TUNE_CFG, label, str(exc), status=proto.ACK_ERR_INVALID_ARG
                )
                return
            self.send_wheel_tune_cfg(op, gain, dqw, fir, pitch)
            return
        if mtype == "sync_all_params":
            self._schedule_auto_sync(silent=False)
            return
        if mtype == "enter_teleop_mode":
            asyncio.create_task(
                self.enter_teleop_mode(
                    max_vx=msg.get("max_vx"),
                    max_wz=msg.get("max_wz"),
                    max_dz=msg.get("max_dz"),
                )
            )
            return
        if mtype == "exit_teleop_mode":
            asyncio.create_task(self.exit_teleop_mode())
            return
        if mtype == "ping_sensors":
            self.send_ping_sensors()
            return
        if mtype == "hip_zero_custom":
            raw_offsets = msg.get("offsets_mrad")
            if not isinstance(raw_offsets, list):
                self._reject_local_ack(
                    proto.ACT_SET_HIP_ZERO_CUSTOM,
                    proto.cmd_name(proto.ACT_SET_HIP_ZERO_CUSTOM),
                    "offsets_mrad 必須為長度 4 的整數陣列",
                    status=proto.ACK_ERR_INVALID_ARG,
                )
                return
            self.send_hip_zero_custom(raw_offsets)
            return
        if mtype == "recover_hip_wrap":
            turns_map: Dict[int, int] = {}
            raw_adjs = msg.get("adjustments")
            raw_map = msg.get("turns_by_hip")
            try:
                if isinstance(raw_adjs, list) and raw_adjs:
                    for item in raw_adjs:
                        if not isinstance(item, dict):
                            raise ValueError("adjustments 項目格式錯誤")
                        h_idx = int(item["hip_idx"])
                        if "remove_turns_m" in item:
                            rm = int(item["remove_turns_m"])
                        elif "delta_q_turns" in item:
                            rm = -int(item["delta_q_turns"])
                        else:
                            raise ValueError("缺少 remove_turns_m / delta_q_turns")
                        turns_map[h_idx] = rm
                elif isinstance(raw_map, dict) and raw_map:
                    for k_str, val in raw_map.items():
                        turns_map[int(k_str)] = int(val)
            except (TypeError, ValueError, KeyError) as exc:
                self._reject_local_ack(
                    proto.ACT_SET_HIP_ZERO_CUSTOM,
                    proto.cmd_name(proto.ACT_SET_HIP_ZERO_CUSTOM),
                    f"recover_hip_wrap 參數錯誤: {exc}",
                    status=proto.ACK_ERR_INVALID_ARG,
                )
                return
            asyncio.create_task(self.recover_hip_wrap(turns_map))
            return
        if mtype == "adjust_hip_turns":
            try:
                h_idx = int(msg.get("hip_idx"))  # type: ignore[arg-type]
                if "remove_turns_m" in msg:
                    rm = int(msg["remove_turns_m"])
                elif "delta_q_turns" in msg:
                    rm = -int(msg["delta_q_turns"])
                else:
                    raise ValueError("缺少 remove_turns_m / delta_q_turns")
            except (TypeError, ValueError) as exc:
                self._reject_local_ack(
                    proto.ACT_SET_HIP_ZERO_CUSTOM,
                    proto.cmd_name(proto.ACT_SET_HIP_ZERO_CUSTOM),
                    f"adjust_hip_turns 參數錯誤: {exc}",
                    status=proto.ACK_ERR_INVALID_ARG,
                )
                return
            asyncio.create_task(self.recover_hip_wrap({h_idx: rm}))
            return
        if mtype == "pico_get_version":
            self.send_pico_get_version()
            return
        if mtype == "idle_hip_poll":
            label = proto.cmd_name(proto.ACT_SET_IDLE_HIP_POLL)
            if not self._require_disarmed(proto.ACT_SET_IDLE_HIP_POLL, label):
                return
            try:
                mask = int(msg.get("mask", 0x0F))
                duration_ms = int(msg.get("duration_ms", 5000))
                interval_ms = int(msg.get("interval_ms", 200))
                seq = self._next_seq()
                raw = proto.encode_set_idle_hip_poll(seq, mask, duration_ms, interval_ms)
            except (TypeError, ValueError) as exc:
                self._reject_local_ack(proto.ACT_SET_IDLE_HIP_POLL, label, str(exc), status=proto.ACK_ERR_INVALID_ARG)
                return
            self._dispatch_raw(raw, seq, proto.ACT_SET_IDLE_HIP_POLL, label)
            return
        if mtype == "keymap_push":
            prof = msg.get("profile")
            if isinstance(prof, dict):
                self.push_keymap(prof, persist=bool(msg.get("persist", True)))
            return
        if mtype == "keymap_get":
            self.send_app_command(proto.ACT_PICO_GET_KEYMAP)
            return
        if mtype == "demo_scenario":
            if isinstance(self.transport, DemoTransport):
                self.transport.simulator.set_scenario(str(msg.get("scenario", "nominal")))
            return
        if mtype == "cli_inject_demo":
            if isinstance(self.transport, DemoTransport):
                self.transport.simulator.inject_cli_sample(str(msg.get("kind", "fdcan_ok")))
            return
        if mtype == "cli_clear":
            self.cli.events.clear()
            self._cli_batch.clear()
            self.server.broadcast_json(
                {"type": "cli_reset", "buses": self.cli.snapshot_buses()}, droppable=False
            )
            return
        if mtype == "recorder_start":
            self.recorder.start(self.link_mode if self.link_mode != "disconnected" else "MANUAL")
            self._broadcast_status()
            return
        if mtype == "recorder_stop":
            stopped_id = self.recorder.stop()
            self._broadcast_status()
            if stopped_id:
                self.server.broadcast_json(
                    {
                        "type": "recorder_stopped",
                        "data": {
                            "id": stopped_id,
                            "manual": True,
                            "recorder": self.recorder.state_dict(),
                        },
                    },
                    droppable=False,
                )
            return
        if mtype == "rename_session":
            old_id = str(msg.get("old_id", ""))
            new_name = str(msg.get("new_name", ""))
            ok, message, new_id = self.recorder.rename_session(old_id, new_name)
            ev = self.cli.add_event("REC", message, level="INFO" if ok else "WARN")
            self._cli_batch.append(ev.to_dict())
            rec_state = self.recorder.state_dict()
            result = {
                "ok": ok,
                "old_id": old_id,
                "new_id": new_id,
                "message": message,
                "recorder": rec_state,
            }
            self.server.broadcast_json(
                {"type": "rename_session_result", "data": result},
                droppable=False,
            )
            self._broadcast_status()
            return
        if mtype == "recorder_marker":
            lbl = str(msg.get("label", "")).strip()
            if lbl:
                self.recorder.add_marker(lbl)
                ev = self.cli.add_event("REC", f"MARKER {lbl}")
                self._cli_batch.append(ev.to_dict())
                self._broadcast_status()
            return
        if mtype == "recorder_settings":
            self.recorder.set_settings(
                auto_record=msg.get("auto_record"),
                record_sim=msg.get("record_sim"),
                slim_log_only=msg.get("slim_log_only"),
                split_100mb=msg.get("split_100mb"),
            )
            self._broadcast_status()
            return
        if mtype == "dismiss_ds5_drop_alert":
            self._ds5_bt_dropped_alert = False
            self._ds5_bt_dropped_detail = ""
            self._broadcast_status()
            return
        if mtype == "recorder_delete":
            self.recorder.delete_session(str(msg.get("id", "")))
            self._broadcast_status()
            return
        if mtype == "bridge_config":
            await self._configure_bridge(msg)
            self._broadcast_status()
            return
        if mtype == "wpm_config":
            if bool(msg.get("enabled", False)):
                await self.wpm_poller.start(
                    str(msg.get("url", "")),
                    float(msg.get("hz", 2.0) or 2.0),
                )
            else:
                await self.wpm_poller.stop()
            self._broadcast_status()
            return
        if mtype == "wpm_discover":
            hz_val = float(msg.get("hz", 2.0) or 2.0)
            found_url = await self.wpm_poller.discover_and_start(poll_hz=hz_val)
            ev = self.cli.add_event(
                "SYS",
                f"WPM-PRO 自動掃描完成: {found_url}" if found_url else self.wpm_poller.last_error,
                level="INFO" if found_url else "WARN",
            )
            self._cli_batch.append(ev.to_dict())
            self._broadcast_status()
            return
        if mtype == "wpm_reset_sag":
            self.wpm_poller.reset_sag_stats()
            self._broadcast_status()

    async def _configure_bridge(self, msg: Dict[str, Any]) -> None:
        target = str(msg.get("target", ""))
        enabled = bool(msg.get("enabled", False))
        if target == "tcp_cli":
            if enabled:
                port = int(msg.get("port", 14551))
                host = str(msg.get("host", self.bind_host))
                await self.tcp_cli_bridge.start(host, port)
            else:
                await self.tcp_cli_bridge.stop()
        elif target == "pty":
            if enabled:
                self.pty_bridge.start(msg.get("symlink"))
            else:
                self.pty_bridge.stop()
        elif target == "vofa":
            proto_name = str(msg.get("protocol", self.vofa_bridge.protocol))
            preset_name = str(msg.get("preset", self.vofa_bridge.preset))
            tcp_en = bool(msg.get("tcp_enabled", enabled))
            tcp_port = int(msg.get("tcp_port", 14552))
            udp_en = bool(msg.get("udp_enabled", False))
            udp_host = str(msg.get("udp_host", "127.0.0.1"))
            udp_port = int(msg.get("udp_port", 1347))
            await self.vofa_bridge.start(
                tcp_enabled=tcp_en,
                tcp_host=str(msg.get("tcp_host", self.bind_host)),
                tcp_port=tcp_port,
                protocol=proto_name,
                preset=preset_name,
            )
            self.vofa_bridge.set_udp_target(udp_en, udp_host, udp_port)
        elif target == "plotjuggler":
            if enabled:
                self.pj_bridge.start(
                    str(msg.get("host", "127.0.0.1")), int(msg.get("port", 9870))
                )
            else:
                self.pj_bridge.stop()

    async def _handle_http_api(self, req: HttpRequest) -> Optional[HttpResponse]:
        if req.path == "/api/health" and req.method == "GET":
            payload = {
                "ok": True,
                "version": VERSION,
                "protocol": PROTOCOL_TAG,
                "mode": self.link_mode,
                "connected": self.link_connected,
                "hz": self.telemetry_hz,
            }
            return HttpResponse(body=json.dumps(payload).encode("utf-8"))

        if req.path == "/api/state" and req.method == "GET":
            return HttpResponse(body=json.dumps(self.status_dict(), ensure_ascii=False).encode("utf-8"))

        if req.path == "/api/serial/ports" and req.method == "GET":
            payload = {"pyserial": is_pyserial_available(), "ports": list_serial_ports()}
            return HttpResponse(body=json.dumps(payload, ensure_ascii=False).encode("utf-8"))

        if req.path == "/api/cli/export" and req.method == "GET":
            text = self.cli.export_text().encode("utf-8")
            return HttpResponse(
                content_type="text/plain; charset=utf-8",
                body=text,
                headers={"Content-Disposition": 'attachment; filename="mc02_cli_log.txt"'},
            )

        if req.path == "/api/recordings" and req.method == "GET":
            return HttpResponse(
                body=json.dumps(self.recorder.state_dict(), ensure_ascii=False).encode("utf-8")
            )

        if req.path.startswith("/api/recordings/"):
            src_path = req.raw_path if req.raw_path.startswith("/api/recordings/") else req.path
            rest = src_path[len("/api/recordings/") :]
            parts = [unquote(p) for p in rest.split("/") if p]
            if len(parts) == 2 and req.method == "GET":
                sid, kind = parts[0], parts[1]
                self.recorder.flush_session(sid)
                p = self.recorder.get_session_path(sid, kind)
                if p is None:
                    return HttpResponse(status=404, reason="Not Found", body=b'{"error":"Not found"}')
                ctype = "text/csv; charset=utf-8" if kind == "csv" else "text/plain; charset=utf-8"
                return HttpResponse(
                    content_type=ctype,
                    file_path=p,
                    headers={"Content-Disposition": build_content_disposition(p.name)},
                )
            if len(parts) == 1 and req.method == "DELETE":
                ok, msg = self.recorder.delete_session(parts[0])
                return HttpResponse(
                    status=200 if ok else 400,
                    reason="OK" if ok else "Bad Request",
                    body=json.dumps({"ok": ok, "message": msg}, ensure_ascii=False).encode("utf-8"),
                )

        if req.path == "/api/keymap/validate" and req.method == "POST":
            try:
                obj = json.loads(req.body.decode("utf-8"))
                prof = km.GamepadProfile.from_dict(obj)
                return HttpResponse(
                    body=json.dumps({"ok": True, "profile": prof.to_dict()}, ensure_ascii=False).encode("utf-8")
                )
            except Exception as exc:
                return HttpResponse(
                    status=400,
                    reason="Bad Request",
                    body=json.dumps({"ok": False, "error": str(exc)}, ensure_ascii=False).encode("utf-8"),
                )

        qs = parse_qs(req.query)
        _ = qs
        return None
