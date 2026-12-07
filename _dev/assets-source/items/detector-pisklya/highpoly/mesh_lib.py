"""Small procedural mesh toolkit for the high-poly Pisklya detector.

Everything is authored in Minecraft model units (0..16).  The exporter divides
positions by 16 because Forge's OBJ loader expects block-space coordinates.
Faces are quads or triangles with explicit normals, UVs and baked vertex
colours; vertex colours carry the paint/metal tint, ambient occlusion and edge
wear so the material plates can stay neutral and seamless.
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
    "x": (4.3, 11.7),
    "y": (1.9, 16.2),
    "z": (5.2, 9.7),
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


def cos_space(n):
    u = np.linspace(0.0, 1.0, n + 1)
    return 0.5 - 0.5 * np.cos(np.pi * u)


def basis_from_normal(n, up_hint=(0.0, 0.0, 1.0)):
    n = norm(n)
    up = np.asarray(up_hint, dtype=np.float64)
    if abs(float(np.dot(up, n))) > 0.95:
        up = np.array([0.0, 1.0, 0.0])
    u = norm(np.cross(up, n))
    v = np.cross(n, u)
    return u, v, n


# ---------------------------------------------------------------------------
# 3-D value noise for vertex colours
# ---------------------------------------------------------------------------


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


# ---------------------------------------------------------------------------
# projection helpers
# ---------------------------------------------------------------------------


def default_uv(material, p, n):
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
    return ((a - lo_a) / (hi_a - lo_a), (b - lo_b) / (hi_b - lo_b))


@dataclass
class Face:
    part: str
    material: str
    points: np.ndarray
    normals: np.ndarray
    uvs: np.ndarray


# ---------------------------------------------------------------------------
# mesh
# ---------------------------------------------------------------------------


class Mesh:
    def __init__(self):
        self.faces: list[Face] = []

    # -- low level ---------------------------------------------------------
    def add_face(self, part, material, points, normals=None, uvs=None):
        pts = np.asarray(points, dtype=np.float64)
        if len(pts) not in (3, 4):
            raise ValueError("only triangles and quads are supported")
        if normals is None:
            n = norm(np.cross(pts[1] - pts[0], pts[2] - pts[0]))
            nrm = np.repeat(n[None, :], len(pts), axis=0)
        else:
            nrm = np.asarray(normals, dtype=np.float64)
            if nrm.ndim == 1:
                nrm = np.repeat(nrm[None, :], len(pts), axis=0)
            elif len(nrm) == 1:
                nrm = np.repeat(nrm, len(pts), axis=0)
            elif len(nrm) == 3 and len(pts) == 4:
                nrm = np.vstack([nrm, nrm[-1]])
            nrm = np.array([norm(v) for v in nrm])
        if uvs is None:
            uvs = np.array([default_uv(material, p, n) for p, n in zip(pts, nrm)])
        else:
            uvs = np.asarray(uvs, dtype=np.float64)
            if len(uvs) == 3 and len(pts) == 4:
                uvs = np.vstack([uvs, uvs[-1]])
        # make the winding agree with the supplied normals
        avg = norm(nrm.mean(axis=0))
        geo = np.cross(pts[1] - pts[0], pts[2] - pts[0])
        if np.linalg.norm(geo) < 1e-11:
            return
        if float(np.dot(geo, avg)) < 0.0:
            pts = pts[::-1]
            nrm = nrm[::-1]
            uvs = uvs[::-1]
        self.faces.append(Face(part, material, pts, nrm, uvs))

    def add_grid(self, part, material, surface, nu, nv, wrap_u=False, wrap_v=False,
                 us=None, vs=None):
        us = np.linspace(0.0, 1.0, nu + 1) if us is None else np.asarray(us)
        vs = np.linspace(0.0, 1.0, nv + 1) if vs is None else np.asarray(vs)
        grid = [[surface(u, v) for v in vs] for u in us]
        iu = range(nu if wrap_u else nu)
        iv = range(nv if wrap_v else nv)
        for i in iu:
            i1 = (i + 1) % nu if wrap_u else i + 1
            for j in iv:
                j1 = (j + 1) % nv if wrap_v else j + 1
                p00, n00 = grid[i][j][:2]
                p10, n10 = grid[i1][j][:2]
                p11, n11 = grid[i1][j1][:2]
                p01, n01 = grid[i][j1][:2]
                uv00 = grid[i][j][2] if len(grid[i][j]) > 2 else None
                uv10 = grid[i1][j][2] if len(grid[i1][j]) > 2 else None
                uv11 = grid[i1][j1][2] if len(grid[i1][j1]) > 2 else None
                uv01 = grid[i][j1][2] if len(grid[i][j1]) > 2 else None
                uvs = None if uv00 is None else np.array([uv00, uv10, uv11, uv01])
                self.add_face(part, material,
                              [p00, p10, p11, p01],
                              [n00, n10, n11, n01], uvs)

    # -- primitives --------------------------------------------------------
    def box(self, part, material, center, half, basis=None):
        center = np.asarray(center, dtype=np.float64)
        hx, hy, hz = half
        if basis is None:
            basis = np.eye(3)
        u, v, w = basis
        corners = []
        for sx in (-1, 1):
            for sy in (-1, 1):
                for sz in (-1, 1):
                    corners.append(center + u * hx * sx + v * hy * sy + w * hz * sz)
        c = np.array(corners)
        faces = [
            ([0, 1, 3, 2], -u), ([4, 6, 7, 5], u),
            ([0, 4, 5, 1], -v), ([2, 3, 7, 6], v),
            ([0, 2, 6, 4], -w), ([1, 5, 7, 3], w),
        ]
        for ids, n in faces:
            pts = c[ids]
            self.add_face(part, material, pts, [n] * 4)

    def rounded_box(self, part, material, center, half, radius, res=24, us=None):
        center = np.asarray(center, dtype=np.float64)
        half = np.asarray(half, dtype=np.float64)
        inner = half - radius
        if np.any(inner <= 0):
            raise ValueError("radius too large for rounded box")
        us = cos_space(res) if us is None else np.asarray(us, dtype=np.float64)
        res = len(us) - 1
        for axis in range(3):
            for sign in (-1.0, 1.0):
                def surface(u, v, axis=axis, sign=sign):
                    if axis == 0:
                        c = np.array([sign * half[0],
                                      -half[1] + 2 * half[1] * v,
                                      -half[2] + 2 * half[2] * u])
                    elif axis == 1:
                        c = np.array([-half[0] + 2 * half[0] * u,
                                      sign * half[1],
                                      -half[2] + 2 * half[2] * v])
                    else:
                        c = np.array([-half[0] + 2 * half[0] * u,
                                      -half[1] + 2 * half[1] * v,
                                      sign * half[2]])
                    q = np.clip(c, -inner, inner)
                    d = c - q
                    length = np.linalg.norm(d)
                    if length < 1e-12:
                        return center + c, np.array([0.0, 0.0, 1.0])
                    n = d / length
                    return center + q + n * radius, n
                self.add_grid(part, material, surface, res, res, us=us, vs=us)

    def perimeter(self, w, h, r, segments=8):
        r = max(0.0, min(r, w * 0.5 - 1e-6, h * 0.5 - 1e-6))
        if r < 1e-6:
            return [(-w / 2, -h / 2), (w / 2, -h / 2), (w / 2, h / 2), (-w / 2, h / 2)]
        corners = [
            (w / 2 - r, -h / 2 + r, -90.0, 0.0),
            (w / 2 - r, h / 2 - r, 0.0, 90.0),
            (-w / 2 + r, h / 2 - r, 90.0, 180.0),
            (-w / 2 + r, -h / 2 + r, 180.0, 270.0),
        ]
        points = []
        for cx, cy, a0, a1 in corners:
            for k in range(segments + 1):
                a = math.radians(a0 + (a1 - a0) * k / segments)
                points.append((cx + r * math.cos(a), cy + r * math.sin(a)))
        return points[:-1]

    def prism(self, part, material, axis, center, w, h, r, length, bevel=0.0,
              segments=8, cap_back=True, cap_front=True, basis=None):
        """Rounded-rectangle slab extruded along axis (0=x, 1=y, 2=z) or custom (u,v,n) basis."""
        center = np.asarray(center, dtype=np.float64)
        if basis is not None:
            u, v, n = (norm(basis[0]), norm(basis[1]), norm(basis[2]))
        else:
            axes = {
                0: (np.array([0.0, 0.0, 1.0]), np.array([0.0, 1.0, 0.0]), np.array([1.0, 0.0, 0.0])),
                1: (np.array([1.0, 0.0, 0.0]), np.array([0.0, 0.0, 1.0]), np.array([0.0, 1.0, 0.0])),
                2: (np.array([1.0, 0.0, 0.0]), np.array([0.0, 1.0, 0.0]), np.array([0.0, 0.0, 1.0])),
            }
            u, v, n = axes[axis]
        bevel = min(bevel, abs(length) * 0.45)
        sign = 1.0 if length >= 0 else -1.0
        back = -length * 0.5
        front = length * 0.5
        bevel_base = front - sign * bevel
        outer = self.perimeter(w, h, r, segments)
        inset_w, inset_h, inset_r = w - 2 * bevel, h - 2 * bevel, max(0.0, r - bevel)
        inset = self.perimeter(inset_w, inset_h, inset_r, segments)

        def world(a, b, z):
            return center + u * a + v * b + n * z

        def edge_normal(i0, i1):
            ax, ay = outer[i0]
            bx, by = outer[i1]
            dx, dy = bx - ax, by - ay
            length2 = math.hypot(dx, dy)
            if length2 < 1e-9:
                return u
            return norm(u * (dy / length2) + v * (-dx / length2))

        # side wall
        if bevel > 0:
            for i in range(len(outer)):
                j = (i + 1) % len(outer)
                en = edge_normal(i, j)
                self.add_face(part, material,
                              [world(*outer[i], back), world(*outer[j], back),
                               world(*outer[j], bevel_base), world(*outer[i], bevel_base)],
                              [en] * 4)
                bn = norm(en + n * sign)
                self.add_face(part, material,
                              [world(*outer[i], bevel_base), world(*outer[j], bevel_base),
                               world(*inset[j], front), world(*inset[i], front)],
                              [bn] * 4)
        else:
            for i in range(len(outer)):
                j = (i + 1) % len(outer)
                en = edge_normal(i, j)
                self.add_face(part, material,
                              [world(*outer[i], back), world(*outer[j], back),
                               world(*outer[j], front), world(*outer[i], front)],
                              [en] * 4)

        if cap_front:
            cap_center = world(0.0, 0.0, front)
            cap_normal = n * sign
            for i in range(len(inset)):
                j = (i + 1) % len(inset)
                self.add_face(part, material,
                              [world(*inset[i], front), world(*inset[j], front), cap_center],
                              [cap_normal, cap_normal, cap_normal])
        if cap_back:
            back_normal = -n * sign
            for i in range(len(outer)):
                j = (i + 1) % len(outer)
                self.add_face(part, material,
                              [world(*outer[j], back), world(*outer[i], back),
                               world(0, 0, back)],
                              [back_normal, back_normal, back_normal])

    def ring(self, part, material, axis, center, w, h, r, thickness, thickness_outer=0.0,
             segments=8, basis=None):
        """Thin rounded-rectangle ring lying in the plane perpendicular to axis or custom basis."""
        center = np.asarray(center, dtype=np.float64)
        if basis is not None:
            u, v, n = (norm(basis[0]), norm(basis[1]), norm(basis[2]))
        else:
            axes = {
                0: (np.array([0.0, 0.0, 1.0]), np.array([0.0, 1.0, 0.0]), np.array([1.0, 0.0, 0.0])),
                1: (np.array([1.0, 0.0, 0.0]), np.array([0.0, 0.0, 1.0]), np.array([0.0, 1.0, 0.0])),
                2: (np.array([1.0, 0.0, 0.0]), np.array([0.0, 1.0, 0.0]), np.array([0.0, 0.0, 1.0])),
            }
            u, v, n = axes[axis]
        outer = self.perimeter(w, h, r, segments)
        inner = self.perimeter(w - thickness * 2, h - thickness * 2, max(0.0, r - thickness), segments)

        def world(a, b, z):
            return center + u * a + v * b + n * z
        for i in range(len(outer)):
            j = (i + 1) % len(outer)
            self.add_face(part, material,
                          [world(*outer[i], 0.0), world(*outer[j], 0.0),
                           world(*inner[j], 0.0), world(*inner[i], 0.0)],
                          [n] * 4)
        if thickness_outer > 0:
            for i in range(len(outer)):
                j = (i + 1) % len(outer)
                self.add_face(part, material,
                              [world(*outer[j], -thickness_outer), world(*outer[i], -thickness_outer),
                               world(*inner[i], -thickness_outer), world(*inner[j], -thickness_outer)],
                              [-n] * 4)
                self.add_face(part, material,
                              [world(*outer[i], 0.0), world(*outer[j], 0.0),
                               world(*outer[j], -thickness_outer), world(*outer[i], -thickness_outer)],
                              [n] * 4)

    def lathe(self, part, material, center, axis, profile, segments=48,
              cap_bottom=False, cap_top=False, radial_uv=False, uv_scale=1.0):
        """Revolve a (radius, height) profile around axis."""
        center = np.asarray(center, dtype=np.float64)
        u, v, n = basis_from_normal(axis)
        profile = [(float(r), float(z)) for r, z in profile]
        if len(profile) < 2:
            return
        # profile normals in (r, z)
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
            for j in range(segments):
                a0 = TAU * j / segments
                a1 = TAU * (j + 1) / segments
                pts = [point(i, a0), point(i, a1), point(i + 1, a1), point(i + 1, a0)]
                nrm = [normal(i, a0), normal(i, a1), normal(i + 1, a1), normal(i + 1, a0)]
                if radial_uv:
                    rmax = max(max(r for r, _ in profile), 1e-6)
                    uvs = [np.array([0.5 + float(np.dot(p - center, u)) / (2 * rmax),
                                     0.5 + float(np.dot(p - center, v)) / (2 * rmax)]) for p in pts]
                else:
                    v0 = i / (len(profile) - 1)
                    v1 = (i + 1) / (len(profile) - 1)
                    uvs = [np.array([j / segments * uv_scale, v0]),
                           np.array([(j + 1) / segments * uv_scale, v0]),
                           np.array([(j + 1) / segments * uv_scale, v1]),
                           np.array([j / segments * uv_scale, v1])]
                self.add_face(part, material, pts, nrm, uvs)

        if cap_bottom and profile[0][0] > 1e-6:
            self.disk(part, material, center + n * profile[0][1], -n, profile[0][0],
                      segments, radial_uv=radial_uv)
        if cap_top and profile[-1][0] > 1e-6:
            self.disk(part, material, center + n * profile[-1][1], n, profile[-1][0],
                      segments, radial_uv=radial_uv)

    def disk_uv(self, part, material, center, normal, radius, uv_fn, segments=24):
        center = np.asarray(center, dtype=np.float64)
        u, v, n = basis_from_normal(normal)
        center_uv = np.asarray(uv_fn(0.5, 0.5))
        ring = []
        ring_uv = []
        for i in range(segments):
            a = TAU * i / segments
            ring.append(center + u * (radius * math.cos(a)) + v * (radius * math.sin(a)))
            ring_uv.append(np.asarray(uv_fn(0.5 + 0.5 * math.cos(a),
                                            0.5 - 0.5 * math.sin(a))))
        for i in range(segments):
            j = (i + 1) % segments
            self.add_face(part, material, [center, ring[i], ring[j]],
                          [n, n, n], [center_uv, ring_uv[i], ring_uv[j]])

    def disk(self, part, material, center, normal, radius, segments=32,
             radial_uv=False, uv_rect=None):
        center = np.asarray(center, dtype=np.float64)
        u, v, n = basis_from_normal(normal)
        center_pt = center
        ring = []
        for i in range(segments):
            a = TAU * i / segments
            ring.append(center + u * (radius * math.cos(a)) + v * (radius * math.sin(a)))
        for i in range(segments):
            j = (i + 1) % segments
            if uv_rect is not None:
                x0, y0, x1, y1 = uv_rect
                uvs = [np.array([(x0 + x1) * .5, (y0 + y1) * .5]),
                       np.array([x1, y1]), np.array([x0, y1])]
            elif radial_uv:
                uvs = [np.array([0.5, 0.5]),
                       np.array([0.5 + .5 * math.cos(TAU * i / segments),
                                 0.5 + .5 * math.sin(TAU * i / segments)]),
                       np.array([0.5 + .5 * math.cos(TAU * j / segments),
                                 0.5 + .5 * math.sin(TAU * j / segments)])]
            else:
                uvs = None
            self.add_face(part, material, [center_pt, ring[i], ring[j]],
                          [n, n, n], uvs)

    def knurled(self, part, material, center, axis, radius, length, flutes=40,
                depth=0.035, segments_per_flute=2, caps=True):
        """A ring of crisp triangular flutes, open or capped."""
        center = np.asarray(center, dtype=np.float64)
        u, v, n = basis_from_normal(axis)
        steps = flutes * segments_per_flute
        angles = [TAU * i / steps for i in range(steps)]
        radii = []
        for i in range(steps):
            phase = i % segments_per_flute
            radii.append(radius + (depth if phase == 1 else 0.0))
        # smooth the transition a little so it catches light instead of reading as a saw
        for _ in range(1):
            radii = [(radii[i - 1] + 2 * radii[i] + radii[(i + 1) % steps]) / 4
                     for i in range(steps)]
        z0, z1 = -length * .5, length * .5
        rings = []
        for zi, z in enumerate((z0, z1)):
            ring = []
            for a, r in zip(angles, radii):
                ring.append(center + u * (r * math.cos(a)) + v * (r * math.sin(a)) + n * z)
            rings.append(ring)
        for i in range(steps):
            j = (i + 1) % steps
            mid = (angles[i] + (angles[j] if j else TAU)) * .5
            nr = norm(u * math.cos(mid) + v * math.sin(mid))
            self.add_face(part, material,
                          [rings[0][i], rings[0][j], rings[1][j], rings[1][i]],
                          [nr] * 4)
        if caps:
            for z, sign in ((z0, -n), (z1, n)):
                ring = []
                for a, r in zip(angles, radii):
                    ring.append(center + u * (r * math.cos(a)) + v * (r * math.sin(a)) + n * z)
                for i in range(steps):
                    j = (i + 1) % steps
                    self.add_face(part, material, [center + n * z, ring[i], ring[j]],
                                  [sign] * 3)

    def tube(self, part, material, path, radius, sides=8, cap=True, uv_scale=1.0):
        pts = [np.asarray(p, dtype=np.float64) for p in path]
        if len(pts) < 2:
            return
        tangents = []
        for i in range(len(pts)):
            if i == 0:
                t = pts[1] - pts[0]
            elif i == len(pts) - 1:
                t = pts[-1] - pts[-2]
            else:
                t = pts[i + 1] - pts[i - 1]
            tangents.append(norm(t))
        frames = []
        for t in tangents:
            up = np.array([0.0, 1.0, 0.0])
            if abs(float(np.dot(up, t))) > 0.92:
                up = np.array([0.0, 0.0, 1.0])
            side = norm(np.cross(t, up))
            up2 = np.cross(side, t)
            frames.append((side, up2))
        rings = []
        for p, (side, up2) in zip(pts, frames):
            ring = []
            for i in range(sides):
                a = TAU * i / sides
                ring.append(p + side * (radius * math.cos(a)) + up2 * (radius * math.sin(a)))
            rings.append(ring)
        for i in range(len(pts) - 1):
            for j in range(sides):
                j1 = (j + 1) % sides
                self.add_face(part, material,
                              [rings[i][j], rings[i][j1], rings[i + 1][j1], rings[i + 1][j]],
                              [norm((rings[i][j] + rings[i][j1] + rings[i + 1][j1] + rings[i + 1][j]) / 4 - (pts[i] + pts[i + 1]) / 2)],
                              [np.array([j / sides * uv_scale, i / (len(pts) - 1)]),
                               np.array([(j + 1) / sides * uv_scale, i / (len(pts) - 1)]),
                               np.array([(j + 1) / sides * uv_scale, (i + 1) / (len(pts) - 1)]),
                               np.array([j / sides * uv_scale, (i + 1) / (len(pts) - 1)])])
        if cap:
            for ring, p, sign in ((rings[0], pts[0], -tangents[0]),
                                  (rings[-1], pts[-1], tangents[-1])):
                for i in range(sides):
                    j = (i + 1) % sides
                    self.add_face(part, material, [p, ring[i], ring[j]], [sign] * 3)

    def ribbon(self, part, material, path, width, thickness, side_dir=(1.0, 0.0, 0.0),
               uv_scale=1.0):
        pts = [np.asarray(p, dtype=np.float64) for p in path]
        side = norm(side_dir)
        tangents = []
        for i in range(len(pts)):
            if i == 0:
                t = pts[1] - pts[0]
            elif i == len(pts) - 1:
                t = pts[-1] - pts[-2]
            else:
                t = pts[i + 1] - pts[i - 1]
            tangents.append(norm(t))
        normals = [norm(np.cross(side, t)) for t in tangents]
        top = [p + n * (thickness * .5) for p, n in zip(pts, normals)]
        bottom = [p - n * (thickness * .5) for p, n in zip(pts, normals)]
        left = [p - side * (width * .5) for p in pts]
        right = [p + side * (width * .5) for p in pts]
        for i in range(len(pts) - 1):
            self.add_face(part, material,
                          [top[i] - side * width * .5, top[i] + side * width * .5,
                           top[i + 1] + side * width * .5, top[i + 1] - side * width * .5],
                          [normals[i], normals[i], normals[i + 1], normals[i + 1]])
            self.add_face(part, material,
                          [bottom[i + 1] - side * width * .5, bottom[i + 1] + side * width * .5,
                           bottom[i] + side * width * .5, bottom[i] - side * width * .5],
                          [-normals[i + 1], -normals[i + 1], -normals[i], -normals[i]])
            self.add_face(part, material,
                          [left[i], left[i + 1], bottom[i + 1], bottom[i]],
                          [-side] * 4)
            self.add_face(part, material,
                          [right[i + 1], right[i], top[i], top[i + 1]],
                          [side] * 4)
        for i, sign in ((0, -tangents[0]), (len(pts) - 1, tangents[-1])):
            self.add_face(part, material,
                          [left[i], right[i], top[i], bottom[i]], [sign] * 4)

    def label(self, part, center, normal, width, height, atlas_uv, up=(0.0, 1.0, 0.0)):
        center = np.asarray(center, dtype=np.float64)
        n = norm(normal)
        upv = norm(up)
        right = norm(np.cross(upv, n))
        upv = np.cross(n, right)
        corners = [center - right * width * .5 - upv * height * .5,
                   center + right * width * .5 - upv * height * .5,
                   center + right * width * .5 + upv * height * .5,
                   center - right * width * .5 + upv * height * .5]
        # atlas_uv(u, v_top)
        uvs = np.array([atlas_uv(0.0, 1.0), atlas_uv(1.0, 1.0),
                        atlas_uv(1.0, 0.0), atlas_uv(0.0, 0.0)])
        self.add_face(part, "details", corners, [n] * 4, uvs)

    def loft_rounded(self, part, material, stations, corner_segments=6,
                     cap_bottom=True, cap_top=True):
        """Smoothly loft a sequence of oriented rounded-rectangle stations.

        Each station is (center, u_axis, v_axis, w, h, r).
        """
        rings = []
        centers = []
        normals_axis = []
        for center, u_ax, v_ax, w, h, r in stations:
            c = np.asarray(center, dtype=np.float64)
            u = norm(u_ax)
            v = norm(v_ax)
            n = norm(np.cross(u, v))
            pts2d = self.perimeter(w, h, r, corner_segments)
            ring = [c + u * px + v * py for px, py in pts2d]
            rings.append(ring)
            centers.append(c)
            normals_axis.append(n)

        num_s = len(rings)
        num_p = len(rings[0])

        # Precompute smooth vertex normals by finite differences along ring and spine
        vnorms = [[None] * num_p for _ in range(num_s)]
        for i in range(num_s):
            i0 = max(0, i - 1)
            i1 = min(num_s - 1, i + 1)
            for j in range(num_p):
                j0 = (j - 1) % num_p
                j1 = (j + 1) % num_p
                dp_ring = rings[i][j1] - rings[i][j0]
                dp_spine = rings[i1][j] - rings[i0][j]
                if np.linalg.norm(dp_ring) < 1e-9 or np.linalg.norm(dp_spine) < 1e-9:
                    n = norm(rings[i][j] - centers[i])
                else:
                    n = norm(np.cross(dp_ring, dp_spine))
                    if float(np.dot(n, rings[i][j] - centers[i])) < 0.0:
                        n = -n
                vnorms[i][j] = n

        for i in range(num_s - 1):
            for j in range(num_p):
                j1 = (j + 1) % num_p
                self.add_face(part, material,
                              [rings[i][j], rings[i][j1], rings[i + 1][j1], rings[i + 1][j]],
                              [vnorms[i][j], vnorms[i][j1], vnorms[i + 1][j1], vnorms[i + 1][j]])

        if cap_bottom:
            c0 = centers[0]
            n0 = -normals_axis[0]
            for j in range(num_p):
                j1 = (j + 1) % num_p
                self.add_face(part, material, [c0, rings[0][j1], rings[0][j]], [n0, vnorms[0][j1], vnorms[0][j]])
        if cap_top:
            ct = centers[-1]
            nt = normals_axis[-1]
            for j in range(num_p):
                j1 = (j + 1) % num_p
                self.add_face(part, material, [ct, rings[-1][j], rings[-1][j1]], [nt, vnorms[-1][j], vnorms[-1][j1]])

    def arc_hood(self, part, material, center, u_ax, v_ax, n_ax,
                 r_inner, r_outer, depth_front, depth_back,
                 angle_start_deg, angle_end_deg, segments=24, bevel=0.04):
        """Curved protective visor/hood spanning an arc around n_ax."""
        c = np.asarray(center, dtype=np.float64)
        u = norm(u_ax)
        v = norm(v_ax)
        n = norm(n_ax)
        a0 = math.radians(angle_start_deg)
        a1 = math.radians(angle_end_deg)
        angles = [a0 + (a1 - a0) * i / segments for i in range(segments + 1)]

        def pt(r, d, a):
            return c + u * (r * math.cos(a)) + v * (r * math.sin(a)) + n * d

        def rad_dir(a):
            return norm(u * math.cos(a) + v * math.sin(a))

        def depths(i):
            t = i / segments
            end_fade = math.sin(math.pi * t) ** 0.35
            df = depth_back + (depth_front - depth_back) * (0.28 + 0.72 * end_fade)
            return depth_back, df

        for i in range(segments):
            ang0, ang1 = angles[i], angles[i + 1]
            b0, f0 = depths(i)
            b1, f1 = depths(i + 1)
            r0, r1 = rad_dir(ang0), rad_dir(ang1)
            f_in0 = f0 - bevel
            f_in1 = f1 - bevel

            self.add_face(part, material,
                          [pt(r_outer, b0, ang0), pt(r_outer, b1, ang1),
                           pt(r_outer, f_in1, ang1), pt(r_outer, f_in0, ang0)],
                          [r0, r1, r1, r0])
            self.add_face(part, material,
                          [pt(r_outer, f_in0, ang0), pt(r_outer, f_in1, ang1),
                           pt(r_outer - bevel, f0, ang1), pt(r_outer - bevel, f0, ang0)],
                          [norm(r0 + n), norm(r1 + n), norm(r1 + n), norm(r0 + n)])
            self.add_face(part, material,
                          [pt(r_outer - bevel, f0, ang0), pt(r_outer - bevel, f0, ang1),
                           pt(r_inner + bevel * 0.5, f0, ang1), pt(r_inner + bevel * 0.5, f0, ang0)],
                          [n] * 4)
            self.add_face(part, material,
                          [pt(r_inner + bevel * 0.5, f0, ang0), pt(r_inner + bevel * 0.5, f0, ang1),
                           pt(r_inner, f_in1, ang1), pt(r_inner, f_in0, ang0)],
                          [norm(-r0 + n), norm(-r1 + n), norm(-r1 + n), norm(-r0 + n)])
            self.add_face(part, material,
                          [pt(r_inner, f_in0, ang0), pt(r_inner, f_in1, ang1),
                           pt(r_inner, b1, ang1), pt(r_inner, b0, ang0)],
                          [-r0, -r1, -r1, -r0])

        for idx, sign in ((0, -1.0), (segments, 1.0)):
            ang = angles[idx]
            b, f = depths(idx)
            tan = norm(-u * math.sin(ang) + v * math.cos(ang)) * sign
            self.add_face(part, material,
                          [pt(r_inner, b, ang), pt(r_outer, b, ang),
                           pt(r_outer - bevel, f, ang), pt(r_inner + bevel * 0.5, f, ang)],
                          [tan] * 4)

    # -- composite details -------------------------------------------------
    def screw(self, part, center, normal, radius, height=0.075, material="steel",
              slot_material="dark", slot_angle=24.0):
        center = np.asarray(center, dtype=np.float64)
        u, v, n = basis_from_normal(normal)
        profile = [(radius, 0.0), (radius * .98, height * .18),
                   (radius * .88, height * .42), (radius * .68, height * .68),
                   (radius * .40, height * .88), (radius * .01, height)]
        self.lathe(part, material, center, n, profile, segments=12, cap_top=True)
        # slot: a shallow dark bar across the dome
        ang = math.radians(slot_angle)
        du = u * math.cos(ang) + v * math.sin(ang)
        dv = -u * math.sin(ang) + v * math.cos(ang)
        depth = max(0.012, height * .24)
        slot_center = center + n * (height * .86)
        self.box(part + " slot", slot_material, slot_center,
                 (radius * .72, 0.018, depth), (du, dv, n))

    def led(self, part, center, normal, radius, uv_fn):
        center = np.asarray(center, dtype=np.float64)
        _, _, n = basis_from_normal(normal)
        self.disk(part + " rim", "dark", center, n, radius * 1.35, 20)
        self.disk_uv(part, "details", center + n * 0.002, n, radius, uv_fn, 20)

    def perforated_plate(self, part, center, width, height, z_front, z_back,
                         hole_radius, nx, ny, frame_material="steel",
                         hole_material="dark", bulge=0.0, segments=12):
        cx, cy = center
        sx, sy = width / nx, height / ny
        per_side = max(1, segments // 4)
        segments = per_side * 4
        # Shared global sample lines: neighbouring cells use the exact same
        # floats, so no hairline cracks open along the cell boundaries.
        xs = np.linspace(cx - width * .5, cx + width * .5, nx * per_side + 1)
        ys = np.linspace(cy - height * .5, cy + height * .5, ny * per_side + 1)

        def surf(x, y):
            t = (1.0 - ((x - cx) / (width * .5)) ** 2) * \
                (1.0 - ((y - cy) / (height * .5)) ** 2)
            return z_front + bulge * max(0.0, t)

        for ix in range(nx):
            for iy in range(ny):
                x0, x1 = xs[ix * per_side], xs[(ix + 1) * per_side]
                y0, y1 = ys[iy * per_side], ys[(iy + 1) * per_side]
                hx, hy = (x0 + x1) * .5, (y0 + y1) * .5
                outer = []
                for k in range(per_side):
                    outer.append((xs[ix * per_side + k], y0))
                for k in range(per_side):
                    outer.append((x1, ys[iy * per_side + k]))
                for k in range(per_side):
                    outer.append((xs[(ix + 1) * per_side - k], y1))
                for k in range(per_side):
                    outer.append((x0, ys[(iy + 1) * per_side - k]))
                outer3 = [(x, y, surf(x, y)) for x, y in outer]
                inner = []
                for k in range(segments):
                    a = -3.0 * math.pi / 4.0 + TAU * k / segments
                    x = hx + hole_radius * math.cos(a)
                    y = hy + hole_radius * math.sin(a)
                    inner.append((x, y, surf(hx, hy) - 0.012))
                for k in range(len(outer)):
                    k1 = (k + 1) % len(outer)
                    self.add_face(part, frame_material,
                                  [outer3[k], outer3[k1], inner[k1], inner[k]],
                                  [np.array([0.0, 0.0, 1.0])] * 4)
                for k in range(segments):
                    k1 = (k + 1) % segments
                    a = hx + hole_radius * math.cos(TAU * (k + .5) / segments)
                    b = hy + hole_radius * math.sin(TAU * (k + .5) / segments)
                    inward = norm(np.array([hx - a, hy - b, 0.0]))
                    self.add_face(part + " hole", hole_material,
                                  [inner[k], inner[k1],
                                   (inner[k1][0], inner[k1][1], z_back),
                                   (inner[k][0], inner[k][1], z_back)],
                                  [inward] * 4)
        # dark backing, one large quad behind all holes
        self.add_face(part + " backing", hole_material,
                      [(cx - width * .5, cy - height * .5, z_back),
                       (cx + width * .5, cy - height * .5, z_back),
                       (cx + width * .5, cy + height * .5, z_back),
                       (cx - width * .5, cy + height * .5, z_back)],
                      [np.array([0.0, 0.0, 1.0])] * 4)

    # -- baked colours -----------------------------------------------------
    def finalize_colors(self, samples=3, ao_radius=0.80, ao_strength=0.16,
                        edge_radius=0.55):
        pts = []
        nrms = []
        for face in self.faces:
            n = len(face.points)
            for i in range(samples):
                for j in range(samples):
                    u = (i + 0.5) / samples
                    v = (j + 0.5) / samples
                    if n == 3:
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
            dist, idx = tree.query(p, k=18, distance_upper_bound=ao_radius)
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
            w = cos_v * facing / (dst * dst + 0.02)
            ao = float(np.clip(w.sum() * ao_strength, 0.0, 0.92))
            edge = float(np.clip(np.mean(1.0 - qn @ n) * 2.4, 0.0, 1.0))
            cache[key] = (ao, edge)
            return cache[key]

        for face in self.faces:
            for i, (p, n) in enumerate(zip(face.points, face.normals)):
                face.color = None

        colors = {}
        flat_groups = {}
        for index, face in enumerate(self.faces):
            face_colors = []
            for p, n in zip(face.points, face.normals):
                key = (round(float(p[0]), 4), round(float(p[1]), 4), round(float(p[2]), 4),
                       round(float(n[0]), 3), round(float(n[1]), 3), round(float(n[2]), 3))
                if key not in colors:
                    ao, edge = lookup(p, n)
                    colors[key] = color_for(face.material, p, n, ao, edge)
                face_colors.append(colors[key])
            face.colors = np.asarray(face_colors)
            if len(face.points) == 3 and np.allclose(face.normals, face.normals[0], atol=1e-5):
                n = face.normals[0]
                key = (face.part, face.material,
                       round(float(n[0]), 3), round(float(n[1]), 3), round(float(n[2]), 3),
                       round(float(face.points[:, 2].mean()), 2))
                flat_groups.setdefault(key, []).append(index)

        # A flat fan cap must read as one painted panel, not as a patchwork of
        # triangles.  Give every triangle of the same cap one shared tint.
        for indices in flat_groups.values():
            if len(indices) < 2:
                continue
            mean = np.mean([self.faces[i].colors for i in indices], axis=(0, 1))
            for i in indices:
                self.faces[i].colors[:] = mean

    def cull_inside(self, sdf, margin=0.008):
        """Drop faces fully inside an opaque volume (e.g. the cast body)."""
        kept = []
        for face in self.faces:
            values = [float(sdf(p)) for p in face.points]
            if max(values) < -margin:
                continue
            kept.append(face)
        self.faces = kept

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

    # -- export ------------------------------------------------------------
    def export(self, obj_path: Path, mtl_path: Path, model_json: Path,
               mtl_materials: dict[str, str], display: dict,
               model_id: str):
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
            for p, uv, n, c in zip(face.points, face.uvs, face.normals,
                                   getattr(face, "colors", np.ones((len(face.points), 3)))):
                pi = index(pos_map, p / 16.0, positions, 6)
                ui = index(uv_map, uv, uvs, 6)
                ni = index(nrm_map, n, normals, 5)
                ci = index(col_map, c, colors, 4)
                ids.append(f"{pi}/{ui}/{ni}/{ci}")
            face_lines.append("f " + " ".join(ids))

        lines = [f"mtllib {mtl_path.name}", "# Project Y high-poly Pisklya P-01"]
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

        mtl = ["# Project Y high-poly Pisklya P-01"]
        for name, texture in mtl_materials.items():
            mtl.extend([f"newmtl {name}", "Kd 1 1 1", "Ka 0 0 0",
                        f"map_Kd {texture}", ""])
        mtl_path.write_text("\n".join(mtl), encoding="utf-8")

        model = {
            "loader": "forge:obj",
            "model": f"examplemod:models/item/{model_id}.obj",
            "flip_v": True,
            "automatic_culling": False,
            "shade_quads": True,
            "render_type": "minecraft:cutout",
            "textures": {"particle": f"examplemod:item/{model_id}/shell"},
            "display": display,
        }
        model_json.write_text(json.dumps(model, ensure_ascii=False, indent=2) + "\n",
                              encoding="utf-8")


# ---------------------------------------------------------------------------
# baked material colour
# ---------------------------------------------------------------------------


def color_for(material, p, n, ao, edge):
    p = np.asarray(p, dtype=np.float64)
    n = np.asarray(n, dtype=np.float64)
    ao = float(np.clip(ao, 0.0, 1.0))
    edge = float(np.clip(edge, 0.0, 1.0))
    tone = float(fbm_3d(p[None, :], 0.42, 1201, 3)[0])
    fine = float(fbm_3d(p[None, :], 2.7, 1213, 2)[0])
    wear_noise = float(fbm_3d(p[None, :], 1.4, 1217, 3)[0])
    wear = smoothstep(0.30, 0.78, edge) * (0.35 + 0.55 * wear_noise)
    shade = 1.0 - 0.62 * ao

    if material == "shell":
        col = np.array(lerp(np.array([0.205, 0.235, 0.128]),
                            np.array([0.365, 0.390, 0.205]), tone))
        dust = smoothstep(0.35, 0.0, (p[1] - 1.9) / 11.0) * max(0.0, n[1]) * (0.35 + 0.65 * tone)
        col = lerp(col, np.array([0.34, 0.31, 0.21]), dust * 0.30)
        col = lerp(col, np.array([0.55, 0.55, 0.49]), wear * 0.55)
    elif material == "shell_dark":
        col = np.array(lerp(np.array([0.115, 0.135, 0.072]),
                            np.array([0.215, 0.235, 0.132]), tone))
        col = lerp(col, np.array([0.42, 0.42, 0.37]), wear * 0.40)
    elif material == "rubber":
        col = np.array(lerp(np.array([0.045, 0.050, 0.046]),
                            np.array([0.090, 0.095, 0.088]), tone))
        col = lerp(col, np.array([0.20, 0.19, 0.17]), wear * 0.16)
    elif material == "steel":
        col = np.array(lerp(np.array([0.40, 0.435, 0.455]),
                            np.array([0.61, 0.635, 0.650]), tone))
        col = lerp(col, np.array([0.80, 0.815, 0.82]), wear * 0.42)
    elif material == "steel_dark":
        col = np.array(lerp(np.array([0.235, 0.255, 0.265]),
                            np.array([0.405, 0.425, 0.435]), tone))
        col = lerp(col, np.array([0.62, 0.64, 0.65]), wear * 0.30)
    elif material == "gunmetal":
        col = np.array(lerp(np.array([0.085, 0.095, 0.105]),
                            np.array([0.150, 0.162, 0.174]), tone))
        col = lerp(col, np.array([0.44, 0.47, 0.50]), wear * 0.32)
    elif material == "slate":
        col = np.array(lerp(np.array([0.185, 0.215, 0.228]),
                            np.array([0.285, 0.320, 0.338]), tone))
        dust = smoothstep(0.35, 0.0, (p[1] - 1.9) / 11.0) * max(0.0, n[1]) * (0.35 + 0.65 * tone)
        col = lerp(col, np.array([0.28, 0.29, 0.27]), dust * 0.22)
        col = lerp(col, np.array([0.52, 0.55, 0.57]), wear * 0.48)
    elif material == "slate_dark":
        col = np.array(lerp(np.array([0.095, 0.110, 0.120]),
                            np.array([0.155, 0.175, 0.185]), tone))
        col = lerp(col, np.array([0.38, 0.40, 0.42]), wear * 0.35)
    elif material == "copper":
        col = np.array(lerp(np.array([0.42, 0.22, 0.12]),
                            np.array([0.66, 0.37, 0.20]), tone))
        col = lerp(col, np.array([0.84, 0.58, 0.34]), wear * 0.35)
    elif material == "brass":
        col = np.array(lerp(np.array([0.38, 0.285, 0.115]),
                            np.array([0.63, 0.500, 0.215]), tone))
        patina = smoothstep(0.62, 0.35, tone) * (0.35 + 0.65 * fine)
        col = lerp(col, np.array([0.24, 0.34, 0.22]), patina * 0.38)
        col = lerp(col, np.array([0.80, 0.66, 0.33]), wear * 0.34)
    elif material == "dark":
        col = np.array(lerp(np.array([0.028, 0.031, 0.029]),
                            np.array([0.062, 0.066, 0.061]), tone))
    elif material == "lens":
        col = np.array([1.0, 0.96, 0.86])
        shade = 1.0 - 0.18 * ao
    elif material == "details":
        col = np.array([1.0, 1.0, 1.0])
        shade = 1.0 - 0.30 * ao
    else:
        col = np.array([1.0, 1.0, 1.0])
    return np.clip(col * shade, 0.0, 1.0)
