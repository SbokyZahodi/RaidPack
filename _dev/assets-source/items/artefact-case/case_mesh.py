"""Procedural mesh toolkit for the K-04 shielded artefact containment case.

Authored in Minecraft model units (0..16), exported in block-space (0..1)
for Forge's OBJ loader with normals, UVs, and baked AO + edge-wear vertex colours.
"""
from __future__ import annotations

import math
from dataclasses import dataclass, field
from pathlib import Path

import numpy as np
from scipy.spatial import cKDTree

TAU = math.tau

UV_BOUNDS = {
    "x": (1.2, 14.8),
    "y": (1.5, 14.2),
    "z": (2.6, 13.4),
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

    def lathe_section(self, part, material, center, axis, profile, segments=20,
                      cap_bottom=False, cap_top=False, squash=(1.0, 1.0)):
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

    def label(self, part, material, center, normal, width, height, uv_rect, up=(0.0, 1.0, 0.0)):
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

    def finalize_colors(self, unstable=False, samples=3, ao_radius=0.85, ao_strength=0.12):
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
            w = cos_v * facing / (dst * dst + 0.028)
            ao = float(np.clip(w.sum() * ao_strength, 0.0, 0.78))
            edge = float(np.clip(np.mean(1.0 - qn @ n) * 2.0, 0.0, 1.0))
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
                    colors[key] = color_for(face.material, p, n, ao, edge, unstable)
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
                base_name = face.part.replace(" ", "_")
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

        lines = [f"mtllib {mtl_path.name}", "# Project Y K-04 Shielded Artefact Case"]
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

        mtl = ["# Project Y K-04 Shielded Artefact Case"]
        for name, texture in mtl_materials.items():
            mtl.extend([f"newmtl {name}", "Kd 1 1 1", "Ka 0 0 0",
                        f"map_Kd {texture}", ""])
        mtl_path.write_text("\n".join(mtl), encoding="utf-8")


def color_for(material, p, n, ao, edge, unstable):
    p = np.asarray(p, dtype=np.float64)
    ao = float(np.clip(ao, 0.0, 1.0))
    edge = float(np.clip(edge, 0.0, 1.0))
    tone = float(fbm_3d(p[None, :], 0.42, 4101, 3)[0])
    wear_noise = float(fbm_3d(p[None, :], 1.8, 4119, 3)[0])
    wear = smoothstep(0.32, 0.78, edge) * (0.30 + 0.50 * wear_noise)
    shade = 1.0 - 0.46 * ao

    if material == "olive_armor":
        col = np.array([0.92, 0.94, 0.90]) * (0.90 + 0.16 * tone)
        col = lerp(col, np.array([0.82, 0.85, 0.83]), wear * 0.45)
    elif material == "rubber":
        col = np.array([0.88, 0.89, 0.91]) * (0.92 + 0.12 * tone)
        col = lerp(col, np.array([0.96, 0.97, 0.98]), wear * 0.25)
    elif material == "steel":
        col = np.array([0.88, 0.90, 0.92]) * (0.90 + 0.16 * tone)
        col = lerp(col, np.array([1.0, 1.0, 1.0]), wear * 0.35)
    elif material == "dark_steel":
        col = np.array([0.62, 0.65, 0.67]) * (0.90 + 0.16 * tone)
        col = lerp(col, np.array([0.86, 0.88, 0.90]), wear * 0.32)
    elif material == "details":
        col = np.array([0.98, 0.98, 0.96])
        shade = 1.0 - 0.18 * ao
    elif material == "glow":
        # Warm glowing seam leak on damaged container.
        return np.array([1.0, 0.95, 0.82])
    else:
        col = np.array([0.9, 0.9, 0.9])

    if unstable and material != "details":
        # Soot & scorch bloom around the breached front-right gasket (X > 9.5, Z < 8.5, Y ~ 8.8).
        breach = np.array([12.6, 8.95, 3.25])
        dist = float(np.linalg.norm(p - breach))
        scorch = math.exp(-(dist / 2.6) ** 2) * (0.45 + 0.35 * tone)
        col = lerp(col, np.array([0.18, 0.15, 0.13]), float(np.clip(scorch * 0.72, 0.0, 0.72)))
        # Warm glow bounce right next to the split seam.
        seam_dist = float(np.linalg.norm(p - np.array([12.2, 8.95, 3.15])))
        glow_spill = math.exp(-(seam_dist / 1.35) ** 2) * 0.45
        col = lerp(col, np.array([0.98, 0.58, 0.18]), float(np.clip(glow_spill, 0.0, 0.45)))

    return np.clip(col * shade, 0.0, 1.0)
