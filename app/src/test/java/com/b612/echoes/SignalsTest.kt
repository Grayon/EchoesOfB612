package com.b612.echoes

import com.b612.echoes.input.FlightInputState
import com.b612.echoes.model.*
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.*
import org.junit.Assert.*
import org.junit.Test

class SignalsTest {
    private val dt = FlightSimulation.STEP
    private val receive = FlightInputState(collect = true)
    private val concert = FlightInputState(finale = true)
    private val idle = FlightInputState()

    @Test fun externallyLaunchedTourRestoresExistingDiscoveriesAndPreferencesOnlyOnce() {
        val saved = ShipFlightPhysics.onPier().copy(journal = Journal(setOf(Solar.rose.id)),
            settings = ExplorationSettings(smoothMovement = true))
        val sim = FlightSimulation(ShipFlightPhysics.onPad().copy(demo = true), resumeState = saved)
        sim.advance(dt, receive)
        assertEquals(setOf(Solar.home.id), sim.state.journal.discovered)
        val end = FlightInputState(visit = FlightSimulation.RETURN_FROM_TOUR)
        assertSame(saved, sim.advance(dt, end))
        assertSame(saved, sim.advance(dt, end))
    }

    @Test fun doublePinchMustLookAtLockedPlanetAndTheEdgeSurvivesShortFrames() {
        val start = ShipFlightPhysics.approachingRose()
        val sim = FlightSimulation(start.copy(systems = ShipSystems(lockedBodyId = Solar.rose.id)))
        val pinch = FlightInputState(toggleAutopilot = true, requireTargetGaze = true, aim = Vec.UP)
        sim.advance(dt / 2, pinch)
        assertEquals(FlightSubMode.MANUAL, sim.advance(dt / 2, idle).systems.mode)
        val locked = AutopilotController.locked(sim.state)!!
        val gaze = sim.state.ship.orientation.inverse().rotate(locked.direction)
        assertTrue(sim.advance(dt, pinch.copy(aim = gaze)).systems.mode.automatic)
    }

    @Test fun onlyLocalAndSlowShipsReceiveAndEachSignalCountsOnce() {
        val sim = FlightSimulation(ShipFlightPhysics.onPad())
        assertTrue(sim.advance(dt, concert).journal.discovered.isEmpty())
        val first = sim.advance(dt, receive).journal
        assertEquals(1, first.count)
        repeat(5) { assertSame(first, sim.advance(dt, receive).journal) }
        val reset = sim.advance(dt, FlightInputState(returnToPad = true))
        assertSame(first, reset.journal)
        val far = ShipFlightPhysics.approachingRose()
        assertTrue(ShipFlightPhysics.step(far, receive, dt).journal.discovered.isEmpty())
        val near = LandingController.approach()
        val fast = near.copy(ship = near.ship.copy(velocity = near.ship.velocity + Vec.UP * 30.0))
        assertTrue(ShipFlightPhysics.step(fast, receive, dt).journal.discovered.isEmpty())
        assertEquals(setOf(Solar.rose.id), ShipFlightPhysics.step(near, receive, dt).journal.discovered)
    }

    @Test fun concertNeedsSixPrimarySignalsThenRunsForTwentyFiveSeconds() {
        val sim = FlightSimulation(ShipFlightPhysics.onPad())
        for ((i, signal) in Signals.primary.withIndex()) {
            val arrival = sim.advance(dt, FlightInputState(visit = signal.id))
            assertEquals(i, arrival.journal.count)
            assertEquals(i + 1, sim.advance(dt, receive).journal.count)
            if (i < 5) assertEquals(StoryPhase.EXPLORING, sim.advance(dt, concert).journal.phase)
        }
        val start = sim.advance(dt, concert)
        assertTrue(start.journal.complete)
        assertEquals(StoryPhase.FINALE_SYMPHONY, start.journal.phase)
        repeat(249) { sim.advance(.1, idle) }
        assertEquals(StoryPhase.FINALE_SYMPHONY, sim.state.journal.phase)
        repeat(2) { sim.advance(.1, idle) }
        assertEquals(StoryPhase.FREE_ROAM, sim.state.journal.phase)
        assertEquals(StoryPhase.FREE_ROAM, sim.advance(dt, concert).journal.phase)
        val resumed = sim.advance(dt, FlightInputState(visit = FlightSimulation.RETURN_FROM_TOUR))
        assertFalse(resumed.demo)
        assertEquals(0, resumed.journal.count)
        assertEquals(GamePhase.LANDED_IDLE, resumed.phase)
    }

    @Test fun stationAndShadowAreOptionalAndRequirePhysicalProximity() {
        // B-613 is an elongated asteroid. Its camp is at 0.61 R, well inside
        // a unit sphere. Use the real collider at both ends of this trip.
        val atlas = SurfaceAtlas.read(java.io.File("src/main/assets/worlds/surfaces.bin").inputStream())
        for (secret in listOf(Signals.station, Signals.shadow)) {
            val sim = FlightSimulation(LandingController.approach(secret.body, atlas))
            assertEquals(0, sim.advance(dt, receive).journal.discovered.size)
            repeat(55) { sim.advance(.1, FlightInputState(lift = -1.0)) }
            assertEquals(GamePhase.LANDED_IDLE, sim.state.phase)
            assertTrue(sim.advance(dt, receive).journal.discovered.isEmpty())
            sim.advance(dt, FlightInputState(disembark = true))
            repeat(17) { sim.advance(.1, idle) }
            val walking = sim.state
            assertEquals(GamePhase.ON_FOOT_SURFACE, walking.phase)
            assertTrue("Visit the landmark first: ${Signals.reading(walking)}", walking.journal.discovered.isEmpty())
            var hops = 0
            while (Signals.reading(sim.state)?.canReceive != true && hops++ < 6) {
                val here = sim.state
                val delta = Signals.reading(here)!!.toLandmark
                val aim = here.eyeWorldOrientation.inverse().rotate(delta).copy(y = 0.0).limited(6.0)
                val target = PlayerSurfaceLocomotion.aimPoint(here, aim)
                sim.advance(dt, FlightInputState(teleportTarget = target.eye))
                repeat(2) { sim.advance(.1, idle) }
            }
            assertTrue("Did not reach ${secret.id}: ${Signals.reading(sim.state)}",
                Signals.reading(sim.state)?.canReceive == true)
            assertFalse("Must not auto-collect ${secret.id} without explicit action",
                secret.id in sim.state.journal.discovered)
            sim.advance(dt, receive)
            assertTrue("${secret.id} ${Signals.reading(sim.state)}", secret.id in sim.state.journal.discovered)
            assertEquals(0, sim.state.journal.count)
            assertFalse(sim.state.journal.complete)
        }
    }

    @Test fun onFootLandmarkRequiresExplicitCollectOrInteractAndDoesNotAutoCollect() {
        val atlas = SurfaceAtlas.read(java.io.File("src/main/assets/worlds/surfaces.bin").inputStream())
        val base = FlightSimulation(
            LandingController.approach(Solar.rose, atlas)
                .copy(settings = ExplorationSettings(smoothMovement = false, snapTurn = true))
        )
        repeat(60) { base.advance(.1, FlightInputState(lift = -1.0)) }
        assertEquals(GamePhase.LANDED_IDLE, base.state.phase)
        base.advance(dt, FlightInputState(disembark = true))
        repeat(20) { base.advance(.1, idle) }
        assertEquals(GamePhase.ON_FOOT_SURFACE, base.state.phase)

        var hops = 0
        while (Signals.reading(base.state)?.canReceive != true && hops++ < 20) {
            val here = base.state
            val delta = Signals.reading(here)!!.toLandmark
            val aim = here.eyeWorldOrientation.inverse().rotate(delta).copy(y = 0.0).limited(4.9)
            val target = PlayerSurfaceLocomotion.aimPoint(here, aim)
            base.advance(dt, FlightInputState(teleportTarget = target.eye))
            repeat(21) { base.advance(dt, idle) }
        }
        val arrived = base.state
        val reading = requireNotNull(Signals.reading(arrived))
        assertTrue(reading.onFoot && reading.canReceive)
        assertTrue(reading.distance <= Signals.PLANET_ON_FOOT_REACH)

        // Idling next to the Rose must never silently auto-collect.
        val idleSim = FlightSimulation(arrived)
        repeat(20) { idleSim.advance(.1, idle) }
        assertFalse(Solar.rose.id in idleSim.state.journal.discovered)

        // Explicit collect=true collects immediately.
        val collectSim = FlightSimulation(arrived)
        collectSim.advance(dt, receive)
        assertTrue(Solar.rose.id in collectSim.state.journal.discovered)

        // Explicit on-foot interact=true also collects immediately.
        val interactSim = FlightSimulation(arrived)
        interactSim.advance(dt, FlightInputState(interact = true))
        assertTrue(Solar.rose.id in interactSim.state.journal.discovered)
    }

    @Test fun allEightSignalsHaveRichStoryFieldsAndQuestHintsProgressThroughAllSixPrimaryWorlds() {
        assertEquals(8, Signals.all.size)
        for (signal in Signals.all) {
            assertTrue("Missing title on ${signal.id}", signal.title.isNotBlank())
            assertTrue("Missing landmark on ${signal.id}", signal.landmark.isNotBlank())
            assertTrue("Missing note on ${signal.id}", signal.note.isNotBlank())
            assertTrue("Missing instrument on ${signal.id}", signal.instrument.isNotBlank())
            assertTrue("Missing prelude on ${signal.id}", signal.prelude.isNotBlank())
            assertTrue("Missing story on ${signal.id}", signal.story.isNotBlank())
        }

        // Progress through 1/6 .. 6/6 and verify each hint guides cleanly to the next uncollected primary world.
        val discovered = linkedSetOf<String>()
        val order = Signals.primary
        for (i in order.indices) {
            val current = order[i]
            discovered += current.id
            val journal = Journal(discovered = discovered.toSet())
            val hint = Signals.nextQuestHint(journal, current.id)
            assertTrue("Empty hint at ${i + 1}/6", hint.isNotBlank())
            if (i < order.lastIndex) {
                val next = order[i + 1]
                assertTrue("Expected ${next.body.displayName} in «$hint»", next.body.displayName in hint)
                assertTrue("Expected ${next.landmark} in «$hint»", next.landmark in hint)
            } else {
                assertTrue("Expected finale guidance in «$hint»", "星海合鸣" in hint)
            }
        }
        val freeRoam = Journal(discovered = order.map { it.id }.toSet(), phase = StoryPhase.FREE_ROAM)
        val roamHint = Signals.nextQuestHint(freeRoam, Solar.ridge.id)
        assertTrue("Expected hidden easter egg hint in «$roamHint»", "太阳" in roamHint && "暗影" in roamHint)
        val allEight = freeRoam.copy(discovered = Signals.all.map { it.id }.toSet())
        assertTrue("八处" in Signals.nextQuestHint(allEight, Solar.shadow.id))
    }

    @Test fun returnTowardSunStartsCompletedJourneyWithoutNeedingMenu() {
        val all = Journal(Signals.primary.map { it.id }.toSet())
        val approach = ShipFlightPhysics.approachingBody(Solar.sun, 56.0).copy(journal = all)
        val advanced = ShipFlightPhysics.step(approach, idle, dt)
        assertEquals(StoryPhase.FINALE_SYMPHONY, advanced.journal.phase)
        assertTrue((advanced.ship.position - approach.ship.position).length < .01)
    }
}
