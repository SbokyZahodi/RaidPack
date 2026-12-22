import * as THREE from '../vendor/three.module.js';
import { clamp, lerp, smoothstep, mulberry32, hash2, fbm2, TAU } from './util.js';
import { makeSoilTextures, makeSodTexture, makeDustTexture } from './textures.js';
import { pathPoint, pathHeading } from './sim.js';

function domeProfile(r) {
  // r: 0..1
  const rim = 0.32 * Math.exp(-Math.pow((r - 0.78) / 0.16, 2));
  return Math.max(0, (1 - Math.pow(r, 1.7)) * 1.0) + rim * smoothstep(0.4, 0.78, r) * (1 - smoothstep(0.86, 1.0, r)) * 0.34;
}
function domeHeight(r, ang, h) {
  if (h <= 0.001) return 0;
  const rough = (fbm2(Math.cos(ang) * 1.7 + 4.1, Math.sin(ang) * 1.7 - 2.2, 3, 0.55, 7) - 0.5) * 0.22 * smoothstep(0.05, 0.35, r) * (1 - smoothstep(0.8, 1, r));
  return h * (domeProfile(r) * 1.15 + rough) * smoothstep(1.0, 0.9, r);
}

export function createMole(renderer) {
  const group = new THREE.Group();
  const aniso = renderer.capabilities.getMaxAnisotropy ? Math.min(8, renderer.capabilities.getMaxAnisotropy()) : 4;
  const soil = makeSoilTextures(aniso);
  soil.map.wrapS = soil.map.wrapT = THREE.RepeatWrapping;
  soil.bump.wrapS = soil.bump.wrapT = THREE.RepeatWrapping;
  const sodMap = makeSodTexture(aniso);
  sodMap.wrapS = sodMap.wrapT = THREE.RepeatWrapping;
  const dustTex = makeDustTexture();

  // ---------- НОВЫЙ ВИД: вал ----------
  const newGroup = new THREE.Group();
  group.add(newGroup);

  const RINGS = 26, SEGS = 68;
  const moundGeo = new THREE.BufferGeometry();
  const vertCount = (RINGS + 1) * (SEGS + 1);
  const pos = new Float32Array(vertCount * 3);
  const col = new Float32Array(vertCount * 3);
  const uv = new Float32Array(vertCount * 2);
  const idx = [];
  const cDark = new THREE.Color(0x4a3828), cMid = new THREE.Color(0x7d5c3e), cTop = new THREE.Color(0xb08960), cMoss = new THREE.Color(0x5f6a3c);
  const tmpC = new THREE.Color();
  for (let i = 0; i <= RINGS; i++) {
    const r = i / RINGS;
    for (let j = 0; j <= SEGS; j++) {
      const ang = (j / SEGS) * TAU;
      const k = i * (SEGS + 1) + j;
      pos[k * 3] = Math.cos(ang) * r * 1.62;
      pos[k * 3 + 1] = 0;
      pos[k * 3 + 2] = Math.sin(ang) * r * 1.62;
      uv[k * 2] = (Math.cos(ang) * r * 0.5 + 0.5) * 2.4;
      uv[k * 2 + 1] = (Math.sin(ang) * r * 0.5 + 0.5) * 2.4;
      const n = fbm2(Math.cos(ang) * r * 3 + 1.3, Math.sin(ang) * r * 3 - 0.7, 3, 0.55, 19);
      const n2 = hash2(Math.round(Math.cos(ang) * r * 20), Math.round(Math.sin(ang) * r * 20), 5);
      tmpC.copy(cDark).lerp(cMid, clamp(r * 1.05 + (n - 0.5) * 0.5, 0, 1));
      tmpC.lerp(cTop, clamp((n - 0.45) * 1.6 + n2 * 0.25, 0, 1) * 0.75);
      if (r > 0.72 && n2 > 0.62) tmpC.lerp(cMoss, 0.45 * smoothstep(0.72, 0.95, r));
      col[k * 3] = tmpC.r; col[k * 3 + 1] = tmpC.g; col[k * 3 + 2] = tmpC.b;
    }
  }
  for (let i = 0; i < RINGS; i++) for (let j = 0; j < SEGS; j++) {
    const a = i * (SEGS + 1) + j, b = a + 1, c = a + SEGS + 1, d = c + 1;
    idx.push(a, c, b, b, c, d);
  }
  moundGeo.setAttribute('position', new THREE.BufferAttribute(pos, 3));
  moundGeo.setAttribute('color', new THREE.BufferAttribute(col, 3));
  moundGeo.setAttribute('uv', new THREE.BufferAttribute(uv, 2));
  moundGeo.setIndex(idx);
  const moundMat = new THREE.MeshStandardMaterial({
    map: soil.map, bumpMap: soil.bump, bumpScale: 1.2, vertexColors: true, roughness: 1.0, metalness: 0,
  });
  const mound = new THREE.Mesh(moundGeo, moundMat);
  mound.castShadow = true; mound.receiveShadow = true;
  newGroup.add(mound);

  // прикреплённые комья по склону
  const clodGeo = new THREE.IcosahedronGeometry(1, 1);
  const clingCount = 46;
  const cling = new THREE.InstancedMesh(clodGeo, new THREE.MeshStandardMaterial({
    map: soil.map, bumpMap: soil.bump, bumpScale: 1.0, roughness: 1.0, color: 0xd0b595,
  }), clingCount);
  cling.castShadow = true;
  const clingData = [];
  {
    const rng = mulberry32(4242);
    for (let i = 0; i < clingCount; i++) {
      const r = 0.12 + Math.pow(rng(), 0.75) * 0.86;
      const ang = rng() * TAU;
      clingData.push({ r, ang, s: 0.05 + rng() * 0.09, rx: rng() * 6, ry: rng() * 6, rz: rng() * 6, tone: rng() });
    }
  }
  newGroup.add(cling);

  // плиты дёрна/корки на вершине
  const plateCount = 11;
  const plateGeo = new THREE.BoxGeometry(1, 1, 1);
  const plates = new THREE.InstancedMesh(plateGeo, new THREE.MeshStandardMaterial({
    map: sodMap, roughness: 1.0, color: 0xd2d0b4,
  }), plateCount);
  plates.castShadow = true;
  const plateData = [];
  {
    const rng = mulberry32(777);
    for (let i = 0; i < plateCount; i++) {
      const r = 0.18 + rng() * 0.55;
      plateData.push({ r, ang: (i / plateCount) * TAU + rng() * 0.5, w: 0.28 + rng() * 0.34, d: 0.20 + rng() * 0.26, th: 0.025 + rng() * 0.035, tilt: 0.2 + rng() * 0.5, rot: rng() * TAU });
    }
  }
  newGroup.add(plates);

  // ---------- СТАРЫЙ ВИД ----------
  const oldGroup = new THREE.Group();
  oldGroup.visible = false;
  group.add(oldGroup);
  const oldGeo = new THREE.ConeGeometry(1.55, 1, 12, 3, true);
  oldGeo.translate(0, 0.5, 0);
  const oldMound = new THREE.Mesh(oldGeo, new THREE.MeshStandardMaterial({ color: 0xb6763f, roughness: 0.9, flatShading: true }));
  oldMound.castShadow = true;
  oldGroup.add(oldMound);

  // ---------- ЧАСТИЦЫ (аналитические от событий) ----------
  const CLOD_MAX = 300, SOD_MAX = 26, DUST_MAX = 60, OLD_MAX = 90;
  const clodMat = new THREE.MeshStandardMaterial({ map: soil.map, bumpMap: soil.bump, bumpScale: 0.7, roughness: 1, vertexColors: false });
  const clods = new THREE.InstancedMesh(clodGeo, clodMat, CLOD_MAX);
  clods.frustumCulled = false; clods.castShadow = true;
  clods.instanceMatrix.setUsage(THREE.DynamicDrawUsage);
  clods.instanceColor = new THREE.InstancedBufferAttribute(new Float32Array(CLOD_MAX * 3), 3);
  newGroup.add(clods);

  const sodChunks = new THREE.InstancedMesh(plateGeo, new THREE.MeshStandardMaterial({ map: sodMap, roughness: 1, color: 0xc6c4a8 }), SOD_MAX);
  sodChunks.frustumCulled = false; sodChunks.castShadow = true;
  sodChunks.instanceMatrix.setUsage(THREE.DynamicDrawUsage);
  newGroup.add(sodChunks);

  const dust = [];
  for (let i = 0; i < DUST_MAX; i++) {
    const m = new THREE.SpriteMaterial({ map: dustTex, transparent: true, opacity: 0, depthWrite: false, color: 0x9a8264, rotation: (i * 1.7) % TAU });
    const s = new THREE.Sprite(m);
    s.visible = false;
    s.renderOrder = 5;
    newGroup.add(s);
    dust.push(s);
  }

  // старые частицы: бумажные ромбы + тёмные шары
  const oldShardGeo = new THREE.OctahedronGeometry(1, 0);
  const oldShards = new THREE.InstancedMesh(oldShardGeo, new THREE.MeshStandardMaterial({ color: 0xe6d2a8, roughness: 0.9, flatShading: true }), OLD_MAX);
  oldShards.frustumCulled = false;
  oldShards.instanceMatrix.setUsage(THREE.DynamicDrawUsage);
  oldGroup.add(oldShards);
  const oldPuffGeo = new THREE.IcosahedronGeometry(1, 1);
  const oldPuffs = new THREE.InstancedMesh(oldPuffGeo, new THREE.MeshStandardMaterial({ color: 0x302b25, roughness: 1, flatShading: true }), OLD_MAX);
  oldPuffs.frustumCulled = false;
  oldPuffs.instanceMatrix.setUsage(THREE.DynamicDrawUsage);
  oldGroup.add(oldPuffs);

  // ---------- СЛЕД ----------
  const TR_MAX = 420;
  const trailGeo = new THREE.BufferGeometry();
  const trPos = new Float32Array(TR_MAX * 3 * 3); // 3 полосы: лево, центр, право
  const trCol = new Float32Array(TR_MAX * 3 * 3);
  const trUv = new Float32Array(TR_MAX * 3 * 2);
  const trIdx = [];
  for (let i = 0; i < TR_MAX - 2; i++) {
    const a = i * 3, b = a + 3;
    // полоса лево-центр и центр-право
    trIdx.push(a, a + 1, b, b, a + 1, b + 1);
    trIdx.push(a + 1, a + 2, b + 1, b + 1, a + 2, b + 2);
  }
  trailGeo.setAttribute('position', new THREE.BufferAttribute(trPos, 3));
  trailGeo.setAttribute('color', new THREE.BufferAttribute(trCol, 3));
  trailGeo.setAttribute('uv', new THREE.BufferAttribute(trUv, 2));
  trailGeo.setIndex(trIdx);
  const alphaCanvas = document.createElement('canvas');
  alphaCanvas.width = 64; alphaCanvas.height = 64;
  {
    const c = alphaCanvas.getContext('2d');
    const g = c.createLinearGradient(0, 0, 64, 0);
    g.addColorStop(0, 'rgba(255,255,255,0)'); g.addColorStop(0.22, 'rgba(255,255,255,0.85)');
    g.addColorStop(0.5, 'rgba(255,255,255,1)'); g.addColorStop(0.78, 'rgba(255,255,255,0.85)'); g.addColorStop(1, 'rgba(255,255,255,0)');
    c.fillStyle = g; c.fillRect(0, 0, 64, 64);
    const rng = mulberry32(99);
    for (let i = 0; i < 130; i++) {
      c.fillStyle = 'rgba(255,255,255,' + (0.5 + rng() * 0.5) + ')';
      c.beginPath(); c.ellipse(rng() * 64, rng() * 64, 2 + rng() * 5, 1 + rng() * 3, rng() * 3, 0, TAU); c.fill();
    }
  }
  const alphaTex = new THREE.CanvasTexture(alphaCanvas);
  const trailMesh = new THREE.Mesh(trailGeo, new THREE.MeshStandardMaterial({
    map: soil.map, bumpMap: soil.bump, bumpScale: 0.7, alphaMap: alphaTex, transparent: true, alphaTest: 0.25,
    roughness: 1, vertexColors: true, color: 0xc2a888, depthWrite: true, polygonOffset: true, polygonOffsetFactor: -2, polygonOffsetUnits: -2,
  }));
  trailMesh.receiveShadow = true;
  trailMesh.frustumCulled = false;
  newGroup.add(trailMesh);

  // кратеры от ударов
  const craterGroup = new THREE.Group();
  newGroup.add(craterGroup);
  function makeCrater(x, z, yaw) {
    const g = new THREE.Group();
    const disc = new THREE.Mesh(new THREE.CircleGeometry(1.05, 40), new THREE.MeshStandardMaterial({ color: 0x1b130d, roughness: 1, transparent: true, opacity: 0.88, polygonOffset: true, polygonOffsetFactor: -3, polygonOffsetUnits: -3 }));
    disc.rotation.x = -Math.PI / 2;
    g.add(disc);
    const rim = new THREE.Mesh(new THREE.RingGeometry(0.9, 1.38, 40, 2), new THREE.MeshStandardMaterial({ color: 0x4b3523, roughness: 1, transparent: true, opacity: 0.85, polygonOffset: true, polygonOffsetFactor: -2, polygonOffsetUnits: -2 }));
    rim.rotation.x = -Math.PI / 2;
    rim.position.y = 0.01;
    g.add(rim);
    const rng = mulberry32(Math.floor(x * 97 + z * 53));
    for (let i = 0; i < 16; i++) {
      const a = rng() * TAU, r = 1.15 + rng() * 0.65;
      const d = new THREE.Mesh(clodGeo, new THREE.MeshStandardMaterial({ color: 0x4a3524, roughness: 1 }));
      const s = 0.05 + rng() * 0.1;
      d.scale.set(s * 1.3, s * 0.75, s);
      d.position.set(Math.cos(a) * r, s * 0.35, Math.sin(a) * r);
      d.rotation.set(rng() * 3, rng() * 3, rng() * 3);
      g.add(d);
    }
    g.position.set(x, 0.02, z);
    g.rotation.y = yaw;
    return g;
  }

  // ---------- сборка аналитического состояния ----------
  const dummy = new THREE.Object3D();
  const color = new THREE.Color();
  const _v = new THREE.Vector3();

  function moundWorld(s) {
    const p = pathPoint(s), h = pathHeading(s);
    return { x: p.x, z: p.z, h };
  }

  function buildProjectiles(t, samples, events, phaseLog, TUNING) {
    // возвращает список комьев {x,y,z,vx,vy,vz,age,life,size,kind,spin}
    const list = [];
    const G = 32;
    function addSpawn(ev, k, ts, origin, phaseKind, dirx, dirz) {
      const rng = mulberry32((ev.i + 1) * 7919 + k * 104729 + phaseKind * 31);
      const life = 0.55 + rng() * 0.85;
      const age = t - ts;
      if (age < 0 || age > life) return;
      const ang = rng() * TAU;
      const rad = 0.25 + rng() * 1.35;
      let sp, up, sd, sz;
      if (phaseKind === 0) { // telegraph trickle
        sp = 0.4 + rng() * 1.1; up = 1.2 + rng() * 1.8; sd = 0.25;
        sz = 0.035 + rng() * 0.07;
      } else if (phaseKind === 1) { // hunt spray
        sp = 1.0 + rng() * 2.6; up = 2.0 + rng() * 3.0; sd = 1.6;
        sz = 0.045 + rng() * 0.105;
      } else if (phaseKind === 2) { // strike burst
        sp = 1.8 + rng() * 5.2; up = 2.8 + rng() * 5.8; sd = 0.4;
        sz = 0.045 + rng() * 0.15;
      } else { // cooldown crumbs
        sp = 0.2 + rng() * 0.7; up = 0.8 + rng() * 1.2; sd = 0.2;
        sz = 0.03 + rng() * 0.05;
      }
      const ca = Math.cos(ang), sa = Math.sin(ang);
      const ox = origin.x + ca * rad * 0.85, oz = origin.z + sa * rad * 0.85;
      const vx = ca * sp * sd + dirx * sp * (phaseKind === 1 ? 0.7 : 0.15);
      const vz = sa * sp * sd + dirz * sp * (phaseKind === 1 ? 0.7 : 0.15);
      const vy = up;
      const x = ox + vx * age;
      const z = oz + vz * age;
      const y = 0.06 + vy * age - 0.5 * G * age * age;
      if (y < -0.15) return;
      list.push({ x, y: Math.max(y, 0.02), z, age, life, size: sz, vx, vy, vz, spin: rng() * 6.28, spinV: (rng() - 0.5) * 10, tone: rng(), phaseKind });
    }

    let evCounter = 0;
    // непрерывные выбросы по фазам
    const contRate = { TELEGRAPH: 0.085, HUNT: 0.038, COOLDOWN: 0.22 };
    for (let pi = 0; pi < phaseLog.length; pi++) {
      const seg = phaseLog[pi];
      if (!(seg.phase in contRate)) continue;
      const t0 = seg.t, t1 = pi + 1 < phaseLog.length ? phaseLog[pi + 1].t : t;
      if (t < t0) continue;
      const step = contRate[seg.phase];
      const kind = seg.phase === 'TELEGRAPH' ? 0 : seg.phase === 'HUNT' ? 1 : 3;
      const n = Math.floor((Math.min(t, t1) - t0) / step);
      for (let k = 0; k <= n; k++) {
        const ts = t0 + k * step;
        // позиция крота в момент ts
        let sAt = 0;
        for (let si = 0; si < samples.length; si++) { if (samples[si].t >= ts) { sAt = samples[si].mole.s; break; } sAt = samples[si].mole.s; }
        const mw = moundWorld(sAt);
        const ev = { i: pi * 100 + k };
        addSpawn(ev, k, ts, { x: mw.x, z: mw.z }, kind, 0, 0);
        if (seg.phase === 'HUNT') {
          // второй, более крупный боковой выброс
          const ev2 = { i: pi * 100 + k + 7000 };
          addSpawn(ev2, k, ts + 0.01, { x: mw.x, z: mw.z }, 1, 0, 0);
        }
      }
    }
    // залповые события
    for (let ei = 0; ei < events.length; ei++) {
      const ev = events[ei];
      if (ev.t > t) break;
      if (ev.type === 'strike') {
        const dirx = ev.dirX || 1, dirz = ev.dirZ || 0;
        const pStrike = pathPoint(ev.s);
        for (let k = 0; k < 78; k++) addSpawn({ i: 20000 + ei * 97 }, k, ev.t, { x: pStrike.x, z: pStrike.z }, 2, dirx, dirz);
      } else if (ev.type === 'land') {
        for (let k = 0; k < 14; k++) addSpawn({ i: 40000 + ei * 53 }, k, ev.t, { x: ev.x, z: ev.z }, 3, 0, 0);
      }
    }
    return list;
  }

  const state = { look: 'new' };
  let cratersMade = [];
  let lastSim = null;

  function update(sample, time, sim) {
    const m = sample.mole;
    const mw = moundWorld(m.s);
    group.position.set(mw.x, 0, mw.z);
    group.rotation.y = -mw.h + Math.PI / 2;

    const look = state.look;
    newGroup.visible = look === 'new';
    oldGroup.visible = look === 'old';

    const h = m.moundH;
    if (look === 'old') {
      const oh = Math.max(0.06, h * 0.62);
      oldMound.scale.set(1, oh, 1);
      oldMound.rotation.y = time * (m.phase === 'HUNT' ? 2.5 : 0.4);
      // старые частицы
      const list = buildProjectiles(time, sim.samples, sim.events, sim.phaseLog, sim.tuning);
      let nS = 0, nP = 0;
      for (const b of list) {
        const fade = 1 - smoothstep(b.life * 0.75, b.life, b.age);
        if (b.phaseKind === 2 && nS < OLD_MAX) {
          dummy.position.set(b.x, b.y, b.z);
          dummy.rotation.set(b.age * 5 + b.spin, b.age * 7, b.spin * 0.5);
          dummy.scale.set(b.size * 3.2 * fade, b.size * 5.2 * fade, b.size * 3.2 * fade);
          dummy.updateMatrix(); oldShards.setMatrixAt(nS++, dummy.matrix);
        }
        if ((b.phaseKind === 2 || b.phaseKind === 1) && nP < OLD_MAX) {
          const a = b.age / b.life;
          const sc = (0.16 + a * 0.7) * (b.phaseKind === 2 ? 1.15 : 0.75) * (b.tone > 0.4 ? 1 : 0);
          if (sc > 0) {
            dummy.position.set(b.x, 0.25 + a * 0.9, b.z);
            dummy.rotation.set(0, 0, 0);
            dummy.scale.setScalar(sc);
            dummy.updateMatrix(); oldPuffs.setMatrixAt(nP++, dummy.matrix);
          }
        }
      }
      dummy.scale.setScalar(0); dummy.updateMatrix();
      for (let i = nS; i < OLD_MAX; i++) oldShards.setMatrixAt(i, dummy.matrix);
      for (let i = nP; i < OLD_MAX; i++) oldPuffs.setMatrixAt(i, dummy.matrix);
      oldShards.instanceMatrix.needsUpdate = true; oldPuffs.instanceMatrix.needsUpdate = true;
      return;
    }

    // === НОВЫЙ ВИД ===
    // вал
    const hh = Math.max(0.0001, h);
    const pa = moundGeo.attributes.position;
    for (let i = 0; i <= RINGS; i++) {
      const r = i / RINGS;
      for (let j = 0; j <= SEGS; j++) {
        const ang = (j / SEGS) * TAU;
        const k = i * (SEGS + 1) + j;
        pa.setY(k, domeHeight(r, ang, hh));
        // лёгкое «дыхание» радиуса при движении
        pa.setX(k, Math.cos(ang) * r * 1.62);
        pa.setZ(k, Math.sin(ang) * r * 1.62);
      }
    }
    pa.needsUpdate = true;
    moundGeo.computeVertexNormals();

    // комья на валу
    for (let i = 0; i < clingCount; i++) {
      const c = clingData[i];
      const y = domeHeight(c.r, c.ang, hh);
      const rad = c.r * 1.62;
      const wob = 1 + Math.sin(time * (m.phase === 'HUNT' ? 14 : 4) + i) * (m.phase === 'HUNT' ? 0.12 : 0.03);
      dummy.position.set(Math.cos(c.ang) * rad, y + c.s * 0.35, Math.sin(c.ang) * rad);
      dummy.rotation.set(c.rx + time * 0.2, c.ry, c.rz);
      dummy.scale.setScalar(c.s * (h > 0.05 ? 1 : 0.001) * wob);
      dummy.updateMatrix();
      cling.setMatrixAt(i, dummy.matrix);
    }
    cling.instanceMatrix.needsUpdate = true;

    // плиты корки
    const plateVis = smoothstep(0.45, 0.85, h);
    for (let i = 0; i < plateCount; i++) {
      const pd = plateData[i];
      const rad = pd.r * 1.62;
      const px = Math.cos(pd.ang) * rad, pz = Math.sin(pd.ang) * rad;
      const py = domeHeight(pd.r, pd.ang, hh) + pd.th * 0.6;
      const tiltUp = 1 + (m.phase === 'TELEGRAPH' ? 0.3 * Math.sin(time * 21 + i) : 0) + (m.phase === 'HUNT' ? 0.25 : 0);
      dummy.position.set(px, py, pz);
      dummy.rotation.set(pd.tilt * tiltUp, -pd.ang + Math.PI / 2 + pd.rot * 0.15, pd.tilt * 0.35 * Math.sin(pd.ang));
      dummy.scale.set(pd.w * plateVis, pd.th, pd.d * plateVis);
      dummy.updateMatrix();
      plates.setMatrixAt(i, dummy.matrix);
    }
    plates.instanceMatrix.needsUpdate = true;

    // след: строим по историческим сэмплам до текущего момента
    const trStep = 0.13;
    let count = 0;
    let lastS = null;
    const tNow = time;
    // сэмплы идут с шагом SIM_DT ~0.0167; берём каждый ~8-й и всегда последний
    const stepEvery = Math.max(1, Math.round(trStep / (sim.samples[1] ? sim.samples[1].t - sim.samples[0].t : 0.0167)));
    let lastIdx = -1;
    for (let si = 0; si < sim.samples.length; si++) {
      const sm = sim.samples[si];
      if (sm.t > tNow) break;
      lastIdx = si;
      if (si % stepEvery !== 0) continue;
      pushTrailPoint(sm.mole.s, count, tNow - sm.t);
      count++;
      if (count >= TR_MAX - 1) break;
    }
    // текущая точка
    if (count < TR_MAX && (count === 0 || Math.abs(sim.samples[Math.max(0, lastIdx)].mole.s - (lastS ?? -999)) > 0.02)) {
      pushTrailPoint(m.s, count, 0);
      count++;
    }
    trailGeo.setDrawRange(0, Math.max(0, (count - 1) * 12));
    trailGeo.attributes.position.needsUpdate = true;
    trailGeo.attributes.color.needsUpdate = true;
    trailGeo.attributes.uv.needsUpdate = true;
    trailGeo.computeVertexNormals();
    trailGeo.boundingSphere = new THREE.Sphere(new THREE.Vector3(mw.x, 0, mw.z), 60);

    // кратеры
    while (cratersMade.length < sim.events.filter(e => e.type === 'strike' && e.t <= tNow).length) {
      const strikes = sim.events.filter(e => e.type === 'strike' && e.t <= tNow);
      const ev = strikes[cratersMade.length];
      const cg = makeCrater(ev.x, ev.z, ev.dir || 0);
      const age = tNow - ev.t;
      const k = smoothstep(0, 0.12, age);
      cg.scale.setScalar(0.2 + 0.8 * k);
      craterGroup.add(cg);
      cratersMade.push(cg);
    }

    // частицы нового вида
    const list = buildProjectiles(tNow, sim.samples, sim.events, sim.phaseLog, sim.tuning);
    let nC = 0, nSod = 0;
    let nDust = 0;
    for (const b of list) {
      const fade = 1 - smoothstep(b.life * 0.7, b.life, b.age);
      if (nC < CLOD_MAX && b.phaseKind !== 2 || (nC < CLOD_MAX && b.tone > 0.25)) {
        dummy.position.set(b.x, b.y, b.z);
        dummy.rotation.set(b.spin + b.age * b.spinV, b.age * b.spinV * 0.6, b.spin * 1.7);
        const sc = b.size * fade * 1.15;
        dummy.scale.set(sc * (0.85 + b.tone * 0.5), sc * (0.7 + b.tone * 0.4), sc);
        dummy.updateMatrix();
        clods.setMatrixAt(nC, dummy.matrix);
        color.setRGB(lerp(0.42, 0.78, b.tone), lerp(0.34, 0.62, b.tone), lerp(0.24, 0.44, b.tone));
        clods.setColorAt(nC, color);
        nC++;
      }
      if (b.phaseKind === 2 && b.tone > 0.42 && nSod < SOD_MAX) {
        dummy.position.set(b.x, b.y, b.z);
        dummy.rotation.set(b.age * 6 + b.spin, b.spin + b.age * 3, b.age * 5);
        const sc = (0.16 + b.tone * 0.3) * fade;
        dummy.scale.set(sc, 0.045, sc * 0.72);
        dummy.updateMatrix();
        sodChunks.setMatrixAt(nSod++, dummy.matrix);
      }
      if ((b.phaseKind === 2 || b.phaseKind === 1) && b.tone > 0.55 && nDust < DUST_MAX) {
        const a = b.age / b.life;
        const sp = dust[nDust++];
        sp.visible = true;
        sp.position.set(b.x, Math.min(2.2, 0.35 + a * 1.2 + b.tone * 0.5), b.z);
        const sc = (0.55 + a * 2.4) * (b.phaseKind === 2 ? 1.0 : 0.73);
        sp.scale.set(sc * (1 + b.tone * 0.5), sc, 1);
        sp.material.opacity = (b.phaseKind === 2 ? 0.42 : 0.24) * fade;
        sp.material.rotation = b.spin + a * 1.5;
      }
    }
    dummy.scale.setScalar(0); dummy.updateMatrix();
    for (let i = nC; i < CLOD_MAX; i++) clods.setMatrixAt(i, dummy.matrix);
    for (let i = nSod; i < SOD_MAX; i++) sodChunks.setMatrixAt(i, dummy.matrix);
    for (let i = nDust; i < DUST_MAX; i++) dust[i].visible = false;
    clods.instanceMatrix.needsUpdate = true;
    if (clods.instanceColor) clods.instanceColor.needsUpdate = true;
    sodChunks.instanceMatrix.needsUpdate = true;
  }

  function pushTrailPoint(s, k, age) {
    if (k >= TR_MAX) return;
    const p = pathPoint(s), h = pathHeading(s);
    const nx = -Math.sin(h), nz = Math.cos(h);
    // колея слегка расширяется со временем и сужается у свежей точки
    const ageK = smoothstep(0.0, 1.2, age);
    const halfW = lerp(0.36, 0.66, ageK) * (0.92 + fbm2(s * 0.7, k * 0.2, 2, 0.5, 41) * 0.16);
    const yEdge = 0.025 + ageK * 0.03;
    const yMid = 0.075 + ageK * 0.075 * (0.6 + fbm2(s * 0.9, 3.3, 3, 0.5, 13) * 0.8);
    const wob = (fbm2(s * 0.45, 1.7, 2, 0.5, 27) - 0.5) * 0.14;
    const offs = [
      { o: -halfW, y: yEdge, c: 0.42 },
      { o: wob, y: yMid, c: 0.86 },
      { o: halfW, y: yEdge, c: 0.42 },
    ];
    for (let j = 0; j < 3; j++) {
      const vi = (k * 3 + j);
      const o = offs[j];
      trPos[vi * 3] = p.x + nx * o.o;
      trPos[vi * 3 + 1] = o.y;
      trPos[vi * 3 + 2] = p.z + nz * o.o;
      const n = fbm2(s * 1.1 + j * 0.7, k * 0.11, 2, 0.5, 17);
      const shade = o.c * (0.78 + n * 0.35) * (1 - (ageK > 0.85 ? 0.08 : 0));
      trCol[vi * 3] = 0.78 * shade; trCol[vi * 3 + 1] = 0.62 * shade; trCol[vi * 3 + 2] = 0.45 * shade;
      trUv[vi * 2] = j === 1 ? 0.5 : (j === 0 ? 0.04 : 0.96);
      trUv[vi * 2 + 1] = s * 0.55;
    }
  }

  return {
    group,
    state,
    setLook(look) { state.look = look === 'old' ? 'old' : 'new'; },
    reset() { for (const c of cratersMade) craterGroup.remove(c); cratersMade = []; },
    update(sample, time, sim) {
      if (sim !== lastSim) { this.reset(); lastSim = sim; }
      update(sample, time, sim);
    }
  };
}
