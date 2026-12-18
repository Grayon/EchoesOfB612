"""Offline surface baking and astronomical textures. Only Blender and NumPy are required."""
from pathlib import Path
from struct import pack
from zlib import compress, crc32

import bpy
import numpy as np

ROOT = Path(__file__).resolve().parents[2]
CACHE = ROOT / "app/build/lookdev"
ASSETS = ROOT / "app/src/main/assets/sahara"
CACHE.mkdir(parents=True, exist_ok=True)
ASSETS.mkdir(parents=True, exist_ok=True)


def png(path, values):
    """Write RGB bytes directly. In particular, never colour-manage the data maps."""
    h, w, _ = values.shape
    rgb = np.clip(values, 0, 255).astype(np.uint8)

    def chunk(tag, data):
        return pack(">I", len(data)) + tag + data + pack(">I", crc32(tag + data))

    scanlines = b"".join(b"\x00" + v.tobytes() for v in rgb)
    path.write_bytes(b"\x89PNG\r\n\x1a\n" +
                     chunk(b"IHDR", pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) +
                     chunk(b"IDAT", compress(scanlines, 9)) + chunk(b"IEND", b""))


def jpeg(path, rgb, quality):
    """Blender's JPEG writer expects bottom-up pixels. Input is already sRGB."""
    h, w, _ = rgb.shape
    image = bpy.data.images.new(path.stem, width=w, height=h, alpha=False, float_buffer=True)
    scene = bpy.data.scenes.new("JPEG")
    scene.view_settings.view_transform = 'Raw'
    fmt = scene.render.image_settings
    fmt.file_format, fmt.color_mode, fmt.quality = 'JPEG', 'RGB', quality
    scene.render.dither_intensity = 0
    pixels = np.ones((h, w, 4), dtype='f')
    pixels[:, :, :3] = np.clip(rgb[::-1], 0, 255) / 255
    image.pixels.foreach_set(pixels.ravel())
    image.save_render(str(path), scene=scene)
    bpy.data.images.remove(image)
    bpy.data.scenes.remove(scene)


def field(size, width=None):
    w = width or size
    u, v = np.meshgrid((np.arange(w, dtype='f')+.5)/w, (np.arange(size, dtype='f')+.5)/size)
    return u, v


def sat(x):
    return np.clip(x, 0, 1)


def noise(u, v, n, m=None):
    m = m or n
    grid = rng.uniform(-1, 1, (m, n)).astype('f')
    x, y = u*n, v*m
    i, j = np.floor(x).astype('i'), np.floor(y).astype('i')
    x, y = x-i.astype('f'), y-j.astype('f')
    a, b = x*x*(3-2*x), y*y*(3-2*y)
    def row(k):
        return grid[k % m, i % n]*(1-a) + grid[k % m, (i+1) % n]*a
    return (1-b)*row(j) + b*row(j+1)


def fbm(x, y, n, octaves=5, persistence=.61):
    return sum(noise(x, y, n << i)*persistence**i for i in range(octaves))


# sRGB albedo, perceptual roughness, metallic
FINISH = [
    ("cedar", (154, 93, 54), .59, .0), ("walnut", (111, 60, 36), .53, .0),
    ("brass", (191, 143, 87), .32, .87), ("aluminium", (170, 179, 184), .31, .83),
    ("charcoal", (61, 65, 72), .45, .70), ("iron", (84, 93, 101), .39, .77),
    ("leather", (131, 62, 36), .51, .0), ("rubber", (26, 28, 32), .77, .0),
    ("ivory", (228, 208, 166), .41, .15), ("oxide", (169, 61, 30), .48, .25),
    ("teal", (45, 89, 94), .47, .41), ("copper", (154, 90, 61), .37, .81),
    ("sand", (218, 159, 100), .88, .0), ("stone", (157, 90, 57), .85, .0),
    ("graphite", (24, 30, 38), .36, .53), ("canvas", (167, 135, 93), .78, .0),
]
INDEX = {k: i for i, (k, *_) in enumerate(FINISH)}
LENSES = {"lamplight": (255,192,105), "ice": (93,223,240),
          "ember": (255,108,49), "CanopyGlass": (90,120,140)}


def bake_lenses():
    """A separate optical sheet keeps the control lights sharp at low mips.
    Linear ORM and tangent normals are never encoded as display colours.
    """
    dim = 128
    x, y = field(dim)
    base, emit, finish, normal = [np.zeros((2*dim,2*dim,3), dtype=np.uint8) for _ in range(4)]
    for i, (name, color) in enumerate(LENSES.items()):
        glass = name == "CanopyGlass"
        tile = np.s_[i//2*dim:(i//2+1)*dim, i%2*dim:(i%2+1)*dim, :]
        flute = np.cos(2*np.pi*18*y)*np.sin(np.pi*x)**2
        fringe = sat(1-3.1*((x-.5)**2+(y-.5)**2))
        brightness = .94+.045*fringe+.012*flute
        base[tile] = brightness[...,None]*np.array(color)
        if not glass:
            emit[tile] = (.85+.13*fringe+.017*flute)[...,None]*np.array(color)
        finish[tile] = np.dstack((np.full_like(x,253), (16 if glass else 86)+np.rint(flute*3),
                                  np.full_like(x,15 if glass else 22)))
        normal[tile] = np.dstack((np.full_like(x,128), 128+np.rint(flute*(1 if glass else 7)),
                                  np.full_like(x,255)))
    for name, data in (("LensColor",base), ("Illumination",emit), ("LensSurface",finish), ("LensDetail",normal)):
        png(CACHE/f"{name}.png", data)


def bake_finishes():
    global rng
    rng = np.random.default_rng(612)
    dim = 512
    albedo, packed, normal = [np.empty((4*dim, 4*dim, 3), dtype=np.uint8) for _ in range(3)]
    u, v = field(dim)
    for i, (name, base, rough, metal) in enumerate(FINISH):
        n = fbm(u, v, 4, 6)
        grain = noise(u, v, 238)
        pits = sat((noise(u, v, 87) - .67)*3.5)
        brush = noise(u, v, 4, 248)
        wear = sat((fbm(u, v, 9) + grain*.17 - .62)*2)
        height = .11*n + .016*grain - .085*pits
        tint = 1 + .09*n + .063*grain - .28*pits
        ao = 1 - .17*pits
        rough += .055*n
        if name in ("walnut", "cedar"):
            bend = .013*fbm(u, v, 3) + .017*np.sin(u*9+v*5)
            warped = v + bend + .003*noise(u, v, 25, 135)
            pores = noise(u, warped, 6, 165)
            growth = .5 + .5*np.sin(175*warped + 4*noise(u, v, 5))
            seam = sat(1-(np.minimum(v, 1-v)-.012)*160)
            tint += .22*pores + .13*noise(u, warped, 3, 37) - .26*growth**5 - .5*seam
            height += .055*pores - .12*growth**4 - .5*seam
            ao -= .6*seam
        elif name == "leather":
            crease = np.exp(-abs(fbm(u+.018*n, v, 12, 3))*17)
            hide = abs(noise(u, v, 102))
            height += .155*hide - .09*crease
            tint += .14*grain - .25*hide + .12*wear - .18*crease
            ao -= .18*crease
            rough += .08*hide - .09*wear
        elif name == "sand":
            phase = 176*v + 5*np.sin(12*u+v*8) + 1.08*fbm(u, v, 5, 3)
            wave = np.sin(phase) + .21*np.sin(2*phase+.6)
            height = .25*wave + .04*grain + .067*n
            tint = 1+.042*n+.031*wave+.052*grain
            ao = 1-.023*(1-wave)
        elif name == "stone":
            bed = (.5 + .5*np.sin(v*84 + n*3))**6
            height += .22*fbm(u, v, 14) - .29*bed
            tint += .16*n + .13*grain - .2*bed
            ao -= .25*bed
        elif name in ("canvas", "rubber"):
            tint += .12*grain
            height += .03*grain
        else:
            scratches = sat((noise(u, v+.19*u, 9, 427)-.80)*9)
            if name in ("brass", "copper"):
                hammer = abs(fbm(u, v, 47, 3))
                height += .115*hammer
                tint += .06*hammer
            height += .024*brush - .11*scratches
            tint += .104*brush + .33*scratches
            rough += .032*brush - .16*scratches

        color = np.array(base)*tint[:, :, None]
        if name in ("brass", "copper", "iron", "charcoal"):
            # Local oxidation eats the metal finish. Cut and rolled edges pick up highlights.
            copper = name in ("brass", "copper")
            streak = noise(u, v, 92, 5)
            oxide = sat((n + .23*streak + .22*grain - (.76 if copper else .90))*1.22)
            margin = np.minimum(np.minimum(u, 1-u), np.minimum(v, 1-v))
            edge = sat((.045-margin)*30 + .45*grain)*(.32+.55*wear)
            color = color*(1-oxide[:, :, None]) + oxide[:, :, None]*np.array(
                (57, 92, 78) if copper else (111, 66, 45))
            color += edge[:, :, None]*np.array([94, 86, 74])
            rough += .28*oxide - .18*edge
            metal -= .64*oxide
            ao -= .13*oxide
        elif name in ("oxide", "ivory", "teal"):
            chips = sat((wear + .25*grain - .97)*6.4)[:, :, None]
            color = color*(1-chips) + chips*np.array([82, 74, 60])

        # Quantise slopes before normalisation. Flat areas share exact bytes, retaining
        # lossless PNG storage for both linear maps on the mobile GPU.
        dy, dx = np.gradient(height)
        dx, dy = [np.rint(a*24)/24 for a in (dx, dy)]
        vec = np.dstack((-dx, dy, np.ones_like(u)))
        vec /= np.linalg.norm(vec, axis=2, keepdims=True)
        tile = np.s_[i//4*dim:(i//4+1)*dim, i%4*dim:(i%4+1)*dim, :]
        albedo[tile] = np.clip(color, 0, 255)
        packed[tile] = np.rint(np.dstack((np.rint(sat(ao)*15)/15,
            np.rint(sat(rough)*32)/32, np.rint(sat(metal+0*u)*16)/16))*255)
        normal[tile] = np.rint((vec*.5+.5)*255)
    jpeg(CACHE/"Livery.jpg", albedo, 92)
    png(CACHE/"Finish.png", packed)
    png(CACHE/"Detail.png", normal)


def photosphere():
    """Magnetic streamers, granulation, active-region fans and sheared prominences."""
    global rng
    rng = np.random.default_rng(4412)
    u, v = field(1536)
    x, y = (u-.5)*3.8, (v-.5)*3.8
    r = np.hypot(x, y)
    a = np.arctan2(y, x)/(2*np.pi)
    mu = np.sqrt(sat(1-r*r))
    n, m = fbm(x, y, 4, 6), fbm(y, -x, 6, 5)
    sx, sy = x/(1+.47*mu)+.035*n, y/(1+.47*mu)+.034*m
    p = fbm(sx, sy, 20, 5)
    granules = abs(fbm(sx, sy, 107, 3))
    lace = np.exp(-abs(fbm(sx+.006*p, sy, 38, 4))*4)
    flux = sat(.39 + .19*n + .22*p + .24*lace + .21*granules)
    disc = np.dstack((184+95*flux+27*mu, 41+117*flux+37*mu, 5+53*flux**2+9*mu))
    # Ribbon-like coronal fans, brightest where opposing field lines meet.
    for fx, fy, size, twist in [(-.34,-.31,.24,1.1),(.37,-.38,.14,-.7),
                                (.21,.38,.28,-1.3),(-.65,.30,.115,.6),(.71,.08,.105,1.2)]:
        dx, dy = x-fx+.008*m, y-fy+.008*p
        d = np.hypot(dx, dy)/size
        angle = np.arctan2(dy, dx) + d*twist*.67 + .17*n + .037*p
        ribbon = np.sin(9*angle + 2.7*np.sin(3*angle+twist) + .52*m)
        ray = np.exp(-abs(ribbon)*4) * sat(.68+.53*p+.35*n)
        fan = np.exp(-d*1.9)*(.31 + 1.68*ray + .54*lace) + np.exp(-d*d*59)*(1.25+.66*p)
        disc += fan[:, :, None]*np.array([101, 142, 131])

    d = np.maximum(0, r-1)
    fans = sat(.55 + .42*fbm(a+.025*d, .1*d, 17, 5))
    rays = sat(.45 + .41*noise(a+.06*d*n, .01*d, 480, 6))
    mist = np.exp(-d*9)*(.21+.44*fans+.24*rays) + np.exp(-d*3.5)*.35
    mist *= sat((1.88-r)*2.7)
    glow = mist[:, :, None]*np.array([255, 90, 19])
    fringe = np.exp(-abs(r-1+.004*p)*46)*(.85+.37*p+.4*rays)
    glow += fringe[:, :, None]*np.array([255, 185, 86])
    disc += fringe[:, :, None]*np.array([66, 95, 52])
    # A changing tangential shear, multiple strands and a low footpoint give
    # each arch an individual asymmetric shape. Evaluate only nearby pixels.
    for t, w, h, lean in [(-2.86,.17,.089,.82),(-2.15,.14,.19,-.46),
                          (-.85,.116,.09,.53),(-.31,.16,.135,-.55),
                          (.57,.23,.23,.65),(1.34,.145,.07,-.64),(2.42,.19,.105,.47)]:
        patch = (abs(x-np.cos(t)) < .54) & (abs(y-np.sin(t)) < .54)
        along = y[patch]*np.cos(t)-x[patch]*np.sin(t)
        high = x[patch]*np.cos(t)+y[patch]*np.sin(t)-.953
        dist = high + .006*p[patch] + .009*m[patch]
        strand = np.zeros_like(dist)
        for k in range(6):
            bend = along - high*(lean+.18*np.sin(k)) - .008*n[patch]
            radial = np.hypot(bend/(w*(1-k*.047)), dist/(h+.043-k*.007))
            strand += np.exp(-abs(radial-1)*(39+9*k))*(1-.108*k)
        strand *= sat(.49+.35*p[patch]+.25*n[patch]+.22*m[patch])
        glow[patch] += strand[:, None]*np.array([253, 138, 44])
        disc[patch] += (strand*sat((high+.038)*12))[:, None]*np.array([56, 96, 69])
    mask = sat((1.002-r+.002*p)*230)[:, :, None]
    png(ASSETS/"sol.png", disc*mask + glow*(1-mask))


def skybox():
    """Diffuse galactic light only. SolarSystemScene draws the stars in 3D."""
    global rng
    rng = np.random.default_rng(61344)
    h, w = 1024, 2048
    u, v = field(h, w)
    lon, lat = (u-.5)*np.pi*2, (.5-v)*np.pi
    pole = np.cos(lat)
    plane = np.sin(lat)*.83 + pole*np.sin(lon+.52)*.558
    gas = fbm(u, v*.5, 12, 7)
    dust = fbm(u+.008*gas, v*.5+.014*gas, 26, 6)
    clouds = fbm(u+.012*dust, v*.5, 8, 7)
    b = plane + .047*gas + .022*dust
    band = np.exp(-(b/.24)**2)
    core = np.exp(-((b+.026)/.083)**2)
    lane = np.exp(-((b+.033*clouds+.016*dust)/.042)**2)*sat(.52+.43*dust+.31*gas)
    lane += .25*np.exp(-((b+.08+.066*clouds)/.044)**2)
    warp = sat(.48+.36*gas+.24*dust)
    blue = sat(.44+.45*clouds+.31*np.cos(lon*3))
    milky = (.16+.92*warp)*(.67+.32*np.cos(lon+.9))*(1-.78*lane)
    haze = np.exp(-((plane+.025*gas)/.36)**2)
    rgb = np.empty((h, w, 3), dtype='f')
    rgb[:] = ((.48+.32*gas)*pole)[:, :, None]*np.array([4, 6, 12])
    rgb += (haze*(.55+.25*clouds))[:, :, None]*np.array([6, 9, 19])
    rgb += (band*milky)[:, :, None]*np.array([42, 38, 37])
    rgb += ((core+.32*band)*blue*milky)[:, :, None]*np.array([25, 53, 96])
    rgb += ((core+.12*band)*(1-blue)*milky)[:, :, None]*np.array([110, 74, 35])

    # Fade all longitude-dependent detail to a constant before the UVs converge.
    fade = sat((pole-.12)/.62)
    fade = fade*fade*(3-2*fade)
    rgb *= fade[:, :, None]
    # Soften sub-texel filaments across the wrap as well as inside the panorama.
    for axis in (1, 0):
        for _ in range(3):
            rgb = .5*rgb + .25*(np.roll(rgb, 1, axis) + np.roll(rgb, -1, axis))
    # Bounded monochrome dither breaks up dark gradients without adding points.
    rgb += (rng.uniform(-1, 1, (h, w))*fade)[:, :, None]
    rgb += [5, 8, 18]
    jpeg(ASSETS/"skybox.jpg", rgb, 100)


if __name__ == "__main__":
    bake_finishes()
    photosphere()
    skybox()
