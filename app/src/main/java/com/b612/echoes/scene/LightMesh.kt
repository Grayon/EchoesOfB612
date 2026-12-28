package com.b612.echoes.scene

import com.b612.echoes.physics.Vec
import kotlin.math.abs

/**
 * Indexed, double-sided light strokes. U samples one shared brightness profile:
 * .5 is white, 0/1 are the edges. No camera-dependent rebuilds or normals.
 */
internal class LightMesh {
    val positions = ArrayList<Vec>()
    val indices = ArrayList<Int>()
    val brightnessU = ArrayList<Float>()

    private fun vertex(p: Vec, u: Float = .5f) {
        positions.add(p)
        brightnessU.add(u)
    }

    private fun face(a: Int, b: Int, c: Int) {
        indices.add(a)
        indices.add(b)
        indices.add(c)
    }

    fun triangle(a: Vec, b: Vec, c: Vec) {
        val i = positions.size
        vertex(a)
        vertex(b)
        vertex(c)
        face(i, i + 1, i + 2)
    }

    fun quad(a: Vec, b: Vec, c: Vec, d: Vec) {
        val i = positions.size
        vertex(a)
        vertex(b)
        vertex(c)
        vertex(d)
        face(i, i + 1, i + 2)
        face(i, i + 2, i + 3)
    }

    private fun stripe(a: Vec, b: Vec, across: Vec) {
        val i = positions.size
        vertex(a - across, 0f)
        vertex(a + across, 1f)
        vertex(b + across, 1f)
        vertex(b - across, 0f)
        face(i, i + 1, i + 2)
        face(i, i + 2, i + 3)
    }

    /** Orthogonal luminous filaments keep a silhouette when viewed edge-on. */
    fun line(a: Vec, b: Vec, radius: Double) {
        val tangent = (b - a).unit()
        if (tangent == Vec.ZERO || radius <= 0.0) return
        val reference = if (abs(tangent.y) < .90) Vec.UP else Vec.RIGHT
        val across = (tangent cross reference).unit() * (1.5 * radius)
        stripe(a, b, across)
        stripe(a, b, tangent cross across)
    }

    fun stroke(segments: Int, radius: Double, point: (Double) -> Vec) {
        require(segments > 0)
        var a = point(0.0)
        for (i in 1..segments) {
            val b = point(i.toDouble() / segments)
            line(a, b, radius)
            a = b
        }
    }

    /** Three tapered diamonds meet at a bright core, with a longer vertical flare. */
    fun star(center: Vec, radius: Double) {
        if (radius <= 0.0) return
        val x = Vec.RIGHT * radius
        val y = Vec.UP * radius
        val z = Vec.FORWARD * radius
        diamond(center, y, x * .20)
        diamond(center, x * .78, z * .21)
        diamond(center, z * .80, y * .23)
        diamond(center, x * .78, y * .21)
    }

    private fun diamond(center: Vec, axis: Vec, waist: Vec) {
        val i = positions.size
        vertex(center - axis, .1f)
        vertex(center - waist)
        vertex(center + axis, .9f)
        vertex(center + waist)
        face(i, i + 1, i + 3)
        face(i + 3, i + 1, i + 2)
    }
}
