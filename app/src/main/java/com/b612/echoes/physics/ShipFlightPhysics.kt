package com.b612.echoes.physics

import com.b612.echoes.input.FlightInputState
import com.b612.echoes.model.Body
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.GameState
import com.b612.echoes.model.OrbitState
import com.b612.echoes.model.PlayerRig
import com.b612.echoes.model.Ship
import com.b612.echoes.model.ShipSystems
import com.b612.echoes.model.Signals
import com.b612.echoes.model.SolarSystemConfig
import kotlin.math.PI
import kotlin.math.pow

object ShipFlightPhysics {
    const val MAX_SPEED = 160.0
    const val ACCELERATION = 22.0
    /** Seated eye to the common skid and Harbor deck plane in Sahara.glb, in metres. */
    const val EYE_CLEARANCE = 4.20
    private const val TURN_RATE = 0.56 // radians/s
    private const val BOARDING_DURATION = 1.6
    private const val DISEMBARK_DURATION = 1.55
    private val stepDamping = 0.62.pow(FlightSimulation.STEP * 60.0)
    internal val seatedRig = PlayerRig()

    /** Exact ship-local glTF (Y-up, -Z forward) anchor points matching rebuilt bubble-canopy Sahara.glb. */
    const val PAD_CENTER_Z = 0.45
    const val BEAM_TRIGGER_RADIUS = 0.95
    const val SURFACE_EYE_Y = -2.77
    // Keep the full rudder above the horizon and a direct path between the aft skis.
    val PIER_START = Vec(2.88, SURFACE_EYE_Y, SaharaRig.PIER_END - .60)
    const val PIER_START_YAW = 0.24
    val STARBOARD_MARK = Vec(2.10, SURFACE_EYE_Y, -0.35)
    val BOARDING_RING = Vec(0.0, SURFACE_EYE_Y, -0.44)
    val BOARDING_MIDWAY = Vec(0.0, -1.51, -0.44)
    val BOARDING_ENTRY = Vec(0.0, -0.22, -0.44)
    private val starboardTurn = Vec(1.25, SURFACE_EYE_Y, PAD_CENTER_Z)
    val DISEMBARK_END = Vec(0.0, SURFACE_EYE_Y, -1.79)
    private const val BOARD_RING_TIME = 0.24
    private const val MIDWAY = 0.48
    private const val BOARD_ENTRY_TIME = 0.68
    private const val EXIT_ENTRY_TIME = 0.22
    private const val EXIT_RING_TIME = 0.72

    const val STATION_REVEAL_DISTANCE = 195.0
    const val SHADOW_REVEAL_UNLIT = 95.0
    const val SHADOW_REVEAL_HEADLIGHTS = 160.0
    const val SHADOW_RADIO_UNLIT = 65.0
    const val SHADOW_RADIO_HEADLIGHTS = 115.0

    /** Eye-to-centre distance in simulation metres, before distant objects are scaled for rendering. */
    fun isEasterEggVisible(body: Body, distanceMeters: Double, headlightsOn: Boolean): Boolean = when (body) {
        SolarSystemConfig.station -> distanceMeters <= STATION_REVEAL_DISTANCE
        SolarSystemConfig.shadow -> {
            val range = if (headlightsOn) SHADOW_REVEAL_HEADLIGHTS else SHADOW_REVEAL_UNLIT
            distanceMeters <= range
        }
        else -> true
    }

    fun shadowRadioVisibility(distanceMeters: Double, headlightsOn: Boolean): Double {
        val range = if (headlightsOn) SHADOW_RADIO_HEADLIGHTS else SHADOW_RADIO_UNLIT
        return 1.0 - smoothStep(25.0, range, distanceMeters)
    }

    // Morning longitude and colatitude put the pad at 30.4° N. Turn the whole harbor
    // around its local normal so the pier faces the rising Sun behind the ship.
    internal val launchPose = Attitude.axisAngle(Vec.UP, -1.23) *
        Attitude.axisAngle(Vec.RIGHT, -1.04) * Attitude.axisAngle(Vec.UP, 0.96)

    /** Exact world-space parked ship pose on the home planet wooden harbor pad. */
    fun padShip(seconds: Double = 0.0, bodies: List<OrbitState> = SolarSystemConfig.sample(seconds)): Ship {
        val home = bodies.first { it.body == SolarSystemConfig.home }
        val pose = SurfaceGeometry.rotation(home.body, seconds)
        val offset = pose.rotate(Vec.UP) * (home.body.radius + EYE_CLEARANCE)
        return Ship(home.center + offset, SurfaceGeometry.velocity(home, offset), pose)
    }

    /** Start the Rose showcase on the day side, looking back at the illuminated terrain. */
    fun approachingRose(seconds: Double = 0.0): GameState =
        approachingBody(SolarSystemConfig.rose, standoffMeters = 78.0, seconds = seconds, sunward = true)

    /** Orient towards the body and match its velocity. Long cruise starts stay outside its orbit. */
    fun approachingBody(
        body: Body,
        standoffMeters: Double = (body.radius * 2.8).coerceAtLeast(30.0),
        seconds: Double = 0.0,
        sunward: Boolean = false,
    ): GameState {
        val bodies = SolarSystemConfig.sample(seconds)
        val target = bodies.first { it.body == body }
        val sunDir = (Vec.ZERO - target.center).unit()
        val fromBody = if (sunward) sunDir else sunDir * -1.0
        val approachDir = if (body == SolarSystemConfig.station) {
            (Attitude.axisAngle(Vec.UP, -0.62).rotate(fromBody) + Vec.UP * 0.28).unit()
        } else {
            (Attitude.axisAngle(Vec.UP, 0.72).rotate(fromBody) + Vec.UP * 0.24).unit()
        }
        val shipPos = target.center + approachDir * (target.body.radius + standoffMeters)
        val forward = (target.center - shipPos).unit()
        val right = (forward cross Vec.UP).unit()
        val up = (right cross forward).unit()
        val pose = orientationFromBasis(right, up, forward * -1.0)
        return GameState(
            time = seconds,
            bodies = bodies,
            ship = Ship(shipPos, target.velocity, pose),
            phase = GamePhase.COCKPIT_FLIGHT,
            player = seatedRig,
            systems = ShipSystems(headlightsOn = body == SolarSystemConfig.shadow),
            landedBodyId = null,
        )
    }

    /** Candidate shown until the pilot confirms a persistent target. */
    fun forwardTargetLock(state: GameState) = AutopilotController.candidate(state)

    fun autopilotDemo(): GameState {
        val start = approachingBody(SolarSystemConfig.rose, 410.0)
        val ship = start.ship
        return start.copy(
            ship = ship.copy(
                velocity = ship.velocity + ship.orientation.rotate(Vec.RIGHT) * 18.0,
                orientation = ship.orientation * Attitude.axisAngle(Vec.UP, 0.24),
            ),
            systems = ShipSystems(
                lockedBodyId = SolarSystemConfig.rose.id,
                mode = FlightSubMode.AUTOPILOT_ALIGN,
            ),
        )
    }

    /** Starts seated on the launch pad (used by cockpit demo mode & flight unit tests). */
    fun onPad(seconds: Double = 0.0): GameState {
        val bodies = SolarSystemConfig.sample(seconds)
        val ship = padShip(seconds, bodies)
        return GameState(
            time = seconds,
            bodies = bodies,
            ship = ship,
            phase = GamePhase.LANDED_IDLE,
            player = seatedRig,
            landedBodyId = SolarSystemConfig.home.id,
        )
    }

    /** Default launch state: standing on the wooden launch pier looking at The Desert. */
    fun onPier(seconds: Double = 0.0): GameState {
        val bodies = SolarSystemConfig.sample(seconds)
        val ship = padShip(seconds, bodies)
        return GameState(
            time = seconds,
            bodies = bodies,
            ship = ship,
            phase = GamePhase.ON_FOOT_SURFACE,
            player = PlayerRig(localPosition = PIER_START, localYaw = PIER_START_YAW, hatchOpen = 1.0),
            landedBodyId = SolarSystemConfig.home.id,
        )
    }

    /** The boarding demo resumes on the bottom-entry path at the inspection point. */
    fun boardingMidway(seconds: Double = 0.0): GameState = onPier(seconds).copy(
        phase = GamePhase.BOARDING_BEAM,
        player = PlayerRig(
            localPosition = BOARDING_MIDWAY,
            hatchOpen = 1.0,
            transition = MIDWAY,
            transitionFrom = BOARDING_RING,
        ),
    )

    /** Keep the seat clear for the vertical glide through the open floor hatch. */
    fun pilotSeatStowFactor(phase: GamePhase, transition: Double): Double = when (phase) {
        GamePhase.BOARDING_BEAM -> smoothStep(0.0, 0.22, transition) - smoothStep(BOARD_ENTRY_TIME, 0.98, transition)
        GamePhase.DISEMBARKING -> smoothStep(0.0, EXIT_ENTRY_TIME, transition) - smoothStep(EXIT_RING_TIME, 1.0, transition)
        GamePhase.ON_FOOT_SURFACE, GamePhase.LANDED_IDLE, GamePhase.COCKPIT_FLIGHT -> 0.0
    }

    // Pilot's pivot is the seated eye. Keep both transforms testable without an ECS or a headset.
    internal fun pilotSeatOffset(stow: Double) = Vec(0.0, -0.18 * stow, 0.35 * stow)
    internal fun pilotSeatTilt(stow: Double) = Attitude.axisAngle(Vec.RIGHT, -0.35 * stow)

    fun integrate(ship: Ship, control: FlightInputState, gravity: Vec, dt: Double): Ship =
        integrate(ship, control, gravity, dt, control.thrust)

    private fun integrate(ship: Ship, control: FlightInputState, gravity: Vec, dt: Double, axes: Vec): Ship {
        if (!dt.isFinite() || dt <= 0.0) return ship
        val steering = control.yaw.coerceIn(-1.0, 1.0)
        val yawRate = if (control.rollMode) 0.0 else -steering
        val rollRate = if (control.rollMode) -steering else -control.roll.coerceIn(-1.0, 1.0)
        // Vec equality distinguishes -0.0 from 0.0 on the inverted axes.
        val desired = if (control.pitch == 0.0 && yawRate == 0.0 && rollRate == 0.0) Vec.ZERO
            else Vec(control.pitch.coerceIn(-1.0, 1.0), yawRate, rollRate) * TURN_RATE
        val damping = if (dt == FlightSimulation.STEP) stepDamping else 0.62.pow(dt * 60.0)
        val damped = ship.angularVelocity * damping + desired * (1.0 - damping)
        val angular = if (desired == Vec.ZERO && damped.length < 0.004) Vec.ZERO else damped
        val pose = ship.orientation * Attitude.axisAngle(angular, angular.length * dt)
        val thrust = pose.rotate(axes) * ACCELERATION
        val velocity = (ship.velocity + (thrust + gravity) * dt).limited(MAX_SPEED)
        return Ship(ship.position + velocity * dt, velocity, pose, angular)
    }

    fun step(raw: GameState, input: FlightInputState, dt: Double): GameState {
        // A zero-duration hatch preview evaluates its curve at a supplied phase.
        // Flight controllers need a positive interval for velocity tracking.
        if (!dt.isFinite() || dt < 0.0) return raw
        if (dt == 0.0 && raw.phase != GamePhase.BOARDING_BEAM && raw.phase != GamePhase.DISEMBARKING) return raw
        val moved = advanceMotion(raw, input, dt.coerceAtMost(FlightSimulation.MAX_FRAME_SECONDS))
        return Signals.advance(moved, input)
    }

    private fun advanceMotion(raw: GameState, input: FlightInputState, dt: Double): GameState {
        val previous = raw.settings
        val state = if (input.toggleMovement || input.toggleTurning || input.toggleMR) raw.copy(
            settings = previous.copy(
                smoothMovement = previous.smoothMovement xor input.toggleMovement,
                snapTurn = previous.snapTurn xor input.toggleTurning,
                mixedReality = previous.mixedReality xor input.toggleMR,
            )
        ) else raw
        val nextTime = state.time + dt
        val visit = Signals.byId[input.visit]
        if (visit != null) {
            val arrival = if (visit.body == SolarSystemConfig.home) onPad(nextTime)
                else LandingController.approach(visit.body, state.terrain, nextTime)
            return arrival.copy(terrain = state.terrain, journal = state.journal, settings = state.settings, demo = true)
        }
        val systems = if (input.toggleHeadlights) {
            state.systems.copy(headlightsOn = !state.systems.headlightsOn)
        } else {
            state.systems
        }
        if (input.returnToPad) {
            return onPier(nextTime).copy(systems = systems.idle(), settings = state.settings,
                terrain = state.terrain, journal = state.journal, demo = state.demo)
        }
        return when (state.phase) {
            GamePhase.ON_FOOT_SURFACE -> stepOnFoot(state, input, nextTime, dt, systems)
            GamePhase.BOARDING_BEAM -> stepBoardingBeam(state, nextTime, dt, systems)
            GamePhase.LANDED_IDLE -> stepLandedIdle(state, input, nextTime, dt, systems)
            GamePhase.DISEMBARKING -> stepDisembarking(state, nextTime, dt, systems)
            GamePhase.COCKPIT_FLIGHT -> stepFlight(state, input, nextTime, dt, systems)
        }
    }

    private fun parkedShipFor(state: GameState, nextTime: Double, bodies: List<OrbitState>): Ship {
        if (state.onHomePad) return padShip(nextTime, bodies)
        val target = bodies.first { it.body.id == state.landedBodyId }
        val frame = SurfaceGeometry.rotation(target.body, nextTime)
        val offset = frame.rotate(state.landedOffset)
        return Ship(target.center + offset, SurfaceGeometry.velocity(target, offset), frame * state.landedRotation)
    }

    private fun stepOnFoot(
        state: GameState,
        input: FlightInputState,
        nextTime: Double,
        dt: Double,
        systems: ShipSystems,
    ): GameState {
        val bodies = SolarSystemConfig.sample(nextTime)
        val ship = parkedShipFor(state, nextTime, bodies)
        val rig = PlayerSurfaceLocomotion.step(state, input, dt)
        if (PlayerSurfaceLocomotion.isBoarding(state, rig)) {
            return state.copy(
                time = nextTime, bodies = bodies, ship = ship, phase = GamePhase.BOARDING_BEAM,
                player = rig.copy(transitionFrom = rig.localPosition, transitionFromYaw = rig.localYaw),
                systems = systems.idle(),
            )
        }
        return state.copy(time = nextTime, bodies = bodies, ship = ship, player = rig, systems = systems)
    }

    // Two cubic Hermite segments share a tangent at the preview pose and stop at the two ends.
    // Running the same path backwards keeps the exit within the calibrated hatch clearance.
    private fun hatchGlide(progress: Double): Vec {
        val towardRing = progress < MIDWAY
        val end = if (towardRing) BOARDING_RING else BOARDING_ENTRY
        val endTime = if (towardRing) BOARD_RING_TIME else BOARD_ENTRY_TIME
        val t = (progress - MIDWAY) / (endTime - MIDWAY)
        val tangent = (BOARDING_ENTRY - BOARDING_MIDWAY) * ((progress - MIDWAY) / (BOARD_ENTRY_TIME - MIDWAY))
        return lerpVec(BOARDING_MIDWAY, end, smoothStep(0.0, 1.0, t)) + tangent * ((1.0 - t) * (1.0 - t))
    }

    private fun stepBoardingBeam(
        state: GameState,
        nextTime: Double,
        dt: Double,
        systems: ShipSystems,
    ): GameState {
        val bodies = SolarSystemConfig.sample(nextTime)
        val ship = parkedShipFor(state, nextTime, bodies)
        val progress = (state.player.transition + dt / BOARDING_DURATION).coerceIn(0.0, 1.0)
        val approach = smoothStep(0.0, BOARD_RING_TIME, progress)
        val settle = smoothStep(BOARD_ENTRY_TIME, 1.0, progress)
        val from = state.player.transitionFrom
        val pos = when {
            // The starboard enamel is a guide. Route around the forward strut
            // before entering the vertical column below the actual aperture.
            progress < BOARD_RING_TIME && from.x > 1.25 -> if (approach < .5)
                lerpVec(from, starboardTurn, 2.0 * approach)
            else lerpVec(starboardTurn, BOARDING_RING, 2.0 * approach - 1.0)
            progress < BOARD_RING_TIME -> lerpVec(from, BOARDING_RING, approach)
            progress < BOARD_ENTRY_TIME -> hatchGlide(progress)
            else -> lerpVec(BOARDING_ENTRY, Vec.ZERO, settle)
        }
        val yaw = lerp(state.player.transitionFromYaw, 0.0, approach)
        val hatchOpen = 1.0 - settle
        if (progress >= 1.0) {
            return state.copy(
                time = nextTime,
                bodies = bodies,
                ship = ship,
                phase = GamePhase.LANDED_IDLE,
                player = seatedRig,
                systems = systems,
            )
        }
        return state.copy(
            time = nextTime,
            bodies = bodies,
            ship = ship,
            phase = GamePhase.BOARDING_BEAM,
            player = state.player.copy(
                localPosition = pos,
                localYaw = yaw,
                surfaceBasis = Attitude.between(Vec.UP, state.player.surfaceBasis.rotate(Vec.UP), (1.0 - approach) * PI),
                hatchOpen = hatchOpen,
                transition = progress,
            ),
            systems = systems,
        )
    }

    private fun stepLandedIdle(
        state: GameState,
        input: FlightInputState,
        nextTime: Double,
        dt: Double,
        systems: ShipSystems,
    ): GameState {
        // Opening the hatch wins over lift, including when both arrive in one step.
        val exiting = input.disembark || input.interact
        if (!exiting && input.lift > 0.30) {
            return stepFlight(
                state.copy(phase = GamePhase.COCKPIT_FLIGHT, player = seatedRig),
                input, nextTime, dt, systems,
            )
        }
        var nav = if (systems.velocityMatched || systems.braking)
            systems.copy(velocityMatched = false, braking = false) else systems
        if (!exiting && (input.lockBodyId != null || (input.toggleLock && nav.lockedBodyId != null))) {
            // A parked pilot can choose a destination, but cruise requires a fresh command after liftoff.
            nav = AutopilotController.select(state, input.copy(toggleAutopilot = false), nav)
        } else if (nav.notice != null && state.time >= nav.noticeUntil) {
            nav = nav.copy(notice = null)
        }
        val bodies = SolarSystemConfig.sample(nextTime)
        val ship = parkedShipFor(state, nextTime, bodies)
        return state.copy(
            time = nextTime,
            bodies = bodies,
            ship = ship,
            phase = if (exiting) GamePhase.DISEMBARKING else GamePhase.LANDED_IDLE,
            player = seatedRig,
            systems = nav,
        )
    }

    private fun stepDisembarking(
        state: GameState,
        nextTime: Double,
        dt: Double,
        systems: ShipSystems,
    ): GameState {
        val bodies = SolarSystemConfig.sample(nextTime)
        val ship = parkedShipFor(state, nextTime, bodies)
        val progress = (state.player.transition + dt / DISEMBARK_DURATION).coerceIn(0.0, 1.0)
        val hatchOpen = smoothStep(0.0, EXIT_ENTRY_TIME, progress)
        val pos = when {
            progress < EXIT_ENTRY_TIME -> lerpVec(state.player.transitionFrom, BOARDING_ENTRY, hatchOpen)
            progress < EXIT_RING_TIME -> {
                val t = (progress - EXIT_ENTRY_TIME) / (EXIT_RING_TIME - EXIT_ENTRY_TIME)
                hatchGlide(lerp(BOARD_ENTRY_TIME, BOARD_RING_TIME, t))
            }
            else -> {
                val exit = PlayerSurfaceLocomotion.project(state, DISEMBARK_END)
                if (progress >= 1.0) {
                    return state.copy(
                        time = nextTime, bodies = bodies, ship = ship, phase = GamePhase.ON_FOOT_SURFACE,
                        player = PlayerRig(localPosition = exit.eye,
                            surfaceBasis = Attitude.between(Vec.UP, exit.up), hatchOpen = 1.0),
                        systems = systems,
                    )
                }
                lerpVec(BOARDING_RING, exit.eye, smoothStep(EXIT_RING_TIME, 1.0, progress))
            }
        }
        val yaw = lerp(state.player.transitionFromYaw, 0.0, smoothStep(0.0, 0.6, progress))
        return state.copy(
            time = nextTime,
            bodies = bodies,
            ship = ship,
            phase = GamePhase.DISEMBARKING,
            player = state.player.copy(
                localPosition = pos,
                localYaw = yaw,
                hatchOpen = hatchOpen,
                transition = progress,
            ),
            systems = systems,
        )
    }

    private fun stepFlight(
        state: GameState,
        input: FlightInputState,
        nextTime: Double,
        dt: Double,
        systems: ShipSystems,
    ): GameState {
        val primary = SphericalGravityField.primary(state.ship.position, state.bodies)
        val gravity = SphericalGravityField.acceleration(state.ship.position, primary)
        // Guidance uses the old pose and gravity. Velocity tracking and contact
        // response share the same immutable ephemeris at the end of the step.
        val nextBodies = SolarSystemConfig.sample(nextTime)
        val resolved = AutopilotController.resolveTarget(state, input, systems)
        var nav = AutopilotController.select(state, input, systems, resolved)
        val landing = if (nav.mode == FlightSubMode.LANDING_ASSIST || input.toggleLanding)
            LandingController.nearby(state) else null
        if (input.toggleLanding) {
            nav = when {
                nav.mode == FlightSubMode.LANDING_ASSIST -> nav.copy(mode = FlightSubMode.MANUAL, notice = null)
                landing == null -> nav.announce("请靠近地表再开启降落模式", state.time)
                else -> nav.copy(mode = FlightSubMode.LANDING_ASSIST, notice = null)
            }
        }
        val target = if (nav.lockedBodyId != null) resolved else null
        val finished = nav.mode == FlightSubMode.AUTOPILOT_COMPLETE && state.time - nav.modeSince >= 2.0
        val motion = when {
            input.brake -> {
                val reference = target?.orbit ?: primary
                val velocity = if (reference == null) Vec.ZERO else nextBodies.orbitFor(reference).velocity
                AutopilotController.match(state, input, nav, gravity, dt, velocity)
            }
            nav.mode == FlightSubMode.LANDING_ASSIST && landing != null ->
                LandingController.assist(state, input, nav, landing, gravity, dt, nextBodies.orbitFor(landing.orbit))
            nav.mode.automatic && target != null && !finished ->
                AutopilotController.guide(state, nav, target, gravity, dt, nextBodies.orbitFor(target.orbit).velocity)
            nav.mode == FlightSubMode.MANUAL && nav.braking && !input.steering ->
                AutopilotController.solarBrake(state, nav, gravity, dt)
            else -> {
                val axes = input.thrust
                AutopilotController.Motion(
                    integrate(state.ship, input, gravity, dt, axes),
                    nav.copy(mode = FlightSubMode.MANUAL, velocityMatched = false, braking = false, thrust = axes),
                )
            }
        }
        return LandingController.contacts(state, motion.ship, nextTime, motion.systems, input, nextBodies)
    }

    private fun List<OrbitState>.orbitFor(reference: OrbitState): OrbitState {
        for (i in indices) if (this[i].body == reference.body) return this[i]
        error("Missing orbit for ${reference.body.id}")
    }

    private fun orientationFromBasis(right: Vec, up: Vec, back: Vec): Attitude {
        val m00 = right.x; val m01 = up.x; val m02 = back.x
        val m10 = right.y; val m11 = up.y; val m12 = back.y
        val m20 = right.z; val m21 = up.z; val m22 = back.z
        val trace = m00 + m11 + m22
        return if (trace > 0.0) {
            val s = kotlin.math.sqrt(trace + 1.0) * 2.0
            Attitude(Vec((m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s), 0.25 * s)
        } else if (m00 > m11 && m00 > m22) {
            val s = kotlin.math.sqrt(1.0 + m00 - m11 - m22) * 2.0
            Attitude(Vec(0.25 * s, (m01 + m10) / s, (m02 + m20) / s), (m21 - m12) / s)
        } else if (m11 > m22) {
            val s = kotlin.math.sqrt(1.0 + m11 - m00 - m22) * 2.0
            Attitude(Vec((m01 + m10) / s, 0.25 * s, (m12 + m21) / s), (m02 - m20) / s)
        } else {
            val s = kotlin.math.sqrt(1.0 + m22 - m00 - m11) * 2.0
            Attitude(Vec((m02 + m20) / s, (m12 + m21) / s, 0.25 * s), (m10 - m01) / s)
        }
    }

    private fun smoothStep(edge0: Double, edge1: Double, x: Double): Double {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    private fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t
    private fun lerpVec(a: Vec, b: Vec, t: Double) = a + (b - a) * t

}

/** Fixed substeps decouple display refresh from thrust, contacts, boarding, and angular damping. */
class FlightSimulation(
    initialState: GameState = ShipFlightPhysics.onPier(),
    resumeState: GameState? = null,
) {
    var state = initialState
        private set

    private var remaining = 0.0
    private var pending: FlightInputState? = null
    private var beforeTour: GameState? = resumeState

    fun advance(elapsed: Double, input: FlightInputState): GameState {
        if (!elapsed.isFinite() || elapsed <= 0.0) return state
        remaining += elapsed.coerceAtMost(MAX_FRAME_SECONDS)
        val stepInput = pending?.let { input.withEdges(it) } ?: input
        if (remaining + 1e-12 < STEP) {
            pending = stepInput
            return state
        }
        pending = null
        if (stepInput.visit == RETURN_FROM_TOUR) {
            if (state.demo) state = beforeTour ?: ShipFlightPhysics.onPier().copy(terrain = state.terrain)
            beforeTour = null
            remaining = 0.0
            return state
        }
        if (!state.demo && stepInput.visit in Signals.byId) beforeTour = state
        state = ShipFlightPhysics.step(state, stepInput, STEP)
        remaining -= STEP
        if (remaining + 1e-12 >= STEP) {
            val held = input.heldOnly()
            do {
                state = ShipFlightPhysics.step(state, held, STEP)
                remaining -= STEP
            } while (remaining + 1e-12 >= STEP)
        }
        return state
    }

    companion object {
        const val STEP = 1.0 / 120.0
        internal const val MAX_FRAME_SECONDS = .1
        const val RETURN_FROM_TOUR = "resume_exploration"
        fun seated() = FlightSimulation(ShipFlightPhysics.onPad())
    }
}
