package com.mc02.balance.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Binary wire protocol shared across DM-MC02 (STM32H723), Pico 2 W, and Android Companion App.
 * Matches `protocol/include/ds5_remote/protocol.h` byte-for-byte (little-endian, CRC-16/CCITT-FALSE).
 */
object BridgeProtocol {
    const val SOF0: Byte = 0xA5.toByte()
    const val SOF1: Byte = 0x5A.toByte()
    const val DEFAULT_WIFI_HOST = "192.168.4.1"
    const val DEFAULT_BROADCAST_HOST = "192.168.4.255"
    const val DEFAULT_UDP_PORT = 14550
    const val MAX_FRAME_SIZE = 128

    // Frame message types
    const val MSG_CMD_UP = 0x01
    const val MSG_APP_CMD_UP = 0x02
    const val MSG_APP_HELLO = 0x03
    const val MSG_KEYMAP_CFG_UP = 0x04
    const val MSG_CLI_TX_UP = 0x05
    const val MSG_FEEDBACK_DOWN = 0x81
    const val MSG_TELEMETRY_DOWN = 0x82
    const val MSG_ACK_DOWN = 0x83
    const val MSG_BRIDGE_STATUS_DOWN = 0x84
    const val MSG_CLI_RX_DOWN = 0x85
    const val MSG_TELEMETRY_EXT_DOWN = 0x86
    const val MSG_KEYMAP_CFG_DOWN = 0x87

    // Fixed frame lengths in bytes
    const val CMD_FRAME_SIZE = 22
    const val SIZE_CMD_UP = CMD_FRAME_SIZE
    const val FLAG_BT_CONNECTED = 1 shl 0
    const val FLAG_DEADMAN_EN = 1 shl 1
    const val SIZE_APP_CMD_UP = 28
    const val SIZE_APP_HELLO = 8
    const val SIZE_KEYMAP_CFG = 64
    const val SIZE_CLI_TX_UP = 64
    const val CLI_TX_MAX_CHUNK = 57
    const val SIZE_FEEDBACK_DOWN = 12
    const val SIZE_TELEMETRY_DOWN = 84
    const val SIZE_ACK_DOWN = 24
    const val SIZE_BRIDGE_STATUS_DOWN = 36
    const val SIZE_CLI_RX_DOWN = 64
    const val SIZE_TELEMETRY_EXT_DOWN = 96
    const val SIZE_KEYMAP_CFG_DOWN = 64

    // 0x02 App calibration & control command IDs (0x04..0x06, 0x08 are DEPRECATED reserved IDs)
    const val ACT_EMERGENCY_STOP = 0x01
    const val ACT_PING_SENSORS = 0x02
    const val ACT_CALIBRATE_IMU = 0x03
    @Deprecated("Deprecated reserved command ID (0x04); calibration removed in v3")
    const val ACT_SET_IMU_AXIS_MAP = 0x04
    @Deprecated("Deprecated reserved command ID (0x05); calibration removed in v3")
    const val ACT_ZERO_HIPS_NOMINAL = 0x05
    @Deprecated("Deprecated reserved command ID (0x06); calibration removed in v3")
    const val ACT_ZERO_HIPS_PRESET = 0x06
    const val ACT_SET_HIP_ZERO_CUSTOM = 0x07
    @Deprecated("Deprecated reserved command ID (0x08); calibration removed in v3")
    const val ACT_SET_WHEEL_MAP = 0x08
    const val ACT_SET_MODEL_AND_MIT = 0x09
    const val ACT_SET_TORQUE_SCALE = 0x0A
    const val ACT_SET_TELEOP_LIMITS = 0x0B
    const val ACT_ARM_TELEOP = 0x0C
    const val ACT_TIMED_RUN = 0x0D
    const val ACT_RUN_BENCHMARK = 0x0E
    const val ACT_SET_STANDUP_MODE = 0x0F
    const val ACT_TRIGGER_RECOVERY = 0x10
    const val ACT_SET_CHASSIS_MODE = 0x11
    const val ACT_ZERO_HIPS_FLOOR = 0x12
    const val ACT_READ_HIP_DIAG = 0x13
    const val ACT_ZERO_HIPS_MEASURED = 0x14
    const val ACT_CLEAR_HIP_ERROR = 0x15
    const val ACT_SET_IDLE_HIP_POLL = 0x16
    const val ACT_STAND_PREFLIGHT = 0x17
    const val STAND_PREFLIGHT_V1_P2 = 0x5102
    const val ACT_SET_SAFE_PROFILE = 0x18
    const val SAFE_PROFILE_QUERY_ACTIVE = 0xFF
    const val ACT_SET_BUZZER_CFG = 0x19
    const val ACT_SET_PRECROUCH_CFG = 0x1A
    const val ACT_SET_WHEEL_TUNE_CFG = 0x1B
    const val ACT_BENCH_SWEEP = 0x1E
    const val ACT_SET_HIP_COMP = 0x1F

    const val BUZZER_OP_QUERY = 0
    const val BUZZER_OP_UNMUTE = 1
    const val BUZZER_OP_MUTE = 2
    const val BUZZER_OP_TEST = 3

    // 0x1A Stage-0 Auto-PreCrouch runtime options (Run 18+ defaults)
    const val PRECROUCH_OP_QUERY = 0
    const val PRECROUCH_OP_DISABLE = 1
    const val PRECROUCH_OP_ENABLE = 2
    const val PRECROUCH_RAMP_MS_MIN = 500
    const val PRECROUCH_RAMP_MS_MAX = 2500
    const val PRECROUCH_RAMP_MS_DEFAULT = 1200
    const val PRECROUCH_MAX_TAU_CNM_MIN = 600
    const val PRECROUCH_MAX_TAU_CNM_MAX = 1800
    const val PRECROUCH_MAX_TAU_CNM_DEFAULT = 1400
    const val PRECROUCH_FF_PCT_MIN = 0
    const val PRECROUCH_FF_PCT_MAX = 100
    const val PRECROUCH_FF_PCT_DEFAULT = 45
    const val PRECROUCH_TIMEOUT_MS_MIN = 1500
    const val PRECROUCH_TIMEOUT_MS_MAX = 4000
    const val PRECROUCH_TIMEOUT_MS_DEFAULT = 3000
    const val PRECROUCH_UNSUPPORTED_FALLBACK = "固件默认随档位自动启用（P0/P2–P5 开启，P1 关闭）"

    // 0x1B Live wheel / rock-damping tuning (v4.1 verified defaults & exact MC02 clamps)
    const val WHEEL_TUNE_OP_QUERY = 0
    const val WHEEL_TUNE_OP_RESET = 1
    const val WHEEL_TUNE_OP_APPLY = 2
    const val WHEEL_TUNE_GAIN_MIN = 0
    const val WHEEL_TUNE_GAIN_MAX = 50
    const val WHEEL_TUNE_GAIN_DEFAULT = 0
    const val WHEEL_TUNE_GAIN_UNCHANGED = -1
    const val WHEEL_TUNE_DQW_MIN = 50
    const val WHEEL_TUNE_DQW_MAX = 100
    const val WHEEL_TUNE_DQW_DEFAULT = 100
    const val WHEEL_TUNE_DQW_UNCHANGED = -1
    const val WHEEL_TUNE_FIR_MIN = 50
    const val WHEEL_TUNE_FIR_MAX = 100
    const val WHEEL_TUNE_FIR_DEFAULT = 100
    const val WHEEL_TUNE_FIR_UNCHANGED = -1
    const val WHEEL_TUNE_PITCH_MIN_CDEG = -300
    const val WHEEL_TUNE_PITCH_MAX_CDEG = 300
    const val WHEEL_TUNE_PITCH_DEFAULT_CDEG = 0
    const val WHEEL_TUNE_PITCH_UNCHANGED = -32768
    const val WHEEL_TUNE_UNSUPPORTED_FALLBACK = "固件使用内置轮控参数（暂未启用 0x1B 在线调参）"

    // 0x0B Teleop limits v4.1 verified defaults & hard safety caps
    const val TELEOP_DEFAULT_MAX_VX = 0.70f
    const val TELEOP_DEFAULT_MAX_WZ = 1.20f
    const val TELEOP_DEFAULT_MAX_DZ = 0.05f
    const val TELEOP_MIN_VX = 0.10f
    const val TELEOP_MAX_VX_CAP = 1.20f
    const val TELEOP_MIN_WZ = 0.20f
    const val TELEOP_MAX_WZ_CAP = 2.50f
    const val TELEOP_MIN_DZ = 0.00f
    const val TELEOP_MAX_DZ_CAP = 0.05f

    fun clampTeleopVx(v: Float): Float = if (v.isFinite()) v.coerceIn(TELEOP_MIN_VX, TELEOP_MAX_VX_CAP) else TELEOP_DEFAULT_MAX_VX
    fun clampTeleopWz(v: Float): Float = if (v.isFinite()) v.coerceIn(TELEOP_MIN_WZ, TELEOP_MAX_WZ_CAP) else TELEOP_DEFAULT_MAX_WZ
    fun clampTeleopDz(v: Float): Float = if (v.isFinite()) v.coerceIn(TELEOP_MIN_DZ, TELEOP_MAX_DZ_CAP) else TELEOP_DEFAULT_MAX_DZ

    // Live unlimited DS5 teleop status banners (Single-Tap L1 Toggle + Circle E-Stop)
    const val TELEOP_STANDBY_BANNER = "遥控待命已就绪 (无限时长) · 轻点一下 DS5 L1 起身并锁定使能 · 再点 L1 或按 ○ 0ms 急停"
    const val TELEOP_ACTIVE_BANNER = "遥控行驶中 · 左摇杆前后 / 右摇杆转向 / L2·R2 主动升降 (±5cm) · 再点 L1 或 ○ 急停"
    const val TELEOP_DS5_OFFLINE_HINT = "请打开 DS5 手柄"
    const val TELEOP_START_FEEDBACK_RETRY_DELAY_MS = 350L
    const val TELEOP_ESTOP_LATCH_HINT =
        "紧急停机 [0x01] 会锁存车端急停标志 (floor_estop_) 并拦截 DS5 L1；解除后请先点「解除急停 [0x0C=0]」清除锁存，再重新进入遥控。"

    // DS5 battery scale audit (Bluepad32 uni_hid_parser_ds5.c: ctl->battery = (status & 0x0F) * 25 + 1):
    // raw=0 means disconnected/unavailable (never alert on 0); raw=1 is DualSense Level 0 (<10% empty);
    // raw=26 is Level 1 (10%..19%); threshold 38 covers <=15% on 0..255 scale.
    const val DS5_LOW_BATTERY_RAW_THRESHOLD = 38
    const val DS5_BT_DROPPED_BANNER = "DS5 手柄蓝牙断连！底盘执行 0.8s 受控刹停后停机，请检查手柄电量与连接"
    const val DS5_BT_DROPPED_MARKER = "DS5_BT_DROPPED"

    fun isDs5LowBattery(ds5Online: Boolean, rawBattery: Int): Boolean =
        ds5Online && rawBattery in 1..DS5_LOW_BATTERY_RAW_THRESHOLD

    fun resolveEffectiveDs5BatteryRaw(telemetry: TelemetryFrame, bridge: BridgeStatusFrame): Int = when {
        bridge.isBtConnected && bridge.ds5Battery > 0 -> bridge.ds5Battery
        telemetry.isDs5Online && telemetry.ds5Battery > 0 -> telemetry.ds5Battery
        else -> 0
    }

    fun formatDs5BatteryLabel(rawBattery: Int): String = when {
        rawBattery <= 0 -> "--"
        rawBattery == 1 -> "<10% (raw=1)"
        else -> {
            val pct = ((rawBattery.coerceIn(0, 255) * 100f) / 255f).roundToInt()
            "$pct% (raw=$rawBattery)"
        }
    }

    fun formatDs5LowBatteryBanner(rawBattery: Int): String =
        "DS5 手柄电量极低 (${formatDs5BatteryLabel(rawBattery)})！请立即充电，避免行驶中蓝牙断连"

    fun formatDs5LowBatteryArmHint(rawBattery: Int): String =
        "⚠ DS5 手柄电量极低 (${formatDs5BatteryLabel(rawBattery)})！高速遥控极易蓝牙断连，强烈建议先充电再上力"

    // Xiaomi 9:1 planetary hip single-turn rotor wrap constants (1 rotor rev = 2*pi/9 rad = 40.0 deg = 698.1317 mrad)
    const val HIP_ROTOR_GEAR_RATIO = 9.0
    const val ONE_ROTOR_TURN_RAD = (2.0 * kotlin.math.PI / 9.0).toFloat()
    const val ONE_ROTOR_TURN_MRAD_EXACT = 2000.0 * kotlin.math.PI / 9.0
    const val ONE_ROTOR_TURN_DEG = 40.0f
    const val HIP_ZERO_OFFSET_MIN_MRAD = -12500
    const val HIP_ZERO_OFFSET_MAX_MRAD = 12500
    val HIP_SIGNS = floatArrayOf(-1f, -1f, 1f, 1f)
    const val RL_FAULT_HIP_LIMIT = 5
    const val RL_FAULT_STANDUP_TIMEOUT = 7
    const val RL_FAULT_START_FEEDBACK = 13
    const val RL_FAULT_EMERGENCY_STOP = 16
    val NONBLOCKING_HISTORICAL_FAULTS = setOf(
        RL_FAULT_HIP_LIMIT,
        RL_FAULT_STANDUP_TIMEOUT,
        RL_FAULT_START_FEEDBACK
    )

    /**
     * Returns true when a 0x0C(1) ACK was rejected due to StartWindow refill lag right after 0x0B
     * (result_i16[0] == 13 kStartFeedback). Matches protocol.h ACK_ERR_NOT_STATIONARY (4) and
     * defensively ACK_ERR_INVALID_ARG (3) while requiring result_i16[0] == 13 (zero false positives).
     */
    fun isTeleopStartFeedbackRetryable(ack: AckFrame): Boolean =
        ack.cmdId == ACT_ARM_TELEOP &&
            (ack.status == ACK_ERR_NOT_STATIONARY || ack.status == ACK_ERR_INVALID_ARG) &&
            ack.resultI16.isNotEmpty() &&
            ack.resultI16[0] == RL_FAULT_START_FEEDBACK

    /**
     * Computes exact zero_offset delta (in mrad) to shift q[hipIdx] by -removeTurnsM * (2*pi/9) rad:
     * q[k] = HIP_SIGNS[k] * (p_raw[k] - zero_offset[k])
     * => q'[k] = q[k] - removeTurnsM * (2*pi/9) requires delta_offset = round(HIP_SIGNS[k] * removeTurnsM * 698.1317).
     */
    fun hipWrapDeltaOffsetMrad(hipIdx: Int, removeTurnsM: Int): Int {
        require(hipIdx in 0..3) { "Hip index must be 0..3" }
        return (HIP_SIGNS[hipIdx].toDouble() * removeTurnsM * ONE_ROTOR_TURN_MRAD_EXACT).roundToInt()
    }

    // 0x1F Hip compensation bounds & Run 18+ defaults (UI hard cap <= 3000 cNm = 30.0 Nm)
    const val HIP_COMP_KP_MIN = 50
    const val HIP_COMP_KP_MAX = 300
    const val HIP_COMP_FF_MIN = 50
    const val HIP_COMP_FF_MAX = 300
    const val HIP_COMP_COULOMB_MIN_CNM = 0
    const val HIP_COMP_COULOMB_MAX_CNM = 600
    const val HIP_COMP_MAX_TAU_UI_CAP_CNM = 3000
    val HIP_COMP_DEFAULT_RF = intArrayOf(180, 130, 240, 3000)
    val HIP_COMP_DEFAULT_OTHER = intArrayOf(100, 100, 0, 1800)

    // Wave 2 Stage-0 flat-floor entry limits (proven in Run 1 / Run 18; no rear prop required)
    const val STAGE0_ENTRY_MIN_UP_Z = 0.819f
    const val STAGE0_ENTRY_MAX_TILT_DEG = 35.0f
    const val STAGE0_ENTRY_MAX_ABS_HIP_RAD = 1.30f
    const val STAGE0_ENTRY_PAIR_DIFF_MIN_RAD = -1.28f
    const val STAGE0_ENTRY_PAIR_DIFF_MAX_RAD = 1.06f

    // Strict RL / P1 / Stage-0-OFF hip entry limits
    const val RL_STRICT_MAX_ABS_HIP_RAD = 0.80f
    const val RL_STRICT_PAIR_DIFF_MIN_RAD = -1.16f
    const val RL_STRICT_PAIR_DIFF_MAX_RAD = 1.06f

    // Recommended pre-launch battery threshold (Run 1 sagged 22.70 V -> 19.26 V at 295.5 W / 15.34 A)
    const val PRELAUNCH_RECOMMENDED_BATTERY_V = 23.0f

    // Firmware & CAN bus isolation sync metadata (MC02-Infantry v5 0.8s BT-drop controlled braking)
    const val FIRMWARE_SYNC_TAG = "v6.3 v5 · P4 · 0.8s 断连刹停"
    const val BUS_FDCAN1_SUMMARY = "FDCAN1 · 4×Mi Hips (ID2..5 / 0x006)"
    const val BUS_FDCAN2_SUMMARY = "FDCAN2 · 2×M3508 (0x202/0x204) + M2006 ID5 (0x205/0x1FF)"

    val WAVE2_OPERATING_NOTICES: List<Pair<String, String>> = listOf(
        "01 一键进入无限时长遥控模式（0x0B→0x0C）" to "主操作区点击「一键进入遥控模式 [0x0C]」即自动同步安全限幅并解锁待命（无限时长），轻点一下 DS5 L1 起身并锁定使能（左摇杆前后 / 右摇杆转向 / L2·R2 主动升降 ±5cm），再点 L1 或按 ○ 0ms 急停；P4 默认 40°/50° 门限，平地 Stage-0 入口 |q|<1.30 rad、前后差 (-1.28,+1.06) rad、倾角 ≤35°。",
        "02 上电未动车单髋跳圈（±40° / ±698 mrad 一键恢复）" to "小米 9:1 髋关节为单圈转子编码器，24V 重启后偶发边界跳圈（±2π/9 ≈ ±0.698 rad）导致超限；确认未动车且物理姿态左右对称时，直接使用界面 0x02→0x07 一键恢复并落盘 Sector 7 Flash，无需重新起立标定。",
        "03 上力前静置 ≥2 秒与电压检查" to "每次上力/遥控起立前请保持底盘静置 ≥2 秒，让失能态 Mahony（kp=1.50/ki=0.02）充分收敛陀螺零偏后再切入运行态；同时确认电池电压 ≥23.0 V（置于防滑橡胶垫 μ≥0.8，切勿在光滑瓷砖直接起立）。",
        "04 v4.1 限幅与参数默认（0x0B / 0x1B / 0x1F）" to "0x0B 推荐默认 vx=0.70 m/s、wz=1.20 rad/s、dz=0.05 m（安全硬上限 1.20 m/s / 2.50 rad/s / 0.05 m）；v4.1 默认 0x1B {gain=0%, dqw=100%, fir=100%, bias=0.00°}（连车自动同步实车值）；RF 补偿 UI 硬上限 ≤30.0 Nm，在线健康髋严禁发 0x15 清错。",
        "05 急停锁存解除与历史故障放行" to "紧急停机（0x01）会立即卸力并锁存车端急停标志（拦截 DS5 L1），恢复前请点击「解除急停 [0x0C=0]」清除锁存后再进遥控；失能态仅残留历史超限 (fault=5)、起身超时 (fault=7) 或启动反馈缺失 (fault=13) 且实测传感器全绿时可直接进遥控（车端 0x0C=1 自动清零历史故障）。",
        "06 DS5 电量监控与 0.8s 断连受控刹停" to "Pico 2 W 透传 Bluepad32 DualSense 真实电量 ((nibble×25)+1)：raw=0 代表离线/未知，raw=1 代表 Level 0 (<10% 严重亏电)；≤15% (raw 1..38) 时顶部常驻不可关闭红字警报。行驶中 (armed=1 或 rl_mode=2) 若手柄蓝牙 1→0 断连，立即弹出红字告警并写入 DS5_BT_DROPPED 日志与 CSV event_marker，底盘执行 0.8s 受控刹停。"
    )

    const val ZERO_FLOOR_OP_CHECK = 0
    const val ZERO_FLOOR_OP_COMMIT = 1
    const val ZERO_FLOOR_OP_SHOW = 2

    // 0x14 measured / vertical-shin zero ACK detail_u32 & reserved_u32 bits
    const val ZERO_MEASURED_NOT_STAT_HIP_MOVING = 1L shl 0
    const val ZERO_MEASURED_NOT_STAT_SAMPLE_SKEW = 1L shl 1
    const val ZERO_MEASURED_NOT_STAT_GYRO_MOVING = 1L shl 2
    const val ZERO_MEASURED_NOT_STAT_IMU_TILT_Z = 1L shl 3
    const val ZERO_MEASURED_NOT_STAT_IMU_TILT_XY = 1L shl 4
    const val ZERO_MEASURED_OFFLINE_IMU = 1L shl 4
    const val ZERO_MEASURED_RES_PERSISTED_OK = 1L shl 0
    const val ZERO_MEASURED_RES_PERSIST_ERR = 1L shl 1

    // Pico 2 W local commands
    const val ACT_PICO_RUMBLE_LED_TEST = 0x20
    const val ACT_PICO_LOCK_DS5_MAC = 0x21
    const val ACT_PICO_FORGET_BT_KEYS = 0x22
    const val ACT_PICO_ENTER_BOOTSEL = 0x23
    const val ACT_PICO_GET_KEYMAP = 0x24
    const val ACT_PICO_GET_VERSION = 0x25

    const val PICO_CAP_CLI_0X05 = 1L shl 0
    const val PICO_CAP_PROFILE_0X18 = 1L shl 1
    const val PICO_CAP_SWD_STAGE = 1L shl 2
    const val PICO_CAP_SELF_OTA = 1L shl 3

    // 0x83 ACK status codes
    const val ACK_OK = 0x00
    const val ACK_ERR_ARMED = 0x01
    const val ACK_ERR_SENSOR_OFFLINE = 0x02
    const val ACK_ERR_INVALID_ARG = 0x03
    const val ACK_ERR_NOT_STATIONARY = 0x04
    const val ACK_ERR_UNSUPPORTED = 0x05

    // 0x83 ACK detail_u32 subcodes (0x0C / 0x0D with ACK_ERR_SENSOR_OFFLINE)
    const val ACK_DETAIL_IMU_OFFLINE = 0x100L
    const val ACK_DETAIL_STOP_INCOMPLETE = 0x200L

    // 0x82 status_flags bitmasks
    const val TLM_STATUS_ARMED = 1 shl 0
    const val TLM_STATUS_HW_ENABLED = 1 shl 1
    const val TLM_STATUS_IMU_ONLINE = 1 shl 2
    const val TLM_STATUS_HIPS_ONLINE = 1 shl 3
    const val TLM_STATUS_WHEELS_ONLINE = 1 shl 4
    const val TLM_STATUS_DS5_ONLINE = 1 shl 5
    const val TLM_STATUS_DS5_DEADMAN = 1 shl 6
    const val TLM_STATUS_FULL_MODEL = 1 shl 7

    // 0x82 config_flags bitmasks
    const val TLM_CFG_PURE_TORQUE = 1 shl 0
    const val TLM_CFG_WL_ESC_SHIFT = 1
    const val TLM_CFG_WR_ESC_SHIFT = 3
    const val TLM_CFG_WL_SIGN_NEG = 1 shl 5
    const val TLM_CFG_WR_SIGN_NEG = 1 shl 6
    const val TLM_CFG_PICO_BT_ONLINE = 1 shl 7

    // 0x86 guard_flags bitmasks
    const val GUARD_PITCH_OK = 1 shl 0
    const val GUARD_ROLL_OK = 1 shl 1
    const val GUARD_GYRO_OK = 1 shl 2
    const val GUARD_V_EST_OK = 1 shl 3
    const val GUARD_HIP_NOM_OK = 1 shl 4
    const val GUARD_STAGGER_OK = 1 shl 5
    const val GUARD_HIP_DIFF_TRIPPED = 1 shl 6
    const val GUARD_GIMBAL_HOLD_ACTIVE = 1 shl 7

    // 0x84 bridge_flags bitmasks
    const val BRIDGE_FLAG_BT_CONNECTED = 1 shl 0
    const val BRIDGE_FLAG_DEADMAN_L1 = 1 shl 1
    const val BRIDGE_FLAG_MC02_ALIVE = 1 shl 2
    const val BRIDGE_FLAG_MAC_LOCKED = 1 shl 3
    const val BRIDGE_FLAG_BLE_CONNECTED = 1 shl 4
    const val BRIDGE_FLAG_WIFI_AP_UP = 1 shl 5

    // DS5 buttons bitmasks
    const val BTN_CROSS = 1 shl 0
    const val BTN_CIRCLE = 1 shl 1
    const val BTN_SQUARE = 1 shl 2
    const val BTN_TRIANGLE = 1 shl 3
    const val BTN_L1 = 1 shl 4
    const val BTN_R1 = 1 shl 5
    const val BTN_L2_DIG = 1 shl 6
    const val BTN_R2_DIG = 1 shl 7
    const val BTN_L3 = 1 shl 8
    const val BTN_R3 = 1 shl 9
    const val BTN_UP = 1 shl 10
    const val BTN_DOWN = 1 shl 11
    const val BTN_LEFT = 1 shl 12
    const val BTN_RIGHT = 1 shl 13
    const val BTN_CREATE = 1 shl 14
    const val BTN_OPTIONS = 1 shl 15

    val NOMINAL_HIPS_RAD = floatArrayOf(0.425f, -0.225f, 0.425f, -0.225f)
    val PRESET_HIP_OFFSETS_RAD = floatArrayOf(0.1679f, -1.9874f, -0.1683f, 1.9870f)
    val HIP_NAMES = arrayOf("LF 左前 (ID5)", "LR 左后 (ID3)", "RF 右前 (ID4)", "RR 右后 (ID2)")

    fun expectedFrameSize(msgType: Int): Int = when (msgType and 0xFF) {
        MSG_CMD_UP -> SIZE_CMD_UP
        MSG_APP_CMD_UP -> SIZE_APP_CMD_UP
        MSG_APP_HELLO -> SIZE_APP_HELLO
        MSG_KEYMAP_CFG_UP -> SIZE_KEYMAP_CFG
        MSG_CLI_TX_UP -> SIZE_CLI_TX_UP
        MSG_FEEDBACK_DOWN -> SIZE_FEEDBACK_DOWN
        MSG_TELEMETRY_DOWN -> SIZE_TELEMETRY_DOWN
        MSG_ACK_DOWN -> SIZE_ACK_DOWN
        MSG_BRIDGE_STATUS_DOWN -> SIZE_BRIDGE_STATUS_DOWN
        MSG_CLI_RX_DOWN -> SIZE_CLI_RX_DOWN
        MSG_TELEMETRY_EXT_DOWN -> SIZE_TELEMETRY_EXT_DOWN
        MSG_KEYMAP_CFG_DOWN -> SIZE_KEYMAP_CFG_DOWN
        else -> 0
    }

    /**
     * CRC-16/CCITT-FALSE (poly=0x1021, init=0xFFFF).
     */
    fun crc16Ccitt(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Int {
        var crc = 0xFFFF
        for (i in 0 until length) {
            val b = data[offset + i].toInt() and 0xFF
            crc = crc xor (b shl 8)
            for (bit in 0 until 8) {
                crc = if ((crc and 0x8000) != 0) {
                    ((crc shl 1) xor 0x1021) and 0xFFFF
                } else {
                    (crc shl 1) and 0xFFFF
                }
            }
        }
        return crc
    }

    fun encodeVirtualCmd(
        seq: Int, lx: Float, ly: Float, rx: Float, ry: Float, l2: Float, r2: Float,
        buttons: Int, deadman: Boolean, connected: Boolean = true, batteryPct: Int = 100
    ): ByteArray {
        fun stick(v: Float) = (v.coerceIn(-1f, 1f) * 512f).roundToInt().coerceIn(-512, 512).toShort()
        fun trigger(v: Float) = (v.coerceIn(0f, 1f) * 1023f).roundToInt().coerceIn(0, 1023).toShort()
        val flags = (if (connected) FLAG_BT_CONNECTED else 0) or (if (deadman) FLAG_DEADMAN_EN else 0)
        val buf = ByteBuffer.allocate(CMD_FRAME_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(SOF0).put(SOF1).put(MSG_CMD_UP.toByte()).put(seq.toByte())
        buf.putShort(stick(lx)).putShort(stick(ly)).putShort(stick(rx)).putShort(stick(ry))
        buf.putShort(trigger(l2)).putShort(trigger(r2)).putShort(buttons.toShort())
        buf.put(flags.toByte()).put((batteryPct.coerceIn(0, 100) * 255 / 100).toByte())
        buf.putShort(crc16Ccitt(buf.array(), 0, CMD_FRAME_SIZE - 2).toShort())
        return buf.array()
    }

    fun encodeAppHello(seq: Int, subscribeTelemetry: Boolean = true): ByteArray {
        val buf = ByteBuffer.allocate(SIZE_APP_HELLO).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(SOF0)
        buf.put(SOF1)
        buf.put(MSG_APP_HELLO.toByte())
        buf.put((seq and 0xFF).toByte())
        buf.put((if (subscribeTelemetry) 0x01 else 0x00).toByte())
        buf.put(0)
        val raw = buf.array()
        val crc = crc16Ccitt(raw, 0, SIZE_APP_HELLO - 2)
        buf.putShort(crc.toShort())
        return raw
    }

    fun encodeCliTx(
        seq: Int,
        payload: ByteArray,
        offset: Int = 0,
        length: Int = payload.size - offset
    ): ByteArray {
        require(offset >= 0 && length in 0..CLI_TX_MAX_CHUNK && offset + length <= payload.size) {
            "CLI TX chunk length must be 0..$CLI_TX_MAX_CHUNK bytes"
        }
        val raw = ByteArray(SIZE_CLI_TX_UP)
        raw[0] = SOF0
        raw[1] = SOF1
        raw[2] = MSG_CLI_TX_UP.toByte()
        raw[3] = (seq and 0xFF).toByte()
        raw[4] = length.toByte()
        if (length > 0) {
            System.arraycopy(payload, offset, raw, 5, length)
        }
        val crc = crc16Ccitt(raw, 0, SIZE_CLI_TX_UP - 2)
        raw[62] = (crc and 0xFF).toByte()
        raw[63] = ((crc ushr 8) and 0xFF).toByte()
        return raw
    }

    fun encodeCliLineFrames(startSeq: Int, commandLine: String): List<ByteArray> {
        val terminated = if (commandLine.endsWith("\n") || commandLine.endsWith("\r")) {
            commandLine
        } else {
            "$commandLine\r\n"
        }
        val bytes = terminated.toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty()) return emptyList()
        val frames = ArrayList<ByteArray>((bytes.size + CLI_TX_MAX_CHUNK - 1) / CLI_TX_MAX_CHUNK)
        var offset = 0
        var seq = startSeq
        while (offset < bytes.size) {
            val len = minOf(CLI_TX_MAX_CHUNK, bytes.size - offset)
            frames.add(encodeCliTx(seq++, bytes, offset, len))
            offset += len
        }
        return frames
    }

    fun encodeSetSafeProfile(seq: Int, profileIdx: Int): ByteArray {
        require(profileIdx in 0..5) { "Safe profile index must be 0..5" }
        return encodeAction(seq, ACT_SET_SAFE_PROFILE, profileIdx)
    }

    /** Non-mutating read-only active profile query (0x18 arg_u8=0xFF, allowed anytime). */
    fun encodeQueryActiveSafeProfile(seq: Int): ByteArray =
        encodeAction(seq, ACT_SET_SAFE_PROFILE, SAFE_PROFILE_QUERY_ACTIVE)

    fun encodeBuzzerCfg(seq: Int, op: Int, toneId: Int = 0): ByteArray {
        require(op in BUZZER_OP_QUERY..BUZZER_OP_TEST) { "Buzzer op must be 0..3" }
        if (op == BUZZER_OP_TEST) {
            require(toneId in 0..15) { "Buzzer test tone_id must be 0..15" }
        } else {
            require(toneId == 0) { "Buzzer tone_id must be 0 when op != 3" }
        }
        return encodeAppCommand(
            seq = seq,
            cmdId = ACT_SET_BUZZER_CFG,
            argU8 = op,
            argI16 = intArrayOf(toneId, 0, 0, 0),
            argF32 = FloatArray(3)
        )
    }

    fun encodePreCrouchCfg(
        seq: Int,
        op: Int,
        rampMs: Int = 0,
        maxTauCNm: Int = 0,
        ffScalePct: Int = 0,
        timeoutMs: Int = 0
    ): ByteArray {
        require(op in PRECROUCH_OP_QUERY..PRECROUCH_OP_ENABLE) { "PreCrouch op must be 0..2" }
        if (op == PRECROUCH_OP_QUERY || op == PRECROUCH_OP_DISABLE) {
            require(rampMs == 0 && maxTauCNm == 0 && ffScalePct == 0 && timeoutMs == 0) {
                "PreCrouch arg_i16 must all be 0 for op=$op"
            }
        } else {
            require(rampMs == 0 || rampMs in PRECROUCH_RAMP_MS_MIN..PRECROUCH_RAMP_MS_MAX) {
                "PreCrouch ramp_ms must be 0 or $PRECROUCH_RAMP_MS_MIN..$PRECROUCH_RAMP_MS_MAX"
            }
            require(maxTauCNm == 0 || maxTauCNm in PRECROUCH_MAX_TAU_CNM_MIN..PRECROUCH_MAX_TAU_CNM_MAX) {
                "PreCrouch max_tau_cNm must be 0 or $PRECROUCH_MAX_TAU_CNM_MIN..$PRECROUCH_MAX_TAU_CNM_MAX"
            }
            require(ffScalePct in PRECROUCH_FF_PCT_MIN..PRECROUCH_FF_PCT_MAX) {
                "PreCrouch ff_scale_pct must be $PRECROUCH_FF_PCT_MIN..$PRECROUCH_FF_PCT_MAX"
            }
            require(timeoutMs == 0 || timeoutMs in PRECROUCH_TIMEOUT_MS_MIN..PRECROUCH_TIMEOUT_MS_MAX) {
                "PreCrouch timeout_ms must be 0 or $PRECROUCH_TIMEOUT_MS_MIN..$PRECROUCH_TIMEOUT_MS_MAX"
            }
        }
        return encodeAppCommand(
            seq = seq,
            cmdId = ACT_SET_PRECROUCH_CFG,
            argU8 = op,
            argI16 = intArrayOf(rampMs, maxTauCNm, ffScalePct, timeoutMs),
            argF32 = FloatArray(3)
        )
    }

    fun encodePicoGetVersion(seq: Int): ByteArray =
        encodeAction(seq, ACT_PICO_GET_VERSION, 0)

    fun encodeCalibrateImu(seq: Int): ByteArray =
        encodeAction(seq, ACT_CALIBRATE_IMU, 0)

    /** Read-only query returning current 4 hip zero offsets in mrad (ACK result_i16[0..3]). */
    fun encodePingSensors(seq: Int): ByteArray =
        encodeAction(seq, ACT_PING_SENSORS, 0)

    /**
     * Disarmed-only custom 4-hip zero offset write (mrad, each within [-12500, +12500]).
     * Used for 9:1 single-turn (+/-2*pi/9 = +/-698 mrad) power-cycle wrap recovery with Sector 7 Flash persistence.
     */
    fun encodeSetHipZeroCustom(seq: Int, offsetsMrad: IntArray): ByteArray {
        require(offsetsMrad.size == 4) { "Hip zero offsets must have 4 entries [LF, LR, RF, RR]" }
        for (i in 0..3) {
            require(offsetsMrad[i] in HIP_ZERO_OFFSET_MIN_MRAD..HIP_ZERO_OFFSET_MAX_MRAD) {
                "Hip[$i] offset ${offsetsMrad[i]} mrad outside [$HIP_ZERO_OFFSET_MIN_MRAD, $HIP_ZERO_OFFSET_MAX_MRAD]"
            }
        }
        return encodeAppCommand(
            seq = seq,
            cmdId = ACT_SET_HIP_ZERO_CUSTOM,
            argU8 = 0,
            argI16 = offsetsMrad,
            argF32 = FloatArray(3)
        )
    }

    fun encodeQueryHipComp(seq: Int, hipIndex: Int): ByteArray {
        require(hipIndex in 0..3) { "Hip index must be 0..3" }
        return encodeAction(seq, ACT_SET_HIP_COMP, hipIndex)
    }

    fun encodeSetHipComp(
        seq: Int,
        hipIndex: Int,
        kpScalePct: Int,
        ffScalePct: Int,
        coulombCNm: Int,
        maxTauCNm: Int
    ): ByteArray {
        require(hipIndex in 0..3) { "Hip index must be 0..3" }
        require(kpScalePct in HIP_COMP_KP_MIN..HIP_COMP_KP_MAX) { "kp_scale_pct must be $HIP_COMP_KP_MIN..$HIP_COMP_KP_MAX" }
        require(ffScalePct in HIP_COMP_FF_MIN..HIP_COMP_FF_MAX) { "ff_scale_pct must be $HIP_COMP_FF_MIN..$HIP_COMP_FF_MAX" }
        require(coulombCNm in HIP_COMP_COULOMB_MIN_CNM..HIP_COMP_COULOMB_MAX_CNM) {
            "coulomb_cNm must be $HIP_COMP_COULOMB_MIN_CNM..$HIP_COMP_COULOMB_MAX_CNM"
        }
        require(maxTauCNm in 0..HIP_COMP_MAX_TAU_UI_CAP_CNM) {
            "max_tau_cNm UI hard cap is 0..$HIP_COMP_MAX_TAU_UI_CAP_CNM"
        }
        return encodeAppCommand(
            seq = seq,
            cmdId = ACT_SET_HIP_COMP,
            argU8 = hipIndex,
            argI16 = intArrayOf(kpScalePct, ffScalePct, coulombCNm, maxTauCNm),
            argF32 = FloatArray(3)
        )
    }

    fun encodeWheelTuneCfg(
        seq: Int,
        op: Int,
        wheelGainPct: Int = 0,
        dqwObsScalePct: Int = 0,
        firAlphaPct: Int = 0,
        pitchBiasCdeg: Int = 0
    ): ByteArray {
        require(op in WHEEL_TUNE_OP_QUERY..WHEEL_TUNE_OP_APPLY) { "Wheel tune op must be 0..2" }
        if (op == WHEEL_TUNE_OP_QUERY || op == WHEEL_TUNE_OP_RESET) {
            require(wheelGainPct == 0 && dqwObsScalePct == 0 && firAlphaPct == 0 && pitchBiasCdeg == 0) {
                "Wheel tune arg_i16 must all be 0 for op=$op"
            }
        } else {
            require(wheelGainPct == WHEEL_TUNE_GAIN_UNCHANGED || wheelGainPct in WHEEL_TUNE_GAIN_MIN..WHEEL_TUNE_GAIN_MAX) {
                "wheel_gain_pct must be -1 or $WHEEL_TUNE_GAIN_MIN..$WHEEL_TUNE_GAIN_MAX"
            }
            require(dqwObsScalePct == WHEEL_TUNE_DQW_UNCHANGED || dqwObsScalePct == 0 || dqwObsScalePct in WHEEL_TUNE_DQW_MIN..WHEEL_TUNE_DQW_MAX) {
                "dqw_obs_scale_pct must be -1, 0, or $WHEEL_TUNE_DQW_MIN..$WHEEL_TUNE_DQW_MAX"
            }
            require(firAlphaPct == WHEEL_TUNE_FIR_UNCHANGED || firAlphaPct in WHEEL_TUNE_FIR_MIN..WHEEL_TUNE_FIR_MAX) {
                "fir_alpha_pct must be -1 or $WHEEL_TUNE_FIR_MIN..$WHEEL_TUNE_FIR_MAX"
            }
            require(pitchBiasCdeg == WHEEL_TUNE_PITCH_UNCHANGED || pitchBiasCdeg in WHEEL_TUNE_PITCH_MIN_CDEG..WHEEL_TUNE_PITCH_MAX_CDEG) {
                "pitch_bias_cdeg must be -32768 or $WHEEL_TUNE_PITCH_MIN_CDEG..$WHEEL_TUNE_PITCH_MAX_CDEG"
            }
        }
        return encodeAppCommand(
            seq = seq,
            cmdId = ACT_SET_WHEEL_TUNE_CFG,
            argU8 = op,
            argI16 = intArrayOf(wheelGainPct, dqwObsScalePct, firAlphaPct, pitchBiasCdeg),
            argF32 = FloatArray(3)
        )
    }

    fun formatPicoCapabilities(caps: Long): String {
        val tags = buildList {
            if (caps and PICO_CAP_CLI_0X05 != 0L) add("CLI")
            if (caps and PICO_CAP_PROFILE_0X18 != 0L) add("PROF")
            if (caps and PICO_CAP_SWD_STAGE != 0L) add("SWD")
            if (caps and PICO_CAP_SELF_OTA != 0L) add("OTA")
        }
        return if (tags.isEmpty()) "0x${caps.toString(16).uppercase()}" else tags.joinToString("·")
    }

    /** Actions with only a byte operand leave all four i16 and three f32 slots zero. */
    fun encodeAction(seq: Int, cmdId: Int, argU8: Int = 0): ByteArray =
        encodeAppCommand(seq, cmdId, argU8)

    fun encodeAppCommand(
        seq: Int,
        cmdId: Int,
        argU8: Int = 0,
        argI16: IntArray = IntArray(4),
        argF32: FloatArray = FloatArray(3)
    ): ByteArray {
        val buf = ByteBuffer.allocate(SIZE_APP_CMD_UP).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(SOF0)
        buf.put(SOF1)
        buf.put(MSG_APP_CMD_UP.toByte())
        buf.put((seq and 0xFF).toByte())
        buf.put((cmdId and 0xFF).toByte())
        buf.put((argU8 and 0xFF).toByte())
        for (i in 0 until 4) {
            val v = if (i < argI16.size) argI16[i].coerceIn(-32768, 32767) else 0
            buf.putShort(v.toShort())
        }
        for (i in 0 until 3) {
            val v = if (i < argF32.size) argF32[i] else 0f
            buf.putFloat(v)
        }
        val raw = buf.array()
        val crc = crc16Ccitt(raw, 0, SIZE_APP_CMD_UP - 2)
        buf.putShort(crc.toShort())
        return raw
    }

    fun rlModeName(mode: Int): String = when (mode) {
        0 -> "Disabled (安全锁定)"
        1 -> "SoftStart (缓启动)"
        2 -> "Active (闭环平衡)"
        3 -> "Fault (故障保护)"
        else -> "Unknown($mode)"
    }

    fun rlFaultName(fault: Int): String = when (fault) {
        0 -> "无故障"
        1 -> "IMU 超时离线"
        2 -> "髋关节超时离线"
        3 -> "驱动轮超时离线"
        4 -> "机身倾角超限"
        5 -> "髋角行程/差角超限"
        6 -> "神经网络推理异常"
        7 -> "起身超时 (StandupTimeout)"
        8 -> "CAN 发送失败 (CanTxFailed)"
        9 -> "启动晃动超限 (StartSwing)"
        10 -> "启动收腿超限 (StartFold)"
        11 -> "启动左右不对称 (StartAsymmetry)"
        12 -> "启动运动超限 (StartMotion)"
        13 -> "启动反馈缺失 (StartFeedback)"
        14 -> "髋关节帧被拒收 (HipFrameRejected)"
        15 -> "控制周期中断 (ControlGap)"
        16 -> "急停触发 (EmergencyStop)"
        else -> "未知故障($fault)"
    }

    private val floorZeroDiagnostics = buildList {
        for (fault in listOf(
            "缺采样、超时(>120ms)或仅心跳帧",
            "状态非失能/超限/非有限值",
            "过圈歧义/跳变/残差过大",
            "位置或速度未静止"
        )) {
            for (hip in HIP_NAMES) add("${hip.substringBefore(' ')} $fault")
        }
        add("IMU数据无效或未标定对齐")
        add("IMU静止或倾角(>2°)门限未通过")
        add("缺少肚皮/主轮触地支撑或平面拟合失败")
        add("缺少独立前后位置X/触地见证参考(防盲目归零)")
        add("闭链求解/分支/重放误差(>0.01mm或>10mrad)超限")
        add("电机符号/安装方向校验未通过")
        add("CAN ID/总线/物理身份不匹配")
        add("缺少或歧义的已标定电机映射表")
        add("底盘未完全失能/已武装/忙")
        add("采集期间触发急停或配置变更")
        add("参数非法或序列号冲突")
        add("采样窗口超时(2s)")
        add("无有效持久化记录(或未保留HZC1扇区)")
        add("Flash写入或回读校验失败")
        add("提交结果不确定(请用op=2查询)")
        add("固件内部错误")
    }

    fun floorZeroDetailReasons(detailU32: Long): List<String> =
        floorZeroDiagnostics.filterIndexed { bit, _ -> detailU32 and (1L shl bit) != 0L }

    fun ackStatusMessage(status: Int, detailU32: Long = 0L): String = when (status) {
        ACK_OK -> "执行成功"
        ACK_ERR_ARMED -> "底盘处于解锁运行态，请先点击【急停 / 锁定】后再执行"
        ACK_ERR_SENSOR_OFFLINE -> when (detailU32) {
            ACK_DETAIL_IMU_OFFLINE -> "BMI088 IMU 离线 (0x100)，请检查 SPI2 / 供电"
            ACK_DETAIL_STOP_INCOMPLETE -> "前次停机失能未完成 (0x200 StopIncomplete)，请确认急停完毕"
            else -> "关键传感器或电机无反馈，请检查 CAN / 24V 供电"
        }
        ACK_ERR_INVALID_ARG -> "参数越界或格式非法"
        ACK_ERR_NOT_STATIONARY -> "采样期间检测到车身晃动，请保持底盘完全静止后重试"
        ACK_ERR_UNSUPPORTED -> "目标固件不支持该指令"
        else -> "未知应答状态 ($status)"
    }

    fun isVerticalShinLevelOk(upInBody: FloatArray): Boolean =
        upInBody.size >= 3 &&
            upInBody[0].isFinite() && upInBody[1].isFinite() && upInBody[2].isFinite() &&
            upInBody[2] >= 0.9945f &&
            kotlin.math.abs(upInBody[0]) <= 0.090f &&
            kotlin.math.abs(upInBody[1]) <= 0.090f

    fun formatMeasuredZeroRejectReason(status: Int, detailU32: Long): String {
        val hexSuffix = if (detailU32 != 0L) " (0x${detailU32.toString(16)})" else ""
        return when (status) {
            ACK_ERR_ARMED -> "需完全失能/非忙$hexSuffix"
            ACK_ERR_INVALID_ARG -> "参数或保留字节非法$hexSuffix"
            ACK_ERR_SENSOR_OFFLINE -> {
                val parts = buildList {
                    for (i in 0..3) {
                        if ((detailU32 and (1L shl i)) != 0L) {
                            add("${HIP_NAMES[i].substringBefore(' ')} 离线")
                        }
                    }
                    if ((detailU32 and ZERO_MEASURED_OFFLINE_IMU) != 0L) add("IMU 离线")
                }
                val body = if (parts.isNotEmpty()) parts.joinToString("、") else "四髋或 IMU 离线"
                "$body$hexSuffix"
            }
            ACK_ERR_NOT_STATIONARY -> {
                val parts = buildList {
                    if ((detailU32 and ZERO_MEASURED_NOT_STAT_HIP_MOVING) != 0L) add("髋关节抖动")
                    if ((detailU32 and ZERO_MEASURED_NOT_STAT_SAMPLE_SKEW) != 0L) add("四髋采样时间差过大")
                    if ((detailU32 and ZERO_MEASURED_NOT_STAT_GYRO_MOVING) != 0L) add("机体角速度超限")
                    if ((detailU32 and ZERO_MEASURED_NOT_STAT_IMU_TILT_Z) != 0L) add("机身Z倾角超限")
                    if ((detailU32 and ZERO_MEASURED_NOT_STAT_IMU_TILT_XY) != 0L) add("机身俯仰/横滚超限")
                }
                val body = if (parts.isNotEmpty()) parts.joinToString("、") else "机身或关节晃动超限 (4帧判稳)"
                "$body$hexSuffix"
            }
            else -> "status=$status$hexSuffix"
        }
    }

    fun formatCommandAckMessage(
        cmdId: Int,
        status: Int,
        resultI16: IntArray = IntArray(4),
        detailU32: Long = 0L,
        reservedU32: Long = 0L
    ): String {
        if (cmdId == ACT_ZERO_HIPS_FLOOR && status != ACK_OK) {
            return floorZeroDetailReasons(detailU32).firstOrNull() ?: ackStatusMessage(status)
        }
        if (status != ACK_OK) return when (cmdId) {
            ACT_ZERO_HIPS_MEASURED -> "垂直标定拒绝 · ${formatMeasuredZeroRejectReason(status, detailU32)}"
            ACT_READ_HIP_DIAG -> when (status) {
                ACK_ERR_INVALID_ARG -> "诊断索引或附加参数非法（索引须为 0..60，其余参数全零）"
                ACK_ERR_UNSUPPORTED -> "控制器忙，无法获取诊断快照"
                else -> ackStatusMessage(status, detailU32)
            }
            ACT_CLEAR_HIP_ERROR -> when (status) {
                ACK_ERR_ARMED -> "底盘未完全失能或忙，拒绝排队 MIT 0xFB 清错"
                ACK_ERR_INVALID_ARG -> "髋关节索引非法（须为 0..3，其余参数全零）"
                ACK_ERR_UNSUPPORTED -> if (detailU32 == 0x1501L) {
                    "目标髋在线且健康，车端已拒绝 MIT 0xFB 清错 (0x1501)"
                } else {
                    "车端已拒绝 MIT 0xFB 清错 (detail=0x${detailU32.toString(16)})"
                }
                else -> ackStatusMessage(status, detailU32)
            }
            ACT_SET_IDLE_HIP_POLL -> when (status) {
                ACK_ERR_ARMED -> "底盘未完全失能或忙，拒绝开启诊断轮询租约"
                ACK_ERR_INVALID_ARG -> "轮询租约参数越界（mask 0..15, duration 1..30000ms, interval 8..1000ms）"
                else -> ackStatusMessage(status, detailU32)
            }
            ACT_SET_PRECROUCH_CFG -> when (status) {
                ACK_ERR_UNSUPPORTED -> PRECROUCH_UNSUPPORTED_FALLBACK
                ACK_ERR_ARMED -> "底盘未完全失能或忙，请先锁定后再修改 Stage-0 配置"
                ACK_ERR_INVALID_ARG -> "Stage-0 参数越界（ramp 500..2500ms, tau 600..1800cNm, ff 0..100%, timeout 1500..4000ms）"
                else -> ackStatusMessage(status, detailU32)
            }
            ACT_SET_WHEEL_TUNE_CFG -> when (status) {
                ACK_ERR_UNSUPPORTED -> WHEEL_TUNE_UNSUPPORTED_FALLBACK
                ACK_ERR_ARMED -> "底盘未完全失能或忙，请先锁定后再修改 0x1B 轮控调参"
                ACK_ERR_INVALID_ARG -> "0x1B 参数越界（gain 0..50%, dqw 50..100%, fir 50..100%, bias ±3.00°）"
                else -> ackStatusMessage(status, detailU32)
            }
            ACT_SET_HIP_ZERO_CUSTOM -> when (status) {
                ACK_ERR_ARMED -> "底盘未完全失能或忙，拒绝写入四髋零偏 [0x07]"
                ACK_ERR_INVALID_ARG -> "四髋零偏越界（须在 -12500..+12500 mrad，且浮点段全零）"
                else -> ackStatusMessage(status, detailU32)
            }
            else -> ackStatusMessage(status, detailU32)
        }
        return when (cmdId) {
            ACT_PING_SENSORS -> if (resultI16.size >= 4) {
                "当前四髋零偏 mrad [${resultI16.joinToString()}] · mask=0x${detailU32.toString(16).uppercase()}"
            } else {
                "已查询四髋零偏 [0x02]"
            }
            ACT_SET_HIP_ZERO_CUSTOM -> when {
                (reservedU32 and ZERO_MEASURED_RES_PERSISTED_OK) != 0L ->
                    "四髋零偏已写入并持久化至 Sector 7 Flash · mrad [${resultI16.joinToString()}]"
                (reservedU32 and ZERO_MEASURED_RES_PERSIST_ERR) != 0L ->
                    "四髋零偏已写入 RAM，但 Sector 7 Flash 写入失败 · mrad [${resultI16.joinToString()}]"
                else -> "四髋零偏已写入 RAM · mrad [${resultI16.joinToString()}]"
            }
            ACT_ZERO_HIPS_MEASURED -> when {
                (reservedU32 and ZERO_MEASURED_RES_PERSISTED_OK) != 0L ->
                    "垂直标定已写入 RAM 并持久化至 Sector 7 Flash · mrad ${resultI16.joinToString()}"
                (reservedU32 and ZERO_MEASURED_RES_PERSIST_ERR) != 0L ->
                    "垂直标定已写入 RAM，但 Sector 7 Flash 写入失败 · mrad ${resultI16.joinToString()}"
                else -> "垂直标定应答 OK (仅 RAM) · mrad ${resultI16.joinToString()}"
            }
            ACT_READ_HIP_DIAG -> "诊断快照已读取（通过 0x85 终端流返回）"
            ACT_CLEAR_HIP_ERROR -> if (resultI16.size >= 3 && resultI16[2] > 0) {
                val hipIdx = resultI16[0]
                val hipName = HIP_NAMES.getOrNull(hipIdx)?.substringBefore(' ') ?: "HIP#$hipIdx"
                "已排队 MIT 0xFB 清错：$hipName (ID${resultI16[1]}, FDCAN${resultI16[2]})"
            } else {
                "已排队 MIT 0xFB 单髋清错"
            }
            ACT_SET_IDLE_HIP_POLL -> if (resultI16.size >= 3 && resultI16[1] > 0) {
                "诊断轮询租约已启动：mask=0x${(resultI16[0] and 0x0F).toString(16).uppercase()}, ${resultI16[1]}ms @ ${resultI16[2]}ms"
            } else {
                "诊断轮询租约已更新"
            }
            ACT_SET_SAFE_PROFILE -> if (resultI16.size >= 4) {
                val idx = resultI16[0]
                val modeId = resultI16[1]
                val hipNm = resultI16[2] / 100f
                val wheelNm = resultI16[3] / 100f
                val startDeg = (reservedU32 and 0xFFFFL) / 100f
                val runDeg = ((reservedU32 ushr 16) and 0xFFFFL) / 100f
                val pCode = if (idx < 0) "custom" else (GroundSafeProfile.entries.getOrNull(idx)?.code ?: "p$idx")
                "当前档位 %s (mode=%d, cfg=v%d) · H%.2f/W%.2fNm · %.2f°/%.2f°".format(
                    java.util.Locale.ROOT, pCode.uppercase(), modeId, detailU32, hipNm, wheelNm, startDeg, runDeg
                )
            } else {
                "安全档位已更新 (cfg=v$detailU32)"
            }
            ACT_SET_BUZZER_CFG -> if (resultI16.size >= 4) {
                val muted = resultI16[0] != 0
                val playing = resultI16[1] != 0
                val tone = resultI16[2]
                val tier = resultI16[3]
                "蜂鸣器：${if (muted) "已静音" else "已开启"}${if (playing) " · 播放中" else ""} · tone=$tone · tier=$tier"
            } else {
                "蜂鸣器配置已更新"
            }
            ACT_SET_PRECROUCH_CFG -> if (resultI16.size >= 4) {
                val enabled = (reservedU32 and 1L) != 0L
                val rampMs = resultI16[0]
                val maxTauNm = resultI16[1] / 100f
                val ffPct = resultI16[2]
                val timeoutMs = resultI16[3]
                "Stage-0 %s (cfg=v%d) · ramp=%dms · max=%.1fNm · ff=%d%% · timeout=%dms".format(
                    java.util.Locale.ROOT,
                    if (enabled) "已启用" else "已关闭",
                    detailU32,
                    rampMs,
                    maxTauNm,
                    ffPct,
                    timeoutMs
                )
            } else {
                "Stage-0 配置已更新 (cfg=v$detailU32)"
            }
            ACT_SET_WHEEL_TUNE_CFG -> if (resultI16.size >= 4) {
                val mod = (reservedU32 and 1L) != 0L
                val gainPct = resultI16[0]
                val dqwPct = resultI16[1]
                val firPct = resultI16[2]
                val biasDeg = resultI16[3] / 100f
                "0x1B 轮控 (cfg=v%d%s) · gain=%d%% · dqw=%d%% · fir=%d%% · bias=%+.2f°".format(
                    java.util.Locale.ROOT,
                    detailU32,
                    if (mod) "·已修改" else "·默认",
                    gainPct,
                    dqwPct,
                    firPct,
                    biasDeg
                )
            } else {
                "0x1B 轮控调参已更新 (cfg=v$detailU32)"
            }
            ACT_PICO_GET_VERSION -> if (resultI16.size >= 4) {
                val hashHex = detailU32.toString(16).uppercase().padStart(8, '0')
                "Pico v${resultI16[0]}.${resultI16[1]}.${resultI16[2]} (proto=${resultI16[3]}, #$hashHex) · ${formatPicoCapabilities(reservedU32)}"
            } else {
                "已读取 Pico 版本"
            }
            ACT_SET_HIP_COMP -> if (resultI16.size >= 4) {
                val kpPct = resultI16[0]
                val ffPct = resultI16[1]
                val coulNm = resultI16[2] / 100f
                val maxNm = resultI16[3] / 100f
                "0x1F 补偿: kp=%d%% ff=%d%% coul=%.2fNm max=%.2fNm".format(
                    java.util.Locale.ROOT, kpPct, ffPct, coulNm, maxNm
                )
            } else {
                "已读取 0x1F 髋补偿"
            }
            ACT_CALIBRATE_IMU -> "BMI088 陀螺零偏静置校准完成"
            else -> ackStatusMessage(status, detailU32)
        }
    }

    fun actionLabel(cmdId: Int): String = cmdName(cmdId)

    @Suppress("DEPRECATION")
    fun cmdName(cmdId: Int): String = when (cmdId) {
        ACT_EMERGENCY_STOP -> "紧急停机"
        ACT_PING_SENSORS -> "总线零增益体检"
        ACT_CALIBRATE_IMU -> "IMU 静止水平校准"
        ACT_SET_IMU_AXIS_MAP -> "写入 IMU 轴向映射"
        ACT_ZERO_HIPS_NOMINAL -> "捕获四髋站姿零点"
        ACT_ZERO_HIPS_PRESET -> "应用预设/原始零点"
        ACT_SET_HIP_ZERO_CUSTOM -> "微调写入四髋零点"
        ACT_SET_WHEEL_MAP -> "更新双轮电调映射"
        ACT_SET_MODEL_AND_MIT -> "切换策略模型 / MIT 模式"
        ACT_SET_TORQUE_SCALE -> "更新力矩安全总增益"
        ACT_SET_TELEOP_LIMITS -> "更新遥控速度/高度限幅"
        ACT_ARM_TELEOP -> "切换遥控解锁状态"
        ACT_TIMED_RUN -> "定时平地起立运行 [0x0D]"
        ACT_RUN_BENCHMARK -> "Cortex-M7 推理基准测试"
        ACT_SET_STANDUP_MODE -> "切换起身模式 / 云台保持"
        ACT_TRIGGER_RECOVERY -> "触发 360° 倒地自扶正"
        ACT_SET_CHASSIS_MODE -> "切换底盘运动模态"
        ACT_ZERO_HIPS_FLOOR -> "平地髋关节归零"
        ACT_READ_HIP_DIAG -> "读取髋关节/CAN 诊断"
        ACT_ZERO_HIPS_MEASURED -> "实测/竖直小腿髋关节归零"
        ACT_CLEAR_HIP_ERROR -> "清除单髋电机故障 (MIT 0xFB)"
        ACT_SET_IDLE_HIP_POLL -> "设置失能髋关节轮询租约"
        ACT_PICO_RUMBLE_LED_TEST -> "手柄灯条与震动测试"
        ACT_PICO_LOCK_DS5_MAC -> "手柄蓝牙 MAC 白名单绑定"
        ACT_PICO_FORGET_BT_KEYS -> "清除 Pico 蓝牙配对密钥"
        ACT_PICO_ENTER_BOOTSEL -> "触发 Pico 2 W 进入 BOOTSEL"
        ACT_PICO_GET_KEYMAP -> "读取 Pico 当前键位配置"
        ACT_STAND_PREFLIGHT -> "P2 只读起身预检"
        ACT_SET_SAFE_PROFILE -> "切换安全档位 [0x18]"
        ACT_SET_BUZZER_CFG -> "蜂鸣器故障提示音配置 [0x19]"
        ACT_SET_PRECROUCH_CFG -> "Stage-0 自动进蹲姿配置 [0x1A]"
        ACT_SET_WHEEL_TUNE_CFG -> "轮控与抗晃在线调参 [0x1B]"
        ACT_BENCH_SWEEP -> "台架单髋扫频 [0x1E]"
        ACT_SET_HIP_COMP -> "四髋解耦补偿 [0x1F]"
        ACT_PICO_GET_VERSION -> "查询 Pico 2 W 版本 [0x25]"
        else -> "指令 0x${cmdId.toString(16).uppercase()}"
    }

    fun decodeTelemetry(raw: ByteArray, offset: Int = 0): TelemetryFrame? {
        if (raw.size - offset < SIZE_TELEMETRY_DOWN) return null
        if (raw[offset] != SOF0 || raw[offset + 1] != SOF1) return null
        if ((raw[offset + 2].toInt() and 0xFF) != MSG_TELEMETRY_DOWN) return null

        val buf = ByteBuffer.wrap(raw, offset, SIZE_TELEMETRY_DOWN).order(ByteOrder.LITTLE_ENDIAN)
        val wireCrc = buf.getShort(offset + SIZE_TELEMETRY_DOWN - 2).toInt() and 0xFFFF
        if (wireCrc != crc16Ccitt(raw, offset, SIZE_TELEMETRY_DOWN - 2)) return null

        buf.position(offset + 3)
        val seq = buf.get().toInt() and 0xFF
        val uptimeMs = buf.int.toLong() and 0xFFFFFFFFL
        val rlMode = buf.get().toInt() and 0xFF
        val rlFault = buf.get().toInt() and 0xFF
        val statusFlags = buf.get().toInt() and 0xFF
        val configFlags = buf.get().toInt() and 0xFF

        val qwRaw = buf.short / 32767f
        val qxRaw = buf.short / 32767f
        val qyRaw = buf.short / 32767f
        val qzRaw = buf.short / 32767f
        val rawNorm = sqrt(qwRaw * qwRaw + qxRaw * qxRaw + qyRaw * qyRaw + qzRaw * qzRaw)
        val qNorm = rawNorm
            .let { if (it > 1e-4f) it else 1f }
        val qw = qwRaw / qNorm
        val qx = qxRaw / qNorm
        val qy = qyRaw / qNorm
        val qz = qzRaw / qNorm

        val gyro = FloatArray(3) { buf.short * 0.001f }
        val acc = FloatArray(3) { buf.short * 0.01f }
        val qHip = FloatArray(4) { buf.short * 0.001f }
        val pHipRaw = FloatArray(4) { buf.short * 0.001f }
        val tauHip = FloatArray(4) { buf.short * 0.01f }
        val dqWheel = FloatArray(2) { buf.short * 0.01f }
        val tauWheel = FloatArray(2) { buf.short * 0.001f }

        val cmdVx = buf.short * 0.001f
        val cmdWz = buf.short * 0.001f
        val cmdDz = buf.short * 0.0001f
        val torqueScalePct = buf.get().toInt() and 0xFF
        val imuAxisCode = buf.get().toInt() and 0xFF
        val loopHz = buf.short.toInt() and 0xFFFF
        val inferLastUs = buf.short.toInt() and 0xFFFF
        val inferMaxUs = buf.short.toInt() and 0xFFFF
        val motorOnlineMask = buf.get().toInt() and 0xFF
        val maxMotorTempC = buf.get().toInt() and 0xFF
        val ds5Battery = buf.get().toInt() and 0xFF
        val linkMeta = buf.get().toInt() and 0xFF

        // ZYX Euler angles & UpInBody matching control::MahonyAhrs
        val upX = 2f * (qx * qz - qw * qy)
        val upY = 2f * (qy * qz + qw * qx)
        val upZ = 1f - 2f * (qx * qx + qy * qy)

        val sinp = (-upX).coerceIn(-1f, 1f)
        val pitchRad = asin(sinp)
        val rollRad = atan2(upY, upZ)
        val yawRad = atan2(
            2f * (qw * qz + qx * qy),
            1f - 2f * (qy * qy + qz * qz)
        )

        val leftWheelEsc = ((configFlags shr TLM_CFG_WL_ESC_SHIFT) and 0x03) + 1
        val rightWheelEsc = ((configFlags shr TLM_CFG_WR_ESC_SHIFT) and 0x03) + 1
        val leftWheelSign = if ((configFlags and TLM_CFG_WL_SIGN_NEG) != 0) -1 else 1
        val rightWheelSign = if ((configFlags and TLM_CFG_WR_SIGN_NEG) != 0) -1 else 1

        return TelemetryFrame(
            seq = seq,
            uptimeMs = uptimeMs,
            rlMode = rlMode,
            rlFault = rlFault,
            statusFlags = statusFlags,
            configFlags = configFlags,
            attitudeValid = rawNorm.isFinite() && rawNorm > 1e-4f,
            qw = qw,
            qx = qx,
            qy = qy,
            qz = qz,
            rollDeg = Math.toDegrees(rollRad.toDouble()).toFloat(),
            pitchDeg = Math.toDegrees(pitchRad.toDouble()).toFloat(),
            yawDeg = Math.toDegrees(yawRad.toDouble()).toFloat(),
            upInBody = floatArrayOf(upX, upY, upZ),
            gyroRadS = gyro,
            accMps2 = acc,
            qHipRad = qHip,
            pHipRawRad = pHipRaw,
            tauHipNm = tauHip,
            dqWheelRadS = dqWheel,
            tauWheelNm = tauWheel,
            cmdVxMps = cmdVx,
            cmdWzRadS = cmdWz,
            cmdDzM = cmdDz,
            torqueScalePct = torqueScalePct,
            imuAxisCode = imuAxisCode,
            loopHz = loopHz,
            inferLastUs = inferLastUs,
            inferMaxUs = inferMaxUs,
            motorOnlineMask = motorOnlineMask,
            maxMotorTempC = maxMotorTempC,
            ds5Battery = ds5Battery,
            linkMeta = linkMeta,
            leftWheelEscId = leftWheelEsc,
            rightWheelEscId = rightWheelEsc,
            leftWheelSign = leftWheelSign,
            rightWheelSign = rightWheelSign
        )
    }

    fun decodeAck(raw: ByteArray, offset: Int = 0): AckFrame? {
        if (raw.size - offset < SIZE_ACK_DOWN) return null
        if (raw[offset] != SOF0 || raw[offset + 1] != SOF1) return null
        if ((raw[offset + 2].toInt() and 0xFF) != MSG_ACK_DOWN) return null

        val buf = ByteBuffer.wrap(raw, offset, SIZE_ACK_DOWN).order(ByteOrder.LITTLE_ENDIAN)
        val wireCrc = buf.getShort(offset + SIZE_ACK_DOWN - 2).toInt() and 0xFFFF
        if (wireCrc != crc16Ccitt(raw, offset, SIZE_ACK_DOWN - 2)) return null

        buf.position(offset + 3)
        val seq = buf.get().toInt() and 0xFF
        val cmdId = buf.get().toInt() and 0xFF
        val status = buf.get().toInt() and 0xFF
        val results = IntArray(4) { buf.short.toInt() }
        val detail = buf.int.toLong() and 0xFFFFFFFFL
        val reserved = buf.int.toLong() and 0xFFFFFFFFL
        return AckFrame(seq = seq, cmdId = cmdId, status = status, resultI16 = results, detailU32 = detail, reservedU32 = reserved)
    }

    fun decodeBridgeStatus(raw: ByteArray, offset: Int = 0): BridgeStatusFrame? {
        if (raw.size - offset < SIZE_BRIDGE_STATUS_DOWN) return null
        if (raw[offset] != SOF0 || raw[offset + 1] != SOF1) return null
        if ((raw[offset + 2].toInt() and 0xFF) != MSG_BRIDGE_STATUS_DOWN) return null

        val buf = ByteBuffer.wrap(raw, offset, SIZE_BRIDGE_STATUS_DOWN).order(ByteOrder.LITTLE_ENDIAN)
        val wireCrc = buf.getShort(offset + SIZE_BRIDGE_STATUS_DOWN - 2).toInt() and 0xFFFF
        if (wireCrc != crc16Ccitt(raw, offset, SIZE_BRIDGE_STATUS_DOWN - 2)) return null

        buf.position(offset + 3)
        val seq = buf.get().toInt() and 0xFF
        val picoUptimeMs = buf.int.toLong() and 0xFFFFFFFFL
        val bridgeFlags = buf.get().toInt() and 0xFF
        val ds5Battery = buf.get().toInt() and 0xFF
        val macBytes = ByteArray(6)
        buf.get(macBytes)
        val allZeroMac = macBytes.all { it.toInt() == 0 }
        val macStr = if (allZeroMac) {
            "未绑定"
        } else {
            macBytes.joinToString(":") { "%02X".format(it.toInt() and 0xFF) }
        }
        val lx = (buf.short / 512f).coerceIn(-1f, 1f)
        val ly = (buf.short / 512f).coerceIn(-1f, 1f)
        val rx = (buf.short / 512f).coerceIn(-1f, 1f)
        val ry = (buf.short / 512f).coerceIn(-1f, 1f)
        val l2 = ((buf.short.toInt() and 0xFFFF) / 1023f).coerceIn(0f, 1f)
        val r2 = ((buf.short.toInt() and 0xFFFF) / 1023f).coerceIn(0f, 1f)
        val buttons = buf.short.toInt() and 0xFFFF
        val mc02RxLo = buf.short.toInt() and 0xFFFF
        val uartTxLo = buf.short.toInt() and 0xFFFF

        return BridgeStatusFrame(
            seq = seq,
            picoUptimeMs = picoUptimeMs,
            bridgeFlags = bridgeFlags,
            ds5Battery = ds5Battery,
            ds5Mac = macStr,
            lx = lx,
            ly = ly,
            rx = rx,
            ry = ry,
            l2 = l2,
            r2 = r2,
            buttons = buttons,
            mc02RxFramesLo = mc02RxLo,
            uartTxFramesLo = uartTxLo
        )
    }

    fun decodeTelemetryExt(raw: ByteArray, offset: Int = 0): TelemetryExtFrame? {
        if (raw.size - offset < SIZE_TELEMETRY_EXT_DOWN) return null
        if (raw[offset] != SOF0 || raw[offset + 1] != SOF1) return null
        if ((raw[offset + 2].toInt() and 0xFF) != MSG_TELEMETRY_EXT_DOWN) return null

        val buf = ByteBuffer.wrap(raw, offset, SIZE_TELEMETRY_EXT_DOWN).order(ByteOrder.LITTLE_ENDIAN)
        val wireCrc = buf.getShort(offset + SIZE_TELEMETRY_EXT_DOWN - 2).toInt() and 0xFFFF
        if (wireCrc != crc16Ccitt(raw, offset, SIZE_TELEMETRY_EXT_DOWN - 2)) return null

        buf.position(offset + 3)
        val seq = buf.get().toInt() and 0xFF
        val uptimeMs = buf.int.toLong() and 0xFFFFFFFFL
        val dqHipRadS = FloatArray(4) { buf.short * 0.001f }
        val qHipTargetRad = FloatArray(4) { buf.short * 0.001f }
        val hipTempC = IntArray(4) { buf.get().toInt() and 0xFF }
        val wheelTempC = IntArray(2) { buf.get().toInt() and 0xFF }
        val hipFaultState = IntArray(4) { buf.get().toInt() and 0xFF }
        val gimbalYawRad = buf.short * 0.001f
        val gimbalPitchRad = buf.short * 0.001f
        val gimbalDyawRadS = buf.short * 0.001f
        val gimbalDpitchRadS = buf.short * 0.001f
        val gimbalTauNm = FloatArray(2) { buf.short * 0.01f }
        val headImuRpyDeg = FloatArray(3) { buf.short * 0.01f }
        val rlAction = FloatArray(6) { buf.short / 16384f }
        val l0M = FloatArray(2) { buf.short * 0.001f }
        val vEstMps = buf.short * 0.001f
        val staggerMm = buf.short * 0.1f
        val batteryV = (buf.short.toInt() and 0xFFFF) * 0.001f
        val busCurrentA = buf.short * 0.01f
        val handoffDwellMs = buf.short.toInt() and 0xFFFF
        val standupMode = buf.get().toInt() and 0xFF
        val standupPhase = buf.get().toInt() and 0xFF
        val chassisMode = buf.get().toInt() and 0xFF
        val blendWeightPct = buf.get().toInt() and 0xFF
        val guardFlags = buf.get().toInt() and 0xFF
        val activeKeymapId = buf.get().toInt() and 0xFF
        val activeKeymapHash = buf.short.toInt() and 0xFFFF

        return TelemetryExtFrame(
            seq = seq,
            uptimeMs = uptimeMs,
            dqHipRadS = dqHipRadS,
            qHipTargetRad = qHipTargetRad,
            hipTempC = hipTempC,
            wheelTempC = wheelTempC,
            hipFaultState = hipFaultState,
            gimbalYawRad = gimbalYawRad,
            gimbalPitchRad = gimbalPitchRad,
            gimbalDyawRadS = gimbalDyawRadS,
            gimbalDpitchRadS = gimbalDpitchRadS,
            gimbalTauNm = gimbalTauNm,
            headImuRpyDeg = headImuRpyDeg,
            rlAction = rlAction,
            l0M = l0M,
            vEstMps = vEstMps,
            staggerMm = staggerMm,
            batteryV = batteryV,
            busCurrentA = busCurrentA,
            handoffDwellMs = handoffDwellMs,
            standupMode = standupMode,
            standupPhase = standupPhase,
            chassisMode = chassisMode,
            blendWeightPct = blendWeightPct,
            guardFlags = guardFlags,
            activeKeymapId = activeKeymapId,
            activeKeymapHash = activeKeymapHash
        )
    }

    fun decodeKeymapConfigDown(raw: ByteArray, offset: Int = 0): KeymapWirePayload? {
        if (raw.size - offset < SIZE_KEYMAP_CFG_DOWN) return null
        if (raw[offset] != SOF0 || raw[offset + 1] != SOF1) return null
        if ((raw[offset + 2].toInt() and 0xFF) != MSG_KEYMAP_CFG_DOWN) return null

        val buf = ByteBuffer.wrap(raw, offset, SIZE_KEYMAP_CFG_DOWN).order(ByteOrder.LITTLE_ENDIAN)
        val wireCrc = buf.getShort(offset + SIZE_KEYMAP_CFG_DOWN - 2).toInt() and 0xFFFF
        if (wireCrc != crc16Ccitt(raw, offset, SIZE_KEYMAP_CFG_DOWN - 2)) return null

        val seq = raw[offset + 3].toInt() and 0xFF
        val payload64 = raw.copyOfRange(offset, offset + SIZE_KEYMAP_CFG_DOWN)
        return KeymapWirePayload(seq = seq, payload64 = payload64)
    }
}

enum class StandupMode(
    val id: Int,
    val code: String,
    val label: String,
    val desc: String,
    val isFullVehicle: Boolean,
    val isLqrRoute: Boolean,
    val isLegacyDirect: Boolean = false
) {
    RL_UNIFIED_HEADLESS(0, "rl_unified_headless", "无头 RL 一体 v6.3", "Route 1：v6_headless 145D 收腿自主起身（[19..22]=[0,1,0,0]）", isFullVehicle = false, isLqrRoute = false),
    LQR_HEADLESS(1, "lqr_headless", "无头 LQR->RL", "Route 2：无头底盘 LQR+VMC 起立 -> 0.20s 融合切入 RL", isFullVehicle = false, isLqrRoute = true),
    RL_UNIFIED_FULL(2, "rl_unified_full", "整车 RL 一体 v6.3", "Route 1：v6_full 145D 整车端到端起身与五地形行走", isFullVehicle = true, isLqrRoute = false),
    LQR_TO_RL_FULL(3, "lqr_to_rl_full", "整车 LQR->RL", "Route 2：整车 LQR+VMC 起立 -> 0.20s 融合切入 v6_full", isFullVehicle = true, isLqrRoute = true),
    LEGACY_DIRECT(4, "legacy_direct", "直接软启动 (Legacy)", "旧版线性软启动模式（仅建议台架测试使用）", isFullVehicle = false, isLqrRoute = false, isLegacyDirect = true);

    companion object {
        fun fromId(id: Int): StandupMode = entries.firstOrNull { it.id == id } ?: RL_UNIFIED_HEADLESS
        fun fromFlags(fullVehicle: Boolean, lqrRoute: Boolean, legacyDirect: Boolean): StandupMode = when {
            legacyDirect -> LEGACY_DIRECT
            lqrRoute -> if (fullVehicle) LQR_TO_RL_FULL else LQR_HEADLESS
            else -> if (fullVehicle) RL_UNIFIED_FULL else RL_UNIFIED_HEADLESS
        }
    }
}

enum class StandupPhase(val id: Int, val label: String) {
    IDLE(0, "IDLE"),
    RAMP(1, "RAMP"),
    GATE_HOLD(2, "GATE HOLD"),
    BLEND(3, "BLEND"),
    RL_ACTIVE(4, "RL ACTIVE"),
    RECOVERY(5, "RECOVERY"),
    FAULT(6, "FAULT");

    companion object {
        fun fromId(id: Int): StandupPhase = entries.firstOrNull { it.id == id } ?: IDLE
    }
}

enum class ChassisMode(val id: Int, val label: String) {
    FOLLOW(0, "底盘跟随"),
    SPIN(1, "小陀螺"),
    INDEPENDENT(2, "分离独立"),
    CROUCH(3, "低姿过洞");

    companion object {
        fun fromId(id: Int): ChassisMode = entries.firstOrNull { it.id == id } ?: FOLLOW
    }
}

enum class GroundSafeProfile(
    val index: Int,
    val code: String,
    val nameTag: String,
    val shortLabel: String,
    val fullTitle: String,
    val standupMode: StandupMode,
    val torqueScalePct: Int,
    val durationMs: Int,
    val timeoutSec: Float,
    val hipCapNm: Float,
    val wheelCapNm: Float,
    val startTiltDeg: Float,
    val runTiltDeg: Float,
    val startMinUpZ: Float,
    val runMinUpZ: Float,
    val stage0Enabled: Boolean,
    val summary: String
) {
    P0_DRY6(0, "p0", "dry6", "零力干跑", "P0 零力干跑自检 (6s)", StandupMode.RL_UNIFIED_HEADLESS, 0, 6000, 2.5f, 0.0f, 0.0f, 15.0f, 30.0f, 0.966f, 0.866f, true, "0.00x 零力干跑自检（输出恒 0，Stage-0 ON）"),
    P1_PROBE6(1, "p1", "probe6", "弱力探测", "P1 弱力通信探测 (6s/无Stage-0)", StandupMode.RL_UNIFIED_HEADLESS, 35, 6000, 2.5f, 10.0f, 1.5f, 15.0f, 30.0f, 0.966f, 0.866f, false, "0.35x 弱力通信探测（无 Stage-0，严格 ≤15°）"),
    P2_STAND6_SAFE(2, "p2", "stand6_safe", "保守试站", "P2 保守低矩试站 (6s)", StandupMode.RL_UNIFIED_HEADLESS, 100, 6000, 3.0f, 12.5f, 3.0f, 20.0f, 36.9f, 0.940f, 0.800f, true, "1.00x 保守低矩试站（Stage-0 ON，20°/36.9°）"),
    P3_STAND8_STD(3, "p3", "stand8_std", "标准起身", "P3 标准平地起身 (8s)", StandupMode.RL_UNIFIED_HEADLESS, 100, 8000, 3.5f, 15.5f, 3.8f, 25.0f, 40.0f, 0.906f, 0.766f, true, "1.00x 标准平地起身（Stage-0 ON，25°/40°）"),
    P4_STAND8_FULL(4, "p4", "stand8_full", "全力主力", "P4 全力平地自主起身 (8s·主力)", StandupMode.RL_UNIFIED_HEADLESS, 100, 8000, 4.0f, 18.0f, 4.1633f, 40.0f, 50.0f, 0.766f, 0.643f, true, "1.00x 全力平地自主起身（主力，40°/50°，Run 18 8s 全稳验证）"),
    P5_LQR8_SAFE(5, "p5", "lqr8_safe", "LQR备用", "P5 LQR->RL 备用起身 (8s)", StandupMode.LQR_HEADLESS, 100, 8000, 4.0f, 15.0f, 3.5f, 40.0f, 50.0f, 0.766f, 0.643f, true, "1.00x LQR->RL 备用起身（Stage-0 ON，40°/50°）");

    val launchEntryMinUpZ: Float
        get() = if (stage0Enabled) BridgeProtocol.STAGE0_ENTRY_MIN_UP_Z else startMinUpZ

    val launchEntryMaxTiltDeg: Float
        get() = if (stage0Enabled) BridgeProtocol.STAGE0_ENTRY_MAX_TILT_DEG else startTiltDeg

    val routeShortLabel: String
        get() = if (standupMode.isLqrRoute) "LQR→RL" else "RL"

    companion object {
        fun fromIndex(idx: Int): GroundSafeProfile? = entries.firstOrNull { it.index == idx }

        fun fromCode(code: String): GroundSafeProfile? =
            entries.firstOrNull {
                it.code.equals(code.trim(), ignoreCase = true) ||
                    it.nameTag.equals(code.trim(), ignoreCase = true)
            }
    }
}

sealed interface ParsedDownlinkFrame

data class TerminalChunk(val seq: Int, val bytes: ByteArray) : ParsedDownlinkFrame

data class KeymapWirePayload(val seq: Int, val payload64: ByteArray) : ParsedDownlinkFrame

data class TelemetryExtFrame(
    val seq: Int = 0,
    val uptimeMs: Long = 0L,
    val dqHipRadS: FloatArray = FloatArray(4),
    val qHipTargetRad: FloatArray = FloatArray(4),
    val hipTempC: IntArray = IntArray(4),
    val wheelTempC: IntArray = IntArray(2),
    val hipFaultState: IntArray = IntArray(4),
    val gimbalYawRad: Float = 0f,
    val gimbalPitchRad: Float = 0f,
    val gimbalDyawRadS: Float = 0f,
    val gimbalDpitchRadS: Float = 0f,
    val gimbalTauNm: FloatArray = FloatArray(2),
    val headImuRpyDeg: FloatArray = FloatArray(3),
    val rlAction: FloatArray = FloatArray(6),
    val l0M: FloatArray = FloatArray(2),
    val vEstMps: Float = 0f,
    val staggerMm: Float = 0f,
    val batteryV: Float = 0f,
    val busCurrentA: Float = 0f,
    val handoffDwellMs: Int = 0,
    val standupMode: Int = 0,
    val standupPhase: Int = 0,
    val chassisMode: Int = 0,
    val blendWeightPct: Int = 0,
    val guardFlags: Int = 0,
    val activeKeymapId: Int = 0,
    val activeKeymapHash: Int = 0
) : ParsedDownlinkFrame {
    val isPitchGateOk: Boolean get() = (guardFlags and BridgeProtocol.GUARD_PITCH_OK) != 0
    val isRollGateOk: Boolean get() = (guardFlags and BridgeProtocol.GUARD_ROLL_OK) != 0
    val isGyroGateOk: Boolean get() = (guardFlags and BridgeProtocol.GUARD_GYRO_OK) != 0
    val isVelGateOk: Boolean get() = (guardFlags and BridgeProtocol.GUARD_V_EST_OK) != 0
    val isHipNomGateOk: Boolean get() = (guardFlags and BridgeProtocol.GUARD_HIP_NOM_OK) != 0
    val isStaggerGateOk: Boolean get() = (guardFlags and BridgeProtocol.GUARD_STAGGER_OK) != 0
    val isHipDiffGuardTripped: Boolean get() = (guardFlags and BridgeProtocol.GUARD_HIP_DIFF_TRIPPED) != 0
    val isGimbalHoldActive: Boolean get() = (guardFlags and BridgeProtocol.GUARD_GIMBAL_HOLD_ACTIVE) != 0
}

data class TelemetryFrame(
    val attitudeValid: Boolean = false,
    val seq: Int = 0,
    val uptimeMs: Long = 0L,
    val rlMode: Int = 0,
    val rlFault: Int = 0,
    val statusFlags: Int = 0,
    val configFlags: Int = 0,
    val qw: Float = 1f,
    val qx: Float = 0f,
    val qy: Float = 0f,
    val qz: Float = 0f,
    val rollDeg: Float = 0f,
    val pitchDeg: Float = 0f,
    val yawDeg: Float = 0f,
    val upInBody: FloatArray = floatArrayOf(0f, 0f, 1f),
    val gyroRadS: FloatArray = FloatArray(3),
    val accMps2: FloatArray = floatArrayOf(0f, 0f, 9.81f),
    val qHipRad: FloatArray = BridgeProtocol.NOMINAL_HIPS_RAD.copyOf(),
    val pHipRawRad: FloatArray = FloatArray(4),
    val tauHipNm: FloatArray = FloatArray(4),
    val dqWheelRadS: FloatArray = FloatArray(2),
    val tauWheelNm: FloatArray = FloatArray(2),
    val cmdVxMps: Float = 0f,
    val cmdWzRadS: Float = 0f,
    val cmdDzM: Float = 0f,
    val torqueScalePct: Int = 100,
    val imuAxisCode: Int = 0,
    val loopHz: Int = 0,
    val inferLastUs: Int = 0,
    val inferMaxUs: Int = 0,
    val motorOnlineMask: Int = 0,
    val maxMotorTempC: Int = 0,
    val ds5Battery: Int = 0,
    val linkMeta: Int = 0,
    val leftWheelEscId: Int = 2,
    val rightWheelEscId: Int = 4,
    val leftWheelSign: Int = 1,
    val rightWheelSign: Int = -1
) : ParsedDownlinkFrame {
    val isArmed: Boolean get() = (statusFlags and BridgeProtocol.TLM_STATUS_ARMED) != 0
    val isHwEnabled: Boolean get() = (statusFlags and BridgeProtocol.TLM_STATUS_HW_ENABLED) != 0
    val isImuOnline: Boolean get() = (statusFlags and BridgeProtocol.TLM_STATUS_IMU_ONLINE) != 0
    val areHipsOnline: Boolean get() = (statusFlags and BridgeProtocol.TLM_STATUS_HIPS_ONLINE) != 0
    val areWheelsOnline: Boolean get() = (statusFlags and BridgeProtocol.TLM_STATUS_WHEELS_ONLINE) != 0
    val isDs5Online: Boolean get() = (statusFlags and BridgeProtocol.TLM_STATUS_DS5_ONLINE) != 0
    val isDs5Deadman: Boolean get() = (statusFlags and BridgeProtocol.TLM_STATUS_DS5_DEADMAN) != 0
    val isFullModel: Boolean get() = (statusFlags and BridgeProtocol.TLM_STATUS_FULL_MODEL) != 0
    val isPureTorqueMit: Boolean get() = (configFlags and BridgeProtocol.TLM_CFG_PURE_TORQUE) != 0

    fun isHipMotorOnline(index: Int): Boolean =
        index in 0..3 && (motorOnlineMask and (1 shl index)) != 0

    fun isWheelMotorOnline(index: Int): Boolean =
        index in 0..1 && (motorOnlineMask and (1 shl (4 + index))) != 0

    val accNormMps2: Float
        get() = hypot(hypot(accMps2[0].toDouble(), accMps2[1].toDouble()), accMps2[2].toDouble()).toFloat()
}

data class AckFrame(
    val seq: Int,
    val cmdId: Int,
    val status: Int,
    val resultI16: IntArray,
    val detailU32: Long,
    val reservedU32: Long = 0L
) : ParsedDownlinkFrame {
    val isOk: Boolean get() = status == BridgeProtocol.ACK_OK

    // Floor diagnostics are a bitmap, even where bits overlap the 0x0C / 0x0D subcodes.
    val statusMessage: String
        get() = BridgeProtocol.formatCommandAckMessage(cmdId, status, resultI16, detailU32, reservedU32)
}

data class BridgeStatusFrame(
    val seq: Int = 0,
    val picoUptimeMs: Long = 0L,
    val bridgeFlags: Int = 0,
    val ds5Battery: Int = 0,
    val ds5Mac: String = "未绑定",
    val lx: Float = 0f,
    val ly: Float = 0f,
    val rx: Float = 0f,
    val ry: Float = 0f,
    val l2: Float = 0f,
    val r2: Float = 0f,
    val buttons: Int = 0,
    val mc02RxFramesLo: Int = 0,
    val uartTxFramesLo: Int = 0
) : ParsedDownlinkFrame {
    val isBtConnected: Boolean get() = (bridgeFlags and BridgeProtocol.BRIDGE_FLAG_BT_CONNECTED) != 0
    val isDeadmanPressed: Boolean get() = (bridgeFlags and BridgeProtocol.BRIDGE_FLAG_DEADMAN_L1) != 0
    val isMc02Alive: Boolean get() = (bridgeFlags and BridgeProtocol.BRIDGE_FLAG_MC02_ALIVE) != 0
    val isMacLocked: Boolean get() = (bridgeFlags and BridgeProtocol.BRIDGE_FLAG_MAC_LOCKED) != 0
    val isBleConnected: Boolean get() = (bridgeFlags and BridgeProtocol.BRIDGE_FLAG_BLE_CONNECTED) != 0
    val isWifiApUp: Boolean get() = (bridgeFlags and BridgeProtocol.BRIDGE_FLAG_WIFI_AP_UP) != 0
    val batteryPercent: Int get() = ((ds5Battery.coerceIn(0, 255) * 100f) / 255f).roundToInt()
}

/**
 * Sliding-window stream frame parser handling UDP datagrams and chunked BLE notifications (MTU 23..247).
 */
class StreamFrameParser {
    private val buf = ByteArray(BridgeProtocol.MAX_FRAME_SIZE)
    private var len = 0
    var validFrames: Long = 0L
        private set
    var crcErrors: Long = 0L
        private set

    fun reset() {
        len = 0
    }

    fun feed(data: ByteArray, offset: Int = 0, count: Int = data.size - offset): List<ParsedDownlinkFrame> {
        val out = ArrayList<ParsedDownlinkFrame>(2)
        for (i in 0 until count) {
            feedByte(data[offset + i], out)
        }
        return out
    }

    private fun shiftLeft(shift: Int) {
        if (shift >= len) {
            len = 0
            return
        }
        val rem = len - shift
        System.arraycopy(buf, shift, buf, 0, rem)
        len = rem
    }

    private fun resyncFrom(start: Int) {
        for (pos in start until len) {
            if (buf[pos] != BridgeProtocol.SOF0) continue
            if (pos + 1 < len && buf[pos + 1] != BridgeProtocol.SOF1) continue
            shiftLeft(pos)
            return
        }
        len = 0
    }

    private fun feedByte(byte: Byte, out: MutableList<ParsedDownlinkFrame>) {
        if (len == 0) {
            if (byte == BridgeProtocol.SOF0) buf[len++] = byte
            return
        }
        if (len == 1) {
            if (byte == BridgeProtocol.SOF1) {
                buf[len++] = byte
            } else if (byte == BridgeProtocol.SOF0) {
                buf[0] = BridgeProtocol.SOF0
                len = 1
            } else {
                len = 0
            }
            return
        }

        if (len < buf.size) {
            buf[len++] = byte
        } else {
            crcErrors++
            resyncFrom(1)
        }

        while (len >= 3) {
            val msgType = buf[2].toInt() and 0xFF
            val expected = BridgeProtocol.expectedFrameSize(msgType)
            val isDownlink = msgType == BridgeProtocol.MSG_TELEMETRY_DOWN ||
                msgType == BridgeProtocol.MSG_ACK_DOWN ||
                msgType == BridgeProtocol.MSG_BRIDGE_STATUS_DOWN ||
                msgType == BridgeProtocol.MSG_CLI_RX_DOWN ||
                msgType == BridgeProtocol.MSG_TELEMETRY_EXT_DOWN ||
                msgType == BridgeProtocol.MSG_KEYMAP_CFG_DOWN
            if (!isDownlink || expected <= 0 || expected > buf.size) {
                crcErrors++
                resyncFrom(1)
                continue
            }
            if (len < expected) return

            val frame: ParsedDownlinkFrame? = when (msgType) {
                BridgeProtocol.MSG_TELEMETRY_DOWN -> BridgeProtocol.decodeTelemetry(buf, 0)
                BridgeProtocol.MSG_ACK_DOWN -> BridgeProtocol.decodeAck(buf, 0)
                BridgeProtocol.MSG_BRIDGE_STATUS_DOWN -> BridgeProtocol.decodeBridgeStatus(buf, 0)
                BridgeProtocol.MSG_CLI_RX_DOWN -> {
                    val n = buf[4].toInt() and 255
                    val crc = (buf[62].toInt() and 255) or ((buf[63].toInt() and 255) shl 8)
                    if (n > 57 || crc != BridgeProtocol.crc16Ccitt(buf, 0, 62)) null
                    else TerminalChunk(buf[3].toInt() and 255, buf.copyOfRange(5, 5 + n))
                }
                BridgeProtocol.MSG_TELEMETRY_EXT_DOWN -> BridgeProtocol.decodeTelemetryExt(buf, 0)
                BridgeProtocol.MSG_KEYMAP_CFG_DOWN -> BridgeProtocol.decodeKeymapConfigDown(buf, 0)
                else -> null
            }
            if (frame == null) {
                crcErrors++
                resyncFrom(1)
                continue
            }

            validFrames++
            out.add(frame)
            shiftLeft(expected)
            if (len > 0 && buf[0] != BridgeProtocol.SOF0) {
                resyncFrom(0)
            } else if (len >= 2 && buf[1] != BridgeProtocol.SOF1) {
                resyncFrom(1)
            }
        }
    }
}
