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
import com.b612.echoes.scene.HudTelemetry
import com.b612.echoes.ui.FlightDeck
import com.b612.echoes.ui.Gold
import com.b612.echoes.ui.observeHud
import com.pico.spatial.ui.design.Text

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

private data class GestureGuideStageSpec(
    val pill: String,
    val title: String,
    val gestures: List<Pair<String, String>>,
)

private val stages = listOf(
    GestureGuideStageSpec("1 登船", "登船与地表移动", listOf(
        "右手快速轻捏 1 下（或轻点船底金色光束）" to "直接登船",
        "右手捏住不放瞄准地面 → 松开" to "选点闪现移动",
        "翻起左手掌心面向自己" to "呼出掌心菜单 / 系统面板",
    )),
    GestureGuideStageSpec("2 飞行", "起飞与自由飞行", listOf(
        "左手随处捏住往上提" to "垂直起飞（前后左右拖曳 = 6DoF 推力，松手惯性滑行）",
        "右手随处捏住拖曳" to "转向与俯仰（捏住同时拧腕 = 滚转）",
        "左手握拳保持" to "匹配速度 / 刹停",
    )),
    GestureGuideStageSpec("3 巡航", "锁定星球与自动巡航", listOf(
        "望向星球 · 右手轻捏 1 下" to "锁定目标",
        "右手连续轻捏 2 下" to "自动巡航（随时推力或转向即可接管）",
        "翻起左手掌" to "一键锁定 / 巡航 / 开大灯 / MR 透视",
    )),
    GestureGuideStageSpec("4 降落", "舒适降落与采集信号", listOf(
        "翻左手掌点「降落模式」" to "飞船自动水平对准地面",
        "左手捏住往下压" to "透过脚下透明圆窗缓降着陆",
        "停稳后右手轻捏 1 下" to "开舱下船，靠近地标自动收录旋律",
    )),
)

private val WarmInk = Color(0xFF191612)
private val Parchment = Color(0xFFFFF3D9)

@Composable
internal fun GestureGuideCard(deck: FlightDeck, width: Dp, height: Dp, modifier: Modifier) {
    val stage = deck.observeHud(::gestureGuideStage)
    val visible = deck.observeHud { it.guideVisible }
    // Browsing survives speed, distance and other telemetry updates within the same stage.
    var page by remember(stage, visible) { mutableIntStateOf(stage) }
    val spec = stages[page]
    val type = width.value / LocalDensity.current.fontScale
    val gap = width * .018f
    val corners = RoundedCornerShape(width * .052f)
    val wash = remember { Brush.verticalGradient(listOf(Color(0xFA30251B), Color(0xFA151516))) }
    Column(
        modifier.size(width, height).clip(corners).background(wash)
            .border(1.dp, Gold.copy(alpha = .65f), corners).padding(gap * 2),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        Row(Modifier.fillMaxWidth().height(height * .102f), Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically) {
            Text("裸手手势教程", modifier = Modifier.weight(1f), color = Gold,
                fontSize = (type * .038f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
            GuideChip("上一页", type, Modifier.weight(.52f), enabled = page > 0) { page-- }
            GuideChip("下一页", type, Modifier.weight(.52f), enabled = page < stages.lastIndex) { page++ }
        }
        Row(Modifier.fillMaxWidth().height(height * .114f), Arrangement.spacedBy(gap)) {
            stages.forEachIndexed { index, item ->
                GuideChip(item.pill, type, Modifier.weight(1f).semantics { selected = page == index },
                    highlighted = page == index) { page = index }
            }
        }
        Text(spec.title, color = Parchment, fontSize = (type * .052f).sp,
            lineHeight = (type * .065f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.SpaceEvenly) {
            spec.gestures.forEach { (gesture, result) ->
                Column {
                    Text(gesture, color = Gold, fontSize = (type * .038f).sp,
                        lineHeight = (type * .048f).sp, fontWeight = FontWeight.Medium)
                    Text(result, color = Parchment, fontSize = (type * .033f).sp,
                        lineHeight = (type * .043f).sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(height * .122f), Arrangement.spacedBy(gap)) {
            GuideChip("校准坐姿", type, Modifier.weight(1f)) { deck.onRecenter() }
            GuideChip("系统面板", type, Modifier.weight(1f)) { deck.input.onPanel() }
            GuideChip("我知道了 · 收起", type, Modifier.weight(1.55f), highlighted = true) { deck.onDismissGuide() }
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
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (highlighted) WarmInk else Parchment.copy(alpha = if (enabled) 1f else .45f),
            fontSize = (type * .034f).sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
