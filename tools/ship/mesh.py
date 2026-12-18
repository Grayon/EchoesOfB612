"""Small mesh vocabulary for the Sahara. Blender X right, Y bow, Z up, metres."""
import math
import random
from math import pi, sin, cos, tau
from collections import defaultdict

import bpy
from mathutils import Matrix, Vector
from finish import INDEX, CACHE, LENSES

rng = random.Random(612)
V = Vector
X, Y, Z = V((1,0,0)), V((0,1,0)), V((0,0,1))
groups = defaultdict(list)
group = "Cabin"


def section(name):
    global group
    group = name


def emit(points, faces, mat, smooth=False, bevel=0):
    groups[group].append((list(map(V,points)), list(faces), mat, smooth, bevel))


def box(p, dims, mat, bevel=.0, rot=None):
    c = V(p)
    x, y, z = [a*b*.5 for a,b in zip((X,Y,Z),dims)]
    if rot is not None:
        x,y,z = [rot @ e for e in (x,y,z)]
    verts = [c+dx*x+dy*y+dz*z for dz in (-1,1) for dy in (-1,1) for dx in (-1,1)]
    emit(verts, [(0,2,3,1),(4,5,7,6),(0,1,5,4),(1,3,7,5),(3,2,6,7),(2,0,4,6)],mat,bevel=bevel)


def inlay(p, w, h, mat, rot=None):
    """A flush enamel mark or light behind a panel. Local XY, double-sided in glTF."""
    u,v = (X,Y) if rot is None else (rot@X,rot@Y)
    emit([V(p)+u*(w*a*.5)+v*(h*b*.5) for a,b in [(-1,-1),(1,-1),(1,1),(-1,1)]],
         [(0,1,2,3)],mat)


def beam(p,q,w,h,mat,b=0):
    a,c = V(p),V(q)
    box((a+c)*.5,(w,h,(c-a).length),mat,b,(c-a).to_track_quat('Z','Y'))


def axes(direction):
    u = V(direction).normalized()
    a = (Z if abs(u.z)<.98 else Y).cross(u).normalized()
    return a,u.cross(a),u


def lathe(p, axis, profile, mat, n=24, smooth=True, closed=False, stretch=1, angle=(0,tau), caps=True, conform=None):
    """Profile runs from tail to tip on the outside; last-to-first closes a hollow tube."""
    a,b,u = axes(axis)
    whole = angle==(0,tau)
    count = n if whole else n+1
    vs, faces = [], []
    for h,r in profile:
        for i in range(count):
            t = angle[0] + (angle[1]-angle[0])*i/n
            vs.append(V(p) + u*h + (a*cos(t)+b*(stretch*sin(t)))*r)
    for k in range(len(profile) if closed else len(profile)-1):
        for i in range(n):
            j = (i+1)%count
            f = k*count
            l = (f+count)%len(vs)
            faces.append((f+i, f+j, l+j, l+i))
    if not closed and caps:
        faces.extend([tuple(reversed(range(count))),tuple(range(len(vs)-count,len(vs)))])
    if not whole and closed:
        faces.extend([tuple(range(0,len(vs),count)), tuple(reversed(range(n,len(vs),count)))])
    emit([conform(v) for v in vs] if conform else vs,faces,mat,smooth)


def tube(p, q, r, mat, n=12, r2=None):
    axis=V(q)-V(p)
    if axis.length < .0001: return
    # Omit the buried end of a bolt. Hex heads retain a real silhouette.
    if r<=.021 and n<=6:
        a,b,u = axes(axis)
        vs = [V(o)+(a*cos(tau*k/n)+b*sin(tau*k/n))*size for o,size in
              [(p,r),(q,r2 or r)] for k in range(n)]
        emit(vs,[(i,(i+1)%n,(i+1)%n+n,i+n) for i in range(n)]+[tuple(range(n,2*n))],mat)
    else:
        lathe(p,axis,[(0,r),(axis.length,r if r2 is None else r2)],mat,n)


def drum(p,axis,r,h,mat,n=24,edge=.01):
    if n<=16 and (r<.145 or h<.10):
        tube(V(p)-axis*h/2,V(p)+axis*h/2,r,mat,n)
        return
    e=min(edge,h*.24,r*.21)
    lathe(p,axis,[(-h/2,r-e),(-h/2+e,r),(h/2-e,r),(h/2,r-e)],mat,n)


def hoop(p,axis,r,t,mat,n=36,c=6,stretch=1,angle=(0,tau),conform=None):
    # Below 18 mm, a diamond or triangular section with smooth normals reads
    # as a polished rolled lip at headset resolution.
    if t<.018:
        c = min(c, 3 if t<.013 else 4)
    lathe(p,axis,[(t*sin(i*tau/c),r+t*cos(i*tau/c)) for i in range(c)],
          mat,n,closed=True,stretch=stretch,angle=angle,conform=conform)


def strip(rows, mat, smooth=True, reverse=False, wrap=False):
    """Connect equal-length sections without hidden caps or coincident end vertices."""
    m = len(rows[0])
    faces = []
    for j in range(len(rows)-1):
        for i in range(m if wrap else m-1):
            a, b = j*m+i, j*m+(i+1)%m
            face = a, b, b+m, a+m
            faces.append(face[::-1] if reverse else face)
    emit([p for row in rows for p in row], faces, mat, smooth)


def arc_points(p, r, start, end, n, x=X, y=Y):
    return [V(p)+r*(cos(t)*x+sin(t)*y)
            for t in (start+(end-start)*i/n for i in range(n+1))]


def swept(points, radius, mat, n=7, steps=2):
    """Round each elbow with a quadratic fillet before sweeping the pipe."""
    pts = list(map(V, points))
    path = [pts[0]]
    for a, b, c in zip(pts, pts[1:], pts[2:]):
        u, v = b.lerp(a, .35), b.lerp(c, .35)
        for i in range(steps+1):
            t = i/steps
            path.append(u.lerp(b, t).lerp(b.lerp(v, t), t))
    cable(path+[pts[-1]], radius, mat, n)


def cable(points, radius, mat, n=7):
    pts = list(map(V,points))
    vs,faces = [],[]
    a = None
    for i,p in enumerate(pts):
        u = (pts[min(i+1,len(pts)-1)] - pts[max(0,i-1)]).normalized()
        a = axes(u)[0] if a is None else (a-u*(u.dot(a))).normalized()
        b = u.cross(a)
        vs += [p + (a*cos(j*tau/n) + b*sin(j*tau/n))*radius for j in range(n)]
        if i > 0:
            for j in range(n):
                k = (j+1)%n
                faces.append(((i-1)*n+j, (i-1)*n+k, i*n+k, i*n+j))
    emit(vs,faces,mat,True)


def rivets(p,axis,r,count,size=.012,mat="brass",offset=0):
    a,b,u = axes(axis)
    for i in range(count):
        t = (i+offset)*tau/count
        pt = V(p)+(a*cos(t)+b*sin(t))*r
        tube(pt,pt+u*size*.56,size,mat,6,size*.84)


def lettering(label,p,height,mat,rot=(pi/2,0,0)):
    cv = bpy.data.curves.new('type','FONT')
    cv.resolution_u = 3
    cv.body,cv.align_x,cv.align_y,cv.size = label,'CENTER','CENTER',height
    ob = bpy.data.objects.new('mark',cv)
    ob.location,ob.rotation_euler = p,rot
    bpy.context.collection.objects.link(ob)
    bpy.context.view_layer.update()
    mesh = bpy.data.meshes.new_from_object(ob.evaluated_get(bpy.context.evaluated_depsgraph_get()))
    emit([ob.matrix_world @ v.co for v in mesh.vertices], [tuple(f.vertices) for f in mesh.polygons],mat)
    bpy.data.objects.remove(ob,do_unlink=True)
    bpy.data.meshes.remove(mesh)


def materials():
    metal = bpy.data.materials.new("Patinated")
    metal.use_nodes=True
    nt = metal.node_tree
    bsdf = nt.nodes.get("Principled BSDF")
    def img(name,space,x,y,tree=nt):
        t = tree.nodes.new("ShaderNodeTexImage")
        t.image=bpy.data.images.load(str(CACHE/name), check_existing=True)
        t.image.colorspace_settings.name=space
        t.location=(x,y)
        return t.outputs["Color"]
    color = img("Livery.jpg","sRGB",-720,330)
    nt.links.new(color,bsdf.inputs["Base Color"])
    nt.links.new(color,bsdf.inputs["Emission Color"])
    bsdf.inputs["Emission Strength"].default_value=.08
    rm=nt.nodes.new("ShaderNodeSeparateColor")
    rm.location=(-390,10)
    nt.links.new(img("Finish.png","Non-Color",-720,0),rm.inputs["Color"])
    nt.links.new(rm.outputs["Green"],bsdf.inputs["Roughness"])
    nt.links.new(rm.outputs["Blue"],bsdf.inputs["Metallic"])
    # Blender's exporter recognises this exact group and packs the R channel
    # with the existing G/B data, without a second texture or UV set.
    output = bpy.data.node_groups.new("glTF Material Output", "ShaderNodeTree")
    output.interface.new_socket(name="Occlusion", in_out='INPUT', socket_type="NodeSocketFloat")
    output.nodes.new("NodeGroupInput")
    output.nodes.new("NodeGroupOutput")
    ao = nt.nodes.new("ShaderNodeGroup")
    ao.node_tree = output
    ao.location = (-155, -610)
    nt.links.new(rm.outputs["Red"], ao.inputs["Occlusion"])
    nm=nt.nodes.new("ShaderNodeNormalMap")
    nm.location=(-360,-320)
    nt.links.new(img("Detail.png","Non-Color",-720,-320),nm.inputs["Color"])
    nt.links.new(nm.outputs["Normal"],bsdf.inputs["Normal"])
    mats = [metal]
    for name in LENSES:
        m=bpy.data.materials.new(name)
        m.use_nodes=True
        tree = m.node_tree
        sh=tree.nodes.get("Principled BSDF")
        tree.links.new(img("LensColor.png","sRGB",-720,330,tree),sh.inputs["Base Color"])
        surface=tree.nodes.new("ShaderNodeSeparateColor")
        tree.links.new(img("LensSurface.png","Non-Color",-720,20,tree),surface.inputs["Color"])
        tree.links.new(surface.outputs["Green"],sh.inputs["Roughness"])
        tree.links.new(surface.outputs["Blue"],sh.inputs["Metallic"])
        mask=tree.nodes.new("ShaderNodeGroup")
        mask.node_tree=output
        tree.links.new(surface.outputs["Red"],mask.inputs["Occlusion"])
        detail=tree.nodes.new("ShaderNodeNormalMap")
        tree.links.new(img("LensDetail.png","Non-Color",-720,-340,tree),detail.inputs["Color"])
        tree.links.new(detail.outputs["Normal"],sh.inputs["Normal"])
        if name == "CanopyGlass":
            m.surface_render_method = 'BLENDED'
            m.use_backface_culling = True
            sh.inputs["Alpha"].default_value = .16
        else:
            tree.links.new(img("Illumination.png","sRGB",-720,-620,tree),sh.inputs["Emission Color"])
            sh.inputs["Emission Strength"].default_value=2.2
        mats.append(m)
    return mats


def assemble():
    mats=materials()
    slots = {m.name: i for i, m in enumerate(mats)}
    for name, pieces in groups.items():
        verts,faces,surfaces = [],[],[]
        for points, polys, material, smooth, bevel in pieces:
            if bevel:
                points,polys = round_edges(points,polys,bevel)
            base=len(verts)
            verts.extend(points)
            faces.extend(tuple(j+base for j in p) for p in polys)
            surfaces.extend([(material,smooth)]*len(polys))
        mesh=bpy.data.meshes.new(name)
        mesh.from_pydata(verts,[],faces)
        mesh.update()
        for m in mats: mesh.materials.append(m)
        uv=mesh.uv_layers.new(name='Sheet')
        for face,(material,smooth) in zip(mesh.polygons,surfaces):
            if material not in INDEX:
                face.material_index = slots[material]
                face.use_smooth = smooth
                index = list(LENSES).index(material)
                ax = max(range(3), key=lambda k:abs(face.normal[k]))
                u,v = (k for k in range(3) if k != ax)
                extent = max(.001, max(abs(verts[j][k]-face.center[k]) for j in face.vertices for k in (u,v)))
                for i,j in zip(face.loop_indices,face.vertices):
                    p = (verts[j]-face.center)*(.44/extent)
                    uv.data[i].uv = ((index%2+.5+p[u])/2,(1-index//2+.5+p[v])/2)
                continue
            tile=INDEX[material]
            # Planar UV along each face's dominant axes, phase-locked across neighbouring plates.
            axis=max(range(3),key=lambda k: abs(face.normal[k]))
            a,b=[k for k in range(3) if k!=axis]
            if axis==2 and material in ("cedar", "walnut") and face.center.y > -5.4:
                a,b=b,a
            extent=max(max(abs(verts[j][k]-face.center[k]) for j in face.vertices) for k in (a,b))
            span=max(extent*2.20, {'sand': 6.0, 'stone': 2.1, 'leather': .41,
                                   'cedar': 3.6, 'walnut': 3.6}.get(material, .84))
            for loop,vi in zip(face.loop_indices,face.vertices):
                point = verts[vi]
                def project(k):
                    if name == "Cabin" and material == "iron" and axis == 2 and face.center.z < -1.04:
                        return .02+.96*abs(((point[k]+.2)/1.26)%2-1)
                    if material == "sand":
                        # Mirrored world-space projection shares the same UV on
                        # every adjoining dune triangle, even across the wrap.
                        return .02 + .96*abs((point[k]/span)%2-1)
                    shift = (face.center[k]/span+.5)%1-.5
                    shift = min(.475-extent/span,max(extent/span-.475,shift))
                    return .5+shift+(point[k]-face.center[k])/span
                uv.data[loop].uv=((tile%4+project(a))/4,(3-tile//4+project(b))/4)
            face.use_smooth = smooth and len(face.vertices)==4
        # The SDK consumes triangle lists. Export explicit tangents even on beveled end caps.
        import bmesh
        bm=bmesh.new()
        bm.from_mesh(mesh)
        bmesh.ops.triangulate(bm,faces=[f for f in bm.faces if len(f.verts)>4])
        bm.to_mesh(mesh)
        bm.free()
        mesh.validate(verbose=True)
        mesh.update()
        obj=bpy.data.objects.new(name,mesh)
        bpy.context.collection.objects.link(obj)
        print("ASSEMBLED",name,len(verts),"verts",sum(len(f)-2 for f in faces),"triangles",flush=True)


def round_edges(points,faces,amount):
    import bmesh
    bm=bmesh.new()
    vs=[bm.verts.new(p) for p in points]
    for f in faces: bm.faces.new([vs[i] for i in f])
    bm.normal_update()
    bmesh.ops.bevel(bm,geom=list(bm.edges)+list(bm.verts),offset=amount,segments=1,affect='EDGES',clamp_overlap=True)
    bm.verts.index_update()
    vs=[v.co.copy() for v in bm.verts]
    fs=[tuple(v.index for v in f.verts) for f in bm.faces]
    bm.free()
    return vs,fs
