package com.b612.echoes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.Signals
import com.b612.echoes.model.StoryPhase
import com.b612.echoes.physics.FlightSimulation
import com.b612.echoes.scene.HudTelemetry
import com.pico.spatial.ui.design.Text
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val PAGE_TITLES = listOf("声波雷达", "信号画册", "探索设置")
private val TAB_TITLES = listOf("雷达", "画册", "设置")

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
            Command(if (settings.smoothMovement) "移动 · 平滑" else "移动 · 选点闪现",
                action = deck.input::toggleMovement)
            Command(if (settings.snapTurn) "转向 · 30° 分段" else "转向 · 连续",
                action = deck.input::toggleTurning)
            Text(if (settings.smoothMovement) "左手捏合拖动行走，上提跳跃。右手捏合横移转向。"
                else "捏住右手或按住 T 选择落点，松开闪现。J 跳跃，V 切换移动方式。",
                color = Mist, fontSize = 17.sp, lineHeight = 25.sp)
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

/** Prefer the next available action. L and P are toggles, including during approach. */
internal fun HudTelemetry.pilotHint(): String {
    val receive = if (canReceive) "按 H 采集附近的旋律。" else ""
    return when (phase) {
        GamePhase.ON_FOOT_SURFACE -> "靠近地标即可收录信号。靠近船底光束后轻捏右手或按 F 登船。"
        GamePhase.BOARDING_BEAM -> "牵引光束正在将你送入驾驶位。"
        GamePhase.DISEMBARKING -> "正在开舱，落地后可选择落点。"
        GamePhase.LANDED_IDLE -> receive + "左手捏合上提或按 E 起飞。轻捏右手或按 F 下船。"
        GamePhase.COCKPIT_FLIGHT -> receive + when {
            mode == FlightSubMode.LANDING_ASSIST -> "按住 Q 缓降，松开悬停。按 L 退出降落模式。"
            mode.automatic && mode != FlightSubMode.AUTOPILOT_COMPLETE ->
                "按 P 中止自动驾驶。手动施加推力或转向即可接管。"
            landingAvailable -> "按 L 开启降落模式，待船身扶正后按住 Q 缓降。"
            lockedName != null && !canAutopilot -> "仅可手动靠泊。握拳或按住空格匹配目标速度。"
            canReceive -> "慢慢靠近地表，等待降落模式可用。"
            lockedName == null -> "让星球进入机头前方，轻捏右手或按 Tab 锁定。"
            mode == FlightSubMode.AUTOPILOT_COMPLETE -> "自动驾驶完成，手动靠近地表后开启降落模式。"
            else -> "注视目标，右手连捏两次或按 P 开始自动驾驶。"
        }
    }
}
