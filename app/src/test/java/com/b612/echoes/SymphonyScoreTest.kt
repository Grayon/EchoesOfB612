package com.b612.echoes

import com.b612.echoes.audio.ObjectCue
import com.b612.echoes.audio.SignalMix
import com.b612.echoes.audio.SymphonyScore
import com.b612.echoes.audio.WavPcmReader
import com.b612.echoes.model.Journal
import com.b612.echoes.model.Signal
import com.b612.echoes.model.Signals
import com.b612.echoes.model.StoryPhase
import com.b612.echoes.physics.Vec
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class SymphonyScoreTest {
    private fun discovery(signal: Signal) =
        Journal(setOf(signal.id), latest = signal.id, acquiredAt = 10.0)

    @Test fun eachNewInstrumentReceivesExactlyOneCascadeAndATemporarySpotlight() {
        val score = SymphonyScore()
        for ((i, signal) in Signals.primary.withIndex()) {
            val journal = discovery(signal)
            score.update(journal, 10.01, null)
            assertTrue(score.trigger)
            assertEquals(ObjectCue.AWAKEN, score.cue)
            assertTrue(score.gain(i, .28) > 1.0)
            assertEquals(0.0, score.gain((i + 1) % 6, .75), 0.0)
            val before = score.cuePosition(Vec.RIGHT)
            repeat(4) {
                score.update(journal.copy(), 10.01, null)
                assertFalse(score.trigger)
            }
            score.update(journal, 11.4, null)
            val after = score.cuePosition(Vec.RIGHT)
            assertTrue(after.y > before.y && after.x > 0.0)
            score.update(journal, 14.0, null)
            assertNull(score.cue)
            assertTrue(score.gain(i, .28) >= 1.0)
            score.update(journal, 17.0, null)
            assertEquals(.28, score.gain(i, .28), 0.0)
            score.update(journal.copy(acquiredAt = 21.0), 21.0, null)
            assertTrue(score.trigger)
        }
    }

    @Test fun secretsHaveDistinctEightSecondResponsesAndOldProgressIsSilent() {
        val score = SymphonyScore()
        for ((signal, cue) in listOf(Signals.station to ObjectCue.SUNSET, Signals.shadow to ObjectCue.SHORTWAVE)) {
            val journal = discovery(signal)
            score.update(journal, 10.0, null)
            assertEquals(cue, score.cue)
            assertTrue(score.trigger)
            score.update(journal, 12.0, null)
            assertFalse(score.trigger)
            assertEquals(signal == Signals.station, score.surround)
            for (i in 0..5) {
                if (signal == Signals.station) assertEquals(1.0, score.gain(i, 0.0), 1e-9)
                else assertTrue(score.gain(i, .75) < .4)
            }
            score.update(journal, 17.99, null)
            assertEquals(cue, score.cue)
            score.update(journal, 18.0, null)
            assertNull(score.cue)
            assertEquals(.75, score.gain(0, .75), 0.0)
            val restored = SymphonyScore()
            restored.update(journal.copy(latest = null, acquiredAt = -10.0), 0.0, null)
            assertFalse(restored.trigger)
            assertNull(restored.signal)
            restored.update(journal.copy(discovered = emptySet()), 10.0, null)
            assertFalse(restored.trigger)
        }
    }

    @Test fun twelveBeatOpeningAndCrescendoEndAtFreeRoamTrimWithoutGainJumps() {
        assertEquals(8.0, SignalMix.entrance(6), 1e-9)
        assertEquals(SignalMix.LOOP_MS.toDouble(), 24 * SignalMix.BEAT_SECONDS * 1000, 1e-9)
        for (i in 0..5) {
            val at = SignalMix.entrance(i)
            assertEquals(0.0, SymphonyScore.finaleGain(i, at), 1e-9)
            assertTrue(SymphonyScore.finaleGain(i, at + .5) > .8)
            assertTrue(SymphonyScore.finaleGain(i, 16.0) > SymphonyScore.finaleGain(i, 8.0))
            assertTrue(SymphonyScore.finaleGain(i, 20.0) > SymphonyScore.finaleGain(i, 16.0))
            assertEquals(1.0, SymphonyScore.finaleGain(i, 25.0), 1e-9)
            var previous = 0.0
            for (frame in 0..2250) {
                val seconds = frame / 90.0
                val gain = SymphonyScore.finaleGain(i, seconds)
                assertTrue(gain in 0.0..1.0 && abs(gain - previous) < .04)
                previous = gain
                val point = SymphonyScore.concertPosition(i, seconds)
                assertTrue(point.length in 1.8..2.6)
            }
            val crest = SymphonyScore.concertPosition(i, 20.0)
            val end = SymphonyScore.concertPosition(i, 25.0)
            assertTrue(crest.y > end.y)
            assertTrue(crest.length < end.length)
        }
    }

    @Test fun firstConcertAndReplayShareTheWaveCueWithoutDuplicatingItOnResume() {
        val score = SymphonyScore()
        for (phase in listOf(StoryPhase.FINALE_SYMPHONY, StoryPhase.FREE_ROAM)) {
            val journal = Journal(Signals.primary.map { it.id }.toSet(), phase)
            var calls = 0
            for (frame in 0..2250) {
                val elapsed = frame / 90.0
                score.update(journal, 42.0 + elapsed, elapsed)
                assertTrue(score.surround)
                if (score.trigger) {
                    calls++
                    assertEquals(18.0, elapsed, .001)
                    assertEquals(ObjectCue.AWAKEN, score.cue)
                    score.update(journal, 42.0 + elapsed, elapsed)
                    assertFalse(score.trigger)
                }
            }
            assertEquals(1, calls)
            score.update(journal.copy(phase = StoryPhase.FREE_ROAM), 68.0, null)
            assertEquals(1.0, score.gain(2, 1.0), 0.0)
            assertNull(score.cue)
        }
    }

    @Test fun monoObjectCuesHaveSilentEdgesAndHeadroomOverAnyAlignedEnsemble() {
        fun pcm(name: String) = WavPcmReader.read(File("src/main/res/raw/$name.wav").inputStream()).let {
            assertEquals(44100, it.sampleRate)
            assertEquals(1, it.channels)
            assertEquals(16, it.bitsPerSample)
            ByteBuffer.wrap(it.pcmBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        }
        val sum = IntArray(44100 * 16)
        for (signal in Signals.primary) {
            val stem = pcm("stem_${signal.id.substringAfter('_')}")
            for (i in sum.indices) sum[i] += abs(stem[i].toInt())
        }
        val bound = sum.max() * SignalMix.MUSIC_TRIM / 32768.0
        for (cue in ObjectCue.entries) {
            val data = pcm("sfx_${cue.name.lowercase()}")
            assertEquals((44100 * cue.duration).toInt(), data.limit())
            assertEquals(0, data[0].toInt())
            assertEquals(0, data[data.limit() - 1].toInt())
            var peak = 0
            for (i in 0 until data.limit()) peak = maxOf(peak, abs(data[i].toInt()))
            assertTrue(peak in 19000..20000)
            assertTrue(bound + peak * cue.trim / 32768.0 < .86)
        }
    }
}
