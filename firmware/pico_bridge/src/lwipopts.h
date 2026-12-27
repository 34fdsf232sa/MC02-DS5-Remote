#ifndef PICO_BRIDGE_LWIPOPTS_H
#define PICO_BRIDGE_LWIPOPTS_H

// Pico 2 W SoftAP + DHCP Server + 50 Hz UDP 遥测桥裸机 lwIP 配置 (NO_SYS=1)
#define NO_SYS                      1
#define LWIP_SOCKET                 0
#define LWIP_NETCONN                0
#define LWIP_NETIF_API              0
#define SYS_LIGHTWEIGHT_PROT        0

#define MEM_LIBC_MALLOC             0
#define MEM_ALIGNMENT               4
#define MEM_SIZE                    (48 * 1024)
#define MEMP_NUM_PBUF               48
#define MEMP_NUM_UDP_PCB            8
#define MEMP_NUM_TCP_PCB            6
#define MEMP_NUM_ARP_QUEUE          10
#define PBUF_POOL_SIZE              48

#define LWIP_IPV4                   1
#define LWIP_ARP                    1
#define LWIP_ETHERNET               1
#define LWIP_ICMP                   1
#define LWIP_RAW                    1
#define LWIP_UDP                    1
#define LWIP_TCP                    1
#define LWIP_DHCP                   1
#define LWIP_DNS                    1
#define LWIP_IGMP                   0

#define LWIP_NETIF_HOSTNAME         1
#define LWIP_NETIF_STATUS_CALLBACK  1
#define LWIP_NETIF_LINK_CALLBACK    1
#define LWIP_CHKSUM_ALGORITHM       3
#define ETH_PAD_SIZE                0

#endif  // PICO_BRIDGE_LWIPOPTS_H
