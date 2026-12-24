package com.b612.echoes.scene

import android.content.Context
import android.util.Log
import androidx.compose.ui.semantics.CustomAccessibilityAction
import com.b612.echoes.BuildConfig
import com.b612.echoes.audio.CockpitAudio
import com.b612.echoes.audio.SpatialSymphonyEngine
import com.b612.echoes.content.gestureGuidePage
import com.b612.echoes.content.gestureGuideTrack
import com.b612.echoes.model.Body
import com.b612.echoes.model.Journal
import com.b612.echoes.model.Signals
import com.b612.echoes.model.StoryPhase
import com.b612.echoes.platform.ProgressStore
import com.b612.echoes.platform.SavedProgress
import com.b612.echoes.input.FlightInputState
import com.b612.echoes.input.FlightDemonstration
import com.b612.echoes.input.HandGestureOutput
import com.b612.echoes.input.HandPoseSample
import com.b612.echoes.input.HandTrackingFrame
import com.b612.echoes.input.UnifiedFlightInput
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.physics.AutopilotController
import com.b612.echoes.model.GameState
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.model.ExplorationSettings
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.FlightSimulation
import com.b612.echoes.physics.LandingController
import com.b612.echoes.physics.PlayerSurfaceLocomotion
import com.b612.echoes.physics.SeatedOriginCalibrator
import com.b612.echoes.physics.SurfaceAtlas
import com.b612.echoes.physics.ShipFlightPhysics
import com.b612.echoes.physics.TargetLock
import com.b612.echoes.physics.Vec
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.AccessibilityComponent
import com.pico.spatial.core.ecs.AnchorComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.EnvironmentLightingSettingsComponent
import com.pico.spatial.core.ecs.anchor.AnchorTarget
import com.pico.spatial.core.ecs.event.SceneEvents
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandAim
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPinch
import com.pico.spatial.tracking.hand.HandPose
import com.pico.spatial.tracking.hand.HandTrackingData
import com.pico.spatial.tracking.hmd.HMDPose
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.ui.foundation.content.clearAccessibilityActions
import com.pico.spatial.ui.foundation.content.setAccessibilityActions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

private const val HAND_TIMEOUT_NS = 200_000_000L
internal const val TAKEOFF_ASSIST_LIFT = 0.62
internal const val TAKEOFF_ASSIST_SECONDS = 1.4
internal const val BRAKE_PULSE_SECONDS = 2.2
private val IDENTITY = Attitude()
private val COMPASS = arrayOf("↑", "↗", "→", "↘", "↓", "↙", "←", "↖")

internal enum class StartupStage(val label: String) {
    TERRAIN("正在读取地表与航行进度"),
    WORLDS("正在载入星系"),
    SHIP("正在准备沙漠号"),
    AUDIO("正在准备空间音频"),
    FAILED("载入失败 · 点击重试"),
}

/** Manual targeting uses the same precision and visibility rules as Tab. Keep secrets unnamed. */
internal fun GameState.pilotCandidate(panelVisible: Boolean): TargetLock? =
    if (phase == GamePhase.COCKPIT_FLIGHT) AutopilotController.candidate(this, manual = panelVisible) else null

internal val TargetLock.previewName: String? get() = orbit.body.takeIf { it.lockable }?.displayName

/** Lightweight UI telemetry pushed at ~8 Hz to the slim angled OLED binnacle & contextual prompts. */
data class HudTelemetry(
    val phase: GamePhase = GamePhase.ON_FOOT_SURFACE,
    val speedMetersPerSec: Int = 0,
    val altitudeMeters: Int = 0,
    val rollMode: Boolean = false,
    val headlightsOn: Boolean = false,
    val braking: Boolean = false,
    val velocityMatched: Boolean = false,
    val handsTracked: Boolean = false,
    val lockedName: String? = null,
    val lockedDistanceMeters: Int = 0,
    val lockedRadialSpeed: Double = 0.0,
    val drift: Vec = Vec.ZERO,
    val mode: FlightSubMode = FlightSubMode.MANUAL,
    val notice: String? = null,
    val candidateName: String? = null,
    val canAutopilot: Boolean = false,
    val alignment: Double = 0.0,
    val brakeMeters: Int = 0,
    val relativeSpeed: Double = 0.0,
    val manualLockAvailable: Boolean = false,
    val settings: ExplorationSettings = ExplorationSettings(),
    val landingAvailable: Boolean = false,
    val surfaceName: String? = null,
    val shipMeters: Int = 0,
    val shipDirection: String = "",
    val canBoard: Boolean = false,
    val descentRate: Double = 0.0,
    val journal: Journal = Journal(),
    val recentTitle: String? = null,
    val signalId: String? = null,
    val signalMeters: Int? = null,
    val signalHeading: String = "",
    val canReceive: Boolean = false,
    val demo: Boolean = false,
    val concertSeconds: Int = 0,
    val seatHeightStep: Int = 0,
    val guideVisible: Boolean = false,
    val guideDismissed: Boolean = false,
    val handsPrimary: Boolean = false,
    val thrustOrbFloating: Boolean = false,
    val activeGestureDemo: GestureDemoMode = GestureDemoMode.SURFACE_TELEPORT,
    val recentering: Boolean = false,
) {
    val canToggleLock get() = phase == GamePhase.COCKPIT_FLIGHT &&
        (lockedName != null || candidateName != null || manualLockAvailable)
    val canToggleAutopilot get() = phase == GamePhase.COCKPIT_FLIGHT && (canAutopilot || mode.automatic)
    /** The same command is exposed by the palm and the left instrument window. */
    val primaryAvailable get() = when (phase) {
        GamePhase.ON_FOOT_SURFACE -> canBoard
        GamePhase.LANDED_IDLE -> true
        GamePhase.COCKPIT_FLIGHT -> landingAvailable || mode == FlightSubMode.LANDING_ASSIST
        GamePhase.BOARDING_BEAM, GamePhase.DISEMBARKING -> false
    }
}

/** Keep the world-space seat fixed even if the ONCE anchor resolves after the first HMD frame. */
private class SeatedRig(private val anchorRoot: Entity, private val calibration: SeatedOriginCalibrator) {
    val seatedOrigin = anchorRoot.node("SeatedOrigin")
    private var lastAnchorPos: Vec? = null
    private var lastAnchorQuat: Attitude? = null

    fun sync(force: Boolean = false, head: HMDPose? = null) {
        val rig = calibration.currentPose
        if (rig == null) {
            if (force) {
                val y = SeatedOriginCalibrator.originYOffsetMeters(calibration.seatHeightStep)
                seatedOrigin.pose.position = Vector3(0f, y.toFloat(), 0f)
                seatedOrigin.pose.quaternion = IDENTITY.quat()
            }
            return
        }
        val anchor = anchorRoot.pose
        if (lastAnchorPos == null && head != null &&
            anchor.position == Vector3.ZERO && anchor.quaternion.attitude() == IDENTITY
        ) {
            // On PICO 6.3 the native ONCE anchor can already render at eye level while
            // its ECS transform is still identity. Seed both axes from the same sample
            // before converting the seat, or the HMD height gets applied twice.
            val pos = anchorRoot.convertPositionFrom(head.position, null)
            val rot = anchorRoot.convertRotationFrom(head.rotation, null)
            anchor.position = pos
            anchor.quaternion = rot
        }
        // Snapshot values rather than retaining mutable SDK transform objects.
        val position = anchor.position.vec()
        val rotation = anchor.quaternion.attitude()
        if (!force && position == lastAnchorPos && rotation == lastAnchorQuat) return
        seatedOrigin.pose.position = anchorRoot.convertPositionFrom(rig.worldPosition.vector(), null)
        seatedOrigin.pose.quaternion = anchorRoot.convertRotationFrom(rig.worldRotation.quat(), null)
        lastAnchorPos = position
        lastAnchorQuat = rotation
    }
}

/**
 * Owns the SeatedOrigin ECS hierarchy, rebuilt Sahara.glb ship + detached Harbor, all 8 PBR worlds,
 * PICO hand-tracking frame conversion, audio cues, and accessibility actions.
 */
internal class FlightScene(
    private val input: UnifiedFlightInput,
    private val demoMode: String? = null,
    private val keyboardOnly: Boolean = true,
    private val radarVisible: () -> Boolean,
    private val onTelemetry: (HudTelemetry) -> Unit = {},
) {
    private var holdBoardingPreview = demoMode == "boarding"
    private val demonstration = when (demoMode) {
        "journey", "reel" -> FlightDemonstration(waitForPilot = demoMode == "reel")
        else -> null
    }
    private var simulation = FlightSimulation()
    private val calibration = SeatedOriginCalibrator()
    private var explorationHeightStep = 0
    private var guideVisible = false
    private var surfaceGuideDismissed = false
    private var flightGuideDismissed = false
    private var activeGestureDemo = GestureDemoMode.SURFACE_TELEPORT
    private var manualGestureDemo = false
    private var lastGuideTrack: GestureGuideTrack? = null
    private var lastGuidePage = -1
    private var demoStartedAt = 0.0
    private var releaseHandAnchors = false

    private fun createSimulation(atlas: SurfaceAtlas, progress: SavedProgress): FlightSimulation {
        val saved = progress.restore(ShipFlightPhysics.onPier().copy(terrain = atlas))
        val initial = when (demoMode) {
            "journey", "reel" -> ShipFlightPhysics.onPier()
            "landing" -> LandingController.approach(Solar.rose, atlas)
            "berth", "sun_station" -> LandingController.approach(Solar.station, atlas)
            "boarding" -> ShipFlightPhysics.boardingMidway()
            "cockpit", "tour" -> ShipFlightPhysics.onPad()
            "autopilot" -> ShipFlightPhysics.autopilotDemo()
            "rose" -> ShipFlightPhysics.approachingRose()
            "twilight" -> ShipFlightPhysics.approachingBody(Solar.twilight, 38.0)
            "ring" -> ShipFlightPhysics.approachingBody(Solar.ring, 88.0)
            "well" -> ShipFlightPhysics.approachingBody(Solar.well, 92.0)
            "ridge" -> ShipFlightPhysics.approachingBody(Solar.ridge, 112.0)
            "station" -> ShipFlightPhysics.approachingBody(Solar.station, 28.0)
            "shadow" -> ShipFlightPhysics.approachingBody(Solar.shadow, 36.0)
            "finale" -> ShipFlightPhysics.approachingBody(Solar.sun, 56.0).copy(
                journal = Journal(Signals.primary.map { it.id }.toSet()))
            else -> null
        }
        input.demoShortcuts = initial != null
        return if (initial == null) FlightSimulation(saved)
            else FlightSimulation(initial.copy(terrain = atlas, demo = true), resumeState = saved)
    }

    private val verbose = BuildConfig.ENABLE_DEMO_EXTRAS || demoMode != null
    private class LiveScene(
        val ship: CockpitBuilder, val exterior: SolarSystemScene,
        val audio: CockpitAudio, val music: SpatialSymphonyEngine,
        val rig: SeatedRig, val cleanup: SceneCleanup,
    )
    private data class Hands(val data: HandTrackingData, val receivedNanos: Long)

    private var generation = 0L
    private var opening: Job? = null
    private var live: LiveScene? = null
    private var loading: SceneCleanup? = null
    private lateinit var progressStore: ProgressStore
    @Volatile private var latestRawHands: Hands? = null
    @Volatile private var latestRawHmd: HMDTrackingData? = null
    private var lastTelemetry = HudTelemetry(phase = simulation.state.phase)
    private var lastControl = FlightInputState()
    private var running = false

    val beamTrigger: Entity? get() = live?.ship?.beamTrigger
    val orbTrigger: Entity? get() = live?.ship?.orbTrigger
    val orbKnobTrigger: Entity? get() = live?.ship?.orbKnobTrigger

    fun planetBodyFor(entity: Entity?): Body? = live?.exterior?.planetBodyFor(entity)

    fun onOrbSpatialDragStart() = input.beginSpatialOrbDrag()

    fun onOrbSpatialDrag(worldDelta: Vec) {
        // A displacement needs only the inverse seat rotation, never the origin translation.
        input.addSpatialOrbDrag(calibration.currentPose?.worldRotation?.inverse()?.rotate(worldDelta) ?: worldDelta)
    }

    fun onOrbSpatialDragEnd() = input.endSpatialOrbDrag()

    fun toggleThrustOrb() {
        val phase = simulation.state.phase
        if (phase != GamePhase.LANDED_IDLE && phase != GamePhase.COCKPIT_FLIGHT) return
        input.toggleThrustOrb()
        refreshHud()
    }

    fun setGestureDemo(mode: GestureDemoMode) {
        activeGestureDemo = mode
        manualGestureDemo = true
        demoStartedAt = simulation.state.time
        refreshHud()
    }

    fun onHandData(data: HandTrackingData) {
        latestRawHands = Hands(data, System.nanoTime())
    }

    fun onHmdData(data: HMDTrackingData) {
        val head = data.hmdPose
        latestRawHmd = data.takeIf {
            SeatedOriginCalibrator.isValidHmdPose(head.position.vec(), head.rotation.attitude())
        }
    }

    fun recenterSeatedOrigin() {
        calibration.requestRecenter()
        refreshHud()
    }

    fun scheduleSeatedRecenter() {
        calibration.scheduleRecenter(1.2)
        refreshHud()
    }

    fun assistTakeoff() {
        if (simulation.state.phase == GamePhase.LANDED_IDLE) {
            input.actuate(FlightInputState(lift = TAKEOFF_ASSIST_LIFT), TAKEOFF_ASSIST_SECONDS)
        }
    }

    fun brakePulse() {
        if (simulation.state.phase == GamePhase.COCKPIT_FLIGHT) {
            input.actuate(FlightInputState(brake = true), BRAKE_PULSE_SECONDS)
        }
    }

    fun cycleSeatHeight() {
        val session = live ?: return
        calibration.setHeightStep(SeatedOriginCalibrator.cycleHeightStep(calibration.seatHeightStep))
        session.rig.sync(force = true)
        releaseHandAnchors = true
        if (!simulation.state.demo) explorationHeightStep = calibration.seatHeightStep
        saveProgress()
        refreshHud()
    }

    fun toggleGuide() {
        if (live == null) return
        if (guideVisible) dismissGuide() else {
            val track = GestureGuideTrack.forPhase(simulation.state.phase)
            guideVisible = true
            manualGestureDemo = false
            lastGuideTrack = null
            lastGuidePage = -1
            activeGestureDemo = GestureDemoMode.defaultFor(track, 0)
            demoStartedAt = simulation.state.time
            refreshHud()
        }
    }

    fun dismissGuide() {
        if (live == null) return
        guideVisible = false
        if (!simulation.state.demo) {
            val track = GestureGuideTrack.forPhase(simulation.state.phase)
            val changed = when (track) {
                GestureGuideTrack.SURFACE -> !surfaceGuideDismissed.also { surfaceGuideDismissed = true }
                GestureGuideTrack.FLIGHT -> !flightGuideDismissed.also { flightGuideDismissed = true }
            }
            if (changed) saveProgress()
        }
        refreshHud()
    }

    private fun saveProgress() {
        progressStore.save(
            simulation.state, calibration.seatHeightStep, surfaceGuideDismissed, flightGuideDismissed,
        )
    }

    fun pause() {
        running = false
        latestRawHands = null
        latestRawHmd = null
        input.reset()
        live?.audio?.pause()
        live?.music?.pause()
    }

    fun resume() {
        running = true
        live?.audio?.resume()
        live?.music?.resume()
    }

    /** Sync both sides of a window transition even when the simulation is paused. */
    fun refreshPanel() = refreshHud()

    private fun refreshHud() {
        val ship = live?.ship ?: return
        val state = simulation.state
        publishTelemetry(ship, state, lastControl, input.lastHandOutput, AutopilotController.locked(state),
            Signals.reading(state))
    }

    private suspend fun ensureCurrent(token: Long) {
        currentCoroutineContext().ensureActive()
        if (token != generation) throw CancellationException("Superseded flight scene")
    }

    suspend fun open(
        context: Context,
        content: SpatialViewContent,
        loadingPanel: Entity?,
        oledPanel: Entity?,
        promptPanel: Entity?,
        palmPanel: Entity?,
        guidePanel: Entity?,
        targetLabel: Entity?,
        closingLine: Entity?,
        progress: (StartupStage) -> Unit,
    ): Boolean = withContext(Dispatchers.Main.immediate) {
        val token = ++generation
        val previous = opening
        val job = currentCoroutineContext().job
        opening = job
        previous?.cancel()
        val cleanup = SceneCleanup()
        val indicator = SceneCleanup()
        var committed = false
        var failed = false
        val start = System.nanoTime()
        val appContext = context.applicationContext
        try {
            previous?.join()
            ensureCurrent(token)
            releaseLive()
            loading?.close()
            loading = indicator
            progress(StartupStage.TERRAIN)
            val pendingPanels = SceneCleanup()
            if (loadingPanel != null) {
                // This small camera-relative prompt stays outside the disabled world, including on failure.
                val anchor = Entity()
                indicator.onClose { anchor.destroy(true) }
                anchor.components.set(AnchorComponent(AnchorTarget.createCameraTarget(), AnchorComponent.TrackingMode.ONCE))
                anchor.attachPanel(loadingPanel, indicator)
                loadingPanel.pose.position = Vector3(0f, -.09f, -1.35f)
                // Start the Compose surfaces while the ship loads. PICO 6.3 skips
                // surface creation for panels first mounted under a disabled root.
                val pending = anchor.node("PendingPanels", Vec(0.0, 0.0, 2.0))
                pending.pose.scaleVector = Vector3(.0001f)
                indicator.onClose(pendingPanels::close)
                for (panel in listOfNotNull(oledPanel, promptPanel, guidePanel, palmPanel, targetLabel, closingLine)) {
                    pending.attachPanel(panel, pendingPanels)
                }
                content.addEntity(anchor)
                indicator.onClose { content.removeEntity(anchor) }
            }
            if (simulation.state.terrain === SurfaceAtlas.SPHERES) {
                val (atlas, store, saved) = withContext(Dispatchers.IO) {
                    val atlas = SurfaceAtlas.read(appContext.assets.open("worlds/surfaces.bin"))
                    val store = ProgressStore(appContext)
                    Triple(atlas, store, store.load())
                }
                ensureCurrent(token)
                progressStore = store
                simulation = createSimulation(atlas, saved)
                explorationHeightStep = saved.seatHeightStep
                calibration.setHeightStep(explorationHeightStep)
                surfaceGuideDismissed = saved.surfaceGuideDismissed
                flightGuideDismissed = saved.flightGuideDismissed
                val initialTrack = GestureGuideTrack.forPhase(simulation.state.phase)
                val initialDismissed = if (initialTrack == GestureGuideTrack.FLIGHT) {
                    flightGuideDismissed
                } else surfaceGuideDismissed
                guideVisible = demoMode == null && !simulation.state.demo && !initialDismissed
                activeGestureDemo = GestureDemoMode.defaultFor(initialTrack, 0)
            }
            val terrainReady = System.nanoTime()
            val audio = CockpitAudio(appContext)
            cleanup.onClose(audio::close)
            val anchorRoot = Entity()
            cleanup.onClose { anchorRoot.destroy(true) }
            var attached = false
            cleanup.onClose { if (attached) content.removeEntity(anchorRoot) }
            anchorRoot.enabled = false
            anchorRoot.setName("SeatAnchor")
            anchorRoot.components.set(AnchorComponent(AnchorTarget.createCameraTarget(), AnchorComponent.TrackingMode.ONCE))
            val envLighting = EnvironmentLightingSettingsComponent(SpaceLighting.targetIblScale(simulation.state))
            anchorRoot.components.set(envLighting)
            val rig = SeatedRig(anchorRoot, calibration)
            val seatedOrigin = rig.seatedOrigin

            progress(StartupStage.WORLDS)
            val symphony = SpatialSymphonyEngine()
            cleanup.onClose(symphony::close)
            pendingPanels.close()
            val exterior = SolarSystemScene(seatedOrigin, targetLabel, closingLine, envLighting)
            cleanup.onClose(exterior::close)
            val ship = CockpitBuilder(seatedOrigin)
            cleanup.onClose(ship::close)
            val shipStatus = seatedOrigin.node("ShipConsole")
            val (worldsReady, shipReady, preloadNanos) = coroutineScope {
                // The child owns the IO until this scope has joined it, including on rollback.
                val audioPreload = async {
                    val began = System.nanoTime()
                    symphony.preload(appContext)
                    System.nanoTime() - began
                }
                try {
                    exterior.build(verbose, mixedReality = simulation.state.settings.mixedReality)
                    ensureCurrent(token)
                    val worldsReady = System.nanoTime()
                    progress(StartupStage.SHIP)
                    ship.build(
                        oledPanel, promptPanel, palmPanel, guidePanel, exterior.homePadAnchor, verbose,
                        registerSpaceIblReceivers = exterior::registerSpaceIblReceivers,
                    )
                    ensureCurrent(token)
                    val shipReady = System.nanoTime()
                    progress(StartupStage.AUDIO)
                    content.addEntity(anchorRoot)
                    attached = true
                    Triple(worldsReady, shipReady, audioPreload.await())
                } finally {
                    audioPreload.cancel()
                }
            }
            ensureCurrent(token)
            val resourcesReady = System.nanoTime()
            symphony.open(appContext, seatedOrigin)
            ensureCurrent(token)
            val prepared = System.nanoTime()
            cleanup.onClose { content.clearAccessibilityActions(ship.beamTrigger) }
            cleanup.onClose { content.clearAccessibilityActions(ship.orbTrigger) }
            cleanup.onClose { content.clearAccessibilityActions(shipStatus) }
            configureAccessibility(content, ship, shipStatus)
            val state = simulation.state
            val initialLock = AutopilotController.locked(state)
            val reading = Signals.reading(state)
            val emptyHands = HandGestureOutput()
            lastControl = FlightInputState()
            val head = latestRawHmd?.hmdPose
            if (head != null) calibration.onHmdSample(head.position.vec(), head.rotation.attitude())
            rig.sync(force = true, head = head)
            exterior.draw(state, initialLock, reading)
            ship.draw(state, lastControl, emptyHands, lighting = exterior.lighting,
                activeGestureDemo = activeGestureDemo, demoElapsedSeconds = (state.time - demoStartedAt).coerceAtLeast(0.0))
            publishTelemetry(ship, state, lastControl, emptyHands, initialLock, reading, force = true)
            if (verbose && holdBoardingPreview) {
                Log.i("B612", "BOARDING_BEAM preview held at ${state.player.localPosition}")
            }
            val session = LiveScene(ship, exterior, audio, symphony, rig, cleanup)
            val updates = startUpdates(token, session, content, shipStatus)
            cleanup.onClose { updates.cancel() }
            ensureCurrent(token)
            if (!running) {
                audio.pause()
                symphony.pause()
            }
            anchorRoot.enabled = true
            indicator.close()
            loading = null
            live = session
            committed = true
            val ready = System.nanoTime()
            fun ms(nanos: Long) = nanos / 1_000_000L
            Log.i("B612", "Flight ready (ms) terrain+save=${ms(terrainReady - start)} " +
                "worlds=${ms(worldsReady - terrainReady)} ship=${ms(shipReady - worldsReady)} " +
                "preload(overlap)=${ms(preloadNanos)} await=${ms(resourcesReady - shipReady)} " +
                "prepare=${ms(prepared - resourcesReady)} firstDraw=${ms(ready - prepared)} total=${ms(ready - start)}")
            if (verbose) Log.i("B612", "Sahara flight scene attached (demoMode=$demoMode)")
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            ensureCurrent(token)
            Log.e("B612", "Flight scene initialization failed", failure)
            failed = true
            progress(StartupStage.FAILED)
            false
        } finally {
            if (opening === job) opening = null
            if (!committed) {
                try {
                    cleanup.close()
                } finally {
                    // A failed attempt keeps only the retry prompt until retry or disposal.
                    if (!failed || token != generation) {
                        indicator.close()
                        if (loading === indicator) loading = null
                    }
                }
            }
        }
    }

    private fun startUpdates(
        token: Long, session: LiveScene, content: SpatialViewContent, shipStatus: Entity,
    ): Cancellable {
        val ship = session.ship
        val exterior = session.exterior
        val audio = session.audio
        val music = session.music
        val seatedOrigin = session.rig.seatedOrigin
        var lastAccessible: HudTelemetry? = null
        var reportAt = 0.0
        var hudAt = 0.0
        var frames = 0
        var seconds = 0.0
        return content.subscribe(SceneEvents.Update::class.java) { event ->
            if (!running || generation != token || live !== session) return@subscribe
            val frameTime = event.deltaTime.toDouble()
            if (!frameTime.isFinite() || frameTime <= 0.0) return@subscribe
            val dt = frameTime.coerceAtMost(.1)
            val prev = simulation.state
            calibration.tickCountdown(dt)
            // Provider callbacks run off-main. Read each published sample once for this whole frame.
            val head = latestRawHmd?.hmdPose
            val recalibrated = head != null &&
                calibration.onHmdSample(head.position.vec(), head.rotation.attitude()) != null
            session.rig.sync(force = recalibrated, head = head)
            // Release anchors captured in the previous coordinate system before sampling again.
            val blocked = input.panelVisible || releaseHandAnchors || recalibrated
            releaseHandAnchors = false
            val hands = if (blocked) null else latestRawHands?.takeIf {
                (it.data.left != null || it.data.right != null) &&
                    System.nanoTime() - it.receivedNanos <= HAND_TIMEOUT_NS
            }
            val handRotation = if (hands != null && head != null) {
                seatedOrigin.convertRotationFrom(head.rotation, null).attitude()
            } else null
            val handForward = handRotation?.rotate(Vec.FORWARD)
            val handPosition = if (hands != null && head != null) {
                seatedOrigin.convertPositionFrom(head.position, null).vec()
            } else null
            input.handsChanged(hands?.let {
                convertHands(seatedOrigin, it, handPosition ?: Vec.ZERO, handForward ?: Vec.FORWARD)
            })
            val manual = input.sample(dt, prev.phase, prev.player.localPosition, prev.player.localYaw,
                prev.player.surfaceBasis, prev.settings.smoothMovement,
                landingAssist = prev.systems.mode == FlightSubMode.LANDING_ASSIST)
            val control = demonstration?.next(prev, manual) ?: manual
            if (holdBoardingPreview) {
                if (!control.interact && !control.returnToPad && control.visit == null) return@subscribe
                holdBoardingPreview = false
            }
            lastControl = control
            val handOut = input.lastHandOutput
            val state = simulation.advance(dt, control)
            if (state.time < prev.time) demoStartedAt = state.time
            if (prev.demo != state.demo || (state.demo && control.visit != null)) {
                guideVisible = false
                if (!state.demo) {
                    calibration.setHeightStep(explorationHeightStep)
                    session.rig.sync(force = true)
                    releaseHandAnchors = true
                }
            } else if (prev.phase != state.phase && !state.demo) {
                val enteredCockpit = (state.phase == GamePhase.LANDED_IDLE || state.phase == GamePhase.COCKPIT_FLIGHT) &&
                    prev.phase != GamePhase.LANDED_IDLE && prev.phase != GamePhase.COCKPIT_FLIGHT
                val enteredSurface = state.phase == GamePhase.ON_FOOT_SURFACE && prev.phase != GamePhase.ON_FOOT_SURFACE
                if (enteredCockpit) {
                    // Show the dedicated Flight Tutorial only after boarding into the cockpit.
                    guideVisible = !flightGuideDismissed
                    manualGestureDemo = false
                    lastGuideTrack = null
                    lastGuidePage = -1
                    activeGestureDemo = GestureDemoMode.LEFT_THROTTLE
                    demoStartedAt = state.time
                } else if (enteredSurface) {
                    guideVisible = !surfaceGuideDismissed
                    manualGestureDemo = false
                    lastGuideTrack = null
                    lastGuidePage = -1
                    activeGestureDemo = GestureDemoMode.SURFACE_TELEPORT
                    demoStartedAt = state.time
                }
            }
            val lock = AutopilotController.locked(state)
            val reading = Signals.reading(state)
            exterior.draw(state, lock, reading, dt)
            val blinking = state.time - state.player.blinkStart <= PlayerSurfaceLocomotion.BLINK_SECONDS
            val walking = state.phase == GamePhase.ON_FOOT_SURFACE
            val headRotation = handRotation ?: if (head != null && (walking || blinking)) {
                seatedOrigin.convertRotationFrom(head.rotation, null).attitude()
            } else IDENTITY
            val headPosition = handPosition ?: if (head != null && blinking) {
                seatedOrigin.convertPositionFrom(head.position, null).vec()
            } else Vec.ZERO
            ship.draw(state, control, handOut, headPosition, headRotation, exterior.lighting,
                activeGestureDemo = activeGestureDemo, demoElapsedSeconds = (state.time - demoStartedAt).coerceAtLeast(0.0))
            if (state.systems.impactTime > prev.systems.impactTime) audio.touchdown(state.systems.impactSpeed)
            if (prev.journal !== state.journal || prev.settings != state.settings || prev.demo != state.demo) {
                if (state.journal.discovered.size > prev.journal.discovered.size && prev.demo == state.demo) audio.chime()
                saveProgress()
                input.demoShortcuts = state.demo
                if (verbose) Log.i("B612", "Journal count=${state.journal.count}/6 ids=${state.journal.discovered} " +
                    "phase=${state.journal.phase} MR=${state.settings.mixedReality} demo=${state.demo} t=${state.time}")
            }
            if (state.journal.phase == StoryPhase.FINALE_SYMPHONY) input.auditionId = null
            val listening = if (walking) handForward ?: headRotation.rotate(Vec.FORWARD) else Vec.FORWARD
            music.update(state, listening, dt, if (input.panelVisible) input.auditionId else null)
            audio.gesture(handOut.leftTether.active || handOut.joystick.active ||
                handOut.thrustOrb.grabbed || handOut.palmMenu.visible)
            audio.update(state.phase, state.player.hatchOpen, state.systems.thrust.length,
                state.systems.braking, state.systems.velocityMatched)

            val changed = prev.demo != state.demo || state.time < prev.time ||
                (calibration.recenterCountdownSeconds > 0.0) != lastTelemetry.recentering ||
                handOut.thrustOrb.floating != lastTelemetry.thrustOrbFloating ||
                prev.phase != state.phase || prev.systems.mode != state.systems.mode ||
                prev.systems.lockedBodyId != state.systems.lockedBodyId || prev.settings != state.settings ||
                state.journal !== prev.journal ||
                prev.player.blinkStart != state.player.blinkStart || prev.systems.impactTime != state.systems.impactTime
            if (state.time >= hudAt || changed) {
                publishTelemetry(ship, state, control, handOut, lock, reading)
                hudAt = state.time + 0.12
                val hud = lastTelemetry
                val last = lastAccessible
                if (last?.thrustOrbFloating != hud.thrustOrbFloating) {
                    ship.orbTrigger.components.get<AccessibilityComponent>()?.value =
                        if (hud.thrustOrbFloating) "已浮出" else "已收回"
                }
                if (last == null || last.phase != hud.phase || last.mode != hud.mode ||
                    last.thrustOrbFloating != hud.thrustOrbFloating ||
                    last.lockedName != hud.lockedName || last.speedMetersPerSec != hud.speedMetersPerSec ||
                    last.altitudeMeters != hud.altitudeMeters
                ) {
                    shipStatus.components.get<AccessibilityComponent>()?.value =
                        "${phaseLabel(hud.phase)} ${hud.mode.readout} ${hud.lockedName.orEmpty()} " +
                            "速率 ${hud.speedMetersPerSec} m/s 高度 ${hud.altitudeMeters} m"
                    lastAccessible = hud
                }
            }
            if (!verbose) return@subscribe
            frames++
            seconds += frameTime
            if ((state.time >= reportAt || changed) && seconds > 0) {
                val up = state.ship.orientation.rotate(Vec.UP)
                val forward = state.ship.orientation.rotate(Vec.FORWARD)
                val speed = state.ship.velocity.length
                val altitude = state.bodies.minOf { (it.center - state.ship.position).length - it.body.radius }
                val mode = if (control.rollMode) "滚转" else "偏航"
                Log.i(
                    "B612",
                    String.format(
                        Locale.ROOT,
                        "%s t=%.1f speed=%.2f alt=%.2f pos=(%.2f,%.2f,%.2f) hatch=%.2f lift=%.2f fore=%.2f roll=%.2f hands=%b updates/s=%.1f upX=%.2f fwdX=%.2f mode=%s",
                        state.phase,
                        state.time,
                        speed,
                        altitude,
                        state.player.localPosition.x,
                        state.player.localPosition.y,
                        state.player.localPosition.z,
                        state.player.hatchOpen,
                        control.lift,
                        control.forward,
                        control.roll,
                        handOut.trackingActive,
                        frames / seconds,
                        up.x,
                        forward.x,
                        "$mode ${state.systems.mode} target=${lock?.orbit?.body?.id} " +
                            "dist=${lock?.surfaceDistance} rel=${lock?.relativeVelocity?.length} " +
                            "landed=${state.landedBodyId} impact=${state.systems.impactSpeed} " +
                            "jump=${state.player.jumpHeight} smooth=${state.settings.smoothMovement} " +
                            "blink=${state.player.blinkStart}",
                    )
                )
                frames = 0
                seconds = 0.0
                reportAt = state.time + 1.0
            }
        }
    }

    private fun publishTelemetry(
        ship: CockpitBuilder,
        state: GameState,
        control: FlightInputState,
        handOut: HandGestureOutput,
        lock: TargetLock?,
        signal: Signals.Reading?,
        force: Boolean = false,
    ) {
        val speed = state.ship.velocity.length.roundToInt()
        val panel = input.panelVisible
        val walking = state.phase == GamePhase.ON_FOOT_SURFACE
        val transitioning = state.phase == GamePhase.BOARDING_BEAM || state.phase == GamePhase.DISEMBARKING
        val currentTrack = GestureGuideTrack.forPhase(state.phase)
        val currentDismissed = if (currentTrack == GestureGuideTrack.FLIGHT) {
            flightGuideDismissed
        } else surfaceGuideDismissed
        // Keep the user's choice for the Settings toggle, never layer text behind the window or hatch glide.
        ship.setStageHints(
            showPrompt = !panel && !transitioning,
            showGuide = guideVisible && !panel && !transitioning,
        )
        val flying = state.phase == GamePhase.COCKPIT_FLIGHT
        val candidate = if (lock == null) state.pilotCandidate(panel) else null
        val site = if (flying) LandingController.nearby(state) else null
        val relative = if (walking) state.player.localOrientation.inverse()
            .rotate(ShipFlightPhysics.BOARDING_RING - state.player.localPosition) else null
        val signalDirection = if (walking && signal != null) {
            state.eyeWorldOrientation.inverse().rotate(signal.toLandmark)
        } else null
        var next = HudTelemetry(
            seatHeightStep = calibration.seatHeightStep,
            recentering = calibration.recenterCountdownSeconds > 0.0,
            guideVisible = guideVisible && !transitioning,
            guideDismissed = currentDismissed,
            activeGestureDemo = activeGestureDemo,
            handsPrimary = !keyboardOnly || handOut.trackingActive,
            thrustOrbFloating = input.thrustOrbFloating,
            journal = state.journal,
            recentTitle = state.journal.recent(state.time)?.title,
            signalId = signal?.signal?.id,
            signalMeters = if (walking) signal?.distance?.roundToInt() else null,
            signalHeading = heading(signalDirection),
            canReceive = signal?.canReceive == true && signal.signal.id !in state.journal.discovered,
            demo = state.demo,
            concertSeconds = if (state.journal.phase == StoryPhase.FINALE_SYMPHONY)
                (state.time - state.journal.concertStart).toInt() else 0,
            settings = state.settings,
            surfaceName = state.landedBody?.displayName,
            shipMeters = relative?.length?.roundToInt() ?: 0,
            shipDirection = heading(relative),
            canBoard = walking && PlayerSurfaceLocomotion.canBoard(state),
            landingAvailable = site != null,
            descentRate = if (site != null && state.systems.mode == FlightSubMode.LANDING_ASSIST)
                (site.groundVelocity - state.ship.velocity) dot site.normal else 0.0,
            phase = state.phase,
            speedMetersPerSec = speed,
            altitudeMeters = when {
                state.landedBodyId != null -> 0
                site != null -> site.height.coerceAtLeast(0.0).roundToInt()
                else -> state.bodies.minOf { (it.center - state.ship.position).length - it.body.radius }
                    .coerceAtLeast(0.0).roundToInt()
            },
            rollMode = control.rollMode,
            headlightsOn = state.systems.headlightsOn,
            braking = state.systems.braking,
            velocityMatched = state.systems.velocityMatched,
            handsTracked = handOut.trackingActive,
            lockedName = lock?.orbit?.body?.displayName,
            lockedDistanceMeters = lock?.surfaceDistance?.roundToInt() ?: 0,
            lockedRadialSpeed = ((lock?.radialSpeed ?: 0.0) * 10.0).roundToInt() / 10.0,
            drift = if (panel && lock != null) lock.drift else Vec.ZERO,
            mode = state.systems.mode,
            notice = state.systems.notice,
            candidateName = candidate?.previewName,
            manualLockAvailable = candidate != null,
            canAutopilot = lock?.orbit?.body?.lockable == true,
            alignment = if (panel && radarVisible()) {
                val target = lock ?: candidate?.takeIf { it.orbit.body.lockable }
                target?.direction?.let { it dot state.ship.orientation.rotate(Vec.FORWARD) } ?: 0.0
            } else 0.0,
            brakeMeters = if (panel && lock != null && lock.orbit.body.lockable)
                AutopilotController.brakeDistance(0.0, lock.radialSpeed).roundToInt() else 0,
            relativeSpeed = if (panel && lock != null) lock.relativeVelocity.length else 0.0,
        )
        val track = gestureGuideTrack(next)
        val page = gestureGuidePage(next)
        if (track != lastGuideTrack || page != lastGuidePage) {
            lastGuideTrack = track
            lastGuidePage = page
            if (!manualGestureDemo) {
                activeGestureDemo = GestureDemoMode.defaultFor(track, page)
                demoStartedAt = state.time
                next = next.copy(activeGestureDemo = activeGestureDemo)
            }
        }
        // A guide interaction can arrive between frames or while the simulation is paused.
        ship.drawGestureDemo(activeGestureDemo, (state.time - demoStartedAt).coerceAtLeast(0.0))
        if (force || next != lastTelemetry) {
            lastTelemetry = next
            onTelemetry(next)
        }
    }

    private fun heading(direction: Vec?): String {
        if (direction == null) return ""
        val bearing = kotlin.math.atan2(direction.x, -direction.z)
        return COMPASS[(8 + (bearing * 4 / Math.PI).roundToInt()) % 8]
    }

    private fun convertHands(seatedOrigin: Entity, sample: Hands, headPos: Vec, headFwd: Vec): HandTrackingFrame {
        val data = sample.data
        return HandTrackingFrame(
            left = data.left?.let { sampleHand(seatedOrigin, it, data.leftPinch, data.leftAim, isLeft = true) },
            right = data.right?.let { sampleHand(seatedOrigin, it, data.rightPinch, data.rightAim, isLeft = false) },
            headPosition = headPos,
            headForward = headFwd,
            timestampNanos = sample.receivedNanos,
        )
    }

    private fun sampleHand(
        seatedOrigin: Entity,
        pose: HandPose,
        pinch: HandPinch?,
        aim: HandAim?,
        isLeft: Boolean,
    ): HandPoseSample? {
        val rawWrist = pose[HandJoint.Index.WRIST].position
        val rawPalm = pose[HandJoint.Index.PALM].position
        if (rawWrist == Vector3.ZERO && rawPalm == Vector3.ZERO) return null

        fun joint(index: HandJoint.Index): Vec =
            seatedOrigin.convertPositionFrom(pose[index].position, null).vec()

        val wrist = seatedOrigin.convertPositionFrom(rawWrist, null).vec()
        val palm = seatedOrigin.convertPositionFrom(rawPalm, null).vec()
        val thumbTip = joint(HandJoint.Index.THUMB_TIP)
        val thumbProx = joint(HandJoint.Index.THUMB_PROXIMAL)
        val indexTip = joint(HandJoint.Index.INDEX_TIP)
        val middleTip = joint(HandJoint.Index.MIDDLE_TIP)
        val ringTip = joint(HandJoint.Index.RING_TIP)
        val littleTip = joint(HandJoint.Index.LITTLE_TIP)
        val indexProx = joint(HandJoint.Index.INDEX_PROXIMAL)
        val littleProx = joint(HandJoint.Index.LITTLE_PROXIMAL)

        val vIndex = indexProx - wrist
        val vLittle = littleProx - wrist
        // Anatomical palm normal directly from metacarpal triangle (independent of SDK joint quat axes).
        val palmNormal = (if (isLeft) vLittle cross vIndex else vIndex cross vLittle).unit()
        val knuckleAxis = indexProx - littleProx

        val indexExtension = (indexTip - palm).length
        val threeAvg = ((middleTip - palm).length + (ringTip - palm).length + (littleTip - palm).length) / 3.0
        val fourAvg = (indexExtension + threeAvg * 3.0) / 4.0
        // Fuse PICO OS 6 hardware near-field HandPinch and far-field HandAim (TrackingSamples.kt).
        val readyPinch = pinch?.takeIf { it.isReady }
        val readyAim = aim?.takeIf { it.isReady }
        val ray = readyAim?.aimPose
        val fusedPinchPoint = readyPinch?.pinchPose?.position
            ?.takeIf { it != Vector3.ZERO }
            ?.let { seatedOrigin.convertPositionFrom(it, null).vec() }
            ?: ((thumbTip + indexTip) * 0.5)
        val fusedPinchValue = when {
            readyPinch != null && readyAim != null -> maxOf(readyPinch.pinchValue, readyAim.aimValue).toDouble()
            readyPinch != null -> readyPinch.pinchValue.toDouble()
            readyAim != null -> readyAim.aimValue.toDouble()
            else -> null
        }

        return HandPoseSample(
            pinchPoint = fusedPinchPoint,
            pinchDistance = (thumbTip - indexTip).length,
            sdkPinchValue = fusedPinchValue,
            palmPosition = palm,
            palmNormal = palmNormal,
            knuckleAxis = knuckleAxis,
            middleRingLittleAvgDist = threeAvg,
            fourFingerAvgDist = fourAvg,
            aimOrigin = ray?.let { seatedOrigin.convertPositionFrom(it.position, null).vec() },
            aimDirection = ray?.let { seatedOrigin.convertRotationFrom(it.rotation, null).attitude().rotate(Vec.FORWARD) },
            thumbAxis = (thumbTip - thumbProx).unit(),
            thumbExtensionDist = (thumbTip - indexProx).length,
            indexExtensionDist = indexExtension,
        )
    }

    private fun configureAccessibility(content: SpatialViewContent, ship: CockpitBuilder, shipStatus: Entity) {
        ship.beamTrigger.components.set(
            AccessibilityComponent("船底牵引光束", "登船直入驾驶座").apply { isAccessibilityElement = true }
        )
        ship.orbTrigger.components.set(
            AccessibilityComponent("六向推力球", "已收回").apply { isAccessibilityElement = true }
        )
        shipStatus.components.set(
            AccessibilityComponent("沙漠号飞船", phaseLabel(simulation.state.phase)).apply {
                isAccessibilityElement = true
            }
        )

        content.setAccessibilityActions(ship.beamTrigger, "boarding.beam") {
            onClick { input.triggerBoard(); true }
        }
        content.setAccessibilityActions(ship.orbTrigger, "flight.thrustOrb") {
            onClick { toggleThrustOrb(); true }
            customActions = listOf(
                CustomAccessibilityAction("浮出或收回六向推力球") { toggleThrustOrb(); true },
            )
        }
        content.setAccessibilityActions(shipStatus, "flight.ship") {
            customActions = listOf(
                CustomAccessibilityAction("牵引光束登船") { input.triggerBoard(); true },
                CustomAccessibilityAction("切换悬浮六向推力球") { toggleThrustOrb(); true },
                CustomAccessibilityAction("上升四秒") { input.actuate(FlightInputState(lift = 1.0), 4.0) },
                CustomAccessibilityAction("前推两秒") { input.actuate(FlightInputState(forward = 1.0), 2.0) },
                CustomAccessibilityAction("速度匹配刹车") { input.actuate(FlightInputState(brake = true), BRAKE_PULSE_SECONDS) },
                CustomAccessibilityAction("锁定或取消目标") { input.triggerLock(); true },
                CustomAccessibilityAction("锁定玫瑰星") { input.selectTarget(Solar.rose.id); true },
                CustomAccessibilityAction("切换自动驾驶") { input.triggerAutopilot(); true },
                CustomAccessibilityAction("系统面板") { input.onPanel(); true },
                CustomAccessibilityAction("校准坐姿视角") { recenterSeatedOrigin(); true },
                CustomAccessibilityAction("切换手势教程") { toggleGuide(); true },
                CustomAccessibilityAction("切换手势演示动画") {
                    guideVisible = true
                    val track = GestureGuideTrack.forPhase(simulation.state.phase)
                    setGestureDemo(activeGestureDemo.nextIn(track))
                    true
                },
                CustomAccessibilityAction("采集星辰信号") { input.collect(); true },
                CustomAccessibilityAction("星海合鸣") { input.finale(); true },
                CustomAccessibilityAction("切换透视") { input.toggleMR(); true },
                CustomAccessibilityAction("切换降落模式") { input.triggerLanding(); true },
                CustomAccessibilityAction("切换移动方式") { input.toggleMovement(); true },
                CustomAccessibilityAction("低重力跳跃") { input.triggerJump(); true },
                CustomAccessibilityAction("直接开舱下船") { input.triggerDisembark(); true },
                CustomAccessibilityAction("切换大灯") { input.triggerToggleHeadlights(); true },
                CustomAccessibilityAction("返回木栈桥") { input.triggerReturnToPad(); true },
            )
        }
    }

    private fun phaseLabel(phase: GamePhase) = when (phase) {
        GamePhase.ON_FOOT_SURFACE -> "地表探索"
        GamePhase.BOARDING_BEAM -> "光束登船"
        GamePhase.LANDED_IDLE -> "停泊就绪"
        GamePhase.COCKPIT_FLIGHT -> "自由飞行"
        GamePhase.DISEMBARKING -> "开舱下船"
    }

    private fun releaseLive() {
        val session = live
        live = null
        session?.cleanup?.close()
    }

    fun close() {
        ++generation
        running = false
        opening?.cancel()
        try {
            releaseLive()
        } finally {
            loading?.close()
            loading = null
            latestRawHands = null
            latestRawHmd = null
        }
    }
}
