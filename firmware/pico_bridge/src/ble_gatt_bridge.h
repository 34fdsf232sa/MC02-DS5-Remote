#ifndef PICO_BRIDGE_BLE_GATT_BRIDGE_H_
#define PICO_BRIDGE_BLE_GATT_BRIDGE_H_

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "ds5_remote/protocol.h"

#ifdef __cplusplus
extern "C" {
#endif

typedef void (*ble_virtual_cmd_cb_t)(const ds5_cmd_frame_t* cmd);
typedef void (*ble_app_cmd_cb_t)(const ds5_app_cmd_frame_t* cmd);
typedef void (*ble_keymap_cfg_cb_t)(const ds5_keymap_frame_t* cfg);
typedef void (*ble_cli_tx_cb_t)(const ds5_cli_tx_frame_t* cli);

// 在 BTstack 已启动后初始化 BLE Peripheral (Nordic UART Service 6E400001-...) 并开启广播。
void ble_gatt_bridge_init(const char* device_name, ble_app_cmd_cb_t on_cmd,
                          ble_keymap_cfg_cb_t on_keymap,
                          ble_virtual_cmd_cb_t on_virtual_cmd,
                          ble_cli_tx_cb_t on_cli_tx);

bool ble_gatt_bridge_is_connected(void);

// 通过 BLE NUS TX 特征异步推送下行帧（自动适配 MTU 23..247 分片与流控）
void ble_gatt_bridge_send(const uint8_t* data, size_t len);

#ifdef __cplusplus
}
#endif

#endif  // PICO_BRIDGE_BLE_GATT_BRIDGE_H_
