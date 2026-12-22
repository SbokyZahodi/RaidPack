import * as THREE from '../vendor/three.module.js';
import { clamp, lerp, smoothstep, easeInOut } from './util.js';
import { simulate, sampleAt, pathPoint, pathHeading, PHASES, modeInfo, T_TOTAL, TUNING } from './sim.js';
import { createWorld } from './world.js';
import { createMole } from './mole.js';
import { createPlayer } from './player.js';

const canvas = document.getElementById('view');
const renderer = new THREE.WebGLRenderer({ canvas, antialias: true, powerPreference: 'high-performance' });
renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
renderer.setSize(window.innerWidth, window.innerHeight, false);
renderer.shadowMap.enabled = true;
renderer.shadowMap.type = THREE.PCFSoftShadowMap;
renderer.toneMapping = THREE.ACESFilmicToneMapping;
renderer.toneMappingExposure = 1.16;
renderer.outputColorSpace = THREE.SRGBColorSpace;

const sim = simulate(T_TOTAL);
const world = createWorld(renderer);
const scene = world.scene;
const mole = createMole(renderer);
scene.add(mole.group);
const player = createPlayer();
scene.add(player.root);

const camera = new THREE.PerspectiveCamera(41, window.innerWidth / window.innerHeight, 0.08, 220);

const state = {
  time: 0, playing: false, speed: 1, look: 'new', cam: 'cine', clean: false, uiHidden: false,
  dirty: true, orbitOverride: null, fov: 41,
  free: { theta: 0.7, phi: 0.95, radius: 8.5 },
  playerCard: { mode: null, note: null, signal: -1 },
};

const url = new URLSearchParams(location.search);
if (url.get('look')) state.look = url.get('look') === 'old' ? 'old' : 'new';
if (url.get('cam')) state.cam = url.get('cam');
if (url.get('clean') === '1') { state.clean = true; document.body.classList.add('clean'); }
if (url.has('time')) state.time = clamp(parseFloat(url.get('time')) || 0, 0, T_TOTAL);

const CAM_KEYS = [
  { t: 0.0, r: 13.5, h: 5.4, sw: -0.35, b: 0.65 },
  { t: 1.8, r: 9.6, h: 3.5, sw: -0.5, b: 0.55 },
  { t: 2.25, r: 7.8, h: 2.4, sw: 0.3, b: 0.35 },
  { t: 2.7, r: 9.6, h: 2.7, sw: 0.55, b: 0.45 },
  { t: 4.0, r: 11.5, h: 2.6, sw: 0.35, b: 0.5 },
  { t: 4.63, r: 8.8, h: 2.15, sw: 0.1, b: 0.35 },
  { t: 5.4, r: 10.0, h: 2.8, sw: -0.15, b: 0.55 },
  { t: 6.5, r: 9.2, h: 3.0, sw: -0.45, b: 0.6 },
  { t: 9.0, r: 9.0, h: 3.2, sw: 0.2, b: 0.55 },
  { t: 10.1, r: 7.4, h: 2.5, sw: 0.35, b: 0.35 },
  { t: 10.9, r: 9.2, h: 2.45, sw: 0.5, b: 0.4 },
  { t: 13.0, r: 10.4, h: 2.6, sw: 0.35, b: 0.5 },
  { t: 13.23, r: 7.3, h: 1.95, sw: 0.1, b: 0.35 },
  { t: 14.1, r: 8.4, h: 2.4, sw: -0.25, b: 0.55 },
  { t: 15.4, r: 9.4, h: 2.9, sw: -0.5, b: 0.6 },
  { t: 17.6, r: 8.2, h: 2.2, sw: 0.15, b: 0.45 },
  { t: 19.0, r: 10.2, h: 2.7, sw: 0.75, b: 0.5 },
  { t: 20.5, r: 9.0, h: 2.4, sw: 0.95, b: 0.48 },
  { t: 21.8, r: 7.0, h: 2.0, sw: 1.15, b: 0.48 },
  { t: 23.0, r: 6.2, h: 1.9, sw: 1.25, b: 0.5 },
  { t: 24.0, r: 12.5, h: 4.8, sw: 0.9, b: 0.5 },
];
function camAt(t) {
  let i = 0;
  while (i < CAM_KEYS.length - 2 && CAM_KEYS[i + 1].t <= t) i++;
  const a = CAM_KEYS[i], b = CAM_KEYS[i + 1];
  const k = easeInOut(clamp((t - a.t) / (b.t - a.t), 0, 1));
  return { r: lerp(a.r, b.r, k), h: lerp(a.h, b.h, k), sw: lerp(a.sw, b.sw, k), b: lerp(a.b, b.b, k) };
}
function camGeom(sample, t) {
  const mx = sample.mole.x, mz = sample.mole.z;
  const px = sample.player.x, pz = sample.player.z;
  const mh = sample.mole.yaw;
  const k = camAt(t);
  const bias = state.orbitOverride?.bias ?? k.b;
  const center = new THREE.Vector3(lerp(mx, px, bias), lerp(0.35 + sample.mole.moundH * 0.55, 0.95 + sample.player.y, bias) * 0.8 + 0.25, lerp(mz, pz, bias));
  let radius, height, angle;
  if (state.orbitOverride) {
    radius = state.orbitOverride.radius ?? k.r;
    height = state.orbitOverride.height ?? k.h;
    angle = state.orbitOverride.angle ?? (mh + Math.PI / 2 + k.sw);
  } else if (state.cam === 'free') {
    radius = state.free.radius;
    height = Math.sin(state.free.phi) * radius;
    angle = state.free.theta;
    const flat = Math.cos(state.free.phi) * radius;
    return { center, pos: new THREE.Vector3(center.x + Math.cos(angle) * flat, center.y + height, center.z + Math.sin(angle) * flat) };
  } else {
    radius = k.r; height = k.h; angle = mh + Math.PI / 2 + k.sw;
  }
  return { center, pos: new THREE.Vector3(center.x + Math.cos(angle) * radius, center.y + height, center.z + Math.sin(angle) * radius) };
}
let camSmooth = null;
function updateCamera(sample, t, dt, snap = false) {
  const g = camGeom(sample, t);
  if (state.orbitOverride || state.cam === 'free') {
    camera.position.copy(g.pos);
    camera.lookAt(g.center);
    camSmooth = { p: g.pos.clone(), c: g.center.clone() };
  } else {
    if (!camSmooth || snap) camSmooth = { p: g.pos.clone(), c: g.center.clone() };
    const k = snap ? 1 : 1 - Math.pow(0.0005, dt);
    camSmooth.p.lerp(g.pos, k);
    camSmooth.c.lerp(g.center, k);
    camera.position.copy(camSmooth.p);
    camera.lookAt(camSmooth.c);
  }
  if (state.fov !== camera.fov) { camera.fov = state.fov; camera.updateProjectionMatrix(); }
}

const $ = id => document.getElementById(id);
const ui = {
  phaseName: $('phase-name'), phaseDesc: $('phase-desc'), phaseBar: $('phase-bar'),
  scrub: $('scrub'), timeRead: $('time-read'), play: $('btn-play'),
  pcMode: $('pc-mode'), pcNote: $('pc-note'), pcSignal: $('pc-signal'), pcCard: $('state-card'),
};
ui.scrub.max = String(T_TOTAL);
for (let i = 0; i < sim.phaseLog.length; i++) {
  const p = sim.phaseLog[i];
  const t1 = i + 1 < sim.phaseLog.length ? sim.phaseLog[i + 1].t : T_TOTAL;
  const d = document.createElement('div');
  d.style.left = (p.t / T_TOTAL * 100) + '%';
  d.style.width = ((t1 - p.t) / T_TOTAL * 100) + '%';
  const tone = PHASES[p.phase]?.tone || 'patrol';
  d.style.background = 'var(--' + tone + ')';
  d.dataset.phase = p.phase;
  ui.phaseBar.appendChild(d);
}
function setLook(look) {
  state.look = look === 'old' ? 'old' : 'new';
  mole.setLook(state.look);
  document.querySelectorAll('#seg-look button').forEach(b => b.classList.toggle('active', b.dataset.look === state.look));
  state.dirty = true;
}
function setCam(mode, showHint = true) {
  if (mode === 'hide') {
    state.uiHidden = !state.uiHidden;
    $('ui').classList.toggle('hidden', state.uiHidden);
    $('restore-ui').classList.toggle('show', state.uiHidden);
    return;
  }
  state.cam = mode;
  state.orbitOverride = null;
  document.querySelectorAll('#seg-cam button').forEach(b => b.classList.toggle('active', b.dataset.cam === mode));
  $('free-hint').classList.toggle('show', mode === 'free' && showHint);
  $('cam-hint').textContent = mode === 'free' ? 'свободная камера: драг — вращение, колесо — приближение' : 'кинематографичная камера · драг/колесо — в свободном режиме';
  state.dirty = true;
}
function setPlaying(p) {
  state.playing = p;
  ui.play.textContent = p ? 'Пауза' : 'Играть';
}
document.querySelectorAll('#seg-look button').forEach(b => b.addEventListener('click', () => { setLook(b.dataset.look); renderNow(); }));
document.querySelectorAll('#seg-cam button').forEach(b => b.addEventListener('click', () => setCam(b.dataset.cam)));
document.querySelectorAll('#seg-speed button').forEach(b => b.addEventListener('click', () => {
  state.speed = parseFloat(b.dataset.speed) || 1;
  document.querySelectorAll('#seg-speed button').forEach(x => x.classList.toggle('active', x === b));
}));
ui.scrub.addEventListener('input', () => {
  state.time = parseFloat(ui.scrub.value) || 0;
  renderNow();
});
ui.play.addEventListener('click', () => setPlaying(!state.playing));
$('restore-ui').addEventListener('click', () => {
  state.uiHidden = false;
  $('ui').classList.remove('hidden');
  $('restore-ui').classList.remove('show');
});
window.addEventListener('keydown', e => {
  if (e.code === 'Space') { e.preventDefault(); setPlaying(!state.playing); }
  else if (e.code === 'KeyH') { setCam('hide'); }
  else if (e.code === 'ArrowRight') { state.time = clamp(state.time + (e.shiftKey ? 1 : 0.1), 0, T_TOTAL); renderNow(); }
  else if (e.code === 'ArrowLeft') { state.time = clamp(state.time - (e.shiftKey ? 1 : 0.1), 0, T_TOTAL); renderNow(); }
});

let dragging = false, lastX = 0, lastY = 0;
canvas.addEventListener('pointerdown', e => {
  if (state.cam !== 'free') return;
  dragging = true; lastX = e.clientX; lastY = e.clientY; canvas.setPointerCapture(e.pointerId);
});
canvas.addEventListener('pointermove', e => {
  if (!dragging) return;
  state.free.theta -= (e.clientX - lastX) * 0.006;
  state.free.phi = clamp(state.free.phi - (e.clientY - lastY) * 0.005, 0.18, 1.45);
  lastX = e.clientX; lastY = e.clientY;
  state.dirty = true;
});
canvas.addEventListener('pointerup', e => { dragging = false; try { canvas.releasePointerCapture(e.pointerId); } catch {} });
canvas.addEventListener('wheel', e => {
  if (state.cam !== 'free') return;
  e.preventDefault();
  state.free.radius = clamp(state.free.radius * (1 + Math.sign(e.deltaY) * 0.1), 2.5, 40);
  state.dirty = true;
}, { passive: false });

function updateUI(sample) {
  const ph = sample.mole.phase;
  const info = PHASES[ph] || PHASES.PATROL;
  if (ui.phaseName.dataset.p !== ph) {
    ui.phaseName.dataset.p = ph;
    ui.phaseName.textContent = info.label;
    ui.phaseDesc.textContent = info.desc;
    ui.phaseName.style.color = 'var(--' + info.tone + ')';
  }
  const pc = state.playerCard;
  const mi = modeInfo(sample.player.mode);
  if (pc.mode !== sample.player.mode) {
    pc.mode = sample.player.mode;
    ui.pcMode.textContent = mi.label;
    ui.pcNote.textContent = mi.note;
    ui.pcCard.dataset.tone = mi.tone;
  }
  const sig = clamp(sample.player.signal, 0, 1);
  const sigRounded = Math.round(sig * 100);
  if (pc.signal !== sigRounded) {
    pc.signal = sigRounded;
    ui.pcSignal.style.width = sigRounded + '%';
    ui.pcSignal.style.background = sig > TUNING.silentThreshold ? 'var(--strike)' : 'var(--accent2)';
  }
  ui.scrub.value = String(sample.t);
  ui.timeRead.textContent = sample.t.toFixed(1).padStart(4, '0') + ' / ' + T_TOTAL.toFixed(1) + ' с';
}

function syncFrame(sample, t) {
  mole.update(sample, t, sim);
  player.update(sample, 0, t);
  if (world.sun) {
    world.sun.position.set(sample.mole.x - 18, 26, sample.mole.z + 14);
    world.sun.target.position.set(sample.mole.x, 0, sample.mole.z);
    world.sun.target.updateMatrixWorld();
  }
  updateUI(sample);
}
function renderNow() {
  const t = clamp(state.time, 0, T_TOTAL);
  const sample = sampleAt(sim, t);
  syncFrame(sample, t);
  updateCamera(sample, t, 0, true);
  renderer.render(scene, camera);
  state.dirty = false;
  return { t, phase: sample.mole.phase, look: state.look, cam: state.cam,
    mound: { x: +sample.mole.x.toFixed(2), z: +sample.mole.z.toFixed(2), h: +sample.mole.moundH.toFixed(2) },
    player: { x: +sample.player.x.toFixed(2), y: +sample.player.y.toFixed(2), z: +sample.player.z.toFixed(2), mode: sample.player.mode },
    camPos: camera.position.toArray().map(v => +v.toFixed(2)) };
}

let lastFrame = performance.now();
let lastTime = state.time;
function loop(now) {
  const dt = Math.max(0, Math.min(0.1, (now - lastFrame) / 1000));
  lastFrame = now;
  if (state.playing) {
    state.time += dt * state.speed;
    if (state.time >= T_TOTAL) state.time = 0;
    const t = clamp(state.time, 0, T_TOTAL);
    const sample = sampleAt(sim, t);
    syncFrame(sample, t);
    player.update(sample, dt * state.speed, t);
    updateCamera(sample, t, dt, false);
    renderer.render(scene, camera);
    state.dirty = false;
  } else if (state.dirty) {
    renderNow();
  }
  requestAnimationFrame(loop);
}

window.addEventListener('resize', () => {
  camera.aspect = window.innerWidth / window.innerHeight;
  camera.updateProjectionMatrix();
  renderer.setSize(window.innerWidth, window.innerHeight, false);
  state.dirty = true;
});

window.__renderAt = (t) => {
  setPlaying(false);
  state.time = clamp(+t || 0, 0, T_TOTAL);
  return renderNow();
};
window.__setShot = (arg) => {
  let o = arg;
  if (typeof arg === 'string') { try { o = JSON.parse(arg); } catch { o = { look: arg }; } }
  if (!o || typeof o !== 'object') o = {};
  if (o.look) setLook(o.look);
  if (typeof o.clean === 'boolean') { state.clean = o.clean; document.body.classList.toggle('clean', state.clean); }
  else if (o.clean === '1' || o.clean === 'on' || o.clean === 'true') { state.clean = true; document.body.classList.add('clean'); }
  if (o.cam === 'hide') {
    state.uiHidden = true;
    $('ui').classList.add('hidden');
    $('restore-ui').classList.remove('show');
  } else if (o.cam) setCam(o.cam);
  if (typeof o.fov === 'number') { state.fov = o.fov; camera.fov = o.fov; camera.updateProjectionMatrix(); }
  if (o.orbit) { state.orbitOverride = o.orbit; state.cam = 'cine'; state.uiHidden = false; $('ui').classList.remove('hidden'); }
  else if (!o.keepOrbit) state.orbitOverride = null;
  if (o.free) Object.assign(state.free, o.free);
  if (typeof o.time === 'number') state.time = clamp(o.time, 0, T_TOTAL);
  camSmooth = null;
  setPlaying(false);
  renderNow();
  return true;
};
window.__info = () => ({
  ok: true, t: state.time, look: state.look, cam: state.cam, clean: state.clean,
  phases: sim.phaseLog.map(p => [+p.t.toFixed(2), p.phase]),
  drawCalls: renderer.info.render.calls, triangles: renderer.info.render.triangles,
});

setLook(state.look);
setPlaying(!url.has('paused'));
requestAnimationFrame(loop);
window.__ready = true;
