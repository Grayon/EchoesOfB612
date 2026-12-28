package com.b612.echoes

import com.b612.echoes.audio.SymphonyScore
import com.b612.echoes.input.FlightInputState
import com.b612.echoes.input.LandmarkDemonstration
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.Journal
import com.b612.echoes.model.Signals
import com.b612.echoes.model.StoryPhase
import com.b612.echoes.physics.ShipFlightPhysics
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.FlightSimulation
import com.b612.echoes.physics.SurfaceAtlas
import com.b612.echoes.physics.Vec
import com.b612.echoes.scene.CelebrationTimeline
import com.b612.echoes.scene.LightMesh
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PerformanceIntegrationTest {
    @Test fun distantConcertWaitsForTheVoyageCommandAndReleasesAfterTheWholeScore() {
        val sim = FlightSimulation(ShipFlightPhysics.approachingBody(Solar.sun, 436.0).copy(
            journal = Journal(Signals.primary.map { it.id }.toSet()), demo = true,
        ))
        repeat(40) { sim.advance(.1, FlightInputState.IDLE) }
        assertEquals(StoryPhase.EXPLORING, sim.state.journal.phase)
        sim.advance(.1, FlightInputState(finale = true, finaleVoyage = true))
        repeat(249) {
            assertEquals(StoryPhase.FINALE_SYMPHONY, sim.state.journal.phase)
            assertTrue(sim.state.ship.position.length > 550.0)
            sim.advance(.1, FlightInputState.IDLE)
        }
        sim.advance(.1, FlightInputState.IDLE)
        assertEquals(StoryPhase.FREE_ROAM, sim.state.journal.phase)
    }

    @Test fun realTerrainPreviewsUseNormalInteractionAndOneSharedAudioVisualEvent() {
        val terrain = SurfaceAtlas.read(File("src/main/assets/worlds/surfaces.bin").inputStream())
        for ((mode, body) in listOf("awaken" to Solar.rose, "sunset" to Solar.station, "shortwave" to Solar.shadow)) {
            val sim = FlightSimulation(LandmarkDemonstration.start(mode, terrain))
            val score = SymphonyScore()
            repeat(16) { sim.advance(.1, FlightInputState.IDLE) }
            val start = sim.state
            assertTrue(start.demo)
            assertEquals(GamePhase.ON_FOOT_SURFACE, start.phase)
            assertTrue(start.journal.discovered.isEmpty())
            val reading = requireNotNull(Signals.reading(start))
            assertTrue("$mode distance=${reading.distance}", reading.canReceive)
            val forward = start.eyeWorldOrientation.rotate(Vec.FORWARD)
            assertTrue(mode, (forward dot reading.toLandmark.unit()) > .6)
            val event = sim.advance(FlightSimulation.STEP, FlightInputState(collect = true))
            assertEquals(setOf(body.id), event.journal.discovered)
            val duration = if (body.lockable) 5.5 else 8.0
            var hits = 0
            repeat(82) {
                val now = sim.state
                score.update(now.journal, now.time, null)
                if (score.trigger) hits++
                if (kotlin.math.abs(now.time - event.time - duration) > .001) {
                    assertEquals(mode, now.time - event.time < duration, CelebrationTimeline.active(now.journal, now.time))
                }
                sim.advance(.1, FlightInputState.IDLE)
            }
            assertEquals(mode, 1, hits)
            assertSame(event.journal, sim.state.journal)
        }
    }

    @Test fun lightStrokesHaveDepthAndConstantGeometryCostIncludingAtThePoles() {
        val mesh = LightMesh()
        mesh.line(Vec.ZERO, Vec.ZERO, .01)
        assertTrue(mesh.positions.isEmpty())
        mesh.stroke(12, .01) { Vec.UP * it }
        assertEquals(12 * 4, mesh.indices.size / 3)
        assertTrue(mesh.positions.any { it.x > 0 })
        assertTrue(mesh.positions.any { it.z > 0 })
        mesh.star(Vec.UP, .05)
        assertEquals(mesh.positions.size, mesh.brightnessU.size)
        assertTrue(mesh.indices.all { it in mesh.positions.indices })
        assertTrue(mesh.brightnessU.all { it in 0f..1f })
    }
}
