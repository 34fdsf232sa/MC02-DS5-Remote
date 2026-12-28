#ifndef DS5_REMOTE_PROTOCOL_H_
#define DS5_REMOTE_PROTOCOL_H_

// Pico W / Pico 2 W (C11)、DM-MC02 (C++20) 与 Android 配套调试/校准应用共用的二进制线缆与无线协议。
// 默认串口配置：921600 bps, 8N1, 上行控制 100 Hz (10 ms/帧), 下行遥测 50 Hz (20 ms/帧)。
// 默认 Wi-Fi UDP 端口：14550；默认 BLE GATT 服务：Nordic UART Service (6E400001-...)。

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

enum {
  DS5_REMOTE_SOF0 = 0xA5,
  DS5_REMOTE_SOF1 = 0x5A,
  DS5_REMOTE_BAUDRATE = 921600,
  DS5_REMOTE_TIMEOUT_MS = 80,
  DS5_BRIDGE_UDP_PORT = 14550,
  DS5_MAX_FRAME_SIZE = 128,
};

// 消息类型定义
enum {
  DS5_MSG_CMD_UP = 0x01,             // Pico -> MC02 手柄控制帧 (22 B, 100 Hz)
  DS5_MSG_APP_CMD_UP = 0x02,         // Android -> Pico -> MC02 校准/参数/控制指令帧 (28 B, 按需)
  DS5_MSG_APP_HELLO = 0x03,          // Android -> Pico UDP 发现与订阅心跳帧 (8 B, 2 Hz)
  DS5_MSG_KEYMAP_CFG_UP = 0x04,      // Android -> Pico 动态键位配置下发帧 (64 B, Pico 本地消费，绝不转发 MC02)
  DS5_MSG_CLI_TX_UP = 0x05,          // App/PC -> Pico -> MC02 无线双向 CLI 上行帧 (64 B, 镜像 0x85)
  // 0x06..0x07 预留：未来高频云台/发射控制上行帧 (Yaw=DM4310, 步兵/哨兵Pitch=HT4438, 重装Pitch=HT5036)
  DS5_MSG_FEEDBACK_DOWN = 0x81,      // MC02 -> Pico 手柄灯条/震动回传帧 (12 B, 50 Hz)
  DS5_MSG_TELEMETRY_DOWN = 0x82,     // MC02 -> Pico -> Android 实时姿态与 RL 状态遥测帧 (84 B, 50 Hz)
  DS5_MSG_ACK_DOWN = 0x83,           // MC02/Pico -> Android 指令执行应答与校准结果帧 (24 B)
  DS5_MSG_BRIDGE_STATUS_DOWN = 0x84, // Pico -> Android 桥接器与手柄链路心跳帧 (36 B, 5 Hz)
  DS5_MSG_CLI_RX_DOWN = 0x85,        // MC02 -> Pico -> Android 只读终端日志流帧 (64 B)
  DS5_MSG_TELEMETRY_EXT_DOWN = 0x86, // MC02 -> Pico -> Android 全传感器与 RL 扩展遥测帧 (96 B, 50 Hz)
  DS5_MSG_KEYMAP_CFG_DOWN = 0x87     // Pico -> Android 当前激活键位配置回传帧 (64 B)
  // 0x88 预留：未来扩展云台/发射/裁判系统遥测帧
  // 0x89 预留：未来 Pico 链路/Wi-Fi/SWD 诊断遥测帧
};

// 0x01 flags 位定义
enum {
  DS5_FLAG_BT_CONNECTED = (1u << 0),  // DS5 蓝牙在线
  DS5_FLAG_DEADMAN_EN = (1u << 1),    // 使能键 (L1) 按下
};

// DS5 buttons 位定义（统一按 PS5 DualSense 物理键位命名）
enum {
  DS5_BTN_CROSS = (1u << 0),     // × (South)
  DS5_BTN_CIRCLE = (1u << 1),    // ○ (East)
  DS5_BTN_SQUARE = (1u << 2),    // □ (West)
  DS5_BTN_TRIANGLE = (1u << 3),  // △ (North)
  DS5_BTN_L1 = (1u << 4),
  DS5_BTN_R1 = (1u << 5),
  DS5_BTN_L2_DIG = (1u << 6),
  DS5_BTN_R2_DIG = (1u << 7),
  DS5_BTN_L3 = (1u << 8),
  DS5_BTN_R3 = (1u << 9),
  DS5_BTN_UP = (1u << 10),
  DS5_BTN_DOWN = (1u << 11),
  DS5_BTN_LEFT = (1u << 12),
  DS5_BTN_RIGHT = (1u << 13),
  DS5_BTN_CREATE = (1u << 14),
  DS5_BTN_OPTIONS = (1u << 15),
};

// 0x02 App 校准与控制命令 ID (0x02..0x08 为已弃用的保留 ID，编号保持不变以维持线缆兼容性)
enum {
  DS5_ACT_EMERGENCY_STOP = 0x01,       // 紧急停机并解锁归零（任意状态下立即生效）
  DS5_ACT_PING_SENSORS = 0x02,         // [DEPRECATED / RESERVED] 旧版零增益轮询四路小米关节编码器
  DS5_ACT_CALIBRATE_IMU = 0x03,        // 静止采样校准 BMI088 陀螺零偏并初始化重力水平面（MC02 fd6bf504 已启用）
  DS5_ACT_SET_IMU_AXIS_MAP = 0x04,     // [DEPRECATED / RESERVED] 旧版更新 IMU 轴映射
  DS5_ACT_ZERO_HIPS_NOMINAL = 0x05,    // [DEPRECATED / RESERVED] 旧版捕获四髋名义零点偏移
  DS5_ACT_ZERO_HIPS_PRESET = 0x06,     // [DEPRECATED / RESERVED] 旧版恢复预设/原始零点
  DS5_ACT_SET_HIP_ZERO_CUSTOM = 0x07,  // [DEPRECATED / RESERVED] 旧版自定义四髋零点偏移
  DS5_ACT_SET_WHEEL_MAP = 0x08,        // [DEPRECATED / RESERVED] 旧版更新双轮电调映射
  DS5_ACT_SET_MODEL_AND_MIT = 0x09,    // arg_u8: bit0=model(0:headless,1:full), bit1=mit(0:imp,1:tau), bit2=route(0:RL_UNIFIED,1:LQR_TO_RL), bit3=legacy_direct
  DS5_ACT_SET_TORQUE_SCALE = 0x0A,     // arg_f32[0] = 安全力矩总增益 [0.0, 1.0]
  DS5_ACT_SET_TELEOP_LIMITS = 0x0B,    // arg_f32[0..2] = [max_vx(m/s), max_wz(rad/s), max_dz(m)]
  DS5_ACT_ARM_TELEOP = 0x0C,           // arg_u8: 1=解锁交由 DS5 L1 死区控制, 0=上锁停机
  DS5_ACT_TIMED_RUN = 0x0D,            // arg_i16[0]=时长ms(500..15000), arg_f32=[vx, wz, dz]
  DS5_ACT_RUN_BENCHMARK = 0x0E,        // arg_i16[0]=迭代次数(10..500)，返回 [min_us, avg_us, max_us, 0]
  DS5_ACT_SET_STANDUP_MODE = 0x0F,     // arg_u8 = 0..4 (control::StandupMode), arg_i16[0]=gimbal_hold_en(扩展预留)
  DS5_ACT_TRIGGER_RECOVERY = 0x10,     // [RESERVED / FUTURE] arg_u8: 1=触发 360 自扶正, 0=取消（rl-v6.3 MCU 暂未实现）
  DS5_ACT_SET_CHASSIS_MODE = 0x11,     // [RESERVED / FUTURE] arg_u8: 0=Follow, 1=Spin, 2=Independent, 3=Crouch（rl-v6.3 MCU 暂未实现）
  DS5_ACT_ZERO_HIPS_FLOOR = 0x12,      // arg_u8 = ZERO_FLOOR_OP_*，arg_i16 / arg_f32 全零
  DS5_ACT_READ_HIP_DIAG = 0x13,        // 0..3 hips, 4..7 raw, 8..34 CAN, 35..38 heartbeat, 39..56 clear-TX/errors/queues, 57..60 SETUP count/time/raw-count；其余参数全零
  DS5_ACT_ZERO_HIPS_MEASURED = 0x14,   // arg_u8: 0/1 实测预览/应用 [Lx,Lz,Rx,Rz]mm; 2/3 竖直小腿预览/应用 (i16 全零), f32 全零；仅 RAM 偏移
  DS5_ACT_CLEAR_HIP_ERROR = 0x15,      // arg_u8: LF/LR/RF/RR 索引 0..3（仅失能态）；排队标准 MIT 0xFB 清错，其余参数全零
  DS5_ACT_SET_IDLE_HIP_POLL = 0x16,    // 失能态诊断轮询租约：arg_u8=mask(0..15), i16[0]=duration(1..30000ms), i16[1]=interval(8..1000ms), 其余全零；到期/停机恢复默认

  // Read-only P2 preflight V1. arg_u8=1, i16[0..1]=nonce low/high signed bit patterns.
  // Nonzero nonce; i16[2..3] and all f32 bytes zero. No drive/config side effects.
  // ACK: result[0]=RlFault, result[1]=0x5102, result[2..3]=config_version low/high,
  // detail=nonce, reserved=0. Only status=0/fault=0 is a successful snapshot.
  // Snapshot expires 500 ms after request dispatch; actual start checks remain independent.
  DS5_ACT_STAND_PREFLIGHT = 0x17,

  // 0x18: 安全档位切换 (p0..p5)。避开旧版 App 已占用的 0x10 (ACT_TRIGGER_RECOVERY)。
  // Request: arg_u8=0..5; bytes[6..25] (arg_i16[0..3] 与 arg_f32[0..2]) 必须全 0x00（拒绝 NaN / -0.0f）。
  // Gate: IsBusyForConfigMutationLocked() 为真返回 DS5_ACK_ERR_ARMED；校验 stop_gen_，递增 config_version_。
  // ACK: result_i16=[active_profile_idx, standup_mode, hip_cap_cNm, wheel_cap_cNm] (原始档位上限，不预乘 torque_scale),
  //      detail_u32=config_version_, reserved_u32=(uint16_t)start_tilt_cdeg | ((uint32_t)(uint16_t)run_tilt_cdeg << 16)。
  DS5_ACT_SET_SAFE_PROFILE = 0x18,

  // 0x19: 车端 TIM12_CH2 蜂鸣器故障提示音配置。0x1A..0x1D 预留给底盘。
  // Request: arg_u8=0 query / 1 unmute / 2 mute+stop / 3 disarmed test tone_id (arg_i16[0]=0..15; 其余字节全 0)。
  // ACK: result_i16=[muted(0/1), playing(0/1), last_tone_id, tier(1=NPWM,2=ADPCM)], detail=0, reserved=0。
  DS5_ACT_SET_BUZZER_CFG = 0x19,

  // 0x1E: Bench-only (MC02_BENCH_MODE=ON) single-hip sweep.
  DS5_ACT_BENCH_HIP_SWEEP = 0x1E,

  // 0x1F: Per-hip compensation query/setter (disarmed-only writes; MC02 fd6bf504).
  // Request: arg_u8=hip(0..3), arg_i16=[kp_scale_pct(50..300), ff_scale_pct(50..300), coulomb_cNm(0..600), max_tau_cNm(0..2800)], f32=0; query if all i16==0.
  // ACK: result_i16=[kp_scale_pct, ff_scale_pct, coulomb_cNm, max_tau_cNm], detail_u32=config_version, reserved_u32=hip_index.
  DS5_ACT_SET_HIP_COMP = 0x1F,

  // Pico 2 W 本地处理的桥接管理命令 (0x20..0x2F)
  DS5_ACT_PICO_RUMBLE_LED_TEST = 0x20, // arg_i16 = [r, g, b, rumble]，测试当前配对手柄灯条与震动
  DS5_ACT_PICO_LOCK_DS5_MAC = 0x21,    // arg_u8: 1=绑定当前已连接 DS5 MAC 白名单, 0=解除白名单绑定
  DS5_ACT_PICO_FORGET_BT_KEYS = 0x22,  // 清除 Pico 保存的蓝牙配对密钥并重新扫描
  DS5_ACT_PICO_ENTER_BOOTSEL = 0x23,   // arg_u8 == 0xB0: 远程触发 Pico 2 W 复位进入 BOOTSEL
  DS5_ACT_PICO_GET_KEYMAP = 0x24,      // 立即回传当前激活键位配置 (0x87 + 0x83 ACK)
  // 0x25: 查询 Pico 2 W 固件版本与能力位图。0x26..0x2F 预留给 Pico Wi-Fi / SWD / OTA。
  // ACK: result_i16=[major, minor, patch, proto_ver], detail_u32=git_short_hash_u32, reserved_u32=DS5_PICO_CAP_*。
  DS5_ACT_PICO_GET_VERSION = 0x25
  // 0x30..0x3F 预留：未来云台/发射标定、模态与台架配置 (Yaw=DM4310, 步兵/哨兵Pitch=HT4438, 重装Pitch=HT5036)
};

// 0x19 蜂鸣器操作码
enum {
  DS5_BUZZER_OP_QUERY = 0,
  DS5_BUZZER_OP_UNMUTE = 1,
  DS5_BUZZER_OP_MUTE = 2,
  DS5_BUZZER_OP_TEST = 3,
};

// 0x25 Pico 能力位图 (reserved_u32)
enum {
  DS5_PICO_CAP_CLI_0X05 = (1u << 0),
  DS5_PICO_CAP_PROFILE_0X18 = (1u << 1),
  DS5_PICO_CAP_SWD_STAGE = (1u << 2),
  DS5_PICO_CAP_SELF_OTA = (1u << 3),
};

// 0x12 平地髋关节归零。ACK result_i16 为 LF/LR/RF/RR 偏移 (mrad)，detail_u32 为诊断位图。
enum {
  ZERO_FLOOR_OP_CHECK = 0,
  ZERO_FLOOR_OP_COMMIT = 1,
  ZERO_FLOOR_OP_SHOW = 2
};

// 0x14 实测/竖直小腿髋关节归零 ACK detail_u32 / reserved_u32 位定义
enum {
  DS5_ZERO_MEASURED_NOT_STAT_HIP_MOVING = (1u << 0),
  DS5_ZERO_MEASURED_NOT_STAT_SAMPLE_SKEW = (1u << 1),
  DS5_ZERO_MEASURED_NOT_STAT_GYRO_MOVING = (1u << 2),
  DS5_ZERO_MEASURED_NOT_STAT_IMU_TILT_Z = (1u << 3),
  DS5_ZERO_MEASURED_NOT_STAT_IMU_TILT_XY = (1u << 4),
  DS5_ZERO_MEASURED_OFFLINE_IMU = (1u << 4),
  DS5_ZERO_MEASURED_RES_PERSISTED_OK = (1u << 0),
  DS5_ZERO_MEASURED_RES_PERSIST_ERR = (1u << 1),
};

// 0x83 ACK 状态码
enum {
  DS5_ACK_OK = 0x00,
  DS5_ACK_ERR_ARMED = 0x01,           // 底盘处于解锁运行态，拒绝执行校准或拓扑修改
  DS5_ACK_ERR_SENSOR_OFFLINE = 0x02,  // 关键传感器或电机离线，拒绝执行
  DS5_ACK_ERR_INVALID_ARG = 0x03,     // 参数越界或非法
  DS5_ACK_ERR_NOT_STATIONARY = 0x04,  // 校准期间检测到机体晃动
  DS5_ACK_ERR_UNSUPPORTED = 0x05      // 未知命令或执行失败
};

// 0x82 status_flags 位定义
enum {
  DS5_TLM_STATUS_ARMED = (1u << 0),
  DS5_TLM_STATUS_HW_ENABLED = (1u << 1),
  DS5_TLM_STATUS_IMU_ONLINE = (1u << 2),
  DS5_TLM_STATUS_HIPS_ONLINE = (1u << 3),
  DS5_TLM_STATUS_WHEELS_ONLINE = (1u << 4),
  DS5_TLM_STATUS_DS5_ONLINE = (1u << 5),
  DS5_TLM_STATUS_DS5_DEADMAN = (1u << 6),
  DS5_TLM_STATUS_FULL_MODEL = (1u << 7)  // 0: chassis_actor(125D), 1: full_actor(145D)
};

// 0x82 config_flags 位定义
enum {
  DS5_TLM_CFG_PURE_TORQUE = (1u << 0),      // 0: Impedance(20kHz), 1: Pure Torque
  DS5_TLM_CFG_WL_ESC_SHIFT = 1,             // bits 1..2: 左轮 ESC ID - 1 (0..3 -> 1..4)
  DS5_TLM_CFG_WR_ESC_SHIFT = 3,             // bits 3..4: 右轮 ESC ID - 1 (0..3 -> 1..4)
  DS5_TLM_CFG_WL_SIGN_NEG = (1u << 5),      // 1 表示左轮极性为 -1
  DS5_TLM_CFG_WR_SIGN_NEG = (1u << 6),      // 1 表示右轮极性为 -1
  DS5_TLM_CFG_PICO_BT_ONLINE = (1u << 7)    // Pico 侧补充：DS5 经典蓝牙在线
};

// 0x82 motor_online_mask 位定义
enum {
  DS5_MOTOR_MASK_HIP_LF = (1u << 0),
  DS5_MOTOR_MASK_HIP_LR = (1u << 1),
  DS5_MOTOR_MASK_HIP_RF = (1u << 2),
  DS5_MOTOR_MASK_HIP_RR = (1u << 3),
  DS5_MOTOR_MASK_WHEEL_L = (1u << 4),
  DS5_MOTOR_MASK_WHEEL_R = (1u << 5),
};

// 0x84 bridge_flags 位定义
enum {
  DS5_BRIDGE_FLAG_BT_CONNECTED = (1u << 0),
  DS5_BRIDGE_FLAG_DEADMAN_L1 = (1u << 1),
  DS5_BRIDGE_FLAG_MC02_ALIVE = (1u << 2),
  DS5_BRIDGE_FLAG_MAC_LOCKED = (1u << 3),
  DS5_BRIDGE_FLAG_BLE_CONNECTED = (1u << 4),
  DS5_BRIDGE_FLAG_WIFI_AP_UP = (1u << 5),
};

// 动态键位映射源轴编码 (ds5_axis_bind_t.source)
enum {
  DS5_SRC_NONE = 0,
  DS5_SRC_LX = 1,
  DS5_SRC_LY = 2,
  DS5_SRC_RX = 3,
  DS5_SRC_RY = 4,
  DS5_SRC_L2 = 5,
  DS5_SRC_R2 = 6,
  DS5_SRC_R2_MINUS_L2 = 7,
  DS5_SRC_DPAD_Y = 8,
  DS5_SRC_DPAD_X = 9,
  DS5_SRC_R1_MINUS_L1 = 10,
};

// 动态键位预设 ID (ds5_keymap_frame_t.preset_id)
enum {
  DS5_KEYMAP_PRESET_MC02_DEFAULT = 0,
  DS5_KEYMAP_PRESET_YUELU_RM = 1,
  DS5_KEYMAP_PRESET_SCUT_FPS = 2,
  DS5_KEYMAP_PRESET_SJTU_COMP = 3,
  DS5_KEYMAP_PRESET_HKUST_WL = 4,
  DS5_KEYMAP_PRESET_CUSTOM = 255,
};

// 动态键位 profile_flags 位定义
enum {
  DS5_KEYMAP_FLAG_PERSIST_FLASH = (1u << 0),
  DS5_KEYMAP_FLAG_DEADMAN_LATCH = (1u << 1),
};

// 动态键位控制轴槽位索引 (ds5_keymap_frame_t.axes[6])
enum {
  DS5_KEYMAP_AXIS_VX = 0,
  DS5_KEYMAP_AXIS_WZ = 1,
  DS5_KEYMAP_AXIS_DZ = 2,
  DS5_KEYMAP_AXIS_GIMBAL_YAW = 3,
  DS5_KEYMAP_AXIS_GIMBAL_PITCH = 4,
  DS5_KEYMAP_AXIS_AUX_ROLL = 5,
  DS5_KEYMAP_AXIS_COUNT = 6,
};

// 动态键位动作掩码槽位索引 (ds5_keymap_frame_t.action_masks[12])
enum {
  DS5_KEYMAP_ACT_DEADMAN_ENABLE = 0,
  DS5_KEYMAP_ACT_ESTOP_CUT = 1,
  DS5_KEYMAP_ACT_STANDUP_TRIGGER = 2,
  DS5_KEYMAP_ACT_CROUCH_TOGGLE = 3,
  DS5_KEYMAP_ACT_SPIN_TOGGLE = 4,
  DS5_KEYMAP_ACT_CHASSIS_MODE_CYCLE = 5,
  DS5_KEYMAP_ACT_JUMP_TRIGGER = 6,
  DS5_KEYMAP_ACT_RECOVERY_360 = 7,
  DS5_KEYMAP_ACT_BOOST_SPRINT = 8,
  DS5_KEYMAP_ACT_GIMBAL_RECENTER = 9,
  DS5_KEYMAP_ACT_HEIGHT_PRESET_CYCLE = 10,
  DS5_KEYMAP_ACT_RECORD_MARKER = 11,
  DS5_KEYMAP_ACT_COUNT = 12,
};

// 站起模式 / 阶段 / 底盘模式 / 守卫状态枚举 (0x0F 对齐 control::StandupMode 0..4)
enum {
  DS5_STANDUP_MODE_RL_UNIFIED_HEADLESS = 0,
  DS5_STANDUP_MODE_LQR_HEADLESS = 1,
  DS5_STANDUP_MODE_RL_UNIFIED_FULL = 2,
  DS5_STANDUP_MODE_LQR_TO_RL_FULL = 3,
  DS5_STANDUP_MODE_LEGACY_DIRECT = 4,
};

enum {
  DS5_STANDUP_PHASE_IDLE = 0,
  DS5_STANDUP_PHASE_RAMP = 1,
  DS5_STANDUP_PHASE_GATE_HOLD = 2,
  DS5_STANDUP_PHASE_BLEND = 3,
  DS5_STANDUP_PHASE_RL_ACTIVE = 4,
  DS5_STANDUP_PHASE_RECOVERY = 5,
  DS5_STANDUP_PHASE_FAULT = 6,
};

enum {
  DS5_CHASSIS_MODE_FOLLOW = 0,
  DS5_CHASSIS_MODE_SPIN = 1,
  DS5_CHASSIS_MODE_INDEPENDENT = 2,
  DS5_CHASSIS_MODE_CROUCH = 3,
};

enum {
  DS5_GUARD_PITCH_OK = (1u << 0),
  DS5_GUARD_ROLL_OK = (1u << 1),
  DS5_GUARD_GYRO_OK = (1u << 2),
  DS5_GUARD_V_EST_OK = (1u << 3),
  DS5_GUARD_HIP_NOM_OK = (1u << 4),
  DS5_GUARD_STAGGER_OK = (1u << 5),
  DS5_GUARD_HIP_DIFF_TRIPPED = (1u << 6),
  DS5_GUARD_GIMBAL_HOLD_ACTIVE = (1u << 7),
};

#pragma pack(push, 1)

// 0x01: Pico -> MC02 上行手柄控制帧（总长 22 字节，小端）
typedef struct {
  uint8_t sof0;       // 0xA5
  uint8_t sof1;       // 0x5A
  uint8_t msg_type;   // DS5_MSG_CMD_UP (0x01)
  uint8_t seq;        // 递增序号
  int16_t lx;         // 左摇杆 X [-512, 512]
  int16_t ly;         // 左摇杆 Y [-512, 512]（推前为正）
  int16_t rx;         // 右摇杆 X [-512, 512]
  int16_t ry;         // 右摇杆 Y [-512, 512]（推前为正）
  uint16_t l2;        // 左扳机   [0, 1023]
  uint16_t r2;        // 右扳机   [0, 1023]
  uint16_t buttons;   // DS5_BTN_* 位掩码
  uint8_t flags;      // DS5_FLAG_* 位掩码
  uint8_t battery;    // 0..255
  uint16_t crc16;     // CRC-16/CCITT-FALSE (覆盖前 20 字节)
} ds5_cmd_frame_t;

// 0x02: Android -> Pico -> MC02 校准/参数/控制指令帧（总长 28 字节，小端）
typedef struct {
  uint8_t sof0;       // 0xA5
  uint8_t sof1;       // 0x5A
  uint8_t msg_type;   // DS5_MSG_APP_CMD_UP (0x02)
  uint8_t seq;        // 请求序号（ACK 原样回显）
  uint8_t cmd_id;     // DS5_ACT_*
  uint8_t arg_u8;     // 8 位参数
  int16_t arg_i16[4]; // 4 路 16 位整型参数
  float arg_f32[3];   // 3 路 IEEE-754 单精度浮点参数
  uint16_t crc16;     // CRC-16/CCITT-FALSE (覆盖前 26 字节)
} ds5_app_cmd_frame_t;

// 0x03: Android -> Pico UDP 发现与订阅心跳帧（总长 8 字节，小端）
typedef struct {
  uint8_t sof0;        // 0xA5
  uint8_t sof1;        // 0x5A
  uint8_t msg_type;    // DS5_MSG_APP_HELLO (0x03)
  uint8_t seq;
  uint8_t client_caps; // bit0: 请求订阅 50 Hz 遥测流
  uint8_t reserved;
  uint16_t crc16;      // CRC-16/CCITT-FALSE (覆盖前 6 字节)
} ds5_app_hello_frame_t;

// 0x81: MC02 -> Pico 下行手柄状态回传帧（总长 12 字节，小端）
typedef struct {
  uint8_t sof0;          // 0xA5
  uint8_t sof1;          // 0x5A
  uint8_t msg_type;      // DS5_MSG_FEEDBACK_DOWN (0x81)
  uint8_t seq;
  uint8_t led_r;         // DS5 灯条 R
  uint8_t led_g;         // DS5 灯条 G
  uint8_t led_b;         // DS5 灯条 B
  uint8_t rumble_weak;   // 弱震动 0..255
  uint8_t rumble_strong; // 强震动 0..255
  uint8_t fault_code;    // 机器人状态/故障码
  uint16_t crc16;        // CRC-16/CCITT-FALSE (覆盖前 10 字节)
} ds5_feedback_frame_t;

// 0x82: MC02 -> Pico -> Android 50 Hz 全状态实时遥测帧（总长 84 字节，小端）
typedef struct {
  uint8_t sof0;               // 0xA5
  uint8_t sof1;               // 0x5A
  uint8_t msg_type;           // DS5_MSG_TELEMETRY_DOWN (0x82)
  uint8_t seq;
  uint32_t uptime_ms;         // MC02 运行毫秒时间戳
  uint8_t rl_mode;            // RlMode (0=Disabled, 1=SoftStart, 2=Active, 3=Fault)
  uint8_t rl_fault;           // RlFault (0=None, 1=ImuTimeout, ...)
  uint8_t status_flags;       // DS5_TLM_STATUS_*
  uint8_t config_flags;       // DS5_TLM_CFG_*
  int16_t q_body[4];          // 姿态四元数 [w, x, y, z] * 32767
  int16_t gyro_mrad_s[3];     // 机体系角速度 [x, y, z] (0.001 rad/s)
  int16_t acc_cm_s2[3];       // 机体系加速度 [x, y, z] (0.01 m/s²)
  int16_t q_hip_mrad[4];      // 校准后四髋模型角 [LF, LR, RF, RR] (0.001 rad)
  int16_t p_hip_raw_mrad[4];  // 电机编码器原始角 [LF, LR, RF, RR] (0.001 rad)
  int16_t tau_hip_cNm[4];     // 四髋指令力矩 [LF, LR, RF, RR] (0.01 N·m)
  int16_t dq_wheel_cs[2];     // 双轮输出轴角速度 [L, R] (0.01 rad/s)
  int16_t tau_wheel_mNm[2];   // 双轮输出轴指令力矩 [L, R] (0.001 N·m)
  int16_t cmd_vx_mmps;        // 目标前进速度 (0.001 m/s)
  int16_t cmd_wz_mrad_s;      // 目标转向角速度 (0.001 rad/s)
  int16_t cmd_dz_tenth_mm;    // 目标高度偏移 (0.0001 m)
  uint8_t torque_scale_pct;   // 力矩安全缩放百分比 (0..100)
  uint8_t imu_axis_code;      // 正交轴映射编码 (0..47)
  uint16_t loop_hz;           // 控制内环实测频率 (~500 Hz)
  uint16_t infer_last_us;     // 最近一次 X-CUBE-AI 推理耗时 (us)
  uint16_t infer_max_us;      // 峰值推理耗时 (us)
  uint8_t motor_online_mask;  // DS5_MOTOR_MASK_* 各电机独立在线掩码
  uint8_t max_motor_temp_c;   // 6 电机最高温度 (°C)
  uint8_t ds5_battery;        // 手柄电量 (0..255)
  uint8_t link_meta;          // Pico 无线客户端数与绑定标志
  uint16_t crc16;             // CRC-16/CCITT-FALSE (覆盖前 82 字节)
} ds5_telemetry_frame_t;

// 0x83: MC02/Pico -> Android 指令执行应答帧（总长 24 字节，小端）
typedef struct {
  uint8_t sof0;           // 0xA5
  uint8_t sof1;           // 0x5A
  uint8_t msg_type;       // DS5_MSG_ACK_DOWN (0x83)
  uint8_t seq;            // 对应请求的 seq
  uint8_t cmd_id;         // 对应请求的 cmd_id
  uint8_t status;         // DS5_ACK_*
  int16_t result_i16[4];  // 返回数据（如捕获的四髋零点 mrad 或推理基准 min/avg/max us）
  uint32_t detail_u32;    // 附加状态码
  uint32_t reserved_u32;
  uint16_t crc16;         // CRC-16/CCITT-FALSE (覆盖前 22 字节)
} ds5_ack_frame_t;

// 0x84: Pico -> Android 桥接器与手柄实时状态帧（总长 36 字节，小端）
typedef struct {
  uint8_t sof0;                  // 0xA5
  uint8_t sof1;                  // 0x5A
  uint8_t msg_type;              // DS5_MSG_BRIDGE_STATUS_DOWN (0x84)
  uint8_t seq;
  uint32_t pico_uptime_ms;       // Pico 运行时间 (ms)
  uint8_t bridge_flags;          // DS5_BRIDGE_FLAG_*
  uint8_t ds5_battery;           // 0..255
  uint8_t ds5_mac[6];            // 当前已连接或已锁定的 DS5 蓝牙 MAC
  int16_t lx;                    // [-512, 512]
  int16_t ly;                    // [-512, 512]
  int16_t rx;                    // [-512, 512]
  int16_t ry;                    // [-512, 512]
  uint16_t l2;                   // [0, 1023]
  uint16_t r2;                   // [0, 1023]
  uint16_t buttons;              // DS5_BTN_*
  uint16_t mc02_rx_frames_lo;    // 从 MC02 收到的有效帧计数低 16 位
  uint16_t uart_tx_frames_lo;    // 发往 MC02 的帧计数低 16 位
  uint16_t crc16;                // CRC-16/CCITT-FALSE (覆盖前 34 字节)
} ds5_bridge_status_frame_t;

// 单路轴映射绑定描述（4 字节，小端）
typedef struct {
  uint8_t source;        // DS5_SRC_* (0..10)
  uint8_t flags_expo;    // bit0=invert, bits1..7 = expo_pct/2 (0..50 -> 0..100%)
  uint8_t deadzone_pct;  // 0..40 (%)
  uint8_t scale_pct;     // 0..200 (%)
} ds5_axis_bind_t;

// 0x04 / 0x87: Android <-> Pico 动态键位配置帧（总长 64 字节，小端）
typedef struct {
  uint8_t sof0;                                 // 0xA5
  uint8_t sof1;                                 // 0x5A
  uint8_t msg_type;                             // DS5_MSG_KEYMAP_CFG_UP (0x04) 或 DS5_MSG_KEYMAP_CFG_DOWN (0x87)
  uint8_t seq;                                  // 请求序号
  uint8_t preset_id;                            // DS5_KEYMAP_PRESET_*
  uint8_t profile_flags;                        // DS5_KEYMAP_FLAG_*
  ds5_axis_bind_t axes[DS5_KEYMAP_AXIS_COUNT];  // 24 B: [VX, WZ, DZ, GIMBAL_YAW, GIMBAL_PITCH, AUX_ROLL]
  uint16_t action_masks[DS5_KEYMAP_ACT_COUNT];  // 24 B: DS5_BTN_* 组合掩码
  uint16_t keymap_hash;                         // FNV-1a / CRC-16 配置摘要
  uint8_t reserved[6];                          // 预留清零
  uint16_t crc16;                               // CRC-16/CCITT-FALSE (覆盖前 62 字节)
} ds5_keymap_frame_t;

// 0x05: App/PC -> Pico -> MC02 无线双向终端字符流上行帧（总长 64 字节，小端，镜像 0x85）
typedef struct {
  uint8_t sof0;      // 0xA5
  uint8_t sof1;      // 0x5A
  uint8_t msg_type;  // DS5_MSG_CLI_TX_UP (0x05)
  uint8_t seq;       // 递增序号
  uint8_t len;       // 有效负载字节数 (0..57，>57 拒绝)
  uint8_t data[57];  // UTF-8/ASCII 文本载荷（尾部清零）
  uint16_t crc16;    // CRC-16/CCITT-FALSE (覆盖前 62 字节)
} ds5_cli_tx_frame_t;

// 0x85: MC02 -> Pico -> Android 只读终端字符流帧（总长 64 字节，小端）
typedef struct {
  uint8_t sof0;      // 0xA5
  uint8_t sof1;      // 0x5A
  uint8_t msg_type;  // DS5_MSG_CLI_RX_DOWN (0x85)
  uint8_t seq;       // 递增序号
  uint8_t len;       // 有效负载字节数 (0..57)
  uint8_t data[57];  // UTF-8/ASCII 文本载荷
  uint16_t crc16;    // CRC-16/CCITT-FALSE (覆盖前 62 字节)
} ds5_cli_rx_frame_t;

// 0x86: MC02 -> Pico -> Android 50 Hz 全传感器与 RL 状态扩展遥测帧（总长 96 字节，小端）
typedef struct {
  uint8_t sof0;                    // 0xA5
  uint8_t sof1;                    // 0x5A
  uint8_t msg_type;                // DS5_MSG_TELEMETRY_EXT_DOWN (0x86)
  uint8_t seq;                     // 递增序号
  uint32_t uptime_ms;              // MC02 运行毫秒时间戳
  int16_t dq_hip_mrad_s[4];        // 四髋角速度 [LF, LR, RF, RR] (0.001 rad/s)
  int16_t q_hip_target_mrad[4];    // 四髋目标角 (0.001 rad)
  uint8_t hip_temp_c[4];           // 四髋温度 (°C)
  uint8_t wheel_temp_c[2];         // 双轮温度 (°C)
  uint8_t hip_fault_state[4];      // 四髋故障状态码
  int16_t gimbal_yaw_mrad;         // 云台 Yaw 角 (0.001 rad)
  int16_t gimbal_pitch_mrad;       // 云台 Pitch 角 (0.001 rad)
  int16_t gimbal_dyaw_mrad_s;      // 云台 Yaw 角速度 (0.001 rad/s)
  int16_t gimbal_dpitch_mrad_s;    // 云台 Pitch 角速度 (0.001 rad/s)
  int16_t gimbal_tau_cNm[2];       // 云台力矩 [yaw, pitch] (0.01 N·m)
  int16_t head_imu_rpy_cdeg[3];    // 头部 IMU 欧拉角 [roll, pitch, yaw] (0.01 deg)
  int16_t rl_action_q14[6];        // RL 策略输出动作 (action * 16384, [-1, 1])
  int16_t l0_mm[2];                // 左右虚拟腿长 [L, R] (mm)
  int16_t v_est_mmps;              // LQR 估计线速度 (mm/s)
  int16_t stagger_tenth_mm;        // 双轮前后错位 (0.1 mm)
  uint16_t battery_mv;             // 母线电压 (mV)
  int16_t bus_current_cA;          // 母线电流 (0.01 A)
  uint16_t handoff_dwell_ms;       // LQR->RL 交接驻留计时 (ms)
  uint8_t standup_mode;            // DS5_STANDUP_MODE_*
  uint8_t standup_phase;           // DS5_STANDUP_PHASE_*
  uint8_t chassis_mode;            // DS5_CHASSIS_MODE_*
  uint8_t blend_weight_pct;        // 交接混合权重 (0..100 %)
  uint8_t guard_flags;             // DS5_GUARD_* 交接守卫位掩码
  uint8_t active_keymap_id;        // 当前生效键位预设 ID
  uint16_t active_keymap_hash;     // 当前生效键位摘要
  uint8_t reserved[8];             // 预留清零
  uint16_t crc16;                  // CRC-16/CCITT-FALSE (覆盖前 94 字节)
} ds5_telemetry_ext_frame_t;

#pragma pack(pop)

#ifdef __cplusplus
static_assert(sizeof(ds5_cmd_frame_t) == 22, "ds5_cmd_frame_t size mismatch");
static_assert(sizeof(ds5_app_cmd_frame_t) == 28, "ds5_app_cmd_frame_t size mismatch");
static_assert(sizeof(ds5_app_hello_frame_t) == 8, "ds5_app_hello_frame_t size mismatch");
static_assert(sizeof(ds5_feedback_frame_t) == 12, "ds5_feedback_frame_t size mismatch");
static_assert(sizeof(ds5_telemetry_frame_t) == 84, "ds5_telemetry_frame_t size mismatch");
static_assert(sizeof(ds5_ack_frame_t) == 24, "ds5_ack_frame_t size mismatch");
static_assert(sizeof(ds5_bridge_status_frame_t) == 36, "ds5_bridge_status_frame_t size mismatch");
static_assert(sizeof(ds5_axis_bind_t) == 4, "ds5_axis_bind_t size mismatch");
static_assert(sizeof(ds5_keymap_frame_t) == 64, "ds5_keymap_frame_t size mismatch");
static_assert(sizeof(ds5_cli_tx_frame_t) == 64, "ds5_cli_tx_frame_t size mismatch");
static_assert(sizeof(ds5_cli_rx_frame_t) == 64, "ds5_cli_rx_frame_t size mismatch");
static_assert(sizeof(ds5_telemetry_ext_frame_t) == 96, "ds5_telemetry_ext_frame_t size mismatch");
#else
_Static_assert(sizeof(ds5_cmd_frame_t) == 22, "ds5_cmd_frame_t size mismatch");
_Static_assert(sizeof(ds5_app_cmd_frame_t) == 28, "ds5_app_cmd_frame_t size mismatch");
_Static_assert(sizeof(ds5_app_hello_frame_t) == 8, "ds5_app_hello_frame_t size mismatch");
_Static_assert(sizeof(ds5_feedback_frame_t) == 12, "ds5_feedback_frame_t size mismatch");
_Static_assert(sizeof(ds5_telemetry_frame_t) == 84, "ds5_telemetry_frame_t size mismatch");
_Static_assert(sizeof(ds5_ack_frame_t) == 24, "ds5_ack_frame_t size mismatch");
_Static_assert(sizeof(ds5_bridge_status_frame_t) == 36, "ds5_bridge_status_frame_t size mismatch");
_Static_assert(sizeof(ds5_axis_bind_t) == 4, "ds5_axis_bind_t size mismatch");
_Static_assert(sizeof(ds5_keymap_frame_t) == 64, "ds5_keymap_frame_t size mismatch");
_Static_assert(sizeof(ds5_cli_tx_frame_t) == 64, "ds5_cli_tx_frame_t size mismatch");
_Static_assert(sizeof(ds5_cli_rx_frame_t) == 64, "ds5_cli_rx_frame_t size mismatch");
_Static_assert(sizeof(ds5_telemetry_ext_frame_t) == 96, "ds5_telemetry_ext_frame_t size mismatch");
#endif

// CRC-16/CCITT-FALSE (poly=0x1021, init=0xFFFF)
static inline uint16_t ds5_crc16_ccitt(const uint8_t* data, size_t len) {
  uint16_t crc = 0xFFFFu;
  for (size_t i = 0; i < len; ++i) {
    crc ^= (uint16_t)((uint16_t)data[i] << 8);
    for (int b = 0; b < 8; ++b) {
      if (crc & 0x8000u) {
        crc = (uint16_t)((crc << 1) ^ 0x1021u);
      } else {
        crc = (uint16_t)(crc << 1);
      }
    }
  }
  return crc;
}

// 按 msg_type 查询固定帧总字节数；未知类型返回 0（供流式解析器立即失步重同步）。
static inline size_t ds5_expected_frame_size(uint8_t msg_type) {
  switch (msg_type) {
    case DS5_MSG_CMD_UP:
      return sizeof(ds5_cmd_frame_t);
    case DS5_MSG_APP_CMD_UP:
      return sizeof(ds5_app_cmd_frame_t);
    case DS5_MSG_APP_HELLO:
      return sizeof(ds5_app_hello_frame_t);
    case DS5_MSG_KEYMAP_CFG_UP:
      return sizeof(ds5_keymap_frame_t);
    case DS5_MSG_CLI_TX_UP:
      return sizeof(ds5_cli_tx_frame_t);
    case DS5_MSG_FEEDBACK_DOWN:
      return sizeof(ds5_feedback_frame_t);
    case DS5_MSG_TELEMETRY_DOWN:
      return sizeof(ds5_telemetry_frame_t);
    case DS5_MSG_ACK_DOWN:
      return sizeof(ds5_ack_frame_t);
    case DS5_MSG_BRIDGE_STATUS_DOWN:
      return sizeof(ds5_bridge_status_frame_t);
    case DS5_MSG_CLI_RX_DOWN:
      return sizeof(ds5_cli_rx_frame_t);
    case DS5_MSG_TELEMETRY_EXT_DOWN:
      return sizeof(ds5_telemetry_ext_frame_t);
    case DS5_MSG_KEYMAP_CFG_DOWN:
      return sizeof(ds5_keymap_frame_t);
    default:
      return 0u;
  }
}

// 正交轴映射 48 态紧凑编码 (code = perm_idx * 8 + sign_mask, 0 为默认恒等映射 XYZ +1 +1 +1)
static inline bool ds5_pack_imu_axis_code(const uint8_t axis[3], const int8_t sign[3],
                                          uint8_t* out_code) {
  static const uint8_t kPerms[6][3] = {
      {0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0},
  };
  int perm = -1;
  for (int p = 0; p < 6; ++p) {
    if (axis[0] == kPerms[p][0] && axis[1] == kPerms[p][1] && axis[2] == kPerms[p][2]) {
      perm = p;
      break;
    }
  }
  if (perm < 0 || out_code == NULL) return false;
  uint8_t smask = 0u;
  for (int i = 0; i < 3; ++i) {
    if (sign[i] != 1 && sign[i] != -1) return false;
    if (sign[i] < 0) smask |= (uint8_t)(1u << i);
  }
  *out_code = (uint8_t)((perm << 3) | smask);
  return true;
}

static inline bool ds5_unpack_imu_axis_code(uint8_t code, uint8_t axis_out[3],
                                            int8_t sign_out[3]) {
  static const uint8_t kPerms[6][3] = {
      {0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0},
  };
  const uint8_t perm = (uint8_t)(code >> 3);
  if (perm >= 6u || axis_out == NULL || sign_out == NULL) return false;
  for (int i = 0; i < 3; ++i) {
    axis_out[i] = kPerms[perm][i];
    sign_out[i] = ((code & (1u << i)) != 0u) ? (int8_t)-1 : (int8_t)1;
  }
  return true;
}

#ifdef __cplusplus
}
#endif

#endif  // DS5_REMOTE_PROTOCOL_H_
