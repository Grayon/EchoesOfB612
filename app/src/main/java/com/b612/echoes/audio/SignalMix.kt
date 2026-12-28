package com.b612.echoes.audio

import com.b612.echoes.model.Journal
import com.b612.echoes.model.Signals
import com.b612.echoes.model.StoryPhase
import com.b612.echoes.physics.Vec
import kotlin.math.abs
import kotlin.math.exp

/** Pure gain law, independent of Android and of the speaker implementation. */
object SignalMix {
    const val LOOP_MS = 16000L
    const val BEAT_SECONDS = 2.0 / 3.0 // tools/music/players.py: 90 BPM, 24 beats per loop
    fun entrance(index: Int) = index * 2 * BEAT_SECONDS
    const val ALIGNMENT = .80
    // Offline players are balanced as one ensemble. Keep headroom for cabin sounds.
    const val MUSIC_TRIM = .62f
    const val LANDMARK_SOLO_SECONDS = 7.0

    fun alignment(forward: Vec, toward: Vec) = (forward.unit() dot toward.unit()).coerceIn(0.0, 1.0)

    // Journal.playing includes free roam, when the album is allowed to solo again.
    fun audition(journal: Journal, auditionId: String?): String? = auditionId?.takeIf {
        journal.phase != StoryPhase.FINALE_SYMPHONY && it in journal.discovered && Signals.byId[it]?.hidden == false
    }

    /** Landmark 7s solo spotlight takes precedence over the panel album audition outside the finale. */
    fun activeAudition(
        journal: Journal,
        landmarkSoloId: String?,
        panelVisible: Boolean,
        panelAuditionId: String?,
    ): String? = audition(journal, landmarkSoloId ?: if (panelVisible) panelAuditionId else null)

    fun music(
        journal: Journal, bodyId: String, distance: Double, alignment: Double, auditionId: String?,
        station: Boolean = false,
    ): Double {
        if (journal.phase == StoryPhase.FINALE_SYMPHONY) return 1.0
        return music(bodyId in journal.discovered, journal.playing || station, distance, alignment,
            auditionId?.let { it == bodyId })
    }

    fun music(
        collected: Boolean, ensemble: Boolean, distance: Double, alignment: Double, audition: Boolean? = null,
    ) = when {
        audition != null -> if (audition && collected) 1.0 else 0.0
        ensemble -> 1.0
        collected -> if (distance < 60.0) .75 else .28
        alignment > ALIGNMENT -> .85
        else -> .05
    }

    fun ambience(surfaceDistance: Double): Double {
        val t = (1.0 - surfaceDistance / 45.0).coerceIn(0.0, 1.0)
        return t * t * (3 - 2 * t)
    }

    fun smoothingAlpha(dt: Double) = 1.0 - exp(-dt.coerceAtLeast(0.0) * 4.2)

    fun smooth(current: Double, target: Double, dt: Double) =
        current + (target - current) * smoothingAlpha(dt)

    /** Use circular distance so tracks on opposite sides of a loop seam stay in phase. */
    fun phaseOffset(cursor: Long, reference: Long) =
        Math.floorMod(cursor - reference + LOOP_MS / 2, LOOP_MS) - LOOP_MS / 2

    fun phaseError(a: Long, b: Long) = abs(phaseOffset(a, b))

    fun rate(offsetMs: Long, warmup: Boolean): Float {
        if (abs(offsetMs) <= (if (warmup) 4 else 8)) return 1f
        // Correct large decoder startup delays while muted. Once audible, limit
        // each correction to 0.6% and reject one-off position reports.
        val limit = if (warmup) .16 else .006
        val correction = offsetMs / (if (warmup) 600.0 else 1000.0)
        return (1.0 - correction.coerceIn(-limit, limit)).toFloat()
    }

    /** All stems start in one update, but device decoders need not start in one buffer.
     * Align while muted, then fade in together. Never restart a track at a loop seam. */
    class MusicClock(count: Int) {
        private val filters = List(count) { PhaseFilter() }
        private var stable = 0
        private var fadeAt: Double? = null
        val warmingUp get() = fadeAt == null
        var skewMs: Long? = null
            private set

        fun gain(seconds: Double): Double {
            val start = fadeAt ?: return 0.0
            return ((seconds - start) / 1.5).coerceIn(0.0, 1.0)
        }

        fun sample(cursor: List<Long>, seconds: Double): List<Float> {
            require(cursor.isNotEmpty() && cursor.size == filters.size)
            // A -1 from getCurrentPosition means the decoder has no timestamp.
            // Do not steer the other five clocks from a partial loop-boundary read.
            val complete = cursor.all { it >= 0 }
            skewMs = if (complete) cursor.maxOf { a -> cursor.maxOf { b -> phaseError(a, b) } } else null
            if (warmingUp) {
                stable = if ((skewMs ?: Long.MAX_VALUE) <= 16L) stable + 1 else 0
                // A missing timestamp must not silence the music indefinitely.
                if (stable >= 2 || seconds >= 4.0) {
                    fadeAt = maxOf(1.0, seconds)
                    resetFilters()
                    return List(cursor.size) { 1f }
                }
            }
            if (!complete) return List(cursor.size) { 1f }
            val reference = cursor.minBy { a -> cursor.sumOf { b -> phaseError(a, b) } }
            return cursor.mapIndexed { i, time ->
                filters[i].sample(phaseOffset(time, reference), warmingUp)
            }
        }

        fun resetFilters() {
            stable = 0
            filters.forEach { it.reset() }
        }
    }

    /** Ignore a single outlying decoder buffer once startup has settled. Each
     * input is a signed offset from the circular median, never an absolute cursor. */
    class PhaseFilter {
        private var previous = 0L
        private var older = 0L

        fun sample(offsetMs: Long, warmup: Boolean): Float {
            val median = offsetMs.coerceIn(minOf(previous, older), maxOf(previous, older))
            older = previous
            previous = offsetMs
            return rate(if (warmup) offsetMs else median, warmup)
        }

        fun reset() {
            previous = 0L
            older = 0L
        }
    }
}
