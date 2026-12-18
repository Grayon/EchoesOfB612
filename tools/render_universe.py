"""Two Cycles portraits of the shipping B-612 system. Blender 5.3 headless.

Blender -b -t 5 --python-exit-code 1 --python tools/render_universe.py
Optional arguments after -- : --hero or --orrery for a single frame.
All transforms, light links and shading adaptations live in the render scene only.
"""
import random
import sys
import time
from math import cos, hypot, pi, radians, sin, sqrt, tau
from pathlib import Path

import bpy
import numpy as np
from mathutils import Matrix, Vector as V

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tools/ship"))
import gear
from hull import SKIN_SCALE, skin_point

ASSETS = ROOT / "app/src/main/assets"
OUT = ROOT / "app/build/lookdev/universe"
X, Y, Z = V((1, 0, 0)), V((0, 1, 0)), V((0, 0, 1))
ORIGIN = V((0, 0, 0))
# Hero staging in final image pixels (right, down), depth from the Sun, apparent
# radius. Sahara's last field is pixels per metre. Shadow is derived from Ridge.
HERO = {
    "StationSun": (232, 755, 95, 16),
    "PlanetHome": (1045, 271, 152, 180),
    "PlanetRose": (1398, 534, 290, 94),
    "PlanetTwilight": (1220, 866, -180, 67),
    "PlanetRing": (1700, 241, 350, 108),
    "PlanetWell": (1754, 804, -85, 137),
    "PlanetRidge": (2170, 480, 340, 159),
    "Sahara": (850, 667, -1540, 127 / SKIN_SCALE),
}
# Cylindrical coordinates (distance, azimuth in degrees from +X, miniature
# radius). The map is orthographic at one pixel per unit. Positive Y is far.
ORRERY = {
    "StationSun": (202, 44, 11),
    "PlanetHome": (313, 161, 101),
    "PlanetRose": (415, 64, 46),
    "PlanetTwilight": (488, -149, 35),
    "PlanetRing": (559, -34, 56),
    "PlanetWell": (634, 132, 74),
    "PlanetRidge": (710, 16, 87),
    "PlanetShadow": (861, 16, 20),
    "Sahara": (364, 255, 26 / SKIN_SCALE),
}
# Local view vectors put the landmarks on the lit horizon of each model.
# A positive roll rotates the miniature anticlockwise in the image.
PORTRAITS = {
    "PlanetHome": ((.55, -2.54, 3.36), 12),
    "PlanetRose": ((.17, -6.5, 1.42), 8),
    "PlanetTwilight": ((.035, -5.3, .73), -8),
    "PlanetRing": ((-.35, -6.01, 1.86), 25),
    "PlanetWell": ((-1.02, -3.2, 1.56), -22),
    "PlanetRidge": ((.50, -4.38, 3.18), 8),
    "PlanetShadow": ((.17, -4, .77), -10),
    "StationSun": ((5.43, 2.96, 1.52), -12),
    "Sahara": ((.79, .65, .065), 15),
}


def link_object(name, data):
    obj = bpy.data.objects.new(name, data)
    bpy.context.scene.collection.objects.link(obj)
    return obj


class Frame:
    def __init__(self, hero):
        self.hero = hero
        self.width, self.height = (2560, 1080) if hero else (1920, 1280)
        self.cx, self.cy, self.sun = (426, 430, 334) if hero else (960, 640, 142)
        self.f = 5700 if hero else 4000
        self.camera = link_object("Universe", bpy.data.cameras.new("Universe"))
        lens = self.camera.data
        lens.sensor_fit = "HORIZONTAL"
        lens.type = 'PERSP' if hero else 'ORTHO'
        lens.lens = lens.sensor_width * self.f / self.width
        lens.ortho_scale = self.width
        lens.shift_x = (.5 * self.width - self.cx) / self.width
        lens.shift_y = (self.cy - .5 * self.height) / self.width
        lens.clip_start, lens.clip_end = 1, 50000
        self.basis = Matrix.Rotation(radians(90 if hero else 45), 3, 'X')
        self.right, self.up, self.eye = [self.basis @ v for v in (X, Y, Z)]
        self.camera.location = self.f * self.eye
        self.camera.rotation_euler = self.basis.to_euler()
        bpy.context.scene.camera = self.camera
        self.bodies = {}
        if hero:
            for name, (x, y, d, size) in HERO.items():
                self.bodies[name] = self.point(x, y, d), size * self.scale(d)
            # The asteroid's centre must lie on the same 3D ray from the Sun.
            self.bodies["PlanetShadow"] = self.bodies["PlanetRidge"][0] * 1.164, 38
        else:
            for name, (r, az, size) in ORRERY.items():
                a = radians(az)
                self.bodies[name] = r * (X*cos(a) + Y*sin(a)), size

    def scale(self, depth):
        return 1 + depth/self.f if self.hero else 1

    def point(self, x, y, depth):
        return ((x-self.cx)*self.right + (self.cy-y)*self.up)*self.scale(depth) - depth*self.eye

    def project(self, pos):
        scale = self.scale(-pos.dot(self.eye))
        return self.cx + self.right.dot(pos)/scale, self.cy - self.up.dot(pos)/scale

    def orientation(self, name, pos):
        if name == "PlanetRing" and not self.hero:
            return Matrix.Rotation(radians(25), 3, 'Y')
        view, roll = PORTRAITS[name]
        if name == "Sahara" and not self.hero:
            view, roll = (.76, .64, .32), -16
        local = V(view).to_track_quat('Z', 'Y').to_matrix()
        facing = self.basis
        if self.hero:
            facing = (self.camera.location-pos).to_track_quat('Z', 'Y').to_matrix()
        return facing @ Matrix.Rotation(radians(roll), 3, 'Z') @ local.transposed()


def import_body(name, pos, size, rotation):
    path = ASSETS / ("sahara" if name == "Sahara" else "worlds") / (name+".glb")
    bpy.ops.import_scene.gltf(filepath=str(path))
    parts = list(bpy.context.selected_objects)
    if name == "Sahara":
        assert {"CanopyGlass", "Hull", "Cabin", "Rail", "Pilot", "Harbor"} <= {o.name for o in parts}
        gear.pose({o.name: o for o in parts}, 1.0)
    anchor = link_object(name+" / placement", None)
    anchor.location, anchor.rotation_euler, anchor.scale = pos, rotation.to_euler(), (size,)*3
    receivers = bpy.data.collections.new(name+" / light receivers")
    for obj in parts:
        obj.hide_render = obj.name == "Harbor"
        if obj.parent is None:
            obj.parent = anchor
        if obj.type == 'MESH' and not obj.hide_render:
            receivers.objects.link(obj)
    return receivers


def check_framing(frame, groups):
    """Conservative screen-space separation test on the actual imported vertices."""
    bpy.context.view_layer.update()
    outlines = {}
    for name, group in groups.items():
        points = []
        for obj in group.objects:
            coords = np.empty(3*len(obj.data.vertices), dtype=np.float32)
            obj.data.vertices.foreach_get("co", coords)
            world = np.array(obj.matrix_world)
            points.append(coords.reshape(-1, 3) @ world[:3, :3].T + world[:3, 3])
        xyz = np.concatenate(points) @ np.array(frame.basis)
        xy = xyz[:, :2]/frame.scale(-xyz[:, 2:3]) * [1, -1] + [frame.cx, frame.cy]
        margin = min(xy.min(), ([frame.width, frame.height]-xy).min())
        assert margin > 2, f"{name} too close to the frame: {margin:.1f}px"
        if name != 'Sahara':  # Its tail intentionally crosses the photosphere in the hero.
            limb = np.linalg.norm(xy - [frame.cx, frame.cy], axis=1).min() - frame.sun
            assert limb > 0, f"{name} touches the Sun"
        center = np.array(frame.project(frame.bodies[name][0]))
        for other, (prev, cloud) in outlines.items():
            axis = center-prev
            axis /= np.linalg.norm(axis)
            gap = (xy @ axis).min() - (cloud @ axis).max()
            assert gap > 0, f"{name} and {other} need more separation ({gap:.1f}px)"
            if gap < 40:
                print(f"[GAP] {other} to {name}: {gap:.1f}px")
        outlines[name] = center, xy
        print(f"[FRAME] {name}: edge margin {margin:.1f}px")


def connect_occlusion():
    # glTF imports ORM.R to a metadata socket. Feed it to Cycles as well,
    # downstream of vertex tints, leaving alpha, normal and emission untouched.
    count = 0
    for mat in bpy.data.materials:
        nt = mat.node_tree
        if not nt:
            continue
        for n in nt.nodes:
            if n.type == 'TEX_IMAGE':
                assert n.image and n.image.size[0] > 0, (mat.name, n.name)
        pbr = next((n for n in nt.nodes if n.type == 'BSDF_PRINCIPLED'), None)
        ao = next((n.inputs["Occlusion"] for n in nt.nodes
                   if n.type == 'GROUP' and "Occlusion" in n.inputs), None)
        if not (pbr and ao and ao.is_linked):
            continue
        base = pbr.inputs["Base Color"]
        mix = nt.nodes.new("ShaderNodeMixRGB")
        mix.blend_type = 'MULTIPLY'
        mix.inputs[0].default_value = 1
        if base.is_linked:
            nt.links.new(base.links[0].from_socket, mix.inputs[1])
        else:
            mix.inputs[1].default_value = base.default_value
        nt.links.new(ao.links[0].from_socket, mix.inputs[2])
        nt.links.new(mix.outputs[0], base)
        count += 1
    print(f"[GLB] {count} packed occlusion maps active in Cycles", flush=True)


def space(frame):
    world = bpy.data.worlds.new("The Milky Way")
    bpy.context.scene.world = world
    world.use_nodes = True
    nt = world.node_tree
    new, link = nt.nodes.new, nt.links.new
    # Window rays emulate a much wider sky lens than the miniature lens.
    # For an ortho camera the actual view rays would all sample one texel.
    uv = new("ShaderNodeTexCoord")
    proj = new("ShaderNodeVectorMath")
    proj.operation = 'MULTIPLY_ADD'
    proj.inputs[1].default_value = (3.6, 3.6*frame.height/frame.width, 0)
    proj.inputs[2].default_value = (-1.8, -1.8*frame.height/frame.width, -1)
    link(uv.outputs["Window"], proj.inputs[0])
    tilt = new("ShaderNodeVectorRotate")
    tilt.rotation_type = 'EULER_XYZ'
    tilt.inputs["Rotation"].default_value = (radians(83), radians(7), radians(-54))
    link(proj.outputs[0], tilt.inputs[0])
    sky = new("ShaderNodeTexEnvironment")
    sky.image = bpy.data.images.load(str(ASSETS/"sahara/skybox.jpg"))
    link(tilt.outputs[0], sky.inputs[0])
    view = nt.nodes["Background"]
    # Resolve some finer wisps in the luminous band without blurring stars.
    dust = new("ShaderNodeTexNoise")
    dust.inputs["Scale"].default_value = 31
    dust.inputs["Detail"].default_value = 8
    dust.inputs["Roughness"].default_value = .72
    link(tilt.outputs[0], dust.inputs["Vector"])
    density = new("ShaderNodeMath")
    density.operation = 'MULTIPLY_ADD'
    density.inputs[1].default_value, density.inputs[2].default_value = 2.3, -.15
    link(dust.outputs["Fac"], density.inputs[0])
    scattering = new("ShaderNodeVectorMath")
    scattering.operation = 'SCALE'
    link(sky.outputs[0], scattering.inputs[0])
    link(density.outputs[0], scattering.inputs["Scale"])
    link(scattering.outputs[0], view.inputs[0])
    view.inputs[1].default_value = 1.69
    bounce = new("ShaderNodeBackground")
    bounce.inputs[0].default_value = (.026, .044, .091, 1)
    switch = new("ShaderNodeMixShader")
    link(new("ShaderNodeLightPath").outputs["Is Camera Ray"], switch.inputs[0])
    link(bounce.outputs[0], switch.inputs[1])
    link(view.outputs[0], switch.inputs[2])
    link(switch.outputs[0], nt.nodes["World Output"].inputs[0])


def luminous(name, additive=True):
    mat = bpy.data.materials.new(name)
    mat.use_nodes = True
    mat.cycles.emission_sampling = 'NONE'
    nt = mat.node_tree
    nt.nodes.clear()
    new, link = nt.nodes.new, nt.links.new
    emit = new("ShaderNodeEmission")
    output = emit.outputs[0]
    if additive:
        plus = new("ShaderNodeAddShader")
        link(new("ShaderNodeBsdfTransparent").outputs[0], plus.inputs[0])
        link(output, plus.inputs[1])
        output = plus.outputs[0]
    link(output, new("ShaderNodeOutputMaterial").inputs[0])
    return mat, emit


def optical(obj, mat):
    obj.data.materials.append(mat)
    obj.visible_shadow = obj.visible_diffuse = obj.visible_glossy = False
    obj.visible_transmission = obj.visible_volume_scatter = False


def solar_material(frame, corona):
    mat, emit = luminous("Prominences" if corona else "Photosphere", corona)
    nt = mat.node_tree
    new, link = nt.nodes.new, nt.links.new
    # Both surfaces use the same axial projection. The disc in sol.png has
    # a 404px radius inside a 1536px field. The black border adds zero light.
    diameter = 1536/404 * frame.sun
    uv = new("ShaderNodeVectorMath")
    uv.operation = 'MULTIPLY_ADD'
    uv.inputs[1].default_value = (frame.width/diameter, frame.height/diameter, 0)
    uv.inputs[2].default_value = (.5-frame.cx/diameter, .5-(frame.height-frame.cy)/diameter, 0)
    link(new("ShaderNodeTexCoord").outputs["Window"], uv.inputs[0])
    tex = new("ShaderNodeTexImage")
    tex.image = bpy.data.images.load(str(ASSETS/"sahara/sol.png"), check_existing=True)
    tex.extension = 'CLIP'
    link(uv.outputs[0], tex.inputs[0])
    tint = new("ShaderNodeVectorMath")
    tint.operation = 'MULTIPLY'
    tint.inputs[1].default_value = (2.22, 2.84, .49)
    # The source's red channel plateaus over most of the disc. Modulate
    # it by green to recover the granular temperature structure in AgX.
    channels = new("ShaderNodeSeparateXYZ")
    link(tex.outputs[0], channels.inputs[0])
    heat = new("ShaderNodeMath")
    heat.operation = 'MULTIPLY_ADD'
    heat.inputs[1].default_value, heat.inputs[2].default_value = 1.99, .34
    link(channels.outputs[1], heat.inputs[0])
    hot = new("ShaderNodeMath")
    hot.operation = 'MULTIPLY'
    link(channels.outputs[0], hot.inputs[0])
    link(heat.outputs[0], hot.inputs[1])
    palette = new("ShaderNodeCombineXYZ")
    link(hot.outputs[0], palette.inputs[0])
    thermal = new("ShaderNodeMath")
    thermal.operation = 'POWER'
    thermal.inputs[1].default_value = 1.23
    link(channels.outputs[1], thermal.inputs[0])
    link(thermal.outputs[0], palette.inputs[1])
    link(channels.outputs[2], palette.inputs[2])
    link(palette.outputs[0], tint.inputs[0])
    link(tint.outputs[0], emit.inputs[0])
    return mat


def sun(frame):
    # The front shell ends just inside the photographed limb. The transparent
    # layer behind it carries the limb and coronal loops out into the sky.
    bpy.ops.mesh.primitive_uv_sphere_add(segments=192, ring_count=96, radius=frame.sun*.974)
    core = bpy.context.object
    core.name = "Solar core"
    optical(core, solar_material(frame, False))
    bpy.ops.mesh.primitive_plane_add(size=frame.sun*4)
    halo = bpy.context.object
    halo.name = "Solar atmosphere"
    halo.location = -frame.eye*245
    halo.rotation_euler = frame.basis.to_euler()
    optical(halo, solar_material(frame, True))


class LightMesh:
    """Camera-visible ribbons and stellar points with linear radiance at each vertex."""
    def __init__(self, frame):
        self.frame = frame
        self.vertices, self.colors, self.faces = [], [], []

    def vertex(self, p, rgb):
        self.vertices.append(p)
        self.colors.append((*rgb, 1.))
        return len(self.vertices)-1

    def glow(self, pos, rx, ry, color, power=2, n=24, rings=5):
        # Elliptical falloff with a fine core and a transparent perimeter.
        center = self.vertex(pos, color)
        for k in range(1, rings+1):
            radius = (k/rings)**1.55
            c = (1-radius)**power * color
            for j in range(n):
                a = j*tau/n
                i = self.vertex(pos + radius*(cos(a)*rx + sin(a)*ry), c)
                nxt = i+1 if j+1 < n else i+1-n
                if k == 1:
                    self.faces.append((center, i, nxt))
                else:
                    self.faces.append((i-n, i, nxt, nxt-n))

    def stripe(self, points):
        # A tapered strip with interpolated intensity and subpixel widths.
        previous = None
        for p, side, color in points:
            a, b = self.vertex(p-side, color), self.vertex(p+side, color)
            if previous is not None:
                self.faces.append((*previous, b, a))
            previous = a, b

    def finish(self, name):
        mesh = bpy.data.meshes.new(name)
        mesh.from_pydata(self.vertices, [], self.faces)
        attr = mesh.color_attributes.new(name="Flux", type='FLOAT_COLOR', domain='POINT')
        attr.data.foreach_set("color", [v for rgba in self.colors for v in rgba])
        mat, emit = luminous(name)
        nt = mat.node_tree
        tint = nt.nodes.new("ShaderNodeVertexColor")
        tint.layer_name = "Flux"
        nt.links.new(tint.outputs[0], emit.inputs[0])
        optical(link_object(name, mesh), mat)


def starfield(frame):
    rng = random.Random(61244)
    stars = LightMesh(frame)
    hues = [V(c) for c in ((.51, .71, 1), (1, .87, .68), (1, .58, .26),
                            (.84, .91, 1), (.32, .56, 1))]
    for k in range(4150):
        x, y = rng.uniform(-5, frame.width+5), rng.uniform(-5, frame.height+5)
        # Sample the visible patch of a distant spherical shell with a small
        # range of parallaxes. Every point is geometry in world space.
        radius = rng.uniform(17200, 19500)
        offset = frame.point(x, y, 0)
        direction = (offset-frame.camera.location).normalized() if frame.hero else -frame.eye
        pos = frame.camera.location if frame.hero else offset
        b = pos.dot(direction)
        pos = pos + direction*(sqrt(b*b + radius*radius - pos.length_squared)-b)
        s = frame.scale(-pos.dot(frame.eye))
        right, up = s*frame.right, s*frame.up
        lum = rng.random()**7
        r = .43 + .72*lum + .36*rng.random()
        color = rng.choice(hues)
        stars.glow(pos, right*r, up*r, color*(.16+2.25*lum), 1, 7, 1)
        if lum > .8:
            stars.glow(pos, right*4.7, up*4.7, color*.044, 4, 10, 3)
        if k < 23:
            r = rng.uniform(1.35, 2.25)
            stars.glow(pos, right*r, up*r, color*9, 1.45, 14, 3)
            stars.glow(pos, right*r*8, up*r*8, color*.21, 5)
            for a, c in ((right, up), (up, right)):
                stars.glow(pos, a*r*5.7, c*.59, color*.86, 3, 12)
    # Much fainter clustered pinpricks pick up the Milky Way's diagonal.
    for _ in range(3200):
        x = rng.uniform(0, frame.width)
        y = frame.height*.5 + (x-frame.width*.5)*.59 + rng.gauss(0, 139)
        if 0 < y < frame.height:
            d = rng.uniform(9500, 12500)
            r = rng.uniform(.38, .94)*frame.scale(d)
            stars.glow(frame.point(x, y, d), r*frame.right, r*frame.up,
                       rng.choice(hues)*rng.uniform(.15, .86), 1, 6, 1)
    stars.finish("Deep field • 61244")


def paths(frame):
    arcs = LightMesh(frame)
    gold, blue = V((1, .52, .19)), V((.26, .64, 1))
    for k, (name, (pos, size)) in enumerate(frame.bodies.items()):
        if name == 'Sahara' or (frame.hero and name in {'StationSun', 'PlanetShadow'}):
            continue
        color = gold if k % 2 == 0 else blue
        if frame.hero:
            # Compress each projected orbit to a common inclined ellipse
            # through the actual centre of the corresponding body. The
            # guides occupy a back plane so no line runs over a landmark.
            x, y = frame.project(pos)
            a, flatten = radians(4), .39
            dx, dy = x-frame.cx, y-frame.cy
            r = hypot(dx*cos(a)+dy*sin(a), (dy*cos(a)-dx*sin(a))/flatten)
            depth = 1150
            u = (cos(a)*frame.right - sin(a)*frame.up)*frame.scale(depth)
            v = (sin(a)*frame.right + cos(a)*frame.up)*frame.scale(depth)
            origin = -depth * frame.eye
            strength, width = .138, .60
        else:
            r, flatten = pos.length, 1.
            origin, u, v = -180*frame.eye, X, Y
            strength, width = (.079, .48) if name == 'PlanetShadow' else (.205, .59)
        strip = []
        for j in range(1025):
            t = j*tau/1024
            p = origin + r*(u*cos(t) + flatten*v*sin(t))
            side = (u*cos(t) + v*sin(t)/flatten).normalized()
            fade = .45 + .55*cos(2*t+.61*k)**2
            if frame.hero:
                fade *= .86 - .32*cos(t*3)
            strip.append((p, side*width, color*(strength*fade)))
        arcs.stripe(strip)
    # Inward-facing waves leave an open sector for the rose and its glass.
    rose, size = frame.bodies["PlanetRose"]
    for i in range(3):
        r = size * (1.59 + i*.19)
        for sign in (-1, 1):
            strip = []
            for j in range(121):
                t = (j/120-.5)*1.98 + .14
                unit = (frame.right*cos(t) + frame.up*sin(t))*sign
                amp = sin(pi*j/120)**2
                color = V((1, .49, .112)) * (.99*.55**i*amp)
                strip.append((rose + r*unit, unit*(.28+.76*amp)*(1 if frame.hero else .68), color))
            arcs.stripe(strip)
    arcs.finish("Orbital paths • Echoes")


def light(name, kind, pos, color, energy, size, target=None, group=None):
    data = bpy.data.lights.new(name, kind)
    data.energy, data.color = energy, color
    if kind == 'SUN':
        data.angle = radians(size)
    elif kind == 'POINT':
        data.shadow_soft_size = size
    else:
        data.size = size
        data.shape = 'DISK'
    lamp = link_object(name, data)
    lamp.location = pos
    if target is not None:
        lamp.rotation_euler = (target-pos).to_track_quat('-Z', 'Y').to_euler()
    if group:
        lamp.light_linking.receiver_collection = group
        lamp.light_linking.blocker_collection = group
    return lamp


def solar_lights(frame, groups):
    warm = (1, .772, .516)
    # The central point casts a true eclipse behind Ridge. Directional
    # extensions of the key keep the outer miniatures legible despite falloff.
    light("Sol", 'POINT', ORIGIN, (1, .62, .295),
          4100000 if frame.hero else 740000, frame.sun*.13)
    for name, (p, size) in frame.bodies.items():
        if name in {"PlanetShadow", "StationSun", "Sahara"}:
            continue
        view = (frame.camera.location-p).normalized() if frame.hero else frame.eye
        to_sun = -p.normalized()
        tangent = (to_sun-view*to_sun.dot(view)).normalized()
        key = (tangent + frame.up*(.39 if frame.hero else .14) +
               view*(.35 + .28*to_sun.dot(view))).normalized()
        energy = 6.8 if name != "PlanetRidge" else 5.9
        if name == "PlanetTwilight":
            energy = 6.5
        light(name+" / sun", 'SUN', p+key*p.length, warm, energy, 8, p, groups[name])
        rim = (-tangent - view*.89 + frame.up*.51).normalized()
        light(name+" / ice", 'SUN', p+500*rim, (.36, .60, 1), 4.2, 19, p, groups[name])
    rose, r = frame.bodies["PlanetRose"]
    light("Rose lantern", 'AREA', rose+r*(2*frame.eye+1.65*frame.up), (1, .78, .64),
          24*r*r, .8*r, rose, groups["PlanetRose"])
    shadow, r = frame.bodies["PlanetShadow"]
    light("B-613 limb", 'SUN', shadow+100*(frame.right+frame.up-frame.eye), (.24, .47, 1),
          3.2, 9, shadow, groups["PlanetShadow"])
    light("Starlight", 'SUN', 1000*(frame.eye+frame.up*.67), (.47, .65, 1), .65, 45, ORIGIN)


def jet(mesh, start, direction, across, length, width, rgb, end_width):
    # Hot centre and a continuous gradient to zero at both edges.
    for k in range(25):
        u = k/24
        r = width*(1+(end_width-1)*u)
        for j in range(25):
            t = j/12-1
            p = start + direction*(length*u) + across*(r*t)
            i = mesh.vertex(p, rgb*((1-t*t)**2*(1-u)**1.6))
            if k and j:
                mesh.faces.append((i-26, i-25, i, i-1))


def practicals(frame, groups):
    fx = LightMesh(frame)
    ship, scale = frame.bodies["Sahara"]
    turn = frame.orientation("Sahara", ship)

    def local(xyz):
        return ship + scale*(turn @ skin_point(xyz))

    for name, origin, focus, energy, color, radius in [
        ("Copper edge", (1.9, -4, 3.3), (0, -.55, -.1), 940, (1, .49, .211), 2.1),
        ("Key", (5, 1.8, 5.6), (0, -.4, -.4), 970, (1, .81, .59), 2.7),
        ("Canopy glint", (5.45, 3.6, 5.7), (0, .4, .07), 464, (1, .89, .74), .38),
        ("Blue rim", (-3.6, 1.7, 2.9), (0, .1, -.11), 460, (.43, .68, 1), 2.5),
        ("Skids", (0, -.45, -3.74), (0, -.45, -.5), 92, (1, .55, .24), 1.8),
        ("Cabin lantern", (.21, -.34, .72), (0, .21, -.58), 28, (1, .69, .42), .76),
    ]:
        if name == "Cabin lantern":
            light(name, 'AREA', ship + scale*(turn @ V(origin)), color, energy*scale**2,
                  radius*scale, ship + scale*(turn @ V(focus)), groups["Sahara"])
        else:
            outer = scale * SKIN_SCALE
            light(name, 'AREA', local(origin), color, energy*outer**2, radius*outer,
                  local(focus), groups["Sahara"])
    exhaust = turn @ -Y
    across = frame.eye.cross(exhaust).normalized()
    for x, y, z, r in [(0, -2.42, -.1, .37)] + [
            (x, -1.96, z, .175) for x in (-1.08, 1.08) for z in (.52, -.58)]:
        p, w = local((x, y, z)), r*scale*SKIN_SCALE
        # Separate the optical layers along the view ray so a transparent
        # bounce cannot skip the second emission on a coplanar triangle.
        jet(fx, p, exhaust, across, w*6.2, w, V((.79, .32, .094)), 1.22)
        jet(fx, p + frame.eye*(.012*scale), exhaust, across,
            w*4.35, w*.76, V((1.82, 2.79, 5.20)), .16)
        fx.glow(p, frame.right*w*2, frame.up*w*2, V((1.76, .62, .18)), 3)
    p, s = frame.bodies["PlanetTwilight"]
    rot = frame.orientation("PlanetTwilight", p)
    mantle = p + s * (rot @ V((-.020, -.060, 1.232)))
    light("Lamplighter", 'POINT', mantle-.055*s*(rot @ Z), (1, .42, .088),
          3.7*s*s, .043*s, group=groups["PlanetTwilight"])
    fx.glow(mantle, frame.right*.39*s, frame.up*.39*s, V((2.42, .97, .17)), 6)
    fx.glow(mantle+.035*s*frame.eye, frame.right*.053*s, frame.up*.053*s, V((13, 7, 2)), 2)
    jet(fx, mantle, rot @ -Z, rot @ X, .41*s, .025*s, V((2.94, 1.12, .16)), 13)
    # Sapphire scattering behind B-613 and stray light around the solar limb.
    ridge, r = frame.bodies["PlanetRidge"]
    fx.glow(ridge+r*(1.24*frame.right-frame.eye*1.7), frame.right*r*2.65,
            frame.up*r*2.5, V((.023, .057, .149)), 3, 72, 16)
    s = frame.sun
    fx.glow(-frame.eye*230, frame.right*2.9*s, frame.up*2.9*s, V((.4, .118, .022)), 3, 96, 25)
    fx.finish("Lamps, exhaust and aureole")


def configure(frame):
    scene = bpy.context.scene
    scene.render.engine = 'CYCLES'
    scene.cycles.samples = 28
    scene.cycles.use_denoising = True
    scene.cycles.denoiser = 'OPENIMAGEDENOISE'
    scene.cycles.max_bounces = 4
    scene.cycles.transparent_max_bounces = 16
    scene.cycles.sample_clamp_indirect = 5
    scene.cycles.use_adaptive_sampling = False
    scene.render.resolution_x, scene.render.resolution_y = frame.width, frame.height
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = 'PNG'
    scene.render.image_settings.color_mode = 'RGB'
    scene.render.filter_size = 1.24
    scene.view_settings.view_transform = 'AgX'
    scene.view_settings.look = 'AgX - Medium High Contrast'
    tree = bpy.data.node_groups.new("Diffusion filter", 'CompositorNodeTree')
    scene.compositing_node_group = tree
    tree.interface.new_socket(name="Image", in_out='OUTPUT', socket_type='NodeSocketColor')
    layers = tree.nodes.new("CompositorNodeRLayers")
    glare = tree.nodes.new("CompositorNodeGlare")
    for key, value in (("Type", "Fog Glow"), ("Quality", "High"), ("Threshold", 1.35),
                       ("Size", .48), ("Strength", .102)):
        glare.inputs[key].default_value = value
    tree.links.new(layers.outputs["Image"], glare.inputs["Image"])
    chroma = tree.nodes.new('CompositorNodeHueSat')
    chroma.inputs['Saturation'].default_value = 1.087
    tree.links.new(glare.outputs['Image'], chroma.inputs['Image'])
    tree.links.new(chroma.outputs['Image'], tree.nodes.new('NodeGroupOutput').inputs['Image'])
    scene.render.use_compositing = True
    filename = "Universe_Hero_Panorama.png" if frame.hero else "Universe_Orrery_Overview.png"
    scene.render.filepath = str(OUT/filename)


def render(hero):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    frame = Frame(hero)
    configure(frame)
    groups = {}
    for name, (pos, size) in frame.bodies.items():
        groups[name] = import_body(name, pos, size, frame.orientation(name, pos))
        print(f"[PLACE] {name} XYZ={tuple(round(x, 3) for x in pos)} scale={size:.3f}"
              f" px={tuple(round(x, 1) for x in frame.project(pos))}", flush=True)
    check_framing(frame, groups)
    connect_occlusion()
    space(frame)
    sun(frame)
    solar_lights(frame, groups)
    practicals(frame, groups)
    paths(frame)
    starfield(frame)
    start = time.perf_counter()
    bpy.ops.render.render(write_still=True)
    print(f"[DONE] {bpy.context.scene.render.filepath} in {time.perf_counter()-start:.2f}s", flush=True)


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    if "--orrery" not in sys.argv:
        render(True)
    if "--hero" not in sys.argv:
        render(False)
