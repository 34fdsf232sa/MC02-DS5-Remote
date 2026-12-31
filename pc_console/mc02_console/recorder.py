"""134-column streaming CSV + diagnostic log recorder and link JSONL diagnostics."""

from __future__ import annotations

import json
import os
import re
import shutil
import threading
import time
import unicodedata
import uuid
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional, Tuple

from .kinematics import ClosedChainLegPose
from .protocol import AckFrame, BridgeStatusFrame, TelemetryExtFrame, TelemetryFrame

LOW_STORAGE_BYTES = 200 * 1024 * 1024
DEFAULT_SPLIT_BYTES = 100 * 1024 * 1024
MAX_SESSION_NAME_LEN = 80
_WINDOWS_RESERVED_NAMES = frozenset(
    {"CON", "PRN", "AUX", "NUL", *(f"COM{i}" for i in range(1, 10)), *(f"LPT{i}" for i in range(1, 10))}
)
_CONTROL_CHARS_RE = re.compile(r"[\x00-\x1f\x7f-\x9f]")
_ILLEGAL_FS_CHARS_RE = re.compile(r'[/\\:*?"<>|]')
_TRAILING_EXT_RE = re.compile(r"\.(?:csv|log)$", re.IGNORECASE)
_MULTI_UNDERSCORE_RE = re.compile(r"_+")
_MULTI_SPACE_RE = re.compile(r"\s+")
_SUBSTANTIVE_STRIP_RE = re.compile(r"[\s._]+")


def sanitize_session_name(raw: Optional[str]) -> str:
    """Sanitize a user-supplied session name while preserving Unicode/Chinese & spaces."""
    if raw is None:
        return ""
    text = unicodedata.normalize("NFC", str(raw))
    text = _CONTROL_CHARS_RE.sub("", text)
    text = "".join(ch for ch in text if unicodedata.category(ch) != "Cf")
    text = text.strip()
    text = _TRAILING_EXT_RE.sub("", text, count=1)
    text = _ILLEGAL_FS_CHARS_RE.sub("_", text)
    text = _MULTI_UNDERSCORE_RE.sub("_", text)
    text = _MULTI_SPACE_RE.sub(" ", text)
    text = text.strip(" .")
    if _SUBSTANTIVE_STRIP_RE.sub("", text) == "":
        return ""
    return text


def is_valid_session_id(session_id: str) -> bool:
    """Strict validation for an existing session stem without rewriting traversal input."""
    if not isinstance(session_id, str) or not session_id:
        return False
    if len(session_id) > MAX_SESSION_NAME_LEN:
        return False
    if _CONTROL_CHARS_RE.search(session_id):
        return False
    if any(unicodedata.category(ch) == "Cf" for ch in session_id):
        return False
    if _ILLEGAL_FS_CHARS_RE.search(session_id):
        return False
    if session_id in (".", ".."):
        return False
    if session_id.strip(" .") != session_id:
        return False
    if _SUBSTANTIVE_STRIP_RE.sub("", session_id) == "":
        return False
    if session_id.lower() == "diagnostics":
        return False
    if session_id.split(".", 1)[0].upper() in _WINDOWS_RESERVED_NAMES:
        return False
    return True


def validate_session_name(
    raw: Optional[str],
    existing_ids: Iterable[str],
    current_id: Optional[str] = None,
) -> Tuple[bool, str, str]:
    """Validate and sanitize a candidate session name. Returns (ok, sanitized, error)."""
    cleaned = sanitize_session_name(raw)
    if not cleaned or cleaned in (".", ".."):
        return False, "", "會話名稱不可為空或僅含非法字元"
    if len(cleaned) > MAX_SESSION_NAME_LEN:
        return False, cleaned, f"會話名稱過長，最多 {MAX_SESSION_NAME_LEN} 個字元"
    if cleaned.lower() == "diagnostics":
        return False, cleaned, "不可使用保留名稱 diagnostics"
    stem_head = cleaned.split(".", 1)[0].upper()
    if stem_head in _WINDOWS_RESERVED_NAMES:
        return False, cleaned, f"不可使用系統保留名稱: {stem_head}"
    folded = cleaned.casefold()
    for existing in existing_ids:
        if current_id is not None and existing == current_id:
            continue
        if existing.casefold() == folded:
            return False, cleaned, f"會話名稱已存在: {cleaned}"
    return True, cleaned, ""

_TELEMETRY_COLS: Tuple[str, ...] = (
    "time_s", "roll_deg", "pitch_deg", "yaw_deg", "gyro_y_rads",
    "q_lf_rad", "q_lr_rad", "q_rf_rad", "q_rr_rad",
    "tau_lf_nm", "tau_lr_nm", "tau_rf_nm", "tau_rr_nm",
    "dq_wl_rads", "dq_wr_rads", "tau_wl_nm", "tau_wr_nm",
    "phone_epoch_ms", "mc02_uptime_ms", "seq", "rl_mode", "rl_fault",
    "status_flags", "config_flags", "armed", "hw_enabled", "motor_online_mask",
    "qw", "qx", "qy", "qz", "up_x", "up_y", "up_z",
    "gyro_x_rads", "gyro_z_rads", "acc_x_mps2", "acc_y_mps2", "acc_z_mps2",
    "p_lf_raw_rad", "p_lr_raw_rad", "p_rf_raw_rad", "p_rr_raw_rad",
    "cmd_vx_mps", "cmd_wz_rads", "cmd_dz_m", "torque_scale_pct", "imu_axis_code",
    "loop_hz", "infer_last_us", "infer_max_us", "max_motor_temp_c",
    "ds5_battery", "link_meta", "wl_esc_id", "wr_esc_id", "wl_sign", "wr_sign",
    "last_request_seq", "last_request_cmd", "last_ack_seq", "last_ack_cmd", "last_ack_status",
)

_BRIDGE_COLS: Tuple[str, ...] = (
    "pico_phone_epoch_ms", "pico_seq", "pico_uptime_ms", "pico_flags", "pico_ds5_battery",
    "ds5_lx", "ds5_ly", "ds5_rx", "ds5_ry", "ds5_l2", "ds5_r2", "ds5_buttons",
    "mc02_rx_lo", "uart_tx_lo",
)

_KINEMATICS_COLS: Tuple[str, ...] = (
    "l0_left_m", "l0_right_m", "phi0_left_rad", "phi0_right_rad",
    "hip_diff_l_rad", "hip_diff_r_rad", "knee_l_rad", "knee_r_rad", "acc_norm_mps2",
)

_EXT_COLS: Tuple[str, ...] = (
    "dq_lf_rads", "dq_lr_rads", "dq_rf_rads", "dq_rr_rads",
    "q_tgt_lf_rad", "q_tgt_lr_rad", "q_tgt_rf_rad", "q_tgt_rr_rad",
    "temp_lf_c", "temp_lr_c", "temp_rf_c", "temp_rr_c", "temp_wl_c", "temp_wr_c",
    "fault_lf", "fault_lr", "fault_rf", "fault_rr",
    "gimbal_yaw_rad", "gimbal_pitch_rad", "gimbal_dyaw_rads", "gimbal_dpitch_rads",
    "gimbal_tau_yaw_nm", "gimbal_tau_pitch_nm",
    "head_roll_deg", "head_pitch_deg", "head_yaw_deg",
    "rl_act_0", "rl_act_1", "rl_act_2", "rl_act_3", "rl_act_4", "rl_act_5",
    "l0_mcu_l_m", "l0_mcu_r_m", "v_est_mps", "stagger_mm", "battery_v", "bus_current_a",
    "handoff_dwell_ms", "standup_mode", "standup_phase", "chassis_mode",
    "blend_weight_pct", "guard_flags", "active_keymap_id", "active_keymap_hash",
)

_WPM_COLS: Tuple[str, ...] = (
    "wpm_epoch_ms", "wpm_voltage_v", "wpm_current_a", "wpm_power_w",
    "wpm_energy_mwh", "wpm_charge_mah", "wpm_board_temp_c", "wpm_chip_temp_c",
    "wpm_meter_time_ms", "wpm_output_on", "wpm_protect_bypassed",
    "wpm_protect_mask", "wpm_sag_pct", "wpm_uptime_ms",
)

_MARKER_COLS: Tuple[str, ...] = ("event_marker",)

SENSOR_COLUMNS: Tuple[str, ...] = (
    _TELEMETRY_COLS + _BRIDGE_COLS + _KINEMATICS_COLS + _EXT_COLS + _WPM_COLS + _MARKER_COLS
)
SENSOR_HEADER: str = ",".join(SENSOR_COLUMNS)
_EMPTY_BRIDGE: str = "," * (len(_BRIDGE_COLS) - 1)
_EMPTY_EXT: str = "," * (len(_EXT_COLS) - 1)
_EMPTY_WPM: str = "," * (len(_WPM_COLS) - 1)

assert len(_TELEMETRY_COLS) == 63
assert len(_BRIDGE_COLS) == 14
assert len(_KINEMATICS_COLS) == 9
assert len(_EXT_COLS) == 47
assert len(_WPM_COLS) == 14
assert len(SENSOR_COLUMNS) == 148
assert len(set(SENSOR_COLUMNS)) == 148


def escape_csv(text: str) -> str:
    if not text:
        return ""
    if any(ch in text for ch in (",", '"', "\n", "\r")):
        return '"' + text.replace('"', '""') + '"'
    return text


def _fmt_vals(values: List[Optional[Any]]) -> str:
    return ",".join("" if v is None else str(v) for v in values)


@dataclass
class _ActiveSession:
    session_id: str
    mode: str
    start_ns: int
    csv_path: Path
    log_path: Path
    csv_fp: Any
    log_fp: Any
    samples: int = 0
    ext_frames: int = 0
    pico_frames: int = 0
    bridge_row: str = _EMPTY_BRIDGE
    ext_row: str = _EMPTY_EXT
    wpm_row: str = _EMPTY_WPM
    last_left_pose: Optional[ClosedChainLegPose] = None
    last_right_pose: Optional[ClosedChainLegPose] = None
    last_request: Optional[Tuple[int, int]] = None
    last_ack: Optional[AckFrame] = None
    pending_marker: Optional[str] = None
    markers: List[str] = None  # type: ignore[assignment]
    last_metric_ns: int = 0
    last_metric_samples: int = 0
    last_metric_bytes: int = 0
    write_hz: int = 0
    write_bps: int = 0

    def __post_init__(self) -> None:
        if self.markers is None:
            self.markers = []
        self.last_metric_ns = self.start_ns

    def current_bytes(self) -> int:
        total = 0
        for p in (self.csv_path, self.log_path):
            try:
                if p.is_file():
                    total += p.stat().st_size
            except OSError:
                pass
        return total


class SessionRecorder:
    """Streaming 148-column CSV + event log writer with O(1) memory footprint."""

    def __init__(self, root_dir: Path) -> None:
        self.root_dir = Path(root_dir)
        self.recordings_dir = self.root_dir / "recordings"
        self.recordings_dir.mkdir(parents=True, exist_ok=True)
        self._lock = threading.RLock()
        self._session: Optional[_ActiveSession] = None
        self._cached_rows: Dict[str, Tuple[int, int]] = {}
        self._latest_wpm_row: str = _EMPTY_WPM
        self.auto_record: bool = False
        self.record_sim: bool = False
        self.slim_log_only: bool = False
        self.split_100mb: bool = False
        self.last_marker: str = ""
        self.notice: str = ""
        self.error: str = ""

    def set_settings(
        self,
        auto_record: Optional[bool] = None,
        record_sim: Optional[bool] = None,
        slim_log_only: Optional[bool] = None,
        split_100mb: Optional[bool] = None,
    ) -> None:
        with self._lock:
            if auto_record is not None:
                self.auto_record = bool(auto_record)
            if record_sim is not None:
                self.record_sim = bool(record_sim)
            if slim_log_only is not None:
                self.slim_log_only = bool(slim_log_only)
            if split_100mb is not None:
                self.split_100mb = bool(split_100mb)

    def should_auto_record(self, mode: str) -> bool:
        with self._lock:
            if not self.auto_record:
                return False
            if mode in ("udp", "serial"):
                return True
            if mode == "demo" and self.record_sim:
                return True
            return False

    def start(self, mode: str = "MANUAL") -> str:
        with self._lock:
            if self._session is not None:
                return self._session.session_id
            self.recordings_dir.mkdir(parents=True, exist_ok=True)
            stamp = datetime.now().strftime("%Y%m%d-%H%M%S-%f")[:-3]
            safe_mode = re.sub(r"[^A-Za-z0-9_-]", "", mode.upper()) or "MANUAL"
            sid = f"MC02-{stamp}-{safe_mode}-{uuid.uuid4().hex[:8]}"
            csv_path = self.recordings_dir / f"{sid}.csv"
            log_path = self.recordings_dir / f"{sid}.log"
            csv_fp = open(csv_path, "a", encoding="utf-8", buffering=65536, newline="\n")
            log_fp = open(log_path, "a", encoding="utf-8", buffering=65536, newline="\n")
            if csv_path.stat().st_size == 0:
                csv_fp.write(SENSOR_HEADER + "\n")
                csv_fp.flush()
            self._session = _ActiveSession(
                session_id=sid,
                mode=safe_mode,
                start_ns=time.monotonic_ns(),
                csv_path=csv_path,
                log_path=log_path,
                csv_fp=csv_fp,
                log_fp=log_fp,
                wpm_row=self._latest_wpm_row,
            )
            self.last_marker = ""
            self.error = ""
            self.notice = f"已開始錄製 {sid}"
            return sid

    def stop(self) -> Optional[str]:
        with self._lock:
            s = self._session
            if s is None:
                return None
            sid = s.session_id
            try:
                s.csv_fp.flush()
                s.log_fp.flush()
            finally:
                try:
                    s.csv_fp.close()
                finally:
                    s.log_fp.close()
                self._session = None
            try:
                if s.csv_path.is_file():
                    self._cached_rows[sid] = (s.csv_path.stat().st_size, s.samples)
            except OSError:
                pass
            self.notice = f"已停止並寫入 {sid} ({s.samples} samples)"
            return sid

    def flush_and_update_rates(self) -> None:
        with self._lock:
            s = self._session
            if s is None:
                return
            try:
                s.csv_fp.flush()
                s.log_fp.flush()
                now_ns = time.monotonic_ns()
                cur_bytes = s.current_bytes()
                dt_ns = now_ns - s.last_metric_ns
                if dt_ns > 0:
                    s.write_hz = round(((s.samples - s.last_metric_samples) * 1e9) / dt_ns)
                    s.write_bps = round((max(0, cur_bytes - s.last_metric_bytes) * 1e9) / dt_ns)
                    s.last_metric_ns = now_ns
                    s.last_metric_samples = s.samples
                    s.last_metric_bytes = cur_bytes
                if self.split_100mb and cur_bytes >= DEFAULT_SPLIT_BYTES:
                    mode = s.mode
                    self.stop()
                    self.start(mode)
            except OSError as exc:
                self.error = f"錄製寫入異常: {exc}"
                self.stop()

    def add_marker(self, label: str) -> bool:
        clean = label.strip()
        if not clean:
            return False
        with self._lock:
            self.last_marker = clean
            s = self._session
            if s is None:
                return False
            s.pending_marker = clean if s.pending_marker is None else f"{s.pending_marker}; {clean}"
            ts = datetime.now().strftime("%H:%M:%S.%f")[:-3]
            s.markers.append(f"{ts} {clean}")
            full_ts = datetime.now().strftime("%Y-%m-%d %H:%M:%S.%f")[:-3]
            s.log_fp.write(f"{full_ts} MARKER {clean}\n")
            return True

    def update_kinematics(
        self, left: Optional[ClosedChainLegPose], right: Optional[ClosedChainLegPose]
    ) -> None:
        with self._lock:
            if self._session is not None:
                self._session.last_left_pose = left
                self._session.last_right_pose = right

    def update_wpm(
        self, sample: Optional[Dict[str, Any]], sag_pct: Optional[float] = None
    ) -> None:
        with self._lock:
            if not sample:
                row_str = _EMPTY_WPM
            else:
                epoch_ms = int(time.time() * 1000)

                def _b(v: Any) -> Optional[int]:
                    if v is None:
                        return None
                    return 1 if v else 0

                def _f(k: str, digits: int) -> Optional[float]:
                    v = sample.get(k)
                    return round(float(v), digits) if isinstance(v, (int, float)) else None

                vals: List[Optional[Any]] = [
                    epoch_ms,
                    _f("voltage_v", 3),
                    _f("current_a", 3),
                    _f("power_w", 3),
                    _f("energy_mwh", 3),
                    _f("charge_mah", 3),
                    _f("board_temp_c", 2),
                    _f("chip_temp_c", 2),
                    sample.get("meter_time_ms"),
                    _b(sample.get("output_on")),
                    _b(sample.get("protect_bypassed")),
                    sample.get("protect_mask"),
                    round(float(sag_pct), 2) if isinstance(sag_pct, (int, float)) else None,
                    sample.get("uptime_ms"),
                ]
                row_str = _fmt_vals(vals)
            self._latest_wpm_row = row_str
            if self._session is not None:
                self._session.wpm_row = row_str

    def record_request(self, seq: int, cmd_id: int, label: str) -> None:
        with self._lock:
            s = self._session
            if s is None:
                return
            s.last_request = (seq & 0xFF, cmd_id & 0xFF)
            ts = datetime.now().strftime("%Y-%m-%d %H:%M:%S.%f")[:-3]
            s.log_fp.write(f"{ts} REQ seq={seq} cmd=0x{cmd_id:02X} {label}\n")

    def record_event_line(self, text: str) -> None:
        with self._lock:
            s = self._session
            if s is None:
                return
            ts = datetime.now().strftime("%Y-%m-%d %H:%M:%S.%f")[:-3]
            s.log_fp.write(f"{ts} {text}\n")

    def append_frame(self, frame: Any, text: str = "") -> None:
        with self._lock:
            s = self._session
            if s is None:
                return
            epoch_ms = int(time.time() * 1000)
            now_ns = time.monotonic_ns()
            ts_str = datetime.now().strftime("%Y-%m-%d %H:%M:%S.%f")[:-3]
            try:
                if isinstance(frame, TelemetryFrame):
                    sec = (now_ns - s.start_ns) / 1e9
                    req = s.last_request
                    ack = s.last_ack
                    t_vals: List[Optional[Any]] = [
                        round(sec, 6),
                        round(frame.roll_deg, 4),
                        round(frame.pitch_deg, 4),
                        round(frame.yaw_deg, 4),
                        round(frame.gyro_rad_s[1], 5),
                        *(round(v, 5) for v in frame.q_hip_rad),
                        *(round(v, 4) for v in frame.tau_hip_nm),
                        *(round(v, 4) for v in frame.dq_wheel_rad_s),
                        *(round(v, 4) for v in frame.tau_wheel_nm),
                        epoch_ms,
                        frame.uptime_ms,
                        frame.seq,
                        frame.rl_mode,
                        frame.rl_fault,
                        frame.status_flags,
                        frame.config_flags,
                        1 if frame.is_armed else 0,
                        1 if frame.is_hw_enabled else 0,
                        frame.motor_online_mask,
                        round(frame.qw, 6),
                        round(frame.qx, 6),
                        round(frame.qy, 6),
                        round(frame.qz, 6),
                        *(round(v, 6) for v in frame.up_in_body),
                        round(frame.gyro_rad_s[0], 5),
                        round(frame.gyro_rad_s[2], 5),
                        *(round(v, 4) for v in frame.acc_mps2),
                        *(round(v, 5) for v in frame.p_hip_raw_rad),
                        round(frame.cmd_vx_mps, 4),
                        round(frame.cmd_wz_rad_s, 4),
                        round(frame.cmd_dz_m, 5),
                        frame.torque_scale_pct,
                        frame.imu_axis_code,
                        frame.loop_hz,
                        frame.infer_last_us,
                        frame.infer_max_us,
                        frame.max_motor_temp_c,
                        frame.ds5_battery,
                        frame.link_meta,
                        frame.left_wheel_esc_id,
                        frame.right_wheel_esc_id,
                        frame.left_wheel_sign,
                        frame.right_wheel_sign,
                        req[0] if req else None,
                        req[1] if req else None,
                        ack.seq if ack else None,
                        ack.cmd_id if ack else None,
                        ack.status if ack else None,
                    ]
                    left = s.last_left_pose
                    right = s.last_right_pose
                    k_vals: List[Optional[Any]] = [
                        round(left.virtual_length_m, 5) if left else None,
                        round(right.virtual_length_m, 5) if right else None,
                        round(left.virtual_pitch_rad, 5) if left else None,
                        round(right.virtual_pitch_rad, 5) if right else None,
                        round(frame.q_hip_rad[0] - frame.q_hip_rad[1], 5),
                        round(frame.q_hip_rad[2] - frame.q_hip_rad[3], 5),
                        round(left.knee_rel_angle_rad, 5) if left else None,
                        round(right.knee_rel_angle_rad, 5) if right else None,
                        round(frame.acc_norm_mps2, 4),
                    ]
                    marker_text = escape_csv(s.pending_marker) if s.pending_marker else ""
                    s.pending_marker = None
                    row = (
                        f"{_fmt_vals(t_vals)},{s.bridge_row},{_fmt_vals(k_vals)},{s.ext_row},{s.wpm_row},{marker_text}\n"
                    )
                    s.csv_fp.write(row)
                    s.samples += 1
                    if not self.slim_log_only:
                        s.log_fp.write(
                            f"{ts_str} TLM seq={frame.seq} up={frame.uptime_ms}ms mode={frame.rl_mode} fault={frame.rl_fault}\n"
                        )
                elif isinstance(frame, TelemetryExtFrame):
                    e_vals: List[Optional[Any]] = [
                        *(round(v, 5) for v in frame.dq_hip_rad_s),
                        *(round(v, 5) for v in frame.q_hip_target_rad),
                        *frame.hip_temp_c,
                        *frame.wheel_temp_c,
                        *frame.hip_fault_state,
                        round(frame.gimbal_yaw_rad, 5),
                        round(frame.gimbal_pitch_rad, 5),
                        round(frame.gimbal_dyaw_rad_s, 5),
                        round(frame.gimbal_dpitch_rad_s, 5),
                        *(round(v, 4) for v in frame.gimbal_tau_nm),
                        *(round(v, 3) for v in frame.head_imu_rpy_deg),
                        *(round(v, 6) for v in frame.rl_action),
                        *(round(v, 4) for v in frame.l0_m),
                        round(frame.v_est_mps, 4),
                        round(frame.stagger_mm, 2),
                        round(frame.battery_v, 3),
                        round(frame.bus_current_a, 3),
                        frame.handoff_dwell_ms,
                        frame.standup_mode,
                        frame.standup_phase,
                        frame.chassis_mode,
                        frame.blend_weight_pct,
                        frame.guard_flags,
                        frame.active_keymap_id,
                        frame.active_keymap_hash,
                    ]
                    s.ext_row = _fmt_vals(e_vals)
                    s.ext_frames += 1
                    if not self.slim_log_only and text:
                        s.log_fp.write(f"{ts_str} {text}\n")
                elif isinstance(frame, BridgeStatusFrame):
                    b_vals: List[Optional[Any]] = [
                        epoch_ms,
                        frame.seq,
                        frame.pico_uptime_ms,
                        frame.bridge_flags,
                        frame.ds5_battery,
                        round(frame.lx, 4),
                        round(frame.ly, 4),
                        round(frame.rx, 4),
                        round(frame.ry, 4),
                        round(frame.l2, 4),
                        round(frame.r2, 4),
                        frame.buttons,
                        frame.mc02_rx_frames_lo,
                        frame.uart_tx_frames_lo,
                    ]
                    s.bridge_row = _fmt_vals(b_vals)
                    s.pico_frames += 1
                    if not self.slim_log_only:
                        s.log_fp.write(
                            f"{ts_str} PICO seq={frame.seq} flags={frame.bridge_flags} bt={int(frame.is_bt_connected)}\n"
                        )
                elif isinstance(frame, AckFrame):
                    s.last_ack = frame
                    s.log_fp.write(
                        f"{ts_str} ACK seq={frame.seq} cmd=0x{frame.cmd_id:02X} status={frame.status}\n"
                    )
                else:
                    if text:
                        s.log_fp.write(f"{ts_str} {text}\n")
            except OSError as exc:
                self.error = f"寫入失敗: {exc}"
                self.stop()

    def _free_bytes(self) -> int:
        try:
            return shutil.disk_usage(self.recordings_dir).free
        except OSError:
            return 0

    def _count_csv_rows(self, sid: str, csv_path: Path, size: int) -> int:
        if size <= 0 or not csv_path.is_file():
            return 0
        cached = self._cached_rows.get(sid)
        if cached is not None and cached[0] == size:
            return cached[1]
        lines = 0
        try:
            with open(csv_path, "rb") as f:
                while True:
                    chunk = f.read(65536)
                    if not chunk:
                        break
                    lines += chunk.count(b"\n")
        except OSError:
            return 0
        rows = max(0, lines - 1)
        self._cached_rows[sid] = (size, rows)
        return rows

    def flush_session(self, session_id: Optional[str] = None) -> bool:
        """Flush buffered CSV/LOG writes for an active session before live download."""
        with self._lock:
            s = self._session
            if s is None or (session_id is not None and s.session_id != session_id):
                return False
            try:
                s.csv_fp.flush()
                s.log_fp.flush()
                if s.csv_path.is_file():
                    self._cached_rows[s.session_id] = (s.csv_path.stat().st_size, s.samples)
                return True
            except OSError as exc:
                self.error = f"強制刷盤失敗: {exc}"
                return False

    def _resolve_under_root(self, session_id: str, ext: str) -> Optional[Path]:
        if ext not in ("csv", "log") or not is_valid_session_id(session_id):
            return None
        root = self.recordings_dir.resolve()
        target = (self.recordings_dir / f"{session_id}.{ext}").resolve()
        try:
            target.relative_to(root)
        except ValueError:
            return None
        if target.parent != root:
            return None
        return target

    def _existing_stems_locked(self) -> List[str]:
        if not self.recordings_dir.is_dir():
            return []
        return sorted(
            {p.stem for p in self.recordings_dir.glob("*.log")}
            | {p.stem for p in self.recordings_dir.glob("*.csv")}
        )

    def list_sessions(self) -> List[Dict[str, object]]:
        with self._lock:
            active = self._session
            items: List[Dict[str, object]] = []
            if not self.recordings_dir.is_dir():
                return items
            stems = self._existing_stems_locked()
            for sid in stems:
                log_p = self.recordings_dir / f"{sid}.log"
                csv_p = self.recordings_dir / f"{sid}.csv"
                has_log = log_p.is_file()
                has_csv = csv_p.is_file()
                mtime = 0.0
                try:
                    if has_log:
                        st_l = log_p.stat()
                        log_bytes = st_l.st_size
                        mtime = max(mtime, float(st_l.st_mtime))
                    else:
                        log_bytes = 0
                except OSError:
                    log_bytes = 0
                try:
                    if has_csv:
                        st_c = csv_p.stat()
                        csv_bytes = st_c.st_size
                        mtime = max(mtime, float(st_c.st_mtime))
                    else:
                        csv_bytes = 0
                except OSError:
                    csv_bytes = 0
                if active is not None and active.session_id == sid:
                    rows = active.samples
                elif has_csv:
                    rows = self._count_csv_rows(sid, csv_p, csv_bytes)
                else:
                    rows = 0
                items.append(
                    {
                        "id": sid,
                        "active": active is not None and active.session_id == sid,
                        "is_full_session": True,
                        "bytes": log_bytes + csv_bytes,
                        "csv_bytes": csv_bytes,
                        "log_bytes": log_bytes,
                        "has_csv": has_csv,
                        "has_log": has_log,
                        "rows": rows,
                        "mtime_ms": int(mtime * 1000),
                        "_mtime": mtime,
                    }
                )
            items.sort(key=lambda x: str(x["id"]), reverse=True)
            items.sort(key=lambda x: (not bool(x["active"]), -float(x["_mtime"])))
            for item in items:
                item.pop("_mtime", None)
            return items

    def get_session_path(self, session_id: str, kind: str) -> Optional[Path]:
        target = self._resolve_under_root(session_id, kind)
        if target is None or not target.is_file():
            return None
        return target

    def rename_session(self, old_id: str, raw_new_name: str) -> Tuple[bool, str, Optional[str]]:
        """Atomically rename paired .log/.csv files while preserving row cache and mtimes."""
        with self._lock:
            if not is_valid_session_id(old_id):
                return False, "無效的會話名稱", None
            if self._session is not None and self._session.session_id == old_id:
                return False, "請先停止錄製再重新命名此會話", None

            existing_exts: List[Tuple[str, Path]] = []
            for ext in ("log", "csv"):
                old_p = self._resolve_under_root(old_id, ext)
                if old_p is not None and old_p.is_file():
                    existing_exts.append((ext, old_p))
            if not existing_exts:
                return False, "找不到指定會話", None

            existing_ids = self._existing_stems_locked()
            ok, new_id, err = validate_session_name(raw_new_name, existing_ids, current_id=old_id)
            if not ok:
                return False, err, None

            if new_id == old_id:
                self.notice = f"會話名稱未變更: {old_id}"
                return True, self.notice, old_id

            target_paths: Dict[str, Path] = {}
            for ext in ("log", "csv"):
                dst_p = self._resolve_under_root(new_id, ext)
                if dst_p is None:
                    return False, "無效的目標會話名稱", None
                if new_id.casefold() != old_id.casefold() and dst_p.exists():
                    return False, f"目標檔案已存在: {dst_p.name}", None
                target_paths[ext] = dst_p

            pairs_to_rename = [(old_p, target_paths[ext]) for ext, old_p in existing_exts]
            renamed: List[Tuple[Path, Path]] = []
            try:
                for old_p, dst_p in pairs_to_rename:
                    old_p.rename(dst_p)
                    renamed.append((old_p, dst_p))
            except OSError as exc:
                for orig_p, moved_p in reversed(renamed):
                    try:
                        moved_p.rename(orig_p)
                    except OSError:
                        pass
                return False, f"重新命名失敗: {exc}（已自動回滾）", None

            cached = self._cached_rows.pop(old_id, None)
            if cached is not None:
                self._cached_rows[new_id] = cached
            self.error = ""
            self.notice = f"已重新命名: {old_id} → {new_id}"
            return True, self.notice, new_id

    def delete_session(self, session_id: str) -> Tuple[bool, str]:
        if not is_valid_session_id(session_id):
            return False, "無效的會話名稱"
        with self._lock:
            if self._session is not None and self._session.session_id == session_id:
                return False, "請先停止錄製再刪除此會話"
            deleted = False
            for ext in ("csv", "log"):
                p = self._resolve_under_root(session_id, ext)
                if p is not None and p.is_file():
                    try:
                        p.unlink()
                        deleted = True
                    except OSError as exc:
                        return False, f"刪除失敗: {exc}"
            self._cached_rows.pop(session_id, None)
            if deleted:
                self.notice = f"已刪除 {session_id}"
                return True, self.notice
            return False, "找不到指定會話"

    def state_dict(self) -> Dict[str, object]:
        with self._lock:
            s = self._session
            free = self._free_bytes()
            elapsed_ms = (
                max(0, round((time.monotonic_ns() - s.start_ns) / 1e6)) if s is not None else 0
            )
            return {
                "active": s.session_id if s else None,
                "samples": s.samples if s else 0,
                "ext_frames": s.ext_frames if s else 0,
                "pico_frames": s.pico_frames if s else 0,
                "bytes_written": s.current_bytes() if s else 0,
                "elapsed_ms": elapsed_ms,
                "write_hz": s.write_hz if s else 0,
                "write_bps": s.write_bps if s else 0,
                "free_bytes": free,
                "low_storage": 0 < free < LOW_STORAGE_BYTES,
                "auto_record": self.auto_record,
                "record_sim": self.record_sim,
                "slim_log_only": self.slim_log_only,
                "split_100mb": self.split_100mb,
                "last_marker": self.last_marker,
                "markers": list(s.markers[-10:]) if s else [],
                "notice": self.notice,
                "error": self.error,
                "recordings_dir": str(self.recordings_dir),
                "sessions": self.list_sessions(),
            }


class LinkDiagnosticsLogger:
    """Writes periodic 5 s JSONL link diagnostics matching RM-MotorBench field debugging."""

    def __init__(self, root_dir: Path) -> None:
        self.log_dir = Path(root_dir) / "logs"
        self.log_dir.mkdir(parents=True, exist_ok=True)
        stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
        self.file_path = self.log_dir / f"link-{stamp}-{os.getpid()}.jsonl"
        self._fp = open(self.file_path, "a", encoding="utf-8", buffering=1, newline="\n")
        self.rx_gap_events = 0
        self.stalled_events = 0
        self._last_rx_mono: Optional[float] = None
        self._max_gap_ms = 0.0
        self._in_gap = False
        self._in_stall = False
        self._window_rx_frames = 0
        self._window_tx_frames = 0
        self._window_rx_bytes = 0

    def on_rx(self, n_bytes: int, n_frames: int) -> None:
        now = time.monotonic()
        if self._last_rx_mono is not None:
            gap_ms = (now - self._last_rx_mono) * 1000.0
            if gap_ms > self._max_gap_ms:
                self._max_gap_ms = gap_ms
        self._last_rx_mono = now
        self._in_gap = False
        self._in_stall = False
        self._window_rx_bytes += n_bytes
        self._window_rx_frames += n_frames

    def on_tx(self, n_frames: int = 1) -> None:
        self._window_tx_frames += n_frames

    def check_gap(self, connected: bool) -> None:
        if not connected or self._last_rx_mono is None:
            return
        age_ms = (time.monotonic() - self._last_rx_mono) * 1000.0
        if age_ms > self._max_gap_ms:
            self._max_gap_ms = age_ms
        if age_ms > 500.0 and not self._in_gap:
            self._in_gap = True
            self.rx_gap_events += 1
        if age_ms > 1000.0 and not self._in_stall:
            self._in_stall = True
            self.stalled_events += 1

    def flush_summary(self, mode: str, hz: int, crc_errors: int) -> None:
        entry = {
            "ts": datetime.now().isoformat(timespec="milliseconds"),
            "mode": mode,
            "hz": hz,
            "rx_frames": self._window_rx_frames,
            "tx_frames": self._window_tx_frames,
            "rx_bytes": self._window_rx_bytes,
            "crc_errors": crc_errors,
            "max_gap_ms": round(self._max_gap_ms, 1),
            "rx_gap_events": self.rx_gap_events,
            "stalled_events": self.stalled_events,
        }
        try:
            self._fp.write(json.dumps(entry, ensure_ascii=False) + "\n")
        except OSError:
            pass
        self._window_rx_frames = 0
        self._window_tx_frames = 0
        self._window_rx_bytes = 0
        self._max_gap_ms = 0.0

    def close(self) -> None:
        try:
            self._fp.close()
        except OSError:
            pass
