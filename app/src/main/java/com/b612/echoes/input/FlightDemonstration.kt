package com.b612.echoes.input

import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.GameState
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.PlayerSurfaceLocomotion
import com.b612.echoes.physics.Vec

/**
 * Opt-in demo_mode=journey. Replay ordinary controls against the live simulation.
 * No pose writes, forced HMD motion, time changes or teleports between worlds.
 * Any pilot control ends the replay, leaving the ship where it actually was.
 */
class FlightDemonstration(private var waitForPilot: Boolean = false) {
    private enum class Cue { PIER, SEAT, LAUNCH, LOCK, CRUISE, LEVEL, DESCEND, EXIT, EXPLORE, RETURN, DONE }
    private var cue = Cue.PIER
    private var since = 0.0
    val finished get() = cue == Cue.DONE

    fun next(state: GameState, user: FlightInputState): FlightInputState {
        val idle = FlightInputState.IDLE
        if (waitForPilot) {
            if (user == idle) return idle
            waitForPilot = false
            since = state.time
            if (user.interact) return idle
        }
        if (user != idle || state.time - since > 40.0) cue = Cue.DONE
        if (finished) return user
        val age = state.time - since
        val seated = state.phase == GamePhase.LANDED_IDLE
        val walking = state.phase == GamePhase.ON_FOOT_SURFACE
        fun advance(next: Cue, command: FlightInputState = idle): FlightInputState {
            since = state.time
            cue = next
            return command
        }
        return when (cue) {
            Cue.PIER -> when {
                age < 1.5 -> idle
                walking -> WALK
                else -> advance(Cue.SEAT)
            }
            Cue.SEAT -> if (seated && age > 3.0) advance(Cue.LAUNCH) else idle
            Cue.LAUNCH -> if (age < 2.2) ASCEND else {
                val rose = state.bodies.first { it.body == Solar.rose }
                val sightline = state.ship.orientation.inverse().rotate((rose.center - state.ship.position).unit())
                advance(Cue.LOCK, FlightInputState(toggleLock = true, aim = sightline))
            }
            Cue.LOCK -> if (age > .7 && state.systems.lockedBodyId == Solar.rose.id)
                advance(Cue.CRUISE, FlightInputState(toggleAutopilot = true)) else idle
            Cue.CRUISE -> if (state.systems.mode == FlightSubMode.AUTOPILOT_COMPLETE &&
                state.time - state.systems.modeSince >= 1.8)
                advance(Cue.LEVEL, FlightInputState(toggleLanding = true, collect = true)) else idle
            Cue.LEVEL -> if (state.systems.mode == FlightSubMode.LANDING_ASSIST && age > 3.0)
                advance(Cue.DESCEND) else idle
            Cue.DESCEND -> if (seated) advance(Cue.EXIT) else DESCEND
            Cue.EXIT -> if (age > 1.6) advance(Cue.EXPLORE, FlightInputState(disembark = true)) else idle
            Cue.EXPLORE -> if (walking && age > 2.8) {
                val target = PlayerSurfaceLocomotion.aimPoint(state, EXPLORE_OFFSET)
                advance(Cue.RETURN, FlightInputState(teleportTarget = target.eye))
            } else if (walking && age > 2.0) AIM else idle
            Cue.RETURN -> if (age > 2.5) advance(Cue.DONE, FlightInputState(board = true)) else idle
            Cue.DONE -> user
        }
    }

    private companion object {
        val WALK = FlightInputState(forward = 1.0)
        val ASCEND = FlightInputState(lift = 1.0)
        val DESCEND = FlightInputState(lift = -1.0)
        val EXPLORE_OFFSET = Vec.FORWARD * 2.7
        val AIM = FlightInputState(teleportAim = EXPLORE_OFFSET)
    }
}
