package com.b612.echoes

import com.b612.echoes.input.FlightInputState
import com.b612.echoes.input.HandGestureFlight
import com.b612.echoes.input.HandGestureOutput
import com.b612.echoes.input.HandPoseSample
import com.b612.echoes.input.HandTrackingFrame
import com.b612.echoes.input.UnifiedFlightInput
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.ShipSystems
import com.b612.echoes.model.SolarSystemConfig
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.FlightSimulation
import com.b612.echoes.physics.ShipFlightPhysics
import com.b612.echoes.physics.Vec
import com.pico.spatial.tracking.controller.ControllerAction
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ThumbstickValue
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

class FlightInputTest {
    private var now = 0L
    private val input = UnifiedFlightInput(clockNanos = { now })
    private val dt = FlightSimulation.STEP

    private fun pad(
        grip: Boolean = false, click: Boolean = false, b: Boolean = false, y: Boolean = false,
        a: Boolean = false, x: Boolean = false, trigger: Float = 0f, horizontal: Float = 0f, vertical: Float = 0f,
    ) =
        ControllerAction(
            xButtonPressed = x, xButtonTouched = x, yButtonPressed = y, yButtonTouched = y,
            aButtonPressed = a, aButtonTouched = a, bButtonPressed = b, bButtonTouched = b,
            triggerPressed = trigger > .5f, triggerTouched = trigger > 0f, triggerValue = trigger,
            gripPressed = grip, gripValue = if (grip) 1f else 0f,
            thumbstickPressed = click, thumbstickTouched = click, thumbstickValue = ThumbstickValue(horizontal, vertical),
        )

    private fun samplePads(left: ControllerAction = pad(), right: ControllerAction = pad()): FlightInputState {
        input.controllerChanged(ControllerActionData(left, right))
        return input.sample(dt)
    }

    @Test fun expiredControllerClearsMotionBrakeAndEdgesUntilNeutral() {
        val left = pad(grip = true, horizontal = .7f, vertical = 1f)
        val right = pad(b = true, a = true, trigger = 1f, horizontal = -.8f, vertical = .9f)
        val moving = samplePads(left, right)
        assertTrue(moving.right > 0 && moving.forward > 0 && moving.lift > 0)
        assertTrue(moving.pitch > 0 && moving.yaw < 0 && moving.brake && moving.toggleLock)
        now = 200_000_000L
        assertTrue(input.sample(dt).brake)
        now++
        // Losing grip is not a short grip tap. Reconnecting with old held buttons
        // must neither toggle roll nor reapply thrust or matching.
        assertSame(FlightInputState.IDLE, input.sample(dt))
        assertSame(FlightInputState.IDLE, samplePads(left, right))
        assertSame(FlightInputState.IDLE, samplePads(right = pad(b = true)))
        assertSame(FlightInputState.IDLE, samplePads(left = pad(trigger = .05f)))
        assertTrue(samplePads(right = right).toggleLock)
        assertFalse(samplePads(right = right).toggleLock)
    }

    @Test fun callbackGapIsDetectedEvenWithoutAnInterveningSceneFrame() {
        val held = pad(click = true, trigger = .9f)
        assertTrue(samplePads(right = held).toggleAutopilot)
        now += 201_000_000L
        assertSame(FlightInputState.IDLE, samplePads(right = held))
        samplePads()
        assertTrue(samplePads(right = held).toggleAutopilot)
        input.reset()
        assertSame(FlightInputState.IDLE, samplePads(right = held))
    }

    @Test fun triggerDriftDoesNotDisengageAutopilot() {
        val sim = FlightSimulation(ShipFlightPhysics.approachingRose().copy(
            systems = ShipSystems(lockedBodyId = SolarSystemConfig.rose.id)))
        assertTrue(sim.advance(dt, FlightInputState(toggleAutopilot = true)).systems.mode.automatic)
        val drift = samplePads(pad(trigger = .02f), pad(trigger = .079f))
        assertEquals(0.0, drift.lift, 0.0)
        assertFalse(drift.steering)
        assertTrue(sim.advance(dt, drift).systems.mode.automatic)
        val steer = samplePads(right = pad(trigger = 1f))
        assertEquals(1.0, steer.lift, 1e-9)
        assertFalse(sim.advance(dt, steer).systems.mode.automatic)
    }

    @Test fun panelConsumesControllerMotionAndButtonsButKeepsEmergencyBrakeAndPanelKey() {
        input.onPanel = { input.panelVisible = !input.panelVisible }
        val left = pad(click = true, x = true, y = true, horizontal = .6f, vertical = 1f)
        val right = pad(click = true, b = true, a = true, trigger = 1f, horizontal = .6f, vertical = -.8f)
        val brakeOnly = FlightInputState(brake = true)
        assertEquals(brakeOnly, samplePads(left, right))
        assertTrue(input.panelVisible)
        samplePads()
        assertEquals(brakeOnly, samplePads(pad(grip = true, x = true, vertical = 1f), right))
        assertEquals(brakeOnly, input.sample(dt, GamePhase.ON_FOOT_SURFACE))
        samplePads()
        assertEquals(brakeOnly, samplePads(left, right))
        assertFalse(input.panelVisible)
        assertFalse(samplePads(left, right).toggleAutopilot)
    }

    private fun surface(stick: Float, smooth: Boolean = false): FlightInputState {
        input.controllerChanged(ControllerActionData(pad(vertical = stick), pad()))
        return input.sample(dt, GamePhase.ON_FOOT_SURFACE, smoothMovement = smooth)
    }

    @Test fun movementModeChangeCancelsAimEvenWhenReleaseAndToggleShareAFrame() {
        assertNotNull(surface(1f).teleportAim)
        val walking = surface(1f, smooth = true)
        assertTrue(walking.forward > 0)
        assertNull(walking.teleportAim)
        assertNull(walking.teleportTarget)
        assertNull(surface(0f).teleportTarget)
        assertNotNull(surface(1f).teleportAim)
        input.toggleMovement()
        val switched = surface(0f)
        assertTrue(switched.toggleMovement)
        assertNull(switched.teleportTarget)
    }

    @Test fun modeChangeDiscardsABlinkQueuedForLessThanOnePhysicsStep() {
        val sim = FlightSimulation()
        assertNotNull(surface(1f).teleportAim)
        val release = surface(0f)
        assertNotNull(release.teleportTarget)
        sim.advance(dt / 2, release)
        input.toggleMovement()
        val switched = sim.advance(dt / 2, surface(0f))
        assertTrue(switched.settings.smoothMovement)
        assertNull(switched.player.blinkDestination)
    }

    @Test fun expiredGripRollDoesNotClearAnIndependentKeyboardSelection() {
        samplePads(pad(grip = true))
        assertTrue(samplePads().rollMode)
        input.toggleRoll()
        assertFalse(input.sample(dt).rollMode)
        now += 201_000_000L
        assertTrue(input.sample(dt).rollMode)
        input.reset()
        assertSame(FlightInputState.IDLE, input.sample(dt))
    }

    @Test fun panelTimeoutAndResetNeverCommitAStaleBlink() {
        assertNotNull(surface(1f).teleportAim)
        input.panelVisible = true
        assertNull(surface(1f).teleportAim)
        input.panelVisible = false
        assertNull(surface(1f).teleportAim)
        assertNull(surface(0f).teleportTarget)
        assertNotNull(surface(1f).teleportAim)
        now += 201_000_000L
        assertSame(FlightInputState.IDLE, input.sample(dt, GamePhase.ON_FOOT_SURFACE))
        assertNull(surface(0f).teleportTarget)
        assertNotNull(surface(1f).teleportAim)
        input.reset()
        assertNull(surface(0f).teleportTarget)
        val preview = surface(1f).teleportAim
        assertNotNull(preview)
        assertEquals(preview, surface(0f).teleportTarget)
        assertNull(surface(0f).teleportTarget)
    }

    @Test fun gripAndRightClickLockOnceWithoutEngagingAutopilotOrRoll() {
        assertFalse(samplePads(left = pad(grip = true)).rollMode)
        val command = samplePads(pad(grip = true), pad(click = true))
        assertTrue(command.toggleLock)
        assertFalse(command.toggleAutopilot)
        assertFalse(command.rollMode)
        assertFalse(samplePads(pad(grip = true), pad(click = true)).toggleLock)
        val release = samplePads(right = pad(click = true))
        assertFalse(release.rollMode || release.toggleAutopilot || release.toggleLock)
        samplePads()
        assertTrue(samplePads(right = pad(click = true)).toggleAutopilot)
    }

    @Test fun gripAndLeftClickToggleLightsWithoutOpeningPanel() {
        var panels = 0
        input.onPanel = { panels++ }
        assertTrue(samplePads(pad(grip = true, click = true)).toggleHeadlights)
        assertFalse(samplePads(pad(grip = true)).toggleHeadlights)
        assertFalse(samplePads().rollMode)
        assertEquals(0, panels)
        samplePads(pad(click = true))
        samplePads(pad(click = true))
        assertEquals(1, panels)
        samplePads()
        val legacy = samplePads(pad(y = true), pad(b = true))
        assertTrue(legacy.toggleLock && legacy.toggleHeadlights)
    }

    @Test fun gripTapAndHoldRemainDistinctWhenNoStickIsClicked() {
        samplePads(pad(grip = true))
        assertTrue(samplePads().rollMode)
        samplePads(pad(grip = true))
        assertFalse(samplePads().rollMode)
        repeat(44) { samplePads(right = pad(grip = true)) }
        assertTrue(samplePads(right = pad(grip = true)).rollMode)
        assertFalse(samplePads().rollMode)
    }

    private val gesture = HandGestureFlight()
    private var timestamp = 0L
    private val fist = HandPoseSample(
        pinchPoint = Vec(-0.22, -0.20, -0.43),
        pinchDistance = 0.032,
        palmPosition = Vec(-0.22, -0.25, -0.38),
        palmNormal = Vec(0.4, -0.8, -0.4).unit(),
        knuckleAxis = Vec.RIGHT * -1.0,
        middleRingLittleAvgDist = 0.045,
        fourFingerAvgDist = 0.046,
        thumbExtensionDist = 0.041,
        indexExtensionDist = 0.049,
    )
    private val rightFist = fist.copy(
        palmPosition = Vec(0.43, -0.22, -0.38),
        thumbExtensionDist = 0.0,
        aimOrigin = Vec(0.36, -0.18, -0.45),
        aimDirection = Vec(0.0, -0.4, -0.9).unit(),
    )
    private val open = fist.copy(
        pinchDistance = .075,
        palmPosition = Vec(0.0, 0.0, -0.45),
        middleRingLittleAvgDist = 0.097,
        fourFingerAvgDist = 0.098,
        indexExtensionDist = 0.101,
    )
    private val eyes = open.copy(palmNormal = Vec.FORWARD * -1.0)
    private val center = HandGestureFlight.FLOAT_ORB_POS
    private val grip = rightFist.copy(palmPosition = center, pinchDistance = .075)

    private fun frame(left: HandPoseSample? = null, right: HandPoseSample? = null) =
        HandTrackingFrame(left, right, timestampNanos = ++timestamp)

    private fun update(
        left: HandPoseSample? = null, right: HandPoseSample? = null,
        seconds: Double = 0.05, phase: GamePhase = GamePhase.COCKPIT_FLIGHT,
        smooth: Boolean = false, landingAssist: Boolean = false,
    ) = gesture.update(frame(left, right), phase, Vec.ZERO, 0.0, seconds, smooth, landingAssist = landingAssist)

    private fun assertVector(expected: Vec, actual: Vec) {
        assertEquals(expected.x, actual.x, 1e-9)
        assertEquals(expected.y, actual.y, 1e-9)
        assertEquals(expected.z, actual.z, 1e-9)
    }

    @Test fun seatedCommandsQueueOnceAndSurviveHeldMotionWithoutRepeating() {
        input.triggerSnapTurn(-42)
        input.triggerSnapTurn(0)
        input.triggerStepForward()
        val edge = input.sample(dt, GamePhase.ON_FOOT_SURFACE)
        assertEquals(FlightInputState(snapTurnStep = -1, stepForward = true), edge)
        assertSame(FlightInputState.IDLE, input.sample(dt))
        assertSame(FlightInputState.IDLE, edge.heldOnly())
        val held = FlightInputState(forward = .5)
        assertSame(held, held.heldOnly())
        val merged = held.withEdges(edge)
        assertEquals(held.copy(snapTurnStep = -1, stepForward = true), merged)
        assertEquals(held, merged.heldOnly())
        assertEquals(held, held.copy(snapTurnStep = 1).heldOnly())
        assertEquals(held, held.copy(stepForward = true).heldOnly())
        input.triggerSnapTurn(-1)
        input.triggerSnapTurn(42)
        assertEquals(edge.copy(snapTurnStep = 1), input.sample(dt).withEdges(merged))
        input.actuate(merged, .2)
        assertEquals(merged, input.sample(dt))
        assertEquals(held, input.sample(dt))
        input.triggerStepForward()
        input.triggerSnapTurn(1)
        input.reset()
        assertSame(FlightInputState.IDLE, input.sample(dt))
    }

    private fun assertNoHandActions(command: FlightInputState) {
        assertFalse(command.interact || command.board || command.disembark || command.brake)
        assertFalse(command.toggleLock || command.toggleAutopilot || command.requireTargetGaze)
        assertNull(command.teleportTarget)
        assertNull(command.teleportOrigin)
        assertNull(command.teleportAim)
    }

    @Test fun shortRepeatedAndHeldPosesNeverEmitActionsEvenOnReleaseOrAfterADelay() {
        val raised = rightFist.copy(thumbExtensionDist = .082, thumbAxis = Vec.UP)
        for (phase in GamePhase.entries) {
            input.reset()
            fun sample(pose: HandPoseSample?) {
                input.handsChanged(pose?.let { frame(right = it).copy(headForward = Vec.RIGHT) })
                assertNoHandActions(input.sample(.05, phase))
                assertNoHandActions(input.lastHandOutput.input)
                assertFalse(input.lastHandOutput.teleportAim.active)
            }
            repeat(2) {
                sample(raised)
                sample(open)
            }
            repeat(10) { sample(raised.copy(thumbAxis = Vec.RIGHT)) }
            sample(open)
            sample(null)
            repeat(10) { sample(open) }
        }
    }

    @Test fun handMotionDoesNotOwnOrCommitStickAim() {
        val position = Vec(2.0, 3.0, -1.0)
        val basis = Attitude.axisAngle(Vec.RIGHT, .65)
        val yaw = .78
        fun sample(pose: HandPoseSample, stick: Float): FlightInputState {
            input.handsChanged(frame(right = pose))
            input.controllerChanged(ControllerActionData(pad(vertical = stick), pad()))
            return input.sample(.1, GamePhase.ON_FOOT_SURFACE, position, yaw, basis)
        }
        repeat(5) { assertNoHandActions(sample(rightFist, 0f)) }
        val aim = requireNotNull(sample(rightFist, 1f).teleportAim)
        assertVector(Vec.FORWARD * 8.5, aim)
        val releasedHand = sample(open, 1f)
        assertEquals(aim, releasedHand.teleportAim)
        assertNull(releasedHand.teleportTarget)
        assertNull(releasedHand.teleportOrigin)
        val expected = position + (basis * Attitude.axisAngle(Vec.UP, yaw)).rotate(aim)
        assertVector(expected, requireNotNull(sample(open, 0f).teleportTarget))
        assertNull(sample(open, 0f).teleportTarget)
    }

    @Test fun explicitActionsAndControllerXStillWorkWithTrackedHands() {
        input.handsChanged(frame(right = rightFist))
        input.triggerBoard()
        val sim = FlightSimulation()
        val board = input.sample(.05, sim.state.phase)
        assertTrue(board.board)
        assertEquals(ShipFlightPhysics.BOARDING_RING, sim.advance(dt, board).player.blinkDestination)
        repeat(18) { sim.advance(.1, FlightInputState.IDLE) }
        assertEquals(GamePhase.LANDED_IDLE, sim.state.phase)
        input.handsChanged(frame(right = open))
        assertEquals(GamePhase.LANDED_IDLE, sim.advance(dt, input.sample(.1, sim.state.phase)).phase)
        input.controllerChanged(ControllerActionData(pad(x = true), pad()))
        val exit = input.sample(dt, sim.state.phase)
        assertTrue(exit.interact)
        assertEquals(GamePhase.DISEMBARKING, sim.advance(dt, exit).phase)
        assertFalse(input.sample(dt).interact)
        samplePads()
        assertTrue(samplePads(left = pad(x = true)).toggleLanding)
        input.triggerLock()
        assertTrue(input.sample(dt).toggleLock)
        input.triggerAutopilot()
        assertTrue(input.sample(dt).toggleAutopilot)
        input.triggerDisembark()
        assertTrue(input.sample(dt).disembark)
    }

    @Test fun missingHandsKeepFadingBeforeSharingIdleOutput() {
        fun sample(frame: HandTrackingFrame?) =
            gesture.update(frame, GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, .08)
        assertTrue(sample(frame(fist, rightFist)).joystick.active)
        val fading = sample(null)
        assertTrue(fading.leftTether.active && fading.joystick.active)
        assertEquals(1.0 - .08 / .15, fading.leftTether.alpha, 1e-9)
        assertEquals(fading.leftTether.alpha, fading.joystick.alpha, 0.0)
        assertSame(FlightInputState.IDLE, fading.input)
        assertSame(HandGestureOutput.IDLE, sample(null))
        assertSame(HandGestureOutput.IDLE, sample(frame()))
        assertSame(FlightInputState.IDLE, input.sample(dt))
    }

    @Test fun freeAirPinchesNeverCommandFlightAndInvalidJointDataIsRejected() {
        val legacy = open.copy(pinchDistance = .01, sdkPinchValue = 1.0)
        val out = update(legacy, legacy)
        assertFalse(out.leftTether.active || out.rightTether.active || out.joystick.active)
        assertEquals(FlightInputState.IDLE, update(right = legacy.copy(pinchPoint = Vec.RIGHT)).input)
        assertFalse(update(right = open).input.interact)
        for (invalid in listOf(
            rightFist.copy(thumbAxis = Vec(0.0, Double.NaN, 0.0)),
            rightFist.copy(thumbExtensionDist = Double.POSITIVE_INFINITY),
            rightFist.copy(indexExtensionDist = Double.NaN),
            rightFist.copy(sdkPinchValue = Double.NaN),
        )) {
            assertFalse(invalid.isFinite())
            assertSame(HandGestureOutput.IDLE, update(invalid, invalid))
        }
    }

    @Test fun bothFistsRequireDwellAndUseOnlyPlausibleKnuckleWidths() {
        for (pose in listOf(
            open.copy(knuckleAxis = Vec.RIGHT),
            fist.copy(fourFingerAvgDist = .060, knuckleAxis = Vec.RIGHT * .04),
            fist.copy(fourFingerAvgDist = .082, knuckleAxis = Vec.RIGHT * .10),
            fist.copy(fourFingerAvgDist = .080, knuckleAxis = Vec.RIGHT * .161),
        )) {
            val out = update(pose, pose, .1)
            assertFalse(out.leftTether.active || out.joystick.active)
        }
        for (pose in listOf(
            fist.copy(fourFingerAvgDist = .059),
            fist.copy(fourFingerAvgDist = .081, knuckleAxis = Vec.RIGHT * .10),
            fist.copy(fourFingerAvgDist = .095, knuckleAxis = Vec.RIGHT * .16),
        )) {
            gesture.reset()
            val early = update(pose, pose, .069)
            assertFalse(early.leftTether.active || early.joystick.active)
            val shifted = pose.copy(palmPosition = pose.palmPosition + Vec.RIGHT * .05)
            val engaged = update(shifted, shifted, .001)
            assertTrue(engaged.leftTether.active && engaged.joystick.active)
            assertEquals(shifted.palmPosition, engaged.leftTether.anchor)
            assertEquals(shifted.palmPosition, engaged.joystick.origin)
            assertFalse(engaged.input.steering)
            val width = pose.knuckleAxis.length
            val keep = pose.copy(fourFingerAvgDist = if (width > .16) .076 else width * 1.02)
            val held = update(keep, keep, .1)
            assertEquals(1.0, held.leftTether.alpha, 0.0)
            assertTrue(held.input.yaw < 0)
            val loose = keep.copy(fourFingerAvgDist = keep.fourFingerAvgDist + .001)
            assertTrue(update(loose, loose, .099).input.steering)
            val released = update(loose, loose, .001)
            assertFalse(released.input.steering)
            assertTrue(released.leftTether.alpha < 1.0 && released.joystick.alpha < 1.0)
        }
    }

    @Test fun restingOrTuckedFistsNeverAcquireAnAnchor() {
        for (position in listOf(Vec(.3, -.58, -.38), Vec(.3, -.46, -.38), Vec(.3, -.25, -.10))) {
            gesture.reset()
            repeat(6) {
                val motion = if (position.z > -.14) Vec(.06, .04, 0.0) else Vec(.06, 0.0, -.04)
                val palm = position + motion * it.toDouble()
                val left = fist.copy(palmPosition = palm.copy(x = -palm.x))
                val out = update(left, rightFist.copy(palmPosition = palm))
                assertFalse(out.leftTether.active || out.joystick.active)
                assertEquals(FlightInputState.IDLE, out.input)
            }
        }
        val boundary = fist.copy(palmPosition = Vec(.3, -.45, -.14))
        val deliberate = update(boundary, boundary, .07)
        assertTrue(deliberate.leftTether.active && deliberate.joystick.active)
    }

    @Test fun downwardPullStaysEngagedUntilDroppingToTheLapClearsEachFistImmediately() {
        fun pose(hand: HandPoseSample, y: Double) = hand.copy(palmPosition = hand.palmPosition.copy(y = y))
        update(pose(fist, -.28), pose(rightFist, -.28), .07)
        for (y in listOf(-.48, -.52)) {
            val down = update(pose(fist, y), pose(rightFist, y), .1)
            assertEquals(-.62, down.input.lift, 1e-9)
            assertEquals(-.62, down.input.pitch, 1e-9)
        }
        val leftDropped = update(pose(fist, -.53), pose(rightFist, -.48), dt)
        assertEquals(Vec.ZERO, leftDropped.input.thrust)
        assertEquals(-.62, leftDropped.input.pitch, 1e-9)
        val bothDropped = update(pose(fist, -.48), pose(rightFist, -.53), dt)
        assertEquals(FlightInputState.IDLE, bothDropped.input)
        // The visuals fade, but a new command still needs a fresh dwell and anchor.
        assertTrue(bothDropped.leftTether.alpha < 1.0 && bothDropped.joystick.alpha < 1.0)
        assertFalse(update(fist, rightFist, .069).input.steering)
        val fresh = update(fist, rightFist, .001)
        assertEquals(fist.palmPosition, fresh.leftTether.anchor)
        assertEquals(rightFist.palmPosition, fresh.joystick.origin)
        assertFalse(fresh.input.steering)
    }

    @Test fun handAndOrbCurvesAreQuadraticBetweenDeadzoneAndFullTravel() {
        for (sign in listOf(-1.0, 1.0)) {
            assertEquals(0.0, HandGestureFlight.responseCurve(sign * .036), 0.0)
            assertEquals(sign * .25, HandGestureFlight.responseCurve(sign * .118), 1e-9)
            assertEquals(sign, HandGestureFlight.responseCurve(sign * .200), 0.0)
            assertEquals(0.0, HandGestureFlight.orbResponseCurve(sign * .020), 0.0)
            assertEquals(sign * .25, HandGestureFlight.orbResponseCurve(sign * .065), 1e-9)
            assertEquals(sign, HandGestureFlight.orbResponseCurve(sign * .110), 0.0)
        }
    }

    @Test fun pureRayPinchesCannotEngageEitherFistEvenWithShortIndexOrBroadKnuckles() {
        for (pose in listOf(
            open.copy(pinchDistance = .056, fourFingerAvgDist = .058),
            open.copy(sdkPinchValue = .35, fourFingerAvgDist = .059),
            open.copy(pinchDistance = .02, knuckleAxis = Vec.RIGHT * .13),
        )) {
            repeat(4) {
                val hand = pose.copy(palmPosition = pose.palmPosition + Vec(.05, .05, -.05) * it.toDouble())
                val out = update(hand, hand)
                assertFalse(out.leftTether.active || out.joystick.active || out.input.steering)
            }
        }
    }

    @Test fun switchingToAPointerPinchDuringReleaseGraceCannotSteer() {
        update(right = rightFist, seconds = .07)
        val moved = rightFist.copy(palmPosition = rightFist.palmPosition + Vec.RIGHT * .21)
        val pointer = moved.copy(middleRingLittleAvgDist = .095, pinchDistance = .03)
        val duringGrace = update(right = pointer, seconds = .05)
        assertFalse(duringGrace.input.steering)
        assertEquals(rightFist.palmPosition, duringGrace.joystick.origin)
        assertEquals(.62, update(right = moved).input.yaw, 0.0)
        assertFalse(update(right = pointer, seconds = .1).input.steering)
        val reacquired = update(right = moved, seconds = .07)
        assertEquals(moved.palmPosition, reacquired.joystick.origin)
        assertFalse(reacquired.input.steering)
    }

    @Test fun noisyFramesPreserveBothAnchorsButContinuousOpeningOrTrackingLossReleases() {
        update(fist, rightFist, .07)
        val left = fist.copy(palmPosition = fist.palmPosition + Vec.UP * .21)
        val right = rightFist.copy(palmPosition = rightFist.palmPosition + Vec.RIGHT * .21)
        val noisyLeft = left.copy(fourFingerAvgDist = .095)
        val noisyRight = right.copy(fourFingerAvgDist = .095)
        repeat(3) {
            val moving = update(noisyLeft, noisyRight, .03)
            assertEquals(.62, moving.input.lift, 0.0)
            assertEquals(.62, moving.input.yaw, 0.0)
        }
        val recovered = update(left, right)
        assertEquals(fist.palmPosition, recovered.leftTether.anchor)
        assertEquals(rightFist.palmPosition, recovered.joystick.origin)
        assertTrue(update(noisyLeft, noisyRight, .05).input.steering)
        val coast = update(noisyLeft, noisyRight, .05)
        assertFalse(coast.input.steering)
        assertEquals(recovered.leftTether.tip, coast.leftTether.tip)
        assertEquals(recovered.joystick.origin, coast.joystick.origin)
        assertEquals(recovered.joystick.currentAxis, coast.joystick.currentAxis)
        assertEquals(2.0 / 3.0, coast.leftTether.alpha, 1e-9)
        assertEquals(coast.leftTether.alpha, coast.joystick.alpha, 0.0)
        val faded = update(open, open, .1)
        assertFalse(faded.leftTether.active || faded.joystick.active)
        update(fist, rightFist, .07)
        val leftOnly = update(left = left, seconds = .01)
        assertEquals(.62, leftOnly.input.lift, 0.0)
        assertEquals(0.0, leftOnly.input.yaw, 0.0)
        val rightOnly = update(right = right, seconds = .01)
        assertFalse(rightOnly.input.steering)
        assertTrue(rightOnly.joystick.alpha < 1.0)
        val reacquired = update(left, right, .07)
        assertEquals(left.palmPosition, reacquired.leftTether.anchor)
        assertEquals(right.palmPosition, reacquired.joystick.origin)
        assertFalse(reacquired.input.steering)
    }

    @Test fun padAllowsOnlyUpwardLeftLiftAndVerticalMotionLaunchesTheShip() {
        val sim = FlightSimulation.seated()
        fun move(delta: Vec): FlightInputState {
            input.handsChanged(frame(fist.copy(palmPosition = fist.palmPosition + delta)))
            val command = input.sample(.05, sim.state.phase)
            sim.advance(.05, command)
            return command
        }
        repeat(2) { move(Vec.ZERO) }
        assertEquals(Vec.ZERO, move(Vec(.21, -.21, -.21)).thrust)
        assertEquals(Vec.ZERO, move(Vec.FORWARD * .21).thrust)
        assertEquals(GamePhase.LANDED_IDLE, sim.state.phase)
        val half = move(Vec(.21, .118, -.21))
        assertVector(Vec.UP * (.25 * .62), half.thrust)
        assertVector(fist.palmPosition + Vec(0.0, .118, -.21), input.lastHandOutput.leftTether.tip)
        assertEquals(GamePhase.LANDED_IDLE, sim.state.phase)
        val pad = sim.state.ship
        assertVector(Vec.UP * .62, move(Vec.UP * .21).thrust)
        assertEquals(GamePhase.COCKPIT_FLIGHT, sim.state.phase)
        val climb = (sim.state.ship.velocity - pad.velocity) dot pad.orientation.rotate(Vec.UP)
        assertTrue("first 50 ms climb speed $climb m/s", climb in 0.20..0.30)
        assertVector(Vec.UP * .62, move(Vec.UP * .21).thrust)
    }

    @Test fun queuedDestinationSurvivesOpticalAndNativeOrbLiftoff() {
        for (native in listOf(false, true)) {
            input.reset()
            val sim = FlightSimulation.seated()
            fun advance(seconds: Double) = sim.advance(seconds, input.sample(seconds, sim.state.phase))
            input.selectTarget(SolarSystemConfig.rose.id)
            input.triggerAutopilot()
            assertNull(advance(dt / 2).systems.lockedBodyId)
            val parked = advance(dt / 2)
            assertEquals(SolarSystemConfig.rose.id, parked.systems.lockedBodyId)
            assertEquals(FlightSubMode.MANUAL, parked.systems.mode)
            val drag = Vec.UP * .12
            if (native) {
                input.beginSpatialOrbDrag()
                input.addSpatialOrbDrag(drag)
            } else {
                input.toggleThrustOrb()
                repeat(5) { advance(.05) }
                input.handsChanged(frame(right = grip))
                advance(.05)
                input.handsChanged(frame(right = grip.copy(palmPosition = center + drag)))
            }
            val launch = advance(.05)
            assertEquals(GamePhase.COCKPIT_FLIGHT, launch.phase)
            assertVector(Vec.UP * .62, launch.systems.thrust)
            val pad = ShipFlightPhysics.padShip(launch.time)
            assertTrue(((launch.ship.position - pad.position) dot pad.orientation.rotate(Vec.UP)) > 0.0)
            assertEquals(SolarSystemConfig.rose.id, launch.systems.lockedBodyId)
            if (native) input.endSpatialOrbDrag() else input.handsChanged(null)
            input.triggerAutopilot()
            assertEquals(FlightSubMode.AUTOPILOT_ALIGN, advance(dt).systems.mode)
        }
    }

    @Test fun liftAndThrottleRemainIndependentDuringManualFlightAndLandingAssist() {
        update(left = fist, seconds = .07)
        for (assist in listOf(false, true)) {
            fun drag(delta: Vec) = update(fist.copy(palmPosition = fist.palmPosition + delta), landingAssist = assist)
            assertEquals(Vec.ZERO, drag(Vec(.21, -.035, -.035)).input.thrust)
            val half = drag(Vec(.21, -.118, -.118))
            assertVector(Vec(0.0, -.62, -.45) * .25, half.input.thrust)
            assertVector(fist.palmPosition + Vec(0.0, -.118, -.118), half.leftTether.tip)
            assertVector(Vec(0.0, .62, .45), drag(Vec(-.21, .21, .21)).input.thrust)
            assertVector(Vec.UP * -.62, drag(Vec.UP * -.21).input.thrust)
            assertVector(Vec.FORWARD * -.45, drag(Vec.FORWARD * -.21).input.thrust)
        }
    }

    @Test fun surfaceFistsAlwaysWalkAndTurnButOnlySmoothModeStrafesAndJumps() {
        fun walk(delta: Vec, smooth: Boolean): FlightInputState {
            val left = fist.copy(palmPosition = fist.palmPosition + delta)
            val right = rightFist.copy(palmPosition = rightFist.palmPosition + delta,
                knuckleAxis = if (delta == Vec.ZERO) rightFist.knuckleAxis else Vec.UP)
            input.handsChanged(frame(left, right))
            val out = input.sample(.07, GamePhase.ON_FOOT_SURFACE, smoothMovement = smooth)
            assertEquals(left.palmPosition, input.lastHandOutput.leftTether.tip)
            assertEquals(0.0, out.lift, 0.0)
            assertEquals(0.0, out.pitch, 0.0)
            assertEquals(0.0, out.roll, 0.0)
            assertNoHandActions(out)
            return out
        }
        for (smooth in listOf(false, true)) {
            input.reset()
            walk(Vec.ZERO, smooth)
            val mid = walk(Vec(.118, .16, -.118), smooth)
            assertFalse(mid.jump)
            assertEquals(.25, mid.forward, 1e-9)
            assertEquals(.25, mid.yaw, 1e-9)
            val ahead = walk(Vec(.21, .21, -.21), smooth)
            assertEquals(smooth, ahead.jump)
            assertEquals(if (smooth) 1.0 else 0.0, ahead.right, 0.0)
            assertEquals(1.0, ahead.forward, 0.0)
            assertEquals(1.0, ahead.yaw, 0.0)
            val back = walk(Vec(-.21, .21, .21), smooth)
            assertFalse(back.jump)
            assertEquals(if (smooth) -1.0 else 0.0, back.right, 0.0)
            assertEquals(-1.0, back.forward, 0.0)
            assertEquals(-1.0, back.yaw, 0.0)
        }
    }

    @Test fun openPalmNeverBrakesAndMenuRequiresStillWideFingersFacingTheEyes() {
        val forward = open.copy(palmNormal = Vec.FORWARD)
        for (pose in listOf(forward, eyes.copy(fourFingerAvgDist = .090),
            eyes.copy(palmNormal = Vec(.65, 0.0, .76)))) {
            repeat(4) {
                val out = update(pose, seconds = .1)
                assertFalse(out.input.brake || out.palmMenu.visible)
            }
        }
        repeat(5) {
            val waving = eyes.copy(palmPosition = eyes.palmPosition + Vec.RIGHT * (.04 * (it % 2)))
            val out = update(waving, seconds = .1)
            assertFalse(out.palmMenu.visible || out.input.brake)
        }
        update()
        repeat(2) {
            val out = update(eyes, rightFist, .1)
            assertFalse(out.palmMenu.visible)
            assertTrue(out.joystick.active)
        }
        assertFalse(update(eyes, rightFist, .099).palmMenu.visible)
        val menu = update(eyes, rightFist, .001)
        assertTrue(menu.palmMenu.visible)
        assertEquals(eyes.palmPosition, menu.palmMenu.palmPosition)
        assertFalse(menu.joystick.active)
        val angled = eyes.copy(palmNormal = Vec(.8, 0.0, .6), fourFingerAvgDist = .078)
        assertTrue(update(angled).palmMenu.visible)
        assertFalse(update(angled.copy(fourFingerAvgDist = .077)).palmMenu.visible)
        repeat(3) { update(eyes, seconds = .1) }
        assertFalse(update(eyes.copy(palmNormal = Vec(.84, 0.0, .54))).palmMenu.visible)
    }

    @Test fun menuCooldownStartsAtFistReleaseAndResetClearsIt() {
        update(fist, seconds = .07)
        repeat(2) { assertFalse(update(eyes, seconds = .05).palmMenu.visible) }
        repeat(7) { assertFalse(update(eyes, seconds = .1).palmMenu.visible) }
        assertFalse(update(eyes, seconds = .049).palmMenu.visible)
        assertTrue(update(eyes, seconds = .001).palmMenu.visible)
        assertFalse(update(fist).palmMenu.visible)
        gesture.reset()
        repeat(2) { assertFalse(update(eyes, seconds = .1).palmMenu.visible) }
        assertTrue(update(eyes, seconds = .1).palmMenu.visible)
    }

    @Test fun rightPalmTranslationSteersFromAFixedAnchorWithoutThumbTilt() {
        for (phase in listOf(GamePhase.LANDED_IDLE, GamePhase.COCKPIT_FLIGHT)) {
            gesture.reset()
            val start = update(right = rightFist.copy(thumbAxis = Vec.ZERO), seconds = .07, phase = phase)
            assertTrue(start.joystick.active)
            assertEquals(Vec.UP, start.joystick.neutralAxis)
            assertVector(Vec.UP, start.joystick.currentAxis)
            fun steer(delta: Vec) = update(right = rightFist.copy(
                palmPosition = rightFist.palmPosition + delta, thumbAxis = Vec.RIGHT), phase = phase)
            assertFalse(steer(Vec(.035, -.035, -.21)).input.steering)
            val mid = steer(Vec(.118, -.118, .05))
            assertEquals(.25 * .62, mid.input.yaw, 1e-9)
            assertEquals(-.25 * .62, mid.input.pitch, 1e-9)
            assertEquals(rightFist.palmPosition, mid.joystick.origin)
            val full = steer(Vec(-.21, .21, .0))
            assertEquals(-.62, full.input.yaw, 0.0)
            assertEquals(.62, full.input.pitch, 0.0)
            assertVector(Vec(-.85, 1.0, -.85).unit(), full.joystick.currentAxis)
        }
    }

    @Test fun wristTwistNeverRollsTheShipEvenWhileSteering() {
        for (phase in listOf(GamePhase.LANDED_IDLE, GamePhase.COCKPIT_FLIGHT)) {
            gesture.reset()
            update(right = rightFist, seconds = .07, phase = phase)
            for (degrees in listOf(-90.0, -60.0, 60.0, 90.0)) {
                val angle = degrees * PI / 180.0
                val twist = rightFist.copy(knuckleAxis = Vec(-cos(angle), sin(angle), 0.0))
                assertEquals(FlightInputState.IDLE, update(right = twist, phase = phase).input)
                val moved = twist.copy(palmPosition = twist.palmPosition + Vec(.21, -.21, 0.0))
                val mixed = update(right = moved, phase = phase).input
                assertEquals(0.0, mixed.roll, 0.0)
                assertEquals(.62, mixed.yaw, 0.0)
                assertEquals(-.62, mixed.pitch, 0.0)
            }
        }
    }

    private fun deployOrb() {
        gesture.toggleThrustOrb()
        repeat(5) { update() }
        assertTrue(gesture.orbFloating)
    }

    @Test fun consolePickupDeploysOnceAndReservesTheHandWhileGripped() {
        val dock = HandGestureFlight.CONSOLE_ORB_POS
        val pickup = rightFist.copy(palmPosition = dock + Vec.RIGHT * .159, fourFingerAvgDist = .059)
        val outside = pickup.copy(palmPosition = dock + Vec.RIGHT * .161)
        assertFalse(update(right = outside, seconds = .1).joystick.active)
        assertFalse(gesture.orbFloating)
        val first = update(right = pickup, phase = GamePhase.LANDED_IDLE)
        assertTrue(gesture.orbFloating && first.thrustOrb.floating)
        assertFalse(first.joystick.active || first.thrustOrb.grabbed || first.input.interact)
        assertEquals(.2, first.thrustOrb.deployProgress, 1e-9)
        repeat(4) { i ->
            val next = update(right = pickup)
            assertEquals((i + 2) * .2, next.thrustOrb.deployProgress, 1e-9)
            assertEquals(Vec(.35, -.20, -.52), next.thrustOrb.center)
            assertFalse(next.joystick.active || next.input.steering)
        }
        assertFalse(update(right = open).input.interact)
        assertEquals(1.0, update(right = open).thrustOrb.deployProgress, 0.0)
    }

    @Test fun panelToggleAnimatesBothWaysWithoutAnyEmulatorHandFrames() {
        input.panelVisible = true
        input.toggleThrustOrb()
        assertTrue(input.thrustOrbFloating)
        repeat(5) { i ->
            assertSame(FlightInputState.IDLE, input.sample(.05, GamePhase.LANDED_IDLE))
            val out = input.lastHandOutput
            assertFalse(out.trackingActive || out.thrustOrb.grabbed)
            assertTrue(out.thrustOrb.floating)
            assertEquals(center, out.thrustOrb.center)
            assertEquals((i + 1) / 5.0, out.thrustOrb.deployProgress, 1e-9)
        }
        input.panelVisible = false
        input.handsChanged(frame(right = grip))
        assertFalse(input.sample(.05).steering)
        input.handsChanged(frame(right = grip.copy(palmPosition = center + Vec.UP * .12)))
        assertEquals(.62, input.sample(.05).lift, 0.0)
        assertTrue(input.lastHandOutput.thrustOrb.grabbed)
        input.panelVisible = true
        assertSame(FlightInputState.IDLE, input.sample(.05))
        val released = input.lastHandOutput.thrustOrb
        assertTrue(released.floating)
        assertFalse(released.grabbed)
        assertEquals(.12 * exp(-18.0 * .05), released.knobOffset.y, 1e-9)
        input.toggleThrustOrb()
        assertFalse(input.thrustOrbFloating)
        repeat(5) { i ->
            assertSame(FlightInputState.IDLE, input.sample(.05))
            assertEquals((4 - i) / 5.0, input.lastHandOutput.thrustOrb.deployProgress, 1e-9)
        }
        input.sample(.1)
        assertSame(HandGestureOutput.IDLE, input.lastHandOutput)
    }

    @Test fun orbHoverAndGrabUseDifferentRadiiAndRequireMoreThanHalfDeployment() {
        gesture.toggleThrustOrb()
        update(right = grip, seconds = .1)
        val halfway = update(right = grip, seconds = .025)
        assertFalse(halfway.thrustOrb.grabbed || halfway.thrustOrb.hovered)
        val grabbed = update(right = grip, seconds = .01)
        assertTrue(grabbed.thrustOrb.grabbed && grabbed.thrustOrb.hovered)
        assertFalse(grabbed.joystick.active || grabbed.input.steering)
        val outside = grip.copy(palmPosition = center + Vec.RIGHT * .23)
        assertFalse(update(right = open).thrustOrb.grabbed)
        val steering = update(right = outside, seconds = .07)
        assertTrue(steering.joystick.active)
        assertFalse(steering.thrustOrb.hovered)
        val hover = update(right = grip.copy(palmPosition = center + Vec.RIGHT * .21))
        assertTrue(hover.thrustOrb.hovered && hover.joystick.active)
        assertFalse(hover.thrustOrb.grabbed)
        val reach = grip.copy(palmPosition = center + Vec.UP * .20)
        val inside = update(right = reach)
        assertTrue(inside.thrustOrb.grabbed && inside.thrustOrb.hovered)
        assertFalse(inside.joystick.active || inside.input.steering)
        assertEquals(Vec.ZERO, inside.thrustOrb.knobOffset)
        val dragged = update(right = reach.copy(palmPosition = reach.palmPosition + Vec.UP * .12,
            pinchPoint = center, fourFingerAvgDist = .090))
        assertVector(Vec.UP * .62, dragged.input.thrust)
        assertFalse(update(right = grip.copy(fourFingerAvgDist = .091)).thrustOrb.grabbed)
        assertFalse(update(right = grip.copy(fourFingerAvgDist = .076)).thrustOrb.grabbed)
        assertTrue(update(right = grip.copy(fourFingerAvgDist = .075)).thrustOrb.grabbed)
        gesture.toggleThrustOrb()
        val stowing = update(right = open)
        assertFalse(stowing.thrustOrb.floating || stowing.thrustOrb.grabbed || stowing.thrustOrb.hovered)
        assertEquals(.8, stowing.thrustOrb.deployProgress, 1e-9)
    }

    @Test fun pinchPickupUsesClosestPointForEntireGrabAndSupportsSdkHysteresis() {
        deployOrb()
        val reach = open.copy(pinchPoint = center + Vec.UP * .19, pinchDistance = .040)
        val near = update(right = reach)
        assertTrue(near.thrustOrb.hovered)
        assertFalse(near.thrustOrb.grabbed)
        for (sdk in listOf(false, true)) {
            val grab = if (sdk) reach.copy(pinchDistance = .08, sdkPinchValue = .55)
                else reach.copy(pinchDistance = .039)
            val initial = update(right = grab)
            assertTrue(initial.thrustOrb.grabbed)
            assertEquals(Vec.ZERO, initial.thrustOrb.knobOffset)
            assertFalse(initial.input.steering)
            val held = grab.copy(palmPosition = center, pinchPoint = grab.pinchPoint + Vec.FORWARD * .065,
                pinchDistance = if (sdk) .08 else .056, sdkPinchValue = if (sdk) .35 else null)
            val moving = update(right = held)
            assertTrue(moving.thrustOrb.grabbed)
            assertVector(Vec.FORWARD * .065, moving.thrustOrb.knobOffset)
            assertEquals(.25 * .45, moving.input.forward, 1e-9)
            val release = update(right = held.copy(pinchDistance = .057, sdkPinchValue = .34))
            assertFalse(release.thrustOrb.grabbed || release.input.steering)
        }
        // Equal distances select the palm, even if the pinch point subsequently moves.
        update(right = grip.copy(pinchPoint = center))
        assertVector(Vec.RIGHT * .45, update(right = grip.copy(pinchPoint = center,
            palmPosition = center + Vec.RIGHT * .12)).input.thrust)
    }

    @Test fun nativeDragWorksWithoutTrackingInAllSixDirectionsAndSpringsHomeOnRelease() {
        for (axis in listOf(Vec.RIGHT, Vec.UP, Vec.FORWARD)) for (sign in listOf(-1.0, 1.0)) {
            input.reset()
            val direction = axis * sign
            val cap = if (axis == Vec.UP) .62 else .45
            input.addSpatialOrbDrag(direction)
            assertSame(FlightInputState.IDLE, input.sample(.05))
            input.beginSpatialOrbDrag()
            input.addSpatialOrbDrag(direction * .02)
            input.addSpatialOrbDrag(direction * .045)
            assertVector(direction * (.25 * cap), input.sample(.05, GamePhase.LANDED_IDLE).thrust)
            val out = input.lastHandOutput
            assertFalse(out.trackingActive || out.joystick.active)
            val orb = out.thrustOrb
            assertTrue(orb.floating && orb.hovered && orb.grabbed)
            assertEquals(1.0, orb.deployProgress, 0.0)
            assertEquals(Vec(.35, -.20, -.52), orb.center)
            assertVector(direction * .065, orb.knobOffset)
            input.addSpatialOrbDrag(direction)
            assertVector(direction * cap, input.sample(.05).thrust)
            assertVector(direction * .125, input.lastHandOutput.thrustOrb.knobOffset)
            input.addSpatialOrbDrag(direction * -.04)
            val offset = direction * (.125 * 1.15 - .04)
            input.sample(.05)
            assertVector(offset, input.lastHandOutput.thrustOrb.knobOffset)
            input.endSpatialOrbDrag()
            input.addSpatialOrbDrag(direction)
            assertSame(FlightInputState.IDLE, input.sample(.05))
            val released = input.lastHandOutput.thrustOrb
            assertFalse(released.grabbed || released.hovered)
            assertVector(offset * exp(-.9), released.knobOffset)
            repeat(4) { input.sample(.1) }
            assertEquals(Vec.ZERO, input.lastHandOutput.thrustOrb.knobOffset)
        }
    }

    @Test fun nativeDragTakesOverExistingOffsetAndIgnoresNonFiniteDeltas() {
        deployOrb()
        update(right = grip)
        val offset = Vec(.02, -.03, -.04)
        update(right = grip.copy(palmPosition = center + offset))
        gesture.beginSpatialOrbDrag()
        gesture.addSpatialOrbDrag(Vec(Double.NaN, .01, .01))
        gesture.addSpatialOrbDrag(Vec(.01, Double.NEGATIVE_INFINITY, .01))
        gesture.addSpatialOrbDrag(Vec(.01, .01, Double.POSITIVE_INFINITY))
        val native = update(right = grip)
        assertVector(offset, native.thrustOrb.knobOffset)
        assertTrue(native.thrustOrb.grabbed && native.thrustOrb.hovered)
        val change = Vec(-.05, .06, .01)
        gesture.addSpatialOrbDrag(change)
        val held = update(right = rightFist.copy(palmPosition = Vec.RIGHT))
        assertFalse(held.joystick.active)
        assertVector(offset + change, held.thrustOrb.knobOffset)
        assertTrue(held.input.right < 0 && held.input.lift > 0 && held.input.forward > 0)
    }

    @Test fun panelOpeningAndPanelClickCancelNativeDragEvenWithoutAHandFrame() {
        input.beginSpatialOrbDrag()
        input.addSpatialOrbDrag(Vec.UP * .09)
        assertTrue(input.sample(dt).steering)
        input.panelVisible = true
        input.beginSpatialOrbDrag()
        input.addSpatialOrbDrag(Vec.FORWARD * .09)
        assertSame(FlightInputState.IDLE, input.sample(dt))
        assertFalse(input.lastHandOutput.thrustOrb.grabbed)
        input.panelVisible = false
        assertSame(FlightInputState.IDLE, input.sample(dt))
        input.beginSpatialOrbDrag()
        input.addSpatialOrbDrag(Vec.RIGHT * .07)
        assertSame(FlightInputState.IDLE, samplePads(left = pad(click = true)))
        assertFalse(input.lastHandOutput.thrustOrb.grabbed)
        assertSame(FlightInputState.IDLE, samplePads())
    }

    @Test fun stowResetAndLeavingCockpitDiscardNativeDrag() {
        fun drag() {
            gesture.beginSpatialOrbDrag()
            gesture.addSpatialOrbDrag(Vec.FORWARD * .09)
            assertTrue(update().input.steering)
        }
        drag()
        gesture.toggleThrustOrb()
        assertFalse(update().input.steering)
        assertFalse(gesture.orbFloating)
        drag()
        gesture.reset()
        assertSame(HandGestureOutput.IDLE, update())
        for (phase in listOf(GamePhase.ON_FOOT_SURFACE, GamePhase.BOARDING_BEAM, GamePhase.DISEMBARKING)) {
            drag()
            val docked = update(phase = phase)
            assertFalse(docked.thrustOrb.floating || docked.thrustOrb.grabbed || docked.thrustOrb.hovered)
            assertSame(FlightInputState.IDLE, docked.input)
            gesture.addSpatialOrbDrag(Vec.RIGHT)
            assertSame(FlightInputState.IDLE, update().input)
        }
    }

    @Test fun orbDragDrivesAllSixAxesAndSpringsBackWithoutResidualThrust() {
        deployOrb()
        val held = update(right = grip, phase = GamePhase.LANDED_IDLE)
        assertTrue(held.thrustOrb.grabbed)
        assertEquals(Vec.ZERO, held.input.thrust)
        fun drag(delta: Vec) = update(right = grip.copy(palmPosition = center + delta, fourFingerAvgDist = .075))
        assertEquals(Vec.ZERO, drag(Vec(.019, -.019, .019)).input.thrust)
        assertEquals(.25 * .45, drag(Vec.FORWARD * .065).input.forward, 1e-9)
        for (axis in listOf(Vec.RIGHT, Vec.UP, Vec.FORWARD)) {
            val cap = if (axis == Vec.UP) .62 else .45
            for (sign in listOf(-1.0, 1.0)) {
                val direction = axis * sign
                val out = drag(direction * .16)
                assertTrue(out.thrustOrb.grabbed)
                assertFalse(out.joystick.active)
                assertVector(direction * .125, out.thrustOrb.knobOffset)
                assertVector(direction * cap, out.input.thrust)
            }
        }
        val released = update(right = grip.copy(fourFingerAvgDist = .091))
        assertFalse(released.thrustOrb.grabbed || released.input.interact)
        assertEquals(Vec.ZERO, released.input.thrust)
        assertVector(Vec.FORWARD * (.125 * exp(-18.0 * .05)), released.thrustOrb.knobOffset)
        repeat(8) { assertEquals(Vec.ZERO, update(right = open).input.thrust) }
        assertEquals(Vec.ZERO, update(right = open).thrustOrb.knobOffset)
    }

    @Test fun twoHandThrustAddsCancelsAndClampsLiftAndThrottleWhileOrbAloneDrivesX() {
        deployOrb()
        update(fist, grip, .07)
        fun combine(left: Vec, right: Vec) = update(
            fist.copy(palmPosition = fist.palmPosition + left),
            grip.copy(palmPosition = center + right),
        ).input
        val mixed = combine(Vec(.118, .118, -.118), Vec(.065, -.065, -.065))
        assertEquals(.25 * .45, mixed.right, 1e-9)
        assertEquals(0.0, mixed.lift, 1e-9)
        assertEquals(.50 * .45, mixed.forward, 1e-9)
        assertEquals(Vec.ZERO, combine(Vec(.21, 0.0, -.21), Vec.FORWARD * -.12).thrust)
        assertEquals(Vec.ZERO, combine(Vec.UP * .21, Vec.UP * -.12).thrust)
        assertEquals(.45, combine(Vec.FORWARD * .21, Vec.FORWARD * .12).forward, 0.0)
        val full = combine(Vec(-.21, .21, .21), Vec(-.065, .065, .065))
        assertEquals(-.25 * .45, full.right, 1e-9)
        assertEquals(.62, full.lift, 0.0)
        assertEquals(-.45, full.forward, 0.0)
    }

    @Test fun everyNonCockpitPhaseAutoDocksAndRefusesConsolePickup() {
        for (phase in listOf(GamePhase.ON_FOOT_SURFACE, GamePhase.BOARDING_BEAM, GamePhase.DISEMBARKING)) {
            deployOrb()
            update(right = grip)
            assertTrue(update(right = grip.copy(palmPosition = center + Vec.RIGHT * .09)).thrustOrb.grabbed)
            val out = update(phase = phase)
            assertFalse(gesture.orbFloating || out.thrustOrb.grabbed || out.thrustOrb.floating)
            assertEquals(.8, out.thrustOrb.deployProgress, 1e-9)
            assertEquals(.09 * exp(-.9), out.thrustOrb.knobOffset.x, 1e-9)
            assertSame(FlightInputState.IDLE, out.input)
            repeat(4) { i ->
                val docked = update(right = fist.copy(palmPosition = HandGestureFlight.CONSOLE_ORB_POS), phase = phase)
                assertFalse(docked.thrustOrb.floating)
                assertEquals((3 - i) * .2, docked.thrustOrb.deployProgress, 1e-9)
            }
            repeat(3) { update(phase = phase) }
            gesture.toggleThrustOrb()
            assertSame(HandGestureOutput.IDLE, update(phase = phase))
        }
    }

    @Test fun frozenTrackingDropsBothControlsImmediatelyWithoutActions() {
        update(fist, rightFist, .07)
        val frozen = frame(
            fist.copy(palmPosition = fist.palmPosition + Vec.FORWARD * .21),
            rightFist.copy(palmPosition = rightFist.palmPosition + Vec.RIGHT * .21),
        )
        fun sample() = gesture.update(frozen, GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, .08)
        val moving = sample()
        assertEquals(.62, moving.input.yaw, 0.0)
        assertEquals(.45, moving.input.forward, 0.0)
        repeat(2) { assertTrue(sample().trackingActive) }
        val dropped = sample()
        assertFalse(dropped.trackingActive)
        assertSame(FlightInputState.IDLE, dropped.input)
        assertTrue(dropped.leftTether.active && dropped.joystick.active)
        assertSame(HandGestureOutput.IDLE, sample())
        assertEquals(FlightInputState.IDLE, update(open, open).input)
        update(right = rightFist)
        assertFalse(update(left = open).input.interact)
        assertFalse(update(right = open).input.interact)
    }

    @Test fun staleOrMissingPalmClearsMenuAndAnOpenMenuBlocksOrbGrabs() {
        deployOrb()
        assertFalse(update(right = grip).input.brake)
        repeat(3) { update(eyes, grip, seconds = .1) }
        val frozen = frame(eyes, grip)
        fun sample() = gesture.update(frozen, GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, .08)
        val shown = sample()
        assertTrue(shown.palmMenu.visible)
        assertFalse(shown.thrustOrb.grabbed || shown.joystick.active)
        repeat(2) { sample() }
        val dropped = sample()
        assertFalse(dropped.palmMenu.visible || dropped.trackingActive)
        assertTrue(dropped.thrustOrb.floating)
        repeat(3) { update(eyes, seconds = .1) }
        assertFalse(update(right = open).palmMenu.visible)
    }

    @Test fun staleOrbGripReleasesThrustWhileTheDeployedSphereContinuesToSpringHome() {
        deployOrb()
        update(right = grip)
        val frozen = frame(right = grip.copy(palmPosition = center + Vec.UP * .085))
        fun sample() = gesture.update(frozen, GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, .1)
        repeat(3) { assertTrue(sample().thrustOrb.grabbed) }
        val stale = sample()
        assertSame(FlightInputState.IDLE, stale.input)
        assertFalse(stale.trackingActive || stale.thrustOrb.grabbed)
        assertTrue(stale.thrustOrb.floating)
        assertEquals(1.0, stale.thrustOrb.deployProgress, 0.0)
        assertEquals(.085 * exp(-1.8), stale.thrustOrb.knobOffset.y, 1e-9)
        val missing = gesture.update(null, GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, .1)
        assertEquals(.085 * exp(-3.6), missing.thrustOrb.knobOffset.y, 1e-9)
        repeat(2) { sample() }
        assertEquals(Vec.ZERO, sample().thrustOrb.knobOffset)
        gesture.reset()
        assertSame(HandGestureOutput.IDLE, gesture.update(null, GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, dt))
    }

    @Test fun heldLiftAndReleaseLeaveShipInFreeDrift() {
        val simulation = FlightSimulation.seated()
        input.actuate(FlightInputState(lift = 1.0), 4.0)
        repeat(500) { simulation.advance(dt, input.sample(dt, simulation.state.phase)) }
        val before = simulation.state.ship
        assertTrue(before.velocity.length > 60.0)
        assertEquals(0.0, input.sample(dt, simulation.state.phase).lift, 0.0)
        repeat(240) { simulation.advance(dt, input.sample(dt, simulation.state.phase)) }
        assertEquals(before.velocity, simulation.state.ship.velocity)
    }

    @Test fun resetCancelsTimedThrustAndPendingTriggers() {
        input.actuate(FlightInputState(lift = 1.0, interact = true), 4.0)
        input.reset()
        assertEquals(FlightInputState(), input.sample(dt))
    }
}
