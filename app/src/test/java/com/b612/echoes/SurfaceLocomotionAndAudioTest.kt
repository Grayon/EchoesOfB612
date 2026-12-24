package com.b612.echoes

import com.b612.echoes.audio.AudioResourceCache
import com.b612.echoes.audio.SignalMix
import com.b612.echoes.audio.SpatialVoice
import com.b612.echoes.audio.SymphonyPlayback
import com.b612.echoes.input.FlightDemonstration
import com.b612.echoes.input.FlightInputState
import com.b612.echoes.model.*
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.*
import com.b612.echoes.physics.PlayerSurfaceLocomotion as Walk
import java.io.Closeable
import java.io.File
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

    private fun touchdown(body: Body, atlas: SurfaceAtlas = SurfaceAtlas.SPHERES): FlightSimulation {
        val sim = FlightSimulation(LandingController.approach(body, atlas))
        repeat(120) { sim.advance(dt, idle) }
        assertEquals("hover ${body.id}", 12.0, LandingController.nearby(sim.state)!!.height, .02)
        repeat(240) { sim.advance(1.0 / 60, FlightInputState(lift = -1.0)) }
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
        for (signal in Signals.all) {
            val sim = if (signal.body == Solar.home) FlightSimulation(ShipFlightPhysics.onPad().copy(terrain = terrain))
                else touchdown(signal.body, terrain)
            ashore(sim)
            var hops = 0
            while (signal.id !in sim.state.journal.discovered && hops++ < 15) {
                val here = sim.state
                val delta = Signals.reading(here)!!.toLandmark
                val aim = here.eyeWorldOrientation.inverse().rotate(delta).copy(y = 0.0).limited(4.9)
                val target = Walk.aimPoint(here, aim)
                sim.advance(dt, FlightInputState(teleportTarget = target.eye))
                repeat(21) { sim.advance(dt, idle) }
                assertEquals(signal.id, GamePhase.ON_FOOT_SURFACE, sim.state.phase)
            }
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
            assertEquals(110.0, shadow.length, 1e-9)
            assertEquals(1.0, ringEnd dot shadow.unit(), 1e-9)
        }
    }

    @Test fun impactThresholdSeparatesSkidCompressionFromBounce() {
        val site = LandingController.approach()
        val near = LandingController.nearby(site)!!
        val position = site.ship.position - near.normal * 12.001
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
        val sim = touchdown(Solar.twilight)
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
            val sim = touchdown(body)
            val ground = ashore(sim)
            sim.advance(dt, FlightInputState(toggleMovement = true))
            // Walk away from the front skids into unobstructed terrain.
            repeat(80) { sim.advance(dt, FlightInputState(forward = 1.0, yaw = 1.0)) }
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
        assertTrue(jumpTime(Solar.twilight) > 3 * jumpTime(Solar.ridge))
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
}
