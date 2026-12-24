package com.b612.echoes.input

import android.view.KeyEvent
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.Signals
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.FlightSimulation
import com.b612.echoes.physics.Vec
import com.pico.spatial.tracking.controller.ControllerActionData
import kotlin.math.abs
import kotlin.math.sign

/**
 * Unified input arbiter combining tactile hand gestures, PICO controllers, keyboard,
 * palm micro-menu clicks, and accessibility commands. Sampled once per ECS SceneEvents.Update.
 */
class UnifiedFlightInput(private val clockNanos: () -> Long = { System.nanoTime() }) {
    private val held = mutableSetOf<Int>()
    // Android can deliver both key events before the next scene frame.
    private val unsampled = mutableSetOf<Int>()
    private val handGesture = HandGestureFlight()
    // Provider callbacks run off the scene thread. Publish the sample and its age together.
    private var controller: ControllerActionData? = null
    private var controllerAt = 0L
    private var awaitingNeutral = false
    private var controllerInterrupted = false
    @Volatile private var latestHands: HandTrackingFrame? = null
    @Volatile var lastHandOutput: HandGestureOutput = HandGestureOutput.IDLE
        private set
    val thrustOrbFloating: Boolean get() = handGesture.orbFloating

    private var gripDuration = 0.0
    private var gripUsedAsModifier = false
    private var gripRoll = false
    private var roll = false
    private var lastButtons = 0
    private var pending = FlightInputState.IDLE
    private var tapDelay = 0.0
    private var tapAim = Vec.FORWARD
    private var aimSource = 0
    private var aimHeld = 0
    private var aimOffset: Vec? = null
    private var jumpHeld = false
    var onPanel: () -> Unit = {}
    var onAlbum: () -> Unit = {}
    var panelVisible = false
        set(value) {
            field = value
            if (value) cancelAim()
        }
    // The active album page owns this selection across pause/resume. Its DisposableEffect
    // clears it on page change or dismissal, independently of physical input resets.
    @Volatile var auditionId: String? = null
    var holdMatch = false
    var demoShortcuts = false

    // Timed command pulse (used by accessibility actions & unit tests)
    private var pulse = FlightInputState.IDLE
    private var pulseSeconds = 0.0

    @Synchronized
    fun controllerChanged(snapshot: ControllerActionData) {
        val now = clockNanos()
        // The first callback after a stall may arrive before the next scene update.
        expireController(now)
        controllerAt = now
        if (awaitingNeutral && !snapshot.isNeutral()) return
        awaitingNeutral = false
        controller = snapshot
    }

    private fun expireController(now: Long) {
        if (controller != null && now - controllerAt > CONTROLLER_TIMEOUT_NS) {
            controller = null
            awaitingNeutral = true
            controllerInterrupted = true
        }
    }

    @Synchronized
    private fun currentController(): ControllerActionData? {
        if (controller != null) expireController(clockNanos())
        if (controllerInterrupted) {
            controllerInterrupted = false
            clearControllerEdges()
            if (aimSource == AIM_STICK) cancelAim()
            aimHeld = aimHeld and AIM_STICK.inv()
        }
        return controller
    }

    private fun ControllerActionData.isNeutral() =
        !left.gripPressed && !right.gripPressed && !right.aButtonPressed && buttons() == 0 &&
            left.triggerValue <= TRIGGER_DEAD_ZONE && right.triggerValue <= TRIGGER_DEAD_ZONE &&
            abs(left.thumbstickValue.x) <= STICK_DEAD_ZONE && abs(left.thumbstickValue.y) <= STICK_DEAD_ZONE &&
            abs(right.thumbstickValue.x) <= STICK_DEAD_ZONE && abs(right.thumbstickValue.y) <= STICK_DEAD_ZONE

    private fun ControllerActionData.buttons(): Int {
        var mask = 0
        if (right.bButtonPressed) mask = mask or LOCK
        if (right.thumbstickPressed) mask = mask or AUTO
        if (left.xButtonPressed) mask = mask or INTERACT
        if (left.yButtonPressed) mask = mask or LIGHTS
        if (left.thumbstickPressed) mask = mask or PANEL
        return mask
    }

    private fun clearControllerEdges() {
        gripDuration = 0.0
        gripUsedAsModifier = false
        gripRoll = false
        lastButtons = 0
        jumpHeld = false
    }

    fun handsChanged(frame: HandTrackingFrame?) { latestHands = frame }

    fun key(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (demoShortcuts && code == KeyEvent.KEYCODE_0) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                visit(FlightSimulation.RETURN_FROM_TOUR)
            }
            return true
        }
        if (demoShortcuts && code in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_8) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                visit(Signals.all[code - KeyEvent.KEYCODE_1].id)
            }
            return true
        }
        if (code !in mappedKeys) return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                val firstPress = held.add(code)
                if (firstPress) {
                    unsampled.add(code)
                    when (code) {
                        KeyEvent.KEYCODE_R -> toggleRoll()
                        KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_ENTER -> triggerInteract()
                        KeyEvent.KEYCODE_TAB -> triggerLock()
                        KeyEvent.KEYCODE_P -> triggerAutopilot()
                        KeyEvent.KEYCODE_M -> onPanel()
                        KeyEvent.KEYCODE_C -> triggerToggleHeadlights()
                        KeyEvent.KEYCODE_L -> triggerLanding()
                        KeyEvent.KEYCODE_J -> triggerJump()
                        KeyEvent.KEYCODE_V -> toggleMovement()
                        KeyEvent.KEYCODE_B -> toggleTurning()
                        KeyEvent.KEYCODE_H -> collect()
                        KeyEvent.KEYCODE_N -> finale()
                        KeyEvent.KEYCODE_Y -> toggleMR()
                        KeyEvent.KEYCODE_O -> onAlbum()
                        KeyEvent.KEYCODE_G -> triggerDisembark()
                        KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_X -> triggerReturnToPad()
                    }
                }
            }
            KeyEvent.ACTION_UP -> held.remove(code)
            else -> return false
        }
        return true
    }

    fun toggleRoll() { roll = !roll }
    fun toggleThrustOrb() { handGesture.toggleThrustOrb() }
    fun beginSpatialOrbDrag() { handGesture.beginSpatialOrbDrag() }
    fun addSpatialOrbDrag(deltaMeters: Vec) { handGesture.addSpatialOrbDrag(deltaMeters) }
    fun endSpatialOrbDrag() { handGesture.endSpatialOrbDrag() }
    fun triggerSnapTurn(sign: Int) {}
    fun triggerStepForward() {}
    fun triggerInteract() { pending = pending.copy(interact = true) }
    fun triggerBoard() { pending = pending.copy(board = true) }
    fun triggerDisembark() { pending = pending.copy(disembark = true) }
    fun triggerToggleHeadlights() { pending = pending.copy(toggleHeadlights = true) }
    fun triggerReturnToPad() { pending = pending.copy(returnToPad = true) }
    fun triggerLock() { pending = pending.copy(toggleLock = true) }
    fun triggerAutopilot() { pending = pending.copy(toggleAutopilot = true) }
    fun triggerLanding() { pending = pending.copy(toggleLanding = true) }
    fun triggerJump() { pending = pending.copy(jump = true) }
    fun toggleMovement() { pending = pending.copy(toggleMovement = true) }
    fun toggleTurning() { pending = pending.copy(toggleTurning = true) }
    fun toggleMR() { pending = pending.copy(toggleMR = true) }
    fun collect() { pending = pending.copy(collect = true) }
    fun finale() { pending = pending.copy(finale = true) }
    fun visit(id: String) { pending = pending.copy(visit = id) }

    /** Bounded command pulse for accessibility actions and automated verification. */
    fun actuate(command: FlightInputState, seconds: Double): Boolean {
        pulse = command.heldOnly()
        pulseSeconds = seconds
        pending = pending.withEdges(command)
        return true
    }

    @Synchronized
    fun reset() {
        if (controller != null) awaitingNeutral = true
        controller = null
        controllerInterrupted = false
        clearControllerEdges()
        roll = false
        latestHands = null
        handGesture.reset()
        lastHandOutput = HandGestureOutput.IDLE
        held.clear()
        unsampled.clear()
        pulseSeconds = 0.0
        pulse = FlightInputState.IDLE
        pending = FlightInputState.IDLE
        tapDelay = 0.0
        cancelAim()
        aimHeld = 0
        holdMatch = false
    }

    private fun down(code: Int) = code in held || code in unsampled

    private fun axis(positive: Int, negative: Int) =
        (if (down(positive)) 1.0 else 0.0) - (if (down(negative)) 1.0 else 0.0)

    private fun deadZone(x: Float) = if (!x.isFinite() || abs(x) <= STICK_DEAD_ZONE) 0.0
        else sign(x.toDouble()) * ((abs(x.toDouble()) - .2) / .8).coerceAtMost(1.0)

    private fun trigger(value: Float) = if (!value.isFinite() || value <= TRIGGER_DEAD_ZONE) 0.0
        else ((value.toDouble() - .08) / .92).coerceAtMost(1.0)

    private fun cancelAim() {
        aimSource = 0
        aimOffset = null
    }

    /** Only the source that started a blink in teleport mode can release it.
     * Track holds even while blocked, so closing a panel cannot re-arm a held stick. */
    private fun updateAim(
        allowed: Boolean, stickX: Double, stickY: Double, hand: HandGestureOutput,
        position: Vec, yaw: Double, basis: Attitude,
    ) {
        var heldNow = 0
        if (down(KeyEvent.KEYCODE_T)) heldNow = heldNow or AIM_KEY
        if (stickY > .18) heldNow = heldNow or AIM_STICK
        if (hand.teleportAim.active) heldNow = heldNow or AIM_HAND
        val started = heldNow and aimHeld.inv()
        aimHeld = heldNow
        if (!allowed) {
            cancelAim()
            return
        }
        if (aimSource == 0) {
            aimSource = when {
                started and AIM_KEY != 0 -> AIM_KEY
                started and AIM_STICK != 0 -> AIM_STICK
                started and AIM_HAND != 0 -> AIM_HAND
                else -> return
            }
        }
        if (heldNow and aimSource != 0) {
            aimOffset = when (aimSource) {
                AIM_KEY -> KEY_OFFSET
                AIM_STICK -> Vec(stickX, 0.0, -stickY).limited(1.0) * 8.5
                else -> hand.teleportAim.localOffsetFromEye
            }
            return
        }
        // Tracking loss / invalid ray has no explicit hand release target.
        val target = if (aimSource == AIM_HAND) hand.input.teleportTarget else aimOffset?.let {
            position + (basis * Attitude.axisAngle(Vec.UP, yaw)).rotate(it)
        }
        cancelAim()
        if (target != null) pending = pending.copy(teleportTarget = target)
    }

    fun sample(
        dt: Double,
        phase: GamePhase = GamePhase.COCKPIT_FLIGHT,
        playerLocalPos: Vec = Vec.ZERO,
        playerLocalYaw: Double = 0.0,
        surfaceBasis: Attitude = IDENTITY,
        smoothMovement: Boolean = false,
        landingAssist: Boolean = false,
    ): FlightInputState {
        val pad = currentController()
        val leftPad = pad?.left
        val rightPad = pad?.right

        val grip = leftPad?.gripPressed == true || rightPad?.gripPressed == true
        val buttons = pad?.buttons() ?: 0
        val pressed = buttons and lastButtons.inv()
        lastButtons = buttons
        // Read physical edges before applying grip modifiers. Consume the entire
        // opening/closing frame even if the window callback changes visibility later.
        val rightClick = pressed and AUTO != 0
        val leftClick = pressed and PANEL != 0
        val panelKey = leftClick && !grip
        if (panelKey) onPanel()
        val blocked = panelVisible || panelKey
        if (blocked) {
            gripDuration = 0.0
            gripUsedAsModifier = grip
        } else if (grip) {
            gripDuration += dt
            if (rightClick || leftClick) gripUsedAsModifier = true
        } else {
            if (!gripUsedAsModifier && gripDuration > 0.0 && gripDuration < 0.35) gripRoll = !gripRoll
            gripDuration = 0.0
            gripUsedAsModifier = false
        }

        if (!blocked) {
            if (pressed and LOCK != 0 || (rightClick && grip)) triggerLock()
            if (rightClick && !grip) triggerAutopilot()
            if (pressed and LIGHTS != 0 || (leftClick && grip)) triggerToggleHeadlights()
            if (pressed and INTERACT != 0) {
                if (phase == GamePhase.COCKPIT_FLIGHT) triggerLanding() else triggerInteract()
            }
        }

        val frame = if (blocked) null else latestHands
        val handOut = handGesture.update(frame, phase, playerLocalPos, playerLocalYaw, dt,
            smoothMovement, surfaceBasis, landingAssist = landingAssist)
        lastHandOutput = handOut
        val hand = handOut.input
        // Defer a single in-flight pulse so an intentional double thumbs-up never
        // unlocks the very target that should be approached.
        if (phase != GamePhase.COCKPIT_FLIGHT || blocked || handOut.palmMenu.visible || hand.steering) {
            tapDelay = 0.0
            if (hand.interact && !blocked && !handOut.palmMenu.visible) triggerInteract()
        } else if (hand.interact) {
            if (tapDelay > 0.0) {
                pending = pending.copy(toggleAutopilot = true, requireTargetGaze = true,
                    aim = frame?.headForward ?: tapAim)
                tapDelay = 0.0
            } else {
                tapDelay = 0.4
                tapAim = frame?.headForward ?: Vec.FORWARD
            }
        } else if (tapDelay > 0.0) {
            tapDelay -= dt
            if (tapDelay <= 1e-9) {
                tapDelay = 0.0
                pending = pending.copy(toggleLock = true, aim = tapAim)
            }
        }
        val foot = phase == GamePhase.ON_FOOT_SURFACE
        val teleport = foot && !smoothMovement
        val stickX = deadZone(leftPad?.thumbstickValue?.x ?: 0f)
        val stickY = deadZone(leftPad?.thumbstickValue?.y ?: 0f)
        updateAim(teleport && !pending.toggleMovement && !blocked && !handOut.palmMenu.visible,
            stickX, stickY, handOut, playerLocalPos, playerLocalYaw, surfaceBasis)
        val jump = foot && (hand.jump || (rightPad?.triggerValue ?: 0f) > .65f)
        if (!blocked && jump && !jumpHeld) triggerJump()
        jumpHeld = jump
        val commands = pending
        pending = FlightInputState.IDLE

        val translate = !blocked && !teleport
        val right = axis(KeyEvent.KEYCODE_D, KeyEvent.KEYCODE_A) + hand.right + (if (translate) stickX else 0.0)
        val forward = axis(KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_S) + hand.forward + (if (translate) stickY else 0.0)
        val lift = axis(KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_Q) + hand.lift +
            (if (blocked) 0.0 else trigger(rightPad?.triggerValue ?: 0f) - trigger(leftPad?.triggerValue ?: 0f))
        val pitch = axis(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN) + hand.pitch +
            (if (blocked) 0.0 else deadZone(rightPad?.thumbstickValue?.y ?: 0f))
        val yaw = axis(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_LEFT) + hand.yaw +
            (if (blocked) 0.0 else deadZone(rightPad?.thumbstickValue?.x ?: 0f))
        val rollMode = (roll xor (!blocked && gripRoll)) || (grip && !gripUsedAsModifier && gripDuration >= .35)
        val brake = down(KeyEvent.KEYCODE_SPACE) || rightPad?.aButtonPressed == true || hand.brake || holdMatch
        val manual = if (right == 0.0 && lift == 0.0 && forward == 0.0 && pitch == 0.0 && yaw == 0.0 &&
            hand.roll == 0.0 && !rollMode && !brake && aimOffset == null) commands else commands.copy(
            right = right.coerceIn(-1.0, 1.0), lift = lift.coerceIn(-1.0, 1.0),
            forward = forward.coerceIn(-1.0, 1.0), pitch = pitch.coerceIn(-1.0, 1.0),
            yaw = yaw.coerceIn(-1.0, 1.0), roll = hand.roll.coerceIn(-1.0, 1.0),
            rollMode = rollMode, brake = brake, teleportAim = aimOffset,
            teleportOrigin = if (aimSource == AIM_HAND) frame?.right?.aimOrigin ?: frame?.right?.palmPosition else null,
        )
        unsampled.clear()
        if (manual.steering || manual.brake || commands.returnToPad || commands.toggleAutopilot ||
            commands.visit != null) pulseSeconds = 0.0
        if (pulseSeconds <= 0.0) return manual
        pulseSeconds -= dt
        val heldPulse = if (pulse.rollMode == manual.rollMode) pulse else pulse.copy(rollMode = manual.rollMode)
        return heldPulse.withEdges(commands)
    }

    companion object {
        private const val CONTROLLER_TIMEOUT_NS = 200_000_000L
        private const val TRIGGER_DEAD_ZONE = .08f
        private const val STICK_DEAD_ZONE = .2f
        private const val LOCK = 1
        private const val AUTO = 2
        private const val INTERACT = 4
        private const val LIGHTS = 8
        private const val PANEL = 16
        private const val AIM_KEY = 1
        private const val AIM_STICK = 2
        private const val AIM_HAND = 4
        private val IDENTITY = Attitude()
        private val KEY_OFFSET = Vec.FORWARD * 5.0
        private val mappedKeys = setOf(
            KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_D,
            KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_Q, KeyEvent.KEYCODE_R, KeyEvent.KEYCODE_F,
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_M,
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_X, KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_L,
            KeyEvent.KEYCODE_G, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_P,
            KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_T, KeyEvent.KEYCODE_B, KeyEvent.KEYCODE_V,
            KeyEvent.KEYCODE_H, KeyEvent.KEYCODE_N, KeyEvent.KEYCODE_Y,
            KeyEvent.KEYCODE_O,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        )
    }
}
