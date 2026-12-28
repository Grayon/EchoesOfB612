package com.b612.echoes

import com.b612.echoes.audio.AudioResourceCache
import com.b612.echoes.audio.CockpitAudioModel
import com.b612.echoes.audio.FootstepMaterial
import com.b612.echoes.audio.PropulsionAudioInput
import com.b612.echoes.audio.SignalMix
import com.b612.echoes.audio.SpatialVoice
import com.b612.echoes.audio.SymphonyPlayback
import com.b612.echoes.audio.WavPcmReader
import com.b612.echoes.input.FlightDemonstration
import com.b612.echoes.input.FlightInputState
import com.b612.echoes.model.*
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.*
import com.b612.echoes.physics.PlayerSurfaceLocomotion as Walk
import com.b612.echoes.scene.SurfaceGuidePath
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.PI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SurfaceLocomotionAndAudioTest {
    @Test fun cancelledPreloadReleasesEveryDecodedHandleAndNextCallCanRetry() = runBlocking {
        val closed = mutableListOf<Int>()
        val errors = mutableListOf<Throwable>()
        val cache = AudioResourceCache<Closeable>(9) { errors.add(it) }
        val attempt = async {
            val owner = coroutineContext.job
            cache.preload { index ->
                // Simulate cancellation during a blocking read that still returns a handle.
                if (index == 3) owner.cancel()
                Closeable {
                    closed.add(index)
                    check(index != 1)
                }
            }
        }
        assertTrue(runCatching { attempt.await() }.exceptionOrNull() is CancellationException)
        assertEquals(listOf(0, 1, 2, 3), closed)
        assertEquals(1, errors.size)
        closed.clear()
        var loads = 0
        val caller = Thread.currentThread()
        val readers = List(3) {
            async {
                cache.preload { index ->
                    assertNotSame(caller, Thread.currentThread())
                    loads++
                    Closeable { closed.add(index) }
                }
            }
        }
        readers.awaitAll()
        assertEquals(9, loads)
        cache.preload { error("Duplicate load") }
        cache.close()
        cache.close()
        assertEquals((0..8).toList(), closed)
        assertTrue(runCatching { cache.preload { error("Closed cache") } }.exceptionOrNull() is CancellationException)
    }

    @Test fun invalidLastResourceAndCloseDuringLoadDoNotPublishPartialBatches() = runBlocking {
        val cache = AudioResourceCache<Closeable>(9) { throw it }
        var validated = 0
        var releases = 0
        val invalid = runCatching {
            cache.preload(validate = { check(++validated < 9) }) { Closeable { releases++ } }
        }
        assertTrue(invalid.exceptionOrNull() is IllegalStateException)
        assertEquals(9, releases)
        val interrupted = runCatching {
            cache.preload { index ->
                if (index == 2) cache.close()
                Closeable { releases++ }
            }
        }
        assertTrue(interrupted.exceptionOrNull() is CancellationException)
        assertEquals(12, releases)
    }

    private class TestVoice : SpatialVoice() {
        val calls = mutableListOf<String>()
        var rejectPlay = false
        var rejectPause = false
        var rejectResume = false
        var silentAfterResume = false
        var rejectVolume = false
        var rejectRate = false
        var failPose = false
        var failClose = false
        var failStop = false

        override fun play() = calls.add("play") && !rejectPlay
        override fun pause() = calls.add("pause") && !rejectPause
        override fun resume() = calls.add("resume") && !rejectResume
        override fun stop(): Boolean {
            calls.add("stop")
            check(!failStop)
            return true
        }
        override fun isPlaying() = !silentAfterResume
        override fun cursor() = 0L
        override fun writeVolume(volume: Float): Boolean {
            calls.add("volume=$volume")
            return !rejectVolume
        }
        override fun writeRate(rate: Float): Boolean {
            calls.add("rate=$rate")
            return !rejectRate
        }
        override fun writePosition(x: Float, y: Float, z: Float) {
            calls.add("pose")
            check(!failPose)
        }
        override fun close() {
            calls.add("close")
            check(!failClose)
        }
    }

    @Test fun partialStartStopsEverySuccessfulVoiceThenRetriesTheWholeGroup() {
        for (failed in listOf(0, 8)) {
            val voices = mutableListOf<TestVoice>()
            val group = SymphonyPlayback(9, { index ->
                TestVoice().also {
                    it.rejectPlay = index == failed && voices.size < 9
                    voices.add(it)
                }
            }, {})
            group.prepare()
            assertFalse(group.start(dt))
            assertFalse(group.playing)
            assertEquals(9, voices.size)
            for ((i, voice) in voices.withIndex()) {
                assertEquals(i != failed, "stop" in voice.calls)
                assertEquals("close", voice.calls.last())
            }
            assertFalse(group.start(.1))
            assertEquals(9, voices.size)
            assertTrue(group.start(.16))
            assertEquals(18, voices.size)
            assertTrue(group.playing && group.channels.all { it.playing && !it.paused })
            assertTrue(group.start(dt))
            assertTrue(voices.all { voice -> voice.calls.count { it == "play" } == 1 })
            group.close()
        }
    }

    @Test fun permanentPlaybackFailureStopsAfterThreeRetriesAndCleanupIsIsolated() {
        val voices = mutableListOf<TestVoice>()
        val group = SymphonyPlayback(9, { index ->
            TestVoice().also {
                it.failStop = index == 0
                it.failClose = index == 1
                it.rejectPlay = index == 8
                voices.add(it)
            }
        }, {})
        repeat(20) { assertFalse(group.start(1.1)) }
        assertEquals(4 * 9, voices.size)
        assertTrue(voices.all { voice -> voice.calls.count { it == "close" } == 1 })
        assertTrue(group.channels.isEmpty())
    }

    @Test fun pauseFailureMutesBeforeStopAndResumeRequiresAllNineVoices() {
        val voices = mutableListOf<TestVoice>()
        val group = SymphonyPlayback(9, { TestVoice().also { voices.add(it) } }, {})
        group.prepare()
        group.pause()
        assertFalse(group.start(dt))
        group.resume()
        assertTrue(group.start(dt))
        repeat(10) {
            group.pause()
            group.pause()
            assertTrue(group.channels.all { it.paused && !it.playing })
            assertTrue(group.resume())
            assertTrue(group.playing)
        }
        assertEquals(9, voices.size)
        voices[0].rejectPause = true
        group.pause()
        assertEquals(listOf("pause", "volume=0.0", "stop", "close"), voices[0].calls.takeLast(4))
        assertTrue(voices.all { it.calls.last() == "close" })
        assertFalse(group.start(1.0))
        group.resume()
        assertTrue(group.start(dt))
        group.pause()
        voices.last().silentAfterResume = true
        assertFalse(group.resume())
        assertFalse(group.playing)
        assertTrue(group.start(.3))
        group.pause()
        voices.last().rejectResume = true
        assertFalse(group.resume())
        assertFalse(group.playing)
        group.close()
        group.close()
        assertTrue(voices.all { voice -> voice.calls.count { it == "close" } == 1 })
    }

    @Test fun failedWritesRetryAndUnmuteRefreshesTheLastQuantizedPositionFirst() {
        val v = TestVoice()
        v.mix(0.0, 1.0, null)
        v.mix(0.0, 1.0, Vec.FORWARD)
        assertTrue(v.calls.isEmpty())
        v.mix(.5, 1.0, Vec.RIGHT)
        v.mix(.5, 1.0, Vec(1.0 + 1e-10, 0.0, 0.0))
        assertEquals(listOf("pose", "volume=0.5"), v.calls)
        v.rejectVolume = true
        v.mix(0.0, 1.0, Vec.RIGHT)
        v.rejectVolume = false
        v.mix(0.0, 1.0, null)
        assertEquals(listOf("volume=0.0", "volume=0.0"), v.calls.takeLast(2))
        v.failPose = true
        v.mix(.5, 1.0, Vec.RIGHT)
        assertEquals("pose", v.calls.last())
        v.failPose = false
        v.mix(.5, 1.0, Vec.RIGHT)
        assertEquals(listOf("pose", "pose", "volume=0.5"), v.calls.takeLast(3))
        v.failPose = true
        v.mix(0.0, 1.0, Vec.FORWARD)
        assertEquals("volume=0.0", v.calls.last())
        v.rejectRate = true
        v.tune(.99f)
        v.rejectRate = false
        v.tune(.99f)
        v.tune(.99f)
        assertEquals(2, v.calls.count { it == "rate=0.99" })
    }

    @Test fun sixVoicesHaveNoSpliceClickAndLeaveHeadroomAtAnyMix() {
        val frames = 44100 * 16
        val bound = IntArray(frames)
        for (signal in Signals.primary) {
            val id = signal.id.substringAfter('_')
            val data = File("src/main/res/raw/stem_$id.wav").readBytes()
            val pcm = java.nio.ByteBuffer.wrap(data, 44, frames * 2)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            val splice = kotlin.math.abs(pcm[0] - pcm[frames - 1])
            var energy = 0.0
            var slopes = 0.0
            for (i in 0 until frames) {
                val y = pcm[i].toInt()
                bound[i] += kotlin.math.abs(y)
                energy += y.toDouble() * y
                if (i > 0) {
                    val slope = y - pcm[i - 1]
                    slopes += slope.toDouble() * slope
                }
            }
            assertTrue("Silent stem: $id", energy / frames > 1.0)
            assertTrue("Splice click: $id", splice < 5 * kotlin.math.sqrt(slopes / frames))
        }
        // Triangle inequality covers any combination of synchronized 0..1 channel gains.
        assertTrue(bound.max() * SignalMix.MUSIC_TRIM < 32768 * .75)
    }

    private val idle = FlightInputState()
    private val dt = FlightSimulation.STEP
    private val terrain by lazy { SurfaceAtlas.read(File("src/main/assets/worlds/surfaces.bin").inputStream()) }

    @Test fun bearingAndMixerHaveStrictThresholdsAndTimeIndependentFades() {
        assertEquals(.8, SignalMix.alignment(Vec.FORWARD, Vec(3.0, 0.0, -4.0)), 1e-10)
        assertEquals(0.0, SignalMix.alignment(Vec.FORWARD, Vec.FORWARD * -1.0), 0.0)
        assertEquals(.05, SignalMix.music(false, false, 30.0, .8), 0.0)
        assertEquals(.85, SignalMix.music(false, false, 100.0, .80001), 0.0)
        assertEquals(.28, SignalMix.music(true, false, 60.0, 1.0), 0.0)
        assertEquals(.75, SignalMix.music(true, false, 59.999, 0.0), 0.0)
        assertEquals(1.0, SignalMix.music(false, true, 1200.0, 0.0), 0.0)
        assertEquals(0.0, SignalMix.ambience(45.0), 0.0)
        assertEquals(.5, SignalMix.ambience(22.5), 1e-9)
        assertEquals(1.0, SignalMix.ambience(-1.0), 0.0)
        val step = SignalMix.smooth(.05, .85, .05)
        assertEquals(SignalMix.smooth(.05, .85, .1), SignalMix.smooth(step, .85, .05), 1e-9)
    }

    @Test fun finaleOverridesAlbumSoloOnAllSixVoicesAndFreeRoamAllowsItAgain() {
        val all = Signals.primary.map { it.id }.toSet()
        val finale = Journal(discovered = all, phase = StoryPhase.FINALE_SYMPHONY)
        val free = finale.copy(phase = StoryPhase.FREE_ROAM)
        val selected = Solar.rose.id
        assertNull(SignalMix.audition(finale, selected))
        assertEquals(selected, SignalMix.audition(free, selected))
        assertNull(SignalMix.audition(free, Solar.station.id))
        assertEquals(6, all.size)
        for (id in all) {
            assertEquals(1.0, SignalMix.music(finale, id, 500.0, 0.0, auditionId = selected), 0.0)
            assertEquals(if (id == selected) 1.0 else 0.0,
                SignalMix.music(free, id, 500.0, 0.0, auditionId = selected), 0.0)
            assertEquals(1.0, SignalMix.music(free, id, 500.0, 0.0, auditionId = null), 0.0)
        }
    }

    @Test fun audioClocksAndWavLoopBoundariesAgree() {
        assertEquals(-7L, SignalMix.phaseOffset(15995, 2))
        assertEquals(7L, SignalMix.phaseOffset(2, 15995))
        assertEquals(1f, SignalMix.rate(0, false))
        assertTrue(SignalMix.rate(60, false) < 1f)
        assertTrue(SignalMix.rate(-60, false) > 1f)
        for (signal in Signals.primary) {
            val file = File("src/main/res/raw/stem_${signal.id.substringAfter('_')}.wav")
            val header = java.nio.ByteBuffer.wrap(file.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            assertEquals(1, header.getShort(20).toInt())
            assertEquals(1, header.getShort(22).toInt())
            assertEquals(44100, header.getInt(24))
            assertEquals(16, header.getShort(34).toInt())
            assertEquals(SignalMix.LOOP_MS, header.getInt(40) * 1000L / 88200)
            assertEquals(44 + header.getInt(40), file.length().toInt())
        }
    }

    private fun touchdown(
        body: Body,
        atlas: SurfaceAtlas = SurfaceAtlas.SPHERES,
        settings: ExplorationSettings = ExplorationSettings(),
    ): FlightSimulation {
        val sim = FlightSimulation(LandingController.approach(body, atlas).copy(settings = settings))
        repeat(120) { sim.advance(dt, idle) }
        assertEquals("hover ${body.id}", 16.0, LandingController.nearby(sim.state)!!.height, .02)
        repeat(320) { sim.advance(1.0 / 60, FlightInputState(lift = -1.0)) }
        assertEquals(body.id, GamePhase.LANDED_IDLE, sim.state.phase)
        assertEquals(body.id, sim.state.landedBodyId)
        assertTrue(sim.state.systems.impactSpeed in 3.6..4.1)
        return sim
    }

    private fun ashore(sim: FlightSimulation): GameState {
        sim.advance(dt, FlightInputState(disembark = true))
        repeat(110) { sim.advance(1.0 / 60, idle) }
        assertEquals(GamePhase.ON_FOOT_SURFACE, sim.state.phase)
        return sim.state
    }

    @Test fun bakedRadiiMatchEveryShippedMesh() {
        for (body in Solar.bodies.filter { it != Solar.station && it != Solar.sun }) {
            val glb = "Planet" + body.id.substringAfter('_').replaceFirstChar { it.uppercase() } + ".glb"
            val hash = MessageDigest.getInstance("SHA-256").digest(File("src/main/assets/worlds", glb).readBytes())
            assertArrayEquals("Rebake tools/worlds/surface_atlas.py for $glb", hash, terrain.meshDigest(body))
            for (p in listOf(Vec.UP, Vec.RIGHT, Vec.FORWARD, Vec.UP * -1.0)) {
                assertTrue(terrain.radius(body, p) in body.radius * .5..body.radius * 2.1)
            }
        }
    }

    @Test fun allSurfacesSupportHoverTouchdownExitReboardAndRelaunch() {
        for (body in Solar.bodies.filter { it != Solar.sun }) {
            val sim = touchdown(body, terrain)
            val before = sim.state.landedOffset
            val ground = ashore(sim)
            assertEquals(before, ground.landedOffset)
            assertTrue((Walk.project(ground, ground.player.localPosition).eye - ground.player.localPosition).length < .001)
            val frame = SurfaceGeometry.rotation(body, ground.time)
            val local = frame.inverse().rotate(ground.ship.position - body.at(ground.time).center)
            assertTrue("Landed ship drift ${body.id}", (local - before).length < 1e-6)
            sim.advance(dt, FlightInputState(interact = true))
            repeat(110) { sim.advance(1.0 / 60, idle) }
            assertEquals(body.id, GamePhase.LANDED_IDLE, sim.state.phase)
            repeat(36) { sim.advance(dt, FlightInputState(lift = 1.0)) }
            assertEquals(GamePhase.COCKPIT_FLIGHT, sim.state.phase)
            assertTrue(LandingController.nearby(sim.state)!!.height > 0.0)
        }
    }

    @Test fun everyLandmarkCanBeReachedOnFootThroughTheRealHeightMap() {
        val teleportSettings = ExplorationSettings(smoothMovement = false, snapTurn = true)
        for (signal in Signals.all) {
            val sim = if (signal.body == Solar.home) {
                FlightSimulation(ShipFlightPhysics.onPad().copy(terrain = terrain, settings = teleportSettings))
            } else touchdown(signal.body, terrain, teleportSettings)
            ashore(sim)
            var hops = 0
            while (Signals.reading(sim.state)?.canReceive != true && hops++ < 28) {
                val here = sim.state
                val delta = Signals.reading(here)!!.toLandmark
                val aim = here.eyeWorldOrientation.inverse().rotate(delta).copy(y = 0.0).limited(4.9)
                val target = Walk.aimPoint(here, aim)
                sim.advance(dt, FlightInputState(teleportTarget = target.eye))
                repeat(21) { sim.advance(dt, idle) }
                assertEquals(signal.id, GamePhase.ON_FOOT_SURFACE, sim.state.phase)
            }
            assertTrue("Did not reach ${signal.id}: ${Signals.reading(sim.state)}",
                Signals.reading(sim.state)?.canReceive == true)
            assertFalse("Must not auto-collect ${signal.id} without explicit action",
                signal.id in sim.state.journal.discovered)
            sim.advance(dt, FlightInputState(collect = true))
            assertTrue("${signal.id} ${Signals.reading(sim.state)}", signal.id in sim.state.journal.discovered)
        }
    }

    @Test fun observatoryNeedleAlwaysPointsAlongTheEclipseAxis() {
        for (time in listOf(0.0, 50.0, 83.0, 573.5, 2380.0)) {
            val ridge = Solar.ridge.at(time).center
            val shadow = Solar.shadow.at(time).center - ridge
            val frame = SurfaceGeometry.rotation(Solar.ridge, time)
            val needle = Attitude.between(Vec.FORWARD, frame.inverse().rotate(ridge.unit() * -1.0))
            val ringEnd = (frame * needle).rotate(Vec.FORWARD * -1.0)
            assertEquals(165.0, shadow.length, 1e-9)
            assertEquals(1.0, ringEnd dot shadow.unit(), 1e-9)
        }
    }

    @Test fun impactThresholdSeparatesSkidCompressionFromBounce() {
        val site = LandingController.approach()
        val near = LandingController.nearby(site)!!
        val position = site.ship.position - near.normal * 16.001
        val ground = SurfaceGeometry.contact(near.orbit, position, 0.0, site.terrain)
        fun hit(v: Double): GameState {
            val ship = site.ship.copy(position = position, velocity = ground.groundVelocity - near.normal * v)
            return LandingController.contacts(site, ship, 0.0, site.systems, idle)
        }
        assertEquals(GamePhase.LANDED_IDLE, hit(7.5).phase)
        val bounced = hit(7.51)
        assertEquals(GamePhase.COCKPIT_FLIGHT, bounced.phase)
        assertTrue(((bounced.ship.velocity - ground.groundVelocity) dot near.normal) > 2)
        assertEquals(7.51, bounced.systems.impactSpeed, 1e-6)
    }

    @Test fun toggleAssistLevelsGraduallyWithoutTeleportAndStillAllowsYaw() {
        val s = LandingController.approach()
        val tipped = s.ship.orientation * Attitude.axisAngle(Vec.RIGHT, 1.5)
        val sim = FlightSimulation(s.copy(ship = s.ship.copy(orientation = tipped), systems = ShipSystems()))
        val first = sim.advance(dt, FlightInputState(toggleLanding = true))
        assertEquals(FlightSubMode.LANDING_ASSIST, first.systems.mode)
        assertTrue((tipped.rotate(Vec.UP) - first.ship.orientation.rotate(Vec.UP)).length < .01)
        repeat(300) { sim.advance(dt, FlightInputState(yaw = .6)) }
        val normal = LandingController.nearby(sim.state)!!.normal
        assertEquals(1.0, sim.state.ship.orientation.rotate(Vec.UP) dot normal, .001)
        assertTrue((sim.state.ship.orientation.rotate(Vec.FORWARD) dot s.ship.orientation.rotate(Vec.FORWARD)) < .6)
        assertEquals(FlightSubMode.MANUAL, sim.advance(dt, FlightInputState(toggleLanding = true)).systems.mode)
    }

    @Test fun teleportBlinksBeforeMovingAlignsUpAndKeepsInteractionLocal() {
        val sim = touchdown(Solar.twilight, settings = ExplorationSettings(smoothMovement = false, snapTurn = true))
        val start = ashore(sim)
        val point = Walk.aimPoint(start, Vec(6.0, 0.0, -4.0))
        val command = FlightInputState(teleportTarget = point.eye)
        assertEquals(start.eyeWorldOrientation, sim.state.eyeWorldOrientation)
        assertEquals(start.player.localPosition, sim.advance(.06, command).player.localPosition)
        val landed = sim.advance(.06, idle)
        assertTrue((point.eye - landed.player.localPosition).length < 1e-6)
        assertEquals(1.0, point.up dot landed.player.localOrientation.rotate(Vec.UP), 1e-8)
        assertFalse(Walk.canBoard(landed))
        assertNull(sim.advance(dt, FlightInputState(interact = true)).player.blinkDestination)
        assertNull(sim.advance(dt, FlightInputState(disembark = true)).player.blinkDestination)
        repeat(30) { sim.advance(dt, idle) }
        assertEquals(GamePhase.ON_FOOT_SURFACE, sim.state.phase)
    }

    @Test fun explicitBoardRecallsBeyondTeleportRangeAndWinsOverStepForward() {
        val sim = touchdown(Solar.twilight)
        ashore(sim)
        repeat(4) {
            sim.advance(dt, FlightInputState(stepForward = true))
            sim.advance(.1, idle)
        }
        assertTrue(Walk.distanceToBeam(sim.state.player.localPosition) > 10.01)
        assertFalse(Walk.canBoard(sim.state))
        val ring = ShipFlightPhysics.BOARDING_RING
        for (command in listOf(FlightInputState(interact = true), FlightInputState(disembark = true),
            FlightInputState(teleportTarget = ring))) {
            assertNull(sim.advance(dt, command).player.blinkDestination)
        }
        val before = sim.state.player.localPosition
        val recall = sim.advance(dt, FlightInputState(board = true, stepForward = true))
        assertEquals(before, recall.player.localPosition)
        assertEquals(ring, recall.player.blinkDestination)
        assertEquals(GamePhase.BOARDING_BEAM, sim.advance(.1, idle).phase)
        assertEquals(ring, sim.state.player.transitionFrom)
        repeat(18) { sim.advance(.1, idle) }
        assertEquals(GamePhase.LANDED_IDLE, sim.state.phase)
        assertEquals(Solar.twilight, sim.state.landedBody)
    }

    @Test fun seatedTurnClampsAndWrapsIndependentlyOfTurnModeAndStickLatch() {
        val pier = ShipFlightPhysics.onPier()
        for (snap in listOf(false, true)) for (latched in listOf(false, true)) {
            val state = pier.copy(settings = pier.settings.copy(snapTurn = snap),
                player = pier.player.copy(localYaw = PI - .05, turnLatched = latched))
            val left = Walk.step(state, FlightInputState(snapTurnStep = -7, yaw = 1.0), dt)
            assertEquals(-PI - .05 + PI / 6.0, left.localYaw, 1e-9)
            assertTrue(left.turnLatched)
            val right = Walk.step(state.copy(player = left), FlightInputState(snapTurnStep = 8), dt)
            assertEquals(PI - .05, right.localYaw, 1e-9)
            assertFalse(right.turnLatched)
        }
    }

    @Test fun stepUsesTurnedTangentFrameAndEdgesSurviveAShortFrameOnlyOnce() {
        val start = ashore(touchdown(Solar.rose))
        for (smooth in listOf(false, true)) {
            val initial = start.copy(settings = start.settings.copy(smoothMovement = smooth))
            val sim = FlightSimulation(initial)
            val turned = initial.copy(player = initial.player.copy(localYaw = -PI / 6))
            val expected = Walk.aimPoint(turned, Vec.FORWARD * 3.5)
            val command = FlightInputState(snapTurnStep = 1, stepForward = true)
            assertEquals(initial, sim.advance(dt / 2, command))
            val blinking = sim.advance(dt / 2, idle)
            assertEquals(-PI / 6, blinking.player.localYaw, 1e-9)
            assertEquals(initial.player.localPosition, blinking.player.localPosition)
            assertTrue((expected.eye - requireNotNull(blinking.player.blinkDestination)).length < 1e-8)
            val arrived = sim.advance(.1, idle).player
            assertTrue((expected.eye - arrived.localPosition).length < 1e-8)
            assertEquals(1.0, expected.up dot arrived.localOrientation.rotate(Vec.UP), 1e-8)
            assertNull(arrived.blinkDestination)

            val multiStep = FlightSimulation(initial).advance(.1, command.copy(brake = true)).player
            assertEquals(-PI / 6, multiStep.localYaw, 1e-9)
            assertNull(multiStep.blinkDestination)
            assertTrue((expected.eye - multiStep.localPosition).length < 1e-8)
        }
    }

    @Test fun stepAndBoardCannotInterruptABlinkOrStartMidJumpOrInTheSeat() {
        val start = ShipFlightPhysics.onPier()
        val blinking = Walk.step(start, FlightInputState(stepForward = true), dt)
        assertNotNull(blinking.blinkDestination)
        val midBlink = start.copy(time = start.time + dt * 2, player = blinking)
        val airborne = start.copy(player = start.player.copy(jumpHeight = .5))
        for (command in listOf(FlightInputState(board = true), FlightInputState(stepForward = true))) {
            val continued = Walk.step(midBlink, command, dt)
            assertEquals(blinking.blinkStart, continued.blinkStart, 0.0)
            assertEquals(blinking.blinkDestination, continued.blinkDestination)
            assertEquals(blinking.localPosition, continued.localPosition)
            assertNull(Walk.step(airborne, command, dt).blinkDestination)
            assertNull(Walk.step(ShipFlightPhysics.onPad(), command, dt).blinkDestination)
        }
        for (command in listOf(FlightInputState(interact = true), FlightInputState(disembark = true))) {
            assertEquals(ShipFlightPhysics.BOARDING_RING, Walk.step(start, command, dt).blinkDestination)
        }
    }

    @Test fun smoothWalkAndJumpRespectGravityAndSnapTurnFiresOncePerPress() {
        fun jumpTime(body: Body): Double {
            val sim = touchdown(body, settings = ExplorationSettings(smoothMovement = true, snapTurn = true))
            val ground = ashore(sim)
            // Brief yaw hold (< 0.38s repeat threshold) snaps once by -PI/6 while walking away from the skids.
            repeat(30) { sim.advance(dt, FlightInputState(forward = 1.0, yaw = 1.0)) }
            repeat(50) { sim.advance(dt, FlightInputState(forward = 1.0)) }
            assertEquals(-PI / 6, sim.state.player.localYaw, 1e-9)
            assertTrue(sim.state.settings.smoothMovement)
            val p = sim.state
            val center = p.bodies.first { it.body == body }.center
            assertEquals(body.radius + Walk.STANDING_HEIGHT, (p.eyeWorldPosition - center).length, 1e-6)
            assertEquals(1.0, (p.eyeWorldPosition - center).unit() dot p.eyeWorldOrientation.rotate(Vec.UP), 1e-7)
            assertTrue((p.player.localPosition - ground.player.localPosition).length > 2.0)
            val launch = sim.state.time
            assertTrue(sim.advance(dt, FlightInputState(jump = true)).player.jumpHeight > 0)
            repeat(350) {
                if (sim.advance(dt, idle).player.jumpHeight == 0.0) return sim.state.time - launch
            }
            error("Did not fall back on ${body.id}")
        }
        assertTrue(jumpTime(Solar.twilight) > 2 * jumpTime(Solar.ridge))
    }

    @Test fun isolatedCursorJitterDoesNotRetuneAnInstrumentAndAuditionKeepsOtherClocksRunning() {
        val filter = SignalMix.PhaseFilter()
        assertEquals(1f, filter.sample(35, false))
        assertEquals(1f, filter.sample(-2, false))
        assertEquals(1f, filter.sample(4, false))
        assertEquals(1f, filter.sample(-32, false))
        assertTrue(filter.sample(-31, false) > 1f)
        filter.reset()
        assertEquals(1f, filter.sample(-24, false))
        assertEquals(1.0, SignalMix.music(true, false, 500.0, 0.0, true), 0.0)
        assertEquals(0.0, SignalMix.music(true, true, 30.0, 1.0, false), 0.0)
        assertEquals(0.0, SignalMix.music(false, false, 30.0, 1.0, true), 0.0)
        assertEquals(.28, SignalMix.music(true, false, 500.0, 0.0), 0.0)
    }

    @Test fun lateDecoderConvergesWhileMutedBeforeTheFirstAudibleBar() {
        // Observed on a cold emulator launch. The first voice began 264 ms early.
        val clock = SignalMix.MusicClock(6)
        val cursors = doubleArrayOf(282.0, 18.0, 18.0, 18.0, 19.0, 19.0)
        var time = .45
        while (clock.warmingUp && time < 3.5) {
            val rates = clock.sample(cursors.map { it.toLong() }, time)
            assertEquals(0.0, clock.gain(time), 0.0)
            if (clock.warmingUp) {
                for (i in rates.indices) cursors[i] += 300.0 * rates[i]
                time += .30
            } else {
                assertTrue(rates.all { it == 1f })
            }
        }
        assertFalse(clock.warmingUp)
        assertTrue(cursors.max() - cursors.min() <= 16.0)
        assertEquals(.5, clock.gain(time + .75), 1e-8)
        assertEquals(1.0, clock.gain(time + 1.5), 1e-8)
    }

    @Test fun missingTimestampCannotRetuneTheOtherPlayersOrBlockMusic() {
        val missing = listOf(15496L, -1L, 15502L, 40L, 15502L, 36L)
        val clock = SignalMix.MusicClock(6)
        assertTrue(clock.sample(missing, .5).all { it == 1f })
        assertNull(clock.skewMs)
        clock.sample(listOf(15995, 2, 0, 15999, 1, 0), .8)
        assertEquals(7L, clock.skewMs)
        assertTrue(clock.warmingUp)
        assertTrue(clock.sample(List(6) { 300L }, 1.1).all { it == 1f })
        assertFalse(clock.warmingUp)
        assertTrue(clock.sample(missing, 5.0).all { it == 1f })
        assertEquals(1.0, clock.gain(5.0), 0.0)
        val offline = SignalMix.MusicClock(6)
        assertTrue(offline.sample(List(6) { -1L }, 4.1).all { it == 1f })
        assertEquals(1.0, offline.gain(6.0), 0.0)
    }

    @Test fun oneContinuousJourneyFromPierToAnotherPlanetAndBackIntoTheSeat() {
        for (hz in listOf(30, 60, 90)) {
            val demo = FlightDemonstration()
            val sim = FlightSimulation(ShipFlightPhysics.onPier().copy(terrain = terrain))
            val modes = mutableSetOf<FlightSubMode>()
            var walked = false
            repeat(56 * hz) {
                val state = sim.advance(1.0 / hz, demo.next(sim.state, idle))
                modes += state.systems.mode
                if (state.landedBodyId == Solar.rose.id && state.phase == GamePhase.ON_FOOT_SURFACE &&
                    state.player.blinkStart > 0) walked = true
            }
            val detail = "$hz Hz $modes ${sim.state.phase} ${sim.state.systems} ${sim.state.landedBodyId}"
            assertTrue(detail, FlightSubMode.AUTOPILOT_COMPLETE in modes && FlightSubMode.LANDING_ASSIST in modes)
            assertTrue(detail, demo.finished && walked)
            assertEquals(detail, GamePhase.LANDED_IDLE, sim.state.phase)
            assertEquals(Solar.rose.id, sim.state.landedBodyId)
            assertTrue(detail, Solar.rose.id in sim.state.journal.discovered)
        }
    }

    @Test fun recordingWaitsForThePilotAndCanBeInterrupted() {
        val demo = FlightDemonstration(waitForPilot = true)
        val sim = FlightSimulation(ShipFlightPhysics.onPier().copy(terrain = terrain, demo = true))
        repeat(80) { sim.advance(.1, demo.next(sim.state, idle)) }
        assertEquals(GamePhase.ON_FOOT_SURFACE, sim.state.phase)
        sim.advance(.1, demo.next(sim.state, FlightInputState(interact = true)))
        val phases = linkedSetOf<GamePhase>()
        for (frame in 1..90) {
            phases += sim.advance(.1, demo.next(sim.state, idle)).phase
            if (GamePhase.COCKPIT_FLIGHT in phases) break
        }
        assertEquals(listOf(GamePhase.ON_FOOT_SURFACE, GamePhase.BOARDING_BEAM, GamePhase.LANDED_IDLE,
            GamePhase.COCKPIT_FLIGHT), phases.toList())
        val override = FlightInputState(right = .5)
        assertSame(override, demo.next(sim.state, override))
        assertTrue(demo.finished)
        assertEquals(idle, demo.next(sim.state, idle))
    }

    @Test fun stationDeckAlwaysFacesSunAndHasNoGravityOfItsOwn() {
        for (t in listOf(0.0, 10.0, 63.0, 2000.0)) {
            val towardSun = Solar.station.at(t).center.unit() * -1.0
            val sightline = SurfaceGeometry.rotation(Solar.station, t).rotate(Vec.FORWARD * -1.0)
            assertEquals(1.0, towardSun dot sightline, 1e-9)
        }
        val sim = touchdown(Solar.station)
        ashore(sim)
        repeat(600) { sim.advance(dt, FlightInputState(forward = 1.0)) }
        val state = sim.state
        val local = state.landedRotation.rotate(state.player.localPosition) + state.landedOffset
        assertTrue("On terrace: $local, ${state.phase}", local.z in 2.0..3.8000001)
        assertEquals(Walk.STANDING_HEIGHT, local.y, 1e-6)
    }

    @Test fun surfaceWalkingTurningAndPalmMenuNeverTriggerThrustersOrRetro() {
        val model = CockpitAudioModel()
        val nonFlightPhases = listOf(
            GamePhase.ON_FOOT_SURFACE,
            GamePhase.LANDED_IDLE,
            GamePhase.BOARDING_BEAM,
            GamePhase.DISEMBARKING,
        )
        for (phase in nonFlightPhases) {
            val out = model.step(
                PropulsionAudioInput(
                    phase = phase,
                    landedBodyId = Solar.home.id,
                    hatchOpen = 1.0,
                    thrustVector = Vec(0.9, 0.8, -1.0),
                    angularVelocity = Vec(0.5, -0.5, 0.4),
                    prevAngularVelocity = Vec.ZERO,
                    steeringInput = Vec(0.7, 1.0, 0.5),
                    braking = true,
                    velocityMatched = true,
                    palmMenuVisible = phase == GamePhase.ON_FOOT_SURFACE,
                    dt = 1.0 / 60.0,
                )
            )
            assertEquals("main silent in $phase", 0f, out.mainThrusterVolume, 0f)
            assertEquals("rcs silent in $phase", 0f, out.rcsVolume, 0f)
            assertEquals("rcs left silent in $phase", 0f, out.rcsLeftVolume, 0f)
            assertEquals("rcs right silent in $phase", 0f, out.rcsRightVolume, 0f)
            assertFalse("no valve click in $phase", out.rcsValveClick)
            assertFalse("no retro pulse in $phase", out.retroTriggered)
        }

        // Real simulation check: smooth-walking, continuous turning, and toggling palm menu on foot.
        val sim = FlightSimulation(
            ShipFlightPhysics.onPier().copy(
                terrain = terrain,
                settings = ExplorationSettings(smoothMovement = true, snapTurn = false),
            )
        )
        val surfaceModel = CockpitAudioModel()
        var uiTicks = 0
        var footsteps = 0
        repeat(120) { i ->
            val prev = sim.state
            val cmd = FlightInputState(
                right = if (i < 90) 1.0 else 0.0,
                yaw = if (i % 20 < 10) 0.9 else -0.9,
            )
            val next = sim.advance(1.0 / 60.0, cmd)
            assertEquals(GamePhase.ON_FOOT_SURFACE, next.phase)
            val palmOpen = i in 30..50
            val out = surfaceModel.step(
                CockpitAudioModel.inputFrom(
                    prev = prev,
                    state = next,
                    steeringInput = Vec(cmd.pitch, cmd.yaw, cmd.roll),
                    palmMenuVisible = palmOpen,
                    dt = 1.0 / 60.0,
                )
            )
            assertEquals(0f, out.mainThrusterVolume, 0f)
            assertEquals(0f, out.rcsVolume, 0f)
            assertFalse(out.rcsValveClick)
            assertFalse(out.retroTriggered)
            if (out.uiTickTriggered) uiTicks++
            if (out.footstepMaterial != null) {
                assertEquals(FootstepMaterial.SAND, out.footstepMaterial)
                footsteps++
            }
        }
        assertEquals("Palm menu tick fires once on rising edge", 1, uiTicks)
        assertTrue("Expected multiple sand footsteps while walking, got $footsteps", footsteps >= 3)
    }

    @Test fun footstepsTriggerEveryStrideWithOrganicPitchAndBodyMaterial() {
        assertEquals(FootstepMaterial.SAND, CockpitAudioModel.footstepMaterialFor(Solar.home.id))
        assertEquals(FootstepMaterial.SAND, CockpitAudioModel.footstepMaterialFor(Solar.rose.id))
        assertEquals(FootstepMaterial.SAND, CockpitAudioModel.footstepMaterialFor(Solar.well.id))
        for (rocky in listOf(Solar.twilight.id, Solar.ring.id, Solar.ridge.id, Solar.station.id, Solar.shadow.id, null)) {
            assertEquals("Expected ROCK for $rocky", FootstepMaterial.ROCK, CockpitAudioModel.footstepMaterialFor(rocky))
        }

        val model = CockpitAudioModel()
        val rates = mutableListOf<Float>()
        // 36 increments of 0.10 m = 3.60 m -> exactly 3 steps at 1.20 m stride.
        repeat(36) {
            val out = model.step(
                PropulsionAudioInput(
                    phase = GamePhase.ON_FOOT_SURFACE,
                    landedBodyId = Solar.rose.id,
                    onFootDistanceMoved = 0.10,
                    onFootJumping = false,
                    dt = 1.0 / 60.0,
                )
            )
            if (out.footstepMaterial != null) {
                assertEquals(FootstepMaterial.SAND, out.footstepMaterial)
                assertTrue("Pitch out of organic band: ${out.footstepRate}", out.footstepRate in 0.94f..1.06f)
                assertTrue("Footstep volume positive", out.footstepVolume > 0f)
                rates.add(out.footstepRate)
            }
        }
        assertEquals(3, rates.size)
        assertTrue("Consecutive footstep pitches should vary", rates.distinct().size > 1)

        // Airborne jumping suppresses footsteps even while moving horizontally.
        repeat(20) {
            val airborne = model.step(
                PropulsionAudioInput(
                    phase = GamePhase.ON_FOOT_SURFACE,
                    landedBodyId = Solar.ridge.id,
                    onFootDistanceMoved = 0.25,
                    onFootJumping = true,
                    dt = 1.0 / 60.0,
                )
            )
            assertNull(airborne.footstepMaterial)
        }

        // Settling from a teleport blink triggers one soft step with the body's material.
        val blinkStep = model.step(
            PropulsionAudioInput(
                phase = GamePhase.ON_FOOT_SURFACE,
                landedBodyId = Solar.ridge.id,
                blinkEnded = true,
                onFootJumping = false,
                dt = 1.0 / 60.0,
            )
        )
        assertEquals(FootstepMaterial.ROCK, blinkStep.footstepMaterial)
        assertEquals(CockpitAudioModel.FOOTSTEP_BLINK_VOLUME, blinkStep.footstepVolume, 1e-6f)
        assertTrue(blinkStep.footstepRate in 0.94f..1.06f)
    }

    @Test fun mainThrusterEnvelopeSmoothlySpoolsAndSilencesInVacuumCoast() {
        val model = CockpitAudioModel()
        val dt60 = 1.0 / 60.0

        // Start in vacuum coast with zero thrust -> pure silence.
        val coast0 = model.step(PropulsionAudioInput(phase = GamePhase.COCKPIT_FLIGHT, dt = dt60))
        assertEquals(0f, coast0.mainThrusterVolume, 0f)
        assertEquals(0f, coast0.rcsVolume, 0f)

        // Full forward main burn: smooth monotonic rise, pitch shifts 0.82 -> 1.18, zero RCS hiss.
        var prevVol = 0f
        var prevRate = CockpitAudioModel.MAIN_RATE_MIN
        var peakState = coast0
        repeat(30) {
            peakState = model.step(
                PropulsionAudioInput(
                    phase = GamePhase.COCKPIT_FLIGHT,
                    thrustVector = Vec(0.0, 0.0, -1.0),
                    dt = dt60,
                )
            )
            assertTrue("Attack should ramp up smoothly", peakState.mainThrusterVolume >= prevVol)
            assertTrue("Pitch rate should rise with thrust", peakState.mainThrusterRate >= prevRate)
            assertEquals("Pure forward burn should not fire RCS", 0f, peakState.rcsVolume, 0f)
            prevVol = peakState.mainThrusterVolume
            prevRate = peakState.mainThrusterRate
        }
        assertTrue("Near full volume after 0.5s", peakState.mainThrusterVolume > 0.40f)
        assertTrue("Pitch approaches 1.18f", peakState.mainThrusterRate > 1.14f)

        // Cut throttle in vacuum -> decays more slowly than attack (tau=0.22s vs 0.09s), then silences completely.
        val afterOneTau = model.step(
            PropulsionAudioInput(phase = GamePhase.COCKPIT_FLIGHT, thrustVector = Vec.ZERO, dt = 0.09)
        )
        assertTrue("Resonant die-down should still be audible after 0.09s", afterOneTau.mainThrusterVolume > 0.20f)
        var finalState = afterOneTau
        repeat(80) {
            finalState = model.step(
                PropulsionAudioInput(phase = GamePhase.COCKPIT_FLIGHT, thrustVector = Vec.ZERO, dt = dt60)
            )
        }
        assertEquals("Coasting in vacuum must reach exact silence", 0f, finalState.mainThrusterVolume, 0f)

        // Retro-brake fires once on rising edge in COCKPIT_FLIGHT.
        val brake1 = model.step(PropulsionAudioInput(phase = GamePhase.COCKPIT_FLIGHT, braking = true, dt = dt60))
        val brake2 = model.step(PropulsionAudioInput(phase = GamePhase.COCKPIT_FLIGHT, braking = true, dt = dt60))
        assertTrue(brake1.retroTriggered)
        assertFalse(brake2.retroTriggered)
    }

    @Test fun rcsRespondsToAngularAccelerationWithStereoPanAndCutsOffWhenCoasting() {
        val model = CockpitAudioModel()
        val dt60 = 1.0 / 60.0

        // 1. Right-turn angular acceleration (-Y body angular velocity) -> port RCS (left-weighted pan < 0) + valve click.
        val yawRight = model.step(
            PropulsionAudioInput(
                phase = GamePhase.COCKPIT_FLIGHT,
                prevAngularVelocity = Vec.ZERO,
                angularVelocity = Vec(0.0, -0.22, 0.0),
                steeringInput = Vec(0.0, 0.85, 0.0),
                dt = dt60,
            )
        )
        assertTrue("RCS hiss active on right yaw torque", yawRight.rcsVolume > 0f)
        assertTrue("Valve click on rising edge", yawRight.rcsValveClick)
        assertTrue("Right turn fires port RCS -> left pan (${yawRight.rcsPan})", yawRight.rcsPan < -0.2f)
        assertTrue("Left channel louder than right", yawRight.rcsLeftVolume > yawRight.rcsRightVolume)

        // 2. Rapid re-trigger within 0.22s cooldown must NOT spam solenoid clicks.
        model.step(
            PropulsionAudioInput(
                phase = GamePhase.COCKPIT_FLIGHT,
                prevAngularVelocity = Vec(0.0, -0.22, 0.0),
                angularVelocity = Vec(0.0, -0.22, 0.0),
                steeringInput = Vec.ZERO,
                dt = dt60,
            )
        )
        val rapidRetrigger = model.step(
            PropulsionAudioInput(
                phase = GamePhase.COCKPIT_FLIGHT,
                prevAngularVelocity = Vec(0.0, -0.22, 0.0),
                angularVelocity = Vec(0.0, -0.45, 0.0),
                steeringInput = Vec(0.0, 0.9, 0.0),
                dt = dt60,
            )
        )
        assertFalse("Cooldown must throttle rapid valve clicks", rapidRetrigger.rcsValveClick)

        // 3. Free vacuum coast at constant angular velocity with zero torque -> RCS cuts off crisply to 0.
        var coasting = rapidRetrigger
        repeat(30) {
            coasting = model.step(
                PropulsionAudioInput(
                    phase = GamePhase.COCKPIT_FLIGHT,
                    prevAngularVelocity = Vec(0.0, -0.45, 0.0),
                    angularVelocity = Vec(0.0, -0.45, 0.0),
                    steeringInput = Vec.ZERO,
                    dt = dt60,
                )
            )
        }
        assertEquals("Constant spin with zero torque silences RCS", 0f, coasting.rcsVolume, 0f)
        assertEquals(0f, coasting.rcsLeftVolume, 0f)
        assertEquals(0f, coasting.rcsRightVolume, 0f)

        // 4. After cooldown (>0.22s has elapsed above), left turn fires starboard RCS (right-weighted pan > 0) + click.
        val yawLeft = model.step(
            PropulsionAudioInput(
                phase = GamePhase.COCKPIT_FLIGHT,
                prevAngularVelocity = Vec(0.0, -0.45, 0.0),
                angularVelocity = Vec(0.0, 0.10, 0.0),
                steeringInput = Vec(0.0, -0.85, 0.0),
                dt = dt60,
            )
        )
        assertTrue("Valve click returns after cooldown", yawLeft.rcsValveClick)
        assertTrue("Left turn fires starboard RCS -> right pan (${yawLeft.rcsPan})", yawLeft.rcsPan > 0.2f)
        assertTrue("Right channel louder than left", yawLeft.rcsRightVolume > yawLeft.rcsLeftVolume)

        // 5. Pure pitch angular acceleration fires centered RCS; lateral strafe right fires port (left-weighted) RCS.
        val pitchModel = CockpitAudioModel()
        val pitchUp = pitchModel.step(
            PropulsionAudioInput(
                phase = GamePhase.COCKPIT_FLIGHT,
                prevAngularVelocity = Vec.ZERO,
                angularVelocity = Vec(0.24, 0.0, 0.0),
                dt = dt60,
            )
        )
        assertTrue(pitchUp.rcsVolume > 0f)
        assertEquals(0f, pitchUp.rcsPan, 1e-4f)
        assertEquals(pitchUp.rcsLeftVolume, pitchUp.rcsRightVolume, 1e-5f)

        val strafeModel = CockpitAudioModel()
        val strafeRight = strafeModel.step(
            PropulsionAudioInput(
                phase = GamePhase.COCKPIT_FLIGHT,
                thrustVector = Vec(0.85, 0.0, 0.0),
                dt = dt60,
            )
        )
        assertTrue(strafeRight.rcsVolume > 0f)
        assertTrue("Strafing right fires port RCS -> left-weighted", strafeRight.rcsLeftVolume > strafeRight.rcsRightVolume)
    }

    @Test fun physicalSfxWavsHaveValidMonoPcmHeadersAndCleanLoopSeams() {
        val expectedMs = mapOf(
            "sfx_thruster_loop.wav" to 4000L,
            "sfx_rcs_hiss_loop.wav" to 2500L,
            "sfx_rcs_valve_click.wav" to 140L,
            "sfx_retro_pulse.wav" to 1100L,
            "sfx_footstep_sand.wav" to 220L,
            "sfx_footstep_rock.wav" to 180L,
            "sfx_ui_tick.wav" to 80L,
        )
        for ((name, durationMs) in expectedMs) {
            val file = File("src/main/res/raw/$name")
            assertTrue("Missing SFX asset: $name", file.exists())
            val bytes = file.readBytes()
            val header = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            assertEquals("PCM format: $name", 1, header.getShort(20).toInt())
            assertEquals("Mono channel: $name", 1, header.getShort(22).toInt())
            assertEquals("44.1kHz sample rate: $name", 44100, header.getInt(24))
            assertEquals("16-bit depth: $name", 16, header.getShort(34).toInt())
            val dataBytes = header.getInt(40)
            assertEquals("File length: $name", 44 + dataBytes, bytes.size)
            assertEquals("Duration ms: $name", durationMs, dataBytes * 1000L / 88200)

            val frames = dataBytes / 2
            val pcm = java.nio.ByteBuffer.wrap(bytes, 44, dataBytes)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            var energy = 0.0
            var slopes = 0.0
            for (i in 0 until frames) {
                val y = pcm[i].toInt()
                energy += y.toDouble() * y
                if (i > 0) {
                    val s = y - pcm[i - 1]
                    slopes += s.toDouble() * s
                }
            }
            assertTrue("Silent SFX: $name", energy / frames > 100.0)
            if (name.endsWith("_loop.wav")) {
                val splice = kotlin.math.abs(pcm[0] - pcm[frames - 1])
                assertTrue("Loop splice click: $name", splice < 5.0 * kotlin.math.sqrt(slopes / frames))
            }
        }
    }

    @Test fun wavPcmReaderParsesSyntheticWavWithExtraChunksAndAllShippedRawAssets() {
        fun le16(v: Int) = byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte())
        fun le32(v: Int) = byteArrayOf(
            (v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(),
            ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte(),
        )
        val samples = shortArrayOf(0, 1200, -1200, 32767, -32768, 42)
        val pcm = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) pcm.putShort(s)
        val pcmBytes = pcm.array()
        val junkBody = byteArrayOf(1, 2, 3, 4, 5) // Odd length tests RIFF 2-byte alignment pad.
        val fmtBody = ByteArrayOutputStream().apply {
            write(le16(1))     // PCM
            write(le16(1))     // mono
            write(le32(44100)) // sampleRate
            write(le32(88200)) // byteRate
            write(le16(2))     // blockAlign
            write(le16(16))    // bitsPerSample
        }.toByteArray()
        val wavPayload = ByteArrayOutputStream().apply {
            write("WAVE".toByteArray(Charsets.US_ASCII))
            write("JUNK".toByteArray(Charsets.US_ASCII)); write(le32(junkBody.size)); write(junkBody); write(0)
            write("fmt ".toByteArray(Charsets.US_ASCII)); write(le32(fmtBody.size)); write(fmtBody)
            write("LIST".toByteArray(Charsets.US_ASCII)); write(le32(4)); write("INFO".toByteArray(Charsets.US_ASCII))
            write("data".toByteArray(Charsets.US_ASCII)); write(le32(pcmBytes.size)); write(pcmBytes)
        }.toByteArray()
        val synthetic = ByteArrayOutputStream().apply {
            write("RIFF".toByteArray(Charsets.US_ASCII))
            write(le32(wavPayload.size))
            write(wavPayload)
        }.toByteArray()

        val decoded = WavPcmReader.parse(synthetic)
        assertEquals(44100, decoded.sampleRate)
        assertEquals(1, decoded.channels)
        assertEquals(16, decoded.bitsPerSample)
        assertEquals(samples.size, decoded.frameCount)
        assertArrayEquals(pcmBytes, decoded.pcmBytes)

        assertThrows(IllegalArgumentException::class.java) { WavPcmReader.parse(byteArrayOf(0, 1, 2)) }
        assertThrows(IllegalArgumentException::class.java) { WavPcmReader.parse("NOT_A_WAV_FILE!!".toByteArray()) }

        // Validate all 9 shipped symphony & ambient raw WAV assets.
        val expectedFrames = mapOf(
            "stem_home.wav" to 44100 * 16,
            "stem_rose.wav" to 44100 * 16,
            "stem_twilight.wav" to 44100 * 16,
            "stem_ring.wav" to 44100 * 16,
            "stem_well.wav" to 44100 * 16,
            "stem_ridge.wav" to 44100 * 16,
            "amb_sun_corona.wav" to 44100 * 6,
            "amb_rose_volcano.wav" to 44100 * 5,
            "amb_well_cave.wav" to 44100 * 6,
        )
        for ((name, frames) in expectedFrames) {
            val file = File("src/main/res/raw/$name")
            assertTrue("Missing audio asset $name", file.exists())
            val parsed = WavPcmReader.read(file.inputStream())
            assertEquals("sampleRate $name", 44100, parsed.sampleRate)
            assertEquals("channels $name", 1, parsed.channels)
            assertEquals("bitsPerSample $name", 16, parsed.bitsPerSample)
            assertEquals("frameCount $name", frames, parsed.frameCount)
        }
    }

    @Test fun spatialVoiceMixEnforcesPositionAndVolumeDeadbands() {
        assertEquals(0.015f, SpatialVoice.POSITION_DEADBAND, 0f)
        assertEquals(0.008f, SpatialVoice.VOLUME_DEADBAND, 0f)

        val v = TestVoice()
        v.mix(0.50, 1.0, Vec(1.0, 0.0, 0.0))
        assertEquals(listOf("pose", "volume=0.5"), v.calls)
        v.calls.clear()

        // Below position deadband (0.014 < 0.015) and below volume deadband (0.007 < 0.008) -> zero writes.
        v.mix(0.507, 1.0, Vec(1.014, 0.0, 0.0))
        assertTrue("Expected deadband suppression, got ${v.calls}", v.calls.isEmpty())

        // Cross position deadband (0.016 >= 0.015) only -> pose write, volume still suppressed.
        v.mix(0.507, 1.0, Vec(1.016, 0.0, 0.0))
        assertEquals(listOf("pose"), v.calls)
        v.calls.clear()

        // Cross volume deadband (0.009 >= 0.008) only -> volume write, pose still suppressed.
        v.mix(0.509, 1.0, Vec(1.020, 0.0, 0.0))
        assertEquals(listOf("volume=0.509"), v.calls)
        v.calls.clear()

        // Final mute to 0f always writes even when delta is below VOLUME_DEADBAND.
        v.mix(0.005, 1.0, Vec(1.020, 0.0, 0.0))
        v.calls.clear()
        v.mix(0.0, 1.0, Vec(1.020, 0.0, 0.0))
        assertEquals(listOf("volume=0.0"), v.calls)
    }

    @Test fun landmarkSoloSpotlightOverridesPanelAuditionAndYieldsToFinale() {
        assertEquals(7.0, SignalMix.LANDMARK_SOLO_SECONDS, 0.0)
        val journal = Journal(discovered = setOf(Solar.home.id, Solar.rose.id, Solar.station.id))
        assertEquals(
            Solar.rose.id,
            SignalMix.activeAudition(journal, landmarkSoloId = Solar.rose.id, panelVisible = true, panelAuditionId = Solar.home.id),
        )
        assertEquals(
            Solar.home.id,
            SignalMix.activeAudition(journal, landmarkSoloId = null, panelVisible = true, panelAuditionId = Solar.home.id),
        )
        assertNull(
            SignalMix.activeAudition(journal, landmarkSoloId = null, panelVisible = false, panelAuditionId = Solar.home.id),
        )
        assertNull(
            SignalMix.activeAudition(journal, landmarkSoloId = Solar.station.id, panelVisible = false, panelAuditionId = null),
        )
        val finale = Journal(discovered = Signals.primary.map { it.id }.toSet(), phase = StoryPhase.FINALE_SYMPHONY)
        assertNull(
            SignalMix.activeAudition(finale, landmarkSoloId = Solar.rose.id, panelVisible = true, panelAuditionId = Solar.home.id),
        )
    }

    @Test fun storyCardPlacementRemainsUprightAndFacesViewerAtAnyLatitude() {
        val cases = listOf(
            Triple(Vec(0.0, 0.2, -4.0), Vec.UP, Vec.RIGHT),
            Triple(Vec(0.0, 1.75, -3.6), Vec.UP, Vec.RIGHT),
            Triple(Vec(0.0, 0.2, 4.0), Vec.UP, Vec.RIGHT),
            Triple(Vec(0.2, 0.0, -4.0), Vec.RIGHT, Vec.UP),
            Triple(Vec(0.0, -0.2, -4.0), Vec(0.0, -1.0, 0.0), Vec.RIGHT),
        )
        for ((toLandmark, up, fallbackRight) in cases) {
            val u = up.unit()
            val (pos, rot) = SurfaceGuidePath.storyCardPose(toLandmark, u, fallbackRight)
            val cardUp = rot.rotate(Vec.UP)
            val cardFront = rot.rotate(Vec(0.0, 0.0, 1.0))
            val toViewer = pos * -1.0
            val toViewerFlat = (toViewer - u * (toViewer dot u)).unit()
            assertEquals("Upright alignment for up=$u", 1.0, cardUp dot u, 1e-6)
            assertEquals("Tangent front normal for toLandmark=$toLandmark", 1.0, cardFront dot toViewerFlat, 1e-6)
            assertTrue("Front must face viewer at comfortable pitch for toLandmark=$toLandmark", (cardFront dot toViewer.unit()) > 0.95)
            val cardEyeHeight = pos dot u
            assertTrue(
                "Story card height $cardEyeHeight must stay clamped to eye comfort range for $toLandmark",
                cardEyeHeight in SurfaceGuidePath.STORY_CARD_MIN_EYE_METERS..SurfaceGuidePath.STORY_CARD_MAX_EYE_METERS,
            )

            val crystal = SurfaceGuidePath.crystalBaseOffset(toLandmark, u)
            val crystalEyeHeight = crystal dot u
            assertTrue(
                "Crystal height $crystalEyeHeight must stay clamped to eye comfort range for $toLandmark",
                crystalEyeHeight in SurfaceGuidePath.CRYSTAL_MIN_EYE_METERS..SurfaceGuidePath.CRYSTAL_MAX_EYE_METERS,
            )
            val landmarkFlat = (toLandmark - u * (toLandmark dot u)).length
            val crystalFlat = (crystal - u * crystalEyeHeight).length
            assertTrue(
                "Crystal should float slightly in front of landmark axis ($crystalFlat < $landmarkFlat)",
                crystalFlat < landmarkFlat,
            )
        }
    }
}
