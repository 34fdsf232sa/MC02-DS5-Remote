#include "ble_gatt_bridge.h"

#include <btstack.h>
#include <stdio.h>
#include <string.h>

#include "ble/att_db_util.h"
#include "ble/att_server.h"

// Nordic UART Service (NUS) UUIDs
// att_db_util 接收大端 MSB-first 128-bit UUID（内部调用 reverse_128）
static const uint8_t kNusServiceUuid128Be[16] = {
    0x6E, 0x40, 0x00, 0x01, 0xB5, 0xA3, 0xF3, 0x93,
    0xE0, 0xA9, 0xE5, 0x0E, 0x24, 0xDC, 0xCA, 0x9E,
};
static const uint8_t kNusRxCharUuid128Be[16] = {
    0x6E, 0x40, 0x00, 0x02, 0xB5, 0xA3, 0xF3, 0x93,
    0xE0, 0xA9, 0xE5, 0x0E, 0x24, 0xDC, 0xCA, 0x9E,
};
static const uint8_t kNusTxCharUuid128Be[16] = {
    0x6E, 0x40, 0x00, 0x03, 0xB5, 0xA3, 0xF3, 0x93,
    0xE0, 0xA9, 0xE5, 0x0E, 0x24, 0xDC, 0xCA, 0x9E,
};

// BLE 广播 AD 数据中 128-bit UUID 为小端 LSB-first
static const uint8_t kNusServiceUuid128Le[16] = {
    0x9E, 0xCA, 0xDC, 0x24, 0x0E, 0xE5, 0xA9, 0xE0,
    0x93, 0xF3, 0xA3, 0xB5, 0x01, 0x00, 0x40, 0x6E,
};

// Keep space for responses even at telemetry saturation. A partly sent frame
// must stay intact in the byte stream, including when the ATT MTU is only 23.
#define BLE_RESPONSE_RESERVE (2u * DS5_MAX_FRAME_SIZE)
#define BLE_TX_RING_CAPACITY (1024u + BLE_RESPONSE_RESERVE)
#define BLE_NOTIFY_RETRY_MS 10u

static hci_con_handle_t g_ble_con_handle = HCI_CON_HANDLE_INVALID;
static bool g_ble_notify_enabled = false;
static bool g_ble_notify_pending = false;
static uint16_t g_rx_value_handle = 0;
static uint16_t g_tx_value_handle = 0;
static uint16_t g_tx_cccd_handle = 0;
static ble_virtual_cmd_cb_t g_on_virtual_cmd = NULL;
static ble_app_cmd_cb_t g_on_cmd = NULL;
static ble_keymap_cfg_cb_t g_on_keymap = NULL;
static ble_cli_tx_cb_t g_on_cli_tx = NULL;

static btstack_packet_callback_registration_t g_hci_cb_reg;
static btstack_context_callback_registration_t g_notify_cb_reg;

static uint8_t g_adv_data[31];
static uint8_t g_adv_len = 0;
static uint8_t g_scan_rsp_data[31];
static uint8_t g_scan_rsp_len = 0;

// 下行分片环形队列
static uint8_t g_tx_ring[BLE_TX_RING_CAPACITY];
static uint16_t g_tx_head = 0;
static uint16_t g_tx_count = 0;

// 上行流式解包器（兼容单包直写或 MTU=23 分片写入）
static uint8_t g_rx_stream[DS5_MAX_FRAME_SIZE];
static size_t g_rx_len = 0;

static void rx_shift_left(size_t offset) {
  if (offset >= g_rx_len) {
    g_rx_len = 0;
    return;
  }
  const size_t rem = g_rx_len - offset;
  memmove(g_rx_stream, g_rx_stream + offset, rem);
  g_rx_len = rem;
}

static void rx_resync_from(size_t start) {
  for (size_t pos = start; pos < g_rx_len; ++pos) {
    if (g_rx_stream[pos] != DS5_REMOTE_SOF0) continue;
    if ((pos + 1u) < g_rx_len && g_rx_stream[pos + 1u] != DS5_REMOTE_SOF1) continue;
    rx_shift_left(pos);
    return;
  }
  g_rx_len = 0;
}

static void ble_feed_rx_bytes(const uint8_t* data, uint16_t len) {
  for (uint16_t i = 0; i < len; ++i) {
    const uint8_t b = data[i];
    if (g_rx_len == 0u) {
      if (b == DS5_REMOTE_SOF0) g_rx_stream[g_rx_len++] = b;
      continue;
    }
    if (g_rx_len == 1u) {
      if (b == DS5_REMOTE_SOF1) {
        g_rx_stream[g_rx_len++] = b;
      } else if (b == DS5_REMOTE_SOF0) {
        g_rx_stream[0] = DS5_REMOTE_SOF0;
        g_rx_len = 1u;
      } else {
        g_rx_len = 0u;
      }
      continue;
    }

    if (g_rx_len < sizeof(g_rx_stream)) {
      g_rx_stream[g_rx_len++] = b;
    } else {
      rx_resync_from(1u);
    }

    while (g_rx_len >= 3u) {
      const uint8_t msg_type = g_rx_stream[2];
      const size_t expected = ds5_expected_frame_size(msg_type);
      if ((msg_type != DS5_MSG_APP_CMD_UP && msg_type != DS5_MSG_APP_HELLO &&
           msg_type != DS5_MSG_KEYMAP_CFG_UP && msg_type != DS5_MSG_CMD_UP &&
           msg_type != DS5_MSG_CLI_TX_UP) ||
          expected == 0u || expected > sizeof(g_rx_stream)) {
        rx_resync_from(1u);
        continue;
      }
      if (g_rx_len < expected) break;

      uint16_t wire_crc = 0;
      memcpy(&wire_crc, &g_rx_stream[expected - sizeof(uint16_t)], sizeof(wire_crc));
      const uint16_t calc_crc = ds5_crc16_ccitt(g_rx_stream, expected - sizeof(uint16_t));
      if (wire_crc != calc_crc) {
        rx_resync_from(1u);
        continue;
      }

      if (msg_type == DS5_MSG_CMD_UP && g_on_virtual_cmd != NULL) {
        ds5_cmd_frame_t cmd;
        memcpy(&cmd, g_rx_stream, sizeof(cmd));
        g_on_virtual_cmd(&cmd);
      } else if (msg_type == DS5_MSG_APP_CMD_UP && g_on_cmd != NULL) {
        ds5_app_cmd_frame_t cmd;
        memcpy(&cmd, g_rx_stream, sizeof(cmd));
        g_on_cmd(&cmd);
      } else if (msg_type == DS5_MSG_KEYMAP_CFG_UP && g_on_keymap != NULL) {
        ds5_keymap_frame_t cfg;
        memcpy(&cfg, g_rx_stream, sizeof(cfg));
        g_on_keymap(&cfg);
      } else if (msg_type == DS5_MSG_CLI_TX_UP && g_on_cli_tx != NULL) {
        ds5_cli_tx_frame_t cli;
        memcpy(&cli, g_rx_stream, sizeof(cli));
        if (cli.len <= sizeof(cli.data)) {
          g_on_cli_tx(&cli);
        }
      }
      rx_shift_left(expected);
    }
  }
}

static void ble_schedule_notify(void);
static btstack_timer_source_t g_notify_retry;
static bool g_retry_armed = false;

static void ble_retry_timer(btstack_timer_source_t* timer) {
  (void)timer;
  g_retry_armed = false;
  ble_schedule_notify();
}

static void ble_defer_notify(void) {
  if (g_retry_armed) return;
  g_retry_armed = true;
  g_notify_retry.process = &ble_retry_timer;
  btstack_run_loop_set_timer(&g_notify_retry, BLE_NOTIFY_RETRY_MS);
  btstack_run_loop_add_timer(&g_notify_retry);
}

static void ble_reset_tx(void) {
  if (g_retry_armed) {
    btstack_run_loop_remove_timer(&g_notify_retry);
    g_retry_armed = false;
  }
  g_ble_notify_pending = false;
  g_tx_head = 0;
  g_tx_count = 0;
}

static void ble_on_can_send_now(void* context) {
  (void)context;
  g_ble_notify_pending = false;
  if (!g_ble_notify_enabled || g_ble_con_handle == HCI_CON_HANDLE_INVALID || g_tx_count == 0u) {
    return;
  }

  uint16_t mtu = att_server_get_mtu(g_ble_con_handle);
  if (mtu < 23u) mtu = 23u;
  uint16_t max_chunk = (uint16_t)(mtu - 3u);
  if (max_chunk > 244u) max_chunk = 244u;

  const uint16_t send_len = g_tx_count < max_chunk ? g_tx_count : max_chunk;
  uint8_t chunk[244];
  for (uint16_t i = 0; i < send_len; ++i) {
    chunk[i] = g_tx_ring[(g_tx_head + i) % BLE_TX_RING_CAPACITY];
  }

  if (att_server_notify(g_ble_con_handle, g_tx_value_handle, chunk, send_len) == 0u) {
    g_tx_head = (uint16_t)((g_tx_head + send_len) % BLE_TX_RING_CAPACITY);
    g_tx_count = (uint16_t)(g_tx_count - send_len);
  } else {
    // A synchronous can-send callback must not recursively spin on BUSY.
    ble_defer_notify();
    return;
  }

  if (g_tx_count > 0u) {
    ble_schedule_notify();
  }
}

static void ble_schedule_notify(void) {
  if (g_retry_armed || g_ble_notify_pending || !g_ble_notify_enabled ||
      g_ble_con_handle == HCI_CON_HANDLE_INVALID || g_tx_count == 0u) {
    return;
  }
  g_ble_notify_pending = true;
  g_notify_cb_reg.callback = &ble_on_can_send_now;
  g_notify_cb_reg.context = NULL;
  const uint8_t status =
      att_server_request_to_send_notification(&g_notify_cb_reg, g_ble_con_handle);
  if (status != ERROR_CODE_SUCCESS) {
    g_ble_notify_pending = false;
    ble_defer_notify();
  }
}

static uint16_t ble_att_read_cb(hci_con_handle_t connection_handle, uint16_t att_handle,
                                uint16_t offset, uint8_t* buffer, uint16_t buffer_size) {
  (void)connection_handle;
  if (att_handle == g_tx_cccd_handle) {
    uint8_t cccd[2] = {g_ble_notify_enabled ? 1u : 0u, 0u};
    return att_read_callback_handle_blob(cccd, sizeof(cccd), offset, buffer, buffer_size);
  }
  return 0;
}

static int ble_att_write_cb(hci_con_handle_t connection_handle, uint16_t att_handle,
                            uint16_t transaction_mode, uint16_t offset, uint8_t* buffer,
                            uint16_t buffer_size) {
  (void)transaction_mode;
  (void)offset;
  if (att_handle == g_tx_cccd_handle && buffer_size >= 2u) {
    const bool enabled = (little_endian_read_16(buffer, 0) & 0x01u) != 0u;
    if (connection_handle != g_ble_con_handle || enabled != g_ble_notify_enabled) {
      ble_reset_tx();
    }
    g_ble_con_handle = connection_handle;
    g_ble_notify_enabled = enabled;
    return 0;
  }
  if (att_handle == g_rx_value_handle && buffer != NULL && buffer_size > 0u) {
    g_ble_con_handle = connection_handle;
    ble_feed_rx_bytes(buffer, buffer_size);
    return 0;
  }
  return 0;
}

static void ble_hci_packet_handler(uint8_t packet_type, uint16_t channel, uint8_t* packet,
                                   uint16_t size) {
  (void)channel;
  (void)size;
  if (packet_type != HCI_EVENT_PACKET) return;

  switch (hci_event_packet_get_type(packet)) {
    case HCI_EVENT_LE_META: {
      const uint8_t sub = hci_event_le_meta_get_subevent_code(packet);
      if (sub == HCI_SUBEVENT_LE_CONNECTION_COMPLETE) {
        if (hci_subevent_le_connection_complete_get_role(packet) == HCI_ROLE_SLAVE &&
            hci_subevent_le_connection_complete_get_status(packet) == ERROR_CODE_SUCCESS) {
          g_ble_con_handle = hci_subevent_le_connection_complete_get_connection_handle(packet);
          g_rx_len = 0;
        }
      }
      break;
    }
    case HCI_EVENT_DISCONNECTION_COMPLETE: {
      const hci_con_handle_t h = hci_event_disconnection_complete_get_connection_handle(packet);
      if (h == g_ble_con_handle) {
        g_ble_con_handle = HCI_CON_HANDLE_INVALID;
        g_ble_notify_enabled = false;
        ble_reset_tx();
        g_rx_len = 0;
        gap_advertisements_enable(1);
      }
      break;
    }
    default:
      break;
  }
}

void ble_gatt_bridge_init(const char* device_name, ble_app_cmd_cb_t on_cmd,
                          ble_keymap_cfg_cb_t on_keymap,
                          ble_virtual_cmd_cb_t on_virtual_cmd,
                          ble_cli_tx_cb_t on_cli_tx) {
  g_on_cmd = on_cmd;
  g_on_virtual_cmd = on_virtual_cmd;
  g_on_keymap = on_keymap;
  g_on_cli_tx = on_cli_tx;
  const size_t name_len = strlen(device_name);

  // 1) 运行时构建 ATT 数据库（GAP + GATT + Nordic UART Service）
  att_db_util_init();
  att_db_util_add_service_uuid16(GAP_SERVICE_UUID);
  att_db_util_add_characteristic_uuid16(GAP_DEVICE_NAME_UUID, ATT_PROPERTY_READ,
                                        ATT_SECURITY_NONE, ATT_SECURITY_NONE,
                                        (uint8_t*)device_name, (uint16_t)name_len);

  att_db_util_add_service_uuid16(0x1801u);

  att_db_util_add_service_uuid128(kNusServiceUuid128Be);
  g_rx_value_handle = att_db_util_add_characteristic_uuid128(
      kNusRxCharUuid128Be,
      ATT_PROPERTY_WRITE | ATT_PROPERTY_WRITE_WITHOUT_RESPONSE | ATT_PROPERTY_DYNAMIC,
      ATT_SECURITY_NONE, ATT_SECURITY_NONE, NULL, 0);
  g_tx_value_handle = att_db_util_add_characteristic_uuid128(
      kNusTxCharUuid128Be, ATT_PROPERTY_NOTIFY | ATT_PROPERTY_DYNAMIC, ATT_SECURITY_NONE,
      ATT_SECURITY_NONE, NULL, 0);
  g_tx_cccd_handle = (uint16_t)(g_tx_value_handle + 1u);

  att_server_init(att_db_util_get_address(), &ble_att_read_cb, &ble_att_write_cb);

  // 2) 配置广播包（Flags + Complete Local Name）与扫描响应包（128-bit NUS Service UUID）
  g_adv_len = 0;
  g_adv_data[g_adv_len++] = 2u;
  g_adv_data[g_adv_len++] = BLUETOOTH_DATA_TYPE_FLAGS;
  g_adv_data[g_adv_len++] = 0x06u;  // LE General Discoverable, BR/EDR Not Supported (for LE adv)

  const uint8_t max_adv_name = (uint8_t)(sizeof(g_adv_data) - g_adv_len - 2u);
  const uint8_t copy_name = name_len < max_adv_name ? (uint8_t)name_len : max_adv_name;
  g_adv_data[g_adv_len++] = (uint8_t)(1u + copy_name);
  g_adv_data[g_adv_len++] = BLUETOOTH_DATA_TYPE_COMPLETE_LOCAL_NAME;
  memcpy(&g_adv_data[g_adv_len], device_name, copy_name);
  g_adv_len = (uint8_t)(g_adv_len + copy_name);

  g_scan_rsp_len = 0;
  g_scan_rsp_data[g_scan_rsp_len++] = 17u;
  g_scan_rsp_data[g_scan_rsp_len++] =
      BLUETOOTH_DATA_TYPE_COMPLETE_LIST_OF_128_BIT_SERVICE_CLASS_UUIDS;
  memcpy(&g_scan_rsp_data[g_scan_rsp_len], kNusServiceUuid128Le, 16u);
  g_scan_rsp_len = (uint8_t)(g_scan_rsp_len + 16u);

  bd_addr_t null_addr;
  memset(null_addr, 0, sizeof(null_addr));
  // 100 ms 广播间隔 (0x00A0 * 0.625 ms)，兼顾手机快速发现与 Classic BT DS5 低干扰
  gap_advertisements_set_params(0x00A0, 0x00C0, 0, 0, null_addr, 0x07, 0x00);
  gap_advertisements_set_data(g_adv_len, g_adv_data);
  gap_scan_response_set_data(g_scan_rsp_len, g_scan_rsp_data);
  gap_advertisements_enable(1);

  g_hci_cb_reg.callback = &ble_hci_packet_handler;
  hci_add_event_handler(&g_hci_cb_reg);

  printf("[ble_gatt] advertising as '%s' (rx_h=0x%04x tx_h=0x%04x)\n", device_name,
         g_rx_value_handle, g_tx_value_handle);
}

bool ble_gatt_bridge_is_connected(void) {
  return g_ble_con_handle != HCI_CON_HANDLE_INVALID && g_ble_notify_enabled;
}

void ble_gatt_bridge_send(const uint8_t* data, size_t len) {
  if (!ble_gatt_bridge_is_connected() || data == NULL || len == 0u) return;

  if (len < 3u || len > DS5_MAX_FRAME_SIZE) return;
  const bool response = data[2] == DS5_MSG_ACK_DOWN || data[2] == DS5_MSG_KEYMAP_CFG_DOWN;
  const size_t limit = response ? BLE_TX_RING_CAPACITY : BLE_TX_RING_CAPACITY - BLE_RESPONSE_RESERVE;
  if (g_tx_count + len > limit) return;  // Only drop the new, whole frame.

  for (size_t i = 0; i < len; ++i) {
    const uint16_t tail = (uint16_t)((g_tx_head + g_tx_count) % BLE_TX_RING_CAPACITY);
    g_tx_ring[tail] = data[i];
    ++g_tx_count;
  }
  ble_schedule_notify();
}
