"""Binary wire protocol matching `protocol/include/ds5_remote/protocol.h` byte-for-byte."""

from __future__ import annotations

import math
import struct
from dataclasses import asdict, dataclass, field
from typing import Dict, List, Optional, Sequence, Tuple, Union

SOF0 = 0xA5
SOF1 = 0x5A
DEFAULT_WIFI_HOST = "192.168.4.1"
DEFAULT_BROADCAST_HOST = "192.168.4.255"
DEFAULT_UDP_PORT = 14550
DEFAULT_PICO_CLI_TCP_PORT = 2323
DEFAULT_BAUDRATE = 921600
TIMEOUT_MS = 80
MAX_FRAME_SIZE = 128

# Message types
MSG_CMD_UP = 0x01
MSG_APP_CMD_UP = 0x02
MSG_APP_HELLO = 0x03
MSG_KEYMAP_CFG_UP = 0x04
MSG_CLI_TX_UP = 0x05
RESERVED_UPLINK_MSG_RANGE = (0x06, 0x07)
MSG_FEEDBACK_DOWN = 0x81
MSG_TELEMETRY_DOWN = 0x82
MSG_ACK_DOWN = 0x83
MSG_BRIDGE_STATUS_DOWN = 0x84
MSG_CLI_RX_DOWN = 0x85
MSG_TELEMETRY_EXT_DOWN = 0x86
MSG_KEYMAP_CFG_DOWN = 0x87
MSG_TELEMETRY_GIMBAL_RESERVED = 0x88
MSG_PICO_DIAG_RESERVED = 0x89

# Fixed frame sizes in bytes
SIZE_CMD_UP = 22
SIZE_APP_CMD_UP = 28
SIZE_APP_HELLO = 8
SIZE_KEYMAP_CFG = 64
SIZE_CLI_TX_UP = 64
SIZE_FEEDBACK_DOWN = 12
SIZE_TELEMETRY_DOWN = 84
SIZE_ACK_DOWN = 24
SIZE_BRIDGE_STATUS_DOWN = 36
SIZE_CLI_RX_DOWN = 64
SIZE_TELEMETRY_EXT_DOWN = 96
SIZE_KEYMAP_CFG_DOWN = 64

EXPECTED_FRAME_SIZES: Dict[int, int] = {
    MSG_CMD_UP: SIZE_CMD_UP,
    MSG_APP_CMD_UP: SIZE_APP_CMD_UP,
    MSG_APP_HELLO: SIZE_APP_HELLO,
    MSG_KEYMAP_CFG_UP: SIZE_KEYMAP_CFG,
    MSG_CLI_TX_UP: SIZE_CLI_TX_UP,
    MSG_FEEDBACK_DOWN: SIZE_FEEDBACK_DOWN,
    MSG_TELEMETRY_DOWN: SIZE_TELEMETRY_DOWN,
    MSG_ACK_DOWN: SIZE_ACK_DOWN,
    MSG_BRIDGE_STATUS_DOWN: SIZE_BRIDGE_STATUS_DOWN,
    MSG_CLI_RX_DOWN: SIZE_CLI_RX_DOWN,
    MSG_TELEMETRY_EXT_DOWN: SIZE_TELEMETRY_EXT_DOWN,
    MSG_KEYMAP_CFG_DOWN: SIZE_KEYMAP_CFG_DOWN,
}

DOWNLINK_MSG_TYPES = frozenset({
    MSG_TELEMETRY_DOWN,
    MSG_ACK_DOWN,
    MSG_BRIDGE_STATUS_DOWN,
    MSG_CLI_RX_DOWN,
    MSG_TELEMETRY_EXT_DOWN,
    MSG_KEYMAP_CFG_DOWN,
})

# 0x02 command IDs (0x02..0x08 are deprecated reserved IDs kept only for wire compatibility)
ACT_EMERGENCY_STOP = 0x01
ACT_PING_SENSORS = 0x02
ACT_CALIBRATE_IMU = 0x03
ACT_SET_IMU_AXIS_MAP = 0x04
ACT_ZERO_HIPS_NOMINAL = 0x05
ACT_ZERO_HIPS_PRESET = 0x06
ACT_SET_HIP_ZERO_CUSTOM = 0x07
ACT_SET_WHEEL_MAP = 0x08
ACT_SET_MODEL_AND_MIT = 0x09
ACT_SET_TORQUE_SCALE = 0x0A
ACT_SET_TELEOP_LIMITS = 0x0B
ACT_ARM_TELEOP = 0x0C
ACT_TIMED_RUN = 0x0D
ACT_RUN_BENCHMARK = 0x0E
ACT_SET_STANDUP_MODE = 0x0F
ACT_TRIGGER_RECOVERY = 0x10
ACT_SET_CHASSIS_MODE = 0x11
ACT_ZERO_HIPS_FLOOR = 0x12
ACT_READ_HIP_DIAG = 0x13
ACT_ZERO_HIPS_MEASURED = 0x14
ACT_CLEAR_HIP_ERROR = 0x15
ACT_SET_IDLE_HIP_POLL = 0x16
ACT_STAND_PREFLIGHT = 0x17
ACT_SET_SAFE_PROFILE = 0x18
ACT_SET_BUZZER_CFG = 0x19
ACT_SET_PRECROUCH_CFG = 0x1A
ACT_SET_WHEEL_TUNE_CFG = 0x1B
ACT_SET_HIP_COMP = 0x1F

# 0x18 safe profile bounds (p0..p5, 0xFF read-only query)
SAFE_PROFILE_MAX = 5
SAFE_PROFILE_QUERY = 0xFF
PRIMARY_DEFAULT_PROFILE_IDX = 4
DEFAULT_LAUNCH_DURATION_MS = 8000

# 0x19 buzzer control ops & tiers (Tier 1 TIM12_CH2 NPWM / Tier 2 ADPCM)
BUZZER_OP_QUERY = 0
BUZZER_OP_UNMUTE = 1
BUZZER_OP_MUTE_STOP = 2
BUZZER_OP_TEST_TONE = 3
BUZZER_TONE_MAX = 15
BUZZER_TIER_NPWM = 1
BUZZER_TIER_ADPCM = 2

# 0x1A Stage-0 Auto-PreCrouch control ops, bounds & defaults (Run 18+ v4.1.0)
PRECROUCH_OP_QUERY = 0
PRECROUCH_OP_DISABLE = 1
PRECROUCH_OP_ENABLE = 2
PRECROUCH_RAMP_MS_MIN = 500
PRECROUCH_RAMP_MS_MAX = 2500
PRECROUCH_RAMP_MS_DEFAULT = 1200
PRECROUCH_MAX_TAU_CNM_MIN = 600
PRECROUCH_MAX_TAU_CNM_MAX = 1800
PRECROUCH_MAX_TAU_CNM_DEFAULT = 1400
PRECROUCH_FF_SCALE_PCT_MIN = 0
PRECROUCH_FF_SCALE_PCT_MAX = 100
PRECROUCH_FF_SCALE_PCT_DEFAULT = 45
PRECROUCH_TIMEOUT_MS_MIN = 1500
PRECROUCH_TIMEOUT_MS_MAX = 4000
PRECROUCH_TIMEOUT_MS_DEFAULT = 3000
PRECROUCH_UNSUPPORTED_FALLBACK_MSG = "固件默认随档位自动启用（P0/P2–P5 开启，P1 关闭）"

# 0x1B wheel/rock-damping online tuning ops, bounds & defaults
WHEEL_TUNE_OP_QUERY = 0
WHEEL_TUNE_OP_RESET = 1
WHEEL_TUNE_OP_APPLY = 2
WHEEL_TUNE_GAIN_MIN = 0
WHEEL_TUNE_GAIN_MAX = 50
WHEEL_TUNE_GAIN_DEFAULT = 0
WHEEL_TUNE_UNCHANGED_I16 = -1
WHEEL_TUNE_DQW_MIN = 50
WHEEL_TUNE_DQW_MAX = 100
WHEEL_TUNE_DQW_DEFAULT = 100
WHEEL_TUNE_FIR_MIN = 50
WHEEL_TUNE_FIR_MAX = 100
WHEEL_TUNE_FIR_DEFAULT = 100
WHEEL_TUNE_PITCH_BIAS_MIN = -300
WHEEL_TUNE_PITCH_BIAS_MAX = 300
WHEEL_TUNE_PITCH_BIAS_DEFAULT = 0
WHEEL_TUNE_PITCH_UNCHANGED = -32768
WHEEL_TUNE_FLAG_MODIFIED = 1 << 0
WHEEL_TUNE_UNSUPPORTED_FALLBACK_MSG = "固件使用内置轮控参数（暂未启用 0x1B 在线调参）"

# 0x1F hip decoupling compensation bounds & defaults
HIP_COMP_KP_MIN = 50
HIP_COMP_KP_MAX = 300
HIP_COMP_FF_MIN = 50
HIP_COMP_FF_MAX = 300
HIP_COMP_COULOMB_MIN = 0
HIP_COMP_COULOMB_MAX = 600
HIP_COMP_MAX_TAU_MIN = 0
HIP_COMP_MAX_TAU_MAX = 3000
HIP_COMP_CODES: Tuple[str, ...] = ("LF", "LR", "RF", "RR")
HIP_COMP_DEFAULTS: Dict[int, Tuple[int, int, int, int]] = {
    0: (100, 100, 0, 1800),
    1: (100, 100, 0, 1800),
    2: (180, 130, 240, 3000),
    3: (100, 100, 0, 1800),
}

# 0x17 read-only P2 preflight schema tag
STAND_PREFLIGHT_V1_P2 = 0x5102

# 0x12 floor zero ops
ZERO_FLOOR_OP_CHECK = 0
ZERO_FLOOR_OP_COMMIT = 1
ZERO_FLOOR_OP_SHOW = 2

# Firmware sync & bus isolation metadata
FIRMWARE_SYNC_TAG = "v6.3 v5 · P4 · 0.8s 断连刹停"
BUS_FDCAN1_SUMMARY = "FDCAN1: 四髖 CyberGear (LF=5, LR=3, RF=4, RR=2) · 獨立匯流排"
BUS_FDCAN2_SUMMARY = "FDCAN2: 雙輪電調 / 雲台 (與四髖 FDCAN1 硬隔離)"

# Verified forensic audit of ds5_battery (Walk 9 DS5 BT disconnect, pico_flags 0x35->0x34, ds5_battery 1->0):
# - Pico 2 W firmware (firmware/pico_bridge/src/main.c:177,290,711,715) passes ctl->battery verbatim to 0x84
#   and 0x01 (forwarded by MC02 into 0x82). Zero 0/1 boolean clamping exists in Pico 2 W, MC02 adapter,
#   Android, or PC Console.
# - Bluepad32 (uni_hid_parser_ds5.c:30,176,825-827) parses Sony DualSense BT Report 0x31 byte 54
#   (r->status & 0x0F) and computes: ctl->battery = (r->status & 0x0F) * 25 + 1.
#     * raw=0: disconnected or battery telemetry unavailable (never alert on raw=0).
#     * raw=1: DualSense Level 0 (0%..9%, genuinely critically empty).
#     * raw=26: DualSense Level 1 (10%..19%, critically low).
#     * raw=51..251: Levels 2..10 (20%..100%).
DS5_LOW_BATTERY_RAW_THRESHOLD = 38
DS5_BT_DROPPED_BANNER = "DS5 手柄蓝牙断连！底盘执行 0.8s 受控刹停后停机，请检查手柄电量与连接"
DS5_BT_DROPPED_MARKER = "DS5_BT_DROPPED"


def is_ds5_low_battery(ds5_online: bool, battery_raw: int) -> bool:
    """Return True iff DS5 is online and battery_raw is in 1..38 (never false-alarming on raw=0)."""
    return bool(ds5_online) and 1 <= int(battery_raw) <= DS5_LOW_BATTERY_RAW_THRESHOLD


def ds5_battery_pct(battery_raw: int) -> int:
    """Convert raw 0..255 DS5 battery byte to rounded percentage (0 when <=0)."""
    raw = int(battery_raw)
    if raw <= 0:
        return 0
    return round(min(255, raw) * 100 / 255)


def format_ds5_battery_label(battery_raw: int) -> str:
    """Format DS5 battery raw value with explicit <10% label for Bluepad32 Level 0 (raw=1)."""
    raw = int(battery_raw)
    if raw <= 0:
        return "--"
    if raw == 1:
        return "<10% (raw=1)"
    return f"{round(min(255, raw) * 100 / 255)}% (raw={raw})"


def format_ds5_low_battery_message(battery_raw: int) -> str:
    return f"DS5 手柄电量极低 ({format_ds5_battery_label(battery_raw)})！请立即充电，避免行驶中蓝牙断连"


def format_ds5_low_battery_arm_hint(battery_raw: int) -> str:
    return f"警告：DS5 手柄电量极低 ({format_ds5_battery_label(battery_raw)})，建议充电后再进入遥控，避免行驶中蓝牙断连"

# Command / observation physical limits (v6.3)
OBS_DIM_V63 = 145
OBS_STACK_V63 = 5
OBS_STEP_DIM_V63 = 29
HIP_Q_LIMIT_RAD = 0.80
HIP_PAIR_DIFF_MIN_RAD = -1.16
HIP_PAIR_DIFF_MAX_RAD = 1.06
HIP_TORQUE_LIMIT_NM = 18.0
WHEEL_TORQUE_LIMIT_NM = 4.1633

# Stage-0 flat-floor Auto-PreCrouch readiness gates (v4.0.1)
STAGE0_DEFAULT_ENABLED_PROFILES = frozenset({0, 2, 3, 4, 5})
STAGE0_HIP_Q_LIMIT_RAD = 1.30
STAGE0_PAIR_DIFF_MIN_RAD = -1.28
STAGE0_PAIR_DIFF_MAX_RAD = 1.06
STAGE0_MIN_UP_Z = 0.819
STAGE0_MAX_TILT_DEG = 35.0
STRICT_RL_MIN_UP_Z = 0.966
STRICT_RL_MAX_TILT_DEG = 15.0
CROUCH_FOLD_MIN_RAD = 0.45
CROUCH_FOLD_MAX_RAD = 0.84
CROUCH_SWING_MIN_RAD = -0.12
CROUCH_SWING_MAX_RAD = 0.05
CROUCH_ASYM_MAX_RAD = 0.08
LAUNCH_DURATION_PRESETS_S: Tuple[int, ...] = (6, 8, 10)
BATTERY_RECOMMENDED_MIN_V = 23.0

# 0x09 SET_MODEL_AND_MIT bitmasks
MODEL_MIT_BIT_FULL = 1 << 0
MODEL_MIT_BIT_PURE_TORQUE = 1 << 1
MODEL_MIT_BIT_LQR_ROUTE = 1 << 2
MODEL_MIT_BIT_LEGACY_DIRECT = 1 << 3

# 0x83 ACK detail codes for 0x0C / 0x0D / 0x15
ACK_DETAIL_IMU_OFFLINE = 0x100
ACK_DETAIL_STOP_INCOMPLETE = 0x200
ACK_DETAIL_HIP_ONLINE_HEALTHY = 0x1501

# 0x14 ZERO_HIPS_MEASURED ACK detail_u32 / reserved_u32 bitmasks
ZERO_MEASURED_NS_HIP_MOVING = 1 << 0
ZERO_MEASURED_NS_SAMPLE_SKEW = 1 << 1
ZERO_MEASURED_NS_GYRO_MOVING = 1 << 2
ZERO_MEASURED_NS_IMU_TILT_Z = 1 << 3
ZERO_MEASURED_NS_IMU_TILT_XY = 1 << 4

ZERO_MEASURED_OFFLINE_HIP_LF = 1 << 0
ZERO_MEASURED_OFFLINE_HIP_LR = 1 << 1
ZERO_MEASURED_OFFLINE_HIP_RF = 1 << 2
ZERO_MEASURED_OFFLINE_HIP_RR = 1 << 3
ZERO_MEASURED_OFFLINE_IMU = 1 << 4

ZERO_MEASURED_RSV_FLASH_OK = 1 << 0
ZERO_MEASURED_RSV_FLASH_ERR = 1 << 1

ACT_PICO_RUMBLE_LED_TEST = 0x20
ACT_PICO_LOCK_DS5_MAC = 0x21
ACT_PICO_FORGET_BT_KEYS = 0x22
ACT_PICO_ENTER_BOOTSEL = 0x23
PICO_BOOTSEL_MAGIC = 0xB0
ACT_PICO_GET_KEYMAP = 0x24
ACT_PICO_GET_VERSION = 0x25

# 0x25 Pico capability flags (reserved_u32)
PICO_CAP_CLI_0X05 = 1 << 0
PICO_CAP_PROFILE_0X18 = 1 << 1
PICO_CAP_SWD_STAGE = 1 << 2
PICO_CAP_SELF_OTA = 1 << 3

# 0x07 custom hip zero offsets & 9:1 single-turn wrap recovery (v4.2.0)
HIP_ZERO_CUSTOM_LIMIT_MRAD = 12500
HIP_ZERO_CUSTOM_RSV_FLASH_OK = 1 << 0
HIP_ZERO_CUSTOM_RSV_FLASH_ERR = 1 << 1
ONE_ROTOR_TURN_RAD = 2.0 * math.pi / 9.0
ONE_ROTOR_TURN_MRAD = ONE_ROTOR_TURN_RAD * 1000.0
HIP_SIGNS: Tuple[float, float, float, float] = (-1.0, -1.0, 1.0, 1.0)
HIP_MIRROR_INDEX: Tuple[int, int, int, int] = (2, 3, 0, 1)
HIP_WRAP_STATIONARY_GYRO_MAX_RAD_S = 0.15
HIP_WRAP_ASYM_TRIGGER_RAD = 0.50
HIP_WRAP_VALID_Q_MAX_RAD = 1.25
HIP_WRAP_VALID_PAIR_DIFF_MIN_RAD = -1.24
HIP_WRAP_VALID_PAIR_DIFF_MAX_RAD = 1.02
HIP_WRAP_MIRROR_TOL_RAD = 0.25
HIP_WRAP_SAFETY_CONFIRM_MSG = "仅在未动车/物理姿态与对侧对称时使用"
HISTORICAL_FAULT5_CLEARED_MSG = "上次锁存故障: 超限 (已修正，可直接进遥控)"
HISTORICAL_FAULT7_CLEARED_MSG = "上次锁存故障: 起身超时 (已就绪，可直接进遥控)"
HISTORICAL_FAULT13_CLEARED_MSG = "上次锁存故障: 启动反馈缺失 (已就绪，可直接进遥控)"
RL_FAULT_START_FEEDBACK = 13
RL_FAULT_EMERGENCY_STOP = 16
TELEOP_START_FEEDBACK_RETRY_DELAY_S = 0.35
NONBLOCKING_HISTORICAL_FAULTS = frozenset({5, 7, 13})

# v4.3.0 / v4.1 verified unlimited DS5 teleop defaults & hard caps (0x0B / 0x0C)
TELEOP_DEFAULT_VX_MPS = 0.70
TELEOP_DEFAULT_WZ_RAD_S = 1.20
TELEOP_DEFAULT_DZ_M = 0.05
TELEOP_HARD_CAP_VX_MPS = 1.20
TELEOP_HARD_CAP_WZ_RAD_S = 2.50
TELEOP_HARD_CAP_DZ_M = 0.05
TELEOP_STATIONARY_GYRO_MAX_RAD_S = 0.40
TELEOP_DS5_WARNING_MSG = "请打开 DS5 手柄"
TELEOP_BANNER_STANDBY_MSG = "遥控待命已就绪 (无限时长) · 轻点一下 DS5 L1 起身并锁定使能 · 再点 L1 或按 ○ 0ms 急停"
TELEOP_BANNER_ACTIVE_MSG = "遥控行驶中 · 左摇杆前后 / 右摇杆转向 / L2·R2 主动升降 (±5cm) · 再点 L1 或 ○ 急停"

# Reserved future gimbal/shoot/referee command ID block
RESERVED_GIMBAL_CMD_RANGE = (0x30, 0x3F)

DEPRECATED_ACT_IDS = frozenset({
    ACT_CALIBRATE_IMU,
    ACT_SET_IMU_AXIS_MAP,
    ACT_ZERO_HIPS_NOMINAL,
    ACT_ZERO_HIPS_PRESET,
    ACT_SET_WHEEL_MAP,
})
RETIRED_ACT_IDS = frozenset({ACT_ZERO_HIPS_FLOOR})

# 0x83 ACK status codes
ACK_OK = 0x00
ACK_ERR_ARMED = 0x01
ACK_ERR_SENSOR_OFFLINE = 0x02
ACK_ERR_INVALID_ARG = 0x03
ACK_ERR_NOT_STATIONARY = 0x04
ACK_ERR_UNSUPPORTED = 0x05

# 0x82 status_flags bitmasks
TLM_STATUS_ARMED = 1 << 0
TLM_STATUS_HW_ENABLED = 1 << 1
TLM_STATUS_IMU_ONLINE = 1 << 2
TLM_STATUS_HIPS_ONLINE = 1 << 3
TLM_STATUS_WHEELS_ONLINE = 1 << 4
TLM_STATUS_DS5_ONLINE = 1 << 5
TLM_STATUS_DS5_DEADMAN = 1 << 6
TLM_STATUS_FULL_MODEL = 1 << 7

# 0x82 config_flags bitmasks
TLM_CFG_PURE_TORQUE = 1 << 0
TLM_CFG_WL_ESC_SHIFT = 1
TLM_CFG_WR_ESC_SHIFT = 3
TLM_CFG_WL_SIGN_NEG = 1 << 5
TLM_CFG_WR_SIGN_NEG = 1 << 6
TLM_CFG_PICO_BT_ONLINE = 1 << 7

# 0x82 motor_online_mask bitmasks
MOTOR_MASK_HIP_LF = 1 << 0
MOTOR_MASK_HIP_LR = 1 << 1
MOTOR_MASK_HIP_RF = 1 << 2
MOTOR_MASK_HIP_RR = 1 << 3
MOTOR_MASK_WHEEL_L = 1 << 4
MOTOR_MASK_WHEEL_R = 1 << 5

# 0x84 bridge_flags bitmasks
BRIDGE_FLAG_BT_CONNECTED = 1 << 0
BRIDGE_FLAG_DEADMAN_L1 = 1 << 1
BRIDGE_FLAG_MC02_ALIVE = 1 << 2
BRIDGE_FLAG_MAC_LOCKED = 1 << 3
BRIDGE_FLAG_BLE_CONNECTED = 1 << 4
BRIDGE_FLAG_WIFI_AP_UP = 1 << 5

# 0x86 guard_flags bitmasks
GUARD_PITCH_OK = 1 << 0
GUARD_ROLL_OK = 1 << 1
GUARD_GYRO_OK = 1 << 2
GUARD_V_EST_OK = 1 << 3
GUARD_HIP_NOM_OK = 1 << 4
GUARD_STAGGER_OK = 1 << 5
GUARD_HIP_DIFF_TRIPPED = 1 << 6
GUARD_GIMBAL_HOLD_ACTIVE = 1 << 7

# DS5 physical buttons
BTN_CROSS = 1 << 0
BTN_CIRCLE = 1 << 1
BTN_SQUARE = 1 << 2
BTN_TRIANGLE = 1 << 3
BTN_L1 = 1 << 4
BTN_R1 = 1 << 5
BTN_L2_DIG = 1 << 6
BTN_R2_DIG = 1 << 7
BTN_L3 = 1 << 8
BTN_R3 = 1 << 9
BTN_UP = 1 << 10
BTN_DOWN = 1 << 11
BTN_LEFT = 1 << 12
BTN_RIGHT = 1 << 13
BTN_CREATE = 1 << 14
BTN_OPTIONS = 1 << 15

# Dynamic keymap axis source IDs
SRC_NONE = 0
SRC_LX = 1
SRC_LY = 2
SRC_RX = 3
SRC_RY = 4
SRC_L2 = 5
SRC_R2 = 6
SRC_R2_MINUS_L2 = 7
SRC_DPAD_Y = 8
SRC_DPAD_X = 9
SRC_R1_MINUS_L1 = 10

# Keymap preset IDs
KEYMAP_PRESET_MC02_DEFAULT = 0
KEYMAP_PRESET_YUELU_RM = 1
KEYMAP_PRESET_SCUT_FPS = 2
KEYMAP_PRESET_SJTU_COMP = 3
KEYMAP_PRESET_HKUST_WL = 4
KEYMAP_PRESET_CUSTOM = 255

# Keymap profile flags
KEYMAP_FLAG_PERSIST_FLASH = 1 << 0
KEYMAP_FLAG_DEADMAN_LATCH = 1 << 1

# Standup mode / phase / chassis mode enums (0x0F strictly 0..4)
STANDUP_MODE_RL_UNIFIED_HEADLESS = 0
STANDUP_MODE_LQR_HEADLESS = 1
STANDUP_MODE_RL_UNIFIED_FULL = 2
STANDUP_MODE_LQR_TO_RL_FULL = 3
STANDUP_MODE_LEGACY_DIRECT = 4
STANDUP_MODE_MAX = 4

STANDUP_PHASE_IDLE = 0
STANDUP_PHASE_RAMP = 1
STANDUP_PHASE_GATE_HOLD = 2
STANDUP_PHASE_BLEND = 3
STANDUP_PHASE_RL_ACTIVE = 4
STANDUP_PHASE_RECOVERY = 5
STANDUP_PHASE_FAULT = 6

CHASSIS_MODE_FOLLOW = 0
CHASSIS_MODE_SPIN = 1
CHASSIS_MODE_INDEPENDENT = 2
CHASSIS_MODE_CROUCH = 3

NOMINAL_HIPS_RAD = (0.425, -0.225, 0.425, -0.225)
PRESET_HIP_OFFSETS_RAD = (0.1679, -1.9874, -0.1683, 1.9870)
HIP_NAMES = ("LF 左前 (ID5)", "LR 左後 (ID3)", "RF 右前 (ID4)", "RR 右後 (ID2)")

_APP_HELLO_STRUCT = struct.Struct("<BBBBBBH")
_APP_CMD_STRUCT = struct.Struct("<BBBBBB4h3fH")
_CMD_UP_STRUCT = struct.Struct("<BBBBhhhhHHHBBH")
_FEEDBACK_STRUCT = struct.Struct("<10BH")
_TELEMETRY_STRUCT = struct.Struct("<BBBBI4B29h2B3H4BH")
_ACK_STRUCT = struct.Struct("<6B4h2IH")
_BRIDGE_STATUS_STRUCT = struct.Struct("<4BI2B6s4h6H")
_CLI_RX_STRUCT = struct.Struct("<5B57sH")
_CLI_TX_STRUCT = _CLI_RX_STRUCT
_TELEMETRY_EXT_STRUCT = struct.Struct("<4BI8h4B2B4B19hHhH6BH8sH")

assert _CMD_UP_STRUCT.size == SIZE_CMD_UP
assert _APP_CMD_STRUCT.size == SIZE_APP_CMD_UP
assert _APP_HELLO_STRUCT.size == SIZE_APP_HELLO
assert _FEEDBACK_STRUCT.size == SIZE_FEEDBACK_DOWN
assert _TELEMETRY_STRUCT.size == SIZE_TELEMETRY_DOWN
assert _ACK_STRUCT.size == SIZE_ACK_DOWN
assert _BRIDGE_STATUS_STRUCT.size == SIZE_BRIDGE_STATUS_DOWN
assert _CLI_RX_STRUCT.size == SIZE_CLI_RX_DOWN
assert _CLI_TX_STRUCT.size == SIZE_CLI_TX_UP
assert _TELEMETRY_EXT_STRUCT.size == SIZE_TELEMETRY_EXT_DOWN


def expected_frame_size(msg_type: int) -> int:
    return EXPECTED_FRAME_SIZES.get(msg_type & 0xFF, 0)


def crc16_ccitt(data: Union[bytes, bytearray, memoryview]) -> int:
    """CRC-16/CCITT-FALSE (poly=0x1021, init=0xFFFF) matching protocol.h."""
    crc = 0xFFFF
    for b in data:
        crc ^= (b & 0xFF) << 8
        for _ in range(8):
            if crc & 0x8000:
                crc = ((crc << 1) ^ 0x1021) & 0xFFFF
            else:
                crc = (crc << 1) & 0xFFFF
    return crc


def rl_mode_name(mode: int) -> str:
    return {
        0: "Disabled (安全鎖定)",
        1: "SoftStart (緩啟動)",
        2: "Active (閉環平衡)",
        3: "Fault (故障保護)",
    }.get(mode, f"Unknown({mode})")


def rl_fault_name(fault: int) -> str:
    return {
        0: "無故障",
        1: "IMU 超時離線 (ImuTimeout)",
        2: "髖關節超時離線 (HipTimeout)",
        3: "驅動輪超時離線 (WheelTimeout)",
        4: "機身傾角超限 (TiltExceeded)",
        5: "髖角行程/差角超限 (JointLimitExceeded)",
        6: "類神經網路推論異常 (InferenceFailed)",
        7: "起身逾時 (StandupTimeout)",
        8: "CAN 發送失敗 (CanTxFailed)",
        13: "啟動反饋缺失 (StartFeedback)",
        16: "急停鎖存 (EmergencyStop)",
    }.get(fault, f"未知故障({fault})")


def model_kind_name(kind: int) -> str:
    return "kFullVehicle (145D)" if kind else "kChassisOnly (145D)"


def resolve_standup_from_0x09(arg_u8: int) -> Tuple[int, int, int]:
    """Decode 0x09 arg_u8 bits 0..3 into (model_kind, mit_target, standup_target)."""
    model_kind = 1 if (arg_u8 & MODEL_MIT_BIT_FULL) != 0 else 0
    mit_target = 1 if (arg_u8 & MODEL_MIT_BIT_PURE_TORQUE) != 0 else 0
    legacy_direct = (arg_u8 & MODEL_MIT_BIT_LEGACY_DIRECT) != 0
    lqr_route = (arg_u8 & MODEL_MIT_BIT_LQR_ROUTE) != 0
    if legacy_direct:
        standup_target = STANDUP_MODE_LEGACY_DIRECT
    elif lqr_route:
        standup_target = STANDUP_MODE_LQR_TO_RL_FULL if model_kind else STANDUP_MODE_LQR_HEADLESS
    else:
        standup_target = (
            STANDUP_MODE_RL_UNIFIED_FULL if model_kind else STANDUP_MODE_RL_UNIFIED_HEADLESS
        )
    return (model_kind, mit_target, standup_target)


def ack_status_message(status: int) -> str:
    return {
        ACK_OK: "執行成功",
        ACK_ERR_ARMED: "底盤處於解鎖態，請先點擊【急停 / 鎖定】後再執行操作",
        ACK_ERR_SENSOR_OFFLINE: "關鍵感測器或電機無回饋，請檢查 CAN / 24V 供電",
        ACK_ERR_INVALID_ARG: "參數越界或格式非法",
        ACK_ERR_NOT_STATIONARY: "取樣期間偵測到車身晃動，請保持靜止後重試",
        ACK_ERR_UNSUPPORTED: "目標韌體不支援該指令",
    }.get(status, f"未知應答狀態 ({status})")


def preflight_fault_message(fault: int) -> str:
    return {
        0: "無故障",
        4: "TILT_EXCEEDED · 啟動傾角超限",
        5: "關節角或髖差超限",
        9: "擺角超限",
        10: "START_FOLD · 折疊量超限（以韌體拒絕為準）",
        11: "左右腿不對稱",
        12: "運動速度超限",
        13: "缺少三輪新鮮有效 MIT 回饋",
        14: "回饋幀異常",
        15: "控制採樣間隙超限",
        16: "急停狀態",
    }.get(fault, f"韌體拒絕 fault={fault}")


def ack_detail_message(
    cmd_id: int,
    status: int,
    result_i16: Sequence[int],
    detail_u32: int,
    reserved_u32: int = 0,
) -> str:
    if cmd_id == ACT_STAND_PREFLIGHT:
        fault_code = int(result_i16[0]) if len(result_i16) >= 1 else -1
        schema_tag = (int(result_i16[1]) & 0xFFFF) if len(result_i16) >= 2 else 0
        schema_ok = (
            len(result_i16) >= 4
            and schema_tag == STAND_PREFLIGHT_V1_P2
            and reserved_u32 == 0
        )
        if status == ACK_ERR_UNSUPPORTED:
            return "韌體不支援 0x17 V1 P2，或當前配置不符合 P2"
        if not schema_ok:
            return f"schema=0x{schema_tag:04X}, nonce=0x{detail_u32:08X}, rsv=0x{reserved_u32:X}"
        cfg_ver = (int(result_i16[2]) & 0xFFFF) | ((int(result_i16[3]) & 0xFFFF) << 16)
        if status == ACK_OK and fault_code == 0:
            return f"P2 V1 通過 (0x5102), cfg=0x{cfg_ver:08X}, nonce=0x{detail_u32:08X}"
        if status == ACK_ERR_NOT_STATIONARY:
            return f"{preflight_fault_message(fault_code)} (cfg=0x{cfg_ver:08X}, nonce=0x{detail_u32:08X})"
        return f"fault={fault_code} ({preflight_fault_message(fault_code)}), cfg=0x{cfg_ver:08X}, nonce=0x{detail_u32:08X}"
    if cmd_id == ACT_ZERO_HIPS_FLOOR and len(result_i16) >= 4:
        mrad = f"LF/LR/RF/RR={result_i16[0]}/{result_i16[1]}/{result_i16[2]}/{result_i16[3]} mrad"
        if detail_u32 != 0:
            return f"{mrad}, detail=0x{detail_u32:X}"
        return mrad
    if cmd_id == ACT_ZERO_HIPS_MEASURED:
        parts = []
        if len(result_i16) >= 4 and (status == ACK_OK or any(v != 0 for v in result_i16[:4])):
            parts.append(
                f"LF/LR/RF/RR={result_i16[0]}/{result_i16[1]}/{result_i16[2]}/{result_i16[3]} mrad"
            )
        if status == ACK_ERR_NOT_STATIONARY and detail_u32 != 0:
            ns_bits = (
                (ZERO_MEASURED_NS_HIP_MOVING, "hip_moving"),
                (ZERO_MEASURED_NS_SAMPLE_SKEW, "sample_skew"),
                (ZERO_MEASURED_NS_GYRO_MOVING, "gyro_moving"),
                (ZERO_MEASURED_NS_IMU_TILT_Z, "imu_tilt_z"),
                (ZERO_MEASURED_NS_IMU_TILT_XY, "imu_tilt_xy"),
            )
            flags = [name for bit, name in ns_bits if (detail_u32 & bit) != 0]
            known_mask = sum(bit for bit, _ in ns_bits)
            extra = detail_u32 & ~known_mask
            if extra != 0:
                flags.append(f"extra=0x{extra:X}")
            parts.append(f"not_stationary(0x{detail_u32:X}: {', '.join(flags)})")
        elif status == ACK_ERR_SENSOR_OFFLINE and detail_u32 != 0:
            off_bits = (
                (ZERO_MEASURED_OFFLINE_HIP_LF, "LF"),
                (ZERO_MEASURED_OFFLINE_HIP_LR, "LR"),
                (ZERO_MEASURED_OFFLINE_HIP_RF, "RF"),
                (ZERO_MEASURED_OFFLINE_HIP_RR, "RR"),
                (ZERO_MEASURED_OFFLINE_IMU, "IMU"),
            )
            flags = [name for bit, name in off_bits if (detail_u32 & bit) != 0]
            known_mask = sum(bit for bit, _ in off_bits)
            extra = detail_u32 & ~known_mask
            if extra != 0:
                flags.append(f"extra=0x{extra:X}")
            parts.append(f"offline(0x{detail_u32:X}: {', '.join(flags)})")
        elif detail_u32 != 0:
            parts.append(f"detail=0x{detail_u32:X}")
        if status == ACK_OK:
            if (reserved_u32 & ZERO_MEASURED_RSV_FLASH_OK) != 0:
                parts.append("Sector 7 Flash persisted OK")
            if (reserved_u32 & ZERO_MEASURED_RSV_FLASH_ERR) != 0:
                parts.append("Sector 7 Flash write error (RAM updated)")
            extra_rsv = reserved_u32 & ~(ZERO_MEASURED_RSV_FLASH_OK | ZERO_MEASURED_RSV_FLASH_ERR)
            if extra_rsv != 0:
                parts.append(f"rsv=0x{reserved_u32:X}")
        elif reserved_u32 != 0:
            parts.append(f"rsv=0x{reserved_u32:X}")
        return ", ".join(parts)
    if cmd_id == ACT_PING_SENSORS:
        if status == ACK_OK and len(result_i16) >= 4:
            return (
                f"offsets LF/LR/RF/RR={int(result_i16[0])}/{int(result_i16[1])}/"
                f"{int(result_i16[2])}/{int(result_i16[3])} mrad, online=0x{detail_u32:02X}"
            )
        if detail_u32 != 0:
            return f"detail=0x{detail_u32:X}"
        return ""
    if cmd_id == ACT_SET_HIP_ZERO_CUSTOM:
        parts: List[str] = []
        if status == ACK_OK and len(result_i16) >= 4:
            parts.append(
                f"applied LF/LR/RF/RR={int(result_i16[0])}/{int(result_i16[1])}/"
                f"{int(result_i16[2])}/{int(result_i16[3])} mrad"
            )
            parts.append(f"cfg=0x{detail_u32:08X}")
            if (reserved_u32 & HIP_ZERO_CUSTOM_RSV_FLASH_OK) != 0:
                parts.append("Sector 7 Flash persisted OK")
            elif (reserved_u32 & HIP_ZERO_CUSTOM_RSV_FLASH_ERR) != 0:
                parts.append("Sector 7 Flash write error (RAM updated)")
            else:
                parts.append("legacy RAM-only")
            extra_rsv = reserved_u32 & ~(HIP_ZERO_CUSTOM_RSV_FLASH_OK | HIP_ZERO_CUSTOM_RSV_FLASH_ERR)
            if extra_rsv != 0:
                parts.append(f"rsv=0x{reserved_u32:X}")
            return ", ".join(parts)
        if detail_u32 != 0:
            parts.append(f"detail=0x{detail_u32:X}")
        if reserved_u32 != 0:
            parts.append(f"rsv=0x{reserved_u32:X}")
        return ", ".join(parts)
    if (
        cmd_id == ACT_CLEAR_HIP_ERROR
        and status == ACK_ERR_UNSUPPORTED
        and detail_u32 == ACK_DETAIL_HIP_ONLINE_HEALTHY
    ):
        return "target hip is online and healthy; MCU refused MIT 0xFB clear (0x1501)"
    if cmd_id in (ACT_READ_HIP_DIAG, ACT_CLEAR_HIP_ERROR, ACT_SET_IDLE_HIP_POLL):
        parts: List[str] = []
        if len(result_i16) >= 4 and any(v != 0 for v in result_i16):
            parts.append(f"r={result_i16[0]}/{result_i16[1]}/{result_i16[2]}/{result_i16[3]}")
        if detail_u32 != 0:
            parts.append(f"detail=0x{detail_u32:X}")
        if reserved_u32 != 0:
            parts.append(f"rsv=0x{reserved_u32:X}")
        return ", ".join(parts)
    if cmd_id in (ACT_ARM_TELEOP, ACT_TIMED_RUN) and status == ACK_ERR_SENSOR_OFFLINE:
        parts = []
        if (detail_u32 & ACK_DETAIL_IMU_OFFLINE) != 0:
            parts.append("IMU 離線 (0x100)")
        if (detail_u32 & ACK_DETAIL_STOP_INCOMPLETE) != 0:
            parts.append("停機未完成 StopIncomplete (0x200)")
        if parts:
            rem = detail_u32 & ~(ACK_DETAIL_IMU_OFFLINE | ACK_DETAIL_STOP_INCOMPLETE)
            if rem != 0:
                parts.append(f"detail=0x{rem:X}")
            return " / ".join(parts)
        if detail_u32 != 0:
            return f"detail=0x{detail_u32:X}"
    if status == ACK_OK and cmd_id == ACT_SET_STANDUP_MODE and len(result_i16) >= 2:
        return (
            f"standup={standup_mode_code(result_i16[0])}({result_i16[0]}), "
            f"model={model_kind_name(result_i16[1])}"
        )
    if status == ACK_OK and cmd_id == ACT_SET_MODEL_AND_MIT and len(result_i16) >= 3:
        mit_lbl = "PureTorque" if result_i16[1] else "Impedance"
        return (
            f"model={model_kind_name(result_i16[0])}, mit={mit_lbl}, "
            f"standup={standup_mode_code(result_i16[2])}({result_i16[2]})"
        )
    if status == ACK_OK and cmd_id == ACT_RUN_BENCHMARK and len(result_i16) >= 3:
        return f"min/avg/max={result_i16[0]}/{result_i16[1]}/{result_i16[2]} us"
    if status == ACK_OK and cmd_id == ACT_SET_SAFE_PROFILE and len(result_i16) >= 4:
        pidx = int(result_i16[0])
        p_lbl = "custom" if pidx < 0 else f"p{pidx}"
        sm = int(result_i16[1])
        hip_nm = int(result_i16[2]) / 100.0
        whl_nm = int(result_i16[3]) / 100.0
        start_deg = (reserved_u32 & 0xFFFF) / 100.0
        run_deg = ((reserved_u32 >> 16) & 0xFFFF) / 100.0
        return (
            f"profile={p_lbl} ({standup_mode_code(sm)}), raw_lim={hip_nm:.2f}/{whl_nm:.4f} Nm, "
            f"cfg=0x{detail_u32:08X}, tilt={start_deg:.2f}/{run_deg:.2f}°"
        )
    if status == ACK_OK and cmd_id == ACT_SET_BUZZER_CFG and len(result_i16) >= 4:
        tier_lbl = "ADPCM" if result_i16[3] == BUZZER_TIER_ADPCM else (
            "NPWM" if result_i16[3] == BUZZER_TIER_NPWM else f"TIER({result_i16[3]})"
        )
        return (
            f"muted={int(bool(result_i16[0]))}, playing={int(bool(result_i16[1]))}, "
            f"tone={int(result_i16[2])}, tier={tier_lbl}"
        )
    if cmd_id == ACT_SET_PRECROUCH_CFG:
        if status == ACK_ERR_UNSUPPORTED:
            return PRECROUCH_UNSUPPORTED_FALLBACK_MSG
        if status == ACK_OK and len(result_i16) >= 4:
            en_lbl = "ON" if (reserved_u32 & 1) != 0 else "OFF"
            ramp_ms = int(result_i16[0])
            tau_nm = int(result_i16[1]) / 100.0
            ff_pct = int(result_i16[2])
            timeout_ms = int(result_i16[3])
            return (
                f"Stage-0={en_lbl}, ramp={ramp_ms}ms, tau={tau_nm:.2f}Nm, "
                f"ff={ff_pct}%, timeout={timeout_ms}ms, cfg=0x{detail_u32:08X}"
            )
    if cmd_id == ACT_SET_WHEEL_TUNE_CFG:
        if status == ACK_ERR_UNSUPPORTED:
            return WHEEL_TUNE_UNSUPPORTED_FALLBACK_MSG
        if status == ACK_OK and len(result_i16) >= 4:
            mod_lbl = "MOD" if (reserved_u32 & WHEEL_TUNE_FLAG_MODIFIED) != 0 else "DEF"
            return (
                f"gain={int(result_i16[0])}%, dqw={int(result_i16[1])}%, "
                f"fir={int(result_i16[2])}%, pitch_bias={int(result_i16[3])/100.0:+.2f}°, "
                f"{mod_lbl}, cfg=0x{detail_u32:08X}"
            )
    if status == ACK_OK and cmd_id == ACT_SET_HIP_COMP and len(result_i16) >= 4:
        hidx = reserved_u32 & 0xFF
        hcode = HIP_COMP_CODES[hidx] if 0 <= hidx < 4 else f"H{hidx}"
        return (
            f"{hcode}({hidx}): kp={int(result_i16[0])}%, ff={int(result_i16[1])}%, "
            f"coulomb={int(result_i16[2])}cNm, max_tau={int(result_i16[3])}cNm, "
            f"cfg=0x{detail_u32:08X}"
        )
    if status == ACK_OK and cmd_id == ACT_PICO_GET_VERSION and len(result_i16) >= 4:
        return (
            f"v{int(result_i16[0])}.{int(result_i16[1])}.{int(result_i16[2])} "
            f"proto={int(result_i16[3])} hash=0x{detail_u32:08X} caps=0x{reserved_u32:X}"
        )
    if status != ACK_OK and detail_u32 != 0:
        return f"detail=0x{detail_u32:X}"
    return ""


def cmd_name(cmd_id: int) -> str:
    return {
        ACT_EMERGENCY_STOP: "緊急停機",
        ACT_PING_SENSORS: "讀取四髖零點與在線狀態 [0x02]",
        ACT_CALIBRATE_IMU: "IMU 靜止校準 [已棄用]",
        ACT_SET_IMU_AXIS_MAP: "寫入 IMU 軸映射 [已棄用]",
        ACT_ZERO_HIPS_NOMINAL: "捕獲四髖零點 [已棄用]",
        ACT_ZERO_HIPS_PRESET: "應用預設零點 [已棄用]",
        ACT_SET_HIP_ZERO_CUSTOM: "設定自訂四髖零點 [0x07]",
        ACT_SET_WHEEL_MAP: "更新雙輪映射 [已棄用]",
        ACT_SET_MODEL_AND_MIT: "切換策略模型 / MIT 模式",
        ACT_SET_TORQUE_SCALE: "更新力矩安全總增益",
        ACT_SET_TELEOP_LIMITS: "更新遙控速度/高度限幅",
        ACT_ARM_TELEOP: "切換遙控解鎖狀態",
        ACT_TIMED_RUN: "平地/吊架定時起身運行 [0x0D]",
        ACT_RUN_BENCHMARK: "Cortex-M7 推論基準測試",
        ACT_SET_STANDUP_MODE: "切換起身模式 / 雲台保持",
        ACT_TRIGGER_RECOVERY: "觸發 360° 倒地自扶正 [v6.3 保留]",
        ACT_SET_CHASSIS_MODE: "切換底盤運動模態 [v6.3 保留]",
        ACT_ZERO_HIPS_FLOOR: "平地髖關節歸零 [已退役 0x12 · 無 HZC1 Flash 區]",
        ACT_READ_HIP_DIAG: "讀取四髖失能診斷 [0x13]",
        ACT_ZERO_HIPS_MEASURED: "小腿垂直/實測髖歸零 [0x14]",
        ACT_CLEAR_HIP_ERROR: "清除髖關節電機故障 [0x15]",
        ACT_SET_IDLE_HIP_POLL: "設定失能髖關節限時輪詢 [0x16]",
        ACT_STAND_PREFLIGHT: "P2 只讀起身預檢 V1 [0x17]",
        ACT_SET_SAFE_PROFILE: "查詢/切換安全檔位 p0..p5 [0x18]",
        ACT_SET_BUZZER_CFG: "蜂鳴器靜音 / 測試控制 [0x19]",
        ACT_SET_PRECROUCH_CFG: "Stage-0 自動預蹲配置 [0x1A]",
        ACT_SET_WHEEL_TUNE_CFG: "輪控與防搖阻尼調參 [0x1B]",
        ACT_SET_HIP_COMP: "四髖解耦補償讀寫 [0x1F]",
        ACT_PICO_RUMBLE_LED_TEST: "手柄燈條與震動測試",
        ACT_PICO_LOCK_DS5_MAC: "手柄藍牙 MAC 白名單綁定",
        ACT_PICO_FORGET_BT_KEYS: "清除 Pico 藍牙配對金鑰",
        ACT_PICO_ENTER_BOOTSEL: "Pico 進入 BOOTSEL 刷機模式",
        ACT_PICO_GET_KEYMAP: "讀取 Pico 當前鍵位配置",
        ACT_PICO_GET_VERSION: "查詢 Pico 韌體版本 [0x25]",
    }.get(cmd_id, f"指令 0x{cmd_id:02X}")


STANDUP_MODES: Tuple[Tuple[int, str, str, str], ...] = (
    (0, "rl_unified_headless", "無頭 RL v6.3", "裸底盤 kChassisOnly (145D) 一體起身與平衡行走"),
    (1, "lqr_headless", "無頭 LQR->RL", "裸底盤 LQR+VMC 起身門控切換至 RL"),
    (2, "rl_unified_full", "全車 RL v6.3", "全車 kFullVehicle (145D) 一體起身與平衡行走"),
    (3, "lqr_to_rl_full", "全車 LQR->RL", "全車 LQR 起立門控融合切換至 RL"),
    (4, "legacy_direct", "Legacy Direct", "直入 RL 舊版路徑（跳過站起階段機）"),
)

# Run 18+ flat-floor self-standup safe profiles (MC02-Infantry p0..p5; P4 is primary default)
GROUND_PROFILES: Tuple[Dict[str, object], ...] = (
    {
        "id": "p0",
        "name": "dry6",
        "label": "P0 零力干跑自检 (6s)",
        "standup_mode": STANDUP_MODE_RL_UNIFIED_HEADLESS,
        "standup_label": "rl_headless",
        "torque_scale": 0.0,
        "hip_limit_nm": 0.0,
        "wheel_limit_nm": 0.0,
        "start_tilt_deg": 15.0,
        "start_up_z": 0.966,
        "run_tilt_deg": 30.0,
        "run_up_z": 0.866,
        "timeout_s": 2.5,
        "duration_s": 6,
        "stage0_default": True,
        "primary": False,
    },
    {
        "id": "p1",
        "name": "probe6",
        "label": "P1 弱力通信探测 (6s/无Stage-0)",
        "standup_mode": STANDUP_MODE_RL_UNIFIED_HEADLESS,
        "standup_label": "rl_headless",
        "torque_scale": 0.35,
        "hip_limit_nm": 10.0,
        "wheel_limit_nm": 1.5,
        "start_tilt_deg": 15.0,
        "start_up_z": 0.966,
        "run_tilt_deg": 30.0,
        "run_up_z": 0.866,
        "timeout_s": 2.5,
        "duration_s": 6,
        "stage0_default": False,
        "primary": False,
    },
    {
        "id": "p2",
        "name": "stand6_safe",
        "label": "P2 保守低矩试站 (6s)",
        "standup_mode": STANDUP_MODE_RL_UNIFIED_HEADLESS,
        "standup_label": "rl_headless",
        "torque_scale": 1.0,
        "hip_limit_nm": 12.5,
        "wheel_limit_nm": 3.0,
        "start_tilt_deg": 20.0,
        "start_up_z": 0.940,
        "run_tilt_deg": 36.9,
        "run_up_z": 0.800,
        "timeout_s": 3.0,
        "duration_s": 6,
        "stage0_default": True,
        "primary": False,
    },
    {
        "id": "p3",
        "name": "stand8_std",
        "label": "P3 标准平地起身 (8s)",
        "standup_mode": STANDUP_MODE_RL_UNIFIED_HEADLESS,
        "standup_label": "rl_headless",
        "torque_scale": 1.0,
        "hip_limit_nm": 15.5,
        "wheel_limit_nm": 3.8,
        "start_tilt_deg": 25.0,
        "start_up_z": 0.906,
        "run_tilt_deg": 40.0,
        "run_up_z": 0.766,
        "timeout_s": 3.5,
        "duration_s": 8,
        "stage0_default": True,
        "primary": False,
    },
    {
        "id": "p4",
        "name": "stand8_full",
        "label": "P4 全力平地自主起身 (8s·主力)",
        "standup_mode": STANDUP_MODE_RL_UNIFIED_HEADLESS,
        "standup_label": "rl_headless",
        "torque_scale": 1.0,
        "hip_limit_nm": 18.0,
        "wheel_limit_nm": 4.1633,
        "start_tilt_deg": 40.0,
        "start_up_z": 0.766,
        "run_tilt_deg": 50.0,
        "run_up_z": 0.643,
        "timeout_s": 4.0,
        "duration_s": 8,
        "stage0_default": True,
        "primary": True,
    },
    {
        "id": "p5",
        "name": "lqr8_safe",
        "label": "P5 LQR->RL 备用起身 (8s)",
        "standup_mode": STANDUP_MODE_LQR_HEADLESS,
        "standup_label": "lqr_headless",
        "torque_scale": 1.0,
        "hip_limit_nm": 15.0,
        "wheel_limit_nm": 3.5,
        "start_tilt_deg": 40.0,
        "start_up_z": 0.766,
        "run_tilt_deg": 50.0,
        "run_up_z": 0.643,
        "timeout_s": 4.0,
        "duration_s": 8,
        "stage0_default": True,
        "primary": False,
    },
)
GROUND_SAFE_PROFILES = GROUND_PROFILES

SCREENING_THRESHOLDS: Dict[str, float] = {
    "loop_hz_min": 490.0,
    "loop_hz_max": 510.0,
    "infer_warn_us": 1500.0,
    "infer_hard_us": 2000.0,
    "tilt_max_deg": 14.0,
    "q_screen_rad": 0.78,
    "q_hard_rad": 0.80,
    "pair_diff_screen_min_rad": -1.14,
    "pair_diff_screen_max_rad": 1.04,
    "pair_diff_hard_min_rad": -1.16,
    "pair_diff_hard_max_rad": 1.06,
    "lr_sym_max_rad": 0.08,
    "temp_max_c": 50.0,
    "wpm_sag_max_pct": 10.0,
}

STANDUP_PHASE_LABELS: Dict[int, str] = {
    0: "IDLE",
    1: "RAMP",
    2: "GATE HOLD",
    3: "BLEND",
    4: "RL ACTIVE",
    5: "RECOVERY",
    6: "FAULT",
}

CHASSIS_MODE_LABELS: Dict[int, str] = {
    0: "底盤跟隨",
    1: "小陀螺",
    2: "分離獨立",
    3: "低姿過洞",
}


def standup_mode_code(mode_id: int) -> str:
    for mid, code, _, _ in STANDUP_MODES:
        if mid == mode_id:
            return code
    return "rl_unified_headless"


def standup_phase_label(phase_id: int) -> str:
    return STANDUP_PHASE_LABELS.get(phase_id, "IDLE")


def chassis_mode_label(mode_id: int) -> str:
    return CHASSIS_MODE_LABELS.get(mode_id, "底盤跟隨")


def evaluate_screening(
    tlm: "TelemetryFrame", wpm_status: Optional[Dict[str, object]] = None
) -> Dict[str, object]:
    """Evaluate Round 1 8-item ground screening criteria against live telemetry + WPM-PRO."""
    th = SCREENING_THRESHOLDS

    loop_hz = float(tlm.loop_hz)
    if th["loop_hz_min"] <= loop_hz <= th["loop_hz_max"]:
        loop_st = "PASS"
    elif 470.0 <= loop_hz <= 530.0:
        loop_st = "WARN"
    else:
        loop_st = "FAIL"

    infer_peak = max(float(tlm.infer_last_us), float(tlm.infer_max_us))
    if infer_peak >= th["infer_hard_us"]:
        infer_st = "FAIL"
    elif infer_peak >= th["infer_warn_us"]:
        infer_st = "WARN"
    else:
        infer_st = "PASS"

    tilt_deg = max(abs(tlm.roll_deg), abs(tlm.pitch_deg))
    if tilt_deg >= th["tilt_max_deg"]:
        tilt_st = "FAIL"
    elif tilt_deg >= 11.0:
        tilt_st = "WARN"
    else:
        tilt_st = "PASS"

    max_q = max(abs(q) for q in tlm.q_hip_rad)
    if max_q >= th["q_hard_rad"]:
        q_st = "FAIL"
    elif max_q >= th["q_screen_rad"]:
        q_st = "WARN"
    else:
        q_st = "PASS"

    diff_l = tlm.q_hip_rad[0] - tlm.q_hip_rad[1]
    diff_r = tlm.q_hip_rad[2] - tlm.q_hip_rad[3]
    if (
        diff_l <= th["pair_diff_hard_min_rad"]
        or diff_l >= th["pair_diff_hard_max_rad"]
        or diff_r <= th["pair_diff_hard_min_rad"]
        or diff_r >= th["pair_diff_hard_max_rad"]
    ):
        diff_st = "FAIL"
    elif (
        diff_l <= th["pair_diff_screen_min_rad"]
        or diff_l >= th["pair_diff_screen_max_rad"]
        or diff_r <= th["pair_diff_screen_min_rad"]
        or diff_r >= th["pair_diff_screen_max_rad"]
    ):
        diff_st = "WARN"
    else:
        diff_st = "PASS"

    lr_sym = max(
        abs(tlm.q_hip_rad[0] - tlm.q_hip_rad[2]),
        abs(tlm.q_hip_rad[1] - tlm.q_hip_rad[3]),
    )
    if lr_sym >= th["lr_sym_max_rad"]:
        sym_st = "FAIL"
    elif lr_sym >= 0.06:
        sym_st = "WARN"
    else:
        sym_st = "PASS"

    temp_c = float(tlm.max_motor_temp_c)
    if temp_c >= th["temp_max_c"]:
        temp_st = "FAIL"
    elif temp_c >= 45.0:
        temp_st = "WARN"
    else:
        temp_st = "PASS"

    sag_val: Optional[float] = None
    if isinstance(wpm_status, dict):
        raw_sag = wpm_status.get("max_sag_pct")
        if raw_sag is None:
            raw_sag = wpm_status.get("sag_pct")
        if isinstance(raw_sag, (int, float)) and math.isfinite(float(raw_sag)):
            sag_val = float(raw_sag)
    if sag_val is None:
        sag_st = "NA"
    elif sag_val >= th["wpm_sag_max_pct"]:
        sag_st = "FAIL"
    elif sag_val >= 7.0:
        sag_st = "WARN"
    else:
        sag_st = "PASS"

    checks = {
        "loop": {"value": loop_hz, "status": loop_st},
        "infer": {"value": infer_peak, "last_us": tlm.infer_last_us, "max_us": tlm.infer_max_us, "status": infer_st},
        "tilt": {"value": round(tilt_deg, 2), "status": tilt_st},
        "hip_q": {"value": round(max_q, 4), "status": q_st},
        "pair_diff": {"left": round(diff_l, 4), "right": round(diff_r, 4), "status": diff_st},
        "lr_sym": {"value": round(lr_sym, 4), "status": sym_st},
        "temp": {"value": temp_c, "status": temp_st},
        "wpm_sag": {"value": sag_val, "status": sag_st},
    }
    statuses = [c["status"] for c in checks.values() if c["status"] != "NA"]
    if "FAIL" in statuses:
        overall = "FAIL"
    elif "WARN" in statuses:
        overall = "WARN"
    else:
        overall = "PASS"
    return {"overall": overall, "checks": checks}


def historical_fault_cleared_message(rl_fault: int) -> str:
    if rl_fault == 5:
        return HISTORICAL_FAULT5_CLEARED_MSG
    if rl_fault == 7:
        return HISTORICAL_FAULT7_CLEARED_MSG
    if rl_fault == 13:
        return HISTORICAL_FAULT13_CLEARED_MSG
    return ""


def is_teleop_start_feedback_retryable(ack: object) -> bool:
    """True when first 0x0C(1) fails due to 0x0B MarkConfigModifiedLocked StartWindow refill (fault=13)."""
    if isinstance(ack, AckFrame):
        cmd_id = ack.cmd_id
        status = ack.status
        res = ack.result_i16
    elif isinstance(ack, dict):
        cmd_id = int(ack.get("cmd_id", -1))
        status = int(ack.get("status", -1))
        raw_res = ack.get("result_i16")
        res = tuple(raw_res) if isinstance(raw_res, (list, tuple)) else ()
    else:
        return False
    return (
        cmd_id == ACT_ARM_TELEOP
        and status in (ACK_ERR_NOT_STATIONARY, ACK_ERR_INVALID_ARG)
        and len(res) > 0
        and int(res[0]) == RL_FAULT_START_FEEDBACK
    )


def clamp_teleop_limits(
    max_vx: Optional[float],
    max_wz: Optional[float],
    max_dz: Optional[float],
) -> Tuple[float, float, float]:
    """Clamp 0x0B teleop limits to v4.1 verified hard caps (vx<=1.20, wz<=2.50, dz<=0.05)."""
    raw_vals = (
        TELEOP_DEFAULT_VX_MPS if max_vx is None else max_vx,
        TELEOP_DEFAULT_WZ_RAD_S if max_wz is None else max_wz,
        TELEOP_DEFAULT_DZ_M if max_dz is None else max_dz,
    )
    names = ("max_vx", "max_wz", "max_dz")
    caps = (TELEOP_HARD_CAP_VX_MPS, TELEOP_HARD_CAP_WZ_RAD_S, TELEOP_HARD_CAP_DZ_M)
    out: List[float] = []
    for name, val, cap in zip(names, raw_vals, caps):
        if isinstance(val, bool) or not isinstance(val, (int, float)):
            raise ValueError(f"{name} must be finite number, got {val!r}")
        fv = float(val)
        if not math.isfinite(fv):
            raise ValueError(f"{name} must be finite number, got {val!r}")
        out.append(round(_clamp(fv, 0.0, cap), 4))
    return (out[0], out[1], out[2])


def encode_set_teleop_limits(
    seq: int,
    max_vx: Optional[float] = None,
    max_wz: Optional[float] = None,
    max_dz: Optional[float] = None,
) -> Tuple[bytes, Tuple[float, float, float]]:
    """Clamp and encode 0x0B ACT_SET_TELEOP_LIMITS."""
    clamped = clamp_teleop_limits(max_vx, max_wz, max_dz)
    raw = encode_app_command(
        seq=seq,
        cmd_id=ACT_SET_TELEOP_LIMITS,
        arg_u8=0,
        arg_i16=(0, 0, 0, 0),
        arg_f32=clamped,
    )
    return (raw, clamped)


def is_historical_fault_nonblocking(
    tlm: Optional["TelemetryFrame"],
    stage0_result: Optional[Dict[str, object]],
) -> bool:
    """True when latched rl_fault in {5, 7} may be bypassed cleanly on next arming."""
    if tlm is None or stage0_result is None or not bool(stage0_result.get("ready")):
        return False
    if len(tlm.gyro_rad_s) != 3 or not all(math.isfinite(float(v)) for v in tlm.gyro_rad_s):
        return False
    gx, gy, gz = (float(v) for v in tlm.gyro_rad_s)
    gyro_norm = math.sqrt(gx * gx + gy * gy + gz * gz)
    return (
        not tlm.is_armed
        and not tlm.is_hw_enabled
        and not tlm.is_ds5_deadman
        and tlm.rl_mode == 0
        and tlm.rl_fault in NONBLOCKING_HISTORICAL_FAULTS
        and (tlm.motor_online_mask & 0x3F) == 0x3F
        and tlm.are_hips_online
        and tlm.are_wheels_online
        and tlm.is_imu_online
        and gyro_norm <= TELEOP_STATIONARY_GYRO_MAX_RAD_S
    )


def is_historical_fault5_nonblocking(
    tlm: Optional["TelemetryFrame"],
    stage0_result: Optional[Dict[str, object]],
) -> bool:
    """Backward-compatible helper for historical latched rl_fault==5 check."""
    return bool(tlm is not None and tlm.rl_fault == 5 and is_historical_fault_nonblocking(tlm, stage0_result))


def _apply_fault_policy(
    result: Dict[str, object],
    tlm: Optional["TelemetryFrame"],
) -> Dict[str, object]:
    """Attach historical latched fault==5/7 non-blocking metadata to Stage-0 readiness."""
    result["historical_fault_cleared"] = False
    result["historical_fault_code"] = 0
    result["historical_fault5_cleared"] = False
    result["historical_fault7_cleared"] = False
    result["historical_fault13_cleared"] = False
    result["fault_blocked"] = False
    result["fault_notice"] = ""
    if tlm is None or (tlm.rl_fault == 0 and tlm.rl_mode != 3):
        return result
    if is_historical_fault_nonblocking(tlm, result):
        result["historical_fault_cleared"] = True
        result["historical_fault_code"] = int(tlm.rl_fault)
        result["historical_fault5_cleared"] = tlm.rl_fault == 5
        result["historical_fault7_cleared"] = tlm.rl_fault == 7
        result["historical_fault13_cleared"] = tlm.rl_fault == 13
        result["fault_notice"] = historical_fault_cleared_message(tlm.rl_fault)
        return result

    axes = list(result.get("violating_axes") or [])
    viols = list(result.get("violations") or [])
    gyro_ok = len(tlm.gyro_rad_s) == 3 and all(math.isfinite(float(v)) for v in tlm.gyro_rad_s)
    gyro_norm = (
        math.sqrt(sum(float(v) * float(v) for v in tlm.gyro_rad_s)) if gyro_ok else float("inf")
    )
    if tlm.rl_mode == 3:
        msg = f"rl_mode=3 故障鎖態 ({rl_fault_name(tlm.rl_fault)})"
        if "fault" not in axes:
            axes.append("fault")
        viols.append(msg)
    elif tlm.rl_fault not in NONBLOCKING_HISTORICAL_FAULTS and tlm.rl_fault != 0:
        msg = f"鎖存故障 {rl_fault_name(tlm.rl_fault)} 不可自動放行"
        if "fault" not in axes:
            axes.append("fault")
        viols.append(msg)
    elif (
        (tlm.motor_online_mask & 0x3F) != 0x3F
        or not tlm.are_hips_online
        or not tlm.are_wheels_online
        or not tlm.is_imu_online
    ):
        msg = f"電機/IMU 未全部在線 (mask=0x{tlm.motor_online_mask & 0x3F:02X})"
        if "nodes" not in axes:
            axes.append("nodes")
        viols.append(msg)
    elif not gyro_ok or gyro_norm > TELEOP_STATIONARY_GYRO_MAX_RAD_S:
        msg = f"陀螺儀未靜止 (||gyro||={gyro_norm:.3f} > {TELEOP_STATIONARY_GYRO_MAX_RAD_S:.2f} rad/s)"
        if "gyro" not in axes:
            axes.append("gyro")
        viols.append(msg)
    else:
        lbl = "启动反馈缺失" if tlm.rl_fault == 13 else ("起身超时" if tlm.rl_fault == 7 else "超限")
        msg = f"上次鎖存故障: {lbl} (當前姿態尚未恢復綠燈)"
    result["state"] = "blocked"
    result["state_num"] = 3
    result["ready"] = False
    result["fault_blocked"] = True
    result["fault_notice"] = msg
    result["violating_axes"] = axes
    result["violations"] = viols
    return result


def classify_stage0_readiness(
    tlm: Optional["TelemetryFrame"],
    stage0_active: bool = True,
    profile_idx: int = PRIMARY_DEFAULT_PROFILE_IDX,
    live_profile: Optional[Dict[str, object]] = None,
) -> Dict[str, object]:
    """Classify live pose into 3 Stage-0 readiness states for flat-floor launch."""
    lim_q = STAGE0_HIP_Q_LIMIT_RAD if stage0_active else HIP_Q_LIMIT_RAD
    lim_dmin = STAGE0_PAIR_DIFF_MIN_RAD if stage0_active else HIP_PAIR_DIFF_MIN_RAD
    lim_dmax = STAGE0_PAIR_DIFF_MAX_RAD if stage0_active else HIP_PAIR_DIFF_MAX_RAD
    source = "fallback"
    live_start_tilt = None
    live_hip_nm = None
    live_wheel_nm = None
    if isinstance(live_profile, dict):
        raw_tilt = live_profile.get("start_tilt_deg")
        if isinstance(raw_tilt, (int, float)) and float(raw_tilt) > 0.0:
            live_start_tilt = float(raw_tilt)
            source = "live_0x18"
        raw_hip = live_profile.get("hw_hip_limit_nm")
        raw_whl = live_profile.get("hw_wheel_limit_nm")
        if isinstance(raw_hip, (int, float)):
            live_hip_nm = float(raw_hip)
        if isinstance(raw_whl, (int, float)):
            live_wheel_nm = float(raw_whl)

    if stage0_active:
        lim_tilt = max(STAGE0_MAX_TILT_DEG, live_start_tilt) if live_start_tilt is not None else STAGE0_MAX_TILT_DEG
        lim_upz = min(STAGE0_MIN_UP_Z, round(math.cos(math.radians(lim_tilt)), 4))
    else:
        lim_tilt = live_start_tilt if live_start_tilt is not None else STRICT_RL_MAX_TILT_DEG
        lim_upz = round(math.cos(math.radians(lim_tilt)), 4) if live_start_tilt is not None else STRICT_RL_MIN_UP_Z

    limits = {
        "q_limit_rad": lim_q,
        "pair_diff_min_rad": lim_dmin,
        "pair_diff_max_rad": lim_dmax,
        "min_up_z": lim_upz,
        "max_tilt_deg": lim_tilt,
        "source": source,
        "hw_hip_limit_nm": live_hip_nm,
        "hw_wheel_limit_nm": live_wheel_nm,
    }
    if (
        tlm is None
        or len(tlm.q_hip_rad) != 4
        or not all(math.isfinite(float(v)) for v in tlm.q_hip_rad)
        or len(tlm.up_in_body) < 3
        or not math.isfinite(float(tlm.up_in_body[2]))
    ):
        return {
            "state": "waiting",
            "state_num": 0,
            "ready": False,
            "label": "等待實車遙測",
            "stage0_active": bool(stage0_active),
            "profile_idx": int(profile_idx),
            "limits": limits,
            "metrics": None,
            "violating_axes": [],
            "violations": [],
            "historical_fault_cleared": False,
            "historical_fault_code": 0,
            "historical_fault5_cleared": False,
            "historical_fault7_cleared": False,
            "historical_fault13_cleared": False,
            "fault_blocked": False,
            "fault_notice": "",
        }

    q0, q1, q2, q3 = (float(v) for v in tlm.q_hip_rad)
    max_q = max(abs(q0), abs(q1), abs(q2), abs(q3))
    diff_l = q0 - q1
    diff_r = q2 - q3
    fold_l = 0.325 - diff_l / 2.0
    fold_r = 0.325 - diff_r / 2.0
    swing_l = (q0 + q1) / 2.0 - 0.100
    swing_r = (q2 + q3) / 2.0 - 0.100
    asym = max(abs(q0 - q2), abs(q1 - q3))
    up_z = float(tlm.up_in_body[2])
    tilt_deg = math.degrees(math.acos(_clamp(up_z, -1.0, 1.0)))
    metrics = {
        "max_q": round(max_q, 4),
        "diff_l": round(diff_l, 4),
        "diff_r": round(diff_r, 4),
        "fold_l": round(fold_l, 4),
        "fold_r": round(fold_r, 4),
        "swing_l": round(swing_l, 4),
        "swing_r": round(swing_r, 4),
        "asym": round(asym, 4),
        "up_z": round(up_z, 4),
        "tilt_deg": round(tilt_deg, 2),
    }

    crouch_ok = (
        CROUCH_FOLD_MIN_RAD <= fold_l <= CROUCH_FOLD_MAX_RAD
        and CROUCH_FOLD_MIN_RAD <= fold_r <= CROUCH_FOLD_MAX_RAD
        and CROUCH_SWING_MIN_RAD <= swing_l <= CROUCH_SWING_MAX_RAD
        and CROUCH_SWING_MIN_RAD <= swing_r <= CROUCH_SWING_MAX_RAD
        and asym <= CROUCH_ASYM_MAX_RAD
        and max_q < HIP_Q_LIMIT_RAD
        and HIP_PAIR_DIFF_MIN_RAD < diff_l < HIP_PAIR_DIFF_MAX_RAD
        and HIP_PAIR_DIFF_MIN_RAD < diff_r < HIP_PAIR_DIFF_MAX_RAD
        and up_z >= STRICT_RL_MIN_UP_Z
    )
    if crouch_ok:
        return _apply_fault_policy(
            {
                "state": "crouch_direct",
                "state_num": 1,
                "ready": True,
                "label": "已满足蹲姿（将跳过 Stage-0 直起）",
                "stage0_active": bool(stage0_active),
                "profile_idx": int(profile_idx),
                "limits": limits,
                "metrics": metrics,
                "violating_axes": [],
                "violations": [],
            },
            tlm,
        )

    if (
        stage0_active
        and max_q < STAGE0_HIP_Q_LIMIT_RAD
        and STAGE0_PAIR_DIFF_MIN_RAD < diff_l < STAGE0_PAIR_DIFF_MAX_RAD
        and STAGE0_PAIR_DIFF_MIN_RAD < diff_r < STAGE0_PAIR_DIFF_MAX_RAD
        and up_z >= lim_upz
    ):
        return _apply_fault_policy(
            {
                "state": "stage0_ready",
                "state_num": 2,
                "ready": True,
                "label": "平地自动进蹲姿就绪（Stage-0 -> RL）",
                "stage0_active": True,
                "profile_idx": int(profile_idx),
                "limits": limits,
                "metrics": metrics,
                "violating_axes": [],
                "violations": [],
            },
            tlm,
        )

    violating_axes: List[str] = []
    violations: List[str] = []
    if max_q >= lim_q:
        violating_axes.append("q")
        violations.append(f"|q|={max_q:.3f} >= {lim_q:.2f} rad")
    if diff_l <= lim_dmin or diff_l >= lim_dmax:
        violating_axes.append("diff_l")
        violations.append(f"L pair_diff={diff_l:+.3f} ∉ ({lim_dmin:+.2f}, {lim_dmax:+.2f}) rad")
    if diff_r <= lim_dmin or diff_r >= lim_dmax:
        violating_axes.append("diff_r")
        violations.append(f"R pair_diff={diff_r:+.3f} ∉ ({lim_dmin:+.2f}, {lim_dmax:+.2f}) rad")
    if up_z < lim_upz:
        violating_axes.append("tilt")
        violations.append(f"up_z={up_z:.3f} < {lim_upz:.3f} (tilt {tilt_deg:.1f}° > {lim_tilt:.0f}°)")
    if not stage0_active and not violating_axes:
        violating_axes.append("crouch")
        violations.append(
            f"Stage-0 關閉，未滿足蹲姿窗口 (fold={fold_l:.2f}/{fold_r:.2f}, "
            f"swing={swing_l:+.2f}/{swing_r:+.2f}, asym={asym:.3f})"
        )

    return _apply_fault_policy(
        {
            "state": "blocked",
            "state_num": 3,
            "ready": False,
            "label": "超限拦截",
            "stage0_active": bool(stage0_active),
            "profile_idx": int(profile_idx),
            "limits": limits,
            "metrics": metrics,
            "violating_axes": violating_axes,
            "violations": violations,
        },
        tlm,
    )


@dataclass
class TelemetryFrame:
    seq: int = 0
    uptime_ms: int = 0
    rl_mode: int = 0
    rl_fault: int = 0
    status_flags: int = 0
    config_flags: int = 0
    qw: float = 1.0
    qx: float = 0.0
    qy: float = 0.0
    qz: float = 0.0
    roll_deg: float = 0.0
    pitch_deg: float = 0.0
    yaw_deg: float = 0.0
    up_in_body: Tuple[float, float, float] = (0.0, 0.0, 1.0)
    gyro_rad_s: Tuple[float, float, float] = (0.0, 0.0, 0.0)
    acc_mps2: Tuple[float, float, float] = (0.0, 0.0, 9.81)
    q_hip_rad: Tuple[float, float, float, float] = NOMINAL_HIPS_RAD
    p_hip_raw_rad: Tuple[float, float, float, float] = (0.0, 0.0, 0.0, 0.0)
    tau_hip_nm: Tuple[float, float, float, float] = (0.0, 0.0, 0.0, 0.0)
    dq_wheel_rad_s: Tuple[float, float] = (0.0, 0.0)
    tau_wheel_nm: Tuple[float, float] = (0.0, 0.0)
    cmd_vx_mps: float = 0.0
    cmd_wz_rad_s: float = 0.0
    cmd_dz_m: float = 0.0
    torque_scale_pct: int = 100
    imu_axis_code: int = 0
    loop_hz: int = 0
    infer_last_us: int = 0
    infer_max_us: int = 0
    motor_online_mask: int = 0
    max_motor_temp_c: int = 0
    ds5_battery: int = 0
    link_meta: int = 0
    left_wheel_esc_id: int = 2
    right_wheel_esc_id: int = 4
    left_wheel_sign: int = 1
    right_wheel_sign: int = -1

    @property
    def is_armed(self) -> bool:
        return (self.status_flags & TLM_STATUS_ARMED) != 0

    @property
    def is_hw_enabled(self) -> bool:
        return (self.status_flags & TLM_STATUS_HW_ENABLED) != 0

    @property
    def is_imu_online(self) -> bool:
        return (self.status_flags & TLM_STATUS_IMU_ONLINE) != 0

    @property
    def are_hips_online(self) -> bool:
        return (self.status_flags & TLM_STATUS_HIPS_ONLINE) != 0

    @property
    def are_wheels_online(self) -> bool:
        return (self.status_flags & TLM_STATUS_WHEELS_ONLINE) != 0

    @property
    def is_ds5_online(self) -> bool:
        return (self.status_flags & TLM_STATUS_DS5_ONLINE) != 0

    @property
    def is_ds5_deadman(self) -> bool:
        return (self.status_flags & TLM_STATUS_DS5_DEADMAN) != 0

    @property
    def is_full_model(self) -> bool:
        return (self.status_flags & TLM_STATUS_FULL_MODEL) != 0

    @property
    def is_pure_torque_mit(self) -> bool:
        return (self.config_flags & TLM_CFG_PURE_TORQUE) != 0

    def is_hip_motor_online(self, index: int) -> bool:
        return 0 <= index <= 3 and (self.motor_online_mask & (1 << index)) != 0

    def is_wheel_motor_online(self, index: int) -> bool:
        return 0 <= index <= 1 and (self.motor_online_mask & (1 << (4 + index))) != 0

    @property
    def acc_norm_mps2(self) -> float:
        ax, ay, az = self.acc_mps2
        return math.sqrt(ax * ax + ay * ay + az * az)

    def to_dict(self) -> Dict[str, object]:
        d = asdict(self)
        d["acc_norm_mps2"] = self.acc_norm_mps2
        d["is_armed"] = self.is_armed
        d["is_hw_enabled"] = self.is_hw_enabled
        d["is_imu_online"] = self.is_imu_online
        d["are_hips_online"] = self.are_hips_online
        d["are_wheels_online"] = self.are_wheels_online
        d["is_ds5_online"] = self.is_ds5_online
        d["is_ds5_deadman"] = self.is_ds5_deadman
        d["is_full_model"] = self.is_full_model
        d["is_pure_torque_mit"] = self.is_pure_torque_mit
        d["rl_mode_name"] = rl_mode_name(self.rl_mode)
        d["rl_fault_name"] = rl_fault_name(self.rl_fault)
        d["ds5_battery_label"] = format_ds5_battery_label(self.ds5_battery)
        d["ds5_low_battery"] = is_ds5_low_battery(self.is_ds5_online, self.ds5_battery)
        return d


@dataclass
class TelemetryExtFrame:
    seq: int = 0
    uptime_ms: int = 0
    dq_hip_rad_s: Tuple[float, float, float, float] = (0.0, 0.0, 0.0, 0.0)
    q_hip_target_rad: Tuple[float, float, float, float] = (0.0, 0.0, 0.0, 0.0)
    hip_temp_c: Tuple[int, int, int, int] = (0, 0, 0, 0)
    wheel_temp_c: Tuple[int, int] = (0, 0)
    hip_fault_state: Tuple[int, int, int, int] = (0, 0, 0, 0)
    gimbal_yaw_rad: float = 0.0
    gimbal_pitch_rad: float = 0.0
    gimbal_dyaw_rad_s: float = 0.0
    gimbal_dpitch_rad_s: float = 0.0
    gimbal_tau_nm: Tuple[float, float] = (0.0, 0.0)
    head_imu_rpy_deg: Tuple[float, float, float] = (0.0, 0.0, 0.0)
    rl_action: Tuple[float, float, float, float, float, float] = (0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
    l0_m: Tuple[float, float] = (0.0, 0.0)
    v_est_mps: float = 0.0
    stagger_mm: float = 0.0
    battery_v: float = 0.0
    bus_current_a: float = 0.0
    handoff_dwell_ms: int = 0
    standup_mode: int = 0
    standup_phase: int = 0
    chassis_mode: int = 0
    blend_weight_pct: int = 0
    guard_flags: int = 0
    active_keymap_id: int = 0
    active_keymap_hash: int = 0

    @property
    def is_pitch_gate_ok(self) -> bool:
        return (self.guard_flags & GUARD_PITCH_OK) != 0

    @property
    def is_roll_gate_ok(self) -> bool:
        return (self.guard_flags & GUARD_ROLL_OK) != 0

    @property
    def is_gyro_gate_ok(self) -> bool:
        return (self.guard_flags & GUARD_GYRO_OK) != 0

    @property
    def is_vel_gate_ok(self) -> bool:
        return (self.guard_flags & GUARD_V_EST_OK) != 0

    @property
    def is_hip_nom_gate_ok(self) -> bool:
        return (self.guard_flags & GUARD_HIP_NOM_OK) != 0

    @property
    def is_stagger_gate_ok(self) -> bool:
        return (self.guard_flags & GUARD_STAGGER_OK) != 0

    @property
    def is_hip_diff_guard_tripped(self) -> bool:
        return (self.guard_flags & GUARD_HIP_DIFF_TRIPPED) != 0

    @property
    def is_gimbal_hold_active(self) -> bool:
        return (self.guard_flags & GUARD_GIMBAL_HOLD_ACTIVE) != 0

    def to_dict(self) -> Dict[str, object]:
        d = asdict(self)
        d["power_w"] = round(self.battery_v * self.bus_current_a, 2)
        d["standup_mode_code"] = standup_mode_code(self.standup_mode)
        d["standup_phase_label"] = standup_phase_label(self.standup_phase)
        d["chassis_mode_label"] = chassis_mode_label(self.chassis_mode)
        d["is_pitch_gate_ok"] = self.is_pitch_gate_ok
        d["is_roll_gate_ok"] = self.is_roll_gate_ok
        d["is_gyro_gate_ok"] = self.is_gyro_gate_ok
        d["is_vel_gate_ok"] = self.is_vel_gate_ok
        d["is_hip_nom_gate_ok"] = self.is_hip_nom_gate_ok
        d["is_stagger_gate_ok"] = self.is_stagger_gate_ok
        d["is_hip_diff_guard_tripped"] = self.is_hip_diff_guard_tripped
        d["is_gimbal_hold_active"] = self.is_gimbal_hold_active
        return d


@dataclass
class AckFrame:
    seq: int
    cmd_id: int
    status: int
    result_i16: Tuple[int, int, int, int] = (0, 0, 0, 0)
    detail_u32: int = 0
    reserved_u32: int = 0

    @property
    def is_ok(self) -> bool:
        return self.status == ACK_OK

    def to_dict(self) -> Dict[str, object]:
        return {
            "seq": self.seq,
            "cmd_id": self.cmd_id,
            "cmd_name": cmd_name(self.cmd_id),
            "status": self.status,
            "status_message": ack_status_message(self.status),
            "detail_message": ack_detail_message(
                self.cmd_id, self.status, self.result_i16, self.detail_u32, self.reserved_u32
            ),
            "ok": self.is_ok,
            "result_i16": list(self.result_i16),
            "detail_u32": self.detail_u32,
            "reserved_u32": self.reserved_u32,
        }


@dataclass
class BridgeStatusFrame:
    seq: int = 0
    pico_uptime_ms: int = 0
    bridge_flags: int = 0
    ds5_battery: int = 0
    ds5_mac: str = "未綁定"
    lx: float = 0.0
    ly: float = 0.0
    rx: float = 0.0
    ry: float = 0.0
    l2: float = 0.0
    r2: float = 0.0
    buttons: int = 0
    mc02_rx_frames_lo: int = 0
    uart_tx_frames_lo: int = 0

    @property
    def is_bt_connected(self) -> bool:
        return (self.bridge_flags & BRIDGE_FLAG_BT_CONNECTED) != 0

    @property
    def is_deadman_pressed(self) -> bool:
        return (self.bridge_flags & BRIDGE_FLAG_DEADMAN_L1) != 0

    @property
    def is_mc02_alive(self) -> bool:
        return (self.bridge_flags & BRIDGE_FLAG_MC02_ALIVE) != 0

    @property
    def is_mac_locked(self) -> bool:
        return (self.bridge_flags & BRIDGE_FLAG_MAC_LOCKED) != 0

    @property
    def is_ble_connected(self) -> bool:
        return (self.bridge_flags & BRIDGE_FLAG_BLE_CONNECTED) != 0

    @property
    def is_wifi_ap_up(self) -> bool:
        return (self.bridge_flags & BRIDGE_FLAG_WIFI_AP_UP) != 0

    @property
    def battery_percent(self) -> int:
        val = max(0, min(255, self.ds5_battery))
        return round((val * 100.0) / 255.0)

    def to_dict(self) -> Dict[str, object]:
        d = asdict(self)
        d["is_bt_connected"] = self.is_bt_connected
        d["is_deadman_pressed"] = self.is_deadman_pressed
        d["is_mc02_alive"] = self.is_mc02_alive
        d["is_mac_locked"] = self.is_mac_locked
        d["is_ble_connected"] = self.is_ble_connected
        d["is_wifi_ap_up"] = self.is_wifi_ap_up
        d["battery_percent"] = self.battery_percent
        d["ds5_battery_label"] = format_ds5_battery_label(self.ds5_battery)
        d["ds5_low_battery"] = is_ds5_low_battery(self.is_bt_connected, self.ds5_battery)
        return d


@dataclass
class TerminalChunk:
    seq: int
    data: bytes


@dataclass
class KeymapWirePayload:
    seq: int
    payload64: bytes


ParsedDownlinkFrame = Union[
    TelemetryFrame,
    TelemetryExtFrame,
    AckFrame,
    BridgeStatusFrame,
    TerminalChunk,
    KeymapWirePayload,
]


def encode_app_hello(seq: int, subscribe_telemetry: bool = True) -> bytes:
    caps = 0x01 if subscribe_telemetry else 0x00
    body = struct.pack("<BBBBBB", SOF0, SOF1, MSG_APP_HELLO, seq & 0xFF, caps, 0)
    return body + struct.pack("<H", crc16_ccitt(body))


def encode_app_command(
    seq: int,
    cmd_id: int,
    arg_u8: int = 0,
    arg_i16: Sequence[int] = (0, 0, 0, 0),
    arg_f32: Sequence[float] = (0.0, 0.0, 0.0),
) -> bytes:
    i16_vals = [max(-32768, min(32767, int(arg_i16[i]))) if i < len(arg_i16) else 0 for i in range(4)]
    f32_vals = [float(arg_f32[i]) if i < len(arg_f32) else 0.0 for i in range(3)]
    body = struct.pack(
        "<BBBBBB4h3f",
        SOF0,
        SOF1,
        MSG_APP_CMD_UP,
        seq & 0xFF,
        cmd_id & 0xFF,
        arg_u8 & 0xFF,
        *i16_vals,
        *f32_vals,
    )
    return body + struct.pack("<H", crc16_ccitt(body))


def _to_i16_bits(u16: int) -> int:
    val = u16 & 0xFFFF
    return val - 0x10000 if val >= 0x8000 else val


def encode_stand_preflight(seq: int, nonce: int) -> bytes:
    """Encode 0x17 read-only P2 preflight V1 with signed 16-bit nonce low/high halfwords."""
    if isinstance(nonce, bool) or not isinstance(nonce, int) or not (1 <= nonce <= 0xFFFFFFFF):
        raise ValueError(f"nonce must be int in 1..0xFFFFFFFF, got {nonce!r}")
    lo_i16 = _to_i16_bits(nonce & 0xFFFF)
    hi_i16 = _to_i16_bits((nonce >> 16) & 0xFFFF)
    return encode_app_command(
        seq=seq,
        cmd_id=ACT_STAND_PREFLIGHT,
        arg_u8=1,
        arg_i16=(lo_i16, hi_i16, 0, 0),
        arg_f32=(0.0, 0.0, 0.0),
    )


def parse_stand_preflight_ack(ack: AckFrame, expected_nonce: int) -> Dict[str, object]:
    """Validate and decode a 0x17 V1 P2 preflight ACK matching StandPreflight.kt."""
    fault_code = int(ack.result_i16[0]) if len(ack.result_i16) >= 1 else None
    schema_version = int(ack.result_i16[1]) if len(ack.result_i16) >= 2 else None
    cmd_ok = ack.cmd_id == ACT_STAND_PREFLIGHT
    schema_ok = (
        cmd_ok
        and len(ack.result_i16) == 4
        and ack.result_i16[1] == STAND_PREFLIGHT_V1_P2
        and (ack.detail_u32 & 0xFFFFFFFF) == (expected_nonce & 0xFFFFFFFF)
        and ack.reserved_u32 == 0
    )
    config_version: Optional[int] = None
    if schema_ok:
        config_version = (ack.result_i16[2] & 0xFFFF) | ((ack.result_i16[3] & 0xFFFF) << 16)
    passed = schema_ok and ack.status == ACK_OK and fault_code == 0

    if not cmd_ok:
        detail = f"ACK 指令 ID 不匹配: 0x{ack.cmd_id:02X} != 0x17"
    elif ack.status == ACK_ERR_UNSUPPORTED:
        detail = "韌體不支援 0x17 V1 P2，或當前配置不符合 P2"
    elif not schema_ok:
        detail = "只讀預檢協議 (0x5102)、隨機數 nonce 或 reserved_u32 欄位不匹配"
    elif passed:
        detail = "P2 Headless 純力矩、保護參數、低速及三輪有效 MIT 已由韌體瞬時核驗（500 ms 有效）"
    elif ack.status == ACK_ERR_ARMED:
        detail = "韌體忙或尚未完全失能"
    elif ack.status == ACK_ERR_INVALID_ARG:
        detail = "只讀預檢請求參數非法"
    elif ack.status == ACK_ERR_NOT_STATIONARY and fault_code is not None:
        detail = preflight_fault_message(fault_code)
    else:
        detail = f"只讀預檢拒絕 status={ack.status} fault={fault_code}"

    return {
        "passed": passed,
        "schema_ok": schema_ok,
        "cmd_id": ack.cmd_id,
        "seq": ack.seq,
        "status": ack.status,
        "fault_code": fault_code,
        "fault_message": preflight_fault_message(fault_code) if fault_code is not None else "",
        "schema_version": schema_version,
        "config_version": config_version,
        "nonce": ack.detail_u32,
        "expected_nonce": expected_nonce,
        "reserved_u32": ack.reserved_u32,
        "detail": detail,
    }


def encode_zero_hips_measured(seq: int, op: int) -> bytes:
    """Encode 0x14 measured/vertical hip zero calibration (op 0..3)."""
    if isinstance(op, bool) or not isinstance(op, int) or not (0 <= op <= 3):
        raise ValueError(f"zero_hips_measured op must be int in 0..3, got {op!r}")
    return encode_app_command(seq=seq, cmd_id=ACT_ZERO_HIPS_MEASURED, arg_u8=op)


def encode_read_hip_diag(seq: int, subcode: int = 0) -> bytes:
    """Encode 0x13 disarmed hip diagnostic read."""
    if isinstance(subcode, bool) or not isinstance(subcode, int) or not (0 <= subcode <= 0xFF):
        raise ValueError(f"read_hip_diag subcode must be int in 0..255, got {subcode!r}")
    return encode_app_command(seq=seq, cmd_id=ACT_READ_HIP_DIAG, arg_u8=subcode)


def encode_clear_hip_error(seq: int, hip_index: int = 0xFF) -> bytes:
    """Encode 0x15 clear hip motor error (0..3 for LF/LR/RF/RR, 0xFF for all)."""
    if isinstance(hip_index, bool) or not isinstance(hip_index, int) or not (
        0 <= hip_index <= 3 or hip_index == 0xFF
    ):
        raise ValueError(f"clear_hip_error hip_index must be 0..3 or 0xFF, got {hip_index!r}")
    return encode_app_command(seq=seq, cmd_id=ACT_CLEAR_HIP_ERROR, arg_u8=hip_index)


def encode_set_idle_hip_poll(seq: int, mask: int, duration_ms: int, interval_ms: int) -> bytes:
    """Encode 0x16 timed idle hip diagnostic polling window."""
    if isinstance(mask, bool) or not isinstance(mask, int) or not (0 <= mask <= 0x0F):
        raise ValueError(f"idle_hip_poll mask must be int in 0..0x0F, got {mask!r}")
    if isinstance(duration_ms, bool) or not isinstance(duration_ms, int) or not (
        0 <= duration_ms <= 32767
    ):
        raise ValueError(f"idle_hip_poll duration_ms must be int in 0..32767, got {duration_ms!r}")
    if isinstance(interval_ms, bool) or not isinstance(interval_ms, int) or not (
        0 <= interval_ms <= 32767
    ):
        raise ValueError(f"idle_hip_poll interval_ms must be int in 0..32767, got {interval_ms!r}")
    return encode_app_command(
        seq=seq,
        cmd_id=ACT_SET_IDLE_HIP_POLL,
        arg_u8=mask,
        arg_i16=(duration_ms, interval_ms, 0, 0),
        arg_f32=(0.0, 0.0, 0.0),
    )


def encode_set_safe_profile(seq: int, profile_idx: int) -> bytes:
    """Encode 0x18 safe profile switch (p0..p5) or read-only query (0xFF); bytes [6..25] zero."""
    if isinstance(profile_idx, bool) or not isinstance(profile_idx, int) or not (
        0 <= profile_idx <= SAFE_PROFILE_MAX or profile_idx == SAFE_PROFILE_QUERY
    ):
        raise ValueError(
            f"safe profile_idx must be int in 0..{SAFE_PROFILE_MAX} or 0xFF, got {profile_idx!r}"
        )
    return encode_app_command(
        seq=seq,
        cmd_id=ACT_SET_SAFE_PROFILE,
        arg_u8=profile_idx,
        arg_i16=(0, 0, 0, 0),
        arg_f32=(0.0, 0.0, 0.0),
    )


def encode_query_safe_profile(seq: int) -> bytes:
    """Encode 0x18 arg_u8=0xFF non-mutating active-profile read-only query."""
    return encode_set_safe_profile(seq, SAFE_PROFILE_QUERY)


def parse_safe_profile_ack(ack: AckFrame) -> Dict[str, object]:
    """Decode 0x18 ACK: result_i16=[profile_idx (-1 custom), standup, raw_hip*100, raw_wheel*100]."""
    pidx = int(ack.result_i16[0]) if len(ack.result_i16) >= 1 else -1
    sm = int(ack.result_i16[1]) if len(ack.result_i16) >= 2 else 0
    hip_lim_nm = (int(ack.result_i16[2]) / 100.0) if len(ack.result_i16) >= 3 else 0.0
    wheel_lim_nm = (int(ack.result_i16[3]) / 100.0) if len(ack.result_i16) >= 4 else 0.0
    start_tilt_cdeg = ack.reserved_u32 & 0xFFFF
    run_tilt_cdeg = (ack.reserved_u32 >> 16) & 0xFFFF
    start_tilt_deg = start_tilt_cdeg / 100.0
    run_tilt_deg = run_tilt_cdeg / 100.0
    start_up_z = round(math.cos(math.radians(start_tilt_deg)), 4) if start_tilt_deg > 0.0 else None
    run_up_z = round(math.cos(math.radians(run_tilt_deg)), 4) if run_tilt_deg > 0.0 else None
    is_custom = pidx < 0 or pidx > SAFE_PROFILE_MAX
    return {
        "ok": ack.cmd_id == ACT_SET_SAFE_PROFILE and ack.is_ok and len(ack.result_i16) == 4,
        "profile_idx": pidx,
        "profile_id": "custom" if pidx == -1 else (f"p{pidx}" if 0 <= pidx <= SAFE_PROFILE_MAX else f"p?({pidx})"),
        "is_custom": is_custom,
        "standup_mode": sm,
        "standup_code": standup_mode_code(sm),
        "hw_hip_limit_nm": hip_lim_nm,
        "hw_wheel_limit_nm": wheel_lim_nm,
        "config_version": ack.detail_u32 & 0xFFFFFFFF,
        "start_tilt_cdeg": start_tilt_cdeg,
        "run_tilt_cdeg": run_tilt_cdeg,
        "start_tilt_deg": start_tilt_deg,
        "run_tilt_deg": run_tilt_deg,
        "start_up_z": start_up_z,
        "run_up_z": run_up_z,
    }


def encode_hip_comp(
    seq: int,
    hip_idx: int,
    kp_scale_pct: int = 0,
    ff_scale_pct: int = 0,
    coulomb_cnm: int = 0,
    max_tau_cnm: int = 0,
) -> bytes:
    """Encode 0x1F hip compensation query (all 0) or write (kp/ff 50..300, coulomb 0..600, tau 0..3000)."""
    if isinstance(hip_idx, bool) or not isinstance(hip_idx, int) or not (0 <= hip_idx <= 3):
        raise ValueError(f"hip_idx must be int in 0..3, got {hip_idx!r}")
    for name, val in (
        ("kp_scale_pct", kp_scale_pct),
        ("ff_scale_pct", ff_scale_pct),
        ("coulomb_cnm", coulomb_cnm),
        ("max_tau_cnm", max_tau_cnm),
    ):
        if isinstance(val, bool) or not isinstance(val, int):
            raise ValueError(f"hip_comp {name} must be int, got {val!r}")
    is_query = (kp_scale_pct, ff_scale_pct, coulomb_cnm, max_tau_cnm) == (0, 0, 0, 0)
    if not is_query:
        if not (HIP_COMP_KP_MIN <= kp_scale_pct <= HIP_COMP_KP_MAX):
            raise ValueError(
                f"kp_scale_pct must be {HIP_COMP_KP_MIN}..{HIP_COMP_KP_MAX}, got {kp_scale_pct}"
            )
        if not (HIP_COMP_FF_MIN <= ff_scale_pct <= HIP_COMP_FF_MAX):
            raise ValueError(
                f"ff_scale_pct must be {HIP_COMP_FF_MIN}..{HIP_COMP_FF_MAX}, got {ff_scale_pct}"
            )
        if not (HIP_COMP_COULOMB_MIN <= coulomb_cnm <= HIP_COMP_COULOMB_MAX):
            raise ValueError(
                f"coulomb_cnm must be {HIP_COMP_COULOMB_MIN}..{HIP_COMP_COULOMB_MAX}, got {coulomb_cnm}"
            )
        if not (HIP_COMP_MAX_TAU_MIN <= max_tau_cnm <= HIP_COMP_MAX_TAU_MAX):
            raise ValueError(
                f"max_tau_cnm must be {HIP_COMP_MAX_TAU_MIN}..{HIP_COMP_MAX_TAU_MAX}, got {max_tau_cnm}"
            )
    return encode_app_command(
        seq=seq,
        cmd_id=ACT_SET_HIP_COMP,
        arg_u8=hip_idx,
        arg_i16=(kp_scale_pct, ff_scale_pct, coulomb_cnm, max_tau_cnm),
        arg_f32=(0.0, 0.0, 0.0),
    )


def encode_query_hip_comp(seq: int, hip_idx: int) -> bytes:
    """Encode 0x1F read-only query for a single hip (0=LF, 1=LR, 2=RF, 3=RR)."""
    return encode_hip_comp(seq, hip_idx, 0, 0, 0, 0)


def parse_hip_comp_ack(ack: AckFrame) -> Dict[str, object]:
    """Decode 0x1F ACK: result_i16=[kp, ff, coulomb_cNm, max_tau_cNm], detail=cfg, rsv=hip_idx."""
    hidx = ack.reserved_u32 & 0xFF
    hcode = HIP_COMP_CODES[hidx] if 0 <= hidx < 4 else f"H{hidx}"
    if ack.cmd_id == ACT_SET_HIP_COMP and ack.status == ACK_ERR_UNSUPPORTED:
        return {
            "ok": False,
            "supported": False,
            "hip_idx": hidx,
            "hip_code": hcode,
            "message": ack_status_message(ack.status),
        }
    if ack.cmd_id == ACT_SET_HIP_COMP and ack.is_ok and len(ack.result_i16) == 4:
        return {
            "ok": True,
            "supported": True,
            "hip_idx": hidx,
            "hip_code": hcode,
            "kp_scale_pct": int(ack.result_i16[0]),
            "ff_scale_pct": int(ack.result_i16[1]),
            "coulomb_cnm": int(ack.result_i16[2]),
            "coulomb_nm": int(ack.result_i16[2]) / 100.0,
            "max_tau_cnm": int(ack.result_i16[3]),
            "max_tau_nm": int(ack.result_i16[3]) / 100.0,
            "config_version": ack.detail_u32 & 0xFFFFFFFF,
            "message": "",
        }
    return {
        "ok": False,
        "supported": True,
        "hip_idx": hidx,
        "hip_code": hcode,
        "message": ack_status_message(ack.status),
    }


def encode_set_wheel_tune_cfg(
    seq: int,
    op: int,
    wheel_gain_pct: int = 0,
    dqw_obs_scale_pct: int = 0,
    fir_alpha_pct: int = 0,
    pitch_bias_cdeg: int = 0,
) -> bytes:
    """Encode 0x1B wheel/rock-damping tune (op=0 query, 1 reset, 2 apply)."""
    if isinstance(op, bool) or not isinstance(op, int) or not (0 <= op <= WHEEL_TUNE_OP_APPLY):
        raise ValueError(f"wheel_tune op must be int in 0..{WHEEL_TUNE_OP_APPLY}, got {op!r}")
    for name, val in (
        ("wheel_gain_pct", wheel_gain_pct),
        ("dqw_obs_scale_pct", dqw_obs_scale_pct),
        ("fir_alpha_pct", fir_alpha_pct),
        ("pitch_bias_cdeg", pitch_bias_cdeg),
    ):
        if isinstance(val, bool) or not isinstance(val, int):
            raise ValueError(f"wheel_tune {name} must be int, got {val!r}")
    if op in (WHEEL_TUNE_OP_QUERY, WHEEL_TUNE_OP_RESET):
        if (wheel_gain_pct, dqw_obs_scale_pct, fir_alpha_pct, pitch_bias_cdeg) != (0, 0, 0, 0):
            raise ValueError(f"wheel_tune i16 args must all be 0 for op={op}")
        arg_i16 = (0, 0, 0, 0)
    else:
        if wheel_gain_pct != WHEEL_TUNE_UNCHANGED_I16 and not (
            WHEEL_TUNE_GAIN_MIN <= wheel_gain_pct <= WHEEL_TUNE_GAIN_MAX
        ):
            raise ValueError(
                f"wheel_gain_pct must be -1 or in {WHEEL_TUNE_GAIN_MIN}..{WHEEL_TUNE_GAIN_MAX}, got {wheel_gain_pct}"
            )
        if dqw_obs_scale_pct not in (WHEEL_TUNE_UNCHANGED_I16, 0) and not (
            WHEEL_TUNE_DQW_MIN <= dqw_obs_scale_pct <= WHEEL_TUNE_DQW_MAX
        ):
            raise ValueError(
                f"dqw_obs_scale_pct must be -1, 0, or in {WHEEL_TUNE_DQW_MIN}..{WHEEL_TUNE_DQW_MAX}, got {dqw_obs_scale_pct}"
            )
        if fir_alpha_pct != WHEEL_TUNE_UNCHANGED_I16 and not (
            WHEEL_TUNE_FIR_MIN <= fir_alpha_pct <= WHEEL_TUNE_FIR_MAX
        ):
            raise ValueError(
                f"fir_alpha_pct must be -1 or in {WHEEL_TUNE_FIR_MIN}..{WHEEL_TUNE_FIR_MAX} (0..49 rejected), got {fir_alpha_pct}"
            )
        if pitch_bias_cdeg != WHEEL_TUNE_PITCH_UNCHANGED and not (
            WHEEL_TUNE_PITCH_BIAS_MIN <= pitch_bias_cdeg <= WHEEL_TUNE_PITCH_BIAS_MAX
        ):
            raise ValueError(
                f"pitch_bias_cdeg must be -32768 or in {WHEEL_TUNE_PITCH_BIAS_MIN}..{WHEEL_TUNE_PITCH_BIAS_MAX}, got {pitch_bias_cdeg}"
            )
        arg_i16 = (wheel_gain_pct, dqw_obs_scale_pct, fir_alpha_pct, pitch_bias_cdeg)
    return encode_app_command(
        seq=seq,
        cmd_id=ACT_SET_WHEEL_TUNE_CFG,
        arg_u8=op,
        arg_i16=arg_i16,
        arg_f32=(0.0, 0.0, 0.0),
    )


def parse_wheel_tune_ack(ack: AckFrame) -> Dict[str, object]:
    """Decode 0x1B ACK with graceful fallback on ACK_ERR_UNSUPPORTED (5)."""
    if ack.cmd_id == ACT_SET_WHEEL_TUNE_CFG and ack.status == ACK_ERR_UNSUPPORTED:
        return {
            "ok": False,
            "supported": False,
            "wheel_gain_pct": WHEEL_TUNE_GAIN_DEFAULT,
            "dqw_obs_scale_pct": WHEEL_TUNE_DQW_DEFAULT,
            "fir_alpha_pct": WHEEL_TUNE_FIR_DEFAULT,
            "pitch_bias_cdeg": WHEEL_TUNE_PITCH_BIAS_DEFAULT,
            "pitch_bias_deg": WHEEL_TUNE_PITCH_BIAS_DEFAULT / 100.0,
            "modified": False,
            "flags": 0,
            "config_version": 0,
            "message": WHEEL_TUNE_UNSUPPORTED_FALLBACK_MSG,
        }
    if ack.cmd_id == ACT_SET_WHEEL_TUNE_CFG and ack.is_ok and len(ack.result_i16) == 4:
        flags = ack.reserved_u32 & 0xFFFFFFFF
        return {
            "ok": True,
            "supported": True,
            "wheel_gain_pct": int(ack.result_i16[0]),
            "dqw_obs_scale_pct": int(ack.result_i16[1]),
            "fir_alpha_pct": int(ack.result_i16[2]),
            "pitch_bias_cdeg": int(ack.result_i16[3]),
            "pitch_bias_deg": int(ack.result_i16[3]) / 100.0,
            "modified": (flags & WHEEL_TUNE_FLAG_MODIFIED) != 0,
            "flags": flags,
            "config_version": ack.detail_u32 & 0xFFFFFFFF,
            "message": "",
        }
    return {
        "ok": False,
        "supported": True,
        "wheel_gain_pct": WHEEL_TUNE_GAIN_DEFAULT,
        "dqw_obs_scale_pct": WHEEL_TUNE_DQW_DEFAULT,
        "fir_alpha_pct": WHEEL_TUNE_FIR_DEFAULT,
        "pitch_bias_cdeg": WHEEL_TUNE_PITCH_BIAS_DEFAULT,
        "pitch_bias_deg": WHEEL_TUNE_PITCH_BIAS_DEFAULT / 100.0,
        "modified": False,
        "flags": 0,
        "config_version": 0,
        "message": ack_status_message(ack.status),
    }


def encode_set_buzzer_cfg(seq: int, op: int, tone_id: int = 0) -> bytes:
    """Encode 0x19 buzzer config (op=0 query, 1 unmute, 2 mute+stop, 3 test tone 0..15)."""
    if isinstance(op, bool) or not isinstance(op, int) or not (0 <= op <= BUZZER_OP_TEST_TONE):
        raise ValueError(f"buzzer op must be int in 0..{BUZZER_OP_TEST_TONE}, got {op!r}")
    if isinstance(tone_id, bool) or not isinstance(tone_id, int):
        raise ValueError(f"buzzer tone_id must be int, got {tone_id!r}")
    if op == BUZZER_OP_TEST_TONE:
        if not (0 <= tone_id <= BUZZER_TONE_MAX):
            raise ValueError(f"buzzer tone_id must be in 0..{BUZZER_TONE_MAX}, got {tone_id!r}")
        arg_i16 = (tone_id, 0, 0, 0)
    else:
        if tone_id != 0:
            raise ValueError(f"buzzer tone_id must be 0 for op={op}, got {tone_id!r}")
        arg_i16 = (0, 0, 0, 0)
    return encode_app_command(
        seq=seq,
        cmd_id=ACT_SET_BUZZER_CFG,
        arg_u8=op,
        arg_i16=arg_i16,
        arg_f32=(0.0, 0.0, 0.0),
    )


def parse_buzzer_cfg_ack(ack: AckFrame) -> Dict[str, object]:
    """Decode 0x19 ACK: result_i16=[muted(0/1), playing(0/1), last_tone_id, tier(1=NPWM,2=ADPCM)]."""
    muted = bool(ack.result_i16[0]) if len(ack.result_i16) >= 1 else False
    playing = bool(ack.result_i16[1]) if len(ack.result_i16) >= 2 else False
    last_tone_id = int(ack.result_i16[2]) if len(ack.result_i16) >= 3 else 0
    tier = int(ack.result_i16[3]) if len(ack.result_i16) >= 4 else 0
    tier_label = "ADPCM" if tier == BUZZER_TIER_ADPCM else (
        "NPWM" if tier == BUZZER_TIER_NPWM else f"TIER({tier})"
    )
    return {
        "ok": ack.cmd_id == ACT_SET_BUZZER_CFG and ack.is_ok and len(ack.result_i16) == 4,
        "muted": muted,
        "playing": playing,
        "last_tone_id": last_tone_id,
        "tier": tier,
        "tier_label": tier_label,
    }


def encode_set_precrouch_cfg(
    seq: int,
    op: int,
    ramp_ms: int = 0,
    max_tau_cnm: int = 0,
    ff_scale_pct: int = 0,
    timeout_ms: int = 0,
) -> bytes:
    """Encode 0x1A Stage-0 Auto-PreCrouch config (op=0 query, 1 disable, 2 enable+tune)."""
    if isinstance(op, bool) or not isinstance(op, int) or not (0 <= op <= PRECROUCH_OP_ENABLE):
        raise ValueError(f"precrouch op must be int in 0..{PRECROUCH_OP_ENABLE}, got {op!r}")
    for name, val in (
        ("ramp_ms", ramp_ms),
        ("max_tau_cnm", max_tau_cnm),
        ("ff_scale_pct", ff_scale_pct),
        ("timeout_ms", timeout_ms),
    ):
        if isinstance(val, bool) or not isinstance(val, int):
            raise ValueError(f"precrouch {name} must be int, got {val!r}")
    if op in (PRECROUCH_OP_QUERY, PRECROUCH_OP_DISABLE):
        if (ramp_ms, max_tau_cnm, ff_scale_pct, timeout_ms) != (0, 0, 0, 0):
            raise ValueError(f"precrouch i16 args must all be 0 for op={op}")
        arg_i16 = (0, 0, 0, 0)
    else:
        if ramp_ms != 0 and not (PRECROUCH_RAMP_MS_MIN <= ramp_ms <= PRECROUCH_RAMP_MS_MAX):
            raise ValueError(
                f"ramp_ms must be 0 or in {PRECROUCH_RAMP_MS_MIN}..{PRECROUCH_RAMP_MS_MAX}, got {ramp_ms}"
            )
        if max_tau_cnm != 0 and not (
            PRECROUCH_MAX_TAU_CNM_MIN <= max_tau_cnm <= PRECROUCH_MAX_TAU_CNM_MAX
        ):
            raise ValueError(
                f"max_tau_cnm must be 0 or in {PRECROUCH_MAX_TAU_CNM_MIN}..{PRECROUCH_MAX_TAU_CNM_MAX}, got {max_tau_cnm}"
            )
        if not (PRECROUCH_FF_SCALE_PCT_MIN <= ff_scale_pct <= PRECROUCH_FF_SCALE_PCT_MAX):
            raise ValueError(
                f"ff_scale_pct must be in {PRECROUCH_FF_SCALE_PCT_MIN}..{PRECROUCH_FF_SCALE_PCT_MAX}, got {ff_scale_pct}"
            )
        if timeout_ms != 0 and not (
            PRECROUCH_TIMEOUT_MS_MIN <= timeout_ms <= PRECROUCH_TIMEOUT_MS_MAX
        ):
            raise ValueError(
                f"timeout_ms must be 0 or in {PRECROUCH_TIMEOUT_MS_MIN}..{PRECROUCH_TIMEOUT_MS_MAX}, got {timeout_ms}"
            )
        arg_i16 = (ramp_ms, max_tau_cnm, ff_scale_pct, timeout_ms)
    return encode_app_command(
        seq=seq,
        cmd_id=ACT_SET_PRECROUCH_CFG,
        arg_u8=op,
        arg_i16=arg_i16,
        arg_f32=(0.0, 0.0, 0.0),
    )


def parse_precrouch_cfg_ack(ack: AckFrame) -> Dict[str, object]:
    """Decode 0x1A ACK with graceful fallback on ACK_ERR_UNSUPPORTED (5)."""
    if ack.cmd_id == ACT_SET_PRECROUCH_CFG and ack.status == ACK_ERR_UNSUPPORTED:
        return {
            "ok": False,
            "supported": False,
            "enabled": None,
            "ramp_ms": PRECROUCH_RAMP_MS_DEFAULT,
            "max_tau_cnm": PRECROUCH_MAX_TAU_CNM_DEFAULT,
            "max_tau_nm": PRECROUCH_MAX_TAU_CNM_DEFAULT / 100.0,
            "ff_scale_pct": PRECROUCH_FF_SCALE_PCT_DEFAULT,
            "timeout_ms": PRECROUCH_TIMEOUT_MS_DEFAULT,
            "config_version": 0,
            "message": PRECROUCH_UNSUPPORTED_FALLBACK_MSG,
        }
    if ack.cmd_id == ACT_SET_PRECROUCH_CFG and ack.is_ok and len(ack.result_i16) == 4:
        ramp_ms = int(ack.result_i16[0])
        max_tau_cnm = int(ack.result_i16[1])
        ff_scale_pct = int(ack.result_i16[2])
        timeout_ms = int(ack.result_i16[3])
        return {
            "ok": True,
            "supported": True,
            "enabled": (ack.reserved_u32 & 1) != 0,
            "ramp_ms": ramp_ms,
            "max_tau_cnm": max_tau_cnm,
            "max_tau_nm": max_tau_cnm / 100.0,
            "ff_scale_pct": ff_scale_pct,
            "timeout_ms": timeout_ms,
            "config_version": ack.detail_u32 & 0xFFFFFFFF,
            "message": "",
        }
    return {
        "ok": False,
        "supported": True,
        "enabled": None,
        "ramp_ms": PRECROUCH_RAMP_MS_DEFAULT,
        "max_tau_cnm": PRECROUCH_MAX_TAU_CNM_DEFAULT,
        "max_tau_nm": PRECROUCH_MAX_TAU_CNM_DEFAULT / 100.0,
        "ff_scale_pct": PRECROUCH_FF_SCALE_PCT_DEFAULT,
        "timeout_ms": PRECROUCH_TIMEOUT_MS_DEFAULT,
        "config_version": 0,
        "message": ack_status_message(ack.status),
    }


def encode_ping_sensors(seq: int) -> bytes:
    """Encode 0x02 read-only hip zero offsets & online mask query; bytes [5..25] zero."""
    return encode_app_command(
        seq=seq,
        cmd_id=ACT_PING_SENSORS,
        arg_u8=0,
        arg_i16=(0, 0, 0, 0),
        arg_f32=(0.0, 0.0, 0.0),
    )


def parse_ping_sensors_ack(ack: AckFrame) -> Dict[str, object]:
    """Decode 0x02 ACK: result_i16=[LF,LR,RF,RR] mrad, detail_u32=motor_online_mask."""
    offsets = [int(ack.result_i16[i]) for i in range(4)] if len(ack.result_i16) >= 4 else [0, 0, 0, 0]
    mask = ack.detail_u32 & 0x3F
    return {
        "ok": ack.cmd_id == ACT_PING_SENSORS and ack.is_ok and len(ack.result_i16) >= 4,
        "status": ack.status,
        "offsets_mrad": offsets,
        "motor_online_mask": mask,
        "detail_u32": ack.detail_u32 & 0xFFFFFFFF,
    }


def encode_hip_zero_custom(seq: int, offsets_mrad: Sequence[int]) -> bytes:
    """Encode 0x07 custom 4-hip zero offsets (mrad, each within [-12500, +12500])."""
    vals = list(offsets_mrad)
    if len(vals) != 4:
        raise ValueError(f"offsets_mrad must contain exactly 4 integers, got {len(vals)}")
    clean: List[int] = []
    for i, v in enumerate(vals):
        if isinstance(v, bool) or not isinstance(v, int):
            raise ValueError(f"offsets_mrad[{i}] must be int, got {v!r}")
        if not (-HIP_ZERO_CUSTOM_LIMIT_MRAD <= v <= HIP_ZERO_CUSTOM_LIMIT_MRAD):
            raise ValueError(
                f"offsets_mrad[{i}]={v} out of range "
                f"[{-HIP_ZERO_CUSTOM_LIMIT_MRAD}, +{HIP_ZERO_CUSTOM_LIMIT_MRAD}]"
            )
        clean.append(v)
    return encode_app_command(
        seq=seq,
        cmd_id=ACT_SET_HIP_ZERO_CUSTOM,
        arg_u8=0,
        arg_i16=(clean[0], clean[1], clean[2], clean[3]),
        arg_f32=(0.0, 0.0, 0.0),
    )


def parse_hip_zero_custom_ack(ack: AckFrame) -> Dict[str, object]:
    """Decode 0x07 ACK including Sector 7 Flash persist status in reserved_u32."""
    offsets = [int(ack.result_i16[i]) for i in range(4)] if len(ack.result_i16) >= 4 else [0, 0, 0, 0]
    rsv = ack.reserved_u32 & 0xFFFFFFFF
    flash_ok = (rsv & HIP_ZERO_CUSTOM_RSV_FLASH_OK) != 0
    flash_err = (rsv & HIP_ZERO_CUSTOM_RSV_FLASH_ERR) != 0
    if flash_ok:
        flash_status = "persisted"
        flash_label = "Sector 7 Flash persisted OK"
    elif flash_err:
        flash_status = "flash_error"
        flash_label = "Sector 7 Flash write error (RAM updated)"
    else:
        flash_status = "ram_only"
        flash_label = "legacy RAM-only"
    return {
        "ok": ack.cmd_id == ACT_SET_HIP_ZERO_CUSTOM and ack.is_ok and len(ack.result_i16) >= 4,
        "status": ack.status,
        "offsets_mrad": offsets,
        "config_version": ack.detail_u32 & 0xFFFFFFFF,
        "reserved_u32": rsv,
        "flash_persisted": flash_ok,
        "flash_error": flash_err,
        "flash_status": flash_status,
        "flash_label": flash_label,
    }


def hip_wrap_delta_offset_mrad(hip_idx: int, remove_turns_m: int) -> int:
    """Offset shift in mrad to remove +m rotor turns from q[k]: q' = q - m * 2*pi/9."""
    if isinstance(hip_idx, bool) or not isinstance(hip_idx, int) or not (0 <= hip_idx <= 3):
        raise ValueError(f"hip_idx must be int in 0..3, got {hip_idx!r}")
    if isinstance(remove_turns_m, bool) or not isinstance(remove_turns_m, int):
        raise ValueError(f"remove_turns_m must be int, got {remove_turns_m!r}")
    return int(round(HIP_SIGNS[hip_idx] * remove_turns_m * ONE_ROTOR_TURN_MRAD))


def detect_hip_wrap(
    tlm: Optional["TelemetryFrame"],
    *,
    connected: bool = True,
    fresh: bool = True,
    known_offsets_mrad: Optional[Sequence[int]] = None,
) -> Dict[str, object]:
    """Detect Xiaomi 9:1 single-turn power-cycle wrap jump (+/- 40 deg per rotor turn)."""
    if not connected or not fresh or tlm is None:
        return {"detected": False, "reason": "not_connected_or_stale", "adjustments": []}
    if tlm.is_armed or tlm.is_hw_enabled or tlm.is_ds5_deadman or tlm.rl_mode != 0:
        return {"detected": False, "reason": "not_disarmed", "adjustments": []}
    if (
        (tlm.motor_online_mask & 0x3F) != 0x3F
        or not tlm.are_hips_online
        or not tlm.are_wheels_online
    ):
        return {"detected": False, "reason": "motors_offline", "adjustments": []}
    if len(tlm.q_hip_rad) != 4 or len(tlm.p_hip_raw_rad) != 4 or len(tlm.gyro_rad_s) != 3:
        return {"detected": False, "reason": "missing_fields", "adjustments": []}
    q = [float(v) for v in tlm.q_hip_rad]
    p_raw = [float(v) for v in tlm.p_hip_raw_rad]
    gyro = [float(v) for v in tlm.gyro_rad_s]
    if not all(math.isfinite(v) for v in (*q, *p_raw, *gyro)):
        return {"detected": False, "reason": "non_finite", "adjustments": []}
    gyro_norm = math.sqrt(gyro[0] * gyro[0] + gyro[1] * gyro[1] + gyro[2] * gyro[2])
    if gyro_norm >= HIP_WRAP_STATIONARY_GYRO_MAX_RAD_S:
        return {"detected": False, "reason": "not_stationary", "adjustments": []}

    offending: set[int] = set()
    for k in range(4):
        if abs(q[k]) >= STAGE0_HIP_Q_LIMIT_RAD:
            offending.add(k)
    diff_l = q[0] - q[1]
    diff_r = q[2] - q[3]
    if diff_l <= STAGE0_PAIR_DIFF_MIN_RAD or diff_l >= STAGE0_PAIR_DIFF_MAX_RAD:
        offending.update((0, 1))
    if diff_r <= STAGE0_PAIR_DIFF_MIN_RAD or diff_r >= STAGE0_PAIR_DIFF_MAX_RAD:
        offending.update((2, 3))
    if abs(q[0] - q[2]) > HIP_WRAP_ASYM_TRIGGER_RAD:
        offending.update((0, 2))
    if abs(q[1] - q[3]) > HIP_WRAP_ASYM_TRIGGER_RAD:
        offending.update((1, 3))
    if not offending:
        return {"detected": False, "reason": "no_trigger", "adjustments": []}

    if (
        known_offsets_mrad is not None
        and len(known_offsets_mrad) == 4
        and all(not isinstance(v, bool) and isinstance(v, (int, float)) for v in known_offsets_mrad)
    ):
        base_offsets = [int(round(float(v))) for v in known_offsets_mrad]
    else:
        base_offsets = [int(round((p_raw[k] - HIP_SIGNS[k] * q[k]) * 1000.0)) for k in range(4)]

    def _eval_candidate(moves: Tuple[Tuple[int, int], ...]):
        q_new = list(q)
        move_details = []
        total_abs_m = 0
        residuals: List[float] = []
        for k, m in moves:
            q_after = q[k] - m * ONE_ROTOR_TURN_RAD
            q_new[k] = q_after
            delta_mrad = hip_wrap_delta_offset_mrad(k, m)
            est_off = base_offsets[k] + delta_mrad
            if not (-HIP_ZERO_CUSTOM_LIMIT_MRAD <= est_off <= HIP_ZERO_CUSTOM_LIMIT_MRAD):
                return None
            total_abs_m += abs(m)
            move_details.append((k, m, q_after, delta_mrad, est_off))
        if any(abs(val) >= HIP_WRAP_VALID_Q_MAX_RAD for val in q_new):
            return None
        diff_l_new = q_new[0] - q_new[1]
        diff_r_new = q_new[2] - q_new[3]
        if not (HIP_WRAP_VALID_PAIR_DIFF_MIN_RAD < diff_l_new < HIP_WRAP_VALID_PAIR_DIFF_MAX_RAD):
            return None
        if not (HIP_WRAP_VALID_PAIR_DIFF_MIN_RAD < diff_r_new < HIP_WRAP_VALID_PAIR_DIFF_MAX_RAD):
            return None
        adjs = []
        for k, m, q_after, delta_mrad, est_off in move_details:
            res = abs(q_new[k] - q_new[HIP_MIRROR_INDEX[k]])
            if res > HIP_WRAP_MIRROR_TOL_RAD:
                return None
            residuals.append(res)
            adjs.append(
                {
                    "hip_idx": k,
                    "hip_code": HIP_COMP_CODES[k],
                    "remove_turns_m": m,
                    "delta_q_turns": -m,
                    "q_before": round(q[k], 4),
                    "q_after": round(q_after, 4),
                    "delta_offset_mrad": delta_mrad,
                    "estimated_offset_mrad": est_off,
                    "mirror_residual_rad": round(res, 4),
                }
            )
        rank = (total_abs_m, max(residuals), sum(residuals))
        return (rank, adjs, q_new, [round(diff_l_new, 4), round(diff_r_new, 4)])

    turns_order = (-1, 1, -2, 2)
    best = None
    best_pass = 0
    for k in sorted(offending):
        if abs(q[HIP_MIRROR_INDEX[k]]) >= STAGE0_HIP_Q_LIMIT_RAD:
            continue
        for m in turns_order:
            cand = _eval_candidate(((k, m),))
            if cand is not None and (best is None or cand[0] < best[0]):
                best = cand
                best_pass = 1

    if best is None:
        for k_front in (0, 2):
            if k_front not in offending or abs(q[HIP_MIRROR_INDEX[k_front]]) >= STAGE0_HIP_Q_LIMIT_RAD:
                continue
            for k_rear in (1, 3):
                if k_rear not in offending or abs(q[HIP_MIRROR_INDEX[k_rear]]) >= STAGE0_HIP_Q_LIMIT_RAD:
                    continue
                for m1 in turns_order:
                    for m2 in turns_order:
                        cand = _eval_candidate(((k_front, m1), (k_rear, m2)))
                        if cand is not None and (best is None or cand[0] < best[0]):
                            best = cand
                            best_pass = 2

    if best is None:
        return {"detected": False, "reason": "no_valid_wrap_candidate", "adjustments": []}

    _, adjs, q_new, pair_diff_after = best
    if len(adjs) == 1:
        a = adjs[0]
        summary = (
            f"检测到上电单髋跳圈（未动车 9:1 编码器 ±40° 边界跳变）: "
            f"{a['hip_code']} {a['q_before']:+.3f} -> {a['q_after']:+.3f} rad ({a['delta_q_turns']:+d} 圈)"
        )
    else:
        parts = [
            f"{a['hip_code']} {a['q_before']:+.3f} -> {a['q_after']:+.3f} rad ({a['delta_q_turns']:+d} 圈)"
            for a in adjs
        ]
        summary = f"检测到上电双髋跳圈（未动车 9:1 编码器 ±40° 边界跳变）: {', '.join(parts)}"

    return {
        "detected": True,
        "reason": "wrap_detected",
        "pass_num": best_pass,
        "adjustments": adjs,
        "q_after_rad": [round(v, 4) for v in q_new],
        "pair_diff_after_rad": pair_diff_after,
        "summary": summary,
        "confirm_prompt": HIP_WRAP_SAFETY_CONFIRM_MSG,
    }


def evaluate_teleop_readiness(
    tlm: Optional["TelemetryFrame"],
    *,
    connected: bool = True,
    fresh: bool = True,
    stage0_active: bool = True,
    profile_idx: int = PRIMARY_DEFAULT_PROFILE_IDX,
    live_profile: Optional[Dict[str, object]] = None,
    known_offsets_mrad: Optional[Sequence[int]] = None,
    ds5_battery_raw: Optional[int] = None,
) -> Dict[str, object]:
    """Evaluate 1-tap unlimited DS5 teleop readiness (0x0B -> 0x0C=1) with non-blocking DS5 prompt."""
    stage0 = classify_stage0_readiness(
        tlm if (connected and fresh) else None,
        stage0_active=stage0_active,
        profile_idx=profile_idx,
        live_profile=live_profile,
    )
    armed = bool(tlm is not None and tlm.is_armed)
    hw_enabled = bool(tlm is not None and tlm.is_hw_enabled)
    ds5_online = bool(tlm is not None and tlm.is_ds5_online)
    ds5_warning = bool(tlm is not None and not tlm.is_ds5_online)
    ds5_warning_msg = TELEOP_DS5_WARNING_MSG if ds5_warning else ""
    raw_src = ds5_battery_raw if ds5_battery_raw is not None else (tlm.ds5_battery if tlm is not None else 0)
    bat_raw = max(0, min(255, int(raw_src)))
    low_bat = is_ds5_low_battery(ds5_online, bat_raw)

    if armed:
        banner_text = TELEOP_BANNER_ACTIVE_MSG if hw_enabled else TELEOP_BANNER_STANDBY_MSG
    else:
        banner_text = ""

    gyro_norm: Optional[float] = None
    gyro_ok = False
    if (
        tlm is not None
        and len(tlm.gyro_rad_s) == 3
        and all(math.isfinite(float(v)) for v in tlm.gyro_rad_s)
    ):
        gx, gy, gz = (float(v) for v in tlm.gyro_rad_s)
        gyro_norm = round(math.sqrt(gx * gx + gy * gy + gz * gz), 4)
        gyro_ok = gyro_norm <= TELEOP_STATIONARY_GYRO_MAX_RAD_S

    wrap = detect_hip_wrap(
        tlm,
        connected=connected,
        fresh=fresh,
        known_offsets_mrad=known_offsets_mrad,
    )
    wrap_detected = bool(wrap.get("detected"))

    blockers: List[str] = []
    if not connected or not fresh or tlm is None:
        blockers.append("無新鮮 0x82 遙測（未連線或 >500 ms 逾時）")
    else:
        if tlm.is_armed or tlm.is_hw_enabled or tlm.is_ds5_deadman or tlm.rl_mode != 0:
            if tlm.rl_mode == 3:
                blockers.append(f"rl_mode=3 故障鎖態 ({rl_fault_name(tlm.rl_fault)})")
            else:
                blockers.append(
                    f"非失能待命態 (armed={int(tlm.is_armed)}, hw={int(tlm.is_hw_enabled)}, mode={tlm.rl_mode})"
                )
        if (
            (tlm.motor_online_mask & 0x3F) != 0x3F
            or not tlm.are_hips_online
            or not tlm.are_wheels_online
            or not tlm.is_imu_online
        ):
            blockers.append(
                f"傳感器/電機未全在線 (mask=0x{tlm.motor_online_mask & 0x3F:02X}, imu={int(tlm.is_imu_online)}, "
                f"hips={int(tlm.are_hips_online)}, wheels={int(tlm.are_wheels_online)})"
            )
        if not gyro_ok:
            if gyro_norm is None:
                blockers.append("陀螺儀讀數異常")
            else:
                blockers.append(
                    f"陀螺儀未靜止 (||gyro||={gyro_norm:.3f} > {TELEOP_STATIONARY_GYRO_MAX_RAD_S:.2f} rad/s)"
                )
        if not bool(stage0.get("ready")):
            f_notice = str(stage0.get("fault_notice") or "")
            viols = list(stage0.get("violations") or [])
            if f_notice and f_notice not in blockers:
                blockers.append(f_notice)
            for v in viols:
                if str(v) not in blockers:
                    blockers.append(str(v))
            if not f_notice and not viols:
                blockers.append("當前姿態未滿足起立就緒條件")
        if wrap_detected:
            blockers.append(str(wrap.get("summary") or "檢測到 9:1 上電單髖跳圈，請先執行 0x02→0x07 修正"))

    return {
        "ready": len(blockers) == 0,
        "armed": armed,
        "hw_enabled": hw_enabled,
        "ds5_online": ds5_online,
        "ds5_warning": ds5_warning,
        "ds5_warning_message": ds5_warning_msg,
        "ds5_low_battery": low_bat,
        "ds5_battery_raw": bat_raw,
        "ds5_battery_pct": ds5_battery_pct(bat_raw),
        "ds5_battery_label": format_ds5_battery_label(bat_raw),
        "ds5_low_battery_message": format_ds5_low_battery_message(bat_raw) if low_bat else "",
        "ds5_low_battery_arm_hint": format_ds5_low_battery_arm_hint(bat_raw) if low_bat else "",
        "gyro_norm_rad_s": gyro_norm,
        "wrap_detected": wrap_detected,
        "stage0": stage0,
        "historical_fault_cleared": bool(stage0.get("historical_fault_cleared")),
        "historical_fault_code": int(stage0.get("historical_fault_code") or 0),
        "fault_notice": str(stage0.get("fault_notice") or ""),
        "blockers": blockers,
        "banner_text": banner_text,
    }


def encode_pico_get_version(seq: int) -> bytes:
    """Encode 0x25 Pico firmware version query; all arg bytes [5..25] are strictly zero."""
    return encode_app_command(
        seq=seq,
        cmd_id=ACT_PICO_GET_VERSION,
        arg_u8=0,
        arg_i16=(0, 0, 0, 0),
        arg_f32=(0.0, 0.0, 0.0),
    )


def parse_pico_version_ack(ack: AckFrame) -> Dict[str, object]:
    """Decode 0x25 ACK: result_i16=[major, minor, patch, proto_ver], detail=git_hash, rsv=caps."""
    major = int(ack.result_i16[0]) if len(ack.result_i16) >= 1 else 0
    minor = int(ack.result_i16[1]) if len(ack.result_i16) >= 2 else 0
    patch = int(ack.result_i16[2]) if len(ack.result_i16) >= 3 else 0
    proto_ver = int(ack.result_i16[3]) if len(ack.result_i16) >= 4 else 0
    git_hash_u32 = ack.detail_u32 & 0xFFFFFFFF
    caps = ack.reserved_u32 & 0xFFFFFFFF
    cap_names: List[str] = []
    if caps & PICO_CAP_CLI_0X05:
        cap_names.append("CLI_0x05")
    if caps & PICO_CAP_PROFILE_0X18:
        cap_names.append("PROFILE_0x18")
    if caps & PICO_CAP_SWD_STAGE:
        cap_names.append("SWD_STAGE")
    if caps & PICO_CAP_SELF_OTA:
        cap_names.append("SELF_OTA")
    return {
        "ok": ack.cmd_id == ACT_PICO_GET_VERSION and ack.is_ok and len(ack.result_i16) == 4,
        "major": major,
        "minor": minor,
        "patch": patch,
        "version": f"{major}.{minor}.{patch}",
        "proto_ver": proto_ver,
        "git_short_hash_u32": git_hash_u32,
        "git_short_hash": f"{git_hash_u32:08x}",
        "capability_flags": caps,
        "capabilities": cap_names,
    }


def decode_app_command(raw: Union[bytes, bytearray, memoryview]) -> Optional[Dict[str, object]]:
    if len(raw) < SIZE_APP_CMD_UP:
        return None
    if raw[0] != SOF0 or raw[1] != SOF1 or raw[2] != MSG_APP_CMD_UP:
        return None
    vals = _APP_CMD_STRUCT.unpack_from(raw, 0)
    if vals[-1] != crc16_ccitt(raw[: SIZE_APP_CMD_UP - 2]):
        return None
    return {
        "seq": vals[3],
        "cmd_id": vals[4],
        "arg_u8": vals[5],
        "arg_i16": list(vals[6:10]),
        "arg_f32": list(vals[10:13]),
    }


def decode_app_hello(raw: Union[bytes, bytearray, memoryview]) -> Optional[Dict[str, object]]:
    if len(raw) < SIZE_APP_HELLO:
        return None
    if raw[0] != SOF0 or raw[1] != SOF1 or raw[2] != MSG_APP_HELLO:
        return None
    vals = _APP_HELLO_STRUCT.unpack_from(raw, 0)
    if vals[-1] != crc16_ccitt(raw[: SIZE_APP_HELLO - 2]):
        return None
    return {"seq": vals[3], "client_caps": vals[4], "reserved": vals[5]}


def _clamp(v: float, lo: float, hi: float) -> float:
    return lo if v < lo else (hi if v > hi else v)


def _i16(v: float) -> int:
    return max(-32768, min(32767, int(round(v))))


def _u16(v: float) -> int:
    return max(0, min(65535, int(round(v))))


def _u8(v: int) -> int:
    return max(0, min(255, int(v)))


def encode_telemetry(frame: TelemetryFrame) -> bytes:
    c_flags = frame.config_flags
    body = struct.pack(
        "<BBBBI4B29h2B3H4B",
        SOF0,
        SOF1,
        MSG_TELEMETRY_DOWN,
        frame.seq & 0xFF,
        frame.uptime_ms & 0xFFFFFFFF,
        frame.rl_mode & 0xFF,
        frame.rl_fault & 0xFF,
        frame.status_flags & 0xFF,
        c_flags & 0xFF,
        _i16(frame.qw * 32767.0),
        _i16(frame.qx * 32767.0),
        _i16(frame.qy * 32767.0),
        _i16(frame.qz * 32767.0),
        *(_i16(v * 1000.0) for v in frame.gyro_rad_s),
        *(_i16(v * 100.0) for v in frame.acc_mps2),
        *(_i16(v * 1000.0) for v in frame.q_hip_rad),
        *(_i16(v * 1000.0) for v in frame.p_hip_raw_rad),
        *(_i16(v * 100.0) for v in frame.tau_hip_nm),
        *(_i16(v * 100.0) for v in frame.dq_wheel_rad_s),
        *(_i16(v * 1000.0) for v in frame.tau_wheel_nm),
        _i16(frame.cmd_vx_mps * 1000.0),
        _i16(frame.cmd_wz_rad_s * 1000.0),
        _i16(frame.cmd_dz_m * 10000.0),
        _u8(frame.torque_scale_pct),
        _u8(frame.imu_axis_code),
        _u16(frame.loop_hz),
        _u16(frame.infer_last_us),
        _u16(frame.infer_max_us),
        _u8(frame.motor_online_mask),
        _u8(frame.max_motor_temp_c),
        _u8(frame.ds5_battery),
        _u8(frame.link_meta),
    )
    return body + struct.pack("<H", crc16_ccitt(body))


def encode_telemetry_ext(frame: TelemetryExtFrame) -> bytes:
    body = struct.pack(
        "<4BI8h4B2B4B19hHhH6BH8s",
        SOF0,
        SOF1,
        MSG_TELEMETRY_EXT_DOWN,
        frame.seq & 0xFF,
        frame.uptime_ms & 0xFFFFFFFF,
        *(_i16(v * 1000.0) for v in frame.dq_hip_rad_s),
        *(_i16(v * 1000.0) for v in frame.q_hip_target_rad),
        *(_u8(v) for v in frame.hip_temp_c),
        *(_u8(v) for v in frame.wheel_temp_c),
        *(_u8(v) for v in frame.hip_fault_state),
        _i16(frame.gimbal_yaw_rad * 1000.0),
        _i16(frame.gimbal_pitch_rad * 1000.0),
        _i16(frame.gimbal_dyaw_rad_s * 1000.0),
        _i16(frame.gimbal_dpitch_rad_s * 1000.0),
        *(_i16(v * 100.0) for v in frame.gimbal_tau_nm),
        *(_i16(v * 100.0) for v in frame.head_imu_rpy_deg),
        *(_i16(v * 16384.0) for v in frame.rl_action),
        *(_i16(v * 1000.0) for v in frame.l0_m),
        _i16(frame.v_est_mps * 1000.0),
        _i16(frame.stagger_mm * 10.0),
        _u16(frame.battery_v * 1000.0),
        _i16(frame.bus_current_a * 100.0),
        _u16(frame.handoff_dwell_ms),
        _u8(frame.standup_mode),
        _u8(frame.standup_phase),
        _u8(frame.chassis_mode),
        _u8(frame.blend_weight_pct),
        _u8(frame.guard_flags),
        _u8(frame.active_keymap_id),
        _u16(frame.active_keymap_hash),
        b"\x00" * 8,
    )
    return body + struct.pack("<H", crc16_ccitt(body))


def encode_ack(ack: AckFrame) -> bytes:
    res = [max(-32768, min(32767, int(v))) for v in ack.result_i16[:4]]
    while len(res) < 4:
        res.append(0)
    body = struct.pack(
        "<6B4h2I",
        SOF0,
        SOF1,
        MSG_ACK_DOWN,
        ack.seq & 0xFF,
        ack.cmd_id & 0xFF,
        ack.status & 0xFF,
        *res,
        ack.detail_u32 & 0xFFFFFFFF,
        ack.reserved_u32 & 0xFFFFFFFF,
    )
    return body + struct.pack("<H", crc16_ccitt(body))


def encode_bridge_status(st: BridgeStatusFrame, mac_bytes: Optional[bytes] = None) -> bytes:
    if mac_bytes is None:
        if st.ds5_mac and ":" in st.ds5_mac:
            try:
                mac_bytes = bytes(int(p, 16) for p in st.ds5_mac.split(":"))
            except ValueError:
                mac_bytes = b"\x00" * 6
        else:
            mac_bytes = b"\x00" * 6
    if len(mac_bytes) != 6:
        mac_bytes = b"\x00" * 6
    body = struct.pack(
        "<4BI2B6s4h5H",
        SOF0,
        SOF1,
        MSG_BRIDGE_STATUS_DOWN,
        st.seq & 0xFF,
        st.pico_uptime_ms & 0xFFFFFFFF,
        st.bridge_flags & 0xFF,
        st.ds5_battery & 0xFF,
        mac_bytes,
        _i16(_clamp(st.lx, -1.0, 1.0) * 512.0),
        _i16(_clamp(st.ly, -1.0, 1.0) * 512.0),
        _i16(_clamp(st.rx, -1.0, 1.0) * 512.0),
        _i16(_clamp(st.ry, -1.0, 1.0) * 512.0),
        _u16(_clamp(st.l2, 0.0, 1.0) * 1023.0),
        _u16(_clamp(st.r2, 0.0, 1.0) * 1023.0),
        st.buttons & 0xFFFF,
        st.mc02_rx_frames_lo & 0xFFFF,
        st.uart_tx_frames_lo & 0xFFFF,
    )
    return body + struct.pack("<H", crc16_ccitt(body))


def encode_cli_chunk(seq: int, payload: bytes) -> bytes:
    trimmed = payload[:57]
    padded = trimmed + b"\x00" * (57 - len(trimmed))
    body = struct.pack("<5B57s", SOF0, SOF1, MSG_CLI_RX_DOWN, seq & 0xFF, len(trimmed), padded)
    return body + struct.pack("<H", crc16_ccitt(body))


def encode_cli_tx_chunk(seq: int, payload: bytes) -> bytes:
    """Encode 0x05 DS5_MSG_CLI_TX_UP (64 B mirror of 0x85; payload strictly 0..57 bytes)."""
    raw = bytes(payload)
    if len(raw) > 57:
        raise ValueError(f"CLI TX chunk length must be 0..57 bytes, got {len(raw)}")
    padded = raw + b"\x00" * (57 - len(raw))
    body = struct.pack("<5B57s", SOF0, SOF1, MSG_CLI_TX_UP, seq & 0xFF, len(raw), padded)
    return body + struct.pack("<H", crc16_ccitt(body))


def encode_cli_tx_text(
    text: str, seq_start: int = 1, append_newline: bool = True
) -> List[Tuple[int, bytes]]:
    """Split UTF-8 CLI text into <=57 B 0x05 frames with sequential wrapping seq."""
    if not text:
        return []
    payload_text = text
    if append_newline and not payload_text.endswith(("\n", "\r")):
        payload_text += "\r\n"
    raw = payload_text.encode("utf-8", errors="replace")
    frames: List[Tuple[int, bytes]] = []
    seq = seq_start & 0xFF
    for off in range(0, len(raw), 57):
        chunk = raw[off : off + 57]
        frames.append((seq, encode_cli_tx_chunk(seq, chunk)))
        seq = (seq + 1) & 0xFF
    return frames


def decode_cli_tx_chunk(
    raw: Union[bytes, bytearray, memoryview], offset: int = 0
) -> Optional[TerminalChunk]:
    """Decode 0x05 DS5_MSG_CLI_TX_UP frame matching 0x85 layout."""
    if len(raw) - offset < SIZE_CLI_TX_UP:
        return None
    if raw[offset] != SOF0 or raw[offset + 1] != SOF1 or raw[offset + 2] != MSG_CLI_TX_UP:
        return None
    vals = _CLI_TX_STRUCT.unpack_from(raw, offset)
    n = vals[4]
    if n > 57:
        return None
    if vals[-1] != crc16_ccitt(memoryview(raw)[offset : offset + SIZE_CLI_TX_UP - 2]):
        return None
    return TerminalChunk(seq=vals[3], data=vals[5][:n])


def decode_telemetry(raw: Union[bytes, bytearray, memoryview], offset: int = 0) -> Optional[TelemetryFrame]:
    if len(raw) - offset < SIZE_TELEMETRY_DOWN:
        return None
    if raw[offset] != SOF0 or raw[offset + 1] != SOF1 or raw[offset + 2] != MSG_TELEMETRY_DOWN:
        return None
    vals = _TELEMETRY_STRUCT.unpack_from(raw, offset)
    if vals[-1] != crc16_ccitt(memoryview(raw)[offset : offset + SIZE_TELEMETRY_DOWN - 2]):
        return None

    qw_raw, qx_raw, qy_raw, qz_raw = (v / 32767.0 for v in vals[9:13])
    q_norm = math.sqrt(qw_raw * qw_raw + qx_raw * qx_raw + qy_raw * qy_raw + qz_raw * qz_raw)
    if q_norm <= 1e-4:
        q_norm = 1.0
    qw, qx, qy, qz = qw_raw / q_norm, qx_raw / q_norm, qy_raw / q_norm, qz_raw / q_norm

    up_x = 2.0 * (qx * qz - qw * qy)
    up_y = 2.0 * (qy * qz + qw * qx)
    up_z = 1.0 - 2.0 * (qx * qx + qy * qy)
    sinp = _clamp(-up_x, -1.0, 1.0)
    pitch_rad = math.asin(sinp)
    roll_rad = math.atan2(up_y, up_z)
    yaw_rad = math.atan2(2.0 * (qw * qz + qx * qy), 1.0 - 2.0 * (qy * qy + qz * qz))

    config_flags = vals[8]
    left_esc = ((config_flags >> TLM_CFG_WL_ESC_SHIFT) & 0x03) + 1
    right_esc = ((config_flags >> TLM_CFG_WR_ESC_SHIFT) & 0x03) + 1
    left_sign = -1 if (config_flags & TLM_CFG_WL_SIGN_NEG) != 0 else 1
    right_sign = -1 if (config_flags & TLM_CFG_WR_SIGN_NEG) != 0 else 1

    return TelemetryFrame(
        seq=vals[3],
        uptime_ms=vals[4],
        rl_mode=vals[5],
        rl_fault=vals[6],
        status_flags=vals[7],
        config_flags=config_flags,
        qw=qw,
        qx=qx,
        qy=qy,
        qz=qz,
        roll_deg=math.degrees(roll_rad),
        pitch_deg=math.degrees(pitch_rad),
        yaw_deg=math.degrees(yaw_rad),
        up_in_body=(up_x, up_y, up_z),
        gyro_rad_s=tuple(v * 0.001 for v in vals[13:16]),
        acc_mps2=tuple(v * 0.01 for v in vals[16:19]),
        q_hip_rad=tuple(v * 0.001 for v in vals[19:23]),
        p_hip_raw_rad=tuple(v * 0.001 for v in vals[23:27]),
        tau_hip_nm=tuple(v * 0.01 for v in vals[27:31]),
        dq_wheel_rad_s=tuple(v * 0.01 for v in vals[31:33]),
        tau_wheel_nm=tuple(v * 0.001 for v in vals[33:35]),
        cmd_vx_mps=vals[35] * 0.001,
        cmd_wz_rad_s=vals[36] * 0.001,
        cmd_dz_m=vals[37] * 0.0001,
        torque_scale_pct=vals[38],
        imu_axis_code=vals[39],
        loop_hz=vals[40],
        infer_last_us=vals[41],
        infer_max_us=vals[42],
        motor_online_mask=vals[43],
        max_motor_temp_c=vals[44],
        ds5_battery=vals[45],
        link_meta=vals[46],
        left_wheel_esc_id=left_esc,
        right_wheel_esc_id=right_esc,
        left_wheel_sign=left_sign,
        right_wheel_sign=right_sign,
    )


def decode_ack(raw: Union[bytes, bytearray, memoryview], offset: int = 0) -> Optional[AckFrame]:
    if len(raw) - offset < SIZE_ACK_DOWN:
        return None
    if raw[offset] != SOF0 or raw[offset + 1] != SOF1 or raw[offset + 2] != MSG_ACK_DOWN:
        return None
    vals = _ACK_STRUCT.unpack_from(raw, offset)
    if vals[-1] != crc16_ccitt(memoryview(raw)[offset : offset + SIZE_ACK_DOWN - 2]):
        return None
    return AckFrame(
        seq=vals[3],
        cmd_id=vals[4],
        status=vals[5],
        result_i16=tuple(vals[6:10]),
        detail_u32=vals[10],
        reserved_u32=vals[11],
    )


def decode_bridge_status(
    raw: Union[bytes, bytearray, memoryview], offset: int = 0
) -> Optional[BridgeStatusFrame]:
    if len(raw) - offset < SIZE_BRIDGE_STATUS_DOWN:
        return None
    if raw[offset] != SOF0 or raw[offset + 1] != SOF1 or raw[offset + 2] != MSG_BRIDGE_STATUS_DOWN:
        return None
    vals = _BRIDGE_STATUS_STRUCT.unpack_from(raw, offset)
    if vals[-1] != crc16_ccitt(memoryview(raw)[offset : offset + SIZE_BRIDGE_STATUS_DOWN - 2]):
        return None

    mac_bytes = vals[7]
    if all(b == 0 for b in mac_bytes):
        mac_str = "未綁定"
    else:
        mac_str = ":".join(f"{b:02X}" for b in mac_bytes)

    return BridgeStatusFrame(
        seq=vals[3],
        pico_uptime_ms=vals[4],
        bridge_flags=vals[5],
        ds5_battery=vals[6],
        ds5_mac=mac_str,
        lx=_clamp(vals[8] / 512.0, -1.0, 1.0),
        ly=_clamp(vals[9] / 512.0, -1.0, 1.0),
        rx=_clamp(vals[10] / 512.0, -1.0, 1.0),
        ry=_clamp(vals[11] / 512.0, -1.0, 1.0),
        l2=_clamp(vals[12] / 1023.0, 0.0, 1.0),
        r2=_clamp(vals[13] / 1023.0, 0.0, 1.0),
        buttons=vals[14],
        mc02_rx_frames_lo=vals[15],
        uart_tx_frames_lo=vals[16],
    )


def decode_cli_chunk(
    raw: Union[bytes, bytearray, memoryview], offset: int = 0
) -> Optional[TerminalChunk]:
    if len(raw) - offset < SIZE_CLI_RX_DOWN:
        return None
    if raw[offset] != SOF0 or raw[offset + 1] != SOF1 or raw[offset + 2] != MSG_CLI_RX_DOWN:
        return None
    vals = _CLI_RX_STRUCT.unpack_from(raw, offset)
    n = vals[4]
    if n > 57:
        return None
    if vals[-1] != crc16_ccitt(memoryview(raw)[offset : offset + SIZE_CLI_RX_DOWN - 2]):
        return None
    return TerminalChunk(seq=vals[3], data=vals[5][:n])


def decode_telemetry_ext(
    raw: Union[bytes, bytearray, memoryview], offset: int = 0
) -> Optional[TelemetryExtFrame]:
    if len(raw) - offset < SIZE_TELEMETRY_EXT_DOWN:
        return None
    if raw[offset] != SOF0 or raw[offset + 1] != SOF1 or raw[offset + 2] != MSG_TELEMETRY_EXT_DOWN:
        return None
    vals = _TELEMETRY_EXT_STRUCT.unpack_from(raw, offset)
    if vals[-1] != crc16_ccitt(memoryview(raw)[offset : offset + SIZE_TELEMETRY_EXT_DOWN - 2]):
        return None

    return TelemetryExtFrame(
        seq=vals[3],
        uptime_ms=vals[4],
        dq_hip_rad_s=tuple(v * 0.001 for v in vals[5:9]),
        q_hip_target_rad=tuple(v * 0.001 for v in vals[9:13]),
        hip_temp_c=tuple(vals[13:17]),
        wheel_temp_c=tuple(vals[17:19]),
        hip_fault_state=tuple(vals[19:23]),
        gimbal_yaw_rad=vals[23] * 0.001,
        gimbal_pitch_rad=vals[24] * 0.001,
        gimbal_dyaw_rad_s=vals[25] * 0.001,
        gimbal_dpitch_rad_s=vals[26] * 0.001,
        gimbal_tau_nm=tuple(v * 0.01 for v in vals[27:29]),
        head_imu_rpy_deg=tuple(v * 0.01 for v in vals[29:32]),
        rl_action=tuple(v / 16384.0 for v in vals[32:38]),
        l0_m=tuple(v * 0.001 for v in vals[38:40]),
        v_est_mps=vals[40] * 0.001,
        stagger_mm=vals[41] * 0.1,
        battery_v=vals[42] * 0.001,
        bus_current_a=vals[43] * 0.01,
        handoff_dwell_ms=vals[44],
        standup_mode=vals[45],
        standup_phase=vals[46],
        chassis_mode=vals[47],
        blend_weight_pct=vals[48],
        guard_flags=vals[49],
        active_keymap_id=vals[50],
        active_keymap_hash=vals[51],
    )


def decode_keymap_config_down(
    raw: Union[bytes, bytearray, memoryview], offset: int = 0
) -> Optional[KeymapWirePayload]:
    if len(raw) - offset < SIZE_KEYMAP_CFG_DOWN:
        return None
    if raw[offset] != SOF0 or raw[offset + 1] != SOF1 or raw[offset + 2] != MSG_KEYMAP_CFG_DOWN:
        return None
    wire_crc = struct.unpack_from("<H", raw, offset + SIZE_KEYMAP_CFG_DOWN - 2)[0]
    if wire_crc != crc16_ccitt(memoryview(raw)[offset : offset + SIZE_KEYMAP_CFG_DOWN - 2]):
        return None
    payload = bytes(raw[offset : offset + SIZE_KEYMAP_CFG_DOWN])
    return KeymapWirePayload(seq=raw[offset + 3] & 0xFF, payload64=payload)


class StreamFrameParser:
    """Sliding-window stream frame parser matching `BridgeProtocol.kt` / `mc02_receiver.hpp`."""

    def __init__(self) -> None:
        self._buf = bytearray()
        self.valid_frames: int = 0
        self.crc_errors: int = 0

    def reset(self) -> None:
        self._buf.clear()

    def feed(self, data: Union[bytes, bytearray, memoryview]) -> List[ParsedDownlinkFrame]:
        out: List[ParsedDownlinkFrame] = []
        for b in data:
            self._feed_byte(b, out)
        return out

    def _resync_from(self, start: int) -> None:
        n = len(self._buf)
        for pos in range(start, n):
            if self._buf[pos] != SOF0:
                continue
            if pos + 1 < n and self._buf[pos + 1] != SOF1:
                continue
            del self._buf[:pos]
            return
        self._buf.clear()

    def _feed_byte(self, byte: int, out: List[ParsedDownlinkFrame]) -> None:
        n = len(self._buf)
        if n == 0:
            if byte == SOF0:
                self._buf.append(byte)
            return
        if n == 1:
            if byte == SOF1:
                self._buf.append(byte)
            elif byte == SOF0:
                self._buf[0] = SOF0
            else:
                self._buf.clear()
            return

        if n < MAX_FRAME_SIZE:
            self._buf.append(byte)
        else:
            self.crc_errors += 1
            self._resync_from(1)

        while len(self._buf) >= 3:
            msg_type = self._buf[2]
            expected = expected_frame_size(msg_type)
            if msg_type not in DOWNLINK_MSG_TYPES or expected <= 0 or expected > MAX_FRAME_SIZE:
                self.crc_errors += 1
                self._resync_from(1)
                continue
            if len(self._buf) < expected:
                return

            frame: Optional[ParsedDownlinkFrame]
            if msg_type == MSG_TELEMETRY_DOWN:
                frame = decode_telemetry(self._buf, 0)
            elif msg_type == MSG_ACK_DOWN:
                frame = decode_ack(self._buf, 0)
            elif msg_type == MSG_BRIDGE_STATUS_DOWN:
                frame = decode_bridge_status(self._buf, 0)
            elif msg_type == MSG_CLI_RX_DOWN:
                frame = decode_cli_chunk(self._buf, 0)
            elif msg_type == MSG_TELEMETRY_EXT_DOWN:
                frame = decode_telemetry_ext(self._buf, 0)
            elif msg_type == MSG_KEYMAP_CFG_DOWN:
                frame = decode_keymap_config_down(self._buf, 0)
            else:
                frame = None

            if frame is None:
                self.crc_errors += 1
                self._resync_from(1)
                continue

            self.valid_frames += 1
            out.append(frame)
            del self._buf[:expected]
            if len(self._buf) > 0 and self._buf[0] != SOF0:
                self._resync_from(0)
            elif len(self._buf) >= 2 and self._buf[1] != SOF1:
                self._resync_from(1)
