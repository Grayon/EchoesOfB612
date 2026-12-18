package com.b612.echoes.physics

import com.b612.echoes.model.OrbitState

object SphericalGravityField {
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
        val delta = primary.center - position
        val r = delta.length
        val body = primary.body
        val ratio = body.radius / maxOf(body.radius, r)
        // Fade the last 5% inside the boundary, leaving deep space exactly force-free.
        val t = ((body.soi - r) / (0.05 * body.soi)).coerceIn(0.0, 1.0)
        return delta.unit() * (body.gravity * ratio * ratio * t * t * (3.0 - 2.0 * t))
    }
}
