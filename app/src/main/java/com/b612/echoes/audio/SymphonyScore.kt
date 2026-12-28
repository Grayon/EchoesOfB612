package com.b612.echoes.audio

import com.b612.echoes.model.Journal
import com.b612.echoes.model.Signal
import com.b612.echoes.model.Signals
import com.b612.echoes.physics.Vec
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Each cue has its own preloaded, non-looping OBJECT source. No sample scheduling on the UI. */
internal enum class ObjectCue(val duration: Double, val trim: Double) {
    AWAKEN(3.5, .42), SUNSET(8.0, .38), SHORTWAVE(8.0, .36),
}

/** A journal event is consumed once, even across pause/resume or UI recomposition.
 * A replay has its own concert clock, independent of the saved FREE_ROAM journal. */
internal class SymphonyScore {
    private var lastId: String? = null
    private var lastTime = Double.NEGATIVE_INFINITY
    private var previousConcert = -1.0
    var signal: Signal? = null
        private set
    var age = 0.0
        private set
    var concert = -1.0
        private set
    var cue: ObjectCue? = null
        private set
    var cueAge = 0.0
        private set
    var trigger = false
        private set

    fun update(journal: Journal, seconds: Double, finaleElapsed: Double?) {
        concert = finaleElapsed ?: -1.0
        trigger = false
        if (concert >= 0.0) {
            signal = null
            // One final cascade as the wave leaves the solar petals.
            cueAge = concert - 18.0
            cue = if (cueAge >= 0.0 && cueAge < ObjectCue.AWAKEN.duration) ObjectCue.AWAKEN else null
            trigger = cue != null && previousConcert < 18.0 && cueAge < .5
        } else {
            age = seconds - journal.acquiredAt
            signal = if (age >= 0.0 && age < 8.0 && journal.latest != null && journal.latest in journal.discovered) {
                Signals.byId[journal.latest]
            } else null
            val effect = when (signal) {
                null -> null
                Signals.station -> ObjectCue.SUNSET
                Signals.shadow -> ObjectCue.SHORTWAVE
                else -> ObjectCue.AWAKEN
            }
            cueAge = age
            cue = effect?.takeIf { age < it.duration }
            trigger = cue != null && age < .5 &&
                (journal.latest != lastId || journal.acquiredAt != lastTime)
        }
        previousConcert = concert
        lastTime = journal.acquiredAt
        lastId = journal.latest
    }

    val surround: Boolean get() = concert >= 0.0 || signal == Signals.station

    /** Preserve the seven-second instrument solo. The first pluck receives an extra +3 dB,
     * falling back to the normal trim before audition priority ends. */
    fun gain(i: Int, ordinary: Double): Double = when {
        concert >= 0.0 -> finaleGain(i, concert)
        signal == Signals.station -> .72 + .28 * smooth(0.0, 1.6, age)
        signal == Signals.shadow -> ordinary * (.34 + .66 * smooth(4.3, 8.0, age))
        signal != null && age < SignalMix.LANDMARK_SOLO_SECONDS ->
            if (signal == Signals.primary[i]) 1.0 + .4 * (1.0 - smooth(.7, 4.5, age)) else 0.0
        else -> ordinary
    }

    /** Reduce nearby plasma / cave noise while a melody blooms. */
    val ambienceScale: Double get() = when {
        concert >= 0.0 -> .13
        signal != null -> .20 + .80 * smooth(4.0, 8.0, age)
        else -> 1.0
    }

    fun cuePosition(landmark: Vec): Vec {
        val direction = if (landmark.length < .01) Vec.FORWARD else landmark.unit()
        if (concert >= 0.0) return direction * 2.0 + Vec.UP * (.55 + .3 * cueAge)
        val lift = when (cue) {
            ObjectCue.AWAKEN -> 1.4 * smooth(0.0, 1.4, cueAge)
            ObjectCue.SHORTWAVE -> .46 * sin(PI * .75 * cueAge)
            else -> .42 * smooth(0.0, 1.0, cueAge)
        }
        return direction * 2.0 + Vec.UP * lift
    }

    companion object {
        private fun smooth(begin: Double, end: Double, t: Double): Double {
            val u = ((t - begin) / (end - begin)).coerceIn(0.0, 1.0)
            return u * u * (3.0 - 2.0 * u)
        }

        fun finaleGain(index: Int, t: Double): Double {
            val entry = SignalMix.entrance(index)
            val onset = smooth(entry, entry + .44, t)
            val accent = .16 * (1.0 - smooth(entry + .44, entry + 1.3, t))
            val chorus = smooth(8.0, 18.0, t)
            val pulse = .018 * cos(t * 2.0 * PI / SignalMix.BEAT_SECONDS)
            val crest = smooth(18.0, 20.0, t)
            val release = smooth(20.0, 23.0, t)
            val returnToRoam = smooth(23.0, Signals.DURATION, t)
            val body = .68 + .22 * chorus + .1 * crest + pulse - .27 * release
            return (onset * (body + accent) * (1.0 - returnToRoam) + returnToRoam).coerceIn(0.0, 1.0)
        }

        /** The six emitters open out from the horizon, lift in alternating tiers, then
         * pass over the listener and settle back to their original free-roam azimuths. */
        fun concertPosition(i: Int, t: Double): Vec {
            val open = smooth(0.0, 8.0, t)
            val orbit = smooth(8.0, 18.0, t) - smooth(18.0, 25.0, t)
            val wave = smooth(18.0, 20.0, t) - smooth(20.0, 24.5, t)
            val angle = i * PI / 3 + .78 * orbit
            val base = if (i % 2 == 0) .15 else -.1
            val height = base + orbit * (.24 + .36 * sin(i * PI / 3 + .54 * t)) + .62 * wave
            val radius = (1.9 + .6 * open - .65 * wave) / kotlin.math.sqrt(1.0 + height * height)
            return Vec(sin(angle) * radius, height * radius, -cos(angle) * radius)
        }
    }
}
