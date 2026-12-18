"""B-613, the hidden airfield. +X is the tail, -Y the elephant relief.
The antenna junction doubles as the in-game radio pulse emitter. All coordinates
are normalized before the scene applies its 12 m scale.
"""
import random
import sys
from collections import defaultdict
from math import cos, pi, sin, sqrt, tanh, tau
from pathlib import Path

import bmesh
import bpy
import numpy as np
from mathutils import Matrix
from mathutils.bvhtree import BVHTree

sys.path.insert(0, str(Path(__file__).resolve().parent))
from common import (
    V, X, Y, Z, add_box, add_bevel_box, add_cyl, add_glass_mat, add_lathe,
    add_rock, add_sphere, add_tapered_tuft, add_torus_arc, add_tube, export_glb,
    fbm3, link_mesh, make_planet_material, render_dual_preview, ridged3,
    surface_frame, textured_prop_mat, value_noise3,
)

# All dimensions are in unit radii. The floor sits well below the broken rim.
FLOOR = .610
MAST_TIP = V((0,0,.260))  # Local feed point of the Yagi, at the top of the mast.
LAMP = V((-.028,-.091,FLOOR))
PLANE_SCALE = .36 / (2*.613)
FOX_SCALE = .37
rng = random.Random(61208)


def rz(a):
    return Matrix.Rotation(a, 3, 'Z')


def smooth(v):
    v = np.clip(v,0,1)
    return v*v*(3-2*v)


def field(u,v):
    """Longitudinal sections with the texture seam hidden on the keel.
    Use the same analytic surface for the mesh, weathering and relief maps.
    """
    # Spend more of the fixed grid on the caldera walls than on the keel.
    x = np.interp(u, (0,.31,.69,1), (-2,-.59,.59,2)).astype('f')
    t = np.interp(v, (0,.30,.43,.57,.70,1), (-pi,-.67,-.24,.24,.67,pi)).astype('f')
    dome = np.exp(-(np.abs(x)/1.047)**3.16)
    end = np.sqrt(np.clip(1-(x/2)**14,0,1))
    snake = .033*np.sin(7.45*x)+.053*np.sin(2.8*x+.85)
    center = -.209 + .28*dome + (1-dome)*snake
    head = np.exp(-((x+1.695)/.277)**2)
    width = (.244+.688*dome+.083*head-.044*x)*end
    height = (.148+.634*dome+.048*head-.012*x)*end
    y = -np.sin(t)*width
    z = center+height*np.cos(t)
    drift = .078*(1-dome)*np.sin(x*5)
    y += drift
    ledge = fbm3(x,y,z,2.8,4,seed=801)
    seam = ridged3(x,y,z,4.75,3,seed=849)
    jitter = value_noise3(x*12,y*12,z*12,812)
    r = (.213*ledge-.124*(seam-.45)+.038*jitter)*end
    # Fold a shield-shaped ear into the near flank. The turned lower hem
    # casts its own shadow into a groove continuous with the temple.
    dx = (x+.535-.097*(t-1.44))/.269
    dz = (t-1.43)/.387
    rho = np.hypot(dx*(1+.32*dz), dz+.18*np.sin(dx*3.25))+.034*jitter
    ear = np.exp(-((rho-.815)*6)**2)
    fold = np.exp(-((rho-1.06)*8.1)**2)
    r += .076*(1-smooth((rho-.69)/.39))+.065*ear-.069*fold
    pit = np.zeros_like(x)
    lip = np.zeros_like(x)
    # x, meridian angle, horizontal and meridional radii, depth
    for cx,ct,rx,rt,depth in (
        (-.963,1.268,.09,.151,.143), (-1.724,1.23,.083,.32,.058),
        (-1.52,1.49,.055,.29,.031),(-1.296,1.93,.075,.29,.062),
        (-.16,1.92,.057,.082,.052), (.175,1.628,.082,.116,.071),
        (.762,1.018,.123,.184,.095), (1.026,1.91,.068,.155,.062),
        (1.187,1.067,.095,.266,.07),(1.709,1.225,.05,.26,.038),
        (.49,-1.455,.152,.24,.115),(-.87,-1.154,.137,.253,.093),
        (-.26,-2.17,.174,.21,.102), (1.54,-1.28,.113,.26,.052),
    ):
        d = np.hypot((x-cx)/rx,(t-ct)/rt)+.063*jitter
        bowl = 1-smooth((d-.37)/.65)
        rim = np.exp(-((d-1.061)*4.8)**2)
        pit += bowl
        lip += rim
        r += depth*(.345*rim-bowl)
    # Carve into the dome, not a separate inset disc. Quiet sediment under
    # the tyres transitions to a steep inner scarp and a fractured outer lip.
    # The cosine gate keeps the second crossing on the belly untouched.
    radius = np.hypot(x/.456, y/.388)
    edge = radius + (.082*ledge + .032*jitter + .036*np.sin(17*x+7*y))*smooth((radius-.67)/.32)
    dorsal = smooth((np.cos(t)-.46)/.24)
    cap = (1-smooth((edge-.70)/.39))*dorsal
    shoulder = .235+.156*smooth((edge-1)/.36)
    rim = np.exp(-((edge-1.088)/shoulder)**2)*dorsal
    shield = (1-smooth((radius-.78)/.82))*dorsal
    y -= r*np.sin(t)*(1-shield)
    x = x+.045*ledge*(1-shield)*end
    z += r*np.cos(t)*(1-cap)
    crown = .982 + .067*ledge + .036*jitter - .032*seam + .016*np.sin(x*22+y*17)
    # A raised windward shoulder screens the Yagi and high wing at oblique approaches.
    crown += .034*smooth((.16-x)/.24)*smooth((.09-y)/.18)
    z = z + rim*(crown-z)
    z += cap*(FLOOR-z)
    return x,y,z,cap,ledge,seam,pit,lip,fold,ear


# Concentrate texels at the clearing, steep scarps and elephant relief.
LONGITUDES = (0,.31,.40,.60,.69,1)
TEX_COLS = (0,.216,.318,.682,.784,1)
MERIDIANS = (0,.30,.365,.413,.5,.587,.635,.70,.82,.91,1)
TEX_ROWS = (0,.143,.182,.266,.41,.554,.638,.676,.848,.926,1)


def hull():
    nx, ny = 104, 56
    i,j = np.mgrid[0:nx+1,0:ny].astype('f')
    x,y,z = field(i/nx,j/ny)[:3]
    bm = bmesh.new()
    uv = bm.loops.layers.uv.new("UVMap")
    grid = []
    row_uv = np.interp(np.arange(ny+1)/ny, MERIDIANS, TEX_ROWS)
    col_uv = np.interp(np.arange(nx+1)/nx, LONGITUDES, TEX_COLS)
    for ix,row in enumerate(np.stack((x,y,z),axis=-1)):
        if ix in (0,nx):
            grid.append([bm.verts.new(row[0])]*ny)
        else:
            grid.append([bm.verts.new(p) for p in row])
    for i in range(nx):
        for j in range(ny):
            verts = {}
            for a,b in ((i,j),(i,j+1),(i+1,j+1),(i+1,j)):
                verts[grid[a][b%ny]] = (col_uv[a],1-((row_uv[j]+row_uv[j+1])*.5 if a in (0,nx) else row_uv[b]))
            f = bm.faces.new(list(verts))
            for loop in f.loops:
                loop[uv].uv = verts[loop.vert]
    bmesh.ops.triangulate(bm,faces=bm.faces)
    bmesh.ops.recalc_face_normals(bm,faces=bm.faces)
    bm.normal_update()
    return bm, BVHTree.FromBMesh(bm)


def occlusion_mesh(bm):
    """Cosine-weighted hemisphere visibility against the rock AND the camp.
    Bake a low-frequency visibility field at surface vertices for the ORM map.
    """
    verts = [v.co.copy() for v in bm.verts]
    bm.verts.index_update()
    tris = [[v.index for v in f.verts] for f in bm.faces]
    for ob in bpy.context.scene.objects:
        if ob.type != 'MESH' or ob.active_material.name == "Shadow glass":
            continue
        offset = len(verts)
        verts.extend(v.co.copy() for v in ob.data.vertices)
        tris.extend([offset+i for i in f.vertices] for f in ob.data.polygons)
    tree = BVHTree.FromPolygons(verts,tris,all_triangles=True)
    visibility = {}
    samples = 40
    rays = [V((sqrt(r)*cos(i*2.39996),sqrt(r)*sin(i*2.39996),sqrt(1-r)))
            for i in range(samples) for r in [(i+.5)/samples]]
    for vert in bm.verts:
        pos = vert.co+.002*vert.normal
        basis = surface_frame(vert.normal)
        hits = 0
        for ray in rays:
            distance = tree.ray_cast(pos,basis @ ray,.49)[3]
            if distance is not None:
                hits += 1-distance/.49
        visibility[vert] = 1-hits/samples
    layer = bm.loops.layers.uv.active
    # Bilinear interpolation in the same coordinates as the original sampler.
    nx = len({round(l[layer].uv.x,5) for f in bm.faces for l in f.loops})-1
    ny = (len(bm.verts)-2)//(nx-1)
    values = np.empty((nx+1,ny+1),'f')
    uv_rows = np.interp(np.arange(ny+1)/ny,MERIDIANS,TEX_ROWS)
    uv_cols = np.interp(np.arange(nx+1)/nx,LONGITUDES,TEX_COLS)
    for f in bm.faces:
        for loop in f.loops:
            u,v = loop[layer].uv
            a,b = np.argmin(np.abs(uv_cols-u)),np.argmin(np.abs(uv_rows-(1-v)))
            if a in (0,nx):
                values[a,:] = visibility[loop.vert]
            else:
                values[a,b] = visibility[loop.vert]
    def sample(u,v):
        a,b = u*nx,v*ny
        i,j = a.astype(int),b.astype(int)
        da,db = a-i,b-j
        return (values[i,j]*(1-da)+values[i+1,j]*da)*(1-db) + (
            values[i,j+1]*(1-da)+values[i+1,j+1]*da)*db
    return sample


def bake_rock(bm):
    h,w = 512,1024
    v,u = np.mgrid[:h,:w].astype('f')
    u,v = (u+.5)/w,(v+.5)/h
    u = np.interp(u,TEX_COLS,LONGITUDES).astype('f')
    v = np.interp(v,TEX_ROWS,MERIDIANS).astype('f')
    x,y,z,cap,ledge,seam,pit,lip,fold,ear = field(u,v)
    ao = occlusion_mesh(bm)(u,v)
    dunes = fbm3(x,y,z,8,4,seed=826)
    strata = fbm3(x+.18*dunes,y,z*1.76,17,3,seed=833)
    grit = value_noise3(x*93,y*93,z*93,887)
    vein = np.exp(-np.abs(strata+.14*dunes)*21)
    pore = smooth((-grit-.28)*2.1)
    silt = smooth((.55*ledge+.69*dunes+.28*strata+.036)*3.56+.391)
    # Work in linear reflectance. Only after the mineral layers are mixed
    # do we encode to the sRGB bytes expected by make_planet_material.
    charcoal = np.array([.045,.049,.058],'f')
    slate = np.array([.065,.070,.079],'f')
    color = charcoal+(slate-charcoal)*silt[...,None]
    relief = .74*seam+.73*dunes+.44*strata+.152*grit-.195*vein-.22*pore-.56*fold+.32*ear
    color *= np.clip(1.06+.42*strata+.27*grit+.35*lip-.41*vein-.39*pore
                     -.82*pit-.52*fold+.19*ear,.19,1.46)[...,None]
    # Fractured slate plates and indigo glass in the deepest splits.
    cleft = np.abs(np.sin(11*x+8*z+4*ledge+2.7*dunes+.15*grit))
    fracture = np.exp(-cleft*12)
    relief += .28*np.tanh(6*(dunes-.135)) - .3*fracture
    color *= (1+.147*np.tanh(8*(dunes-.135)))[...,None]
    color *= 1-fracture[...,None]*[.63,.62,.39]
    radius = np.hypot((x+.025)/.202,(y+.068)/.121)
    grass = smooth((radius-.74)*2+.51*strata+.38*dunes)
    dirt = np.array([.088,.068,.052]) + grass[...,None]*[-.045,-.021,-.017]
    fleck = np.random.default_rng(812).normal(0,1,x.shape).astype('f')
    dirt *= np.clip(1+.44*dunes+.42*grit+.42*strata-.45*pore+.19*fleck,.28,1.85)[...,None]
    meadow = cap*smooth((cap-.28)*2+.264*strata+.168*dunes)
    color += (dirt-color)*meadow[...,None]
    # A little iron oxide under the reservoir. No emissive terrain or sky beacon.
    stain = np.exp(-((x-LAMP.x)**2+(y-LAMP.y)**2)/.0027)*meadow
    color += stain[...,None]*[.031,.009,.001]
    # Layer impact dust over fractured beds. Restrict fine grain to the hollow.
    beds = np.sin(119*z+3*dunes+1.7*strata+.34*grit)
    ledges = smooth((beds-.51)*2.3)*(1-meadow)*smooth((z-.52)*10)
    color *= (1-.19*ledges+.078*fleck*meadow)[...,None]
    relief = relief*(1-.54*meadow)+.08*grit+.239*fleck*meadow-.27*ledges
    dy,dx = [(np.roll(relief,-1,j)-np.roll(relief,1,j))*.5 for j in (0,1)]
    normal = np.dstack((-dx,dy,np.full_like(dx,.57)))
    normal /= np.linalg.norm(normal,axis=2,keepdims=True)
    cavity = np.clip(.29*vein+.37*pore+.41*pit+.29*fold+.16*seam,0,.94)
    ao = np.clip(ao*(1-cavity),.09,1)
    color = np.clip(color*(.53+.47*ao[...,None]),.005,.125)
    color = 255*(1.055*color**(1/2.4)-.055)
    # Keep a 1K normal map. The matte rock needs far fewer roughness and
    # ambient visibility levels than the small metallic and lacquered props.
    rough = np.clip(np.round((.921+.06*cavity+.03*grit)*255),230,244)/255
    ao = np.round(ao*39)/39
    return make_planet_material("Shadow meteorite","PlanetShadow",color,rough,(normal+1)*127.5,ao=ao)


# Eight finishes including glass and luminous filaments. Small hardware, paint,
# enamel and tanned leather share a weathered trim sheet with independent ORM.
TRIM = {
    "brass": ((149,103,52),.52,.71), "steel": ((77,76,75),.55,.73),
    "ink": ((29,21,18),.25,.06), "tire": ((42,36,32),.84,0),
    "red": ((120,43,26),.78,.05), "ivory": ((151,135,98),.79,.03),
    "hide": ((84,40,20),.69,0), "chalk": ((192,168,130),.66,0),
    "ash": ((84,82,79),.93,0), "olive": ((74,75,48),.91,0),
    "straw": ((132,108,65),.9,0), "slate": ((52,54,59),.94,0),
}


def trim_material():
    j,i = np.mgrid[:192,:256].astype('f')
    wear = fbm3(i,j,i*0,.052,4,seed=888)
    scratch = value_noise3(i*.083,j*.75,i*0,868)
    grain = wear*.48 + .14*scratch
    color = np.empty((192,256,3),'f')
    rough,metal = np.empty_like(i),np.empty_like(i)
    for k,(key,(rgb,r,m)) in enumerate(TRIM.items()):
        sl = np.s_[(k//4)*64:(k//4+1)*64,(k%4)*64:(k%4+1)*64]
        color[sl] = rgb
        if key == "slate":
            split = np.exp(-np.abs(np.sin(.32*j[sl]+2.3*wear[sl]+.038*i[sl]))*6)
            chip = value_noise3(i[sl]*.56,j[sl]*.56,i[sl]*0,871)
            grain[sl] += .45*wear[sl]-.51*split+.32*chip
        rough[sl],metal[sl] = r-.2*grain[sl],m
        if key in ("slate","ash"):
            rough[sl] = np.clip(rough[sl],.905,.96)
    dy,dx = np.gradient(grain)
    nm = np.dstack((-dx,dy,np.ones_like(dx)))
    nm /= np.linalg.norm(nm,axis=2,keepdims=True)
    return make_planet_material("Shadow fittings","ShadowTrim",color*(1+grain[...,None]),
                                rough,(1+nm)*127.5,metallic=metal,
                                ao=1-.25*np.maximum(-grain,0),double_sided=True)


def coat(key, base, tip, size, seed):
    """Layer irregular guard hairs over a shorter, mottled undercoat."""
    rand = np.random.default_rng(seed)
    y,x = np.mgrid[:size,:size].astype('f')*(tau/size)
    a,b,c = np.cos(x)*(1.3+.53*np.cos(y)),np.sin(x)*(1.3+.53*np.cos(y)),.53*np.sin(y)
    down = fbm3(a,b,c,2.4,4,seed=seed)
    fibre = rand.standard_normal(x.shape).astype('f')
    locks = np.zeros_like(x)
    for i in range(7):
        locks += np.roll(fibre,i,axis=0)*(7-i)/13
    haze = np.clip(.5+.78*down+.25*locks+.1*fibre,0,1)
    color = (np.array(base)+(np.array(tip)-base)*haze[...,None])*255
    height = .126*locks+.03*fibre+.23*down
    dy,dx = np.gradient(height)
    nm = np.dstack((-dx,dy,np.ones_like(x)))
    nm /= np.linalg.norm(nm,axis=2,keepdims=True)
    return make_planet_material("Shadow "+key,"Shadow"+key.title(),color,.78+.15*haze,
                                (1+nm)*127.5,ao=.875+.125*haze)


def materials():
    mats = {"trim":trim_material(), "glass":add_glass_mat("Shadow glass",(.62,.7,.74),alpha=.063)}
    for key,base,wear,rough,grain,size,seed in (
        ("canvas",(.532,.507,.356),(.226,.235,.162),.84,"fabric",224,862),
        ("cedar",(.501,.319,.185),(.196,.108,.068),.71,"wood",192,864),
        ("fur",(.456,.113,.032),(.871,.398,.116),.83,"fur",208,870),
        ("cream",(.887,.776,.606),(.581,.417,.267),.89,"fur",144,875),
    ):
        if grain == "fur":
            mats[key] = coat(key,base,wear,size,seed)
        else:
            mats[key] = textured_prop_mat("Shadow "+key,"Shadow"+key.title(),base,wear,rough,0,grain,size,seed)
    # The upturned rims and the fur on the backs of the ears are thin sheets.
    mats["fur"].use_backface_culling = False
    # A warm core tapering to amber at the outer edges of the chimney.
    y,x = np.mgrid[:32,:32].astype('f')/32
    heat = np.sin(pi*x)*np.sin(pi*y)
    glow = np.dstack((np.ones_like(x),.412+.31*heat,.082+.27*heat))*255
    mats["glow"] = make_planet_material("Shadow flame","ShadowFlame",glow*.71,.42+0*x,
                    np.dstack((x*0+128,x*0+128,x*0+255)),emissive=glow,emissive_strength=.32)
    return mats


class Camp:
    def __init__(self, rock):
        self.rock = rock
        self.meshes = defaultdict(bmesh.new)
        self.parts = []

    def __getitem__(self,key):
        return self.meshes[key]

    def ground(self,x,y):
        point = self.rock.ray_cast(V((x,y,1.45)),-Z)[0]
        if point is None:
            raise ValueError(f"Outside airfield: {x} {y}")
        return point

    def place(self, draw, x, y, scale):
        """Build in local space, then plant the entire assembly on the crater floor."""
        local = defaultdict(bmesh.new)
        draw(local)
        base = self.ground(x,y)
        if abs(base.z-FLOOR) > .0001:
            raise ValueError(f"{draw.__name__} landed on the scarp")
        pose = Matrix.Translation(base) @ Matrix.Scale(scale,4)
        for key,bm in local.items():
            bm.transform(pose)
            self.parts.append((key,bm))
        xyz = np.array([v.co[:] for bm in local.values() for v in bm.verts])
        print(f"[B-613] {draw.__name__} XYZ extents in R: {np.ptp(xyz,axis=0).round(6)}")
        return pose

    def finish(self):
        mats = materials()
        groups = defaultdict(list)
        for key,bm in [*self.meshes.items(),*self.parts]:
            name = "trim" if key in TRIM else key
            scale = {"cedar":10.5,"canvas":14.8,"glow":30}.get(name,1)
            ob = link_mesh("Shadow "+key,bm,mats[name],box_uv_scale=scale)
            groups[name].append(ob)
            if key in ("fur","cream"):
                # Follow the grain from shoulder to haunch, then round the tail.
                for loop in ob.data.loops:
                    x,y,z = ob.data.vertices[loop.vertex_index].co
                    # A continuous shear keeps the nap aligned across the back.
                    a = .73*y+.56*z+.007*sin(36*x+19*y)
                    b = x+.16*y-.21*z+.006*cos(30*y+22*z)
                    ob.data.uv_layers.active.data[loop.index].uv = (a*6.3/FOX_SCALE,b*5/FOX_SCALE)
            if name=="trim":
                k = list(TRIM).index(key)
                # Continuous projection within each patch. Keep borders out of the mip footprint.
                for uv in ob.data.uv_layers.active.data:
                    a,b = uv.uv
                    if key != "slate":
                        a,b = .41*sin(17*a),.41*sin(17*b)
                    uv.uv = ((k%4+.5+a)/4,1-(k//4+.5+b)/3)
        for name, objects in groups.items():
            if len(objects)>1:
                bpy.ops.object.select_all(action='DESELECT')
                for ob in objects:
                    ob.select_set(True)
                bpy.context.view_layer.objects.active = objects[0]
                bpy.ops.object.join()
            objects[0].name = objects[0].data.name = "Shadow "+("fittings" if name=="trim" else name)


def loft(bm, sections, caps=True):
    """Sections are loops of corresponding vertices, in either winding order."""
    rings = [[bm.verts.new(p) for p in ring] for ring in sections]
    for a,b in zip(rings,rings[1:]):
        for i in range(len(a)):
            bm.faces.new((a[i-1],a[i],b[i],b[i-1]))
    if caps:
        for ring in (rings[0][::-1],rings[-1]):
            cap = bm.faces.new(ring)
            for edge in cap.edges:
                edge.smooth = False
    return rings


def relief_and_tusk(m):
    # Locate on the final triangulated cheek so the tusk is embedded at the root.
    def cheek(x,z):
        return m.rock.ray_cast(V((x,-1.5,z)),Y)[0]
    root = cheek(-.815,-.088)
    tip = cheek(-1.267,-.157)
    points = []
    for i in range(14):
        t = i/13
        center = root.lerp(tip,t)
        center.y += .079*(1-t)**12 - .138*sin(pi*t)**.66 - .045*t
        center.z -= .067*sin(pi*t)
        points.append((center,.039*(1-t**1.51)+.0013))
    add_tube(m["ash"],points,sides=10,cap_ends=True)


def biplane(m):
    canvas,wood,steel = m["canvas"],m["cedar"],m["steel"]
    brass,ink,red = m["brass"],m["ink"],m["red"]
    yaw, pitch = -.68,.285
    rot = rz(yaw) @ Matrix.Rotation(-pitch,3,'Y')
    # Taildragger pitch, derived from the axle height. Both tyres touch the silt.
    origin = Z*(.061-.166*sin(pitch)+.189*cos(pitch))
    def p(x,y,z):
        return origin+rot @ V((x,y,z))
    right,span,up = rot @ X, rot @ Y, rot @ Z

    # Elliptical monocoque. Omit crown faces between the cockpit bulkheads.
    sections = [(-.498,.008,.015),(-.458,.026,.034),(-.369,.04,.049),
                (-.22,.06,.062),(-.145,.068,.073),(-.084,.073,.078),
                (-.023,.079,.082),(.039,.084,.086),(.14,.094,.092),(.261,.092,.093)]
    rings = []
    for x,w,h in sections:
        rings.append([canvas.verts.new(p(x,w*sin(j*pi/8),h*cos(j*pi/8))) for j in range(16)])
    for i,(a,b) in enumerate(zip(rings,rings[1:])):
        for j in range(16):
            if 4<=i<7 and j in (0,1,2,15):
                continue
            canvas.faces.new((a[j-1],a[j],b[j],b[j-1]))
    canvas.faces.new(rings[0])
    # Round the opening through its four upper corners. Tie its edge to the coaming.
    for index in (4,7):
        for j in (-2,-1,1,2):
            x,w,h = sections[index]
            x += (.038 if index==4 else -.038)*(abs(j)/2)**2
            rings[index][j].co = p(x,w*sin(j*pi/8),h*cos(j*pi/8))
    # Raised leather coaming, recessed dark well, headrest and a curved flyscreen.
    path = [p(-.053+.097*cos(a),.058*sin(a),.078+.007*cos(a)-.016*sin(a)**2)
            for a in (i*tau/20 for i in range(21))]
    add_tube(m["hide"],[(q,.008) for q in path],sides=6)
    loft(ink,[path[:-1],[q-up*.042 for q in path[:-1]]],caps=False)
    add_sphere(ink,p(-.053,0,.031),1,(.099,.062,.013),rot=rot)
    add_sphere(m["hide"],p(-.133,0,.077),1,(.016,.042,.038),rot=rot)
    screen = []
    for j in range(9):
        a = pi*j/8
        screen.append([p(.018+.032*sin(a),.058*cos(a),.068+.017*sin(a)),
                       p(.009+.018*sin(a),.058*cos(a),.074+.061*sin(a))])
    for i in range(8):
        m["glass"].faces.new([m["glass"].verts.new(q) for q in screen[i]+screen[i+1][::-1]])
    add_tube(brass,[(q,.0027) for _,q in screen],sides=5)
    for x,r,k in ((-.288,.054,red),(-.265,.057,red),(-.235,.061,m["ivory"]),(.119,.094,steel)):
        add_cyl(k,p(x,0,0),p(x+(.024 if k==red else .006),0,0),r,r+.003,segs=16,cap=False)

    # Rounded canvas tips, cambered chords and individually raised rib tapes.
    chord = [(-.129,0),(-.074,.009),(.032,.016),(.092,.014),(.119,.008),
             (.123,0),(.113,-.007),(.058,-.01),(-.068,-.006)]
    for cx,cz,half in ((.105,-.051,.541),(.126,.209,.613)):
        def wingsec(y,scale,thickness,raise_by=0):
            return [p(cx+dx*scale,y,cz+dz*thickness+raise_by+.016*abs(y)) for dx,dz in chord]
        half_tip = [(half-.092,1,1),(half-.046,.926,.90),(half-.016,.683,.62),
                    (half-.005,.398,.44),(half,.121,.18)]
        loft(canvas,[wingsec(-y,w,h) for y,w,h in half_tip[::-1]]+[wingsec(0,1,1)]+
             [wingsec(y,w,h) for y,w,h in half_tip])
        for j in range(-7,8):
            y = (half-.097)*j/7
            if abs(y)<.1 and cz<0:
                continue
            # Narrow raised rib tape following the camber.
            a = wingsec(y-.0023,1,1,.0013)
            b = wingsec(y+.0023,1,1,.0013)
            for k in range(4):
                m["ivory"].faces.new([m["ivory"].verts.new(q) for q in (a[k],b[k],b[k+1],a[k+1])])
        for s in (-1,1):
            aileron = [p(cx-.083,s*y,cz+.009+y*.016) for y in (.187,half-.068)]
            add_cyl(m["hide"],*aileron,.0016,segs=4)
            if cz>0:
                c = p(cx+.008,s*.422,cz+.024)
                for k,(r,mat) in enumerate(((.066,red),(.046,m["chalk"]),(.023,steel))):
                    loc = c+up*(k*.0013)
                    add_cyl(mat,loc,loc+up*.001,r,segs=18)
    for s in (-1,1):
        for x in (.025,.185):
            for y in (.399,.484):
                a,b = p(x,s*y,-.045),p(x+.021,s*(y+.014),.224)
                add_cyl(wood,a,b,.0065,segs=6)
                add_cyl(steel,a,a.lerp(b,.079),.0083,segs=6)
            add_cyl(wood,p(x,s*.061,.041),p(x+.046,s*.14,.218),.006,segs=6)
            for k in (0,1):
                add_cyl(steel,p(x,s*(.11+.29*k),-.039),p(x+.021,s*(.414-.274*k),.215),.0016,segs=4)
        for k in (-1,1):
            add_cyl(steel,p(.105+.08*k,s*.483,-.041),p(.126-.08*k,s*.495,.209),.0015,segs=4)
    # Elliptical empennage with a red navigation stripe.
    add_sphere(canvas,p(-.419,0,.011),1,(.094,.198,.012),subdiv=2,rot=rot)
    fin = [(-.492,.004),(-.49,.128),(-.477,.154),(-.448,.161),(-.415,.142),
           (-.389,.103),(-.358,.059),(-.33,.027)]
    loft(canvas,[[p(x,y,z) for x,z in fin] for y in (-.006,.006)])
    for s in (-1,1):
        add_cyl(red,p(-.458,.006*s,.028),p(-.458,.006*s,.155),.0042,segs=5)
        add_cyl(steel,p(-.458,.004*s,.093),p(-.431,.153*s,.012),.0015,segs=4)
    skid = p(-.426,0,-.02)
    pad = V((skid.x-.028,skid.y+.022,.006))
    add_tube(steel,[(skid,.009),(pad,.008),(pad-.044*right+.015*Z,.007)],sides=6)

    # Open rolled cowling with nine ribbed radial cylinders and copper pushrods.
    add_lathe(steel,p(.25,0,0),right,[(.089,0),(.104,.013),(.105,.081),(.101,.098),
              (.09,.107),(.08,.106),(.078,.079),(.079,0)],segs=24,closed=True)
    for i in range(16):
        a = i*tau/16
        radial = span*sin(a)+up*cos(a)
        center = p(.287,0,0)+radial*.104
        add_cyl(brass,center,center+radial*.003,.0034,segs=5)
    for s in (-1,1):
        for j in range(4):
            x = .18+.017*j
            add_cyl(steel,p(x,s*.093,.011),p(x-.007,s*.088,.034),.0036,segs=5)
    add_cyl(ink,p(.247,0,0),p(.303,0,0),.093,segs=22)
    add_torus_arc(brass,p(.267,0,0),right,.104,.0035,segs=24,sides=4)
    for k in range(9):
        a = tau*k/9
        d = up*cos(a)+span*sin(a)
        center = p(.328,0,0)
        add_cyl(steel,center+.025*d,center+.081*d,.011,.017,segs=7)
        add_cyl(brass,center+.016*right+.028*d,center+.016*right+.072*d,.0025,segs=5)
        for offset in (.052,.066):
            add_cyl(steel,center+offset*d,center+(offset+.004)*d,.018,segs=7,cap=False)
    add_cyl(steel,p(.309,0,0),p(.373,0,0),.034,.025,segs=14)
    for sign in (-1,1):
        arm = (up*cos(.857)+span*sin(.857))*sign
        tangent = arm.cross(right)
        def blade(r,w):
            c = p(.371,0,0)+arm*r+tangent*(.011*sin(r*15))
            return [c+tangent*(w*cos(a))+right*(w*.32*sin(a)+.004*cos(a))
                    for a in (i*tau/8 for i in range(8))]
        loft(wood,[blade(r,w) for r,w in ((.01,.009),(.054,.013),(.128,.021),
                                          (.187,.018),(.206,.013),(.216,.003))])
        loft(m["ivory"],[blade(.19,.018),blade(.207,.014),blade(.217,.003)])
    add_lathe(brass,p(.38,0,0),right,[(.024,0),(.023,.013),(.014,.023),(0,.026)],segs=14)
    add_cyl(steel,p(.166,-.182,-.189),p(.166,.182,-.189),.007,segs=7)
    for s in (-1,1):
        axle = p(.166,s*.16,-.189)
        for x in (-.011,.228):
            add_cyl(steel,p(x,s*.051,-.062),axle,.0075,segs=7)
        add_torus_arc(m["tire"],axle,span,.049,.013,segs=18,sides=7)
        add_torus_arc(brass,axle,span,.038,.004,segs=18,sides=4)
        add_cyl(steel,axle-.018*span,axle+.018*span,.012,segs=9)
        for i in range(10):
            d = right*cos(tau*i/10)+up*sin(tau*i/10)
            add_cyl(brass,axle+s*.01*span,axle+.038*d,.0019,segs=4)


def fox(m):
    fur, cream, dark = m["fur"], m["cream"], m["ink"]
    # Body silhouettes run from haunch to breast; low forelegs leave the ruff clear.
    def body(x,y,z):
        return V((x,y,z))
    def oval(bm,center,size,rot=None,sub=2):
        add_sphere(bm,center,1,size,subdiv=sub,rot=rot)
    angles = [i*tau/16 for i in range(16)]
    loft(fur,[[body(x,y+width*cos(a),z+height*sin(a)) for a in angles]
              for x,y,z,width,height in ((.134,.017,.056,.017,.018),(.117,.018,.065,.054,.052),
                      (.082,.021,.075,.078,.071),(.021,.017,.078,.081,.073),
                      (-.027,.013,.086,.072,.066),(-.063,.001,.103,.064,.074),
                      (-.094,-.009,.102,.042,.059),(-.105,-.019,.1,.024,.038))])
    oval(fur,body(.078,-.031,.073),(.064,.055,.055),sub=3)
    for s in (-1,1):
        q = body(-.067,-.008+s*.029,.03)
        add_tube(m["hide"],[(q+.048*X+.024*Z,.021),(q,.018),
                             (q-.054*X-.012*Z,.014)],sides=9)
        oval(m["hide"],q-.061*X-.016*Z,(.032,.017,.015))
        for k in (-1,1):
            oval(m["hide"],q-.083*X-.017*Z+Y*k*.007,(.013,.008,.011))
        oval(fur,q+.027*X+.03*Z,(.039,.028,.042))
    oval(cream,body(-.083,-.023,.113),(.049,.054,.077),rz(-.23))
    for j in range(13):
        a = -.5+pi*j/12
        q = body(-.078-.041*sin(a),-.023+.039*cos(a),.147)
        add_tube(cream,[(q,.015),(q-.004*X-.039*Z,.013),
                        (q-.01*X-Z*(.066+.011*cos(5*a))+Y*(.011*cos(a)),.0008)],sides=5)

    # Slightly lifted, cocked head. The jaw narrows continuously into the muzzle.
    turn = rz(-.617) @ Matrix.Rotation(-.171,3,'X') @ Matrix.Rotation(-.106,3,'Y')
    head = body(-.097,-.033,.171)
    def p(x,y,z):
        return head+turn @ V((x,y,z))
    sections = [(.056,.013,.019,.008),(.042,.05,.041,.01),(.012,.068,.057,.005),
                (-.021,.069,.058,.003),(-.046,.059,.044,.001),(-.058,.045,.033,-.004),
                (-.071,.028,.024,-.009),(-.09,.019,.015,-.012),(-.098,.009,.009,-.011)]
    loft(fur,[[p(rx*cos(a),y,z+rz0*sin(a)) for a in angles] for y,rx,rz0,z in sections])
    oval(cream,p(0,-.062,-.026),(.036,.04,.015),turn)
    oval(cream,p(0,-.036,-.037),(.047,.031,.02),turn)
    oval(dark,p(0,-.1,-.01),(.012,.009,.008),turn)
    for s in (-1,1):
        oval(cream,p(s*.032,-.044,-.018),(.033,.027,.018),turn @ rz(s*.49))
        for j in range(4):
            q = p(s*(.05+.002*j),-.037+j*.008,-.017)
            add_tube(cream,[(q,.012),(q+turn @ V((s*(.019-j*.0017),.015,-.006-.001*j)),.0005)],sides=5)
        mouth = [p(s*x,y,z) for x,y,z in ((0,-.098,-.021),(.012,-.093,-.023),
                 (.023,-.082,-.023),(.03,-.073,-.022))]
        add_tube(dark,[(q,.00145) for q in mouth],sides=4)
        eye = p(s*.033,-.057,.011)
        tilt = turn @ rz(s*.49) @ Matrix.Rotation(-s*.19,3,'Y')
        oval(dark,eye,(.012,.0071,.0085),tilt)
        oval(m["brass"],eye+tilt @ V((0,-.006,0)),(.0056,.002,.0052),tilt)
        oval(dark,eye+tilt @ V((0,-.0077,0)),(.004,.0016,.0051),tilt)
        oval(m["chalk"],eye+tilt @ V((-.002,-.0094,.0026)),(.0019,)*3,sub=1)
        add_tube(cream,[(p(s*.023,-.053,.021),.001),(p(s*.036,-.047,.024),.003),
                        (p(s*.046,-.039,.022),.0006)],sides=5)
        # Broad cupped pinnae with pale rims and dark umber velvet tips.
        outline = [(.021,.033),(.024,.051),(.037,.073),(.059,.097),(.081,.114),
                   (.089,.116),(.092,.106),(.089,.078),(.081,.056),(.064,.034),
                   (.046,.025),(.031,.025)]
        def ear_ring(scale, depth):
            points = []
            for x,z in outline:
                x = .056+(x-.056)*scale
                z = .061+(z-.061)*scale
                y = .29*(z-.047)+.12*(x-.048)+depth
                points.append(p(s*x,y,z))
            return points
        # A folded rim and recessed concha share their edges, with no floating inserts.
        outer = ear_ring(1,0)
        rim = ear_ring(.87,-.006)
        inner = ear_ring(.66,-.004)
        back = ear_ring(.82,.014)
        root = p(s*.053,.027,.061)
        hollow = p(s*.056,.008,.061)
        for i in range(len(outer)):
            edge = m["tire"] if 4<=i<=6 else fur
            edge.faces.new([edge.verts.new(v) for v in (back[i-1],back[i],outer[i],outer[i-1])])
            fur.faces.new([fur.verts.new(v) for v in (root,back[i],back[i-1])])
            for key,left,right in (("ivory",outer,rim),("chalk",rim,inner)):
                bm = m[key]
                bm.faces.new([bm.verts.new(v) for v in (left[i-1],left[i],right[i],right[i-1])])
            bm = m["hide"]
            bm.faces.new([bm.verts.new(v) for v in (inner[i-1],inner[i],hollow)])

    # Brush curling around the nearer haunch; taper and change coat colour at the bend.
    tail = [(.092,.036,.056,.035),(.134,.017,.063,.041),(.159,-.014,.059,.042),
            (.166,-.056,.055,.045),(.15,-.094,.054,.05),(.113,-.122,.051,.051),
            (.066,-.134,.047,.046),(.025,-.13,.041,.04),(-.011,-.121,.037,.033),
            (-.041,-.109,.034,.024),(-.074,-.094,.034,.012),(-.108,-.08,.038,.001)]
    path = [(body(x,y,z),r) for x,y,z,r in tail]
    add_tube(fur,path[:9],sides=14,flute=.036)
    add_tube(cream,[(path[7][0],.033)]+path[8:],sides=14,flute=.045,cap_ends=True)
    for i in range(9):
        a = i*tau/9
        q = path[7][0]+.036*(Z*cos(a)+Y*sin(a))
        add_tube(fur,[(q,.008),(q-.044*X+.009*Y-.008*Z,.0006)],sides=5)


def lantern(m):
    brass,steel = m["brass"],m["steel"]
    glow,glass = m["glow"],m["glass"]
    # Hurricane lantern with rolled fuel reservoir, crossed wire guards and swinging bail.
    q = V((0,0,0))
    add_lathe(brass,q,Z,[(0,0),(.044,0),(.047,.006),(.045,.013),(.033,.019),
                         (.029,.027),(.036,.031),(.035,.035),(0,.035)],segs=14)
    add_lathe(glass,q,Z,[(.024,.032),(.035,.042),(.037,.061),(.03,.088),
                         (.022,.119),(.022,.135)],segs=15)
    add_cyl(steel,q+Z*.034,q+Z*.043,.015,.01,segs=9)
    add_lathe(glow,q,Z,[(.009,.043),(.014,.051),(.013,.064),(.006,.078),(0,.105)],segs=12)
    add_lathe(steel,q,Z,[(.031,.119),(.036,.124),(.027,.131),(.024,.148),
                         (.031,.153),(.025,.159),(0,.163)],segs=14)
    for sign in (-1,1):
        pts = [(q+V((sign*x,0,z)),.0048) for x,z in ((.029,.013),(.049,.033),(.044,.083),
                (.037,.126),(.03,.139),(.02,.14))]
        add_tube(brass,pts,sides=6)
        add_tube(steel,[(q+V((sign*x,-y,z)),.0018) for x,y,z in
                        ((-.039,.004,.033),(-.022,.032,.055),(0,.035,.079),(.029,.016,.115))],sides=4)
    add_tube(steel,[(q+V((.041*cos(a),.013*sin(a),.136+.074*sin(a))),.0023)
                    for a in (i*pi/12 for i in range(13))],sides=5)


def cloche(m):
    # Glass bell jar and brass bayonet socket.
    brass,wood,glow,glass = m["brass"],m["cedar"],m["glow"],m["glass"]
    p = V((0,0,0))
    add_lathe(wood,p,Z,[(0,0),(.067,0),(.07,.015),(.063,.025),(0,.025)],segs=16)
    add_lathe(brass,p,Z,[(.052,.023),(.062,.023),(.062,.031),(.052,.031)],segs=16,closed=True)
    add_cyl(brass,p+Z*.025,p+Z*.061,.021,.018,segs=12)
    add_lathe(glow,p,Z,[(.013,.059),(.014,.078),(.023,.093),(.024,.109),
                         (.017,.123),(0,.128)],segs=12)
    add_lathe(glass,p,Z,[(.055,.03),(.055,.136),(.052,.156),(.042,.173),
                         (.028,.184),(.014,.189),(0,.19)],segs=18)


def radio(m):
    brass,steel,wood,glow = m["brass"],m["steel"],m["cedar"],m["glow"]
    rot = rz(-.265)
    def r(x,y,z):
        return rot @ V((x,y,z))
    front = rot @ -Y
    add_bevel_box(wood,r(0,0,.073),(.192,.112,.146),rot,bevel=.144,segs=3)
    add_bevel_box(m["ivory"],r(0,-.056,.074),(.167,.009,.122),rot,bevel=.36)
    for j in range(8):
        add_box(m["ink"],r(-.034,-.061,.052+j*.009),(.078,.003,.004),rot)
    d = r(.047,-.065,.089)
    add_cyl(steel,d,d+front*.004,.029,segs=16)
    add_cyl(glow,d+front*.004,d+front*.006,.022,segs=18)
    add_torus_arc(brass,d+front*.007,front,.025,.0034,segs=18,sides=5)
    add_cyl(m["ink"],d+front*.008,d+front*.008+Z*.017-X*.008,.0017,segs=4)
    for dx in (-.063,.024,.061):
        q = r(dx,-.058,.032)
        add_cyl(m["ink"],q,q+front*.016,.011,segs=10)
        add_cyl(brass,q+front*.016,q+front*.018,.007,segs=9)
    add_cyl(brass,r(0,0,.146),MAST_TIP,.0048,.003,segs=7)
    add_cyl(brass,r(0,0,.145),r(0,0,.158),.014,.011,segs=8)
    add_sphere(brass,MAST_TIP,.01)
    boom = V((.945,0,.327))
    director = V((-.327,0,.945))
    add_cyl(brass,MAST_TIP-.133*boom,MAST_TIP+.111*boom,.0034,segs=6)
    for j,offset in enumerate((-.092,-.061,-.016,.029,.065,.098)):
        d = MAST_TIP+offset*boom
        arm = director*(.061-.005*j)
        add_cyl(brass,d-arm,d+arm,.0028,segs=5)
    add_tube(brass,[(MAST_TIP-boom*(.105+.026*sin(a))+director*.083*cos(a),.0025)
                    for a in (i*pi/10 for i in range(11))],sides=5)


def bench(m):
    wood,steel = m["cedar"],m["steel"]
    rot = rz(-.32)
    def b(x,y,z):
        return rot @ V((x,y,z))
    for i in (-1,0,1):
        add_bevel_box(wood,b(0,i*.039,.099),(.313,.036,.022),rot,bevel=.12)
        for s in (-1,1):
            p = b(s*.119,i*.039,.107)
            add_cyl(steel,p,p+Z*.004,.003,segs=5)
    for s in (-1,1):
        foot = b(s*.119,0,0)
        add_bevel_box(wood,b(s*.119,0,.046),(.026,.099,.092),rot)
        add_cyl(wood,foot+.026*Z,b(s*.054,0,.093),.01,segs=5)
    add_box(wood,b(0,0,.079),(.235,.024,.025),rot)


def sketchbook(m):
    # Bound pages, a little ink sketch of the hat, and a sharpened pencil.
    wood,steel = m["cedar"],m["steel"]
    turn = rz(-.507)
    def p(x,y,z):
        return turn @ V((x,y,z))
    add_box(m["hide"],p(0,0,.004),(.181,.125,.01),turn)
    for s in (-1,1):
        page = turn @ Matrix.Rotation(-s*.075,3,"Y")
        add_bevel_box(m["chalk"],p(s*.044,0,.013),(.085,.119,.011),page)
    for i in range(7):
        add_torus_arc(steel,p(0,-.045+i*.015,.018),turn@Y,.006,.0012,segs=6,sides=3)
    add_tube(m["hide"],[(p(x,-.009+y,.0185-.075*x),.0012) for x,y in
             ((-.076,0),(-.056,.008),(-.045,.022),(-.032,.023),(-.022,.006),(-.011,0))],sides=4)
    start,end = p(.016,-.049,.023),p(.069,.057,.026)
    add_cyl(wood,start,end,.004,segs=6)
    add_cyl(m["ink"],start.lerp(end,-.095),start,.00035,.004,segs=6)


def talus(m):
    """Bedded basalt slabs at the foot of the scarp, with local face projection."""
    bm = m["slate"]
    uv = bm.loops.layers.uv.new("UVMap")
    for i in range(34):
        a = tau*(i+rng.uniform(-.34,.34))/34
        r = rng.uniform(.681,.754)
        # Embed the base in sediment. Projecting each block onto the steep
        # wall instead would leave isolated outcrops high above the grass.
        center = V((.456*r*cos(a),.388*r*sin(a),FLOOR))
        size = rng.uniform(.032,.059) if i%2==0 else rng.uniform(.013,.028)
        first = len(bm.faces)
        add_rock(bm,center,size*.79,size*1.58,size*rng.uniform(.68,1.61),rng,
                 subdiv=2 if i%2==0 else 1,rot=rz(a+.18))
        for face in list(bm.faces)[first:]:
            face.normal_update()
            axis = max(range(3),key=lambda k:abs(face.normal[k]))
            for loop in face.loops:
                p = (loop.vert.co-center)/size
                s,t = (p.y,p.z) if axis==0 else (p.x,p.z if axis==1 else p.y)
                loop[uv].uv = (.44*tanh(s*.97),.44*tanh(t*.94))
    bm.normal_update()
    for edge in bm.edges:
        if edge.calc_face_angle(0)>.86:
            edge.smooth = False


def meadow(m):
    """Windblown remnants at the foot of the scarp, below the skyline."""
    roots = []
    for _ in range(145):
        a = rng.uniform(0,tau)
        r = rng.uniform(.47,.716)
        x,y = .456*r*cos(a), .388*r*sin(a)
        if (-.24<x<.27 and -.216<y<.117) or (-.27<x<.047 and y<.183):
            continue
        roots.append((x,y))
    # Low clumps around the bench and lamp, leaving paws, pages and dial clear.
    for cx,cy in ((-.226,-.105),(-.182,-.162),(-.089,-.168),(-.04,-.144),
                  (.131,-.169),(.238,-.053),(.215,.041),(.093,.108)):
        for _ in range(4):
            roots.append((cx+rng.uniform(-.013,.013),cy+rng.uniform(-.006,.006)))
    for i,(x,y) in enumerate(roots):
        root = m.ground(x,y)-.003*Z
        n = rng.uniform(0,tau)
        height = rng.uniform(.016,.056)*(.40 if y<-.05 else 1)
        mat = m[rng.choice(("olive","olive","straw"))]
        along = V((cos(n),sin(n),0))
        if i%12==0:
            add_tapered_tuft(mat,root,Z,along,height,.0016,.008,blades=4,segs=2)
        for blade in range(13):
            theta = rng.uniform(0,tau)
            out = V((cos(theta),sin(theta),0))
            side = Z.cross(out)*rng.uniform(.0006,.00135)
            base = root + out*rng.uniform(0,.006)
            h = height*rng.uniform(.46,1.13)
            tip = base+h*(Z+out*rng.uniform(.12,.88))+.003*X
            if blade>=3:
                mat.faces.new([mat.verts.new(p) for p in (base-side,base+side,tip)])
                continue
            mid = base.lerp(tip,.5)+.18*h*Z
            a,b,c,d,e = [mat.verts.new(p) for p in (base-side,base+side,mid+side*.61,
                                                     mid-side*.61,tip)]
            mat.faces.new([a,b,c,d])
            mat.faces.new([d,c,e])
    for i in range(54):
        x,y = rng.uniform(-.347,.347),rng.uniform(-.283,.283)
        if (abs(x)<.26 and -.163<y<.13) or (x/.32)**2+(y/.265)**2>1:
            continue
        r = rng.uniform(.003,.014)
        add_rock(m["ash"],m.ground(x,y),r,r*.76,r*.62,rng,subdiv=1,rot=rz(i))


def wind_marker(camp):
    """One baked atlas for the scarf's woven selvedge and the meadow's luminous tips.

    The six strips share their end profiles. Each origin is the next cloth hinge,
    so the ECS can animate a travelling wave without a second copy of the mesh.
    """
    row, col = np.mgrid[:128, :256].astype("f")
    weave = np.sin(col*pi*.5) * np.cos(row*pi*.5) + .5*np.sin((row+col)*.77)
    seam = (np.abs(row-10) < 1.6) | (np.abs(row-118) < 1.6) | (np.abs(col-174) < 3)
    gold = np.array([245, 167, 49]) + weave[..., None]*11 - seam[..., None]*[69, 95, 25]
    fire = np.clip(1-row/128, 0, 1)**2
    blue = np.array([12, 37, 69]) + fire[..., None]*[85, 167, 184]
    cloth = (col < 192)[..., None]
    rough = .79 - weave*.052
    dn, du = np.gradient(weave*.17)
    normal = np.dstack((-du, dn, np.ones_like(du)))
    normal /= np.linalg.norm(normal, axis=-1, keepdims=True)
    mat = make_planet_material(
        "Embroidered wool and star grass", "ShadowWeave", np.where(cloth, gold, blue),
        rough, (normal+1)*127.5, ao=.95+weave*.025,
        emissive=np.where(cloth, gold*.39, blue*fire[..., None]),
        emissive_strength=1.24, albedo_jpg=False, emissive_jpg=False,
    )
    mat.use_backface_culling = False

    def patch(bm, pts, uvs):
        uv = bm.loops.layers.uv.get("UVMap") or bm.loops.layers.uv.new("UVMap")
        face = bm.faces.new([bm.verts.new(p) for p in pts])
        for loop, coord in zip(face.loops, uvs):
            loop[uv].uv = coord

    # A worn radio stake set behind the resting fox, leaving the flight path clear.
    base = camp.ground(.062, -.026)
    knot = base + Z*.132
    add_cyl(camp["cedar"], base-.01*Z, knot+.009*Z, .0038, .0027, segs=10)
    add_sphere(camp["brass"], knot+.011*Z, .0047, subdiv=2)
    for h in (.005, .036, .122, .135):
        add_cyl(camp["brass"], base+h*Z, base+(h+.003)*Z, .0041, segs=10)
    print(f"[B-613] glTF scarf knot = {knot.x:.5f}, {knot.z:.5f}, {-knot.y:.5f}")

    def point(t, s):
        # A draped catenary with oblique folds. The last 9% separates into fringes.
        width = .003+.009*min(1, 9*t)
        return knot + V((.156*t, .018*sin(t*7.8) + .003*cos(s*pi+t*11),
                         -.037*t - .014*sin(t*6.1) + s*width))

    parent, prev = None, knot
    for i in range(6):
        mesh = bmesh.new()
        start = point(i/6, 0)
        strips = 12 if i == 5 else 6
        for j in range(4):
            for k in range(strips):
                t, s = (i+j/4)/6, k/strips
                b = t + 1/24
                end = s + 1/strips
                if i == 5 and j >= 2:
                    end -= .028
                    if j == 3:
                        b -= .019*(1+sin(k*4.1))
                coords = [(t,s), (b,s), (b,end), (t,end)]
                patch(mesh, [point(u, 2*v-1)-start for u,v in coords],
                      [(.015+.7*u, .035+.93*v) for u,v in coords])
        ob = link_mesh(f"Scarf{i}", mesh, mat, smooth=False)
        ob.parent = parent
        ob.location = start if parent is None else start-prev
        parent, prev = ob, start

    blades = bmesh.new()
    scatter = random.Random(331)
    for i in range(72):
        a = tau*i/72
        x = .246*cos(a) + scatter.uniform(-.017,.018)
        y = .178*sin(a) + scatter.uniform(-.016,.016)
        foot = camp.ground(x,y) - .002*Z
        for j in range(8):
            turn = tau*j/8 + i
            u = V((cos(turn),sin(turn),0))
            v = Z.cross(u)*.0012
            blade = foot + u*scatter.uniform(.0,.008)
            h = scatter.uniform(.012,.047)
            mid, tip = blade+h*(Z*.55+u*.22), blade+h*(Z+u*.59)
            patch(blades, [blade-v, blade+v, mid+v*.7, mid-v*.7],
                  [(.80,.02),(.96,.02),(.96,.45),(.80,.45)])
            patch(blades, [mid-v*.7, mid+v*.7, tip], [(.80,.45),(.96,.45),(.88,.99)])
    link_mesh("BlueGrass", blades, mat)


def build():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    rock,tree = hull()
    camp = Camp(tree)
    relief_and_tusk(camp)
    camp.place(biplane, -.117, .074, PLANE_SCALE)
    camp.place(fox, .070, -.091, FOX_SCALE)
    camp.place(lantern, LAMP.x, LAMP.y, .40)
    camp.place(cloche, .230, -.013, .42)
    radio_pose = camp.place(radio, .144, .056, .40)
    camp.place(bench, -.142, -.109, .41)
    camp.place(sketchbook, .198, -.096, .42)
    # Keep the wave effect in Kotlin. Print the exact Y-up feed point from
    # the same transform as the actual mast and its centre fitting.
    tip = radio_pose @ MAST_TIP
    print(f"[B-613] glTF radioOrigin = Vec({tip.x:.7f}, {tip.z:.7f}, {-tip.y:.7f})")
    meadow(camp)
    talus(camp)
    wind_marker(camp)
    camp.finish()
    link_mesh("B-613",rock,bake_rock(rock))
    export_glb("PlanetShadow")


@bpy.app.handlers.persistent
def discovery_lights(scene):
    """The ship's beam is for the close camera only, after the GLB re-import."""
    if Path(scene.render.filepath).stem != "PlanetShadow_surface":
        return
    lamp = bpy.data.lights.new("Ship headlight", type="SPOT")
    lamp.energy, lamp.color = 39, (1,.91,.77)
    lamp.spot_size, lamp.spot_blend, lamp.shadow_soft_size = .965, .88, .048
    beam = bpy.data.objects.new(lamp.name, lamp)
    scene.collection.objects.link(beam)
    beam.location = (.284,-.395,1.235)
    beam.rotation_euler = (V((.006,-.013,FLOOR))-beam.location).to_track_quat("-Z","Y").to_euler()
    # Cool bounce from the upper lip, opposite the brass and warm lamp mantle.
    rim = scene.objects["SkyRim"]
    rim.location = (-.33,.315,1.35)
    rim.rotation_euler = (V((0,0,FLOOR))-rim.location).to_track_quat("-Z","Y").to_euler()
    rim.data.energy, rim.data.size = 4.3, .38
    ember = bpy.data.lights.new("Lantern bounce", type="POINT")
    ember.energy, ember.color, ember.shadow_soft_size = .085, (1,.322,.058), .015
    wick = bpy.data.objects.new(ember.name, ember)
    scene.collection.objects.link(wick)
    wick.location = LAMP+Z*.026


def preview():
    # The shared preview resets Blender before loading the delivery asset.
    # Scope this persistent handler to that one pair of renders.
    bpy.app.handlers.render_pre.append(discovery_lights)
    try:
        render_dual_preview(
            "PlanetShadow",
            sphere_cam=((.078,-5.65,3.28),(0,0,.095),53),
            surface_cam=((.028,-.350,.876),(-.006,-.018,.66),23),
            sun_key=((3.85,1.16,3.14),(0,0,.22),112,(.74,.79,1),1.42),
            sky_rim=((-2.9,2.6,2.64),(0,0,.34),151,(.392,.537,1),2.75),
            extra_lights=[((-1.9,-3.8,2.55),(0,0,.51),19,(.731,.798,1),3.4)],
            samples=24,
        )
    finally:
        bpy.app.handlers.render_pre.remove(discovery_lights)


if "--review" not in sys.argv:
    build()
if "--build-only" not in sys.argv:
    preview()
