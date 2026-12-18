#include "wifi_udp_bridge.h"

#include <pico/cyw43_arch.h>
#include <pico/stdlib.h>
#include <stdio.h>
#include <string.h>

#include "dhserver.h"
#include "lwip/ip4_addr.h"
#include "lwip/netif.h"
#include "lwip/pbuf.h"
#include "lwip/udp.h"

#define WIFI_MAX_SUBSCRIBERS 4
#define WIFI_SUBSCRIBER_TTL_MS 6000u

typedef struct {
  bool active;
  ip_addr_t addr;
  uint16_t port;
  uint32_t last_seen_ms;
} udp_subscriber_t;

static struct udp_pcb* g_udp_pcb = NULL;
static udp_subscriber_t g_subs[WIFI_MAX_SUBSCRIBERS];
static wifi_virtual_cmd_cb_t g_on_virtual_cmd = NULL;
static wifi_app_cmd_cb_t g_on_cmd = NULL;
static wifi_app_hello_cb_t g_on_hello = NULL;
static wifi_keymap_cfg_cb_t g_on_keymap = NULL;
static bool g_ap_up = false;

static dhcp_entry_t g_dhcp_entries[8] = {
    {{0}, {192, 168, 4, 100}, {255, 255, 255, 0}, 24 * 60 * 60},
    {{0}, {192, 168, 4, 101}, {255, 255, 255, 0}, 24 * 60 * 60},
    {{0}, {192, 168, 4, 102}, {255, 255, 255, 0}, 24 * 60 * 60},
    {{0}, {192, 168, 4, 103}, {255, 255, 255, 0}, 24 * 60 * 60},
    {{0}, {192, 168, 4, 104}, {255, 255, 255, 0}, 24 * 60 * 60},
    {{0}, {192, 168, 4, 105}, {255, 255, 255, 0}, 24 * 60 * 60},
    {{0}, {192, 168, 4, 106}, {255, 255, 255, 0}, 24 * 60 * 60},
    {{0}, {192, 168, 4, 107}, {255, 255, 255, 0}, 24 * 60 * 60},
};

static dhcp_config_t g_dhcp_config = {
    .addr = {192, 168, 4, 1},
    .port = 67,
    .dns = {192, 168, 4, 1},
    .domain = "mc02.local",
    .num_entry = 8,
    .entries = g_dhcp_entries,
};

static uint32_t now_ms_u32(void) { return to_ms_since_boot(get_absolute_time()); }

static void touch_subscriber(const ip_addr_t* addr, uint16_t port, uint32_t now_ms) {
  int oldest_slot = 0;
  uint32_t oldest_age = 0;

  for (int i = 0; i < WIFI_MAX_SUBSCRIBERS; ++i) {
    if (g_subs[i].active && ip_addr_cmp(&g_subs[i].addr, addr) && g_subs[i].port == port) {
      g_subs[i].last_seen_ms = now_ms;
      return;
    }
  }
  for (int i = 0; i < WIFI_MAX_SUBSCRIBERS; ++i) {
    if (!g_subs[i].active || (now_ms - g_subs[i].last_seen_ms) > WIFI_SUBSCRIBER_TTL_MS) {
      g_subs[i].active = true;
      ip_addr_copy(g_subs[i].addr, *addr);
      g_subs[i].port = port;
      g_subs[i].last_seen_ms = now_ms;
      return;
    }
    uint32_t age = now_ms - g_subs[i].last_seen_ms;
    if (age >= oldest_age) {
      oldest_age = age;
      oldest_slot = i;
    }
  }
  g_subs[oldest_slot].active = true;
  ip_addr_copy(g_subs[oldest_slot].addr, *addr);
  g_subs[oldest_slot].port = port;
  g_subs[oldest_slot].last_seen_ms = now_ms;
}

static void on_udp_recv(void* arg, struct udp_pcb* pcb, struct pbuf* p, const ip_addr_t* addr,
                        u16_t port) {
  (void)arg;
  (void)pcb;
  if (p == NULL) return;

  uint8_t buf[160];
  const uint16_t copy_len = p->tot_len < sizeof(buf) ? p->tot_len : (uint16_t)sizeof(buf);
  pbuf_copy_partial(p, buf, copy_len, 0);
  pbuf_free(p);

  if (copy_len < 8u || buf[0] != DS5_REMOTE_SOF0 || buf[1] != DS5_REMOTE_SOF1) {
    return;
  }

  const uint8_t msg_type = buf[2];
  const size_t expected = ds5_expected_frame_size(msg_type);
  if (expected == 0u || copy_len < expected) {
    return;
  }

  uint16_t wire_crc = 0;
  memcpy(&wire_crc, &buf[expected - sizeof(uint16_t)], sizeof(wire_crc));
  const uint16_t calc_crc = ds5_crc16_ccitt(buf, expected - sizeof(uint16_t));
  if (wire_crc != calc_crc) {
    return;
  }

  const uint32_t now_ms = now_ms_u32();
  if (msg_type == DS5_MSG_APP_HELLO) {
    ds5_app_hello_frame_t hello;
    memcpy(&hello, buf, sizeof(hello));
    if ((hello.client_caps & 0x01u) != 0u && addr != NULL) {
      touch_subscriber(addr, port, now_ms);
    }
    if (g_on_hello != NULL) {
      g_on_hello();
    }
  } else if (msg_type == DS5_MSG_CMD_UP && copy_len == sizeof(ds5_cmd_frame_t)) {
    if (addr != NULL) {
      touch_subscriber(addr, port, now_ms);
    }
    ds5_cmd_frame_t cmd;
    memcpy(&cmd, buf, sizeof(cmd));
    if (g_on_virtual_cmd != NULL) {
      g_on_virtual_cmd(&cmd);
    }
  } else if (msg_type == DS5_MSG_APP_CMD_UP) {
    if (addr != NULL) {
      touch_subscriber(addr, port, now_ms);
    }
    ds5_app_cmd_frame_t cmd;
    memcpy(&cmd, buf, sizeof(cmd));
    if (g_on_cmd != NULL) {
      g_on_cmd(&cmd);
    }
  } else if (msg_type == DS5_MSG_KEYMAP_CFG_UP) {
    if (addr != NULL) {
      touch_subscriber(addr, port, now_ms);
    }
    ds5_keymap_frame_t cfg;
    memcpy(&cfg, buf, sizeof(cfg));
    if (g_on_keymap != NULL) {
      g_on_keymap(&cfg);
    }
  }
}

bool wifi_udp_bridge_init(const char* ssid, const char* password, wifi_app_cmd_cb_t on_cmd,
                          wifi_app_hello_cb_t on_hello, wifi_keymap_cfg_cb_t on_keymap,
                          wifi_virtual_cmd_cb_t on_virtual_cmd) {
  memset(g_subs, 0, sizeof(g_subs));
  g_on_cmd = on_cmd;
  g_on_virtual_cmd = on_virtual_cmd;
  g_on_hello = on_hello;
  g_on_keymap = on_keymap;

  cyw43_arch_enable_ap_mode(ssid, password, CYW43_AUTH_WPA2_AES_PSK);

  cyw43_arch_lwip_begin();
  ip4_addr_t ip, mask, gw;
  IP4_ADDR(&ip, 192, 168, 4, 1);
  IP4_ADDR(&mask, 255, 255, 255, 0);
  IP4_ADDR(&gw, 192, 168, 4, 1);
  netif_set_addr(&cyw43_state.netif[CYW43_ITF_AP], &ip, &mask, &gw);
  netif_set_up(&cyw43_state.netif[CYW43_ITF_AP]);

  const err_t dhcp_err = dhserv_init(&g_dhcp_config);
  g_udp_pcb = udp_new_ip_type(IPADDR_TYPE_V4);
  err_t bind_err = ERR_MEM;
  if (g_udp_pcb != NULL) {
    ip_set_option(g_udp_pcb, SOF_BROADCAST);
    bind_err = udp_bind(g_udp_pcb, IP4_ADDR_ANY, DS5_BRIDGE_UDP_PORT);
    if (bind_err == ERR_OK) {
      udp_recv(g_udp_pcb, on_udp_recv, NULL);
    }
  }
  cyw43_arch_lwip_end();

  g_ap_up = (dhcp_err == ERR_OK) && (g_udp_pcb != NULL) && (bind_err == ERR_OK);
  printf("[wifi_ap] ssid=%s ip=192.168.4.1:%d dhcp=%d udp=%d\n", ssid, DS5_BRIDGE_UDP_PORT,
         (int)dhcp_err, (int)bind_err);
  return g_ap_up;
}

bool wifi_udp_bridge_is_up(void) { return g_ap_up; }

uint8_t wifi_udp_bridge_client_count(uint32_t now_ms) {
  uint8_t count = 0;
  for (int i = 0; i < WIFI_MAX_SUBSCRIBERS; ++i) {
    if (g_subs[i].active) {
      if ((now_ms - g_subs[i].last_seen_ms) <= WIFI_SUBSCRIBER_TTL_MS) {
        ++count;
      } else {
        g_subs[i].active = false;
      }
    }
  }
  return count;
}

void wifi_udp_bridge_broadcast(const uint8_t* data, size_t len, uint32_t now_ms) {
  if (!g_ap_up || g_udp_pcb == NULL || data == NULL || len == 0u) return;

  bool any_active = false;
  for (int i = 0; i < WIFI_MAX_SUBSCRIBERS; ++i) {
    if (g_subs[i].active) {
      if ((now_ms - g_subs[i].last_seen_ms) <= WIFI_SUBSCRIBER_TTL_MS) {
        any_active = true;
      } else {
        g_subs[i].active = false;
      }
    }
  }
  if (!any_active) return;

  cyw43_arch_lwip_begin();
  for (int i = 0; i < WIFI_MAX_SUBSCRIBERS; ++i) {
    if (!g_subs[i].active) continue;
    struct pbuf* p = pbuf_alloc(PBUF_TRANSPORT, (u16_t)len, PBUF_RAM);
    if (p != NULL) {
      memcpy(p->payload, data, len);
      udp_sendto(g_udp_pcb, p, &g_subs[i].addr, g_subs[i].port);
      pbuf_free(p);
    }
  }
  cyw43_arch_lwip_end();
}
