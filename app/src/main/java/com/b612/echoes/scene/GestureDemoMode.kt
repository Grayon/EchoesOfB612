package com.b612.echoes.scene

/** Interactive 3D translucent wireframe hand demonstrations synced with the Gesture Guide Card. */
enum class GestureDemoMode(val shortLabel: String) {
    LEFT_THROTTLE("左手横握拳 · 前推加速 / 后拉减速"),
    RIGHT_THUMBS_UP("右手竖大拇指 · 倾斜摇杆调方向"),
    RIGHT_FLOATING_ORB("右手抓悬浮六向球 · 全向 6 轴加速"),
    LEFT_PALM_MENU("左手翻掌面向自己 · 呼出微菜单"),
    SURFACE_TELEPORT("右手竖拇指瞄准 · 张手松开闪现");

    fun next(): GestureDemoMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun defaultForStage(stage: Int): GestureDemoMode = when (stage) {
            0 -> SURFACE_TELEPORT
            1 -> LEFT_THROTTLE
            2 -> RIGHT_THUMBS_UP
            else -> RIGHT_FLOATING_ORB
        }
    }
}
