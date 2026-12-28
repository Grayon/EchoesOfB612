package com.b612.echoes.physics

import com.b612.echoes.input.FlightInputState
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.GameState
import com.b612.echoes.model.PlayerRig
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.ShipFlightPhysics as Flight
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/** Feet belong to the rotating world. Nothing in this class drives the HMD pose. */
object PlayerSurfaceLocomotion {
    const val STANDING_HEIGHT = 1.43
    const val WALK_SPEED = 3.5
    const val BLINK_SECONDS = .15
    const val SNAP_TURN_REPEAT_SECONDS = 0.38
    private const val JUMP_SPEED = 3.2
    private const val MAX_TELEPORT = 10.0
    private const val MAX_TELEPORT_VERTICAL = 18.0

    data class Ground(val eye: Vec, val up: Vec) {
        val feet get() = eye - up * STANDING_HEIGHT
    }

    /** A continuous path from the octagonal berth over the real footbridge. */
    private fun stationGround(state: GameState, p: Vec): Ground {
        val local = state.landedRotation.rotate(p) + state.landedOffset
        val dock = SurfaceGeometry.berth
        val offset = local.copy(y = 0.0) - dock
        // Taper the last metre of the pad towards the bridge. Nearest-point
        // projection alone can trap straight-ahead walking on the octagon rim.
        val foot = if (offset.z > 2.6 && local.z < -3.8 && abs(offset.x) <= 1.9) {
            val half = 1.04 + .85 * (3.60 - offset.z).coerceIn(0.0, 1.0)
            Vec(dock.x + offset.x.coerceIn(-half, half), 0.0, local.z)
        } else {
            val onPad = dock + offset.limited(3.64)
            val bridge = Vec(local.x.coerceIn(dock.x - 1.04, dock.x + 1.04), 0.0, local.z.coerceIn(dock.z, -3.5))
            val terrace = Vec(local.x.coerceIn(-4.45, 4.45), 0.0, local.z.coerceIn(-3.8, 3.8))
            // Equal distances prefer the pad, then the bridge, as at shared edges.
            val padDistance = onPad.distanceTo(local)
            val bridgeDistance = bridge.distanceTo(local)
            val terraceDistance = terrace.distanceTo(local)
            when {
                padDistance <= bridgeDistance && padDistance <= terraceDistance -> onPad
                bridgeDistance <= terraceDistance -> bridge
                else -> terrace
            }
        }
        val pose = state.landedRotation.inverse()
        return Ground(pose.rotate(foot + Vec.UP * STANDING_HEIGHT - state.landedOffset), Vec.UP)
    }

    private fun clearOfLegs(candidate: Vec): Vec {
        if (abs(candidate.x) > 2.1 || abs(candidate.z) > 2.55 || candidate.y < -5.0) return candidate
        // Capsule around the leaning oleo and the ski, including shoulder clearance.
        var p = candidate
        val clearance = .36
        for (i in SaharaRig.legs.indices) {
            val leg = SaharaRig.legs[i]
            val a = leg.mount
            val axis = leg.floorAxis
            val along = (p.x - a.x) * axis.x + (p.z - a.z) * axis.z
            val t = (along / leg.floorAxisSquared).coerceIn(0.0, 1.0)
            val x = a.x + axis.x * t
            val z = a.z + axis.z * t
            val dx = p.x - x
            val dz = p.z - z
            val distance = sqrt(dx * dx + dz * dz)
            if (distance < clearance) {
                val dir = if (distance < 1e-7) Vec.RIGHT * sign(a.x) else Vec(dx, 0.0, dz) * (1.0 / distance)
                p = Vec(x, p.y, z) + dir * clearance
            }
        }
        return p
    }

    private fun onPier(p: Vec) = SaharaRig.onPier(p.x, p.z)

    /** Project a point, expressed in the parked ship's frame, onto the GLB surface. */
    fun project(state: GameState, candidate: Vec): Ground {
        val body = requireNotNull(state.landedBody)
        val p = clearOfLegs(candidate)
        if (body == Solar.station) return stationGround(state, p)
        if (state.onHomePad && p.y > -6.0 && (hypot(p.x, p.z - Flight.PAD_CENTER_Z) < 4.95 || onPier(p))) {
            return Ground(p.copy(y = Flight.SURFACE_EYE_Y), Vec.UP)
        }
        val center = if (state.onHomePad) Vec.UP * -(body.radius + Flight.EYE_CLEARANCE)
            else state.landedRotation.inverse().rotate(state.landedOffset * -1.0)
        val n = (p - center).unit().let { if (it == Vec.ZERO) Vec.UP else it }
        val radius = state.terrain.radius(body, state.landedRotation.rotate(n))
        return Ground(center + n * (radius + STANDING_HEIGHT), n)
    }

    /** Local aim offsets are in the observer's own tangent frame, even at the antipode. */
    fun aimPoint(state: GameState, offset: Vec): Ground {
        val player = state.player
        val delta = player.localOrientation.rotate(offset.copy(y = 0.0).limited(MAX_TELEPORT))
        return project(state, player.localPosition + delta)
    }

    fun distanceToBeam(p: Vec) = p.distanceTo(Flight.BOARDING_RING)

    fun canBoard(state: GameState): Boolean {
        val player = state.player
        return state.phase == GamePhase.ON_FOOT_SURFACE &&
            player.blinkDestination == null && player.jumpHeight == 0.0 &&
            (distanceToBeam(player.localPosition) <= 5.5 || (state.onHomePad && onPier(player.localPosition)))
    }

    fun isBoarding(state: GameState, rig: PlayerRig): Boolean =
        rig.blinkDestination == null && rig.jumpHeight == 0.0 &&
            (distanceToBeam(rig.localPosition) <= Flight.BEAM_TRIGGER_RADIUS ||
                (state.onHomePad && rig.localPosition.distanceTo(Flight.STARBOARD_MARK) <= Flight.BEAM_TRIGGER_RADIUS))

    fun step(state: GameState, input: FlightInputState, dt: Double): PlayerRig {
        val prev = state.player
        val now = state.time + dt
        val body = requireNotNull(state.landedBody)
        val yawAxis = input.yaw.coerceIn(-1.0, 1.0)
        val absYaw = abs(yawAxis)
        val remainingCooldown = (prev.turnCooldown - dt).coerceAtLeast(0.0)
        val released = absYaw < 0.25
        val pressed = absYaw > 0.55
        val snapRepeatReady = prev.turnLatched && remainingCooldown <= 1e-9
        val snapTrigger = state.settings.snapTurn && input.snapTurnStep == 0 &&
            pressed && (!prev.turnLatched || snapRepeatReady)
        val turn = when {
            input.snapTurnStep != 0 -> input.snapTurnStep.coerceIn(-1, 1) * (PI / 6.0)
            !state.settings.snapTurn -> yawAxis * 1.75 * dt
            snapTrigger -> sign(yawAxis) * (PI / 6.0)
            else -> 0.0
        }
        val yaw = atan2(sin(prev.localYaw - turn), cos(prev.localYaw - turn))
        val latched = when {
            released -> false
            pressed -> true
            else -> prev.turnLatched
        }
        val cooldown = when {
            !state.settings.snapTurn || released -> 0.0
            snapTrigger -> SNAP_TURN_REPEAT_SECONDS
            input.snapTurnStep != 0 && pressed && !prev.turnLatched -> SNAP_TURN_REPEAT_SECONDS
            latched -> remainingCooldown
            else -> 0.0
        }
        val next = if (yaw == prev.localYaw && latched == prev.turnLatched &&
            cooldown == prev.turnCooldown && prev.hatchOpen == 1.0
        ) prev else prev.copy(
            localYaw = yaw,
            turnLatched = latched,
            turnCooldown = cooldown,
            hatchOpen = 1.0,
        )

        if (state.phase == GamePhase.ON_FOOT_SURFACE && prev.blinkDestination == null && prev.jumpHeight == 0.0) {
            // Explicit boarding can recall a seated explorer anywhere on this surface.
            val up = prev.surfaceBasis.rotate(Vec.UP)
            val destination = when {
                input.board || ((input.interact || input.disembark) && canBoard(state)) -> Flight.BOARDING_RING
                input.stepForward -> aimPoint(state.copy(player = next), Vec.FORWARD * 3.5).eye
                else -> input.teleportTarget?.takeIf { target ->
                    val delta = target - prev.localPosition
                    val vertical = delta dot up
                    val horizontal = (delta - up * vertical).length
                    horizontal <= MAX_TELEPORT + .01 && abs(vertical) <= MAX_TELEPORT_VERTICAL
                }
            }
            if (destination != null) return next.copy(blinkStart = now, blinkDestination = destination)
        }
        if (prev.blinkDestination != null && now - prev.blinkStart < BLINK_SECONDS / 2) return next
        val aimingTeleport = !state.settings.smoothMovement && input.teleportAim != null
        val wanted = prev.blinkDestination ?: if (aimingTeleport || (input.right == 0.0 && input.forward == 0.0)) prev.localPosition
            else {
                val move = Vec(input.right, 0.0, -input.forward).limited(1.0)
                prev.localPosition + next.localOrientation.rotate(move) * (WALK_SPEED * dt)
            }
        // The tractor beam terminates at a fixed opening, even on an incline.
        // A nearby ridge must not project the requested boarding point away from it.
        val ground = if (prev.blinkDestination == Flight.BOARDING_RING)
            Ground(Flight.BOARDING_RING, Vec.UP) else project(state, wanted)
        // Parallel transport preserves heading at the poles without Euler-angle flips.
        val up = prev.surfaceBasis.rotate(Vec.UP)
        val basis = Attitude.between(up, ground.up) * prev.surfaceBasis
        val canJump = hypot(wanted.x, wanted.z) > 1.95 || wanted.y < -5.0
        val initial = if (input.jump && canJump && prev.jumpHeight == 0.0) JUMP_SPEED else prev.verticalSpeed
        val g = if (body == Solar.station) 4.9 else body.gravity
        val h = (prev.jumpHeight + initial * dt - .5 * g * dt * dt).coerceAtLeast(0.0)
        return next.copy(
            localPosition = ground.eye + ground.up * h,
            surfaceBasis = basis, jumpHeight = h, verticalSpeed = if (h == 0.0) 0.0 else initial - g * dt,
            blinkDestination = null,
        )
    }
}
