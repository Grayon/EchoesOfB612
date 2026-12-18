"""One bar of real camera motion around each baked miniature at 90 BPM, 30 fps."""
import sys
from math import radians, cos, sin
from pathlib import Path

import bpy
from mathutils import Vector as V, Matrix

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import render_universe as u

ROOT = u.ROOT / "app/build/showcase-work/portraits"
ROOT.mkdir(parents=True, exist_ok=True)
# azimuth, elevation, roll, distance, vertical offset of the optical axis.
VIEWS = {
    "Home": (12, 53, 8, 4.5, .016),
    "Rose": (3, 19, -10, 4.91, .045),
    "Twilight": (-4, 15, -6, 4.48, .105),
    "Ring": (-8, 17, 23, 7.77, .0),
    "Well": (-29, 53, -12, 4.86, .063),
    "Ridge": (-30, 50, 11, 4.77, .047),
}

def portrait(name, proof):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    az, el, roll, dist, center = VIEWS[name]
    u.import_body('Planet' + name, V((0,0,0)), 1.0, Matrix.Identity(3))
    u.connect_occlusion()
    scene = bpy.context.scene
    scene.world = bpy.data.worlds.new("Black velvet")
    scene.world.use_nodes = True
    scene.world.node_tree.nodes["Background"].inputs[0].default_value = (0,0,0,1)
    scene.render.engine = "CYCLES"
    scene.cycles.samples = 6 if proof else 8
    scene.cycles.use_adaptive_sampling = False
    scene.cycles.use_denoising = True
    scene.cycles.max_bounces = 3
    scene.cycles.transparent_max_bounces = 8
    scene.cycles.seed = 612
    scene.render.use_persistent_data = True
    scene.render.resolution_x = scene.render.resolution_y = 960
    scene.render.resolution_percentage = 54 if proof else 100
    scene.render.image_settings.file_format = 'JPEG'
    scene.render.image_settings.quality = 96
    scene.render.image_settings.color_mode = 'RGB'
    scene.render.fps = 30
    scene.view_settings.view_transform = "AgX"
    scene.view_settings.look = 'AgX - Medium High Contrast'
    scene.render.dither_intensity = .18
    scene.camera = cam = u.link_object("Dolly", bpy.data.cameras.new("Lens"))
    cam.data.lens = 51
    cam.data.clip_start = .01
    aim = V((0, 0, center))
    def at(a,e):
        a,e=radians(a),radians(e)
        return V((sin(a)*cos(e),-cos(a)*cos(e),sin(e)))
    # Lights stay in the world as the camera moves. The limb separates from space.
    u.light("Golden hour", 'AREA', at(az-64,min(56,el+14))*5,(1,.77,.54),580,2.05,aim)
    u.light("Ice rim", 'AREA', at(az+121,21)*4,(.42,.67,1),530,1.45,aim)
    u.light("Stars", 'AREA', at(az+34,el-38)*4,(.52,.66,.9),63,3.45,aim)
    u.light("Backlight", 'AREA', at(az-117,el-47)*4,(1,.49,.16),480,2.05,aim)
    if name == "Twilight":
        u.light("Beacon", 'POINT', V((-.02,-.10,1.24)),(1,.52,.18),6,.038)
    if name == "Rose":
        u.light("Glass", 'AREA', V((1,-.4,1.84)),(1,.57,.47),11,.36,V((0,0,1.1)))
    def move(scene, _graph=None):
        t = (scene.frame_current - 1)/79 - .5
        cam.location = aim + at(az + t*34, el + t*5)*(dist-.14*t)
        cam.rotation_euler = ((aim - cam.location).to_track_quat('-Z', 'Y').to_matrix()
                               @ Matrix.Rotation(radians(roll+t*2.4),3,'Z')).to_euler()
    scene.frame_start,scene.frame_end = 1,80
    if proof:
        scene.frame_set(41)
        move(scene)
        scene.render.filepath = str(ROOT / (name+'.jpg'))
        bpy.ops.render.render(write_still=True)
    else:
        folder = ROOT / name
        folder.mkdir(exist_ok=True)
        scene.render.filepath = str(folder/"####")
        bpy.app.handlers.frame_change_pre.append(move)
        try:
            bpy.ops.render.render(animation=True)
        finally:
            bpy.app.handlers.frame_change_pre.remove(move)
    print("[PORTRAIT]", name, flush=True)

args = sys.argv[sys.argv.index("--")+1:] if "--" in sys.argv else []
for n in (list(filter(lambda arg: arg in VIEWS, args)) or VIEWS):
    portrait(n, "--proof" in args)
