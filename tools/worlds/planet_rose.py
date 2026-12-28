"""The rose of B-612. Unit sphere scaled to 40 m/R in v1.3 Showcase. Blender +Z is the summit."""
import json
import random
import struct
import sys
from math import asin, atan2, cos, pi, sin, sqrt, tau
from pathlib import Path

import bmesh
import bpy
import numpy as np
from mathutils import Matrix
from mathutils.bvhtree import BVHTree

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parent))
import common
from common import (
    LOOKDEV, WORLDS_ASSETS, V, X, Y, Z, add_cyl, add_glass_mat, add_lathe, add_rock,
    add_sphere, add_tube, build_uv_sphere, export_glb, fbm3,
    link_mesh, make_planet_material, quantize_normal_map, quantize_orm_map, ridged3,
    save_indexed_png, save_jpg, spherical_height_to_normal, surface_frame, textured_prop_mat,
)

rng = random.Random(61202)
WORLD_R = 40.0       # Runtime world radius in metres (v1.3 Showcase)
SEGS = 176
RINGS = 96

# Calibrated human-scale Rose Sanctuary at R=40.0 m:
# - Sculpted layered terracotta rock pedestal rises to BASE = 1.0220 (0.88 m above summit)
# - Crystal Glass Cloche sits at CLOCHE = 0.0700 (2.80 m tall), radius = 0.0265 (2.12 m diameter)
# - Glowing Velvet Crimson Rose blossom heart sits at exact anchor (0.0, 1.0750, 0.0) in glTF Y-up!
BASE = 1.0220
CLOCHE = 0.0700
BELL_RADIUS = 0.0265
ROSE_ANCHOR_Y = 1.0750
SPADE_LENGTH = 0.040  # 1.60 m garden shovel

# Typical landing apron: LandingController.approach -> glTF (0, 0.898, +0.440) = Blender (0, -0.440, +0.898)
LANDING_APRON = V((0.0, -0.440, 0.898)).normalized()
TEST_LANDING = V((-0.093, 0.354, 0.930)).normalized()  # FullPlaythroughTest site

# Winding stone-slab stepping path from the landing apron up to the Rose pedestal (Blender XY on +Z cap)
PATH_WAYPOINTS = [
    (0.015, -0.375),
    (-0.048, -0.305),
    (-0.072, -0.228),
    (-0.032, -0.155),
    (0.014, -0.105),
    (0.002, -0.068),
]

# Full-sphere study frame kept for ancient Baobab root arch composition.
DISTANCE, ELEVATION = 2.38, 0.72
EYE = V((0.0, -cos(ELEVATION), sin(ELEVATION)))
UP = EYE.cross(X)
FOCAL = 198.0 * sqrt(DISTANCE ** 2 - 1.0)


def station(x, y, depth=None, r=1.0):
    tangent = (X * (x - 512.0) + UP * (306.0 - y)) / FOCAL
    if depth is None:
        k = tangent.length_squared
        depth = (DISTANCE * k + sqrt(max(0.0, r * r - k * (DISTANCE ** 2 - r * r)))) / (1.0 + k)
    return EYE * depth + tangent * (DISTANCE - depth)


CRATERS = [
    ((0.19, -0.95, 0.15), 0.155, 0.058), ((-0.45, -0.82, -0.23), 0.146, 0.048),
    ((0.03, -0.91, -0.54), 0.220, 0.084), ((-0.85, -0.24, 0.41), 0.158, 0.056),
    ((0.77, 0.43, -0.44), 0.232, 0.086), ((-0.24, 0.81, -0.38), 0.248, 0.102),
    ((-0.44, -0.18, -0.81), 0.172, 0.060), ((0.42, 0.72, 0.52), 0.182, 0.074),
    ((-0.86, 0.33, -0.30), 0.200, 0.084), ((0.91, -0.13, 0.30), 0.120, 0.050),
    ((-0.31, -0.86, 0.45), 0.100, 0.040), ((-0.11, -0.98, 0.03), 0.084, 0.035),
    ((0.67, -0.72, -0.16), 0.094, 0.046), ((-0.42, 0.29, -0.85), 0.272, 0.094),
    # Smaller close-up northern flank hollows (clear of landing aprons and stepping trail)
    ((0.29, 0.14, 0.946), 0.068, 0.022), ((-0.28, 0.24, 0.929), 0.074, 0.024),
]

# 3 detailed miniature volcanoes proportioned for a 1.43 m visitor on a 40 m world:
# (normal, cone_angular_size, active_ember) -> 2 active smoking volcanoes framing sanctuary + 1 extinct crater!
VENTS = [
    (V((-0.44, -0.13, 0.889)).normalized(), 0.104, True),   # Active west-flank cone (0.14 R clear of Baobab roots!)
    (V((0.29, -0.17, 0.942)).normalized(), 0.102, True),    # Active east-sanctuary cone framing the Rose!
    (V((0.30, -0.52, 0.799)).normalized(), 0.114, False),   # Extinct stratified crater on sunlit lower-right
]


def ramp(a, b, x):
    t = np.clip((x - a) / (b - a), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def distance(x, y, z, n):
    return np.sqrt(np.maximum(0.0, 2.0 - 2.0 * (x * n.x + y * n.y + z * n.z)))


def path_points_3d(count=48):
    """Smooth 3D unit normals along the winding stepping-stone trail."""
    pts = [V((px, py, sqrt(max(0.05, 1.0 - px * px - py * py)))).normalized() for px, py in PATH_WAYPOINTS]
    curve = catmull(pts, max(3, count // max(1, len(pts) - 1)))
    return [p.normalized() for p in curve]


def relief(x, y, z):
    """Warped terracotta clay-stone bedding planes with smooth walkable summit & landing apron."""
    fault = fbm3(x, y, z, 3.6, 4, seed=211)
    rubble = ridged3(x, y, z, 7.1, 3, seed=217)
    strata = 11.0 * z + 3.5 * x - 1.7 * y + 2.1 * fault + 0.51 * rubble
    ledge = np.tanh(5.0 * np.sin(strata * 3.1))
    ravine = np.exp(-((fault + 0.25 * rubble - 0.08) * 12.0) ** 2)
    breccia = ridged3(x, y, z, 15.8, 2, seed=385)
    h = (
        0.044 * fault
        + 0.029 * (rubble - 0.49)
        + 0.008 * ledge
        - 0.011 * ravine
        + 0.016 * (breccia - 0.45)
        + 0.008 * np.clip(11.0 * (fault - 0.175), -1.0, 1.0)
    )
    pits = np.zeros_like(x)
    lips = np.zeros_like(x)
    for loc, rad, depth in CRATERS:
        u = distance(x, y, z, V(loc).normalized()) / rad + 0.24 * fault + 0.22 * (rubble - 0.56)
        bowl = ramp(0.99, 0.14, u)
        lip = np.exp(-((u - 1.04) / 0.157) ** 2)
        h += depth * (0.22 * lip - 0.72 * bowl)
        pits += bowl
        lips += lip
    # Radially tessellated volcano shells provide real overhanging rims.
    for n, r, _ in VENTS:
        h *= ramp(0.50, 1.34, distance(x, y, z, n) / r)
    # Gentle landing apron clearing around LANDING_APRON (glTF z=+0.44) & TEST_LANDING
    apron_d = distance(x, y, z, LANDING_APRON)
    h *= 1.0 - 0.78 * ramp(0.145, 0.065, apron_d)
    test_d = distance(x, y, z, TEST_LANDING)
    h *= 1.0 - 0.72 * ramp(0.125, 0.055, test_d)
    # Level the summit sanctuary smoothly around the North Pole
    h *= 1.0 - 0.80 * ramp(0.905, 0.980, z)
    h *= 1.0 - ramp(0.982, 0.996, z)
    return h, fault, rubble, pits, lips, strata, ledge, ravine


def vent_field(theta, d, extinct=False):
    """Bifurcating scoria ribs (or concentric stratified crater shelves when extinct)."""
    a = theta + 0.061 * np.sin(8.0 * d + 3.0 * theta) + 0.021 * np.cos(16.0 * d - 4.0 * theta)
    ridge = 0.52 * np.sin(11.0 * a + 1.4 * d) + 0.30 * np.cos(17.0 * a - 3.0 * d) + 0.22 * np.sin(7.0 * a)
    if extinct:
        ridge = 0.62 * ridge + 0.34 * np.sin(24.0 * d + 2.0 * theta)
    return ridge, np.cos(5.0 * theta + 0.13) * 0.44 + np.sin(9.0 * theta) * 0.29 + 0.18 * ridge


def occlusion(height, lat):
    """Approximate hemispherical visibility from the maximum horizon in eight directions."""
    shade = np.zeros_like(height)
    meridian = np.abs(np.gradient(lat, axis=0))
    parallel = np.maximum(0.12, np.cos(lat)) * tau / height.shape[1]
    for u, v in [(1, 0), (0, 1), (1, 1), (-1, 1)]:
        metric = np.sqrt((u * parallel) ** 2 + (v * meridian) ** 2)
        for side in (-1, 1):
            horizon = np.zeros_like(height)
            for step in (2, 5, 13, 30):
                span = step * metric
                above = np.roll(height, (side * step * v, side * step * u), (0, 1)) - height
                horizon = np.maximum(horizon, (above - 0.5 * span * span) / span)
            shade += horizon / np.sqrt(1.0 + horizon * horizon)
    return 1.0 - 0.106 * shade * ramp(1.0, 0.997, np.abs(np.sin(lat)))


def contact_ao(x, y, z):
    """Ray-test the actual root and masonry meshes at coarse grid, then smooth-interpolate."""
    occluders = bpy.context.scene.objects
    trees = [
        BVHTree.FromObject(occluders[name], bpy.context.evaluated_depsgraph_get())
        for name in ("BaobabRoots", "Sanctuary")
    ]
    fan = [V((0.77 * cos(a), 0.77 * sin(a), 0.638)) for a in (j * tau / 6 for j in range(6))]
    step = max(4, x.shape[1] // 512)
    rays = np.dstack([v[::step, ::step] for v in (x, y, z)])
    ao = np.zeros(rays.shape[:2], dtype=np.float32)
    for i, j in np.ndindex(ao.shape):
        n = V(rays[i, j])
        p = n * (radius(n) + 0.0010)
        frame = surface_frame(n)
        for tree in trees:
            if tree.find_nearest(p, 0.075)[0] is None:
                continue
            for d in fan:
                reach = tree.ray_cast(p, frame @ d, 0.095)[3]
                if reach is not None:
                    ao[i, j] += (1.0 - reach / 0.095) / 6.0
    for axis in (0, 1):
        blurred = 0.24 * np.roll(ao, -1, axis) + 0.52 * ao + 0.24 * np.roll(ao, 1, axis)
        ao = np.repeat(blurred, step, axis=axis)
        t = (np.arange(ao.shape[axis], dtype=np.float32) % step) / float(step)
        ao += (np.roll(ao, -step, axis) - ao) * (t if axis == 1 else t[:, None])
    return np.minimum(1.0, ao[: x.shape[0], : x.shape[1]])


def angle_at(t):
    """Concentrate latitude samples across the walkable northern hemisphere & Rose sanctuary."""
    return t - 0.76 * np.sin(t) * np.exp(-0.72 * t * t)


def north_uv(v):
    t = np.linspace(0.0, pi, 4097)
    return 1.0 - np.interp((1.0 - v) * pi, angle_at(t), t) / pi


def evaluate_rose_fields(w: int, h_px: int, trail_pts, contact_2k=None):
    """Evaluate warm dry matte terracotta clay PBR fields with crisp close-up cracks & ash."""
    bands = np.linspace(0.0, 1.0, RINGS + 1)
    u = (np.arange(w, dtype=np.float32) + 0.5) / w
    v = 1.0 - (np.arange(h_px, dtype=np.float32) + 0.5) / h_px
    lat = (np.interp(v, north_uv(bands), bands).astype(np.float32) - 0.5) * pi
    lon, lat = np.meshgrid((u - 0.5) * tau, lat)
    x, y, z = np.cos(lon) * np.cos(lat), np.sin(lon) * np.cos(lat), np.sin(lat)

    h, fault, rubble, pits, lips, strata, ledge, ravine = relief(x, y, z)
    flakes = fbm3(x, y, z, 28.0, 4, seed=223)
    grit = fbm3(x, y, z, 112.0, 2, seed=227)
    cap = z > 0.82
    grain = ramp(0.82, 0.985, z[cap])
    flakes[cap] += grain * 0.92 * fbm3(x[cap], y[cap], z[cap], 175.0, 3, seed=268)
    grit[cap] += grain * 1.15 * fbm3(x[cap], y[cap], z[cap], 640.0, 2, seed=73)
    grit += 0.24 * np.random.default_rng(1002 + w).standard_normal(x.shape).astype(np.float32)

    # Dry terracotta clay desiccation cracks, fractured shale shelves & tactile surface pores
    shear = fbm3(x, y, z, 10.5, 3, seed=311)
    splinter = ridged3(x, y, z, 52.0, 3, seed=183)
    # Fine clay micro-cracks concentrated on the walkable northern cap
    clay_net = np.zeros_like(h)
    clay_cell = fbm3(x[cap], y[cap], z[cap], 145.0, 2, seed=419)
    clay_cell2 = fbm3(x[cap], y[cap], z[cap], 215.0, 2, seed=523)
    clay_net[cap] = (
        np.exp(-np.square(clay_cell * 24.0)) * 0.65 + np.exp(-np.square(clay_cell2 * 26.0)) * 0.45
    ) * grain

    bedding = np.sin(8.5 * strata + 1.6 * flakes + 0.22 * grit)
    split = np.exp(-np.square(5.0 * bedding)) * ramp(-0.18, 0.41, flakes - 0.39 * fault)
    seam = shear + 0.105 * flakes + 0.028 * grit
    crack = np.exp(-(seam * 28.0) ** 2) * ramp(-0.27, 0.17, flakes + 0.4 * fault)
    joint = np.tanh(12.0 * seam)
    shelf = np.tanh(6.0 * (flakes - 0.17 * shear - 0.12))
    chips = ramp(0.63, 0.94, rubble + 0.18 * grit)
    pores = ramp(-0.30, -0.76, grit + 0.30 * flakes)
    plane = np.minimum(
        np.abs(fault + 0.079 * shear + 0.048 * flakes),
        np.abs(0.66 * shear + 0.39 * fault - 0.146 + 0.033 * grit),
    )
    edge = np.exp(-np.square(plane * 47.0)) * ramp(-0.36, 0.23, rubble - 0.4)
    plate = np.clip(8.0 * (plane - 0.08), -0.69, 0.45)

    # Subtle dusty trodden path along the winding stone trail
    trail_wear = np.zeros_like(h)
    for tp in trail_pts[::2]:
        d2 = (x - tp.x) ** 2 + (y - tp.y) ** 2 + (z - tp.z) ** 2
        trail_wear = np.maximum(trail_wear, np.exp(-d2 / (0.026 ** 2)))
    trail_wear *= ramp(0.75, 0.90, z)

    detail = (
        0.32 * flakes
        + 0.20 * grit
        + 0.50 * rubble
        + 0.28 * ledge
        + 0.085 * bedding
        - 0.48 * crack
        - 0.34 * clay_net
        - 0.26 * split
        - 0.20 * chips
        - 0.24 * pores
        - 0.22 * ravine
        + 0.45 * joint
        + 0.22 * shelf
        + 0.34 * splinter
        + 0.65 * plate
        - 0.50 * edge
    )
    ao = occlusion(h + 0.0040 * detail, lat)
    ao -= 0.12 * pits + 0.26 * crack + 0.18 * clay_net + 0.15 * split + 0.085 * chips + 0.24 * edge
    ao -= 0.08 * trail_wear

    # COLOR FIDELITY IRON LAW: exact proven warm dry matte terracotta clay palette ([176, 118, 92])!
    value = (
        36.0 * fault
        + 26.0 * (rubble - 0.55)
        + 28.0 * flakes
        + 22.0 * grit
        + 20.0 * lips
        + 8.0 * ledge
        - 23.0 * pits
        - 64.0 * crack
        - 38.0 * clay_net
        - 20.0 * chips
        - 29.0 * split
        - 15.0 * ravine
        - 24.0 * pores
        + 10.0 * joint
        + 6.0 * shelf
        + 15.0 * (splinter - 0.45)
        + 20.0 * plate
        - 46.0 * edge
        - 9.0 * trail_wear
    )
    albedo = np.array([176.0, 118.0, 92.0], dtype=np.float32) + value[..., None] * np.array([0.98, 0.86, 0.78], dtype=np.float32)
    albedo += (6.0 * bedding + 12.0 * flakes)[..., None] * np.array([0.84, 0.80, 0.76], dtype=np.float32)
    ember = np.zeros_like(albedo)
    rough = 0.865 + 0.064 * flakes + 0.042 * rubble + 0.022 * ledge + 0.03 * clay_net - 0.025 * trail_wear

    # Volcanic basalt skirts, stratified crater rims, and subtle ember vents (2 active, 1 extinct!)
    for n, rad, active in VENTS:
        frame = surface_frame(n)
        a, b = frame @ X, frame @ Y
        theta = np.arctan2(x * b.x + y * b.y + z * b.z, x * a.x + y * a.y + z * a.z)
        d = distance(x, y, z, n) / rad
        ridge, notch = vent_field(theta, d, extinct=not active)
        ash = ramp(1.32, 0.22, d + 0.19 * ridge + 0.23 * flakes + 0.09 * grit)
        ash = np.maximum(ash, ramp(0.66, 0.26, d))
        if active:
            basalt = np.array([58.0, 52.0, 48.0], dtype=np.float32) + (18.0 * ridge + 18.0 * grit + 20.0 * flakes)[..., None]
        else:
            # Extinct crater: weathered dusty charcoal-ash strata with subtle pale pumice rim rings
            rim_band = np.sin(28.0 * d + 2.5 * ridge)
            basalt = np.array([76.0, 68.0, 63.0], dtype=np.float32) + (14.0 * rim_band + 16.0 * grit + 18.0 * flakes)[..., None]
        albedo += (basalt - albedo) * ash[..., None]
        detail += ash * (0.62 * ridge + 0.26 * grit + 0.18 * np.sin(31.0 * theta + 6.0 * d))
        if active:
            throat = d + 0.014 * notch + 0.005 * grit
            pool = ramp(0.145, 0.075, throat)
            fissure = np.exp(-np.square((throat - 0.142) / 0.024))
            glow = 0.48 * pool + 0.62 * fissure + 0.14 * ramp(0.188, 0.138, throat)
            glow *= np.clip(0.82 + 0.14 * grit + 0.24 * ridge - 0.32 * notch, 0.22, 1.16)
            ember += glow[..., None] * np.array([255.0, 74.0, 8.0], dtype=np.float32)
            ember += (glow ** 3)[..., None] * np.array([0.0, 92.0, 26.0], dtype=np.float32)
        rough -= 0.14 * ash if active else 0.06 * ash
        ao -= 0.19 * ash + 0.15 * ramp(0.28, 0.05, d)

    if contact_2k is None:
        contact = contact_ao(x, y, z)
    else:
        # Smooth nearest/bilinear resample from 2K contact AO to arbitrary resolution (3K/4K)
        sy = np.clip(np.rint(np.linspace(0, contact_2k.shape[0] - 1, x.shape[0])).astype(np.int32), 0, contact_2k.shape[0] - 1)
        sx = np.clip(np.rint(np.linspace(0, contact_2k.shape[1] - 1, x.shape[1])).astype(np.int32), 0, contact_2k.shape[1] - 1)
        contact = contact_2k[sy[:, None], sx[None, :]]
    ao -= 0.52 * contact
    albedo *= 1.0 - 0.28 * contact[..., None]
    return albedo, rough, ao, detail, lat, ember, contact


def bake_world():
    """Bake 2048x1024 warm terracotta Albedo JPG + 2048x1024 isotropic Normal + 1024x512 ORM & Emissive."""
    trail_pts = path_points_3d(44)
    # 2K pass first (includes BVH raycast contact AO against BaobabRoots & Sanctuary)
    alb_2k, _, ao_2k, detail_2k, lat_2k, _, contact_2k = evaluate_rose_fields(2048, 1024, trail_pts)
    normals_2k = spherical_height_to_normal(detail_2k, lat_2k, strength=0.68)
    nrm_idx, nrm_pal = quantize_normal_map(normals_2k, half_steps=6, spread=2.6)
    # 1K ORM + Emissive pass (mobile XR golden spec: 1024x512)
    alb_1k, rough_1k, ao_1k, _, _, ember_1k, _ = evaluate_rose_fields(1024, 512, trail_pts, contact_2k=contact_2k)
    orm_idx, orm_pal = quantize_orm_map(ao_1k, rough_1k, ao_levels=16, rough_levels=12, r_min=0.60, r_max=0.98)

    mat = make_planet_material(
        "RoseCaldera",
        "PlanetRose",
        alb_1k,
        orm_pal[orm_idx, 1] / 255.0,
        nrm_pal[nrm_idx],
        ao=orm_pal[orm_idx, 0] / 255.0,
        emissive=ember_1k,
        emissive_strength=4.2,
        emissive_jpg=False,
        albedo_quality=88,
    )
    alb_path = common.CACHE / "PlanetRose_Albedo.jpg"
    save_jpg(alb_path, alb_2k * (0.72 + 0.28 * np.clip(ao_2k, 0.0, 1.0)[..., None]), quality=88)
    bpy.data.images[alb_path.name].reload()

    nrm_path = common.CACHE / "PlanetRose_Normal.png"
    save_indexed_png(nrm_path, nrm_idx, nrm_pal)
    bpy.data.images[nrm_path.name].reload()

    orm_path = common.CACHE / "PlanetRose_ORM.png"
    save_indexed_png(orm_path, orm_idx, orm_pal)
    bpy.data.images[orm_path.name].reload()
    return mat


def build_surface():
    placeholder = bpy.data.materials.new("Pending terrain bake")
    ob = build_uv_sphere("RoseBody", placeholder, lambda n: 1.0, segs=SEGS, rings=RINGS)
    bm = bmesh.new()
    bm.from_mesh(ob.data)
    bmesh.ops.remove_doubles(bm, verts=list(bm.verts), dist=0.000001)
    coords = np.asarray([tuple(v.co) for v in bm.verts])
    for v, h in zip(bm.verts, relief(*coords.T)[0]):
        v.co *= 1.0 + h
    uv = bm.loops.layers.uv.active
    for n, size, active in VENTS:
        frame = surface_frame(n)
        last = None
        if active:
            profile = [
                (1.28, -0.20, 0.0), (0.92, 0.030, 0.038), (0.68, 0.112, 0.074),
                (0.45, 0.275, 0.094), (0.232, 0.545, 0.052), (0.180, 0.535, 0.044),
                (0.138, 0.472, 0.022), (0.062, 0.375, 0.022), (0.0, 0.365, 0.0),
            ]
        else:
            # Extinct stratified crater: broader stepped caldera rim & terraced rocky bowl
            profile = [
                (1.28, -0.20, 0.0), (0.94, 0.032, 0.032), (0.72, 0.118, 0.056),
                (0.56, 0.155, 0.048), (0.44, 0.270, 0.068), (0.31, 0.425, 0.045),
                (0.245, 0.465, 0.036), (0.195, 0.395, 0.026), (0.135, 0.305, 0.020),
                (0.060, 0.255, 0.015), (0.0, 0.245, 0.0),
            ]
        for rho, height, amp in profile:
            ring = []
            for j in range(36):
                a = tau * j / 36
                ridge, notch = vent_field(a, rho, extinct=not active)
                d = size * rho * (1.0 + 0.108 * ridge - 0.064 * notch)
                side = frame @ V((cos(a), sin(a), 0.0))
                axis = n * cos(d) + side * sin(d)
                bevel = side.dot((EYE - n * n.dot(EYE)).normalized()) * min(rho, 0.2) * 0.38
                r = 1.0 + size * (
                    height + amp * (ridge + 0.22 * sin(19.0 * a) + notch)
                    + bevel * (1.0 - min(1.0, max(0.0, rho - 0.21) * 3.0))
                )
                ring.append(bm.verts.new(axis * r) if rho or not ring else ring[0])
            if last:
                for j in range(len(ring)):
                    rim = (last[j - 1], last[j], ring[j])
                    f = bm.faces.new(rim + (ring[j - 1],) if rho else rim)
                    for loop in f.loops:
                        p = loop.vert.co.normalized()
                        loop[uv].uv = (0.5 + atan2(p.y, p.x) / tau, 0.5 + asin(p.z) / pi)
                if rho in (0.232, 0.180, 0.245, 0.195):
                    for j in range(len(ring)):
                        edge = bm.edges.get((ring[j - 1], ring[j]))
                        if edge is not None:
                            edge.smooth = False
            last = ring
    bmesh.ops.triangulate(bm, faces=list(bm.faces))
    for f in bm.faces:
        f.smooth = True
    loops = [loop for face in bm.faces for loop in face.loops]
    for loop, v in zip(loops, north_uv(np.array([loop[uv].uv.y for loop in loops]))):
        loop[uv].uv.y = v
    bm.normal_update()
    bm.to_mesh(ob.data)
    tree = BVHTree.FromBMesh(bm)
    bm.free()
    return tree


def radius(n):
    return ground.ray_cast(n * 1.6, -n)[0].length


def painted_mesh(name, bm, mat, smooth=True, scale=5.0):
    """Multiply baked PBR by linear COLOR_0 to batch differently tinted parts cleanly."""
    tree = mat.node_tree
    dest = tree.nodes["Principled BSDF"].inputs["Base Color"]
    color = tree.nodes.new("ShaderNodeVertexColor")
    color.layer_name = "Tint"
    mix = tree.nodes.new("ShaderNodeMix")
    mix.data_type = "RGBA"
    mix.blend_type = "MULTIPLY"
    mix.inputs[0].default_value = 1.0
    tree.links.new(dest.links[0].from_socket, mix.inputs[6])
    tree.links.new(color.outputs["Color"], mix.inputs[7])
    tree.links.new(mix.outputs[2], dest)
    return link_mesh(name, bm, mat, smooth, scale)


def tint_after(bm, start, color):
    bm.verts.ensure_lookup_table()
    layer = bm.verts.layers.float_color.get("Tint") or bm.verts.layers.float_color.new("Tint")
    for i in range(start, len(bm.verts)):
        bm.verts[i][layer] = (*color, 1.0)


def catmull(points, steps):
    line = [V(p) for p in points]
    samples = []
    for i, (p, q) in enumerate(zip(line, line[1:])):
        d0 = (q - line[max(0, i - 1)]) * 0.5
        d1 = (line[min(i + 2, len(line) - 1)] - p) * 0.5
        for k in range(steps):
            t = k / steps
            samples.append(p.lerp(q, t * t * (3.0 - 2.0 * t)) + d0 * (t * (1.0 - t) ** 2) - d1 * (t * t * (1.0 - t)))
    return samples + [line[-1]]


def is_clear_of_walkway(d: V, margin=0.055):
    """Keep landing apron, stepping-stone trail, summit cloche & test site clear of obstructing props."""
    if d.z > 0.992:
        return False
    if (d - LANDING_APRON).length < 0.115 + margin * 0.5:
        return False
    if (d - TEST_LANDING).length < 0.095 + margin * 0.5:
        return False
    for px, py in PATH_WAYPOINTS:
        tp = V((px, py, sqrt(max(0.05, 1.0 - px * px - py * py)))).normalized()
        if (d - tp).length < margin:
            return False
    return True


def roots():
    bm = bmesh.new()
    uv = bm.loops.layers.uv.new("UVMap")
    tint = bm.verts.layers.float_color.new("Tint")

    def trunk(points, radii, sides, seed):
        last = None
        along = seed * 0.37
        for i, p in enumerate(points):
            t = i / max(1, len(points) - 1)
            axis = (points[min(len(points) - 1, i + 1)] - points[max(0, i - 1)]).normalized()
            if i:
                normal = (normal - axis * axis.dot(normal)).normalized()
            else:
                normal = axis.orthogonal().normalized()
            binormal = axis.cross(normal)
            ring = []
            twist = seed + 5.0 * t + 0.89 * sin(10.0 * t + seed)
            for j in range(sides):
                a = j * tau / sides
                flute = 1.0 + 0.131 * sin(4 * a + twist) + 0.106 * cos(3 * a - 1.25 * twist) + 0.073 * sin(6 * a + 19 * t)
                out = normal * cos(a) + binormal * sin(a)
                v = bm.verts.new(p + out * (radii[i] * flute))
                value = min(1.0, 0.78 + 0.98 * (flute - 1.0) + 0.126 * sin(seed + 8 * t))
                value *= min(1.0, 0.8 + 4.0 * (v.co.length - 1.0)) if p.length < 1.09 else 1.0
                v[tint] = (value, value * 0.975, value * 0.952, 1.0)
                ring.append(v)
            if i:
                end = along + (p - points[i - 1]).length * min(8.0, 0.15 / max(0.015, radii[i]))
                for j in range(sides):
                    k = (j + 1) % sides
                    face = bm.faces.new((last[j], last[k], ring[k], ring[j]))
                    for loop, u_c, v_c in zip(face.loops, [j, j + 1, j + 1, j], [along, along, end, end]):
                        loop[uv].uv = (u_c / sides, v_c)
                along = end
            if (not i or i == len(points) - 1) and radii[i] > 0.014:
                cap = bm.faces.new(ring if i else ring[::-1])
                for loop in cap.loops:
                    delta = loop.vert.co - p
                    loop[uv].uv = (3.0 * delta.dot(normal), 3.0 * delta.dot(binormal))
            last = ring

    def burl(path, j, rad, toward):
        along = (path[j + 1] - path[j - 1]).normalized()
        width = toward.cross(along).normalized()
        axis = along.cross(width)
        last = None
        for r, depth, value in [(1.04, 0.50, 0.57), (0.77, 1.105, 0.85), (0.48, 1.17, 0.78),
                                (0.36, 1.131, 0.077), (0.015, 1.09, 0.035)]:
            ring = []
            for k in range(10):
                a = tau * k / 10
                q = along * (0.91 * cos(a)) + width * (0.68 * sin(a))
                pos = path[j] + float(rad) * (axis * (depth + 0.066 * sin(3 * a)) + q * (r + 0.03 * sin(5 * a)))
                vert = bm.verts.new(pos)
                vert[tint] = (value, 0.89 * value, 0.77 * value, 1.0)
                ring.append(vert)
            if last:
                for k in range(10):
                    f = bm.faces.new((last[k - 1], last[k], ring[k], ring[k - 1]))
                    for loop in f.loops:
                        p = loop.vert.co - path[j]
                        loop[uv].uv = (p.dot(width) * 2.0, p.dot(along) * 2.0)
            last = ring

    def span(name, control, sides=8, steps=3):
        count = len(bm.verts)
        points = catmull([station(x, y, w) for x, y, w, _ in control], steps)
        widths = np.interp(np.arange(len(points)) / steps, np.arange(len(control)), [r for *_, r in control])
        phase = rng.uniform(-pi, pi)
        widths *= 1.0 + 0.077 * np.sin(np.arange(len(points)) * 0.94 + phase)
        trunk(points, widths, sides, phase)
        bm.verts.ensure_lookup_table()
        extent = max(bm.verts[j].co.length for j in range(count, len(bm.verts)))
        print(f"[ARCH] {name} outer={extent:.4f}R")
        return points, widths

    def branch(parent, index, guide, width, sides=6, steps=3, tip=0.0006):
        if sides <= 5:
            steps = min(2, steps)
        start = parent[index]
        path = catmull([start.normalized()] + [station(x, y).normalized() for x, y in guide], steps)
        phase = rng.uniform(0, tau)
        points, widths = [], []
        for j, n in enumerate(path):
            t = j / (len(path) - 1)
            flank = n.cross(path[min(j + 1, len(path) - 1)] - path[max(0, j - 1)]).normalized()
            wander = min(0.014, width * 0.69) * sin(phase + j * 1.01) * sin(t * pi)
            n = (n + flank * wander).normalized()
            w = tip + 0.90 * (width - tip) * (1 - t) ** 1.14 * (1 + 0.155 * sin(15 * t + phase))
            lift = w * (0.61 + 0.23 * sin(15 * t + phase)) + 0.007 * sin(pi * t) ** 2
            p = n * (radius(n) + lift - 0.002 * t ** 14)
            points.append(start.lerp(p, 1 - max(0, 1 - j / (steps * 1.5)) ** 2))
            widths.append(w)
        points = [points[0]] + [a * 0.14 + b * 0.72 + c * 0.14
                                for a, b, c in zip(points, points[1:], points[2:])] + [points[-1]]
        trunk(points, widths, sides, phase)
        return points

    def whisker(parent, i, direction, spread, thickness=0.013):
        p = parent[i]
        a, b = direction, spread
        path = catmull([p, p + 0.23 * a + 0.39 * b, p + 0.51 * a + 0.33 * b,
                        p + 0.76 * a + 0.69 * b, p + 0.96 * a + 0.61 * b, p + 1.12 * a + 0.75 * b], 2)
        trunk(path, [thickness * (1 - 0.98 * j / 10) ** 1.21 for j in range(11)], 5, 3.5 * i)
        q = path[5]
        side = catmull([q, q + 0.14 * a - 0.15 * b, q + 0.25 * a + 0.10 * b, q + 0.38 * a - 0.19 * b], 2)
        trunk(side, [thickness * 0.46 * (1 - 0.98 * j / 6) for j in range(7)], 4, i)

    def sinew(path, girths, lo, hi, facing, width, lift, seed):
        pts, widths = [], []
        for j in range(lo, hi + 1):
            t = (j - lo) / (hi - lo)
            tangent = (path[j + 1] - path[j - 1]).normalized()
            if j == lo:
                side = tangent.cross(facing).normalized()
            else:
                side = (side - tangent * side.dot(tangent)).normalized()
            a = 0.85 * sin(t * 6 + seed)
            offset = side.cross(tangent) * cos(a) + side * sin(a)
            pts.append(path[j] + offset * ((girths[j] * 0.77 + lift * sin(pi * t) ** 2) * min(1, (j - lo) * 0.6, (hi - j) * 0.6)))
            widths.append(width * (0.81 + 0.22 * cos(14 * t + seed) - 0.36 * t))
        trunk(pts, widths, 5, seed)
        return pts

    # Iconic gnarled Baobab root arches framing the planetary silhouette (matching full-sphere study)
    left, lw = span("west", [
        (432, 211, 0.843, 0.028), (403, 202, 0.866, 0.048), (379, 197, 0.876, 0.068),
        (353, 188, 0.840, 0.070), (327, 191, 0.790, 0.076), (307, 204, 0.716, 0.080),
        (292, 223, 0.622, 0.052), (283, 246, 0.538, 0.045), (287, 270, 0.490, 0.038),
        (303, 286, 0.534, 0.035), (322, 294, 0.648, 0.026), (341, 300, 0.749, 0.017),
        (361, 302, 0.76, 0.003)], 12)
    burl(left, 15, lw[15] * 0.92, EYE + 0.76 * X)
    burl(left, 10, lw[10] * 0.94, UP + 0.79 * EYE)
    sinew(left, lw, 3, 25, UP - X, 0.030, 0.020, 2)
    sinew(left, lw, 6, 29, EYE, 0.022, 0.032, 7)
    spur, _ = span("west fork", [
        (289, 243, 0.54, 0.027), (276, 263, 0.492, 0.030), (273, 288, 0.47, 0.017),
        (285, 307, 0.466, 0.020), (302, 322, 0.533, 0.013), (319, 326, 0.573, 0.017),
        (333, 317, 0.62, 0.005)], 7)
    whisker(spur, 5, -UP * 0.23, -X * 0.072)
    whisker(spur, 10, -UP * 0.23, X * 0.093, 0.010)
    whisker(left, 26, -UP * 0.27, -X * 0.095, 0.009)
    high = branch(left, 7, [(404, 183), (421, 168), (440, 156), (454, 161), (476, 153), (496, 142)], 0.034, 8)
    branch(high, 8, [(443, 141), (437, 133), (447, 126)], 0.014, 5)
    branch(high, 11, [(464, 168), (478, 165)], 0.008, 4)
    middle = branch(left, 5, [(402, 201), (426, 198), (444, 214), (455, 239), (471, 258),
                              (501, 264), (521, 268), (545, 274), (567, 286), (585, 284), (602, 297)], 0.042, 9)
    fork = branch(middle, 8, [(460, 204), (480, 197), (497, 204), (514, 204), (532, 213)], 0.020)
    branch(fork, 7, [(494, 215), (506, 228)], 0.009, 5)
    fork = branch(middle, 15, [(470, 278), (471, 297), (483, 316), (480, 335), (487, 352)], 0.025, 7)
    twig = branch(fork, 5, [(459, 306), (451, 322), (437, 325)], 0.011, 5)
    branch(twig, 3, [(446, 312), (438, 313)], 0.004, 4, 2)
    fork = branch(middle, 19, [(523, 285), (523, 304), (518, 323), (527, 337), (532, 357)], 0.021)
    branch(fork, 8, [(508, 338), (503, 353)], 0.009, 5)
    branch(fork, 5, [(541, 318), (554, 329), (575, 335)], 0.010, 5)
    low = branch(left, 8, [(376, 218), (385, 238), (391, 250), (410, 259), (419, 276), (422, 296)], 0.044, 8)
    fork = branch(low, 4, [(364, 233), (360, 251), (350, 264), (344, 279)], 0.022, 6)
    branch(fork, 6, [(370, 265), (366, 285)], 0.009, 4)
    branch(left, 30, [(335, 281), (332, 266), (347, 251)], 0.015, 5)

    north, nw = span("north-west", [
        (438, 142, 0.625, 0.026), (418, 130, 0.577, 0.048), (404, 118, 0.543, 0.058),
        (383, 117, 0.49, 0.055), (364, 131, 0.428, 0.054), (352, 150, 0.355, 0.036),
        (358, 172, 0.313, 0.040), (375, 190, 0.293, 0.028), (382, 204, 0.29, 0.010)], 10)
    sinew(north, nw, 2, 18, UP - X, 0.020, 0.042, 1.78)
    burl(north, 9, nw[9] * 0.93, EYE + 0.20 * UP - X * 0.27)
    branch(north, 4, [(434, 124), (449, 117), (468, 121), (482, 117)], 0.022)
    whisker(north, 13, -UP * 0.186, X * 0.054, 0.011)
    loop, _ = span("north-west spur", [
        (367, 128, 0.446, 0.019), (347, 144, 0.44, 0.018), (327, 158, 0.49, 0.011),
        (318, 181, 0.557, 0.013), (326, 195, 0.657, 0.011)], 6)
    whisker(loop, 6, -UP * 0.135, -X * 0.068, 0.008)

    east, ew = span("east", [
        (612, 172, 0.71, 0.008), (638, 184, 0.797, 0.030), (660, 190, 0.848, 0.044),
        (679, 185, 0.812, 0.068), (705, 186, 0.749, 0.080), (724, 205, 0.68, 0.066),
        (739, 226, 0.577, 0.048), (742, 247, 0.493, 0.040), (730, 270, 0.415, 0.030),
        (708, 284, 0.417, 0.030), (701, 299, 0.506, 0.022), (689, 316, 0.58, 0.009)], 12)
    burl(east, 13, ew[13], EYE - X * 0.4)
    sinew(east, ew, 3, 26, EYE + UP, 0.028, 0.016, 0.4)
    vine = sinew(east, ew, 12, 31, X, 0.022, 0.044, 1.75)
    whisker(vine, 9, -UP * 0.242, X * 0.042, 0.009)
    whisker(east, 25, -UP * 0.34, X * 0.094, 0.014)
    inner, _ = span("east return", [
        (740, 245, 0.51, 0.030), (722, 267, 0.60, 0.021), (704, 279, 0.697, 0.022),
        (691, 304, 0.699, 0.026), (686, 329, 0.656, 0.018), (678, 353, 0.607, 0.021),
        (696, 351, 0.53, 0.016), (705, 330, 0.396, 0.013), (703, 315, 0.345, 0.008)], 7)
    whisker(inner, 20, -UP * 0.263, X * 0.075, 0.011)
    twig = branch(inner, 6, [(685, 290), (670, 289), (654, 281)], 0.017)
    branch(twig, 5, [(660, 305), (654, 318)], 0.008, 4)
    fork = branch(east, 9, [(668, 205), (671, 225), (667, 241), (676, 257), (675, 267)], 0.028, 7)
    branch(fork, 6, [(682, 232), (687, 249), (683, 263)], 0.011, 5)
    branch(east, 6, [(643, 177), (629, 182), (609, 176)], 0.019)
    span("east crown", [(680, 190, 0.769, 0.028), (670, 158, 0.626, 0.024),
        (658, 145, 0.575, 0.018), (642, 145, 0.565, 0.013), (630, 140, 0.567, 0.008),
        (611, 140, 0.554, 0.003)], 7)

    south, so = span("south-east", [
        (550, 463, 0.641, 0.028), (574, 482, 0.747, 0.045), (597, 501, 0.705, 0.058),
        (619, 505, 0.637, 0.066), (643, 497, 0.569, 0.046), (663, 493, 0.466, 0.032),
        (674, 474, 0.405, 0.022), (681, 453, 0.321, 0.025), (697, 431, 0.29, 0.018),
        (696, 402, 0.273, 0.011), (681, 395, 0.286, 0.008)], 9)
    sinew(south, so, 3, 23, -UP + X, 0.021, 0.038, 7)
    burl(south, 9, so[9], EYE)
    whisker(south, 9, -UP * 0.113 - X * 0.148, -UP * 0.054, 0.011)
    whisker(south, 23, UP * 0.252, X * 0.082, 0.011)
    vein = branch(south, 4, [(553, 466), (536, 454), (535, 431), (524, 418), (517, 405), (502, 397), (496, 382)], 0.034, 7)
    branch(vein, 9, [(545, 421), (550, 408), (565, 399)], 0.015, 5)
    fork = branch(vein, 6, [(514, 465), (494, 456), (480, 444), (462, 441), (443, 428), (430, 425)], 0.025)
    branch(fork, 9, [(479, 432), (470, 413)], 0.011, 5)
    west, ww = span("south-west", [
        (336, 338, 0.613, 0.021), (319, 353, 0.594, 0.022), (313, 376, 0.511, 0.025),
        (326, 407, 0.42, 0.020), (334, 434, 0.395, 0.027), (338, 459, 0.36, 0.038),
        (369, 474, 0.327, 0.040), (389, 472, 0.373, 0.027), (413, 464, 0.467, 0.035),
        (431, 470, 0.475, 0.011)], 8)
    sinew(west, ww, 4, 24, -X, 0.018, 0.038, 3.51)
    whisker(west, 6, -UP * 0.193, -X * 0.061, 0.011)
    band, _ = span("southern cusp", [
        (403, 467, 0.444, 0.020), (416, 496, 0.398, 0.018), (436, 505, 0.336, 0.015),
        (458, 497, 0.316, 0.010), (471, 491, 0.278, 0.007)], 6)
    whisker(band, 5, X * 0.202, -UP * 0.102, 0.010)
    branch(west, 23, [(420, 467), (444, 465), (469, 477), (483, 474)], 0.018)

    # Opposite hemisphere winding anchor roots
    def creep(p, target, width, seed, count=16, sides=6):
        a, b = p.normalized(), target.normalized()
        transverse = a.cross(b).normalized()
        pts, widths = [], []
        for i in range(count + 1):
            t = i / count
            wave = (0.060 * sin(11 * t + seed) + 0.014 * sin(21 * t + seed)) * sin(pi * t)
            wave *= min(1.0, (a - b).length * 1.51)
            d = (a.slerp(b, t) + transverse * wave).normalized()
            flare = min(1.0, 0.27 + 0.31 * i) if count > 10 else 1.0
            w = width * (1 - 0.968 * t) ** 0.81 * (1 + 0.12 * sin(13 * t + seed)) * flare
            q = d * (radius(d) + w * (0.78 + 0.22 * sin(11 * t)) + 0.016 * sin(pi * t) - 0.003 * t ** 9)
            pts.append(p.lerp(q, min(1.0, i / 3.0)))
            widths.append(w)
        trunk(pts, widths, sides, seed)
        return pts

    for i, (p, a, b) in enumerate([
        (north[17], 0.02, 0.19), (north[12], -0.27, -0.11), (left[23], -0.56, -0.45),
        (west[11], 0.01, -0.40), (band[8], 0.43, -0.58), (south[13], 0.42, -0.22),
        (south[24], -0.12, 0.08), (east[23], 0.37, 0.36), (east[16], -0.18, 0.53),
    ]):
        goal = X * a + UP * b - EYE * sqrt(1.0 - a * a - b * b)
        path = creep(p, goal, 0.056 + 0.012 * sin(i * 2.7), i * 1.29, 20, 6)
        for j, sign in ((9, 1), (15, -1)):
            lateral = path[j].cross(path[j + 1] - path[j - 1]).normalized() * sign
            tip = creep(path[j], path[j + 4] + lateral * 0.30, 0.024, j + i, 8, 4)
            creep(tip[5], tip[7] - lateral * 0.06 + UP * 0.14, 0.008, j - i, 5, 4)

    # Close-up walkable crooked young baobab sprouts & grasping ground roots flanking the stone trail!
    sprout_sites = [
        (-0.155, -0.315, 0.036, 0.4),
        (0.125, -0.275, 0.032, -0.8),
        (-0.145, -0.145, 0.028, 1.3),
        (0.142, -0.135, 0.030, -1.6),
        (-0.195, -0.045, 0.038, 2.2),
        (0.178, 0.062, 0.032, 0.9),
        (-0.115, 0.165, 0.030, -2.1),
        (0.105, 0.195, 0.035, 1.7),
        (-0.225, -0.395, 0.040, -0.4),
        (0.195, -0.355, 0.034, 2.6),
    ]
    for sx, sy, height, yaw in sprout_sites:
        n = V((sx, sy, sqrt(max(0.05, 1.0 - sx * sx - sy * sy)))).normalized()
        if not is_clear_of_walkway(n, margin=0.058):
            continue
        if any((n - vn).length < vr * 1.15 for vn, vr, _ in VENTS):
            continue
        p0 = n * (radius(n) - 0.004)
        fr = surface_frame(n) @ Matrix.Rotation(yaw, 3, "Z")
        # Sinuous twisted young baobab shoot tapering cleanly to a fine pointed tip (zero flat-cut stumps!)
        pts = catmull([
            p0,
            p0 + fr @ V((0.004, 0.002, height * 0.28)),
            p0 + fr @ V((-0.008, 0.006, height * 0.62)),
            p0 + fr @ V((0.006, -0.004, height * 0.92)),
            p0 + fr @ V((0.011, 0.002, height * 1.10)),
        ], 3)
        rads = [max(0.00045, height * 0.17 * (1.0 - (k / (len(pts) - 1))) ** 1.18) for k in range(len(pts))]
        trunk(pts, rads, 6, yaw * 3.1)
        # 2 slender curling lateral tendrils tapering to delicate tips + 3 creeping surface buttress roots
        for side_i in (-1, 1):
            mid = pts[len(pts) // 2 + side_i]
            twig_pts = catmull([
                mid,
                mid + fr @ V((side_i * height * 0.24, height * 0.11, height * 0.16)),
                mid + fr @ V((side_i * height * 0.44, -height * 0.05, height * 0.30)),
                mid + fr @ V((side_i * height * 0.52, -height * 0.12, height * 0.39)),
            ], 2)
            trunk(twig_pts, [max(0.00035, height * 0.065 * (1.0 - k / (len(twig_pts) - 1)) ** 1.25) for k in range(len(twig_pts))], 5, yaw + side_i)
        for rk in range(3):
            ra = rk * tau / 3.0 + yaw
            r_dir = fr @ V((cos(ra), sin(ra), 0.0))
            r_pts = []
            for step_k in range(6):
                tt = step_k / 5.0
                rn = (n + r_dir * (height * 1.25 * tt) + fr @ V((-sin(ra), cos(ra), 0.0)) * (0.0045 * sin(tt * 5.0))).normalized()
                rp = rn * (radius(rn) + height * 0.075 * (1.0 - tt) - 0.002 * tt)
                r_pts.append(rp)
            trunk(r_pts, [max(0.0004, height * 0.10 * (1.0 - k / 5.0) ** 1.15) for k in range(6)], 5, ra)

    extent = max(v.co.length for v in bm.verts)
    print(f"[ROOTS] maximum radius {extent:.5f}R")
    assert 1.16 <= extent <= 1.28, extent

    # Garden spade wooden shaft & grip (calibrated to SPADE_LENGTH = 1.60 m at R=40 m)
    shaft = [spade_point(0, 0, z) for z in (0.051, 0.075, 0.088, 0.179, 0.187, 0.194)]
    trunk(shaft, [SPADE_SCALE * r for r in (0.0063, 0.0068, 0.0056, 0.0053, 0.0062, 0.0058)], 9, 2)
    grip = [spade_point(x, 0, 0.224) for x in (-0.021, -0.013, 0.013, 0.021)]
    trunk(grip, [SPADE_SCALE * r for r in (0.005, 0.006, 0.006, 0.005)], 8, 4)

    roots_tree = BVHTree.FromBMesh(bm)
    for name, arch in (("west", left), ("east", east)):
        rays = [p.normalized() for p in arch[12:27]]
        gap = max(roots_tree.ray_cast(d * radius(d), d)[3] or 0.0 for d in rays)
        print(f"[ARCH] {name} peak radial gap {gap:.4f}R")
    for vn, vsize, vact in VENTS:
        vgap = roots_tree.find_nearest(vn * radius(vn))[3]
        print(f"[VENT] active={vact} root distance from throat {vgap:.4f}R (min {vsize * 0.40:.4f}R)")
        assert vgap > vsize * 0.40, f"Baobab root intersects volcano vent: {vgap:.4f}R <= {vsize*0.40:.4f}R"
    painted_mesh("BaobabRoots", bm, bark_material())


def bark_material():
    """Sun-bleached pale ridges over umber checks, torn grain and mossy crevices."""
    v, u = np.mgrid[0:384, 0:384].astype(np.float32) * tau / 384.0
    ring = 1.4 + 0.32 * np.cos(v)
    x, y, z = ring * np.cos(u), ring * np.sin(u), 0.32 * np.sin(v)
    wear = fbm3(x, y, z, 3.7, 4, seed=231)
    grain = fbm3(x, y, z, 24.0, 3, seed=256)
    grain += 0.16 * np.random.default_rng(231).normal(size=u.shape).astype(np.float32)
    phase = 7.0 * u + 1.7 * wear + 1.13 * np.sin(2 * v + 4 * u) + 0.56 * np.sin(8 * u - 2 * v)
    split = np.exp(-np.square(4.6 * np.sin(phase) + 0.65 * grain))
    plates = np.exp(-np.square(6.0 * np.sin(6 * v + 3 * u + 1.9 * wear) + grain)) * ramp(-0.10, 0.38, wear)
    fibre = np.cos(4 * phase + 2 * wear)
    val = 66 * wear + 49 * grain - 82 * split - 58 * plates + 18 * fibre + 13 * np.cos(2 * phase)
    albedo = np.array([124, 104, 84], dtype=np.float32) + val[..., None] * np.array([0.98, 0.92, 0.82], dtype=np.float32)
    moss = ramp(0.16, 0.46, wear - 0.35 * split - 0.20 * plates) * ramp(-0.08, 0.34, grain) * 0.38
    albedo += (np.array([96, 110, 68], dtype=np.float32) - albedo) * moss[..., None]
    height = 0.56 * wear + 0.18 * grain - 0.49 * split - 0.32 * plates + 0.076 * fibre
    dy, dx = [(np.roll(height, -1, i) - np.roll(height, 1, i)) * 1.35 for i in (0, 1)]
    nm = np.dstack((-dx, dy, np.ones_like(dx)))
    nm /= np.linalg.norm(nm, axis=2, keepdims=True)
    return make_planet_material(
        "Ancient baobab", "RoseBark", albedo, np.clip(0.848 + 0.095 * grain, 0.78, 0.92),
        (nm + 1.0) * 127.5, ao=1.0 - 0.57 * split - 0.36 * plates,
    )


def smoke_plumes():
    """Soft crossed ash wisps drifting cleanly from the 2 active miniature volcanoes (node: VentWisps)."""
    smoke = bmesh.new()
    uv = smoke.loops.layers.uv.new("UVMap")
    for k, (n, size, active) in enumerate(VENTS):
        if not active:
            continue  # Extinct volcano has cool stratified crater with no active ash plume
        frame = surface_frame(n)
        drift = [UP * 0.46 - X * 0.24, UP * 0.34 + X * 0.38][k % 2]
        for i, (height, width) in enumerate([
            (0.56, 0.145), (0.72, 0.19), (0.90, 0.235), (1.10, 0.28), (1.32, 0.35), (1.58, 0.42),
        ]):
            t = i / 5.0
            wind = frame @ V((0.088 * sin(13 * t + k), 0.110 * sin(9 * t - 0.7 * k), 0.0)) * (t ** 0.6)
            center = n * (1.0 + size * height) + (wind + drift * (t ** 1.45)) * size
            for j in range(3):
                a = j * pi / 3 + 0.73 * i + 0.27 * k
                tangent = frame @ V((cos(a), sin(a), 0.0))
                up = n * 0.95 + n.cross(tangent) * (0.48 * cos(a + i))
                p = center + tangent * size * width * 0.12 * sin(i + 4 * j)
                pts = [p + (tangent * ux + up * uy) * size * width for ux, uy in ((-1, -1), (1, -1), (1, 1), (-1, 1))]
                face = smoke.faces.new([smoke.verts.new(q) for q in pts])
                for loop, u_c, v_c in zip(face.loops, [0, 1, 1, 0], [0, 0, 1, 1]):
                    loop[uv].uv = ((i % 3 + u_c) / 3.0, (i // 3 + v_c) / 2.0)
    v, u = np.mgrid[:192, :288].astype(np.float32)
    tier = u // 96 + 3 * (1 - v // 96)
    x, y = (u % 96 - 47.5) / 47.5, (47.5 - v % 96) / 47.5
    noise = fbm3(x + 0.13 * np.sin(y * 6), y, tier, 3.5, 5, seed=912)
    wisp = ramp(0.99, 0.19, np.hypot(x, y) + 0.32 * noise) * ramp(1.0, 0.72, np.maximum(abs(x), abs(y)))
    opacity = np.clip(42 + 61 * noise, 0, 69) * wisp * (1.0 - 0.87 * (tier / 5.0) ** 1.5)
    gray = 120 + 34 * noise
    gold = ramp(1.5, 0.0, tier)
    wisp_fade = np.clip(opacity / 69.0, 0.0, 1.0)
    mist = make_planet_material(
        "RoseAsh", "RoseSmoke",
        np.dstack((gray + 48 * gold, 0.99 * gray, gray - 42 * gold, opacity)),
        np.full_like(gray, 0.96), np.full((*gray.shape, 3), [128, 128, 255]),
        emissive=common.srgb_bytes(((1.0 + 0.08 * noise) * wisp_fade)[..., None] * (0.34, 0.33, 0.32)),
        emissive_strength=0.42, emissive_jpg=False,
        alpha_mode="BLEND", double_sided=True,
    )
    link_mesh("VentWisps", smoke, mist)


def stone_material():
    """Crisp fractured stone, iron-stained veins & pores shared by stepping path, walls & shelves."""
    v, u = np.mgrid[:384, :384].astype(np.float32) * tau / 384.0
    ring = 1.4 + 0.58 * np.cos(v)
    x, y, z = ring * np.cos(u), ring * np.sin(u), 0.58 * np.sin(v)
    slab = fbm3(x, y, z, 2.5, 4, seed=237)
    shale = ridged3(x, y, z, 6.8, 3, seed=301)
    grit = fbm3(x, y, z, 32.0, 2, seed=315)
    grit += 0.32 * np.random.default_rng(2309).normal(size=u.shape).astype(np.float32)
    fault = np.exp(-np.square(19.0 * (slab + 0.048 * grit + 0.096 * shale))) * ramp(0.26, 0.53, shale)
    pores = ramp(-0.40, -0.91, grit + 0.3 * slab)
    value = 54 * slab + 58 * grit + 32 * (shale - 0.5) - 70 * fault - 40 * pores
    color = np.array([158.0, 151.0, 141.0], dtype=np.float32) + value[..., None]
    bump = 0.34 * slab + 0.42 * shale + 0.24 * grit - 0.38 * fault - 0.32 * pores
    dy, dx = [(np.roll(bump, -1, i) - np.roll(bump, 1, i)) * 1.75 for i in (0, 1)]
    nm = np.dstack((-dx, dy, np.ones_like(dx)))
    nm /= np.linalg.norm(nm, axis=2, keepdims=True)
    return make_planet_material(
        "RoseStone", "RoseStone", color, np.clip(0.84 + 0.08 * shale + 0.045 * grit, 0.72, 0.96),
        (nm + 1.0) * 127.5, ao=1.0 - 0.48 * fault - 0.34 * pores,
    )


def add_beveled_stone_slab(blocks, layer, center, frame, w, d, h, tint_rgb, rng_local):
    """Sculpt an irregular flat-bedded weathered stone slab with natural beveled edges."""
    sides = 7
    plan = []
    for k in range(sides):
        a = k * tau / sides + rng_local.uniform(-0.14, 0.14)
        rr = rng_local.uniform(0.80, 1.14)
        plan.append((w * 0.5 * rr * cos(a), d * 0.5 * rr * sin(a)))
    last = None
    for sc, z_fac, shade in [(1.06, -0.70, 0.38), (1.00, 0.18, 0.88), (0.86, 0.50, 1.0)]:
        ring = []
        for px, py in plan:
            off = V((px * sc, py * sc, h * (z_fac + rng_local.uniform(-0.07, 0.07))))
            vert = blocks.verts.new(center + frame @ off)
            vert[layer] = (tint_rgb[0] * shade, tint_rgb[1] * shade, tint_rgb[2] * shade, 1.0)
            ring.append(vert)
        if last:
            for i in range(sides):
                blocks.faces.new((last[i - 1], last[i], ring[i], ring[i - 1]))
        last = ring
    blocks.faces.new(last)


def add_dry_wall_arc(blocks, layer, grasses, curve_xy, courses, stone_h, stone_d, count):
    """Build a waist-high weathered dry-laid cobblestone windbreak wall hugging the terrain."""
    pts = [V((px, py, sqrt(max(0.05, 1.0 - px * px - py * py)))).normalized() for px, py in curve_xy]
    curve = catmull(pts, 8)
    arc = np.cumsum([0.0] + [(b - a).length for a, b in zip(curve, curve[1:])])
    arc *= count / arc[-1]

    def at(s):
        i = min(len(curve) - 2, max(0, int(np.searchsorted(arc, s)) - 1))
        return curve[i].lerp(curve[i + 1], (s - arc[i]) / max(1e-6, arc[i + 1] - arc[i])).normalized()

    def foot(t):
        return 0.50 * radius(at(t)) + 0.25 * (radius(at(t - 0.38)) + radius(at(t + 0.38)))

    for course in range(courses):
        shift = 0.46 * (course % 2)
        marks = [i + shift + rng.uniform(-0.11, 0.11) for i in range(count + 1)]
        marks[0], marks[-1] = 0.16 * course, count - 0.14 * course
        for a, b in zip(marks, marks[1:]):
            n = at((a + b) * 0.5)
            frame = surface_frame(n, n.cross(at(b) - at(a)))
            ra, rb = foot(a), foot(b)
            r = (ra + rb) * 0.5 + stone_h * (course + 0.18)
            p = n * r
            width = (at(b) - at(a)).length * r
            slope = (rb - ra) * 0.5
            notch = rng.uniform(0.28, 0.74)
            plan = [(-0.96, -0.94), (notch, -1.0), (1.0, -0.57), (1.0, 0.93), (-0.92, 0.98)]
            if rng.random() < 0.5:
                plan = [(-ux, -uy) for ux, uy in plan]
            plan = [(ux + rng.uniform(-0.07, 0.07), uy + rng.uniform(-0.10, 0.10)) for ux, uy in plan]
            value = rng.uniform(0.44, 0.86)
            hue = rng.uniform(0.90, 1.10)
            last = None
            for scale, z_f, shade in [(0.94, -0.65 if course else -1.05, 0.28), (1.0, 0.20, 0.90), (0.84, 0.54, 1.0)]:
                ring = []
                for ux, uy in plan:
                    offset = V((ux * width * 0.525 * scale, uy * stone_d * 0.5 * scale,
                                ux * slope * scale + stone_h * (z_f + rng.uniform(-0.12, 0.12))))
                    vert = blocks.verts.new(p + frame @ offset)
                    v_c = shade * value
                    vert[layer] = (v_c * hue, v_c, 0.98 * v_c / hue, 1.0)
                    ring.append(vert)
                if last:
                    for i in range(len(ring)):
                        blocks.faces.new((last[i - 1], last[i], ring[i], ring[i - 1]))
                elif course:
                    blocks.faces.new(ring[::-1])
                last = ring
            blocks.faces.new(last)
            if course == 0 and rng.random() < 0.72:
                grasses.append((p + (frame @ Y) * stone_d * rng.choice([-0.68, 0.68])).normalized())


def sanctuary():
    """Build terraced Rose rock pedestal, winding stepping-stone trail, sanctuary walls & volcanic props."""
    blocks = bmesh.new()
    layer = blocks.verts.layers.float_color.new("Tint")
    grasses = []

    # 1. Winding stone-slab & terraced stepping path from landing apron (glTF z=+0.38) up to Rose pedestal!
    trail_curve = path_points_3d(56)
    arc = np.cumsum([0.0] + [(b - a).length for a, b in zip(trail_curve, trail_curve[1:])])
    num_steps = 25
    for idx in range(num_steps):
        s = (idx + 0.5) / num_steps * arc[-1]
        k = min(len(trail_curve) - 2, max(0, int(np.searchsorted(arc, s)) - 1))
        t_seg = (s - arc[k]) / max(1e-6, arc[k + 1] - arc[k])
        n = trail_curve[k].lerp(trail_curve[k + 1], t_seg).normalized()
        tangent = (trail_curve[min(len(trail_curve) - 1, k + 1)] - trail_curve[max(0, k - 1)]).normalized()
        fr = surface_frame(n, tangent)
        # Alternate subtle lateral stepping rhythm like a handcrafted storybook garden trail
        lat_off = rng.uniform(-0.0045, 0.0045) + (0.0038 if idx % 2 == 0 else -0.0038)
        n_step = (n + (fr @ X) * lat_off).normalized()
        fr_step = surface_frame(n_step, tangent) @ Matrix.Rotation(rng.uniform(-0.18, 0.18), 3, "Z")
        p_step = n_step * (radius(n_step) + 0.0014)
        w = rng.uniform(0.024, 0.035)   # 0.96 m .. 1.40 m wide weathered flagstones
        d = rng.uniform(0.015, 0.022)   # 0.60 m .. 0.88 m deep stepping stones
        h = rng.uniform(0.0035, 0.0052) # 0.14 m .. 0.21 m thick
        v_tone = rng.uniform(0.68, 0.94)
        # Warm pale sandstone-limestone flags harmonizing with terracotta clay
        slab_tint = (v_tone * 0.98, v_tone * 0.84, v_tone * 0.72)
        add_beveled_stone_slab(blocks, layer, p_step, fr_step, w, d, h, slab_tint, rng)
        # Companion border stones & mossy grass tufts tucked along path joints
        if idx % 2 == 0:
            side_s = 1 if (idx // 2) % 2 == 0 else -1
            bn = (n_step + (fr_step @ X) * (side_s * w * 0.66)).normalized()
            bp = bn * (radius(bn) - 0.0005)
            mark = len(blocks.verts)
            pr = rng.uniform(0.0032, 0.0068)
            add_rock(blocks, bp, pr * 1.15, pr * 0.85, pr * 0.58, rng, 1, surface_frame(bn))
            tint_after(blocks, mark, (0.78 * v_tone, 0.50 * v_tone, 0.36 * v_tone))
            if rng.random() < 0.75:
                grasses.append((n_step + (fr_step @ X) * (-side_s * w * 0.58)).normalized())

    # 2. Low waist-high curved dry-stone sanctuary walls flanking the Rose pedestal (0.88..1.05 m tall)
    # West arc curving smoothly beside the upper stepping trail
    add_dry_wall_arc(blocks, layer, grasses, [
        (-0.072, -0.145), (-0.118, -0.105), (-0.135, -0.042), (-0.122, 0.038), (-0.075, 0.095),
    ], courses=4, stone_h=0.0058, stone_d=0.014, count=15)
    # East arc embracing the Rose & garden spade while leaving a welcoming south gate for the trail
    add_dry_wall_arc(blocks, layer, grasses, [
        (0.068, -0.118), (0.112, -0.075), (0.128, -0.005), (0.105, 0.072), (0.045, 0.118),
    ], courses=4, stone_h=0.0058, stone_d=0.014, count=14)
    # Mid-hemisphere dry-stone retaining terraces matching the full-sphere study
    for guide, cnt in [
        ([(329, 335), (350, 324), (365, 325), (388, 334), (411, 334), (433, 327)], 12),
        ([(556, 389), (580, 376), (606, 358), (632, 347), (652, 346), (674, 357)], 12),
    ]:
        pts = [station(gx, gy).normalized() for gx, gy in guide]
        curve = catmull(pts, 8)
        arc_m = np.cumsum([0.0] + [(b - a).length for a, b in zip(curve, curve[1:])])
        arc_m *= cnt / arc_m[-1]
        for course in range(3):
            shift = 0.46 * (course % 2)
            marks = [i + shift + rng.uniform(-0.11, 0.11) for i in range(cnt + 1)]
            marks[0], marks[-1] = 0.16 * course, cnt - 0.14 * course
            for a, b in zip(marks, marks[1:]):
                s_mid = (a + b) * 0.5
                ii = min(len(curve) - 2, max(0, int(np.searchsorted(arc_m, s_mid)) - 1))
                n = curve[ii].lerp(curve[ii + 1], (s_mid - arc_m[ii]) / max(1e-6, arc_m[ii + 1] - arc_m[ii])).normalized()
                # Check next point for tangent
                i2 = min(len(curve) - 1, ii + 1)
                frame = surface_frame(n, n.cross(curve[i2] - curve[ii]))
                r = radius(n) + 0.014 * (course + 0.22)
                p = n * r
                w_b = 0.036
                h_b = 0.014
                d_b = 0.028
                add_beveled_stone_slab(blocks, layer, p, frame, w_b, d_b, h_b, (0.68, 0.65, 0.61), rng)
                if course == 0 and rng.random() < 0.65:
                    grasses.append((p + (frame @ Y) * d_b * 0.65).normalized())

    # 3. Multi-tiered sculpted terracotta rock pedestal mound under the Rose Cloche (BASE = 1.0220)
    # 3 stepped natural irregular terracotta rock strata (smooth & richly detailed up close!)
    for tier_idx, (r_lo, r_hi, z_lo, z_hi, sides_p, shade_lo, shade_hi) in enumerate([
        (0.072, 0.056, 0.994, 1.009, 28, 0.52, 0.82),
        (0.055, 0.043, 1.006, 1.0165, 28, 0.70, 0.90),
        (0.042, 0.0335, 1.014, BASE, 32, 0.80, 0.98),
    ]):
        plan = []
        for i in range(sides_p):
            a = i * tau / sides_p
            jitter = 1.0 + 0.09 * sin(3 * a + tier_idx * 1.4) + 0.05 * cos(5 * a - tier_idx) + rng.uniform(-0.04, 0.04)
            plan.append((cos(a) * jitter, sin(a) * jitter * 0.97))
        last = None
        for r_sc, z_val, sh in [
            (r_lo, z_lo, shade_lo),
            (0.5 * (r_lo + r_hi), 0.55 * z_lo + 0.45 * z_hi, 0.5 * (shade_lo + shade_hi)),
            (r_hi, z_hi, shade_hi),
            (r_hi * 0.92, z_hi + (0.0005 if tier_idx < 2 else 0.0), shade_hi),
        ]:
            ring = []
            for ux, uy in plan:
                dz = rng.uniform(-0.0012, 0.0005) if z_val < BASE - 0.0002 else 0.0
                vert = blocks.verts.new(V((ux * r_sc, uy * r_sc, z_val + dz)))
                vert[layer] = (0.88 * sh, 0.56 * sh, 0.40 * sh, 1.0)
                ring.append(vert)
            if last:
                for i in range(sides_p):
                    blocks.faces.new((last[i - 1], last[i], ring[i], ring[i - 1]))
            last = ring
        blocks.faces.new(last)
    # Flanking sculpted pedestal shoulder boulders & threshold stepping stone at -Y entrance
    for i in range(14):
        a = i * tau / 14.0 + rng.uniform(-0.15, 0.15)
        if abs(a - 1.5 * pi) < 0.35:
            continue  # Keep south entrance step clean
        rad_b = rng.uniform(0.046, 0.068)
        bn = V((rad_b * cos(a), rad_b * sin(a), sqrt(1.0 - rad_b * rad_b))).normalized()
        bp = bn * (radius(bn) + 0.001)
        mark = len(blocks.verts)
        br = rng.uniform(0.008, 0.017)
        add_rock(blocks, bp - bn * (0.25 * br), br * 1.2, br * 0.9, br * 0.72, rng, 2, surface_frame(bn))
        tint_after(blocks, mark, (0.86, 0.54, 0.39))
        if i % 2 == 0:
            grasses.append((bn + V((cos(a) * 0.012, sin(a) * 0.012, 0.0))).normalized())

    # 4. Layered terracotta rock shelves jutting naturally from the walkable northern slopes
    shelf_sites = [
        (-0.22, -0.18), (0.24, -0.14), (-0.28, 0.08), (0.26, 0.12),
        (-0.18, 0.25), (0.16, 0.28), (-0.15, -0.38), (0.18, -0.34),
        (-0.36, -0.12), (0.35, -0.02), (-0.08, -0.52), (0.28, -0.44),
    ]
    for sx, sy in shelf_sites:
        n = V((sx, sy, sqrt(max(0.05, 1.0 - sx * sx - sy * sy)))).normalized()
        if not is_clear_of_walkway(n, margin=0.068):
            continue
        if any((n - vn).length < vr * 1.08 for vn, vr, _ in VENTS):
            continue
        fr = surface_frame(n) @ Matrix.Rotation(rng.uniform(0, tau), 3, "Z")
        base_p = n * (radius(n) - 0.003)
        w = rng.uniform(0.036, 0.068)  # 1.4 m .. 2.7 m wide layered clay-stone shelves
        d = rng.uniform(0.022, 0.044)
        for tier in range(2):
            p_t = base_p + fr @ V((tier * 0.006, tier * 0.003, tier * 0.010))
            add_beveled_stone_slab(
                blocks, layer, p_t, fr, w * (1.0 - 0.28 * tier), d * (1.0 - 0.24 * tier),
                rng.uniform(0.009, 0.014), (0.86 - 0.06 * tier, 0.54 - 0.04 * tier, 0.39 - 0.03 * tier), rng,
            )

    # 5. Dark volcanic basalt boulders clustered around the 3 miniature volcano cones & trail borders
    mark_basalt = len(blocks.verts)
    for vn, vr, _ in VENTS:
        vfr = surface_frame(vn)
        for _ in range(36):
            ba = rng.uniform(0.0, tau)
            bd = vr * rng.uniform(0.85, 1.65)
            bn = (vn + vfr @ V((cos(ba) * bd, sin(ba) * bd, 0.0))).normalized()
            if not is_clear_of_walkway(bn, margin=0.048):
                continue
            bp = bn * radius(bn)
            br = rng.uniform(0.0045, 0.022)  # 0.18 m .. 0.88 m jagged volcanic basalt boulders
            add_rock(blocks, bp - bn * (0.28 * br), br * 1.15, br * 0.85, br * 0.68, rng, 1, surface_frame(bn))
    tint_after(blocks, mark_basalt, (0.30, 0.27, 0.25))

    # 6. Warm terracotta rock shards & close-up pebble clusters across northern walking zone + globe
    mark_shards = len(blocks.verts)
    for i in range(240):
        angle = rng.uniform(0.085, 0.56) if i < 145 else rng.uniform(0.45, 2.95)
        a = rng.uniform(0.0, tau)
        d = V((cos(a) * sin(angle), sin(a) * sin(angle), cos(angle))).normalized()
        if any((d - vn).length < vr * 0.92 for vn, vr, _ in VENTS):
            continue
        if i < 145 and not is_clear_of_walkway(d, margin=0.042):
            continue
        p = d * radius(d)
        size = rng.uniform(0.0028, 0.0155) if i < 145 else rng.uniform(0.008, 0.036)
        frame = surface_frame(d) @ Matrix.Rotation(rng.uniform(0, tau), 3, "Z")
        ring = [blocks.verts.new(p + frame @ V((size * cos(ang), size * 0.74 * sin(ang), -0.28 * size)))
                for ang in (0.0, 1.24, 2.62, 3.69, 5.05)]
        pa, pb = [blocks.verts.new(p + frame @ V((s * size, 0.11 * size, rng.uniform(0.30, 0.72) * size)))
                  for s in (-0.37, 0.43)]
        for face in [(ring[0], ring[1], pb), (ring[1], ring[2], pa, pb), (ring[2], ring[3], pa),
                     (ring[3], ring[4], pb, pa), (ring[4], ring[0], pb)]:
            blocks.faces.new(face)
        # Tiny companion pebble cluster for close-up ground detail
        if i < 90 and size > 0.0055:
            for _ in range(2):
                pa_ang = rng.uniform(0, tau)
                pn = (d + frame @ V((cos(pa_ang) * size * 1.4, sin(pa_ang) * size * 1.4, 0.0))).normalized()
                pp = pn * radius(pn)
                pr = rng.uniform(0.0018, 0.0046)  # 7 cm .. 18 cm pebbles
                add_rock(blocks, pp - pn * (0.30 * pr), pr * 1.1, pr * 0.85, pr * 0.55, rng, 1, surface_frame(pn))
    tint_after(blocks, mark_shards, (0.85, 0.54, 0.39))

    # 7. Rich dark fertile humus garden soil bed inside the Cloche + fresh dug earth around the spade!
    mark_soil = len(blocks.verts)
    add_lathe(blocks, Z * BASE, Z, [
        (0.0252, 0.0005), (0.0246, 0.0032), (0.0185, 0.0052), (0.0102, 0.0066), (0.0, 0.0072),
    ], 28)
    # Give the garden earth rich irregular tilled topography + clustered dark soil clods
    blocks.verts.ensure_lookup_table()
    for idx_v in range(mark_soil, len(blocks.verts)):
        co = blocks.verts[idx_v].co
        if co.z > BASE + 0.0018:
            co.z += 0.0012 * sin(co.x * 310.0) * cos(co.y * 340.0) + rng.uniform(-0.0004, 0.0005)
    for i in range(52):
        a = rng.uniform(0.0, tau)
        if i < 14:
            p = SPADE + V((0.008 * cos(a), 0.006 * sin(a), 0.0005))
            add_rock(blocks, p, 0.0052, 0.0042, rng.uniform(0.0018, 0.0040), rng, 1)
        else:
            d_soil = rng.uniform(0.0015, 0.0225)
            h_soil = BASE + 0.0072 * (1.0 - (d_soil / 0.025) ** 2)
            p = V((d_soil * cos(a), d_soil * sin(a), h_soil))
            add_rock(blocks, p, rng.uniform(0.0024, 0.0046), rng.uniform(0.0020, 0.0038), rng.uniform(0.0014, 0.0026), rng, 1)
    tint_after(blocks, mark_soil, (0.018, 0.009, 0.005))

    stone = stone_material()
    blocks.normal_update()
    for edge in blocks.edges:
        if edge.is_manifold and edge.calc_face_angle() > 0.92:
            edge.smooth = False
    painted_mesh("Sanctuary", blocks, stone, True, 22.0)
    return grasses


def hardware():
    """Crisp antique brass Cloche bezel + Little Prince's cupped iron garden spade."""
    bm = bmesh.new()
    bm.verts.layers.float_color.new("Tint")
    # Turned stepped antique brass bezel calibrated to BELL_RADIUS = 0.0265 R (2.12 m diameter)
    add_lathe(bm, BASE * Z, Z, [
        (0.0294, -0.0016), (0.0298, 0.0004), (0.0290, 0.0014),
        (0.0278, 0.0020), (0.0282, 0.0030), (0.0274, 0.0038),
        (0.0252, 0.0038), (0.0246, 0.0016),
    ], 56)
    # Subtle brass ornamental rivets around the outer bezel flange
    for i in range(16):
        a = i * tau / 16.0
        add_sphere(bm, V((0.0289 * cos(a), 0.0289 * sin(a), BASE + 0.0017)), 0.00055, subdiv=1)
    tint_after(bm, 0, (1.0, 0.62, 0.22))

    mark = len(bm.verts)
    # Cupped iron spade blade + socket + T-handle straps
    last = None
    for z, width, bend in [(-0.018, 0.006, -0.012), (0.001, 0.024, -0.006),
                           (0.033, 0.027, 0.0), (0.045, 0.026, 0.0), (0.049, 0.020, 0.0)]:
        row = []
        for i in range(-4, 5):
            t = i / 4.0
            row.append(bm.verts.new(spade_point(width * t, bend - 0.009 * t * t, z - 0.004 * t * t)))
        if last:
            for j in range(8):
                bm.faces.new((last[j], last[j + 1], row[j + 1], row[j]))
        last = row
    socket = [(0, 0.021), (0.0085, 0.042), (0.007, 0.068), (0.008, 0.072), (0.008, 0.077), (0.006, 0.077)]
    add_lathe(bm, SPADE, SHOVEL @ Z, [(r * SPADE_SCALE, h * SPADE_SCALE) for r, h in socket], 12)
    for side in (-1, 1):
        add_tube(bm, [
            (spade_point(0, 0, 0.185), 0.0018 * SPADE_SCALE),
            (spade_point(side * 0.014, 0, 0.201), 0.0012 * SPADE_SCALE),
            (spade_point(side * 0.021, 0, 0.218), 0.0013 * SPADE_SCALE),
            (spade_point(side * 0.021, 0, 0.224), 0.0018 * SPADE_SCALE),
        ], sides=7, cap_ends=True)
    tint_after(bm, mark, (0.91, 0.96, 1.0))
    mat = textured_prop_mat("Antique brass & iron", "RoseHardware", (0.92, 0.85, 0.75),
                            (0.48, 0.43, 0.40), 0.36, 0.80, "metal", 160, 321)
    mat.use_backface_culling = False
    painted_mesh("BrassRimAndSpade", bm, mat, True, 54.0)


def rose(grasses):
    """Sculpt velvety crimson rose rooted deep in the soil mound, enclosed in Crystal Cloche."""
    stem, petals = bmesh.new(), bmesh.new()
    # Scale factor mapping canonical local botanical coordinates (0..0.354) into CLOCHE = 0.0700 R
    bot_scale = CLOCHE / 0.348
    # Start stem rooted deep inside the dark soil mound and extending cleanly into the rose calyx!
    root = BASE * Z + Z * 0.006
    stem_line = catmull([
        root,
        root + V((0.009, 0.002, 0.074)),
        root + V((-0.007, 0.006, 0.160)),
        root + V((0.002, 0.000, 0.236)),
    ], 4)
    add_tube(stem, [(p, 0.0048 - i * 0.00013) for i, p in enumerate(stem_line)], sides=10)
    # Sharp rose thorns along the graceful S-curved stem
    for i in (3, 5, 8, 10):
        add_cyl(stem, stem_line[i], stem_line[i] + V(((-1) ** i * 0.011, -0.004, -0.006)), 0.0026, 0.0, segs=6)
    # 4 compound serrated leaves with raised midribs & drooping botanical curvature
    for i, a, length, w in [
        (3, -0.18, 0.078, 0.019),
        (5, -1.25, 0.066, 0.017),
        (7, 2.95, 0.080, 0.021),
        (9, 1.35, 0.058, 0.015),
    ]:
        d = V((cos(a), sin(a), 0.0))
        across = Z.cross(d) * 0.76 + Z * 0.65
        p = stem_line[i]
        start = p + d * 0.013 + Z * 0.009
        add_cyl(stem, p, start, 0.0018, 0.0012, segs=6)
        last = None
        for k in range(11):
            t = k / 10.0
            span = w * (0.92 if k % 2 else 1.12) * (0.035 + sin(pi * t) ** 0.76)
            mid = start + d * (length * t) + Z * (0.013 * sin(pi * t) + 0.018 * t - 0.010 * t * t)
            row = [stem.verts.new(mid + across * (s * span) - Z * (abs(s) * span * 0.30)) for s in (-1, 0, 1)]
            if last:
                for j in range(2):
                    stem.faces.new((last[j], row[j], row[j + 1], last[j + 1]))
            last = row
    # Calyx receptacle & 6 curved sepals cradling the base of the crimson petals with ZERO gap!
    add_sphere(stem, stem_line[-1] - Z * 0.004, 0.011, scale=(1.0, 1.0, 0.78), subdiv=2)
    for i in range(6):
        a = i * tau / 6.0
        add_cyl(stem, stem_line[-2], stem_line[-1] + V((0.028 * cos(a), 0.028 * sin(a), -0.002)), 0.0064, 0.0, segs=6)

    for v in stem.verts:
        v.co = BASE * Z + (v.co - BASE * Z) * bot_scale
    stem_vert_count = len(stem.verts)
    tint_after(stem, 0, (0.22, 0.64, 0.18))
    layer = stem.verts.layers.float_color["Tint"]

    # Walkable dry mossy grass tufts tucked along stepping stones, sanctuary walls & rock pedestal
    for n in grasses:
        g_root = n * (radius(n) - 0.0010)
        for i in range(7):
            angle = i * 2.4
            tangent = surface_frame(n) @ V((cos(angle), sin(angle), 0.0))
            side = n.cross(tangent)
            h = rng.uniform(0.0065, 0.0155)  # 26 cm .. 62 cm delicate wild grass blades at R=40 m
            base = g_root + tangent * rng.uniform(0.0, 0.0025)
            tip = base + n * h + tangent * rng.uniform(0.002, 0.007)
            a, b = [stem.verts.new(base + side * (s * 0.00058)) for s in (-1, 1)]
            c, d_v = [stem.verts.new(base.lerp(tip, 0.56) + n * 0.0014 + side * (s * 0.00040)) for s in (-1, 1)]
            e = stem.verts.new(tip)
            stem.faces.new((a, b, d_v, c))
            stem.faces.new((c, d_v, e))
            for vertex in (a, b, c, d_v, e):
                shade = 0.36 if vertex in (a, b) else 1.0
                vertex[layer] = (shade, 0.86 * shade, 0.49 * shade, 1.0)
    green = textured_prop_mat("RoseLeaves", "RoseLeaves", (0.92, 0.89, 0.51), (0.41, 0.36, 0.19),
                              0.72, 0.0, "fabric", 96, 239)
    green.use_backface_culling = False
    painted_mesh("SepalsAndFoliage", stem, green, True, 44.0)

    # 5 spiral tiers of overlapping curled velvety crimson rose petals facing the approach (-Y Blender / +Z glTF)
    center = stem_line[-1] - Z * 0.008
    basis = Matrix.Rotation(0.56, 3, "X") @ Matrix.Rotation(-0.10, 3, "Y")
    petal_uv = petals.loops.layers.uv.new("UVMap")
    petals.verts.layers.float_color.new("Tint")
    tint = petals.verts.layers.float_color["Tint"]
    angle = 0.21
    for tier, (count, outer, height, spread, lip) in enumerate([
        (6, 0.072, 0.048, 0.86, 0.015),
        (6, 0.058, 0.060, 0.84, 0.012),
        (5, 0.042, 0.070, 0.88, 0.008),
        (5, 0.026, 0.078, 1.05, 0.004),
        (3, 0.013, 0.082, 1.38, 0.0015),
    ]):
        for i in range(count):
            angle += tau / count + 0.057
            last = None
            for j in range(6):
                t = j / 5.0
                row = []
                for k in range(9):
                    s = (k - 4) / 4.0
                    a = angle + s * spread * (0.52 + 0.48 * t) + 0.34 * t
                    curl = t ** 5
                    r = outer * (0.13 + 0.78 * sin(1.85 * t) - 0.07 * s * s + 0.059 * s) + lip * curl
                    z = height * t - (0.27 * s * s + 0.075 * s) * height * t - 0.65 * lip * curl
                    z += curl * (0.002 * cos(5 * s + i) + 0.0021 * sin(angle * 3))
                    vert = petals.verts.new(center + basis @ V((cos(a) * r, sin(a) * r, z)))
                    vert[tint] = (0.22 + 0.78 * t * t, 0.13 + 0.80 * t, 0.22 + 0.67 * t, 1.0)
                    row.append(vert)
                if last:
                    for k in range(8):
                        face = petals.faces.new((last[k], last[k + 1], row[k + 1], row[k]))
                        for loop, u_c, v_c in zip(face.loops, [k, k + 1, k + 1, k], [j - 1, j - 1, j, j]):
                            loop[petal_uv].uv = (0.02 + 0.12 * u_c, (tier + 0.018 + 0.19 * v_c) / 5.0)
                last = row
    v, u = np.mgrid[:160, :96].astype(np.float32)
    row = (159.0 - v) / 32.0
    t = row % 1.0
    fibres = np.sin(0.74 * u + 0.82 * np.cos(0.04 * v + u * 0.13))
    rim = np.exp(-np.square((t - 0.957) / 0.11))
    shine = np.clip(0.115 + 0.39 * t + 0.49 * rim + 0.085 * np.floor(row) + 0.048 * fibres, 0.0, 1.0)
    albedo = np.dstack((169 + 79 * t, 3 + 8 * t + 58 * rim, 10 + 17 * t + 43 * rim))
    emission = np.dstack((252 * shine, 66 * shine ** 3.5, 72 * shine ** 3))
    crimson = make_planet_material(
        "RoseVelvet", "RoseVelvet", albedo, 0.58 + 0.04 * fibres,
        np.dstack((128 + 7 * fibres, 128 + 6 * rim, 255 - 0 * rim)),
        emissive=emission, emissive_strength=1.22, double_sided=True,
    )
    for v in petals.verts:
        v.co = BASE * Z + (v.co - BASE * Z) * bot_scale
    # Shift BOTH petals AND the rose stem/calyx together so sepals embrace the corolla with ZERO gap!
    petal_zs = [v.co.z for v in petals.verts]
    rose_mid_z = 0.5 * (min(petal_zs) + max(petal_zs))
    dz_align = ROSE_ANCHOR_Y - rose_mid_z
    for v in petals.verts:
        v.co.z += dz_align
    # Also nudge the linked SepalsAndFoliage rose-stem vertices (first stem_vert_count verts) by dz_align!
    foliage_obj = bpy.data.objects["SepalsAndFoliage"]
    for idx_v in range(min(stem_vert_count, len(foliage_obj.data.vertices))):
        v_co = foliage_obj.data.vertices[idx_v].co
        # Smoothly anchor base inside soil while keeping calyx/sepals locked to petals
        t_up = max(0.0, min(1.0, (v_co.z - BASE) / 0.040))
        v_co.z += dz_align * t_up
    foliage_obj.data.update()
    print(f"[ROSE] blossom center Z={ROSE_ANCHOR_Y:.6f}R (shifted {dz_align:+.5f}R, span {min(petal_zs)+dz_align:.4f}..{max(petal_zs)+dz_align:.4f}R)")
    painted_mesh("CrimsonRose", petals, crimson, True, 44.0)

    # Crystal Glass Cloche Dome (node: ClocheDome) — single-sided outward-wound BLEND glass, 2.80 m tall!
    glass = bmesh.new()
    profile = [(BELL_RADIUS + 0.0005, 0.0020), (BELL_RADIUS, 0.0045), (BELL_RADIUS, CLOCHE - BELL_RADIUS)]
    profile += [
        (BELL_RADIUS * cos(a), CLOCHE - BELL_RADIUS * (1.0 - sin(a)))
        for a in (i * pi / 24.0 for i in range(1, 13))
    ]
    add_lathe(glass, BASE * Z, Z, profile, 56)
    jar = add_glass_mat("Cloche crystal", tint=(0.082, 0.128, 0.175), rough=0.045, alpha=0.055, ior=1.50)
    jar.node_tree.nodes["Principled BSDF"].inputs["Specular IOR Level"].default_value = 0.65
    jar.use_backface_culling = True
    link_mesh("ClocheDome", glass, jar)


SPADE_SCALE = SPADE_LENGTH / 0.248


def spade_point(x, y, z):
    return SPADE + SHOVEL @ V((x, y, z)) * SPADE_SCALE


def preserve_cloche_ior(path):
    """Blender omits glTF's default IOR of 1.5. Keep it explicit in the shipping material."""
    raw = path.read_bytes()
    end = 20 + struct.unpack_from("<I", raw, 12)[0]
    doc = json.loads(raw[20:end])
    mat = next(m for m in doc["materials"] if m["name"] == "Cloche crystal")
    ext = mat["extensions"]
    if "ior" in ext.get("KHR_materials_ior", {}):
        return
    bsdf = bpy.data.materials[mat["name"]].node_tree.nodes["Principled BSDF"]
    ior = bsdf.inputs["IOR"].default_value
    assert ior == 1.5, "Only the default IOR may be omitted"
    ext["KHR_materials_ior"] = {"ior": ior}
    if "KHR_materials_ior" not in doc["extensionsUsed"]:
        doc["extensionsUsed"].append("KHR_materials_ior")
    chunk = json.dumps(doc, separators=(",", ":")).encode()
    chunk += b" " * (-len(chunk) % 4)
    header = bytearray(raw[:20])
    struct.pack_into("<II", header, 8, len(raw) - end + 20 + len(chunk), len(chunk))
    path.write_bytes(header + chunk + raw[end:])


def verify_export():
    """Verify v1.3 Showcase budget, required Kotlin nodes, cloche IOR/winding, and crisp PBR maps."""
    path = WORLDS_ASSETS / "PlanetRose.glb"
    with path.open("rb") as f:
        magic, version, size, length, kind = struct.unpack("<4sIII4s", f.read(20))
        assert (magic, version, kind) == (b"glTF", 2, b"JSON")
        doc = json.loads(f.read(length))
        blob_size, tag = struct.unpack("<I4s", f.read(8))
        assert tag == b"BIN\x00"
        blob = f.read(blob_size)
    assert size == path.stat().st_size and size <= 7.5 * 1024 ** 2, size
    primitives = [p for m in doc["meshes"] for p in m["primitives"]]
    triangles = sum(doc["accessors"][p["indices"]]["count"] // 3 for p in primitives)
    assert len(doc["materials"]) <= 9
    assert {"CrimsonRose", "ClocheDome", "BaobabRoots", "RoseBody", "Sanctuary",
            "SepalsAndFoliage", "VentWisps", "BrassRimAndSpade"} == {m["name"] for m in doc["meshes"]}
    for material in doc["materials"]:
        pbr = material["pbrMetallicRoughness"]
        if "metallicRoughnessTexture" in pbr:
            assert material["occlusionTexture"]["index"] == pbr["metallicRoughnessTexture"]["index"]
    terrain = next(m for m in doc["materials"] if m["name"] == "RoseCaldera")
    assert "occlusionTexture" in terrain and "normalTexture" in terrain
    for key, dims in [("normalTexture", (2048, 1024)), ("occlusionTexture", (1024, 512)), ("emissiveTexture", (1024, 512))]:
        image = doc["images"][doc["textures"][terrain[key]["index"]]["source"]]
        view = doc["bufferViews"][image["bufferView"]]
        offset = view.get("byteOffset", 0)
        assert image["mimeType"] == "image/png" and blob[offset : offset + 4] == b"\x89PNG"
        assert struct.unpack_from(">II", blob, offset + 16) == dims
    dome = next(m for m in doc["meshes"] if m["name"] == "ClocheDome")
    shell, = dome["primitives"]
    cloche_mat = doc["materials"][shell["material"]]
    assert cloche_mat["name"] == "Cloche crystal" and cloche_mat["alphaMode"] == "BLEND"
    assert not cloche_mat.get("doubleSided", False)
    ext = cloche_mat["extensions"]
    assert {"KHR_materials_ior", "KHR_materials_specular"} <= set(doc["extensionsUsed"])
    ior = ext["KHR_materials_ior"]["ior"]
    specular = ext["KHR_materials_specular"]
    assert ior == 1.5 and specular.get("specularFactor", 1) == 1
    assert np.allclose(specular["specularColorFactor"], [1.3, 1.3, 1.3])
    print(f"[CLOCHE] KHR_materials_ior={ior}, KHR_materials_specular={specular}")

    positions = doc["accessors"][shell["attributes"]["POSITION"]]
    crown = positions["max"][1]
    assert abs(crown - BASE - CLOCHE) < 0.0002, (crown, BASE + CLOCHE)

    def samples(accessor):
        view = doc["bufferViews"][accessor["bufferView"]]
        offset = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
        width = {"SCALAR": 1, "VEC3": 3}[accessor["type"]]
        dtype = np.dtype({5121: "u1", 5123: "<u2", 5125: "<u4", 5126: "<f4"}[accessor["componentType"]])
        stride = view.get("byteStride", width * dtype.itemsize)
        return np.ndarray((accessor["count"], width), dtype, blob, offset, (stride, dtype.itemsize))

    assert shell.get("mode", 4) == 4
    indices = samples(doc["accessors"][shell["indices"]]).reshape(-1, 3)
    faces = samples(positions).astype(np.float64)[indices]
    edges = np.roll(faces, -1, axis=1) - faces
    first = np.linalg.norm(edges, axis=2).argmin(axis=1)
    rows = np.arange(len(faces))
    normals = np.cross(edges[rows, first], edges[rows, (first + 1) % 3])
    dome_center = (0.0, BASE + CLOCHE * 0.5, 0.0)
    outward = (normals * (faces.mean(axis=1) - dome_center)).sum(axis=1)
    assert (outward > 0).all(), "ClocheDome has inward or degenerate triangles"
    print(f"[CLOCHE] single-sided BLEND, {len(faces)} outward tris, height={CLOCHE*WORLD_R:.2f} m ({CLOCHE:.4f}R), peak={crown:.4f}R")
    print(f"[ANCHOR] exact Rose anchor (glTF Y-up) = (0.0000, {ROSE_ANCHOR_Y:.4f}, 0.0000)")
    print(f"[BUDGET] {triangles} tris, {size / (1024*1024):.2f} MB ({size} bytes), {len(doc['materials'])} materials")


def build():
    global ground, SPADE, SHOVEL
    bpy.ops.wm.read_factory_settings(use_empty=True)
    rng.seed(61202)
    ground = build_surface()
    # Plant the Little Prince's garden spade cleanly beside the terracotta rock pedestal mound
    n = V((0.062, -0.028, 1.0)).normalized()
    SPADE = n * radius(n)
    SHOVEL = surface_frame(n + V((0.145, 0.055, 0.0)), Y) @ Matrix.Rotation(-0.14, 3, "Z")
    roots()
    smoke_plumes()
    grass = sanctuary()
    hardware()
    rose(grass)
    for obj in bpy.context.scene.objects:
        assert len(obj.data.polygons), obj.name
        print("[MESH]", obj.name, len(obj.data.polygons))
    triangles = sum(len(o.data.polygons) for o in bpy.context.scene.objects)
    print(f"[TOTAL] {triangles} tris", flush=True)
    bpy.context.view_layer.update()
    bpy.data.objects["RoseBody"].data.materials[0] = bake_world()
    export_glb("PlanetRose")
    preserve_cloche_ior(WORLDS_ASSETS / "PlanetRose.glb")
    verify_export()


def space_backdrop(scene, close):
    size = 1536
    y, x = np.mgrid[:864, :size].astype(np.float32) / 1.5
    rng_sky = np.random.default_rng(431)
    sx, sy, solar_r = (136, 409, 48) if close else (144, 457, 29)
    d = np.hypot(x - sx, y - sy) / solar_r
    granules = fbm3(x, y, x * 0.4, 0.27, 4, seed=412)
    disc = ramp(1.02, 0.974, d + 0.009 * granules)
    power = (0.033 * np.exp(-d * 0.29) + 0.24 * np.exp(-1.32 * (d - 1)) +
             1.49 * np.exp(-5.6 * np.abs(d - 1)) + disc * (2.4 + 3.8 * granules))
    sky = np.zeros((*x.shape, 4), dtype=np.float32)
    sky[:, :, :3] = (0.00072, 0.00083, 0.00122)
    sky[:, :, :3] += power[..., None] * np.array([1.0, 0.388, 0.048], dtype=np.float32)
    dust = rng_sky.uniform(size=x.shape)
    sky[:, :, :3] += (np.maximum(0.0, (dust - 0.997) / 0.003) ** 6 * 0.144)[..., None]
    sky[:, :, 3] = 1.0
    im = bpy.data.images.new("Starfield", width=size, height=864, float_buffer=True)
    im.pixels.foreach_set(sky.ravel())
    world = scene.world = bpy.data.worlds.new("B-612 sky")
    tree = world.node_tree
    nodes, link = tree.nodes, tree.links.new
    tex = nodes.new("ShaderNodeTexImage")
    tex.image = im
    link(nodes.new("ShaderNodeTexCoord").outputs["Window"], tex.inputs["Vector"])
    mix = nodes.new("ShaderNodeMixRGB")
    link(nodes.new("ShaderNodeLightPath").outputs["Is Camera Ray"], mix.inputs[0])
    mix.inputs[1].default_value = (0.009, 0.011, 0.017, 1.0)
    link(tex.outputs[0], mix.inputs[2])
    link(mix.outputs[0], nodes["Background"].inputs["Color"])


def preview():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(WORLDS_ASSETS / "PlanetRose.glb"))
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.samples = 44
    scene.cycles.max_bounces = 5
    scene.cycles.transparent_max_bounces = 12
    scene.cycles.use_denoising = True
    scene.view_settings.view_transform = "AgX"
    scene.render.resolution_x, scene.render.resolution_y = 1536, 864
    scene.render.image_settings.file_format = "PNG"

    def place(obj, pos, target):
        obj.location = pos
        obj.rotation_euler = (V(target) - V(pos)).to_track_quat("-Z", "Y").to_euler()

    def softbox(name, position, target, watts, color, size, height=None):
        data = bpy.data.lights.new(name, "AREA")
        data.energy, data.color, data.size = watts, color, size
        if height:
            data.shape, data.size_y = "RECTANGLE", height
        ob = bpy.data.objects.new(name, data)
        scene.collection.objects.link(ob)
        place(ob, position, target)
        if name.startswith("Reflection"):
            ob.visible_diffuse = False
            ob.visible_shadow = False

    softbox("Sun", (-5.32, 2.19, 3.88), (0, 0, 0), 1360, (1.0, 0.791, 0.57), 0.47)
    softbox("Space rim", (3.9, 4.5, 1.96), (0, 0, 0), 356, (0.55, 0.70, 1.0), 2.1)
    softbox("Fill", EYE * 4 + X * 1.6, (0, 0, 0), 61, (1.0, 0.92, 0.97), 3.7)
    softbox("Crown", (-1.2, -0.96, 2.01), Z, 7, (1.0, 0.82, 0.63), 0.24)
    softbox("Dawn", (-4.7, -1.6, -0.55), (0, 0, 0), 158, (1.0, 0.73, 0.58), 0.91)
    softbox("Limb", -X * 3.1 - EYE * 1.35 - UP * 0.54, (0, 0, 0), 390, (1.0, 0.77, 0.54), 0.54)
    for side in (-1, 1):
        softbox("Reflection strip", (0.28 * side, 0.55, 1.06), Z * ROSE_ANCHOR_Y, 38, (1.0, 0.68, 0.31), 0.06, 0.35)
    softbox("Reflection glint", (-0.38, 0.16, 1.28), Z * ROSE_ANCHOR_Y, 48, (1.0, 0.79, 0.53), 0.08)
    softbox("Petal light", (-0.025, -0.032, 1.088), Z * ROSE_ANCHOR_Y, 0.04, (1.0, 0.32, 0.16), 0.015)
    softbox("Reflection dome", (0.0, 0.42, 1.56), Z * ROSE_ANCHOR_Y, 18, (0.71, 0.81, 1.0), 0.55, 0.22)
    cam = scene.camera = bpy.data.objects.new("Camera", bpy.data.cameras.new("Lens"))
    scene.collection.objects.link(cam)
    cam.data.clip_start = 0.005
    for name, pos, target, lens, shift in [
        ("sphere", EYE * DISTANCE, (0, 0, 0), FOCAL * 36.0 / 1024.0, 18.0 / 1024.0),
        ("surface", (-0.045, -0.255, 1.004), (0.0, 0.0, 1.055), 32, 0.0),
    ]:
        space_backdrop(scene, name == "surface")
        cam.data.lens, cam.data.shift_y = lens, shift
        place(cam, pos, target)
        scene.render.filepath = str(LOOKDEV / f"PlanetRose_{name}.png")
        bpy.ops.render.render(write_still=True)


if "--review" not in sys.argv:
    common.CACHE = common.CACHE / "Rose"
    build()
if "--build-only" not in sys.argv:
    preview()
