/* Tek 1-2-5 50Hz Oscilloscope with Float32Array Ring Buffers, EMA Low-Pass, Stats & Follow/Freeze */
"use strict";

(function (global) {
  const RING_CAP = 1000; // 20 s @ 50 Hz
  const DASH_PATTERNS = [[], [12, 6], [4, 4], [10, 4, 2, 4]];

  const CHANNELS = [
    { id: "roll_deg", label: "Roll", unit: "deg", extract: (t) => t.roll_deg },
    { id: "pitch_deg", label: "Pitch", unit: "deg", extract: (t) => t.pitch_deg },
    { id: "yaw_deg", label: "Yaw", unit: "deg", extract: (t) => t.yaw_deg },
    { id: "gyro_y", label: "GyroY", unit: "rad/s", extract: (t) => t.gyro_rad_s[1] },
    { id: "q_lf", label: "q_LF", unit: "rad", extract: (t) => t.q_hip_rad[0] },
    { id: "q_lr", label: "q_LR", unit: "rad", extract: (t) => t.q_hip_rad[1] },
    { id: "q_rf", label: "q_RF", unit: "rad", extract: (t) => t.q_hip_rad[2] },
    { id: "q_rr", label: "q_RR", unit: "rad", extract: (t) => t.q_hip_rad[3] },
    { id: "tau_lf", label: "tau_LF", unit: "N*m", extract: (t) => t.tau_hip_nm[0] },
    { id: "tau_lr", label: "tau_LR", unit: "N*m", extract: (t) => t.tau_hip_nm[1] },
    { id: "tau_rf", label: "tau_RF", unit: "N*m", extract: (t) => t.tau_hip_nm[2] },
    { id: "tau_rr", label: "tau_RR", unit: "N*m", extract: (t) => t.tau_hip_nm[3] },
    { id: "dq_wl", label: "dq_WL", unit: "rad/s", extract: (t) => t.dq_wheel_rad_s[0] },
    { id: "dq_wr", label: "dq_WR", unit: "rad/s", extract: (t) => t.dq_wheel_rad_s[1] },
    { id: "tau_wl", label: "tau_WL", unit: "N*m", extract: (t) => t.tau_wheel_nm[0] },
    { id: "tau_wr", label: "tau_WR", unit: "N*m", extract: (t) => t.tau_wheel_nm[1] },
    { id: "gimbal_yaw", label: "GimYaw", unit: "deg", extract: (_, e) => (e ? e.gimbal_yaw_rad * 57.29578 : 0) },
    { id: "gimbal_pitch", label: "GimPitch", unit: "deg", extract: (_, e) => (e ? e.gimbal_pitch_rad * 57.29578 : 0) },
    { id: "v_est", label: "vEst", unit: "m/s", extract: (_, e) => (e ? e.v_est_mps : 0) },
    { id: "dwt_us", label: "DWT", unit: "us", extract: (t) => t.infer_last_us },
    { id: "battery_v", label: "BatV", unit: "V", extract: (_, e) => (e ? e.battery_v : 0) },
    { id: "bus_curr", label: "BusI", unit: "A", extract: (_, e) => (e ? e.bus_current_a : 0) },
  ];

  const PRESET_GROUPS = [
    { name: "01 姿態 IMU", cols: [0, 1, 3, 2] },
    { name: "02 左腿 L", cols: [4, 5, 8, 9] },
    { name: "03 右腿 R", cols: [6, 7, 10, 11] },
    { name: "04 雙輪 W", cols: [12, 13, 14, 15] },
    { name: "05 雲台策略", cols: [16, 17, 18, 19] },
    { name: "06 自訂通道", cols: [0, 1, 18, 20] },
  ];

  function tekCeil(v) {
    const x0 = Math.max(1e-4, v);
    const p = Math.pow(10, Math.floor(Math.log10(x0)));
    const n = [1, 2, 5, 10].find((d) => d * p >= x0) || 10;
    return n * p;
  }

  class ScopeEngine {
    constructor() {
      this.times = new Float64Array(RING_CAP);
      this.rings = CHANNELS.map(() => new Float32Array(RING_CAP));
      this.head = 0;
      this.count = 0;
      this.t0 = performance.now();

      this.groupIdx = 0;
      this.customCols = [0, 1, 18, 20];
      this.windowSec = 10;
      this.autoScale = true;
      this.manualDiv = 2.0;
      this.mutedMask = 0;
      this.frozen = false;
      this.follow = true;
      this.cursorFrac = null; // 0..1 when inspecting
      this.emaEnabled = false;
      this.emaAlpha = 0.35;
      this.latestStats = [];
    }

    pushSample(tlm, ext) {
      if (this.frozen || !tlm) return;
      const tSec = (performance.now() - this.t0) * 0.001;
      this.times[this.head] = tSec;
      for (let i = 0; i < CHANNELS.length; i++) {
        const val = CHANNELS[i].extract(tlm, ext);
        this.rings[i][this.head] = Number.isFinite(val) ? val : 0;
      }
      this.head = (this.head + 1) % RING_CAP;
      if (this.count < RING_CAP) this.count++;
    }

    clear() {
      this.head = 0;
      this.count = 0;
      this.t0 = performance.now();
      this.cursorFrac = null;
      this.follow = true;
    }

    activeCols() {
      return this.groupIdx === 5 ? this.customCols : PRESET_GROUPS[this.groupIdx].cols;
    }

    activeSpecs() {
      return this.activeCols().map((idx) => CHANNELS[idx]);
    }

    _readWindowSeries(colIdx) {
      const n = this.count;
      if (n === 0) return { xs: [], ys: [] };
      const latestIdx = (this.head - 1 + RING_CAP) % RING_CAP;
      const tEnd = this.times[latestIdx];
      const tStart = tEnd - this.windowSec;
      const ring = this.rings[colIdx];

      const xs = [];
      const ys = [];
      const startPos = (this.head - n + RING_CAP) % RING_CAP;
      let emaVal = null;
      const alpha = Math.max(0.05, Math.min(0.98, this.emaAlpha));

      for (let i = 0; i < n; i++) {
        const idx = (startPos + i) % RING_CAP;
        const ts = this.times[idx];
        let v = ring[idx];
        if (emaVal === null) emaVal = v;
        else emaVal = alpha * v + (1 - alpha) * emaVal;
        if (ts >= tStart) {
          xs.push(ts - tEnd);
          ys.push(this.emaEnabled ? emaVal : v);
        }
      }
      return { xs, ys };
    }

    render(canvas, palette) {
      if (!canvas) return;
      const w = canvas.clientWidth;
      const h = canvas.clientHeight;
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

      const pxL = 54, pxR = w - 12, pxT = 14, pxB = h - 22;
      const plotW = Math.max(10, pxR - pxL);
      const plotH = Math.max(10, pxB - pxT);
      const midY = pxT + plotH * 0.5;

      // Subdivisions & 10x8 Tek graticule
      for (let i = 0; i <= 50; i++) {
        const x = Math.floor(pxL + (i * plotW) / 50);
        g.fillStyle = i % 5 === 0 ? palette.hairline : palette.matrixFaint;
        g.fillRect(x, pxT, 1, plotH);
      }
      for (let j = 0; j <= 40; j++) {
        const y = Math.floor(pxT + (j * plotH) / 40);
        g.fillStyle = j === 20 ? palette.matrixStrong : (j % 5 === 0 ? palette.hairline : palette.matrixFaint);
        g.fillRect(pxL, y, plotW, j === 20 ? 1.5 : 1);
      }

      const cols = this.activeCols();
      const seriesList = cols.map((colIdx) => this._readWindowSeries(colIdx));

      let peakAbs = 0.25;
      const stats = [];
      for (let c = 0; c < cols.length; c++) {
        const ys = seriesList[c].ys;
        const muted = (this.mutedMask & (1 << c)) !== 0;
        let minV = Infinity, maxV = -Infinity, sum = 0;
        for (let k = 0; k < ys.length; k++) {
          const v = ys[k];
          if (v < minV) minV = v;
          if (v > maxV) maxV = v;
          sum += v;
          if (!muted) {
            const av = Math.abs(v);
            if (av > peakAbs) peakAbs = av;
          }
        }
        const mean = ys.length ? sum / ys.length : 0;
        let sqSum = 0;
        for (let k = 0; k < ys.length; k++) {
          const d = ys[k] - mean;
          sqSum += d * d;
        }
        const std = ys.length > 1 ? Math.sqrt(sqSum / ys.length) : 0;
        stats.push({
          hasData: ys.length > 0,
          cur: ys.length ? ys[ys.length - 1] : 0,
          min: ys.length ? minV : 0,
          max: ys.length ? maxV : 0,
          mean,
          std,
        });
      }

      const div = this.autoScale ? tekCeil((peakAbs * 1.08) / 3.8) : this.manualDiv;
      const scaleMax = div * 4;
      const traceCols = [palette.trace1, palette.trace2, palette.trace3, palette.trace4];

      // Y ticks
      g.font = `700 10px ${getComputedStyle(document.documentElement).getPropertyValue("--mono")}`;
      g.textAlign = "right";
      g.textBaseline = "middle";
      const dec = scaleMax >= 20 ? 0 : scaleMax >= 2 ? 1 : 2;
      for (let r = 0; r <= 4; r++) {
        const y = pxT + (plotH * r) / 4;
        const v = scaleMax * (2 - r) / 2;
        g.fillStyle = r === 2 ? palette.ink : palette.ink3;
        const sign = v > 0 ? "+" : "";
        g.fillText(sign + v.toFixed(dec), pxL - 6, y);
      }

      // X ticks
      g.textAlign = "center";
      g.textBaseline = "top";
      for (let i = 0; i <= 4; i++) {
        const x = pxL + (plotW * i) / 4;
        const tRel = -this.windowSec * (1 - i / 4);
        g.fillStyle = i === 4 ? (palette.spotText || palette.spot || palette.accentSoft) : palette.ink3;
        g.fillText(i === 4 ? "NOW" : `${tRel.toFixed(1)}s`, i === 4 ? pxR - 14 : (i === 0 ? pxL + 16 : x), pxB + 4);
      }

      // Traces
      g.save();
      g.beginPath();
      g.rect(pxL, pxT, plotW, plotH);
      g.clip();

      const cursorActive = !this.follow && this.cursorFrac !== null;
      const cursorRelT = cursorActive ? -this.windowSec * (1 - this.cursorFrac) : 0;

      for (let c = 0; c < cols.length; c++) {
        if ((this.mutedMask & (1 << c)) !== 0) continue;
        const { xs, ys } = seriesList[c];
        if (xs.length < 2) continue;

        g.strokeStyle = traceCols[c];
        g.lineWidth = 1.8;
        g.setLineDash(DASH_PATTERNS[c]);
        g.beginPath();
        for (let k = 0; k < xs.length; k++) {
          const x = pxL + ((xs[k] + this.windowSec) / this.windowSec) * plotW;
          const norm = Math.max(-1, Math.min(1, ys[k] / scaleMax));
          const y = midY - norm * (plotH * 0.5);
          if (k === 0) g.moveTo(x, y);
          else g.lineTo(x, y);
        }
        g.stroke();

        // NOW 3px endpoint square
        const lastYNorm = Math.max(-1, Math.min(1, ys[ys.length - 1] / scaleMax));
        g.setLineDash([]);
        g.fillStyle = traceCols[c];
        g.fillRect(pxR - 4, midY - lastYNorm * (plotH * 0.5) - 2, 4, 4);

        // If cursor is active, find nearest sample for readout
        if (cursorActive) {
          let bestK = 0;
          let bestD = Infinity;
          for (let k = 0; k < xs.length; k++) {
            const d = Math.abs(xs[k] - cursorRelT);
            if (d < bestD) { bestD = d; bestK = k; }
          }
          stats[c].cur = ys[bestK];
          const cx = pxL + ((xs[bestK] + this.windowSec) / this.windowSec) * plotW;
          const cy = midY - Math.max(-1, Math.min(1, ys[bestK] / scaleMax)) * (plotH * 0.5);
          g.fillStyle = traceCols[c];
          g.fillRect(cx - 3, cy - 3, 6, 6);
        }
      }

      if (cursorActive) {
        const cx = pxL + this.cursorFrac * plotW;
        g.fillStyle = palette.ink;
        g.fillRect(cx, pxT, 1.5, plotH);
      }
      g.restore();

      // Corner fiducials (Orbit Mint when live, Amber when frozen)
      for (const x of [0, w - 4]) {
        for (const y of [0, h - 4]) {
          g.fillStyle = this.frozen ? palette.caution : (palette.spot || palette.matrixStrong);
          g.fillRect(x, y, 4, 4);
        }
      }

      this.latestStats = stats;
      return { div, cursorRelT: cursorActive ? cursorRelT : null, stats };
    }
  }

  global.MC02Scope = {
    CHANNELS,
    PRESET_GROUPS,
    DASH_PATTERNS,
    ScopeEngine,
  };
})(window);
