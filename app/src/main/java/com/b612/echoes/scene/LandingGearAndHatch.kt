package com.b612.echoes.scene

import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.GameState
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.LandingController
import com.b612.echoes.physics.SaharaRig
import com.b612.echoes.physics.ShipFlightPhysics
import com.b612.echoes.physics.Vec
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

internal fun Entity.requireShipPart(name: String) =
    checkNotNull(findEntity(name)) { "Sahara.glb is missing $name" }

/** Each spring sleeve and each shoe slides rigidly into its own socket. */
internal class LandingGearAndHatch(model: Entity, ship: Entity) {
    private val port = model.requireShipPart("PortDoor")
    private val starboard = model.requireShipPart("StarDoor")
    private class Joint(model: Entity, val leg: SaharaRig.Leg) {
        val sleeve = model.requireShipPart("Oleo" + leg.tag)
        val ski = model.requireShipPart("Ski" + leg.tag)
    }
    private val gear = SaharaRig.legs.map { Joint(model, it) }
    private val sight = ship.fxModel(
        "LandingSight", Facets().apply {
            arc(Vec.ZERO, .427, .007, .002, segments = 64)
            for (i in 0..3) arc(Vec.ZERO, .45, .013, .003, i * PI / 2 - .15, i * PI / 2 + .15, 6)
        }.mesh("LandingSight"), 0xffb258, at = Vec(0.0, -1.009, -.44),
    ).apply { pose.quaternion = Attitude.axisAngle(Vec.RIGHT, -PI / 2).quat() }

    private val sparks = ship.fxModel(
        "ContactSparks", Facets().apply {
            for (leg in SaharaRig.legs) {
                repeat(8) { i ->
                    val tilt = Attitude.axisAngle(Vec.UP, i * 2.4) * Attitude.axisAngle(Vec.RIGHT, .55 + .12 * i)
                    box(leg.axle.copy(y = .02) + tilt.rotate(Vec.UP * .25),
                        Vec(.012, .06 + .012 * i, .012), tilt)
                }
            }
        }.mesh("ContactSparks"), 0xffab44, intensity = 1.8f,
    )
    private var lastStroke = Double.NaN
    private var lastOpen = Double.NaN

    fun draw(state: GameState) {
        val open = state.player.hatchOpen
        if (open != lastOpen) {
            port.pose.position = Vector3(-1.12f * open.toFloat(), 0f, 0f)
            starboard.pose.position = Vector3(1.12f * open.toFloat(), 0f, 0f)
            lastOpen = open
        }
        val assist = state.systems.mode == FlightSubMode.LANDING_ASSIST
        if (sight.selfEnabled != assist) sight.enabled = assist
        val age = state.time - state.systems.impactTime
        val speed = state.systems.impactSpeed
        val hard = speed > LandingController.SOFT_IMPACT + 1e-9
        val flash = hard && age in 0.0..0.32
        if (sparks.selfEnabled != flash) sparks.enabled = flash
        if (flash) sparks.pose.position = Vec.UP.times(-ShipFlightPhysics.EYE_CLEARANCE + .08 + 3.0 * age - 7.0 * age * age).vector()
        val compression = if (age in 0.0..0.75) minOf(.34, .05 * speed) *
            exp(-5.4 * age) * sin(19 * age).coerceAtLeast(0.0) else 0.0
        val height = if (state.phase == GamePhase.COCKPIT_FLIGHT) LandingController.nearby(state)?.height ?: 35.0 else 0.0
        val stroke = SaharaRig.stroke(height, compression)
        if (stroke == lastStroke) return
        for (joint in gear) {
            val offset = joint.leg.travel * stroke
            joint.ski.pose.position = offset.vector()
            joint.sleeve.pose.position = (offset * SaharaRig.SLEEVE_RATIO).vector()
        }
        lastStroke = stroke
    }
}
