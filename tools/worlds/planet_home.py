"""Sahara dune sea. Unit sphere, Blender +Z maps to the Harbor's +Y at 90 m/R."""
import random
import sys
from math import atan2, cos, pi, sin, sqrt, tau
from pathlib import Path

import bmesh
import bpy
import numpy as np
from mathutils import Matrix
from mathutils.bvhtree import BVHTree

sys.path.insert(0, str(Path(__file__).resolve().parent))
from common import (
    CACHE, V, X, Y, Z, add_bevel_box, add_box, add_cyl, add_lathe, add_rock,
    add_sphere, add_tapered_tuft, add_torus_arc, add_wooden_crate,
    export_glb, fbm3, link_mesh, make_planet_material,
    optical_material, quantize_normal_map, quantize_orm_map,
    render_dual_preview, ridged3, save_indexed_png, save_jpg,
    spherical_height_to_normal, surface_frame, textured_prop_mat,
)

rng = random.Random(61201)
WORLD_R = 90.0  # Runtime world radius in metres (v1.3 Showcase)
# Leave margin below the detached Harbor planks (-0.12 m) and stringers (-0.35 m).
PAD_RADIUS = 0.9960

# Outpost anchors calibrated for R=90 m (19..26 m from the Harbor pad).
SHED = (-0.220, -0.078)
RADIO = (-0.192, 0.088)
TOWERS = [(-0.272, 0.015, 0.096), (-0.236, 0.148, 0.088), (-0.132, 0.174, 0.092)]
SOCK = (-0.194, -0.158)

# Harbor wooden deck & pier footprint in unit-radius Blender XY (Z > 0.90):
# Circular pad: center (0, -0.45 m), radius 4.95 m -> (0, -0.005 R), r = 0.055 R
# Pier: x in [1.45, 3.85] m, y in [-9.64, -4.65] m -> x in [0.016, 0.043] R, y in [-0.107, -0.052] R
PAD_CY = -0.45 / WORLD_R
PAD_R_UNIT = 5.0 / WORLD_R
PIER_BOX = (1.45 / WORLD_R, 3.85 / WORLD_R, -9.64 / WORLD_R, -4.65 / WORLD_R)
HARBOR_PROP_MARGIN = 6.6 / WORLD_R  # > 6.5 m clear around BOTH pad edge and pier

# Walkable northern sandstone mesas & outcrops ringing the desert outside the Harbor:
# (x, y, yaw, size_R, height_scale) — sized 1.5 m .. 5.8 m tall at R=90 m.
WALKABLE_OUTCROPS = [
    # Scenic sunlit rim framing the approach off the pier (south-east / south-west)
    (0.155, -0.128, 0.42, 0.044, 0.92),
    (-0.082, -0.198, -0.35, 0.052, 1.05),
    (0.192, -0.018, 1.12, 0.048, 0.98),
    (0.138, 0.118, 0.78, 0.055, 1.10),
    (-0.042, 0.176, -0.62, 0.046, 0.94),
    # Mid-ring stratified mesas & wind-carved hoodoos (20..36 m from pole)
    (0.258, -0.195, -0.22, 0.068, 1.18),
    (0.058, -0.275, 0.85, 0.062, 1.08),
    (-0.175, -0.268, -0.95, 0.058, 1.02),
    (-0.312, -0.145, 0.31, 0.066, 1.12),
    (-0.335, 0.115, 1.44, 0.072, 1.15),
    (-0.175, 0.278, -0.48, 0.064, 1.06),
    (0.062, 0.292, 0.19, 0.074, 1.22),
    (0.268, 0.212, -0.81, 0.069, 1.14),
    (0.325, 0.065, 0.56, 0.058, 0.96),
    # Distant ridge landmarks framing the horizon from the pier
    (0.215, -0.345, 0.25, 0.078, 1.25),
    (-0.265, -0.325, -0.52, 0.074, 1.18),
]

# Desert trail cairns curving from off the pier toward the Outpost and eastern dune ridge
CAIRN_SITES = [
    (0.115, -0.155, 0.0115),
    (0.015, -0.192, 0.0102),
    (-0.075, -0.172, 0.0124),
    (-0.132, -0.122, 0.0108),
    (0.152, -0.072, 0.0118),
    (0.142, 0.042, 0.0105),
    (0.048, 0.148, 0.0122),
]

# Non-uniform latitude distribution: ultra-dense walkable polar cap (0..43 m) + smooth global sphere
SEGS = 176
POLAR_RINGS = 44
GLOBAL_RINGS = 56
RINGS = POLAR_RINGS + GLOBAL_RINGS
POLAR_EDGE = 0.48  # rad (~43.2 m from North Pole)
UV_SPLIT = 0.46    # 46% of texture height dedicated to the walkable Sahara amphitheater!


def ramp(a, b, x):
    t = np.clip((x - a) / (b - a), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def harbor_dist_xy(x, y):
    """Exact minimum XY distance (in R units) to either the circular pad or wooden pier."""
    d_pad = np.maximum(0.0, np.hypot(x, y - PAD_CY) - PAD_R_UNIT)
    x0, x1, y0, y1 = PIER_BOX
    dx = np.maximum(0.0, np.maximum(x0 - x, x - x1))
    dy = np.maximum(0.0, np.maximum(y0 - y, y - y1))
    d_pier = np.hypot(dx, dy)
    return np.minimum(d_pad, d_pier)


def is_clear_of_harbor_and_sites(x, y, z, extra_margin=0.0):
    """Ensure props never clip Harbor pad/pier, outpost footprints, or landing test site."""
    if z > 0.85:
        if harbor_dist_xy(x, y) < HARBOR_PROP_MARGIN + extra_margin:
            return False
        # Keep outpost building yards clear
        for px, py, rad in [(*SHED, 0.056), (*RADIO, 0.044), (*SOCK, 0.024),
                            *((tx, ty, 0.026) for tx, ty, _ in TOWERS)]:
            if hypot2(x - px, y - py) < rad + extra_margin:
                return False
        # Keep FullPlaythroughTest landing site (glTF (.36,1,.08) -> Blender (.34,-.075,.937)) open
        if hypot2(x - 0.34, y + 0.075) < 0.068 + extra_margin:
            return False
    return True


def hypot2(a, b):
    return sqrt(a * a + b * b)


def latitude_samples():
    """Return RINGS+1 polar angles theta in [0, pi] with dense spacing near the Harbor."""
    u_pol = np.linspace(0.0, 1.0, POLAR_RINGS + 1)
    # Slightly ease density even tighter right around the Harbor & Outpost
    theta_pol = POLAR_EDGE * (0.68 * u_pol + 0.32 * u_pol * u_pol)
    theta_glob = np.linspace(POLAR_EDGE, pi, GLOBAL_RINGS + 1)[1:]
    return np.concatenate([theta_pol, theta_glob])


def uv_row_for_theta(theta):
    """Piecewise map matching the exact mesh ring split at POLAR_EDGE -> UV_SPLIT."""
    return np.where(
        theta <= POLAR_EDGE,
        (theta / POLAR_EDGE) * UV_SPLIT,
        UV_SPLIT + ((theta - POLAR_EDGE) / (pi - POLAR_EDGE)) * (1.0 - UV_SPLIT),
    )


def theta_for_uv_row(row):
    """Inverse of uv_row_for_theta, used when baking textures."""
    return np.where(
        row <= UV_SPLIT,
        (row / UV_SPLIT) * POLAR_EDGE,
        POLAR_EDGE + ((row - UV_SPLIT) / (1.0 - UV_SPLIT)) * (pi - POLAR_EDGE),
    )


def relief(x, y, z):
    """Asymmetric barchan dunes and stratified desert scarps graded cleanly to the Harbor."""
    angle = np.arccos(np.clip(z, -1.0, 1.0))
    drift = fbm3(x, y, z, 3.6, 3, seed=113)
    wind = 0.72 * x - 0.61 * y - 0.33 * z
    cross = 0.59 * x + 0.74 * y + 0.19 * z
    arc = 8.5 * cross + 1.37 * np.sin(4.0 * wind) + 1.43 * drift
    phase = 26.0 * wind + 1.6 * np.sin(arc) + 2.2 * drift + 0.58 * np.cos(7.0 * z + arc)
    # Asymmetric crescent dune: short steep slip face + long climbing windward slope.
    t = (phase / tau) % 1.0
    dune = np.where(t < 0.205, (1.0 - t / 0.205) ** 2, (np.maximum(0.0, t - 0.205) / 0.795) ** 1.65)
    crest = dune * (0.78 + 0.22 * np.cos(arc - 1.0))
    # Subtle mid-scale walkable dune undulations visible at 1.43 m eye height.
    mid_wave = np.sin(68.0 * wind + 3.2 * drift + 1.4 * np.sin(14.0 * cross))
    mid_dune = (0.5 + 0.5 * mid_wave) ** 1.4

    shelf = fbm3(x, y, z, 3.2, 4, seed=191)
    rock = ramp(0.085, 0.30, shelf + 0.10 * np.sin(7.0 * z + 4.0 * x))
    bed = shelf + 0.084 * np.sin(7.0 * z + 4.0 * x) + 0.024 * drift
    scarp = 0.032 * ramp(0.128, 0.22, bed) + 0.020 * ramp(0.25, 0.31, bed)
    h = -0.020 + 0.011 * drift + 0.044 * crest * (1.0 - 0.92 * rock) + 0.0042 * mid_dune * (1.0 - rock) + scarp + 0.020 * shelf

    cap = ramp(0.68, 0.92, z)
    # Exact Harbor pad + pier clearing: strictly flat at PAD_RADIUS under pad/pier + buffer,
    # then smoothly emerging into sunlit walkable dunes from ~12.5 m outward.
    d_harbor = np.where(z > 0.75, harbor_dist_xy(x, y), 1.0)
    blend = ramp(0.032, 0.135 + 0.045 * drift + 0.018 * np.sin(11.0 * x + 4.0 * y), d_harbor)
    clearing = 1.0 - blend
    h = h * blend + (PAD_RADIUS - 1.0) * clearing

    # Gentle wind-drifted ridge upwind of the Outpost.
    lee = np.exp(-((x + 0.315 + 0.038 * np.sin(y * 16.0)) / 0.056) ** 2 - ((y - 0.02) / 0.28) ** 4)
    h += 0.028 * lee * cap * blend

    # Grade flat-ish sandy aprons under each Outpost structure.
    for px, py, width, depth in [
        (*SHED, 0.056, 0.014),
        (*RADIO, 0.042, 0.016),
        *((tx, ty, 0.024, 0.018) for tx, ty, _ in TOWERS),
    ]:
        d = np.hypot(x - px, y - py)
        hollow = ramp(width + 0.052, width * 0.75, d) * cap * ramp(0.035, 0.085, d_harbor)
        h = h * (1.0 - hollow) + (-depth + 0.002 * drift) * hollow
        clearing = np.maximum(clearing, hollow * 0.78)

    # Keep the entire Harbor pad + pier + 2 m rim strictly below PAD_RADIUS so zero triangles clip wood.
    harbor_lock = (z > 0.92) & ((d_harbor <= 0.026) | (angle <= 0.128))
    h = np.where(harbor_lock, np.minimum(h, PAD_RADIUS - 1.0), h)
    return h, crest, rock, clearing, drift, phase


def trails(lon, angle):
    """Curved twin service tracks starting outside the Harbor apron."""
    rut = np.zeros_like(lon)
    road, berm = rut.copy(), rut.copy()
    for start, end, bearing, turn, phase in [
        (0.095, 0.98, -2.02, 0.36, 0.2),
        (0.105, 0.88, -0.78, -0.44, 2.2),
        (0.118, 0.85, 0.88, 0.32, 0.7),
        (0.125, 0.96, 2.48, -0.46, 0.4),
        (0.460, 0.98, -2.02, 0.36, 0.2),
    ]:
        heading = bearing + turn * np.sin(5.2 * angle + phase) + 0.072 * np.sin(13.0 * angle + phase)
        slope = turn * 5.2 * np.cos(5.2 * angle + phase) + 0.936 * np.cos(13.0 * angle + phase)
        if start > 0.4:
            heading -= 1.18 * ramp(0.46, 0.98, angle)
        s = np.sin(angle)
        d = 2.0 * np.abs(np.sin(0.5 * (lon - heading))) * s / np.sqrt(1.0 + (s * slope) ** 2)
        fade = ramp(start - 0.032, start + 0.065, angle) * ramp(end, end - 0.35, angle)
        road = np.maximum(road, ramp(0.022, 0.008, d) * fade)
        rut = np.maximum(rut, np.exp(-((d - 0.0082) / 0.0021) ** 2) * fade)
        berm = np.maximum(berm, np.exp(-((d - 0.0124) / 0.0029) ** 2) * fade)
    return road, rut, berm


def evaluate_sand_fields(w: int, h_px: int):
    """Evaluate layered golden-ochre desert albedo, roughness, AO, and micro-relief height."""
    v_grid, u_grid = np.mgrid[0:h_px, 0:w].astype(np.float32)
    u = (u_grid + 0.5) / w
    row = (v_grid + 0.5) / h_px
    lon = (u - 0.5) * tau
    theta = theta_for_uv_row(row).astype(np.float32)
    lat = (pi * 0.5 - theta).astype(np.float32)
    sin_t = np.sin(theta)
    x, y, z = sin_t * np.cos(lon), sin_t * np.sin(lon), np.cos(theta)

    h, crest, rock, clearing, drift, phase = relief(x, y, z)
    angle = theta
    walk_boost = ramp(POLAR_EDGE + 0.14, 0.08, angle)

    dust = fbm3(x, y, z, 24.0, 4, seed=123)
    grit = fbm3(x, y, z, 118.0, 2, seed=149)
    fine_grain = fbm3(x, y, z, 390.0, 2, seed=503)
    rng_tex = np.random.default_rng(810 + w)
    quartz = rng_tex.normal(size=x.shape).astype(np.float32)
    grit_mix = grit + (0.28 + 0.38 * walk_boost) * fine_grain + 0.22 * quartz

    # Asymmetric wind-carved sand ripples (macro + crisp close-up ripple trains matching Harbor sand!)
    wind_coord = 0.72 * x - 0.61 * y - 0.33 * z
    cross_coord = 0.59 * x + 0.74 * y + 0.19 * z
    r_phase = 540.0 * wind_coord + 22.0 * drift + 3.8 * dust + 2.0 * np.sin(phase)
    ripple_main = np.sin(r_phase) + 0.34 * np.sin(2.0 * r_phase - 0.48)
    # Crisp walkable wind ripples (spacing ~0.42 m in the 43 m polar zone, 10+ normal texels/wave!)
    r_fine_phase = 1280.0 * (wind_coord + 0.10 * cross_coord) + 16.0 * dust + 4.5 * grit
    ripple_fine = (np.sin(r_fine_phase) + 0.32 * np.sin(2.0 * r_fine_phase - 0.45)) * walk_boost

    # Wind-scoured gravel & deflated desert pavement near outcrops and mesas
    outcrop_ring = np.zeros_like(h)
    outcrop_ao = np.zeros_like(h)
    for ox, oy, _, osize, _ in WALKABLE_OUTCROPS:
        d2 = (x - ox) ** 2 + (y - oy) ** 2
        cap_mask = ramp(0.60, 0.85, z)
        outcrop_ring = np.maximum(outcrop_ring, np.exp(-d2 / (osize * 1.45) ** 2) * cap_mask)
        outcrop_ao += np.exp(-d2 / (osize * 0.85) ** 2) * cap_mask
    gravel_noise = ridged3(x, y, z, 240.0, 2, seed=619)
    gravel_mask = np.clip(
        outcrop_ring * (0.62 + 0.55 * dust) + ramp(0.18, 0.52, rock) * 0.55 + ramp(-0.22, -0.58, drift) * 0.22,
        0.0, 1.0,
    ) * (1.0 - 0.75 * clearing)

    cliff = rock * (1.0 - clearing)
    sand = np.clip(1.0 - cliff - 0.65 * gravel_mask, 0.0, 1.0)
    ridge = ramp(0.46, 0.94, crest) * (1.0 - clearing)
    strata = np.sin(520.0 * h + 4.4 * dust + 1.2 * grit)
    fissure = np.exp(-np.square(12.0 * dust + 1.15 * grit)) * cliff

    # Multi-radius concavity from the actual sculpted relief
    cavity = np.zeros_like(h)
    scale_step = max(1, w // 2048)
    for step in (3 * scale_step, 10 * scale_step, 24 * scale_step):
        for axis in (0, 1):
            valley = np.roll(h, step, axis) + np.roll(h, -step, axis) - 2.0 * h
            cavity += np.maximum(0.0, valley) * (8.0 * scale_step / step)
    cavity *= ramp(0.0, 0.13, pi - angle) * ramp(0.04, 0.14, angle)

    road, rut, berm = trails(lon, angle)
    bend = np.abs(angle - 0.145 - 0.025 * np.cos(lon * 3.0 + 0.8) - 0.011 * np.sin(7.0 * lon))
    apron_track = ramp(0.67, -0.34, np.sin(lon)) * ramp(0.46, 0.13, angle)
    rut = np.maximum(rut, np.exp(-((bend - 0.008) / 0.0022) ** 2) * apron_track)
    road = np.maximum(road, ramp(0.024, 0.010, bend) * apron_track)
    rut *= (0.81 + 0.15 * np.sin(680.0 * angle) + 0.24 * grit) * (1.0 - 0.75 * cliff) * (1.0 - 0.56 * crest)

    # Baked contact AO under Outpost structures and sandstone mesas
    contact = np.minimum(1.0, outcrop_ao * 0.75)
    for px, py, radius in [(*SHED, 0.044), (*RADIO, 0.032), *((px, py, 0.016) for px, py, _ in TOWERS)]:
        contact += np.exp(-((x - px) ** 2 + (y - py) ** 2) / radius ** 2) * ramp(0.80, 0.92, z)
    contact = np.clip(contact, 0.0, 1.1)

    ao = np.clip(1.0 - 0.54 * cavity - 0.28 * fissure - 0.24 * rut - 0.48 * contact - 0.16 * gravel_mask * (1.0 - gravel_noise), 0.30, 1.0)

    # Rich sunlit golden-ochre desert palette (faithful to Sahara concept art)
    color = np.array([218.0, 155.0, 84.0], dtype=np.float32) + (
        25.0 * crest * (1.0 - clearing)
        + 13.0 * ridge
        + 14.0 * drift
        + 18.0 * dust
        + (5.2 * ripple_main + 4.4 * ripple_fine) * sand
    )[..., None] * np.array([1.0, 0.93, 0.82], dtype=np.float32)

    # Stratified weathered sandstone cliffs
    color += (np.array([-52.0, -54.0, -36.0], dtype=np.float32) + (strata * 15.0 + 22.0 * dust)[..., None]) * cliff[..., None]

    # Darker wind-scoured gravel troughs near outcrops
    gravel_col = np.array([154.0, 108.0, 68.0], dtype=np.float32) + (24.0 * (gravel_noise - 0.45) + 14.0 * grit)[..., None]
    color += (gravel_col - color) * (gravel_mask * 0.58)[..., None]

    # Micro-grain, fissures, service tracks, and cavity darkening
    color += (
        grit_mix * (11.0 + 15.0 * cliff + 10.0 * gravel_mask + 9.0 * clearing)
        - 38.0 * fissure
        + 11.0 * road
        - 42.0 * rut
        + 14.0 * berm
        - 3.0 * clearing
        - 28.0 * cavity
        - 24.0 * contact
    )[..., None]

    # Realistic micro-grain roughness with subtle sunlit quartz sparkle glints on dune crests
    sparkle = ramp(0.58, 1.35, quartz + 0.35 * fine_grain) * sand * (0.55 + 0.45 * crest)
    rough = np.clip(
        0.855
        + 0.036 * grit_mix
        + 0.048 * cliff
        + 0.035 * gravel_mask
        - 0.052 * road
        - 0.095 * sparkle
        - 0.025 * ridge,
        0.66, 0.97,
    )

    detail = (
        h * 92.0
        + (0.115 * ripple_main + 0.088 * ripple_fine) * sand
        + 0.130 * dust
        + (0.062 + 0.038 * clearing) * grit_mix
        + (0.17 * strata + 0.20 * grit) * cliff
        + 0.22 * (gravel_noise - 0.45) * gravel_mask
        - 0.18 * fissure
        - 0.17 * rut
        + 0.075 * berm
    )
    return color, rough, ao, detail, lat


def bake_sand():
    """Bake 2048x1024 desert Albedo JPG + 2048x1024 isotropic lossless Normal & 1024x512 ORM."""
    # Mobile XR golden spec: 2048x1024 Albedo + 2048x1024 Normal + 1024x512 ORM
    color_2k, _, ao_2k, detail_2k, lat_2k = evaluate_sand_fields(2048, 1024)
    normals_2k = spherical_height_to_normal(detail_2k, lat_2k, strength=0.74)
    nrm_idx, nrm_pal = quantize_normal_map(normals_2k, half_steps=6, spread=2.5)

    color_1k, rough_1k, ao_1k, _, _ = evaluate_sand_fields(1024, 512)
    orm_idx, orm_pal = quantize_orm_map(ao_1k, rough_1k, ao_levels=16, rough_levels=16, r_min=0.64, r_max=0.98)

    mat = make_planet_material(
        "Home • erg & sandstone",
        "PlanetHome",
        color_1k,
        orm_pal[orm_idx, 1] / 255.0,
        nrm_pal[nrm_idx],
        ao=orm_pal[orm_idx, 0] / 255.0,
        albedo_quality=89,
    )
    alb_path = CACHE / "PlanetHome_Albedo.jpg"
    save_jpg(alb_path, color_2k * (0.72 + 0.28 * ao_2k[..., None]), quality=89)
    bpy.data.images[alb_path.name].reload()

    nrm_path = CACHE / "PlanetHome_Normal.png"
    save_indexed_png(nrm_path, nrm_idx, nrm_pal)
    bpy.data.images[nrm_path.name].reload()

    orm_path = CACHE / "PlanetHome_ORM.png"
    save_indexed_png(orm_path, orm_idx, orm_pal)
    bpy.data.images[orm_path.name].reload()
    return mat


def build_surface():
    """Dense polar-concentrated UV sphere (176x100) matching the non-uniform UV atlas."""
    thetas = latitude_samples()
    lons = np.linspace(-pi, pi, SEGS + 1)
    theta_g, lon_g = np.meshgrid(thetas, lons, indexing="ij")
    sin_t = np.sin(theta_g)
    nx, ny, nz = sin_t * np.cos(lon_g), sin_t * np.sin(lon_g), np.cos(theta_g)
    radii = 1.0 + relief(nx, ny, nz)[0]

    mat = bake_sand()
    bm = bmesh.new()
    grid = []
    rows_uv = uv_row_for_theta(thetas)
    for j in range(RINGS + 1):
        w_uv = float(1.0 - rows_uv[j])
        row = []
        for i in range(SEGS + 1):
            u_uv = i / SEGS
            r = float(radii[j, i])
            vert = bm.verts.new(V((float(nx[j, i]) * r, float(ny[j, i]) * r, float(nz[j, i]) * r)))
            row.append((vert, u_uv, w_uv))
        grid.append(row)

    uv_layer = bm.loops.layers.uv.new("UVMap")
    for j in range(RINGS):
        for i in range(SEGS):
            v00, u00, w00 = grid[j][i]
            v10, u10, w10 = grid[j][i + 1]
            v11, u11, w11 = grid[j + 1][i + 1]
            v01, u01, w01 = grid[j + 1][i]
            if j == 0:
                f = bm.faces.new((v00, v01, v11))
                for loop, uv in zip(f.loops, [(u00, w00), (u01, w01), (u11, w11)]):
                    loop[uv_layer].uv = uv
            elif j == RINGS - 1:
                f = bm.faces.new((v00, v01, v10))
                for loop, uv in zip(f.loops, [(u00, w00), (u01, w01), (u10, w10)]):
                    loop[uv_layer].uv = uv
            else:
                f1 = bm.faces.new((v00, v01, v11))
                for loop, uv in zip(f1.loops, [(u00, w00), (u01, w01), (u11, w11)]):
                    loop[uv_layer].uv = uv
                f2 = bm.faces.new((v00, v11, v10))
                for loop, uv in zip(f2.loops, [(u00, w00), (u11, w11), (u10, w10)]):
                    loop[uv_layer].uv = uv

    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    bmesh.ops.remove_doubles(bm, verts=list(bm.verts), dist=0.000001)
    mesh = bpy.data.meshes.new("SaharaBody")
    bm.to_mesh(mesh)
    tree = BVHTree.FromBMesh(bm)
    bm.free()
    mesh.materials.append(mat)
    for poly in mesh.polygons:
        poly.use_smooth = True
    mesh.validate()
    mesh.update()
    ob = bpy.data.objects.new("SaharaBody", mesh)
    bpy.context.collection.objects.link(ob)
    return tree


def anchor(x, y, yaw=0.0):
    n = V((x, y, sqrt(max(1e-6, 1.0 - x * x - y * y)))).normalized()
    p = ground.ray_cast(n * 1.5, -n)[0]
    rot = surface_frame(n, Y) @ Matrix.Rotation(yaw, 3, "Z")
    return lambda lx=0.0, ly=0.0, lz=0.0: p + rot @ V((lx, ly, lz)), rot


def beam(a, b, r, bm=None):
    add_cyl(steel if bm is None else bm, a, b, r, segs=4, cap=False)


def workshop():
    pt, rot = anchor(*SHED, 0.67)
    add_bevel_box(stone, pt(lz=-0.009), (0.211, 0.143, 0.036), rot)
    for side in (-1, 1):
        add_box(tin, pt(side * 0.074, 0, 0.042), (0.004, 0.108, 0.078), rot)
        for y in (-0.055, 0, 0.055):
            add_box(steel, pt(side * 0.072, y, 0.044), (0.006, 0.006, 0.082), rot)
        tilt = rot @ Matrix.Rotation(side * 0.33, 3, "Y")
        for i in range(5):
            y = (i - 2) * 0.026
            dx = rng.uniform(-0.003, 0.003)
            add_bevel_box(tin, pt(side * (0.042 + dx), y, 0.094 - 0.34 * dx),
                          (0.091, 0.0265, 0.0038), tilt, bevel=0.23)
            beam(pt(side * 0.001, y - 0.013, 0.111), pt(side * 0.084, y - 0.013, 0.082), 0.00135)
        for y in (-0.056, 0.05):
            beam(pt(0, y, 0.108), pt(side * 0.078, y, 0.08), 0.0034)
            beam(pt(0, y, 0.081), pt(side * 0.039, y, 0.095), 0.0024)
            beam(pt(side * 0.072, y, 0.054), pt(side * 0.046, y, 0.082), 0.0023)
        add_box(tin, pt(side * 0.065, -0.058, 0.043), (0.024, 0.004, 0.069), rot)
        for x in (0.053, 0.077):
            add_box(steel, pt(side * x, -0.061, 0.044), (0.0028, 0.003, 0.071), rot)
        for z in (0.014, 0.073):
            add_box(oxide, pt(side * 0.065, -0.061, z), (0.025, 0.0024, 0.003), rot)
        dx = side * 0.046
        add_cyl(steel, pt(dx, -0.041, 0.095), pt(dx, -0.041, 0.067), 0.0013, segs=5)
        add_cyl(steel, pt(dx, -0.041, 0.067), pt(dx, -0.041, 0.063), 0.003, 0.008, segs=9)
        add_sphere(lamp, pt(dx, -0.041, 0.062), 0.0046, subdiv=1)
        for i in range(12):
            y = -0.061 + 0.011 * i
            beam(pt(side * 0.002, y, 0.111), pt(side * 0.083, y, 0.083), 0.00085, ivory)
    add_box(tin, pt(0, 0.055, 0.044), (0.15, 0.004, 0.078), rot)
    add_box(steel, pt(0, 0, 0.109), (0.009, 0.134, 0.006), rot)
    add_box(steel, pt(0, -0.059, 0.081), (0.17, 0.006, 0.006), rot)
    add_box(wood, pt(0.014, 0.034, 0.032), (0.09, 0.031, 0.004), rot)
    for x in (-0.025, 0.052):
        add_box(wood, pt(x, 0.034, 0.020), (0.008, 0.028, 0.023), rot)
    for i in range(4):
        add_box(steel, pt(0.009 * i, 0.033, 0.036), (0.004, 0.014, 0.004), rot)
    for z in (0.042, 0.056):
        add_box(wood, pt(0.015, 0.045, z), (0.085, 0.020, 0.003), rot)
    add_box(lamp, pt(0.015, 0.041, 0.054), (0.041, 0.002, 0.0018), rot)
    for x in (-0.024, -0.012, 0.031, 0.045):
        add_box(steel, pt(x, 0.038, 0.048), (0.004, 0.003, 0.011), rot)
    for x, y, size, z in [(-0.089, -0.046, 0.029, 0.009), (-0.094, -0.014, 0.024, 0.009),
                          (-0.088, -0.043, 0.021, 0.038), (-0.042, 0.033, 0.018, 0.009)]:
        add_wooden_crate(wood, steel, pt(x, y, z), rot, size, rng)
    for x, y in [(0.089, -0.044), (0.090, -0.014), (-0.092, 0.026), (0.042, 0.008)]:
        foot = pt(x, y, 0.009)
        add_cyl(oxide, foot, foot + rot @ Z * 0.036, 0.012, segs=12)
        for z in (0.01, 0.027, 0.036):
            add_lathe(steel, foot, rot @ Z, [(0.0113, z - 0.002), (0.0128, z - 0.0018),
                                             (0.0128, z), (0.0113, z + 0.0002)], segs=10)


def reflector(center, aim, radius, large=False):
    axis = aim.normalized()
    frame = surface_frame(axis)
    count = 28 if large else 10
    rings = [0, 0.22, 0.44, 0.64, 0.82, 1] if large else [0, 0.55, 1]
    profile = [(u * radius, 0.336 * radius * u * u) for u in rings]
    add_lathe(ivory, center, axis, profile, segs=count)
    if large:
        add_torus_arc(steel, center + axis * (0.336 * radius), axis, radius, 0.0014, segs=count, sides=5)
    focus = center + axis * (0.747 * radius)
    add_cyl(steel, focus - axis * (0.08 * radius), focus + axis * (0.07 * radius),
            0.066 * radius, 0.048 * radius, segs=8)
    for k in range(6 if large else 3):
        a = k * tau / (6 if large else 3)
        radial = frame @ V((cos(a), sin(a), 0))
        if large:
            elbow = center + (radial * 0.6 + axis * 0.105) * radius
            rim = center + (radial + axis * 0.328) * radius
            beam(center - axis * 0.002, elbow, 0.00125)
            beam(elbow, rim, 0.00125)
        if not large or k % 2 == 0:
            beam(center + (radial * 0.83 + axis * 0.23) * radius, focus, 0.016 * radius)


def radio_house():
    pt, rot = anchor(*RADIO, 0.18)
    add_box(stone, pt(lz=-0.010), (0.149, 0.114, 0.035), rot)
    add_bevel_box(tin, pt(lz=0.048), (0.139, 0.099, 0.09), rot)
    for z in (0.046, 0.095):
        add_box(steel, pt(lz=z), (0.149, 0.106, 0.004), rot)
    for x in (-0.054, -0.006, 0.047):
        add_box(steel, pt(x, -0.05, 0.07), (0.025, 0.005, 0.019), rot)
        add_box(wood, pt(x, -0.053, 0.059), (0.029, 0.005, 0.003), rot)
    add_box(wood, pt(-0.027, -0.052, 0.024), (0.023, 0.005, 0.040), rot)
    add_box(lamp, pt(-0.027, -0.055, 0.034), (0.013, 0.003, 0.007), rot)
    add_box(tin, pt(0, -0.066, 0.047), (0.11, 0.035, 0.004), rot @ Matrix.Rotation(0.24, 3, "X"))
    for x in (-0.050, 0.050):
        beam(pt(x, -0.08, -0.009), pt(x, -0.08, 0.043), 0.0021)
    base = pt(0.026, 0, 0.096)
    add_lathe(steel, base, rot @ Z, [(0, 0), (0.026, 0), (0.026, 0.007), (0.017, 0.009),
                                     (0.009, 0.035), (0.014, 0.036), (0.014, 0.047), (0, 0.051)], 14)
    for i in range(8):
        a = i * tau / 8
        add_sphere(ivory, base + rot @ V((0.022 * cos(a), 0.022 * sin(a), 0.007)), 0.0018, subdiv=1)
    reflector(base + rot @ Z * 0.049, rot @ V((0.76, -0.45, 0.59)), 0.066, True)
    tilt = rot @ Matrix.Rotation(0.63, 3, "X")
    for x in (-0.064, -0.033):
        pc = pt(x, -0.005, 0.121)
        beam(pt(x, -0.005, 0.096), pc, 0.003)
        add_box(steel, pc, (0.029, 0.052, 0.003), tilt)
        for t in (-0.025, 0, 0.025):
            add_box(ivory, pc + tilt @ V((0, t, 0.002)), (0.029, 0.0012, 0.001), tilt)
        for t in (-0.014, 0, 0.014):
            add_box(ivory, pc + tilt @ V((t, 0, 0.002)), (0.0009, 0.052, 0.001), tilt)


def mast(x, y):
    pt, rot = anchor(x, y, 0.28)
    h = 0.164

    def corner(i, k):
        a = i * tau / 3
        width = 0.019 - 0.012 * k
        return pt(width * cos(a), width * sin(a), h * k)

    for i in range(3):
        add_cyl(steel, corner(i, 0) - rot @ Z * 0.012, corner(i, 1), 0.0025, 0.00155, segs=5)
        for level in range(5):
            t, u = level / 5, (level + 1) / 5
            beam(corner(i, u), corner(i + 1, u), 0.0011)
            beam(corner(i, t), corner(i + 1, u), 0.00125)
            beam(corner(i + 1, t), corner(i, u), 0.00105)
    add_cyl(steel, pt(lz=h - 0.006), pt(lz=h + 0.048), 0.0034, 0.0008, segs=6)
    add_cyl(steel, pt(lz=h - 0.003), pt(lz=h + 0.001), 0.009, segs=7)
    add_sphere(lamp, pt(lz=h + 0.048), 0.003, subdiv=1)
    for side in (-1, 1):
        hub = pt(side * 0.017, 0, h - 0.016 + 0.01 * side)
        beam(corner(0 if side > 0 else 1, 0.89), hub, 0.0018)
        reflector(hub, rot @ V((0.8 * side, -0.75, 0.22)), 0.0125)


def windsock():
    pt, rot = anchor(*SOCK)
    add_cyl(steel, pt(lz=-0.012), pt(lz=0.111), 0.0026, 0.00135, segs=7)
    for s in (-1, 1):
        beam(pt(lz=0.101), pt(-0.017, 0, 0.100 + s * 0.012), 0.00072)
    add_torus_arc(steel, pt(-0.017, 0, 0.10), rot @ X, 0.012, 0.0011, segs=12, sides=4)

    def edge(t, a):
        rad = 0.012 * (1 - 0.58 * t) * (1 + 0.07 * sin(3 * a + 7 * t))
        return pt(-0.017 - 0.079 * t, 0.007 * sin(5 * t) + rad * cos(a), 0.10 - 0.028 * t * t + rad * sin(a))

    for i in range(6):
        bm = oxide if i % 2 == 0 else ivory
        rows = [[bm.verts.new(edge(t, j * tau / 12)) for j in range(12)] for t in (i / 6, (i + 1) / 6)]
        for j in range(12):
            bm.faces.new((rows[0][j - 1], rows[0][j], rows[1][j], rows[1][j - 1]))


def fence():
    """Weathered cedar post-and-wire desert windbreak along the Outpost ridge."""
    for a, b, count in [(1.55, 2.15, 8), (3.85, 4.45, 9)]:
        previous = None
        for t in np.linspace(a, b, count):
            r = 0.205 + 0.015 * sin(6 * t + 0.6)
            px, py = r * cos(t), r * sin(t)
            if not is_clear_of_harbor_and_sites(px, py, 0.97, extra_margin=0.005):
                previous = None
                continue
            post, fr = anchor(px, py)
            add_box(wood, post(lz=0.0045), (0.0014, 0.0014, 0.017), fr)
            if previous:
                for z in (0.005, 0.011):
                    beam(previous(lz=z), post(lz=z), 0.00035)
            previous = post
            if rng.random() < 0.65:
                place_scrub(V((px, py, sqrt(1.0 - px * px - py * py))).normalized(), rng.uniform(0.0022, 0.0040))


def add_stratified_mesa(bm, n: V, yaw: float, radius: float, h_scale: float = 1.0, sides: int = 14, orbital: bool = False):
    """Sculpt a wind-carved stratified sandstone mesa rooted deep below the lowest perimeter slope."""
    f = surface_frame(n) @ Matrix.Rotation(yaw, 3, "Z")
    center_hit = ground.ray_cast(n * 1.5, -n)[0]
    # Sample 8 perimeter points around the footprint so steep dune slopes NEVER leave a gap underneath!
    min_r = center_hit.length
    for k in range(8):
        a = k * tau / 8.0
        probe = (n + f @ V((cos(a) * radius * 1.35, sin(a) * radius * 0.95, 0.0))).normalized()
        hit = ground.ray_cast(probe * 1.5, -probe)[0]
        if hit is not None:
            min_r = min(min_r, hit.length)
    base = n * center_hit.length
    # Deep buried skirt extending safely below the lowest downhill perimeter point
    buried_z = (min_r - center_hit.length) / max(1e-5, radius) - 0.55
    offsets = [rng.uniform(0.78, 1.20) for _ in range(sides)]
    aspect = rng.uniform(0.62, 0.84)
    if orbital:
        # Broad flat-topped Saharan tabular plateau for orbital silhouettes (zero shark-fin skew)
        tiers = [
            (min(-0.60, buried_z), 1.30),
            (-0.08, 1.16),
            (0.06, 0.98),
            (0.12, 1.03),
            (0.20, 0.84),
            (0.26, 0.86),
            (0.32, 0.68),
            (0.36, 0.54),
        ]
    else:
        tiers = [
            (min(-0.65, buried_z), 1.32),
            (-0.10, 1.15),
            (0.06, 0.96),
            (0.13, 1.02),
            (0.23, 0.84),
            (0.29, 0.89),
            (0.40, 0.75),
            (0.46, 0.78),
            (0.54, 0.60),
            (0.59, 0.42),
        ]
    last = None
    for level, width in tiers:
        row = []
        for j, off in enumerate(offsets):
            u = j * tau / sides
            flute = 1.0 + 0.07 * sin(3 * u + yaw) + 0.04 * cos(5 * u - 1.3 * yaw)
            r = width * off * flute * rng.uniform(0.96, 1.03)
            tilt_z = (0.032 * sin(2 * u + yaw) + 0.048 * cos(u)) * (0.25 + max(0.0, level))
            z_coord = level * h_scale if level > 0 else level
            v = V((1.14 * r * cos(u), aspect * r * sin(u), z_coord + tilt_z * h_scale))
            row.append(bm.verts.new(base + f @ v * radius))
        if last:
            for j in range(sides):
                bm.faces.new((last[j - 1], last[j], row[j], row[j - 1]))
        last = row
    top_z = (0.37 if orbital else 0.61) * h_scale
    top_c = bm.verts.new(base + f @ V((0.0, 0.0, top_z * radius)))
    for j in range(sides):
        bm.faces.new((last[j - 1], last[j], top_c))


def add_sandstone_slab(bm, n: V, yaw: float, w: float, d: float, h: float, tilt: float):
    """Half-buried flat weathered desert sandstone slab emerging from the sand."""
    base = ground.ray_cast(n * 1.5, -n)[0]
    f = surface_frame(n) @ Matrix.Rotation(yaw, 3, "Z") @ Matrix.Rotation(tilt, 3, "Y")
    sides = 7
    radii = [rng.uniform(0.76, 1.18) for _ in range(sides)]
    last = None
    for z_fac, r_fac in [(-0.55, 1.08), (0.05, 1.02), (0.38, 0.94), (0.50, 0.78)]:
        row = []
        for j, rr in enumerate(radii):
            a = j * tau / sides
            row.append(bm.verts.new(base + f @ V((w * 0.5 * rr * r_fac * cos(a),
                                                  d * 0.5 * rr * r_fac * sin(a),
                                                  h * z_fac + rng.uniform(-0.04, 0.04) * h))))
        if last:
            for j in range(sides):
                bm.faces.new((last[j - 1], last[j], row[j], row[j - 1]))
        last = row
    bm.faces.new(last)


def place_scrub(n: V, height: float):
    """Add a wind-bent dry desert grass / scrub tuft seated firmly into the ground."""
    p = ground.ray_cast(n * 1.5, -n)[0]
    wind_dir = V((0.72, -0.61, -0.33))
    blades = rng.randint(5, 7)
    width = height * rng.uniform(0.14, 0.20)
    bend = height * rng.uniform(0.28, 0.55)
    add_tapered_tuft(scrub, p - n * (height * 0.14), n, wind_dir, height, width, bend, blades=blades, segs=3)


def outcrops_and_surface_props():
    """Ring the walkable Sahara with stratified mesas, boulders, pebble clusters, trail cairns & scrub."""
    # 1. Near-Harbor walkable layered sandstone outcrops & desert mesas (1.5 m .. 5.8 m tall)
    for ox, oy, yaw, size, h_scale in WALKABLE_OUTCROPS:
        oz = sqrt(max(0.05, 1.0 - ox * ox - oy * oy))
        n = V((ox, oy, oz)).normalized()
        axes = surface_frame(n) @ Matrix.Rotation(yaw, 3, "Z")
        for idx, (dx, dy, sc, hs) in enumerate([
            (0.0, 0.0, 1.0, h_scale),
            (0.88, 0.34, 0.56, h_scale * 0.82),
            (-0.82, -0.22, 0.40, h_scale * 0.72),
        ]):
            direction = (n + axes @ V((dx * size, dy * size, 0.0))).normalized()
            if not is_clear_of_harbor_and_sites(direction.x, direction.y, direction.z, extra_margin=size * sc * 2.0):
                continue
            add_stratified_mesa(stone, direction, yaw + 0.31 * idx, size * sc, hs, sides=14 if idx == 0 else 10)
            # Talus boulders & dry desert scrub nestled right around each mesa skirt
            for b_i in range(6 if idx == 0 else 3):
                ba = rng.uniform(0.0, tau)
                bd = size * sc * rng.uniform(1.05, 1.75)
                bn = (direction + axes @ V((cos(ba) * bd, sin(ba) * bd, 0.0))).normalized()
                if not is_clear_of_harbor_and_sites(bn.x, bn.y, bn.z, extra_margin=0.018):
                    continue
                bp = ground.ray_cast(bn * 1.5, -bn)[0]
                br = rng.uniform(0.0022, 0.0115)  # 0.20 m .. 1.04 m weathered boulders
                add_rock(stone, bp - bn * (0.28 * br), br * 1.15, br * 0.85, br * 0.62, rng, 2 if br > 0.006 else 1, surface_frame(bn))
                if b_i < 2 and rng.random() < 0.72:
                    sn = (bn + axes @ V((cos(ba + 0.4) * br * 1.3, sin(ba + 0.4) * br * 1.3, 0.0))).normalized()
                    place_scrub(sn, rng.uniform(0.0024, 0.0048))

    # 2. Large orbital desert sandstone escarpments across mid & southern hemispheres
    for cx, cy, cz, yaw, size in [
        (-0.55, 0.19, 0.81, 0.45, 0.105),
        (0.56, -0.46, 0.69, -0.65, 0.090),
        (-0.16, -0.85, 0.50, 0.33, 0.108),
        (0.87, 0.37, 0.31, 0.21, 0.075),
        (-0.91, -0.40, -0.14, -0.28, 0.118),
        (0.26, 0.92, -0.28, 0.56, 0.096),
        (-0.32, 0.49, -0.82, -0.61, 0.130),
        (0.72, -0.41, -0.56, -0.39, 0.088),
    ]:
        n = V((cx, cy, cz)).normalized()
        axes = surface_frame(n) @ Matrix.Rotation(yaw, 3, "Z")
        for i, (dx, dy, scale) in enumerate([(0.0, 0.0, 1.0), (0.95, 0.30, 0.58), (-0.90, -0.10, 0.39)]):
            direction = (n + axes @ V((dx * size, dy * size, 0.0))).normalized()
            add_stratified_mesa(stone, direction, yaw + 0.2 * i, size * scale, 0.82, sides=11, orbital=True)

    # 3. Stacked desert trail cairns (0.65 m .. 1.15 m tall) with smooth subdiv=2 nested flat cobbles
    for cx, cy, total_h in CAIRN_SITES:
        cz = sqrt(max(0.1, 1.0 - cx * cx - cy * cy))
        n = V((cx, cy, cz)).normalized()
        if not is_clear_of_harbor_and_sites(n.x, n.y, n.z, extra_margin=0.012):
            continue
        base = ground.ray_cast(n * 1.5, -n)[0]
        fr = surface_frame(n)
        z_acc = -0.0022
        tiers = [
            (0.0074, 0.0062, 0.0030),
            (0.0058, 0.0050, 0.0025),
            (0.0044, 0.0038, 0.0021),
            (0.0031, 0.0027, 0.0018),
            (0.0019, 0.0017, 0.0014),
        ]
        sc = total_h / 0.0102
        for rx, ry, rz in tiers:
            yaw = rng.uniform(0.0, tau)
            tilt = Matrix.Rotation(rng.uniform(-0.04, 0.04), 3, "X") @ Matrix.Rotation(yaw, 3, "Z")
            pos = base + fr @ V((rng.uniform(-0.0003, 0.0003) * sc, rng.uniform(-0.0003, 0.0003) * sc, z_acc + rz * sc * 0.42))
            add_rock(stone, pos, rx * sc, ry * sc, rz * sc, rng, 2, fr @ tilt)
            z_acc += rz * sc * 1.18
        # Companion half-buried slab & dry tuft beside each cairn
        sa = rng.uniform(0.0, tau)
        sn = (n + fr @ V((cos(sa) * 0.014, sin(sa) * 0.014, 0.0))).normalized()
        if is_clear_of_harbor_and_sites(sn.x, sn.y, sn.z, extra_margin=0.008):
            add_sandstone_slab(stone, sn, sa + 0.5, 0.016, 0.010, 0.0045, rng.uniform(-0.22, 0.22))
            place_scrub(sn, rng.uniform(0.0022, 0.0038))

    # 4. Half-buried weathered sandstone slabs scattered along dune ridges & trail margins
    for _ in range(28):
        a = rng.uniform(0.0, tau)
        theta = rng.uniform(0.145, 0.48)
        n = V((cos(a) * sin(theta), sin(a) * sin(theta), cos(theta))).normalized()
        if not is_clear_of_harbor_and_sites(n.x, n.y, n.z, extra_margin=0.024):
            continue
        add_sandstone_slab(
            stone, n, rng.uniform(0.0, tau),
            rng.uniform(0.009, 0.024), rng.uniform(0.006, 0.015),
            rng.uniform(0.003, 0.0075), rng.uniform(-0.26, 0.26),
        )

    # 5. Scattered weathered desert boulders & pebble clusters (0.15 m .. 1.2 m)
    for i in range(260):
        a = rng.uniform(0.0, tau)
        theta = rng.uniform(0.135, 0.44) if i < 190 else rng.uniform(0.42, 0.95)
        n = V((cos(a) * sin(theta), sin(a) * sin(theta), cos(theta))).normalized()
        if not is_clear_of_harbor_and_sites(n.x, n.y, n.z, extra_margin=0.018):
            continue
        p = ground.ray_cast(n * 1.5, -n)[0]
        fr = surface_frame(n)
        if i < 190:
            r = rng.uniform(0.0018, 0.0115)  # 0.16 m .. 1.04 m walkable scale
        else:
            r = rng.uniform(0.004, 0.018)
        add_rock(stone, p - n * (0.34 * r), r * 1.12, r * 0.84, r * 0.58, rng, 2 if i < 120 and r > 0.004 else 1, fr)
        # Add 2-3 companion pebbles around larger near-field boulders
        if i < 110 and r > 0.0042:
            for _ in range(rng.randint(2, 3)):
                pa = rng.uniform(0.0, tau)
                pd = r * rng.uniform(1.1, 2.2)
                pn = (n + fr @ V((cos(pa) * pd, sin(pa) * pd, 0.0))).normalized()
                if not is_clear_of_harbor_and_sites(pn.x, pn.y, pn.z, extra_margin=0.004):
                    continue
                pp = ground.ray_cast(pn * 1.5, -pn)[0]
                pr = rng.uniform(0.0014, 0.0036)  # 0.13 m .. 0.32 m pebbles
                add_rock(stone, pp - pn * (0.28 * pr), pr * 1.1, pr * 0.82, pr * 0.55, rng, 1, surface_frame(pn))
            if rng.random() < 0.30:
                place_scrub(n, rng.uniform(0.0020, 0.0042))


def fit_outpost(batches, builder, at, height, *args):
    old = {v for bm in batches for v in bm.verts}
    builder(*args)
    verts = [v for bm in batches for v in bm.verts if v not in old]
    base = anchor(*at)[0]()
    up = base.normalized()
    factor = height / max((v.co - base).dot(up) for v in verts)
    for v in verts:
        v.co = base + (v.co - base) * factor
    measured = max((v.co - base).dot(up) for v in verts)
    print(f"[OUTPOST] {builder.__name__} height={measured:.6f}R ({measured * WORLD_R:.2f} m)")
    assert abs(measured - height) < 0.00001
    return factor


def build():
    global ground, stone, tin, steel, ivory, oxide, wood, lamp, scrub
    bpy.ops.wm.read_factory_settings(use_empty=True)
    rng.seed(61201)
    ground = build_surface()
    batches = [bmesh.new() for _ in range(8)]
    stone, tin, steel, ivory, oxide, wood, lamp, scrub = batches

    # Calibrated human-scale desert outpost at R=90 m
    fit_outpost(batches, workshop, SHED, 0.052)
    fit_outpost(batches, radio_house, RADIO, 0.072)
    for x, y, height in TOWERS:
        scale = fit_outpost(batches, mast, (x, y), height, x, y)
        pt, _ = anchor(x, y, 0.28)
        for i in range(3):
            a = i * tau / 3
            gx, gy = x + 0.032 * cos(a + 0.28), y + 0.032 * sin(a + 0.28)
            guy, _ = anchor(gx, gy)
            r = (0.019 - 0.012 * 0.77) * scale
            beam(pt(r * cos(a), r * sin(a), 0.164 * 0.77 * scale), guy(lz=-0.002), 0.00024)
    fit_outpost(batches, windsock, SOCK, 0.044)
    fence()
    outcrops_and_surface_props()

    for bm, name, c0, c1, grain, rough, metal, scale, size in [
        (stone, "HomeBeds", (0.80, 0.56, 0.34), (0.42, 0.22, 0.13), "slate", 0.90, 0.0, 14, 512),
        (tin, "HomeZinc", (0.63, 0.63, 0.58), (0.41, 0.22, 0.14), "corrugated", 0.48, 0.57, 14, 256),
        (steel, "HomeSteel", (0.115, 0.15, 0.19), (0.28, 0.18, 0.115), "metal", 0.58, 0.57, 11, 160),
        (ivory, "HomeEnamel", (0.85, 0.82, 0.74), (0.61, 0.50, 0.39), "painted_metal", 0.51, 0.65, 9, 192),
        (oxide, "HomeVermilion", (0.86, 0.24, 0.09), (0.53, 0.13, 0.04), "fabric", 0.79, 0.0, 16, 96),
        (wood, "HomeCedar", (0.62, 0.42, 0.25), (0.30, 0.15, 0.08), "wood", 0.84, 0.0, 12, 128),
        (scrub, "HomeScrub", (0.56, 0.48, 0.27), (0.35, 0.29, 0.16), "fabric", 0.88, 0.0, 48, 96),
    ]:
        mat = textured_prop_mat(name, name, c0, c1, rough, metal, grain, size, seed=size + 31)
        if bm in (ivory, oxide):
            mat.use_backface_culling = False
        if bm == stone:
            bm.normal_update()
            for edge in bm.edges:
                if edge.is_manifold and edge.calc_face_angle() > 0.85:
                    edge.smooth = False
        link_mesh(name, bm, mat, smooth=bm in (ivory, oxide, stone, scrub),
                  box_uv_scale=scale if bm == stone else scale * 1.6)
    link_mesh("HomeLamps", lamp, optical_material("HomeAmber", (1.0, 0.62, 0.18),
                                                  emit=(1.0, 0.53, 0.11), emit_strength=6.2))

    # Strict Harbor pad + pier clearance audit on BOTH terrain and every 3D prop vertex!
    min_prop_harbor_dist = 10.0
    for ob in bpy.context.scene.objects:
        if ob.name == "SaharaBody":
            cap = [
                v.co.length for v in ob.data.vertices
                if v.co.z > 0.92 and harbor_dist_xy(v.co.x, v.co.y) < 0.025
            ]
            print(f"[HARBOR] terrain cap max radius={max(cap):.7f}R (under pad/pier)")
            assert max(cap) <= 0.9965, max(cap)
            continue
        verts_north = [v.co for v in ob.data.vertices if v.co.z > 0.85]
        if verts_north:
            xs = np.array([v.x for v in verts_north])
            ys = np.array([v.y for v in verts_north])
            d = float(harbor_dist_xy(xs, ys).min())
            min_prop_harbor_dist = min(min_prop_harbor_dist, d)
            assert d >= 6.4 / WORLD_R, f"{ob.name} clips Harbor clearance: {d * WORLD_R:.2f} m"
    print(f"[HARBOR] pad radius={PAD_RADIUS}, nearest prop to pad/pier={min_prop_harbor_dist:.5f}R ({min_prop_harbor_dist * WORLD_R:.2f} m)")
    export_glb("PlanetHome")


def preview():
    render_dual_preview(
        "PlanetHome",
        sphere_cam=((0.54, -2.54, 3.42), (0.0, 0.0, 0.014), 39),
        # Ground-level 1.43 m eye-height view (~0.016 R above surface) looking across desert props toward Outpost
        surface_cam=((0.065, -0.155, 1.003), (-0.18, -0.05, 0.985), 32),
        sun_key=((-5.6, -1.95, 3.25), (0.0, 0.0, 0.12), 1150, (1.0, 0.83, 0.63), 0.67),
        sky_rim=((3.8, 3.4, 2.6), (0.0, 0.0, 0.12), 260, (0.53, 0.69, 1.0), 3.4),
        world_color=(0.002, 0.003, 0.006),
        samples=24,
        extra_lights=[
            ((2.0, -4.5, 0.1), (0.0, 0.0, 0.2), 106, (1.0, 0.85, 0.69), 4.5),
            ((-0.16, -0.19, 0.99), (-0.22, -0.08, 0.97), 0.16, (1.0, 0.69, 0.42), 0.12),
        ],
    )


if "--review" not in sys.argv:
    build()
if "--build-only" not in sys.argv:
    preview()
