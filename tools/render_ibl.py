"""Bake the 512 x 256 sRGB space IBL with Blender's bundled NumPy and JPEG codec.

Run with Blender -b --python-exit-code 1 --python tools/render_ibl.py

For ImageBasedLightComponent.rotation, the unrotated map uses Filament/glTF
right-handed Y-up directions. Pixel centres in the top-down JPEG are
u = (x + 0.5) / 512 (left to right), v = (y + 0.5) / 256 (top to bottom).
Longitude (u - 0.5) * 2*pi runs from -pi to +pi. Latitude (0.5 - v) * pi
runs from +pi/2 to -pi/2. The unit direction is
    dx = cos(lat) * sin(lon)
    dy = sin(lat)
    dz = -cos(lat) * cos(lon)

At v=0.5, u=0.5 faces -Z (solar key), u=0.75 faces +X, u=0 or 1 faces
+Z (anti-solar indigo), and u=0.25 faces -X. The zenith at v=0 is +Y
and the nadir at v=1 is -Y. Rotate the local -Z axis toward the sun.
"""
from pathlib import Path

import bpy
import numpy as np


WIDTH, HEIGHT = 512, 256
OUTPUT = Path(__file__).resolve().parents[1] / "app/src/main/assets/sahara/space_ibl.jpg"


def space_light():
    u = (np.arange(WIDTH) + 0.5) / WIDTH
    v = (np.arange(HEIGHT)[:, None] + 0.5) / HEIGHT
    lon = (u - 0.5) * 2 * np.pi
    lat = (0.5 - v) * np.pi
    dx = np.cos(lat) * np.sin(lon)
    dy = np.sin(lat)
    dz = -np.cos(lat) * np.cos(lon)

    # Work in sRGB code values. All angular weights depend only on direction,
    # so there is no longitude cut or special-case pole in the light field.
    floor = np.array([30, 38, 56])
    indigo = np.maximum(dz, 0) ** 3
    rgb = floor + indigo[..., None] * (np.array([48, 66, 102]) - floor)

    # Signed distance to a tilted plane through the sphere's centre.
    normal = np.array([0.20, 0.84, 0.50])
    nx, ny, nz = normal / np.linalg.norm(normal)
    dust = np.exp(-0.5 * ((nx*dx + ny*dy + nz*dz) / 0.145) ** 2)
    rgb += dust[..., None] * [14, 16, 22]

    # Cosine-power hemisphere, aureole and soft core, all centred on -Z.
    mu = np.maximum(-dz, 0)
    key = 0.28 * mu**3 + 0.38 * mu**12 + 0.34 * mu**64
    rgb += key[..., None] * (np.array([242, 226, 204]) - rgb)

    # One zero-mean triangular sample per pixel, shared by RGB to avoid
    # coloured speckle. Its full support is +/-0.6 of one 8-bit step.
    rng = np.random.default_rng(612)
    dither = rng.triangular(-0.6, 0, 0.6, (HEIGHT, WIDTH, 1))
    # Mirror just the noise in the two JPEG blocks that meet at the wrap.
    dither[:, -8:] = dither[:, :8][:, ::-1]
    # Ease in from zero over three JPEG blocks so quantization of nearby
    # samples cannot introduce longitude variation in the polar rows.
    row = np.arange(HEIGHT)[:, None, None]
    t = np.minimum(1.0, np.minimum(row, HEIGHT - 1 - row) / 24)
    dither *= t*t*(3 - 2*t)
    return np.rint(rgb + dither).clip(0, 255).astype(np.uint8)


def save_jpeg(rgb):
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    image = bpy.data.images.new(OUTPUT.name, width=WIDTH, height=HEIGHT,
                                alpha=False, float_buffer=False)
    try:
        # Blender's byte buffer starts at the bottom. Image.save preserves
        # the encoded sRGB values without applying the scene view transform.
        rgba = np.ones((HEIGHT, WIDTH, 4), dtype=np.float32)
        rgba[..., :3] = rgb[::-1] / 255.0
        image.pixels.foreach_set(rgba.ravel())
        image.file_format = "JPEG"
        image.filepath_raw = str(OUTPUT)
        image.save(quality=96)
    finally:
        bpy.data.images.remove(image)


def verify_jpeg():
    """Measure the decoded file, including JPEG quantization and colour conversion."""
    image = bpy.data.images.load(str(OUTPUT), check_existing=False)
    try:
        assert tuple(image.size) == (WIDTH, HEIGHT)
        assert image.file_format == "JPEG" and image.colorspace_settings.name == "sRGB"
        rgba = np.empty((HEIGHT, WIDTH, 4), dtype=np.float32)
        image.pixels.foreach_get(rgba.ravel())
        rgb = np.rint(rgba[::-1, :, :3] * 255).astype(np.int16)
    finally:
        bpy.data.images.remove(image)

    y, x = np.unravel_index(rgb[..., 0].argmax(), (HEIGHT, WIDTH))
    u, v = (x + 0.5) / WIDTH, (y + 0.5) / HEIGHT
    anti = rgb[HEIGHT//2, 0]
    floor = rgb.min(axis=(0, 1))
    poles = rgb[[0, -1]]
    spread = np.ptp(poles, axis=1)
    seam = np.abs(rgb[:, 0] - rgb[:, -1]).max(axis=0)
    print(f"{OUTPUT.name} {WIDTH}x{HEIGHT} RGB sRGB JPEG, {OUTPUT.stat().st_size} bytes")
    print(f"Peak {rgb[y, x].tolist()} at ({x}, {y}), u={u:.9f} v={v:.9f}")
    print(f"Anti-solar {anti.tolist()}, floor {floor.tolist()}, zenith/nadir {poles[:, WIDTH//2].tolist()}")
    print(f"Max seam delta {seam.tolist()}, pole row spreads {spread.tolist()}")
    assert rgb[y, x, 0] == rgb.max() and (np.abs(rgb[y, x] - [242, 226, 204]) <= 3).all()
    assert abs(u - 0.5) < 0.01 and abs(v - 0.5) < 0.02
    assert (np.abs(anti - [48, 66, 102]) <= 3).all()
    assert (np.abs(floor - [30, 38, 56]) <= 3).all()
    assert (np.abs(poles - [30, 38, 56]) <= 2).all()
    assert seam.max() <= 2 and spread.max() == 0


if __name__ == "__main__":
    save_jpeg(space_light())
    verify_jpeg()
