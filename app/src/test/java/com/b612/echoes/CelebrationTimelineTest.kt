package com.b612.echoes

import com.b612.echoes.audio.SignalMix
import com.b612.echoes.model.Journal
import com.b612.echoes.model.Signals
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.SurfaceAtlas
import com.b612.echoes.physics.SurfaceGeometry
import com.b612.echoes.physics.Vec
import com.b612.echoes.scene.CelebrationGeometry as Forms
import com.b612.echoes.scene.CelebrationTimeline as Cue
import com.b612.echoes.scene.LightMesh
import kotlin.math.PI
import kotlin.math.hypot
import org.junit.Assert.*
import org.junit.Test

class CelebrationTimelineTest {
    @Test fun onlyARealAcquisitionRunsTheFullScoreWithoutNeedingAnActiveReading() {
        assertFalse(Cue.active(Journal(), 0.0))
        for (signal in Signals.all) {
            val journal = Journal(discovered = setOf(signal.id), latest = signal.id, acquiredAt = 10.0)
            val end = 10.0 + if (signal.hidden) 8.0 else 5.5
            assertFalse(Cue.active(journal, 9.99))
            assertTrue(Cue.active(journal, 10.0))
            assertTrue(Cue.active(journal, end - .001))
            assertFalse(Cue.active(journal, end))
            assertFalse(Cue.active(journal.copy(discovered = emptySet()), 10.1))
            assertFalse(Cue.active(journal.copy(latest = null), 10.1))
        }
    }

    @Test fun threeTravellingWavesHandOffToTheHelixFigureAndPermanentCrown() {
        assertEquals(3, Cue.WAVE_COUNT)
        assertEquals(2.0 * PI, Cue.BEAT * SignalMix.BEAT_SECONDS, 1e-9)
        for (i in 0 until Cue.WAVE_COUNT) {
            assertEquals(.0, Cue.wave(.2 * i, i), 1e-9)
            assertTrue(Cue.wave(.6, i) in 0.01..0.99)
            assertEquals(1.0, Cue.wave(1.4, i), 1e-9)
            if (i > 0) {
                assertTrue(Cue.waveRadius(Cue.wave(.6, i - 1)) > Cue.waveRadius(Cue.wave(.6, i)))
            }
        }
        assertEquals(1.0, Cue.crystalRise(1.4), 0.0)
        assertEquals(0.0, Cue.helix(.5), 0.0)
        assertTrue(Cue.helix(1.4) > .5)
        assertEquals(1.0, Cue.totem(3.2), 0.0)
        assertEquals(0.0, Cue.totem(5.0), 0.0)
        assertEquals(0.0, Cue.helix(5.5), 0.0)
        assertEquals(1.0, Cue.crown(5.5), 0.0)
        assertEquals(1.0, Cue.crown(900.0), 0.0)
        for (i in 14..55) {
            val t = i * .1
            assertTrue(Cue.helix(t) + Cue.totem(t) + Cue.crown(t) > .45)
            assertTrue(Cue.totemHeight(t) in 6.0..18.0)
        }
    }

    @Test fun anOccludedOrbitalSignalEchoesOnTheNearSideWhileWalkingUsesTheAuthoredProp() {
        for (signal in Signals.primary) {
            val r = signal.body.radius
            val prop = signal.anchor * r
            val north = prop.unit()
            val eye = north * -(r + 35.0)
            val onFoot = Cue.origin(signal, prop + Vec.RIGHT, Vec.FORWARD, true, SurfaceAtlas.SPHERES)
            assertEquals(prop, onFoot)
            for (look in listOf(Vec.FORWARD, north, north * -1.0)) {
                val echo = Cue.origin(signal, eye, look, false, SurfaceAtlas.SPHERES)
                assertTrue((eye dot echo.unit()) > echo.length)
                assertTrue(echo.length > r)
                assertTrue(((eye - echo) cross echo.unit()).length > 6.0)
            }
            val clearEye = prop + north * 12.0 + (north cross Vec.RIGHT).unit() * 8.0
            assertEquals(prop, Cue.origin(signal, clearEye, Vec.FORWARD, false, SurfaceAtlas.SPHERES))
        }
    }

    @Test fun mostOfTheOnFootFigureAppearsAtComfortableElevationFromThreeMetres() {
        for (signal in Signals.primary) {
            val origin = signal.anchor * signal.body.radius
            val normal = origin.unit()
            val toward = (normal cross Vec.RIGHT).unit()
            val eye = origin - toward * 3.0
            val lead = Cue.skyLead(signal, origin, eye, toward, true)
            if (signal.body == Solar.well) {
                assertEquals(Vec.ZERO, lead)
                continue
            }
            assertEquals(.0, lead dot normal, 1e-8)
            val figure = origin + lead + normal * Cue.totemHeight(2.6)
            assertTrue(((figure - eye).unit() dot toward) > .75)
        }
    }

    @Test fun theSunsetScoreRetractsBehindTheSunAndLeavesSixSeparatedOrbitsAboveTheHorn() {
        val horn = Signals.station.anchor * Solar.station.radius + Cue.horn
        assertTrue(horn.y in .98..1.12)
        for (i in 0..5) {
            if (i > 0) assertTrue(Cue.track(i) - Cue.track(i - 1) > .1)
            for (angle in listOf(.0, 2.42, 4.85)) {
                assertEquals(Cue.track(i), Cue.planet(i, angle).length, 1e-9)
            }
        }
        assertTrue(Cue.sunset(1.1, 0) > Cue.sunset(1.1, 1))
        assertEquals(.0, Cue.sunset(8.0, 0), 0.0)
        assertEquals(.0, Cue.sunset(8.0, 1), 0.0)
        assertTrue(Cue.orrery(3.0) > Cue.orrery(8.0))
        assertTrue(Cue.orrery(100.0) > 0.0)
        val fan = LightMesh().apply { Forms.sunset(this) }
        assertTrue(fan.positions.all { it.length * .70 < 1.0 })
        val station = Vec(0.0, 0.0, -Solar.station.orbit)
        val limb = Solar.sun.radius / Solar.station.orbit
        assertTrue(fan.positions.count {
            val sight = (it * Solar.sun.radius - station).unit()
            hypot(sight.x, sight.y) > limb
        } > 100)
        for (t in listOf(.0, 8.0, 19.0, 37.9)) {
            val direction = SurfaceGeometry.rotation(Solar.station, t).rotate(Vec.FORWARD)
            assertEquals(1.0, direction dot Solar.station.at(t).center.unit(), 1e-9)
        }
    }

    @Test fun blueAndGoldPulsesLeaveTheScarfAndAnOrderedRingOfConstellations() {
        assertTrue(Cue.scarf(4.0) > Cue.scarf(8.0))
        assertTrue(Cue.scarf(8.0) > 0.0)
        assertEquals(Cue.scarf(8.0), Cue.scarf(90.0), 0.0)
        for (i in 0..2) {
            assertEquals(1.0, Cue.radioWave(8.0, i), 0.0)
            assertEquals(1.0, Cue.nightSky(8.0, i), 0.0)
            if (i > 0) {
                assertTrue(Cue.radioWave(2.5, i - 1) > Cue.radioWave(2.5, i))
                assertTrue(Cue.nightSky(2.5, i - 1) > Cue.nightSky(2.5, i))
            }
        }
        val belt = LightMesh().apply { Forms.scarf(this) }
        assertTrue(belt.positions.all { hypot(it.x, it.z) > 5.0 })
        for (d in listOf(Vec.RIGHT, Vec.FORWARD, Vec.RIGHT * -1.0, Vec.FORWARD * -1.0)) {
            assertTrue(belt.positions.any { (it dot d) > 7.0 })
        }
        val fountain = LightMesh().apply { Forms.sparks(this) }
        assertTrue(fountain.positions.all { hypot(it.x, it.z) > 2.6 })
    }

    @Test fun eachProceduralLayerIsDeterministicIndexedGeometryWithALimitedTriangleBudget() {
        val builders = listOf<(LightMesh) -> Unit>(
            Forms::crystal, Forms::wave, Forms::sparks, Forms::ribbon, Forms::pillar, Forms::crown,
            Forms::orrery, { Forms.planets(it, 0) }, { Forms.planets(it, 3) }, Forms::recordDust,
            Forms::sunset, Forms::scarf, Forms::radioDome, Forms::starChart, Forms::grass,
        )
        for (build in builders) {
            val mesh = LightMesh().also(build)
            assertEquals(mesh.positions, LightMesh().also(build).positions)
            assertTrue(mesh.indices.size / 3 in 1..2900)
            assertEquals(0, mesh.indices.size % 3)
            assertTrue(mesh.indices.all { it in mesh.positions.indices })
            assertEquals(mesh.positions.size, mesh.brightnessU.size)
            assertTrue(mesh.positions.all { it.length.isFinite() })
        }
    }
}
