package com.b612.echoes.input

import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.GameState
import com.b612.echoes.model.PlayerRig
import com.b612.echoes.model.Ship
import com.b612.echoes.model.ShipSystems
import com.b612.echoes.model.Signals
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.LandingController
import com.b612.echoes.physics.PlayerSurfaceLocomotion
import com.b612.echoes.physics.SurfaceAtlas
import com.b612.echoes.physics.SurfaceGeometry
import com.b612.echoes.physics.Vec
import kotlin.math.atan2

/** Signed test builds only. Spawn a walker and an already parked ship in the same
 * local frame as ordinary landings. No stored progress, camera changes or fake journal. */
internal object LandmarkDemonstration {
    const val LEAD_IN = 1.6

    fun start(mode: String, atlas: SurfaceAtlas): GameState {
        val signal = when (mode) {
            "awaken" -> Signals.primary.first { it.body == Solar.rose }
            "sunset" -> Signals.station
            "shortwave" -> Signals.shadow
            else -> error("Unknown landmark demo $mode")
        }
        val body = signal.body
        val approach = LandingController.approach(body, atlas)
        val orbit = approach.bodies.first { it.body == body }
        val frame = SurfaceGeometry.rotation(body, approach.time)
        val orientation = approach.ship.orientation
        val contact = SurfaceGeometry.contact(orbit, approach.ship.position, approach.time, atlas)
        val offset = contact.offset - contact.normal * contact.height
        val parked = approach.copy(
            ship = Ship(orbit.center + offset, SurfaceGeometry.velocity(orbit, offset), orientation),
            phase = GamePhase.ON_FOOT_SURFACE, systems = ShipSystems(), demo = true,
            landedBodyId = body.id, landedOffset = frame.inverse().rotate(offset),
            landedRotation = frame.inverse() * orientation,
        )
        val local = parked.landedRotation.inverse()
        val target = local.rotate(signal.anchor * body.radius - parked.landedOffset)
        // See the limb beside the gramophone and leave the fox sculpture clear.
        val fromProp = when (body) {
            Solar.station -> Vec(-1.64, 0.0, -2.1)
            Solar.shadow -> Vec(-4.1, 0.0, 1.5)
            else -> Vec(0.0, 0.0, 4.5)
        }
        val foot = PlayerSurfaceLocomotion.project(parked, target + local.rotate(fromProp))
        val basis = Attitude.between(Vec.UP, foot.up)
        val toward = basis.inverse().rotate(target - foot.eye)
        val player = PlayerRig(
            localPosition = foot.eye, surfaceBasis = basis, localYaw = atan2(-toward.x, -toward.z),
            hatchOpen = 1.0,
        )
        return parked.copy(player = player)
    }
}
