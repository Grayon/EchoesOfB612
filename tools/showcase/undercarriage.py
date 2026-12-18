"""Photograph Sahara's real rig at 17 steps in two views for the offline viewer."""
from pathlib import Path
import sys

import bpy
from mathutils import Vector as V

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import render_universe as u
from gear import ANKLE_Z, SOCKET_Z, STROKE, pose

proof = "--proof" in sys.argv
out = u.ROOT / "app/build/showcase-work" / ("rig-draft" if proof else "rig")
out.mkdir(parents=True, exist_ok=True)
bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=str(u.ASSETS/"sahara/Sahara.glb"))
bpy.data.objects["Harbor"].hide_render = True
u.connect_occlusion()
scene = bpy.context.scene
scene.world = bpy.data.worlds.new("Velvet")
scene.world.use_nodes = True
scene.world.node_tree.nodes["Background"].inputs[0].default_value = (0,0,0,1)
scene.render.engine = "CYCLES"
scene.cycles.max_bounces = 4
scene.cycles.transparent_max_bounces = 8
scene.cycles.use_denoising = True
scene.cycles.use_adaptive_sampling = False
scene.cycles.seed = 612
scene.cycles.samples = 5 if proof else 19
scene.render.resolution_x, scene.render.resolution_y = 1440, 1080
scene.render.resolution_percentage = 41 if proof else 100
scene.render.use_persistent_data = True
scene.render.image_settings.file_format = "PNG"
scene.render.image_settings.color_mode = "RGB"
scene.view_settings.view_transform = 'AgX'
scene.view_settings.look = 'AgX - Medium High Contrast'
scene.camera = cam = u.link_object("Rig camera", bpy.data.cameras.new("Lens"))
cam.data.clip_start = .025
cam.data.sensor_fit = "HORIZONTAL"

for name, point, color, power, radius, target in [
    ("Soft key", (5,1.4,6),(1,.80,.58),1150,2.6,(0,-.5,-.5)),
    ("Glass", (4.5,5.9,4.2),(1,.88,.72),530,.56,(0,.4,.07)),
    ("Cobalt", (-4,-4,3),(.48,.71,1),1160,2.6,(0,-.7,-.5)),
    ("Rim", (3,-5,.21),(1,.53,.27),710,2.2,(0,-.8,-1)),
    ("Face", (-3,5,1),(.59,.78,1),244,3.2,(0,-.2,-1)),
    ("Reflector", (1.8,4.15,-3.95),(.68,.83,1),150,2.6,(0,-.45,-2)),
    ("Warm return", (3.8,-2.51,-4.55),(1,.62,.32),142,1.1,(.5,.55,-2.9)),
    ("Hatch", (0,-.45,-3.74),(1,.53,.25),93,1.8,(0,-.45,-.5)),
    ("Cabin", (.21,-.34,.72),(1,.68,.42),30,.76,(0,.21,-.58)),
    ("Sill", (-.37,.07,.19),(.57,.78,1),5,.52,(0,.68,-.62)),
]:
    u.light(name,"AREA",V(point),color,power,radius,V(target))

for view, eye, target, lens in [
    ("ship",(12,9.2,-2.65),(.26,-1.05,-1.20),53),
    ("oleo",(4.45,4.34,-3.14),(1.32,.64,-3.16),51),
]:
    cam.location = V(eye)
    cam.rotation_euler = (V(target)-cam.location).to_track_quat("-Z","Y").to_euler()
    cam.data.lens = lens
    for step in ([0,8,16] if proof else range(17)):
        t = step/16
        pose(bpy.data.objects,t)
        gap = SOCKET_Z - ANKLE_Z - bpy.data.objects["SkiRF"].location.z
        assert abs(gap-(SOCKET_Z-ANKLE_Z)*(1-STROKE*t))<1e-5
        print(f"[RIG] {view} {step:02d}  gap {gap:.4f}",flush=True)
        scene.render.filepath = str(out/f"{view}-{step:02d}.png")
        bpy.ops.render.render(write_still=True)
