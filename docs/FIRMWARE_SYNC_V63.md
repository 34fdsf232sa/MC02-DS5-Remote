# MC02 v6.3 韌體同步清冊（FIRMWARE_SYNC_V63）

- **同步時間**：2026-12-26
- **同步標籤**：`v6.3 bus-isolation · aabaf7a · v3b best`
- **上游倉庫**：`34fdsf232sa/MC02-Infantry`
- **目標分支**：`feat/rl-v6.3-deploy`
- **遠端最新 Commit SHA**：`aabaf7aa7a84b14fbaecfcb6f47b0376f8f6e862` (`aabaf7a`, 2026-12-23T03:23:46Z) — `feat(rl): integrate v3b best W8A16 weights and rebuild P2/P5 firmware`
- **對應 Release Tag**：`v6.3-bus-isolation-20261223`（`target_commitish`: `feat/rl-v6.3-deploy`）
- **本地 `D:\zhuo\MC02-Infantry` 狀態**：
  - `git fetch origin feat/rl-v6.3-deploy:feat/rl-v6.3-deploy` 成功（未切換分支）
  - 本地 `feat/rl-v6.3-deploy` 分支已建立並指向 `aabaf7a`
  - 本地 `origin/feat/rl-v6.3-deploy` 已自 `f3aeb4b` 快進至 `aabaf7a`
  - 本地 `fix/relax-safety-locks` 分支維持於 `8927bf4`，**未作任何修改或覆蓋**

## 1. Prebuilt ELF SHA-256（`bsp/mc02/prebuilt/v6.3/SHA256SUMS.txt` @ `aabaf7a`）

| 檔案 | SHA-256 | 備註 |
| --- | --- | --- |
| `MC02_p1_probe6.elf` | `80694446efde7da5cc03123b7c99b1c11553bdc2e8369769561e348287d37bf6` | Profile 1 |
| `MC02_p2_stand6_safe.elf` | `b3fa43b478fa6d3e172db8baef552230ba31b0c9472e206bfddb2f15e381e1bc` | Profile 2（`aabaf7a` 整合 v3b best 後重編譯） |
| `MC02_p3_stand8_std.elf` | `b56d0d6c4162e92cbdb8b5131fec573aa38ed6fa3badbebff2f3a44bbd105b6e` | Profile 3 |
| `MC02_p5_lqr8_safe.elf` | `74d5b3332ccde07eaf261e7e494ea9470ee3496aeced0fc29bd6e4178ca2b335` | Profile 5（`aabaf7a` 整合 v3b best 後重編譯） |
| `MC02_Release.elf` | `292df09fbfb47ec3ff0d45ca850c101330cb3cb8a361908a6f96cefa8333d63c` | 預設 Release |

> 註：`diagnostics/logs/20261223-bus-isolation-sim/build_meta.txt` 記錄的是 `4cf5407` 總線隔離模擬階段的舊版 P2 ELF（`513f17fafe338f31b5dd51a6e719bb308e41bb2e3f76fb45d32dae1bc95d2712`），`aabaf7a` 已於 `prebuilt/v6.3/` 更新 P2 與 P5。

## 2. GitHub Release 資產（`v6.3-bus-isolation-20261223`）

| 資產 | 大小 (Bytes) | SHA-256 |
| --- | ---: | --- |
| `best.pt` | `6,224,445` | `8883195022a7b0ae127a56c5e857d4a14af730f1f0fe3c2373c6fc4e26e596d2` |
| `actor_best.onnx` | `1,088,914` | `0eab192193e2270f0287bd3c9fac61a4c6f5b445c0ab598fc642957bed8ef86f` |
| `mc02-v6.3-diagnostics-logs-20261218-20261223.tar.gz` | `21,756,506` | `51fd48188bf07560778e8c1638a6514037bfcb0b901e554916dc9c26e06cbfa9` |
| `SHA256SUMS.txt` | `140` | `80ba68407b475a83a58629e52d43b416f8f2a75901a8ffa62430b2500326c8c8` |

- 本地軌跡基準 `C:\Users\Administrator\Desktop\MC02_v63_sim\retrain_p2_v3b_eval\eval_best.dll`：已確認存在（已向 `步兵RL` 會話發信二次確認）。

## 3. CAN 總線硬隔離拓撲（`chassis_balance_app.hpp` @ `aabaf7a`）

| 總線 | 常數 / 摘要 | 掛載節點與報文 |
| --- | --- | --- |
| `FDCAN1` (bus 0) | `kHipAllowedBusMask = 0x01U` | `FDCAN1 · 4×Mi Hips (ID2..5 / 0x006)` |
| `FDCAN2` (bus 1) | `kWheelDedicatedBus = 1U` | `FDCAN2 · 2×M3508 (0x202/0x204) + M2006 ID5 (0x205/0x1FF)`（M3508 TX `0x200`，M2006 ID5 TX `0x1FF`） |
| `FDCAN3` (bus 2) | inter-board / spare | 板間通訊 / 預留 |

## 4. 指令契約 `0x12..0x17`（同步至 `protocol.h` / `BridgeProtocol.kt`）

> `MC02-DS5-Remote` 既有擴展欄位、`0x04/0x86/0x87/0x10/0x11/0x24` 與 `DS5_MAX_FRAME_SIZE = 128` 均完整保留不變。

| Cmd ID | 名稱 | 請求參數契約 | ACK (`0x83`) / 回傳契約 |
| --- | --- | --- | --- |
| `0x12` | `DS5_ACT_ZERO_HIPS_FLOOR` | `arg_u8 = ZERO_FLOOR_OP_* (0 check / 1 commit / 2 show)`，其餘全零 | `result_i16[0..3]` = LF/LR/RF/RR 偏移 (mrad)，`detail_u32` = 32-bit 診斷位圖 |
| `0x13` | `DS5_ACT_READ_HIP_DIAG` | `arg_u8`: 0..3 hips, 4..7 raw, 8..34 CAN, 35..38 heartbeat, 39..56 clear-TX/errors/queues, 57..60 SETUP；其餘全零 | 快照內容經 `0x85` CLI 文字流回傳；非法參數回 `ACK_ERR_INVALID_ARG`，互斥鎖忙回 `ACK_ERR_UNSUPPORTED` |
| `0x14` | `DS5_ACT_ZERO_HIPS_MEASURED` | `arg_u8`: 0/1 實測預覽/應用 `[Lx,Lz,Rx,Rz]` mm；2/3 豎直小腿預覽/應用 (`i16` 全零)，`f32` 全零 | 僅寫入 RAM 偏移（不持久化 Flash） |
| `0x15` | `DS5_ACT_CLEAR_HIP_ERROR` | `arg_u8`: LF/LR/RF/RR 索引 `0..3`（僅失能態），其餘全零 | 排隊標準 MIT `0xFB`；OK 時 `result_i16 = [hipIdx, hipId, bus+1, 0]`；未失能/忙回 `ACK_ERR_ARMED` |
| `0x16` | `DS5_ACT_SET_IDLE_HIP_POLL` | 僅失能態：`arg_u8 = mask (0..15)`, `i16[0] = duration (1..30000ms)`, `i16[1] = interval (8..1000ms)`，其餘全零 | 到期或停機自動恢復預設；OK 時 `result_i16 = [mask, durationMs, intervalMs, 0]` |
| `0x17` | `DS5_ACT_STAND_PREFLIGHT` | V1 只讀 P2 預檢：`arg_u8 = 1`, `i16[0..1] = nonce` (非零)，`i16[2..3]` 與 `f32` 全零 | `result_i16 = [RlFault, 0x5102, cfgVerLo, cfgVerHi]`, `detail_u32 = nonce`, `reserved = 0`；發出起 500 ms 有效 |

## 5. 上游變更摘要（`f3aeb4b..aabaf7a`）

1. `dad340d` (2026-12-23)：`feat(mc02): enforce CAN bus isolation and add M2006 ID5 (0x1FF) support`
2. `4cf5407` (2026-12-23)：`fix(mc02): repair libxr fdcan patch and SendDji200 memcpy; update P2 prebuilt ELF`
3. `a6c8cd0` (2026-12-23)：`chore(mc02): sync control, floor-zero, safety tests, offline CAN sim tools and sim logs`
4. `100a8c8` (2026-12-23)：`fix(control): keep full hip_kd during SoftStart to prevent deep-crouch overshoot`
5. `aabaf7a` (2026-12-23)：`feat(rl): integrate v3b best W8A16 weights and rebuild P2/P5 firmware`

## 6. 跨會話確認郵件記錄（待 Coordinator 統一 `check` 收信）

| 目標會話 | 類型 | 傳送方式 | Message ID |
| --- | --- | --- | --- |
| `nuc` / `orca_session_id:6fe4ba46-0c89-4944-960d-85f534f3a35a` | `question` | `--on nuc`（依 `orca orchestration send --help`，Agent 端 `--environment` 不投遞郵件） | `msg_a2b019732158` |
| 本地 `orca_session_id:5c505bb3-4504-4a3b-ab06-7e9afc7a7941`（步兵RL） | `question` | 本地直投 | `msg_ee1cc6133bc4` |
| 本地 `orca_session_id:839ad4b5-4ca8-4678-9788-ca71eaa34942`（網頁調試上位機開發） | `status` | 本地直投 | `msg_fd513e57349e` |
