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
  set(BTSTACK_ROOT ${PICO_SDK_PATH}/lib/btstack)
endif()
include($ENV{PICO_SDK_PATH}/external/pico_sdk_import.cmake)

project(mc02_ds5_pico_bridge C CXX ASM)
set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)

pico_sdk_init()

add_executable(${PROJECT_NAME}
  src/main.c
  ${BTSTACK_MISSING_SOURCES}
)

target_include_directories(${PROJECT_NAME} PRIVATE
  src
  ${CMAKE_CURRENT_LIST_DIR}/../../protocol/include
  ${BLUEPAD32_ROOT}/src/components/bluepad32/include
  ${BTSTACK_ROOT}/3rd-party/bluedroid/encoder/include
  ${BTSTACK_ROOT}/3rd-party/bluedroid/decoder/include
  ${BTSTACK_ROOT}/src
)

include_directories(${PROJECT_NAME} src)

target_link_libraries(${PROJECT_NAME} PUBLIC
  pico_stdlib
  hardware_uart
  pico_cyw43_arch_none
  pico_btstack_classic
  pico_btstack_cyw43
  bluepad32
)

add_subdirectory(${BLUEPAD32_ROOT}/src/components/bluepad32 libbluepad32)

pico_enable_stdio_usb(${PROJECT_NAME} 1)
pico_enable_stdio_uart(${PROJECT_NAME} 0)
pico_add_extra_outputs(${PROJECT_NAME})
