"""The rose of B-612. One unit is the 22 m solid radius. Blender +Z is the summit."""
import json
import random
import struct
import sys
import zlib
from math import atan2, asin, cos, pi, sin, sqrt, tau
from pathlib import Path

import bmesh
import bpy
import numpy as np
from mathutils import Matrix
from mathutils.bvhtree import BVHTree

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parent))
import common
from common import (
    LOOKDEV, WORLDS_ASSETS, V, X, Y, Z, add_cyl, add_glass_mat, add_lathe, add_rock,
    add_tube, build_uv_sphere, export_glb, fbm3, height_to_normal,
    link_mesh, make_planet_material, ridged3, surface_frame, textured_prop_mat,
)

rng = random.Random(61202)
RINGS = 46
BASE = 1.010
CLOCHE = .195
BELL_RADIUS = .070
SPADE_LENGTH = .125
# Plate coordinates are in the 1024 x 576 full-sphere study. Use the camera
# rays only as sculpting guides. All joints and free spans are real 3D geometry.
DISTANCE, ELEVATION = 2.38, .72
EYE = V((0, -cos(ELEVATION), sin(ELEVATION)))
UP = EYE.cross(X)
FOCAL = 198*sqrt(DISTANCE**2-1)


def station(x, y, depth=None, r=1):
    tangent = (X*(x-512) + UP*(306-y))/FOCAL
    if depth is None:
        k = tangent.length_squared
        depth = (DISTANCE*k + sqrt(max(0, r*r-k*(DISTANCE**2-r*r))))/(1+k)
    return EYE*depth + tangent*(DISTANCE-depth)


# The summit has a small level bed. The relief blends back into the sphere below it.
CRATERS = [
    ((.19, -.95, .15), .158, .066), ((-.45, -.82, -.23), .148, .051),
    ((.03, -.91, -.54), .225, .092), ((-.85, -.24, .41), .161, .060),
    ((.77, .43, -.44), .237, .092), ((-.24, .81, -.38), .255, .114),
    ((-.44, -.18, -.81), .174, .065), ((.42, .72, .52), .187, .081),
    ((-.86, .33, -.30), .204, .091), ((.91, -.13, .30), .121, .053),
    ((-.31, -.86, .45), .102, .043), ((-.11, -.98, .03), .084, .037),
    ((.67, -.72, -.16), .095, .049), ((-.42, .29, -.85), .282, .103),
]
VENTS = [(station(x, y, r=1+size*.55).normalized(), size) for x, y, size in [
    (633, 237, .187), (358, 414, .183), (650, 418, .156),
]]


def ramp(a, b, x):
    t = np.clip((x-a)/(b-a), 0, 1)
    return t*t*(3-2*t)


def distance(x, y, z, n):
    return np.sqrt(np.maximum(0, 2 - 2*(x*n.x+y*n.y+z*n.z)))


def relief(x, y, z):
    """Warped bedding planes with an eroded step on one side of each outcrop."""
    fault = fbm3(x, y, z, 3.6, 4, seed=211)
    rubble = ridged3(x, y, z, 7.1, 3, seed=217)
    strata = 11*z + 3.5*x - 1.7*y + 2.1*fault + .51*rubble
    ledge = np.tanh(5*np.sin(strata*3.1))
    ravine = np.exp(-((fault + .25*rubble - .08)*12)**2)
    # Fracture shelves at two scales. Additional sharp steps survive the coarse
    # mesh as ridgelines in the tangent bake.
    breccia = ridged3(x, y, z, 15.8, 2, seed=385)
    h = (.050*fault + .033*(rubble-.49) + .009*ledge - .013*ravine
         + .019*(breccia-.45) + .009*np.clip(11*(fault-.175), -1, 1))
    pits = np.zeros_like(x)
    lips = np.zeros_like(x)
    for loc, radius, depth in CRATERS:
        u = distance(x, y, z, V(loc).normalized())/radius + .26*fault + .24*(rubble-.56)
        bowl = ramp(.99, .14, u)
        lip = np.exp(-((u-1.04)/.157)**2)
        h += depth*(.22*lip - .74*bowl)
        pits += bowl
        lips += lip
    # A separate, radially tessellated shell gives the cones real overhanging rims.
    for n, r in VENTS:
        h *= ramp(.50, 1.34, distance(x, y, z, n)/r)
    h *= 1-.82*ramp(.893, .976, z)
    h *= 1-ramp(.978, .995, z)
    return h, fault, rubble, pits, lips, strata, ledge, ravine


def vent_field(theta, d):
    """Bifurcating ribs of eroded scoria. No incandescent runnels on the slopes."""
    a = theta + .061*np.sin(8*d+3*theta) + .021*np.cos(16*d-4*theta)
    ridge = .54*np.sin(11*a+1.4*d)+.32*np.cos(17*a-3*d)+.24*np.sin(7*a)
    return ridge, np.cos(5*theta+.13)*.46 + np.sin(9*theta)*.31 + .19*ridge


def occlusion(height, lat):
    """Approximate hemispherical visibility from the maximum horizon in eight directions."""
    shade = np.zeros_like(height)
    meridian = np.abs(np.gradient(lat, axis=0))
    parallel = np.maximum(.12, np.cos(lat))*tau/height.shape[1]
    for u, v in [(1,0), (0,1), (1,1), (-1,1)]:
        metric = np.sqrt((u*parallel)**2+(v*meridian)**2)
        for side in (-1, 1):
            horizon = np.zeros_like(height)
            for step in (2, 5, 13, 30):
                span = step*metric
                above = np.roll(height, (side*step*v, side*step*u), (0, 1))-height
                horizon = np.maximum(horizon, (above-.5*span*span)/span)
            shade += horizon / np.sqrt(1+horizon*horizon)
    return 1 - .106*shade*ramp(1, .997, np.abs(np.sin(lat)))


def contact_ao(x, y, z):
    """Ray-test the actual root and masonry meshes at quarter resolution, then interpolate."""
    occluders = bpy.context.scene.objects
    trees = [BVHTree.FromObject(occluders[name], bpy.context.evaluated_depsgraph_get())
             for name in ('BaobabRoots', 'Sanctuary')]
    # A short angled ray fan resolves the contact shadow below a root or wall.
    fan = [V((.77*cos(a), .77*sin(a), .638)) for a in (j*tau/6 for j in range(6))]
    rays = np.dstack([v[::4, ::4] for v in (x, y, z)])
    ao = np.zeros(rays.shape[:2], dtype='f')
    for i, j in np.ndindex(ao.shape):
        n = V(rays[i,j])
        p = n*(radius(n)+.0012)
        frame = surface_frame(n)
        for tree in trees:
            if tree.find_nearest(p, .082)[0] is None:
                continue
            for d in fan:
                reach = tree.ray_cast(p, frame@d, .102)[3]
                if reach is not None:
                    ao[i,j] += (1-reach/.102)/6
    for axis in (0,1):
        blurred = (.24*np.roll(ao, -1, axis)+.52*ao+.24*np.roll(ao, 1, axis))
        ao = np.repeat(blurred, 4, axis=axis)
        t = (np.arange(ao.shape[axis], dtype='f')%4)*.25
        ao += (np.roll(ao,-4,axis)-ao)*(t if axis==1 else t[:, None])
    return np.minimum(1, ao)


def indexed_png(label, indices, palette):
    """Lossless palette PNG for the discrete PBR samples. Keep 2K texel density on mobile."""
    def chunk(tag, data):
        return struct.pack(">I", len(data))+tag+data+struct.pack(">I", zlib.crc32(tag+data))
    h, w = indices.shape
    rows = b"".join(bytes(1)+row.tobytes() for row in indices)
    header = struct.pack(">IIBBBBB", w, h, 8, 3, 0, 0, 0)
    path = common.CACHE / f"PlanetRose_{label}.png"
    path.write_bytes(bytes.fromhex('89504e470d0a1a0a') + chunk(b'IHDR', header)
                     + chunk(b'PLTE', palette.tobytes()) + chunk(b'IDAT', zlib.compress(rows, 9))
                     + chunk(b'IEND', b''))
    bpy.data.images[path.name].reload()


def angle_at(t):
    """Reserve more latitude samples per metre at the tiny north-pole sanctuary."""
    return t - .83*np.sin(t)*np.exp(-.77*t*t)


def north_uv(v):
    t = np.linspace(0, pi, 4097)
    return 1-np.interp((1-v)*pi, angle_at(t), t)/pi


def bake_world():
    # Inverse of the piecewise-linear UVs on the horizontal mesh bands.
    bands = np.linspace(0, 1, RINGS+1)
    u = (np.arange(2048, dtype='f')+.5)/2048
    v = 1-(np.arange(1024, dtype='f')+.5)/1024
    lat = (np.interp(v, north_uv(bands), bands).astype('f')-.5)*pi
    lon, lat = np.meshgrid((u-.5)*tau, lat)
    x, y, z = np.cos(lon)*np.cos(lat), np.sin(lon)*np.cos(lat), np.sin(lat)

    h, fault, rubble, pits, lips, strata, ledge, ravine = relief(x, y, z)
    flakes = fbm3(x, y, z, 27, 4, seed=223)
    grit = fbm3(x, y, z, 103, 2, seed=227)
    cap = z>.90
    grain = ramp(.90,.99,z[cap])
    flakes[cap] += grain*.95*fbm3(x[cap], y[cap], z[cap], 166, 3, seed=268)
    grit[cap] += grain*1.12*fbm3(x[cap], y[cap], z[cap], 690, 2, seed=73)
    grit += .24*np.random.default_rng(1002).standard_normal(x.shape).astype('f')
    # Split shelves into plates. Absolute faults give sharp ridgelines and
    # asymmetric scarps, while their broken edges collect dark fines.
    shear = fbm3(x, y, z, 9.7, 3, seed=311)
    splinter = ridged3(x, y, z, 48, 3, seed=183)
    bedding = np.sin(8*strata+1.6*flakes+.21*grit)
    split = np.exp(-np.square(5*bedding))*ramp(-.18, .41, flakes-.39*fault)
    seam = shear + .105*flakes + .028*grit
    crack = np.exp(-(seam*28)**2)*ramp(-.27, .17, flakes + .4*fault)
    joint = np.tanh(12*seam)
    shelf = np.tanh(6*(flakes-.17*shear-.12))
    chips = ramp(.63, .94, rubble + .18*grit)
    pores = ramp(-.32, -.77, grit + .3*flakes)
    # Sheared planes split the fine sediment into tilted flakes and dark dry joints.
    plane = np.minimum(np.abs(fault+.079*shear+.048*flakes),
                       np.abs(.66*shear+.39*fault-.146+.033*grit))
    edge = np.exp(-np.square(plane*47))*ramp(-.36,.23,rubble-.4)
    plate = np.clip(8*(plane-.08),-.69,.45)
    detail = (.32*flakes + .19*grit + .51*rubble + .27*ledge + .078*bedding
              - .48*crack - .26*split - .20*chips - .23*pores - .22*ravine
              + .46*joint + .22*shelf + .33*splinter + .67*plate - .51*edge)
    ao = occlusion(h+.0042*detail, lat)
    ao -= .12*pits + .26*crack + .15*split + .085*chips + .24*edge
    value = (37*fault + 26*(rubble-.55) + 28*flakes + 21*grit + 20*lips + 8*ledge
             - 23*pits - 65*crack - 20*chips - 29*split - 15*ravine - 24*pores
             + 10*joint + 6*shelf + 15*(splinter-.45) + 20*plate - 47*edge)
    albedo = np.array([176, 118, 92], 'f') + value[..., None]*np.array([0.98, 0.86, 0.78], 'f')
    albedo += (6*bedding + 12*flakes)[..., None]*np.array([0.84, 0.80, 0.76], 'f')
    ember = np.zeros_like(albedo)
    rough = .86 + .068*flakes + .042*rubble + .022*ledge
    for n, radius in VENTS:
        frame = surface_frame(n)
        a, b = frame@X, frame@Y
        theta = np.arctan2(x*b.x+y*b.y+z*b.z, x*a.x+y*a.y+z*a.z)
        d = distance(x, y, z, n)/radius
        ridge, notch = vent_field(theta, d)
        ash = ramp(1.27, .22, d + .185*ridge + .23*flakes + .088*grit)
        ash = np.maximum(ash, ramp(.64, .27, d))
        basalt = np.array([58, 52, 48], 'f') + (18*ridge+18*grit+20*flakes)[..., None]
        albedo += (basalt-albedo)*ash[..., None]
        detail += ash*(.61*ridge+.24*grit+.18*np.sin(31*theta+6*d))
        throat = d + .014*notch + .005*grit
        pool = ramp(.145, .079, throat)
        fissure = np.exp(-np.square((throat-.145)/.024))
        glow = (.52*pool + .66*fissure + .15*ramp(.190,.140,throat))
        glow *= np.clip(.83+.13*grit+.24*ridge-.33*notch, .22, 1.18)
        ember += glow[..., None]*np.array([255, 72, 7], 'f')
        ember += (glow**3)[..., None]*np.array([0, 92, 26], 'f')
        rough -= .15*ash
        ao -= .19*ash + .14*ramp(.27, .05, d)

    contact = contact_ao(x, y, z)
    ao -= .54*contact
    albedo *= 1-.28*contact[..., None]

    # Sample tangent slopes on a non-uniform grid with extra precision near the flat normal.
    metric = np.cos(lat)*(tau/lat.shape[1])/np.abs(np.gradient(lat, axis=0))
    nm = height_to_normal(detail, np.arccos(np.clip(metric, .40, 1)), strength=1.05)/127.5 - 1
    slope = nm[..., :2]/np.maximum(.01, nm[..., 2:])
    steps = np.clip(np.rint(5*np.arcsinh(4*slope)/2.7), -5, 5).astype('i')
    normal_id = ((steps[..., 0]+5)*11+steps[..., 1]+5).astype('B')
    dx, dy = np.mgrid[-5:6, -5:6].astype('f')
    lut = np.stack((np.sinh(dx*2.7/5)/4, np.sinh(dy*2.7/5)/4, np.ones_like(dx)), -1)
    lut /= np.linalg.norm(lut, axis=-1, keepdims=True)
    normals = ((lut.reshape(-1, 3)+1)*127.5+.5).astype('B')
    # Occlusion is independent of roughness. Pack them together through common's glTF hook.
    shade = np.clip(np.rint(9*(1-ao)), 0, 8).astype('B')
    finish = np.clip(np.rint(16*(rough-.625)), 0, 6).astype('B')
    orm_id = shade*7+finish
    o, r = np.mgrid[:9, :7]
    orm = np.stack((255-28*o, 159+16*r, 0*r), -1).reshape(-1, 3).astype('B')
    mat = make_planet_material("RoseCaldera", "PlanetRose", albedo, orm[orm_id, 1]/255,
                               normals[normal_id], ao=orm[orm_id, 0]/255, emissive=ember,
                               emissive_strength=4.5, emissive_jpg=False)
    indexed_png("Normal", normal_id, normals)
    indexed_png("ORM", orm_id, orm)
    return mat


def build_surface():
    placeholder = bpy.data.materials.new('Pending terrain bake')
    ob = build_uv_sphere('RoseBody', placeholder, lambda n: 1, segs=84, rings=RINGS)
    bm = bmesh.new()
    bm.from_mesh(ob.data)
    bmesh.ops.remove_doubles(bm, verts=list(bm.verts), dist=.000001)
    coords = np.asarray([tuple(v.co) for v in bm.verts])
    for v, h in zip(bm.verts, relief(*coords.T)[0]):
        v.co *= 1 + h
    uv = bm.loops.layers.uv.active
    for n, size in VENTS:
        frame = surface_frame(n)
        last = None
        # Radius in angular units, rise above the unperturbed rock, flute amplitude.
        for rho, height, amp in [(1.28,-.20,.0), (.91,.026,.037), (.67,.101,.074),
                                 (.44,.265,.096), (.227,.557,.051), (.178,.546,.044),
                                 (.139,.483,.022), (.061,.39,.022), (0,.38,0)]:
            ring = []
            for j in range(32):
                a = tau*j/32
                ridge, notch = vent_field(a, rho)
                d = size*rho*(1 + .113*ridge - .068*notch)
                side = frame@V((cos(a), sin(a), 0))
                axis = n*cos(d) + side*sin(d)
                # A leeward notch tilts the opening away from a head-on disc.
                bevel = side.dot((EYE-n*n.dot(EYE)).normalized())*min(rho,.2)*.42
                r = 1+size*(height + amp*(ridge+.24*sin(19*a) + notch)
                           + bevel*(1-min(1, max(0,rho-.21)*3)))
                ring.append(bm.verts.new(axis*r) if rho or not ring else ring[0])
            if last:
                for j in range(len(ring)):
                    rim = (last[j-1], last[j], ring[j])
                    f = bm.faces.new(rim + (ring[j-1],) if rho else rim)
                    for loop in f.loops:
                        p = loop.vert.co.normalized()
                        loop[uv].uv = (.5+atan2(p.y, p.x)/tau, .5+asin(p.z)/pi)
                if rho in (.227, .178):
                    for j in range(len(ring)):
                        bm.edges.get((ring[j-1], ring[j])).smooth = False
            last = ring
    bmesh.ops.triangulate(bm, faces=list(bm.faces))
    for f in bm.faces:
        f.smooth = True
    loops = [loop for face in bm.faces for loop in face.loops]
    for loop, v in zip(loops, north_uv(np.array([loop[uv].uv.y for loop in loops]))):
        loop[uv].uv.y = v
    bm.normal_update()
    bm.to_mesh(ob.data)
    tree = BVHTree.FromBMesh(bm)
    bm.free()
    return tree


def radius(n):
    return ground.ray_cast(n*1.6, -n)[0].length


def painted_mesh(name, bm, mat, smooth=True, scale=5):
    """Multiply baked PBR by linear COLOR_0 to batch differently stained parts together."""
    tree = mat.node_tree
    dest = tree.nodes['Principled BSDF'].inputs['Base Color']
    color = tree.nodes.new("ShaderNodeVertexColor")
    color.layer_name = 'Tint'
    mix = tree.nodes.new("ShaderNodeMix")
    mix.data_type = 'RGBA'
    mix.blend_type = 'MULTIPLY'
    mix.inputs[0].default_value = 1.0
    tree.links.new(dest.links[0].from_socket, mix.inputs[6])
    tree.links.new(color.outputs['Color'], mix.inputs[7])
    tree.links.new(mix.outputs[2], dest)
    return link_mesh(name, bm, mat, smooth, scale)


def tint_after(bm, start, color):
    bm.verts.ensure_lookup_table()
    layer = bm.verts.layers.float_color.get('Tint') or bm.verts.layers.float_color.new('Tint')
    for i in range(start, len(bm.verts)):
        bm.verts[i][layer] = (*color, 1)


def catmull(points, steps):
    """Centrally differenced cubic through measured trunk stations."""
    line = [V(p) for p in points]
    samples = []
    for i, (p, q) in enumerate(zip(line, line[1:])):
        d0 = (q-line[max(0, i-1)])*.5
        d1 = (line[min(i+2, len(line)-1)]-p)*.5
        for k in range(steps):
            t = k/steps
            samples.append(p.lerp(q, t*t*(3-2*t)) + d0*(t*(1-t)**2) - d1*(t*t*(1-t)))
    return samples + [line[-1]]


def roots():
    bm = bmesh.new()
    uv = bm.loops.layers.uv.new("UVMap")
    tint = bm.verts.layers.float_color.new("Tint")

    def trunk(points, radii, sides, seed):
        """Parallel transport a fluted section. The spiral cambium follows the bend."""
        last = None
        along = seed*.37
        for i, p in enumerate(points):
            t = i/(len(points)-1)
            axis = (points[min(len(points)-1, i+1)] - points[max(0, i-1)]).normalized()
            if i:
                normal = (normal-axis*axis.dot(normal)).normalized()
            else:
                normal = axis.orthogonal().normalized()
            binormal = axis.cross(normal)
            ring = []
            twist = seed + 5*t + .89*sin(10*t + seed)
            for j in range(sides):
                a = j*tau/sides
                flute = 1 + .131*sin(4*a + twist) + .106*cos(3*a-1.25*twist) + .073*sin(6*a + 19*t)
                out = normal*cos(a) + binormal*sin(a)
                v = bm.verts.new(p + out*(radii[i]*flute))
                value = min(1, .78 + .98*(flute-1) + .126*sin(seed+8*t))
                value *= min(1, .8 + 4*(v.co.length-1)) if p.length < 1.09 else 1
                v[tint] = (value, value*.975, value*.952, 1)
                ring.append(v)
            if i:
                end = along + (p-points[i-1]).length*min(8, .15/max(.015, radii[i]))
                for j in range(sides):
                    k = (j+1)%sides
                    face = bm.faces.new((last[j], last[k], ring[k], ring[j]))
                    for loop, u, v in zip(face.loops, [j, j+1, j+1, j], [along, along, end, end]):
                        loop[uv].uv = (u/sides, v)
                along = end
            if (not i or i == len(points)-1) and radii[i] > .017:
                # Exposed ends at buttress junctions need wood across the cut.
                cap = bm.faces.new(ring if i else ring[::-1])
                for loop in cap.loops:
                    delta = loop.vert.co-p
                    loop[uv].uv = (3*delta.dot(normal),3*delta.dot(binormal))
            last = ring

    def burl(path, j, radius, toward):
        """Raised torn sapwood lip around a recessed black heartwood knot."""
        along = (path[j+1]-path[j-1]).normalized()
        width = toward.cross(along).normalized()
        axis = along.cross(width)
        last = None
        for r, depth, value in [(1.04,.50,.57), (.77,1.105,.85), (.48,1.17,.78),
                                (.36,1.131,.077), (.015,1.09,.035)]:
            ring = []
            for k in range(10):
                a = tau*k/10
                q = along*(.91*cos(a)) + width*(.68*sin(a))
                pos = path[j] + float(radius)*(axis*(depth+.066*sin(3*a)) + q*(r+.03*sin(5*a)))
                vert = bm.verts.new(pos)
                vert[tint] = (value, .89*value, .77*value, 1)
                ring.append(vert)
            if last:
                for k in range(10):
                    f = bm.faces.new((last[k-1], last[k], ring[k], ring[k-1]))
                    for loop in f.loops:
                        p = loop.vert.co-path[j]
                        loop[uv].uv = (p.dot(width)*2, p.dot(along)*2)
            last = ring

    def span(name, control, sides=8, steps=3):
        """A buttress spanning the limb, specified by plate x/y, depth and girth."""
        count = len(bm.verts)
        points = catmull([station(x, y, w) for x, y, w, _ in control], steps)
        widths = np.interp(np.arange(len(points))/steps, np.arange(len(control)),
                           [r for *_, r in control])
        phase = rng.uniform(-pi, pi)
        widths *= 1+.077*np.sin(np.arange(len(points))*.94 + phase)
        trunk(points, widths, sides, phase)
        bm.verts.ensure_lookup_table()
        extent = max(bm.verts[j].co.length for j in range(count, len(bm.verts)))
        print(f"[ARCH] {name} outer={extent:.4f}R")
        return points, widths

    def branch(parent, index, guide, width, sides=6, steps=3, tip=.0006):
        """Drape a fork over crags. The first joint lies inside the parent wood."""
        if sides <= 5:
            steps = min(2,steps)
        start = parent[index]
        path = catmull([start.normalized()] + [station(x,y).normalized() for x,y in guide], steps)
        phase = rng.uniform(0, tau)
        points, widths = [], []
        for j, n in enumerate(path):
            t = j/(len(path)-1)
            flank = n.cross(path[min(j+1,len(path)-1)]-path[max(0,j-1)]).normalized()
            wander = min(.014,width*.69)*sin(phase+j*1.01)*sin(t*pi)
            n = (n+flank*wander).normalized()
            w = tip + .90*(width-tip)*(1-t)**1.14*(1+.155*sin(15*t+phase))
            lift = w*(.61 + .23*sin(15*t+phase))+.007*sin(pi*t)**2
            p = n*(radius(n)+lift-.002*t**14)
            points.append(start.lerp(p, 1-max(0,1-j/(steps*1.5))**2))
            widths.append(w)
        points = [points[0]] + [a*.14 + b*.72 + c*.14
                                for a, b, c in zip(points, points[1:], points[2:])] + [points[-1]]
        trunk(points, widths, sides, phase)
        return points

    def whisker(parent, i, direction, spread, thickness=.013):
        # A pendant wiry fork splitting again at its crook.
        p = parent[i]
        a, b = direction, spread
        path = catmull([p, p+.23*a+.39*b, p+.51*a+.33*b,
                        p+.76*a+.69*b, p+.96*a+.61*b, p+1.12*a+.75*b], 2)
        trunk(path, [thickness*(1-.98*j/10)**1.21 for j in range(11)], 5, 3.5*i)
        q = path[5]
        side = catmull([q, q+.14*a-.15*b, q+.25*a+.10*b, q+.38*a-.19*b], 2)
        trunk(side, [thickness*.46*(1-.98*j/6) for j in range(7)], 4, i)

    def sinew(path, girths, lo, hi, facing, width, lift, seed):
        """Strand of the same trunk loosening from a burl and winding back into it."""
        pts, widths = [], []
        for j in range(lo,hi+1):
            t = (j-lo)/(hi-lo)
            tangent = (path[j+1]-path[j-1]).normalized()
            if j == lo:
                side = tangent.cross(facing).normalized()
            else:
                side = (side-tangent*side.dot(tangent)).normalized()
            a = .85*sin(t*6+seed)
            offset = side.cross(tangent)*cos(a) + side*sin(a)
            pts.append(path[j] + offset*((girths[j]*.77 + lift*sin(pi*t)**2)*min(1,(j-lo)*.6,(hi-j)*.6)))
            widths.append(width*(.81+.22*cos(14*t+seed)-.36*t))
        trunk(pts, widths, 5, seed)
        return pts

    # West shoulder: the stem bends away in depth before turning in under the
    # joint. Three leaders split off towards the crown, heart and western wall.
    left, lw = span("west", [
        (432,211,.843,.030), (403,202,.866,.052), (379,197,.876,.074),
        (353,188,.840,.076), (327,191,.790,.083), (307,204,.716,.087),
        (292,223,.622,.056), (283,246,.538,.048), (287,270,.490,.041),
        (303,286,.534,.037), (322,294,.648,.028), (341,300,.749,.018),
        (361,302,.76,.003)], 12)
    burl(left, 15, lw[15]*.92, EYE+.76*X)
    burl(left, 10, lw[10]*.94, UP+.79*EYE)
    sinew(left,lw,3,25,UP-X,.033,.021,2)
    sinew(left,lw,6,29,EYE,.024,.034,7)
    spur, _ = span("west fork", [
        (289,243,.54,.029), (276,263,.492,.032), (273,288,.47,.018),
        (285,307,.466,.022), (302,322,.533,.014), (319,326,.573,.018),
        (333,317,.62,.005)], 7)
    whisker(spur,5,-UP*.23,-X*.072)
    whisker(spur,10,-UP*.23,X*.093,.010)
    whisker(left,26,-UP*.27,-X*.095,.009)
    high = branch(left,7,[(404,183),(421,168),(440,156),(454,161),(476,153),
                          (496,142)],.039,8)
    branch(high,8,[(443,141),(437,133),(447,126)],.016,5)
    branch(high,11,[(464,168),(478,165)],.009,4)
    middle = branch(left,5,[(402,201),(426,198),(444,214),(455,239),(471,258),
                            (501,264),(521,268),(545,274),(567,286),(585,284),
                            (602,297)],.048,9)
    fork = branch(middle,8,[(460,204),(480,197),(497,204),(514,204),(532,213)],.022)
    branch(fork,7,[(494,215),(506,228)],.009,5)
    branch(fork,5,[(481,185),(492,177)],.008,4,2)
    fork = branch(middle,15,[(470,278),(471,297),(483,316),(480,335),(487,352)],.027,7)
    twig = branch(fork,5,[(459,306),(451,322),(437,325)],.012,5)
    branch(twig,3,[(446,312),(438,313)],.004,4,2)
    branch(fork,9,[(470,326),(464,342)],.009,4)
    branch(middle,12,[(445,254),(447,272),(459,283)],.014,5)
    fork = branch(middle,19,[(523,285),(523,304),(518,323),(527,337),(532,357)],.023)
    branch(fork,8,[(508,338),(503,353)],.010,5)
    branch(fork,5,[(541,318),(554,329),(575,335)],.011,5)
    fork = branch(middle,19,[(531,259),(540,249),(539,235),(548,223)],.015,5)
    twig = branch(fork,6,[(557,245),(566,235)],.009,4)
    branch(twig,3,[(569,247),(577,242)],.004,4,2)
    branch(middle,26,[(569,300),(573,315)],.010,4)
    low = branch(left,8,[(376,218),(385,238),(391,250),(410,259),(419,276),
                         (422,296)],.049,8)
    fork = branch(low,4,[(364,233),(360,251),(350,264),(344,279)],.024,6)
    branch(fork,6,[(370,265),(366,285)],.010,4)
    fork = branch(low,9,[(389,270),(383,293),(384,307)],.019)
    branch(fork,4,[(399,284),(397,296)],.009,4)
    branch(low,14,[(435,276),(441,287)],.009,4)
    branch(left,30,[(335,281),(332,266),(347,251)],.017,5)
    branch(left,32,[(354,304),(367,301),(377,312)],.014,5)

    # A short loop on the far side of the north cap leaves the bell in open sky.
    north, nw = span("north-west", [
        (438,142,.625,.028),(418,130,.577,.052),(404,118,.543,.064),
        (383,117,.49,.060),(364,131,.428,.059),(352,150,.355,.039),
        (358,172,.313,.044),(375,190,.293,.030),(382,204,.29,.011)], 10)
    sinew(north,nw,2,18,UP-X,.022,.046,1.78)
    burl(north,9,nw[9]*.93,EYE+.20*UP-X*.27)
    branch(north,4,[(434,124),(449,117),(468,121),(482,117)],.024)
    branch(north,6,[(405,140),(393,149),(391,164)],.022)
    whisker(north,13,-UP*.186,X*.054,.012)
    loop, _ = span("north-west spur", [
        (367,128,.446,.020),(347,144,.44,.019),(327,158,.49,.012),
        (318,181,.557,.014),(326,195,.657,.012)],6)
    whisker(loop,6,-UP*.135,-X*.068,.009)

    east, ew = span("east", [
        (612,172,.71,.008),(638,184,.797,.032),(660,190,.848,.048),
        (679,185,.812,.074),(705,186,.749,.088),(724,205,.68,.072),
        (739,226,.577,.052),(742,247,.493,.043),(730,270,.415,.032),
        (708,284,.417,.032),(701,299,.506,.023),(689,316,.58,.009)], 12)
    burl(east,13,ew[13],EYE-X*.4)
    sinew(east,ew,3,26,EYE+UP,.031,.018,.4)
    vine = sinew(east,ew,12,31,X,.024,.049,1.75)
    whisker(vine,9,-UP*.242,X*.042,.009)
    whisker(east,25,-UP*.34,X*.094,.015)
    inner, _ = span("east return", [
        (740,245,.51,.032),(722,267,.60,.023),(704,279,.697,.024),
        (691,304,.699,.028),(686,329,.656,.019),(678,353,.607,.023),
        (696,351,.53,.017),(705,330,.396,.014),(703,315,.345,.009)], 7)
    whisker(inner,20,-UP*.263,X*.075,.012)
    twig = branch(inner,6,[(685,290),(670,289),(654,281)],.018)
    branch(twig,5,[(660,305),(654,318)],.008,4)
    fork = branch(east,9,[(668,205),(671,225),(667,241),(676,257),(675,267)],.031,7)
    branch(fork,6,[(682,232),(687,249),(683,263)],.012,5)
    branch(east,6,[(643,177),(629,182),(609,176)],.021)
    branch(east,9,[(662,163),(647,153),(629,149),(621,143)],.024)
    span("east crown", [(680,190,.769,.030),(670,158,.626,.026),
        (658,145,.575,.019),(642,145,.565,.014),(630,140,.567,.008),
        (611,140,.554,.003)], 7)

    south, so = span("south-east", [
        (550,463,.641,.030),(574,482,.747,.049),(597,501,.705,.062),
        (619,505,.637,.071),(643,497,.569,.049),(663,493,.466,.035),
        (674,474,.405,.024),(681,453,.321,.027),(697,431,.29,.019),
        (696,402,.273,.012),(681,395,.286,.008)], 9)
    sinew(south,so,3,23,-UP+X,.023,.042,7)
    burl(south,9,so[9],EYE)
    whisker(south,9,-UP*.113-X*.148,-UP*.054,.012)
    whisker(south,23,UP*.252,X*.082,.012)
    vein = branch(south,4,[(553,466),(536,454),(535,431),(524,418),(517,405),
                           (502,397),(496,382)],.038,7)
    branch(vein,9,[(545,421),(550,408),(565,399)],.016,5)
    branch(vein,14,[(528,397),(532,384)],.012,5)
    fork = branch(vein,6,[(514,465),(494,456),(480,444),(462,441),(443,428),(430,425)],.027)
    branch(fork,9,[(479,432),(470,413)],.012,5)
    branch(fork,6,[(468,460),(448,457)],.010,5)
    fork = branch(south,5,[(580,471),(577,456),(585,441),(576,429),(576,417)],.029)
    branch(fork,9,[(598,436),(611,419)],.013,5)
    branch(south,5,[(565,485),(539,480),(526,474),(509,478)],.024)
    west, ww = span("south-west", [
        (336,338,.613,.022),(319,353,.594,.023),(313,376,.511,.027),
        (326,407,.42,.022),(334,434,.395,.029),(338,459,.36,.042),
        (369,474,.327,.044),(389,472,.373,.029),(413,464,.467,.038),
        (431,470,.475,.012)], 8)
    sinew(west,ww,4,24,-X,.019,.041,3.51)
    whisker(west,6,-UP*.193,-X*.061,.012)
    whisker(west,18,-UP*.079+X*.104,-X*.067,.010)
    band, _ = span("southern cusp", [
        (403,467,.444,.022),(416,496,.398,.020),(436,505,.336,.016),
        (458,497,.316,.011),(471,491,.278,.007)], 6)
    whisker(band,5,X*.202,-UP*.102,.011)
    branch(west,23,[(420,467),(444,465),(469,477),(483,474)],.019)
    branch(west,1,[(342,353),(361,359),(369,378)],.019,5)

    # Feeder roots leave the outer bends and die out at the next fissure.
    branch(middle,24,[(558,269),(576,275),(584,268)],.009,4)
    branch(low,10,[(402,263),(405,278),(413,287)],.010,5)
    branch(vein,5,[(549,449),(554,435),(567,428)],.010,4)
    branch(high,13,[(460,148),(473,140),(474,133)],.007,4)
    branch(left,31,[(335,312),(341,323),(346,328)],.013,5)
    branch(east,8,[(660,213),(655,221),(655,229)],.013,5)
    branch(south,5,[(590,457),(600,448),(599,436)],.015,5)

    # Continue past both horizons, with winding, bifurcated anchors on the
    # opposite hemisphere. Local tangents keep these off the summit and vents.
    def creep(p, target, width, seed, count=16, sides=6):
        a, b = p.normalized(), target.normalized()
        transverse = a.cross(b).normalized()
        pts, widths = [], []
        for i in range(count+1):
            t = i/count
            wave = (.060*sin(11*t+seed)+.014*sin(21*t+seed))*sin(pi*t)
            wave *= min(1,(a-b).length*1.51)
            d = (a.slerp(b,t) + transverse*wave).normalized()
            flare = min(1, .27+.31*i) if count>10 else 1
            w = width*(1-.968*t)**.81*(1+.12*sin(13*t+seed))*flare
            q = d*(radius(d) + w*(.78+.22*sin(11*t)) + .018*sin(pi*t)-.003*t**9)
            pts.append(p.lerp(q, min(1,i/3)))
            widths.append(w)
        trunk(pts,widths,sides,seed)
        return pts

    for i, (p, a, b) in enumerate([
        (north[17],.02,.19), (north[12],-.27,-.11), (left[23],-.56,-.45),
        (west[11],.01,-.40), (band[8],.43,-.58), (south[13],.42,-.22),
        (south[24],-.12,.08), (east[23],.37,.36), (east[16],-.18,.53),
    ]):
        goal = X*a+UP*b-EYE*sqrt(1-a*a-b*b)
        path = creep(p, goal, .063+.013*sin(i*2.7), i*1.29, 21, 6)
        for j, sign in ((9,1), (15,-1)):
            lateral = path[j].cross(path[j+1]-path[j-1]).normalized()*sign
            tip = creep(path[j],path[j+4]+lateral*.32,.026,j+i,8,4)
            creep(tip[5],tip[7]-lateral*.06+UP*.14,.009,j-i,5,4)
        if i in (0, 1, 3, 5, 6, 7):
            creep(path[17],goal-lateral*.206,.015,1.1*i,7,4)

    # Check all wood before adding the tool, which shares its material.
    extent = max(v.co.length for v in bm.verts)
    print(f"[ROOTS] maximum radius {extent:.5f}R")
    assert 1.18 <= extent <= 1.27, extent
    # The garden tool shares the grain tile, with a much smaller, straight section.
    shaft = [spade_point(0,0,z) for z in (.051, .075, .088, .179, .187, .194)]
    trunk(shaft, [SPADE_SCALE*r for r in (.0063,.0068,.0056,.0053,.0062,.0058)], 9, 2)
    grip = [spade_point(x,0,.224) for x in (-.021, -.013, .013, .021)]
    trunk(grip, [SPADE_SCALE*r for r in (.005,.006,.006,.005)], 8, 4)
    roots_tree = BVHTree.FromBMesh(bm)
    # Measure radial air under each lead arch, including any intervening strands.
    for name, arch in (("west", left), ("east", east)):
        rays = [p.normalized() for p in arch[12:27]]
        gap = max(roots_tree.ray_cast(d*radius(d), d)[3] or 0 for d in rays)
        print(f"[ARCH] {name} peak radial gap {gap:.4f}R")
        assert .14 <= gap <= .23, gap
    for n, size in VENTS:
        gap = roots_tree.find_nearest(n*radius(n))[3]
        print(f"[VENT] root distance from throat {gap:.4f}R")
        assert gap > size*.32
    painted_mesh("BaobabRoots", bm, bark_material())


def bark_material():
    """Sun-bleached pale ridges over umber checks, torn grain and dark heartwood."""
    v, u = np.mgrid[0:288, 0:288].astype('f')*tau/288
    ring = 1.4+.32*np.cos(v)
    x, y, z = ring*np.cos(u), ring*np.sin(u), .32*np.sin(v)
    wear = fbm3(x, y, z, 3.7, 4, seed=231)
    grain = fbm3(x, y, z, 22, 3, seed=256)
    grain += .16*np.random.default_rng(231).normal(size=u.shape).astype('f')
    phase = 7*u + 1.7*wear + 1.13*np.sin(2*v+4*u) + .56*np.sin(8*u-2*v)
    split = np.exp(-np.square(4.6*np.sin(phase)+.65*grain))
    plates = np.exp(-np.square(6*np.sin(6*v+3*u+1.9*wear)+grain))*ramp(-.10, .38, wear)
    fibre = np.cos(4*phase + 2*wear)
    val = 66*wear + 49*grain - 82*split - 58*plates + 18*fibre + 13*np.cos(2*phase)
    albedo = np.array([124, 104, 84], 'f') + val[..., None]*np.array([.98, .92, .82], 'f')
    moss = ramp(.16, .46, wear - .35*split - .20*plates) * ramp(-.08, .34, grain) * .38
    albedo += (np.array([96, 110, 68], 'f') - albedo) * moss[..., None]
    height = .56*wear + .18*grain - .49*split - .32*plates + .076*fibre
    dy, dx = [(np.roll(height, -1, i)-np.roll(height, 1, i))*1.23 for i in (0, 1)]
    nm = np.dstack((-dx, dy, np.ones_like(dx)))
    nm /= np.linalg.norm(nm, axis=2, keepdims=True)
    return make_planet_material("Ancient baobab", "RoseBark", albedo, np.clip(.848+.095*grain,.78,.92),
                                (nm+1)*127.5, ao=1-.57*split-.36*plates)


def smoke_plumes():
    """Soft clusters of crossed ash puffs, thinning as they drift away from a lip."""
    smoke = bmesh.new()
    uv = smoke.loops.layers.uv.new("UVMap")
    for k, (n, size) in enumerate(VENTS):
        frame = surface_frame(n)
        drift = [UP*.51-X*.25, UP*.31-X*.47, UP*.13+X*.32][k]
        # Each puff has three soft, oblique sections. No long, bright edge
        # when seen from beside a plume, even on the far side of the planet.
        for i, (height, width) in enumerate([
                (.56,.137), (.70,.18), (.87,.223), (1.06,.26), (1.27,.34), (1.53,.40)]):
            t = i/5
            wind = frame@V((.091*sin(13*t+k),.116*sin(9*t-.7*k),0))*t**.6
            center = n*(1+size*height) + (wind+drift*t**1.47)*size
            for j in range(3):
                a = j*pi/3 + .73*i + .27*k
                tangent = frame@V((cos(a),sin(a),0))
                up = n*.95 + n.cross(tangent)*(.48*cos(a+i))
                p = center + tangent*size*width*.12*sin(i+4*j)
                pts = [p+(tangent*x+up*y)*size*width for x,y in ((-1,-1),(1,-1),(1,1),(-1,1))]
                face = smoke.faces.new([smoke.verts.new(q) for q in pts])
                for loop, u, v in zip(face.loops,[0,1,1,0],[0,0,1,1]):
                    loop[uv].uv = ((i%3+u)/3,(i//3+v)/2)
    v, u = np.mgrid[:192,:288].astype('f')
    tier = u//96+3*(1-v//96)
    x,y = (u%96-47.5)/47.5, (47.5-v%96)/47.5
    noise = fbm3(x+.13*np.sin(y*6), y, tier, 3.5, 5, seed=912)
    wisp = ramp(.99,.19,np.hypot(x,y)+.32*noise)*ramp(1,.72,np.maximum(abs(x),abs(y)))
    opacity = np.clip(42+61*noise,0,69)*wisp*(1-.87*(tier/5)**1.5)
    gray = 118+35*noise
    gold = ramp(1.5,0,tier)
    mist = make_planet_material("RoseAsh", "RoseSmoke",
                                np.dstack((gray+50*gold,.99*gray,gray-45*gold,opacity)),
                                np.full_like(gray, .96), np.full((*gray.shape, 3), [128,128,255]),
                                emissive=common.srgb_bytes((1+.08*noise)[...,None]*(.35,.34,.33)),
                                emissive_strength=.52, emissive_jpg=False,
                                alpha_mode="BLEND", double_sided=True)
    link_mesh("VentWisps", smoke, mist)


def terrace(guide, count, courses, height):
    """Interlock staggered courses along an arc-length parametrised, undulating bed."""
    curve = catmull([station(x,y).normalized() for x,y in guide], 10)
    arc = np.cumsum([0]+[(b-a).length for a,b in zip(curve,curve[1:])])
    arc *= count/arc[-1]

    def at(s):
        i = min(len(curve)-2, max(0, np.searchsorted(arc,s)-1))
        return curve[i].lerp(curve[i+1], (s-arc[i])/(arc[i+1]-arc[i])).normalized()

    def foot(t):
        return .50*radius(at(t))+.25*(radius(at(t-.43))+radius(at(t+.43)))

    for course in range(courses):
        shift = .46*(course%2)
        marks = [i+shift+rng.uniform(-.128,.128) for i in range(count+1)]
        marks[0], marks[-1] = .172*course, count-.13*course
        for a,b in zip(marks,marks[1:]):
            n = at((a+b)/2)
            frame = surface_frame(n, n.cross(at(b)-at(a)))
            ra,rb = foot(a),foot(b)
            r = (ra+rb)/2 + height*(course+.24)
            # A battered face exposes the joints on the steep flank.
            batter = 0 if courses == 4 else .44
            yield n*r+(frame@Y)*(height*course*batter), frame, (at(b)-at(a)).length*r, (rb-ra)/2, course


def masonry(blocks, layer, grasses):
    runs = [
        ([(549,118),(576,126),(596,138),(599,148),(581,162),
          (554,169),(531,178),(519,191)], 21, 4, .014, .034),
        ([(329,335),(350,324),(365,325),(388,334),(411,334),(433,327)], 11, 3, .018, .032),
        ([(556,389),(580,376),(606,358),(632,347),(652,346),(674,357)], 12, 3, .019, .032),
    ]
    for guide, count, courses, h, depth in runs:
        for p, frame, width, slope, course in terrace(guide, count, courses, h):
            # Broken arrises, dark undersides and lapped joints in flat limestone.
            notch = rng.uniform(.26,.76)
            plan = [(-.96,-.94),(notch,-1),(1,-.57),(1,.93),(-.92,.98)]
            if rng.random()<.5:
                plan = [(-x,-y) for x,y in plan]
            plan = [(x+rng.uniform(-.081,.081), y+rng.uniform(-.12,.12)) for x,y in plan]
            value = rng.uniform(.36,.83)
            hue = rng.uniform(.88,1.12)
            last = None
            for scale, z, shade in [(.94,-.60 if course else -.98,.24), (1,.20,.9), (.833,.55,1)]:
                ring = []
                for x,y in plan:
                    offset = V((x*width*.526*scale, y*depth*.5*scale,
                                x*slope*scale + h*(z+rng.uniform(-.135,.135))))
                    vert = blocks.verts.new(p+frame@offset)
                    v = shade*value
                    vert[layer] = (v*hue, v, .985*v/hue, 1)
                    ring.append(vert)
                if last:
                    for i in range(len(ring)):
                        blocks.faces.new((last[i-1],last[i],ring[i],ring[i-1]))
                elif course:
                    blocks.faces.new(ring[::-1])
                last = ring
            blocks.faces.new(last)
            if course == 0 and rng.random() < .76:
                grasses.append((p+(frame@Y)*depth*rng.choice([-.60,.63])).normalized())


def stone_material():
    """Fractured feldspar, iron-stained faults and crushed grit shared by the wall and scarp."""
    v, u = np.mgrid[:192,:192].astype('f')*tau/192
    ring = 1.4+.58*np.cos(v)
    x, y, z = ring*np.cos(u), ring*np.sin(u), .58*np.sin(v)
    slab = fbm3(x, y, z, 2.3, 4, seed=237)
    shale = ridged3(x, y, z, 6, 3, seed=301)
    grit = fbm3(x, y, z, 27, 2, seed=315)
    grit += .35*np.random.default_rng(2309).normal(size=u.shape).astype('f')
    fault = np.exp(-np.square(19*(slab+.048*grit+.096*shale)))*ramp(.26,.53,shale)
    pores = ramp(-.40,-.91,grit + .3*slab)
    value = 56*slab + 63*grit + 34*(shale-.5) - 71*fault - 41*pores
    color = np.array([156, 150, 140], 'f') + value[..., None]
    bump = .34*slab + .42*shale + .23*grit - .37*fault - .32*pores
    dy, dx = [(np.roll(bump,-1,i)-np.roll(bump,1,i))*1.55 for i in (0,1)]
    nm = np.dstack((-dx, dy, np.ones_like(dx)))
    nm /= np.linalg.norm(nm, axis=2, keepdims=True)
    return make_planet_material("RoseStone", "RoseStone", color, .84+.084*shale+.047*grit,
                                (nm+1)*127.5, ao=1-.48*fault-.34*pores)


def sanctuary():
    blocks = bmesh.new()
    layer = blocks.verts.layers.float_color.new("Tint")
    grasses = []
    masonry(blocks, layer, grasses)
    # A single half-buried, asymmetrical flag of the native rock under the rim.
    plan = []
    for i in range(21):
        a = i*tau/21
        d = rng.uniform(.089,.118)
        plan.append(V((d*cos(a), d*sin(a)*.98, 0)))
    last = None
    for scale, level, shade in [(1.23,.983,.50), (1,1.003,.84), (.92,BASE,1)]:
        ring = []
        for q in plan:
            z = level + rng.uniform(-.0029,.0006)
            vert = blocks.verts.new(q*scale + Z*z)
            vert[layer] = (.94*shade, .54*shade, .34*shade, 1)
            ring.append(vert)
        if last:
            for i in range(len(ring)):
                blocks.faces.new((last[i-1],last[i],ring[i],ring[i-1]))
        last = ring
    blocks.faces.new(last)
    mark = len(blocks.verts)
    # Wedge-shaped shards break up the silhouette more cheaply than icospheres.
    for i in range(191):
        angle = rng.uniform(.091,.47) if i<75 else rng.uniform(.33, 2.99)
        a = rng.uniform(0,tau)
        d = V((cos(a)*sin(angle),sin(a)*sin(angle),cos(angle)))
        if any((d-n).length < r*.91 for n,r in VENTS):
            continue
        p = d*radius(d)
        size = rng.uniform(.003,.019) if i<75 else rng.uniform(.008,.041)
        frame = surface_frame(d) @ Matrix.Rotation(rng.uniform(0,tau),3,'Z')
        ring = [blocks.verts.new(p + frame@V((size*cos(a),size*.72*sin(a),-.25*size)))
                for a in (0,1.24,2.62,3.69,5.05)]
        a,b = [blocks.verts.new(p + frame@V((s*size, .11*size, rng.uniform(.30,.73)*size)))
               for s in (-.37,.43)]
        for face in [(ring[0],ring[1],b),(ring[1],ring[2],a,b),(ring[2],ring[3],a),
                     (ring[3],ring[4],b,a),(ring[4],ring[0],b)]:
            blocks.faces.new(face)
    tint_after(blocks, mark, (.86, .49, .31))
    mark = len(blocks.verts)
    add_lathe(blocks, Z*BASE, Z, [(.067,.003),(.066,.005),(.046,.008),(0,.010)], 24)
    for i in range(22):
        a = rng.uniform(0, tau)
        if i < 13:
            p = SPADE + V((.018*cos(a), .012*sin(a), .0002))
            add_rock(blocks, p, .012, .009, rng.uniform(.003,.008), rng, 1)
        else:
            d = rng.uniform(.012,.056)
            p = Z*(BASE+.008) + V((d*cos(a), d*sin(a), 0))
            add_rock(blocks,p,.006,.005,.003,rng,1)
    tint_after(blocks, mark, (.15, .080, .042))
    stone = stone_material()
    blocks.normal_update()
    for edge in blocks.edges:
        if edge.is_manifold and edge.calc_face_angle() > .99:
            edge.smooth = False
    painted_mesh("Sanctuary", blocks, stone, True, 15.0)
    return grasses


def hardware():
    bm = bmesh.new()
    bm.verts.layers.float_color.new('Tint')
    add_lathe(bm, BASE*Z, Z, [
        (.075,-.0024),(.076,.0005),(.075,.0023),
        (.072,.0035),(.073,.0053),(.072,.0063),(.067,.0063),(.065,.003),
    ], 40)
    tint_after(bm, 0, (1, .583, .198))
    mark = len(bm.verts)
    # The blade is cupped across its width and shoulders down to a buried point.
    last = None
    for z, width, bend in [(-.018, .006, -.012), (.001, .024, -.006),
                           (.033, .027, 0), (.045, .026, 0), (.049, .020, 0)]:
        row = []
        for i in range(-4, 5):
            t = i/4
            row.append(bm.verts.new(spade_point(width*t, bend-.009*t*t, z-.004*t*t)))
        if last:
            for j in range(8):
                bm.faces.new((last[j], last[j+1], row[j+1], row[j]))
        last = row
    socket = [(0,.021),(.0085,.042),(.007,.068),(.008,.072),(.008,.077),(.006,.077)]
    add_lathe(bm, SPADE, SHOVEL@Z, [(r*SPADE_SCALE,h*SPADE_SCALE) for r,h in socket], 10)
    for side in (-1, 1):
        add_tube(bm, [(spade_point(0,0,.185), .0018), (spade_point(side*.014,0,.201), .0012),
                      (spade_point(side*.021,0,.218), .0013), (spade_point(side*.021,0,.224), .0018)],
                 sides=7, cap_ends=True)
    tint_after(bm, mark, (.91, .96, 1.0))
    mat = textured_prop_mat("Antique brass & iron", "RoseHardware", (.92,.85,.75),
                            (.48,.43,.40), .385, .77, "metal", 112, 321)
    mat.use_backface_culling = False
    painted_mesh("BrassRimAndSpade", bm, mat, True, 32)


def rose(grasses):
    stem, petals = bmesh.new(), bmesh.new()
    root = (BASE+.025)*Z
    stem_line = catmull([root, root+V((.008, .001, .058)), root+V((-.006, .006, .125)),
                         root+V((.002, 0, .177))], 4)
    add_tube(stem, [(p, .0042-i*.00013) for i, p in enumerate(stem_line)], sides=8)
    for i in (2, 5, 7, 9):
        add_cyl(stem, stem_line[i], stem_line[i] + V(((-1)**i*.010, -.004, -.006)),
                .0024, 0, segs=5)
    # Compound leaves with a raised midrib, alternating teeth and drooping tips.
    for i, a, length, w in [(3, -.12, .072, .017), (4, -.96, .057, .015),
                             (6, 3.33, .075, .020)]:
        d = V((cos(a), sin(a), 0))
        across = Z.cross(d)*.76 + Z*.65
        p = stem_line[i]
        start = p + d*.014 + Z*.010
        add_cyl(stem, p, start, .0017, .0012, segs=5)
        last = None
        for k in range(11):
            t = k/10
            span = w*(.93 if k%2 else 1.10)*(.033+sin(pi*t)**.76)
            mid = start + d*(length*t) + Z*(.012*sin(pi*t) + .021*t)
            row = [stem.verts.new(mid + across*(s*span) - Z*(abs(s)*span*.30)) for s in (-1, 0, 1)]
            if last:
                for j in range(2):
                    stem.faces.new((last[j], row[j], row[j+1], last[j+1]))
            last = row
    for i in range(6):
        a = i*tau/6
        add_cyl(stem, stem_line[-2], stem_line[-1]+V((.021*cos(a), .021*sin(a), -.004)),
                .0055, 0, segs=6)
    # Fit the local botanical study and its foliage inside the measured bell.
    for v in stem.verts:
        v.co = BASE*Z + (v.co-BASE*Z)*(CLOCHE/.354)
    tint_after(stem, 0, (.23,.65,.18))
    layer = stem.verts.layers.float_color["Tint"]
    for n in grasses:
        root = n*(radius(n)-.0015)
        for i in range(8):
            angle = i*2.4
            tangent = surface_frame(n)@V((cos(angle),sin(angle),0))
            side = n.cross(tangent)
            h = rng.uniform(.014,.034)
            base = root+tangent*rng.uniform(0,.004)
            tip = base + n*h+tangent*rng.uniform(.004,.014)
            a,b = [stem.verts.new(base + side*(s*.00096)) for s in (-1,1)]
            c,d = [stem.verts.new(base.lerp(tip,.56)+n*.0025 + side*(s*.00068)) for s in (-1,1)]
            e = stem.verts.new(tip)
            stem.faces.new((a,b,d,c))
            stem.faces.new((c,d,e))
            for vertex in (a,b,c,d,e):
                shade = .35 if vertex in (a,b) else 1
                vertex[layer] = (shade,.86*shade,.49*shade,1)
    green = textured_prop_mat("RoseLeaves", "RoseLeaves", (.92,.89,.51), (.41,.36,.19),
                              .72, 0, "fabric", 72, 239)
    green.use_backface_culling = False
    painted_mesh("SepalsAndFoliage", stem, green, True, 36)

    # Overlapping spiral petals flare and roll outwards. Tilt the corolla toward the approach.
    center = stem_line[-1] - Z*.010
    basis = Matrix.Rotation(.61, 3, 'X') @ Matrix.Rotation(-.12, 3, 'Y')
    petal_uv = petals.loops.layers.uv.new('UVMap')
    petals.verts.layers.float_color.new('Tint')
    tint = petals.verts.layers.float_color['Tint']
    angle = .21
    for tier, (count, outer, height, spread, lip) in enumerate([
        (6, .062, .042, .84, .013), (5, .050, .053, .83, .011),
        (5, .036, .062, .86, .007), (4, .022, .069, 1.04, .003), (3, .011, .072, 1.38, .001),
    ]):
        for i in range(count):
            angle += tau/count + .057
            last = None
            for j in range(6):
                t = j/5
                row = []
                for k in range(9):
                    s = (k-4)/4
                    a = angle + s*spread*(.52+.48*t) + .34*t
                    curl = t**5
                    r = outer*(.13+.78*sin(1.85*t) - .07*s*s + .059*s) + lip*curl
                    z = height*t - (.27*s*s + .075*s)*height*t - .65*lip*curl
                    z += curl*(.002*cos(5*s+i) + .0021*sin(angle*3))
                    vert = petals.verts.new(center + basis@V((cos(a)*r, sin(a)*r, z)))
                    vert[tint] = (.22 + .78*t*t, .13+.80*t, .22+.67*t, 1)
                    row.append(vert)
                if last:
                    for k in range(8):
                        face = petals.faces.new((last[k], last[k+1], row[k+1], row[k]))
                        for loop, u, v in zip(face.loops, [k,k+1,k+1,k], [j-1,j-1,j,j]):
                            loop[petal_uv].uv = (.02+.12*u, (tier+.018+.19*v)/5)
                last = row
    # Each row of the atlas is a concentric tier of the flower. Backlit veins
    # brighten at the rolled petal edges, especially towards the spiral centre.
    v,u = np.mgrid[:160,:96].astype('f')
    row = (159-v)/32
    t = row%1
    fibres = np.sin(.74*u+.82*np.cos(.04*v+u*.13))
    rim = np.exp(-np.square((t-.957)/.11))
    shine = np.clip(.115+.39*t+.49*rim+.085*np.floor(row)+.048*fibres,0,1)
    albedo = np.dstack((169+79*t, 3+8*t+58*rim, 10+17*t+43*rim))
    emission = np.dstack((252*shine, 66*shine**3.5, 72*shine**3))
    crimson = make_planet_material("RoseVelvet","RoseVelvet",albedo,.58+.04*fibres,
                 np.dstack((128+7*fibres,128+6*rim,255-0*rim)),emissive=emission,
                 emissive_strength=1.18, double_sided=True)
    for v in petals.verts:
        v.co = BASE*Z + (v.co-BASE*Z)*(CLOCHE/.354)
    painted_mesh("CrimsonRose", petals, crimson, True, 37)

    glass = bmesh.new()
    profile = [(.071,.004), (BELL_RADIUS,.009), (BELL_RADIUS,CLOCHE-BELL_RADIUS)]
    profile += [(BELL_RADIUS*cos(a), CLOCHE-BELL_RADIUS*(1-sin(a)))
                for a in (i*pi/18 for i in range(1,10))]
    add_lathe(glass, BASE*Z, Z, profile, 40)
    jar = add_glass_mat("Cloche crystal", tint=(0.082, 0.128, 0.175), rough=0.045, alpha=0.055, ior=1.50)
    jar.node_tree.nodes["Principled BSDF"].inputs["Specular IOR Level"].default_value = 0.65
    jar.use_backface_culling = True
    link_mesh("ClocheDome", glass, jar)


SPADE_SCALE = SPADE_LENGTH/.248


def spade_point(x, y, z):
    return SPADE + SHOVEL@V((x, y, z))*SPADE_SCALE


def preserve_cloche_ior(path):
    """Blender omits glTF's default IOR of 1.5. Keep it explicit in the shipping material."""
    raw = path.read_bytes()
    end = 20 + struct.unpack_from("<I", raw, 12)[0]
    doc = json.loads(raw[20:end])
    mat = next(m for m in doc["materials"] if m["name"] == "Cloche crystal")
    ext = mat["extensions"]
    if "ior" in ext.get("KHR_materials_ior", {}):
        return
    bsdf = bpy.data.materials[mat["name"]].node_tree.nodes["Principled BSDF"]
    ior = bsdf.inputs["IOR"].default_value
    assert ior == 1.5, "Only the default IOR may be omitted"
    ext["KHR_materials_ior"] = {"ior": ior}
    if "KHR_materials_ior" not in doc["extensionsUsed"]:
        doc["extensionsUsed"].append("KHR_materials_ior")
    # Buffer view offsets are relative to BIN. Preserve that whole chunk verbatim.
    chunk = json.dumps(doc, separators=(",", ":")).encode()
    chunk += b" " * (-len(chunk) % 4)
    header = bytearray(raw[:20])
    struct.pack_into("<II", header, 8, len(raw) - end + 20 + len(chunk), len(chunk))
    path.write_bytes(header + chunk + raw[end:])


def verify_export():
    """Enforce the mobile budget and verify material bindings on the packed asset."""
    path = WORLDS_ASSETS / "PlanetRose.glb"
    with path.open("rb") as f:
        magic, version, size, length, kind = struct.unpack("<4sIII4s", f.read(20))
        assert (magic, version, kind) == (b"glTF", 2, b"JSON")
        doc = json.loads(f.read(length))
        blob_size, tag = struct.unpack("<I4s", f.read(8))
        assert tag == b'BIN\x00'
        blob = f.read(blob_size)
    assert size == path.stat().st_size and size <= 5.5*1024**2, size
    primitives = [p for m in doc["meshes"] for p in m["primitives"]]
    triangles = sum(doc["accessors"][p["indices"]]["count"]//3 for p in primitives)
    assert 28000 <= triangles <= 38000, triangles
    assert len(doc["materials"]) <= 8
    assert {"CrimsonRose", "ClocheDome", "BaobabRoots", "RoseBody", "Sanctuary",
            "SepalsAndFoliage", "VentWisps", "BrassRimAndSpade"} == {m["name"] for m in doc["meshes"]}
    for material in doc["materials"]:
        pbr = material["pbrMetallicRoughness"]
        if "metallicRoughnessTexture" in pbr:
            assert material["occlusionTexture"]["index"] == pbr["metallicRoughnessTexture"]["index"]
    terrain = next(m for m in doc["materials"] if m["name"] == "RoseCaldera")
    assert "occlusionTexture" in terrain and "normalTexture" in terrain
    for key in ("normalTexture", "occlusionTexture", "emissiveTexture"):
        image = doc["images"][doc["textures"][terrain[key]["index"]]["source"]]
        view = doc["bufferViews"][image["bufferView"]]
        offset = view.get("byteOffset", 0)
        assert image["mimeType"] == "image/png" and blob[offset:offset+4] == b"\x89PNG"
        assert struct.unpack_from(">II", blob, offset+16) == (2048, 1024)
    dome = next(m for m in doc["meshes"] if m["name"] == "ClocheDome")
    shell, = dome["primitives"]
    cloche_mat = doc["materials"][shell["material"]]
    assert cloche_mat["name"] == "Cloche crystal" and cloche_mat["alphaMode"] == "BLEND"
    assert not cloche_mat.get("doubleSided", False)
    ext = cloche_mat["extensions"]
    assert {"KHR_materials_ior", "KHR_materials_specular"} <= set(doc["extensionsUsed"])
    ior = ext["KHR_materials_ior"]["ior"]
    specular = ext["KHR_materials_specular"]
    # Blender encodes levels above 0.5 as twice the level in specularColorFactor.
    assert ior == 1.5 and specular.get("specularFactor", 1) == 1
    assert np.allclose(specular["specularColorFactor"], [1.3, 1.3, 1.3])
    print(f"[CLOCHE] KHR_materials_ior={ior}, KHR_materials_specular={specular}")

    def texture_channel(binding, channel):
        # Decode the embedded PNG itself, independent of the source and cache images.
        image = doc["images"][doc["textures"][binding["index"]]["source"]]
        assert image["mimeType"] == "image/png"
        view = doc["bufferViews"][image["bufferView"]]
        start = view.get("byteOffset", 0)
        png = blob[start:start + view["byteLength"]]
        tex = bpy.data.images.new("Cloche verification", width=1, height=1)
        try:
            tex.source = "FILE"
            tex.pack(data=png, data_len=len(png))
            return np.array(tex.pixels[channel::4], dtype='f')
        finally:
            bpy.data.images.remove(tex)

    pbr = cloche_mat["pbrMetallicRoughness"]
    rough = texture_channel(pbr["metallicRoughnessTexture"], 1)
    alpha = texture_channel(pbr["baseColorTexture"], 3)
    assert pbr.get("roughnessFactor", 1) == 1 and pbr.get("baseColorFactor", [1]*4)[3] == 1
    assert abs(rough.mean() - .045) <= 1/255 and np.all(np.abs(rough - .045) < .018)
    assert np.allclose(alpha, 14/255)
    print(f"[CLOCHE] ORM green roughness={rough.mean():.6f} ({rough.min():.6f}..{rough.max():.6f}), "
          f"baseColorTexture alpha={alpha.mean():.6f} ({alpha.mean()*255:.0f}/255)")
    positions = doc["accessors"][shell["attributes"]["POSITION"]]
    crown = positions["max"][1]
    assert abs(crown-BASE-CLOCHE) < .0001

    def samples(accessor):
        view = doc["bufferViews"][accessor["bufferView"]]
        offset = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
        width = {"SCALAR": 1, "VEC3": 3}[accessor["type"]]
        dtype = np.dtype({5121: "u1", 5123: "<u2", 5125: "<u4", 5126: "<f4"}[accessor["componentType"]])
        stride = view.get("byteStride", width*dtype.itemsize)
        return np.ndarray((accessor["count"], width), dtype, blob, offset, (stride, dtype.itemsize))

    # Check the actual glTF winding in Y-up space. Start with each triangle's
    # shortest edge to retain the tiny separation of the lathed crown vertices.
    assert shell.get("mode", 4) == 4
    indices = samples(doc["accessors"][shell["indices"]]).reshape(-1, 3)
    faces = samples(positions).astype(np.float64)[indices]
    edges = np.roll(faces, -1, axis=1) - faces
    first = np.linalg.norm(edges, axis=2).argmin(axis=1)
    rows = np.arange(len(faces))
    normals = np.cross(edges[rows, first], edges[rows, (first+1) % 3])
    dome_center = (0, BASE+CLOCHE/2, 0)
    outward = (normals * (faces.mean(axis=1) - dome_center)).sum(axis=1)
    assert (outward > 0).all(), "ClocheDome has inward or degenerate triangles"
    print(f"[CLOCHE] single-sided BLEND, {len(faces)} outward triangles")
    print(f"[SCALE] bell above sandstone {crown-BASE:.4f}R, peak {crown:.4f}R")
    print(f"[BUDGET] {triangles} tris, {size} bytes, {len(doc['materials'])} materials")


def build():
    global ground, SPADE, SHOVEL
    bpy.ops.wm.read_factory_settings(use_empty=True)
    rng.seed(61202)
    ground = build_surface()
    n = V((.180, -.071, 1)).normalized()
    SPADE = n*radius(n)
    SHOVEL = surface_frame(n+V((.154, .062, 0)), Y) @ Matrix.Rotation(-.105, 3, 'Z')
    roots()
    smoke_plumes()
    grass = sanctuary()
    hardware()
    rose(grass)
    for obj in bpy.context.scene.objects:
        assert len(obj.data.polygons), obj.name
        print("[MESH]", obj.name, len(obj.data.polygons))
    triangles = sum(len(o.data.polygons) for o in bpy.context.scene.objects)
    print(f"[TOTAL] {triangles}", flush=True)
    assert 28000 <= triangles <= 38000, triangles
    bpy.context.view_layer.update()
    bpy.data.objects['RoseBody'].data.materials[0] = bake_world()
    export_glb("PlanetRose")
    preserve_cloche_ior(WORLDS_ASSETS / "PlanetRose.glb")
    verify_export()


def space_backdrop(scene, close):
    """Procedural camera-only sky. The system sun is a separate body at runtime."""
    size = 1536
    y,x = np.mgrid[:864,:size].astype('f') / 1.5
    rng_sky = np.random.default_rng(431)
    sx, sy, solar_r = (136,409,48) if close else (144,457,29)
    d = np.hypot(x-sx, y-sy)/solar_r
    granules = fbm3(x,y,x*.4,.27,4,seed=412)
    disc = ramp(1.02,.974,d+.009*granules)
    power = (.033*np.exp(-d*.29) + .24*np.exp(-1.32*(d-1)) +
             1.49*np.exp(-5.6*np.abs(d-1)) + disc*(2.4+3.8*granules))
    sky = np.zeros((*x.shape,4),'f')
    sky[:,:,:3] = (.00072,.00083,.00122)
    sky[:,:,:3] += power[...,None]*np.array([1,.388,.048],'f')
    dust = rng_sky.uniform(size=x.shape)
    sky[:,:,:3] += (np.maximum(0,(dust-.997)/.003)**6*.144)[...,None]
    sky[:,:,3] = 1
    im = bpy.data.images.new("Starfield",width=size,height=864,float_buffer=True)
    im.pixels.foreach_set(sky.ravel())
    world = scene.world = bpy.data.worlds.new("B-612 sky")
    tree = world.node_tree
    nodes, link = tree.nodes, tree.links.new
    tex = nodes.new('ShaderNodeTexImage')
    tex.image = im
    link(nodes.new('ShaderNodeTexCoord').outputs['Window'],tex.inputs['Vector'])
    mix = nodes.new('ShaderNodeMixRGB')
    link(nodes.new('ShaderNodeLightPath').outputs['Is Camera Ray'],mix.inputs[0])
    mix.inputs[1].default_value = (.009,.011,.017,1)
    link(tex.outputs[0],mix.inputs[2])
    link(mix.outputs[0],nodes['Background'].inputs['Color'])


def preview():
    """Light the re-imported shipping mesh, with separate specular strips on the glass."""
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(WORLDS_ASSETS / 'PlanetRose.glb'))
    scene = bpy.context.scene
    scene.render.engine = 'CYCLES'
    scene.cycles.samples = 44
    scene.cycles.max_bounces = 5
    scene.cycles.transparent_max_bounces = 12
    scene.cycles.use_denoising = True
    scene.view_settings.view_transform = 'AgX'
    scene.render.resolution_x,scene.render.resolution_y = 1536,864
    scene.render.image_settings.file_format = 'PNG'

    def place(obj, pos, target):
        obj.location = pos
        obj.rotation_euler = (V(target)-V(pos)).to_track_quat('-Z','Y').to_euler()

    def softbox(name, position, target, watts, color, size, height=None):
        data = bpy.data.lights.new(name, 'AREA')
        data.energy, data.color, data.size = watts, color, size
        if height:
            data.shape, data.size_y = 'RECTANGLE', height
        ob = bpy.data.objects.new(name,data)
        scene.collection.objects.link(ob)
        place(ob, position, target)

        if name.startswith('Reflection'):
            ob.visible_diffuse = False
            ob.visible_shadow = False

    softbox('Sun',(-5.32,2.19,3.88), (0,0,0), 1360, (1,.791,.57), .47)
    softbox('Space rim',(3.9,4.5,1.96), (0,0,0), 356, (.55,.70,1), 2.1)
    softbox('Fill',EYE*4+X*1.6, (0,0,0), 61, (1,.92,.97), 3.7)
    softbox('Crown',(-1.2,-.96,2.01), Z, 7, (1,.82,.63), .24)
    softbox('Dawn',(-4.7,-1.6,-.55), (0,0,0), 158, (1,.73,.58), .91)
    softbox('Limb',-X*3.1-EYE*1.35-UP*.54, (0,0,0), 390, (1,.77,.54), .54)
    for side in (-1,1):
        softbox('Reflection strip',(.46*side,.86,.936),Z*1.11, 60,(1,.68,.31),.084,.57)
    softbox('Reflection glint',(-.58,.25,1.44),Z*1.14,86,(1,.79,.53),.103)
    softbox('Petal light',(-.057,-.077,1.149),Z*1.112,.103,(1,.32,.16),.024)
    softbox('Reflection dome',(0,.58,1.86),Z*1.14,26,(.71,.81,1),.81,.32)
    softbox('Spade glint',(.26,-.41,1.11),(.19,-.09,.99),.31,(1,.9,.72),.17)
    cam = scene.camera = bpy.data.objects.new("Camera",bpy.data.cameras.new("Lens"))
    scene.collection.objects.link(cam)
    cam.data.clip_start = .01
    for name, pos, target, lens, shift in [
            ('sphere', EYE*DISTANCE, (0,0,0), FOCAL*36/1024, 18/1024),
            ('surface', (.066,-1.12,1.347), (-.032,0,1.015), 31, 0)]:
        space_backdrop(scene, name=='surface')
        cam.data.lens, cam.data.shift_y = lens,shift
        place(cam,pos,target)
        scene.render.filepath = str(LOOKDEV / f"PlanetRose_{name}.png")
        bpy.ops.render.render(write_still=True)


if "--review" not in sys.argv:
    # Isolate the maps while retaining the packed, editable source after export.
    common.CACHE = common.CACHE / "Rose"
    build()
if "--build-only" not in sys.argv:
    preview()
