package com.b612.echoes.content

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.SolarSystemConfig
import com.b612.echoes.scene.GestureDemoMode
import com.b612.echoes.scene.GestureGuideTrack
import com.b612.echoes.scene.HudTelemetry
import com.b612.echoes.ui.Cyan
import com.b612.echoes.ui.FlightDeck
import com.b612.echoes.ui.Gold
import com.b612.echoes.ui.observeHud
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect

internal const val GUIDE_PANEL_ID = "gesture_guide"

internal fun gestureGuideTrack(t: HudTelemetry): GestureGuideTrack = GestureGuideTrack.forPhase(t.phase)

/** Page index within the active track: 0 for SURFACE (single page), 0..2 for FLIGHT. */
internal fun gestureGuidePage(t: HudTelemetry): Int {
    if (gestureGuideTrack(t) == GestureGuideTrack.SURFACE) return 0
    val home = SolarSystemConfig.home
    val nearHome = t.surfaceName == home.displayName || t.signalId == home.id
    return when {
        t.mode == FlightSubMode.LANDING_ASSIST ||
            (t.phase == GamePhase.LANDED_IDLE && t.surfaceName != null && !nearHome) ||
            (t.phase == GamePhase.COCKPIT_FLIGHT && (t.landingAvailable || t.canReceive) &&
                (!nearHome || t.lockedName == home.displayName)) -> 2
        t.phase == GamePhase.COCKPIT_FLIGHT && (t.lockedName != null || t.candidateName != null ||
            t.manualLockAvailable || t.mode.automatic) -> 1
        else -> 0
    }
}

internal data class GestureGuideItem(
    val gesture: String,
    val result: String,
    val demoMode: GestureDemoMode,
)

internal data class GestureGuideStageSpec(
    val pill: String,
    val title: String,
    val gestures: List<GestureGuideItem>,
)

/** Keep the two-line instructions short enough to leave a separate target for the demo. */
internal val surfaceGuideStages = listOf(
    GestureGuideStageSpec("地表探索", "陆地移动与信标指引", listOf(
        GestureGuideItem("左手握拳前后行走，右手握拳左右转向",
            "跟随冲天光柱与萤火路径走向地标，触碰共鸣晶体收录", GestureDemoMode.SURFACE_TELEPORT),
        GestureGuideItem("右手握拳左右拉伸转向，面向飞船方向",
            "展开底部「▾ 快捷栏」可一键前进、转向或回船登船", GestureDemoMode.RIGHT_THUMBS_UP),
        GestureGuideItem("翻起左手掌心面向自己，呼出随身菜单",
            "也可点击底部「▾ 快捷栏」随时展开或收起操作栏", GestureDemoMode.LEFT_PALM_MENU),
    )),
)

/** Tutorial 2: shown automatically only after boarding into the cockpit. */
internal val flightGuideStages = listOf(
    GestureGuideStageSpec("1 飞行", "双拳万向加速与转向", listOf(
        GestureGuideItem("双手放低休息不误触，抬至胸前握拳锁定原点",
            "左手万向 6 轴拉伸加速：上提起飞、前推后拉、左右平移", GestureDemoMode.LEFT_THROTTLE),
        GestureGuideItem("右手握拳万向拉伸，左右转向、上下俯仰",
            "零滚转防晕，张开手掌即刻停转，松手无漂移", GestureDemoMode.RIGHT_THUMBS_UP),
        GestureGuideItem("翻起左手掌心面向自己，呼出随身菜单",
            "无需遮挡视野，也可点底部「▾ 快捷栏」展开操作栏", GestureDemoMode.LEFT_PALM_MENU),
    )),
    GestureGuideStageSpec("2 巡航", "锁定星球与自动巡航", listOf(
        GestureGuideItem("直点天上星球或展开底部「▾ 快捷栏」选星球",
            "锁定后点「自动巡航」平滑飞往目标星球", GestureDemoMode.RIGHT_THUMBS_UP),
        GestureGuideItem("左手握拳向任意 6 轴微调速度与方向",
            "翻左掌或点「刹停稳姿」立刻停转，稳住速度", GestureDemoMode.LEFT_THROTTLE),
        GestureGuideItem("翻起左手掌心随时切换巡航、大灯与面板",
            "底部「▾ 快捷栏」默认折叠，保持全景穹顶无遮挡", GestureDemoMode.LEFT_PALM_MENU),
    )),
    GestureGuideStageSpec("3 降落", "舒适降落与下船探索", listOf(
        GestureGuideItem("近地时翻左掌或展开快捷栏点「环星 / 降落」",
            "船身自动扶正，点「退出环星」恢复手动控制", GestureDemoMode.LEFT_PALM_MENU),
        GestureGuideItem("左手握拳垂直下压缓降，松手即悬停",
            "透过脚下透明观察窗俯视地面，平稳着陆", GestureDemoMode.LEFT_THROTTLE),
        GestureGuideItem("停稳后翻左掌点「下船」探索星球",
            "左手握拳行走、右手握拳转向，循光柱与萤火寻找地标", GestureDemoMode.SURFACE_TELEPORT),
    )),
)

internal fun guideStagesFor(track: GestureGuideTrack): List<GestureGuideStageSpec> = when (track) {
    GestureGuideTrack.SURFACE -> surfaceGuideStages
    GestureGuideTrack.FLIGHT -> flightGuideStages
}

private val WarmInk = Color(0xFF191612)
private val Parchment = Color(0xFFFFF3D9)

@Composable
internal fun GestureGuideCard(deck: FlightDeck, width: Dp, height: Dp, modifier: Modifier) {
    val track = deck.observeHud(::gestureGuideTrack)
    val autoPage = deck.observeHud(::gestureGuidePage)
    val visible = deck.observeHud { it.guideVisible }
    val telemetryDemo = deck.observeHud { it.activeGestureDemo }
    val stages = guideStagesFor(track)
    var page by remember(track, autoPage, visible) { mutableIntStateOf(autoPage.coerceIn(0, stages.lastIndex)) }
    var activeDemo by remember(telemetryDemo) { mutableStateOf(telemetryDemo) }

    fun selectDemo(mode: GestureDemoMode) {
        activeDemo = mode
        deck.onSelectGestureDemo(mode)
    }

    fun selectPage(newPage: Int) {
        val clamped = newPage.coerceIn(0, stages.lastIndex)
        page = clamped
        selectDemo(GestureDemoMode.defaultFor(track, clamped))
    }

    val spec = stages[page.coerceIn(0, stages.lastIndex)]
    val type = width.value / LocalDensity.current.fontScale
    val gap = width * .012f
    val corners = RoundedCornerShape(width * .052f)
    val pill = RoundedCornerShape(50)
    val wash = remember { Brush.verticalGradient(listOf(Color(0xFA30251B), Color(0xFA151516))) }
    Column(
        modifier.size(width, height).clip(corners).background(wash)
            .border(1.dp, Gold.copy(alpha = .65f), corners).padding(gap * 2),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        Row(Modifier.fillMaxWidth().height(height * .085f), Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically) {
            Text(track.header, modifier = Modifier.weight(1f), color = Gold,
                fontSize = (type * .038f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (stages.size > 1) {
                GuideChip("上一页", type, Modifier.weight(.50f), enabled = page > 0) { selectPage(page - 1) }
                GuideChip("下一页", type, Modifier.weight(.50f), enabled = page < stages.lastIndex) {
                    selectPage(page + 1)
                }
            } else {
                Box(
                    Modifier.height(height * .072f).background(Gold.copy(alpha = .16f), pill)
                        .border(1.dp, Gold.copy(alpha = .5f), pill).padding(horizontal = width * .026f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("登船前指引", color = Gold, fontSize = (type * .028f).sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (stages.size > 1) {
            Row(Modifier.fillMaxWidth().height(height * .088f), Arrangement.spacedBy(gap)) {
                stages.forEachIndexed { index, item ->
                    GuideChip(item.pill, type, Modifier.weight(1f).semantics { selected = page == index },
                        highlighted = page == index) { selectPage(index) }
                }
            }
        }
        Box(
            Modifier.fillMaxWidth().height(height * .078f)
                .background(Cyan.copy(alpha = .09f), pill)
                .border(1.dp, Cyan.copy(alpha = .45f), pill),
            contentAlignment = Alignment.Center,
        ) {
            Text("▶ 3D 线框演示：${activeDemo.shortLabel}", color = Cyan,
                fontSize = (type * .033f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        Text(spec.title, color = Parchment, fontSize = (type * .040f).sp,
            lineHeight = (type * .052f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        spec.gestures.forEach { item ->
            GuideGestureRow(item, item.demoMode == activeDemo, width, type, Modifier.weight(1f)) {
                selectDemo(item.demoMode)
            }
        }
        Row(Modifier.fillMaxWidth().height(height * .102f), Arrangement.spacedBy(gap)) {
            GuideChip("系统面板", type, Modifier.weight(1.2f)) { deck.input.onPanel() }
            GuideChip("校准坐姿", type, Modifier.weight(1f)) { deck.onRecenter() }
            GuideChip("我知道了 · 收起", type, Modifier.weight(1.2f), highlighted = true) { deck.onDismissGuide() }
        }
    }
}

@Composable
private fun GuideGestureRow(
    item: GestureGuideItem, active: Boolean, width: Dp, type: Float, modifier: Modifier, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(width * .024f)
    val accent = if (active) Cyan else Gold
    Row(
        modifier.fillMaxWidth().clip(shape)
            .background(accent.copy(alpha = if (active) .12f else .05f))
            .border(if (active) 2.dp else 1.dp, if (active) Cyan else Gold.copy(alpha = .28f), shape)
            .padding(horizontal = width * .018f),
        horizontalArrangement = Arrangement.spacedBy(width * .012f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(width * .004f)) {
            Text(item.gesture, color = accent, fontSize = (type * .034f).sp,
                lineHeight = (type * .045f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(item.result, color = Parchment, fontSize = (type * .030f).sp,
                lineHeight = (type * .040f).sp, maxLines = 1)
        }
        Box(
            Modifier.size(width * .15f, width * .066f).clip(RoundedCornerShape(50))
                .background(if (active) Cyan else Gold.copy(alpha = .12f))
                .semantics { selected = active }
                .spatialHoverEffect()
                .clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (active) "▶ 演示中" else "点此演示", color = if (active) WarmInk else Gold,
                fontSize = (type * .027f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun GuideChip(
    label: String, type: Float, modifier: Modifier, enabled: Boolean = true,
    highlighted: Boolean = false, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier.fillMaxHeight().clip(shape)
            .background(if (highlighted) Gold else Gold.copy(alpha = .09f))
            .border(1.dp, Gold.copy(alpha = if (enabled) .48f else .12f), shape)
            .spatialHoverEffect(enabled = enabled)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (highlighted) WarmInk else Parchment.copy(alpha = if (enabled) 1f else .45f),
            fontSize = (type * .034f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
