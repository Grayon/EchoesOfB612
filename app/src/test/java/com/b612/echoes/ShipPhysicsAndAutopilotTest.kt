package com.b612.echoes

import com.b612.echoes.audio.CockpitAudio
import com.b612.echoes.audio.CockpitAudioModel
import com.b612.echoes.audio.PropulsionAudioInput
import com.b612.echoes.input.FlightDemonstration
import com.b612.echoes.input.FlightInputState
import com.b612.echoes.input.HandGestureFlight
import com.b612.echoes.model.Body
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.Journal
import com.b612.echoes.model.ShipSystems
import com.b612.echoes.model.Signals
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.AutopilotController as Pilot
import com.b612.echoes.model.GameState
import com.b612.echoes.model.Ship
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.FlightSimulation
import com.b612.echoes.physics.LandingController
import com.b612.echoes.physics.SaharaRig
import com.b612.echoes.physics.ShipFlightPhysics as Flight
import com.b612.echoes.physics.SphericalGravityField as Gravity
import com.b612.echoes.physics.SurfaceAtlas
import com.b612.echoes.physics.SurfaceGeometry
import com.b612.echoes.physics.Vec
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class ShipPhysicsAndAutopilotTest {
    private val idle = FlightInputState()
    private val lift = FlightInputState(lift = 1.0)
    private val origin = Ship(Vec.ZERO, Vec.ZERO)
    private val dt = FlightSimulation.STEP
    private val atlas by lazy {
        val path = "src/main/assets/worlds/surfaces.bin"
        SurfaceAtlas.read(listOf(File(path), File("app", path)).first { it.isFile }.inputStream())
    }

    private fun near(expected: Vec, actual: Vec, tolerance: Double = 1e-7) =
        assertEquals(0.0, (actual - expected).length, tolerance)

    /** Angles in degrees from the player's level gaze, including the pier offset and yaw. */
    private class SkyDisk(offset: Vec, radius: Double) {
        val distance = offset.length
        val direction = offset.unit()
        val altitude = Math.toDegrees(asin(direction.y))
        val azimuth = Math.toDegrees(atan2(direction.x, -direction.z))
        val angularRadius = Math.toDegrees(asin(radius / distance))
        fun separation(other: SkyDisk) = Math.toDegrees(acos((direction dot other.direction).coerceIn(-1.0, 1.0)))
    }

    private fun GameState.skyDisk(body: Body): SkyDisk {
        val offset = bodies.first { it.body == body }.center - eyeWorldPosition
        return SkyDisk(eyeWorldOrientation.inverse().rotate(offset), body.radius)
    }

    @Test fun saharaIsTheThirdPlanetWithAShortSolarDay() {
        val planets = Solar.bodies.filter { it.lockable }.sortedBy { it.orbit }
        assertEquals(listOf(Solar.twilight, Solar.rose, Solar.home, Solar.well, Solar.ring, Solar.ridge), planets)
        assertEquals(listOf(440.0, 600.0, 780.0, 970.0, 1150.0, 1340.0), planets.map { it.orbit })
        assertEquals(listOf(105.0, 150.0, 210.0, 265.0, 320.0, 380.0), planets.map { it.period })
        assertEquals(38.0, Solar.station.period, 0.0)
        assertEquals(380.0, Solar.shadow.period, 0.0)
        assertEquals(listOf(128.0, 220.0, 150.0, 260.0, 210.0, 310.0), planets.map { it.spin })
        for ((body, expectedTiltDeg) in listOf(
            Solar.twilight to 16.0,
            Solar.rose to 12.0,
            Solar.well to 14.0,
            Solar.ring to 25.0,
            Solar.ridge to 18.0,
        )) {
            val tiltDeg = Math.toDegrees(acos((SurfaceGeometry.spinAxis(body) dot Vec.UP).coerceIn(-1.0, 1.0)))
            assertEquals("Axial tilt for ${body.id}", expectedTiltDeg, tiltDeg, 1e-6)
        }
        val day = 1.0 / (1.0 / Solar.home.spin - 1.0 / Solar.home.period)
        assertEquals(525.0, day, 0.05)
        near(Flight.onPier().skyDisk(Solar.sun).direction, Flight.onPier(day).skyDisk(Solar.sun).direction)
    }

    @Test fun temperateSaharaPierSeesHighNoonFullNightAndAnotherSunrise() {
        val pier = Flight.onPier()
        val up = pier.eyeWorldOrientation.rotate(Vec.UP)
        val radial = (pier.eyeWorldPosition - Solar.home.at(0.0).center).unit()
        assertTrue(Math.toDegrees(asin(up.y)) in 27.0..33.0)
        assertTrue(Math.toDegrees(asin(radial.y)) in 27.0..33.0)

        val sun = (0..525 step 3).map { Flight.onPier(it.toDouble()).skyDisk(Solar.sun) }
        assertTrue(sun.first().separation(sun[15]) >= 20.0)
        val noon = sun.indices.maxBy { sun[it].altitude }
        val night = sun.indices.minBy { sun[it].altitude + sun[it].angularRadius }
        assertTrue(noon < night)
        assertTrue(sun[noon].altitude > 45.0)
        assertTrue(sun[night].altitude + sun[night].angularRadius < -15.0)
        assertTrue(sun.drop(night).zipWithNext().any { (a, b) -> a.altitude <= 0.0 && b.altitude > 0.0 })
    }

    @Test fun sunriseFramesTheShipHidesTheStationAndLeavesRoseClearOfTheSun() {
        val pier = Flight.onPier()
        val sun = pier.skyDisk(Solar.sun)
        assertTrue(sun.altitude in 10.0..22.0)
        assertTrue(abs(sun.azimuth) <= 22.0)
        assertTrue(Flight.onPier(5.0).skyDisk(Solar.sun).altitude > sun.altitude)
        val station = pier.skyDisk(Solar.station)
        assertTrue(station.distance > sun.distance + Solar.sun.radius)
        assertTrue(sun.separation(station) + station.angularRadius < sun.angularRadius)

        for (second in 0..15) {
            val view = Flight.onPier(second.toDouble())
            val star = view.skyDisk(Solar.sun)
            val rose = view.skyDisk(Solar.rose)
            assertTrue("Rose at $second s: ${rose.distance} m", rose.distance in 260.0..385.0)
            assertTrue(rose.altitude > rose.angularRadius && abs(rose.azimuth) < 95.0)
            assertTrue(star.separation(rose) - star.angularRadius - rose.angularRadius > 20.0)
        }
    }

    @Test fun journeyKeepsRoseInSightFromLiftoffThroughAllAutopilotStages() {
        for (hz in listOf(30, 60, 90)) {
            val demo = FlightDemonstration()
            val sim = FlightSimulation(Flight.onPier().copy(terrain = atlas))
            val stages = mutableListOf<FlightSubMode>()
            for (frame in 1..56 * hz) {
                val state = sim.advance(1.0 / hz, demo.next(sim.state, idle))
                if (state.phase != GamePhase.COCKPIT_FLIGHT) continue
                val aim = state.skyDisk(Solar.rose).direction
                val target = requireNotNull(Pilot.candidate(state, aim)) { "Rose obscured at ${state.time} s ($hz Hz)" }
                assertEquals(Solar.rose, target.orbit.body)
                // Limit the solar clearance check to the segment ending at Rose.
                val p = state.ship.position
                val along = (-(p dot target.direction)).coerceIn(0.0, target.distance)
                assertTrue((p + target.direction * along).length > Solar.sun.radius * 2.4)
                val mode = state.systems.mode
                if (stages.lastOrNull() != mode) stages += mode
                if (mode == FlightSubMode.AUTOPILOT_COMPLETE) break
            }
            assertEquals("$hz Hz", listOf(FlightSubMode.MANUAL, FlightSubMode.AUTOPILOT_ALIGN,
                FlightSubMode.AUTOPILOT_ACCEL, FlightSubMode.AUTOPILOT_BRAKE, FlightSubMode.AUTOPILOT_COMPLETE), stages)
        }
    }

    @Test fun circularOrbitsAndShadowRemainSynchronized() {
        assertEquals(9, Solar.bodies.size)
        assertEquals(9, Solar.bodies.map { it.id }.distinct().size)
        for (body in Solar.bodies) {
            val state = body.at(31.0)
            near(state.center, body.at(31.0 + body.period).center)
            // A 1 ms half-step has 1.75e-7 m/s truncation error on SUN-44.
            val h = .0005
            near(state.velocity, (body.at(31.0 + h).center - body.at(31.0 - h).center) * (.5 / h))
        }
        for (time in listOf(0.0, 135.0, 244.0, 5000.0)) {
            val ridge = Solar.ridge.at(time).center
            near(ridge.unit() * 165.0, Solar.shadow.at(time).center - ridge)
        }
    }

    @Test fun nearKeplerStationBalancesSolarPullAndWorldsSlowOutwards() {
        val station = Solar.station
        val order = listOf(station, Solar.twilight, Solar.rose, Solar.home, Solar.well, Solar.ring, Solar.ridge)
        for ((inside, outside) in order.zipWithNext()) {
            assertTrue(inside.orbit < outside.orbit)
            assertTrue(inside.at(0.0).velocity.length > outside.at(0.0).velocity.length)
            assertTrue("distinct angular speeds", 360.0 / inside.period - 360.0 / outside.period > .15)
            assertTrue("gentle spin", Math.toDegrees(SurfaceGeometry.spinRate(outside)) in 1.0..3.0)
        }
        assertEquals(9.473684, Math.toDegrees(SurfaceGeometry.spinRate(station)), 1e-6)
        for (i in 0..16) {
            val time = station.period * i / 16.0
            val orbit = station.at(time)
            val gravity = Gravity.totalAcceleration(orbit.center, Solar.sample(time))
            val acceleration = (station.at(time + dt).velocity - station.at(time - dt).velocity) * (.5 / dt)
            assertEquals(38.3605, orbit.velocity.length, 1e-4)
            assertEquals(6.34279, acceleration.length, 1e-5)
            assertEquals(6.32060, gravity.length, 1e-5)
            assertTrue((acceleration - gravity).length < gravity.length * .004)
            val deck = SurfaceGeometry.rotation(station, time)
            near(orbit.center.unit(), deck.rotate(Vec.FORWARD))
            near(orbit.velocity.unit(), deck.rotate(Vec.RIGHT) * -1.0)
        }
    }

    @Test fun finaleApproachHasAValidLevelPoseLookingAtTheSun() {
        val state = Flight.approachingBody(Solar.sun, 86.0)
        val pose = state.eyeWorldOrientation
        assertEquals(1.0, (pose.xyz dot pose.xyz) + pose.w * pose.w, 1e-12)
        near(state.eyeWorldPosition.unit() * -1.0, pose.rotate(Vec.FORWARD))
        assertTrue((pose.rotate(Vec.UP) dot Vec.UP) > .95)
        val sim = FlightSimulation(state.copy(
            journal = Journal(Signals.primary.map { it.id }.toSet()),
            systems = ShipSystems(mode = FlightSubMode.FINALE_VOYAGE),
        ))
        repeat((Signals.DURATION / dt).toInt()) {
            val s = sim.advance(dt, idle)
            assertEquals(FlightSubMode.FINALE_VOYAGE, s.systems.mode)
            assertTrue(s.journal.playing)
            assertTrue(s.ship.position.length in 260.0..370.0)
            if (s.time > 13.0) assertTrue(s.ship.position.length > 345.0)
            assertTrue((s.ship.orientation.rotate(Vec.FORWARD) dot s.ship.position.unit()) < -.99)
            assertEquals(-1.0, s.systems.impactTime, 0.0)
        }
    }

    @Test fun orbitalSnapshotsRetainExactVectorArithmeticAndShareOnlyTheStaticSun() {
        val initial = Solar.sample(0.0)
        for (seconds in listOf(-30.0, 0.0, dt, 31.0, 427.5, 5000.0, 1e9)) {
            val bodies = Solar.sample(seconds)
            assertNotSame(initial, bodies)
            assertSame(initial.first(), bodies.first())
            for (orbit in bodies) {
                val body = orbit.body
                val omega = if (body.period == 0.0) 0.0 else 2.0 * PI / body.period
                val side = Vec(cos(body.tilt), sin(body.tilt), 0.0)
                val angle = body.phase + seconds * omega
                val x = sin(angle) * body.orbit
                val z = cos(angle) * body.orbit
                assertEquals(side * x + Vec(0.0, 0.0, z), orbit.center)
                assertEquals((side * z - Vec(0.0, 0.0, x)) * omega, orbit.velocity)
            }
        }
        assertEquals(Solar.sample(0.0), initial)
    }

    @Test fun easterEggsStayHiddenAtLongRangeAndRevealUpClose() {
        assertEquals(6.2, Solar.station.radius, 0.0)
        assertEquals(232.0, Solar.station.orbit, 0.0)
        assertEquals(52.0, Solar.station.orbit - Solar.sun.radius, 0.0)
        assertFalse(Solar.station.lockable)
        assertFalse(Solar.shadow.lockable)
        val launch = Flight.onPier()
        val sightline = Solar.station.at(launch.time).center - launch.eyeWorldPosition
        val toSun = Solar.sun.at(launch.time).center - launch.eyeWorldPosition
        val along = toSun dot sightline.unit()
        assertTrue(along > 0.0 && along < sightline.length)
        assertTrue((toSun - sightline.unit() * along).length + Solar.station.radius < Solar.sun.radius)
        for (body in listOf(Solar.station, Solar.shadow)) {
            val distance = (body.at(launch.time).center - launch.eyeWorldPosition).length
            assertFalse(Flight.isEasterEggVisible(body, distance, headlightsOn = true))
        }
        assertTrue(Flight.isEasterEggVisible(Solar.rose, 800.0, headlightsOn = false))
        assertFalse(Flight.isEasterEggVisible(Solar.station, 320.0, headlightsOn = true))
        assertTrue(Flight.isEasterEggVisible(Solar.station, 285.0, headlightsOn = false))
        assertTrue(Flight.isEasterEggVisible(Solar.station, 200.0, headlightsOn = false))
        assertFalse(Flight.isEasterEggVisible(Solar.shadow, 180.0, headlightsOn = false))
        assertTrue(Flight.isEasterEggVisible(Solar.shadow, 180.0, headlightsOn = true))
        assertFalse(Flight.isEasterEggVisible(Solar.shadow, 280.0, headlightsOn = true))
        assertTrue(Flight.isEasterEggVisible(Solar.shadow, 140.0, headlightsOn = false))
        assertTrue(Flight.isEasterEggVisible(Solar.shadow, 235.0, headlightsOn = true))

        val station = Flight.approachingBody(Solar.station, 28.0)
        val toStation = Solar.station.at(station.time).center - station.eyeWorldPosition
        assertEquals(34.2, toStation.length, 1e-9)
        near(toStation.unit(), station.eyeWorldOrientation.rotate(Vec.FORWARD))
        assertTrue(Flight.isEasterEggVisible(Solar.station, toStation.length, station.systems.headlightsOn))
        val shadow = Flight.approachingBody(Solar.shadow, 36.0)
        val toShadow = Solar.shadow.at(shadow.time).center - shadow.eyeWorldPosition
        assertEquals(58.0, toShadow.length, 1e-9)
        near(toShadow.unit(), shadow.eyeWorldOrientation.rotate(Vec.FORWARD))
        assertTrue(shadow.systems.headlightsOn)
        assertTrue(Flight.isEasterEggVisible(Solar.shadow, toShadow.length, shadow.systems.headlightsOn))
        assertEquals(0.0, Flight.shadowRadioVisibility(180.0, headlightsOn = true), 0.0)
        assertTrue(Flight.shadowRadioVisibility(58.0, headlightsOn = true) > 0.5)
        for ((lights, range) in listOf(false to 95.0, true to 165.0)) {
            assertEquals(0.0, Flight.shadowRadioVisibility(range, lights), 0.0)
            assertEquals(0.5, Flight.shadowRadioVisibility((range + 25.0) / 2, lights), 1e-9)
            assertEquals(1.0, Flight.shadowRadioVisibility(25.0, lights), 0.0)
            assertEquals(1.0, Flight.shadowRadioVisibility(0.0, lights), 0.0)
        }
    }

    @Test fun smallestSphereWinsOverlapsAndGravityFallsWithDistanceSquared() {
        val bodies = Solar.sample(0.0)
        val twilight = Solar.twilight.at(0.0)
        val overlap = twilight.center - twilight.center.unit() * 100.0
        assertTrue(overlap.length < Solar.sun.soi)
        assertEquals(twilight, Gravity.primary(overlap, bodies))
        val home = Solar.home.at(0.0)
        val p = home.center + Vec.FORWARD * 90.0
        assertEquals(home, Gravity.primary(p, bodies))
        near(Vec.FORWARD * -9.8, Gravity.acceleration(p, home))
        near(Vec.FORWARD * -2.45, Gravity.acceleration(home.center + Vec.FORWARD * 180.0, home))
        assertEquals(Solar.sun, Gravity.primary(Vec.UP * 500.0, bodies)?.body)
        assertEquals(Solar.shadow, Gravity.primary(Solar.shadow.at(0.0).center, bodies)?.body)
        assertNull(Gravity.primary(Vec.UP * 2500.0, bodies))
        near(Vec.ZERO, Gravity.acceleration(home.center, home))
        near(Vec.ZERO, Gravity.acceleration(home.center + Vec.UP * 400.0, home))
    }

    @Test fun monumentalScaleRadiiAndNonOverlappingOrbits() {
        assertEquals(180.0, Solar.sun.radius, 0.0)
        assertEquals(2400.0, Solar.sun.soi, 0.0)
        assertEquals(10.5, Solar.sun.gravity, 0.0)
        assertEquals(28.0, Solar.twilight.radius, 0.0)
        assertEquals(40.0, Solar.rose.radius, 0.0)
        assertEquals(90.0, Solar.home.radius, 0.0)
        assertEquals(66.0, Solar.well.radius, 0.0)
        assertEquals(48.0, Solar.ring.radius, 0.0)
        assertEquals(78.0, Solar.ridge.radius, 0.0)
        assertEquals(6.2, Solar.station.radius, 0.0)
        assertEquals(22.0, Solar.shadow.radius, 0.0)
        assertEquals(Solar.ridge.orbit + 165.0, Solar.shadow.orbit, 0.0)

        val ordered = Solar.bodies.sortedBy { it.orbit }
        for ((inner, outer) in ordered.zipWithNext()) {
            val clearance = outer.orbit - inner.orbit - (inner.radius + outer.radius)
            assertTrue("Insufficient clearance between ${inner.id} and ${outer.id}: $clearance m", clearance > 30.0)
            assertTrue("${outer.id} must lie inside system-wide solar SOI", outer.orbit + outer.radius < Solar.sun.soi)
        }
    }

    @Test fun continuousMultiBodyGravitySuperposesSmoothlyAndBendsInterplanetaryCoast() {
        val bodies = Solar.sample(0.0)
        val homeOrbit = Solar.home.at(0.0)

        // Open interplanetary space: only Sun's continuous well acts, bending trajectories inward.
        val openSpace = Vec.UP * 800.0
        assertEquals(Solar.sun, Gravity.primary(openSpace, bodies)?.body)
        val expectedSolar = 10.5 * (180.0 / 800.0).pow(2)
        near(Vec.UP * -expectedSolar, Gravity.totalAcceleration(openSpace, bodies))

        // Unpowered coast bends measurably toward the Sun over 4 s.
        val initialVel = Vec.RIGHT * 40.0
        val start = Flight.approachingRose().copy(
            ship = Ship(openSpace, initialVel),
            systems = ShipSystems(),
        )
        val sim = FlightSimulation(start)
        repeat(4 * 120) { sim.advance(dt, idle) }
        assertTrue("Continuous solar gravity must pull velocity inward", sim.state.ship.velocity.y < -1.8)
        val straightLine = openSpace + initialVel * 4.0
        assertTrue("Trajectory must curve measurably from straight-line coast",
            (sim.state.ship.position - straightLine).length > 3.5)

        // Inside Rose's SOI: totalAcceleration is the exact superposition of all active wells (Rose + Sun + Home).
        val nearRose = Solar.rose.at(0.0).center + Vec.UP * 80.0
        val roseOnly = Gravity.acceleration(nearRose, Solar.rose.at(0.0))
        val superposed = Gravity.totalAcceleration(nearRose, bodies)
        val sum = bodies.fold(Vec.ZERO) { acc, orbit -> acc + Gravity.acceleration(nearRose, orbit) }
        near(sum, superposed)
        assertTrue("Continuous solar/neighbor gravity must superpose with planet gravity",
            (superposed - roseOnly).length > 0.7)

        // Outer 15% of SOI (340..400 m on Sahara) fades smoothly with zero force cliff.
        val innerEdge = homeOrbit.center + Vec.UP * (0.85 * Solar.home.soi)
        val midFade = homeOrbit.center + Vec.UP * (0.925 * Solar.home.soi)
        val outerEdge = homeOrbit.center + Vec.UP * Solar.home.soi
        val innerMag = 9.8 * (Solar.home.radius / (0.85 * Solar.home.soi)).pow(2)
        val midMag = 0.5 * 9.8 * (Solar.home.radius / (0.925 * Solar.home.soi)).pow(2)
        assertEquals(innerMag, Gravity.acceleration(innerEdge, homeOrbit).length, 1e-9)
        assertEquals(midMag, Gravity.acceleration(midFade, homeOrbit).length, 1e-9)
        assertEquals(0.0, Gravity.acceleration(outerEdge, homeOrbit).length, 1e-12)
        val justInside = Gravity.acceleration(homeOrbit.center + Vec.UP * (Solar.home.soi - 0.5), homeOrbit).length
        assertTrue("Boundary fade must be smooth with no abrupt cliff: $justInside", justInside in 0.0..1e-3)
    }

    @Test fun solarGravityNeverOverpowersGentleManualFlightAndCoronaRepelsPhotosphereContact() {
        val sun = Solar.sun.at(0.0)
        val surface = Solar.sun.radius + Flight.EYE_CLEARANCE
        val stationPull = Gravity.acceleration(Solar.station.at(0.0).center, sun).length
        val surfacePull = Gravity.acceleration(Vec.UP * surface, sun).length
        assertTrue(stationPull < HandGestureFlight.HAND_STRAFE_SCALE * Flight.ACCELERATION)
        assertTrue(surfacePull < HandGestureFlight.HAND_LIFT_SCALE * Flight.ACCELERATION)

        // Both a gentle skim and a hard dive cross the contact plane on the first tick.
        for (speed in listOf(4.0, 28.0)) {
            val ship = Ship(Vec.UP * (surface + 0.02), Vec.UP * -speed)
            val sim = FlightSimulation(Flight.approachingRose().copy(ship = ship))
            val hit = sim.advance(dt, idle)
            assertEquals(GamePhase.COCKPIT_FLIGHT, hit.phase)
            assertEquals(FlightSubMode.MANUAL, hit.systems.mode)
            assertEquals(hit.time, hit.systems.impactTime, 0.0)
            assertTrue(hit.systems.notice.orEmpty().contains("日冕"))
            assertTrue((hit.ship.velocity dot hit.ship.position.unit()) >= 15.5)
            repeat(120) { sim.advance(dt, idle) }
            assertTrue(sim.state.ship.position.length > surface + 10.0)
            assertEquals(hit.time, sim.state.systems.impactTime, 0.0)
        }
    }

    @Test fun padTracksOrbitAndSunVisiblyDriftsAcrossSky() {
        val simulation = FlightSimulation.seated()
        repeat(180) { simulation.advance(1.0 / 60, idle) }
        val pad = simulation.state
        assertEquals(GamePhase.LANDED_IDLE, pad.phase)
        val expected = (Flight.onPad(3.001).ship.position - Flight.onPad(2.999).ship.position) * 500.0
        near(expected, pad.ship.velocity)
        // Non-tidally-locked home rotation means the Sun direction in the pad frame visibly drifts over time.
        val sunDirAt3 = pad.ship.orientation.inverse().rotate((Vec.ZERO - pad.ship.position).unit())
        val later = Flight.onPad(48.0)
        val sunDirAt48 = later.ship.orientation.inverse().rotate((Vec.ZERO - later.ship.position).unit())
        assertTrue("Sun must drift across the sky rather than stay fixed ahead", (sunDirAt3 dot sunDirAt48) < 0.92)
        val next = simulation.advance(FlightSimulation.STEP, lift)
        assertEquals(GamePhase.COCKPIT_FLIGHT, next.phase)
        val gravityStep = Gravity.totalAcceleration(pad.ship.position, pad.bodies) * FlightSimulation.STEP
        val thrustDelta = next.ship.velocity - pad.ship.velocity - gravityStep
        assertEquals(0.0, pad.ship.orientation.inverse().rotate(thrustDelta).x, 1e-9)
        assertTrue((next.ship.velocity - pad.ship.velocity dot next.ship.orientation.rotate(Vec.UP)) > 0.0)
    }

    @Test fun roseShowcaseLooksAtTheDaySideThroughoutTheOrbit() {
        for (quarter in 0..3) {
            val view = Flight.approachingRose(quarter * Solar.rose.period / 4.0)
            val rose = Solar.rose.at(view.time)
            val toEye = (view.eyeWorldPosition - rose.center).unit()
            val toSun = (Solar.sun.at(view.time).center - rose.center).unit()
            assertTrue("Rose should be predominantly sunlit at t=${view.time}", (toEye dot toSun) > 0.6)
            near(toEye * -1.0, view.eyeWorldOrientation.rotate(Vec.FORWARD))
            near(rose.velocity, view.ship.velocity)
        }
    }

    @Test fun forwardTargetLockDetectsRosePlanetAndRadialSpeed() {
        val approach = Flight.approachingRose(0.0)
        val lock = Flight.forwardTargetLock(approach)
        assertNotNull(lock)
        assertEquals(Solar.rose, lock!!.orbit.body)
        assertEquals(115.0, lock.surfaceDistance, 1.0)
        assertEquals(0.0, lock.radialSpeed, 1e-6)
        val closing = approach.copy(
            ship = approach.ship.copy(velocity = approach.ship.velocity + approach.ship.orientation.rotate(Vec.FORWARD) * 14.2)
        )
        val closingLock = Flight.forwardTargetLock(closing)!!
        assertEquals(14.2, closingLock.radialSpeed, 0.2)
    }

    @Test fun lockUsesNearestBodyInsideTwentyEightDegreesAndDoesNotFollowTheBow() {
        val start = Flight.approachingRose()
        fun looking(degrees: Double) = start.copy(
            ship = start.ship.copy(orientation = start.ship.orientation * Attitude.axisAngle(Vec.UP, Math.toRadians(degrees))),
            bodies = start.bodies.filter { it.body == Solar.rose },
        )
        assertNull(Flight.forwardTargetLock(looking(28.1)))
        assertEquals(Solar.rose, Flight.forwardTargetLock(looking(27.9))?.orbit?.body)
        val aligned = looking(0.0)
        val second = Solar.ridge.at(0.0).copy(center = aligned.ship.position + aligned.ship.orientation.rotate(Vec(35.0, 0.0, -260.0)))
        assertEquals(Solar.rose, Pilot.candidate(aligned.copy(bodies = listOf(second) + aligned.bodies))!!.orbit.body)
        val sim = FlightSimulation(start)
        val lock = FlightInputState(toggleLock = true)
        sim.advance(0.002, lock)
        sim.advance(0.018, idle)
        assertEquals(Solar.rose.id, sim.state.systems.lockedBodyId)
        repeat(120) { sim.advance(1.0 / 60, FlightInputState(yaw = 1.0)) }
        assertEquals(Solar.rose, Pilot.locked(sim.state)!!.orbit.body)
        assertNull(sim.advance(1.0 / 60, lock).systems.lockedBodyId)
    }

    @Test fun directLockBehindTheShipTurnsAtComfortRateAndCompletesCruise() {
        val start = Flight.approachingBody(Solar.rose, 410.0)
        val reversed = start.ship.orientation * Attitude.axisAngle(Vec.UP, PI)
        val sim = FlightSimulation(start.copy(ship = start.ship.copy(orientation = reversed)))
        val target = requireNotNull(Pilot.locked(sim.state, Solar.rose.id))
        assertEquals(-1.0, reversed.rotate(Vec.FORWARD) dot target.direction, 1e-9)
        assertNotEquals(Solar.rose, Pilot.candidate(sim.state)?.orbit?.body)
        val lock = sim.advance(dt, FlightInputState(lockBodyId = Solar.rose.id, toggleLock = true))
        assertEquals(Solar.rose.id, lock.systems.lockedBodyId)
        assertEquals(FlightSubMode.MANUAL, lock.systems.mode)
        assertEquals("已锁定 B-612 · 点「自动巡航」", lock.systems.notice)

        val stages = mutableListOf<FlightSubMode>()
        for (step in 1..3600) {
            val before = sim.state.ship.orientation.rotate(Vec.FORWARD)
            val beforeMode = if (step == 1) FlightSubMode.AUTOPILOT_ALIGN else sim.state.systems.mode
            val state = sim.advance(dt, if (step == 1) FlightInputState(toggleAutopilot = true) else idle)
            val after = state.ship.orientation.rotate(Vec.FORWARD)
            val turn = acos((before dot after).coerceIn(-1.0, 1.0))
            if (step == 1) assertEquals(1.05 * dt, turn, 1e-9)
            assertTrue(turn <= (if (beforeMode == FlightSubMode.AUTOPILOT_ALIGN) 1.05 else 0.62) * dt + 1e-9)
            assertEquals(Solar.rose.id, state.systems.lockedBodyId)
            val mode = state.systems.mode
            if (stages.lastOrNull() != mode) stages += mode
            if (mode == FlightSubMode.AUTOPILOT_COMPLETE && state.systems.velocityMatched) break
        }
        assertEquals(listOf(FlightSubMode.AUTOPILOT_ALIGN, FlightSubMode.AUTOPILOT_ACCEL,
            FlightSubMode.AUTOPILOT_BRAKE, FlightSubMode.AUTOPILOT_COMPLETE), stages)
        val arrival = requireNotNull(Pilot.locked(sim.state))
        assertTrue(arrival.surfaceDistance in 29.0..35.0)
        near(Vec.ZERO, arrival.relativeVelocity)
    }

    @Test fun directSelectionCanReplaceAnAutomaticTargetOrStartCruiseWithSolarProtection() {
        val start = Flight.approachingRose()
        val engage = FlightInputState(lockBodyId = Solar.rose.id, toggleAutopilot = true)
        val cruise = Flight.step(start, engage, dt)
        assertEquals(FlightSubMode.AUTOPILOT_ALIGN, cruise.systems.mode)
        assertEquals(Solar.rose.id, cruise.systems.lockedBodyId)
        val switch = FlightInputState(lockBodyId = Solar.ring.id, toggleLock = true)
        for (mode in listOf(FlightSubMode.AUTOPILOT_BRAKE, FlightSubMode.AUTOPILOT_COMPLETE)) {
            val current = cruise.systems.copy(mode = mode, braking = mode == FlightSubMode.AUTOPILOT_BRAKE,
                velocityMatched = mode == FlightSubMode.AUTOPILOT_COMPLETE)
            val selected = Pilot.select(cruise, switch, current)
            assertEquals(Solar.ring.id, selected.lockedBodyId)
            assertEquals(FlightSubMode.MANUAL, selected.mode)
            assertFalse(selected.braking || selected.velocityMatched)
            assertEquals("已锁定 RING-04 · 点「自动巡航」", selected.notice)
        }

        val opposite = start.copy(ship = Ship(Solar.rose.at(start.time).center * -1.0, Vec.ZERO))
        val blocked = Flight.step(opposite, engage, dt).systems
        assertEquals(Solar.rose.id, blocked.lockedBodyId)
        assertEquals(FlightSubMode.MANUAL, blocked.mode)
        assertTrue(blocked.notice.orEmpty().contains("太阳"))
    }

    @Test fun invalidDirectSelectionsPreserveAValidLockAndItsCruise() {
        val start = Flight.approachingRose()
        val sim = FlightSimulation(start)
        val locked = sim.advance(dt, FlightInputState(lockBodyId = Solar.rose.id)).systems
        for (id in listOf(Solar.sun.id, Solar.station.id, Solar.shadow.id, "unknown")) {
            val request = FlightInputState(lockBodyId = id)
            assertNull(Pilot.select(start, request, start.systems).lockedBodyId)
            assertEquals(locked, sim.advance(dt, request).systems)
        }
        sim.advance(dt, FlightInputState(toggleAutopilot = true))
        val retained = sim.advance(dt, FlightInputState(lockBodyId = Solar.shadow.id)).systems
        assertEquals(Solar.rose.id, retained.lockedBodyId)
        assertEquals(FlightSubMode.AUTOPILOT_ALIGN, retained.mode)
        assertNull(retained.notice)
    }

    @Test fun visibleSecretsKeepFourDegreePrecisionAndDirectLocksAreManualOnly() {
        for (body in listOf(Solar.station, Solar.shadow)) {
            val start = Flight.approachingBody(body, 28.0)
            val isolated = start.copy(bodies = start.bodies.filter { it.body == body })
            fun aimed(degrees: Double) = Attitude.axisAngle(Vec.UP, Math.toRadians(degrees)).rotate(Vec.FORWARD)
            assertEquals(body, Pilot.candidate(isolated, aimed(3.9), manual = true)?.orbit?.body)
            assertNull(Pilot.candidate(isolated, aimed(4.1), manual = true))
            val sim = FlightSimulation(start)
            val direct = sim.advance(dt, FlightInputState(lockBodyId = body.id)).systems
            assertEquals(body.id, direct.lockedBodyId)
            assertEquals("已锁定 ${body.displayName} · 请手动靠泊", direct.notice)
            val denied = sim.advance(dt, FlightInputState(toggleAutopilot = true)).systems
            assertEquals(FlightSubMode.MANUAL, denied.mode)
            assertEquals(body.id, denied.lockedBodyId)
        }
    }

    @Test fun parkedSelectionExcludesHomeAllowsUnlockAndCarriesOverToLiftoff() {
        val sim = FlightSimulation.seated()
        val home = FlightInputState(lockBodyId = Solar.home.id)
        val select = FlightInputState(lockBodyId = Solar.rose.id, toggleAutopilot = true)
        val cruise = FlightInputState(toggleAutopilot = true)
        assertNull(sim.advance(dt, home).systems.lockedBodyId)
        val parked = sim.advance(dt, select)
        assertEquals(GamePhase.LANDED_IDLE, parked.phase)
        assertEquals(FlightSubMode.MANUAL, parked.systems.mode)
        assertEquals(Solar.rose.id, parked.systems.lockedBodyId)
        assertEquals("已锁定 B-612 · 点「自动巡航」", parked.systems.notice)
        assertEquals(parked.systems, sim.advance(dt, home).systems)
        assertEquals(parked.systems, sim.advance(dt, cruise).systems)
        val cleared = sim.advance(dt, FlightInputState(toggleLock = true, toggleAutopilot = true))
        assertNull(cleared.systems.lockedBodyId)
        assertEquals("已取消锁定", cleared.systems.notice)
        sim.advance(dt, select)
        repeat(241) { sim.advance(dt, idle) }
        assertNull(sim.state.systems.notice)
        assertEquals(GamePhase.LANDED_IDLE, sim.advance(dt, FlightInputState(lift = .30)).phase)
        assertEquals(GamePhase.COCKPIT_FLIGHT, Flight.step(sim.state, FlightInputState(lift = .31), dt).phase)
        val launch = sim.advance(dt, FlightInputState(lift = .62))
        assertEquals(GamePhase.COCKPIT_FLIGHT, launch.phase)
        assertEquals(Solar.rose.id, launch.systems.lockedBodyId)
        assertEquals(FlightSubMode.AUTOPILOT_ALIGN, sim.advance(dt, cruise).systems.mode)

        val exit = Flight.step(Flight.onPad(), select.copy(disembark = true, lift = .62), dt)
        assertEquals(GamePhase.DISEMBARKING, exit.phase)
        assertNull(exit.systems.lockedBodyId)
    }

    @Test fun matchingUsesLockedOrbitOutsideItsSoiAndReleasesIntoCoast() {
        val base = Flight.approachingBody(Solar.rose, standoffMeters = 240.0)
        val drift = base.ship.orientation.rotate(Vec(10.0, 2.0, -14.0))
        val sim = FlightSimulation(base.copy(ship = base.ship.copy(velocity = base.ship.velocity + drift)))
        sim.advance(FlightSimulation.STEP, FlightInputState(toggleLock = true))
        val lock = Pilot.locked(sim.state)!!
        assertEquals(10.0, lock.drift.x, 0.1)
        assertEquals(2.0, lock.drift.y, 0.1)
        assertEquals(14.0, lock.radialSpeed, 0.1)
        assertEquals(Solar.sun, Gravity.primary(sim.state.ship.position, sim.state.bodies)?.body)
        repeat(120) { sim.advance(1.0 / 60, FlightInputState(brake = true)) }
        assertTrue(sim.state.systems.velocityMatched)
        near(Solar.rose.at(sim.state.time).velocity, sim.state.ship.velocity)
        assertEquals(Vec.ZERO, Pilot.locked(sim.state)!!.drift)
        val matched = sim.state.ship.velocity
        val g = Gravity.totalAcceleration(sim.state.ship.position, sim.state.bodies)
        assertTrue(g.length > 0.4)
        val coasted = sim.advance(0.05, idle)
        near(matched + g * 0.05, coasted.ship.velocity, 1e-2)
        assertEquals(FlightSubMode.MANUAL, coasted.systems.mode)
    }

    @Test fun autopilotAlignsCancelsDriftAndBrakesAtComputedDistanceUnderThrust() {
        val sim = FlightSimulation(Flight.autopilotDemo())
        val dt = FlightSimulation.STEP
        assertEquals(40.0 + 32.0, Pilot.brakeDistance(40.0, 0.0), 1e-9)
        assertEquals(40.0 + 32.0, Pilot.brakeDistance(40.0, -25.0), 1e-9)
        assertEquals(40.0 + 32.0 + 110.0 * 0.72 + 110.0 * 110.0 / (2.0 * 6.0), Pilot.brakeDistance(40.0, 110.0), 1e-9)
        val stages = mutableListOf(sim.state.systems.mode)
        var maxClosing = 0.0
        var maxJerk = 0.0
        var prevWorldThrust = Vec.ZERO
        for (frame in 1..3600) {
            val old = sim.state
            val next = sim.advance(dt, idle)
            val g = Gravity.totalAcceleration(old.ship.position, old.bodies)
            val dv = next.ship.velocity - old.ship.velocity - g * dt
            assertTrue("unbounded burn at ${old.time}", dv.length <= Flight.ACCELERATION * dt + 1e-7)
            val worldThrust = next.ship.orientation.rotate(next.systems.thrust) * Flight.ACCELERATION
            if (frame > 1 && next.systems.mode.automatic) {
                val jerk = (worldThrust - prevWorldThrust).length / dt
                maxJerk = maxOf(maxJerk, jerk)
                assertTrue("thrust jerk $jerk exceeded ${Pilot.MAX_JERK} at t=${old.time}", jerk <= Pilot.MAX_JERK + 1e-4)
            }
            prevWorldThrust = worldThrust
            near(old.ship.position + next.ship.velocity * dt, next.ship.position)
            val lock = Pilot.locked(old)!!
            maxClosing = maxOf(maxClosing, lock.radialSpeed)
            if (next.systems.mode == old.systems.mode) continue
            stages += next.systems.mode
            when (next.systems.mode) {
                FlightSubMode.AUTOPILOT_ACCEL -> {
                    assertTrue(lock.tangent.length < 1.0)
                    assertTrue((old.ship.orientation.rotate(Vec.FORWARD) dot lock.direction) > cos(Math.toRadians(3.0)))
                }
                FlightSubMode.AUTOPILOT_BRAKE -> {
                    val crossing = Pilot.brakeDistance(Solar.rose.radius, lock.radialSpeed) - lock.distance
                    assertTrue("threshold offset $crossing", crossing in 0.0..4.0)
                }
                FlightSubMode.AUTOPILOT_COMPLETE -> {
                    assertTrue(lock.surfaceDistance in 29.0..35.0)
                    assertTrue(lock.relativeVelocity.length < 0.8)
                }
                FlightSubMode.MANUAL -> {
                    assertTrue(old.time - old.systems.modeSince >= 2.0)
                    near(lock.orbit.velocity, old.ship.velocity)
                    break
                }
                else -> fail("unexpected transition")
            }
        }
        assertEquals(listOf(FlightSubMode.AUTOPILOT_ALIGN, FlightSubMode.AUTOPILOT_ACCEL,
            FlightSubMode.AUTOPILOT_BRAKE, FlightSubMode.AUTOPILOT_COMPLETE, FlightSubMode.MANUAL), stages)
        assertTrue("sightseeing cruise cap exceeded: $maxClosing", maxClosing <= Pilot.CRUISE_MAX_SPEED + 0.25)
        assertTrue("expected non-zero smooth thrust slew: $maxJerk", maxJerk > 1.0)
    }

    @Test fun autopilotDynamicallyCancelsHighLateralAndReverseMomentumWithoutManualBrake() {
        val start = Flight.approachingBody(Solar.rose, 410.0)
        val drift = start.ship.orientation.rotate(Vec(42.0, 0.0, 35.5))
        val sim = FlightSimulation(start.copy(
            ship = start.ship.copy(velocity = start.ship.velocity + drift),
            systems = ShipSystems(lockedBodyId = Solar.rose.id),
        ))
        val initial = requireNotNull(Pilot.locked(sim.state))
        assertEquals(55.0, initial.relativeVelocity.length, 0.01)
        assertEquals(-35.5, initial.radialSpeed, 1e-8)
        assertEquals(42.0, initial.tangent.length, 1e-8)
        val stages = mutableListOf<FlightSubMode>()
        var previous = Vec.ZERO
        for (step in 1..3600) {
            val before = sim.state
            val next = sim.advance(dt, if (step == 1) FlightInputState(toggleAutopilot = true) else idle)
            val mode = next.systems.mode
            assertTrue(mode.automatic)
            val thrust = next.ship.orientation.rotate(next.systems.thrust) * Flight.ACCELERATION
            val jerk = (thrust - previous).length / dt
            assertTrue("jerk $jerk at ${before.time}", jerk <= Pilot.MAX_JERK + 1e-4)
            previous = thrust
            if (stages.lastOrNull() != mode) {
                stages += mode
                if (mode == FlightSubMode.AUTOPILOT_ACCEL) {
                    val lock = requireNotNull(Pilot.locked(before))
                    assertTrue(lock.tangent.length < 1.0 && lock.radialSpeed >= -1.5)
                    assertTrue("drift correction took ${before.time} s", before.time < 5.0)
                }
            }
            if (next.systems.velocityMatched) break
        }
        assertEquals(listOf(FlightSubMode.AUTOPILOT_ALIGN, FlightSubMode.AUTOPILOT_ACCEL,
            FlightSubMode.AUTOPILOT_BRAKE, FlightSubMode.AUTOPILOT_COMPLETE), stages)
        assertTrue(sim.state.systems.velocityMatched)
        val arrival = requireNotNull(Pilot.locked(sim.state))
        assertTrue(arrival.surfaceDistance in 29.0..35.0)
        near(Vec.ZERO, arrival.relativeVelocity)
    }

    @Test fun alignmentBleedsOffManualOverspeedBeforeStartingTheCruiseRamp() {
        val start = Flight.approachingBody(Solar.rose, 1500.0)
        val forward = start.ship.orientation.rotate(Vec.FORWARD)
        val sim = FlightSimulation(start.copy(
            ship = start.ship.copy(velocity = start.ship.velocity + forward * 110.0),
            systems = ShipSystems(lockedBodyId = Solar.rose.id),
        ))
        for (step in 1..480) {
            val before = requireNotNull(Pilot.locked(sim.state))
            val next = sim.advance(dt, if (step == 1) FlightInputState(toggleAutopilot = true) else idle)
            if (next.systems.mode == FlightSubMode.AUTOPILOT_ACCEL) {
                assertTrue(before.radialSpeed <= Pilot.CRUISE_MAX_SPEED + 1.0)
                return
            }
            assertEquals(FlightSubMode.AUTOPILOT_ALIGN, next.systems.mode)
        }
        fail("Manual overspeed was not corrected in time")
    }

    @Test fun cruiseCanRetargetDuringBoardingAndYieldToManualInputInFlight() {
        val sim = FlightSimulation(Flight.boardingMidway())
        sim.advance(dt, FlightInputState(cruiseBodyId = Solar.ring.id))
        val pending = sim.advance(dt, FlightInputState(cruiseBodyId = Solar.rose.id)).systems
        assertEquals(Solar.rose.id, pending.pendingCruiseBodyId)
        repeat(120) { sim.advance(dt, idle) }
        val departing = sim.state
        assertEquals(FlightSubMode.AUTO_DEPART, departing.systems.mode)
        assertEquals(Solar.rose.id, departing.systems.lockedBodyId)
        assertTrue(departing.systems.autoLand)
        assertNull(departing.systems.pendingCruiseBodyId)

        for (control in listOf(
            lift, FlightInputState(toggleAutopilot = true), FlightInputState(brake = true),
            FlightInputState(lockBodyId = Solar.ridge.id), FlightInputState(toggleLanding = true),
        )) {
            val nav = Flight.step(departing, control, dt).systems
            assertFalse(nav.autoLand || nav.mode.automatic)
            assertNull(nav.pendingCruiseBodyId)
        }
        val nearby = Flight.step(departing, FlightInputState(cruiseBodyId = Solar.well.id), dt)
        assertEquals(FlightSubMode.AUTO_DEPART, nearby.systems.mode)
        assertEquals(Solar.well.id, nearby.systems.lockedBodyId)
        val high = Flight.step(Flight.approachingRose(), FlightInputState(
            cruiseBodyId = Solar.rose.id, lockBodyId = Solar.ring.id, toggleLock = true, toggleAutopilot = true,
        ), dt)
        assertEquals(FlightSubMode.AUTOPILOT_ALIGN, high.systems.mode)
        assertEquals(Solar.rose.id, high.systems.lockedBodyId)
        assertTrue(high.systems.autoLand)
    }

    @Test fun autoLandLevelsCabinFloorToLocalPlanetVerticalBeforeAndDuringOrbitalGlide() {
        val body = Solar.rose
        val orbit = body.at(0.0)
        val site = LandingController.landingSiteDirection(body)
        val siteUp = SurfaceGeometry.rotation(body, 0.0).rotate(site)
        val normal = Attitude.axisAngle(siteUp cross Vec.RIGHT, Math.toRadians(140.0)).rotate(siteUp)
        // Pitching out of this radial dive leaves the bow facing exactly away from the glide.
        val shipUp = (normal * (siteUp dot normal) - siteUp).unit()
        val pose = Flight.orientationFromBasis((shipUp cross normal).unit(), shipUp, normal)
        val ship = Ship(orbit.center + normal * (body.radius + Pilot.STANDOFF), orbit.velocity, pose)
        val sim = FlightSimulation(GameState(
            time = 0.0, bodies = Solar.sample(0.0), phase = GamePhase.COCKPIT_FLIGHT,
            ship = ship, terrain = atlas, landedBodyId = null,
            systems = ShipSystems(mode = FlightSubMode.AUTO_LANDING, lockedBodyId = body.id, autoLand = true),
        ))
        var lastUpright = shipUp dot normal
        var leveled = false
        var gliding = false
        var descending = false
        var lastThrust = Vec.ZERO
        for (step in 1..(60.0 / dt).toInt()) {
            val before = sim.state.ship
            val s = sim.advance(dt, idle)
            if (s.phase == GamePhase.LANDED_IDLE) break
            assertEquals(FlightSubMode.AUTO_LANDING, s.systems.mode)
            near(before.position + s.ship.velocity * dt, s.ship.position)
            val thrust = s.ship.orientation.rotate(s.systems.thrust) * Flight.ACCELERATION
            val jerk = (thrust - lastThrust).length / dt
            assertTrue("jerk=$jerk at ${s.time}", jerk <= Pilot.MAX_JERK + 1e-4)
            lastThrust = thrust

            val ground = SurfaceGeometry.contact(body.at(s.time), s.ship.position, s.time, atlas)
            val up = ground.normal
            val upright = s.ship.orientation.rotate(Vec.UP) dot up
            val relative = s.ship.velocity - ground.groundVelocity
            val tanSpeed = (relative - up * (relative dot up)).length
            val arcDist = acos((up dot ground.frame.rotate(site)).coerceIn(-1.0, 1.0)) * (body.radius + 18.0)
            if (!leveled) assertTrue("tilt increased at ${s.time}", upright >= lastUpright - 1e-9)
            lastUpright = upright
            if (arcDist > 2.0) {
                val turn = s.ship.orientation * before.orientation.inverse()
                assertTrue(2.0 * atan2(turn.xyz.length, abs(turn.w)) <= 1.45 * dt + 1e-9)
            }
            if (tanSpeed > 2.5) {
                assertTrue("glide before levelling at ${s.time}", leveled && upright >= 0.86)
                if (arcDist > 2.0) {
                    assertTrue("upright=$upright at ${s.time}", upright >= 0.96)
                    gliding = true
                }
            }
            if (upright >= 0.99) leveled = true
            if (ground.height < 3.0) {
                assertTrue("sliding at touchdown, v=$tanSpeed", tanSpeed < 0.2 && (relative dot up) < 0.0)
                descending = true
            }
        }
        val landed = sim.state
        assertTrue(gliding && descending)
        assertEquals(GamePhase.LANDED_IDLE, landed.phase)
        assertEquals(body.id, landed.landedBodyId)
        assertTrue(landed.systems.impactSpeed in 0.0..2.0)
        val endOrbit = body.at(landed.time)
        val up = (landed.ship.position - endOrbit.center).unit()
        val rose = Signals.byId.getValue(body.id).worldPoint(endOrbit, landed.time) - landed.ship.position
        val tangent = (rose - up * (rose dot up)).unit()
        assertTrue((landed.ship.orientation.rotate(Vec.FORWARD) dot tangent) > 0.999)
    }

    @Test fun finaleVoyageRecallsThePilotAndYieldsToManualControls() {
        val journal = Journal(discovered = Signals.primary.map { it.id }.toSet())
        val request = FlightInputState(finale = true, finaleVoyage = true)
        assertEquals(GamePhase.LANDED_IDLE, Flight.step(Flight.onPad(), request, dt).phase)
        val parked = Flight.onPad().copy(journal = journal)
        assertEquals(GamePhase.LANDED_IDLE, Flight.step(parked, FlightInputState(finale = true), dt).phase)
        val sim = FlightSimulation(Flight.onPier().copy(journal = journal, terrain = atlas))
        sim.advance(dt, request)
        repeat(20) { sim.advance(dt, idle) }
        assertEquals(GamePhase.BOARDING_BEAM, sim.state.phase)
        assertTrue(sim.state.systems.pendingFinaleVoyage)
        val cruise = FlightInputState(cruiseBodyId = Solar.rose.id)
        val retargeted = Flight.step(sim.state, cruise, dt)
        assertFalse(retargeted.systems.pendingFinaleVoyage)
        assertEquals(Solar.rose.id, retargeted.systems.pendingCruiseBodyId)
        val recalled = Flight.step(retargeted, request, dt)
        assertTrue(recalled.systems.pendingFinaleVoyage)
        assertNull(recalled.systems.pendingCruiseBodyId)
        repeat(240) { sim.advance(dt, idle) }
        val flying = sim.state
        assertEquals(GamePhase.COCKPIT_FLIGHT, flying.phase)
        assertEquals(FlightSubMode.FINALE_VOYAGE, flying.systems.mode)
        assertFalse(flying.systems.pendingFinaleVoyage)
        assertNull(flying.landedBodyId)
        for (control in listOf(
            lift, FlightInputState(toggleAutopilot = true), FlightInputState(lockBodyId = Solar.rose.id),
        )) {
            assertEquals(FlightSubMode.MANUAL, Flight.step(flying, control, dt).systems.mode)
        }
        val braking = Flight.step(flying, FlightInputState(brake = true), dt)
        assertEquals(FlightSubMode.MATCHING_VELOCITY, braking.systems.mode)
        assertTrue(Flight.step(flying, cruise, dt).systems.autoLand)

        val exit = Flight.step(parked, FlightInputState(disembark = true), dt)
        val recall = FlightSimulation(Flight.step(exit, request, dt))
        repeat(420) { recall.advance(dt, idle) }
        assertEquals(FlightSubMode.FINALE_VOYAGE, recall.state.systems.mode)
    }

    @Test fun finaleVoyageIgnoresAnOldLockAcrossTheSun() {
        val start = Flight.approachingRose().copy(
            ship = Ship(Solar.rose.at(0.0).center * -1.0, Vec.ZERO),
            journal = Journal(discovered = Signals.primary.map { it.id }.toSet()),
            systems = ShipSystems(lockedBodyId = Solar.rose.id),
        )
        val sim = FlightSimulation(start)
        sim.advance(dt, FlightInputState(finaleVoyage = true))
        repeat(120) {
            val s = sim.advance(dt, idle)
            assertEquals(FlightSubMode.FINALE_VOYAGE, s.systems.mode)
            assertEquals(Solar.rose.id, s.systems.lockedBodyId)
        }
    }

    @Test fun finaleVoyageBrakesASolarDiveWithTheSunDirectlyBelow() {
        val sim = FlightSimulation(Flight.approachingRose().copy(
            ship = Ship(Vec.UP * 500.0, Vec.UP * -76.0), terrain = atlas,
            journal = Journal(discovered = Signals.primary.map { it.id }.toSet()),
        ))
        var lastThrust = Vec.ZERO
        repeat((Signals.DURATION / dt).toInt()) { step ->
            val s = sim.advance(dt, if (step == 0) FlightInputState(finaleVoyage = true) else idle)
            assertEquals(FlightSubMode.FINALE_VOYAGE, s.systems.mode)
            assertTrue(s.ship.position.length >= Solar.sun.radius + 16.0)
            val q = s.ship.orientation
            assertEquals(1.0, (q.xyz dot q.xyz) + q.w * q.w, 1e-12)
            val thrust = q.rotate(s.systems.thrust) * Flight.ACCELERATION
            assertTrue((thrust - lastThrust).length / dt <= Pilot.MAX_JERK + 1e-4)
            lastThrust = thrust
        }
    }

    @Test fun cruiseBrakesARadialSolarDiveWithoutDroppingTheDestination() {
        val start = Flight.approachingRose().copy(
            ship = Ship(Vec.UP * 500.0, Vec.UP * -76.0), terrain = atlas,
        )
        val sim = FlightSimulation(start)
        val first = sim.advance(dt, FlightInputState(cruiseBodyId = Solar.rose.id))
        assertTrue(first.systems.braking)
        assertEquals(FlightSubMode.AUTOPILOT_ALIGN, first.systems.mode)
        val thrust = first.ship.orientation.rotate(first.systems.thrust) * Flight.ACCELERATION
        near(Vec.UP * (Pilot.MAX_JERK * dt), thrust)
        for (step in 1..12000) {
            val state = sim.advance(dt, idle)
            assertTrue(state.ship.position.length >= Solar.sun.radius + 16.0)
            if (state.phase == GamePhase.LANDED_IDLE) break
            assertTrue(state.systems.autoLand && state.systems.mode.automatic)
            assertEquals(Solar.rose.id, state.systems.lockedBodyId)
        }
        assertEquals(Solar.rose.id, sim.state.landedBodyId)
        assertTrue(sim.state.systems.impactSpeed <= 3.8)
    }

    @Test fun sightseeingAutopilotRampsSmoothlyCapsCruiseSpeedAndGlidesSoftlyToStandoff() {
        assertEquals(22.0, Flight.ACCELERATION, 0.0)
        // 1) Medium interplanetary sightseeing leg (~505 m) from Sahara to B-612's surface.
        val departure = 46.84
        val homeCenter = Solar.home.at(departure).center
        val roseOrbit = Solar.rose.at(departure)
        val toRose = (roseOrbit.center - homeCenter).unit()
        val saharaStart = Flight.approachingRose(departure).let { base ->
            val pos = homeCenter + toRose * (Solar.home.radius + 35.0)
            val forward = (roseOrbit.center - pos).unit()
            val pose = Attitude.between(Vec.FORWARD, forward)
            base.copy(
                ship = Ship(pos, roseOrbit.velocity, pose),
                systems = ShipSystems(lockedBodyId = Solar.rose.id, mode = FlightSubMode.AUTOPILOT_ALIGN),
            )
        }
        assertEquals(504.6, Pilot.locked(saharaStart)!!.surfaceDistance, 1.5)
        val saharaSim = FlightSimulation(saharaStart)
        var accelStart = -1.0
        var earlyAccelSample = -1.0
        var fullAccelSample = -1.0
        var peakBrakeDecel = 0.0
        var dockingSpeedAt10m = -1.0
        var minSurface = Double.POSITIVE_INFINITY
        var prevWorldThrust = Vec.ZERO
        var maxJerk = 0.0
        var arrivedAt = -1.0
        for (step in 1..4200) {
            val old = saharaSim.state
            val next = saharaSim.advance(dt, idle)
            val lock = Pilot.locked(old)!!
            val nextLock = Pilot.locked(next)!!
            minSurface = minOf(minSurface, nextLock.surfaceDistance)
            val worldThrust = next.ship.orientation.rotate(next.systems.thrust) * Flight.ACCELERATION
            if (step > 1 && next.systems.mode.automatic) {
                maxJerk = maxOf(maxJerk, (worldThrust - prevWorldThrust).length / dt)
            }
            prevWorldThrust = worldThrust
            val radialAccel = (nextLock.radialSpeed - lock.radialSpeed) / dt
            if (next.systems.mode == FlightSubMode.AUTOPILOT_ACCEL) {
                if (accelStart < 0.0) accelStart = next.systems.modeSince
                val accelAge = next.time - accelStart
                if (earlyAccelSample < 0.0 && accelAge >= 0.25) earlyAccelSample = radialAccel
                if (fullAccelSample < 0.0 && accelAge >= 1.15) fullAccelSample = radialAccel
            }
            if (next.systems.mode == FlightSubMode.AUTOPILOT_BRAKE) {
                peakBrakeDecel = maxOf(peakBrakeDecel, -radialAccel)
                val remaining = nextLock.surfaceDistance - Pilot.STANDOFF
                if (dockingSpeedAt10m < 0.0 && remaining in 9.5..10.5) {
                    dockingSpeedAt10m = nextLock.radialSpeed
                }
            }
            if (next.systems.mode == FlightSubMode.AUTOPILOT_COMPLETE && next.systems.velocityMatched) {
                arrivedAt = next.time - saharaStart.time
                break
            }
        }
        assertTrue("Sahara->B-612 sightseeing travel time $arrivedAt s", arrivedAt in 17.0..22.5)
        assertTrue("smooth ramp-in at 0.25s should be gentle, got $earlyAccelSample",
            earlyAccelSample in 0.3..(Pilot.CRUISE_ACCELERATION * 0.45))
        assertTrue("full cruise accel by 1.15s should reach ~${Pilot.CRUISE_ACCELERATION}, got $fullAccelSample",
            fullAccelSample in (Pilot.CRUISE_ACCELERATION - 0.6)..(Pilot.CRUISE_ACCELERATION + 0.6))
        assertTrue("gentle braking deceleration $peakBrakeDecel",
            peakBrakeDecel in 5.0..(Pilot.BRAKE_DECELERATION + 0.35))
        assertTrue("soft final 20m docking glide at +10m: $dockingSpeedAt10m m/s",
            dockingSpeedAt10m in 3.0..9.5)
        assertTrue("no standoff overshoot: minSurface=$minSurface", minSurface >= 31.0)
        assertTrue("bounded jerk across transitions: $maxJerk", maxJerk <= Pilot.MAX_JERK + 1e-4)

        // 2) Long 950m cruise leg verifies the sightseeing speed cap (~76-78 m/s).
        val longStart = Flight.approachingBody(Solar.rose, standoffMeters = 950.0)
        val longSim = FlightSimulation(longStart.copy(
            systems = ShipSystems(lockedBodyId = Solar.rose.id, mode = FlightSubMode.AUTOPILOT_ALIGN),
        ))
        var maxLongSpeed = 0.0
        var longArrived = false
        for (step in 1..4800) {
            val next = longSim.advance(dt, idle)
            val lock = Pilot.locked(next)!!
            maxLongSpeed = maxOf(maxLongSpeed, lock.radialSpeed)
            if (next.systems.mode == FlightSubMode.AUTOPILOT_COMPLETE && next.systems.velocityMatched) {
                longArrived = true
                break
            }
        }
        assertTrue("long cruise leg should arrive", longArrived)
        assertTrue("long cruise max speed $maxLongSpeed should plateau near ${Pilot.CRUISE_MAX_SPEED}",
            maxLongSpeed in 75.0..(Pilot.CRUISE_MAX_SPEED + 0.25))
    }

    @Test fun safeAutopilotTransferSaharaToRoseUnderContinuousSolarGravity() {
        val sim = FlightSimulation.seated()
        repeat(300) { sim.advance(dt, lift) }
        assertEquals(GamePhase.COCKPIT_FLIGHT, sim.state.phase)
        val locked = sim.advance(dt, FlightInputState(lockBodyId = Solar.rose.id, toggleAutopilot = true))
        assertEquals(Solar.rose.id, locked.systems.lockedBodyId)
        assertEquals("System-wide sun.soi must not falsely veto Sahara->Rose",
            FlightSubMode.AUTOPILOT_ALIGN, locked.systems.mode)
        val stages = mutableListOf(locked.systems.mode)
        var minSolarAccel = Double.POSITIVE_INFINITY
        for (step in 1..3600) {
            val state = sim.advance(dt, idle)
            assertTrue("Autopilot must not be falsely vetoed: ${state.systems}", state.systems.mode.automatic)
            val solarPull = Gravity.acceleration(state.ship.position, Solar.sun.at(state.time)).length
            minSolarAccel = minOf(minSolarAccel, solarPull)
            if (stages.last() != state.systems.mode) stages += state.systems.mode
            if (state.systems.mode == FlightSubMode.AUTOPILOT_COMPLETE && state.systems.velocityMatched) break
        }
        assertEquals(listOf(FlightSubMode.AUTOPILOT_ALIGN, FlightSubMode.AUTOPILOT_ACCEL,
            FlightSubMode.AUTOPILOT_BRAKE, FlightSubMode.AUTOPILOT_COMPLETE), stages)
        assertTrue("Continuous solar gravity must stay active throughout transfer: $minSolarAccel", minSolarAccel > 0.45)
        val arrival = requireNotNull(Pilot.locked(sim.state))
        assertTrue("Arrival standoff ${arrival.surfaceDistance}", arrival.surfaceDistance in 29.0..35.0)
        near(arrival.orbit.velocity, sim.state.ship.velocity)
    }

    @Test fun solarSafetyVetoStillBlocksDirectSunCollisionCourse() {
        val base = Flight.approachingRose()
        // Ship outside the inner solar well (r=500 > 432) plunging straight at the Sun.
        val plunge = Ship(Vec.UP * 500.0, Vec.UP * -95.0)
        val sim = FlightSimulation(base.copy(ship = plunge, systems = ShipSystems(lockedBodyId = Solar.rose.id)))
        val vetoed = sim.advance(dt, FlightInputState(toggleAutopilot = true))
        assertEquals(FlightSubMode.MANUAL, vetoed.systems.mode)
        assertTrue(vetoed.systems.notice.orEmpty().contains("太阳"))
        assertTrue("Emergency radial braking must arrest direct sun plunge", vetoed.systems.braking)
        repeat(12 * 120) {
            val state = sim.advance(dt, idle)
            assertTrue("Must never enter solar limit: r=${state.ship.position.length}",
                state.ship.position.length >= Solar.sun.radius + 16.0)
        }
        assertFalse(sim.state.systems.braking)
        assertTrue(sim.state.ship.velocity.y > 0.0)
    }

    @Test fun autopilotHandoverIsImmediateAndSecretDestinationsRequireManualFlight() {
        val auto = FlightInputState(toggleAutopilot = true)
        for (override in listOf(auto, lift, FlightInputState(yaw = 0.1), FlightInputState(roll = -0.2))) {
            val sim = FlightSimulation(Flight.autopilotDemo())
            assertEquals(FlightSubMode.MANUAL, sim.advance(FlightSimulation.STEP, override).systems.mode)
        }
        for (body in listOf(Solar.station, Solar.shadow)) {
            val initial = Flight.approachingBody(body, 28.0)
            assertNotEquals(body, Pilot.candidate(initial)?.orbit?.body)
            val sim = FlightSimulation(initial)
            assertEquals(body.id, sim.advance(FlightSimulation.STEP, FlightInputState(toggleLock = true)).systems.lockedBodyId)
            val denied = sim.advance(FlightSimulation.STEP, auto).systems
            assertEquals(FlightSubMode.MANUAL, denied.mode)
            assertNotNull(denied.notice)
        }
    }

    @Test fun everyPrimaryPlanetCanBeApproachedAndMatchedAtSafeAltitude() {
        for (body in Solar.bodies.filter { it.lockable }) {
            val start = Flight.approachingBody(body, 150.0, seconds = 31.0)
            val sim = FlightSimulation(start.copy(systems = ShipSystems(lockedBodyId = body.id)))
            sim.advance(1.0 / 60, FlightInputState(toggleAutopilot = true))
            for (step in 1..1200) {
                if (sim.advance(1.0 / 60, idle).systems.velocityMatched) break
            }
            val lock = Pilot.locked(sim.state)!!
            assertTrue("${body.id} ${lock.surfaceDistance}", lock.surfaceDistance in 29.0..35.0)
            near(lock.orbit.velocity, sim.state.ship.velocity)
        }
    }

    @Test fun everyAutomaticStageArrestsSolarDriftEvenWithAClearTargetLine() {
        val start = Flight.approachingRose()
        val ship = Ship(Vec.UP * 420.0, Vec.UP * -78.0)
        val line = (Solar.rose.at(0.0).center - ship.position).unit()
        assertTrue((ship.position cross line).length > Solar.sun.radius + 80.0)
        // A straight, gravity-free emergency stop would miss the Sun. Under solar gravity
        // the same approach needs an immediate outward burn.
        val straightEmergencyStop = (ship.velocity dot ship.velocity) / (2.0 * 0.75 * Flight.ACCELERATION)
        assertTrue(ship.position.length - straightEmergencyStop > Solar.sun.radius + 12.0)
        for (stage in listOf(FlightSubMode.MANUAL, FlightSubMode.AUTOPILOT_ALIGN,
            FlightSubMode.AUTOPILOT_ACCEL, FlightSubMode.AUTOPILOT_BRAKE)) {
            val systems = ShipSystems(mode = stage, lockedBodyId = Solar.rose.id)
            val sim = FlightSimulation(start.copy(ship = ship, systems = systems))
            val first = sim.advance(dt, FlightInputState(toggleAutopilot = stage == FlightSubMode.MANUAL))
            assertEquals(FlightSubMode.MANUAL, first.systems.mode)
            assertTrue(first.systems.notice.orEmpty().contains("太阳"))
            assertTrue(first.systems.braking && first.ship.velocity.y > ship.velocity.y)
            val overridden = Flight.step(first, lift, dt)
            assertFalse(overridden.systems.braking)
            assertEquals(lift.thrust, overridden.systems.thrust)
            repeat(12 * 120) {
                val before = sim.state
                val after = sim.advance(dt, idle)
                val gravity = Gravity.totalAcceleration(before.ship.position, before.bodies)
                val impulse = after.ship.velocity - before.ship.velocity - gravity * dt
                assertTrue(impulse.length <= Flight.ACCELERATION * dt + 1e-7)
                assertTrue(after.ship.position.length >= Solar.sun.radius + 12.0)
                assertTrue(after.systems.impactTime < 0.0)
                if (after.systems.braking) assertTrue(after.systems.notice.orEmpty().contains("太阳"))
            }
            assertFalse(sim.state.systems.braking)
            assertTrue(sim.state.ship.velocity.y > 0.0)
        }
    }

    @Test fun relativeBrakingSegmentCanBlockAClearSightlineButNeverExtendsBehindTheShip() {
        val base = Flight.approachingRose()
        val locked = ShipSystems(lockedBodyId = Solar.rose.id)
        val position = Vec.UP * 600.0
        val auto = FlightInputState(toggleAutopilot = true)
        fun engage(velocity: Vec): ShipSystems {
            val ship = Ship(position, velocity)
            return FlightSimulation(base.copy(ship = ship, systems = locked)).advance(dt, auto).systems
        }
        // Align lateral drift with Rose's orbital motion in the plane normal to
        // the approach. The miss grows from 184 m to 267 m in the inertial frame.
        val orbital = Solar.rose.at(0.0).velocity
        val lateral = orbital.copy(y = 0.0).unit() * 45.0
        val inward = Vec.UP * -140.0
        val relative = inward + lateral
        val inertial = relative + orbital
        assertTrue((position cross relative.unit()).length < 196.0)
        assertTrue((position cross inertial.unit()).length > 215.0)
        val relativeRisk = engage(inertial)
        assertTrue(relativeRisk.notice.orEmpty().contains("太阳"))
        assertFalse(relativeRisk.braking)
        val towardSun = inward - lateral
        assertTrue((position cross (towardSun - orbital).unit()).length > 215.0)
        val inertialRisk = engage(towardSun)
        assertTrue(inertialRisk.notice.orEmpty().contains("太阳") && inertialRisk.braking)
        // Reverse the relative approach so its closest point lies behind the ship.
        assertEquals(FlightSubMode.AUTOPILOT_ALIGN, engage(orbital - relative).mode)
    }

    private fun distanceToRing(point: Vec) = hypot(point.x - Flight.BOARDING_RING.x, point.z - Flight.BOARDING_RING.z)

    private fun transitionAt(state: GameState, progress: Double) =
        Flight.step(state.copy(player = state.player.copy(transition = progress)), idle, 0.0).player

    @Test fun directBoardingLoopFromStarboardPierToPilotSeatAndLiftoff() {
        val sim = FlightSimulation()
        assertEquals(GamePhase.ON_FOOT_SURFACE, sim.state.phase)
        near(Flight.PIER_START, sim.state.player.localPosition)
        assertEquals(0.24, sim.state.player.localYaw, 0.0)
        assertEquals(1.0, sim.state.player.hatchOpen, 0.0)

        // Walking straight ahead at the initial heading reaches the pad, then passes between the rear skids.
        val walk = FlightInputState(forward = 1.0)
        for (tick in 1..360) {
            if (sim.state.phase != GamePhase.ON_FOOT_SURFACE) break
            val pos = sim.advance(FlightSimulation.STEP, walk).player.localPosition
            assertTrue(hypot(pos.x - 1.48, pos.z - 1.73) > .22)
        }
        val boarding = sim.state
        assertEquals(GamePhase.BOARDING_BEAM, boarding.phase)
        val start = boarding.player.transitionFrom
        assertTrue(minOf(distanceToRing(start), (start - Flight.STARBOARD_MARK).length) <= Flight.BEAM_TRIGGER_RADIUS)
        assertEquals(0.24, boarding.player.transitionFromYaw, 1e-9)
        val ring = transitionAt(boarding, 0.24)
        near(Flight.BOARDING_RING, ring.localPosition)
        assertEquals(0.0, ring.localYaw, 1e-9)
        assertEquals(1.0, ring.hatchOpen, 0.0)
        near(Flight.BOARDING_MIDWAY, transitionAt(boarding, 0.48).localPosition)
        near(Flight.BOARDING_ENTRY, transitionAt(boarding, 0.68).localPosition)
        val settling = transitionAt(boarding, 0.84)
        near(Flight.BOARDING_ENTRY * 0.5, settling.localPosition)
        assertEquals(0.5, settling.hatchOpen, 1e-9)

        repeat(100) { sim.advance(1.0 / 60, idle) }
        assertEquals(GamePhase.LANDED_IDLE, sim.state.phase)
        near(Vec.ZERO, sim.state.player.localPosition)
        assertEquals(0.0, sim.state.player.hatchOpen, 0.0)
        assertEquals(GamePhase.COCKPIT_FLIGHT, sim.advance(FlightSimulation.STEP, lift).phase)
    }

    @Test fun boardingInteractionUsesBottomBeamAndStarboardMarker() {
        val pier = Flight.onPier()
        fun enter(input: FlightInputState): GamePhase {
            val sim = FlightSimulation(pier)
            sim.advance(FlightSimulation.STEP, input)
            return sim.advance(.09, idle).phase
        }
        assertEquals(GamePhase.BOARDING_BEAM, enter(FlightInputState(interact = true)))
        assertEquals(GamePhase.BOARDING_BEAM, enter(FlightInputState(board = true)))
        assertEquals(GamePhase.BOARDING_BEAM, enter(FlightInputState(teleportTarget = Flight.BOARDING_RING)))
        assertEquals(GamePhase.BOARDING_BEAM, enter(FlightInputState(teleportTarget = Flight.STARBOARD_MARK)))
        assertEquals(GamePhase.ON_FOOT_SURFACE, enter(FlightInputState(teleportTarget = Flight.DISEMBARK_END)))
    }

    @Test fun boardingStowsSeatThroughHatchAndRestoresItAfterTransit() {
        val boarding = GamePhase.BOARDING_BEAM
        val exiting = GamePhase.DISEMBARKING
        val demo = Flight.boardingMidway()
        assertEquals(boarding, demo.phase)
        assertEquals(0.48, demo.player.transition, 0.0)
        near(Flight.BOARDING_MIDWAY, demo.player.localPosition)
        near(Flight.BOARDING_RING, demo.player.transitionFrom)
        assertEquals(1.0, demo.player.hatchOpen, 0.0)
        near(demo.player.localPosition, Flight.step(demo, idle, 0.0).player.localPosition)
        near(Vec(0.0, -0.18, 0.35), Flight.pilotSeatOffset(1.0))
        near(Vec(0.0, cos(0.35), -sin(0.35)), Flight.pilotSeatTilt(1.0).rotate(Vec.UP))

        for ((phase, times) in listOf(
            boarding to listOf(0.0, 0.11, 0.22, 0.68, 0.83, 0.98),
            exiting to listOf(0.0, 0.11, 0.22, 0.72, 0.86, 1.0),
        )) {
            val expected = listOf(0.0, 0.5, 1.0, 1.0, 0.5, 0.0)
            times.forEachIndexed { i, t -> assertEquals(expected[i], Flight.pilotSeatStowFactor(phase, t), 1e-9) }
        }
        assertEquals(0.0, Flight.pilotSeatStowFactor(GamePhase.COCKPIT_FLIGHT, 0.5), 0.0)

        val sim = FlightSimulation()
        val step = FlightSimulation.STEP
        sim.advance(step, FlightInputState(teleportTarget = Flight.BOARDING_RING))
        repeat(10) { sim.advance(step, idle) }
        fun checkTransit(phase: GamePhase, glide: ClosedFloatingPointRange<Double>) {
            assertEquals(phase, sim.state.phase)
            var lastStow = 0.0
            var lastPos = sim.state.player.localPosition
            var passedMidway = false
            repeat(200) {
                val state = sim.advance(step, idle)
                val rig = state.player
                val stow = Flight.pilotSeatStowFactor(state.phase, rig.transition)
                assertTrue("Seat should glide without a jump", abs(stow - lastStow) < 0.05)
                assertTrue("Eye should glide without a jump", (rig.localPosition - lastPos).length < 0.06)
                if (state.phase != phase) {
                    assertEquals(0.0, stow, 0.0)
                    assertTrue("Must pass through the open hatch", passedMidway)
                    return
                }
                if (rig.transition in glide) {
                    assertEquals(1.0, rig.hatchOpen, 0.0)
                    assertEquals(1.0, stow, 0.0)
                    if ((rig.localPosition - Flight.BOARDING_MIDWAY).length < 0.026) passedMidway = true
                }
                lastStow = stow
                lastPos = rig.localPosition
            }
            fail("Timed out during $phase")
        }
        checkTransit(boarding, 0.24..0.68)
        assertEquals(GamePhase.LANDED_IDLE, sim.state.phase)
        sim.advance(step, FlightInputState(disembark = true))
        checkTransit(exiting, 0.22..0.72)
        assertEquals(GamePhase.ON_FOOT_SURFACE, sim.state.phase)
    }

    @Test fun undersideCoordinatesMatchReimportedSaharaAndAllowAccessBetweenSkids() {
        assertEquals(4.20, Flight.EYE_CLEARANCE, 0.0)
        assertEquals(-2.77, Flight.SURFACE_EYE_Y, 0.0)
        assertEquals(1.43, Flight.EYE_CLEARANCE + Flight.SURFACE_EYE_Y, 1e-9)
        assertEquals(0.95, Flight.BEAM_TRIGGER_RADIUS, 0.0)
        near(Vec(2.88, -2.77, 9.04), Flight.PIER_START)
        assertTrue(distanceToRing(Flight.PIER_START) < 10.0)
        near(Vec(2.10, -2.77, -0.35), Flight.STARBOARD_MARK)
        near(Vec(0.0, -2.77, -0.44), Flight.BOARDING_RING)
        near(Vec(0.0, -1.51, -0.44), Flight.BOARDING_MIDWAY)
        near(Vec(0.0, -0.22, -0.44), Flight.BOARDING_ENTRY)
        near(Vec(0.0, -2.77, -1.79), Flight.DISEMBARK_END)
        val site = Flight.onPier()
        for (pos in listOf(Flight.PIER_START, Flight.STARBOARD_MARK, Flight.BOARDING_RING, Flight.DISEMBARK_END)) {
            near(pos, com.b612.echoes.physics.PlayerSurfaceLocomotion.project(site, pos).eye)
        }
        for (x in listOf(-1.48, 1.48)) for (z in listOf(-.83, 1.73)) {
            val leg = Vec(x, -2.77, z)
            assertTrue((leg - com.b612.echoes.physics.PlayerSurfaceLocomotion.project(site, leg).eye).length > .1)
        }
    }

    @Test fun directExitFromSeatOpensHatchAndStepsClearOfBoardingRing() {
        val sim = FlightSimulation.seated()
        val exit = sim.advance(FlightSimulation.STEP, FlightInputState(interact = true))
        assertEquals(GamePhase.DISEMBARKING, exit.phase)
        val opening = transitionAt(exit, 0.11)
        assertEquals(0.5, opening.hatchOpen, 1e-9)
        near(Flight.BOARDING_ENTRY * 0.5, opening.localPosition)
        near(Flight.BOARDING_ENTRY, transitionAt(exit, 0.22).localPosition)
        near(Flight.BOARDING_RING, transitionAt(exit, 0.72).localPosition)
        near((Flight.BOARDING_RING + Flight.DISEMBARK_END) * 0.5, transitionAt(exit, 0.86).localPosition)

        repeat(110) { sim.advance(1.0 / 60, idle) }
        assertEquals(GamePhase.ON_FOOT_SURFACE, sim.state.phase)
        assertEquals(1.0, sim.state.player.hatchOpen, 0.0)
        near(Flight.DISEMBARK_END, sim.state.player.localPosition)
        assertTrue(distanceToRing(sim.state.player.localPosition) > Flight.BEAM_TRIGGER_RADIUS)
        sim.advance(FlightSimulation.STEP, FlightInputState(interact = true))
        assertEquals(GamePhase.BOARDING_BEAM, sim.advance(.09, idle).phase)
    }

    @Test fun velocityMatchBrakeCancelsRelativeSpeed() {
        val sim = FlightSimulation.seated()
        // Boost above Sahara (still inside its 400 m SOI) so we have significant relative velocity.
        repeat(240) { sim.advance(1.0 / 60, lift) }
        assertTrue(sim.state.ship.velocity.length > 40.0)
        assertEquals(Solar.home, Gravity.primary(sim.state.ship.position, sim.state.bodies)?.body)
        // Hold brake until velocity matches the local primary orbital frame.
        repeat(300) { sim.advance(1.0 / 60, FlightInputState(brake = true)) }
        assertTrue(sim.state.systems.velocityMatched)
        near(Solar.home.at(sim.state.time).velocity, sim.state.ship.velocity, 0.05)

        // In open interplanetary space (primary = Sun, velocity = 0), brake brings inertial speed to 0.
        val open = FlightSimulation(Flight.approachingRose().copy(
            ship = Ship(Vec.UP * 900.0, Vec.RIGHT * 55.0),
            systems = ShipSystems(),
        ))
        assertEquals(Solar.sun, Gravity.primary(open.state.ship.position, open.state.bodies)?.body)
        repeat(300) { open.advance(1.0 / 60, FlightInputState(brake = true)) }
        assertTrue(open.state.systems.velocityMatched)
        assertEquals(0.0, open.state.ship.velocity.length, 0.05)
    }

    @Test fun liftoffAndCoastingAreRefreshRateIndependent() {
        fun fly(hz: Int): Ship {
            val sim = FlightSimulation.seated()
            repeat(4 * hz) { sim.advance(1.0 / hz, lift) }
            val before = sim.state.ship
            assertEquals(Solar.home, Gravity.primary(before.position, sim.state.bodies)?.body)
            repeat(hz * 2) { sim.advance(1.0 / hz, idle) }
            // Continuous multi-body gravity curves the unpowered coast identically across refresh rates.
            assertTrue((sim.state.ship.velocity - before.velocity).length > 1.0)
            return sim.state.ship
        }
        assertEquals(fly(60), fly(90))
        assertEquals(fly(72), fly(120))
    }

    @Test fun invalidFrameTimesAreIgnoredAndHugeEmptyFramesAreExactlyTwelveFiniteSteps() {
        val start = Flight.autopilotDemo()
        val sim = FlightSimulation(start)
        for (elapsed in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertSame(start, sim.advance(elapsed, idle))
            assertSame(start, Flight.step(start, idle, elapsed))
        }
        assertEquals(Flight.step(start, idle, .1), Flight.step(start, idle, Double.MAX_VALUE))
        val regular = FlightSimulation(start)
        repeat(12) { regular.advance(dt, idle) }
        val clamped = sim.advance(Double.MAX_VALUE, idle)
        assertEquals(regular.state, clamped)
        assertEquals(.1, clamped.time - start.time, 1e-12)
        assertTrue(clamped.ship.position.length.isFinite() && clamped.ship.velocity.length.isFinite())
        assertTrue(clamped.ship.orientation.w.isFinite() && clamped.systems.thrust.length.isFinite())
        assertEquals(regular.advance(dt, idle), sim.advance(dt, idle))
    }

    @Test fun diagonalThrustIsNormalizedIndependentlyOfLiftAndSpeedIsLimited() {
        val command = FlightInputState(1.0, 1.0, 1.0)
        val v = Flight.integrate(origin, command, Vec.ZERO, 1.0).velocity
        assertEquals(22.0, v.y, 1e-8)
        assertEquals(22.0, v.copy(y = 0.0).length, 1e-8)
        assertTrue(v.x > 0 && v.z < 0)
        assertEquals(200.0, Flight.integrate(origin, command, Vec.ZERO, 10.0).velocity.length, 1e-8)
    }

    @Test fun rollChangesUpButPreservesHeadingAndNoInputDampsOnlySpin() {
        val tilted = Flight.integrate(origin, FlightInputState(yaw = 1.0, rollMode = true), Vec.ZERO, 0.5)
        near(Vec.FORWARD, tilted.orientation.rotate(Vec.FORWARD))
        assertTrue(tilted.orientation.rotate(Vec.UP).x > 0.0)

        // An explicit roll command still works without the controller rollMode toggle.
        val directRoll = Flight.integrate(origin, FlightInputState(roll = 1.0), Vec.ZERO, 0.5)
        near(tilted.orientation.rotate(Vec.UP), directRoll.orientation.rotate(Vec.UP), 1e-9)

        val moving = Flight.integrate(tilted, lift, Vec.ZERO, 0.1)
        val drift = Flight.integrate(moving, idle, Vec.ZERO, 1.0)
        assertTrue(moving.velocity.x > 0.0)
        near(moving.velocity, drift.velocity)
        assertTrue(drift.angularVelocity.length < 0.01)
    }

    @Test fun releasedGyroStopsFullRateAndHandRateTurnsWithinComfortLimits() {
        val turning = Flight.integrate(origin, FlightInputState(yaw = 1.0), Vec.ZERO, 1.0)
        assertEquals(-.56, turning.angularVelocity.y, 1e-9)
        var full = turning
        var hand = origin.copy(angularVelocity = Vec.RIGHT * .35)
        repeat(18) {
            full = Flight.integrate(full, idle, Vec.ZERO, dt)
            hand = Flight.integrate(hand, idle, Vec.ZERO, dt)
        }
        assertEquals(.56 * .62.pow(9), full.angularVelocity.length, 1e-9)
        assertTrue(full.angularVelocity.length < .56 * .015)
        val single = Flight.integrate(turning, idle, Vec.ZERO, .15)
        near(full.angularVelocity, single.angularVelocity)
        assertTrue(hand.angularVelocity.length > .004)
        assertEquals(Vec.ZERO, Flight.integrate(hand, idle, Vec.ZERO, dt).angularVelocity) // 19/120 s
        repeat(3) { full = Flight.integrate(full, idle, Vec.ZERO, dt) }
        assertEquals(Vec.ZERO, full.angularVelocity) // 21/120 s
        assertEquals(Vec.ZERO, Flight.integrate(turning, idle, Vec.ZERO, .18).angularVelocity)
        val fine = Flight.integrate(origin, FlightInputState(pitch = .001), Vec.ZERO, dt)
        assertTrue(fine.angularVelocity.x > 0.0 && fine.angularVelocity.x < .004)
    }

    @Test fun brakeFreezesSpinInOneStepButStillAcceptsDeliberateRotation() {
        val base = Flight.approachingRose()
        val ship = base.ship.copy(angularVelocity = Vec(.21, -.56, .18))
        val start = base.copy(ship = ship, systems = ShipSystems(lockedBodyId = Solar.rose.id))
        val brake = FlightInputState(brake = true)
        val stopped = Flight.step(start, brake, dt)
        assertEquals(ship.orientation, stopped.ship.orientation)
        assertEquals(Vec.ZERO, stopped.ship.angularVelocity)
        assertTrue(stopped.systems.velocityMatched)
        near(Solar.rose.at(stopped.time).velocity, stopped.ship.velocity)
        for (command in listOf(brake.copy(pitch = .5), brake.copy(yaw = .5), brake.copy(roll = .5))) {
            val turn = Flight.integrate(ship, command, Vec.ZERO, dt)
            val result = Flight.step(start, command, dt)
            assertEquals(turn.orientation, result.ship.orientation)
            assertEquals(turn.angularVelocity, result.ship.angularVelocity)
            assertTrue(result.systems.velocityMatched)
        }
    }

    @Test fun simpleContactPreventsSurfacePenetration() {
        val pad = Flight.onPad()
        val falling = pad.copy(phase = GamePhase.COCKPIT_FLIGHT, ship = pad.ship.copy(velocity = Vec.UP * -90.0))
        val after = Flight.step(falling, idle, FlightSimulation.STEP)
        assertEquals(Solar.home.radius + Flight.EYE_CLEARANCE,
            (after.ship.position - Solar.home.at(after.time).center).length, 1e-8)
    }

    @Test fun ridgeTouchdownKeepsTheWholeSkidFootprintAboveTheBakedSlope() {
        val body = Solar.ridge
        val approach = LandingController.approach(body, atlas)
        val sim = FlightSimulation(approach)
        val down = FlightInputState(lift = -1.0)
        repeat(600) { sim.advance(dt, down) }
        val parked = sim.state
        assertEquals(GamePhase.LANDED_IDLE, parked.phase)
        assertEquals(body.id, parked.landedBodyId)
        val offset = parked.landedOffset
        val raised = offset.length - atlas.radius(body, offset.unit()) - Flight.EYE_CLEARANCE
        assertTrue("Expected a steep ridge, height=$raised", raised > 2.0)
        var closest = Double.POSITIVE_INFINITY
        for (leg in SaharaRig.legs) {
            for (dx in listOf(-.15, 0.0, .15)) for (dz in listOf(-.35, 0.0, .35)) {
                val sole = Vec(leg.axle.x + dx, -Flight.EYE_CLEARANCE, leg.axle.z + dz)
                val point = offset + parked.landedRotation.rotate(sole)
                val gap = point.length - atlas.radius(body, point.unit())
                assertTrue("${leg.tag} ($dx, $dz) under terrain by ${-gap} m", gap >= -1e-5)
                closest = minOf(closest, gap)
            }
        }
        assertTrue("No supporting skid, gap=$closest", closest < .2)
        repeat(120) { sim.advance(dt, idle) }
        assertEquals(offset, sim.state.landedOffset)
    }

    private fun overStation(local: Vec): GameState {
        val start = LandingController.approach(Solar.station, time = 31.0)
        val orbit = Solar.station.at(start.time)
        val frame = SurfaceGeometry.rotation(Solar.station, start.time)
        val offset = frame.rotate(local)
        return start.copy(
            ship = Ship(orbit.center + offset, SurfaceGeometry.velocity(orbit, offset), frame),
            systems = ShipSystems(),
        )
    }

    @Test fun coplanarShipFarFromStationDoesNotLaunchFromAnImaginaryDeck() {
        val start = overStation(Vec(170.0, Flight.EYE_CLEARANCE, 0.0))
        assertNull(LandingController.nearby(start))
        val cruising = Flight.step(start, FlightInputState(cruiseBodyId = Solar.home.id), dt)
        assertEquals(FlightSubMode.AUTOPILOT_ALIGN, cruising.systems.mode)
    }

    @Test fun matchingVelocityJustAboveTheStationNeedsOnlySmallTidalCorrections() {
        val start = overStation(Vec.UP * 7.0)
        val sim = FlightSimulation(start.copy(systems = ShipSystems(lockedBodyId = Solar.station.id)))
        val brake = FlightInputState(brake = true)
        repeat((Solar.station.period / dt).toInt()) {
            val s = sim.advance(dt, brake)
            val target = Solar.station.at(s.time)
            assertTrue(s.systems.velocityMatched)
            near(target.velocity, s.ship.velocity)
            // 7 m above the centre, the tidal component is about 0.19 m/s².
            assertTrue(s.systems.thrust.length * Flight.ACCELERATION < .25)
            assertEquals(7.0, (s.ship.position - target.center).length, .02)
        }
    }

    @Test fun assistedHoverDescentAndParkedDeckKeepHeadingAndOffsetAcrossFullOrbits() {
        val body = Solar.station
        for (hz in listOf(60, 90, 120)) {
            val sim = FlightSimulation(LandingController.approach(body, time = 17.0))
            val elapsed = 1.0 / hz
            fun verify(height: Double) {
                val s = sim.state
                val contact = requireNotNull(LandingController.nearby(s))
                assertEquals(height, contact.height, 1e-6)
                assertEquals(0.0, contact.slide, 1e-6)
                near(contact.frame.rotate(Vec.FORWARD * -1.0), s.ship.orientation.rotate(Vec.FORWARD))
            }
            repeat((body.period * hz).toInt()) {
                sim.advance(elapsed, idle)
                verify(16.0)
            }
            val descend = FlightInputState(lift = -1.0)
            repeat(hz * 5) { sim.advance(elapsed, descend) }
            assertEquals(GamePhase.LANDED_IDLE, sim.state.phase)
            assertEquals(body.id, sim.state.landedBodyId)
            repeat((body.period * hz).toInt()) {
                val s = sim.advance(elapsed, idle)
                verify(0.0)
                near(requireNotNull(LandingController.nearby(s)).groundVelocity, s.ship.velocity)
            }
            // Auto-departure must use the flat deck normal, even on the aft berth.
            sim.advance(elapsed, FlightInputState(cruiseBodyId = Solar.home.id))
            repeat(hz * 2) {
                val s = sim.advance(elapsed, idle)
                assertEquals(FlightSubMode.AUTO_DEPART, s.systems.mode)
                near(SurfaceGeometry.spinAxis(body), s.ship.orientation.rotate(Vec.UP))
            }
            assertTrue(requireNotNull(LandingController.nearby(sim.state)).height > 6.0)
        }
    }

    @Test fun autoDockNearbySmoothlyDocksOntoMovingSunsetStationFromFiftyMetersAway() {
        val start = overStation(SurfaceGeometry.berth + Vec(18.0, Flight.EYE_CLEARANCE + 55.0, 0.0))
        val ship = start.ship.copy(
            velocity = start.ship.velocity - start.ship.position.unit() * 6.0,
            orientation = start.ship.orientation * Attitude.axisAngle(Vec.RIGHT, 0.48),
        )
        val sim = FlightSimulation(start.copy(ship = ship))
        val first = sim.advance(dt, FlightInputState(autoDockNearby = true))
        assertEquals(FlightSubMode.AUTO_LANDING, first.systems.mode)
        assertEquals(Solar.station.id, first.systems.lockedBodyId)
        assertTrue(first.systems.autoLand)
        var sawFinalDescent = false
        for (step in 1..(45.0 / dt).toInt()) {
            val before = sim.state.ship
            val burn = before.orientation.rotate(sim.state.systems.thrust) * Flight.ACCELERATION
            val state = sim.advance(dt, idle)
            if (state.phase == GamePhase.LANDED_IDLE) break
            assertEquals(FlightSubMode.AUTO_LANDING, state.systems.mode)
            near(before.position + state.ship.velocity * dt, state.ship.position)
            val turn = state.ship.orientation * before.orientation.inverse()
            assertTrue(2.0 * atan2(turn.xyz.length, abs(turn.w)) <= .78 * dt + 1e-9)
            val nextBurn = state.ship.orientation.rotate(state.systems.thrust) * Flight.ACCELERATION
            assertTrue((nextBurn - burn).length <= Pilot.MAX_JERK * dt + 1e-8)
            val contact = requireNotNull(LandingController.nearby(state))
            if (contact.height < 6.0) {
                assertTrue(contact.slide <= 0.65)
                assertTrue((state.ship.orientation.rotate(Vec.UP) dot contact.normal) > 0.99)
                assertTrue(((state.ship.velocity - contact.groundVelocity) dot contact.normal) < 0.0)
                sawFinalDescent = true
            }
        }
        val landed = sim.state
        assertTrue(sawFinalDescent)
        assertEquals(GamePhase.LANDED_IDLE, landed.phase)
        assertEquals(Solar.station.id, landed.landedBodyId)
        assertTrue(landed.systems.impactSpeed in 0.0..2.2)
        assertTrue(requireNotNull(LandingController.nearby(landed)).slide < .01)
        near(Vec.FORWARD * -1.0, landed.landedRotation.rotate(Vec.FORWARD))
    }

    @Test fun autoDockUnderAlignedBerthCirclesClearBeforeAscendingAndReturning() {
        val start = overStation(SurfaceGeometry.berth.copy(y = -5.8))
        val facing = start.ship.orientation * Attitude.axisAngle(Vec.UP, PI)
        val sim = FlightSimulation(start.copy(ship = start.ship.copy(orientation = facing)))
        sim.advance(dt, FlightInputState(autoDockNearby = true))
        var passedDeck = false
        for (i in 1..(30.0 / dt).toInt()) {
            val s = sim.advance(dt, idle)
            if (s.phase == GamePhase.LANDED_IDLE) break
            val site = requireNotNull(LandingController.nearby(s))
            if (!passedDeck && site.height + Flight.EYE_CLEARANCE >= 0.0) {
                assertTrue(site.slide >= 16.0)
                passedDeck = true
            }
        }
        assertTrue(passedDeck)
        assertEquals(Solar.station.id, sim.state.landedBodyId)
        assertTrue(requireNotNull(LandingController.nearby(sim.state)).slide < .01)
    }

    @Test fun autoDockNearbyAlsoLandsCleanlyOnHiddenShadowAsteroid() {
        val start = Flight.approachingBody(Solar.shadow, 45.0).copy(terrain = atlas)
        assertTrue(start.systems.headlightsOn)
        val sim = FlightSimulation(start)
        // A tap between physics ticks must survive until the next step.
        sim.advance(dt / 2, FlightInputState(autoDockNearby = true))
        val first = sim.advance(dt / 2, idle)
        assertEquals(FlightSubMode.AUTO_LANDING, first.systems.mode)
        assertEquals(Solar.shadow.id, first.systems.lockedBodyId)
        for (step in 1..(60.0 / dt).toInt()) {
            val state = sim.advance(dt, idle)
            if (state.phase == GamePhase.LANDED_IDLE) break
            assertEquals(FlightSubMode.AUTO_LANDING, state.systems.mode)
        }
        val landed = sim.state
        assertEquals(GamePhase.LANDED_IDLE, landed.phase)
        assertEquals(Solar.shadow.id, landed.landedBodyId)
        assertTrue(landed.systems.impactSpeed in 0.0..2.2)
    }

    @Test fun assistedDescentOverStationCentreRequiresRealignmentBeforeDocking() {
        val sim = FlightSimulation(overStation(Vec(0.0, 20.0, 0.0)))
        val down = FlightInputState(lift = -1.0)
        val first = sim.advance(dt, down.copy(toggleLanding = true))
        assertEquals(FlightSubMode.LANDING_ASSIST, first.systems.mode)
        assertTrue(first.systems.notice.orEmpty().contains("泊位"))
        repeat(1200) {
            val state = sim.advance(dt, down)
            val contact = requireNotNull(LandingController.nearby(state))
            assertTrue(contact.slide > SurfaceGeometry.BERTH_MARGIN)
            assertTrue(contact.height >= 0.0)
            assertEquals(GamePhase.COCKPIT_FLIGHT, state.phase)
            assertTrue(state.systems.notice.orEmpty().contains("泊位"))
            assertNull(state.landedBodyId)
        }
        assertEquals(1.0, requireNotNull(LandingController.nearby(sim.state)).height, .05)
        // Translate in the moving deck frame using only the same assist controls.
        for (step in 1..1200) {
            val state = sim.state
            if (state.phase == GamePhase.LANDED_IDLE) break
            val site = requireNotNull(LandingController.nearby(state))
            val error = site.frame.rotate(SurfaceGeometry.berth) - site.offset
            val stick = state.ship.orientation.inverse().rotate(error).copy(y = 0.0).limited(1.0)
            sim.advance(dt, down.copy(right = stick.x, forward = -stick.z))
        }
        assertEquals(GamePhase.LANDED_IDLE, sim.state.phase)
        assertEquals(Solar.station.id, sim.state.landedBodyId)
        assertTrue(requireNotNull(LandingController.nearby(sim.state)).slide <= SurfaceGeometry.BERTH_MARGIN)
    }

    @Test fun stationSupportsOffAxisSkidsAndNeverSnapsAnUnderpassOntoTheDeck() {
        val berth = SurfaceGeometry.berth
        for (point in listOf(berth + Vec.RIGHT * 1.5, Vec(berth.x, 0.0, -5.6), Vec(4.3, 0.0, 3.7))) {
            // Already 2 m into the old contact plane, with assist off.
            val start = overStation(point.copy(y = Flight.EYE_CLEARANCE - 2.0))
            val site = SurfaceGeometry.contact(Solar.station.at(start.time), start.ship.position, start.time, start.terrain)
            val falling = start.ship.copy(velocity = start.ship.velocity - site.normal * 2.0)
            val stopped = LandingController.contacts(start, falling, start.time, start.systems, idle)
            val ground = requireNotNull(LandingController.nearby(stopped))
            assertEquals(0.0, ground.height, 1e-7)
            assertEquals(GamePhase.COCKPIT_FLIGHT, stopped.phase)
            assertTrue(stopped.systems.notice.orEmpty().contains("泊位"))
            assertTrue(((stopped.ship.velocity - ground.groundVelocity) dot ground.normal) >= -1e-7)
        }
        for (local in listOf(berth.copy(y = -6.0), Vec(12.0, 1.0, 0.0))) {
            val state = overStation(local)
            val clear = LandingController.contacts(state, state.ship, state.time, state.systems, idle)
            assertEquals(state.ship, clear.ship)
            assertEquals(GamePhase.COCKPIT_FLIGHT, clear.phase)
        }
        val below = overStation(berth.copy(y = -1.0))
        val normal = below.ship.orientation.rotate(Vec.UP)
        val rising = below.ship.copy(velocity = below.ship.velocity + normal * 2.0)
        val stopped = LandingController.contacts(below, rising, below.time, below.systems, idle)
        assertEquals(GamePhase.COCKPIT_FLIGHT, stopped.phase)
        assertTrue(((stopped.ship.position - below.ship.position) dot normal) < 0.0)
        assertTrue(((stopped.ship.velocity - below.ship.velocity) dot normal) <= 1e-7)
    }

    @Test fun automaticFlightSuppressesGravityCompensationRcsWhilePreservingManualAndTorqueRcs() {
        val base = Flight.approachingRose()
        for (mode in FlightSubMode.entries) {
            val snap = base.copy(systems = base.systems.copy(mode = mode, thrust = Vec(0.65, 0.72, -0.40)))
            val input = CockpitAudioModel.inputFrom(
                prev = snap,
                state = snap,
                steeringInput = Vec.ZERO,
                palmMenuVisible = false,
                dt = 1.0 / 60.0,
            )
            val expectAuto = mode.automatic || mode == FlightSubMode.LANDING_ASSIST
            assertEquals("automaticFlight for $mode", expectAuto, input.automaticFlight)

            val model = CockpitAudioModel()
            val out = model.step(input)
            assertTrue("Main thruster remains active for $mode", out.mainThrusterVolume > 0f)
            if (expectAuto) {
                assertEquals("Gravity compensation must not trigger RCS hiss in $mode", 0f, out.rcsVolume, 0f)
                assertEquals(0f, out.rcsLeftVolume, 0f)
                assertEquals(0f, out.rcsRightVolume, 0f)
                assertFalse("No RCS valve click from automatic lateral compensation in $mode", out.rcsValveClick)
            } else {
                assertTrue("Manual/match lateral thrust should still trigger RCS in $mode", out.rcsVolume > 0f)
            }
        }

        // Real angular acceleration during automatic flight still triggers directional RCS.
        val autoTorque = CockpitAudioModel().step(
            PropulsionAudioInput(
                phase = GamePhase.COCKPIT_FLIGHT,
                thrustVector = Vec(0.65, 0.72, -0.40),
                prevAngularVelocity = Vec.ZERO,
                angularVelocity = Vec(0.0, -0.25, 0.0),
                automaticFlight = true,
                dt = 1.0 / 60.0,
            )
        )
        assertTrue("Angular acceleration still triggers RCS during automatic flight", autoTorque.rcsVolume > 0f)
        assertTrue("Right yaw torque fires port RCS even during automatic flight",
            autoTorque.rcsLeftVolume > autoTorque.rcsRightVolume)

        // Verify 22 Hz write throttle & deadband thresholds on CockpitAudio.
        assertEquals(45_000_000L, CockpitAudio.LOOP_WRITE_INTERVAL_NANOS)
        assertEquals(0.018f, CockpitAudio.LOOP_VOLUME_DEADBAND, 0f)
        assertEquals(0.015f, CockpitAudio.LOOP_RATE_DEADBAND, 0f)
    }
}
