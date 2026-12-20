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
    ("cedar", (162, 95, 52), .62, .0), ("walnut", (106, 55, 31), .50, .0),
    ("brass", (206, 152, 84), .27, .91), ("aluminium", (176, 185, 192), .29, .86),
    ("charcoal", (56, 61, 70), .44, .74), ("iron", (82, 91, 102), .37, .82),
    ("leather", (138, 60, 32), .48, .0), ("rubber", (24, 26, 30), .79, .0),
    ("ivory", (232, 211, 168), .40, .16), ("oxide", (178, 60, 28), .46, .28),
    ("teal", (42, 92, 98), .44, .45), ("copper", (172, 95, 60), .31, .87),
    ("sand", (222, 161, 98), .88, .0), ("stone", (158, 89, 55), .85, .0),
    ("graphite", (26, 32, 42), .33, .58), ("canvas", (170, 137, 94), .79, .0),
]
INDEX = {k: i for i, (k, *_) in enumerate(FINISH)}
LENSES = {"lamplight": (255,198,108), "ice": (92,228,248),
          "ember": (255,112,46), "CanopyGlass": (115,152,178)}
LENS_CORES = {"lamplight": (255,242,196), "ice": (218,252,255), "ember": (255,208,118)}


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
        r2 = (x-.5)**2 + (y-.5)**2
        fringe = sat(1-3.1*r2)
        core = np.exp(-6.5*r2)
        if glass:
            # Clear optical center with subtle sapphire-tinted rim sheen.
            sheen = .86 + .14*(1-fringe) + .012*flute
            base[tile] = np.clip(sheen[...,None]*np.array(color), 0, 255)
        else:
            brightness = .84 + .16*fringe + .022*flute
            c_arr = np.array(color, dtype='f')
            c_core = np.array(LENS_CORES[name], dtype='f')
            base[tile] = np.clip(brightness[...,None]*c_arr + (.18*core)[...,None]*(c_core - c_arr), 0, 255)
            glow = (.72 + .28*fringe + .028*flute)[...,None]*c_arr + (.36*core)[...,None]*(c_core - c_arr)
            emit[tile] = np.clip(glow, 0, 255)
        finish[tile] = np.dstack((np.full_like(x,253), (10 if glass else 58)+np.rint(flute*3),
                                  np.full_like(x,24 if glass else 18)))
        normal[tile] = np.dstack((np.full_like(x,128), 128+np.rint(flute*(1 if glass else 8)),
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
        pits = sat((noise(u, v, 87) - .66)*3.6)
        brush = noise(u, v, 4, 248)
        wear = sat((fbm(u, v, 9) + grain*.17 - .60)*2.1)
        height = .115*n + .016*grain - .09*pits
        tint = 1 + .10*n + .068*grain - .31*pits
        ao = 1 - .24*pits
        rough = rough + .075*n
        if name in ("walnut", "cedar"):
            bend = .013*fbm(u, v, 3) + .017*np.sin(u*9+v*5)
            warped = v + bend + .003*noise(u, v, 25, 135)
            pores = noise(u, warped, 6, 165)
            growth = .5 + .5*np.sin(175*warped + 4*noise(u, v, 5))
            seam = sat(1-(np.minimum(v, 1-v)-.012)*160)
            tint += .24*pores + .14*noise(u, warped, 3, 37) - .29*growth**5 - .56*seam
            height += .058*pores - .128*growth**4 - .54*seam
            ao -= .72*seam + .08*growth**4
            rough += .09*growth**4 - .06*wear
        elif name == "leather":
            crease = np.exp(-abs(fbm(u+.018*n, v, 12, 3))*17)
            hide = abs(noise(u, v, 102))
            height += .165*hide - .105*crease
            tint += .15*grain - .28*hide + .18*wear - .24*crease
            ao -= .28*crease
            rough += .09*hide + .09*crease - .14*wear
        elif name == "sand":
            phase = 176*v + 5*np.sin(12*u+v*8) + 1.08*fbm(u, v, 5, 3)
            wave = np.sin(phase) + .21*np.sin(2*phase+.6)
            height = .255*wave + .04*grain + .068*n
            tint = 1+.048*n+.038*wave+.056*grain
            ao = 1-.035*(1-wave)
        elif name == "stone":
            bed = (.5 + .5*np.sin(v*84 + n*3))**6
            height += .23*fbm(u, v, 14) - .31*bed
            tint += .18*n + .14*grain - .24*bed
            ao -= .32*bed
            rough += .07*bed
        elif name in ("canvas", "rubber"):
            tint += .13*grain
            height += .03*grain
        else:
            scratches = sat((noise(u, v+.19*u, 9, 427)-.79)*9.2)
            if name in ("brass", "copper"):
                hammer = abs(fbm(u, v, 47, 3))
                height += .125*hammer
                tint += .08*hammer
            height += .028*brush - .12*scratches
            tint += .125*brush + .38*scratches
            rough += .052*brush - .19*scratches

        color = np.array(base)*tint[:, :, None]
        if name in ("brass", "copper", "iron", "charcoal"):
            # Local oxidation eats the metal finish. Cut and rolled edges pick up highlights.
            copper = name in ("brass", "copper")
            streak = noise(u, v, 92, 5)
            oxide = sat((n + .24*streak + .16*grain - (.72 if copper else .86))*1.30)
            margin = np.minimum(np.minimum(u, 1-u), np.minimum(v, 1-v))
            edge = sat((.050-margin)*32 + .42*grain)*(.38+.58*wear)
            color = color*(1-oxide[:, :, None]) + oxide[:, :, None]*np.array(
                (48, 96, 82) if copper else (118, 62, 38))
            color += edge[:, :, None]*np.array([115, 104, 86])
            rough += .34*oxide - .21*edge
            metal = sat(metal - .70*oxide + .15*edge)
            ao -= .22*oxide
        elif name in ("oxide", "ivory", "teal"):
            chips = sat((wear + .25*grain - .96)*6.4)
            color = color*(1-chips[:, :, None]) + chips[:, :, None]*np.array([86, 78, 66])
            rough -= .14*chips
            metal = sat(metal + .42*chips)
            ao -= .12*chips

        ao = np.clip(ao, .24, 1.0)
        # Bake a restrained crevice AO factor into albedo so riveted joints stay sculpted.
        color *= (.86 + .14*ao)[:, :, None]
        rough = np.clip(rough, .10, .97)

        # Quantise slopes before normalisation. Flat areas share exact bytes, retaining
        # lossless PNG storage for both linear maps on the mobile GPU.
        dy, dx = np.gradient(height)
        dx, dy = [np.rint(a*22)/22 for a in (dx, dy)]
        vec = np.dstack((-dx, dy, np.ones_like(u)))
        vec /= np.linalg.norm(vec, axis=2, keepdims=True)
        tile = np.s_[i//4*dim:(i//4+1)*dim, i%4*dim:(i%4+1)*dim, :]
        albedo[tile] = np.clip(color, 0, 255)
        packed[tile] = np.rint(np.dstack((np.rint(sat(ao)*14)/14,
            np.rint(sat(rough)*24)/24, np.rint(sat(metal+0*u)*14)/14))*255)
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
    limb = mu**.58
    n, m = fbm(x, y, 4, 6), fbm(y, -x, 6, 5)
    sx, sy = x/(1+.47*mu)+.035*n, y/(1+.47*mu)+.034*m
    p = fbm(sx, sy, 20, 5)
    granules = abs(fbm(sx, sy, 107, 3))
    cells = sat(1 - abs(fbm(sx+.003*m, sy-.003*n, 148, 3))*1.9)
    lace = np.exp(-abs(fbm(sx+.006*p, sy, 38, 4))*4.5)
    flux = sat(.28 + .18*n + .24*p + .26*lace + .18*granules + .20*cells)
    # Photospheric limb darkening: incandescent gold center to fiery crimson limb.
    disc = np.dstack((
        172 + 86*flux + 38*limb,
        24 + 132*flux**1.15 + 54*limb + 24*(flux*limb)**2,
        2 + 48*flux**2.2 + 26*(flux*limb)**2.4,
    ))
    # Ribbon-like coronal fans, brightest where opposing field lines meet.
    for fx, fy, size, twist in [(-.34,-.31,.24,1.1),(.37,-.38,.14,-.7),
                                (.21,.38,.28,-1.3),(-.65,.30,.115,.6),(.71,.08,.105,1.2)]:
        dx, dy = x-fx+.008*m, y-fy+.008*p
        d = np.hypot(dx, dy)/size
        angle = np.arctan2(dy, dx) + d*twist*.67 + .17*n + .037*p
        ribbon = np.sin(9*angle + 2.7*np.sin(3*angle+twist) + .52*m)
        ray = np.exp(-abs(ribbon)*4.4) * sat(.70+.55*p+.35*n)
        fan = np.exp(-d*1.85)*(.30 + 1.78*ray + .58*lace)
        hotspot = np.exp(-d*d*48)*(1.55+.75*p)
        disc += fan[:, :, None]*np.array([108, 148, 134])
        disc += hotspot[:, :, None]*np.array([145, 195, 208])

    d = np.maximum(0, r-1)
    # Smooth dipolar shear keeps coronal streamers sleek and radial, never squiggly.
    shear = .018*d*np.sin(2*np.pi*a*2 + .45)
    fans = sat(.52 + .44*fbm(a+.022*d+shear, .09*d, 17, 5))
    rays = sat(.44 + .43*noise(a+.012*d*n+shear, .008*d, 440, 4))
    streamers = sat(.38 + .52*noise(a+shear, .004*d, 320, 3))**1.7
    mist = (np.exp(-d*8.8)*(.20 + .43*fans + .22*rays + .20*streamers)
            + np.exp(-d*3.4)*(.26 + .16*fans + .09*streamers))
    mist *= sat((1.88-r)*2.7)**1.3
    glow = mist[:, :, None]*np.array([255, 96, 22])
    glow += (np.exp(-d*6.0)*streamers*sat((1.85-r)*2.7))[:, :, None]*np.array([135, 86, 36])
    fringe = np.exp(-abs(r-1+.004*p)*48)*(.92+.38*p+.44*rays)
    glow += fringe[:, :, None]*np.array([255, 198, 102])
    disc += fringe[:, :, None]*np.array([78, 108, 66])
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
            strand += np.exp(-abs(radial-1)*(42+10*k))*(1-.105*k)
        strand *= sat(.50+.36*p[patch]+.25*n[patch]+.22*m[patch])
        glow[patch] += strand[:, None]*np.array([255, 146, 52]) + (strand**2)[:, None]*np.array([50, 75, 42])
        disc[patch] += (strand*sat((high+.038)*12))[:, None]*np.array([64, 108, 78])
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
    fine = fbm(u-.010*clouds, v*.5+.009*dust, 44, 4)
    b = plane + .047*gas + .022*dust
    band = np.exp(-(b/.23)**2)
    core = np.exp(-((b+.024)/.078)**2)
    # Deeper dark interstellar rift carving down the luminous galactic core.
    lane = np.exp(-((b+.033*clouds+.016*dust)/.039)**2)*sat(.56+.45*dust+.32*gas+.14*fine)
    lane += .28*np.exp(-((b+.082+.064*clouds)/.042)**2)*sat(.62+.34*dust)
    warp = sat(.46+.38*gas+.25*dust+.12*fine)
    blue = sat(.44+.45*clouds+.31*np.cos(lon*3))
    bulge = .62 + .38*np.cos(lon+.9)
    milky = (.15+.96*warp)*bulge*(1-.86*lane)
    haze = np.exp(-((plane+.025*gas)/.35)**2)
    nebula = np.exp(-((b-.05+.04*clouds)/.11)**2)*sat(.34+.48*clouds-.32*dust)*bulge
    rgb = np.empty((h, w, 3), dtype='f')
    rgb[:] = ((.42+.30*gas)*pole)[:, :, None]*np.array([3.0, 5.0, 11.0])
    rgb += (haze*(.55+.28*clouds))[:, :, None]*np.array([6.5, 11.0, 24.0])
    rgb += (band*milky)[:, :, None]*np.array([46, 42, 43])
    rgb += ((core+.34*band)*blue*milky)[:, :, None]*np.array([28, 60, 112])
    rgb += ((core+.14*band)*(1-blue)*milky)[:, :, None]*np.array([134, 88, 42])
    # Subtle warm rose-indigo H-II nebula knots along the galactic lane.
    rgb += (nebula*(1-.6*lane))[:, :, None]*np.array([26, 14, 34])

    # Fade all longitude-dependent detail to a constant before the UVs converge.
    fade = sat((pole-.12)/.62)
    fade = fade*fade*(3-2*fade)
    rgb *= fade[:, :, None]
    # Soften sub-texel filaments across the wrap as well as inside the panorama.
    for axis in (1, 0):
        for _ in range(3):
            rgb = .5*rgb + .25*(np.roll(rgb, 1, axis) + np.roll(rgb, -1, axis))
    # Triangular-PDF monochrome dither eliminates 8-bit shadow banding cleanly.
    dither = (rng.uniform(-0.75, 0.75, (h, w)) + rng.uniform(-0.75, 0.75, (h, w))) * fade
    rgb += dither[:, :, None]
    rgb += [2.5, 4.5, 11.5]
    jpeg(ASSETS/"skybox.jpg", rgb, 100)


if __name__ == "__main__":
    bake_finishes()
    photosphere()
    skybox()
