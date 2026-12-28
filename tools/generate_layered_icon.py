#!/usr/bin/env python3
"""Generate the official PICO OS 6 3-layer stereoscopic Display P3 spatial app icon
for 《B-612 信号》(Echoes of B-612).

Outputs 4 canonical 1024x1024 Display P3 PNGs into `design/assets/app-icon/`:
  - icon_bg.png      (Layer 0: deep cosmic indigo gradient theta=155°, radiant golden Sun &
                      corona, crisp multi-magnitude starfield, faint golden orbital arcs)
  - icon_fg2.png     (Layer 1: 3D Cycles-rendered B-612 miniature terracotta planet, gnarled
                      rounded Baobab arches, hero-scaled Crystal Glass Cloche & Crimson Rose,
                      luminous golden concentric acoustic signal waves)
  - icon_fg3.png     (Layer 2: 3D Cycles-rendered "The Desert" / Sahara bubble-canopy spaceship
                      with astronaut, amber console glow, landing skids & warm-amber thrust trail)
  - icon_preview.png (Exact ordered Display P3 alpha-over composite of bg -> fg2 -> fg3)

Usage:
  uv run --with pillow --with numpy python3 tools/generate_layered_icon.py
"""
from __future__ import annotations

import base64
import math
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT_DIR = ROOT / "design/assets/app-icon"
TMP_DIR = ROOT / "app/build/icon_tmp"
PLANET_ROSE_GLB = ROOT / "app/src/main/assets/worlds/PlanetRose.glb"
SAHARA_GLB = ROOT / "app/src/main/assets/sahara/Sahara.glb"
SOL_PNG = ROOT / "app/src/main/assets/sahara/sol.png"

# Exact 536-byte Apple Display P3 ICC profile matching PICO Spatial design reference
# (color-reference.png, sha256: 20789fdbea9835251a4f0796c8bf45cbd964896044886540da21ffc7457af0ab).
DISPLAY_P3_ICC_B64 = (
    "AAACGGFwcGwEAAAAbW50clJHQiBYWVogB+YAAQABAAAAAAAAYWNzcEFQUEwAAAAAQVBQTAAAAAAAA"
    "AAAAAAAAAAAAAAAAPbWAAEAAAAA0y1hcHBs7P2jjjiFR8NttL1PetoYLwAAAAAAAAAAAAAAAAAAAA"
    "AAAAAAAAAAAAAAAAAAAAAKZGVzYwAAAPwAAAAwY3BydAAAASwAAABQd3RwdAAAAXwAAAAUclhZWgA"
    "AAZAAAAAUZ1hZWgAAAaQAAAAUYlhZWgAAAbgAAAAUclRSQwAAAcwAAAAgY2hhZAAAAewAAAAsYlRS"
    "QwAAAcwAAAAgZ1RSQwAAAcwAAAAgbWx1YwAAAAAAAAABAAAADGVuVVMAAAAUAAAAHABEAGkAcwBwA"
    "GwAYQB5ACAAUAAzbWx1YwAAAAAAAAABAAAADGVuVVMAAAA0AAAAHABDAG8AcAB5AHIAaQBnAGgAdA"
    "AgAEEAcABwAGwAZQAgAEkAbgBjAC4ALAAgADIAMAAyADJYWVogAAAAAAAA9tUAAQAAAADTLFhZWiA"
    "AAAAAAACD3wAAPb////+7WFlaIAAAAAAAAEq/AACxNwAACrlYWVogAAAAAAAAKDgAABELAADIuXBh"
    "cmEAAAAAAAMAAAACZmYAAPKnAAANWQAAE9AAAApbc2YzMgAAAAAAAQxCAAAF3v//8yYAAAeTAAD9k"
    "P//+6L///2jAAAD3AAAwG4="
)

# Composition anchors in 1024x1024 canvas space (y downward from top-left):
PLANET_CX, PLANET_CY = 592.0, 514.0
SHIP_CX, SHIP_CY = 368.0, 628.0


# ---------------------------------------------------------------------------
# Blender Cycles 3D Pass (executed inside `/opt/homebrew/bin/blender -b`)
# ---------------------------------------------------------------------------
def _blender_render_layers(tmp_dir: Path, samples: int = 64, res: int = 2048) -> None:
    import bmesh
    import bpy
    from mathutils import Euler, Vector

    V = Vector
    tmp_dir.mkdir(parents=True, exist_ok=True)

    def setup_cycles(scene, transparent: bool = True):
        scene.render.engine = "CYCLES"
        scene.cycles.samples = samples
        scene.cycles.max_bounces = 8
        scene.cycles.diffuse_bounces = 4
        scene.cycles.glossy_bounces = 6
        scene.cycles.transmission_bounces = 8
        scene.cycles.transparent_max_bounces = 16
        scene.cycles.use_denoising = True
        scene.render.resolution_x = res
        scene.render.resolution_y = res
        scene.render.resolution_percentage = 100
        scene.render.film_transparent = transparent
        scene.render.image_settings.file_format = "PNG"
        scene.render.image_settings.color_mode = "RGBA"
        scene.render.image_settings.color_depth = "16"
        scene.render.image_settings.compression = 15
        scene.view_settings.view_transform = "AgX"
        try:
            scene.view_settings.look = "AgX - Medium High Contrast"
        except Exception:
            pass
        scene.world = bpy.data.worlds.new("IconSpace")
        bg = scene.world.node_tree.nodes.get("Background")
        if bg is not None:
            bg.inputs["Color"].default_value = (0.008, 0.014, 0.032, 1.0)
            bg.inputs["Strength"].default_value = 0.45

    def point_at(ob, pos, target, roll_rad: float = 0.0):
        ob.location = V(pos)
        q = (V(target) - V(pos)).to_track_quat("-Z", "Y")
        if abs(roll_rad) > 1e-6:
            q = q @ Euler((0.0, 0.0, roll_rad), "XYZ").to_quaternion()
        ob.rotation_euler = q.to_euler()

    def add_softbox(scene, name, pos, target, watts, color, size, height=None, glossy_only=False):
        data = bpy.data.lights.new(name, "AREA")
        data.energy = watts
        data.color = color
        data.size = size
        if height is not None:
            data.shape = "RECTANGLE"
            data.size_y = height
        ob = bpy.data.objects.new(name, data)
        scene.collection.objects.link(ob)
        point_at(ob, pos, target)
        if glossy_only:
            ob.visible_diffuse = False
            ob.visible_shadow = False
        return ob

    def apply_crystal_glass_shader(mat, tint=(0.94, 0.97, 1.0), edge_tint=(0.86, 0.94, 1.0),
                                   base_reflect=0.06, rim_reflect=0.88, rough=0.022):
        """True architectural blown-crystal glass: razor-clear interior + luminous curved Fresnel rim."""
        nt = mat.node_tree
        nt.nodes.clear()
        lw = nt.nodes.new("ShaderNodeLayerWeight")
        lw.inputs["Blend"].default_value = 0.28

        ramp_n = nt.nodes.new("ShaderNodeValToRGB")
        ramp_n.color_ramp.interpolation = "EASE"
        ramp_n.color_ramp.elements[0].position = 0.0
        ramp_n.color_ramp.elements[0].color = (base_reflect, base_reflect, base_reflect, 1.0)
        mid_e = ramp_n.color_ramp.elements.new(0.62)
        mid_e.color = (0.24, 0.24, 0.24, 1.0)
        ramp_n.color_ramp.elements[1].position = 0.94
        ramp_n.color_ramp.elements[1].color = (rim_reflect, rim_reflect, rim_reflect, 1.0)
        nt.links.new(lw.outputs["Facing"], ramp_n.inputs["Fac"])

        tr = nt.nodes.new("ShaderNodeBsdfTransparent")
        tr.inputs["Color"].default_value = (*tint, 1.0)

        gl = nt.nodes.new("ShaderNodeBsdfGlossy")
        gl.inputs["Color"].default_value = (*edge_tint, 1.0)
        gl.inputs["Roughness"].default_value = rough

        # Subtle luminous crystal rim sheen along silhouette grazing angle so glass pops on dark space
        rim_ramp = nt.nodes.new("ShaderNodeValToRGB")
        rim_ramp.color_ramp.interpolation = "EASE"
        rim_ramp.color_ramp.elements[0].position = 0.68
        rim_ramp.color_ramp.elements[0].color = (0.0, 0.0, 0.0, 1.0)
        rim_ramp.color_ramp.elements[1].position = 0.98
        rim_ramp.color_ramp.elements[1].color = (1.0, 1.0, 1.0, 1.0)
        nt.links.new(lw.outputs["Facing"], rim_ramp.inputs["Fac"])

        em = nt.nodes.new("ShaderNodeEmission")
        em.inputs["Color"].default_value = (0.98, 0.93, 0.84, 1.0)
        em.inputs["Strength"].default_value = 0.42

        mix_glass = nt.nodes.new("ShaderNodeMixShader")
        nt.links.new(ramp_n.outputs["Color"], mix_glass.inputs["Fac"])
        nt.links.new(tr.outputs["BSDF"], mix_glass.inputs[1])
        nt.links.new(gl.outputs["BSDF"], mix_glass.inputs[2])

        # Blend thin crystal edge sheen only at extreme grazing angle
        mul_rim = nt.nodes.new("ShaderNodeMath")
        mul_rim.operation = "MULTIPLY"
        mul_rim.inputs[1].default_value = 0.30
        nt.links.new(rim_ramp.outputs["Color"], mul_rim.inputs[0])

        mix_rim = nt.nodes.new("ShaderNodeMixShader")
        nt.links.new(mul_rim.outputs["Value"], mix_rim.inputs["Fac"])
        nt.links.new(mix_glass.outputs["Shader"], mix_rim.inputs[1])
        nt.links.new(em.outputs["Emission"], mix_rim.inputs[2])

        # Shadow rays pass straight through glass so interior rose / pilot stay brilliantly lit!
        lp = nt.nodes.new("ShaderNodeLightPath")
        tr_sh = nt.nodes.new("ShaderNodeBsdfTransparent")
        tr_sh.inputs["Color"].default_value = (1.0, 1.0, 1.0, 1.0)
        mix_sh = nt.nodes.new("ShaderNodeMixShader")
        nt.links.new(lp.outputs["Is Shadow Ray"], mix_sh.inputs["Fac"])
        nt.links.new(mix_rim.outputs["Shader"], mix_sh.inputs[1])
        nt.links.new(tr_sh.outputs["BSDF"], mix_sh.inputs[2])

        out = nt.nodes.new("ShaderNodeOutputMaterial")
        nt.links.new(mix_sh.outputs["Shader"], out.inputs["Surface"])

    # =======================================================================
    # PASS A: Layer 1 (fg2) — B-612 Miniature Planet + Hero Rose & Cloche
    # =======================================================================
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(PLANET_ROSE_GLB))
    scene = bpy.context.scene
    setup_cycles(scene, transparent=True)

    # Hero-scale the Crystal Cloche, Velvet Crimson Rose, Brass Bezel, Rose Stem & Soil Mound
    # so the iconic crowned Rose reads effortlessly at 128px..1024px launcher icon scale!
    BASE_Z = 1.0220
    CROWN_SCALE = 5.05
    pivot = V((0.0, 0.0, BASE_Z))
    crown_sink = V((0.0, 0.0, -0.022))

    for obj_name, full_mesh in [
        ("ClocheDome", True),
        ("CrimsonRose", True),
        ("SepalsAndFoliage", False),
        ("BrassRimAndSpade", False),
        ("Sanctuary", False),
    ]:
        ob = bpy.data.objects.get(obj_name)
        if ob is None:
            continue
        me = ob.data
        for v in me.vertices:
            p = v.co
            in_crown = full_mesh or (
                (p.x * p.x + p.y * p.y) ** 0.5 < (0.032 if obj_name != "Sanctuary" else 0.028)
                and p.z > (1.015 if obj_name != "Sanctuary" else 1.021)
            )
            if in_crown:
                v.co = pivot + (p - pivot) * CROWN_SCALE + crown_sink
        me.update()

    # Hole-free Baobab pruning: remove ONLY whole small stray whisker islands (never punch
    # individual faces out of thick main arches!), keeping every sculptural root arch solid!
    roots_ob = bpy.data.objects.get("BaobabRoots")
    if roots_ob is not None:
        bm = bmesh.new()
        bm.from_mesh(roots_ob.data)
        bm.verts.ensure_lookup_table()
        visited = set()
        drop_verts = []
        for v in bm.verts:
            if v in visited:
                continue
            stack = [v]
            isl = []
            visited.add(v)
            while stack:
                cur = stack.pop()
                isl.append(cur)
                for e in cur.link_edges:
                    o = e.other_vert(cur)
                    if o not in visited:
                        visited.add(o)
                        stack.append(o)
            max_r = max(p.co.length for p in isl)
            # Prune tiny loose whisker twigs & hair-thin stray branches while preserving all main arches
            if len(isl) < 48 or (len(isl) < 88 and max_r > 1.055):
                drop_verts.extend(isl)
        if drop_verts:
            bmesh.ops.delete(bm, geom=drop_verts, context="VERTS")
        bm.to_mesh(roots_ob.data)
        bm.free()
        roots_ob.data.update()

    # Deepen terracotta clay warmth slightly (rich burnt terracotta clay, never pale beige!)
    body_mat = bpy.data.materials.get("RoseCaldera")
    if body_mat:
        nt = body_mat.node_tree
        bsdf = nt.nodes.get("Principled BSDF")
        if bsdf and bsdf.inputs["Base Color"].is_linked:
            src_sock = bsdf.inputs["Base Color"].links[0].from_socket
            hsv = nt.nodes.new("ShaderNodeHueSaturation")
            hsv.inputs["Hue"].default_value = 0.494       # slightly deeper warm terracotta red-ochre
            hsv.inputs["Saturation"].default_value = 1.24
            hsv.inputs["Value"].default_value = 0.80
            nt.links.new(src_sock, hsv.inputs["Color"])
            nt.links.new(hsv.outputs["Color"], bsdf.inputs["Base Color"])

    # Enhance CrimsonRose velvet richness & emerald stem clarity
    rose_mat = bpy.data.materials.get("RoseVelvet")
    if rose_mat:
        bsdf = rose_mat.node_tree.nodes.get("Principled BSDF")
        if bsdf:
            bsdf.inputs["Emission Strength"].default_value = 2.65
            bsdf.inputs["Roughness"].default_value = 0.44
    cloche_mat = bpy.data.materials.get("Cloche crystal")
    if cloche_mat:
        apply_crystal_glass_shader(
            cloche_mat,
            tint=(0.95, 0.97, 1.0),
            edge_tint=(1.0, 0.95, 0.86),
            base_reflect=0.05,
            rim_reflect=0.86,
            rough=0.018,
        )

    # Hide wispy smoke cards so planet silhouette stays razor-clean in icon SDF
    wisps = bpy.data.objects.get("VentWisps")
    if wisps is not None:
        wisps.hide_render = True

    # Rotate whole planet slightly around Z so stepping-stone trail, craters & Baobab arches frame front-on!
    root_empty = bpy.data.objects.new("PlanetRig", None)
    scene.collection.objects.link(root_empty)
    for ob in list(bpy.data.objects):
        if ob.type == "MESH":
            ob.parent = root_empty
    root_empty.rotation_euler = Euler((0.0, 0.0, math.radians(10.0)), "XYZ")

    # Dramatic sunlit terracotta lighting synchronized with upper-left Sun on icon_bg.png!
    add_softbox(scene, "SunKey", (-5.2, -1.8, 3.6), (0.0, 0.0, 0.12), 1120, (1.0, 0.77, 0.48), 1.15)
    add_softbox(scene, "WarmTerminator", (-3.0, -4.6, -1.2), (0.0, 0.0, 0.05), 140, (1.0, 0.56, 0.30), 2.8)
    add_softbox(scene, "SpaceRim", (4.6, 2.4, 1.8), (0.0, 0.0, 0.15), 390, (0.44, 0.66, 1.0), 2.0)
    add_softbox(scene, "UnderBounce", (2.2, -2.0, -4.0), (0.0, 0.0, 0.0), 115, (0.82, 0.42, 0.24), 2.5)
    add_softbox(scene, "CrownKey", (-1.9, -1.7, 2.8), (0.0, 0.0, 1.25), 95, (1.0, 0.88, 0.68), 0.75)
    # Razor-sharp curved crystal specular reflection strips on the Cloche bell jar!
    add_softbox(scene, "ReflLeft", (-0.95, -1.05, 1.50), (0.0, 0.0, 1.26), 190, (1.0, 0.88, 0.64), 0.12, 0.62, glossy_only=True)
    add_softbox(scene, "ReflRight", (0.88, -0.92, 1.42), (0.0, 0.0, 1.26), 130, (0.72, 0.88, 1.0), 0.10, 0.54, glossy_only=True)
    add_softbox(scene, "ReflCrown", (-0.28, -0.82, 2.20), (0.0, 0.0, 1.26), 95, (1.0, 0.95, 0.86), 0.42, 0.16, glossy_only=True)
    # Soft crimson petal inner fill
    petal_light = bpy.data.lights.new("PetalGlow", "POINT")
    petal_light.energy = 1.6
    petal_light.color = (1.0, 0.30, 0.24)
    petal_light.shadow_soft_size = 0.09
    pl_ob = bpy.data.objects.new("PetalGlow", petal_light)
    pl_ob.location = (-0.08, -0.26, 1.32)
    scene.collection.objects.link(pl_ob)

    # Frame B-612 cleanly at (PLANET_CX, PLANET_CY) with planet radius ≈ 226px on 1024 canvas
    cam_data = bpy.data.cameras.new("PlanetCam")
    cam_data.lens = 52.0
    cam_data.sensor_width = 36.0
    cam_data.clip_start = 0.05
    cam_data.shift_x = -(PLANET_CX - 512.0) / 1024.0
    cam_data.shift_y = (PLANET_CY - 512.0) / 1024.0
    cam = bpy.data.objects.new("PlanetCam", cam_data)
    scene.collection.objects.link(cam)
    scene.camera = cam
    elev = math.radians(20.0)
    dist = 6.38
    point_at(cam, (0.0, -dist * math.cos(elev), dist * math.sin(elev)), (0.0, 0.0, 0.11))

    scene.render.filepath = str(tmp_dir / "fg2_planet_raw.png")
    bpy.ops.render.render(write_still=True)

    # =======================================================================
    # PASS B: Layer 2 (fg3) — "The Desert" (Sahara) Bubble-Canopy Spaceship
    # =======================================================================
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(SAHARA_GLB))
    scene = bpy.context.scene
    setup_cycles(scene, transparent=True)

    # Remove Harbor platform completely
    harbor = bpy.data.objects.get("Harbor")
    if harbor is not None:
        bpy.data.objects.remove(harbor, do_unlink=True)

    # Compact semi-retracted landing skids (t=0.58) so rounded skis hug cleanly beneath the hull
    sys.path.insert(0, str(ROOT / "tools/ship"))
    import gear as ship_gear

    ship_gear.pose(bpy.data.objects, 0.58)

    # True crystal-clear blown glass on CanopyGlass so Pilot + Amber Console shine vividly through!
    glass_mat = bpy.data.materials.get("CanopyGlass")
    if glass_mat:
        apply_crystal_glass_shader(
            glass_mat,
            tint=(0.94, 0.97, 1.0),
            edge_tint=(0.88, 0.95, 1.0),
            base_reflect=0.05,
            rim_reflect=0.84,
            rough=0.020,
        )

    # Warm glowing amber cockpit console indicator + cozy golden interior cabin illumination!
    def add_emissive_orb(name, pos, radius, rgb, strength):
        bm_o = bmesh.new()
        bmesh.ops.create_uvsphere(bm_o, u_segments=24, v_segments=16, radius=radius)
        me_o = bpy.data.meshes.new(name)
        bm_o.to_mesh(me_o)
        bm_o.free()
        ob_o = bpy.data.objects.new(name, me_o)
        ob_o.location = V(pos)
        mat_o = bpy.data.materials.new(name + "_Mat")
        nt = mat_o.node_tree
        nt.nodes.clear()
        em = nt.nodes.new("ShaderNodeEmission")
        em.inputs["Color"].default_value = (*rgb, 1.0)
        em.inputs["Strength"].default_value = strength
        out = nt.nodes.new("ShaderNodeOutputMaterial")
        nt.links.new(em.outputs["Emission"], out.inputs["Surface"])
        ob_o.data.materials.append(mat_o)
        scene.collection.objects.link(ob_o)
        return ob_o

    # Warm glowing amber instrument console dot inside bubble dome clearly visible above the sill!
    add_emissive_orb("AmberConsoleDot", (0.12, 1.08, -0.05), 0.13, (1.0, 0.62, 0.14), 24.0)
    # Molten warm-amber throat core inside main engine bell so the thruster mouth glows richly!
    add_emissive_orb("MainEngineCore", (0.0, -3.12, -0.66), 0.48, (1.0, 0.76, 0.24), 14.0)
    for sx in (-1.0, 1.0):
        for sz in (0.26, -1.37):
            add_emissive_orb(f"AuxCore_{sx}_{sz}", (sx * 1.60, -2.56, sz), 0.21, (1.0, 0.70, 0.20), 12.0)
    cabin_pt = bpy.data.lights.new("CabinAmber", "POINT")
    cabin_pt.energy = 320.0
    cabin_pt.color = (1.0, 0.64, 0.20)
    cabin_pt.shadow_soft_size = 0.35
    cabin_ob = bpy.data.objects.new("CabinAmber", cabin_pt)
    cabin_ob.location = (0.0, 0.75, -0.10)
    scene.collection.objects.link(cabin_ob)

    # Secondary gentle face fill light on Pilot helmet inside the bubble canopy
    pilot_pt = bpy.data.lights.new("PilotFill", "POINT")
    pilot_pt.energy = 110.0
    pilot_pt.color = (0.95, 0.88, 0.78)
    pilot_pt.shadow_soft_size = 0.45
    pilot_ob = bpy.data.objects.new("PilotFill", pilot_pt)
    pilot_ob.location = (-0.55, 0.80, 0.28)
    scene.collection.objects.link(pilot_ob)

    # Sculpted fiery warm-amber plasma engine thrust plumes tapering cleanly INSIDE safe circle!
    def make_plume_material(name, core_rgb, mid_rgb, tip_rgb, strength, edge_pow=1.8):
        mat = bpy.data.materials.new(name)
        nt = mat.node_tree
        nt.nodes.clear()
        tex = nt.nodes.new("ShaderNodeTexCoord")
        sep = nt.nodes.new("ShaderNodeSeparateXYZ")
        nt.links.new(tex.outputs["Generated"], sep.inputs["Vector"])

        # Smooth B-spline axial fade: bright at throat (0.0), vanishing completely by 0.78 (elements[-1]!)
        ramp_a = nt.nodes.new("ShaderNodeValToRGB")
        ramp_a.color_ramp.interpolation = "B_SPLINE"
        ramp_a.color_ramp.elements[0].position = 0.0
        ramp_a.color_ramp.elements[0].color = (0.96, 0.96, 0.96, 1.0)
        ramp_a.color_ramp.elements[-1].position = 0.80
        ramp_a.color_ramp.elements[-1].color = (0.0, 0.0, 0.0, 1.0)
        e1 = ramp_a.color_ramp.elements.new(0.22)
        e1.color = (0.72, 0.72, 0.72, 1.0)
        e2 = ramp_a.color_ramp.elements.new(0.48)
        e2.color = (0.20, 0.20, 0.20, 1.0)
        nt.links.new(sep.outputs["Z"], ramp_a.inputs["Fac"])

        # Velvety soft radial feathering via Facing^edge_pow
        lw = nt.nodes.new("ShaderNodeLayerWeight")
        lw.inputs["Blend"].default_value = 0.50
        inv = nt.nodes.new("ShaderNodeMath")
        inv.operation = "SUBTRACT"
        inv.inputs[0].default_value = 1.0
        nt.links.new(lw.outputs["Facing"], inv.inputs[1])
        pow_n = nt.nodes.new("ShaderNodeMath")
        pow_n.operation = "POWER"
        pow_n.inputs[1].default_value = edge_pow
        nt.links.new(inv.outputs["Value"], pow_n.inputs[0])

        mul = nt.nodes.new("ShaderNodeMath")
        mul.operation = "MULTIPLY"
        nt.links.new(ramp_a.outputs["Color"], mul.inputs[0])
        nt.links.new(pow_n.outputs["Value"], mul.inputs[1])

        ramp_c = nt.nodes.new("ShaderNodeValToRGB")
        ramp_c.color_ramp.elements[0].position = 0.0
        ramp_c.color_ramp.elements[0].color = (*core_rgb, 1.0)
        ramp_c.color_ramp.elements[-1].position = 0.78
        ramp_c.color_ramp.elements[-1].color = (*tip_rgb, 1.0)
        ec_m = ramp_c.color_ramp.elements.new(0.30)
        ec_m.color = (*mid_rgb, 1.0)
        nt.links.new(sep.outputs["Z"], ramp_c.inputs["Fac"])

        em = nt.nodes.new("ShaderNodeEmission")
        em.inputs["Strength"].default_value = strength
        nt.links.new(ramp_c.outputs["Color"], em.inputs["Color"])
        tr = nt.nodes.new("ShaderNodeBsdfTransparent")
        mix = nt.nodes.new("ShaderNodeMixShader")
        nt.links.new(mul.outputs["Value"], mix.inputs["Fac"])
        nt.links.new(tr.outputs["BSDF"], mix.inputs[1])
        nt.links.new(em.outputs["Emission"], mix.inputs[2])
        out = nt.nodes.new("ShaderNodeOutputMaterial")
        nt.links.new(mix.outputs["Shader"], out.inputs["Surface"])
        return mat

    def add_thruster_plume(name, origin, r_base, length, mat_core, mat_outer):
        for tag, r_mul, len_mul, mat in [
            ("Core", 0.52, 0.56, mat_core),
            ("Outer", 0.94, 1.00, mat_outer),
        ]:
            bm_p = bmesh.new()
            segs, rings = 28, 18
            loops = []
            for j in range(rings + 1):
                t = j / rings
                # Smooth aerodynamic teardrop taper with rounded tip
                rad = r_base * r_mul * math.sin(math.pi * (0.16 + 0.84 * (1.0 - t)) * 0.5) * ((1.0 - t * t) ** 0.55)
                rad = max(0.012 * r_base, rad)
                z_local = t * length * len_mul
                ring = [
                    bm_p.verts.new(V((rad * math.cos(i * math.tau / segs), rad * math.sin(i * math.tau / segs), z_local)))
                    for i in range(segs)
                ]
                loops.append(ring)
            for j in range(rings):
                for i in range(segs):
                    k = (i + 1) % segs
                    bm_p.faces.new((loops[j][i], loops[j][k], loops[j + 1][k], loops[j + 1][i]))
            bmesh.ops.recalc_face_normals(bm_p, faces=bm_p.faces)
            me_p = bpy.data.meshes.new(f"{name}_{tag}")
            bm_p.to_mesh(me_p)
            bm_p.free()
            for poly in me_p.polygons:
                poly.use_smooth = True
            ob_p = bpy.data.objects.new(f"{name}_{tag}", me_p)
            ob_p.location = V(origin)
            ob_p.rotation_euler = Euler((math.radians(90.0), 0.0, 0.0), "XYZ")
            ob_p.data.materials.append(mat)
            ob_p.visible_shadow = False
            scene.collection.objects.link(ob_p)

    # Rich fiery warm-amber plasma colors (hot golden throat -> blazing amber -> deep ember tail!)
    mat_plume_core = make_plume_material(
        "PlumeCore", (1.0, 0.88, 0.36), (1.0, 0.50, 0.06), (0.95, 0.20, 0.01), strength=9.5, edge_pow=1.7
    )
    mat_plume_outer = make_plume_material(
        "PlumeOuter", (1.0, 0.54, 0.08), (0.95, 0.26, 0.02), (0.65, 0.08, 0.01), strength=5.4, edge_pow=2.2
    )

    # Compact fiery plumes tapering 100% smoothly to invisible well inside safe icon circle!
    add_thruster_plume("MainPlume", (0.0, -3.42, -0.66), 0.65, 2.75, mat_plume_core, mat_plume_outer)
    for sx in (-1.0, 1.0):
        for sz in (0.26, -1.37):
            add_thruster_plume(f"AuxPlume_{sx}_{sz}", (sx * 1.60, -2.80, sz), 0.31, 1.55, mat_plume_core, mat_plume_outer)

    # Parent all ship parts & flames to hero rig
    ship_rig = bpy.data.objects.new("ShipRig", None)
    scene.collection.objects.link(ship_rig)
    for ob in list(bpy.data.objects):
        if ob.type in ("MESH", "LIGHT") and ob is not ship_rig:
            ob.parent = ship_rig

    # Iconic 3/4 climbing hero pose flying diagonally UP-RIGHT toward B-612:
    # yaw=-54° reveals BOTH the huge gleaming Bubble Canopy + Astronaut + Amber Console AND the
    # riveted oxidized brass/iron fuselage, wings, dorsal fin, rounded skids & blazing exhaust bells!
    ship_rig.rotation_euler = Euler(
        (math.radians(24.0), math.radians(-14.0), math.radians(-54.0)),
        "ZXY",
    )

    # Studio hero lighting harmonized with the upper-left Sun!
    add_softbox(scene, "SunKey", (-7.5, -6.5, 8.2), (0.0, -0.4, -0.7), 2350, (1.0, 0.80, 0.52), 2.8)
    add_softbox(scene, "CanopySunCatch", (-3.8, -8.8, 6.2), (1.0, 0.2, -0.1), 1600, (1.0, 0.90, 0.72), 0.85, 2.2, glossy_only=True)
    add_softbox(scene, "CanopySkyArc", (5.8, -6.8, 5.5), (1.0, 0.2, -0.1), 1050, (0.64, 0.84, 1.0), 1.1, 2.8, glossy_only=True)
    add_softbox(scene, "SpaceRim", (9.2, 3.2, 4.0), (0.0, -0.4, -0.6), 1350, (0.48, 0.72, 1.0), 3.4)
    add_softbox(scene, "WarmFill", (-5.5, -8.0, -4.2), (0.0, -0.4, -0.8), 440, (1.0, 0.58, 0.26), 3.2)
    add_softbox(scene, "ExhaustGlow", (-4.8, -1.8, -3.2), (-1.2, -0.5, -1.0), 620, (1.0, 0.50, 0.12), 2.2)

    cam_data = bpy.data.cameras.new("ShipCam")
    cam_data.lens = 48.0
    cam_data.sensor_width = 36.0
    cam_data.clip_start = 0.05
    cam_data.shift_x = -(SHIP_CX - 512.0) / 1024.0
    cam_data.shift_y = (SHIP_CY - 512.0) / 1024.0
    cam = bpy.data.objects.new("ShipCam", cam_data)
    scene.collection.objects.link(cam)
    scene.camera = cam
    point_at(cam, (0.0, -19.8, 3.4), (0.2, -0.4, -0.85))

    scene.render.filepath = str(tmp_dir / "fg3_ship_raw.png")
    bpy.ops.render.render(write_still=True)


# ---------------------------------------------------------------------------
# Display P3 Color Math, 4x Supersampled Cosmic Background & Final Assembly
# ---------------------------------------------------------------------------
def _srgb_to_linear(c):
    import numpy as np
    c = np.clip(c, 0.0, 1.0)
    return np.where(c <= 0.04045, c / 12.92, ((c + 0.055) / 1.055) ** 2.4)


def _linear_to_p3_oetf(c):
    """Display P3 uses the sRGB transfer function over D65 DCI-P3 primaries."""
    import numpy as np
    c = np.clip(c, 0.0, 1.0)
    return np.where(c <= 0.0031308, 12.92 * c, 1.055 * (c ** (1.0 / 2.4)) - 0.055)


def _linear_srgb_to_linear_p3(rgb_lin):
    import numpy as np
    mat = np.array(
        [
            [0.8224621, 0.1775380, 0.0000000],
            [0.0331941, 0.9668058, 0.0000000],
            [0.0170827, 0.0723974, 0.9105199],
        ],
        dtype=np.float32,
    )
    return np.einsum("...j,ij->...i", rgb_lin, mat)


def _enrich_p3_gamut(rgb_p3_lin, chroma_boost: float = 0.10):
    """Genuine Display P3 wide-gamut saturation enrichment around P3 luminance."""
    import numpy as np
    lum = (
        0.2289746 * rgb_p3_lin[..., 0:1]
        + 0.6917385 * rgb_p3_lin[..., 1:2]
        + 0.0792869 * rgb_p3_lin[..., 2:3]
    )
    return np.clip(lum + (rgb_p3_lin - lum) * (1.0 + chroma_boost), 0.0, 1.0)


def _exact_circle_alpha_1024(sub: int = 16):
    """Analytic 16x16 subpixel coverage mask for circle center (512, 512), radius 512.

    Guarantees:
      - alpha == 255 strictly for all pixel centers d <= 511
      - alpha == 0   strictly for all pixel centers d >= 513
      - smooth coverage AA exclusively in 511 < d < 513
    """
    import numpy as np

    size = 1024
    y, x = np.mgrid[0:size, 0:size].astype(np.float32)
    dx_c = x + 0.5 - 512.0
    dy_c = y + 0.5 - 512.0
    d_c = np.hypot(dx_c, dy_c)

    alpha = np.zeros((size, size), dtype=np.uint8)
    alpha[d_c <= 511.0] = 255

    band = (d_c > 511.0) & (d_c < 513.0)
    by, bx = np.nonzero(band)
    offs = (np.arange(sub, dtype=np.float32) + 0.5) / sub
    ox, oy = np.meshgrid(offs, offs)
    ox = ox.ravel()[None, :]
    oy = oy.ravel()[None, :]

    px = bx[:, None].astype(np.float32) + ox - 512.0
    py = by[:, None].astype(np.float32) + oy - 512.0
    cov = np.mean((px * px + py * py) <= (512.0 * 512.0), axis=1)
    alpha[by, bx] = np.clip(np.rint(cov * 255.0), 0, 255).astype(np.uint8)
    return alpha


def _render_cosmic_bg_4k():
    """Render full-bleed 4096x4096 cosmic background in Linear Display P3.

    Features:
      - Rich diagonal cosmic indigo-midnight gradient along theta = 155° (#081024 -> #102046)
      - Seamless radiant upper-left golden Sun & volumetric corona (#F2B862 / #E08944) using sol.png
      - Crisp multi-magnitude distant stars with delicate 4-point diffraction sparkles
      - Delicate faint golden orbital arcs sweeping across space
    """
    import numpy as np
    from PIL import Image

    S = 4096
    yy, xx = np.mgrid[0:S, 0:S].astype(np.float32)
    nx = (xx + 0.5) / S
    ny = (yy + 0.5) / S

    # 1. Diagonal cosmic indigo-midnight gradient (theta = 155°: axis (sin 155°, -cos 155°))
    theta = math.radians(155.0)
    gx, gy = math.sin(theta), -math.cos(theta)
    diag = np.clip((nx - 0.5) * gx + (ny - 0.5) * gy + 0.5, 0.0, 1.0)

    c_indigo_deep = _srgb_to_linear(np.array([0x06 / 255.0, 0x0C / 255.0, 0x1E / 255.0], dtype=np.float32))
    c_indigo_mid = _srgb_to_linear(np.array([0x0C / 255.0, 0x19 / 255.0, 0x3C / 255.0], dtype=np.float32))
    c_nebula_blue = _srgb_to_linear(np.array([0x16 / 255.0, 0x26 / 255.0, 0x52 / 255.0], dtype=np.float32))

    neb = np.exp(-(((nx - 0.68) / 0.44) ** 2 + ((ny - 0.66) / 0.44) ** 2))
    bg_lin = (
        c_indigo_deep * (1.0 - 0.65 * diag[..., None])
        + c_indigo_mid * (0.65 * diag[..., None])
        + (c_nebula_blue - c_indigo_deep) * (0.24 * neb[..., None])
    )

    # 2. Seamless Radiant Golden Solar Corona & Photosphere in upper-left (NO dark halo ring!)
    sun_x, sun_y = 0.125, 0.138
    dx_s = nx - sun_x
    dy_s = ny - sun_y
    d_raw = np.hypot(dx_s, dy_s)

    c_gold_mid = _srgb_to_linear(np.array([0xF2 / 255.0, 0xB8 / 255.0, 0x62 / 255.0], dtype=np.float32))
    c_amber = _srgb_to_linear(np.array([0xE0 / 255.0, 0x89 / 255.0, 0x44 / 255.0], dtype=np.float32))
    c_warm_haze = _srgb_to_linear(np.array([0xA8 / 255.0, 0x4E / 255.0, 0x1A / 255.0], dtype=np.float32))

    # Smooth exponential golden solar atmospheric glow fading naturally into deep indigo space
    glow_broad = np.exp(-((d_raw / 0.44) ** 1.35))
    glow_mid = np.exp(-((d_raw / 0.25) ** 1.65))
    bg_lin += c_warm_haze * (0.26 * glow_broad[..., None]) + c_amber * (0.48 * glow_mid[..., None])

    # Composite our actual high-res sol.png sprite additively over the smooth corona!
    if SOL_PNG.exists():
        sprite_span = 0.72  # fraction of 4096 canvas covered by the full sol.png sprite (sun disc r ≈ 0.195)
        sprite_px = int(round(sprite_span * S))
        with Image.open(SOL_PNG) as sol_im:
            sol_resized = sol_im.convert("RGB").resize((sprite_px, sprite_px), resample=Image.Resampling.BICUBIC)
            sol_arr = np.asarray(sol_resized, dtype=np.float32) / 255.0
        sol_lin = _linear_srgb_to_linear_p3(_srgb_to_linear(sol_arr))

        # Place sprite centered at (sun_x * S, sun_y * S) cleanly clipped to [0, S)
        cx_s = int(round(sun_x * S))
        cy_s = int(round(sun_y * S))
        x0_dst = cx_s - sprite_px // 2
        y0_dst = cy_s - sprite_px // 2
        x1_dst = x0_dst + sprite_px
        y1_dst = y0_dst + sprite_px

        sx0 = max(0, -x0_dst)
        sy0 = max(0, -y0_dst)
        dx0 = max(0, x0_dst)
        dy0 = max(0, y0_dst)
        dx1 = min(S, x1_dst)
        dy1 = min(S, y1_dst)
        sx1 = sx0 + (dx1 - dx0)
        sy1 = sy0 + (dy1 - dy0)
        if dx1 > dx0 and dy1 > dy0:
            # Smooth feather near sprite edge so zero rectangular seam ever appears
            patch = sol_lin[sy0:sy1, sx0:sx1]
            # Screen/additive blend: luminous plasma disc & fiery prominences glow organically!
            bg_lin[dy0:dy1, dx0:dx1] += patch * 1.12

    # 3. Delicate faint golden orbital arcs sweeping gracefully across space
    for (ocx, ocy, rx, ry, rot_deg, width_px, opacity) in [
        (0.125, 0.138, 0.72, 0.65, -16.0, 4.0, 0.22),
        (0.125, 0.138, 0.90, 0.81, -16.0, 3.0, 0.13),
    ]:
        ca, sa = math.cos(math.radians(rot_deg)), math.sin(math.radians(rot_deg))
        ex = (nx - ocx) * ca + (ny - ocy) * sa
        ey = -(nx - ocx) * sa + (ny - ocy) * ca
        ell = np.hypot(ex / rx, ey / ry)
        dist_px = np.abs(ell - 1.0) * (0.5 * (rx + ry) * S)
        arc = np.exp(-((dist_px / width_px) ** 2))
        arc *= np.clip((d_raw - 0.25) / 0.16, 0.0, 1.0)
        bg_lin += c_gold_mid * (arc * opacity)[..., None]

    # 4. Crisp multi-magnitude distant starfield (deterministic seed)
    rng = np.random.default_rng(6122026)
    for count, r_min, r_max, b_min, b_max, sparkle_prob in [
        (400, 1.6, 3.2, 0.20, 0.58, 0.0),
        (120, 3.2, 5.2, 0.52, 0.92, 0.0),
        (16, 5.2, 8.2, 0.82, 1.28, 0.65),
    ]:
        sx_arr = rng.uniform(0.02, 0.98, count)
        sy_arr = rng.uniform(0.02, 0.98, count)
        sr_arr = rng.uniform(r_min, r_max, count)
        sb_arr = rng.uniform(b_min, b_max, count)
        temp_arr = rng.uniform(0.0, 1.0, count)
        for sx, sy, sr, sb, temp in zip(sx_arr, sy_arr, sr_arr, sb_arr, temp_arr):
            if math.hypot(sx - sun_x, sy - sun_y) < 0.25:
                continue
            cx_i, cy_i = int(sx * S), int(sy * S)
            has_sp = rng.random() < sparkle_prob
            pad = int(sr * (7.0 if has_sp else 3.2)) + 2
            x0, x1 = max(0, cx_i - pad), min(S, cx_i + pad + 1)
            y0, y1 = max(0, cy_i - pad), min(S, cy_i + pad + 1)
            if x0 >= x1 or y0 >= y1:
                continue
            ly = (np.arange(y0, y1, dtype=np.float32)[:, None] + 0.5) - sy * S
            lx = (np.arange(x0, x1, dtype=np.float32)[None, :] + 0.5) - sx * S
            r2 = lx * lx + ly * ly
            core = np.exp(-r2 / (sr * sr * 0.42)) + 0.26 * np.exp(-r2 / (sr * sr * 2.1))
            if has_sp:
                sp_len = sr * 5.0
                sp_w = sr * 0.44
                cross = (
                    np.exp(-((ly / sp_w) ** 2 + (lx / sp_len) ** 2))
                    + np.exp(-((lx / sp_w) ** 2 + (ly / sp_len) ** 2))
                ) * 0.58
                core = core + cross
            if temp < 0.45:
                scol = np.array([1.00, 0.90, 0.72], dtype=np.float32)
            elif temp < 0.80:
                scol = np.array([0.96, 0.97, 1.00], dtype=np.float32)
            else:
                scol = np.array([0.72, 0.86, 1.00], dtype=np.float32)
            bg_lin[y0:y1, x0:x1] += (core * sb)[..., None] * scol

    # Smooth highlight shoulder so solar core stays glowing gold without clipping harsh flat white
    bg_lin = bg_lin / (1.0 + 0.14 * bg_lin) * 1.14
    bg_lin = _enrich_p3_gamut(np.clip(bg_lin, 0.0, 1.0), chroma_boost=0.07)
    bg_p3 = np.clip(np.rint(_linear_to_p3_oetf(bg_lin) * 255.0), 0, 255).astype(np.uint8)
    return bg_p3


def _render_signal_waves_4k():
    """Render delicate glowing golden concentric acoustic signal wave arcs behind B-612 at 4096x4096.

    Returns premultiplied Linear Display P3 RGBA float32 (4096, 4096, 4).
    """
    import numpy as np

    S = 4096
    yy, xx = np.mgrid[0:S, 0:S].astype(np.float32)
    x = (xx + 0.5) * 0.25
    y = (yy + 0.5) * 0.25

    dx = x - PLANET_CX
    dy = y - PLANET_CY
    r = np.hypot(dx, dy)
    ang = np.arctan2(dy, dx)

    # Smoothly vanish inside safe circle margin so NO wave touches or clips the circular edge
    r_icon = np.hypot(x - 512.0, y - 512.0)
    safe_fade = np.clip((488.0 - r_icon) / 62.0, 0.0, 1.0)
    safe_fade = safe_fade * safe_fade * (3.0 - 2.0 * safe_fade)

    # Gentle poetic harmonic standing-wave ripple along equatorial azimuth
    lobe = 0.35 + 0.65 * (np.cos(ang) ** 2)
    harmonic = (2.6 * np.sin(8.0 * ang + 0.3) + 1.2 * np.cos(14.0 * ang - 0.7)) * lobe

    alpha_acc = np.zeros((S, S), dtype=np.float32)
    glow_acc = np.zeros((S, S), dtype=np.float32)

    ring_specs = [
        (256.0, 2.2, 0.64, 1.00),
        (292.0, 2.1, 0.52, 0.90),
        (330.0, 1.9, 0.38, 0.80),
        (370.0, 1.8, 0.25, 0.68),
        (412.0, 1.7, 0.14, 0.55),
    ]
    for rad_0, w_core, peak_a, mod_scale in ring_specs:
        dr = r - (rad_0 + harmonic * mod_scale)
        line = np.exp(-((dr / w_core) ** 2))
        halo = np.exp(-((dr / (w_core * 4.4)) ** 2)) * 0.30
        # Keep the crown behind the Crystal Cloche clean so the glass & Crimson Rose silhouette pop!
        top_quiet = 1.0 - 0.52 * np.exp(-(((ang + math.pi * 0.5) / 0.44) ** 2))
        ring_a = (line + halo) * peak_a * top_quiet
        alpha_acc = np.maximum(alpha_acc, ring_a)
        glow_acc += (line * 0.90 + halo * 0.50) * peak_a * top_quiet

    # Soft warm golden halo kissing the edge of B-612
    rim_aura = np.exp(-(((r - 234.0) / 42.0) ** 2)) * 0.20
    alpha_tot = np.clip((alpha_acc + rim_aura) * safe_fade, 0.0, 0.80)

    c_gold_bright = _srgb_to_linear(np.array([0xFF / 255.0, 0xEA / 255.0, 0xA2 / 255.0], dtype=np.float32))
    c_gold_warm = _srgb_to_linear(np.array([0xF2 / 255.0, 0xB4 / 255.0, 0x52 / 255.0], dtype=np.float32))
    t_core = np.clip(glow_acc * 1.45, 0.0, 1.0)[..., None]
    col_lin = c_gold_warm * (1.0 - t_core) + c_gold_bright * t_core
    out = np.empty((S, S, 4), dtype=np.float32)
    out[..., :3] = col_lin * alpha_tot[..., None]
    out[..., 3] = alpha_tot
    return out


def _load_blender_pass_to_4k_p3_premul(raw_path: Path, chroma_boost: float = 0.12):
    """Load 2048x2048 16-bit RGBA PNG from Cycles -> 4096x4096 premultiplied Linear Display P3."""
    import numpy as np
    from PIL import Image

    with Image.open(raw_path) as im:
        rgba = np.asarray(im.convert("RGBA"), dtype=np.float32) / 255.0

    rgb_lin = _srgb_to_linear(rgba[..., :3])
    rgb_p3_lin = _enrich_p3_gamut(_linear_srgb_to_linear_p3(rgb_lin), chroma_boost=chroma_boost)
    a = np.clip(rgba[..., 3:4], 0.0, 1.0)
    premul_2k = np.concatenate([rgb_p3_lin * a, a], axis=-1)

    if premul_2k.shape[0] != 4096:
        channels = []
        for ch in range(4):
            pil_ch = Image.fromarray(premul_2k[..., ch], mode="F")
            pil_up = pil_ch.resize((4096, 4096), resample=Image.Resampling.BICUBIC)
            channels.append(np.clip(np.asarray(pil_up, dtype=np.float32), 0.0, 1.0))
        premul_4k = np.stack(channels, axis=-1)
    else:
        premul_4k = premul_2k
    return premul_4k


def _add_ship_exhaust_halo_4k(ship_premul_4k):
    """Add a silky fiery warm-amber volumetric aura behind Sahara's shortened exhaust trail."""
    import numpy as np

    S = 4096
    yy, xx = np.mgrid[0:S, 0:S].astype(np.float32)
    x = (xx + 0.5) * 0.25
    y = (yy + 0.5) * 0.25

    ex_cx, ex_cy = SHIP_CX - 110.0, SHIP_CY + 72.0
    ang = math.radians(-30.0)
    ca, sa = math.cos(ang), math.sin(ang)
    u = (x - ex_cx) * ca + (y - ex_cy) * sa
    v = -(x - ex_cx) * sa + (y - ex_cy) * ca
    halo = np.exp(-((u / 106.0) ** 2 + (v / 50.0) ** 2)) * 0.46

    # Strictly vanish well before the circular rim (474px) so ZERO flat clipping ever occurs!
    r_icon = np.hypot(x - 512.0, y - 512.0)
    safe = np.clip((476.0 - r_icon) / 56.0, 0.0, 1.0)
    safe = safe * safe * (3.0 - 2.0 * safe)
    a_h = halo * safe

    c_amber_glow = _srgb_to_linear(np.array([0xFF / 255.0, 0x98 / 255.0, 0x28 / 255.0], dtype=np.float32))
    a_ship = ship_premul_4k[..., 3:4]
    out_rgb = ship_premul_4k[..., :3] + (c_amber_glow * a_h[..., None]) * (1.0 - a_ship)
    out_a = a_ship + a_h[..., None] * (1.0 - a_ship)
    return np.concatenate([np.clip(out_rgb, 0.0, 1.0), np.clip(out_a, 0.0, 1.0)], axis=-1)


def _premul_4k_to_straight_1k_p3(premul_4k, circle_alpha_1k):
    """Lanczos-downsample 4096x4096 premultiplied Linear P3 -> 1024x1024 straight Display P3 uint8 RGBA."""
    import numpy as np
    from PIL import Image

    down = []
    for ch in range(4):
        pil_f = Image.fromarray(premul_4k[..., ch].astype(np.float32), mode="F")
        pil_1k = pil_f.resize((1024, 1024), resample=Image.Resampling.LANCZOS)
        down.append(np.clip(np.asarray(pil_1k, dtype=np.float32), 0.0, 1.0))
    p_rgb = np.stack(down[:3], axis=-1)
    p_a = down[3]

    eps = 1e-5
    straight_lin = np.where(p_a[..., None] > eps, p_rgb / np.maximum(p_a[..., None], eps), 0.0)
    straight_lin = np.clip(straight_lin, 0.0, 1.0)
    straight_p3 = _linear_to_p3_oetf(straight_lin)

    final_a = np.clip(np.rint(p_a * circle_alpha_1k.astype(np.float32)), 0, 255).astype(np.uint8)
    rgb_u8 = np.clip(np.rint(straight_p3 * 255.0), 0, 255).astype(np.uint8)
    rgb_u8[final_a == 0] = 0
    return np.concatenate([rgb_u8, final_a[..., None]], axis=-1)


def _load_display_p3_icc() -> bytes:
    """Return the exact 536-byte PICO Display P3 reference ICC profile."""
    from PIL import Image

    for candidate in [
        ROOT / ".agents/skills/pico-spatial-app-designer/design/design-reference/app-icon/references/color-reference.png",
    ]:
        if candidate.is_file():
            with Image.open(candidate) as im:
                icc = im.info.get("icc_profile")
                if icc:
                    return icc
    return base64.b64decode(DISPLAY_P3_ICC_B64)


def _save_p3_png(path: Path, rgba_u8, icc_bytes: bytes) -> None:
    from PIL import Image

    im = Image.fromarray(rgba_u8, mode="RGBA")
    path.parent.mkdir(parents=True, exist_ok=True)
    im.save(path, format="PNG", icc_profile=icc_bytes, optimize=True)


def build_icon(samples: int = 64, reuse_blender: bool = False) -> None:
    import numpy as np
    from PIL import Image

    TMP_DIR.mkdir(parents=True, exist_ok=True)
    fg2_raw = TMP_DIR / "fg2_planet_raw.png"
    fg3_raw = TMP_DIR / "fg3_ship_raw.png"

    if not (reuse_blender and fg2_raw.exists() and fg3_raw.exists()):
        blender = shutil.which("blender") or "/opt/homebrew/bin/blender"
        cmd = [
            blender,
            "-b",
            "--python-exit-code",
            "1",
            "--python",
            str(Path(__file__).resolve()),
            "--",
            "--blender-pass",
            str(TMP_DIR),
            "--samples",
            str(samples),
        ]
        print("[ICON] Running Blender Cycles 3D render pass...", flush=True)
        subprocess.run(cmd, check=True)

    print("[ICON] Compositing 4096x4096 Display P3 layers -> 1024x1024...", flush=True)
    icc = _load_display_p3_icc()
    circle_alpha = _exact_circle_alpha_1024(sub=16)

    # Layer 0: Background (icon_bg.png) — full-bleed 4K RGB -> Lanczos 1K + exact circle alpha
    bg_rgb_4k = _render_cosmic_bg_4k()
    bg_rgb_1k = np.asarray(
        Image.fromarray(bg_rgb_4k, mode="RGB").resize((1024, 1024), resample=Image.Resampling.LANCZOS),
        dtype=np.uint8,
    )
    bg_rgba_1k = np.concatenate([bg_rgb_1k, circle_alpha[..., None]], axis=-1)
    bg_rgba_1k[circle_alpha == 0, :3] = 0

    # Layer 1: Midground Hero Planet B-612 + Golden Signal Waves (icon_fg2.png)
    waves_4k = _render_signal_waves_4k()
    planet_4k = _load_blender_pass_to_4k_p3_premul(fg2_raw, chroma_boost=0.14)
    a_p = planet_4k[..., 3:4]
    fg2_premul_4k = np.concatenate(
        [
            np.clip(planet_4k[..., :3] + waves_4k[..., :3] * (1.0 - a_p), 0.0, 1.0),
            np.clip(a_p + waves_4k[..., 3:4] * (1.0 - a_p), 0.0, 1.0),
        ],
        axis=-1,
    )
    fg2_rgba_1k = _premul_4k_to_straight_1k_p3(fg2_premul_4k, circle_alpha)

    # Layer 2: Foreground Hero Spaceship Sahara (icon_fg3.png)
    ship_4k = _load_blender_pass_to_4k_p3_premul(fg3_raw, chroma_boost=0.12)
    fg3_premul_4k = _add_ship_exhaust_halo_4k(ship_4k)
    fg3_rgba_1k = _premul_4k_to_straight_1k_p3(fg3_premul_4k, circle_alpha)

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    for existing in list(OUT_DIR.iterdir()):
        if existing.name not in {"icon_bg.png", "icon_fg2.png", "icon_fg3.png", "icon_preview.png"}:
            if existing.is_file():
                existing.unlink()

    _save_p3_png(OUT_DIR / "icon_bg.png", bg_rgba_1k, icc)
    _save_p3_png(OUT_DIR / "icon_fg2.png", fg2_rgba_1k, icc)
    _save_p3_png(OUT_DIR / "icon_fg3.png", fg3_rgba_1k, icc)

    # Exact ordered alpha-over composite from the final saved Display P3 PNG layers
    with (
        Image.open(OUT_DIR / "icon_bg.png") as im_bg,
        Image.open(OUT_DIR / "icon_fg2.png") as im_fg2,
        Image.open(OUT_DIR / "icon_fg3.png") as im_fg3,
    ):
        comp = Image.alpha_composite(im_bg.convert("RGBA"), im_fg2.convert("RGBA"))
        comp = Image.alpha_composite(comp, im_fg3.convert("RGBA"))
        comp.save(OUT_DIR / "icon_preview.png", format="PNG", icc_profile=icc, optimize=True)

    for fn in ("icon_bg.png", "icon_fg2.png", "icon_fg3.png", "icon_preview.png"):
        p = OUT_DIR / fn
        print(f"[ICON] Wrote {p.relative_to(ROOT)} ({p.stat().st_size:,} bytes)", flush=True)


def main(argv: list[str]) -> None:
    if "--blender-pass" in argv:
        idx = argv.index("--blender-pass")
        tmp_dir = Path(argv[idx + 1])
        samples = int(argv[argv.index("--samples") + 1]) if "--samples" in argv else 64
        _blender_render_layers(tmp_dir, samples=samples, res=2048)
        return

    samples = int(argv[argv.index("--samples") + 1]) if "--samples" in argv else 64
    reuse = "--reuse-blender" in argv
    build_icon(samples=samples, reuse_blender=reuse)


if __name__ == "__main__":
    main(sys.argv[1:])
