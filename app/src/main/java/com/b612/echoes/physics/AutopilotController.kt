package com.b612.echoes.physics

import com.b612.echoes.input.FlightInputState
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GameState
import com.b612.echoes.model.OrbitState
import com.b612.echoes.model.Ship
import com.b612.echoes.model.ShipSystems
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.ShipFlightPhysics.ACCELERATION
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/** The instrument and guidance computer always use the same instantaneous orbital frame. */
data class TargetLock(val orbit: OrbitState, val ship: Ship) {
    private val offset = orbit.center - ship.position
    val distance = offset.length
    val direction = if (distance < 1e-10) Vec.ZERO else offset * (1.0 / distance)
    val surfaceDistance = distance - orbit.body.radius
    val relativeVelocity = ship.velocity - orbit.velocity
    val radialSpeed = relativeVelocity dot direction
    val tangent = relativeVelocity - direction * radialSpeed
    val drift: Vec
        get() = if (tangent.length <= 0.8) Vec.ZERO
            else ship.orientation.inverse().rotate(tangent).copy(z = 0.0)
}

object AutopilotController {
    const val STANDOFF = 32.0
    const val CRUISE_ACCELERATION = 8.4
    const val CRUISE_MAX_SPEED = 78.0
    const val ACCEL_RAMP_SECONDS = 1.0
    const val BRAKE_DECELERATION = 6.6
    const val MAX_JERK = 20.0
    const val DOCK_GAIN = 0.90
    private val cone = cos(28.0 * PI / 180.0)
    private val aligned = cos(3.0 * PI / 180.0)
    private val precisionCone = cos(4.0 * PI / 180.0)
    // Extended gear, hull, and a margin for steering and discrete braking.
    private val solarLimit = Solar.sun.radius + 16.0
    private val solarWell = minOf(Solar.sun.soi, Solar.sun.radius * 2.4)
    private val solarMu = Solar.sun.gravity * Solar.sun.radius * Solar.sun.radius
    // Emergency solar escape uses full manual thruster authority (22 m/s²) with a 25% margin.
    private const val SOLAR_SAFETY_DECELERATION = .75 * ACCELERATION
    // Auto-cruise must slew its burn, so start turning inward momentum sooner.
    private const val CRUISE_SAFETY_DECELERATION = .60 * ACCELERATION
    private const val DRIFT_LOOKAHEAD_SECONDS = 4.0
    // Sightseeing braking plans slightly ahead of the envelope so jerk-limited deceleration
    // begins smoothly with zero standoff overshoot even inside strong planetary gravity wells.
    private const val BRAKE_PLAN_DECELERATION = 6.0
    private const val BRAKE_LEAD_SECONDS = 0.72
    private const val BRAKE_ENVELOPE_DECELERATION = 5.9
    private const val BRAKE_ENVELOPE_LEAD_SECONDS = 0.74
    private const val ALIGN_ACCELERATION = 14.5
    private const val SOLAR_WARNING = "航线靠近太阳，请先拉高绕行"

    fun brakeDistance(radius: Double, radialSpeed: Double): Double {
        val closing = maxOf(0.0, radialSpeed)
        return radius + STANDOFF + closing * BRAKE_LEAD_SECONDS +
            closing * closing / (2.0 * BRAKE_PLAN_DECELERATION)
    }

    /** Closest point of a finite segment p + v*t, with the Sun at the origin.
     * A ray extended past the destination would veto safe inward transfers. */
    private fun crossesSun(p: Vec, v: Vec, end: Double) = crossesSphere(p, v, end, Vec.ZERO, solarLimit)

    private fun crossesSphere(start: Vec, v: Vec, end: Double, center: Vec, radius: Double): Boolean {
        val p = start - center
        val vv = v dot v
        val t = if (vv > 0.0) (-(p dot v) / vv).coerceIn(0.0, end) else 0.0
        val x = p.x + v.x * t
        val y = p.y + v.y * t
        val z = p.z + v.z * t
        return x * x + y * y + z * z <= radius * radius
    }

    private fun brakingPath(p: Vec, v: Vec) =
        crossesSun(p, v, v.length / (2.0 * SOLAR_SAFETY_DECELERATION) + FlightSimulation.STEP)

    /** Account for the inward bend during braking inside the inner solar well. With radial thrust,
     * angular momentum is conserved: trajectories that clear [solarWell] (or whose periapsis stays
     * outside [solarLimit]) pass safely, while genuine sun-collision dives trigger radial braking. */
    private fun solarIntercept(ship: Ship, deceleration: Double, limit: Double = solarLimit): Boolean {
        val p = ship.position
        val v = ship.velocity
        val r = p.length
        val radial = p dot v
        val speed2 = v dot v
        val momentum = p cross v
        val h2 = momentum dot momentum
        if (r >= solarWell && (radial >= 0.0 || h2 >= speed2 * solarWell * solarWell)) return false
        if (r <= limit) return true
        if (radial >= 0.0 && radial * radial >= 2.0 * solarMu * r * (1.0 - r / solarWell)) return false
        val gravityGain = 2.0 * solarMu * (1.0 / limit - 1.0 / minOf(r, solarWell))
        return speed2 + gravityGain - h2 / (limit * limit) >= 2.0 * deceleration * (r - limit)
    }

    private fun protectSun(systems: ShipSystems, target: TargetLock, time: Double): ShipSystems {
        val ship = target.ship
        val p = ship.position
        if (!crossesSun(p, target.direction, target.distance) &&
            !brakingPath(p, target.relativeVelocity) && !brakingPath(p, ship.velocity) &&
            !solarIntercept(ship, SOLAR_SAFETY_DECELERATION)
        ) return systems
        // A refused route need not brake an already safe coast. If the current
        // momentum itself is unsafe, brake radially until free drift is safe.
        return systems.copy(
            mode = FlightSubMode.MANUAL, braking = solarIntercept(ship, 0.0),
            velocityMatched = false, thrust = Vec.ZERO,
        ).announce(SOLAR_WARNING, time)
    }

    /** A passing body is only a candidate. It must never steal a confirmed lock. */
    fun candidate(state: GameState, aim: Vec = Vec.FORWARD, manual: Boolean = false): TargetLock? {
        val ship = state.ship
        val bow = ship.orientation.rotate(aim.unit())
        var best: OrbitState? = null
        var nearest = Double.MAX_VALUE
        for (i in state.bodies.indices) {
            val orbit = state.bodies[i]
            val body = orbit.body
            if (body == Solar.sun || body.id == state.landedBodyId) continue
            val offset = orbit.center - ship.position
            val distance = offset.length
            if (distance <= body.radius || distance >= nearest) continue
            val sightline = offset * (1.0 / distance)
            val alignment = bow dot sightline
            if (alignment <= cone) continue
            if (!body.lockable) {
                // Hidden bodies never enter the ordinary search. A deliberate close
                // sighting permits manual relative-velocity matching, not auto flight.
                if (!manual || alignment < precisionCone ||
                    !ShipFlightPhysics.isEasterEggVisible(body, distance, state.systems.headlightsOn)
                ) continue
            }
            if (state.bodies.any { other ->
                    val delta = other.center - ship.position
                    val along = delta dot sightline
                    other != orbit && along > 0 && along < distance &&
                        (delta - sightline * along).length < other.body.radius
                }) continue
            best = orbit
            nearest = distance
        }
        return best?.let { TargetLock(it, ship) }
    }

    fun locked(state: GameState, id: String? = state.systems.lockedBodyId): TargetLock? {
        if (id == null) return null
        for (i in state.bodies.indices) {
            val orbit = state.bodies[i]
            if (orbit.body.id != id) continue
            if (orbit.body == Solar.sun || (!orbit.body.lockable && !ShipFlightPhysics.isEasterEggVisible(
                    orbit.body, orbit.center.distanceTo(state.ship.position), state.systems.headlightsOn
                ))) return null
            return TargetLock(orbit, state.ship)
        }
        return null
    }

    internal fun resolveTarget(state: GameState, input: FlightInputState, current: ShipSystems): TargetLock? {
        if (input.lockBodyId != null && input.lockBodyId != state.landedBodyId) {
            locked(state, input.lockBodyId)?.let { return it }
        }
        return locked(state, current.lockedBodyId)
            ?: if (input.toggleLock) candidate(state, input.aim, manual = true) else null
    }

    fun select(state: GameState, input: FlightInputState, current: ShipSystems): ShipSystems =
        select(state, input, current, resolveTarget(state, input, current))

    internal fun select(
        state: GameState, input: FlightInputState, current: ShipSystems, target: TargetLock?,
    ): ShipSystems {
        val t = state.time
        var systems = if (current.notice != null && t >= current.noticeUntil) current.copy(notice = null) else current
        val directTarget = if (input.lockBodyId != null && target?.orbit?.body?.id == input.lockBodyId) target else null
        if (directTarget == null && systems.lockedBodyId != null && target?.orbit?.body?.id != systems.lockedBodyId) {
            systems = systems.idle().announce("信号已丢失", t)
        }
        if (directTarget != null) {
            val body = directTarget.orbit.body
            val hint = if (body.lockable) "点「自动巡航」" else "请手动靠泊"
            systems = systems.copy(
                lockedBodyId = body.id, mode = FlightSubMode.MANUAL, braking = false, velocityMatched = false,
                autoLand = false, pendingCruiseBodyId = null,
            ).announce("已锁定 ${body.displayName} · $hint", t)
        } else if (input.toggleLock) {
            if (systems.lockedBodyId != null) return systems.idle().announce("已取消锁定", t)
            if (target == null) return systems.announce("请将星球移入视野中央", t)
            systems = systems.copy(lockedBodyId = target.orbit.body.id, notice = null)
        }
        if (systems.mode.automatic && (input.toggleAutopilot || input.steering || input.brake)) {
            return systems.copy(
                mode = FlightSubMode.MANUAL, braking = false, velocityMatched = false,
                autoLand = false, pendingCruiseBodyId = null,
            ).announce("自动驾驶已中止", t)
        }
        if (input.toggleAutopilot && !input.steering && !input.brake) {
            if (target == null) return systems.announce("请先锁定目标", t)
            if (target.orbit.body == Solar.station) return systems.announce("强太阳磁场干扰 · 自动驾驶不可用", t)
            if (!target.orbit.body.lockable) return systems.announce("信号微弱 · 请手动靠近", t)
            if (input.requireTargetGaze && (state.ship.orientation.rotate(input.aim.unit()) dot target.direction) <= cone) {
                return systems.announce("请注视已锁定的目标", t)
            }
            systems = systems.copy(mode = FlightSubMode.AUTOPILOT_ALIGN, modeSince = t, notice = null)
        }
        if (!systems.autoLand && target != null && systems.mode.automatic && systems.mode != FlightSubMode.AUTOPILOT_COMPLETE)
            return protectSun(systems, target, t)
        return systems
    }

    data class Motion(val ship: Ship, val systems: ShipSystems)

    /** MANUAL + braking keeps an unsafe coast under radial braking until the
     * pilot takes over or the ship can safely coast clear of the inner solar well. */
    internal fun solarBrake(state: GameState, systems: ShipSystems, gravity: Vec, dt: Double): Motion {
        val ship = state.ship
        val outward = ship.position.unit() * ACCELERATION
        val nav = if (systems.noticeUntil <= state.time + dt) systems.announce(SOLAR_WARNING, state.time) else systems
        val motion = propel(ship, nav, ship.orientation, gravity, gravity + outward, dt)
        return if (solarIntercept(motion.ship, 0.0)) motion
            else Motion(motion.ship, motion.systems.copy(braking = false))
    }

    /** All automatic translations, including the last centimetres, use bounded
     * thruster acceleration and the same semi-implicit integration as manual flight. */
    fun propel(
        ship: Ship, systems: ShipSystems, pose: Attitude, gravity: Vec,
        requestedAcceleration: Vec, dt: Double, spin: Vec = Vec.ZERO,
    ): Motion {
        val thrust = (requestedAcceleration - gravity).limited(ACCELERATION)
        val velocity = (ship.velocity + (gravity + thrust) * dt).limited(ShipFlightPhysics.MAX_SPEED)
        val moved = Ship(ship.position + velocity * dt, velocity, pose, spin)
        return Motion(moved, systems.copy(thrust = pose.inverse().rotate(thrust) * (1.0 / ACCELERATION)))
    }

    fun match(
        state: GameState, input: FlightInputState, systems: ShipSystems, primary: OrbitState?,
        gravity: Vec, dt: Double,
    ): Motion {
        val reference = locked(state, systems.lockedBodyId)?.orbit ?: primary
        val targetVelocity = reference?.body?.at(state.time + dt)?.velocity ?: Vec.ZERO
        return match(state, input, systems, gravity, dt, targetVelocity)
    }

    internal fun match(
        state: GameState, input: FlightInputState, systems: ShipSystems,
        gravity: Vec, dt: Double, targetVelocity: Vec,
    ): Motion {
        val desired = (targetVelocity - state.ship.velocity) * (1.0 / dt)
        val matched = (desired - gravity).length <= ACCELERATION + 1e-8
        val active = systems.copy(
            mode = FlightSubMode.MATCHING_VELOCITY, velocityMatched = matched, braking = !matched, notice = null,
        )
        if (input.pitch == 0.0 && input.yaw == 0.0 && input.roll == 0.0) {
            return propel(state.ship, active, state.ship.orientation, gravity, desired, dt, spin = Vec.ZERO)
        }
        val turn = ShipFlightPhysics.integrate(state.ship, input, Vec.ZERO, dt)
        return propel(state.ship, active, turn.orientation, gravity, desired, dt, turn.angularVelocity)
    }

    fun guide(state: GameState, systems: ShipSystems, target: TargetLock, gravity: Vec, dt: Double): Motion {
        val nav = if (systems.autoLand) systems else protectSun(systems, target, state.time)
        if (nav !== systems) {
            if (nav.braking) return solarBrake(state, nav, gravity, dt)
            return Motion(ShipFlightPhysics.integrate(state.ship, FlightInputState(), gravity, dt), nav)
        }
        return guide(state, nav, target, gravity, dt, target.orbit.body.at(state.time + dt).velocity)
    }

    private fun smoothStep(progress: Double): Double {
        val u = progress.coerceIn(0.0, 1.0)
        return u * u * (3.0 - 2.0 * u)
    }

    /** Zero-overshoot velocity-tracking acceleration bounded by both [limit] and [MAX_JERK]. */
    private fun jerkSafeMagnitude(speedError: Double, dt: Double, limit: Double): Double {
        if (speedError <= 1e-12 || limit <= 0.0) return 0.0
        return minOf(speedError / dt, sqrt(1.6 * MAX_JERK * speedError), limit)
    }

    internal fun jerkSafeAcceleration(velocityError: Vec, dt: Double, limit: Double): Vec {
        val magnitude = velocityError.length
        if (magnitude <= 1e-12 || limit <= 0.0) return Vec.ZERO
        return velocityError * (jerkSafeMagnitude(magnitude, dt, limit) / magnitude)
    }

    // Thrust is stored in ship axes. Slew in world space even when guidance changes the bow or mode.
    internal fun slewThrust(
        ship: Ship, systems: ShipSystems, desired: Vec, dt: Double,
        previous: Vec = ship.orientation.rotate(systems.thrust) * ACCELERATION,
    ): Vec {
        val target = desired.limited(ACCELERATION)
        return (previous + (target - previous).limited(MAX_JERK * dt)).limited(ACCELERATION)
    }

    private fun brakeRadialGoal(remaining: Double): Double {
        val lead = BRAKE_ENVELOPE_DECELERATION * BRAKE_ENVELOPE_LEAD_SECONDS
        val envelope = sqrt(lead * lead + 2.0 * BRAKE_ENVELOPE_DECELERATION * abs(remaining)) - lead
        return (remaining * DOCK_GAIN).coerceIn(-envelope, envelope)
    }

    private fun bypassTangent(radial: Vec, destination: Vec): Vec {
        val rawTan = destination - radial * (destination dot radial)
        if (rawTan.length > 1.0) return rawTan.unit()
        return (Vec.UP cross radial).unit().let { if (it == Vec.ZERO) Vec.RIGHT else it }
    }

    /** Keep the destination lock while steering around the nearest body on the finite route.
     * In particular, clear the departure horizon before targeting a distant solar waypoint. */
    private fun bypass(
        state: GameState, systems: ShipSystems, target: TargetLock, gravity: Vec, dt: Double,
    ): Motion? {
        val ship = state.ship
        val p = ship.position
        val line = target.direction
        val radial = p.unit()
        // Reserve time to slew from an inward burn before reaching the emergency envelope.
        val intercept = solarIntercept(ship, SOLAR_SAFETY_DECELERATION) ||
            ((p dot ship.velocity) < 0.0 && solarIntercept(ship, CRUISE_SAFETY_DECELERATION, Solar.sun.radius + 75.0))
        val solar = crossesSun(p, line, target.distance) ||
            crossesSphere(p, line, target.distance, Vec.ZERO, Solar.sun.radius + 36.0) ||
            (p.length < Solar.sun.radius + 95.0 && (radial dot line) < 0.25)
        var nearest = if (solar) p.length else Double.POSITIVE_INFINITY
        var obstacle: OrbitState? = null
        var clearance = 0.0
        var brakeNormal: Vec? = null
        for (orbit in state.bodies) {
            if (orbit.body == Solar.sun || orbit.body == target.orbit.body) continue
            val offset = p - orbit.center
            val distance = offset.length
            if (distance >= nearest) continue
            val approach = offset dot line
            val maxR = state.terrain.maximumRadius(orbit.body)
            val blocked = (approach < 0.0 && crossesSphere(p, line, target.distance, orbit.center, maxR + 22.0)) ||
                (distance < maxR + 12.0 && approach < 0.15)
            // A clear sightline can still have unsafe momentum in a moving body's frame.
            // Brake that drift independently. Only a blocked route needs a waypoint.
            val drift = ship.velocity - orbit.velocity
            val intercepting = !blocked && (offset dot drift) < 0.0 &&
                crossesSphere(p, drift, DRIFT_LOOKAHEAD_SECONDS, orbit.center, maxR + 22.0)
            if (blocked || intercepting) {
                nearest = distance
                obstacle = if (blocked) orbit else null
                brakeNormal = if (blocked) null else offset.unit()
                clearance = maxR + 22.0
            }
        }
        val brake = if (intercept) radial else brakeNormal
        if (brake == null && !solar && obstacle == null) return null
        val active = systems.copy(
            mode = FlightSubMode.AUTOPILOT_ALIGN, modeSince = state.time,
            braking = brake != null, velocityMatched = false,
        )
        if (brake != null) {
            val thrust = slewThrust(ship, systems, brake * ACCELERATION, dt)
            return propel(ship, active, ship.orientation, gravity, gravity + thrust, dt)
        }
        val waypoint: Vec
        val speed: Double
        if (obstacle != null) {
            val normal = (p - obstacle.center).unit()
            val tan = bypassTangent(normal, target.orbit.center - obstacle.center)
            val bypassDir = (normal * 0.65 + tan * 0.72 + Vec.UP * 0.24).unit()
            waypoint = obstacle.center + bypassDir * (clearance + 26.0)
            speed = 42.0
        } else {
            val tan = bypassTangent(radial, target.orbit.center)
            val bypassDir = (radial * 0.55 + tan * 0.80 + Vec.UP * 0.22).unit()
            waypoint = bypassDir * (Solar.sun.radius + 115.0)
            speed = 54.0
        }
        val delta = waypoint - p
        val direction = delta.unit()
        val pose = Attitude.between(ship.orientation.rotate(Vec.FORWARD), direction, 1.05 * dt) * ship.orientation
        val goal = (obstacle?.velocity ?: Vec.ZERO) + direction * minOf(speed, delta.length)
        val net = jerkSafeAcceleration(goal - ship.velocity, dt, ALIGN_ACCELERATION)
        val thrust = slewThrust(ship, systems, net - gravity, dt)
        return propel(ship, active, pose, gravity, gravity + thrust, dt)
    }

    internal fun guide(
        state: GameState, systems: ShipSystems, target: TargetLock, gravity: Vec, dt: Double, nextVelocity: Vec,
    ): Motion {
        if (systems.autoLand) bypass(state, systems, target, gravity, dt)?.let { return it }
        val ship = state.ship
        val body = target.orbit.body
        val forward = ship.orientation.rotate(Vec.FORWARD)
        val line = target.direction
        val rate = if (systems.mode == FlightSubMode.AUTOPILOT_ALIGN) 1.05 else 0.62
        val turn = Attitude.between(forward, line, rate * dt)
        val pose = turn * ship.orientation
        val remaining = target.surfaceDistance - STANDOFF
        val closing = target.radialSpeed
        val brakeNow = remaining <= 0.0 || (closing > 0.0 && target.distance <= brakeDistance(body.radius, closing))
        val age = state.time - systems.modeSince
        val mode = when (systems.mode) {
            FlightSubMode.AUTOPILOT_ALIGN -> when {
                (forward dot line) < aligned || target.tangent.length >= 1.0 || closing < -1.5 ||
                    (!brakeNow && closing > CRUISE_MAX_SPEED + 1.0) || age < 0.25 -> systems.mode
                brakeNow -> FlightSubMode.AUTOPILOT_BRAKE
                else -> FlightSubMode.AUTOPILOT_ACCEL
            }
            FlightSubMode.AUTOPILOT_ACCEL -> if (brakeNow) FlightSubMode.AUTOPILOT_BRAKE else systems.mode
            FlightSubMode.AUTOPILOT_BRAKE -> if (abs(remaining) <= 3.0 && target.relativeVelocity.length < 0.8)
                FlightSubMode.AUTOPILOT_COMPLETE else systems.mode
            else -> systems.mode
        }
        val nextModeSince = if (mode != systems.mode) state.time else systems.modeSince
        val modeAge = (state.time - nextModeSince).coerceAtLeast(0.0)
        val orbitalAccel = (nextVelocity - target.orbit.velocity) * (1.0 / dt)
        // Follow a smooth sightseeing velocity envelope across all stages.
        // If we overshoot or engage inside the safe altitude, back out gently under power.
        var brakeGoal = 0.0
        val desiredNet = when (mode) {
            FlightSubMode.AUTOPILOT_ALIGN -> {
                val radialGoal = if (brakeNow) 0.0 else closing.coerceIn(0.0, CRUISE_MAX_SPEED)
                orbitalAccel + jerkSafeAcceleration(
                    target.orbit.velocity + line * radialGoal - ship.velocity,
                    dt,
                    ALIGN_ACCELERATION,
                )
            }
            FlightSubMode.AUTOPILOT_ACCEL -> {
                val ramp = smoothStep(modeAge / ACCEL_RAMP_SECONDS)
                val radialError = CRUISE_MAX_SPEED - closing
                val radialAccel = if (radialError >= 0.0) {
                    jerkSafeMagnitude(radialError, dt, CRUISE_ACCELERATION * ramp)
                } else {
                    -jerkSafeMagnitude(-radialError, dt, BRAKE_DECELERATION)
                }
                val lateralAccel = jerkSafeAcceleration(target.tangent * -1.0, dt, CRUISE_ACCELERATION)
                orbitalAccel + line * radialAccel + lateralAccel
            }
            FlightSubMode.AUTOPILOT_BRAKE -> {
                brakeGoal = brakeRadialGoal(remaining)
                orbitalAccel + jerkSafeAcceleration(
                    target.orbit.velocity + line * brakeGoal - ship.velocity,
                    dt,
                    BRAKE_DECELERATION,
                )
            }
            else -> orbitalAccel + jerkSafeAcceleration(target.orbit.velocity - ship.velocity, dt, BRAKE_DECELERATION)
        }
        val appliedThrust = slewThrust(ship, systems, desiredNet - gravity, dt)
        val handoff = systems.autoLand &&
            (systems.mode == FlightSubMode.AUTOPILOT_BRAKE || systems.mode == FlightSubMode.AUTOPILOT_COMPLETE) &&
            abs(remaining) <= 4.5 && target.relativeVelocity.length < 2.2
        if (handoff) {
            val landing = systems.copy(
                mode = FlightSubMode.AUTO_LANDING, modeSince = state.time, braking = false, velocityMatched = false,
            )
            return propel(ship, landing, pose, gravity, gravity + appliedThrust, dt)
        }
        val complete = mode == FlightSubMode.AUTOPILOT_COMPLETE
        val exactMatchThrust = (nextVelocity - ship.velocity) * (1.0 / dt) - gravity
        val matched = complete &&
            exactMatchThrust.length <= ACCELERATION + 1e-8 &&
            (exactMatchThrust - appliedThrust).length <= 1e-7
        val active = systems.copy(
            mode = mode, modeSince = nextModeSince,
            braking = mode == FlightSubMode.AUTOPILOT_BRAKE && closing > brakeGoal,
            velocityMatched = matched,
        )
        return propel(ship, active, pose, gravity, gravity + appliedThrust, dt)
    }
}
