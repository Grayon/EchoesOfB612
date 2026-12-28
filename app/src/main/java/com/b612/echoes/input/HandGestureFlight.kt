package com.b612.echoes.input

import com.b612.echoes.model.GamePhase
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.Vec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.pow
import kotlin.math.sign

/** Single-hand pose in SeatedOrigin space (metres, Y-up, -Z forward). */
data class HandPoseSample(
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
            pinchDistance.isFinite() && (sdkPinchValue == null || sdkPinchValue.isFinite()) &&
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

/** Seated controls. Native drags and visual fades run independently of optical tracking. */
class HandGestureFlight {
    private var lastTimestampNanos = -1L
    private var staleSeconds = 0.0

    private val leftFist = Dwell(FIST_DWELL_S, FIST_RELEASE_GRACE_S, TRACKING_HOLD_GRACE_S)
    private val palmMenu = Dwell(PALM_HOLD_S)
    private var menuCooldown = 0.0
    private var previousLeftPalm: Vec? = null
    private var leftAnchor = Vec.ZERO
    private var leftLastPalm = Vec.ZERO
    private var leftTetherTip = Vec.ZERO
    private var leftFade = 0.0

    var orbFloating = false
        private set

    private val rightFist = Dwell(FIST_DWELL_S, FIST_RELEASE_GRACE_S, TRACKING_HOLD_GRACE_S)
    private var rightAnchor = Vec.ZERO
    private var rightLastPalm = Vec.ZERO
    private var rightAxis = Vec.UP
    private var rightFade = 0.0

    fun reset() {
        lastTimestampNanos = -1L
        staleSeconds = 0.0
        leftFist.clear()
        rightFist.clear()
        palmMenu.clear()
        menuCooldown = 0.0
        previousLeftPalm = null
        leftAnchor = Vec.ZERO
        leftLastPalm = Vec.ZERO
        leftTetherTip = Vec.ZERO
        leftFade = 0.0
        rightAnchor = Vec.ZERO
        rightLastPalm = Vec.ZERO
        rightAxis = Vec.UP
        rightFade = 0.0
        orbFloating = false
    }

    /** Retired floating grab-orb API kept as clean no-ops for interface compatibility. */
    fun toggleThrustOrb() {
        orbFloating = false
    }

    fun beginSpatialOrbDrag() = Unit

    fun addSpatialOrbDrag(deltaMeters: Vec) = Unit

    fun endSpatialOrbDrag() = Unit

    @Suppress("UNUSED_PARAMETER") // Keep the existing scene sampling interface.
    fun update(
        frame: HandTrackingFrame?,
        phase: GamePhase,
        playerLocalPos: Vec,
        playerLocalYaw: Double,
        dt: Double,
        smoothMovement: Boolean = false,
        surfaceBasis: Attitude = IDENTITY,
        landingAssist: Boolean = false,
        automaticFlight: Boolean = false,
    ): HandGestureOutput {
        val safeDt = if (dt.isFinite()) dt.coerceIn(0.0, 0.1) else 0.0
        val fresh = frame?.takeIf { isFresh(it.timestampNanos, safeDt) }
        val stale = frame != null && fresh == null
        val left = fresh?.left?.takeIf { it.isFinite() }
        val right = fresh?.right?.takeIf { it.isFinite() }
        val tracked = left != null || right != null
        val inCockpit = phase == GamePhase.LANDED_IDLE || phase == GamePhase.COCKPIT_FLIGHT
        val onFoot = phase == GamePhase.ON_FOOT_SURFACE
        val walking = onFoot && smoothMovement

        updateLeft(left, fresh?.headPosition ?: Vec.ZERO, safeDt, forceClear = stale)
        val steeringBlocked = palmMenu.active || stale
        val wasSteering = rightFist.active
        if (steeringBlocked) rightFist.clear() else rightFist.updateFist(right, safeDt)
        if (rightFist.active && right != null) {
            if (!wasSteering) rightAnchor = right.palmPosition
            rightLastPalm = right.palmPosition
        }
        val rightDelta = if (rightFist.active) rightLastPalm - rightAnchor else Vec.ZERO
        var pitch = 0.0
        var yaw = 0.0
        if (rightFist.active) {
            if (inCockpit) {
                yaw = flightResponseCurve(rightDelta.x) * HAND_STEER_SCALE
                pitch = flightResponseCurve(rightDelta.y) * HAND_STEER_SCALE
            } else if (onFoot) {
                yaw = responseCurve(rightDelta.x)
            }
            val travel = if (inCockpit) FLIGHT_FULL_TRAVEL_M else FULL_TRAVEL_M
            val tilt = Vec((rightDelta.x / travel).coerceIn(-1.0, 1.0), 0.0,
                -(rightDelta.y / travel).coerceIn(-1.0, 1.0))
            rightAxis = (Vec.UP + tilt * 0.85).unit()
        }
        rightFade = if (palmMenu.active) 0.0 else fade(rightFade, rightFist.active, safeDt)

        val idle = HandGestureOutput.IDLE
        val activeDrag = leftFist.active || rightFist.active
        if (!tracked && !activeDrag && leftFade == 0.0 && rightFade == 0.0) return idle

        val leftDelta = if (leftFist.active && (inCockpit || onFoot)) leftLastPalm - leftAnchor else Vec.ZERO
        val strafeScale = if (landingAssist) 1.0 else HAND_STRAFE_SCALE
        val cruiseScale = if (landingAssist) 1.0 else HAND_CRUISE_SCALE
        val rightThrust = when (phase) {
            GamePhase.COCKPIT_FLIGHT -> flightResponseCurve(leftDelta.x) * strafeScale
            GamePhase.ON_FOOT_SURFACE -> responseCurve(leftDelta.x)
            else -> 0.0
        }
        val liftThrust = when (phase) {
            GamePhase.LANDED_IDLE -> flightResponseCurve(leftDelta.y).coerceAtLeast(0.0) * HAND_LIFT_SCALE
            GamePhase.COCKPIT_FLIGHT -> flightResponseCurve(leftDelta.y) * HAND_LIFT_SCALE
            else -> 0.0
        }
        val forwardThrust = when (phase) {
            GamePhase.COCKPIT_FLIGHT -> flightResponseCurve(-leftDelta.z) * cruiseScale
            GamePhase.ON_FOOT_SURFACE -> responseCurve(-leftDelta.z)
            else -> 0.0
        }
        val jump = walking && responseCurve(leftDelta.y) > 0.62
        val anyInput = rightThrust != 0.0 || liftThrust != 0.0 || forwardThrust != 0.0 ||
            jump || pitch != 0.0 || yaw != 0.0
        // Keep both anchors and their visuals live while ignoring small motions during cruise.
        val suppress = automaticFlight && inCockpit && !takingOver(phase, leftDelta, rightDelta)
        val input = if (!anyInput || suppress) FlightInputState.IDLE else FlightInputState(
            right = rightThrust.coerceIn(-1.0, 1.0),
            lift = liftThrust.coerceIn(-1.0, 1.0),
            forward = forwardThrust.coerceIn(-1.0, 1.0),
            jump = jump,
            pitch = pitch,
            yaw = yaw,
            roll = 0.0,
        )
        return HandGestureOutput(
            input = input,
            trackingActive = tracked,
            leftTether = if (leftFade == 0.0) idle.leftTether
                else PinchTetherVisual(true, leftFade, leftAnchor, leftTetherTip),
            rightTether = if (rightFade == 0.0) idle.rightTether
                else PinchTetherVisual(true, rightFade, rightAnchor, rightLastPalm),
            palmMenu = if (palmMenu.active && left != null)
                PalmMenuVisual(true, left.palmPosition, left.palmNormal.unit()) else idle.palmMenu,
            teleportAim = idle.teleportAim,
            thrustOrb = idle.thrustOrb,
            joystick = if (rightFade == 0.0) idle.joystick
                else JoystickVisual(true, rightFade, rightAnchor, Vec.UP, rightAxis),
        )
    }

    private fun takingOver(phase: GamePhase, leftDelta: Vec, rightDelta: Vec): Boolean {
        if (rightFist.active && (abs(rightDelta.x) > AUTOPILOT_TAKEOVER_M ||
                abs(rightDelta.y) > AUTOPILOT_TAKEOVER_M)) return true
        if (!leftFist.active) return false
        return when (phase) {
            GamePhase.COCKPIT_FLIGHT -> abs(leftDelta.x) > AUTOPILOT_TAKEOVER_M ||
                abs(leftDelta.y) > AUTOPILOT_TAKEOVER_M || abs(leftDelta.z) > AUTOPILOT_TAKEOVER_M
            GamePhase.LANDED_IDLE -> leftDelta.y > AUTOPILOT_TAKEOVER_M
            else -> false
        }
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

    private fun HandPoseSample.holdsPinch() = pinchDistance <= 0.056 || (sdkPinchValue ?: 0.0) >= 0.35

    private fun HandPoseSample.isPointerPinch() = middleRingLittleAvgDist > 0.088 && holdsPinch()

    private fun Dwell.updateFist(hand: HandPoseSample?, dt: Double) {
        if (hand == null) {
            holdDropout(dt)
            return
        }
        if (hand.palmPosition.y < ACTIVE_DROP_Y) {
            clear()
            return
        }
        // Only initial engagement needs chest height. Allow a deliberate downward pull.
        val inActiveZone = hand.palmPosition.y >= ACTIVE_MIN_Y && hand.palmPosition.z <= ACTIVE_MAX_Z
        val width = hand.knuckleAxis.length
        val distance = hand.fourFingerAvgDist
        // Some providers supply a unit direction instead of a measured knuckle span.
        val ratio = if (width > 0.04 && width <= 0.16) distance / width else Double.POSITIVE_INFINITY
        val pointerPinch = hand.isPointerPinch()
        update(
            engage = inActiveZone && !pointerPinch && (distance < FIST_ENGAGE_M || ratio < FIST_ENGAGE_RATIO),
            keep = distance <= FIST_RELEASE_M || ratio <= FIST_RELEASE_RATIO,
            dt = dt,
        )
    }

    private fun updateLeft(left: HandPoseSample?, head: Vec, dt: Double, forceClear: Boolean = false) {
        val wasFisting = leftFist.active
        if (forceClear) leftFist.clear() else leftFist.updateFist(left, dt)
        leftFade = fade(leftFade, leftFist.active, dt)
        val previous = previousLeftPalm
        previousLeftPalm = left?.palmPosition
        // Only time after the cooldown can contribute to a fresh menu dwell.
        val menuDt = (dt - menuCooldown).coerceAtLeast(0.0)
        menuCooldown = if (wasFisting || leftFist.active) PALM_COOLDOWN_S
            else (menuCooldown - dt).coerceAtLeast(0.0)
        if (leftFist.active && left != null) {
            if (!wasFisting) leftAnchor = left.palmPosition
            leftLastPalm = left.palmPosition
            leftTetherTip = leftLastPalm
        }
        if (left == null || menuCooldown > 0.0) {
            palmMenu.clear()
            return
        }
        val distance = left.fourFingerAvgDist
        val towardEyes = left.palmNormal.unit() dot (head - left.palmPosition).unit()
        val speed = if (previous == null || dt == 0.0) 0.0 else left.palmPosition.distanceTo(previous) / dt
        palmMenu.update(
            engage = distance > OPEN_PALM_MIN_M && towardEyes > PALM_ENGAGE_DOT && speed < 0.30,
            keep = distance >= OPEN_PALM_RELEASE_M && towardEyes >= PALM_RELEASE_DOT,
            dt = menuDt,
        )
    }

    /** A tracked fist tolerates briefly missed poses and brief optical dropouts (up to trackingGrace). */
    private class Dwell(
        private val duration: Double,
        private val releaseGrace: Double = 0.0,
        private val trackingGrace: Double = 0.0,
    ) {
        var active = false
            private set
        private var elapsed = 0.0
        private var dropout = 0.0

        fun update(engage: Boolean, keep: Boolean, dt: Double) {
            dropout = 0.0
            if (active) {
                if (keep) elapsed = 0.0
                else {
                    elapsed += dt
                    if (elapsed + 1e-9 >= releaseGrace) clear()
                }
            } else {
                elapsed = if (engage) elapsed + dt else 0.0
                if (elapsed + 1e-9 >= duration) {
                    active = true
                    elapsed = 0.0
                }
            }
        }

        fun holdDropout(dt: Double) {
            if (!active) {
                clear()
                return
            }
            dropout += dt
            if (dropout + 1e-9 >= trackingGrace) clear()
        }

        fun clear() {
            active = false
            elapsed = 0.0
            dropout = 0.0
        }
    }

    companion object {
        private val IDENTITY = Attitude()
        const val ACTIVE_MIN_Y = -0.45
        const val ACTIVE_DROP_Y = -0.58
        const val ACTIVE_MAX_Z = -0.14
        const val FIST_ENGAGE_M = 0.062
        const val FIST_RELEASE_M = 0.098
        const val FIST_ENGAGE_RATIO = 0.84
        const val FIST_RELEASE_RATIO = 1.22
        const val FIST_DWELL_S = 0.07
        const val FIST_RELEASE_GRACE_S = 0.25
        const val TRACKING_HOLD_GRACE_S = 0.35
        const val OPEN_PALM_MIN_M = 0.090
        const val OPEN_PALM_RELEASE_M = 0.078
        const val PALM_ENGAGE_DOT = 0.78
        const val PALM_RELEASE_DOT = 0.58
        const val PALM_HOLD_S = 0.30
        const val PALM_COOLDOWN_S = 0.45
        const val DEADZONE_M = 0.036
        const val FULL_TRAVEL_M = 0.200
        const val CURVE_EXP = 2.0
        const val FLIGHT_FULL_TRAVEL_M = 0.23
        const val FLIGHT_CURVE_EXP = 2.25
        const val AUTOPILOT_TAKEOVER_M = 0.105
        const val HAND_STRAFE_SCALE = 0.34
        const val HAND_LIFT_SCALE = 0.54
        const val HAND_CRUISE_SCALE = 0.36
        const val HAND_STEER_SCALE = 0.32

        val CONSOLE_ORB_POS = Vec(0.0, -0.645, -0.68)
        const val CONSOLE_GRAB_RADIUS = 0.16
        val FLOAT_ORB_POS = Vec(0.35, -0.20, -0.52)
        const val FLOAT_GRAB_RADIUS = 0.20
        const val ORB_GRAB_ENGAGE_M = 0.076
        const val ORB_GRAB_RELEASE_M = 0.090
        const val ORB_MAX_TRAVEL_M = 0.125
        const val ORB_DEADZONE_M = 0.020
        const val ORB_FULL_TRAVEL_M = 0.110
        const val ORB_CURVE_EXP = 2.0
        const val ORB_DEPLOY_SECONDS = 0.25
        const val ORB_SPRING_RATE = 18.0

        const val ROLL_DEADZONE_RAD = 32.0 * PI / 180.0
        const val ROLL_FULL_RAD = 70.0 * PI / 180.0
        const val STALE_TIMEOUT = 0.20
        const val FADE_DURATION = 0.15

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

        fun flightResponseCurve(displacementMeters: Double) =
            curve(displacementMeters, DEADZONE_M, FLIGHT_FULL_TRAVEL_M, FLIGHT_CURVE_EXP)

        fun orbResponseCurve(displacementMeters: Double) =
            curve(displacementMeters, ORB_DEADZONE_M, ORB_FULL_TRAVEL_M, ORB_CURVE_EXP)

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
