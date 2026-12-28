package com.b612.echoes

import com.b612.echoes.audio.SignalMix
import com.b612.echoes.model.Signals
import com.b612.echoes.physics.Vec
import com.b612.echoes.scene.FinaleChoreography as Score
import com.b612.echoes.scene.FinaleGeometry
import com.b612.echoes.scene.LightMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

class FinaleChoreographyTest {
    @Test fun eachVoiceReachesTheSunBeforeTheLotusStarts() {
        assertEquals(8.0, Score.LOTUS, 0.0)
        assertEquals(18.0, Score.WAVE, 0.0)
        assertEquals(25.0, Signals.DURATION, 0.0)
        for (i in Signals.primary.indices) {
            val entrance = SignalMix.entrance(i)
            assertEquals(4.0 * i / 3, entrance, 1e-10)
            assertEquals(0.0, Score.ignition(entrance, i), 0.0)
            assertEquals(1.0, Score.ignition(entrance + .65, i), 0.0)
            assertEquals(1.0, Score.bridgeScale(Score.LOTUS, i), 0.0)
            assertEquals(0.0, Score.bridgeScale(11.0, i), 0.0)
            assertEquals(0.0, Score.ignition(20.0, i), 0.0)
            for (step in 0..10) {
                val t = entrance + step * .11
                assertEquals(step * .11 * .75, Score.cometFraction(t, i), 1e-10)
            }
        }
    }

    @Test fun curvedBridgesShareTheirEndpointsAndWindAroundOneAnother() {
        for (strand in listOf(-1.0, 1.0)) {
            assertEquals(0.0, Score.braid(.0, strand).length, 1e-10)
            assertEquals(0.0, (Score.braid(1.0, strand) - Vec.UP).length, 1e-10)
            assertTrue(Score.braid(.5, strand).x > .19)
            assertTrue(Score.braid(.25, strand).z > .02)
        }
        val first = Score.braid(.33, 1.0) - Score.braid(.33, -1.0)
        val next = Score.braid(.5, 1.0) - Score.braid(.5, -1.0)
        assertTrue((first dot next) < .0)
    }

    @Test fun theLotusBreathesInCounterRotationWhileMemoriesStayOffTheCentreline() {
        assertTrue(Score.LAYERS >= 5)
        for (i in 0 until Score.LAYERS) {
            assertEquals(0.0, Score.petal(8.0, i), 0.0)
            assertEquals(1.0, Score.petal(13.0, i), 0.0)
            assertEquals(0.0, Score.petal(25.0, i), 0.0)
            if (i > 0) assertTrue(Score.petalSpeed(i - 1) * Score.petalSpeed(i) < 0.0)
        }
        assertEquals(Score.pulse(12.0), Score.pulse(12.0 + SignalMix.BEAT_SECONDS), 1e-9)
        for (i in 0..4) {
            assertEquals(0.0, Score.procession(8.0, i), 0.0)
            assertEquals(1.0, Score.procession(15.0, i), 0.0)
            assertEquals(0.0, Score.procession(20.0, i), 0.0)
            for (frame in 80..200) {
                val t = frame * .1
                val p = Score.memoryPosition(t, i, Score.azimuth(t, i))
                assertTrue(p.length in 4.0..45.0)
                assertTrue((p.unit() dot Vec.FORWARD) < cos(.39))
            }
        }
        assertTrue(Score.rimPosition(7.0).length > 3.0)
        assertTrue(Score.rimPosition(12.0).length in 1.0..2.0)
        assertTrue(Score.rimPosition(25.0).length > 3.0)
    }

    @Test fun waveStartsAtTheSunCrossesEveryPilotThenSweepsTheWholeCompressedSky() {
        for (distance in listOf(185.0, 232.0, 266.0, 414.0)) {
            val r = if (distance <= 300) 180.0 else 52.0
            var previous = Score.waveRadius(18.0, r, distance)
            assertTrue(previous < r)
            for (frame in 1..600) {
                val current = Score.waveRadius(18.0 + .01 * frame, r, distance)
                assertTrue(current >= previous)
                previous = current
            }
            assertTrue(previous > 2 * distance)
            assertEquals(distance, Score.waveRadius(Score.CROSSING, r, distance), 1e-10)
            val dt = 1e-5
            val incoming = (distance - Score.waveRadius(Score.CROSSING - dt, r, distance)) / dt
            val outgoing = (Score.waveRadius(Score.CROSSING + dt, r, distance) - distance) / dt
            assertEquals(incoming, outgoing, .01)
        }
    }

    @Test fun plaqueSitsBelowTheViewAndAboveTheOled() {
        val p = Score.cardPosition
        for (sign in listOf(-1, 1)) {
            val dy = Score.CARD_HEIGHT.toDouble() * .5 * sign
            val pitch = atan2(p.y + dy * cos(Score.CARD_TILT), -p.z - dy * sin(Score.CARD_TILT))
            assertTrue(pitch * 180 / PI in -25.5..-11.0)
        }
    }

    @Test fun bakedLayersHaveBoundedIndicesFiniteVerticesAndRealDepth() {
        fun checkLayer(mesh: LightMesh) {
            assertTrue(mesh.indices.size / 3 in 1..6500)
            assertEquals(0, mesh.indices.size % 3)
            assertTrue(mesh.indices.all { it in mesh.positions.indices })
            assertTrue(mesh.positions.all { it.length.isFinite() })
            assertTrue(mesh.positions.maxOf { it.z } - mesh.positions.minOf { it.z } > .05)
        }
        checkLayer(LightMesh().also(FinaleGeometry::bridge))
        checkLayer(LightMesh().also(FinaleGeometry::planet))
        checkLayer(LightMesh().also(FinaleGeometry::comet))
        checkLayer(LightMesh().also(FinaleGeometry::corona))
        repeat(Score.LAYERS) { i -> checkLayer(LightMesh().also { FinaleGeometry.lotus(it, i) }) }
        val wave = LightMesh().also(FinaleGeometry::wave)
        checkLayer(wave)
        assertTrue(wave.positions.all { abs(it.length - 1.0) < .015 })
        repeat(2) { i ->
            val layer = LightMesh().also { FinaleGeometry.aurora(it, i) }
            checkLayer(layer)
            assertTrue(layer.positions.all { it.length in 4.0..45.0 })
        }
    }
}
