"""Blender -b -t 5 --python-exit-code 1 --python tools/ship/build.py [-- --review]"""
import json
import math
import os
import struct
import sys
from pathlib import Path

import bpy
from mathutils.bvhtree import BVHTree

sys.path.insert(0, str(Path(__file__).resolve().parent))
from finish import CACHE, ASSETS, bake_finishes, bake_lenses
from mesh import assemble, V, Z
from cabin import cabin
from hull import LIFT_EXIT, PORT, SKIN_SCALE, skin_point, hull
import gear
from harbor import BOARDING_RING, DECK, PIER_X, PIER_FAR, PIER_JOIN, harbor

# A lookdev build can validate a new node contract before the runtime switches.
MODEL = (CACHE if os.getenv("SAHARA_LOOKDEV_ONLY") == "1" else ASSETS)/"Sahara.glb"
NODES = {"Cabin", "CanopyGlass", "Hull", "Rail", "Pilot", "Harbor",
         "PortDoor", "StarDoor"} | gear.NAMES
STOW = V((0, -.35, -.18))
BRIDGE_SPAN = 2.24  # frustum width at one metre
EYE_CLEARANCE = 4.20
SURFACE_EYE = -2.77
PIER_START = V((PIER_X+.23, PIER_FAR+.60, SURFACE_EYE))
PIER_FORWARD = V((-math.sin(.24), math.cos(.24), 0))
STARBOARD_TURN = V((1.25, DECK.y, SURFACE_EYE))
DISEMBARK_END = V((0, 1.79, SURFACE_EYE))
BOARDING_EYE = V((0, PORT.y, -1.51))
BOARDING_TARGET = V((0, .47, -.08))


def build():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    # Headless builds write only to the project, never to the user's system thumbnail cache.
    bpy.context.preferences.filepaths.file_preview_type = 'NONE'
    if "--reuse-maps" not in sys.argv:
        bake_finishes()
    bake_lenses()
    cabin()
    hull()
    harbor()
    assemble()
    bpy.ops.file.pack_all()
    bpy.context.preferences.filepaths.save_version = 0
    bpy.ops.wm.save_as_mainfile(filepath=str(CACHE/"Sahara.blend"), compress=True)
    bpy.ops.export_scene.gltf(filepath=str(MODEL), export_format='GLB', export_yup=True,
        export_cameras=False, export_lights=False, export_animations=False,
        export_tangents=True, export_image_format='AUTO', export_jpeg_quality=92)


def audit():
    with MODEL.open('rb') as f:
        magic, version, size, length, chunk = struct.unpack('<4sIII4s', f.read(20))
        assert (magic, version, size, chunk) == (b'glTF', 2, MODEL.stat().st_size, b'JSON')
        doc = json.loads(f.read(length))
    assert len(doc['nodes']) == len(doc['meshes']) == len(NODES)
    assert {n['name'] for n in doc['nodes'] if 'mesh' in n} == NODES
    assert all(not set(n).intersection(('translation','rotation','scale','matrix')) for n in doc['nodes'])
    mats = {m['name']: m for m in doc['materials']}
    metal = mats['Patinated']
    assert metal['occlusionTexture']['index'] == metal['pbrMetallicRoughness']['metallicRoughnessTexture']['index']
    assert mats['CanopyGlass']['alphaMode'] == 'BLEND'
    assert {i['name']: i['mimeType'] for i in doc['images']} == {
        'Livery':'image/jpeg', 'Finish':'image/png', 'Detail':'image/png',
        'LensColor':'image/png', 'LensSurface':'image/png', 'LensDetail':'image/png',
        'Illumination':'image/png'}
    for material in mats.values():
        pbr = material['pbrMetallicRoughness']
        assert 'baseColorTexture' in pbr and 'normalTexture' in material
        assert pbr['metallicRoughnessTexture'] == material['occlusionTexture']
        if material['name'] != 'CanopyGlass':
            assert 'emissiveTexture' in material
    triangles = sum(doc['accessors'][p['indices']]['count']//3
                    for m in doc['meshes'] for p in m['primitives'])
    print('DELIVERY', MODEL, triangles, 'triangles', size, 'bytes', list(mats), 'shared ORM', flush=True)
    assert len(mats) == len(doc["materials"]) == 5
    for file, dimensions in [('sol.png',(1536,1536)), ('skybox.jpg',(2048,1024))]:
        path = ASSETS/file
        decoded = bpy.data.images.load(str(path), check_existing=True)
        assert tuple(decoded.size) == dimensions
        print(file, dimensions, path.stat().st_size, 'bytes', flush=True)
    assert triangles <= 80000 and size <= 9*1024**2, "PICO mobile budget exceeded"


def check_clearance():
    """All tests run against the reimported mesh with no runtime or preview props."""
    meshes = {name:bpy.data.objects[name].data for name in NODES}
    vertices = {name:[v.co.copy() for v in m.vertices] for name,m in meshes.items()}
    faces = {name:[f.vertices[:] for f in m.polygons] for name,m in meshes.items()}

    def bvh(name, points=None):
        return BVHTree.FromPolygons(vertices[name] if points is None else points,
                                    faces[name], all_triangles=True)

    hull, deck = vertices["Hull"], bvh("Harbor")
    assert abs(DECK.z+EYE_CLEARANCE)<1e-5 and abs(gear.ANKLE_Z+4.05)<1e-5
    assert abs(SURFACE_EYE-DECK.z-1.43)<1e-5

    def timber(x,y):
        hit = deck.ray_cast((x,y,DECK.z+.0005),-Z)[0]
        assert hit and abs(hit.z-DECK.z)<1e-5, f"Missing timber at {(x,y)}: {hit}"

    for sx in (-1,1):
        # Verify the actual 14-sided lip around each lift exhaust plane.
        exit_point = skin_point((sx*LIFT_EXIT.x,LIFT_EXIT.y,LIFT_EXIT.z))
        rim = {tuple(p) for p in hull if abs(p.z-exit_point.z)<1e-5
               and abs((p-exit_point).length-.108*SKIN_SCALE)<1e-5}
        assert len(rim)==14 and (sum(map(V,rim),V())/14-exit_point).length < .001
    for sx,sy,tag in gear.CORNERS:
        foot = vertices["Ski"+tag]
        strut = vertices["Oleo"+tag]
        mount, pivot = gear.ski_mount(sx,sy), gear.axle(sx,sy)
        sole = min(v.z for v in foot)
        assert abs(sole-DECK.z)<1e-5
        assert abs(mount.z-pivot.z-1.43)<1e-5
        tray = [v for v in foot if v.z < sole+.11]
        assert abs(max(abs(v.x-pivot.x) for v in tray)-.14874)<1e-5
        timber(pivot.x,pivot.y)
        for sign in (-1,1):
            for end in (-1,1):
                corner = V((pivot.x+sign*.148*.84,pivot.y+end*.245,sole))
                assert any((v-corner).length<1e-5 for v in foot)
                timber(corner.x,corner.y)
        # Recover the actual bore, damper, piston and ankle from reimported vertices.
        axis = (pivot-mount).normalized()
        for part,h,r,n in [(strut,.185,.116,12),(strut,.277,.077,12),
                           (strut,.65,.122,12),(foot,.762,.064,12)]:
            c = mount+h*axis
            ring = {tuple(v) for v in part if abs((v-c).dot(axis))<1e-5
                    and abs((v-c).length-r)<1e-5}
            assert len(ring)==n, f"{tag} strut profile at {c}, r={r}"
        for step in range(17):
            d = dict(gear.offsets(step/16))
            travel = d["Ski"+tag]
            inner = (pivot+travel-mount).length
            outer = .869+d["Oleo"+tag].dot(axis)
            assert inner >= outer+.016, f"{tag} cuts through ski axle at {step}"
            assert .762+travel.dot(axis) < outer-.06
            assert (travel.cross(axis)).length<1e-5
            for key in ("Ski"+tag,"Oleo"+tag):
                # Conservative clearance from the vertical boarding column.
                assert min((v+d[key]-PORT).xy.length for v in vertices[key]) > .58
    # Only contact with the top face of the wooden planks is allowed.
    for piece in {"Hull"} | gear.NAMES:
        for _,j in bvh(piece).overlap(deck):
            face = [vertices["Harbor"][i] for i in faces["Harbor"][j]]
            assert max(v.z for v in face) <= DECK.z+1e-5, f"{piece} touches deck fitting {face}"
    for i in range(1,math.ceil((PIER_JOIN-PIER_FAR)/.05)):
        timber(PIER_X, PIER_FAR+i*.05)
    for i in range(92):
        p = PIER_START + PIER_FORWARD*(i*.05)
        timber(p.x, p.y)
        assert deck.find_nearest(p)[3] > .16, "Pier lamp in walking path"
    for x in (1.59,PIER_X,3.71):
        for dy in (-.001,.001):
            timber(x,PIER_JOIN+dy)
    timber(DECK.x,DECK.y)
    timber(BOARDING_RING.x,BOARDING_RING.y)
    assert BOARDING_RING.y-.264>.06 and BOARDING_RING.x-.264>1.185
    for a in (math.pi/4,3*math.pi/4,5*math.pi/4,7*math.pi/4):
        p = BOARDING_RING+.231*V((math.cos(a),math.sin(a),0))
        hit,_,idx,_ = deck.ray_cast(p+.05*Z,-Z)
        assert hit and abs(hit.z-BOARDING_RING.z)<1e-5
        m = meshes["Harbor"]
        assert m.materials[m.polygons[idx].material_index].name == "ice"
    print(f"DECK 4 x 0.297 x 0.921 m skis, timber at {DECK.z:.3f} m, "
          f"axles {gear.ANKLE_Z:.3f} m, 17 strokes per corner, port clear",flush=True)

    seat = vertices["Pilot"]
    assert max(p.z for p in seat) <= -.14
    static = {name:bvh(name) for name in {"Cabin","Hull","Rail"} | gear.NAMES}
    # Solid rear deck on both sides of the carriage and behind it.
    for x in (-.30,0,.30):
        for y in (-.52,-.75,-1.05):
            floor = static["Cabin"].ray_cast((x,y,-1),-Z)[0]
            assert floor and abs(floor.z-PORT.z)<.01
    for i in range(41):
        t = i/40
        seat_tree = bvh("Pilot",[p+STOW*t for p in seat])
        for name,part in static.items():
            assert not seat_tree.overlap(part), f"Seat contact with {name} at {t}"
    for door,side in (("PortDoor",-1),("StarDoor",1)):
        for step in range(17):
            moving = bvh(door,[v+V((1.12*side*step/16,0,0)) for v in vertices[door]])
            for name,part in static.items():
                hits = moving.overlap(part)
                assert not hits, (f"Hatch intersects {name} at {step}: "
                                  f"{[vertices[name][i] for i in faces[name][hits[0][1]]]}")
        static[door] = moving
    # With the lower doors open, check each complete segment and a swept eye volume.
    # Distance to a surface can fall by at most half the sample spacing between
    # probes. Subtract that amount for a conservative continuous lower bound.
    path = [DISEMBARK_END,V((0,PORT.y,SURFACE_EYE)),BOARDING_EYE,V((0,PORT.y,-.22)),V()]
    approach = [PIER_START,V((PIER_X,BOARDING_RING.y,SURFACE_EYE)),
                V((BOARDING_RING.x,BOARDING_RING.y,SURFACE_EYE)),STARBOARD_TURN,path[1]]
    for start,end in zip(approach,approach[1:]):
        for part in [deck, *static.values(), bvh("CanopyGlass")]:
            assert part.ray_cast(start,end-start,(end-start).length)[0] is None
            assert min(part.find_nearest(start.lerp(end,i/100))[3] for i in range(101)) > .15
    clearance = math.inf
    for name,part in {**static,"Pilot":seat_tree}.items():
        for start,end in zip(path,path[1:]):
            delta = end-start
            hit = part.ray_cast(start,delta.normalized(),delta.length)[0]
            assert hit is None, f"Boarding blocked by {name} at {hit}"
            margin = min(part.find_nearest(start.lerp(end,i/100))[3] for i in range(101))
            clearance = min(clearance,margin-delta.length/200)
            assert clearance>.10, f"Boarding eye volume near {name}: {clearance}"
        sight = BOARDING_TARGET-BOARDING_EYE
        assert part.ray_cast(BOARDING_EYE,sight,sight.length)[0] is None
    print(f"BOARDING 41 stow samples clear, underfloor path radius >= {clearance:.3f} m",flush=True)

    elevation = max(math.degrees(math.atan2(p.z, math.hypot(p.x,p.y))) for p in vertices['Rail'])
    # Count opaque first hits in the exact level 16:9 BridgeFPV frustum.
    verts, polys = [], []
    for name in sorted(NODES-{'Harbor','CanopyGlass'}):
        start = len(verts)
        polys.extend([tuple(start+i for i in f) for f in faces[name]])
        verts.extend(vertices[name])
    tree = BVHTree.FromPolygons(verts,polys,all_triangles=True)
    width, height = 320,180
    step = BRIDGE_SPAN/width
    clear = sum(tree.ray_cast((0,0,0), ((x+.5-width/2)*step, 1, (z+.5-height/2)*step))[0] is None
                for z in range(height) for x in range(width))
    print(f'CLEARANCE rail {elevation:.3f} deg, bridge {100*clear/(width*height):.3f}% open', flush=True)
    assert elevation < -26 and clear/(width*height) > .95
    # A through-hole must contain neither a projected edge nor a spanning
    # triangle. Check the closest point of every edge below the lip plus the
    # central ray, including narrow obstructions between the radial samples.
    lip = PORT+.035*Z
    assert tree.ray_cast(lip,-Z)[0] is None
    radius = math.inf
    for f in polys:
        if min(verts[i].z for i in f)>lip.z:
            continue
        for i,j in zip(f, f[1:]+f[:1]):
            a = (verts[i]-lip).xy
            d = (verts[j]-verts[i]).xy
            t = max(0,min(1,-a.dot(d)/d.length_squared)) if d.length_squared else 0
            radius = min(radius,(a+t*d).length)
    assert radius>=.40, f"Port radius {radius}"
    print(f"PORT clear radius {radius:.5f} m",flush=True)
    for k in range(10):
        for j in range(100):
            a, r = math.tau*j/100, .40*k/9
            p = lip+V((r*math.cos(a),r*math.sin(a),0))
            assert tree.ray_cast(p,-Z)[0] is None, f'Blocked port at {p}'


def space(scene):
    """Use the shipped sky and solar sprite as a camera background, outside the GLB."""
    scene.world = bpy.data.worlds.new("Deep space")
    scene.world.use_nodes = True
    nt = scene.world.node_tree
    node, link = nt.nodes.new, nt.links.new
    sky = node('ShaderNodeTexEnvironment')
    sky.image = bpy.data.images.load(str(ASSETS/"skybox.jpg"))
    solar = node('ShaderNodeTexImage')
    solar.image = bpy.data.images.load(str(ASSETS/"sol.png"))
    solar.extension = 'CLIP'
    coords = node('ShaderNodeTexCoord')
    uv = node('ShaderNodeVectorMath')
    uv.operation = 'MULTIPLY_ADD'
    link(coords.outputs['Window'], uv.inputs[0])
    link(uv.outputs[0], solar.inputs[0])
    mix = node('ShaderNodeMixRGB')
    mix.blend_type = 'ADD'
    dim = node('ShaderNodeVectorMath')
    dim.operation = 'SCALE'
    dim.inputs['Scale'].default_value = .49
    link(sky.outputs[0],dim.inputs[0])
    link(dim.outputs[0],mix.inputs[1])
    link(solar.outputs[0],mix.inputs[2])
    bg = nt.nodes['Background']
    link(mix.outputs[0],bg.inputs['Color'])
    bg.inputs['Strength'].default_value = 1.12
    # Window coordinates have no meaning for indirect rays.
    path = node('ShaderNodeLightPath')
    camera = node('ShaderNodeMixShader')
    indirect = node('ShaderNodeBackground')
    indirect.inputs['Color'].default_value = (.018,.026,.048,1)
    link(path.outputs['Is Camera Ray'],camera.inputs[0])
    link(indirect.outputs[0],camera.inputs[1])
    link(bg.outputs[0],camera.inputs[2])
    link(camera.outputs[0],nt.nodes['World Output'].inputs[0])
    def place(x,y,diameter,aspect):
        # Solar texture includes a quiet black margin of 0.9 solar radii.
        scale = 1/(1.9*diameter)
        uv.inputs[1].default_value = (scale,scale/aspect,0)
        uv.inputs[2].default_value = (.5-x*scale,.5-y*scale/aspect,0)
        mix.inputs[0].default_value = 1 if x>=0 else 0
    return place


def preview():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(MODEL))
    check_clearance()
    scene = bpy.context.scene
    objects = bpy.data.objects
    scene.render.engine = 'CYCLES'
    scene.cycles.max_bounces = 4
    scene.cycles.use_denoising = True
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGB"
    scene.view_settings.view_transform = 'AgX'
    scene.view_settings.look = 'AgX - Medium High Contrast'
    place_sun = space(scene)

    def point_at(ob,p,q):
        ob.location = V(p)
        ob.rotation_euler = (V(q)-ob.location).to_track_quat('-Z','Y').to_euler()

    def light(name,position,target,power,color,size):
        data = bpy.data.lights.new(name,type='AREA')
        data.energy,data.color,data.size = power,color,size
        lamp = bpy.data.objects.new(name,data)
        scene.collection.objects.link(lamp)
        point_at(lamp,position,target)

    light("Key",(5,1.4,6),(0,-.5,-.5),1030,(1,.79,.55),2.6)
    light("Catch",(4.5,5.9,4.2),(0,.4,.07),650,(1,.88,.72),.56)
    light("Rim",(-4,-4,3),(0,-.7,-.5),890,(.50,.68,1),2.6)
    light("Edge",(3,-5,.21),(0,-.8,-1),560,(1,.53,.27),2.2)
    light("Fill",(-3,5,1),(0,-.2,-1),164,(.59,.78,1),3.2)
    light("Lift",(0,-.45,-3.74),(0,-.45,-.5),93,(1,.53,.25),1.8)
    light("Sconce",(.21,-.34,.72),(0,.21,-.58),30,(1,.68,.42),.76)
    light("Gauges",(-.37,.07,.19),(0,.68,-.62),5,(.57,.78,1),.52)
    light("Footwell",(.37,1.33,.46),(0,.35,-.60),63,(1,.81,.53),.65)
    cam = bpy.data.objects.new("Camera",bpy.data.cameras.new("Lens"))
    scene.collection.objects.link(cam)
    scene.camera = cam
    cam.data.clip_start = .022
    cam.data.sensor_fit = 'HORIZONTAL'
    shots = [
        # Name, eye, look-at, horizontal lens (negative = ortho span), solar disc.
        ('Exterior',(8.62,14.2,-1.69),(.05,-.92,-.68),45,(.213,.59,.355)),
        ('SideView',(10,-.55,-.75),(0,-.55,-.75),-9.15,(-1,0,1)),
        ('FrontView',(0,10,-.75),(0,0,-.75),-9.15,(-1,0,1)),
        ('TopView',(0,-.38,10),(0,-.38,0),-9.15,(-1,0,1)),
        ('Parked',(11,-.55,-1.0),(0,-.55,-1.0),-9.15,(-1,0,1)),
        ('SkiDetail',(4.65,4.62,-3.12),(1.24,.70,-3.42),53,(-1,0,1)),
        ('Bow',(-8.57,9.22,.76),(.07,-.81,-.66),47,(.73,.66,.43)),
        ('BridgeFPV',(0,0,0),(0,1,0),36/BRIDGE_SPAN,(.044,.67,.416)),
        ('LandingView',(0,0,0),(0,.55,-.94),15.4,(-1,0,1)),
        ('Underside',(4,-7,-6.8),(0,0,-1.90),36,(-1,0,1)),
        ('HarborCheck',PIER_START,(.5,-.25,-1.02),18,(.18,.63,.50)),
        ('PierFPV',PIER_START,PIER_START+PIER_FORWARD,21.5,(.17,.58,.78)),
        ('BoardingCheck',BOARDING_EYE,BOARDING_TARGET,8,(.61,.70,.294))]
    for name,eye,target,lens,sun in shots:
        if '--shots' in sys.argv and name not in sys.argv:
            continue
        outside = name in ('Exterior','SideView','FrontView','TopView','Bow')
        boarding = name == 'BoardingCheck'
        gear.pose(objects,1. if outside else 0.)
        pier = name in ('HarborCheck','PierFPV')
        objects['PortDoor'].location.x = -1.12 if boarding or pier else 0
        objects['StarDoor'].location.x = -objects['PortDoor'].location.x
        objects['CanopyGlass'].hide_render = not (outside or pier or name in ('Underside','Parked','SkiDetail'))
        objects['Harbor'].hide_render = not (boarding or pier or name in ('LandingView','SkiDetail'))
        objects['Pilot'].location = STOW if boarding else V((0,0,0))
        point_at(cam,eye,target)
        cam.data.type = 'ORTHO' if lens<0 else 'PERSP'
        cam.data.ortho_scale = -lens if lens<0 else 1
        cam.data.lens = max(1,lens)
        scene.cycles.samples = 16 if outside else 10
        scene.render.resolution_x, scene.render.resolution_y = (1152,900) if outside or name=='Parked' else (1280,720)
        if name == 'PierFPV':
            scene.render.resolution_x, scene.render.resolution_y = 1200,1200
        if '--draft' in sys.argv:
            scene.render.resolution_percentage = 65
            scene.cycles.samples = 5
        place_sun(*sun,scene.render.resolution_x/scene.render.resolution_y)
        scene.render.filepath = str(CACHE/(name+".png"))
        bpy.ops.render.render(write_still=True)


if "--review" not in sys.argv:
    build()
if "--build-only" not in sys.argv:
    preview()
audit()
