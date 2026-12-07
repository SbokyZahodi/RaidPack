"""Procedural WebGL2 PBR renderer for TaCZ extended magazine slot icons.

Uses headless Microsoft Edge via Playwright to render supersampled 1024x1024
3D PBR hardware icons with genuine transparent RGBA backgrounds, then
downsamples to 512x512 authored source PNGs in ./sources/.
"""

from __future__ import annotations

import base64
from io import BytesIO
from pathlib import Path
import tempfile

from PIL import Image
from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parent
SOURCES_DIR = ROOT / "sources"

ITEMS = [
    "extended_mag_1",
    "extended_mag_2",
    "extended_mag_3",
    "light_extended_mag_1",
    "light_extended_mag_2",
    "light_extended_mag_3",
    "shotgun_extended_mag_1",
    "shotgun_extended_mag_2",
    "shotgun_extended_mag_3",
    "sniper_extended_mag_1",
    "sniper_extended_mag_2",
    "sniper_extended_mag_3",
]

HTML_PAGE = r"""<!DOCTYPE html>
<html>
<head><meta charset="utf-8"></head>
<body style="margin:0;background:transparent;">
<canvas id="c" width="1024" height="1024"></canvas>
<script>
function mulberry32(a) {
  return function() {
    let t = a += 0x6D2B79F5;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

const v3 = {
  sub: (a, b) => [a[0]-b[0], a[1]-b[1], a[2]-b[2]],
  add: (a, b) => [a[0]+b[0], a[1]+b[1], a[2]+b[2]],
  scale: (a, s) => [a[0]*s, a[1]*s, a[2]*s],
  cross: (a, b) => [a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0]],
  dot: (a, b) => a[0]*b[0]+a[1]*b[1]+a[2]*b[2],
  norm: (a) => {
    const l = Math.hypot(a[0], a[1], a[2]) || 1;
    return [a[0]/l, a[1]/l, a[2]/l];
  }
};

function mat4Mul(a, b) {
  const out = new Float32Array(16);
  for (let c = 0; c < 4; c++) {
    for (let r = 0; r < 4; r++) {
      out[c*4+r] = a[0*4+r]*b[c*4+0] + a[1*4+r]*b[c*4+1] + a[2*4+r]*b[c*4+2] + a[3*4+r]*b[c*4+3];
    }
  }
  return out;
}
function mat4RotX(t) {
  const c = Math.cos(t), s = Math.sin(t);
  return new Float32Array([1,0,0,0, 0,c,s,0, 0,-s,c,0, 0,0,0,1]);
}
function mat4RotY(t) {
  const c = Math.cos(t), s = Math.sin(t);
  return new Float32Array([c,0,-s,0, 0,1,0,0, s,0,c,0, 0,0,0,1]);
}
function mat4RotZ(t) {
  const c = Math.cos(t), s = Math.sin(t);
  return new Float32Array([c,s,0,0, -s,c,0,0, 0,0,1,0, 0,0,0,1]);
}
function mat4Trans(x, y, z) {
  return new Float32Array([1,0,0,0, 0,1,0,0, 0,0,1,0, x,y,z,1]);
}
function mat4Persp(fovDeg, aspect, near, far) {
  const f = 1 / Math.tan((fovDeg * Math.PI / 180) / 2);
  const nf = 1 / (near - far);
  return new Float32Array([
    f/aspect, 0, 0, 0,
    0, f, 0, 0,
    0, 0, (far+near)*nf, -1,
    0, 0, 2*far*near*nf, 0
  ]);
}
function transformPoint(m, p) {
  const x=p[0], y=p[1], z=p[2];
  const w = m[3]*x + m[7]*y + m[11]*z + m[15] || 1;
  return [
    (m[0]*x + m[4]*y + m[8]*z + m[12]) / w,
    (m[1]*x + m[5]*y + m[9]*z + m[13]) / w,
    (m[2]*x + m[6]*y + m[10]*z + m[14]) / w
  ];
}

// Interleaved vertex format:
// pos(3), normal(3), uv(2), color(3), mat(3: metal, rough, ao), wear(1), useTex(1)
class MeshBuilder {
  constructor() {
    this.verts = [];
    this.points = [];
  }
  pushTri(p0, p1, p2, n0, n1, n2, uv0, uv1, uv2, col, metal, rough, ao0, ao1, ao2, wear0, wear1, wear2, useTex=0, xform=null) {
    if (xform) {
      p0 = transformPoint(xform, p0);
      p1 = transformPoint(xform, p1);
      p2 = transformPoint(xform, p2);
      const xfN = (n) => v3.norm([
        xform[0]*n[0]+xform[4]*n[1]+xform[8]*n[2],
        xform[1]*n[0]+xform[5]*n[1]+xform[9]*n[2],
        xform[2]*n[0]+xform[6]*n[1]+xform[10]*n[2]
      ]);
      n0 = xfN(n0); n1 = xfN(n1); n2 = xfN(n2);
    }
    this.points.push(p0, p1, p2);
    const pushV = (p, n, uv, ao, w) => {
      this.verts.push(
        p[0], p[1], p[2],
        n[0], n[1], n[2],
        uv[0], uv[1],
        col[0], col[1], col[2],
        metal, rough, ao,
        w, useTex
      );
    };
    pushV(p0, n0, uv0, ao0, wear0);
    pushV(p1, n1, uv1, ao1, wear1);
    pushV(p2, n2, uv2, ao2, wear2);
  }

  addBevelBox(cx, cy, cz, sx, sy, sz, b, col, metal, rough, ao=1, wearBase=0.16, useTexFront=0, xform=null) {
    const hx = sx/2, hy = sy/2, hz = sz/2;
    const r = Math.min(b, hx*0.35, hy*0.35, hz*0.35);
    const ix = hx - r, iy = hy - r, iz = hz - r;
    const xsteps = [-hx, -ix, ix, hx];
    const ysteps = [-hy, -iy, iy, hy];
    const zsteps = [-hz, -iz, iz, hz];
    const samp = (i, j, k) => {
      const px = xsteps[i], py = ysteps[j], pz = zsteps[k];
      const cx0 = Math.max(-ix, Math.min(ix, px));
      const cy0 = Math.max(-iy, Math.min(iy, py));
      const cz0 = Math.max(-iz, Math.min(iz, pz));
      let dx = px - cx0, dy = py - cy0, dz = pz - cz0;
      const dl = Math.hypot(dx, dy, dz);
      if (dl > 1e-5) {
        const nx = dx/dl, ny = dy/dl, nz = dz/dl;
        return { p: [cx + cx0 + nx*r, cy + cy0 + ny*r, cz + cz0 + nz*r], n: [nx, ny, nz] };
      }
      return { p: [cx+px, cy+py, cz+pz], n: [0,0,1] };
    };
    const emitFace = (axis, sign) => {
      const fn = axis===0 ? [sign,0,0] : axis===1 ? [0,sign,0] : [0,0,sign];
      for (let u = 0; u < 3; u++) {
        for (let v = 0; v < 3; v++) {
          const grid = (uu, vv) => {
            if (axis === 0) return samp(sign>0?3:0, uu, vv);
            if (axis === 1) return samp(uu, sign>0?3:0, vv);
            return samp(uu, vv, sign>0?3:0);
          };
          const a = grid(u, v), b1 = grid(u+1, v), c = grid(u+1, v+1), d = grid(u, v+1);
          const isEdge = (u !== 1 || v !== 1);
          const w = isEdge ? wearBase : 0.03;
          const na = isEdge ? a.n : fn, nb = isEdge ? b1.n : fn, nc = isEdge ? c.n : fn, nd = isEdge ? d.n : fn;
          const useT = (useTexFront && axis === 2 && sign > 0 && !isEdge) ? 1.0 : 0.0;
          const uva = useT ? [u===1?0:1, 1-(v===1?0:1)] : [u/3, v/3];
          const uvb = useT ? [(u+1)===2?1:0, 1-(v===1?0:1)] : [(u+1)/3, v/3];
          const uvc = useT ? [(u+1)===2?1:0, 1-((v+1)===2?1:0)] : [(u+1)/3, (v+1)/3];
          const uvd = useT ? [u===1?0:1, 1-((v+1)===2?1:0)] : [u/3, (v+1)/3];
          const e1 = v3.sub(b1.p, a.p), e2 = v3.sub(c.p, a.p);
          if (v3.dot(v3.cross(e1, e2), fn) >= 0) {
            this.pushTri(a.p, b1.p, c.p, na, nb, nc, uva, uvb, uvc, col, metal, rough, ao, ao, ao, w, w, w, useT, xform);
            this.pushTri(a.p, c.p, d.p, na, nc, nd, uva, uvc, uvd, col, metal, rough, ao, ao, ao, w, w, w, useT, xform);
          } else {
            this.pushTri(a.p, c.p, b1.p, na, nc, nb, uva, uvc, uvb, col, metal, rough, ao, ao, ao, w, w, w, useT, xform);
            this.pushTri(a.p, d.p, c.p, na, nd, nc, uva, uvd, uvc, col, metal, rough, ao, ao, ao, w, w, w, useT, xform);
          }
        }
      }
    };
    emitFace(0, 1); emitFace(0, -1);
    emitFace(1, 1); emitFace(1, -1);
    emitFace(2, 1); emitFace(2, -1);
  }

  // Lofted magazine body: slices = [{ cx, cy, w, t, v, ao }]
  addLoftedMag(slices, col, metal, rough, bevel=0.03, useTexSide=1, xform=null) {
    const ringPts = 12;
    const makeRing = (s, nextS, prevS) => {
      const hw = s.w / 2, ht = s.t / 2;
      const b = Math.min(bevel, hw*0.35, ht*0.35);
      const pts = [];
      const corners = [
        [hw-b, ht-b, 0],
        [-hw+b, ht-b, Math.PI/2],
        [-hw+b, -ht+b, Math.PI],
        [hw-b, -ht+b, 3*Math.PI/2]
      ];
      const p0 = prevS ? [prevS.cx, prevS.cy] : [s.cx, s.cy];
      const p1 = nextS ? [nextS.cx, nextS.cy] : [s.cx, s.cy];
      let tx = p1[0]-p0[0], ty = p1[1]-p0[1];
      const tl = Math.hypot(tx, ty) || 1;
      tx /= tl; ty /= tl;
      const nx = ty, ny = -tx;
      for (let c = 0; c < 4; c++) {
        for (let k = 0; k < 3; k++) {
          const ang = corners[c][2] + (k/2)*(Math.PI/2);
          const lx = corners[c][0] + Math.cos(ang)*b;
          const lz = corners[c][1] + Math.sin(ang)*b;
          const px = s.cx + nx * lx;
          const py = s.cy + ny * lx;
          const pz = lz;
          const nrm = v3.norm([nx * Math.cos(ang), ny * Math.cos(ang), Math.sin(ang)]);
          const u = 0.5 + lx / Math.max(0.01, s.w);
          const v = 1.0 - s.v;
          pts.push({ p: [px, py, pz], n: nrm, u, v, lz, wear: (k===1?0.30:0.05), ao: s.ao ?? 1.0 });
        }
      }
      return pts;
    };
    const rings = slices.map((s, i) => makeRing(s, slices[i+1], slices[i-1]));
    for (let i = 0; i < rings.length - 1; i++) {
      const r0 = rings[i], r1 = rings[i+1];
      for (let j = 0; j < ringPts; j++) {
        const jn = (j + 1) % ringPts;
        const a = r0[j], b = r0[jn], c = r1[jn], d = r1[j];
        // j === 2 is strictly the flat +Z front panel!
        const isFrontFlat = (j === 2);
        const tex = (useTexSide && isFrontFlat) ? 1.0 : 0.0;
        let nA = a.n, nB = b.n, nC = c.n, nD = d.n;
        if (isFrontFlat) {
          let fn = v3.norm(v3.cross(v3.sub(d.p, a.p), v3.sub(b.p, a.p)));
          if (fn[2] < 0) fn = v3.scale(fn, -1);
          nA = fn; nB = fn; nC = fn; nD = fn;
        }
        this.pushTri(a.p, b.p, c.p, nA, nB, nC, [a.u,a.v], [b.u,b.v], [c.u,c.v], col, metal, rough, a.ao, b.ao, c.ao, a.wear, b.wear, c.wear, tex, xform);
        this.pushTri(a.p, c.p, d.p, nA, nC, nD, [a.u,a.v], [c.u,c.v], [d.u,d.v], col, metal, rough, a.ao, c.ao, d.ao, a.wear, c.wear, d.wear, tex, xform);
      }
    }
    const cap = (ring, up) => {
      const center = [0,0,0];
      for (const pt of ring) { center[0]+=pt.p[0]; center[1]+=pt.p[1]; center[2]+=pt.p[2]; }
      center[0]/=ring.length; center[1]/=ring.length; center[2]/=ring.length;
      let fn = v3.norm(v3.cross(v3.sub(ring[1].p, ring[0].p), v3.sub(ring[2].p, ring[0].p)));
      if ((up && fn[1] < 0) || (!up && fn[1] > 0)) fn = v3.scale(fn, -1);
      for (let j = 0; j < ring.length; j++) {
        const jn = (j + 1) % ring.length;
        this.pushTri(center, ring[j].p, ring[jn].p, fn, fn, fn, [0.5,0.5],[0.5,0.5],[0.5,0.5], col, metal, rough, ring[j].ao, ring[j].ao, ring[jn].ao, 0.12, 0.2, 0.2, 0, xform);
      }
    };
    cap(rings[0], false);
    cap(rings[rings.length-1], true);
  }

  addLathe(profile, segs=36, axis='y', useTex=0, xform=null) {
    const ringAt = (p, prevP, nextP) => {
      const dr = (nextP ? nextP.r : p.r) - (prevP ? prevP.r : p.r);
      const dy = (nextP ? nextP.y : p.y) - (prevP ? prevP.y : p.y);
      const len = Math.hypot(dr, dy) || 1;
      const nr = dy / len, ny = -dr / len;
      const arr = [];
      for (let i = 0; i <= segs; i++) {
        const th = (i / segs) * Math.PI * 2;
        const c = Math.cos(th), s = Math.sin(th);
        let pos, nrm, u = i / segs, v = 0.5;
        if (axis === 'y') {
          pos = [p.r * c, p.y, p.r * s];
          nrm = v3.norm([nr * c, ny, nr * s]);
        } else {
          pos = [p.r * c, p.r * s, p.y];
          nrm = v3.norm([nr * c, nr * s, ny]);
          if (p.planarUV) {
            u = 0.5 + (p.r * c) / (p.uvScale || 1.6);
            v = 0.5 - (p.r * s) / (p.uvScale || 1.6);
          }
        }
        arr.push({
          p: pos, n: nrm, u, v,
          col: p.col, metal: p.metal, rough: p.rough,
          wear: p.wear ?? 0.08, ao: p.ao ?? 1.0,
          useTex: p.useTex !== undefined ? p.useTex : useTex
        });
      }
      return arr;
    };
    const rings = profile.map((p, i) => ringAt(p, profile[i-1], profile[i+1]));
    for (let i = 0; i < rings.length - 1; i++) {
      const r0 = rings[i], r1 = rings[i+1];
      for (let j = 0; j < segs; j++) {
        const a = r0[j], b = r0[j+1], c = r1[j+1], d = r1[j];
        const tex = (a.useTex > 0.5 && b.useTex > 0.5 && c.useTex > 0.5 && d.useTex > 0.5) ? 1.0 : 0.0;
        this.pushTri(a.p, b.p, c.p, a.n, b.n, c.n, [a.u,a.v],[b.u,b.v],[c.u,c.v], a.col, a.metal, a.rough, a.ao, b.ao, c.ao, a.wear, b.wear, c.wear, tex, xform);
        this.pushTri(a.p, c.p, d.p, a.n, c.n, d.n, [a.u,a.v],[c.u,c.v],[d.u,d.v], a.col, a.metal, a.rough, a.ao, c.ao, d.ao, a.wear, c.wear, d.wear, tex, xform);
      }
    }
  }
}

const GUNMETAL = [0.16, 0.175, 0.195];
const DARK_STEEL = [0.12, 0.13, 0.145];
const PARKERIZED = [0.15, 0.16, 0.155];
const POLYMER = [0.11, 0.115, 0.125];
const RUBBER = [0.09, 0.09, 0.10];
const BRASS = [0.84, 0.66, 0.25];
const COPPER = [0.80, 0.42, 0.20];
const SHELL_RED = [0.70, 0.11, 0.10];

const TIER_TAPE = {
  1: [0.27, 0.30, 0.19], // muted olive-drab
  2: [0.23, 0.47, 0.74], // muted tactical steel-blue
  3: [0.58, 0.24, 0.56], // muted tactical plum-violet
};

function addRifleCartridge(mb, xform, scale=1.0) {
  const brass = { col: BRASS, metal: 0.92, rough: 0.22 };
  const cop = { col: COPPER, metal: 0.90, rough: 0.25 };
  const prof = [
    { r: 0.001, y: -0.46*scale, ...brass, ao: 0.6 },
    { r: 0.092*scale, y: -0.46*scale, ...brass, wear: 0.28 },
    { r: 0.092*scale, y: -0.41*scale, ...brass, ao: 0.7 },
    { r: 0.076*scale, y: -0.40*scale, ...brass, ao: 0.65 },
    { r: 0.092*scale, y: -0.37*scale, ...brass },
    { r: 0.088*scale, y:  0.07*scale, ...brass },
    { r: 0.064*scale, y:  0.15*scale, ...brass, wear: 0.22 },
    { r: 0.062*scale, y:  0.26*scale, ...brass },
    { r: 0.062*scale, y:  0.265*scale, ...cop },
    { r: 0.052*scale, y:  0.39*scale, ...cop },
    { r: 0.026*scale, y:  0.52*scale, ...cop },
    { r: 0.004*scale, y:  0.59*scale, ...cop, wear: 0.3 },
  ];
  mb.addLathe(prof, 28, 'y', 0, mat4Mul(xform, mat4RotZ(-Math.PI/2)));
}

function addPistolCartridge(mb, xform, scale=1.0) {
  const brass = { col: BRASS, metal: 0.92, rough: 0.22 };
  const cop = { col: COPPER, metal: 0.90, rough: 0.25 };
  const prof = [
    { r: 0.001, y: -0.26*scale, ...brass, ao: 0.6 },
    { r: 0.088*scale, y: -0.26*scale, ...brass, wear: 0.25 },
    { r: 0.088*scale, y: -0.22*scale, ...brass, ao: 0.7 },
    { r: 0.074*scale, y: -0.20*scale, ...brass, ao: 0.65 },
    { r: 0.088*scale, y: -0.18*scale, ...brass },
    { r: 0.085*scale, y:  0.09*scale, ...brass },
    { r: 0.082*scale, y:  0.095*scale, ...cop },
    { r: 0.076*scale, y:  0.17*scale, ...cop },
    { r: 0.055*scale, y:  0.24*scale, ...cop },
    { r: 0.026*scale, y:  0.29*scale, ...cop },
    { r: 0.002*scale, y:  0.30*scale, ...cop, wear: 0.25 },
  ];
  mb.addLathe(prof, 28, 'y', 0, mat4Mul(xform, mat4RotZ(-Math.PI/2)));
}

function addShotgunShell(mb, xform, scale=1.0) {
  const brass = { col: BRASS, metal: 0.90, rough: 0.24 };
  const red = { col: SHELL_RED, metal: 0.06, rough: 0.40 };
  const prof = [
    { r: 0.001, y: -0.54*scale, ...brass, ao: 0.65 },
    { r: 0.172*scale, y: -0.54*scale, ...brass, wear: 0.3 },
    { r: 0.172*scale, y: -0.49*scale, ...brass },
    { r: 0.154*scale, y: -0.48*scale, ...brass, ao: 0.7 },
    { r: 0.156*scale, y: -0.28*scale, ...brass },
    { r: 0.152*scale, y: -0.27*scale, ...red, ao: 0.75 },
    { r: 0.152*scale, y:  0.46*scale, ...red },
    { r: 0.136*scale, y:  0.51*scale, ...red, wear: 0.25 },
    { r: 0.104*scale, y:  0.53*scale, ...red, ao: 0.85 },
    { r: 0.032*scale, y:  0.49*scale, ...red, ao: 0.5 },
    { r: 0.001, y:  0.48*scale, ...red, ao: 0.4 },
  ];
  mb.addLathe(prof, 32, 'y', 0, xform);
}

// Draw crisp serifed Roman numerals I / II / III directly via geometry
function drawRomanStencil(ctx, tier, cx, cy, height, baseCol, rng, aspectX=1.0) {
  const count = tier;
  const invAx = 1.0 / Math.max(0.2, aspectX);
  const barW = height * 0.19 * invAx;
  const spacing = height * 0.35 * invAx;
  const totalW = (count - 1) * spacing + barW;
  const serifW = totalW + height * 0.28 * invAx;
  const serifH = height * 0.13;
  const topY = cy - height * 0.5;
  const botY = cy + height * 0.5 - serifH;

  const drawShape = (pad) => {
    const px = pad * invAx;
    ctx.fillRect(cx - serifW/2 - px, topY - pad, serifW + px*2, serifH + pad*2);
    ctx.fillRect(cx - serifW/2 - px, botY - pad, serifW + px*2, serifH + pad*2);
    for (let i = 0; i < count; i++) {
      const bx = cx - totalW/2 + i * spacing;
      ctx.fillRect(bx - px, topY - pad, barW + px*2, height + pad*2);
    }
  };

  ctx.fillStyle = 'rgba(10, 12, 15, 0.85)';
  drawShape(height * 0.045);

  ctx.fillStyle = '#F3ECE0';
  drawShape(0);

  for (let i = 0; i < 80; i++) {
    ctx.fillStyle = `rgba(${baseCol[0]},${baseCol[1]},${baseCol[2]},0.35)`;
    ctx.fillRect(cx + (rng()-0.5)*serifW, cy + (rng()-0.5)*height, 3, 2);
  }
}

function makeSideTexture(tier, opts={}) {
  const cw = 512, ch = 512;
  const cv = document.createElement('canvas');
  cv.width = cw; cv.height = ch;
  const ctx = cv.getContext('2d');
  const rng = mulberry32(2026 + tier * 131 + (opts.seed || 0));

  const baseCol = opts.baseRgb || [40, 44, 49];
  ctx.fillStyle = `rgb(${baseCol[0]},${baseCol[1]},${baseCol[2]})`;
  ctx.fillRect(0, 0, cw, ch);

  for (let i = 0; i < 4500; i++) {
    const x = rng() * cw, y = rng() * ch;
    const v = rng() > 0.5 ? 255 : 0;
    ctx.fillStyle = `rgba(${v},${v},${v},${0.02 + rng()*0.035})`;
    if (opts.polymer) ctx.fillRect(x, y, 2, 2);
    else ctx.fillRect(x, y, 10 + rng()*26, 1.3);
  }

  // Painted recessed vertical ribs on flanks
  if (opts.vertRibs) {
    for (const rx of opts.vertRibs) {
      const x = rx * cw, w = 22, y0 = 32, y1 = ch - 95;
      ctx.fillStyle = 'rgba(0,0,0,0.46)';
      ctx.fillRect(x - w/2 - 4, y0, w + 8, y1 - y0);
      ctx.fillStyle = `rgb(${baseCol[0]+14},${baseCol[1]+15},${baseCol[2]+16})`;
      ctx.fillRect(x - w/2, y0 + 4, w, y1 - y0 - 8);
      ctx.fillStyle = 'rgba(255,255,255,0.16)';
      ctx.fillRect(x - w/2, y0 + 4, 3, y1 - y0 - 8);
    }
  }

  // Horizontal grip ribs
  if (opts.gripRibs) {
    for (let y = Math.floor(ch * opts.gripRibs[0]); y < ch * opts.gripRibs[1]; y += 20) {
      ctx.fillStyle = 'rgba(0,0,0,0.46)';
      ctx.fillRect(14, y, cw - 28, 7);
      ctx.fillStyle = 'rgba(255,255,255,0.09)';
      ctx.fillRect(14, y+7, cw - 28, 2);
    }
  }

  // Witness window showing stacked brass cartridges
  if (opts.windowRect) {
    const [wx, wy, ww, wh] = opts.windowRect;
    const px = wx*cw, py = wy*ch, pw = ww*cw, ph = wh*ch;
    ctx.fillStyle = '#090b0d';
    ctx.fillRect(px - 5, py - 5, pw + 10, ph + 10);
    ctx.strokeStyle = 'rgba(255,255,255,0.22)';
    ctx.lineWidth = 4;
    ctx.strokeRect(px - 5, py - 5, pw + 10, ph + 10);
    const count = opts.windowRounds || 4;
    const rh = (ph - 8) / count;
    for (let i = 0; i < count; i++) {
      const ry = py + 4 + i*rh;
      const g = ctx.createLinearGradient(px, ry, px, ry + rh - 5);
      g.addColorStop(0.0, '#6c4f15');
      g.addColorStop(0.35, '#f2cc68');
      g.addColorStop(0.7, '#c7972e');
      g.addColorStop(1.0, '#553c0e');
      ctx.fillStyle = g;
      ctx.fillRect(px + 4, ry + 2, pw - 8, rh - 6);
    }
  }

  // Circular brass witness holes
  if (opts.holes) {
    for (const hy of opts.holes) {
      const hx = (opts.holeX ?? 0.72) * cw;
      const cy = hy * ch;
      ctx.beginPath(); ctx.arc(hx, cy, 14, 0, Math.PI*2);
      ctx.fillStyle = '#0a0c0e'; ctx.fill();
      ctx.beginPath(); ctx.arc(hx, cy, 10, 0, Math.PI*2);
      ctx.fillStyle = '#e5be58'; ctx.fill();
    }
  }

  // Tactical tape band
  if (opts.bandY !== undefined) {
    const [by, bh] = opts.bandY;
    const tc = TIER_TAPE[tier];
    const r = Math.round(tc[0]*255), g = Math.round(tc[1]*255), b = Math.round(tc[2]*255);
    ctx.fillStyle = `rgb(${r},${g},${b})`;
    ctx.fillRect(0, by*ch, cw, bh*ch);
    for (let i = 0; i < 550; i++) {
      ctx.fillStyle = rng() > 0.5 ? 'rgba(255,255,255,0.09)' : 'rgba(0,0,0,0.12)';
      ctx.fillRect(rng()*cw, by*ch + rng()*bh*ch, 12+rng()*26, 2);
    }
    ctx.fillStyle = 'rgba(0,0,0,0.50)';
    ctx.fillRect(0, by*ch, cw, 4);
    ctx.fillRect(0, (by+bh)*ch - 4, cw, 4);
  }

  const [sx, sy] = opts.stencilPos || [0.5, 0.34];
  const stH = opts.stencilSize || 125;
  drawRomanStencil(ctx, tier, sx*cw, sy*ch, stH, baseCol, rng, opts.stencilAspect || 1.0);
  return cv;
}

function bottomBaseXform(slices) {
  const s0 = slices[0], s1 = slices[1];
  const tx = s1.cx - s0.cx, ty = s1.cy - s0.cy;
  const ang = Math.atan2(ty, tx) - Math.PI/2;
  return mat4Mul(mat4Trans(s0.cx, s0.cy, 0), mat4RotZ(ang));
}

function buildItem(id) {
  const mb = new MeshBuilder();
  let texCanvas = null;
  let camRot = mat4Mul(mat4RotX(-0.22), mat4RotY(0.44));
  let displayRot = mat4RotZ(-0.34);

  if (id === 'extended_mag_1' || id === 'extended_mag_2' || id === 'extended_mag_3') {
    const tier = parseInt(id.slice(-1));
    if (tier === 1) {
      const slices = [];
      for (let i = 0; i <= 16; i++) {
        const v = i / 16;
        const curve = Math.pow(1 - v, 1.85) * 0.44;
        slices.push({ cx: curve, cy: -0.95 + v * 1.9, w: 0.68 - v*0.04, t: 0.28, v, ao: 0.85 + 0.15*v });
      }
      mb.addLoftedMag(slices, GUNMETAL, 0.78, 0.38, 0.035, 1);
      mb.addBevelBox(0, -0.02, 0, 0.76, 0.12, 0.34, 0.025, DARK_STEEL, 0.85, 0.32, 0.9, 0.35, 0, bottomBaseXform(slices));
      mb.addBevelBox(0.0, 0.94, 0.11, 0.62, 0.09, 0.05, 0.012, DARK_STEEL, 0.85, 0.32, 0.85, 0.3);
      mb.addBevelBox(0.0, 0.94, -0.11, 0.62, 0.09, 0.05, 0.012, DARK_STEEL, 0.85, 0.32, 0.85, 0.3);
      addRifleCartridge(mb, mat4Mul(mat4Trans(0.03, 1.03, 0), mat4RotZ(0.06)), 0.76);
      texCanvas = makeSideTexture(1, {
        baseRgb:[44,48,54], vertRibs:[0.18, 0.82], bandY:[0.76, 0.12], stencilPos:[0.50, 0.34], stencilSize:155
      });
    } else if (tier === 2) {
      const slices = [];
      for (let i = 0; i <= 18; i++) {
        const v = i / 18;
        const curve = Math.pow(1 - v, 1.8) * 0.58;
        slices.push({ cx: curve, cy: -1.16 + v * 2.32, w: 0.72 - v*0.03, t: 0.30, v, ao: 0.86 + 0.14*v });
      }
      mb.addLoftedMag(slices, POLYMER, 0.12, 0.56, 0.035, 1);
      const bx = bottomBaseXform(slices);
      mb.addBevelBox(0, -0.02, 0, 0.84, 0.16, 0.36, 0.03, RUBBER, 0.08, 0.64, 0.85, 0.22, 0, bx);
      mb.addBevelBox(0, -0.16, 0, 0.42, 0.15, 0.24, 0.04, RUBBER, 0.08, 0.64, 0.75, 0.18, 0, bx);
      mb.addBevelBox(0.0, 1.15, 0.12, 0.64, 0.09, 0.05, 0.012, DARK_STEEL, 0.80, 0.34, 0.85, 0.28);
      mb.addBevelBox(0.0, 1.15, -0.12, 0.64, 0.09, 0.05, 0.012, DARK_STEEL, 0.80, 0.34, 0.85, 0.28);
      addRifleCartridge(mb, mat4Mul(mat4Trans(0.04, 1.24, 0), mat4RotZ(0.06)), 0.78);
      texCanvas = makeSideTexture(2, {
        baseRgb:[36,39,43], polymer:true, gripRibs:[0.52, 0.72],
        windowRect:[0.64, 0.18, 0.21, 0.44], windowRounds:4,
        bandY:[0.76, 0.12], stencilPos:[0.34, 0.32], stencilSize:140
      });
    } else {
      const slices = [];
      for (let i = 0; i <= 16; i++) {
        const v = i / 16;
        const curve = Math.pow(1 - v, 1.9) * 0.26;
        const flare = v > 0.76 ? 1.0 - (v - 0.76)/0.24 * 0.44 : 1.0;
        slices.push({
          cx: curve, cy: -1.00 + v * 2.00,
          w: 0.78 + 0.38 * flare, t: 0.30 + 0.24 * flare, v, ao: 0.84 + 0.16*v
        });
      }
      mb.addLoftedMag(slices, GUNMETAL, 0.72, 0.38, 0.038, 1);
      mb.addBevelBox(0, -0.02, 0, 1.22, 0.14, 0.60, 0.03, DARK_STEEL, 0.82, 0.32, 0.85, 0.35, 0, bottomBaseXform(slices));
      mb.addBevelBox(0.0, 0.99, 0.12, 0.66, 0.09, 0.05, 0.012, DARK_STEEL, 0.85, 0.30, 0.85, 0.3);
      mb.addBevelBox(0.0, 0.99, -0.12, 0.66, 0.09, 0.05, 0.012, DARK_STEEL, 0.85, 0.30, 0.85, 0.3);
      addRifleCartridge(mb, mat4Mul(mat4Trans(0.03, 1.09, 0), mat4RotZ(0.05)), 0.80);
      texCanvas = makeSideTexture(3, {
        baseRgb:[42,45,50], vertRibs:[0.16, 0.84], bandY:[0.76, 0.12], stencilPos:[0.50, 0.42], stencilSize:125
      });
    }
  }
  else if (id === 'light_extended_mag_1' || id === 'light_extended_mag_2' || id === 'light_extended_mag_3') {
    const tier = parseInt(id.slice(-1));
    if (tier === 1) {
      const slices = [];
      for (let i = 0; i <= 12; i++) {
        const v = i/12;
        slices.push({ cx: (1-v)*0.22, cy: -0.86 + v*1.72, w: 0.44, t: 0.24, v, ao: 0.86 + 0.14*v });
      }
      mb.addLoftedMag(slices, DARK_STEEL, 0.86, 0.30, 0.025, 1);
      mb.addBevelBox(0, -0.02, 0, 0.50, 0.13, 0.29, 0.025, POLYMER, 0.10, 0.56, 0.85, 0.18, 0, bottomBaseXform(slices));
      addPistolCartridge(mb, mat4Mul(mat4Trans(0.02, 0.93, 0), mat4RotZ(0.08)), 0.82);
      texCanvas = makeSideTexture(1, {
        baseRgb:[38,42,48], holes:[0.22, 0.38, 0.54], holeX:0.80,
        bandY:[0.75, 0.12], stencilPos:[0.42, 0.36], stencilSize:155
      });
    } else if (tier === 2) {
      const slices = [];
      for (let i = 0; i <= 14; i++) {
        const v = i/14;
        slices.push({ cx: (1-v)*0.26, cy: -1.14 + v*2.28, w: 0.44, t: 0.24, v, ao: 0.86 + 0.14*v });
      }
      mb.addLoftedMag(slices, GUNMETAL, 0.82, 0.32, 0.025, 1);
      const bx = bottomBaseXform(slices);
      mb.addBevelBox(0, 0.12, 0, 0.50, 0.40, 0.30, 0.03, POLYMER, 0.10, 0.58, 0.85, 0.20, 0, bx);
      mb.addBevelBox(0, -0.07, 0, 0.54, 0.13, 0.32, 0.03, RUBBER, 0.06, 0.65, 0.80, 0.18, 0, bx);
      addPistolCartridge(mb, mat4Mul(mat4Trans(0.02, 1.21, 0), mat4RotZ(0.08)), 0.82);
      texCanvas = makeSideTexture(2, {
        baseRgb:[42,46,52], holes:[0.18, 0.32, 0.46, 0.60], holeX:0.80,
        bandY:[0.69, 0.11], stencilPos:[0.42, 0.34], stencilSize:150
      });
    } else {
      const tc = TIER_TAPE[3];
      const drumProf = [
        { r: 0.001, y: -0.24, col: DARK_STEEL, metal: 0.78, rough: 0.36, ao: 0.7 },
        { r: 0.78,  y: -0.24, col: DARK_STEEL, metal: 0.78, rough: 0.36, ao: 0.85 },
        { r: 0.84,  y: -0.20, col: GUNMETAL,   metal: 0.82, rough: 0.32, wear: 0.32 },
        { r: 0.84,  y: -0.06, col: GUNMETAL,   metal: 0.82, rough: 0.32 },
        { r: 0.84,  y: -0.05, col: tc,         metal: 0.12, rough: 0.58 },
        { r: 0.84,  y:  0.07, col: tc,         metal: 0.12, rough: 0.58 },
        { r: 0.84,  y:  0.08, col: GUNMETAL,   metal: 0.82, rough: 0.32 },
        { r: 0.84,  y:  0.20, col: GUNMETAL,   metal: 0.82, rough: 0.32, wear: 0.32 },
        { r: 0.76,  y:  0.25, col: DARK_STEEL, metal: 0.78, rough: 0.36, wear: 0.25, planarUV:true, uvScale:1.52, useTex:1 },
        { r: 0.001, y:  0.25, col: DARK_STEEL, metal: 0.78, rough: 0.36, planarUV:true, uvScale:1.52, useTex:1 },
      ];
      mb.addLathe(drumProf, 56, 'z', 0);
      const hubProf = [
        { r: 0.17, y: 0.25, col: POLYMER, metal: 0.15, rough: 0.50, ao: 0.8 },
        { r: 0.15, y: 0.32, col: DARK_STEEL, metal: 0.85, rough: 0.28, wear: 0.3 },
        { r: 0.001, y: 0.33, col: DARK_STEEL, metal: 0.85, rough: 0.28 },
      ];
      mb.addLathe(hubProf, 32, 'z', 0, mat4Trans(0, 0.26, 0));
      const towerSlices = [];
      for (let i=0; i<=6; i++) {
        const v = i/6;
        towerSlices.push({ cx: 0, cy: 0.68 + v*0.68, w: 0.40, t: 0.24, v, ao: 0.82 + 0.18*v });
      }
      mb.addLoftedMag(towerSlices, DARK_STEEL, 0.84, 0.32, 0.02, 0);
      addPistolCartridge(mb, mat4Mul(mat4Trans(0.02, 1.42, 0), mat4RotZ(0.08)), 0.80);
      texCanvas = makeSideTexture(3, {
        baseRgb:[38,42,47], bandY:[0.74, 0.09], stencilPos:[0.50, 0.56], stencilSize:112
      });
      camRot = mat4Mul(mat4RotX(-0.18), mat4RotY(0.36));
      displayRot = mat4RotZ(-0.14);
    }
  }
  else if (id === 'shotgun_extended_mag_1' || id === 'shotgun_extended_mag_2' || id === 'shotgun_extended_mag_3') {
    const tier = parseInt(id.slice(-1));
    const shellCount = tier === 1 ? 2 : tier === 2 ? 4 : 6;
    const shellPitch = tier === 3 ? 0.31 : 0.34;
    const tubeLen = tier === 1 ? 1.25 : tier === 2 ? 1.65 : 1.92;
    const tubeX = -0.32 - (shellCount - 2) * 0.06;
    const tubeProf = [
      { r: 0.001, y: -tubeLen/2, col: DARK_STEEL, metal: 0.84, rough: 0.30 },
      { r: 0.145, y: -tubeLen/2, col: DARK_STEEL, metal: 0.84, rough: 0.30, wear: 0.3 },
      { r: 0.145, y: -tubeLen/2 + 0.16, col: GUNMETAL, metal: 0.86, rough: 0.28 },
      { r: 0.165, y: -tubeLen/2 + 0.17, col: DARK_STEEL, metal: 0.82, rough: 0.36, wear: 0.28 },
      { r: 0.165, y: -tubeLen/2 + 0.32, col: DARK_STEEL, metal: 0.82, rough: 0.36, wear: 0.28 },
      { r: 0.145, y: -tubeLen/2 + 0.33, col: GUNMETAL, metal: 0.86, rough: 0.28 },
      { r: 0.145, y:  tubeLen/2 - 0.18, col: GUNMETAL, metal: 0.86, rough: 0.28 },
      { r: 0.175, y:  tubeLen/2 - 0.17, col: DARK_STEEL, metal: 0.82, rough: 0.34, wear: 0.32 },
      { r: 0.175, y:  tubeLen/2, col: DARK_STEEL, metal: 0.82, rough: 0.34, wear: 0.32 },
      { r: 0.125, y:  tubeLen/2 + 0.03, col: DARK_STEEL, metal: 0.82, rough: 0.34 },
      { r: 0.001, y:  tubeLen/2 + 0.03, col: DARK_STEEL, metal: 0.82, rough: 0.34 },
    ];
    mb.addLathe(tubeProf, 32, 'y', 0, mat4Trans(tubeX, 0.05, 0));
    mb.addBevelBox(tubeX, tubeLen/2 - 0.36, 0, 0.42, 0.18, 0.38, 0.025, DARK_STEEL, 0.82, 0.32, 0.85, 0.28);

    const carrierW = 0.24 + shellCount * shellPitch;
    const carrierCx = tubeX + carrierW/2 + 0.08;
    mb.addBevelBox(carrierCx, -0.02, -0.14, carrierW, 0.78, 0.12, 0.025, DARK_STEEL, 0.80, 0.35, 0.88, 0.22);

    for (let s = 0; s < shellCount; s++) {
      const sx = tubeX + 0.33 + s * shellPitch;
      const sy = 0.09;
      addShotgunShell(mb, mat4Trans(sx, sy, 0.02), 0.76);
      mb.addBevelBox(sx, 0.03, 0.02, 0.27, 0.14, 0.30, 0.02, POLYMER, 0.10, 0.56, 0.90, 0.15);
    }

    const plateW = Math.max(0.72, carrierW * 0.86);
    const plateH = 0.38;
    mb.addBevelBox(carrierCx + 0.04, -0.42, 0.19, plateW, plateH, 0.06, 0.015, PARKERIZED, 0.74, 0.38, 0.95, 0.20, 1);

    texCanvas = makeSideTexture(tier, {
      baseRgb:[38,42,47], bandY:[0.76, 0.19], stencilPos:[0.50, 0.41], stencilSize:245, stencilAspect: plateW / plateH
    });
    camRot = mat4Mul(mat4RotX(-0.20), mat4RotY(0.38));
    displayRot = mat4RotZ(-0.12);
  }
  else if (id === 'sniper_extended_mag_1' || id === 'sniper_extended_mag_2' || id === 'sniper_extended_mag_3') {
    const tier = parseInt(id.slice(-1));
    if (tier === 1) {
      const slices = [];
      for (let i=0; i<=10; i++) {
        const v = i/10;
        slices.push({ cx: (1-v)*0.08, cy: -0.78 + v*1.56, w: 0.92 - v*0.03, t: 0.30, v, ao: 0.86 + 0.14*v });
      }
      mb.addLoftedMag(slices, PARKERIZED, 0.82, 0.34, 0.03, 1);
      mb.addBevelBox(0, -0.02, 0, 1.00, 0.12, 0.35, 0.025, DARK_STEEL, 0.84, 0.30, 0.88, 0.32, 0, bottomBaseXform(slices));
      mb.addBevelBox(0.0, 0.77, 0.12, 0.86, 0.08, 0.05, 0.012, DARK_STEEL, 0.84, 0.30, 0.85, 0.3);
      mb.addBevelBox(0.0, 0.77, -0.12, 0.86, 0.08, 0.05, 0.012, DARK_STEEL, 0.84, 0.30, 0.85, 0.3);
      addRifleCartridge(mb, mat4Mul(mat4Trans(0.02, 0.88, 0), mat4RotZ(0.03)), 0.90);
      texCanvas = makeSideTexture(1, {
        baseRgb:[42,46,47], vertRibs:[0.18, 0.82], bandY:[0.76, 0.12], stencilPos:[0.50, 0.40], stencilSize:135
      });
    } else if (tier === 2) {
      const slices = [];
      for (let i=0; i<=12; i++) {
        const v = i/12;
        slices.push({ cx: (1-v)*0.12, cy: -1.02 + v*2.04, w: 0.94 - v*0.03, t: 0.32, v, ao: 0.86 + 0.14*v });
      }
      mb.addLoftedMag(slices, POLYMER, 0.15, 0.52, 0.03, 1);
      mb.addBevelBox(0, -0.02, 0, 1.04, 0.18, 0.38, 0.035, RUBBER, 0.06, 0.64, 0.85, 0.22, 0, bottomBaseXform(slices));
      mb.addBevelBox(0.0, 1.01, 0.13, 0.88, 0.08, 0.05, 0.012, DARK_STEEL, 0.84, 0.30, 0.85, 0.3);
      mb.addBevelBox(0.0, 1.01, -0.13, 0.88, 0.08, 0.05, 0.012, DARK_STEEL, 0.84, 0.30, 0.85, 0.3);
      addRifleCartridge(mb, mat4Mul(mat4Trans(0.03, 1.12, 0), mat4RotZ(0.03)), 0.92);
      texCanvas = makeSideTexture(2, {
        baseRgb:[36,40,44], polymer:true, gripRibs:[0.50, 0.72],
        windowRect:[0.62, 0.18, 0.21, 0.44], windowRounds:4,
        bandY:[0.76, 0.12], stencilPos:[0.34, 0.34], stencilSize:125
      });
    } else {
      const slices = [];
      for (let i=0; i<=12; i++) {
        const v = i/12;
        slices.push({ cx: (1-v)*0.10, cy: -1.04 + v*2.08, w: 1.14 - v*0.04, t: 0.44, v, ao: 0.85 + 0.15*v });
      }
      mb.addLoftedMag(slices, GUNMETAL, 0.80, 0.34, 0.035, 1);
      const bx3 = bottomBaseXform(slices);
      mb.addBevelBox(0, -0.02, 0, 1.28, 0.19, 0.54, 0.03, DARK_STEEL, 0.85, 0.30, 0.88, 0.35, 0, bx3);
      mb.addBevelBox(-0.46, -0.02, 0.26, 0.08, 0.08, 0.06, 0.015, GUNMETAL, 0.90, 0.25, 0.95, 0.40, 0, bx3);
      mb.addBevelBox( 0.46, -0.02, 0.26, 0.08, 0.08, 0.06, 0.015, GUNMETAL, 0.90, 0.25, 0.95, 0.40, 0, bx3);
      mb.addBevelBox(0.0, 1.03, 0.18, 1.06, 0.08, 0.05, 0.012, DARK_STEEL, 0.85, 0.30, 0.85, 0.3);
      mb.addBevelBox(0.0, 1.03, -0.18, 1.06, 0.08, 0.05, 0.012, DARK_STEEL, 0.85, 0.30, 0.85, 0.3);
      addRifleCartridge(mb, mat4Mul(mat4Trans(0.03, 1.15, 0.09), mat4RotZ(0.03)), 0.98);
      addRifleCartridge(mb, mat4Mul(mat4Trans(-0.04, 1.13, -0.09), mat4RotZ(0.03)), 0.98);
      texCanvas = makeSideTexture(3, {
        baseRgb:[42,45,50], vertRibs:[0.16, 0.84], bandY:[0.76, 0.12], stencilPos:[0.50, 0.42], stencilSize:135
      });
    }
    displayRot = mat4RotZ(-0.26);
  }

  return { mb, texCanvas, modelMat: mat4Mul(camRot, displayRot) };
}

const canvas = document.getElementById('c');
const gl = canvas.getContext('webgl2', { alpha: true, antialias: true, premultipliedAlpha: false, preserveDrawingBuffer: true });

const VS = `#version 300 es
precision highp float;
layout(location=0) in vec3 aPos;
layout(location=1) in vec3 aNorm;
layout(location=2) in vec2 aUv;
layout(location=3) in vec3 aCol;
layout(location=4) in vec3 aMat;
layout(location=5) in float aWear;
layout(location=6) in float aUseTex;

uniform mat4 uModelView;
uniform mat4 uProj;
uniform mat3 uNormMat;

out vec3 vPos;
out vec3 vNorm;
out vec2 vUv;
out vec3 vCol;
out vec3 vMat;
out float vWear;
out float vUseTex;

void main() {
  vec4 mv = uModelView * vec4(aPos, 1.0);
  vPos = mv.xyz;
  vNorm = normalize(uNormMat * aNorm);
  vUv = aUv;
  vCol = aCol;
  vMat = aMat;
  vWear = aWear;
  vUseTex = aUseTex;
  gl_Position = uProj * mv;
}`;

const FS = `#version 300 es
precision highp float;
in vec3 vPos;
in vec3 vNorm;
in vec2 vUv;
in vec3 vCol;
in vec3 vMat;
in float vWear;
in float vUseTex;

uniform sampler2D uTex;
out vec4 fragColor;

float hash21(vec2 p) {
  p = fract(p * vec2(123.34, 456.21));
  p += dot(p, p + 45.32);
  return fract(p.x * p.y);
}

vec3 envLight(vec3 r) {
  float up = clamp(r.y * 0.5 + 0.5, 0.0, 1.0);
  vec3 sky = mix(vec3(0.08, 0.09, 0.11), vec3(0.36, 0.39, 0.43), pow(up, 1.5));
  float softbox = smoothstep(0.66, 0.94, dot(r, normalize(vec3(-0.55, 0.72, 0.45))));
  float rimbox  = smoothstep(0.58, 0.92, dot(r, normalize(vec3(0.75, 0.35, -0.45))));
  return sky + vec3(1.10, 1.07, 1.02) * softbox + vec3(0.40, 0.45, 0.52) * rimbox;
}

void main() {
  vec3 N = normalize(vNorm);
  vec3 V = normalize(-vPos);

  vec3 baseCol = vCol;
  float metal = vMat.x;
  float rough = vMat.y;
  float ao = vMat.z;

  if (vUseTex > 0.5) {
    vec4 t = texture(uTex, clamp(vUv, 0.002, 0.998));
    baseCol = pow(t.rgb, vec3(2.2));
    float lum = dot(t.rgb, vec3(0.3, 0.59, 0.11));
    if (lum > 0.42 || abs(t.r - t.b) > 0.07) {
      if (t.r > t.b * 1.4 && t.g > t.b * 1.15 && lum > 0.32 && lum < 0.80) {
        metal = 0.90;
        rough = 0.24;
      } else {
        metal = 0.06;
        rough = 0.62;
      }
    }
  } else {
    baseCol = pow(baseCol, vec3(2.2));
  }

  float grain = hash21(floor(vPos.xy * 180.0)) * 0.035;
  baseCol = mix(baseCol, baseCol * 1.55 + vec3(0.06), vWear * 0.55 * metal);
  rough = clamp(rough + grain - vWear * 0.08, 0.16, 0.85);

  vec3 F0 = mix(vec3(0.04), baseCol, metal);
  vec3 diffuseCol = baseCol * (1.0 - metal);

  vec3 L1 = normalize(vec3(-0.55, 0.70, 0.62));
  vec3 C1 = vec3(1.85, 1.80, 1.72);
  vec3 L2 = normalize(vec3(0.75, 0.22, 0.48));
  vec3 C2 = vec3(0.75, 0.82, 0.90);
  vec3 L3 = normalize(vec3(0.15, -0.75, 0.45));
  vec3 C3 = vec3(0.30, 0.28, 0.26);

  vec3 color = vec3(0.0);
  for (int i = 0; i < 3; i++) {
    vec3 L = (i==0) ? L1 : (i==1) ? L2 : L3;
    vec3 C = (i==0) ? C1 : (i==1) ? C2 : C3;
    vec3 H = normalize(V + L);
    float NoL = max(dot(N, L), 0.0);
    float NoV = max(dot(N, V), 0.001);
    float NoH = max(dot(N, H), 0.0);
    float VoH = max(dot(V, H), 0.0);

    float a = rough * rough;
    float a2 = a * a;
    float d = NoH * NoH * (a2 - 1.0) + 1.0;
    float D = a2 / (3.14159 * d * d + 1e-5);
    float k = (rough + 1.0) * (rough + 1.0) / 8.0;
    float G = (NoV / (NoV*(1.0-k)+k)) * (NoL / (NoL*(1.0-k)+k));
    vec3 F = F0 + (1.0 - F0) * pow(1.0 - VoH, 5.0);
    vec3 spec = (D * G * F) / (4.0 * NoV * NoL + 0.001);
    vec3 diff = diffuseCol * (1.0 - F) / 3.14159;
    color += (diff + spec) * C * NoL;
  }

  vec3 R = reflect(-V, N);
  vec3 F_env = F0 + (max(vec3(1.0 - rough), F0) - F0) * pow(1.0 - max(dot(N, V), 0.0), 4.0);
  color += envLight(R) * F_env * (0.45 + 0.40 * metal) * ao;
  color += diffuseCol * vec3(0.24, 0.26, 0.29) * ao;

  float fres = pow(1.0 - max(dot(N, V), 0.0), 3.0);
  color += vec3(0.18, 0.20, 0.24) * fres * (0.35 + 0.65 * metal);

  color = color / (color + vec3(0.85));
  color = pow(clamp(color, 0.0, 1.0), vec3(1.0 / 2.2));
  fragColor = vec4(color, 1.0);
}`;

function compile(type, src) {
  const s = gl.createShader(type);
  gl.shaderSource(s, src);
  gl.compileShader(s);
  if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(s));
  return s;
}
const prog = gl.createProgram();
gl.attachShader(prog, compile(gl.VERTEX_SHADER, VS));
gl.attachShader(prog, compile(gl.FRAGMENT_SHADER, FS));
gl.linkProgram(prog);
if (!gl.getProgramParameter(prog, gl.LINK_STATUS)) throw new Error(gl.getProgramInfoLog(prog));
gl.useProgram(prog);

window.renderIcon = function(id) {
  const { mb, texCanvas, modelMat } = buildItem(id);

  let minX=1e9, maxX=-1e9, minY=1e9, maxY=-1e9, minZ=1e9, maxZ=-1e9;
  const xformedPts = [];
  for (const p of mb.points) {
    const tp = transformPoint(modelMat, p);
    xformedPts.push(tp);
    if (tp[0] < minX) minX = tp[0]; if (tp[0] > maxX) maxX = tp[0];
    if (tp[1] < minY) minY = tp[1]; if (tp[1] > maxY) maxY = tp[1];
    if (tp[2] < minZ) minZ = tp[2]; if (tp[2] > maxZ) maxZ = tp[2];
  }
  const cx = (minX+maxX)/2, cy = (minY+maxY)/2, cz = (minZ+maxZ)/2;
  const extent = Math.max(maxX - minX, maxY - minY, 0.01);
  const fov = 24;
  let dist = (extent * 0.5) / (0.84 * Math.tan((fov * Math.PI / 180) / 2)) + (maxZ - minZ) * 0.5;
  const proj = mat4Persp(fov, 1.0, 0.5, 50.0);

  let offX = 0, offY = 0;
  for (let iter = 0; iter < 3; iter++) {
    let nMinX=1e9, nMaxX=-1e9, nMinY=1e9, nMaxY=-1e9;
    const testMv = mat4Trans(-cx - offX, -cy - offY, -cz - dist);
    const mvp = mat4Mul(proj, testMv);
    for (const tp of xformedPts) {
      const np = transformPoint(mvp, tp);
      if (np[0] < nMinX) nMinX = np[0]; if (np[0] > nMaxX) nMaxX = np[0];
      if (np[1] < nMinY) nMinY = np[1]; if (np[1] > nMaxY) nMaxY = np[1];
    }
    const span = Math.max(nMaxX - nMinX, nMaxY - nMinY);
    dist *= span / 1.68;
    offX += (nMinX + nMaxX) * 0.5 * dist * Math.tan((fov * Math.PI / 180) / 2);
    offY += (nMinY + nMaxY) * 0.5 * dist * Math.tan((fov * Math.PI / 180) / 2);
  }

  const mv = mat4Mul(mat4Trans(-cx - offX, -cy - offY, -cz - dist), modelMat);
  const nm = new Float32Array([
    mv[0], mv[1], mv[2],
    mv[4], mv[5], mv[6],
    mv[8], mv[9], mv[10]
  ]);

  const vbo = gl.createBuffer();
  gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(mb.verts), gl.STATIC_DRAW);

  const stride = 16 * 4;
  const bindAttr = (loc, size, off) => {
    gl.enableVertexAttribArray(loc);
    gl.vertexAttribPointer(loc, size, gl.FLOAT, false, stride, off * 4);
  };
  bindAttr(0, 3, 0);
  bindAttr(1, 3, 3);
  bindAttr(2, 2, 6);
  bindAttr(3, 3, 8);
  bindAttr(4, 3, 11);
  bindAttr(5, 1, 14);
  bindAttr(6, 1, 15);

  const tex = gl.createTexture();
  gl.bindTexture(gl.TEXTURE_2D, tex);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, texCanvas);
  gl.generateMipmap(gl.TEXTURE_2D);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);

  gl.uniformMatrix4fv(gl.getUniformLocation(prog, 'uModelView'), false, mv);
  gl.uniformMatrix4fv(gl.getUniformLocation(prog, 'uProj'), false, proj);
  gl.uniformMatrix3fv(gl.getUniformLocation(prog, 'uNormMat'), false, nm);
  gl.uniform1i(gl.getUniformLocation(prog, 'uTex'), 0);

  gl.viewport(0, 0, 1024, 1024);
  gl.enable(gl.DEPTH_TEST);
  gl.clearColor(0, 0, 0, 0);
  gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
  gl.drawArrays(gl.TRIANGLES, 0, mb.verts.length / 16);
  gl.finish();

  const dataUrl = canvas.toDataURL('image/png');
  gl.deleteBuffer(vbo);
  gl.deleteTexture(tex);
  return dataUrl;
};
</script>
</body>
</html>
"""


def main() -> None:
    SOURCES_DIR.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile("w", suffix=".html", delete=False, encoding="utf-8") as tmp:
        tmp.write(HTML_PAGE)
        html_path = Path(tmp.name)

    try:
        with sync_playwright() as p:
            browser = p.chromium.launch(
                channel="msedge",
                headless=True,
                args=["--use-gl=angle", "--use-angle=swiftshader", "--enable-webgl"],
            )
            page = browser.new_page(viewport={"width": 1024, "height": 1024})
            page.goto(html_path.as_uri())
            for item_id in ITEMS:
                data_url: str = page.evaluate(f"window.renderIcon('{item_id}')")
                raw = base64.b64decode(data_url.split(",", 1)[1])
                with Image.open(BytesIO(raw)) as img:
                    img.load()
                    rgba = img.convert("RGBA")
                    rgba = rgba.resize((512, 512), Image.Resampling.LANCZOS)
                    out_path = SOURCES_DIR / f"{item_id}.png"
                    buf = BytesIO()
                    rgba.save(buf, "PNG", optimize=True)
                    tmp_out = out_path.with_suffix(".tmp.png")
                    tmp_out.write_bytes(buf.getvalue())
                    tmp_out.replace(out_path)
                    print(f"Rendered {out_path.name} ({rgba.size}, {rgba.mode})")
            browser.close()
    finally:
        html_path.unlink(missing_ok=True)


if __name__ == "__main__":
    main()
