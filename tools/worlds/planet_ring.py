"""328 • The merchant's counting house. One unit radius = 28 m. Blender 5.3."""
import random
import sys
from math import cos, pi, sin, sqrt, tau
from pathlib import Path

import bmesh
import bpy
import numpy as np
from mathutils import Euler, Matrix
from mathutils.bvhtree import BVHTree

sys.path.insert(0, str(Path(__file__).resolve().parent))
from common import (
    CACHE, V, X, Y, Z, add_bevel_box, add_box, add_brass_telescope, add_cyl,
    add_gear, add_lathe, add_rock, add_sphere, add_torus_arc, add_tube,
    build_uv_sphere, export_glb, fbm3, height_to_normal,
    link_mesh, make_planet_material, render_dual_preview, ridged3, save_png,
    srgb_bytes, sphere_grid, surface_frame, textured_prop_mat, value_noise3,
)

rng = random.Random(61204)

CRATERS = [
    (V((-0.58, -0.74, -0.32)).normalized(), 0.24, 0.088),
    (V((0.26, -0.70, 0.66)).normalized(), 0.19, 0.068),
    (V((-0.82, -0.44, 0.24)).normalized(), 0.21, 0.074),
    (V((0.76, -0.52, -0.36)).normalized(), 0.25, 0.085),
    (V((-0.18, -0.84, -0.50)).normalized(), 0.20, 0.070),
    (V((0.46, 0.80, 0.36)).normalized(), 0.22, 0.078),
    (V((-0.54, 0.78, -0.30)).normalized(), 0.24, 0.082),
    (V((0.88, 0.24, 0.36)).normalized(), 0.18, 0.064),
]


def relief(x, y, z):
    mass = fbm3(x, y, z, 3.4, 4, seed=401)
    ledge = ridged3(x, y, z, 6.2, 3, seed=409)
    h = .075*mass + .068*(ledge-.5)
    basins, rims = np.zeros_like(x), np.zeros_like(x)
    for c, radius, depth in CRATERS:
        dist = np.sqrt(np.maximum(0,2-2*(x*c.x+y*c.y+z*c.z)))
        r = dist/radius + .22*(ledge-.56)
        pit = np.clip(1-r*r,0,1)**1.1
        lip = np.exp(-((r-1.04)/.173)**2)
        h += depth*(.33*lip - 1.27*pit)
        basins += pit
        rims += lip
    # Merchant Crater. The hard floor under the instruments is a chord plane
    # 1.96 m below the pole. Warp the lip independently of the level floor.
    r = np.sqrt(np.maximum(0, 2 - 2*z))
    broken = fbm3(x, y, z, 16, 3, seed=459)
    rim_dist = r + .037*broken + .024*mass + .012*np.sin(23*x + 15*y)
    bowl = np.clip((.268 - rim_dist)/.091, 0, 1)
    bowl = bowl*bowl*(3 - 2*bowl)
    lip = np.exp(-((rim_dist - .27)/.045)**2)
    floor = (.930 + .0024*broken)/np.maximum(z, .85) - 1
    h = h*(1 - bowl) + floor*bowl + lip*(.058 + .042*broken + .029*(ledge-.5))
    return h, mass, ledge, basins + .48*bowl, rims + lip


def merchant_world():
    segs, rings = 96, 58
    lat, lon = np.mgrid[pi/2:-pi/2:complex(rings+1), -pi:pi:complex(segs+1)]
    h = relief(np.cos(lon)*np.cos(lat), np.sin(lon)*np.cos(lat), np.sin(lat))[0]
    radii = iter((1+h).flat)
    # Allocate more of the existing texture to the playable crater. Put the
    # change in texel density on a latitude edge, not halfway across a face.
    edge = 6*pi/rings
    _, _, lon, lat, _, _, _ = sphere_grid(2048,1024)
    theta = np.interp(pi/2-lat, [0,.91,pi], [0,edge,pi]).astype('f')
    x, y, z = np.sin(theta)*np.cos(lon), np.sin(theta)*np.sin(lon), np.cos(theta)
    lat = pi/2 - theta
    disp, mass, ledge, pit, rim = relief(x,y,z)
    strata = ridged3(x,y,z*1.44,18,3,seed=413)
    chip = fbm3(x,y,z,58,3,seed=419)
    grit = value_noise3(x*248,y*248,z*248,421)
    # Intersect two warped mineral beds. Hairline fractures branch off the main
    # lodes and die out in the rock instead of drawing a grid of equal cracks.
    warp = .061*(strata-.5) + .016*chip
    vein = fbm3(x+warp,y+warp*.5,z-warp,3.25,4,seed=431)
    branch = fbm3(x-warp,y+warp,z,7.1,3,seed=433)
    width = np.clip(.023 + .022*mass + .018*chip + .008*grit,.006,.056)
    core = np.clip((width - np.abs(vein))*85 + .5,0,1)
    twigs = np.clip((.013 - np.abs(branch))*80 + .37,0,1) * np.clip(1.52 - np.abs(vein)*6,0,1)
    gold = np.maximum(core,twigs)
    fracture = np.clip((strata-.707)*5,0,1)
    dark = np.clip(1 - np.abs(vein)*13,0,1) * (1 - gold)
    # Trace the exposed beds up the steep inner wall and add fine pit gravel.
    cap = np.clip((.38-theta)*14,0,1)
    grit += cap*.56*value_noise3(583*x,583*y,583*z,422)
    steps = np.sin(391*disp + 2.7*chip + 2*strata + .58*grit)
    shade = 77 + 51*mass + 56*(ledge-.5) + 34*chip + 19*grit + 18*rim
    shade += cap*(9 + 16*grit + 12*steps + 8*chip)
    shade *= 1 - .43*pit - .47*fracture - .41*dark
    rock = shade[...,None]*np.array([1,.932,.853],np.float32)
    ore = (.955 + .105*grit + .11*chip)[...,None]*np.array([255,198,85],np.float32)
    albedo = rock + (ore - rock)*gold[...,None]

    # Occlude the bottoms of depressions at multiple radii as well as fissures.
    horizon = np.zeros_like(disp)
    # Across a pole, continue along the opposite meridian of the same cap.
    rows, cols = disp.shape
    pad = 42
    north = np.roll(disp[:pad][::-1], cols // 2, axis=1)
    south = np.roll(disp[-pad:][::-1], cols // 2, axis=1)
    padded = np.vstack((north, disp, south))
    for step in (5, 18, 42):
        nearby = (np.roll(disp, step, axis=1) + np.roll(disp, -step, axis=1)
                  + padded[pad-step:pad-step+rows] + padded[pad+step:pad+step+rows]) * .25
        horizon += np.clip((nearby-disp)*(64/step),0,.22)
    ao = np.clip(1 - horizon - .31*pit - .29*dark - .14*fracture,.23,1)
    albedo *= (.72+.28*ao)[...,None]
    height = .096*steps*cap + 1.9*disp + .19*strata + .18*chip + .058*grit - .12*fracture - .092*dark + .084*gold
    # Integrate thin veins over a whole normal/ORM texel. A point sample loses
    # the forked tips and creates flickering highlights as the planet rotates.
    def half(field):
        return field.reshape(512,2,1024,2).mean(axis=(1,3))

    seam = half(gold)
    metal = .94*seam
    rough = (.83+.045*half(mass))*(1-seam) + .19*seam
    normal = height_to_normal(half(height), lat[::2,::2], strength=3.7)
    rock_mat = make_planet_material("RingAurum", "PlanetRing", albedo, rough, normal, metallic=metal)
    packed = CACHE / "PlanetRing_ORM.png"
    # Use 32 diffuse AO levels outside the ore, leaving the metal mask continuous.
    save_png(packed,np.dstack((np.round(half(ao)*31)/31,rough,metal))*255)
    bpy.data.images[packed.name].reload()
    body = build_uv_sphere("RingPlanetBody",rock_mat,lambda n: next(radii),segs,rings)
    for loop in body.data.uv_layers.active.data:
        v = (1-loop.uv.y)*pi
        row = v*.91/edge if v <= edge else .91+(v-edge)*(pi-.91)/(pi-edge)
        loop.uv.y = 1-row/pi
    bm = bmesh.new()
    bm.from_mesh(body.data)
    bmesh.ops.remove_doubles(bm,verts=list(bm.verts),dist=1e-5)
    bm.to_mesh(body.data)
    tree = BVHTree.FromBMesh(bm)
    bm.free()
    return tree


def printed_material(name, pixels, glow=None):
    """Separate mineral glints from ink depressions without adding geometry."""
    dust = glow is not None
    if dust:
        relief = pixels[..., 3] / 255.
        gloss = .84 - .38*relief
        strength = max(glow)
        emission = srgb_bytes((.94 + .06*relief)[...,None]*np.asarray(glow)/strength)
    else:
        relief = np.clip(pixels[..., 0] / 235., 0., 1.)
        gloss = .71 + .13*relief
        strength, emission = 0., None
    # Wrap around the dust belt in azimuth. The ledger's margins are already worn.
    scale = 3 if dust else 9
    dx = np.roll(relief, -1, 1)-np.roll(relief, 1, 1)
    dy = np.roll(relief, -1, 0)-np.roll(relief, 1, 0)
    normal = np.dstack((128-np.rint(scale*dx), 128+np.rint(scale*dy), np.full_like(dx, 255)))
    return make_planet_material(name, name, pixels, gloss, normal, albedo_jpg=False,
        emissive=emission, emissive_strength=1.42*strength, emissive_jpg=False,
        alpha_mode="BLEND" if dust else "OPAQUE", double_sided=True)


def stardust():
    # Seamless azimuth tile, repeated around three different circumferences.
    # A few broad swirls carry thin filaments and bright individual grains.
    h,w = 144,1024
    y,x = np.mgrid[:h,:w].astype(np.float32)
    v = 1-(y+.5)/h
    angle = tau*(x+.5)/w
    ripple = fbm3(np.cos(angle),np.sin(angle),v*1.7,3.6,4,seed=457)
    t = v + .045*ripple
    band = sum(a*np.exp(-((t-r)/b)**2) for a,r,b in [
        (.28,.187,.054),(.71,.298,.013),(.52,.427,.081),(.91,.557,.034),
        (.64,.618,.014),(.26,.711,.103),(.33,.844,.018)])
    fade = np.clip((np.minimum(v,1-v)-.021)*9,0,1)
    noise = np.random.default_rng(61244).random((h,w))
    fleck = np.clip((noise-.90)*10,0,1)**3
    shimmer = .35 + .42*ripple + .24*np.cos(t*172)
    # Keep gaps between filaments even when the three bands overlap edge-on.
    density = fade*(band*(.014 + .042*shimmer + .34*noise**23) + fleck**2*(.28+.64*band))
    alpha = np.clip(np.rint(density*64)*4,0,255)
    light = np.clip(np.floor((band+fleck)*4),0,5)
    return printed_material("RingDust",np.dstack((232+light*4,164+light*13,79+light*22,alpha)),
                            glow=(1.36,.835,.301))


def ledger():
    # Pen paths in a 4 x 7 cell. Vary slant, spacing and ink pressure by hand.
    digits = ["1041423617060110", "021020271737", "011030414223063747",
              "0110304123234346260716", "300445321337", "401003233445362707",
              "4030110506273645341304", "00402217", "13304133041737463313021030",
              "3424130201103041423617"]
    # Compact cursive pen strokes for the star names. Spaces lift the nib.
    letters = {
        "L": "03112021150607173746", "O": "102041453717050210", "V": "00172740",
        "A": "072047 1434", "S": "41100213233445371706",
        "a": "46130406172743363746", "e": "061533231307273746",
        "g": "4613030617274336372909", "i": "0613172746 1112",
        "o": "0613233436271706143646", "n": "0613172333363746",
        "r": "061317233344", "s": "062334251627170646", "y": "031727431809",
        "l": "06213117072746",
    }
    names = ("Lyra","Orion","Vega","Aries","Sol","Leo")
    h,w = 384,256
    y,x = np.mgrid[:h,:w]
    r = random.Random(328)
    ink = np.zeros((h,w),np.float32)

    def line(a,b,pressure):
        x0,y0 = a
        x1,y1 = b
        steps = max(2,int(2*max(abs(x1-x0),abs(y1-y0))))
        for t in np.linspace(0.,1.,steps):
            px = x0+(x1-x0)*t
            py = y0+(y1-y0)*t
            i,j = int(px),int(py)
            blot = pressure*np.exp(-((x[j-1:j+3,i-1:i+3]-px)**2+(y[j-1:j+3,i-1:i+3]-py)**2)*1.57)
            patch = ink[j-1:j+3,i-1:i+3]
            np.maximum(patch,blot,out=patch)

    for i in (18,23,62,161,206,235):
        line((i,28),(i,354),.46)
    for j in (28,32,49,331,352,355):
        line((18,j),(235,j),.67)
    for row in range(17):
        baseline = 44+row*18+r.random()*2
        line((18,baseline+3),(235,baseline+3),.28)
        for left,count in ((28,3),(170,4),(211,2)):
            for k in range(count):
                path = digits[r.randrange(10)]
                points = [(left+k*8+int(i)*1.27+(7-int(j))*.32+r.uniform(-.48,.48),
                           baseline-(7-int(j))*1.32+r.uniform(-.6,.6)) for i,j in zip(path[::2],path[1::2])]
                for a,b in zip(points,points[1:]):
                    line(a,b,r.uniform(.76,1))
        name = r.choice(names)
        for k,letter in enumerate(name):
            for path in letters[letter].split():
                points = [(67+k*16+int(i)*3.65+(7-int(j))*.61+r.uniform(-.55,.55),
                           baseline-(7-int(j))*1.57+r.uniform(-.54,.54)) for i,j in zip(path[::2],path[1::2])]
                for a,b in zip(points,points[1:]):
                    line(a,b,r.uniform(.75,1))
    wear = np.exp(-np.minimum.reduce((x,w-x,y,h-y))/13.)
    fibers = np.random.default_rng(61204).choice([0,0,0,0,0,0,0,0,-5,3],(h,w))
    value = (1-.78*ink-.28*wear+fibers/255)
    return printed_material("RingLedger",value[...,None]*[235,205,155])


def materials():
    def finish(name, c1, c2, rough, metal, grain, size, seed):
        key = "Ring" + name
        return textured_prop_mat(key,key,c1,c2,rough,metal,grain,size,seed)

    return {
        "gold": finish("Ore", (.865,.65,.305), (1.,.93,.516), .30,.86,"gold_ore",144,437),
        "brass": finish("Brass", (.98,.817,.554), (.38,.25,.148), .296,.82,"metal",144,441),
        "wood": finish("Walnut", (.61,.435,.325), (.186,.099,.041), .77,0,"wood",160,439),
        "iron": finish("Gunmetal", (.24,.21,.19), (.36,.31,.27), .41,.77,"metal",128,449),
        "debris": finish("Schist", (.43,.38,.32), (.19,.15,.12), .83,.13,"stone",112,443),
        "paper": ledger(),
        "dust": stardust(),
    }


def sheet(bm, center, axes, w, h, curl=.15, ground=None):
    uv = bm.loops.layers.uv.verify()
    prev = None
    rows = 8 if ground else 1
    for i in range(6):
        u = i/5
        row = []
        for j in range(rows+1):
            v = j/rows
            lift = curl*w*((u-.48)**2*2.1 + v*.17 + .37*sin(tau*u+v))
            pos = center + axes @ V(((u-.5)*w,(v-.5)*h,lift))
            if ground:
                n = pos.normalized()
                pos = ground.ray_cast(n*2,-n)[0] + n*(.00042+lift)
            row.append(bm.verts.new(pos))
            if prev and j:
                face = bm.faces.new([prev[j-1],row[j-1],row[j],prev[j]])
                coords = [(u-.2,v-1/rows),(u,v-1/rows),(u,v),(u-.2,v)]
                for loop, st in zip(face.loops,coords):
                    loop[uv].uv = st
        prev = row


def orbit(m):
    # The model stays equatorial. The only axial inclination belongs to the
    # planet node in SolarSystemScene. Wisps sit just above/below the midplane.
    dust = m["dust"]
    uv = dust.loops.layers.uv.new("UVMap")
    for rin,rout,z,repeats,phase in [(1.16,2.29,0,4,0),(1.24,1.79,.031,5,.31),(1.74,2.35,-.031,7,.71)]:
        prev = None
        for i in range(113):
            angle = i*tau/112
            u = i*repeats/112+phase
            row = [dust.verts.new((r*cos(angle),r*sin(angle),z)) for r in (rin,rout)]
            if prev:
                face = dust.faces.new([prev[0],prev[1],row[1],row[0]])
                for loop,st in zip(face.loops,[(u-repeats/112,0),(u-repeats/112,1),(u,1),(u,0)]):
                    loop[uv].uv = st
            prev = row

    def polar(a,r,z):
        return V((r*cos(a),r*sin(a),z))

    # Stagger the large silhouettes and distribute smaller fragments in wakes.
    for i in range(9):
        a = (i+.23)*tau/9 + rng.uniform(-.1,.1)
        p = polar(a,rng.uniform(1.51,2.21),rng.choice((-1,1))*rng.uniform(.087,.195))
        axis = Euler((rng.uniform(-1.16,1.16),rng.uniform(-.93,.93),rng.uniform(0,tau))).to_matrix()@Z
        r = rng.uniform(.047,.085)
        if i in (0,4,5,6,7,8):
            # Keep a few dials readable over the near and far edges of the dust.
            a,radius,z,r,tilt = {
                0:(.16,2.06,.135,.071,.61), 4:(2.98,1.84,-.12,.061,-.87),
                5:(3.68,2.025,-.107,.083,.755), 6:(4.36,1.73,.112,.065,.90),
                7:(5.16,2.04,-.11,.085,.85), 8:(5.62,1.8,.115,.058,1.06)
            }[i]
            p = polar(a,radius,z)
            axis = Euler((tilt,.31*sin(a*5),a*.25-1)).to_matrix()@Z
        add_gear(m["brass"],p,axis,r*.736,r,r*.132,teeth=16+2*(i%3),spokes=4+i%2)
    for i in range(23):
        a = (i+.53)*tau/23+rng.uniform(-.08,.08)
        pos = polar(a,rng.uniform(1.32,2.26),rng.uniform(-.18,.18))
        rot = Euler((rng.uniform(-1,1),rng.uniform(-.77,.77),rng.uniform(0,tau))).to_matrix()
        w = rng.uniform(.044,.083)
        sheet(m["paper"],pos,rot,w,w*1.43,.28)
    for i in range(134):
        a = i*tau/134 + rng.uniform(-.041,.041)
        r = rng.uniform(1.26,2.28)
        pos = polar(a,r,rng.uniform(-.16,.16))
        size = .011 + .051*rng.random()**2.1
        target = m["gold"] if i%3 else m["debris"]
        add_rock(target,pos,size,size*rng.uniform(.55,1.27),size*rng.uniform(.57,1.23),rng,subdiv=1)


def ore_sparks(bm):
    """Faceted grit with parallax above the translucent bands, including edge-on."""
    sparks = random.Random(61328)
    for i in range(173):
        a = sparks.uniform(0,tau)
        r = sparks.uniform(1.29,2.265)
        z = sparks.gauss(0,.077)
        center = V((r*cos(a),r*sin(a),z))
        axes = Euler((a,z*71,r*33)).to_matrix()
        size = sparks.uniform(.003,.014)
        points = [bm.verts.new(center+axes@V(v)*size) for v in
                  [(-1,-.74,-.5),(1,-.36,-.5),(0,1,-.5),(.13,.2,1.36)]]
        for indices in ((0,2,1),(0,1,3),(1,2,3),(2,0,3)):
            bm.faces.new([points[j] for j in indices])


def balance(m, base, axes):
    brass = m["brass"]
    up = axes@Z

    def p(x,y,z):
        return base+axes@V((x,y,z))

    add_lathe(brass,base,up,[
        (.092,-.009),(.092,.011),(.089,.016),(.078,.016),(.077,.023),
        (.054,.032),(.042,.036),(.026,.052),(.024,.062),(.031,.065),
        (.031,.071),(.022,.076),(.027,.086),(.024,.103),(.014,.122),
        (.018,.128),(.018,.133),(.013,.136),(.012,.333),(.018,.336),
        (.019,.341),(.015,.347),(.014,.366),(.021,.369),(.021,.38),(0,.38)],16)
    for r,z in ((.086,.016),(.027,.069),(.016,.13),(.018,.34)):
        add_lathe(m["iron"],base,up,[(r,z-.001),(r+.001,z+.001),(r,z+.002)],16)
    # Radial knurling on the pedestal's shoulder catches grazing highlights.
    for i in range(24):
        d = axes@V((cos(i*tau/24),sin(i*tau/24),0))
        add_cyl(brass,base+d*.076+up*.023,base+d*.054+up*.032,.0021,.0014,4,cap=False)
    # Slightly bowed beam. All suspension points are derived from its tips,
    # so the load in the left pan tips the scale without skewing the wires.
    for side in (-1,1):
        knots = []
        for i in range(13):
            t = i/12
            h = .383 + side*.022*t - .008*sin(t*tau) + .004*sin(t*3*pi)
            knots.append((p(side*.196*t,0,h), .012-.005*t+.005*t**9))
        add_tube(brass,knots,8,cap_ends=True)
        tip = knots[-1][0]
        add_torus_arc(brass,tip-up*.011,axes@Y,.0095,.0024,segs=10,sides=4)
        pan = tip-up*.213
        add_lathe(brass,pan,up,[(0,-.029),(.032,-.027),(.057,-.021),(.071,-.01),(.075,0),
                  (.073,.003),(.070,.002),(.066,-.008),(.052,-.016),(.03,-.021),(0,-.022)],20)
        for k in range(3):
            a = tau*k/3+.44
            attach = pan + axes@V((.072*cos(a),.072*sin(a),0))
            add_cyl(brass,attach,tip-up*.019,.00175,segs=5)
            add_sphere(brass,attach,.0036,subdiv=1)
        if side < 0:
            for j in range(8):
                a = j*2.4
                r = .036 * sqrt(j/7)
                pos = pan+axes@V((r*cos(a),r*sin(a),.015-.0027*j))
                add_rock(m["gold"],pos,.018,.016,.014,rng,subdiv=1)
    for s in (-1,1):
        add_tube(brass,[(p(s*x,0,z),r) for x,z,r in [
            (.012,.38,.007),(.012,.402,.004),(.021,.438,.004),(.01,.443,.004),(0,.445,.004)]],6)
    add_cyl(brass,p(0,-.014,.383),p(0,-.014,.455),.004,.001,8)
    add_bevel_box(brass,p(0,-.013,.383),(.03,.012,.044),axes,.15)
    add_cyl(m["iron"],p(0,-.025,.383),p(0,.019,.383),.007,segs=10)


def refractor(m, base, axes):
    brass = m["brass"]
    scale = .41
    elev = .708
    add_brass_telescope(brass,m["wood"],base,axes,scale,elev)
    forward = axes @ V((cos(elev),0,sin(elev)))
    up = axes @ V((-sin(elev),0,cos(elev)))
    pivot = base + (axes@Z)*(.68*scale)
    for t,r in [(-.34,.03),(-.211,.043),(.16,.055),(.45,.066),(.52,.069)]:
        p = pivot + forward*(t*scale)
        add_cyl(brass,p-forward*.004,p+forward*.004,r*scale,segs=14)
    for t in (-.12,.085):
        p = pivot + forward*(t*scale)
        add_cyl(brass,p,p+up*(.087*scale),.0035,segs=6)
    lens = pivot + forward*(.52*scale+.0043)
    add_cyl(m["iron"],lens,lens+forward*.0015,.022,segs=18)
    for i in range(3):
        a = tau*i/3+.3
        foot = base+axes@V((cos(a)*.28*scale,sin(a)*.28*scale,-.02*scale))
        hub = base+(axes@Z)*(.58*scale)
        for t in (.03,.30,.92):
            add_cyl(brass,foot.lerp(hub,t),foot.lerp(hub,t+.044),.0083,segs=7)
        add_cyl(brass,foot.lerp(hub,.325),hub-(axes@Z)*.095,.0018,segs=5)


def counter(m, base, axes):
    wood,brass,iron = m["wood"],m["brass"],m["iron"]

    def p(x,y,z):
        return base + axes @ V((x,y,z))

    # Walnut plinth, brass top plate and the open escapement between them.
    for z in (.015,.094):
        add_bevel_box(wood,p(0,0,z),(.174,.10,.017),axes,.16)
        add_box(brass,p(0,0,z+.01),(.17,.096,.004),axes)
    for x in (-.071,.071):
        for y in (-.039,.039):
            add_cyl(brass,p(x,y,-.005),p(x,y,.099),.0055,segs=8)
    add_box(iron,p(0,0,.058),(.139,.066,.063),axes)
    for x,z,r,teeth in [(.03,.056,.029,16),(-.03,.141,.036,18),(.026,.132,.020,10)]:
        y = -.039 if z < .09 else -.007
        add_gear(brass,p(x,y,z),axes@Y,r*.69,r,.006,teeth=teeth,spokes=4)
        add_cyl(iron,p(x,y-.009,z),p(x,.031,z),.004,segs=7)
        if z > .09:
            add_cyl(brass,p(x,.022,.102),p(x,.022,z+.005),.004,segs=7)
    dial = p(-.032,-.051,.057)
    add_cyl(brass,dial,dial+(axes@Y)*.018,.031,segs=18)
    add_cyl(iron,dial-(axes@Y)*.001,dial,.026,segs=18)
    for k in range(11):
        a = -pi*.63 + k*.126*pi
        d = axes@V((sin(a),0,cos(a)))
        add_cyl(brass,dial+d*.018-(axes@Y)*.002,dial+d*.024-(axes@Y)*.002,.001,segs=4)
    add_cyl(brass,dial-(axes@Y)*.004,p(-.019,-.055,.071),.0025,.0008,6)
    add_cyl(brass,p(.032,.014,.125),p(.095,.014,.125),.005,segs=8)
    add_cyl(brass,p(.094,.014,.125),p(.094,-.011,.149),.003,segs=7)
    add_cyl(wood,p(.094,-.011,.149),p(.12,-.011,.149),.005,.007,8)
    add_cyl(brass,p(.031,.014,.101),p(.031,.014,.131),.008,segs=8)


def cargo(m, base, axes):
    # Matching bottom heights keep the offset upper chest on both lower lids.
    for x,y,z,size,yaw in [(-.072,0,0,.108,0),(.070,.012,0,.108,.078),(-.012,.002,.107,.104,.145)]:
        cp = base+axes@V((x,y,z))
        frame = axes@Matrix.Rotation(yaw,3,'Z')
        # Separate walnut boards and thin iron straps. Leave the faces exposed.
        for j in range(4):
            add_box(m["wood"],cp+frame@Z*((j+.5)*size/4),(size*1.25,size,.241*size),frame)
        for side in (-1,1):
            add_box(m["iron"],cp+frame@X*(side*size*.492)+frame@Z*(size*.5),
                    (.009,size+.004,size+.004),frame)
        for level in (0.074,.928):
            add_box(m["wood"],cp+frame@V((0,-size*.508,level*size)),(size*1.254,.008,.012),frame)
        for side in (-1,1):
            add_cyl(m["brass"],cp+frame@V((side*.163*size,-.495*size,.6*size)),
                    cp+frame@V((side*.163*size,-.57*size,.6*size)),.0038,segs=6)
        add_tube(m["brass"],[(cp+frame@V((a*size,-.576*size,b*size)),.0021)
                 for a,b in [(-.16,.59),(-.13,.49),(0,.46),(.13,.49),(.16,.59)]],5)


def assay(m, base, axes):
    # A split ore specimen surrounded by small flakes on the basin floor.
    chips = random.Random(328)
    for i in range(46):
        angle = i*2.4
        radius = .006*sqrt(i)
        size = .002 + .014*(1 - i/46)**3
        pos = base + axes @ V((radius*cos(angle),radius*.69*sin(angle),-size*.18))
        add_rock(m["gold" if i%6 else "debris"], pos, size, size*.75, size*.87, chips,
                 subdiv=1, rot=axes @ Matrix.Rotation(angle,3,'Z'))
    for i in range(7):
        a = 2.4*i
        pos = base + axes @ V((.007*cos(a),.007*sin(a),.018-.0015*i))
        add_rock(m["gold"], pos, .010, .008, .022, chips, subdiv=1,
                 rot=axes @ Euler((.37*sin(a),.43*cos(a),a)).to_matrix())


def trading_post(m, tree):
    def floor(x, y):
        return tree.ray_cast(V((x, y, 1.5)), -Z)[0]

    def place(builder, x, y, yaw, height):
        # Fit complete assemblies, including the finder, pan chains and cargo
        # hardware, before merging the orbital debris into the material batches.
        # Bevel operations can reuse slots in an existing BMesh. Build in
        # isolation so a later assembly cannot move vertices of an earlier one.
        parts = {key: bmesh.new() for key in m}
        builder(parts, V((0, 0, 0)), Matrix.Identity(3))
        verts = [v for bm in parts.values() for v in bm.verts]
        scale = height / max(v.co.z for v in verts)
        frame = Matrix.Rotation(yaw, 3, 'Z') @ Matrix.Scale(scale, 3)
        base = floor(x, y)
        for v in verts:
            v.co = base + frame @ v.co
        top = max(v.co.z for v in verts)
        print(f"[POST] {builder.__name__} height={top-base.z:.6f}R top={top:.6f}R")
        assert abs(top - base.z - height) < 1e-5 and top < 1.045
        for key, bm in parts.items():
            if bm.verts:
                mesh = bpy.data.meshes.new("Assembly")
                bm.to_mesh(mesh)
                m[key].from_mesh(mesh)
                bpy.data.meshes.remove(mesh)
            bm.free()

    depth = 1 - floor(0, 0).z
    print(f"[POST] basin depth={depth:.6f}R")
    assert abs(depth - .070) < .003
    place(balance, -.058, .029, .105, .110)
    place(refractor, .081, -.018, -.39, .090)
    place(counter, -.073, -.058, .12, .053)
    place(cargo, .047, .066, -.235, .065)
    place(assay, -.008, -.013, 0, .040)
    # Scattered ledger leaves follow the triangulated bowl. The back corner
    # curls up a few millimetres, while the lower edge rests on the ground.
    for x,y,a in [(.001,-.061,-.34),(.035,-.082,.22),(.085,-.083,-.75),(-.115,-.028,.7)]:
        sheet(m["paper"], floor(x,y), Matrix.Rotation(a,3,'Z'), .028, .040, .023, ground=tree)

    chips = random.Random(335)
    for i in range(36):
        a, r = i*2.4, chips.uniform(.128,.189)
        x, y = r*cos(a), r*sin(a)
        s = chips.uniform(.002,.012)
        add_rock(m["debris" if i%5 else "gold"], floor(x,y)-Z*.24*s, s, .68*s, .71*s,
                 chips, subdiv=1, rot=Matrix.Rotation(a,3,'Z'))

    # Broken schist ridges screen the market at grazing angles. Exposed ore is
    # confined to small seams on the rim and a few outcrops below the equator.
    for x,y,z,r in [(-.235,-.106,.96,.048),(-.086,-.242,.96,.053),
                    (.101,-.236,.96,.044),(.244,.048,.96,.060),
                    (-.145,.201,.96,.051),(.048,.248,.96,.035),
                    (-.78,-.61,.12,.067),(.71,-.68,.06,.055),
                    (.25,.96,-.1,.062),(-.51,.47,-.66,.058)]:
        c = V((x,y,z)).normalized()
        for i in range(9):
            a = i*2.4
            n = (c+surface_frame(c)@V((cos(a),sin(a),0))*(r*.61*sqrt(i))).normalized()
            size = r*(1-i*.088)*rng.uniform(.74,1.22)
            pos = tree.ray_cast(n*2,-n)[0]-n*size*.21
            ore = i in (3,6) if z > .95 else i%4 != 3
            add_rock(m["gold" if ore else "debris"],pos,size,size*.84,size*.85,
                     rng,subdiv=2 if i == 0 else 1,rot=surface_frame(n)@Matrix.Rotation(i,3,'Z'))


def build():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    tree = merchant_world()
    mats = materials()
    meshes = {key:bmesh.new() for key in mats}
    # Keep the ring layout independent of the number of rocks in the crater.
    trading_post(meshes,tree)
    rng.seed(61204)
    orbit(meshes)
    ore_sparks(meshes['gold'])
    for key,mat in mats.items():
        ob = link_mesh("Ring"+key.title(),meshes[key],mat,smooth=key!="wood",
                       box_uv_scale=24 if key in ("wood","brass") else 10)
        if key in ("gold","debris","iron","brass"):
            ob.data.set_sharp_from_angle(angle=.93 if key in ("gold","debris") else .69)
    export_glb("PlanetRing")


def preview():
    render_dual_preview(
        "PlanetRing",
        sphere_cam=((-.35,-6.01,1.54),(0,0,.01),43.5),
        surface_cam=((.022,-.352,1.188),(.002,.000,.963),39.5),
        sun_key=((-4.3,.58,3.22),(0,0,.12),895,(1.,.825,.60),1.26),
        sky_rim=((4.5,2.0,2.24),(0,0,0),355,(.64,.76,1.),2.22),
        extra_lights=[((1.5,-3.46,2.34),(0,0,.6),94,(1.,.868,.682),1.65),
                      ((-.16,-.125,1.24),(0,0,.93),1.55,(1.,.82,.57),.18)],
        samples=24, world_color=(.002,.004,.009),
    )


if "--review" not in sys.argv:
    build()
if "--build-only" not in sys.argv:
    preview()
