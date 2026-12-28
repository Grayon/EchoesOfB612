package com.b612.echoes.platform

import android.content.Context
import com.b612.echoes.model.ExplorationSettings
import com.b612.echoes.model.GameState
import com.b612.echoes.model.Journal
import com.b612.echoes.model.Signals
import com.b612.echoes.model.StoryPhase
import com.b612.echoes.physics.SeatedOriginCalibrator

/** A concert in progress resumes in exploration. Physical head poses are never stored. */
internal data class SavedProgress(
    val discovered: Set<String>,
    val freeRoam: Boolean,
    val settings: ExplorationSettings,
    val seatHeightStep: Int = 0,
    val surfaceGuideDismissed: Boolean = false,
    val flightGuideDismissed: Boolean = false,
) {
    val guideDismissed: Boolean get() = surfaceGuideDismissed && flightGuideDismissed

    fun resetJourney(): SavedProgress = copy(
        discovered = emptySet(),
        freeRoam = false,
        surfaceGuideDismissed = false,
        flightGuideDismissed = false,
    )

    fun restore(initial: GameState) = initial.copy(
        journal = Journal(discovered, if (freeRoam) StoryPhase.FREE_ROAM else StoryPhase.EXPLORING),
        settings = settings,
    )

    companion object {
        fun read(values: Map<String, *>): SavedProgress {
            // Read one preferences snapshot. Wrong types invalidate only the affected key.
            val ids = values["discoveries"] as? Set<*>
            val found = Signals.byId.keys.filterTo(mutableSetOf()) { ids?.contains(it) == true }
            val legacyDismissed = values["guide_dismissed"] as? Boolean ?: false
            val surfaceDismissed = if ("surface_guide_dismissed" in values) {
                values["surface_guide_dismissed"] as? Boolean ?: false
            } else legacyDismissed
            val flightDismissed = if ("flight_guide_dismissed" in values) {
                values["flight_guide_dismissed"] as? Boolean ?: false
            } else legacyDismissed
            return SavedProgress(
                found,
                values["free_roam"] == true && Signals.primary.all { it.id in found },
                ExplorationSettings(
                    smoothMovement = values["v14_smooth_movement"] as? Boolean ?: true,
                    snapTurn = values["v14_snap_turn"] as? Boolean ?: false,
                    mixedReality = values["mr"] as? Boolean ?: false,
                ),
                seatHeightStep = SeatedOriginCalibrator.clampHeightStep(values["seat_height_step"] as? Int ?: 0),
                surfaceGuideDismissed = surfaceDismissed,
                flightGuideDismissed = flightDismissed,
            )
        }

        fun from(
            state: GameState,
            seatHeightStep: Int = 0,
            surfaceGuideDismissed: Boolean = false,
            flightGuideDismissed: Boolean = false,
        ) = SavedProgress(
            state.journal.discovered.toSet(), state.journal.phase == StoryPhase.FREE_ROAM, state.settings,
            SeatedOriginCalibrator.clampHeightStep(seatHeightStep),
            surfaceGuideDismissed, flightGuideDismissed,
        )
    }
}

internal fun resetJourneyState(current: GameState): GameState =
    com.b612.echoes.physics.ShipFlightPhysics.onPier().copy(terrain = current.terrain, settings = current.settings)

/** Construct and load on IO, then hand the store and immutable snapshot to the scene thread. */
internal class ProgressStore(context: Context) {
    private val prefs = context.getSharedPreferences("B612", Context.MODE_PRIVATE)
    private var lastSaved: SavedProgress? = null

    fun load() = SavedProgress.read(prefs.all).also { lastSaved = it }

    fun save(
        state: GameState,
        seatHeightStep: Int = 0,
        surfaceGuideDismissed: Boolean = false,
        flightGuideDismissed: Boolean = false,
    ) {
        if (state.demo) return
        val next = SavedProgress.from(state, seatHeightStep, surfaceGuideDismissed, flightGuideDismissed)
        if (next == lastSaved) return
        persist(next)
    }

    fun reset(settings: ExplorationSettings, seatHeightStep: Int) {
        val next = SavedProgress(
            discovered = emptySet(),
            freeRoam = false,
            settings = settings,
            seatHeightStep = SeatedOriginCalibrator.clampHeightStep(seatHeightStep),
            surfaceGuideDismissed = false,
            flightGuideDismissed = false,
        )
        persist(next)
    }

    private fun persist(next: SavedProgress) {
        prefs.edit().putStringSet("discoveries", next.discovered)
            .putBoolean("free_roam", next.freeRoam)
            .putBoolean("v14_smooth_movement", next.settings.smoothMovement)
            .putBoolean("v14_snap_turn", next.settings.snapTurn)
            .putBoolean("mr", next.settings.mixedReality)
            .putInt("seat_height_step", next.seatHeightStep)
            .putBoolean("surface_guide_dismissed", next.surfaceGuideDismissed)
            .putBoolean("flight_guide_dismissed", next.flightGuideDismissed)
            .putBoolean("guide_dismissed", next.guideDismissed)
            .apply()
        lastSaved = next
    }
}
