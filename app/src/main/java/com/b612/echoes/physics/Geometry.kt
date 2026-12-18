package com.b612.echoes.physics

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Simulation coordinates are right handed, in metres. Forward is local -Z. */
data class Vec(val x: Double, val y: Double, val z: Double) {
    operator fun plus(b: Vec) = Vec(x + b.x, y + b.y, z + b.z)
    operator fun minus(b: Vec) = Vec(x - b.x, y - b.y, z - b.z)
    operator fun times(k: Double) = Vec(x * k, y * k, z * k)
    infix fun dot(b: Vec) = x * b.x + y * b.y + z * b.z
    infix fun cross(b: Vec) = Vec(y * b.z - z * b.y, z * b.x - x * b.z, x * b.y - y * b.x)
    val length get() = sqrt(this dot this)
    internal fun distanceTo(b: Vec): Double {
        val dx = x - b.x
        val dy = y - b.y
        val dz = z - b.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    fun unit() = length.let { if (it < 1e-10) ZERO else this * (1.0 / it) }
    fun limited(max: Double) = length.let { if (it > max) this * (max / it) else this }

    companion object {
        val ZERO = Vec(0.0, 0.0, 0.0)
        val UP = Vec(0.0, 1.0, 0.0)
        val RIGHT = Vec(1.0, 0.0, 0.0)
        val FORWARD = Vec(0.0, 0.0, -1.0)
    }
}

/** Unit quaternion. Right multiplication applies rotation in the ship's local axes. */
data class Attitude(val xyz: Vec = Vec.ZERO, val w: Double = 1.0) {
    fun inverse() = Attitude(xyz * -1.0, w)
    fun rotate(v: Vec): Vec {
        // t = 2 (xyz × v), then v + t w + xyz × t, with only one result vector.
        val tx = (xyz.y * v.z - xyz.z * v.y) * 2.0
        val ty = (xyz.z * v.x - xyz.x * v.z) * 2.0
        val tz = (xyz.x * v.y - xyz.y * v.x) * 2.0
        return Vec(
            v.x + tx * w + (xyz.y * tz - xyz.z * ty),
            v.y + ty * w + (xyz.z * tx - xyz.x * tz),
            v.z + tz * w + (xyz.x * ty - xyz.y * tx),
        )
    }

    operator fun times(q: Attitude): Attitude {
        val v = q.xyz * w + xyz * q.w + (xyz cross q.xyz)
        val scalar = w * q.w - (xyz dot q.xyz)
        val scale = 1.0 / sqrt((v dot v) + scalar * scalar)
        return Attitude(v * scale, scalar * scale)
    }

    companion object {
        /** Shortest-arc correction in world space. The antipode has no unique axis. */
        fun between(from: Vec, to: Vec, limit: Double = Math.PI): Attitude {
            val axis = from cross to
            val dot = (from dot to).coerceIn(-1.0, 1.0)
            if (axis.length < 1e-9 && dot >= 0.0) return Attitude()
            val pivot = if (axis.length > 1e-9) axis
                else from cross if (kotlin.math.abs(from.y) > 0.9) Vec.RIGHT else Vec.UP
            return axisAngle(pivot, minOf(limit, kotlin.math.atan2(axis.length, dot)))
        }

        fun axisAngle(axis: Vec, radians: Double) =
            Attitude(axis.unit() * sin(radians * 0.5), cos(radians * 0.5))
    }
}
