"""Compose a 16:9 title plate directly from the shipped GLBs, using Blender 5.3.
No changes to the editable .blend files, material atlases or Android assets.
"""
from pathlib import Path
from math import radians
import sys

import bpy

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import render_universe as u

OUT = u.ROOT / "app/build/showcase-work"
OUT.mkdir(parents=True, exist_ok=True)
draft = "--draft" in sys.argv
bpy.ops.wm.read_factory_settings(use_empty=True)
f = u.Frame(True)
f.width, f.height = 2560, 1440
f.cx, f.cy, f.sun = 2410, 405, 577
f.f = 6800
lens = f.camera.data
lens.lens = lens.sensor_width * f.f / f.width
lens.shift_x = (.5 * f.width - f.cx) / f.width
lens.shift_y = (f.cy - .5 * f.height) / f.width
f.camera.location = f.f * f.eye
f.bodies = {}
# The source rig's key is on the right of the ship, so the bow can face the title.
u.PORTRAITS["Sahara"] = ((-.79, .83, .23), -15)
u.PORTRAITS["PlanetRing"] = ((-.18, -5.4, 1.26), 21)
u.PORTRAITS["PlanetHome"] = ((.5, -6.6, 1.2), 13)
for name, x, y, d, size in [
    ("PlanetRose", 1187, 303, 225, 97),
    ("PlanetRing", 1053, 1115, 225, 53),
    ("PlanetRidge", 2336, 1170, 570, 54),
    ("PlanetTwilight", 619, 176, 1150, 28),
    ("PlanetShadow", 2298, 1310, 390, 14),
    ("PlanetHome", 1640, 3455, -420, 2135),
    ("Sahara", 1705, 622, -1770, 196 / u.SKIN_SCALE),
]:
    f.bodies[name] = (f.point(x, y, d), size * f.scale(d))
u.configure(f)
groups = {name: u.import_body(name, p, size, f.orientation(name, p))
          for name, (p, size) in f.bodies.items()}
u.connect_occlusion()
u.space(f)
u.sun(f)
u.solar_lights(f, groups)
u.practicals(f, groups)
u.paths(f)
u.starfield(f)
p, s = f.bodies["Sahara"]
q = f.orientation("Sahara", p)
def local(xyz):
    return p + s * (q @ u.skin_point(xyz))

for name, origin, focus, energy, color, radius in [
    ("Ceramic fill", (-5, 3, 2.7), (-.3, .4, -.4), 540, (1, .76, .51), 3.4),
    ("Cold port reflection", (-4, 1.7, 4.4), (0, .44, .25), 178, (.46, .71, 1), .42),
    ("Sunset key", (-2.75, -3.25, 1.75), (0, 0, -.5), 910, (1, .43, .164), 1.04),
]:
    scale = s * u.SKIN_SCALE
    u.light(name, 'AREA', local(origin), color, energy*scale**2, radius*scale, local(focus), groups["Sahara"])
scene = bpy.context.scene
scene.render.resolution_percentage = 42 if draft else 100
scene.cycles.samples = 5 if draft else 32
scene.render.filepath = str(OUT / ("cover-proof.png" if draft else "cover.png"))
bpy.ops.render.render(write_still=True)
