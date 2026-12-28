package com.b612.echoes.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.b612.echoes.R
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.GameState
import com.b612.echoes.physics.Vec
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow

/** Surface contact material for organic on-foot exploration footsteps. */
enum class FootstepMaterial { SAND, ROCK }

/**
 * Physical propulsion, attitude-control, surface-locomotion, and UI telemetry sampled once per frame.
 * All vectors are expressed in the spacecraft body frame (+X right, +Y up, -Z forward).
 */
data class PropulsionAudioInput(
    val phase: GamePhase,
    val landedBodyId: String? = null,
    val hatchOpen: Double = 0.0,
    val thrustVector: Vec = Vec.ZERO,
    val angularVelocity: Vec = Vec.ZERO,
    val prevAngularVelocity: Vec? = null,
    val steeringInput: Vec = Vec.ZERO, // (pitch, yaw, roll) requested torque
    val braking: Boolean = false,
    val velocityMatched: Boolean = false,
    val onFootDistanceMoved: Double = 0.0,
    val onFootJumping: Boolean = false,
    val blinkEnded: Boolean = false,
    val palmMenuVisible: Boolean = false,
    val dt: Double = 1.0 / 60.0,
    val automaticFlight: Boolean = false,
)

/**
 * Pure, JVM-testable output of one physics-to-audio evaluation frame.
 */
data class PropulsionAudioState(
    val mainThrusterVolume: Float = 0f,
    val mainThrusterRate: Float = CockpitAudioModel.MAIN_RATE_MIN,
    val rcsVolume: Float = 0f,
    val rcsLeftVolume: Float = 0f,
    val rcsRightVolume: Float = 0f,
    val rcsPan: Float = 0f, // [-1..+1]: -1 = port/left, +1 = starboard/right
    val rcsRate: Float = 1f,
    val rcsValveClick: Boolean = false,
    val retroTriggered: Boolean = false,
    val velocityMatchChime: Boolean = false,
    val boardingChime: Boolean = false,
    val hatchTriggered: Boolean = false,
    val tractorBeamActive: Boolean = false,
    val footstepMaterial: FootstepMaterial? = null,
    val footstepVolume: Float = 0f,
    val footstepRate: Float = 1f,
    val uiTickTriggered: Boolean = false,
)

/**
 * Pure-Kotlin physical mixing model converting spacecraft thrust, true angular acceleration,
 * surface walking distance, and UI edges into stereo/spatialized cue levels.
 *
 * Hard invariant: main engine, RCS nitrogen jets, and retro-brake pulses are strictly silenced
 * outside [GamePhase.COCKPIT_FLIGHT].
 */
class CockpitAudioModel {
    private var lastPhase: GamePhase? = null
    private var lastHatchOpen = true
    private var lastBraking = false
    private var lastVelocityMatched = false
    private var lastPalmMenuVisible = false

    private var mainEnvelope = 0.0
    private var rcsEnvelope = 0.0
    private var rcsPan = 0.0
    private var wasRcsEngaged = false
    private var rcsClickCooldown = 0.0
    private var lastAngularVelocity: Vec? = null

    private var walkedDistance = 0.0
    private var stepCounter = 0

    fun reset() {
        lastPhase = null
        lastHatchOpen = true
        lastBraking = false
        lastVelocityMatched = false
        lastPalmMenuVisible = false
        mainEnvelope = 0.0
        rcsEnvelope = 0.0
        rcsPan = 0.0
        wasRcsEngaged = false
        rcsClickCooldown = 0.0
        lastAngularVelocity = null
        walkedDistance = 0.0
        stepCounter = 0
    }

    fun step(input: PropulsionAudioInput): PropulsionAudioState {
        val safeDt = if (input.dt.isFinite() && input.dt > 0.0) input.dt.coerceAtMost(0.1) else 0.0
        val phase = input.phase
        val prevPhase = lastPhase
        lastPhase = phase

        val boardingChime = prevPhase == GamePhase.BOARDING_BEAM && phase == GamePhase.LANDED_IDLE

        val isHatchOpen = input.hatchOpen > 0.5
        val hatchTriggered = prevPhase != null && isHatchOpen != lastHatchOpen
        lastHatchOpen = isHatchOpen

        val tractorBeamActive = phase == GamePhase.BOARDING_BEAM || phase == GamePhase.DISEMBARKING

        val uiTickTriggered = input.palmMenuVisible && !lastPalmMenuVisible
        lastPalmMenuVisible = input.palmMenuVisible

        rcsClickCooldown = (rcsClickCooldown - safeDt).coerceAtLeast(0.0)

        val inFlight = phase == GamePhase.COCKPIT_FLIGHT
        val onFoot = phase == GamePhase.ON_FOOT_SURFACE

        // 1. Retro-brake & velocity-match cues: strictly flight-only.
        val retroTriggered = inFlight && input.braking && !lastBraking
        lastBraking = inFlight && input.braking

        val velocityMatchChime = inFlight && input.velocityMatched && !lastVelocityMatched
        lastVelocityMatched = inFlight && input.velocityMatched

        // 2. Main linear thruster + cold-gas RCS attitude jets: strictly flight-only.
        val mainVol: Float
        val mainRate: Float
        val rcsVol: Float
        val rcsLeft: Float
        val rcsRight: Float
        val rcsPanOut: Float
        val rcsRate: Float
        val rcsValveClick: Boolean

        if (!inFlight) {
            mainEnvelope = 0.0
            rcsEnvelope = 0.0
            rcsPan = 0.0
            wasRcsEngaged = false
            lastAngularVelocity = null
            mainVol = 0f
            mainRate = MAIN_RATE_MIN
            rcsVol = 0f
            rcsLeft = 0f
            rcsRight = 0f
            rcsPanOut = 0f
            rcsRate = RCS_RATE_MIN
            rcsValveClick = false
        } else {
            val thrust = input.thrustVector.safe()
            val angVel = input.angularVelocity.safe()
            val steer = input.steeringInput.safe()

            // Main hull-conducted linear propulsion envelope.
            val rawThrust = thrust.length.coerceIn(0.0, 1.0)
            val thrustTarget = if (rawThrust > MAIN_THRUST_DEADZONE) rawThrust else 0.0
            val mainTau = if (thrustTarget > mainEnvelope) MAIN_ATTACK_TAU else MAIN_DECAY_TAU
            val mainAlpha = if (safeDt > 0.0) 1.0 - exp(-safeDt / mainTau) else 0.0
            mainEnvelope += (thrustTarget - mainEnvelope) * mainAlpha
            if (thrustTarget == 0.0 && mainEnvelope < MAIN_CUTOFF_ENVELOPE) {
                mainEnvelope = 0.0
            }
            mainVol = if (mainEnvelope <= 0.0) 0f else (mainEnvelope.pow(0.80) * MAIN_MAX_VOLUME).toFloat()
            mainRate = (MAIN_RATE_MIN + (MAIN_RATE_MAX - MAIN_RATE_MIN) * mainEnvelope)
                .toFloat().coerceIn(MAIN_RATE_MIN, MAIN_RATE_MAX)

            // Cold-gas nitrogen RCS driven by true angular acceleration, active steering torque
            // while rotating, or lateral/vertical translation micro-jets.
            val prevAng = (input.prevAngularVelocity ?: lastAngularVelocity ?: angVel).safe()
            lastAngularVelocity = angVel
            val angAccel = if (safeDt > 1e-6) (angVel - prevAng) * (1.0 / safeDt) else Vec.ZERO
            val angAccelMag = angAccel.length

            val accelLevel = if (angAccelMag > RCS_ANG_ACCEL_THRESHOLD) {
                ((angAccelMag - RCS_ANG_ACCEL_THRESHOLD) / 2.2).coerceIn(0.0, 1.0)
            } else 0.0

            val steerMag = steer.length
            val steerLevel = if (steerMag > RCS_STEER_THRESHOLD &&
                (angVel.length > RCS_ROTATING_THRESHOLD || angAccelMag > 0.05)
            ) {
                ((steerMag - RCS_STEER_THRESHOLD) / (1.0 - RCS_STEER_THRESHOLD)).coerceIn(0.0, 1.0) * 0.68
            } else 0.0

            val lateralMag = hypot(thrust.x, thrust.y)
            val lateralLevel = if (!input.automaticFlight && lateralMag > RCS_LATERAL_THRESHOLD) {
                ((lateralMag - RCS_LATERAL_THRESHOLD) / (1.0 - RCS_LATERAL_THRESHOLD)).coerceIn(0.0, 1.0) * 0.75
            } else 0.0

            val rcsTarget = maxOf(accelLevel, steerLevel, lateralLevel).coerceIn(0.0, 1.0)

            // Solenoid valve click on rising edge of RCS engagement, throttled by cooldown.
            val rcsEngagedNow = rcsTarget > RCS_ENGAGE_THRESHOLD
            rcsValveClick = rcsEngagedNow && !wasRcsEngaged && rcsClickCooldown <= 0.0
            if (rcsValveClick) rcsClickCooldown = RCS_CLICK_COOLDOWN_SECONDS
            wasRcsEngaged = rcsEngagedNow

            val prevRcsEnv = rcsEnvelope
            val rcsTau = if (rcsTarget > rcsEnvelope) RCS_ATTACK_TAU else RCS_DECAY_TAU
            val rcsAlpha = if (safeDt > 0.0) 1.0 - exp(-safeDt / rcsTau) else 0.0
            rcsEnvelope += (rcsTarget - rcsEnvelope) * rcsAlpha
            if (rcsTarget == 0.0 && rcsEnvelope < RCS_CUTOFF_ENVELOPE) {
                rcsEnvelope = 0.0
            }

            // Newtonian stereo pan:
            // - Right turn (+steer.y or -angAccel.y) & right strafe (+thrust.x) fire port (left) RCS -> pan < 0.
            // - Left turn (-steer.y or +angAccel.y) & left strafe (-thrust.x) fire starboard (right) RCS -> pan > 0.
            val yawAccelPan = if (abs(angAccel.y) > RCS_ANG_ACCEL_THRESHOLD) {
                (angAccel.y / 2.0).coerceIn(-1.0, 1.0)
            } else 0.0
            val yawSteerPan = if (abs(steer.y) > RCS_STEER_THRESHOLD) {
                (-steer.y).coerceIn(-1.0, 1.0)
            } else 0.0
            val yawPan = if (yawAccelPan != 0.0) yawAccelPan else yawSteerPan
            val strafePan = if (!input.automaticFlight && abs(thrust.x) > RCS_LATERAL_THRESHOLD) {
                (-thrust.x).coerceIn(-1.0, 1.0)
            } else 0.0
            val rollPan = when {
                abs(angAccel.z) > RCS_ANG_ACCEL_THRESHOLD -> (angAccel.z / 3.0).coerceIn(-0.30, 0.30)
                abs(steer.z) > RCS_STEER_THRESHOLD -> (-steer.z * 0.25).coerceIn(-0.30, 0.30)
                else -> 0.0
            }
            val targetPan = (yawPan * 0.75 + strafePan * 0.75 + rollPan).coerceIn(-RCS_MAX_PAN, RCS_MAX_PAN)
            if (rcsTarget > 0.0) {
                if (prevRcsEnv <= 0.0 || safeDt <= 0.0) {
                    rcsPan = targetPan
                } else {
                    val panAlpha = 1.0 - exp(-safeDt / RCS_PAN_TAU)
                    rcsPan += (targetPan - rcsPan) * panAlpha
                }
            }

            rcsVol = if (rcsEnvelope <= 0.0) 0f else (rcsEnvelope.pow(0.85) * RCS_MAX_VOLUME).toFloat()
            rcsPanOut = rcsPan.toFloat().coerceIn(-1f, 1f)
            val (leftScale, rightScale) = stereoScales(rcsPanOut)
            rcsLeft = rcsVol * leftScale
            rcsRight = rcsVol * rightScale
            rcsRate = (RCS_RATE_MIN + (RCS_RATE_MAX - RCS_RATE_MIN) * rcsEnvelope)
                .toFloat().coerceIn(RCS_RATE_MIN, RCS_RATE_MAX)
        }

        // 3. Organic planetary surface footsteps: strictly ON_FOOT_SURFACE while grounded.
        var footstepMaterial: FootstepMaterial? = null
        var footstepVolume = 0f
        var footstepRate = 1f
        if (!onFoot) {
            walkedDistance = 0.0
        } else if (!input.onFootJumping) {
            val material = footstepMaterialFor(input.landedBodyId)
            if (input.blinkEnded) {
                walkedDistance = 0.0
                footstepMaterial = material
                footstepVolume = FOOTSTEP_BLINK_VOLUME
                footstepRate = nextFootstepRate()
            } else {
                val moved = if (input.onFootDistanceMoved.isFinite() && input.onFootDistanceMoved > 0.0) {
                    input.onFootDistanceMoved
                } else 0.0
                walkedDistance += moved
                if (walkedDistance + 1e-9 >= FOOTSTEP_STRIDE_METERS) {
                    walkedDistance = (walkedDistance - FOOTSTEP_STRIDE_METERS)
                        .coerceAtLeast(0.0) % FOOTSTEP_STRIDE_METERS
                    footstepMaterial = material
                    footstepVolume = nextFootstepVolume()
                    footstepRate = nextFootstepRate()
                }
            }
        }

        return PropulsionAudioState(
            mainThrusterVolume = mainVol,
            mainThrusterRate = mainRate,
            rcsVolume = rcsVol,
            rcsLeftVolume = rcsLeft,
            rcsRightVolume = rcsRight,
            rcsPan = rcsPanOut,
            rcsRate = rcsRate,
            rcsValveClick = rcsValveClick,
            retroTriggered = retroTriggered,
            velocityMatchChime = velocityMatchChime,
            boardingChime = boardingChime,
            hatchTriggered = hatchTriggered,
            tractorBeamActive = tractorBeamActive,
            footstepMaterial = footstepMaterial,
            footstepVolume = footstepVolume,
            footstepRate = footstepRate,
            uiTickTriggered = uiTickTriggered,
        )
    }

    private fun nextFootstepRate(): Float {
        val rate = FOOTSTEP_PITCH_CYCLE[stepCounter % FOOTSTEP_PITCH_CYCLE.size]
        stepCounter++
        return rate
    }

    private fun nextFootstepVolume(): Float =
        FOOTSTEP_WALK_VOLUMES[stepCounter % FOOTSTEP_WALK_VOLUMES.size]

    companion object {
        const val MAIN_ATTACK_TAU = 0.09
        const val MAIN_DECAY_TAU = 0.22
        const val MAIN_THRUST_DEADZONE = 0.04
        const val MAIN_CUTOFF_ENVELOPE = 0.012
        const val MAIN_MAX_VOLUME = 0.46
        const val MAIN_RATE_MIN = 0.82f
        const val MAIN_RATE_MAX = 1.18f

        const val RCS_ANG_ACCEL_THRESHOLD = 0.18
        const val RCS_STEER_THRESHOLD = 0.08
        const val RCS_ROTATING_THRESHOLD = 0.04
        const val RCS_LATERAL_THRESHOLD = 0.12
        const val RCS_ENGAGE_THRESHOLD = 0.06
        const val RCS_ATTACK_TAU = 0.025
        const val RCS_DECAY_TAU = 0.055
        const val RCS_CUTOFF_ENVELOPE = 0.02
        const val RCS_PAN_TAU = 0.04
        const val RCS_MAX_PAN = 0.82
        const val RCS_MAX_VOLUME = 0.34
        const val RCS_RATE_MIN = 0.94f
        const val RCS_RATE_MAX = 1.12f
        const val RCS_CLICK_COOLDOWN_SECONDS = 0.22
        const val RCS_CLICK_VOLUME = 0.24f

        const val FOOTSTEP_STRIDE_METERS = 1.20
        const val FOOTSTEP_BLINK_VOLUME = 0.20f
        const val UI_TICK_VOLUME = 0.14f

        private val FOOTSTEP_PITCH_CYCLE = floatArrayOf(0.97f, 1.03f, 0.95f, 1.05f, 0.99f, 0.94f, 1.06f)
        private val FOOTSTEP_WALK_VOLUMES = floatArrayOf(0.25f, 0.28f, 0.24f, 0.27f, 0.26f)

        fun footstepMaterialFor(bodyId: String?): FootstepMaterial = when (bodyId) {
            "planet_home", "planet_rose", "planet_well" -> FootstepMaterial.SAND
            else -> FootstepMaterial.ROCK
        }

        fun stereoScales(pan: Float): Pair<Float, Float> {
            val clamped = pan.coerceIn(-1f, 1f)
            val left = (1f - maxOf(0f, clamped)).coerceIn(0.20f, 1f)
            val right = (1f - maxOf(0f, -clamped)).coerceIn(0.20f, 1f)
            return left to right
        }

        /** Derive a complete [PropulsionAudioInput] directly from consecutive simulation snapshots. */
        fun inputFrom(
            prev: GameState,
            state: GameState,
            steeringInput: Vec,
            palmMenuVisible: Boolean,
            dt: Double,
        ): PropulsionAudioInput {
            val stayedOnFoot = prev.phase == GamePhase.ON_FOOT_SURFACE &&
                state.phase == GamePhase.ON_FOOT_SURFACE
            val blinkEnded = stayedOnFoot &&
                state.player.blinkDestination == null &&
                state.player.blinkStart > 0.0 &&
                (prev.player.blinkDestination != null || prev.player.blinkStart != state.player.blinkStart)
            val walkedMeters = if (stayedOnFoot &&
                !blinkEnded &&
                prev.player.blinkDestination == null &&
                state.player.blinkDestination == null &&
                state.player.jumpHeight == 0.0
            ) {
                (state.player.localPosition - prev.player.localPosition).length
            } else 0.0
            val prevAng = if (prev.phase == GamePhase.COCKPIT_FLIGHT) {
                prev.ship.angularVelocity
            } else {
                state.ship.angularVelocity
            }
            val automaticFlight = state.systems.mode.automatic ||
                state.systems.mode == FlightSubMode.LANDING_ASSIST
            return PropulsionAudioInput(
                phase = state.phase,
                landedBodyId = state.landedBodyId,
                hatchOpen = state.player.hatchOpen,
                thrustVector = state.systems.thrust,
                angularVelocity = state.ship.angularVelocity,
                prevAngularVelocity = prevAng,
                steeringInput = steeringInput,
                braking = state.systems.braking,
                velocityMatched = state.systems.velocityMatched,
                onFootDistanceMoved = walkedMeters,
                onFootJumping = state.player.jumpHeight > 0.0,
                blinkEnded = blinkEnded,
                palmMenuVisible = palmMenuVisible,
                dt = dt,
                automaticFlight = automaticFlight,
            )
        }

        private fun Vec.safe(): Vec =
            if (x.isFinite() && y.isFinite() && z.isFinite()) this else Vec.ZERO
    }
}

/**
 * Lightweight, emulator-safe stereo sound cue layer driven by physical spacecraft propulsion,
 * cold-gas RCS torque, planetary footsteps, and phase transitions.
 */
internal class CockpitAudio(context: Context) {
    @Volatile private var pool: SoundPool? = runCatching {
        SoundPool.Builder()
            .setMaxStreams(8)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
    }.getOrNull()

    private val loaded = ConcurrentHashMap.newKeySet<Int>()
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
    private val rcsHissId = load(context, R.raw.sfx_rcs_hiss_loop)
    private val rcsClickId = load(context, R.raw.sfx_rcs_valve_click)
    private val retroId = load(context, R.raw.sfx_retro_pulse)
    private val footSandId = load(context, R.raw.sfx_footstep_sand)
    private val footRockId = load(context, R.raw.sfx_footstep_rock)
    private val uiTickId = load(context, R.raw.sfx_ui_tick)

    /** A stream ID and its last successful stereo parameters share the same lifetime. */
    private class Loop {
        private var id = 0
        private var leftVolume = Float.NaN
        private var rightVolume = Float.NaN
        private var rate = Float.NaN
        private var lastWriteNanos = 0L

        fun invalidate() {
            leftVolume = Float.NaN
            rightVolume = Float.NaN
            rate = Float.NaN
            lastWriteNanos = 0L
        }

        fun update(pool: SoundPool, sample: Int, left: Float, right: Float, speed: Float) {
            val now = System.nanoTime()
            if (id != 0) {
                if (lastWriteNanos != 0L && now - lastWriteNanos < LOOP_WRITE_INTERVAL_NANOS) return
                val volChanged = leftVolume.isNaN() ||
                    abs(left - leftVolume) >= LOOP_VOLUME_DEADBAND ||
                    abs(right - rightVolume) >= LOOP_VOLUME_DEADBAND
                val rateChanged = rate.isNaN() || abs(speed - rate) >= LOOP_RATE_DEADBAND
                if (!volChanged && !rateChanged) return
            }
            try {
                if (id == 0) {
                    id = pool.play(sample, left, right, 1, -1, speed)
                    if (id == 0) return invalidate()
                    leftVolume = left
                    rightVolume = right
                    rate = speed
                    lastWriteNanos = now
                } else {
                    val volChanged = leftVolume.isNaN() ||
                        abs(left - leftVolume) >= LOOP_VOLUME_DEADBAND ||
                        abs(right - rightVolume) >= LOOP_VOLUME_DEADBAND
                    val rateChanged = rate.isNaN() || abs(speed - rate) >= LOOP_RATE_DEADBAND
                    if (volChanged) {
                        pool.setVolume(id, left, right)
                        leftVolume = left
                        rightVolume = right
                    }
                    if (rateChanged) {
                        pool.setRate(id, speed)
                        rate = speed
                    }
                    lastWriteNanos = now
                }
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

    private val model = CockpitAudioModel()
    private val thruster = Loop()
    private val rcs = Loop()
    private val beam = Loop()
    private var lastLegacyUpdateNanos = 0L

    fun touchdown(speed: Double) {
        playOnce(gearId, (.18 + .05 * speed).coerceAtMost(.8).toFloat())
    }

    /**
     * Kept for backwards compatibility only — deliberately silent so hand gestures or
     * surface turning NEVER trigger thruster or retro-brake sounds.
     */
    fun gesture(@Suppress("UNUSED_PARAMETER") engaged: Boolean) = Unit

    private fun load(context: Context, resId: Int): Int =
        runCatching { pool?.load(context, resId, 1) ?: 0 }.getOrDefault(0)

    /** Backwards-compatible phase-safe update overload delegating to the physical audio model. */
    fun update(
        phase: GamePhase,
        hatchOpen: Double,
        thrustMagnitude: Double,
        braking: Boolean,
        velocityMatched: Boolean,
    ) {
        val now = System.nanoTime()
        val dt = if (lastLegacyUpdateNanos == 0L) {
            1.0 / 60.0
        } else {
            ((now - lastLegacyUpdateNanos) * 1e-9).coerceIn(1e-3, 0.1)
        }
        lastLegacyUpdateNanos = now
        val clamped = thrustMagnitude.coerceIn(0.0, 1.0)
        val thrustVec = if (clamped > 0.0) Vec(0.0, 0.0, -clamped) else Vec.ZERO
        updatePhysics(
            PropulsionAudioInput(
                phase = phase,
                hatchOpen = hatchOpen,
                thrustVector = thrustVec,
                braking = braking,
                velocityMatched = velocityMatched,
                dt = dt,
            )
        )
    }

    /** Full physical audio update driving main engine, directional stereo RCS, footsteps, and UI tick. */
    fun updatePhysics(
        phase: GamePhase,
        landedBodyId: String? = null,
        hatchOpen: Double = 0.0,
        thrustVector: Vec = Vec.ZERO,
        angularVelocity: Vec = Vec.ZERO,
        prevAngularVelocity: Vec? = null,
        steeringInput: Vec = Vec.ZERO,
        braking: Boolean = false,
        velocityMatched: Boolean = false,
        onFootDistanceMoved: Double = 0.0,
        onFootJumping: Boolean = false,
        blinkEnded: Boolean = false,
        palmMenuVisible: Boolean = false,
        dt: Double = 1.0 / 60.0,
        automaticFlight: Boolean = false,
    ): PropulsionAudioState = updatePhysics(
        PropulsionAudioInput(
            phase = phase,
            landedBodyId = landedBodyId,
            hatchOpen = hatchOpen,
            thrustVector = thrustVector,
            angularVelocity = angularVelocity,
            prevAngularVelocity = prevAngularVelocity,
            steeringInput = steeringInput,
            braking = braking,
            velocityMatched = velocityMatched,
            onFootDistanceMoved = onFootDistanceMoved,
            onFootJumping = onFootJumping,
            blinkEnded = blinkEnded,
            palmMenuVisible = palmMenuVisible,
            dt = dt,
            automaticFlight = automaticFlight,
        )
    )

    fun updatePhysics(input: PropulsionAudioInput): PropulsionAudioState {
        val state = model.step(input)
        val sp = pool ?: return state

        if (state.boardingChime) playOnce(chimeId, 0.35f)
        if (state.hatchTriggered) playOnce(hatchId, 0.42f)

        if (state.tractorBeamActive && beamId in loaded) {
            beam.update(sp, beamId, 0.28f, 0.28f, 1f)
        } else {
            beam.stop(sp)
        }

        if (state.retroTriggered) playOnce(retroId, 0.42f)
        if (state.velocityMatchChime) playOnce(chimeId, 0.27f)

        if (state.mainThrusterVolume > 0f && thrusterId in loaded) {
            thruster.update(sp, thrusterId, state.mainThrusterVolume, state.mainThrusterVolume, state.mainThrusterRate)
        } else {
            thruster.stop(sp)
        }

        if (state.rcsValveClick) {
            val (leftScale, rightScale) = CockpitAudioModel.stereoScales(state.rcsPan)
            playOnce(
                rcsClickId,
                CockpitAudioModel.RCS_CLICK_VOLUME * leftScale,
                CockpitAudioModel.RCS_CLICK_VOLUME * rightScale,
            )
        }
        if (state.rcsVolume > 0f && rcsHissId in loaded) {
            rcs.update(sp, rcsHissId, state.rcsLeftVolume, state.rcsRightVolume, state.rcsRate)
        } else {
            rcs.stop(sp)
        }

        state.footstepMaterial?.let { material ->
            val stepId = if (material == FootstepMaterial.SAND) footSandId else footRockId
            playOnce(stepId, state.footstepVolume, state.footstepVolume, state.footstepRate)
        }

        if (state.uiTickTriggered) playOnce(uiTickId, CockpitAudioModel.UI_TICK_VOLUME)

        return state
    }

    private fun playOnce(id: Int, leftVol: Float, rightVol: Float = leftVol, rate: Float = 1f) {
        if (id != 0 && id in loaded) {
            runCatching { pool?.play(id, leftVol, rightVol, 1, 0, rate) }
        }
    }

    fun pause() {
        lastLegacyUpdateNanos = 0L
        val sp = pool ?: return
        runCatching { sp.autoPause() }.onFailure {
            thruster.stop(sp)
            rcs.stop(sp)
            beam.stop(sp)
        }
    }

    fun resume() {
        lastLegacyUpdateNanos = 0L
        val sp = pool ?: return
        thruster.invalidate()
        rcs.invalidate()
        beam.invalidate()
        runCatching { sp.autoResume() }.onFailure {
            thruster.stop(sp)
            rcs.stop(sp)
            beam.stop(sp)
        }
    }

    fun close() {
        lastLegacyUpdateNanos = 0L
        val sp = pool ?: return
        pool = null
        try {
            runCatching { sp.setOnLoadCompleteListener(null) }
            thruster.stop(sp)
            rcs.stop(sp)
            beam.stop(sp)
        } finally {
            runCatching { sp.release() }
            loaded.clear()
        }
    }

    companion object {
        internal const val LOOP_WRITE_INTERVAL_NANOS = 45_000_000L
        internal const val LOOP_VOLUME_DEADBAND = 0.018f
        internal const val LOOP_RATE_DEADBAND = 0.015f
    }
}
