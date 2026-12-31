/* UI View Builders & Targeted DOM Updaters for LabConsole v4 (ORBIT TERMINAL × LOSEVA.PRO) */
"use strict";

(function (global) {
  const FONT_5X7 = {
    A: ["01110", "10001", "10001", "11111", "10001", "10001", "10001"],
    B: ["11110", "10001", "10001", "11110", "10001", "10001", "11110"],
    C: ["01110", "10001", "10000", "10000", "10000", "10001", "01110"],
    D: ["11110", "10001", "10001", "10001", "10001", "10001", "11110"],
    E: ["11111", "10000", "10000", "11110", "10000", "10000", "11111"],
    F: ["11111", "10000", "10000", "11110", "10000", "10000", "10000"],
    G: ["01110", "10001", "10000", "10111", "10001", "10001", "01110"],
    H: ["10001", "10001", "10001", "11111", "10001", "10001", "10001"],
    I: ["01110", "00100", "00100", "00100", "00100", "00100", "01110"],
    J: ["00111", "00010", "00010", "00010", "10010", "10010", "01100"],
    K: ["10001", "10010", "10100", "11000", "10100", "10010", "10001"],
    L: ["10000", "10000", "10000", "10000", "10000", "10000", "11111"],
    M: ["10001", "11011", "10101", "10101", "10001", "10001", "10001"],
    N: ["10001", "11001", "10101", "10011", "10001", "10001", "10001"],
    O: ["01110", "10001", "10001", "10001", "10001", "10001", "01110"],
    P: ["11110", "10001", "10001", "11110", "10000", "10000", "10000"],
    Q: ["01110", "10001", "10001", "10001", "10101", "10010", "01101"],
    R: ["11110", "10001", "10001", "11110", "10100", "10010", "10001"],
    S: ["01111", "10000", "10000", "01110", "00001", "00001", "11110"],
    T: ["11111", "00100", "00100", "00100", "00100", "00100", "00100"],
    U: ["10001", "10001", "10001", "10001", "10001", "10001", "01110"],
    V: ["10001", "10001", "10001", "10001", "10001", "01010", "00100"],
    W: ["10001", "10001", "10001", "10101", "10101", "11011", "10001"],
    X: ["10001", "10001", "01010", "00100", "01010", "10001", "10001"],
    Y: ["10001", "10001", "01010", "00100", "00100", "00100", "00100"],
    Z: ["11111", "00001", "00010", "00100", "01000", "10000", "11111"],
    "0": ["01110", "10011", "10101", "10101", "11001", "10001", "01110"],
    "1": ["00100", "01100", "00100", "00100", "00100", "00100", "01110"],
    "2": ["01110", "10001", "00001", "00110", "01000", "10000", "11111"],
    "3": ["11110", "00001", "00001", "01110", "00001", "00001", "11110"],
    "4": ["00010", "00110", "01010", "10010", "11111", "00010", "00010"],
    "5": ["11111", "10000", "10000", "11110", "00001", "00001", "11110"],
    "6": ["01110", "10000", "10000", "11110", "10001", "10001", "01110"],
    "7": ["11111", "00001", "00010", "00100", "01000", "01000", "01000"],
    "8": ["01110", "10001", "10001", "01110", "10001", "10001", "01110"],
    "9": ["01110", "10001", "10001", "01111", "00001", "00001", "01110"],
    "-": ["00000", "00000", "00000", "11111", "00000", "00000", "00000"],
    "/": ["00001", "00010", "00010", "00100", "01000", "01000", "10000"],
    ".": ["00000", "00000", "00000", "00000", "00000", "01100", "01100"],
    ":": ["00000", "01100", "01100", "00000", "01100", "01100", "00000"],
    "+": ["00000", "00100", "00100", "11111", "00100", "00100", "00000"],
    "!": ["00100", "00100", "00100", "00100", "00100", "00000", "00100"],
    " ": ["000", "000", "000", "000", "000", "000", "000"],
  };

  function dotTextSvg(text, opts = {}) {
    const clean = String(text || "").toUpperCase();
    const pitch = Number(opts.pitch || 4.0);
    const r = Number(opts.r || 1.38);
    let xOff = 0;
    let dots = "";
    for (const ch of clean) {
      const glyph = FONT_5X7[ch] || FONT_5X7[" "];
      const cols = glyph[0].length;
      for (let row = 0; row < 7; row++) {
        const line = glyph[row];
        for (let col = 0; col < cols; col++) {
          if (line[col] === "1") {
            const cx = (xOff + col * pitch + r).toFixed(1);
            const cy = (row * pitch + r).toFixed(1);
            dots += `<circle cx="${cx}" cy="${cy}" r="${r}"/>`;
          }
        }
      }
      xOff += (cols + 1.35) * pitch;
    }
    const vbW = Math.max(8, Math.ceil(xOff));
    const vbH = Math.ceil(7 * pitch);
    const cls = `dot-heading${opts.spot ? " spot" : ""}`;
    return `<svg class="${cls}" viewBox="0 0 ${vbW} ${vbH}" fill="currentColor" role="img" aria-label="${esc(clean)}">${dots}</svg>`;
  }

  const SVG_ICONS = {
    globeWire(mode = "offline") {
      const dash = mode === "demo" ? ' stroke-dasharray="3 2.5"' : "";
      const pulse = mode === "live"
        ? '<circle cx="14" cy="14" r="2.2" fill="currentColor" stroke="none"/>'
        : "";
      return `<svg width="24" height="24" viewBox="0 0 28 28" fill="none" stroke="currentColor" stroke-width="1.3"${dash}><circle cx="14" cy="14" r="11"/><ellipse cx="14" cy="14" rx="5.5" ry="11"/><line x1="3" y1="14" x2="25" y2="14"/><path d="M5.2 8.2 Q14 11.2 22.8 8.2"/><path d="M5.2 19.8 Q14 16.8 22.8 19.8"/>${pulse}</svg>`;
    },
    dotArrowBlock() {
      return '<svg width="26" height="26" viewBox="0 0 46 46" fill="currentColor"><circle cx="4" cy="4" r="2.2"/><circle cx="12" cy="4" r="2.2"/><circle cx="20" cy="4" r="2.2"/><circle cx="28" cy="4" r="2.2"/><circle cx="36" cy="4" r="2.2"/><circle cx="4" cy="12" r="2.2"/><circle cx="12" cy="12" r="2.2"/><circle cx="20" cy="12" r="2.2"/><circle cx="4" cy="20" r="2.2"/><circle cx="12" cy="20" r="2.2"/><circle cx="4" cy="28" r="2.2"/><circle cx="4" cy="36" r="2.2"/><path d="M26 26 L40 26 L40 40 M40 26 L23 43" stroke="currentColor" stroke-width="2.8" fill="none"/></svg>';
    },
    radarDome() {
      return '<svg width="36" height="22" viewBox="0 0 44 24" fill="none" stroke="currentColor" stroke-width="1.35"><path d="M4 22 A18 18 0 0 1 40 22 Z"/><path d="M10 22 A12 12 0 0 1 34 22"/><line x1="22" y1="22" x2="22" y2="4"/><line x1="22" y1="22" x2="9" y2="9"/><line x1="22" y1="22" x2="35" y2="9"/></svg>';
    },
    orbitTarget() {
      return '<svg width="24" height="24" viewBox="0 0 32 32" fill="none" stroke="currentColor" stroke-width="1.35"><circle cx="16" cy="16" r="12"/><circle cx="16" cy="16" r="4.2" fill="currentColor" stroke="none"/><circle cx="24.5" cy="24.5" r="1.8" fill="currentColor" stroke="none"/><line x1="2" y1="16" x2="6" y2="16"/><line x1="26" y1="16" x2="30" y2="16"/></svg>';
    },
    coilSpring() {
      return '<svg width="30" height="20" viewBox="0 0 36 24" fill="none" stroke="currentColor" stroke-width="1.3"><ellipse cx="10" cy="12" rx="5.5" ry="8.5" transform="rotate(-18 10 12)"/><ellipse cx="15.5" cy="12" rx="5.5" ry="8.5" transform="rotate(-18 15.5 12)"/><ellipse cx="21" cy="12" rx="5.5" ry="8.5" transform="rotate(-18 21 12)"/><ellipse cx="26.5" cy="12" rx="5.5" ry="8.5" transform="rotate(-18 26.5 12)"/></svg>';
    },
    checkerStrip() {
      return '<svg width="44" height="12" viewBox="0 0 80 20" fill="currentColor"><rect x="0" y="0" width="10" height="10"/><rect x="20" y="0" width="10" height="10"/><rect x="40" y="0" width="10" height="10"/><rect x="60" y="0" width="10" height="10"/><rect x="10" y="10" width="10" height="10"/><rect x="30" y="10" width="10" height="10"/><rect x="50" y="10" width="10" height="10"/><rect x="70" y="10" width="10" height="10"/></svg>';
    },
    dotArray(rows = 3, cols = 12) {
      let out = "";
      for (let r = 0; r < rows; r++) {
        for (let c = 0; c < cols; c++) {
          out += `<circle cx="${3 + c * 6.5}" cy="${3 + r * 6}" r="1.45"/>`;
        }
      }
      return `<svg width="${Math.ceil(cols * 6.5)}" height="${rows * 6}" viewBox="0 0 ${Math.ceil(cols * 6.5)} ${rows * 6}" fill="currentColor">${out}</svg>`;
    },
    renderVBadge(label, tone = "") {
      const cls = tone ? `status-vbadge ${tone}` : "status-vbadge";
      return `<span class="${cls}">${esc(label)}</span>`;
    },
  };

  function computeOrbitStatus(st) {
    const status = (st && st.status) || {};
    const tlm = st && st.tlm;
    const ext = st && st.ext;
    const online = Boolean(status.link_connected);
    const stale = Boolean(status.is_stale);
    const recActive = Boolean(status.recorder && status.recorder.active);
    const mode = String(status.link_mode || "");
    const linkState = !online ? "offline" : (mode === "demo" ? "demo" : "live");
    const sm = ext && typeof ext.standup_mode === "number" ? ext.standup_mode : (st ? st.uiStandupMode : 0);
    const isLqr = sm === 1 || sm === 3;

    let ghostText = "STANDBY";
    let badgeText = "UNIT 04";
    let badgeTone = "";

    const histFaultOk = Boolean(
      tlm && (tlm.rl_fault === 5 || tlm.rl_fault === 7 || tlm.rl_fault === 13)
      && isHistoricalFaultNonBlocking(
        tlm,
        classifyStage0Readiness(
          online && !stale ? tlm : null,
          resolveStage0Active(st, resolveActiveProfileIdx(st)),
          resolveActiveProfileIdx(st),
          st ? st.lastSafeProfile : null
        )
      )
    );

    if (tlm && tlm.rl_fault && !histFaultOk) {
      ghostText = "FAULT";
      badgeText = "FAULT";
      badgeTone = "fail";
    } else if (!online) {
      ghostText = "NO LINK";
      badgeText = "OFFLINE";
      badgeTone = "offline";
    } else if (stale) {
      ghostText = "STALE";
      badgeText = "STALE";
      badgeTone = "warn";
    } else if (recActive) {
      ghostText = "REC 148";
      badgeText = "REC";
      badgeTone = "fail";
    } else if (tlm && tlm.is_hw_enabled) {
      ghostText = isLqr ? "LQR 04" : "RL-RUN";
      badgeText = isLqr ? "LQR 04" : "RL RUN";
      badgeTone = "";
    } else if (tlm && tlm.is_armed) {
      ghostText = "ARMED 04";
      badgeText = "ARMED";
      badgeTone = "warn";
    }

    return { ghostText, badgeText, badgeTone, linkState };
  }

  function renderMatrixBar(id, opts = {}) {
    const cols = Number(opts.cols || 36);
    const cells = [];
    for (let i = 0; i < cols; i++) {
      cells.push('<span class="seg-col"><span class="seg-cell"></span><span class="seg-cell"></span><span class="seg-cell"></span></span>');
    }
    const head = (opts.labelLeft || opts.labelRightId || opts.labelRight)
      ? `<div class="seg-head"><span>${esc(opts.labelLeft || "")}</span><output${opts.labelRightId ? ` id="${esc(opts.labelRightId)}"` : ""}>${esc(opts.labelRight || "--")}</output></div>`
      : "";
    const ticks = Array.isArray(opts.ticks) && opts.ticks.length
      ? `<div class="seg-ticks">${opts.ticks.map((t) => `<span>${esc(t)}</span>`).join("")}</div>`
      : "";
    return `<div class="seg-wrap">${head}<div id="${esc(id)}" class="seg-matrix" data-cols="${cols}">${cells.join("")}</div>${ticks}</div>`;
  }

  function updateMatrixBar(elOrId, frac, opts = {}) {
    const el = typeof elOrId === "string" ? document.getElementById(elOrId) : elOrId;
    if (!el || !el.children) return;
    const cols = el.children.length;
    if (!cols) return;
    const clamped = Number.isFinite(frac) ? Math.max(0, Math.min(1, frac)) : 0;
    const litCount = Math.round(clamped * cols);
    const warnAt = typeof opts.warnFrac === "number" ? Math.floor(opts.warnFrac * cols) : cols + 1;
    const dangerAt = typeof opts.dangerFrac === "number" ? Math.floor(opts.dangerFrac * cols) : cols + 1;
    const peakCol = (typeof opts.peakFrac === "number" && opts.peakFrac > 0)
      ? Math.min(cols - 1, Math.max(0, Math.round(Math.min(1, opts.peakFrac) * cols) - 1))
      : -1;
    const useSpot = Boolean(opts.spot);

    for (let i = 0; i < cols; i++) {
      let cls = "seg-col";
      if (i < litCount) {
        if (i >= dangerAt) cls += " danger";
        else if (i >= warnAt) cls += " warn";
        else if (useSpot) cls += " spot";
        else cls += " lit";
      } else if (i === peakCol) {
        cls += " peak";
      }
      if (el.children[i].className !== cls) {
        el.children[i].className = cls;
      }
    }
  }

  function esc(s) {
    return String(s ?? "")
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  function fmtBytes(b) {
    const n = Number(b || 0);
    if (n < 1024) return `${n} B`;
    if (n < 1048576) return `${(n / 1024).toFixed(1)} KB`;
    if (n < 1073741824) return `${(n / 1048576).toFixed(2)} MB`;
    return `${(n / 1073741824).toFixed(2)} GB`;
  }

  function fmtClockMs(ms) {
    const total = Math.max(0, Math.floor((ms || 0) / 1000));
    const h = String(Math.floor(total / 3600)).padStart(2, "0");
    const m = String(Math.floor((total % 3600) / 60)).padStart(2, "0");
    const s = String(total % 60).padStart(2, "0");
    return `${h}:${m}:${s}`;
  }

  function panel(idx, title, tag, body, full = false, opts = {}) {
    const dotHtml = opts.dotTitle ? dotTextSvg(opts.dotTitle, { spot: Boolean(opts.spotTitle) }) : "";
    const ghostHtml = opts.ghost ? `<div class="panel-ghost" aria-hidden="true">${esc(opts.ghost)}</div>` : "";
    const cls = `panel${full ? " full" : ""}${opts.oledAccent ? " oled-accent" : ""}`;
    return `<article class="${cls}">
      ${ghostHtml}
      <header><output class="idx">${String(idx).padStart(2, "0")}</output><div class="panel-head-titles">${dotHtml}<h3>${esc(title)}</h3></div><code>${esc(tag)}</code></header>
      <section>${body}</section>
    </article>`;
  }

  function bandHtml(idx, title, tag, rightHtml = "", st = null, extraGlyph = "") {
    const orbit = computeOrbitStatus(st);
    return `<div id="band">
      <div class="band-idx">${String(idx).padStart(2, "0")}</div>
      <div class="band-meta">
        <div class="band-title-row"><span class="band-dot-o" aria-hidden="true"></span><h2>${esc(title)}</h2></div>
        <code>${esc(tag)}</code>
      </div>
      <div class="band-right">
        ${rightHtml}
        <div class="micro-cluster" aria-hidden="true">
          ${extraGlyph ? `<span class="micro-glyph">${extraGlyph}</span>` : ""}
          <span id="band-globe" class="micro-globe ${orbit.linkState}">${SVG_ICONS.globeWire(orbit.linkState)}</span>
          <span class="micro-glyph">${SVG_ICONS.dotArrowBlock()}</span>
          <span id="band-vbadge" class="status-vbadge${orbit.badgeTone ? ` ${orbit.badgeTone}` : ""}">${esc(orbit.badgeText)}</span>
        </div>
      </div>
    </div>`;
  }

  // ---- 01 LINK ----
  function renderLinkTab(st) {
    const status = st.status || {};
    const mode = st.uiLinkMode || (status.link_mode === "disconnected" ? "udp" : status.link_mode) || "udp";
    const connected = Boolean(status.link_connected);
    const activeMode = status.link_mode || "disconnected";
    const pyserialOk = Boolean(status.pyserial_available);

    let modeForm = "";
    if (mode === "udp") {
      modeForm = `<div class="grid-2">
        <label class="stack"><small>PICO 2 W HOST IP</small><input type="text" id="inp-pico-host" value="${esc(st.picoHostInput)}"></label>
        <label class="stack"><small>UDP PORT</small><input type="number" id="inp-pico-port" value="${esc(st.picoPortInput)}" min="1" max="65535"></label>
      </div>
      <p>Pico 2 W SoftAP 預設熱點 <code>MC02-RL-XXXX</code>，密碼 <code>mc02balance</code>，閘道 <code>192.168.4.1:14550</code>。</p>`;
    } else if (mode === "demo") {
      const scen = st.demoScenario || "nominal";
      modeForm = `<div class="stack">
        <small>OFFLINE PHYSICS SCENARIO // 50HZ</small>
        <div class="grid-2">
          <button type="button" data-act="demo-scen:nominal" aria-pressed="${scen === "nominal"}">NOMINAL STAND</button>
          <button type="button" data-act="demo-scen:step" aria-pressed="${scen === "step"}">STEP DISTURBANCE</button>
          <button type="button" data-act="demo-scen:limit" aria-pressed="${scen === "limit"}">JOINT LIMIT TEST</button>
          <button type="button" data-act="demo-scen:v63_mcu" aria-pressed="${scen === "v63_mcu"}">v6.3 MCU (0x82 ONLY)</button>
        </div>
      </div>`;
    } else {
      const opts = (st.serialPorts || []).map((p) =>
        `<option value="${esc(p.device)}" ${p.device === st.serialPortInput ? "selected" : ""}>${esc(p.device)} ${p.description ? "- " + esc(p.description) : ""}</option>`
      ).join("");
      modeForm = `<div class="stack">
        ${pyserialOk
          ? `<span class="badge">PYSERIAL READY</span>`
          : `<span class="badge warn">未安裝 pyserial (可選依賴)</span><p>UDP 與 Demo 模式無需安裝任何套件；若需有線 USB-UART 調試，請執行 <code>pip install pyserial</code>。</p>`}
        <div class="row">
          <select id="inp-serial-port" aria-label="串口裝置">${opts || '<option value="">-- 未偵測到串口裝置 --</option>'}</select>
          <button type="button" data-act="refresh-serial" style="flex:0 0 110px">重新掃描</button>
        </div>
        <label class="stack"><small>BAUDRATE</small><input type="number" id="inp-serial-baud" value="${esc(st.serialBaudInput || 921600)}"></label>
      </div>`;
    }

    const transportBody = `
      <div class="group">
        <button type="button" data-act="link-mode:udp" aria-pressed="${mode === "udp"}">Wi-Fi UDP 14550</button>
        <button type="button" data-act="link-mode:demo" aria-pressed="${mode === "demo"}">Demo 物理模擬</button>
        <button type="button" data-act="link-mode:serial" aria-pressed="${mode === "serial"}">USB-UART 串口</button>
      </div>
      ${modeForm}
      <div class="row">
        <button type="button" data-act="connect-link" class="primary">${activeMode === mode && (connected || mode === "udp") ? "重新連線" : "啟動連線"}</button>
        <button type="button" data-act="disconnect-link" ${activeMode === "disconnected" ? "disabled" : ""}>斷開連線</button>
      </div>
      <div class="well mono" id="link-msg-box">${esc(status.link_message || "待命")}</div>
    `;

    const healthBody = `
      <div class="matrix" style="--cols:3">
        <div><label>遙測速率</label><output id="lk-hz">-- Hz</output></div>
        <div><label>累計遙測幀</label><output id="lk-rx">0</output></div>
        <div><label>累計下發指令</label><output id="lk-tx">0</output></div>
        <div><label>CRC / 幀錯</label><output id="lk-crc">0</output></div>
        <div><label>CLI 分片/行</label><output id="lk-cli">0 / 0</output></div>
        <div><label>WS 客戶端</label><output id="lk-ws">1</output></div>
      </div>
      <canvas id="link-beat-bar" class="strip"></canvas>
      ${renderMatrixBar("mb-link-hz", { labelLeft: "TELEMETRY RATE (0..50 HZ)", labelRightId: "mb-link-hz-lbl", ticks: ["0", "25%", "50%", "75%", "50Hz"] })}
      <div class="between">
        <span class="badge ${st.ext ? "" : "warn"}" id="lk-ext-badge">${st.ext ? "0x82 + 0x86 FULL" : "0x82 ONLY (v6.3)"}</span>
        <small id="lk-proto">${esc(status.protocol || "MC02-V4")}</small>
      </div>
    `;

    const ds5OnlineLink = Boolean(
      (st.bridge && st.bridge.is_bt_connected)
      || (status.ds5_online)
      || (st.tlm && !status.is_stale && st.tlm.is_ds5_online)
    );
    const ds5RawLink = Number(
      (st.bridge && st.bridge.ds5_battery > 0)
        ? st.bridge.ds5_battery
        : (status.ds5_battery_raw || (st.tlm && !status.is_stale ? st.tlm.ds5_battery : 0) || 0)
    );
    const ds5LowLink = isDs5LowBattery(ds5OnlineLink, ds5RawLink);
    const ds5LblLink = formatDs5BatteryLabel(ds5RawLink);
    const ds5Body = `
      <div class="matrix" style="--cols:2">
        <div><label>藍牙狀態</label><output id="ds5-bt">--</output></div>
        <div><label>手柄電量</label><div class="between" style="gap:6px"><output id="ds5-bat">${esc(ds5LblLink)}</output><span id="ds5-bat-badge" class="badge ${ds5LowLink ? "fail" : (ds5RawLink > 0 ? "" : "outline")}">${esc(ds5LowLink ? `LOW ${ds5LblLink}` : (ds5RawLink > 0 ? "OK" : "--"))}</span></div></div>
        <div><label>DS5 MAC</label><output id="ds5-mac" style="font-size:13px">--</output></div>
        <div><label>Pico Uptime / MC02</label><output id="ds5-up" style="font-size:13px">--</output></div>
      </div>
      ${renderMatrixBar("mb-ds5-bat", { labelLeft: "DUALSENSE BATTERY", labelRightId: "mb-ds5-bat-lbl" })}
      <div class="grid-3">
        <button type="button" data-act="pico-mac-lock:1">鎖定當前 MAC (0x21)</button>
        <button type="button" data-act="pico-mac-lock:0">解除 MAC 白名單</button>
        <button type="button" data-act="pico-forget-bt" class="caution-btn">清除藍牙金鑰 (0x22)</button>
      </div>
      <div class="well stack">
        <small>DS5 燈條與雙馬達震動測試 (0x20) / BOOTSEL 刷機 (0x23)</small>
        <div class="grid-4">
          <label class="stack"><small>R</small><input type="number" id="led-r" min="0" max="255" value="0"></label>
          <label class="stack"><small>G</small><input type="number" id="led-g" min="0" max="255" value="200"></label>
          <label class="stack"><small>B</small><input type="number" id="led-b" min="0" max="255" value="255"></label>
          <label class="stack"><small>RUMBLE</small><input type="number" id="led-rumble" min="0" max="255" value="120"></label>
        </div>
        <div class="row">
          <button type="button" data-act="pico-led-test">發送燈條與震動測試</button>
          <button type="button" data-act="pico-bootsel" class="${st.pendingBootsel ? "danger" : "caution-btn"}">${st.pendingBootsel ? "再次點擊確認重啟進 BOOTSEL (0x23/0xB0)" : "進入 BOOTSEL 刷機 (0x23)"}</button>
          <button type="button" data-act="pico-get-version">查詢 Pico 版本 (0x25)</button>
        </div>
        <div class="well mono v63-echo" id="pico-ver-box">${st.picoVersion ? esc(`v${st.picoVersion.version} | proto=${st.picoVersion.proto_ver} | hash=0x${st.picoVersion.git_short_hash} | caps=${(st.picoVersion.capabilities || []).join(", ") || "NONE"} (0x${Number(st.picoVersion.capability_flags || 0).toString(16).toUpperCase()})`) : "尚未查詢 Pico 韌體版本 (0x25)"}</div>
      </div>
    `;

    const prefBody = `
      <div class="stack">
        <small>介面色板 (LABCONSOLE V3)</small>
        <div class="group">
          <button type="button" data-act="theme:0" aria-pressed="${!st.daylight}">VOID LAB (深色)</button>
          <button type="button" data-act="theme:1" aria-pressed="${st.daylight}">PAPER DAYLIGHT (高對比白底)</button>
        </div>
        <small>HUD 重繪更新率</small>
        <div class="group">
          <button type="button" data-act="hud:50" aria-pressed="${st.hudHz === 50}">50 Hz (實時)</button>
          <button type="button" data-act="hud:20" aria-pressed="${st.hudHz === 20}">20 Hz (省電)</button>
        </div>
        <div class="row">
          <button type="button" data-act="toggle-sound" aria-pressed="${st.sound}">按鍵提示音: ${st.sound ? "開" : "關"}</button>
        </div>
      </div>
    `;

    const wpm = st.wpm || status.wpm_pro || {};
    const wpmEnabled = Boolean(wpm.enabled);
    const wpmConnected = Boolean(wpm.connected);
    const wpmDiscovering = Boolean(wpm.discovering);
    const wpmSample = wpm.sample || {};
    const fmtW = (v, unit, d = 2) => (v !== null && v !== undefined && Number.isFinite(Number(v))) ? `${Number(v).toFixed(d)} ${unit}` : `-- ${unit}`;
    const sagTxt = wpm.max_sag_pct != null ? `${Number(wpm.sag_pct ?? wpm.max_sag_pct).toFixed(1)}% (max ${Number(wpm.max_sag_pct).toFixed(1)}%)` : "-- %";
    const tempsTxt = (wpmSample.board_temp_c != null || wpmSample.chip_temp_c != null)
      ? `${wpmSample.board_temp_c != null ? Number(wpmSample.board_temp_c).toFixed(1) : "--"} / ${wpmSample.chip_temp_c != null ? Number(wpmSample.chip_temp_c).toFixed(1) : "--"} C`
      : "-- / -- C";
    const prot = wpmSample.protect || {};
    const tripped = ["otp", "ovp", "uvp", "ocp"].filter((k) => prot[k]).map((k) => k.toUpperCase());
    const iTxt = wpmSample.current_a != null
      ? `${Number(wpmSample.current_a).toFixed(2)} A${wpm.i_peak_abs_a != null ? ` (|pk| ${Number(wpm.i_peak_abs_a).toFixed(2)})` : ""}`
      : "-- A";
    const netExtra = [
      wpmSample.wifi_ap_ssid ? `SSID:${wpmSample.wifi_ap_ssid}` : "",
      wpmSample.wifi_ip ? `IP:${wpmSample.wifi_ip}` : "",
    ].filter(Boolean).join(" | ");
    const metaTxt = wpmSample.voltage_v != null
      ? `OUT:${wpmSample.output_on === false ? "OFF" : "ON"} | BYPASS:${wpmSample.protect_bypassed ? "YES" : "NO"} | PROT:${tripped.length ? tripped.join("+") : "OK"} | WiFi:${wpmSample.wifi_mode || "--"}${netExtra ? ` | ${netExtra}` : ""} | meter:${wpmSample.meter_time_ms ?? "--"}ms`
      : "尚未取得 WPM-PRO 狀態";
    const wpmBody = `
      <div class="between">
        <small>主機側零代理只讀 HTTP GET /api/state (timeout ≤ 4.0s / poll 3.5s，不經 Pico/MCU)</small>
        <span id="wpm-badge" class="badge ${wpmConnected ? "" : ((wpmEnabled || wpmDiscovering) ? "warn" : "outline")}">${wpmDiscovering ? "SCANNING" : (wpmConnected ? "LIVE" : (wpmEnabled ? (wpm.stale ? "STALE" : "POLLING") : "STOPPED"))}</span>
      </div>
      <div class="row" style="flex-wrap:wrap">
        <label class="stack" style="flex:2"><small>WPM-PRO URL (/api/state)</small><input type="text" id="inp-wpm-url" placeholder="http://192.168.4.1/api/state (或點擊右側自動掃描)" value="${esc(st.wpmUrlInput || wpm.url || "")}"></label>
        <label class="stack" style="flex:0 0 90px"><small>POLL HZ</small><input type="number" id="inp-wpm-hz" min="0.5" max="10" step="0.5" value="${esc(st.wpmHzInput || wpm.poll_hz || 2)}"></label>
        <button type="button" data-act="wpm-discover" style="flex:0 0 210px;align-self:end" ${wpmDiscovering ? "disabled" : ""}>${wpmDiscovering ? "掃描中..." : "自動掃描 192.168.4.1 / .100..107"}</button>
        <button type="button" data-act="wpm-toggle" class="${wpmEnabled ? "danger" : "primary"}" style="flex:0 0 140px;align-self:end">${wpmEnabled ? "停止輪詢" : "啟動輪詢"}</button>
        <button type="button" data-act="wpm-reset-sag" style="flex:0 0 115px;align-self:end">重置壓降基準</button>
      </div>
      <div class="matrix" style="--cols:7">
        <div><label>Voltage</label><output id="wpm-v">${fmtW(wpmSample.voltage_v, "V", 2)}</output></div>
        <div><label>Current</label><output id="wpm-i">${esc(iTxt)}</output></div>
        <div><label>Power</label><output id="wpm-p">${fmtW(wpmSample.power_w, "W", 1)}</output></div>
        <div><label>Bus Sag (&lt;10%)</label><output id="wpm-sag">${esc(sagTxt)}</output></div>
        <div><label>Energy</label><output id="wpm-e">${fmtW(wpmSample.energy_mwh, "mWh", 1)}</output></div>
        <div><label>Charge</label><output id="wpm-q">${fmtW(wpmSample.charge_mah, "mAh", 1)}</output></div>
        <div><label>Board / Chip °C</label><output id="wpm-temps">${esc(tempsTxt)}</output></div>
      </div>
      ${renderMatrixBar("mb-wpm-pwr", { labelLeft: "WPM-PRO POWER LOAD (0..300 W)", labelRightId: "mb-wpm-pwr-lbl", ticks: ["0W", "75W", "150W", "225W", "300W"] })}
      <div class="well"><small id="wpm-meta" class="mono">${esc(metaTxt)}</small></div>
      <div class="between"><small id="wpm-err">${esc(wpm.last_error || "待命 (零代理 GET /api/state，AP 192.168.4.1 / STA 192.168.4.100..107)")}</small><small id="wpm-cnt">RX ${wpm.rx_count || 0} / ERR ${wpm.error_count || 0}</small></div>
    `;

    return bandHtml(1, "無線鏈路與手柄橋接", "TRANSPORT // UDP-14550 // SERIAL // SIM", "", st, SVG_ICONS.dotArray(3, 10))
      + renderWrapAlertHtml(st, "link")
      + `<div class="panels">
        ${panel(1, "傳輸模式選擇", activeMode.toUpperCase(), transportBody, false, { dotTitle: "TRANSPORT" })}
        ${panel(2, "鏈路健康與統計", "RX // 50HZ", healthBody, false, { dotTitle: "LINK HZ", spotTitle: true })}
        ${panel(3, "Pico 2 W 與 DualSense", "0x84 // 0x20..0x25", ds5Body, false, { dotTitle: "PICO DS5" })}
        ${panel(4, "工作站偏好設定", "HUD // THEME", prefBody, false, { dotTitle: "SYSTEM" })}
        ${panel(5, "WPM-PRO 無線功率計 (選配 / HTTP GET)", "HTTP /api/state", wpmBody, true, { dotTitle: "WPM PWR", ghost: "POWER", oledAccent: true })}
      </div>`;
  }

  // ---- 02 INPUT (KEYMAP) ----
  function renderInputTab(st) {
    const km = global.MC02Keymap;
    const draft = st.keymapDraft;
    if (!draft) {
      return bandHtml(2, "DualSense 動態鍵位與曲線", "0x04 // 0x87 KEYMAP") + `<div class="well">等待鍵位資料初始化…</div>`;
    }
    const conflicts = km.detectConflicts(draft);
    const hasErr = conflicts.some((c) => c.severity === "ERROR");

    const presetBtns = (st.presets || []).map((p) =>
      `<button type="button" data-act="km-preset:${p.presetId}" aria-pressed="${draft.presetId === p.presetId && !st.keymapDirty}">
        <div>${esc(p.name)}</div><small>${esc(p.teamTag)}</small>
      </button>`
    ).join("");

    const presetBody = `
      <div class="grid-3">${presetBtns}</div>
      <div class="row">
        <button type="button" data-act="km-pull">從 Pico 讀取 (0x24)</button>
        <button type="button" data-act="km-push" class="primary" ${hasErr ? "disabled" : ""}>下發並同步至 Pico (0x04)</button>
      </div>
      <div class="row">
        <button type="button" data-act="km-toggle-persist" aria-pressed="${draft.persistToFlash}">寫入 Pico Flash: ${draft.persistToFlash ? "開" : "關"}</button>
        <button type="button" data-act="km-toggle-latch" aria-pressed="${draft.deadmanLatchMode}">Deadman 鎖存 (Latch): ${draft.deadmanLatchMode ? "開" : "關"}</button>
      </div>
      <div class="row">
        <button type="button" data-act="km-export">匯出 JSON</button>
        <button type="button" data-act="km-import-toggle">匯入 JSON</button>
      </div>
      <div id="km-json-box" ${st.kmJsonOpen ? "" : "hidden"} class="stack">
        <textarea id="km-json-text" rows="5" placeholder="貼上 Android / PC 匯出之 Keymap JSON">${esc(st.kmJsonText || "")}</textarea>
        <button type="button" data-act="km-import-apply">套用匯入 JSON</button>
      </div>
    `;

    const btnPills = km.DS5_BUTTONS.map((b) =>
      `<button type="button" class="btn-pill" id="ds5-btn-${b.bit}" disabled>${esc(b.short)}</button>`
    ).join("");

    const radarBody = `
      <canvas id="ds5-radar" class="stage"></canvas>
      <div class="grid-4">${btnPills}</div>
      <small>即時顯示 Pico 0x84 回報之 DualSense 原始輸入，支援於右側按「抓包」直接重綁。</small>
    `;

    const axesHtml = km.ROBOT_AXES.map((ax) => {
      const bind = draft.axes[ax.idx] || { sourceId: 0, invert: false, deadzonePct: 0, expoPct: 0, scalePct: 100 };
      const srcOpts = km.PHYSICAL_SOURCES.map((s) =>
        `<option value="${s.id}" ${s.id === bind.sourceId ? "selected" : ""}>${esc(s.label)}</option>`
      ).join("");
      return `<details class="axis-card" data-axis-idx="${ax.idx}" ${st.openedAxes.has(ax.idx) ? "open" : ""}>
        <summary>
          <div><strong>AX0${ax.idx + 1} ${esc(ax.code)}</strong><br><small>${esc(ax.label)}</small></div>
          <div class="stack" style="gap:4px">
            <div class="between"><small>RAW</small><output id="ax-raw-${ax.idx}">0.00</output></div>
            <div class="between"><small>OUT</small><output id="ax-out-${ax.idx}">0.00</output></div>
          </div>
          <canvas id="ax-curve-${ax.idx}" class="curve-mini stage"></canvas>
        </summary>
        <div class="axis-body">
          <div class="row">
            <label class="stack"><small>物理輸入源</small><select data-km-axis="${ax.idx}" data-km-field="sourceId">${srcOpts}</select></label>
            <button type="button" data-act="km-invert:${ax.idx}" aria-pressed="${bind.invert}">極性反轉: ${bind.invert ? "是 (-1)" : "否 (+1)"}</button>
          </div>
          <div class="grid-3">
            <label class="fader-row"><div class="between"><small>死區 Deadzone</small><output id="ax-dzv-${ax.idx}">${bind.deadzonePct}%</output></div>
              <input type="range" min="0" max="40" step="1" value="${bind.deadzonePct}" data-km-axis="${ax.idx}" data-km-field="deadzonePct"></label>
            <label class="fader-row"><div class="between"><small>指數 Expo</small><output id="ax-exv-${ax.idx}">${bind.expoPct}%</output></div>
              <input type="range" min="0" max="100" step="2" value="${bind.expoPct}" data-km-axis="${ax.idx}" data-km-field="expoPct"></label>
            <label class="fader-row"><div class="between"><small>倍率 Scale</small><output id="ax-scv-${ax.idx}">${bind.scalePct}%</output></div>
              <input type="range" min="0" max="200" step="5" value="${bind.scalePct}" data-km-axis="${ax.idx}" data-km-field="scalePct"></label>
          </div>
        </div>
      </details>`;
    }).join("");

    const conflictHtml = conflicts.length
      ? conflicts.map((c) => `<div class="${c.severity === "ERROR" ? "failText" : "warnText"}">[${c.severity}] ${esc(c.message)}</div>`).join("")
      : `<div class="passText">無按鍵安全衝突，可安全下發至 Pico 2 W</div>`;

    const bindingsHtml = km.ROBOT_ACTIONS.map((act) => {
      const mask = draft.actionMasks[act.idx] || 0;
      const isArmed = st.captureActionIdx === act.idx;
      const pickerOpen = st.editingMaskIdx === act.idx;
      const errCls = conflicts.some((c) => c.severity === "ERROR" && (act.idx === 0 || act.idx === 1))
        ? "conflict-err"
        : (mask !== 0 && draft.actionMasks.filter((m) => m === mask).length > 1 ? "conflict-warn" : "");

      const maskChecks = pickerOpen ? `<div class="grid-4 well" style="grid-column:1/-1">${km.DS5_BUTTONS.map((b) =>
        `<label class="row" style="gap:4px;cursor:pointer"><input type="checkbox" data-km-mask="${act.idx}" data-btn-mask="${b.mask}" ${(mask & b.mask) ? "checked" : ""}><span>${esc(b.short)}</span></label>`
      ).join("")}</div>` : "";

      return `<div class="binding-row ${errCls}">
        <div><strong>${esc(act.label)}</strong><br><small>${esc(act.code)}</small></div>
        <output class="mono">${esc(km.formatButtonMask(mask))}</output>
        <button type="button" data-act="km-edit-mask:${act.idx}" aria-pressed="${pickerOpen}">勾選組合</button>
        <button type="button" data-act="km-capture:${act.idx}" aria-pressed="${isArmed}">${isArmed ? "等待按下手柄..." : "抓包綁定"}</button>
        ${maskChecks}
      </div>`;
    }).join("");

    const tagRight = `HASH #${esc(draft.hashHex || "----")} ${st.keymapDirty ? "// 已修改未下發" : "// 已同步"}`;
    return bandHtml(2, "DualSense 動態鍵位與 6 軸曲率", "0x04 // 0x87 // 0x24 // PICO-LOCAL", `<span class="badge ${st.keymapDirty ? "warn" : ""}">${esc(tagRight)}</span>`, st, SVG_ICONS.checkerStrip())
      + `<div class="panels">
        ${panel(1, "戰隊預設與 Pico 雙向同步", draft.teamTag || "CUSTOM", presetBody, false, { dotTitle: "KEYMAP" })}
        ${panel(2, "DualSense 原始輸入雷達", "0x84 LIVE", radarBody, false, { dotTitle: "DS5 RADAR", spotTitle: true })}
        ${panel(3, "6 軸死區 / Expo / 倍率編輯器", "AX01..06", `<div class="stack">${axesHtml}</div>`, true, { dotTitle: "AX01-06" })}
        ${panel(4, "12 路數位動作與安全衝突檢查", "12-CH BINDINGS", `<div class="well">${conflictHtml}</div><div class="stack">${bindingsHtml}</div>`, true, { dotTitle: "BINDINGS" })}
      </div>`;
  }

  // ---- 03 POSE ----
  function renderPoseTab(st) {
    const tare = st.cadTare || "none";
    const cam = st.cadCam || "iso";
    const g = st.guide || {};
    const clips = g.clips || {};
    const clipDefs = [
      { id: "calibrate", label: "calibrate", sub: "垂直标定" },
      { id: "manual", label: "manual", sub: "手工摆放" },
      { id: "stand", label: "stand", sub: "v3b 起身" },
      { id: "stand_p5", label: "stand_p5", sub: "P5 LQR" },
    ];
    const activeRows = clips[g.clip] || [];
    const maxIdx = Math.max(0, activeRows.length - 1);
    const frameIdx = Math.min(g.frameIdx || 0, maxIdx);
    const curRow = activeRows[frameIdx] || null;
    const tlm = st.tlm || {};
    const disarmed = !tlm.is_armed && !tlm.is_hw_enabled && !tlm.is_ds5_deadman;
    const specs = st.v63Specs || {};
    const syncTag = specs.firmware_sync_tag || "v6.3 v5 · P4 · 0.8s 断连刹停";
    const bus1 = specs.bus_fdcan1_summary || "FDCAN1: 四髖 CyberGear (LF=5, LR=3, RF=4, RR=2) · 獨立匯流排";
    const bus2 = specs.bus_fdcan2_summary || "FDCAN2: 雙輪電調 / 雲台 (與四髖 FDCAN1 硬隔離)";
    const guideBadge = g.loaded
      ? (Object.keys(clips).length >= 4 ? "GUIDE V2 · 4-CLIP" : `GUIDE V${g.version || 1} · ${Object.keys(clips).length}-CLIP`)
      : (g.statusCode === 404 ? "GUIDE 404 · 待同步" : (g.loading ? "GUIDE LOADING..." : "GUIDE STANDBY"));
    const pf = st.lastPreflight || null;
    const pfBadgeCls = !pf ? "outline" : (pf.passed ? "" : "fail");
    const pfBadgeTxt = !pf ? "WAIT" : (pf.passed ? "PASS · V1 P2" : "REJECT");
    const mMask = g.pollMask ?? 0x0F;
    const clrLock = evalClearHipLock(tlm, st.ext, Boolean(st.status?.is_stale), g.clearHipIdx ?? 255);

    const cadBody = `
      <div class="cad-viewport-wrap">
        <canvas id="cad-canvas" class="stage"></canvas>
        <div class="cad-overlay-legend mono">
          <span class="leg-chip passText">━ +X FRONT</span>
          <span class="leg-chip accentText">━ +Y LEFT</span>
          <span class="leg-chip">Z=0 · 0.10m GRID</span>
          <span class="leg-chip warnText" id="cad-ghost-chip" ${g.showGhost && activeRows.length ? "" : "hidden"}>┆ TARGET GHOST</span>
          <span class="leg-chip" id="cad-z-chip">base_z -- m</span>
        </div>
      </div>
      <div class="between" style="flex-wrap:wrap;gap:8px">
        <div class="group" style="flex:1">
          <button type="button" data-act="cad-cam:iso" aria-pressed="${cam === "iso"}">ISO</button>
          <button type="button" data-act="cad-cam:side" aria-pressed="${cam === "side"}">SIDE</button>
          <button type="button" data-act="cad-cam:front" aria-pressed="${cam === "front"}">FRONT</button>
          <button type="button" data-act="cad-cam:top" aria-pressed="${cam === "top"}">TOP</button>
          <button type="button" data-act="cad-cam:reset">RESET</button>
        </div>
        <div class="group" style="flex:1">
          <button type="button" data-act="cad-tare:none" aria-pressed="${tare === "none"}">原始姿態</button>
          <button type="button" data-act="cad-tare:yaw" aria-pressed="${tare === "yaw"}">UI 航向歸零</button>
          <button type="button" data-act="cad-tare:full" aria-pressed="${tare === "full"}">UI 全姿態歸零</button>
        </div>
      </div>
      <div class="well stack" style="gap:8px">
        <div class="between" style="flex-wrap:wrap;gap:6px">
          <span class="badge ${g.activePreview ? "warn" : "outline"}" id="guide-mode-badge">${g.activePreview ? `PREVIEW · ${esc(g.clip)}` : "LIVE TELEMETRY"}</span>
          <span class="badge outline" id="guide-stage-badge">${esc(st.guideStageLabel || "待命")}</span>
          <output id="guide-time-out" class="mono">${curRow ? `${curRow[0]} ms / base_z ${Number(curRow[3]).toFixed(3)} m` : "-- ms"}</output>
        </div>
        <div class="row" style="flex-wrap:wrap">
          <button type="button" data-act="guide-play" class="${g.playing ? "caution-btn" : "primary"}" ${activeRows.length ? "" : "disabled"} style="min-height:36px">${g.playing ? "暫停" : "播放"}</button>
          <button type="button" data-act="guide-replay" ${activeRows.length ? "" : "disabled"} style="min-height:36px">重播</button>
          <button type="button" data-act="guide-live" aria-pressed="${!g.activePreview}" style="min-height:36px">實時遙測</button>
          <button type="button" data-act="guide-ghost" aria-pressed="${Boolean(g.showGhost)}" ${activeRows.length ? "" : "disabled"} style="min-height:36px">琥珀虛影</button>
        </div>
        <input type="range" id="guide-scrubber" min="0" max="${maxIdx}" step="1" value="${frameIdx}" ${activeRows.length ? "" : "disabled"} aria-label="動畫進度條">
      </div>
      <small>左鍵拖曳旋轉、滾輪縮放。已啟用 Z=0 地面網格（0.10 m）與動態 base_z 取景，避免起立至 0.41 m 截頂。</small>
    `;

    const legsBody = `
      <div class="grid-2">
        <div class="stack">
          <div class="between"><strong>左腿閉鏈 (O-A-C-E-F-Q-K-W)</strong><small id="leg-valid-0">--</small></div>
          <canvas id="leg-canvas-0" class="stage leg-canvas"></canvas>
          <div class="matrix" style="--cols:2">
            <div><label>q_LF / q_LR</label><output id="leg-q-0">--</output></div>
            <div><label>虛擬腿長 L0</label><output id="leg-l0-0">--</output></div>
            <div><label>髖差角 (LF-LR)</label><output id="leg-diff-0">--</output></div>
            <div><label>輪速 / 力矩</label><output id="leg-w-0">--</output></div>
          </div>
        </div>
        <div class="stack">
          <div class="between"><strong>右腿閉鏈 (O-A-C-E-F-Q-K-W)</strong><small id="leg-valid-1">--</small></div>
          <canvas id="leg-canvas-1" class="stage leg-canvas"></canvas>
          <div class="matrix" style="--cols:2">
            <div><label>q_RF / q_RR</label><output id="leg-q-1">--</output></div>
            <div><label>虛擬腿長 L0</label><output id="leg-l0-1">--</output></div>
            <div><label>髖差角 (RF-RR)</label><output id="leg-diff-1">--</output></div>
            <div><label>輪速 / 力矩</label><output id="leg-w-1">--</output></div>
          </div>
        </div>
      </div>
    `;

    const guardsBody = `
      <div class="stack">
        <div class="between"><strong>左髖差動限位 (-1.16 .. +1.06 rad)</strong><output id="guard-txt-0">--</output></div>
        <canvas id="guard-bar-0" class="bar stage"></canvas>
        ${renderMatrixBar("mb-guard-0", { ticks: ["-1.16", "-0.60", "0", "+0.50", "+1.06"] })}
        <div class="between"><strong>右髖差動限位 (-1.16 .. +1.06 rad)</strong><output id="guard-txt-1">--</output></div>
        <canvas id="guard-bar-1" class="bar stage"></canvas>
        ${renderMatrixBar("mb-guard-1", { ticks: ["-1.16", "-0.60", "0", "+0.50", "+1.06"] })}
        <div class="matrix" style="--cols:4">
          <div><label>max |q_hip| (&lt;0.78 / 0.80)</label><output id="pose-maxq">--</output></div>
          <div><label>L/R 對稱差 (&lt;0.08 rad)</label><output id="pose-sym">--</output></div>
          <div><label>max |τ_hip| (≤18.0 Nm)</label><output id="pose-tauhip">--</output></div>
          <div><label>max |τ_wheel| (≤4.16 Nm)</label><output id="pose-tauwheel">--</output></div>
        </div>
        <small>RL 運行限位：|q|&lt;0.80、差角 (-1.16,+1.06) rad、對稱差 &lt;0.08 rad；平地 Stage-0 入口（P0/P2–P5）：|q|&lt;1.30、差角 (-1.28,+1.06)、up_z≥0.819。</small>
      </div>
    `;

    const adiBody = `
      <canvas id="adi-canvas" class="stage"></canvas>
      <div class="matrix" style="--cols:3">
        <div><label>Pitch</label><output id="pose-pitch">--</output></div>
        <div><label>Roll</label><output id="pose-roll">--</output></div>
        <div><label>Yaw</label><output id="pose-yaw">--</output></div>
        <div><label>Gimbal Yaw/Pitch</label><output id="pose-gimbal">--</output></div>
        <div><label>Est VX / Stagger</label><output id="pose-vest">--</output></div>
        <div><label>Bus V / I / P</label><output id="pose-pwr">--</output></div>
      </div>
    `;

    const v63Body = `
      <div class="v63-sync-strip">
        <span class="badge knock">${esc(syncTag)}</span>
        <div class="bus-iso-chip"><strong>FDCAN1</strong><span>${esc(bus1)}</span></div>
        <div class="bus-iso-chip"><strong>FDCAN2</strong><span>${esc(bus2)}</span></div>
        <span class="badge ${g.loaded ? "" : "warn"}" id="guide-asset-badge">${esc(guideBadge)}</span>
      </div>
      <div class="v63-grid">
        <div class="well stack">
          <div class="between">
            <strong>机器人摆放与 v3b 动画预览 (p2_guide.json)</strong>
            <button type="button" data-act="guide-reload" style="flex:0 0 110px;min-height:30px">重新載入</button>
          </div>
          <div class="group">
            ${clipDefs.map((c) => {
              const has = Array.isArray(clips[c.id]) && clips[c.id].length > 0;
              return `<button type="button" data-act="guide-clip:${c.id}" aria-pressed="${g.clip === c.id}" ${has ? "" : "disabled"} title="${has ? `${clips[c.id].length} 幀` : "當前 p2_guide.json 尚未包含此段"}">
                <div>${esc(c.label)}</div><small>${esc(c.sub)}${has ? ` (${clips[c.id].length})` : " [待同步]"}</small>
              </button>`;
            }).join("")}
          </div>
          <div class="group">
            <button type="button" data-act="cad-cam:iso" aria-pressed="${cam === "iso"}" style="min-height:34px">ISO</button>
            <button type="button" data-act="cad-cam:side" aria-pressed="${cam === "side"}" style="min-height:34px">SIDE</button>
            <button type="button" data-act="cad-cam:front" aria-pressed="${cam === "front"}" style="min-height:34px">FRONT</button>
            <button type="button" data-act="cad-cam:top" aria-pressed="${cam === "top"}" style="min-height:34px">TOP</button>
            <button type="button" data-act="cad-cam:reset" style="min-height:34px">RESET</button>
          </div>
          <small class="mono" id="guide-pose-summary">${curRow ? `frame=${frameIdx + 1}/${activeRows.length} | q=[${Number(curRow[11]).toFixed(3)}, ${Number(curRow[8]).toFixed(3)}, ${Number(curRow[18]).toFixed(3)}, ${Number(curRow[15]).toFixed(3)}] rad` : esc(g.error || "等待 /assets/chassis/p2_guide.json 就緒…")}</small>
        </div>

        <div class="well stack">
          <div class="between">
            <strong>0x14 垂直 / 实测髋零点标定 (RAM + Sector 7 Flash)</strong>
            <span class="badge ${disarmed ? "" : "fail"}">${disarmed ? "DISARMED OK" : "LOCKED · ARMED"}</span>
          </div>
          <small>模型垂直小腿參考角：前髖 ≈ +0.724 rad、後髖 ≈ +1.188 rad。寫入 RAM 前請確認機腹導輪與雙主輪貼地並使用直角尺對齊。</small>
          <small class="warnText">註：舊版 <code>0x12</code> 已退役（<code>STM32H723xG_flash.ld</code> 無 <code>HZC1</code> Flash 分區），請統一使用 <code>0x14</code>。</small>
          <div class="grid-2">
            <button type="button" data-act="v63-zero:0" style="min-height:36px">平地實測預覽 (op=0)</button>
            <button type="button" data-act="v63-zero:1" class="${st.pendingZeroOp === 1 ? "danger" : "caution-btn"}" ${disarmed ? "" : "disabled"} style="min-height:36px">${st.pendingZeroOp === 1 ? "再點確認寫 RAM (op=1)" : "平地寫入 RAM (op=1)"}</button>
            <button type="button" data-act="v63-zero:2" style="min-height:36px">小腿垂直預覽 (op=2)</button>
            <button type="button" data-act="v63-zero:3" class="${st.pendingZeroOp === 3 ? "danger" : "caution-btn"}" ${disarmed ? "" : "disabled"} style="min-height:36px">${st.pendingZeroOp === 3 ? "再點確認寫 RAM (op=3)" : "小腿垂直寫入 RAM (op=3)"}</button>
          </div>
          <div class="well mono v63-echo" id="v63-zero-echo">${esc(st.lastZeroEcho || "尚未收到 0x14 標定應答")}</div>
        </div>

        <div class="well stack">
          <div class="between">
            <strong>9:1 單圈跳圈手動修正 (0x02 → 0x07 · 失能態)</strong>
            <button type="button" data-act="hip-ping-sensors" style="flex:0 0 130px;min-height:28px">讀取零點 (0x02)</button>
          </div>
          <small>每 1 圈 = <code>±2π/9 rad (±698 mrad = ±40.0°)</code>。先點 <code>-1 圈</code> / <code>+1 圈</code> 預覽目標 <code>q_hip</code> 與 <code>pair_diff</code>，確認後依序執行 <code>0x02 → 0x07</code>（寫入 Sector 7 Flash，零上力）。</small>
          <div class="wrap-turn-grid">
            ${["LF", "LR", "RF", "RR"].map((code, i) => `
              <div class="wrap-turn-row">
                <div class="stack" style="gap:0"><strong>${code} (${i})</strong><small class="mono" id="hturn-q-${i}">${(st.tlm && Array.isArray(st.tlm.q_hip_rad)) ? `${Number(st.tlm.q_hip_rad[i]).toFixed(3)} rad` : "--"}</small></div>
                <div class="row" style="flex:0 0 auto;gap:4px">
                  <button type="button" data-act="hip-turn-preview:${i}:-1" ${disarmed ? "" : "disabled"}>-1 圈 (-40°)</button>
                  <button type="button" data-act="hip-turn-preview:${i}:+1" ${disarmed ? "" : "disabled"}>+1 圈 (+40°)</button>
                </div>
              </div>
            `).join("")}
          </div>
          <div class="well wrap-preview stack" id="hip-turn-preview-box" ${st.manualTurnPreview ? "" : "hidden"}></div>
          <div class="well mono v63-echo" id="v63-wrap-echo">${esc(st.lastWrapEcho || (Array.isArray(st.lastHipOffsetsMrad) ? `已讀取零點 mrad: [${st.lastHipOffsetsMrad.join(", ")}]` : "尚未執行 0x02 / 0x07 零點讀寫"))}</div>
        </div>

        <div class="well stack">
          <div class="between">
            <strong>0x17 V1 P2 只读预检 (0x5102 · 500 ms)</strong>
            <span class="badge ${pfBadgeCls}" id="v63-pf-badge">${esc(pfBadgeTxt)}</span>
          </div>
          <small>嚴格編碼 <code>arg_u8=1</code> 與有符號 16-bit 隨機數低/高半字；核對 <code>0x5102</code>、<code>nonce</code>、<code>reserved_u32==0</code>。</small>
          <div class="row">
            <button type="button" data-act="v63-preflight" class="primary" style="min-height:38px">執行 0x17 只讀預檢</button>
          </div>
          <div class="well mono v63-echo" id="v63-pf-echo">${pf ? esc(`cfg=0x${pf.config_version != null ? Number(pf.config_version).toString(16).padStart(8, "0").toUpperCase() : "--------"} | nonce=0x${Number(pf.nonce || 0).toString(16).padStart(8, "0").toUpperCase()} | rsv=${pf.reserved_u32}\n${pf.detail}`) : "尚未執行 0x17 V1 P2 預檢"}</div>
        </div>

        <div class="well stack">
          <div class="between">
            <strong>0x13 / 0x15 / 0x16 失能诊断控制</strong>
            <span class="badge outline">BUS ISOLATED</span>
          </div>
          <div class="row">
            <label class="stack" style="flex:0 0 92px"><small>0x13 SUB</small><input type="number" id="v63-diag-sub" min="0" max="255" value="${esc(g.diagSubcode ?? 0)}"></label>
            <button type="button" data-act="v63-hip-diag" style="align-self:end;min-height:40px">讀取四髖診斷 (0x13)</button>
          </div>
          <div class="row">
            <label class="stack" style="flex:1"><small>0x15 清除故障目標</small>
              <select id="v63-clr-hip">
                <option value="255" ${(g.clearHipIdx ?? 255) === 255 ? "selected" : ""}>ALL 四髖 (0xFF)</option>
                <option value="0" ${g.clearHipIdx === 0 ? "selected" : ""}>LF 左前 (0 / ID5)</option>
                <option value="1" ${g.clearHipIdx === 1 ? "selected" : ""}>LR 左後 (1 / ID3)</option>
                <option value="2" ${g.clearHipIdx === 2 ? "selected" : ""}>RF 右前 (2 / ID4)</option>
                <option value="3" ${g.clearHipIdx === 3 ? "selected" : ""}>RR 右後 (3 / ID2)</option>
              </select>
            </label>
            <button type="button" id="v63-clear-hip-btn" data-act="v63-clear-hip" class="caution-btn" ${clrLock.locked ? "disabled" : ""} style="align-self:end;min-height:40px">清除髖故障 (0x15)</button>
          </div>
          <small id="v63-clear-hip-hint" class="${clrLock.locked ? "warnText" : "passText"}">${esc(clrLock.reason)}</small>
          <div class="row" style="flex-wrap:wrap">
            <div class="hip-mask-row" style="flex:1.2">
              ${["LF", "LR", "RF", "RR"].map((lbl, i) => `<label class="hip-chk"><input type="checkbox" data-v63-poll-bit="${i}" ${(mMask & (1 << i)) ? "checked" : ""}><span>${lbl}</span></label>`).join("")}
            </div>
            <label class="stack" style="flex:0 0 86px"><small>時長 ms</small><input type="number" id="v63-poll-dur" min="0" max="32767" value="${esc(g.pollDurMs ?? 5000)}"></label>
            <label class="stack" style="flex:0 0 86px"><small>間隔 ms</small><input type="number" id="v63-poll-int" min="0" max="32767" value="${esc(g.pollIntMs ?? 200)}"></label>
          </div>
          <button type="button" data-act="v63-idle-poll" ${disarmed ? "" : "disabled"} style="min-height:36px">設定失能限時輪詢 (0x16)</button>
          <div class="well mono v63-echo" id="v63-diag-echo">${esc(st.lastDiagEcho || "尚未收到 0x13 / 0x15 / 0x16 診斷應答")}</div>
        </div>
      </div>
    `;

    return bandHtml(3, "38 連桿全車 3D 姿態與閉鏈運動學", "3D CAD // SAGITTAL // ADI // V6.3 GUIDE", "", st, SVG_ICONS.orbitTarget() + SVG_ICONS.coilSpring())
      + `<div class="panels">
        ${panel(1, "全車 3D CAD 實時視口", "38-LINK WEBGL · Z=0 GRID", cadBody, false, { dotTitle: "POSE 3D", spotTitle: true })}
        ${panel(2, "左右閉鏈矢狀面解算", "O-A-C-E-F-Q-K-W", legsBody, false, { dotTitle: "CLOSED LEG" })}
        ${panel(3, "關節與力矩限位守衛", "|q|<0.80 // (-1.16,+1.06) // 18Nm", guardsBody, false, { dotTitle: "HIP GUARD" })}
        ${panel(4, "姿態儀 (ADI) 與雲台/供電遙測", "IMU // GIMBAL // POWER", adiBody, false, { dotTitle: "ADI IMU" })}
        ${panel(5, "v6.3 总线硬隔离 / 0x14 垂直标定 / 0x17 只读预检 / 机器人摆放与 v3b 动画预览", syncTag, v63Body, true, { dotTitle: "V6.3 GUIDE", ghost: "CALIB" })}
      </div>`;
  }

  // ---- 04 SCOPE ----
  function renderScopeTab(st) {
    const sc = global.MC02Scope;
    const eng = st.scope;
    const gBtns = sc.PRESET_GROUPS.map((g, i) =>
      `<button type="button" data-act="sc-group:${i}" aria-pressed="${eng.groupIdx === i}">${esc(g.name)}</button>`
    ).join("");

    const customPickers = eng.groupIdx === 5
      ? `<div class="grid-4 well">${[0, 1, 2, 3].map((slot) =>
          `<select data-sc-custom="${slot}">${sc.CHANNELS.map((c, ci) =>
            `<option value="${ci}" ${eng.customCols[slot] === ci ? "selected" : ""}>CH${slot + 1}: ${esc(c.label)} (${esc(c.unit)})</option>`
          ).join("")}</select>`
        ).join("")}</div>`
      : "";

    const winBtns = [2, 5, 10, 20].map((sec) =>
      `<button type="button" data-act="sc-win:${sec}" aria-pressed="${eng.windowSec === sec}">${sec}s</button>`
    ).join("");

    const toolbar = `
      <div class="group">${gBtns}</div>
      ${customPickers}
      <div class="row" style="flex-wrap:wrap">
        <div class="group" style="flex:1.2">${winBtns}</div>
        <button type="button" data-act="sc-autoscale" aria-pressed="${eng.autoScale}">Tek 1-2-5 自動量程</button>
        <button type="button" data-act="sc-ema" aria-pressed="${eng.emaEnabled}">EMA 低通: ${eng.emaEnabled ? "開" : "關"}</button>
        <label class="row" style="flex:0 0 170px;gap:6px"><small>α=${eng.emaAlpha.toFixed(2)}</small>
          <input type="range" id="sc-alpha" min="0.10" max="0.98" step="0.02" value="${eng.emaAlpha}" style="min-height:24px"></label>
      </div>
      <div class="row">
        <button type="button" data-act="sc-freeze" aria-pressed="${eng.frozen}">${eng.frozen ? "恢復取樣 (LIVE)" : "凍結波形 (FREEZE)"}</button>
        <button type="button" data-act="sc-follow" aria-pressed="${eng.follow}">跟隨最新 (FOLLOW)</button>
        <button type="button" data-act="sc-clear">清屏 (CLEAR)</button>
      </div>
    `;

    const specs = eng.activeSpecs();
    const traceColors = ["var(--trace1)", "var(--trace2)", "var(--trace3)", "var(--trace4)"];
    const legendHtml = specs.map((sp, i) => {
      const muted = (eng.mutedMask & (1 << i)) !== 0;
      return `<div class="legend-row ${muted ? "muted" : ""}" data-act="sc-mute:${i}" title="點擊靜音/顯示通道">
        <span style="width:12px;height:12px;background:${traceColors[i]};display:inline-block"></span>
        <div><strong>CH${i + 1} ${esc(sp.label)}</strong><br><small>${esc(sp.unit)}</small></div>
        <canvas id="sc-swatch-${i}"></canvas>
        <output id="sc-cur-${i}" class="mono">--</output>
        <small id="sc-stats-${i}" class="stats-col mono">MIN -- / MAX --</small>
      </div>`;
    }).join("");

    const recInfo = st.status?.recorder || {};
    const recActive = Boolean(recInfo.active);
    const markerStrip = `
      <small class="warnText">註：示波器僅保留最近 20s (1000 幀) 環形預覽緩衝，非完整錄製檔案；全時段 148 欄數據請使用本機磁碟 REC CSV。</small>
      <div class="grid-4">
        <button type="button" data-act="rec-mark:M1 標稱" ${recActive ? "" : "disabled"}>+M1 標稱</button>
        <button type="button" data-act="rec-mark:M2 階躍" ${recActive ? "" : "disabled"}>+M2 階躍</button>
        <button type="button" data-act="rec-mark:M3 打滑" ${recActive ? "" : "disabled"}>+M3 打滑</button>
        <button type="button" data-act="rec-mark:M4 異常" ${recActive ? "" : "disabled"}>+M4 異常</button>
      </div>
      ${recActive
        ? `<div class="between" style="flex-wrap:wrap;gap:6px"><small class="mono">FULL-SESSION REC: <strong>${esc(recInfo.active)}</strong> (<output id="sc-rec-rows">${recInfo.samples || 0}</output> rows)</small><button type="button" data-act="tab:5" style="flex:0 0 auto">前往 06 下載完整 CSV</button></div>`
        : `<div class="between"><small>目前未在錄製完整會話，可點擊右側快速開錄</small><button type="button" data-act="rec-start">立即開始 148 欄完整錄製</button></div>`}
    `;

    return bandHtml(4, "Tek 1-2-5 多通道即時示波器", "50HZ // EMA // RING-1000 // CURSOR", "", st, SVG_ICONS.checkerStrip())
      + `<div class="panels">
        ${panel(1, "通道群組與濾波控制", "CONTROL", toolbar, true, { dotTitle: "SCOPE CTL" })}
        ${panel(2, "即時波形繪圖區", eng.frozen ? "FROZEN" : "LIVE // 50HZ",
          `<div class="between"><output id="sc-div">-- /div</output><output id="sc-cursor">點擊或左右鍵量測游標；雙擊回 Follow</output><span class="badge ${eng.frozen ? "ble" : ""}" id="sc-badge">${eng.frozen ? "FROZEN" : "NOW"}</span></div>
          <canvas id="scope-canvas" class="stage" tabindex="0"></canvas>`, true, { dotTitle: "SCOPE", spotTitle: true })}
        ${panel(3, "通道讀數與統計 (CUR / MIN / MAX / AVG / STD)", "STATS", `<div id="sc-legend">${legendHtml}</div>`, false, { dotTitle: "CH STATS" })}
        ${panel(4, "同步錄製打點標記", recActive ? "REC ACTIVE" : "IDLE", markerStrip, false, { dotTitle: "MARKERS" })}
      </div>`;
  }

  // ---- 05 POLICY ----
  function renderPolicyTab(st) {
    const tlm = st.tlm || {};
    const ext = st.ext || {};
    const modes = st.standupModes || [];
    const activeStandup = ext.standup_mode ?? st.uiStandupMode ?? 0;
    const gimbalHold = ext.is_gimbal_hold_active ?? st.uiGimbalHold ?? true;
    const chassisMode = ext.chassis_mode ?? st.uiChassisMode ?? 0;
    const isFullModel = Boolean(tlm.is_full_model);
    const isPureTorque = Boolean(tlm.is_pure_torque_mit);
    const isArmed = Boolean(tlm.is_armed);
    const routeMode = activeStandup === 4
      ? "legacy"
      : (activeStandup === 1 || activeStandup === 3 ? "lqr" : (st.uiRouteMode || "unified"));

    const modeCards = modes.map((m) => `
      <button type="button" class="mode-card" data-act="pol-standup:${m.id}" aria-pressed="${activeStandup === m.id}">
        <div class="mc-left"><strong>[${m.id}] ${esc(m.label)}</strong><small>${esc(m.desc)}</small></div>
        <div class="mc-right">${esc(m.code)}</div>
      </button>
    `).join("");

    const standupBody = `
      <div class="grid-3">${modeCards}</div>
      <div class="row">
        <button type="button" data-act="pol-gimbal-hold" aria-pressed="${gimbalHold}">主動雲台保持 PD (0x0F arg_i16[0]): ${gimbalHold ? "開啟" : "關閉"}</button>
      </div>
      <div class="well stack">
        <div class="between"><strong>360° 倒地自扶正 [0x10 保留指令]</strong><span class="badge warn">v6.3 MCU 未啟用 (ACK 0x05)</span></div>
        <div class="row">
          <div class="group">
            <button type="button" data-act="pol-rec-spring:0" aria-pressed="${!st.recovery250N}">0N 無氣彈簧</button>
            <button type="button" data-act="pol-rec-spring:1" aria-pressed="${st.recovery250N}">250N 氣彈簧</button>
          </div>
          <button type="button" data-act="pol-recovery:1" class="caution-btn">觸發 360° 自扶正</button>
          <button type="button" data-act="pol-recovery:0" class="danger">取消自扶正</button>
        </div>
      </div>
    `;

    const nodeNames = ["BMI088", "LF", "LR", "RF", "RR", "WL", "WR"];
    const passiveBody = `
      <div class="between">
        <span class="badge ${st.ext ? "" : "warn"}" id="pol-ext-badge">${st.ext ? "0x82 + 0x86 LIVE" : "僅 0x82 模式 (0x86 選配)"}</span>
        <span class="badge" id="pol-phase-badge">IDLE</span>
        <output id="pol-blend-val">BLEND 0%</output>
      </div>
      <canvas id="pol-blend-bar" class="bar stage"></canvas>
      ${renderMatrixBar("mb-blend", { labelLeft: "STANDUP -> RL BLEND WEIGHT", labelRightId: "mb-blend-lbl" })}
      <small>7/7 被動總線節點狀態 (由 0x82 被動解析，絕不主動發送輪詢幀)</small>
      <div class="grid-6" style="grid-template-columns:repeat(7,1fr)">
        ${nodeNames.map((n, i) => `<div class="node-tile" id="pol-node-${i}"><span class="lamp"></span><span>${n}</span></div>`).join("")}
      </div>
      <div class="stack" id="pol-gates">
        <div class="check-row"><span>|pitch| &lt; 5°</span><output id="gate-v-0">--</output><span class="badge" id="gate-b-0">--</span></div>
        <div class="check-row"><span>|roll| &lt; 5°</span><output id="gate-v-1">--</output><span class="badge" id="gate-b-1">--</span></div>
        <div class="check-row"><span>|gyro_xy| &lt; 0.40 rad/s</span><output id="gate-v-2">--</output><span class="badge" id="gate-b-2">--</span></div>
        <div class="check-row"><span>|vEst| &lt; 0.25 m/s</span><output id="gate-v-3">--</output><span class="badge" id="gate-b-3">--</span></div>
        <div class="check-row"><span>|q - nom| &lt; 0.08 rad</span><output id="gate-v-4">--</output><span class="badge" id="gate-b-4">--</span></div>
        <div class="check-row"><span>stagger &lt; 9 mm</span><output id="gate-v-5">--</output><span class="badge" id="gate-b-5">--</span></div>
      </div>
      <div class="between"><small>HANDOFF DWELL</small><output id="pol-dwell">0 / 300 ms</output></div>
      <div class="stack" id="pol-rl-bars">
        ${[0,1,2,3,4,5].map((i) => `<div class="row"><small style="flex:0 0 56px">ACT ${i}</small><canvas id="rl-act-${i}" class="bar stage"></canvas><output id="rl-act-v-${i}" style="flex:0 0 56px;text-align:right">0.00</output></div>`).join("")}
      </div>
    `;

    const chassisLabels = ["底盤跟隨", "小陀螺", "分離獨立", "低姿過洞"];
    const modelBody = `
      <small>RL POLICY NETWORK [0x09 bit0] — 雙模型皆為 145D (5×29D)</small>
      <div class="group">
        <button type="button" data-act="pol-model:0" aria-pressed="${!isFullModel}">kChassisOnly (145D)</button>
        <button type="button" data-act="pol-model:1" aria-pressed="${isFullModel}">kFullVehicle (145D)</button>
      </div>
      <small>MIT 驅動模式 [0x09 bit1]</small>
      <div class="group">
        <button type="button" data-act="pol-mit:0" aria-pressed="${!isPureTorque}">Impedance 20kHz</button>
        <button type="button" data-act="pol-mit:1" aria-pressed="${isPureTorque}">Pure Torque</button>
      </div>
      <small>控制路徑 [0x09 bit2=lqr_route / bit3=legacy_direct (覆蓋 bit2)]</small>
      <div class="group">
        <button type="button" data-act="pol-route:unified" aria-pressed="${routeMode === "unified"}">RL 一體 (0)</button>
        <button type="button" data-act="pol-route:lqr" aria-pressed="${routeMode === "lqr"}">LQR-&gt;RL (bit2)</button>
        <button type="button" data-act="pol-route:legacy" aria-pressed="${routeMode === "legacy"}">Legacy Direct (bit3)</button>
      </div>
      <small>物理限幅: |q|&lt;0.80 rad | 差角 (-1.16,+1.06) rad | τ_hip≤18.0 Nm | τ_wheel≤4.1633 Nm</small>
      <div class="row">
        <button type="button" data-act="pol-arm:1" class="${isArmed ? "" : "primary"}">解鎖遙控 (0x0C ARM)</button>
        <button type="button" data-act="pol-arm:0" class="danger">上鎖停機 (0x0C DISARM)</button>
      </div>
      <small>CHASSIS MODE // 底盤運動模態 [0x11 保留 / v6.3 MCU 未啟用]</small>
      <div class="group">
        ${chassisLabels.map((lbl, i) => `<button type="button" data-act="pol-chassis:${i}" aria-pressed="${chassisMode === i}">${lbl}</button>`).join("")}
      </div>
    `;

    const limitsBody = `
      <div class="well stack">
        <div class="between"><label for="pol-torque">安全力矩總增益 (0x0A)</label><output id="pol-torque-v">${st.uiTorquePct}%</output></div>
        ${renderMatrixBar("mb-torque", { ticks: ["0%", "25%", "50%", "75%", "100%"] })}
        <div class="row">
          <input type="range" id="pol-torque" min="0" max="100" step="1" value="${st.uiTorquePct}">
          <button type="button" data-act="pol-apply-torque" style="flex:0 0 110px">套用力矩</button>
        </div>
      </div>
      <div class="grid-3">
        <label class="stack"><small>MAX VX (≤1.20 m/s)</small><input type="number" id="pol-vx" step="0.05" min="0" max="1.20" value="${st.uiMaxVx}"></label>
        <label class="stack"><small>MAX WZ (≤2.50 rad/s)</small><input type="number" id="pol-wz" step="0.1" min="0" max="2.50" value="${st.uiMaxWz}"></label>
        <label class="stack"><small>MAX DZ (≤0.05 m)</small><input type="number" id="pol-dz" step="0.005" min="0" max="0.05" value="${st.uiMaxDz}"></label>
      </div>
      <small>v4.1 安全硬上限: vx ≤ 1.20 m/s / wz ≤ 2.50 rad/s / dz ≤ 0.05 m（後端與 UI 雙重鉗位）。</small>
      <button type="button" data-act="pol-apply-limits">下發遙控限幅 [0x0B]</button>
    `;

    const launchDurMs = Number(st.uiLaunchDurMs || 8000);
    const launchBtnLabel = formatTimedLaunchLabel(st, launchDurMs);
    const benchBody = `
      <div class="grid-4">
        <label class="stack"><small>時長 ms</small><input type="number" id="tr-dur" min="500" max="15000" step="100" value="${launchDurMs}"></label>
        <label class="stack"><small>vx (m/s)</small><input type="number" id="tr-vx" step="0.05" value="0.00"></label>
        <label class="stack"><small>wz (rad/s)</small><input type="number" id="tr-wz" step="0.1" value="0.0"></label>
        <label class="stack"><small>dz (m)</small><input type="number" id="tr-dz" step="0.01" value="0.00"></label>
      </div>
      <div class="row" style="flex-wrap:wrap">
        <button type="button" data-act="tr-preset:2000" aria-pressed="${launchDurMs === 2000}">2s 吊架點動</button>
        <button type="button" data-act="tr-preset:6000" aria-pressed="${launchDurMs === 6000}">6s 短時起立</button>
        <button type="button" data-act="tr-preset:8000" aria-pressed="${launchDurMs === 8000}">8s 標準起立</button>
        <button type="button" data-act="tr-preset:10000" aria-pressed="${launchDurMs === 10000}">10s 長時起立</button>
      </div>
      <div class="row">
        <button type="button" data-act="pol-timed-run" class="caution-btn">${esc(launchBtnLabel)}</button>
        <button type="button" data-act="pol-bench" style="flex:0 0 180px">Cortex-M7 推論測試 [0x0E]</button>
      </div>
      <canvas id="pol-dwt-bar" class="bar stage"></canvas>
      ${renderMatrixBar("mb-dwt", { labelLeft: "DWT INFER BUDGET (0..2000 US · PEAK HOLD)", labelRightId: "mb-dwt-lbl", ticks: ["0", "25%", "50%", "75%", "2000us"] })}
      <div class="matrix" style="--cols:4">
        <div><label>Last us</label><output id="dwt-last">--</output></div>
        <div><label>Max us</label><output id="dwt-max">--</output></div>
        <div><label>Loop Hz</label><output id="dwt-hz">--</output></div>
        <div><label>Benchmark</label><output id="dwt-bench">--</output></div>
      </div>
    `;

    const profiles = st.groundProfiles || [];
    const activeProf = st.lastSafeProfile || null;
    const activeProfileIdx = resolveActiveProfileIdx(st);
    const stage0Active = resolveStage0Active(st, activeProfileIdx);
    const freshTlm = st.tlm && !st.status?.is_stale ? st.tlm : null;
    const s0 = classifyStage0Readiness(freshTlm, stage0Active, activeProfileIdx, activeProf);
    const s0m = s0.metrics;
    const s0Bad = new Set(s0.violatingAxes || []);
    const s0CardCls = s0.state === "crouch_direct"
      ? "stage0-card state-crouch"
      : (s0.state === "stage0_ready" ? "stage0-card state-stage0" : (s0.state === "blocked" ? "stage0-card state-blocked" : "stage0-card"));
    const batV = ext.battery_v != null ? Number(ext.battery_v) : (st.wpm?.sample?.voltage_v != null ? Number(st.wpm.sample.voltage_v) : null);
    const batBadgeCls = batV == null ? "outline" : (batV >= 23.0 ? "" : "warn");
    const batBadgeTxt = batV == null ? "BAT -- (建議 ≥23V)" : `BAT ${batV.toFixed(2)}V ${batV >= 23.0 ? "OK" : "(建議 ≥23V)"}`;
    const modePrefix = activeProfileIdx < 0 ? "CUSTOM" : `P${activeProfileIdx}`;
    const liveCapTxt = activeProf && activeProf.ok
      ? ` · LIVE 0x18 ${Number(activeProf.hw_hip_limit_nm).toFixed(1)}/${Number(activeProf.hw_wheel_limit_nm).toFixed(2)}Nm · ${Number(activeProf.start_tilt_deg).toFixed(0)}°/${Number(activeProf.run_tilt_deg).toFixed(0)}°`
      : "";
    const modeChipTxt = `${modePrefix} · Stage-0 ${stage0Active ? `ON (|q|<1.30 / (-1.28,+1.06) / ≤${s0.limits.max_tilt_deg.toFixed(0)}°)` : `OFF (|q|<0.80 / (-1.16,+1.06) / ≤${s0.limits.max_tilt_deg.toFixed(0)}°)`}${liveCapTxt}`;

    const pc = st.lastPrecrouch || null;
    const pcDraft = st.precrouchDraft || { ramp_ms: 1200, max_tau_cnm: 1400, ff_scale_pct: 45, timeout_ms: 3000 };
    const pcUnsupported = Boolean(pc && pc.supported === false);
    const pcBadgeTxt = pcUnsupported ? "固件默認" : (pc && pc.enabled === true ? "ON" : (pc && pc.enabled === false ? "OFF" : "STANDBY"));
    const pcBadgeCls = pcUnsupported ? "outline" : (pc && pc.enabled === true ? "" : (pc && pc.enabled === false ? "warn" : "outline"));
    const pcEchoTxt = pcUnsupported
      ? (pc.message || PRECROUCH_UNSUPPORTED_FALLBACK_MSG)
      : (pc && pc.ok
        ? `Stage-0=${pc.enabled ? "ON" : "OFF"} | ramp=${pc.ramp_ms}ms | tau=${Number(pc.max_tau_nm).toFixed(2)}Nm (${pc.max_tau_cnm}cNm) | ff=${pc.ff_scale_pct}% | timeout=${pc.timeout_ms}ms | cfg=0x${Number(pc.config_version || 0).toString(16).padStart(8, "0").toUpperCase()}`
        : (pc && pc.message ? pc.message : "尚未查詢 0x1A Stage-0 配置（預設 ramp=1200 / tau=1400 / ff=45 / timeout=3000）"));

    const wt = st.lastWheelTune || null;
    const wtDraft = st.wheelTuneDraft || { wheel_gain_pct: 0, dqw_obs_scale_pct: 100, fir_alpha_pct: 100, pitch_bias_cdeg: 0 };
    const wtUnsupported = Boolean(wt && wt.supported === false);
    const wtBadgeTxt = wtUnsupported ? "內置參數" : (wt && wt.ok ? (wt.modified ? "MODIFIED" : "DEFAULT") : "STANDBY");
    const wtBadgeCls = wtUnsupported ? "outline" : (wt && wt.ok ? (wt.modified ? "warn" : "") : "outline");
    const wtEchoTxt = wtUnsupported
      ? (wt.message || WHEEL_TUNE_UNSUPPORTED_FALLBACK_MSG)
      : (wt && wt.ok
        ? `gain=${wt.wheel_gain_pct}% | dqw_obs=${wt.dqw_obs_scale_pct}% | fir_alpha=${wt.fir_alpha_pct}% | pitch_bias=${Number(wt.pitch_bias_deg).toFixed(2)}° (${wt.pitch_bias_cdeg}cdeg) | ${wt.modified ? "MOD" : "DEF"} | cfg=0x${Number(wt.config_version || 0).toString(16).padStart(8, "0").toUpperCase()}`
        : (wt && wt.message ? wt.message : "尚未查詢 0x1B 輪控參數（v4.1 預設 0% / 100% / 100% / 0cdeg）"));

    const hcMap = st.hipComp || {};
    const hcIdx = Number(st.hipCompEditIdx ?? 2);
    const hcDraft = st.hipCompDraft || { kp_scale_pct: 180, ff_scale_pct: 130, coulomb_cnm: 240, max_tau_cnm: 3000 };
    const hcCodes = ["LF", "LR", "RF", "RR"];
    const hcSummaryHtml = hcCodes.map((code, i) => {
      const rec = hcMap[String(i)];
      const txt = rec && rec.ok
        ? `kp ${rec.kp_scale_pct}% / ff ${rec.ff_scale_pct}% / c ${rec.coulomb_cnm} / τ≤${rec.max_tau_cnm}`
        : (i === 2 ? "默認 180/130/240/3000" : "默認 100/100/0/1800");
      return `<div class="well stack" style="gap:2px;padding:6px 8px">
        <div class="between"><small><strong>${code} (${i})</strong></small><span class="badge ${rec && rec.ok ? "" : "outline"}">${rec && rec.ok ? "SYNC" : "DEF"}</span></div>
        <small class="mono">${esc(txt)}</small>
      </div>`;
    }).join("");
    const hcCurRec = hcMap[String(hcIdx)];
    const hcEchoTxt = hcCurRec && hcCurRec.ok
      ? `${hcCodes[hcIdx]}(${hcIdx}): kp=${hcCurRec.kp_scale_pct}% | ff=${hcCurRec.ff_scale_pct}% | coulomb=${hcCurRec.coulomb_cnm}cNm | max_tau=${hcCurRec.max_tau_cnm}cNm | cfg=0x${Number(hcCurRec.config_version || 0).toString(16).padStart(8, "0").toUpperCase()}`
      : `當前編輯 ${hcCodes[hcIdx]}(${hcIdx}) — 尚未從實車讀回（點擊查詢全部或單髖讀取）`;

    const disarmedForLaunch = !tlm.is_armed && !tlm.is_hw_enabled && !tlm.is_ds5_deadman;
    const profileCards = profiles.map((p, idx) => {
      const titleTxt = p.label || `${p.id} // ${p.name}`;
      const startTxt = p.start_tilt_deg != null ? `${Number(p.start_tilt_deg).toFixed(0)}° (${Number(p.start_up_z).toFixed(3)})` : "--";
      const runTxt = p.run_tilt_deg != null ? `${Number(p.run_tilt_deg).toFixed(p.run_tilt_deg % 1 === 0 ? 0 : 1)}° (${Number(p.run_up_z).toFixed(3)})` : "--";
      const toTxt = p.timeout_s != null ? `${Number(p.timeout_s).toFixed(1)}s` : "--";
      const s0Default = p.stage0_default !== undefined ? Boolean(p.stage0_default) : idx !== 1;
      const isCur = idx === activeProfileIdx || p.id === st.rlDump?.profile || activeProf?.profile_idx === idx;
      return `<div class="well stack" style="gap:6px">
        <div class="between"><strong>${esc(titleTxt)}</strong><span class="row" style="flex:0 0 auto;gap:4px">${p.primary ? `<span class="badge">主力</span>` : ""}<span class="badge ${s0Default ? "" : "outline"}">${s0Default ? "Stage-0 ON" : "Stage-0 OFF"}</span></span></div>
        <small class="mono">${esc(p.standup_label)} / ${p.duration_s}s / timeout ${toTxt} | scale=${p.torque_scale} | hip≤${p.hip_limit_nm}Nm | whl≤${p.wheel_limit_nm}Nm | start ${startTxt} -> run ${runTxt}</small>
        <div class="row" style="flex-wrap:wrap">
          <button type="button" data-act="pol-profile-apply:${idx}" class="${isCur ? "primary" : "caution-btn"}">下發 0x18 切換</button>
          <button type="button" data-act="pol-profile:${esc(p.id)}">預載 UI</button>
          <button type="button" data-act="cli-copy:rl profile ${esc(p.id)}">複製 CLI</button>
        </div>
      </div>`;
    }).join("") || "<small>載入中…</small>";

    const screeningItems = [
      "Loop 490..510 Hz",
      "Infer <1500 / <2000 us",
      "Tilt |R,P| <14°",
      "|q_hip| <0.78 (0.80)",
      "Pair (-1.14, +1.04)",
      "L/R Sym <0.08 rad",
      "Max Temp <50°C",
      "WPM Sag <10%",
    ];
    const ds5BatRawSrc = Number(
      (st.bridge && st.bridge.ds5_battery > 0)
        ? st.bridge.ds5_battery
        : (st.status?.ds5_battery_raw || (freshTlm ? freshTlm.ds5_battery : 0) || 0)
    );
    const teleopRes = evaluateTeleopReadiness(freshTlm, {
      connected: Boolean(st.status?.link_connected),
      fresh: Boolean(freshTlm),
      stage0Active,
      profileIdx: activeProfileIdx,
      liveProfile: activeProf,
      knownOffsetsMrad: st.lastHipOffsetsMrad,
      ds5BatteryRaw: ds5BatRawSrc,
    });
    const ds5LowBat = Boolean(st.status?.ds5_low_battery || teleopRes.ds5_low_battery);
    const ds5LowBatMsg = st.status?.ds5_low_battery_message || teleopRes.ds5_low_battery_message || "";
    const ds5LowBatHint = st.status?.ds5_low_battery_arm_hint || teleopRes.ds5_low_battery_arm_hint || "";
    const ds5Dropped = Boolean(st.status?.ds5_bt_dropped_alert);
    const ds5DropBanner = st.status?.ds5_bt_dropped_banner || DS5_BT_DROPPED_BANNER;
    const ds5DropDetail = st.status?.ds5_bt_dropped_detail || "";
    const clampedLim = clampTeleopLimits(st.uiMaxVx, st.uiMaxWz, st.uiMaxDz);
    const estopHint = Boolean(
      !teleopRes.armed && (
        st.status?.estop_latched_hint
        || (!teleopRes.hw_enabled && Number(tlm.rl_fault || 0) === 16)
      )
    );
    const teleopHeroBody = `
      <div class="teleop-hero">
        <div class="between" style="flex-wrap:wrap;gap:6px">
          <div class="row" style="flex:0 0 auto;gap:6px;flex-wrap:wrap">
            <span id="teleop-state-badge" class="badge ${teleopRes.armed ? (teleopRes.hw_enabled ? "" : "warn") : (teleopRes.ready ? "" : "fail")}">${teleopRes.armed ? (teleopRes.hw_enabled ? "TELEOP ACTIVE" : "TELEOP STANDBY") : (teleopRes.ready ? "READY FOR 0x0C" : "WAIT / BLOCKED")}</span>
            <span id="teleop-ds5-badge" class="badge warn" ${teleopRes.ds5_warning ? "" : "hidden"}>${esc(TELEOP_DS5_WARNING_MSG)}</span>
            <span class="badge outline" id="teleop-lim-chip">${esc(`0x0B: vx≤${clampedLim.max_vx.toFixed(2)} / wz≤${clampedLim.max_wz.toFixed(2)} / dz≤${clampedLim.max_dz.toFixed(2)}`)}</span>
          </div>
          <span class="badge ${batBadgeCls}">${esc(batBadgeTxt)}</span>
        </div>
        <div id="teleop-ds5-lowbat-box" class="ds5-alert-box" role="alert" ${ds5LowBat ? "" : "hidden"}>
          <div id="teleop-ds5-lowbat-msg">${esc(ds5LowBatMsg)}</div>
          <small id="teleop-ds5-lowbat-hint">${esc(ds5LowBatHint)}</small>
        </div>
        <div id="teleop-ds5-drop-box" class="ds5-alert-box" role="alert" ${ds5Dropped ? "" : "hidden"}>
          <div class="between" style="flex-wrap:wrap;gap:6px">
            <span id="teleop-ds5-drop-msg">${esc(ds5DropBanner)}</span>
            <button type="button" class="ds5-banner-dismiss" data-act="dismiss-ds5-drop">關閉提醒</button>
          </div>
          <small id="teleop-ds5-drop-detail" class="mono">${esc(ds5DropDetail)}</small>
        </div>
        <div id="teleop-estop-callout" class="estop-callout" ${estopHint ? "" : "hidden"}>檢測到急停鎖存 (floor_estop_)：0x01 急停會鎖存並阻擋 DS5 L1 起身，請先點擊右側「解除急停 [0x0C=0]」清除鎖存。</div>
        <div id="teleop-live-banner" class="teleop-banner${teleopRes.hw_enabled ? " active" : ""}" ${teleopRes.armed ? "" : "hidden"}>${esc(teleopRes.banner_text || TELEOP_BANNER_STANDBY_MSG)}</div>
        <div class="teleop-cta-row">
          <button id="teleop-cta-btn" type="button" data-act="${teleopRes.armed ? "teleop-exit" : "teleop-enter"}" class="${teleopRes.armed ? "danger" : "primary"} teleop-hero-btn">${teleopRes.armed ? "退出遥控 / 急停 [0x0C=0]" : "一键进入遥控模式 [0x0C]"}</button>
          <button id="teleop-clear-estop-btn" type="button" data-act="teleop-exit" class="teleop-clear-btn${estopHint ? " caution-btn" : ""}" ${teleopRes.armed ? "hidden" : ""}>解除急停 [0x0C=0]</button>
        </div>
        <small id="teleop-readiness-line" class="${teleopRes.ready || teleopRes.armed ? "passText" : "warnText"}">${esc(teleopRes.armed ? "已解鎖無線遙控（無限時長），可使用 DS5 Single-Tap L1 起身/急停或點擊上方紅色按鈕退出。" : (teleopRes.ready ? (teleopRes.fault_notice || "就緒：點擊主按鈕將先下發 0x0B 安全限幅，收到 ACK 後立即下發 0x0C=1 進入無限時長遙控待命。") : `未就緒: ${teleopRes.blockers.join(" | ")}`))}</small>
        <div class="well mono v63-echo" id="teleop-echo">${esc(st.lastTeleopEcho || "尚未執行一鍵進入遙控 [0x0B → 0x0C]")}</div>
        <div class="teleop-divider stack" style="gap:6px">
          <small>次要選項 · 定時平地起身測試（[0x0D]，到期自動上鎖）</small>
          <div class="row" style="flex-wrap:wrap;gap:8px">
            <div class="group" style="flex:0 0 auto;min-width:190px">
              <button type="button" data-act="tr-preset:6000" aria-pressed="${launchDurMs === 6000}">6s</button>
              <button type="button" data-act="tr-preset:8000" aria-pressed="${launchDurMs === 8000}">8s</button>
              <button type="button" data-act="tr-preset:10000" aria-pressed="${launchDurMs === 10000}">10s</button>
            </div>
            <button type="button" data-act="pol-timed-run" class="caution-btn" style="flex:1.4">${esc(`${(launchDurMs / 1000).toFixed(launchDurMs % 1000 === 0 ? 0 : 1)}s 定时平地起身测试 [0x0D]`)}</button>
            <button type="button" data-act="v63-sync-all" style="flex:0 0 185px">全參數同步 (0x18..0x1F)</button>
          </div>
        </div>
      </div>
    `;
    const round1Body = `
      <div class="${s0CardCls} well stack" id="s0-card" style="gap:8px">
        <div class="between" style="flex-wrap:wrap;gap:6px">
          <span class="badge ${s0.badgeCls}" id="s0-state-badge">${esc(s0.label)}</span>
          <span class="badge outline" id="s0-mode-chip">${esc(modeChipTxt)}</span>
          <span class="badge ${batBadgeCls}" id="s0-bat-chip">${esc(batBadgeTxt)}</span>
        </div>
        <div class="matrix" style="--cols:6">
          <div><label>max |q| (&lt;${s0.limits.q_limit_rad.toFixed(2)})</label><output id="s0-val-q" class="${!s0m ? "" : (s0Bad.has("q") ? "failText" : "passText")}">${s0m ? `${s0m.max_q.toFixed(3)} rad` : "--"}</output></div>
          <div><label>diff L/R (${s0.limits.pair_diff_min_rad.toFixed(2)}..+${s0.limits.pair_diff_max_rad.toFixed(2)})</label><output id="s0-val-diff" class="${!s0m ? "" : ((s0Bad.has("diff_l") || s0Bad.has("diff_r")) ? "failText" : "passText")}">${s0m ? `${s0m.diff_l.toFixed(2)}/${s0m.diff_r.toFixed(2)}` : "--"}</output></div>
          <div><label>up_z (≥${s0.limits.min_up_z.toFixed(3)})</label><output id="s0-val-upz" class="${!s0m ? "" : (s0Bad.has("tilt") ? "failText" : "passText")}">${s0m ? `${s0m.up_z.toFixed(3)} (${s0m.tilt_deg.toFixed(1)}°)` : "--"}</output></div>
          <div><label>fold [0.45..0.84]</label><output id="s0-val-fold">${s0m ? `${s0m.fold_l.toFixed(2)}/${s0m.fold_r.toFixed(2)}` : "--"}</output></div>
          <div><label>swing [-0.12..+0.05]</label><output id="s0-val-swing">${s0m ? `${s0m.swing_l.toFixed(2)}/${s0m.swing_r.toFixed(2)}` : "--"}</output></div>
          <div><label>|asym| (≤0.08)</label><output id="s0-val-asym">${s0m ? `${s0m.asym.toFixed(3)}` : "--"}</output></div>
        </div>
        <small id="s0-detail" class="${s0.state === "blocked" ? "failText" : (s0.ready ? "passText" : "")}">${s0.state === "blocked" ? esc(`超限軸: ${s0.violations.join(" | ")}`) : (s0.ready ? (s0.state === "crouch_direct" ? "當前已處於蹲姿窗口，啟動後將跳過 Stage-0 直接起立。" : "平地免墊啟動就緒：可直接從垂直小腿 / 未墊車尾狀態啟動 Stage-0 -> RL。") : "等待新鮮 0x82 遙測以評估平地起立就緒狀態。")}</small>
        <div id="s0-fault-note" class="fault5-cleared-note" ${s0.historicalFaultCleared ? "" : "hidden"}>
          <small class="warnText"><strong>${esc(s0.faultNotice || HISTORICAL_FAULT5_CLEARED_MSG)}</strong></small>
        </div>
      </div>
      ${renderWrapAlertHtml(st, "policy")}
      <div class="between" style="flex-wrap:wrap;gap:8px">
        <strong>Run 18+ 地面安全檔位 (p0..p5 · 0x18 · P4 為主力預設)</strong>
        <button type="button" data-act="pol-profile-query" style="flex:0 0 190px;min-height:30px">查詢當前檔位 (0x18 0xFF)</button>
      </div>
      <div class="well mono v63-echo" id="pol-profile-echo">${activeProf ? esc(`ACTIVE ${activeProf.profile_id} (${activeProf.standup_code}) | raw_lim=${Number(activeProf.hw_hip_limit_nm).toFixed(2)}/${Number(activeProf.hw_wheel_limit_nm).toFixed(4)} Nm | cfg=0x${Number(activeProf.config_version || 0).toString(16).padStart(8, "0").toUpperCase()} | tilt=${Number(activeProf.start_tilt_deg).toFixed(2)}/${Number(activeProf.run_tilt_deg).toFixed(2)}°`) : "尚未收到 0x18 安全配置檔應答（連線後將自動發送 0x18 0xFF 查詢）"}</div>
      <div class="grid-3">${profileCards}</div>
      <div class="well stack" style="gap:6px">
        <div class="between">
          <strong>0x1A Stage-0 自動預蹲參數控制 (失能態可改)</strong>
          <span class="badge ${pcBadgeCls}" id="pc-badge">${esc(pcBadgeTxt)}</span>
        </div>
        <div class="grid-4">
          <label class="stack"><small>ramp_ms (500..2500)</small><input type="number" id="pc-ramp" min="0" max="2500" step="50" value="${esc(pcDraft.ramp_ms)}"></label>
          <label class="stack"><small>max_tau_cNm (600..1800)</small><input type="number" id="pc-tau" min="0" max="1800" step="50" value="${esc(pcDraft.max_tau_cnm)}"></label>
          <label class="stack"><small>ff_scale_pct (0..100)</small><input type="number" id="pc-ff" min="0" max="100" step="1" value="${esc(pcDraft.ff_scale_pct)}"></label>
          <label class="stack"><small>timeout_ms (1500..4000)</small><input type="number" id="pc-timeout" min="0" max="4000" step="100" value="${esc(pcDraft.timeout_ms)}"></label>
        </div>
        <div class="row" style="flex-wrap:wrap">
          <button type="button" data-act="v63-pc:0">查詢 Stage-0 (op=0)</button>
          <button type="button" data-act="v63-pc:1" class="caution-btn" ${disarmedForLaunch ? "" : "disabled"}>關閉 Stage-0 (op=1)</button>
          <button type="button" data-act="v63-pc:2" class="primary" ${disarmedForLaunch ? "" : "disabled"}>啟用 / 套用 (op=2)</button>
        </div>
        <div class="well mono v63-echo" id="v63-pc-echo">${esc(pcEchoTxt)}</div>
      </div>
      <div class="well stack" style="gap:6px">
        <div class="between">
          <strong>0x1B 輪控與防搖阻尼在線調參 (不改變 active_profile)</strong>
          <span class="badge ${wtBadgeCls}" id="wt-badge">${esc(wtBadgeTxt)}</span>
        </div>
        <div class="grid-4">
          <label class="stack"><small>wheel_gain_pct (0..50, 默0)</small><input type="number" id="wt-gain" min="-1" max="50" step="1" value="${esc(wtDraft.wheel_gain_pct)}"></label>
          <label class="stack"><small>dqw_obs_scale_pct (50..100, 默100)</small><input type="number" id="wt-dqw" min="-1" max="100" step="1" value="${esc(wtDraft.dqw_obs_scale_pct)}"></label>
          <label class="stack"><small>fir_alpha_pct (50..100, 默100)</small><input type="number" id="wt-fir" min="-1" max="100" step="1" value="${esc(wtDraft.fir_alpha_pct)}"></label>
          <label class="stack"><small>pitch_bias_cdeg (-300..300, 默0)</small><input type="number" id="wt-pitch" min="-300" max="300" step="5" value="${esc(wtDraft.pitch_bias_cdeg)}"></label>
        </div>
        <div class="row" style="flex-wrap:wrap">
          <button type="button" data-act="v63-wt:0">查詢輪控 (op=0)</button>
          <button type="button" data-act="v63-wt:1" class="caution-btn" ${disarmedForLaunch ? "" : "disabled"}>重置預設 (op=1)</button>
          <button type="button" data-act="v63-wt:2" class="primary" ${disarmedForLaunch ? "" : "disabled"}>套用輪控參數 (op=2)</button>
        </div>
        <div class="well mono v63-echo" id="v63-wt-echo">${esc(wtEchoTxt)}</div>
      </div>
      <div class="well stack" style="gap:6px">
        <div class="between">
          <strong>0x1F 四髖解耦補償讀寫 (max_tau 硬上限 3000 cNm)</strong>
          <button type="button" data-act="v63-hc-query-all" style="flex:0 0 150px;min-height:28px">查詢四髖 (0..3)</button>
        </div>
        <div class="grid-4">${hcSummaryHtml}</div>
        <div class="grid-5" style="display:grid;grid-template-columns:repeat(5,minmax(0,1fr));gap:6px">
          <label class="stack"><small>目標髖 (0..3)</small>
            <select id="hc-idx">
              <option value="0" ${hcIdx === 0 ? "selected" : ""}>LF (0)</option>
              <option value="1" ${hcIdx === 1 ? "selected" : ""}>LR (1)</option>
              <option value="2" ${hcIdx === 2 ? "selected" : ""}>RF (2)</option>
              <option value="3" ${hcIdx === 3 ? "selected" : ""}>RR (3)</option>
            </select>
          </label>
          <label class="stack"><small>kp_pct (50..300)</small><input type="number" id="hc-kp" min="50" max="300" step="5" value="${esc(hcDraft.kp_scale_pct)}"></label>
          <label class="stack"><small>ff_pct (50..300)</small><input type="number" id="hc-ff" min="50" max="300" step="5" value="${esc(hcDraft.ff_scale_pct)}"></label>
          <label class="stack"><small>coulomb_cNm (0..600)</small><input type="number" id="hc-coulomb" min="0" max="600" step="10" value="${esc(hcDraft.coulomb_cnm)}"></label>
          <label class="stack"><small>max_tau_cNm (0..3000)</small><input type="number" id="hc-maxtau" min="0" max="3000" step="50" value="${esc(hcDraft.max_tau_cnm)}"></label>
        </div>
        <div class="row" style="flex-wrap:wrap">
          <button type="button" data-act="v63-hc-query">查詢選定髖 (0x1F)</button>
          <button type="button" data-act="v63-hc-write" class="primary" ${disarmedForLaunch ? "" : "disabled"}>寫入補償參數 (失能態)</button>
        </div>
        <div class="well mono v63-echo" id="v63-hc-echo">${esc(hcEchoTxt)}</div>
      </div>
      <div class="well notice-list stack" style="gap:4px">
        <strong>v4.3.3 v5 無限時長 DS5 遙控與 0.8s 斷連剎停須知</strong>
        <small>• <strong>DS5 低電量紅燈與 0.8s 斷連剎停</strong>：Bluepad32 <code>ctl-&gt;battery = (r-&gt;status &amp; 0x0F)*25+1</code> 原樣透傳，<code>raw=1</code> 為 Level 0（<code>&lt;10%</code>）、<code>raw=26</code> 為 Level 1（<code>10%..19%</code>）；<code>1 ≤ raw ≤ 38</code> 且在線時顯示不可關閉紅條警告（<code>raw=0</code> 不誤報）。行駛中（<code>armed=1</code> 或 <code>rl_mode=2</code>）若藍牙斷連將觸發底盤 <code>0.8s</code> 受控剎停並寫入 <code>DS5_BT_DROPPED</code> 至 <code>.log</code> / CSV <code>event_marker</code> / CLI <code>.txt</code>。</small>
        <small>• <strong>一鍵進入遙控模式 [0x0C]</strong>：點擊上方置頂主按鈕自動依序執行 <code>0x0B → ACK → 0x0C=1</code>（新韌體零延遲）；遇舊韌體 <code>StartWindow</code> 重填 <code>fault=13</code> 時自動等待 <code>350 ms</code> 單次重試。待命態輕點 DS5 <code>L1</code> 起身並鎖定使能，再點 <code>L1</code> 或按 <code>○</code> 0ms 急停；<code>ds5_online=0</code> 僅提示非阻塞提醒「请打开 DS5 手柄」。</small>
        <small>• <strong>0x01 急停鎖存解除 [0x0C=0]</strong>：觸發 <code>0x01</code> 急停後韌體會鎖存 <code>floor_estop_</code> 並阻擋 DS5 <code>L1</code> 起身，點擊「解除急停 [0x0C=0]」即可一鍵清除鎖存。</small>
        <small>• <strong>v4.1 安全限幅與輪控預設</strong>：<code>0x0B</code> 推薦預設 <code>0.70 / 1.20 / 0.05</code>（硬上限 <code>vx ≤ 1.20 m/s / wz ≤ 2.50 rad/s / dz ≤ 0.05 m</code>，L2/R2 主動升降預設開啟）；<code>0x1B</code> v4.1 預設為 <code>[0, 100, 100, 0]</code>。</small>
        <small>• <strong>歷史鎖存 fault==5 / 7 / 13 非阻塞</strong>：失能且 <code>rl_mode=0</code>、全 6 電機與 IMU 在線、<code>||gyro|| ≤ 0.40 rad/s</code>、無 9:1 跳圈且即時姿態綠燈時，舊 <code>rl_fault=5</code>（超限）、<code>7</code>（起身超時）與 <code>13</code>（啟動反饋缺失）不再阻塞進入遙控；<code>rl_mode=3</code> 與 <code>1/2/3/8/16</code> 仍嚴格攔截。</small>
        <small>• <strong>9:1 上電單髖跳圈自動恢復 (0x02 → 0x07)</strong>：未動車斷電重上電後，若單髖邊界跳變 <code>±2π/9 rad (±698 mrad = ±40°)</code>，可在失能靜止態一鍵執行 <code>0x02 → 0x07</code> 寫入 Sector 7 Flash（零上力、免重標定）。</small>
        <small>• <strong>≥2s 靜止再上力 &amp; 電池檢查</strong>：上力前靜置至少 2 秒讓 Mahony 收斂陀螺零偏；建議靜置電壓 <strong>≥ 23.0 V</strong>（實測 Run 1 峰值 <code>295.5 W / 15.34 A</code> 壓降至 <code>19.26 V</code>）。</small>
      </div>
      <div class="between">
        <strong>Round 1 即時 8 項安全篩查 (RL 運行態)</strong>
        <span class="badge outline" id="scr-overall">WAIT</span>
      </div>
      <div class="grid-4">
        ${screeningItems.map((lbl, i) => `
          <div class="well stack" style="gap:4px">
            <div class="between"><small>${esc(lbl)}</small><span class="badge outline" id="scr-b-${i}">--</span></div>
            <output id="scr-v-${i}" class="mono">--</output>
          </div>
        `).join("")}
      </div>
      <div class="well stack" style="gap:6px">
        <div class="between"><strong>被動 0x85 CLI <code>rl dump</code> 快照</strong><button type="button" data-act="cli-copy:rl dump" style="flex:0 0 130px;min-height:28px">複製 rl dump</button></div>
        <div id="pol-rl-dump" class="mono"><small>尚未收到 MCU 0x85 rl dump JSON（可於 USB CDC 輸入 <code>rl dump</code> 或在 Demo 注入測試）</small></div>
      </div>
    `;

    const specs = st.v63Specs || {};
    const pf = st.lastPreflight || null;
    const buz = st.lastBuzzer || null;
    const disarmedNow = !tlm.is_armed && !tlm.is_hw_enabled && !tlm.is_ds5_deadman;
    const v63QuickBody = `
      <div class="v63-sync-strip">
        <span class="badge knock">${esc(specs.firmware_sync_tag || "v6.3 v5 · P4 · 0.8s 断连刹停")}</span>
        <div class="bus-iso-chip"><strong>FDCAN1</strong><span>${esc(specs.bus_fdcan1_summary || "FDCAN1: 四髖 CyberGear (LF=5, LR=3, RF=4, RR=2)")}</span></div>
        <div class="bus-iso-chip"><strong>FDCAN2</strong><span>${esc(specs.bus_fdcan2_summary || "FDCAN2: 雙輪電調 / 雲台 (硬隔離)")}</span></div>
      </div>
      <div class="row" style="flex-wrap:wrap">
        <button type="button" data-act="v63-preflight" class="primary">執行 0x17 只讀預檢 (0x5102)</button>
        <button type="button" data-act="tab:2">前往 03 POSE · 0x14 標定 / 診斷 / 動畫預覽</button>
      </div>
      <div class="well mono v63-echo">${pf ? esc(`${pf.passed ? "PASS" : "REJECT"} | cfg=0x${pf.config_version != null ? Number(pf.config_version).toString(16).padStart(8, "0").toUpperCase() : "--------"} | ${pf.detail}`) : "尚未執行 0x17 V1 P2 只讀預檢"}</div>
      <div class="well stack" style="gap:6px">
        <div class="between"><strong>0x19 蜂鳴器控制 (TIM12_CH2 Tier 1)</strong><span class="badge outline">${buz ? esc(`${buz.muted ? "MUTED" : "UNMUTED"} · ${buz.tier_label}`) : "STANDBY"}</span></div>
        <div class="row" style="flex-wrap:wrap">
          <button type="button" data-act="v63-buz:0">查詢 (op=0)</button>
          <button type="button" data-act="v63-buz:1">取消靜音 (op=1)</button>
          <button type="button" data-act="v63-buz:2" class="caution-btn">靜音停止 (op=2)</button>
          <label class="row" style="flex:0 0 130px;gap:6px"><small>TONE</small><input type="number" id="v63-buz-tone" min="0" max="15" value="${esc(st.buzzerToneId ?? 0)}"></label>
          <button type="button" data-act="v63-buz:3" ${disarmedNow ? "" : "disabled"}>失能試音 (op=3)</button>
        </div>
        <div class="well mono v63-echo" id="v63-buz-echo">${buz ? esc(`muted=${buz.muted ? 1 : 0} | playing=${buz.playing ? 1 : 0} | last_tone=${buz.last_tone_id} | tier=${buz.tier_label} (${buz.tier})`) : "尚未查詢 0x19 蜂鳴器狀態"}</div>
      </div>
    `;

    return bandHtml(5, "無限時長遙控、策略參數與 v4.1 安全配置", "0x0B/0x0C TELEOP // 0x09..0x1F // v4.1", "", st, SVG_ICONS.radarDome())
      + `<div class="panels">
        ${panel(1, "一鍵進入無線遙控模式 (無限時長)", "0x0B -> 0x0C // SINGLE-TAP L1", teleopHeroBody, true, { dotTitle: "TELEOP 0X0C", ghost: "TELEOP", oledAccent: true, spotTitle: true })}
        ${panel(2, "起身模式與 360° 自扶正", "0x0F // 0x10", standupBody, true, { dotTitle: "POLICY", ghost: "RL-RUN" })}
        ${panel(3, "被動總線節點、門控與 6D 輸出", "0x82 + 0x86", passiveBody, false, { dotTitle: "BUS NODES" })}
        ${panel(4, "底盤模態、網路模型與解鎖", "0x11 // 0x09 // 0x0C", modelBody, false, { dotTitle: "RL MODEL" })}
        ${panel(5, "力矩縮放與遙控限幅", "0x0A // 0x0B", limitsBody, false, { dotTitle: "TORQUE" })}
        ${panel(6, "定時試運行與 DWT 算力負載", "0x0D // 0x0E", benchBody, true, { dotTitle: "DWT CPU", oledAccent: true })}
        ${panel(7, "Stage-0 平地就緒、P0..P5 檔位、0x1A/0x1B/0x1F 與篩查", "v4.1 // 0x18 // 0x1A // 0x1B // 0x1F", round1Body, true, { dotTitle: "V4.1 CFG" })}
        ${panel(8, "v6.3 总线硬隔离、0x17 只读预检与 0x19 蜂鸣器", "0x13..0x19 // BUS ISOLATION", v63QuickBody, true, { dotTitle: "PREFLIGHT" })}
      </div>`;
  }

  // ---- 06 SERIAL & REC ----
  function renderSerialRecTab(st) {
    const status = st.status || {};
    const rec = status.recorder || {};
    const bridges = status.bridges || {};
    const tcpCli = bridges.tcp_cli || {};
    const pty = bridges.pty || {};
    const vofa = bridges.vofa || {};
    const pj = bridges.plotjuggler || {};

    const cliPanel = `
      <div class="row" style="flex-wrap:wrap">
        <div class="group" style="flex:1.4">
          ${["ALL", "CLI", "CAN", "DUMP", "ACK", "WARN"].map((lv) =>
            `<button type="button" data-act="cli-filter:${lv}" aria-pressed="${st.cliFilter === lv}">${lv}</button>`
          ).join("")}
        </div>
        <input type="text" id="cli-search" value="${esc(st.cliSearch || "")}" placeholder="關鍵字搜尋 (如 FDCAN / ACK / fault)" style="flex:1.2">
      </div>
      <div class="row" style="flex-wrap:wrap">
        <button type="button" data-act="cli-pause" aria-pressed="${st.cliPaused}">${st.cliPaused ? "恢復捲動" : "暫停捲動"}</button>
        <button type="button" data-act="cli-clear">清空終端視窗</button>
        <a href="/api/cli/export" download="mc02_cli_log.txt" style="flex:1;text-decoration:none"><button type="button" style="width:100%">匯出終端文字日誌 (.txt · 僅 CLI 緩衝，非 148 欄 CSV)</button></a>
        ${status.link_mode === "demo" ? `<button type="button" data-act="cli-demo-inj:fdcan_warn">FDCAN 告警</button><button type="button" data-act="cli-demo-inj:utf8_split">UTF-8 分片</button><button type="button" data-act="cli-demo-inj:rl_profile">rl profile</button><button type="button" data-act="cli-demo-inj:rl_dump">rl dump</button>` : ""}
      </div>
      <div class="well stack" style="gap:6px">
        <div class="between"><small>雙向無線串口上行 (0x05 TX -> MCU，或 Pico 原始 TCP :2323)</small></div>
        <div class="row" style="flex-wrap:wrap">
          <input type="text" id="cli-tx-input" value="${esc(st.cliTxDraft || "")}" placeholder="輸入 CLI 指令後按 Enter 發送（如 rl status / rl dump）" style="flex:2">
          <button type="button" data-act="cli-tx-send" class="primary" style="flex:0 0 118px">發送 (0x05)</button>
        </div>
        <div class="row" style="flex-wrap:wrap">
          <button type="button" data-act="cli-tx:rl status">發送 rl status</button>
          <button type="button" data-act="cli-tx:rl dump">發送 rl dump</button>
          <button type="button" data-act="cli-copy:rl profile p0">複製 p0 dry6</button>
          <button type="button" data-act="cli-copy:rl profile p1">複製 p1 probe6</button>
          <button type="button" data-act="cli-copy:rl profile p2">複製 p2 stand6</button>
          <button type="button" data-act="cli-copy:rl profile p3">複製 p3 stand8</button>
          <button type="button" data-act="cli-copy:rl profile p4">複製 p4 full8</button>
          <button type="button" data-act="cli-copy:rl profile p5">複製 p5 lqr8</button>
        </div>
      </div>
      <div id="cli-rl-dump" class="well"></div>
      <div id="cli-buses" class="grid-3"></div>
      <div id="cli-terminal"></div>
      <div class="between"><small id="cli-stats-line">Chunks: 0 | Lines: 0 | Seq Gaps: 0</small><small>0x05 TX / 0x85 RX (57 B/幀)</small></div>
    `;

    const vofaOpts = (vofa.presets || ["att_imu", "hips", "wheels_vel", "rl_gimbal", "all_core"]).map((p) =>
      `<option value="${esc(p)}" ${p === vofa.preset ? "selected" : ""}>${esc(p)}</option>`
    ).join("");

    const bridgesPanel = `
      <div class="stack">
        <div class="well stack">
          <div class="between"><strong>1. TCP 原始無線串口透傳 (0x85 / Pico :2323 雙向)</strong><span class="badge ${tcpCli.enabled ? "" : "outline"}">${tcpCli.enabled ? `LISTENING :${tcpCli.port}` : "STOPPED"}</span></div>
          <div class="row">
            <input type="number" id="br-tcp-port" value="${tcpCli.port || 14551}" style="flex:0 0 110px">
            <button type="button" data-act="br-tcp-toggle" aria-pressed="${Boolean(tcpCli.enabled)}">${tcpCli.enabled ? "停止 TCP 橋接" : "啟動 TCP 串口"}</button>
            <small>Clients: ${tcpCli.clients || 0} | TX: ${fmtBytes(tcpCli.bytes_sent)}</small>
          </div>
          <small>Pico 2 W 直連雙向通道：<code>nc 192.168.4.1 2323</code>（直接透傳 0x05 TX / 0x85 RX）</small>
        </div>

        <div class="well stack">
          <div class="between"><strong>2. Linux POSIX PTY 虛擬串口</strong><span class="badge ${pty.enabled ? "" : (pty.supported ? "outline" : "warn")}">${pty.enabled ? esc(pty.symlink_path) : (pty.supported ? "IDLE" : "WINDOWS N/A")}</span></div>
          <div class="row">
            <button type="button" data-act="br-pty-toggle" aria-pressed="${Boolean(pty.enabled)}" ${pty.supported ? "" : "disabled"}>${pty.enabled ? "關閉 PTY" : "建立 /tmp/mc02-wireless-uart"}</button>
            <small>${pty.enabled ? esc(`minicom -D ${pty.symlink_path}`) : esc(pty.error || "供 minicom / screen 直接開啟")}</small>
          </div>
        </div>

        <div class="well stack">
          <div class="between"><strong>3. VOFA+ 即時波形串流</strong><span class="badge ${vofa.enabled ? "" : "outline"}">${vofa.enabled ? `${String(vofa.protocol).toUpperCase()} :${vofa.tcp_port}` : "STOPPED"}</span></div>
          <div class="row">
            <select id="br-vofa-proto">
              <option value="justfloat" ${vofa.protocol === "justfloat" ? "selected" : ""}>JustFloat (二進制浮點)</option>
              <option value="firewater" ${vofa.protocol === "firewater" ? "selected" : ""}>FireWater (CSV 字串)</option>
            </select>
            <select id="br-vofa-preset">${vofaOpts}</select>
            <input type="number" id="br-vofa-port" value="${vofa.tcp_port || 14552}" style="flex:0 0 96px">
          </div>
          <div class="row">
            <button type="button" data-act="br-vofa-toggle" aria-pressed="${Boolean(vofa.tcp_enabled)}">${vofa.tcp_enabled ? "停止 VOFA+ TCP" : "啟動 VOFA+ TCP Server"}</button>
            <small>通道: ${esc((vofa.channels || []).join(", "))}</small>
          </div>
        </div>

        <div class="well stack">
          <div class="between"><strong>4. PlotJuggler UDP JSON 推流</strong><span class="badge ${pj.enabled ? "" : "outline"}">${pj.enabled ? `UDP -> ${pj.host}:${pj.port}` : "STOPPED"}</span></div>
          <div class="row">
            <input type="text" id="br-pj-host" value="${esc(pj.host || "127.0.0.1")}">
            <input type="number" id="br-pj-port" value="${pj.port || 9870}" style="flex:0 0 96px">
            <button type="button" data-act="br-pj-toggle" aria-pressed="${Boolean(pj.enabled)}">${pj.enabled ? "停止推流" : "啟動 PlotJuggler UDP"}</button>
          </div>
        </div>
      </div>
    `;

    const isRec = Boolean(rec.active);
    const sessions = rec.sessions || [];
    const existingIds = sessions.map((s) => String(s.id || ""));
    const quickTarget = st.quickRenameId
      ? sessions.find((s) => s.id === st.quickRenameId && !s.active)
      : null;
    let quickRenameHtml = "";
    if (quickTarget) {
      const qDraft = st.quickRenameDraft !== undefined && st.quickRenameDraft !== null
        ? String(st.quickRenameDraft)
        : String(quickTarget.id);
      const qVal = validateSessionName(qDraft, existingIds, quickTarget.id);
      const qErr = st.quickRenameError || (!qVal.ok ? qVal.error : "");
      const qHint = qErr
        ? qErr
        : (qVal.sanitized !== qDraft.trim()
          ? `將儲存為: ${qVal.sanitized}`
          : `可用名稱: ${qVal.sanitized}（支援中文、空白、-、_）`);
      quickRenameHtml = `
        <div class="rec-quick-rename" id="rec-quick-rename-banner">
          <div class="between" style="flex-wrap:wrap;gap:6px">
            <strong>錄製已停止 — 快速命名這次運行？</strong>
            <small class="mono">${esc(quickTarget.id)} · ${quickTarget.rows || 0} rows</small>
          </div>
          <div class="row" style="flex-wrap:wrap;gap:6px">
            <input type="text" id="rec-quick-rename-input" maxlength="120" placeholder="例如：操场测试 1" value="${esc(qDraft)}">
            <button type="button" id="rec-quick-save-btn" data-act="rec-quick-save" class="primary" ${qVal.ok ? "" : "disabled"}>儲存名稱</button>
            <button type="button" data-act="rec-quick-dismiss">保留預設名稱</button>
          </div>
          <div class="rec-rename-hint ${qErr ? "err" : "ok"}" id="rec-quick-rename-hint">${esc(qHint)}</div>
        </div>
      `;
    }

    const sessionsHtml = sessions.map((s) => {
      const isRenaming = Boolean(st.renamingSessionId && st.renamingSessionId === s.id && !s.active);
      let inlineEditor = "";
      if (isRenaming) {
        const rDraft = st.renameDraft !== undefined && st.renameDraft !== null
          ? String(st.renameDraft)
          : String(s.id);
        const rVal = validateSessionName(rDraft, existingIds, s.id);
        const rErr = st.renameError || (!rVal.ok ? rVal.error : "");
        const rHint = rErr
          ? rErr
          : (rVal.sanitized !== rDraft.trim()
            ? `將儲存為: ${rVal.sanitized}`
            : `可用名稱: ${rVal.sanitized}（最多 ${MAX_SESSION_NAME_LEN} 字元）`);
        inlineEditor = `
          <div class="rec-rename-inline" id="rec-rename-inline">
            <div class="row" style="flex-wrap:wrap;gap:6px">
              <input type="text" id="rec-rename-input" maxlength="120" placeholder="輸入新名稱（支援中文、空白、-、_）" value="${esc(rDraft)}">
              <button type="button" id="rec-rename-save-btn" data-act="rec-rename-save" class="primary" ${rVal.ok ? "" : "disabled"}>確認重命名</button>
              <button type="button" data-act="rec-rename-cancel">取消</button>
            </div>
            <div class="rec-rename-hint ${rErr ? "err" : "ok"}" id="rec-rename-hint">${esc(rHint)}</div>
          </div>
        `;
      }
      return `
      <div class="well stack" style="gap:6px">
        <div class="between" style="flex-wrap:wrap;gap:6px">
          <strong class="mono">${esc(s.id)}</strong>
          <div class="row" style="flex:0 0 auto;gap:4px">
            <span class="badge ${s.active ? "fail" : "outline"}" ${s.active ? `id="rec-active-rows"` : ""}>${s.active ? `RECORDING · FULL-SESSION CSV (${s.rows} rows)` : `FULL-SESSION CSV · ${s.rows} rows`}</span>
          </div>
        </div>
        <div class="between" style="flex-wrap:wrap;gap:6px">
          <small>總大小 ${fmtBytes(s.bytes)} (CSV ${fmtBytes(s.csv_bytes)} / LOG ${fmtBytes(s.log_bytes || 0)} · 下載前自動 Flush)</small>
          <div class="row" style="flex:0 0 auto">
            ${s.has_csv ? `<a href="/api/recordings/${encodeURIComponent(s.id)}/csv" download><button type="button">下載完整 CSV (${s.rows} 列)</button></a>` : ""}
            ${s.has_log !== false ? `<a href="/api/recordings/${encodeURIComponent(s.id)}/log" download><button type="button">下載會話 LOG</button></a>` : ""}
            <button type="button" data-act="rec-rename-open:${esc(s.id)}" ${s.active ? "disabled" : ""}>重命名</button>
            <button type="button" data-act="rec-del:${esc(s.id)}" ${s.active ? "disabled" : ""} class="${st.pendingDel === s.id ? "danger" : ""}">${st.pendingDel === s.id ? "確認刪除" : "刪除"}</button>
          </div>
        </div>
        ${inlineEditor}
      </div>
    `;
    }).join("") || "<p>尚無本機錄製檔案</p>";

    const recPanel = `
      <div class="between" style="flex-wrap:wrap;gap:6px">
        <span class="badge knock">FULL-SESSION 148-COL CSV (134+14 WPM)</span>
        <span class="badge ${isRec ? "fail" : "warn"}">${isRec ? "REC STREAMING" : "IDLE"}</span>
      </div>
      <small>完整會話 148 欄磁碟 CSV（與 .log 同步落盤，下載進行中會話前自動 Flush；與上方 <code>04 SCOPE</code> 20s 環形緩衝及左側 CLI <code>.txt</code> 不同）。</small>
      <div class="matrix" style="--cols:5">
        <div><label>錄製時長</label><output id="rc-elapsed">${fmtClockMs(rec.elapsed_ms)}</output></div>
        <div><label>樣本列數</label><output id="rc-rows">${rec.samples || 0}</output></div>
        <div><label>檔案大小</label><output id="rc-bytes">${fmtBytes(rec.bytes_written)}</output></div>
        <div><label>寫盤速率</label><output id="rc-rate">${rec.write_hz || 0}Hz / ${fmtBytes(rec.write_bps)}/s</output></div>
        <div><label>磁碟剩餘</label><output id="rc-free">${fmtBytes(rec.free_bytes)}</output></div>
      </div>
      ${renderMatrixBar("mb-rec", { labelLeft: "SESSION BUFFER / 100 MB SPLIT BUDGET", labelRightId: "mb-rec-lbl", ticks: ["0", "25MB", "50MB", "75MB", "100MB"] })}
      <div class="row">
        <button type="button" data-act="${isRec ? "rec-stop" : "rec-start"}" class="${isRec ? "danger" : "primary"}">${isRec ? "停止錄製並落盤 (STOP & FLUSH)" : "開始 148 欄融合錄製 (含 WPM-PRO)"}</button>
      </div>
      <div class="grid-4">
        <button type="button" data-act="rec-opt:auto_record" aria-pressed="${Boolean(rec.auto_record)}">連線自動錄製: ${rec.auto_record ? "開" : "關"}</button>
        <button type="button" data-act="rec-opt:record_sim" aria-pressed="${Boolean(rec.record_sim)}">錄製 Demo 模擬: ${rec.record_sim ? "開" : "關"}</button>
        <button type="button" data-act="rec-opt:slim_log_only" aria-pressed="${Boolean(rec.slim_log_only)}">精簡 LOG 模式: ${rec.slim_log_only ? "開" : "關"}</button>
        <button type="button" data-act="rec-opt:split_100mb" aria-pressed="${Boolean(rec.split_100mb)}">100 MB 自動切檔: ${rec.split_100mb ? "開" : "關"}</button>
      </div>
      <div class="row">
        <button type="button" data-act="rec-mark:M1 標稱" ${isRec ? "" : "disabled"}>+M1 標稱</button>
        <button type="button" data-act="rec-mark:M2 階躍" ${isRec ? "" : "disabled"}>+M2 階躍</button>
        <button type="button" data-act="rec-mark:M3 打滑" ${isRec ? "" : "disabled"}>+M3 打滑</button>
        <input type="text" id="rec-custom-mark" placeholder="自訂打點標籤...">
        <button type="button" data-act="rec-mark-custom" ${isRec ? "" : "disabled"}>寫入打點</button>
      </div>
      <small>儲存目錄: <code>${esc(rec.recordings_dir || "pc_console/recordings")}</code></small>
      ${quickRenameHtml}
      <div class="stack" id="rec-sessions">${sessionsHtml}</div>
    `;

    return bandHtml(6, "無線串口中心、外部橋接與 148 欄融合錄製", "0x05/0x85 CLI // TCP :2323 // PTY // VOFA+ // 148-CSV", "", st, SVG_ICONS.dotArray(3, 12))
      + `<div class="panels">
        ${panel(1, "0x05 / 0x85 無線雙向串口終端與 FDCAN 總線監視", "0x05 TX / 0x85 RX // TCP :2323", cliPanel, false, { dotTitle: "CLI 0X05" })}
        ${panel(2, "外部工具橋接中心 (VOFA+ / PTY / TCP / PlotJuggler)", "BRIDGE", bridgesPanel, false, { dotTitle: "BRIDGES" })}
        ${panel(3, "148 欄本機磁碟無上限融合錄製 (含 WPM-PRO)", "UNLIMITED CSV // O(1) RAM", recPanel, true, { dotTitle: "REC 148", ghost: "REC", oledAccent: true, spotTitle: true })}
      </div>`;
  }

  function renderHajimiTab(st) {
    const board = st.hajimiBoard || "dm_mc02";
    const boards = [
      { id: "dm_mc02", label: "DM-MC02 (CMSIS-DAP)" },
      { id: "robomaster_board_c", label: "RM Board C (ST-Link)" },
      { id: "robomaster_board_a", label: "RM Board A (ST-Link)" },
    ];
    const url = `https://captainkaz.github.io/hajimi/?board=${encodeURIComponent(board)}${st.hajimiReloadSeq ? `&r=${st.hajimiReloadSeq}` : ""}`;
    const controlsPanel = `
      <div class="row wrap">
        ${boards.map((b) => `<button type="button" data-act="hajimi-board:${b.id}" aria-pressed="${board === b.id}">${esc(b.label)}</button>`).join("")}
      </div>
      <div class="row wrap" style="margin-top:8px">
        <button type="button" data-act="hajimi-load" class="primary">${st.hajimiLoaded ? "已載入工作台" : "載入 HAJIMI Web IDE"}</button>
        <button type="button" data-act="hajimi-reload" ${st.hajimiLoaded ? "" : "disabled"}>重新載入</button>
        <button type="button" data-act="hajimi-unload" ${st.hajimiLoaded ? "" : "disabled"}>卸載釋放</button>
        <button type="button" data-act="hajimi-open">新分頁開啟 (推薦)</button>
      </div>
      <p class="dim" style="margin-top:8px">
        目標網址: <code>${esc(url)}</code>。使用 WebUSB (ST-Link) / WebHID (CMSIS-DAP) 燒錄與 Web GDB 除錯時，建議桌面版 Chrome / Edge 並確保在 <code>http://localhost</code> 或 HTTPS 下開啟。
        使用探針連接 MC02 前，請先確認底盤已失能，避免與本控制台搶佔同一除錯埠。
      </p>
    `;
    const framePanel = st.hajimiLoaded
      ? `<div class="hajimi-frame-wrap">
          <iframe
            id="hajimi-iframe"
            class="hajimi-frame"
            src="${esc(url)}"
            title="HAJIMI Web IDE (${esc(board)})"
            allow="usb; hid; serial; clipboard-read; clipboard-write; fullscreen"
            allowfullscreen
          ></iframe>
        </div>`
      : `<div class="hajimi-placeholder">
          <strong>HAJIMI Web IDE (Mambo) 尚未載入</strong>
          <p class="dim">為避免離線環境或賽場網路下出現空白畫面，此頁面採按需載入。點擊上方「載入 HAJIMI Web IDE」即可於本頁嵌入，或點擊「新分頁開啟」以取得完整 WebUSB / WebHID 授權體驗。</p>
          <div class="hajimi-feature-grid">
            <div><strong>Web GDB 17.2 + SVD</strong><small>硬體斷點、暫存器位域、Hex Memory 與 Live Watch</small></div>
            <div><strong>Perfetto v60 / SystemView</strong><small>中斷與任務調度時序、棧水位分析</small></div>
            <div><strong>ARES Plotter</strong><small>多通道 RTT / SWD / 串口波形與 FFT 頻譜</small></div>
            <div><strong>Build Analyzer</strong><small>Flash / SRAM Treemap、Pinout &amp; DTS 檢查</small></div>
          </div>
        </div>`;
    return bandHtml(7, "HAJIMI Web IDE (Mambo)", "WASM LLVM // WEB GDB // PERFETTO // ARES PLOTTER", `<span class="badge outline">Apache-2.0</span>`, st, SVG_ICONS.orbitTarget())
      + `<div class="panels">
        ${panel(1, "目標板卡與嵌入控制", "DM_MC02 // WEBUSB & WEBHID", controlsPanel, true, { dotTitle: "DEBUG", spotTitle: true })}
        ${panel(2, "瀏覽器端除錯與分析工作台", st.hajimiLoaded ? "IFRAME LIVE" : "STANDBY", framePanel, true, { dotTitle: "HAJIMI IDE" })}
      </div>`;
  }

  const HIP_LABELS = ["LF 左前 (ID5)", "LR 左後 (ID3)", "RF 右前 (ID4)", "RR 右後 (ID2)"];
  function evalClearHipLock(tlm, ext, isStale, hipIdx) {
    if (!tlm || isStale) {
      return { locked: true, reason: "無新鮮遙測（未連線或 >500 ms 逾時），無法確認目標髖離線，安全鎖定 0x15" };
    }
    if (tlm.is_armed || tlm.is_hw_enabled || tlm.is_ds5_deadman) {
      return { locked: true, reason: "底盤處於解鎖 / 使能 / L1 按下狀態，請先急停鎖定後再執行" };
    }
    const idx = Number(hipIdx);
    const targets = idx === 255 ? [0, 1, 2, 3] : (idx >= 0 && idx <= 3 ? [idx] : []);
    if (!targets.length) {
      return { locked: true, reason: "無效的髖關節目標索引（僅允許 0..3 或 0xFF）" };
    }
    const mask = Number(tlm.motor_online_mask || 0);
    const healthy = [];
    for (const i of targets) {
      const online = (mask & (1 << i)) !== 0;
      const hasFault = Boolean(ext && Array.isArray(ext.hip_fault_state) && ext.hip_fault_state[i] !== 0);
      if (online && !hasFault) healthy.push(HIP_LABELS[i]);
    }
    if (healthy.length) {
      return {
        locked: true,
        reason: `目標髖在線且健康（${healthy.join("、")}），已鎖定 0x15（防 online MIT 0xFB 中斷小米 1.5 Hz 心跳）`,
      };
    }
    return { locked: false, reason: "目標髖已確認離線或回報故障，允許執行 0x15 清故障" };
  }

  const PRECROUCH_UNSUPPORTED_FALLBACK_MSG = "固件默认随档位自动启用（P0/P2–P5 开启，P1 关闭）";
  const WHEEL_TUNE_UNSUPPORTED_FALLBACK_MSG = "固件使用内置轮控参数（暂未启用 0x1B 在线调参）";
  const ONE_ROTOR_TURN_RAD = (2 * Math.PI) / 9;
  const ONE_ROTOR_TURN_MRAD = ONE_ROTOR_TURN_RAD * 1000;
  const HIP_SIGNS = [-1, -1, 1, 1];
  const HIP_MIRROR_INDEX = [2, 3, 0, 1];
  const HIP_CODES = ["LF", "LR", "RF", "RR"];
  const HIP_ZERO_CUSTOM_LIMIT_MRAD = 12500;
  const HIP_WRAP_SAFETY_CONFIRM_MSG = "仅在未动车/物理姿态与对侧对称时使用";
  const HISTORICAL_FAULT5_CLEARED_MSG = "上次锁存故障: 超限 (已修正，可直接进遥控)";
  const HISTORICAL_FAULT7_CLEARED_MSG = "上次锁存故障: 起身超时 (已就绪，可直接进遥控)";
  const HISTORICAL_FAULT13_CLEARED_MSG = "上次锁存故障: 启动反馈缺失 (已就绪，可直接进遥控)";
  const TELEOP_DEFAULTS = { max_vx: 0.70, max_wz: 1.20, max_dz: 0.05 };
  const TELEOP_HARD_CAPS = { max_vx: 1.20, max_wz: 2.50, max_dz: 0.05 };
  const TELEOP_STATIONARY_GYRO_MAX_RAD_S = 0.40;
  const TELEOP_DS5_WARNING_MSG = "请打开 DS5 手柄";
  const TELEOP_BANNER_STANDBY_MSG = "遥控待命已就绪 (无限时长) · 轻点一下 DS5 L1 起身并锁定使能 · 再点 L1 或按 ○ 0ms 急停";
  const TELEOP_BANNER_ACTIVE_MSG = "遥控行驶中 · 左摇杆前后 / 右摇杆转向 / L2·R2 主动升降 (±5cm) · 再点 L1 或 ○ 急停";
  const DS5_LOW_BATTERY_RAW_THRESHOLD = 38;
  const DS5_BT_DROPPED_BANNER = "DS5 手柄蓝牙断连！底盘执行 0.8s 受控刹停后停机，请检查手柄电量与连接";
  const DS5_BT_DROPPED_MARKER = "DS5_BT_DROPPED";

  function isDs5LowBattery(ds5Online, batteryRaw) {
    const raw = Math.floor(Number(batteryRaw || 0));
    return Boolean(ds5Online) && raw >= 1 && raw <= DS5_LOW_BATTERY_RAW_THRESHOLD;
  }

  function ds5BatteryPct(batteryRaw) {
    const raw = Math.floor(Number(batteryRaw || 0));
    if (raw <= 0) return 0;
    return Math.round((Math.min(255, raw) * 100) / 255);
  }

  function formatDs5BatteryLabel(batteryRaw) {
    const raw = Math.floor(Number(batteryRaw || 0));
    if (raw <= 0) return "--";
    if (raw === 1) return "<10% (raw=1)";
    return `${Math.round((Math.min(255, raw) * 100) / 255)}% (raw=${raw})`;
  }

  function formatDs5LowBatteryMessage(batteryRaw) {
    return `DS5 手柄电量极低 (${formatDs5BatteryLabel(batteryRaw)})！请立即充电，避免行驶中蓝牙断连`;
  }

  function formatDs5LowBatteryArmHint(batteryRaw) {
    return `警告：DS5 手柄电量极低 (${formatDs5BatteryLabel(batteryRaw)})，建议充电后再进入遥控，避免行驶中蓝牙断连`;
  }

  function clampTeleopLimits(vx, wz, dz) {
    const pick = (v, def, cap) => {
      const n = (v === null || v === undefined || v === "") ? def : Number(v);
      const safe = Number.isFinite(n) ? n : def;
      return Math.round(Math.max(0, Math.min(cap, safe)) * 10000) / 10000;
    };
    return {
      max_vx: pick(vx, TELEOP_DEFAULTS.max_vx, TELEOP_HARD_CAPS.max_vx),
      max_wz: pick(wz, TELEOP_DEFAULTS.max_wz, TELEOP_HARD_CAPS.max_wz),
      max_dz: pick(dz, TELEOP_DEFAULTS.max_dz, TELEOP_HARD_CAPS.max_dz),
    };
  }

  function historicalFaultClearedMessage(rlFault) {
    if (Number(rlFault) === 5) return HISTORICAL_FAULT5_CLEARED_MSG;
    if (Number(rlFault) === 7) return HISTORICAL_FAULT7_CLEARED_MSG;
    if (Number(rlFault) === 13) return HISTORICAL_FAULT13_CLEARED_MSG;
    return "";
  }

  function hipWrapDeltaOffsetMrad(hipIdx, removeTurnsM) {
    if (!Number.isInteger(hipIdx) || hipIdx < 0 || hipIdx > 3 || !Number.isInteger(removeTurnsM)) {
      throw new Error(`Invalid hip wrap args: hipIdx=${hipIdx}, removeTurnsM=${removeTurnsM}`);
    }
    return Math.round(HIP_SIGNS[hipIdx] * removeTurnsM * ONE_ROTOR_TURN_MRAD);
  }

  function fmtSigned(v, d = 3) {
    const n = Number(v || 0);
    return `${n >= 0 ? "+" : ""}${n.toFixed(d)}`;
  }

  function detectHipWrap(tlm, opts = {}) {
    const connected = opts.connected !== undefined ? Boolean(opts.connected) : true;
    const fresh = opts.fresh !== undefined ? Boolean(opts.fresh) : true;
    const knownOffsets = Array.isArray(opts.knownOffsetsMrad) ? opts.knownOffsetsMrad : null;
    if (!connected || !fresh || !tlm) return { detected: false, reason: "not_connected_or_stale", adjustments: [] };
    if (tlm.is_armed || tlm.is_hw_enabled || tlm.is_ds5_deadman || Number(tlm.rl_mode || 0) !== 0) {
      return { detected: false, reason: "not_disarmed", adjustments: [] };
    }
    const mask = Number(tlm.motor_online_mask || 0);
    if ((mask & 0x3F) !== 0x3F || !tlm.are_hips_online || !tlm.are_wheels_online) {
      return { detected: false, reason: "motors_offline", adjustments: [] };
    }
    if (!Array.isArray(tlm.q_hip_rad) || tlm.q_hip_rad.length !== 4
      || !Array.isArray(tlm.p_hip_raw_rad) || tlm.p_hip_raw_rad.length !== 4
      || !Array.isArray(tlm.gyro_rad_s) || tlm.gyro_rad_s.length !== 3) {
      return { detected: false, reason: "missing_fields", adjustments: [] };
    }
    const q = tlm.q_hip_rad.map(Number);
    const pRaw = tlm.p_hip_raw_rad.map(Number);
    const gyro = tlm.gyro_rad_s.map(Number);
    if (![...q, ...pRaw, ...gyro].every(Number.isFinite)) {
      return { detected: false, reason: "non_finite", adjustments: [] };
    }
    const gyroNorm = Math.hypot(gyro[0], gyro[1], gyro[2]);
    if (gyroNorm >= 0.15) return { detected: false, reason: "not_stationary", adjustments: [] };

    const offending = new Set();
    for (let k = 0; k < 4; k++) {
      if (Math.abs(q[k]) >= 1.30) offending.add(k);
    }
    const diffL = q[0] - q[1];
    const diffR = q[2] - q[3];
    if (diffL <= -1.28 || diffL >= 1.06) { offending.add(0); offending.add(1); }
    if (diffR <= -1.28 || diffR >= 1.06) { offending.add(2); offending.add(3); }
    if (Math.abs(q[0] - q[2]) > 0.50) { offending.add(0); offending.add(2); }
    if (Math.abs(q[1] - q[3]) > 0.50) { offending.add(1); offending.add(3); }
    if (!offending.size) return { detected: false, reason: "no_trigger", adjustments: [] };

    const hasKnown = knownOffsets && knownOffsets.length === 4 && knownOffsets.every((v) => Number.isFinite(Number(v)));
    const baseOffsets = [0, 1, 2, 3].map((k) => (
      hasKnown ? Math.round(Number(knownOffsets[k])) : Math.round((pRaw[k] - HIP_SIGNS[k] * q[k]) * 1000)
    ));

    function evalCandidate(moves) {
      const qNew = q.slice();
      const details = [];
      let totalAbsM = 0;
      for (const [k, m] of moves) {
        const qAfter = q[k] - m * ONE_ROTOR_TURN_RAD;
        qNew[k] = qAfter;
        const deltaMrad = hipWrapDeltaOffsetMrad(k, m);
        const estOff = baseOffsets[k] + deltaMrad;
        if (estOff < -HIP_ZERO_CUSTOM_LIMIT_MRAD || estOff > HIP_ZERO_CUSTOM_LIMIT_MRAD) return null;
        totalAbsM += Math.abs(m);
        details.push([k, m, qAfter, deltaMrad, estOff]);
      }
      if (qNew.some((v) => Math.abs(v) >= 1.25)) return null;
      const diffLNew = qNew[0] - qNew[1];
      const diffRNew = qNew[2] - qNew[3];
      if (!(diffLNew > -1.24 && diffLNew < 1.02 && diffRNew > -1.24 && diffRNew < 1.02)) return null;
      const adjs = [];
      let maxRes = 0;
      let sumRes = 0;
      for (const [k, m, qAfter, deltaMrad, estOff] of details) {
        const res = Math.abs(qNew[k] - qNew[HIP_MIRROR_INDEX[k]]);
        if (res > 0.25) return null;
        if (res > maxRes) maxRes = res;
        sumRes += res;
        adjs.push({
          hip_idx: k,
          hip_code: HIP_CODES[k],
          remove_turns_m: m,
          delta_q_turns: -m,
          q_before: Number(q[k].toFixed(4)),
          q_after: Number(qAfter.toFixed(4)),
          delta_offset_mrad: deltaMrad,
          estimated_offset_mrad: estOff,
          mirror_residual_rad: Number(res.toFixed(4)),
        });
      }
      return {
        rank: [totalAbsM, maxRes, sumRes],
        adjs,
        qNew: qNew.map((v) => Number(v.toFixed(4))),
        pairDiffAfter: [Number(diffLNew.toFixed(4)), Number(diffRNew.toFixed(4))],
      };
    }

    function better(a, b) {
      if (!b) return true;
      for (let i = 0; i < 3; i++) {
        if (a.rank[i] !== b.rank[i]) return a.rank[i] < b.rank[i];
      }
      return false;
    }

    const turnsOrder = [-1, 1, -2, 2];
    let best = null;
    let bestPass = 0;
    const sortedOff = Array.from(offending).sort((a, b) => a - b);
    for (const k of sortedOff) {
      if (Math.abs(q[HIP_MIRROR_INDEX[k]]) >= 1.30) continue;
      for (const m of turnsOrder) {
        const cand = evalCandidate([[k, m]]);
        if (cand && better(cand, best)) { best = cand; bestPass = 1; }
      }
    }
    if (!best) {
      for (const kf of [0, 2]) {
        if (!offending.has(kf) || Math.abs(q[HIP_MIRROR_INDEX[kf]]) >= 1.30) continue;
        for (const kr of [1, 3]) {
          if (!offending.has(kr) || Math.abs(q[HIP_MIRROR_INDEX[kr]]) >= 1.30) continue;
          for (const m1 of turnsOrder) {
            for (const m2 of turnsOrder) {
              const cand = evalCandidate([[kf, m1], [kr, m2]]);
              if (cand && better(cand, best)) { best = cand; bestPass = 2; }
            }
          }
        }
      }
    }
    if (!best) return { detected: false, reason: "no_valid_wrap_candidate", adjustments: [] };

    const parts = best.adjs.map((a) => `${a.hip_code} ${fmtSigned(a.q_before, 3)} -> ${fmtSigned(a.q_after, 3)} rad (${a.delta_q_turns >= 0 ? "+" : ""}${a.delta_q_turns} 圈)`);
    const summary = best.adjs.length === 1
      ? `检测到上电单髋跳圈（未动车 9:1 编码器 ±40° 边界跳变）: ${parts[0]}`
      : `检测到上电双髋跳圈（未动车 9:1 编码器 ±40° 边界跳变）: ${parts.join(", ")}`;
    return {
      detected: true,
      reason: "wrap_detected",
      pass_num: bestPass,
      adjustments: best.adjs,
      q_after_rad: best.qNew,
      pair_diff_after_rad: best.pairDiffAfter,
      summary,
      confirm_prompt: HIP_WRAP_SAFETY_CONFIRM_MSG,
    };
  }

  function renderWrapAlertHtml(st, idPrefix) {
    const wrap = st && st.lastDetectedWrap && st.lastDetectedWrap.detected ? st.lastDetectedWrap : null;
    const pending = Boolean(st && st.pendingWrapRecover);
    const echo = st && st.lastWrapEcho ? String(st.lastWrapEcho) : "";
    return `<div id="wrap-card-${esc(idPrefix)}" class="well wrap-card stack" style="gap:6px;margin-bottom:10px" ${wrap ? "" : "hidden"}>
      <div class="between" style="flex-wrap:wrap;gap:6px">
        <strong id="wrap-summary-${esc(idPrefix)}" class="warnText">${wrap ? esc(wrap.summary) : ""}</strong>
        <button type="button" id="wrap-btn-${esc(idPrefix)}" data-act="hip-wrap-recover" class="${pending ? "danger" : "caution-btn"}" style="flex:0 0 auto">${pending ? "再次點擊確認執行 0x02→0x07" : "一鍵恢復 (0x02→0x07)"}</button>
      </div>
      <div class="between" style="flex-wrap:wrap;gap:6px">
        <small>${esc(HIP_WRAP_SAFETY_CONFIRM_MSG)}（僅寫入目標髖零點至 Sector 7 Flash，零上力）</small>
        <small id="wrap-echo-${esc(idPrefix)}" class="mono">${esc(echo)}</small>
      </div>
    </div>`;
  }

  function isHistoricalFaultNonBlocking(tlm, stage0Res) {
    if (!tlm || !stage0Res || !stage0Res.ready) return false;
    const f = Number(tlm.rl_fault || 0);
    if (f !== 5 && f !== 7 && f !== 13) return false;
    if (!Array.isArray(tlm.gyro_rad_s) || tlm.gyro_rad_s.length !== 3) return false;
    const g = tlm.gyro_rad_s.map(Number);
    if (!g.every(Number.isFinite)) return false;
    const gyroNorm = Math.hypot(g[0], g[1], g[2]);
    return (
      !tlm.is_armed
      && !tlm.is_hw_enabled
      && !tlm.is_ds5_deadman
      && Number(tlm.rl_mode || 0) === 0
      && (Number(tlm.motor_online_mask || 0) & 0x3F) === 0x3F
      && Boolean(tlm.are_hips_online)
      && Boolean(tlm.are_wheels_online)
      && Boolean(tlm.is_imu_online)
      && gyroNorm <= TELEOP_STATIONARY_GYRO_MAX_RAD_S
    );
  }

  function isHistoricalFault5NonBlocking(tlm, stage0Res) {
    return Boolean(tlm && Number(tlm.rl_fault || 0) === 5 && isHistoricalFaultNonBlocking(tlm, stage0Res));
  }

  function applyFaultPolicyJs(result, tlm) {
    result.historicalFaultCleared = false;
    result.historicalFaultCode = 0;
    result.historicalFault5Cleared = false;
    result.historicalFault7Cleared = false;
    result.historicalFault13Cleared = false;
    result.faultBlocked = false;
    result.faultNotice = "";
    if (!tlm || (Number(tlm.rl_fault || 0) === 0 && Number(tlm.rl_mode || 0) !== 3)) {
      return result;
    }
    if (isHistoricalFaultNonBlocking(tlm, result)) {
      const fCode = Number(tlm.rl_fault || 0);
      result.historicalFaultCleared = true;
      result.historicalFaultCode = fCode;
      result.historicalFault5Cleared = fCode === 5;
      result.historicalFault7Cleared = fCode === 7;
      result.historicalFault13Cleared = fCode === 13;
      result.faultNotice = historicalFaultClearedMessage(fCode);
      return result;
    }
    const axes = Array.isArray(result.violatingAxes) ? result.violatingAxes.slice() : [];
    const viols = Array.isArray(result.violations) ? result.violations.slice() : [];
    const fCode = Number(tlm.rl_fault || 0);
    const gOk = Array.isArray(tlm.gyro_rad_s) && tlm.gyro_rad_s.length === 3 && tlm.gyro_rad_s.map(Number).every(Number.isFinite);
    const gNorm = gOk ? Math.hypot(...tlm.gyro_rad_s.map(Number)) : Infinity;
    let msg = "";
    if (Number(tlm.rl_mode || 0) === 3) {
      msg = `rl_mode=3 故障鎖態 (${tlm.rl_fault_name || `fault=${fCode}`})`;
      if (!axes.includes("fault")) axes.push("fault");
      viols.push(msg);
    } else if (fCode !== 5 && fCode !== 7 && fCode !== 13 && fCode !== 0) {
      msg = `鎖存故障 ${tlm.rl_fault_name || `fault=${fCode}`} 不可自動放行`;
      if (!axes.includes("fault")) axes.push("fault");
      viols.push(msg);
    } else if ((Number(tlm.motor_online_mask || 0) & 0x3F) !== 0x3F
      || !tlm.are_hips_online || !tlm.are_wheels_online || !tlm.is_imu_online) {
      msg = `電機/IMU 未全部在線 (mask=0x${(Number(tlm.motor_online_mask || 0) & 0x3F).toString(16).toUpperCase().padStart(2, "0")})`;
      if (!axes.includes("nodes")) axes.push("nodes");
      viols.push(msg);
    } else if (!gOk || gNorm > TELEOP_STATIONARY_GYRO_MAX_RAD_S) {
      msg = `陀螺儀未靜止 (||gyro||=${Number.isFinite(gNorm) ? gNorm.toFixed(3) : "--"} > 0.40 rad/s)`;
      if (!axes.includes("gyro")) axes.push("gyro");
      viols.push(msg);
    } else {
      msg = `上次鎖存故障: ${fCode === 13 ? "启动反馈缺失" : (fCode === 7 ? "起身超时" : "超限")} (當前姿態尚未恢復綠燈)`;
    }
    result.state = "blocked";
    result.stateNum = 3;
    result.ready = false;
    result.badgeCls = "fail";
    result.label = "超限拦截";
    result.faultBlocked = true;
    result.faultNotice = msg;
    result.violatingAxes = axes;
    result.violations = viols;
    return result;
  }

  function evaluateTeleopReadiness(tlm, opts = {}) {
    const connected = opts.connected !== undefined ? Boolean(opts.connected) : true;
    const fresh = opts.fresh !== undefined ? Boolean(opts.fresh) : true;
    const stage0Active = opts.stage0Active !== undefined ? Boolean(opts.stage0Active) : true;
    const profileIdx = opts.profileIdx !== undefined ? Number(opts.profileIdx) : 4;
    const liveProfile = opts.liveProfile || null;
    const knownOffsetsMrad = opts.knownOffsetsMrad || null;
    const stage0 = classifyStage0Readiness(connected && fresh ? tlm : null, stage0Active, profileIdx, liveProfile);
    const armed = Boolean(tlm && tlm.is_armed);
    const hwEnabled = Boolean(tlm && tlm.is_hw_enabled);
    const ds5Online = Boolean(tlm && tlm.is_ds5_online);
    const ds5Warning = Boolean(tlm && !tlm.is_ds5_online);
    const ds5BatRaw = Math.max(0, Math.min(255, Math.floor(Number(
      opts.ds5BatteryRaw !== undefined && opts.ds5BatteryRaw !== null
        ? opts.ds5BatteryRaw
        : (tlm ? tlm.ds5_battery || 0 : 0)
    ))));
    const ds5LowBattery = isDs5LowBattery(ds5Online, ds5BatRaw);
    const bannerText = armed ? (hwEnabled ? TELEOP_BANNER_ACTIVE_MSG : TELEOP_BANNER_STANDBY_MSG) : "";
    let gyroNorm = null;
    let gyroOk = false;
    if (tlm && Array.isArray(tlm.gyro_rad_s) && tlm.gyro_rad_s.length === 3) {
      const g = tlm.gyro_rad_s.map(Number);
      if (g.every(Number.isFinite)) {
        gyroNorm = Math.round(Math.hypot(g[0], g[1], g[2]) * 10000) / 10000;
        gyroOk = gyroNorm <= TELEOP_STATIONARY_GYRO_MAX_RAD_S;
      }
    }
    const wrap = detectHipWrap(tlm, { connected, fresh, knownOffsetsMrad });
    const blockers = [];
    if (!connected || !fresh || !tlm) {
      blockers.push("無新鮮 0x82 遙測（未連線或 >500 ms 逾時）");
    } else {
      if (tlm.is_armed || tlm.is_hw_enabled || tlm.is_ds5_deadman || Number(tlm.rl_mode || 0) !== 0) {
        blockers.push(Number(tlm.rl_mode || 0) === 3 ? `rl_mode=3 故障鎖態 (${tlm.rl_fault_name || tlm.rl_fault})` : `非失能待命態 (armed=${tlm.is_armed ? 1 : 0}, hw=${tlm.is_hw_enabled ? 1 : 0}, mode=${tlm.rl_mode || 0})`);
      }
      if ((Number(tlm.motor_online_mask || 0) & 0x3F) !== 0x3F || !tlm.are_hips_online || !tlm.are_wheels_online || !tlm.is_imu_online) {
        blockers.push(`傳感器/電機未全在線 (mask=0x${(Number(tlm.motor_online_mask || 0) & 0x3F).toString(16).toUpperCase().padStart(2, "0")})`);
      }
      if (!gyroOk) {
        blockers.push(gyroNorm === null ? "陀螺儀讀數異常" : `陀螺儀未靜止 (||gyro||=${gyroNorm.toFixed(3)} > 0.40 rad/s)`);
      }
      if (!stage0.ready) {
        if (stage0.faultNotice && !blockers.includes(stage0.faultNotice)) blockers.push(stage0.faultNotice);
        (stage0.violations || []).forEach((v) => { if (!blockers.includes(v)) blockers.push(v); });
        if (!stage0.faultNotice && !(stage0.violations || []).length) blockers.push("當前姿態未滿足起立就緒條件");
      }
      if (wrap.detected) blockers.push(wrap.summary || "檢測到 9:1 上電單髖跳圈，請先執行 0x02→0x07 修正");
    }
    return {
      ready: blockers.length === 0,
      armed,
      hw_enabled: hwEnabled,
      ds5_online: ds5Online,
      ds5_warning: ds5Warning,
      ds5_warning_message: ds5Warning ? TELEOP_DS5_WARNING_MSG : "",
      ds5_low_battery: ds5LowBattery,
      ds5_battery_raw: ds5BatRaw,
      ds5_battery_pct: ds5BatteryPct(ds5BatRaw),
      ds5_battery_label: formatDs5BatteryLabel(ds5BatRaw),
      ds5_low_battery_message: ds5LowBattery ? formatDs5LowBatteryMessage(ds5BatRaw) : "",
      ds5_low_battery_arm_hint: ds5LowBattery ? formatDs5LowBatteryArmHint(ds5BatRaw) : "",
      gyro_norm_rad_s: gyroNorm,
      wrap_detected: Boolean(wrap.detected),
      stage0,
      historical_fault_cleared: Boolean(stage0.historicalFaultCleared),
      historical_fault_code: Number(stage0.historicalFaultCode || 0),
      fault_notice: String(stage0.faultNotice || ""),
      blockers,
      banner_text: bannerText,
    };
  }

  function resolveActiveProfileIdx(st) {
    if (st && st.lastSafeProfile && Number.isInteger(Number(st.lastSafeProfile.profile_idx))) {
      const idx = Number(st.lastSafeProfile.profile_idx);
      if (idx === -1) return -1;
      if (idx >= 0 && idx <= 5) return idx;
    }
    const dumpProf = String(st?.rlDump?.profile || "");
    if (/^p[0-5]$/.test(dumpProf)) return Number(dumpProf.slice(1));
    const uiIdx = Number(st?.uiProfileIdx ?? 4);
    if (uiIdx === -1) return -1;
    return Number.isInteger(uiIdx) && uiIdx >= 0 && uiIdx <= 5 ? uiIdx : 4;
  }

  function formatTimedLaunchLabel(st, durMs) {
    const pIdx = resolveActiveProfileIdx(st);
    const profiles = (st && Array.isArray(st.groundProfiles)) ? st.groundProfiles : [];
    const secTxt = (Number(durMs || 8000) / 1000).toFixed(Number(durMs || 8000) % 1000 === 0 ? 0 : 1);
    if (pIdx >= 0 && pIdx < profiles.length) {
      const rawLbl = String(profiles[pIdx].label || `P${pIdx}`);
      const shortLbl = rawLbl.replace(/\s*\([^)]*\)\s*$/, "").trim();
      return `啟動 ${shortLbl} [0x0D · ${secTxt}s]`;
    }
    return `啟動自訂檔位 [0x0D · ${secTxt}s]`;
  }

  function resolveStage0Active(st, profileIdx) {
    const pc = st && st.lastPrecrouch;
    if (pc && pc.supported === true && typeof pc.enabled === "boolean") {
      return pc.enabled;
    }
    return Number(profileIdx) !== 1;
  }

  function classifyStage0Readiness(tlm, stage0Active = true, profileIdx = 4, liveProfile = null) {
    const active = Boolean(stage0Active);
    let source = "fallback";
    let liveStartTilt = null;
    if (liveProfile && Number(liveProfile.start_tilt_deg) > 0) {
      liveStartTilt = Number(liveProfile.start_tilt_deg);
      source = "live_0x18";
    }
    const maxTiltDeg = active
      ? (liveStartTilt != null ? Math.max(35.0, liveStartTilt) : 35.0)
      : (liveStartTilt != null ? liveStartTilt : 15.0);
    const minUpZ = active
      ? Math.min(0.819, Math.round(Math.cos((maxTiltDeg * Math.PI) / 180) * 10000) / 10000)
      : (liveStartTilt != null ? Math.round(Math.cos((maxTiltDeg * Math.PI) / 180) * 10000) / 10000 : 0.966);
    const limits = {
      q_limit_rad: active ? 1.30 : 0.80,
      pair_diff_min_rad: active ? -1.28 : -1.16,
      pair_diff_max_rad: 1.06,
      min_up_z: minUpZ,
      max_tilt_deg: maxTiltDeg,
      source,
    };
    const qs = tlm && Array.isArray(tlm.q_hip_rad) && tlm.q_hip_rad.length === 4 ? tlm.q_hip_rad.map(Number) : null;
    const upZ = tlm && Array.isArray(tlm.up_in_body) && tlm.up_in_body.length >= 3 ? Number(tlm.up_in_body[2]) : NaN;
    if (!qs || !qs.every(Number.isFinite) || !Number.isFinite(upZ)) {
      return {
        state: "waiting",
        stateNum: 0,
        ready: false,
        label: "等待實車遙測",
        badgeCls: "outline",
        stage0Active: active,
        profileIdx: Number(profileIdx),
        limits,
        metrics: null,
        violatingAxes: [],
        violations: [],
        historicalFaultCleared: false,
        historicalFaultCode: 0,
        historicalFault5Cleared: false,
        historicalFault7Cleared: false,
        historicalFault13Cleared: false,
        faultBlocked: false,
        faultNotice: "",
      };
    }
    const [q0, q1, q2, q3] = qs;
    const maxQ = Math.max(Math.abs(q0), Math.abs(q1), Math.abs(q2), Math.abs(q3));
    const diffL = q0 - q1;
    const diffR = q2 - q3;
    const foldL = 0.325 - diffL / 2;
    const foldR = 0.325 - diffR / 2;
    const swingL = (q0 + q1) / 2 - 0.100;
    const swingR = (q2 + q3) / 2 - 0.100;
    const asym = Math.max(Math.abs(q0 - q2), Math.abs(q1 - q3));
    const clampedZ = Math.max(-1, Math.min(1, upZ));
    const tiltDeg = Math.acos(clampedZ) * (180 / Math.PI);
    const metrics = {
      max_q: maxQ,
      diff_l: diffL,
      diff_r: diffR,
      fold_l: foldL,
      fold_r: foldR,
      swing_l: swingL,
      swing_r: swingR,
      asym,
      up_z: upZ,
      tilt_deg: tiltDeg,
    };

    const crouchOk = (
      foldL >= 0.45 && foldL <= 0.84
      && foldR >= 0.45 && foldR <= 0.84
      && swingL >= -0.12 && swingL <= 0.05
      && swingR >= -0.12 && swingR <= 0.05
      && asym <= 0.08
      && maxQ < 0.80
      && diffL > -1.16 && diffL < 1.06
      && diffR > -1.16 && diffR < 1.06
      && upZ >= 0.966
    );
    if (crouchOk) {
      return applyFaultPolicyJs({
        state: "crouch_direct",
        stateNum: 1,
        ready: true,
        label: "已满足蹲姿（将跳过 Stage-0 直起）",
        badgeCls: "",
        stage0Active: active,
        profileIdx: Number(profileIdx),
        limits,
        metrics,
        violatingAxes: [],
        violations: [],
      }, tlm);
    }
    if (
      active
      && maxQ < 1.30
      && diffL > -1.28 && diffL < 1.06
      && diffR > -1.28 && diffR < 1.06
      && upZ >= limits.min_up_z
    ) {
      return applyFaultPolicyJs({
        state: "stage0_ready",
        stateNum: 2,
        ready: true,
        label: "平地自动进蹲姿就绪（Stage-0 -> RL）",
        badgeCls: "warn",
        stage0Active: true,
        profileIdx: Number(profileIdx),
        limits,
        metrics,
        violatingAxes: [],
        violations: [],
      }, tlm);
    }

    const violatingAxes = [];
    const violations = [];
    if (maxQ >= limits.q_limit_rad) {
      violatingAxes.push("q");
      violations.push(`|q|=${maxQ.toFixed(3)} >= ${limits.q_limit_rad.toFixed(2)} rad`);
    }
    if (diffL <= limits.pair_diff_min_rad || diffL >= limits.pair_diff_max_rad) {
      violatingAxes.push("diff_l");
      violations.push(`L pair_diff=${diffL >= 0 ? "+" : ""}${diffL.toFixed(3)} ∉ (${limits.pair_diff_min_rad.toFixed(2)}, +${limits.pair_diff_max_rad.toFixed(2)}) rad`);
    }
    if (diffR <= limits.pair_diff_min_rad || diffR >= limits.pair_diff_max_rad) {
      violatingAxes.push("diff_r");
      violations.push(`R pair_diff=${diffR >= 0 ? "+" : ""}${diffR.toFixed(3)} ∉ (${limits.pair_diff_min_rad.toFixed(2)}, +${limits.pair_diff_max_rad.toFixed(2)}) rad`);
    }
    if (upZ < limits.min_up_z) {
      violatingAxes.push("tilt");
      violations.push(`up_z=${upZ.toFixed(3)} < ${limits.min_up_z.toFixed(3)} (tilt ${tiltDeg.toFixed(1)}° > ${limits.max_tilt_deg.toFixed(0)}°)`);
    }
    if (!active && !violatingAxes.length) {
      violatingAxes.push("crouch");
      violations.push(`Stage-0 關閉，未滿足蹲姿窗口 (fold=${foldL.toFixed(2)}/${foldR.toFixed(2)}, swing=${swingL.toFixed(2)}/${swingR.toFixed(2)}, asym=${asym.toFixed(3)})`);
    }
    return applyFaultPolicyJs({
      state: "blocked",
      stateNum: 3,
      ready: false,
      label: "超限拦截",
      badgeCls: "fail",
      stage0Active: active,
      profileIdx: Number(profileIdx),
      limits,
      metrics,
      violatingAxes,
      violations,
    }, tlm);
  }

  const MAX_SESSION_NAME_LEN = 80;
  const WINDOWS_RESERVED_NAMES = new Set([
    "CON", "PRN", "AUX", "NUL",
    "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
    "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
  ]);
  const CONTROL_CHARS_RE = /[\x00-\x1f\x7f-\x9f]/g;
  const FORMAT_CHARS_RE = /[\u200B-\u200F\u202A-\u202E\u2060-\u206F\uFEFF]/g;
  const ILLEGAL_FS_CHARS_RE = /[/\\:*?"<>|]/g;
  const TRAILING_EXT_RE = /\.(?:csv|log)$/i;

  function sanitizeSessionName(raw) {
    if (raw === null || raw === undefined) return "";
    let text = String(raw);
    if (typeof text.normalize === "function") text = text.normalize("NFC");
    text = text.replace(CONTROL_CHARS_RE, "").replace(FORMAT_CHARS_RE, "");
    text = text.trim().replace(TRAILING_EXT_RE, "");
    text = text.replace(ILLEGAL_FS_CHARS_RE, "_");
    text = text.replace(/_+/g, "_").replace(/\s+/g, " ");
    text = text.replace(/^[ .]+|[ .]+$/g, "");
    if (!text.replace(/[\s._]+/g, "")) return "";
    return text;
  }

  function validateSessionName(raw, existingIds, currentId = null) {
    const cleaned = sanitizeSessionName(raw);
    if (!cleaned || cleaned === "." || cleaned === "..") {
      return { ok: false, sanitized: "", error: "會話名稱不可為空或僅含非法字元" };
    }
    if (cleaned.length > MAX_SESSION_NAME_LEN) {
      return { ok: false, sanitized: cleaned, error: `會話名稱過長，最多 ${MAX_SESSION_NAME_LEN} 個字元` };
    }
    if (cleaned.toLowerCase() === "diagnostics") {
      return { ok: false, sanitized: cleaned, error: "不可使用保留名稱 diagnostics" };
    }
    const stemHead = cleaned.split(".", 1)[0].toUpperCase();
    if (WINDOWS_RESERVED_NAMES.has(stemHead)) {
      return { ok: false, sanitized: cleaned, error: `不可使用系統保留名稱: ${stemHead}` };
    }
    const folded = cleaned.toLowerCase();
    const list = Array.isArray(existingIds) ? existingIds : [];
    for (const existing of list) {
      const exStr = String(existing || "");
      if (currentId !== null && exStr === String(currentId)) continue;
      if (exStr.toLowerCase() === folded) {
        return { ok: false, sanitized: cleaned, error: `會話名稱已存在: ${cleaned}` };
      }
    }
    return { ok: true, sanitized: cleaned, error: "" };
  }

  global.MC02Ui = {
    esc,
    fmtBytes,
    fmtClockMs,
    dotTextSvg,
    SVG_ICONS,
    computeOrbitStatus,
    renderMatrixBar,
    updateMatrixBar,
    evalClearHipLock,
    resolveActiveProfileIdx,
    formatTimedLaunchLabel,
    resolveStage0Active,
    classifyStage0Readiness,
    MAX_SESSION_NAME_LEN,
    sanitizeSessionName,
    validateSessionName,
    ONE_ROTOR_TURN_RAD,
    ONE_ROTOR_TURN_MRAD,
    HIP_SIGNS,
    HIP_CODES,
    HIP_WRAP_SAFETY_CONFIRM_MSG,
    HISTORICAL_FAULT5_CLEARED_MSG,
    HISTORICAL_FAULT7_CLEARED_MSG,
    HISTORICAL_FAULT13_CLEARED_MSG,
    TELEOP_DEFAULTS,
    TELEOP_HARD_CAPS,
    TELEOP_STATIONARY_GYRO_MAX_RAD_S,
    TELEOP_DS5_WARNING_MSG,
    TELEOP_BANNER_STANDBY_MSG,
    TELEOP_BANNER_ACTIVE_MSG,
    DS5_LOW_BATTERY_RAW_THRESHOLD,
    DS5_BT_DROPPED_BANNER,
    DS5_BT_DROPPED_MARKER,
    isDs5LowBattery,
    ds5BatteryPct,
    formatDs5BatteryLabel,
    formatDs5LowBatteryMessage,
    formatDs5LowBatteryArmHint,
    clampTeleopLimits,
    historicalFaultClearedMessage,
    hipWrapDeltaOffsetMrad,
    detectHipWrap,
    isHistoricalFaultNonBlocking,
    isHistoricalFault5NonBlocking,
    evaluateTeleopReadiness,
    renderLinkTab,
    renderInputTab,
    renderPoseTab,
    renderScopeTab,
    renderPolicyTab,
    renderSerialRecTab,
    renderHajimiTab,
  };
})(window);
