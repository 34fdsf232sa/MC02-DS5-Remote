#ifndef PICO_BRIDGE_KEYMAP_H_
#define PICO_BRIDGE_KEYMAP_H_

#include <stdbool.h>
#include <stdint.h>

#include "ds5_remote/protocol.h"

#ifdef __cplusplus
extern "C" {
#endif

// 按 preset_id (0..4) 生成标准预设键位配置（越界回退 0=MC02_DEFAULT），并计算 keymap_hash。
void ds5_keymap_get_preset(uint8_t preset_id, ds5_keymap_frame_t* out_cfg);

// 计算配置语义摘要（对 preset_id, profile_flags, axes[6], action_masks[12] 共 50 字节做 CRC-16/CCITT-FALSE）。
uint16_t ds5_keymap_compute_hash(const ds5_keymap_frame_t* cfg);

// 规范化字段范围（source <= 10, expo_pct/2 <= 50, deadzone_pct <= 40, scale_pct <= 200），并刷新 keymap_hash。
void ds5_keymap_sanitize(ds5_keymap_frame_t* cfg);

// 填充帧头 SOF / msg_type / seq、清零 reserved、刷新 keymap_hash 与帧尾 crc16。
void ds5_keymap_finalize(ds5_keymap_frame_t* cfg, uint8_t msg_type, uint8_t seq);

// 从 Pico 2 W 片外 Flash 末扇区读取已持久化的键位配置；CRC/magic 校验失败返回 false。
bool ds5_keymap_load_flash(ds5_keymap_frame_t* out_cfg);

// 将键位配置擦写到 Pico 2 W 片外 Flash 末扇区（关中断保护）；HOST_TEST 下返回 false。
bool ds5_keymap_save_flash(const ds5_keymap_frame_t* cfg);

// 优先从 Flash 加载，失败则加载 preset 0 (MC02_DEFAULT)。
void ds5_keymap_load_or_default(ds5_keymap_frame_t* out_cfg);

// 将原始 DS5 输入按动态键位配置映射为发往 DM-MC02 的 0x01 控制帧。
// 原始未映射输入仍应保存在独立状态中供 0x84 广播（支持 Android 按键抓包绑定）。
void ds5_keymap_apply(const ds5_keymap_frame_t* cfg, int16_t raw_lx, int16_t raw_ly,
                      int16_t raw_rx, int16_t raw_ry, uint16_t raw_l2, uint16_t raw_r2,
                      uint16_t raw_buttons, bool bt_connected, uint8_t battery,
                      ds5_cmd_frame_t* out_cmd);

#ifdef __cplusplus
}
#endif

#endif  // PICO_BRIDGE_KEYMAP_H_
