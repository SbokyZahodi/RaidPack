"""Procedural mesh toolkit for the high-poly Med Cocktail autoinjector.

Everything is authored in Minecraft model units (0..16), centered around
Y=8, Z=8 along the X axis (needle tip at X=0.10, plunger cap at X=16.00).
Positions are divided by 16 on export because Forge's OBJ loader reads
block-space coordinates (0..1).
"""

from __future__ import annotations

import json
import math
from dataclasses import dataclass, field
from pathlib import Path

import numpy as np
from scipy.spatial import cKDTree

TAU = math.tau

UV_BOUNDS = {
    "x": (0.0, 16.0),
    "y": (5.5, 10.6),
    "z": (6.0, 10.0),
}


def norm(v):
    v = np.asarray(v, dtype=np.float64)
    length = np.linalg.norm(v)
    if length < 1e-12:
        return v
    return v / length


def lerp(a, b, t):
    return a + (b - a) * t


def smoothstep(a, b, x):
    t = np.clip((x - a) / (b - a), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def basis_from_normal(n, up_hint=(0.0, 1.0, 0.0)):
    n = norm(n)
    up = np.asarray(up_hint, dtype=np.float64)
    if abs(float(np.dot(up, n))) > 0.95:
        up = np.array([0.0, 0.0, 1.0])
    u = norm(np.cross(up, n))
    v = np.cross(n, u)
    return u, v, n


def value_noise_3d(points, frequency, seed):
    points = np.asarray(points, dtype=np.float64)
    rng = np.random.default_rng(seed)
    size = max(2, int(frequency) + 2)
    lattice = rng.random((size, size, size))
    q = points * frequency
    i = np.floor(q).astype(np.int64)
    f = q - i
    f = f * f * (3.0 - 2.0 * f)
    i0 = np.mod(i, size)
    i1 = np.mod(i + 1, size)
    result = np.zeros(len(points), dtype=np.float64)
    for dx in (0, 1):
        wx = 1.0 - f[:, 0] if dx == 0 else f[:, 0]
        ix = i0[:, 0] if dx == 0 else i1[:, 0]
        for dy in (0, 1):
            wy = 1.0 - f[:, 1] if dy == 0 else f[:, 1]
            iy = i0[:, 1] if dy == 0 else i1[:, 1]
            for dz in (0, 1):
                wz = 1.0 - f[:, 2] if dz == 0 else f[:, 2]
                iz = i0[:, 2] if dz == 0 else i1[:, 2]
                result += lattice[ix, iy, iz] * wx * wy * wz
    return result


def fbm_3d(points, base_frequency, seed, octaves=4, gain=0.5):
    points = np.asarray(points, dtype=np.float64)
    total = np.zeros(len(points), dtype=np.float64)
    amplitude = 1.0
    weight = 0.0
    for octave in range(octaves):
        total += value_noise_3d(points, base_frequency * (1 << octave),
                                seed + octave * 977) * amplitude
        weight += amplitude
        amplitude *= gain
    return total / weight


def default_uv(p, n):
    ax = int(np.argmax(np.abs(n)))
    if ax == 0:
        a, b = p[2], p[1]
        lo_a, hi_a = UV_BOUNDS["z"]
        lo_b, hi_b = UV_BOUNDS["y"]
    elif ax == 1:
        a, b = p[0], p[2]
        lo_a, hi_a = UV_BOUNDS["x"]
        lo_b, hi_b = UV_BOUNDS["z"]
    else:
        a, b = p[0], p[1]
        lo_a, hi_a = UV_BOUNDS["x"]
        lo_b, hi_b = UV_BOUNDS["y"]
    u = float(np.clip((a - lo_a) / max(1e-6, hi_a - lo_a), 0.0, 1.0))
    v = float(np.clip((b - lo_b) / max(1e-6, hi_b - lo_b), 0.0, 1.0))
    return np.array([u, v], dtype=np.float64)


@dataclass
class Face:
    part: str
    material: str
    points: np.ndarray
    normals: np.ndarray
    uvs: np.ndarray
    colors: np.ndarray = field(default_factory=lambda: np.ones((0, 3)))


class Mesh:
    def __init__(self):
        self.faces: list[Face] = []

    def add_face(self, part, material, points, normals=None, uvs=None):
        pts = np.asarray(points, dtype=np.float64)
        if normals is None:
            fn = norm(np.cross(pts[1] - pts[0], pts[2] - pts[0]))
            nrms = np.repeat(fn[None, :], len(pts), axis=0)
        else:
            nrms = np.asarray([norm(n) for n in normals], dtype=np.float64)
        if uvs is None:
            uv_arr = np.asarray([default_uv(p, n) for p, n in zip(pts, nrms)], dtype=np.float64)
        else:
            uv_arr = np.asarray(uvs, dtype=np.float64)
        self.faces.append(Face(part, material, pts, nrms, uv_arr))

    def box(self, part, material, center, half, basis=None):
        c = np.asarray(center, dtype=np.float64)
        hx, hy, hz = half
        if basis is None:
            bx = np.array([1.0, 0.0, 0.0])
            by = np.array([0.0, 1.0, 0.0])
            bz = np.array([0.0, 0.0, 1.0])
        else:
            bx, by, bz = [norm(v) for v in basis]

        def pt(sx, sy, sz):
            return c + bx * (sx * hx) + by * (sy * hy) + bz * (sz * hz)

        quads = [
            ([pt(-1, -1, 1), pt(1, -1, 1), pt(1, 1, 1), pt(-1, 1, 1)], bz),
            ([pt(1, -1, -1), pt(-1, -1, -1), pt(-1, 1, -1), pt(1, 1, -1)], -bz),
            ([pt(1, -1, 1), pt(1, -1, -1), pt(1, 1, -1), pt(1, 1, 1)], bx),
            ([pt(-1, -1, -1), pt(-1, -1, 1), pt(-1, 1, 1), pt(-1, 1, -1)], -bx),
            ([pt(-1, 1, 1), pt(1, 1, 1), pt(1, 1, -1), pt(-1, 1, -1)], by),
            ([pt(-1, -1, -1), pt(1, -1, -1), pt(1, -1, 1), pt(-1, -1, 1)], -by),
        ]
        for pts, n in quads:
            self.add_face(part, material, pts, [n] * 4)

    def rounded_box(self, part, material, center, half, radius, res=16):
        c = np.asarray(center, dtype=np.float64)
        hx, hy, hz = half
        r = min(radius, hx * 0.9, hy * 0.9, hz * 0.9)
        ix, iy, iz = hx - r, hy - r, hz - r
        us = np.linspace(0.0, 1.0, res + 1)

        def cube_dir(sx, sy, sz):
            v = np.array([sx, sy, sz], dtype=np.float64)
            return v / np.linalg.norm(v)

        def eval_face(axis, sign, u, v):
            a = u * 2.0 - 1.0
            b = v * 2.0 - 1.0
            if axis == 0:
                s = np.array([sign, b, a])
            elif axis == 1:
                s = np.array([a, sign, b])
            else:
                s = np.array([a, b, sign])
            n = cube_dir(s[0], s[1], s[2])
            inner = np.array([
                math.copysign(ix, s[0]) if abs(s[0]) > 1e-6 else 0.0,
                math.copysign(iy, s[1]) if abs(s[1]) > 1e-6 else 0.0,
                math.copysign(iz, s[2]) if abs(s[2]) > 1e-6 else 0.0,
            ])
            # Smooth mapping across flat core + corner fillets
            core = np.array([s[0] * ix, s[1] * iy, s[2] * iz])
            p = c + core + n * r
            return p, n

        # Use rounded_box via spherical cube projection on inner box
        def grid_face(axis, sign):
            pts = [[None] * (res + 1) for _ in range(res + 1)]
            nrms = [[None] * (res + 1) for _ in range(res + 1)]
            for i, u in enumerate(us):
                for j, v in enumerate(us):
                    a = u * 2.0 - 1.0
                    b = v * 2.0 - 1.0
                    if axis == 0:
                        raw = np.array([sign * hx, b * hy, a * hz])
                    elif axis == 1:
                        raw = np.array([a * hx, sign * hy, b * hz])
                    else:
                        raw = np.array([a * hx, b * hy, sign * hz])
                    clamped = np.clip(raw, [-ix, -iy, -iz], [ix, iy, iz])
                    diff = raw - clamped
                    dlen = np.linalg.norm(diff)
                    if dlen > 1e-9:
                        n = diff / dlen
                        p = c + clamped + n * r
                    else:
                        n = np.zeros(3)
                        n[axis] = sign
                        p = c + raw
                    pts[i][j] = p
                    nrms[i][j] = n
            for i in range(res):
                for j in range(res):
                    if sign > 0:
                        quad = [pts[i][j], pts[i + 1][j], pts[i + 1][j + 1], pts[i][j + 1]]
                        qn = [nrms[i][j], nrms[i + 1][j], nrms[i + 1][j + 1], nrms[i][j + 1]]
                    else:
                        quad = [pts[i][j], pts[i][j + 1], pts[i + 1][j + 1], pts[i + 1][j]]
                        qn = [nrms[i][j], nrms[i][j + 1], nrms[i + 1][j + 1], nrms[i + 1][j]]
                    # Ensure outward winding
                    fn = np.cross(quad[1] - quad[0], quad[2] - quad[0])
                    if np.dot(fn, np.mean(qn, axis=0)) < 0:
                        quad = quad[::-1]
                        qn = qn[::-1]
                    self.add_face(part, material, quad, qn)

        for axis in (0, 1, 2):
            for sign in (-1.0, 1.0):
                grid_face(axis, sign)

    def perimeter(self, w, h, r, segments=8):
        hw, hh = w * 0.5, h * 0.5
        r = min(r, hw * 0.95, hh * 0.95)
        pts = []
        corners = [
            (hw - r, hh - r, 0.0),
            (-hw + r, hh - r, math.pi * 0.5),
            (-hw + r, -hh + r, math.pi),
            (hw - r, -hh + r, math.pi * 1.5),
        ]
        for cx, cy, start in corners:
            for k in range(segments + 1):
                a = start + (math.pi * 0.5) * (k / segments)
                pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
        return pts

    def prism(self, part, material, axis, center, w, h, r, length, bevel=0.0,
              segments=8, cap_back=True, cap_front=True, radial_uv=False):
        """Extruded rounded rectangle along axis (0=X, 1=Y, 2=Z)."""
        center = np.asarray(center, dtype=np.float64)
        axes = [np.array([1.0, 0.0, 0.0]), np.array([0.0, 1.0, 0.0]), np.array([0.0, 0.0, 1.0])]
        n = axes[axis]
        u = axes[(axis + 1) % 3]
        v = axes[(axis + 2) % 3]

        outer = self.perimeter(w, h, r, segments)
        inner = self.perimeter(max(0.05, w - 2 * bevel), max(0.05, h - 2 * bevel),
                               max(0.01, r - bevel), segments) if bevel > 1e-6 else outer
        z0, z1 = 0.0, length
        if length < 0:
            z0, z1 = length, 0.0

        def ring3(loop, z):
            return [center + u * x + v * y + n * z for x, y in loop]

        def outward_2d(loop):
            out = []
            m = len(loop)
            for i in range(m):
                p0 = loop[(i - 1) % m]
                p1 = loop[(i + 1) % m]
                dx, dy = p1[0] - p0[0], p1[1] - p0[1]
                out.append(norm(u * dy - v * dx))
            return out

        norms_2d = outward_2d(outer)
        sections = []
        if bevel > 1e-6:
            zb = min(bevel, abs(z1 - z0) * 0.35)
            sections.append((ring3(inner, z0), [-n] * len(inner)))
            sections.append((ring3(outer, z0 + zb), norms_2d))
            sections.append((ring3(outer, z1 - zb), norms_2d))
            sections.append((ring3(inner, z1), [n] * len(inner)))
        else:
            sections.append((ring3(outer, z0), norms_2d))
            sections.append((ring3(outer, z1), norms_2d))

        m = len(outer)
        for s in range(len(sections) - 1):
            r0, n0 = sections[s]
            r1, n1 = sections[s + 1]
            for i in range(m):
                j = (i + 1) % m
                pts = [r0[i], r0[j], r1[j], r1[i]]
                nrms = [norm(n0[i] + n1[i]) if s == 0 and bevel > 1e-6 else n0[i],
                        norm(n0[j] + n1[j]) if s == 0 and bevel > 1e-6 else n0[j],
                        n1[j], n1[i]]
                if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), np.mean(nrms, axis=0)) < 0:
                    pts = pts[::-1]
                    nrms = nrms[::-1]
                self.add_face(part, material, pts, nrms)

        if cap_back:
            c0 = center + n * z0
            loop0 = ring3(inner if bevel > 1e-6 else outer, z0)
            for i in range(m):
                j = (i + 1) % m
                pts = [c0, loop0[j], loop0[i]]
                if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), -n) < 0:
                    pts = [c0, loop0[i], loop0[j]]
                self.add_face(part, material, pts, [-n] * 3)
        if cap_front:
            c1 = center + n * z1
            loop1 = ring3(inner if bevel > 1e-6 else outer, z1)
            for i in range(m):
                j = (i + 1) % m
                pts = [c1, loop1[i], loop1[j]]
                if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), n) < 0:
                    pts = [c1, loop1[j], loop1[i]]
                self.add_face(part, material, pts, [n] * 3)

    def lathe_section(self, part, material, center, axis, profile, segments=48,
                      cap_bottom=False, cap_top=False, uv_scale=1.0, smooth=True):
        """Revolve one smooth (radius, axial_offset) profile section around axis."""
        center = np.asarray(center, dtype=np.float64)
        u, v, n = basis_from_normal(axis)
        profile = [(float(r), float(z)) for r, z in profile]
        if len(profile) < 2:
            return
        pnorm = []
        for i in range(len(profile)):
            if i == 0:
                dr = profile[1][0] - profile[0][0]
                dz = profile[1][1] - profile[0][1]
            elif i == len(profile) - 1:
                dr = profile[-1][0] - profile[-2][0]
                dz = profile[-1][1] - profile[-2][1]
            else:
                dr = profile[i + 1][0] - profile[i - 1][0]
                dz = profile[i + 1][1] - profile[i - 1][1]
            nr, nz = dz, -dr
            length = math.hypot(nr, nz)
            pnorm.append((nr / length, nz / length) if length > 1e-9 else (1.0, 0.0))

        def point(i, theta):
            r, z = profile[i]
            return center + u * (r * math.cos(theta)) + v * (r * math.sin(theta)) + n * z

        def normal(i, theta):
            nr, nz = pnorm[i]
            return norm(u * (nr * math.cos(theta)) + v * (nr * math.sin(theta)) + n * nz)

        for i in range(len(profile) - 1):
            dr = profile[i + 1][0] - profile[i][0]
            dz = profile[i + 1][1] - profile[i][1]
            seg_len = math.hypot(dr, dz)
            if seg_len < 1e-8:
                continue
            seg_nr, seg_nz = dz / seg_len, -dr / seg_len
            for j in range(segments):
                a0 = TAU * j / segments
                a1 = TAU * (j + 1) / segments
                pts = [point(i, a0), point(i, a1), point(i + 1, a1), point(i + 1, a0)]
                if smooth:
                    nrm = [normal(i, a0), normal(i, a1), normal(i + 1, a1), normal(i + 1, a0)]
                else:
                    am = 0.5 * (a0 + a1)
                    fn = norm(u * (seg_nr * math.cos(am)) + v * (seg_nr * math.sin(am)) + n * seg_nz)
                    nrm = [fn] * 4
                v0 = i / (len(profile) - 1)
                v1 = (i + 1) / (len(profile) - 1)
                uvs = [
                    np.array([j / segments * uv_scale, v0]),
                    np.array([(j + 1) / segments * uv_scale, v0]),
                    np.array([(j + 1) / segments * uv_scale, v1]),
                    np.array([j / segments * uv_scale, v1]),
                ]
                # Ensure outward winding matches average normal
                fn_geom = np.cross(pts[1] - pts[0], pts[2] - pts[0])
                if np.dot(fn_geom, np.mean(nrm, axis=0)) < 0:
                    pts = pts[::-1]
                    nrm = nrm[::-1]
                    uvs = uvs[::-1]
                self.add_face(part, material, pts, nrm, uvs)

        if cap_bottom and profile[0][0] > 1e-6:
            self.disk(part, material, center + n * profile[0][1], -n, profile[0][0], segments)
        if cap_top and profile[-1][0] > 1e-6:
            self.disk(part, material, center + n * profile[-1][1], n, profile[-1][0], segments)

    def lathe_multi(self, part, material, center, axis, sections, segments=48,
                    cap_bottom=False, cap_top=False, uv_scale=1.0):
        """Revolve multiple profile sections with sharp edges between sections."""
        for idx, sec in enumerate(sections):
            self.lathe_section(
                part, material, center, axis, sec, segments=segments,
                cap_bottom=(cap_bottom and idx == 0),
                cap_top=(cap_top and idx == len(sections) - 1),
                uv_scale=uv_scale,
                smooth=True,
            )

    def annular_ring(self, part, material, center, axis, r_inner, r_outer, x0, x1, segments=40):
        """Hollow cylindrical ring (outer wall, inner wall, front and back annular caps)."""
        center = np.asarray(center, dtype=np.float64)
        u, v, n = basis_from_normal(axis)

        def cyl_ring(r, z):
            return [center + u * (r * math.cos(TAU * j / segments)) + v * (r * math.sin(TAU * j / segments)) + n * z
                    for j in range(segments)]

        ro0, ro1 = cyl_ring(r_outer, x0), cyl_ring(r_outer, x1)
        ri0, ri1 = cyl_ring(r_inner, x0), cyl_ring(r_inner, x1)
        for j in range(segments):
            k = (j + 1) % segments
            am = TAU * (j + 0.5) / segments
            no0 = norm(u * math.cos(TAU * j / segments) + v * math.sin(TAU * j / segments))
            no1 = norm(u * math.cos(TAU * k / segments) + v * math.sin(TAU * k / segments))
            # Outer wall
            pts = [ro0[j], ro0[k], ro1[k], ro1[j]]
            nrm = [no0, no1, no1, no0]
            if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), np.mean(nrm, axis=0)) < 0:
                pts, nrm = pts[::-1], nrm[::-1]
            self.add_face(part, material, pts, nrm)
            # Inner wall
            pts = [ri0[j], ri1[j], ri1[k], ri0[k]]
            nrm = [-no0, -no0, -no1, -no1]
            if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), np.mean(nrm, axis=0)) < 0:
                pts, nrm = pts[::-1], nrm[::-1]
            self.add_face(part, material, pts, nrm)
            # Back cap (x0)
            pts = [ri0[j], ri0[k], ro0[k], ro0[j]]
            if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), -n) < 0:
                pts = pts[::-1]
            self.add_face(part, material, pts, [-n] * 4)
            # Front cap (x1)
            pts = [ri1[j], ro1[j], ro1[k], ri1[k]]
            if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), n) < 0:
                pts = pts[::-1]
            self.add_face(part, material, pts, [n] * 4)

    def disk(self, part, material, center, normal, radius, segments=32):
        center = np.asarray(center, dtype=np.float64)
        u, v, n = basis_from_normal(normal)
        ring = [center + u * (radius * math.cos(TAU * i / segments)) + v * (radius * math.sin(TAU * i / segments))
                for i in range(segments)]
        for i in range(segments):
            j = (i + 1) % segments
            pts = [center, ring[i], ring[j]]
            if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), n) < 0:
                pts = [center, ring[j], ring[i]]
            self.add_face(part, material, pts, [n] * 3)

    def knurled(self, part, material, center, axis, radius, length, flutes=36,
                depth=0.035, segments_per_flute=2, caps=True):
        center = np.asarray(center, dtype=np.float64)
        u, v, n = basis_from_normal(axis)
        steps = flutes * segments_per_flute
        angles = [TAU * i / steps for i in range(steps)]
        radii = [radius + (depth if (i % segments_per_flute) == 1 else 0.0) for i in range(steps)]
        radii = [(radii[i - 1] + 2 * radii[i] + radii[(i + 1) % steps]) / 4 for i in range(steps)]
        z0, z1 = -length * 0.5, length * 0.5
        rings = []
        for z in (z0, z1):
            rings.append([center + u * (r * math.cos(a)) + v * (r * math.sin(a)) + n * z
                          for a, r in zip(angles, radii)])
        for i in range(steps):
            j = (i + 1) % steps
            mid = (angles[i] + (angles[j] if j else TAU)) * 0.5
            nr = norm(u * math.cos(mid) + v * math.sin(mid))
            pts = [rings[0][i], rings[0][j], rings[1][j], rings[1][i]]
            if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), nr) < 0:
                pts = pts[::-1]
            self.add_face(part, material, pts, [nr] * 4)
        if caps:
            for z, sign in ((z0, -n), (z1, n)):
                ring = [center + u * (r * math.cos(a)) + v * (r * math.sin(a)) + n * z
                        for a, r in zip(angles, radii)]
                for i in range(steps):
                    j = (i + 1) % steps
                    pts = [center + n * z, ring[i], ring[j]]
                    if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), sign) < 0:
                        pts = [center + n * z, ring[j], ring[i]]
                    self.add_face(part, material, pts, [sign] * 3)

    def tube(self, part, material, path, radius, sides=12, cap=True):
        pts = [np.asarray(p, dtype=np.float64) for p in path]
        if len(pts) < 2:
            return
        tangents = []
        for i in range(len(pts)):
            if i == 0:
                tangents.append(norm(pts[1] - pts[0]))
            elif i == len(pts) - 1:
                tangents.append(norm(pts[-1] - pts[-2]))
            else:
                tangents.append(norm(pts[i + 1] - pts[i - 1]))
        rings = []
        u, v, _ = basis_from_normal(tangents[0])
        for i, (p, t) in enumerate(zip(pts, tangents)):
            if i > 0:
                u = norm(u - t * np.dot(u, t))
                if np.linalg.norm(u) < 1e-6:
                    u, v, _ = basis_from_normal(t)
                else:
                    v = norm(np.cross(t, u))
            rings.append(([p + u * (radius * math.cos(TAU * j / sides)) + v * (radius * math.sin(TAU * j / sides))
                           for j in range(sides)],
                          [norm(u * math.cos(TAU * j / sides) + v * math.sin(TAU * j / sides))
                           for j in range(sides)]))
        for i in range(len(rings) - 1):
            r0, n0 = rings[i]
            r1, n1 = rings[i + 1]
            for j in range(sides):
                k = (j + 1) % sides
                quad = [r0[j], r0[k], r1[k], r1[j]]
                qn = [n0[j], n0[k], n1[k], n1[j]]
                if np.dot(np.cross(quad[1] - quad[0], quad[2] - quad[0]), np.mean(qn, axis=0)) < 0:
                    quad, qn = quad[::-1], qn[::-1]
                self.add_face(part, material, quad, qn)
        if cap:
            self.disk(part, material, pts[0], -tangents[0], radius, sides)
            self.disk(part, material, pts[-1], tangents[-1], radius, sides)

    def label(self, part, material, center, normal, width, height, uv_rect, up=(0.0, 1.0, 0.0)):
        """Flat rectangular decal quad mapped to uv_rect=(u0, v0, u1, v1) in top-down image coords."""
        center = np.asarray(center, dtype=np.float64)
        n = norm(normal)
        u = norm(np.cross(np.asarray(up, dtype=np.float64), n))
        v = norm(np.cross(n, u))
        hw, hh = width * 0.5, height * 0.5
        p0 = center - u * hw - v * hh
        p1 = center + u * hw - v * hh
        p2 = center + u * hw + v * hh
        p3 = center - u * hw + v * hh
        u0, v0, u1, v1 = uv_rect
        # Top-down image UV converted for flip_v=True in forge:obj (v_obj = 1 - v_img)
        t0, t1 = 1.0 - v1, 1.0 - v0
        uvs = [np.array([u0, t0]), np.array([u1, t0]), np.array([u1, t1]), np.array([u0, t1])]
        pts = [p0, p1, p2, p3]
        if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), n) < 0:
            pts = pts[::-1]
            uvs = uvs[::-1]
        self.add_face(part, material, pts, [n] * 4, uvs)

    def screw(self, part, center, normal, radius, height=0.04, material="steel", slot_angle=25.0):
        center = np.asarray(center, dtype=np.float64)
        n = norm(normal)
        self.lathe_section(part, material, center, n,
                           [(radius, 0.0), (radius, height * 0.65), (radius * 0.65, height)],
                           segments=14, cap_top=True)
        u, v, _ = basis_from_normal(n)
        ang = math.radians(slot_angle)
        su = u * math.cos(ang) + v * math.sin(ang)
        sv = -u * math.sin(ang) + v * math.cos(ang)
        self.box(part, "dark", center + n * (height + 0.002),
                 (radius * 0.70, radius * 0.14, 0.012), basis=(su, sv, n))

    def finalize_colors(self, samples=3, ao_radius=0.75, ao_strength=0.14, occluder_mesh=None):
        """Bake ambient occlusion, edge wear, and material tint into vertex colors."""
        src_faces = occluder_mesh.faces if occluder_mesh is not None else self.faces
        pts, nrms = [], []
        for face in src_faces:
            n = len(face.points)
            for i in range(samples):
                for j in range(samples):
                    u = (i + 0.5) / samples
                    v = (j + 0.5) / samples
                    if n == 3:
                        if u + v > 1.0:
                            u, v = 1.0 - u, 1.0 - v
                        a, b, c = face.points
                        p = a * (1 - u - v) + b * u + c * v
                        nn = face.normals[0] * (1 - u - v) + face.normals[1] * u + face.normals[2] * v
                    else:
                        a, b, c, d = face.points
                        p = (a * (1 - u) + b * u) * (1 - v) + (d * (1 - u) + c * u) * v
                        nn = (face.normals[0] * (1 - u) + face.normals[1] * u) * (1 - v) + \
                             (face.normals[3] * (1 - u) + face.normals[2] * u) * v
                    pts.append(p)
                    nrms.append(norm(nn))
        pts = np.asarray(pts)
        nrms = np.asarray(nrms)
        tree = cKDTree(pts)
        cache = {}

        def lookup(p, n):
            key = (round(float(p[0]), 4), round(float(p[1]), 4), round(float(p[2]), 4),
                   round(float(n[0]), 3), round(float(n[1]), 3), round(float(n[2]), 3))
            if key in cache:
                return cache[key]
            dist, idx = tree.query(p, k=16, distance_upper_bound=ao_radius)
            valid = np.isfinite(dist) & (dist > 1e-4)
            if not np.any(valid):
                cache[key] = (0.0, 0.0)
                return cache[key]
            q = pts[idx[valid]]
            qn = nrms[idx[valid]]
            dd = q - p
            dst = np.linalg.norm(dd, axis=1)
            direction = dd / np.maximum(dst[:, None], 1e-9)
            cos_v = np.maximum(0.0, direction @ n)
            facing = np.maximum(0.0, -(direction * qn).sum(axis=1))
            w = cos_v * facing / (dst * dst + 0.025)
            ao = float(np.clip(w.sum() * ao_strength, 0.0, 0.88))
            edge = float(np.clip(np.mean(1.0 - qn @ n) * 2.2, 0.0, 1.0))
            cache[key] = (ao, edge)
            return cache[key]

        colors = {}
        for face in self.faces:
            face_colors = []
            for p, n in zip(face.points, face.normals):
                key = (face.material,
                       round(float(p[0]), 4), round(float(p[1]), 4), round(float(p[2]), 4),
                       round(float(n[0]), 3), round(float(n[1]), 3), round(float(n[2]), 3))
                if key not in colors:
                    ao, edge = lookup(p, n)
                    colors[key] = color_for(face.material, p, n, ao, edge)
                face_colors.append(colors[key])
            face.colors = np.asarray(face_colors)

    def stats(self):
        quads = sum(1 for f in self.faces if len(f.points) == 4)
        tris = sum(1 for f in self.faces if len(f.points) == 3)
        allpts = np.concatenate([f.points for f in self.faces], axis=0)
        return {
            "faces": len(self.faces),
            "quads": quads,
            "triangles": tris + quads * 2,
            "bounds_min": allpts.min(axis=0).round(3).tolist(),
            "bounds_max": allpts.max(axis=0).round(3).tolist(),
        }

    def export_obj(self, obj_path: Path, mtl_path: Path, mtl_materials: dict[str, str]):
        obj_path.parent.mkdir(parents=True, exist_ok=True)
        mtl_path.parent.mkdir(parents=True, exist_ok=True)
        pos_map, uv_map, nrm_map, col_map = {}, {}, {}, {}
        positions, uvs, normals, colors = [], [], [], []

        def index(mapping, data, array, digits):
            key = tuple(round(float(v), digits) for v in data)
            if key not in mapping:
                mapping[key] = len(array) + 1
                array.append(key)
            return mapping[key]

        face_lines = []
        current_part = None
        current_mat = None
        for face in self.faces:
            if face.part != current_part:
                face_lines.append(f"o {face.part.replace(' ', '_')}")
                current_part = face.part
            if face.material != current_mat:
                face_lines.append(f"usemtl {face.material}")
                current_mat = face.material
            ids = []
            cols = face.colors if len(face.colors) == len(face.points) else np.ones((len(face.points), 3))
            for p, uv, n, c in zip(face.points, face.uvs, face.normals, cols):
                pi = index(pos_map, p / 16.0, positions, 6)
                ui = index(uv_map, uv, uvs, 6)
                ni = index(nrm_map, n, normals, 5)
                ci = index(col_map, c, colors, 4)
                ids.append(f"{pi}/{ui}/{ni}/{ci}")
            face_lines.append("f " + " ".join(ids))

        lines = [f"mtllib {mtl_path.name}", "# Project Y high-poly Med Cocktail MK-4B"]
        for p in positions:
            lines.append("v %.6f %.6f %.6f" % p)
        for uv in uvs:
            lines.append("vt %.6f %.6f" % uv)
        for n in normals:
            lines.append("vn %.5f %.5f %.5f" % n)
        for c in colors:
            lines.append("vc %.4f %.4f %.4f 1.0" % c)
        lines.extend(face_lines)
        obj_path.write_text("\n".join(lines) + "\n", encoding="utf-8")

        mtl = ["# Project Y high-poly Med Cocktail MK-4B"]
        for name, texture in mtl_materials.items():
            mtl.extend([f"newmtl {name}", "Kd 1 1 1", "Ka 0 0 0",
                        f"map_Kd {texture}", ""])
        mtl_path.write_text("\n".join(mtl), encoding="utf-8")


def color_for(material, p, n, ao, edge):
    p = np.asarray(p, dtype=np.float64)
    n = np.asarray(n, dtype=np.float64)
    ao = float(np.clip(ao, 0.0, 1.0))
    edge = float(np.clip(edge, 0.0, 1.0))
    tone = float(fbm_3d(p[None, :], 0.55, 2201, 3)[0])
    wear_noise = float(fbm_3d(p[None, :], 1.6, 2217, 3)[0])
    wear = smoothstep(0.32, 0.78, edge) * (0.28 + 0.45 * wear_noise)
    shade = 1.0 - 0.46 * ao

    if material == "shell":
        # Warm muted field-medical matte polymer / translucent grey-beige barrel
        col = np.array(lerp(np.array([0.52, 0.53, 0.49]),
                            np.array([0.63, 0.64, 0.59]), tone))
        col = lerp(col, np.array([0.74, 0.74, 0.70]), wear * 0.35)
    elif material == "shell_dark":
        # Muted dark slate plastic (needle hub, collar accents)
        col = np.array(lerp(np.array([0.19, 0.21, 0.22]),
                            np.array([0.27, 0.29, 0.30]), tone))
        col = lerp(col, np.array([0.40, 0.42, 0.43]), wear * 0.28)
    elif material == "rubber":
        # Natural matte black rubber piston & seal
        col = np.array(lerp(np.array([0.075, 0.078, 0.080]),
                            np.array([0.120, 0.124, 0.126]), tone))
        col = lerp(col, np.array([0.22, 0.22, 0.21]), wear * 0.12)
    elif material == "steel":
        # Surgical stainless steel needle
        col = np.array(lerp(np.array([0.62, 0.66, 0.68]),
                            np.array([0.82, 0.85, 0.87]), tone))
        col = lerp(col, np.array([0.94, 0.95, 0.96]), wear * 0.35)
    elif material == "plunger_plastic":
        # Slightly cooler off-white / light grey medical polymer for plunger rod & thumb pad
        col = np.array(lerp(np.array([0.46, 0.48, 0.48]),
                            np.array([0.58, 0.60, 0.59]), tone))
        col = lerp(col, np.array([0.70, 0.72, 0.70]), wear * 0.30)
    elif material == "dark":
        col = np.array(lerp(np.array([0.03, 0.032, 0.035]),
                            np.array([0.06, 0.062, 0.065]), tone))
    elif material == "fluid":
        # Calm, realistic herbal-medical emerald/teal serum inside barrel
        col = np.array(lerp(np.array([0.13, 0.44, 0.39]),
                            np.array([0.20, 0.58, 0.50]), 0.5 + 0.5 * n[1]))
        shade = 1.0 - 0.14 * ao
    elif material == "details":
        col = np.array([0.96, 0.95, 0.91])
        shade = 1.0 - 0.18 * ao
    else:
        col = np.array([1.0, 1.0, 1.0])
    return np.clip(col * shade, 0.0, 1.0)
