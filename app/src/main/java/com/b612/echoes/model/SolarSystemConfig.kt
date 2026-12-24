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
    val sun = Body("sun", "SUN", 140.0, 260.0, 18.0, spin = 180.0, lockable = false)
    val twilight = Body("planet_twilight", "AST-329", 15.0, 48.0, 2.5, 300.0, 215.0, phase = 1.18, tilt = 0.14, spin = 25.0)
    val rose = Body("planet_rose", "B-612", 22.0, 65.0, 3.9, 415.0, 285.0, phase = 0.42, tilt = -0.06, spin = 150.0)
    // Sahara's prograde spin and orbit give a solar day of 1 / (1/108 - 1/360) ≈ 154.3 s.
    val home = Body("planet_home", "SAHARA", 55.0, 135.0, 9.8, 540.0, 360.0, phase = 0.0, tilt = 0.0, spin = 108.0)
    val well = Body("planet_well", "WELL-05", 40.0, 105.0, 6.8, 665.0, 435.0, phase = 2.05, tilt = 0.05, spin = 185.0)
    val ring = Body("planet_ring", "RING-04", 28.0, 78.0, 4.9, 785.0, 505.0, phase = 1.26, tilt = 0.04, spin = 110.0)
    val ridge = Body("planet_ridge", "RIDGE-06", 48.0, 120.0, 8.8, 910.0, 580.0, phase = 2.48, tilt = 0.12, spin = 240.0)
    // Start opposite Sahara, behind the Sun. The station has a local deck and no gravity well.
    val station = Body("station_sun", "SUN-44", 6.2, 0.0, 0.0, 178.0, 95.0, phase = PI, tilt = -0.18, lockable = false)
    val shadow = Body(
        "planet_shadow", "B-613", 12.0, 30.0, 2.0,
        ridge.orbit + 110.0, ridge.period, ridge.phase, ridge.tilt, spin = 100.0, lockable = false,
    )
    val bodies = listOf(sun, twilight, rose, home, well, ring, ridge, station, shadow)
    fun sample(seconds: Double) = bodies.map { it.at(seconds) }
}
