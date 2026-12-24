package com.b612.echoes

import com.b612.echoes.content.boardingLabel
import com.b612.echoes.content.dockActions
import com.b612.echoes.content.flightGuideStages
import com.b612.echoes.content.gestureGuidePage
import com.b612.echoes.content.gestureGuideTrack
import com.b612.echoes.content.guideStagesFor
import com.b612.echoes.content.oledReadout
import com.b612.echoes.content.planetPickerChips
import com.b612.echoes.content.planetShortLabel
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
import com.b612.echoes.physics.Vec
import com.b612.echoes.platform.SavedProgress
import com.b612.echoes.scene.BRAKE_PULSE_SECONDS
import com.b612.echoes.scene.GestureDemoMode
import com.b612.echoes.scene.GestureGuideTrack
import com.b612.echoes.scene.HudTelemetry
import com.b612.echoes.scene.PLANET_TAP_SHELL_METERS
import com.b612.echoes.scene.SceneCleanup
import com.b612.echoes.scene.TAKEOFF_ASSIST_LIFT
import com.b612.echoes.scene.TAKEOFF_ASSIST_SECONDS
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
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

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
            val distant = ShipFlightPhysics.approachingBody(body, 220.0).copy(bodies = state.bodies)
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
        deck.publish(flight.copy(journal = journal.copy(phase = StoryPhase.FREE_ROAM)))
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
        assertHandText(t.pilotHint())
        oledReadout(t).fields.forEach { (label, _) -> assertHandText(label) }
        dockActions(t).forEach { assertHandText(it.label) }
        planetPickerChips(t).forEach { assertHandText(it.label) }
    }

    @Test fun bothGestureGuideTracksUseOnlyHandControls() {
        assertEquals(listOf(
            "地表探索" to "陆地移动与登船",
        ), surfaceGuideStages.map { it.pill to it.title })
        assertEquals(listOf(
            "1 飞行" to "垂直起飞与方向控制",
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

    @Test fun guideRowsCoverEveryDemoAndKeepTrackCyclingIsolated() {
        val surfacePages = surfaceGuideStages.map { stage -> stage.gestures.map { it.demoMode } }
        val flightPages = flightGuideStages.map { stage -> stage.gestures.map { it.demoMode } }
        assertEquals(listOf(
            listOf(GestureDemoMode.SURFACE_TELEPORT, GestureDemoMode.RIGHT_THUMBS_UP, GestureDemoMode.LEFT_PALM_MENU),
        ), surfacePages)
        assertEquals(listOf(
            listOf(GestureDemoMode.LEFT_THROTTLE, GestureDemoMode.RIGHT_THUMBS_UP, GestureDemoMode.RIGHT_FLOATING_ORB),
            listOf(GestureDemoMode.RIGHT_THUMBS_UP, GestureDemoMode.LEFT_THROTTLE, GestureDemoMode.LEFT_PALM_MENU),
            listOf(GestureDemoMode.LEFT_PALM_MENU, GestureDemoMode.RIGHT_FLOATING_ORB, GestureDemoMode.SURFACE_TELEPORT),
        ), flightPages)
        assertEquals(GestureDemoMode.entries.toSet(), (surfacePages + flightPages).flatten().toSet())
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
    }

    @Test fun handGuideSeparatesSurfaceAndFlightTracksAndTeachesVerticalTakeoff() {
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
        assertEquals(surfaceControls, "${walk.gesture}，${walk.result}")
        val (lift, steer, orb) = flightGuideStages[gestureGuidePage(seated)].gestures
        assertEquals(takeoffControls, "${lift.gesture}。${lift.result}")
        assertEquals("右手握拳轻移，左右转向，上下俯仰", steer.gesture)
        assertEquals("零滚转防晕，张开右手停止操控", steer.result)
        assertTrue((orb.gesture + orb.result).startsWith(orbControls))
        val (target, speed) = flightGuideStages[gestureGuidePage(cruising)].gestures
        assertEquals(navigationControls, "${target.gesture}，${target.result}。")
        assertEquals("左手握拳前推加速，后拉减速", speed.gesture)
        assertEquals(brakeControls, "${speed.result}。")
        val descend = flightGuideStages[gestureGuidePage(landing)].gestures.first()
        assertTrue("「降落模式」" in descend.gesture)
        assertTrue("「退出降落」" in descend.result)
        assertTrue("左手握拳下压" in flightGuideStages[gestureGuidePage(landing)].gestures[1].gesture)
    }

    private val takeoffControls = "双手放低休息不误触，抬至胸前握拳。左手轻提起飞，下压缓降"
    private val steeringControls = "右手握拳轻移，左右转向，上下俯仰，零滚转防晕"
    private val navigationControls = "直点天上星球或点「选星球」锁定目标，再点「自动巡航」平滑飞往目标。"
    private val brakeControls = "随时点「刹停稳姿」立刻停转，稳住速度。"
    private val orbControls = "右侧悬浮六向球：视线或伸手抓住中心金球向任意 6 轴拖动"
    private val surfaceControls = "点正前方按钮（左转 / 前进 / 右转 / 登船），或左手握拳前后走、右手握拳左右转"

    @Test fun handSettingsCoverBothMovementModesAndTheThrustOrb() {
        val reference = HAND_GESTURE_QUICK_REFERENCE.lines()
        reference.forEach(::assertHandText)
        assertTrue(reference.containsAll(listOf(
            "$takeoffControls，前推加速，后拉减速。", "$steeringControls。", navigationControls, brakeControls,
            orbControls, surfaceControls, "翻左手掌打开菜单。",
        )))
        for (smooth in listOf(false, true)) {
            val hint = settingsMovementHint(smoothMovement = smooth, handsPrimary = true)
            assertHandText(hint)
            assertTrue(surfaceControls in hint)
            assertTrue((if (smooth) "平滑行走" else "选点闪现") in hint)
        }
    }

    @Test fun handBoardingPromptsCoverMovementBeamSignalsAndFinale() {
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
            beacon.copy(canBoard = true) to "↗ 飞船 6 m · 点光束登船",
            beacon to "↑ 信标 12 m  ·  ↗ 飞船 6 m",
            pier.copy(settings = ExplorationSettings(smoothMovement = true)) to compass,
            pier.copy(shipDirection = "") to "左手握拳前后走 · 右手握拳左右转",
            pier to compass,
            beacon.copy(journal = completeJournal.copy(phase = StoryPhase.FREE_ROAM)) to compass,
        )
        for ((hud, expected) in cases) {
            assertHandHud(hud)
            assertEquals(expected, boardingLabel(hud))
        }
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
            locked.copy(landingAvailable = true) to "点「降落模式」辅助着陆",
            locked to "已锁定 B-612 · 点「自动巡航」",
            manual.copy(lockedName = "SUN-44") to "锁定 SUN-44",
            manual.copy(candidateName = "B-612") to "点「锁定 B-612」",
            manual.copy(candidateName = "RIDGE-06") to "点「锁定 RIDGE-06」",
            manual to "点「选星球」或直点星球锁定",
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
        for (tracked in listOf(true, false)) {
            val hud = idle.copy(handsTracked = tracked)
            assertHandHud(hud)
            assertEquals("左手握拳向上提起飞 · 开舱下船", oledReadout(hud).fields.last().first)
        }
        val trackedOnly = idle.copy(handsPrimary = false, handsTracked = true)
        assertEquals("左手握拳向上提起飞 · 开舱下船", oledReadout(trackedOnly).fields.last().first)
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
        val descend = "左手握拳下压或抓住中心金球向下拖动缓降，松手悬停。点「退出降落」恢复手动。"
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
        assertTrue("按住 T" in boardingLabel(HudTelemetry()))
        assertTrue("F 登船" in boardingLabel(HudTelemetry(canBoard = true)))
        assertEquals("按住 T 选择落点，松开闪现。J 跳跃，V 切换移动方式。",
            settingsMovementHint(smoothMovement = false, handsPrimary = false))
        assertEquals("用 WASD 行走，方向键转向。J 跳跃，V 切换移动方式。",
            settingsMovementHint(smoothMovement = true, handsPrimary = false))
        assertEquals("TAB · B-612", oledReadout(flight.copy(candidateName = "B-612")).fields.first().first)
        assertEquals("FLIGHT", oledReadout(flight).fields.first().first)
        assertEquals("LOCK B-612", oledReadout(flight.copy(lockedName = "B-612", canAutopilot = true)).fields.first().first)
        assertEquals("L · 降落模式", oledReadout(flight.copy(landingAvailable = true)).fields.first().first)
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

    @Test fun surfaceDockAlwaysDispatchesBoardAndHidesInTransit() {
        val deck = FlightDeck()
        for (near in listOf(true, false)) {
            val actions = dockActions(HudTelemetry(canBoard = near))
            val label = if (near) "✦ 乘光束登船" else "↩ 回船登船"
            assertEquals(listOf("⟲ 左转", "▲ 前进", "右转 ⟳", label), actions.map { it.label })
            assertTrue(actions.all { it.enabled })
            actions.last().activate(deck)
            assertTrue(deck.input.sample(.016, GamePhase.ON_FOOT_SURFACE).board)
            assertFalse(deck.input.sample(.016, GamePhase.ON_FOOT_SURFACE).board)
        }
        for (phase in listOf(GamePhase.BOARDING_BEAM, GamePhase.DISEMBARKING)) {
            assertTrue(dockActions(HudTelemetry(phase = phase)).isEmpty())
        }
    }

    @Test fun dockKeepsInstantRecenterCenteredAndDispatchesDistinctDeckCallbacks() {
        val deck = FlightDeck()
        val calls = mutableListOf<String>()
        deck.onRecenter = { calls += "instant" }
        deck.onDelayedRecenter = { calls += "delayed" }
        deck.onAssistTakeoff = { calls += "lift" }
        deck.onBrakePulse = { calls += "brake" }
        val idle = flight.copy(phase = GamePhase.LANDED_IDLE)
        assertEquals(listOf("▲ 垂直起飞", "悬浮六向球", "校准坐姿", "教学", "开舱下船"),
            dockActions(idle).map { it.label })
        val idleActions = dockActions(idle)
        assertTrue(idleActions.all { it.enabled })
        assertEquals(listOf(1.8f, 1.8f, 1.5f, 1.4f, 2.2f), idleActions.map { it.weight })
        assertEquals(listOf(Gold, Paper, Cyan, Paper, Paper), idleActions.map { it.tint })
        assertEquals("收推力球", dockActions(idle.copy(thrustOrbFloating = true))[1].label)
        val idleCenter = idleActions.indexOfFirst { it.label == "校准坐姿" }
        assertEquals(idleActions.take(idleCenter).sumOf { it.weight.toDouble() },
            idleActions.drop(idleCenter + 1).sumOf { it.weight.toDouble() }, .0001)
        deck.onDelayedRecenter()
        for (hud in listOf(idle, flight)) {
            val actions = dockActions(hud)
            actions.single { it.label == "校准坐姿" }.activate(deck)
            val command = if (hud == idle) "▲ 垂直起飞" else "刹停稳姿"
            actions.single { it.label == command }.activate(deck)
        }
        assertEquals(listOf("delayed", "instant", "lift", "instant", "brake"), calls)
    }

    @Test fun flightDockAlwaysOffersSixActiveActionsAndPrioritizesLanding() {
        val locked = flight.copy(lockedName = "B-612", canAutopilot = true)
        val cruise = locked.copy(mode = FlightSubMode.AUTOPILOT_ACCEL)
        val cases = listOf(
            Triple(flight, "选星球", "选目标"),
            Triple(flight.copy(candidateName = "B-612"), "锁定 B-612", "选目标"),
            Triple(flight.copy(candidateName = "RIDGE-06"), "锁定 RIDGE-06", "选目标"),
            Triple(locked, "换星球", "自动巡航"),
            Triple(cruise, "换星球", "停巡航"),
            Triple(cruise.copy(landingAvailable = true), "换星球", "降落模式"),
            Triple(locked.copy(mode = FlightSubMode.LANDING_ASSIST), "换星球", "退出降落"),
            Triple(flight.copy(lockedName = "B-613"), "换星球", "选目标"),
            Triple(flight.copy(manualLockAvailable = true), "选星球", "选目标"),
        )
        for ((state, target, nav) in cases) for (floating in listOf(false, true)) {
            val hud = state.copy(handsPrimary = true, thrustOrbFloating = floating)
            assertHandHud(hud)
            val actions = dockActions(hud)
            val orb = if (floating) "收球" else "悬浮球"
            assertEquals(listOf(target, nav, "刹停稳姿", orb, "校准坐姿", "面板"), actions.map { it.label })
            assertTrue(actions.all { it.enabled })
            val targetWeight = if (hud.candidateName == null) 1.45f else 2.3f
            assertEquals(listOf(targetWeight, 1.65f, 1.65f, 1.25f, 1.55f, .95f), actions.map { it.weight })
            assertEquals(listOf(Cyan, Gold, Coral, Paper, Cyan, Paper), actions.map { it.tint })
        }
    }

    @Test fun flightDockDispatchesPickerCallbacksAndOneShotFlightCommands() {
        val deck = FlightDeck()
        val calls = mutableListOf<String>()
        deck.onBrakePulse = { calls += "brake" }
        deck.onToggleThrustOrb = { calls += "orb" }
        deck.onRecenter = { calls += "recenter" }
        deck.input.onPanel = { calls += "panel" }
        fun verify(hud: HudTelemetry, label: String, expected: List<String>, command: FlightInputState = FlightInputState.IDLE) {
            calls.clear()
            val actions = dockActions(hud,
                onTogglePicker = { calls += "toggle" },
                onOpenPicker = { calls += "open" },
                onClosePicker = { calls += "close" },
            )
            actions.single { it.label == label }.activate(deck)
            assertEquals(label, expected, calls)
            assertEquals(label, command, deck.input.sample(.016))
            assertEquals(label, FlightInputState.IDLE, deck.input.sample(.016))
        }
        val candidate = flight.copy(candidateName = "B-612")
        val locked = flight.copy(lockedName = "B-612", canAutopilot = true)
        val cruise = locked.copy(mode = FlightSubMode.AUTOPILOT_BRAKE)
        verify(flight, "选星球", listOf("toggle"))
        verify(flight, "选目标", listOf("open"))
        verify(candidate, "锁定 B-612", listOf("close"), FlightInputState(toggleLock = true))
        verify(candidate, "选目标", listOf("open"))
        verify(locked, "换星球", listOf("toggle"))
        verify(locked, "自动巡航", listOf("close"), FlightInputState(toggleAutopilot = true))
        verify(cruise, "停巡航", listOf("close"), FlightInputState(toggleAutopilot = true))
        verify(cruise.copy(landingAvailable = true), "降落模式", listOf("close"), FlightInputState(toggleLanding = true))
        verify(locked.copy(mode = FlightSubMode.LANDING_ASSIST), "退出降落", listOf("close"),
            FlightInputState(toggleLanding = true))
        verify(flight, "刹停稳姿", listOf("brake"))
        verify(flight, "悬浮球", listOf("orb"))
        verify(flight.copy(thrustOrbFloating = true), "收球", listOf("orb"))
        verify(flight, "校准坐姿", listOf("recenter"))
        verify(flight, "面板", listOf("close", "panel"))

        calls.clear()
        dockActions(flight, onTogglePicker = { calls += "toggle" })[1].activate(deck)
        assertEquals(listOf("toggle"), calls)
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
        // Well's 40 m radius gives an exactly representable 26 m exclusion boundary.
        for (phase in seated) {
            assertFalse(planetTapEnabled(phase, Solar.well, 66.0, Solar.home.id))
            assertTrue(planetTapEnabled(phase, Solar.well, 66.001, Solar.home.id))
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
        assertEquals(0.62, TAKEOFF_ASSIST_LIFT, 0.0)
        assertEquals(1.4, TAKEOFF_ASSIST_SECONDS, 0.0)
        assertEquals(2.2, BRAKE_PULSE_SECONDS, 0.0)
    }
}
