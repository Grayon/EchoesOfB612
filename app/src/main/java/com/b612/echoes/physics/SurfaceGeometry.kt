package com.b612.echoes.physics

import com.b612.echoes.model.Body
import com.b612.echoes.model.OrbitState
import com.b612.echoes.model.SolarSystemConfig as Solar
import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Radial samples of the exported terrain, in glTF coordinates. This is shared
 * immutable data, so time stepping and JVM tests never need the rendering SDK.
 */
class SurfaceAtlas private constructor(private val tiles: Map<String, Tile>) {
    private class Tile(val width: Int, val height: Int, val samples: ShortArray, val hash: ByteArray) {
        val maximum = samples.max().toDouble() / 10000.0

        fun sample(nx: Double, ny: Double, nz: Double): Double {
            val u = (atan2(nz, nx) / (2 * PI) + 1) % 1.0 * width
            val v = acos(ny.coerceIn(-1.0, 1.0)) * ((height - 1) / PI)
            val x = u.toInt() % width
            val y = v.toInt().coerceIn(0, height - 2)
            fun row(j: Int): Double {
                val a = samples[j * width + x].toInt()
                val b = samples[j * width + (x + 1) % width].toInt()
                return a + (b - a) * (u - u.toInt())
            }
            val a = row(y)
            return (a + (row(y + 1) - a) * (v - y)) / 10000.0
        }
    }

    fun meshDigest(body: Body) = tiles[body.id]?.hash?.clone()

    fun radius(body: Body, localNormal: Vec): Double =
        radius(body, localNormal.x, localNormal.y, localNormal.z)

    internal fun maximumRadius(body: Body) = body.radius * maxOf(1.0, tiles[body.id]?.maximum ?: 1.0)

    internal fun radius(body: Body, nx: Double, ny: Double, nz: Double): Double {
        if (body == Solar.home && ny > .98) {
            val x = nx * body.radius
            val z = nz * body.radius
            if (hypot(x, z - ShipFlightPhysics.PAD_CENTER_Z) < 5.0 || SaharaRig.onPier(x, z)) return body.radius
        }
        return body.radius * (tiles[body.id]?.sample(nx, ny, nz) ?: 1.0)
    }

    companion object {
        val SPHERES = SurfaceAtlas(emptyMap())

        fun read(stream: InputStream) = DataInputStream(stream.buffered()).use { input ->
            require(input.readInt() == 0x42363132) { "Invalid B612 terrain header" }
            val width = input.readUnsignedShort()
            val height = input.readUnsignedShort()
            require(width in 2..1024 && height in 2..512)
            val tiles = buildMap {
                repeat(input.readUnsignedByte()) {
                    val id = input.readUTF()
                    val hash = ByteArray(32).also { input.readFully(it) }
                    val map = ShortArray(width * height) { input.readShort() }
                    require(map.all { it > 0 })
                    put(id, Tile(width, height, map, hash))
                }
            }
            require(tiles.keys == Solar.bodies.filter { it != Solar.sun && it != Solar.station }.map { it.id }.toSet())
            SurfaceAtlas(tiles)
        }
    }
}

/** One frame for rendering, ground contacts, parked ships and surface landmarks. */
object SurfaceGeometry {
    private val twilightTilt = Attitude.axisAngle(Vec.FORWARD, 16 * PI / 180)
    private val roseTilt = Attitude.axisAngle(Vec.RIGHT, 12 * PI / 180)
    private val wellTilt = Attitude.axisAngle(Vec.RIGHT, -14 * PI / 180)
    private val ringTilt = Attitude.axisAngle(Vec.FORWARD, 25 * PI / 180)
    private val ridgeTilt = Attitude.axisAngle(Vec.FORWARD, -18 * PI / 180)
    private val stationTilt = Attitude.axisAngle(Vec.FORWARD, -Solar.station.tilt)
    // StationSun.glb uses the rear octagonal berth, glTF +Z points towards the Sun.
    val berth = Vec(.035, 0.0, -1.715) * Solar.station.radius
    const val BERTH_MARGIN = 1.48
    private val padEdge = .685 * Solar.station.radius * cos(PI / 8)
    private val padDiagonal = padEdge * sqrt(2.0)
    // Station slab thickness and the top of the Sahara hull above the pilot.
    private val underside = -.09 * Solar.station.radius - 2.12
    internal val stationReach = berth.length + .685 * Solar.station.radius + SaharaRig.skidReach
    private val identity = Attitude()

    private fun tilt(body: Body) = when (body) {
        Solar.twilight -> twilightTilt
        Solar.rose -> roseTilt
        Solar.well -> wellTilt
        Solar.ring -> ringTilt
        Solar.ridge -> ridgeTilt
        Solar.station -> stationTilt
        else -> identity
    }

    fun spinAxis(body: Body): Vec = tilt(body).rotate(Vec.UP)

    fun spinRate(body: Body) = when {
        body == Solar.station -> 2 * PI / body.period
        body.spin > 0.0 -> 2 * PI / body.spin
        else -> 0.0
    }

    fun rotation(body: Body, time: Double): Attitude {
        val angle = spinRate(body) * time
        return when (body) {
            Solar.home -> Attitude.axisAngle(Vec.UP, angle) * ShipFlightPhysics.launchPose
            Solar.station -> stationTilt * Attitude.axisAngle(Vec.UP, angle + body.phase + PI)
            else -> tilt(body) * Attitude.axisAngle(Vec.UP, angle)
        }
    }

    fun velocity(orbit: OrbitState, offset: Vec): Vec =
        orbit.velocity + ((spinAxis(orbit.body) * spinRate(orbit.body)) cross offset)

    data class Contact(
        val orbit: OrbitState, val frame: Attitude, val normal: Vec,
        val height: Double, val offset: Vec, val slide: Double = 0.0,
    ) {
        val groundVelocity get() = velocity(orbit, offset)
    }

    /** Height below the pilot. The landing solver also checks the extended runners. */
    fun contact(orbit: OrbitState, position: Vec, time: Double, atlas: SurfaceAtlas): Contact {
        val body = orbit.body
        val frame = rotation(body, time)
        val offset = position - orbit.center
        if (body == Solar.station) {
            val local = frame.inverse().rotate(offset) - berth
            return Contact(orbit, frame, frame.rotate(Vec.UP), local.y - ShipFlightPhysics.EYE_CLEARANCE,
                offset, hypot(local.x, local.z))
        }
        val distance = offset.length
        val normal = if (distance < 1e-8) Vec.UP else offset * (1.0 / distance)
        val radius = atlas.radius(body, frame.inverse().rotate(normal))
        return Contact(orbit, frame, normal, distance - radius - ShipFlightPhysics.EYE_CLEARANCE, offset)
    }

    /** Solid footprint of StationSun.glb, distinct from the narrow docking tolerance.
     * The octagon, gangway and terrace share y=0. Include the width of the runners
     * at the edges, but leave open space around and underneath the station. */
    private fun overDeck(localX: Double, localZ: Double): Boolean {
        val r = Solar.station.radius
        val x = abs(localX - berth.x)
        val z = abs(localZ - berth.z)
        return (x <= padEdge && z <= padEdge && x + z <= padDiagonal) ||
            (x <= .22 * r && localZ >= berth.z && localZ <= -.58 * r) ||
            (abs(localX) <= .765 * r && abs(localZ) <= .66 * r)
    }

    /** Signed displacement along the station normal. Keep approaches from
     * underneath on their own side of the slab, never snap them onto the pad. */
    internal fun deckCorrection(ground: Contact, orientation: Attitude): Double {
        val y = ground.height + ShipFlightPhysics.EYE_CLEARANCE
        if (y >= SaharaRig.skidReach || y <= underside) return 0.0
        val inverse = ground.frame.inverse()
        val local = inverse.rotate(ground.offset)
        val over = overDeck(local.x, local.z)
        var lift = if (over) -ground.height else 0.0
        if (over && y < 0.0) return underside - y
        // A pilot over the edge may still have a runner on the deck.
        val toShip = orientation.inverse() * ground.frame
        val up = toShip.rotate(Vec.UP)
        val right = if (over) Vec.ZERO else toShip.rotate(Vec.RIGHT)
        val forward = if (over) Vec.ZERO else toShip.rotate(Vec.FORWARD)
        for (i in SaharaRig.legs.indices) {
            val points = SaharaRig.legs[i].sole
            for (j in points.indices) {
                val point = points[j]
                val depth = -y - (up dot point)
                if (depth > lift && (over || overDeck(local.x + (right dot point), local.z - (forward dot point)))) {
                    if (y < 0.0) return underside - y
                    lift = depth
                }
            }
        }
        return maxOf(0.0, lift)
    }

    /** Minimum outward correction for this pose. Resample after each lift because
     * translating along the centre normal changes the terrain ray at each ski. */
    internal fun skidLift(
        ground: Contact, pose: Attitude, atlas: SurfaceAtlas, settling: Boolean = false,
    ): Double {
        val body = ground.orbit.body
        val inverse = ground.frame.inverse()
        val center = inverse.rotate(ground.offset)
        val normal = inverse.rotate(ground.normal)
        val localPose = inverse * pose
        val right = localPose.rotate(Vec.RIGHT)
        val up = localPose.rotate(Vec.UP)
        val back = localPose.rotate(Vec.FORWARD) * -1.0
        fun penetration(lift: Double): Double {
            val ox = center.x + normal.x * lift
            val oy = center.y + normal.y * lift
            val oz = center.z + normal.z * lift
            var depth = Double.NEGATIVE_INFINITY
            for (i in SaharaRig.legs.indices) {
                val points = SaharaRig.legs[i].sole
                for (j in points.indices) {
                    val p = points[j]
                    val x = ox + right.x * p.x + up.x * p.y + back.x * p.z
                    val y = oy + right.y * p.x + up.y * p.y + back.y * p.z
                    val z = oz + right.z * p.x + up.z * p.y + back.z * p.z
                    val radius = sqrt(x * x + y * y + z * z)
                    val scale = if (radius > 1e-10) 1.0 / radius else 0.0
                    depth = maxOf(depth, atlas.radius(body, x * scale, y * scale, z * scale) - radius)
                }
            }
            return depth
        }

        // Only settling may lower the pilot after a tilted first contact. The
        // central plane remains the lower bound for belly and hatch clearance.
        var low = if (settling) -ground.height else maxOf(0.0, -ground.height)
        val depth = penetration(low)
        if (depth <= 1e-7) return low
        // The outermost atlas sample bounds the search even at a discontinuity.
        // Start with the measured depth, then refine from the clear side to 1 mm.
        var high = atlas.maximumRadius(body) + SaharaRig.skidReach - center.length + 1e-6
        var trial = minOf(high, low + depth + 1e-6)
        repeat(18) {
            val d = penetration(trial)
            if (d <= 1e-7) {
                high = trial
                if (d >= -.001) return high
            } else low = trial
            if (high - low <= .001) return high
            trial = (low + high) * .5
        }
        return high
    }
}
