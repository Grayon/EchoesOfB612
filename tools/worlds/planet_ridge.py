"""Ridge 330. Snow, blue ice and a shuttered copper observatory, R=1 (48 m).
Blender 5.3.1 --python tools/worlds/planet_ridge.py [-- --review | --build-only]
"""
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
    V, X, Y, Z, add_bevel_box, add_box, add_cyl, add_lathe, add_rock, add_sphere,
    add_tube, add_torus_arc, add_wooden_crate, export_glb, fbm3, height_to_normal, link_mesh,
    make_planet_material, render_dual_preview, ridged3, sphere_grid, surface_frame,
    textured_prop_mat, value_noise3,
)

rng = random.Random(61206)
rand = rng.uniform


def north(x, y):
    return V((x, y, sqrt(1-x*x-y*y)))


OBS = north(.127, .091)
DIAL = north(-.145, -.153)
WEST = north(-.420, -.088)
EAST = north(.375, -.237)
DESK = north(.048, -.344)
SPAN = north(-.537, -.25)
BRIDGE_FRAME = surface_frame(SPAN,Y) @ Matrix.Rotation(-.21,3,'Z')
DIAL_DIAMETER, DOME_HEIGHT, TOWER_HEIGHT = .135, .140, .095
BRIDGE_LENGTH, TABLE_WIDTH = .085, .045
DIAL_LEVEL, OBS_LEVEL = .947, .954
WEST_LEVEL, EAST_LEVEL, DESK_LEVEL, SPAN_LEVEL = .949, .944, .958, .975
# The level floors blend into the saddle beyond each footprint. The bridge
# has its own cross section, shared by the mesh and all baked channels.
PLOTS = (
    (OBS, OBS_LEVEL, .118, .093),
    (DIAL, DIAL_LEVEL, .087, .092),
    (WEST, WEST_LEVEL, .042, .085),
    (EAST, EAST_LEVEL, .042, .075),
    (DESK, DESK_LEVEL, .049, .067),
)


def sat(t):
    return np.clip(t, 0, 1)


def smooth(t):
    t = sat(t)
    return t*t*(3-2*t)


def mix(a,b,t):
    return a + (b-a)*t[...,None]


def distance(x,y,z,n):
    return np.sqrt(np.maximum(0, 2 - 2*(x*n.x + y*n.y + z*n.z)))


def ice_field(x,y,z):
    """A broken thrust front with a conjugate fault, and two narrow summit fissures."""
    mass = fbm3(x,y,z, 3.5, 4, seed=601)
    fold = ridged3(x,y,z, 5.4, 4, seed=607)
    warp = fbm3(x,y,z, 6.4, 3, seed=615)
    height = .103*mass + .142*(fold-.44) + .023*warp
    # Broken rock spurs guard either side of the pass from the dial to the
    # observatory. A lower snow chute between them leads up to the stairs.
    across = .66*x - .75*y
    along = .75*x + .66*y
    saddle = smooth((.53-np.abs(along))/.24)*smooth((z-.66)*5)
    flanks = sat(1-np.abs(np.abs(across+.086*warp)-.208)/.141)
    # The southern shoulder shelters the instruments while the lower end
    # of the trough stays open toward the western glacier crossing.
    shoulder = smooth((across-.064)/.098)*smooth((.35-np.abs(along+.11))/.19)
    height += saddle*flanks**1.4*(.057+.107*fold+.029*np.sin(34*along)+.063*shoulder)
    pass_floor = smooth((.108-np.abs(across+.012*warp))/.084)*saddle
    height += (-.044 + .018*along + .012*warp - height)*pass_floor

    # Narrow floors, ice lips at the shoulders. Vary widths independently of the warp.
    primary = (z - .356 + .435*x + .165*warp + .053*np.sin(12*x + 3*y))
    cross = x + .112 - z*.24 - .15*warp + .038*np.sin(11*z)
    spur = x + .499 - (y+.081)*.22 + .057*warp
    east = x - .385 + y*.39 + .10*warp

    def cut(d, width):
        return smooth((1.02 - np.abs(d)/width)*1.35)

    front = smooth((.11-y)*3.5)
    canyon = cut(primary, .103 + .036*mass)*front
    fork = cut(cross, .083)*smooth((.78-z)*3.1)*front
    west_cut = cut(spur, .061)*smooth((z-.28)*3)*smooth((.18-y)*5)
    east_cut = cut(east, .05)*smooth((z-.25)*4)*smooth((-.015-y)*7)
    depth = np.maximum.reduce((canyon, fork*.87, west_cut*.84, east_cut*.72))
    for center, level, bed, width in PLOTS:
        d = distance(x,y,z,center)
        blend = smooth((bed + width - d)/width)
        plane = level / np.maximum(.6, 1-.5*d*d)
        height += (plane - 1 - height)*blend
        depth *= smooth((d-bed)/.05)

    # Pinch the existing western fault under the span. The timber sleepers
    # bear on two level rock banks, separated by a deep, open slot.
    d = distance(x,y,z,SPAN)
    abutments = smooth((.124-d)/.063)
    sx = BRIDGE_FRAME @ X
    bank_x = (x*sx.x+y*sx.y+z*sx.z)*SPAN_LEVEL
    height += (SPAN_LEVEL/np.maximum(.6,1-.5*d*d) - 1 - height)*abutments
    slot = cut(bank_x, BRIDGE_LENGTH*.285)
    depth += (slot-depth)*abutments
    height += .022*(4*depth*(1-depth))**2 - .197*depth
    return height, depth, mass, fold


def half(a):
    return (a[::2,::2]+a[1::2,::2]+a[::2,1::2]+a[1::2,1::2])*.25


def glacier():
    # Give the northern pass more texels without enlarging the mobile maps.
    _,v,lon,_,_,_,_ = sphere_grid(2048,1024)
    lat = (.5-v*(.5+.5*v))*pi
    x, y, z = np.cos(lat)*np.cos(lon), np.cos(lat)*np.sin(lon), np.sin(lat)
    height, depth, mass, fold = ice_field(x,y,z)
    grit = value_noise3(235*x,235*y,235*z,641)
    snow = fbm3(x,y,z, 32, 3, seed=617)
    strata = np.sin(158*(.8*z + .5*x + .23*y + .06*mass) + 8*snow)
    brittle = ridged3(x,y,z, 19, 3, seed=619)
    veins = sat((brittle-.67)*5.5)
    dv,du = np.gradient(height)
    slope = np.hypot(dv/(.5+v), du/np.maximum(.14,np.cos(lat)))*326
    cliff = smooth((slope + .42*snow + .15*grit + .12*strata - .59)*1.48)
    shelf = smooth((.38*fold - .73*mass + .32*value_noise3(x*6,y*6,z*6,626) + .18*snow - .055)*5)
    rock = sat((cliff + .49*sat(.56 - 1.2*mass - .6*fold))*(.07+1.03*shelf))*(1-smooth(depth*6))
    ice = sat(depth*2.88 + .176*cliff + .065*veins)
    frost = mix(np.array([168,196,218],'f'),np.array([250,252,255],'f'),
                sat(.76 + .29*mass + .29*snow + .042*grit - .23*cliff))
    slate = mix(np.array([24,33,44],'f'),np.array([116,115,114],'f'),
                sat(.34 + .31*strata + .41*snow + .20*grit))
    alb = mix(frost, slate, rock)
    blue = mix(np.array([157,216,233],'f'),np.array([5,26,43],'f'),
               sat(depth*1.18 + .16*strata + .21*snow - .39*veins))
    alb = mix(alb, blue, ice)
    # Wind-scoured snow on the ledges. Slate chips, packed drifts and broken
    # seams interrupt the long cliff faces without a separate decal material.
    north_cap = smooth((z-.78)*6)
    chips = sat(.42 + .85*grit + .52*snow + .16*strata)
    scree = north_cap*(1-ice)*(.54*cliff + .26*sat(.67-snow))
    alb = mix(alb, slate, scree*chips)
    alb *= (1 + north_cap*(.21*grit+.084*strata*cliff+.12*snow))[...,None]

    # Horizon occlusion from neighbouring ridges at three spatial scales.
    vault = np.zeros_like(height)
    for step in (5, 16, 38):
        around = (np.roll(height,step,1) + np.roll(height,-step,1) +
                  height[np.clip(np.arange(1024)+step,0,1023)] +
                  height[np.clip(np.arange(1024)-step,0,1023)])*.25
        vault = np.maximum(vault, (around-height)/(step*.0031))
    contact = sum(np.exp(-((distance(x,y,z,n)-r)/.012)**2)
                  for n,r in ((DIAL,DIAL_DIAMETER*.52),(OBS,.074),(DESK,.021)))
    ao = np.clip(.98 - .42*sat(vault) - .22*depth - .17*rock - .47*contact, .22, 1)
    rough = np.clip(.87 + .05*snow - .14*rock - .68*ice, .13, .95)
    relief = 3.8*height + .15*snow + (.096 + .21*cliff)*brittle + .067*strata*cliff - .091*veins
    relief += north_cap*(.14*grit + .12*chips*cliff)
    normal = height_to_normal(half(relief),half(lat),1.93)
    # Keep the mobile ORM's plateaus compressible. All vector and scalar maps stay PNG.
    ao,rough = [(np.round(half(v)*14)/14).repeat(2,0).repeat(2,1) for v in (ao,rough)]
    normal = np.round((normal-127.5)/7)*7 + 127.5
    core = smooth((depth-.27)*2)*sat(.57+.44*snow+.22*strata+.32*veins)
    emission = core[...,None]*np.array([47,197,243], 'f')
    return make_planet_material('RidgeSnow', 'PlanetRidge', alb, rough, normal, ao=ao,
                                emissive=emission, emissive_strength=1.08)


def build_terrain(mat, segments=124, rings=66):
    # Share the seam vertices and pole normals before sampling the relief.
    j,i = np.mgrid[0:rings+1,0:segments].astype('f')
    lon,lat = (i/segments-.5)*tau, (.5-j/rings)*pi
    xyz = np.stack((np.cos(lat)*np.cos(lon), np.cos(lat)*np.sin(lon), np.sin(lat)))
    pts = xyz.transpose(1,2,0)
    bm = bmesh.new()
    uv = bm.loops.layers.uv.new('UVMap')
    grid = [[bm.verts.new(Z)]*segments]
    grid.extend([bm.verts.new(pt) for pt in row] for row in pts[1:-1])
    grid.append([bm.verts.new(-Z)]*segments)
    # Invert the latitude warp from glacier() at each ring.
    rows = [1.5 - sqrt(.25+2*j/rings) for j in range(rings+1)]
    for j in range(rings):
        for i in range(segments):
            a,b = (i/segments,rows[j]), ((i+1)/segments,rows[j])
            c,d = ((i+1)/segments,rows[j+1]), (i/segments,rows[j+1])
            m = (i+1)%segments
            corners = [(grid[j][i],a),(grid[j+1][i],d),(grid[j+1][m],c),(grid[j][m],b)]
            if j == 0:
                corners.pop()
            elif j == rings-1:
                corners.pop(2)
            f = bm.faces.new([v for v,_ in corners])
            for loop,(_,coord) in zip(f.loops,corners):
                loop[uv].uv = coord
    # Resolve the narrow pads and both lips of the fault with local cuts.
    # Shared boundary edges keep the transitions watertight.
    for sites in ([(n,bed+.036) for n,_,bed,_ in PLOTS] + [(SPAN,.11)],
                  [(SPAN,.077), (WEST,.052), (EAST,.052), (DESK,.051)],
                  [(SPAN,.063)]):
        edges = [e for e in bm.edges if any(((e.verts[0].co+e.verts[1].co)*.5-n).length < reach
                                            for n,reach in sites)]
        bmesh.ops.subdivide_edges(bm, edges=edges, cuts=1, use_grid_fill=True)
    normals = np.array([tuple(v.co.normalized()) for v in bm.verts],'f')
    radii = 1 + ice_field(*normals.T)[0]
    for vert, p in zip(bm.verts, normals*radii[:,None]):
        vert.co = p
    bm.normal_update()
    for e in bm.edges:
        if e.calc_face_angle(0)>.90:
            e.smooth = False
    terrain = link_mesh('RidgeBody',bm,mat)
    return BVHTree.FromObject(terrain, bpy.context.evaluated_depsgraph_get())


def instrument_atlas():
    """Dial occupies the lower square. A padded strip contains linen, chart and lens."""
    yy,xx = np.mgrid[0:512,0:512].astype('f')
    x,y = (xx-255.5)/243, (302-yy)/199
    r = np.hypot(x,y)
    angle = np.arctan2(x,y)
    field = fbm3(x,y,r, 6, 4, seed=692)
    grit = value_noise3(140*x,140*y,r*25,694)
    # Incised minute divisions, azimuth circles, compass rose and eccentric orbits.
    tick = np.zeros_like(r)
    for n, lo, hi, width in ((120,.93,.959,.0036),(24,.907,.965,.006),(48,.692,.734,.0045)):
        d = np.abs(np.sin(n*angle*.5))*2/n
        tick = np.maximum(tick, sat((width-d)*250+.55)*(r>lo)*(r<hi))
    for rad in (.109,.163,.398,.415,.672,.696,.748,.768,.916,.97):
        tick = np.maximum(tick, sat(1.45-np.abs(r-rad)*194))
    for s in (-1,1):
        orbit = np.hypot(x+.201*s,y)
        tick = np.maximum(tick, sat(1.25-np.abs(orbit-.463)*185))
    rose = sat((.64-r-.95*np.abs(np.sin(4*angle)))*11)*(r<.65)
    shade = .64 + .30*field + .108*grit + .079*np.sin(550*r) + .12*rose - .47*tick
    albedo = mix(np.array([42,32,27],'f'),np.array([162,119,72],'f'), sat(shade))
    patina = smooth((field+.19*grit+.24*tick-.08)*3.4)
    albedo = mix(albedo, np.array([44,78,74],'f'), patina*.77)
    bump = .044*field + .007*grit - .16*tick + .16*rose
    metal = .62 - .18*tick - .31*patina
    rough = .63 + .05*field + .09*tick + .095*patina
    ao = 1-.39*tick
    glow = np.zeros_like(albedo)
    # Cloth and the expedition chart. Edge bindings, graticule and coast contour.
    band = yy<94
    weave = .018*(np.sin(xx*2.34)+np.cos(yy*1.97))
    paint = np.array([225,206,165],'f')*(.97+.15*field+.054*grit+weave)[...,None]
    land = fbm3(xx/146,yy/80,r,3.4,4,seed=703)
    ink = (xx>157)&(xx<368)&(yy>8)&(yy<84)
    edge = (np.minimum(xx-157,368-xx)<4)|(np.minimum(yy-8,84-yy)<4)
    latline = (xx%19<1)|(yy%14<1)
    sea = mix(np.array([104,158,166],'f'),np.array([218,180,114],'f'), smooth(land*56))
    sea *= (1-.34*latline-.41*edge-.38*(np.abs(land)<.045))[...,None]
    paint[ink] = sea[ink]
    albedo[band] = paint[band]
    bump[band] = weave[band] + .024*field[band]
    metal[band],rough[band],ao[band] = 0,.81,1
    # Powder snow for the exposed tops of fractured ice blocks.
    snow = band & (xx<152) & (yy<54)
    crust = ridged3(x,y,r,19,3,seed=698)
    dust = .85 + .17*field + .064*grit + .17*crust
    albedo[snow] = np.array([202,222,239],'f') * dust[snow,None]
    bump[snow] = .24*crust[snow] + .16*field[snow] + .04*grit[snow]
    # Sapphire objective. A cool crescent lives behind the polished rim.
    lens = band & (xx>384)
    lx,ly = (xx-445)/39,(yy-47)/39
    ring = np.hypot(lx,ly)
    sheen = np.exp(-((lx+.34)**2+(ly+.44)**2)*10) + .35*np.exp(-((ring-.85)/.078)**2)
    glass = mix(np.array([7,26,68],'f'),np.array([145,214,255],'f'),sat(sheen+.19*ly))
    albedo[lens] = glass[lens]
    glow[lens] = glass[lens]*.60
    metal[lens],rough[lens],bump[lens] = .48,.055,0
    # Amber lantern glass in an unused corner outside the dial's UV circle.
    lamp = (xx<54)&(yy>100)&(yy<148)
    albedo[lamp] = (244,168,68)
    glow[lamp] = (255,186,84)
    metal[lamp],rough[lamp],bump[lamp],ao[lamp] = 0,.22,0,1
    normal = height_to_normal(bump,np.zeros_like(r),1.32)
    return make_planet_material('RidgeInstruments','RidgeInstruments',albedo,np.round(rough*32)/32,normal,
                                metallic=metal,ao=ao,emissive=glow,emissive_strength=1.15,double_sided=True)


def materials():
    def prop(name,grain,light,dark,rough,metal,seed,size):
        return textured_prop_mat(name,name,light,dark,rough,metal,grain,size,seed)
    return {
        'snow':glacier(), 'atlas':instrument_atlas(),
        'ice':prop('RidgeGlacier','ice',(.63,.86,.96),(.115,.343,.528),.24,.09,631,160),
        'stone':prop('RidgeAshlar','stone',(.615,.598,.575),(.154,.176,.195),.81,0,641,176),
        'copper':prop('RidgeDome','copper_verdigris',(.496,.269,.177),(.202,.272,.293),.45,.74,643,224),
        'brass':prop('RidgeBronze','copper_verdigris',(.67,.466,.264),(.225,.29,.265),.49,.76,647,160),
        'wood':prop('RidgeTimber','wood',(.43,.302,.21),(.164,.109,.079),.76,0,653,160),
        'iron':prop('RidgeSteel','metal',(.30,.275,.259),(.083,.097,.123),.46,.72,661,96),
    }


def local(origin,frame):
    def xyz(x,y,z):
        return origin + frame @ V((x,y,z))
    return xyz


def place(batch, builder, origin, scale, *args):
    """Scale the whole assembly about its surveyed footing, preserving atlas UVs."""
    start = {k: len(bm.verts) for k,bm in batch.items()}
    builder(batch, origin, *args)
    transform = Matrix.Scale(scale, 4)
    transform.translation = origin*(1-scale)
    for k,bm in batch.items():
        if len(bm.verts) > start[k]:
            bm.verts.ensure_lookup_table()
            bmesh.ops.transform(bm, matrix=transform, verts=bm.verts[start[k]:])


def decal(bm, points, pixels):
    """UVs in top-down atlas pixels, padded on all sides for mip filtering."""
    layer = bm.loops.layers.uv.get('UVMap') or bm.loops.layers.uv.new('UVMap')
    face = bm.faces.new([bm.verts.new(p) for p in points])
    for loop,(x,y) in zip(face.loops,pixels):
        loop[layer].uv = (x/512,1-y/512)


def disc(bm, origin, frame, radius, center, extent, count=64):
    unit = [(cos(tau*k/count),sin(tau*k/count)) for k in range(count)]
    decal(bm, [origin + frame @ V((x*radius,y*radius,0)) for x,y in unit],
          [(center[0]+x*extent[0], center[1]-y*extent[1]) for x,y in unit])


def sundial(batch, origin):
    brass, iron = batch['brass'],batch['iron']
    frame = surface_frame(DIAL,Y) @ Matrix.Rotation(-.62,3,'Z')
    pt = local(origin,frame)
    add_lathe(brass,origin,DIAL,[(.241,-.061),(.236,.006),(.232,.013),
              (.226,.013),(.225,.007),(.181,.007),(.181,.011),(.176,.011),(.175,.003)],64)
    disc(batch['atlas'],pt(0,0,.008),frame,.228,(255.5,302),(243,199))
    for r,w in ((.156,.0032),(.094,.0022),(.04,.004)):
        add_lathe(brass,origin,DIAL,[(r-w,.008),(r-w*.62,.013),(r+w*.62,.013),(r+w,.008)],40)
    for k, roman in enumerate(('XII','I','II','III','IV','V','VI','VII','VIII','IX','X','XI')):
        f = frame @ Matrix.Rotation(-k*pi/6,3,'Z')
        add_box(brass,pt(0,0,.012) + (f @ Y)*.098, (.005 if k%3 else .009,.151,.006),f)
        # Raised blackened-bronze inlays. Tangent X, radial Y, upright at XII.
        for i, ch in enumerate(roman):
            x = (i-(len(roman)-1)*.5)*.012
            for sign in ((0,) if ch=='I' else (-1,1)):
                dx = .0033*sign if ch=='V' else 0.
                tilt = (.305 if ch=='V' else .415)*sign
                pos = pt(0,0,.0096)+f @ V((x+dx,.193,.0))
                add_box(iron,pos,(.0032,.022,.0039), f @ Matrix.Rotation(-tilt,3,'Z'))
    # Cast triangular blade with a through aperture and separate circular bearing.
    add_lathe(brass,origin,DIAL,[(.033,.01),(.031,.024),(.024,.028),(0,.028)],24)
    gf = frame @ Matrix.Rotation(-.64,3,'Z')
    gpt = local(pt(0,0,.014),gf)
    outer = [(-.111,0),(.119,0),(.142,.202)]
    inner = [(-.04,.018),(.096,.018),(.112,.137)]
    rings = [[brass.verts.new(gpt(s,y,z)) for y,z in line]
             for s,line in ((-.007,outer),(.007,outer),(.007,inner),(-.007,inner))]
    for row,nxt in zip(rings,rings[1:]+rings[:1]):
        for i in range(3):
            brass.faces.new((row[i-1],row[i],nxt[i],nxt[i-1]))
    add_cyl(brass,gpt(0,-.111,.002),gpt(0,.142,.202),.008,.0035,7)
    add_cyl(iron,gpt(0,-.121,0),gpt(0,-.121,.011),.014,segs=12)


def observatory(batch, origin):
    stone, copper, iron, brass, wood = (batch[k] for k in ('stone','copper','iron','brass','wood'))
    frame = surface_frame(OBS,Y) @ Matrix.Rotation(-.94,3,'Z')
    pt = local(origin,frame)
    add_lathe(stone, origin, OBS,
              [(.189,-.05),(.188,.015),(.182,.023),(.17,.023),(.167,.134),
               (.179,.135),(.18,.148),(.171,.154),(0,.154)],32)
    for k in range(10):
        a = (k+.5)*tau/10
        f = frame @ Matrix.Rotation(a,3,'Z')
        p = local(pt(0,0,0),f)
        add_box(stone,p(0,-.17,.076),(.019,.019,.129),f)
        add_box(stone,p(0,-.179,.024),(.028,.026,.054),f)
        if k%2 == 0:
            a = (k+1)*tau/10
            wf = frame @ Matrix.Rotation(a,3,'Z')
            wp = local(pt(0,0,0),wf)
            add_box(iron, wp(0,-.168,.085),(.016,.009,.034),wf)
            add_cyl(iron,wp(0,-.173,.102),wp(0,-.163,.102),.008,segs=8)
            add_box(stone,wp(0,-.172,.066),(.022,.013,.005),wf)
    # Masonry relieving course directly below the race.
    for k in range(32):
        a = k*tau/32
        f = frame @ Matrix.Rotation(a,3,'Z')
        add_box(stone,pt(.178*sin(a),-.178*cos(a),.14),(.034,.006,.011),f)
    # Recessed round-headed oak door, stepped jambs, arch and keystone.
    add_box(wood,pt(0,-.177,.057),(.061,.026,.071),frame)
    add_cyl(wood,pt(0,-.19,.089),pt(0,-.16,.089),.03,segs=18)
    for s in (-1,1):
        add_box(stone,pt(s*.037,-.181,.055),(.016,.043,.079),frame)
        add_box(stone,pt(s*.037,-.184,.089),(.02,.048,.009),frame)
        add_box(iron,pt(s*.011,-.191,.058),(.019,.004,.005),frame)
    for k in range(11):
        a = (k+.5)*pi/11
        add_box(stone,pt(.037*cos(a),-.181,.09+.037*sin(a)),(.016 if k!=5 else .022,.041,.0113),
                frame @ Matrix.Rotation(-a,3,'Y'))
    for k in range(4):
        add_box(iron,pt((k-1.5)*.012,-.1905,.069),(.0014,.0015,.084),frame)
    for k in range(4):
        add_box(stone,pt(0,-.204-k*.016,.008-k*.007),(.088,.018,.031),frame)
    for s in (-1,1):
        add_box(stone,pt(s*.05,-.224,.002),(.013,.085,.042),frame @ Matrix.Rotation(.36,3,'X'))

    # Riveted race, turned lip and a dark cavity between the two open shutters.
    z0,r = .17,.171
    add_lathe(iron,origin,OBS,
              [(.17,.146),(.177,.149),(.177,.166),(.173,.172),(0,.172)],36)
    add_lathe(copper,origin,OBS,[(.179,.155),(.18,.166),(.174,.174)],36)
    for k in range(24):
        a = tau*k/24
        add_cyl(iron,pt(.177*cos(a),.177*sin(a),.161),
                pt(.183*cos(a),.183*sin(a),.161),.0034,.0027,5,cap=False)

    # Intersect each hemisphere with a vertical plane instead of clamping vertices
    # at the slit. Every point and standing seam remains on the sphere.
    def shell(side, x, a, rise=0):
        cross = sqrt(max(0,r*r-x*x)) + rise
        return pt(side*x,-cross*cos(a),z0+cross*sin(a))

    for side in (-1,1):
        prev = None
        for i in range(11):
            x = r*cos(i*.126)
            row = [copper.verts.new(shell(side,x,j*pi/20)) for j in range(21)] if i else [
                copper.verts.new(pt(side*r,0,z0))]*21
            if prev:
                for j in range(20):
                    corners = [prev[j],row[j],row[j+1]]
                    if i>1:
                        corners.append(prev[j+1])
                    copper.faces.new(corners)
            prev = row
        # Proud rolled shutter housings, bright edge strips, dark inner reveal.
        strips = [(.051,-.016),(.051,.011),(.057,.016),(.085,.016),(.09,.011),(.09,-.004)]
        prev = None
        for k in range(21):
            a = pi*k/20
            row = [copper.verts.new(shell(side,x,a,d)) for x,d in strips]
            if prev:
                for i in range(1,len(row)):
                    copper.faces.new((prev[i-1],prev[i],row[i],row[i-1]))
            prev = row
        for x in (.053,.087):
            add_tube(iron,[(shell(side,x,k*pi/20,.014),.0027) for k in range(21)],sides=4)
        for k in range(1,8):
            a = .45+.28*k
            tip = np.arccos(.067/(r*sin(a)))
            seam = []
            for j in range(8):
                u = j*tip/7
                seam.append((pt(side*r*sin(a)*cos(u),-r*cos(a)*cos(u),z0+r*sin(u)),.0028))
            add_tube(iron,seam,sides=4)
    # Saddle, fork, and drawtube. Telescope is coaxial with the shutter opening.
    axis = frame @ V((0,-.77,.638)).normalized()
    base = pt(0,.008,z0+.031)
    add_cyl(iron,pt(0,0,z0),base,.033,.027,10)
    add_cyl(brass,base-(frame @ X)*.049,base+(frame @ X)*.049,.021,segs=12)
    add_lathe(brass,base,axis,[(0,-.023),(.029,-.023),(.033,.056),(.035,.14),
              (.041,.145),(.042,.231),(.047,.232),(.048,.265),(.044,.269),(.04,.269),(.04,.257)],24)
    for z,radius in ((.059,.037),(.139,.043),(.161,.043),(.228,.046),(.258,.049)):
        add_cyl(iron,base+axis*z,base+axis*(z+.006),radius,segs=20,cap=False)
    disc(batch['atlas'],base+axis*.261,surface_frame(axis,frame @ Z),.0405,(445,47),(39,39),32)
    # Finder scope fixed to a pair of bronze standoffs.
    side = frame @ X
    for d in (.066,.111):
        add_cyl(brass,base+axis*d+side*.027,base+axis*d+side*.046,.004,segs=6)
    add_cyl(brass,base+axis*.041+side*.045,base+axis*.14+side*.045,.006,.009,9)


def lookout(batch,origin,yaw):
    wood,iron,brass = batch['wood'],batch['iron'],batch['brass']
    frame = surface_frame(origin,Y) @ Matrix.Rotation(yaw,3,'Z')
    pt = local(origin,frame)
    deck = .158
    corners = [(1,1),(-1,1),(-1,-1),(1,-1)]

    def corner(k,t):
        x,y = corners[k%4]
        w = .044-.013*t
        return pt(x*w,y*w,deck*t)

    for k,(x,y) in enumerate(corners):
        add_cyl(wood,corner(k,-.32),corner(k,1.01),.0065,.0046,4)
        for level in (0,.5):
            a,b = level,level+.5
            for i,j in ((k,k+1),(k+1,k)):
                add_cyl(wood,corner(i,a),corner(j,b),.0037,segs=4,cap=False)
            add_cyl(wood,corner(k,b),corner(k+1,b),.004,segs=4,cap=False)
        add_box(wood,pt(.031*x,.031*y,.198),(.007,.007,.077),frame)
        f = frame @ Matrix.Rotation(k*pi/2,3,'Z')
        p = local(pt(0,0,0),f)
        add_box(wood,p(0,.035,.182),(.071,.006,.034),f)
        add_box(wood,p(0,.035,.201),(.079,.011,.005),f)
        for j in range(4):
            add_box(wood,p((j-1.5)*.017,.038,.182),(.015,.004,.033),f)
        add_box(wood,p(0,.047,.231),(.097,.006,.006),f)
        add_cyl(iron,p(.049,.049,.231),p(0,0,.263),.0026,.002,4)
    for i in range(7):
        add_box(wood,pt((i-3)*.012,0,.162),(.0116,.085,.009),frame)
    # Four-sided pitched shingle roof with overhanging eaves.
    apex = wood.verts.new(pt(0,0,.264))
    rim = [wood.verts.new(pt(x*.051,y*.051,.23)) for x,y in corners]
    for i in range(4):
        wood.faces.new((rim[i-1],rim[i],apex))
    for s in (-1,1):
        add_cyl(wood,pt(.015*s,-.077,-.025),pt(.015*s,-.044,.174),.0028,segs=5)
    for k in range(10):
        z = .009+k*.0165
        y = -.073 + z*.163
        add_cyl(wood,pt(-.016,y,z),pt(.016,y,z),.0022,segs=4,cap=False)
    # A short survey glass protrudes above the rail.
    add_cyl(iron,pt(0,-.023,.165),pt(0,-.023,.213),.003,segs=6)
    add_cyl(brass,pt(0,-.008,.208),pt(0,-.052,.218),.0035,.007,8)
    add_cyl(iron,pt(0,-.052,.218),pt(0,-.054,.2185),.006,segs=8)
    add_cyl(iron,pt(0,0,.254),pt(0,0,.327),.0036,.002,6)
    add_cyl(brass,pt(-.080,0,.299),pt(.066,0,.299),.002,segs=5)
    add_sphere(brass,pt(.058,0,.299),.007,subdiv=1)
    add_cyl(brass,pt(.064,0,.299),pt(.084,0,.299),.009,0,5)
    add_cyl(brass,pt(0,0,.294),pt(0,0,.305),.005,segs=7)
    for sign in (-1,1):
        add_cyl(wood,pt(-.021,0,.299+.009*sign),pt(-.083,0,.299+.023*sign),.002,segs=4)
    points = [pt(-.024,0,.29),pt(-.082,0,.277),pt(-.074,-.005,.299),
              pt(-.082,0,.321),pt(-.024,0,.308)]
    decal(batch['atlas'],points,[(18,78),(129,86),(115,72),(129,58),(18,64)])
    add_wooden_crate(wood,iron,pt(.068,.011,-.003),frame,.037,rng)


def bridge(batch,origin):
    wood,iron = batch['wood'],batch['iron']
    frame = BRIDGE_FRAME
    pt = local(origin,frame)
    for s in (-1,1):
        add_bevel_box(batch['stone'],pt(.096*s,0,-.012),(.022,.084,.039),frame,.10)
    for k in range(15):
        add_box(wood,pt((k-7)*.014,0,.013+rand(-.0008,.0008)),(.013,.077,.008),frame)
    for s in (-1,1):
        add_box(wood,pt(0,s*.025,.005),(.215,.01,.011),frame)
        cable = []
        for k in range(5):
            x = -.098+k*.049
            add_cyl(iron,pt(x,s*.035,.008),pt(x,s*.035,.064),.0025,segs=5)
            cable.append((pt(x,s*.035,.061),.0022))
            if k<4:
                cable.append((pt(x+.0245,s*.035,.053),.002))
        add_tube(iron,cable,sides=4)


def map_table(batch,origin):
    wood,iron,brass = batch['wood'],batch['iron'],batch['brass']
    f = surface_frame(DESK,Y) @ Matrix.Rotation(.17,3,'Z')
    p = local(origin,f)
    for x in (-.056,.056):
        for y in (-.029,.029):
            add_box(wood,p(x,y,.021),(.009,.009,.073),f)
    for k in range(4):
        add_box(wood,p(0,(k-1.5)*.022,.057),(.143,.021,.008),f)
    decal(batch['atlas'],[p(-.058,-.034,.062),p(.03,-.03,.062),p(.028,.029,.062),p(-.06,.024,.062)],
          [(156,85),(369,85),(369,7),(156,7)])
    for i in range(2):
        add_box(wood,p(.048,.017,.066+i*.009),(.032,.041,.008),f @ Matrix.Rotation(.2*i,3,'Z'))
    add_cyl(brass,p(.045,-.022,.06),p(.045,-.022,.067),.014,segs=12)
    add_cyl(iron,p(.045,-.022,.067),p(.045,-.022,.069),.011,segs=12)
    # Banded oil lantern with a wire bail. The glass shares the chart atlas.
    def glass(t,h):
        return p(.045+.009*cos(t),-.022+.009*sin(t),h)

    for k in range(6):
        a,b = tau*k/6,tau*(k+1)/6
        decal(batch['atlas'],[glass(a,.069),glass(b,.069),glass(b,.093),glass(a,.093)],
              [(12,137),(40,137),(40,111),(12,111)])
        add_cyl(iron,glass(a,.068),glass(a,.094),.0009,segs=4,cap=False)
    add_lathe(brass,p(.045,-.022,.093),DESK,[(.013,0),(.013,.002),(.006,.007),(.006,.01),(0,.01)],10)
    add_tube(iron,[(p(.045+.013*cos(a*pi/8),-.022,.096+.017*sin(a*pi/8)),.0011)
                   for a in range(9)],sides=4)
    add_wooden_crate(wood,iron,p(-.096,.01,-.002),f,.043,rng)
    # A short safety rail follows the lip of the survey platform.
    last = None
    for i in range(8):
        a = -.78 + i*.234
        foot = p(.112*sin(a),-.095*cos(a),0)
        add_cyl(iron,foot-DESK*.016,foot+DESK*.059,.0025,segs=5)
        if last:
            for height in (.028,.057):
                add_cyl(iron,last+DESK*height,foot+DESK*height,.0018,segs=4,cap=False)
        last = foot


def seracs(batch):
    # Castellated shoulders break up the long rift edges. Each block has an
    # oblique fracture plane and a narrow chipped, pale bevel along its crest.
    sites = []
    for i in range(26):
        x = -.804 + i*.058
        z = .356-.435*x - .053*sin(12*x-2.5) + (-1 if i%2 else 1)*rand(.073,.13)
        if x*x + z*z < .986:
            sites.append((V((x,-sqrt(1-x*x-z*z),z)),rand(.051,.112)))
    for x,y in ((-.39,.20),(-.375,.294),(-.435,-.387),(-.62,-.413),(.071,.422),
                (.35,.39),(.46,.295),(.42,.117),(.438,.044),(.398,-.067),
                (.136,-.443),(-.26,-.513),(-.355,-.465),(-.037,.402)):
        sites.append((north(x,y),rand(.047,.102)))
    coords = np.array([tuple(n) for n,_ in sites],'f').T
    heights = ice_field(*coords)[0]
    bm = batch['ice']
    for (n,size),dz in zip(sites,heights):
        frame = surface_frame(n,Y) @ Matrix.Rotation(rand(-1.3,1.3),3,'Z')
        pt = local(n*(1+max(-.123,float(dz))-.02),frame)
        corners = [(cos(j*tau/5)*rand(.65,1),sin(j*tau/5)*rand(.44,.77),rand(.22,.70)) for j in range(5)]
        rings = []
        for t,width in ((0,1.24),(.974,.88),(1,.71)):
            rings.append([bm.verts.new(pt(size*(x*width+.20*t),size*y*width, size*h*t - .209*(1-t)))
                          for x,y,h in corners])
        for row,nxt in zip(rings,rings[1:]):
            for k in range(len(row)):
                bm.faces.new((row[k-1],row[k],nxt[k],nxt[k-1]))
        # Snow overhangs the broken lip. Interpolate onto a separate, softer
        # crown so that sharp triangulation of a non-planar pentagon is hidden.
        atlas = batch['atlas']
        uv = atlas.loops.layers.uv.get('UVMap')
        crest = [vert.co.copy() for vert in rings[-1]]
        center = sum(crest, V((0,0,0)))/5
        crown = [atlas.verts.new(center + (vert-center)*.63 + n*size*.103) for vert in crest]
        edge = [atlas.verts.new(vert) for vert in crest]
        summit = atlas.verts.new(center+n*size*.166)
        for j in range(5):
            for verts in ((edge[j-1],edge[j],crown[j],crown[j-1]), (crown[j-1],crown[j],summit)):
                face = atlas.faces.new(verts)
                for loop in face.loops:
                    loc = frame.transposed() @ (loop.vert.co-center)/size
                    loop[uv].uv = ((75+loc.x*70)/512,1-(26+loc.y*33)/512)
        bm.faces.new(rings[0][::-1])
        if n.z>.74 and dz > -.025:
            add_rock(batch['stone'],pt(.79*size,0,.009),.023,.019,.018,rng,subdiv=1,rot=frame)


def scree(batch, terrain):
    """Outcrops and loose glacial rock sit on the triangulated shoulders."""
    scatter = random.Random(651)
    for sign in (-1,1):
        for k in range(10):
            along = -.339 + .066*k + scatter.uniform(-.018,.018)
            across = sign*scatter.uniform(.086,.128)
            x, y = .75*along+.66*across, .66*along-.75*across
            for j in range(3):
                n = north(x+scatter.uniform(-.012,.012),y+scatter.uniform(-.012,.012))
                size = scatter.uniform(.010,.023) if j == 0 else scatter.uniform(.003,.009)
                if (n-DIAL).length < .076+size or (n-OBS).length < .088+size:
                    continue
                foot,normal,_,_ = terrain.ray_cast(n*1.4,-n)
                frame = surface_frame(normal,Y) @ Matrix.Rotation(scatter.uniform(-.38,.57),3,'Z')
                add_rock(batch['stone'] if k%4 else batch['ice'],foot-normal*size*.22,
                         size*1.3, size*.68, size*scatter.uniform(.5,.84),scatter,subdiv=1,rot=frame)


def armillary(batch, terrain, bronze):
    """The open meridian stands just uphill of the engraved sundial.
    The asymmetric needle is a separate mesh whose +Y tip becomes glTF -Z.
    """
    up = north(-.162, -.052)
    origin = terrain.ray_cast(up*1.4, -up)[0]
    frame = surface_frame(up, Y)
    hub = origin + up*.073
    brass, copper = batch['brass'], batch['copper']
    add_lathe(copper, origin, up, [(.034,-.017),(.034,.002),(.031,.004),(.026,.005),
              (.025,.008),(.012,.008),(.008,.014),(.008,.019),(.011,.023)], 18)
    for k in range(4):
        a = pi*.5*k
        out = frame @ V((cos(a), sin(a), 0))
        add_cyl(brass, origin + out*.023 + up*.006, origin+up*.023, .0019, .0022, 7)
    for i,normal in enumerate((X, Z, V((.54,.8,.26)).normalized(), V((0,.61,.79)).normalized())):
        add_torus_arc(copper if i % 2 else brass, hub, frame @ normal,
                      .051-i*.005, .00185-i*.00022, segs=36, sides=5)
    for k in range(24):
        t = tau*k/24
        outward = frame @ V((cos(t),sin(t),0))
        add_cyl(brass, hub+outward*.045, hub+outward*(.051 if k%3==0 else .048), .00081, segs=4)
    add_sphere(copper, hub, .009, subdiv=2)
    pointer = bmesh.new()
    add_lathe(pointer, V((0,0,0)), Y, [(0,-.061),(.003,-.061),(.002,-.042),(.0016,.046),
              (.006,.046),(.005,.052),(0,.068)], 12)
    add_torus_arc(pointer, -Y*.054, Z, .008, .0013, segs=16, sides=5)
    needle = link_mesh('EclipseNeedle', pointer, bronze, box_uv_scale=32)
    needle.location = hub
    anchor = origin + up*.03
    print(f"[330] glTF armillary = {anchor.x:.6f}, {anchor.z:.6f}, {-anchor.y:.6f}")


def build():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    mats = materials()
    terrain = build_terrain(mats['snow'])
    batch = {k:bmesh.new() for k in mats if k!='snow'}
    # Native dimensions include the buried dial flange, shutter crown, vane
    # spindle, bridge stringers and full width of the planked writing surface.
    place(batch, sundial, DIAL*DIAL_LEVEL, DIAL_DIAMETER/.482)
    place(batch, observatory, OBS*OBS_LEVEL, DOME_HEIGHT/.347)
    place(batch, lookout, WEST*WEST_LEVEL, TOWER_HEIGHT/.327, .29)
    place(batch, lookout, EAST*EAST_LEVEL, TOWER_HEIGHT/.327, -.41)
    place(batch, bridge, SPAN*SPAN_LEVEL, BRIDGE_LENGTH/.215)
    place(batch, map_table, DESK*DESK_LEVEL, TABLE_WIDTH/.143)
    seracs(batch)
    scree(batch, terrain)
    armillary(batch, terrain, mats['brass'])
    for k,bm in batch.items():
        mats[k].use_backface_culling = False
        link_mesh(mats[k].name,bm,mats[k],smooth=k in ('copper','brass','atlas'),box_uv_scale=13.5)
    export_glb('PlanetRidge')


def preview():
    render_dual_preview(
        'PlanetRidge',
        sphere_cam=((-1.45,-2.65,3.91),(0,0,.03),41),
        surface_cam=((-.32,-.72,1.38),(-.136,-.125,.997),35),
        sun_key=((-4.7,-.7,3.1),(0,0,.25),1040,(1.,.92,.83),1.07),
        sky_rim=((3.1,3.4,3.),(0,0,.3),500,(.46,.69,1.),2.4),
        extra_lights=[((2.65,-4.6,.85),(0,0,.23),145,(.5,.675,1.),4.6)],
    )


if '--review' not in sys.argv:
    build()
if '--build-only' not in sys.argv:
    preview()
