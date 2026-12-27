#include "wifi_udp_bridge.h"

#include <pico/cyw43_arch.h>
#include <pico/stdlib.h>
#include <stdio.h>
#include <string.h>

#include "dhserver.h"
#include "lwip/ip4_addr.h"
#include "lwip/netif.h"
#include "lwip/pbuf.h"
#include "lwip/tcp.h"
#include "lwip/udp.h"

#define WIFI_MAX_SUBSCRIBERS 4
#define WIFI_SUBSCRIBER_TTL_MS 15000u

typedef struct {
  bool active;
  ip_addr_t addr;
  uint16_t port;
  uint32_t last_seen_ms;
} udp_subscriber_t;

static struct udp_pcb* g_udp_pcb = NULL;
static struct tcp_pcb* g_cli_tcp_listen = NULL;
static struct tcp_pcb* g_cli_tcp_client = NULL;
static uint8_t g_cli_tcp_seq = 0;
static udp_subscriber_t g_subs[WIFI_MAX_SUBSCRIBERS];
static wifi_virtual_cmd_cb_t g_on_virtual_cmd = NULL;
static wifi_app_cmd_cb_t g_on_cmd = NULL;
static wifi_app_hello_cb_t g_on_hello = NULL;
static wifi_keymap_cfg_cb_t g_on_keymap = NULL;
static wifi_cli_tx_cb_t g_on_cli_tx = NULL;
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
  } else if (msg_type == DS5_MSG_CLI_TX_UP) {
    ds5_cli_tx_frame_t cli;
    memcpy(&cli, buf, sizeof(cli));
    if (cli.len > sizeof(cli.data)) {
      return;
    }
    if (addr != NULL) {
      touch_subscriber(addr, port, now_ms);
    }
    if (g_on_cli_tx != NULL) {
      g_on_cli_tx(&cli);
    }
  }
}

static void on_cli_tcp_err(void* arg, err_t err) {
  (void)arg;
  (void)err;
  // lwIP has already freed the PCB when err callback fires.
  g_cli_tcp_client = NULL;
}

static err_t on_cli_tcp_recv(void* arg, struct tcp_pcb* tpcb, struct pbuf* p, err_t err) {
  (void)arg;
  if (err != ERR_OK || p == NULL) {
    if (p != NULL) pbuf_free(p);
    if (g_cli_tcp_client == tpcb) {
      g_cli_tcp_client = NULL;
    }
    tcp_arg(tpcb, NULL);
    tcp_recv(tpcb, NULL);
    tcp_err(tpcb, NULL);
    tcp_close(tpcb);
    return ERR_OK;
  }

  tcp_recved(tpcb, p->tot_len);
  if (g_on_cli_tx != NULL) {
    uint16_t offset = 0;
    while (offset < p->tot_len) {
      ds5_cli_tx_frame_t cli;
      memset(&cli, 0, sizeof(cli));
      const uint16_t rem = (uint16_t)(p->tot_len - offset);
      const uint16_t chunk = rem < sizeof(cli.data) ? rem : (uint16_t)sizeof(cli.data);
      pbuf_copy_partial(p, cli.data, chunk, offset);
      cli.sof0 = DS5_REMOTE_SOF0;
      cli.sof1 = DS5_REMOTE_SOF1;
      cli.msg_type = DS5_MSG_CLI_TX_UP;
      cli.seq = g_cli_tcp_seq++;
      cli.len = (uint8_t)chunk;
      cli.crc16 = ds5_crc16_ccitt((const uint8_t*)&cli, sizeof(cli) - sizeof(uint16_t));
      g_on_cli_tx(&cli);
      offset = (uint16_t)(offset + chunk);
    }
  }
  pbuf_free(p);
  return ERR_OK;
}

static err_t on_cli_tcp_accept(void* arg, struct tcp_pcb* newpcb, err_t err) {
  (void)arg;
  if (err != ERR_OK || newpcb == NULL) return ERR_VAL;
  if (g_cli_tcp_client != NULL) {
    tcp_abort(newpcb);
    return ERR_ABRT;
  }
  g_cli_tcp_client = newpcb;
  tcp_nagle_disable(newpcb);
  tcp_arg(newpcb, NULL);
  tcp_recv(newpcb, on_cli_tcp_recv);
  tcp_err(newpcb, on_cli_tcp_err);
  return ERR_OK;
}

bool wifi_udp_bridge_init(const char* ssid, const char* password, wifi_app_cmd_cb_t on_cmd,
                          wifi_app_hello_cb_t on_hello, wifi_keymap_cfg_cb_t on_keymap,
                          wifi_virtual_cmd_cb_t on_virtual_cmd, wifi_cli_tx_cb_t on_cli_tx) {
  memset(g_subs, 0, sizeof(g_subs));
  g_on_cmd = on_cmd;
  g_on_virtual_cmd = on_virtual_cmd;
  g_on_hello = on_hello;
  g_on_keymap = on_keymap;
  g_on_cli_tx = on_cli_tx;

  cyw43_arch_enable_ap_mode(ssid, password, CYW43_AUTH_WPA2_AES_PSK);
  // Disable CYW43439 power-save to avoid SoftAP stalls & STA-to-STA RTT spikes under BT/BLE/UDP load.
  // CYW43439 SoftAP keeps ap_isolate=0 by default, allowing STA-to-STA HTTP (phone <-> WPM-PRO-V2).
#ifdef CYW43_NONE_PM
  const int pm_err = cyw43_wifi_pm(&cyw43_state, CYW43_NONE_PM);
#else
  const int pm_err = cyw43_wifi_pm(
      &cyw43_state, cyw43_pm_value(CYW43_NO_POWERSAVE_MODE, 200, 1, 1, 10));
#endif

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

  err_t cli_tcp_err = ERR_MEM;
  struct tcp_pcb* listen_pcb = tcp_new_ip_type(IPADDR_TYPE_V4);
  if (listen_pcb != NULL) {
    cli_tcp_err = tcp_bind(listen_pcb, IP4_ADDR_ANY, DS5_BRIDGE_CLI_TCP_PORT);
    if (cli_tcp_err == ERR_OK) {
      g_cli_tcp_listen = tcp_listen_with_backlog(listen_pcb, 1);
      if (g_cli_tcp_listen != NULL) {
        tcp_accept(g_cli_tcp_listen, on_cli_tcp_accept);
      } else {
        cli_tcp_err = ERR_MEM;
      }
    } else {
      tcp_close(listen_pcb);
    }
  }
  cyw43_arch_lwip_end();

  g_ap_up = (dhcp_err == ERR_OK) && (g_udp_pcb != NULL) && (bind_err == ERR_OK);
  printf("[wifi_ap] ssid=%s ip=192.168.4.1:%d cli_tcp=%d(%d) pm=%d dhcp=%d udp=%d\n", ssid,
         DS5_BRIDGE_UDP_PORT, DS5_BRIDGE_CLI_TCP_PORT, (int)cli_tcp_err, pm_err, (int)dhcp_err,
         (int)bind_err);
  return g_ap_up;
}

bool wifi_udp_bridge_is_up(void) { return g_ap_up; }

uint8_t wifi_udp_bridge_client_count(uint32_t now_ms) {
  uint8_t count = 0;
  cyw43_arch_lwip_begin();
  for (int i = 0; i < WIFI_MAX_SUBSCRIBERS; ++i) {
    if (g_subs[i].active) {
      if ((now_ms - g_subs[i].last_seen_ms) <= WIFI_SUBSCRIBER_TTL_MS) {
        ++count;
      } else {
        g_subs[i].active = false;
      }
    }
  }
  cyw43_arch_lwip_end();
  return count;
}

void wifi_udp_bridge_broadcast(const uint8_t* data, size_t len, uint32_t now_ms) {
  if (!g_ap_up || g_udp_pcb == NULL || data == NULL || len == 0u) return;

  cyw43_arch_lwip_begin();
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
  if (!any_active) {
    cyw43_arch_lwip_end();
    return;
  }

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

void wifi_udp_bridge_tcp_cli_send(const uint8_t* data, size_t len) {
  if (!g_ap_up || data == NULL || len == 0u) return;
  cyw43_arch_lwip_begin();
  if (g_cli_tcp_client != NULL && tcp_sndbuf(g_cli_tcp_client) >= len) {
    if (tcp_write(g_cli_tcp_client, data, (u16_t)len, TCP_WRITE_FLAG_COPY) == ERR_OK) {
      tcp_output(g_cli_tcp_client);
    }
  }
  cyw43_arch_lwip_end();
}
