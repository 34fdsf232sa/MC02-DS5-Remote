"""Built-in 50 Hz wheel-leg physics & protocol simulator matching `DemoSimulatorTransport.kt`."""

from __future__ import annotations

import json
import math
import time
from typing import Callable, List, Optional

from . import keymap as km
from . import protocol as proto


def _euler_to_quat(roll: float, pitch: float, yaw: float) -> tuple:
    cr, sr = math.cos(roll * 0.5), math.sin(roll * 0.5)
    cp, sp = math.cos(pitch * 0.5), math.sin(pitch * 0.5)
    cy, sy = math.cos(yaw * 0.5), math.sin(yaw * 0.5)
    w = cr * cp * cy + sr * sp * sy
    x = sr * cp * cy - cr * sp * sy
    y = cr * sp * cy + sr * cp * sy
    z = cr * cp * sy - sr * sp * cy
    n = max(1e-6, math.sqrt(w * w + x * x + y * y + z * z))
    return (w / n, x / n, y / n, z / n)


class DemoSimulator:
    """Generates raw binary 0x82 / 0x86 / 0x84 / 0x85 / 0x83 / 0x87 frames identical to Pico+MC02."""

    def __init__(self, on_wire_bytes: Callable[[bytes], None], emit_ext: bool = True) -> None:
        self._on_wire = on_wire_bytes
        self.emit_ext = bool(emit_ext)
        self.scenario = "nominal"  # "nominal" | "step" | "limit" | "v63_mcu"
        self.armed = False
        self.full_model = False
        self.pure_torque_mit = False
        self.torque_scale = 0.60
        self.left_esc = 2
        self.right_esc = 4
        self.left_sign = 1
        self.right_sign = -1
        self.mac_locked = True
        self.timed_run_end_s = 0.0
        self.timed_vx = 0.0
        self.timed_wz = 0.0
        self.timed_dz = 0.0
        self.standup_mode = proto.STANDUP_MODE_RL_UNIFIED_HEADLESS
        self.chassis_mode = proto.CHASSIS_MODE_FOLLOW
        self.gimbal_hold_enabled = True
        self.recovery_active = False
        self.recovery_start_s = 0.0
        self.active_start_s = 0.0
        self.active_keymap = km.MC02_DEFAULT
        self.active_profile_idx: int = proto.PRIMARY_DEFAULT_PROFILE_IDX
        self.config_version: int = 0x20261218
        self.buzzer_muted: bool = False
        self.buzzer_playing: bool = False
        self.buzzer_last_tone: int = 0
        self.precrouch_enabled: bool = True
        self.precrouch_ramp_ms: int = proto.PRECROUCH_RAMP_MS_DEFAULT
        self.precrouch_max_tau_cnm: int = proto.PRECROUCH_MAX_TAU_CNM_DEFAULT
        self.precrouch_ff_scale_pct: int = proto.PRECROUCH_FF_SCALE_PCT_DEFAULT
        self.precrouch_timeout_ms: int = proto.PRECROUCH_TIMEOUT_MS_DEFAULT
        self.hip_comp: dict[int, list[int]] = {k: list(v) for k, v in proto.HIP_COMP_DEFAULTS.items()}
        self.wheel_gain_pct: int = proto.WHEEL_TUNE_GAIN_DEFAULT
        self.dqw_obs_scale_pct: int = proto.WHEEL_TUNE_DQW_DEFAULT
        self.fir_alpha_pct: int = proto.WHEEL_TUNE_FIR_DEFAULT
        self.pitch_bias_cdeg: int = proto.WHEEL_TUNE_PITCH_BIAS_DEFAULT
        self.wheel_tune_modified: bool = False
        self.hip_offsets_mrad: List[int] = [round(v * 1000.0) for v in proto.PRESET_HIP_OFFSETS_RAD]
        self.teleop_max_vx: float = proto.TELEOP_DEFAULT_VX_MPS
        self.teleop_max_wz: float = proto.TELEOP_DEFAULT_WZ_RAD_S
        self.teleop_max_dz: float = proto.TELEOP_DEFAULT_DZ_M
        self.simulate_start_feedback_race_count: int = 0
        self._pending_start_feedback_fails: int = 0
        self._cli_tx_buf: str = ""
        self._t0 = time.monotonic()
        self._seq = 0
        self._bridge_seq = 0
        self._cli_seq = 0

    def reset_clock(self) -> None:
        self._t0 = time.monotonic()
        self._seq = 0
        self._bridge_seq = 0
        self._cli_seq = 0
        self.active_start_s = 0.0
        self.recovery_active = False
        self.timed_run_end_s = 0.0

    def set_scenario(self, scenario: str) -> None:
        if scenario in ("nominal", "step", "limit", "v63_mcu"):
            self.scenario = scenario
            self.emit_cli_line(f"[SIM] scenario -> {scenario}\r\n")

    def emit_cli_line(self, text: str) -> None:
        raw = text.encode("utf-8", errors="replace")
        for i in range(0, len(raw), 57):
            chunk = raw[i : i + 57]
            frame = proto.encode_cli_chunk(self._cli_seq & 0xFF, chunk)
            self._cli_seq = (self._cli_seq + 1) & 0xFF
            self._on_wire(frame)

    def inject_cli_sample(self, kind: str) -> None:
        if kind == "fdcan_ok":
            self.emit_cli_line("FDCAN1: 共 42 幀 | TEC=0 REC=0 LEC=7 BO=0 EP=0 EW=0 TxFree=3\r\n")
            self.emit_cli_line("FDCAN2: 共 18 幀 | TEC=1 REC=0 LEC=0 BO=0 EP=0 EW=0 TxFree=3\r\n")
        elif kind == "fdcan_warn":
            self.emit_cli_line("FDCAN1: 共 9 幀 | TEC=112 REC=24 LEC=3 BO=0 EP=1 EW=1 TxFree=1\r\n")
        elif kind == "utf8_split":
            long_cn = "MC02 無線終端跨分片測試：底盤閉鏈運動學 [O-A-C-E-F-Q-K-W] 正常運行中，PWM/FOC 電機溫度與母線電流穩態監測完畢。\r\n"
            self.emit_cli_line(long_cn)
        elif kind == "rl_profile":
            self.emit_cli_line("[MC02] rl profile p2 -> standup=RlUnifiedFull model=kFullVehicle(145D) torque=60%\r\n")
            self.emit_cli_line("[MC02] rl status -> mode=0 fault=0 imu=1 hips=0x0F wheels=0x03 q_lim=0.80 tau=18.0/4.1633Nm\r\n")
        elif kind == "rl_dump":
            dump_obj = {
                "profile": "p2",
                "profile_default_s": 6,
                "standup_mode": self.standup_mode,
                "last_fault": 0,
                "rl_fault": 0,
                "stop_incomplete": False,
                "disable_tx_fails": 0,
            }
            self.emit_cli_line(json.dumps(dump_obj, separators=(",", ":")) + "\r\n")
        else:
            self.emit_cli_line("[FAULT] IMU gyro variance exceeded guard threshold during bench disturbance\r\n")

    def step(self) -> None:
        now = time.monotonic()
        t_sec = now - self._t0
        uptime_ms = int(t_sec * 1000.0)

        if 0.0 < self.timed_run_end_s <= now:
            self.timed_run_end_s = 0.0
            self.armed = False
        if self.recovery_active and (now - self.recovery_start_s) >= 2.4:
            self.recovery_active = False

        in_timed = self.timed_run_end_s > now
        deadman = self.armed and not in_timed and not self.recovery_active and ((int(t_sec) // 4) % 2 == 0)
        active = self.recovery_active or (self.armed and (in_timed or deadman))

        if active and not self.recovery_active:
            if self.active_start_s <= 0.0:
                self.active_start_s = now
        else:
            self.active_start_s = 0.0

        if self.recovery_active:
            standup_phase = proto.STANDUP_PHASE_RECOVERY
            handoff_dwell_ms = 0
            blend_weight_pct = 0
        elif not active:
            standup_phase = proto.STANDUP_PHASE_IDLE
            handoff_dwell_ms = 0
            blend_weight_pct = 0
        else:
            elapsed_ms = int((now - self.active_start_s) * 1000.0)
            if self.standup_mode in (
                proto.STANDUP_MODE_RL_UNIFIED_HEADLESS,
                proto.STANDUP_MODE_RL_UNIFIED_FULL,
                proto.STANDUP_MODE_LEGACY_DIRECT,
            ):
                if elapsed_ms < 300:
                    standup_phase = proto.STANDUP_PHASE_RAMP
                    handoff_dwell_ms = 0
                    blend_weight_pct = 0
                else:
                    standup_phase = proto.STANDUP_PHASE_RL_ACTIVE
                    handoff_dwell_ms = 300
                    blend_weight_pct = 100
            else:
                if elapsed_ms < 1150:
                    standup_phase = proto.STANDUP_PHASE_RAMP
                    handoff_dwell_ms = 0
                    blend_weight_pct = 0
                elif elapsed_ms < 1450:
                    standup_phase = proto.STANDUP_PHASE_GATE_HOLD
                    handoff_dwell_ms = min(300, max(0, elapsed_ms - 1150))
                    blend_weight_pct = 0
                elif elapsed_ms < 1650:
                    standup_phase = proto.STANDUP_PHASE_BLEND
                    handoff_dwell_ms = 300
                    blend_weight_pct = min(100, max(0, ((elapsed_ms - 1450) * 100) // 200))
                else:
                    standup_phase = proto.STANDUP_PHASE_RL_ACTIVE
                    handoff_dwell_ms = 300
                    blend_weight_pct = 100

        rec_prog = min(1.0, max(0.0, (now - self.recovery_start_s) / 2.4)) if self.recovery_active else 1.0
        disturbance = 0.28 * math.sin(t_sec * 3.1) if self.scenario == "step" and (int(t_sec) % 6) < 2 else 0.0
        if self.recovery_active:
            roll_rad = 0.55 * (1.0 - rec_prog) * math.sin(rec_prog * 6.28)
            pitch_rad = 0.85 * (1.0 - rec_prog) * math.cos(rec_prog * 3.14)
        elif active:
            roll_rad = 0.04 * math.sin(t_sec * 1.9) + disturbance * 0.45
            pitch_rad = 0.06 * math.sin(t_sec * 2.6) + disturbance
        else:
            roll_rad = 0.015 * math.sin(t_sec * 0.7) + disturbance * 0.3
            pitch_rad = 0.02 * math.cos(t_sec * 0.8) + disturbance * 0.6

        if active and self.chassis_mode == proto.CHASSIS_MODE_SPIN:
            yaw_rad = ((2.4 * t_sec) % (2.0 * math.pi)) - math.pi
        else:
            yaw_rad = 0.35 * math.sin(t_sec * 0.45)

        q = _euler_to_quat(roll_rad, pitch_rad, yaw_rad)
        up_x = 2.0 * (q[1] * q[3] - q[0] * q[2])
        up_y = 2.0 * (q[2] * q[3] + q[0] * q[1])
        up_z = 1.0 - 2.0 * (q[1] * q[1] + q[2] * q[2])

        crouch_bias = -0.18 if self.chassis_mode == proto.CHASSIS_MODE_CROUCH else 0.0
        if self.scenario == "limit":
            squat_wave = 0.30 * math.sin(t_sec * 1.5)
        else:
            squat_wave = (0.14 * math.sin(t_sec * 2.1) if active else 0.04 * math.sin(t_sec * 0.9)) + crouch_bias

        q_hip = (
            0.425 + squat_wave,
            -0.225 - squat_wave * 0.85,
            0.425 + squat_wave,
            -0.225 - squat_wave * 0.85,
        )
        q_hip_tgt = (
            0.425 + squat_wave * 1.04,
            -0.225 - squat_wave * 0.88,
            0.425 + squat_wave * 1.04,
            -0.225 - squat_wave * 0.88,
        )
        dq_scale = 1.0 if active else 0.25
        dq_hip = (
            0.29 * math.cos(t_sec * 2.1) * dq_scale,
            -0.25 * math.cos(t_sec * 2.1) * dq_scale,
            0.29 * math.cos(t_sec * 2.1) * dq_scale,
            -0.25 * math.cos(t_sec * 2.1) * dq_scale,
        )
        p_raw = tuple(
            self.hip_offsets_mrad[i] / 1000.0 + proto.HIP_SIGNS[i] * q_hip[i] for i in range(4)
        )
        if active:
            tau_hip = (
                (5.2 + 1.8 * math.sin(t_sec * 2.1)) * self.torque_scale,
                (-5.7 - 1.9 * math.sin(t_sec * 2.1)) * self.torque_scale,
                (5.2 + 1.7 * math.sin(t_sec * 2.1)) * self.torque_scale,
                (-5.7 - 1.8 * math.sin(t_sec * 2.1)) * self.torque_scale,
            )
        else:
            tau_hip = (0.0, 0.0, 0.0, 0.0)

        wheel_base = (
            4.8 * math.cos(t_sec * 2.6) + (self.timed_vx * 10.0 if in_timed else 0.0)
            if active
            else 0.4 * math.sin(t_sec * 1.4)
        )
        dq_wheel = (wheel_base, wheel_base - 0.6 * math.sin(t_sec * 1.1))
        tau_wheel = (
            (0.85 * math.sin(t_sec * 2.6) * self.torque_scale, 0.82 * math.sin(t_sec * 2.6) * self.torque_scale)
            if active
            else (0.0, 0.0)
        )

        s_flags = (
            proto.TLM_STATUS_IMU_ONLINE
            | proto.TLM_STATUS_HIPS_ONLINE
            | proto.TLM_STATUS_WHEELS_ONLINE
            | proto.TLM_STATUS_DS5_ONLINE
        )
        if self.armed:
            s_flags |= proto.TLM_STATUS_ARMED
        if active:
            s_flags |= proto.TLM_STATUS_HW_ENABLED
        if deadman:
            s_flags |= proto.TLM_STATUS_DS5_DEADMAN
        if self.full_model:
            s_flags |= proto.TLM_STATUS_FULL_MODEL

        c_flags = (
            (((self.left_esc - 1) & 0x03) << proto.TLM_CFG_WL_ESC_SHIFT)
            | (((self.right_esc - 1) & 0x03) << proto.TLM_CFG_WR_ESC_SHIFT)
            | proto.TLM_CFG_PICO_BT_ONLINE
        )
        if self.pure_torque_mit:
            c_flags |= proto.TLM_CFG_PURE_TORQUE
        if self.left_sign < 0:
            c_flags |= proto.TLM_CFG_WL_SIGN_NEG
        if self.right_sign < 0:
            c_flags |= proto.TLM_CFG_WR_SIGN_NEG

        tlm = proto.TelemetryFrame(
            seq=self._seq & 0xFF,
            uptime_ms=uptime_ms,
            rl_mode=2 if active else 0,
            rl_fault=0,
            status_flags=s_flags,
            config_flags=c_flags,
            qw=q[0],
            qx=q[1],
            qy=q[2],
            qz=q[3],
            gyro_rad_s=(
                0.08 * math.cos(t_sec * 1.9),
                0.15 * math.cos(t_sec * 2.6),
                0.15 * math.cos(t_sec * 0.45),
            ),
            acc_mps2=(up_x * 9.81, up_y * 9.81, up_z * 9.81),
            q_hip_rad=q_hip,
            p_hip_raw_rad=p_raw,
            tau_hip_nm=tau_hip,
            dq_wheel_rad_s=dq_wheel,
            tau_wheel_nm=tau_wheel,
            cmd_vx_mps=self.timed_vx if in_timed else (0.35 * math.sin(t_sec * 0.8) if active else 0.0),
            cmd_wz_rad_s=self.timed_wz if in_timed else (2.4 if active and self.chassis_mode == 1 else 0.0),
            cmd_dz_m=self.timed_dz if in_timed else (-0.08 if self.chassis_mode == 3 else 0.0),
            torque_scale_pct=round(self.torque_scale * 100.0),
            imu_axis_code=0,
            loop_hz=500,
            infer_last_us=63 if self.full_model else 57,
            infer_max_us=81 if self.full_model else 73,
            motor_online_mask=0x3F,
            max_motor_temp_c=37 if active else 35,
            ds5_battery=212,
            link_meta=1,
        )
        self._on_wire(proto.encode_telemetry(tlm))

        nominal_l0 = 0.275 if self.chassis_mode == proto.CHASSIS_MODE_CROUCH else 0.362
        l0_l = nominal_l0 + 0.016 * math.sin(t_sec * 2.1)
        l0_r = nominal_l0 + 0.014 * math.sin(t_sec * 2.1 + 0.12)
        v_est = self.timed_vx if in_timed else (0.33 * math.sin(t_sec * 0.8) if active else 0.012 * math.sin(t_sec))
        stagger_mm = abs(3.6 * math.sin(t_sec * 1.4)) if active else (1.2 + 0.4 * abs(math.sin(t_sec * 0.6)))
        bus_i = 5.4 + 2.1 * abs(math.sin(t_sec * 2.1)) * self.torque_scale if active else 1.15 + 0.08 * math.sin(t_sec * 0.9)
        bat_v = 24.4 - bus_i * 0.03
        hip_temp_base = 36 if active else 34
        hip_temp = (hip_temp_base, hip_temp_base + 1, hip_temp_base, min(38, hip_temp_base + 2))
        wheel_temp = (32, 33) if active else (31, 31)

        g_yaw = 0.014 * math.sin(t_sec * 1.1) if self.gimbal_hold_enabled else -yaw_rad * 0.35
        g_pitch = 0.010 * math.cos(t_sec * 1.4) if self.gimbal_hold_enabled else -pitch_rad * 0.75
        g_tau = (
            (0.18 * math.sin(t_sec * 1.6), -0.14 * math.cos(t_sec * 1.9))
            if (self.gimbal_hold_enabled and active)
            else (0.02 * math.sin(t_sec), 0.01 * math.cos(t_sec))
        )
        head_rpy = (
            math.degrees(roll_rad * (0.18 if self.gimbal_hold_enabled else 0.95)),
            math.degrees(pitch_rad * (0.12 if self.gimbal_hold_enabled else 0.95) + g_pitch),
            math.degrees(yaw_rad + g_yaw),
        )
        rl_act = tuple(
            max(-1.0, min(1.0, 0.48 * math.sin(t_sec * (1.7 + i * 0.32) + i * 0.7))) if active else 0.0
            for i in range(6)
        )

        roll_deg = math.degrees(roll_rad)
        pitch_deg = math.degrees(pitch_rad)
        upright = abs(roll_deg) < 20.0 and abs(pitch_deg) < 20.0
        guard_flags = 0
        if abs(pitch_deg) < 18.0:
            guard_flags |= proto.GUARD_PITCH_OK
        if abs(roll_deg) < 18.0:
            guard_flags |= proto.GUARD_ROLL_OK
        if upright:
            guard_flags |= proto.GUARD_GYRO_OK | proto.GUARD_V_EST_OK | proto.GUARD_HIP_NOM_OK
        if stagger_mm < 8.0:
            guard_flags |= proto.GUARD_STAGGER_OK
        if self.gimbal_hold_enabled:
            guard_flags |= proto.GUARD_GIMBAL_HOLD_ACTIVE
        if abs(q_hip[0] - q_hip[1]) > 1.06 or abs(q_hip[2] - q_hip[3]) > 1.06:
            guard_flags |= proto.GUARD_HIP_DIFF_TRIPPED

        if self.emit_ext and self.scenario != "v63_mcu":
            ext = proto.TelemetryExtFrame(
                seq=self._seq & 0xFF,
                uptime_ms=uptime_ms,
                dq_hip_rad_s=dq_hip,
                q_hip_target_rad=q_hip_tgt,
                hip_temp_c=hip_temp,
                wheel_temp_c=wheel_temp,
                hip_fault_state=(0, 0, 0, 0),
                gimbal_yaw_rad=g_yaw,
                gimbal_pitch_rad=g_pitch,
                gimbal_dyaw_rad_s=0.016 * math.cos(t_sec * 1.1),
                gimbal_dpitch_rad_s=-0.014 * math.sin(t_sec * 1.4),
                gimbal_tau_nm=g_tau,
                head_imu_rpy_deg=head_rpy,
                rl_action=rl_act,
                l0_m=(l0_l, l0_r),
                v_est_mps=v_est,
                stagger_mm=stagger_mm,
                battery_v=bat_v,
                bus_current_a=bus_i,
                handoff_dwell_ms=handoff_dwell_ms,
                standup_mode=self.standup_mode,
                standup_phase=standup_phase,
                chassis_mode=self.chassis_mode,
                blend_weight_pct=blend_weight_pct,
                guard_flags=guard_flags,
                active_keymap_id=self.active_keymap.preset_id,
                active_keymap_hash=self.active_keymap.compute_hash(),
            )
            self._on_wire(proto.encode_telemetry_ext(ext))

        if self._seq % 5 == 0:
            b_flags = (
                proto.BRIDGE_FLAG_BT_CONNECTED
                | proto.BRIDGE_FLAG_MC02_ALIVE
                | proto.BRIDGE_FLAG_WIFI_AP_UP
            )
            if deadman:
                b_flags |= proto.BRIDGE_FLAG_DEADMAN_L1
            if self.mac_locked:
                b_flags |= proto.BRIDGE_FLAG_MAC_LOCKED

            slot = int(t_sec / 0.4) % 18
            cycle_btn = {
                2: proto.BTN_TRIANGLE,
                5: proto.BTN_CIRCLE,
                8: proto.BTN_CROSS,
                11: proto.BTN_SQUARE,
                14: proto.BTN_R1,
                17: proto.BTN_UP,
            }.get(slot, 0)
            ds5_btns = (proto.BTN_L1 if deadman else 0) | cycle_btn
            st = proto.BridgeStatusFrame(
                seq=self._bridge_seq & 0xFF,
                pico_uptime_ms=uptime_ms,
                bridge_flags=b_flags,
                ds5_battery=212,
                ds5_mac="E8:47:3A:91:C2:15",
                lx=max(-1.0, min(1.0, 0.24 * math.sin(t_sec * 1.1))),
                ly=max(-1.0, min(1.0, 0.55 * math.sin(t_sec * 0.8) if deadman else 0.18 * math.cos(t_sec * 0.55))),
                rx=max(-1.0, min(1.0, 0.36 * math.cos(t_sec * 0.9))),
                ry=max(-1.0, min(1.0, 0.20 * math.sin(t_sec * 0.7))),
                l2=max(0.0, min(1.0, 0.48 + 0.45 * math.sin(t_sec * 0.65))),
                r2=max(0.0, min(1.0, 0.48 + 0.45 * math.cos(t_sec * 0.75))),
                buttons=ds5_btns,
                mc02_rx_frames_lo=self._seq & 0xFFFF,
                uart_tx_frames_lo=(self._seq * 2) & 0xFFFF,
            )
            self._bridge_seq = (self._bridge_seq + 1) & 0xFF
            self._on_wire(proto.encode_bridge_status(st))

        if self._seq == 5:
            self.emit_cli_line("[MC02] Booted RL wheel-leg controller v3.0 (500Hz inner / 50Hz AI)\r\n")
            self.emit_cli_line("FDCAN1: 共 16 幀 | TEC=0 REC=0 LEC=7 BO=0 EP=0 EW=0 TxFree=3\r\n")
        elif self._seq > 0 and self._seq % 150 == 0:
            self.emit_cli_line(
                f"FDCAN1: 共 50 幀 | TEC=0 REC=0 LEC=7 BO=0 EP=0 EW=0 TxFree=3 | vEst={v_est:.2f}\r\n"
            )
        elif self._seq > 0 and self._seq % 250 == 0:
            self.emit_cli_line(
                f"[MC02] 策略遙測快照: standup={proto.standup_mode_code(self.standup_mode)} mode={proto.chassis_mode_label(self.chassis_mode)} bat={bat_v:.2f}V\r\n"
            )

        self._seq = (self._seq + 1) & 0xFFFF

    def handle_upstream(self, raw: bytes) -> None:
        if len(raw) < 3 or raw[0] != proto.SOF0 or raw[1] != proto.SOF1:
            return
        msg_type = raw[2]
        if msg_type == proto.MSG_KEYMAP_CFG_UP:
            if len(raw) < proto.SIZE_KEYMAP_CFG:
                return
            seq = raw[3]
            parsed = km.GamepadProfile.from_wire_frame(raw, km.TEAM_PRESETS)
            if parsed is None:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, proto.ACT_PICO_GET_KEYMAP, proto.ACK_ERR_INVALID_ARG)))
                return
            self.active_keymap = parsed
            down = parsed.encode_wire_frame(proto.MSG_KEYMAP_CFG_DOWN, seq)
            self._on_wire(down)
            h = parsed.compute_hash()
            signed_h = h - 65536 if h >= 32768 else h
            self._on_wire(
                proto.encode_ack(
                    proto.AckFrame(
                        seq=seq,
                        cmd_id=proto.ACT_PICO_GET_KEYMAP,
                        status=proto.ACK_OK,
                        result_i16=(parsed.preset_id, signed_h, 1 if parsed.persist_to_flash else 0, 0),
                        detail_u32=h,
                    )
                )
            )
            self.emit_cli_line(f"[PICO] 鍵位已更新 preset={parsed.preset_id} hash=0x{h:04X}\r\n")
            return

        if msg_type == proto.MSG_CLI_TX_UP:
            chunk = proto.decode_cli_tx_chunk(raw)
            if chunk is None:
                return
            text = chunk.data.decode("utf-8", errors="replace")
            self._cli_tx_buf += text
            while "\n" in self._cli_tx_buf or "\r" in self._cli_tx_buf:
                idx_n = self._cli_tx_buf.find("\n")
                idx_r = self._cli_tx_buf.find("\r")
                cuts = [i for i in (idx_n, idx_r) if i >= 0]
                cut = min(cuts)
                line = self._cli_tx_buf[:cut].strip()
                self._cli_tx_buf = self._cli_tx_buf[cut + 1 :].lstrip("\r\n")
                if not line:
                    continue
                self.emit_cli_line(f"> {line}\r\n")
                if line == "rl status":
                    self.emit_cli_line(
                        f"[MC02] rl status -> profile=p{self.active_profile_idx} standup={proto.standup_mode_code(self.standup_mode)} armed={int(self.armed)} fault=0\r\n"
                    )
                elif line == "rl dump":
                    prof_obj = proto.GROUND_PROFILES[self.active_profile_idx]
                    dump_obj = {
                        "profile": f"p{self.active_profile_idx}",
                        "profile_default_s": prof_obj["duration_s"],
                        "standup_mode": self.standup_mode,
                        "last_fault": 0,
                        "rl_fault": 0,
                        "stop_incomplete": False,
                        "disable_tx_fails": 0,
                    }
                    self.emit_cli_line(json.dumps(dump_obj) + "\r\n")
                elif line.startswith("rl profile p"):
                    suffix = line[len("rl profile p") :].strip()
                    if suffix.isdigit() and 0 <= int(suffix) <= proto.SAFE_PROFILE_MAX:
                        pidx = int(suffix)
                        prof_obj = proto.GROUND_PROFILES[pidx]
                        self.active_profile_idx = pidx
                        self.standup_mode = int(prof_obj["standup_mode"])
                        self.torque_scale = float(prof_obj["torque_scale"])
                        self.emit_cli_line(
                            f"[MC02] rl profile p{pidx} ({prof_obj['name']}) -> standup={proto.standup_mode_code(self.standup_mode)}\r\n"
                        )
            return

        if msg_type != proto.MSG_APP_CMD_UP:
            return
        cmd = proto.decode_app_command(raw)
        if cmd is None:
            return
        seq = int(cmd["seq"])  # type: ignore[arg-type]
        cmd_id = int(cmd["cmd_id"])  # type: ignore[arg-type]
        arg_u8 = int(cmd["arg_u8"])  # type: ignore[arg-type]
        arg_i16: List[int] = cmd["arg_i16"]  # type: ignore[assignment]
        arg_f32: List[float] = cmd["arg_f32"]  # type: ignore[assignment]

        if cmd_id == proto.ACT_PICO_GET_KEYMAP:
            self._on_wire(self.active_keymap.encode_wire_frame(proto.MSG_KEYMAP_CFG_DOWN, seq))
            h = self.active_keymap.compute_hash()
            signed_h = h - 65536 if h >= 32768 else h
            self._on_wire(
                proto.encode_ack(
                    proto.AckFrame(seq, cmd_id, proto.ACK_OK, (self.active_keymap.preset_id, signed_h, 0, 0), h)
                )
            )
            return

        if cmd_id == proto.ACT_EMERGENCY_STOP:
            self.armed = False
            self.recovery_active = False
            self.timed_run_end_s = 0.0
            self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_OK)))
            self.emit_cli_line("[MC02] E-STOP triggered -> outputs disarmed\r\n")
        elif cmd_id in proto.DEPRECATED_ACT_IDS or cmd_id in proto.RETIRED_ACT_IDS:
            self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_UNSUPPORTED)))
        elif cmd_id == proto.ACT_PING_SENSORS:
            if raw[5:26] != b"\x00" * 21:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                return
            self._on_wire(
                proto.encode_ack(
                    proto.AckFrame(
                        seq,
                        cmd_id,
                        proto.ACK_OK,
                        tuple(self.hip_offsets_mrad),
                        detail_u32=0x3F,
                        reserved_u32=0,
                    )
                )
            )
        elif cmd_id == proto.ACT_SET_HIP_ZERO_CUSTOM:
            if arg_u8 != 0 or raw[14:26] != b"\x00" * 12:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                return
            if any(not (-proto.HIP_ZERO_CUSTOM_LIMIT_MRAD <= int(v) <= proto.HIP_ZERO_CUSTOM_LIMIT_MRAD) for v in arg_i16):
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                return
            if self.armed:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_ARMED)))
                return
            self.hip_offsets_mrad = [int(arg_i16[i]) for i in range(4)]
            self.config_version += 1
            self._on_wire(
                proto.encode_ack(
                    proto.AckFrame(
                        seq,
                        cmd_id,
                        proto.ACK_OK,
                        tuple(self.hip_offsets_mrad),
                        detail_u32=self.config_version,
                        reserved_u32=proto.HIP_ZERO_CUSTOM_RSV_FLASH_OK,
                    )
                )
            )
        elif cmd_id == proto.ACT_SET_MODEL_AND_MIT:
            if self.armed:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_ARMED)))
                return
            model_kind, mit_target, standup_target = proto.resolve_standup_from_0x09(arg_u8)
            self.full_model = model_kind != 0
            self.pure_torque_mit = mit_target != 0
            self.standup_mode = standup_target
            self._on_wire(
                proto.encode_ack(
                    proto.AckFrame(
                        seq,
                        cmd_id,
                        proto.ACK_OK,
                        (model_kind, mit_target, standup_target, 0),
                    )
                )
            )
        elif cmd_id == proto.ACT_SET_TORQUE_SCALE:
            self.torque_scale = max(0.0, min(1.0, float(arg_f32[0])))
            self._on_wire(
                proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_OK, (round(self.torque_scale * 100.0), 0, 0, 0)))
            )
        elif cmd_id == proto.ACT_SET_TELEOP_LIMITS:
            try:
                vx, wz, dz = proto.clamp_teleop_limits(arg_f32[0], arg_f32[1], arg_f32[2])
            except ValueError:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                return
            self.teleop_max_vx = vx
            self.teleop_max_wz = wz
            self.teleop_max_dz = dz
            if self.simulate_start_feedback_race_count > 0:
                self._pending_start_feedback_fails = self.simulate_start_feedback_race_count
            self._on_wire(
                proto.encode_ack(
                    proto.AckFrame(
                        seq,
                        cmd_id,
                        proto.ACK_OK,
                        (round(vx * 100.0), round(wz * 100.0), round(dz * 1000.0), 0),
                    )
                )
            )
        elif cmd_id == proto.ACT_ARM_TELEOP:
            if arg_u8 != 0 and self._pending_start_feedback_fails > 0:
                self._pending_start_feedback_fails -= 1
                self._on_wire(
                    proto.encode_ack(
                        proto.AckFrame(
                            seq,
                            cmd_id,
                            proto.ACK_ERR_NOT_STATIONARY,
                            (proto.RL_FAULT_START_FEEDBACK, 0, 0, 0),
                        )
                    )
                )
                return
            self.armed = arg_u8 != 0
            if not self.armed:
                self.timed_run_end_s = 0.0
            self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_OK, (int(self.armed), 0, 0, 0))))
        elif cmd_id == proto.ACT_TIMED_RUN:
            if self.armed:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_ARMED)))
                return
            dur = max(500, min(15000, int(arg_i16[0])))
            self.timed_vx = float(arg_f32[0])
            self.timed_wz = float(arg_f32[1])
            self.timed_dz = float(arg_f32[2])
            self.timed_run_end_s = time.monotonic() + (dur / 1000.0)
            self.armed = True
            self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_OK, (dur, 0, 0, 0))))
        elif cmd_id == proto.ACT_RUN_BENCHMARK:
            if self.armed:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_ARMED)))
                return
            res = (56, 63, 79, arg_i16[0]) if self.full_model else (51, 57, 72, arg_i16[0])
            self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_OK, res)))
        elif cmd_id == proto.ACT_SET_STANDUP_MODE:
            if not (0 <= arg_u8 <= proto.STANDUP_MODE_MAX):
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                return
            self.standup_mode = arg_u8
            if arg_u8 in (proto.STANDUP_MODE_RL_UNIFIED_FULL, proto.STANDUP_MODE_LQR_TO_RL_FULL):
                self.full_model = True
            elif arg_u8 in (proto.STANDUP_MODE_RL_UNIFIED_HEADLESS, proto.STANDUP_MODE_LQR_HEADLESS):
                self.full_model = False
            self.gimbal_hold_enabled = arg_i16[0] != 0
            self._on_wire(
                proto.encode_ack(
                    proto.AckFrame(
                        seq,
                        cmd_id,
                        proto.ACK_OK,
                        (self.standup_mode, int(self.full_model), 0, 0),
                    )
                )
            )
        elif cmd_id == proto.ACT_TRIGGER_RECOVERY:
            if not self.emit_ext or self.scenario == "v63_mcu":
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_UNSUPPORTED)))
                return
            if arg_u8 != 0:
                self.recovery_active = True
                self.recovery_start_s = time.monotonic()
                self.armed = True
            else:
                self.recovery_active = False
            self._on_wire(
                proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_OK, (int(self.recovery_active), 0, 0, 0)))
            )
        elif cmd_id == proto.ACT_SET_CHASSIS_MODE:
            if not self.emit_ext or self.scenario == "v63_mcu":
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_UNSUPPORTED)))
                return
            if not (0 <= arg_u8 <= 3):
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                return
            self.chassis_mode = arg_u8
            self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_OK, (self.chassis_mode, 0, 0, 0))))
        elif cmd_id == proto.ACT_SET_SAFE_PROFILE:
            if raw[6:26] != b"\x00" * 20:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                return
            if arg_u8 == proto.SAFE_PROFILE_QUERY:
                pass
            elif 0 <= arg_u8 <= proto.SAFE_PROFILE_MAX:
                if self.armed:
                    self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_ARMED)))
                    return
                prof_obj = proto.GROUND_PROFILES[arg_u8]
                self.active_profile_idx = arg_u8
                self.standup_mode = int(prof_obj["standup_mode"])
                self.torque_scale = float(prof_obj["torque_scale"])
                self.precrouch_enabled = (arg_u8 != 1)
                self.config_version += 1
            else:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                return
            prof_obj = proto.GROUND_PROFILES[self.active_profile_idx]
            hip_c = round(float(prof_obj["hip_limit_nm"]) * 100.0)
            whl_c = round(float(prof_obj["wheel_limit_nm"]) * 100.0)
            start_tilt_cdeg = round(float(prof_obj["start_tilt_deg"]) * 100.0)
            run_tilt_cdeg = round(float(prof_obj["run_tilt_deg"]) * 100.0)
            rsv = (start_tilt_cdeg & 0xFFFF) | ((run_tilt_cdeg & 0xFFFF) << 16)
            self._on_wire(
                proto.encode_ack(
                    proto.AckFrame(
                        seq,
                        cmd_id,
                        proto.ACK_OK,
                        (self.active_profile_idx, self.standup_mode, hip_c, whl_c),
                        detail_u32=self.config_version,
                        reserved_u32=rsv,
                    )
                )
            )
        elif cmd_id == proto.ACT_SET_BUZZER_CFG:
            if arg_u8 in (proto.BUZZER_OP_QUERY, proto.BUZZER_OP_UNMUTE, proto.BUZZER_OP_MUTE_STOP):
                if raw[6:26] != b"\x00" * 20:
                    self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                    return
                if arg_u8 == proto.BUZZER_OP_UNMUTE:
                    self.buzzer_muted = False
                elif arg_u8 == proto.BUZZER_OP_MUTE_STOP:
                    self.buzzer_muted = True
                    self.buzzer_playing = False
            elif arg_u8 == proto.BUZZER_OP_TEST_TONE:
                if raw[8:26] != b"\x00" * 18 or not (0 <= arg_i16[0] <= proto.BUZZER_TONE_MAX):
                    self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                    return
                if self.armed:
                    self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_ARMED)))
                    return
                self.buzzer_last_tone = int(arg_i16[0])
                self.buzzer_playing = not self.buzzer_muted
            else:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                return
            self._on_wire(
                proto.encode_ack(
                    proto.AckFrame(
                        seq,
                        cmd_id,
                        proto.ACK_OK,
                        (int(self.buzzer_muted), int(self.buzzer_playing), self.buzzer_last_tone, proto.BUZZER_TIER_NPWM),
                    )
                )
            )
        elif cmd_id == proto.ACT_SET_PRECROUCH_CFG:
            if raw[14:26] != b"\x00" * 12:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                return
            if arg_u8 == proto.PRECROUCH_OP_QUERY:
                if raw[6:26] != b"\x00" * 20:
                    self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                    return
            elif arg_u8 == proto.PRECROUCH_OP_DISABLE:
                if raw[6:26] != b"\x00" * 20:
                    self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                    return
                if self.armed:
                    self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_ARMED)))
                    return
                self.precrouch_enabled = False
            elif arg_u8 == proto.PRECROUCH_OP_ENABLE:
                r_ms, t_cnm, ff_pct, to_ms = (int(arg_i16[k]) for k in range(4))
                valid_r = r_ms == 0 or (proto.PRECROUCH_RAMP_MS_MIN <= r_ms <= proto.PRECROUCH_RAMP_MS_MAX)
                valid_t = t_cnm == 0 or (proto.PRECROUCH_MAX_TAU_CNM_MIN <= t_cnm <= proto.PRECROUCH_MAX_TAU_CNM_MAX)
                valid_ff = proto.PRECROUCH_FF_SCALE_PCT_MIN <= ff_pct <= proto.PRECROUCH_FF_SCALE_PCT_MAX
                valid_to = to_ms == 0 or (proto.PRECROUCH_TIMEOUT_MS_MIN <= to_ms <= proto.PRECROUCH_TIMEOUT_MS_MAX)
                if not (valid_r and valid_t and valid_ff and valid_to):
                    self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                    return
                if self.armed:
                    self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_ARMED)))
                    return
                self.precrouch_enabled = True
                if r_ms != 0:
                    self.precrouch_ramp_ms = r_ms
                if t_cnm != 0:
                    self.precrouch_max_tau_cnm = t_cnm
                if ff_pct != 0:
                    self.precrouch_ff_scale_pct = ff_pct
                if to_ms != 0:
                    self.precrouch_timeout_ms = to_ms
            else:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                return
            self._on_wire(
                proto.encode_ack(
                    proto.AckFrame(
                        seq,
                        cmd_id,
                        proto.ACK_OK,
                        (
                            self.precrouch_ramp_ms,
                            self.precrouch_max_tau_cnm,
                            self.precrouch_ff_scale_pct,
                            self.precrouch_timeout_ms,
                        ),
                        detail_u32=self.config_version,
                        reserved_u32=1 if self.precrouch_enabled else 0,
                    )
                )
            )
        elif cmd_id == proto.ACT_SET_WHEEL_TUNE_CFG:
            if raw[14:26] != b"\x00" * 12:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                return
            if arg_u8 == proto.WHEEL_TUNE_OP_QUERY:
                if raw[6:26] != b"\x00" * 20:
                    self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                    return
            elif arg_u8 == proto.WHEEL_TUNE_OP_RESET:
                if raw[6:26] != b"\x00" * 20:
                    self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                    return
                if self.armed:
                    self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_ARMED)))
                    return
                self.wheel_gain_pct = proto.WHEEL_TUNE_GAIN_DEFAULT
                self.dqw_obs_scale_pct = proto.WHEEL_TUNE_DQW_DEFAULT
                self.fir_alpha_pct = proto.WHEEL_TUNE_FIR_DEFAULT
                self.pitch_bias_cdeg = proto.WHEEL_TUNE_PITCH_BIAS_DEFAULT
                self.wheel_tune_modified = False
                self.config_version += 1
            elif arg_u8 == proto.WHEEL_TUNE_OP_APPLY:
                g_pct, dqw_pct, fir_pct, pb_cdeg = (int(arg_i16[k]) for k in range(4))
                valid_g = g_pct == proto.WHEEL_TUNE_UNCHANGED_I16 or (
                    proto.WHEEL_TUNE_GAIN_MIN <= g_pct <= proto.WHEEL_TUNE_GAIN_MAX
                )
                valid_dqw = dqw_pct in (proto.WHEEL_TUNE_UNCHANGED_I16, 0) or (
                    proto.WHEEL_TUNE_DQW_MIN <= dqw_pct <= proto.WHEEL_TUNE_DQW_MAX
                )
                valid_fir = fir_pct == proto.WHEEL_TUNE_UNCHANGED_I16 or (
                    proto.WHEEL_TUNE_FIR_MIN <= fir_pct <= proto.WHEEL_TUNE_FIR_MAX
                )
                valid_pb = pb_cdeg == proto.WHEEL_TUNE_PITCH_UNCHANGED or (
                    proto.WHEEL_TUNE_PITCH_BIAS_MIN <= pb_cdeg <= proto.WHEEL_TUNE_PITCH_BIAS_MAX
                )
                if not (valid_g and valid_dqw and valid_fir and valid_pb):
                    self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                    return
                if self.armed:
                    self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_ARMED)))
                    return
                if g_pct != proto.WHEEL_TUNE_UNCHANGED_I16:
                    self.wheel_gain_pct = g_pct
                if dqw_pct not in (proto.WHEEL_TUNE_UNCHANGED_I16, 0):
                    self.dqw_obs_scale_pct = dqw_pct
                if fir_pct != proto.WHEEL_TUNE_UNCHANGED_I16:
                    self.fir_alpha_pct = fir_pct
                if pb_cdeg != proto.WHEEL_TUNE_PITCH_UNCHANGED:
                    self.pitch_bias_cdeg = pb_cdeg
                self.wheel_tune_modified = (
                    self.wheel_gain_pct != proto.WHEEL_TUNE_GAIN_DEFAULT
                    or self.dqw_obs_scale_pct != proto.WHEEL_TUNE_DQW_DEFAULT
                    or self.fir_alpha_pct != proto.WHEEL_TUNE_FIR_DEFAULT
                    or self.pitch_bias_cdeg != proto.WHEEL_TUNE_PITCH_BIAS_DEFAULT
                )
                self.config_version += 1
            else:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                return
            self._on_wire(
                proto.encode_ack(
                    proto.AckFrame(
                        seq,
                        cmd_id,
                        proto.ACK_OK,
                        (
                            self.wheel_gain_pct,
                            self.dqw_obs_scale_pct,
                            self.fir_alpha_pct,
                            self.pitch_bias_cdeg,
                        ),
                        detail_u32=self.config_version,
                        reserved_u32=proto.WHEEL_TUNE_FLAG_MODIFIED if self.wheel_tune_modified else 0,
                    )
                )
            )
        elif cmd_id == proto.ACT_SET_HIP_COMP:
            if raw[14:26] != b"\x00" * 12 or not (0 <= arg_u8 <= 3):
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                return
            if raw[6:14] != b"\x00" * 8:
                kp, ff, coul, max_t = (int(arg_i16[k]) for k in range(4))
                if not (
                    proto.HIP_COMP_KP_MIN <= kp <= proto.HIP_COMP_KP_MAX
                    and proto.HIP_COMP_FF_MIN <= ff <= proto.HIP_COMP_FF_MAX
                    and proto.HIP_COMP_COULOMB_MIN <= coul <= proto.HIP_COMP_COULOMB_MAX
                    and proto.HIP_COMP_MAX_TAU_MIN <= max_t <= proto.HIP_COMP_MAX_TAU_MAX
                ):
                    self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                    return
                if self.armed:
                    self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_ARMED)))
                    return
                self.hip_comp[arg_u8] = [kp, ff, coul, max_t]
                self.config_version += 1
            vals = self.hip_comp[arg_u8]
            self._on_wire(
                proto.encode_ack(
                    proto.AckFrame(
                        seq,
                        cmd_id,
                        proto.ACK_OK,
                        (vals[0], vals[1], vals[2], vals[3]),
                        detail_u32=self.config_version,
                        reserved_u32=arg_u8,
                    )
                )
            )
        elif cmd_id == proto.ACT_PICO_GET_VERSION:
            if raw[5:26] != b"\x00" * 21:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
                return
            caps = proto.PICO_CAP_CLI_0X05 | proto.PICO_CAP_PROFILE_0X18
            self._on_wire(
                proto.encode_ack(
                    proto.AckFrame(
                        seq,
                        cmd_id,
                        proto.ACK_OK,
                        (3, 3, 0, 2),
                        detail_u32=0x62B88361,
                        reserved_u32=caps,
                    )
                )
            )
        elif cmd_id == proto.ACT_PICO_ENTER_BOOTSEL:
            if arg_u8 == proto.PICO_BOOTSEL_MAGIC:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_OK)))
                self.emit_cli_line("[PICO] BOOTSEL requested (0xB0) — Demo mode skips USB reboot\r\n")
            else:
                self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_INVALID_ARG)))
        elif cmd_id == proto.ACT_PICO_RUMBLE_LED_TEST:
            self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_OK, tuple(arg_i16[:4]))))
        elif cmd_id == proto.ACT_PICO_LOCK_DS5_MAC:
            self.mac_locked = arg_u8 != 0
            self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_OK, (int(self.mac_locked), 0, 0, 0))))
        elif cmd_id == proto.ACT_PICO_FORGET_BT_KEYS:
            self.mac_locked = False
            self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_OK)))
        else:
            self._on_wire(proto.encode_ack(proto.AckFrame(seq, cmd_id, proto.ACK_ERR_UNSUPPORTED)))
