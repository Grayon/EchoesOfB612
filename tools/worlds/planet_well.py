"""The wind in the wheat. Unit sphere, +Z summit, 40 m at runtime.
Run in Blender 5.3.1 with --python, optionally followed by -- --review or --build-only.
"""
import random
import sys
from math import atan2, cos, pi, sin, sqrt, tau
from pathlib import Path

import bmesh
import bpy
import numpy as np
from mathutils import Matrix

sys.path.insert(0, str(Path(__file__).resolve().parent))
from common import (
    V, X, Y, Z, add_bevel_box, add_box, add_cyl, add_lathe, add_rock, add_sphere, add_torus_arc, add_tube,
    build_uv_sphere, export_glb, fbm3, height_to_normal, link_mesh,
    make_planet_material, render_dual_preview, sphere_grid, surface_frame,
    textured_prop_mat, value_noise3,
)

rng = random.Random(61205)
rand = rng.uniform


def north(x, y):
    return V((x, y, sqrt(1 - x*x - y*y)))


WELL = north(-.185, -.105)
MILL = north(.210, .155)
CURB_DIAMETER, MOUTH_DIAMETER = .408, .362
WELL_FRAME = surface_frame(WELL, Y)
DEPTH = .095
MILL_HEIGHT = .145  # Including the highest spar at its installed angle.
GARDEN, WALL_HEIGHT = .282, .025
GLADE, MILL_YARD, PATH = .310, .074, .035
WELL_LEVEL, MILL_LEVEL = .952, .944
# One continuous footpath, sampled for the bake, gate positions and planting.
TRACKS = (
    (WELL.xy, (-.055, -.665), (.28, -.306), (.68, -.58)),
    (WELL.xy, (.045, -.135), (.075, .088), MILL.xy),
)


def track_point(track, t):
    s = 1-t
    return tuple(s**3*i + 3*s*s*t*j + 3*s*t*t*k + t**3*l for i,j,k,l in zip(*track))


def track_distance(x, y):
    best = 4.
    for track in TRACKS:
        x0, y0 = track[0]
        for k in range(1, 21):
            x1, y1 = track_point(track, k/20)
            dx, dy = x1 - x0, y1 - y0
            u = np.clip(((x - x0)*dx + (y - y0)*dy)/(dx*dx + dy*dy), 0, 1)
            best = np.minimum(best, (x - x0 - dx*u)**2 + (y - y0 - dy*u)**2)
            x0, y0 = x1, y1
    return np.sqrt(best)


def clearances(x, y, z):
    """Distances in unit-radius model space. The verge begins inside the planting line."""
    def chord(n):
        return np.sqrt(np.maximum(0., 2 - 2*(x*n.x + y*n.y + z*n.z)))
    well, mill = chord(WELL), chord(MILL)
    path = np.maximum(track_distance(x, y), (.42 - z)*.45)
    return well, mill, path, np.minimum(np.minimum(well - GLADE, mill - MILL_YARD), path - PATH)


def radius(n):
    x, y, z = n
    # A radial section through the actual shaft. There is no hidden terrain
    # across the opening. These same triangles are sampled for walking.
    h = n.dot(WELL)
    if h > .96:
        tan = sqrt(max(0, 1-h*h))/h
        if tan <= .181/WELL_LEVEL:
            t = min(1., max(0., (tan-.139/(WELL_LEVEL-DEPTH))/(.181/WELL_LEVEL-.139/(WELL_LEVEL-DEPTH))))
            return (WELL_LEVEL - DEPTH*(1-t))/h
    ground = 1 + .012*sin(5*x + 2*z)*sin(7*y - 4*z) + .004*cos(14*x - 6*y + 8*z)
    # Level tangent floors below the rolling fields. Keep the upslope under
    # the wheat so neither the paving nor the mill steps float on the curve.
    for center, level, bed in ((WELL, WELL_LEVEL, .309), (MILL, MILL_LEVEL, .079)):
        t = min(1., max(0., 1 - ((n - center).length - bed)/.13))
        ground += (level/max(.8, n.dot(center)) - ground)*t*t*(3 - 2*t)
    return ground


def mix(a, b, t):
    return a + (b-a)*t[..., None]


def sat(x):
    return np.clip(x, 0., 1.)


def half(a):
    return (a[::2, ::2] + a[1::2, ::2] + a[::2, 1::2] + a[1::2, 1::2])*.25


def terrain():
    _, _, _, lat, x, y, z = sphere_grid(2048, 1024)
    # Keep the UV pole in the pool. This puts complete loops of vertices at
    # the waterline and coping without a uniformly denser globe.
    x, y, z = [r.x*x + r.y*y + r.z*z for r in WELL_FRAME]
    dw, dm, path, border = clearances(x, y, z)
    soil = fbm3(x, y, z, 9, 4, seed=523)
    sand = value_noise3(265*x, 265*y, 265*z, 515)
    clods = value_noise3(95*x, 95*y, 95*z, 517)
    # Striae run down the same streamlines as the geometry. 3D noise is periodic at ±pi.
    flow = z + .15*np.sin(5*x + 2*y) + .10*np.cos(6*y - 3*x)
    sweep = value_noise3(14*x, 14*y, flow*54, 531)
    stems = value_noise3(36*x, 36*y, flow*248 + 1.3*sweep, 539)
    silk = np.sin(740*flow + 3.8*sweep + 2.5*stems)
    locks = .54*stems + .34*sweep + .22*silk + .21*soil + .23*sand
    color = mix(np.array([98, 54, 16], 'f'), np.array([248, 191, 88], 'f'), sat(.56 + locks*.66))
    edge = border + .014*soil + .005*clods + .003*sand
    earth = sat((PATH - path + .006*clods + .003*sand)/.011)
    earth = np.maximum(earth, sat((.251 - dw + .022*soil + .009*clods)/.025))
    earth = np.maximum(earth, sat((.057 - dm + .008*soil)/.015))
    moss = sat(.57 + .65*soil + .52*clods + .38*sand)
    grass = mix(np.array([61, 64, 25], 'f'), np.array([178, 168, 83], 'f'), moss)
    grit = .60*soil + .32*clods + .53*sand
    dirt = mix(np.array([111, 76, 48], 'f'), np.array([209, 170, 118], 'f'), sat(.5 + grit))
    # Small islands of standing wheat spill over the low outer wall. Leave
    # the paving and both trails clear right up to the lip of the well.
    verge = sat((dw-.243 + .026*soil + .011*clods)/.048)*sat((.33-dw)/.021)
    field = np.maximum(sat((edge + .007)/.021), verge*sat((path-PATH)/.018))
    color = mix(mix(grass, dirt, earth), color, field)
    # Imprint the stone footings and their accumulated grime into the terrain.
    contact = np.exp(-((dw-.201)/.015)**2) + np.exp(-((dm-.034)/.015)**2)
    color = mix(np.array([18,34,45], 'f') + 18*soil[...,None], color, sat((dw-.17)/.022))
    contact += .72*np.exp(-((dw-GARDEN/WELL_LEVEL)/.013)**2)*(1 - earth)
    contact += .44*np.exp(-((dw-.232)/.013)**2)
    color *= (1 - .26*contact[..., None])
    relief = field*(.33*locks + .17*sweep) + (1-field)*(.17*grit + .09*moss)
    h = half(relief)
    cavity = np.maximum(0., sum(np.roll(h, d, ax) for d in (-2, 2) for ax in (0, 1))*.25 - h)
    ao = np.clip(.96 - .64*half(contact) - .81*cavity - .09*half(field), .22, 1)
    ao = (np.round(ao*12)/12).repeat(2,0).repeat(2,1)
    rough = np.round((.84 - .11*field + .044*soil)*24)/24
    normal = height_to_normal(h, half(lat), 1.1)
    normal = np.round((normal-127.5)/7)*7 + 127.5
    # A little diffuse transmission from the stalks reaches the ground, too.
    scatter = half(half(color*field[..., None]))
    return make_planet_material("WellHarvest", "PlanetWell", color, rough, normal, ao=ao,
                                emissive=scatter, emissive_strength=.039)


def wheat_material():
    # Four variants across the atlas. Each blade has continuous UVs from buried root to awn.
    v, u = np.mgrid[0:192, 0:128].astype('f')
    t, w = 1 - v/191, (u % 32)/16 - 1
    veins = np.sin(11*w + .4*np.sin(12*t)) + .58*np.sin(27*w + t)
    grains = np.sin(87*t - 5*np.abs(w) + np.sign(w)*1.5)*sat((t-.48)*10)
    strand = .058*veins + .07*grains + .058*np.sin(1.77*(u//32)) - .12*w*w
    alb = mix(np.array([110, 64, 21], 'f'), np.array([255, 212, 116], 'f'), sat(t*1.24 + strand))
    normal = height_to_normal(.18*veins + .16*grains, np.zeros_like(t), .93)
    return make_planet_material("WellGoldenAwn", "WellAwn", alb, np.full_like(t, .62), normal,
                                ao=.59 + .41*sat(t*1.6), emissive=alb, emissive_strength=.075,
                                double_sided=True)


def water_material():
    v, u = np.mgrid[-1:1:192j, -1:1:192j].astype('f')
    r = np.hypot(u, v)
    wave = np.sin(51*r + 2*np.sin(u*11) + np.cos(v*12)) + .34*np.sin(88*v + 4*np.sin(15*u))
    light = sat((1-r)*1.42 + .11*wave)
    alb = mix(np.array([3, 9, 16], 'f'), np.array([17, 57, 76], 'f'), light)
    stars = np.zeros_like(alb)
    gen = random.Random(511)
    for _ in range(58):
        dx, dy = u-gen.uniform(-.9, .9), v-gen.uniform(-.9, .9)
        tint = (255,185,73) if gen.random() < .48 else (128,208,255)
        stars += np.exp(-(dx*dx + dy*dy)/gen.uniform(.000062, .00043))[...,None]*tint
    return make_planet_material("WellStarPool", "WellPool", alb + stars,
                                np.full_like(r, .14), height_to_normal(wave, np.zeros_like(r), .12),
                                metallic=np.full_like(r, .24), ao=.51 + .49*light,
                                emissive=.92*alb + stars*1.75, emissive_strength=.78,
                                emissive_jpg=False)


def materials():
    def prop(name, grain, a, b, rough, seed, size, metal=0.):
        return textured_prop_mat(name, name, a, b, rough, metal, grain, size, seed)
    return {
        'ground': terrain(), 'grain': wheat_material(), 'pool': water_material(),
        'stone': prop('WellFieldstone', 'stone', (.72,.684,.65), (.135,.163,.069), .82, 523, 208),
        'oak': prop('WellOak', 'wood', (.536,.392,.254), (.184,.109,.052), .76, 541, 192),
        'tile': prop('WellShingle', 'wood', (.38,.26,.174), (.113,.069,.046), .78, 547, 128),
        'linen': prop('WellLinen', 'fabric', (1.,.932,.794), (.53,.405,.275), .80, 557, 128),
        'iron': prop('WellForgedIron', 'metal', (.35,.307,.254), (.094,.097,.103), .42, 571, 96, .77),
    }


def plant(mat):
    """Irregular radial sheaves. Each leaf changes slope and twists to a single point."""
    bm = bmesh.new()
    uv = bm.loops.layers.uv.new('UVMap')
    normals = []
    total = 916
    planted = 0
    for k in range(total):
        z = 1 - 2*(k+.5)/total
        a = k*pi*(3-sqrt(5))
        r = sqrt(1 - z*z)
        n = (V((r*cos(a), r*sin(a), z)) + V(tuple(rand(-.031, .031) for _ in range(3)))).normalized()
        x, y, z = n
        margin = clearances(x, y, z)[-1] if z > -.16 else 1.
        if margin < -.036:
            continue
        planted += 1
        # Tangent to contours of the stream function baked into the ground.
        p, q = cos(5*x + 2*y), sin(6*y - 3*x)
        wind = n.cross(V((.75*p + .30*q, .30*p - .60*q, 1))).normalized()
        cross = n.cross(wind)
        size = rand(.058, .093) * (1 + .115*sin(12*x + 5*y - 10*z))
        for i in range(12 if margin < .14 else 8):
            az = i*2.4 + rand(-.42, .42)
            radial = cross*cos(az) + wind*sin(az)
            root = (n + radial*rand(.012, .079)).normalized()
            if z > -.12 and margin < .13:
                gap = clearances(*root)[-1]
                if gap < 0:
                    continue
            else:
                gap = 1.
            base = root*(radius(root) - .009)
            h = size*rand(.66, 1.17)*min(1., .62 + gap*6)
            sway = wind*rand(.36, .84) + radial*rand(.03, .40)
            if gap < .095 and clearances(*(root + sway*h).normalized())[-1] < -.009:
                sway *= .23
            side = (cross*rand(.45, 1) + wind*rand(-1, 1)).normalized()
            half_w = rand(.004, .009)*min(1., .42 + gap*3.5)
            # A narrow shoulder followed by a long, recurved awn. Not a camera-facing mesh.
            bend = base + (root*.64 + sway*.31)*h
            tip = base + (root + sway)*h
            left = side*half_w
            right = (side + root.cross(side)*rand(-.45, .45))*(half_w*rand(.42, .77))
            points = (base-left, base+left, bend+right, bend-right, tip)
            verts = [bm.verts.new(pt) for pt in points]
            # Smooth the field like a continuous canopy while preserving the leaf ridges.
            normals.extend((root + shift*side - wind*.18).normalized() for shift in (-.49, .49, .37, -.37, 0))
            offset = rng.randrange(4)
            coords = ((.05,.025), (.95,.025), (.92,.64), (.08,.64), (.5,.983))
            for indices in ((0,1,2), (0,2,3), (3,2,4)):
                face = bm.faces.new([verts[j] for j in indices])
                for loop, j in zip(face.loops, indices):
                    u, v = coords[j]
                    loop[uv].uv = ((u+offset)/4, v)
    # Finer seed heads and meadow grass break up the transition at foot level.
    scatter = random.Random(571)
    for k in range(456):
        a = scatter.random()*tau
        if k < 329:
            dist = scatter.uniform(.245,.270) if k < 168 else scatter.uniform(.299,.342)
            n = (WELL*WELL_LEVEL + surface_frame(WELL,Y) @ V((dist*cos(a),dist*sin(a),0))).normalized()
            if clearances(*n)[2] < PATH:
                continue
            h = scatter.uniform(.024,.063) if k < 168 else scatter.uniform(.053,.092)
            if dist < .255:
                h *= .46
        else:
            dist = scatter.uniform(.078,.113)
            n = (MILL + surface_frame(MILL,Y) @ V((dist*cos(a),dist*sin(a),0))).normalized()
            if clearances(*n)[-1] < 0:
                continue
            h = scatter.uniform(.037,.074)
        # Let the taller heads bow back over the boundary stones.
        d = surface_frame(n,Y) @ V((cos(a),sin(a),0))
        if 168 <= k < 329:
            d = -d
        base = n*(radius(n)-.008)
        for j in range(2):
            side = n.cross(d) * (.0019 if k < 168 else .0028)
            head = base + (n*.69+d*.24)*h
            pts = (base-side*.45, base+side*.45, head+side, head-side, base+(n+d*.63)*h)
            verts = [bm.verts.new(pt) for pt in pts]
            normals.extend([n]*5)
            for indices in ((0,1,2),(0,2,3),(3,2,4)):
                f = bm.faces.new([verts[i] for i in indices])
                for loop, i in zip(f.loops, indices):
                    loop[uv].uv = ((.04,.21,.23,.02,.125)[i], (.02,.02,.55,.55,.977)[i])
            d = n.cross(d)
    print('[Well] radial sheaves:', planted)
    # Preserve winding (the outward-facing side must agree with the bent normals).
    bm.normal_update()
    for f in bm.faces:
        if f.normal.dot(f.calc_center_median()) < 0:
            f.normal_flip()
    mesh = bpy.data.meshes.new('WellSheaves')
    bm.to_mesh(mesh)
    bm.free()
    mesh.materials.append(mat)
    mesh.update()
    mesh.polygons.foreach_set('use_smooth', np.ones(len(mesh.polygons), dtype=bool))
    mesh.normals_split_custom_set_from_vertices(normals)
    bpy.context.collection.objects.link(bpy.data.objects.new(mesh.name, mesh))


def fieldstone(bm, origin, frame, inner, outer, start, end, base, height, coping=False):
    """Individually cut voussoirs, inset crown bevel and chipped corners."""
    rings = []
    jitter = [rand(-.0019, .0019) for _ in range(4)]
    for level, shrink in ((0, .06), (.77, 0), (1, .11)) if coping else ((0, .04), (.82, 0), (1, .09)):
        span = end-start
        r0, r1 = inner + shrink*(outer-inner), outer - shrink*(outer-inner)
        a, b = start + span*shrink*.73, end - span*shrink*.73
        corners = [(r0,a), (r1,a), (r1,b), (r0,b)]
        ring = []
        for i, (r, angle) in enumerate(corners):
            r += jitter[i]
            z = base + level*height + rand(-.0014, .0014)
            ring.append(bm.verts.new(origin + frame @ V((r*cos(angle), r*sin(angle), z))))
        rings.append(ring)
    bm.faces.new(rings[0][::-1])
    for row, nxt in zip(rings, rings[1:]):
        for k in range(4):
            bm.faces.new((row[k-1], row[k], nxt[k], nxt[k-1]))
    bm.faces.new(rings[-1])


def place(batch, builder, origin, scale, rise):
    """Fit a detailed assembly to its footing, including all hardware and UV decals."""
    start = {k: len(bm.verts) for k,bm in batch.items()}
    builder(batch, origin)
    frame = surface_frame(origin, Y).to_4x4()
    transform = frame @ Matrix.Diagonal((scale, scale, rise, 1.)) @ frame.transposed()
    transform.translation = origin - transform.to_3x3() @ origin
    for k,bm in batch.items():
        if len(bm.verts) > start[k]:
            bm.verts.ensure_lookup_table()
            bmesh.ops.transform(bm, matrix=transform, verts=bm.verts[start[k]:])


def build_well(batch, origin):
    stone, oak, tile, iron, linen = (batch[k] for k in ('stone', 'oak', 'tile', 'iron', 'linen'))
    frame = surface_frame(WELL, Y)
    mouth = .174*MOUTH_DIAMETER/CURB_DIAMETER

    def pt(x, y, z):
        return origin + frame @ V((x, y, z))

    for course, count in enumerate((20, 21, 20, 24)):
        cap = course == 3
        for k in range(count):
            a = (k + .47*(course % 2))*tau/count
            fieldstone(stone, origin, frame, mouth if cap else mouth+.003, .174 if cap else .169,
                       a, a + tau/count*.991, -.006+course*.030, .037 if cap else .0295, cap)
    # An inset lining behind the joints, open at the top.
    add_lathe(tile, origin, WELL, [(mouth+.006,0), (mouth+.006,.112), (mouth+.004,.112),
              (mouth+.004,0)], 48, closed=True)
    for k in range(20):
        a = k*tau/20
        slope = rand(.176, .180)
        fieldstone(stone, origin, frame, slope, rand(.201, .205), a, a+rand(.257,.308),
                   -.036, rand(.035,.040), True)
    # Wet stone well with a recessed, rippled pool.
    pool = batch['pool']
    uv = pool.loops.layers.uv.new('UVMap')
    ring = [(cos(k*tau/32), sin(k*tau/32)) for k in range(32)]
    face = pool.faces.new([pool.verts.new(pt(x*.121,y*.121,(-DEPTH+.001)/.305)) for x,y in ring])
    for loop, (x, y) in zip(face.loops, ring):
        loop[uv].uv = (.5 + .49*x, .5 + .49*y)

    for s in (-1,1):
        add_bevel_box(oak, pt(.153*s,0,.201), (.026,.031,.192), frame, .09)
        for sy in (-1,1):
            add_cyl(tile, pt(.181*s,.050*sy,.002), pt(.153*s,0,.194), .009, .006, 5)
        add_cyl(iron, pt(s*.153,-.020,.221), pt(s*.153,.020,.221), .005, segs=7)
        add_cyl(iron, pt(s*.140,0,.26), pt(s*.132,0,.26), .022, segs=10)
    axle = frame @ X
    add_lathe(oak, pt(0,0,.26), axle, [(0,-.193),(.011,-.193),(.011,-.136),
              (.019,-.134),(.019,.134),(.011,.136),(.011,.192),(0,.192)], 12)
    # Continuous helix with its free end dropping to the bucket bail.
    coil = []
    for j in range(81):
        a = j*tau/10
        coil.append((pt(-.037 + j*.001, -.022*cos(a), .26-.022*sin(a)), .0047))
    coil.append((pt(.043,-.022,.202),.0036))
    add_tube(linen, coil, sides=5)
    add_cyl(iron, pt(.188,0,.265), pt(.188,-.013,.195), .006, segs=7)
    add_lathe(tile, pt(.186,-.013,.195), axle, [(0,0),(.006,0),(.008,.047),(.006,.054),(0,.054)], 8)
    bucket = pt(.043,-.022,.104)
    add_lathe(oak, bucket, WELL, [(0,0),(.028,0),(.036,.063),(.032,.064),(.025,.007),(0,.007)], 14)
    for h,r in ((.010,.030),(.051,.035)):
        add_cyl(iron, bucket+WELL*h, bucket+WELL*(h+.006), r+.001, r+.002, 14, cap=False)
    add_tube(iron, [(pt(.043+.035*cos(a*pi/10),-.022,.16+.042*sin(a*pi/10)),.0024)
                    for a in range(11)], sides=5)
    for j in range(12):
        a = j*tau/12
        vec = frame @ V((cos(a),sin(a),0))
        add_cyl(tile, bucket+vec*.028, bucket+vec*.036+WELL*.062,.0011,segs=3,cap=False)


def build_glade(batch):
    stone, oak = batch['stone'], batch['oak']
    origin = WELL*WELL_LEVEL
    frame = surface_frame(WELL, Y)
    # Small flints are partly buried in the cart track, including near the two gates.
    gravel = random.Random(597)
    for i in range(20):
        xy = [v+gravel.uniform(-.019,.019) for v in track_point(TRACKS[i%2], gravel.uniform(.16,.93))]
        n = north(*xy)
        if (n-WELL).length > .239 and (n-MILL).length > .06:
            scale = gravel.uniform(.002,.005)
            add_rock(stone,n*(radius(n)-.001),scale,scale*.73,scale*.56,gravel,subdiv=1,rot=surface_frame(n))

    def gate(track):
        # Project the Bezier onto the floor, then intersect with the wall.
        lo, hi = 0., 1.
        for _ in range(14):
            t = (lo+hi)*.5
            n = north(*track_point(track,t))
            p = frame.transposed() @ (n*(WELL_LEVEL/n.dot(WELL)) - origin)
            if p.length < GARDEN:
                lo = t
            else:
                hi = t
        return atan2(p.y, p.x)

    entry, exit_angle = map(gate, TRACKS)
    for lo, hi in ((entry+.195,exit_angle-.195), (exit_angle+.195,entry+tau-.195)):
        count = round((hi-lo)*5.9)
        for j in range(2):
            divisions = [lo] + [lo + (hi-lo)*(k+.34*(j%2))/count for k in range(1,count)] + [hi]
            for a,b in zip(divisions, divisions[1:]):
                fieldstone(stone, origin, frame, GARDEN-.009, GARDEN+.009, a, b,
                           -.006 if j==0 else .011, .018 if j==0 else WALL_HEIGHT-.011, j==1)
        for angle in (lo,hi):
            post = origin + frame @ V((GARDEN*cos(angle),GARDEN*sin(angle),.014))
            add_bevel_box(oak, post, (.011,.013,.048), frame, .095)


def build_mill(batch, origin):
    stone, oak, tile, iron, linen = (batch[k] for k in ('stone', 'oak', 'tile', 'iron', 'linen'))
    frame = surface_frame(MILL, Y) @ Matrix.Rotation(-.75, 3, 'Z')

    def pt(x,y,z):
        return origin + frame @ V((x,y,z))

    for j in range(3):
        for k in range(10):
            a = (k + .48*(j%2))*tau/10
            fieldstone(stone, origin, frame, .071, .102-j*.003, a, a+.625, -.035 if j == 0 else -.012+.024*j, .048 if j == 0 else .025)
    # Overlapping courses of eight-sided timber siding and a pitched shingled crown.
    for k in range(10):
        z, r = .057+k*.017, .096-k*.00335
        add_cyl(oak, pt(0,0,z), pt(0,0,z+.018), r, r-.005, 8, cap=False)
    for k in range(5):
        r, z = .091-k*.0175, .22+k*.016
        add_cyl(tile, pt(0,0,z), pt(0,0,z+.019), r, max(.002,r-.022), 8, cap=False)
    for k in range(8):
        a = k*tau/8
        add_cyl(tile, pt(.094*cos(a),.094*sin(a),.055), pt(.062*cos(a),.062*sin(a),.222), .004,segs=4)
    for s in (-1,1):
        add_box(tile, pt(.032*s,-.099,.075), (.008,.015,.092),frame)
    add_box(tile,pt(0,-.10,.075),(.059,.01,.093),frame)
    add_cyl(tile,pt(0,-.104,.12),pt(0,-.082,.12),.031,segs=12)
    add_tube(oak,[(pt(.031*cos(j*pi/8),-.106,.12+.031*sin(j*pi/8)),.0045) for j in range(9)],sides=4)
    for k in range(3):
        top = .033-k*.011
        add_box(stone, pt(0,-.112-k*.015,(top-.006)*.5), (.076,.017,top+.006), frame)
    for h in (.063,.088):
        add_box(iron, pt(-.011,-.106,h), (.017,.003,.0032), frame)
    add_cyl(iron, pt(.014,-.105,.073),pt(.014,-.11,.073),.003,segs=6)
    add_box(iron, pt(0,-.075,.18),(.029,.011,.035),frame)
    add_box(tile, pt(0,-.083,.18),(.003,.005,.035),frame)
    add_box(tile, pt(0,-.083,.18),(.030,.005,.003),frame)
    add_cyl(tile,pt(0,-.04,.226),pt(0,-.126,.226),.015,segs=10)
    hub = pt(0,-.116,.226)
    add_cyl(iron,hub,pt(0,-.135,.226),.021,.014,12)
    for k in range(4):
        rotor = frame @ Matrix.Rotation(.48+k*pi/2, 3, 'Y')

        def blade(w,t):
            return hub + rotor @ V((w,.19*w,t))

        add_cyl(oak,hub,blade(0,.198),.0068,.0036,5)
        add_cyl(tile,blade(.043,.049),blade(.054,.195),.003,segs=4)
        prev = None
        for j in range(7):
            t = .052 + j*.0235
            width = .043+j*.0018
            if j%2 == 0:
                lash = (rotor @ Y)*.0047
                add_cyl(oak,blade(-.008,t)-lash,blade(width+.006,t)-lash,.0028,segs=4)
            row = []
            for i in range(4):
                u = i/3
                w = width*u
                bow = sin(pi*u)
                edge = (.004 if j==0 else -.005 if j==6 else 0)*bow
                row.append(linen.verts.new(blade(w,t+edge) - (rotor @ Y)*(-.0007+.006*bow)))
            if prev:
                for i in range(3):
                    linen.faces.new((prev[i],prev[i+1],row[i+1],row[i]))
            prev = row
    prev = None
    for k in range(13):
        a = -.99+k*.414
        foot = pt(.168*cos(a),.168*sin(a),0)
        add_cyl(oak,foot-MILL*.011,foot+MILL*.055,.005,segs=4)
        if prev:
            for h in (.015,.036):
                add_cyl(tile, prev+MILL*h,foot+MILL*h,.0035,segs=4,cap=False)
        prev = foot


def wet_masonry():
    """Cylindrical UVs give the narrow shaft its own texel density. Pack the
    box constellation into the emission channel of the damp stone, facing the gate.
    """
    v,u = np.mgrid[0:256,0:1024].astype("f")
    v = (v+.5)/256
    u = (u+.5)/1024
    x,y = np.cos(u*tau), np.sin(u*tau)
    grain = fbm3(x,y,v,15,4,seed=579)
    wet = fbm3(x,y,v,5.1,3,seed=580)
    rows = 9*v + .07*grain
    cols = 41*u + .49*(np.floor(rows)%2) + .04*grain
    joint = np.minimum(np.abs(np.sin(pi*rows)),np.abs(np.sin(pi*cols)))
    relief = sat(joint*5)*(.69+.16*wet)+grain*.28
    tint = mix(np.array([13,27,35]),np.array([97,85,68]),sat(.83-.86*v+.31*wet))
    tint *= (.65+.55*relief)[...,None]
    # Chalk box with three air holes. A line-of-sight clue from the waterline.
    a,b = 40*(u-.25), 4*(v-.44)
    edge = np.maximum(np.abs(a)-1.32,np.abs(b)-.49)
    glyph = np.exp(-(edge/.045)**2)
    for shift in (-.63,0,.63):
        glyph += np.exp(-((np.hypot(a-shift,b)-.146)/.043)**2)
    glow = glyph[...,None]*[253,176,90]
    stone = make_planet_material("Shaft", "WellShaft", tint+glow*.55, sat(.76-.47*v+.13*grain),
                    height_to_normal(relief,v*0,1.1), ao=.58+.37*sat(relief),
                    emissive=glow,emissive_strength=3.1,emissive_jpg=False)
    stone.use_backface_culling = False
    shell = bmesh.new()
    uv = shell.loops.layers.uv.new('UVMap')
    for k in range(64):
        coords = [(k/64,0),(k/64,1),((k+1)/64,1),((k+1)/64,0)]
        vertices = []
        for s,t in coords:
            r = .136 + .043*t
            vertices.append(shell.verts.new(WELL_FRAME @ V((r*cos(s*tau),r*sin(s*tau),WELL_LEVEL-(1-t)*DEPTH))))
        face = shell.faces.new(vertices)
        for loop,coord in zip(face.loops,coords):
            loop[uv].uv = coord
    link_mesh("WellShaft",shell,stone)


def listening_island(batch):
    """A hand-cranked gramophone over the star pool and a small cast fox.
    Placing in metres keeps the listening height independent of the well diameter.
    """
    copper = bmesh.new()
    casing, trim, patina = batch['oak'], batch['iron'], batch['tile']
    frame = WELL_FRAME
    inside = WELL*(WELL_LEVEL-DEPTH)
    foot = inside + frame @ V((-.030, -.031, 0))

    def pt(x, y, z):
        return foot + frame @ V((x/40, y/40, z/40))

    # A little island, the plinth, a ribbed walnut case and the black record.
    add_lathe(batch['stone'], foot, WELL,
              [(.028,-.004),(.026,.003),(.022,.005),(0,.005)], 14)
    for z, width, h, mat in ((.29,.73,.08,copper),(.46,.65,.28,casing),(.63,.76,.07,copper)):
        add_bevel_box(mat, pt(0,0,z), (width/40,.57/40,h/40), frame, .095)
    add_cyl(trim, pt(-.05,-.02,.67), pt(-.05,-.02,.70), .0055, segs=22)
    add_cyl(copper, pt(-.05,-.02,.702), pt(-.05,-.02,.73), .00136, segs=10)
    for y in (-.20, .20):
        for x in (-.26, .26):
            add_cyl(copper, pt(x,y,.32), pt(x,y,.60), .00056, segs=8)
    # Bent gooseneck with a flared, scalloped bell and a rolled brass lip.
    pipe = [(.28,.22,.62,.029),(.36,.25,.88,.051),(.34,.23,1.08,.064),
            (.24,.17,1.19,.086),(.13,.085,1.27,.11),(.03,-.015,1.36,.18),
            (-.075,-.127,1.45,.33),(-.114,-.168,1.48,.424)]
    add_tube(copper, [(pt(x,y,z),r/40) for x,y,z,r in pipe], sides=24, flute=.07)
    lip = pt(*pipe[-1][:3])
    horn_axis = (lip-pt(*pipe[-2][:3])).normalized()
    add_torus_arc(copper, lip, horn_axis, .424/40, .014/40, segs=24, sides=4)
    add_tube(copper, [(pt(x,-.04,z), .00048) for x,z in ((.3,.46),(.49,.46),(.49,.32),(.61,.32))], sides=6)
    # A seated bronze companion with a curled tail, upright ears and polished muzzle.
    def cast(mat, centre, size, rings=2):
        add_sphere(mat, pt(*centre), .025, scale=size, subdiv=rings, rot=frame)

    cast(patina, (.68,.02,.39), (.19,.21,.28))
    cast(copper, (.67,-.11,.71), (.21,.18,.18))
    cast(copper, (.66,-.245,.66), (.10,.13,.077))
    cast(trim, (.66,-.36,.68), (.045,.036,.035), 1)
    for sign in (-1,1):
        x = .67+.126*sign
        add_cyl(copper, pt(x,-.11,.807), pt(x+.055*sign,-.09,1.063), .0022, 0, 7)
        cast(trim, (.67+.091*sign,-.271,.74), (.024,.022,.023), 1)
        cast(copper, (.67+.074*sign,-.155,.328), (.053,.056,.155))
    curve = [(.78,.12,.43,.062),(.981,.06,.355,.101),(1.01,-.12,.26,.124),
             (.89,-.253,.24,.129),(.67,-.305,.235,.115),(.48,-.305,.263,.086),(.35,-.262,.342,.003)]
    add_tube(copper, [(pt(x,y,z),r/40) for x,y,z,r in curve], sides=9, cap_ends=True)
    brass = textured_prop_mat("WellPatinatedBrass", "WellBrass", (.90,.57,.19), (.41,.24,.08),
                              .34, .78, "metal", 192, 809)
    brass.use_backface_culling = False
    link_mesh("ListeningIsland", copper, brass, box_uv_scale=48.)
    marker = pt(0,0,1.25)
    print(f"[Well] glTF horn = {marker.x:.6f}, {marker.z:.6f}, {-marker.y:.6f}")


def build():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    mats = materials()
    samples = [atan2(r,z)/pi for r,z in ((.139,WELL_LEVEL-DEPTH),(.181,WELL_LEVEL),
                                        (.211,WELL_LEVEL),(.287,WELL_LEVEL))]
    body = build_uv_sphere('WellBody', mats['ground'], lambda n: radius(WELL_FRAME @ n),
                           segs=64, rings=36, polar_samples=samples)
    body.data.transform(WELL_FRAME.to_4x4())
    plant(mats['grain'])
    batch = {k:bmesh.new() for k in ('stone','oak','tile','linen','iron','pool')}
    place(batch, build_well, WELL*WELL_LEVEL, CURB_DIAMETER/.348, .305)
    mill_scale = MILL_HEIGHT/(.226 + .198*cos(.48))
    place(batch, build_mill, MILL*MILL_LEVEL, mill_scale, mill_scale)
    build_glade(batch)
    wet_masonry()
    listening_island(batch)
    for k,bm in batch.items():
        mats[k].use_backface_culling = False
        link_mesh(mats[k].name, bm, mats[k], smooth=k in ('linen','pool','iron'), box_uv_scale=17.)
    export_glb('PlanetWell')


def preview():
    render_dual_preview(
        'PlanetWell',
        sphere_cam=((-1.05,-2.14,4.20),(0,0,.03),41),
        surface_cam=((-.49,-.81,1.64),(-.119,-.062,.963),39),
        extra_cams=[("cave",(-.246,-.191,.889),(-.187,-.124,.846),40)],
        sun_key=((-4.9,-.9,3.75),(0,0,.25),808,(1.,.85,.67),1.3),
        sky_rim=((1.8,4.,2.5),(0,0,.3),660,(1.,.85,.61),2.1),
        extra_lights=[((2.8,-4.2,1.8),(0,0,.4),205,(.66,.79,1.),4.4)],
    )


if '--review' not in sys.argv:
    build()
if '--build-only' not in sys.argv:
    preview()
