# MC02-DS5-Remote

基于 **Raspberry Pi Pico W / Pico 2 W (Bluepad32 + CYW43 Wi-Fi SoftAP + BLE GATT)**、**达妙 DM-MC02 (STM32H723VGT6)** 与 **Android 配套调参/校准应用** 的三模无线遥控与实时遥测系统。

适用车型（共用同一份 Pico 2 W 桥接固件，MC02 端按车型映射）：
1. **串联/闭链轮腿步兵 (`MC02-Infantry` `feat/rl-chassis-balance-v1`)**：500 Hz 平衡内环 + 50 Hz X-CUBE-AI 双模型推理 + 50 Hz 姿态/多连杆实时遥测 + 首次装车五步校准向导
2. **过洞折叠云台全向轮**（折叠状态机锁死云台输入与小陀螺，堵转限位保护）
3. **普通全向轮重装**（斜坡加减速、功率限制，失控斜坡减速至零）

---

## 一、三模无线系统架构

```text
DualSense (DS5) ──Classic BT (100Hz HID)──┐
                                          ▼
Android 调参台 ◄──Wi-Fi SoftAP UDP 14550──► Pico 2 W (RP2350 + CYW43439)
  (校准/3D姿态/ ◄──BLE GATT NUS (MTU 247)──►   │  ▲
   60fps示波器)          UART0 921600 8N1      │  │ 50Hz 0x81 灯条/震动 + 50Hz 0x82 84B 全状态遥测
                        (100Hz 0x01 + 0x02)    ▼  │ + 0x83 校准应答 ACK
                                        达妙 DM-MC02 (UART7 / UART10)
                                               │
                                 FDCAN1 / FDCAN2 / FDCAN3 ──> 4×小米铁蛋髋关节 + 2×M3508 驱动轮
```

### Pico 2 W 无线接入参数
- **Wi-Fi SoftAP 热点名**：`MC02-RL-XXXX`（`XXXX` 取自每块 Pico 唯一 Flash ID 后两字节，多车同场绝不撞名）
- **Wi-Fi WPA2 密码**：`mc02balance`
- **网关与 UDP 端口**：`192.168.4.1:14550`（内置轻量 DHCP 服务自动分配 `192.168.4.100..107`；Android 端自动将 Socket 绑定至 `TRANSPORT_WIFI`，无需关闭手机 5G 流量）
- **BLE GATT 服务**：Nordic UART Service (`6E400001-B5A3-F393-E0A9-E50E24DCCA9E`)，支持免切 Wi-Fi 直连调参与校准

---

## 二、DM-MC02 硬件接线与供电说明

优先使用 MC02 板载 **`UART7` (`PE07/PE08`)** 或 **`UART10` (`PE02/PE03`)**（均为 `GH1.25 / A1257WV-S-4P` 端子，自带独立 5V@2A DCDC 输出，不抢占主控与 BMI088 的 3.3V 系统电源，也不占用 `SWD` 调试口）。

| MC02 `UART7` / `UART10` (4Pin 1.25mm) | 中间处理 | Pico W / Pico 2 W 引脚 | 说明 |
|---|---|---|---|
| **Pin 1：`5V`** | 串 `1N5819` / `SS14` 肖特基二极管（负极朝 Pico） | **Pin 39：`VSYS`** | 1.8~5.5V 宽压输入，防 USB 调试倒灌；**严禁接 36 脚 `3V3`** |
| **Pin 2：`GND`** | 直连 | **Pin 38：`GND`** | 必须共地 |
| **Pin 3：`RX`** (`PE07` / `PE02`) | 直连（交叉） | **Pin 1：`GP0`** (UART0 TX) | 双端均为 3.3V 逻辑电平 |
| **Pin 4：`TX`** (`PE08` / `PE03`) | 直连（交叉） | **Pin 2：`GP1`** (UART0 RX) | 回传灯条/震动 + 50 Hz 姿态遥测 + 校准 ACK |

### 必看硬件细节
1. **`PC15` 5V 电源使能**：MC02 的 `UART7` / `UART10` / 舵机口 `VCC_5V` 受 `PC15` (`POWER_5V_Pin`) 控制，固件初始化必须将 `PC15` 推挽输出拉高，1 号脚才有 5V 输出（`MC02-Infantry` 默认已在 `MX_GPIO_Init` 中置高）。
2. **128B DMA 缓冲对齐**：`MC02-Infantry` 的 LibXR `.axi_ram` 串口 DMA 缓冲为 `128 B`，因此下行 `0x82` 遥测帧严格定长 `84 B` 并与 `12 B` `0x81` 手柄反馈帧错相 10 ms 发送，单拍绝不超限。

---

## 三、二进制协议帧一览 (`protocol/include/ds5_remote/protocol.h`)

所有帧均采用 `0xA5 0x5A` 帧头、小端字节序与末尾 `CRC-16/CCITT-FALSE (poly=0x1021, init=0xFFFF)`：

| `msg_type` | 名称 | 长度 | 方向与频率 | 用途 |
|---|---|---|---|---|
| `0x01` | `DS5_MSG_CMD_UP` | `22 B` | Pico -> MC02 (100 Hz) | DualSense 摇杆、扳机、16 键位与 L1 死区使能 |
| `0x02` | `DS5_MSG_APP_CMD_UP` | `28 B` | Android -> Pico -> MC02 | 急停、总线体检、IMU 轴向/校准、四髋零点、双轮映射、模型切换、试运行 |
| `0x03` | `DS5_MSG_APP_HELLO` | `8 B` | Android -> Pico (2 Hz) | Wi-Fi UDP 自动发现与 50 Hz 遥测流订阅心跳 |
| `0x81` | `DS5_MSG_FEEDBACK_DOWN` | `12 B` | MC02 -> Pico (50 Hz) | 按 RL 状态驱动手柄灯条（青=锁定、黄=待命、绿=闭环、红=故障）与震动 |
| `0x82` | `DS5_MSG_TELEMETRY_DOWN` | `84 B` | MC02 -> Pico -> Android (50 Hz) | 四元数、三轴角速度/加速度、四髋原始角/模型角/力矩、双轮转速/力矩、AI 耗时、温度 |
| `0x83` | `DS5_MSG_ACK_DOWN` | `24 B` | MC02 / Pico -> Android | 校准与控制命令执行结果（安全互锁：解锁态自动拒绝修改零点/轴向/模型） |
| `0x84` | `DS5_MSG_BRIDGE_STATUS_DOWN` | `36 B` | Pico -> Android (5 Hz) | Pico 在线状态、DS5 实时摇杆监控、蓝牙电量与 NVS MAC 白名单状态 |

---

## 四、Android 配套应用功能与云编译下载

Android 配套应用位于 `android_app/`（Kotlin + Jetpack Compose Material 3，`minSdk 26`）：
1. **顶部常驻急停栏 (`E-STOP`)**：任意界面一键连发 3 帧高优急停指令，立即切断全部 6 路电机力矩并复位状态机。
2. **链路与手柄中心**：支持 Wi-Fi SoftAP UDP、BLE GATT 扫描直连与 **离线 50 Hz 轮腿物理仿真模式**；提供 DS5 双摇杆雷达图、三车识别色震动测试与 **一键锁定当前 DS5 蓝牙 MAC 白名单**。
3. **首次装车五步校准向导**：
   - **步骤 1**：CAN 总线与传感器实时反馈（仅读取 MC02 遥测）
   - **步骤 2**：**两步姿态自动识别 BMI088 安装轴向**（采集水平直立 + 车头低头 ~30° 自动求解 3D 正交旋转矩阵）与静止陀螺零偏校准
   - **步骤 3**：按标定架名义站姿（`+0.425 / -0.225 rad`）一键捕获四髋编码器零点偏移，支持单关节 `±5 / ±20 mrad` 在线微调
   - **步骤 4**：双轮电调 ESC ID (`1..4`) 与前进正极性手推实时核对、一键翻转
   - **步骤 5**：吊架保护下 25%~40% 低增益 2s/4s 定时平衡试车与 DS5 `L1` 正式解锁
4. **3D 四元数姿态与双侧 CAD 闭链多连杆实时同步**：手指可拖拽旋转 3D 车身线框，底部精确渲染 `MC02-Infantry-RL` `leg_drive.json` 实车八销轴闭链机构 (`O-A-C-E-F-Q-K-W`)。
5. **实时多通道示波器 & RL 策略控制台**：支持冻结波形、导出完整会话 CSV、在线切换 `chassis_actor (125D)` / `full_actor (145D)` 与 `MIT 阻抗 / 纯力矩` 模式，以及触发 Cortex-M7 DWT 微秒级推理基准测试。

### 持续诊断和导出

- Wi-Fi 收到有效帧或 BLE GATT 就绪后自动录制。不必等检查通过，故障发生前的帧也会保存。断连结档，重连新建会话。断网判断依据是 Pico 链路，不是单个传感器状态。
- 示波器仅显示最近 240 个采样点；CSV 每个收到的有效遥测帧一行，附最近的 Pico 状态。LOG 另存逐帧数据、请求、应答与终端事件。冻结、清屏、切页和导出不停止写入。录制中导出为当时的快照，断开后可在「记录」中导出最终文件。
- 不限记录行数、时长或文件大小，不自动清理。需保留足够手机空间，长测前确认录制计数递增；进程被系统终止时无法继续采集，未刷盘的数据可能丢失。卸载或清除应用数据前请导出。
- 总线页面自动读取 MC02 已上报的 `0x82`：BMI088 在线位和六路电机反馈掩码。没有检查按钮、不发送 `PING_SENSORS`、不锁存绿灯。遥测超过 500 ms 未更新或任一路缺有效反馈时显示 `WAIT`，阻止 App 发解锁/定时试车，不拦截锁定与急停。电机侧若不主动上报，纯监听无法得到反馈；不能把这种情况当作在线。

### 编译方式
- **Android APK（GitHub Actions 云端自动构建）**：推送分支或手动触发 `.github/workflows/android-app.yml`，云端自动运行协议/轴向解算/CAD 运动学单元测试、使用 `apksigner` 校验 v1/v2/v3 签名，并同时产出已签名 R8 优化版 `MC02-Balance-Companion-Release-APK`（推荐实车手机安装）与 `MC02-Balance-Companion-Debug-APK`（推送 `v*` 标签或勾选 `publish_release` 时还会自动发布至 GitHub Releases）。
- **Pico 2 W 桥接固件 (`.uf2`)**：
  ```bash
  PICO_SDK_PATH=~/.local/opt/pico-sdk \
  BLUEPAD32_ROOT=~/.local/opt/bluepad32 \
  cmake -S firmware/pico_bridge -B firmware/pico_bridge/build -DPICO_BOARD=pico2_w
  cmake --build firmware/pico_bridge/build -j$(nproc)
  ```

---

## 五、目录结构

```text
.github/workflows/android-app.yml                   Android 应用云端单元测试与 APK 打包流水线
protocol/include/ds5_remote/protocol.h              Pico (C11)、MC02 (C++20) 与 Android 共用协议定义
firmware/pico_bridge/                               Pico 2 W (Classic BT DS5 + Wi-Fi SoftAP + BLE GATT) 固件
firmware/mc02_adapter/include/ds5_remote/           MC02 端无硬件依赖多帧滑动重同步解包器与看门狗
android_app/                                        Android 配套首次装车校准、3D 姿态与示波器应用
```
