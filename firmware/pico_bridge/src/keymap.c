#include "keymap.h"

#include <math.h>
#include <stddef.h>
#include <string.h>

#if !defined(HOST_TEST)
#include <hardware/flash.h>
#include <hardware/sync.h>
#include <pico/stdlib.h>
#endif

#define DS5_AXIS_FLAGS(invert, expo_pct) \
  ((uint8_t)(((invert) ? 1u : 0u) |      \
             (((((expo_pct) > 100u ? 100u : (expo_pct)) / 2u) & 0x7Fu) << 1)))

#define DS5_KEYMAP_FLASH_MAGIC 0x4B4D3032u /* "KM02" */
#define DS5_KEYMAP_FLASH_VERSION 1u

#if !defined(HOST_TEST)
#ifndef DS5_KEYMAP_FLASH_OFFSET
#define DS5_KEYMAP_FLASH_OFFSET (PICO_FLASH_SIZE_BYTES - FLASH_SECTOR_SIZE)
#endif
#endif

typedef struct {
  uint32_t magic;
  uint32_t version;
  ds5_keymap_frame_t cfg;
  uint16_t record_crc16;
  uint16_t reserved;
} ds5_keymap_flash_record_t;

static bool g_deadman_latch_state = false;
static bool g_deadman_prev_pressed = false;

static float clamp_f32(float v, float lo, float hi) {
  if (v < lo) return lo;
  if (v > hi) return hi;
  return v;
}

static int16_t clamp_i16(int32_t v, int16_t lo, int16_t hi) {
  if (v < lo) return lo;
  if (v > hi) return hi;
  return (int16_t)v;
}

static float read_raw_axis_norm(uint8_t source, int16_t raw_lx, int16_t raw_ly, int16_t raw_rx,
                                int16_t raw_ry, uint16_t raw_l2, uint16_t raw_r2,
                                uint16_t raw_buttons) {
  switch (source) {
    case DS5_SRC_LX:
      return clamp_f32((float)raw_lx / 512.0f, -1.0f, 1.0f);
    case DS5_SRC_LY:
      return clamp_f32((float)raw_ly / 512.0f, -1.0f, 1.0f);
    case DS5_SRC_RX:
      return clamp_f32((float)raw_rx / 512.0f, -1.0f, 1.0f);
    case DS5_SRC_RY:
      return clamp_f32((float)raw_ry / 512.0f, -1.0f, 1.0f);
    case DS5_SRC_L2:
      return clamp_f32((float)raw_l2 / 1023.0f, 0.0f, 1.0f);
    case DS5_SRC_R2:
      return clamp_f32((float)raw_r2 / 1023.0f, 0.0f, 1.0f);
    case DS5_SRC_R2_MINUS_L2:
      return clamp_f32(((float)raw_r2 - (float)raw_l2) / 1023.0f, -1.0f, 1.0f);
    case DS5_SRC_DPAD_Y:
      return ((raw_buttons & DS5_BTN_UP) ? 1.0f : 0.0f) -
             ((raw_buttons & DS5_BTN_DOWN) ? 1.0f : 0.0f);
    case DS5_SRC_DPAD_X:
      return ((raw_buttons & DS5_BTN_RIGHT) ? 1.0f : 0.0f) -
             ((raw_buttons & DS5_BTN_LEFT) ? 1.0f : 0.0f);
    case DS5_SRC_R1_MINUS_L1:
      return ((raw_buttons & DS5_BTN_R1) ? 1.0f : 0.0f) -
             ((raw_buttons & DS5_BTN_L1) ? 1.0f : 0.0f);
    case DS5_SRC_NONE:
    default:
      return 0.0f;
  }
}

static float shape_axis(const ds5_axis_bind_t* bind, int16_t raw_lx, int16_t raw_ly, int16_t raw_rx,
                        int16_t raw_ry, uint16_t raw_l2, uint16_t raw_r2, uint16_t raw_buttons) {
  if (bind == NULL || bind->source == DS5_SRC_NONE) return 0.0f;

  float v = read_raw_axis_norm(bind->source, raw_lx, raw_ly, raw_rx, raw_ry, raw_l2, raw_r2,
                               raw_buttons);
  if ((bind->flags_expo & 0x01u) != 0u) {
    v = -v;
  }

  const uint8_t dz_pct = bind->deadzone_pct > 40u ? 40u : bind->deadzone_pct;
  const float dz = (float)dz_pct / 100.0f;
  const float av = fabsf(v);
  if (av <= dz) {
    return 0.0f;
  }
  if (dz > 0.0f) {
    const float rescaled = (av - dz) / (1.0f - dz);
    v = (v < 0.0f) ? -rescaled : rescaled;
  }

  uint8_t half_expo = (uint8_t)((bind->flags_expo >> 1) & 0x7Fu);
  if (half_expo > 50u) half_expo = 50u;
  const float expo = (float)(half_expo * 2u) / 100.0f;
  if (expo > 0.0f) {
    v = (1.0f - expo) * v + expo * (v * v * v);
  }

  const uint8_t scale_pct = bind->scale_pct > 200u ? 200u : bind->scale_pct;
  const float scale = (float)scale_pct / 100.0f;
  return clamp_f32(v * scale, -1.0f, 1.0f);
}

static bool combo_pressed(uint16_t raw_buttons, uint16_t mask) {
  return mask != 0u && ((raw_buttons & mask) == mask);
}

uint16_t ds5_keymap_compute_hash(const ds5_keymap_frame_t* cfg) {
  if (cfg == NULL) return 0u;
  const size_t start = offsetof(ds5_keymap_frame_t, preset_id);
  const size_t end = offsetof(ds5_keymap_frame_t, keymap_hash);
  return ds5_crc16_ccitt(((const uint8_t*)cfg) + start, end - start);
}

void ds5_keymap_sanitize(ds5_keymap_frame_t* cfg) {
  if (cfg == NULL) return;
  for (int i = 0; i < DS5_KEYMAP_AXIS_COUNT; ++i) {
    if (cfg->axes[i].source > DS5_SRC_R1_MINUS_L1) {
      cfg->axes[i].source = DS5_SRC_NONE;
    }
    const uint8_t inv = (uint8_t)(cfg->axes[i].flags_expo & 0x01u);
    uint8_t half_expo = (uint8_t)((cfg->axes[i].flags_expo >> 1) & 0x7Fu);
    if (half_expo > 50u) half_expo = 50u;
    cfg->axes[i].flags_expo = (uint8_t)(inv | (uint8_t)(half_expo << 1));
    if (cfg->axes[i].deadzone_pct > 40u) cfg->axes[i].deadzone_pct = 40u;
    if (cfg->axes[i].scale_pct > 200u) cfg->axes[i].scale_pct = 200u;
  }
  memset(cfg->reserved, 0, sizeof(cfg->reserved));
  cfg->keymap_hash = ds5_keymap_compute_hash(cfg);
}

void ds5_keymap_finalize(ds5_keymap_frame_t* cfg, uint8_t msg_type, uint8_t seq) {
  if (cfg == NULL) return;
  cfg->sof0 = DS5_REMOTE_SOF0;
  cfg->sof1 = DS5_REMOTE_SOF1;
  cfg->msg_type = msg_type;
  cfg->seq = seq;
  ds5_keymap_sanitize(cfg);
  cfg->crc16 = ds5_crc16_ccitt((const uint8_t*)cfg, sizeof(*cfg) - sizeof(uint16_t));
}

void ds5_keymap_get_preset(uint8_t preset_id, ds5_keymap_frame_t* out_cfg) {
  if (out_cfg == NULL) return;
  memset(out_cfg, 0, sizeof(*out_cfg));

  // 预设语义摘要 (CRC-16/CCITT-FALSE over [preset_id..action_masks]):
  //   0 (MC02_DEFAULT): keymap_hash=0x15F3, crc16(seq=0)=0xD623
  //   1 (YUELU_RM):     keymap_hash=0x9918, crc16(seq=0)=0x36DD
  //   2 (SCUT_FPS):     keymap_hash=0xE54E, crc16(seq=0)=0x4171
  //   3 (SJTU_COMP):    keymap_hash=0x8E6C, crc16(seq=0)=0x1888
  //   4 (HKUST_WL):     keymap_hash=0x01F8, crc16(seq=0)=0x8FC7
  switch (preset_id) {
    case DS5_KEYMAP_PRESET_YUELU_RM:
      out_cfg->preset_id = DS5_KEYMAP_PRESET_YUELU_RM;
      out_cfg->axes[DS5_KEYMAP_AXIS_VX] = (ds5_axis_bind_t){DS5_SRC_LY, DS5_AXIS_FLAGS(0, 20), 5, 100};
      out_cfg->axes[DS5_KEYMAP_AXIS_WZ] = (ds5_axis_bind_t){DS5_SRC_LX, DS5_AXIS_FLAGS(0, 15), 6, 90};
      out_cfg->axes[DS5_KEYMAP_AXIS_DZ] = (ds5_axis_bind_t){DS5_SRC_R2_MINUS_L2, DS5_AXIS_FLAGS(0, 0), 4, 100};
      out_cfg->axes[DS5_KEYMAP_AXIS_GIMBAL_YAW] = (ds5_axis_bind_t){DS5_SRC_RX, DS5_AXIS_FLAGS(0, 10), 4, 100};
      out_cfg->axes[DS5_KEYMAP_AXIS_GIMBAL_PITCH] = (ds5_axis_bind_t){DS5_SRC_RY, DS5_AXIS_FLAGS(1, 10), 4, 85};
      out_cfg->axes[DS5_KEYMAP_AXIS_AUX_ROLL] = (ds5_axis_bind_t){DS5_SRC_NONE, 0, 0, 0};
      out_cfg->action_masks[DS5_KEYMAP_ACT_DEADMAN_ENABLE] = DS5_BTN_L1;
      out_cfg->action_masks[DS5_KEYMAP_ACT_ESTOP_CUT] = DS5_BTN_CREATE | DS5_BTN_OPTIONS;
      out_cfg->action_masks[DS5_KEYMAP_ACT_STANDUP_TRIGGER] = DS5_BTN_TRIANGLE;
      out_cfg->action_masks[DS5_KEYMAP_ACT_CROUCH_TOGGLE] = DS5_BTN_CROSS;
      out_cfg->action_masks[DS5_KEYMAP_ACT_SPIN_TOGGLE] = DS5_BTN_CIRCLE;
      out_cfg->action_masks[DS5_KEYMAP_ACT_CHASSIS_MODE_CYCLE] = DS5_BTN_R1;
      out_cfg->action_masks[DS5_KEYMAP_ACT_JUMP_TRIGGER] = DS5_BTN_SQUARE;
      out_cfg->action_masks[DS5_KEYMAP_ACT_RECOVERY_360] = DS5_BTN_L3;
      out_cfg->action_masks[DS5_KEYMAP_ACT_BOOST_SPRINT] = DS5_BTN_R3;
      out_cfg->action_masks[DS5_KEYMAP_ACT_GIMBAL_RECENTER] = DS5_BTN_UP;
      out_cfg->action_masks[DS5_KEYMAP_ACT_HEIGHT_PRESET_CYCLE] = DS5_BTN_DOWN;
      out_cfg->action_masks[DS5_KEYMAP_ACT_RECORD_MARKER] = DS5_BTN_LEFT;
      break;

    case DS5_KEYMAP_PRESET_SCUT_FPS:
      out_cfg->preset_id = DS5_KEYMAP_PRESET_SCUT_FPS;
      out_cfg->axes[DS5_KEYMAP_AXIS_VX] = (ds5_axis_bind_t){DS5_SRC_LY, DS5_AXIS_FLAGS(0, 15), 5, 100};
      out_cfg->axes[DS5_KEYMAP_AXIS_WZ] = (ds5_axis_bind_t){DS5_SRC_LX, DS5_AXIS_FLAGS(0, 10), 6, 80};
      out_cfg->axes[DS5_KEYMAP_AXIS_DZ] = (ds5_axis_bind_t){DS5_SRC_L2, DS5_AXIS_FLAGS(1, 0), 4, 100};
      out_cfg->axes[DS5_KEYMAP_AXIS_GIMBAL_YAW] = (ds5_axis_bind_t){DS5_SRC_RX, DS5_AXIS_FLAGS(0, 25), 3, 110};
      out_cfg->axes[DS5_KEYMAP_AXIS_GIMBAL_PITCH] = (ds5_axis_bind_t){DS5_SRC_RY, DS5_AXIS_FLAGS(0, 20), 3, 90};
      out_cfg->axes[DS5_KEYMAP_AXIS_AUX_ROLL] = (ds5_axis_bind_t){DS5_SRC_NONE, 0, 0, 0};
      out_cfg->action_masks[DS5_KEYMAP_ACT_DEADMAN_ENABLE] = DS5_BTN_L1;
      out_cfg->action_masks[DS5_KEYMAP_ACT_ESTOP_CUT] = DS5_BTN_CREATE | DS5_BTN_OPTIONS;
      out_cfg->action_masks[DS5_KEYMAP_ACT_STANDUP_TRIGGER] = DS5_BTN_TRIANGLE;
      out_cfg->action_masks[DS5_KEYMAP_ACT_CROUCH_TOGGLE] = DS5_BTN_L2_DIG;
      out_cfg->action_masks[DS5_KEYMAP_ACT_SPIN_TOGGLE] = DS5_BTN_R1;
      out_cfg->action_masks[DS5_KEYMAP_ACT_CHASSIS_MODE_CYCLE] = DS5_BTN_CIRCLE;
      out_cfg->action_masks[DS5_KEYMAP_ACT_JUMP_TRIGGER] = DS5_BTN_CROSS;
      out_cfg->action_masks[DS5_KEYMAP_ACT_RECOVERY_360] = DS5_BTN_SQUARE;
      out_cfg->action_masks[DS5_KEYMAP_ACT_BOOST_SPRINT] = DS5_BTN_R2_DIG;
      out_cfg->action_masks[DS5_KEYMAP_ACT_GIMBAL_RECENTER] = DS5_BTN_R3;
      out_cfg->action_masks[DS5_KEYMAP_ACT_HEIGHT_PRESET_CYCLE] = DS5_BTN_UP;
      out_cfg->action_masks[DS5_KEYMAP_ACT_RECORD_MARKER] = DS5_BTN_DOWN;
      break;

    case DS5_KEYMAP_PRESET_SJTU_COMP:
      out_cfg->preset_id = DS5_KEYMAP_PRESET_SJTU_COMP;
      out_cfg->axes[DS5_KEYMAP_AXIS_VX] = (ds5_axis_bind_t){DS5_SRC_LY, DS5_AXIS_FLAGS(0, 15), 5, 100};
      out_cfg->axes[DS5_KEYMAP_AXIS_WZ] = (ds5_axis_bind_t){DS5_SRC_RX, DS5_AXIS_FLAGS(0, 20), 5, 100};
      out_cfg->axes[DS5_KEYMAP_AXIS_DZ] = (ds5_axis_bind_t){DS5_SRC_RY, DS5_AXIS_FLAGS(0, 10), 6, 100};
      out_cfg->axes[DS5_KEYMAP_AXIS_GIMBAL_YAW] = (ds5_axis_bind_t){DS5_SRC_LX, DS5_AXIS_FLAGS(0, 15), 6, 85};
      out_cfg->axes[DS5_KEYMAP_AXIS_GIMBAL_PITCH] = (ds5_axis_bind_t){DS5_SRC_DPAD_Y, DS5_AXIS_FLAGS(0, 0), 0, 60};
      out_cfg->axes[DS5_KEYMAP_AXIS_AUX_ROLL] = (ds5_axis_bind_t){DS5_SRC_NONE, 0, 0, 0};
      out_cfg->action_masks[DS5_KEYMAP_ACT_DEADMAN_ENABLE] = DS5_BTN_L1;
      out_cfg->action_masks[DS5_KEYMAP_ACT_ESTOP_CUT] = DS5_BTN_CREATE | DS5_BTN_OPTIONS;
      out_cfg->action_masks[DS5_KEYMAP_ACT_STANDUP_TRIGGER] = DS5_BTN_TRIANGLE;
      out_cfg->action_masks[DS5_KEYMAP_ACT_CROUCH_TOGGLE] = DS5_BTN_CROSS;
      out_cfg->action_masks[DS5_KEYMAP_ACT_SPIN_TOGGLE] = DS5_BTN_R2_DIG;
      out_cfg->action_masks[DS5_KEYMAP_ACT_CHASSIS_MODE_CYCLE] = DS5_BTN_R1;
      out_cfg->action_masks[DS5_KEYMAP_ACT_JUMP_TRIGGER] = DS5_BTN_SQUARE;
      out_cfg->action_masks[DS5_KEYMAP_ACT_RECOVERY_360] = DS5_BTN_CIRCLE;
      out_cfg->action_masks[DS5_KEYMAP_ACT_BOOST_SPRINT] = DS5_BTN_L2_DIG;
      out_cfg->action_masks[DS5_KEYMAP_ACT_GIMBAL_RECENTER] = DS5_BTN_R3;
      out_cfg->action_masks[DS5_KEYMAP_ACT_HEIGHT_PRESET_CYCLE] = DS5_BTN_UP;
      out_cfg->action_masks[DS5_KEYMAP_ACT_RECORD_MARKER] = DS5_BTN_LEFT;
      break;

    case DS5_KEYMAP_PRESET_HKUST_WL:
      out_cfg->preset_id = DS5_KEYMAP_PRESET_HKUST_WL;
      out_cfg->axes[DS5_KEYMAP_AXIS_VX] = (ds5_axis_bind_t){DS5_SRC_LY, DS5_AXIS_FLAGS(0, 20), 5, 100};
      out_cfg->axes[DS5_KEYMAP_AXIS_WZ] = (ds5_axis_bind_t){DS5_SRC_RX, DS5_AXIS_FLAGS(0, 25), 5, 100};
      out_cfg->axes[DS5_KEYMAP_AXIS_DZ] = (ds5_axis_bind_t){DS5_SRC_R2_MINUS_L2, DS5_AXIS_FLAGS(0, 0), 4, 100};
      out_cfg->axes[DS5_KEYMAP_AXIS_GIMBAL_YAW] = (ds5_axis_bind_t){DS5_SRC_LX, DS5_AXIS_FLAGS(0, 15), 6, 90};
      out_cfg->axes[DS5_KEYMAP_AXIS_GIMBAL_PITCH] = (ds5_axis_bind_t){DS5_SRC_RY, DS5_AXIS_FLAGS(0, 15), 5, 85};
      out_cfg->axes[DS5_KEYMAP_AXIS_AUX_ROLL] = (ds5_axis_bind_t){DS5_SRC_NONE, 0, 0, 0};
      out_cfg->action_masks[DS5_KEYMAP_ACT_DEADMAN_ENABLE] = DS5_BTN_L1;
      out_cfg->action_masks[DS5_KEYMAP_ACT_ESTOP_CUT] = DS5_BTN_CREATE | DS5_BTN_OPTIONS;
      out_cfg->action_masks[DS5_KEYMAP_ACT_STANDUP_TRIGGER] = DS5_BTN_CROSS;
      out_cfg->action_masks[DS5_KEYMAP_ACT_CROUCH_TOGGLE] = DS5_BTN_DOWN;
      out_cfg->action_masks[DS5_KEYMAP_ACT_SPIN_TOGGLE] = DS5_BTN_CIRCLE;
      out_cfg->action_masks[DS5_KEYMAP_ACT_CHASSIS_MODE_CYCLE] = DS5_BTN_LEFT;
      out_cfg->action_masks[DS5_KEYMAP_ACT_JUMP_TRIGGER] = DS5_BTN_R1;
      out_cfg->action_masks[DS5_KEYMAP_ACT_RECOVERY_360] = DS5_BTN_TRIANGLE;
      out_cfg->action_masks[DS5_KEYMAP_ACT_BOOST_SPRINT] = DS5_BTN_R3;
      out_cfg->action_masks[DS5_KEYMAP_ACT_GIMBAL_RECENTER] = DS5_BTN_SQUARE;
      out_cfg->action_masks[DS5_KEYMAP_ACT_HEIGHT_PRESET_CYCLE] = DS5_BTN_UP;
      out_cfg->action_masks[DS5_KEYMAP_ACT_RECORD_MARKER] = DS5_BTN_RIGHT;
      break;

    case DS5_KEYMAP_PRESET_MC02_DEFAULT:
    default:
      out_cfg->preset_id = DS5_KEYMAP_PRESET_MC02_DEFAULT;
      out_cfg->axes[DS5_KEYMAP_AXIS_VX] = (ds5_axis_bind_t){DS5_SRC_LY, DS5_AXIS_FLAGS(0, 15), 6, 100};
      out_cfg->axes[DS5_KEYMAP_AXIS_WZ] = (ds5_axis_bind_t){DS5_SRC_RX, DS5_AXIS_FLAGS(0, 20), 6, 100};
      out_cfg->axes[DS5_KEYMAP_AXIS_DZ] = (ds5_axis_bind_t){DS5_SRC_R2_MINUS_L2, DS5_AXIS_FLAGS(0, 0), 3, 100};
      out_cfg->axes[DS5_KEYMAP_AXIS_GIMBAL_YAW] = (ds5_axis_bind_t){DS5_SRC_NONE, 0, 0, 0};
      out_cfg->axes[DS5_KEYMAP_AXIS_GIMBAL_PITCH] = (ds5_axis_bind_t){DS5_SRC_NONE, 0, 0, 0};
      out_cfg->axes[DS5_KEYMAP_AXIS_AUX_ROLL] = (ds5_axis_bind_t){DS5_SRC_NONE, 0, 0, 0};
      out_cfg->action_masks[DS5_KEYMAP_ACT_DEADMAN_ENABLE] = DS5_BTN_L1;
      out_cfg->action_masks[DS5_KEYMAP_ACT_ESTOP_CUT] = DS5_BTN_OPTIONS | DS5_BTN_CREATE;
      out_cfg->action_masks[DS5_KEYMAP_ACT_STANDUP_TRIGGER] = DS5_BTN_TRIANGLE;
      out_cfg->action_masks[DS5_KEYMAP_ACT_CROUCH_TOGGLE] = DS5_BTN_CROSS;
      out_cfg->action_masks[DS5_KEYMAP_ACT_SPIN_TOGGLE] = DS5_BTN_CIRCLE;
      out_cfg->action_masks[DS5_KEYMAP_ACT_CHASSIS_MODE_CYCLE] = DS5_BTN_R1;
      out_cfg->action_masks[DS5_KEYMAP_ACT_JUMP_TRIGGER] = DS5_BTN_SQUARE;
      out_cfg->action_masks[DS5_KEYMAP_ACT_RECOVERY_360] = DS5_BTN_L3;
      out_cfg->action_masks[DS5_KEYMAP_ACT_BOOST_SPRINT] = DS5_BTN_R3;
      out_cfg->action_masks[DS5_KEYMAP_ACT_GIMBAL_RECENTER] = DS5_BTN_UP;
      out_cfg->action_masks[DS5_KEYMAP_ACT_HEIGHT_PRESET_CYCLE] = DS5_BTN_DOWN;
      out_cfg->action_masks[DS5_KEYMAP_ACT_RECORD_MARKER] = DS5_BTN_LEFT;
      break;
  }

  ds5_keymap_finalize(out_cfg, DS5_MSG_KEYMAP_CFG_DOWN, 0u);
}

bool ds5_keymap_load_flash(ds5_keymap_frame_t* out_cfg) {
  if (out_cfg == NULL) return false;
#if !defined(HOST_TEST)
  const ds5_keymap_flash_record_t* rec =
      (const ds5_keymap_flash_record_t*)(XIP_BASE + DS5_KEYMAP_FLASH_OFFSET);
  if (rec->magic != DS5_KEYMAP_FLASH_MAGIC || rec->version != DS5_KEYMAP_FLASH_VERSION) {
    return false;
  }
  const uint16_t calc_rec_crc =
      ds5_crc16_ccitt((const uint8_t*)rec, offsetof(ds5_keymap_flash_record_t, record_crc16));
  if (calc_rec_crc != rec->record_crc16) {
    return false;
  }
  const uint16_t calc_cfg_crc =
      ds5_crc16_ccitt((const uint8_t*)&rec->cfg, sizeof(rec->cfg) - sizeof(uint16_t));
  if (calc_cfg_crc != rec->cfg.crc16) {
    return false;
  }
  *out_cfg = rec->cfg;
  ds5_keymap_finalize(out_cfg, DS5_MSG_KEYMAP_CFG_DOWN, 0u);
  return true;
#else
  (void)out_cfg;
  return false;
#endif
}

bool ds5_keymap_save_flash(const ds5_keymap_frame_t* cfg) {
  if (cfg == NULL) return false;
#if !defined(HOST_TEST)
  uint8_t page_buf[FLASH_PAGE_SIZE];
  memset(page_buf, 0xFF, sizeof(page_buf));

  ds5_keymap_flash_record_t rec;
  memset(&rec, 0, sizeof(rec));
  rec.magic = DS5_KEYMAP_FLASH_MAGIC;
  rec.version = DS5_KEYMAP_FLASH_VERSION;
  rec.cfg = *cfg;
  ds5_keymap_finalize(&rec.cfg, DS5_MSG_KEYMAP_CFG_DOWN, 0u);
  rec.record_crc16 =
      ds5_crc16_ccitt((const uint8_t*)&rec, offsetof(ds5_keymap_flash_record_t, record_crc16));
  memcpy(page_buf, &rec, sizeof(rec));

  const uint32_t ints = save_and_disable_interrupts();
  flash_range_erase(DS5_KEYMAP_FLASH_OFFSET, FLASH_SECTOR_SIZE);
  flash_range_program(DS5_KEYMAP_FLASH_OFFSET, page_buf, FLASH_PAGE_SIZE);
  restore_interrupts(ints);
  return true;
#else
  (void)cfg;
  return false;
#endif
}

void ds5_keymap_load_or_default(ds5_keymap_frame_t* out_cfg) {
  if (out_cfg == NULL) return;
  if (!ds5_keymap_load_flash(out_cfg)) {
    ds5_keymap_get_preset(DS5_KEYMAP_PRESET_MC02_DEFAULT, out_cfg);
  }
}

void ds5_keymap_apply(const ds5_keymap_frame_t* cfg, int16_t raw_lx, int16_t raw_ly,
                      int16_t raw_rx, int16_t raw_ry, uint16_t raw_l2, uint16_t raw_r2,
                      uint16_t raw_buttons, bool bt_connected, uint8_t battery,
                      ds5_cmd_frame_t* out_cmd) {
  if (out_cmd == NULL) return;
  memset(out_cmd, 0, sizeof(*out_cmd));
  out_cmd->sof0 = DS5_REMOTE_SOF0;
  out_cmd->sof1 = DS5_REMOTE_SOF1;
  out_cmd->msg_type = DS5_MSG_CMD_UP;

  if (!bt_connected) {
    g_deadman_latch_state = false;
    g_deadman_prev_pressed = false;
    return;
  }

  ds5_keymap_frame_t fallback;
  if (cfg == NULL) {
    ds5_keymap_get_preset(DS5_KEYMAP_PRESET_MC02_DEFAULT, &fallback);
    cfg = &fallback;
  }

  const bool estop_pressed =
      combo_pressed(raw_buttons, cfg->action_masks[DS5_KEYMAP_ACT_ESTOP_CUT]);
  const bool deadman_pressed =
      combo_pressed(raw_buttons, cfg->action_masks[DS5_KEYMAP_ACT_DEADMAN_ENABLE]);

  bool deadman_en = false;
  if ((cfg->profile_flags & DS5_KEYMAP_FLAG_DEADMAN_LATCH) != 0u) {
    if (estop_pressed) {
      g_deadman_latch_state = false;
    } else if (deadman_pressed && !g_deadman_prev_pressed) {
      g_deadman_latch_state = !g_deadman_latch_state;
    }
    g_deadman_prev_pressed = deadman_pressed;
    deadman_en = g_deadman_latch_state && !estop_pressed;
  } else {
    g_deadman_latch_state = false;
    g_deadman_prev_pressed = false;
    deadman_en = deadman_pressed && !estop_pressed;
  }

  out_cmd->battery = battery;
  out_cmd->buttons = raw_buttons;
  out_cmd->flags = DS5_FLAG_BT_CONNECTED | (deadman_en ? DS5_FLAG_DEADMAN_EN : 0u);

  if (estop_pressed) {
    return;
  }

  const float vx = shape_axis(&cfg->axes[DS5_KEYMAP_AXIS_VX], raw_lx, raw_ly, raw_rx, raw_ry,
                              raw_l2, raw_r2, raw_buttons);
  const float wz = shape_axis(&cfg->axes[DS5_KEYMAP_AXIS_WZ], raw_lx, raw_ly, raw_rx, raw_ry,
                              raw_l2, raw_r2, raw_buttons);
  const float dz = shape_axis(&cfg->axes[DS5_KEYMAP_AXIS_DZ], raw_lx, raw_ly, raw_rx, raw_ry,
                              raw_l2, raw_r2, raw_buttons);
  const float gimbal_yaw = shape_axis(&cfg->axes[DS5_KEYMAP_AXIS_GIMBAL_YAW], raw_lx, raw_ly,
                                      raw_rx, raw_ry, raw_l2, raw_r2, raw_buttons);
  const float gimbal_pitch = shape_axis(&cfg->axes[DS5_KEYMAP_AXIS_GIMBAL_PITCH], raw_lx, raw_ly,
                                        raw_rx, raw_ry, raw_l2, raw_r2, raw_buttons);

  out_cmd->ly = clamp_i16((int32_t)lroundf(vx * 512.0f), -512, 512);
  out_cmd->rx = clamp_i16((int32_t)lroundf(wz * 512.0f), -512, 512);
  out_cmd->lx = clamp_i16((int32_t)lroundf(gimbal_yaw * 512.0f), -512, 512);
  out_cmd->ry = clamp_i16((int32_t)lroundf(gimbal_pitch * 512.0f), -512, 512);

  if (dz >= 0.0f) {
    out_cmd->r2 = (uint16_t)clamp_i16((int32_t)lroundf(dz * 1023.0f), 0, 1023);
    out_cmd->l2 = 0u;
  } else {
    out_cmd->l2 = (uint16_t)clamp_i16((int32_t)lroundf(-dz * 1023.0f), 0, 1023);
    out_cmd->r2 = 0u;
  }
}
