package com.b612.echoes.model

import com.b612.echoes.input.FlightInputState
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.SurfaceGeometry
import com.b612.echoes.physics.Vec

enum class StoryPhase { EXPLORING, FINALE_SYMPHONY, FREE_ROAM }

/** Anchors are in the same glTF coordinates as the exported props, before orbit and spin. */
data class Signal(
    val body: Body, val title: String, val landmark: String, val note: String,
    val anchor: Vec, val color: Int,
) {
    val id get() = body.id
    val hidden get() = !body.lockable
    fun worldPoint(orbit: OrbitState, time: Double) =
        orbit.center + SurfaceGeometry.rotation(body, time).rotate(anchor * body.radius)
}

data class Journal(
    val discovered: Set<String> = emptySet(),
    val phase: StoryPhase = StoryPhase.EXPLORING,
    val concertStart: Double = -1.0,
    val latest: String? = null,
    val acquiredAt: Double = -10.0,
) {
    val count = Signals.primary.count { it.id in discovered }
    val complete get() = count == Signals.primary.size
    val playing get() = phase != StoryPhase.EXPLORING
    fun recent(time: Double): Signal? = if (time - acquiredAt < 4.0) Signals.byId[latest] else null
}

object Signals {
    const val DURATION = 25.0
    const val CLOSING_LINE = "夜晚，当你仰望星空，\n既然我住在其中一颗上，\n对你来说，就好像所有的星星都在笑。"

    val primary = listOf(
        Signal(Solar.home, "启航星火", "泊位罗盘", "发动机重新轰鸣的那一刻，沙漠的风又吹向了群星。",
            Vec(2.10 / 55.0, .025 + 1, -.35 / 55.0), 0xffc481),
        Signal(Solar.rose, "玫瑰星露", "玻璃罩玫瑰", "有些花朵之所以独一无二，只因为有人曾为她耗费过时间。",
            Vec(0.0, 1.13, 0.0), 0xff8979),
        Signal(Solar.twilight, "黄昏灯芯", "山巅路灯", "忠于一盏灯的人，其实一直在替整片宇宙守夜。",
            Vec(-.02, 1.232, .06), 0xffbe56),
        Signal(Solar.ring, "星尘韵律", "黄铜星秤", "星星不属于任何账本，它们只属于仰望夜空的人。",
            Vec(-.058, 1.01, -.029), 0xffdea3),
        Signal(Solar.well, "狐狸星铃", "水镜留声机", "沙漠之所以美丽，是因为它在某个角落里藏着一口井。",
            Vec(-.193197, .859142, .124095), 0xa1e0cc),
        Signal(Solar.ridge, "远航坐标", "青铜浑天仪", "所有永恒的地图，最终都指向那片会笑的星空。",
            Vec(-.159667, .971226, .051251), 0x99d6ff),
    )
    val station = Signal(Solar.station, "第 44 次日落", "露台留声机", "把椅子挪近一点，今天的日落还能再听一次。",
        Vec(.230, .153, -.075), 0xff9b52)
    val shadow = Signal(Solar.shadow, "星海里的围巾", "金色围巾", "黑暗里有一小截金色，在替远行的人指路。",
        Vec(.062, .742, .026), 0x93c9ff)
    val all = primary + station + shadow
    val byId = all.associateBy { it.id }

    data class Reading(
        val signal: Signal, val toLandmark: Vec, val canReceive: Boolean, val onFoot: Boolean,
    ) {
        val distance get() = toLandmark.length
    }

    /** No remote scanning for the two secrets. Each requires leaving the ship and
     * reaching the relevant prop. In orbit a slow pilot may instead send a beam. */
    fun reading(state: GameState): Reading? {
        val walking = state.phase == GamePhase.ON_FOOT_SURFACE
        val flying = state.phase == GamePhase.COCKPIT_FLIGHT
        if (!walking && !flying && state.phase != GamePhase.LANDED_IDLE) return null
        val orbit = if (flying) state.bodies.firstOrNull { orbit ->
            orbit.body.lockable && state.ship.position.distanceTo(orbit.center) <= orbit.body.radius + 35.0
        } else state.bodies.firstOrNull { it.body.id == state.landedBodyId }
        orbit ?: return null
        val signal = byId[orbit.body.id] ?: return null
        val delta = signal.worldPoint(orbit, state.time) - state.eyeWorldPosition
        if (signal.hidden && !walking) return null
        val available = when {
            walking -> delta.length <= if (signal == station) 3.3 else 3.6
            flying -> {
                val relative = state.ship.velocity - orbit.velocity
                val ground = SurfaceGeometry.velocity(orbit, state.ship.position - orbit.center)
                minOf(relative.length, (state.ship.velocity - ground).length) < 5.0
            }
            else -> true
        }
        return Reading(signal, delta, available, walking)
    }

    fun advance(state: GameState, input: FlightInputState): GameState {
        val previous = state.journal
        var journal = previous
        var systems = state.systems
        if (systems.notice != null && systems.noticeUntil <= state.time) systems = systems.copy(notice = null)
        val walking = state.phase == GamePhase.ON_FOOT_SURFACE
        if (input.collect || (walking && state.landedBodyId !in journal.discovered)) {
            val reading = reading(state)
            if (reading != null && reading.canReceive && reading.signal.id !in journal.discovered) {
                val id = reading.signal.id
                journal = journal.copy(discovered = journal.discovered + id, latest = id, acquiredAt = state.time)
            } else if (input.collect) {
                val text = when {
                    reading == null -> "请在主星附近悬停"
                    reading.signal.id in journal.discovered -> "已收入信号画册"
                    walking -> "请靠近信标"
                    else -> "请先匹配速度"
                }
                systems = systems.announce(text, state.time)
            }
        }
        val nearSun = state.phase == GamePhase.COCKPIT_FLIGHT && state.ship.position.length < 215.0
        if (journal.phase == StoryPhase.EXPLORING && journal.complete && (input.finale || nearSun)) {
            journal = journal.copy(phase = StoryPhase.FINALE_SYMPHONY, concertStart = state.time)
        } else if (input.finale && !journal.complete) {
            systems = systems.announce("星辰旋律 ${journal.count}/6", state.time)
        } else if (journal.phase == StoryPhase.FINALE_SYMPHONY && state.time - journal.concertStart >= DURATION) {
            journal = journal.copy(phase = StoryPhase.FREE_ROAM)
        }
        return if (journal === previous && systems === state.systems) state
            else state.copy(journal = journal, systems = systems)
    }
}
