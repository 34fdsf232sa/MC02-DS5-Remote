# MC02-DS5-Remote (v3.1.1)

基于 **Raspberry Pi Pico W / Pico 2 W (Bluepad32 + CYW43 Wi-Fi SoftAP + BLE GATT)**、**达妙 DM-MC02 (STM32H723VGT6)** 与 **Android Calm Precision v3 控制台应用 (`versionName 3.1.1`)** 的三模无线遥控、开放键位映射、WPM-PRO 无线功率遥测、全车 3D 数字孪生与无上限 153 列流式遥测系统。

适用车型（共用同一份 Pico 2 W 桥接固件，MC02 端按车型映射）：
1. **串联/闭链轮腿步兵 (`MC02-Infantry`)**：500 Hz 平衡内环 + 50 Hz X-CUBE-AI 双模型推理 + `0x82`/`0x86` 全传感器扩展遥测 + 板上自校准 IMU 与控制器自起身/360° 自扶正状态机
2. **过洞折叠云台全向轮**（折叠状态机锁死云台输入与小陀螺，堵转限位保护）
3. **普通全向轮重装**（斜坡加减速、功率限制，失控斜坡减速至零）

---

## 一、v3.1.1 & v3.1.0 & v3.0.x 核心演进

- **v3.1.1 手机虚拟手柄**：顶部状态栏或链路页打开「虚拟手柄 PAD」，支持多点触控双摇杆、左右独立死区、L1 使能和急停。Android 以 50 Hz 通过 Wi-Fi UDP 或 BLE GATT 发送控制帧，Pico 2 W 优先使用实体 DS5，虚拟控制超时 300 ms 自动归零。实车使用需更新 Pico 桥接固件。
- **v3.1.0 适配 `MC02-Infantry @ f3aeb4b` 实车试验闭环**：
  - **WPM-PRO-V2 无线功率计只读接入**：严格只读 HTTP `GET /api/state`（绑定 `TRANSPORT_WIFI`、`Proxy.NO_PROXY`，自动扫描 Pico SoftAP DHCP 网段 `192.168.4.100..107` 及自定义 IP，绝不发送任何写控制指令），实时统计母线电压/最低跌落 `MinV`/峰值电流功率/`busSagPct` 压降与 `OTP/OVP/UVP/OCP` 保护跳脱状态。
  - **153 列融合无上限 CSV**：在原有 133 列车端全量遥测（`0x82` + `0x86` + 闭链运动学）后追加 19 列 `wpm_*` 实时功率遥测，总计 **153 列**同步流式写盘，并保留末列 `event_marker`。
  - **被动 `0x85` CLI `rl dump` JSON 状态解析**：自动提取 MC02 上报的 `profile`、`profile_default_s`、`standup_mode`、`rl_mode`、`rl_fault`、`last_fault`、`stop_incomplete` 与 `disable_tx_fails`。
  - **示波器第 6 组通道 `06 功率母线`**：在 25 Hz Tek 示波器新增 `Bus V`、`Curr A`、`Power/10` 与 `Sag %` 实时波形曲线。
  - **Round 1 地面自起立 `6s / 8s` (`p0..p5`) 安全档位与过筛守卫**：策略控制台新增 `p0 dry6`..`p5 lqr8_safe` 预设（推荐 `p2 stand6_safe`，点击绝不自动解锁）、8 项 Round 1 实时过筛红线矩阵及 `6.0S` / `8.0S` 定时试运行开关。
- **移除旧版五步装车校准向导**：彻底删除 `CalibrationWizardScreen` 与手机端 `ImuAxisSolver`（保留 `0x02..0x08` 为协议废弃占位 ID）。IMU 朝向标定与站立零点由 DM-MC02 板上固件及自起身状态机独立完成。
- **Calm Precision v3 (`MATRIX // VOID` & `PAPER`) 六页工业控制台**：支持 `VOID`（夜场/实验室暗底）与 `PAPER`（强日光白底）双色板、1 物理像素矩阵网格、0px 直角控件、常驻顶部 `SafetyTopBar` 急停栏与响应式 Dock / NavRail 布局（`COMPACT` / `MEDIUM` / `EXPANDED`）。设计规范与交互预览见 [docs/UI_DESIGN_SYSTEM_V3.md](docs/UI_DESIGN_SYSTEM_V3.md) 与 [docs/ui_preview_v3.html](docs/ui_preview_v3.html)。
- **38 连杆全车 3D CAD 实时渲染**：基于 `mc02_final_v6_cad_rollers_full.urdf`（`binding.json` + `cad.mesh`），在 OpenGL ES 2.0 视口中同步渲染机架底座、左右八销轴闭链轮腿 (`O-A-C-E-F-Q-K-W`)、实时云台 Yaw/Pitch、17mm 测速模块 (`speed_monitor_17mm`) 与 20 个滚轮 (`4× gw_fly_*`、`8× gw_belly_*`、`8× gw_low_*`)。
- **开放式 DS5 动态键位映射与 Pico 片外 Flash 持久化**：支持 6 轴曲率（死区/Expo/倍率/反向）与 12 路数字按键在线抓包重绑、安全冲突拦截、JSON 导入导出，内置 5 套 RoboMaster 战队预设（`MC02 原厂标准`、`跃鹿 YueLu 风格`、`华南虎 SCUT-RL FPS 风格`、`交龙 SJTU 轮腿风格`、`港科大 ENTERPRIZE 越障`），经 `0x04` / `0x87` 帧双向同步并写入 Pico 2 W 片外 Flash。
- **无上限 153 列全量 CSV 流式录制与前台保活服务**：引入 `0x86` (`96 B`, 50 Hz) 全传感器扩展遥测帧与 WPM-PRO 功率融合，由 `SessionRecorder` 以 `O(1)` 内存直写 153 列 CSV + `.log` 事件日志，并通过 `RecordingForegroundService` (`dataSync`) 在锁屏或切后台时持续写盘，支持一键打点 (`+M1`..`+M4`) 与 SAF 流式进度导出。
- **纯被动总线监控 (`BusMonitor`)**：Android 端仅被动解析 `0x82`/`0x86`/`0x85` 上报状态与 500 ms 链路新鲜度，不主动发送总线探测帧，也不在本地截断控制指令；全部解锁与安全互锁由 MC02 固件裁决。
- **多强度触觉反馈 (`Mc02Haptics`)**：针对点按 (`tap`)、开关切换 (`toggle`)、长按确认逐格步进 (`holdStep`)、解锁确认波形 (`holdConfirm`) 与急停/危险操作 (`danger`) 提供分级 `VibrationEffect` 触觉反馈（无震动马达设备自动回退 `HapticFeedback`）。

---

## 二、三模无线系统架构

```text
DualSense (DS5) ──Classic BT (100Hz HID)──┐
                                          ▼
Android v3 控制台 ◄─Wi-Fi SoftAP UDP 14550─► Pico 2 W (RP2350 + CYW43439 + Flash Keymap)
  (6-Tab UI /     ◄─BLE GATT NUS (MTU 247)─►   │  ▲
   38-Link CAD /   ◄─HTTP GET /api/state (只读)─┼──┴─► WPM-PRO-V2 无线功率计 (STA)
   153-Col CSV)           UART0 921600 8N1      │  │ 50Hz 0x81 灯条/震动 + 50Hz 0x82/0x86 遥测
   (100Hz 0x01 + 0x02/0x04)   ▼  │ + 0x83 ACK + 0x85 CLI + 0x87 键位回传
                                        达妙 DM-MC02 (UART7 / UART10)
                                               │
                                 FDCAN1 / FDCAN2 / FDCAN3 ──> 4×髋关节 + 2×驱动轮 + 云台
```

### Pico 2 W 无线接入参数
- **Wi-Fi SoftAP 热点名**：`MC02-RL-XXXX`（`XXXX` 取自每块 Pico 唯一 Flash ID 后两字节，多车同场不撞名）
- **Wi-Fi WPA2 密码**：`mc02balance`
- **网关与 UDP 端口**：`192.168.4.1:14550`（内置轻量 DHCP 服务分配 `192.168.4.100..107`；Android 端自动绑定至 `TRANSPORT_WIFI`，无需关闭手机蜂窝流量）
- **BLE GATT 服务**：Nordic UART Service (`6E400001-B5A3-F393-E0A9-E50E24DCCA9E`)，支持免切 Wi-Fi 直连调参与遥测

---

## 三、DM-MC02 硬件接线与供电说明

优先使用 MC02 板载 **`UART7` (`PE07/PE08`)** 或 **`UART10` (`PE02/PE03`)**（均为 `GH1.25 / A1257WV-S-4P` 端子，自带独立 5V@2A DCDC 输出，不抢占主控与 BMI088 的 3.3V 系统电源，也不占用 `SWD` 调试口）。

| MC02 `UART7` / `UART10` (4Pin 1.25mm) | 中间处理 | Pico W / Pico 2 W 引脚 | 说明 |
|---|---|---|---|
| **Pin 1：`5V`** | 串 `1N5819` / `SS14` 肖特基二极管（负极朝 Pico） | **Pin 39：`VSYS`** | 1.8~5.5V 宽压输入，防 USB 调试倒灌；**严禁接 36 脚 `3V3`** |
| **Pin 2：`GND`** | 直连 | **Pin 38：`GND`** | 必须共地 |
| **Pin 3：`RX`** (`PE07` / `PE02`) | 直连（交叉） | **Pin 1：`GP0`** (UART0 TX) | 双端均为 3.3V 逻辑电平 |
| **Pin 4：`TX`** (`PE08` / `PE03`) | 直连（交叉） | **Pin 2：`GP1`** (UART0 RX) | 回传灯条/震动 + 50 Hz `0x82`/`0x86` 遥测 + ACK/CLI |

### 必看硬件细节
1. **`PC15` 5V 电源使能**：MC02 的 `UART7` / `UART10` / 舵机口 `VCC_5V` 受 `PC15` (`POWER_5V_Pin`) 控制，固件初始化必须将 `PC15` 推挽输出拉高，1 号脚才有 5V 输出。
2. **128B DMA 缓冲对齐**：MC02 串口 DMA 单帧上限 `128 B`，下行 `0x82` (`84 B`)、`0x86` (`96 B`) 与 `0x81` (`12 B`) 保持在 128 B 限制内错相发送。

---

## 四、二进制协议帧一览 (`protocol/include/ds5_remote/protocol.h`)

所有帧均采用 `0xA5 0x5A` 帧头、小端字节序与末尾 `CRC-16/CCITT-FALSE (poly=0x1021, init=0xFFFF)`：

| `msg_type` | 名称 | 长度 | 方向与频率 | 用途 |
|---|---|---|---|---|
| `0x01` | `DS5_MSG_CMD_UP` | `22 B` | Pico -> MC02 (100 Hz) | 经动态键位映射后的摇杆、扳机、16 键位与使能状态 |
| `0x02` | `DS5_MSG_APP_CMD_UP` | `28 B` | Android -> Pico -> MC02 | 急停、模型/MIT(`0x09`)、起身路由 `0..4`(`0x0F`)、力矩缩放、限幅、解锁/定时运行与 Pico 管理(`0x23` BOOTSEL / `0x24` 回读键位)；`0x02..0x08` 废弃，`0x10`/`0x11` 扩展预留 |
| `0x03` | `DS5_MSG_APP_HELLO` | `8 B` | Android -> Pico (2 Hz) | Wi-Fi UDP 自动发现与遥测流订阅心跳 |
| `0x04` | `DS5_MSG_KEYMAP_CFG_UP` | `64 B` | Android -> Pico (按需) | 下发 6 轴 + 12 按键动态键位配置并可选写入 Pico Flash |
| `0x81` | `DS5_MSG_FEEDBACK_DOWN` | `12 B` | MC02 -> Pico (50 Hz) | 按状态驱动手柄灯条与震动 |
| `0x82` | `DS5_MSG_TELEMETRY_DOWN` | `84 B` | MC02 -> Pico -> Android (50 Hz) | 四元数、角速度/加速度、四髋、双轮、AI DWT 耗时、温度、在线掩码 |
| `0x83` | `DS5_MSG_ACK_DOWN` | `24 B` | MC02 / Pico -> Android | 控制与配置命令执行应答 |
| `0x84` | `DS5_MSG_BRIDGE_STATUS_DOWN` | `36 B` | Pico -> Android (5 Hz) | Pico 状态、DS5 原始未映射输入（支持抓包绑定）、蓝牙电量与 MAC 白名单 |
| `0x85` | `DS5_MSG_CLI_RX_DOWN` | `64 B` | MC02 -> Pico -> Android | 只读终端与 FDCAN 诊断文本流分片 |
| `0x86` | `DS5_MSG_TELEMETRY_EXT_DOWN` | `96 B` | MC02 -> Pico -> Android (50 Hz) | 关节目标角/速度/温度/故障、云台双轴、头部 IMU、6D RL 动作、电流电压、站起阶段与当前键位哈希 |
| `0x87` | `DS5_MSG_KEYMAP_CFG_DOWN` | `64 B` | Pico -> Android (按需) | 回传 Pico 当前激活或 Flash 持久化键位配置 |

---

## 五、Android 配套应用六大模块 (`android_app/`)

Android 应用基于 Kotlin + Jetpack Compose Material 3（`minSdk 26`, `targetSdk 35`），顶部常驻 **`SafetyTopBar` 急停栏**（任意页面一键连发 3 帧 `0x01` 高优急停）：

1. **`01 链路` (`LinkAndDs5Screen`)**：Wi-Fi SoftAP UDP、BLE GATT 扫描直连与离线 50 Hz 仿真模式切换；心跳刻度条、DS5 双摇杆雷达、灯条/震动测试、MAC 白名单锁定、`VOID` / `PAPER` 主题切换、整车实时概览（优先显示 WPM-PRO）与 **Panel 06 WPM-PRO 只读无线功率计面板**。
2. **`02 键位` (`GamepadMappingScreen`)**：6 轴死区/Expo/倍率/极性曲线编辑器、12 路按键实时抓包绑定、冲突检测拦截、5 套 RoboMaster 战队预设（`MC02` / `跃鹿` / `华南虎` / `交龙` / `港科大`）、JSON 分享导入与 `0x04`/`0x87` Pico Flash 双向同步。
3. **`03 姿态` (`Pose3dAndLegsScreen`)**：38 连杆 `mc02_final_v6_cad_rollers_full` 3D 线框与深度视口（含实时云台、17mm 测速与 20 滚轮）、航空姿态仪 (ADI)、左右闭链矢状面 (`O-A-C-E-F-Q-K-W`) 与髋差动限位守卫。
4. **`04 示波` (`OscilloscopeScreen`)**：25 Hz 采样、240 点 Tek 1-2-5 刻度网格示波器（IMU & ATT / 左腿 / 右腿 / 双轮 / 云台策略 / **06 功率母线 WPM** 六组通道）、游标卡尺读数、冻结与快捷分享 CSV。
5. **`05 策略` (`RlConsoleScreen`)**：对齐 `MC02-Infantry rl-v6.3-deploy` 的 5 种起身路由 (`0..4` `StandupMode`)、**Round 1 `p0..p5` 地面安全档位预设**、**8 项 Round 1 实时过筛守卫与 `0x85 rl dump` 状态卡**、`v6_headless / v6_full` (145D) 与 MIT 模式 (`0x09` bits `0..3`)、500 Hz DWT 推理负载条、安全力矩缩放及 `2s/4s/6s/8s` 定时试运行开关。
6. **`06 记录` (`RecordingsScreen` + `DiagnosticLogPanel`)**：
   - **子视图 `01 无限 CSV 录制`**：无行数与时长上限的 **153 列** (`0x82 + 0x86 + WPM-PRO`) CSV 后台直写（`RecordingForegroundService`），实时暴露耗时、总样本、MB 大小、写入速率 (`KB/s · Hz`)、剩余存储空间与低空间警示条；支持自动录制/仿真录制/精简日志开关、`+M1`..`+M4` 一键打点及带进度条的 SAF 导出。
   - **子视图 `02 只读诊断日志`**：被动接收 `0x85` CAN/CLI `rl dump` JSON 快照、`0x83` ACK 往返耗时、WPM 状态事件与 `HH:mm:ss.SSS` 时间戳事件流，支持 `全部`/`终端`/`收发`/`异常` 过滤及暂停滚动冻结。

### 编译与测试方式
- **Android APK（GitHub Actions 云端自动构建）**：推送分支或手动触发 `.github/workflows/android-app.yml`，云端自动运行单元/协议/运动学/键位/录制测试、校验 `apksigner` v1/v2/v3 签名，并产出 `MC02-Balance-Companion-Release-APK` 与 `MC02-Balance-Companion-Debug-APK`。
- **Pico 2 W 桥接固件 (`.uf2`)**：
  ```bash
  PICO_SDK_PATH=~/.local/opt/pico-sdk \
  BLUEPAD32_ROOT=~/.local/opt/bluepad32 \
  cmake -S firmware/pico_bridge -B firmware/pico_bridge/build -DPICO_BOARD=pico2_w
  cmake --build firmware/pico_bridge/build -j$(nproc)
  ```

---

## 六、目录结构

```text
.github/workflows/android-app.yml                   Android 应用云端单元测试与 APK 打包流水线
docs/UI_DESIGN_SYSTEM_V3.md                         Calm Precision v3 设计系统规范
docs/ui_preview_v3.html                             v3 交互式六模块浏览器预览原型
protocol/include/ds5_remote/protocol.h              Pico (C11)、MC02 (C++20) 与 Android 共用协议定义
firmware/pico_bridge/                               Pico 2 W (DS5 经典蓝牙 + 动态键位 Flash + Wi-Fi + BLE) 固件
firmware/mc02_adapter/include/ds5_remote/           MC02 端滑动重同步解包器与看门狗适配器
android_app/                                        Android Calm Precision v3 控制台应用与 3D CAD 资产
```
