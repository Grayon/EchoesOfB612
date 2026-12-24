package com.b612.echoes.input

import com.b612.echoes.model.GamePhase
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.Vec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sqrt

/** Single-hand pose in SeatedOrigin space (metres, Y-up, -Z forward). */
data class HandPoseSample(
    // Retained for callers that still supply the original joint measurements.
    val pinchPoint: Vec,
    val pinchDistance: Double,
    val sdkPinchValue: Double? = null,
    val palmPosition: Vec,
    val palmNormal: Vec,
    val knuckleAxis: Vec, // indexProximal - littleProximal
    val middleRingLittleAvgDist: Double,
    val fourFingerAvgDist: Double,
    val aimOrigin: Vec? = null,
    val aimDirection: Vec? = null,
    val thumbAxis: Vec = Vec.UP,
    val thumbExtensionDist: Double = 0.0,
    val indexExtensionDist: Double = 0.0,
) {
    fun isFinite(): Boolean =
        pinchPoint.isFinite() &&
            palmPosition.isFinite() &&
            palmNormal.isFinite() &&
            knuckleAxis.isFinite() &&
            thumbAxis.isFinite() &&
            thumbExtensionDist.isFinite() &&
            indexExtensionDist.isFinite() &&
            pinchDistance.isFinite() &&
            middleRingLittleAvgDist.isFinite() &&
            fourFingerAvgDist.isFinite() &&
            (aimOrigin == null || aimOrigin.isFinite()) &&
            (aimDirection == null || aimDirection.isFinite()) &&
            (pinchPoint.length > 1e-4 || palmPosition.length > 1e-4)

    companion object {
        private fun Vec.isFinite() = x.isFinite() && y.isFinite() && z.isFinite()
    }
}

/** Both hands plus head reference pose in SeatedOrigin / cockpit local space. */
data class HandTrackingFrame(
    val left: HandPoseSample? = null,
    val right: HandPoseSample? = null,
    val headPosition: Vec = Vec.ZERO,
    val headForward: Vec = Vec.FORWARD,
    val timestampNanos: Long = 0L,
)

/** The throttle tether retains its last endpoints during release. */
data class PinchTetherVisual(
    val active: Boolean = false,
    val alpha: Double = 0.0,
    val anchor: Vec = Vec.ZERO,
    val tip: Vec = Vec.ZERO,
)

data class ThrustOrbVisual(
    val floating: Boolean = false,
    val grabbed: Boolean = false,
    val hovered: Boolean = false,
    val deployProgress: Double = 0.0,
    val center: Vec = HandGestureFlight.FLOAT_ORB_POS,
    val knobOffset: Vec = Vec.ZERO,
)

data class JoystickVisual(
    val active: Boolean = false,
    val alpha: Double = 0.0,
    val origin: Vec = Vec.ZERO,
    val neutralAxis: Vec = Vec.UP,
    val currentAxis: Vec = Vec.UP,
)

data class PalmMenuVisual(
    val visible: Boolean = false,
    val palmPosition: Vec = Vec.ZERO,
    val palmNormal: Vec = Vec.UP,
)

/** On-foot teleport preview ground target in SeatedOrigin space (relative to player eye). */
data class TeleportAimVisual(
    val active: Boolean = false,
    val localOffsetFromEye: Vec = Vec.ZERO,
)

data class HandGestureOutput(
    val input: FlightInputState = FlightInputState.IDLE,
    val leftTether: PinchTetherVisual = PinchTetherVisual(),
    val rightTether: PinchTetherVisual = PinchTetherVisual(),
    val palmMenu: PalmMenuVisual = PalmMenuVisual(),
    val teleportAim: TeleportAimVisual = TeleportAimVisual(),
    val trackingActive: Boolean = false,
    val thrustOrb: ThrustOrbVisual = ThrustOrbVisual(),
    val joystick: JoystickVisual = JoystickVisual(),
) {
    companion object {
        val IDLE = HandGestureOutput()
    }
}

/** Pure hand controls. Tracking gates commands, while visual feedback runs on the scene clock. */
class HandGestureFlight {
    private var lastTimestampNanos = -1L
    private var staleSeconds = 0.0

    private val fist = Dwell(FIST_DWELL_S)
    private val stopPalm = Dwell(STOP_PALM_DWELL_S)
    private val palmMenu = Dwell(PALM_HOLD_S)
    private var leftAnchor = Vec.ZERO
    private var leftLastPalm = Vec.ZERO
    private var leftTetherTip = Vec.ZERO
    private var leftFade = 0.0

    var orbFloating = false
        private set
    private var consoleGrip = false
    private var orbGrabbed = false
    private var deployProgress = 0.0
    private var knobOffset = Vec.ZERO

    private var steering = false
    private var rightThumbNeutral = Vec.UP
    private var rightBasis = Vec.RIGHT
    private var forwardBasis = Vec.FORWARD
    private var rightBaseBank = Vec.RIGHT
    private var rightHoldDuration = 0.0
    private var rightMaxTiltRad = 0.0
    private var rightCanTeleport = false
    private var pendingTeleportOffset: Vec? = null
    private var rightOrigin = Vec.ZERO
    private var rightAxis = Vec.UP
    private var rightFade = 0.0

    fun reset() {
        lastTimestampNanos = -1L
        staleSeconds = 0.0
        fist.clear()
        stopPalm.clear()
        palmMenu.clear()
        leftFade = 0.0
        cancelSteering()
        rightFade = 0.0
        consoleGrip = false
        orbFloating = false
        orbGrabbed = false
        deployProgress = 0.0
        knobOffset = Vec.ZERO
    }

    fun toggleThrustOrb() {
        orbFloating = !orbFloating
        if (!orbFloating) orbGrabbed = false
    }

    fun beginSpatialOrbDrag() {}
    fun addSpatialOrbDrag(deltaMeters: Vec) {}
    fun endSpatialOrbDrag() {}

    fun update(
        frame: HandTrackingFrame?,
        phase: GamePhase,
        playerLocalPos: Vec,
        playerLocalYaw: Double,
        dt: Double,
        smoothMovement: Boolean = false,
        surfaceBasis: Attitude = IDENTITY,
        landingAssist: Boolean = false,
    ): HandGestureOutput {
        val safeDt = if (dt.isFinite()) dt.coerceIn(0.0, 0.1) else 0.0
        val fresh = frame?.takeIf { isFresh(it.timestampNanos, safeDt) }
        val left = fresh?.left?.takeIf { it.isFinite() }
        val right = fresh?.right?.takeIf { it.isFinite() }
        val tracked = left != null || right != null
        val inCockpit = phase == GamePhase.LANDED_IDLE || phase == GamePhase.COCKPIT_FLIGHT
        val onFoot = phase == GamePhase.ON_FOOT_SURFACE
        val walking = onFoot && smoothMovement
        val teleport = onFoot && !smoothMovement

        updateLeft(left, fresh?.headPosition ?: Vec.ZERO, phase, safeDt)
        if (fist.active && left != null) {
            // Keep the projected endpoint through release, including loss of tracking.
            leftTetherTip = if (inCockpit) leftAnchor.copy(z = left.palmPosition.z) else left.palmPosition
        }
        // Always tick deployment and spring return, including panel and emulator frames.
        val orbOwnsHand = updateOrb(if (palmMenu.active) null else right, inCockpit, safeDt)

        var pitch = 0.0
        var yaw = 0.0
        var roll = 0.0
        var interact = false
        var teleportTarget: Vec? = null
        if (right == null || palmMenu.active || orbOwnsHand) {
            // Losing a pose or transferring control must never synthesize a release action.
            cancelSteering()
            if (orbOwnsHand || palmMenu.active) rightFade = 0.0
        } else if (isThumbsUp(right)) {
            rightAxis = right.thumbAxis.unit()
            rightOrigin = right.palmPosition
            if (!steering) startSteering(right, teleport)
            rightHoldDuration += safeDt
            val alignment = (rightAxis dot rightThumbNeutral).coerceIn(-1.0, 1.0)
            rightMaxTiltRad = maxOf(rightMaxTiltRad, acos(alignment))
            if (inCockpit || walking) {
                yaw = tiltResponseCurve(atan2(rightAxis dot rightBasis, alignment))
            }
            if (inCockpit) {
                pitch = tiltResponseCurve(atan2(-(rightAxis dot forwardBasis), alignment))
                roll = rollResponseCurve(signedTwistRadians(rightBaseBank, projectBankAxis(right.knuckleAxis)))
            }
            rightCanTeleport = rightCanTeleport && teleport
            pendingTeleportOffset = if (rightCanTeleport && !isQuickPulse()) projectDeckTeleport(right) else null
        } else if (steering) {
            interact = isQuickPulse()
            if (!interact && teleport) {
                // Resolve the last preview in the same tangent frame used by surface locomotion.
                teleportTarget = pendingTeleportOffset?.let {
                    val orientation = surfaceBasis * Attitude.axisAngle(Vec.UP, playerLocalYaw)
                    playerLocalPos + orientation.rotate(it.copy(y = 0.0))
                }
            }
            cancelSteering()
        }
        rightFade = fade(rightFade, steering, safeDt)

        val idle = HandGestureOutput.IDLE
        val orbIdle = !orbFloating && deployProgress == 0.0 && knobOffset == Vec.ZERO
        if (!tracked && leftFade == 0.0 && rightFade == 0.0 && orbIdle) return idle

        val delta = if (fist.active && (inCockpit || walking)) leftLastPalm - leftAnchor else Vec.ZERO
        val leftForwardRaw = responseCurve(-delta.z)
        val onPad = phase == GamePhase.LANDED_IDLE
        val descending = phase == GamePhase.COCKPIT_FLIGHT && landingAssist && leftForwardRaw < 0.0
        val leftForward = if (onPad || descending) 0.0 else leftForwardRaw
        val leftRight = if (walking) responseCurve(delta.x) else 0.0
        val leftLift = when {
            onPad -> leftForwardRaw.coerceAtLeast(0.0)
            descending -> leftForwardRaw
            else -> 0.0
        }
        // Spring displacement is purely visual as soon as the grip opens.
        val orb = if (orbGrabbed) knobOffset else Vec.ZERO
        val input = if (!tracked) FlightInputState.IDLE else FlightInputState(
            right = (leftRight + orbResponseCurve(orb.x)).coerceIn(-1.0, 1.0),
            lift = if (inCockpit) (leftLift + orbResponseCurve(orb.y)).coerceIn(-1.0, 1.0) else 0.0,
            forward = (leftForward + orbResponseCurve(-orb.z)).coerceIn(-1.0, 1.0),
            jump = walking && responseCurve(delta.y) > 0.58,
            pitch = pitch,
            yaw = yaw,
            roll = roll,
            brake = stopPalm.active,
            interact = interact,
            teleportTarget = teleportTarget,
        )
        return HandGestureOutput(
            input = input,
            trackingActive = tracked,
            leftTether = if (leftFade == 0.0) idle.leftTether
                else PinchTetherVisual(true, leftFade, leftAnchor, leftTetherTip),
            rightTether = idle.rightTether,
            palmMenu = if (palmMenu.active && left != null)
                PalmMenuVisual(true, left.palmPosition, left.palmNormal.unit()) else idle.palmMenu,
            teleportAim = pendingTeleportOffset?.let { TeleportAimVisual(true, it) } ?: idle.teleportAim,
            thrustOrb = if (orbIdle) idle.thrustOrb
                else ThrustOrbVisual(orbFloating, orbGrabbed, deployProgress, knobOffset = knobOffset),
            joystick = if (rightFade == 0.0) idle.joystick
                else JoystickVisual(true, rightFade, rightOrigin, rightThumbNeutral, rightAxis),
        )
    }

    private fun isFresh(timestamp: Long, dt: Double): Boolean {
        if (timestamp <= 0L || timestamp < lastTimestampNanos) return false
        if (timestamp == lastTimestampNanos) {
            staleSeconds += dt
        } else {
            lastTimestampNanos = timestamp
            staleSeconds = 0.0
        }
        return staleSeconds <= STALE_TIMEOUT
    }

    private fun updateLeft(left: HandPoseSample?, head: Vec, phase: GamePhase, dt: Double) {
        if (left == null) {
            fist.clear()
            stopPalm.clear()
            palmMenu.clear()
        } else {
            val distance = left.fourFingerAvgDist
            val wasFisting = fist.active
            fist.update(distance < FIST_ENGAGE_M, distance <= FIST_RELEASE_M, dt)
            if (fist.active) {
                if (!wasFisting) leftAnchor = left.palmPosition
                leftLastPalm = left.palmPosition
                stopPalm.clear()
                palmMenu.clear()
            } else {
                val normal = left.palmNormal.unit()
                val forward = normal dot Vec.FORWARD
                val towardEyes = normal dot (head - left.palmPosition).unit()
                val open = distance > OPEN_PALM_MIN_M
                val stillOpen = distance >= OPEN_PALM_RELEASE_M
                if (phase == GamePhase.COCKPIT_FLIGHT) {
                    stopPalm.update(open && forward > STOP_PALM_ENGAGE_DOT,
                        stillOpen && forward >= STOP_PALM_RELEASE_DOT, dt)
                } else stopPalm.clear()
                if (stopPalm.active) palmMenu.clear()
                else palmMenu.update(open && towardEyes > PALM_ENGAGE_DOT,
                    stillOpen && towardEyes >= PALM_RELEASE_DOT, dt)
            }
        }
        leftFade = fade(leftFade, fist.active, dt)
    }

    /** Returns whether this hand is reserved for the console or the floating hub. */
    private fun updateOrb(right: HandPoseSample?, inCockpit: Boolean, dt: Double): Boolean {
        if (!inCockpit) orbFloating = false
        val nearConsole = inCockpit && right != null &&
            right.palmPosition.distanceTo(CONSOLE_ORB_POS) <= CONSOLE_GRAB_RADIUS
        val closing = right != null && right.fourFingerAvgDist < ORB_GRAB_ENGAGE_M
        val holding = right != null && right.fourFingerAvgDist <= ORB_GRAB_RELEASE_M
        // A single pickup cannot also steer, issue a pulse or undo a panel stow.
        if (!nearConsole || !holding) consoleGrip = false
        if (nearConsole && !orbFloating && closing && !consoleGrip) {
            consoleGrip = true
            orbFloating = true
        }
        val step = dt / ORB_DEPLOY_SECONDS
        val progress = deployProgress + if (orbFloating) step else -step
        deployProgress = when {
            progress < 1e-9 -> 0.0
            progress > 1.0 - 1e-9 -> 1.0
            else -> progress
        }

        orbGrabbed = orbFloating && deployProgress > 0.65 && right != null &&
            if (orbGrabbed) holding
            else closing && right.palmPosition.distanceTo(FLOAT_ORB_POS) <= FLOAT_GRAB_RADIUS

        if (orbGrabbed && right != null) {
            knobOffset = (right.palmPosition - FLOAT_ORB_POS).limited(ORB_MAX_TRAVEL_M)
        } else if (knobOffset != Vec.ZERO) {
            knobOffset *= exp(-ORB_SPRING_RATE * dt)
            if (knobOffset.length < 1e-4) knobOffset = Vec.ZERO
        }
        return orbGrabbed || consoleGrip || (nearConsole && !orbFloating)
    }

    private fun isThumbsUp(hand: HandPoseSample): Boolean {
        if (hand.thumbAxis.length <= 0.5) return false
        return if (steering) {
            hand.fourFingerAvgDist <= 0.076 && hand.thumbExtensionDist >= 0.052
        } else {
            hand.fourFingerAvgDist < 0.060 && hand.thumbExtensionDist > 0.064 && hand.thumbAxis.unit().y > 0.25
        }
    }

    private fun startSteering(right: HandPoseSample, teleport: Boolean) {
        steering = true
        rightThumbNeutral = rightAxis
        rightBaseBank = projectBankAxis(right.knuckleAxis)
        rightHoldDuration = 0.0
        rightMaxTiltRad = 0.0
        rightCanTeleport = teleport
        val u = rightThumbNeutral
        rightBasis = (Vec.RIGHT - u * (Vec.RIGHT dot u)).let { if (it.length < 1e-4) Vec.RIGHT else it.unit() }
        forwardBasis = (u cross rightBasis).unit()
    }

    private fun cancelSteering() {
        steering = false
        rightCanTeleport = false
        pendingTeleportOffset = null
    }

    private fun isQuickPulse() =
        rightHoldDuration <= TAP_MAX_DURATION + 1e-9 && rightMaxTiltRad <= TAP_MAX_TILT_RAD + 1e-9

    private fun projectDeckTeleport(right: HandPoseSample): Vec? {
        val origin = right.aimOrigin ?: right.palmPosition
        // An upright thumb aims ahead. Its lateral tilt and downward angle refine the
        // fallback ray on trackers that have joint data but no hand aim pose.
        val dir = (right.aimDirection ?: Vec(rightAxis.x, minOf(0.0, rightAxis.y),
            rightAxis.z - maxOf(0.0, rightAxis.y))).unit()
        if (dir.y > .7 || dir.length < .5) return null
        val velocity = dir * 7.0 + Vec.UP * 2.0
        val discriminant = velocity.y * velocity.y + 2 * 9.8 * (origin.y + EYE_HEIGHT_M)
        if (discriminant <= 0.0) return null
        val t = (velocity.y + sqrt(discriminant)) / 9.8
        val hit = (origin + velocity * t).copy(y = 0.0).limited(MAX_TELEPORT_RANGE_M)
        if (hypot(hit.x, hit.z) < .2) return null
        return Vec(hit.x, -EYE_HEIGHT_M, hit.z)
    }

    /** Debounce engagement only. A release or tracking loss clears the full dwell. */
    private class Dwell(private val duration: Double) {
        var active = false
            private set
        private var elapsed = 0.0

        fun update(engage: Boolean, keep: Boolean, dt: Double) {
            if (active) {
                if (!keep) clear()
            } else {
                elapsed = if (engage) elapsed + dt else 0.0
                active = elapsed + 1e-9 >= duration
            }
        }

        fun clear() {
            active = false
            elapsed = 0.0
        }
    }

    companion object {
        private val IDENTITY = Attitude()
        const val FIST_ENGAGE_M = 0.058
        const val FIST_RELEASE_M = 0.074
        const val FIST_DWELL_S = 0.04
        const val OPEN_PALM_MIN_M = 0.082
        const val OPEN_PALM_RELEASE_M = 0.072
        const val STOP_PALM_ENGAGE_DOT = 0.68
        const val STOP_PALM_RELEASE_DOT = 0.52
        const val STOP_PALM_DWELL_S = 0.08
        const val PALM_ENGAGE_DOT = 0.70
        const val PALM_RELEASE_DOT = 0.52
        const val PALM_HOLD_S = 0.22
        const val DEADZONE_M = 0.022
        const val FULL_TRAVEL_M = 0.130
        const val CURVE_EXP = 1.7

        val CONSOLE_ORB_POS = Vec(0.0, -0.645, -0.68)
        const val CONSOLE_GRAB_RADIUS = 0.16
        val FLOAT_ORB_POS = Vec(0.35, -0.20, -0.52)
        const val FLOAT_GRAB_RADIUS = 0.12
        const val ORB_GRAB_ENGAGE_M = 0.062
        const val ORB_GRAB_RELEASE_M = 0.076
        const val ORB_MAX_TRAVEL_M = 0.095
        const val ORB_DEADZONE_M = 0.012
        const val ORB_FULL_TRAVEL_M = 0.082
        const val ORB_CURVE_EXP = 1.5
        const val ORB_DEPLOY_SECONDS = 0.25
        const val ORB_SPRING_RATE = 18.0

        const val TILT_DEADZONE_RAD = 8.0 * PI / 180.0
        const val TILT_FULL_RAD = 38.0 * PI / 180.0
        const val ROLL_DEADZONE_RAD = 28.0 * PI / 180.0
        const val ROLL_FULL_RAD = 70.0 * PI / 180.0
        const val TAP_MAX_DURATION = 0.30
        const val TAP_MAX_TILT_RAD = 10.0 * PI / 180.0
        const val STALE_TIMEOUT = 0.20
        const val FADE_DURATION = 0.15
        const val EYE_HEIGHT_M = 1.43
        const val MAX_TELEPORT_RANGE_M = 10.0

        private fun fade(alpha: Double, active: Boolean, dt: Double): Double {
            if (active) return 1.0
            val remaining = alpha - dt / FADE_DURATION
            return if (remaining < 1e-9) 0.0 else remaining
        }

        private fun curve(value: Double, deadzone: Double, full: Double, exponent: Double): Double {
            if (abs(value) <= deadzone) return 0.0
            val fraction = ((abs(value) - deadzone) / (full - deadzone)).coerceAtMost(1.0)
            return sign(value) * fraction.pow(exponent)
        }

        fun responseCurve(displacementMeters: Double) =
            curve(displacementMeters, DEADZONE_M, FULL_TRAVEL_M, CURVE_EXP)

        fun orbResponseCurve(displacementMeters: Double) =
            curve(displacementMeters, ORB_DEADZONE_M, ORB_FULL_TRAVEL_M, ORB_CURVE_EXP)

        fun tiltResponseCurve(tiltRadians: Double) =
            curve(tiltRadians, TILT_DEADZONE_RAD, TILT_FULL_RAD, 1.6)

        fun rollResponseCurve(twistRadians: Double) =
            curve(twistRadians, ROLL_DEADZONE_RAD, ROLL_FULL_RAD, 1.5)

        fun projectBankAxis(knuckleAxis: Vec): Vec {
            val planar = Vec(knuckleAxis.x, knuckleAxis.y, 0.0)
            return if (planar.length < 1e-4) Vec.RIGHT else planar.unit()
        }

        /** Signed clockwise twist angle around cockpit -Z (positive = right wing down). */
        fun signedTwistRadians(baseBank: Vec, currentBank: Vec): Double {
            val dot = (baseBank.x * currentBank.x + baseBank.y * currentBank.y).coerceIn(-1.0, 1.0)
            val cross = baseBank.y * currentBank.x - baseBank.x * currentBank.y
            return atan2(cross, dot)
        }
    }
}
