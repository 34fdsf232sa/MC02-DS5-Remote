cmake_minimum_required(VERSION 3.13)

if(NOT DEFINED PICO_BOARD)
  set(PICO_BOARD "pico2_w") # 也可传 -DPICO_BOARD=pico_w
endif()

if(NOT DEFINED ENV{BLUEPAD32_ROOT} AND NOT DEFINED BLUEPAD32_ROOT)
  message(FATAL_ERROR "请指定 BLUEPAD32_ROOT（指向 bluepad32 仓库根目录）")
endif()
if(NOT DEFINED BLUEPAD32_ROOT)
  set(BLUEPAD32_ROOT $ENV{BLUEPAD32_ROOT})
endif()

if(EXISTS "${BLUEPAD32_ROOT}/external/btstack/src")
  set(BTSTACK_ROOT ${BLUEPAD32_ROOT}/external/btstack)
  set(PICO_BTSTACK_PATH ${BTSTACK_ROOT})
  if(EXISTS "${BTSTACK_ROOT}/src/hci_event_builder.c")
    set(BTSTACK_MISSING_SOURCES ${BTSTACK_ROOT}/src/hci_event_builder.c)
  endif()
else()
  set(BTSTACK_ROOT $ENV{PICO_SDK_PATH}/lib/btstack)
endif()
include($ENV{PICO_SDK_PATH}/external/pico_sdk_import.cmake)

project(mc02_ds5_pico_bridge C CXX ASM)
set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)

pico_sdk_init()

set(BTSTACK_DHCP_SERVER_DIR ${BTSTACK_ROOT}/3rd-party/lwip/dhcp-server)
if(NOT EXISTS "${BTSTACK_DHCP_SERVER_DIR}/dhserver.c")
  set(BTSTACK_DHCP_SERVER_DIR $ENV{PICO_SDK_PATH}/lib/btstack/3rd-party/lwip/dhcp-server)
endif()

add_executable(${PROJECT_NAME}
  src/main.c
  src/keymap.c
  src/wifi_udp_bridge.c
  src/ble_gatt_bridge.c
  ${BTSTACK_DHCP_SERVER_DIR}/dhserver.c
  ${BTSTACK_MISSING_SOURCES}
)

target_include_directories(${PROJECT_NAME} PRIVATE
  src
  ${CMAKE_CURRENT_LIST_DIR}/../../protocol/include
  ${BTSTACK_DHCP_SERVER_DIR}
  ${BLUEPAD32_ROOT}/src/components/bluepad32/include
  ${BTSTACK_ROOT}/3rd-party/bluedroid/encoder/include
  ${BTSTACK_ROOT}/3rd-party/bluedroid/decoder/include
  ${BTSTACK_ROOT}/src
)

include_directories(${CMAKE_CURRENT_LIST_DIR}/src)

add_subdirectory(${BLUEPAD32_ROOT}/src/components/bluepad32 libbluepad32)

# Bluepad32 默认链接 pico_cyw43_arch_none (CYW43_LWIP=0)。
# 为启用 Pico 2 W Wi-Fi SoftAP + lwIP UDP 并与 Classic BT (DS5) + BLE GATT 共存，
# 统一替换为同异步上下文的 pico_cyw43_arch_lwip_threadsafe_background。
get_target_property(_bp32_libs bluepad32 LINK_LIBRARIES)
if(_bp32_libs)
  list(REMOVE_ITEM _bp32_libs pico_cyw43_arch_none)
  set_target_properties(bluepad32 PROPERTIES LINK_LIBRARIES "${_bp32_libs}")
endif()
get_target_property(_bp32_iface_libs bluepad32 INTERFACE_LINK_LIBRARIES)
if(_bp32_iface_libs)
  list(REMOVE_ITEM _bp32_iface_libs pico_cyw43_arch_none)
  set_target_properties(bluepad32 PROPERTIES INTERFACE_LINK_LIBRARIES "${_bp32_iface_libs}")
endif()
target_include_directories(bluepad32 PUBLIC ${CMAKE_CURRENT_LIST_DIR}/src)
target_link_libraries(bluepad32 pico_cyw43_arch_lwip_threadsafe_background)

target_link_libraries(${PROJECT_NAME} PUBLIC
  pico_stdlib
  pico_unique_id
  hardware_uart
  hardware_irq
  hardware_flash
  hardware_sync
  pico_cyw43_arch_lwip_threadsafe_background
  pico_btstack_ble
  pico_btstack_classic
  pico_btstack_cyw43
  bluepad32
)

pico_enable_stdio_usb(${PROJECT_NAME} 1)
pico_enable_stdio_uart(${PROJECT_NAME} 0)
pico_add_extra_outputs(${PROJECT_NAME})
