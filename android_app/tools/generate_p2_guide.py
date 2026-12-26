#!/usr/bin/env python3
"""Generate verified offline illustration clips for MC02 stand-up guidance.

Produces android_app/app/src/main/assets/chassis/p2_guide.json with four clips:
  1. calibrate (2400 ms, 121 frames): Belly-grounded vertical-shin 90 deg alignment.
  2. manual    (3200 ms, 161 frames): Asymmetric S-curve +15 cm wheel push to P2 reference.
  3. stand     (3500 ms, 176 frames): Closed-loop MuJoCo rollout of v3b best W8A16 (P2).
  4. stand_p5  (4000 ms, 201 frames): Closed-loop MuJoCo rollout of v3b best W8A16 (P5 LQR->RL).

Run with the MuJoCo venv Python:
  D:\\zhuo\\MC02-Infantry-RL\\recovery\\feasibility\\branch_check\\.venv\\Scripts\\python.exe \\
      android_app/tools/generate_p2_guide.py
"""
from __future__ import annotations

import ctypes as C
import json
import math
import sys
from pathlib import Path
from typing import Dict, List, Tuple

import numpy as np

# External local simulation assets (read-only)
RL_ROOT = Path(r"D:\zhuo\MC02-Infantry-RL")
SIM_EVAL_DIR = Path(r"C:\Users\Administrator\Desktop\MC02_v63_sim\retrain_p2_v3b_eval")
DLL_PATH = SIM_EVAL_DIR / "eval_best.dll"
LEG_DRIVE_DIR = RL_ROOT / "balance_full_vehicle_description" / "scripts"
LEG_DRIVE_JSON = RL_ROOT / "balance_full_vehicle_description" / "config" / "leg_drive.json"
TRAINING_DIR = RL_ROOT / "balance_full_vehicle_description" / "training"
TRAINING_CFG = TRAINING_DIR / "launch_stand_flat_0N_v6_headless.json"

SCRIPT_DIR = Path(__file__).resolve().parent
OUTPUT_PATH = SCRIPT_DIR.parent / "app" / "src" / "main" / "assets" / "chassis" / "p2_guide.json"

WHEEL_RADIUS_M = 0.075
ROLLER_RADIUS_M = 0.015
WHEEL_Y_LEFT = 0.20014064
WHEEL_Y_RIGHT = -0.20064063

# Roller centers in base_link frame (from binding.json)
ROLLERS_BASE = [
    np.array([0.06, 0.05025, -0.178]),
    np.array([0.06, 0.06725, -0.178]),
    np.array([0.06, -0.05025, -0.178]),
    np.array([0.06, -0.06725, -0.178]),
    np.array([-0.06, 0.05025, -0.178]),
    np.array([-0.06, 0.06725, -0.178]),
    np.array([-0.06, -0.05025, -0.178]),
    np.array([-0.06, -0.06725, -0.178]),
    np.array([0.20526, 0.07025, -0.15233]),
    np.array([0.20526, 0.08725, -0.15233]),
    np.array([0.20526, -0.07025, -0.15233]),
    np.array([0.20526, -0.08725, -0.15233]),
    np.array([-0.20526, 0.07025, -0.15233]),
    np.array([-0.20526, 0.10025, -0.15233]),
    np.array([-0.20526, -0.07025, -0.15233]),
    np.array([-0.20526, -0.10025, -0.15233]),
]

# Exact vertical shin calibration angles (K -> W plumb to Z=0, base level, belly rollers touching Z=0)
CAL_Q_LEFT = (0.72388070, 1.18760668)   # (front, rear)
CAL_Q_RIGHT = (0.72389691, 1.18870982)  # (front, rear)

# Exact P2 headless reference angles matching StandupGuideChecks.referenceHips
P2_REF_LEFT = (-0.36950, 0.55903)   # (LF, LR)
P2_REF_RIGHT = (-0.36951, 0.56029)  # (RF, RR)

JOINT_ORDER = [
    "left_rear_hip",
    "left_shin_joint",
    "left_wheel",
    "left_front_hip",
    "left_two_hole_coupler_joint",
    "left_three_hole_rocker_joint",
    "left_upper_tie_joint",
    "right_rear_hip",
    "right_shin_joint",
    "right_wheel",
    "right_front_hip",
    "right_two_hole_coupler_joint",
    "right_three_hole_rocker_joint",
    "right_upper_tie_joint",
]

COLUMNS = [
    "t_ms", "base_x", "base_y", "base_z", "qw", "qx", "qy", "qz",
    *JOINT_ORDER,
    "Lx_body", "Lz_body", "Rx_body", "Rz_body",
]

# Asymmetric ease: fast confident start, long smooth settle (from animation-principles)
def cubic_bezier_ease(u: float, x1: float, y1: float, x2: float, y2: float) -> float:
    u = max(0.0, min(1.0, u))
    if u <= 0.0:
        return 0.0
    if u >= 1.0:
        return 1.0
    lo, hi = 0.0, 1.0
    for _ in range(40):
        mid = 0.5 * (lo + hi)
        omt = 1.0 - mid
        bx = 3.0 * omt * omt * mid * x1 + 3.0 * omt * mid * mid * x2 + mid * mid * mid
        if bx < u:
            lo = mid
        else:
            hi = mid
    t = 0.5 * (lo + hi)
    omt = 1.0 - t
    return 3.0 * omt * omt * t * y1 + 3.0 * omt * t * t * y2 + t * t * t


def quat_normalize(q: np.ndarray) -> np.ndarray:
    q = np.asarray(q, dtype=float)
    n = float(np.linalg.norm(q))
    if n < 1e-12:
        return np.array([1.0, 0.0, 0.0, 0.0])
    q = q / n
    if q[0] < 0.0:
        q = -q
    return q


def quat_slerp(q0: np.ndarray, q1: np.ndarray, t: float) -> np.ndarray:
    a = quat_normalize(q0)
    b = quat_normalize(q1)
    dot = float(np.dot(a, b))
    if dot < 0.0:
        b = -b
        dot = -dot
    dot = min(1.0, max(-1.0, dot))
    if dot > 0.9995:
        return quat_normalize(a + t * (b - a))
    theta = math.acos(dot)
    sin_t = math.sin(theta)
    wa = math.sin((1.0 - t) * theta) / sin_t
    wb = math.sin(t * theta) / sin_t
    return quat_normalize(wa * a + wb * b)


def quat_to_mat(q: np.ndarray) -> np.ndarray:
    w, x, y, z = quat_normalize(q)
    return np.array([
        [1 - 2 * (y * y + z * z), 2 * (x * y - w * z), 2 * (x * z + w * y)],
        [2 * (x * y + w * z), 1 - 2 * (x * x + z * z), 2 * (y * z - w * x)],
        [2 * (x * z - w * y), 2 * (y * z + w * x), 1 - 2 * (x * x + y * y)],
    ], dtype=float)


def solve_ik_wx_wz(leg, wx: float, wz: float, guess: Tuple[float, float]) -> Tuple[float, float]:
    m_ang = np.array(guess, dtype=float)
    eps = 1e-6
    for _ in range(40):
        P, _ = leg.pose(m_ang)
        w = P["W"] - P["O"]  # [CAD Y = +Z, CAD Z = +X]
        err = np.array([w[1] - wx, w[0] - wz], dtype=float)
        if np.linalg.norm(err) < 1e-11:
            return float(m_ang[0]), float(m_ang[1])
        J = np.zeros((2, 2), dtype=float)
        for j in range(2):
            dm = m_ang.copy()
            dm[j] += eps
            Pp, _ = leg.pose(dm)
            wp = Pp["W"] - Pp["O"]
            J[:, j] = (np.array([wp[1] - wx, wp[0] - wz]) - err) / eps
        step = np.linalg.solve(J, -err)
        step_norm = float(np.linalg.norm(step))
        if step_norm > 0.25:
            step *= 0.25 / step_norm
        m_ang += step
    raise RuntimeError(f"Closed-chain IK did not converge at wx={wx:.5f}, wz={wz:.5f}")


def grounding_base_z(quat: np.ndarray, lw_body: np.ndarray, rw_body: np.ndarray) -> float:
    R = quat_to_mat(quat)
    min_bottom = float("inf")
    for pt in ROLLERS_BASE:
        pw_z = float((R @ pt)[2])
        min_bottom = min(min_bottom, pw_z - ROLLER_RADIUS_M)
    for w_pt in (lw_body, rw_body):
        pw_z = float((R @ w_pt)[2])
        min_bottom = min(min_bottom, pw_z - WHEEL_RADIUS_M)
    return -min_bottom


def build_row(
    t_ms: int,
    base_xyz: Tuple[float, float, float],
    quat: np.ndarray,
    leg_l,
    leg_r,
    q_l: Tuple[float, float],
    q_r: Tuple[float, float],
    w_l: float,
    w_r: float,
) -> List[float]:
    q = quat_normalize(quat)
    PL, _ = leg_l.pose(q_l)
    PR, _ = leg_r.pose(q_r)
    al = leg_l.all_tree_angles(q_l, w_l)
    ar = leg_r.all_tree_angles(q_r, w_r)
    wl = PL["W"] - PL["O"]  # [Z, X]
    wr = PR["W"] - PR["O"]
    vals = [
        int(t_ms),
        base_xyz[0], base_xyz[1], base_xyz[2],
        q[0], q[1], q[2], q[3],
        float(al["thigh"]), float(al["shin"]), float(al["wheel"]),
        float(al["front_crank"]), float(al["two_hole_coupler"]),
        float(al["three_hole_rocker"]), float(al["upper_tie"]),
        float(ar["thigh"]), float(ar["shin"]), float(ar["wheel"]),
        float(ar["front_crank"]), float(ar["two_hole_coupler"]),
        float(ar["three_hole_rocker"]), float(ar["upper_tie"]),
        float(wl[1]), float(wl[0]), float(wr[1]), float(wr[0]),
    ]
    return [vals[0]] + [round(float(v), 8) for v in vals[1:]]


def check_standup_geometry(q_hips: List[float], up_z: float) -> Dict[str, bool]:
    swing = [(q_hips[i * 2] + q_hips[i * 2 + 1]) / 2.0 - 0.100 for i in range(2)]
    fold = [0.325 - (q_hips[i * 2] - q_hips[i * 2 + 1]) / 2.0 for i in range(2)]
    return {
        "each_hip_lt_0_80": all(abs(v) < 0.80 for v in q_hips),
        "pair_diff_bounds": all(-1.16 < (q_hips[i * 2] - q_hips[i * 2 + 1]) < 1.06 for i in range(2)),
        "swing_le_0_12": all(abs(s) <= 0.12 for s in swing),
        "sym_le_0_08": abs(q_hips[0] - q_hips[2]) <= 0.08 and abs(q_hips[1] - q_hips[3]) <= 0.08,
        "crouch_fold_in_045_086": all(0.45 <= f <= 0.86 for f in fold),
        "up_z_ge_0_94": up_z >= 0.94,
    }


def generate_calibrate(leg_l, leg_r) -> Tuple[List[List[float]], List[dict]]:
    """2400 ms, 121 frames, 20 ms step: tilted relaxed -> exact K->W plumb -> hold."""
    duration_ms = 2400
    step_ms = 20
    q_ident = np.array([1.0, 0.0, 0.0, 0.0])

    PL_cal, _ = leg_l.pose(CAL_Q_LEFT)
    PR_cal, _ = leg_r.pose(CAL_Q_RIGHT)
    wx_cal_l = float((PL_cal["W"] - PL_cal["O"])[1])
    wz_cal_l = float((PL_cal["W"] - PL_cal["O"])[0])
    wx_cal_r = float((PR_cal["W"] - PR_cal["O"])[1])
    wz_cal_r = float((PR_cal["W"] - PR_cal["O"])[0])

    # Start slightly tilted backward (~-0.143 rad) while wheels remain on Z=0
    dx_start = -0.039
    wx_start_l = wx_cal_l + dx_start
    wx_start_r = wx_cal_r + dx_start
    q_start_l = solve_ik_wx_wz(leg_l, wx_start_l, wz_cal_l, CAL_Q_LEFT)
    q_start_r = solve_ik_wx_wz(leg_r, wx_start_r, wz_cal_r, CAL_Q_RIGHT)

    rows: List[List[float]] = []
    guess_l = q_start_l
    guess_r = q_start_r
    prev_wx_l = wx_start_l
    prev_wx_r = wx_start_r
    w_l = 0.0
    w_r = 0.0

    for t_ms in range(0, duration_ms + 1, step_ms):
        if t_ms <= 300:
            s = 0.0
        elif t_ms >= 1800:
            s = 1.0
        else:
            u = (t_ms - 300.0) / 1500.0
            s = cubic_bezier_ease(u, 0.34, 0.0, 0.18, 1.0)

        if t_ms >= 1800:
            q_l = CAL_Q_LEFT
            q_r = CAL_Q_RIGHT
            wx_l = wx_cal_l
            wx_r = wx_cal_r
        else:
            wx_l = wx_start_l + (wx_cal_l - wx_start_l) * s
            wx_r = wx_start_r + (wx_cal_r - wx_start_r) * s
            q_l = solve_ik_wx_wz(leg_l, wx_l, wz_cal_l, guess_l)
            q_r = solve_ik_wx_wz(leg_r, wx_r, wz_cal_r, guess_r)
            guess_l, guess_r = q_l, q_r

        # Roll wheels without slip relative to ground (v_x = +omega_y * R)
        w_l += (wx_l - prev_wx_l) / WHEEL_RADIUS_M
        w_r += (wx_r - prev_wx_r) / WHEEL_RADIUS_M
        prev_wx_l, prev_wx_r = wx_l, wx_r

        PL, _ = leg_l.pose(q_l)
        PR, _ = leg_r.pose(q_r)
        wl_b = np.array([PL["W"][1] - PL["O"][1], WHEEL_Y_LEFT, PL["W"][0] - PL["O"][0]])
        wr_b = np.array([PR["W"][1] - PR["O"][1], WHEEL_Y_RIGHT, PR["W"][0] - PR["O"][0]])
        base_z = grounding_base_z(q_ident, wl_b, wr_b)
        rows.append(build_row(t_ms, (0.0, 0.0, base_z), q_ident, leg_l, leg_r, q_l, q_r, w_l, w_r))

    phases = [
        {"time_ms": 0, "label": "LEVEL", "detail": "机腹导轮与主轮贴地，机身调平"},
        {"time_ms": 300, "label": "ALIGN 90°", "detail": "平移轮心使 K→W 小腿对准铅垂线"},
        {"time_ms": 1800, "label": "HOLD", "detail": "保持小腿垂直 90° 等待执行零点标定"},
    ]
    return rows, phases


def generate_manual(leg_l, leg_r, cal_end_row: List[float], target_quat: np.ndarray) -> Tuple[List[List[float]], List[dict]]:
    """3200 ms, 161 frames, 20 ms step: READY hold -> asymmetric push +15 cm -> SETTLE."""
    duration_ms = 3200
    step_ms = 20
    q_ident = np.array([1.0, 0.0, 0.0, 0.0])
    q_end_quat = quat_normalize(target_quat)

    PL0, _ = leg_l.pose(CAL_Q_LEFT)
    PR0, _ = leg_r.pose(CAL_Q_RIGHT)
    w0_l = PL0["W"] - PL0["O"]  # [Z, X]
    w0_r = PR0["W"] - PR0["O"]

    PL1, _ = leg_l.pose(P2_REF_LEFT)
    PR1, _ = leg_r.pose(P2_REF_RIGHT)
    w1_l = PL1["W"] - PL1["O"]
    w1_r = PR1["W"] - PR1["O"]

    # Match wheel phase continuously from calibrate end
    w_l = float(cal_end_row[10])
    w_r = float(cal_end_row[17])
    prev_wx_world_l = float((quat_to_mat(q_ident) @ np.array([w0_l[1], WHEEL_Y_LEFT, w0_l[0]]))[0])
    prev_wx_world_r = float((quat_to_mat(q_ident) @ np.array([w0_r[1], WHEEL_Y_RIGHT, w0_r[0]]))[0])

    rows: List[List[float]] = []
    guess_l = CAL_Q_LEFT
    guess_r = CAL_Q_RIGHT

    for t_ms in range(0, duration_ms + 1, step_ms):
        if t_ms <= 400:
            s = 0.0
        elif t_ms >= 2800:
            s = 1.0
        else:
            # Asymmetric ease: decisive launch through 400..2400 ms, long cushioned settle 2400..2800 ms
            u = (t_ms - 400.0) / 2400.0
            s = cubic_bezier_ease(u, 0.36, 0.0, 0.16, 1.0)

        quat = quat_slerp(q_ident, q_end_quat, s)
        if t_ms >= 2800:
            q_l = P2_REF_LEFT
            q_r = P2_REF_RIGHT
        else:
            # Slight natural lift arc during push (closed-chain IK tracks body-frame wheel target)
            wx_l = float(w0_l[1] + (w1_l[1] - w0_l[1]) * s)
            wz_l = float(w0_l[0] + (w1_l[0] - w0_l[0]) * s)
            wx_r = float(w0_r[1] + (w1_r[1] - w0_r[1]) * s)
            wz_r = float(w0_r[0] + (w1_r[0] - w0_r[0]) * s)
            q_l = solve_ik_wx_wz(leg_l, wx_l, wz_l, guess_l)
            q_r = solve_ik_wx_wz(leg_r, wx_r, wz_r, guess_r)
            guess_l, guess_r = q_l, q_r

        PL, _ = leg_l.pose(q_l)
        PR, _ = leg_r.pose(q_r)
        wl_b = np.array([PL["W"][1] - PL["O"][1], WHEEL_Y_LEFT, PL["W"][0] - PL["O"][0]])
        wr_b = np.array([PR["W"][1] - PR["O"][1], WHEEL_Y_RIGHT, PR["W"][0] - PR["O"][0]])
        R = quat_to_mat(quat)
        wx_world_l = float((R @ wl_b)[0])
        wx_world_r = float((R @ wr_b)[0])
        w_l += (wx_world_l - prev_wx_world_l) / WHEEL_RADIUS_M
        w_r += (wx_world_r - prev_wx_world_r) / WHEEL_RADIUS_M
        prev_wx_world_l, prev_wx_world_r = wx_world_l, wx_world_r

        base_z = grounding_base_z(quat, wl_b, wr_b)
        rows.append(build_row(t_ms, (0.0, 0.0, base_z), quat, leg_l, leg_r, q_l, q_r, w_l, w_r))

    phases = [
        {"time_ms": 0, "label": "READY", "detail": "保持垂直标定姿，准备前推双轮"},
        {"time_ms": 400, "label": "PUSH FWD +15CM", "detail": "缓慢将双轮相对机身前推约 15 cm"},
        {"time_ms": 2400, "label": "SETTLE", "detail": "减速落位至 P2 折叠参考窗口并保持"},
    ]
    return rows, phases


def rollout_mujoco(mj, m, x, bank_qpos: np.ndarray, lib, leg_l, leg_r, is_p5: bool, duration_ms: int) -> Tuple[List[List[float]], List[dict]]:
    """Run real closed-loop eval_best.dll in MuJoCo at 500 Hz, sampling at 50 Hz (20 ms)."""
    lib.init(int(is_p5))
    d = mj.MjData(m)
    d.qpos[:] = bank_qpos
    d.qpos[0] = 0.0
    d.qpos[1] = 0.0
    mj.mj_forward(m, d)

    o = np.zeros(12, dtype=np.float32)
    v = np.empty(16, dtype=np.float32)
    R = np.empty(9, dtype=np.float64)

    # Joint addresses matching actuator order: [LF, LR, RF, RR, LW, RW]
    hq = x.hq
    hv = x.hv

    rows: List[List[float]] = []
    meta_events: Dict[str, int] = {}
    steps = int(duration_ms // 2)

    for k in range(steps + 1):
        mj.mj_forward(m, d)
        mj.mju_quat2Mat(R, d.qpos[3:7])
        v[:3] = d.qvel[3:6]
        v[3:6] = R[6:]
        v[6:10] = d.qpos[hq[:4]]
        v[10:] = d.qvel[hv]
        lib.tick(v, o, 0)

        t_ms = k * 2
        mode = int(o[6])
        fault = int(o[7])
        ready = int(o[9])
        blend = int(o[10])
        alpha = float(o[11])
        if fault != 0:
            raise RuntimeError(f"eval_best.dll fault={fault} at t={t_ms} ms (is_p5={is_p5})")

        if is_p5:
            if "GATE_HOLD" not in meta_events and alpha >= 0.999 and blend == 0 and mode == 1:
                meta_events["GATE_HOLD"] = ((t_ms + 19) // 20) * 20
            if "BLEND" not in meta_events and blend == 1:
                meta_events["BLEND"] = ((t_ms + 19) // 20) * 20
            if "RL_ACTIVE" not in meta_events and mode == 2:
                meta_events["RL_ACTIVE"] = ((t_ms + 19) // 20) * 20
        else:
            if "LIFT" not in meta_events and float(d.qpos[2]) >= 0.25:
                meta_events["LIFT"] = ((t_ms + 19) // 20) * 20
            if "RL_ACTIVE" not in meta_events and mode == 2:
                meta_events["RL_ACTIVE"] = ((t_ms + 19) // 20) * 20

        if k % 10 == 0:
            q_l = (float(d.qpos[hq[0]]), float(d.qpos[hq[1]]))
            q_r = (float(d.qpos[hq[2]]), float(d.qpos[hq[3]]))
            w_l = float(d.qpos[hq[4]])
            w_r = float(d.qpos[hq[5]])
            rows.append(
                build_row(
                    t_ms,
                    (float(d.qpos[0]), float(d.qpos[1]), float(d.qpos[2])),
                    d.qpos[3:7].copy(),
                    leg_l,
                    leg_r,
                    q_l,
                    q_r,
                    w_l,
                    w_r,
                )
            )

        if k < steps:
            d.ctrl[:6] = o[:6]
            mj.mj_step(m, d)

    # Ensure wheels sit cleanly on Z=0 if contact solver left a tiny global penetration offset
    min_wheel_bottom = float("inf")
    for r in rows:
        q = np.array(r[4:8])
        Rm = quat_to_mat(q)
        wl_b = np.array([r[22], WHEEL_Y_LEFT, r[23]])
        wr_b = np.array([r[24], WHEEL_Y_RIGHT, r[25]])
        min_wheel_bottom = min(
            min_wheel_bottom,
            r[3] + float((Rm @ wl_b)[2]) - WHEEL_RADIUS_M,
            r[3] + float((Rm @ wr_b)[2]) - WHEEL_RADIUS_M,
        )
    if min_wheel_bottom < -0.0001:
        z_shift = -min_wheel_bottom
        for r in rows:
            r[3] = round(r[3] + z_shift, 8)

    if is_p5:
        phases = [
            {"time_ms": 0, "label": "LQR_RAMP", "detail": "200 Hz LQR 连续轨迹抬升机身"},
            {"time_ms": meta_events.get("GATE_HOLD", 1160), "label": "GATE_HOLD", "detail": "等待 300 ms 稳定门控满足"},
            {"time_ms": meta_events.get("BLEND", 1460), "label": "BLEND", "detail": "0.20 s 平滑融合 LQR → W8A16 RL"},
            {"time_ms": meta_events.get("RL_ACTIVE", 1660), "label": "RL_ACTIVE", "detail": "W8A16 RL 闭环直立稳态"},
        ]
    else:
        phases = [
            {"time_ms": 0, "label": "SOFTSTART", "detail": "P2 kd_min=1.00 柔化斜坡启动"},
            {"time_ms": meta_events.get("LIFT", 260), "label": "LIFT", "detail": "双腿发力撑离地面抬升至直立高度"},
            {"time_ms": meta_events.get("RL_ACTIVE", 2320), "label": "RL_ACTIVE", "detail": "进入 W8A16 RL 闭环平衡稳态"},
        ]
    return rows, phases


def main() -> None:
    if not DLL_PATH.exists():
        raise FileNotFoundError(f"eval_best.dll not found at {DLL_PATH}")

    sys.path.insert(0, str(LEG_DRIVE_DIR))
    sys.path.insert(0, str(TRAINING_DIR))
    import leg_drive
    import full_vehicle_env as env

    mj = env.mj
    cfg = json.loads(TRAINING_CFG.read_text(encoding="utf-8"))
    spec = mj.MjSpec.from_file(str(RL_ROOT / cfg["model"]))
    spec.compiler.discardvisual = True
    m = spec.compile()

    x = object.__new__(env.FullVehicleBalanceBatch)
    x.m = m
    x.params = env.FullVehicleDynamics(**{
        k: cfg[k] for k in ["crouch_fold_min", "crouch_fold_max", "hip_diff_min", "hip_diff_max", "gas_spring_force"]
    })
    x.rootq = 0
    x.chassis_act = np.arange(6)
    x.chassis_gain = m.actuator_gear[:6, 0].copy()
    x.hq = m.jnt_qposadr[m.actuator_trnid[:6, 0]]
    x.hv = m.jnt_dofadr[m.actuator_trnid[:6, 0]]
    x.up0 = np.array([0.0, 0.0, 1.0])
    x.state_type = int(mj.mjtState.mjSTATE_FULLPHYSICS)
    x.initial = np.empty(mj.mj_stateSize(m, x.state_type))
    ref, _, _ = env.springless_equilibrium(m)
    x.nom_hips = ref.qpos[x.hq[:4]].copy()
    mj.mj_getState(m, ref, x.initial, x.state_type)
    bank = list(x._build_crouch_bank()) + [ref.qpos.copy()]

    leg_l = leg_drive.Leg.load(LEG_DRIVE_JSON, "left")
    leg_r = leg_drive.Leg.load(LEG_DRIVE_JSON, "right")

    lib = C.CDLL(str(DLL_PATH))
    fp = np.ctypeslib.ndpointer(dtype=np.float32, flags="C_CONTIGUOUS")
    lib.cfg.argtypes = [C.c_float, C.c_float, C.c_float, C.c_float]
    lib.cfg.restype = None
    lib.init.argtypes = [C.c_int]
    lib.init.restype = None
    lib.tick.argtypes = [fp, fp, C.c_int]
    lib.tick.restype = None
    lib.cfg(1.00, 5.0, 0.18, 0.35)

    cal_rows, cal_phases = generate_calibrate(leg_l, leg_r)
    man_rows, man_phases = generate_manual(leg_l, leg_r, cal_rows[-1], bank[9][3:7])
    stand_rows, stand_phases = rollout_mujoco(mj, m, x, bank[9], lib, leg_l, leg_r, is_p5=False, duration_ms=3500)
    stand_p5_rows, stand_p5_phases = rollout_mujoco(mj, m, x, bank[9], lib, leg_l, leg_r, is_p5=True, duration_ms=4000)

    # Strict validation before writing
    payload = {
        "version": 2,
        "visual_only": True,
        "units": ["ms", "m", "rad"],
        "model": "mc02_final_v6_cad_rollers_chassis_only.urdf",
        "axes": "X forward, Y left, Z up",
        "joint_order": JOINT_ORDER,
        "columns": COLUMNS,
        "clip_meta": [
            {"id": "calibrate", "label": "垂直标定", "badge": "90°", "duration_ms": cal_rows[-1][0]},
            {"id": "manual", "label": "手动摆放", "badge": "+15CM", "duration_ms": man_rows[-1][0]},
            {"id": "stand", "label": "仿真起身", "badge": "P2 RL", "duration_ms": stand_rows[-1][0]},
            {"id": "stand_p5", "label": "P5 交接", "badge": "LQR→RL", "duration_ms": stand_p5_rows[-1][0]},
        ],
        "phases": {
            "calibrate": cal_phases,
            "manual": man_phases,
            "stand": stand_phases,
            "stand_p5": stand_p5_phases,
        },
        "calibrate": cal_rows,
        "manual": man_rows,
        "stand": stand_rows,
        "stand_p5": stand_p5_rows,
    }

    for name in ("calibrate", "manual", "stand", "stand_p5"):
        rows = payload[name]
        assert len(rows) >= 2 and rows[0][0] == 0
        for i, r in enumerate(rows):
            assert len(r) == 26
            assert all(math.isfinite(float(val)) for val in r)
            qn2 = sum(float(r[j]) ** 2 for j in range(4, 8))
            assert 0.99 <= qn2 <= 1.01, f"{name}[{i}] bad quat norm^2={qn2}"
            if i > 0:
                assert r[0] > rows[i - 1][0], f"{name}[{i}] non-monotonic t_ms"

    # Verify manual end passes StandupGuideChecks.geometry()
    me = man_rows[-1]
    me_hips = [me[11], me[8], me[18], me[15]]  # [LF, LR, RF, RR]
    me_R = quat_to_mat(np.array(me[4:8]))
    me_up_z = float(me_R[2, 2])
    geo = check_standup_geometry(me_hips, me_up_z)
    assert all(geo.values()), f"manual end failed geometry checks: {geo}"

    # Verify calibrate end vertical shin accuracy
    ce = cal_rows[-1]
    PLc, _ = leg_l.pose((ce[11], ce[8]))
    PRc, _ = leg_r.pose((ce[18], ce[15]))
    dx_l = float((PLc["W"] - PLc["K"])[1])
    dx_r = float((PRc["W"] - PRc["K"])[1])
    assert abs(dx_l) < 1e-4 and abs(dx_r) < 1e-4, f"calibrate end not vertical: {dx_l}, {dx_r}"

    # Verify contact height floor on manual & calibrate
    for name in ("calibrate", "manual"):
        min_contact = float("inf")
        for r in payload[name]:
            R = quat_to_mat(np.array(r[4:8]))
            z = r[3]
            for pt in ROLLERS_BASE:
                min_contact = min(min_contact, z + float((R @ pt)[2]) - ROLLER_RADIUS_M)
            for w_pt in (
                np.array([r[22], WHEEL_Y_LEFT, r[23]]),
                np.array([r[24], WHEEL_Y_RIGHT, r[25]]),
            ):
                min_contact = min(min_contact, z + float((R @ w_pt)[2]) - WHEEL_RADIUS_M)
        assert min_contact >= -1e-5, f"{name} penetrates floor: {min_contact}"

    OUTPUT_PATH.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT_PATH.write_text(json.dumps(payload, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")

    # Summary report
    print(f"Wrote {OUTPUT_PATH} ({OUTPUT_PATH.stat().st_size:,} bytes)")
    for name in ("calibrate", "manual", "stand", "stand_p5"):
        rows = payload[name]
        zs = [r[3] for r in rows]
        xs = [r[1] for r in rows]
        end = rows[-1]
        hips_end = [end[11], end[8], end[18], end[15]]
        print(
            f"  {name:9s}: {len(rows):3d} frames, t=[{rows[0][0]}..{rows[-1][0]}] ms, "
            f"base_z=[{min(zs):.4f}..{max(zs):.4f}] m, base_x=[{min(xs):.4f}..{max(xs):.4f}] m, "
            f"end_hips={[round(v, 5) for v in hips_end]}"
        )
        print(f"    phases: {[(p['time_ms'], p['label']) for p in payload['phases'][name]]}")

    print(f"  calibrate->manual seam hip diff max: {max(abs(cal_rows[-1][j] - man_rows[0][j]) for j in (8,11,15,18)):.8f} rad")
    print(f"  manual->stand seam hip diff max:     {max(abs(man_rows[-1][j] - stand_rows[0][j]) for j in (8,11,15,18)):.8f} rad")
    print(f"  calibrate K->W dx: L={dx_l:+.7f} m, R={dx_r:+.7f} m")
    me_wl = quat_to_mat(np.array(me[4:8])) @ np.array([me[22], WHEEL_Y_LEFT, me[23]])
    ce_wl = quat_to_mat(np.array(ce[4:8])) @ np.array([ce[22], WHEEL_Y_LEFT, ce[23]])
    print(f"  manual wheel world X: start={ce_wl[0]:+.4f} m -> end={me_wl[0]:+.4f} m (body push={me[22]-ce[22]:+.4f} m)")
    print(f"  manual end geometry checks (up_z={me_up_z:.5f}): {geo}")


if __name__ == "__main__":
    main()
