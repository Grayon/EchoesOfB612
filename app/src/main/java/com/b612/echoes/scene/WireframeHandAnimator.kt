package com.b612.echoes.scene

import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.Vec
import kotlin.math.PI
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
        liftPhase.toBits() == other.liftPhase.toBits() &&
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
    // Right-hand +X (thumb), +Y (knuckles), +Z (palm) map to up, forward and inward.
    private val thumbsUp = Attitude.axisAngle(Vec.RIGHT, -PI / 2) * Attitude.axisAngle(Vec.UP, -PI / 2)
    // A slight inward turn keeps the cuff and the knuckle arch visible from the seat.
    private val throttleGrip = Attitude.axisAngle(Vec.UP, -.58) * Attitude.axisAngle(Vec.FORWARD, -.31) *
        Attitude.axisAngle(Vec.RIGHT, -PI / 2 + .26) * Attitude.axisAngle(Vec.UP, PI)
    private val orbGrip = Attitude.axisAngle(Vec.UP, .56) * thumbsUp
    private val orbPalm = orbGrip.rotate(Vec(0.0, -.042, -.045))
    private val readyOffset = Vec(.061, -.014, .065)
    private val aim = Attitude.axisAngle(Vec.UP, .82) * Attitude.axisAngle(Vec.RIGHT, -.32) * thumbsUp

    fun evaluate(mode: GestureDemoMode, timeSeconds: Double): WireframeHandDemoFrame {
        val period = when (mode) {
            GestureDemoMode.LEFT_THROTTLE -> 3.6
            GestureDemoMode.RIGHT_THUMBS_UP, GestureDemoMode.RIGHT_FLOATING_ORB -> 4.0
            GestureDemoMode.LEFT_PALM_MENU, GestureDemoMode.SURFACE_TELEPORT -> 3.4
        }
        val remainder = if (timeSeconds.isFinite()) timeSeconds % period else 0.0
        // Stabilize equivalent samples at the loop seam to nanosecond precision.
        val wrapped = if (remainder < 0.0) remainder + period else remainder
        val t = (round(wrapped * 1e9) / 1e9).let { if (it >= period || it == 0.0) 0.0 else it }
        return when (mode) {
            GestureDemoMode.LEFT_THROTTLE -> throttle(t)
            GestureDemoMode.RIGHT_THUMBS_UP -> joystick(t)
            GestureDemoMode.RIGHT_FLOATING_ORB -> orb(t)
            GestureDemoMode.LEFT_PALM_MENU -> menu(t)
            GestureDemoMode.SURFACE_TELEPORT -> teleport(t)
        }
    }

    private fun smoothStep(t: Double, start: Double, end: Double): Double {
        val u = ((t - start) / (end - start)).coerceIn(0.0, 1.0)
        return u * u * (3.0 - 2.0 * u)
    }

    private fun pulse(t: Double, start: Double, peak: Double, release: Double, end: Double) =
        smoothStep(t, start, peak) - smoothStep(t, release, end)

    private fun throttle(t: Double): WireframeHandDemoFrame {
        val phase = smoothStep(t, .05, .85) - 2 * smoothStep(t, 1.15, 2.45) + smoothStep(t, 2.75, 3.55)
        return WireframeHandDemoFrame(
            isLeft = true, handOffset = if (phase == 0.0) Vec.ZERO else Vec(0.0, 0.0, -.075 * phase),
            handRotation = throttleGrip,
            fingerCurls = floatArrayOf(.75f, .94f, .96f, .96f, .94f), thumbAbduct = .18f,
            throttlePhase = phase.toFloat(),
        )
    }

    private fun thumbCurls(open: Float = 0f) = floatArrayOf(
        .02f + .04f * open, .95f - .89f * open, .96f - .90f * open,
        .96f - .90f * open, .95f - .89f * open,
    )

    private fun joystick(t: Double): WireframeHandDemoFrame {
        val yaw = pulse(t, .98, 1.37, 1.55, 1.94) - pulse(t, .06, .45, .63, .98)
        val pitch = pulse(t, 1.94, 2.34, 2.52, 2.92) - pulse(t, 2.92, 3.32, 3.5, 3.94)
        // Back (+Z) pitches up. Use the very same deflection for the thumb and the compass.
        val tilt = Attitude.axisAngle(Vec.FORWARD, yaw * .65) * Attitude.axisAngle(Vec.RIGHT, pitch * .65)
        return WireframeHandDemoFrame(
            isLeft = false, handOffset = Vec.ZERO, handRotation = tilt * thumbsUp,
            fingerCurls = thumbCurls(), thumbAbduct = .90f, highlightThumb = true,
            joystickTilt = Vec(yaw, pitch, 0.0),
        )
    }

    private fun orb(t: Double): WireframeHandDemoFrame {
        val approach = pulse(t, .02, .56, 3.12, 3.92)
        val grip = pulse(t, .56, .92, 2.96, 3.22)
        val curl = (.08 + .64 * grip).toFloat()
        val up = pulse(t, .92, 1.23, 1.38, 1.66)
        val right = pulse(t, 1.66, 1.97, 2.12, 2.40)
        val forward = smoothStep(t, 2.40, 2.73)
        val drag = Vec(right, up, -forward) * .052
        // The ball sits in the cup of the fingers, clear of the palm mesh. Once released,
        // the hand withdraws independently while the knob overshoots neutral by 3 mm.
        val hand = orbPalm + readyOffset * (1.0 - approach) + drag * (1.0 - smoothStep(t, 3.12, 3.8))
        val spring = 1.0 - smoothStep(t, 3.04, 3.45) - .06 * pulse(t, 3.41, 3.52, 3.52, 3.73)
        return WireframeHandDemoFrame(
            isLeft = false, handOffset = hand, handRotation = orbGrip,
            fingerCurls = FloatArray(5) { curl },
            thumbAbduct = (.56 - .29 * grip).toFloat(),
            orbVisible = true, orbGrabbed = curl >= .60f,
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

    private fun teleport(t: Double): WireframeHandDemoFrame {
        val open = pulse(t, 1.27, 1.61, 2.43, 2.93).toFloat()
        return WireframeHandDemoFrame(
            isLeft = false, handOffset = Vec(.057, .022, .034), handRotation = aim,
            fingerCurls = thumbCurls(open), thumbAbduct = .90f - .35f * open, highlightThumb = true,
            teleportArcAlpha = (1.0 - pulse(t, 1.47, 1.65, 2.87, 3.14)).toFloat(),
            teleportFlash = pulse(t, 1.54, 1.61, 1.64, 2.18).toFloat(),
        )
    }
}
