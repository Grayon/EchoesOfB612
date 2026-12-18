package com.b612.echoes.physics

import com.b612.echoes.input.FlightInputState
import com.b612.echoes.model.Body
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.GameState
import com.b612.echoes.model.OrbitState
import com.b612.echoes.model.Ship
import com.b612.echoes.model.ShipSystems
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.AutopilotController.Motion
import com.b612.echoes.physics.ShipFlightPhysics as Flight
import com.b612.echoes.physics.SurfaceGeometry.Contact
import kotlin.math.PI

/** Flight never takes ownership of the camera. Only the craft's attitude is levelled. */
object LandingController {
    const val SOFT_IMPACT = 7.5
    private const val MAX_SLIP = 4.5
    private const val ALIGN_BERTH = "偏离泊位 · 请横移对准泊位再下降"

    fun nearby(state: GameState): Contact? {
        val ship = state.ship
        var closest: OrbitState? = null
        var nearest = Double.POSITIVE_INFINITY
        var distance = 0.0
        for (i in state.bodies.indices) {
            val orbit = state.bodies[i]
            if (orbit.body == Solar.sun) continue
            val d = ship.position.distanceTo(orbit.center)
            val height = d - orbit.body.radius
            if (height < nearest) {
                closest = orbit
                nearest = height
                distance = d
            }
        }
        closest ?: return null
        val body = closest.body
        if (distance > body.radius * 2.1 + 35.0) return null
        val ground = SurfaceGeometry.contact(closest, ship.position, state.time, state.terrain)
        return if (body == Solar.station) {
            ground.takeIf { it.height in -1.0..32.0 && it.slide < 25.0 }
        } else ground.takeIf { it.height < maxOf(28.0, body.radius * .8) }
    }

    fun assist(
        state: GameState, input: FlightInputState, systems: ShipSystems, contact: Contact, gravity: Vec, dt: Double,
    ): Motion = assist(state, input, systems, contact, gravity, dt, contact.orbit.body.at(state.time + dt))

    internal fun assist(
        state: GameState, input: FlightInputState, systems: ShipSystems, contact: Contact, gravity: Vec, dt: Double,
        nextOrbit: OrbitState,
    ): Motion {
        val ship = state.ship
        val n = contact.normal
        val correction = Attitude.between(ship.orientation.rotate(Vec.UP), n, .78 * dt)
        val pose = correction * ship.orientation * Attitude.axisAngle(Vec.UP, -.85 * input.yaw * dt)
        val horizontal = pose.rotate(Vec(input.right, 0.0, -input.forward).limited(1.0))
        val tangent = horizontal - n * (horizontal dot n)
        val body = contact.orbit.body
        val offBerth = body == Solar.station && contact.slide > SurfaceGeometry.BERTH_MARGIN
        val descent = input.lift.coerceIn(-1.0, 1.0) * (if (input.lift < 0) 3.8 else 5.0)
        // Ease to a hover one metre above the deck. Lateral control remains live.
        val vertical = if (offBerth) maxOf(descent, -(contact.height - 1.0).coerceAtLeast(0.0)) else descent
        val rel = tangent * 3.5 + n * vertical
        // Track the same point one tick ahead, including rotation at the *current* altitude.
        // For the fast lamplighter world, simply matching the centre velocity would skid.
        val nextFrame = SurfaceGeometry.rotation(body, state.time + dt)
        val nextPoint = nextOrbit.center +
            nextFrame.rotate(contact.frame.inverse().rotate(contact.offset))
        val goal = (nextPoint - ship.position) * (1.0 / dt) + rel
        val nav = when {
            offBerth && descent < 0 && (systems.notice != ALIGN_BERTH || systems.noticeUntil <= state.time + dt) ->
                systems.announce(ALIGN_BERTH, state.time)
            !offBerth && systems.notice == ALIGN_BERTH -> systems.copy(notice = null)
            else -> systems
        }
        val active = nav.copy(
            mode = FlightSubMode.LANDING_ASSIST, braking = false, velocityMatched = false,
            lockedBodyId = if (systems.lockedBodyId == body.id) body.id else null,
        )
        return AutopilotController.propel(ship, active, pose, gravity, (goal - ship.velocity) * (1.0 / dt), dt)
    }

    fun contacts(
        state: GameState, moved: Ship, time: Double, systems: ShipSystems, input: FlightInputState,
    ): GameState = contacts(state, moved, time, systems, input, Solar.sample(time))

    internal fun contacts(
        state: GameState, moved: Ship, time: Double, systems: ShipSystems, input: FlightInputState,
        bodies: List<OrbitState>,
    ): GameState {
        var ship = moved
        var status = systems
        for (i in bodies.indices) {
            val orbit = bodies[i]
            val body = orbit.body
            val station = body == Solar.station
            val reach = when (body) {
                Solar.sun -> body.radius + Flight.EYE_CLEARANCE
                Solar.station -> SurfaceGeometry.stationReach
                else -> state.terrain.maximumRadius(body) + SaharaRig.skidReach
            }
            if (ship.position.distanceTo(orbit.center) > reach) continue
            val ground = SurfaceGeometry.contact(orbit, ship.position, time, state.terrain)
            val correction = when (body) {
                Solar.sun -> maxOf(0.0, -ground.height)
                Solar.station -> SurfaceGeometry.deckCorrection(ground, ship.orientation)
                else -> SurfaceGeometry.skidLift(ground, ship.orientation, state.terrain)
            }
            if (correction == 0.0) continue
            val normal = if (correction < 0.0) ground.normal * -1.0 else ground.normal
            val offBerth = station && (ground.slide > SurfaceGeometry.BERTH_MARGIN || correction < 0.0)
            val relative = ship.velocity - ground.groundVelocity
            val speed = relative dot normal
            val impact = maxOf(0.0, -speed)
            val tangent = relative - normal * speed
            val upright = (ship.orientation.rotate(Vec.UP) dot normal) > .72
            val corrected = ground.offset + ground.normal * correction
            // A dot product of two normalized, tilted axes can round 7.5 up by an ulp.
            val hard = impact > SOFT_IMPACT + 1e-9
            if (body != Solar.sun && !offBerth && input.lift <= .1 && speed <= .5 &&
                !hard && tangent.length <= MAX_SLIP && upright
            ) {
                val aligned = Attitude.between(ship.orientation.rotate(Vec.UP), normal) * ship.orientation
                // Levelling rotates every shoe around the pilot. Verify the parked
                // attitude too, before freezing its offset in the rotating frame.
                val support = if (station) -ground.height
                    else SurfaceGeometry.skidLift(ground, aligned, state.terrain, settling = true)
                val parked = ground.offset + normal * support
                val pad = if (body == Solar.home) Flight.padShip(time, bodies) else null
                val atPad = pad != null && (ship.position - pad.position).length < .65
                val settled = if (atPad) requireNotNull(pad) else Ship(
                    orbit.center + parked, SurfaceGeometry.velocity(orbit, parked), aligned,
                )
                return state.copy(
                    time = time, bodies = bodies, ship = settled, phase = GamePhase.LANDED_IDLE,
                    player = Flight.seatedRig, systems = status.idle().copy(impactTime = time, impactSpeed = impact),
                    landedBodyId = body.id,
                    landedOffset = if (atPad) Vec.ZERO else ground.frame.inverse().rotate(parked),
                    landedRotation = if (atPad) Attitude() else ground.frame.inverse() * aligned,
                )
            }
            // A fast impact returns part of the normal energy. A glancing hit
            // dissipates slip without pinning the ship or changing the view.
            val bounce = if (hard) .37 else if (offBerth) 0.0 else .15
            ship = ship.copy(
                position = orbit.center + corrected,
                velocity = ship.velocity + normal * ((1.0 + bounce) * impact) - tangent * .10,
            )
            if (hard) {
                status = status.copy(
                    mode = FlightSubMode.MANUAL, impactTime = time, impactSpeed = impact,
                    velocityMatched = false, braking = false,
                ).announce(if (offBerth) "偏离泊位 · 触地过快，起落架反弹" else "触地过快 · 起落架反弹", time)
            } else if (offBerth && (status.notice != ALIGN_BERTH || status.noticeUntil <= time)) {
                status = status.announce(ALIGN_BERTH, time)
            }
        }
        return state.copy(
            time = time, bodies = bodies, ship = ship, phase = GamePhase.COCKPIT_FLIGHT,
            player = Flight.seatedRig, systems = status, landedBodyId = null,
            landedOffset = Vec.ZERO, landedRotation = Attitude(),
        )
    }

    /** A powered hover above the landmark, with descent left to the pilot. */
    fun approach(body: Body = Solar.rose, atlas: SurfaceAtlas = SurfaceAtlas.SPHERES, time: Double = 0.0): GameState {
        val bodies = Solar.sample(time)
        val orbit = bodies.firstOrNull { it.body == body } ?: body.at(time)
        val frame = SurfaceGeometry.rotation(body, time)
        val station = body == Solar.station
        // Keep the exit clear of the camp. The visitor must approach the scarf on foot.
        val localUp = when (body) {
            Solar.station -> Vec.UP
            Solar.shadow -> Vec(.06, 1.0, .91).unit()
            else -> Vec(0.0, 1.0, .49).unit()
        }
        val ground = if (station) SurfaceGeometry.berth else localUp * atlas.radius(body, localUp)
        val offset = frame.rotate(ground + localUp * (Flight.EYE_CLEARANCE + 12.0))
        val facing = if (station) Attitude.axisAngle(Vec.UP, PI) else Attitude.between(Vec.UP, localUp)
        return GameState(
            time = time, bodies = bodies, phase = GamePhase.COCKPIT_FLIGHT,
            ship = Ship(orbit.center + offset, SurfaceGeometry.velocity(orbit, offset), frame * facing),
            systems = ShipSystems(mode = FlightSubMode.LANDING_ASSIST, headlightsOn = true),
            landedBodyId = null, terrain = atlas,
        )
    }
}
