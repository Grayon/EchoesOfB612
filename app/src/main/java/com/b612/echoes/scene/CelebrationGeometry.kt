package com.b612.echoes.scene

import com.b612.echoes.physics.Vec
import com.b612.echoes.scene.CelebrationTimeline as Cue
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Static, double-sided geometry in local metres (except for unit wavefronts and the solar fan).
 * Each function makes one additive layer. Scatter is seeded and only runs during scene loading. */
internal object CelebrationGeometry {
    private const val TURN = 2 * PI

    private fun polar(a: Double, r: Double, y: Double = 0.0) = Vec(r * cos(a), y, r * sin(a))

    /** A tapered, twisting fabric. The two edges may follow different spatial curves. */
    private inline fun LightMesh.fabric(n: Int, edge: (t: Double, side: Double) -> Vec) {
        var left = edge(0.0, -1.0)
        var right = edge(0.0, 1.0)
        for (i in 1..n) {
            val t = i.toDouble() / n
            val l = edge(t, -1.0)
            val r = edge(t, 1.0)
            if ((right - left).length > 1e-8) triangle(left, right, r)
            if ((l - r).length > 1e-8) triangle(left, r, l)
            left = l
            right = r
        }
    }

    private fun LightMesh.note(position: Vec, size: Double, azimuth: Double) {
        val side = polar(azimuth + PI / 2, size)
        val up = Vec.UP * size
        val foot = position + side * .72
        val mast = foot + up * 3.65
        star(position, size * .9)
        fun oval(a: Double) = position + side * (.8 * cos(a)) + up * (.45 * sin(a) + .23 * cos(a))
        for (i in 0..7) triangle(position, oval(TURN * i / 8), oval(TURN * (i + 1) / 8))
        line(foot, mast, size * .13)
        fun flag(t: Double) = mast + side * (1.32 * sin(t * 2.47)) - up * (1.75 * t)
        for (i in 0..3) {
            val t = i * .25
            val q = t + .25
            quad(flag(t), flag(q), flag(q) - up * (.7 * (1 - q)), flag(t) - up * (.7 * (1 - t)))
        }
    }

    fun crystal(mesh: LightMesh) = with(mesh) {
        for (i in 0..5) {
            val a = i * TURN / 6
            val b = polar(a + TURN / 6, .123)
            val c = polar(a, .123)
            triangle(Vec.UP * .24, b, c)
            triangle(Vec.UP * -.24, c, b)
            star(c * 1.4, .027)
        }
        stroke(24, .007) { polar(it * TURN, .17, .07 * sin(it * TURN)) }
    }

    fun wave(mesh: LightMesh) = with(mesh) {
        // The height axis collapses at the trailing edge while the front continues expanding.
        fabric(84) { t, side ->
            val a = t * TURN
            polar(a, 1.0, .067 * sin(6 * a) + side * (.011 + .007 * cos(12 * a)))
        }
        repeat(12) { i ->
            fabric(6) { t, side ->
                val a = (i + .12 + .76 * t) * TURN / 12
                polar(a, .94, .078 * sin(a * 6) + side * .016 * sin(PI * t))
            }
        }
    }

    fun sparks(mesh: LightMesh) = with(mesh) {
        val rng = Random(61244)
        repeat(136) {
            val h = rng.nextDouble()
            val a = rng.nextDouble() * TURN + .55 * h
            val r = 2.9 + h * 2.1 + 3.0 * rng.nextDouble()
            val p = polar(a, r, h * (2 + 4 * rng.nextDouble()))
            val size = rng.nextDouble(.012, .054)
            star(p, size)
            if (it % 3 == 0) {
                val tangent = polar(a + PI / 2, size * .36)
                triangle(p - tangent, p + tangent, p - polar(a, size * 2, size * 6))
            }
        }
    }

    fun ribbon(mesh: LightMesh) = with(mesh) {
        for (arm in 0..1) {
            fun path(t: Double, side: Double): Vec {
                val a = arm * PI + t * TURN * 2.15
                val taper = sin(t * PI)
                val radius = .16 + taper * (1.0 + .27 * sin(9 * t) + side * .068)
                return polar(a, radius, 8.8 * t + side * taper * .048)
            }
            fabric(96, ::path)
            stroke(84, .013) { path(it, 2.4) }
            repeat(11) { i ->
                val t = (i + .5) / 11
                note(path(t, 1.4), .037 + .026 * sin(t * PI), arm * PI + t * TURN * 2.15)
            }
        }
    }

    fun pillar(mesh: LightMesh) = with(mesh) {
        repeat(3) { arm ->
            fabric(46) { t, side ->
                val r = (.14 + t * .87 + side * .028) * (1.005 - t)
                polar(t * TURN * 1.6 + arm * TURN / 3, r, t * 43)
            }
        }
        repeat(38) { i ->
            val t = i / 38.0
            star(polar(i * 2.4, .26 + sin(t * PI), 1.0 + t * 42), .05 + t * .11)
        }
    }

    fun crown(mesh: LightMesh) = with(mesh) {
        repeat(2) { band ->
            fabric(72) { t, side ->
                val a = t * TURN
                val ridge = .047 * sin(6 * a + band * PI)
                polar(a, .96 + .08 * band + .018 * cos(12 * a) + side * .006, ridge + side * .007)
            }
        }
        val rng = Random(488)
        repeat(64) { i ->
            val a = i * TURN / 64
            val p = polar(a, rng.nextDouble(.84, 1.16), rng.nextDouble(-.18, .21))
            star(p, if (i % 8 == 0) .037 else rng.nextDouble(.009, .017))
        }
    }

    fun orrery(mesh: LightMesh) = with(mesh) {
        star(Vec.ZERO, .109)
        repeat(6) { index ->
            stroke(48, .0040) { Cue.planet(index, TURN * it) }
        }
        // Precessing brass meridians and 44 marks engraved on the ecliptic.
        stroke(48, .005) { Vec(.74 * cos(TURN * it), .33 * sin(TURN * it), .64 * sin(TURN * it)) }
        stroke(48, .005) { Vec(.74 * cos(TURN * it), -.47 * sin(TURN * it), .55 * sin(TURN * it)) }
        repeat(44) { i ->
            line(polar(i * TURN / 44, .74), polar(i * TURN / 44, if (i % 11 == 0) .825 else .783), .004)
        }
    }

    fun planets(mesh: LightMesh, first: Int) = with(mesh) {
        // Two rigid trios orbit at different speeds. Tails and satellites share the point batch.
        for (i in first until first + 3) {
            val center = Cue.planet(i, 0.0)
            val radius = .040 + .005 * i
            star(center, radius * 1.45)
            for (j in 0..5) {
                val a = center + polar(TURN * j / 6, radius * .55)
                val b = center + polar(TURN * (j + 1) / 6, radius * .55)
                triangle(a, b, center + Vec.UP * (radius * .62))
                triangle(b, a, center - Vec.UP * (radius * .62))
            }
            stroke(10, .005) { Cue.planet(i, -.42 * it) }
            if (i == 4) stroke(20, .003) { center + polar(TURN * it, .072, .038 * cos(TURN * it)) }
        }
    }

    fun recordDust(mesh: LightMesh) = with(mesh) {
        val rng = Random(44)
        repeat(4) { arm ->
            repeat(38) { i ->
                val t = (i + rng.nextDouble()) / 38
                val a = t * TURN * 1.06 + arm * PI / 2
                val p = polar(a, 1.5 + t * 2.1 + rng.nextDouble(), t * 4.5)
                if (i % 5 == 0) note(p, .037, a) else star(p, rng.nextDouble(.012, .029))
            }
        }
    }

    /** The station faces its Sun along +Z. Tangency at 232 m occurs near z = -R*180/232.
     * Arches sit on that near hemisphere and rise beyond the silhouette. No screen-space disc. */
    fun sunset(mesh: LightMesh) = with(mesh) {
        repeat(22) { i ->
            val a = PI * (i + .5) / 22
            val rise = .16 + .22 * sin(a) + .049 * sin(i * 4.15)
            fabric(20) { t, side ->
                val angle = a + .088 * (t - .5) + .038 * sin(t * PI) + side * .011 * sin(PI * t)
                val r = .59 + rise * t
                Vec(r * cos(angle), r * sin(angle), -.78 + .071 * sin(PI * t + i))
            }
            stroke(14, .0048) { t ->
                val angle = a + .135 * (t - .5)
                val r = .63 + .46 * rise * sin(PI * t)
                Vec(r * cos(angle), r * sin(angle), -.77 - .041 * sin(t * TURN))
            }
        }
        stroke(96, .006) { t ->
            val a = t * TURN
            val r = .652 + .018 * sin(a * 22)
            Vec(r * cos(a), r * sin(a), -.788 + .014 * cos(a * 11))
        }
    }

    fun scarf(mesh: LightMesh) = with(mesh) {
        repeat(3) { i ->
            fun fold(t: Double, side: Double): Vec {
                val a = i * TURN / 3 + t * 2.83
                val twist = t * TURN * 1.4 + i
                val width = side * .31 * sin(PI * t)
                val y = 4.25 + 2.1 * sin(a * 2) + .67 * sin(3 * twist) + width * cos(twist)
                return polar(a, 9.0 + 1.65 * sin(twist) + width * sin(twist), y)
            }
            fabric(54, ::fold)
            stroke(54, .034) { fold(it, 1.08) }
            stroke(54, .023) { fold(it, -.82) }
            repeat(24) { j -> star(fold(j / 24.0, 2.0 + j % 4), .045) }
        }
    }

    fun radioDome(mesh: LightMesh) = with(mesh) {
        repeat(8) { i ->
            val a = i * TURN / 8
            stroke(20, .0045) { t ->
                val theta = t * PI * .5
                polar(a + t * .56, cos(theta), sin(theta))
            }
        }
        repeat(4) { i ->
            val theta = .095 + i * .33
            stroke(54, .0055) { t -> polar(t * TURN, cos(theta), sin(theta)) }
        }
    }

    fun starChart(mesh: LightMesh) = with(mesh) {
        val rng = Random(613)
        repeat(5) { i ->
            val a = i * TURN / 5
            var last = polar(a, 22.0, 5.0 + i * 2)
            repeat(7) { j ->
                val next = polar(a + .127 * (j + 1), rng.nextDouble(18.0, 25.0), rng.nextDouble(3.0, 19.0))
                line(last, next, .024)
                star(next, if (j == 3) .29 else .12)
                last = next
            }
        }
    }

    fun grass(mesh: LightMesh) = with(mesh) {
        val rng = Random(6113)
        repeat(174) { i ->
            val a = i * 2.4
            val r = rng.nextDouble(2.0, 13.0)
            val point = polar(a, r, rng.nextDouble(-.25, 2.23))
            star(point, rng.nextDouble(.014, .056))
            if (i % 3 == 0) {
                val leaf = polar(a, .015)
                triangle(point - leaf, point + leaf, point - Vec.UP * .46 - leaf * 7.0)
            }
        }
    }
}
