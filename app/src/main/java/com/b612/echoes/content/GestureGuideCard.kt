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
import com.b612.echoes.scene.HudTelemetry
import com.b612.echoes.ui.Cyan
import com.b612.echoes.ui.FlightDeck
import com.b612.echoes.ui.Gold
import com.b612.echoes.ui.observeHud
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect

internal const val GUIDE_PANEL_ID = "gesture_guide"

internal fun gestureGuideStage(t: HudTelemetry): Int {
    val home = SolarSystemConfig.home
    val nearHome = t.surfaceName == home.displayName || t.signalId == home.id
    return when {
        t.mode == FlightSubMode.LANDING_ASSIST ||
            t.phase == GamePhase.DISEMBARKING ||
            (t.phase == GamePhase.ON_FOOT_SURFACE && t.surfaceName != null && !nearHome) ||
            (t.phase == GamePhase.LANDED_IDLE && t.surfaceName != null && !nearHome) ||
            (t.phase == GamePhase.COCKPIT_FLIGHT && (t.landingAvailable || t.canReceive) &&
                (!nearHome || t.lockedName == home.displayName)) -> 3
        t.phase == GamePhase.COCKPIT_FLIGHT && (t.lockedName != null || t.candidateName != null ||
            t.manualLockAvailable || t.mode.automatic) -> 2
        t.phase == GamePhase.LANDED_IDLE || t.phase == GamePhase.COCKPIT_FLIGHT -> 1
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

internal val gestureGuideStages = listOf(
    GestureGuideStageSpec("1 登船", "登船与地表移动", listOf(
        GestureGuideItem("右手竖大拇指瞄准地面 → 张手松开", "选点闪现移动", GestureDemoMode.SURFACE_TELEPORT),
        GestureGuideItem("右手快竖大拇指（或轻点船底金色光束）", "直接登船", GestureDemoMode.RIGHT_THUMBS_UP),
        GestureGuideItem("翻起左手掌心面向自己", "呼出掌心菜单 / 系统面板", GestureDemoMode.LEFT_PALM_MENU),
    )),
    GestureGuideStageSpec("2 飞行", "左手油门 · 右手摇杆与六向球", listOf(
        GestureGuideItem("左手握拳横放 · 前推加速 / 后拉减速",
            "纯前后单轴油门，停泊前推即可起飞，张手惯性滑行", GestureDemoMode.LEFT_THROTTLE),
        GestureGuideItem("右手握拳竖大拇指 · 倾斜角度",
            "虚拟摇杆控制上下俯仰与左右转向", GestureDemoMode.RIGHT_THUMBS_UP),
        GestureGuideItem("抓起中控六向球悬浮在右侧空间",
            "右手抓中间小球往哪拖就往哪 6 轴加速，松手回中", GestureDemoMode.RIGHT_FLOATING_ORB),
    )),
    GestureGuideStageSpec("3 巡航", "锁定星球与自动巡航", listOf(
        GestureGuideItem("望向星球 · 右手快竖大拇指 1 次 / 连竖 2 次",
            "1 次锁定目标，2 次启动自动巡航", GestureDemoMode.RIGHT_THUMBS_UP),
        GestureGuideItem("左手握拳横放前推 / 后拉",
            "随时微调航速；左手张掌前推「停」瞬间刹停", GestureDemoMode.LEFT_THROTTLE),
        GestureGuideItem("翻起左手掌心面向自己",
            "一键锁定 / 巡航 / 浮出推力球 / 校准坐姿", GestureDemoMode.LEFT_PALM_MENU),
    )),
    GestureGuideStageSpec("4 降落", "舒适降落与采集信号", listOf(
        GestureGuideItem("翻左手掌点「降落模式」", "飞船自动水平对准地面", GestureDemoMode.LEFT_PALM_MENU),
        GestureGuideItem("右手抓悬浮六向球向下压（或左手横拳后拉）",
            "透过脚下圆窗缓降着陆", GestureDemoMode.RIGHT_FLOATING_ORB),
        GestureGuideItem("停稳后右手快竖大拇指 / 翻掌点下船",
            "开舱探索，靠近地标自动收录旋律", GestureDemoMode.SURFACE_TELEPORT),
    )),
)

private val WarmInk = Color(0xFF191612)
private val Parchment = Color(0xFFFFF3D9)

@Composable
internal fun GestureGuideCard(deck: FlightDeck, width: Dp, height: Dp, modifier: Modifier) {
    val stage = deck.observeHud(::gestureGuideStage)
    val visible = deck.observeHud { it.guideVisible }
    val telemetryDemo = deck.observeHud { it.activeGestureDemo }
    // Browsing survives speed, distance and other telemetry updates within the same stage.
    var page by remember(stage, visible) { mutableIntStateOf(stage) }
    var activeDemo by remember(telemetryDemo) { mutableStateOf(telemetryDemo) }

    // Only user actions write to the scene. Accessibility can change the demo independently.
    fun selectDemo(mode: GestureDemoMode) {
        activeDemo = mode
        deck.onSelectGestureDemo(mode)
    }

    fun selectPage(newPage: Int) {
        page = newPage
        selectDemo(GestureDemoMode.defaultForStage(newPage))
    }

    val spec = gestureGuideStages[page]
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
        Row(Modifier.fillMaxWidth().height(height * .082f), Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically) {
            Text("裸手手势教程", modifier = Modifier.weight(1f), color = Gold,
                fontSize = (type * .038f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
            GuideChip("上一页", type, Modifier.weight(.52f), enabled = page > 0) { selectPage(page - 1) }
            GuideChip("下一页", type, Modifier.weight(.52f), enabled = page < gestureGuideStages.lastIndex) {
                selectPage(page + 1)
            }
        }
        Row(Modifier.fillMaxWidth().height(height * .09f), Arrangement.spacedBy(gap)) {
            gestureGuideStages.forEachIndexed { index, item ->
                GuideChip(item.pill, type, Modifier.weight(1f).semantics { selected = page == index },
                    highlighted = page == index) { selectPage(index) }
            }
        }
        Box(
            Modifier.fillMaxWidth().height(height * .075f)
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
        Row(Modifier.fillMaxWidth().height(height * .098f), Arrangement.spacedBy(gap)) {
            GuideChip("校准坐姿", type, Modifier.weight(1f)) { deck.onRecenter() }
            GuideChip("系统面板", type, Modifier.weight(1f)) { deck.input.onPanel() }
            GuideChip("我知道了 · 收起", type, Modifier.weight(1.55f), highlighted = true) { deck.onDismissGuide() }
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
            .semantics { selected = active }
            .spatialHoverEffect()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = width * .018f),
        horizontalArrangement = Arrangement.spacedBy(width * .012f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Keep the same text width in both states, with room for 25 full-width result glyphs.
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(width * .004f)) {
            Text(item.gesture, color = accent, fontSize = (type * .034f).sp,
                lineHeight = (type * .045f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(item.result, color = Parchment, fontSize = (type * .030f).sp,
                lineHeight = (type * .040f).sp, maxLines = 1)
        }
        Box(
            Modifier.size(width * .15f, width * .054f)
                .background(if (active) Cyan else Gold.copy(alpha = .12f), RoundedCornerShape(50)),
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
