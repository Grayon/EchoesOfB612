package com.b612.echoes.physics

import kotlin.math.atan2
import kotlin.math.sqrt

data class SeatedRigPose(val worldPosition: Vec, val worldRotation: Attitude, val yawRadians: Double)

/**
 * Fix the seat to one HMD sample. Subsequent head motion never moves the ship.
 *
 * A positive eye height means the player feels higher. We leave the real eyes alone and
 * lower the entire virtual ship and console in world Y by 18 cm for step +1. Step -1
 * raises the origin by 18 cm, making the player feel lower. The offset is always applied
 * to the original eye position, never accumulated or rotated by the HMD's pitch or roll.
 */
class SeatedOriginCalibrator(seatHeightStep: Int = 0) {
    var seatHeightStep = clampHeightStep(seatHeightStep)
        private set
    var currentPose: SeatedRigPose? = null
        private set
    val calibrated get() = currentPose != null

    private var anchoredEye = Vec.ZERO
    private var recenterPending = true
    var recenterCountdownSeconds: Double = 0.0
        private set

    fun requestRecenter() {
        recenterCountdownSeconds = 0.0
        recenterPending = true
    }

    fun scheduleRecenter(delaySeconds: Double = 1.2) {
        if (!delaySeconds.isFinite() || delaySeconds <= 0.0) {
            requestRecenter()
        } else {
            recenterPending = false
            recenterCountdownSeconds = delaySeconds
        }
    }

    fun tickCountdown(dt: Double): Boolean {
        if (recenterCountdownSeconds <= 0.0) return false
        val safeDt = if (dt.isFinite() && dt > 0.0) dt else 0.0
        recenterCountdownSeconds = (recenterCountdownSeconds - safeDt).coerceAtLeast(0.0)
        if (recenterCountdownSeconds == 0.0) {
            recenterPending = true
            return true
        }
        return false
    }

    fun recenterNow(position: Vec, rotation: Attitude): SeatedRigPose? {
        requestRecenter()
        return onHmdSample(position, rotation)
    }

    fun onHmdSample(position: Vec, rotation: Attitude): SeatedRigPose? {
        if (!recenterPending || !isValidHmdPose(position, rotation)) return null
        val yaw = extractHorizontalYaw(rotation, currentPose?.yawRadians ?: 0.0)
        anchoredEye = position
        recenterPending = false
        return SeatedRigPose(position + offset(), Attitude.axisAngle(Vec.UP, yaw), yaw)
            .also { currentPose = it }
    }

    /**
     * Until tracking is valid, the returned pose is a LOCAL translation under the ONCE
     * anchor with identity rotation. [currentPose] stays null until we have a world pose.
     */
    fun setHeightStep(step: Int): SeatedRigPose? {
        seatHeightStep = clampHeightStep(step)
        val rig = currentPose ?: return SeatedRigPose(offset(), Attitude(), 0.0)
        return rig.copy(worldPosition = anchoredEye + offset()).also { currentPose = it }
    }

    private fun offset() = Vec(0.0, originYOffsetMeters(seatHeightStep), 0.0)

    companion object {
        const val MIN_HEIGHT_STEP = -1
        const val MAX_HEIGHT_STEP = 1
        const val HEIGHT_STEP_METERS = 0.18
        private const val MIN_HORIZONTAL_LENGTH = 1e-3

        fun clampHeightStep(step: Int) = step.coerceIn(MIN_HEIGHT_STEP, MAX_HEIGHT_STEP)
        fun cycleHeightStep(current: Int) =
            if (current >= MAX_HEIGHT_STEP) MIN_HEIGHT_STEP else clampHeightStep(current) + 1

        fun seatHeightLabel(step: Int) = when (clampHeightStep(step)) {
            -1 -> "视角高度 · 偏低 (-18cm)"
            1 -> "视角高度 · 偏高 (+18cm)"
            else -> "视角高度 · 标准坐姿"
        }

        fun eyeHeightOffsetMeters(step: Int) = clampHeightStep(step) * HEIGHT_STEP_METERS
        fun originYOffsetMeters(step: Int) = -clampHeightStep(step) * HEIGHT_STEP_METERS

        private fun Attitude.normSquared() = (xyz dot xyz) + w * w
        private fun Double.validNormSquared() = isFinite() && this > 1e-12

        fun isValidHmdPose(position: Vec, rotation: Attitude): Boolean {
            if (!position.x.isFinite() || !position.y.isFinite() || !position.z.isFinite() ||
                !rotation.normSquared().validNormSquared()) return false
            // Zero position and identity (including -identity) is the provider's cold frame.
            return (position dot position) != 0.0 || (rotation.xyz dot rotation.xyz) != 0.0
        }

        /** Local forward is -Z. At either pole the projected right axis still defines heading. */
        fun extractHorizontalYaw(rotation: Attitude, fallbackYaw: Double = 0.0): Double {
            val fallback = if (fallbackYaw.isFinite()) fallbackYaw else 0.0
            val squared = rotation.normSquared()
            if (!squared.validNormSquared()) return fallback
            val scale = 1.0 / sqrt(squared)
            val unit = Attitude(rotation.xyz * scale, rotation.w * scale)
            var flatFwd = unit.rotate(Vec.FORWARD).copy(y = 0.0)
            if (flatFwd.length < MIN_HORIZONTAL_LENGTH) {
                val flatRight = unit.rotate(Vec.RIGHT).copy(y = 0.0)
                if (flatRight.length < MIN_HORIZONTAL_LENGTH) return fallback
                flatFwd = (Vec.UP cross flatRight).unit()
            }
            return atan2(-flatFwd.x, -flatFwd.z)
        }
    }
}
