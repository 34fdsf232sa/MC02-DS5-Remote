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
      this.ghostModels = [];
      this.buffers = [];
      this.counts = [];
      this.picoVertices = 0;
      this.program = null;
      this.uMatrix = null;
      this.uColor = null;
      this.uScale = null;
      this.gridBuf = null;
      this.gridCount = 0;
      this.axisXBuf = null;
      this.axisXCount = 0;
      this.axisYBuf = null;
      this.axisYCount = 0;
      this._rawAssetCache = null;
      this.guideData = null;
      this.guideRow = null;
      this.targetGhostRow = null;
      this.lastBaseZ = 0.193;
      this.guideLoading = false;
      this.guideLoadError = "";
      this.guideStatusCode = 0;
    }

    async loadGuideAnimation(url = "/assets/chassis/p2_guide.json") {
      if (this.guideData) {
        return {
          ok: true,
          version: this.guideData.version,
          clips: this.guideData.clips,
          columns: this.guideData.columns,
          meta: this.guideData.meta,
          status: 200,
          error: "",
        };
      }
      if (this.guideLoading) {
        return { ok: false, status: 0, error: "載入中…", clips: {} };
      }
      this.guideLoading = true;
      this.guideLoadError = "";
      try {
        const res = await fetch(url, { cache: "no-store" });
        this.guideStatusCode = res.status;
        if (!res.ok) {
          let errMsg = `HTTP ${res.status}`;
          try {
            const j = await res.json();
            if (j && j.error) errMsg = j.error;
          } catch (_) {}
          this.guideLoadError = errMsg;
          return { ok: false, status: res.status, error: errMsg, clips: {} };
        }
        const raw = await res.json();
        const clipNames = ["calibrate", "manual", "stand", "stand_p5"];
        const clips = {};
        const srcClips = (raw && typeof raw.clips === "object" && raw.clips) ? raw.clips : {};
        for (const name of clipNames) {
          const entry = raw[name] ?? srcClips[name];
          if (Array.isArray(entry) && entry.length > 0) {
            clips[name] = entry;
          } else if (entry && Array.isArray(entry.frames) && entry.frames.length > 0) {
            clips[name] = entry.frames;
          } else if (entry && Array.isArray(entry.rows) && entry.rows.length > 0) {
            clips[name] = entry.rows;
          }
        }
        this.guideData = {
          version: raw.version || 1,
          columns: Array.isArray(raw.columns) ? raw.columns : [],
          jointOrder: Array.isArray(raw.joint_order) ? raw.joint_order : [],
          clips,
          meta: raw.meta || raw.phases || {},
        };
        return {
          ok: true,
          version: this.guideData.version,
          clips,
          columns: this.guideData.columns,
          meta: this.guideData.meta,
          status: 200,
          error: "",
        };
      } catch (err) {
        this.guideLoadError = err.message || "p2_guide.json 載入失敗";
        return { ok: false, status: this.guideStatusCode || 0, error: this.guideLoadError, clips: {} };
      } finally {
        this.guideLoading = false;
      }
    }

    getGuideClips() {
      return this.guideData ? this.guideData.clips : {};
    }

    setGuideFrame(row, opts = {}) {
      this.guideRow = Array.isArray(row) && row.length >= 22 ? row : null;
      if (opts && Object.prototype.hasOwnProperty.call(opts, "ghostRow")) {
        this.targetGhostRow = Array.isArray(opts.ghostRow) && opts.ghostRow.length >= 22
          ? opts.ghostRow
          : null;
      }
    }

    setTargetGhost(row) {
      this.targetGhostRow = Array.isArray(row) && row.length >= 22 ? row : null;
    }

    getFrameBaseZ() {
      return this.lastBaseZ;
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
      this.ghostModels = Array.from({ length: size }, () => mat4Identity());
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

      const vsSrc = "attribute vec3 v;uniform mat4 m;uniform float uScale;void main(){gl_Position=m*vec4(v*uScale,1.0);}";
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
      this.uScale = gl.getUniformLocation(prog, "uScale");
      gl.enable(gl.DEPTH_TEST);
      gl.depthFunc(gl.LEQUAL);
      gl.polygonOffset(1.0, 2.0);

      this._initWorldHelpers(gl);
    }

    _initWorldHelpers(gl) {
      // World Z = 0 reference grid, 0.10 m spacing across [-0.60, +0.60] m
      const gridVerts = [];
      for (let i = -6; i <= 6; i++) {
        const p = i * 0.1;
        gridVerts.push(p, -0.6, 0.0, p, 0.6, 0.0);
        gridVerts.push(-0.6, p, 0.0, 0.6, p, 0.0);
      }
      this.gridCount = gridVerts.length / 3;
      this.gridBuf = gl.createBuffer();
      gl.bindBuffer(gl.ARRAY_BUFFER, this.gridBuf);
      gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(gridVerts), gl.STATIC_DRAW);

      // +X FRONT arrow at Z = 0.002 m plus small vector "X" glyph at tip
      const axX = [
        0.0, 0.0, 0.002, 0.44, 0.0, 0.002,
        0.0, 0.004, 0.002, 0.42, 0.004, 0.002,
        0.0, -0.004, 0.002, 0.42, -0.004, 0.002,
        0.44, 0.0, 0.002, 0.36, 0.048, 0.002,
        0.44, 0.0, 0.002, 0.36, -0.048, 0.002,
        0.47, -0.025, 0.002, 0.52, 0.025, 0.002,
        0.47, 0.025, 0.002, 0.52, -0.025, 0.002,
      ];
      this.axisXCount = axX.length / 3;
      this.axisXBuf = gl.createBuffer();
      gl.bindBuffer(gl.ARRAY_BUFFER, this.axisXBuf);
      gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(axX), gl.STATIC_DRAW);

      // +Y LEFT reference tick at Z = 0.002 m
      const axY = [
        0.0, 0.0, 0.002, 0.0, 0.24, 0.002,
        0.0, 0.24, 0.002, 0.03, 0.19, 0.002,
        0.0, 0.24, 0.002, -0.03, 0.19, 0.002,
      ];
      this.axisYCount = axY.length / 3;
      this.axisYBuf = gl.createBuffer();
      gl.bindBuffer(gl.ARRAY_BUFFER, this.axisYBuf);
      gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(axY), gl.STATIC_DRAW);
    }

    _solveLinkModels(modelsOut, bx, by, bz, dispQ, angles) {
      const baseM = quatToColMajorMat4(dispQ);
      baseM[12] = bx;
      baseM[13] = by;
      baseM[14] = bz;
      modelsOut[0].set(baseM);
      for (let i = 1; i < this.linksCount; i++) {
        const o = this.origins[i];
        mat4Translate(modelsOut[i], modelsOut[this.parents[i]], o[0], o[1], o[2]);
        const rpy = this.rpysDeg[i];
        if (rpy[2] !== 0) mat4Rotate(modelsOut[i], rpy[2], 0, 0, 1);
        if (rpy[1] !== 0) mat4Rotate(modelsOut[i], rpy[1], 0, 1, 0);
        if (rpy[0] !== 0) mat4Rotate(modelsOut[i], rpy[0], 1, 0, 0);
        const slot = this.slots[i];
        if (slot >= 0) {
          const ax = this.axes[i];
          if (ax[0] !== 0 || ax[1] !== 0 || ax[2] !== 0) {
            mat4Rotate(modelsOut[i], angles[slot] * RAD_TO_DEG, ax[0], ax[1], ax[2]);
          }
        }
      }
    }

    _rowToPose(row) {
      const bx = Number(row[1]) || 0;
      const by = Number(row[2]) || 0;
      const bz = Number(row[3]) || 0;
      const dispQ = [
        Number(row[4]) || 1,
        Number(row[5]) || 0,
        Number(row[6]) || 0,
        Number(row[7]) || 0,
      ];
      const angles = new Float32Array(16);
      for (let i = 0; i < 14; i++) {
        angles[i] = Number(row[8 + i]) || 0;
      }
      return { bx, by, bz, dispQ, angles };
    }

    _estimateLiveBaseZ(leftPose, rightPose) {
      const wzL = leftPose && leftPose.wheel_axle_w ? -leftPose.wheel_axle_w[1] : null;
      const wzR = rightPose && rightPose.wheel_axle_w ? -rightPose.wheel_axle_w[1] : null;
      if (wzL === null && wzR === null) return 0.193;
      const maxDrop = Math.max(wzL ?? 0.118, wzR ?? 0.118);
      return Math.max(0.12, Math.min(0.48, maxDrop + 0.075));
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
      if (!this.guideRow && tlm && this.lastMs > 0) {
        const dt = nowMs - this.lastMs;
        if (dt > 0 && dt < 200) {
          const dq = tlm.dq_wheel_rad_s || [0, 0];
          for (let i = 0; i < 2; i++) {
            this.wheelAngle[i] = (this.wheelAngle[i] + (dq[i] || 0) * (dt / 1000)) % (Math.PI * 2);
          }
        }
      }
      this.lastMs = nowMs;

      let bx = 0, by = 0, bz = 0.193, dispQ = [1, 0, 0, 0];
      const angles = new Float32Array(16);
      if (this.guideRow) {
        const gp = this._rowToPose(this.guideRow);
        bx = gp.bx; by = gp.by; bz = gp.bz; dispQ = gp.dispQ;
        angles.set(gp.angles);
      } else {
        const rawQ = tlm ? [tlm.qw, tlm.qx, tlm.qy, tlm.qz] : [1, 0, 0, 0];
        dispQ = this.tareMode === "none" ? rawQ : quatMul(this.tareQuat, rawQ);
        bz = this._estimateLiveBaseZ(leftPose, rightPose);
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
      }
      this.lastBaseZ = bz;

      if (this.fallback2d || !this.loaded || !this.gl) {
        this._renderFallback2d(cw, ch, dpr, tlm, ext, leftPose, rightPose, palette, bz, bx, by);
        return;
      }

      const gl = this.gl;
      gl.viewport(0, 0, pw, ph);
      const bg = hexToRgb01(palette.stage || palette.bg);
      gl.clearColor(bg[0], bg[1], bg[2], 1.0);
      gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);

      const ghostZ = this.targetGhostRow ? (Number(this.targetGhostRow[3]) || 0) : 0;
      const frameZ = Math.max(bz, ghostZ);
      const focusZ = Math.max(0.0, frameZ) * 0.72 + 0.04;
      const spanHalf = Math.max(0.44, (frameZ + 0.32) * 0.62);
      const aspect = cw / Math.max(1, ch);
      const fitScale = 0.90 / spanHalf;
      const scale = Math.min(fitScale, 2.25 * aspect) * this.zoom;

      const view = mat4Identity();
      mat4Scale(view, scale / aspect, scale, -0.45);
      mat4Rotate(view, this.el - 90, 1, 0, 0);
      mat4Rotate(view, this.az - 90, 0, 0, 1);
      mat4Translate(view, view, -bx * 0.35, -by * 0.35, -focusZ);

      this._solveLinkModels(this.models, bx, by, bz, dispQ, angles);

      const depthRgb = hexToRgb01(palette.stage || palette.surface);
      const kindRgb = [
        hexToRgb01(palette.cad1),
        hexToRgb01(palette.cad2),
        hexToRgb01(palette.cad1),
        hexToRgb01(palette.cad4),
        hexToRgb01(palette.cad3),
        hexToRgb01(palette.cad5),
        hexToRgb01(palette.cad4),
      ];
      const gridRgb = hexToRgb01(palette.hairline || palette.matrixStrong);
      const xRgb = hexToRgb01(palette.spot || palette.pass);
      const yRgb = hexToRgb01(palette.cobalt || palette.accentSoft);
      const ghostRgb = hexToRgb01(palette.caution);
      const mvp = new Float32Array(16);

      gl.useProgram(this.program);
      gl.enableVertexAttribArray(0);

      // 1) World Z = 0 reference grid and +X FRONT / +Y LEFT arrows (meter-scale: uScale = 1.0)
      gl.disable(gl.POLYGON_OFFSET_FILL);
      gl.uniform1f(this.uScale, 1.0);
      gl.uniformMatrix4fv(this.uMatrix, false, view);
      if (this.gridBuf && this.gridCount > 0) {
        gl.uniform3f(this.uColor, gridRgb[0], gridRgb[1], gridRgb[2]);
        gl.bindBuffer(gl.ARRAY_BUFFER, this.gridBuf);
        gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 0, 0);
        gl.drawArrays(gl.LINES, 0, this.gridCount);
      }
      if (this.axisXBuf && this.axisXCount > 0) {
        gl.uniform3f(this.uColor, xRgb[0], xRgb[1], xRgb[2]);
        gl.bindBuffer(gl.ARRAY_BUFFER, this.axisXBuf);
        gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 0, 0);
        gl.drawArrays(gl.LINES, 0, this.axisXCount);
      }
      if (this.axisYBuf && this.axisYCount > 0) {
        gl.uniform3f(this.uColor, yRgb[0], yRgb[1], yRgb[2]);
        gl.bindBuffer(gl.ARRAY_BUFFER, this.axisYBuf);
        gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 0, 0);
        gl.drawArrays(gl.LINES, 0, this.axisYCount);
      }

      // 2) 38-link CAD int16 mesh (0.00001 scale)
      gl.uniform1f(this.uScale, 0.00001);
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
            gl.uniform3f(this.uColor, 0.17, 1.0, 0.60);
            gl.drawArrays(gl.LINES, cnt, highlight);
          }
        }
      }

      // 3) Optional amber wireframe target ghost overlay
      if (this.targetGhostRow) {
        const gPose = this._rowToPose(this.targetGhostRow);
        this._solveLinkModels(this.ghostModels, gPose.bx, gPose.by, gPose.bz, gPose.dispQ, gPose.angles);
        gl.depthMask(false);
        gl.disable(gl.POLYGON_OFFSET_FILL);
        gl.uniform1f(this.uScale, 0.00001);
        gl.uniform3f(this.uColor, ghostRgb[0], ghostRgb[1], ghostRgb[2]);
        // Draw core chassis + leg wireframe links (0..14) for clean unambiguous target ghost
        const maxGhostLinks = Math.min(this.linksCount, 15);
        for (let i = 0; i < maxGhostLinks; i++) {
          mat4Mul(mvp, view, this.ghostModels[i]);
          gl.uniformMatrix4fv(this.uMatrix, false, mvp);
          const b = i * 2 + 1;
          gl.bindBuffer(gl.ARRAY_BUFFER, this.buffers[b]);
          gl.vertexAttribPointer(0, 3, gl.SHORT, false, 0, 0);
          const cnt = this.counts[b];
          if (cnt > 0) gl.drawArrays(gl.LINES, 0, cnt);
        }
        gl.depthMask(true);
      }
    }

    _renderFallback2d(w, h, dpr, tlm, ext, leftPose, rightPose, palette, baseZ = 0.193, baseX = 0, baseY = 0) {
      const ctx = this.canvas.getContext("2d");
      if (!ctx) return;
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      ctx.fillStyle = palette.stage || palette.bg;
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
      const frameZ = Math.max(baseZ, this.targetGhostRow ? (Number(this.targetGhostRow[3]) || 0) : 0);
      const focusZ = Math.max(0.0, frameZ) * 0.72 + 0.04;
      const s = Math.min(w, h) * (0.98 / Math.max(0.88, (frameZ + 0.32) * 1.24)) * this.zoom;
      const proj = ([x, y, z]) => [
        w / 2 + s * (x * Math.cos(az) - y * Math.sin(az)),
        h / 2 - s * ((x * Math.sin(az) + y * Math.cos(az)) * Math.sin(el) + (z - focusZ) * Math.cos(el)),
      ];
      const seg = (a, b, col, lw = 1.5, dash = null) => {
        const pa = proj(a), pb = proj(b);
        ctx.save();
        if (dash) ctx.setLineDash(dash);
        ctx.strokeStyle = col;
        ctx.lineWidth = lw;
        ctx.beginPath();
        ctx.moveTo(pa[0], pa[1]);
        ctx.lineTo(pb[0], pb[1]);
        ctx.stroke();
        ctx.restore();
      };

      // World Z = 0 grid (0.10 m spacing)
      for (let i = -6; i <= 6; i++) {
        seg([i * 0.1, -0.6, 0], [i * 0.1, 0.6, 0], palette.matrixStrong, 1);
        seg([-0.6, i * 0.1, 0], [0.6, i * 0.1, 0], palette.matrixStrong, 1);
      }
      // +X FRONT arrow
      seg([0, 0, 0.002], [0.44, 0, 0.002], palette.pass, 2.2);
      seg([0.44, 0, 0.002], [0.36, 0.048, 0.002], palette.pass, 2.2);
      seg([0.44, 0, 0.002], [0.36, -0.048, 0.002], palette.pass, 2.2);
      const tip = proj([0.48, 0, 0.002]);
      ctx.fillStyle = palette.passInk;
      ctx.font = "700 10px monospace";
      ctx.fillText("+X FRONT", tip[0] + 4, tip[1] + 3);

      const drawBox = (cx, cy, cz, col, dash = null) => {
        const cw2 = 0.18, cd2 = 0.16, ch2 = 0.055;
        const pts = [
          [cx - cw2, cy - cd2, cz - ch2], [cx + cw2, cy - cd2, cz - ch2],
          [cx + cw2, cy + cd2, cz - ch2], [cx - cw2, cy + cd2, cz - ch2],
          [cx - cw2, cy - cd2, cz + ch2], [cx + cw2, cy - cd2, cz + ch2],
          [cx + cw2, cy + cd2, cz + ch2], [cx - cw2, cy + cd2, cz + ch2],
        ];
        [[0,1],[1,2],[2,3],[3,0],[4,5],[5,6],[6,7],[7,4],[0,4],[1,5],[2,6],[3,7]]
          .forEach(([i, j]) => seg(pts[i], pts[j], col, 1.8, dash));
      };
      if (this.targetGhostRow) {
        drawBox(Number(this.targetGhostRow[1]) || 0, Number(this.targetGhostRow[2]) || 0, Number(this.targetGhostRow[3]) || 0.35, palette.caution, [4, 3]);
      }
      drawBox(baseX, baseY, baseZ, palette.cad1);

      const sides = [leftPose, rightPose];
      sides.forEach((pose, idx) => {
        const y = idx === 0 ? 0.2 : -0.2;
        const col = idx === 0 ? palette.cad5 : palette.cad2;
        if (pose) {
          const O = [baseX + pose.hip_o[0], baseY + y, baseZ + pose.hip_o[1]];
          const K = [baseX + pose.knee_bearing_k[0], baseY + y, baseZ + pose.knee_bearing_k[1]];
          const W = [baseX + pose.wheel_axle_w[0], baseY + y, baseZ + pose.wheel_axle_w[1]];
          seg(O, K, col, 3);
          seg(K, W, col, 3);
        }
      });

      const gy = ext ? (ext.gimbal_yaw_rad || 0) : 0;
      seg([baseX, baseY, baseZ + 0.055], [baseX + 0.16 * Math.cos(gy), baseY + 0.16 * Math.sin(gy), baseZ + 0.155], palette.cad3, 2.5);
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
    g.fillStyle = palette.surface || palette.bg;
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

    const isLight = (palette.bg || "").toLowerCase().startsWith("#f");
    const pitchPx = (pitchDeg || 0) * 2.2;
    const rollRad = (rollDeg || 0) * DEG_TO_RAD;
    g.save();
    g.translate(w / 2, h / 2 + pitchPx);
    g.rotate(rollRad);
    g.fillStyle = isLight ? "#DDE8F8" : "#0D241C";
    g.fillRect(-w * 2, -h * 2, w * 4, h * 2);
    g.fillStyle = isLight ? "#EFF1F5" : "#050505";
    g.fillRect(-w * 2, 0, w * 4, h * 2);
    g.strokeStyle = isLight ? "#050505" : (palette.spot || "#2CFF9A");
    g.lineWidth = 1.25;
    for (let i = -5; i <= 5; i++) {
      const half = i === 0 ? w : (i % 2 ? 16 : 32);
      g.beginPath();
      g.moveTo(-half, i * 11);
      g.lineTo(half, i * 11);
      g.stroke();
    }
    g.restore();

    // Amber fixed aircraft reference
    g.fillStyle = isLight ? "#D97706" : palette.caution;
    g.fillRect(w / 2 - 40, h / 2 - 1.5, 30, 3);
    g.fillRect(w / 2 + 10, h / 2 - 1.5, 30, 3);
    g.fillRect(w / 2 - 2, h / 2 - 2, 4, 4);
  }

  global.MC02Cad = { CadViewport, drawSagittalLeg, drawAdi };
})(window);
