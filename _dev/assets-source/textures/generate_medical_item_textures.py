# Temp helper: generates item textures and renders previews of the item models.
# Deleted after the task is finished.
import json, math, os, random
from PIL import Image

TEX_OUT = r"F:\project-y\mods\07-project-y-medical\src\main\resources\assets\examplemod\textures\item"
MODEL_DIR = r"F:\project-y\mods\07-project-y-medical\src\main\resources\assets\examplemod\models\item"
PREV_DIR = os.path.dirname(os.path.abspath(__file__))

rnd = random.Random(42)


def mul(c, k):
    return (max(0, min(255, int(c[0] * k))), max(0, min(255, int(c[1] * k))), max(0, min(255, int(c[2] * k))))


def new_tex(fill=(0, 0, 0, 0)):
    return Image.new("RGBA", (16, 16), fill)


def put(im, x, y, c):
    im.putpixel((x, y), (c[0], c[1], c[2], 255))


def noisy_fill(im, base, spread=0.06, weave=None):
    for y in range(16):
        for x in range(16):
            k = 1 + rnd.uniform(-spread, spread)
            if weave == "checker" and (x + y) % 2 == 0:
                k *= 0.97
            if weave == "speck" and rnd.random() < 0.10:
                k *= 0.93
            if weave == "speck" and rnd.random() < 0.05:
                k *= 1.04
            put(im, x, y, mul(base, k))


# ---------------------------------------------------------------- textures
def t_medkit_case():
    im = new_tex()
    noisy_fill(im, (98, 102, 66), 0.06, "speck")
    for x in range(16):
        put(im, x, 15, mul((98, 102, 66), 0.74))
        put(im, x, 0, mul((98, 102, 66), 1.14))
    im.save(os.path.join(TEX_OUT, "medkit_case.png"))


def t_medkit_lid():
    im = new_tex()
    noisy_fill(im, (118, 122, 82), 0.05, "speck")
    for x in range(16):
        put(im, x, 0, mul((118, 122, 82), 1.12))
        put(im, x, 14, mul((118, 122, 82), 0.82))
        put(im, x, 15, (58, 61, 42))
    im.save(os.path.join(TEX_OUT, "medkit_lid.png"))


def t_medkit_strap():
    im = new_tex()
    noisy_fill(im, (72, 74, 54), 0.04)
    for y in range(16):
        put(im, 2, y, (88, 90, 66))
        put(im, 13, y, (52, 54, 40))
    for y in (0, 15):
        for x in range(16):
            if x % 4 < 2:
                put(im, x, y, (94, 96, 70))
    im.save(os.path.join(TEX_OUT, "medkit_strap.png"))


def t_medkit_metal():
    im = new_tex()
    noisy_fill(im, (190, 192, 198), 0.03)
    for i in range(16):
        put(im, i, 0, (150, 152, 158))
        put(im, i, 15, (134, 136, 142))
        put(im, 0, i, (150, 152, 158))
        put(im, 15, i, (134, 136, 142))
    for x in (2, 3):
        for y in (2, 3):
            put(im, x, y, (220, 222, 227))
    for x, y in ((1, 13), (14, 2), (14, 13), (7, 7), (8, 7), (7, 8), (8, 8)):
        put(im, x, y, (140, 142, 148))
    im.save(os.path.join(TEX_OUT, "medkit_metal.png"))


def t_medkit_front():
    im = new_tex()
    noisy_fill(im, (98, 102, 66), 0.06, "speck")
    # stitched border
    for i in range(16):
        put(im, i, 0, (62, 65, 42))
        put(im, i, 15, (54, 57, 38))
        put(im, 0, i, (62, 65, 42))
        put(im, 15, i, (54, 57, 38))
    # shadow under the plate
    for x in range(5, 11):
        put(im, x, 10, mul((98, 102, 66), 0.78))
    # white plate with red cross
    for x in range(5, 11):
        for y in range(3, 10):
            if (x, y) in ((5, 3), (10, 3), (5, 9), (10, 9)):
                continue
            c = (240, 238, 229)
            if y == 9 or x == 10:
                c = (206, 204, 194)
            put(im, x, y, c)
    red = (198, 44, 46)
    red_d = (156, 32, 34)
    for y in range(4, 9):
        for x in (7, 8):
            put(im, x, y, red_d if y == 8 else red)
    for x in range(6, 10):
        for y in (6, 7):
            put(im, x, y, red_d if (y == 7 and x == 9) else red)
    # horizontal strap with stitching
    for x in range(1, 15):
        put(im, x, 11, (86, 88, 64))
        put(im, x, 12, (74, 76, 56) if x % 3 else (94, 96, 70))
        put(im, x, 13, (56, 58, 42))
    im.save(os.path.join(TEX_OUT, "medkit.png"))


def t_bandage_wrap():
    im = new_tex()
    noisy_fill(im, (137, 139, 104), 0.05, "checker")
    for y in range(16):
        for x in range(16):
            if rnd.random() < 0.08:
                put(im, x, y, mul((137, 139, 104), 0.88))
    for x in range(16):
        put(im, x, 0, mul((137, 139, 104), 1.1))
        put(im, x, 15, mul((137, 139, 104), 0.8))
    im.save(os.path.join(TEX_OUT, "bandage_wrap.png"))


def t_bandage_gauze():
    im = new_tex()
    noisy_fill(im, (233, 229, 214), 0.03, "checker")
    for y in range(16):
        for x in range(16):
            if rnd.random() < 0.08:
                put(im, x, y, (219, 214, 197))
            elif rnd.random() < 0.04:
                put(im, x, y, (240, 236, 222))
    im.save(os.path.join(TEX_OUT, "bandage_gauze.png"))


def t_bandage_end():
    im = new_tex()
    noisy_fill(im, (238, 233, 216), 0.02)
    for y in (4, 8, 12):
        for x in range(16):
            if (x + y // 4) % 4 < 1:
                put(im, x, y, (219, 213, 192))
    im.save(os.path.join(TEX_OUT, "bandage_end.png"))


def t_bandage_core():
    im = new_tex()
    noisy_fill(im, (198, 190, 168), 0.03)
    for y in range(16):
        if y % 5 == 0:
            for x in range(16):
                put(im, x, y, mul((198, 190, 168), 0.9))
    im.save(os.path.join(TEX_OUT, "bandage_core.png"))


def t_bandage_flap():
    im = new_tex()
    noisy_fill(im, (172, 174, 134), 0.04)
    for x in range(16):
        put(im, x, 15, (100, 102, 74))
        put(im, x, 14, (122, 124, 92))
        put(im, x, 0, mul((172, 174, 134), 1.06))
    for y in range(2, 13, 3):
        for x in range(16):
            if x % 4 < 2:
                put(im, x, y, (140, 142, 106))
    im.save(os.path.join(TEX_OUT, "bandage_flap.png"))


def in_oct(dx, dy, a):
    return abs(dx) <= a and abs(dy) <= a and abs(dx) + abs(dy) <= a * 1.41421


def t_bandage_icon():
    im = new_tex()
    bands = [
        (6.9, 5.8, (137, 139, 104)),
        (5.8, 4.4, (234, 230, 215)),
        (4.4, 3.2, (215, 210, 193)),
        (3.2, 2.0, (232, 228, 213)),
        (2.0, 0.0, (198, 193, 177)),
    ]
    for y in range(16):
        for x in range(16):
            dx, dy = x - 7.5, y - 7.5
            for a1, a0, c in bands:
                if in_oct(dx, dy, a1) and not in_oct(dx, dy, a0):
                    put(im, x, y, c)
                    break
            if in_oct(dx, dy, 6.9) and not in_oct(dx, dy, 6.5):
                put(im, x, y, (104, 106, 78))
    im.save(os.path.join(TEX_OUT, "bandage.png"))


# ---------------------------------------------------------------- renderer
BASE_TEX = r"F:\project-y\mods\07-project-y-medical\src\main\resources\assets\examplemod\textures\item"


def load_faces(model_name):
    with open(os.path.join(MODEL_DIR, model_name + ".json")) as f:
        m = json.load(f)
    texs = {}
    for k, ref in m.get("textures", {}).items():
        if ref.startswith("examplemod:item/"):
            texs[k] = Image.open(os.path.join(BASE_TEX, ref[len("examplemod:item/"):] + ".png")).convert("RGBA")

    def default_uv(name, x0, y0, z0, x1, y1, z1):
        return {
            "down": [x0, 16 - z1, x1, 16 - z0],
            "up": [x0, z0, x1, z1],
            "north": [16 - x1, 16 - y1, 16 - x0, 16 - y0],
            "south": [x0, 16 - y1, x1, 16 - y0],
            "west": [z0, 16 - y1, z1, 16 - y0],
            "east": [16 - z1, 16 - y1, 16 - z0, 16 - y0],
        }[name]

    faces = []
    for el in m["elements"]:
        x0, y0, z0 = el["from"]
        x1, y1, z1 = el["to"]
        rot = el.get("rotation")

        def R(p):
            if not rot:
                return p
            px, py, pz = p
            ox, oy, oz = rot["origin"]
            px -= ox; py -= oy; pz -= oz
            a = math.radians(rot["angle"])
            if rot["axis"] == "x":
                py, pz = py * math.cos(a) - pz * math.sin(a), py * math.sin(a) + pz * math.cos(a)
            elif rot["axis"] == "y":
                px, pz = px * math.cos(a) + pz * math.sin(a), -px * math.sin(a) + pz * math.cos(a)
            else:
                px, py = px * math.cos(a) - py * math.sin(a), px * math.sin(a) + py * math.cos(a)
            return (px + ox, py + oy, pz + oz)

        corn = {
            "down": [(x0, y0, z1), (x1, y0, z1), (x1, y0, z0), (x0, y0, z0)],
            "up": [(x0, y1, z0), (x1, y1, z0), (x1, y1, z1), (x0, y1, z1)],
            "north": [(x1, y1, z0), (x0, y1, z0), (x0, y0, z0), (x1, y0, z0)],
            "south": [(x0, y1, z1), (x1, y1, z1), (x1, y0, z1), (x0, y0, z1)],
            "west": [(x0, y1, z0), (x0, y1, z1), (x0, y0, z1), (x0, y0, z0)],
            "east": [(x1, y1, z1), (x1, y1, z0), (x1, y0, z0), (x1, y0, z1)],
        }
        for name, c4 in corn.items():
            spec = el["faces"][name]
            tex = texs[spec["texture"][1:]]
            u0, v0, u1, v1 = spec.get("uv") or default_uv(name, x0, y0, z0, x1, y1, z1)
            quad = [R(p) for p in c4]
            n = normal(quad)
            if n is None:
                continue
            faces.append((quad, tex, (u0, v0, u1, v1), n))
    return faces


def normal(quad):
    ax, ay, az = quad[1][0] - quad[0][0], quad[1][1] - quad[0][1], quad[1][2] - quad[0][2]
    bx, by, bz = quad[3][0] - quad[0][0], quad[3][1] - quad[0][1], quad[3][2] - quad[0][2]
    nx, ny, nz = ay * bz - az * by, az * bx - ax * bz, ax * by - ay * bx
    ln = math.sqrt(nx * nx + ny * ny + nz * nz)
    if ln < 1e-9:
        return None
    return (nx / ln, ny / ln, nz / ln)


def norm(v):
    l = math.sqrt(sum(c * c for c in v))
    return tuple(c / l for c in v)


def cross(a, b):
    return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def dot(a, b):
    return sum(x * y for x, y in zip(a, b))


def sub(a, b):
    return (a[0] - b[0], a[1] - b[1], a[2] - b[2])


SHADE = {"up": 1.0, "down": 0.55, "north": 0.82, "south": 0.82, "west": 0.65, "east": 0.65}


def render(faces, size=220, world_span=20, eye=None, out=None):
    # eye = direction from the model center toward the camera
    d = norm(tuple(-c for c in eye))
    right = norm(cross(d, (0, 1, 0)))
    up = cross(right, d)
    center = (8.0, 8.0, 8.0)
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    px = img.load()
    scale = size / world_span
    for j in range(size):
        for i in range(size):
            ox = (i - size / 2) / scale
            oy = (size / 2 - j) / scale
            p0 = sub(tuple(center[k] - d[k] * 60 + right[k] * ox + up[k] * oy for k in range(3)), (0, 0, 0))
            best = None
            for quad, tex, (u0, v0, u1, v1), n in faces:
                dd = dot(d, n)
                if abs(dd) < 1e-9:
                    continue
                t = dot(sub(quad[0], p0), n) / dd
                if t <= 1:
                    continue
                h = tuple(p0[k] + d[k] * t for k in range(3))
                e1 = sub(quad[1], quad[0])
                e2 = sub(quad[3], quad[0])
                hp = sub(h, quad[0])
                ax = max(range(3), key=lambda k: abs(n[k]))
                p_ax, q_ax = [k for k in range(3) if k != ax]
                e1p = (e1[p_ax], e1[q_ax])
                e2p = (e2[p_ax], e2[q_ax])
                hpp = (hp[p_ax], hp[q_ax])
                det = e1p[0] * e2p[1] - e1p[1] * e2p[0]
                if abs(det) < 1e-9:
                    continue
                s = (hpp[0] * e2p[1] - hpp[1] * e2p[0]) / det
                w = (e1p[0] * hpp[1] - e1p[1] * hpp[0]) / det
                if not (-0.001 <= s <= 1.001 and -0.001 <= w <= 1.001):
                    continue
                if best is None or t < best[0]:
                    best = (t, tex, u0, v0, u1, v1, s, w, n)
            if best is None:
                continue
            _, tex, u0, v0, u1, v1, s, w, n = best
            uu = u0 + s * (u1 - u0)
            vv = v0 + w * (v1 - v0)
            tx = max(0, min(15, int(uu / 16 * 16)))
            ty = max(0, min(15, int(vv / 16 * 16)))
            c = tex.getpixel((tx, ty))
            if c[3] < 128:
                continue
            ax = max(range(3), key=lambda k: abs(n[k]))
            sh = SHADE[{0: "east", 1: "up", 2: "south"}[ax]] if n[ax] > 0 else SHADE[{0: "west", 1: "down", 2: "north"}[ax]]
            px[i, j] = (int(c[0] * sh), int(c[1] * sh), int(c[2] * sh), 255)
    img = img.resize((size * 3, size * 3), Image.NEAREST)
    img.save(out)


if __name__ == "__main__":
    t_medkit_case(); t_medkit_lid(); t_medkit_strap(); t_medkit_metal(); t_medkit_front()
    t_bandage_wrap(); t_bandage_gauze(); t_bandage_end(); t_bandage_core(); t_bandage_flap(); t_bandage_icon()
    print("textures written")

    gui_eye = (0.9, 0.72, -0.9)     # ~MC GUI view (yaw 225 shows top, north, east)
    front_eye = (0.25, 0.25, -2.2)  # mostly frontal (north face)
    for name in ("medkit", "bandage"):
        faces = load_faces(name)
        render(faces, eye=gui_eye, out=os.path.join(PREV_DIR, f"{name}_gui.png"))
        render(faces, eye=front_eye, out=os.path.join(PREV_DIR, f"{name}_front.png"))
        print("rendered", name, len(faces), "faces")
