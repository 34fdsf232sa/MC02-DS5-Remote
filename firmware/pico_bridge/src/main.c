// Pico W / Pico 2 W -> DM-MC02 DualSense 经典蓝牙 + Wi-Fi SoftAP UDP + BLE GATT 三模无线桥接固件
// 接线：GP0 (UART0 TX) -> MC02 UART7/10 RX, GP1 (UART0 RX) -> MC02 UART7/10 TX (921600 8N1)

#include <bt/uni_bt.h>
#include <bt/uni_bt_allowlist.h>
#include <btstack_run_loop.h>
#include <hardware/gpio.h>
#include <hardware/irq.h>
#include <hardware/sync.h>
#include <hardware/uart.h>
#include <pico/bootrom.h>
#include <pico/cyw43_arch.h>
#include <pico/stdlib.h>
#include <pico/unique_id.h>
#include <stdio.h>
#include <string.h>
#include <uni.h>

#include "ble_gatt_bridge.h"
#include "ds5_remote/protocol.h"
#include "keymap.h"
#include "sdkconfig.h"
#include "wifi_udp_bridge.h"

#define BRIDGE_UART_ID uart0
#define BRIDGE_UART_TX_PIN 0
#define BRIDGE_UART_RX_PIN 1
#define BRIDGE_TICK_PERIOD_MS 5
#define BRIDGE_WIFI_PASSWORD "mc02balance"
#define UART_IRQ_RING_SIZE 1024u

typedef struct {
  bool bt_connected;
  int16_t lx;
  int16_t ly;
  int16_t rx;
  int16_t ry;
  uint16_t l2;
  uint16_t r2;
  uint16_t buttons;
  uint8_t battery;
} ds5_raw_input_t;

static uni_hid_device_t* g_active_dev = NULL;
static ds5_raw_input_t g_raw_status;
static ds5_keymap_frame_t g_active_keymap;
static ds5_cmd_frame_t g_latest_cmd;
static ds5_cmd_frame_t g_virtual_cmd;
static uint32_t g_virtual_rx_ms;
static uint8_t g_tx_seq = 0;
static uint8_t g_bridge_seq = 0;
static uint32_t g_tx_frames = 0;
static uint32_t g_rx_mc02_frames = 0;
static uint32_t g_last_mc02_rx_ms = 0;
static bool g_has_mc02_rx = false;
static uint32_t g_led_test_until_ms = 0;
static btstack_timer_source_t g_bridge_timer;
static char g_node_name[24] = "MC02-RL-0000";

// 中断安全单生产者/单消费者 UART0 RX 环形缓冲（防止 RP2350 32B 硬件 FIFO 在 84B 遥测帧下溢出）
static volatile uint8_t g_uart_rx_ring[UART_IRQ_RING_SIZE];
static volatile uint16_t g_uart_rx_head = 0;
static volatile uint16_t g_uart_rx_tail = 0;

// MC02 下行多帧流式解析缓冲（支持 0x81 Feedback / 0x82 Telemetry / 0x83 ACK / 0x85 CLI / 0x86 TelemetryExt）
static uint8_t g_mc02_stream[DS5_MAX_FRAME_SIZE];
static size_t g_mc02_len = 0;

static uint32_t now_ms_u32(void) { return to_ms_since_boot(get_absolute_time()); }

static int16_t clamp_i16(int32_t v, int16_t lo, int16_t hi) {
  if (v < lo) return lo;
  if (v > hi) return hi;
  return (int16_t)v;
}

static uint8_t clamp_u8(int32_t v) {
  if (v < 0) return 0u;
  if (v > 255) return 255u;
  return (uint8_t)v;
}

static void reset_raw_input(void) { memset(&g_raw_status, 0, sizeof(g_raw_status)); }

static void reset_cmd_neutral(ds5_cmd_frame_t* f) {
  memset(f, 0, sizeof(*f));
  f->sof0 = DS5_REMOTE_SOF0;
  f->sof1 = DS5_REMOTE_SOF1;
  f->msg_type = DS5_MSG_CMD_UP;
}

static void on_uart0_rx_irq(void) {
  while (uart_is_readable(BRIDGE_UART_ID)) {
    const uint8_t ch = (uint8_t)uart_getc(BRIDGE_UART_ID);
    const uint16_t next = (uint16_t)((g_uart_rx_head + 1u) % UART_IRQ_RING_SIZE);
    if (next != g_uart_rx_tail) {
      g_uart_rx_ring[g_uart_rx_head] = ch;
      g_uart_rx_head = next;
    }
  }
}

static void forward_to_wireless_clients(const uint8_t* data, size_t len, uint32_t now_ms) {
  wifi_udp_bridge_broadcast(data, len, now_ms);
  ble_gatt_bridge_send(data, len);
}

static void send_local_ack(uint8_t seq, uint8_t cmd_id, uint8_t status, const int16_t res[4],
                           uint32_t detail, uint32_t now_ms) {
  ds5_ack_frame_t ack;
  memset(&ack, 0, sizeof(ack));
  ack.sof0 = DS5_REMOTE_SOF0;
  ack.sof1 = DS5_REMOTE_SOF1;
  ack.msg_type = DS5_MSG_ACK_DOWN;
  ack.seq = seq;
  ack.cmd_id = cmd_id;
  ack.status = status;
  if (res != NULL) {
    for (int i = 0; i < 4; ++i) ack.result_i16[i] = res[i];
  }
  ack.detail_u32 = detail;
  ack.crc16 = ds5_crc16_ccitt((const uint8_t*)&ack, sizeof(ack) - sizeof(uint16_t));
  forward_to_wireless_clients((const uint8_t*)&ack, sizeof(ack), now_ms);
}

static void emit_active_keymap(uint8_t seq, uint32_t now_ms) {
  ds5_keymap_frame_t echo = g_active_keymap;
  ds5_keymap_finalize(&echo, DS5_MSG_KEYMAP_CFG_DOWN, seq);
  forward_to_wireless_clients((const uint8_t*)&echo, sizeof(echo), now_ms);
}

static void broadcast_bridge_status(uint32_t now_ms) {
  ds5_bridge_status_frame_t st;
  memset(&st, 0, sizeof(st));
  st.sof0 = DS5_REMOTE_SOF0;
  st.sof1 = DS5_REMOTE_SOF1;
  st.msg_type = DS5_MSG_BRIDGE_STATUS_DOWN;
  st.seq = g_bridge_seq++;
  st.pico_uptime_ms = now_ms;

  uint8_t flags = 0u;
  if (g_active_dev != NULL) {
    flags |= DS5_BRIDGE_FLAG_BT_CONNECTED;
    if ((g_latest_cmd.flags & DS5_FLAG_DEADMAN_EN) != 0u) {
      flags |= DS5_BRIDGE_FLAG_DEADMAN_L1;
    }
    memcpy(st.ds5_mac, g_active_dev->conn.btaddr, 6u);
    st.ds5_battery = g_raw_status.battery;
    st.lx = g_raw_status.lx;
    st.ly = g_raw_status.ly;
    st.rx = g_raw_status.rx;
    st.ry = g_raw_status.ry;
    st.l2 = g_raw_status.l2;
    st.r2 = g_raw_status.r2;
    st.buttons = g_raw_status.buttons;
  } else if (uni_bt_allowlist_is_enabled()) {
    const bd_addr_t* addrs = NULL;
    int total = 0;
    uni_bt_allowlist_get_all(&addrs, &total);
    if (addrs != NULL && total > 0) {
      memcpy(st.ds5_mac, addrs[0], 6u);
    }
  }

  if (g_has_mc02_rx && (now_ms - g_last_mc02_rx_ms) <= 250u) {
    flags |= DS5_BRIDGE_FLAG_MC02_ALIVE;
  }
  if (uni_bt_allowlist_is_enabled()) {
    flags |= DS5_BRIDGE_FLAG_MAC_LOCKED;
  }
  if (ble_gatt_bridge_is_connected()) {
    flags |= DS5_BRIDGE_FLAG_BLE_CONNECTED;
  }
  if (wifi_udp_bridge_is_up()) {
    flags |= DS5_BRIDGE_FLAG_WIFI_AP_UP;
  }

  st.bridge_flags = flags;
  st.mc02_rx_frames_lo = (uint16_t)(g_rx_mc02_frames & 0xFFFFu);
  st.uart_tx_frames_lo = (uint16_t)(g_tx_frames & 0xFFFFu);
  st.crc16 = ds5_crc16_ccitt((const uint8_t*)&st, sizeof(st) - sizeof(uint16_t));

  forward_to_wireless_clients((const uint8_t*)&st, sizeof(st), now_ms);
}

// Both wireless parsers validate framing, length and CRC before dispatch.
// lwIP can interrupt the BTstack timer on this core. Publish one complete sample.
static void on_wireless_virtual_cmd(const ds5_cmd_frame_t* cmd) {
  const uint32_t irq_state = save_and_disable_interrupts();
  g_virtual_cmd = *cmd;
  g_virtual_rx_ms = now_ms_u32();
  restore_interrupts(irq_state);
}

static void on_wireless_hello(void) { broadcast_bridge_status(now_ms_u32()); }

static void on_wireless_keymap_cfg(const ds5_keymap_frame_t* cfg) {
  const uint32_t now_ms = now_ms_u32();
  if (cfg == NULL || cfg->sof0 != DS5_REMOTE_SOF0 || cfg->sof1 != DS5_REMOTE_SOF1 ||
      cfg->msg_type != DS5_MSG_KEYMAP_CFG_UP) {
    send_local_ack(cfg != NULL ? cfg->seq : 0u, DS5_ACT_PICO_GET_KEYMAP, DS5_ACK_ERR_INVALID_ARG,
                   NULL, 0u, now_ms);
    return;
  }
  const uint16_t calc_crc =
      ds5_crc16_ccitt((const uint8_t*)cfg, sizeof(*cfg) - sizeof(uint16_t));
  if (calc_crc != cfg->crc16) {
    send_local_ack(cfg->seq, DS5_ACT_PICO_GET_KEYMAP, DS5_ACK_ERR_INVALID_ARG, NULL, 0u, now_ms);
    return;
  }

  g_active_keymap = *cfg;
  ds5_keymap_finalize(&g_active_keymap, DS5_MSG_KEYMAP_CFG_DOWN, cfg->seq);

  uint32_t persisted = 0u;
  if ((g_active_keymap.profile_flags & DS5_KEYMAP_FLAG_PERSIST_FLASH) != 0u) {
    persisted = ds5_keymap_save_flash(&g_active_keymap) ? 1u : 0u;
  }

  if (g_active_dev != NULL && g_raw_status.bt_connected) {
    ds5_keymap_apply(&g_active_keymap, g_raw_status.lx, g_raw_status.ly, g_raw_status.rx,
                     g_raw_status.ry, g_raw_status.l2, g_raw_status.r2, g_raw_status.buttons,
                     true, g_raw_status.battery, &g_latest_cmd);
  }

  emit_active_keymap(cfg->seq, now_ms);
  const int16_t res[4] = {(int16_t)g_active_keymap.preset_id,
                          (int16_t)g_active_keymap.keymap_hash, (int16_t)persisted, 0};
  send_local_ack(cfg->seq, DS5_ACT_PICO_GET_KEYMAP, DS5_ACK_OK, res,
                 g_active_keymap.keymap_hash, now_ms);
}

static void on_wireless_app_cmd(const ds5_app_cmd_frame_t* cmd) {
  if (cmd == NULL) return;
  const uint32_t now_ms = now_ms_u32();

  // Pico 2 W 本地处理的桥接器与手柄管理指令 (0x20..0x2F)
  if (cmd->cmd_id == DS5_ACT_PICO_RUMBLE_LED_TEST) {
    if (g_active_dev == NULL) {
      send_local_ack(cmd->seq, cmd->cmd_id, DS5_ACK_ERR_SENSOR_OFFLINE, NULL, 0, now_ms);
      return;
    }
    const uint8_t r = clamp_u8(cmd->arg_i16[0]);
    const uint8_t g = clamp_u8(cmd->arg_i16[1]);
    const uint8_t b = clamp_u8(cmd->arg_i16[2]);
    const uint8_t rumble = clamp_u8(cmd->arg_i16[3]);
    g_led_test_until_ms = now_ms + 2000u;
    if (g_active_dev->report_parser.set_lightbar_color) {
      g_active_dev->report_parser.set_lightbar_color(g_active_dev, r, g, b);
    }
    if (rumble > 0u && g_active_dev->report_parser.play_dual_rumble) {
      g_active_dev->report_parser.play_dual_rumble(g_active_dev, 0, 300, rumble, rumble);
    }
    send_local_ack(cmd->seq, cmd->cmd_id, DS5_ACK_OK, cmd->arg_i16, 0, now_ms);
    return;
  }

  if (cmd->cmd_id == DS5_ACT_PICO_LOCK_DS5_MAC) {
    if (cmd->arg_u8 != 0u) {
      if (g_active_dev == NULL) {
        send_local_ack(cmd->seq, cmd->cmd_id, DS5_ACK_ERR_SENSOR_OFFLINE, NULL, 0, now_ms);
        return;
      }
      uni_bt_allowlist_remove_all();
      uni_bt_allowlist_add_addr(g_active_dev->conn.btaddr);
      uni_bt_allowlist_set_enabled(true);
      const int16_t res[4] = {1, 0, 0, 0};
      send_local_ack(cmd->seq, cmd->cmd_id, DS5_ACK_OK, res, 1u, now_ms);
    } else {
      uni_bt_allowlist_remove_all();
      uni_bt_allowlist_set_enabled(false);
      const int16_t res[4] = {0, 0, 0, 0};
      send_local_ack(cmd->seq, cmd->cmd_id, DS5_ACK_OK, res, 0u, now_ms);
    }
    broadcast_bridge_status(now_ms);
    return;
  }

  if (cmd->cmd_id == DS5_ACT_PICO_FORGET_BT_KEYS) {
    uni_bt_allowlist_remove_all();
    uni_bt_allowlist_set_enabled(false);
    uni_bt_del_keys_unsafe();
    uni_bt_start_scanning_and_autoconnect_unsafe();
    send_local_ack(cmd->seq, cmd->cmd_id, DS5_ACK_OK, NULL, 0, now_ms);
    broadcast_bridge_status(now_ms);
    return;
  }

  if (cmd->cmd_id == DS5_ACT_PICO_ENTER_BOOTSEL) {
    if (cmd->arg_u8 != 0xB0u) {
      send_local_ack(cmd->seq, cmd->cmd_id, DS5_ACK_ERR_INVALID_ARG, NULL, 0, now_ms);
      return;
    }
    send_local_ack(cmd->seq, cmd->cmd_id, DS5_ACK_OK, NULL, 0, now_ms);
    sleep_ms(50);
    reset_usb_boot(0u, 0u);
    return;
  }

  if (cmd->cmd_id == DS5_ACT_PICO_GET_KEYMAP) {
    emit_active_keymap(cmd->seq, now_ms);
    const int16_t res[4] = {(int16_t)g_active_keymap.preset_id,
                            (int16_t)g_active_keymap.keymap_hash, 0, 0};
    send_local_ack(cmd->seq, cmd->cmd_id, DS5_ACK_OK, res, g_active_keymap.keymap_hash, now_ms);
    return;
  }

  // 其余指令 (0x01..0x1F) 原样通过 921600 UART0 转发给 DM-MC02 执行
  uart_write_blocking(BRIDGE_UART_ID, (const uint8_t*)cmd, sizeof(*cmd));
  ++g_tx_frames;
}

static void mc02_shift_left(size_t offset) {
  if (offset >= g_mc02_len) {
    g_mc02_len = 0;
    return;
  }
  const size_t rem = g_mc02_len - offset;
  memmove(g_mc02_stream, g_mc02_stream + offset, rem);
  g_mc02_len = rem;
}

static void mc02_resync_from(size_t start) {
  for (size_t pos = start; pos < g_mc02_len; ++pos) {
    if (g_mc02_stream[pos] != DS5_REMOTE_SOF0) continue;
    if ((pos + 1u) < g_mc02_len && g_mc02_stream[pos + 1u] != DS5_REMOTE_SOF1) continue;
    mc02_shift_left(pos);
    return;
  }
  g_mc02_len = 0;
}

static void poll_mc02_uart_stream(uint32_t now_ms) {
  while (g_uart_rx_tail != g_uart_rx_head) {
    const uint8_t byte = g_uart_rx_ring[g_uart_rx_tail];
    g_uart_rx_tail = (uint16_t)((g_uart_rx_tail + 1u) % UART_IRQ_RING_SIZE);

    if (g_mc02_len == 0u) {
      if (byte == DS5_REMOTE_SOF0) g_mc02_stream[g_mc02_len++] = byte;
      continue;
    }
    if (g_mc02_len == 1u) {
      if (byte == DS5_REMOTE_SOF1) {
        g_mc02_stream[g_mc02_len++] = byte;
      } else if (byte == DS5_REMOTE_SOF0) {
        g_mc02_stream[0] = DS5_REMOTE_SOF0;
        g_mc02_len = 1u;
      } else {
        g_mc02_len = 0u;
      }
      continue;
    }

    if (g_mc02_len < sizeof(g_mc02_stream)) {
      g_mc02_stream[g_mc02_len++] = byte;
    } else {
      mc02_resync_from(1u);
    }

    while (g_mc02_len >= 3u) {
      const uint8_t msg_type = g_mc02_stream[2];
      const size_t expected = ds5_expected_frame_size(msg_type);
      const bool valid_down_type = (msg_type == DS5_MSG_FEEDBACK_DOWN) ||
                                   (msg_type == DS5_MSG_TELEMETRY_DOWN) ||
                                   (msg_type == DS5_MSG_ACK_DOWN) ||
                                   (msg_type == DS5_MSG_CLI_RX_DOWN) ||
                                   (msg_type == DS5_MSG_TELEMETRY_EXT_DOWN);
      if (!valid_down_type || expected == 0u || expected > sizeof(g_mc02_stream)) {
        mc02_resync_from(1u);
        continue;
      }
      if (g_mc02_len < expected) break;

      uint16_t wire_crc = 0;
      memcpy(&wire_crc, &g_mc02_stream[expected - sizeof(uint16_t)], sizeof(wire_crc));
      const uint16_t calc_crc = ds5_crc16_ccitt(g_mc02_stream, expected - sizeof(uint16_t));
      if (wire_crc != calc_crc) {
        mc02_resync_from(1u);
        continue;
      }

      ++g_rx_mc02_frames;
      g_last_mc02_rx_ms = now_ms;
      g_has_mc02_rx = true;

      if (msg_type == DS5_MSG_FEEDBACK_DOWN) {
        ds5_feedback_frame_t fb;
        memcpy(&fb, g_mc02_stream, sizeof(fb));
        if (g_active_dev != NULL && (int32_t)(now_ms - g_led_test_until_ms) >= 0) {
          if (g_active_dev->report_parser.set_lightbar_color) {
            g_active_dev->report_parser.set_lightbar_color(g_active_dev, fb.led_r, fb.led_g,
                                                           fb.led_b);
          }
          if ((fb.rumble_weak > 0u || fb.rumble_strong > 0u) &&
              g_active_dev->report_parser.play_dual_rumble) {
            g_active_dev->report_parser.play_dual_rumble(g_active_dev, 0, 120, fb.rumble_weak,
                                                         fb.rumble_strong);
          }
        }
      } else if (msg_type == DS5_MSG_TELEMETRY_DOWN || msg_type == DS5_MSG_ACK_DOWN ||
                 msg_type == DS5_MSG_CLI_RX_DOWN || msg_type == DS5_MSG_TELEMETRY_EXT_DOWN) {
        forward_to_wireless_clients(g_mc02_stream, expected, now_ms);
      }

      mc02_shift_left(expected);
    }
  }
}

static void bridge_timer_handler(btstack_timer_source_t* ts) {
  static uint32_t tick_count = 0;
  const uint32_t now_ms = now_ms_u32();
  ++tick_count;

  poll_mc02_uart_stream(now_ms);

  // 每 10 ms (100 Hz) 发送一帧 0x01 手柄控制帧至 DM-MC02
  if ((tick_count % 2u) == 0u) {
    ds5_cmd_frame_t tx;
    const uint32_t irq_state = save_and_disable_interrupts();
    const uint32_t sample_ms = now_ms_u32();
    if ((sample_ms - g_virtual_rx_ms) > 300u) {
      // Invalidate permanently so an expired command cannot return on clock wrap.
      g_virtual_cmd.flags = 0u;
    }
    if (g_active_dev != NULL) {
      tx = g_latest_cmd;
    } else if ((g_virtual_cmd.flags & DS5_FLAG_BT_CONNECTED) != 0u) {
      tx = g_virtual_cmd;
    } else {
      reset_cmd_neutral(&tx);
    }
    restore_interrupts(irq_state);
    tx.sof0 = DS5_REMOTE_SOF0;
    tx.sof1 = DS5_REMOTE_SOF1;
    tx.msg_type = DS5_MSG_CMD_UP;
    tx.seq = g_tx_seq++;
    tx.crc16 = ds5_crc16_ccitt((const uint8_t*)&tx, sizeof(tx) - sizeof(uint16_t));

    uart_write_blocking(BRIDGE_UART_ID, (const uint8_t*)&tx, sizeof(tx));
    ++g_tx_frames;
  }

  // 每 200 ms (5 Hz) 向 Android Wi-Fi / BLE 客户端广播 Pico 桥接与手柄实时状态帧 (0x84)
  if ((tick_count % 40u) == 0u) {
    broadcast_bridge_status(now_ms);
  }

  // Keep blocking USB CDC logging out of the 5 ms BTstack timer. The 0x84
  // status frame already publishes the UART and MC02 frame counters.
  btstack_run_loop_set_timer(ts, BRIDGE_TICK_PERIOD_MS);
  btstack_run_loop_add_timer(ts);
}

static void bridge_init(int argc, const char** argv) {
  (void)argc;
  (void)argv;
  reset_raw_input();
  reset_cmd_neutral(&g_latest_cmd);
  ds5_keymap_load_or_default(&g_active_keymap);
}

static void bridge_on_init_complete(void) {
  ble_gatt_bridge_init(g_node_name, &on_wireless_app_cmd, &on_wireless_keymap_cfg,
                       &on_wireless_virtual_cmd);
  uni_bt_start_scanning_and_autoconnect_unsafe();
  cyw43_arch_gpio_put(CYW43_WL_GPIO_LED_PIN, 0);

  g_bridge_timer.process = &bridge_timer_handler;
  btstack_run_loop_set_timer(&g_bridge_timer, BRIDGE_TICK_PERIOD_MS);
  btstack_run_loop_add_timer(&g_bridge_timer);
}

static uni_error_t bridge_on_device_discovered(bd_addr_t addr, const char* name, uint16_t cod,
                                               uint8_t rssi) {
  (void)name;
  (void)cod;
  (void)rssi;
  if (uni_bt_allowlist_is_enabled() && !uni_bt_allowlist_is_allowed_addr(addr)) {
    return UNI_ERROR_IGNORE_DEVICE;
  }
  return UNI_ERROR_SUCCESS;
}

static void bridge_on_device_connected(uni_hid_device_t* d) {
  g_active_dev = d;
  cyw43_arch_gpio_put(CYW43_WL_GPIO_LED_PIN, 1);
  broadcast_bridge_status(now_ms_u32());
}

static void bridge_on_device_disconnected(uni_hid_device_t* d) {
  if (g_active_dev == d) {
    g_active_dev = NULL;
    reset_raw_input();
    ds5_keymap_apply(&g_active_keymap, 0, 0, 0, 0, 0, 0, 0, false, 0, &g_latest_cmd);
    cyw43_arch_gpio_put(CYW43_WL_GPIO_LED_PIN, 0);
    broadcast_bridge_status(now_ms_u32());
  }
}

static uni_error_t bridge_on_device_ready(uni_hid_device_t* d) {
  if (d->report_parser.set_lightbar_color) {
    d->report_parser.set_lightbar_color(d, 0, 180, 255);
  }
  broadcast_bridge_status(now_ms_u32());
  return UNI_ERROR_SUCCESS;
}

static void bridge_on_controller_data(uni_hid_device_t* d, uni_controller_t* ctl) {
  if (d != g_active_dev || ctl->klass != UNI_CONTROLLER_CLASS_GAMEPAD) return;

  const uni_gamepad_t* gp = &ctl->gamepad;
  uint16_t btns = 0;
  if (gp->buttons & BUTTON_A) btns |= DS5_BTN_CROSS;
  if (gp->buttons & BUTTON_B) btns |= DS5_BTN_CIRCLE;
  if (gp->buttons & BUTTON_X) btns |= DS5_BTN_SQUARE;
  if (gp->buttons & BUTTON_Y) btns |= DS5_BTN_TRIANGLE;
  if (gp->buttons & BUTTON_SHOULDER_L) btns |= DS5_BTN_L1;
  if (gp->buttons & BUTTON_SHOULDER_R) btns |= DS5_BTN_R1;
  if (gp->buttons & BUTTON_TRIGGER_L) btns |= DS5_BTN_L2_DIG;
  if (gp->buttons & BUTTON_TRIGGER_R) btns |= DS5_BTN_R2_DIG;
  if (gp->buttons & BUTTON_THUMB_L) btns |= DS5_BTN_L3;
  if (gp->buttons & BUTTON_THUMB_R) btns |= DS5_BTN_R3;
  if (gp->dpad & DPAD_UP) btns |= DS5_BTN_UP;
  if (gp->dpad & DPAD_DOWN) btns |= DS5_BTN_DOWN;
  if (gp->dpad & DPAD_LEFT) btns |= DS5_BTN_LEFT;
  if (gp->dpad & DPAD_RIGHT) btns |= DS5_BTN_RIGHT;
  if (gp->misc_buttons & MISC_BUTTON_SELECT) btns |= DS5_BTN_CREATE;
  if (gp->misc_buttons & MISC_BUTTON_START) btns |= DS5_BTN_OPTIONS;

  g_raw_status.bt_connected = true;
  g_raw_status.lx = clamp_i16(gp->axis_x, -512, 512);
  g_raw_status.ly = clamp_i16(-gp->axis_y, -512, 512);  // Bluepad32 推前为负，反转为推前为正
  g_raw_status.rx = clamp_i16(gp->axis_rx, -512, 512);
  g_raw_status.ry = clamp_i16(-gp->axis_ry, -512, 512);
  g_raw_status.l2 = (uint16_t)clamp_i16(gp->brake, 0, 1023);
  g_raw_status.r2 = (uint16_t)clamp_i16(gp->throttle, 0, 1023);
  g_raw_status.buttons = btns;
  g_raw_status.battery = ctl->battery;

  ds5_keymap_apply(&g_active_keymap, g_raw_status.lx, g_raw_status.ly, g_raw_status.rx,
                   g_raw_status.ry, g_raw_status.l2, g_raw_status.r2, g_raw_status.buttons, true,
                   g_raw_status.battery, &g_latest_cmd);
}

static const uni_property_t* bridge_get_property(uni_property_idx_t idx) {
  (void)idx;
  return NULL;
}

static void bridge_on_oob_event(uni_platform_oob_event_t event, void* data) {
  (void)event;
  (void)data;
}

static struct uni_platform* get_bridge_platform(void) {
  static struct uni_platform plat = {
      .name = "mc02_ds5_bridge",
      .init = bridge_init,
      .on_init_complete = bridge_on_init_complete,
      .on_device_discovered = bridge_on_device_discovered,
      .on_device_connected = bridge_on_device_connected,
      .on_device_disconnected = bridge_on_device_disconnected,
      .on_device_ready = bridge_on_device_ready,
      .on_gamepad_data = NULL,
      .on_controller_data = bridge_on_controller_data,
      .get_property = bridge_get_property,
      .on_oob_event = bridge_on_oob_event,
  };
  return &plat;
}

static void init_unique_node_name(void) {
  pico_unique_board_id_t uid;
  pico_get_unique_board_id(&uid);
  const uint8_t b0 = uid.id[PICO_UNIQUE_BOARD_ID_SIZE_BYTES - 2];
  const uint8_t b1 = uid.id[PICO_UNIQUE_BOARD_ID_SIZE_BYTES - 1];
  snprintf(g_node_name, sizeof(g_node_name), "MC02-RL-%02X%02X", (unsigned)b0, (unsigned)b1);
}

int main(void) {
  stdio_init_all();
  init_unique_node_name();

  uart_init(BRIDGE_UART_ID, DS5_REMOTE_BAUDRATE);
  gpio_set_function(BRIDGE_UART_TX_PIN, GPIO_FUNC_UART);
  gpio_set_function(BRIDGE_UART_RX_PIN, GPIO_FUNC_UART);
  uart_set_format(BRIDGE_UART_ID, 8, 1, UART_PARITY_NONE);
  uart_set_fifo_enabled(BRIDGE_UART_ID, true);
  irq_set_exclusive_handler(UART0_IRQ, &on_uart0_rx_irq);
  irq_set_enabled(UART0_IRQ, true);
  uart_set_irq_enables(BRIDGE_UART_ID, true, false);

  if (cyw43_arch_init()) {
    return -1;
  }
  cyw43_arch_gpio_put(CYW43_WL_GPIO_LED_PIN, 1);

  wifi_udp_bridge_init(g_node_name, BRIDGE_WIFI_PASSWORD, &on_wireless_app_cmd,
                       &on_wireless_hello, &on_wireless_keymap_cfg, &on_wireless_virtual_cmd);

  uni_platform_set_custom(get_bridge_platform());
  uni_init(0, NULL);
  btstack_run_loop_execute();
  return 0;
}
