package com.b612.echoes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.Signals
import com.b612.echoes.model.StoryPhase
import com.b612.echoes.physics.FlightSimulation
import com.b612.echoes.physics.SeatedOriginCalibrator
import com.b612.echoes.scene.HudTelemetry
import com.pico.spatial.ui.design.Text
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val PAGE_TITLES = listOf("声波雷达", "信号画册", "探索设置")
private val TAB_TITLES = listOf("雷达", "画册", "设置")

private const val SURFACE_CONTROLS = "左手握拳前后走、右手握拳左右转，或展开底部「▾ 快捷栏」操作"
private const val TAKEOFF_CONTROLS = "双手放低休息不误触，抬至胸前握拳。左手万向 6 轴拉伸加速，上提起飞、下压缓降"
private const val STEERING_CONTROLS = "右手握拳万向拉伸，左右转向、上下俯仰，零滚转防晕"
private const val NAVIGATION_CONTROLS = "直点天上星球或点「选星球」锁定目标，再点「自动巡航」平滑飞往目标。"
private const val BRAKE_CONTROLS = "随时点「刹停稳姿」立刻停转，稳住速度。"

internal const val HAND_GESTURE_QUICK_REFERENCE =
    "$TAKEOFF_CONTROLS，前推后拉、左右平移。\n$STEERING_CONTROLS。\n" +
        "$NAVIGATION_CONTROLS\n$BRAKE_CONTROLS\n$SURFACE_CONTROLS。\n翻左手掌打开随身菜单，或展开底部「▾ 快捷栏」。"

internal fun settingsMovementHint(smoothMovement: Boolean, handsPrimary: Boolean): String = when {
    handsPrimary && smoothMovement -> "平滑行走。$SURFACE_CONTROLS。"
    handsPrimary -> "选点闪现。$SURFACE_CONTROLS。"
    smoothMovement -> "用 WASD 行走，方向键转向。J 跳跃，V 切换移动方式。"
    else -> "按住 T 选择落点，松开闪现。J 跳跃，V 切换移动方式。"
}

@Composable
internal fun RadarSettingsRightSubwindow(deck: FlightDeck) {
    val count = deck.observeHud { it.journal.count }
    Instruments(deck) {
        Heading(PAGE_TITLES[deck.radarPage], "02   SIGNAL    $count/6")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TAB_TITLES.forEachIndexed { page, title ->
                val active = page == deck.radarPage
                Box(Modifier.weight(1f).height(50.dp)
                    .background(if (active) Cyan.copy(alpha = .18f) else Mist.copy(alpha = .06f), RoundedCornerShape(16.dp))
                    .clickable { deck.selectPage(page) }, contentAlignment = Alignment.Center) {
                    Text(title, color = if (active) Cyan else Mist, fontSize = 17.sp)
                }
            }
        }
        if (deck.radarPage == 1) {
            SignalAlbum(deck)
            return@Instruments
        }
        if (deck.radarPage == 2) {
            val settings = deck.observeHud { it.settings }
            val demo = deck.observeHud { it.demo }
            val seatHeightStep = deck.observeHud { it.seatHeightStep }
            val guideVisible = deck.observeHud { it.guideVisible }
            val handsPrimary = deck.observeHud { it.handsPrimary }
            Command("校准坐姿视角", color = Gold) { deck.onDelayedRecenter() }
            Command(SeatedOriginCalibrator.seatHeightLabel(seatHeightStep)) { deck.onCycleSeatHeight() }
            Command(if (guideVisible) "收起手势教程" else "显示手势教程") { deck.onToggleGuide() }
            Text("裸手手势速查", color = Gold, fontSize = 18.sp)
            Text(HAND_GESTURE_QUICK_REFERENCE, color = Mist, fontSize = 17.sp, lineHeight = 25.sp)
            Command(if (settings.smoothMovement) "移动 · 平滑" else "移动 · 选点闪现",
                action = deck.input::toggleMovement)
            Command(if (settings.snapTurn) "转向 · 30° 分段" else "转向 · 连续",
                action = deck.input::toggleTurning)
            Text(settingsMovementHint(settings.smoothMovement, handsPrimary),
                color = Mist, fontSize = 17.sp, lineHeight = 25.sp)
            Text("存档管理", color = Gold, fontSize = 18.sp)
            var confirmReset by remember(deck.panelEpoch) { mutableStateOf(false) }
            if (!confirmReset) {
                Command("重置存档 · 重新开始旅程", color = Coral) { confirmReset = true }
            } else {
                Text("将清空全部已收集信号并回到撒哈拉栈桥起点（保留坐姿高度与移动偏好）。",
                    color = Coral, fontSize = 16.sp, lineHeight = 23.sp)
                Command("确认清空进度并重开", color = Coral) {
                    confirmReset = false
                    deck.audition(null)
                    deck.onResetProgress()
                    deck.input.onPanel()
                }
                Command("取消") { confirmReset = false }
            }
            if (demo) Command("结束演示", color = Gold) {
                deck.input.visit(FlightSimulation.RETURN_FROM_TOUR)
                deck.input.onPanel()
            }
            Text("演示传送 · 演示进度不写入存档", color = Gold, fontSize = 16.sp)
            Signals.all.forEachIndexed { i, signal ->
                Command("${i + 1}   ${signal.body.displayName}") {
                    deck.input.visit(signal.id)
                    deck.input.onPanel()
                }
            }
            return@Instruments
        }
        RadarReadings(deck)
    }
}

@Composable
private fun RadarReadings(deck: FlightDeck) {
    val t = deck.telemetry
    val locked = t.lockedName != null
    if (t.journal.complete && !t.journal.playing) {
        Text("六段星辰旋律已集齐。驶向星系中央，或按下「星海合鸣」唤醒整片夜空。",
            color = Gold, fontSize = 18.sp, lineHeight = 26.sp)
    } else if (t.journal.phase == StoryPhase.FREE_ROAM) {
        Text("自由漫游 · 星海合奏中", color = Gold, fontSize = 18.sp)
    }
    val strength = t.alignment.coerceIn(0.0, 1.0)
    RadarWave(strength, t.lockedDistanceMeters)
    Reading("朝向吻合度", "${(strength * 100).toInt()} %", Gold)
    Reading("目标距离", if (locked) "${t.lockedDistanceMeters} m" else "—")
    Reading("径向速度", if (locked) "${t.lockedRadialSpeed} m/s" else "—",
        if (t.lockedRadialSpeed < -0.5) Coral else Cyan)
    val drift = remember(locked, t.drift) { if (locked) "${t.drift.length.oneDecimal()} m/s" else "—" }
    Reading("横向漂移", drift)
    val landmark = Signals.byId[t.signalId]
    if (landmark != null && t.phase == GamePhase.ON_FOOT_SURFACE) {
        Reading(landmark.landmark, "${t.signalHeading}  ${t.signalMeters} m", Gold)
    }
    Text(t.pilotHint(), color = Mist, fontSize = 17.sp, lineHeight = 26.sp)
}

private class WaveSample(index: Int, width: Float) {
    private val u = index / 54f
    val x = u * width
    val envelope = sin(PI * u)
    val sine = sin((42 * u).toDouble())
    val cosine = cos((42 * u).toDouble())
}

@Composable
private fun RadarWave(strength: Double, distance: Int) {
    val level = rememberUpdatedState(strength)
    val meters = rememberUpdatedState(distance)
    Spacer(Modifier.fillMaxWidth().height(72.dp).drawWithCache {
        val samples = Array(55) { WaveSample(it, size.width) }
        val base = 1.5.dp.toPx()
        val stroke = 2.dp.toPx()
        onDrawBehind {
            val amplitude = level.value
            val phase = meters.value * .05
            val sinPhase = sin(phase)
            val cosPhase = cos(phase)
            val color = if (amplitude > 0.80) Gold else Mist
            for (sample in samples) {
                // sin(42u + phase) with a single phase pair per redraw.
                val wave = sample.sine * cosPhase + sample.cosine * sinPhase
                val magnitude = sample.envelope * (0.65 + 0.30 * wave)
                val h = (base + magnitude * amplitude * size.height * 0.46).toFloat()
                drawLine(color, Offset(sample.x, center.y - h), Offset(sample.x, center.y + h), stroke)
            }
        }
    })
}

/** Prefer the next available action, even during automatic approach. */
internal fun HudTelemetry.pilotHint(): String {
    val receive = when {
        !canReceive -> ""
        handsPrimary -> "点面板上的「共鸣采集」收录附近的旋律。"
        else -> "按 H 采集附近的旋律。"
    }
    return when (phase) {
        GamePhase.ON_FOOT_SURFACE -> if (handsPrimary)
            "靠近地标即可收录信号。$SURFACE_CONTROLS。"
            else "靠近地标即可收录信号。点船底光束或按 F 登船。"
        GamePhase.BOARDING_BEAM -> "牵引光束正在将你送入驾驶位。"
        GamePhase.DISEMBARKING -> "正在开舱，落地后可选择落点。"
        GamePhase.LANDED_IDLE -> receive + if (handsPrimary)
            "$TAKEOFF_CONTROLS。也可点「垂直起飞」或「开舱下船」。"
            else "左手握拳向上提或按 E 起飞，按 F 下船。"
        GamePhase.COCKPIT_FLIGHT -> receive + if (handsPrimary) handFlightHint() else when {
            mode == FlightSubMode.LANDING_ASSIST -> "按住 Q 缓降，松开悬停。按 L 退出降落模式。"
            mode.automatic && mode != FlightSubMode.AUTOPILOT_COMPLETE ->
                "按 P 中止自动驾驶。手动施加推力或转向即可接管。"
            landingAvailable -> "按 L 开启降落模式，待船身扶正后按住 Q 缓降。"
            lockedName != null && !canAutopilot -> "仅可手动靠泊。按住空格匹配目标速度。"
            canReceive -> "慢慢靠近地表，等待降落模式可用。"
            lockedName == null -> "让星球进入机头前方，按 Tab 锁定。"
            mode == FlightSubMode.AUTOPILOT_COMPLETE -> "自动驾驶完成，手动靠近地表后开启降落模式。"
            else -> "按 P 开始自动驾驶。"
        }
    }
}

private fun HudTelemetry.handFlightHint(): String = when {
    mode == FlightSubMode.LANDING_ASSIST ->
        "左手握拳下压缓降，松手悬停。点「退出降落」恢复手动。"
    landingAvailable -> "点「降落模式」，待船身扶正后左手握拳下压缓降。"
    mode == FlightSubMode.AUTOPILOT_COMPLETE -> "巡航完成，手动靠近地表后点「降落模式」。"
    mode.automatic -> "点「停巡航」或握拳移动任一只手接管。$BRAKE_CONTROLS"
    lockedName != null && !canAutopilot -> "仅可手动靠泊。$BRAKE_CONTROLS"
    canReceive -> "慢慢靠近地表，等待「降落模式」可用。"
    lockedName != null -> "已锁定 $lockedName，点「自动巡航」平滑飞往目标。$BRAKE_CONTROLS"
    candidateName != null -> "点「锁定 $candidateName」或直点天上星球，再点「自动巡航」。$BRAKE_CONTROLS"
    else -> NAVIGATION_CONTROLS + BRAKE_CONTROLS
}
