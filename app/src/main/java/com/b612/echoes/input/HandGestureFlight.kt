package com.b612.echoes.input

import com.b612.echoes.model.GamePhase
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.Vec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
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

    private val leftFist = Dwell(FIST_DWELL_S, FIST_RELEASE_GRACE_S)
    private val palmMenu = Dwell(PALM_HOLD_S)
    private var menuCooldown = 0.0
    private var previousLeftPalm: Vec? = null
    private var leftAnchor = Vec.ZERO
    private var leftLastPalm = Vec.ZERO
    private var leftTetherTip = Vec.ZERO
    private var leftFade = 0.0

    var orbFloating = false
        private set
    private var consoleGrip = false
    private var orbGrabbed = false
    private var orbHovered = false
    private var trackPinchPoint = false
    private var initialGrabPoint = Vec.ZERO
    private var spatialOrbDragging = false
    private var spatialDragAccum = Vec.ZERO
    private var deployProgress = 0.0
    private var knobOffset = Vec.ZERO

    private val rightFist = Dwell(FIST_DWELL_S, FIST_RELEASE_GRACE_S)
    private var rightAnchor = Vec.ZERO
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
        leftFade = 0.0
        rightFade = 0.0
        consoleGrip = false
        dockOrb()
        deployProgress = 0.0
        knobOffset = Vec.ZERO
    }

    private fun dockOrb() {
        orbFloating = false
        orbGrabbed = false
        orbHovered = false
        spatialOrbDragging = false
        spatialDragAccum = Vec.ZERO
    }

    fun toggleThrustOrb() {
        if (orbFloating) dockOrb() else orbFloating = true
    }

    fun beginSpatialOrbDrag() {
        orbFloating = true
        deployProgress = maxOf(deployProgress, 1.0)
        orbGrabbed = false
        spatialOrbDragging = true
        spatialDragAccum = knobOffset
    }

    fun addSpatialOrbDrag(deltaMeters: Vec) {
        if (!spatialOrbDragging || !deltaMeters.x.isFinite() || !deltaMeters.y.isFinite() ||
            !deltaMeters.z.isFinite()) return
        spatialDragAccum = (spatialDragAccum + deltaMeters).limited(ORB_MAX_TRAVEL_M * 1.15)
        knobOffset = spatialDragAccum.limited(ORB_MAX_TRAVEL_M)
    }

    fun endSpatialOrbDrag() {
        spatialOrbDragging = false
    }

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
    ): HandGestureOutput {
        val safeDt = if (dt.isFinite()) dt.coerceIn(0.0, 0.1) else 0.0
        val fresh = frame?.takeIf { isFresh(it.timestampNanos, safeDt) }
        val left = fresh?.left?.takeIf { it.isFinite() }
        val right = fresh?.right?.takeIf { it.isFinite() }
        val tracked = left != null || right != null
        val inCockpit = phase == GamePhase.LANDED_IDLE || phase == GamePhase.COCKPIT_FLIGHT
        val onFoot = phase == GamePhase.ON_FOOT_SURFACE
        val walking = onFoot && smoothMovement

        updateLeft(left, fresh?.headPosition ?: Vec.ZERO, inCockpit, safeDt)
        val orbOwnsHand = updateOrb(right, inCockpit, safeDt)
        val steeringBlocked = orbOwnsHand || palmMenu.active
        val wasSteering = rightFist.active
        rightFist.updateFist(if (steeringBlocked) null else right, safeDt)
        var pitch = 0.0
        var yaw = 0.0
        // Grace preserves the anchor, but moving a UI pointer must never steer.
        if (rightFist.active && right != null && !right.isPointerPinch()) {
            if (!wasSteering) rightAnchor = right.palmPosition
            val delta = right.palmPosition - rightAnchor
            if (inCockpit) {
                yaw = responseCurve(delta.x) * HAND_STEER_SCALE
                pitch = responseCurve(delta.y) * HAND_STEER_SCALE
            } else if (onFoot) {
                yaw = responseCurve(delta.x)
            }
            val tilt = Vec((delta.x / FULL_TRAVEL_M).coerceIn(-1.0, 1.0), 0.0,
                -(delta.y / FULL_TRAVEL_M).coerceIn(-1.0, 1.0))
            rightAxis = (Vec.UP + tilt * 0.85).unit()
        }
        rightFade = if (steeringBlocked) 0.0 else fade(rightFade, rightFist.active, safeDt)

        val idle = HandGestureOutput.IDLE
        val orbIdle = !orbFloating && deployProgress == 0.0 && knobOffset == Vec.ZERO
        if (!tracked && leftFade == 0.0 && rightFade == 0.0 && orbIdle) return idle

        val delta = if (leftFist.active && (inCockpit || onFoot)) leftLastPalm - leftAnchor else Vec.ZERO
        val leftForward = if (phase == GamePhase.LANDED_IDLE) 0.0 else responseCurve(-delta.z)
        val leftRight = if (walking) responseCurve(delta.x) else 0.0
        val leftLift = when (phase) {
            GamePhase.LANDED_IDLE -> responseCurve(delta.y).coerceAtLeast(0.0)
            GamePhase.COCKPIT_FLIGHT -> responseCurve(delta.y)
            else -> 0.0
        }
        // Spring displacement is purely visual as soon as the grip opens.
        val grabbed = spatialOrbDragging || orbGrabbed
        val orb = if (grabbed) knobOffset else Vec.ZERO
        // Clamp the combined command before scaling so two hands share one cockpit limit.
        val cruiseScale = if (inCockpit) HAND_CRUISE_SCALE else 1.0
        val input = if (!tracked && !grabbed) FlightInputState.IDLE else FlightInputState(
            right = (leftRight + orbResponseCurve(orb.x)).coerceIn(-1.0, 1.0) * cruiseScale,
            lift = if (inCockpit) (leftLift + orbResponseCurve(orb.y)).coerceIn(-1.0, 1.0) * HAND_LIFT_SCALE else 0.0,
            forward = (leftForward + orbResponseCurve(-orb.z)).coerceIn(-1.0, 1.0) * cruiseScale,
            jump = walking && responseCurve(delta.y) > 0.62,
            pitch = pitch,
            yaw = yaw,
            roll = 0.0,
        )
        return HandGestureOutput(
            input = input,
            trackingActive = tracked,
            leftTether = if (leftFade == 0.0) idle.leftTether
                else PinchTetherVisual(true, leftFade, leftAnchor, leftTetherTip),
            rightTether = idle.rightTether,
            palmMenu = if (palmMenu.active && left != null)
                PalmMenuVisual(true, left.palmPosition, left.palmNormal.unit()) else idle.palmMenu,
            teleportAim = idle.teleportAim,
            thrustOrb = if (orbIdle) idle.thrustOrb else ThrustOrbVisual(
                floating = orbFloating, grabbed = grabbed, hovered = orbHovered,
                deployProgress = deployProgress, center = FLOAT_ORB_POS, knobOffset = knobOffset,
            ),
            joystick = if (rightFade == 0.0) idle.joystick
                else JoystickVisual(true, rightFade, rightAnchor, Vec.UP, rightAxis),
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

    private fun HandPoseSample.holdsPinch() = pinchDistance <= 0.056 || (sdkPinchValue ?: 0.0) >= 0.35

    private fun HandPoseSample.isPointerPinch() = middleRingLittleAvgDist > 0.088 && holdsPinch()

    private fun Dwell.updateFist(hand: HandPoseSample?, dt: Double) {
        if (hand == null || hand.palmPosition.y < ACTIVE_DROP_Y) {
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
            keep = !pointerPinch && (distance <= FIST_RELEASE_M || ratio <= FIST_RELEASE_RATIO),
            dt = dt,
        )
    }

    private fun updateLeft(left: HandPoseSample?, head: Vec, inCockpit: Boolean, dt: Double) {
        val wasFisting = leftFist.active
        leftFist.updateFist(left, dt)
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
            leftTetherTip = if (inCockpit) Vec(leftAnchor.x, leftLastPalm.y, leftLastPalm.z) else leftLastPalm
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

    /** Native drag takes priority over optical pickup. Only the initial reach is range limited. */
    private fun updateOrb(right: HandPoseSample?, inCockpit: Boolean, dt: Double): Boolean {
        if (!inCockpit) dockOrb()
        val nearConsole = inCockpit && !palmMenu.active && right != null &&
            right.palmPosition.distanceTo(CONSOLE_ORB_POS) <= CONSOLE_GRAB_RADIUS
        val closing = right != null && right.fourFingerAvgDist < ORB_GRAB_ENGAGE_M
        val holding = right != null && right.fourFingerAvgDist <= ORB_GRAB_RELEASE_M
        // A single pickup cannot also steer or undo a panel stow.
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

        orbHovered = spatialOrbDragging
        if (spatialOrbDragging || !orbFloating || deployProgress <= 0.5 || right == null) {
            orbGrabbed = false
        } else {
            val palmDist = right.palmPosition.distanceTo(FLOAT_ORB_POS)
            val pinchDist = right.pinchPoint.distanceTo(FLOAT_ORB_POS)
            val reach = minOf(palmDist, pinchDist)
            orbHovered = reach <= 0.22
            if (palmMenu.active) {
                orbGrabbed = false
            } else if (orbGrabbed) {
                orbGrabbed = holding || right.holdsPinch()
            } else if (reach <= FLOAT_GRAB_RADIUS &&
                (closing || right.pinchDistance < 0.040 || (right.sdkPinchValue ?: 0.0) >= 0.55)) {
                orbGrabbed = true
                trackPinchPoint = pinchDist < palmDist
                initialGrabPoint = if (trackPinchPoint) right.pinchPoint else right.palmPosition
            }
            if (orbGrabbed) {
                val current = if (trackPinchPoint) right.pinchPoint else right.palmPosition
                knobOffset = (current - initialGrabPoint).limited(ORB_MAX_TRAVEL_M)
            }
        }
        if (!spatialOrbDragging && !orbGrabbed && knobOffset != Vec.ZERO) {
            knobOffset *= exp(-ORB_SPRING_RATE * dt)
            if (knobOffset.length < 1e-4) knobOffset = Vec.ZERO
        }
        return spatialOrbDragging || orbGrabbed || consoleGrip || (nearConsole && !orbFloating)
    }

    /** A tracked fist tolerates briefly missed poses. Tracking loss calls clear immediately. */
    private class Dwell(private val duration: Double, private val releaseGrace: Double = 0.0) {
        var active = false
            private set
        private var elapsed = 0.0

        fun update(engage: Boolean, keep: Boolean, dt: Double) {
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

        fun clear() {
            active = false
            elapsed = 0.0
        }
    }

    companion object {
        private val IDENTITY = Attitude()
        const val ACTIVE_MIN_Y = -0.45
        const val ACTIVE_DROP_Y = -0.52
        const val ACTIVE_MAX_Z = -0.14
        const val FIST_ENGAGE_M = 0.060
        const val FIST_RELEASE_M = 0.076
        const val FIST_ENGAGE_RATIO = 0.82
        const val FIST_RELEASE_RATIO = 1.02
        const val FIST_DWELL_S = 0.07
        const val FIST_RELEASE_GRACE_S = 0.10
        const val OPEN_PALM_MIN_M = 0.090
        const val OPEN_PALM_RELEASE_M = 0.078
        const val PALM_ENGAGE_DOT = 0.78
        const val PALM_RELEASE_DOT = 0.58
        const val PALM_HOLD_S = 0.30
        const val PALM_COOLDOWN_S = 0.45
        const val DEADZONE_M = 0.036
        const val FULL_TRAVEL_M = 0.200
        const val CURVE_EXP = 2.0
        const val HAND_LIFT_SCALE = 0.62
        const val HAND_CRUISE_SCALE = 0.45
        const val HAND_STEER_SCALE = 0.62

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
