// Детерминированный шум, PRNG и мелкие математические помощники для внеигрового макета.
export const clamp = (v, a, b) => v < a ? a : v > b ? b : v;
export const lerp = (a, b, t) => a + (b - a) * t;
export const smoothstep = (a, b, x) => { const t = clamp((x - a) / (b - a), 0, 1); return t * t * (3 - 2 * t); };
export const fract = x => x - Math.floor(x);
export const easeInOut = t => { t = clamp(t, 0, 1); return t * t * (3 - 2 * t); };
export const easeOutCubic = t => 1 - Math.pow(1 - clamp(t, 0, 1), 3);
export const easeInCubic = t => { t = clamp(t, 0, 1); return t * t * t; };
export const TAU = Math.PI * 2;

export function mulberry32(seed) {
  let a = seed >>> 0;
  return function () {
    a |= 0; a = (a + 0x6D2B79F5) | 0;
    let t = Math.imul(a ^ (a >>> 15), 1 | a);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

// Быстрый хеш 2D/3D → [0,1)
export function hash2(x, y, seed = 0) {
  let h = Math.imul(x | 0, 374761393) + Math.imul(y | 0, 668265263) + Math.imul(seed | 0, 1442695041);
  h = Math.imul(h ^ (h >>> 13), 1274126177);
  h ^= h >>> 16;
  return (h >>> 0) / 4294967296;
}
export function hash3(x, y, z, seed = 0) {
  let h = Math.imul(x | 0, 374761393) + Math.imul(y | 0, 668265263) + Math.imul(z | 0, 2147483647) + Math.imul(seed | 0, 1442695041);
  h = Math.imul(h ^ (h >>> 13), 1274126177);
  h ^= h >>> 16;
  return (h >>> 0) / 4294967296;
}

export function vnoise2(x, y, seed = 0) {
  const xi = Math.floor(x), yi = Math.floor(y);
  const xf = x - xi, yf = y - yi;
  const u = xf * xf * (3 - 2 * xf), v = yf * yf * (3 - 2 * yf);
  const a = hash2(xi, yi, seed), b = hash2(xi + 1, yi, seed);
  const c = hash2(xi, yi + 1, seed), d = hash2(xi + 1, yi + 1, seed);
  return lerp(lerp(a, b, u), lerp(c, d, u), v);
}
export function fbm2(x, y, oct = 4, gain = 0.5, seed = 0) {
  let amp = 1, sum = 0, norm = 0;
  for (let i = 0; i < oct; i++) {
    sum += amp * vnoise2(x, y, seed + i * 101);
    norm += amp; amp *= gain; x *= 2.03; y *= 2.03;
  }
  return sum / norm;
}
export function vnoise3(x, y, z, seed = 0) {
  const xi = Math.floor(x), yi = Math.floor(y), zi = Math.floor(z);
  const xf = x - xi, yf = y - yi, zf = z - zi;
  const u = xf * xf * (3 - 2 * xf), v = yf * yf * (3 - 2 * yf), w = zf * zf * (3 - 2 * zf);
  const n = (a, b, c) => hash3(xi + a, yi + b, zi + c, seed);
  const x00 = lerp(n(0, 0, 0), n(1, 0, 0), u), x10 = lerp(n(0, 1, 0), n(1, 1, 0), u);
  const x01 = lerp(n(0, 0, 1), n(1, 0, 1), u), x11 = lerp(n(0, 1, 1), n(1, 1, 1), u);
  return lerp(lerp(x00, x10, v), lerp(x01, x11, v), w);
}
export function fbm3(x, y, z, oct = 3, gain = 0.5, seed = 0) {
  let amp = 1, sum = 0, norm = 0;
  for (let i = 0; i < oct; i++) {
    sum += amp * vnoise3(x, y, z, seed + i * 131);
    norm += amp; amp *= gain; x *= 2.03; y *= 2.03; z *= 2.03;
  }
  return sum / norm;
}

// Тайловый FBM-массив size×size (для бесшовных процедурных текстур).
export function tileFbm(size, basePeriod, octaves, gain, seed) {
  const out = new Float32Array(size * size);
  let amp = 1, norm = 0;
  for (let o = 0; o < octaves; o++) {
    const P = Math.round(basePeriod * Math.pow(2, o));
    const grid = new Float32Array(P * P);
    for (let i = 0; i < P * P; i++) grid[i] = hash2(i % P, (i / P) | 0, seed + o * 977);
    for (let y = 0; y < size; y++) {
      const fy = y / size * P, yi = Math.floor(fy), ty = fy - yi, sy = ty * ty * (3 - 2 * ty);
      const y0 = yi % P, y1 = (yi + 1) % P;
      for (let x = 0; x < size; x++) {
        const fx = x / size * P, xi = Math.floor(fx), tx = fx - xi, sx = tx * tx * (3 - 2 * tx);
        const x0 = xi % P, x1 = (xi + 1) % P;
        const a = grid[y0 * P + x0], b = grid[y0 * P + x1], c = grid[y1 * P + x0], d = grid[y1 * P + x1];
        out[y * size + x] += amp * lerp(lerp(a, b, sx), lerp(c, d, sx), sy);
      }
    }
    norm += amp; amp *= gain;
  }
  for (let i = 0; i < out.length; i++) out[i] /= norm;
  return out;
}

export function mixColor(c1, c2, t) {
  return [lerp(c1[0], c2[0], t), lerp(c1[1], c2[1], t), lerp(c1[2], c2[2], t)];
}
export function clamp01(v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
