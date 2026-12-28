package com.b612.echoes.scene

import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.Vec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.round

/** Palm at the origin, fingers along +Y, palm surface facing +Z. Curls run from thumb to little. */
data class WireframeHandDemoFrame(
    val isLeft: Boolean,
    val handOffset: Vec,
    val handRotation: Attitude,
    val fingerCurls: FloatArray,
    val thumbAbduct: Float,
    val highlightThumb: Boolean = false,
    val throttlePhase: Float = 0f,
    val liftPhase: Float = 0f,
    val strafePhase: Float = 0f,
    val joystickTilt: Vec = Vec.ZERO,
    val orbVisible: Boolean = false,
    val orbGrabbed: Boolean = false,
    val orbKnobOffset: Vec = Vec.ZERO,
    val palmMenuPopup: Float = 0f,
    val teleportArcAlpha: Float = 0f,
    val teleportFlash: Float = 0f,
) {
    override fun equals(other: Any?): Boolean = this === other || other is WireframeHandDemoFrame &&
        isLeft == other.isLeft && handOffset == other.handOffset && handRotation == other.handRotation &&
        fingerCurls.contentEquals(other.fingerCurls) && thumbAbduct.toBits() == other.thumbAbduct.toBits() &&
        highlightThumb == other.highlightThumb && throttlePhase.toBits() == other.throttlePhase.toBits() &&
        liftPhase.toBits() == other.liftPhase.toBits() && strafePhase.toBits() == other.strafePhase.toBits() &&
        joystickTilt == other.joystickTilt && orbVisible == other.orbVisible && orbGrabbed == other.orbGrabbed &&
        orbKnobOffset == other.orbKnobOffset && palmMenuPopup.toBits() == other.palmMenuPopup.toBits() &&
        teleportArcAlpha.toBits() == other.teleportArcAlpha.toBits() && teleportFlash.toBits() == other.teleportFlash.toBits()

    override fun hashCode(): Int {
        var hash = isLeft.hashCode()
        hash = 31 * hash + handOffset.hashCode()
        hash = 31 * hash + handRotation.hashCode()
        hash = 31 * hash + fingerCurls.contentHashCode()
        hash = 31 * hash + thumbAbduct.hashCode()
        hash = 31 * hash + highlightThumb.hashCode()
        hash = 31 * hash + throttlePhase.hashCode()
        hash = 31 * hash + liftPhase.hashCode()
        hash = 31 * hash + strafePhase.hashCode()
        hash = 31 * hash + joystickTilt.hashCode()
        hash = 31 * hash + orbVisible.hashCode()
        hash = 31 * hash + orbGrabbed.hashCode()
        hash = 31 * hash + orbKnobOffset.hashCode()
        hash = 31 * hash + palmMenuPopup.hashCode()
        hash = 31 * hash + teleportArcAlpha.hashCode()
        return 31 * hash + teleportFlash.hashCode()
    }
}

/** Samples absolute simulation time so a pause, a dropped frame or a page change needs no catch-up. */
object WireframeHandAnimator {
    internal const val ORB_TRAVEL = .052

    // A slight inward turn keeps the cuff and the knuckle arch visible from the seat.
    private val throttleGrip = Attitude.axisAngle(Vec.UP, -.58) * Attitude.axisAngle(Vec.FORWARD, -.31) *
        Attitude.axisAngle(Vec.RIGHT, -PI / 2 + .26) * Attitude.axisAngle(Vec.UP, PI)
    // Reflect the rotation across X, matching the mirrored digit bases in the rig.
    private val steeringGrip = with(throttleGrip) { Attitude(Vec(xyz.x, -xyz.y, -xyz.z), w) }
    private fun fist() = floatArrayOf(.75f, .94f, .96f, .96f, .94f)

    private val orbGrip = Attitude.axisAngle(Vec.UP, .56) * Attitude.axisAngle(Vec.RIGHT, -PI / 2) *
        Attitude.axisAngle(Vec.UP, -PI / 2)
    // Place the 13 mm knob between the thumb and index pads of the magnified hand.
    private val orbPalm = orbGrip.rotate(Vec(-.027, -.040, -.091))
    private val readyOffset = Vec(.066, -.010, .039)

    fun evaluate(mode: GestureDemoMode, timeSeconds: Double): WireframeHandDemoFrame {
        val period = when (mode) {
            GestureDemoMode.LEFT_THROTTLE -> 5.2
            GestureDemoMode.RIGHT_THUMBS_UP, GestureDemoMode.RIGHT_FLOATING_ORB -> 4.0
            GestureDemoMode.LEFT_PALM_MENU, GestureDemoMode.SURFACE_TELEPORT -> 3.4
        }
        val remainder = if (timeSeconds.isFinite()) timeSeconds % period else 0.0
        // Stabilize equivalent samples at the loop seam to nanosecond precision.
        val wrapped = if (remainder < 0.0) remainder + period else remainder
        val t = (round(wrapped * 1e9) / 1e9).let { if (it >= period || it == 0.0) 0.0 else it }
        return when (mode) {
            GestureDemoMode.LEFT_THROTTLE -> throttle(t)
            GestureDemoMode.RIGHT_THUMBS_UP -> steer(t)
            GestureDemoMode.RIGHT_FLOATING_ORB -> orb(t)
            GestureDemoMode.LEFT_PALM_MENU -> menu(t)
            GestureDemoMode.SURFACE_TELEPORT -> walkAndTurn(t)
        }
    }

    private fun smoothStep(t: Double, start: Double, end: Double): Double {
        val u = ((t - start) / (end - start)).coerceIn(0.0, 1.0)
        return u * u * (3.0 - 2.0 * u)
    }

    private fun pulse(t: Double, start: Double, peak: Double, release: Double, end: Double) =
        smoothStep(t, start, peak) - smoothStep(t, release, end)

    private fun throttle(t: Double): WireframeHandDemoFrame {
        // Demonstrate true 6-axis omnidirectional pulls from the locked amber center anchor:
        // up (+Y) -> forward (-Z) -> right (+X) -> back (+Z), returning cleanly to origin between pulls.
        val lift = pulse(t, .08, .56, .80, 1.24)
        val push = pulse(t, 1.32, 1.80, 2.04, 2.48)
        val strafe = pulse(t, 2.56, 3.04, 3.28, 3.72)
        val pull = pulse(t, 3.80, 4.28, 4.52, 5.08)
        val throttle = push - pull
        return WireframeHandDemoFrame(
            isLeft = true, handRotation = throttleGrip,
            handOffset = Vec.RIGHT * (.066 * strafe) + Vec.UP * (.068 * lift) + Vec.FORWARD * (.072 * throttle),
            fingerCurls = fist(), thumbAbduct = .18f,
            liftPhase = lift.toFloat(), throttlePhase = throttle.toFloat(), strafePhase = strafe.toFloat(),
        )
    }

    private fun steer(t: Double): WireframeHandDemoFrame {
        val yaw = pulse(t, .98, 1.37, 1.55, 1.94) - pulse(t, .06, .45, .63, .98)
        val pitch = pulse(t, 1.94, 2.34, 2.52, 2.92) - pulse(t, 2.92, 3.32, 3.5, 3.94)
        val tilt = Vec(yaw, pitch, 0.0)
        return WireframeHandDemoFrame(
            isLeft = false, handRotation = steeringGrip, handOffset = tilt * .052,
            fingerCurls = fist(), thumbAbduct = .18f, joystickTilt = tilt,
        )
    }

    private fun orb(t: Double): WireframeHandDemoFrame {
        val approach = pulse(t, .04, .56, 3.16, 3.92)
        val grip = pulse(t, .56, .90, 2.96, 3.22)
        val up = pulse(t, .98, 1.26, 1.38, 1.66)
        val right = pulse(t, 1.66, 1.97, 2.12, 2.40)
        val forward = smoothStep(t, 2.40, 2.73)
        val drag = Vec(right, up, -forward) * ORB_TRAVEL
        // Finish the reach while cupping the knob. The fingers open before the spring
        // returns the knob independently of the retreating wrist, with 3 mm of overshoot.
        val reach = .65 * approach + .35 * grip
        val hand = orbPalm + readyOffset * (1.0 - reach) + drag * (1.0 - smoothStep(t, 3.12, 3.8))
        val spring = 1.0 - smoothStep(t, 3.10, 3.48) - .06 * pulse(t, 3.44, 3.56, 3.56, 3.78)
        fun curl(closed: Double) = (.08 + (closed - .08) * grip).toFloat()
        return WireframeHandDemoFrame(
            isLeft = false, handOffset = hand, handRotation = orbGrip,
            fingerCurls = floatArrayOf(curl(.60), curl(.60), curl(.70), curl(.75), curl(.79)),
            thumbAbduct = (.58 - .16 * grip).toFloat(),
            orbVisible = true, orbGrabbed = grip == 1.0,
            orbKnobOffset = if (spring == 0.0 || drag.length == 0.0) Vec.ZERO else drag * spring,
        )
    }

    private fun menu(t: Double): WireframeHandDemoFrame {
        val turn = pulse(t, .14, 1.12, 2.37, 3.31)
        // Rotate about the wrist while raising the fingers. The palm turns inward through +X.
        val rotation = Attitude.axisAngle(Vec.RIGHT, -PI / 2 + (PI / 2 - .22) * turn) *
            Attitude.axisAngle(Vec.UP, PI * (1.0 - turn))
        return WireframeHandDemoFrame(
            isLeft = true, handOffset = Vec.ZERO, handRotation = rotation,
            fingerCurls = floatArrayOf(.06f, .05f, .05f, .05f, .05f), thumbAbduct = .55f,
            palmMenuPopup = pulse(t, .94, 1.39, 2.12, 2.45).toFloat(),
        )
    }

    private fun walkAndTurn(t: Double): WireframeHandDemoFrame {
        val walk = pulse(t, .06, .55, .86, 1.35)
        val turn = pulse(t, 2.40, 2.77, 2.97, 3.34) - pulse(t, 1.46, 1.83, 2.03, 2.40)
        return WireframeHandDemoFrame(
            isLeft = false, handRotation = steeringGrip,
            handOffset = Vec.FORWARD * (.062 * walk) + Vec.RIGHT * (.052 * turn),
            fingerCurls = fist(), thumbAbduct = .18f,
            teleportArcAlpha = walk.toFloat(), teleportFlash = abs(turn).toFloat(),
        )
    }
}
