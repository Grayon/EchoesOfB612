package com.b612.echoes.content

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.b612.echoes.BuildConfig
import com.b612.echoes.audio.SignalMix
import com.b612.echoes.input.UnifiedFlightInput
import com.b612.echoes.model.Body
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.Signals
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.model.StoryPhase
import com.b612.echoes.platform.LaunchActivity
import com.b612.echoes.scene.FinaleChoreography
import com.b612.echoes.scene.FlightScene
import com.b612.echoes.scene.HudTelemetry
import com.b612.echoes.scene.StartupStage
import com.b612.echoes.ui.Coral
import com.b612.echoes.ui.Cyan
import com.b612.echoes.ui.FlightDeck
import com.b612.echoes.ui.Gold
import com.b612.echoes.ui.Ink
import com.b612.echoes.ui.Mist
import com.b612.echoes.ui.Paper
import com.b612.echoes.ui.RECENTER_PROMPT
import com.b612.echoes.ui.observeHud
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hand.HandTrackingData
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

private const val HAND_PERMISSION = "com.picovr.permission.HAND_TRACKING"
private const val LOADING_PANEL_ID = "flight_loading"
private const val OLED_PANEL_ID = "oled_binnacle"
private const val PROMPT_PANEL_ID = "diegetic_prompt"
private const val PALM_PANEL_ID = "palm_micro_menu"
private const val LANDMARK_PANEL_ID = "landmark_story_card"

@Composable
internal fun HomeStage(deck: FlightDeck) {
    val demoMode = remember { if (BuildConfig.ENABLE_DEMO_EXTRAS) LaunchActivity.initialDemoMode else null }
    val input = deck.input
    val navigator = LocalSpatialNavigator.current
    val context = LocalContext.current
    // The emulator has a keyboard but no optical hand sensors. Its modal permission
    // sheet would otherwise capture every key before the player can board.
    val activity = remember(context) { context.findActivity() }
    val emulator = Build.DEVICE.startsWith("pico_spaceos_emulator") || Build.HARDWARE == "ranchu"
    val keyboardOnly = remember(activity) {
        if (BuildConfig.ENABLE_DEMO_EXTRAS) {
            activity?.intent?.getBooleanExtra("keyboard_only", emulator) ?: emulator
        } else emulator
    }
    val scene = remember(deck, demoMode, keyboardOnly) {
        FlightScene(input, demoMode, keyboardOnly, radarVisible = { deck.radarPage == 0 }, onTelemetry = deck::publish)
    }
    val startup = remember(scene) { StartupPrompt() }
    val scope = rememberCoroutineScope()
    DisposableEffect(scene) {
        deck.refreshPanel = scene::refreshPanel
        deck.onRecenter = scene::recenterSeatedOrigin
        deck.onDelayedRecenter = scene::scheduleSeatedRecenter
        deck.onAssistTakeoff = scene::assistTakeoff
        deck.onBrakePulse = scene::brakePulse
        deck.onCycleSeatHeight = scene::cycleSeatHeight
        deck.onResetProgress = scene::resetJourneyProgress
        deck.onToggleGuide = scene::toggleGuide
        deck.onDismissGuide = scene::dismissGuide
        deck.onSelectGestureDemo = scene::setGestureDemo
        deck.onToggleThrustOrb = scene::toggleThrustOrb
        deck.onTriggerFinale = scene::triggerFinaleCeremony
        deck.onDismissFinaleEpilogue = scene::dismissFinaleEpilogue
        onDispose {
            deck.refreshPanel = {}
            deck.onRecenter = {}
            deck.onDelayedRecenter = {}
            deck.onAssistTakeoff = {}
            deck.onBrakePulse = {}
            deck.onCycleSeatHeight = {}
            deck.onResetProgress = {}
            deck.onToggleGuide = {}
            deck.onDismissGuide = {}
            deck.onSelectGestureDemo = {}
            deck.onToggleThrustOrb = {}
            deck.onTriggerFinale = null
            deck.onDismissFinaleEpilogue = {}
            startup.cancel()
            scene.close()
        }
    }
    DisposableEffect(navigator, deck) {
        input.onPanel = {
            if (input.panelVisible) {
                navigator.closeWindowContainer(FlightDeck.PANEL_ID, FlightDeck.PANEL_ID)
            } else {
                navigator.openWindowContainer(FlightDeck.PANEL_ID, FlightDeck.PANEL_ID)
            }
        }
        onDispose {
            input.onPanel = {}
            if (deck.panelCreated) navigator.closeWindowContainer(FlightDeck.PANEL_ID, FlightDeck.PANEL_ID)
            deck.hidePanel()
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val converter = LocalPhysicalLengthConverter.current

    // Leave the beveled edge of the 574 × 46 mm graphite recess exposed.
    val oledWidth = remember(converter) { converter.lengthToDp(0.566f, LengthUnit.Meters) }
    val oledHeight = remember(converter) { converter.lengthToDp(0.042f, LengthUnit.Meters) }
    val promptWidth = remember(converter) { converter.lengthToDp(0.62f, LengthUnit.Meters) }
    val promptHeight = remember(converter) { converter.lengthToDp(0.185f, LengthUnit.Meters) }
    val loadingHeight = remember(converter) { converter.lengthToDp(0.098f, LengthUnit.Meters) }
    val palmWidth = remember(converter) { converter.lengthToDp(0.54f, LengthUnit.Meters) }
    val palmHeight = remember(converter) { converter.lengthToDp(0.064f, LengthUnit.Meters) }
    val guideWidth = remember(converter) { converter.lengthToDp(0.48f, LengthUnit.Meters) }
    val guideHeight = remember(converter) { converter.lengthToDp(0.42f, LengthUnit.Meters) }
    val storyWidth = remember(converter) { converter.lengthToDp(0.86f, LengthUnit.Meters) }
    val storyHeight = remember(converter) { converter.lengthToDp(0.56f, LengthUnit.Meters) }

    val labelWidth = remember(converter) { converter.lengthToDp(0.34f, LengthUnit.Meters) }
    val quoteWidth = remember(converter) { converter.lengthToDp(.98f, LengthUnit.Meters) }
    val quoteHeight = remember(converter) { converter.lengthToDp(FinaleChoreography.CARD_HEIGHT, LengthUnit.Meters) }
    val labelHeight = remember(converter) { converter.lengthToDp(0.034f, LengthUnit.Meters) }

    LaunchedEffect(scene) {
        if (BuildConfig.ENABLE_DEMO_EXTRAS || demoMode != null) {
            Log.i("B612", "Input: keyboardOnly=$keyboardOnly device=${Build.DEVICE} hw=${Build.HARDWARE}")
        }
    }

    // Tracking is rebound on lifecycle/Activity changes. Only the scene's own effect may close it.
    DisposableEffect(scene, lifecycle, activity, keyboardOnly) {
        var tracking: TrackingSession? = null
        var requested = false
        fun hasHandsPermission() = ContextCompat.checkSelfPermission(context, HAND_PERMISSION) ==
            PackageManager.PERMISSION_GRANTED

        // SpatialStubActivity is a FragmentActivity. Register directly so the callback also works
        // when a Stage is hosted without an activity-compose composition local.
        val registry = (activity as? ActivityResultRegistryOwner)?.activityResultRegistry
        val permission = if (keyboardOnly || registry == null) null else trackingStep("register permission") {
            registry.register("b612.hands", ActivityResultContracts.RequestPermission()) { granted ->
                if (granted) tracking?.startHands()
            }
        }
        val back = if (keyboardOnly) null else activity?.onBackInvokedDispatcher
        val dismiss = OnBackInvokedCallback { if (input.panelVisible) input.onPanel() }
        back?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, dismiss)

        fun pauseTracking() {
            val session = tracking ?: return
            tracking = null
            session.stop()
            scene.pause()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    scene.resume()
                    val session = tracking ?: TrackingSession(scene, input).also {
                        tracking = it
                        it.start(keyboardOnly)
                    }
                    if (!keyboardOnly) {
                        if (hasHandsPermission()) {
                            session.startHands()
                        } else if (!requested && permission != null) {
                            requested = true
                            trackingStep("request hand permission") { permission.launch(HAND_PERMISSION) }
                        }
                    }
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> pauseTracking()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            pauseTracking()
            trackingStep("unregister permission") { permission?.unregister() }
            back?.unregisterOnBackInvokedCallback(dismiss)
        }
    }

    val controls = Modifier
        .fillMaxSize()
        .flightKeys(input)
        .pointerInput(scene) {
            detectSpatialTapGesture(
                context,
                targetedToEntity = TargetEntity.any {
                    it == scene.beamTrigger || it == scene.landmarkTrigger || scene.planetBodyFor(it) != null
                },
            ) { tap ->
                val target = tap.targetEntity ?: return@detectSpatialTapGesture
                when (target) {
                    scene.beamTrigger -> input.triggerBoard()
                    scene.landmarkTrigger -> input.collect()
                    else -> scene.planetBodyFor(target)?.let { input.selectTarget(it.id) }
                }
            }
        }

    SpatialView(
        modifier = controls,
        attachments = {
            AttachmentPanel(LOADING_PANEL_ID) {
                val stage = startup.stage
                val failed = stage == StartupStage.FAILED
                val shape = RoundedCornerShape(18.dp)
                Box(Modifier.size(promptWidth, loadingHeight).clip(shape)
                    .background(Color(0xEE0B111C))
                    .clickable(enabled = failed) { startup.retry() },
                    contentAlignment = Alignment.Center) {
                    Text(stage.label, color = if (failed) Color(0xFFFF9B78) else Color(0xFFFFE5B0),
                        fontSize = (promptWidth.value / 22f / LocalDensity.current.fontScale).sp)
                }
            }
            // 1. Single-line OLED in the angled console binnacle.
            AttachmentPanel(OLED_PANEL_ID) {
                Box(Modifier.flightKeys(input)) { OledTelemetryStrip(deck, oledWidth, oledHeight) }
            }
            // 2. Seat-relative controls stay in view on foot and in the cockpit.
            AttachmentPanel(PROMPT_PANEL_ID) {
                ActionDock(deck, promptWidth, promptHeight)
            }
            AttachmentPanel(GUIDE_PANEL_ID) {
                GestureGuideCard(deck, guideWidth, guideHeight, Modifier.flightKeys(input))
            }
            AttachmentPanel("closing_line") {
                FinaleCeremonyCard(deck, quoteWidth, quoteHeight)
            }
            AttachmentPanel("target_label") {
                val label = deck.observeHud {
                    if (it.lockedName == null) null else Triple(it.lockedName, it.lockedDistanceMeters, it.lockedRadialSpeed)
                }
                val speed = label?.third ?: 0.0
                Box(Modifier.size(labelWidth, labelHeight).flightKeys(input)
                    .background(Color(0xBF07151D), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Text(if (label == null) "" else "${label.first}  ${label.second} m  ${if (speed > 0) "+" else ""}$speed m/s",
                        color = if (speed < -0.5) Color(0xFFFF865D) else Color(0xFF80E7EE),
                        fontSize = (labelWidth.value / 17f / LocalDensity.current.fontScale).sp,
                        fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
            // 3. Left-hand palm-flip micro-menu; zero permanent floating HUD.
            AttachmentPanel(PALM_PANEL_ID) {
                PalmMicroMenu(deck, palmWidth, palmHeight)
            }
            // 4. World-space parchment-and-gold landmark story card anchored beside each on-foot prop.
            AttachmentPanel(LANDMARK_PANEL_ID) {
                LandmarkStoryCard(deck, scene::triggerSoloAudition, storyWidth, storyHeight)
            }
        },
        initial = { content, attachments ->
            // Return from SpatialView.initial so the lightweight loading attachment can render during IO.
            startup.start(scope) {
                scene.open(
                    context = context,
                    content = content,
                    loadingPanel = attachments.entity(LOADING_PANEL_ID),
                    oledPanel = attachments.entity(OLED_PANEL_ID),
                    promptPanel = attachments.entity(PROMPT_PANEL_ID),
                    palmPanel = attachments.entity(PALM_PANEL_ID),
                    guidePanel = attachments.entity(GUIDE_PANEL_ID),
                    targetLabel = attachments.entity("target_label"),
                    closingLine = attachments.entity("closing_line"),
                    landmarkStoryPanel = attachments.entity(LANDMARK_PANEL_ID),
                    progress = { startup.stage = it },
                )
            }
        },
    )
}

/** Only the current SpatialView may consume a retry, even if it replaces a failed view. */
private class StartupPrompt {
    var stage by mutableStateOf(StartupStage.TERRAIN)
    private val retries = Channel<Unit>(Channel.RENDEZVOUS)
    private var job: Job? = null

    fun start(scope: CoroutineScope, open: suspend () -> Boolean) {
        job?.cancel()
        job = scope.launch {
            while (!open()) retries.receive()
        }
    }

    fun retry() { retries.trySend(Unit) }
    fun cancel() { job?.cancel() }
}

internal const val DOCK_EXPAND_LABEL = "▾ 快捷栏"
internal const val DOCK_COLLAPSE_LABEL = "▴ 收起"

internal class DockFoldState(initialExpanded: Boolean = false) {
    var expanded by mutableStateOf(initialExpanded)
        private set

    fun expand() { expanded = true }
    fun collapse() { expanded = false }
    fun toggle() { expanded = !expanded }
}

private inline fun <T> trackingStep(name: String, operation: () -> T): T? =
    runCatching(operation).onFailure {
        if (it is CancellationException) throw it
        Log.e("B612", "Tracking $name failed", it)
    }.getOrNull()

/** Listeners are unique to a resume interval. Closing the gate drains in-flight callbacks before reset. */
private class TrackingSession(private val scene: FlightScene, private val input: UnifiedFlightInput) {
    private var accepting = true
    private var controllers: ControllerTrackingProvider? = null
    private var hands: HandTrackingProvider? = null
    private var hmd: HMDTrackingProvider? = null
    private val controllerListener = ControllerTrackingProvider.ControllerActionListener { data ->
        synchronized(this) { if (accepting) input.controllerChanged(data) }
    }
    private val handListener = DataProvider.DataListener<HandTrackingData> { data ->
        synchronized(this) { if (accepting) scene.onHandData(data) }
    }
    private val hmdListener = DataProvider.DataListener<HMDTrackingData> { data ->
        synchronized(this) { if (accepting) scene.onHmdData(data) }
    }

    fun start(keyboardOnly: Boolean) {
        if (!keyboardOnly) controllers = trackingStep("create controllers") { ControllerTrackingProvider() }
        controllers?.let { provider ->
            trackingStep("listen controllers") { provider.addControllerActionListener(controllerListener) }
            trackingStep("start controllers") { provider.start() }
        }
        hmd = trackingStep("create HMD") { HMDTrackingProvider() }
        hmd?.let { provider ->
            trackingStep("listen HMD") { provider.addListener(hmdListener) }
            trackingStep("start HMD") { provider.start() }
        }
    }

    fun startHands() {
        if (!accepting || hands != null) return
        val provider = trackingStep("create hands") { HandTrackingProvider() } ?: return
        hands = provider
        trackingStep("listen hands") { provider.addListener(handListener) }
        trackingStep("start hands") { provider.start() }
    }

    fun stop() {
        synchronized(this) { accepting = false }
        // A PENDING start still owns a stop. One provider cannot prevent cleanup of the others.
        controllers?.let { provider ->
            trackingStep("remove controllers") { provider.removeControllerActionListener(controllerListener) }
            trackingStep("stop controllers") { provider.stop() }
        }
        hands?.let { provider ->
            trackingStep("remove hands") { provider.removeListener(handListener) }
            trackingStep("stop hands") { provider.stop() }
        }
        hmd?.let { provider ->
            trackingStep("remove HMD") { provider.removeListener(hmdListener) }
            trackingStep("stop HMD") { provider.stop() }
        }
    }
}

// Each PICO attachment owns an Android window, even when its Entity is hidden.
// Route keystrokes from whichever window is focused to the same input arbiter.
@Composable
internal fun Modifier.flightKeys(input: UnifiedFlightInput): Modifier {
    val keyboard = remember { FocusRequester() }
    LaunchedEffect(keyboard) { keyboard.requestFocus() }
    return focusRequester(keyboard).onPreviewKeyEvent { input.key(it.nativeKeyEvent) }.focusable()
}

internal data class OledReadout(val fields: List<Pair<String, Color>>, val em: Float)

internal fun oledReadout(t: HudTelemetry): OledReadout {
    val amber = Color(0xFFFFC475)
    val cyan = Color(0xFF80E7EE)
    val coral = Color(0xFFFF865D)
    val hands = t.handsPrimary
    val hasLock = t.lockedName != null && (t.phase == GamePhase.COCKPIT_FLIGHT || t.phase == GamePhase.LANDED_IDLE)
    val mode = when {
        t.recentering -> RECENTER_PROMPT
        t.notice != null -> t.notice
        t.recentTitle != null -> "${t.recentTitle} · ${t.journal.count}/6"
        t.mode == FlightSubMode.FINALE_VOYAGE -> t.mode.readout
        t.journal.phase == StoryPhase.FINALE_SYMPHONY -> "星海合鸣"
        t.mode == FlightSubMode.LANDING_ASSIST -> if (hands) "降落 · 左拳下压缓降" else "降落 · Q 下降"
        t.mode.automatic -> t.mode.readout
        t.velocityMatched -> "速度已匹配"
        t.braking -> "匹配速度"
        hands && t.hiddenDockAvailable -> "靠近隐秘地标 · 点「✦ 自动停泊」或「环星 / 降落」"
        t.journal.complete && !t.journal.playing -> if (hands) "翻左手掌 · 星海合鸣" else "N · 星海合鸣"
        t.canReceive -> if (hands) "面板 · 共鸣采集" else "H · 共鸣采集"
        t.landingAvailable -> if (hands) "点「环星 / 降落」辅助着陆" else "L · 环星 / 降落"
        hasLock && hands -> if (t.phase == GamePhase.COCKPIT_FLIGHT && t.canAutopilot)
            "已锁定 ${t.lockedName} · 点「自动巡航」" else "锁定 ${t.lockedName}"
        hasLock -> "LOCK ${t.lockedName}"
        t.candidateName != null -> if (hands) "点「锁定 ${t.candidateName}」" else "TAB · ${t.candidateName}"
        t.phase == GamePhase.COCKPIT_FLIGHT -> if (hands) "选星球 →「✦ 自动巡航」" else "FLIGHT"
        t.phase == GamePhase.LANDED_IDLE -> if (hands) "停泊就绪" else "READY"
        t.phase == GamePhase.BOARDING_BEAM -> if (hands) "光束登船" else "BOARDING"
        t.phase == GamePhase.DISEMBARKING -> if (hands) "开舱下船" else "EXIT"
        else -> if (hands) "沙漠母星" else "THE DESERT"
    }
    val accent = when {
        t.velocityMatched -> cyan
        t.braking -> coral
        else -> amber
    }
    val fields = buildList {
        add(mode to accent)
        if (t.mode == FlightSubMode.LANDING_ASSIST) {
            add("ALT ${t.altitudeMeters}m" to amber)
            add("↓ ${String.format(java.util.Locale.ROOT, "%.1f", t.descentRate)}m/s" to cyan)
        } else if (t.notice != null || t.mode.automatic) {
            if (hasLock) add("${t.lockedName}  ${t.lockedDistanceMeters}m" to cyan)
        } else if (hasLock) {
            add("DIST ${t.lockedDistanceMeters}m" to amber)
            val radial = t.lockedRadialSpeed
            val sign = if (radial >= 0.0) "+" else ""
            val tint = when {
                radial > 0.5 -> cyan
                radial < -0.5 -> coral
                else -> amber
            }
            add("RAD $sign$radial m/s" to tint)
        } else {
            add("ALT ${t.altitudeMeters}m" to amber)
        }
        if (t.phase == GamePhase.LANDED_IDLE) {
            val takeoff = when {
                hands || t.handsTracked -> "选星球 →「✦ 自动巡航」直达降落"
                else -> "E 起飞 · F 下船"
            }
            add(takeoff to cyan)
        } else if (t.mode != FlightSubMode.LANDING_ASSIST) {
            add("SPD ${t.speedMetersPerSec} m/s" to cyan)
        }
    }
    // Size type against the physical aperture so the readout stays on one line as digits change.
    val em = when {
        // Reserve a full em per CJK glyph, monospace width for numbers and room for dividers.
        hands || t.recentering || t.handsTracked -> fields.fold(0f) { total, (text, _) ->
            total + 1.5f + text.fold(0f) { size, c -> size + if (c.code < 128) .63f else 1f }
        }.coerceAtLeast(27f)
        t.notice != null || t.mode.automatic -> 34f
        hasLock && t.phase == GamePhase.LANDED_IDLE -> 39f
        hasLock -> 34f
        else -> 27f
    }
    return OledReadout(fields, em)
}

@Composable
private fun OledTelemetryStrip(deck: FlightDeck, width: Dp, height: Dp) {
    val (fields, em) = deck.observeHud(::oledReadout)
    val typeSize = (width.value / em / LocalDensity.current.fontScale).sp
    val corners = RoundedCornerShape(6.dp)
    Row(
        modifier = Modifier.size(width, height)
            .background(Color(0xFF090B0C), corners)
            .border(1.dp, Color(0x886C5035), corners)
            .padding(horizontal = width * 0.025f),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        fields.forEachIndexed { index, (label, tint) ->
            if (index > 0) {
                Spacer(Modifier.size(1.dp, height * 0.38f).background(Color(0xB6926B41)))
            }
            Text(
                text = label,
                color = tint,
                fontSize = typeSize,
                fontWeight = FontWeight.Medium,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
            )
        }
    }
}

internal fun boardingLabel(t: HudTelemetry): String = when {
    t.recentering -> RECENTER_PROMPT
    t.phase != GamePhase.ON_FOOT_SURFACE -> ""
    t.recentTitle != null -> "${t.recentTitle}  ·  ${t.journal.count}/6"
    t.journal.complete && !t.journal.playing ->
        if (t.handsPrimary) "六段旋律已集齐 · 翻左手掌开启星海合鸣" else "六段旋律已集齐 · N 合鸣"
    t.signalId != null && t.signalMeters != null && t.signalId !in t.journal.discovered -> {
        val landmark = Signals.byId[t.signalId]?.landmark ?: "信标"
        val heading = if (t.signalHeading.isNotEmpty()) "${t.signalHeading} " else ""
        val shipDir = if (t.shipDirection.isNotEmpty()) "${t.shipDirection} " else ""
        val shipPart = if (t.shipDirection.isNotEmpty() || t.shipMeters > 0)
            "  ·  ${shipDir}飞船 ${t.shipMeters} m" else ""
        "${heading}目标：$landmark ${t.signalMeters} m$shipPart"
    }
    t.handsPrimary && t.canBoard -> if (t.shipDirection.isNotEmpty() && t.shipMeters in 1..6)
        "${t.shipDirection} 飞船 ${t.shipMeters} m · 点光束登船"
        else "点光束登船 · 翻左手掌开菜单"
    t.canBoard && t.shipMeters > 6 -> "船底牵引光束 · 点击或按 F 登船"
    t.canBoard -> "${t.shipDirection} 飞船 ${t.shipMeters} m  ·  F 登船"
    t.handsPrimary && t.shipDirection.isNotEmpty() -> "${t.shipDirection} 飞船 ${t.shipMeters} m · 点「回船登船」返回"
    t.handsPrimary -> "左手握拳前后走 · 右手握拳左右转"
    else -> "${t.shipDirection} 飞船 ${t.shipMeters} m  ·  ${if (t.settings.smoothMovement) "平滑移动" else "按住 T 选点"}"
}

internal fun collapsedDockPillLabel(t: HudTelemetry): String {
    if (t.recentering) return RECENTER_PROMPT
    if (t.phase == GamePhase.ON_FOOT_SURFACE && t.canReceive) {
        return "✦ 倾听共鸣  |  $DOCK_EXPAND_LABEL"
    }
    if (t.phase == GamePhase.ON_FOOT_SURFACE &&
        t.signalId != null && t.signalMeters != null && t.signalId !in t.journal.discovered
    ) {
        val landmark = Signals.byId[t.signalId]?.landmark ?: "信标"
        val heading = if (t.signalHeading.isNotEmpty()) "${t.signalHeading} " else ""
        return "$heading$landmark ${t.signalMeters}m  |  $DOCK_EXPAND_LABEL"
    }
    return DOCK_EXPAND_LABEL
}

internal data class PlanetPickerChip(
    val bodyId: String,
    val label: String,
    val selected: Boolean,
    val discovered: Boolean,
    val currentLanded: Boolean = false,
    val recommended: Boolean = false,
)

internal fun planetShortLabel(body: Body): String = when (body.id) {
    Solar.twilight.id -> "点灯人"
    Solar.rose.id -> "玫瑰B612"
    Solar.home.id -> "撒哈拉"
    Solar.well.id -> "麦田井"
    Solar.ring.id -> "碎星环"
    Solar.ridge.id -> "苍蓝星"
    else -> body.displayName
}

private val pickerWorlds = Solar.bodies.filter { it.lockable }

internal fun planetPickerChips(t: HudTelemetry): List<PlanetPickerChip> = pickerWorlds.map { body ->
    val discovered = body.id in t.journal.discovered
    val currentLanded = body.id == t.landedBodyId &&
        (t.phase == GamePhase.LANDED_IDLE || t.phase == GamePhase.ON_FOOT_SURFACE)
    val prefix = when {
        discovered -> "✓"
        currentLanded -> "·"
        else -> ""
    }
    PlanetPickerChip(
        bodyId = body.id,
        label = prefix + planetShortLabel(body),
        selected = t.lockedBodyId == body.id || t.lockedName == body.displayName,
        discovered = discovered,
        currentLanded = currentLanded,
        recommended = !discovered && body.id == t.nextSuggestedBodyId,
    )
}

internal fun resolvedCruiseTargetId(t: HudTelemetry): String? {
    fun available(id: String) = id != t.landedBodyId && pickerWorlds.any { it.id == id }
    val locked = t.lockedBodyId ?: pickerWorlds.firstOrNull { it.displayName == t.lockedName }?.id
    return locked?.takeIf(::available) ?: t.nextSuggestedBodyId?.takeIf(::available)
}

private data class PlanetChipColors(val background: Color, val border: Color, val text: Color)

private val landedColors = PlanetChipColors(Paper.copy(alpha = .04f), Mist.copy(alpha = .22f), Mist.copy(alpha = .55f))
private val selectedColors = PlanetChipColors(Cyan, Cyan, Ink)
private val recommendedColors = PlanetChipColors(Gold.copy(alpha = .14f), Gold.copy(alpha = .85f), Gold)
private val discoveredColors = PlanetChipColors(Paper.copy(alpha = .09f), Gold.copy(alpha = .35f), Gold)
private val defaultColors = PlanetChipColors(Paper.copy(alpha = .09f), Paper.copy(alpha = .32f), Paper)

/** The dock and instrument panel share the same destination states and hit targets. */
@Composable
internal fun PlanetDestinationChip(
    chip: PlanetPickerChip,
    modifier: Modifier,
    fontSize: TextUnit,
    shape: RoundedCornerShape = RoundedCornerShape(16.dp),
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val interactive = enabled && !chip.currentLanded
    val colors = when {
        !interactive -> landedColors
        chip.selected -> selectedColors
        chip.recommended -> recommendedColors
        chip.discovered -> discoveredColors
        else -> defaultColors
    }
    Box(
        modifier.clip(shape).background(colors.background).border(1.dp, colors.border, shape)
            .semantics { selected = chip.selected }
            .spatialHoverEffect(enabled = interactive)
            .clickable(enabled = interactive, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(chip.label, color = colors.text, fontSize = fontSize, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

internal data class DockAction(
    val label: String,
    val weight: Float = 1f,
    val tint: Color = Paper,
    val enabled: Boolean = true,
    val activate: (FlightDeck) -> Unit,
)

internal fun dockActions(
    t: HudTelemetry,
    onCollapse: () -> Unit = {},
): List<DockAction> = when (t.phase) {
    GamePhase.ON_FOOT_SURFACE -> listOf(
        DockAction("⟲ 左转") { it.input.triggerSnapTurn(-1) },
        DockAction("▲ 前进", tint = Cyan) { it.input.triggerStepForward() },
        DockAction("右转 ⟳") { it.input.triggerSnapTurn(1) },
        DockAction(if (t.canBoard) "✦ 乘光束登船" else "↩ 回船登船", 1.55f, Gold) { it.input.triggerBoard() },
        DockAction(DOCK_COLLAPSE_LABEL, 0.95f) { onCollapse() },
    )
    GamePhase.LANDED_IDLE -> {
        val targetId = resolvedCruiseTargetId(t)
        val exploreHere = t.landedBodyId != null && t.landedBodyId !in t.journal.discovered
        listOf(
            if (t.journal.complete && !t.journal.playing) {
                DockAction("✦ 星海合鸣", 1.85f, Gold) { it.triggerFinale() }
            } else {
                DockAction("✦ 自动巡航", 1.95f, Gold, enabled = targetId != null) { targetId?.let(it.input::triggerCruise) }
            },
            DockAction("开舱下船", 1.65f, if (exploreHere) Gold else Paper) { it.input.triggerDisembark() },
            DockAction("▲ 起飞", 1.20f, Cyan) { it.onAssistTakeoff() },
            DockAction("校准坐姿", 1.35f, Cyan) { it.onRecenter() },
            DockAction("面板", 1.0f) { it.input.onPanel() },
            DockAction(DOCK_COLLAPSE_LABEL, 0.95f) { onCollapse() },
        )
    }
    GamePhase.COCKPIT_FLIGHT -> {
        val targetId = resolvedCruiseTargetId(t)
        listOf(
            when {
                t.mode.automatic -> DockAction("■ 停巡航", 1.75f, Coral) { it.input.triggerAutopilot() }
                t.hiddenDockAvailable -> DockAction("✦ 自动停泊", 1.85f, Gold) { it.input.triggerAutoDockNearby() }
                t.journal.complete && !t.journal.playing && targetId == null ->
                    DockAction("✦ 星海合鸣", 1.85f, Gold) { it.triggerFinale() }
                else -> DockAction("✦ 自动巡航", 1.85f, Gold, enabled = targetId != null) { targetId?.let(it.input::triggerCruise) }
            },
            when {
                t.landingAvailable || t.mode == FlightSubMode.LANDING_ASSIST ->
                    DockAction(if (t.mode == FlightSubMode.LANDING_ASSIST) "退出环星" else "环星 / 降落", 1.55f, Cyan) {
                        it.input.triggerLanding()
                    }
                t.candidateName != null && t.lockedName == null ->
                    DockAction("锁定 ${t.candidateName}", 1.65f, Cyan) { it.input.triggerLock() }
                else -> DockAction(if (t.headlightsOn) "关大灯" else "开大灯", 1.25f, Cyan) {
                    it.input.triggerToggleHeadlights()
                }
            },
            DockAction("刹停稳姿", 1.45f, Coral) { it.onBrakePulse() },
            DockAction("校准坐姿", 1.35f, Cyan) { it.onRecenter() },
            DockAction("面板", 1.0f) { it.input.onPanel() },
            DockAction(DOCK_COLLAPSE_LABEL, 0.95f) { onCollapse() },
        )
    }
    GamePhase.BOARDING_BEAM, GamePhase.DISEMBARKING -> emptyList()
}

internal fun palmMenuActions(t: HudTelemetry): List<DockAction> = when (t.phase) {
    GamePhase.ON_FOOT_SURFACE -> buildList {
        if (t.canReceive) add(DockAction("✦ 倾听共鸣", tint = Gold) { it.input.collect() })
        add(DockAction(if (t.canBoard) "登船" else "回船", tint = Gold) { it.input.triggerBoard() })
        add(DockAction("教学", tint = Gold) { it.onToggleGuide() })
        add(DockAction("校准", tint = Paper) { it.onDelayedRecenter() })
        add(DockAction("面板", tint = Cyan) { it.input.onPanel() })
    }
    GamePhase.LANDED_IDLE -> listOf(
        DockAction("起飞", tint = Gold) { it.onAssistTakeoff() },
        DockAction("下船", tint = Gold) { it.input.triggerDisembark() },
        DockAction("校准", tint = Paper) { it.onDelayedRecenter() },
        DockAction("面板", tint = Cyan) { it.input.onPanel() },
    )
    GamePhase.COCKPIT_FLIGHT -> listOf(
        DockAction(
            if (t.mode == FlightSubMode.LANDING_ASSIST) "退出环星" else "环星 / 降落",
            tint = Gold,
            enabled = t.primaryAvailable,
        ) { it.input.triggerLanding() },
        when {
            t.canToggleAutopilot -> DockAction(
                if (t.mode.automatic) "停巡航" else "巡航", tint = Cyan,
            ) { it.input.triggerAutopilot() }
            t.canToggleLock -> DockAction("锁定", tint = Cyan) { it.input.triggerLock() }
            else -> DockAction(
                if (t.headlightsOn) "关灯" else "大灯", tint = Cyan,
            ) { it.input.triggerToggleHeadlights() }
        },
        DockAction("刹停稳姿", tint = Coral) { it.onBrakePulse() },
        DockAction("校准", tint = Paper) { it.onDelayedRecenter() },
        DockAction("面板", tint = Cyan) { it.input.onPanel() },
    )
    GamePhase.BOARDING_BEAM, GamePhase.DISEMBARKING -> emptyList()
}

// Observe only the fields that change dock actions, collapsed pill, or picker chips.
private fun dockTelemetry(t: HudTelemetry) = HudTelemetry(
    phase = t.phase, canBoard = t.canBoard, mode = t.mode, landingAvailable = t.landingAvailable,
    lockedName = t.lockedName, candidateName = t.candidateName, canAutopilot = t.canAutopilot,
    lockedBodyId = t.lockedBodyId, landedBodyId = t.landedBodyId, nextSuggestedBodyId = t.nextSuggestedBodyId,
    headlightsOn = t.headlightsOn, nearbyBodyId = t.nearbyBodyId,
    journal = t.journal, guideVisible = t.guideVisible, recentering = t.recentering,
    signalId = t.signalId, signalMeters = t.signalMeters, signalHeading = t.signalHeading,
    canReceive = t.canReceive,
)

private fun palmTelemetry(t: HudTelemetry) = HudTelemetry(
    phase = t.phase, mode = t.mode, headlightsOn = t.headlightsOn, canBoard = t.canBoard,
    landingAvailable = t.landingAvailable, lockedName = t.lockedName, candidateName = t.candidateName,
    manualLockAvailable = t.manualLockAvailable, canAutopilot = t.canAutopilot,
    canReceive = t.canReceive,
)

internal enum class FinaleAct { OVERTURE, POEM, EPILOGUE }

internal data class FinaleStemBadge(val label: String, val lit: Boolean)

internal data class FinaleCeremonyState(
    val act: FinaleAct,
    val title: String,
    val body: String = "",
    val badges: List<FinaleStemBadge> = emptyList(),
    val secretHint: String? = null,
    val showDismiss: Boolean = false,
    val showReplay: Boolean = false,
)

private val finaleStemLabels = listOf("弦乐", "八音盒", "口琴", "竖琴", "吉他", "大提琴")

internal fun finaleCeremonyState(t: HudTelemetry): FinaleCeremonyState? {
    val elapsed = when {
        t.finaleElapsedTenths >= 0 -> t.finaleElapsedTenths / 10.0
        t.journal.phase == StoryPhase.FINALE_SYMPHONY -> t.concertSeconds.toDouble()
        else -> null
    }
    if (elapsed != null) {
        if (elapsed < FinaleChoreography.LOTUS) {
            return FinaleCeremonyState(
                act = FinaleAct.OVERTURE,
                title = "群星苏醒",
                badges = finaleStemLabels.mapIndexed { i, label ->
                    FinaleStemBadge(label, elapsed >= SignalMix.entrance(i))
                },
            )
        }
        // Let the petals and the five returning constellations fill the canopy on their own.
        if (elapsed < FinaleChoreography.WAVE) return null
        return FinaleCeremonyState(
            act = FinaleAct.POEM,
            title = "✦   会笑的星空   ✦",
            body = Signals.CLOSING_LINE,
        )
    }
    if (!t.finaleEpilogueVisible) return null
    val hasStation = Solar.station.id in t.journal.discovered
    val hasShadow = Solar.shadow.id in t.journal.discovered
    val secretHint = when {
        hasStation && hasShadow -> "2/2   ·   你听见了最后一声回响。星辰画册已收齐 100%。"
        !hasStation && !hasShadow -> "0/2   ·   在日冕边寻找第 44 次日落站，在苍蓝星的阴影里寻找 B-613。"
        !hasStation -> "1/2   ·   在日冕边找一把木椅，那里能看见四十四次日落。"
        else -> "1/2   ·   飞到苍蓝星背后，打开大灯，寻找 B-613 上的金色围巾。"
    }
    return FinaleCeremonyState(
        act = FinaleAct.EPILOGUE,
        title = "✦   星海合鸣   ✦",
        body = "往后的每一次远航，六颗星都会陪你合奏。",
        secretHint = secretHint,
        showDismiss = true,
        showReplay = t.journal.phase == StoryPhase.FREE_ROAM,
    )
}

private fun landmarkCardTelemetry(t: HudTelemetry) = HudTelemetry(
    phase = t.phase, signalId = t.signalId, signalMeters = t.signalMeters,
    canReceive = t.canReceive, journal = t.journal, soloSignalId = t.soloSignalId,
)

internal data class LandmarkCardState(
    val signalId: String,
    val collected: Boolean,
    val header: String,
    val title: String,
    val instrument: String,
    val body: String,
    val quote: String?,
    val nextQuestHint: String?,
    val canCollectNow: Boolean,
    val collectCtaLabel: String?,
    val approachHint: String?,
    val canReplaySolo: Boolean,
    val soloActive: Boolean,
)

internal fun landmarkCardState(t: HudTelemetry): LandmarkCardState? {
    val signal = Signals.byId[t.signalId] ?: return null
    val collected = signal.id in t.journal.discovered
    return if (!collected) {
        val reach = if (signal == Signals.station) 4 else 5
        val remain = ((t.signalMeters ?: 0) - reach).coerceAtLeast(1)
        LandmarkCardState(
            signalId = signal.id,
            collected = false,
            header = "${signal.body.displayName}  ·  ${signal.landmark}",
            title = "《${signal.title}》",
            instrument = "♪ ${signal.instrument}",
            body = signal.prelude,
            quote = null,
            nextQuestHint = null,
            canCollectNow = t.canReceive,
            collectCtaLabel = if (t.canReceive) "✦ 触碰共鸣 · 倾听《${signal.title}》" else null,
            approachHint = if (t.canReceive) null else "再走近 $remain m 即可触碰共鸣",
            canReplaySolo = false,
            soloActive = false,
        )
    } else {
        LandmarkCardState(
            signalId = signal.id,
            collected = true,
            header = "✦ 星辰记忆已唤醒 (${t.journal.count}/6) · 《${signal.title}》",
            title = "${signal.body.displayName}  ·  ${signal.landmark}",
            instrument = "♪ ${signal.instrument}",
            body = signal.story,
            quote = "“${signal.note}”",
            nextQuestHint = "✦ 下一站航向：${Signals.nextQuestHint(t.journal, signal.id)}",
            canCollectNow = false,
            collectCtaLabel = null,
            approachHint = null,
            canReplaySolo = !signal.hidden && t.journal.phase != StoryPhase.FINALE_SYMPHONY,
            soloActive = t.soloSignalId == signal.id,
        )
    }
}

@Composable
private fun ActionDock(deck: FlightDeck, width: Dp, height: Dp) {
    val hud = deck.observeHud(::dockTelemetry)
    val label = deck.observeHud(::boardingLabel)
    val phase = hud.phase
    val inCockpit = phase == GamePhase.LANDED_IDLE || phase == GamePhase.COCKPIT_FLIGHT
    val fold = remember(phase, hud.guideVisible) { DockFoldState(initialExpanded = inCockpit) }
    LaunchedEffect(deck.panelVisible) {
        if (deck.panelVisible && phase == GamePhase.ON_FOOT_SURFACE) fold.collapse()
    }
    val actions = dockActions(hud, onCollapse = fold::collapse)
    val type = width.value / LocalDensity.current.fontScale
    Box(
        Modifier.size(width, height).flightKeys(deck.input),
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (actions.isNotEmpty()) {
            if (!fold.expanded) {
                val pillShape = RoundedCornerShape(50)
                if (phase == GamePhase.ON_FOOT_SURFACE && hud.canReceive && !hud.recentering) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(width * 0.018f),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .height(height * 0.30f)
                                .clip(pillShape)
                                .background(Gold)
                                .border(1.dp, Color(0xFFFFF0C4), pillShape)
                                .spatialHoverEffect()
                                .clickable(role = Role.Button) { deck.input.collect() }
                                .padding(horizontal = width * 0.045f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "✦ 倾听共鸣",
                                color = Ink,
                                fontSize = (type * 0.030f).sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                        Box(
                            Modifier
                                .height(height * 0.28f)
                                .clip(pillShape)
                                .background(Ink.copy(alpha = 0.72f))
                                .border(1.dp, Cyan.copy(alpha = .58f), pillShape)
                                .spatialHoverEffect()
                                .clickable(role = Role.Button) { fold.expand() }
                                .padding(horizontal = width * 0.032f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = DOCK_EXPAND_LABEL,
                                color = Paper.copy(alpha = .94f),
                                fontSize = (type * 0.028f).sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                } else {
                    val pillText = collapsedDockPillLabel(hud)
                    val hasLandmark = pillText != DOCK_EXPAND_LABEL && !hud.recentering
                    val pillBorder = if (hasLandmark) Gold.copy(alpha = .75f) else Cyan.copy(alpha = .58f)
                    val pillTextColor = if (hasLandmark) Gold else Paper.copy(alpha = .94f)
                    Box(
                        Modifier
                            .widthIn(min = width * 0.25f, max = width)
                            .height(height * 0.28f)
                            .clip(pillShape)
                            .background(Ink.copy(alpha = 0.72f))
                            .border(1.dp, pillBorder, pillShape)
                            .spatialHoverEffect()
                            .clickable(role = Role.Button) { fold.expand() }
                            .padding(horizontal = width * 0.036f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = pillText,
                            color = pillTextColor,
                            fontSize = (type * 0.029f).sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            } else {
                val gap = width * .009f
                val frame = RoundedCornerShape(width * .035f)
                val button = RoundedCornerShape(width * .022f)
                val actionSize = (type * if (inCockpit) .026f else .029f).sp
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Bottom,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (inCockpit) {
                        Row(
                            Modifier.fillMaxWidth().height(height * .36f).clip(frame)
                                .background(Ink.copy(alpha = .88f)).border(1.dp, Cyan.copy(alpha = .42f), frame)
                                .padding(gap),
                            horizontalArrangement = Arrangement.spacedBy(gap),
                        ) {
                            for (chip in planetPickerChips(hud)) {
                                PlanetDestinationChip(
                                    chip = chip,
                                    modifier = Modifier.weight(if (chip.bodyId == Solar.rose.id) 1.3f else 1f).fillMaxHeight(),
                                    fontSize = (type * .026f).sp,
                                    shape = button,
                                ) {
                                    if (chip.selected) deck.input.triggerCruise(chip.bodyId)
                                    else deck.input.selectTarget(chip.bodyId)
                                }
                            }
                        }
                        Spacer(Modifier.height(height * .04f))
                    }
                    Column(
                        Modifier.fillMaxWidth().height(height * .58f).clip(frame)
                            .background(Ink.copy(alpha = .94f)).border(1.dp, Gold.copy(alpha = .72f), frame)
                            .padding(horizontal = gap, vertical = if (label.isEmpty()) height * .09f else gap),
                        verticalArrangement = Arrangement.spacedBy(gap),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (label.isNotEmpty()) {
                            Text(label, color = Gold, fontSize = (type * .031f).sp, lineHeight = (type * .040f).sp,
                                fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                        Row(Modifier.fillMaxWidth().weight(1f)) {
                            for (action in actions) {
                                Box(
                                    Modifier.weight(action.weight).fillMaxHeight().padding(horizontal = gap / 2)
                                        .clip(button).background(if (action.enabled) action.tint else action.tint.copy(alpha = .32f))
                                        .spatialHoverEffect(enabled = action.enabled)
                                        .clickable(enabled = action.enabled, role = Role.Button) { action.activate(deck) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(action.label, color = if (action.enabled) Ink else Ink.copy(alpha = .55f),
                                        fontSize = actionSize, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PalmMicroMenu(deck: FlightDeck, width: Dp, height: Dp) {
    val input = deck.input
    val hud = deck.observeHud(::palmTelemetry)
    val actions = palmMenuActions(hud)
    val type = width.value / 32f / LocalDensity.current.fontScale
    val gap = width * .014f
    Row(
        modifier = Modifier.size(width, height).flightKeys(input)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xCC0D1522))
            .border(1.dp, Color(0x995EE7EE), RoundedCornerShape(16.dp))
            .padding(gap),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (action in actions) {
            PalmChip(action.label, type, action.tint, action.enabled) { action.activate(deck) }
        }
    }
}

@Composable
private fun RowScope.PalmChip(label: String, type: Float, tint: Color, enabled: Boolean = true, onClick: () -> Unit) {
    val color = if (enabled) tint else Color(0xAAC1D2D9)
    Box(
        modifier = Modifier.weight(label.length + 1.5f).fillMaxHeight()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x33FFFFFF))
            .border(1.dp, color.copy(alpha = if (enabled) .65f else .22f), RoundedCornerShape(10.dp))
            .spatialHoverEffect(enabled = enabled)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, color = color, fontSize = type.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private val StoryParchment = Color(0xFFFFF3D8)
private val StoryWarmInk = Color(0xFF1A140E)

@Composable
private fun FinaleCeremonyCard(deck: FlightDeck, width: Dp, height: Dp) {
    val card = deck.observeHud(::finaleCeremonyState)
    // Keep the attachment's measured size fixed. The opening score occupies just one line.
    Box(Modifier.size(width, height).flightKeys(deck.input), contentAlignment = Alignment.Center) {
        if (card == null) return@Box
        val type = width.value / LocalDensity.current.fontScale
        val frame = RoundedCornerShape(width * .027f)
        val backdrop = remember {
            Brush.verticalGradient(listOf(Color(0xB2312015), Color(0xD1110E10), Color(0xB51C1412)))
        }
        val goldRule = remember {
            Brush.horizontalGradient(listOf(Color.Transparent, Gold.copy(alpha = .79f), Color.Transparent))
        }
        val glass = Modifier.clip(frame).background(backdrop).border(1.dp, Gold.copy(alpha = .56f), frame)
        if (card.act == FinaleAct.OVERTURE) {
            Row(
                glass.fillMaxWidth().height(height * .29f).padding(horizontal = width * .028f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                Text(card.title, color = Gold, fontWeight = FontWeight.Bold, fontSize = (type * .025f).sp)
                for (badge in card.badges) {
                    Text(
                        if (badge.lit) "♪ ${badge.label}" else "· ${badge.label}",
                        color = if (badge.lit) StoryParchment else Mist.copy(alpha = .65f),
                        fontSize = (type * .024f).sp,
                    )
                }
            }
            return@Box
        }
        val poem = card.act == FinaleAct.POEM
        Column(
            glass.fillMaxWidth().fillMaxHeight(if (poem) .86f else 1f)
                .padding(horizontal = width * .045f, vertical = height * .069f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                card.title, color = Gold, fontWeight = FontWeight.Bold,
                fontSize = (type * .026f).sp, lineHeight = (type * .033f).sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.fillMaxWidth(.78f).height(1.5.dp).background(goldRule))
            Text(
                card.body, color = StoryParchment, fontFamily = FontFamily.Serif,
                fontSize = (type * if (poem) .034f else .029f).sp,
                lineHeight = (type * if (poem) .050f else .042f).sp,
                textAlign = TextAlign.Center,
            )
            card.secretHint?.let { hint ->
                Text(
                    hint, color = Color(0xFFE7CC9F), fontSize = (type * .024f).sp,
                    lineHeight = (type * .033f).sp, textAlign = TextAlign.Center,
                )
            }
            if (card.showDismiss) {
                Row(
                    Modifier.fillMaxWidth(if (card.showReplay) .87f else .50f).height(height * .22f),
                    horizontalArrangement = Arrangement.spacedBy(width * .018f),
                ) {
                    FinaleButton("继续自由漫游", (type * .025f).sp, filled = true) {
                        deck.onDismissFinaleEpilogue()
                    }
                    if (card.showReplay) {
                        FinaleButton("♪ 重温星海合鸣", (type * .025f).sp, filled = false) {
                            deck.triggerFinale()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.FinaleButton(label: String, fontSize: TextUnit, filled: Boolean, onClick: () -> Unit) {
    val pill = RoundedCornerShape(50)
    Box(
        Modifier.weight(1f).fillMaxHeight().clip(pill)
            .background(if (filled) Gold else Gold.copy(alpha = 0.11f))
            .border(1.dp, if (filled) StoryParchment else Gold.copy(alpha = 0.74f), pill)
            .spatialHoverEffect()
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (filled) Ink else Gold, fontWeight = FontWeight.Bold, fontSize = fontSize, maxLines = 1)
    }
}

@Composable
private fun LandmarkStoryCard(
    deck: FlightDeck,
    onReplaySolo: (String) -> Unit,
    width: Dp,
    height: Dp,
) {
    val hud = deck.observeHud(::landmarkCardTelemetry)
    val card = remember(hud) { landmarkCardState(hud) } ?: return
    val type = width.value / LocalDensity.current.fontScale
    val pad = width * 0.042f
    val gap = height * 0.024f
    val frame = RoundedCornerShape(width * 0.045f)
    val chip = RoundedCornerShape(width * 0.024f)
    val pill = RoundedCornerShape(50)
    val backdrop = remember {
        Brush.verticalGradient(listOf(Color(0xF22D2216), Color(0xF5171310)))
    }
    Column(
        modifier = Modifier
            .size(width, height)
            .flightKeys(deck.input)
            .clip(frame)
            .background(backdrop)
            .border(1.5.dp, Gold.copy(alpha = 0.78f), frame)
            .padding(pad),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        Text(
            text = card.header,
            color = Gold,
            fontSize = (type * 0.033f).sp,
            lineHeight = (type * 0.042f).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = card.title,
                color = StoryParchment,
                fontSize = (type * if (card.collected) 0.027f else 0.038f).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            Text(
                text = card.instrument,
                color = Cyan,
                fontSize = (type * 0.024f).sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(Gold.copy(alpha = 0.28f)))
        Text(
            text = card.body,
            color = StoryParchment.copy(alpha = 0.94f),
            fontSize = (type * if (card.collected) 0.026f else 0.030f).sp,
            lineHeight = (type * if (card.collected) 0.037f else 0.043f).sp,
            maxLines = 4,
        )
        if (!card.collected) {
            Spacer(Modifier.weight(1f))
            if (card.canCollectNow && card.collectCtaLabel != null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(height * 0.165f)
                        .clip(pill)
                        .background(Gold)
                        .border(1.5.dp, Color(0xFFFFF2CA), pill)
                        .spatialHoverEffect()
                        .clickable(role = Role.Button) { deck.input.collect() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = card.collectCtaLabel,
                        color = StoryWarmInk,
                        fontSize = (type * 0.031f).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            } else if (card.approachHint != null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(height * 0.145f)
                        .clip(pill)
                        .background(Gold.copy(alpha = 0.12f))
                        .border(1.dp, Gold.copy(alpha = 0.45f), pill),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = card.approachHint,
                        color = Gold,
                        fontSize = (type * 0.028f).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        } else {
            card.quote?.let { quote ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(chip)
                        .background(Gold.copy(alpha = 0.09f))
                        .border(1.dp, Gold.copy(alpha = 0.26f), chip)
                        .padding(horizontal = width * 0.026f, vertical = height * 0.018f),
                ) {
                    Text(
                        text = quote,
                        color = Color(0xFFFFE5A8),
                        fontFamily = FontFamily.Serif,
                        fontSize = (type * 0.026f).sp,
                        lineHeight = (type * 0.035f).sp,
                        maxLines = 2,
                    )
                }
            }
            card.nextQuestHint?.let { hint ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(chip)
                        .background(Cyan.copy(alpha = 0.08f))
                        .border(1.dp, Cyan.copy(alpha = 0.34f), chip)
                        .padding(horizontal = width * 0.026f, vertical = height * 0.018f),
                ) {
                    Text(
                        text = hint,
                        color = StoryParchment,
                        fontSize = (type * 0.024f).sp,
                        lineHeight = (type * 0.033f).sp,
                        maxLines = 2,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.fillMaxWidth().height(height * 0.14f),
                horizontalArrangement = Arrangement.spacedBy(width * 0.024f),
            ) {
                if (card.canReplaySolo) {
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(pill)
                            .background(if (card.soloActive) Cyan else Cyan.copy(alpha = 0.16f))
                            .border(1.dp, Cyan.copy(alpha = 0.72f), pill)
                            .spatialHoverEffect()
                            .clickable(role = Role.Button) { onReplaySolo(card.signalId) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "♪ 再次倾听独奏",
                            color = if (card.soloActive) StoryWarmInk else Cyan,
                            fontSize = (type * 0.027f).sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(pill)
                        .background(Gold)
                        .border(1.dp, Color(0xFFFFF2CA), pill)
                        .spatialHoverEffect()
                        .clickable(role = Role.Button) { deck.input.triggerBoard() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "↩ 回船继续航行",
                        color = StoryWarmInk,
                        fontSize = (type * 0.027f).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
