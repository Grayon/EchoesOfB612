package com.b612.echoes.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.b612.echoes.R
import com.b612.echoes.model.GamePhase

/**
 * Lightweight, emulator-safe sound cue layer driven by state transitions and thruster output.
 */
internal class CockpitAudio(context: Context) {
    @Volatile private var pool: SoundPool? = runCatching {
        SoundPool.Builder()
            .setMaxStreams(5)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
    }.getOrNull()

    private val loaded = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    init {
        pool?.setOnLoadCompleteListener { owner, sampleId, status ->
            if (owner === pool && status == 0) loaded += sampleId
        }
    }
    private val gearId = load(context, R.raw.sfx_landing_gear)
    private val beamId = load(context, R.raw.sfx_tractor_beam_loop)
    private val hatchId = load(context, R.raw.sfx_hatch_open)
    private val chimeId = load(context, R.raw.sfx_chime)
    private val thrusterId = load(context, R.raw.sfx_thruster_loop)
    private val retroId = load(context, R.raw.sfx_retro_pulse)

    /** A stream ID and its last successful parameters have the same lifetime. */
    private class Loop {
        private var id = 0
        private var volume = Float.NaN
        private var rate = Float.NaN

        fun invalidate() {
            volume = Float.NaN
            rate = Float.NaN
        }

        fun update(pool: SoundPool, sample: Int, level: Float, speed: Float) {
            if (id != 0 && level == volume && speed == rate) return
            try {
                if (id == 0) {
                    id = pool.play(sample, level, level, 1, -1, speed)
                    if (id == 0) return invalidate()
                } else {
                    if (level != volume) pool.setVolume(id, level, level)
                    if (speed != rate) pool.setRate(id, speed)
                }
                volume = level
                rate = speed
            } catch (_: Exception) {
                invalidate()
            }
        }

        fun stop(pool: SoundPool) {
            if (id == 0) return
            invalidate()
            // Retain the ID on failure so the next update or close can retry.
            runCatching {
                pool.stop(id)
                id = 0
            }
        }
    }

    private val thruster = Loop()
    private val beam = Loop()
    private var lastPhase: GamePhase? = null
    private var lastHatchOpen = true
    private var lastBraking = false
    private var matched = false
    private var handEngaged = false

    fun touchdown(speed: Double) {
        playOnce(gearId, (.18 + .05 * speed).coerceAtMost(.8).toFloat())
    }

    fun chime() = playOnce(chimeId, .45f)

    fun gesture(engaged: Boolean) {
        if (engaged != handEngaged) playOnce(retroId, if (engaged) .09f else .045f)
        handEngaged = engaged
    }

    private fun load(context: Context, resId: Int): Int =
        runCatching { pool?.load(context, resId, 1) ?: 0 }.getOrDefault(0)

    fun update(phase: GamePhase, hatchOpen: Double, thrustMagnitude: Double, braking: Boolean, velocityMatched: Boolean) {
        val sp = pool ?: return
        val prev = lastPhase
        lastPhase = phase

        // Subtle chime when tractor-beam boarding settles straight into the pilot seat.
        if (prev == GamePhase.BOARDING_BEAM && phase == GamePhase.LANDED_IDLE) {
            playOnce(chimeId, 0.35f)
        }

        // Pressurized hatch cue when sliding doors cross midpoint.
        val isOpen = hatchOpen > 0.5
        if (prev != null && isOpen != lastHatchOpen) {
            playOnce(hatchId, 0.42f)
        }
        lastHatchOpen = isOpen

        // Tractor beam hum during boarding or disembarking.
        val beamActive = phase == GamePhase.BOARDING_BEAM || phase == GamePhase.DISEMBARKING
        if (beamActive && beamId in loaded) beam.update(sp, beamId, .28f, 1f)
        else beam.stop(sp)

        // Retro pulse when engaging match-velocity brake.
        if (braking && !lastBraking) {
            playOnce(retroId, 0.38f)
        }
        lastBraking = braking
        if (velocityMatched && !matched) playOnce(chimeId, 0.27f)
        matched = velocityMatched

        // Continuous thruster airflow rumble modulated by thrust level.
        val activeThrust = if (phase == GamePhase.COCKPIT_FLIGHT) thrustMagnitude.coerceIn(0.0, 1.0) else 0.0
        if (activeThrust > 0.06 && thrusterId in loaded) {
            val vol = (0.08 + 0.38 * activeThrust).toFloat()
            val rate = (0.85 + 0.35 * activeThrust).toFloat()
            thruster.update(sp, thrusterId, vol, rate)
        } else thruster.stop(sp)
    }

    private fun playOnce(id: Int, volume: Float) {
        if (id != 0 && id in loaded) {
            runCatching { pool?.play(id, volume, volume, 1, 0, 1f) }
        }
    }

    fun pause() {
        val sp = pool ?: return
        runCatching { sp.autoPause() }.onFailure {
            thruster.stop(sp)
            beam.stop(sp)
        }
    }

    fun resume() {
        val sp = pool ?: return
        thruster.invalidate()
        beam.invalidate()
        runCatching { sp.autoResume() }.onFailure {
            thruster.stop(sp)
            beam.stop(sp)
        }
    }

    fun close() {
        val sp = pool ?: return
        pool = null
        try {
            runCatching { sp.setOnLoadCompleteListener(null) }
            thruster.stop(sp)
            beam.stop(sp)
        } finally {
            runCatching { sp.release() }
            loaded.clear()
        }
    }
}
