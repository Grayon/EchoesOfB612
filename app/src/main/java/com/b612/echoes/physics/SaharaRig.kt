package com.b612.echoes.physics

/** Dimensions in metres, in the pilot's glTF frame (+Y up, -Z forward).
 * Matches tools/ship/gear.py. Moving nodes have their origin at the pilot. */
internal object SaharaRig {
    const val SKIN_SCALE = 1.48
    private const val SKIN_DROP = .51
    private const val SKI_STROKE = .88
    const val SLEEVE_RATIO = .582
    private const val SOCKET_Y = -2.62
    private const val AXLE_Y = .15 - ShipFlightPhysics.EYE_CLEARANCE
    const val LEG_GAP = SOCKET_Y - AXLE_Y
    const val PIER_END = 9.64
    fun onPier(x: Double, z: Double) = x in 1.45..3.85 && z in 4.35..PIER_END

    /** Only hull fittings move with the larger outer shell. The flight deck stays at 1:1. */
    fun outer(x: Double, y: Double, z: Double) =
        Vec(x * SKIN_SCALE, y * SKIN_SCALE - SKIN_DROP, z * SKIN_SCALE)

    class Leg(val tag: String, side: Double, fore: Double) {
        val mount = Vec(side * 1.12, SOCKET_Y, ShipFlightPhysics.PAD_CENTER_Z - fore * .88)
        val axle = Vec(side * 1.48, AXLE_Y, ShipFlightPhysics.PAD_CENTER_Z - fore * 1.28)
        val travel = mount - axle
        val skiTip = axle.copy(z = axle.z - fore * .35)
        val floorAxis = (skiTip - mount).copy(y = 0.0)
        val floorAxisSquared = floorAxis dot floorAxis
        // Underside of gear.py's runner, in glTF axes. Sample both edges as well
        // as the keel. The rolled ends narrow and rise beyond the flat sole.
        val sole = buildList {
            fun section(dz: Double, halfWidth: Double, rise: Double) {
                val point = Vec(axle.x, -ShipFlightPhysics.EYE_CLEARANCE + rise, axle.z + dz)
                add(point)
                add(point.copy(x = point.x - halfWidth))
                add(point.copy(x = point.x + halfWidth))
            }
            section(-.476, .10, .079)
            section(-.35, .15, 0.0)
            section(0.0, .15, 0.0)
            section(.35, .15, 0.0)
            section(.445, .10, .083)
        }
    }

    val legs = listOf(
        Leg("LF", -1.0, 1.0), Leg("LA", -1.0, -1.0),
        Leg("RF", 1.0, 1.0), Leg("RA", 1.0, -1.0),
    )
    val skidReach = legs.maxOf { leg -> leg.sole.maxOf { it.length } }

    /** Both cylinders translate along their own axis. Contact travel is in vertical metres. */
    fun stroke(height: Double, compression: Double): Double {
        val h = ((height - 7.0) / 15.0).coerceIn(0.0, 1.0)
        val t = h * h * (3.0 - 2.0 * h)
        return SKI_STROKE * t + compression.coerceIn(0.0, .34) / LEG_GAP * (1.0 - t)
    }
}
