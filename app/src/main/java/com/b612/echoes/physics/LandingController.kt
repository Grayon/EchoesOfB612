package com.b612.echoes.physics

import com.b612.echoes.input.FlightInputState
import com.b612.echoes.model.Body
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.GameState
import com.b612.echoes.model.OrbitState
import com.b612.echoes.model.Ship
import com.b612.echoes.model.ShipSystems
import com.b612.echoes.model.Signals
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.AutopilotController.Motion
import com.b612.echoes.physics.ShipFlightPhysics as Flight
import com.b612.echoes.physics.SurfaceGeometry.Contact
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2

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
        val maxDistance = if (body == Solar.station) 92.0 else body.radius * 2.5 + 45.0
        if (distance > maxDistance) return null
        val ground = SurfaceGeometry.contact(closest, ship.position, state.time, state.terrain)
        return if (body == Solar.station) {
            ground.takeIf { it.height in -12.0..72.0 && it.slide < 78.0 }
        } else ground.takeIf { it.height < maxOf(72.0, body.radius * 1.25) }
    }

    fun visibleNearby(state: GameState): Contact? = nearby(state)?.takeIf {
        it.orbit.body.lockable || Flight.isEasterEggVisible(it.orbit.body, it.offset.length, state.systems.headlightsOn)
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
        val body = contact.orbit.body
        val nextFrame = SurfaceGeometry.rotation(body, state.time + dt)
        // The station turns 9.47°/s. Carry the heading as well as the position:
        // a neutral yaw stick should keep the same bridge in front throughout descent.
        val heading = if (body == Solar.station)
            nextFrame * contact.frame.inverse() * ship.orientation else ship.orientation
        val correction = Attitude.between(heading.rotate(Vec.UP), n, .78 * dt)
        val pose = correction * heading * Attitude.axisAngle(Vec.UP, -.85 * input.yaw * dt)
        val horizontal = pose.rotate(Vec(input.right, 0.0, -input.forward).limited(1.0))
        val tangent = horizontal - n * (horizontal dot n)
        val offBerth = body == Solar.station && contact.slide > SurfaceGeometry.BERTH_MARGIN
        val skimSpeed = when {
            body == Solar.station -> if (contact.height <= 4.0) 4.5
                else (4.5 + 0.25 * (contact.height - 4.0)).coerceAtMost(12.0)
            contact.height <= 4.0 -> 3.5 + 2.5 * (contact.height / 4.0).coerceIn(0.0, 1.0)
            else -> (6.0 + 0.60 * (contact.height - 4.0)).coerceAtMost(32.0)
        }
        val liftInput = input.lift.coerceIn(-1.0, 1.0)
        val descentRate = if (contact.height <= 18.0) 3.8
            else 3.8 + 2.7 * ((contact.height - 18.0) / 24.0).coerceIn(0.0, 1.0)
        val descent = liftInput * (if (liftInput < 0.0) descentRate else 8.0)
        // Ease to a hover one metre above the deck. Lateral control remains live.
        val requestedLift = if (offBerth) maxOf(descent, -(contact.height - 1.0).coerceAtLeast(0.0)) else descent
        val vertical = if (body == Solar.station) {
            // Reserve lateral thrust for the deck's curvature. A sudden full
            // descent command would otherwise saturate all three axes and
            // displace a centred ship sideways while the vertical burn ramps.
            val coast = (ship.velocity dot n) + (gravity dot n) * dt
            val budget = Flight.ACCELERATION * .8 * dt
            requestedLift.coerceIn(coast - budget, coast + budget)
        } else requestedLift
        val rel = tangent * skimSpeed + n * vertical
        // Track the same point one tick ahead, including rotation at the *current* altitude.
        // For the fast lamplighter world, simply matching the centre velocity would skid.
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

    internal fun landingSiteDirection(body: Body): Vec = when (body) {
        Solar.home -> Vec.UP
        Solar.rose -> Vec(-0.10, 1.0, -0.38).unit()
        Solar.twilight -> Vec(0.56, 1.0, -0.02).unit()
        Solar.ring -> Vec(0.56, 1.0, -0.12).unit()
        Solar.well -> Vec(-0.02, 1.0, 0.44).unit()
        Solar.ridge -> Vec(-0.34, 1.0, 0.22).unit()
        Solar.shadow -> Vec(-0.60, 1.0, -0.76).unit()
        else -> Vec.UP
    }

    internal fun rotateToward(current: Attitude, target: Attitude, maxAngle: Double): Attitude {
        var delta = target * current.inverse()
        if (delta.w < 0.0) delta = Attitude(delta.xyz * -1.0, -delta.w)
        val angle = 2.0 * atan2(delta.xyz.length, delta.w)
        val step = if (angle <= maxAngle) delta else Attitude.axisAngle(delta.xyz, maxAngle)
        return step * current
    }

    private fun tangentToward(normal: Vec, direction: Vec): Vec {
        val tangent = direction - normal * (direction dot normal)
        if (tangent.length >= 1e-6) return tangent.unit()
        // At the antipode every great circle is equally short.
        return (normal cross if (abs(normal.y) > 0.9) Vec.RIGHT else Vec.UP).unit()
    }

    private fun signedAngle(from: Vec, to: Vec, up: Vec) = atan2(up dot (from cross to), from dot to)

    private fun glidePose(
        orientation: Attitude, localUp: Vec, siteUp: Vec, finalForward: Vec,
        arcDist: Double, threshold: Double, dt: Double,
    ): Attitude {
        val shipUp = orientation.rotate(Vec.UP)
        val shipForward = orientation.rotate(Vec.FORWARD)
        val upright = shipUp dot localUp
        val noseVertical = (shipForward - localUp * (shipForward dot localUp)).length < 0.20
        val horizForward = if (upright < 0.72) {
            // A radial arrival has no usable azimuth. Carry the bow through the shortest pitch.
            val forward = if (noseVertical)
                (Attitude.between(shipUp, localUp) * orientation).rotate(Vec.FORWARD) else shipForward
            tangentToward(localUp, forward)
        } else {
            val orbitForward = tangentToward(localUp, siteUp)
            val t = ((8.0 - arcDist) / (8.0 - threshold)).coerceIn(0.0, 1.0)
            val yawBlend = t * t * (3.0 - 2.0 * t)
            // Interpolate the heading on the circle, including a full half-turn.
            val yaw = signedAngle(orbitForward, finalForward, localUp)
            Attitude.axisAngle(localUp, yawBlend * yaw).rotate(orbitForward)
        }
        // At a radial arrival the target above is already the minimum-twist correction.
        if (noseVertical || upright >= 0.999) {
            val orbitPose = Flight.orientationFromBasis((horizForward cross localUp).unit(), localUp, horizForward * -1.0)
            return rotateToward(orientation, orbitPose, 1.45 * dt)
        }
        // Yaw around the surface normal preserves the tilt correction even on a 180° turn.
        // The two axes are perpendicular, so the combined rate stays below 1.45 rad/s.
        val leveled = Attitude.between(shipUp, localUp, 1.35 * dt) * orientation
        val heading = tangentToward(localUp, leveled.rotate(Vec.FORWARD))
        val yaw = signedAngle(heading, horizForward, localUp).coerceIn(-0.52 * dt, 0.52 * dt)
        return Attitude.axisAngle(localUp, yaw) * leveled
    }

    private fun autoLandStation(
        state: GameState, systems: ShipSystems, targetOrbit: OrbitState, nextOrbit: OrbitState,
        gravity: Vec, dt: Double,
    ): Motion {
        val ship = state.ship
        val body = targetOrbit.body
        val nextTime = state.time + dt
        val contact = SurfaceGeometry.contact(targetOrbit, ship.position, state.time, state.terrain)
        val currFrame = contact.frame
        val nextFrame = SurfaceGeometry.rotation(body, nextTime)
        val turn = nextFrame * currFrame.inverse()
        val up = contact.normal // constant normal in the tilted orbital plane
        val desiredPose = nextFrame * Attitude.axisAngle(Vec.UP, PI)
        val pose = rotateToward(ship.orientation, desiredPose, .78 * dt)

        val offsetNow = contact.offset
        val rotatedOffset = turn.rotate(offsetNow)
        val frameVel = (nextOrbit.center + rotatedOffset - ship.position) * (1.0 / dt)
        val surfaceVelNow = contact.groundVelocity
        val surfaceVelNext = SurfaceGeometry.velocity(nextOrbit, rotatedOffset)
        val frameDelta = surfaceVelNext - surfaceVelNow
        val frameAccel = frameDelta * (1.0 / dt)

        val posErr = currFrame.rotate(SurfaceGeometry.berth) - offsetNow
        val tanErr = posErr - up * (posErr dot up)
        val relVel = ship.velocity - surfaceVelNow
        val latSlip = (relVel - up * (relVel dot up)).length
        val upright = pose.rotate(Vec.UP) dot up
        val aligned = pose.rotate(Vec.FORWARD) dot desiredPose.rotate(Vec.FORWARD)

        val inFinalCone = contact.height >= 0.0 && contact.slide <= .35 && upright >= .995 &&
            aligned >= .999 && latSlip <= .25
        val relativeGoal = when {
            // A pilot directly below the berth must clear the slab before climbing.
            // Hold the lateral offset on the way up so the exit cannot reverse midway.
            contact.height < -.5 && contact.slide < 16.0 -> {
                val radial = offsetNow - up * (offsetNow dot up)
                val outDir = if (radial.length > 1e-4) radial.unit() else currFrame.rotate(Vec.RIGHT)
                outDir * 6.0
            }
            contact.height < 2.0 && contact.slide >= 16.0 -> up * 6.0
            inFinalCone -> {
                val descent = (1.35 + .24 * (contact.height - 1.2).coerceAtLeast(0.0)).coerceAtMost(3.2)
                tanErr * .95 - up * descent
            }
            else -> {
                val tanVel = (tanErr * .95).limited(9.5)
                val targetHeight = if (contact.slide > 1.0 || upright < .98) 9.5 else 8.0
                tanVel + up * ((targetHeight - contact.height) * .65).coerceIn(-6.5, 6.0)
            }
        }
        // The semi-implicit step advances by the end velocity. Target the exact
        // chord plus the requested deck-relative displacement. Subtract the full
        // feed-forward delta here or the curvature gets integrated twice.
        val goalVel = frameVel + turn.rotate(relativeGoal)
        val net = frameAccel + AutopilotController.jerkSafeAcceleration(goalVel - ship.velocity - frameDelta, dt, 10.5)
        val thrust = AutopilotController.slewThrust(ship, systems, net - gravity, dt)
        return AutopilotController.propel(ship, systems, pose, gravity, gravity + thrust, dt)
    }

    internal fun autoLand(
        state: GameState, systems: ShipSystems, targetOrbit: OrbitState, nextOrbit: OrbitState,
        nextBodies: List<OrbitState>, gravity: Vec, dt: Double,
    ): Motion {
        val ship = state.ship
        val body = targetOrbit.body
        if (body == Solar.station) return autoLandStation(state, systems, targetOrbit, nextOrbit, gravity, dt)
        val home = body == Solar.home
        val nextTime = state.time + dt
        val currFrame = SurfaceGeometry.rotation(body, state.time)
        val nextFrame = SurfaceGeometry.rotation(body, nextTime)
        val site = landingSiteDirection(body)
        val upNow = currFrame.rotate(site)
        val up = nextFrame.rotate(site)
        val radius = state.terrain.radius(body, site) + Flight.EYE_CLEARANCE
        val padNext = if (home) Flight.padShip(nextTime, nextBodies) else null
        fun finalForward(normal: Vec): Vec {
            if (padNext != null) return tangentToward(normal, padNext.orientation.rotate(Vec.FORWARD))
            val landmark = Signals.byId.getValue(body.id).worldPoint(nextOrbit, nextTime)
            return tangentToward(normal, landmark - (nextOrbit.center + normal * radius))
        }

        // Track the rotating point at the ship's own altitude, including orbital curvature.
        val shipOffset = ship.position - targetOrbit.center
        val shipDir = shipOffset.unit()
        val rotatedOffset = nextFrame.rotate(currFrame.inverse().rotate(shipOffset))
        val frameVel = (nextOrbit.center + rotatedOffset - ship.position) * (1.0 / dt)
        val angle = acos((shipDir dot upNow).coerceIn(-1.0, 1.0))
        val arcDist = angle * (body.radius + 18.0)
        val threshold = if (home) 0.45 else 1.8
        val approach = arcDist > threshold
        // The chord already includes orbital motion. Track its acceleration separately
        // during descent so the moving pad cannot pull us back out of alignment.
        val orbitDelta = if (approach) Vec.ZERO else nextOrbit.velocity - targetOrbit.velocity
        val orbitAccel = orbitDelta * (1.0 / dt)
        val pose: Attitude
        val goalVel = if (approach) {
            val localUpNow = shipDir
            val localUpNext = rotatedOffset.unit().let { if (it == Vec.ZERO) localUpNow else it }
            pose = glidePose(ship.orientation, localUpNext, up, finalForward(localUpNext), arcDist, threshold, dt)
            val uprightDot = pose.rotate(Vec.UP) dot localUpNext
            val levelGate = ((uprightDot - 0.86) / 0.12).coerceIn(0.0, 1.0)
            // Stay above the highest peak on the entire arc, even on Ridge.
            val hoverR = maxOf(
                body.radius + 20.0, state.terrain.maximumRadius(body) + 10.0,
                shipOffset.length.coerceAtMost(body.radius + AutopilotController.STANDOFF),
            )
            val tanDir = tangentToward(localUpNow, upNow)
            val tanSpeed = (arcDist * 0.85).coerceIn(1.2, 18.0) * levelGate
            val radialCorr = ((hoverR - shipOffset.length) * 1.4).coerceIn(-6.0, 6.0)
            frameVel + tanDir * tanSpeed + localUpNow * radialCorr
        } else {
            val forward = finalForward(up)
            val desiredPose = padNext?.orientation ?:
                Flight.orientationFromBasis((forward cross up).unit(), up, forward * -1.0)
            pose = rotateToward(ship.orientation, desiredPose, 2.2 * dt)
            val ground = SurfaceGeometry.contact(targetOrbit, ship.position, state.time, state.terrain)
            val touchNow = targetOrbit.center + upNow * radius
            val posErr = touchNow - ship.position
            val tanErr = posErr - upNow * (posErr dot upNow)
            val tanVel = (tanErr * 2.2).limited(3.0)
            val centered = tanErr.length <= (if (home) 0.20 else 0.55)
            val upright = (pose.rotate(Vec.UP) dot up) >= 0.992
            val aligned = (pose.rotate(Vec.FORWARD) dot desiredPose.rotate(Vec.FORWARD)) >= 0.9992
            if (!centered || !upright || (!aligned && ground.height < 5.0)) {
                frameVel + tanVel
            } else {
                // Crossing the centre can still leave lateral momentum. Include the
                // velocity gained while slewing the last lateral burn to zero.
                val drift = ship.velocity - frameVel
                val slip = (drift - upNow * (drift dot upNow)).length
                val accel = ship.orientation.rotate(systems.thrust) * Flight.ACCELERATION + gravity - orbitAccel
                val lateral = accel - upNow * (accel dot upNow)
                val residual = slip + (lateral dot lateral) / (2.0 * AutopilotController.MAX_JERK)
                // Wide skids can meet a slope well before the centre reaches zero height.
                val descent = when {
                    residual > 0.10 -> 0.0
                    ground.height > 8.5 -> 3.4
                    else -> (1.45 + 0.28 * (ground.height - 1.5).coerceAtLeast(0.0)).coerceIn(1.45, 3.4)
                }
                frameVel - upNow * descent
            }
        }
        val net = orbitAccel + AutopilotController.jerkSafeAcceleration(goalVel - ship.velocity - orbitDelta, dt, 10.5)
        val thrust = AutopilotController.slewThrust(ship, systems, net - gravity, dt)
        return AutopilotController.propel(ship, systems, pose, gravity, gravity + thrust, dt)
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
            if (status.mode != FlightSubMode.AUTO_DEPART &&
                !(status.mode == FlightSubMode.FINALE_VOYAGE && time - status.modeSince < 4.0) &&
                body != Solar.sun &&
                !offBerth && input.lift <= .1 && speed <= .5 &&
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
            // Solar corona thermal repulsion: photosphere contact always pushes the craft
            // cleanly away from the Sun so a pilot can never be pinned to its surface.
            if (body == Solar.sun) {
                val bounce = if (hard) .37 else .15
                val outward = maxOf(speed + (1.0 + bounce) * impact, 16.5)
                ship = ship.copy(
                    position = orbit.center + corrected,
                    velocity = ground.groundVelocity + tangent * .90 + normal * outward,
                )
                status = status.copy(
                    mode = FlightSubMode.MANUAL, impactTime = time, impactSpeed = impact,
                    velocityMatched = false, braking = false, autoLand = false,
                    pendingCruiseBodyId = null, pendingFinaleVoyage = false,
                ).announce("日冕热浪推离 · 自动脱离太阳表面", time)
                continue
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
                    velocityMatched = false, braking = false, autoLand = false, pendingCruiseBodyId = null,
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
        val offset = frame.rotate(ground + localUp * (Flight.EYE_CLEARANCE + 16.0))
        val facing = if (station) Attitude.axisAngle(Vec.UP, PI) else Attitude.between(Vec.UP, localUp)
        return GameState(
            time = time, bodies = bodies, phase = GamePhase.COCKPIT_FLIGHT,
            ship = Ship(orbit.center + offset, SurfaceGeometry.velocity(orbit, offset), frame * facing),
            systems = ShipSystems(mode = FlightSubMode.LANDING_ASSIST, headlightsOn = true),
            landedBodyId = null, terrain = atlas,
        )
    }
}
