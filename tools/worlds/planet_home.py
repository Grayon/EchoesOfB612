"""Sahara dune sea. Unit sphere, Blender +Z maps to the Harbor's +Y at 55 m/R."""
import random
import sys
from math import cos, pi, sin, sqrt, tau
from pathlib import Path

import bmesh
import bpy
import numpy as np
from mathutils import Matrix
from mathutils.bvhtree import BVHTree

sys.path.insert(0, str(Path(__file__).resolve().parent))
from common import (
    CACHE, V, X, Y, Z, add_bevel_box, add_box, add_cyl, add_lathe, add_rock,
    add_sphere, add_torus_arc, add_wooden_crate, build_uv_sphere,
    export_glb, fbm3, height_to_normal, link_mesh, make_planet_material,
    render_dual_preview, save_jpg, optical_material, sphere_grid, surface_frame,
    textured_prop_mat,
)

rng = random.Random(61201)
PAD_RADIUS = .99595  # leave margin for glTF float rounding under the detached Harbor
SHED = (-.277, -.099)
RADIO = (-.240, .108)
TOWERS = [(-.338, .018, .135), (-.294, .181, .124), (-.159, .205, .132)]
SOCK = (-.239, -.205)


def ramp(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def relief(x, y, z):
    """Asymmetric dunes. Bend the crest across the wind and let the two horns run ahead."""
    angle = np.arccos(np.clip(z, -1, 1))
    drift = fbm3(x, y, z, 3.6, 3, seed=113)
    wind = .72*x - .61*y - .33*z
    cross = .59*x + .74*y + .19*z
    arc = 8.5*cross + 1.37*np.sin(4*wind) + 1.43*drift
    phase = 26*wind + 1.6*np.sin(arc) + 2.2*drift + .58*np.cos(7*z + arc)
    # The short steep lee and a longer climbing windward slope meet at a cusp.
    t = (phase/tau) % 1
    dune = np.where(t < .205, (1 - t/.205)**2, (np.maximum(0, t - .205)/.795)**1.65)
    crest = dune * (.78 + .22*np.cos(arc - 1))
    shelf = fbm3(x, y, z, 3.2, 4, seed=191)
    rock = ramp(.085, .30, shelf + .10*np.sin(7*z + 4*x))
    # Long sandstone escarpments weather into two uneven beds. No radial rim.
    bed = shelf + .084*np.sin(7*z + 4*x) + .024*drift
    scarp = .034*ramp(.128,.22,bed) + .021*ramp(.25,.31,bed)
    h = -.024 + .012*drift + .047*crest*(1-.93*rock) + scarp + .022*shelf
    cap = ramp(.68, .91, z)
    # Grade the Harbor clearing into each neighbouring lee independently.
    # The first course outside .175R also stays below the clearance limit.
    blend = ramp(.18, .348 + .096*drift + .04*np.sin(11*x+4*y), angle)
    clearing = 1 - blend
    h = h*blend + (PAD_RADIUS-1)*clearing
    # Dune crests upwind of the workshop and relay, fading into open sand.
    lee = np.exp(-((x+.398+.047*np.sin(y*14))/.061)**2 - ((y-.03)/.34)**4)
    h += .046*lee*cap*blend
    for px, py, width, depth in [(*SHED,.088,.033), (*RADIO,.057,.041),
                                 *((tx,ty,.030,.043) for tx,ty,_ in TOWERS)]:
        d = np.hypot(x-px, y-py)
        hollow = ramp(width+.082, width*.82, d)*cap*ramp(.177,.227,angle)
        h = h*(1-hollow) + (-depth + .003*drift)*hollow
        clearing = np.maximum(clearing, hollow*.83)
    h = np.where(angle <= .222, np.minimum(h, PAD_RADIUS-1), h)
    return h, crest, rock, clearing, drift, phase


def trails(lon, angle):
    """Curved twin wheel ruts. Each route begins at the apron, with a shared fork."""
    rut = np.zeros_like(lon)
    road, berm = rut.copy(), rut.copy()
    for start, end, bearing, turn, phase in [
        (.121, 1.04, -1.94, .41, .2), (.127, .93, -.71, -.51, 2.2),
        (.151, .87, .91, .35, .7), (.164, .99, 2.49, -.53, .4),
        (.512, 1.03, -1.94, .41, .2),
    ]:
        heading = bearing + turn*np.sin(5.2*angle + phase) + .078*np.sin(13*angle + phase)
        slope = turn*5.2*np.cos(5.2*angle + phase) + 1.014*np.cos(13*angle + phase)
        if start > .5:
            heading -= 1.23 * ramp(.51, 1.04, angle)
        # Chord length avoids a longitude seam and corrects for the local path slope.
        s = np.sin(angle)
        d = 2*np.abs(np.sin(.5*(lon - heading)))*s / np.sqrt(1 + (s*slope)**2)
        fade = ramp(start - .042, start + .08, angle)*ramp(end, end-.4, angle)
        road = np.maximum(road, ramp(.030, .010, d)*fade)
        rut = np.maximum(rut, np.exp(-((d - .011)/.00265)**2)*fade)
        berm = np.maximum(berm, np.exp(-((d - .016)/.0035)**2)*fade)
    return road, rut, berm


def bake_sand(edge):
    # Give fine grit and tire tracks around the outpost a larger fraction of
    # the existing atlas. The UV density changes on a full latitude course.
    _, _, lon, lat, _, _, _ = sphere_grid(2048, 1024)
    theta = np.interp(pi/2-lat, [0,.934,pi], [0,edge,pi]).astype('f')
    x, y, z = np.sin(theta)*np.cos(lon), np.sin(theta)*np.sin(lon), np.cos(theta)
    lat = pi/2-theta
    h, crest, rock, clearing, drift, phase = relief(x, y, z)
    angle = theta
    dust = fbm3(x, y, z, 21, 4, seed=123)
    grit = fbm3(x, y, z, 107, 2, seed=149)
    grit += .23*np.random.default_rng(810).normal(size=x.shape).astype('f')
    grit += .81*ramp(.46,.31,angle)*fbm3(x, y, z, 392, 2, seed=503)
    ripple = np.sin(380*(.72*x - .61*y - .33*z) + 23*drift + 3.7*dust + 2.2*np.sin(phase))
    sand = 1 - rock*(1 - clearing)
    ridge = ramp(.50, .95, crest)*(1-clearing)
    strata = np.sin(465*h + 4*dust + grit)
    cliff = rock*(1 - clearing)
    fissure = np.exp(-np.square(12*dust + 1.1*grit))*cliff
    # Multi-radius concavity from the actual relief, including dune toes and mesa scarps.
    cavity = np.zeros_like(h)
    for step in (3, 10, 25):
        for axis in (0, 1):
            valley = np.roll(h, step, axis) + np.roll(h, -step, axis) - 2*h
            cavity += np.maximum(0, valley) * (8/step)
    cavity *= ramp(0, .13, pi - angle)*ramp(.045, .18, angle)
    road, rut, berm = trails(lon, angle)
    bend = np.abs(angle - .183 - .035*np.cos(lon*3 + .8) - .014*np.sin(7*lon))
    apron_track = ramp(.67, -.34, np.sin(lon)) * ramp(.52, .16, angle)
    rut = np.maximum(rut, np.exp(-((bend-.010)/.0028)**2)*apron_track)
    road = np.maximum(road, ramp(.032, .013, bend)*apron_track)
    rut *= (.81 + .15*np.sin(612*angle) + .25*grit)*(1-.75*cliff)*(1-.56*crest)
    # Contact shadows remain under the structures in the mobile renderer.
    contact = np.zeros_like(h)
    for px, py, radius in [(*SHED, .054), (*RADIO, .035),
                           *((px, py, .017) for px, py, _ in TOWERS)]:
        contact += np.exp(-((x - px)**2 + (y - py)**2)/radius**2)*ramp(.8, .92, z)
    ao = np.clip(1 - .57*cavity - .28*fissure - .25*rut - .51*contact, .32, 1)
    color = np.array([214, 151, 82], 'f') + (
        24*crest*(1-clearing) + 12*ridge + 14*drift + 22*dust + 3.8*ripple*sand
    )[..., None]
    color += (np.array([-51, -53, -35], 'f') + (strata*13 + 24*dust)[..., None])*cliff[..., None]
    color += (grit*(12 + 16*cliff + 12*clearing) - 40*fissure + 12*road - 46*rut
              + 15*berm - 3*clearing - 29*cavity - 27*contact)[..., None]
    rough = np.clip(.848 + .037*grit + .04*cliff - .055*road, .68, .97)
    # Filter surface slopes before the lower-resolution, lossless normal/ORM bake.
    def half(a):
        return a.reshape(512, 2, 1024, 2).mean((1, 3))

    detail = (h*106 + .119*ripple*sand + .175*dust + (.074 + .055*clearing)*grit
              + (.14*strata + .18*grit)*cliff - .18*fissure - .18*rut + .07*berm)
    normals = height_to_normal(half(detail), half(lat), strength=1.22)
    # Keep the shared packer's AO recipe, then supply the full detail color plate.
    mat = make_planet_material("Home • erg & sandstone", "PlanetHome",
                               np.stack([half(c) for c in color.transpose(2, 0, 1)], -1),
                               half(rough), normals, ao=half(ao))
    path = CACHE / "PlanetHome_Albedo.jpg"
    save_jpg(path, color*(.72 + .28*ao[..., None]), quality=93)
    bpy.data.images[path.name].reload()
    return mat


def build_surface():
    # Evaluate in one batch, then weld the duplicated seam/poles without merging loop UVs.
    segs, rings = 128, 78
    lat, lon = np.mgrid[pi/2:-pi/2:complex(rings+1), -pi:pi:complex(segs+1)]
    radii = 1 + relief(np.cos(lat)*np.cos(lon), np.cos(lat)*np.sin(lon), np.sin(lat))[0]
    it = iter(radii.flat)
    edge = 11*pi/rings
    ob = build_uv_sphere("SaharaBody", bake_sand(edge), lambda n: float(next(it)), segs, rings)
    for loop in ob.data.uv_layers.active.data:
        v = (1-loop.uv.y)*pi
        row = v*.934/edge if v <= edge else .934+(v-edge)*(pi-.934)/(pi-edge)
        loop.uv.y = 1-row/pi
    bm = bmesh.new()
    bm.from_mesh(ob.data)
    bmesh.ops.remove_doubles(bm, verts=list(bm.verts), dist=.000001)
    bm.to_mesh(ob.data)
    tree = BVHTree.FromBMesh(bm)
    bm.free()
    return tree


def anchor(x, y, yaw=0):
    n = V((x, y, sqrt(1 - x*x - y*y)))
    p = ground.ray_cast(n*1.5, -n)[0]
    rot = surface_frame(n, Y) @ Matrix.Rotation(yaw, 3, 'Z')
    return lambda x=0, y=0, z=0: p + rot @ V((x, y, z)), rot


def beam(a, b, r, bm=None):
    add_cyl(steel if bm is None else bm, a, b, r, segs=4, cap=False)


def workshop():
    pt, rot = anchor(*SHED, .67)
    add_bevel_box(stone, pt(z=-.009), (.211, .143, .036), rot)
    for side in (-1, 1):
        add_box(tin, pt(side*.074, 0, .042), (.004, .108, .078), rot)
        for y in (-.055, 0, .055):
            add_box(steel, pt(side*.072, y, .044), (.006, .006, .082), rot)
        tilt = rot @ Matrix.Rotation(side*.33, 3, 'Y')
        # Overlapping sheets with a chipped, staggered front lip.
        for i in range(5):
            y = (i-2)*.026
            dx = rng.uniform(-.003, .003)
            add_bevel_box(tin, pt(side*(.042+dx), y, .094-.34*dx),
                          (.091, .0265, .0038), tilt, bevel=.23)
            beam(pt(side*.001, y-.013, .111), pt(side*.084, y-.013, .082), .00135)
        for y in (-.056, .05):
            beam(pt(0, y, .108), pt(side*.078, y, .08), .0034)
            beam(pt(0, y, .081), pt(side*.039, y, .095), .0024)
            beam(pt(side*.072, y, .054), pt(side*.046, y, .082), .0023)
        # Sliding rails and partly retracted corrugated doors.
        add_box(tin, pt(side*.065, -.058, .043), (.024, .004, .069), rot)
        for x in (.053, .077):
            add_box(steel, pt(side*x, -.061, .044), (.0028, .003, .071), rot)
        for z in (.014, .073):
            add_box(oxide, pt(side*.065, -.061, z), (.025, .0024, .003), rot)
        dx = side*.046
        add_cyl(steel, pt(dx, -.041, .095), pt(dx, -.041, .067), .0013, segs=5)
        add_cyl(steel, pt(dx, -.041, .067), pt(dx, -.041, .063), .003, .008, segs=9)
        add_sphere(lamp, pt(dx, -.041, .062), .0046, subdiv=1)
        for i in range(12):
            y = -.061 + .011*i
            beam(pt(side*.002, y, .111), pt(side*.083, y, .083), .00085, ivory)
    add_box(tin, pt(0, .055, .044), (.15, .004, .078), rot)
    add_box(steel, pt(0, 0, .109), (.009, .134, .006), rot)
    add_box(steel, pt(0, -.059, .081), (.17, .006, .006), rot)
    add_box(wood, pt(.014, .034, .032), (.09, .031, .004), rot)
    for x in (-.025, .052):
        add_box(wood, pt(x, .034, .020), (.008, .028, .023), rot)
    for i in range(4):
        add_box(steel, pt(.009*i, .033, .036), (.004, .014, .004), rot)
    # Slatted tool rack with a pair of lit worktop strips.
    for z in (.042, .056):
        add_box(wood, pt(.015, .045, z), (.085, .020, .003), rot)
    add_box(lamp, pt(.015, .041, .054), (.041, .002, .0018), rot)
    for x in (-.024, -.012, .031, .045):
        add_box(steel, pt(x, .038, .048), (.004, .003, .011), rot)
    for x, y, size, z in [(-.089, -.046, .029, .009), (-.094, -.014, .024, .009),
                           (-.088, -.043, .021, .038), (-.042, .033, .018, .009)]:
        add_wooden_crate(wood, steel, pt(x, y, z), rot, size, rng)
    for x, y in [(.089, -.044), (.090, -.014), (-.092, .026), (.042, .008)]:
        foot = pt(x, y, .009)
        add_cyl(oxide, foot, foot+rot@Z*.036, .012, segs=12)
        for z in (.01, .027, .036):
            add_lathe(steel, foot, rot@Z, [(.0113, z-.002), (.0128, z-.0018),
                                           (.0128, z), (.0113, z+.0002)], segs=10)


def reflector(center, aim, radius, large=False):
    axis = aim.normalized()
    frame = surface_frame(axis)
    count = 28 if large else 10
    # Concentric parabolic courses with rolled metal rim and backing ribs.
    rings = [0, .22, .44, .64, .82, 1] if large else [0, .55, 1]
    profile = [(u*radius, .336*radius*u*u) for u in rings]
    add_lathe(ivory, center, axis, profile, segs=count)
    if large:
        add_torus_arc(steel, center+axis*(.336*radius), axis, radius, .0014, segs=count, sides=5)
    focus = center + axis*(.747*radius)
    add_cyl(steel, focus-axis*(.08*radius), focus+axis*(.07*radius),
            .066*radius, .048*radius, segs=8)
    for k in range(6 if large else 3):
        a = k*tau/(6 if large else 3)
        radial = frame @ V((cos(a), sin(a), 0))
        if large:
            elbow = center + (radial*.6 + axis*.105)*radius
            rim = center + (radial + axis*.328)*radius
            beam(center-axis*.002, elbow, .00125)
            beam(elbow, rim, .00125)
        if not large or k % 2 == 0:
            beam(center + (radial*.83 + axis*.23)*radius, focus, .016*radius)


def radio_house():
    pt, rot = anchor(*RADIO, .18)
    add_box(stone, pt(z=-.010), (.149, .114, .035), rot)
    add_bevel_box(tin, pt(z=.048), (.139, .099, .09), rot)
    for z in (.046, .095):
        add_box(steel, pt(z=z), (.149, .106, .004), rot)
    for x in (-.054, -.006, .047):
        add_box(steel, pt(x, -.05, .07), (.025, .005, .019), rot)
        add_box(wood, pt(x, -.053, .059), (.029, .005, .003), rot)
    add_box(wood, pt(-.027, -.052, .024), (.023, .005, .040), rot)
    add_box(lamp, pt(-.027, -.055, .034), (.013, .003, .007), rot)
    add_box(tin, pt(0, -.066, .047), (.11, .035, .004), rot @ Matrix.Rotation(.24, 3, "X"))
    for x in (-.050, .050):
        beam(pt(x, -.08, -.009), pt(x, -.08, .043), .0021)
    base = pt(.026, 0, .096)
    add_lathe(steel, base, rot@Z, [(0, 0), (.026, 0), (.026, .007), (.017, .009),
                                   (.009, .035), (.014, .036), (.014, .047), (0, .051)], 14)
    for i in range(8):
        a = i*tau/8
        add_sphere(ivory, base + rot@V((.022*cos(a), .022*sin(a), .007)), .0018, subdiv=1)
    reflector(base + rot@Z*.049, rot@V((.76, -.45, .59)), .066, True)
    # Photovoltaic panels set in fine contrasting mullions.
    tilt = rot @ Matrix.Rotation(.63, 3, 'X')
    for x in (-.064, -.033):
        pc = pt(x, -.005, .121)
        beam(pt(x, -.005, .096), pc, .003)
        add_box(steel, pc, (.029, .052, .003), tilt)
        for t in (-.025, 0, .025):
            add_box(ivory, pc + tilt@V((0, t, .002)), (.029, .0012, .001), tilt)
        for t in (-.014, 0, .014):
            add_box(ivory, pc + tilt@V((t, 0, .002)), (.0009, .052, .001), tilt)


def mast(x, y):
    pt, rot = anchor(x, y, .28)
    h = .164
    def corner(i, k):
        a = i*tau/3
        width = .019 - .012*k
        return pt(width*cos(a), width*sin(a), h*k)

    for i in range(3):
        add_cyl(steel, corner(i, 0)-rot@Z*.012, corner(i, 1), .0025, .00155, segs=5)
        for level in range(5):
            t, u = level/5, (level+1)/5
            beam(corner(i, u), corner(i+1, u), .0011)
            beam(corner(i, t), corner(i+1, u), .00125)
            beam(corner(i+1, t), corner(i, u), .00105)
    add_cyl(steel, pt(z=h-.006), pt(z=h+.048), .0034, .0008, segs=6)
    add_cyl(steel, pt(z=h-.003), pt(z=h+.001), .009, segs=7)
    add_sphere(lamp, pt(z=h+.048), .003, subdiv=1)
    for side in (-1, 1):
        hub = pt(side*.017, 0, h-.016+.01*side)
        beam(corner(0 if side > 0 else 1, .89), hub, .0018)
        reflector(hub, rot@V((.8*side, -.75, .22)), .0125)


def windsock():
    pt, rot = anchor(*SOCK)
    add_cyl(steel, pt(z=-.012), pt(z=.111), .0026, .00135, segs=7)
    for s in (-1, 1):
        beam(pt(z=.101), pt(-.017, 0, .100+s*.012), .00072)
    add_torus_arc(steel, pt(-.017, 0, .10), rot@X, .012, .0011, segs=12, sides=4)
    def edge(t, a):
        rad = .012*(1-.58*t)*(1 + .07*sin(3*a + 7*t))
        return pt(-.017-.079*t, .007*sin(5*t)+rad*cos(a), .10-.028*t*t+rad*sin(a))

    for i in range(6):
        bm = oxide if i%2 == 0 else ivory
        rows = [[bm.verts.new(edge(t, j*tau/12)) for j in range(12)] for t in (i/6, (i+1)/6)]
        for j in range(12):
            bm.faces.new((rows[0][j-1], rows[0][j], rows[1][j], rows[1][j-1]))


def fence():
    for a, b, count in [(1.45, 1.97, 7), (3.94, 4.48, 8)]:
        previous = None
        for t in np.linspace(a, b, count):
            r = .263 + .017*sin(6*t+.6)
            post, fr = anchor(r*cos(t), r*sin(t))
            add_box(wood, post(z=.006), (.0019, .0019, .023), fr)
            if previous:
                for z in (.007, .015):
                    beam(previous(z=z), post(z=z), .00047)
            previous = post


def outcrops():
    # Broken sandstone strata on scattered windward slopes. Offset, taper
    # and partially bury each shelf so the beds erode into the dune sea.
    for cx,cy,cz,yaw,size in [
        (-.55,.19,.81, .45,.109), (.56,-.46,.69, -.65,.091),
        (-.16,-.85,.50, .33,.112), (.87,.37,.31, .21,.073),
        (-.91,-.40,-.14, -.28,.124), (.26,.92,-.28, .56,.098),
        (-.32,.49,-.82, -.61,.137), (.72,-.41,-.56, -.39,.088),
    ]:
        n = V((cx,cy,cz)).normalized()
        axes = surface_frame(n) @ Matrix.Rotation(yaw, 3, 'Z')
        for i, (dx,dy,scale) in enumerate([(0,0,1), (.97,.31,.58), (-.92,-.1,.39)]):
            direction = (n + axes @ V((dx*size,dy*size,0))).normalized()
            base = ground.ray_cast(direction*1.5,-direction)[0]
            f = surface_frame(direction) @ Matrix.Rotation(yaw+.18*i, 3, 'Z')
            radius = size*scale
            offsets = [rng.uniform(.74,1.23) for _ in range(11)]
            last = None
            for level, width in [(-.49,1.19),(-.01,1.06),(.071,.86),(.112,.91),
                                 (.187,.74),(.199,.79),(.254,.71),(.30,.53)]:
                row = []
                for j, off in enumerate(offsets):
                    u = j*tau/len(offsets)
                    r = width*off*rng.uniform(.92,1.05)
                    v = V((1.26*r*cos(u), .61*r*sin(u), level+.044*sin(3*u+yaw)+.09*cos(u)))
                    row.append(stone.verts.new(base + f @ v * radius))
                if last:
                    for j in range(len(row)):
                        stone.faces.new((last[j-1], last[j], row[j], row[j-1]))
                last = row
            stone.faces.new(last)
    for i in range(181):
        a, theta = rng.uniform(0, tau), rng.uniform(.204, .62)
        n = V((cos(a)*sin(theta), sin(a)*sin(theta), cos(theta)))
        p = ground.ray_cast(n*1.5, -n)[0]
        r = rng.uniform(.001, .005) if theta < .36 else rng.uniform(.003,.016)
        add_rock(stone, p - n*.16*r, r, .76*r, r*.58, rng, 1, surface_frame(n))


def fit_outpost(batches, builder, at, height, *args):
    # The component profiles include underground footings. Scale about the
    # raycast grade, using only the above-ground part to set the height.
    old = {v for bm in batches for v in bm.verts}
    builder(*args)
    verts = [v for bm in batches for v in bm.verts if v not in old]
    base = anchor(*at)[0]()
    up = base.normalized()
    factor = height / max((v.co-base).dot(up) for v in verts)
    for v in verts:
        v.co = base + (v.co-base)*factor
    measured = max((v.co-base).dot(up) for v in verts)
    print(f"[OUTPOST] {builder.__name__} height={measured:.6f}R")
    assert abs(measured-height) < .00001
    return factor


def build():
    global ground, stone, tin, steel, ivory, oxide, wood, lamp
    bpy.ops.wm.read_factory_settings(use_empty=True)
    ground = build_surface()
    batches = [bmesh.new() for _ in range(7)]
    stone, tin, steel, ivory, oxide, wood, lamp = batches
    fit_outpost(batches, workshop, SHED, .075)
    fit_outpost(batches, radio_house, RADIO, .105)
    for x, y, height in TOWERS:
        scale = fit_outpost(batches, mast, (x,y), height, x, y)
        pt, rot = anchor(x, y, .28)
        for i in range(3):
            a = i*tau/3
            guy, _ = anchor(x+.040*cos(a+.28), y+.040*sin(a+.28))
            r = (.019-.012*.77)*scale
            beam(pt(r*cos(a), r*sin(a), .164*.77*scale), guy(z=-.002), .00029)
    fit_outpost(batches, windsock, SOCK, .064)
    fence()
    outcrops()
    for bm, name, c0, c1, grain, rough, metal, scale, size in [
        (stone, "HomeBeds", (.81,.57,.36), (.43,.22,.13), "stone", .89, 0, 10, 288),
        (tin, "HomeZinc", (.63,.63,.58), (.41,.22,.14), "corrugated", .48, .57, 12, 256),
        (steel, "HomeSteel", (.115,.15,.19), (.28,.18,.115), "metal", .58, .57, 9, 160),
        (ivory, "HomeEnamel", (.85,.82,.74), (.61,.50,.39), "painted_metal", .51, .65, 7, 192),
        (oxide, "HomeVermilion", (.86,.24,.09), (.53,.13,.04), "fabric", .79, 0, 16, 96),
        (wood, "HomeCedar", (.62,.42,.25), (.30,.15,.08), "wood", .84, 0, 11, 128),
    ]:
        mat = textured_prop_mat(name, name, c0, c1, rough, metal, grain, size, seed=size+31)
        if bm in (ivory, oxide):
            mat.use_backface_culling = False
        if bm == stone:
            bm.normal_update()
            for edge in bm.edges:
                if edge.is_manifold and edge.calc_face_angle() > .99:
                    edge.smooth = False
        link_mesh(name, bm, mat, smooth=bm in (ivory, oxide, stone), box_uv_scale=scale if bm == stone else scale*1.6)
    link_mesh("HomeLamps", lamp, optical_material("HomeAmber", (1, .62, .18),
                                          emit=(1, .53, .11), emit_strength=6.2))
    # The clearance test includes braces, guy wires and all of the outer rock ledges.
    near = 1
    for ob in bpy.context.scene.objects:
        if ob.name == "SaharaBody":
            # Include the entire first ring outside the clearance disk so
            # the convex hull of every intersecting triangle fits under .996R.
            cap = [v.co.length for v in ob.data.vertices if v.co.z > .95 and v.co.xy.length < .221]
            print(f"[HARBOR] max cap vertex radius={max(cap):.7f}R")
            assert max(cap) <= .996
            continue
        # Project onto the deck and measure edges as well as the triangle interiors.
        xy = np.array([tuple(v.co.xy) for v in ob.data.vertices])
        a = xy[np.array([tuple(f.vertices) for f in ob.data.polygons])]
        b = np.roll(a, -1, axis=1)
        d = b-a
        side = a[..., 0]*b[..., 1] - a[..., 1]*b[..., 0]
        assert not ((side.min(1)>0) | (side.max(1)<0)).any(), ob.name
        t = np.clip(-(a*d).sum(2)/np.maximum((d*d).sum(2), 1e-15), 0, 1)
        near = min(near, np.linalg.norm(a+t[..., None]*d, axis=2).min())
    print(f"[HARBOR] pad radius={PAD_RADIUS}, nearest prop triangle={near:.6f}R")
    assert near > .185
    export_glb("PlanetHome")


def preview():
    render_dual_preview(
        "PlanetHome",
        sphere_cam=((.54, -2.54, 3.42), (0, 0, .014), 39),
        surface_cam=((.090, -.483, 1.362), (-.230, -.024, .975), 43),
        sun_key=((-5.6, -1.95, 3.25), (0, 0, .12), 1100, (1, .83, .63), .67),
        sky_rim=((3.8, 3.4, 2.6), (0, 0, .12), 260, (.53, .69, 1), 3.4),
        world_color=(.002, .003, .006), samples=24,
        extra_lights=[((2, -4.5, .1), (0, 0, .2), 106, (1, .85, .69), 4.5),
                      ((-.17, -.23, .987), (-.27, -.10, .963), .22, (1, .69, .42), .14)],
    )


if "--review" not in sys.argv:
    build()
if "--build-only" not in sys.argv:
    preview()
