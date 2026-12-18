package com.b612.echoes.input

import com.b612.echoes.model.GamePhase
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.Vec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sign

/** Single-hand pose already converted into SeatedOrigin / cockpit local space (metres, Y-up, -Z forward). */
data class HandPoseSample(
    val pinchPoint: Vec,
    val pinchDistance: Double,
    val sdkPinchValue: Double? = null,
    val palmPosition: Vec,
    val palmNormal: Vec,
    val knuckleAxis: Vec, // (indexProximal - littleProximal) for twist roll measurement
    val middleRingLittleAvgDist: Double,
    val fourFingerAvgDist: Double,
    val aimOrigin: Vec? = null,
    val aimDirection: Vec? = null,
) {
    fun isFinite(): Boolean =
        pinchPoint.isFinite() &&
            palmPosition.isFinite() &&
            palmNormal.isFinite() &&
            knuckleAxis.isFinite() &&
            pinchDistance.isFinite() &&
            middleRingLittleAvgDist.isFinite() &&
            fourFingerAvgDist.isFinite() &&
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

/** Minimal 3D visual tether rendered ONLY while pinching (plus short fade-out). */
data class PinchTetherVisual(
    val active: Boolean = false,
    val alpha: Double = 0.0,
    val anchor: Vec = Vec.ZERO,
    val tip: Vec = Vec.ZERO,
)

/** State of the left-hand palm flip micro-menu (zero permanent floating HUD). */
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
) {
    companion object {
        val IDLE = HandGestureOutput()
    }
}

/**
 * Pure Kotlin rodless hand-gesture flight controller ("Dynamic Air-Anchor").
 *
 * - Left pinch + 3D drag -> 6DoF linear thrust (deadzone 2cm, full at 12cm, curve x^1.8); release coasts.
 * - Left fist held -> velocity brake / match relative velocity.
 * - Left palm flipped toward eyes (> 0.25s) -> reveals compact palm micro-menu.
 * - Right pinch + planar drag -> yaw (X) & pitch (Y), plus simultaneous wrist-twist roll (+/-20..65 deg).
 * - Right quick pinch tap (< 0.28s, < 2.2cm) -> contextual interact (direct board / direct disembark).
 * - On foot: left pinch-drag walks smoothly; right pinch-hold aims ground teleport reticle, release teleports.
 * - Tracking drop / stale timestamps (> 0.20s) immediately drop anchors to zero unintended thrust or spin.
 */
class HandGestureFlight {
    private var lastTimestampNanos: Long = -1L
    private var staleSeconds: Double = 0.0

    // Left hand state
    private var leftPinching = false
    private var leftAnchor = Vec.ZERO
    private var leftLastTip = Vec.ZERO
    private var leftFade = 0.0
    private var leftFistCandidate = 0.0
    private var leftFisting = false
    private var palmFlipHold = 0.0
    private var palmMenuOpen = false

    // Right hand state
    private var rightPinching = false
    private var rightAnchor = Vec.ZERO
    private var rightLastTip = Vec.ZERO
    private var rightFade = 0.0
    private var rightBaseBank = Vec.RIGHT
    private var rightPinchDuration = 0.0
    private var rightMaxTravel = 0.0
    private var rightCanTeleport = false
    private var pendingTeleportOffset: Vec? = null

    fun reset() {
        lastTimestampNanos = -1L
        staleSeconds = 0.0
        releaseAllOnTrackingLoss(FADE_DURATION)
    }

    fun update(
        frame: HandTrackingFrame?,
        phase: GamePhase,
        playerLocalPos: Vec,
        playerLocalYaw: Double,
        dt: Double,
        smoothMovement: Boolean = false,
        surfaceBasis: Attitude = IDENTITY,
    ): HandGestureOutput {
        val safeDt = dt.coerceIn(0.0, 0.1)
        if (frame == null || frame.timestampNanos <= 0L) {
            return lostTracking(safeDt)
        }
        if (frame.timestampNanos == lastTimestampNanos) {
            staleSeconds += safeDt
        } else {
            lastTimestampNanos = frame.timestampNanos
            staleSeconds = 0.0
        }
        if (staleSeconds > STALE_TIMEOUT) {
            return lostTracking(safeDt)
        }

        val left = frame.left?.takeIf { it.isFinite() }
        val right = frame.right?.takeIf { it.isFinite() }
        if (left == null && right == null) return lostTracking(safeDt)
        val headPos = frame.headPosition

        // --- LEFT HAND: Fist (brake), Palm Flip (micro-menu), Pinch Air-Anchor (6DoF thrust / walk) ---
        var thrustRight = 0.0
        var thrustLift = 0.0
        var thrustForward = 0.0
        var brake = false
        var palmPos = Vec.ZERO
        var palmNorm = Vec.UP

        if (left == null) {
            leftPinching = false
            leftFistCandidate = 0.0
            leftFisting = false
            palmFlipHold = 0.0
            palmMenuOpen = false
            leftFade = (leftFade - safeDt / FADE_DURATION).coerceAtLeast(0.0)
        } else {
            palmPos = left.palmPosition
            palmNorm = left.palmNormal.unit()

            // 1. Fist detection (with dwell & hysteresis)
            if (leftFisting) {
                if (left.fourFingerAvgDist > FIST_RELEASE_M) {
                    leftFisting = false
                    leftFistCandidate = 0.0
                }
            } else if (left.fourFingerAvgDist < FIST_ENGAGE_M) {
                leftFistCandidate += safeDt
                if (leftFistCandidate >= FIST_DWELL_S) {
                    leftFisting = true
                    leftPinching = false
                }
            } else {
                leftFistCandidate = 0.0
            }

            // 2. Palm flip toward HMD (blocked while fisting or pinching)
            val toHead = (headPos - left.palmPosition).unit()
            val facingDot = if (toHead.length > 0.5) palmNorm dot toHead else 0.0
            if (leftFisting || leftPinching) {
                palmFlipHold = 0.0
                palmMenuOpen = false
            } else if (palmMenuOpen) {
                if (facingDot < PALM_RELEASE_DOT) {
                    palmMenuOpen = false
                    palmFlipHold = 0.0
                }
            } else if (facingDot > PALM_ENGAGE_DOT) {
                palmFlipHold += safeDt
                if (palmFlipHold >= PALM_HOLD_S) {
                    palmMenuOpen = true
                }
            } else {
                palmFlipHold = 0.0
            }

            // 3. Left pinch Air-Anchor (disabled while fisting or palm menu open)
            if (leftFisting || palmMenuOpen) {
                leftPinching = false
            } else if (leftPinching) {
                if (isPinchReleased(left)) {
                    leftPinching = false
                }
            } else if (isPinchEngaged(left)) {
                leftPinching = true
                leftAnchor = left.pinchPoint
            }

            if (leftPinching) {
                leftLastTip = left.pinchPoint
                leftFade = 1.0
                val delta = left.pinchPoint - leftAnchor
                thrustRight = responseCurve(delta.x)
                thrustLift = responseCurve(delta.y)
                thrustForward = responseCurve(-delta.z)
            } else {
                leftFade = (leftFade - safeDt / FADE_DURATION).coerceAtLeast(0.0)
            }
            brake = leftFisting && (phase == GamePhase.COCKPIT_FLIGHT)
        }

        // --- RIGHT HAND: Pinch Air-Anchor (Pitch/Yaw + Wrist-Twist Roll), Quick Tap Interact, On-Foot Teleport ---
        var pitch = 0.0
        var yaw = 0.0
        var roll = 0.0
        var interact = false
        var teleportTarget: Vec? = null
        var teleportVisual = HandGestureOutput.IDLE.teleportAim

        val onFoot = phase == GamePhase.ON_FOOT_SURFACE
        if (!onFoot || smoothMovement) {
            rightCanTeleport = false
            pendingTeleportOffset = null
        }
        if (right == null || palmMenuOpen) {
            rightPinching = false
            rightCanTeleport = false
            rightPinchDuration = 0.0
            rightMaxTravel = 0.0
            pendingTeleportOffset = null
            rightFade = (rightFade - safeDt / FADE_DURATION).coerceAtLeast(0.0)
        } else {
            val wasPinching = rightPinching
            if (rightPinching) {
                if (isPinchReleased(right)) {
                    rightPinching = false
                }
            } else if (isPinchEngaged(right)) {
                rightPinching = true
                rightCanTeleport = onFoot && !smoothMovement
                rightAnchor = right.pinchPoint
                rightBaseBank = projectBankAxis(right.knuckleAxis)
                rightPinchDuration = 0.0
                rightMaxTravel = 0.0
                pendingTeleportOffset = null
            }

            if (rightPinching) {
                rightLastTip = right.pinchPoint
                rightFade = 1.0
                rightPinchDuration += safeDt
                val delta = right.pinchPoint - rightAnchor
                rightMaxTravel = maxOf(rightMaxTravel, delta.length)

                if (onFoot) {
                    if (smoothMovement) {
                        yaw = responseCurve(delta.x)
                    } else if (rightCanTeleport &&
                        (rightPinchDuration > TAP_MAX_DURATION || rightMaxTravel > TAP_MAX_TRAVEL_M)) {
                        val hit = projectDeckTeleport(right)
                        pendingTeleportOffset = hit
                        if (hit != null) {
                            teleportVisual = TeleportAimVisual(active = true, localOffsetFromEye = hit)
                        }
                    }
                } else {
                    yaw = responseCurve(delta.x)
                    pitch = responseCurve(delta.y)
                    val currentBank = projectBankAxis(right.knuckleAxis)
                    val twistRad = signedTwistRadians(rightBaseBank, currentBank)
                    roll = rollResponseCurve(twistRad)
                }
            } else {
                if (wasPinching) {
                    if (rightPinchDuration <= TAP_MAX_DURATION && rightMaxTravel <= TAP_MAX_TRAVEL_M) {
                        interact = true
                    } else if (onFoot && !smoothMovement && pendingTeleportOffset != null) {
                        // Preserve heading and tilt even after walking over a pole.
                        val offset = pendingTeleportOffset!!
                        val cosY = kotlin.math.cos(playerLocalYaw)
                        val sinY = kotlin.math.sin(playerLocalYaw)
                        val shipDx = cosY * offset.x + sinY * offset.z
                        val shipDz = -sinY * offset.x + cosY * offset.z
                        teleportTarget = playerLocalPos + surfaceBasis.rotate(Vec(shipDx, 0.0, shipDz))
                    }
                }
                rightPinchDuration = 0.0
                rightMaxTravel = 0.0
                pendingTeleportOffset = null
                rightFade = (rightFade - safeDt / FADE_DURATION).coerceAtLeast(0.0)
            }
        }

        val input = FlightInputState(
            right = if (onFoot && !smoothMovement) 0.0 else thrustRight,
            lift = if (phase == GamePhase.COCKPIT_FLIGHT || phase == GamePhase.LANDED_IDLE) thrustLift else 0.0,
            forward = if (onFoot && !smoothMovement) 0.0 else thrustForward,
            jump = onFoot && smoothMovement && thrustLift > .58,
            pitch = pitch,
            yaw = yaw,
            roll = roll,
            brake = brake,
            interact = interact,
            teleportTarget = teleportTarget,
        )
        return buildOutput(
            input = input,
            palmInfo = if (palmMenuOpen) palmPos to palmNorm else null,
            teleportVisual = teleportVisual,
            trackingActive = true,
        )
    }

    private fun lostTracking(dt: Double): HandGestureOutput {
        releaseAllOnTrackingLoss(dt)
        if (leftFade == 0.0 && rightFade == 0.0) return HandGestureOutput.IDLE
        return buildOutput(FlightInputState.IDLE, null, trackingActive = false)
    }

    private fun releaseAllOnTrackingLoss(dt: Double) {
        leftPinching = false
        rightPinching = false
        leftFistCandidate = 0.0
        leftFisting = false
        palmFlipHold = 0.0
        palmMenuOpen = false
        rightPinchDuration = 0.0
        rightMaxTravel = 0.0
        rightCanTeleport = false
        pendingTeleportOffset = null
        leftFade = (leftFade - dt / FADE_DURATION).coerceAtLeast(0.0)
        rightFade = (rightFade - dt / FADE_DURATION).coerceAtLeast(0.0)
    }

    private fun buildOutput(
        input: FlightInputState,
        palmInfo: Pair<Vec, Vec>?,
        teleportVisual: TeleportAimVisual = HandGestureOutput.IDLE.teleportAim,
        trackingActive: Boolean,
    ) = HandGestureOutput(
        input = input,
        leftTether = if (leftFade == 0.0) HandGestureOutput.IDLE.leftTether
            else PinchTetherVisual(leftPinching || leftFade > 0.01, leftFade, leftAnchor, leftLastTip),
        rightTether = if (rightFade == 0.0) HandGestureOutput.IDLE.rightTether
            else PinchTetherVisual(rightPinching || rightFade > 0.01, rightFade, rightAnchor, rightLastTip),
        palmMenu = if (palmInfo != null) PalmMenuVisual(true, palmInfo.first, palmInfo.second)
            else HandGestureOutput.IDLE.palmMenu,
        teleportAim = teleportVisual,
        trackingActive = trackingActive,
    )

    private fun isPinchEngaged(hand: HandPoseSample): Boolean {
        if (hand.middleRingLittleAvgDist <= ANTI_FIST_MIN_DIST_M) return false
        val byDist = hand.pinchDistance < PINCH_ENGAGE_M
        val bySdk = hand.sdkPinchValue != null && hand.sdkPinchValue >= SDK_PINCH_ENGAGE
        return byDist || bySdk
    }

    private fun isPinchReleased(hand: HandPoseSample): Boolean {
        val byDist = hand.pinchDistance > PINCH_RELEASE_M
        val bySdk = hand.sdkPinchValue == null || hand.sdkPinchValue <= SDK_PINCH_RELEASE
        return byDist && bySdk
    }

    private fun projectDeckTeleport(right: HandPoseSample): Vec? {
        val origin = right.aimOrigin ?: right.pinchPoint
        val dir = (right.aimDirection ?: Vec.FORWARD).unit()
        // Ballistic range on the tangent plane. Locomotion resolves the actual
        // terrain height and normal both for the preview and on release.
        if (dir.y > .7 || dir.length < .5) return null
        val velocity = dir * 7.0 + Vec.UP * 2.0
        val discriminant = velocity.y * velocity.y + 2 * 9.8 * (origin.y + EYE_HEIGHT_M)
        if (discriminant <= 0.0) return null
        val t = (velocity.y + kotlin.math.sqrt(discriminant)) / 9.8
        val hit = (origin + velocity * t).copy(y = 0.0).limited(MAX_TELEPORT_RANGE_M)
        if (hypot(hit.x, hit.z) < .2) return null
        return Vec(hit.x, -EYE_HEIGHT_M, hit.z)
    }

    companion object {
        private val IDENTITY = Attitude()
        const val PINCH_ENGAGE_M = 0.028
        const val PINCH_RELEASE_M = 0.042
        const val SDK_PINCH_ENGAGE = 0.80
        const val SDK_PINCH_RELEASE = 0.45
        const val ANTI_FIST_MIN_DIST_M = 0.058
        const val FIST_ENGAGE_M = 0.055
        const val FIST_RELEASE_M = 0.072
        const val FIST_DWELL_S = 0.08
        const val PALM_ENGAGE_DOT = 0.72
        const val PALM_RELEASE_DOT = 0.52
        const val PALM_HOLD_S = 0.25
        const val DEADZONE_M = 0.020
        const val FULL_TRAVEL_M = 0.120
        const val CURVE_EXP = 1.8
        const val ROLL_DEADZONE_RAD = 20.0 * PI / 180.0
        const val ROLL_FULL_RAD = 65.0 * PI / 180.0
        const val TAP_MAX_DURATION = 0.28
        const val TAP_MAX_TRAVEL_M = 0.022
        const val STALE_TIMEOUT = 0.20
        const val FADE_DURATION = 0.15
        const val EYE_HEIGHT_M = 1.43
        const val MAX_TELEPORT_RANGE_M = 10.0

        fun responseCurve(displacementMeters: Double): Double {
            val mag = abs(displacementMeters)
            if (mag <= DEADZONE_M) return 0.0
            val norm = ((mag - DEADZONE_M) / (FULL_TRAVEL_M - DEADZONE_M)).coerceIn(0.0, 1.0)
            return sign(displacementMeters) * norm.pow(CURVE_EXP)
        }

        fun rollResponseCurve(twistRadians: Double): Double {
            val mag = abs(twistRadians)
            if (mag <= ROLL_DEADZONE_RAD) return 0.0
            val norm = ((mag - ROLL_DEADZONE_RAD) / (ROLL_FULL_RAD - ROLL_DEADZONE_RAD)).coerceIn(0.0, 1.0)
            return sign(twistRadians) * norm.pow(1.5)
        }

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
