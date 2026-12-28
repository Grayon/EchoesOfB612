package com.b612.echoes.scene

import com.b612.echoes.physics.Vec
import com.b612.echoes.scene.FinaleChoreography.TAU
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** All repeated filaments, glints and petals on a moving layer share one indexed mesh. */
internal object FinaleGeometry {
    private fun polar(angle: Double, r: Double, z: Double) = Vec(r * cos(angle), r * sin(angle), z)

    fun bridge(mesh: LightMesh) = with(mesh) {
        for (sign in -1..1 step 2) {
            stroke(72, .0017) { u -> FinaleChoreography.braid(u, sign.toDouble()) }
            for (j in 1..15) {
                val t = j / 16.0
                star(FinaleChoreography.braid(t, sign.toDouble()), if (j % 4 == 0) .009 else .004)
            }
        }
    }

    /** Inclined star dials and twisting spires turn as one around the stellar pole. */
    fun planet(mesh: LightMesh) = with(mesh) {
        stroke(72, .016) { u -> polar(TAU * u, 1.25, .25 * sin(TAU * u)) }
        stroke(72, .009) { u -> polar(TAU * u, 1.44, -.38 * sin(TAU * u)) }
        repeat(12) { i ->
            val a = TAU * i / 12
            val node = polar(a, 1.44, -.38 * sin(a))
            line(polar(a, 1.25, .25 * sin(a)), node, .009)
            star(node, if (i % 3 == 0) .11 else .052)
        }
        for (sign in -1..1 step 2) {
            stroke(32, .014) { u ->
                val r = .23 * (1.0 - u)
                Vec(sign * r * cos(TAU * u), 1.0 + 2.2 * u, sign * r * sin(TAU * u))
            }
        }
        star(Vec(0.0, 3.2, 0.0), .18)
    }

    fun comet(mesh: LightMesh) = with(mesh) {
        star(Vec.ZERO, 1.0)
        // 3D nucleus with a graduated trail pointing down the local tangent.
        line(Vec(0.0, -.26, 0.0), Vec(0.0, .26, 0.0), .35)
        for (j in 1..6) star(Vec(0.0, -.41 * j, 0.0), .43 / j)
    }

    fun lotus(mesh: LightMesh, layer: Int) = with(mesh) {
        val count = 8 + layer * 2
        val radius = 1.035 + .092 * layer
        val reach = .16 + .052 * layer
        stroke(96, .0048) { u ->
            polar(TAU * u, radius, .064 * cos(TAU * u * count / 2))
        }
        repeat(count) { i ->
            val a = TAU * i / count
            // Two swept, curved filaments meet at a lifted point, leaving an open cell.
            for (side in -1..1 step 2) {
                stroke(9, .0041) { u ->
                    val lip = sin(PI * u)
                    val theta = a + side * 1.28 * lip / count + .12 * u
                    polar(theta, radius + reach * u, .145 * lip + side * .055 * lip - .068 * u)
                }
            }
            star(polar(a + .12, radius + reach, -.068), if (i % 2 == 0) .048 else .026)
            stroke(12, .0033) { u ->
                polar(a + TAU * u / count, radius + reach * .26 * sin(PI * u), -.11 * sin(PI * u))
            }
            val tip = polar(a, radius - .052, .02)
            line(tip, polar(a + .14, radius, .0), .004)
            line(tip, polar(a - .14, radius, .0), .004)
        }
    }

    fun corona(mesh: LightMesh) = with(mesh) {
        repeat(6) { branch ->
            fun leaf(u: Double, height: Double): Vec {
                val a = TAU * branch / 6 + .92 * u
                val h = sin(PI * u)
                val z = h * (.26 * cos(7.0 * u) + height * .25)
                return polar(a, 1.05 + .72 * u + height * h * (.11 + .055 * sin(u * 19)), z)
            }
            repeat(54) { i ->
                val u = i / 54.0
                val v = (i + 1) / 54.0
                quad(leaf(u, .0), leaf(v, .0), leaf(v, 1.0), leaf(u, 1.0))
            }
            stroke(54, .009) { u -> leaf(.008 + .98 * u, 0.0) }
            stroke(54, .005) { u -> leaf(.008 + .98 * u, 1.0) }
            repeat(18) { j -> star(leaf((j + .5) / 18, 1.12), if (j % 3 == 0) .032 else .012) }
        }
    }

    /** From just beyond the glass to the deeper cabin sky. A continuous ribbon
     *  changes depth as well as latitude, with stars sewn into each edge. */
    fun aurora(mesh: LightMesh, layer: Int) = with(mesh) {
        val rng = Random(3200 + layer)
        fun spiral(u: Double, side: Double): Vec {
            val a = TAU * u * 1.48 + layer * PI
            val r = 5.0 + 34.0 * u
            val h = sin(PI * u)
            return Vec(r * cos(a), r * ((u - .5) * .92 + .27 * sin(2.0 * a) + .044 * h * side), r * sin(a))
        }
        repeat(144) { i ->
            val u = i / 144.0
            val v = (i + 1) / 144.0
            quad(spiral(u, -.35), spiral(v, -.35), spiral(v, .35), spiral(u, .35))
            line(spiral(u, -.44), spiral(v, -.44), .0022 * (5.0 + 34.0 * u))
            if (i % 3 == 1) {
                val p = spiral(u, 1.05)
                star(p, p.length * .009)
            }
            repeat(2) {
                val p = spiral(rng.nextDouble(), rng.nextDouble(-6.0, 6.0))
                star(p, p.length * rng.nextDouble(.0017, .0055))
            }
        }
    }

    /** Latitudes and meridians lie on an actual sphere. A small opening around the
     *  pole keeps every strand safely off the eyes when the front passes the pilot. */
    fun wave(mesh: LightMesh) = with(mesh) {
        fun point(a: Double, b: Double) = polar(a, sin(b), cos(b))
        repeat(13) { i ->
            val latitude = .052 + (PI - .104) * i / 12.0
            stroke(72, .0032) { u ->
                point(TAU * u, latitude + .027 * sin(TAU * 6 * u + i))
            }
        }
        repeat(12) { i ->
            val a = TAU * i / 12
            stroke(32, .0024) { u -> point(a + 1.25 * u, .034 + (PI - .068) * u) }
            repeat(8) { j ->
                val u = (j + .5) / 8
                star(point(a + 1.25 * u, PI * u), .011)
            }
        }
    }
}
