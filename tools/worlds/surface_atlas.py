"""Bake compact radial collision maps from the actual, final glTF meshes.

Blender -b --python-exit-code 1 --python tools/worlds/surface_atlas.py
Re-run after exporting planets. Terrain excludes structures, trees and orbital
debris. The flat home pier and the station's separate deck have analytic bounds.
"""
from hashlib import sha256
from math import cos, pi, sin
from pathlib import Path
from struct import pack

import bpy
from mathutils import Vector
from mathutils.bvhtree import BVHTree

WORLDS = Path(__file__).resolve().parents[2] / "app/src/main/assets/worlds"
TERRAIN = {
    "Home": "SaharaBody", "Rose": "RoseBody", "Twilight": "TwilightBody",
    "Ring": "RingPlanetBody", "Well": "WellBody", "Ridge": "RidgeBody", "Shadow": "B-613",
}
WIDTH, HEIGHT = 384, 193


def bake(path, name):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=str(path))
    obj = bpy.data.objects[name]
    tree = BVHTree.FromPolygons([obj.matrix_world @ v.co for v in obj.data.vertices],
                                 [f.vertices[:] for f in obj.data.polygons])
    data, holes = [], 0
    for j in range(HEIGHT):
        polar = pi * j / (HEIGHT - 1)
        for i in range(WIDTH):
            azimuth = 2 * pi * i / WIDTH
            # Sample in glTF (+Y up), imported to Blender (+Z up).
            d = Vector((sin(polar) * cos(azimuth), -sin(polar) * sin(azimuth), cos(polar)))
            point = tree.ray_cast(d * 3, -d, 3.0)[0]
            if point is None:
                # Rays exactly on a polar vertex can miss due to float precision.
                q = (d + Vector((.00001, -.00001, .00001))).normalized()
                point = tree.ray_cast(q * 3, -q, 3.0)[0]
                holes += 1
            assert point is not None, (name, i, j)
            data.append(round(point.length * 10000))
    print(f"{name} {min(data)/10000:.4f}..{max(data)/10000:.4f} R, north={data[0]/10000}, retries={holes}", flush=True)
    assert 0 < min(data) and max(data) < 30000
    return pack(f">{len(data)}H", *data)


if __name__ == "__main__":
    atlas = bytearray(pack(">4sHHB", b"B612", WIDTH, HEIGHT, len(TERRAIN)))
    for key, mesh in TERRAIN.items():
        path = WORLDS / f"Planet{key}.glb"
        label = f"planet_{key.lower()}".encode()
        atlas += pack(">H", len(label)) + label + sha256(path.read_bytes()).digest() + bake(path, mesh)
    (WORLDS / "surfaces.bin").write_bytes(atlas)
    print(f"Wrote {len(atlas):,} bytes")
