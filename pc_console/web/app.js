/* Main Frontend Runtime for MC02 PC Web Console (WebSocket, rAF Paint Loop, Action Dispatch) */
"use strict";

(function () {
  const $ = (id) => document.getElementById(id);
  const put = (id, v) => {
    const el = $(id);
    if (el && el.textContent !== String(v)) el.textContent = String(v);
  };

  const TABS = [
    { id: 0, code: "01", title: "LINK", sub: "鏈路橋接" },
    { id: 1, code: "02", title: "INPUT", sub: "手柄鍵位" },
    { id: 2, code: "03", title: "POSE", sub: "3D / 閉鏈" },
    { id: 3, code: "04", title: "SCOPE", sub: "示波器" },
    { id: 4, code: "05", title: "POLICY", sub: "策略控制" },
    { id: 5, code: "06", title: "SERIAL", sub: "串口/錄製" },
    { id: 6, code: "07", title: "DEBUG", sub: "HAJIMI IDE" },
  ];

  const state = {
    tab: 2, // Start in POSE or LINK; user can switch anytime
    daylight: localStorage.getItem("mc02_daylight") === "1",
    hudHz: Number(localStorage.getItem("mc02_hud_hz") || "50") === 20 ? 20 : 50,
    sound: localStorage.getItem("mc02_sound") === "1",
    wsConnected: false,
    ws: null,
    wsRetryMs: 500,
    status: {},
    tlm: null,
    ext: null,
    leftLeg: null,
    rightLeg: null,
    bridge: null,
    presets: [],
    standupModes: [],
    groundProfiles: [],
    screeningThresholds: {},
    stage0Specs: {},
    v63Specs: {},
    lastPreflight: null,
    lastPreflightMonoMs: 0,
    lastSafeProfile: null,
    lastBuzzer: null,
    lastPrecrouch: null,
    hipComp: {},
    hipCompEditIdx: 2,
    hipCompDraft: { kp_scale_pct: 180, ff_scale_pct: 130, coulomb_cnm: 240, max_tau_cnm: 3000 },
    lastWheelTune: null,
    wheelTuneDraft: { wheel_gain_pct: 0, dqw_obs_scale_pct: 100, fir_alpha_pct: 100, pitch_bias_cdeg: 0 },
    lastTeleopEcho: "",
    lastHipOffsetsMrad: null,
    lastHipZeroAck: null,
    lastWrapEcho: "",
    pendingWrapRecover: false,
    wrapConfirmTimer: null,
    manualTurnPreview: null,
    lastDetectedWrap: null,
    picoVersion: null,
    buzzerToneId: 0,
    uiProfileIdx: 4,
    uiLaunchDurMs: 8000,
    precrouchDraft: { ramp_ms: 1200, max_tau_cnm: 1400, ff_scale_pct: 45, timeout_ms: 3000 },
    cliTxDraft: "",
    lastZeroEcho: "",
    lastDiagEcho: "",
    pendingZeroOp: -1,
    zeroConfirmTimer: null,
    guideStageLabel: "待命",
    guide: {
      loaded: false,
      loading: false,
      error: "",
      statusCode: 0,
      version: 0,
      clips: {},
      columns: [],
      meta: {},
      clip: "stand",
      playing: false,
      frameIdx: 0,
      playStartMs: 0,
      playStartFrameT: 0,
      showGhost: true,
      activePreview: false,
      diagSubcode: 0,
      clearHipIdx: 255,
      pollMask: 0x0F,
      pollDurMs: 5000,
      pollIntMs: 200,
    },
    rlDump: null,
    serialPorts: [],
    wpm: null,
    wpmUrlInput: "",
    wpmHzInput: 2,
    pendingBootsel: false,
    bootselTimer: null,
    uiLinkMode: "udp",
    picoHostInput: "192.168.4.1",
    picoPortInput: 14550,
    serialPortInput: "",
    serialBaudInput: 921600,
    demoScenario: "nominal",
    keymapDraft: null,
    keymapDirty: false,
    openedAxes: new Set([0, 1]),
    captureActionIdx: -1,
    editingMaskIdx: -1,
    kmJsonOpen: false,
    kmJsonText: "",
    cadTare: "none",
    cadCam: "iso",
    uiStandupMode: 0,
    uiRouteMode: "unified",
    uiGimbalHold: true,
    uiChassisMode: 0,
    recovery250N: false,
    uiTorquePct: 60,
    hajimiLoaded: false,
    hajimiBoard: "dm_mc02",
    hajimiReloadSeq: 0,
    uiMaxVx: 0.70,
    uiMaxWz: 1.20,
    uiMaxDz: 0.05,
    benchText: "--",
    cliFilter: "ALL",
    cliSearch: "",
    cliPaused: false,
    cliEvents: [],
    cliBuses: [],
    pendingDel: null,
    renamingSessionId: null,
    renameDraft: "",
    renameError: "",
    quickRenameId: null,
    quickRenameDraft: "",
    quickRenameError: "",
    renameSource: null,
    palette: {},
    _lastDitherTheme: null,
    _lastGhostText: "",
    _lastGlobeState: "",
    _lastBadgeKey: "",
    cad: new window.MC02Cad.CadViewport(),
    scope: new window.MC02Scope.ScopeEngine(),
    packetSeq: 0,
    lastPaintMs: 0,
    ackTimer: null,
  };

  const BAYER4 = [
    [0, 8, 2, 10],
    [12, 4, 14, 6],
    [3, 11, 1, 9],
    [15, 7, 13, 5],
  ];

  function renderBayerDitherDataUrl(isDay) {
    const cell = 7;
    const w = 140;
    const h = 84;
    const c = document.createElement("canvas");
    c.width = w;
    c.height = h;
    const ctx = c.getContext("2d");
    if (!ctx) return "";
    const img = ctx.createImageData(w, h);
    const d = img.data;
    const light = isDay ? [220, 227, 238] : [216, 217, 219];
    const dark = isDay ? [246, 247, 249] : [18, 19, 22];
    for (let y = 0; y < h; y++) {
      const ny = y / h;
      const edge = 0.20 + 0.07 * Math.sin(ny * 5.2 + 0.7) + 0.04 * Math.cos(ny * 11.4);
      for (let x = 0; x < w; x++) {
        const u = x / w;
        const dist = (u - edge) / 0.16;
        const val = Math.max(0, Math.min(1, 0.5 - dist * 0.62));
        const thresh = (BAYER4[y & 3][x & 3] + 0.5) / 16;
        const rgb = val > thresh ? light : dark;
        const idx = (y * w + x) * 4;
        d[idx] = rgb[0];
        d[idx + 1] = rgb[1];
        d[idx + 2] = rgb[2];
        d[idx + 3] = 255;
      }
    }
    ctx.putImageData(img, 0, 0);
    void cell;
    return c.toDataURL("image/png");
  }

  function applyStaticDitherBackdrop() {
    const el = $("stage-dither");
    if (!el) return;
    const key = state.daylight ? "day" : "void";
    if (state._lastDitherTheme === key) return;
    state._lastDitherTheme = key;
    const dataUrl = renderBayerDitherDataUrl(state.daylight);
    if (dataUrl) el.style.backgroundImage = `url("${dataUrl}")`;
  }

  function readPalette() {
    document.documentElement.classList.toggle("day", state.daylight);
    const cs = getComputedStyle(document.documentElement);
    const keys = [
      "bg", "stage", "surface", "surfaceRaised", "hairline", "matrixStrong", "matrixFaint",
      "ink", "ink2", "ink3", "spot", "spotInk", "spotText", "cobalt",
      "accent", "accentSoft", "pass", "passInk",
      "caution", "cautionInk", "fault", "bleAccent", "trace1", "trace2", "trace3", "trace4",
      "cad1", "cad2", "cad3", "cad4", "cad5", "segUnlit", "segLit", "segSpot",
    ];
    keys.forEach((k) => { state.palette[k] = cs.getPropertyValue("--" + k).trim(); });
    applyStaticDitherBackdrop();
  }

  function pixelSvg(numOrStar, fill, scale = 2) {
    const glyphs = {
      "*": ["150E1F0E15"],
      "01": ["0E11131519110E", "040C040404040E"],
      "02": ["0E11131519110E", "0E11010204081F"],
      "03": ["0E11131519110E", "1E01010E01011E"],
      "04": ["0E11131519110E", "02060A121F0202"],
      "05": ["0E11131519110E", "1F10101E01011E"],
      "06": ["0E11131519110E", "0610101E11110E"],
      "07": ["0E11131519110E", "1F010204080808"],
    };
    const arr = glyphs[numOrStar] || glyphs["*"];
    let d = "";
    arr.forEach((hex, gi) => {
      const pairs = hex.match(/../g) || [];
      pairs.forEach((byteHex, r) => {
        const v = parseInt(byteHex, 16);
        for (let c = 0; c < 5; c++) {
          if (v & (16 >> c)) d += `M${c + gi * 6} ${r}h1v1h-1z`;
        }
      });
    });
    const w = arr.length * 6 - 1;
    const h = numOrStar === "*" ? 5 : 7;
    return `<svg aria-hidden="true" width="${w * scale}" height="${h * scale}" viewBox="0 0 ${w} ${h}" fill="${fill}"><path d="${d}"/></svg>`;
  }

  function renderNav() {
    const activeFill = state.daylight ? (state.palette.spotInk || "#05080A") : (state.palette.spot || "#2CFF9A");
    const navHtml = TABS.map((t) =>
      `<button type="button" data-act="tab:${t.id}" class="${state.tab === t.id ? "on" : ""}">
        ${pixelSvg(t.code, state.tab === t.id ? activeFill : state.palette.ink3, 2)}
        <span>${t.title}</span><em>${t.sub}</em>
      </button>`
    ).join("") + `<div class="rail-footer">
      <button type="button" data-act="theme:${state.daylight ? 0 : 1}">${state.daylight ? "VOID 深色" : "PAPER 亮色"}</button>
    </div>`;
    $("nav").innerHTML = navHtml;
    $("beacon").innerHTML = pixelSvg("*", state.palette.spotText || state.palette.passInk, 3);
  }

  function renderActiveTab(preserveScroll = false) {
    readPalette();
    renderNav();
    const view = $("view");
    const scrollTop = preserveScroll ? view.scrollTop : 0;
    const ui = window.MC02Ui;
    const html = [
      ui.renderLinkTab,
      ui.renderInputTab,
      ui.renderPoseTab,
      ui.renderScopeTab,
      ui.renderPolicyTab,
      ui.renderSerialRecTab,
      ui.renderHajimiTab,
    ][state.tab](state);
    view.innerHTML = html;
    view.scrollTop = scrollTop;

    if (state.tab === 2) attachPoseListeners();
    if (state.tab === 3) attachScopeListeners();
    if (state.tab === 5) renderCliTerminal();
    paintDynamic();
  }

  function showAckBanner(text, ok) {
    clearTimeout(state.ackTimer);
    const el = $("ack-strip");
    el.textContent = `${text}    [點擊關閉]`;
    el.className = ok ? "" : "err";
    el.hidden = false;
    state.ackTimer = setTimeout(() => { el.hidden = true; }, 4500);
  }

  function beepClick() {
    if (!state.sound || !window.AudioContext) return;
    try {
      const ctx = new AudioContext();
      const osc = ctx.createOscillator();
      const g = ctx.createGain();
      g.gain.value = 0.025;
      osc.connect(g);
      g.connect(ctx.destination);
      osc.start();
      osc.stop(ctx.currentTime + 0.035);
      osc.onended = () => ctx.close();
    } catch (_) {}
  }

  function sendWs(obj) {
    if (state.ws && state.ws.readyState === WebSocket.OPEN) {
      state.ws.send(JSON.stringify(obj));
    }
  }

  function computeGuideStageLabel(clip, row) {
    if (!row || !Array.isArray(row)) return "待命";
    const t = Number(row[0] || 0);
    const z = Number(row[3] || 0);
    if (clip === "calibrate") return t < 500 ? "水平貼地基準" : "小腿垂直標定參考";
    if (clip === "manual") return z < 0.21 ? "收腿貼地擺放" : "手工對齊目標位";
    if (clip === "stand_p5") {
      if (t < 300) return "P5 起始收腿";
      if (z < 0.30) return "P5 LQR 門控抬升";
      return "P5 目標站穩保持";
    }
    if (t < 200) return "收腿貼地起始";
    if (z < 0.30) return "v3b 起立發力";
    if (z < 0.36) return "v3b 阻尼過渡";
    return "v3b 站穩保持";
  }

  function applyGuideFrame(renderNow = false) {
    const g = state.guide;
    const rows = g.clips[g.clip] || [];
    if (!rows.length) {
      state.guideStageLabel = "待命";
      state.cad.setGuideFrame(null);
      state.cad.setTargetGhost(null);
      return;
    }
    const idx = Math.max(0, Math.min(rows.length - 1, g.frameIdx | 0));
    g.frameIdx = idx;
    const row = rows[idx];
    const ghostRow = g.showGhost ? rows[rows.length - 1] : null;
    state.guideStageLabel = computeGuideStageLabel(g.clip, row);
    state.cad.setTargetGhost(ghostRow);
    state.cad.setGuideFrame(g.activePreview ? row : null);
    if (renderNow && state.tab === 2) {
      const scrub = $("guide-scrubber");
      if (scrub && document.activeElement !== scrub) scrub.value = String(idx);
      put("guide-stage-badge", state.guideStageLabel);
      put("guide-time-out", `${row[0]} ms / base_z ${Number(row[3]).toFixed(3)} m`);
      put("guide-pose-summary", `frame=${idx + 1}/${rows.length} | q=[${Number(row[11]).toFixed(3)}, ${Number(row[8]).toFixed(3)}, ${Number(row[18]).toFixed(3)}, ${Number(row[15]).toFixed(3)}] rad`);
      const chip = $("cad-ghost-chip");
      if (chip) chip.hidden = !ghostRow;
    }
  }

  async function ensureGuideLoaded(force = false) {
    const g = state.guide;
    if (g.loading) return;
    if (g.loaded && !force) {
      applyGuideFrame(true);
      return;
    }
    if (force) {
      state.cad.guideData = null;
      g.loaded = false;
    }
    g.loading = true;
    const res = await state.cad.loadGuideAnimation("/assets/chassis/p2_guide.json");
    g.loading = false;
    g.statusCode = res.status || 0;
    if (!res.ok) {
      g.loaded = false;
      g.error = res.error || "無法載入 p2_guide.json";
      g.clips = {};
      if (state.tab === 2) renderActiveTab(true);
      return;
    }
    g.loaded = true;
    g.error = "";
    g.version = res.version || 1;
    g.clips = res.clips || {};
    g.columns = res.columns || [];
    g.meta = res.meta || {};
    if (!g.clips[g.clip] || !g.clips[g.clip].length) {
      const fallback = ["stand", "manual", "calibrate", "stand_p5"].find((k) => g.clips[k] && g.clips[k].length);
      if (fallback) g.clip = fallback;
    }
    g.frameIdx = 0;
    applyGuideFrame(true);
    if (state.tab === 2) renderActiveTab(true);
  }

  function attachPoseListeners() {
    const canvas = $("cad-canvas");
    if (!canvas) return;
    state.cad.attach(canvas);
    ensureGuideLoaded(false);
    let dragging = false, lastX = 0, lastY = 0;
    canvas.onpointerdown = (e) => {
      dragging = true;
      lastX = e.clientX;
      lastY = e.clientY;
      canvas.setPointerCapture(e.pointerId);
    };
    canvas.onpointermove = (e) => {
      if (!dragging) return;
      state.cad.az += (e.clientX - lastX) * 0.45;
      state.cad.el = Math.max(-85, Math.min(89, state.cad.el + (e.clientY - lastY) * 0.45));
      lastX = e.clientX;
      lastY = e.clientY;
    };
    canvas.onpointerup = canvas.onpointercancel = () => { dragging = false; };
    canvas.onwheel = (e) => {
      e.preventDefault();
      state.cad.zoom = Math.max(0.4, Math.min(2.6, state.cad.zoom * (e.deltaY > 0 ? 0.92 : 1.08)));
    };
  }

  function attachScopeListeners() {
    const canvas = $("scope-canvas");
    if (!canvas) return;
    const seek = (clientX) => {
      const r = canvas.getBoundingClientRect();
      const frac = Math.max(0, Math.min(1, (clientX - 54 - r.left) / Math.max(1, r.width - 66)));
      state.scope.follow = false;
      state.scope.cursorFrac = frac;
      if (state.tab === 3) renderScopeButtonsState();
    };
    canvas.onpointerdown = (e) => {
      canvas.setPointerCapture(e.pointerId);
      seek(e.clientX);
    };
    canvas.onpointermove = (e) => {
      if (canvas.hasPointerCapture(e.pointerId)) seek(e.clientX);
    };
    canvas.ondblclick = () => {
      state.scope.follow = true;
      state.scope.cursorFrac = null;
      if (state.tab === 3) renderScopeButtonsState();
    };
    canvas.onkeydown = (e) => {
      if (e.key === "ArrowLeft" || e.key === "ArrowRight") {
        e.preventDefault();
        state.scope.follow = false;
        const cur = state.scope.cursorFrac ?? 1.0;
        const step = 0.01;
        state.scope.cursorFrac = Math.max(0, Math.min(1, cur + (e.key === "ArrowLeft" ? -step : step)));
        if (state.tab === 3) renderScopeButtonsState();
      }
    };
    const alphaEl = $("sc-alpha");
    if (alphaEl) {
      alphaEl.oninput = () => {
        state.scope.emaAlpha = Number(alphaEl.value);
        const lbl = alphaEl.previousElementSibling;
        if (lbl) lbl.textContent = `α=${state.scope.emaAlpha.toFixed(2)}`;
      };
    }
  }

  function renderScopeButtonsState() {
    const btn = document.querySelector('[data-act="sc-follow"]');
    if (btn) btn.setAttribute("aria-pressed", String(state.scope.follow));
  }

  function formatRlDumpHtml(d) {
    if (!d) return `<small>尚未收到 0x85 <code>rl dump</code> JSON 快照</small>`;
    const esc = window.MC02Ui.esc;
    return `<div class="between"><strong>rl dump // ${esc(d.profile ?? "--")} (${esc(d.profile_default_s ?? "--")}s)</strong><small>${esc(d.updated_at || "")}</small></div>
      <div class="mono">standup_mode=${esc(d.standup_mode ?? "--")} | last_fault=${esc(d.last_fault ?? "--")} | rl_fault=${esc(d.rl_fault ?? "--")} | stop_incomplete=${d.stop_incomplete ? "TRUE" : "false"} | disable_tx_fails=${esc(d.disable_tx_fails ?? 0)}</div>`;
  }

  function renderCliTerminal() {
    const dumpBox = $("cli-rl-dump");
    if (dumpBox) {
      dumpBox.innerHTML = formatRlDumpHtml(state.rlDump);
    }
    const busWrap = $("cli-buses");
    if (busWrap) {
      if (!state.cliBuses.length) {
        busWrap.innerHTML = `<div class="well" style="grid-column:1/-1"><small>尚未收到 0x85 FDCAN 匯流排快照</small></div>`;
      } else {
        busWrap.innerHTML = state.cliBuses.map((b) => `
          <div class="bus-card ${b.warn ? "warn" : ""}">
            <div class="between"><strong>${window.MC02Ui.esc(b.bus)}</strong><small>${window.MC02Ui.esc(b.updated_at)}</small></div>
            <div class="mono">TEC=${b.tec} REC=${b.rec} LEC=${b.lec} (${window.MC02Ui.esc(b.lec_label)})</div>
            <small>${b.bo === null ? "BO/EP/EW 未上報" : `BO=${b.bo} EP=${b.ep} EW=${b.ew}`}</small>
          </div>
        `).join("");
      }
    }

    const term = $("cli-terminal");
    if (term) {
      const q = (state.cliSearch || "").trim().toLowerCase();
      const flt = state.cliFilter;
      const filtered = state.cliEvents.filter((ev) => {
        if (flt === "CLI" && ev.source !== "CLI") return false;
        if (flt === "CAN" && ev.source !== "CAN") return false;
        if (flt === "DUMP" && ev.source !== "DUMP") return false;
        if (flt === "ACK" && ev.source !== "ACK" && ev.source !== "REQ") return false;
        if (flt === "WARN" && ev.level === "INFO") return false;
        if (q && !ev.text.toLowerCase().includes(q) && !ev.source.toLowerCase().includes(q)) return false;
        return true;
      });
      const prevTop = term.scrollTop;
      term.innerHTML = filtered.slice(-300).map((ev) => `
        <div class="cli-line lvl-${window.MC02Ui.esc(ev.level)}">
          <span class="cli-ts">${window.MC02Ui.esc(ev.ts)}</span>
          <span class="cli-src">[${window.MC02Ui.esc(ev.source)}]</span>
          <span>${window.MC02Ui.esc(ev.level)}</span>
          <span>${window.MC02Ui.esc(ev.text)}</span>
        </div>
      `).join("") || `<div class="well"><small>暫無符合條件的終端事件</small></div>`;
      if (!state.cliPaused) term.scrollTop = term.scrollHeight;
      else term.scrollTop = prevTop;
    }

    const st = state.status?.cli_stats;
    if (st) {
      put("cli-stats-line", `Chunks: ${st.chunks || 0} | Lines: ${st.lines || 0} | Bytes: ${st.bytes || 0} | Seq Gaps: ${st.seq_gaps || 0}`);
    }
  }

  function paintBeatCanvas(id, online, stale) {
    const c = $(id);
    if (!c || !c.clientWidth || !c.clientHeight) return;
    const w = c.clientWidth, h = c.clientHeight;
    if (c.width !== w || c.height !== h) { c.width = w; c.height = h; }
    const g = c.getContext("2d");
    g.clearRect(0, 0, w, h);
    const n = Math.floor(w / 5);
    for (let i = 0; i < n; i++) {
      const d = (state.packetSeq - i + n) % n;
      g.fillStyle = !online || stale
        ? state.palette.ink3
        : d < 4 ? state.palette.pass : d < 14 ? state.palette.accent : state.palette.hairline;
      g.fillRect(i * 5, 0, 3, h);
    }
  }

  function paintTopChrome() {
    const st = state.status || {};
    const tlm = state.tlm;
    const ext = state.ext;
    const online = Boolean(st.link_connected);
    const stale = Boolean(st.is_stale);

    const linkText = !online
      ? "OFFLINE"
      : stale ? "STALE" : `${String(st.link_mode || "").toUpperCase()} ${st.telemetry_hz || 0}Hz`;
    put("top-link", linkText);
    $("top-link").style.color = !online ? state.palette.ink2 : stale ? state.palette.cautionInk : state.palette.passInk;

    const upSec = tlm ? Math.floor((tlm.uptime_ms || 0) / 1000) : 0;
    put("top-rx", `${st.rx_tlm_count || 0} / ${String(Math.floor(upSec / 60)).padStart(2, "0")}:${String(upSec % 60).padStart(2, "0")}`);

    const ui = window.MC02Ui;
    const histFaultOk = Boolean(
      tlm && (tlm.rl_fault === 5 || tlm.rl_fault === 7 || tlm.rl_fault === 13) && ui && ui.isHistoricalFaultNonBlocking
      && ui.isHistoricalFaultNonBlocking(
        tlm,
        ui.classifyStage0Readiness(
          online && !stale ? tlm : null,
          ui.resolveStage0Active(state, ui.resolveActiveProfileIdx(state)),
          ui.resolveActiveProfileIdx(state),
          state.lastSafeProfile
        )
      )
    );

    const stateEl = $("top-state");
    if (tlm) {
      const modeLbl = (tlm.rl_fault && !histFaultOk) ? "FAULT" : tlm.is_hw_enabled ? "ACTIVE" : tlm.is_armed ? "ARMED" : "LOCKED";
      stateEl.textContent = modeLbl;
      stateEl.className = "badge " + ((tlm.rl_fault && !histFaultOk) ? "fail" : tlm.is_hw_enabled ? "" : tlm.is_armed ? "warn" : "knock");
    } else {
      stateEl.textContent = "LOCKED";
      stateEl.className = "badge knock";
    }

    put("top-loop", tlm ? `${tlm.loop_hz}Hz / ${tlm.infer_last_us}us` : "-- / -- us");
    const wpmSample = state.wpm?.sample || st.wpm_pro?.sample || null;
    const batV = ext
      ? `${ext.battery_v.toFixed(1)}V`
      : (wpmSample && wpmSample.voltage_v != null ? `${Number(wpmSample.voltage_v).toFixed(2)}V(WPM)` : "--V");
    const tempC = tlm ? `${tlm.max_motor_temp_c}C` : "--C";
    put("top-bat", `${batV} / ${tempC}`);

    const lanBadge = $("lan-badge");
    if (lanBadge) lanBadge.hidden = st.bind_host !== "0.0.0.0";

    const faultStrip = $("fault-strip");
    if (tlm && tlm.rl_fault && !histFaultOk) {
      faultStrip.hidden = false;
      faultStrip.className = "";
      faultStrip.textContent = `FAULT // ${tlm.rl_fault_name || "FAULT"} — 按 [SPACE] 急停`;
    } else if (histFaultOk) {
      faultStrip.hidden = false;
      faultStrip.className = "stale";
      faultStrip.textContent = ui.historicalFaultClearedMessage(tlm.rl_fault);
    } else if (stale) {
      faultStrip.hidden = false;
      faultStrip.className = "stale";
      faultStrip.textContent = "STALE LINK // 超過 500 ms 未收到 MC02 遙測封包";
    } else {
      faultStrip.hidden = true;
    }

    const ds5Info = resolveDs5AlertState();
    const lowBatStrip = $("ds5-lowbat-strip");
    if (lowBatStrip) {
      lowBatStrip.hidden = !ds5Info.lowBat;
      if (ds5Info.lowBat && lowBatStrip.textContent !== ds5Info.lowBatMsg) {
        lowBatStrip.textContent = ds5Info.lowBatMsg;
      }
    }
    const dropStrip = $("ds5-drop-strip");
    if (dropStrip) {
      dropStrip.hidden = !ds5Info.dropped;
      if (ds5Info.dropped) {
        put("ds5-drop-strip-text", ds5Info.dropBanner);
      }
    }

    paintBeatCanvas("beat", online, stale);
    const themeBtn = $("top-theme-btn");
    if (themeBtn) {
      const tLbl = state.daylight ? "PAPER" : "VOID";
      if (themeBtn.textContent !== tLbl) themeBtn.textContent = tLbl;
    }

    if (ui && ui.computeOrbitStatus) {
      const orbit = ui.computeOrbitStatus(state);
      if (orbit.ghostText !== state._lastGhostText) {
        state._lastGhostText = orbit.ghostText;
        put("stage-ghost", orbit.ghostText);
      }
      const badgeKey = `${orbit.badgeText}|${orbit.badgeTone}`;
      if (badgeKey !== state._lastBadgeKey) {
        state._lastBadgeKey = badgeKey;
        const cls = orbit.badgeTone ? `status-vbadge ${orbit.badgeTone}` : "status-vbadge";
        ["top-vbadge", "band-vbadge"].forEach((id) => {
          const el = $(id);
          if (el) {
            el.textContent = orbit.badgeText;
            el.className = cls;
          }
        });
      }
      if (orbit.linkState !== state._lastGlobeState || ($("band-globe") && !$("band-globe").innerHTML)) {
        state._lastGlobeState = orbit.linkState;
        const svg = ui.SVG_ICONS.globeWire(orbit.linkState);
        ["top-globe", "band-globe"].forEach((id) => {
          const el = $(id);
          if (el) {
            el.className = `micro-globe ${orbit.linkState}`;
            el.innerHTML = svg;
          }
        });
      }
    }

    put("footer-left", `MC02 PC CONSOLE v${st.version || "4.3.3"} // ORBIT × DITHER // PROTOCOL 0xA55A`);
    put("footer-right", `WS: ${state.wsConnected ? "LIVE" : "RECONNECTING"} // SPACE = E-STOP`);
  }

  function paintWrapCardsAndPreview() {
    const ui = window.MC02Ui;
    const st = state.status || {};
    const tlm = state.tlm;
    if (!ui || !ui.detectHipWrap) return;
    const wrap = ui.detectHipWrap(tlm, {
      connected: Boolean(st.link_connected),
      fresh: !st.is_stale,
      knownOffsetsMrad: state.lastHipOffsetsMrad,
    });
    state.lastDetectedWrap = wrap;
    ["link", "policy"].forEach((prefix) => {
      const card = $(`wrap-card-${prefix}`);
      if (!card) return;
      card.hidden = !wrap.detected;
      if (wrap.detected) {
        put(`wrap-summary-${prefix}`, wrap.summary || "");
        const btn = $(`wrap-btn-${prefix}`);
        if (btn) {
          btn.textContent = state.pendingWrapRecover ? "再次點擊確認執行 0x02→0x07" : "一鍵恢復 (0x02→0x07)";
          btn.className = state.pendingWrapRecover ? "danger" : "caution-btn";
        }
        put(`wrap-echo-${prefix}`, state.lastWrapEcho || "");
      }
    });
    if (state.tab === 2) {
      for (let i = 0; i < 4; i++) {
        put(`hturn-q-${i}`, (tlm && Array.isArray(tlm.q_hip_rad)) ? `${Number(tlm.q_hip_rad[i]).toFixed(3)} rad` : "--");
      }
      const box = $("hip-turn-preview-box");
      if (box) {
        const pv = state.manualTurnPreview;
        if (!pv) {
          box.hidden = true;
        } else {
          box.hidden = false;
          const hIdx = Number(pv.hipIdx);
          const dqTurns = Number(pv.deltaQTurns);
          const removeM = -dqTurns;
          const deltaMrad = ui.hipWrapDeltaOffsetMrad(hIdx, removeM);
          const curQ = (tlm && Array.isArray(tlm.q_hip_rad) && tlm.q_hip_rad.length === 4)
            ? tlm.q_hip_rad.map(Number) : [0, 0, 0, 0];
          const nextQ = curQ.slice();
          nextQ[hIdx] += dqTurns * ui.ONE_ROTOR_TURN_RAD;
          const dL = nextQ[0] - nextQ[1];
          const dR = nextQ[2] - nextQ[3];
          const disarmed = Boolean(!tlm || (!tlm.is_armed && !tlm.is_hw_enabled && !tlm.is_ds5_deadman && Number(tlm.rl_mode || 0) === 0));
          const esc = ui.esc;
          const nextHtml = `<div class="between" style="flex-wrap:wrap;gap:6px">
            <strong>預覽 ${esc(ui.HIP_CODES[hIdx])} ${dqTurns > 0 ? "+1 圈 (+40°)" : "-1 圈 (-40°)"} · Δoffset = ${deltaMrad >= 0 ? "+" : ""}${deltaMrad} mrad</strong>
            <div class="row" style="flex:0 0 auto;gap:6px">
              <button type="button" data-act="hip-turn-apply" class="primary" ${disarmed ? "" : "disabled"} style="min-height:28px">確認執行 0x02→0x07</button>
              <button type="button" data-act="hip-turn-cancel" style="min-height:28px">取消</button>
            </div>
          </div>
          <small class="mono">q_after=[${nextQ.map((v) => v.toFixed(3)).join(", ")}] rad | pair_diff L/R=${dL.toFixed(3)} / ${dR.toFixed(3)} rad</small>
          <small class="warnText">${esc(ui.HIP_WRAP_SAFETY_CONFIRM_MSG)}</small>`;
          if (box.innerHTML !== nextHtml) box.innerHTML = nextHtml;
        }
      }
    }
  }

  function resolveDs5AlertState() {
    const ui = window.MC02Ui;
    const st = state.status || {};
    const br = state.bridge;
    const tlm = state.tlm;
    const fresh = Boolean(st.link_connected && !st.is_stale);
    const ds5Online = fresh && Boolean(
      (br && br.is_bt_connected)
      || st.ds5_online
      || (tlm && tlm.is_ds5_online)
    );
    const raw = fresh
      ? Number((br && br.ds5_battery > 0) ? br.ds5_battery : (st.ds5_battery_raw || (tlm ? tlm.ds5_battery : 0) || 0))
      : 0;
    const lowBat = Boolean(st.ds5_low_battery || (ui && ui.isDs5LowBattery && ui.isDs5LowBattery(ds5Online, raw)));
    const label = ui && ui.formatDs5BatteryLabel ? ui.formatDs5BatteryLabel(raw) : (raw > 0 ? `${raw}` : "--");
    const pct = ui && ui.ds5BatteryPct ? ui.ds5BatteryPct(raw) : 0;
    const lowBatMsg = lowBat
      ? (st.ds5_low_battery_message || (ui && ui.formatDs5LowBatteryMessage ? ui.formatDs5LowBatteryMessage(raw) : `DS5 手柄电量极低 (${label})！`))
      : "";
    const lowBatHint = lowBat
      ? (st.ds5_low_battery_arm_hint || (ui && ui.formatDs5LowBatteryArmHint ? ui.formatDs5LowBatteryArmHint(raw) : lowBatMsg))
      : "";
    const dropped = Boolean(st.ds5_bt_dropped_alert);
    const dropBanner = st.ds5_bt_dropped_banner || (ui && ui.DS5_BT_DROPPED_BANNER) || "DS5 手柄蓝牙断连！";
    const dropDetail = st.ds5_bt_dropped_detail || "";
    return { ds5Online, raw, pct, label, lowBat, lowBatMsg, lowBatHint, dropped, dropBanner, dropDetail };
  }

  function paintDynamic() {
    paintTopChrome();
    paintWrapCardsAndPreview();
    const st = state.status || {};
    const tlm = state.tlm;
    const ext = state.ext;
    const br = state.bridge;

    if (state.tab === 0) {
      put("lk-hz", `${st.telemetry_hz || 0} Hz`);
      put("lk-rx", st.rx_tlm_count || 0);
      put("lk-tx", st.tx_cmd_count || 0);
      put("lk-crc", st.crc_errors || 0);
      const cs = st.cli_stats || {};
      put("lk-cli", `${cs.chunks || 0} / ${cs.lines || 0}`);
      put("lk-ws", st.ws_clients || 1);
      paintBeatCanvas("link-beat-bar", Boolean(st.link_connected), Boolean(st.is_stale));
      if (window.MC02Ui.updateMatrixBar) {
        const hzVal = Number(st.telemetry_hz || 0);
        window.MC02Ui.updateMatrixBar("mb-link-hz", hzVal / 50, {
          spot: st.link_connected && !st.is_stale && hzVal >= 40,
          warnFrac: 1.1,
          dangerFrac: 1.1,
        });
        put("mb-link-hz-lbl", `${hzVal} / 50 Hz`);
        const ds5Info = resolveDs5AlertState();
        window.MC02Ui.updateMatrixBar("mb-ds5-bat", ds5Info.pct / 100, {
          spot: !ds5Info.lowBat && ds5Info.pct >= 30,
          warnFrac: ds5Info.lowBat ? 1.1 : (ds5Info.pct < 20 ? 0 : 1.1),
          dangerFrac: ds5Info.lowBat ? 0 : 1.1,
        });
        put("mb-ds5-bat-lbl", ds5Info.raw > 0 ? ds5Info.label : "--%");
      }
      const ds5Info = resolveDs5AlertState();
      put("ds5-bt", br ? (br.is_bt_connected ? (br.is_deadman_pressed ? "ONLINE (L1使能)" : "ONLINE") : "DISCONNECTED") : "--");
      put("ds5-bat", ds5Info.label);
      const ds5Badge = $("ds5-bat-badge");
      if (ds5Badge) {
        const bTxt = ds5Info.lowBat ? `LOW ${ds5Info.label}` : (ds5Info.raw > 0 ? "OK" : "--");
        if (ds5Badge.textContent !== bTxt) ds5Badge.textContent = bTxt;
        ds5Badge.className = "badge " + (ds5Info.lowBat ? "fail" : (ds5Info.raw > 0 ? "" : "outline"));
      }
      put("ds5-mac", br ? `${br.ds5_mac}${br.is_mac_locked ? " [LOCKED]" : ""}` : "--");
      put("ds5-up", br ? `${(br.pico_uptime_ms / 1000).toFixed(1)}s / ${br.is_mc02_alive ? "ALIVE" : "WAIT"}` : "--");
      const extBadge = $("lk-ext-badge");
      if (extBadge) {
        extBadge.textContent = ext ? "0x82 + 0x86 FULL" : "0x82 ONLY (v6.3)";
        extBadge.className = "badge " + (ext ? "" : "warn");
      }
      const wpm = state.wpm || st.wpm_pro || {};
      const ws = wpm.sample || {};
      const fmtW = (v, u, d = 2) => (v !== null && v !== undefined && Number.isFinite(Number(v))) ? `${Number(v).toFixed(d)} ${u}` : `-- ${u}`;
      put("wpm-v", fmtW(ws.voltage_v, "V", 2));
      put(
        "wpm-i",
        ws.current_a != null
          ? `${Number(ws.current_a).toFixed(2)} A${wpm.i_peak_abs_a != null ? ` (|pk| ${Number(wpm.i_peak_abs_a).toFixed(2)})` : ""}`
          : "-- A"
      );
      put("wpm-p", fmtW(ws.power_w, "W", 1));
      const sagEl = $("wpm-sag");
      if (sagEl) {
        const sagCur = wpm.sag_pct;
        const sagMax = wpm.max_sag_pct;
        sagEl.textContent = sagMax != null ? `${Number(sagCur ?? sagMax).toFixed(1)}% (max ${Number(sagMax).toFixed(1)}%)` : "-- %";
        sagEl.className = sagMax == null ? "" : (sagMax >= 10.0 ? "failText" : sagMax >= 7.0 ? "warnText" : "passText");
      }
      put("wpm-e", fmtW(ws.energy_mwh, "mWh", 1));
      put("wpm-q", fmtW(ws.charge_mah, "mAh", 1));
      const tempsTxt = (ws.board_temp_c != null || ws.chip_temp_c != null)
        ? `${ws.board_temp_c != null ? Number(ws.board_temp_c).toFixed(1) : "--"} / ${ws.chip_temp_c != null ? Number(ws.chip_temp_c).toFixed(1) : "--"} C`
        : "-- / -- C";
      put("wpm-temps", tempsTxt);
      const prot = ws.protect || {};
      const tripped = ["otp", "ovp", "uvp", "ocp"].filter((k) => prot[k]).map((k) => k.toUpperCase());
      const netExtra = [
        ws.wifi_ap_ssid ? `SSID:${ws.wifi_ap_ssid}` : "",
        ws.wifi_ip ? `IP:${ws.wifi_ip}` : "",
      ].filter(Boolean).join(" | ");
      put("wpm-meta", ws.voltage_v != null
        ? `OUT:${ws.output_on === false ? "OFF" : "ON"} | BYPASS:${ws.protect_bypassed ? "YES" : "NO"} | PROT:${tripped.length ? tripped.join("+") : "OK"} | WiFi:${ws.wifi_mode || "--"}${netExtra ? ` | ${netExtra}` : ""} | meter:${ws.meter_time_ms ?? "--"}ms`
        : "尚未取得 WPM-PRO 狀態");
      put("wpm-err", wpm.last_error || (wpm.discovering ? "正在掃描 192.168.4.1 / 192.168.4.100..107..." : (wpm.connected ? "WPM-PRO GET /api/state 正常" : "待命 (零代理 GET /api/state)")));
      put("wpm-cnt", `RX ${wpm.rx_count || 0} / ERR ${wpm.error_count || 0}`);
      const wBadge = $("wpm-badge");
      if (wBadge) {
        wBadge.textContent = wpm.discovering ? "SCANNING" : (wpm.connected ? "LIVE" : (wpm.enabled ? (wpm.stale ? "STALE" : "POLLING") : "STOPPED"));
        wBadge.className = "badge " + (wpm.connected ? "" : ((wpm.enabled || wpm.discovering) ? "warn" : "outline"));
      }
      if (window.MC02Ui.updateMatrixBar) {
        const pw = ws.power_w != null ? Math.abs(Number(ws.power_w)) : 0;
        window.MC02Ui.updateMatrixBar("mb-wpm-pwr", pw / 300, { warnFrac: 0.72, dangerFrac: 0.90 });
        put("mb-wpm-pwr-lbl", ws.power_w != null ? `${Number(ws.power_w).toFixed(1)} W` : "-- W");
      }
    } else if (state.tab === 1) {
      window.MC02Keymap.drawDs5Radar($("ds5-radar"), br, state.palette);
      window.MC02Keymap.DS5_BUTTONS.forEach((b) => {
        const el = $("ds5-btn-" + b.bit);
        if (el) el.classList.toggle("lit", Boolean(br && (br.buttons & b.mask)));
      });
      const draft = state.keymapDraft;
      if (draft) {
        draft.axes.forEach((ax, i) => {
          const raw = window.MC02Keymap.readRawSource(ax.sourceId, br);
          const out = window.MC02Keymap.evaluateAxis(ax, raw);
          put("ax-raw-" + i, raw.toFixed(2));
          put("ax-out-" + i, out.toFixed(2));
          window.MC02Keymap.drawAxisCurve($("ax-curve-" + i), ax, raw, state.palette);
        });
      }
    } else if (state.tab === 2) {
      const g = state.guide;
      if (g.playing && g.activePreview) {
        const rows = g.clips[g.clip] || [];
        if (rows.length > 1) {
          const targetT = g.playStartFrameT + (performance.now() - g.playStartMs);
          let idx = g.frameIdx;
          while (idx + 1 < rows.length && Number(rows[idx + 1][0]) <= targetT) {
            idx += 1;
          }
          g.frameIdx = idx;
          applyGuideFrame(true);
          if (idx >= rows.length - 1) {
            g.playing = false;
            const pb = document.querySelector('[data-act="guide-play"]');
            if (pb) {
              pb.textContent = "播放";
              pb.className = "primary";
            }
          }
        } else {
          g.playing = false;
        }
      }
      state.cad.render(tlm, ext, state.leftLeg, state.rightLeg, state.palette);
      put("cad-z-chip", `base_z ${state.cad.getFrameBaseZ().toFixed(3)} m`);
      if (state.lastPreflight && state.lastPreflight.passed && state.lastPreflightMonoMs > 0) {
        const ageMs = performance.now() - state.lastPreflightMonoMs;
        if (ageMs >= 500) {
          const pfb = $("v63-pf-badge");
          if (pfb && pfb.textContent !== "EXPIRED (>500ms)") {
            pfb.textContent = "EXPIRED (>500ms)";
            pfb.className = "badge warn";
          }
        }
      }
      const clrBtn = $("v63-clear-hip-btn");
      const clrHint = $("v63-clear-hip-hint");
      if (clrBtn && clrHint && window.MC02Ui.evalClearHipLock) {
        const clrIdx = Number($("v63-clr-hip")?.value ?? state.guide.clearHipIdx ?? 255);
        const lock = window.MC02Ui.evalClearHipLock(tlm, ext, Boolean(st.is_stale), clrIdx);
        clrBtn.disabled = Boolean(lock.locked);
        clrHint.textContent = lock.reason;
        clrHint.className = lock.locked ? "warnText" : "passText";
      }
      window.MC02Cad.drawSagittalLeg($("leg-canvas-0"), state.leftLeg, 0, state.palette);
      window.MC02Cad.drawSagittalLeg($("leg-canvas-1"), state.rightLeg, 1, state.palette);
      window.MC02Cad.drawAdi($("adi-canvas"), tlm?.roll_deg || 0, tlm?.pitch_deg || 0, state.palette);

      [state.leftLeg, state.rightLeg].forEach((leg, s) => {
        const qf = tlm ? tlm.q_hip_rad[s * 2] : 0;
        const qr = tlm ? tlm.q_hip_rad[s * 2 + 1] : 0;
        const diff = qf - qr;
        put("leg-valid-" + s, leg ? (leg.valid ? "CLOSED OK" : "FALLBACK") : "--");
        put("leg-q-" + s, `${qf.toFixed(3)} / ${qr.toFixed(3)}`);
        put("leg-l0-" + s, leg ? `${leg.virtual_length_m.toFixed(3)} m` : "--");
        put("leg-diff-" + s, `${diff >= 0 ? "+" : ""}${diff.toFixed(3)} rad`);
        put("leg-w-" + s, tlm ? `${tlm.dq_wheel_rad_s[s].toFixed(1)} r/s | ${tlm.tau_wheel_nm[s].toFixed(2)} Nm` : "--");

        const bad = diff <= -1.16 || diff >= 1.06;
        const warn = diff <= -1.14 || diff >= 1.04;
        const gTxt = $("guard-txt-" + s);
        if (gTxt) {
          gTxt.textContent = `${bad ? "LIMIT / " : ""}${diff.toFixed(3)} rad (${(diff * 57.2958).toFixed(1)}°)`;
          gTxt.className = bad ? "failText" : warn ? "warnText" : "passText";
        }
        const gc = $("guard-bar-" + s);
        if (gc && gc.clientWidth) {
          const w = gc.clientWidth, h = gc.clientHeight;
          gc.width = w; gc.height = h;
          const g = gc.getContext("2d");
          const x = (v) => Math.max(0, Math.min(1, (v + 1.16) / 2.22)) * w;
          g.fillStyle = state.palette.matrixStrong; g.fillRect(0, 0, w, h);
          g.fillStyle = state.palette.caution; g.fillRect(0, 0, x(-1.06), h); g.fillRect(x(0.96), 0, w - x(0.96), h);
          g.fillStyle = bad ? state.palette.fault : warn ? state.palette.caution : state.palette.pass;
          g.fillRect(x(0), 0, x(diff) - x(0), h);
          g.fillStyle = state.palette.ink; g.fillRect(x(0), 0, 2, h); g.fillRect(x(diff) - 1, 0, 3, h);
        }
        if (window.MC02Ui.updateMatrixBar) {
          const norm = (diff + 1.16) / 2.22;
          window.MC02Ui.updateMatrixBar("mb-guard-" + s, norm, {
            spot: !bad && !warn,
            warnFrac: warn || bad ? 0 : 1.1,
            dangerFrac: bad ? 0 : 1.1,
          });
        }
      });

      const maxQ = tlm ? Math.max(...tlm.q_hip_rad.map((v) => Math.abs(v))) : null;
      const lrSym = tlm ? Math.max(Math.abs(tlm.q_hip_rad[0] - tlm.q_hip_rad[2]), Math.abs(tlm.q_hip_rad[1] - tlm.q_hip_rad[3])) : null;
      const maxTauH = tlm ? Math.max(...tlm.tau_hip_nm.map((v) => Math.abs(v))) : null;
      const maxTauW = tlm ? Math.max(...tlm.tau_wheel_nm.map((v) => Math.abs(v))) : null;
      const maxQEl = $("pose-maxq");
      if (maxQEl) {
        maxQEl.textContent = maxQ !== null ? `${maxQ.toFixed(3)} rad` : "--";
        maxQEl.className = maxQ === null ? "" : (maxQ >= 0.80 ? "failText" : maxQ >= 0.78 ? "warnText" : "passText");
      }
      const symEl = $("pose-sym");
      if (symEl) {
        symEl.textContent = lrSym !== null ? `${lrSym.toFixed(3)} rad` : "--";
        symEl.className = lrSym === null ? "" : (lrSym >= 0.08 ? "failText" : lrSym >= 0.06 ? "warnText" : "passText");
      }
      const maxTauHEl = $("pose-tauhip");
      if (maxTauHEl) {
        maxTauHEl.textContent = maxTauH !== null ? `${maxTauH.toFixed(2)} Nm` : "--";
        maxTauHEl.className = maxTauH === null ? "" : (maxTauH >= 18.0 ? "failText" : maxTauH >= 16.0 ? "warnText" : "passText");
      }
      const maxTauWEl = $("pose-tauwheel");
      if (maxTauWEl) {
        maxTauWEl.textContent = maxTauW !== null ? `${maxTauW.toFixed(3)} Nm` : "--";
        maxTauWEl.className = maxTauW === null ? "" : (maxTauW >= 4.1633 ? "failText" : maxTauW >= 3.8 ? "warnText" : "passText");
      }

      put("pose-pitch", tlm ? `${tlm.pitch_deg.toFixed(2)} deg` : "--");
      put("pose-roll", tlm ? `${tlm.roll_deg.toFixed(2)} deg` : "--");
      put("pose-yaw", tlm ? `${tlm.yaw_deg.toFixed(2)} deg` : "--");
      put("pose-gimbal", ext ? `${(ext.gimbal_yaw_rad * 57.3).toFixed(1)}° / ${(ext.gimbal_pitch_rad * 57.3).toFixed(1)}°` : "--");
      put("pose-vest", ext ? `${ext.v_est_mps.toFixed(2)} m/s | ${ext.stagger_mm.toFixed(1)} mm` : "--");
      const wpmS = state.wpm?.sample || st.wpm_pro?.sample || null;
      const pwrTxt = ext
        ? `${ext.battery_v.toFixed(2)}V / ${ext.bus_current_a.toFixed(1)}A / ${ext.power_w.toFixed(0)}W`
        : (wpmS && wpmS.voltage_v != null
          ? `WPM ${Number(wpmS.voltage_v).toFixed(2)}V / ${wpmS.current_a != null ? Number(wpmS.current_a).toFixed(2) : "--"}A / ${wpmS.power_w != null ? Number(wpmS.power_w).toFixed(1) : "--"}W`
          : "--");
      put("pose-pwr", pwrTxt);
    } else if (state.tab === 3) {
      const res = state.scope.render($("scope-canvas"), state.palette);
      if (res) {
        put("sc-div", `${(state.scope.windowSec / 10).toFixed(1)} s/div | ${res.div.toFixed(res.div >= 1 ? 1 : 2)} /div`);
        put("sc-cursor", res.cursorRelT === null ? "拖曳或左右鍵檢視游標；雙擊恢復 Follow" : `T ${res.cursorRelT.toFixed(3)} s`);
        res.stats.forEach((s, i) => {
          put("sc-cur-" + i, s.hasData ? s.cur.toFixed(3) : "--");
          put("sc-stats-" + i, s.hasData ? `${s.min.toFixed(2)}..${s.max.toFixed(2)} (μ${s.mean.toFixed(2)} σ${s.std.toFixed(2)})` : "--");
          const sw = $("sc-swatch-" + i);
          if (sw && sw.clientWidth) {
            sw.width = sw.clientWidth; sw.height = sw.clientHeight;
            const g = sw.getContext("2d");
            g.strokeStyle = state.palette["trace" + (i + 1)];
            g.lineWidth = 2;
            g.setLineDash(window.MC02Scope.DASH_PATTERNS[i]);
            g.beginPath(); g.moveTo(0, sw.height / 2); g.lineTo(sw.width, sw.height / 2); g.stroke();
          }
        });
      }
      if (st.recorder?.active) put("sc-rec-rows", st.recorder.samples || 0);
    } else if (state.tab === 4) {
      const pe = $("pol-ext-badge");
      if (pe) {
        pe.textContent = ext ? "0x82 + 0x86 LIVE" : "僅 0x82 模式 (0x86 選配)";
        pe.className = "badge " + (ext ? "" : "warn");
      }
      const pb = $("pol-phase-badge");
      if (pb) {
        const ph = ext ? ext.standup_phase_label : "IDLE";
        pb.textContent = ph;
        pb.className = "badge " + (ph === "RL ACTIVE" ? "" : ph === "FAULT" ? "fail" : ph === "IDLE" ? "knock" : "warn");
      }
      const blend = ext ? (ext.blend_weight_pct || 0) : 0;
      put("pol-blend-val", `BLEND ${blend}%`);
      if (window.MC02Ui.updateMatrixBar) {
        window.MC02Ui.updateMatrixBar("mb-blend", blend / 100, { spot: blend >= 95 });
        put("mb-blend-lbl", `${blend}%`);
        window.MC02Ui.updateMatrixBar("mb-torque", (state.uiTorquePct || 0) / 100, {
          spot: true,
          warnFrac: 0.78,
          dangerFrac: 0.94,
        });
      }
      const bb = $("pol-blend-bar");
      if (bb && bb.clientWidth) {
        bb.width = bb.clientWidth; bb.height = bb.clientHeight;
        const g = bb.getContext("2d");
        g.fillStyle = state.palette.bg; g.fillRect(0, 0, bb.width, bb.height);
        g.fillStyle = state.palette.pass; g.fillRect(0, 0, (bb.width * blend) / 100, bb.height);
      }
      const online = Boolean(st.link_connected && !st.is_stale);
      const mask = tlm ? (tlm.motor_online_mask || 0) : 0;
      const nodeOk = [
        online && Boolean(tlm?.is_imu_online),
        online && Boolean(mask & 1),
        online && Boolean(mask & 2),
        online && Boolean(mask & 4),
        online && Boolean(mask & 8),
        online && Boolean(mask & 16),
        online && Boolean(mask & 32),
      ];
      nodeOk.forEach((ok, i) => {
        const tile = $("pol-node-" + i);
        if (tile) tile.classList.toggle("online", ok);
      });

      const maxGxy = tlm ? Math.max(Math.abs(tlm.gyro_rad_s[0]), Math.abs(tlm.gyro_rad_s[1])) : 0;
      const nom = [0.425, -0.225, 0.425, -0.225];
      const maxNomErr = tlm ? Math.max(...tlm.q_hip_rad.map((v, i) => Math.abs(v - nom[i]))) : 0;
      const gateList = [
        [tlm ? `${Math.abs(tlm.pitch_deg).toFixed(1)}°` : "--", Boolean(ext?.is_pitch_gate_ok)],
        [tlm ? `${Math.abs(tlm.roll_deg).toFixed(1)}°` : "--", Boolean(ext?.is_roll_gate_ok)],
        [tlm ? `${maxGxy.toFixed(2)} rad/s` : "--", Boolean(ext?.is_gyro_gate_ok)],
        [ext ? `${Math.abs(ext.v_est_mps).toFixed(2)} m/s` : "--", Boolean(ext?.is_vel_gate_ok)],
        [tlm ? `${maxNomErr.toFixed(3)} rad` : "--", Boolean(ext?.is_hip_nom_gate_ok)],
        [ext ? `${Math.abs(ext.stagger_mm).toFixed(1)} mm` : "--", Boolean(ext?.is_stagger_gate_ok)],
      ];
      gateList.forEach(([val, ok], i) => {
        put("gate-v-" + i, val);
        const gb = $("gate-b-" + i);
        if (gb) {
          gb.textContent = ok ? "PASS" : "WAIT";
          gb.className = "badge " + (ok ? "" : "warn");
        }
      });
      put("pol-dwell", `${ext ? ext.handoff_dwell_ms : 0} / 300 ms`);

      for (let i = 0; i < 6; i++) {
        const v = ext ? (ext.rl_action[i] || 0) : 0;
        put("rl-act-v-" + i, (v >= 0 ? "+" : "") + v.toFixed(3));
        const c = $("rl-act-" + i);
        if (c && c.clientWidth) {
          c.width = c.clientWidth; c.height = c.clientHeight;
          const g = c.getContext("2d");
          g.fillStyle = state.palette.bg; g.fillRect(0, 0, c.width, c.height);
          g.fillStyle = v >= 0 ? state.palette.pass : state.palette.caution;
          g.fillRect(c.width / 2, 0, (v * c.width) / 2, c.height);
          g.fillStyle = state.palette.ink3; g.fillRect(c.width / 2, 0, 1, c.height);
        }
      }

      const lastUs = tlm ? tlm.infer_last_us : 0;
      put("dwt-last", lastUs ? `${lastUs} us` : "--");
      put("dwt-max", tlm ? `${tlm.infer_max_us} us` : "--");
      put("dwt-hz", tlm ? `${tlm.loop_hz} Hz` : "--");
      put("dwt-bench", state.benchText);
      const dwtBar = $("pol-dwt-bar");
      if (dwtBar && dwtBar.clientWidth) {
        dwtBar.width = dwtBar.clientWidth; dwtBar.height = dwtBar.clientHeight;
        const g = dwtBar.getContext("2d");
        g.fillStyle = state.palette.bg; g.fillRect(0, 0, dwtBar.width, dwtBar.height);
        const frac = Math.min(1, lastUs / 2000);
        g.fillStyle = lastUs < 500 ? state.palette.pass : lastUs < 1200 ? state.palette.caution : state.palette.fault;
        g.fillRect(0, 0, dwtBar.width * frac, dwtBar.height);
      }
      if (window.MC02Ui.updateMatrixBar) {
        const peakUs = tlm ? Number(tlm.infer_max_us || 0) : 0;
        window.MC02Ui.updateMatrixBar("mb-dwt", lastUs / 2000, {
          warnFrac: 0.75,
          dangerFrac: 0.92,
          peakFrac: peakUs / 2000,
        });
        put("mb-dwt-lbl", lastUs ? `${lastUs} / peak ${peakUs} us` : "-- us");
      }

      // Live Stage-0 3-state flat-floor readiness card & battery check
      if (window.MC02Ui.classifyStage0Readiness) {
        const pIdx = window.MC02Ui.resolveActiveProfileIdx(state);
        const s0Active = window.MC02Ui.resolveStage0Active(state, pIdx);
        const s0 = window.MC02Ui.classifyStage0Readiness(tlm && !st.is_stale ? tlm : null, s0Active, pIdx, state.lastSafeProfile);
        const s0Card = $("s0-card");
        if (s0Card) {
          s0Card.className = s0.state === "crouch_direct"
            ? "stage0-card state-crouch well stack"
            : (s0.state === "stage0_ready" ? "stage0-card state-stage0 well stack" : (s0.state === "blocked" ? "stage0-card state-blocked well stack" : "stage0-card well stack"));
        }
        const s0b = $("s0-state-badge");
        if (s0b) {
          s0b.textContent = s0.label;
          s0b.className = `badge${s0.badgeCls ? ` ${s0.badgeCls}` : ""}`;
        }
        const pLbl = pIdx < 0 ? "CUSTOM" : `P${pIdx}`;
        const lp = state.lastSafeProfile;
        const liveTxt = lp && lp.ok
          ? ` · LIVE 0x18 ${Number(lp.hw_hip_limit_nm).toFixed(1)}/${Number(lp.hw_wheel_limit_nm).toFixed(2)}Nm · ${Number(lp.start_tilt_deg).toFixed(0)}°/${Number(lp.run_tilt_deg).toFixed(0)}°`
          : "";
        put("s0-mode-chip", `${pLbl} · Stage-0 ${s0Active ? `ON (|q|<1.30 / (-1.28,+1.06) / ≤${s0.limits.max_tilt_deg.toFixed(0)}°)` : `OFF (|q|<0.80 / (-1.16,+1.06) / ≤${s0.limits.max_tilt_deg.toFixed(0)}°)`}${liveTxt}`);
        const s0BatV = ext?.battery_v != null ? Number(ext.battery_v) : (state.wpm?.sample?.voltage_v != null ? Number(state.wpm.sample.voltage_v) : null);
        const s0Bat = $("s0-bat-chip");
        if (s0Bat) {
          s0Bat.textContent = s0BatV == null ? "BAT -- (建議 ≥23V)" : `BAT ${s0BatV.toFixed(2)}V ${s0BatV >= 23.0 ? "OK" : "(建議 ≥23V)"}`;
          s0Bat.className = s0BatV == null ? "badge outline" : (s0BatV >= 23.0 ? "badge" : "badge warn");
        }
        const badSet = new Set(s0.violatingAxes || []);
        const sm = s0.metrics;
        const setAxis = (id, txt, cls) => {
          const el = $(id);
          if (el) {
            if (el.textContent !== txt) el.textContent = txt;
            el.className = cls;
          }
        };
        setAxis("s0-val-q", sm ? `${sm.max_q.toFixed(3)} rad` : "--", !sm ? "" : (badSet.has("q") ? "failText" : "passText"));
        setAxis("s0-val-diff", sm ? `${sm.diff_l.toFixed(2)}/${sm.diff_r.toFixed(2)}` : "--", !sm ? "" : ((badSet.has("diff_l") || badSet.has("diff_r")) ? "failText" : "passText"));
        setAxis("s0-val-upz", sm ? `${sm.up_z.toFixed(3)} (${sm.tilt_deg.toFixed(1)}°)` : "--", !sm ? "" : (badSet.has("tilt") ? "failText" : "passText"));
        put("s0-val-fold", sm ? `${sm.fold_l.toFixed(2)}/${sm.fold_r.toFixed(2)}` : "--");
        put("s0-val-swing", sm ? `${sm.swing_l.toFixed(2)}/${sm.swing_r.toFixed(2)}` : "--");
        put("s0-val-asym", sm ? `${sm.asym.toFixed(3)}` : "--");
        const s0d = $("s0-detail");
        if (s0d) {
          const txt = s0.state === "blocked"
            ? `超限軸: ${s0.violations.join(" | ")}`
            : (s0.ready
              ? (s0.state === "crouch_direct" ? "當前已處於蹲姿窗口，啟動後將跳過 Stage-0 直接起立。" : "平地免墊啟動就緒：可直接從垂直小腿 / 未墊車尾狀態啟動 Stage-0 -> RL。")
              : "等待新鮮 0x82 遙測以評估平地起立就緒狀態。");
          if (s0d.textContent !== txt) s0d.textContent = txt;
          s0d.className = s0.state === "blocked" ? "failText" : (s0.ready ? "passText" : "");
        }
        const s0f = $("s0-fault-note");
        if (s0f) {
          s0f.hidden = !s0.historicalFaultCleared;
          if (s0.historicalFaultCleared) {
            const strongEl = s0f.querySelector("strong");
            if (strongEl) strongEl.textContent = s0.faultNotice || window.MC02Ui.HISTORICAL_FAULT5_CLEARED_MSG;
          }
        }
        if (window.MC02Ui.evaluateTeleopReadiness) {
          const teleopRes = window.MC02Ui.evaluateTeleopReadiness(tlm && !st.is_stale ? tlm : null, {
            connected: Boolean(st.link_connected),
            fresh: Boolean(tlm && !st.is_stale),
            stage0Active: s0Active,
            profileIdx: pIdx,
            liveProfile: state.lastSafeProfile,
            knownOffsetsMrad: state.lastHipOffsetsMrad,
          });
          const tb = $("teleop-state-badge");
          if (tb) {
            tb.textContent = teleopRes.armed ? (teleopRes.hw_enabled ? "TELEOP ACTIVE" : "TELEOP STANDBY") : (teleopRes.ready ? "READY FOR 0x0C" : "WAIT / BLOCKED");
            tb.className = "badge " + (teleopRes.armed ? (teleopRes.hw_enabled ? "" : "warn") : (teleopRes.ready ? "" : "fail"));
          }
          const ds5b = $("teleop-ds5-badge");
          if (ds5b) {
            ds5b.hidden = !teleopRes.ds5_warning;
            ds5b.textContent = window.MC02Ui.TELEOP_DS5_WARNING_MSG;
          }
          const limNow = window.MC02Ui.clampTeleopLimits(state.uiMaxVx, state.uiMaxWz, state.uiMaxDz);
          put("teleop-lim-chip", `0x0B: vx≤${limNow.max_vx.toFixed(2)} / wz≤${limNow.max_wz.toFixed(2)} / dz≤${limNow.max_dz.toFixed(2)}`);
          const banner = $("teleop-live-banner");
          if (banner) {
            banner.hidden = !teleopRes.armed;
            if (teleopRes.armed) {
              banner.className = "teleop-banner" + (teleopRes.hw_enabled ? " active" : "");
              banner.textContent = teleopRes.banner_text || window.MC02Ui.TELEOP_BANNER_STANDBY_MSG;
            }
          }
          const cta = $("teleop-cta-btn");
          if (cta) {
            const wantAct = teleopRes.armed ? "teleop-exit" : "teleop-enter";
            if (cta.dataset.act !== wantAct) cta.dataset.act = wantAct;
            cta.className = (teleopRes.armed ? "danger" : "primary") + " teleop-hero-btn";
            const wantTxt = teleopRes.armed ? "退出遥控 / 急停 [0x0C=0]" : "一键进入遥控模式 [0x0C]";
            if (cta.textContent !== wantTxt) cta.textContent = wantTxt;
          }
          const estopHintNow = Boolean(
            !teleopRes.armed && (
              st.estop_latched_hint
              || (!teleopRes.hw_enabled && Number(tlm?.rl_fault || 0) === 16)
            )
          );
          const estopCallout = $("teleop-estop-callout");
          if (estopCallout) estopCallout.hidden = !estopHintNow;
          const ds5InfoP = resolveDs5AlertState();
          const lowBox = $("teleop-ds5-lowbat-box");
          if (lowBox) {
            lowBox.hidden = !ds5InfoP.lowBat;
            if (ds5InfoP.lowBat) {
              put("teleop-ds5-lowbat-msg", ds5InfoP.lowBatMsg);
              put("teleop-ds5-lowbat-hint", ds5InfoP.lowBatHint);
            }
          }
          const dropBox = $("teleop-ds5-drop-box");
          if (dropBox) {
            dropBox.hidden = !ds5InfoP.dropped;
            if (ds5InfoP.dropped) {
              put("teleop-ds5-drop-msg", ds5InfoP.dropBanner);
              put("teleop-ds5-drop-detail", ds5InfoP.dropDetail);
            }
          }
          const clrBtn = $("teleop-clear-estop-btn");
          if (clrBtn) {
            clrBtn.hidden = Boolean(teleopRes.armed);
            clrBtn.className = "teleop-clear-btn" + (estopHintNow ? " caution-btn" : "");
          }
          const rl = $("teleop-readiness-line");
          if (rl) {
            const txt = teleopRes.armed
              ? "已解鎖無線遙控（無限時長），可使用 DS5 Single-Tap L1 起身/急停或點擊上方紅色按鈕退出。"
              : (teleopRes.ready
                ? (teleopRes.fault_notice || "就緒：點擊主按鈕將先下發 0x0B 安全限幅，收到 ACK 後立即下發 0x0C=1 進入無限時長遙控待命。")
                : `未就緒: ${teleopRes.blockers.join(" | ")}`);
            if (rl.textContent !== txt) rl.textContent = txt;
            rl.className = (teleopRes.ready || teleopRes.armed) ? "passText" : "warnText";
          }
        }
      }

      // Round 1 8-item live screening board & passive rl dump
      const dumpPanel = $("pol-rl-dump");
      if (dumpPanel) dumpPanel.innerHTML = formatRlDumpHtml(state.rlDump);

      const wpmObj = state.wpm || st.wpm_pro || {};
      const wpmSag = wpmObj.max_sag_pct ?? wpmObj.sag_pct;
      const scrRows = [];
      if (tlm) {
        const lHz = Number(tlm.loop_hz || 0);
        scrRows.push([`${lHz} Hz`, lHz >= 490 && lHz <= 510 ? "PASS" : (lHz >= 470 && lHz <= 530 ? "WARN" : "FAIL")]);
        const iPeak = Math.max(Number(tlm.infer_last_us || 0), Number(tlm.infer_max_us || 0));
        scrRows.push([`${tlm.infer_last_us}/${tlm.infer_max_us} us`, iPeak >= 2000 ? "FAIL" : iPeak >= 1500 ? "WARN" : "PASS"]);
        const tiltD = Math.max(Math.abs(tlm.roll_deg || 0), Math.abs(tlm.pitch_deg || 0));
        scrRows.push([`${tiltD.toFixed(1)}°`, tiltD >= 14.0 ? "FAIL" : tiltD >= 11.0 ? "WARN" : "PASS"]);
        const mQ = Math.max(...tlm.q_hip_rad.map((v) => Math.abs(v)));
        scrRows.push([`${mQ.toFixed(3)} rad`, mQ >= 0.80 ? "FAIL" : mQ >= 0.78 ? "WARN" : "PASS"]);
        const dL = tlm.q_hip_rad[0] - tlm.q_hip_rad[1];
        const dR = tlm.q_hip_rad[2] - tlm.q_hip_rad[3];
        const dFail = dL <= -1.16 || dL >= 1.06 || dR <= -1.16 || dR >= 1.06;
        const dWarn = dL <= -1.14 || dL >= 1.04 || dR <= -1.14 || dR >= 1.04;
        scrRows.push([`${dL.toFixed(2)} / ${dR.toFixed(2)}`, dFail ? "FAIL" : dWarn ? "WARN" : "PASS"]);
        const sym = Math.max(Math.abs(tlm.q_hip_rad[0] - tlm.q_hip_rad[2]), Math.abs(tlm.q_hip_rad[1] - tlm.q_hip_rad[3]));
        scrRows.push([`${sym.toFixed(3)} rad`, sym >= 0.08 ? "FAIL" : sym >= 0.06 ? "WARN" : "PASS"]);
        const tmpC = Number(tlm.max_motor_temp_c || 0);
        scrRows.push([`${tmpC} °C`, tmpC >= 50 ? "FAIL" : tmpC >= 45 ? "WARN" : "PASS"]);
      } else {
        for (let i = 0; i < 7; i++) scrRows.push(["--", "NA"]);
      }
      scrRows.push([
        wpmSag != null ? `${Number(wpmSag).toFixed(1)}%` : "--",
        wpmSag == null ? "NA" : (wpmSag >= 10.0 ? "FAIL" : wpmSag >= 7.0 ? "WARN" : "PASS"),
      ]);
      scrRows.forEach(([val, res], i) => {
        put("scr-v-" + i, val);
        const sb = $("scr-b-" + i);
        if (sb) {
          sb.textContent = res;
          sb.className = "badge " + (res === "PASS" ? "" : res === "WARN" ? "warn" : res === "FAIL" ? "fail" : "outline");
        }
      });
      const ov = $("scr-overall");
      if (ov) {
        const activeRes = scrRows.map((r) => r[1]).filter((s) => s !== "NA");
        const ovSt = !activeRes.length ? "WAIT" : activeRes.includes("FAIL") ? "FAIL" : activeRes.includes("WARN") ? "WARN" : "PASS";
        ov.textContent = ovSt;
        ov.className = "badge " + (ovSt === "PASS" ? "" : ovSt === "WARN" ? "warn" : ovSt === "FAIL" ? "fail" : "outline");
      }
    } else if (state.tab === 5) {
      const rec = st.recorder || {};
      put("rc-elapsed", window.MC02Ui.fmtClockMs(rec.elapsed_ms));
      put("rc-rows", rec.samples || 0);
      if (rec.active) put("rec-active-rows", `RECORDING · FULL-SESSION CSV (${rec.samples || 0} rows)`);
      put("rc-bytes", window.MC02Ui.fmtBytes(rec.bytes_written));
      put("rc-rate", `${rec.write_hz || 0}Hz / ${window.MC02Ui.fmtBytes(rec.write_bps)}/s`);
      put("rc-free", window.MC02Ui.fmtBytes(rec.free_bytes));
      if (window.MC02Ui.updateMatrixBar) {
        const recFrac = (Number(rec.bytes_written || 0) % (100 * 1024 * 1024)) / (100 * 1024 * 1024);
        window.MC02Ui.updateMatrixBar("mb-rec", rec.active ? Math.max(0.03, recFrac) : (Number(rec.bytes_written || 0) > 0 ? 1 : 0), {
          spot: Boolean(rec.active),
          warnFrac: 0.80,
          dangerFrac: 0.95,
        });
        put("mb-rec-lbl", rec.active ? `REC ${window.MC02Ui.fmtBytes(rec.bytes_written)}` : "IDLE");
      }
    }
  }

  function handleWsMessage(raw) {
    let msg;
    try { msg = JSON.parse(raw); } catch (_) { return; }
    const type = msg.type;

    if (type === "init") {
      state.status = msg.status || {};
      state.tlm = msg.tlm;
      state.ext = msg.ext;
      state.leftLeg = msg.left_leg;
      state.rightLeg = msg.right_leg;
      state.bridge = msg.bridge;
      state.presets = msg.presets || [];
      state.standupModes = msg.standup_modes || [];
      state.groundProfiles = msg.ground_profiles || [];
      state.screeningThresholds = msg.screening_thresholds || {};
      state.stage0Specs = msg.stage0_specs || {};
      state.v63Specs = msg.v63_specs || {};
      if (msg.last_preflight) state.lastPreflight = msg.last_preflight;
      if (msg.last_safe_profile) {
        state.lastSafeProfile = msg.last_safe_profile;
        if (Number.isInteger(Number(msg.last_safe_profile.profile_idx))) {
          state.uiProfileIdx = Number(msg.last_safe_profile.profile_idx);
        }
      }
      if (msg.last_buzzer) state.lastBuzzer = msg.last_buzzer;
      if (msg.last_precrouch) {
        state.lastPrecrouch = msg.last_precrouch;
        if (msg.last_precrouch.supported) {
          state.precrouchDraft = {
            ramp_ms: Number(msg.last_precrouch.ramp_ms || 1200),
            max_tau_cnm: Number(msg.last_precrouch.max_tau_cnm || 1400),
            ff_scale_pct: Number(msg.last_precrouch.ff_scale_pct ?? 45),
            timeout_ms: Number(msg.last_precrouch.timeout_ms || 3000),
          };
        }
      }
      if (msg.last_hip_comp && typeof msg.last_hip_comp === "object") {
        state.hipComp = { ...msg.last_hip_comp };
        const edRec = state.hipComp[String(state.hipCompEditIdx)];
        if (edRec && edRec.ok) {
          state.hipCompDraft = {
            kp_scale_pct: Number(edRec.kp_scale_pct),
            ff_scale_pct: Number(edRec.ff_scale_pct),
            coulomb_cnm: Number(edRec.coulomb_cnm),
            max_tau_cnm: Number(edRec.max_tau_cnm),
          };
        }
      }
      if (msg.last_wheel_tune) {
        state.lastWheelTune = msg.last_wheel_tune;
        if (msg.last_wheel_tune.supported) {
          state.wheelTuneDraft = {
            wheel_gain_pct: Number(msg.last_wheel_tune.wheel_gain_pct ?? 0),
            dqw_obs_scale_pct: Number(msg.last_wheel_tune.dqw_obs_scale_pct ?? 100),
            fir_alpha_pct: Number(msg.last_wheel_tune.fir_alpha_pct ?? 100),
            pitch_bias_cdeg: Number(msg.last_wheel_tune.pitch_bias_cdeg ?? 0),
          };
        }
      }
      if (Array.isArray(msg.last_teleop_limits) && msg.last_teleop_limits.length === 3) {
        const cl = window.MC02Ui.clampTeleopLimits(msg.last_teleop_limits[0], msg.last_teleop_limits[1], msg.last_teleop_limits[2]);
        state.uiMaxVx = cl.max_vx;
        state.uiMaxWz = cl.max_wz;
        state.uiMaxDz = cl.max_dz;
      }
      if (Array.isArray(msg.last_hip_offsets_mrad)) state.lastHipOffsetsMrad = msg.last_hip_offsets_mrad.slice(0, 4);
      if (msg.last_hip_zero_ack) state.lastHipZeroAck = msg.last_hip_zero_ack;
      if (msg.pico_version) state.picoVersion = msg.pico_version;
      state.rlDump = msg.rl_dump || msg.status?.rl_dump || null;
      if (!msg.last_safe_profile && /^p[0-5]$/.test(String(state.rlDump?.profile || ""))) {
        state.uiProfileIdx = Number(String(state.rlDump.profile).slice(1));
      }
      state.serialPorts = msg.serial_ports || [];
      state.wpm = msg.wpm_pro || state.status.wpm_pro || null;
      if (state.wpm?.url && !state.wpmUrlInput) state.wpmUrlInput = state.wpm.url;
      if (state.wpm?.poll_hz) state.wpmHzInput = state.wpm.poll_hz;
      if (typeof state.status.last_standup_mode === "number") {
        state.uiStandupMode = state.status.last_standup_mode;
        state.uiRouteMode = state.uiStandupMode === 4 ? "legacy" : (state.uiStandupMode === 1 || state.uiStandupMode === 3 ? "lqr" : "unified");
      }
      if (!state.keymapDraft && msg.keymap) state.keymapDraft = structuredClone(msg.keymap);
      if (state.status.pico_host) state.picoHostInput = state.status.pico_host;
      if (state.status.pico_port) state.picoPortInput = state.status.pico_port;
      if (state.status.serial_port) state.serialPortInput = state.status.serial_port;
      if (state.status.link_mode && state.status.link_mode !== "disconnected") {
        state.uiLinkMode = state.status.link_mode;
      }
      state.cliEvents = msg.cli_events || [];
      state.cliBuses = msg.cli_buses || [];
      renderActiveTab(true);
    } else if (type === "tlm") {
      const hadExt = Boolean(state.ext);
      state.tlm = msg.tlm;
      state.ext = msg.ext;
      state.leftLeg = msg.left_leg;
      state.rightLeg = msg.right_leg;
      state.packetSeq = (state.packetSeq + 1) & 0xFFFF;
      state.scope.pushSample(msg.tlm, msg.ext);
      if (hadExt !== Boolean(msg.ext) && (state.tab === 0 || state.tab === 4)) {
        renderActiveTab(true);
      }
      if (msg.ext && state.tab !== 4) {
        state.uiStandupMode = msg.ext.standup_mode;
        state.uiRouteMode = msg.ext.standup_mode === 4 ? "legacy" : (msg.ext.standup_mode === 1 || msg.ext.standup_mode === 3 ? "lqr" : "unified");
        state.uiGimbalHold = msg.ext.is_gimbal_hold_active;
        state.uiChassisMode = msg.ext.chassis_mode;
      }
    } else if (type === "wpm") {
      state.wpm = msg.data || null;
      if (state.wpm && state.status) state.status.wpm_pro = state.wpm;
      if (state.wpm?.url && !state.wpmUrlInput) {
        state.wpmUrlInput = state.wpm.url;
        const inp = $("inp-wpm-url");
        if (inp && document.activeElement !== inp) inp.value = state.wpm.url;
      }
    } else if (type === "bridge") {
      state.bridge = msg.data;
      if (state.captureActionIdx >= 0 && msg.data && msg.data.buttons) {
        const idx = state.captureActionIdx;
        state.captureActionIdx = -1;
        state.keymapDraft.actionMasks[idx] = msg.data.buttons;
        state.keymapDirty = true;
        showAckBanner(`已抓包綁定 ${window.MC02Keymap.ROBOT_ACTIONS[idx].label} <- ${window.MC02Keymap.formatButtonMask(msg.data.buttons)}`, true);
        if (state.tab === 1) renderActiveTab(true);
      }
    } else if (type === "cli") {
      if (Array.isArray(msg.events)) {
        state.cliEvents.push(...msg.events);
        if (state.cliEvents.length > 2000) state.cliEvents.splice(0, state.cliEvents.length - 2000);
      }
      if (Array.isArray(msg.buses)) state.cliBuses = msg.buses;
      if (msg.rl_dump !== undefined) state.rlDump = msg.rl_dump;
      if (state.status) state.status.cli_stats = msg.stats || state.status.cli_stats;
      if (state.tab === 5) renderCliTerminal();
    } else if (type === "cli_reset") {
      state.cliEvents = [];
      state.cliBuses = msg.buses || [];
      if (state.tab === 5) renderCliTerminal();
    } else if (type === "ack") {
      const a = msg.data || {};
      const rtt = a.rtt_ms != null ? ` (${a.rtt_ms} ms)` : "";
      const detail = a.detail_message ? ` // ${a.detail_message}` : "";
      if (!a.silent_sync) {
        showAckBanner(`[${a.cmd_name || "CMD"}] ${a.status_message || ""}${detail}${rtt}`, Boolean(a.ok || a.graceful_fallback));
      }
      if (a.ok && a.cmd_id === 0x0E && Array.isArray(a.result_i16)) {
        state.benchText = `${a.result_i16[0]}/${a.result_i16[1]}/${a.result_i16[2]} us`;
        if (state.tab === 4) put("dwt-bench", state.benchText);
      } else if (a.ok && a.cmd_id === 0x0F && Array.isArray(a.result_i16)) {
        state.uiStandupMode = Number(a.result_i16[0] || 0);
        state.uiRouteMode = state.uiStandupMode === 4 ? "legacy" : (state.uiStandupMode === 1 || state.uiStandupMode === 3 ? "lqr" : "unified");
        if (state.tab === 4) renderActiveTab(true);
      } else if (a.ok && a.cmd_id === 0x09 && Array.isArray(a.result_i16)) {
        state.uiStandupMode = Number(a.result_i16[2] || 0);
        state.uiRouteMode = state.uiStandupMode === 4 ? "legacy" : (state.uiStandupMode === 1 || state.uiStandupMode === 3 ? "lqr" : "unified");
        if (state.tab === 4) renderActiveTab(true);
      } else if (a.cmd_id === 0x17) {
        if (a.preflight) {
          state.lastPreflight = a.preflight;
          state.lastPreflightMonoMs = performance.now();
        } else {
          state.lastPreflight = {
            passed: false,
            config_version: null,
            nonce: a.detail_u32 || 0,
            reserved_u32: a.reserved_u32 ?? 0,
            detail: a.detail_message || a.status_message || "0x17 預檢拒絕",
          };
          state.lastPreflightMonoMs = 0;
        }
        if (state.tab === 2 || state.tab === 4) renderActiveTab(true);
      } else if (a.cmd_id === 0x14 || a.cmd_id === 0x12) {
        state.lastZeroEcho = `${a.ts || ""} [0x${Number(a.cmd_id).toString(16).toUpperCase()}] status=${a.status} ${a.status_message}${detail}${rtt}`;
        if (state.tab === 2) put("v63-zero-echo", state.lastZeroEcho);
      } else if (a.cmd_id === 0x13 || a.cmd_id === 0x15 || a.cmd_id === 0x16) {
        state.lastDiagEcho = `${a.ts || ""} [0x${Number(a.cmd_id).toString(16).toUpperCase()}] status=${a.status} ${a.status_message}${detail}${rtt}`;
        if (state.tab === 2) put("v63-diag-echo", state.lastDiagEcho);
      } else if (a.cmd_id === 0x18) {
        if (a.probe_ignored) {
          // Pre-Run19A firmware rejected 0x18(0xFF) read-only query; ignore gracefully
        } else if (a.ok && a.safe_profile) {
          state.lastSafeProfile = a.safe_profile;
          state.uiProfileIdx = Number(a.safe_profile.profile_idx);
          if (state.lastPrecrouch && state.lastPrecrouch.supported && state.uiProfileIdx >= 0) {
            state.lastPrecrouch = { ...state.lastPrecrouch, enabled: state.uiProfileIdx !== 1 };
          }
          state.uiStandupMode = Number(a.safe_profile.standup_mode || 0);
          state.uiRouteMode = state.uiStandupMode === 4 ? "legacy" : (state.uiStandupMode === 1 || state.uiStandupMode === 3 ? "lqr" : "unified");
          if (state.tab === 4) renderActiveTab(true);
        }
      } else if (a.ok && a.cmd_id === 0x19 && a.buzzer) {
        state.lastBuzzer = a.buzzer;
        if (state.tab === 4) renderActiveTab(true);
      } else if (a.cmd_id === 0x1A && a.precrouch) {
        state.lastPrecrouch = a.precrouch;
        if (a.precrouch.supported) {
          state.precrouchDraft = {
            ramp_ms: Number(a.precrouch.ramp_ms || 1200),
            max_tau_cnm: Number(a.precrouch.max_tau_cnm || 1400),
            ff_scale_pct: Number(a.precrouch.ff_scale_pct ?? 45),
            timeout_ms: Number(a.precrouch.timeout_ms || 3000),
          };
        }
        if (state.tab === 4) renderActiveTab(true);
      } else if (a.cmd_id === 0x1B && a.wheel_tune) {
        state.lastWheelTune = a.wheel_tune;
        if (a.wheel_tune.supported && a.wheel_tune.ok) {
          state.wheelTuneDraft = {
            wheel_gain_pct: Number(a.wheel_tune.wheel_gain_pct ?? 0),
            dqw_obs_scale_pct: Number(a.wheel_tune.dqw_obs_scale_pct ?? 100),
            fir_alpha_pct: Number(a.wheel_tune.fir_alpha_pct ?? 100),
            pitch_bias_cdeg: Number(a.wheel_tune.pitch_bias_cdeg ?? 0),
          };
        }
        if (state.tab === 4) renderActiveTab(true);
      } else if (a.cmd_id === 0x02 && a.ping_sensors && a.ok) {
        state.lastHipOffsetsMrad = a.ping_sensors.offsets_mrad.slice(0, 4);
        state.lastWrapEcho = `${a.ts || ""} [0x02] ${a.detail_message || "OK"}`;
        if (state.tab === 2) put("v63-wrap-echo", state.lastWrapEcho);
      } else if (a.cmd_id === 0x07 && a.hip_zero_custom && a.ok) {
        state.lastHipOffsetsMrad = a.hip_zero_custom.offsets_mrad.slice(0, 4);
        state.lastHipZeroAck = a.hip_zero_custom;
        state.lastWrapEcho = `${a.ts || ""} [0x07] ${a.detail_message || a.hip_zero_custom.flash_label}`;
        if (state.tab === 2) put("v63-wrap-echo", state.lastWrapEcho);
      } else if (a.cmd_id === 0x1F && a.hip_comp && a.ok) {
        const hidx = Number(a.hip_comp.hip_idx);
        state.hipComp[String(hidx)] = a.hip_comp;
        if (hidx === Number(state.hipCompEditIdx)) {
          state.hipCompDraft = {
            kp_scale_pct: Number(a.hip_comp.kp_scale_pct),
            ff_scale_pct: Number(a.hip_comp.ff_scale_pct),
            coulomb_cnm: Number(a.hip_comp.coulomb_cnm),
            max_tau_cnm: Number(a.hip_comp.max_tau_cnm),
          };
        }
        if (state.tab === 4) renderActiveTab(true);
      } else if (a.ok && a.cmd_id === 0x25 && a.pico_version) {
        state.picoVersion = a.pico_version;
        if (state.tab === 0) renderActiveTab(true);
      }
    } else if (type === "keymap") {
      if (msg.data) {
        state.keymapDraft = structuredClone(msg.data);
        state.keymapDirty = false;
        showAckBanner(`已從 Pico 同步鍵位: ${msg.data.name} (#${msg.data.hashHex})`, true);
        if (state.tab === 1) renderActiveTab(true);
      }
    } else if (type === "status") {
      const prev = state.status || {};
      const next = msg.data || {};
      const prevRec = prev.recorder?.active;
      const prevSessSig = (prev.recorder?.sessions || []).map((s) => `${s.id}:${s.active ? 1 : 0}`).join("|");
      const nextSessSig = (next.recorder?.sessions || []).map((s) => `${s.id}:${s.active ? 1 : 0}`).join("|");
      const prevBr = JSON.stringify(prev.bridges || {});
      const nextBr = JSON.stringify(next.bridges || {});
      const prevMode = prev.link_mode;
      const prevConn = prev.link_connected;
      state.status = next;
      const nextIds = new Set((next.recorder?.sessions || []).map((s) => s.id));
      if (state.renamingSessionId && !nextIds.has(state.renamingSessionId)) {
        state.renamingSessionId = null;
        state.renameDraft = "";
        state.renameError = "";
      }
      if (state.quickRenameId && !nextIds.has(state.quickRenameId)) {
        state.quickRenameId = null;
        state.quickRenameDraft = "";
        state.quickRenameError = "";
      }
      if (next.wpm_pro) {
        state.wpm = next.wpm_pro;
        if (next.wpm_pro.url && (!state.wpmUrlInput || next.wpm_pro.connected)) {
          state.wpmUrlInput = next.wpm_pro.url;
        }
      }
      if (state.tab === 0 && (
        prevMode !== next.link_mode
        || prevConn !== next.link_connected
        || prev.link_message !== next.link_message
        || Boolean(prev.wpm_pro?.enabled) !== Boolean(next.wpm_pro?.enabled)
        || Boolean(prev.wpm_pro?.discovering) !== Boolean(next.wpm_pro?.discovering)
      )) {
        const activeTag = document.activeElement?.tagName;
        if (activeTag !== "INPUT" && activeTag !== "SELECT") {
          renderActiveTab(true);
        }
      } else if (state.tab === 5 && (prevRec !== next.recorder?.active || prevSessSig !== nextSessSig || prevBr !== nextBr)) {
        const activeTag = document.activeElement?.tagName;
        if (activeTag !== "INPUT" && activeTag !== "SELECT") {
          renderActiveTab(true);
        }
      }
    } else if (type === "recorder_stopped") {
      const d = msg.data || {};
      if (d.recorder && state.status) state.status.recorder = d.recorder;
      if (d.manual && d.id) {
        state.quickRenameId = d.id;
        state.quickRenameDraft = d.id;
        state.quickRenameError = "";
        state.renamingSessionId = null;
        state.renameDraft = "";
        state.renameError = "";
        if (state.tab === 5) {
          renderActiveTab(true);
          focusRenameInput("rec-quick-rename-input");
        }
      }
    } else if (type === "rename_session_result") {
      const r = msg.data || {};
      if (r.recorder && state.status) state.status.recorder = r.recorder;
      if (r.ok) {
        state.renamingSessionId = null;
        state.renameDraft = "";
        state.renameError = "";
        state.quickRenameId = null;
        state.quickRenameDraft = "";
        state.quickRenameError = "";
        state.pendingDel = null;
        state.renameSource = null;
        showAckBanner(`[REC] ${r.message || "已重新命名"}`, true);
        if (state.tab === 5) renderActiveTab(true);
      } else {
        const errMsg = r.message || "重新命名失敗";
        if (state.renameSource === "quick" && state.quickRenameId === r.old_id) {
          state.quickRenameError = errMsg;
          updateRenameHint("quick");
        } else {
          state.renameError = errMsg;
          updateRenameHint("inline");
        }
        showAckBanner(`[REC] ${errMsg}`, false);
      }
    } else if (type === "teleop_result") {
      const r = msg.data || {};
      state.lastTeleopEcho = r.message || (r.ok ? "0x0B→0x0C 完成" : "0x0B→0x0C 失敗");
      if (Array.isArray(r.limits) && r.limits.length === 3) {
        const cl = window.MC02Ui.clampTeleopLimits(r.limits[0], r.limits[1], r.limits[2]);
        state.uiMaxVx = cl.max_vx;
        state.uiMaxWz = cl.max_wz;
        state.uiMaxDz = cl.max_dz;
      }
      showAckBanner(`[TELEOP] ${state.lastTeleopEcho}`, Boolean(r.ok));
      if (state.tab === 4) {
        put("teleop-echo", state.lastTeleopEcho);
        paintDynamic();
      }
    } else if (type === "hip_wrap_result") {
      const r = msg.data || {};
      state.lastWrapEcho = r.message || (r.ok ? "0x02→0x07 完成" : "0x02→0x07 失敗");
      if (Array.isArray(r.applied_offsets_mrad)) state.lastHipOffsetsMrad = r.applied_offsets_mrad.slice(0, 4);
      else if (Array.isArray(r.base_offsets_mrad)) state.lastHipOffsetsMrad = r.base_offsets_mrad.slice(0, 4);
      state.pendingWrapRecover = false;
      clearTimeout(state.wrapConfirmTimer);
      showAckBanner(`[0x02→0x07] ${state.lastWrapEcho}`, Boolean(r.ok));
      if (state.tab === 2) put("v63-wrap-echo", state.lastWrapEcho);
      paintWrapCardsAndPreview();
    } else if (type === "serial_ports") {
      state.serialPorts = msg.ports || [];
      if (state.status) state.status.pyserial_available = Boolean(msg.pyserial);
      if (state.tab === 0) renderActiveTab(true);
    }
  }

  function connectWs() {
    const proto = location.protocol === "https:" ? "wss:" : "ws:";
    const ws = new WebSocket(`${proto}//${location.host}/ws`);
    state.ws = ws;
    ws.onopen = () => {
      state.wsConnected = true;
      state.wsRetryMs = 500;
    };
    ws.onmessage = (e) => handleWsMessage(e.data);
    ws.onclose = () => {
      state.wsConnected = false;
      setTimeout(connectWs, state.wsRetryMs);
      state.wsRetryMs = Math.min(4000, state.wsRetryMs * 1.5);
    };
  }

  function focusRenameInput(id) {
    setTimeout(() => {
      const inp = $(id);
      if (inp) {
        inp.focus();
        if (typeof inp.select === "function") inp.select();
      }
    }, 0);
  }

  function updateRenameHint(mode) {
    const isQuick = mode === "quick";
    const targetId = isQuick ? state.quickRenameId : state.renamingSessionId;
    const draft = isQuick ? state.quickRenameDraft : state.renameDraft;
    const serverErr = isQuick ? state.quickRenameError : state.renameError;
    const hintEl = $(isQuick ? "rec-quick-rename-hint" : "rec-rename-hint");
    const saveBtn = $(isQuick ? "rec-quick-save-btn" : "rec-rename-save-btn");
    const existingIds = (state.status?.recorder?.sessions || []).map((s) => String(s.id || ""));
    const res = window.MC02Ui.validateSessionName(draft, existingIds, targetId);
    const errText = serverErr || (!res.ok ? res.error : "");
    if (hintEl) {
      hintEl.className = `rec-rename-hint ${errText ? "err" : "ok"}`;
      hintEl.textContent = errText
        ? errText
        : (res.sanitized !== String(draft || "").trim()
          ? `將儲存為: ${res.sanitized}`
          : `可用名稱: ${res.sanitized}（支援中文、空白、-、_）`);
    }
    if (saveBtn) saveBtn.disabled = !res.ok;
    return res;
  }

  function handleAction(actStr) {
    beepClick();
    const colon = actStr.indexOf(":");
    const act = colon >= 0 ? actStr.slice(0, colon) : actStr;
    const arg = colon >= 0 ? actStr.slice(colon + 1) : "";

    switch (act) {
      case "tab":
        state.tab = Number(arg);
        state.captureActionIdx = -1;
        renderActiveTab(false);
        return;
      case "theme":
        state.daylight = arg === "1";
        localStorage.setItem("mc02_daylight", state.daylight ? "1" : "0");
        renderActiveTab(true);
        return;
      case "theme-toggle":
        state.daylight = !state.daylight;
        localStorage.setItem("mc02_daylight", state.daylight ? "1" : "0");
        renderActiveTab(true);
        return;
      case "hud":
        state.hudHz = Number(arg) === 20 ? 20 : 50;
        localStorage.setItem("mc02_hud_hz", String(state.hudHz));
        renderActiveTab(true);
        return;
      case "toggle-sound":
        state.sound = !state.sound;
        localStorage.setItem("mc02_sound", state.sound ? "1" : "0");
        renderActiveTab(true);
        return;
      case "link-mode":
        state.uiLinkMode = arg;
        renderActiveTab(true);
        return;
      case "connect-link":
        sendWs({
          type: "connect",
          mode: state.uiLinkMode,
          host: state.picoHostInput,
          port: Number(state.picoPortInput),
          serial_port: state.serialPortInput,
          baud: Number(state.serialBaudInput),
        });
        return;
      case "disconnect-link":
        sendWs({ type: "disconnect" });
        return;
      case "refresh-serial":
        sendWs({ type: "refresh_serial" });
        return;
      case "demo-scen":
        state.demoScenario = arg;
        sendWs({ type: "demo_scenario", scenario: arg });
        renderActiveTab(true);
        return;
      case "pico-mac-lock":
        sendWs({ type: "cmd", cmd_id: 0x21, arg_u8: Number(arg) });
        return;
      case "pico-forget-bt":
        sendWs({ type: "cmd", cmd_id: 0x22 });
        return;
      case "pico-led-test":
        sendWs({
          type: "cmd",
          cmd_id: 0x20,
          arg_i16: [
            Number($("led-r")?.value || 0),
            Number($("led-g")?.value || 0),
            Number($("led-b")?.value || 0),
            Number($("led-rumble")?.value || 0),
          ],
        });
        return;
      case "pico-bootsel":
        if (!state.pendingBootsel) {
          state.pendingBootsel = true;
          clearTimeout(state.bootselTimer);
          state.bootselTimer = setTimeout(() => {
            state.pendingBootsel = false;
            if (state.tab === 0) renderActiveTab(true);
          }, 5000);
          showAckBanner("請在 5 秒內再次點擊確認，讓 Pico 2 W 進入 BOOTSEL USB 刷機模式 (0x23/0xB0)", false);
          renderActiveTab(true);
        } else {
          clearTimeout(state.bootselTimer);
          state.pendingBootsel = false;
          sendWs({ type: "cmd", cmd_id: 0x23, arg_u8: 0xB0 });
          renderActiveTab(true);
        }
        return;
      case "pico-get-version":
        sendWs({ type: "pico_get_version" });
        return;
      case "wpm-toggle": {
        const cur = Boolean(state.wpm?.enabled || state.status?.wpm_pro?.enabled);
        state.wpmUrlInput = ($("inp-wpm-url")?.value || state.wpmUrlInput || "").trim();
        state.wpmHzInput = Number($("inp-wpm-hz")?.value || state.wpmHzInput || 2);
        sendWs({
          type: "wpm_config",
          enabled: !cur,
          url: state.wpmUrlInput,
          hz: state.wpmHzInput,
        });
        return;
      }
      case "wpm-discover":
        state.wpmHzInput = Number($("inp-wpm-hz")?.value || state.wpmHzInput || 2);
        sendWs({ type: "wpm_discover", hz: state.wpmHzInput });
        showAckBanner("正在掃描 192.168.4.1 / 192.168.4.100..107 (/api/state)...", true);
        return;
      case "wpm-reset-sag":
        sendWs({ type: "wpm_reset_sag" });
        showAckBanner("已重置 WPM-PRO 匯流排壓降峰值基準", true);
        return;
      case "km-preset": {
        const found = state.presets.find((p) => p.presetId === Number(arg));
        if (found) {
          state.keymapDraft = structuredClone(found);
          state.keymapDirty = false;
          renderActiveTab(true);
        }
        return;
      }
      case "km-pull":
        sendWs({ type: "keymap_get" });
        return;
      case "km-push":
        if (state.keymapDraft) {
          sendWs({ type: "keymap_push", profile: state.keymapDraft, persist: Boolean(state.keymapDraft.persistToFlash) });
          state.keymapDirty = false;
          renderActiveTab(true);
        }
        return;
      case "km-toggle-persist":
        state.keymapDraft.persistToFlash = !state.keymapDraft.persistToFlash;
        state.keymapDirty = true;
        renderActiveTab(true);
        return;
      case "km-toggle-latch":
        state.keymapDraft.deadmanLatchMode = !state.keymapDraft.deadmanLatchMode;
        state.keymapDirty = true;
        renderActiveTab(true);
        return;
      case "km-invert": {
        const i = Number(arg);
        state.keymapDraft.axes[i].invert = !state.keymapDraft.axes[i].invert;
        state.keymapDraft.presetId = 255;
        state.keymapDirty = true;
        renderActiveTab(true);
        return;
      }
      case "km-edit-mask": {
        const i = Number(arg);
        state.editingMaskIdx = state.editingMaskIdx === i ? -1 : i;
        renderActiveTab(true);
        return;
      }
      case "km-capture": {
        const i = Number(arg);
        state.captureActionIdx = state.captureActionIdx === i ? -1 : i;
        renderActiveTab(true);
        return;
      }
      case "km-export":
        state.kmJsonOpen = true;
        state.kmJsonText = JSON.stringify(state.keymapDraft, null, 2);
        renderActiveTab(true);
        return;
      case "km-import-toggle":
        state.kmJsonOpen = !state.kmJsonOpen;
        renderActiveTab(true);
        return;
      case "km-import-apply":
        try {
          const obj = JSON.parse($("km-json-text")?.value || "{}");
          fetch("/api/keymap/validate", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify(obj),
          })
            .then((r) => r.json())
            .then((res) => {
              if (!res.ok) throw new Error(res.error || "格式不符");
              state.keymapDraft = res.profile;
              state.keymapDirty = true;
              state.kmJsonOpen = false;
              showAckBanner("已匯入鍵位配置，請檢查後點擊下發至 Pico", true);
              renderActiveTab(true);
            })
            .catch((e) => showAckBanner("匯入失敗: " + e.message, false));
        } catch (e) {
          showAckBanner("JSON 解析失敗: " + e.message, false);
        }
        return;
      case "cad-cam":
        state.cadCam = arg;
        state.cad.setCameraPreset(arg);
        renderActiveTab(true);
        return;
      case "cad-tare":
        state.cadTare = arg;
        state.cad.setTare(arg, state.tlm);
        renderActiveTab(true);
        return;
      case "guide-reload":
        ensureGuideLoaded(true);
        return;
      case "guide-clip":
        if (state.guide.clips[arg] && state.guide.clips[arg].length) {
          state.guide.clip = arg;
          state.guide.frameIdx = 0;
          state.guide.playing = false;
          state.guide.activePreview = true;
          applyGuideFrame(false);
          renderActiveTab(true);
        }
        return;
      case "guide-play": {
        const g = state.guide;
        const rows = g.clips[g.clip] || [];
        if (!rows.length) return;
        g.activePreview = true;
        if (!g.playing) {
          if (g.frameIdx >= rows.length - 1) g.frameIdx = 0;
          g.playStartMs = performance.now();
          g.playStartFrameT = Number(rows[g.frameIdx][0] || 0);
          g.playing = true;
        } else {
          g.playing = false;
        }
        applyGuideFrame(false);
        renderActiveTab(true);
        return;
      }
      case "guide-replay": {
        const g = state.guide;
        const rows = g.clips[g.clip] || [];
        if (!rows.length) return;
        g.frameIdx = 0;
        g.activePreview = true;
        g.playStartMs = performance.now();
        g.playStartFrameT = Number(rows[0][0] || 0);
        g.playing = true;
        applyGuideFrame(false);
        renderActiveTab(true);
        return;
      }
      case "guide-live":
        state.guide.playing = false;
        state.guide.activePreview = false;
        applyGuideFrame(false);
        renderActiveTab(true);
        return;
      case "guide-ghost":
        state.guide.showGhost = !state.guide.showGhost;
        applyGuideFrame(false);
        renderActiveTab(true);
        return;
      case "hip-ping-sensors":
        sendWs({ type: "ping_sensors" });
        return;
      case "hip-wrap-recover": {
        const wrap = state.lastDetectedWrap;
        if (!wrap || !wrap.detected || !Array.isArray(wrap.adjustments) || !wrap.adjustments.length) {
          showAckBanner("目前無可自動恢復的 9:1 單圈跳變", false);
          return;
        }
        if (!state.pendingWrapRecover) {
          state.pendingWrapRecover = true;
          clearTimeout(state.wrapConfirmTimer);
          state.wrapConfirmTimer = setTimeout(() => {
            state.pendingWrapRecover = false;
            paintWrapCardsAndPreview();
          }, 5000);
          showAckBanner(`請在 5 秒內再次點擊確認執行 0x02→0x07（${window.MC02Ui.HIP_WRAP_SAFETY_CONFIRM_MSG}）`, false);
          paintWrapCardsAndPreview();
        } else {
          clearTimeout(state.wrapConfirmTimer);
          state.pendingWrapRecover = false;
          sendWs({
            type: "recover_hip_wrap",
            adjustments: wrap.adjustments.map((a) => ({ hip_idx: a.hip_idx, remove_turns_m: a.remove_turns_m })),
          });
          paintWrapCardsAndPreview();
        }
        return;
      }
      case "hip-turn-preview": {
        const parts = String(arg).split(":");
        const hipIdx = Number(parts[0]);
        const deltaQTurns = Number(parts[1]);
        if (Number.isInteger(hipIdx) && hipIdx >= 0 && hipIdx <= 3 && (deltaQTurns === -1 || deltaQTurns === 1)) {
          state.manualTurnPreview = { hipIdx, deltaQTurns };
          paintWrapCardsAndPreview();
        }
        return;
      }
      case "hip-turn-apply": {
        const pv = state.manualTurnPreview;
        if (!pv) return;
        state.manualTurnPreview = null;
        sendWs({ type: "adjust_hip_turns", hip_idx: pv.hipIdx, delta_q_turns: pv.deltaQTurns });
        paintWrapCardsAndPreview();
        return;
      }
      case "hip-turn-cancel":
        state.manualTurnPreview = null;
        paintWrapCardsAndPreview();
        return;
      case "v63-zero": {
        const op = Number(arg);
        if (op === 1 || op === 3) {
          if (state.pendingZeroOp !== op) {
            state.pendingZeroOp = op;
            clearTimeout(state.zeroConfirmTimer);
            state.zeroConfirmTimer = setTimeout(() => {
              state.pendingZeroOp = -1;
              if (state.tab === 2) renderActiveTab(true);
            }, 5000);
            showAckBanner(`請在 5 秒內再次點擊確認執行 0x14 op=${op} 寫入 RAM（保持機器人靜止垂直對齊）`, false);
            renderActiveTab(true);
            return;
          }
          clearTimeout(state.zeroConfirmTimer);
          state.pendingZeroOp = -1;
        }
        sendWs({ type: "zero_measured", op });
        if (state.tab === 2) renderActiveTab(true);
        return;
      }
      case "v63-preflight":
        sendWs({ type: "stand_preflight" });
        return;
      case "v63-hip-diag": {
        const sub = Number($("v63-diag-sub")?.value ?? state.guide.diagSubcode ?? 0);
        state.guide.diagSubcode = sub;
        sendWs({ type: "hip_diag", subcode: sub });
        return;
      }
      case "v63-clear-hip": {
        const idx = Number($("v63-clr-hip")?.value ?? state.guide.clearHipIdx ?? 255);
        state.guide.clearHipIdx = idx;
        sendWs({ type: "clear_hip_error", hip_index: idx });
        return;
      }
      case "v63-idle-poll": {
        const dur = Number($("v63-poll-dur")?.value ?? state.guide.pollDurMs ?? 5000);
        const itv = Number($("v63-poll-int")?.value ?? state.guide.pollIntMs ?? 200);
        state.guide.pollDurMs = dur;
        state.guide.pollIntMs = itv;
        sendWs({
          type: "idle_hip_poll",
          mask: state.guide.pollMask & 0x0F,
          duration_ms: dur,
          interval_ms: itv,
        });
        return;
      }
      case "sc-group":
        state.scope.groupIdx = Number(arg);
        state.scope.mutedMask = 0;
        renderActiveTab(true);
        return;
      case "sc-win":
        state.scope.windowSec = Number(arg);
        renderActiveTab(true);
        return;
      case "sc-autoscale":
        state.scope.autoScale = !state.scope.autoScale;
        renderActiveTab(true);
        return;
      case "sc-ema":
        state.scope.emaEnabled = !state.scope.emaEnabled;
        renderActiveTab(true);
        return;
      case "sc-freeze":
        state.scope.frozen = !state.scope.frozen;
        renderActiveTab(true);
        return;
      case "sc-follow":
        state.scope.follow = true;
        state.scope.cursorFrac = null;
        renderActiveTab(true);
        return;
      case "sc-clear":
        state.scope.clear();
        return;
      case "sc-mute":
        state.scope.mutedMask ^= (1 << Number(arg));
        renderActiveTab(true);
        return;
      case "pol-standup": {
        const sm = Number(arg);
        state.uiStandupMode = sm;
        state.uiRouteMode = sm === 4 ? "legacy" : (sm === 1 || sm === 3 ? "lqr" : "unified");
        sendWs({
          type: "cmd",
          cmd_id: 0x0F,
          arg_u8: sm,
          arg_i16: [state.uiGimbalHold ? 1 : 0, 0, 0, 0],
        });
        renderActiveTab(true);
        return;
      }
      case "pol-gimbal-hold":
        state.uiGimbalHold = !state.uiGimbalHold;
        sendWs({
          type: "cmd",
          cmd_id: 0x0F,
          arg_u8: state.uiStandupMode,
          arg_i16: [state.uiGimbalHold ? 1 : 0, 0, 0, 0],
        });
        renderActiveTab(true);
        return;
      case "pol-rec-spring":
        state.recovery250N = arg === "1";
        renderActiveTab(true);
        return;
      case "pol-recovery":
        sendWs({ type: "cmd", cmd_id: 0x10, arg_u8: arg === "1" ? (state.recovery250N ? 2 : 1) : 0 });
        return;
      case "pol-chassis":
        state.uiChassisMode = Number(arg);
        sendWs({ type: "cmd", cmd_id: 0x11, arg_u8: state.uiChassisMode });
        renderActiveTab(true);
        return;
      case "pol-model": {
        const full = Number(arg) === 1;
        const mit = Boolean(state.tlm?.is_pure_torque_mit);
        const route = state.uiRouteMode || "unified";
        const u8 = (full ? 1 : 0) | (mit ? 2 : 0) | (route === "lqr" ? 4 : 0) | (route === "legacy" ? 8 : 0);
        sendWs({ type: "cmd", cmd_id: 0x09, arg_u8: u8 });
        return;
      }
      case "pol-mit": {
        const full = Boolean(state.tlm?.is_full_model);
        const mit = Number(arg) === 1;
        const route = state.uiRouteMode || "unified";
        const u8 = (full ? 1 : 0) | (mit ? 2 : 0) | (route === "lqr" ? 4 : 0) | (route === "legacy" ? 8 : 0);
        sendWs({ type: "cmd", cmd_id: 0x09, arg_u8: u8 });
        return;
      }
      case "pol-route": {
        state.uiRouteMode = arg || "unified";
        const full = Boolean(state.tlm?.is_full_model);
        const mit = Boolean(state.tlm?.is_pure_torque_mit);
        const u8 = (full ? 1 : 0) | (mit ? 2 : 0) | (state.uiRouteMode === "lqr" ? 4 : 0) | (state.uiRouteMode === "legacy" ? 8 : 0);
        sendWs({ type: "cmd", cmd_id: 0x09, arg_u8: u8 });
        renderActiveTab(true);
        return;
      }
      case "tr-preset": {
        const durMs = Number(arg) || 8000;
        state.uiLaunchDurMs = durMs;
        const durEl = $("tr-dur");
        if (durEl) durEl.value = String(durMs);
        document.querySelectorAll('[data-act^="tr-preset:"]').forEach((btn) => {
          const bDur = Number(btn.dataset.act.split(":")[1]);
          btn.setAttribute("aria-pressed", bDur === durMs ? "true" : "false");
        });
        const newLbl = window.MC02Ui.formatTimedLaunchLabel ? window.MC02Ui.formatTimedLaunchLabel(state, durMs) : `啟動定時試運行 [0x0D · ${(durMs / 1000).toFixed(0)}s]`;
        document.querySelectorAll('[data-act="pol-timed-run"]').forEach((b) => {
          b.textContent = newLbl;
        });
        showAckBanner(`已填入定時試運行時長 ${durMs} ms (${(durMs / 1000).toFixed(durMs % 1000 === 0 ? 0 : 1)}s)`, true);
        return;
      }
      case "pol-profile-apply": {
        const pidx = Number(arg);
        state.uiProfileIdx = pidx;
        sendWs({ type: "set_safe_profile", profile_idx: pidx });
        return;
      }
      case "pol-profile-query":
        sendWs({ type: "set_safe_profile", profile_idx: 0xFF });
        return;
      case "v63-sync-all":
        sendWs({ type: "sync_all_params" });
        showAckBanner("已啟動全參數只讀同步 (0x25 -> 0x18 0xFF -> 0x1A -> 0x1F 0..3 -> 0x1B)", true);
        return;
      case "v63-wt": {
        const op = Number(arg);
        if (op === 2) {
          const parseSent = (id, sentinel) => {
            const raw = $("wt-" + id)?.value;
            if (raw === undefined || raw === null || String(raw).trim() === "") return sentinel;
            const n = Number(raw);
            return Number.isFinite(n) ? Math.trunc(n) : sentinel;
          };
          const gain = parseSent("gain", -1);
          const dqw = parseSent("dqw", -1);
          const fir = parseSent("fir", -1);
          const pitch = parseSent("pitch", -32768);
          sendWs({
            type: "wheel_tune_cfg",
            op: 2,
            wheel_gain_pct: gain,
            dqw_obs_scale_pct: dqw,
            fir_alpha_pct: fir,
            pitch_bias_cdeg: pitch,
          });
        } else {
          sendWs({ type: "wheel_tune_cfg", op });
        }
        return;
      }
      case "v63-hc-query-all":
        sendWs({ type: "hip_comp_query_all" });
        return;
      case "v63-hc-query": {
        const hidx = Number($("hc-idx")?.value ?? state.hipCompEditIdx ?? 2);
        state.hipCompEditIdx = hidx;
        sendWs({ type: "hip_comp", hip_idx: hidx, kp_scale_pct: 0, ff_scale_pct: 0, coulomb_cnm: 0, max_tau_cnm: 0 });
        return;
      }
      case "v63-hc-write": {
        const hidx = Number($("hc-idx")?.value ?? state.hipCompEditIdx ?? 2);
        const kp = Math.trunc(Number($("hc-kp")?.value ?? state.hipCompDraft.kp_scale_pct));
        const ff = Math.trunc(Number($("hc-ff")?.value ?? state.hipCompDraft.ff_scale_pct));
        const coul = Math.trunc(Number($("hc-coulomb")?.value ?? state.hipCompDraft.coulomb_cnm));
        const rawMaxTau = Math.trunc(Number($("hc-maxtau")?.value ?? state.hipCompDraft.max_tau_cnm));
        if (rawMaxTau > 3000 || rawMaxTau < 0) {
          showAckBanner(`0x1F max_tau_cNm 超出硬上限 (0..3000 cNm): ${rawMaxTau}`, false);
          return;
        }
        state.hipCompEditIdx = hidx;
        state.hipCompDraft = { kp_scale_pct: kp, ff_scale_pct: ff, coulomb_cnm: coul, max_tau_cnm: rawMaxTau };
        sendWs({ type: "hip_comp", hip_idx: hidx, kp_scale_pct: kp, ff_scale_pct: ff, coulomb_cnm: coul, max_tau_cnm: rawMaxTau });
        return;
      }
      case "v63-buz": {
        const op = Number(arg);
        const tone = op === 3 ? Number($("v63-buz-tone")?.value ?? state.buzzerToneId ?? 0) : 0;
        if (op === 3) state.buzzerToneId = tone;
        sendWs({ type: "buzzer_cfg", op, tone_id: tone });
        return;
      }
      case "v63-pc": {
        const op = Number(arg);
        if (op === 2) {
          const parseField = (id, fallback) => {
            const raw = $("pc-" + id)?.value;
            if (raw === undefined || raw === null || String(raw).trim() === "") return 0;
            const n = Number(raw);
            return Number.isFinite(n) ? Math.trunc(n) : fallback;
          };
          const rampMs = parseField("ramp", state.precrouchDraft.ramp_ms);
          const maxTauCnm = parseField("tau", state.precrouchDraft.max_tau_cnm);
          const ffScalePct = parseField("ff", state.precrouchDraft.ff_scale_pct);
          const timeoutMs = parseField("timeout", state.precrouchDraft.timeout_ms);
          state.precrouchDraft = {
            ramp_ms: rampMs || 1200,
            max_tau_cnm: maxTauCnm || 1400,
            ff_scale_pct: ffScalePct,
            timeout_ms: timeoutMs || 3000,
          };
          sendWs({
            type: "precrouch_cfg",
            op: 2,
            ramp_ms: rampMs,
            max_tau_cnm: maxTauCnm,
            ff_scale_pct: ffScalePct,
            timeout_ms: timeoutMs,
          });
        } else {
          sendWs({ type: "precrouch_cfg", op });
        }
        return;
      }
      case "pol-profile": {
        const pIdx = state.groundProfiles.findIndex((p) => p.id === arg);
        const prof = pIdx >= 0 ? state.groundProfiles[pIdx] : null;
        if (prof) {
          state.uiProfileIdx = pIdx;
          state.uiStandupMode = prof.standup_mode;
          state.uiRouteMode = prof.standup_mode === 1 ? "lqr" : "unified";
          state.uiTorquePct = Math.round(Number(prof.torque_scale || 0) * 100);
          state.uiLaunchDurMs = (prof.duration_s || 6) * 1000;
          renderActiveTab(true);
          const durEl = $("tr-dur");
          if (durEl) durEl.value = String(state.uiLaunchDurMs);
          showAckBanner(`已預載 ${prof.id} (${prof.name}: ${prof.duration_s}s, scale=${prof.torque_scale}); 切換 MCU 檔位請點「下發 0x18 切換」`, true);
        }
        return;
      }
      case "pol-arm":
        sendWs({ type: "cmd", cmd_id: 0x0C, arg_u8: Number(arg) });
        return;
      case "pol-apply-torque":
        sendWs({ type: "cmd", cmd_id: 0x0A, arg_f32: [state.uiTorquePct / 100.0, 0, 0] });
        return;
      case "teleop-enter": {
        const cl = window.MC02Ui.clampTeleopLimits(
          $("pol-vx")?.value ?? state.uiMaxVx,
          $("pol-wz")?.value ?? state.uiMaxWz,
          $("pol-dz")?.value ?? state.uiMaxDz
        );
        state.uiMaxVx = cl.max_vx;
        state.uiMaxWz = cl.max_wz;
        state.uiMaxDz = cl.max_dz;
        if ($("pol-vx")) $("pol-vx").value = String(cl.max_vx);
        if ($("pol-wz")) $("pol-wz").value = String(cl.max_wz);
        if ($("pol-dz")) $("pol-dz").value = String(cl.max_dz);
        sendWs({ type: "enter_teleop_mode", max_vx: cl.max_vx, max_wz: cl.max_wz, max_dz: cl.max_dz });
        return;
      }
      case "teleop-exit":
        sendWs({ type: "exit_teleop_mode" });
        return;
      case "pol-apply-limits": {
        const rawVx = Number($("pol-vx")?.value ?? state.uiMaxVx);
        const rawWz = Number($("pol-wz")?.value ?? state.uiMaxWz);
        const rawDz = Number($("pol-dz")?.value ?? state.uiMaxDz);
        const cl = window.MC02Ui.clampTeleopLimits(rawVx, rawWz, rawDz);
        state.uiMaxVx = cl.max_vx;
        state.uiMaxWz = cl.max_wz;
        state.uiMaxDz = cl.max_dz;
        if ($("pol-vx")) $("pol-vx").value = String(cl.max_vx);
        if ($("pol-wz")) $("pol-wz").value = String(cl.max_wz);
        if ($("pol-dz")) $("pol-dz").value = String(cl.max_dz);
        if (rawVx > cl.max_vx || rawWz > cl.max_wz || rawDz > cl.max_dz) {
          showAckBanner(`已依 v4.1 硬上限鉗位 0x0B: vx≤${cl.max_vx.toFixed(2)}, wz≤${cl.max_wz.toFixed(2)}, dz≤${cl.max_dz.toFixed(2)}`, true);
        }
        sendWs({ type: "cmd", cmd_id: 0x0B, arg_f32: [state.uiMaxVx, state.uiMaxWz, state.uiMaxDz] });
        return;
      }
      case "pol-timed-run":
        sendWs({
          type: "cmd",
          cmd_id: 0x0D,
          arg_i16: [Number($("tr-dur")?.value || state.uiLaunchDurMs || 8000), 0, 0, 0],
          arg_f32: [Number($("tr-vx")?.value || 0), Number($("tr-wz")?.value || 0), Number($("tr-dz")?.value || 0)],
        });
        return;
      case "pol-bench":
        sendWs({ type: "cmd", cmd_id: 0x0E, arg_i16: [100, 0, 0, 0] });
        return;
      case "cli-filter":
        state.cliFilter = arg;
        renderActiveTab(true);
        return;
      case "cli-pause":
        state.cliPaused = !state.cliPaused;
        renderActiveTab(true);
        return;
      case "cli-clear":
        sendWs({ type: "cli_clear" });
        return;
      case "cli-demo-inj":
        sendWs({ type: "cli_inject_demo", kind: arg });
        return;
      case "cli-tx-send": {
        const inp = $("cli-tx-input");
        const txt = (inp?.value || state.cliTxDraft || "").trim();
        if (txt) {
          sendWs({ type: "cli_tx", text: txt, newline: true });
          state.cliTxDraft = "";
          if (inp) inp.value = "";
        }
        return;
      }
      case "cli-tx":
        if (arg) sendWs({ type: "cli_tx", text: arg, newline: true });
        return;
      case "cli-copy":
        if (navigator.clipboard && navigator.clipboard.writeText) {
          navigator.clipboard.writeText(arg).then(
            () => showAckBanner(`已複製 CLI 指令: ${arg}`, true),
            () => showAckBanner(`CLI 指令: ${arg}`, true)
          );
        } else {
          showAckBanner(`CLI 指令: ${arg}`, true);
        }
        return;
      case "br-tcp-toggle": {
        const cur = Boolean(state.status?.bridges?.tcp_cli?.enabled);
        sendWs({ type: "bridge_config", target: "tcp_cli", enabled: !cur, port: Number($("br-tcp-port")?.value || 14551) });
        return;
      }
      case "br-pty-toggle": {
        const cur = Boolean(state.status?.bridges?.pty?.enabled);
        sendWs({ type: "bridge_config", target: "pty", enabled: !cur });
        return;
      }
      case "br-vofa-toggle": {
        const cur = Boolean(state.status?.bridges?.vofa?.tcp_enabled);
        sendWs({
          type: "bridge_config",
          target: "vofa",
          tcp_enabled: !cur,
          tcp_port: Number($("br-vofa-port")?.value || 14552),
          protocol: $("br-vofa-proto")?.value || "justfloat",
          preset: $("br-vofa-preset")?.value || "att_imu",
        });
        return;
      }
      case "br-pj-toggle": {
        const cur = Boolean(state.status?.bridges?.plotjuggler?.enabled);
        sendWs({
          type: "bridge_config",
          target: "plotjuggler",
          enabled: !cur,
          host: $("br-pj-host")?.value || "127.0.0.1",
          port: Number($("br-pj-port")?.value || 9870),
        });
        return;
      }
      case "rec-start":
        sendWs({ type: "recorder_start" });
        return;
      case "rec-stop":
        sendWs({ type: "recorder_stop" });
        return;
      case "rec-opt": {
        const cur = Boolean(state.status?.recorder?.[arg]);
        sendWs({ type: "recorder_settings", [arg]: !cur });
        return;
      }
      case "rec-mark":
        sendWs({ type: "recorder_marker", label: arg });
        showAckBanner(`已寫入標記: ${arg}`, true);
        return;
      case "rec-mark-custom": {
        const inp = $("rec-custom-mark");
        const val = (inp?.value || "").trim();
        if (val) {
          sendWs({ type: "recorder_marker", label: val });
          inp.value = "";
          showAckBanner(`已寫入標記: ${val}`, true);
        }
        return;
      }
      case "rec-rename-open":
        state.renamingSessionId = arg;
        state.renameDraft = arg;
        state.renameError = "";
        state.quickRenameId = null;
        state.quickRenameDraft = "";
        state.quickRenameError = "";
        state.pendingDel = null;
        renderActiveTab(true);
        focusRenameInput("rec-rename-input");
        return;
      case "rec-rename-cancel":
        state.renamingSessionId = null;
        state.renameDraft = "";
        state.renameError = "";
        state.renameSource = null;
        renderActiveTab(true);
        return;
      case "rec-rename-save": {
        if (!state.renamingSessionId) return;
        state.renameError = "";
        const res = updateRenameHint("inline");
        if (!res.ok) return;
        state.renameSource = "inline";
        sendWs({ type: "rename_session", old_id: state.renamingSessionId, new_name: state.renameDraft });
        return;
      }
      case "rec-quick-save": {
        if (!state.quickRenameId) return;
        state.quickRenameError = "";
        const res = updateRenameHint("quick");
        if (!res.ok) return;
        state.renameSource = "quick";
        sendWs({ type: "rename_session", old_id: state.quickRenameId, new_name: state.quickRenameDraft });
        return;
      }
      case "rec-quick-dismiss":
        state.quickRenameId = null;
        state.quickRenameDraft = "";
        state.quickRenameError = "";
        state.renameSource = null;
        renderActiveTab(true);
        return;
      case "dismiss-ds5-drop":
        sendWs({ type: "dismiss_ds5_drop_alert" });
        return;
      case "rec-del":
        if (state.pendingDel === arg) {
          state.pendingDel = null;
          sendWs({ type: "recorder_delete", id: arg });
        } else {
          state.pendingDel = arg;
          renderActiveTab(true);
        }
        return;
      case "hajimi-board":
        state.hajimiBoard = arg || "dm_mc02";
        renderActiveTab(true);
        return;
      case "hajimi-load":
        state.hajimiLoaded = true;
        renderActiveTab(true);
        return;
      case "hajimi-reload":
        state.hajimiReloadSeq += 1;
        state.hajimiLoaded = true;
        renderActiveTab(true);
        return;
      case "hajimi-unload":
        state.hajimiLoaded = false;
        renderActiveTab(true);
        return;
      case "hajimi-open": {
        const board = state.hajimiBoard || "dm_mc02";
        const url = `https://captainkaz.github.io/hajimi/?board=${encodeURIComponent(board)}`;
        window.open(url, "_blank", "noopener,noreferrer");
        return;
      }
    }
  }

  // Global event delegation
  document.addEventListener("click", (e) => {
    const stopBtn = e.target.closest("#stop");
    if (stopBtn) {
      sendWs({ type: "estop" });
      showAckBanner("已連發 3 幀緊急停機 [0x01]", false);
      return;
    }
    if (e.target.closest("#ack-strip")) {
      $("ack-strip").hidden = true;
      return;
    }
    const actEl = e.target.closest("[data-act]");
    if (actEl && !actEl.disabled) {
      handleAction(actEl.dataset.act);
    }
  });

  document.addEventListener("input", (e) => {
    const el = e.target;
    if (el.id === "inp-pico-host") state.picoHostInput = el.value;
    else if (el.id === "inp-pico-port") state.picoPortInput = Number(el.value);
    else if (el.id === "inp-serial-port") state.serialPortInput = el.value;
    else if (el.id === "inp-serial-baud") state.serialBaudInput = Number(el.value);
    else if (el.id === "inp-wpm-url") state.wpmUrlInput = el.value;
    else if (el.id === "inp-wpm-hz") state.wpmHzInput = Number(el.value);
    else if (el.id === "pol-torque") {
      state.uiTorquePct = Number(el.value);
      put("pol-torque-v", `${state.uiTorquePct}%`);
    } else if (el.id === "cli-search") {
      state.cliSearch = el.value;
      renderCliTerminal();
    } else if (el.id === "rec-rename-input") {
      state.renameDraft = el.value;
      state.renameError = "";
      updateRenameHint("inline");
    } else if (el.id === "rec-quick-rename-input") {
      state.quickRenameDraft = el.value;
      state.quickRenameError = "";
      updateRenameHint("quick");
    } else if (el.id === "cli-tx-input") {
      state.cliTxDraft = el.value;
    } else if (el.id === "v63-buz-tone") {
      state.buzzerToneId = Number(el.value);
    } else if (el.id === "tr-dur") {
      state.uiLaunchDurMs = Number(el.value) || 8000;
    } else if (el.id === "pc-ramp") {
      state.precrouchDraft.ramp_ms = Number(el.value);
    } else if (el.id === "pc-tau") {
      state.precrouchDraft.max_tau_cnm = Number(el.value);
    } else if (el.id === "pc-ff") {
      state.precrouchDraft.ff_scale_pct = Number(el.value);
    } else if (el.id === "pc-timeout") {
      state.precrouchDraft.timeout_ms = Number(el.value);
    } else if (el.id === "wt-gain") {
      state.wheelTuneDraft.wheel_gain_pct = Number(el.value);
    } else if (el.id === "wt-dqw") {
      state.wheelTuneDraft.dqw_obs_scale_pct = Number(el.value);
    } else if (el.id === "wt-fir") {
      state.wheelTuneDraft.fir_alpha_pct = Number(el.value);
    } else if (el.id === "wt-pitch") {
      state.wheelTuneDraft.pitch_bias_cdeg = Number(el.value);
    } else if (el.id === "hc-kp") {
      state.hipCompDraft.kp_scale_pct = Number(el.value);
    } else if (el.id === "hc-ff") {
      state.hipCompDraft.ff_scale_pct = Number(el.value);
    } else if (el.id === "hc-coulomb") {
      state.hipCompDraft.coulomb_cnm = Number(el.value);
    } else if (el.id === "hc-maxtau") {
      state.hipCompDraft.max_tau_cnm = Number(el.value);
    } else if (el.id === "guide-scrubber") {
      const g = state.guide;
      g.playing = false;
      g.activePreview = true;
      g.frameIdx = Number(el.value) | 0;
      applyGuideFrame(true);
      const badge = $("guide-mode-badge");
      if (badge) {
        badge.textContent = `PREVIEW · ${g.clip}`;
        badge.className = "badge warn";
      }
      const pb = document.querySelector('[data-act="guide-play"]');
      if (pb) {
        pb.textContent = "播放";
        pb.className = "primary";
      }
    } else if (el.id === "v63-diag-sub") {
      state.guide.diagSubcode = Number(el.value);
    } else if (el.id === "v63-poll-dur") {
      state.guide.pollDurMs = Number(el.value);
    } else if (el.id === "v63-poll-int") {
      state.guide.pollIntMs = Number(el.value);
    } else if (el.dataset.kmAxis !== undefined) {
      const idx = Number(el.dataset.kmAxis);
      const field = el.dataset.kmField;
      const val = Number(el.value);
      const ax = state.keymapDraft.axes[idx];
      ax[field] = val;
      if (field === "sourceId") {
        const found = window.MC02Keymap.PHYSICAL_SOURCES.find((s) => s.id === val);
        ax.source = found ? found.code : "NONE";
      }
      if (field === "deadzonePct") put("ax-dzv-" + idx, val + "%");
      if (field === "expoPct") put("ax-exv-" + idx, val + "%");
      if (field === "scalePct") put("ax-scv-" + idx, val + "%");
      state.keymapDraft.presetId = 255;
      state.keymapDirty = true;
    } else if (el.dataset.scCustom !== undefined) {
      const slot = Number(el.dataset.scCustom);
      state.scope.customCols[slot] = Number(el.value);
      renderActiveTab(true);
    } else if (el.id === "br-vofa-proto" || el.id === "br-vofa-preset") {
      if (state.status?.bridges?.vofa?.tcp_enabled) {
        sendWs({
          type: "bridge_config",
          target: "vofa",
          tcp_enabled: true,
          tcp_port: Number($("br-vofa-port")?.value || 14552),
          protocol: $("br-vofa-proto")?.value || "justfloat",
          preset: $("br-vofa-preset")?.value || "att_imu",
        });
      }
    }
  });

  document.addEventListener("change", (e) => {
    const el = e.target;
    if (el.id === "hc-idx") {
      const hidx = Number(el.value);
      state.hipCompEditIdx = hidx;
      const rec = state.hipComp[String(hidx)];
      if (rec && rec.ok) {
        state.hipCompDraft = {
          kp_scale_pct: Number(rec.kp_scale_pct),
          ff_scale_pct: Number(rec.ff_scale_pct),
          coulomb_cnm: Number(rec.coulomb_cnm),
          max_tau_cnm: Number(rec.max_tau_cnm),
        };
      } else {
        state.hipCompDraft = hidx === 2
          ? { kp_scale_pct: 180, ff_scale_pct: 130, coulomb_cnm: 240, max_tau_cnm: 3000 }
          : { kp_scale_pct: 100, ff_scale_pct: 100, coulomb_cnm: 0, max_tau_cnm: 1800 };
      }
      if (state.tab === 4) renderActiveTab(true);
    } else if (el.id === "v63-clr-hip") {
      state.guide.clearHipIdx = Number(el.value);
      const clrBtn = $("v63-clear-hip-btn");
      const clrHint = $("v63-clear-hip-hint");
      if (clrBtn && clrHint && window.MC02Ui.evalClearHipLock) {
        const lock = window.MC02Ui.evalClearHipLock(state.tlm, state.ext, Boolean(state.status?.is_stale), state.guide.clearHipIdx);
        clrBtn.disabled = Boolean(lock.locked);
        clrHint.textContent = lock.reason;
        clrHint.className = lock.locked ? "warnText" : "passText";
      }
    } else if (el.dataset.v63PollBit !== undefined) {
      const bit = 1 << Number(el.dataset.v63PollBit);
      if (el.checked) state.guide.pollMask |= bit;
      else state.guide.pollMask &= (~bit) & 0x0F;
    } else if (el.dataset.kmMask !== undefined) {
      const actIdx = Number(el.dataset.kmMask);
      const bitMask = Number(el.dataset.btnMask);
      if (el.checked) state.keymapDraft.actionMasks[actIdx] |= bitMask;
      else state.keymapDraft.actionMasks[actIdx] &= (~bitMask) & 0xFFFF;
      state.keymapDirty = true;
      renderActiveTab(true);
    }
  });

  document.addEventListener("toggle", (e) => {
    const el = e.target;
    if (el.dataset?.axisIdx !== undefined) {
      const idx = Number(el.dataset.axisIdx);
      if (el.open) state.openedAxes.add(idx);
      else state.openedAxes.delete(idx);
    }
  }, true);

  document.addEventListener("keydown", (e) => {
    if (e.target?.id === "rec-rename-input" || e.target?.id === "rec-quick-rename-input") {
      const isQuick = e.target.id === "rec-quick-rename-input";
      if (e.key === "Enter" && !e.isComposing && e.keyCode !== 229) {
        e.preventDefault();
        handleAction(isQuick ? "rec-quick-save" : "rec-rename-save");
      } else if (e.key === "Escape") {
        e.preventDefault();
        handleAction(isQuick ? "rec-quick-dismiss" : "rec-rename-cancel");
      }
      return;
    }
    if (e.key === "Enter" && e.target?.id === "cli-tx-input") {
      e.preventDefault();
      const txt = (e.target.value || "").trim();
      if (txt) {
        sendWs({ type: "cli_tx", text: txt, newline: true });
        state.cliTxDraft = "";
        e.target.value = "";
      }
      return;
    }
    if (e.code === "Space" && !e.repeat) {
      const tag = document.activeElement?.tagName;
      if (!["INPUT", "TEXTAREA", "SELECT", "BUTTON"].includes(tag)) {
        e.preventDefault();
        sendWs({ type: "estop" });
        showAckBanner("SPACE 快捷急停：已連發 3 幀 [0x01]", false);
      }
    }
  });

  function rafLoop(now) {
    const minInterval = 1000 / state.hudHz;
    if (now - state.lastPaintMs >= minInterval) {
      state.lastPaintMs = now;
      paintDynamic();
    }
    requestAnimationFrame(rafLoop);
  }

  readPalette();
  renderActiveTab(false);
  connectWs();
  requestAnimationFrame(rafLoop);
})();
