/* DualSense Dynamic Keymap Editor, Curve Evaluator, Live 0x84 Radar & Capture-to-Bind */
"use strict";

(function (global) {
  const PHYSICAL_SOURCES = [
    { id: 0, code: "NONE", label: "未綁定" },
    { id: 1, code: "LX", label: "左搖桿 X (LX)" },
    { id: 2, code: "LY", label: "左搖桿 Y (LY)" },
    { id: 3, code: "RX", label: "右搖桿 X (RX)" },
    { id: 4, code: "RY", label: "右搖桿 Y (RY)" },
    { id: 5, code: "L2", label: "左扳機 (L2)" },
    { id: 6, code: "R2", label: "右扳機 (R2)" },
    { id: 7, code: "R2_MINUS_L2", label: "雙扳機差 (R2 - L2)" },
    { id: 8, code: "DPAD_Y", label: "十字鍵上下 (D-Pad Y)" },
    { id: 9, code: "DPAD_X", label: "十字鍵左右 (D-Pad X)" },
    { id: 10, code: "R1_MINUS_L1", label: "雙肩鍵差 (R1 - L1)" },
  ];

  const ROBOT_AXES = [
    { idx: 0, code: "VX", label: "前進/後退速度", unit: "m/s" },
    { idx: 1, code: "WZ", label: "底盤轉向角速度", unit: "rad/s" },
    { idx: 2, code: "DZ", label: "目標腿高偏移", unit: "m" },
    { idx: 3, code: "GIMBAL_YAW", label: "雲台偏航角速度", unit: "rad/s" },
    { idx: 4, code: "GIMBAL_PITCH", label: "雲台俯仰角速度", unit: "rad/s" },
    { idx: 5, code: "AUX_ROLL", label: "輔助橫滾/擴展軸", unit: "rad" },
  ];

  const ROBOT_ACTIONS = [
    { idx: 0, code: "DEADMAN_ENABLE", label: "死區使能 (Deadman)", critical: true },
    { idx: 1, code: "ESTOP_CUT", label: "緊急停機 (E-Stop)", critical: true },
    { idx: 2, code: "STANDUP_TRIGGER", label: "觸發站起" },
    { idx: 3, code: "CROUCH_TOGGLE", label: "蹲伏/低姿切換" },
    { idx: 4, code: "SPIN_TOGGLE", label: "小陀螺切換" },
    { idx: 5, code: "CHASSIS_MODE_CYCLE", label: "底盤模式輪切" },
    { idx: 6, code: "JUMP_TRIGGER", label: "跳躍觸發" },
    { idx: 7, code: "RECOVERY_360", label: "360° 自扶正" },
    { idx: 8, code: "BOOST_SPRINT", label: "加速衝刺" },
    { idx: 9, code: "GIMBAL_RECENTER", label: "雲台回中" },
    { idx: 10, code: "HEIGHT_PRESET_CYCLE", label: "腿高預設輪切" },
    { idx: 11, code: "RECORD_MARKER", label: "錄製標記打點" },
  ];

  const DS5_BUTTONS = [
    { bit: 0, mask: 1 << 0, short: "×" },
    { bit: 1, mask: 1 << 1, short: "○" },
    { bit: 2, mask: 1 << 2, short: "□" },
    { bit: 3, mask: 1 << 3, short: "△" },
    { bit: 4, mask: 1 << 4, short: "L1" },
    { bit: 5, mask: 1 << 5, short: "R1" },
    { bit: 6, mask: 1 << 6, short: "L2" },
    { bit: 7, mask: 1 << 7, short: "R2" },
    { bit: 8, mask: 1 << 8, short: "L3" },
    { bit: 9, mask: 1 << 9, short: "R3" },
    { bit: 10, mask: 1 << 10, short: "↑" },
    { bit: 11, mask: 1 << 11, short: "↓" },
    { bit: 12, mask: 1 << 12, short: "←" },
    { bit: 13, mask: 1 << 13, short: "→" },
    { bit: 14, mask: 1 << 14, short: "Share" },
    { bit: 15, mask: 1 << 15, short: "Menu" },
  ];

  function formatButtonMask(mask) {
    const clean = (mask || 0) & 0xFFFF;
    if (!clean) return "未綁定";
    const parts = DS5_BUTTONS.filter((b) => (clean & b.mask) !== 0).map((b) => b.short);
    return parts.length ? parts.join(" + ") : "未綁定";
  }

  function readRawSource(sourceId, bridge) {
    if (!bridge) return 0;
    switch (sourceId) {
      case 1: return bridge.lx || 0;
      case 2: return bridge.ly || 0;
      case 3: return bridge.rx || 0;
      case 4: return bridge.ry || 0;
      case 5: return bridge.l2 || 0;
      case 6: return bridge.r2 || 0;
      case 7: return Math.max(-1, Math.min(1, (bridge.r2 || 0) - (bridge.l2 || 0)));
      case 8: return ((bridge.buttons & (1 << 10)) ? 1 : 0) - ((bridge.buttons & (1 << 11)) ? 1 : 0);
      case 9: return ((bridge.buttons & (1 << 13)) ? 1 : 0) - ((bridge.buttons & (1 << 12)) ? 1 : 0);
      case 10: return ((bridge.buttons & (1 << 5)) ? 1 : 0) - ((bridge.buttons & (1 << 4)) ? 1 : 0);
      default: return 0;
    }
  }

  function evaluateAxis(axis, rawIn) {
    const srcId = typeof axis.sourceId === "number"
      ? axis.sourceId
      : (PHYSICAL_SOURCES.find((s) => s.code === axis.source)?.id || 0);
    if (!srcId) return 0;
    const clamped = Math.max(-1, Math.min(1, rawIn));
    const dz = Math.max(0, Math.min(40, axis.deadzonePct || 0)) / 100;
    const av = Math.abs(clamped);
    if (av <= dz) return 0;
    let y = dz > 0 ? ((av - dz) / (1 - dz)) * (clamped < 0 ? -1 : 1) : clamped;
    if (axis.invert) y = -y;
    const e = Math.max(0, Math.min(100, axis.expoPct || 0)) / 100;
    if (e > 0) y = (1 - e) * y + e * y * y * y;
    const s = Math.max(0, Math.min(200, axis.scalePct ?? 100)) / 100;
    return Math.max(-1, Math.min(1, y * s));
  }

  function detectConflicts(profile) {
    const conflicts = [];
    const masks = profile.actionMasks || [];
    const deadman = masks[0] || 0;
    const estop = masks[1] || 0;
    if (deadman === 0) {
      conflicts.push({ severity: "ERROR", message: "死區使能 (DEADMAN_ENABLE) 未綁定按鍵，出於安全考量禁止空綁" });
    }
    if ((deadman & estop) !== 0) {
      conflicts.push({ severity: "ERROR", message: `死區使能與緊急停機按鍵位掩碼重疊 (${formatButtonMask(deadman & estop)})` });
    }
    const vx = profile.axes?.[0];
    const vxSrc = vx ? (typeof vx.sourceId === "number" ? vx.sourceId : (PHYSICAL_SOURCES.find((s) => s.code === vx.source)?.id || 0)) : 0;
    if (vxSrc === 0) {
      conflicts.push({ severity: "WARN", message: "前進/後退軸 (VX) 未綁定物理輸入源" });
    }
    for (let i = 0; i < ROBOT_ACTIONS.length; i++) {
      const m1 = masks[i] || 0;
      if (!m1) continue;
      for (let j = i + 1; j < ROBOT_ACTIONS.length; j++) {
        if (m1 === (masks[j] || 0)) {
          conflicts.push({
            severity: "WARN",
            message: `動作「${ROBOT_ACTIONS[i].label}」與「${ROBOT_ACTIONS[j].label}」綁定了相同按鍵 (${formatButtonMask(m1)})`,
          });
        }
      }
    }
    return conflicts;
  }

  function drawDs5Radar(canvas, bridge, palette) {
    if (!canvas) return;
    const w = canvas.clientWidth, h = canvas.clientHeight;
    if (!w || !h) return;
    const dpr = Math.min(2.5, window.devicePixelRatio || 1);
    if (canvas.width !== Math.round(w * dpr) || canvas.height !== Math.round(h * dpr)) {
      canvas.width = Math.round(w * dpr);
      canvas.height = Math.round(h * dpr);
    }
    const g = canvas.getContext("2d");
    g.setTransform(dpr, 0, 0, dpr, 0, 0);
    g.fillStyle = palette.surface || palette.bg;
    g.fillRect(0, 0, w, h);

    const b = bridge || { lx: 0, ly: 0, rx: 0, ry: 0, l2: 0, r2: 0 };
    const r = Math.min(52, h * 0.34);
    const drawStick = (cx, cy, x, y, title) => {
      g.strokeStyle = palette.matrixStrong;
      g.lineWidth = 1;
      g.strokeRect(cx - r, cy - r, r * 2, r * 2);
      g.beginPath();
      g.moveTo(cx - r, cy); g.lineTo(cx + r, cy);
      g.moveTo(cx, cy - r); g.lineTo(cx, cy + r);
      g.stroke();
      const px = cx + (x || 0) * r;
      const py = cy - (y || 0) * r;
      g.fillStyle = palette.spot || palette.accent;
      g.fillRect(px - 5, py - 5, 10, 10);
      g.fillStyle = palette.ink2;
      g.font = `700 10px ${getComputedStyle(document.documentElement).getPropertyValue("--mono")}`;
      g.textAlign = "center";
      g.fillText(`${title} ${(x || 0).toFixed(2)},${(y || 0).toFixed(2)}`, cx, cy + r + 14);
    };

    drawStick(w * 0.22, h * 0.45, b.lx, b.ly, "L");
    drawStick(w * 0.56, h * 0.45, b.rx, b.ry, "R");

    const drawTrig = (tx, val, lbl) => {
      const barH = r * 2;
      const top = h * 0.45 - r;
      g.fillStyle = palette.surfaceRaised;
      g.fillRect(tx, top, 18, barH);
      g.strokeStyle = palette.matrixStrong;
      g.strokeRect(tx, top, 18, barH);
      const fillH = Math.max(0, Math.min(1, val || 0)) * barH;
      g.fillStyle = palette.spot || palette.pass;
      g.fillRect(tx + 1, top + barH - fillH, 16, fillH);
      g.fillStyle = palette.ink2;
      g.font = `700 10px ${getComputedStyle(document.documentElement).getPropertyValue("--mono")}`;
      g.textAlign = "center";
      g.fillText(lbl, tx + 9, top + barH + 14);
    };
    drawTrig(w * 0.80, b.l2, "L2");
    drawTrig(w * 0.90, b.r2, "R2");
  }

  function drawAxisCurve(canvas, axis, rawVal, palette) {
    if (!canvas) return;
    const w = canvas.clientWidth, h = canvas.clientHeight;
    if (!w || !h) return;
    const dpr = Math.min(2.5, window.devicePixelRatio || 1);
    if (canvas.width !== Math.round(w * dpr) || canvas.height !== Math.round(h * dpr)) {
      canvas.width = Math.round(w * dpr);
      canvas.height = Math.round(h * dpr);
    }
    const g = canvas.getContext("2d");
    g.setTransform(dpr, 0, 0, dpr, 0, 0);
    g.fillStyle = palette.surface || palette.bg;
    g.fillRect(0, 0, w, h);

    g.fillStyle = palette.matrixStrong;
    g.fillRect(0, h / 2, w, 1);
    g.fillRect(w / 2, 0, 1, h);

    g.strokeStyle = palette.spotText || palette.accentSoft;
    g.lineWidth = 1.8;
    g.beginPath();
    for (let px = 0; px <= w; px += 2) {
      const x = (px / w) * 2 - 1;
      const y = evaluateAxis(axis, x);
      const py = h / 2 - y * (h * 0.44);
      if (px === 0) g.moveTo(px, py);
      else g.lineTo(px, py);
    }
    g.stroke();

    const curY = evaluateAxis(axis, rawVal);
    const dotX = ((rawVal + 1) / 2) * w;
    const dotY = h / 2 - curY * (h * 0.44);
    g.fillStyle = palette.fault;
    g.fillRect(dotX - 3.5, dotY - 3.5, 7, 7);
  }

  global.MC02Keymap = {
    PHYSICAL_SOURCES,
    ROBOT_AXES,
    ROBOT_ACTIONS,
    DS5_BUTTONS,
    formatButtonMask,
    readRawSource,
    evaluateAxis,
    detectConflicts,
    drawDs5Radar,
    drawAxisCurve,
  };
})(window);
