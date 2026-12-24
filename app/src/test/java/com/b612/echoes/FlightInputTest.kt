package com.b612.echoes

import com.b612.echoes.input.FlightInputState
import com.b612.echoes.input.HandGestureFlight
import com.b612.echoes.input.HandGestureOutput
import com.b612.echoes.input.HandPoseSample
import com.b612.echoes.input.HandTrackingFrame
import com.b612.echoes.input.UnifiedFlightInput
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
    private val thumb = fist.copy(
        palmPosition = Vec(0.43, -0.22, -0.38),
        thumbExtensionDist = 0.082,
        aimOrigin = Vec(0.36, -0.18, -0.45),
        aimDirection = Vec(0.0, -0.4, -0.9).unit(),
    )
    private val open = fist.copy(
        palmPosition = Vec(0.0, 0.0, -0.45),
        middleRingLittleAvgDist = 0.097,
        fourFingerAvgDist = 0.098,
        indexExtensionDist = 0.101,
    )
    private val stop = open.copy(palmNormal = Vec.FORWARD)
    private val eyes = open.copy(palmNormal = Vec.FORWARD * -1.0)
    private val center = HandGestureFlight.FLOAT_ORB_POS
    private val grip = thumb.copy(palmPosition = center)

    private fun frame(left: HandPoseSample? = null, right: HandPoseSample? = null) =
        HandTrackingFrame(left, right, timestampNanos = ++timestamp)

    private fun update(
        left: HandPoseSample? = null, right: HandPoseSample? = null,
        seconds: Double = 0.05, phase: GamePhase = GamePhase.COCKPIT_FLIGHT,
        smooth: Boolean = false, landingAssist: Boolean = false,
    ) = gesture.update(frame(left, right), phase, Vec.ZERO, 0.0, seconds, smooth, landingAssist = landingAssist)

    private fun tilt(degrees: Double, toward: Vec = Vec.RIGHT, neutral: Vec = Vec.UP): Vec {
        val radians = degrees * PI / 180.0
        return neutral * cos(radians) + toward * sin(radians)
    }

    private fun assertVector(expected: Vec, actual: Vec) {
        assertEquals(expected.x, actual.x, 1e-9)
        assertEquals(expected.y, actual.y, 1e-9)
        assertEquals(expected.z, actual.z, 1e-9)
    }

    @Test fun handAndStickCommitOnlyThePreviewOwnedByTheFirstSource() {
        val tilted = thumb.copy(thumbAxis = tilt(16.0))
        fun sampleHand(pose: HandPoseSample, stick: Float): FlightInputState {
            input.handsChanged(frame(right = pose))
            input.controllerChanged(ControllerActionData(pad(vertical = stick), pad()))
            return input.sample(.1, GamePhase.ON_FOOT_SURFACE)
        }
        val stickPreview = sampleHand(thumb, 1f).teleportAim
        sampleHand(thumb, 1f)
        val both = sampleHand(tilted, 1f)
        assertTrue(input.lastHandOutput.teleportAim.active)
        assertEquals(stickPreview, both.teleportAim)
        assertNull(both.teleportOrigin)
        assertNull(sampleHand(open, 1f).teleportTarget)
        assertEquals(stickPreview, sampleHand(open, 0f).teleportTarget)
        sampleHand(thumb, 0f)
        sampleHand(thumb, 0f)
        val handPreview = sampleHand(tilted, 0f)
        assertNotNull(handPreview.teleportOrigin)
        assertEquals(handPreview.teleportAim, sampleHand(tilted, 1f).teleportAim)
        assertNotNull(sampleHand(open, 1f).teleportTarget)
        assertNull(sampleHand(open, 0f).teleportTarget)
    }

    @Test fun missingHandsKeepFadingBeforeSharingIdleOutput() {
        fun sample(frame: HandTrackingFrame?) =
            gesture.update(frame, GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, .08)
        assertTrue(sample(frame(fist, thumb)).joystick.active)
        val fading = sample(null)
        assertTrue(fading.leftTether.active && fading.joystick.active)
        assertEquals(1.0 - .08 / .15, fading.leftTether.alpha, 1e-9)
        assertEquals(fading.leftTether.alpha, fading.joystick.alpha, 0.0)
        assertSame(FlightInputState.IDLE, fading.input)
        assertSame(HandGestureOutput.IDLE, sample(null))
        assertSame(HandGestureOutput.IDLE, sample(frame()))
        assertSame(FlightInputState.IDLE, input.sample(dt))
    }

    @Test fun oldPinchMeasurementsNeverCommandFlightAndInvalidJointDataIsRejected() {
        val legacy = open.copy(pinchDistance = .01, sdkPinchValue = 1.0)
        val out = update(legacy, legacy)
        assertFalse(out.leftTether.active || out.rightTether.active || out.joystick.active)
        assertEquals(FlightInputState.IDLE, update(right = legacy.copy(pinchPoint = Vec.RIGHT)).input)
        assertFalse(update(right = open).input.interact)
        for (invalid in listOf(
            thumb.copy(thumbAxis = Vec(0.0, Double.NaN, 0.0)),
            thumb.copy(thumbExtensionDist = Double.POSITIVE_INFINITY),
            thumb.copy(indexExtensionDist = Double.NaN),
        )) {
            assertFalse(invalid.isFinite())
            assertSame(HandGestureOutput.IDLE, update(invalid, invalid))
        }
    }

    @Test fun fistCapturesPalmAfterDwellAndReleasesToCoastWithAFadingTether() {
        assertFalse(update(left = fist, seconds = .03).leftTether.active)
        assertFalse(update(left = fist.copy(fourFingerAvgDist = .058)).leftTether.active)
        assertFalse(update(left = fist, seconds = .02).leftTether.active)
        val anchor = fist.palmPosition + Vec.RIGHT * .05
        val engaged = update(left = fist.copy(palmPosition = anchor), seconds = .02)
        assertTrue(engaged.leftTether.active)
        assertEquals(anchor, engaged.leftTether.anchor)
        assertEquals(Vec.ZERO, engaged.input.thrust)
        assertFalse(engaged.input.brake)

        fun drag(delta: Vec) = update(left = fist.copy(palmPosition = anchor + delta, fourFingerAvgDist = .073))
        assertEquals(Vec.ZERO, drag(Vec(.14, -.14, -.021)).input.thrust)
        val half = drag(Vec(.076, .14, -.076))
        assertEquals(0.0, half.input.right, 0.0)
        assertEquals(.5.pow(1.7), half.input.forward, 1e-9)
        assertEquals(0.0, half.input.lift, 0.0)
        assertEquals(anchor + Vec.FORWARD * .076, half.leftTether.tip)
        val pull = drag(Vec(-.14, -.14, .14))
        assertEquals(-1.0, pull.input.forward, 0.0)
        assertEquals(0.0, pull.input.right, 0.0)
        assertEquals(0.0, pull.input.lift, 0.0)
        assertEquals(anchor, pull.leftTether.anchor)
        assertEquals(anchor - Vec.FORWARD * .14, pull.leftTether.tip)

        val coast = update(left = open.copy(fourFingerAvgDist = .075))
        assertEquals(Vec.ZERO, coast.input.thrust)
        assertFalse(coast.input.brake)
        assertEquals(pull.leftTether.tip, coast.leftTether.tip)
        assertEquals(2.0 / 3.0, coast.leftTether.alpha, 1e-9)
        assertFalse(update(left = open, seconds = .1).leftTether.active)
    }

    @Test fun padProjectsOnlyForwardTravelOntoLiftAndAlsoAcceptsOrbLift() {
        val pad = GamePhase.LANDED_IDLE
        val anchor = fist.palmPosition
        update(fist, phase = pad)
        fun push(distance: Double) = update(
            fist.copy(palmPosition = anchor + Vec(.15, -.15, -distance)), phase = pad,
        )
        assertEquals(Vec.ZERO, push(-.14).input.thrust)
        assertEquals(Vec.ZERO, push(.02).input.thrust)
        val mid = push(.095)
        assertTrue(mid.input.lift > .45 && mid.input.lift < 1.0)
        assertVector(Vec.UP * HandGestureFlight.responseCurve(.095), mid.input.thrust)
        val full = push(.13)
        assertVector(Vec.UP, full.input.thrust)
        assertEquals(anchor + Vec.FORWARD * .13, full.leftTether.tip)
        val release = update(open, phase = pad)
        assertEquals(Vec.ZERO, release.input.thrust)
        assertEquals(full.leftTether.tip, release.leftTether.tip)

        gesture.toggleThrustOrb()
        repeat(5) { update(phase = pad) }
        val orb = update(right = grip.copy(palmPosition = center + Vec.UP * .09), phase = pad)
        assertTrue(orb.thrustOrb.grabbed)
        assertVector(Vec.UP, orb.input.thrust)
    }

    @Test fun landingAssistProjectsPullOntoDescentAndKeepsPushHorizontal() {
        val anchor = fist.palmPosition
        fun push(distance: Double, assist: Boolean = true): FlightInputState {
            input.handsChanged(frame(fist.copy(palmPosition = anchor + Vec(-.15, .15, -distance))))
            return input.sample(.05, GamePhase.COCKPIT_FLIGHT, landingAssist = assist)
        }
        input.handsChanged(frame(fist))
        input.sample(.05)
        assertVector(Vec.FORWARD * -1.0, push(-.13, assist = false).thrust)
        assertVector(Vec.UP * -.5.pow(1.7), push(-.076).thrust)
        assertVector(Vec.UP * -1.0, push(-.13).thrust)
        val tip = input.lastHandOutput.leftTether.tip
        assertEquals(anchor - Vec.FORWARD * .13, tip)
        input.handsChanged(frame(open))
        assertEquals(Vec.ZERO, input.sample(.05, landingAssist = true).thrust)
        assertEquals(tip, input.lastHandOutput.leftTether.tip)
        push(0.0)
        assertVector(Vec.FORWARD * .5.pow(1.7), push(.076).thrust)

        deployOrb()
        val orb = update(right = grip.copy(palmPosition = center - Vec.UP * .047), landingAssist = true)
        assertTrue(orb.thrustOrb.grabbed)
        assertVector(Vec.UP * -.5.pow(1.5), orb.input.thrust)
    }

    @Test fun surfaceFistWalkAndJumpAndThumbTurningOnlyApplyInSmoothMode() {
        fun walk(delta: Vec, axis: Vec, smooth: Boolean): FlightInputState {
            input.handsChanged(frame(fist.copy(palmPosition = fist.palmPosition + delta), thumb.copy(thumbAxis = axis)))
            return input.sample(.05, GamePhase.ON_FOOT_SURFACE, smoothMovement = smooth)
        }
        walk(Vec.ZERO, Vec.UP, true)
        val jump = walk(Vec(.14, .14, -.14), tilt(40.0), true)
        assertEquals(fist.palmPosition + Vec(.14, .14, -.14), input.lastHandOutput.leftTether.tip)
        assertTrue(jump.jump)
        assertEquals(0.0, jump.lift, 0.0)
        assertEquals(1.0, jump.right, 0.0)
        assertEquals(1.0, jump.forward, 0.0)
        assertEquals(1.0, jump.yaw, 0.0)
        val back = walk(Vec(-.14, .14, .14), tilt(-40.0), true)
        assertFalse(back.jump)
        assertEquals(-1.0, back.right, 0.0)
        assertEquals(-1.0, back.forward, 0.0)
        assertEquals(-1.0, back.yaw, 0.0)
        assertEquals(0.0, back.pitch, 0.0)
        val blinkMode = walk(Vec(.14, .14, -.14), tilt(40.0), false)
        assertFalse(blinkMode.jump || blinkMode.steering)
        assertEquals(Vec.ZERO, blinkMode.thrust)
    }

    @Test fun stopPalmHasItsOwnDwellAndHysteresisAndOnlyBrakesInFlight() {
        assertFalse(update(stop, seconds = .1, phase = GamePhase.LANDED_IDLE).input.brake)
        assertFalse(update(stop.copy(fourFingerAvgDist = .082), seconds = .1).input.brake)
        val angled = stop.copy(palmNormal = Vec(.8, 0.0, -.6))
        assertFalse(update(angled, seconds = .1).input.brake)
        assertFalse(update(stop, seconds = .079).input.brake)
        assertTrue(update(stop, seconds = .001).input.brake)
        repeat(6) {
            val held = update(angled.copy(fourFingerAvgDist = .073))
            assertTrue(held.input.brake)
            assertFalse(held.palmMenu.visible)
            assertEquals(Vec.ZERO, held.input.thrust)
        }
        assertFalse(update(stop.copy(fourFingerAvgDist = .071)).input.brake)
        assertTrue(update(stop, seconds = .08).input.brake)
        assertFalse(update(stop.copy(palmNormal = Vec.RIGHT)).input.brake)
        assertTrue(update(stop, seconds = .08).input.brake)
        val throttle = update(fist.copy(palmNormal = Vec.FORWARD))
        assertTrue(throttle.leftTether.active)
        assertFalse(throttle.input.brake || throttle.palmMenu.visible)
    }

    @Test fun flippingBetweenStopAndEyesNeverSharesDwellOrIssuesARightHandPulse() {
        assertTrue(update(stop, seconds = .1).input.brake)
        val angled = eyes.copy(palmNormal = Vec(.8, 0.0, .6))
        repeat(3) {
            val out = update(angled, seconds = .1)
            assertFalse(out.input.brake || out.palmMenu.visible)
        }
        repeat(2) {
            val out = update(eyes, thumb, seconds = .1)
            assertFalse(out.input.brake || out.palmMenu.visible)
            assertTrue(out.joystick.active)
        }
        val menu = update(eyes, thumb, seconds = .02)
        assertTrue(menu.palmMenu.visible)
        assertFalse(menu.input.brake || menu.joystick.active)
        assertEquals(eyes.palmPosition, menu.palmMenu.palmPosition)
        val held = update(angled.copy(fourFingerAvgDist = .073), open)
        assertTrue(held.palmMenu.visible)
        assertFalse(held.input.interact || held.input.brake)
        assertFalse(update(eyes.copy(fourFingerAvgDist = .071)).palmMenu.visible)
        repeat(3) { update(eyes, seconds = .1) }
        val turned = update(stop, seconds = .04)
        assertFalse(turned.palmMenu.visible || turned.input.brake)
        assertTrue(update(stop, seconds = .04).input.brake)
        repeat(3) {
            val closed = update(fist.copy(palmNormal = eyes.palmNormal), seconds = .1)
            assertFalse(closed.palmMenu.visible || closed.input.brake)
        }
    }

    @Test fun thumbsUpRequiresCurledFingersAndARaisedExtendedThumbButAllowsTiltOnceHeld() {
        for (pose in listOf(
            thumb.copy(fourFingerAvgDist = .060),
            thumb.copy(thumbExtensionDist = .064),
            thumb.copy(thumbAxis = Vec.UP * .5),
            thumb.copy(thumbAxis = Vec.RIGHT),
        )) assertFalse(update(right = pose).joystick.active)
        assertTrue(update(right = thumb).joystick.active)
        val held = update(right = thumb.copy(
            fourFingerAvgDist = .076, thumbExtensionDist = .052, thumbAxis = Vec.RIGHT))
        assertEquals(1.0, held.input.yaw, 0.0)
        assertFalse(held.input.interact)
        val released = update(right = thumb.copy(thumbExtensionDist = .051))
        assertFalse(released.input.steering || released.input.interact)
        assertTrue(released.joystick.alpha < 1.0)
        update(right = thumb)
        assertTrue(update(right = thumb.copy(fourFingerAvgDist = .077)).input.interact)
    }

    @Test fun tiltedSeatedNeutralDefinesIndependentPitchAndYawAndSurvivesPalmTranslation() {
        val neutral = Vec(.33, .89, -.32).unit()
        val forward = (neutral cross Vec.RIGHT).unit()
        val right = (forward cross neutral).unit()
        val seated = thumb.copy(thumbAxis = neutral)
        val start = update(right = seated)
        assertFalse(start.input.steering)
        assertVector(neutral, start.joystick.neutralAxis)
        assertEquals(seated.palmPosition, start.joystick.origin)
        fun steer(degrees: Double, toward: Vec): FlightInputState {
            val axis = tilt(degrees, toward, neutral)
            val out = update(right = seated.copy(thumbAxis = axis, palmPosition = Vec(.48, -.15, -.39)))
            assertVector(neutral, out.joystick.neutralAxis)
            assertVector(axis, out.joystick.currentAxis)
            return out.input
        }
        assertFalse(steer(7.9, right).steering)
        assertEquals(.5.pow(1.6), steer(23.0, right).yaw, 1e-9)
        assertEquals(1.0, steer(42.0, right).yaw, 1e-9)
        assertEquals(-1.0, steer(-42.0, right).yaw, 1e-9)
        val down = steer(40.0, forward)
        assertEquals(-1.0, down.pitch, 1e-9)
        assertEquals(0.0, down.yaw, 0.0)
        assertEquals(1.0, steer(-40.0, forward).pitch, 1e-9)
        assertFalse(steer(0.0, forward).steering)
        assertFalse(update(right = open).input.interact)
    }

    @Test fun wristRollIsIndependentOfTiltWithAWideDeadzone() {
        fun twist(degrees: Double): FlightInputState {
            val angle = degrees * PI / 180.0
            return update(right = thumb.copy(knuckleAxis = Vec(-cos(angle), sin(angle), .35))).input
        }
        twist(0.0)
        assertFalse(twist(27.9).steering)
        assertFalse(twist(-27.9).steering)
        assertEquals(.5.pow(1.5), twist(49.0).roll, 1e-9)
        assertEquals(-.5.pow(1.5), twist(-49.0).roll, 1e-9)
        assertEquals(1.0, twist(71.0).roll, 0.0)
        val mixed = update(right = thumb.copy(
            thumbAxis = Vec(1.0, 1.0, 1.0).unit(), knuckleAxis = Vec.UP))
        assertTrue(mixed.input.roll > .99 && mixed.input.yaw > .99 && mixed.input.pitch > .99)
    }

    @Test fun onlyShortLowTiltReleasesCountAsPulses() {
        repeat(3) { update(right = thumb, seconds = .1) }
        assertTrue(update(right = open).input.interact)
        assertFalse(update(right = open).input.interact)
        update(right = thumb)
        update(right = thumb.copy(thumbAxis = tilt(10.1)))
        update(right = thumb)
        assertFalse(update(right = open).input.interact)
        update(right = thumb)
        update(right = thumb.copy(thumbAxis = tilt(10.0)))
        assertTrue(update(right = open).input.interact)
        repeat(4) { update(right = thumb, seconds = .1) }
        assertFalse(update(right = open).input.interact)
    }

    private fun pulse(phase: GamePhase, gaze: Vec = Vec.FORWARD): FlightInputState {
        input.handsChanged(frame(right = thumb).copy(headForward = gaze))
        assertFalse(input.sample(.05, phase).interact)
        input.handsChanged(frame(right = open).copy(headForward = gaze))
        return input.sample(.05, phase)
    }

    @Test fun singlePulseLocksOnceAndTwoPulsesStartAutopilotWithoutUnlocking() {
        val sim = FlightSimulation(ShipFlightPhysics.approachingRose())
        val phase = sim.state.phase
        val gaze = Vec(.01, 0.0, -1.0).unit()
        assertEquals(FlightInputState.IDLE, pulse(phase, gaze))
        repeat(3) { assertFalse(input.sample(.1, phase).toggleLock) }
        val lock = input.sample(.1, phase)
        assertTrue(lock.toggleLock)
        assertEquals(gaze, lock.aim)
        assertEquals(SolarSystemConfig.rose.id, sim.advance(dt, lock).systems.lockedBodyId)
        assertFalse(input.sample(.1, phase).toggleLock)
        assertEquals(FlightInputState.IDLE, pulse(phase))
        val auto = pulse(phase, gaze)
        assertTrue(auto.toggleAutopilot && auto.requireTargetGaze)
        assertEquals(gaze, auto.aim)
        assertFalse(auto.toggleLock || auto.interact)
        assertTrue(sim.advance(dt, auto).systems.mode.automatic)
        repeat(5) { assertSame(FlightInputState.IDLE, input.sample(.1, phase)) }
    }

    @Test fun pulseBoardsFromPierAndDisembarksFromLandedSeat() {
        val sim = FlightSimulation()
        val board = pulse(GamePhase.ON_FOOT_SURFACE)
        assertTrue(board.interact)
        assertEquals(ShipFlightPhysics.BOARDING_RING, sim.advance(dt, board).player.blinkDestination)
        repeat(24) { sim.advance(dt, FlightInputState.IDLE) }
        assertEquals(GamePhase.BOARDING_BEAM, sim.state.phase)
        repeat(240) { sim.advance(dt, FlightInputState.IDLE) }
        assertEquals(GamePhase.LANDED_IDLE, sim.state.phase)
        val exit = pulse(GamePhase.LANDED_IDLE)
        assertTrue(exit.interact)
        assertEquals(GamePhase.DISEMBARKING, sim.advance(dt, exit).phase)
    }

    @Test fun heldThumbUsesAimRayAndCommitsTheLastPreviewInTheSurfaceFrameOnlyOnce() {
        val position = Vec(2.0, 3.0, -1.0)
        val surface = Attitude.axisAngle(Vec.RIGHT, .65)
        val yaw = .78
        fun sample(right: HandPoseSample): FlightInputState {
            input.handsChanged(frame(right = right))
            return input.sample(.1, GamePhase.ON_FOOT_SURFACE, position, yaw, surface)
        }
        repeat(3) { assertNull(sample(thumb).teleportAim) }
        val preview = sample(thumb)
        assertEquals(thumb.aimOrigin, preview.teleportOrigin)
        val offset = requireNotNull(preview.teleportAim)
        assertEquals(thumb.aimOrigin!!.x, offset.x, 1e-9)
        assertTrue(offset.z < -1.0)
        val expected = position + (surface * Attitude.axisAngle(Vec.UP, yaw)).rotate(offset.copy(y = 0.0))
        val release = sample(open)
        assertNull(release.teleportAim)
        assertFalse(release.interact)
        assertVector(expected, requireNotNull(release.teleportTarget))
        assertNull(sample(open).teleportTarget)
    }

    @Test fun tiltedThumbCanAimFromThePalmAndLosingTheRayOrTrackingCancelsTheBlink() {
        val noRay = thumb.copy(aimOrigin = null, aimDirection = null)
        val tilted = noRay.copy(thumbAxis = tilt(28.0))
        fun sample(right: HandPoseSample?): FlightInputState {
            input.handsChanged(frame(right = right))
            return input.sample(.05, GamePhase.ON_FOOT_SURFACE)
        }
        assertNull(sample(noRay).teleportAim)
        val preview = sample(tilted)
        assertEquals(tilted.palmPosition, preview.teleportOrigin)
        assertTrue(requireNotNull(preview.teleportAim).x > tilted.palmPosition.x)
        assertEquals(0.0, preview.yaw, 0.0)
        assertEquals(preview.teleportAim!!.copy(y = 0.0), sample(open).teleportTarget)
        sample(noRay)
        assertNotNull(sample(tilted).teleportAim)
        assertNull(sample(tilted.copy(aimDirection = Vec.UP)).teleportAim)
        assertNull(sample(open).teleportTarget)
        sample(noRay)
        assertNotNull(sample(tilted).teleportAim)
        assertNull(sample(null).teleportTarget)
        val after = sample(open)
        assertNull(after.teleportTarget)
        assertFalse(after.interact)
    }

    private fun deployOrb() {
        gesture.toggleThrustOrb()
        repeat(5) { update() }
        assertTrue(gesture.orbFloating)
    }

    @Test fun consolePickupDeploysOnceAndConsumesTheThumbUntilTheGripLeavesTheConsole() {
        val dock = HandGestureFlight.CONSOLE_ORB_POS
        val pickup = thumb.copy(palmPosition = dock + Vec.RIGHT * .159, fourFingerAvgDist = .059)
        val outside = pickup.copy(palmPosition = dock + Vec.RIGHT * .161)
        assertTrue(update(right = outside).joystick.active)
        assertFalse(gesture.orbFloating)
        val first = update(right = pickup, phase = GamePhase.LANDED_IDLE)
        assertTrue(gesture.orbFloating && first.thrustOrb.floating)
        assertFalse(first.joystick.active || first.thrustOrb.grabbed || first.input.interact)
        assertEquals(.2, first.thrustOrb.deployProgress, 1e-9)
        repeat(4) { i ->
            val next = update(right = pickup)
            assertEquals((i + 2) * .2, next.thrustOrb.deployProgress, 1e-9)
            assertEquals(Vec(.27, -.24, -.44), next.thrustOrb.center)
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
        input.handsChanged(frame(right = grip.copy(palmPosition = center + Vec.UP * .09)))
        assertEquals(1.0, input.sample(.05).lift, 0.0)
        assertTrue(input.lastHandOutput.thrustOrb.grabbed)
        input.panelVisible = true
        assertSame(FlightInputState.IDLE, input.sample(.05))
        val released = input.lastHandOutput.thrustOrb
        assertTrue(released.floating)
        assertFalse(released.grabbed)
        assertEquals(.09 * exp(-18.0 * .05), released.knobOffset.y, 1e-9)
        input.toggleThrustOrb()
        assertFalse(input.thrustOrbFloating)
        repeat(5) { i ->
            assertSame(FlightInputState.IDLE, input.sample(.05))
            assertEquals((4 - i) / 5.0, input.lastHandOutput.thrustOrb.deployProgress, 1e-9)
        }
        input.sample(.1)
        assertSame(HandGestureOutput.IDLE, input.lastHandOutput)
    }

    @Test fun floatingHubTakesPriorityAtGrabRangeAndLeavesMidAirSteeringAvailableOutside() {
        gesture.toggleThrustOrb()
        val underThreshold = update(right = grip, seconds = .1)
        assertFalse(underThreshold.thrustOrb.grabbed)
        assertFalse(update(right = grip, seconds = .06).thrustOrb.grabbed)
        val grabbed = update(right = grip, seconds = .01)
        assertTrue(grabbed.thrustOrb.grabbed)
        assertFalse(grabbed.joystick.active || grabbed.input.interact)
        assertFalse(update(right = open).input.interact)
        val outside = grip.copy(palmPosition = center + Vec.RIGHT * .121)
        assertTrue(update(right = outside).joystick.active)
        val turn = update(right = outside.copy(thumbAxis = tilt(45.0)))
        assertFalse(turn.thrustOrb.grabbed)
        assertEquals(1.0, turn.input.yaw, 0.0)
        val inside = update(right = outside.copy(palmPosition = center + Vec.RIGHT * .119, thumbAxis = tilt(45.0)))
        assertTrue(inside.thrustOrb.grabbed)
        assertFalse(inside.joystick.active)
        assertEquals(1.0, inside.input.right, 0.0)
        assertEquals(0.0, inside.input.yaw, 0.0)
        assertFalse(update(right = open).input.interact)
        assertFalse(update(right = grip.copy(fourFingerAvgDist = .062)).thrustOrb.grabbed)
        assertTrue(update(right = grip.copy(fourFingerAvgDist = .061)).thrustOrb.grabbed)
        gesture.toggleThrustOrb()
        val stowing = update(right = open)
        assertFalse(stowing.thrustOrb.floating || stowing.thrustOrb.grabbed || stowing.input.interact)
        assertEquals(.8, stowing.thrustOrb.deployProgress, 1e-9)
    }

    @Test fun orbDragDrivesAllSixAxesAndSpringsBackWithoutResidualThrust() {
        deployOrb()
        val held = update(right = grip, phase = GamePhase.LANDED_IDLE)
        assertTrue(held.thrustOrb.grabbed)
        assertEquals(Vec.ZERO, held.input.thrust)
        fun drag(delta: Vec) = update(right = grip.copy(palmPosition = center + delta, fourFingerAvgDist = .075))
        assertEquals(Vec.ZERO, drag(Vec(.011, -.011, .011)).input.thrust)
        assertEquals(.5.pow(1.5), drag(Vec.FORWARD * .047).input.forward, 1e-9)
        for (axis in listOf(Vec.RIGHT, Vec.UP, Vec.FORWARD)) {
            for (sign in listOf(-1.0, 1.0)) {
                val direction = axis * sign
                val out = drag(direction * .16)
                assertTrue(out.thrustOrb.grabbed)
                assertFalse(out.joystick.active)
                assertVector(direction * .095, out.thrustOrb.knobOffset)
                assertVector(direction, out.input.thrust)
            }
        }
        val released = update(right = grip.copy(fourFingerAvgDist = .077))
        assertFalse(released.thrustOrb.grabbed || released.input.interact)
        assertEquals(Vec.ZERO, released.input.thrust)
        assertVector(Vec.FORWARD * (.095 * exp(-18.0 * .05)), released.thrustOrb.knobOffset)
        repeat(6) { assertEquals(Vec.ZERO, update(right = open).input.thrust) }
        assertEquals(Vec.ZERO, update(right = open).thrustOrb.knobOffset)
    }

    @Test fun twoHandThrustAddsCancelsAndClampsZWhileOrbAloneDrivesXAndY() {
        deployOrb()
        update(fist, grip)
        fun combine(left: Vec, right: Vec) = update(
            fist.copy(palmPosition = fist.palmPosition + left),
            grip.copy(palmPosition = center + right),
        ).input
        val mixed = combine(Vec(.076, .076, -.076), Vec(.047, -.047, -.047))
        assertEquals(.5.pow(1.5), mixed.right, 1e-9)
        assertEquals(-.5.pow(1.5), mixed.lift, 1e-9)
        assertEquals(.5.pow(1.7) + .5.pow(1.5), mixed.forward, 1e-9)
        assertEquals(Vec.ZERO, combine(Vec(.14, .14, -.14), Vec.FORWARD * -.09).thrust)
        assertEquals(1.0, combine(Vec.FORWARD * .14, Vec.FORWARD * .09).forward, 0.0)
        val full = combine(Vec(-.14, .14, .14), Vec(-.05, .05, .05))
        assertEquals(HandGestureFlight.orbResponseCurve(-.05), full.right, 1e-9)
        assertEquals(HandGestureFlight.orbResponseCurve(.05), full.lift, 1e-9)
        assertEquals(-1.0, full.forward, 0.0)
    }

    @Test fun everyNonCockpitPhaseAutoDocksAndRefusesConsolePickup() {
        for (phase in listOf(GamePhase.ON_FOOT_SURFACE, GamePhase.BOARDING_BEAM, GamePhase.DISEMBARKING)) {
            deployOrb()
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

    @Test fun frozenTrackingDropsBothControlsWithoutTurningTheThumbReleaseIntoAPulse() {
        update(fist, thumb)
        val frozen = frame(
            fist.copy(palmPosition = fist.palmPosition + Vec.FORWARD * .14),
            thumb.copy(thumbAxis = tilt(38.0)),
        )
        fun sample() = gesture.update(frozen, GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, .08)
        val moving = sample()
        assertTrue(moving.input.yaw > .99 && moving.input.forward > .99)
        repeat(2) { assertTrue(sample().trackingActive) }
        val dropped = sample()
        assertFalse(dropped.trackingActive)
        assertSame(FlightInputState.IDLE, dropped.input)
        assertTrue(dropped.leftTether.active && dropped.joystick.active)
        assertSame(HandGestureOutput.IDLE, sample())
        assertEquals(FlightInputState.IDLE, update(open, open).input)
        update(right = thumb)
        assertFalse(update(left = open).input.interact)
        assertFalse(update(right = open).input.interact)
    }

    @Test fun staleOrMissingPalmClearsStopAndMenuAndAnOpenMenuBlocksOrbGrabs() {
        deployOrb()
        assertTrue(update(stop, seconds = .1).input.brake)
        assertFalse(update(right = grip).input.brake)
        repeat(2) { update(eyes, grip, seconds = .1) }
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
