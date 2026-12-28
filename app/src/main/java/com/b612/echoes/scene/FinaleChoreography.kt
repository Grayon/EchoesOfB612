package com.b612.echoes.scene

import com.b612.echoes.audio.SignalMix
import com.b612.echoes.model.Signals
import com.b612.echoes.physics.Vec
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The first play and a free-roam replay share this exact clock, including the mixer entrances. */
internal object FinaleChoreography {
    const val LOTUS = 8.0
    const val WAVE = 18.0
    const val CROSSING = 20.0
    const val LAYERS = 5
    const val TAU = 2.0 * PI
    private const val BEAT = TAU / SignalMix.BEAT_SECONDS
    val cardPosition = Vec(0.0, -.445, -1.37)
    const val CARD_TILT = -.31
    const val CARD_HEIGHT = .32f

    fun ease(t: Double, start: Double, end: Double): Double {
        val u = ((t - start) / (end - start)).coerceIn(0.0, 1.0)
        return u * u * (3.0 - 2.0 * u)
    }

    fun pulse(t: Double, phase: Double = 0.0) = cos(t * BEAT - phase)

    fun ignition(t: Double, index: Int) =
        ease(t - SignalMix.entrance(index), 0.0, .54) * (1.0 - ease(t, WAVE, WAVE + 1.25))

    // The last bridge must join the Sun before the lotus opens. Withdraw the bridges in
    // sequence to keep the front of the canopy clear as the procession approaches.
    fun bridgeScale(t: Double, index: Int): Double {
        val age = t - SignalMix.entrance(index)
        return ease(age, .08, 1.17) * (1.0 - ease(t - index * .19, LOTUS, LOTUS + 1.28))
    }

    fun cometFraction(t: Double, index: Int): Double {
        val cycles = (t - SignalMix.entrance(index)).coerceAtLeast(0.0) / (2.0 * SignalMix.BEAT_SECONDS)
        return cycles - kotlin.math.floor(cycles)
    }

    /** Local +Y joins the separately compressed endpoints. The strand winds about a bowed spine. */
    fun braid(u: Double, strand: Double): Vec {
        val bow = sin(PI * u)
        val angle = TAU * 3.0 * u
        val spiral = .020 * bow * strand
        return Vec(.225 * bow + spiral * cos(angle), u, .047 * sin(TAU * u) + spiral * sin(angle))
    }

    fun petal(t: Double, index: Int): Double {
        val delay = index * .38
        return ease(t - delay, LOTUS, LOTUS + 2.4) * (1.0 - ease(t + delay, 21.5, Signals.DURATION))
    }

    fun petalSpeed(index: Int) = (if (index % 2 == 0) 1.0 else -1.0) * (.13 + .022 * index)

    fun procession(t: Double, index: Int) =
        ease(t - index * 1.32, LOTUS + .28, LOTUS + 1.68) * (1.0 - ease(t + index * .28, 17.5, 19.75))

    // A gap straddles -Z. Never steer a memory over the centre of the mandala.
    fun azimuth(t: Double, index: Int): Double {
        val sector = when (index) {
            0 -> 1
            1 -> -1
            2 -> 3
            3 -> -3
            else -> 5
        }
        return sector * PI / 5.0 + .22 * sin((t - 12.0) * .24)
    }

    fun memoryPosition(t: Double, index: Int, azimuth: Double): Vec {
        val r = 7.5 + index * 3.4 + .76 * sin(.54 * t + index)
        return Vec(sin(azimuth) * r, r * (.14 + .15 * sin(.61 * t + 1.8 * index)), -cos(azimuth) * r)
    }

    /** The front touches the cabin at 20 s regardless of the current observer distance.
     *  900 m covers both sides of the compressed render volume (each <415 m). */
    fun waveRadius(t: Double, sunRadius: Double, sunDistance: Double): Double {
        val origin = sunRadius * .94
        val approach = (sunDistance - origin) / (CROSSING - WAVE)
        val departure = (900.0 - sunDistance) / 4.0
        // A common harmonic-mean tangent makes both cubic spans monotone,
        // including a close fly-by with only a few metres before contact.
        val speed = 2.0 * approach * departure / (approach + departure)
        return if (t <= CROSSING) {
            val f = ((t - WAVE) / (CROSSING - WAVE)).coerceIn(0.0, 1.0)
            origin + (sunDistance - origin) * f * f * (3.0 - 2.0 * f) -
                (CROSSING - WAVE) * speed * f * f * (1.0 - f)
        } else {
            val f = ((t - CROSSING) / 4.0).coerceIn(0.0, 1.0)
            sunDistance + (900.0 - sunDistance) * f * f * (3.0 - 2.0 * f) +
                4.0 * speed * f * (1.0 - f) * (1.0 - f)
        }
    }

    /** Constant-output lamp. Ease it inside the short falloff radius then out again.
     *  Only centimetres of movement on the beat, no colour/intensity writes or strobe. */
    fun rimPosition(t: Double): Vec {
        val rise = ease(t, LOTUS - 1.0, LOTUS + 2.0) * (1.0 - ease(t, 21.0, Signals.DURATION))
        return Vec(.55 * sin(.65 * t), 3.9 - rise * (3.14 + .032 * pulse(t)), -.88)
    }
}
