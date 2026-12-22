// Процедурные текстуры (canvas) — генерируются один раз при загрузке.
import * as THREE from '../vendor/three.module.js';
import { tileFbm, fbm2, fbm3, clamp, lerp, smoothstep, mulberry32, hash2, TAU } from './util.js';

function makeCanvas(w, h = w) {
  const c = document.createElement('canvas'); c.width = w; c.height = h;
  return c;
}
function canvasTex(canvas, { srgb = true, repeat = true, aniso = 4 } = {}) {
  const t = new THREE.CanvasTexture(canvas);
  if (srgb) t.colorSpace = THREE.SRGBColorSpace;
  if (repeat) { t.wrapS = t.wrapT = THREE.RepeatWrapping; }
  t.anisotropy = aniso;
  t.needsUpdate = true;
  return t;
}

// Тёмный влажный суглинок: комья, крошка, мелкие камешки, корешки.
export function makeSoilTextures(aniso = 4) {
  const S = 512;
  const c = makeCanvas(S), ctx = c.getContext('2d');
  const img = ctx.createImageData(S, S);
  const n1 = tileFbm(S, 5, 4, 0.55, 11);
  const n2 = tileFbm(S, 22, 3, 0.55, 23);
  const n3 = tileFbm(S, 84, 2, 0.5, 37);
  const b = makeCanvas(S), bctx = b.getContext('2d');
  const bimg = bctx.createImageData(S, S);
  const dark = [49, 37, 27], mid = [92, 72, 52], light = [134, 108, 80];
  for (let i = 0; i < S * S; i++) {
    const x = i % S, y = (i / S) | 0;
    const v = n1[i] * 0.52 + n2[i] * 0.34 + n3[i] * 0.14;
    const t = clamp((v - 0.28) * 1.7, 0, 1);
    let col = t < 0.55 ? [lerp(dark[0], mid[0], t / 0.55), lerp(dark[1], mid[1], t / 0.55), lerp(dark[2], mid[2], t / 0.55)]
      : [lerp(mid[0], light[0], (t - 0.55) / 0.45), lerp(mid[1], light[1], (t - 0.55) / 0.45), lerp(mid[2], light[2], (t - 0.55) / 0.45)];
    // редкие светлые крупинки и тёмные поры
    const f = n3[i];
    if (f > 0.72) { const k = (f - 0.72) / 0.28 * 0.5; col = [col[0] + (188 - col[0]) * k, col[1] + (160 - col[1]) * k, col[2] + (126 - col[2]) * k]; }
    if (f < 0.24) { const k = (0.24 - f) / 0.24 * 0.45; col = [col[0] * (1 - k), col[1] * (1 - k), col[2] * (1 - k)]; }
    const o = i * 4;
    img.data[o] = clamp(col[0], 0, 255); img.data[o + 1] = clamp(col[1], 0, 255); img.data[o + 2] = clamp(col[2], 0, 255); img.data[o + 3] = 255;
    const bv = clamp(0.5 + (n2[i] - 0.5) * 0.9 + (n3[i] - 0.5) * 0.8 + (n1[i] - 0.5) * 0.25, 0, 1) * 255;
    bimg.data[o] = bimg.data[o + 1] = bimg.data[o + 2] = bv; bimg.data[o + 3] = 255;
  }
  ctx.putImageData(img, 0, 0);
  bctx.putImageData(bimg, 0, 0);
  const rnd = mulberry32(4242);
  // комочки и крупинки
  for (let i = 0; i < 520; i++) {
    const x = rnd() * S, y = rnd() * S, r = 0.6 + rnd() * rnd() * 2.6;
    const shade = rnd();
    const rr = 60 + shade * 110, gg = 48 + shade * 92, bb = 34 + shade * 72;
    for (const ox of [-S, 0, S]) for (const oy of [-S, 0, S]) {
      if (x + ox < -4 || x + ox > S + 4 || y + oy < -4 || y + oy > S + 4) continue;
      const gr = ctx.createRadialGradient(x + ox - r * 0.3, y + oy - r * 0.35, 0, x + ox, y + oy, r);
      gr.addColorStop(0, `rgba(${rr + 45},${gg + 38},${bb + 30},0.85)`);
      gr.addColorStop(0.65, `rgba(${rr},${gg},${bb},0.6)`);
      gr.addColorStop(1, 'rgba(30,22,16,0)');
      ctx.fillStyle = gr; ctx.beginPath(); ctx.arc(x + ox, y + oy, r, 0, TAU); ctx.fill();
    }
  }
  // тонкие корешки и соломинки
  for (let i = 0; i < 46; i++) {
    const x = rnd() * S, y = rnd() * S, len = 10 + rnd() * 34, a = rnd() * TAU;
    ctx.strokeStyle = rnd() < 0.45 ? 'rgba(142,116,80,0.36)' : 'rgba(24,17,12,0.5)';
    ctx.lineWidth = 0.7 + rnd() * 0.9;
    for (const ox of [-S, 0, S]) for (const oy of [-S, 0, S]) {
      ctx.beginPath(); ctx.moveTo(x + ox, y + oy);
      ctx.quadraticCurveTo(x + ox + Math.cos(a) * len * 0.5 + (rnd() - 0.5) * 6, y + oy + Math.sin(a) * len * 0.5 + (rnd() - 0.5) * 6,
        x + ox + Math.cos(a) * len, y + oy + Math.sin(a) * len);
      ctx.stroke();
    }
  }
  return {
    map: canvasTex(c, { aniso }),
    bump: canvasTex(b, { srgb: false, aniso }),
  };
}

// Земля поля: мшисто-сухая трава, проплешины влажной почвы, стерня.
export function makeGroundTextures(aniso = 4) {
  const S = 1024;
  const c = makeCanvas(S), ctx = c.getContext('2d');
  const img = ctx.createImageData(S, S);
  const n1 = tileFbm(S, 3, 5, 0.55, 101);
  const n2 = tileFbm(S, 11, 4, 0.52, 211);
  const n3 = tileFbm(S, 46, 3, 0.5, 307);
  const n4 = tileFbm(S, 150, 2, 0.5, 401);
  const b = makeCanvas(S), bctx = b.getContext('2d');
  const bimg = bctx.createImageData(S, S);
  for (let i = 0; i < S * S; i++) {
    const v = n1[i] * 0.46 + n2[i] * 0.3 + n3[i] * 0.16 + n4[i] * 0.08;
    // земля проступает пятнами
    const bare = smoothstep(0.50, 0.64, v + (n2[i] - 0.5) * 0.28);
    const dry = smoothstep(0.38, 0.68, n2[i] * 0.6 + n3[i] * 0.4);
    const gMoss = [58, 63, 42], gDry = [103, 95, 63], mud = [54, 43, 32], mudWet = [38, 30, 24];
    const g = [lerp(gMoss[0], gDry[0], dry), lerp(gMoss[1], gDry[1], dry), lerp(gMoss[2], gDry[2], dry)];
    const m = [lerp(mud[0], mudWet[0], smoothstep(0.52, 0.7, n1[i])), lerp(mud[1], mudWet[1], smoothstep(0.52, 0.7, n1[i])), lerp(mud[2], mudWet[2], smoothstep(0.52, 0.7, n1[i]))];
    let col = [lerp(g[0], m[0], bare), lerp(g[1], m[1], bare), lerp(g[2], m[2], bare)];
    const f = n4[i];
    if (f > 0.7) { const k = (f - 0.7) / 0.3 * 0.35; col = [col[0] + (150 - col[0]) * k, col[1] + (138 - col[1]) * k, col[2] + (104 - col[2]) * k]; }
    if (f < 0.28) { const k = 0.28 * (1 - f / 0.28) * 0.5; col = [col[0] * (1 - k), col[1] * (1 - k), col[2] * (1 - k)]; }
    const o = i * 4;
    img.data[o] = clamp(col[0], 0, 255); img.data[o + 1] = clamp(col[1], 0, 255); img.data[o + 2] = clamp(col[2], 0, 255); img.data[o + 3] = 255;
    const bv = clamp(0.5 + (n3[i] - 0.5) * 0.9 + (n4[i] - 0.5) * 0.9 + (n2[i] - 0.5) * 0.3, 0, 1) * 255;
    bimg.data[o] = bimg.data[o + 1] = bimg.data[o + 2] = bv; bimg.data[o + 3] = 255;
  }
  ctx.putImageData(img, 0, 0); bctx.putImageData(bimg, 0, 0);
  const rnd = mulberry32(909);
  // сухие травинки-стерня (мелкие штрихи)
  for (let i = 0; i < 5200; i++) {
    const x = rnd() * S, y = rnd() * S, len = 2 + rnd() * 7, a = (rnd() - 0.5) * 2.4 + Math.PI * 0.5;
    const pick = rnd();
    ctx.strokeStyle = pick < 0.4 ? 'rgba(132,122,84,0.34)' : pick < 0.75 ? 'rgba(74,80,50,0.36)' : 'rgba(44,34,24,0.34)';
    ctx.lineWidth = 0.8 + rnd() * 0.9;
    for (const ox of [-S, 0, S]) for (const oy of [-S, 0, S]) {
      const px = x + ox, py = y + oy;
      if (px < -12 || px > S + 12 || py < -12 || py > S + 12) continue;
      ctx.beginPath(); ctx.moveTo(px, py); ctx.lineTo(px + Math.cos(a) * len, py + Math.sin(a) * len); ctx.stroke();
    }
  }
  // камешки
  for (let i = 0; i < 240; i++) {
    const x = rnd() * S, y = rnd() * S, r = 0.8 + rnd() * 2.2, s = 0.55 + rnd() * 0.35;
    ctx.fillStyle = `rgba(${Math.round(150 * s)},${Math.round(142 * s)},${Math.round(126 * s)},0.75)`;
    ctx.beginPath(); ctx.ellipse(x, y, r * 1.25, r * 0.8, rnd() * 3, 0, TAU); ctx.fill();
  }
  return { map: canvasTex(c, { aniso }), bump: canvasTex(b, { srgb: false, aniso }) };
}

// Мягкая клочковатая пыль для спрайтов.
export function makeDustTexture() {
  const S = 192, c = makeCanvas(S), ctx = c.getContext('2d');
  const img = ctx.createImageData(S, S);
  const lobes = [[0.5, 0.52, 0.42, 1.0], [0.36, 0.44, 0.28, 0.85], [0.64, 0.46, 0.27, 0.8], [0.5, 0.66, 0.26, 0.7], [0.42, 0.34, 0.24, 0.7]];
  for (let y = 0; y < S; y++) for (let x = 0; x < S; x++) {
    const u = x / S, v = y / S;
    let a = 0;
    for (const [cx, cy, r, w] of lobes) {
      const d = Math.hypot(u - cx, v - cy) / r;
      if (d < 1) a = Math.max(a, w * Math.pow(1 - d * d, 1.6));
    }
    const n = fbm2(u * 7 + 3.1, v * 7 + 1.7, 3, 0.55, 77);
    a *= 0.55 + 0.6 * n;
    a = clamp(a * 1.15, 0, 1);
    const o = (y * S + x) * 4;
    img.data[o] = img.data[o + 1] = img.data[o + 2] = 255; img.data[o + 3] = Math.round(a * 255);
  }
  ctx.putImageData(img, 0, 0);
  const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.NoColorSpace; t.needsUpdate = true;
  return t;
}

// Пасмурное небо: холодный градиент с рваными облачными полосами.
export function makeSkyTexture() {
  const W = 1024, H = 512, c = makeCanvas(W, H), ctx = c.getContext('2d');
  const img = ctx.createImageData(W, H);
  const top = [112, 126, 136], mid = [152, 163, 168], hor = [199, 202, 196];
  for (let y = 0; y < H; y++) {
    const v = y / (H - 1);
    let base = v < 0.55 ? [lerp(top[0], mid[0], v / 0.55), lerp(top[1], mid[1], v / 0.55), lerp(top[2], mid[2], v / 0.55)]
      : [lerp(mid[0], hor[0], (v - 0.55) / 0.45), lerp(mid[1], hor[1], (v - 0.55) / 0.45), lerp(mid[2], hor[2], (v - 0.55) / 0.45)];
    for (let x = 0; x < W; x++) {
      const u = x / W;
      // облачность сильнее к зениту, у горизонта — светлая дымка
      const n = fbm2(u * 5.5 + 1.3, v * 9.0 + 0.4, 4, 0.55, 555);
      const n2c = fbm2(u * 13.0, v * 18.0, 3, 0.5, 933);
      const m = smoothstep(0.42, 0.68, n) * (1 - smoothstep(0.45, 0.95, v));
      const k = (m * 0.5 - 0.16) * (0.75 + n2c * 0.4);
      const col = [base[0] * (1 + k * 0.42), base[1] * (1 + k * 0.4), base[2] * (1 + k * 0.36)];
      const o = (y * W + x) * 4;
      img.data[o] = clamp(col[0], 0, 255); img.data[o + 1] = clamp(col[1], 0, 255); img.data[o + 2] = clamp(col[2], 0, 255); img.data[o + 3] = 255;
    }
  }
  ctx.putImageData(img, 0, 0);
  const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace; t.needsUpdate = true;
  return t;
}

// Дёрн/мох для верхних пластов и травяных островков на валу.
export function makeSodTexture(aniso = 4) {
  const S = 256, c = makeCanvas(S), ctx = c.getContext('2d');
  const img = ctx.createImageData(S, S);
  const n1 = tileFbm(S, 5, 3, 0.55, 61), n2 = tileFbm(S, 26, 3, 0.55, 67);
  const a = [52, 54, 34], b = [88, 82, 50], d = [52, 40, 28];
  for (let i = 0; i < S * S; i++) {
    const v = n1[i] * 0.55 + n2[i] * 0.45;
    const soil = smoothstep(0.58, 0.74, v);
    const dry = smoothstep(0.35, 0.7, n2[i]);
    let col = [lerp(a[0], b[0], dry), lerp(a[1], b[1], dry), lerp(a[2], b[2], dry)];
    col = [lerp(col[0], d[0], soil), lerp(col[1], d[1], soil), lerp(col[2], d[2], soil)];
    const f = n2[i];
    if (f > 0.72) { const k = (f - 0.72) * 1.8; col = [col[0] + 38 * k, col[1] + 34 * k, col[2] + 18 * k]; }
    const o = i * 4;
    img.data[o] = clamp(col[0], 0, 255); img.data[o + 1] = clamp(col[1], 0, 255); img.data[o + 2] = clamp(col[2], 0, 255); img.data[o + 3] = 255;
  }
  ctx.putImageData(img, 0, 0);
  const rnd = mulberry32(77);
  for (let i = 0; i < 420; i++) {
    const x = rnd() * S, y = rnd() * S, len = 3 + rnd() * 7, ang = -Math.PI / 2 + (rnd() - 0.5) * 1.2;
    ctx.strokeStyle = rnd() < 0.5 ? 'rgba(116,106,64,0.5)' : 'rgba(42,46,28,0.55)';
    ctx.lineWidth = 0.9 + rnd() * 0.8;
    ctx.beginPath(); ctx.moveTo(x, y); ctx.lineTo(x + Math.cos(ang) * len, y + Math.sin(ang) * len); ctx.stroke();
  }
  return canvasTex(c, { aniso });
}
