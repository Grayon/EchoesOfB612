package com.b612.echoes.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.b612.echoes.content.PlanetDestinationChip
import com.b612.echoes.content.PlanetPickerChip
import com.b612.echoes.content.planetPickerChips
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.StoryPhase
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text

private data class AvionicsControls(
    val phase: GamePhase, val mode: FlightSubMode, val lockedName: String?, val candidateName: String?,
    val canToggleLock: Boolean, val canToggleAutopilot: Boolean, val velocityMatched: Boolean,
    val primaryAvailable: Boolean, val canAutopilot: Boolean, val headlightsOn: Boolean, val mixedReality: Boolean,
    val destinations: List<PlanetPickerChip>,
    val journalComplete: Boolean, val journalPhase: StoryPhase,
    val hiddenDockAvailable: Boolean,
)

@Composable
internal fun AvionicsLeftSubwindow(deck: FlightDeck) {
    val input = deck.input
    val t = deck.observeHud {
        AvionicsControls(it.phase, it.mode, it.lockedName, it.candidateName, it.canToggleLock,
            it.canToggleAutopilot, it.velocityMatched, it.primaryAvailable, it.canAutopilot,
            it.headlightsOn, it.settings.mixedReality, planetPickerChips(it), it.journal.complete, it.journal.phase,
            it.hiddenDockAvailable)
    }
    val flight = t.phase == GamePhase.COCKPIT_FLIGHT
    val locked = t.lockedName != null
    Instruments(deck) {
        Heading("飞船主控", "01   FLIGHT")
        if (t.journalComplete) {
            val label = if (t.journalPhase == StoryPhase.FREE_ROAM) "♪ 重温终章 · 星海合鸣" else "✦ 开启终章 · 星海合鸣"
            Command(label, color = Gold) { deck.triggerFinale(); input.onPanel() }
        }
        Reading("导航目标", t.lockedName ?: t.candidateName ?: "未锁定", if (locked) Cyan else Mist)
        val canCruise = t.phase != GamePhase.BOARDING_BEAM && t.phase != GamePhase.DISEMBARKING
        Text("一键星际巡航（自动起飞 · 巡航 · 降落）", color = Gold, fontSize = 17.sp)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Leave space for the discovery mark on the longest label, ✓玫瑰B612.
            val cellWidth = (maxWidth - 12.dp).coerceAtLeast(36.dp) / 3
            val labelSize = (cellWidth.value / 6.2f / LocalDensity.current.fontScale).coerceIn(10f, 17f).sp
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (row in t.destinations.chunked(3)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (chip in row) {
                            PlanetDestinationChip(
                                chip = chip,
                                modifier = Modifier.weight(1f).height(50.dp),
                                fontSize = labelSize,
                                enabled = canCruise,
                            ) {
                                input.triggerCruise(chip.bodyId)
                                input.onPanel()
                            }
                        }
                    }
                }
            }
        }
        if (flight) {
            Command(if (locked) "取消锁定" else "锁定目标", t.canToggleLock,
                if (locked) null else Cyan, input::triggerLock)
            Command(if (t.mode.automatic) "中止自动驾驶" else "自动驾驶", t.canToggleAutopilot,
                if (t.mode.automatic) Coral else Gold, input::triggerAutopilot)
            val press = remember(deck.panelEpoch) { MutableInteractionSource() }
            val held by press.collectIsPressedAsState()
            DisposableEffect(press, held) {
                input.holdMatch = held && input.panelVisible
                onDispose { input.holdMatch = false }
            }
            Button(
                onClick = {}, interactionSource = press, modifier = Modifier.fillMaxWidth(),
            ) { Text(if (t.velocityMatched) "速度已匹配" else "按住匹配速度") }
            val landing = t.mode == FlightSubMode.LANDING_ASSIST
            Command(if (landing) "退出降落模式" else "开启降落模式", t.primaryAvailable,
                if (landing) Gold else null, input::triggerLanding)
            if (t.hiddenDockAvailable) {
                Command("✦ 自动对准停泊", color = Gold) { input.triggerAutoDockNearby(); input.onPanel() }
            } else if (locked && !t.canAutopilot) {
                Text("仅可手动靠泊", color = Coral, fontSize = 17.sp)
            }
        } else if (t.phase == GamePhase.ON_FOOT_SURFACE) {
            Command("牵引登船", enabled = t.primaryAvailable, color = Gold) { input.triggerBoard(); input.onPanel() }
            ShipBeacon(deck)
        } else if (t.phase == GamePhase.LANDED_IDLE) {
            Command("开舱下船", color = Gold) { input.triggerDisembark(); input.onPanel() }
        }
        Command(if (t.headlightsOn) "关闭大灯" else "开启大灯", action = input::triggerToggleHeadlights)
        Command(if (t.mixedReality) "返回深空" else "开启 MR 透视", action = input::toggleMR)
        Command("校准坐姿视角") { deck.onDelayedRecenter() }
        Command("回到母星泊位") { input.triggerReturnToPad(); input.onPanel() }
    }
}

@Composable
private fun ShipBeacon(deck: FlightDeck) {
    val position = deck.observeHud { "${it.shipDirection}  ${it.shipMeters} m" }
    Reading("飞船信标", position)
}
