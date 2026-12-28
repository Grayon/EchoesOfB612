package com.b612.echoes.scene

import com.b612.echoes.audio.SignalMix
import com.b612.echoes.model.Journal
import com.b612.echoes.model.Signal
import com.b612.echoes.model.Signals
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.SurfaceAtlas
import com.b612.echoes.physics.Vec
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/** Timings use simulation seconds. The journal survives changes of proximity, ship mode and focus. */
internal object CelebrationTimeline {
    const val AWAKENING = 5.5
    const val ENCORE = 8.0
    const val WAVE_COUNT = 3
    const val BEAT = 2.0 * PI / SignalMix.BEAT_SECONDS
    private const val TURN = 2 * PI

    fun active(journal: Journal, time: Double): Boolean {
        val signal = Signals.byId[journal.latest] ?: return false
        val t = time - journal.acquiredAt
        return signal.id in journal.discovered && t >= 0 && t < (if (signal.hidden) ENCORE else AWAKENING)
    }

    fun smooth(start: Double, end: Double, time: Double): Double {
        val t = ((time - start) / (end - start)).coerceIn(0.0, 1.0)
        return t * t * (3 - 2 * t)
    }

    fun envelope(t: Double, start: Double, open: Double, fall: Double, end: Double) =
        smooth(start, open, t) * (1.0 - smooth(fall, end, t))

    fun wave(t: Double, layer: Int) = ((t - layer * .21) / .98).coerceIn(0.0, 1.0)
    fun waveRadius(phase: Double) = .24 + 8.3 * phase * (2.0 - phase)
    fun crystalRise(t: Double) = smooth(0.0, 1.22, t)
    fun helix(t: Double) = envelope(t, .5, 1.98, 4.25, AWAKENING)
    fun totem(t: Double) = envelope(t, .9, 2.12, 4.0, 5.0)
    fun totemHeight(t: Double) = 6.0 + 3.2 * smooth(.9, 4.85, t)
    fun crown(t: Double) = smooth(3.8, AWAKENING, t)
    fun radioWave(t: Double, layer: Int) = ((t - .8 * layer) / 4.1).coerceIn(0.0, 1.0)
    fun nightSky(t: Double, layer: Int) = smooth(.75 + layer * 1.28, 2.25 + layer * 1.28, t)
    fun scarf(t: Double) = smooth(0.0, 1.8, t) * (1.0 - .62 * smooth(5.2, ENCORE, t))
    fun sunset(t: Double, layer: Int) = envelope(t, .6 + layer * .42, 2.9 + layer * .42, 5.0, ENCORE)
    fun orrery(t: Double) = smooth(0.0, 1.45, t) * (1.0 - .38 * smooth(5.5, ENCORE, t))

    // Local metres from Signals.station.anchor to the flared mouth in tools/worlds/station_sun.py.
    val horn = Vec(.018, .066, .207)
    fun track(index: Int) = .17 + .105 * index
    fun planet(index: Int, angle: Double): Vec {
        val a = angle + TURN * index * .381966
        return Vec(cos(a), 0.0, sin(a)) * track(index)
    }

    /** Lean the upper end of the ribbon into the sky beyond the prop. From three metres away,
     * lifting strictly vertically would put most of the figure above a comfortable field of view.
     * The buried well has a narrow shaft and keeps its light on the shaft axis. */
    fun skyLead(signal: Signal, origin: Vec, eye: Vec, forward: Vec, onFoot: Boolean): Vec {
        if (!onFoot || signal.body == Solar.well) return Vec.ZERO
        val up = origin.unit()
        val delta = origin - eye
        val planar = delta - up * (delta dot up)
        val direction = if (planar.length > .35) planar.unit() else (forward - up * (forward dot up)).unit()
        return direction * (14.6 - planar.length).coerceIn(0.0, 14.6) + (direction cross up) * 7.9
    }

    /** A remote collection can originate on the far side. Sample a near-side echo once on
     * acquisition, in body-local metres. It spins with the planet even as the ship turns away.
     * The permanent crown always marks the real prop. */
    fun origin(
        signal: Signal, eye: Vec, forward: Vec, onFoot: Boolean, terrain: SurfaceAtlas,
    ): Vec {
        val body = signal.body
        val prop = signal.anchor * body.radius
        if (onFoot) return prop
        val normal = prop.unit()
        val projection = eye dot normal
        if (projection > prop.length && (eye - normal * projection).length > 6.0) return prop
        val up = eye.unit()
        val side = forward - up * (forward dot up)
        val tangent = when {
            side.length > 1e-5 -> side.unit()
            kotlin.math.abs(up.x) < .8 -> (up cross Vec.RIGHT).unit()
            else -> (up cross Vec.UP).unit()
        }
        val horizon = acos((body.radius / eye.length.coerceAtLeast(body.radius)).coerceIn(0.0, 1.0))
        val angle = (.8 * horizon).coerceIn(.12, .48)
        val outward = up * cos(angle) + tangent * sin(angle)
        return outward * (terrain.radius(body, outward) + .85)
    }
}
