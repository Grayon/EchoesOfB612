"""329 • Lamplighter. One unit radius = 15 m. Blender 5.3, --review or --build-only."""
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
    CACHE, V, X, Y, Z, save_png, add_bevel_box, add_box, add_cyl, add_glass_mat, add_lathe,
    add_rock, add_sphere, add_tapered_tuft, add_torus_arc, add_tube,
    build_uv_sphere, export_glb, fbm3, height_to_normal, link_mesh,
    make_planet_material, render_dual_preview, ridged3, optical_material, sphere_grid,
    surface_frame, textured_prop_mat, value_noise3,
)

# An absolute position, independent of the slope and relief under the plinth.
MANTLE = V((-.020, -.060, 1.232))
PLINTH = 1.006
CABIN = (.130, .188)
BENCH = (-.118, .154)
rng = random.Random(61203)

# Prominent bold impact craters matching 03_planet_twilight_329_sphere.jpg
CRATERS = [
    (V((-0.46, -0.78, 0.42)).normalized(), 0.24, 0.095),
    (V((0.26, -0.84, 0.46)).normalized(), 0.23, 0.092),
    (V((-0.08, -0.96, 0.10)).normalized(), 0.16, 0.068),
    (V((-0.56, -0.66, -0.48)).normalized(), 0.27, 0.105),
    (V((0.52, -0.70, -0.38)).normalized(), 0.25, 0.096),
    (V((0.02, -0.74, -0.66)).normalized(), 0.22, 0.082),
    (V((-0.88, -0.22, 0.34)).normalized(), 0.22, 0.084),
    (V((0.86, -0.20, 0.38)).normalized(), 0.20, 0.076),
    (V((-0.84, 0.38, -0.24)).normalized(), 0.26, 0.092),
    (V((0.82, 0.42, -0.22)).normalized(), 0.25, 0.088),
    (V((0.14, 0.90, 0.34)).normalized(), 0.24, 0.088),
    (V((-0.34, 0.84, -0.36)).normalized(), 0.28, 0.096),
    (V((0.36, 0.78, -0.46)).normalized(), 0.24, 0.086),
    (V((-0.24, -0.46, 0.72)).normalized(), 0.14, 0.048),
    (V((0.68, -0.58, 0.24)).normalized(), 0.15, 0.056),
    (V((-0.20, -0.88, -0.32)).normalized(), 0.15, 0.058),
]


def terrain(x, y, z):
    mass = fbm3(x, y, z, 3.3, 4, seed=307)
    plates = ridged3(x, y, z, 6.7, 3, seed=311)
    fault = fbm3(x, y, z, 14, 3, seed=337)
    clearing = np.clip((z - .908) * 28, 0, 1)
    disp = (.074 * mass + .059 * (plates - .52) + .038 * fault) * (1 - .91 * clearing)
    disp += .007 * clearing
    basins = np.zeros_like(x)
    ejecta = np.zeros_like(x)
    for c, radius, depth in CRATERS:
        chord = np.sqrt(np.maximum(0, 2 - 2 * (x*c.x + y*c.y + z*c.z)))
        r = chord / radius + .17 * fault + .10 * (plates - .55)
        bowl = np.clip(1 - r ** 2, 0, 1) ** 1.12
        rim = np.exp(-((r - 1.01) / .165) ** 2) * (.95 + .75 * fault)
        disp += depth * (.30 * rim - 1.18 * bowl)
        basins += bowl
        ejecta += rim
    # Wind-scoured lee behind the light. A level inner bench gives the shed,
    # ladder and seat a common footing below a fractured basalt parapet.
    d = (((x-.035)/.274)**4 + ((y-.211)/.165)**4)**.25
    d += .108*fault + .071*(plates-.5)
    cap = np.clip((z-.71)*8, 0, 1)
    hollow = np.clip((1.33 - d)/.49, 0, 1)
    hollow = hollow*hollow*(3 - 2*hollow)*cap
    lip = np.exp(-((d-1.39)/.20)**2)*cap
    floor = (.852 + .004*fault)/np.maximum(.78,z) - 1
    disp = disp*(1-hollow) + floor*hollow + (.027 + .035*fault)*lip
    # Preserve a small level crown, with the lamp foundation buried in it.
    dist = np.hypot(x - MANTLE.x, y - MANTLE.y)
    crown = np.clip((.111-dist)/.054, 0, 1)
    crown = crown*crown*(3-2*crown)*cap
    disp = disp*(1-crown) + (PLINTH/np.maximum(.78,z)-1)*crown
    return disp, mass, plates, fault, basins + .56*hollow, ejecta + lip


def build_basalt():
    # Sample displacement in a single batch at precisely the UV grid vertices.
    segs, rings = 120, 78
    lat, lon = np.mgrid[pi/2:-pi/2:complex(rings+1), -pi:pi:complex(segs+1)]
    heights = terrain(np.cos(lon)*np.cos(lat), np.sin(lon)*np.cos(lat), np.sin(lat))[0]
    radii = iter((1 + heights).flat)
    # Concentrate texels around the refuge. Keep the same smooth normal map
    # and albedo resolutions, with both maps following the revised latitude UV.
    edge = 10*pi/rings
    _, _, lon, lat, _, _, _ = sphere_grid(2048, 1024)
    theta = np.interp(pi/2-lat, [0,1.0,pi], [0,edge,pi]).astype('f')
    x, y, z = np.sin(theta)*np.cos(lon), np.sin(theta)*np.sin(lon), np.cos(theta)
    lat = pi/2-theta
    disp, mass, plates, fault, basins, rim = terrain(x, y, z)
    # Fractures broken by finer chips and vesicles, including on the crater lips.
    strata = ridged3(x + .025*fault, y, z*1.55, 24, 3, seed=317)
    chips = fbm3(x, y, z, 85, 2, seed=313)
    grain = value_noise3(x*244, y*244, z*244, 329)
    polar = np.clip((.47-theta)*10,0,1)
    grain += .62*polar*value_noise3(x*595,y*595,z*595,331)
    seams_rock = polar*np.sin(318*disp + 5*chips + 1.4*grain)
    fissure = np.clip((strata - .725) * 5 + .38*fault + .15*chips, 0, 1)
    pores = np.clip((-grain - .36 - .35*chips) * 2.2, 0, 1)
    dust = np.clip((z - .759 + .066*fault + .023*chips) * 4.3, 0, 1) ** 1.45
    shade = 60 + 12*seams_rock + 43*mass + 39*(plates-.5) + 32*fault + 25*chips + 23*grain + 14*rim
    # Fine fault lines break up the softer deposit at the pole.
    seams = np.clip(1 - np.abs(fault+.024*chips)*39,0,1)*np.clip(.6+2*plates-2*strata,0,1)
    shade *= (1 - .39 * fissure - .33 * pores) * (1 - .29 * basins)
    albedo = shade[..., None] * np.array([1., 1., 1.045], np.float32)
    albedo += (dust * (.84 + .4 * chips - .46 * fissure - .32 * pores))[..., None] * [74, 49, 26]

    contact = np.zeros_like(z)
    for (px, py), w, depth in [(CABIN,.078,.068), (BENCH,.066,.028), (MANTLE.xy,.029,.029)]:
        contact += np.exp(-(((1+disp)*x-px)/w)**2 - (((1+disp)*y-py)/depth)**2)
    contact *= np.clip((z-.80)*12,0,1)
    albedo *= (1 - .56*seams - .20*contact)[...,None]

    # The scalar and tangent maps are baked at 1K. Estimate sky occlusion from
    # opposing height samples at pebble, lip and crater scales, with a wrapped seam.
    h = disp[::2, ::2]
    blocked = np.zeros_like(h)
    # Across a pole, continue along the opposite meridian of the same cap.
    rows, cols = h.shape
    pad = 28
    north = np.roll(h[:pad][::-1], cols // 2, axis=1)
    south = np.roll(h[-pad:][::-1], cols // 2, axis=1)
    padded = np.vstack((north, h, south))
    for step in (2, 6, 14, 28):
        around = (np.roll(h, step, axis=1) + np.roll(h, -step, axis=1)
                  + padded[pad-step:pad-step+rows] + padded[pad+step:pad+step+rows]) * .25
        blocked += np.clip((around - h) * (32 / step), 0, .23)
    cavity = .27*fissure + .18*pores + .31*basins + .26*seams + .44*contact
    ao = np.clip(1 - blocked - cavity[::2, ::2], .22, 1)
    rough = np.clip(.849 + .065 * fault[::2, ::2] + .05 * blocked, .69, .98)
    relief = .061*seams_rock + 1.5*disp + .18*strata + .15*chips + .059*grain - .14*fissure - .081*pores - .066*seams
    normal = height_to_normal(relief[::2, ::2], lat[::2, ::2], strength=3.0)
    # Bake the same 18% cavity contribution as common, keeping native 1K ORM
    # samples instead of doubling identical channels for a 2K base color.
    albedo *= (.82 + .18 * ao.repeat(2, 0).repeat(2, 1))[..., None]
    basalt = make_planet_material("TwilightBasalt", "PlanetTwilight", albedo, rough, normal)
    packed = CACHE / "PlanetTwilight_ORM.png"
    save_png(packed, np.dstack((ao, rough, np.zeros_like(h))) * 255)
    bpy.data.images[packed.name].reload()
    body = build_uv_sphere("TwilightBody", basalt, lambda n: next(radii), segs, rings)
    for loop in body.data.uv_layers.active.data:
        v = (1-loop.uv.y)*pi
        row = v/edge if v <= edge else 1+(v-edge)*(pi-1)/(pi-edge)
        loop.uv.y = 1-row/pi
    bm = bmesh.new()
    bm.from_mesh(body.data)
    bmesh.ops.remove_doubles(bm, verts=list(bm.verts), dist=1e-5)
    bm.to_mesh(body.data)
    tree = BVHTree.FromBMesh(bm)
    bm.free()
    return tree


def materials():
    def finish(name, color, wear, rough, metal, grain, seed, size=160):
        key = "Twilight" + name
        return textured_prop_mat(key, key, color, wear, rough, metal, grain, size, seed)

    # Cloud the glass near the ferrules without hiding the brighter mantle.
    v,u = np.mgrid[0:1:128j,0:1:96j]
    frost = np.random.default_rng(329).normal(0,1,u.shape)
    warm = np.exp(-((u-.5)**2*3+(v-.55)**2*5))
    diffuser = np.dstack((234+21*warm,119+85*warm+6*frost,31+63*warm,139-64*warm+16*frost))
    panes = add_glass_mat("TwilightFrost", (1., .72, .32), .28, .31, frost=diffuser, emit_strength=3.6)
    return {
        "stone": finish("Lava", (.53, .48, .41), (.14, .14, .16), .82, 0, "stone", 337, 192),
        "iron": finish("Foundry", (.092, .105, .119), (.31, .285, .244), .39, .78, "metal", 347),
        "wood": finish("Larch", (.632, .49, .351), (.11, .071, .048), .79, 0, "wood", 349, 192),
        "roof": finish("Oxide", (.58, .492, .409), (.324, .135, .06), .49, .80, "corrugated", 353),
        "trim": finish("Tin", (.68, .53, .31), (.22, .155, .097), .43, .72, "metal", 359, 128),
        "glass": panes,
        "flame": optical_material("TwilightMantle", (1., .66, .215), rough=.24,
                           emit=(1., .625, .176), emit_strength=7.8),
    }


def streetlamp(m):
    iron, trim = m["iron"], m["trim"]

    def p(x, y, z):
        return MANTLE + V((x, y, z))

    # Octagonal pedestal, inset panels, turned acanthus foot, reeded shaft.
    add_lathe(iron, MANTLE, Z, [(.052,-.582), (.052,-.535), (.049,-.532),
              (.046,-.532), (.047,-.524), (.042,-.52), (.034,-.434),
              (.041,-.43), (.041,-.424), (.03,-.42), (.028,-.409)], 8)
    for i in range(8):
        a = (i + .5) * tau/8
        d = V((cos(a), sin(a), 0))
        add_cyl(iron, p(0,0,-.522) + d*.040, p(0,0,-.432) + d*.032, .0026, .002, 5)
    add_lathe(iron, MANTLE, Z, [
        (.027,-.416), (.027,-.408), (.021,-.404), (.023,-.399), (.026,-.395),
        (.026,-.387), (.017,-.364), (.018,-.356), (.022,-.355), (.022,-.351),
        (.016,-.347), (.012,-.16), (.016,-.159), (.016,-.154), (.014,-.151),
        (.016,-.121), (.019,-.118), (.019,-.112), (.012,-.109), (.01,-.069)], 16)
    for i in range(12):
        d = V((cos(i*tau/12), sin(i*tau/12), 0))
        add_cyl(iron, p(0,0,-.351)+d*.0157, p(0,0,-.157)+d*.012, .0017, .00135, 5, cap=False)
    for z, r in [(-.428,.041), (-.401,.023), (-.352,.022), (-.155,.016), (-.116,.019)]:
        add_lathe(trim, MANTLE, Z, [(r,z-.0017), (r+.001,z), (r,z+.0017)], 12)

    # Scrolls under the ladder-rest and a six-way openwork lantern cradle.
    add_cyl(iron, p(-.086,0,-.134), p(.086,0,-.134), .0039, segs=8)
    for s in (-1, 1):
        add_sphere(trim, p(s*.086,0,-.134), .0054, subdiv=1)
        for x, z, r, phase in [(.039,-.149,.015,pi*.95), (.069,-.145,.010,pi*1.14)]:
            path = [(p(s*.011,0,-.177),.0027), (p(s*(x-.017),0,z-.013),.002)]
            for j in range(13):
                a = phase - j*.58
                rad = r * (1 - j*.061)
                path.append((p(s*(x+rad*cos(a)),0,z+rad*sin(a)),.0019-j*.000065))
            add_tube(iron, path, 5, cap_ends=True)
    for i in range(6):
        a = i*tau/6
        d = V((cos(a), sin(a), 0))
        add_tube(iron, [(p(0,0,z)+d*r,w) for r,z,w in [
            (.01,-.11,.003),(.017,-.095,.0024),(.039,-.086,.0022),(.044,-.08,.002),
            (.044,-.074,.002),(.039,-.069,.0024),(.031,-.068,.0025)]], 5)
        add_cyl(iron, p(0,0,-.064)+d*.045, p(0,0,.064)+d*.069, .004, .0044, 6)
        add_tube(iron, [(p(0,0,h)+d*r,w) for r,h,w in [
            (.02,.122,.002),(.064,.081,.0025),(.076,.076,.0038),(.082,.089,.0008)]], 5)
        # Gilded ferrules and split scrolls at the six corners of the lantern.
        lateral = V((-d.y, d.x, 0))
        for side in (-1, 1):
            add_tube(trim, [(p(0,0,z)+d*r+lateral*side*w, gauge) for r,z,w,gauge in [
                (.061,.034,0,.0019), (.064,.046,.006,.0016), (.065,.052,.015,.0014),
                (.066,.052,.020,.0014), (.066,.047,.021,.0012), (.065,.045,.017,.001)]], 5)
        add_cyl(trim, p(0,0,-.061)+d*.046, p(0,0,-.052)+d*.047, .0056, .0042, 7)
    # Glass remains an open-ended shell, so the beam exits through one pane.
    glass = m["glass"]
    uv = glass.loops.layers.uv.new("UVMap")
    for i in range(6):
        a,b = i*tau/6,(i+1)*tau/6
        verts = [glass.verts.new(p(r*cos(t), r*sin(t), z)) for r,t,z in
                 [(.044,a,-.063),(.044,b,-.063),(.068,b,.063),(.068,a,.063)]]
        face = glass.faces.new(verts)
        for loop, st in zip(face.loops,[(0,0),(1,0),(1,1),(0,1)]):
            loop[uv].uv = st
    add_lathe(iron, MANTLE, Z, [(0,-.071),(.044,-.071),(.049,-.066),(.049,-.061),(0,-.061)], 6)
    add_lathe(trim, MANTLE, Z, [(.0495,-.065),(.0495,-.062)], 6)
    add_lathe(trim, MANTLE, Z, [(.013,-.062),(.016,-.046),(.012,-.04),(.013,-.031),(0,-.031)], 10)
    add_lathe(m["flame"], MANTLE, Z,
              [(0,-.039),(.012,-.033),(.020,-.009),(.019,.011),(.012,.025),(0,.039)], 16)
    add_lathe(iron, MANTLE, Z, [(0,.06),(.076,.06),(.077,.069),(.072,.074),
              (.028,.114),(.029,.119),(.019,.122),(.015,.132)], 6)
    add_lathe(trim, MANTLE, Z, [(.0775,.064),(.0775,.067)], 6)
    add_lathe(iron, MANTLE, Z, [(.014,.13),(.022,.134),(.022,.139),(.008,.15),
              (.005,.154),(.008,.161),(.005,.166),(0,.184)], 12)


    # Scale the entire ironwork around the actual flame, including the crown.
    scale = (PLINTH + .300 - MANTLE.z) / .184
    for bm in m.values():
        for vert in bm.verts:
            vert.co = MANTLE + scale*(vert.co - MANTLE)
    top = max(v.co.z for v in iron.verts)
    assert abs(top - PLINTH - .300) < 1e-5
    print(f"[LIGHT] height={top-PLINTH:.6f}R lampOrigin=({MANTLE.x:.6f}, "
          f"{MANTLE.z:.6f}, {-MANTLE.y:.6f}) glTF")


def shack(m, base, frame):
    wood, iron, tin = m["wood"], m["iron"], m["trim"]

    def p(x, y, z):
        return base + frame @ V((x, y, z))

    def plank(x, y, z, w, d, h, rot=frame):
        add_box(wood, p(x, y, z), (w, d, h), rot)

    # Recess the door within individual gable planks. Deep backing darkens the gaps.
    add_box(iron, p(0,0,.087), (.212,.169,.196), frame)
    for side in (-1, 1):
        for i in range(-6, 7):
            x = i*.017
            high = .26 - .61*abs(x)
            low = .209 if side < 0 and -2 <= i <= 2 else -.009
            plank(x, side*(.09+rng.uniform(0,.002)), (high+low)/2, .0156, .012, high-low)
        for i in range(-5, 6):
            plank(side*(.11+rng.uniform(0,.0016)), i*.0165, .089, .012,.0153,.202)
        for sy in (-1, 1):
            plank(side*.11,sy*.092,.088,.016,.016,.201)
        plank(side*.048,-.1,.103,.012,.014,.217)
    for i in range(-2, 3):
        plank(i*.0165,-.09,.101,.01585,.009,.202)
    plank(0,-.104,.209,.115,.013,.014)
    plank(0,-.113,.005,.112,.046,.012)
    for z in (.023,.18):
        plank(0,-.098,z,.083,.008,.011)
        add_box(iron, p(-.029,-.103,z), (.027,.002,.005), frame)
    plank(0,-.098,.101,.009,.006,.177,frame @ Matrix.Rotation(.443,3,'Y'))
    add_torus_arc(iron, p(.03,-.104,.072), frame@Y, .006, .0015, segs=10, sides=4)
    add_box(iron,p(.03,-.099,.078),(.006,.012,.006),frame)
    # Glowing mullioned window set into a projecting sill.
    add_box(iron,p(.118,-.014,.112),(.005,.055,.068),frame)
    window = bmesh.new()
    add_box(window,p(.121,-.014,.112),(.001,.048,.057),frame)
    for i in (-1,0,1):
        t = .003 if i == 0 else .007
        plank(.124,-.014+i*.025,.112,.007,t,.064)
        plank(.124,-.014,.112+i*.030,.009,.057,t)

    # A folded sheet profile and aligned UVs carry the corrugations over the eaves.
    roof = m["roof"]
    uv = roof.loops.layers.uv.new('UVMap')
    for s in (-1,1):
        prior = None
        for i in range(113):
            u = i / 112
            y = (u-.5)*.23
            dz = .0021*cos(28*tau*u)
            row = [roof.verts.new(p(s*x,y,.266-.61*x+dz)) for x in (0,.135)]
            if prior:
                face = roof.faces.new([*prior,*reversed(row)])
                for loop, tex in zip(face.loops, [((i-1)/56,0),((i-1)/56,1.35),(i/56,1.35),(i/56,0)]):
                    loop[uv].uv = tex
            prior = row
        for y in (-.107,.107):
            plank(s*.065,y,.218,.153,.012,.012,frame@Matrix.Rotation(s*.548,3,'Y'))
    add_cyl(iron,p(0,-.117,.266),p(0,.117,.266),.006, segs=8)
    add_tube(tin,[(p(x,.035,z),.0104) for x,z in [
             (.069,.206),(.069,.253),(.074,.268),(.074,.31)]],10)
    add_cyl(iron,p(.074,.035,.301),p(.074,.035,.309),.012,segs=10)
    add_cyl(tin,p(.074,.035,.31),p(.074,.035,.321),.019,.001,10)

    # The left rail meets the pitched roof lower, so its foot sits nearer the wall.
    def rail_y(x,z):
        return -.1188 + .234*(z - (.266 + .61*x))

    for x in (-.102,-.058):
        plank(x,rail_y(x,.125),.125,.0075,.008,.299,frame@Matrix.Rotation(-.23,3,'X'))
    for i in range(10):
        z = .016 + i*.026
        add_cyl(wood,p(-.102,rail_y(-.102,z),z),p(-.058,rail_y(-.058,z),z),.00325,segs=7)
    # Pressed kerosene cans with raised X seams, spouts and strap handles.
    for j in range(2):
        x = .072 + j*.039
        h = .053 - j*.009
        add_bevel_box(tin,p(x,-.122,h/2-.003),(.035,.023,h),frame,.17)
        for s in (-1,1):
            add_cyl(tin,p(x+s*.012,-.133,.004),p(x-s*.012,-.133,h-.01),.00145,segs=5)
        add_tube(tin,[(p(x+dx,-.122,h+dz),.0019) for dx,dz in [
            (-.006,-.004),(-.006,.004),(.012,.004),(.012,-.004)]],5)
        add_cyl(iron,p(x-.013,-.122,h-.005),p(x-.016,-.122,h+.004),.004,segs=7)
    drum = p(.151,-.082,-.012)
    add_lathe(tin,drum,frame@Z,[(.03,0),(.03,.084),(.032,.085),(.032,.089),(0,.089)],14)
    for z in (.012,.032,.066):
        add_lathe(iron, drum,frame@Z,[(.029,z),(.032,z+.001),(.032,z+.004),(.029,z+.005)],14)
    add_cyl(iron,p(.162,-.091,.076),p(.162,-.091,.082),.006,segs=8)
    return window


def summit(tree):
    mats = materials()
    m = {key: bmesh.new() for key in mats}

    def anchor(x, y, offset=0):
        n = V((x, y, sqrt(1 - x*x - y*y)))
        return tree.ray_cast(n*2, -n)[0] + n*offset, surface_frame(n, Y)

    streetlamp(m)

    def footing(x, y):
        return tree.ray_cast(V((x, y, 1.5)), -Z)[0]

    assert abs(footing(MANTLE.x, MANTLE.y).z - PLINTH) < .0001
    # Keep all pieces of the refuge, including the illuminated window and the
    # ladder, in the same local space until they have been fitted to the shelf.
    house = {key: bmesh.new() for key in ("iron", "wood", "trim", "roof")}
    window = shack(house, V((0, 0, 0)), Matrix.Identity(3))
    base = footing(*CABIN)
    scale = .145 / .272  # roof ridge, excluding the stovepipe
    frame = Matrix.Rotation(-.16, 3, 'Z') @ Matrix.Scale(scale, 3)
    for bm in (*house.values(), window):
        for vert in bm.verts:
            vert.co = base + frame @ vert.co
    roof_top = max(v.co.z for v in house["iron"].verts if v.co.y < base.y)
    print(f"[REFUGE] ridge={roof_top-base.z:.6f}R grade={base.z:.6f}R "
          f"chimney={max(v.co.z for v in house['trim'].verts)-base.z:.6f}R")
    assert abs(roof_top - base.z - .145) < .0001
    for key,bm in house.items():
        if not m[key].verts:
            m[key].free()
            m[key] = bm
        else:
            mesh = bpy.data.meshes.new("Refuge")
            bm.to_mesh(mesh)
            m[key].from_mesh(mesh)
            bpy.data.meshes.remove(mesh)
            bm.free()
    link_mesh('TwilightWindow',window,mats['glass'],smooth=False,box_uv_scale=24)

    # Half-metre seat height with a low stone back, turned towards the lamp.
    base = footing(*BENCH)
    frame = Matrix.Rotation(.38, 3, 'Z')
    add_bevel_box(m["stone"], base+Z*.027, (.126,.038,.012), frame, .20)
    add_bevel_box(m["stone"], base+frame@V((0,.015,.045)), (.117,.009,.030), frame, .18)
    for x in (-.041,.041):
        foot = base+(frame@X)*x
        for z, w, d, h in [(.001,.025,.029,.015),(.012,.016,.024,.013),(.019,.021,.029,.007)]:
            add_bevel_box(m["stone"], foot+Z*z, (w,d,h), frame,.13)
    print(f"[REFUGE] bench={max(v.co.z for v in m['stone'].verts)-base.z:.6f}R")

    basket = footing(-.035,.221) - Z*.002
    for j in range(9):
        d = V((cos(j*tau/9),sin(j*tau/9),0))
        add_cyl(m["iron"], basket+d*.013, basket+d*.022+Z*.054, .0015, segs=5)
    for z, r in [(.013,.016),(.031,.019),(.049,.022)]:
        add_lathe(m["iron"],basket,Z,[(r,z), (r+.0007,z+.003)],12)
    add_cyl(m["iron"],basket+Z*.011,basket+Z*.015,.016,segs=12)

    # Gravel fans below the fractured wall, leaving the door and bench free.
    gravel = random.Random(329)
    for i in range(72):
        x = gravel.uniform(-.19,.18)
        y = gravel.uniform(.084,.270)
        if (x > .035 and y > .099) or (x < -.042 and .10 < y < .20):
            continue
        r = gravel.uniform(.0018,.009)
        add_rock(m["stone"], footing(x,y)-Z*r*.20, r, r*.77, r*.61, gravel,
                 subdiv=1, rot=Matrix.Rotation(i,3,'Z'))

    # Cluster fallen basalt on the broken rear and side walls, leaving open
    # ground in front of the door and a strip of bare dirt around the light.
    for cx, cy, size in [(-.25,.21,.045), (.26,.14,.035), (.245,.30,.048),
                         (-.132,.35,.055), (.014,.35,.041), (-.227,.056,.032)]:
        for j in range(9):
            t, r = j*2.4, .024*sqrt(j)
            n = V((cx+r*cos(t),cy+r*sin(t),.92)).normalized()
            p = tree.ray_cast(n*2,-n)[0]
            s = size*(1-.089*j)
            add_rock(m["stone"],p-n*s*.27,s,.81*s,.86*s,rng,
                     subdiv=2 if j == 0 else 1,rot=surface_frame(n)@Matrix.Rotation(t,3,'Z'))

    # Raycast each stone to the actual triangulated surface, including steep lips.
    for i in range(134):
        if i < 82:
            a = i * 2.4
            r = rng.uniform(.28,.49) if i < 42 else rng.uniform(.104,.36)
            n = V((cos(a)*r, sin(a)*r, sqrt(1-r*r)))
            if -.24 < n.x < .30 and .045 < n.y < .376:
                continue
            size = rng.uniform(.014,.052) if i < 30 else rng.uniform(.003,.014)
        else:
            c, radius, _ = CRATERS[i % len(CRATERS)]
            a = rng.random()*tau
            n = (c + surface_frame(c) @ V((cos(a),sin(a),0)) * (radius*rng.uniform(.96,1.32))).normalized()
            size = rng.uniform(.008,.033)
        pos = tree.ray_cast(n*2, -n)[0]
        add_rock(m["stone"],pos-n*size*.18,size,size*rng.uniform(.55,1.2),size*rng.uniform(.56,1.1),
                 rng,subdiv=2 if i < 10 else 1, rot=surface_frame(n)@Matrix.Rotation(i,3,'Z'))
        if 31 <= i < 41:
            add_tapered_tuft(m["wood"],pos-n*.003,n,X,.028,.002,.009,blades=6,segs=2)

    for i in range(65):
        x, y = rng.uniform(-.31,.36), rng.uniform(-.32,-.13)
        pos, f = anchor(x,y)
        r = rng.uniform(.002,.008)
        add_rock(m["stone"],pos,r,r*.68,r*.44,rng,subdiv=1,rot=f@Matrix.Rotation(i,3,'Z'))

    for key, mat in mats.items():
        if key in ("roof","trim","iron"):
            mat.use_backface_culling = False
        name = {"glass":"LanternGlass","flame":"LanternFlame","iron":"StreetlampIron",
                "wood":"ShackWood","stone":"StoneBenchAndScree","trim":"TwilightFittings","roof":"ShackRoof"}[key]
        ob = link_mesh(name,m[key],mat,smooth=key in ("trim","flame","iron"),box_uv_scale=15)
        if key == "stone":
            ob.data.shade_smooth()
            ob.data.set_sharp_from_angle(angle=.74)
        if key == "wood":
            # The wood tile runs along U. Turn grain up the front and side boards.
            for face in ob.data.polygons:
                if abs(face.normal.z) < .45:
                    for i in face.loop_indices:
                        uv = ob.data.uv_layers.active.data[i].uv
                        uv.x, uv.y = uv.y, -uv.x


def build():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    summit(build_basalt())
    export_glb("PlanetTwilight")


def preview():
    render_dual_preview(
        "PlanetTwilight",
        sphere_cam=((.035,-5.3,.91),(0,0,.142),43),
        surface_cam=((.435,-.449,1.767),(.042,.086,1.058),44),
        sun_key=((-4.6,1.56,1.9),(0,0,.1),670,(.83,.87,1.),1.7),
        sky_rim=((3.6,2.3,1.8),(0,0,.1),220,(.37,.60,1.),2.6),
        extra_lights=[((-.048,-.038,1.219),(.025,.135,.88),1.36,(1.,.545,.206),.063),
                      ((.037,.121,1.077),(.039,.195,.886),.52,(1.,.66,.35),.096),
                      ((1,-3,2),(0,0,.35),39,(.84,.86,.96),3),
                      ((.66,-.51,1.78),(.16,0,1.03),5.4,(1.,.79,.52),.48)],
        samples=28, world_color=(.002,.004,.010),
    )


if "--review" not in sys.argv:
    build()
if "--build-only" not in sys.argv:
    preview()
