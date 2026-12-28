package com.b612.echoes

import android.view.KeyEvent
import com.b612.echoes.content.DOCK_COLLAPSE_LABEL
import com.b612.echoes.content.DOCK_EXPAND_LABEL
import com.b612.echoes.content.DockFoldState
import com.b612.echoes.content.FinaleAct
import com.b612.echoes.content.boardingLabel
import com.b612.echoes.content.collapsedDockPillLabel
import com.b612.echoes.content.dockActions
import com.b612.echoes.content.finaleCeremonyState
import com.b612.echoes.content.flightGuideStages
import com.b612.echoes.content.gestureGuidePage
import com.b612.echoes.content.gestureGuideTrack
import com.b612.echoes.content.guideStagesFor
import com.b612.echoes.content.landmarkCardState
import com.b612.echoes.content.oledReadout
import com.b612.echoes.content.palmMenuActions
import com.b612.echoes.content.planetPickerChips
import com.b612.echoes.content.planetShortLabel
import com.b612.echoes.content.resolvedCruiseTargetId
import com.b612.echoes.content.surfaceGuideStages
import com.b612.echoes.input.FlightInputState
import com.b612.echoes.model.FlightSubMode
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.ExplorationSettings
import com.b612.echoes.model.Journal
import com.b612.echoes.model.Signals
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.model.StoryPhase
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.ShipFlightPhysics
import com.b612.echoes.physics.SurfaceAtlas
import com.b612.echoes.physics.Vec
import com.b612.echoes.platform.SavedProgress
import com.b612.echoes.platform.resetJourneyState
import com.b612.echoes.scene.BRAKE_PULSE_SECONDS
import com.b612.echoes.scene.GestureDemoMode
import com.b612.echoes.scene.GestureGuideTrack
import com.b612.echoes.scene.HudTelemetry
import com.b612.echoes.scene.PLANET_TAP_SHELL_METERS
import com.b612.echoes.scene.SceneCleanup
import com.b612.echoes.scene.TAKEOFF_ASSIST_LIFT
import com.b612.echoes.scene.TAKEOFF_ASSIST_SECONDS
import com.b612.echoes.scene.nextSuggestedBodyId
import com.b612.echoes.scene.pilotCandidate
import com.b612.echoes.scene.planetTapEnabled
import com.b612.echoes.scene.planetTapTriggerName
import com.b612.echoes.scene.planetTapTriggerScale
import com.b612.echoes.scene.previewName
import com.b612.echoes.ui.Coral
import com.b612.echoes.ui.Cyan
import com.b612.echoes.ui.FlightDeck
import com.b612.echoes.ui.Gold
import com.b612.echoes.ui.HAND_GESTURE_QUICK_REFERENCE
import com.b612.echoes.ui.Paper
import com.b612.echoes.ui.consoleTitle
import com.b612.echoes.ui.pilotHint
import com.b612.echoes.ui.settingsMovementHint
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PilotGuidanceTest {
    private val flight = HudTelemetry(phase = GamePhase.COCKPIT_FLIGHT)

    @Test fun landingAndCollectionAreIndependent() {
        val approach = flight.copy(canReceive = true)
        assertFalse(approach.primaryAvailable)
        assertFalse(approach.pilotHint().contains("按 L"))
        val near = approach.copy(landingAvailable = true)
        assertTrue(near.primaryAvailable)
        assertTrue(near.pilotHint().contains("按 L 开启"))
        val assisted = near.copy(mode = FlightSubMode.LANDING_ASSIST)
        assertTrue(assisted.copy(landingAvailable = false).primaryAvailable)
        assertTrue(assisted.pilotHint().contains("按 H"))
        assertTrue(assisted.pilotHint().contains("按 L 退出"))
        val collected = assisted.copy(canReceive = false).pilotHint()
        assertFalse(collected.contains("按 H"))
        assertTrue(collected.contains("缓降"))
        assertFalse(collected.contains("锁定"))
    }

    @Test fun hiddenDestinationsNeverOfferAutopilot() {
        for (body in listOf("SUN-44", "B-613")) {
            val locked = flight.copy(lockedName = body)
            assertFalse(locked.canToggleAutopilot)
            assertTrue(locked.pilotHint().contains("手动靠泊"))
            assertFalse(locked.pilotHint().contains("按 P"))
            assertTrue(locked.copy(landingAvailable = true).pilotHint().contains("按 L 开启"))
        }
    }

    @Test fun automaticControlHintsFollowTheManeuver() {
        val target = flight.copy(lockedName = "B-612", canAutopilot = true)
        assertTrue(target.canToggleAutopilot)
        assertTrue(target.pilotHint().contains("按 P 开始"))
        for (mode in listOf(FlightSubMode.AUTOPILOT_ALIGN, FlightSubMode.AUTOPILOT_ACCEL, FlightSubMode.AUTOPILOT_BRAKE)) {
            assertTrue(target.copy(mode = mode).pilotHint().contains("按 P 中止"))
        }
        val arrival = target.copy(mode = FlightSubMode.AUTOPILOT_COMPLETE, landingAvailable = true)
        assertTrue(arrival.pilotHint().contains("按 L 开启"))
    }

    @Test fun boardingCommandsRequireReachableBeamAndNoTransition() {
        val onFoot = HudTelemetry(phase = GamePhase.ON_FOOT_SURFACE)
        assertFalse(onFoot.primaryAvailable)
        assertTrue(onFoot.copy(canBoard = true).primaryAvailable)
        assertTrue(onFoot.copy(phase = GamePhase.LANDED_IDLE).primaryAvailable)
        for (phase in listOf(GamePhase.BOARDING_BEAM, GamePhase.DISEMBARKING)) {
            val transition = onFoot.copy(phase = phase, canBoard = true)
            assertFalse(transition.primaryAvailable)
            assertFalse(transition.canToggleAutopilot)
        }
    }
    @Test fun preciseVisibleSecretsEnableManualLockWithoutAName() {
        for (body in listOf(Solar.station, Solar.shadow)) {
            val approach = ShipFlightPhysics.approachingBody(body, 28.0)
            // Isolate the reticle from any other planets behind the target.
            val state = approach.copy(bodies = approach.bodies.filter { it.body == body })
            assertNull(state.pilotCandidate(panelVisible = false))
            val candidate = state.pilotCandidate(panelVisible = true)
            assertEquals(body, candidate?.orbit?.body)
            val hud = flight.copy(candidateName = candidate?.previewName, manualLockAvailable = candidate != null)
            assertNull(hud.candidateName)
            assertTrue(hud.canToggleLock)
            assertFalse(hud.canToggleAutopilot)
            assertFalse(hud.pilotHint().contains(body.displayName))
            val offAxis = state.ship.orientation * Attitude.axisAngle(Vec.UP, Math.toRadians(5.0))
            assertNull(state.copy(ship = state.ship.copy(orientation = offAxis)).pilotCandidate(true))
            val distant = ShipFlightPhysics.approachingBody(
                body, ShipFlightPhysics.STATION_REVEAL_DISTANCE + 30.0,
            ).copy(bodies = state.bodies)
            assertNull(distant.pilotCandidate(true))
        }
        assertFalse(flight.canToggleLock)
        assertTrue(flight.copy(lockedName = "B-613").canToggleLock)
        assertTrue(flight.copy(candidateName = "B-612").canToggleLock)
    }

    @Test fun minimizedOrReplacedPanelDropsHeldControlsAndStaleAudition() {
        val deck = FlightDeck()
        val first = Any()
        val refreshes = mutableListOf<Boolean>()
        deck.refreshPanel = { refreshes += deck.input.panelVisible }
        deck.bindPanel(first)
        deck.showPanel(first)
        deck.showPanel(first)
        deck.selectPage(1)
        deck.input.holdMatch = true
        deck.audition(Solar.rose.id)
        assertEquals(Solar.rose.id, deck.input.auditionId)
        deck.hidePanel(first)
        assertFalse(deck.input.panelVisible)
        assertFalse(deck.input.holdMatch)
        assertNull(deck.input.auditionId)
        assertNull(deck.auditionId)
        deck.showPanel(first)
        // Opening, switching tabs, hiding and reopening must refresh the Stage in that order.
        assertEquals(listOf(true, true, false, true), refreshes)
        assertFalse(deck.input.holdMatch)
        val second = Any()
        deck.bindPanel(second)
        deck.showPanel(second)
        deck.hidePanel(first, dispose = true)
        assertTrue(deck.input.panelVisible)
        assertEquals(listOf(true, true, false, true, false, true), refreshes)
        deck.hidePanel(second, dispose = true)
        assertFalse(deck.input.panelVisible)
        assertFalse(refreshes.last())
        assertFalse(deck.panelCreated)
    }

    @Test fun concertStopsAuditionAndCannotBeOverriddenByAnAlbumClick() {
        val deck = FlightDeck()
        val owner = Any()
        val journal = Journal(discovered = Signals.primary.map { it.id }.toSet())
        deck.bindPanel(owner)
        deck.showPanel(owner)
        deck.selectPage(1)
        deck.publish(flight.copy(journal = journal))
        deck.audition(Solar.home.id)
        assertEquals(Solar.home.id, deck.input.auditionId)
        deck.publish(flight.copy(journal = journal.copy(phase = StoryPhase.FINALE_SYMPHONY)))
        assertNull(deck.auditionId)
        assertNull(deck.input.auditionId)
        deck.audition(Solar.rose.id)
        assertNull(deck.input.auditionId)
        val roaming = flight.copy(journal = journal.copy(phase = StoryPhase.FREE_ROAM))
        deck.publish(roaming)
        deck.audition(Solar.rose.id)
        assertEquals(Solar.rose.id, deck.input.auditionId)
        deck.publish(roaming.copy(finaleElapsedTenths = 0))
        assertNull(deck.auditionId)
        assertNull(deck.input.auditionId)
        deck.audition(Solar.home.id)
        assertNull(deck.input.auditionId)
        deck.publish(roaming.copy(finaleEpilogueVisible = true))
        deck.audition(Solar.rose.id)
        assertEquals(Solar.rose.id, deck.input.auditionId)
        deck.selectPage(0)
        assertNull(deck.input.auditionId)
    }

    @Test fun malformedPreferencesFallBackIndependentlyAndSnapshotsIgnoreTransientFields() {
        val bad = SavedProgress.read(mapOf("discoveries" to 3, "free_roam" to "yes",
            "smooth" to true, "snap" to 17, "mr" to "false"))
        assertEquals(ExplorationSettings(smoothMovement = true), bad.settings)
        assertTrue(bad.discovered.isEmpty())
        assertFalse(bad.freeRoam)
        val part = SavedProgress.read(mapOf("discoveries" to setOf(Solar.home.id, "unknown"), "free_roam" to true))
        assertEquals(setOf(Solar.home.id), part.discovered)
        assertFalse(part.freeRoam)
        val state = part.restore(ShipFlightPhysics.onPier())
        assertEquals(part, SavedProgress.from(state.copy(journal = state.journal.copy(
            latest = Solar.home.id, acquiredAt = 8.0))))
        val complete = Journal(Signals.primary.map { it.id }.toSet())
        val concert = complete.copy(phase = StoryPhase.FINALE_SYMPHONY, concertStart = 12.0)
        assertEquals(SavedProgress.from(state.copy(journal = complete)), SavedProgress.from(state.copy(journal = concert)))
        assertTrue(SavedProgress.from(state.copy(journal = complete.copy(phase = StoryPhase.FREE_ROAM))).freeRoam)
    }

    @Test fun resetJourneyClearsDiscoveriesAndFreeRoamWhilePreservingSettingsAndTerrain() {
        val settings = ExplorationSettings(smoothMovement = false, snapTurn = true, mixedReality = true)
        val saved = SavedProgress(
            discovered = Signals.byId.keys,
            freeRoam = true,
            settings = settings,
            seatHeightStep = 2,
            surfaceGuideDismissed = true,
            flightGuideDismissed = true,
        )
        val path = "src/main/assets/worlds/surfaces.bin"
        val terrain = SurfaceAtlas.read(listOf(File(path), File("app", path)).first { it.isFile }.inputStream())
        val current = saved.restore(ShipFlightPhysics.approachingRose(seconds = 42.0))
            .copy(terrain = terrain, demo = true)
        assertEquals(GamePhase.COCKPIT_FLIGHT, current.phase)
        assertEquals(StoryPhase.FREE_ROAM, current.journal.phase)
        assertEquals(6, current.journal.count)
        assertEquals(2, current.journal.discovered.count { Signals.byId.getValue(it).hidden })

        val cleared = saved.resetJourney()
        assertTrue(cleared.discovered.isEmpty())
        assertFalse(cleared.freeRoam)
        assertFalse(cleared.surfaceGuideDismissed)
        assertFalse(cleared.flightGuideDismissed)
        assertFalse(cleared.guideDismissed)
        assertEquals(settings, cleared.settings)
        assertEquals(2, cleared.seatHeightStep)

        val fresh = resetJourneyState(current)
        assertEquals(GamePhase.ON_FOOT_SURFACE, fresh.phase)
        assertTrue(fresh.onHomePad)
        assertEquals(ShipFlightPhysics.PIER_START, fresh.player.localPosition)
        assertEquals(0, fresh.journal.count)
        assertTrue(fresh.journal.discovered.isEmpty())
        assertEquals(StoryPhase.EXPLORING, fresh.journal.phase)
        assertFalse(fresh.demo)
        assertEquals(settings, fresh.settings)
        assertSame(terrain, fresh.terrain)
    }

    @Test fun cleanupDrainsInReverseOrderRethrowsCancellationAndDoesNotReleaseTwice() {
        val cleanup = SceneCleanup()
        val order = mutableListOf<String>()
        cleanup.onClose { order.add("root") }
        cleanup.onClose { order.add("music"); throw CancellationException("cancel") }
        cleanup.onClose { order.add("subscription") }
        assertThrows(CancellationException::class.java) { cleanup.close() }
        cleanup.close()
        assertEquals(listOf("subscription", "music", "root"), order)
    }

    // Exclude body names and measured units before checking every isolated shortcut letter.
    private val hudNotation = Regex("""B-?61[23]|(?<=\d) ?m(?:/s)?(?![a-zA-Z])""")
    private val shortcut = Regex("""(?i)(?<![a-z])(?:tab|wasd|enter|space|[a-z])(?![a-z])|空格|方向键""")
    private val completeJournal = Journal(Signals.primary.map { it.id }.toSet())

    private fun assertHandText(label: String) {
        assertFalse("Keyboard shortcut in «$label»", shortcut.containsMatchIn(label.replace(hudNotation, " ")))
        assertFalse("Pinch instruction in «$label»", '捏' in label)
        assertFalse("Thumb gesture in «$label»", '拇' in label)
    }

    private fun assertHandHud(t: HudTelemetry) {
        assertTrue(t.handsPrimary)
        assertHandText(boardingLabel(t))
        assertHandText(collapsedDockPillLabel(t))
        assertHandText(t.pilotHint())
        oledReadout(t).fields.forEach { (label, _) -> assertHandText(label) }
        dockActions(t).forEach { assertHandText(it.label) }
        palmMenuActions(t).forEach { assertHandText(it.label) }
        planetPickerChips(t).forEach { assertHandText(it.label) }
    }

    @Test fun bothGestureGuideTracksUseOnlyHandControls() {
        assertEquals(listOf(
            "地表探索" to "陆地移动与信标指引",
        ), surfaceGuideStages.map { it.pill to it.title })
        assertEquals(listOf(
            "1 飞行" to "双拳万向加速与转向",
            "2 巡航" to "锁定星球与自动巡航",
            "3 降落" to "舒适降落与下船探索",
        ), flightGuideStages.map { it.pill to it.title })
        for (track in GestureGuideTrack.entries) {
            assertHandText(track.header)
            for (stage in guideStagesFor(track)) {
                assertHandText(stage.pill)
                assertHandText(stage.title)
                assertEquals(3, stage.gestures.size)
                for ((gesture, result, demoMode) in stage.gestures) {
                    assertHandText(gesture)
                    assertHandText(result)
                    assertHandText(demoMode.shortLabel)
                }
            }
        }
    }

    @Test fun guideRowsCoverActiveDemosAndExcludeRetiredOrb() {
        val surfacePages = surfaceGuideStages.map { stage -> stage.gestures.map { it.demoMode } }
        val flightPages = flightGuideStages.map { stage -> stage.gestures.map { it.demoMode } }
        assertEquals(listOf(
            listOf(GestureDemoMode.SURFACE_TELEPORT, GestureDemoMode.RIGHT_THUMBS_UP, GestureDemoMode.LEFT_PALM_MENU),
        ), surfacePages)
        assertEquals(listOf(
            listOf(GestureDemoMode.LEFT_THROTTLE, GestureDemoMode.RIGHT_THUMBS_UP, GestureDemoMode.LEFT_PALM_MENU),
            listOf(GestureDemoMode.RIGHT_THUMBS_UP, GestureDemoMode.LEFT_THROTTLE, GestureDemoMode.LEFT_PALM_MENU),
            listOf(GestureDemoMode.LEFT_PALM_MENU, GestureDemoMode.LEFT_THROTTLE, GestureDemoMode.SURFACE_TELEPORT),
        ), flightPages)
        assertEquals(
            setOf(
                GestureDemoMode.LEFT_THROTTLE,
                GestureDemoMode.RIGHT_THUMBS_UP,
                GestureDemoMode.LEFT_PALM_MENU,
                GestureDemoMode.SURFACE_TELEPORT,
            ),
            (surfacePages + flightPages).flatten().toSet(),
        )
        assertEquals(
            listOf(GestureDemoMode.LEFT_THROTTLE, GestureDemoMode.RIGHT_THUMBS_UP, GestureDemoMode.LEFT_PALM_MENU),
            GestureDemoMode.modesFor(GestureGuideTrack.FLIGHT),
        )
        for (track in GestureGuideTrack.entries) {
            val pages = guideStagesFor(track).map { stage -> stage.gestures.map { it.demoMode } }
            pages.forEachIndexed { index, modes ->
                assertTrue("Missing default demo on $track page $index", GestureDemoMode.defaultFor(track, index) in modes)
            }
            val pool = GestureDemoMode.modesFor(track)
            var current = pool.first()
            val visited = mutableListOf<GestureDemoMode>()
            repeat(pool.size) {
                visited += current
                current = current.nextIn(track)
            }
            assertEquals(pool, visited)
            assertEquals(pool.first(), current)
        }
        assertFalse(GestureDemoMode.LEFT_THROTTLE in GestureDemoMode.modesFor(GestureGuideTrack.SURFACE))
        assertFalse(GestureDemoMode.RIGHT_FLOATING_ORB in GestureDemoMode.modesFor(GestureGuideTrack.SURFACE))
        assertFalse(GestureDemoMode.RIGHT_FLOATING_ORB in GestureDemoMode.modesFor(GestureGuideTrack.FLIGHT))
    }

    @Test fun handGuideSeparatesSurfaceAndFlightTracksAndTeachesDualFistFlight() {
        val pier = HudTelemetry(handsPrimary = true, surfaceName = Solar.home.displayName)
        val seated = pier.copy(phase = GamePhase.LANDED_IDLE, canReceive = true)
        val flying = flight.copy(handsPrimary = true)
        val cruising = flying.copy(lockedName = Solar.rose.displayName)
        val landing = cruising.copy(mode = FlightSubMode.LANDING_ASSIST)
        val sequence = listOf(pier, seated, flying, cruising, landing)
        assertEquals(listOf(
            GestureGuideTrack.SURFACE,
            GestureGuideTrack.FLIGHT,
            GestureGuideTrack.FLIGHT,
            GestureGuideTrack.FLIGHT,
            GestureGuideTrack.FLIGHT,
        ), sequence.map(::gestureGuideTrack))
        assertEquals(listOf(0, 0, 0, 1, 2), sequence.map(::gestureGuidePage))

        val walk = surfaceGuideStages.single().gestures.first()
        assertTrue("左手握拳" in walk.gesture && "右手握拳" in walk.gesture)
        assertTrue("光柱" in walk.result && "萤火" in walk.result)
        val (lift, steer, palm) = flightGuideStages[gestureGuidePage(seated)].gestures
        assertTrue("6 轴" in lift.result && "上提起飞" in lift.result)
        assertTrue("右手握拳" in steer.gesture && "零滚转防晕" in steer.result)
        assertTrue("随身菜单" in palm.gesture && DOCK_EXPAND_LABEL in palm.result)
        val (target, speed) = flightGuideStages[gestureGuidePage(cruising)].gestures
        assertTrue("自动巡航" in target.result)
        assertTrue("6 轴" in speed.gesture && "刹停稳姿" in speed.result)
        val descend = flightGuideStages[gestureGuidePage(landing)].gestures.first()
        assertTrue("「环星 / 降落」" in descend.gesture)
        assertTrue("「退出环星」" in descend.result)
        assertTrue("左手握拳" in flightGuideStages[gestureGuidePage(landing)].gestures[1].gesture)
        assertTrue("光柱" in flightGuideStages[gestureGuidePage(landing)].gestures[2].result)
    }

    private val takeoffControls = "双手放低休息不误触，抬至胸前握拳。左手万向 6 轴拉伸加速，上提起飞、下压缓降"
    private val steeringControls = "右手握拳万向拉伸，左右转向、上下俯仰，零滚转防晕"
    private val navigationControls = "直点天上星球或点「选星球」锁定目标，再点「自动巡航」平滑飞往目标。"
    private val brakeControls = "随时点「刹停稳姿」立刻停转，稳住速度。"
    private val surfaceControls = "左手握拳前后走、右手握拳左右转，或展开底部「▾ 快捷栏」操作"

    @Test fun handSettingsCoverBothMovementModesAndDualFistFlight() {
        val reference = HAND_GESTURE_QUICK_REFERENCE.lines()
        reference.forEach(::assertHandText)
        assertFalse("悬浮" in HAND_GESTURE_QUICK_REFERENCE || "推力球" in HAND_GESTURE_QUICK_REFERENCE)
        assertTrue(reference.containsAll(listOf(
            "$takeoffControls，前推后拉、左右平移。", "$steeringControls。", navigationControls, brakeControls,
            "$surfaceControls。", "翻左手掌打开随身菜单，或展开底部「▾ 快捷栏」。",
        )))
        for (smooth in listOf(false, true)) {
            val hint = settingsMovementHint(smoothMovement = smooth, handsPrimary = true)
            assertHandText(hint)
            assertTrue(surfaceControls in hint)
            assertTrue((if (smooth) "平滑行走" else "选点闪现") in hint)
        }
    }

    @Test fun handBoardingPromptsPrioritizeUncollectedLandmarksEvenWhenCanBoard() {
        val pier = HudTelemetry(handsPrimary = true, shipDirection = "↗", shipMeters = 6)
        val beacon = pier.copy(signalId = Solar.rose.id, signalHeading = "↑", signalMeters = 12)
        val board = "点光束登船 · 翻左手掌开菜单"
        val compass = "↗ 飞船 6 m · 点「回船登船」返回"
        val cases = listOf(
            pier.copy(phase = GamePhase.BOARDING_BEAM) to "",
            pier.copy(recentTitle = "玫瑰星露") to "玫瑰星露  ·  0/6",
            pier.copy(journal = completeJournal) to "六段旋律已集齐 · 翻左手掌开启星海合鸣",
            HudTelemetry(handsPrimary = true, canBoard = true) to board,
            pier.copy(canBoard = true, shipDirection = "") to board,
            pier.copy(canBoard = true, shipMeters = 0) to board,
            pier.copy(canBoard = true, shipMeters = 7) to board,
            pier.copy(canBoard = true, shipMeters = 1) to "↗ 飞船 1 m · 点光束登船",
            beacon.copy(canBoard = true) to "↑ 目标：玻璃罩玫瑰 12 m  ·  ↗ 飞船 6 m",
            beacon to "↑ 目标：玻璃罩玫瑰 12 m  ·  ↗ 飞船 6 m",
            beacon.copy(signalId = "unknown_beacon", canBoard = true) to "↑ 目标：信标 12 m  ·  ↗ 飞船 6 m",
            beacon.copy(journal = Journal(setOf(Solar.rose.id)), canBoard = true) to "↗ 飞船 6 m · 点光束登船",
            pier.copy(settings = ExplorationSettings(smoothMovement = true)) to compass,
            pier.copy(shipDirection = "") to "左手握拳前后走 · 右手握拳左右转",
            pier to compass,
            beacon.copy(journal = completeJournal.copy(phase = StoryPhase.FREE_ROAM)) to compass,
        )
        for ((hud, expected) in cases) {
            assertHandHud(hud)
            assertEquals(expected, boardingLabel(hud))
        }
        assertEquals(
            "↑ 目标：玻璃罩玫瑰 12 m  ·  ↗ 飞船 6 m",
            boardingLabel(beacon.copy(handsPrimary = false, canBoard = true)),
        )
    }

    @Test fun handOledCoversEveryModeAndBothTakeoffTrackingStates() {
        val manual = flight.copy(handsPrimary = true, speedMetersPerSec = 160)
        val locked = manual.copy(lockedName = "B-612", lockedDistanceMeters = 1400, canAutopilot = true)
        val idle = manual.copy(phase = GamePhase.LANDED_IDLE)
        val cases = listOf(
            locked.copy(notice = "信号已丢失") to "信号已丢失",
            manual.copy(recentTitle = "启航星火") to "启航星火 · 0/6",
            manual.copy(journal = completeJournal.copy(phase = StoryPhase.FINALE_SYMPHONY)) to "星海合鸣",
            locked.copy(mode = FlightSubMode.LANDING_ASSIST) to "降落 · 左拳下压缓降",
            locked.copy(velocityMatched = true) to "速度已匹配",
            locked.copy(braking = true) to "匹配速度",
            manual.copy(journal = completeJournal) to "翻左手掌 · 星海合鸣",
            manual.copy(canReceive = true, landingAvailable = true) to "面板 · 共鸣采集",
            locked.copy(landingAvailable = true) to "点「环星 / 降落」辅助着陆",
            locked to "已锁定 B-612 · 点「自动巡航」",
            manual.copy(lockedName = "SUN-44") to "锁定 SUN-44",
            manual.copy(candidateName = "B-612") to "点「锁定 B-612」",
            manual.copy(candidateName = "RIDGE-06") to "点「锁定 RIDGE-06」",
            manual to "选星球 →「✦ 自动巡航」",
            idle to "停泊就绪",
            idle.copy(lockedName = "B-612", canAutopilot = true) to "锁定 B-612",
            manual.copy(phase = GamePhase.BOARDING_BEAM) to "光束登船",
            manual.copy(phase = GamePhase.DISEMBARKING) to "开舱下船",
            manual.copy(phase = GamePhase.ON_FOOT_SURFACE) to "沙漠母星",
        )
        for ((hud, expected) in cases) {
            assertHandHud(hud)
            assertEquals(expected, oledReadout(hud).fields.first().first)
        }
        for (mode in FlightSubMode.entries.filter { it.automatic }) {
            val hud = locked.copy(mode = mode)
            assertHandHud(hud)
            assertEquals(mode.readout, oledReadout(hud).fields.first().first)
        }
        for ((mode, label) in listOf(
            FlightSubMode.AUTO_DEPART to "自动升空脱离",
            FlightSubMode.AUTO_LANDING to "自动对准着陆",
        )) {
            val hud = locked.copy(mode = mode, velocityMatched = true)
            assertEquals(label, oledReadout(hud).fields.first().first)
            assertEquals(label, hud.consoleTitle())
        }
        val prompt = "选星球 →「✦ 自动巡航」直达降落"
        for (tracked in listOf(true, false)) {
            val hud = idle.copy(handsTracked = tracked)
            assertHandHud(hud)
            assertEquals(prompt, oledReadout(hud).fields.last().first)
        }
        val trackedOnly = idle.copy(handsPrimary = false, handsTracked = true)
        assertEquals(prompt, oledReadout(trackedOnly).fields.last().first)
        for (radial in listOf(-125.4, 0.0, 125.4)) {
            val hud = locked.copy(lockedRadialSpeed = radial)
            assertHandHud(hud)
            val strip = oledReadout(hud)
            assertTrue(strip.fields.any { it.first.startsWith("RAD ") && it.first.contains(radial.toString()) })
            assertTrue(strip.em > oledReadout(manual).em)
        }
    }

    @Test fun handRadarGuidanceUsesOnlyAvailableGesturesAndPanelActions() {
        val manual = flight.copy(handsPrimary = true)
        val locked = manual.copy(lockedName = "B-612", canAutopilot = true)
        val landing = locked.copy(mode = FlightSubMode.LANDING_ASSIST)
        val receive = "点面板上的「共鸣采集」收录附近的旋律。"
        val takeoff = "$takeoffControls。也可点「垂直起飞」或「开舱下船」。"
        val descend = "左手握拳下压缓降，松手悬停。点「退出降落」恢复手动。"
        val approach = "点「降落模式」，待船身扶正后左手握拳下压缓降。"
        val cases = listOf(
            manual.copy(phase = GamePhase.ON_FOOT_SURFACE) to
                "靠近地标即可收录信号。$surfaceControls。",
            manual.copy(phase = GamePhase.BOARDING_BEAM) to "牵引光束正在将你送入驾驶位。",
            manual.copy(phase = GamePhase.DISEMBARKING) to "正在开舱，落地后可选择落点。",
            manual.copy(phase = GamePhase.LANDED_IDLE) to takeoff,
            manual.copy(phase = GamePhase.LANDED_IDLE, canReceive = true) to receive + takeoff,
            landing to descend,
            landing.copy(canReceive = true) to receive + descend,
            locked.copy(landingAvailable = true) to approach,
            locked.copy(landingAvailable = true, mode = FlightSubMode.AUTOPILOT_BRAKE) to approach,
            manual.copy(lockedName = "B-613") to "仅可手动靠泊。$brakeControls",
            manual.copy(canReceive = true) to receive + "慢慢靠近地表，等待「降落模式」可用。",
            manual to navigationControls + brakeControls,
            manual.copy(candidateName = "B-612") to "点「锁定 B-612」或直点天上星球，再点「自动巡航」。$brakeControls",
            locked.copy(mode = FlightSubMode.AUTOPILOT_COMPLETE) to "巡航完成，手动靠近地表后点「降落模式」。",
            locked to "已锁定 B-612，点「自动巡航」平滑飞往目标。$brakeControls",
        )
        for ((hud, expected) in cases) {
            assertHandHud(hud)
            assertEquals(expected, hud.pilotHint())
            assertEquals(hud.canReceive, "共鸣采集" in hud.pilotHint())
        }
        for (mode in listOf(FlightSubMode.AUTOPILOT_ALIGN, FlightSubMode.AUTOPILOT_ACCEL, FlightSubMode.AUTOPILOT_BRAKE)) {
            val hud = locked.copy(mode = mode, canReceive = true)
            assertHandHud(hud)
            assertEquals(receive + "点「停巡航」或握拳移动任一只手接管。$brakeControls", hud.pilotHint())
        }
    }

    @Test fun keyboardRemainsTheDefaultForEmulatorTelemetry() {
        assertFalse(flight.handsPrimary)
        assertTrue("按住 T" in boardingLabel(HudTelemetry(settings = ExplorationSettings(smoothMovement = false))))
        assertTrue("平滑移动" in boardingLabel(HudTelemetry(settings = ExplorationSettings(smoothMovement = true))))
        assertTrue("F 登船" in boardingLabel(HudTelemetry(canBoard = true)))
        assertEquals("按住 T 选择落点，松开闪现。J 跳跃，V 切换移动方式。",
            settingsMovementHint(smoothMovement = false, handsPrimary = false))
        assertEquals("用 WASD 行走，方向键转向。J 跳跃，V 切换移动方式。",
            settingsMovementHint(smoothMovement = true, handsPrimary = false))
        assertEquals("TAB · B-612", oledReadout(flight.copy(candidateName = "B-612")).fields.first().first)
        assertEquals("FLIGHT", oledReadout(flight).fields.first().first)
        assertEquals("LOCK B-612", oledReadout(flight.copy(lockedName = "B-612", canAutopilot = true)).fields.first().first)
        assertEquals("L · 环星 / 降落", oledReadout(flight.copy(landingAvailable = true)).fields.first().first)
        assertEquals("E 起飞 · F 下船", oledReadout(flight.copy(phase = GamePhase.LANDED_IDLE)).fields.last().first)
    }

    @Test fun fallbackPromptsAlsoAvoidRetiredGestures() {
        val labels = buildList {
            for (smooth in listOf(false, true)) add(settingsMovementHint(smooth, handsPrimary = false))
            for (phase in GamePhase.entries) {
                val hud = HudTelemetry(phase = phase)
                add(boardingLabel(hud.copy(canBoard = true, shipMeters = 7)))
                add(boardingLabel(hud))
                add(hud.pilotHint())
                addAll(dockActions(hud).map { it.label })
                addAll(planetPickerChips(hud).map { it.label })
                for (mode in FlightSubMode.entries) {
                    val locked = hud.copy(mode = mode, lockedName = "B-612", canAutopilot = true)
                    add(locked.pilotHint())
                    add(locked.copy(canAutopilot = false).pilotHint())
                    add(locked.copy(landingAvailable = true).pilotHint())
                    addAll(dockActions(locked).map { it.label })
                    addAll(dockActions(locked.copy(landingAvailable = true, thrustOrbFloating = true)).map { it.label })
                    addAll(dockActions(hud.copy(candidateName = "B-612")).map { it.label })
                    addAll(oledReadout(locked).fields.map { it.first })
                    addAll(oledReadout(hud.copy(mode = mode, candidateName = "B-612")).fields.map { it.first })
                }
            }
        }
        for (label in labels) assertFalse("Retired gesture in «$label»", '拇' in label || '捏' in label)
    }

    @Test fun recenteringOverridesNoticesAndRecentSignalsOnAllDisplays() {
        val prompt = "请平视正前方 · 即将校准"
        for (hands in listOf(false, true)) {
            for (phase in listOf(GamePhase.ON_FOOT_SURFACE, GamePhase.LANDED_IDLE, GamePhase.COCKPIT_FLIGHT)) {
                val hud = HudTelemetry(phase = phase, handsPrimary = hands, recentering = true,
                    notice = "信号已丢失", recentTitle = "启航星火", altitudeMeters = 12345)
                assertEquals(prompt, boardingLabel(hud))
                assertEquals(prompt, hud.consoleTitle())
                assertEquals(prompt, oledReadout(hud).fields.first().first)
                if (hands) assertHandHud(hud)
                val done = hud.copy(recentering = false)
                assertEquals(done.notice, oledReadout(done).fields.first().first)
                assertEquals(done.notice, done.consoleTitle())
                assertFalse(boardingLabel(done) == prompt)
            }
        }
        val locked = flight.copy(lockedName = "B-612", lockedDistanceMeters = 1400,
            lockedRadialSpeed = -125.4, speedMetersPerSec = 160, recentering = true)
        val strip = oledReadout(locked)
        assertTrue(strip.em > oledReadout(locked.copy(recentering = false)).em)
        assertEquals(strip.em, oledReadout(locked.copy(handsPrimary = true)).em, .001f)
    }

    @Test fun surfaceDockAlwaysDispatchesBoardAndCollapseAndHidesInTransit() {
        val deck = FlightDeck()
        for (near in listOf(true, false)) {
            var collapsed = 0
            val actions = dockActions(HudTelemetry(canBoard = near), onCollapse = { collapsed++ })
            val label = if (near) "✦ 乘光束登船" else "↩ 回船登船"
            assertEquals(listOf("⟲ 左转", "▲ 前进", "右转 ⟳", label, DOCK_COLLAPSE_LABEL), actions.map { it.label })
            assertTrue(actions.all { it.enabled })
            actions[3].activate(deck)
            assertTrue(deck.input.sample(.016, GamePhase.ON_FOOT_SURFACE).board)
            assertFalse(deck.input.sample(.016, GamePhase.ON_FOOT_SURFACE).board)
            actions.last().activate(deck)
            assertEquals(1, collapsed)
        }
        for (phase in listOf(GamePhase.BOARDING_BEAM, GamePhase.DISEMBARKING)) {
            assertTrue(dockActions(HudTelemetry(phase = phase)).isEmpty())
        }
    }

    @Test fun dockExcludesFloatingOrbAndDispatchesDistinctDeckCallbacks() {
        val deck = FlightDeck()
        val calls = mutableListOf<String>()
        deck.onRecenter = { calls += "instant" }
        deck.onDelayedRecenter = { calls += "delayed" }
        deck.onAssistTakeoff = { calls += "lift" }
        deck.onBrakePulse = { calls += "brake" }
        val idle = flight.copy(phase = GamePhase.LANDED_IDLE, landedBodyId = Solar.home.id,
            nextSuggestedBodyId = Solar.rose.id)
        val idleActions = dockActions(idle)
        assertEquals(listOf("✦ 自动巡航", "开舱下船", "▲ 起飞", "校准坐姿", "面板", DOCK_COLLAPSE_LABEL),
            idleActions.map { it.label })
        assertTrue(idleActions.all { it.enabled })
        assertEquals(listOf(1.95f, 1.65f, 1.2f, 1.35f, 1f, .95f), idleActions.map { it.weight })
        assertEquals(listOf(Gold, Gold, Cyan, Cyan, Paper, Paper), idleActions.map { it.tint })
        assertEquals(Paper, dockActions(idle.copy(journal = Journal(setOf(Solar.home.id))))[1].tint)
        assertTrue(idleActions.none { "球" in it.label })
        deck.onDelayedRecenter()
        for (hud in listOf(idle, flight)) {
            val actions = dockActions(hud, onCollapse = { calls += "collapse" })
            actions.single { it.label == "校准坐姿" }.activate(deck)
            val command = if (hud == idle) "▲ 起飞" else "刹停稳姿"
            actions.single { it.label == command }.activate(deck)
            actions.single { it.label == DOCK_COLLAPSE_LABEL }.activate(deck)
        }
        assertEquals(listOf("delayed", "instant", "lift", "collapse", "instant", "brake", "collapse"), calls)
    }

    @Test fun flightDockAlwaysOffersSixActiveActionsWithoutOrbAndPrioritizesLanding() {
        val manual = flight.copy(nextSuggestedBodyId = Solar.rose.id, handsPrimary = true)
        val locked = manual.copy(lockedName = "B-612", canAutopilot = true)
        val cruise = locked.copy(mode = FlightSubMode.AUTOPILOT_ACCEL)
        val cases = listOf(
            Triple(manual, "开大灯", 1.25f),
            Triple(manual.copy(headlightsOn = true), "关大灯", 1.25f),
            Triple(manual.copy(candidateName = "B-612"), "锁定 B-612", 1.65f),
            Triple(manual.copy(candidateName = "RIDGE-06", landingAvailable = true), "环星 / 降落", 1.55f),
            Triple(locked.copy(candidateName = "RIDGE-06"), "开大灯", 1.25f),
            Triple(cruise, "开大灯", 1.25f),
            Triple(cruise.copy(landingAvailable = true), "环星 / 降落", 1.55f),
            Triple(locked.copy(mode = FlightSubMode.LANDING_ASSIST), "退出环星", 1.55f),
            Triple(manual.copy(lockedName = "B-613"), "开大灯", 1.25f),
            Triple(manual.copy(manualLockAvailable = true), "开大灯", 1.25f),
        )
        for ((hud, secondary, secondaryWeight) in cases) {
            assertHandHud(hud)
            val actions = dockActions(hud)
            val primary = if (hud.mode.automatic) "■ 停巡航" else "✦ 自动巡航"
            assertEquals(listOf(primary, secondary, "刹停稳姿", "校准坐姿", "面板", DOCK_COLLAPSE_LABEL),
                actions.map { it.label })
            assertTrue(actions.all { it.enabled })
            assertTrue(actions.none { "悬浮" in it.label || "推力球" in it.label || "收球" in it.label })
            val weight = if (hud.mode.automatic) 1.75f else 1.85f
            val tint = if (hud.mode.automatic) Coral else Gold
            assertEquals(listOf(weight, secondaryWeight, 1.45f, 1.35f, 1f, .95f), actions.map { it.weight })
            assertEquals(listOf(tint, Cyan, Coral, Cyan, Paper, Paper), actions.map { it.tint })
        }
    }

    @Test fun nearbyHiddenLandmarksOfferOneShotDockingAlongsideManualLanding() {
        val deck = FlightDeck()
        val dock = FlightInputState(autoDockNearby = true)
        val near = flight.copy(handsPrimary = true, landingAvailable = true, nextSuggestedBodyId = Solar.rose.id)
        for (body in listOf(Solar.station, Solar.shadow)) {
            val hud = near.copy(nearbyBodyId = body.id)
            val actions = dockActions(hud)
            assertEquals("✦ 自动停泊", actions[0].label)
            assertTrue(actions[0].enabled)
            assertEquals(Gold, actions[0].tint)
            assertEquals(1.85f, actions[0].weight, .001f)
            assertEquals("环星 / 降落", actions[1].label)
            assertEquals("靠近隐秘地标 · 点「✦ 自动停泊」或「环星 / 降落」", oledReadout(hud).fields.first().first)
            deck.input.actuate(FlightInputState(lift = 1.0), 1.0)
            actions[0].activate(deck)
            assertEquals(dock, deck.input.sample(.016, hud.phase))
            assertEquals(FlightInputState.IDLE, deck.input.sample(.016, hud.phase))
            assertEquals("■ 停巡航", dockActions(hud.copy(mode = FlightSubMode.AUTO_LANDING)).first().label)
            assertEquals("✦ 自动巡航", dockActions(hud.copy(landingAvailable = false)).first().label)
        }
        assertEquals("✦ 自动巡航", dockActions(near.copy(nearbyBodyId = Solar.rose.id)).first().label)
    }

    @Test fun cockpitDockDispatchesCruiseCollapseAndOneShotFlightCommands() {
        val deck = FlightDeck()
        val calls = mutableListOf<String>()
        deck.onBrakePulse = { calls += "brake" }
        deck.onRecenter = { calls += "recenter" }
        deck.input.onPanel = { calls += "panel" }
        fun verify(
            hud: HudTelemetry,
            label: String,
            command: FlightInputState = FlightInputState.IDLE,
            callback: String? = null,
        ) {
            calls.clear()
            val action = dockActions(hud, onCollapse = { calls += "collapse" }).single { it.label == label }
            assertTrue(label, action.enabled)
            action.activate(deck)
            assertEquals(label, listOfNotNull(callback), calls)
            assertEquals(label, command, deck.input.sample(.016, hud.phase))
            assertEquals(label, FlightInputState.IDLE, deck.input.sample(.016, hud.phase))
        }
        val idle = flight.copy(phase = GamePhase.LANDED_IDLE, landedBodyId = Solar.home.id)
        val playing = completeJournal.copy(phase = StoryPhase.FINALE_SYMPHONY)
        for (hud in listOf(idle, flight)) {
            for (noTarget in listOf(hud, hud.copy(journal = playing))) {
                val primary = dockActions(noTarget).first()
                assertEquals("✦ 自动巡航", primary.label)
                assertFalse(primary.enabled)
            }
            verify(hud.copy(nextSuggestedBodyId = Solar.well.id), "✦ 自动巡航",
                FlightInputState(cruiseBodyId = Solar.well.id))
            verify(hud.copy(journal = completeJournal), "✦ 星海合鸣",
                FlightInputState(finale = true, finaleVoyage = true))
            verify(hud, "校准坐姿", callback = "recenter")
            verify(hud, "面板", callback = "panel")
            verify(hud, DOCK_COLLAPSE_LABEL, callback = "collapse")
        }
        verify(idle, "开舱下船", FlightInputState(disembark = true))
        verify(idle.copy(journal = completeJournal, lockedBodyId = Solar.rose.id), "✦ 星海合鸣",
            FlightInputState(finale = true, finaleVoyage = true))
        deck.onTriggerFinale = { calls += "finale" }
        verify(flight.copy(journal = completeJournal), "✦ 星海合鸣", callback = "finale")
        val voyage = flight.copy(journal = playing, mode = FlightSubMode.FINALE_VOYAGE, handsPrimary = true)
        assertHandHud(voyage)
        assertEquals("星海合鸣 · 终章巡礼", oledReadout(voyage).fields.first().first)
        assertEquals("请平视正前方 · 即将校准", oledReadout(voyage.copy(recentering = true)).fields.first().first)
        verify(flight.copy(candidateName = "B-612"), "锁定 B-612", FlightInputState(toggleLock = true))
        val locked = flight.copy(lockedName = "B-612", canAutopilot = true)
        verify(locked.copy(journal = completeJournal), "✦ 自动巡航", FlightInputState(cruiseBodyId = Solar.rose.id))
        for (mode in FlightSubMode.entries.filter { it.automatic }) {
            verify(locked.copy(mode = mode), "■ 停巡航", FlightInputState(toggleAutopilot = true))
        }
        verify(locked.copy(landingAvailable = true), "环星 / 降落", FlightInputState(toggleLanding = true))
        verify(locked.copy(mode = FlightSubMode.LANDING_ASSIST), "退出环星", FlightInputState(toggleLanding = true))
        verify(flight, "开大灯", FlightInputState(toggleHeadlights = true))
        verify(flight.copy(headlightsOn = true), "关大灯", FlightInputState(toggleHeadlights = true))
        verify(flight, "刹停稳姿", callback = "brake")
    }

    @Test fun finaleVoyageCancelsThrustPulsesWhileKeyboardFinaleStaysManual() {
        val input = FlightDeck().input
        val voyage = FlightInputState(finale = true, finaleVoyage = true)
        input.actuate(FlightInputState(lift = 1.0), 1.0)
        input.triggerFinaleVoyage()
        assertEquals(voyage, input.sample(.016))
        assertEquals(FlightInputState.IDLE, input.sample(.016))
        input.actuate(voyage.copy(forward = 1.0), 1.0)
        assertEquals(voyage, input.sample(.016))
        assertEquals(FlightInputState.IDLE, input.sample(.016))
        assertTrue(input.handleKey(KeyEvent.KEYCODE_N, KeyEvent.ACTION_DOWN))
        assertEquals(FlightInputState(finale = true), input.sample(.016))
        assertTrue(input.handleKey(KeyEvent.KEYCODE_N, KeyEvent.ACTION_UP))
        assertEquals(FlightInputState.IDLE, input.sample(.016))
    }

    @Test fun finaleCeremonyProgressesThroughThreeActsWithSecretCluesAndEpilogueDismissal() {
        val exploring = flight.copy(journal = completeJournal)
        val playing = exploring.copy(journal = completeJournal.copy(phase = StoryPhase.FINALE_SYMPHONY))
        val roaming = exploring.copy(journal = completeJournal.copy(phase = StoryPhase.FREE_ROAM))
        assertNull(finaleCeremonyState(exploring))
        assertNull(finaleCeremonyState(roaming))

        fun at(tenths: Int) = requireNotNull(finaleCeremonyState(playing.copy(finaleElapsedTenths = tenths)))
        for ((tenths, lit) in listOf(0 to 1, 13 to 1, 14 to 2, 28 to 3, 60 to 5, 67 to 6, 79 to 6)) {
            val overture = at(tenths)
            assertEquals(FinaleAct.OVERTURE, overture.act)
            assertEquals(List(6) { it < lit }, overture.badges.map { it.lit })
            assertFalse(overture.showDismiss)
            assertFalse(overture.showReplay)
        }
        assertEquals(at(0), finaleCeremonyState(roaming.copy(finaleElapsedTenths = 0)))
        for (tenths in listOf(80, 120, 179)) {
            assertNull(finaleCeremonyState(playing.copy(finaleElapsedTenths = tenths)))
            assertNull(finaleCeremonyState(roaming.copy(finaleElapsedTenths = tenths)))
        }
        val poem = at(210)
        assertEquals(FinaleAct.POEM, at(180).act)
        assertEquals(FinaleAct.POEM, poem.act)
        assertEquals(FinaleAct.POEM, at(249).act)
        assertEquals(Signals.CLOSING_LINE, poem.body)
        assertFalse(poem.showDismiss)
        assertFalse(poem.showReplay)
        assertEquals(poem, finaleCeremonyState(playing.copy(concertSeconds = 21)))
        assertEquals(poem, finaleCeremonyState(roaming.copy(finaleElapsedTenths = 210)))

        val epilogue = roaming.copy(finaleEpilogueVisible = true)
        fun clue(vararg secrets: String): String {
            val journal = epilogue.journal.copy(discovered = completeJournal.discovered + secrets)
            val card = requireNotNull(finaleCeremonyState(epilogue.copy(journal = journal)))
            assertEquals(FinaleAct.EPILOGUE, card.act)
            assertTrue(card.showDismiss)
            assertTrue(card.showReplay)
            return requireNotNull(card.secretHint)
        }
        val neither = clue()
        assertTrue("0/2" in neither && "第 44 次日落站" in neither && "B-613" in neither)
        val stationOnly = clue(Solar.station.id)
        assertTrue("1/2" in stationOnly && "B-613" in stationOnly)
        val shadowOnly = clue(Solar.shadow.id)
        assertTrue("1/2" in shadowOnly && "四十四次日落" in shadowOnly)
        val both = clue(Solar.station.id, Solar.shadow.id)
        assertTrue("2/2" in both && "100%" in both)
        assertNull(finaleCeremonyState(epilogue.copy(finaleEpilogueVisible = false)))
    }

    @Test fun collapsibleDockDefaultsCollapsedAndFormatsMinimalPill() {
        val cockpit = DockFoldState(initialExpanded = true)
        assertTrue(cockpit.expanded)
        cockpit.collapse()
        assertFalse(cockpit.expanded)
        val fold = DockFoldState()
        assertFalse(fold.expanded)
        fold.expand()
        assertTrue(fold.expanded)
        fold.collapse()
        assertFalse(fold.expanded)
        fold.toggle()
        assertTrue(fold.expanded)
        fold.toggle()
        assertFalse(fold.expanded)

        assertEquals(DOCK_EXPAND_LABEL, collapsedDockPillLabel(flight))
        assertEquals(DOCK_EXPAND_LABEL, collapsedDockPillLabel(flight.copy(phase = GamePhase.LANDED_IDLE)))
        assertEquals(DOCK_EXPAND_LABEL, collapsedDockPillLabel(HudTelemetry(phase = GamePhase.ON_FOOT_SURFACE)))
        val uncollected = HudTelemetry(
            phase = GamePhase.ON_FOOT_SURFACE,
            canBoard = true,
            signalId = Solar.rose.id,
            signalHeading = "↗",
            signalMeters = 18,
        )
        assertEquals("↗ 玻璃罩玫瑰 18m  |  $DOCK_EXPAND_LABEL", collapsedDockPillLabel(uncollected))
        assertEquals(
            "✦ 倾听共鸣  |  $DOCK_EXPAND_LABEL",
            collapsedDockPillLabel(uncollected.copy(canReceive = true, signalMeters = 3)),
        )
        assertEquals(
            DOCK_EXPAND_LABEL,
            collapsedDockPillLabel(uncollected.copy(journal = Journal(setOf(Solar.rose.id)))),
        )
        assertEquals(
            "请平视正前方 · 即将校准",
            collapsedDockPillLabel(uncollected.copy(recentering = true)),
        )
    }

    @Test fun palmMicroMenuOffersEnrichedPhaseActionsWithoutFloatingOrb() {
        val deck = FlightDeck()
        val calls = mutableListOf<String>()
        deck.onAssistTakeoff = { calls += "takeoff" }
        deck.onBrakePulse = { calls += "brake" }
        deck.onToggleGuide = { calls += "guide" }
        deck.onDelayedRecenter = { calls += "recenter" }
        deck.input.onPanel = { calls += "panel" }

        val surfaceNear = palmMenuActions(HudTelemetry(phase = GamePhase.ON_FOOT_SURFACE, canBoard = true))
        assertEquals(listOf("登船", "教学", "校准", "面板"), surfaceNear.map { it.label })
        assertTrue(surfaceNear.all { it.enabled })

        val surfaceCollect = palmMenuActions(
            HudTelemetry(phase = GamePhase.ON_FOOT_SURFACE, handsPrimary = true, canBoard = false, canReceive = true),
        )
        assertEquals(listOf("✦ 倾听共鸣", "回船", "教学", "校准", "面板"), surfaceCollect.map { it.label })
        assertTrue(surfaceCollect.all { it.enabled })
        surfaceCollect.first().activate(deck)
        assertTrue(deck.input.sample(.016, GamePhase.ON_FOOT_SURFACE).collect)
        assertHandHud(HudTelemetry(phase = GamePhase.ON_FOOT_SURFACE, handsPrimary = true, canReceive = true))

        val surfaceFar = palmMenuActions(HudTelemetry(phase = GamePhase.ON_FOOT_SURFACE, canBoard = false))
        assertEquals(listOf("回船", "教学", "校准", "面板"), surfaceFar.map { it.label })
        assertTrue(surfaceFar.all { it.enabled })
        surfaceFar[0].activate(deck)
        assertTrue(deck.input.sample(.016, GamePhase.ON_FOOT_SURFACE).board)
        surfaceFar[1].activate(deck)
        surfaceFar[2].activate(deck)
        surfaceFar[3].activate(deck)
        assertEquals(listOf("guide", "recenter", "panel"), calls)

        calls.clear()
        val landed = palmMenuActions(HudTelemetry(phase = GamePhase.LANDED_IDLE))
        assertEquals(listOf("起飞", "下船", "校准", "面板"), landed.map { it.label })
        assertTrue(landed.all { it.enabled })
        landed[0].activate(deck)
        landed[1].activate(deck)
        assertEquals(listOf("takeoff"), calls)
        assertTrue(deck.input.sample(.016, GamePhase.LANDED_IDLE).disembark)

        calls.clear()
        val flying = palmMenuActions(flight)
        assertEquals(listOf("环星 / 降落", "大灯", "刹停稳姿", "校准", "面板"), flying.map { it.label })
        assertFalse(flying[0].enabled)
        assertTrue(flying.drop(1).all { it.enabled })
        flying[2].activate(deck)
        assertEquals(listOf("brake"), calls)
        assertEquals("关灯", palmMenuActions(flight.copy(headlightsOn = true))[1].label)
        assertEquals("锁定", palmMenuActions(flight.copy(candidateName = "B-612"))[1].label)
        assertEquals("巡航", palmMenuActions(flight.copy(lockedName = "B-612", canAutopilot = true))[1].label)
        assertEquals("停巡航", palmMenuActions(flight.copy(
            lockedName = "B-612", canAutopilot = true, mode = FlightSubMode.AUTOPILOT_ACCEL,
        ))[1].label)
        val landingAssist = palmMenuActions(flight.copy(mode = FlightSubMode.LANDING_ASSIST))
        assertEquals("退出环星", landingAssist[0].label)
        assertTrue(landingAssist[0].enabled)

        for (phase in listOf(GamePhase.BOARDING_BEAM, GamePhase.DISEMBARKING)) {
            assertTrue(palmMenuActions(HudTelemetry(phase = phase)).isEmpty())
        }
        for (phase in GamePhase.entries) {
            assertTrue(palmMenuActions(HudTelemetry(phase = phase)).none { "球" in it.label })
        }
    }

    @Test fun cruisePrioritizesLockableDestinationsAndSkipsTheLandedBody() {
        val suggested = flight.copy(nextSuggestedBodyId = Solar.well.id)
        assertEquals(Solar.well.id, resolvedCruiseTargetId(suggested))
        assertEquals(Solar.ring.id, resolvedCruiseTargetId(suggested.copy(lockedBodyId = Solar.ring.id)))
        assertEquals(Solar.rose.id, resolvedCruiseTargetId(suggested.copy(lockedName = Solar.rose.displayName)))
        for (hidden in listOf(Solar.station, Solar.shadow)) {
            val locked = suggested.copy(lockedBodyId = hidden.id, lockedName = Solar.rose.displayName)
            assertEquals(Solar.well.id, resolvedCruiseTargetId(locked))
            assertNull(resolvedCruiseTargetId(locked.copy(nextSuggestedBodyId = hidden.id)))
        }
        val landed = suggested.copy(phase = GamePhase.LANDED_IDLE, landedBodyId = Solar.home.id,
            lockedBodyId = Solar.home.id)
        assertEquals(Solar.well.id, resolvedCruiseTargetId(landed))
        assertNull(resolvedCruiseTargetId(landed.copy(nextSuggestedBodyId = Solar.home.id)))
        assertNull(resolvedCruiseTargetId(flight))
        assertNull(resolvedCruiseTargetId(flight.copy(journal = completeJournal)))
    }

    @Test fun suggestionsFollowQuestOrderAndLeaveTheFinalLocalSignalToExplore() {
        val order = listOf(Solar.rose, Solar.twilight, Solar.well, Solar.ring, Solar.ridge, Solar.home).map { it.id }
        for ((index, id) in order.withIndex()) {
            val journal = Journal(order.take(index).toSet())
            assertEquals(id, nextSuggestedBodyId(journal, null))
            assertEquals(order.getOrNull(index + 1), nextSuggestedBodyId(journal, id))
        }
        assertNull(nextSuggestedBodyId(completeJournal, null))
        assertNull(nextSuggestedBodyId(completeJournal, Solar.home.id))
    }

    @Test fun pickerMarksCurrentAndRecommendedWorldsAndHidesTheLandingMarkerInFlight() {
        for (phase in listOf(GamePhase.LANDED_IDLE, GamePhase.ON_FOOT_SURFACE)) {
            val here = HudTelemetry(phase = phase, landedBodyId = Solar.home.id, lockedBodyId = Solar.well.id,
                nextSuggestedBodyId = Solar.rose.id)
            val chips = planetPickerChips(here)
            val current = chips.single { it.currentLanded }
            assertEquals(Solar.home.id, current.bodyId)
            assertEquals("·撒哈拉", current.label)
            assertEquals(Solar.well.id, chips.single { it.selected }.bodyId)
            assertEquals(Solar.rose.id, chips.single { it.recommended }.bodyId)
            val collected = planetPickerChips(here.copy(journal = Journal(setOf(Solar.home.id, Solar.rose.id))))
            assertEquals("✓撒哈拉", collected.single { it.currentLanded }.label)
            assertTrue(collected.none { it.recommended })
        }
        val airborne = planetPickerChips(flight.copy(landedBodyId = Solar.home.id))
        assertTrue(airborne.none { it.currentLanded })
        assertEquals("撒哈拉", airborne.single { it.bodyId == Solar.home.id }.label)
    }

    @Test fun pickerListsOnlyLockableWorldsAndTracksDiscoveryIndependentlyOfSelection() {
        val worlds = Solar.bodies.filter { it.lockable }
        val labels = listOf("点灯人", "玫瑰B612", "撒哈拉", "麦田井", "碎星环", "苍蓝星")
        assertEquals(listOf(Solar.twilight, Solar.rose, Solar.home, Solar.well, Solar.ring, Solar.ridge), worlds)
        assertEquals(labels, worlds.map(::planetShortLabel))
        val initial = planetPickerChips(flight)
        assertEquals(worlds.map { it.id }, initial.map { it.bodyId })
        assertEquals(labels, initial.map { it.label })
        assertTrue(initial.none { it.discovered || it.selected })
        assertTrue(planetPickerChips(flight.copy(lockedName = Solar.shadow.displayName)).none { it.selected })

        val deck = FlightDeck()
        for ((index, body) in worlds.withIndex()) {
            val chip = initial[index]
            deck.input.selectTarget(chip.bodyId)
            assertEquals(FlightInputState(lockBodyId = body.id), deck.input.sample(.016))
            assertEquals(FlightInputState.IDLE, deck.input.sample(.016))
            val locked = flight.copy(handsPrimary = true, lockedName = body.displayName, canAutopilot = true)
            assertHandHud(locked)
            assertHandHud(flight.copy(handsPrimary = true, candidateName = body.displayName))
            assertEquals(chip.copy(selected = true), planetPickerChips(locked).single { it.selected })

            val discovered = Journal(setOf(body.id, Solar.shadow.id))
            val chips = planetPickerChips(locked.copy(journal = discovered))
            assertEquals(6, chips.size)
            assertEquals(chip.copy(label = "✓${labels[index]}", selected = true, discovered = true),
                chips.single { it.discovered })
            assertTrue(chips.filterNot { it.discovered }.none { it.selected || it.label.startsWith("✓") })
            assertHandText(chips[index].label)
        }
        val complete = planetPickerChips(flight.copy(journal = completeJournal))
        assertEquals(labels.map { "✓$it" }, complete.map { it.label })
        assertTrue(complete.all { it.discovered && !it.selected })
    }

    @Test fun skyTapsExcludeHiddenBodiesTheSurfaceAndAllUnseatedPhases() {
        val seated = setOf(GamePhase.LANDED_IDLE, GamePhase.COCKPIT_FLIGHT)
        for (phase in GamePhase.entries) for (body in Solar.bodies) {
            val far = body.radius * 20.0
            val expected = phase in seated && body.lockable
            assertEquals("$phase ${body.id}", expected, planetTapEnabled(phase, body, far, null))
            assertEquals(expected, planetTapEnabled(phase, body, far, Solar.station.id))
            assertFalse(planetTapEnabled(phase, body, far, body.id))
            assertFalse(planetTapEnabled(phase, body, body.radius * 1.64, null))
            assertEquals(expected, planetTapEnabled(phase, body, body.radius * 1.66, null))
        }
        val boundary = Solar.well.radius + Solar.well.radius * 0.65
        for (phase in seated) {
            assertFalse(planetTapEnabled(phase, Solar.well, boundary - 1e-9, Solar.home.id))
            assertTrue(planetTapEnabled(phase, Solar.well, boundary + 0.001, Solar.home.id))
        }
    }

    @Test fun skyTapTargetsHaveUniqueValidNamesAndAnAngularSizeFloor() {
        assertEquals(16.0, PLANET_TAP_SHELL_METERS, 0.0)
        val worlds = Solar.bodies.filter { it.lockable }
        val names = worlds.map(::planetTapTriggerName)
        assertEquals(6, names.toSet().size)
        assertTrue(names.all { it.matches(Regex("PlanetTap_[a-zA-Z0-9_]+")) })
        assertEquals("PlanetTap_planet_rose_2", planetTapTriggerName(Solar.rose.copy(id = "planet-rose-2")))
        for (body in worlds) {
            assertEquals("PlanetTap_${body.id}", planetTapTriggerName(body))
            val radius = body.radius
            assertEquals(10.8f, planetTapTriggerScale(radius, radius * 2), .0001f)
            assertEquals(5.4f, planetTapTriggerScale(radius, radius * 4), .0001f)
            assertEquals(1.35f, planetTapTriggerScale(radius, radius * 16), .0001f)
            assertEquals(1.35f, planetTapTriggerScale(radius, radius * 100), .0001f)
        }
    }

    @Test fun dockPulsesUseGentleTakeoffAndBoundedBraking() {
        assertEquals(0.54, TAKEOFF_ASSIST_LIFT, 0.0)
        assertEquals(1.4, TAKEOFF_ASSIST_SECONDS, 0.0)
        assertEquals(2.2, BRAKE_PULSE_SECONDS, 0.0)
    }

    @Test fun landmarkStoryCardFormatsUncollectedAndCollectedStatesWithQuestHints() {
        assertNull(landmarkCardState(HudTelemetry()))

        val far = landmarkCardState(HudTelemetry(
            phase = GamePhase.ON_FOOT_SURFACE,
            signalId = Solar.rose.id,
            signalMeters = 8,
            canReceive = false,
        ))!!
        assertFalse(far.collected)
        assertFalse(far.canCollectNow)
        assertNull(far.collectCtaLabel)
        assertEquals("再走近 3 m 即可触碰共鸣", far.approachHint)
        assertEquals(Signals.byId.getValue(Solar.rose.id).prelude, far.body)

        val near = landmarkCardState(HudTelemetry(
            phase = GamePhase.ON_FOOT_SURFACE,
            signalId = Solar.rose.id,
            signalMeters = 4,
            canReceive = true,
        ))!!
        assertFalse(near.collected)
        assertTrue(near.canCollectNow)
        assertEquals("✦ 触碰共鸣 · 倾听《玫瑰星露》", near.collectCtaLabel)
        assertNull(near.approachHint)

        val collected = landmarkCardState(HudTelemetry(
            phase = GamePhase.ON_FOOT_SURFACE,
            signalId = Solar.rose.id,
            signalMeters = 3,
            journal = Journal(discovered = setOf(Solar.home.id, Solar.rose.id)),
            soloSignalId = Solar.rose.id,
        ))!!
        assertTrue(collected.collected)
        assertEquals("✦ 星辰记忆已唤醒 (2/6) · 《玫瑰星露》", collected.header)
        assertTrue(collected.instrument.contains("八音盒"))
        assertEquals(Signals.byId.getValue(Solar.rose.id).story, collected.body)
        assertTrue(collected.quote.orEmpty().contains(Signals.byId.getValue(Solar.rose.id).note))
        assertTrue(collected.nextQuestHint.orEmpty().startsWith("✦ 下一站航向："))
        assertTrue(collected.nextQuestHint.orEmpty().contains("AST-329"))
        assertTrue(collected.canReplaySolo)
        assertTrue(collected.soloActive)

        val hiddenCard = landmarkCardState(HudTelemetry(
            phase = GamePhase.ON_FOOT_SURFACE,
            signalId = Solar.station.id,
            journal = Journal(discovered = setOf(Solar.station.id)),
        ))!!
        assertTrue(hiddenCard.collected)
        assertFalse(hiddenCard.canReplaySolo)
    }
}
