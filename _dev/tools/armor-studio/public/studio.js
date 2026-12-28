import { Mat4, Quat, Vec3, clamp } from "/engine/math.js";
import { BONE_COUNT, BONE_INDEX, MC_PX, Pose, computeWorldTransforms } from "/engine/skeleton.js";
import { CharacterAnimationEngine } from "/engine/engine.js";
import { parseArmorObj, buildSkinnedArmorBuffer } from "/armor_loader.js";

const $ = (id) => document.getElementById(id);

const SKINNED_VS = `#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;
layout(location = 3) in vec3 aColor;
layout(location = 4) in vec2 aBones;
layout(location = 5) in vec2 aWeights;

uniform mat4 uViewProj;
uniform vec3 uOffset;
uniform vec4 uDualReal[24];
uniform vec4 uDualDual[24];

out vec3 vWorldPos;
out vec3 vNormal;
out vec2 vUv;
out vec3 vColor;

vec3 qrot(vec4 q, vec3 v) {
  vec3 t = 2.0 * cross(q.xyz, v);
  return v + q.w * t + cross(q.xyz, t);
}

void main() {
  int b0 = int(aBones.x + 0.5);
  int b1 = int(aBones.y + 0.5);
  vec4 r0 = uDualReal[b0];
  vec4 d0 = uDualDual[b0];
  vec4 r1 = uDualReal[b1];
  vec4 d1 = uDualDual[b1];
  if (dot(r0, r1) < 0.0) { r1 = -r1; d1 = -d1; }
  vec4 r = r0 * aWeights.x + r1 * aWeights.y;
  vec4 d = d0 * aWeights.x + d1 * aWeights.y;
  float invLen = 1.0 / max(length(r), 1e-6);
  r *= invLen; d *= invLen;
  vec3 trans = 2.0 * (r.w * d.xyz - d.w * r.xyz + cross(r.xyz, d.xyz));
  vec3 wp = qrot(r, aPos) + trans + uOffset;
  vWorldPos = wp;
  vNormal = normalize(qrot(r, aNormal));
  vUv = aUv;
  vColor = aColor;
  gl_Position = uViewProj * vec4(wp, 1.0);
}`;

const SKINNED_FS = `#version 300 es
precision highp float;
in vec3 vWorldPos;
in vec3 vNormal;
in vec2 vUv;
in vec3 vColor;

uniform sampler2D uTex;
uniform float uUseTex;
uniform vec3 uCamPos;
uniform vec3 uKeyDir;
uniform vec3 uRimDir;
uniform vec3 uKeyCol;
uniform vec3 uAmbLow;
uniform vec3 uAmbHigh;
uniform float uRimPower;
uniform float uGroupDebug;

out vec4 outColor;

void main() {
  vec4 tex = uUseTex > 0.5 ? texture(uTex, vUv) : vec4(1.0);
  if (tex.a < 0.15) discard;

  vec3 N = normalize(gl_FrontFacing ? vNormal : -vNormal);
  vec3 V = normalize(uCamPos - vWorldPos);
  vec3 L1 = normalize(uKeyDir);
  vec3 L2 = normalize(uRimDir);

  float diff1 = max(dot(N, L1), 0.0);
  float diff2 = max(dot(N, L2), 0.0) * 0.34;
  float hemi = N.y * 0.5 + 0.5;
  vec3 amb = mix(uAmbLow, uAmbHigh, hemi);

  vec3 H = normalize(L1 + V);
  float spec = pow(max(dot(N, H), 0.0), 26.0) * 0.10;
  float rim = pow(1.0 - max(dot(N, V), 0.0), 3.0) * uRimPower;

  vec3 albedo = mix(tex.rgb, vColor, uGroupDebug * 0.78);
  vec3 lit = albedo * (amb + diff1 * uKeyCol + diff2 * vec3(0.72, 0.82, 0.94))
           + vec3(spec) + vec3(0.80, 0.84, 0.86) * rim;
  lit = lit / (lit + vec3(0.82)) * 1.52;
  outColor = vec4(clamp(lit, 0.0, 1.0), 1.0);
}`;

const LINE_VS = `#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aCol;
uniform mat4 uViewProj;
uniform vec3 uOffset;
out vec3 vCol;
void main() {
  vCol = aCol;
  gl_Position = uViewProj * vec4(aPos + uOffset, 1.0);
}`;

const LINE_FS = `#version 300 es
precision highp float;
in vec3 vCol;
uniform float uAlpha;
out vec4 outColor;
void main() { outColor = vec4(vCol, uAlpha); }`;

const LIGHT_PRESETS = {
  workshop: { bg: [0.086, 0.108, 0.118], keyCol: [0.92, 0.88, 0.80], ambLow: [0.22, 0.23, 0.24], ambHigh: [0.40, 0.42, 0.44], rim: 0.24 },
  agroprom: { bg: [0.145, 0.168, 0.160], keyCol: [0.80, 0.85, 0.82], ambLow: [0.28, 0.31, 0.29], ambHigh: [0.48, 0.52, 0.50], rim: 0.14 },
  bunker:   { bg: [0.045, 0.052, 0.058], keyCol: [1.10, 1.05, 0.92], ambLow: [0.07, 0.08, 0.09], ambHigh: [0.15, 0.17, 0.18], rim: 0.32 },
  tech:     { bg: [0.135, 0.145, 0.155], keyCol: [0.88, 0.88, 0.88], ambLow: [0.42, 0.42, 0.42], ambHigh: [0.58, 0.58, 0.58], rim: 0.12 },
};

const GROUP_COLORS = {
  head:  [0.92, 0.42, 0.38],
  body:  [0.42, 0.78, 0.56],
  arm_l: [0.38, 0.64, 0.94],
  arm_r: [0.58, 0.50, 0.94],
  leg_l: [0.92, 0.76, 0.36],
  leg_r: [0.90, 0.56, 0.30],
};

function compileShader(gl, type, src) {
  const s = gl.createShader(type);
  gl.shaderSource(s, src);
  gl.compileShader(s);
  if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) {
    throw new Error(gl.getShaderInfoLog(s));
  }
  return s;
}

function createProgram(gl, vs, fs) {
  const p = gl.createProgram();
  gl.attachShader(p, compileShader(gl, gl.VERTEX_SHADER, vs));
  gl.attachShader(p, compileShader(gl, gl.FRAGMENT_SHADER, fs));
  gl.linkProgram(p);
  if (!gl.getProgramParameter(p, gl.LINK_STATUS)) {
    throw new Error(gl.getProgramInfoLog(p));
  }
  return p;
}

function buildFloorLines(gl) {
  const verts = [];
  const push = (a, b, c) => verts.push(...a, ...c, ...b, ...c);
  for (let i = -6; i <= 6; i++) {
    const col = i === 0 ? [0.48, 0.42, 0.30] : [0.22, 0.26, 0.28];
    push([i * 0.5, 0.001, -3], [i * 0.5, 0.001, 3], col);
    push([-3, 0.001, i * 0.5], [3, 0.001, i * 0.5], col);
  }
  const vao = gl.createVertexArray();
  const vbo = gl.createBuffer();
  gl.bindVertexArray(vao);
  gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(verts), gl.STATIC_DRAW);
  gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 24, 0);
  gl.enableVertexAttribArray(1); gl.vertexAttribPointer(1, 3, gl.FLOAT, false, 24, 12);
  gl.bindVertexArray(null);
  return { vao, count: verts.length / 6 };
}

function buildMcCageLines(gl) {
  const boxes = [
    [-4, 24, -4, 4, 32, 4],
    [-4, 12, -2, 4, 24, 2],
    [4, 12, -2, 8, 24, 2],
    [-8, 12, -2, -4, 24, 2],
    [0, 0, -2, 4, 12, 2],
    [-4, 0, -2, 0, 12, 2],
  ];
  const edges = [
    [0,1],[1,2],[2,3],[3,0],[4,5],[5,6],[6,7],[7,4],[0,4],[1,5],[2,6],[3,7],
  ];
  const col = [0.88, 0.74, 0.38];
  const verts = [];
  for (const [x0, y0, z0, x1, y1, z1] of boxes) {
    const c = [
      [x0*MC_PX, y0*MC_PX, z0*MC_PX], [x1*MC_PX, y0*MC_PX, z0*MC_PX],
      [x1*MC_PX, y1*MC_PX, z0*MC_PX], [x0*MC_PX, y1*MC_PX, z0*MC_PX],
      [x0*MC_PX, y0*MC_PX, z1*MC_PX], [x1*MC_PX, y0*MC_PX, z1*MC_PX],
      [x1*MC_PX, y1*MC_PX, z1*MC_PX], [x0*MC_PX, y1*MC_PX, z1*MC_PX],
    ];
    for (const [a, b] of edges) verts.push(...c[a], ...col, ...c[b], ...col);
  }
  const vao = gl.createVertexArray();
  const vbo = gl.createBuffer();
  gl.bindVertexArray(vao);
  gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(verts), gl.STATIC_DRAW);
  gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 24, 0);
  gl.enableVertexAttribArray(1); gl.vertexAttribPointer(1, 3, gl.FLOAT, false, 24, 12);
  gl.bindVertexArray(null);
  return { vao, count: verts.length / 6 };
}

function buildColoredArmorBuffer(gl, parsedGroups, mode, excludeHead) {
  // Reuse armor_loader weights by injecting group colors into vertex attribute 3
  const base = buildSkinnedArmorBuffer(gl, parsedGroups, mode, excludeHead);
  // Build a colored copy for group-debug mode
  const triLines = [];
  let total = 0;
  for (const [name, list] of parsedGroups.entries()) {
    if (excludeHead && name === "head") continue;
    total += list.length;
  }
  const colData = new Float32Array(total * 3);
  let off = 0;
  for (const [name, list] of parsedGroups.entries()) {
    if (excludeHead && name === "head") continue;
    const col = GROUP_COLORS[name] || [0.75, 0.75, 0.75];
    for (let i = 0; i < list.length; i++) {
      colData[off++] = col[0]; colData[off++] = col[1]; colData[off++] = col[2];
    }
  }
  // Patch color floats into VBO (stride 15 floats, color starts at float 8)
  gl.bindBuffer(gl.ARRAY_BUFFER, base.vbo);
  for (let i = 0; i < total; i++) {
    gl.bufferSubData(gl.ARRAY_BUFFER, (i * 15 + 8) * 4, colData.subarray(i * 3, i * 3 + 3));
  }
  return base;
}

async function loadArmorBundle(gl, entry, cacheBust) {
  const q = `?t=${cacheBust}`;
  const [objText, img, stats] = await Promise.all([
    fetch(entry.modelUrl + q).then((r) => r.text()),
    new Promise((resolve, reject) => {
      const im = new Image();
      im.crossOrigin = "anonymous";
      im.onload = () => resolve(im);
      im.onerror = () => reject(new Error("Texture load failed"));
      im.src = entry.textureUrl + q;
    }),
    fetch(`/api/armor/${entry.source}/stats${q}`).then((r) => r.json()),
  ]);

  const rawGroups = parseArmorObj(objText);
  const skinnedFull = buildColoredArmorBuffer(gl, rawGroups, "skinned", false);
  const skinnedNoHead = buildColoredArmorBuffer(gl, rawGroups, "skinned", true);
  const rigidFull = buildColoredArmorBuffer(gl, rawGroups, "rigid6", false);
  const rigidNoHead = buildColoredArmorBuffer(gl, rawGroups, "rigid6", true);

  const texture = gl.createTexture();
  gl.bindTexture(gl.TEXTURE_2D, texture);
  gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, img);
  gl.generateMipmap(gl.TEXTURE_2D);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);

  return {
    entry,
    stats,
    texWidth: img.naturalWidth,
    texHeight: img.naturalHeight,
    texture,
    skinnedFull,
    skinnedNoHead,
    rigidFull,
    rigidNoHead,
    rawGroups,
  };
}

class ArmorStudioApp {
  constructor() {
    this.canvas = $("glCanvas");
    this.gl = this.canvas.getContext("webgl2", { antialias: true, preserveDrawingBuffer: true });
    if (!this.gl) throw new Error("WebGL2 недоступен");
    const gl = this.gl;

    this.skinnedProg = createProgram(gl, SKINNED_VS, SKINNED_FS);
    this.lineProg = createProgram(gl, LINE_VS, LINE_FS);
    this.floor = buildFloorLines(gl);
    this.mcCage = buildMcCageLines(gl);

    this.uSkinned = {
      viewProj: gl.getUniformLocation(this.skinnedProg, "uViewProj"),
      offset: gl.getUniformLocation(this.skinnedProg, "uOffset"),
      dualReal: gl.getUniformLocation(this.skinnedProg, "uDualReal[0]"),
      dualDual: gl.getUniformLocation(this.skinnedProg, "uDualDual[0]"),
      tex: gl.getUniformLocation(this.skinnedProg, "uTex"),
      useTex: gl.getUniformLocation(this.skinnedProg, "uUseTex"),
      camPos: gl.getUniformLocation(this.skinnedProg, "uCamPos"),
      keyDir: gl.getUniformLocation(this.skinnedProg, "uKeyDir"),
      rimDir: gl.getUniformLocation(this.skinnedProg, "uRimDir"),
      keyCol: gl.getUniformLocation(this.skinnedProg, "uKeyCol"),
      ambLow: gl.getUniformLocation(this.skinnedProg, "uAmbLow"),
      ambHigh: gl.getUniformLocation(this.skinnedProg, "uAmbHigh"),
      rimPower: gl.getUniformLocation(this.skinnedProg, "uRimPower"),
      groupDebug: gl.getUniformLocation(this.skinnedProg, "uGroupDebug"),
    };
    this.uLine = {
      viewProj: gl.getUniformLocation(this.lineProg, "uViewProj"),
      offset: gl.getUniformLocation(this.lineProg, "uOffset"),
      alpha: gl.getUniformLocation(this.lineProg, "uAlpha"),
    };

    this.dualRealBuf = new Float32Array(24 * 4);
    this.dualDualBuf = new Float32Array(24 * 4);
    this.bindPose = new Pose();
    this.bindWorld = computeWorldTransforms(this.bindPose);
    this.engine = new CharacterAnimationEngine({ profile: "stalker", tickRate: 60 });

    this.state = {
      mode: "studio",
      pose: "neutral",
      skinMode: "skinned",
      lightPreset: "workshop",
      lightAngleDeg: 35,
      turntable: false,
      pauseAnim: false,
      mcCage: false,
      groupColors: false,
      wireframe: false,
      hideHead: false,
      camYaw: -0.46,
      camPitch: 0.14,
      camDist: 2.85,
      camTarget: { x: 0, y: 0.96, z: 0 },
    };

    this.catalog = [];
    this.primary = null;
    this.secondary = null;
    this.cacheBust = Date.now();
    this.lastTime = performance.now();

    this.bindEvents();
    this.initCatalog();
    requestAnimationFrame((t) => this.loop(t));
  }

  async initCatalog() {
    this.catalog = await fetch("/api/armors").then((r) => r.json());
    const pSel = $("primaryArmorSelect");
    const cSel = $("compareArmorSelect");
    pSel.innerHTML = "";
    cSel.innerHTML = "";
    for (const item of this.catalog) {
      const label = item.custom ? `★ ${item.name}` : item.name;
      pSel.add(new Option(label, item.source));
      cSel.add(new Option(label, item.source));
    }
    const defaultPrimary = this.catalog.find((x) => x.source === "rp_berill_5m") || this.catalog[0];
    const defaultCompare = this.catalog.find((x) => x.source === "sc2019_25041") || this.catalog[1] || this.catalog[0];
    if (defaultPrimary) pSel.value = defaultPrimary.source;
    if (defaultCompare) cSel.value = defaultCompare.source;
    await this.loadPrimary(pSel.value);
    if (defaultCompare) await this.loadSecondary(cSel.value);
  }

  async loadPrimary(sourceId) {
    const entry = this.catalog.find((x) => x.source === sourceId);
    if (!entry) return;
    this.primary = await loadArmorBundle(this.gl, entry, this.cacheBust);
    this.updateInspectorUI();
  }

  async loadSecondary(sourceId) {
    const entry = this.catalog.find((x) => x.source === sourceId);
    if (!entry) return;
    this.secondary = await loadArmorBundle(this.gl, entry, this.cacheBust);
  }

  updateInspectorUI() {
    const b = this.primary;
    if (!b) return;
    $("primaryOriginHint").textContent = `Источник: ${b.entry.source} (${b.entry.origin})`;
    $("hudSuitTitle").textContent = this.state.mode === "compare" && this.secondary
      ? `${b.entry.name}  vs  ${this.secondary.entry.name}`
      : `${b.entry.name} · ${b.stats.totalTris} трис`;

    const texUrl = `${b.entry.textureUrl}?t=${this.cacheBust}`;
    $("texPreviewImg").src = texUrl;
    $("texSizeHint").textContent = `Текстура: ${b.texWidth}×${b.texHeight} px`;

    if (b.entry.iconUrl) {
      const ic = `${b.entry.iconUrl}?t=${this.cacheBust}`;
      $("iconPreview128").src = ic;
      $("iconPreview64").src = ic;
      $("iconStatusHint").textContent = "Актуальная иконка из ресурсов мода";
    } else {
      $("iconPreview128").removeAttribute("src");
      $("iconPreview64").removeAttribute("src");
      $("iconStatusHint").textContent = "Иконка ещё не экспортирована — нажмите «Снять PNG» или render_armor_qa.py --export-icon";
    }

    const s = b.stats;
    const rows = [
      ["Полигоны (трис)", `${s.totalTris}`, s.totalTris <= 10000 ? "pill-ok" : "pill-warn"],
      ["Габариты (Ш×В×Г)", `${s.widthPx} × ${s.heightPx} × ${s.depthPx} px`, s.heightPx >= 29 && s.heightPx <= 35 ? "pill-ok" : "pill-warn"],
      ["Обязат. группы (6)", s.missingGroups.length === 0 ? "6 / 6 OK" : `Нет: ${s.missingGroups.join(", ")}`, s.missingGroups.length === 0 ? "pill-ok" : "pill-bad"],
      ["Кубические руки", s.closedHandsEstimate ? "Закрытые (OK)" : "Короткий рукав", s.closedHandsEstimate ? "pill-ok" : "pill-warn"],
      ["UV в [0..1]", s.uvOutOfRange === 0 ? "Чисто (0)" : `${s.uvOutOfRange} вне границ`, s.uvOutOfRange === 0 ? "pill-ok" : "pill-warn"],
    ];
    $("diagSummary").innerHTML = rows.map(
      ([k, v, cls]) => `<div class="diag-row"><span>${k}</span><span class="${cls}">${v}</span></div>`
    ).join("");

    const tbody = $("groupTableBody");
    tbody.innerHTML = Object.entries(s.groups).map(([name, g]) =>
      `<tr><td>${name}</td><td>${g.tris}</td><td>${g.minPx[1]}..${g.maxPx[1]}</td></tr>`
    ).join("");
  }

  setMode(mode) {
    this.state.mode = mode;
    document.querySelectorAll("#modeTabs button").forEach((b) => b.classList.toggle("active", b.dataset.mode === mode));
    $("comparePickerWrap").classList.toggle("hidden", mode !== "compare");
    const titles = {
      studio: "СТУДИЯ 360°",
      compare: "A/B СРАВНЕНИЕ",
      motion: "ДВИЖЕНИЕ (21 КОСТЬ DQS)",
      firstperson: "1-Е ЛИЦО (КУБИЧЕСКАЯ РУКА)",
    };
    $("hudModeTitle").textContent = titles[mode] || mode;
    if (mode === "compare") {
      this.applyCamPreset("compare");
    } else if (mode === "motion") {
      if (this.state.pose === "neutral") this.setPose("walk");
      this.applyCamPreset("threeQuarter");
    } else if (mode === "firstperson") {
      this.setPose("neutral");
      this.applyCamPreset("hand");
    } else {
      this.setPose("neutral");
      this.applyCamPreset("threeQuarter");
    }
    this.updateInspectorUI();
  }

  setPose(pose) {
    this.state.pose = pose;
    document.querySelectorAll("#posePresetBtns button").forEach((b) => b.classList.toggle("active", b.dataset.pose === pose));
    this.engine.setPostureClip(pose === "ads" ? "ads" : null);
  }

  applyCamPreset(preset) {
    document.querySelectorAll("#camPresetBtns button").forEach((b) => b.classList.toggle("active", b.dataset.cam === preset));
    const map = {
      threeQuarter: { yaw: -0.46, pitch: 0.14, dist: 2.85, target: { x: 0, y: 0.96, z: 0 } },
      front:        { yaw: 0.0,   pitch: 0.06, dist: 2.85, target: { x: 0, y: 0.96, z: 0 } },
      side:         { yaw: -1.57, pitch: 0.06, dist: 2.85, target: { x: 0, y: 0.96, z: 0 } },
      back:         { yaw: 2.68,  pitch: 0.14, dist: 2.85, target: { x: 0, y: 0.96, z: 0 } },
      head:         { yaw: -0.42, pitch: 0.10, dist: 1.05, target: { x: 0, y: 1.62, z: 0.03 } },
      hand:         { yaw: -0.78, pitch: 0.12, dist: 1.15, target: { x: -0.28, y: 1.02, z: 0.04 } },
      compare:      { yaw: -0.18, pitch: 0.10, dist: 3.50, target: { x: 0, y: 0.96, z: 0 } },
    };
    const p = map[preset];
    if (!p) return;
    this.state.camYaw = p.yaw;
    this.state.camPitch = p.pitch;
    this.state.camDist = p.dist;
    this.state.camTarget = { ...p.target };
  }

  fillDualQuaternions(world) {
    for (let i = 0; i < BONE_COUNT; i++) {
      const q = world.worldRot[i];
      const bp = this.bindWorld.worldPos[i];
      const rn = Quat.rotateVec3(q, { x: -bp.x, y: -bp.y, z: -bp.z });
      const tx = world.worldPos[i].x + rn.x;
      const ty = world.worldPos[i].y + rn.y;
      const tz = world.worldPos[i].z + rn.z;
      const o = i * 4;
      this.dualRealBuf[o] = q.x; this.dualRealBuf[o + 1] = q.y; this.dualRealBuf[o + 2] = q.z; this.dualRealBuf[o + 3] = q.w;
      this.dualDualBuf[o]     = 0.5 * ( tx * q.w + ty * q.z - tz * q.y);
      this.dualDualBuf[o + 1] = 0.5 * (-tx * q.z + ty * q.w + tz * q.x);
      this.dualDualBuf[o + 2] = 0.5 * ( tx * q.y - ty * q.x + tz * q.w);
      this.dualDualBuf[o + 3] = 0.5 * (-tx * q.x - ty * q.y - tz * q.z);
    }
  }

  stepAnimation(dt) {
    if (this.state.pose === "neutral") {
      this.fillDualQuaternions(this.bindWorld);
      return;
    }
    if (!this.state.pauseAnim) {
      const speeds = { idle: 0, crouch: 0, walk: 1.55, sprint: 4.9, ads: 0.9 };
      const speed = speeds[this.state.pose] ?? 0;
      const crouch = this.state.pose === "crouch";
      const sprinting = this.state.pose === "sprint";
      this.engine.stepFixed({
        velocity: { x: 0, y: 0, z: speed },
        horizontalSpeed: speed,
        moveYaw: 0,
        lookYaw: 0,
        lookPitch: 0,
        strafeMode: this.state.pose === "ads",
        crouch,
        sprinting,
        grounded: true,
        treadmill: true,
      }, null);
    }
    const world = computeWorldTransforms(this.engine.currPose);
    this.fillDualQuaternions(world);
  }

  captureIconPng() {
    // Capture current viewport centered tightly on bust and download 128x128 PNG
    const prev = { ...this.state, camTarget: { ...this.state.camTarget } };
    this.state.mode = "studio";
    this.state.pose = "neutral";
    this.state.mcCage = false;
    this.state.groupColors = false;
    this.state.camYaw = -0.45;
    this.state.camPitch = 0.10;
    this.state.camDist = 1.62;
    this.state.camTarget = { x: 0, y: 1.32, z: 0.02 };
    this.renderFrame(true);

    const out = document.createElement("canvas");
    out.width = 128; out.height = 128;
    const ctx = out.getContext("2d");
    const side = Math.min(this.canvas.width, this.canvas.height);
    const sx = (this.canvas.width - side) / 2;
    const sy = (this.canvas.height - side) / 2;
    ctx.drawImage(this.canvas, sx, sy, side, side, 0, 0, 128, 128);
    const url = out.toDataURL("image/png");
    $("iconPreview128").src = url;
    $("iconPreview64").src = url;
    const a = document.createElement("a");
    a.href = url;
    a.download = `${this.primary?.entry.source || "armor"}_icon_128.png`;
    a.click();

    Object.assign(this.state, prev);
  }

  renderFrame(transparentBg = false) {
    const gl = this.gl;
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    const w = Math.max(1, Math.floor(this.canvas.clientWidth * dpr));
    const h = Math.max(1, Math.floor(this.canvas.clientHeight * dpr));
    if (this.canvas.width !== w || this.canvas.height !== h) {
      this.canvas.width = w; this.canvas.height = h;
    }
    gl.viewport(0, 0, w, h);

    const lp = LIGHT_PRESETS[this.state.lightPreset] || LIGHT_PRESETS.workshop;
    if (transparentBg) gl.clearColor(0, 0, 0, 0);
    else gl.clearColor(lp.bg[0], lp.bg[1], lp.bg[2], 1.0);
    gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
    gl.enable(gl.DEPTH_TEST);
    gl.enable(gl.BLEND);
    gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA);

    const cp = Math.cos(this.state.camPitch);
    const sp = Math.sin(this.state.camPitch);
    const camPos = {
      x: this.state.camTarget.x + Math.sin(this.state.camYaw) * cp * this.state.camDist,
      y: Math.max(0.15, this.state.camTarget.y + sp * this.state.camDist),
      z: this.state.camTarget.z + Math.cos(this.state.camYaw) * cp * this.state.camDist,
    };
    const proj = Mat4.perspective((38 * Math.PI) / 180, w / h, 0.04, 60);
    const view = Mat4.lookAt(camPos, this.state.camTarget);
    const vp = Mat4.mul(proj, view);

    // Floor grid
    if (!transparentBg) {
      gl.useProgram(this.lineProg);
      gl.uniformMatrix4fv(this.uLine.viewProj, false, vp);
      gl.uniform3f(this.uLine.offset, 0, 0, 0);
      gl.uniform1f(this.uLine.alpha, 0.85);
      gl.bindVertexArray(this.floor.vao);
      gl.drawArrays(gl.LINES, 0, this.floor.count);
    }

    // Suits
    const suits = [];
    if (this.state.mode === "compare" && this.primary && this.secondary) {
      suits.push({ bundle: this.primary, offset: [-0.56, 0, 0] });
      suits.push({ bundle: this.secondary, offset: [0.56, 0, 0] });
    } else if (this.primary) {
      suits.push({ bundle: this.primary, offset: [0, 0, 0] });
    }

    const ang = (this.state.lightAngleDeg * Math.PI) / 180;
    gl.useProgram(this.skinnedProg);
    gl.uniformMatrix4fv(this.uSkinned.viewProj, false, vp);
    gl.uniform4fv(this.uSkinned.dualReal, this.dualRealBuf);
    gl.uniform4fv(this.uSkinned.dualDual, this.dualDualBuf);
    gl.uniform3f(this.uSkinned.camPos, camPos.x, camPos.y, camPos.z);
    gl.uniform3f(this.uSkinned.keyDir, Math.sin(ang) * 0.72, 0.84, Math.cos(ang) * 0.72);
    gl.uniform3f(this.uSkinned.rimDir, -Math.sin(ang) * 0.75, 0.42, -Math.cos(ang) * 0.75);
    gl.uniform3fv(this.uSkinned.keyCol, lp.keyCol);
    gl.uniform3fv(this.uSkinned.ambLow, lp.ambLow);
    gl.uniform3fv(this.uSkinned.ambHigh, lp.ambHigh);
    gl.uniform1f(this.uSkinned.rimPower, lp.rim);
    gl.uniform1f(this.uSkinned.groupDebug, this.state.groupColors ? 1.0 : 0.0);
    gl.disable(gl.CULL_FACE);

    for (const { bundle, offset } of suits) {
      const mesh = this.state.skinMode === "skinned"
        ? (this.state.hideHead ? bundle.skinnedNoHead : bundle.skinnedFull)
        : (this.state.hideHead ? bundle.rigidNoHead : bundle.rigidFull);
      gl.uniform3fv(this.uSkinned.offset, offset);
      gl.activeTexture(gl.TEXTURE0);
      gl.bindTexture(gl.TEXTURE_2D, bundle.texture);
      gl.uniform1i(this.uSkinned.tex, 0);
      gl.uniform1f(this.uSkinned.useTex, 1.0);
      gl.bindVertexArray(mesh.vao);
      gl.drawArrays(this.state.wireframe ? gl.LINES : gl.TRIANGLES, 0, mesh.count);
    }

    // Minecraft reference cage overlay
    if (this.state.mcCage && !transparentBg) {
      gl.disable(gl.DEPTH_TEST);
      gl.useProgram(this.lineProg);
      gl.uniformMatrix4fv(this.uLine.viewProj, false, vp);
      gl.uniform1f(this.uLine.alpha, 0.72);
      gl.bindVertexArray(this.mcCage.vao);
      for (const { offset } of suits) {
        gl.uniform3fv(this.uLine.offset, offset);
        gl.drawArrays(gl.LINES, 0, this.mcCage.count);
      }
      gl.enable(gl.DEPTH_TEST);
    }
  }

  loop(now) {
    const dt = Math.min((now - this.lastTime) / 1000, 0.05);
    this.lastTime = now;
    if (this.state.turntable) this.state.camYaw += dt * 0.65;
    this.stepAnimation(dt);
    this.renderFrame(false);
    requestAnimationFrame((t) => this.loop(t));
  }

  bindEvents() {
    document.querySelectorAll("#modeTabs button").forEach((b) =>
      b.addEventListener("click", () => this.setMode(b.dataset.mode))
    );
    document.querySelectorAll("#posePresetBtns button").forEach((b) =>
      b.addEventListener("click", () => this.setPose(b.dataset.pose))
    );
    document.querySelectorAll("#skinModeBtns button").forEach((b) =>
      b.addEventListener("click", () => {
        this.state.skinMode = b.dataset.skin;
        document.querySelectorAll("#skinModeBtns button").forEach((x) => x.classList.toggle("active", x === b));
      })
    );
    document.querySelectorAll("#lightPresetBtns button").forEach((b) =>
      b.addEventListener("click", () => {
        this.state.lightPreset = b.dataset.light;
        document.querySelectorAll("#lightPresetBtns button").forEach((x) => x.classList.toggle("active", x === b));
      })
    );
    document.querySelectorAll("#camPresetBtns button").forEach((b) =>
      b.addEventListener("click", () => this.applyCamPreset(b.dataset.cam))
    );

    $("primaryArmorSelect").addEventListener("change", (e) => this.loadPrimary(e.target.value));
    $("compareArmorSelect").addEventListener("change", (e) => this.loadSecondary(e.target.value).then(() => this.updateInspectorUI()));
    $("lightAngleSlider").addEventListener("input", (e) => {
      this.state.lightAngleDeg = Number(e.target.value);
      $("lightAngleVal").textContent = `${this.state.lightAngleDeg}°`;
    });

    $("chkTurntable").addEventListener("change", (e) => (this.state.turntable = e.target.checked));
    $("chkPauseAnim").addEventListener("change", (e) => (this.state.pauseAnim = e.target.checked));
    $("chkMcCage").addEventListener("change", (e) => (this.state.mcCage = e.target.checked));
    $("chkGroupColors").addEventListener("change", (e) => (this.state.groupColors = e.target.checked));
    $("chkWireframe").addEventListener("change", (e) => (this.state.wireframe = e.target.checked));
    $("chkHideHead").addEventListener("change", (e) => (this.state.hideHead = e.target.checked));

    const reloadAll = async () => {
      this.cacheBust = Date.now();
      const curP = $("primaryArmorSelect").value;
      const curS = $("compareArmorSelect").value;
      await this.initCatalog();
      if (curP) { $("primaryArmorSelect").value = curP; await this.loadPrimary(curP); }
      if (curS) { $("compareArmorSelect").value = curS; await this.loadSecondary(curS); }
      this.updateInspectorUI();
    };
    $("btnReload").addEventListener("click", reloadAll);
    $("btnCaptureIcon").addEventListener("click", () => this.captureIconPng());

    // Orbit / Pan / Zoom camera
    let dragBtn = -1, lx = 0, ly = 0;
    this.canvas.addEventListener("contextmenu", (e) => e.preventDefault());
    this.canvas.addEventListener("pointerdown", (e) => {
      dragBtn = e.button; lx = e.clientX; ly = e.clientY;
      this.canvas.setPointerCapture(e.pointerId);
    });
    this.canvas.addEventListener("pointermove", (e) => {
      if (dragBtn < 0) return;
      const dx = e.clientX - lx, dy = e.clientY - ly;
      lx = e.clientX; ly = e.clientY;
      if (dragBtn === 0) {
        this.state.camYaw -= dx * 0.008;
        this.state.camPitch = clamp(this.state.camPitch + dy * 0.007, -0.65, 1.25);
      } else if (dragBtn === 2) {
        this.state.camTarget.y = clamp(this.state.camTarget.y + dy * 0.0025, 0.2, 2.0);
      }
    });
    this.canvas.addEventListener("pointerup", () => (dragBtn = -1));
    this.canvas.addEventListener("wheel", (e) => {
      e.preventDefault();
      this.state.camDist = clamp(this.state.camDist * (1 + Math.sign(e.deltaY) * 0.08), 0.75, 6.5);
    }, { passive: false });

    window.addEventListener("keydown", (e) => {
      if (e.target.tagName === "SELECT" || e.target.tagName === "INPUT") return;
      if (e.key.toLowerCase() === "r") reloadAll();
      if (e.key.toLowerCase() === "t") {
        this.state.turntable = !this.state.turntable;
        $("chkTurntable").checked = this.state.turntable;
      }
    });
  }
}

new ArmorStudioApp();
