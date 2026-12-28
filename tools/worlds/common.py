"""Shared spherical PBR textures, miniature mesh kit, GLB export and Cycles lookdev."""
import json
import math
import os
import random
import struct
import zlib
from math import acos, atan2, cos, pi, sin, sqrt, tau
from pathlib import Path

import bmesh
import bpy
import numpy as np
from mathutils import Euler, Matrix, Vector

V = Vector
X = V((1.0, 0.0, 0.0))
Y = V((0.0, 1.0, 0.0))
Z = V((0.0, 0.0, 1.0))

ROOT = Path(__file__).resolve().parents[2]
WORLDS_ASSETS = ROOT / "app/src/main/assets/worlds"
LOOKDEV = ROOT / "app/build/lookdev/worlds"
CACHE = ROOT / "app/build/lookdev/worlds_cache"
if os.getenv("B612_WORLD_LOOKDEV_ONLY") == "1":
    staging = ROOT / "app/build/lookdev/staging"
    WORLDS_ASSETS, LOOKDEV, CACHE = staging / "assets", staging / "views", staging / "cache"


def ensure_dirs():
    WORLDS_ASSETS.mkdir(parents=True, exist_ok=True)
    LOOKDEV.mkdir(parents=True, exist_ok=True)
    CACHE.mkdir(parents=True, exist_ok=True)


def save_png(path: Path, data: np.ndarray):
    """Write an RGB or RGBA uint8/float image to PNG with zero external dependencies."""
    arr = np.clip(data, 0, 255).astype(np.uint8)
    h, w, c = arr.shape
    if c not in (3, 4):
        raise ValueError("PNG requires RGB or RGBA data")
    color_type = 6 if c == 4 else 2
    # PNG Up filter. Unsigned byte differences compress smooth maps losslessly.
    arr[1:] = arr[1:] - arr[:-1]
    raw = b"".join(b"\x02" + row.tobytes() for row in arr)

    def chunk(tag: bytes, payload: bytes) -> bytes:
        return (
            struct.pack(">I", len(payload))
            + tag
            + payload
            + struct.pack(">I", zlib.crc32(tag + payload) & 0xFFFFFFFF)
        )

    header = struct.pack(">IIBBBBB", w, h, 8, color_type, 0, 0, 0)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", header)
        + chunk(b"IDAT", zlib.compress(raw, 6))
        + chunk(b"IEND", b"")
    )


def save_indexed_png(path: Path, indices: np.ndarray, palette: np.ndarray):
    """Write an 8-bit lossless palette PNG (<=256 RGB entries) for crisp compact normal/ORM maps."""
    idx = np.ascontiguousarray(indices, dtype=np.uint8)
    pal = np.ascontiguousarray(np.clip(palette, 0, 255), dtype=np.uint8)
    if pal.ndim != 2 or pal.shape[1] != 3 or not (1 <= pal.shape[0] <= 256):
        raise ValueError("Palette must have shape (1..256, 3)")
    h, w = idx.shape

    def chunk(tag: bytes, payload: bytes) -> bytes:
        return (
            struct.pack(">I", len(payload))
            + tag
            + payload
            + struct.pack(">I", zlib.crc32(tag + payload) & 0xFFFFFFFF)
        )

    header = struct.pack(">IIBBBBB", w, h, 8, 3, 0, 0, 0)
    rows = b"".join(b"\x00" + row.tobytes() for row in idx)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", header)
        + chunk(b"PLTE", pal.tobytes())
        + chunk(b"IDAT", zlib.compress(rows, 9))
        + chunk(b"IEND", b"")
    )


def quantize_normal_map(normal_rgb: np.ndarray, half_steps: int = 7, spread: float = 2.7):
    """Quantize tangent-space normal RGB [0..255] onto a (2*half_steps+1)^2 arcsinh slope grid."""
    side = 2 * half_steps + 1
    if side * side > 256:
        raise ValueError("Normal LUT exceeds 256 palette entries")
    nm = np.asarray(normal_rgb, dtype=np.float32) / 127.5 - 1.0
    slope = nm[..., :2] / np.maximum(0.01, nm[..., 2:3])
    steps = np.clip(np.rint(half_steps * np.arcsinh(4.0 * slope) / spread), -half_steps, half_steps).astype(np.int32)
    indices = ((steps[..., 0] + half_steps) * side + (steps[..., 1] + half_steps)).astype(np.uint8)
    dx, dy = np.mgrid[-half_steps : half_steps + 1, -half_steps : half_steps + 1].astype(np.float32)
    lut = np.stack((np.sinh(dx * spread / half_steps) / 4.0, np.sinh(dy * spread / half_steps) / 4.0, np.ones_like(dx)), -1)
    lut /= np.linalg.norm(lut, axis=-1, keepdims=True)
    palette = np.clip(np.rint((lut.reshape(-1, 3) + 1.0) * 127.5), 0, 255).astype(np.uint8)
    return indices, palette


def quantize_orm_map(ao: np.ndarray, rough: np.ndarray, ao_levels: int = 16, rough_levels: int = 16,
                     r_min: float = 0.45, r_max: float = 0.98):
    """Quantize non-metallic AO+Roughness onto an ao_levels x rough_levels palette (<=256 entries)."""
    if ao_levels * rough_levels > 256:
        raise ValueError("ORM LUT exceeds 256 palette entries")
    ao_c = np.clip(ao, 0.0, 1.0)
    r_c = np.clip((rough - r_min) / max(1e-5, r_max - r_min), 0.0, 1.0)
    ai = np.clip(np.rint(ao_c * (ao_levels - 1)), 0, ao_levels - 1).astype(np.uint8)
    ri = np.clip(np.rint(r_c * (rough_levels - 1)), 0, rough_levels - 1).astype(np.uint8)
    indices = (ai * rough_levels + ri).astype(np.uint8)
    ag, rg = np.mgrid[:ao_levels, :rough_levels].astype(np.float32)
    ao_vals = np.rint(255.0 * ag / max(1, ao_levels - 1))
    r_vals = np.rint(255.0 * (r_min + (r_max - r_min) * rg / max(1, rough_levels - 1)))
    palette = np.clip(np.stack((ao_vals, r_vals, np.zeros_like(ao_vals)), -1).reshape(-1, 3), 0, 255).astype(np.uint8)
    return indices, palette


def save_jpg(path: Path, data: np.ndarray, quality: int = 90):
    """Write top-down, already sRGB-encoded RGB samples in [0, 255]."""
    h, w, channels = data.shape
    if channels != 3:
        raise ValueError("JPEG requires RGB data. Use save_png for alpha.")
    path.parent.mkdir(parents=True, exist_ok=True)
    # Byte images store encoded values. Image.save bypasses the scene's AgX
    # transform and accepts a per-image quality, leaving render settings intact.
    image = bpy.data.images.new(path.name, width=w, height=h, alpha=False, float_buffer=False)
    try:
        rgba = np.empty((h, w, 4), dtype=np.float32)
        np.clip(data[::-1], 0, 255, out=rgba[..., :3])  # Blender starts at the bottom.
        rgba[..., :3] /= 255.0
        rgba[..., 3] = 1.0
        image.pixels.foreach_set(rgba.ravel())
        image.file_format = "JPEG"
        image.filepath_raw = str(path)
        image.save(quality=quality)
    finally:
        bpy.data.images.remove(image)


def _hash3(ix: np.ndarray, iy: np.ndarray, iz: np.ndarray, seed: int) -> np.ndarray:
    """Fast deterministic integer hash -> [-1, 1] float32."""
    n = (
        ix.astype(np.int64) * 374761393
        + iy.astype(np.int64) * 668265263
        + iz.astype(np.int64) * 2147483647
        + seed * 1274126177
    ) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    n = (n ^ (n >> 16)) & 0xFFFFFFFF
    return (n.astype(np.float32) * (2.0 / 4294967295.0)) - 1.0


def value_noise3(x: np.ndarray, y: np.ndarray, z: np.ndarray, seed: int = 1) -> np.ndarray:
    """100% seamless 3D trilinear smoothstep value noise in [-1, 1]."""
    x0 = np.floor(x).astype(np.int64)
    y0 = np.floor(y).astype(np.int64)
    z0 = np.floor(z).astype(np.int64)
    fx = (x - x0).astype(np.float32)
    fy = (y - y0).astype(np.float32)
    fz = (z - z0).astype(np.float32)
    u = fx * fx * (3.0 - 2.0 * fx)
    v = fy * fy * (3.0 - 2.0 * fy)
    w = fz * fz * (3.0 - 2.0 * fz)

    c000 = _hash3(x0, y0, z0, seed)
    c100 = _hash3(x0 + 1, y0, z0, seed)
    c010 = _hash3(x0, y0 + 1, z0, seed)
    c110 = _hash3(x0 + 1, y0 + 1, z0, seed)
    c001 = _hash3(x0, y0, z0 + 1, seed)
    c101 = _hash3(x0 + 1, y0, z0 + 1, seed)
    c011 = _hash3(x0, y0 + 1, z0 + 1, seed)
    c111 = _hash3(x0 + 1, y0 + 1, z0 + 1, seed)

    x00 = c000 + u * (c100 - c000)
    x10 = c010 + u * (c110 - c010)
    x01 = c001 + u * (c101 - c001)
    x11 = c011 + u * (c111 - c011)
    y0v = x00 + v * (x10 - x00)
    y1v = x01 + v * (x11 - x01)
    return y0v + w * (y1v - y0v)


def fbm3(
    nx: np.ndarray,
    ny: np.ndarray,
    nz: np.ndarray,
    freq: float = 3.0,
    octaves: int = 5,
    lacunarity: float = 2.05,
    gain: float = 0.52,
    seed: int = 1,
) -> np.ndarray:
    """Seamless 3D fractional Brownian motion evaluated on unit sphere normals."""
    out = np.zeros_like(nx, dtype=np.float32)
    amp = 1.0
    total = 0.0
    f = freq
    for o in range(octaves):
        out += amp * value_noise3(nx * f, ny * f, nz * f, seed + o * 31)
        total += amp
        amp *= gain
        f *= lacunarity
    return out / total


def ridged3(
    nx: np.ndarray,
    ny: np.ndarray,
    nz: np.ndarray,
    freq: float = 3.0,
    octaves: int = 4,
    seed: int = 7,
) -> np.ndarray:
    """Seamless 3D ridged multifractal in [0, 1] for dunes, cracks, and rock ridges."""
    out = np.zeros_like(nx, dtype=np.float32)
    amp = 1.0
    total = 0.0
    f = freq
    for o in range(octaves):
        n = 1.0 - np.abs(value_noise3(nx * f, ny * f, nz * f, seed + o * 47))
        out += amp * (n * n)
        total += amp
        amp *= 0.5
        f *= 2.1
    return out / total


def sphere_grid(w: int = 1024, h: int = 512):
    """Return equirectangular (u, v, lon, lat, nx, ny, nz) matching build_uv_sphere."""
    v_grid, u_grid = np.mgrid[0:h, 0:w].astype(np.float32)
    u = (u_grid + 0.5) / w
    v = (v_grid + 0.5) / h
    lon = (u - 0.5) * tau
    lat = (0.5 - v) * pi  # +pi/2 at north pole (v=0), -pi/2 at south pole (v=1)
    cos_lat = np.cos(lat)
    nx = cos_lat * np.cos(lon)
    ny = cos_lat * np.sin(lon)
    nz = np.sin(lat)
    return u, v, lon, lat, nx, ny, nz


def height_to_normal(height: np.ndarray, lat: np.ndarray, strength: float = 2.0) -> np.ndarray:
    """Spherical-corrected tangent-space normal map RGB [0..255] with zero pole distortion."""
    dh_dv, dh_du = np.gradient(height)
    # Periodic horizontal wrap at longitude seam
    dh_du[:, 0] = 0.5 * (height[:, 1] - height[:, -1])
    dh_du[:, -1] = 0.5 * (height[:, 0] - height[:, -2])
    cos_lat = np.clip(np.cos(lat), 0.18, 1.0)
    dx = (dh_du / cos_lat) * strength
    dy = dh_dv * strength
    norm = np.dstack((-dx, dy, np.ones_like(height)))
    norm /= np.linalg.norm(norm, axis=2, keepdims=True)
    return np.clip((norm * 0.5 + 0.5) * 255.0, 0, 255)


def spherical_height_to_normal(height: np.ndarray, lat: np.ndarray, strength: float = 1.0) -> np.ndarray:
    """Isotropic tangent-space normal map for non-uniform polar-concentrated UV grids."""
    _, w_px = height.shape
    dh_dv, dh_du = np.gradient(height)
    dh_du[:, 0] = 0.5 * (height[:, 1] - height[:, -1])
    dh_du[:, -1] = 0.5 * (height[:, 0] - height[:, -2])
    d_lon = tau / w_px
    d_lat = np.maximum(1e-5, np.abs(np.gradient(lat, axis=0)))
    ds_u = np.maximum(0.08 * d_lon, np.cos(lat) * d_lon)
    ref = pi / 1024.0
    dx = (dh_du / ds_u) * ref * strength
    dy = (dh_dv / d_lat) * ref * strength
    norm = np.dstack((-dx, dy, np.ones_like(height, dtype=np.float32)))
    norm /= np.linalg.norm(norm, axis=2, keepdims=True)
    return np.clip((norm * 0.5 + 0.5) * 255.0, 0.0, 255.0)


def _attach_gltf_occlusion(nt, orm_sep_red_socket):
    """Expose the packed red channel to Blender's glTF exporter."""
    name = "glTF Material Output"
    group = bpy.data.node_groups.get(name)
    if group is None:
        group = bpy.data.node_groups.new(name, "ShaderNodeTree")
    node = next((n for n in nt.nodes if n.type == "GROUP" and n.node_tree == group), None)
    if node is None:
        node = nt.nodes.new("ShaderNodeGroup")
        node.node_tree = group
        node.location = (10, 180)
    if "Occlusion" not in node.inputs:
        group.interface.new_socket(name="Occlusion", in_out="INPUT", socket_type="NodeSocketFloat")
    nt.links.new(orm_sep_red_socket, node.inputs["Occlusion"])


def _link_alpha(mat, alpha, mode, cutoff):
    """The exporter infers MASK from the shader comparison and BLEND from linked alpha."""
    nt = mat.node_tree
    if mode == "CLIP":
        # Express alpha >= cutoff exactly, including texels equal to the threshold.
        below = nt.nodes.new("ShaderNodeMath")
        below.operation = "LESS_THAN"
        below.location = (-440, 500)
        below.inputs[1].default_value = cutoff
        nt.links.new(alpha, below.inputs[0])
        keep = nt.nodes.new("ShaderNodeMath")
        keep.operation = "SUBTRACT"
        keep.location = (-240, 500)
        keep.inputs[0].default_value = 1.0
        nt.links.new(below.outputs[0], keep.inputs[1])
        alpha = keep.outputs[0]
    else:
        mat.surface_render_method = "BLENDED"
    nt.links.new(alpha, nt.nodes["Principled BSDF"].inputs["Alpha"])


def make_planet_material(
    name: str,
    prefix: str,
    albedo: np.ndarray,
    rough: np.ndarray,
    normal_rgb: np.ndarray,
    metallic: np.ndarray | None = None,
    ao: np.ndarray | None = None,
    emissive: np.ndarray | None = None,
    emissive_strength: float = 2.5,
    albedo_jpg: bool = True,
    emissive_jpg: bool = True,
    alpha_mode: str = "OPAQUE",
    double_sided: bool = False,
    alpha_cutoff: float = 0.5,
    albedo_quality: int = 90,
) -> bpy.types.Material:
    """Bake byte-range color/normal maps and normalized scalar maps. RGBA always uses PNG."""
    if alpha_mode not in {"OPAQUE", "CLIP", "BLEND"}:
        raise ValueError(f"Invalid alpha_mode: {alpha_mode}")
    if not 0.0 <= alpha_cutoff <= 1.0:
        raise ValueError("alpha_cutoff must be in [0, 1]")
    ensure_dirs()
    if ao is None:
        ao = np.ones_like(rough, dtype=np.float32)
    else:
        ao = np.clip(ao, 0.0, 1.0)
        # Preserve alpha and leave the caller's arrays untouched, including uint8 inputs.
        albedo = albedo.astype(np.float32, copy=True)
        albedo[..., :3] *= 0.72 + 0.28 * ao[..., None]
    r_ch = np.clip(rough * 255.0, 5 if alpha_mode == "BLEND" else 20, 255)
    m_ch = np.zeros_like(rough) if metallic is None else metallic * 255.0
    orm = np.dstack((ao * 255.0, r_ch, m_ch))

    def save_color(label, pixels, use_jpg):
        jpeg = use_jpg and pixels.shape[2] == 3
        path = CACHE / f"{prefix}_{label}.{'jpg' if jpeg else 'png'}"
        if jpeg:
            save_jpg(path, pixels, quality=albedo_quality if label == "Albedo" else 90)
        else:
            save_png(path, pixels)
        return path

    p_alb = save_color("Albedo", albedo, albedo_jpg)
    p_orm = CACHE / f"{prefix}_ORM.png"
    p_nrm = CACHE / f"{prefix}_Normal.png"
    save_png(p_orm, orm)
    save_png(p_nrm, normal_rgb)

    mat = bpy.data.materials.new(name)
    mat.use_backface_culling = not double_sided
    nt = mat.node_tree
    bsdf = nt.nodes.get("Principled BSDF")

    def img_node(path: Path, space: str, x: int, y: int):
        t = nt.nodes.new("ShaderNodeTexImage")
        t.image = bpy.data.images.load(str(path))
        t.image.colorspace_settings.name = space
        t.location = (x, y)
        return t.outputs

    color = img_node(p_alb, "sRGB", -740, 430)
    nt.links.new(color["Color"], bsdf.inputs["Base Color"])
    if alpha_mode != "OPAQUE":
        _link_alpha(mat, color["Alpha"], alpha_mode, alpha_cutoff)
    sep = nt.nodes.new("ShaderNodeSeparateColor")
    sep.location = (-360, 40)
    nt.links.new(img_node(p_orm, "Non-Color", -740, 100)["Color"], sep.inputs["Color"])
    _attach_gltf_occlusion(nt, sep.outputs["Red"])
    nt.links.new(sep.outputs["Green"], bsdf.inputs["Roughness"])
    nt.links.new(sep.outputs["Blue"], bsdf.inputs["Metallic"])

    nm = nt.nodes.new("ShaderNodeNormalMap")
    nm.location = (-360, -220)
    nt.links.new(img_node(p_nrm, "Non-Color", -740, -220)["Color"], nm.inputs["Color"])
    nt.links.new(nm.outputs["Normal"], bsdf.inputs["Normal"])

    if emissive is not None:
        p_emi = save_color("Emissive", emissive, emissive_jpg)
        nt.links.new(img_node(p_emi, "sRGB", -740, -540)["Color"], bsdf.inputs["Emission Color"])
        bsdf.inputs["Emission Strength"].default_value = emissive_strength
    return mat


def srgb_bytes(linear):
    """Encode linear Principled colours only. ORM, normals and opacity stay linear."""
    c = np.clip(np.asarray(linear, dtype=np.float32), 0., 1.)
    return np.rint(np.where(c < .0031308, 12.92*c, 1.055*c**(1/2.4)-.055)*255)


def optical_material(name, base, rough=.75, emit=None, emit_strength=0., alpha=1., frost=None):
    """Bake a periodic tile of subtle draw lines for glass and small navigation lamps."""
    h, w = (128, 128) if frost is None else frost.shape[:2]
    y, x = np.mgrid[:h, :w].astype(np.float32)
    u, v = tau*(x+.5)/w, tau*(y+.5)/h
    flute = np.sin(13*u + .35*np.sin(3*v))
    ripple = np.sin(3*u+2*v)*np.cos(5*v)
    clarity = .982 + .01*flute + .008*ripple
    albedo = srgb_bytes(clarity[...,None] * base)
    transparent = alpha < 1.
    gloss = rough + .008*flute + .006*ripple
    if transparent:
        opacity = np.rint(255*alpha*(1+.027*ripple)) if frost is None else frost[...,3]
        albedo = np.dstack((albedo, opacity))
        if frost is not None:
            gloss += opacity / 1900.
    relief = 1.2 if transparent else 5.
    normal = np.dstack((128+np.rint(relief*flute), 128+np.rint(ripple), np.full_like(u, 255)))
    emission = None
    if frost is not None:
        emission = frost[...,:3]
    elif emit is not None:
        emission = srgb_bytes((.95+.045*flute)[...,None]*emit)
    return make_planet_material(name, name.replace(" ", ""), albedo, gloss, normal,
        emissive=emission, emissive_strength=emit_strength, emissive_jpg=False, albedo_jpg=False,
        alpha_mode="BLEND" if transparent else "OPAQUE", double_sided=True)


def add_glass_mat(name, tint=(0.86, 0.94, 1.0), rough=0.08, alpha=0.22, ior=1.45,
                  frost=None, emit_strength=0.):
    """Thin, two-sided alpha glass without a transmission render pass."""
    mat = optical_material(name, tint, rough=rough, alpha=alpha, frost=frost, emit_strength=emit_strength)
    inputs = mat.node_tree.nodes["Principled BSDF"].inputs
    inputs["IOR"].default_value = ior
    # A slight specular tweak lets Blender export KHR_materials_ior with KHR_materials_specular.
    inputs["Specular IOR Level"].default_value = 0.56
    return mat


def textured_prop_mat(
    name: str,
    prefix: str,
    base_rgb: tuple[float, float, float],
    var_rgb: tuple[float, float, float],
    rough_base: float = 0.72,
    metal_base: float = 0.0,
    grain: str = "rock",
    size: int = 384,
    seed: int = 11,
) -> bpy.types.Material:
    """Bake a seamless miniature surface. base_rgb and var_rgb are sRGB in [0, 1]."""
    gy, gx = np.mgrid[0:size, 0:size].astype(np.float32) / size
    u, v = gx * tau, gy * tau
    # Embed the tile on a torus so noise and its derivatives repeat on both axes.
    ring = 1.5 + 0.65 * np.cos(v)
    tx, ty, tz = ring * np.cos(u), ring * np.sin(u), 0.65 * np.sin(v)
    field = fbm3(tx, ty, tz, freq=2.6, octaves=4, seed=seed)
    grit = value_noise3(tx * 23, ty * 23, tz * 23, seed + 17)
    pattern = 0.5 + 0.65 * field + 0.12 * grit
    rough, metal = rough_base, metal_base

    if grain == "wood":
        # Uneven growth rings running along the timber and dark recessed joints.
        phase = 17 * v + 1.2 * field + 1.8 * np.sin(u + 0.8 * np.sin(5 * v)) + 0.65 * np.sin(3 * u - 2 * v)
        rings = (0.5 + 0.5 * np.cos(phase)) ** 5
        fiber = np.sin(4 * phase + 0.6 * grit)
        joint = np.exp(-np.square(np.sin(v * 3) * 12))
        pattern = 0.39 + 0.38 * field + 0.28 * rings + 0.12 * fiber + 0.1 * grit + 0.45 * joint
        bump = 0.16 * field - 0.10 * rings - 0.044 * fiber - 0.38 * joint
        rough = rough + 0.11 * joint + 0.06 * rings - 0.05 * field
    elif grain == "corrugated":
        wave = 0.5 + 0.5 * np.cos(u * 14)
        rust = np.clip(0.25 + 1.35 * field + 0.24 * grit + 0.25 * (1 - wave), 0, 1)
        pattern = rust
        bump = 0.88 * wave + 0.12 * rust
        metal = metal_base * (1 - 0.88 * rust)
        rough = rough + 0.32 * rust - 0.08 * wave
    elif grain == "metal":
        # Brushed grooves broken up by patches of tarnish and bright edge scratches.
        brush = value_noise3(tx * 2, ty * 2, tz * 48, seed + 9)
        scratch = np.clip((brush - 0.45) * 3.5, 0, 1)
        pattern += 0.12 * brush + 0.14 * scratch
        bump = 0.15 * field + 0.055 * brush - 0.13 * scratch
        rough = rough + 0.12 * brush - 0.14 * scratch
        metal = metal_base + (0.96 - metal_base) * 0.35 * scratch
    elif grain == "bark":
        fold = np.abs(np.sin(13 * u + 3.4 * field + np.sin(4 * v)))
        fissure = (1 - fold) ** 3
        pattern += 0.36 * fissure
        bump = 0.33 * field + 0.25 * fold - 0.43 * fissure
        rough = rough + 0.12 * fissure - 0.06 * fold
    elif grain == "copper_verdigris":
        patina = np.clip((field + 0.07 * grit - 0.02) * 4 + 0.4, 0, 1)
        pattern = patina
        bump = 0.13 * field + patina * (0.14 + 0.13 * grit)
        metal = metal_base * (1 - 0.95 * patina)
        rough = rough + 0.38 * patina - 0.08 * (1 - patina)
    elif grain == "fabric":
        warp, weft = np.cos(24 * u), np.cos(24 * v)
        over = 0.5 + 0.5 * warp * weft
        weave = over * warp ** 2 + (1 - over) * weft ** 2
        pattern += 0.22 * (weave - 0.5)
        bump = 0.23 * weave + 0.13 * field
        rough = rough + 0.08 * (1 - weave)
    elif grain in {"gold_ore", "ice"}:
        vein = np.clip(1 - np.abs(field + 0.04 * grit) * 16, 0, 1)
        if grain == "gold_ore":
            pattern = np.clip(vein * 1.6 + 0.16 * grit, 0, 1)
            metal = metal_base + (0.96 - metal_base) * pattern
            rough = rough_base * (1 - pattern) + 0.18 * pattern
            bump = 0.45 * field + 0.18 * pattern + 0.12 * grit
        else:
            pattern = 0.30 + 0.55 * field + 0.62 * vein
            bump = 0.14 * field - 0.20 * vein
            rough = rough + 0.18 * vein - 0.06 * (1 - vein)
    elif grain == "fur":
        hairs = np.sin(83 * u + 6 * field + 2 * np.sin(3 * v))
        locks = np.sin(20 * u + 3 * field + 1.4 * np.sin(3 * v))
        pattern += 0.18 * hairs + 0.16 * locks
        bump = 0.065 * hairs + 0.16 * locks + 0.2 * field
    elif grain == "painted_metal":
        chips = np.clip((field + 0.18 * grit - 0.27) * 12, 0, 1)
        pattern = 0.12 + 0.18 * field + 0.85 * chips
        bump = 0.07 * field - 0.21 * chips
        metal = metal_base * 0.08 + 0.90 * chips
        rough = rough - 0.22 * chips
    elif grain == "slate":
        strata = np.sin(12 * v + 2 * u + 4 * field)
        ledge = np.tanh(5 * strata)
        pattern += 0.18 * ledge
        bump = 0.18 * ledge + 0.28 * field + 0.09 * grit
        rough = rough + 0.08 * np.abs(ledge) - 0.04 * field
    else:  # "stone", legacy "rock", and the generic mineral fallback
        ridge = ridged3(tx, ty, tz, freq=3.5, octaves=3, seed=seed + 3)
        pores = np.clip((-grit - 0.45) * 3, 0, 1)
        pattern += 0.21 * pores - 0.15 * ridge
        bump = 0.53 * ridge + 0.32 * field - 0.23 * pores
        rough = rough + 0.10 * pores - 0.06 * ridge

    # Estimate recessed areas at two scales. Wrap every filter across the tile
    # boundary so cavity, specular response and tangent normals agree there.
    bump += 0.045 * grit
    cavity = np.zeros_like(bump)
    for step, weight in ((1, 2.6), (max(2, size // 48), 1.5)):
        around = sum(np.roll(bump, d, axis) for axis in (0, 1) for d in (-step, step)) * 0.25
        cavity += weight * np.maximum(around - bump, 0)
    cavity = np.clip(cavity, 0, 1)
    ao = np.clip(1 - 0.48 * cavity, 0.28, 1.0)
    pattern = np.clip(pattern, 0, 1)
    c0, c1 = np.asarray((base_rgb, var_rgb), dtype=np.float32) * 255
    albedo = c0 + (c1 - c0) * pattern[..., None]
    rough = np.clip(rough + 0.18 * (pattern - 0.5) + 0.16 * cavity + 0.07 * grit, 0.08, 0.98)
    metal = np.clip(metal * (1 - 0.22 * cavity), 0, 1)

    dy, dx = [(np.roll(bump, -1, axis) - np.roll(bump, 1, axis)) * (1.50 * size / 384) for axis in (0, 1)]
    nrm = np.dstack((-dx, dy, np.ones_like(bump)))
    nrm /= np.linalg.norm(nrm, axis=2, keepdims=True)
    return make_planet_material(name, prefix, albedo, rough, (nrm + 1) * 127.5, metallic=metal, ao=ao)


def link_mesh(
    name: str,
    bm: bmesh.types.BMesh,
    mat: bpy.types.Material,
    smooth: bool = True,
    box_uv_scale: float = 0.5,
) -> bpy.types.Object:
    """Triangulate, compute normals & box-projected UVs (if missing), and link object to scene."""
    bmesh.ops.triangulate(bm, faces=bm.faces)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    if not bm.loops.layers.uv:
        uv_layer = bm.loops.layers.uv.new("UVMap")
        for f in bm.faces:
            n = f.normal
            ax, ay, az = abs(n.x), abs(n.y), abs(n.z)
            for loop in f.loops:
                p = loop.vert.co * box_uv_scale
                if az >= ax and az >= ay:
                    loop[uv_layer].uv = (p.x, p.y)
                elif ax >= ay:
                    loop[uv_layer].uv = (p.y, p.z)
                else:
                    loop[uv_layer].uv = (p.x, p.z)
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    mesh.materials.append(mat)
    for poly in mesh.polygons:
        poly.use_smooth = smooth
    mesh.validate()
    mesh.update()
    ob = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(ob)
    return ob


def build_uv_sphere(
    name: str,
    mat: bpy.types.Material,
    radius_fn,
    segs: int = 80,
    rings: int = 56,
    polar_samples=None,
) -> bpy.types.Object:
    """Build a seamless equirectangular UV sphere deformed by radius_fn(n: Vector) -> float."""
    bm = bmesh.new()
    grid = []
    samples = sorted(set([j / rings for j in range(rings + 1)] + list(polar_samples or [])))
    rings = len(samples) - 1
    for v in samples:
        lat = (0.5 - v) * pi
        row = []
        for i in range(segs + 1):
            u = i / segs
            lon = (u - 0.5) * tau
            n = V((cos(lat) * cos(lon), cos(lat) * sin(lon), sin(lat)))
            r = radius_fn(n)
            vert = bm.verts.new(n * r)
            row.append((vert, u, 1.0 - v))
        grid.append(row)

    uv_layer = bm.loops.layers.uv.new("UVMap")
    for j in range(rings):
        for i in range(segs):
            v00, u00, w00 = grid[j][i]
            v10, u10, w10 = grid[j][i + 1]
            v11, u11, w11 = grid[j + 1][i + 1]
            v01, u01, w01 = grid[j + 1][i]
            if j == 0:
                f = bm.faces.new((v00, v01, v11))
                for loop, uv in zip(f.loops, [(u00, w00), (u01, w01), (u11, w11)]):
                    loop[uv_layer].uv = uv
            elif j == rings - 1:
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
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    mesh.materials.append(mat)
    for poly in mesh.polygons:
        poly.use_smooth = True
    mesh.validate()
    mesh.update()
    ob = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(ob)
    return ob


def surface_frame(normal: Vector, ref_up: Vector | None = None) -> Matrix:
    """Return a 3x3 orthonormal basis whose +Z aligns with `normal`."""
    z = normal.normalized()
    if ref_up is None:
        ref = Y if abs(z.z) > 0.92 else Z
    else:
        ref = ref_up
    x = ref.cross(z)
    if x.length < 1e-6:
        x = X.cross(z)
    x.normalize()
    y = z.cross(x).normalized()
    return Matrix((x, y, z)).transposed()


def add_box(bm: bmesh.types.BMesh, center, size, rot: Matrix | None = None):
    sx, sy, sz = size
    mat = Matrix.Translation(V(center))
    if rot is not None:
        mat = mat @ rot.to_4x4()
    mat = mat @ Matrix.Diagonal((sx, sy, sz, 1.0))
    bmesh.ops.create_cube(bm, size=1.0, matrix=mat)


def add_bevel_box(bm, center, size, rot=None, bevel=0.08, segs=1):
    """Chamfer just this box. The bevel is a fraction of its shortest side."""
    if bevel <= 0 or segs < 1:
        return add_box(bm, center, size, rot)
    transform = Matrix.Translation(V(center))
    if rot is not None:
        transform @= rot.to_4x4()
    transform @= Matrix.Diagonal((*size, 1.0))
    verts = bmesh.ops.create_cube(bm, size=1.0, matrix=transform)["verts"]
    edges = {e for vert in verts for e in vert.link_edges}
    result = bmesh.ops.bevel(
        bm, geom=list(edges), affect="EDGES", offset=min(bevel, 0.49) * min(size),
        segments=segs, profile=0.5,
    )
    if segs == 1:
        # Retain flat machined faces even in a smooth-shaded batch of parts.
        for edge in result["edges"]:
            edge.smooth = False


def _bridge_rings(bm, a, b):
    """Stitch corresponding loops, using a triangle fan at a single-vertex pole."""
    if len(a) == len(b) == 1:
        return
    count = max(len(a), len(b))
    for i in range(count):
        j = (i + 1) % count
        if len(a) == 1:
            face = (a[0], b[j], b[i])
        elif len(b) == 1:
            face = (a[i], a[j], b[0])
        else:
            face = (a[i], a[j], b[j], b[i])
        bm.faces.new(face).smooth = True


def add_lathe(bm, origin, axis, profile, segs=20, closed=False):
    """Revolve (radius, axial height) pairs. Zero radii cap ends, closed joins last to first."""
    points = []
    for radius, height in profile:
        if radius < 0:
            raise ValueError("Lathe radii must be nonnegative")
        if not points or (radius, height) != points[-1]:
            points.append((radius, height))
    if len(points) > 2 and points[0] == points[-1]:
        points.pop()
        closed = True
    if segs < 3 or len(points) < (3 if closed else 2) or not V(axis).length:
        raise ValueError("A lathe needs a valid axis, profile and at least three segments")
    frame = surface_frame(V(axis))
    directions = [frame @ V((cos(i * tau / segs), sin(i * tau / segs), 0)) for i in range(segs)]
    loops = []
    for radius, height in points:
        center = V(origin) + (frame @ Z) * height
        if radius == 0:
            loops.append([bm.verts.new(center)])
        else:
            loops.append([bm.verts.new(center + d * radius) for d in directions])
    for a, b in zip(loops, loops[1:]):
        _bridge_rings(bm, a, b)
    if closed:
        _bridge_rings(bm, loops[-1], loops[0])
    # A turned lip or flat cap needs a sharp boundary, while domes shade continuously.
    for i in range(len(points)) if closed else range(1, len(points) - 1):
        ring = loops[i]
        incoming = V(points[i]) - V(points[i - 1])
        outgoing = V(points[(i + 1) % len(points)]) - V(points[i])
        if len(ring) > 1 and incoming.normalized().dot(outgoing.normalized()) < 0.5:
            for j, vert in enumerate(ring):
                bm.edges.get((ring[j - 1], vert)).smooth = False


def add_tapered_tuft(bm, base, normal, tangent, height, width, bend, blades=4, segs=3):
    """Grow closed, triangular-section blades. Bend is tip displacement along tangent or a vector."""
    up = V(normal).normalized()
    if not up.length or min(height, width, blades, segs) <= 0:
        raise ValueError("A tuft needs a normal and positive dimensions and counts")
    along = V(tangent) - up * up.dot(V(tangent))
    along = along.normalized() if along.length > 1e-6 else up.orthogonal().normalized()
    across = up.cross(along)
    wind = along * bend if np.isscalar(bend) else V(bend)
    for i in range(blades):
        angle = tau * i / blades
        out = along * cos(angle) + across * sin(angle)
        side = up.cross(out)
        length = height * (0.88 + 0.12 * cos(2.4 * i))
        root = V(base) + out * (0.45 * width)
        spread = out * (0.10 * length + width)
        previous = None
        for j in range(segs + 1):
            t = j / segs
            p = root + (up * length + spread) * t + wind * (t * t)
            if j == segs:
                ring = [bm.verts.new(p)]
            else:
                half = 0.5 * width * (1 - t ** 1.5)
                ring = [bm.verts.new(p - side * half), bm.verts.new(p + out * (0.48 * half)),
                        bm.verts.new(p + side * half)]
            if previous is None:
                bm.faces.new(ring[::-1])
            else:
                _bridge_rings(bm, previous, ring)
            previous = ring


def add_gear(bm, center, normal, r_inner, r_outer, thickness, teeth=12, spokes=4):
    """Extrude one toothed rim from its inner radius to tooth tips, with a bored hub and spokes."""
    if not 0 < r_inner < r_outer or thickness <= 0 or teeth < 3 or spokes < 0:
        raise ValueError("Invalid gear dimensions or tooth/spoke count")
    c = V(center)
    frame = surface_frame(V(normal))
    up = frame @ Z
    pitch = tau / teeth
    root = r_outer - min(0.45 * (r_outer - r_inner), 0.25 * pitch * r_outer)
    inner, outer = [], []
    for i in range(teeth):
        for offset, radius in ((-0.33, root), (-0.17, r_outer), (0.17, r_outer), (0.33, root)):
            a = (i + offset) * pitch
            d = frame @ V((cos(a), sin(a), 0))
            inner.append(c + d * r_inner)
            outer.append(c + d * radius)
    half = up * (thickness * 0.5)
    loops = [[bm.verts.new(p + dz) for p in path]
             for path, dz in ((outer, -half), (outer, half), (inner, half), (inner, -half))]
    for a, b in zip(loops, loops[1:] + loops[:1]):
        _bridge_rings(bm, a, b)
    for ring in loops:
        for vert in ring:
            for edge in vert.link_edges:
                edge.smooth = False
    if spokes:
        hub, bore = 0.34 * r_inner, 0.15 * r_inner
        h = 0.65 * thickness
        add_lathe(bm, c, up, [(bore, -h), (hub, -h), (hub, h), (bore, h)], segs=12, closed=True)
        for i in range(spokes):
            rot = frame @ Matrix.Rotation(i * tau / spokes, 3, "Z")
            start, end = hub * 0.8, r_inner + (root - r_inner) * 0.24
            pos = c + (rot @ X) * ((start + end) * 0.5)
            add_bevel_box(bm, pos, (end - start, 0.16 * r_inner, 0.76 * thickness), rot)


def add_cyl(
    bm: bmesh.types.BMesh,
    p0,
    p1,
    r0: float,
    r1: float | None = None,
    segs: int = 16,
    cap: bool = True,
):
    a, b = V(p0), V(p1)
    d = b - a
    h = d.length
    if h < 1e-6:
        return
    r1 = r0 if r1 is None else r1
    mid = (a + b) * 0.5
    rot = surface_frame(d).to_4x4()
    mat = Matrix.Translation(mid) @ rot
    bmesh.ops.create_cone(
        bm,
        cap_ends=cap,
        cap_tris=cap,
        segments=segs,
        radius1=r0,
        radius2=r1,
        depth=h,
        matrix=mat,
    )


def add_sphere(bm: bmesh.types.BMesh, center, radius, scale=(1.0, 1.0, 1.0), subdiv: int = 2, rot=None):
    mat = Matrix.Translation(V(center))
    if rot is not None:
        mat = mat @ rot.to_4x4()
    mat = mat @ Matrix.Diagonal((radius * scale[0], radius * scale[1], radius * scale[2], 1.0))
    bmesh.ops.create_icosphere(bm, subdivisions=subdiv, radius=1.0, matrix=mat)


def add_rock(bm: bmesh.types.BMesh, center, rx, ry, rz, rng: random.Random, subdiv: int = 2, rot=None):
    """Organic faceted boulder deformed deterministically."""
    ret = bmesh.ops.create_icosphere(bm, subdivisions=subdiv, radius=1.0)
    ph1 = rng.uniform(0, tau)
    ph2 = rng.uniform(0, tau)
    rmat = rot if rot is not None else Euler((rng.uniform(0, tau), rng.uniform(0, tau), rng.uniform(0, tau))).to_matrix()
    c = V(center)
    for v in ret["verts"]:
        n = v.co.normalized()
        bump = 1.0 + 0.24 * sin(n.x * 4.3 + ph1) * cos(n.y * 3.7 + ph2) + 0.14 * sin(n.z * 6.1 - ph1)
        p = V((n.x * rx * bump, n.y * ry * bump, n.z * rz * bump))
        v.co = c + rmat @ p


def add_smoke_plume(bm, origin, normal, height, base_r, top_r, rng, puffs=5):
    """Billowing low-density lobes. Link smooth with a translucent solid_mat (alpha ~0.12)."""
    frame = surface_frame(V(normal))
    up = frame @ Z
    drift = V((0, 0, 0))
    directions = [frame @ V((cos(a), sin(a), 0)) for a in (j * tau / 12 for j in range(12))]
    for i in range(puffs):
        t = i / max(1, puffs - 1)
        radius = (base_r + (top_r - base_r) * t) * rng.uniform(0.91, 1.09)
        if i:
            drift += frame @ V((rng.uniform(0.05, 0.42), rng.uniform(-0.3, 0.3), 0)) * radius
        center = V(origin) + up * (height * t) + drift
        phase = rng.uniform(0, tau)
        rise = up * (radius * rng.uniform(1.02, 1.28))
        previous = [bm.verts.new(center - rise)]
        for k in range(1, 7):
            angle = k * pi / 7
            p = center - rise * cos(angle)
            ring = []
            for j, d in enumerate(directions):
                swell = 1 + 0.12 * sin(j * pi / 2 + phase + 2 * angle) + 0.08 * cos(j * pi / 3 - phase)
                ring.append(bm.verts.new(p + d * (radius * sin(angle) * swell)))
            _bridge_rings(bm, previous, ring)
            previous = ring
        _bridge_rings(bm, previous, [bm.verts.new(center + rise)])


def add_tube(
    bm: bmesh.types.BMesh,
    pts_with_radii: list[tuple[Vector, float]],
    sides: int = 10,
    flute: float = 0.0,
    cap_ends: bool = False,
):
    pts = [V(p) for p, _ in pts_with_radii]
    rads = [r for _, r in pts_with_radii]
    if len(pts) < 2:
        return
    rings = []
    prev_a = None
    for i, (p, rad) in enumerate(zip(pts, rads)):
        u = (pts[min(i + 1, len(pts) - 1)] - pts[max(0, i - 1)]).normalized()
        if prev_a is None:
            ref = Z if abs(u.z) < 0.92 else X
            a = ref.cross(u).normalized()
        else:
            a = (prev_a - u * (u.dot(prev_a))).normalized()
        prev_a = a
        b = u.cross(a)
        ring = []
        for j in range(sides):
            ang = j * tau / sides
            fl = 1.0 + flute * sin(ang * 4.0 + i * 0.75)
            ring.append(bm.verts.new(p + (a * cos(ang) + b * sin(ang)) * (rad * fl)))
        rings.append(ring)
    for i in range(len(rings) - 1):
        for j in range(sides):
            k = (j + 1) % sides
            bm.faces.new((rings[i][j], rings[i][k], rings[i + 1][k], rings[i + 1][j]))
    if cap_ends:
        bm.faces.new(list(reversed(rings[0])))
        bm.faces.new(rings[-1])


def add_torus_arc(
    bm: bmesh.types.BMesh,
    center,
    normal,
    major_r: float,
    minor_r: float,
    start_a: float = 0.0,
    end_a: float = tau,
    segs: int = 36,
    sides: int = 8,
):
    rot = surface_frame(V(normal))
    c = V(center)
    closed = abs((end_a - start_a) - tau) < 1e-4
    n_pts = segs if closed else segs + 1
    rings = []
    for i in range(n_pts):
        a = start_a + (end_a - start_a) * (i / segs)
        radial = rot @ V((cos(a), sin(a), 0.0))
        up = rot @ Z
        p = c + radial * major_r
        ring = []
        for j in range(sides):
            b = j * tau / sides
            ring.append(bm.verts.new(p + (radial * cos(b) + up * sin(b)) * minor_r))
        rings.append(ring)
    count = segs if closed else segs
    for i in range(count):
        ni = (i + 1) % len(rings)
        for j in range(sides):
            k = (j + 1) % sides
            bm.faces.new((rings[i][j], rings[i][k], rings[ni][k], rings[ni][j]))


def add_stone_wall_arc(
    bm: bmesh.types.BMesh,
    radius_fn,
    center_n: Vector,
    ring_ang: float,
    a_start: float,
    a_end: float,
    courses: int,
    stone_w: float,
    stone_h: float,
    stone_d: float,
    rng: random.Random,
):
    """Build a dry-laid weathered cobblestone low wall (flat-bedded bevelled blocks) hugging a sphere."""
    frame = surface_frame(center_n)
    arc_len = abs(a_end - a_start) * sin(ring_ang)
    n_stones = max(5, int(arc_len / (stone_w * 0.96)))
    for c_i in range(courses):
        offset_a = 0.5 / n_stones if c_i % 2 == 1 else 0.0
        for s_i in range(n_stones):
            t = (s_i + 0.5 + offset_a) / n_stones
            if t > 0.99:
                continue
            a = a_start + (a_end - a_start) * t
            local = V((sin(ring_ang) * cos(a), sin(ring_ang) * sin(a), cos(ring_ang)))
            n = (frame @ local).normalized()
            r = radius_fn(n) + (c_i + 0.42) * stone_h * 0.92 - 0.010
            tangent = (frame @ V((-sin(a), cos(a), 0.0))).normalized()
            rad_dir = tangent.cross(n).normalized()
            rot = Matrix((tangent, rad_dir, n)).transposed()
            w = stone_w * rng.uniform(0.84, 1.12)
            d = stone_d * rng.uniform(0.88, 1.10)
            h = stone_h * rng.uniform(0.86, 1.08)
            ret = bmesh.ops.create_cube(bm, size=1.0)
            verts = ret["verts"]
            edges = list({e for v in verts for e in v.link_edges})
            bev = bmesh.ops.bevel(bm, geom=edges, offset=0.14, segments=1, affect="EDGES")
            c_pos = n * r
            for v in bev["verts"]:
                jx = rng.uniform(-0.04, 0.04)
                jy = rng.uniform(-0.04, 0.04)
                jz = rng.uniform(-0.03, 0.03)
                p = V(((v.co.x + jx) * w, (v.co.y + jy) * d, (v.co.z + jz) * h))
                v.co = c_pos + rot @ p


def add_wooden_crate(bm_wood, bm_iron, origin: Vector, frame: Matrix, size: float, rng: random.Random):
    """Iron-strapped wooden supply crate sitting on local Z=0."""
    def pt(x, y, z):
        return origin + frame @ V((x, y, z))

    add_box(bm_wood, pt(0, 0, size * 0.5), (size, size, size), frame)
    if bm_iron is not None:
        t = size * 0.07
        for s in (-0.48, 0.48):
            add_box(bm_iron, pt(s * size, 0, size * 0.5), (t, size * 1.04, size * 1.04), frame)
            add_box(bm_iron, pt(0, s * size, size * 0.5), (size * 1.04, t, size * 1.04), frame)


def add_brass_telescope(bm_brass, bm_wood, origin: Vector, frame: Matrix, scale: float, elev_rad: float = 0.48):
    """Vintage brass refractor telescope on a 3-legged wooden surveyor tripod."""
    def pt(x, y, z):
        return origin + frame @ V((x, y, z))

    hub = pt(0, 0, 0.58 * scale)
    for k in range(3):
        a = k * tau / 3.0 + 0.3
        foot = pt(cos(a) * 0.28 * scale, sin(a) * 0.28 * scale, -0.02 * scale)
        add_cyl(bm_wood, foot, hub, 0.016 * scale, 0.013 * scale, segs=8)
    add_cyl(bm_brass, hub - frame @ Z * (0.04 * scale), hub + frame @ Z * (0.09 * scale), 0.042 * scale, 0.036 * scale, segs=14)
    # Tilted brass optical tube along local +X tilted up by elev_rad
    dir_tube = (frame @ V((cos(elev_rad), 0.0, sin(elev_rad)))).normalized()
    mount = hub + frame @ Z * (0.10 * scale)
    p_eye = mount - dir_tube * (0.34 * scale)
    p_mid = mount + dir_tube * (0.18 * scale)
    p_obj = mount + dir_tube * (0.52 * scale)
    add_cyl(bm_brass, p_eye, p_eye + dir_tube * (0.14 * scale), 0.024 * scale, 0.032 * scale, segs=14)
    add_cyl(bm_brass, p_eye + dir_tube * (0.12 * scale), p_mid, 0.038 * scale, 0.048 * scale, segs=16)
    add_cyl(bm_brass, p_mid, p_obj, 0.052 * scale, 0.062 * scale, segs=18)
    # Finder scope above main tube
    up_t = (frame @ V((-sin(elev_rad), 0.0, cos(elev_rad)))).normalized()
    f0 = mount - dir_tube * (0.18 * scale) + up_t * (0.085 * scale)
    f1 = mount + dir_tube * (0.14 * scale) + up_t * (0.085 * scale)
    add_cyl(bm_brass, f0, f1, 0.014 * scale, 0.018 * scale, segs=10)


def _tangent_frames(path, doc, offset, repair):
    """A single invalid tangent can make Assimp drop the whole mesh's normal map.

    The Blender exporter occasionally writes a zero tangent at a split corner
    with a custom normal. Reconstruct only those corners from their exported
    UVs, retaining the glTF handedness and every other byte of the mesh.
    """
    data = bytearray(path.read_bytes())
    if data[offset-4:offset] != b"BIN\x00":
        raise ValueError(f"Missing GLB binary chunk in {path.name}")

    def field(index):
        item = doc["accessors"][index]
        view = doc["bufferViews"][item["bufferView"]]
        width = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}[item["type"]]
        dtype = np.dtype({5126: "<f4", 5125: "<u4", 5123: "<u2", 5121: "u1"}[item["componentType"]])
        start = offset + view.get("byteOffset", 0) + item.get("byteOffset", 0)
        return np.ndarray((item["count"], width), dtype, data, start,
                          strides=(view.get("byteStride", width*dtype.itemsize), dtype.itemsize))

    changed = 0
    for mesh in doc["meshes"]:
        for prim in mesh["primitives"]:
            attrs = prim["attributes"]
            normal, tangent = field(attrs["NORMAL"]), field(attrs["TANGENT"])
            if not np.isfinite(normal).all() or not np.allclose(np.linalg.norm(normal, axis=1), 1, atol=.002):
                raise ValueError(f"Invalid normals on {mesh['name']}")
            if not np.isfinite(tangent).all() or not np.all(np.abs(tangent[:,3]) == 1):
                raise ValueError(f"Invalid tangent orientation on {mesh['name']}")
            xyz = tangent[:,:3]
            invalid = (np.abs(np.linalg.norm(xyz, axis=1)-1) > .002) | (np.abs((normal*xyz).sum(axis=1)) > .002)
            if not invalid.any():
                continue
            if not repair:
                raise ValueError(f"{mesh['name']} has {invalid.sum()} invalid tangent frames")
            faces = field(prim["indices"]).reshape(-1, 3)
            pos, uv = field(attrs["POSITION"]), field(attrs["TEXCOORD_0"])
            for i in np.flatnonzero(invalid):
                for a, b, c in faces[(faces == i).any(axis=1)]:
                    du, dv = uv[b]-uv[a], uv[c]-uv[a]
                    det = du[0]*dv[1]-du[1]*dv[0]
                    if abs(det) < 1e-12:
                        continue
                    direction = ((pos[b]-pos[a])*dv[1] - (pos[c]-pos[a])*du[1]) / det
                    direction -= normal[i]*np.dot(normal[i], direction)
                    length = np.linalg.norm(direction)
                    if length > 1e-8:
                        xyz[i] = direction / length
                        changed += 1
                        break
                else:
                    raise ValueError(f"{mesh['name']} vertex {i} needs a non-degenerate UV chart")
    if changed:
        path.write_bytes(data)
        print(f"[TANGENTS] {path.name}: restored {changed} split corners")


def _print_glb_stats(path: Path, repair=False):
    """Check the packaged UVs and maps, including alpha glass and small emissive props."""
    with path.open("rb") as stream:
        magic, version, size, length, tag = struct.unpack("<4sIII4s", stream.read(20))
        if (magic, version, tag) != (b"glTF", 2, b"JSON") or size != path.stat().st_size:
            raise ValueError(f"Invalid GLB 2.0 header: {path}")
        doc = json.loads(stream.read(length))
    triangles = 0
    for mesh in doc.get("meshes", []):
        for prim in mesh["primitives"]:
            missing = {"NORMAL", "TANGENT", "TEXCOORD_0"} - prim["attributes"].keys()
            if missing:
                raise ValueError(f"{path.name} / {mesh['name']} missing {sorted(missing)}")
            index = prim.get("indices", prim["attributes"]["POSITION"])
            count = doc["accessors"][index]["count"]
            mode = prim.get("mode", 4)
            if mode == 4:  # TRIANGLES
                triangles += count // 3
            elif mode in (5, 6):  # TRIANGLE_STRIP / TRIANGLE_FAN
                triangles += max(0, count - 2)
    materials = doc.get("materials", [])
    for mat in materials:
        pbr = mat["pbrMetallicRoughness"]
        label = f"{path.name} / {mat['name']}"
        required = ["baseColorTexture", "metallicRoughnessTexture", "normalTexture", "occlusionTexture"]
        if any(mat.get("emissiveFactor", ())):
            required.append("emissiveTexture")
        for channel in required:
            binding = pbr.get(channel) or mat.get(channel)
            if not binding:
                raise ValueError(f"{label} has no baked {channel}")
            image = doc["images"][doc["textures"][binding["index"]]["source"]]
            if "bufferView" not in image:
                raise ValueError(f"{label} {channel} is not embedded")
            if channel in ("normalTexture", "metallicRoughnessTexture") and image["mimeType"] != "image/png":
                raise ValueError(f"{label} {channel} must use lossless PNG")
        if mat["occlusionTexture"]["index"] != pbr["metallicRoughnessTexture"]["index"]:
            raise ValueError(f"{label} needs a single packed ORM map")
    _tangent_frames(path, doc, 28+length, repair)
    print(f"[GLB] {path.name} triangles={triangles} materials={len(materials)} "
          f"images={len(doc.get('images', []))} baked PBR verified")


def export_glb(name: str):
    """Pack textures, save .blend cache, and export shipping Y-up GLB."""
    ensure_dirs()
    bpy.ops.file.pack_all()
    bpy.ops.wm.save_as_mainfile(filepath=str(CACHE / f"{name}.blend"), compress=True)
    glb_path = WORLDS_ASSETS / f"{name}.glb"
    bpy.ops.export_scene.gltf(
        filepath=str(glb_path),
        export_format="GLB",
        export_yup=True,
        export_cameras=False,
        export_lights=False,
        export_animations=False,
        export_tangents=True,
        export_image_format="AUTO",
    )
    print(f"[EXPORT] {glb_path.name}: {glb_path.stat().st_size / (1024 * 1024):.2f} MB")
    _print_glb_stats(glb_path, repair=True)


def render_dual_preview(
    name: str,
    sphere_cam: tuple[tuple, tuple, float],
    surface_cam: tuple[tuple, tuple, float],
    sun_key: tuple[tuple, tuple, float, tuple, float] = ((-5.5, -3.5, 3.2), (0, 0, 0.2), 2100.0, (1.0, 0.74, 0.44), 2.8),
    sky_rim: tuple[tuple, tuple, float, tuple, float] = ((4.8, 4.2, 2.2), (0, 0, 0.1), 420.0, (0.34, 0.62, 1.0), 3.2),
    extra_lights: list[tuple] = (),
    samples: int = 16,
    world_color: tuple[float, float, float] = (0.008, 0.014, 0.032),
    extra_cams: list[tuple[str, tuple, tuple, float]] = (),
):
    """Re-import the shipping GLB and render sphere, surface and optional named detail views."""
    ensure_dirs()
    glb_path = WORLDS_ASSETS / f"{name}.glb"
    _print_glb_stats(glb_path)
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(glb_path))
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.samples = samples
    scene.cycles.max_bounces = 4
    scene.cycles.use_denoising = True
    scene.render.resolution_x = 1024
    scene.render.resolution_y = 640
    scene.render.image_settings.file_format = "PNG"
    scene.world = bpy.data.worlds.new("Space")
    scene.world.use_nodes = True
    bg = scene.world.node_tree.nodes.get("Background")
    if bg is not None:
        bg.inputs["Color"].default_value = (*world_color, 1.0)
        bg.inputs["Strength"].default_value = 1.0
    scene.view_settings.view_transform = "AgX"

    def point_at(ob, p, q):
        ob.location = V(p)
        ob.rotation_euler = (V(q) - ob.location).to_track_quat("-Z", "Y").to_euler()

    def add_light(lname, pos, tgt, power, color, size):
        data = bpy.data.lights.new(lname, type="AREA")
        data.energy, data.color, data.size = power, color, size
        ob = bpy.data.objects.new(lname, data)
        scene.collection.objects.link(ob)
        point_at(ob, pos, tgt)

    add_light("SunKey", *sun_key)
    add_light("SkyRim", *sky_rim)
    for idx, spec in enumerate(extra_lights):
        add_light(f"Extra{idx}", *spec)

    cam = bpy.data.objects.new("Cam", bpy.data.cameras.new("Lens"))
    scene.collection.objects.link(cam)
    scene.camera = cam
    cam.data.clip_start = 0.01

    for suffix, pos, tgt, lens in [("sphere", *sphere_cam), ("surface", *surface_cam), *extra_cams]:
        cam.data.lens = lens
        point_at(cam, pos, tgt)
        out = LOOKDEV / f"{name}_{suffix}.png"
        scene.render.filepath = str(out)
        bpy.ops.render.render(write_still=True)
        print(f"[PREVIEW] {out}")
