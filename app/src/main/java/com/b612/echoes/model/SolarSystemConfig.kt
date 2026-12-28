package com.b612.echoes.model

import com.b612.echoes.physics.Vec
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class Body(
    val id: String,
    val displayName: String,
    val radius: Double,
    val soi: Double,
    val gravity: Double,
    val orbit: Double = 0.0,
    val period: Double = 0.0,
    val phase: Double = 0.0,
    val tilt: Double = 0.0,
    val spin: Double = 0.0,
    val lockable: Boolean = true,
) {
    private val omega = if (period == 0.0) 0.0 else 2.0 * PI / period
    private val side = Vec(cos(tilt), sin(tilt), 0.0)
    // Spin belongs to SurfaceGeometry. The Sun's centre and velocity never change.
    private val stationary = if (omega == 0.0) orbitAt(0.0) else null

    fun at(seconds: Double): OrbitState = stationary ?: orbitAt(seconds)

    private fun orbitAt(seconds: Double): OrbitState {
        val angle = phase + seconds * omega
        val x = sin(angle) * orbit
        val z = cos(angle) * orbit
        // Keep the component operations in the original order, including signed zero.
        val center = Vec(side.x * x + 0.0, side.y * x + 0.0, side.z * x + z)
        val velocity = Vec((side.x * z - 0.0) * omega, (side.y * z - 0.0) * omega, (side.z * z - x) * omega)
        return OrbitState(this, center, velocity)
    }
}

data class OrbitState(val body: Body, val center: Vec, val velocity: Vec)

object SolarSystemConfig {
    val sun = Body("sun", "SUN", 180.0, 2400.0, 10.5, spin = 300.0, lockable = false)
    // Both angular and linear speeds decrease outwards. The six worlds retain
    // their authored day lengths and the transfer windows used by the flight tour.
    val twilight = Body("planet_twilight", "AST-329", 28.0, 150.0, 3.8, 440.0, 105.0, phase = 1.18, tilt = 0.14, spin = 128.0)
    val rose = Body("planet_rose", "B-612", 40.0, 210.0, 5.4, 600.0, 150.0, phase = 0.42, tilt = -0.06, spin = 220.0)
    // Sahara's prograde spin and orbit give a calm solar day of 1 / (1/150 - 1/210) = 525.0 s.
    val home = Body("planet_home", "SAHARA", 90.0, 400.0, 9.8, 780.0, 210.0, phase = 0.0, tilt = 0.0, spin = 150.0)
    val well = Body("planet_well", "WELL-05", 66.0, 300.0, 7.4, 970.0, 265.0, phase = 2.05, tilt = 0.05, spin = 260.0)
    val ring = Body("planet_ring", "RING-04", 48.0, 230.0, 5.8, 1150.0, 320.0, phase = 1.26, tilt = 0.04, spin = 210.0)
    val ridge = Body("planet_ridge", "RIDGE-06", 78.0, 340.0, 9.2, 1340.0, 380.0, phase = 2.48, tilt = 0.12, spin = 310.0)
    // Start behind the Sun. T = 2π√(r³/μ) ≈ 38.067 s with μ = g☉ R☉².
    // The 38 s orbit requires just 0.0222 m/s² above solar gravity at the station centre.
    val station = Body("station_sun", "SUN-44", 6.2, 0.0, 0.0, 232.0, 38.0, phase = PI, tilt = -0.18, lockable = false)
    val shadow = Body(
        "planet_shadow", "B-613", 22.0, 110.0, 3.2,
        ridge.orbit + 165.0, ridge.period, ridge.phase, ridge.tilt, spin = 240.0, lockable = false,
    )
    val bodies = listOf(sun, twilight, rose, home, well, ring, ridge, station, shadow)
    fun sample(seconds: Double) = bodies.map { it.at(seconds) }
}
