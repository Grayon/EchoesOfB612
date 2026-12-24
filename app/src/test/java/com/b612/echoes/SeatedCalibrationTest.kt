package com.b612.echoes

import com.b612.echoes.content.gestureGuideStage
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.SeatedOriginCalibrator
import com.b612.echoes.physics.ShipFlightPhysics
import com.b612.echoes.physics.Vec
import com.b612.echoes.platform.SavedProgress
import com.b612.echoes.scene.HudTelemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeatedCalibrationTest {
    private val eye = Vec(0.32, 1.18, -0.47)

    private fun assertVec(expected: Vec, actual: Vec) {
        assertEquals(expected.x, actual.x, 1e-9)
        assertEquals(expected.y, actual.y, 1e-9)
        assertEquals(expected.z, actual.z, 1e-9)
    }

    @Test fun rolledAndPitchedHeadLevelsTheSeatWithoutChangingHeading() {
        for (yaw in listOf(-161.0, -52.0, 0.0, 106.0)) {
            for (pitch in listOf(-35.0, 40.0)) for (roll in listOf(-25.0, 25.0)) {
                val head = Attitude.axisAngle(Vec.UP, Math.toRadians(yaw)) *
                    Attitude.axisAngle(Vec.RIGHT, Math.toRadians(pitch)) *
                    Attitude.axisAngle(Vec.FORWARD, Math.toRadians(roll))
                val projected = head.rotate(Vec.FORWARD).copy(y = 0.0).unit()
                // Orientation must also survive a non-unit quaternion of opposite sign.
                val scaled = Attitude(head.xyz * -3.2, head.w * -3.2)
                val rig = requireNotNull(SeatedOriginCalibrator().onHmdSample(eye, scaled))
                assertEquals(Math.toRadians(yaw), rig.yawRadians, 1e-9)
                assertVec(Vec.UP, rig.worldRotation.rotate(Vec.UP))
                assertVec(projected, rig.worldRotation.rotate(Vec.FORWARD))
                assertVec(eye, rig.worldPosition)
            }
        }
    }

    @Test fun verticalGazeUsesRightAxisAtBothPoles() {
        for (pitch in listOf(-90.0, 90.0, 89.999, -89.999)) {
            val heading = Attitude.axisAngle(Vec.UP, -.83)
            val head = heading * Attitude.axisAngle(Vec.RIGHT, Math.toRadians(pitch))
            val yaw = SeatedOriginCalibrator.extractHorizontalYaw(head, fallbackYaw = 1.2)
            assertTrue(yaw.isFinite())
            assertEquals(-.83, yaw, 1e-9)
            val leveled = Attitude.axisAngle(Vec.UP, yaw)
            assertVec(heading.rotate(Vec.FORWARD), leveled.rotate(Vec.FORWARD))
            assertVec(Vec.UP, leveled.rotate(Vec.UP))
        }
    }

    @Test fun higherEyesLowerTheWorldAndHeightChangesNeverAccumulate() {
        val seat = SeatedOriginCalibrator()
        val labels = listOf("视角高度 · 偏低 (-18cm)", "视角高度 · 标准坐姿", "视角高度 · 偏高 (+18cm)")
        val yaw = Attitude.axisAngle(Vec.UP, .71)
        seat.onHmdSample(eye, yaw)
        assertNull(seat.onHmdSample(eye + Vec.RIGHT, Attitude()))
        for (step in listOf(1, -1, 0, 1, 1, 0)) {
            val offset = step * .18
            assertEquals(offset, SeatedOriginCalibrator.eyeHeightOffsetMeters(step), 1e-9)
            assertEquals(-offset, SeatedOriginCalibrator.originYOffsetMeters(step), 1e-9)
            assertEquals(labels[step + 1], SeatedOriginCalibrator.seatHeightLabel(step))
            val rig = requireNotNull(seat.setHeightStep(step))
            assertEquals(rig, seat.currentPose)
            assertEquals(step, seat.seatHeightStep)
            assertVec(eye - Vec.UP * offset, rig.worldPosition)
            assertVec(yaw.rotate(Vec.FORWARD), rig.worldRotation.rotate(Vec.FORWARD))
        }
        assertEquals(listOf(1, -1, 0), listOf(0, 1, -1).map(SeatedOriginCalibrator::cycleHeightStep))
        assertEquals(-1, SeatedOriginCalibrator.clampHeightStep(Int.MIN_VALUE))
        assertEquals(1, SeatedOriginCalibrator.clampHeightStep(Int.MAX_VALUE))
        assertVec(eye - Vec.UP * .18, requireNotNull(seat.setHeightStep(99)).worldPosition)
        assertEquals(1, seat.seatHeightStep)
    }

    @Test fun coldFramesStayLocalAndInvalidSamplesCannotConsumeARecenter() {
        val seat = SeatedOriginCalibrator()
        val local = requireNotNull(seat.setHeightStep(-4))
        assertVec(Vec.UP * .18, local.worldPosition)
        assertEquals(Attitude(), local.worldRotation)
        assertNull(seat.onHmdSample(Vec.ZERO, Attitude()))
        assertNull(seat.onHmdSample(Vec.ZERO, Attitude(w = -1.0)))
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertNull(seat.onHmdSample(eye.copy(x = bad), Attitude()))
            assertNull(seat.onHmdSample(eye.copy(y = bad), Attitude()))
            assertNull(seat.onHmdSample(eye.copy(z = bad), Attitude()))
        }
        for (invalid in listOf(Attitude(w = 0.0), Attitude(w = 1e-14), Attitude(w = Double.NaN),
            Attitude(Vec(Double.POSITIVE_INFINITY, .3, .2)), Attitude(Vec(.3, .2, Double.NaN)))) {
            assertNull(seat.onHmdSample(eye, invalid))
            assertEquals(.47, SeatedOriginCalibrator.extractHorizontalYaw(invalid, .47), 0.0)
        }
        assertFalse(seat.calibrated)
        assertNull(seat.currentPose)
        val original = requireNotNull(seat.onHmdSample(eye, Attitude()))
        assertTrue(seat.calibrated)
        assertVec(eye + Vec.UP * .18, original.worldPosition)
        val newEye = Vec(-.9, 1.35, 1.22)
        val turned = Attitude.axisAngle(Vec.UP, -1.21)
        assertNull(seat.onHmdSample(newEye, turned))
        seat.requestRecenter()
        assertNull(seat.onHmdSample(Vec.ZERO, Attitude()))
        assertEquals(original, seat.currentPose)
        val moved = requireNotNull(seat.onHmdSample(newEye, turned))
        assertEquals(-1.21, moved.yawRadians, 1e-9)
        assertVec(newEye + Vec.UP * .18, moved.worldPosition)
        assertNull(seat.onHmdSample(eye, Attitude()))
        assertVec(newEye, requireNotNull(seat.setHeightStep(0)).worldPosition)
        assertVec(Vec.ZERO, requireNotNull(seat.recenterNow(Vec.ZERO, turned)).worldPosition)
    }

    @Test fun preferencesKeepOnlyClampedIntegerHeightAndBooleanDismissal() {
        val initial = ShipFlightPhysics.onPier()
        val defaults = SavedProgress.from(initial)
        assertEquals(0, defaults.seatHeightStep)
        assertFalse(defaults.guideDismissed)
        for (step in listOf(Int.MIN_VALUE, -1, 0, 1, Int.MAX_VALUE)) {
            val loaded = SavedProgress.read(mapOf("seat_height_step" to step, "guide_dismissed" to true))
            assertEquals(step.coerceIn(-1, 1), loaded.seatHeightStep)
            assertTrue(loaded.guideDismissed)
            assertEquals(loaded, SavedProgress.from(loaded.restore(initial), step, true))
        }
        for (malformed in listOf(true, "1", 1.0, 1L, null)) {
            val loaded = SavedProgress.read(mapOf("seat_height_step" to malformed, "guide_dismissed" to true))
            assertEquals(defaults.copy(guideDismissed = true), loaded)
        }
        for (malformed in listOf(1, "true", null)) {
            val loaded = SavedProgress.read(mapOf("seat_height_step" to -1, "guide_dismissed" to malformed))
            assertEquals(defaults.copy(seatHeightStep = -1), loaded)
        }
    }

    @Test fun guideFollowsTheJourneyAndLandingTakesPrecedenceOverNavigation() {
        val pier = HudTelemetry(surfaceName = Solar.home.displayName, canBoard = true)
        assertEquals(0, gestureGuideStage(HudTelemetry()))
        assertEquals(0, gestureGuideStage(pier))
        assertEquals(0, gestureGuideStage(pier.copy(phase = GamePhase.BOARDING_BEAM)))
        // Right after boarding on the home pad, the home signal is collectible; keep showing Stage 2 (takeoff).
        assertEquals(1, gestureGuideStage(pier.copy(
            phase = GamePhase.LANDED_IDLE, signalId = Solar.home.id, canReceive = true,
        )))
        val flight = HudTelemetry(phase = GamePhase.COCKPIT_FLIGHT)
        assertEquals(1, gestureGuideStage(flight))
        // Lifting off from the home pad stays on Stage 2 until approaching another world or locking home to return.
        assertEquals(1, gestureGuideStage(flight.copy(
            signalId = Solar.home.id, landingAvailable = true, canReceive = true,
        )))
        assertEquals(3, gestureGuideStage(flight.copy(
            signalId = Solar.home.id, lockedName = Solar.home.displayName, landingAvailable = true,
        )))
        assertEquals(2, gestureGuideStage(flight.copy(candidateName = Solar.rose.displayName)))
        assertEquals(2, gestureGuideStage(flight.copy(manualLockAvailable = true)))
        val locked = flight.copy(lockedName = Solar.rose.displayName)
        assertEquals(2, gestureGuideStage(locked))
        for (mode in FlightSubMode.entries.filter { it.automatic }) {
            assertEquals(2, gestureGuideStage(flight.copy(mode = mode)))
            assertEquals(3, gestureGuideStage(locked.copy(mode = mode, landingAvailable = true)))
        }
        assertEquals(3, gestureGuideStage(locked.copy(mode = FlightSubMode.LANDING_ASSIST)))
        assertEquals(3, gestureGuideStage(flight.copy(canReceive = true)))
        assertEquals(3, gestureGuideStage(pier.copy(phase = GamePhase.LANDED_IDLE, surfaceName = Solar.rose.displayName)))
        assertEquals(3, gestureGuideStage(pier.copy(phase = GamePhase.DISEMBARKING)))
        assertEquals(3, gestureGuideStage(pier.copy(surfaceName = Solar.rose.displayName)))
    }
}
