package com.b612.echoes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.b612.echoes.content.flightKeys
import com.b612.echoes.input.UnifiedFlightInput
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.StoryPhase
import com.b612.echoes.physics.Vec
import com.b612.echoes.scene.HudTelemetry
import com.pico.spatial.ui.design.*
import com.pico.spatial.ui.design.windows.*
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Shared by the Stage and the single tagged, dismissible instrument window. */
internal class FlightDeck {
    val input = UnifiedFlightInput()
    var radarPage by mutableIntStateOf(0)
        private set
    var telemetry by mutableStateOf(HudTelemetry())
        private set
    var panelVisible by mutableStateOf(false)
        private set
    var panelEpoch by mutableIntStateOf(0)
        private set
    var auditionId by mutableStateOf<String?>(null)
        private set
    var refreshPanel: () -> Unit = {}
    var onRecenter: () -> Unit = {}
    var onDelayedRecenter: () -> Unit = {}
    var onAssistTakeoff: () -> Unit = {}
    var onBrakePulse: () -> Unit = {}
    var onCycleSeatHeight: () -> Unit = {}
    var onResetProgress: () -> Unit = {}
    var onToggleGuide: () -> Unit = {}
    var onDismissGuide: () -> Unit = {}
    var onTriggerFinale: (() -> Unit)? = null
    var onDismissFinaleEpilogue: () -> Unit = {}
    var onToggleThrustOrb: () -> Unit = {}
    var onSelectGestureDemo: (com.b612.echoes.scene.GestureDemoMode) -> Unit = {}
    private var panelOwner: Any? = null
    val panelCreated get() = panelOwner != null

    init {
        input.onAlbum = {
            selectPage(1)
            if (!input.panelVisible) input.onPanel()
        }
    }

    fun publish(next: HudTelemetry) {
        if (next.journal.phase == StoryPhase.FINALE_SYMPHONY || next.finaleElapsedTenths >= 0) audition(null)
        telemetry = next
    }

    fun triggerFinale() {
        onTriggerFinale?.invoke() ?: input.triggerFinaleVoyage()
    }

    fun selectPage(page: Int) {
        if (radarPage == page) return
        audition(null)
        radarPage = page
        if (panelVisible) refreshPanel()
    }

    fun audition(id: String?) {
        val allowed = panelVisible && radarPage == 1 &&
            telemetry.journal.phase != StoryPhase.FINALE_SYMPHONY && telemetry.finaleElapsedTenths < 0
        auditionId = id?.takeIf { allowed }
        input.auditionId = auditionId
    }

    fun bindPanel(owner: Any) {
        hidePanel()
        panelOwner = owner
    }

    fun showPanel(owner: Any) {
        if (owner !== panelOwner || panelVisible) return
        input.panelVisible = true
        panelVisible = true
        refreshPanel()
    }

    fun hidePanel(owner: Any? = panelOwner, dispose: Boolean = false) {
        if (owner !== panelOwner) return
        val wasVisible = panelVisible
        if (wasVisible) panelEpoch++
        panelVisible = false
        input.panelVisible = false
        input.holdMatch = false
        audition(null)
        if (dispose) panelOwner = null
        if (wasVisible) refreshPanel()
    }

    companion object { const val PANEL_ID = "SaharaInstruments" }
}

/** A continuous change elsewhere in the telemetry must not invalidate this control. */
@Composable
internal fun <T> FlightDeck.observeHud(select: (HudTelemetry) -> T): T {
    val value by remember(this, select) { derivedStateOf(structuralEqualityPolicy()) { select(telemetry) } }
    return value
}

internal val Gold = Color(0xFFFFCC83)
internal val Cyan = Color(0xFF8BE7E6)
internal val Ink = Color(0xFF091723)
internal val Mist = Color(0xFFC1D2D9)
internal val Paper = Color(0xFFF4F7F9)
internal val Coral = Color(0xFFFF9B78)

internal fun Double.oneDecimal() = String.format(Locale.ROOT, "%.1f", this)

@Composable
internal fun Instruments(deck: FlightDeck, body: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().flightKeys(deck.input).background(Ink.copy(alpha = 0.84f))
            .verticalScroll(rememberScrollState()).padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = body,
    )
}

@Composable
internal fun Heading(label: String, callSign: String) {
    Text(callSign, color = Gold, fontSize = 15.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.6.sp)
    Text(label, color = Paper, fontSize = 29.sp, fontWeight = FontWeight.Bold)
}

@Composable
internal fun Reading(label: String, value: String, color: Color = Paper) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Mist, fontSize = 17.sp)
        Text(value, color = color, fontSize = 19.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
internal fun Command(label: String, enabled: Boolean = true, color: Color? = null, action: () -> Unit) {
    Button(
        onClick = action, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(
            containerColor = color ?: Color(0x33B1C7D4),
            contentColor = if (color != null) Ink else Paper,
        ),
    ) { Text(label) }
}

@Composable
internal fun SystemPanel(deck: FlightDeck) {
    val navigator = LocalSpatialNavigator.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(deck, lifecycle) {
        val owner = Any()
        deck.bindPanel(owner)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> deck.showPanel(owner)
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> deck.hidePanel(owner)
                Lifecycle.Event.ON_DESTROY -> deck.hidePanel(owner, dispose = true)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            deck.hidePanel(owner, dispose = true)
        }
    }
    if (!deck.panelVisible) return
    Subwindow(placement = SubwindowPlacement.Left) { AvionicsLeftSubwindow(deck) }
    Subwindow(placement = SubwindowPlacement.Right) {
        // Opening the album by shortcut should not inherit the settings page's scroll offset.
        key(deck.radarPage) { RadarSettingsRightSubwindow(deck) }
    }
    Instruments(deck) {
        val hud = deck.observeHud { t ->
            ConsoleDisplay(t.rollMode, t.consoleTitle(), t.demo, t.journal.count, t.altitudeMeters,
                t.journal.complete && !t.journal.playing, t.canReceive, t.surfaceName,
                t.brakeMeters.takeIf { t.canAutopilot && t.phase == GamePhase.COCKPIT_FLIGHT },
                modeAutomatic = t.phase == GamePhase.COCKPIT_FLIGHT && t.mode.automatic,
                canReplayFinale = t.journal.phase == StoryPhase.FREE_ROAM)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("沙漠号  /  B–612", color = Gold, fontWeight = FontWeight.Bold, fontSize = 21.sp)
            Text(if (hud.rollMode) "滚转" else "偏航", color = Mist, fontSize = 17.sp)
        }
        Text(hud.title, color = Paper, fontWeight = FontWeight.Bold, fontSize = 28.sp)
        if (hud.modeAutomatic) {
            Command("■ 停止自动巡航", color = Coral) { deck.input.triggerAutopilot() }
        }
        DriftDial(deck, Modifier.fillMaxWidth().height(175.dp))
        Reading(if (hud.demo) "演示 · 信号画册" else "信号画册", "${hud.count} / 6", Gold)
        Reading("距地表", "${hud.altitudeMeters} m")
        RelativeSpeed(deck)
        if (hud.canStartFinale) {
            Command("✦ 星海合鸣", color = Gold) { deck.triggerFinale(); navigator.closeWindowContainer() }
        } else if (hud.canReceive) {
            Command("共鸣采集", color = Gold, action = deck.input::collect)
        } else if (hud.brakeMeters != null) {
            Reading("反推起始高度", "${hud.brakeMeters} m", Gold)
        } else if (hud.surfaceName != null) {
            Reading("所在地", hud.surfaceName)
        }
        if (hud.canReplayFinale) {
            Command("♪ 重温星海合鸣", color = Gold) { deck.triggerFinale(); navigator.closeWindowContainer() }
        }
        var confirmReset by remember(deck.panelEpoch) { mutableStateOf(false) }
        if (!confirmReset) {
            Command("重置存档 · 重新开始") { confirmReset = true }
        } else {
            Text("将清空全部已收集信号并回到撒哈拉栈桥起点（保留坐姿与移动设置）。",
                color = Coral, fontSize = 16.sp, lineHeight = 23.sp)
            Command("确认清空进度并重开", color = Coral) {
                confirmReset = false
                deck.audition(null)
                deck.onResetProgress()
                navigator.closeWindowContainer()
            }
            Command("取消重置") { confirmReset = false }
        }
        Command("收起面板") { navigator.closeWindowContainer() }
    }
}

private data class ConsoleDisplay(
    val rollMode: Boolean, val title: String, val demo: Boolean, val count: Int, val altitudeMeters: Int,
    val canStartFinale: Boolean, val canReceive: Boolean, val surfaceName: String?, val brakeMeters: Int?,
    val modeAutomatic: Boolean, val canReplayFinale: Boolean,
)

internal const val RECENTER_PROMPT = "请平视正前方 · 即将校准"

internal fun HudTelemetry.consoleTitle(): String {
    if (recentering) return RECENTER_PROMPT
    val status = when (phase) {
        GamePhase.ON_FOOT_SURFACE -> "地表探索"
        GamePhase.LANDED_IDLE -> "停泊就绪"
        GamePhase.DISEMBARKING -> "开舱下船"
        GamePhase.BOARDING_BEAM -> "牵引登船"
        GamePhase.COCKPIT_FLIGHT -> when {
            mode.automatic -> mode.readout
            velocityMatched -> "速度已匹配"
            else -> mode.readout
        }
    }
    return when {
        notice != null -> notice
        journal.phase == StoryPhase.FINALE_SYMPHONY -> "星海合鸣 · ${concertSeconds} s"
        recentTitle != null -> "已收录 · ${recentTitle}"
        else -> status
    }
}

@Composable
private fun RelativeSpeed(deck: FlightDeck) {
    val speed = deck.observeHud { if (it.lockedName != null) it.relativeSpeed else null }
    val value = remember(speed) { if (speed == null) "—" else "${speed.oneDecimal()} m/s" }
    Reading("相对速度", value, Cyan)
}

private data class DialReading(val speed: Int, val drift: Vec)

@Composable
private fun DriftDial(deck: FlightDeck, modifier: Modifier) {
    val reading = remember(deck) {
        derivedStateOf(structuralEqualityPolicy()) {
            val hud = deck.telemetry
            DialReading(hud.speedMetersPerSec, hud.drift)
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Spacer(Modifier.fillMaxSize().drawWithCache {
            val r = size.minDimension * 0.455f
            val origin = Offset(size.width * .5f, size.height * .5f)
            val ticks = Array(72) { index ->
                val theta = index * PI / 36.0 - PI / 2
                val normal = Offset(cos(theta).toFloat(), sin(theta).toFloat())
                (origin + normal * r * (if (index % 6 == 0) 0.82f else 0.9f)) to (origin + normal * r)
            }
            val outer = Stroke(1.6.dp.toPx())
            val inner = Stroke(1.dp.toPx())
            val tickWidth = 2.dp.toPx()
            val dim = Mist.copy(alpha = 0.35f)
            onDrawBehind {
                val sample = reading.value
                drawCircle(Cyan.copy(alpha = 0.13f), r, style = outer)
                drawCircle(Cyan.copy(alpha = 0.18f), r * 0.78f, style = inner)
                val lit = sample.speed * 72 / 160
                ticks.forEachIndexed { index, (from, to) ->
                    drawLine(if (index < lit) Gold else dim, from, to, tickWidth)
                }
                val drift = sample.drift.unit()
                if (drift.length > 0) {
                    val point = center + Offset(drift.x.toFloat(), -drift.y.toFloat()) * r
                    drawCircle(Gold.copy(alpha = 0.25f), 12.dp.toPx(), point)
                    drawCircle(Gold, 5.dp.toPx(), point)
                }
            }
        })
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val name = deck.observeHud { it.lockedName }
            val speed = deck.observeHud { it.speedMetersPerSec }
            Text(name ?: "航速", color = Cyan, fontSize = 17.sp)
            Text(speed.toString(), color = Paper, fontSize = 49.sp,
                fontWeight = FontWeight.Medium, fontFamily = FontFamily.Monospace)
            Text("m/s", color = Mist, fontSize = 16.sp)
        }
    }
}
