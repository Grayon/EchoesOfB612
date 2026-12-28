package com.b612.echoes.input

import com.b612.echoes.physics.Vec
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Normalized commands across hand gestures, controllers, keyboard, and accessibility actions.
 * Positive axes mean right (+X), up (+Y), forward (-Z thrust), nose up (+pitch), turn right (+yaw),
 * and roll clockwise (+roll, i.e., right wing down).
 */
data class FlightInputState(
    val right: Double = 0.0,
    val lift: Double = 0.0,
    val forward: Double = 0.0,
    val pitch: Double = 0.0,
    val yaw: Double = 0.0,
    val roll: Double = 0.0,
    val rollMode: Boolean = false,
    val brake: Boolean = false,
    val interact: Boolean = false,
    val board: Boolean = false,
    val disembark: Boolean = false,
    val toggleHeadlights: Boolean = false,
    val toggleLock: Boolean = false,
    val lockBodyId: String? = null,
    val toggleAutopilot: Boolean = false,
    val requireTargetGaze: Boolean = false,
    val toggleLanding: Boolean = false,
    val toggleMovement: Boolean = false,
    val toggleTurning: Boolean = false,
    val toggleMR: Boolean = false,
    val collect: Boolean = false,
    val finale: Boolean = false,
    val finaleVoyage: Boolean = false,
    val visit: String? = null,
    val jump: Boolean = false,
    val aim: Vec = Vec.FORWARD,
    val returnToPad: Boolean = false,
    val teleportTarget: Vec? = null,
    val teleportAim: Vec? = null,
    val teleportOrigin: Vec? = null,
    val snapTurnStep: Int = 0,
    val stepForward: Boolean = false,
    val cruiseBodyId: String? = null,
    val autoDockNearby: Boolean = false,
) {
    // Horizontal thrust is limited independently of lift. Physics and the instruments
    // read the same immutable vector several times per frame.
    val thrust: Vec = if (right == 0.0 && forward == 0.0 && lift == 0.0) Vec.ZERO else {
        val horizontal2 = right * right + forward * forward
        val scale = if (horizontal2 > 1.0) 1.0 / sqrt(horizontal2) else 1.0
        Vec(right * scale, lift.coerceIn(-1.0, 1.0), if (forward == 0.0) 0.0 else -forward * scale)
    }

    val steering = (thrust dot thrust) > 1e-5 * 1e-5 || abs(pitch) + abs(yaw) + abs(roll) > 1e-5

    /** Edges must survive render frames shorter than the fixed physics step. */
    fun withEdges(previous: FlightInputState): FlightInputState = if (previous === IDLE) this else copy(
        interact = interact || previous.interact,
        board = board || previous.board,
        disembark = disembark || previous.disembark,
        toggleHeadlights = toggleHeadlights || previous.toggleHeadlights,
        toggleLock = toggleLock || previous.toggleLock,
        lockBodyId = lockBodyId ?: previous.lockBodyId,
        toggleAutopilot = toggleAutopilot || previous.toggleAutopilot,
        requireTargetGaze = requireTargetGaze || previous.requireTargetGaze,
        toggleLanding = toggleLanding || previous.toggleLanding,
        toggleMovement = toggleMovement || previous.toggleMovement,
        toggleTurning = toggleTurning || previous.toggleTurning,
        toggleMR = toggleMR || previous.toggleMR,
        collect = collect || previous.collect,
        finale = finale || previous.finale,
        finaleVoyage = finaleVoyage || previous.finaleVoyage,
        visit = visit ?: previous.visit,
        jump = jump || previous.jump,
        snapTurnStep = if (snapTurnStep != 0) snapTurnStep else previous.snapTurnStep,
        stepForward = stepForward || previous.stepForward,
        cruiseBodyId = cruiseBodyId ?: previous.cruiseBodyId,
        autoDockNearby = autoDockNearby || previous.autoDockNearby,
        aim = if (previous.toggleLock || previous.toggleAutopilot) previous.aim else aim,
        returnToPad = returnToPad || previous.returnToPad,
        // A release can be queued for less than one physics step when the mode changes.
        teleportTarget = if (toggleMovement || previous.toggleMovement) null else teleportTarget ?: previous.teleportTarget,
    )

    fun heldOnly(): FlightInputState = when {
        thrust === Vec.ZERO && pitch == 0.0 && yaw == 0.0 && roll == 0.0 && !rollMode && !brake -> IDLE
        !interact && !board && !disembark && !toggleHeadlights && !toggleLock && lockBodyId == null &&
            !toggleAutopilot && !requireTargetGaze && !toggleLanding && !toggleMovement && !toggleTurning && !toggleMR &&
            !collect && !finale && !finaleVoyage && visit == null && !jump && aim == Vec.FORWARD && !returnToPad &&
            snapTurnStep == 0 && !stepForward && cruiseBodyId == null && !autoDockNearby &&
            teleportTarget == null && teleportAim == null && teleportOrigin == null -> this
        else -> FlightInputState(right, lift, forward, pitch, yaw, roll, rollMode, brake)
    }

    companion object {
        val IDLE = FlightInputState()
    }
}
