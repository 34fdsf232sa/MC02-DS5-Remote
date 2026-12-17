"""Closed-chain multi-bar wheel-leg kinematics matching `WheelLegKinematics.kt`."""

from __future__ import annotations

import math
from dataclasses import dataclass
from typing import Dict, Optional, Tuple

WHEEL_RADIUS_M = 0.075
TRACK_WIDTH_M = 0.40078
CHASSIS_LENGTH_M = 0.36
CHASSIS_WIDTH_M = 0.32
CHASSIS_HEIGHT_M = 0.11

Point2 = Tuple[float, float]


@dataclass(frozen=True)
class Vec2M:
    fwd_m: float
    up_m: float

    def to_list(self) -> Tuple[float, float]:
        return (self.fwd_m, self.up_m)


@dataclass(frozen=True)
class ClosedChainLegPose:
    valid: bool
    q_front_rad: float
    q_rear_rad: float
    hip_o: Vec2M
    front_pin_a: Vec2M
    rocker_pin_c: Vec2M
    thigh_pin_e: Vec2M
    knee_bearing_k: Vec2M
    rocker_tie_pin_f: Vec2M
    shin_tie_pin_q: Vec2M
    wheel_axle_w: Vec2M
    virtual_length_m: float
    virtual_pitch_rad: float
    thigh_angle_rad: float
    knee_rel_angle_rad: float
    coupler_rel_angle_rad: float = 0.0

    def to_dict(self) -> Dict[str, object]:
        return {
            "valid": self.valid,
            "q_front_rad": self.q_front_rad,
            "q_rear_rad": self.q_rear_rad,
            "hip_o": self.hip_o.to_list(),
            "front_pin_a": self.front_pin_a.to_list(),
            "rocker_pin_c": self.rocker_pin_c.to_list(),
            "thigh_pin_e": self.thigh_pin_e.to_list(),
            "knee_bearing_k": self.knee_bearing_k.to_list(),
            "rocker_tie_pin_f": self.rocker_tie_pin_f.to_list(),
            "shin_tie_pin_q": self.shin_tie_pin_q.to_list(),
            "wheel_axle_w": self.wheel_axle_w.to_list(),
            "virtual_length_m": self.virtual_length_m,
            "virtual_pitch_rad": self.virtual_pitch_rad,
            "thigh_angle_rad": self.thigh_angle_rad,
            "knee_rel_angle_rad": self.knee_rel_angle_rad,
            "coupler_rel_angle_rad": self.coupler_rel_angle_rad,
        }


@dataclass(frozen=True)
class _CadPoints:
    o: Point2
    a: Point2
    c: Point2
    e: Point2
    k: Point2
    f: Point2
    q: Point2
    w: Point2


_LEFT_CAD = _CadPoints(
    o=(0.1466992241219943, -0.0027712883819660775),
    a=(0.10351062824884173, 0.08519884950476854),
    c=(0.02396228360145257, -0.0014142023131542701),
    e=(0.10157607720433416, -0.08976497547814292),
    k=(0.04770456506794399, -0.19362478573571507),
    f=(0.15648405342127306, -0.12638620088044114),
    q=(0.10261254128488079, -0.23024601144646442),
    w=(-0.1225705943669494, 0.00020599219984460422),
)

_RIGHT_CAD = _CadPoints(
    o=(0.14669922412198272, -0.00277128694692747),
    a=(0.10351205418732945, 0.08519955113609388),
    c=(0.02388880401150002, -0.001344645846897111),
    e=(0.10148013790089731, -0.08971514378180756),
    k=(0.047494085983886075, -0.19351546265614344),
    f=(0.15637880387528724, -0.12635032460891418),
    q=(0.10239275195827806, -0.23015064348321268),
    w=(-0.12273179958979147, 0.00035858893575462284),
)


def _sub(a: Point2, b: Point2) -> Point2:
    return (a[0] - b[0], a[1] - b[1])


def _add(a: Point2, b: Point2) -> Point2:
    return (a[0] + b[0], a[1] + b[1])


def _rot(v: Point2, angle: float) -> Point2:
    c = math.cos(angle)
    s = math.sin(angle)
    return (c * v[0] - s * v[1], s * v[0] + c * v[1])


def _perp(v: Point2) -> Point2:
    return (-v[1], v[0])


def _cross(u: Point2, v: Point2) -> float:
    return u[0] * v[1] - u[1] * v[0]


def _dot(u: Point2, v: Point2) -> float:
    return u[0] * v[0] + u[1] * v[1]


def _norm(v: Point2) -> float:
    return math.hypot(v[0], v[1])


def _angle_between(ref: Point2, cur: Point2) -> float:
    return math.atan2(_cross(ref, cur), _dot(ref, cur))


def _intersect_circles(
    p1: Point2, r1: float, p2: Point2, r2: float, branch: float
) -> Optional[Point2]:
    d = _sub(p2, p1)
    dist = _norm(d)
    if dist < 1e-9:
        return None
    dx, dy = d[0] / dist, d[1] / dist
    a = (r1 * r1 - r2 * r2 + dist * dist) / (2.0 * dist)
    h2 = r1 * r1 - a * a
    if h2 < -1e-7:
        return None
    h = math.sqrt(max(h2, 0.0))
    nx, ny = _perp((dx, dy))
    return (p1[0] + a * dx + branch * h * nx, p1[1] + a * dy + branch * h * ny)


def _solve_side(cad: _CadPoints, q_front_rad: float, q_rear_rad: float) -> ClosedChainLegPose:
    if not (math.isfinite(q_front_rad) and math.isfinite(q_rear_rad)):
        return _fallback_nominal(cad, q_front_rad, q_rear_rad)

    beta = float(q_front_rad)
    h = float(q_rear_rad)

    p_a = _add(cad.o, _rot(_sub(cad.a, cad.o), beta))
    p_e = _add(cad.o, _rot(_sub(cad.e, cad.o), h))
    r1 = _norm(_sub(cad.c, cad.e))
    r2 = _norm(_sub(cad.c, cad.a))
    branch = 1.0 if _cross(_sub(cad.a, cad.e), _sub(cad.c, cad.e)) >= 0.0 else -1.0

    p_c = _intersect_circles(p_e, r1, p_a, r2, branch)
    if p_c is None:
        return _fallback_nominal(cad, q_front_rad, q_rear_rad)

    g = _angle_between(_sub(cad.c, cad.e), _sub(p_c, p_e))
    p_k = _add(cad.o, _rot(_sub(cad.k, cad.o), h))
    p_f = _add(p_e, _rot(_sub(cad.f, cad.e), g))
    p_q = _add(p_k, _rot(_sub(cad.q, cad.k), g))
    p_w = _add(p_k, _rot(_sub(cad.w, cad.k), g))

    def to_sagittal(pt: Point2) -> Vec2M:
        return Vec2M(fwd_m=pt[1] - cad.o[1], up_m=pt[0] - cad.o[0])

    w_rel = to_sagittal(p_w)
    l0 = math.hypot(w_rel.fwd_m, w_rel.up_m)
    virt_pitch = math.atan2(w_rel.fwd_m, -w_rel.up_m)
    knee_rel = math.atan2(math.sin(g - h), math.cos(g - h))
    coupler_rel = _angle_between(_sub(cad.c, cad.a), _sub(p_c, p_a)) - beta

    return ClosedChainLegPose(
        valid=True,
        q_front_rad=float(q_front_rad),
        q_rear_rad=float(q_rear_rad),
        hip_o=Vec2M(0.0, 0.0),
        front_pin_a=to_sagittal(p_a),
        rocker_pin_c=to_sagittal(p_c),
        thigh_pin_e=to_sagittal(p_e),
        knee_bearing_k=to_sagittal(p_k),
        rocker_tie_pin_f=to_sagittal(p_f),
        shin_tie_pin_q=to_sagittal(p_q),
        wheel_axle_w=w_rel,
        virtual_length_m=l0,
        virtual_pitch_rad=virt_pitch,
        thigh_angle_rad=float(q_rear_rad),
        knee_rel_angle_rad=knee_rel,
        coupler_rel_angle_rad=coupler_rel,
    )


def _fallback_nominal(cad: _CadPoints, q_front_rad: float, q_rear_rad: float) -> ClosedChainLegPose:
    base = _solve_side(cad, 0.425, -0.225)
    return ClosedChainLegPose(
        valid=False,
        q_front_rad=q_front_rad,
        q_rear_rad=q_rear_rad,
        hip_o=base.hip_o,
        front_pin_a=base.front_pin_a,
        rocker_pin_c=base.rocker_pin_c,
        thigh_pin_e=base.thigh_pin_e,
        knee_bearing_k=base.knee_bearing_k,
        rocker_tie_pin_f=base.rocker_tie_pin_f,
        shin_tie_pin_q=base.shin_tie_pin_q,
        wheel_axle_w=base.wheel_axle_w,
        virtual_length_m=base.virtual_length_m,
        virtual_pitch_rad=base.virtual_pitch_rad,
        thigh_angle_rad=base.thigh_angle_rad,
        knee_rel_angle_rad=base.knee_rel_angle_rad,
        coupler_rel_angle_rad=base.coupler_rel_angle_rad,
    )


def solve_left(q_front_rad: float, q_rear_rad: float) -> ClosedChainLegPose:
    return _solve_side(_LEFT_CAD, q_front_rad, q_rear_rad)


def solve_right(q_front_rad: float, q_rear_rad: float) -> ClosedChainLegPose:
    return _solve_side(_RIGHT_CAD, q_front_rad, q_rear_rad)
