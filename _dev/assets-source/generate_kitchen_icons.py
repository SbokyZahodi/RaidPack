"""Reproducible inventory renders from the native meal meshes, plus HUD glyphs.

Run generate_food_models.py first. Requires Python 3, Pillow and NumPy.
This renders assets offline; it never starts or controls Minecraft.

Everything is supersampled and filtered down, so the same camera, shapes and
colours as before come out clean at GUI sizes instead of pixel-stepped:
inventory sprites 1024 -> 256 px, glyphs drawn on a 4x canvas -> 32 px for the
HUD and 128 px for the kitchen screen.
"""
from pathlib import Path
import json
import math
import numpy as np
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / 'mods/05-project-y-content/src/main/resources/assets/examplemod'
MODELS = ASSETS / 'models/item/food'
ITEMS = ASSETS / 'textures/item'
EFFECTS = ASSETS / 'textures/mob_effect'
GUI_EFFECTS = ASSETS / 'textures/gui/hideout'
ITEMS.mkdir(parents=True, exist_ok=True)
EFFECTS.mkdir(parents=True, exist_ok=True)
GUI_EFFECTS.mkdir(parents=True, exist_ok=True)

# Final inventory sprite edge length.
ITEM_SIZE = 256
# Mesh raster is drawn at this size and filtered down to ITEM_SIZE.
RASTER_SIZE = 1024
# Margin of the former 256 px raster (30 px), kept as a ratio so the framing of
# the sprites does not change when the raster resolution is raised.
RASTER_MARGIN = 30 / 256
# Glyphs are drawn at 4x their 128 px design coordinates and filtered down.
GLYPH_SUPERSAMPLE = 4


def render_mesh(name, target):
    vertices, uvs, faces = [], [], []
    material = None
    for line in (MODELS / f'{name}.obj').read_text().splitlines():
        p = line.split()
        if not p: continue
        if p[0] == 'v': vertices.append([float(v)-.5 for v in p[1:]])
        if p[0] == 'vt': uvs.append([float(v) for v in p[1:]])
        if p[0] == 'usemtl': material = p[1]
        if p[0] == 'f':
            refs = [[int(v)-1 for v in ref.split('/')[:2]] for ref in p[1:]]
            for i in range(1, len(refs)-1): faces.append(([refs[0], refs[i], refs[i+1]], material))
    yaw, pitch = math.radians(-24), math.radians(28)
    cy, sy, cp, sp = math.cos(yaw), math.sin(yaw), math.cos(pitch), math.sin(pitch)
    rotation = np.array([[cy, 0, sy], [sy*sp, cp, -cy*sp], [-sy*cp, sp, cy*cp]])
    points = np.array(vertices) @ rotation.T
    size = RASTER_SIZE
    span = np.ptp(points[:, :2], axis=0)
    scale = size * (1 - RASTER_MARGIN) / max(span)
    centre = (points[:, :2].max(axis=0)+points[:, :2].min(axis=0))*.5
    screen = (points[:, :2]-centre)*scale
    screen[:, 1] *= -1
    screen += size/2
    rgba = np.zeros((size, size, 4), dtype=np.uint8)
    depth = np.full((size, size), -np.inf)
    textures = {}
    light = np.array([-.35, .65, .68]); light /= np.linalg.norm(light)
    for refs, material in faces:
        idx = [r[0] for r in refs]
        face = points[idx]
        normal = np.cross(face[1]-face[0], face[2]-face[0])
        normal /= np.linalg.norm(normal)
        if normal[2] <= 0: continue
        if material not in textures:
            textures[material] = np.array(Image.open(ASSETS / f'textures/models/food/{material}.png').convert('RGB'))
        texture = textures[material]
        xy = screen[idx]
        x0, y0 = np.maximum(0, np.floor(xy.min(axis=0)).astype(int))
        x1, y1 = np.minimum(size-1, np.ceil(xy.max(axis=0)).astype(int))
        xx, yy = np.meshgrid(np.arange(x0, x1+1)+.5, np.arange(y0, y1+1)+.5)
        a, b, c = xy
        den = (b[1]-c[1])*(a[0]-c[0])+(c[0]-b[0])*(a[1]-c[1])
        if abs(den) < 1e-8: continue
        w0 = ((b[1]-c[1])*(xx-c[0])+(c[0]-b[0])*(yy-c[1]))/den
        w1 = ((c[1]-a[1])*(xx-c[0])+(a[0]-c[0])*(yy-c[1]))/den
        w2 = 1-w0-w1
        z = w0*face[0,2]+w1*face[1,2]+w2*face[2,2]
        sub = depth[y0:y1+1, x0:x1+1]
        mask = (w0 >= 0) & (w1 >= 0) & (w2 >= 0) & (z > sub)
        uv = np.array([uvs[r[1]] for r in refs])
        u = np.clip((w0*uv[0,0]+w1*uv[1,0]+w2*uv[2,0])*255, 0, 255).astype(int)
        v = np.clip((1-(w0*uv[0,1]+w1*uv[1,1]+w2*uv[2,1]))*255, 0, 255).astype(int)
        colour = np.clip(texture[v,u]*(.54+.55*max(0, normal @ light)), 0, 255).astype(np.uint8)
        region = rgba[y0:y1+1, x0:x1+1]
        region[mask, :3] = colour[mask]
        region[mask, 3] = 255
        sub[mask] = z[mask]
    Image.fromarray(rgba).resize((ITEM_SIZE, ITEM_SIZE), Image.Resampling.LANCZOS).save(
        ITEMS / f'{target}.png')
    (ASSETS / f'models/item/{target}.json').write_text(json.dumps({
        'parent': 'minecraft:item/generated', 'textures': {'layer0': f'examplemod:item/{target}'}
    }, indent=2)+'\n', encoding='utf-8')


def effect(name, kind):
    """Draws one glyph from its 128 px design coordinates on a 4x canvas.

    The HUD copy keeps its 32x32 size and reads the same filtered shapes, while
    the kitchen screen gets a 128x128 copy so it is not a 32 px image magnified
    on a 2x GUI scale.
    """
    s = GLYPH_SUPERSAMPLE
    im = Image.new('RGBA', (128 * s, 128 * s))
    d = ImageDraw.Draw(im)
    amber = (255,175,50,255)

    def points(values):
        return [(x * s, y * s) for x, y in values]

    def box(values):
        return tuple(v * s for v in values)

    if kind == 'boot':
        d.polygon(points([(54,19),(84,27),(75,67),(100,79),(106,99),(35,99),(24,88),(37,65)]), fill=amber)
        d.line(points([(26,108),(106,108)]), fill=amber, width=8 * s)
        d.line(points([(17,48),(35,48)]), fill=amber, width=7 * s)
        d.line(points([(11,66),(28,66)]), fill=amber, width=7 * s)
    elif kind == 'shield':
        d.polygon(points([(64,12),(105,29),(100,73),(88,96),(64,115),(40,96),(28,73),(23,29)]), fill=amber)
        d.polygon(points([(64,25),(92,37),(87,72),(77,90),(64,101),(51,90),(41,72),(36,37)]), fill=(0,0,0,0))
        d.line(points([(64,38),(64,84)]), fill=amber, width=8 * s)
    elif kind == 'heart':
        d.polygon(points([(64,109),(20,66),(15,43),(28,23),(48,21),(64,36),(80,21),(100,23),(113,43),(108,66)]), fill=amber)
        d.line(points([(40,64),(55,64),(62,48),(71,81),(79,64),(94,64)]), fill=(55,37,19,255), width=7 * s)
    else:
        d.rounded_rectangle(box((15,31,82,100)), radius=9 * s, outline=amber, width=8 * s)
        d.arc(box((64,40,114,86)), 260, 100, fill=amber, width=8 * s)
        d.line(points([(48,45),(48,83)]), fill=amber, width=9 * s)
        d.line(points([(30,64),(66,64)]), fill=amber, width=9 * s)
        for x in (33,55,76):
            d.arc(box((x-10,0,x+10,30)), 260, 90, fill=amber, width=5 * s)
    im.resize((32,32), Image.Resampling.LANCZOS).save(EFFECTS / f'{name}.png')
    im.resize((128,128), Image.Resampling.LANCZOS).save(GUI_EFFECTS / f'effect_{name}.png')


if __name__ == '__main__':
    for mesh, item in [('stew','trail_breakfast'),('hearty','hearty_stew'),
                       ('porridge','mushroom_buckwheat'),('tea','berry_tea'),
                       ('corn','canned_corn'),('chocolate','chocolate'),
                       ('protein_bar','protein_bar'),('synthetic','synthetic')]:
        render_mesh(mesh, item)
    for name, glyph in [('meal_trail','boot'),('meal_hearty','shield'),
                        ('meal_endurance','heart'),('meal_recovery','cup')]:
        effect(name, glyph)
    print('Kitchen icons: 8 mesh-derived inventory images, 4 HUD effect glyphs '
          'and 4 GUI glyph copies.')
