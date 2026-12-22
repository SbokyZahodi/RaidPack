// Детерминированная симуляция логики крота и игрока (без three.js) — 24 секунды сценария.
// Константы повторяют переработанную логику MoleBehavior (1 блок = 1 м, 20 тиков/с).
import { clamp, lerp, smoothstep, mulberry32 } from './util.js';

export const T_TOTAL = 24.0;
export const SIM_DT = 1 / 60;
export const TICKS_PER_SEC = 20;

export const TUNING = {
  // Геометрия
  radius: 1.45,
  catchDist: 1.80,
  catchY: 1.85,
  // Скорости, блоков/тик → м/с
  patrolSpeed: 0.07 * 20,
  creepSpeed: 0.028 * 20,
  cooldownSpeed: 0.095 * 20,
  huntBase: 0.40 * 20,
  huntMax: 0.44 * 20,
  // Тайминги
  telegraphTicks: 10,
  freezeLoseTicks: 8,
  maxHuntTicks: 240,
  strikeTicks: 10,
  searchChurnTicks: 35,
  searchTotalTicks: 65,
  cooldownAfterStrikeTicks: 80,
  cooldownAfterSearchTicks: 70,
  silentThreshold: 0.08,
  // Игрок
  walkSpeed: 0.215 * 20,
  sprintSpeed: 0.28 * 20,
  sneakSpeed: 0.065 * 20,
  launchUp: 0.68 * 20,
  launchSide: 0.16 * 20,
  gravity: 0.08 * 20 * 20,
  downTime: 0.5,
  sneakAfterLand: 2.7,
  // Высоты вала (для визуала)
  mound: { patrol: 0.35, telegraph: 0.78, hunt: 1.0, search: 0.64, subsided: 0.15, cooldown: 0.26, strike: 1.0 },
};

// Извилистая тропа: длина дуги s → (x,z), касательная.
const PATH_MIN = -45, PATH_MAX = 100, PATH_STEP = 0.1;
const PATH_N = Math.round((PATH_MAX - PATH_MIN) / PATH_STEP) + 1;
const PATH_X = new Float64Array(PATH_N), PATH_Z = new Float64Array(PATH_N);
function rawHeading(s) {
  return 0.30 * Math.sin(s * 0.36 + 0.35) + 0.13 * Math.sin(s * 0.83 + 1.4) + 0.05 * Math.sin(s * 1.9);
}
(function buildPath() {
  const i0 = Math.round((0 - PATH_MIN) / PATH_STEP);
  PATH_X[i0] = 0; PATH_Z[i0] = 0;
  for (let i = i0 + 1; i < PATH_N; i++) {
    const s = PATH_MIN + i * PATH_STEP;
    const a = rawHeading(s - PATH_STEP * 0.5);
    PATH_X[i] = PATH_X[i - 1] + Math.cos(a) * PATH_STEP;
    PATH_Z[i] = PATH_Z[i - 1] + Math.sin(a) * PATH_STEP;
  }
  for (let i = i0 - 1; i >= 0; i--) {
    const s = PATH_MIN + (i + 1) * PATH_STEP;
    const a = rawHeading(s - PATH_STEP * 0.5);
    PATH_X[i] = PATH_X[i + 1] - Math.cos(a) * PATH_STEP;
    PATH_Z[i] = PATH_Z[i + 1] - Math.sin(a) * PATH_STEP;
  }
})();

export function pathPoint(s) {
  const f = clamp((s - PATH_MIN) / PATH_STEP, 0, PATH_N - 1.0001);
  const i = Math.floor(f), k = f - i;
  return { x: lerp(PATH_X[i], PATH_X[i + 1], k), z: lerp(PATH_Z[i], PATH_Z[i + 1], k) };
}
export function pathHeading(s) {
  const a = pathPoint(s - 0.5), b = pathPoint(s + 0.5);
  return Math.atan2(b.z - a.z, b.x - a.x);
}
export function pathNearestS(x, z, sGuess, span = 6) {
  let best = sGuess, bd = Infinity;
  for (let s = sGuess - span; s <= sGuess + span; s += 0.05) {
    const p = pathPoint(s);
    const d = (p.x - x) * (p.x - x) + (p.z - z) * (p.z - z);
    if (d < bd) { bd = d; best = s; }
  }
  return best;
}

export const PHASES = {
  PATROL: { label: 'ПОЛЗЁТ', tone: 'patrol',
    desc: 'Медленно рыхлит землю и слушает шаги. Пока вы стоите или крадётесь на Shift — оно вас не замечает.' },
  TELEGRAPH: { label: 'ЗАМЕР · ВСПУЧИВАЕТСЯ', tone: 'tele',
    desc: 'Услышал шаги: вал вздувается, пласты земли расходятся, комья дрожат. Есть полсекунды, чтобы замереть или уйти на Shift.' },
  HUNT: { label: 'БРОСАЕТСЯ', tone: 'hunt',
    desc: 'Идёт на цель быстрее бега — убежать нельзя. Спасение одно: замереть или перейти на Shift, тогда след теряется.' },
  STRIKE: { label: 'УДАР ИЗ-ПОД ЗЕМЛИ', tone: 'strike',
    desc: 'Взрывает грунт под ногами и подбрасывает вверх, как батут. После удара уходит на перезарядку.' },
  SEARCH: { label: 'ИЩЕТ · ВОРОШИТ ЗЕМЛЮ', tone: 'search',
    desc: 'Цель затихла — след потерян. Ещё немного ворошит землю на месте и оседает.' },
  COOLDOWN: { label: 'ПЕРЕЗАРЯДКА', tone: 'cool',
    desc: 'Уходит в землю и копит силы — сейчас не реагирует даже на громкие шаги. После перезарядки снова слушает землю.' },
};

const MODE_INFO = {
  idle: { label: 'Стоите на месте', note: 'тихо — крот не замечает', tone: 'quiet' },
  sneak: { label: 'Shift: крадётесь', note: 'тихо — крот не замечает', tone: 'quiet' },
  walk: { label: 'Идёте шагом', note: 'земля слышит шаги', tone: 'loud' },
  sprint: { label: 'Бежите', note: 'громко · убежать всё равно не выйдет', tone: 'loud' },
  air: { label: 'Подброшены!', note: 'батут из-под земли', tone: 'hit' },
  down: { label: 'Приземлились', note: 'сбиты с ног', tone: 'hit' },
};
export function modeInfo(mode) { return MODE_INFO[mode] || MODE_INFO.idle; }

// Скрипт игрока: время → действие. После удара игрок сам переходит на Shift-красться, затем замирает.
const ACTIONS = [
  { t: 2.0, mode: 'walk', dir: 1 },
  { t: 2.56, mode: 'sprint', dir: 1 },
  // Второй заход: игрок возвращается к валу шагом, его замечают, он разворачивается и пытается убежать.
  { t: 10.35, mode: 'walk', dir: -1 },
  { t: 10.95, mode: 'sprint', dir: 1 },
  // Финал: крадучись на Shift идёт навстречу кроту — тот проходит рядом, не реагируя.
  { t: 19.2, mode: 'sneak', dir: -1 },
  { t: 21.8, mode: 'idle', dir: -1 },
];

export function simulate(T = T_TOTAL, actions = ACTIONS) {
  const K = TUNING;
  const N = Math.round(T / SIM_DT) + 1;
  const samples = new Array(N);
  const events = [];
  const phaseLog = [];

  const player = {
    s: 5.6, s0: 5.6, mode: 'idle', signal: 0, dir: 1, lat: 0, airDir: 1,
    x: 0, y: 0, z: 0, vx: 0, vz: 0, vy: 0, heading: 0,
    downT: 0, sneakT: 0, airT: 0, hitAge: 99, landAge: 99,
  };
  const mole = {
    s: -2.2, phase: 'PATROL', phaseTicks: 0, phaseDur: 0, silentTicks: 0,
    acc: 0, moundH: K.mound.patrol, moundTarget: K.mound.patrol,
    speed: 0, moving: 1, targetS: 0, lastPush: 1, hits: 0,
  };
  let nextAction = 0;

  const logPhase = (t) => {
    const last = phaseLog[phaseLog.length - 1];
    if (!last || last.phase !== mole.phase) phaseLog.push({ t, phase: mole.phase });
  };

  function startPhase(phase, t) {
    mole.phase = phase; mole.phaseTicks = 0; mole.silentTicks = 0;
    logPhase(t);
    events.push({ type: 'phase', t, phase });
  }
  function beginTelegraph(t) {
    startPhase('TELEGRAPH', t);
    mole.phaseDur = K.telegraphTicks;
    mole.targetS = player.s;
    events.push({ type: 'telegraph', t, x: pathPoint(mole.s).x, z: pathPoint(mole.s).z, s: mole.s });
  }
  function enterSearch(t) {
    startPhase('SEARCH', t);
    mole.phaseDur = K.searchTotalTicks;
    events.push({ type: 'search', t, s: mole.s });
  }
  function enterCooldown(t, dur, retreatSign) {
    startPhase('COOLDOWN', t);
    mole.phaseDur = dur;
    mole.moving = retreatSign;
    events.push({ type: 'cooldown', t, dur, s: mole.s });
  }
  function beginHunt(t) {
    startPhase('HUNT', t);
    mole.phaseDur = K.maxHuntTicks;
    mole.moving = Math.sign(mole.targetS - mole.s) || 1;
    events.push({ type: 'hunt', t, s: mole.s });
  }

  function detectRange(sig, sprint, landed) {
    if (sig < K.silentThreshold) return 0;
    let r = 6 + 10.5 * sig;
    if (landed) r = Math.max(r, 22);
    if (sprint) r = Math.min(22, r + 5.5);
    return Math.min(r, 22);
  }
  function huntSpeed(sig, sprint) {
    return Math.min(K.huntMax, K.huntBase + 0.03 * sig + (sprint ? 0.03 : 0));
  }
  function placePlayer() {
    const p = pathPoint(player.s), h = pathHeading(player.s);
    const nx = -Math.sin(h), nz = Math.cos(h);
    player.x = p.x + nx * player.lat; player.z = p.z + nz * player.lat;
    player.heading = h + (player.dir < 0 ? Math.PI : 0);
  }

  function doStrike(t) {
    mole.phase = 'STRIKE'; mole.phaseTicks = 0; mole.phaseDur = K.strikeTicks; mole.silentTicks = 0;
    mole.hits++;
    logPhase(t);
    const dir = Math.sign(player.s - mole.s) || 1;
    const h = pathHeading(player.s);
    const p = pathPoint(player.s);
    const dx = Math.cos(h) * dir, dz = Math.sin(h) * dir;
    player.mode = 'air'; player.airT = 0; player.hitAge = 0; player.airDir = dir; player.dir = dir;
    player.vx = dx * K.launchSide; player.vz = dz * K.launchSide; player.vy = K.launchUp;
    player.x = p.x + (-Math.sin(h)) * player.lat; player.z = p.z + Math.cos(h) * player.lat; player.y = 0.0;
    player.s0 = player.s;
    events.push({ type: 'strike', t, s: player.s, x: p.x, z: p.z, dir, dirX: dx, dirZ: dz, hit: mole.hits });
    startPhase('STRIKE', t); // гарантирует событие phase STRIKE после strike
  }

  for (let i = 0; i < N; i++) {
    const t = i * SIM_DT;

    // --- Скриптовые действия игрока ---
    while (nextAction < actions.length && t + 1e-9 >= actions[nextAction].t) {
      const a = actions[nextAction++];
      if (player.mode === 'idle' || player.mode === 'walk' || player.mode === 'sprint' || player.mode === 'sneak') {
        player.mode = a.mode;
        if (a.dir) player.dir = a.dir;
        if (a.mode === 'sneak') { player.sneakT = 0; player.autoSneak = false; }
      }
    }

    // --- Игрок ---
    player.hitAge += SIM_DT; player.landAge += SIM_DT;
    if (player.mode !== 'air') placePlayer();
    if (player.mode === 'air') {
      player.airT += SIM_DT;
      player.vy -= K.gravity * SIM_DT;
      player.x += player.vx * SIM_DT; player.z += player.vz * SIM_DT; player.y += player.vy * SIM_DT;
      player.signal = 0;
      if (player.y <= 0 && player.vy < 0) {
        player.y = 0; player.vy = 0; player.vx = 0; player.vz = 0;
        player.s = pathNearestS(player.x, player.z, player.s0, 3.0);
        const hh = pathHeading(player.s);
        const nx = -Math.sin(hh), nz = Math.cos(hh);
        const pp = pathPoint(player.s);
        // приземляется, отшатнувшись вбок от колеи, чтобы потом крот мог пройти рядом
        player.lat = clamp((player.x - pp.x) * nx + (player.z - pp.z) * nz + 0.95, -1.8, 1.8);
        placePlayer();
        const landingS = player.s, lx = player.x, lz = player.z;
        player.mode = 'down'; player.downT = 0; player.landAge = 0; player.airT = 0; player.dir = 1; player.autoSneak = true;
        events.push({ type: 'land', t, s: landingS, x: lx, z: lz, hit: mole.hits });
      }
    } else {
      let sp = 0;
      if (player.mode === 'walk') { sp = K.walkSpeed; player.signal = (K.walkSpeed / 20 - 0.018) / 0.22; }
      else if (player.mode === 'sprint') { sp = K.sprintSpeed; player.signal = 1.0; }
      else if (player.mode === 'sneak') { sp = K.sneakSpeed; player.signal = 0.0; }
      else { player.signal = 0.0; }
      if (player.mode === 'down') {
        player.downT += SIM_DT;
        if (player.downT >= K.downTime) { player.mode = 'sneak'; player.sneakT = 0; player.dir = 1; player.autoSneak = true; }
      } else if (player.mode === 'sneak') {
        player.sneakT += SIM_DT;
        if (player.autoSneak && player.sneakT >= K.sneakAfterLand) player.mode = 'idle';
      }
      player.s += sp * player.dir * SIM_DT;
      player.y = 0;
    }
    if (player.mode !== 'walk' && player.mode !== 'sprint') {
      // стояние/красться/в воздухе — сигнал тишины
      if (player.mode !== 'air') player.signal = 0;
    }

    // --- Логика крота (тик 20 Гц) ---
    mole.acc += SIM_DT;
    let ticked = false;
    while (mole.acc >= 1 / TICKS_PER_SEC - 1e-9) {
      mole.acc -= 1 / TICKS_PER_SEC;
      ticked = true;
      mole.phaseTicks++;
      const pM = pathPoint(mole.s);
      const distToPlayer = Math.hypot(player.x - pM.x, player.z - pM.z);
      const playerSoft = player.y < 0.6;
      const sig = player.signal;
      const range = playerSoft ? detectRange(sig, player.mode === 'sprint', false) : 0;
      const heard = sig >= K.silentThreshold && distToPlayer <= range;

      switch (mole.phase) {
        case 'PATROL': {
          mole.moundTarget = K.mound.patrol;
          mole.moving = 1;
          if (heard) { beginTelegraph(t); }
          break;
        }
        case 'TELEGRAPH': {
          const pr = clamp(mole.phaseTicks / K.telegraphTicks, 0, 1);
          mole.moundTarget = lerp(K.mound.patrol, K.mound.telegraph, smoothstep(0, 0.8, pr));
          if (heard) { mole.silentTicks = 0; mole.targetS = player.s; } else { mole.silentTicks++; }
          if (mole.silentTicks >= K.freezeLoseTicks) { enterSearch(t); break; }
          if (mole.phaseTicks >= K.telegraphTicks) beginHunt(t);
          break;
        }
        case 'HUNT': {
          mole.moundTarget = K.mound.hunt;
          if (heard) { mole.silentTicks = 0; mole.targetS = player.s; mole.moving = Math.sign(mole.targetS - mole.s) || mole.moving; }
          else { mole.silentTicks++; }
          if (mole.silentTicks >= K.freezeLoseTicks) { enterSearch(t); break; }
          const dy = Math.abs(player.y);
          if (playerSoft && distToPlayer <= K.catchDist && dy <= K.catchY) { doStrike(t); break; }
          if (mole.phaseTicks >= K.maxHuntTicks) { enterSearch(t); break; }
          break;
        }
        case 'STRIKE': {
          mole.moundTarget = K.mound.strike;
          if (mole.phaseTicks >= K.strikeTicks) {
            const total = 240 - mole.phaseTicks;
            enterCooldown(t, K.cooldownAfterStrikeTicks, -mole.moving || 1);
          }
          break;
        }
        case 'SEARCH': {
          const c = K.searchChurnTicks;
          if (mole.phaseTicks <= c) {
            mole.moundTarget = K.mound.search;
            if (mole.phaseTicks >= 8 && mole.phaseTicks < c - 4 && heard && sig >= 0.65 && distToPlayer <= range * 0.65) {
              beginTelegraph(t);
            }
          } else {
            const pr = clamp((mole.phaseTicks - c) / (K.searchTotalTicks - c), 0, 1);
            mole.moundTarget = lerp(K.mound.search, K.mound.subsided, smoothstep(0, 1, pr));
            if (mole.phaseTicks >= K.searchTotalTicks) enterCooldown(t, K.cooldownAfterSearchTicks, mole.moving);
          }
          break;
        }
        case 'COOLDOWN': {
          mole.moundTarget = K.mound.cooldown;
          // перезарядка: полностью игнорирует шаги
          if (mole.phaseTicks >= mole.phaseDur) startPhase('PATROL', t);
          break;
        }
      }
    }

    // --- Движение крота (непрерывно, со скоростью текущей фазы) ---
    if (player.mode !== 'air' && mole.phase !== 'STRIKE' && mole.phase !== 'SEARCH') {
      let sp = 0;
      if (mole.phase === 'PATROL') sp = K.patrolSpeed;
      else if (mole.phase === 'TELEGRAPH') sp = K.creepSpeed;
      else if (mole.phase === 'HUNT') {
        sp = huntSpeed(player.signal, player.mode === 'sprint');
        mole.moving = Math.sign(player.s - mole.s) || mole.moving;
      } else if (mole.phase === 'COOLDOWN') {
        // в перезарядке отползает и постепенно затихает
        const pr = clamp(mole.phaseTicks / Math.max(1, mole.phaseDur), 0, 1);
        sp = K.cooldownSpeed * (1 - 0.72 * smoothstep(0.15, 0.85, pr));
      }
      mole.s += mole.moving * sp * SIM_DT;
      mole.speed = sp;
    } else if (mole.phase === 'SEARCH') {
      mole.speed = 0;
    } else if (mole.phase === 'STRIKE') {
      mole.speed = 0;
    }

    // Плавное изменение высоты вала
    const lerpK = mole.phase === 'STRIKE' ? 1 - Math.exp(-SIM_DT * 26) : 1 - Math.exp(-SIM_DT * 7);
    mole.moundH += (mole.moundTarget - mole.moundH) * lerpK;

    // --- Сэмпл ---
    const pm = pathPoint(mole.s);
    const ph = pathHeading(mole.s);
    const phProg = mole.phaseDur > 0 ? clamp(mole.phaseTicks / mole.phaseDur, 0, 1) : 0;
    samples[i] = {
      t,
      mole: {
        s: mole.s, x: pm.x, z: pm.z, yaw: mole.moving >= 0 ? ph : ph + Math.PI,
        sgn: Math.sign(mole.moving) || 1,
        phase: mole.phase, phaseTicks: mole.phaseTicks, phaseDur: mole.phaseDur, phaseProg: phProg,
        moundH: mole.moundH, speed: mole.speed, silentTicks: mole.silentTicks, hits: mole.hits,
      },
      player: {
        s: player.s, x: player.x, y: player.y, z: player.z, heading: player.heading,
        mode: player.mode, signal: player.signal, airT: player.airT, hitAge: player.hitAge, landAge: player.landAge,
        downT: player.downT, sneakT: player.sneakT, vy: player.vy, lat: player.lat, dir: player.dir,
      },
    };
  }

  // Производные события: восстановление, шаги и т.п. не нужны — всё считается из фаз.
  return { T, samples, events, phaseLog, tuning: K, actions };
}

// Линейная выборка сэмпла по времени (для произвольного t при рендере/скраббинге).
export function sampleAt(sim, t) {
  const f = clamp(t / SIM_DT, 0, sim.samples.length - 1.0001);
  const i = Math.floor(f), k = f - i;
  const a = sim.samples[i], b = sim.samples[Math.min(i + 1, sim.samples.length - 1)];
  const mix = (x, y) => x + (y - x) * k;
  const blendAngle = (x, y) => {
    let d = y - x; while (d > Math.PI) d -= Math.PI * 2; while (d < -Math.PI) d += Math.PI * 2;
    return x + d * k;
  };
  return {
    t,
    mole: {
      ...b.mole,
      s: mix(a.mole.s, b.mole.s), x: mix(a.mole.x, b.mole.x), z: mix(a.mole.z, b.mole.z),
      yaw: blendAngle(a.mole.yaw, b.mole.yaw),
      moundH: mix(a.mole.moundH, b.mole.moundH), speed: mix(a.mole.speed, b.mole.speed),
      phase: (k < 0.5 ? a : b).mole.phase === b.mole.phase ? b.mole.phase : a.mole.phase,
      phaseTicks: b.mole.phaseTicks, phaseDur: b.mole.phaseDur, phaseProg: b.mole.phaseProg,
      sgn: b.mole.sgn, silentTicks: b.mole.silentTicks, hits: b.mole.hits,
    },
    player: {
      ...b.player,
      s: mix(a.player.s, b.player.s), x: mix(a.player.x, b.player.x), y: mix(a.player.y, b.player.y), z: mix(a.player.z, b.player.z),
      heading: blendAngle(a.player.heading, b.player.heading),
      mode: (a.player.mode === b.player.mode ? b.player.mode : (t * 60 % 1 < 0.5 ? a.player.mode : b.player.mode)),
      signal: mix(a.player.signal, b.player.signal), airT: mix(a.player.airT, b.player.airT),
      hitAge: mix(a.player.hitAge, b.player.hitAge), landAge: mix(a.player.landAge, b.player.landAge),
      downT: b.player.downT, sneakT: b.player.sneakT, vy: b.player.vy,
    },
  };
}
