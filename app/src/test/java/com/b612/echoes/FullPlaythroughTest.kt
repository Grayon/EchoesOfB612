package com.b612.echoes

import com.b612.echoes.audio.SignalMix
import com.b612.echoes.input.FlightInputState
import com.b612.echoes.input.HandGestureFlight
import com.b612.echoes.input.HandPoseSample
import com.b612.echoes.input.HandTrackingFrame
import com.b612.echoes.input.UnifiedFlightInput
import com.b612.echoes.model.Body
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.GameState
import com.b612.echoes.model.Signals
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.model.StoryPhase
import com.b612.echoes.physics.AutopilotController as Pilot
import com.b612.echoes.physics.FlightSimulation
import com.b612.echoes.physics.LandingController
import com.b612.echoes.physics.PlayerSurfaceLocomotion as Walk
import com.b612.echoes.physics.SaharaRig
import com.b612.echoes.physics.ShipFlightPhysics as Flight
import com.b612.echoes.physics.SphericalGravityField as Gravity
import com.b612.echoes.physics.SurfaceAtlas
import com.b612.echoes.physics.SurfaceGeometry
import com.b612.echoes.physics.Vec
import java.io.File
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt
import org.junit.Assert.*
import org.junit.Test

/** One live pilot per test. Only the terrain is supplied at spawn. Every subsequent
 * displacement, including a blink or a boarding, goes through FlightSimulation. */
class FullPlaythroughTest {
    private companion object {
        const val DT = FlightSimulation.STEP
        val idle = FlightInputState()
        val match = FlightInputState(brake = true)
        val terrain by lazy {
            val path = "src/main/assets/worlds/surfaces.bin"
            val file = listOf(File(path), File("app", path)).first { it.isFile }
            SurfaceAtlas.read(file.inputStream())
        }
        val worlds = listOf(Solar.home, Solar.rose, Solar.twilight, Solar.ring, Solar.well, Solar.ridge)

        // Directions in each spinning world, chosen from the height map for ski
        // clearance and a walk to the landmark. These are steering targets only.
        val sites = mapOf(
            Solar.home to Vec(.36, 1.0, .08),
            Solar.rose to Vec(-.10, 1.0, -.38),
            Solar.twilight to Vec(.56, 1.0, -.02),
            Solar.ring to Vec(.56, 1.0, -.12),
            Solar.well to Vec(-.02, 1.0, .44),
            Solar.ridge to Vec(-.34, 1.0, .22),
            Solar.shadow to Vec(-.60, 1.0, -.76),
        )
    }

    private val simulation = FlightSimulation(Flight.onPier().copy(terrain = terrain))
    private val state get() = simulation.state
    private fun context() = "t=${state.time} ${state.phase} ${state.systems.mode} " +
        "lock=${state.systems.lockedBodyId} landed=${state.landedBodyId} " +
        "ship=${state.ship.position} player=${state.player.localPosition} ids=${state.journal.discovered}"

    private fun tick(input: FlightInputState = idle, elapsed: Double = DT): GameState {
        val before = state
        val s = simulation.advance(elapsed, input)
        val ship = s.ship
        val q = ship.orientation
        val player = s.player
        if (s.demo || !s.time.isFinite() || !ship.position.length.isFinite() ||
            !(ship.velocity.length <= Flight.MAX_SPEED + 1e-7) || !ship.angularVelocity.length.isFinite() ||
            !(abs((q.xyz dot q.xyz) + q.w * q.w - 1.0) < 1e-7) || !s.systems.thrust.length.isFinite() ||
            !s.eyeWorldPosition.length.isFinite() || !s.eyeWorldOrientation.rotate(Vec.UP).length.isFinite() ||
            !player.jumpHeight.isFinite() || player.hatchOpen !in 0.0..1.0 ||
            s.systems.impactSpeed !in 0.0..(LandingController.SOFT_IMPACT + 1e-9) ||
            ship.position.length <= Solar.sun.radius + Flight.EYE_CLEARANCE + .01
        ) fail("Invalid state or impact ${s.systems.impactSpeed} m/s · ${context()}")
        // A contact correction or an accidental warp in cruise must not pass as flight.
        if (elapsed == DT && before.phase == GamePhase.COCKPIT_FLIGHT && s.phase == before.phase &&
            (ship.position - before.ship.position - ship.velocity * DT).length > 1e-7
        ) fail("Unexpected flight displacement · ${context()}")
        if (before.journal.complete && before.journal.phase == StoryPhase.EXPLORING &&
            !input.finale && s.phase == GamePhase.COCKPIT_FLIGHT
        ) {
            val entered = ship.position.length < 290.0
            assertEquals(entered, s.journal.phase == StoryPhase.FINALE_SYMPHONY)
            if (entered) assertEquals(s.time, s.journal.concertStart, 0.0)
        }
        return s
    }

    private fun awaitState(
        label: String, seconds: Int, done: () -> Boolean, control: () -> FlightInputState = { idle },
    ) {
        repeat((seconds / DT).toInt()) {
            if (done()) return
            tick(control())
        }
        if (!done()) fail("Timed out after $seconds s waiting for $label · ${context()}")
    }

    private fun board() {
        if (state.phase == GamePhase.ON_FOOT_SURFACE) {
            assertTrue(context(), Walk.canBoard(state))
            tick(FlightInputState(board = true))
        }
        awaitState("beam", 1, { state.phase == GamePhase.BOARDING_BEAM })
        awaitState("pilot seat", 2, { state.phase == GamePhase.LANDED_IDLE })
        assertEquals(Vec.ZERO, state.player.localPosition)
        assertEquals(0.0, state.player.hatchOpen, 0.0)
    }

    private fun start(smooth: Boolean = false) {
        assertEquals(GamePhase.ON_FOOT_SURFACE, state.phase)
        assertEquals(Flight.PIER_START, state.player.localPosition)
        assertTrue(state.onHomePad && state.journal.discovered.isEmpty())
        assertEquals(0, state.journal.count)
        if (state.settings.smoothMovement != smooth) tick(FlightInputState(toggleMovement = true))
        assertEquals(smooth, state.settings.smoothMovement)
        board() // Direct pier interaction leaves the compass for the return visit.
        assertTrue(state.journal.discovered.isEmpty())
    }

    /** Manual translation with bounded sticks. Follow a moving point using its
     * orbital velocity, slow down on approach and compensate the actual multi-body gravity. */
    private fun flyAbove(body: Body, metres: Double) {
        fun error() = body.at(state.time).center + Vec.UP * metres - state.ship.position
        fun drift() = state.ship.velocity - body.at(state.time).velocity
        awaitState("${body.id} +Y $metres m", 65, {
            error().length < .4 && drift().length < .35
        }) {
            check(state.phase == GamePhase.COCKPIT_FLIGHT && !state.systems.mode.automatic) { context() }
            val delta = error()
            val goal = (delta * 1.6).limited(minOf(110.0, sqrt(16.0 * delta.length)))
            val ship = state.ship
            val gravity = Gravity.totalAcceleration(ship.position, state.bodies)
            // At 38 s the moving aim point accelerates at 6.34 m/s², even when
            // flying hundreds of metres above it where the ship feels less gravity.
            // Feed this into the same bounded stick, avoiding a persistent chase error.
            val follow = if (body == Solar.station)
                (body.at(state.time + DT).velocity - body.at(state.time).velocity) * (1.0 / DT)
                else Vec.ZERO
            val burn = ((goal - drift()) * 4.0 + follow - gravity).limited(Flight.ACCELERATION)
            val stick = ship.orientation.inverse().rotate(burn) * (1.0 / Flight.ACCELERATION)
            FlightInputState(right = stick.x, lift = stick.y, forward = -stick.z)
        }
    }

    private fun launch() {
        assertEquals(GamePhase.LANDED_IDLE, state.phase)
        val from = requireNotNull(state.landedBody)
        repeat(90) { tick(FlightInputState(lift = 1.0)) }
        assertEquals(GamePhase.COCKPIT_FLIGHT, state.phase)
        assertNull(state.landedBodyId)
        flyAbove(from, 480.0)
    }

    private fun gaze(body: Body) = state.ship.orientation.inverse()
        .rotate((body.at(state.time).center - state.ship.position).unit())

    // Check moving obstacles before pressing P. The pilot must still choose a
    // detour when the direct transfer is unsafe.
    private fun clearCourse(body: Body): Boolean {
        if (Pilot.candidate(state, gaze(body), manual = true)?.orbit?.body != body) return false
        val back = state.ship.position - body.at(state.time).center
        val axis = back.unit()
        for (second in 0..55) {
            val t = state.time + second
            val target = body.at(t).center
            for (other in Solar.bodies) {
                if (other == body) continue
                val delta = other.at(t).center - target
                val closest = axis * (delta dot axis).coerceIn(0.0, back.length)
                if ((delta - closest).length < other.radius + 40.0) return false
            }
        }
        return true
    }

    private fun lock(body: Body) {
        val aim = gaze(body)
        val side = (aim cross (if (abs(aim.y) < .9) Vec.UP else Vec.RIGHT)).unit()
        val limit = if (body.lockable) 28.0 else 4.0
        val outside = aim + side * Math.tan(Math.toRadians(limit + .1))
        assertNotEquals(body, Pilot.candidate(state, outside, manual = true)?.orbit?.body)
        assertEquals(context(), body, Pilot.candidate(state, aim, manual = true)?.orbit?.body)
        tick(FlightInputState(toggleLock = true, aim = aim))
        assertEquals(context(), body.id, state.systems.lockedBodyId)
    }

    private fun matchOrbit(body: Body) {
        tick(match)
        awaitState("velocity match ${body.id}", 5, { state.systems.velocityMatched }) { match }
        assertEquals(FlightSubMode.MATCHING_VELOCITY, state.systems.mode)
        val target = requireNotNull(Pilot.locked(state))
        assertEquals(body, target.orbit.body)
        assertEquals(0.0, target.relativeVelocity.length, 1e-7)
    }

    private fun navigate(body: Body) {
        if (!clearCourse(body)) {
            flyAbove(body, 480.0)
            flyAbove(body, body.radius + 170.0)
        }
        lock(body)
        matchOrbit(body)
        val modes = mutableListOf<FlightSubMode>()
        tick(FlightInputState(toggleAutopilot = true, requireTargetGaze = true, aim = gaze(body)))
        awaitState("autopilot ${body.id}", 65, {
            val nav = state.systems
            check(nav.lockedBodyId == body.id && nav.mode.automatic) { context() }
            if (nav.mode == FlightSubMode.AUTOPILOT_ACCEL) {
                val lock = requireNotNull(Pilot.locked(state))
                assertTrue("cruise speed ${lock.radialSpeed} exceeded cap · ${context()}",
                    lock.radialSpeed <= Pilot.CRUISE_MAX_SPEED + 1.0)
            }
            if (modes.lastOrNull() != nav.mode) modes += nav.mode
            nav.mode == FlightSubMode.AUTOPILOT_COMPLETE && nav.velocityMatched
        })
        assertEquals(context(), listOf(FlightSubMode.AUTOPILOT_ALIGN, FlightSubMode.AUTOPILOT_ACCEL,
            FlightSubMode.AUTOPILOT_BRAKE, FlightSubMode.AUTOPILOT_COMPLETE), modes)
        val arrival = requireNotNull(Pilot.locked(state))
        assertTrue(context(), arrival.surfaceDistance in 29.0..35.0 && arrival.relativeVelocity.length < .8)
    }

    private fun approachSecret(body: Body) {
        val station = body == Solar.station
        assertFalse(Flight.isEasterEggVisible(body,
            (body.at(state.time).center - state.ship.position).length, state.systems.headlightsOn))
        flyAbove(body, 480.0)
        flyAbove(body, if (station) 180.0 else 175.0)
        if (!station) {
            if (state.systems.headlightsOn) tick(FlightInputState(toggleHeadlights = true))
            assertNotEquals(body, Pilot.candidate(state, gaze(body), manual = true)?.orbit?.body)
            tick(FlightInputState(toggleHeadlights = true))
        }
        // A5: even with the target dead ahead, the ordinary preview used to
        // enable the left window's button excludes it. The manual tap succeeds.
        assertNotEquals(body, Pilot.candidate(state, gaze(body))?.orbit?.body)
        assertTrue(Flight.isEasterEggVisible(body,
            (body.at(state.time).center - state.ship.position).length, state.systems.headlightsOn))
        lock(body)
        val denied = tick(FlightInputState(toggleAutopilot = true)).systems
        assertEquals(FlightSubMode.MANUAL, denied.mode)
        assertTrue(denied.notice.orEmpty().contains(if (station) "自动驾驶不可用" else "手动靠近"))
        matchOrbit(body)
        flyAbove(body, if (station) 22.0 else 44.0)
        if (station) {
            // The station centre is in assist range but outside the legal berth.
            val site = requireNotNull(LandingController.nearby(state))
            assertTrue(context(), site.slide > SurfaceGeometry.BERTH_MARGIN)
        }
        assertEquals(body.id, state.systems.lockedBodyId)
        assertNull(Signals.reading(state))
        assertFalse(body.id in tick(FlightInputState(collect = true)).journal.discovered)
    }

    /** Steer laterally over the chosen patch and yaw towards the walk. The station
     * uses its actual berth and bridge. Keep tracking the rotating spot on descent. */
    private fun land(body: Body) {
        val station = body == Solar.station
        val normal = if (station) Vec.UP else sites.getValue(body).unit()
        val marker = Signals.byId.getValue(body.id).anchor
        val facing = if (station) Vec.FORWARD * -1.0 else (marker - normal * (marker dot normal)).unit()
        assertEquals(context(), body, LandingController.nearby(state)?.orbit?.body)
        tick(FlightInputState(toggleLanding = true))
        var aligned = false
        awaitState("touchdown ${body.id}", 100, { state.phase == GamePhase.LANDED_IDLE }) {
            check(state.systems.mode == FlightSubMode.LANDING_ASSIST) { context() }
            val ground = checkNotNull(LandingController.nearby(state)) { context() }
            check(ground.orbit.body == body) { context() }
            val local = ground.frame.inverse().rotate(ground.offset)
            val error = if (station) (SurfaceGeometry.berth - local).copy(y = 0.0)
                else normal * local.length - local
            val pose = state.ship.orientation
            val stick = pose.inverse().rotate(ground.frame.rotate(error)).copy(y = 0.0).limited(1.0)
            // Station assist already transports the bow to the next deck frame.
            val heading = if (station) ground.frame else SurfaceGeometry.rotation(body, state.time + DT)
            val forward = pose.inverse().rotate(heading.rotate(facing))
            val angle = atan2(forward.x, -forward.z)
            if (error.length < .005 && abs(angle) < .01 &&
                (pose.rotate(Vec.UP) dot ground.normal) > .9999
            ) aligned = true
            FlightInputState(right = stick.x, forward = -stick.z,
                yaw = (angle / (.85 * DT)).coerceIn(-1.0, 1.0), lift = if (aligned) -1.0 else 0.0)
        }
        assertTrue(context(), aligned)
        assertEquals(context(), body.id, state.landedBodyId)
        assertTrue(context(), state.systems.impactSpeed in 3.5..4.2)
        val parked = state.landedOffset
        repeat(120) { tick() }
        assertEquals(GamePhase.LANDED_IDLE, state.phase)
        val offset = state.ship.position - body.at(state.time).center
        val localOffset = SurfaceGeometry.rotation(body, state.time).inverse().rotate(offset)
        assertEquals(0.0, (parked - localOffset).length, 1e-6)
        val contact = SurfaceGeometry.contact(body.at(state.time), state.ship.position, state.time, terrain)
        if (station) assertEquals(body.id, 0.0, contact.height, 1e-6)
        else assertTrue("${body.id} height=${contact.height}", contact.height in -1e-6..3.0)
        assertEquals(0.0, (state.ship.velocity - contact.groundVelocity).length, 1e-6)
        if (station) {
            assertTrue(context(), contact.slide < .01)
            assertEquals(1.0, state.landedRotation.rotate(Vec.FORWARD) dot facing, 1e-6)
        }
        checkSkis(body, contact.height)
    }

    // Check the landed transform independently of the production contact solver.
    private fun checkSkis(body: Body, centerHeight: Double) {
        assertEquals(4, SaharaRig.legs.size)
        val center = if (state.onHomePad) Vec.UP * (body.radius + Flight.EYE_CLEARANCE) else state.landedOffset
        var minGap = Double.POSITIVE_INFINITY
        for (leg in SaharaRig.legs) for (dz in listOf(-.35, .0, .35)) for (dx in listOf(-.15, 0.0, .15)) {
            val sole = Vec(leg.axle.x + dx, -Flight.EYE_CLEARANCE, leg.axle.z + dz)
            val foot = center + state.landedRotation.rotate(sole)
            val gap = if (body == Solar.station) {
                assertTrue((foot - SurfaceGeometry.berth).length < 3.64)
                foot.y
            } else foot.length - terrain.radius(body, foot.unit())
            assertTrue("${body.id} ${leg.tag} dx=$dx dz=$dz gap=$gap · ${context()}", gap >= -1e-5)
            minGap = minOf(minGap, gap)
        }
        assertTrue("${body.id} unsupported: centerHeight=$centerHeight minGap=$minGap",
            minOf(centerHeight, minGap) < 0.05)
    }

    private fun exitShip(body: Body) {
        assertEquals(GamePhase.DISEMBARKING, tick(FlightInputState(disembark = true)).phase)
        awaitState("exit ${body.id}", 2, { state.phase == GamePhase.ON_FOOT_SURFACE })
        assertEquals(1.0, state.player.hatchOpen, 0.0)
        assertFalse(Walk.isBoarding(state, state.player))
        checkFooting(body)
    }

    private fun checkFooting(body: Body) {
        val player = state.player
        val point = state.landedOffset + state.landedRotation.rotate(player.localPosition)
        val up = state.landedRotation.rotate(player.localOrientation.rotate(Vec.UP))
        assertEquals(body.id, state.landedBodyId)
        if (state.onHomePad) {
            assertEquals(Flight.SURFACE_EYE_Y, player.localPosition.y, 1e-6)
            assertEquals(1.0, up dot Vec.UP, 1e-6)
        } else if (body == Solar.station) {
            assertEquals(Walk.STANDING_HEIGHT, point.y, 1e-6)
            val floor = point.copy(y = 0.0)
            val dock = SurfaceGeometry.berth
            assertTrue(context(), (floor - dock).length <= 3.641 ||
                (abs(floor.x - dock.x) <= 1.041 && floor.z in dock.z..-3.5) ||
                (abs(floor.x) <= 4.451 && abs(floor.z) <= 3.801))
        } else {
            assertEquals(body.id, 1.0, up dot point.unit(), 1e-6)
            assertEquals(body.id, terrain.radius(body, point.unit()) + Walk.STANDING_HEIGHT, point.length, 1e-5)
        }
    }

    private fun travel(body: Body, returning: Boolean) {
        val smooth = state.settings.smoothMovement
        val start = state.time
        val maxSteps = (20.0 / DT).toInt()
        var steps = 0
        while (state.phase == GamePhase.ON_FOOT_SURFACE) {
            val player = state.player
            val beam = Flight.BOARDING_RING - player.localPosition
            val arrived = if (returning) beam.length <= 3.35 else Signals.reading(state)?.canReceive == true
            if (arrived) break
            check(++steps <= maxSteps && state.time - start < 20.0) {
                "Surface timeout returning=$returning · ${context()}"
            }
            val delta = if (returning) player.localOrientation.inverse().rotate(beam)
                else state.eyeWorldOrientation.inverse().rotate(requireNotNull(Signals.reading(state)).toLandmark)
            val tangent = delta.copy(y = 0.0)
            if (smooth) {
                val move = tangent.limited(1.0)
                tick(FlightInputState(right = move.x, forward = -move.z))
                assertNull(state.player.blinkDestination)
            } else {
                // Same unprojected tangent request as hand/stick release. Preview
                // and final landing should agree even at a steep change in height.
                val offset = tangent.limited(3.0)
                val preview = Walk.aimPoint(state, offset)
                val request = player.localPosition + player.localOrientation.rotate(offset)
                tick(FlightInputState(teleportTarget = request))
                assertEquals(request, state.player.blinkDestination)
                assertEquals(player.localPosition, state.player.localPosition)
                awaitState("blink", 1, { state.player.blinkDestination == null })
                assertEquals(0.0, (preview.eye - state.player.localPosition).length, 1e-6)
                if (state.phase == GamePhase.ON_FOOT_SURFACE) repeat(10) { tick() }
            }
            if (state.phase == GamePhase.ON_FOOT_SURFACE) checkFooting(body)
        }
        if (!returning) assertTrue(context(), state.time > start)
    }

    private fun explore(body: Body) {
        val before = state.journal
        assertFalse(body.id in before.discovered)
        if (!body.lockable) {
            assertNull(Signals.reading(state))
            assertEquals(before, tick(FlightInputState(collect = true)).journal)
        }
        exitShip(body)
        assertEquals(before, state.journal)
        travel(body, returning = false)
        val reading = requireNotNull(Signals.reading(state))
        assertTrue(reading.onFoot && reading.canReceive)
        assertEquals(body.id, reading.signal.id)
        assertTrue(reading.distance <= if (body == Solar.station) Signals.STATION_ON_FOOT_REACH else Signals.PLANET_ON_FOOT_REACH)
        assertEquals("Must not silently auto-collect ${body.id}", before, state.journal)
        tick(FlightInputState(collect = true))
        val found = state.journal
        assertEquals(before.discovered + body.id, found.discovered)
        assertEquals(before.count + (if (body.lockable) 1 else 0), found.count)
        assertEquals(body.id, found.latest)
        assertEquals(found, tick(FlightInputState(collect = true)).journal)
        travel(body, returning = true)
        board()
        assertEquals(body.id, state.landedBodyId)
        assertEquals(found, state.journal)
    }

    private fun discoverAll(order: List<Body>, fromCabin: Boolean = false) {
        assertEquals(6, Signals.primary.size)
        assertEquals(6, order.size)
        assertEquals(worlds.toSet(), order.toSet())
        val extras = state.journal.discovered
        assertEquals(0, state.journal.count)
        for ((index, body) in order.withIndex()) {
            launch()
            navigate(body)
            if (fromCabin) {
                val reading = requireNotNull(Signals.reading(state))
                assertTrue(reading.canReceive && !reading.onFoot)
                assertEquals(body.id, reading.signal.id)
                tick(FlightInputState(collect = true))
                assertEquals(body.id, state.journal.latest)
                assertEquals(state.time, state.journal.acquiredAt, 0.0)
            }
            land(body)
            if (!fromCabin) explore(body)
            assertEquals(index + 1, state.journal.count)
            assertEquals(extras + order.take(index + 1).map { it.id }, state.journal.discovered)
            // Specs 01: six unlocks the concert. N or flying within 215 m starts it.
            assertEquals(StoryPhase.EXPLORING, state.journal.phase)
            if (index < 5) assertFalse(tick(FlightInputState(finale = true)).journal.playing)
        }
        assertTrue(state.journal.complete)
    }

    private fun checkEnsemble() {
        // A6: this is the normal mix with no album solo. Open the album in
        // concert and audition one collected track to mute the other five.
        val s = state
        val gains = Signals.primary.map { signal ->
            val delta = signal.body.at(s.time).center - s.eyeWorldPosition
            val forward = s.eyeWorldOrientation.rotate(Vec.FORWARD)
            SignalMix.music(signal.id in s.journal.discovered, s.journal.playing,
                delta.length, SignalMix.alignment(forward, delta))
        }
        assertEquals(List(6) { 1.0 }, gains)
    }

    private fun finishConcert(holding: FlightInputState = idle) {
        val start = state.journal.concertStart
        val found = state.journal.discovered
        assertEquals(StoryPhase.FINALE_SYMPHONY, state.journal.phase)
        assertEquals(25.0, Signals.DURATION, 0.0)
        assertEquals("夜晚，当你仰望星空，\n既然我住在其中一颗上，\n对你来说，就好像所有的星星都在笑。",
            Signals.CLOSING_LINE)
        checkEnsemble()
        var ticks = 0
        while (state.journal.phase == StoryPhase.FINALE_SYMPHONY && ticks < 3002) {
            tick(if (ticks == 60) holding.copy(finale = true) else holding)
            assertEquals(start, state.journal.concertStart, 0.0)
            if (++ticks % 120 == 0) checkEnsemble()
        }
        assertEquals(StoryPhase.FREE_ROAM, state.journal.phase)
        assertTrue(context(), state.time - start in 25.0..(25.0 + DT + 1e-7))
        checkEnsemble()
        val again = tick(holding.copy(finale = true)).journal
        assertEquals(StoryPhase.FREE_ROAM, again.phase)
        assertEquals(start, again.concertStart, 0.0)
        assertEquals(found, again.discovered)
    }

    private fun secrets() {
        val before = state.journal
        for (body in listOf(Solar.station, Solar.shadow)) {
            launch()
            approachSecret(body)
            land(body)
            explore(body)
            assertEquals(before.phase, state.journal.phase)
            assertEquals(before.count, state.journal.count)
        }
        assertEquals(before.discovered + setOf(Solar.station.id, Solar.shadow.id), state.journal.discovered)
    }

    @Test fun oneClickAutoCruiseCompletesAllSixPlanetsAndReturnsToSaharaPad() {
        for (body in listOf(Solar.station, Solar.shadow, Solar.sun, Solar.home)) {
            val result = tick(FlightInputState(cruiseBodyId = body.id))
            assertEquals(GamePhase.ON_FOOT_SURFACE, result.phase)
            val expected = if (body == Solar.home) "已位于" else "手动探索"
            assertTrue(result.systems.notice.orEmpty().contains(expected))
            assertNull(result.systems.pendingCruiseBodyId)
            assertFalse(result.systems.autoLand)
        }

        var crossedSun = false
        // The time spent walking puts Ridge behind the Sun at departure from Twilight.
        for (dest in listOf(Solar.rose, Solar.twilight, Solar.ridge, Solar.ring, Solar.well, Solar.home)) {
            val p = state.ship.position
            val delta = dest.at(state.time).center - p
            val line = delta.unit()
            val nearest = p + line * (-(p dot line)).coerceIn(0.0, delta.length)
            if (nearest.length < Solar.sun.radius) crossedSun = true
            val walking = state.phase == GamePhase.ON_FOOT_SURFACE
            if (!walking) assertEquals(GamePhase.LANDED_IDLE, state.phase)
            val source = requireNotNull(state.landedBody)
            fun height() = SurfaceGeometry.contact(source.at(state.time), state.ship.position, state.time, terrain).height
            fun worldThrust() = state.ship.orientation.rotate(state.systems.thrust) * Flight.ACCELERATION
            val parkedHeight = height()
            var lastThrust: Vec? = null
            tick(FlightInputState(cruiseBodyId = dest.id))
            if (walking) {
                awaitState("cruise recall", 1, { state.phase == GamePhase.BOARDING_BEAM })
                assertEquals(dest.id, state.systems.pendingCruiseBodyId)
                awaitState("direct liftoff", 2, { state.phase == GamePhase.COCKPIT_FLIGHT })
                assertEquals(FlightSubMode.AUTO_DEPART, state.systems.mode)
                lastThrust = worldThrust()
                tick()
            }
            assertTrue("First burn must lift clear of ${source.id}", height() > maxOf(0.0, parkedHeight))
            assertEquals(FlightSubMode.AUTO_DEPART, state.systems.mode)
            assertNull(state.systems.pendingCruiseBodyId)
            val stages = mutableListOf<FlightSubMode>()
            awaitState("auto-landing ${dest.id}", 120, { state.phase == GamePhase.LANDED_IDLE }) {
                val nav = state.systems
                check(state.phase == GamePhase.COCKPIT_FLIGHT && nav.autoLand && nav.mode.automatic &&
                    nav.lockedBodyId == dest.id && state.ship.position.length >= Solar.sun.radius + 16.0) { context() }
                if (stages.lastOrNull() != nav.mode) stages += nav.mode
                val thrust = worldThrust()
                lastThrust?.let {
                    val jerk = (thrust - it).length / DT
                    check(jerk <= Pilot.MAX_JERK + 1e-4) { "jerk $jerk · ${context()}" }
                }
                lastThrust = thrust
                idle
            }
            assertEquals(FlightSubMode.AUTO_DEPART, stages.first())
            assertEquals(FlightSubMode.AUTOPILOT_ALIGN, stages[1])
            assertTrue(FlightSubMode.AUTOPILOT_ACCEL in stages)
            assertTrue(FlightSubMode.AUTOPILOT_BRAKE in stages)
            assertEquals(FlightSubMode.AUTO_LANDING, stages.last())
            assertEquals(GamePhase.LANDED_IDLE, state.phase)
            assertEquals(context(), dest.id, state.landedBodyId)
            assertFalse(state.systems.autoLand)
            assertNull(state.systems.pendingCruiseBodyId)
            assertTrue(context(), state.systems.impactSpeed <= 3.8)
            val orbit = dest.at(state.time)
            val ground = SurfaceGeometry.contact(orbit, state.ship.position, state.time, terrain)
            checkSkis(dest, ground.height)
            if (dest == Solar.home) {
                assertTrue(state.onHomePad)
                assertEquals(Vec.ZERO, state.landedOffset)
            } else {
                val marker = Signals.byId.getValue(dest.id).worldPoint(orbit, state.time) - state.ship.position
                val tangent = (marker - ground.normal * (marker dot ground.normal)).unit()
                assertTrue(context(), (state.ship.orientation.rotate(Vec.FORWARD) dot tangent) > 0.999)
            }
            exitShip(dest)
            val start = state.time
            if (dest != Solar.home) travel(dest, returning = false)
            assertTrue(context(), state.time - start < 10.0 && Signals.reading(state)?.canReceive == true)
            // Recall from the rose on foot. Depart the other worlds from the pilot seat.
            if (dest != Solar.rose && dest != Solar.home) {
                travel(dest, returning = true)
                board()
            }
        }
        assertTrue("Expected a departure with the destination behind the Sun", crossedSun)
        assertTrue(state.onHomePad)
    }

    @Test fun fullSolarSystemPlaythroughZeroToFinaleAndFreeRoam() {
        start()
        discoverAll(worlds)
        tick(FlightInputState(finale = true))
        finishConcert()
        secrets()
        assertEquals(Signals.byId.keys, state.journal.discovered)
        assertEquals(StoryPhase.FREE_ROAM, state.journal.phase)
        checkEnsemble()
    }

    @Test fun finaleVoyageLiftsOffFromSixthPlanetAndTurnsCanopyTowardSun() {
        start()
        discoverAll(worlds)
        assertEquals(GamePhase.LANDED_IDLE, state.phase)
        assertEquals(Solar.ridge.id, state.landedBodyId)
        assertTrue(state.journal.complete)
        assertEquals(StoryPhase.EXPLORING, state.journal.phase)

        val parked = state
        tick(FlightInputState(finale = true, finaleVoyage = true))
        assertEquals(GamePhase.COCKPIT_FLIGHT, state.phase)
        assertEquals(FlightSubMode.FINALE_VOYAGE, state.systems.mode)
        assertEquals(StoryPhase.FINALE_SYMPHONY, state.journal.phase)
        assertNull(state.landedBodyId)
        assertEquals(parked.time, state.systems.modeSince, 0.0)
        assertEquals(state.time, state.journal.concertStart, 0.0)
        // tick checks consecutive flight frames. Include the first burn off the sloping rock too.
        assertEquals(0.0, (state.ship.position - parked.ship.position - state.ship.velocity * DT).length, 1e-7)
        val offset = state.ship.position - Solar.ridge.at(state.time).center
        assertTrue(offset.length > parked.landedOffset.length)
        val deckPose = SurfaceGeometry.rotation(Solar.ridge, state.time) * parked.landedRotation
        assertEquals(1.0, deckPose.rotate(Vec.UP) dot state.ship.orientation.rotate(Vec.UP), 1e-12)
        assertEquals(1.0, deckPose.rotate(Vec.FORWARD) dot state.ship.orientation.rotate(Vec.FORWARD), 1e-12)

        fun worldThrust() = state.ship.orientation.rotate(state.systems.thrust) * Flight.ACCELERATION
        fun height() = SurfaceGeometry.contact(Solar.ridge.at(state.time), state.ship.position, state.time, terrain).height
        var handedOff = false
        repeat((26.0 / DT).toInt()) {
            val age = state.time - parked.time
            val before = worldThrust()
            tick()
            assertEquals(GamePhase.COCKPIT_FLIGHT, state.phase)
            assertEquals(parked.systems.impactTime, state.systems.impactTime, 0.0)
            assertTrue(state.ship.position.length >= Solar.sun.radius + 16.0)
            val playing = state.time - state.journal.concertStart < Signals.DURATION
            assertEquals(if (playing) StoryPhase.FINALE_SYMPHONY else StoryPhase.FREE_ROAM, state.journal.phase)
            val jerk = (worldThrust() - before).length / DT
            assertTrue("jerk=$jerk at age=$age", jerk <= Pilot.MAX_JERK + 1e-4)
            if (age < Signals.DURATION + 0.5) {
                assertEquals(FlightSubMode.FINALE_VOYAGE, state.systems.mode)
            } else {
                assertEquals(FlightSubMode.MANUAL, state.systems.mode)
                if (!handedOff) {
                    assertTrue(state.systems.velocityMatched)
                    assertFalse(state.systems.braking)
                    handedOff = true
                }
            }
            if (age >= 8.0) {
                assertTrue("Ridge clearance at age=$age", height() > 25.0)
                val toSun = (Vec.ZERO - state.ship.position).unit()
                val alignment = state.ship.orientation.rotate(Vec.FORWARD) dot toSun
                assertTrue("Sun outside canopy at age=$age", alignment > 0.85)
            }
        }
        assertTrue(handedOff)
        assertEquals(StoryPhase.FREE_ROAM, state.journal.phase)
        assertEquals(FlightSubMode.MANUAL, state.systems.mode)
    }

    @Test fun bothHiddenEasterEggsReachableAndDiscoverable() {
        start()
        secrets()
        assertEquals(0, state.journal.count)
        assertFalse(tick(FlightInputState(finale = true)).journal.playing)
        assertEquals(2, state.journal.discovered.size)
    }

    @Test fun alternateOrderAndSmoothLocomotionPlaythrough() {
        start(smooth = true)
        secrets() // Both secrets can precede the six primaries without counting towards them.
        discoverAll(listOf(Solar.ring, Solar.well, Solar.home, Solar.ridge, Solar.twilight, Solar.rose))
        assertTrue(state.settings.smoothMovement)
        assertEquals(Signals.byId.keys, state.journal.discovered)
        tick(FlightInputState(finale = true))
        finishConcert()
        assertEquals(Solar.rose.id, state.journal.latest)
    }

    @Test fun finaleAndPostFinaleFreeRoamControlsRemainOperational() {
        start()
        discoverAll(worlds.reversed(), fromCabin = true)
        launch()
        // The first step inside the solar trigger starts the clock without N.
        flyAbove(Solar.sun, 250.0)
        assertTrue(state.ship.position.length < 290.0)
        assertTrue(state.journal.concertStart > 0.0)
        finishConcert(match)
        assertTrue(state.systems.velocityMatched)
        val completed = state.journal
        navigate(Solar.rose)
        land(Solar.rose)
        exitShip(Solar.rose)
        tick(FlightInputState(toggleMovement = true))
        val here = state.player.localPosition
        repeat(60) { tick(FlightInputState(forward = 1.0)) }
        assertTrue((state.player.localPosition - here).length > 1.0)
        board()
        launch()
        assertEquals(completed, state.journal)
        // X is tested only after completing the trip. It must preserve the save.
        val reset = tick(FlightInputState(returnToPad = true))
        assertTrue(reset.onHomePad && reset.settings.smoothMovement)
        assertEquals(GamePhase.ON_FOOT_SURFACE, reset.phase)
        assertEquals(completed, reset.journal)
    }

    @Test fun everyDirectedPrimaryTransferHasABoundedPilotedRoute() {
        start()
        val routes = mutableSetOf<Pair<Body, Body>>()
        fun transfer(destination: Body) {
            val from = requireNotNull(state.landedBody)
            launch()
            navigate(destination)
            land(destination)
            assertTrue(routes.add(from to destination))
        }
        // Visit non-neighbours out and back, take each adjacent edge once on
        // the way out, then return along the chain. No respawn between legs.
        for (i in worlds.indices) {
            for (j in i + 2..worlds.lastIndex) {
                transfer(worlds[j])
                transfer(worlds[i])
            }
            if (i < worlds.lastIndex) transfer(worlds[i + 1])
        }
        for (i in worlds.lastIndex - 1 downTo 0) transfer(worlds[i])
        assertEquals(30, routes.size)
        assertEquals(Solar.home, state.landedBody)
    }

    @Test fun handGestureAndEdgeCaseResilience() {
        val input = UnifiedFlightInput()
        val fist = HandPoseSample(
            pinchPoint = Vec(-.2, -.25, -.38), pinchDistance = .07,
            palmPosition = Vec(-.2, -.28, -.33), palmNormal = Vec.UP * -1.0,
            knuckleAxis = Vec.RIGHT, middleRingLittleAvgDist = .045, fourFingerAvgDist = .045,
            thumbExtensionDist = .04,
        )
        fun HandPoseSample.moved(delta: Vec) =
            copy(palmPosition = palmPosition + delta, pinchPoint = pinchPoint + delta)
        val rightFist = fist.moved(Vec.RIGHT * .62).copy(thumbExtensionDist = .082)
        val open = fist.copy(middleRingLittleAvgDist = .112, fourFingerAvgDist = .112)
        val openRight = open.moved(Vec.RIGHT * .62)
        val dt = .05
        val travel = maxOf(HandGestureFlight.FULL_TRAVEL_M, 0.25)
        val releaseSteps = (HandGestureFlight.FIST_RELEASE_GRACE_S / dt).toInt() + 2
        fun sample(seconds: Double = dt): FlightInputState {
            val control = input.sample(seconds, state.phase, state.player.localPosition, state.player.localYaw,
                state.player.surfaceBasis, state.settings.smoothMovement,
                landingAssist = state.systems.mode == FlightSubMode.LANDING_ASSIST)
            tick(control, seconds)
            return control
        }
        fun frame(left: HandPoseSample? = null, right: HandPoseSample? = null, seconds: Double = dt): FlightInputState {
            val hands = if (left == null && right == null) null else {
                HandTrackingFrame(left, right, timestampNanos = ((state.time + seconds) * 1e9).toLong())
            }
            input.handsChanged(hands)
            val control = sample(seconds)
            if (hands != null) {
                assertFalse("Unexpected hand action: $control", control.interact || control.board ||
                    control.disembark || control.brake ||
                    control.toggleLock || control.toggleAutopilot)
                assertNull(control.teleportTarget)
            }
            return control
        }
        fun checkThrust(axes: Vec, control: FlightInputState) {
            val expected = Vec(
                axes.x * HandGestureFlight.HAND_STRAFE_SCALE,
                axes.y * HandGestureFlight.HAND_LIFT_SCALE,
                axes.z * HandGestureFlight.HAND_CRUISE_SCALE,
            )
            assertEquals(context(), GamePhase.COCKPIT_FLIGHT, state.phase)
            assertEquals("Expected $expected, got ${control.thrust}", 0.0, (expected - control.thrust).length, 1e-9)
            assertEquals(control.thrust, state.systems.thrust)
            assertEquals(0.0, abs(control.yaw) + abs(control.pitch) + abs(control.roll), 0.0)
        }
        fun releaseRightFist() {
            assertEquals(idle, frame(right = rightFist, seconds = .1))
            repeat(releaseSteps) { assertEquals(idle, frame(right = openRight)) }
        }

        // Hands walk continuously even when the stick would aim a blink.
        assertEquals(GamePhase.ON_FOOT_SURFACE, state.phase)
        assertEquals(Flight.PIER_START, state.player.localPosition)
        if (state.settings.smoothMovement) tick(FlightInputState(toggleMovement = true))
        if (!state.settings.snapTurn) tick(FlightInputState(toggleTurning = true))
        assertFalse(state.settings.smoothMovement)
        val signs = listOf(1.0, -1.0)
        for (sign in signs) {
            assertEquals(idle, frame(fist, rightFist, seconds = .1))
            repeat(2) {
                val before = state.player
                val walk = frame(fist.moved(Vec.FORWARD * (travel * sign)), rightFist)
                assertEquals(sign, walk.forward, 1e-9)
                val stride = before.localOrientation.rotate(Vec.FORWARD) * (Walk.WALK_SPEED * dt * sign)
                assertEquals(0.0, (state.player.localPosition - before.localPosition - stride).length, 1e-9)
                assertNull(state.player.blinkDestination)
            }
            val yaw = state.player.localYaw
            val turn = frame(fist, rightFist.moved(Vec.RIGHT * (travel * sign)))
            assertEquals(sign, turn.yaw, 1e-9)
            assertEquals(yaw - sign * Math.PI / 6, state.player.localYaw, 1e-9)
            repeat(releaseSteps) { assertEquals(idle, frame(open, openRight)) }
            assertNull(state.player.blinkDestination)
            assertEquals(GamePhase.ON_FOOT_SURFACE, state.phase)
        }

        // Turn away from the ship and step off the pier, beyond even ordinary teleport range.
        repeat(4) {
            val yaw = state.player.localYaw
            input.triggerSnapTurn(1)
            assertEquals(1, frame().snapTurnStep)
            assertEquals(yaw - Math.PI / 6, state.player.localYaw, 1e-9)
        }
        val step = Walk.aimPoint(state, Vec.FORWARD * 3.5)
        input.triggerStepForward()
        assertTrue(frame().stepForward)
        assertEquals(0.0, (step.eye - requireNotNull(state.player.blinkDestination)).length, 1e-8)
        awaitState("seated step", 1, { state.player.blinkDestination == null })
        assertEquals(0.0, (step.eye - state.player.localPosition).length, 1e-8)
        assertFalse(Walk.canBoard(state))
        assertTrue(Walk.distanceToBeam(state.player.localPosition) > 10.01)

        fun boardAndLaunch(): FlightInputState {
            assertEquals(GamePhase.ON_FOOT_SURFACE, state.phase)
            input.triggerBoard()
            assertTrue(frame().board)
            assertEquals(Flight.BOARDING_RING, state.player.blinkDestination)
            awaitState("boarding recall", 1, { state.phase == GamePhase.BOARDING_BEAM })
            board()
            releaseRightFist()
            assertEquals(GamePhase.LANDED_IDLE, state.phase)
            assertEquals(idle, frame(fist, seconds = .1))
            assertEquals(Vec.ZERO, frame(fist.moved(Vec.UP * -travel)).thrust)
            assertEquals(Vec.ZERO, frame(fist.moved(Vec.FORWARD * travel)).thrust)
            assertEquals(GamePhase.LANDED_IDLE, state.phase)
            val raised = fist.moved(Vec.UP * travel)
            val lift = frame(raised)
            assertEquals(HandGestureFlight.HAND_LIFT_SCALE, lift.lift, 1e-9)
            assertEquals(0.0, lift.forward, 0.0)
            checkThrust(Vec.UP, lift)
            // Leave enough altitude to coast through the steering checks at capped lift.
            val climbSteps = if (HandGestureFlight.HAND_LIFT_SCALE < 0.65) 62 else 44
            repeat(climbSteps) { checkThrust(Vec.UP, frame(raised)) }
            assertTrue(requireNotNull(LandingController.nearby(state)).height > 0.0)
            return lift
        }
        boardAndLaunch()
        // Left fist provides full 6-axis omnidirectional linear thrust (X strafe, Y lift, Z cruise).
        for (sign in signs) {
            checkThrust(Vec.RIGHT * sign, frame(fist.moved(Vec.RIGHT * (travel * sign))))
            checkThrust(Vec.FORWARD * sign, frame(fist.moved(Vec.FORWARD * (travel * sign))))
            checkThrust(Vec.UP * sign, frame(fist.moved(Vec.UP * (travel * sign))))
            val combined = (Vec.RIGHT + Vec.UP + Vec.FORWARD) * sign
            checkThrust(combined, frame(fist.moved(combined * travel)))
        }
        // A tracked opening keeps the anchor through the release grace and releases once it expires.
        val forwardPalm = open.copy(palmNormal = Vec.FORWARD)
        val raisedPalm = forwardPalm.moved(Vec.UP * travel)
        checkThrust(Vec.UP, frame(fist.moved(Vec.UP * travel)))
        val graceSteps = (HandGestureFlight.FIST_RELEASE_GRACE_S / DT).toInt() - 1
        var remainingSteps = graceSteps
        while (remainingSteps > 0) {
            val take = minOf(remainingSteps, 6)
            checkThrust(Vec.UP, frame(raisedPalm, seconds = take * DT))
            remainingSteps -= take
        }
        checkThrust(Vec.ZERO, frame(raisedPalm, seconds = 2 * DT))
        repeat(6) { assertEquals(idle, frame(forwardPalm)) }

        assertEquals(idle, frame(right = rightFist, seconds = .1))
        assertTrue(input.lastHandOutput.joystick.active)
        fun twist(degrees: Double): HandPoseSample {
            val radians = Math.toRadians(degrees)
            return rightFist.copy(knuckleAxis = Vec(Math.cos(radians), -Math.sin(radians), 0.0))
        }
        for (sign in signs) {
            val yaw = frame(right = rightFist.moved(Vec.RIGHT * (travel * sign)))
            assertEquals(HandGestureFlight.HAND_STEER_SCALE * sign, yaw.yaw, 1e-9)
            assertEquals(0.0, yaw.pitch, 0.0)
            assertTrue(state.ship.angularVelocity.y * sign < 0.0)
            val pitch = frame(right = rightFist.moved(Vec.UP * (travel * sign)))
            assertEquals(HandGestureFlight.HAND_STEER_SCALE * sign, pitch.pitch, 1e-9)
            assertEquals(0.0, pitch.yaw, 0.0)
            assertTrue(state.ship.angularVelocity.x * sign > 0.0)
            assertEquals(idle, frame(right = twist(60.0 * sign)))
            assertEquals(idle, frame(right = twist(90.0 * sign)))
            assertEquals(0.0, state.ship.angularVelocity.z, 0.0)
        }
        // A UI pinch with three extended fingers must not engage steering after fist release.
        releaseRightFist()
        val pointer = openRight.copy(pinchDistance = .02, fourFingerAvgDist = .059)
        repeat(4) {
            assertEquals(idle, frame(right = pointer.moved(Vec(travel, travel, 0.0) * signs[it % 2])))
        }
        assertFalse(input.lastHandOutput.joystick.active)
        assertNull(state.systems.lockedBodyId)
        assertEquals(FlightSubMode.MANUAL, state.systems.mode)

        // Floating grab-orb is retired in v1.3; right hand stays dedicated to steering and orb calls are clean no-ops.
        input.toggleThrustOrb()
        repeat(5) { assertEquals(idle, frame()) }
        assertFalse(input.lastHandOutput.thrustOrb.floating)
        assertEquals(0.0, input.lastHandOutput.thrustOrb.deployProgress, 0.0)
        input.beginSpatialOrbDrag()
        input.addSpatialOrbDrag(Vec.FORWARD * .08)
        assertFalse(input.lastHandOutput.thrustOrb.grabbed)
        input.endSpatialOrbDrag()
        val stowed = input.lastHandOutput.thrustOrb
        assertFalse(stowed.floating || stowed.grabbed)
        assertEquals(0.0, stowed.deployProgress, 0.0)
        assertEquals(Vec.ZERO, stowed.knobOffset)

        input.triggerLanding()
        assertTrue(frame().toggleLanding)
        assertEquals(FlightSubMode.LANDING_ASSIST, state.systems.mode)
        val landKey = FlightInputState(toggleLanding = true)
        repeat(3) {
            assertEquals(FlightSubMode.MANUAL, tick(landKey).systems.mode)
            assertEquals(FlightSubMode.LANDING_ASSIST, tick(landKey).systems.mode)
        }

        // Hover while testing the three independent menu gates and the release timer.
        val palm = open.copy(palmPosition = Vec(0.0, 0.0, -.45), palmNormal = Vec.FORWARD * -1.0)
        fun hidden(pose: HandPoseSample) {
            assertEquals(idle, frame(pose))
            assertFalse(input.lastHandOutput.palmMenu.visible)
        }
        repeat(6) { hidden(palm.copy(fourFingerAvgDist = .090)) }
        repeat(6) { hidden(palm.copy(palmNormal = Vec(.63, 0.0, .77).unit())) }
        repeat(3) {
            hidden(palm.moved(Vec.RIGHT * .016)) // 0.32 m/s in both directions
            hidden(palm)
        }
        repeat(2) { hidden(fist.copy(palmPosition = palm.palmPosition)) }
        repeat((HandGestureFlight.FIST_RELEASE_GRACE_S / dt).toInt()) { hidden(palm) } // fist release grace
        repeat(9) { hidden(palm) } // 0.45 s cooldown
        repeat(5) { hidden(palm) }
        frame(palm) // 0.30 s of fresh dwell
        assertTrue(input.lastHandOutput.trackingActive && input.lastHandOutput.palmMenu.visible)
        repeat(4) { sample() } // Frozen timestamp through the 0.20 s tracking timeout.
        assertTrue(input.lastHandOutput.palmMenu.visible)
        sample()
        assertFalse(input.lastHandOutput.trackingActive || input.lastHandOutput.palmMenu.visible)
        repeat(5) { hidden(palm) }
        frame(palm)
        assertTrue(input.lastHandOutput.palmMenu.visible)

        assertEquals(idle, frame(fist, seconds = .1))
        val lowered = fist.moved(Vec.UP * -travel)
        val descentStart = state.time
        do {
            assertEquals(FlightSubMode.LANDING_ASSIST, state.systems.mode)
            val down = frame(lowered)
            assertEquals(-HandGestureFlight.HAND_LIFT_SCALE, down.lift, 1e-9)
            assertEquals(0.0, down.forward, 0.0)
            assertEquals(0.0, down.right, 0.0)
        } while (state.phase == GamePhase.COCKPIT_FLIGHT && state.time - descentStart < 26.0)
        assertEquals(context(), GamePhase.LANDED_IDLE, state.phase)
        assertTrue(state.systems.impactTime > descentStart)
        assertTrue(state.systems.impactSpeed <= LandingController.SOFT_IMPACT)
        input.triggerDisembark()
        assertTrue(frame().disembark)
        assertEquals(GamePhase.DISEMBARKING, state.phase)
        repeat(8) { tick(FlightInputState(disembark = true, toggleLanding = true, toggleAutopilot = true)) }
        awaitState("explicit exit", 2, { state.phase == GamePhase.ON_FOOT_SURFACE })
        val lift = boardAndLaunch()
        flyAbove(Solar.home, 480.0)

        for (invalid in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            val old = state
            assertSame(old, tick(lift, invalid))
        }
        val time = state.time
        tick(FlightInputState(toggleLock = true, aim = Vec.ZERO), Double.MAX_VALUE)
        assertEquals(.1, state.time - time, 1e-8)
        assertNull(state.systems.lockedBodyId)
        assertEquals(Vec.ZERO, Vec.ZERO.unit())

        lock(Solar.home)
        input.triggerAutopilot()
        assertTrue(frame().toggleAutopilot)
        assertEquals(FlightSubMode.AUTOPILOT_ALIGN, state.systems.mode)
        awaitState("reverse burn", 20, { state.systems.mode == FlightSubMode.AUTOPILOT_BRAKE })
        input.triggerLock()
        assertTrue(frame().toggleLock)
        assertNull(state.systems.lockedBodyId)
        assertEquals(FlightSubMode.MANUAL, state.systems.mode)
        val other = worlds.drop(1).first {
            Pilot.candidate(state, gaze(it), manual = true)?.orbit?.body == it && clearCourse(it)
        }
        lock(other)
        val auto = FlightInputState(toggleAutopilot = true)
        assertEquals(FlightSubMode.AUTOPILOT_ALIGN, tick(auto).systems.mode)
        assertEquals(FlightSubMode.MANUAL, tick(auto).systems.mode)
        matchOrbit(other)
    }

    @Test fun boardingFromFarEndOfPierDoesNotExtendOrdinaryTeleportRange() {
        repeat(10) { tick(FlightInputState(forward = -1.0)) }
        val foot = state.player.localPosition
        assertTrue(context(), SaharaRig.onPier(foot.x, foot.z))
        assertTrue(Walk.distanceToBeam(foot) > 10.01)
        assertTrue(Walk.canBoard(state))
        tick(FlightInputState(teleportTarget = Flight.BOARDING_RING))
        assertNull(state.player.blinkDestination)
        assertEquals(foot, state.player.localPosition)
        board()
        assertTrue(state.onHomePad && state.journal.discovered.isEmpty())
    }

    @Test fun grazingSolarSightlineNeedsASeparateRouteCheck() {
        start()
        val target = Solar.twilight
        // Scan forward on the pad for a launch window where a 1.5 s lift leaves Twilight
        // clearing the solar limb by 4..13 m (visible to candidate, rejected by solar safety).
        var foundWindow = false
        var steps = 0
        while (!foundWindow && steps++ < 1200) {
            val shipPos = state.ship.position
            val dest = target.at(state.time).center
            val delta = dest - shipPos
            val ray = delta.unit()
            val along = (shipPos * -1.0) dot ray
            val coarseGap = (shipPos cross ray).length - Solar.sun.radius
            if (along > 0.0 && along < delta.length && coarseGap in -15.0..45.0) {
                val probe = FlightSimulation(state)
                repeat(180) { probe.advance(DT, FlightInputState(lift = 1.0)) }
                val ps = probe.state
                val pDest = target.at(ps.time).center
                val pDelta = pDest - ps.ship.position
                val pRay = pDelta.unit()
                val pAlong = (ps.ship.position * -1.0) dot pRay
                val pGap = (ps.ship.position cross pRay).length - Solar.sun.radius
                val pGaze = ps.ship.orientation.inverse().rotate(pRay)
                if (pAlong > 0.0 && pAlong < pDelta.length && pGap in 4.0..13.0 &&
                    Pilot.candidate(ps, pGaze, manual = true)?.orbit?.body == target
                ) {
                    foundWindow = true
                    break
                }
            }
            repeat(30) { tick() }
        }
        assertTrue("No solar-limb grazing window found · ${context()}", foundWindow)
        val launchTime = state.time
        repeat(180) { tick(FlightInputState(lift = 1.0)) }
        val ray = (target.at(state.time).center - state.ship.position).unit()
        val gap = (state.ship.position cross ray).length - Solar.sun.radius
        assertTrue("solar limb clearance $gap", gap in 4.0..13.0)
        assertEquals(target, Pilot.candidate(state, gaze(target), manual = true)?.orbit?.body)
        assertFalse(clearCourse(target))
        assertEquals(launchTime + 1.5, state.time, 1e-7)
        lock(target)
        val rejected = tick(FlightInputState(toggleAutopilot = true)).systems
        assertEquals(FlightSubMode.MANUAL, rejected.mode)
        assertTrue(rejected.notice.orEmpty().contains("太阳"))
        assertEquals(0.0, rejected.thrust.length, 0.0)
        // The rejected route must leave the current coast safe without pilot correction.
        repeat(600) {
            tick()
            assertTrue(context(), state.ship.position.length >= Solar.sun.radius + 12.0)
            assertFalse(state.systems.mode.automatic)
        }
        assertEquals(target.id, state.systems.lockedBodyId)
        tick(FlightInputState(toggleLock = true))
        flyAbove(Solar.home, 480.0)
        navigate(target)
        land(target)
    }
}
