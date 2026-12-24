package com.b612.echoes

import com.b612.echoes.content.boardingLabel
import com.b612.echoes.content.oledReadout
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
import com.b612.echoes.scene.HudTelemetry
import com.b612.echoes.scene.SceneCleanup
import com.b612.echoes.scene.pilotCandidate
import com.b612.echoes.scene.previewName
import com.b612.echoes.ui.FlightDeck
import com.b612.echoes.ui.pilotHint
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

    // Match isolated shortcut letters, including "按住 Q", "L ·" and "E 起飞", without
    // treating instrument labels (ALT, DIST, SPD, RAD) or names like SUN-44 as keys.
    private val shortcut = Regex("""(?i)(?<![a-z])(?:tab|[tfeqlphnjv])(?![a-z])|空格""")
    private val completeJournal = Journal(Signals.primary.map { it.id }.toSet())

    private fun assertHandHud(t: HudTelemetry) {
        assertTrue(t.handsPrimary)
        val labels = listOf(boardingLabel(t), t.pilotHint()) + oledReadout(t).fields.map { it.first }
        for (label in labels) assertFalse("Keyboard shortcut in «$label»", shortcut.containsMatchIn(label))
    }

    @Test fun handBoardingPromptsCoverMovementBeamSignalsAndFinale() {
        val pier = HudTelemetry(handsPrimary = true, shipDirection = "↗", shipMeters = 6)
        val beacon = pier.copy(signalId = Solar.rose.id, signalHeading = "↑", signalMeters = 12)
        val cases = listOf(
            pier.copy(phase = GamePhase.BOARDING_BEAM) to "",
            pier.copy(recentTitle = "玫瑰星露") to "玫瑰星露  ·  0/6",
            pier.copy(journal = completeJournal) to "六段旋律已集齐 · 翻左手掌开启星海合鸣",
            pier.copy(canBoard = true, shipMeters = 7) to "右手轻捏 / 点击光束登船 · 翻左手掌开菜单",
            beacon.copy(canBoard = true) to "↗ 飞船 6 m · 右手轻捏登船",
            beacon to "↑ 信标 12 m  ·  ↗ 飞船 6 m",
            pier.copy(settings = ExplorationSettings(smoothMovement = true)) to "左手捏合拖动行走 · 右手横移转向",
            pier to "右手捏住瞄准地面松开瞬移 · 翻左手掌开菜单",
            beacon.copy(journal = completeJournal.copy(phase = StoryPhase.FREE_ROAM)) to
                "右手捏住瞄准地面松开瞬移 · 翻左手掌开菜单",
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
            locked.copy(mode = FlightSubMode.LANDING_ASSIST) to "降落 · 左捏下压缓降",
            locked.copy(velocityMatched = true) to "速度已匹配",
            locked.copy(braking = true) to "匹配速度",
            manual.copy(journal = completeJournal) to "翻掌 · 星海合鸣",
            manual.copy(canReceive = true, landingAvailable = true) to "面板 · 共鸣采集",
            locked.copy(landingAvailable = true) to "翻掌 · 开启降落模式",
            locked to "连捏两次 · 自动巡航",
            manual.copy(lockedName = "SUN-44") to "锁定 SUN-44",
            manual.copy(candidateName = "B-612") to "轻捏锁定 B-612",
            manual to "自由飞行",
            idle to "停泊就绪",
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
            assertEquals("左捏上提起飞 · 轻捏下船", oledReadout(hud).fields.last().first)
        }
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
        val cases = listOf(
            manual.copy(phase = GamePhase.ON_FOOT_SURFACE) to "右手轻捏登船",
            manual.copy(phase = GamePhase.BOARDING_BEAM) to "牵引光束",
            manual.copy(phase = GamePhase.DISEMBARKING) to "正在开舱",
            manual.copy(phase = GamePhase.LANDED_IDLE) to "左手捏住上提起飞。右手轻捏下船",
            manual.copy(phase = GamePhase.LANDED_IDLE, canReceive = true) to "共鸣采集",
            landing to "左手捏住下压缓降",
            landing.copy(canReceive = true) to "退出降落",
            locked.copy(landingAvailable = true) to "翻左掌点「降落模式」",
            manual.copy(lockedName = "B-613") to "左手握拳",
            manual.copy(canReceive = true) to "等待降落模式可用",
            manual to "右手轻捏一下锁定目标",
            locked.copy(mode = FlightSubMode.AUTOPILOT_COMPLETE) to "自动驾驶完成",
            locked to "右手连捏两次开启自动巡航",
        )
        for ((hud, expected) in cases) {
            assertHandHud(hud)
            assertTrue(hud.pilotHint(), expected in hud.pilotHint())
            assertEquals(hud.canReceive, "共鸣采集" in hud.pilotHint())
        }
        for (mode in listOf(FlightSubMode.AUTOPILOT_ALIGN, FlightSubMode.AUTOPILOT_ACCEL, FlightSubMode.AUTOPILOT_BRAKE)) {
            val hud = locked.copy(mode = mode, canReceive = true)
            assertHandHud(hud)
            assertTrue("停巡航" in hud.pilotHint())
            assertTrue("共鸣采集" in hud.pilotHint())
        }
    }

    @Test fun keyboardRemainsTheDefaultForEmulatorTelemetry() {
        assertFalse(flight.handsPrimary)
        assertTrue("按住 T" in boardingLabel(HudTelemetry()))
        assertTrue("F 登船" in boardingLabel(HudTelemetry(canBoard = true)))
        assertEquals("TAB · B-612", oledReadout(flight.copy(candidateName = "B-612")).fields.first().first)
        assertEquals("E 起飞 · F 下船", oledReadout(flight.copy(phase = GamePhase.LANDED_IDLE)).fields.last().first)
    }
}
