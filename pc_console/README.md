# MC02 輪腿機器人輕量化跨平台網頁調試上位機 (`pc_console/`)

專為 **Windows 10/11** 與 **Ubuntu 22.04 NUC** 設計的零強制第三方依賴網頁調試上位機（v4.3.3），採用 **純 Python 3.8+ 標準庫後端（HTTP + RFC-6455 WebSocket + UDP 14550）** 搭配 **全離線 ORBIT TERMINAL × LOSEVA.PRO (UI v4) 前端**，無需安裝 Node.js、npm、Qt 或任何外部 CDN。

---

## 一、核心特點

1. **零強制依賴、一步啟動**：
   - 核心僅依賴 Python 3.8+ 標準庫；`pyserial` 為可選依賴（僅有線 USB-UART 模式需要，缺省時 UDP 與 Demo 物理模擬器仍完整可用）。
2. **完整對齊 Pico 2 W + MC02 v6.3 共享協議 (`protocol.h` / `MC02-Infantry`)**：
   - Wi-Fi SoftAP UDP `192.168.4.1:14550` 主動 `0x03` AppHello 訂閱（2 Hz 保活，支援多客戶端同連）。
   - 核心幀：`0x82` (84B, 50 Hz)、`0x83` (24B ACK + `detail_u32` 解碼 + RTT)、`0x84` (36B Bridge Status)、`0x85` (64B 無線串口下行流)、`0x05` (64B 無線串口上行流，與 `0x85` 對稱，Pico 2 W 亦將原始 TCP `:2323` 透傳至 `0x05`/`0x85`)、`0x87` (64B Pico 鍵位回傳)；`0x86` (96B TelemetryExt) 作為可選擴展幀自動兼容（在僅輸出 `0x81..0x85` 的 `MC02-Infantry v6.3` 下無縫運作，不依賴 `0x86`）。
   - 預留擴展區塊（雲台/發射/裁判系統）：上行 `0x06..0x07`、下行 `0x88`/`0x89`、`cmd_id 0x30..0x3F`。
   - 純被動總線監控（不主動發輪詢幀），保留 `0x03..0x06, 0x08` 已棄用舊校準指令；`0x12` 已標記退役並於本地攔截（`STM32H723xG_flash.ld` 無 `HZC1` Flash 分區，請改用 `0x14`）；已重新啟用 **`0x02` (`ACT_PING_SENSORS`)** 與 **`0x07` (`ACT_SET_HIP_ZERO_CUSTOM`)** 供小米 9:1 上電單圈跳變零點讀寫恢復（Sector 7 Flash 持久化）；`0x15` 清髖故障按鈕與後端均在目標髖在線且健康（或無新鮮遙測）時安全鎖定，防止 online MIT `0xFB` 中斷小米 1.5 Hz 心跳。
   - 支援策略與橋接快捷控制：`0x01` 急停（全域 `Space` 快捷鍵 3 連發）、`0x02` 讀取四髖零點與在線遮罩、`0x07` 失能設定自訂四髖零點（`±12500 mrad`，回報 `reserved_u32` bit0=Sector 7 Flash 已持久化）、`0x09` 模型 (`kChassisOnly`/`kFullVehicle` 均為 145D 5×29D) / MIT / 路徑 bits `0..3`、`0x0A` 力矩縮放、`0x0B` 遙控限幅（推薦預設 `vx=0.70 m/s / wz=1.20 rad/s / dz=0.05 m`，硬上限 **`vx≤1.20 m/s / wz≤2.50 rad/s / dz≤0.05 m`**）、`0x0C` **一鍵進入無限時長 DS5 遙控模式**（嚴格 `0x0B -> ACK -> 0x0C=1`，含 `0x100` IMU 離線 / `0x200` 停機未完成解碼）、`0x0D` 定時試運行（`2s` 吊架點動 / `6s` 短時 / `8s` 標準主力 / `10s` 長時，按鈕即時顯示當前檔位名稱）、`0x0E` M7 推論基準測試、`0x0F` 起身模式 `0..4` (`RlUnifiedHeadless`/`LqrHeadless`/`RlUnifiedFull`/`LqrToRlFull`/`LegacyDirect`) 與雲台保持、`0x10`/`0x11` (v6.3 MCU 保留)、`0x13..0x17` 診斷/垂直標定/P2 只讀預檢、`0x18` 安全配置檔 `p0..p5` 切換與 `0xFF` 隨時只讀查詢（ACK 回報原始硬限位、`config_version` 與 `start/run tilt`，自動覆蓋 UI 門檻；舊韌體回 `ACK_ERR_INVALID_ARG` 時平滑忽略）、`0x19` 蜂鳴器靜音/查詢/失能試音（Tier 1 `TIM12_CH2` `op=0..3`）、`0x1A` Stage-0 自動預蹲配置（預設 `ramp=1200ms / tau=1400cNm / ff=45% / timeout=3000ms`，舊韌體回 `ACK_ERR_UNSUPPORTED (5)` 時平滑回退提示）、`0x1B` 輪控與防搖阻尼在線調參（v4.1 驗證預設 `wheel_gain_pct=0 / dqw_obs_scale_pct=100 / fir_alpha_pct=100 / pitch_bias_cdeg=0`，保留 `active_profile`，舊韌體回 `ACK_ERR_UNSUPPORTED (5)` 時平滑回退提示）、`0x1F` 四髖解耦補償讀寫（`RF(2)` 預設 `{180, 130, 240, 3000}`，`LF/LR/RR` 預設 `{100, 100, 0, 1800}`，`max_tau ≤ 3000 cNm` 硬上限）、`0x20..0x22` Pico 燈條震動/MAC 白名單、`0x23` (`arg_u8=0xB0`) Pico BOOTSEL 刷機模式、`0x24` Pico 本地鍵位讀取、`0x25` Pico 韌體版本與能力旗標查詢 (`CLI_0x05` / `PROFILE_0x18` / `SWD_STAGE` / `SELF_OTA`)。
   - **連線自動只讀參數同步**：收到首幀遙測後以非阻塞節流順序執行 `0x25 -> 0x18(0xFF) -> 0x1A(op=0) -> 0x1F(0..3) -> 0x1B(op=0)` 靜默同步，自動將實車韌體參數反映至介面。
   - **v4.3.3 v5 無限時長 DS5 遙控、低電量紅燈與 0.8s 斷連剎停須知**：
     - **DS5 電量法醫審計（Walk 9 藍牙斷連根因）**：Pico 2 W (`firmware/pico_bridge/src/main.c:177,290,711,715`) 將 `ctl->battery` 原樣透傳至 `0x84` 與 `0x01`（由 MC02 轉發至 `0x82`），全程無 `0/1` 布林鉗位；Bluepad32 (`uni_hid_parser_ds5.c:30,176,825-827`) 解析 DualSense BT Report `0x31` byte 54 `(r->status & 0x0F) * 25 + 1`：`raw=0` 代表斷線或無電量遙測（絕不誤報）、`raw=1` 為 Level 0（`0%..9%`，極度沒電）、`raw=26` 為 Level 1（`10%..19%`，低電量）、`raw=51..251` 為 Levels 2..10（`20%..100%`）。
     - **低電量強制紅條（不可關閉）**：當 `ds5_online=true` 且 `1 ≤ raw ≤ 38`（`≤15%`）時，頂部常駐不可關閉紅色警告橫幅、`05 POLICY`「一鍵進入遙控模式」按鈕上方顯示紅框提醒、`01 LINK` 手柄電量徽章轉紅顯示 `LOW <label>`（`raw=1` 顯式標示 `<10% (raw=1)`）。同步標籤更新為 **`v6.3 v5 · P4 · 0.8s 断连刹停`**。
     - **行駛中藍牙斷連告警與 `DS5_BT_DROPPED` 標記**：監控 `0x84` (`pico_flags bit0`) 與 `0x82` (`status_flags bit5`)，於 `armed=1` 或 `rl_mode=2` 期間發生 `1→0` 斷連時去重鎖存紅色警報橫幅（提示 0.8s 受控剎停，附可關閉按鈕），並同步寫入錄製 `.log`、CSV `event_marker` 欄與 CLI `.txt` 日誌（`DS5_BT_DROPPED`）。
     - **一鍵進入遙控模式 `[0x0C]`（StartWindow 350 ms 單次自動重試 + Single-Tap L1 Toggle + ○ 0ms 急停）**：`05 POLICY` 置頂主按鈕先以硬鉗位送出 `0x0B`（`vx≤1.20 / wz≤2.50 / dz≤0.05`）待 ACK 成功後立即送出 `0x0C=1`（新韌體零額外延遲）。針對 MC02 v4.1 在 `0x0B` 後重置 `StartWindow` 造成的 `fault=13`（`ACK_ERR_NOT_STATIONARY=4` / `ACK_ERR_INVALID_ARG=3` 且 `result_i16[0]==13`），自動等待 `350 ms` 單次重試 `0x0C=1`（等待期間若斷線或觸發急停即刻中止）。`ds5_online=0` 僅提示非阻塞警告「请打开 DS5 手柄」；進入後切換為紅色「退出遥控 / 急停 [0x0C=0]」並顯示待命／行駛即時橫幅。
     - **急停鎖存 `floor_estop_` 解除說明**：`0x01` 急停會鎖存 `floor_estop_` 並阻擋 DS5 `L1` 再次起身，直到發送 `0x0C=0` 為止。`05 POLICY` 主卡片會在偵測到急停鎖存（送出 `0x01`、遙測 `rl_fault=16` 或 `0x0C/0x0D` 回 `result_i16[0]=16`）時顯示琥珀提醒，並常駐「解除急停 [0x0C=0]」按鈕供一鍵清除（包含外部觸發的 `0x01` 鎖存）。
     - **P4 冷啟動預設 & v4.1 輪控預設**：實車冷啟動預設 `P4 stand8_full`（`18.0/4.1633 Nm`，`start 40° (0.766) / run 50° (0.643)`，`timeout 4.0s`），`0x1B` v4.1 預設 **`[0, 100, 100, 0]`**（`wheel_gain_pct=0%`、`dqw_obs_scale_pct=100%`、`fir_alpha_pct=100%`、`pitch_bias=0.00°`）。UI 門檻由 `0x18 0xFF` 與 `0x1B` 實車 ACK 自動覆蓋。
     - **9:1 上電單髖跳圈自動偵測與一鍵恢復 (`0x02 → 0x07`)**：小米 9:1 行星髖單圈轉子磁編碼器在未動車斷電重上電後，可能於邊界跳變精確 `±2π/9 rad`（`±698 mrad = ±40°`）。偵測滿足失能靜止 (`||gyro|| < 0.15 rad/s`) 且 6 電機在線時自動提示恢復卡片，確認後依序執行 `0x02` 讀真實零點 → 僅平移目標髖 `±698 mrad` → `0x07` 寫入並持久化至 Sector 7 Flash（全程零上力、免重標定）。`03 POSE` 另附失能手動單髖 `±1 圈 (±40°)` 預覽修正工具。
     - **歷史鎖存 `fault==5/7/13` 非阻塞放行**：當失能且 `rl_mode=0`、全 6 電機與 IMU 在線、`||gyro|| ≤ 0.40 rad/s` 且即時 `q_hip / pair_diff / up_z` 皆綠燈（無 9:1 跳圈）時，歷史 `rl_fault=5`（超限）、`rl_fault=7`（起身超時）與 `rl_fault=13`（啟動反饋缺失）不再阻塞 `0x0B→0x0C` / `0x0D`；`rl_mode=3`、非 `5/7/13` 故障（如 `1/2/3/8/16`）、離線或姿態／角速度超限時仍嚴格攔截。
     - **CSV 匯出一致性（Walk 6 修正）**：`04 SCOPE` 明確標示為最近 `20s` (1000 幀) 環形預覽緩衝；`06 SERIAL` 的 `.txt` 匯出僅含 CLI 文字緩衝；完整 148 欄融合錄製位於 `recordings/*.csv`（與 `.log` 同步落盤，且下載進行中會話前自動強制 Flush）。
     - **REC 會話重新命名（v4.3.2）**：`06 SERIAL / REC` 每個已停止會話提供一鍵「重命名」按鈕，手動停止錄製後亦會彈出可選快速命名提示橫幅（斷線／自動停止時略過）。支援中文、Unicode、空白與 `- _ . () [] +`，後端原子性同步重命名 `.csv` / `.log` 檔案對並保留列數快取與檔案修改時間排序（依 active / mtime 新到舊），拒絕空字串、純非法字元、Windows 保留字（`CON/PRN/AUX/NUL/COM1..9/LPT1..9`）、`diagnostics`、`> 80` 字元與大小寫重複名稱；HTTP 下載採 URL 解碼並回傳 RFC 5987 `filename*=UTF-8''...` 標頭，瀏覽器可直接保存中文與空白檔名。
     - **≥2s 靜止再上力**：失能態 Mahony `kp=1.50 / ki=0.02` 需靜置至少 2 秒讓陀螺零偏收斂，再上力切換至運行態 `0.08 / 0.002`。
     - **Stage-0 入口**：Run 1 (`20261229-124228`) 已驗證無車尾墊塊平地 Stage-0 自動預蹲起立；`P0/P2–P5`（除非經 `0x1A` 關閉）入口放寬至 `|q_hip| < 1.30 rad`、`pair_diff ∈ (-1.28, +1.06) rad`、`up_z ≥ 0.819 (≤35°)`（P4/P5 依 `0x18 0xFF` 實車傾角上限自動放寬至 `40° / 0.766`）。`P1`（Stage-0 OFF）維持嚴格 `|q_hip| < 0.80 rad`、`pair_diff ∈ (-1.16, +1.06) rad`、`up_z ≥ 0.966 (≤15°)`。
     - **RF 解耦補償預設**：`{180, 130, 240, 3000}`（UI 硬上限 `max_tau ≤ 3000 cNm`）。
     - **啟動前電池電壓檢查**：建議靜置電壓 **≥ 23.0 V**；Run 1 在 `295.5 W / 15.34 A` 峰值負載下由 `22.70 V` 壓降至 `19.26 V`，測試前請留意電量與 WPM-PRO 壓降。
   - 選配 **WPM-PRO-V2 無線功率計主機側只讀遙測**：優先探測 AP (`192.168.4.1`) 再掃描 STA IP (`192.168.4.100..107`)（concurrency=2、自動跳過本機 IP、命中即返回，`--wpm-auto` / `--wpm-url auto`），嚴格零代理（`ProxyHandler({})`）、`Accept-Encoding: identity`（絕不輪詢 `/`）、`timeout <= 4.0s`（輪詢預設 `3.5s`、探測預設 `2.5s`）、連續 4 次失敗才標記離線（連續 6 次自動重探測）、`HTTP GET /api/state`，讀取 `voltage_v` / signed `current_a`（另追蹤 `abs(current_a)` 峰值 `i_peak_abs_a`）/ `power_w` / `energy_mwh` / `charge_mah` / `board_temp_c` / `chip_temp_c` / `meter_time_ms` / `output_on` / `protect_bypassed` / `protect:{otp,ovp,uvp,ocp}` / 巢狀 `wifi.{mode,state,ip,ap_ssid,last_error}`（回退 `wifi_mode`/`mode`）/ `uptime_ms` 及匯流排壓降 (`sag_pct`)。
   - **Round 1 地面自主起立安全檔位 (`p0..p5`)、8 項即時篩查與 `0x85 rl dump` 解析**：於 `05 POLICY` 內建 `p0 (dry6)` .. `p5 (lqr8_safe)` 安全配置預載、`490..510 Hz` / `<1500|<2000 us` / `<14°` / `|q|<0.78(0.80)` / `(-1.14,+1.04)` / `<0.08 sym` / `<50°C` / `<10% WPM sag` 篩查看板，並被動解析 `0x85` 串口流中的 `rl dump` JSON。
3. **無線串口中心 (`0x85`) 與外部生態橋接**：
   - 即時終端機、ANSI 剝離、UTF-8 跨分片拼接、`seq` 斷片重同步追蹤、關鍵字搜尋與等級高亮、`FDCAN1/2/3` (`TEC/REC/LEC/BO/EP/EW`) 卡片即時解析、純文字日誌匯出。
   - **TCP 原始串口透傳**（預設 `:14551`）
   - **Ubuntu Linux POSIX PTY 虛擬串口**（`/tmp/mc02-wireless-uart` -> `/dev/pts/*`，免 root 直接用 `minicom` / `screen` 開啟）
   - **VOFA+ (`JustFloat` / `FireWater`)** 串流伺服器（預設 `:14552`，5 組預設通道切換）
   - **PlotJuggler UDP JSON** 串流輸出（預設 `127.0.0.1:9870`）
4. **38 連桿 3D CAD + 示波器 + 鍵位 + 134 欄錄製**：
   - WebGL 1.0 渲染 `android_app/app/src/main/assets/chassis/{binding.json,cad.mesh}`（含 `VOID`/`PAPER` 雙主題切換與僅 UI 的 `Display Tare` 姿態歸零），WebGL 不可用時自動降級為 2D 投影線框。
   - Tek 1-2-5 多通道示波器（`Float32Array` 環形緩衝、一階 EMA 低通濾波、Freeze/Follow、游標量測與 `CUR/MIN/MAX/AVG/STD` 統計）。
   - DualSense 6 軸曲率 + 12 路數位抓包重綁 + 5 組戰隊預設 (`MC02` / `躍鹿` / `華南虎` / `交龍` / `港科大`) + JSON 互通匯入匯出。
   - O(1) 記憶體直寫 **148 欄融合 CSV**（134 欄底盤/手把/運動學 + 14 欄 WPM-PRO 功率計同步欄位）與 `.log` 至 `pc_console/recordings/`，支援 `+M1..+M4` 打點與 100 MB 自動切檔。

---

## 二、Windows 10 / 11 一步啟動

1. 確認電腦已安裝 Python 3.8+（建議 3.10+）並已連接 Pico 2 W 熱點 `MC02-RL-XXXX`（密碼 `mc02balance`）。
2. 直接雙擊 **`pc_console/start_windows.bat`**，腳本會自動檢查埠口並開啟瀏覽器 `http://127.0.0.1:8765`。
3. 進階 CLI / PowerShell 選項（例如離線啟動 Demo 物理模擬器）：
   ```powershell
   .\pc_console\start_windows.ps1 -Mode demo -Vofa
   ```

---

## 三、Ubuntu 22.04 NUC 一步啟動與遠端調試

1. 賦予啟動腳本執行權限並直接執行（預設 `--host 0.0.0.0 --port 8765 --no-browser --enable-pty`）：
   ```bash
   chmod +x pc_console/start_ubuntu.sh
   ./pc_console/start_ubuntu.sh
   ```
   - 若要離線開啟 Demo 模擬測試：
     ```bash
     ./pc_console/start_ubuntu.sh --mode demo --enable-vofa --enable-tcp-cli
     ```
   - **Pico 2 W SoftAP Wi-Fi 穩定性調優（Ubuntu 22.04 NUC，對應 `MC02-Infantry tools/nuc_connect_pico_wifi.sh`）**：關閉網卡省電斷流並保留主預設閘道不外流：
     ```bash
     ./pc_console/start_ubuntu.sh --configure-pico-wifi MC02-RL-XXXX
     # 等同執行：
     # nmcli con modify "$CON_NAME" connection.interface-name "$IFACE" \
     #   connection.autoconnect-priority 100 802-11-wireless.powersave 2 \
     #   ipv4.never-default yes ipv6.method ignore
     ```
   - 若搭配 WPM-PRO-V2 功率計，可附加 `--wpm-auto` 優先掃描 `192.168.4.1` 再掃描 `192.168.4.100..107`。
2. **遠端筆電開啟網頁控制台**：
   - 同區域網路（或已連至 NUC 所在網段）直接在筆電瀏覽器開啟：`http://<NUC-IP>:8765`。
   - 或透過安全 SSH 埠轉發（無需開放外部防火牆）：
     ```bash
     ssh -N -L 8765:127.0.0.1:8765 <user>@<NUC-IP>
     ```
     之後在筆電開啟 `http://127.0.0.1:8765` 即可。

### 連接外部工具（NUC / Windows）

| 工具 | 連接方式 | 備註 |
|---|---|---|
| **minicom / screen** (Ubuntu) | `minicom -D /tmp/mc02-wireless-uart` 或 `screen /tmp/mc02-wireless-uart` | 需啟用 `--enable-pty`（`start_ubuntu.sh` 已預設開啟） |
| **VOFA+** | 接口選 `TCP Client`，填 `127.0.0.1:14552`（或 NUC IP），協議選 `JustFloat` 或 `FireWater` | 可於頁面 `06 SERIAL` 切換通道預設與協議 |
| **PlotJuggler** | 啟用 `--plotjuggler 127.0.0.1:9870`，於 PlotJuggler 選 `UDP Server` 埠 `9870`、資料格式 `JSON` | 即時繪製全車階層遙測樹 |
| **TCP Raw CLI** | `nc 127.0.0.1 14551`（本機透傳 `0x85`）或 `nc 192.168.4.1 2323`（Pico 直連雙向 `0x05`/`0x85`） | 可在 `06 SERIAL` 直接以 `0x05` 發送 `rl status` / `rl dump` |

---

## 四、免 root 串口權限與 `systemd` 開機自啟指南 (Ubuntu 22.04)

### 1. 免 root 使用 USB-UART（可選）
若需透過 USB-UART 有線連接開發板（並可選安裝 `pip install --user pyserial`）：
```bash
sudo usermod -aG dialout "$USER"
# 重新登入或執行：
newgrp dialout
```

### 2. 安裝 systemd 背景服務（選配）
1. 編輯 [mc02-pc-console.service](systemd/mc02-pc-console.service)，將 `User=`、`Group=` 與 `WorkingDirectory=` 改為實際 NUC 使用者與倉庫路徑。
2. 安裝並啟用服務：
   ```bash
   sudo cp pc_console/systemd/mc02-pc-console.service /etc/systemd/system/
   sudo systemctl daemon-reload
   sudo systemctl enable --now mc02-pc-console.service
   sudo systemctl status mc02-pc-console.service
   ```
3. 查看即時日誌：
   ```bash
   journalctl -u mc02-pc-console.service -f
   ```

---

## 五、CLI 參數一覽

```text
python -m mc02_console [選項]
  --host 127.0.0.1          HTTP/WS 監聽位址（NUC 建議 0.0.0.0）
  --port 8765               HTTP/WS 埠號
  --mode udp|demo|serial|idle
  --demo                    等同 --mode demo
  --pico-host 192.168.4.1   Pico 2 W SoftAP IP
  --pico-port 14550         Pico 2 W UDP 埠號
  --serial-port COMx|/dev/ttyACM0
  --baud 921600             串口鮑率
  --no-browser              啟動後不自動開啟瀏覽器
  --enable-tcp-cli          啟用 TCP 原始無線串口透傳 (:14551)
  --enable-pty              於 Linux 啟用 /tmp/mc02-wireless-uart POSIX PTY
  --enable-vofa             啟用 VOFA+ TCP 伺服器 (:14552)
  --vofa-proto justfloat|firewater
  --plotjuggler host:port   啟用 PlotJuggler UDP JSON 推流
  --wpm-url URL             選配 WPM-PRO-V2 HTTP /api/state 位址（或 'auto'）
  --wpm-auto                自動掃描 192.168.4.1 與 192.168.4.100..107 (concurrency=2)
  --wpm-hz 2.0              WPM-PRO 輪詢頻率 Hz (預設 2.0)
```
