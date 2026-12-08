// Pico W / Pico 2 W -> DM-MC02 DualSense 蓝牙转串口桥固件骨架
// 接线：GP0 (UART0 TX) -> MC02 UART7/10 RX, GP1 (UART0 RX) -> MC02 UART7/10 TX

#include <btstack_run_loop.h>
#include <hardware/gpio.h>
#include <hardware/uart.h>
#include <pico/cyw43_arch.h>
#include <pico/stdlib.h>
#include <stdio.h>
#include <string.h>
#include <uni.h>

#include "ds5_remote/protocol.h"
#include "sdkconfig.h"

#define BRIDGE_UART_ID uart0
#define BRIDGE_UART_TX_PIN 0
#define BRIDGE_UART_RX_PIN 1
#define BRIDGE_TX_PERIOD_MS 10

static uni_hid_device_t* g_active_dev = NULL;
static ds5_cmd_frame_t g_latest_cmd;
static uint8_t g_tx_seq = 0;
static uint32_t g_tx_frames = 0;
static uint32_t g_rx_fb_frames = 0;
static uint32_t g_rx_fb_bytes = 0;
static btstack_timer_source_t g_uart_timer;

static int16_t clamp_i16(int32_t v, int16_t lo, int16_t hi) {
  if (v < lo) return lo;
  if (v > hi) return hi;
  return (int16_t)v;
}

static void reset_cmd_neutral(ds5_cmd_frame_t* f) {
  memset(f, 0, sizeof(*f));
  f->sof0 = DS5_REMOTE_SOF0;
  f->sof1 = DS5_REMOTE_SOF1;
  f->msg_type = DS5_MSG_CMD_UP;
}

static void poll_mc02_feedback(void) {
  static uint8_t rx_buf[sizeof(ds5_feedback_frame_t)];
  static size_t idx = 0;

  while (uart_is_readable(BRIDGE_UART_ID)) {
    uint8_t byte = (uint8_t)uart_getc(BRIDGE_UART_ID);
    ++g_rx_fb_bytes;
    if (idx == 0 && byte != DS5_REMOTE_SOF0) continue;
    if (idx == 1 && byte != DS5_REMOTE_SOF1) {
      idx = (byte == DS5_REMOTE_SOF0) ? 1 : 0;
      continue;
    }
    rx_buf[idx++] = byte;
    if (idx == sizeof(ds5_feedback_frame_t)) {
      ds5_feedback_frame_t fb;
      memcpy(&fb, rx_buf, sizeof(fb));
      idx = 0;
      uint16_t crc = ds5_crc16_ccitt(rx_buf, sizeof(fb) - sizeof(uint16_t));
      if (fb.msg_type == DS5_MSG_FEEDBACK_DOWN && crc == fb.crc16) {
        ++g_rx_fb_frames;
        if (g_active_dev != NULL) {
          if (g_active_dev->report_parser.set_lightbar_color) {
            g_active_dev->report_parser.set_lightbar_color(g_active_dev, fb.led_r, fb.led_g, fb.led_b);
          }
          if ((fb.rumble_weak > 0 || fb.rumble_strong > 0) &&
              g_active_dev->report_parser.play_dual_rumble) {
            g_active_dev->report_parser.play_dual_rumble(g_active_dev, 0, 120, fb.rumble_weak,
                                                         fb.rumble_strong);
          }
        }
      }
    }
  }
}

static void uart_timer_handler(btstack_timer_source_t* ts) {
  ds5_cmd_frame_t tx = g_latest_cmd;
  if (g_active_dev == NULL) {
    reset_cmd_neutral(&tx);
  }
  tx.sof0 = DS5_REMOTE_SOF0;
  tx.sof1 = DS5_REMOTE_SOF1;
  tx.msg_type = DS5_MSG_CMD_UP;
  tx.seq = g_tx_seq++;
  tx.crc16 = ds5_crc16_ccitt((const uint8_t*)&tx, sizeof(tx) - sizeof(uint16_t));

  uart_write_blocking(BRIDGE_UART_ID, (const uint8_t*)&tx, sizeof(tx));
  ++g_tx_frames;
  poll_mc02_feedback();

  if ((g_tx_frames % 100u) == 0u) {
    printf("[pico_bridge] tx=%lu rx_fb=%lu (rx_bytes=%lu) bt=%d\n",
           (unsigned long)g_tx_frames, (unsigned long)g_rx_fb_frames,
           (unsigned long)g_rx_fb_bytes, g_active_dev != NULL ? 1 : 0);
  }

  btstack_run_loop_set_timer(ts, BRIDGE_TX_PERIOD_MS);
  btstack_run_loop_add_timer(ts);
}

static void bridge_init(int argc, const char** argv) {
  (void)argc;
  (void)argv;
  reset_cmd_neutral(&g_latest_cmd);
}

static void bridge_on_init_complete(void) {
  uni_bt_start_scanning_and_autoconnect_unsafe();
  cyw43_arch_gpio_put(CYW43_WL_GPIO_LED_PIN, 0);

  g_uart_timer.process = &uart_timer_handler;
  btstack_run_loop_set_timer(&g_uart_timer, BRIDGE_TX_PERIOD_MS);
  btstack_run_loop_add_timer(&g_uart_timer);
}

static uni_error_t bridge_on_device_discovered(bd_addr_t addr, const char* name, uint16_t cod,
                                               uint8_t rssi) {
  (void)addr;
  (void)name;
  (void)cod;
  (void)rssi;
  // TODO: 实车部署时在此处填入本车专属 DS5 的 bd_addr 白名单校验
  return UNI_ERROR_SUCCESS;
}

static void bridge_on_device_connected(uni_hid_device_t* d) {
  g_active_dev = d;
  cyw43_arch_gpio_put(CYW43_WL_GPIO_LED_PIN, 1);
}

static void bridge_on_device_disconnected(uni_hid_device_t* d) {
  if (g_active_dev == d) {
    g_active_dev = NULL;
    reset_cmd_neutral(&g_latest_cmd);
    cyw43_arch_gpio_put(CYW43_WL_GPIO_LED_PIN, 0);
  }
}

static uni_error_t bridge_on_device_ready(uni_hid_device_t* d) {
  if (d->report_parser.set_lightbar_color) {
    d->report_parser.set_lightbar_color(d, 0, 180, 255);
  }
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

  g_latest_cmd.lx = clamp_i16(gp->axis_x, -512, 512);
  g_latest_cmd.ly = clamp_i16(-gp->axis_y, -512, 512);  // Bluepad32 推前为负，反转为推前为正
  g_latest_cmd.rx = clamp_i16(gp->axis_rx, -512, 512);
  g_latest_cmd.ry = clamp_i16(-gp->axis_ry, -512, 512);
  g_latest_cmd.l2 = (uint16_t)clamp_i16(gp->brake, 0, 1023);
  g_latest_cmd.r2 = (uint16_t)clamp_i16(gp->throttle, 0, 1023);
  g_latest_cmd.buttons = btns;
  g_latest_cmd.battery = ctl->battery;
  g_latest_cmd.flags = DS5_FLAG_BT_CONNECTED | ((btns & DS5_BTN_L1) ? DS5_FLAG_DEADMAN_EN : 0u);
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

int main(void) {
  stdio_init_all();

  uart_init(BRIDGE_UART_ID, DS5_REMOTE_BAUDRATE);
  gpio_set_function(BRIDGE_UART_TX_PIN, GPIO_FUNC_UART);
  gpio_set_function(BRIDGE_UART_RX_PIN, GPIO_FUNC_UART);
  uart_set_format(BRIDGE_UART_ID, 8, 1, UART_PARITY_NONE);
  uart_set_fifo_enabled(BRIDGE_UART_ID, true);

  if (cyw43_arch_init()) {
    return -1;
  }
  cyw43_arch_gpio_put(CYW43_WL_GPIO_LED_PIN, 1);

  uni_platform_set_custom(get_bridge_platform());
  uni_init(0, NULL);
  btstack_run_loop_execute();
  return 0;
}
