package com.b612.echoes

import android.view.KeyEvent
import com.b612.echoes.input.FlightInputState
import com.b612.echoes.input.HandGestureFlight
import com.b612.echoes.input.HandGestureOutput
import com.b612.echoes.input.HandPoseSample
import com.b612.echoes.input.HandTrackingFrame
import com.b612.echoes.input.UnifiedFlightInput
import com.b612.echoes.model.ExplorationSettings
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.ShipSystems
import com.b612.echoes.model.SolarSystemConfig
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.FlightSimulation
import com.b612.echoes.physics.LandingController
import com.b612.echoes.physics.PlayerSurfaceLocomotion
import com.b612.echoes.physics.ShipFlightPhysics
import com.b612.echoes.physics.SurfaceGeometry
import com.b612.echoes.physics.Vec
import com.b612.echoes.platform.SavedProgress
import com.pico.spatial.tracking.controller.ControllerAction
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ThumbstickValue
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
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
        assertEquals(.58, steer.lift, 1e-9)
        assertFalse(sim.advance(dt, steer).systems.mode.automatic)
    }

    @Test fun controllerAxesAreGentlerOnlyInFreeFlight() {
        val left = pad(horizontal = 1f, vertical = -1f)
        val right = pad(horizontal = -1f, vertical = 1f, trigger = 1f)
        val gentle = FlightInputState(right = .52, forward = -.52, lift = .58, yaw = -.55, pitch = .55)
        val full = FlightInputState(right = 1.0, forward = -1.0, lift = 1.0, yaw = -1.0, pitch = 1.0)
        assertEquals(gentle, samplePads(left, right))
        assertEquals(full, input.sample(dt, landingAssist = true))
        assertEquals(full, input.sample(dt, GamePhase.LANDED_IDLE))

        val descending = samplePads(pad(horizontal = 1f, vertical = -1f, trigger = 1f),
            pad(horizontal = -1f, vertical = 1f))
        assertEquals(gentle.copy(lift = -.58), descending)
        assertEquals(full.copy(lift = -1.0), input.sample(dt, landingAssist = true))
        assertEquals(full.copy(lift = -1.0), input.sample(dt, GamePhase.ON_FOOT_SURFACE, smoothMovement = true))
    }

    @Test fun keyboardRetainsFullAuthorityInFreeFlight() {
        val positive = listOf(KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_E,
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP)
        val negative = listOf(KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_Q,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_DOWN)
        for ((keys, sign) in listOf(positive to 1.0, negative to -1.0)) {
            keys.forEach { assertTrue(input.handleKey(it, KeyEvent.ACTION_DOWN)) }
            assertEquals(FlightInputState(right = sign, forward = sign, lift = sign, yaw = sign, pitch = sign),
                input.sample(dt))
            keys.forEach { assertTrue(input.handleKey(it, KeyEvent.ACTION_UP)) }
            assertSame(FlightInputState.IDLE, input.sample(dt))
        }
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
        val sim = FlightSimulation(ShipFlightPhysics.onPier().copy(
            settings = ExplorationSettings(smoothMovement = false),
        ))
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
        middleRingLittleAvgDist = 0.105,
        fourFingerAvgDist = 0.106,
        indexExtensionDist = 0.108,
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

    @Test fun missingHandsHoldGraceThenFadeBeforeSharingIdleOutput() {
        fun sample(frame: HandTrackingFrame?, seconds: Double = .08) =
            gesture.update(frame, GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, seconds)
        val active = sample(frame(fist, rightFist))
        assertTrue(active.leftTether.active && active.rightTether.active && active.joystick.active)
        // Brief optical dropouts (< 0.35 s) preserve both active anchors at full alpha.
        repeat(4) {
            val held = sample(null, .08) // 0.08 .. 0.32 s
            assertTrue(held.leftTether.active && held.rightTether.active && held.joystick.active)
            assertEquals(1.0, held.leftTether.alpha, 0.0)
            assertEquals(1.0, held.rightTether.alpha, 0.0)
        }
        // Exceeding 0.35 s releases both fists and starts the visual fade.
        val fading = sample(null, .08) // 0.40 s >= 0.35 s
        assertTrue(fading.leftTether.active && fading.rightTether.active && fading.joystick.active)
        assertEquals(1.0 - .08 / .15, fading.leftTether.alpha, 1e-9)
        assertEquals(fading.leftTether.alpha, fading.rightTether.alpha, 0.0)
        assertEquals(fading.leftTether.alpha, fading.joystick.alpha, 0.0)
        assertSame(FlightInputState.IDLE, fading.input)
        assertSame(HandGestureOutput.IDLE, sample(null, .08))
        assertSame(HandGestureOutput.IDLE, sample(frame(), .08))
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
            fist.copy(fourFingerAvgDist = .062, knuckleAxis = Vec.RIGHT * .04),
            fist.copy(fourFingerAvgDist = .084, knuckleAxis = Vec.RIGHT * .10),
            fist.copy(fourFingerAvgDist = .080, knuckleAxis = Vec.RIGHT * .161),
        )) {
            val out = update(pose, pose, .1)
            assertFalse(out.leftTether.active || out.joystick.active)
        }
        for (pose in listOf(
            fist.copy(fourFingerAvgDist = .061),
            fist.copy(fourFingerAvgDist = .083, knuckleAxis = Vec.RIGHT * .10),
            fist.copy(fourFingerAvgDist = .100, knuckleAxis = Vec.RIGHT * .16),
        )) {
            gesture.reset()
            val early = update(pose, pose, .069)
            assertFalse(early.leftTether.active || early.joystick.active)
            val shifted = pose.copy(palmPosition = pose.palmPosition + Vec.RIGHT * .05)
            val engaged = update(shifted, shifted, .001)
            assertTrue(engaged.leftTether.active && engaged.rightTether.active && engaged.joystick.active)
            assertEquals(shifted.palmPosition, engaged.leftTether.anchor)
            assertEquals(shifted.palmPosition, engaged.rightTether.anchor)
            assertEquals(shifted.palmPosition, engaged.joystick.origin)
            assertFalse(engaged.input.steering)
            val width = pose.knuckleAxis.length
            val keep = pose.copy(fourFingerAvgDist = if (width > .16) .098 else width * 1.22)
            val held = update(keep, keep, .1)
            assertEquals(1.0, held.leftTether.alpha, 0.0)
            assertEquals(1.0, held.rightTether.alpha, 0.0)
            assertTrue(held.input.right < 0)
            assertTrue(held.input.yaw < 0)
            val loose = keep.copy(fourFingerAvgDist = keep.fourFingerAvgDist + .001)
            assertTrue(update(loose, loose, .10).input.steering)
            assertTrue(update(loose, loose, .10).input.steering)
            assertTrue(update(loose, loose, .049).input.steering)
            val released = update(loose, loose, .001)
            assertFalse(released.input.steering)
            assertTrue(released.leftTether.alpha < 1.0 && released.rightTether.alpha < 1.0 && released.joystick.alpha < 1.0)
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
        for (y in listOf(-.52, -.58)) {
            val down = update(pose(fist, y), pose(rightFist, y), .1)
            assertEquals(-.54, down.input.lift, 1e-9)
            assertEquals(-.32, down.input.pitch, 1e-9)
        }
        val leftDropped = update(pose(fist, -.59), pose(rightFist, -.52), dt)
        assertEquals(Vec.ZERO, leftDropped.input.thrust)
        assertEquals(-.32, leftDropped.input.pitch, 1e-9)
        val bothDropped = update(pose(fist, -.52), pose(rightFist, -.59), dt)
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
            assertEquals(0.0, HandGestureFlight.flightResponseCurve(sign * .036), 0.0)
            assertEquals(sign * 0.5.pow(2.25), HandGestureFlight.flightResponseCurve(sign * .133), 1e-9)
            assertEquals(sign, HandGestureFlight.flightResponseCurve(sign * .230), 0.0)
            assertEquals(sign, HandGestureFlight.flightResponseCurve(sign * .250), 0.0)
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

    @Test fun extendedArmHoldAndDorsalPointerPinchNoiseNeverCutActiveDrag() {
        update(fist, rightFist, .07)
        val extendedLeft = fist.copy(
            palmPosition = fist.palmPosition + Vec.FORWARD * .25,
            knuckleAxis = Vec.RIGHT * .08,
            fourFingerAvgDist = .090, // <= 0.098 and ratio 1.125 <= 1.22
            middleRingLittleAvgDist = .095,
            pinchDistance = .030, // triggers isPointerPinch() dorsal noise
        )
        val extendedRight = rightFist.copy(
            palmPosition = rightFist.palmPosition + Vec.RIGHT * .25,
            knuckleAxis = Vec.RIGHT * .08,
            fourFingerAvgDist = .092, // ratio 1.15 <= 1.22
            middleRingLittleAvgDist = .095,
            pinchDistance = .030,
        )
        // Hold continuously for 0.60 s (> release grace): neither extended curl nor pointer-pinch jitter cuts drag.
        repeat(6) {
            val out = update(extendedLeft, extendedRight, .1)
            assertEquals(.36, out.input.forward, 1e-9)
            assertEquals(.32, out.input.yaw, 1e-9)
            assertEquals(fist.palmPosition, out.leftTether.anchor)
            assertEquals(rightFist.palmPosition, out.joystick.origin)
            assertEquals(1.0, out.leftTether.alpha, 0.0)
            assertEquals(1.0, out.rightTether.alpha, 0.0)
        }
    }

    @Test fun opticalDropoutGracePreservesAnchorAndThrustAcrossSingleAndDualHandOcclusion() {
        // Cockpit flight: left forward push + right yaw survive up to 0.35 s optical dropout and resume seamlessly.
        update(fist, rightFist, .07)
        val leftPushed = fist.copy(palmPosition = fist.palmPosition + Vec.FORWARD * .25)
        val rightSteered = rightFist.copy(palmPosition = rightFist.palmPosition + Vec.RIGHT * .25)
        val engaged = update(leftPushed, rightSteered, .05)
        assertEquals(.36, engaged.input.forward, 1e-9)
        assertEquals(.32, engaged.input.yaw, 1e-9)

        // Left-only optical occlusion for 0.30 s (6 x 0.05 s) keeps original anchor and full forward thrust.
        repeat(6) {
            val occluded = update(left = null, right = rightSteered, seconds = .05)
            assertTrue(occluded.leftTether.active)
            assertEquals(1.0, occluded.leftTether.alpha, 0.0)
            assertEquals(fist.palmPosition, occluded.leftTether.anchor)
            assertEquals(.36, occluded.input.forward, 1e-9)
            assertEquals(.32, occluded.input.yaw, 1e-9)
        }
        // Left hand returns within 0.35 s -> resumes with original anchor intact.
        val leftHalf = fist.copy(palmPosition = fist.palmPosition + Vec.FORWARD * .133)
        val resumed = update(leftHalf, rightSteered, .05)
        assertEquals(fist.palmPosition, resumed.leftTether.anchor)
        assertEquals(HandGestureFlight.flightResponseCurve(.133) * .36, resumed.input.forward, 1e-9)

        // Full null frame (both hands occluded) for 0.30 s still holds both anchors and outputs!
        val leftFull = fist.copy(palmPosition = fist.palmPosition + Vec.FORWARD * .25)
        update(leftFull, rightSteered, .05)
        repeat(6) {
            val nullFrame = gesture.update(null, GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, .05)
            assertFalse(nullFrame.trackingActive)
            assertEquals(.36, nullFrame.input.forward, 1e-9)
            assertEquals(.32, nullFrame.input.yaw, 1e-9)
            assertEquals(fist.palmPosition, nullFrame.leftTether.anchor)
            assertEquals(rightFist.palmPosition, nullFrame.joystick.origin)
        }
        // Exceeding 0.35 s clears both fists and stops thrust.
        val released = gesture.update(null, GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, .05)
        assertSame(FlightInputState.IDLE, released.input)
        assertTrue(released.leftTether.alpha < 1.0 && released.rightTether.alpha < 1.0)

        // Re-acquiring after full dropout requires fresh dwell and establishes a new anchor.
        assertFalse(update(leftFull, rightSteered, .069).input.steering)
        val reacquired = update(leftFull, rightSteered, .001)
        assertEquals(leftFull.palmPosition, reacquired.leftTether.anchor)
        assertEquals(rightSteered.palmPosition, reacquired.joystick.origin)
        assertFalse(reacquired.input.steering)
    }

    @Test fun noisyFramesPreserveBothAnchorsButContinuousOpeningOrLongDropoutReleases() {
        update(fist, rightFist, .07)
        val left = fist.copy(palmPosition = fist.palmPosition + Vec.UP * .25)
        val right = rightFist.copy(palmPosition = rightFist.palmPosition + Vec.RIGHT * .25)
        val noisyLeft = left.copy(fourFingerAvgDist = .106)
        val noisyRight = right.copy(fourFingerAvgDist = .106)
        repeat(3) {
            val moving = update(noisyLeft, noisyRight, .08)
            assertEquals(.54, moving.input.lift, 0.0)
            assertEquals(.32, moving.input.yaw, 0.0)
        }
        val recovered = update(left, right)
        assertEquals(fist.palmPosition, recovered.leftTether.anchor)
        assertEquals(rightFist.palmPosition, recovered.rightTether.anchor)
        assertEquals(rightFist.palmPosition, recovered.joystick.origin)
        assertTrue(update(noisyLeft, noisyRight, .10).input.steering)
        assertTrue(update(noisyLeft, noisyRight, .10).input.steering)
        val coast = update(noisyLeft, noisyRight, .05)
        assertFalse(coast.input.steering)
        assertEquals(recovered.leftTether.tip, coast.leftTether.tip)
        assertEquals(recovered.rightTether.tip, coast.rightTether.tip)
        assertEquals(recovered.joystick.origin, coast.joystick.origin)
        assertEquals(recovered.joystick.currentAxis, coast.joystick.currentAxis)
        assertEquals(2.0 / 3.0, coast.leftTether.alpha, 1e-9)
        assertEquals(coast.leftTether.alpha, coast.rightTether.alpha, 0.0)
        assertEquals(coast.leftTether.alpha, coast.joystick.alpha, 0.0)
        val faded = update(open, open, .1)
        assertFalse(faded.leftTether.active || faded.rightTether.active || faded.joystick.active)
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
        assertEquals(Vec.ZERO, move(Vec(.25, -.25, -.25)).thrust)
        assertEquals(Vec.ZERO, move(Vec.FORWARD * .25).thrust)
        assertEquals(Vec.ZERO, move(Vec.RIGHT * .25).thrust)
        assertEquals(GamePhase.LANDED_IDLE, sim.state.phase)
        val half = move(Vec(.25, .133, -.25))
        assertVector(Vec.UP * (HandGestureFlight.flightResponseCurve(.133) * .54), half.thrust)
        assertVector(fist.palmPosition + Vec(.25, .133, -.25), input.lastHandOutput.leftTether.tip)
        assertEquals(GamePhase.LANDED_IDLE, sim.state.phase)
        val pad = sim.state.ship
        assertVector(Vec.UP * .54, move(Vec.UP * .25).thrust)
        assertEquals(GamePhase.COCKPIT_FLIGHT, sim.state.phase)
        val climb = (sim.state.ship.velocity - pad.velocity) dot pad.orientation.rotate(Vec.UP)
        // Six 120 Hz steps from t = 0.30 s (~0.159 m/s at HAND_LIFT_SCALE = 0.54 on Sahara).
        assertTrue("first 50 ms climb speed $climb m/s", climb in 0.13..0.19)
        assertVector(Vec.UP * .54, move(Vec.UP * .25).thrust)
    }

    @Test fun queuedDestinationSurvivesLeftFistLiftoff() {
        input.reset()
        val sim = FlightSimulation.seated()
        fun advance(seconds: Double) = sim.advance(seconds, input.sample(seconds, sim.state.phase))
        input.selectTarget(SolarSystemConfig.rose.id)
        input.triggerAutopilot()
        assertNull(advance(dt / 2).systems.lockedBodyId)
        val parked = advance(dt / 2)
        assertEquals(SolarSystemConfig.rose.id, parked.systems.lockedBodyId)
        assertEquals(FlightSubMode.MANUAL, parked.systems.mode)
        input.handsChanged(frame(left = fist))
        advance(.07)
        input.handsChanged(frame(left = fist.copy(palmPosition = fist.palmPosition + Vec.UP * .25)))
        val launch = advance(.05)
        assertEquals(GamePhase.COCKPIT_FLIGHT, launch.phase)
        assertVector(Vec.UP * .54, launch.systems.thrust)
        val pad = ShipFlightPhysics.padShip(launch.time)
        assertTrue(((launch.ship.position - pad.position) dot pad.orientation.rotate(Vec.UP)) > 0.0)
        assertEquals(SolarSystemConfig.rose.id, launch.systems.lockedBodyId)
        // Lower hand to lap to release left fist before engaging autopilot.
        input.handsChanged(frame(left = fist.copy(palmPosition = fist.palmPosition.copy(y = -.60))))
        advance(dt)
        input.handsChanged(null)
        input.triggerAutopilot()
        assertEquals(FlightSubMode.AUTOPILOT_ALIGN, advance(dt).systems.mode)
    }

    @Test fun leftFistDrivesFullSixAxisOmnidirectionalThrustAndFullHorizontalAuthorityInLandingAssist() {
        update(left = fist, seconds = .07)
        for (assist in listOf(false, true)) {
            val strafe = if (assist) 1.0 else .34
            val cruise = if (assist) 1.0 else .36
            fun drag(delta: Vec) = update(fist.copy(palmPosition = fist.palmPosition + delta), landingAssist = assist)
            assertEquals(Vec.ZERO, drag(Vec(.035, -.035, -.035)).input.thrust)
            val half = drag(Vec(.133, -.133, -.133))
            assertVector(Vec(strafe, -.54, -cruise) * HandGestureFlight.flightResponseCurve(.133), half.input.thrust)
            assertVector(fist.palmPosition + Vec(.133, -.133, -.133), half.leftTether.tip)
            val diag = drag(Vec(-.25, .25, .25))
            val expectedHoriz = Vec(-strafe, 0.0, cruise).limited(1.0)
            assertVector(Vec(expectedHoriz.x, .54, expectedHoriz.z), diag.input.thrust)
            assertVector(Vec.RIGHT * strafe, drag(Vec.RIGHT * .25).input.thrust)
            assertVector(Vec.RIGHT * -strafe, drag(Vec.RIGHT * -.25).input.thrust)
            assertVector(Vec.UP * .54, drag(Vec.UP * .25).input.thrust)
            assertVector(Vec.UP * -.54, drag(Vec.UP * -.25).input.thrust)
            assertVector(Vec.FORWARD * cruise, drag(Vec.FORWARD * .25).input.thrust)
            assertVector(Vec.FORWARD * -cruise, drag(Vec.FORWARD * -.25).input.thrust)
        }
    }

    @Test fun surfaceFistsAlwaysWalk360DegreesAndTurnWhileOnlySmoothModeJumps() {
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
            assertEquals(.25, mid.right, 1e-9)
            assertEquals(.25, mid.forward, 1e-9)
            assertEquals(.25, mid.yaw, 1e-9)
            val ahead = walk(Vec(.21, .21, -.21), smooth)
            assertEquals(smooth, ahead.jump)
            assertEquals(1.0, ahead.right, 0.0)
            assertEquals(1.0, ahead.forward, 0.0)
            assertEquals(1.0, ahead.yaw, 0.0)
            val back = walk(Vec(-.21, .21, .21), smooth)
            assertFalse(back.jump)
            assertEquals(-1.0, back.right, 0.0)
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
        repeat(5) { assertFalse(update(eyes, seconds = .05).palmMenu.visible) }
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
            assertTrue(start.joystick.active && start.rightTether.active)
            assertEquals(rightFist.palmPosition, start.rightTether.anchor)
            assertEquals(rightFist.palmPosition, start.rightTether.tip)
            assertEquals(Vec.UP, start.joystick.neutralAxis)
            assertVector(Vec.UP, start.joystick.currentAxis)
            fun steer(delta: Vec) = update(right = rightFist.copy(
                palmPosition = rightFist.palmPosition + delta, thumbAxis = Vec.RIGHT), phase = phase)
            assertFalse(steer(Vec(.035, -.035, -.25)).input.steering)
            val mid = steer(Vec(.133, -.133, .05))
            assertEquals(HandGestureFlight.flightResponseCurve(.133) * .32, mid.input.yaw, 1e-9)
            assertEquals(-HandGestureFlight.flightResponseCurve(.133) * .32, mid.input.pitch, 1e-9)
            val tilt = .85 * .133 / .23
            assertVector(Vec(tilt, 1.0, tilt).unit(), mid.joystick.currentAxis)
            assertEquals(rightFist.palmPosition, mid.joystick.origin)
            assertEquals(rightFist.palmPosition, mid.rightTether.anchor)
            assertVector(rightFist.palmPosition + Vec(.133, -.133, .05), mid.rightTether.tip)
            val full = steer(Vec(-.25, .25, .0))
            assertEquals(-.32, full.input.yaw, 0.0)
            assertEquals(.32, full.input.pitch, 0.0)
            assertEquals(0.0, full.input.roll, 0.0)
            assertVector(Vec(-.85, 1.0, -.85).unit(), full.joystick.currentAxis)
            assertVector(rightFist.palmPosition + Vec(-.25, .25, 0.0), full.rightTether.tip)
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
                val moved = twist.copy(palmPosition = twist.palmPosition + Vec(.25, -.25, 0.0))
                val mixed = update(right = moved, phase = phase).input
                assertEquals(0.0, mixed.roll, 0.0)
                assertEquals(.32, mixed.yaw, 0.0)
                assertEquals(-.32, mixed.pitch, 0.0)
            }
        }
    }

    @Test fun retiredFloatingOrbNeverDeploysOrHijacksRightHandSteering() {
        gesture.toggleThrustOrb()
        gesture.beginSpatialOrbDrag()
        gesture.addSpatialOrbDrag(Vec.UP * .12)
        assertFalse(gesture.orbFloating)
        assertSame(HandGestureOutput.IDLE, gesture.update(null, GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, .05))
        gesture.endSpatialOrbDrag()

        input.toggleThrustOrb()
        input.beginSpatialOrbDrag()
        input.addSpatialOrbDrag(Vec.FORWARD * .12)
        assertFalse(input.thrustOrbFloating)
        assertSame(FlightInputState.IDLE, input.sample(.05, GamePhase.COCKPIT_FLIGHT))
        assertFalse(input.lastHandOutput.thrustOrb.floating || input.lastHandOutput.thrustOrb.grabbed)
        input.endSpatialOrbDrag()

        // Closing right fist near legacy console or floating orb positions never deploys the orb;
        // inside the chest active zone it cleanly engages right-fist steering instead.
        val nearConsole = rightFist.copy(palmPosition = HandGestureFlight.CONSOLE_ORB_POS)
        val consoleOut = update(right = nearConsole, seconds = .07)
        assertFalse(gesture.orbFloating || consoleOut.thrustOrb.floating || consoleOut.thrustOrb.grabbed)
        assertFalse(consoleOut.rightTether.active)

        val engaged = update(right = grip, seconds = .07)
        assertFalse(gesture.orbFloating || engaged.thrustOrb.floating || engaged.thrustOrb.grabbed)
        assertTrue(engaged.rightTether.active && engaged.joystick.active)
        val steered = update(right = grip.copy(palmPosition = center + Vec(.25, .25, 0.0)))
        assertFalse(steered.thrustOrb.floating || steered.thrustOrb.grabbed)
        assertEquals(Vec.ZERO, steered.input.thrust)
        assertEquals(.32, steered.input.yaw, 0.0)
        assertEquals(.32, steered.input.pitch, 0.0)
        assertEquals(0.0, steered.input.roll, 0.0)
    }

    @Test fun dualFistSimultaneousSixAxisThrustAndSteeringWithoutRoll() {
        val engaged = update(fist, rightFist, .07)
        assertTrue(engaged.leftTether.active && engaged.rightTether.active)
        val leftMoved = fist.copy(palmPosition = fist.palmPosition + Vec(.25, .25, -.25))
        val rightMoved = rightFist.copy(palmPosition = rightFist.palmPosition + Vec(-.25, .25, 0.0))
        val out = update(leftMoved, rightMoved)
        assertVector(Vec(.34, .54, -.36), out.input.thrust)
        assertEquals(-.32, out.input.yaw, 0.0)
        assertEquals(.32, out.input.pitch, 0.0)
        assertEquals(0.0, out.input.roll, 0.0)
        assertVector(leftMoved.palmPosition, out.leftTether.tip)
        assertVector(rightMoved.palmPosition, out.rightTether.tip)
    }

    @Test fun frozenTrackingDropsBothControlsImmediatelyWithoutActions() {
        update(fist, rightFist, .07)
        val frozen = frame(
            fist.copy(palmPosition = fist.palmPosition + Vec.FORWARD * .25),
            rightFist.copy(palmPosition = rightFist.palmPosition + Vec.RIGHT * .25),
        )
        fun sample() = gesture.update(frozen, GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, .08)
        val moving = sample()
        assertEquals(.32, moving.input.yaw, 0.0)
        assertEquals(.36, moving.input.forward, 0.0)
        repeat(2) { assertTrue(sample().trackingActive) }
        val dropped = sample()
        assertFalse(dropped.trackingActive)
        assertSame(FlightInputState.IDLE, dropped.input)
        assertTrue(dropped.leftTether.active && dropped.rightTether.active && dropped.joystick.active)
        assertSame(HandGestureOutput.IDLE, sample())
        assertEquals(FlightInputState.IDLE, update(open, open).input)
        update(right = rightFist)
        assertFalse(update(left = open).input.interact)
        assertFalse(update(right = open).input.interact)
    }

    @Test fun staleOrMissingPalmClearsMenuAndAnOpenMenuBlocksRightFistSteering() {
        repeat(3) { update(eyes, grip, seconds = .1) }
        val frozen = frame(eyes, grip)
        fun sample() = gesture.update(frozen, GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, .08)
        val shown = sample()
        assertTrue(shown.palmMenu.visible)
        assertFalse(shown.rightTether.active || shown.joystick.active)
        repeat(2) { sample() }
        val dropped = sample()
        assertFalse(dropped.palmMenu.visible || dropped.trackingActive)
        repeat(3) { update(eyes, seconds = .1) }
        assertFalse(update(right = open).palmMenu.visible)
    }

    @Test fun heldLiftAndReleaseLeaveShipInFreeDrift() {
        val simulation = FlightSimulation.seated()
        input.actuate(FlightInputState(lift = 1.0), 4.0)
        repeat(500) { simulation.advance(dt, input.sample(dt, simulation.state.phase)) }
        val before = simulation.state.ship
        assertTrue(before.velocity.length > 45.0)
        assertEquals(0.0, input.sample(dt, simulation.state.phase).lift, 0.0)
        repeat(240) {
            val stepped = simulation.advance(dt, input.sample(dt, simulation.state.phase))
            assertEquals(Vec.ZERO, stepped.systems.thrust)
        }
        assertTrue(simulation.state.ship.velocity.length > 30.0)
        assertTrue(simulation.state.ship.position.distanceTo(before.position) > 40.0)
    }

    @Test fun resetCancelsTimedThrustAndPendingTriggers() {
        input.actuate(FlightInputState(lift = 1.0, interact = true), 4.0)
        input.reset()
        assertEquals(FlightInputState(), input.sample(dt))
    }

    @Test fun defaultSettingsAndProgressStoreMigrateToSmoothWalkAndContinuousTurn() {
        val defaults = ExplorationSettings()
        assertTrue(defaults.smoothMovement)
        assertFalse(defaults.snapTurn)
        assertFalse(defaults.mixedReality)

        // Upgrading from legacy v1.3 keys ("smooth"=false, "snap"=true) migrates cleanly to v1.4 defaults.
        val upgraded = SavedProgress.read(mapOf("smooth" to false, "snap" to true, "mr" to true))
        assertEquals(ExplorationSettings(smoothMovement = true, snapTurn = false, mixedReality = true), upgraded.settings)

        // Explicit v1.4 overrides are preserved.
        val custom = SavedProgress.read(mapOf("v14_smooth_movement" to false, "v14_snap_turn" to true))
        assertEquals(ExplorationSettings(smoothMovement = false, snapTurn = true, mixedReality = false), custom.settings)
    }

    @Test fun surfaceTurningSupportsSmoothContinuousRateAndNonLockingSnapRepeat() {
        val pier = ShipFlightPhysics.onPier()
        // Default snapTurn=false rotates smoothly at yawAxis * 1.75 * dt.
        assertFalse(pier.settings.snapTurn)
        val smoothStep = PlayerSurfaceLocomotion.step(pier, FlightInputState(yaw = 1.0), 0.1)
        assertEquals(pier.player.localYaw - 1.75 * 0.1, smoothStep.localYaw, 1e-9)
        assertEquals(0.0, smoothStep.turnCooldown, 0.0)

        // With snapTurn=true: turns immediately on press, repeats every 0.38 s while held, resets immediately < 0.25.
        val snapStart = pier.copy(settings = pier.settings.copy(snapTurn = true))
        val first = PlayerSurfaceLocomotion.step(snapStart, FlightInputState(yaw = 1.0), 0.01)
        assertEquals(pier.player.localYaw - PI / 6.0, first.localYaw, 1e-9)
        assertTrue(first.turnLatched)
        assertEquals(PlayerSurfaceLocomotion.SNAP_TURN_REPEAT_SECONDS, first.turnCooldown, 1e-9)

        // Holding for 0.37 s does not repeat yet.
        var rig = first
        repeat(37) {
            rig = PlayerSurfaceLocomotion.step(snapStart.copy(player = rig), FlightInputState(yaw = 1.0), 0.01)
            assertEquals(first.localYaw, rig.localYaw, 1e-9)
        }
        // Reaching 0.38 s repeats a second 30° step.
        val second = PlayerSurfaceLocomotion.step(snapStart.copy(player = rig), FlightInputState(yaw = 1.0), 0.01)
        assertEquals(pier.player.localYaw - 2.0 * PI / 6.0, second.localYaw, 1e-9)
        assertEquals(PlayerSurfaceLocomotion.SNAP_TURN_REPEAT_SECONDS, second.turnCooldown, 1e-9)

        // Releasing below 0.25 clears latch and cooldown immediately so the next press fires right away.
        val released = PlayerSurfaceLocomotion.step(snapStart.copy(player = second), FlightInputState(yaw = 0.20), 0.01)
        assertFalse(released.turnLatched)
        assertEquals(0.0, released.turnCooldown, 0.0)
        val immediate = PlayerSurfaceLocomotion.step(snapStart.copy(player = released), FlightInputState(yaw = -0.80), 0.01)
        assertEquals(second.localYaw + PI / 6.0, immediate.localYaw, 1e-9)
        assertTrue(immediate.turnLatched)
    }

    @Test fun teleportModePreservesBareHand360WalkWhileHoldingStillDuringTeleportAim() {
        val pier = ShipFlightPhysics.onPier().copy(settings = ExplorationSettings(smoothMovement = false))
        val aiming = PlayerSurfaceLocomotion.step(
            pier,
            FlightInputState(right = 1.0, forward = 1.0, teleportAim = Vec.FORWARD * 5.0),
            0.05,
        )
        assertEquals(pier.player.localPosition, aiming.localPosition)

        val diagonal = PlayerSurfaceLocomotion.step(pier, FlightInputState(right = 1.0, forward = 1.0), 0.05)
        val displacement = pier.player.localOrientation.inverse().rotate(diagonal.localPosition - pier.player.localPosition)
        assertTrue("Expected positive right stride in teleport mode: $displacement", displacement.x > 0.1)
        assertTrue("Expected forward stride in teleport mode: $displacement", displacement.z < -0.1)
    }

    @Test fun landingControllerProvidesHighAltitudeOrbitalSkimNearGroundPrecisionAndExactTouchdown() {
        val rose = SolarSystemConfig.rose
        fun hoveringAt(heightMeters: Double): FlightSimulation {
            val base = LandingController.approach(rose)
            val orbit = base.bodies.first { it.body == rose }
            val normal = (base.ship.position - orbit.center).unit()
            val pos = orbit.center + normal * (rose.radius + ShipFlightPhysics.EYE_CLEARANCE + heightMeters)
            val vel = SurfaceGeometry.velocity(orbit, pos - orbit.center)
            return FlightSimulation(base.copy(ship = base.ship.copy(position = pos, velocity = vel)))
        }

        // Widened nearby() detects planets out to max(72m, 1.25 * radius) = 72m for Rose (R=40m).
        val high65 = hoveringAt(65.0)
        assertNotNull(LandingController.nearby(high65.state))
        assertEquals(65.0, LandingController.nearby(high65.state)!!.height, 0.05)

        // At 30m height, orbital skim accelerates smoothly to >= 20 m/s (target 21.6 m/s).
        val skim30 = hoveringAt(30.0)
        repeat(240) { skim30.advance(dt, FlightInputState(forward = 1.0)) }
        val contact30 = requireNotNull(LandingController.nearby(skim30.state))
        val tangentSpeed30 = (skim30.state.ship.velocity - contact30.groundVelocity).let { v ->
            (v - contact30.normal * (v dot contact30.normal)).length
        }
        assertTrue("Expected orbital skim >= 20 m/s at 30m height, got $tangentSpeed30", tangentSpeed30 >= 20.0)

        // Near ground (3.5m height), precision horizontal speed stays <= 6 m/s.
        val nearGround = hoveringAt(3.5)
        repeat(120) { nearGround.advance(dt, FlightInputState(forward = 1.0)) }
        val contactNear = requireNotNull(LandingController.nearby(nearGround.state))
        val tangentSpeedNear = (nearGround.state.ship.velocity - contactNear.groundVelocity).let { v ->
            (v - contactNear.normal * (v dot contactNear.normal)).length
        }
        assertTrue("Expected precision <= 6 m/s near ground, got $tangentSpeedNear", tangentSpeedNear in 3.5..6.0)

        // High-altitude climb reaches 8.0 m/s and high-altitude descent exceeds 3.8 m/s.
        val highClimb = hoveringAt(30.0)
        repeat(120) { highClimb.advance(dt, FlightInputState(lift = 1.0)) }
        val climbContact = requireNotNull(LandingController.nearby(highClimb.state))
        val climbRate = (highClimb.state.ship.velocity - climbContact.groundVelocity) dot climbContact.normal
        assertEquals(8.0, climbRate, 0.25)

        val highDescend = hoveringAt(45.0)
        repeat(120) { highDescend.advance(dt, FlightInputState(lift = -1.0)) }
        val descendContact = requireNotNull(LandingController.nearby(highDescend.state))
        val descendRate = -((highDescend.state.ship.velocity - descendContact.groundVelocity) dot descendContact.normal)
        assertTrue("Expected faster high-altitude descent > 5.5 m/s, got $descendRate", descendRate > 5.5)

        // Touchdown from standard 16m approach preserves exact 3.80 m/s calibration (3.6..4.1).
        val touchdownSim = FlightSimulation(LandingController.approach(rose))
        repeat(320) { touchdownSim.advance(1.0 / 60, FlightInputState(lift = -1.0)) }
        assertEquals(GamePhase.LANDED_IDLE, touchdownSim.state.phase)
        assertTrue("Expected 3.8 m/s touchdown, got ${touchdownSim.state.systems.impactSpeed}",
            touchdownSim.state.systems.impactSpeed in 3.6..4.1)
    }

    @Test fun triggerCruiseClearsFistDropoutAndTimedPulseAndEmitsOnce() {
        input.handsChanged(frame(fist, rightFist))
        input.sample(.07)
        input.handsChanged(frame(
            fist.copy(palmPosition = fist.palmPosition + Vec.UP * .25),
            rightFist.copy(palmPosition = rightFist.palmPosition + Vec.RIGHT * .25),
        ))
        val held = FlightInputState(lift = .54, yaw = .32)
        assertEquals(held, input.sample(.05))
        input.handsChanged(null)
        assertEquals(held, input.sample(.05))

        input.actuate(FlightInputState(forward = 1.0), 2.0)
        val destination = SolarSystemConfig.rose.id
        input.triggerCruise(destination)
        assertEquals(FlightInputState(cruiseBodyId = destination), input.sample(dt))
        assertSame(HandGestureOutput.IDLE, input.lastHandOutput)
        assertSame(FlightInputState.IDLE, input.sample(dt))
    }

    @Test fun automaticFlightIgnoresTwitchesButDeliberatePullsOnEachActiveAxisTakeOver() {
        fun steer(left: Vec, right: Vec, automatic: Boolean = true): FlightInputState {
            input.handsChanged(frame(
                fist.copy(palmPosition = fist.palmPosition + left),
                rightFist.copy(palmPosition = rightFist.palmPosition + right),
            ))
            return input.sample(.07, automaticFlight = automatic)
        }
        assertSame(FlightInputState.IDLE, steer(Vec.ZERO, Vec.ZERO))
        val leftTwitch = Vec(.105, -.06, .09)
        val rightTwitch = Vec(-.09, .105, -.06)
        assertTrue(steer(leftTwitch, rightTwitch, automatic = false).steering)
        assertSame(FlightInputState.IDLE, steer(leftTwitch, rightTwitch))
        assertTrue(input.lastHandOutput.leftTether.active && input.lastHandOutput.joystick.active)
        assertSame(FlightInputState.IDLE, steer(Vec.ZERO, Vec.FORWARD * .15))
        assertSame(FlightInputState.IDLE, steer(Vec.UP * .09, Vec.FORWARD * .15))

        for ((left, right) in listOf(
            Vec.RIGHT * -.13 to Vec.ZERO,
            Vec.UP * .13 to Vec.ZERO,
            Vec.FORWARD * .13 to Vec.ZERO,
            Vec.ZERO to Vec.RIGHT * .13,
            Vec.ZERO to Vec.UP * -.13,
        )) {
            val sim = FlightSimulation(ShipFlightPhysics.approachingRose().copy(
                systems = ShipSystems(lockedBodyId = SolarSystemConfig.rose.id)))
            assertTrue(sim.advance(dt, FlightInputState(toggleAutopilot = true)).systems.mode.automatic)
            assertTrue(sim.advance(dt, steer(leftTwitch, rightTwitch)).systems.mode.automatic)
            val command = steer(left, right)
            assertTrue(command.steering)
            assertFalse(sim.advance(dt, command).systems.mode.automatic)
        }
    }

    @Test fun automaticTakeoffOnlyAcceptsUpwardLeftPullsOrRightSteering() {
        fun steer(left: Vec, right: Vec) = gesture.update(
            frame(fist.copy(palmPosition = fist.palmPosition + left),
                rightFist.copy(palmPosition = rightFist.palmPosition + right)),
            GamePhase.LANDED_IDLE, Vec.ZERO, 0.0, .07, automaticFlight = true,
        ).input
        steer(Vec.ZERO, Vec.ZERO)
        assertSame(FlightInputState.IDLE, steer(Vec(.25, .09, -.25), Vec.ZERO))
        assertSame(FlightInputState.IDLE, steer(Vec.UP * -.25, Vec.RIGHT * .09))
        assertTrue(steer(Vec.UP * .13, Vec.ZERO).lift > 0.0)
        assertTrue(steer(Vec.ZERO, Vec.RIGHT * .13).yaw > 0.0)
    }

    @Test fun triggerAutopilotClearsActiveFistDropoutHold() {
        input.handsChanged(frame(fist))
        assertEquals(FlightInputState.IDLE, input.sample(.07, GamePhase.COCKPIT_FLIGHT))
        input.handsChanged(frame(fist.copy(palmPosition = fist.palmPosition + Vec.UP * .25)))
        assertEquals(HandGestureFlight.HAND_LIFT_SCALE, input.sample(.05, GamePhase.COCKPIT_FLIGHT).lift, 1e-9)

        // Clicking autopilot while hands briefly drop out must not emit residual thrust that cancels autopilot.
        input.handsChanged(null)
        input.triggerAutopilot()
        val sampled = input.sample(.05, GamePhase.COCKPIT_FLIGHT)
        assertTrue(sampled.toggleAutopilot)
        assertEquals(Vec.ZERO, sampled.thrust)
    }
}
