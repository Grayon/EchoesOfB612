"""SUN-44. The open sightline is Blender -Y (glTF +Z), the berth is aft.
Run with Blender in background mode. --build-only skips the GLB round trip,
--review renders the current shipping file without rebuilding it.
"""
import math
import random
import sys
from math import cos, pi, sin, tau
from pathlib import Path

import bmesh
import bpy
import numpy as np
from mathutils import Matrix

sys.path.insert(0, str(Path(__file__).resolve().parent))
from common import (
    V, X, Y, Z, add_box, add_bevel_box, add_brass_telescope, add_cyl,
    add_glass_mat, add_lathe, add_rock, add_sphere, add_torus_arc, add_tube,
    export_glb, fbm3, link_mesh, make_planet_material, render_dual_preview,
    ridged3, save_png, textured_prop_mat, value_noise3,
)

rng = random.Random(61207)
SUN = -Y
PAD = V((.035, 1.715, 0))
PAD_R = .685
APOTHEM = PAD_R * cos(pi / 8)
PLANKS = 30
PITCH = 1.53 / PLANKS
DESIGN_RADIUS_M = 6.2


def rz(a):
    return Matrix.Rotation(a, 3, 'Z')


def bake_basalt():
    """Cold clinker with soot in the fissures. No emissive seams on the keel."""
    n = 384
    v, u = np.mgrid[:n, :n].astype('f') * (tau / n)
    x, y, z = (2 + .72*np.cos(v))*np.cos(u), (2 + .72*np.cos(v))*np.sin(u), .72*np.sin(v)
    ash = fbm3(x, y, z, 2.3, 5, seed=70)
    crust = ridged3(x, y, z, 3.6, 4, seed=155)
    fine = value_noise3(x*35, y*35, z*35, 412)
    seam = np.exp(-np.abs(ash + .068*fine)*38)
    cavity = np.clip(.85*seam + .42*crust + .25*np.maximum(-fine, 0), 0, 1)
    color = np.array([40, 39, 41]) * (1.08 + .78*ash + .29*fine - .69*cavity)[..., None]
    color += (crust*(1-seam))[..., None] * [11, 6, 3]
    h = .62*ash - .44*seam + .71*crust + .17*fine
    dy, dx = [np.roll(h, -1, i)-np.roll(h, 1, i) for i in (0, 1)]
    norm = np.dstack((-dx, dy, np.full_like(h, .55)))
    norm /= np.linalg.norm(norm, axis=2, keepdims=True)
    return make_planet_material("Station clinker", "StationSun", color, .84+.08*cavity,
                                (1+norm)*127.5, ao=1-.77*cavity)


# One small sheet for the dial, the record, the hawser and the enamels.
# Regions in top-left pixel coordinates. Inset solid swatches survive mipmapping.
SHEET = {"dial": (0, 0, 384, 384), "lp": (384, 0, 128, 128),
         "rope": (384, 128, 128, 128), "black": (384, 256, 32, 64),
         "bronze": (416, 256, 32, 64),
         "milk": (448, 256, 64, 64), "paint": (384, 320, 64, 64),
         "coffee": (448, 320, 64, 64)}


def dial_sheet():
    """Rasterize a serif chapter ring and spade hands at sunset, 18:44."""
    color = np.zeros((384, 512, 3), 'f')
    rough = np.full(color.shape[:2], .46, 'f')
    metal = np.zeros_like(rough)
    relief = np.zeros_like(rough)
    v, u = np.mgrid[:384, :384].astype('f')
    x, y = (u-191.5)/191, (191.5-v)/191
    r, a = np.hypot(x, y), np.arctan2(x, y)
    dial = color[:, :384]
    stain = fbm3(x, y, r, 3, 4, seed=44)
    dial[:] = (1-.21*r**4+.14*stain)[..., None]*[204, 173, 120]
    ink = (33, 19, 16)
    for radius, width in ((.966,.012),(.89,.005),(.595,.009),(.571,.004),(.125,.008)):
        dial[np.abs(r-radius) < width] = (107, 62, 26)
    minute = (np.abs(np.sin(30*a)) < .16) & (r>.91) & (r<.96)
    dial[minute | ((np.abs(np.sin(6*a)) < .093) & (r>.90) & (r<.97))] = ink

    def stroke(dx, dy, p, q, width, pigment=ink):
        vx, vy = q[0]-p[0], q[1]-p[1]
        t = np.clip(((dx-p[0])*vx+(dy-p[1])*vy)/(vx*vx+vy*vy), 0, 1)
        dial[(dx-p[0]-t*vx)**2+(dy-p[1]-t*vy)**2 < width**2] = pigment

    for k, digits in enumerate(("XII", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI")):
        th = k*pi/6
        dx, dy = x*cos(th)-y*sin(th), x*sin(th)+y*cos(th)-.742
        widths = [.055 if c=="I" else .108 for c in digits]
        left = -sum(widths)/2
        for c, width in zip(digits, widths):
            mid = left + width/2
            d = 0 if c=="I" else .042
            low = mid + (d if c=="X" else 0)
            stroke(dx, dy, (mid-d, .095), (low, -.095), .012)
            if d:
                stroke(dx, dy, (mid+d, .095), (mid-d if c=="X" else mid, -.095), .007)
            for h in (-.095, .095):
                span = .019 + (0 if h<0 and c=="V" else d)
                stroke(dx, dy, (mid-span, h), (mid+span, h), .007)
            left += width
    for th, length, w in ((tau*(6+44/60)/12, .54, .032), (tau*44/60, .842, .018)):
        dx, dy = x*cos(th)-y*sin(th), x*sin(th)+y*cos(th)
        stroke(dx, dy, (0, -.15), (0, length), w)
        dial[np.abs(dx)*1.9 + np.abs(dy-length*.73) < w*3.8] = ink
    dial[r < .062] = (135, 70, 26)
    relief[:, :384] = (dial[..., 0]<110)*.065

    j, i = np.mgrid[:128, :128].astype('f')/128
    rad = np.hypot(i-.5, j-.5)*2
    grooves = .5 + .5*np.sin(rad*152)
    lp = color[:128, 384:]
    lp[:] = (12+grooves[..., None]*21)*[.96, .96, 1]
    lp[rad < .38] = (166, 59, 26)
    lp[np.abs(rad-.32)<.014] = (244, 179, 102)
    rough[:128, 384:] = .16 + grooves*.25
    relief[:128, 384:] = grooves*.055
    twist = (.5+.5*np.cos(tau*(i*7+j*3)))**3
    color[128:256, 384:] = (1-.46*twist+.09*np.sin(tau*(i*28+j*12)))[..., None]*[99, 81, 59]
    relief[128:256, 384:] = -.46*twist
    rough[128:256, 384:] = .91
    for key, rgb, gloss in (("black",(18,19,23),.24), ("milk",(251,239,215),.16),
                            ("bronze",(102,72,42),.52),
                            ("paint",(134,107,66),.81), ("coffee",(47,20,9),.13)):
        l, t, w, h = SHEET[key]
        color[t:t+h, l:l+w] = rgb
        rough[t:t+h, l:l+w] = gloss
    # Pitted bronze flake stencil. Keep the H legible without a luminous perimeter.
    chip = np.clip(.78+stain[:64,:64]+.19*np.sin(v[:64,:64]*2.7), .22, 1)
    color[320:,384:448] *= chip[...,None]
    metal[320:,384:448] = .33*chip
    relief[320:,384:448] = .12*chip
    metal[256:320,416:448] = .76
    # Subtle warm interior backlight on the grandfather clock face only.
    emissive = np.zeros_like(color)
    emissive[:, :384] = color[:, :384] * np.array([.56, .45, .28], 'f')
    dy, dx = np.gradient(relief)
    normal = np.dstack((-dx, dy, np.ones_like(dx)))
    normal /= np.linalg.norm(normal, axis=2, keepdims=True)
    return make_planet_material("Station inlays", "StationInlays", color, rough,
                                (normal+1)*127.5, metallic=metal, emissive=emissive,
                                emissive_strength=.68, albedo_jpg=False)


def weathered_finish(mat):
    """Keep even the worn fibres and scuffs matte. Preserve the shared AO and metal channels."""
    shader = mat.node_tree.nodes["Principled BSDF"]
    split = shader.inputs["Roughness"].links[0].from_node
    orm = split.inputs["Color"].links[0].from_node.image
    width, height = orm.size
    rgba = np.empty((height,width,4), 'f')
    orm.pixels.foreach_get(rgba.ravel())
    rgb = np.rint(rgba[::-1,:,:3]*255)
    rgb[...,1] = np.clip(rgb[...,1],184,236)
    save_png(Path(orm.filepath),rgb)
    orm.reload()


def materials():
    mats = {"basalt": bake_basalt(), "inlay": dial_sheet(),
            "glass": add_glass_mat("Station crystal", (.62,.69,.72), rough=.14, alpha=.038)}
    for key, base, wear, rough, metal, grain, size, seed in (
        ("pine", (.295,.213,.149), (.099,.074,.062), .838, 0, "wood", 448, 701),
        ("walnut", (.419,.235,.141), (.151,.075,.055), .52, 0, "wood", 208, 717),
        ("iron", (.093,.103,.121), (.324,.206,.119), .826, .59, "metal", 256, 737),
        ("brass", (.825,.602,.298), (.371,.244,.131), .34, .86, "metal", 192, 740),
        ("steel", (.238,.241,.25), (.121,.126,.146), .822, .46, "metal", 224, 820),
    ):
        name = "Station"+key.title()
        mats[key] = textured_prop_mat(name, name, base, wear, rough, metal, grain, size, seed)
        if key in ("pine","iron","steel"):
            weathered_finish(mats[key])
    mats["brass"].use_backface_culling = False
    # The scorched fibres no longer carry the varnish on the cabinetwork.
    mats["pine"].node_tree.nodes["Principled BSDF"].inputs["Specular IOR Level"].default_value = .18
    return mats


class Batch:
    """Join by finish. Keep precision UVs for tiny printed parts in the shared sheet."""
    def __init__(self):
        self.meshes = {}
        self.parts = []

    def __getitem__(self, key):
        if key not in self.meshes:
            self.meshes[key] = bmesh.new()
            self.parts.append((key, self.meshes[key]))
        return self.meshes[key]

    def place(self, draw, x, y, height, base=0):
        """Fit the assembled prop, including its fittings, from foot to crown in R."""
        prop = Batch()
        draw(prop)
        z = [v.co.z for _, bm in prop.parts for v in bm.verts]
        scale = height / (max(z)-min(z))
        transform = Matrix.Translation((x, y, base-min(z)*scale)) @ Matrix.Scale(scale, 4)
        for key, bm in prop.parts:
            bm.transform(transform)
            self.parts.append((key, bm))
        print(f"[SUN-44] {draw.__name__} height={height:.3f}R ({height*DESIGN_RADIUS_M:.3f} m at design scale)")

    def finish(self):
        mats = materials()
        groups = {}
        for key, bm in self.parts:
            mat_key = key.split('_')[0]
            if key in SHEET:
                mat_key = "inlay"
                layer = bm.loops.layers.uv.verify()
                l, t, w, h = SHEET[key]
                bm.normal_update()
                center = sum((vert.co for vert in bm.verts), V()) / max(len(bm.verts), 1)
                scale = max(((v.co-center).length for v in bm.verts), default=1.)
                for face in bm.faces:
                    # Enamel, cap and backing faces still need a two-dimensional
                    # patch for tangent generation, even inside a solid swatch.
                    printed = key in ("dial", "lp", "rope") and any(
                        loop[layer].uv.length_squared > 0 for loop in face.loops)
                    axis = max(range(3), key=lambda i: abs(face.normal[i]))
                    for loop in face.loops:
                        if printed:
                            u, v = loop[layer].uv
                        elif key == "paint":
                            delta = loop.vert.co-PAD
                            # Unfold the thin vertical sides of the raised landing stencil.
                            u = .5+.74*(delta.x + face.normal.x*delta.z)
                            v = .5+.74*(delta.y + face.normal.y*delta.z)
                        else:
                            delta = (loop.vert.co-center) / max(scale, 1e-8)
                            radius = .018 if key in ("lp", "dial") else .36
                            u = .5+radius*delta[(axis+1)%3]
                            v = .5+radius*delta[(axis+2)%3]
                        loop[layer].uv = ((l+2+(w-4)*u)/512, 1-(t+2+(h-4)*(1-v))/384)
            scale = {"basalt":1.78, "pine":1.85, "brass":10.5, "iron":2.33,
                     "steel":1.6, "walnut":9.6}.get(mat_key, 1)
            ob = link_mesh("Station "+key, bm, mats[mat_key], smooth=not key.endswith("_flat"),
                           box_uv_scale=scale)
            if key == "pine_flat":
                # The deck runs fore and aft. Break up identical grain on neighbouring boards.
                uv = ob.data.uv_layers.active.data
                for face in ob.data.polygons:
                    plank = math.floor(face.center.x/PITCH+PLANKS/2)
                    for idx in face.loop_indices:
                        a, b = uv[idx].uv
                        uv[idx].uv = (b*.84 + plank*.137, a*1.61 + plank*.233)
            groups.setdefault(mat_key, []).append(ob)
        for key, objects in groups.items():
            if len(objects)>1:
                bpy.ops.object.select_all(action='DESELECT')
                for ob in objects:
                    ob.select_set(True)
                bpy.context.view_layer.objects.active = objects[0]
                bpy.ops.object.join()
                objects[0].name = "Station "+key
                objects[0].data.name = objects[0].name


def print_disc(bm, p, right, up, r, n=40):
    layer = bm.loops.layers.uv.verify()
    vertices = []
    for i in range(n):
        a = tau*i/n
        vertices.append(bm.verts.new(p+r*(right*cos(a)+up*sin(a))))
    # A lone planar n-gon has ambiguous winding after BMesh normal repair.
    # Give both prints a thin backing to preserve the outward face on PICO.
    normal = right.cross(up).normalized()
    back = [bm.verts.new(v.co-normal*.0015) for v in vertices]
    bm.faces.new(back[::-1])
    for i in range(n):
        bm.faces.new((vertices[i-1],back[i-1],back[i],vertices[i]))
    face = bm.faces.new(vertices)
    for e in face.edges:
        e.smooth = False
    for loop in face.loops:
        delta = (loop.vert.co-p)/r
        loop[layer].uv = (.5+.498*delta.dot(right), .5+.498*delta.dot(up))


def cable(bm, a, b, sag, radius, rope=False):
    """Catenary approximation. Each rope section has its own braid repeat."""
    a, b = V(a), V(b)
    steps = max(5, round((b-a).length/.085))
    path = [a.lerp(b, i/steps) - Z*(sag*4*i*(steps-i)/steps**2) for i in range(steps+1)]
    if not rope:
        add_tube(bm, [(c, radius) for c in path], sides=5)
        return
    uv = bm.loops.layers.uv.verify()
    normal = (b-a).cross(Z).normalized()
    for i, p in enumerate(path):
        d = (path[min(steps, i+1)]-path[max(0, i-1)]).normalized()
        ring = [bm.verts.new(p+radius*(cos(k*tau/6)*normal+sin(k*tau/6)*d.cross(normal))) for k in range(6)]
        if i:
            for k in range(6):
                j = (k+1)%6
                face = bm.faces.new([prev[k],prev[j],ring[j],ring[k]])
                for loop, tex in zip(face.loops, ((0,k/6),(0,(k+1)/6),(1,(k+1)/6),(1,k/6))):
                    loop[uv].uv = tex
        prev = ring


def foundation(m):
    rock, iron, brass, wood = m["basalt"], m["iron"], m["bronze"], m["pine"]
    # A large broken clast and a ledge of fractured satellites, cropped at the joists.
    verts = bmesh.ops.create_icosphere(rock, subdivisions=4, radius=1)["verts"]
    xyz = np.array([v.co[:] for v in verts], 'f').T
    crags = 1 + .27*fbm3(*xyz, 3.5, 4, seed=78) - .17*ridged3(*xyz, 5, 3, seed=84)
    for v, (x,y,z), f in zip(verts, xyz.T, crags):
        # Taper displacement toward the hidden cap to keep its triangles ordered.
        f = 1 + (f-1)*min(1, max(0, (.78-z)*2.5))
        shoulder = 1+.18*z
        v.co = (.793*x*f*shoulder+.042*z, .677*y*f*shoulder, -.301+(.224 if z>0 else .467)*z*f)
    for k in range(11):
        a = tau*k/11
        add_rock(rock, (.535*cos(a), .457*sin(a), rng.uniform(-.39,-.27)),
                 .155,.188,.173,rng,rot=rz(a))
    rock.normal_update()
    for edge in rock.edges:
        if edge.calc_face_angle(0) > 1.17:
            edge.smooth = False
    for y in (-.571, -.255, .235, .571):
        add_bevel_box(wood, (0,y,-.077), (1.555,.084,.095))
    for x in (-.678,.678):
        add_bevel_box(wood, (x,0,-.122), (.082,1.29,.078))
    for k in range(PLANKS):
        x = (k+.5-PLANKS/2)*PITCH
        add_bevel_box(m["pine_flat"], (x,0,-.021),
                      (PITCH-.00125,1.31+rng.uniform(-.009,.009),.042), bevel=.047)
        for y in (-.572,-.255,.235,.57):
            dx = .011 if k%2 else -.011
            add_cyl(iron, (x+dx,y,-.002), (x+dx,y,.00053), .0021, segs=6)
    for s in (-1,1):
        for h in (-1,1):
            a, b = V((s*.593,h*.66,-.078)), V((s*.33,h*.272,-.51))
            add_bevel_box(iron, a, (.112,.043,.122))
            for dx in (-.036,.036):
                for dz in (-.036,.036):
                    p = a + V((dx,h*.02,dz))
                    add_cyl(brass, p, p+Y*h*.009, .008, segs=6)
            add_torus_arc(iron,a-Z*.04,X,.033,.009,segs=10,sides=4)
            add_cyl(iron, a-Z*.061, b, .008, segs=6)
            add_cyl(brass, a.lerp(b,.19)-Z*.05, a.lerp(b,.32)-Z*.04, .017, segs=8)
            cable(iron, a-Z*.027, (s*.174,h*.535,-.207), .28 if s==h else .192,.006)
            add_cyl(iron, (s*.697,h*.42,-.114), b, .026,.018,segs=6)
        # Side straps wrap under the outriggers. Terminate the hanging
        # service line at a ferrule on each end rather than in empty space.
        ends = []
        for h in (-1,1):
            center = V((s*.745,h*.431,-.087))
            add_bevel_box(iron,center,(.065,.093,.142))
            for height in (-.044,.044):
                p = center+Z*height+X*(s*.032)
                add_cyl(brass,p,p+X*s*.009,.01,segs=6)
            ends.append(center+X*(s*.022)-Z*.071)
            add_cyl(brass,ends[-1],ends[-1]-Z*.039,.016,.011,segs=7)
        cable(iron,ends[0]-Z*.036,ends[1]-Z*.036,.239,.0065)
    for y in (-.36,-.235):
        add_tube(iron, [(V(p),.0085) for p in ((.679,y,-.061),(.789,y,-.061),
                                                 (.806,y,-.094),(.806,y,-.575))], sides=6)
    for k in range(6):
        z = -.122-.082*k
        add_cyl(iron, (.806,-.36,z),(.806,-.235,z), .006,segs=6)


def bulwarks(m):
    iron, brass = m["iron"], m["bronze"]
    # Rolled steel end panels. Leave a broad central opening on both rail runs.
    for sx in (-1,1):
        for sy in (-1,1):
            c = V((sx*.49,sy*.372,0))
            arc = [V((sx*cos(i*pi/18),sy*sin(i*pi/18),0)) for i in range(10)]
            top = .171 if sy>0 else .149
            for i, radial in enumerate(arc):
                h = top - (.035 if i==0 else 0)
                row = [iron.verts.new(c+r*radial+Z*z) for r,z in
                       ((.209,0),(.228,0),(.228,h),(.209,h))]
                if i:
                    for k in range(4):
                        iron.faces.new((prev[k-1],prev[k],row[k],row[k-1]))
                if i in (0,9):
                    iron.faces.new(row)
                if i in (1,3,6,8):
                    for z in (.032,h-.033):
                        p = c+radial*.229+Z*z
                        add_cyl(brass,p-radial*.023,p+.005*radial,.0065,segs=6)
                prev = row
            add_tube(brass, [(c+.219*d+Z*(top-(.035 if i==0 else 0)),.006)
                             for i,d in enumerate(arc)], sides=6, cap_ends=True)
    for a,b in (((-.486,-.59),(.486,-.59)), ((-.708,-.366),(-.708,.366)),
                ((.708,-.366),(.708,.366)), ((-.486,.59),(-.188,.59)), ((.486,.59),(.262,.59))):
        for x,y in (a,b):
            p = V((x,y,0))
            add_lathe(iron,p,Z,[(.019,0),(.019,.009),(.009,.016),(.006,.147),(.010,.15)],segs=8)
            add_sphere(brass,p+Z*.153,.011,subdiv=1)
        cable(m["rope"], (*a,.143),(*b,.143), math.dist(a,b)*.052,.0046,True)


def berth(m):
    steel, iron, paint = m["steel"], m["iron"], m["paint"]
    gap = PAD.y - APOTHEM - .655
    for i in range(7):
        add_bevel_box(m["pine"],(PAD.x,.655+(i+.5)*gap/7,-.018),(.414,gap/7-.003,.036))
    for dx in (-.207,.207):
        add_box(iron,(PAD.x+dx,.655+gap/2,-.026),(.026,gap+.084,.062))
        # Tie both bridge struts into the central conical footing.
        start = V((PAD.x+dx,.58,-.091))
        end = PAD+V((dx*.46,-.112,-.213))
        add_cyl(iron,start,end,.019,segs=8)
        add_cyl(iron,start.lerp(end,.49),(PAD.x+dx,.845,-.046),.012,segs=7)
        add_cyl(m["bronze"],start.lerp(end,.42),start.lerp(end,.54),.023,segs=8)
    # Flat edge at the bridge. Revolve a stepped pad, then rotate the octagon half a segment.
    pad = m["steel_pad"]
    add_lathe(pad, PAD, Z, [(0,-.09),(.61,-.09),(.685,-.052),(.685,-.012),
                            (.669,0),(0,0)],segs=8)
    for v in pad.verts:
        v.co = PAD + rz(pi/8) @ (v.co-PAD)
    # Interrupted perimeter paint in the lane between the discs and the fasteners.
    for k in range(8):
        turn = rz(k*tau/8)
        edge = PAD + (APOTHEM-.068)*(turn@X)
        add_box(paint,edge+Z*.0015,(.011,.392,.002),turn)
        tip = edge + (turn@Y)*.222
        add_cyl(iron,tip,tip+Z*.009,.016,segs=8)
        add_cyl(m["bronze"],tip+.009*Z,tip+.016*Z,.011,.008,segs=8)
    add_cyl(iron,PAD-Z*.262,PAD-Z*.075,.16,.34,segs=8)
    add_lathe(paint,PAD,Z,[(.306,.0015),(.332,.0015),(.332,.003),(.306,.003)],segs=40,closed=True)
    for dx in (-.104,.104):
        add_box(paint,PAD+V((dx,0,.002)),(.055,.353,.003))
    add_box(paint,PAD+Z*.002,(.154,.06,.003))
    for k in range(8):
        rot = rz(k*pi/4)
        out, tangent = rot @ X, rot @ Y
        edge = PAD + out*APOTHEM
        add_box(iron,edge-Z*.046,(.021,.51,.027),rot)
        for offset in (-.19,0,.19):
            loc = edge+offset*tangent-.033*out
            add_cyl(steel, loc-Z*.002,loc+Z*.008,.012,segs=6)
        add_cyl(iron,PAD+.124*out-Z*.239,edge-.055*out-Z*.061,.018,segs=6)
        if k==6:
            continue
        tip = edge+.215*out-Z*.049
        for offset in (-.231,.231):
            add_cyl(steel,edge+offset*tangent-Z*.013,tip+offset*tangent,.0095,segs=6)
        for i in range(5):
            p = edge.lerp(tip,i/4)-Z*.013
            add_box(steel,p,(.007,.46,.008),rot)
        for i in range(-6,7):
            p = (edge+tip)/2+tangent*i*.034-Z*.013
            add_box(iron,p,(.219,.006,.007),rot @ Matrix.Rotation(.166,3,'Y'))
        if k%2==0:
            cable(iron,edge-Z*.052,PAD+out*.114-Z*.232,.275,.0065)


def chair(m):
    # The back slopes aft. Both the chair and the objective look down the -Y sightline.
    wood = m["walnut"]
    turn = rz(-.094)
    def pt(x,y,z):
        return turn @ V((x,y,z))
    for i in (-1,0,1):
        add_bevel_box(wood,pt(0,i*.064,.156),(.20,.063,.027),turn,bevel=.15)
    for side in (-1,1):
        x = side*.081
        for y in (-.073,.073):
            add_cyl(wood,pt(x*1.11,y*1.19,0),pt(x,y,.151),.009,.014,segs=7)
        add_cyl(wood,pt(x*1.06,-.081,.056),pt(x*1.06,.081,.056),.007,segs=6)
        add_cyl(wood,pt(x,.074,.15),pt(x,.117,.418),.012,.0095,segs=8)
        add_sphere(wood,pt(x,.117,.418),.012,subdiv=1)
    add_cyl(wood,pt(-.088,-.081,.061),pt(.088,-.081,.061),.007,segs=6)
    add_bevel_box(wood,pt(0,.112,.387),(.174,.023,.047),turn,bevel=.19)
    for i in range(-2,3):
        x = i*.026
        add_tube(wood, [(pt(x,.077,.163),.006),(pt(x,.09,.235),.0046),
                        (pt(x*1.04,.105,.336),.007),(pt(x*1.04,.11,.374),.005)],sides=6)


def telescope(m):
    brass, iron, wood = m["brass"], m["iron"], m["walnut"]
    foot = V((0,0,0))
    rot, s, elev = rz(-pi/2), .593, .245
    add_brass_telescope(brass,wood,foot,rot,s,elev)
    axis, up = SUN*cos(elev)+Z*sin(elev), Z*cos(elev)-SUN*sin(elev)
    mount = foot+Z*(.68*s)
    for d,r in ((-.34,.027),(-.21,.045),(.172,.056),(.482,.068)):
        p = mount+axis*d*s
        add_cyl(iron,p,p+axis*.014,r*s,segs=14)
    p = mount+axis*.52*s
    add_cyl(m["black"],p,p+axis*.003,.032,segs=20)
    add_torus_arc(brass,p,axis,.036,.004,segs=20,sides=5)
    pivot = mount-Z*.041
    add_cyl(brass,pivot-.039*X,pivot+.039*X,.012,segs=10)
    add_cyl(iron,pivot+.03*X,pivot+.043*X,.017,segs=10)
    add_cyl(brass,pivot+.041*X,pivot+.055*X,.007,segs=8)
    add_tube(brass,[(pivot+.035*X,.004),(pivot+.048*X+.028*Y,.004),
                    (pivot+.048*X+.064*Y,.004)],sides=6)
    add_cyl(m["walnut"],pivot+.048*X+.061*Y,pivot+.048*X+.085*Y,.006,.01,segs=8)
    for d in (-.122,.078):
        p = mount+axis*d*s
        add_cyl(brass,p,p+up*.052,.004,segs=7)
    for k in range(3):
        a = k*tau/3+.3
        p = foot+rot @ V((cos(a)*.28*s,sin(a)*.28*s,-.02*s))
        q = foot+Z*(.58*s)
        add_cyl(brass,p.lerp(q,.39),p.lerp(q,.455),.012,segs=7)
        add_cyl(iron,p.lerp(q,.41),foot+.19*Z,.0035,segs=5)


def regulator(m):
    wood, gild = m["walnut"], m["brass"]
    rot = rz(.89)
    front, right = rot @ SUN, rot @ X
    def p(x,y,z):
        return rot @ V((x,y,z))
    def case(z,w,d,h,offset=0):
        add_bevel_box(wood,p(0,offset,z),(w,d,h),rot,bevel=.13)
    case(.082,.211,.153,.134)
    case(.021,.242,.181,.031)
    case(.152,.23,.178,.025)
    case(.343,.192,.087,.37,.022)
    case(.535,.232,.168,.025)
    case(.636,.215,.144,.182)
    case(.735,.247,.181,.027)
    add_box(m["black"],p(0,-.024,.341),(.15,.007,.362),rot)
    add_bevel_box(wood,p(0,-.078,.083),(.162,.013,.087),rot)
    for s in (-1,1):
        add_bevel_box(wood,p(s*.083,-.05,.343),(.026,.057,.364),rot)
        add_cyl(gild,p(s*.096,-.074,.545),p(s*.096,-.074,.724),.006,segs=7)
        add_cyl(gild,p(s*.045,-.045,.522),p(s*.045,-.045,.396),.002,segs=5)
        add_lathe(gild,p(s*.045,-.045,.396),Z,[(0,-.036),(.011,-.036),(.011,.043),(.007,.051),(0,.051)],segs=9)
    add_cyl(gild,p(0,-.05,.52),p(0,-.05,.246),.004,segs=6)
    add_lathe(gild,p(0,-.048,.252),front,[(0,0),(.033,0),(.037,.007),(.034,.011),(0,.017)],segs=18)
    add_box(m["glass"],p(0,-.071,.342),(.146,.002,.36),rot)
    for s in (-1,1):
        add_cyl(gild,p(s*.07,-.075,.164),p(s*.07,-.075,.518),.0023,segs=6)
        for h in (.187,.49):
            add_cyl(gild,p(s*.081,-.082,h),p(s*.081,-.082,h+.022),.004,segs=6)
    add_sphere(gild,p(.077,-.084,.331),.006,subdiv=2)
    face = p(0,-.075,.636)
    print_disc(m["dial"],face,right,Z,.084)
    add_torus_arc(gild,face,front,.084,.0055,segs=32,sides=6)
    add_sphere(gild,face+front*.003,.006,subdiv=2)
    # A raised arched hood, ogee shoulders and turned acorn finial.
    add_lathe(wood,p(0,.059,.721),front,[(0,0),(.083,0),(.083,.118),(0,.118)],segs=24)
    curve = [(-.122,.752),(-.094,.756),(-.072,.774),(-.052,.799),(-.026,.814),
             (0,.818),(.026,.814),(.052,.799),(.072,.774),(.094,.756),(.122,.752)]
    for y,r in ((-.079,.012),(.055,.009)):
        add_tube(wood,[(p(x,y,z),r) for x,z in curve],sides=7,cap_ends=True)
    add_tube(gild,[(p(x,-.088,z-.003),.003) for x,z in curve],sides=5)
    add_lathe(gild,p(0,-.025,.804),Z,[(.013,0),(.006,.015),(.014,.026),(.009,.035),(0,.056)],segs=9)

    medallion = p(0,-.061,.773)
    add_cyl(gild,medallion,medallion+front*.005,.015,segs=14)
    for i in range(9):
        ray = right*cos(pi*i/8)+Z*sin(pi*i/8)
        add_cyl(gild,medallion+.019*ray,medallion+.032*ray,.002,.0006,segs=5)


def yagi(m):
    gild, mast = m["brass"], V((0,0,0))
    add_lathe(gild,mast,Z,[(.066,0),(.068,.013),(.042,.025),(.023,.053),(.017,.165),
                            (.024,.172),(.01,.184),(.006,.778)],segs=10)
    axis = V((.35,.937,0))
    hub = mast+.77*Z
    add_cyl(gild,hub-axis*.207,hub+axis*.166,.005,segs=6)
    for i,d in enumerate((-.192,-.132,-.077,-.028,.041,.078,.148)):
        q = hub+axis*d
        length = .09-.006*i
        add_cyl(gild,q-Z*length,q+Z*length,.0032,segs=5)
    for h in (.186,.49,.77):
        add_cyl(gild,mast+Z*(h-.012),mast+Z*(h+.012),.015,segs=8)
    add_tube(m["black"],[(mast+axis*d+Z*z,.0034) for d,z in
                          ((.072,.77),(.086,.691),(.046,.613),(0,.49),(.048,.302),(.018,.177))],sides=5)


def gramophone(m):
    wood, gold = m["walnut"], m["brass"]
    turn = rz(.406)
    def p(x,y,z):
        return turn @ V((x,y,z))
    for z, width, height in ((.12,.246,.24),(.235,.275,.025),(.256,.211,.02),
                             (.307,.19,.09),(.355,.21,.014)):
        add_bevel_box(wood,p(0,0,z),(width,width,height),turn)
    for s in (-1,1):
        add_box(wood,p(s*.098,-.125,.118),(.022,.012,.218),turn)
        add_cyl(gold,p(s*.09,-.09,.265),p(s*.09,-.09,.353),.006,segs=7)
    add_box(gold,p(0,-.096,.309),(.048,.003,.026),turn)
    add_box(m["black"],p(0,-.098,.309),(.036,.002,.015),turn)
    add_cyl(gold,p(0,0,.361),p(0,0,.37),.087,segs=24)
    add_cyl(m["black"],p(0,0,.369),p(0,0,.375),.085,segs=28)
    print_disc(m["lp"],p(0,0,.376),turn@X,turn@Y,.085,28)
    add_cyl(gold,p(0,0,.375),p(0,0,.382),.004,segs=7)
    add_tube(gold,[(p(x,y,z),.0045) for x,y,z in ((.092,.09,.352),(.092,.082,.397),
                    (.08,.065,.407),(.052,-.018,.401),(.049,-.022,.384))],sides=7)
    add_cyl(m["iron"],p(.043,-.022,.392),p(.056,-.022,.392),.016,segs=12)
    add_tube(gold,[(p(.09,.117,.244),.013),(p(.09,.117,.461),.014),
                   (p(.086,.117,.495),.015),(p(.077,.107,.51),.016),
                   (p(.068,.088,.521),.017)],sides=12)
    add_tube(gold, [(p(x,0,z),.003) for x,z in ((.094,.313),(.12,.313),(.12,.277),(.15,.277))],sides=6)
    add_cyl(wood,p(.141,0,.277),p(.175,0,.277),.006,.008,segs=7)
    # Spun sheet with a real open throat, eight folded seams and rolled lip.
    axis = (turn @ V((-.45,-.866,.37))).normalized()
    a = axis.cross(Z).normalized()
    b = axis.cross(a)
    origin = p(.068,.088,.521)
    rings = []
    for i in range(11):
        t = i/10
        center = origin+axis*(.249*t)
        radius = .017*math.exp(2.112*t)
        ring = []
        for j in range(32):
            theta = j*tau/32
            radial = a*cos(theta)+b*sin(theta)
            ring.append(gold.verts.new(center+radial*radius*(1+.028*t*t*cos(8*theta))))
        if rings:
            for j in range(32):
                gold.faces.new((rings[-1][j-1],rings[-1][j],ring[j],ring[j-1]))
        rings.append(ring)
    for j in range(0,32,4):
        add_tube(gold,[(row[j].co,.0016) for row in rings[2:]], sides=4)
    add_tube(gold,[(v.co,.0045) for v in rings[-1]+rings[-1][:1]],sides=6)
    add_cyl(m["black"],origin,origin+axis*.004,.017,segs=12)
    add_torus_arc(gold,origin+.038*axis,axis,.024,.003,segs=16,sides=4)


def side_table(m):
    table = m["walnut"]
    p = V((0,0,0))
    add_lathe(table,p,Z,[(.025,.042),(.028,.067),(.014,.084),(.012,.168),
                         (.03,.191),(.06,.196),(.06,.212)],segs=10)
    add_lathe(table,p,Z,[(0,.208),(.103,.208),(.108,.213),(.108,.221),(.104,.225),(0,.225)],segs=28)
    add_torus_arc(m["brass"],p+.225*Z,Z,.098,.0011,segs=32,sides=4)
    for k in range(3):
        axis = rz(tau*k/3) @ X
        add_tube(table,[(p+axis*x+Z*z,r) for x,z,r in ((0,.074,.018),(.035,.058,.014),
                        (.064,.016,.009),(.094,.007,.009))],sides=7,cap_ends=True)


def porcelain(m):
    cup, q = m["milk"], V((0,0,0))
    add_lathe(cup,q,Z,[(0,0),(.029,0),(.052,.009),(.053,.012),(.026,.006),(0,.006)],segs=18)
    add_lathe(cup,q,Z,[(.017,.006),(.016,.013),(.025,.022),(.033,.043),(.034,.062),
                       (.031,.062),(.03,.046),(.022,.021),(0,.017)],segs=20)
    add_cyl(m["coffee"],q+Z*.05,q+Z*.054,.031,segs=20)
    add_tube(cup,[(q+V((.23*x,x,z)),.0035) for x,z in
                  ((.031,.053),(.043,.056),(.05,.05),(.05,.041),(.042,.031),(.025,.025))],sides=6)
    add_torus_arc(m["brass"],q+Z*.059,Z,.0336,.0013,segs=20,sides=4)


def steam(m, x, y):
    for i in range(3):
        path = []
        for j in range(13):
            t = j/12
            a = 7*t + i*tau/3
            path.append((V((x+.004*cos(a)+.008*t*t, y+.004*sin(a),
                            .118+(.030+.006*i)*t)), .0001+.0019*sin(pi*t)**.8))
        add_tube(m["glass"],path,sides=5)


def build():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    m = Batch()
    foundation(m)
    bulwarks(m)
    berth(m)
    # Keep the chair within arm's reach of the cup and leave the whole
    # approach from the gangway clear. Heights target a 6.2 m station radius.
    m.place(chair, -.035, -.20, .16)
    m.place(telescope, -.302, -.303, .22)
    m.place(regulator, -.19, .133, .33)
    m.place(yagi, -.502, .046, .22)
    m.place(gramophone, .23, .075, .20)
    m.place(side_table, .082, -.132, .104)
    coffee = (.067, -.143)
    m.place(porcelain, *coffee, .016, base=.104)
    steam(m, *coffee)
    m.finish()
    export_glb("StationSun")


def preview():
    render_dual_preview(
        "StationSun",
        sphere_cam=((5.43,2.961,1.96), (0,.842,-.154), 53),
        surface_cam=((1.004,-.833,.451), (-.082,-.086,.124), 49),
        sun_key=((-2.95,-4.5,1.82), (0,0,.12), 1290, (1,.631,.323), .86),
        sky_rim=((1.9,3.4,2.8), (0,.4,.2), 144, (.466,.607,1), 3.6),
        extra_lights=[((1.2,-.58,.85),(0,0,.15),29,(1,.787,.579),1.12)],
        samples=24,
    )


if "--review" not in sys.argv:
    build()
if "--build-only" not in sys.argv:
    preview()
