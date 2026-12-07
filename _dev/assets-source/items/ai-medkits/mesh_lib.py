"""Procedural mesh toolkit for high-poly AI-2 medkits (Field, Army, Scientific).

Authored in Minecraft model units (0..16), exported in block-space (0..1)
for Forge's OBJ loader with normals, UVs and baked AO + wear vertex colours.
"""

from __future__ import annotations

import math
from dataclasses import dataclass, field
from pathlib import Path

import numpy as np
from scipy.spatial import cKDTree

TAU = math.tau

UV_BOUNDS = {
    "x": (1.0, 15.0),
    "y": (5.5, 9.8),
    "z": (3.0, 13.0),
}


def norm(v):
    v = np.asarray(v, dtype=np.float64)
    length = np.linalg.norm(v)
    return v / length if length > 1e-12 else v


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
    amp = 1.0
    weight = 0.0
    for octave in range(octaves):
        total += value_noise_3d(points, base_frequency * (1 << octave),
                                seed + octave * 977) * amp
        weight += amp
        amp *= gain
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

    def perimeter(self, w, h, r, segments=6):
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
              segments=6, cap_back=True, cap_front=True):
        """Extruded rounded rectangle along axis (0=X, 1=Y, 2=Z).
        axis=0: w=Y, h=Z; axis=1: w=Z, h=X; axis=2: w=X, h=Y.
        """
        center = np.asarray(center, dtype=np.float64)
        axes = [np.array([1.0, 0.0, 0.0]), np.array([0.0, 1.0, 0.0]), np.array([0.0, 0.0, 1.0])]
        n = axes[axis]
        u = axes[(axis + 1) % 3]
        v = axes[(axis + 2) % 3]

        outer = self.perimeter(w, h, r, segments)
        inner = self.perimeter(max(0.04, w - 2 * bevel), max(0.04, h - 2 * bevel),
                               max(0.01, r - bevel), segments) if bevel > 1e-6 else outer
        z0, z1 = (0.0, length) if length >= 0 else (length, 0.0)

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
                nrms = [n0[i], n0[j], n1[j], n1[i]]
                if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), np.mean(nrms, axis=0)) < 0:
                    pts, nrms = pts[::-1], nrms[::-1]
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

    def rounded_tray(self, part, material, cx, cz, y_bottom, y_top,
                     w_out, h_out, r_out, w_in, h_in, r_in, y_floor,
                     bevel_bot=0.14, rim_step_y=None, rim_step_inset=0.0, segments=6):
        """Molded hollow rounded rectangular case / tray with chamfered base, inner cavity, and optional lid lip."""
        # Note: in XZ plane, u=(0,0,1)=Z, v=(1,0,0)=X, so perimeter(h_z, w_x) gives (dz, dx)
        def loop_pts(w_x, h_z, r, y):
            p2 = self.perimeter(h_z, w_x, r, segments)
            return [np.array([cx + dx, y, cz + dz]) for dz, dx in p2]

        def loop_norms(w_x, h_z, r, inward=False):
            p2 = self.perimeter(h_z, w_x, r, segments)
            m = len(p2)
            out = []
            for i in range(m):
                a, b = p2[(i - 1) % m], p2[(i + 1) % m]
                dz, dx = b[0] - a[0], b[1] - a[1]
                # Outward normal in XZ
                n = norm(np.array([-dz, 0.0, dx]))
                if np.dot(n, np.array([p2[i][1], 0.0, p2[i][0]])) < 0:
                    n = -n
                out.append(-n if inward else n)
            return out

        def stitch(r0, n0, r1, n1):
            m = len(r0)
            for i in range(m):
                j = (i + 1) % m
                pts = [r0[i], r0[j], r1[j], r1[i]]
                nrm = [n0[i], n0[j], n1[j], n1[i]]
                if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), np.mean(nrm, axis=0)) < 0:
                    pts, nrm = pts[::-1], nrm[::-1]
                self.add_face(part, material, pts, nrm)

        n_out = loop_norms(w_out, h_out, r_out, inward=False)
        n_in = loop_norms(w_in, h_in, r_in, inward=True)

        # Bottom flat cap
        bot_l = loop_pts(w_out - 2 * bevel_bot, h_out - 2 * bevel_bot, max(0.05, r_out - bevel_bot), y_bottom)
        bot_c = np.array([cx, y_bottom, cz])
        down = np.array([0.0, -1.0, 0.0])
        for i in range(len(bot_l)):
            j = (i + 1) % len(bot_l)
            pts = [bot_c, bot_l[i], bot_l[j]]
            if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), down) < 0:
                pts = [bot_c, bot_l[j], bot_l[i]]
            self.add_face(part, material, pts, [down] * 3)

        # Outer bottom chamfer -> outer wall
        yb = y_bottom + bevel_bot
        wall_bot = loop_pts(w_out, h_out, r_out, yb)
        stitch(bot_l, [norm(n + down) for n in n_out], wall_bot, n_out)

        if rim_step_y is not None and rim_step_inset > 1e-5:
            wall_mid = loop_pts(w_out, h_out, r_out, rim_step_y)
            stitch(wall_bot, n_out, wall_mid, n_out)
            lip_bot = loop_pts(w_out - 2 * rim_step_inset, h_out - 2 * rim_step_inset,
                               max(0.05, r_out - rim_step_inset), rim_step_y)
            up = np.array([0.0, 1.0, 0.0])
            stitch(wall_mid, [up] * len(wall_mid), lip_bot, [up] * len(lip_bot))
            lip_top = loop_pts(w_out - 2 * rim_step_inset, h_out - 2 * rim_step_inset,
                               max(0.05, r_out - rim_step_inset), y_top)
            stitch(lip_bot, n_out, lip_top, n_out)
            top_outer = lip_top
        else:
            top_outer = loop_pts(w_out, h_out, r_out, y_top)
            stitch(wall_bot, n_out, top_outer, n_out)

        # Top rim ring -> inner wall -> floor
        top_inner = loop_pts(w_in, h_in, r_in, y_top)
        up = np.array([0.0, 1.0, 0.0])
        stitch(top_outer, [up] * len(top_outer), top_inner, [up] * len(top_inner))

        floor_ring = loop_pts(w_in, h_in, r_in, y_floor)
        stitch(top_inner, n_in, floor_ring, n_in)

        floor_c = np.array([cx, y_floor, cz])
        for i in range(len(floor_ring)):
            j = (i + 1) % len(floor_ring)
            pts = [floor_c, floor_ring[i], floor_ring[j]]
            if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), up) < 0:
                pts = [floor_c, floor_ring[j], floor_ring[i]]
            self.add_face(part, material, pts, [up] * 3)

    def rounded_lid_shell(self, part, material, cx, cz, y_bottom, y_top,
                          w_out, h_out, r_out, w_in, h_in, r_in, y_ceil,
                          bevel_top=0.18, recess_inset=0.85, recess_depth=0.05, segments=6):
        """Molded clamshell lid with outer bevel, recessed top label frame, and hollow interior."""
        def loop_pts(w_x, h_z, r, y):
            p2 = self.perimeter(h_z, w_x, r, segments)
            return [np.array([cx + dx, y, cz + dz]) for dz, dx in p2]

        def loop_norms(w_x, h_z, r, inward=False):
            p2 = self.perimeter(h_z, w_x, r, segments)
            m = len(p2)
            out = []
            for i in range(m):
                a, b = p2[(i - 1) % m], p2[(i + 1) % m]
                dz, dx = b[0] - a[0], b[1] - a[1]
                n = norm(np.array([-dz, 0.0, dx]))
                if np.dot(n, np.array([p2[i][1], 0.0, p2[i][0]])) < 0:
                    n = -n
                out.append(-n if inward else n)
            return out

        def stitch(r0, n0, r1, n1):
            m = len(r0)
            for i in range(m):
                j = (i + 1) % m
                pts = [r0[i], r0[j], r1[j], r1[i]]
                nrm = [n0[i], n0[j], n1[j], n1[i]]
                if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), np.mean(nrm, axis=0)) < 0:
                    pts, nrm = pts[::-1], nrm[::-1]
                self.add_face(part, material, pts, nrm)

        n_out = loop_norms(w_out, h_out, r_out, inward=False)
        n_in = loop_norms(w_in, h_in, r_in, inward=True)
        up = np.array([0.0, 1.0, 0.0])
        down = np.array([0.0, -1.0, 0.0])

        # Outer wall up to bevel
        bot_out = loop_pts(w_out, h_out, r_out, y_bottom)
        mid_out = loop_pts(w_out, h_out, r_out, y_top - bevel_top)
        stitch(bot_out, n_out, mid_out, n_out)

        # Top bevel -> outer rim
        rim_w, rim_h, rim_r = w_out - 2 * bevel_top, h_out - 2 * bevel_top, max(0.05, r_out - bevel_top)
        top_rim = loop_pts(rim_w, rim_h, rim_r, y_top)
        stitch(mid_out, n_out, top_rim, [norm(n + up) for n in n_out])

        # Flat top border -> recessed top field
        rec_w = rim_w - 2 * recess_inset
        rec_h = rim_h - 2 * recess_inset
        rec_r = max(0.05, rim_r - recess_inset * 0.7)
        rec_outer = loop_pts(rec_w, rec_h, rec_r, y_top)
        stitch(top_rim, [up] * len(top_rim), rec_outer, [up] * len(rec_outer))

        rec_inner = loop_pts(rec_w - 0.14, rec_h - 0.14, max(0.04, rec_r - 0.07), y_top - recess_depth)
        stitch(rec_outer, [up] * len(rec_outer), rec_inner, [up] * len(rec_inner))

        top_c = np.array([cx, y_top - recess_depth, cz])
        for i in range(len(rec_inner)):
            j = (i + 1) % len(rec_inner)
            pts = [top_c, rec_inner[i], rec_inner[j]]
            if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), up) < 0:
                pts = [top_c, rec_inner[j], rec_inner[i]]
            self.add_face(part, material, pts, [up] * 3)

        # Bottom lip rim -> inner ceiling cavity
        bot_in = loop_pts(w_in, h_in, r_in, y_bottom)
        stitch(bot_out, [down] * len(bot_out), bot_in, [down] * len(bot_in))
        ceil_ring = loop_pts(w_in, h_in, r_in, y_ceil)
        stitch(bot_in, n_in, ceil_ring, n_in)

        ceil_c = np.array([cx, y_ceil, cz])
        for i in range(len(ceil_ring)):
            j = (i + 1) % len(ceil_ring)
            pts = [ceil_c, ceil_ring[i], ceil_ring[j]]
            if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), down) < 0:
                pts = [ceil_c, ceil_ring[j], ceil_ring[i]]
            self.add_face(part, material, pts, [down] * 3)

    def lathe_section(self, part, material, center, axis, profile, segments=24,
                      cap_bottom=False, cap_top=False, squash=(1.0, 1.0)):
        """Revolve a smooth (radius, axial_offset) profile section around axis."""
        center = np.asarray(center, dtype=np.float64)
        u, v, n = basis_from_normal(axis)
        su, sv = squash
        profile = [(float(r), float(z)) for r, z in profile]
        pnorm = []
        for i in range(len(profile)):
            if i == 0:
                dr, dz = profile[1][0] - profile[0][0], profile[1][1] - profile[0][1]
            elif i == len(profile) - 1:
                dr, dz = profile[-1][0] - profile[-2][0], profile[-1][1] - profile[-2][1]
            else:
                dr, dz = profile[i + 1][0] - profile[i - 1][0], profile[i + 1][1] - profile[i - 1][1]
            nr, nz = dz, -dr
            ln = math.hypot(nr, nz)
            pnorm.append((nr / ln, nz / ln) if ln > 1e-9 else (1.0, 0.0))

        def pt_at(i, theta):
            r, z = profile[i]
            return center + u * (r * su * math.cos(theta)) + v * (r * sv * math.sin(theta)) + n * z

        def nm_at(i, theta):
            nr, nz = pnorm[i]
            return norm(u * (nr * math.cos(theta) / max(su, 1e-3)) + v * (nr * math.sin(theta) / max(sv, 1e-3)) + n * nz)

        for i in range(len(profile) - 1):
            for j in range(segments):
                a0, a1 = TAU * j / segments, TAU * (j + 1) / segments
                pts = [pt_at(i, a0), pt_at(i, a1), pt_at(i + 1, a1), pt_at(i + 1, a0)]
                nrm = [nm_at(i, a0), nm_at(i, a1), nm_at(i + 1, a1), nm_at(i + 1, a0)]
                if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), np.mean(nrm, axis=0)) < 0:
                    pts, nrm = pts[::-1], nrm[::-1]
                self.add_face(part, material, pts, nrm)

        if cap_bottom and profile[0][0] > 1e-6:
            c0 = center + n * profile[0][1]
            ring = [pt_at(0, TAU * j / segments) for j in range(segments)]
            for j in range(segments):
                k = (j + 1) % segments
                pts = [c0, ring[k], ring[j]]
                if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), -n) < 0:
                    pts = [c0, ring[j], ring[k]]
                self.add_face(part, material, pts, [-n] * 3)
        if cap_top and profile[-1][0] > 1e-6:
            c1 = center + n * profile[-1][1]
            ring = [pt_at(-1, TAU * j / segments) for j in range(segments)]
            for j in range(segments):
                k = (j + 1) % segments
                pts = [c1, ring[j], ring[k]]
                if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), n) < 0:
                    pts = [c1, ring[k], ring[j]]
                self.add_face(part, material, pts, [n] * 3)

    def lathe_multi(self, part, material, center, axis, sections, segments=24,
                    cap_bottom=False, cap_top=False, squash=(1.0, 1.0)):
        for idx, sec in enumerate(sections):
            self.lathe_section(
                part, material, center, axis, sec, segments=segments,
                cap_bottom=(cap_bottom and idx == 0),
                cap_top=(cap_top and idx == len(sections) - 1),
                squash=squash,
            )

    def tube(self, part, material, path, radius, sides=10, cap=True):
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
            for idx, sign in ((0, -1.0), (-1, 1.0)):
                c = pts[idx]
                rn = tangents[idx] * sign
                ring = rings[idx][0]
                for j in range(sides):
                    k = (j + 1) % sides
                    tri = [c, ring[j], ring[k]]
                    if np.dot(np.cross(tri[1] - tri[0], tri[2] - tri[0]), rn) < 0:
                        tri = [c, ring[k], ring[j]]
                    self.add_face(part, material, tri, [rn] * 3)

    def pouch(self, part, material, center, width_x, depth_z, height_y, bulge=0.38, nx=8, nz=8):
        """Pillow-shaped sterile packet with pinched heat-sealed edges and subtle surface."""
        cx, y0, cz = center
        xs = np.linspace(-width_x * 0.5, width_x * 0.5, nx + 1)
        zs = np.linspace(-depth_z * 0.5, depth_z * 0.5, nz + 1)

        def eval_pt(ix, iz, top=True):
            fx = xs[ix] / (width_x * 0.5)
            fz = zs[iz] / (depth_z * 0.5)
            pillow = max(0.0, 1.0 - fx * fx) * max(0.0, 1.0 - fz * fz)
            # Pinch edges flat into sealed margin
            if top:
                y = y0 + height_y * 0.14 + bulge * (pillow ** 0.72)
            else:
                y = y0
            return np.array([cx + xs[ix], y, cz + zs[iz]])

        top_pts = [[eval_pt(i, j, True) for j in range(nz + 1)] for i in range(nx + 1)]
        bot_pts = [[eval_pt(i, j, False) for j in range(nz + 1)] for i in range(nx + 1)]

        def grid_norm(grid, i, j, flip=False):
            i0, i1 = max(0, i - 1), min(nx, i + 1)
            j0, j1 = max(0, j - 1), min(nz, j + 1)
            dx = grid[i1][j] - grid[i0][j]
            dz = grid[i][j1] - grid[i][j0]
            n = norm(np.cross(dz, dx))
            if (n[1] < 0 and not flip) or (n[1] > 0 and flip):
                n = -n
            return n

        for i in range(nx):
            for j in range(nz):
                q = [top_pts[i][j], top_pts[i + 1][j], top_pts[i + 1][j + 1], top_pts[i][j + 1]]
                n = [grid_norm(top_pts, i, j), grid_norm(top_pts, i + 1, j),
                     grid_norm(top_pts, i + 1, j + 1), grid_norm(top_pts, i, j + 1)]
                if np.dot(np.cross(q[1] - q[0], q[2] - q[0]), np.mean(n, axis=0)) < 0:
                    q, n = q[::-1], n[::-1]
                self.add_face(part, material, q, n)

                qb = [bot_pts[i][j], bot_pts[i][j + 1], bot_pts[i + 1][j + 1], bot_pts[i + 1][j]]
                nb = [np.array([0.0, -1.0, 0.0])] * 4
                self.add_face(part, material, qb, nb)

        # Side seal strips
        for i in range(nx):
            for j_edge, nrm in ((0, [0, 0, -1]), (nz, [0, 0, 1])):
                q = [bot_pts[i][j_edge], bot_pts[i + 1][j_edge], top_pts[i + 1][j_edge], top_pts[i][j_edge]]
                if np.dot(np.cross(q[1] - q[0], q[2] - q[0]), nrm) < 0:
                    q = q[::-1]
                self.add_face(part, material, q, [np.array(nrm, dtype=np.float64)] * 4)
        for j in range(nz):
            for i_edge, nrm in ((0, [-1, 0, 0]), (nx, [1, 0, 0])):
                q = [bot_pts[i_edge][j], bot_pts[i_edge][j + 1], top_pts[i_edge][j + 1], top_pts[i_edge][j]]
                if np.dot(np.cross(q[1] - q[0], q[2] - q[0]), nrm) < 0:
                    q = q[::-1]
                self.add_face(part, material, q, [np.array(nrm, dtype=np.float64)] * 4)

    def label(self, part, material, center, normal, width, height, uv_rect, up=(0.0, 0.0, 1.0)):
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
        t0, t1 = 1.0 - v1, 1.0 - v0
        uvs = [np.array([u0, t0]), np.array([u1, t0]), np.array([u1, t1]), np.array([u0, t1])]
        pts = [p0, p1, p2, p3]
        if np.dot(np.cross(pts[1] - pts[0], pts[2] - pts[0]), n) < 0:
            pts, uvs = pts[::-1], uvs[::-1]
        self.add_face(part, material, pts, [n] * 4, uvs)

    def finalize_colors(self, palette: dict, samples=3, ao_radius=0.65, ao_strength=0.14):
        pts, nrms = [], []
        for face in self.faces:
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
            w = cos_v * facing / (dst * dst + 0.022)
            ao = float(np.clip(w.sum() * ao_strength, 0.0, 0.85))
            edge = float(np.clip(np.mean(1.0 - qn @ n) * 2.1, 0.0, 1.0))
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
                    colors[key] = color_for(face.material, palette, p, n, ao, edge)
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
        seen_objs = {}
        for face in self.faces:
            if face.part != current_part:
                base_name = face.part.replace(' ', '_')
                count = seen_objs.get(base_name, 0) + 1
                seen_objs[base_name] = count
                obj_name = base_name if count == 1 else f"{base_name}_{count}"
                face_lines.append(f"o {obj_name}")
                current_part = face.part
                current_mat = None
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

        lines = [f"mtllib {mtl_path.name}", "# Project Y AI-2 Medkit"]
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

        mtl = ["# Project Y AI-2 Medkit"]
        for name, texture in mtl_materials.items():
            mtl.extend([f"newmtl {name}", "Kd 1 1 1", "Ka 0 0 0",
                        f"map_Kd {texture}", ""])
        mtl_path.write_text("\n".join(mtl), encoding="utf-8")


def color_for(material, palette, p, n, ao, edge):
    p = np.asarray(p, dtype=np.float64)
    ao = float(np.clip(ao, 0.0, 1.0))
    edge = float(np.clip(edge, 0.0, 1.0))
    tone = float(fbm_3d(p[None, :], 0.45, 3201, 3)[0])
    wear_noise = float(fbm_3d(p[None, :], 1.6, 3217, 3)[0])
    wear = smoothstep(0.32, 0.78, edge) * (0.28 + 0.48 * wear_noise)
    shade = 1.0 - 0.50 * ao

    base = np.asarray(palette.get(material, (0.85, 0.85, 0.85)), dtype=np.float64)
    if material in ("case", "lid", "rim"):
        col = base * (0.88 + 0.20 * tone)
        # Light sun-bleached/scuffed polymer edge highlight
        edge_hi = np.clip(base * 1.32 + 0.14, 0.0, 0.92)
        col = lerp(col, edge_hi, wear * 0.42)
    elif material == "tray":
        col = base * (0.90 + 0.16 * tone)
        col = lerp(col, np.array([0.80, 0.78, 0.72]), wear * 0.22)
    elif material in ("can_cream", "can_red", "can_olive", "can_amber", "can_blue"):
        col = base * (0.90 + 0.16 * tone)
        col = lerp(col, np.clip(base * 1.25 + 0.10, 0.0, 0.92), wear * 0.25)
    elif material == "foil":
        col = np.array(lerp(np.array([0.62, 0.65, 0.67]), np.array([0.80, 0.83, 0.85]), tone))
        col = lerp(col, np.array([0.92, 0.94, 0.95]), wear * 0.35)
    elif material == "metal":
        col = np.array(lerp(np.array([0.52, 0.55, 0.57]), np.array([0.74, 0.77, 0.79]), tone))
        col = lerp(col, np.array([0.88, 0.90, 0.92]), wear * 0.38)
    elif material == "glass":
        col = np.array(lerp(np.array([0.36, 0.24, 0.12]), np.array([0.52, 0.36, 0.18]), tone))
        shade = 1.0 - 0.15 * ao
    elif material == "packet":
        col = np.array(lerp(np.array([0.76, 0.73, 0.64]), np.array([0.86, 0.83, 0.74]), tone))
        shade = 1.0 - 0.30 * ao
    elif material == "details":
        col = np.array([0.97, 0.96, 0.93])
        shade = 1.0 - 0.22 * ao
    else:
        col = base
    return np.clip(col * shade, 0.0, 1.0)
