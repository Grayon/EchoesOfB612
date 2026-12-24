package com.b612.echoes.scene

import com.b612.echoes.model.GamePhase

/** Separate onboarding tracks: surface movement on foot, cockpit flight only after boarding. */
enum class GestureGuideTrack(val header: String) {
    SURFACE("陆地移动与登船教学"),
    FLIGHT("飞船驾驶操作教学");

    companion object {
        fun forPhase(phase: GamePhase): GestureGuideTrack = when (phase) {
            GamePhase.LANDED_IDLE, GamePhase.COCKPIT_FLIGHT -> FLIGHT
            GamePhase.ON_FOOT_SURFACE, GamePhase.BOARDING_BEAM, GamePhase.DISEMBARKING -> SURFACE
        }
    }
}

/** Interactive 3D translucent wireframe hand demonstrations synced with the Gesture Guide Card. */
enum class GestureDemoMode(val shortLabel: String) {
    LEFT_THROTTLE("左手横握拳 · 前推加速 / 后拉减速"),
    RIGHT_THUMBS_UP("右手竖大拇指 · 倾斜摇杆调方向"),
    RIGHT_FLOATING_ORB("右手抓悬浮六向球 · 全向 6 轴加速"),
    LEFT_PALM_MENU("左手翻掌面向自己 · 呼出微菜单"),
    SURFACE_TELEPORT("右手竖拇指瞄准 · 张手松开闪现");

    fun next(): GestureDemoMode = entries[(ordinal + 1) % entries.size]

    fun nextIn(track: GestureGuideTrack): GestureDemoMode {
        val pool = modesFor(track)
        val index = pool.indexOf(this)
        return pool[(index + 1) % pool.size]
    }

    companion object {
        private val surfaceModes = listOf(SURFACE_TELEPORT, RIGHT_THUMBS_UP, LEFT_PALM_MENU)
        private val flightModes = listOf(LEFT_THROTTLE, RIGHT_THUMBS_UP, RIGHT_FLOATING_ORB, LEFT_PALM_MENU)

        fun modesFor(track: GestureGuideTrack): List<GestureDemoMode> = when (track) {
            GestureGuideTrack.SURFACE -> surfaceModes
            GestureGuideTrack.FLIGHT -> flightModes
        }

        fun defaultFor(track: GestureGuideTrack, page: Int): GestureDemoMode = when (track) {
            GestureGuideTrack.SURFACE -> SURFACE_TELEPORT
            GestureGuideTrack.FLIGHT -> when (page) {
                0 -> LEFT_THROTTLE
                1 -> RIGHT_THUMBS_UP
                else -> RIGHT_FLOATING_ORB
            }
        }
    }
}
