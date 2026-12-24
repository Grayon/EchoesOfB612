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
    val guideDismissed: Boolean = false,
) {
    fun restore(initial: GameState) = initial.copy(
        journal = Journal(discovered, if (freeRoam) StoryPhase.FREE_ROAM else StoryPhase.EXPLORING),
        settings = settings,
    )

    companion object {
        fun read(values: Map<String, *>): SavedProgress {
            // Read one preferences snapshot. Wrong types invalidate only the affected key.
            val ids = values["discoveries"] as? Set<*>
            val found = Signals.byId.keys.filterTo(mutableSetOf()) { ids?.contains(it) == true }
            return SavedProgress(
                found,
                values["free_roam"] == true && Signals.primary.all { it.id in found },
                ExplorationSettings(
                    smoothMovement = values["smooth"] as? Boolean ?: false,
                    snapTurn = values["snap"] as? Boolean ?: true,
                    mixedReality = values["mr"] as? Boolean ?: false,
                ),
                seatHeightStep = SeatedOriginCalibrator.clampHeightStep(values["seat_height_step"] as? Int ?: 0),
                guideDismissed = values["guide_dismissed"] as? Boolean ?: false,
            )
        }

        fun from(state: GameState, seatHeightStep: Int = 0, guideDismissed: Boolean = false) = SavedProgress(
            state.journal.discovered.toSet(), state.journal.phase == StoryPhase.FREE_ROAM, state.settings,
            SeatedOriginCalibrator.clampHeightStep(seatHeightStep), guideDismissed,
        )
    }
}

/** Construct and load on IO, then hand the store and immutable snapshot to the scene thread. */
internal class ProgressStore(context: Context) {
    private val prefs = context.getSharedPreferences("B612", Context.MODE_PRIVATE)
    private var lastSaved: SavedProgress? = null

    fun load() = SavedProgress.read(prefs.all).also { lastSaved = it }

    fun save(state: GameState, seatHeightStep: Int = 0, guideDismissed: Boolean = false) {
        if (state.demo) return
        val next = SavedProgress.from(state, seatHeightStep, guideDismissed)
        if (next == lastSaved) return
        prefs.edit().putStringSet("discoveries", next.discovered)
            .putBoolean("free_roam", next.freeRoam)
            .putBoolean("smooth", next.settings.smoothMovement)
            .putBoolean("snap", next.settings.snapTurn)
            .putBoolean("mr", next.settings.mixedReality)
            .putInt("seat_height_step", next.seatHeightStep)
            .putBoolean("guide_dismissed", next.guideDismissed)
            .apply()
        lastSaved = next
    }
}
