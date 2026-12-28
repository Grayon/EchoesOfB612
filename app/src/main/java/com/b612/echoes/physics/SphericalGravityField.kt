package com.b612.echoes.physics

import com.b612.echoes.model.OrbitState
import kotlin.math.sqrt

object SphericalGravityField {
    private const val BOUNDARY_FADE_FRACTION = 0.15

    fun primary(position: Vec, bodies: List<OrbitState>): OrbitState? {
        var best: OrbitState? = null
        for (i in bodies.indices) {
            val orbit = bodies[i]
            val body = orbit.body
            if (body.soi <= 0.0 || (best != null && body.radius >= best.body.radius)) continue
            if (position.distanceTo(orbit.center) <= body.soi) best = orbit
        }
        return best
    }

    fun acceleration(position: Vec, primary: OrbitState?): Vec {
        if (primary == null) return Vec.ZERO
        val body = primary.body
        if (body.gravity <= 0.0 || body.soi <= 0.0) return Vec.ZERO
        val delta = primary.center - position
        val r = delta.length
        if (r >= body.soi || r < 1e-10) return Vec.ZERO
        val ratio = body.radius / maxOf(body.radius, r)
        // Fade smoothly over the outer 15% of the SOI so boundaries never create a force cliff.
        val t = ((body.soi - r) / (BOUNDARY_FADE_FRACTION * body.soi)).coerceIn(0.0, 1.0)
        val smoothFade = t * t * (3.0 - 2.0 * t)
        return delta * (body.gravity * ratio * ratio * smoothFade / r)
    }

    /** Continuous multi-body gravitational superposition across all active wells. */
    fun totalAcceleration(position: Vec, bodies: List<OrbitState>): Vec {
        var ax = 0.0
        var ay = 0.0
        var az = 0.0
        for (i in bodies.indices) {
            val orbit = bodies[i]
            val body = orbit.body
            if (body.gravity <= 0.0 || body.soi <= 0.0) continue
            val dx = orbit.center.x - position.x
            val dy = orbit.center.y - position.y
            val dz = orbit.center.z - position.z
            val r2 = dx * dx + dy * dy + dz * dz
            if (r2 >= body.soi * body.soi || r2 < 1e-20) continue
            val r = sqrt(r2)
            val ratio = body.radius / maxOf(body.radius, r)
            val t = ((body.soi - r) / (BOUNDARY_FADE_FRACTION * body.soi)).coerceIn(0.0, 1.0)
            val scale = body.gravity * ratio * ratio * t * t * (3.0 - 2.0 * t) / r
            ax += dx * scale
            ay += dy * scale
            az += dz * scale
        }
        return Vec(ax, ay, az)
    }
}
