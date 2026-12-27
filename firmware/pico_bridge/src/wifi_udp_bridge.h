#ifndef PICO_BRIDGE_WIFI_UDP_BRIDGE_H_
#define PICO_BRIDGE_WIFI_UDP_BRIDGE_H_

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "ds5_remote/protocol.h"

#ifdef __cplusplus
extern "C" {
#endif

#define DS5_BRIDGE_CLI_TCP_PORT 2323

typedef void (*wifi_virtual_cmd_cb_t)(const ds5_cmd_frame_t* cmd);
typedef void (*wifi_app_cmd_cb_t)(const ds5_app_cmd_frame_t* cmd);
typedef void (*wifi_app_hello_cb_t)(void);
typedef void (*wifi_keymap_cfg_cb_t)(const ds5_keymap_frame_t* cfg);
typedef void (*wifi_cli_tx_cb_t)(const ds5_cli_tx_frame_t* cli);

// 启动 CYW43 WPA2 SoftAP (192.168.4.1/24)、内嵌 DHCP 服务 (192.168.4.100..107)、UDP 14550 端口与 TCP 2323 CLI 桥。
bool wifi_udp_bridge_init(const char* ssid, const char* password, wifi_app_cmd_cb_t on_cmd,
                          wifi_app_hello_cb_t on_hello, wifi_keymap_cfg_cb_t on_keymap,
                          wifi_virtual_cmd_cb_t on_virtual_cmd, wifi_cli_tx_cb_t on_cli_tx);

bool wifi_udp_bridge_is_up(void);

// 当前活跃（15 秒内有心跳或指令交互）的 Android UDP 客户端数量
uint8_t wifi_udp_bridge_client_count(uint32_t now_ms);

// 向所有活跃 Android UDP 客户端单播发送下行帧（0x82 / 0x83 / 0x84 / 0x85 / 0x86 / 0x87）
void wifi_udp_bridge_broadcast(const uint8_t* data, size_t len, uint32_t now_ms);

// 向当前连接的 TCP 2323 无线 CLI 客户端非阻塞发送 MC02 终端输出字节流（满则安全丢弃）
void wifi_udp_bridge_tcp_cli_send(const uint8_t* data, size_t len);

#ifdef __cplusplus
}
#endif

#endif  // PICO_BRIDGE_WIFI_UDP_BRIDGE_H_
