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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.b612.echoes.BuildConfig
import com.b612.echoes.input.UnifiedFlightInput
import com.b612.echoes.model.Body
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.Signals
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.model.StoryPhase
import com.b612.echoes.physics.Vec
import com.b612.echoes.platform.LaunchActivity
import com.b612.echoes.scene.FlightScene
import com.b612.echoes.scene.HudTelemetry
import com.b612.echoes.scene.StartupStage
import com.b612.echoes.ui.Coral
import com.b612.echoes.ui.Cyan
import com.b612.echoes.ui.FlightDeck
import com.b612.echoes.ui.Gold
import com.b612.echoes.ui.Ink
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
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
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
        deck.onToggleGuide = scene::toggleGuide
        deck.onDismissGuide = scene::dismissGuide
        deck.onSelectGestureDemo = scene::setGestureDemo
        deck.onToggleThrustOrb = scene::toggleThrustOrb
        onDispose {
            deck.refreshPanel = {}
            deck.onRecenter = {}
            deck.onDelayedRecenter = {}
            deck.onAssistTakeoff = {}
            deck.onBrakePulse = {}
            deck.onCycleSeatHeight = {}
            deck.onToggleGuide = {}
            deck.onDismissGuide = {}
            deck.onSelectGestureDemo = {}
            deck.onToggleThrustOrb = {}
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
    val promptHeight = remember(converter) { converter.lengthToDp(0.165f, LengthUnit.Meters) }
    val loadingHeight = remember(converter) { converter.lengthToDp(0.098f, LengthUnit.Meters) }
    val palmWidth = remember(converter) { converter.lengthToDp(0.54f, LengthUnit.Meters) }
    val palmHeight = remember(converter) { converter.lengthToDp(0.064f, LengthUnit.Meters) }
    val guideWidth = remember(converter) { converter.lengthToDp(0.48f, LengthUnit.Meters) }
    val guideHeight = remember(converter) { converter.lengthToDp(0.42f, LengthUnit.Meters) }

    val labelWidth = remember(converter) { converter.lengthToDp(0.34f, LengthUnit.Meters) }
    val quoteWidth = remember(converter) { converter.lengthToDp(1.2f, LengthUnit.Meters) }
    val quoteHeight = remember(converter) { converter.lengthToDp(.294f, LengthUnit.Meters) }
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
                    it == scene.beamTrigger || it == scene.orbTrigger || scene.planetBodyFor(it) != null
                },
            ) { tap ->
                val target = tap.targetEntity ?: return@detectSpatialTapGesture
                when (target) {
                    scene.beamTrigger -> input.triggerBoard()
                    scene.orbTrigger -> if (!input.thrustOrbFloating) scene.toggleThrustOrb()
                    else -> scene.planetBodyFor(target)?.let { input.selectTarget(it.id) }
                }
            }
        }
        .pointerInput(scene, converter) {
            detectSpatialDragGesture(
                context = context,
                targetedToEntity = TargetEntity.any { it == scene.orbKnobTrigger },
                onDragStart = { _, _ -> scene.onOrbSpatialDragStart() },
                onDragEnd = { _ -> scene.onOrbSpatialDragEnd() },
                onDragCancel = { _ -> scene.onOrbSpatialDragEnd() },
                onDrag = { drag ->
                    val amt = drag.dragAmount
                    if (amt.isValid() && amt.x.isFinite() && amt.y.isFinite() && amt.z.isFinite()) {
                        // PICO reports pixels with Y down. The seated rig uses metres with Y up.
                        with(converter) {
                            val dx = dpToLength(amt.x.toDp(), LengthUnit.Meters).toDouble()
                            val dy = -dpToLength(amt.y.toDp(), LengthUnit.Meters).toDouble()
                            val dz = dpToLength(amt.z.toDp(), LengthUnit.Meters).toDouble()
                            scene.onOrbSpatialDrag(Vec(dx, dy, dz))
                        }
                    }
                },
            )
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
                val sec = deck.observeHud { it.concertSeconds }
                val alpha by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (sec in 7..22) 1f else 0f,
                    animationSpec = androidx.compose.animation.core.tween(1400), label = "Finale",
                )
                val type = quoteWidth.value / 23f / LocalDensity.current.fontScale
                Box(Modifier.size(quoteWidth, quoteHeight).flightKeys(input).alpha(alpha)
                    .background(Color(0x9905101A), RoundedCornerShape(24.dp)), contentAlignment = Alignment.Center) {
                    Text(Signals.CLOSING_LINE, color = Color(0xFFFFE3AA), textAlign = TextAlign.Center,
                        fontFamily = FontFamily.Serif, fontSize = type.sp, lineHeight = (type * 1.5f).sp)
                }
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

private data class PalmState(
    val phase: GamePhase, val mode: FlightSubMode, val headlightsOn: Boolean, val primaryAvailable: Boolean,
    val canToggleAutopilot: Boolean, val canToggleLock: Boolean, val thrustOrbFloating: Boolean,
)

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
        t.journal.phase == StoryPhase.FINALE_SYMPHONY -> "星海合鸣"
        t.mode == FlightSubMode.LANDING_ASSIST -> if (hands) "降落 · 左拳下压缓降" else "降落 · Q 下降"
        t.mode.automatic -> t.mode.readout
        t.velocityMatched -> "速度已匹配"
        t.braking -> "匹配速度"
        t.journal.complete && !t.journal.playing -> if (hands) "翻左手掌 · 星海合鸣" else "N · 星海合鸣"
        t.canReceive -> if (hands) "面板 · 共鸣采集" else "H · 共鸣采集"
        t.landingAvailable -> if (hands) "点「降落模式」辅助着陆" else "L · 降落模式"
        hasLock && hands -> if (t.phase == GamePhase.COCKPIT_FLIGHT && t.canAutopilot)
            "已锁定 ${t.lockedName} · 点「自动巡航」" else "锁定 ${t.lockedName}"
        hasLock -> "LOCK ${t.lockedName}"
        t.candidateName != null -> if (hands) "点「锁定 ${t.candidateName}」" else "TAB · ${t.candidateName}"
        t.phase == GamePhase.COCKPIT_FLIGHT -> if (hands) "点「选星球」或直点星球锁定" else "FLIGHT"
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
                hands || t.handsTracked -> "左手握拳向上提起飞 · 开舱下船"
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
    t.handsPrimary && t.canBoard -> if (t.shipDirection.isNotEmpty() && t.shipMeters in 1..6)
        "${t.shipDirection} 飞船 ${t.shipMeters} m · 点光束登船"
        else "点光束登船 · 翻左手掌开菜单"
    t.canBoard && t.shipMeters > 6 -> "船底牵引光束 · 点击或按 F 登船"
    t.signalId != null && t.signalMeters != null && t.signalId !in t.journal.discovered ->
        "${t.signalHeading} 信标 ${t.signalMeters} m  ·  ${t.shipDirection} 飞船 ${t.shipMeters} m"
    t.canBoard -> "${t.shipDirection} 飞船 ${t.shipMeters} m  ·  F 登船"
    t.handsPrimary && t.shipDirection.isNotEmpty() -> "${t.shipDirection} 飞船 ${t.shipMeters} m · 点「回船登船」返回"
    t.handsPrimary -> "左手握拳前后走 · 右手握拳左右转"
    else -> "${t.shipDirection} 飞船 ${t.shipMeters} m  ·  ${if (t.settings.smoothMovement) "平滑移动" else "按住 T 选点"}"
}

internal data class PlanetPickerChip(
    val bodyId: String,
    val label: String,
    val selected: Boolean,
    val discovered: Boolean,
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
    PlanetPickerChip(
        bodyId = body.id,
        label = (if (discovered) "✓" else "") + planetShortLabel(body),
        selected = t.lockedName == body.displayName,
        discovered = discovered,
    )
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
    onTogglePicker: () -> Unit = {},
    onOpenPicker: () -> Unit = onTogglePicker,
    onClosePicker: () -> Unit = {},
): List<DockAction> = when (t.phase) {
    GamePhase.ON_FOOT_SURFACE -> listOf(
        DockAction("⟲ 左转") { it.input.triggerSnapTurn(-1) },
        DockAction("▲ 前进", tint = Cyan) { it.input.triggerStepForward() },
        DockAction("右转 ⟳") { it.input.triggerSnapTurn(1) },
        DockAction(if (t.canBoard) "✦ 乘光束登船" else "↩ 回船登船", 1.55f, Gold) { it.input.triggerBoard() },
    )
    GamePhase.LANDED_IDLE -> listOf(
        DockAction("▲ 垂直起飞", 1.8f, Gold) { it.onAssistTakeoff() },
        DockAction(if (t.thrustOrbFloating) "收推力球" else "悬浮六向球", 1.8f) { it.onToggleThrustOrb() },
        DockAction("校准坐姿", 1.5f, Cyan) { it.onRecenter() },
        DockAction("教学", 1.4f) { it.onToggleGuide() },
        DockAction("开舱下船", 2.2f) { it.input.triggerDisembark() },
    )
    GamePhase.COCKPIT_FLIGHT -> listOf(
        when {
            t.lockedName != null -> DockAction("换星球", 1.45f, Cyan) { onTogglePicker() }
            t.candidateName != null -> DockAction("锁定 ${t.candidateName}", 2.3f, Cyan) {
                onClosePicker()
                it.input.triggerLock()
            }
            else -> DockAction("选星球", 1.45f, Cyan) { onTogglePicker() }
        },
        when {
            t.landingAvailable || t.mode == FlightSubMode.LANDING_ASSIST ->
                DockAction(if (t.mode == FlightSubMode.LANDING_ASSIST) "退出降落" else "降落模式", 1.65f, Gold) {
                    onClosePicker()
                    it.input.triggerLanding()
                }
            t.mode.automatic || t.canAutopilot ->
                DockAction(if (t.mode.automatic) "停巡航" else "自动巡航", 1.65f, Gold) {
                    onClosePicker()
                    it.input.triggerAutopilot()
                }
            else -> DockAction("选目标", 1.65f, Gold) { onOpenPicker() }
        },
        DockAction("刹停稳姿", 1.65f, Coral) { it.onBrakePulse() },
        DockAction(if (t.thrustOrbFloating) "收球" else "悬浮球", 1.25f) { it.onToggleThrustOrb() },
        DockAction("校准坐姿", 1.55f, Cyan) { it.onRecenter() },
        DockAction("面板", .95f) {
            onClosePicker()
            it.input.onPanel()
        },
    )
    GamePhase.BOARDING_BEAM, GamePhase.DISEMBARKING -> emptyList()
}

// Observe only the fields that change dock actions or chips. Picker callbacks stay in the composition.
private fun dockTelemetry(t: HudTelemetry) = HudTelemetry(
    phase = t.phase, canBoard = t.canBoard, mode = t.mode, landingAvailable = t.landingAvailable,
    lockedName = t.lockedName, candidateName = t.candidateName, canAutopilot = t.canAutopilot,
    thrustOrbFloating = t.thrustOrbFloating, journal = t.journal,
)

@Composable
private fun ActionDock(deck: FlightDeck, width: Dp, height: Dp) {
    val hud = deck.observeHud(::dockTelemetry)
    val label = deck.observeHud(::boardingLabel)
    val phase = hud.phase
    var pickerOpen by remember(phase, deck.panelVisible) { mutableStateOf(false) }
    val actions = dockActions(hud,
        onTogglePicker = { pickerOpen = !pickerOpen },
        onOpenPicker = { pickerOpen = true },
        onClosePicker = { pickerOpen = false },
    )
    val type = width.value / LocalDensity.current.fontScale
    val gap = width * .009f
    val frame = RoundedCornerShape(width * .035f)
    val button = RoundedCornerShape(width * .022f)
    val actionSize = (type * if (phase == GamePhase.COCKPIT_FLIGHT) .027f else .030f).sp
    Column(
        Modifier.size(width, height).flightKeys(deck.input),
        verticalArrangement = Arrangement.Bottom,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (pickerOpen && (phase == GamePhase.COCKPIT_FLIGHT || phase == GamePhase.LANDED_IDLE)) {
            Row(
                Modifier.fillMaxWidth().height(height * .36f).clip(frame)
                    .background(Ink.copy(alpha = .88f)).border(1.dp, Cyan.copy(alpha = .42f), frame)
                    .padding(gap),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                for (chip in planetPickerChips(hud)) {
                    val tint = when {
                        chip.selected -> Ink
                        chip.discovered -> Gold
                        else -> Paper
                    }
                    Box(
                        Modifier.weight(if (chip.bodyId == Solar.rose.id) 1.3f else 1f).fillMaxHeight()
                            .clip(button).background(if (chip.selected) Cyan else Paper.copy(alpha = .09f))
                            .border(1.dp, tint.copy(alpha = .32f), button)
                            .semantics { selected = chip.selected }
                            .spatialHoverEffect()
                            .clickable(role = Role.Button) {
                                deck.input.selectTarget(chip.bodyId)
                                pickerOpen = false
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(chip.label, color = tint, fontSize = (type * .026f).sp,
                            fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(height * .04f))
        }
        Column(
            Modifier.fillMaxWidth().height(height * .58f).clip(frame)
                .background(Ink.copy(alpha = .96f)).border(1.dp, Gold.copy(alpha = .72f), frame)
                .padding(horizontal = gap, vertical = if (label.isEmpty()) height * .09f else gap),
            verticalArrangement = Arrangement.spacedBy(gap),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (label.isNotEmpty()) {
                Text(label, color = Gold, fontSize = (type * .032f).sp, lineHeight = (type * .041f).sp,
                    fontWeight = FontWeight.Bold, maxLines = 1)
            }
            Row(Modifier.fillMaxWidth().weight(1f)) {
                for (action in actions) {
                    Box(
                        Modifier.weight(action.weight).fillMaxHeight().padding(horizontal = gap / 2)
                            .clip(button).background(action.tint)
                            .spatialHoverEffect(enabled = action.enabled)
                            .clickable(enabled = action.enabled, role = Role.Button) { action.activate(deck) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(action.label, color = Ink, fontSize = actionSize, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun PalmMicroMenu(deck: FlightDeck, width: Dp, height: Dp) {
    val input = deck.input
    val t = deck.observeHud {
        PalmState(it.phase, it.mode, it.headlightsOn, it.primaryAvailable,
            it.canToggleAutopilot, it.canToggleLock, it.thrustOrbFloating)
    }
    val inCockpit = t.phase == GamePhase.LANDED_IDLE || t.phase == GamePhase.COCKPIT_FLIGHT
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
        val gold = Color(0xFFFFC85A)
        val cyan = Color(0xFF5EE7EE)
        when (t.phase) {
            GamePhase.ON_FOOT_SURFACE -> PalmChip("登船", type, gold, t.primaryAvailable, input::triggerBoard)
            GamePhase.LANDED_IDLE -> PalmChip("下船", type, gold, onClick = input::triggerDisembark)
            GamePhase.COCKPIT_FLIGHT -> PalmChip(
                if (t.mode == FlightSubMode.LANDING_ASSIST) "退出降落" else "降落模式",
                type, gold, t.primaryAvailable, input::triggerLanding,
            )
            GamePhase.BOARDING_BEAM, GamePhase.DISEMBARKING -> Unit
        }
        when {
            t.canToggleAutopilot -> PalmChip(if (t.mode.automatic) "停巡航" else "巡航", type, cyan,
                onClick = input::triggerAutopilot)
            t.canToggleLock -> PalmChip("锁定", type, cyan, onClick = input::triggerLock)
            inCockpit -> PalmChip(if (t.headlightsOn) "关灯" else "大灯", type, cyan,
                onClick = input::triggerToggleHeadlights)
        }
        if (inCockpit) {
            PalmChip(if (t.thrustOrbFloating) "收推力球" else "悬浮球", type,
                if (t.thrustOrbFloating) gold else cyan) { deck.onToggleThrustOrb() }
        }
        PalmChip("校准坐姿", type, Color(0xFFD8E4F0)) { deck.onDelayedRecenter() }
        PalmChip("手势", type, gold) { deck.onToggleGuide() }
        PalmChip("面板", type, cyan) { input.onPanel() }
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
