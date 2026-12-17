"""Dynamic DualSense keymap profiles and RoboMaster team presets matching `keymap.c` & `GamepadKeymap.kt`."""

from __future__ import annotations

import json
import struct
from dataclasses import dataclass, replace
from typing import Any, Dict, List, Optional, Sequence, Tuple, Union

from . import protocol as proto

ROBOT_AXIS_COUNT = 6
ROBOT_ACTION_COUNT = 12
WIRE_FRAME_SIZE = 64
SEMANTIC_BODY_SIZE = 50

PHYSICAL_AXIS_SOURCES: Tuple[Tuple[int, str, str, str], ...] = (
    (0, "NONE", "未綁定", "NONE"),
    (1, "LX", "左搖桿 X (LX)", "LX"),
    (2, "LY", "左搖桿 Y (LY)", "LY"),
    (3, "RX", "右搖桿 X (RX)", "RX"),
    (4, "RY", "右搖桿 Y (RY)", "RY"),
    (5, "L2", "左扳機 (L2)", "L2"),
    (6, "R2", "右扳機 (R2)", "R2"),
    (7, "R2_MINUS_L2", "雙扳機差 (R2 - L2)", "R2-L2"),
    (8, "DPAD_Y", "十字鍵上下 (D-Pad Y)", "DPAD_Y"),
    (9, "DPAD_X", "十字鍵左右 (D-Pad X)", "DPAD_X"),
    (10, "R1_MINUS_L1", "雙肩鍵差 (R1 - L1)", "R1-L1"),
)

_SRC_NAME_TO_ID = {name: sid for sid, name, _, _ in PHYSICAL_AXIS_SOURCES}
_SRC_ID_TO_NAME = {sid: name for sid, name, _, _ in PHYSICAL_AXIS_SOURCES}

ROBOT_AXES: Tuple[Tuple[int, str, str, str], ...] = (
    (0, "VX", "前進/後退速度", "m/s"),
    (1, "WZ", "底盤轉向角速度", "rad/s"),
    (2, "DZ", "目標腿高偏移", "m"),
    (3, "GIMBAL_YAW", "雲台偏航角速度", "rad/s"),
    (4, "GIMBAL_PITCH", "雲台俯仰角速度", "rad/s"),
    (5, "AUX_ROLL", "輔助橫滾/擴展軸", "rad"),
)

ROBOT_ACTIONS: Tuple[Tuple[int, str, str, bool], ...] = (
    (0, "DEADMAN_ENABLE", "死區使能 (Deadman)", True),
    (1, "ESTOP_CUT", "緊急停機 (E-Stop)", True),
    (2, "STANDUP_TRIGGER", "觸發站起", False),
    (3, "CROUCH_TOGGLE", "蹲伏/低姿切換", False),
    (4, "SPIN_TOGGLE", "小陀螺切換", False),
    (5, "CHASSIS_MODE_CYCLE", "底盤模式輪切", False),
    (6, "JUMP_TRIGGER", "跳躍觸發", False),
    (7, "RECOVERY_360", "360° 自扶正", False),
    (8, "BOOST_SPRINT", "加速衝刺", False),
    (9, "GIMBAL_RECENTER", "雲台回中", False),
    (10, "HEIGHT_PRESET_CYCLE", "腿高預設輪切", False),
    (11, "RECORD_MARKER", "錄製標記打點", False),
)

DS5_BUTTONS: Tuple[Tuple[int, int, str, str], ...] = (
    (0, proto.BTN_CROSS, "×", "Cross (×)"),
    (1, proto.BTN_CIRCLE, "○", "Circle (○)"),
    (2, proto.BTN_SQUARE, "□", "Square (□)"),
    (3, proto.BTN_TRIANGLE, "△", "Triangle (△)"),
    (4, proto.BTN_L1, "L1", "L1 肩鍵"),
    (5, proto.BTN_R1, "R1", "R1 肩鍵"),
    (6, proto.BTN_L2_DIG, "L2", "L2 數位觸發"),
    (7, proto.BTN_R2_DIG, "R2", "R2 數位觸發"),
    (8, proto.BTN_L3, "L3", "L3 左搖桿按下"),
    (9, proto.BTN_R3, "R3", "R3 右搖桿按下"),
    (10, proto.BTN_UP, "↑", "十字鍵上"),
    (11, proto.BTN_DOWN, "↓", "十字鍵下"),
    (12, proto.BTN_LEFT, "←", "十字鍵左"),
    (13, proto.BTN_RIGHT, "→", "十字鍵右"),
    (14, proto.BTN_CREATE, "Share", "Create / Share"),
    (15, proto.BTN_OPTIONS, "Menu", "Options / Menu"),
)


def format_button_mask(mask: int) -> str:
    clean = mask & 0xFFFF
    if clean == 0:
        return "未綁定"
    labels = [short for _, bit_mask, short, _ in DS5_BUTTONS if (clean & bit_mask) != 0]
    return " + ".join(labels) if labels else "未綁定"


@dataclass(frozen=True)
class AxisBinding:
    source: int = 0
    invert: bool = False
    deadzone_pct: int = 5
    expo_pct: int = 15
    scale_pct: int = 100

    def normalized(self) -> "AxisBinding":
        src = self.source if 0 <= self.source <= proto.SRC_R1_MINUS_L1 else 0
        return AxisBinding(
            source=src,
            invert=bool(self.invert),
            deadzone_pct=max(0, min(40, int(self.deadzone_pct))),
            expo_pct=max(0, min(100, int(self.expo_pct))),
            scale_pct=max(0, min(200, int(self.scale_pct))),
        )

    def evaluate(self, raw_input: float) -> float:
        if self.source == proto.SRC_NONE:
            return 0.0
        clamped = max(-1.0, min(1.0, float(raw_input)))
        dz = max(0, min(40, int(self.deadzone_pct))) / 100.0
        abs_in = abs(clamped)
        if abs_in <= dz:
            return 0.0
        if dz > 0.0:
            rescaled = (abs_in - dz) / (1.0 - dz)
            y = -rescaled if clamped < 0.0 else rescaled
        else:
            y = clamped
        if self.invert:
            y = -y
        e = max(0, min(100, int(self.expo_pct))) / 100.0
        if e > 0.0:
            y = (1.0 - e) * y + e * (y * y * y)
        scale = max(0, min(200, int(self.scale_pct))) / 100.0
        return max(-2.0, min(2.0, y * scale))

    def sample_curve(self, steps: int = 41) -> List[Tuple[float, float]]:
        count = max(2, steps)
        return [
            (-1.0 + 2.0 * idx / (count - 1), self.evaluate(-1.0 + 2.0 * idx / (count - 1)))
            for idx in range(count)
        ]

    def to_dict(self) -> Dict[str, Any]:
        n = self.normalized()
        return {
            "source": _SRC_ID_TO_NAME.get(n.source, "NONE"),
            "sourceId": n.source,
            "invert": n.invert,
            "deadzonePct": n.deadzone_pct,
            "expoPct": n.expo_pct,
            "scalePct": n.scale_pct,
        }

    @classmethod
    def from_dict(cls, data: Dict[str, Any]) -> "AxisBinding":
        raw_src = data.get("source", data.get("sourceId", 0))
        if isinstance(raw_src, str):
            src = _SRC_NAME_TO_ID.get(raw_src.strip().upper(), 0)
        elif isinstance(raw_src, (int, float)):
            src = int(raw_src)
        else:
            src = 0
        return cls(
            source=src,
            invert=bool(data.get("invert", False)),
            deadzone_pct=int(data.get("deadzonePct", data.get("deadzone_pct", 0))),
            expo_pct=int(data.get("expoPct", data.get("expo_pct", 0))),
            scale_pct=int(data.get("scalePct", data.get("scale_pct", 100))),
        ).normalized()


@dataclass(frozen=True)
class KeymapConflict:
    severity: str  # "ERROR" | "WARN"
    message: str

    def to_dict(self) -> Dict[str, str]:
        return {"severity": self.severity, "message": self.message}


@dataclass(frozen=True)
class GamepadProfile:
    id: str
    name: str
    preset_id: int
    team_tag: str
    description: str
    is_built_in: bool
    persist_to_flash: bool
    deadman_latch_mode: bool
    axes: Tuple[AxisBinding, ...]
    action_masks: Tuple[int, ...]

    def normalized_axes(self) -> Tuple[AxisBinding, ...]:
        out: List[AxisBinding] = []
        for idx in range(ROBOT_AXIS_COUNT):
            b = self.axes[idx] if idx < len(self.axes) else AxisBinding(0, False, 0, 0, 0)
            out.append(b.normalized())
        return tuple(out)

    def normalized_action_masks(self) -> Tuple[int, ...]:
        return tuple(
            (int(self.action_masks[idx]) & 0xFFFF) if idx < len(self.action_masks) else 0
            for idx in range(ROBOT_ACTION_COUNT)
        )

    def encode_semantic_body(self) -> bytes:
        body = bytearray(SEMANTIC_BODY_SIZE)
        body[0] = self.preset_id & 0xFF
        flags = (proto.KEYMAP_FLAG_PERSIST_FLASH if self.persist_to_flash else 0) | (
            proto.KEYMAP_FLAG_DEADMAN_LATCH if self.deadman_latch_mode else 0
        )
        body[1] = flags & 0xFF

        for idx, bind in enumerate(self.normalized_axes()):
            off = 2 + idx * 4
            half_expo = (max(0, min(100, bind.expo_pct)) // 2) & 0x7F
            flags_expo = (1 if bind.invert else 0) | (half_expo << 1)
            body[off] = bind.source & 0xFF
            body[off + 1] = flags_expo & 0xFF
            body[off + 2] = max(0, min(40, bind.deadzone_pct))
            body[off + 3] = max(0, min(200, bind.scale_pct))

        for idx, mask in enumerate(self.normalized_action_masks()):
            struct.pack_into("<H", body, 26 + idx * 2, mask & 0xFFFF)
        return bytes(body)

    def compute_hash(self) -> int:
        return proto.crc16_ccitt(self.encode_semantic_body())

    def encode_wire_frame(self, msg_type: int, seq: int) -> bytes:
        frame = bytearray(WIRE_FRAME_SIZE)
        frame[0] = proto.SOF0
        frame[1] = proto.SOF1
        frame[2] = msg_type & 0xFF
        frame[3] = seq & 0xFF
        sem = self.encode_semantic_body()
        frame[4 : 4 + SEMANTIC_BODY_SIZE] = sem
        h = proto.crc16_ccitt(sem)
        struct.pack_into("<H", frame, 54, h)
        crc = proto.crc16_ccitt(frame[: WIRE_FRAME_SIZE - 2])
        struct.pack_into("<H", frame, WIRE_FRAME_SIZE - 2, crc)
        return bytes(frame)

    def to_wire_frame(self, seq: int) -> bytes:
        return self.encode_wire_frame(proto.MSG_KEYMAP_CFG_UP, seq)

    def detect_conflicts(self) -> List[KeymapConflict]:
        conflicts: List[KeymapConflict] = []
        masks = self.normalized_action_masks()
        axis_list = self.normalized_axes()

        deadman_mask = masks[0]
        estop_mask = masks[1]
        if deadman_mask == 0:
            conflicts.append(
                KeymapConflict("ERROR", "死區使能 (DEADMAN_ENABLE) 未綁定按鍵，出於安全考量禁止空綁")
            )
        if (deadman_mask & estop_mask) != 0:
            conflicts.append(
                KeymapConflict(
                    "ERROR",
                    f"死區使能與緊急停機按鍵位掩碼重疊 ({format_button_mask(deadman_mask & estop_mask)})",
                )
            )
        if axis_list[0].source == proto.SRC_NONE:
            conflicts.append(KeymapConflict("WARN", "前進/後退軸 (VX) 未綁定物理輸入源"))

        for i in range(ROBOT_ACTION_COUNT):
            m1 = masks[i]
            if m1 == 0:
                continue
            for j in range(i + 1, ROBOT_ACTION_COUNT):
                if m1 == masks[j]:
                    conflicts.append(
                        KeymapConflict(
                            "WARN",
                            f"動作「{ROBOT_ACTIONS[i][2]}」與「{ROBOT_ACTIONS[j][2]}」綁定了相同按鍵 ({format_button_mask(m1)})",
                        )
                    )
        return conflicts

    def matches_semantic_layout(self, other: "GamepadProfile") -> bool:
        if self.deadman_latch_mode != other.deadman_latch_mode:
            return False
        if (
            self.preset_id != proto.KEYMAP_PRESET_CUSTOM
            and other.preset_id != proto.KEYMAP_PRESET_CUSTOM
            and self.preset_id != other.preset_id
        ):
            return False
        return self.encode_semantic_body()[2:] == other.encode_semantic_body()[2:]

    def to_dict(self) -> Dict[str, Any]:
        h = self.compute_hash()
        return {
            "id": self.id,
            "name": self.name,
            "presetId": self.preset_id,
            "teamTag": self.team_tag,
            "description": self.description,
            "isBuiltIn": self.is_built_in,
            "persistToFlash": self.persist_to_flash,
            "deadmanLatchMode": self.deadman_latch_mode,
            "hash": h,
            "hashHex": f"{h:04X}",
            "axes": [a.to_dict() for a in self.normalized_axes()],
            "actionMasks": list(self.normalized_action_masks()),
            "conflicts": [c.to_dict() for c in self.detect_conflicts()],
        }

    def to_json(self) -> str:
        return json.dumps(self.to_dict(), ensure_ascii=False, indent=2)

    @classmethod
    def from_dict(cls, obj: Dict[str, Any]) -> "GamepadProfile":
        raw_axes = obj.get("axes")
        if not isinstance(raw_axes, list) or len(raw_axes) != ROBOT_AXIS_COUNT:
            raise ValueError(f"Expected {ROBOT_AXIS_COUNT} axes")
        axes = tuple(AxisBinding.from_dict(item) for item in raw_axes)

        raw_masks = obj.get("actionMasks", obj.get("action_masks"))
        if not isinstance(raw_masks, list) or len(raw_masks) != ROBOT_ACTION_COUNT:
            raise ValueError(f"Expected {ROBOT_ACTION_COUNT} actionMasks")
        masks = tuple(int(m) & 0xFFFF for m in raw_masks)

        return cls(
            id=str(obj.get("id") or "custom_pc"),
            name=str(obj.get("name") or "自訂鍵位"),
            preset_id=int(obj.get("presetId", obj.get("preset_id", proto.KEYMAP_PRESET_CUSTOM))),
            team_tag=str(obj.get("teamTag", obj.get("team_tag", "CUSTOM"))),
            description=str(obj.get("description", "")),
            is_built_in=bool(obj.get("isBuiltIn", obj.get("is_built_in", False))),
            persist_to_flash=bool(obj.get("persistToFlash", obj.get("persist_to_flash", True))),
            deadman_latch_mode=bool(obj.get("deadmanLatchMode", obj.get("deadman_latch_mode", False))),
            axes=axes,
            action_masks=masks,
        )

    @classmethod
    def from_wire_frame(
        cls,
        raw: Union[bytes, bytearray, memoryview],
        existing: Sequence["GamepadProfile"] = (),
    ) -> Optional["GamepadProfile"]:
        if len(raw) != WIRE_FRAME_SIZE:
            return None
        if raw[0] != proto.SOF0 or raw[1] != proto.SOF1:
            return None
        msg_type = raw[2]
        if msg_type not in (proto.MSG_KEYMAP_CFG_UP, proto.MSG_KEYMAP_CFG_DOWN):
            return None
        wire_crc = struct.unpack_from("<H", raw, WIRE_FRAME_SIZE - 2)[0]
        if wire_crc != proto.crc16_ccitt(memoryview(raw)[: WIRE_FRAME_SIZE - 2]):
            return None

        preset_id = raw[4]
        profile_flags = raw[5]
        persist_to_flash = (profile_flags & proto.KEYMAP_FLAG_PERSIST_FLASH) != 0
        deadman_latch = (profile_flags & proto.KEYMAP_FLAG_DEADMAN_LATCH) != 0

        axes_list: List[AxisBinding] = []
        for i in range(ROBOT_AXIS_COUNT):
            base = 6 + i * 4
            src = raw[base] if raw[base] <= proto.SRC_R1_MINUS_L1 else 0
            flags_expo = raw[base + 1]
            inv = (flags_expo & 0x01) != 0
            expo_pct = min(50, (flags_expo >> 1) & 0x7F) * 2
            dz_pct = min(40, raw[base + 2])
            scale_pct = min(200, raw[base + 3])
            axes_list.append(
                AxisBinding(
                    source=src,
                    invert=inv,
                    deadzone_pct=dz_pct,
                    expo_pct=expo_pct,
                    scale_pct=scale_pct,
                )
            )

        masks = tuple(struct.unpack_from("<H", raw, 30 + i * 2)[0] for i in range(ROBOT_ACTION_COUNT))
        wire_hash = struct.unpack_from("<H", raw, 54)[0]
        hash_hex = f"{wire_hash:04X}"
        decoded = cls(
            id=f"wire_{preset_id}_{hash_hex}",
            name=f"自訂遙測同步 ({hash_hex})"
            if preset_id == proto.KEYMAP_PRESET_CUSTOM
            else f"預設 #{preset_id} ({hash_hex})",
            preset_id=preset_id,
            team_tag="CUSTOM" if preset_id == proto.KEYMAP_PRESET_CUSTOM else f"PRESET-{preset_id}",
            description=f"從 Pico 2 W 下行幀 (0x{msg_type:02X}) 解析",
            is_built_in=False,
            persist_to_flash=persist_to_flash,
            deadman_latch_mode=deadman_latch,
            axes=tuple(axes_list),
            action_masks=masks,
        )
        for cand in existing:
            if cand.matches_semantic_layout(decoded):
                return replace(cand, persist_to_flash=persist_to_flash)
        return decoded


_UNBOUND = AxisBinding(proto.SRC_NONE, False, 0, 0, 0)

MC02_DEFAULT = GamepadProfile(
    id="preset_mc02_default",
    name="MC02 原廠標準",
    preset_id=proto.KEYMAP_PRESET_MC02_DEFAULT,
    team_tag="MC02 DEFAULT",
    description="DM-MC02 官方預設直連鍵位：左搖桿前後、右搖桿轉向、雙扳機差控腿高、L1 死區使能。",
    is_built_in=True,
    persist_to_flash=True,
    deadman_latch_mode=False,
    axes=(
        AxisBinding(proto.SRC_LY, False, 6, 15, 100),
        AxisBinding(proto.SRC_RX, False, 6, 20, 100),
        AxisBinding(proto.SRC_R2_MINUS_L2, False, 3, 0, 100),
        _UNBOUND,
        _UNBOUND,
        _UNBOUND,
    ),
    action_masks=(
        proto.BTN_L1,
        proto.BTN_CREATE | proto.BTN_OPTIONS,
        proto.BTN_TRIANGLE,
        proto.BTN_CROSS,
        proto.BTN_CIRCLE,
        proto.BTN_R1,
        proto.BTN_SQUARE,
        proto.BTN_L3,
        proto.BTN_R3,
        proto.BTN_UP,
        proto.BTN_DOWN,
        proto.BTN_LEFT,
    ),
)

YUELU_RM = GamepadProfile(
    id="preset_yuelu_rm",
    name="躍鹿 YueLu 風格",
    preset_id=proto.KEYMAP_PRESET_YUELU_RM,
    team_tag="YUELU DT7",
    description="湖南大學躍鹿 DT7 手感復刻：左桿底盤平動+轉向、右桿雙軸雲台控制（Pitch 反向）、雙扳機調高。",
    is_built_in=True,
    persist_to_flash=True,
    deadman_latch_mode=False,
    axes=(
        AxisBinding(proto.SRC_LY, False, 5, 20, 100),
        AxisBinding(proto.SRC_LX, False, 6, 15, 90),
        AxisBinding(proto.SRC_R2_MINUS_L2, False, 4, 0, 100),
        AxisBinding(proto.SRC_RX, False, 4, 10, 100),
        AxisBinding(proto.SRC_RY, True, 4, 10, 85),
        _UNBOUND,
    ),
    action_masks=(
        proto.BTN_L1,
        proto.BTN_CREATE | proto.BTN_OPTIONS,
        proto.BTN_TRIANGLE,
        proto.BTN_CROSS,
        proto.BTN_CIRCLE,
        proto.BTN_R1,
        proto.BTN_SQUARE,
        proto.BTN_L3,
        proto.BTN_R3,
        proto.BTN_UP,
        proto.BTN_DOWN,
        proto.BTN_LEFT,
    ),
)

SCUT_FPS = GamepadProfile(
    id="preset_scut_fps",
    name="華南虎 SCUT-RL FPS 風格",
    preset_id=proto.KEYMAP_PRESET_SCUT_FPS,
    team_tag="SCUT-RL",
    description="華南理工大學華南虎高機動 FPS 手感：右桿高敏雲台、L2 反向控高+蹲伏、R1 小陀螺、× 鍵快速跳躍。",
    is_built_in=True,
    persist_to_flash=True,
    deadman_latch_mode=False,
    axes=(
        AxisBinding(proto.SRC_LY, False, 5, 15, 100),
        AxisBinding(proto.SRC_LX, False, 6, 10, 80),
        AxisBinding(proto.SRC_L2, True, 4, 0, 100),
        AxisBinding(proto.SRC_RX, False, 3, 25, 110),
        AxisBinding(proto.SRC_RY, False, 3, 20, 90),
        _UNBOUND,
    ),
    action_masks=(
        proto.BTN_L1,
        proto.BTN_CREATE | proto.BTN_OPTIONS,
        proto.BTN_TRIANGLE,
        proto.BTN_L2_DIG,
        proto.BTN_R1,
        proto.BTN_CIRCLE,
        proto.BTN_CROSS,
        proto.BTN_SQUARE,
        proto.BTN_R2_DIG,
        proto.BTN_R3,
        proto.BTN_UP,
        proto.BTN_DOWN,
    ),
)

SJTU_COMP = GamepadProfile(
    id="preset_sjtu_comp",
    name="交龍 SJTU 輪腿風格",
    preset_id=proto.KEYMAP_PRESET_SJTU_COMP,
    team_tag="SJTU COMP",
    description="上海交通大學交龍輪腿對抗預設：LY 速度、RX 轉向、RY 獨立控腿高、LX 偏航與十字鍵俯仰。",
    is_built_in=True,
    persist_to_flash=True,
    deadman_latch_mode=False,
    axes=(
        AxisBinding(proto.SRC_LY, False, 5, 15, 100),
        AxisBinding(proto.SRC_RX, False, 5, 20, 100),
        AxisBinding(proto.SRC_RY, False, 6, 10, 100),
        AxisBinding(proto.SRC_LX, False, 6, 15, 85),
        AxisBinding(proto.SRC_DPAD_Y, False, 0, 0, 60),
        _UNBOUND,
    ),
    action_masks=(
        proto.BTN_L1,
        proto.BTN_CREATE | proto.BTN_OPTIONS,
        proto.BTN_TRIANGLE,
        proto.BTN_CROSS,
        proto.BTN_R2_DIG,
        proto.BTN_R1,
        proto.BTN_SQUARE,
        proto.BTN_CIRCLE,
        proto.BTN_L2_DIG,
        proto.BTN_R3,
        proto.BTN_UP,
        proto.BTN_LEFT,
    ),
)

HKUST_WL = GamepadProfile(
    id="preset_hkust_wl",
    name="港科大 ENTERPRIZE 越障",
    preset_id=proto.KEYMAP_PRESET_HKUST_WL,
    team_tag="HKUST WL",
    description="香港科技大學 ENTERPRIZE 越障預設：高響應轉向與雙扳機腿高差、R1 肩鍵瞬時起跳、△ 鍵 360° 扶正。",
    is_built_in=True,
    persist_to_flash=True,
    deadman_latch_mode=False,
    axes=(
        AxisBinding(proto.SRC_LY, False, 5, 20, 100),
        AxisBinding(proto.SRC_RX, False, 5, 25, 100),
        AxisBinding(proto.SRC_R2_MINUS_L2, False, 4, 0, 100),
        AxisBinding(proto.SRC_LX, False, 6, 15, 90),
        AxisBinding(proto.SRC_RY, False, 5, 15, 85),
        _UNBOUND,
    ),
    action_masks=(
        proto.BTN_L1,
        proto.BTN_CREATE | proto.BTN_OPTIONS,
        proto.BTN_CROSS,
        proto.BTN_DOWN,
        proto.BTN_CIRCLE,
        proto.BTN_LEFT,
        proto.BTN_R1,
        proto.BTN_TRIANGLE,
        proto.BTN_R3,
        proto.BTN_SQUARE,
        proto.BTN_UP,
        proto.BTN_RIGHT,
    ),
)

TEAM_PRESETS: Tuple[GamepadProfile, ...] = (
    MC02_DEFAULT,
    YUELU_RM,
    SCUT_FPS,
    SJTU_COMP,
    HKUST_WL,
)


def preset_by_id(preset_id: int) -> GamepadProfile:
    for p in TEAM_PRESETS:
        if p.preset_id == preset_id:
            return p
    return MC02_DEFAULT
