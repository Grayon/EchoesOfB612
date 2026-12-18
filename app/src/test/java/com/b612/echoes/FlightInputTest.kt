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

    private fun hand(
        pinchPos: Vec = Vec(-0.22, -0.25, -0.38),
        pinchDist: Double = 0.070,
        palmPos: Vec = pinchPos + Vec(0.0, -0.04, 0.05),
        palmNormal: Vec = Vec(0.0, -1.0, 0.0),
        knuckleAxis: Vec = Vec(-1.0, 0.0, 0.0),
        threeAvg: Double = 0.095,
        fourAvg: Double = 0.095,
        aimOrigin: Vec? = pinchPos,
        aimDir: Vec? = Vec(0.0, -0.4, -0.9).unit(),
    ) = HandPoseSample(
        pinchPoint = pinchPos,
        pinchDistance = pinchDist,
        palmPosition = palmPos,
        palmNormal = palmNormal,
        knuckleAxis = knuckleAxis,
        middleRingLittleAvgDist = threeAvg,
        fourFingerAvgDist = fourAvg,
        aimOrigin = aimOrigin,
        aimDirection = aimDir,
    )

    @Test fun handAndStickCommitOnlyThePreviewOwnedByTheFirstSource() {
        val pinch = hand(pinchDist = .018)
        fun sampleHand(frame: Long, distance: Double, stick: Float): FlightInputState {
            input.handsChanged(HandTrackingFrame(right = pinch.copy(pinchDistance = distance), timestampNanos = frame))
            input.controllerChanged(ControllerActionData(pad(vertical = stick), pad()))
            return input.sample(.1, GamePhase.ON_FOOT_SURFACE)
        }
        val stickPreview = sampleHand(1, .018, 1f).teleportAim
        sampleHand(2, .018, 1f)
        val both = sampleHand(3, .018, 1f)
        assertTrue(input.lastHandOutput.teleportAim.active)
        assertEquals(stickPreview, both.teleportAim)
        assertNull(both.teleportOrigin)
        assertNull(sampleHand(4, .07, 1f).teleportTarget)
        assertEquals(stickPreview, sampleHand(5, .07, 0f).teleportTarget)
        sampleHand(6, .018, 0f)
        sampleHand(7, .018, 0f)
        val handPreview = sampleHand(8, .018, 0f)
        assertNotNull(handPreview.teleportOrigin)
        assertEquals(handPreview.teleportAim, sampleHand(9, .018, 1f).teleportAim)
        assertNotNull(sampleHand(10, .07, 1f).teleportTarget)
        assertNull(sampleHand(11, .07, 0f).teleportTarget)
    }

    @Test fun missingHandsKeepFadingBeforeSharingIdleOutput() {
        val gesture = HandGestureFlight()
        fun update(frame: HandTrackingFrame?) =
            gesture.update(frame, GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, .08)
        val pinch = hand(pinchDist = .018)
        assertTrue(update(HandTrackingFrame(pinch, pinch, timestampNanos = 1L)).rightTether.active)
        val fading = update(null)
        assertTrue(fading.leftTether.active && fading.rightTether.active)
        assertSame(FlightInputState.IDLE, fading.input)
        assertSame(HandGestureOutput.IDLE, update(null))
        assertSame(HandGestureOutput.IDLE, update(HandTrackingFrame(timestampNanos = 2L)))
        assertSame(FlightInputState.IDLE, input.sample(dt))
    }

    @Test fun leftPinchAirAnchorDeadzoneCurveAndReleaseCoast() {
        val gesture = HandGestureFlight()
        val anchor = Vec(-0.22, -0.25, -0.38)
        var ts = 1_000_000L

        // Engage pinch at anchor -> deadzone keeps thrust exactly zero.
        val engaged = gesture.update(
            HandTrackingFrame(left = hand(pinchPos = anchor, pinchDist = 0.018), timestampNanos = ts),
            GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, dt,
        )
        assertTrue(engaged.leftTether.active)
        assertEquals(Vec.ZERO, engaged.input.thrust)

        // Move 1.5cm forward (< 2cm deadzone) -> still zero thrust.
        ts += 16_000_000L
        val insideDeadzone = gesture.update(
            HandTrackingFrame(left = hand(pinchPos = anchor + Vec(0.0, 0.0, -0.015), pinchDist = 0.020), timestampNanos = ts),
            GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, dt,
        )
        assertEquals(0.0, insideDeadzone.input.forward, 1e-9)

        // Move 7cm forward & 12cm up -> smooth progressive curve & full lift.
        ts += 16_000_000L
        val dragged = gesture.update(
            HandTrackingFrame(left = hand(pinchPos = anchor + Vec(0.0, 0.12, -0.07), pinchDist = 0.022), timestampNanos = ts),
            GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, dt,
        )
        assertEquals(1.0, dragged.input.lift, 1e-6)
        assertTrue(dragged.input.forward in 0.25..0.32) // 0.5^1.8 = 0.287

        // Release pinch (> 4.2cm) -> immediate zero thrust for pure Newtonian coasting.
        ts += 16_000_000L
        val released = gesture.update(
            HandTrackingFrame(left = hand(pinchPos = anchor + Vec(0.0, 0.12, -0.07), pinchDist = 0.055), timestampNanos = ts),
            GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, dt,
        )
        assertEquals(Vec.ZERO, released.input.thrust)
        assertTrue(released.leftTether.alpha < 1.0)
    }

    @Test fun leftFistBrakesAndAntiFistBlocksAccidentalPinch() {
        val gesture = HandGestureFlight()
        var ts = 1_000_000L
        // Closed fist has small thumb-index distance too, but anti-fist guard must block thrust.
        var last = gesture.update(
            HandTrackingFrame(
                left = hand(pinchDist = 0.022, threeAvg = 0.045, fourAvg = 0.044),
                timestampNanos = ts,
            ),
            GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, 0.05,
        )
        assertEquals(Vec.ZERO, last.input.thrust)
        assertFalse(last.leftTether.active)

        // Hold fist past 0.08s dwell -> engages Match Velocity brake.
        ts += 50_000_000L
        last = gesture.update(
            HandTrackingFrame(
                left = hand(pinchDist = 0.022, threeAvg = 0.045, fourAvg = 0.044),
                timestampNanos = ts,
            ),
            GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, 0.05,
        )
        assertTrue(last.input.brake)
        assertEquals(Vec.ZERO, last.input.thrust)
    }

    @Test fun rightPinchDrivesPitchYawWristRollAndQuickTapInteract() {
        val gesture = HandGestureFlight()
        val anchor = Vec(0.24, -0.22, -0.38)
        var ts = 1_000_000L

        // Quick right pinch tap (< 0.28s, < 2.2cm) triggers contextual interact.
        gesture.update(
            HandTrackingFrame(right = hand(pinchPos = anchor, pinchDist = 0.018), timestampNanos = ts),
            GamePhase.LANDED_IDLE, Vec.ZERO, 0.0, 0.05,
        )
        ts += 60_000_000L
        val tapRelease = gesture.update(
            HandTrackingFrame(right = hand(pinchPos = anchor + Vec(0.005, 0.0, 0.0), pinchDist = 0.060), timestampNanos = ts),
            GamePhase.LANDED_IDLE, Vec.ZERO, 0.0, 0.05,
        )
        assertTrue(tapRelease.input.interact)

        // Flight pinch + drag + 50-degree clockwise wrist twist produces simultaneous pitch, yaw, and roll.
        ts += 60_000_000L
        gesture.update(
            HandTrackingFrame(
                right = hand(pinchPos = anchor, pinchDist = 0.018, knuckleAxis = Vec(-1.0, 0.0, 0.0)),
                timestampNanos = ts,
            ),
            GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, 0.05,
        )
        ts += 60_000_000L
        val twist = 50.0 * PI / 180.0
        val twisted = Vec(-cos(twist), sin(twist), 0.0)
        val flightOut = gesture.update(
            HandTrackingFrame(
                right = hand(
                    pinchPos = anchor + Vec(0.12, 0.12, 0.0),
                    pinchDist = 0.020,
                    knuckleAxis = twisted,
                ),
                timestampNanos = ts,
            ),
            GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, 0.05,
        )
        assertEquals(1.0, flightOut.input.yaw, 1e-6)
        assertEquals(1.0, flightOut.input.pitch, 1e-6)
        assertTrue("Expected positive clockwise roll, got ${flightOut.input.roll}", flightOut.input.roll > 0.45)
    }

    @Test fun palmFlipRevealsMicroMenuAndStaleTrackingDropsAnchors() {
        val gesture = HandGestureFlight()
        val palmPos = Vec(-0.20, -0.15, -0.35)
        val facingHead = (Vec.ZERO - palmPos).unit()
        var ts = 1_000_000L

        // Hold left palm toward eyes past 0.25s dwell -> menu opens.
        var out = gesture.update(
            HandTrackingFrame(left = hand(palmPos = palmPos, palmNormal = facingHead), timestampNanos = ts),
            GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, 0.10,
        )
        assertFalse(out.palmMenu.visible)
        repeat(4) {
            ts += 50_000_000L
            out = gesture.update(
                HandTrackingFrame(left = hand(palmPos = palmPos, palmNormal = facingHead), timestampNanos = ts),
                GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, 0.05,
            )
        }
        assertTrue(out.palmMenu.visible)

        // Freeze timestamp past 0.20s stale timeout -> safely drops menu and any active anchors.
        repeat(4) {
            out = gesture.update(
                HandTrackingFrame(left = hand(palmPos = palmPos, palmNormal = facingHead), timestampNanos = ts),
                GamePhase.COCKPIT_FLIGHT, Vec.ZERO, 0.0, 0.08,
            )
        }
        assertFalse(out.palmMenu.visible)
        assertFalse(out.trackingActive)
        assertEquals(Vec.ZERO, out.input.thrust)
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
