package com.b612.echoes.scene

import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.Vec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Sun-local geometry uses units of one solar radius. The wind instead lives in the
 * station's inclined orbital plane, in metres, independently of the station's spin. */
internal object OrbitVisuals {
    const val ARCH_COUNT = 24
    const val WIND_RANGE = 68.0 // Within the 300 m uncompressed region at every point in the orbit.
    const val WIDTH = 1024
    const val HEIGHT = WIDTH / 2
    private const val TAU = PI * 2.0
    private val windTilt = Attitude.axisAngle(Vec.FORWARD, -Solar.station.tilt)
    private val shearAxis = Vec(0.11, 1.0, 0.22).unit()
    private val plasmaAxis = Vec(-0.08, 1.0, -0.05).unit()

    // The ring lies on the true tangent circle, even on a fly-by at R + 4.2 m.
    // cos²(apparent angular radius) = depth / compressed centre distance.
    fun limbCosine(distance: Double): Double {
        val s = Solar.sun.radius / distance.coerceAtLeast(Solar.sun.radius)
        return sqrt((1.0 - s * s).coerceAtLeast(1e-8))
    }

    // Rows in the uploaded bitmap start at the outside of the ring (UV v = 1).
    fun haloBrightness(u: Double, row: Double): Double {
        val d = 1.0 - row
        val ray = .92 + .05 * sin(u * 46 * PI) + .03 * sin(u * 72 * PI)
        return ray * (.68 * exp(-12 * d) + .32 * exp(-4.3 * d)) * (1.0 - d)
    }

    fun convection(time: Double) = Attitude.axisAngle(shearAxis, time * -0.072)
    fun spicules(time: Double) = Attitude.axisAngle(plasmaAxis, time * 0.041)
    fun windFrame(time: Double, outer: Boolean) = windTilt *
        Attitude.axisAngle(Vec.UP, time * if (outer) 0.032 else -0.018)

    /** Station +Z points to the Sun and -X follows its orbit. Rings turning more
     * slowly in an inertial frame therefore sweep towards +X without any respawn seam. */
    fun windVisible(stationDistance: Double) = stationDistance < WIND_RANGE

    // Smooth seeded 3D noise avoids longitude seams and pinched polar granules.
    private fun hash(ix: Int, iy: Int, iz: Int): Double {
        var n = ix * 374761393 + iy * 668265263 + iz * 1274126177
        n = (n xor (n ushr 13)) * 1274126177
        return ((n xor (n ushr 16)) ushr 8) / 16777215.0
    }

    private fun eased(f: Double) = f * f * (3.0 - 2.0 * f)
    private fun mix(a: Double, b: Double, u: Double) = a + (b - a) * u
    private fun noise(x: Double, y: Double, z: Double): Double {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val iz = floor(z).toInt()
        val u = eased(x - ix)
        val v = eased(y - iy)
        val w = eased(z - iz)
        fun row(j: Int, k: Int) = mix(hash(ix, j, k), hash(ix + 1, j, k), u)
        return mix(mix(row(iy, iz), row(iy + 1, iz), v), mix(row(iy, iz + 1), row(iy + 1, iz + 1), v), w)
    }

    private fun pixel(red: Double, green: Double, blue: Double): Int =
        (0xff shl 24) or (red.roundToInt() shl 16) or (green.roundToInt() shl 8) or blue.roundToInt()

    /** Explicit equirectangular UVs. Duplicate the meridian so no triangle
     * interpolates across the texture seam. Skip the zero-area half of each pole. */
    class SurfaceSphere {
        val columns = 96
        val rows = columns / 2
        val stride = columns + 1
        val positions = ArrayList<Vec>((rows + 1) * stride)
        val indices = ArrayList<Int>((rows - 1) * columns * 6)

        init {
            for (j in 0..rows) {
                val latitude = (j.toDouble() / rows - 0.5) * PI
                val radius = cos(latitude)
                val y = sin(latitude)
                for (i in 0..columns) {
                    val longitude = i * TAU / columns
                    positions.add(Vec(sin(longitude) * radius, y, cos(longitude) * radius))
                    if (i == columns || j == rows) continue
                    val k = j * stride + i
                    if (j > 0) {
                        indices.add(k); indices.add(k + 1); indices.add(k + stride)
                    }
                    if (j < rows - 1) {
                        indices.add(k + 1); indices.add(k + stride + 1); indices.add(k + stride)
                    }
                }
            }
        }
    }

    class SurfaceMaps {
        val core = IntArray(WIDTH * HEIGHT)
        val convection = IntArray(WIDTH * HEIGHT)

        init {
            for (j in 0 until HEIGHT) {
                val latitude = (j.toDouble() / (HEIGHT - 1) - 0.5) * PI
                val radius = cos(latitude)
                val y = sin(latitude)
                for (i in 0 until WIDTH) {
                    val longitude = i * TAU / (WIDTH - 1)
                    val x = sin(longitude) * radius
                    val z = cos(longitude) * radius
                    val storm = noise(5.7 * x, 6.3 * y, 5.7 * z)
                    val eddy = noise(14.0 * x + 2 * storm, 18.0 * y, 14.0 * z - 2 * storm)
                    val filaments = noise(38 * x + 4 * eddy, 44 * y - 3 * storm, 38 * z)
                    val grain = noise(92 * x, 96 * y + 4 * filaments, 92 * z + 5 * eddy)
                    val froth = noise(160 * x + 2 * grain, 160 * y, 160 * z)
                    val heat = 0.36 * storm + 0.26 * eddy + 0.19 * filaments + 0.12 * grain + 0.07 * froth
                    val t = eased(((heat - 0.21) * 1.8).coerceIn(0.0, 1.0))
                    val index = j * WIDTH + i
                    core[index] = pixel(150 + 104 * t, 36 + 157 * t, 10 + 99 * t * t)
                    // Narrow luminous banks along the boundaries of the eddies.
                    val filament = (1.0 - 7.0 * abs(0.5 - (0.75 * eddy + 0.25 * filaments))).coerceAtLeast(0.0)
                    val flare = filament * (0.25 + 0.75 * grain) * (1 - 0.58 * y * y)
                    convection[index] = pixel(189 * flare, 147 * flare, 78 * flare)
                }
            }
        }
    }

    /** Two vertices per cross-section. The shared glow mask peaks in the middle
     * of each strip, leaving the empty area around the curves unshaded. */
    class Strips {
        val positions = ArrayList<Vec>()
        val u = ArrayList<Float>()
        val indices = ArrayList<Int>()

        fun section(a: Vec, b: Vec, t: Double, first: Boolean) {
            val k = positions.size
            positions.add(a)
            positions.add(b)
            u.add(t.toFloat())
            if (!first) {
                indices.add(k - 2); indices.add(k - 1); indices.add(k + 1)
                indices.add(k - 2); indices.add(k + 1); indices.add(k)
            }
        }
    }

    fun halo(): Strips = Strips().apply {
        for (i in 0..192) {
            val t = i / 192.0
            val radial = Vec(cos(TAU * t), sin(TAU * t), 0.0)
            // The inner polygon's apothem is outside the disk, including between samples.
            section(radial * 1.0002, radial * 1.38, t, i == 0)
        }
    }

    private fun radial(angle: Double) = Vec(sin(angle), 0.0, cos(angle))

    /** Field loops split into fine neighbouring strands. Two crossed strips per
     * strand keep a luminous core when seen edge-on from the equator. */
    fun prominences(): Strips = Strips().apply {
        val rng = Random(44162)
        repeat(ARCH_COUNT) { index ->
            val longitude = (index + rng.nextDouble(-0.28, 0.28)) * TAU / ARCH_COUNT
            val latitude = rng.nextDouble(-0.29, 0.29)
            val normal = radial(longitude) * cos(latitude) + Vec.UP * sin(latitude)
            val east = (Vec.UP cross normal).unit()
            val slant = rng.nextDouble(-1.28, 1.28)
            val span = east * cos(slant) + (normal cross east) * sin(slant)
            val side = normal cross span
            val height = when (index % 6) {
                0 -> 44.0
                1 -> 16.0
                else -> rng.nextDouble(19.0, 38.0)
            }
            val halfSpan = rng.nextDouble(9.0, 23.0)
            for (strand in -1..1) for (cross in 0..1) {
                val width = if (strand == 0) 2.5 else 1.1
                for (i in 0..28) {
                    val t = i / 28.0
                    val s = sin(PI * t)
                    val c = cos(PI * t)
                    val az = halfSpan * (c + 0.19 * s * sin(TAU * t))
                    val bend = s * (4.5 * sin(TAU * t + index) + 2.5 * strand)
                    val dir = (normal + (span * az + side * bend) * (1.0 / Solar.sun.radius)).unit()
                    val elevation = s * (height - 2.7 * abs(strand) + 1.4) - 1.4
                    val center = dir * (1.0 + elevation / Solar.sun.radius)
                    val across = if (cross == 0) side else (normal * s + span * c).unit()
                    val offset = across * (width * (1.0 - 0.32 * s) / Solar.sun.radius)
                    section(center - offset, center + offset, t, i == 0)
                }
            }
        }
    }

    fun plumes(): Strips = Strips().apply {
        val rng = Random(61244)
        repeat(186) {
            val longitude = rng.nextDouble(0.0, TAU)
            val latitude = rng.nextDouble(-0.48, 0.48)
            val height = rng.nextDouble(4.0, 18.0)
            val width = rng.nextDouble(0.8, 3.2)
            val lean = rng.nextDouble(0.03, 0.13)
            for (i in 0..8) {
                val t = i / 8.0
                val s = sin(PI * t)
                val angle = longitude + lean * t
                val lat = latitude + 0.025 * s
                val n = radial(angle) * cos(lat) + Vec.UP * sin(lat)
                val center = n * (1.0 + (height * t - 0.9) / Solar.sun.radius)
                val offset = (n cross radial(angle + PI / 2)) * (width * (1.04 - t) / Solar.sun.radius)
                section(center - offset, center + offset, t, i == 0)
            }
        }
    }

    fun wind(outer: Boolean): Strips = Strips().apply {
        val rng = Random(if (outer) 443 else 441)
        // Inboard of the terrace, or well clear of the outboard landing deck.
        repeat(if (outer) 520 else 920) {
            val angle = rng.nextDouble(0.0, TAU)
            val normal = radial(angle)
            val radius = Solar.station.orbit + if (outer) rng.nextDouble(24.0, 44.0) else rng.nextDouble(-26.0, -10.0)
            val anchor = normal * radius + Vec.UP * rng.nextDouble(-12.0, 17.0)
            val tangent = Vec.UP cross normal
            val width = rng.nextDouble(0.040, 0.14)
            val halfLength = if (it % 13 == 0) rng.nextDouble(1.0, 2.6) else rng.nextDouble(0.08, 0.66)
            for (cross in 0..1) {
                val spread = (if (cross == 0) Vec.UP else normal) * width
                val tip = anchor - tangent * halfLength
                val tail = anchor + tangent * halfLength
                section(tip - spread, tip + spread, 0.0, true)
                section(tail - spread * 0.12, tail + spread * 0.12, 1.0, false)
            }
        }
    }
}
