/* MC02 38-link WebGL 1.0 CAD Viewport + 2D Sagittal & ADI Instruments */
"use strict";

(function (global) {
  const RAD_TO_DEG = 180 / Math.PI;
  const DEG_TO_RAD = Math.PI / 180;

  function mat4Identity() {
    return new Float32Array([1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1]);
  }

  function mat4Mul(out, a, b) {
    const a00 = a[0], a01 = a[1], a02 = a[2], a03 = a[3];
    const a10 = a[4], a11 = a[5], a12 = a[6], a13 = a[7];
    const a20 = a[8], a21 = a[9], a22 = a[10], a23 = a[11];
    const a30 = a[12], a31 = a[13], a32 = a[14], a33 = a[15];
    for (let c = 0; c < 4; c++) {
      const i = c * 4;
      const b0 = b[i], b1 = b[i + 1], b2 = b[i + 2], b3 = b[i + 3];
      out[i] = a00 * b0 + a10 * b1 + a20 * b2 + a30 * b3;
      out[i + 1] = a01 * b0 + a11 * b1 + a21 * b2 + a31 * b3;
      out[i + 2] = a02 * b0 + a12 * b1 + a22 * b2 + a32 * b3;
      out[i + 3] = a03 * b0 + a13 * b1 + a23 * b2 + a33 * b3;
    }
    return out;
  }

  function mat4Scale(m, sx, sy, sz) {
    for (let i = 0; i < 4; i++) {
      m[i] *= sx;
      m[4 + i] *= sy;
      m[8 + i] *= sz;
    }
  }

  function mat4Translate(out, src, x, y, z) {
    if (out !== src) out.set(src);
    for (let i = 0; i < 4; i++) {
      out[12 + i] += src[i] * x + src[4 + i] * y + src[8 + i] * z;
    }
  }

  function mat4Rotate(m, deg, x, y, z) {
    const a = deg * DEG_TO_RAD;
    const s = Math.sin(a);
    const c = Math.cos(a);
    const len = Math.hypot(x, y, z) || 1;
    x /= len; y /= len; z /= len;
    const nc = 1 - c;
    const r = new Float32Array([
      x * x * nc + c, y * x * nc + z * s, z * x * nc - y * s, 0,
      x * y * nc - z * s, y * y * nc + c, z * y * nc + x * s, 0,
      x * z * nc + y * s, y * z * nc - x * s, z * z * nc + c, 0,
      0, 0, 0, 1,
    ]);
    const copy = new Float32Array(m);
    mat4Mul(m, copy, r);
  }

  function quatMul(a, b) {
    return [
      a[0] * b[0] - a[1] * b[1] - a[2] * b[2] - a[3] * b[3],
      a[0] * b[1] + a[1] * b[0] + a[2] * b[3] - a[3] * b[2],
      a[0] * b[2] - a[1] * b[3] + a[2] * b[0] + a[3] * b[1],
      a[0] * b[3] + a[1] * b[2] - a[2] * b[1] + a[3] * b[0],
    ];
  }

  function quatToColMajorMat4(q) {
    const n = Math.hypot(q[0], q[1], q[2], q[3]) || 1;
    const w = q[0] / n, x = q[1] / n, y = q[2] / n, z = q[3] / n;
    return new Float32Array([
      1 - 2 * (y * y + z * z), 2 * (x * y + w * z), 2 * (x * z - w * y), 0,
      2 * (x * y - w * z), 1 - 2 * (x * x + z * z), 2 * (y * z + w * x), 0,
      2 * (x * z + w * y), 2 * (y * z - w * x), 1 - 2 * (x * x + y * y), 0,
      0, 0, 0, 1,
    ]);
  }

  function hexToRgb01(hex) {
    const clean = (hex || "#EAEEF5").replace("#", "");
    const v = parseInt(clean.length === 3
      ? clean.split("").map((ch) => ch + ch).join("")
      : clean, 16);
    if (Number.isNaN(v)) return [0.9, 0.92, 0.95];
    return [((v >> 16) & 255) / 255, ((v >> 8) & 255) / 255, (v & 255) / 255];
  }

  const KIND_BASE = 0;
  const KIND_LEG = 1;
  const KIND_WHEEL = 2;
  const KIND_ROLLER = 3;
  const KIND_GIMBAL_YAW = 4;
  const KIND_GIMBAL_PITCH = 5;
  const KIND_MONITOR = 6;

  const ROLES = [
    "rear_hip",
    "shin_joint",
    "wheel",
    "front_hip",
    "two_hole_coupler_joint",
    "three_hole_rocker_joint",
    "upper_tie_joint",
  ];

  class CadViewport {
    constructor() {
      this.canvas = null;
      this.gl = null;
      this.fallback2d = false;
      this.loading = false;
      this.loaded = false;
      this.loadError = "";
      this.az = 37;
      this.el = 20;
      this.zoom = 1.0;
      this.tareMode = "none"; // "none" | "yaw" | "full"
      this.tareQuat = [1, 0, 0, 0];
      this.wheelAngle = [0, 0];
      this.lastMs = 0;
      this.linksCount = 0;
      this.parents = [];
      this.origins = [];
      this.axes = [];
      this.rpysDeg = [];
      this.slots = [];
      this.linkKinds = [];
      this.models = [];
      this.buffers = [];
      this.counts = [];
      this.picoVertices = 0;
      this.program = null;
      this.uMatrix = null;
      this.uColor = null;
      this._rawAssetCache = null;
    }

    async ensureAssets() {
      if (this._rawAssetCache) return this._rawAssetCache;
      if (this.loading) return null;
      this.loading = true;
      try {
        const [manifestRes, meshRes] = await Promise.all([
          fetch("/assets/chassis/binding.json"),
          fetch("/assets/chassis/cad.mesh"),
        ]);
        if (!manifestRes.ok || !meshRes.ok) {
          throw new Error(`HTTP ${manifestRes.status}/${meshRes.status}`);
        }
        const manifest = await manifestRes.json();
        const meshBuf = await meshRes.arrayBuffer();
        this._rawAssetCache = { manifest, meshBuf };
        return this._rawAssetCache;
      } catch (err) {
        this.loadError = err.message || "無法載入 3D CAD 資產";
        this.fallback2d = true;
        return null;
      } finally {
        this.loading = false;
      }
    }

    async attach(canvas) {
      if (!canvas) return;
      if (this.canvas === canvas && (this.loaded || this.fallback2d)) return;
      this.canvas = canvas;
      this.loaded = false;
      this.buffers = [];
      this.counts = [];

      const gl = canvas.getContext("webgl", { antialias: true, alpha: false })
        || canvas.getContext("experimental-webgl");
      if (!gl) {
        this.fallback2d = true;
        return;
      }
      this.gl = gl;

      const assets = await this.ensureAssets();
      if (!assets) {
        this.fallback2d = true;
        return;
      }
      try {
        this._initGlScene(gl, assets.manifest, assets.meshBuf);
        this.loaded = true;
        this.fallback2d = false;
      } catch (err) {
        this.loadError = err.message || "WebGL 初始化失敗";
        this.fallback2d = true;
      }
    }

    _initGlScene(gl, manifest, meshBuf) {
      const links = manifest.links || [];
      this.picoVertices = manifest.picoRegionVertices || 0;
      const size = links.length;
      this.linksCount = size;
      this.models = Array.from({ length: size }, () => mat4Identity());
      this.parents = new Int32Array(size);
      this.origins = Array.from({ length: size }, () => [0, 0, 0]);
      this.axes = Array.from({ length: size }, () => [0, 0, 0]);
      this.rpysDeg = Array.from({ length: size }, () => [0, 0, 0]);
      this.slots = new Int32Array(size).fill(-1);
      this.linkKinds = new Int32Array(size).fill(KIND_BASE);

      const idxByName = new Map();
      links.forEach((name, idx) => idxByName.set(name, idx));

      for (const row of manifest.joints || []) {
        const name = row[0];
        const parentName = row[1];
        const childName = row[2];
        const child = idxByName.get(childName);
        const parent = idxByName.get(parentName);
        this.parents[child] = parent;
        this.origins[child] = row[3];
        this.axes[child] = row[4];
        const rpy = row[5];
        if (rpy && rpy.length >= 3) {
          this.rpysDeg[child] = [rpy[0] * RAD_TO_DEG, rpy[1] * RAD_TO_DEG, rpy[2] * RAD_TO_DEG];
        }
        if (name === "gimbal_yaw") {
          this.slots[child] = 14;
          this.linkKinds[child] = KIND_GIMBAL_YAW;
        } else if (name === "gimbal_pitch") {
          this.slots[child] = 15;
          this.linkKinds[child] = KIND_GIMBAL_PITCH;
        } else if (name.startsWith("gw_")) {
          this.slots[child] = -1;
          this.linkKinds[child] = KIND_ROLLER;
        } else if (this.axes[child][0] === 0 && this.axes[child][1] === 0 && this.axes[child][2] === 0) {
          this.slots[child] = -1;
          this.linkKinds[child] = childName === "speed_monitor_17mm" ? KIND_MONITOR : KIND_LEG;
        } else {
          const us = name.indexOf("_");
          const suffix = us >= 0 ? name.slice(us + 1) : name;
          const role = ROLES.indexOf(suffix);
          if (role < 0) throw new Error("Unknown joint role: " + name);
          this.slots[child] = role + (name.startsWith("right_") ? 7 : 0);
          this.linkKinds[child] = role === 2 ? KIND_WHEEL : KIND_LEG;
        }
      }

      const dv = new DataView(meshBuf);
      let off = 0;
      const totalSegs = size * 2;
      this.buffers = new Array(totalSegs);
      this.counts = new Int32Array(totalSegs);
      for (let i = 0; i < totalSegs; i++) {
        const byteLen = dv.getInt32(off, false);
        off += 4;
        const slice = meshBuf.slice(off, off + byteLen);
        off += byteLen;
        this.counts[i] = Math.floor(byteLen / 6);
        const buf = gl.createBuffer();
        gl.bindBuffer(gl.ARRAY_BUFFER, buf);
        gl.bufferData(gl.ARRAY_BUFFER, new Int16Array(slice), gl.STATIC_DRAW);
        this.buffers[i] = buf;
      }

      const vsSrc = "attribute vec3 v;uniform mat4 m;void main(){gl_Position=m*vec4(v*0.00001,1.0);}";
      const fsSrc = "precision mediump float;uniform vec3 c;void main(){gl_FragColor=vec4(c,1.0);}";
      const prog = gl.createProgram();
      const compile = (type, src) => {
        const sh = gl.createShader(type);
        gl.shaderSource(sh, src);
        gl.compileShader(sh);
        gl.attachShader(prog, sh);
        gl.deleteShader(sh);
      };
      compile(gl.VERTEX_SHADER, vsSrc);
      compile(gl.FRAGMENT_SHADER, fsSrc);
      gl.bindAttribLocation(prog, 0, "v");
      gl.linkProgram(prog);
      gl.useProgram(prog);
      gl.enableVertexAttribArray(0);
      this.program = prog;
      this.uMatrix = gl.getUniformLocation(prog, "m");
      this.uColor = gl.getUniformLocation(prog, "c");
      gl.enable(gl.DEPTH_TEST);
      gl.depthFunc(gl.LEQUAL);
      gl.polygonOffset(1.0, 2.0);
    }

    setCameraPreset(preset) {
      if (preset === "iso" || preset === "reset") {
        this.az = 37; this.el = 20; this.zoom = 1.0;
      } else if (preset === "side") {
        this.az = 0; this.el = 0;
      } else if (preset === "front") {
        this.az = 90; this.el = 0;
      } else if (preset === "top") {
        this.az = 0; this.el = 89;
      }
    }

    setTare(mode, tlm) {
      this.tareMode = mode;
      if (mode === "none" || !tlm) {
        this.tareQuat = [1, 0, 0, 0];
        return;
      }
      if (mode === "yaw") {
        const halfYaw = -0.5 * (tlm.yaw_deg || 0) * DEG_TO_RAD;
        this.tareQuat = [Math.cos(halfYaw), 0, 0, Math.sin(halfYaw)];
      } else if (mode === "full") {
        const n = Math.hypot(tlm.qw, tlm.qx, tlm.qy, tlm.qz) || 1;
        this.tareQuat = [tlm.qw / n, -tlm.qx / n, -tlm.qy / n, -tlm.qz / n];
      }
    }

    render(tlm, ext, leftPose, rightPose, palette) {
      if (!this.canvas) return;
      const dpr = Math.min(2.5, window.devicePixelRatio || 1);
      const cw = Math.max(1, this.canvas.clientWidth);
      const ch = Math.max(1, this.canvas.clientHeight);
      const pw = Math.round(cw * dpr);
      const ph = Math.round(ch * dpr);
      if (this.canvas.width !== pw || this.canvas.height !== ph) {
        this.canvas.width = pw;
        this.canvas.height = ph;
      }

      const nowMs = performance.now();
      if (tlm && this.lastMs > 0) {
        const dt = nowMs - this.lastMs;
        if (dt > 0 && dt < 200) {
          const dq = tlm.dq_wheel_rad_s || [0, 0];
          for (let i = 0; i < 2; i++) {
            this.wheelAngle[i] = (this.wheelAngle[i] + (dq[i] || 0) * (dt / 1000)) % (Math.PI * 2);
          }
        }
      }
      this.lastMs = nowMs;

      if (this.fallback2d || !this.loaded || !this.gl) {
        this._renderFallback2d(cw, ch, dpr, tlm, ext, leftPose, rightPose, palette);
        return;
      }

      const gl = this.gl;
      gl.viewport(0, 0, pw, ph);
      const bg = hexToRgb01(palette.bg);
      gl.clearColor(bg[0], bg[1], bg[2], 1.0);
      gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);

      const aspect = cw / Math.max(1, ch);
      const scale = Math.min(2.04, 2.25 * aspect) * this.zoom;
      const view = mat4Identity();
      mat4Scale(view, scale / aspect, scale, -1);
      mat4Rotate(view, this.el - 90, 1, 0, 0);
      mat4Rotate(view, this.az - 90, 0, 0, 1);
      mat4Translate(view, view, 0, 0, 0.055);

      const rawQ = tlm ? [tlm.qw, tlm.qx, tlm.qy, tlm.qz] : [1, 0, 0, 0];
      const dispQ = this.tareMode === "none" ? rawQ : quatMul(this.tareQuat, rawQ);
      this.models[0].set(quatToColMajorMat4(dispQ));

      const angles = new Float32Array(16);
      const sides = [leftPose, rightPose];
      for (let side = 0; side < 2; side++) {
        const leg = sides[side];
        const base = side * 7;
        if (leg) {
          angles[base] = leg.q_rear_rad || 0;
          angles[base + 1] = leg.knee_rel_angle_rad || 0;
          angles[base + 2] = this.wheelAngle[side];
          angles[base + 3] = leg.q_front_rad || 0;
          angles[base + 4] = leg.coupler_rel_angle_rad || 0;
          angles[base + 5] = leg.knee_rel_angle_rad || 0;
          angles[base + 6] = -(leg.knee_rel_angle_rad || 0);
        }
      }
      angles[14] = ext ? (ext.gimbal_yaw_rad || 0) : 0;
      angles[15] = ext ? (ext.gimbal_pitch_rad || 0) : 0;

      for (let i = 1; i < this.linksCount; i++) {
        const o = this.origins[i];
        mat4Translate(this.models[i], this.models[this.parents[i]], o[0], o[1], o[2]);
        const rpy = this.rpysDeg[i];
        if (rpy[2] !== 0) mat4Rotate(this.models[i], rpy[2], 0, 0, 1);
        if (rpy[1] !== 0) mat4Rotate(this.models[i], rpy[1], 0, 1, 0);
        if (rpy[0] !== 0) mat4Rotate(this.models[i], rpy[0], 1, 0, 0);
        const slot = this.slots[i];
        if (slot >= 0) {
          const ax = this.axes[i];
          if (ax[0] !== 0 || ax[1] !== 0 || ax[2] !== 0) {
            mat4Rotate(this.models[i], angles[slot] * RAD_TO_DEG, ax[0], ax[1], ax[2]);
          }
        }
      }

      const depthRgb = hexToRgb01(palette.surface);
      const kindRgb = [
        hexToRgb01(palette.cad1),
        hexToRgb01(palette.cad2),
        hexToRgb01(palette.cad1),
        hexToRgb01(palette.cad4),
        hexToRgb01(palette.cad3),
        hexToRgb01(palette.cad5),
        hexToRgb01(palette.cad4),
      ];
      const mvp = new Float32Array(16);

      gl.useProgram(this.program);
      gl.enableVertexAttribArray(0);
      for (let pass = 0; pass <= 1; pass++) {
        if (pass === 0) gl.enable(gl.POLYGON_OFFSET_FILL);
        else gl.disable(gl.POLYGON_OFFSET_FILL);

        for (let i = 0; i < this.linksCount; i++) {
          mat4Mul(mvp, view, this.models[i]);
          gl.uniformMatrix4fv(this.uMatrix, false, mvp);
          const c = pass === 0 ? depthRgb : kindRgb[this.linkKinds[i]] || kindRgb[0];
          gl.uniform3f(this.uColor, c[0], c[1], c[2]);

          const b = i * 2 + pass;
          gl.bindBuffer(gl.ARRAY_BUFFER, this.buffers[b]);
          gl.vertexAttribPointer(0, 3, gl.SHORT, false, 0, 0);
          const highlight = i === 0 && pass === 1 ? this.picoVertices : 0;
          const cnt = this.counts[b] - highlight;
          if (cnt > 0) {
            gl.drawArrays(pass === 0 ? gl.TRIANGLES : gl.LINES, 0, cnt);
          }
          if (highlight > 0) {
            gl.uniform3f(this.uColor, 1.0, 0.32, 0.85);
            gl.drawArrays(gl.LINES, cnt, highlight);
          }
        }
      }
    }

    _renderFallback2d(w, h, dpr, tlm, ext, leftPose, rightPose, palette) {
      const ctx = this.canvas.getContext("2d");
      if (!ctx) return;
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      ctx.fillStyle = palette.bg;
      ctx.fillRect(0, 0, w, h);
      for (let x = 0; x < w; x += 16) {
        ctx.fillStyle = palette.matrixFaint;
        ctx.fillRect(x, 0, 1, h);
      }
      for (let y = 0; y < h; y += 16) {
        ctx.fillStyle = palette.matrixFaint;
        ctx.fillRect(0, y, w, 1);
      }

      const az = this.az * DEG_TO_RAD;
      const el = this.el * DEG_TO_RAD;
      const s = Math.min(w, h) * 1.15 * this.zoom;
      const proj = ([x, y, z]) => [
        w / 2 + s * (x * Math.cos(az) - y * Math.sin(az)),
        h / 2 - s * ((x * Math.sin(az) + y * Math.cos(az)) * Math.sin(el) + (z - 0.1) * Math.cos(el)),
      ];
      const seg = (a, b, col, lw = 1.5) => {
        const pa = proj(a), pb = proj(b);
        ctx.strokeStyle = col;
        ctx.lineWidth = lw;
        ctx.beginPath();
        ctx.moveTo(pa[0], pa[1]);
        ctx.lineTo(pb[0], pb[1]);
        ctx.stroke();
      };

      for (let i = -3; i <= 3; i++) {
        seg([i * 0.1, -0.3, -0.25], [i * 0.1, 0.3, -0.25], palette.hairline, 1);
        seg([-0.3, i * 0.1, -0.25], [0.3, i * 0.1, -0.25], palette.hairline, 1);
      }

      const cw = 0.18, cd = 0.16, ch = 0.055;
      const boxPts = [
        [-cw, -cd, -ch], [cw, -cd, -ch], [cw, cd, -ch], [-cw, cd, -ch],
        [-cw, -cd, ch], [cw, -cd, ch], [cw, cd, ch], [-cw, cd, ch],
      ];
      const edges = [[0,1],[1,2],[2,3],[3,0],[4,5],[5,6],[6,7],[7,4],[0,4],[1,5],[2,6],[3,7]];
      edges.forEach(([i, j]) => seg(boxPts[i], boxPts[j], palette.cad1, 1.8));

      const sides = [leftPose, rightPose];
      sides.forEach((pose, idx) => {
        const y = idx === 0 ? 0.2 : -0.2;
        const col = idx === 0 ? palette.cad5 : palette.cad2;
        if (pose) {
          const O = [pose.hip_o[0], y, pose.hip_o[1]];
          const K = [pose.knee_bearing_k[0], y, pose.knee_bearing_k[1]];
          const W = [pose.wheel_axle_w[0], y, pose.wheel_axle_w[1]];
          seg(O, K, col, 3);
          seg(K, W, col, 3);
        }
      });

      const gy = ext ? (ext.gimbal_yaw_rad || 0) : 0;
      seg([0, 0, ch], [0.16 * Math.cos(gy), 0.16 * Math.sin(gy), ch + 0.1], palette.cad3, 2.5);
    }
  }

  function drawSagittalLeg(canvas, pose, sideIdx, palette) {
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
    g.fillStyle = palette.bg;
    g.fillRect(0, 0, w, h);

    for (let x = 0; x < w; x += 12) { g.fillStyle = palette.matrixFaint; g.fillRect(x, 0, 1, h); }
    for (let y = 0; y < h; y += 12) { g.fillStyle = palette.matrixFaint; g.fillRect(0, y, w, 1); }

    if (!pose) return;
    const scale = Math.min(w / 0.56, h / 0.52);
    const ox = w * 0.45;
    const oy = h * 0.18;
    const pt = ([fwd, up]) => [ox + fwd * scale, oy - up * scale];
    const line = (a, b, col, lw = 2) => {
      const pa = pt(a), pb = pt(b);
      g.strokeStyle = col; g.lineWidth = lw;
      g.beginPath(); g.moveTo(pa[0], pa[1]); g.lineTo(pb[0], pb[1]); g.stroke();
    };
    const pin = (p, sz, col) => {
      const [px, py] = pt(p);
      g.fillStyle = col;
      g.fillRect(px - sz / 2, py - sz / 2, sz, sz);
    };

    // Wheel tire outline
    const [wx, wy] = pt(pose.wheel_axle_w);
    const wr = 0.075 * scale;
    g.strokeStyle = palette.cad1;
    g.lineWidth = 2;
    g.beginPath();
    g.arc(wx, wy, wr, 0, Math.PI * 2);
    g.stroke();

    // Virtual leg dashed
    g.save();
    g.setLineDash([4, 4]);
    line(pose.hip_o, pose.wheel_axle_w, palette.cad4, 1.5);
    g.restore();

    const mainCol = sideIdx === 0 ? palette.cad5 : palette.cad2;
    // Closed-chain bars: O-A, A-C, E-C, E-F, F-Q, O-K, K-W
    line(pose.hip_o, pose.front_pin_a, palette.ink2, 2.2);
    line(pose.front_pin_a, pose.rocker_pin_c, palette.cad3, 2);
    line(pose.thigh_pin_e, pose.rocker_pin_c, mainCol, 2.4);
    line(pose.thigh_pin_e, pose.rocker_tie_pin_f, mainCol, 2);
    line(pose.rocker_tie_pin_f, pose.shin_tie_pin_q, palette.cad4, 2);
    line(pose.hip_o, pose.knee_bearing_k, mainCol, 4.2);
    line(pose.knee_bearing_k, pose.wheel_axle_w, mainCol, 3.6);

    [pose.hip_o, pose.front_pin_a, pose.rocker_pin_c, pose.thigh_pin_e, pose.knee_bearing_k, pose.rocker_tie_pin_f, pose.shin_tie_pin_q, pose.wheel_axle_w]
      .forEach((p, idx) => pin(p, idx === 0 || idx === 4 ? 7 : 5, palette.ink));
  }

  function drawAdi(canvas, rollDeg, pitchDeg, palette) {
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
    g.clearRect(0, 0, w, h);

    const pitchPx = (pitchDeg || 0) * 2.2;
    const rollRad = (rollDeg || 0) * DEG_TO_RAD;
    g.save();
    g.translate(w / 2, h / 2 + pitchPx);
    g.rotate(rollRad);
    g.fillStyle = palette.accent;
    g.fillRect(-w * 2, -h * 2, w * 4, h * 2);
    g.fillStyle = palette.bg;
    g.fillRect(-w * 2, 0, w * 4, h * 2);
    g.strokeStyle = "#FFFFFF";
    g.lineWidth = 1.2;
    for (let i = -5; i <= 5; i++) {
      const half = i === 0 ? w : (i % 2 ? 16 : 32);
      g.beginPath();
      g.moveTo(-half, i * 11);
      g.lineTo(half, i * 11);
      g.stroke();
    }
    g.restore();

    // Amber fixed aircraft reference
    g.fillStyle = palette.caution;
    g.fillRect(w / 2 - 40, h / 2 - 1.5, 30, 3);
    g.fillRect(w / 2 + 10, h / 2 - 1.5, 30, 3);
    g.fillRect(w / 2 - 2, h / 2 - 2, 4, 4);
  }

  global.MC02Cad = { CadViewport, drawSagittalLeg, drawAdi };
})(window);
