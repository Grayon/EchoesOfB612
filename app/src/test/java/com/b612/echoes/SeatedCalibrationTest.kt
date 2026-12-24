package com.b612.echoes

import com.b612.echoes.content.gestureGuidePage
import com.b612.echoes.content.gestureGuideTrack
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.SeatedOriginCalibrator
import com.b612.echoes.physics.ShipFlightPhysics
import com.b612.echoes.physics.Vec
import com.b612.echoes.platform.SavedProgress
import com.b612.echoes.scene.GestureGuideTrack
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

    @Test fun scheduledRecenterDefersTheInitialSampleAndFiresOnlyOnce() {
        val seat = SeatedOriginCalibrator()
        seat.scheduleRecenter()
        assertEquals(1.2, seat.recenterCountdownSeconds, 0.0)
        assertNull(seat.onHmdSample(eye, Attitude()))
        assertFalse(seat.tickCountdown(.7))
        assertEquals(.5, seat.recenterCountdownSeconds, 1e-9)
        assertNull(seat.onHmdSample(eye, Attitude()))
        assertFalse(seat.calibrated)
        assertTrue(seat.tickCountdown(.5))
        assertEquals(0.0, seat.recenterCountdownSeconds, 0.0)
        assertFalse(seat.tickCountdown(1.0))
        assertNull(seat.onHmdSample(Vec.ZERO, Attitude()))
        val moved = eye + Vec.RIGHT
        assertVec(moved, requireNotNull(seat.onHmdSample(moved, Attitude())).worldPosition)
        assertNull(seat.onHmdSample(eye, Attitude()))
    }

    @Test fun reschedulingSuspendsPendingRecenterAndIgnoresInvalidTicks() {
        val seat = SeatedOriginCalibrator()
        val original = requireNotNull(seat.onHmdSample(eye, Attitude()))
        seat.requestRecenter()
        seat.scheduleRecenter(.5)
        val moved = eye + Vec.UP
        assertNull(seat.onHmdSample(moved, Attitude()))
        assertFalse(seat.tickCountdown(.4))
        seat.scheduleRecenter(.75)
        for (dt in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertFalse(seat.tickCountdown(dt))
            assertEquals(.75, seat.recenterCountdownSeconds, 0.0)
        }
        assertFalse(seat.tickCountdown(.5))
        assertNull(seat.onHmdSample(moved, Attitude()))
        assertEquals(original, seat.currentPose)
        assertTrue(seat.tickCountdown(2.0))
        assertEquals(0.0, seat.recenterCountdownSeconds, 0.0)
        assertVec(moved, requireNotNull(seat.onHmdSample(moved, Attitude())).worldPosition)
    }

    @Test fun nonPositiveAndNonFiniteDelaysCancelCountdownAndRequestImmediateRecenter() {
        val seat = SeatedOriginCalibrator()
        for (delay in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            seat.scheduleRecenter(1.0)
            seat.scheduleRecenter(delay)
            assertEquals(0.0, seat.recenterCountdownSeconds, 0.0)
            assertFalse(seat.tickCountdown(1.0))
            assertVec(eye, requireNotNull(seat.onHmdSample(eye, Attitude())).worldPosition)
            assertNull(seat.onHmdSample(eye, Attitude()))
        }
    }

    @Test fun preferencesKeepClampedHeightAndIndependentTrackDismissals() {
        val initial = ShipFlightPhysics.onPier()
        val defaults = SavedProgress.from(initial)
        assertEquals(0, defaults.seatHeightStep)
        assertFalse(defaults.surfaceGuideDismissed)
        assertFalse(defaults.flightGuideDismissed)
        assertFalse(defaults.guideDismissed)
        for (step in listOf(Int.MIN_VALUE, -1, 0, 1, Int.MAX_VALUE)) {
            val loaded = SavedProgress.read(mapOf(
                "seat_height_step" to step,
                "surface_guide_dismissed" to true,
                "flight_guide_dismissed" to false,
            ))
            assertEquals(step.coerceIn(-1, 1), loaded.seatHeightStep)
            assertTrue(loaded.surfaceGuideDismissed)
            assertFalse(loaded.flightGuideDismissed)
            assertFalse(loaded.guideDismissed)
            assertEquals(loaded, SavedProgress.from(loaded.restore(initial), step,
                surfaceGuideDismissed = true, flightGuideDismissed = false))
        }
        // Legacy guide_dismissed still migrates both tracks when new split keys are absent.
        val legacy = SavedProgress.read(mapOf("guide_dismissed" to true))
        assertTrue(legacy.surfaceGuideDismissed)
        assertTrue(legacy.flightGuideDismissed)
        assertTrue(legacy.guideDismissed)
        // Explicit split keys override the legacy key independently.
        val override = SavedProgress.read(mapOf(
            "guide_dismissed" to true,
            "flight_guide_dismissed" to false,
        ))
        assertTrue(override.surfaceGuideDismissed)
        assertFalse(override.flightGuideDismissed)
        for (malformed in listOf(true, "1", 1.0, 1L, null)) {
            val loaded = SavedProgress.read(mapOf("seat_height_step" to malformed, "guide_dismissed" to true))
            assertEquals(defaults.copy(surfaceGuideDismissed = true, flightGuideDismissed = true), loaded)
        }
        for (malformed in listOf(1, "true", null)) {
            val loaded = SavedProgress.read(mapOf(
                "seat_height_step" to -1,
                "surface_guide_dismissed" to malformed,
                "flight_guide_dismissed" to true,
            ))
            assertEquals(defaults.copy(seatHeightStep = -1, flightGuideDismissed = true), loaded)
        }
    }

    @Test fun guideSplitsSurfaceAndFlightTracksAndLandingTakesPrecedenceInCockpit() {
        val pier = HudTelemetry(surfaceName = Solar.home.displayName, canBoard = true)
        for (surface in listOf(
            HudTelemetry(),
            pier,
            pier.copy(phase = GamePhase.BOARDING_BEAM),
            pier.copy(phase = GamePhase.DISEMBARKING),
            pier.copy(surfaceName = Solar.rose.displayName),
        )) {
            assertEquals(GestureGuideTrack.SURFACE, gestureGuideTrack(surface))
            assertEquals(0, gestureGuidePage(surface))
        }
        // Right after boarding on the home pad, the home signal is collectible; show Flight Page 0 (takeoff).
        val seatedHome = pier.copy(phase = GamePhase.LANDED_IDLE, signalId = Solar.home.id, canReceive = true)
        assertEquals(GestureGuideTrack.FLIGHT, gestureGuideTrack(seatedHome))
        assertEquals(0, gestureGuidePage(seatedHome))

        val flight = HudTelemetry(phase = GamePhase.COCKPIT_FLIGHT)
        assertEquals(GestureGuideTrack.FLIGHT, gestureGuideTrack(flight))
        assertEquals(0, gestureGuidePage(flight))
        // Lifting off from the home pad stays on Page 0 until approaching another world or locking home to return.
        assertEquals(0, gestureGuidePage(flight.copy(
            signalId = Solar.home.id, landingAvailable = true, canReceive = true,
        )))
        assertEquals(2, gestureGuidePage(flight.copy(
            signalId = Solar.home.id, lockedName = Solar.home.displayName, landingAvailable = true,
        )))
        assertEquals(1, gestureGuidePage(flight.copy(candidateName = Solar.rose.displayName)))
        assertEquals(1, gestureGuidePage(flight.copy(manualLockAvailable = true)))
        val locked = flight.copy(lockedName = Solar.rose.displayName)
        assertEquals(1, gestureGuidePage(locked))
        for (mode in FlightSubMode.entries.filter { it.automatic }) {
            assertEquals(1, gestureGuidePage(flight.copy(mode = mode)))
            assertEquals(2, gestureGuidePage(locked.copy(mode = mode, landingAvailable = true)))
        }
        assertEquals(2, gestureGuidePage(locked.copy(mode = FlightSubMode.LANDING_ASSIST)))
        assertEquals(2, gestureGuidePage(flight.copy(canReceive = true)))
        val landedRose = pier.copy(phase = GamePhase.LANDED_IDLE, surfaceName = Solar.rose.displayName)
        assertEquals(GestureGuideTrack.FLIGHT, gestureGuideTrack(landedRose))
        assertEquals(2, gestureGuidePage(landedRose))
    }
}
