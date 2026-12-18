package com.b612.echoes.audio

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.MainThread
import com.b612.echoes.R
import com.b612.echoes.model.Body
import com.b612.echoes.model.GameState
import com.b612.echoes.model.Signals
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.Vec
import com.b612.echoes.scene.pose
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.audio.AudioResourceConfig
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.resource.AudioResource
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Independent PICO object emitters. An inaudible stem keeps its clock running. */
internal class SpatialSymphonyEngine : Closeable {
    private class Source(val body: Body, val res: Int, val music: Boolean = true)

    // Rose and Well each have two emitters. Share their distance and listener-space direction.
    private class Location(private val body: Body) {
        private var index = Solar.bodies.indexOfFirst { it.id == body.id }
        private var delta = Vec.ZERO
        private var local: Vec? = null
        var distance = 0.0
            private set

        fun sample(state: GameState, ear: Vec) {
            val orbits = state.bodies
            if (orbits.getOrNull(index)?.body?.id != body.id) {
                index = orbits.indexOfFirst { it.body.id == body.id }
            }
            delta = orbits[index].center - ear
            distance = delta.length
            local = null
        }

        fun direction(inverse: Attitude): Vec =
            local ?: inverse.rotate(delta).unit().also { local = it }
    }

    private val sources = listOf(
        Source(Solar.home, R.raw.stem_home),
        Source(Solar.rose, R.raw.stem_rose),
        Source(Solar.twilight, R.raw.stem_twilight),
        Source(Solar.ring, R.raw.stem_ring),
        Source(Solar.well, R.raw.stem_well),
        Source(Solar.ridge, R.raw.stem_ridge),
        Source(Solar.sun, R.raw.amb_sun_corona, false),
        Source(Solar.rose, R.raw.amb_rose_volcano, false),
        Source(Solar.well, R.raw.amb_well_cave, false),
    )
    private val musicCount = Signals.primary.size
    private val surround = Array(musicCount) { i ->
        val angle = i * (2 * PI / musicCount)
        Vec(sin(angle), if (i % 2 == 0) .15 else -.1, -cos(angle)).unit()
    }
    private val locations = sources.distinctBy { it.body.id }.associate { it.body.id to Location(it.body) }
    private val uniqueLocations = locations.values.toTypedArray()
    private val channelLocations = Array(sources.size) { locations.getValue(sources[it].body.id) }
    private val config = AudioResourceConfig("B612", randomStart = false, loopEnable = true)
    private val resources = AudioResourceCache<AudioResource>(sources.size) {
        Log.w("B612", "Symphony resource close failed", it)
    }
    private var listener: Entity? = null
    private val playback = SymphonyPlayback(sources.size, ::prepare) { Log.w("B612", it) }
    private lateinit var clock: SignalMix.MusicClock
    private var checkIn = .45
    private var elapsed = 0.0
    private var reportAt = 0.0
    private var ringBlend = 0.0
    private var lastAudition: String? = null

    /** Loading is independent of the listener and may overlap construction of the scene. */
    suspend fun preload(context: Context) {
        resources.preload(validate = { check(it.valid) { "Invalid WAV resource" } }) { index ->
            val id = sources[index].res
            val name = context.resources.getResourceEntryName(id)
            val uri = Uri.parse("android.resource://${context.packageName}/$id")
            AudioResource.load(name, uri, context, config)
        }
    }

    @MainThread
    suspend fun open(context: Context, listenerFrame: Entity) {
        preload(context)
        if (listener != null) return
        try {
            listener = listenerFrame
            val caller = currentCoroutineContext()
            caller.ensureActive()
            playback.prepare()
            caller.ensureActive()
            Log.i("B612", "Symphony prepared ${playback.channels.size} spatial sources")
        } catch (failure: Throwable) {
            close()
            throw failure
        }
    }

    @MainThread
    private fun prepare(index: Int): SpatialVoice {
        val source = sources[index]
        val resource = resources[index]
        val node = Entity()
        try {
            node.setName("Audio_${resource.getName()}")
            check(checkNotNull(listener).addChild(node)) { "Cannot attach ${resource.getName()}" }
            // Simulated distances drive the mix independently of render-space compression.
            node.components.set(ObjectAudioComponent(
                volume = if (source.music) SignalMix.MUSIC_TRIM else .42f,
                distanceAttenuationMode = DistanceAttenuationMode.FIXED,
                reverbVolume = if (source.music) .045f else .12f,
            ))
            val player = node.prepareAudio(resource)
            try {
                check(player.valid) { "Cannot prepare ${resource.getName()}" }
                check(player.setLoop(true)) { "Cannot loop ${resource.getName()}" }
                check(player.setVolume(0f)) { "Cannot mute ${resource.getName()}" }
                return PicoVoice(node, player)
            } catch (failure: Throwable) {
                runCatching { player.close() }
                throw failure
            }
        } catch (failure: Throwable) {
            runCatching { node.destroy() }
            throw failure
        }
    }

    private class PicoVoice(private val entity: Entity, private val player: AudioPlayerController) : SpatialVoice() {
        override fun play() = player.play()
        override fun pause() = player.pause()
        override fun resume() = player.resume()
        override fun stop() = player.stop()
        override fun isPlaying() = player.isPlaying()
        override fun cursor() = player.getCurrentPosition()
        override fun writeVolume(volume: Float) = player.setVolume(volume)
        override fun writeRate(rate: Float) = player.setPlaybackSpeed(rate)
        override fun writePosition(x: Float, y: Float, z: Float) {
            entity.pose.position = Vector3(x, y, z)
        }

        override fun close() {
            try {
                player.close()
            } finally {
                entity.destroy()
            }
        }
    }

    fun update(state: GameState, forward: Vec, dt: Double, auditionId: String?) {
        if (listener == null || playback.suspended) return
        if (!playback.playing) {
            if (!playback.start(dt)) return
            // A failed group is rebuilt from the same resources. Warm up its new clocks together.
            clock = SignalMix.MusicClock(musicCount)
            elapsed = 0.0
            checkIn = .45
            reportAt = 0.0
            Log.i("B612", "Symphony same-frame play ${playback.channels.size}/${sources.size}")
        }
        elapsed += dt
        val ear = state.eyeWorldPosition
        val inverse = state.eyeWorldOrientation.inverse()
        val listening = forward.unit()
        val station = state.landedBodyId == Solar.station.id && Signals.reading(state)?.canReceive == true
        val ensemble = state.journal.playing || station
        val audition = SignalMix.audition(state.journal, auditionId)
        if (audition != lastAudition) {
            Log.i("B612", "Album solo=$audition")
            lastAudition = audition
        }
        val alpha = SignalMix.smoothingAlpha(dt)
        ringBlend += ((if (ensemble) 1.0 else 0.0) - ringBlend) * alpha
        val directionalScale = 2.5 * (1.0 - ringBlend)
        val surroundScale = 2.5 * ringBlend
        val fade = clock.gain(elapsed)
        for (location in uniqueLocations) location.sample(state, ear)
        for (i in sources.indices) {
            val track = playback.channels[i]
            val source = sources[i]
            val location = channelLocations[i]
            val goal: Double
            val position: Vec?
            if (source.music) {
                val direction = location.direction(inverse)
                val alignment = (listening dot direction).coerceIn(0.0, 1.0)
                goal = SignalMix.music(state.journal, source.body.id, location.distance, alignment, audition, station) * fade
                val ring = surround[i]
                position = Vec(
                    direction.x * directionalScale + ring.x * surroundScale,
                    direction.y * directionalScale + ring.y * surroundScale,
                    direction.z * directionalScale + ring.z * surroundScale,
                )
            } else {
                goal = SignalMix.ambience(location.distance - source.body.radius)
                // A failed final mute must still be retried, even if no pose update is needed.
                position = if (goal <= 0.0 && track.level <= .001) null else location.direction(inverse) * 2.0
            }
            track.mix(goal, alpha, position)
        }
        checkIn -= dt
        if (checkIn <= 0) {
            synchronize(state.demo)
            checkIn = if (clock.warmingUp) .30 else .65
        }
    }

    private fun synchronize(demo: Boolean) {
        val tracks = playback.channels
        val cursor = List(musicCount) { i -> runCatching { tracks[i].cursor() }.getOrDefault(-1L) }
        val warmingUp = clock.warmingUp
        val rates = clock.sample(cursor, elapsed)
        if (warmingUp != clock.warmingUp ||
            (elapsed >= reportAt && (demo || Log.isLoggable("B612", Log.DEBUG)))) {
            val active = (0 until musicCount).count { i -> runCatching { tracks[i].isPlaying() }.getOrDefault(false) }
            val skew = clock.skewMs?.let { "${it}ms" } ?: "unavailable"
            Log.i("B612", "Symphony active=$active/6 positions=$cursor skew=$skew " +
                "warmup=${clock.warmingUp} elapsed=$elapsed")
            reportAt = elapsed + if (elapsed < 5.0) .6 else 5.0
        }
        for (i in rates.indices) tracks[i].tune(rates[i])
    }

    fun pause() = playback.pause()

    fun resume() {
        if (playback.resume()) {
            clock.resetFilters()
            checkIn = .6
        }
    }

    @MainThread
    override fun close() {
        listener = null
        try {
            playback.close()
        } finally {
            resources.close()
        }
    }
}

/** One owner for every decoded WAV, including a batch still in flight. A null batch
 * means the owner was closed. Concurrent preload callers share one successful load. */
internal class AudioResourceCache<T : Closeable>(
    private val count: Int, private val onCloseError: (Throwable) -> Unit,
) : Closeable {
    private val loading = Mutex()
    @Volatile private var published: List<T>? = emptyList()

    private fun batch() = published ?: throw CancellationException("Symphony closed")

    operator fun get(index: Int): T = batch()[index]

    suspend fun preload(validate: (T) -> Unit = {}, load: (Int) -> T) {
        loading.withLock {
            val caller = currentCoroutineContext()
            caller.ensureActive()
            if (batch().isNotEmpty()) return
            // Own pending resources outside withContext. Dispatch back to the caller
            // can be cancelled even after the last blocking load has returned.
            val pending = ArrayList<T>(count)
            try {
                withContext(Dispatchers.IO) {
                    for (i in 0 until count) {
                        ensureActive()
                        batch() // A concurrent close cancels the rest of the batch.
                        val resource = load(i)
                        pending.add(resource)
                        ensureActive()
                        validate(resource)
                    }
                }
                synchronized(this) {
                    caller.ensureActive()
                    batch()
                    published = pending
                }
            } catch (failure: Throwable) {
                release(pending)
                throw failure
            }
        }
    }

    override fun close() {
        val owned = synchronized(this) {
            val previous = published ?: return
            published = null
            previous
        }
        release(owned)
    }

    private fun release(resources: List<T>) {
        for (resource in resources) runCatching { resource.close() }.onFailure(onCloseError)
    }
}

/** A prepared, looped, initially muted voice. Only successful SDK writes advance the caches. */
internal abstract class SpatialVoice : Closeable {
    var playing = false
    var paused = false
    var level = 0.0
        private set
    private var volume = 0f
    private var rate = 1f
    private var x = Float.NaN
    private var y = Float.NaN
    private var z = Float.NaN

    abstract fun play(): Boolean
    abstract fun pause(): Boolean
    abstract fun resume(): Boolean
    abstract fun stop(): Boolean
    abstract fun isPlaying(): Boolean
    abstract fun cursor(): Long
    protected abstract fun writeVolume(volume: Float): Boolean
    protected abstract fun writeRate(rate: Float): Boolean
    protected abstract fun writePosition(x: Float, y: Float, z: Float)

    fun mute(): Boolean {
        if (!runCatching { writeVolume(0f) }.getOrDefault(false)) return false
        volume = 0f
        return true
    }

    fun tune(speed: Float) {
        if (speed != rate && runCatching { writeRate(speed) }.getOrDefault(false)) rate = speed
    }

    fun mix(goal: Double, alpha: Double, position: Vec?) {
        level += (goal - level) * alpha
        val next = if (level < .002) 0f else level.toFloat()
        if (next == 0f && volume == 0f) return
        val unmuting = volume == 0f && next > 0f
        if (position != null) {
            val px = position.x.toFloat()
            val py = position.y.toFloat()
            val pz = position.z.toFloat()
            if (unmuting || x != px || y != py || z != pz) {
                // Never reveal a previously silent source at a stale position.
                if (runCatching { writePosition(px, py, pz) }.isSuccess) {
                    x = px
                    y = py
                    z = pz
                } else if (next > volume) return
            }
        } else if (unmuting) return
        if (next != volume && (next == 0f || abs(level - volume) >= .002)) {
            if (runCatching { writeVolume(next) }.getOrDefault(false)) volume = next
        }
    }
}

/** A group only advances after every play succeeds in the same update. The factory
 * creates new controllers for a retry, so even a rejected stop cannot leave a stale cursor. */
internal class SymphonyPlayback(
    private val count: Int,
    private val create: (Int) -> SpatialVoice,
    private val warn: (String) -> Unit,
) : Closeable {
    private val voices = ArrayList<SpatialVoice>(count)
    val channels: List<SpatialVoice> get() = voices
    var playing = false
        private set
    var suspended = false
        private set
    private var failures = 0
    private var retryIn = 0.0

    fun prepare() {
        check(voices.isEmpty())
        try {
            for (i in 0 until count) voices.add(create(i))
        } catch (failure: Throwable) {
            discard()
            throw failure
        }
    }

    fun start(dt: Double): Boolean {
        if (playing) return true
        if (suspended || failures > MAX_RETRIES) return false
        retryIn -= dt
        if (retryIn > 0.0) return false
        if (voices.isEmpty()) {
            try {
                prepare()
            } catch (failure: Exception) {
                retry("prepare failed: ${failure.message}")
                return false
            }
        }
        var started = 0
        for (i in voices.indices) {
            val voice = voices[i]
            voice.playing = runCatching { voice.play() }.getOrDefault(false)
            if (voice.playing) started++ else warn("Symphony play failed channel=$i")
        }
        if (started != count) {
            retry("play failed $started/$count")
            return false
        }
        failures = 0
        playing = true
        return true
    }

    private fun retry(reason: String) {
        discard()
        failures++
        if (failures <= MAX_RETRIES) {
            retryIn = .25 * (1 shl (failures - 1))
            warn("Symphony $reason, retry $failures/$MAX_RETRIES in ${retryIn}s")
        } else warn("Symphony $reason, retries exhausted")
    }

    fun pause() {
        if (suspended) return
        suspended = true
        if (!playing) return
        playing = false
        var complete = true
        for (i in voices.indices) {
            val voice = voices[i]
            voice.paused = runCatching { voice.pause() }.getOrDefault(false)
            if (voice.paused) voice.playing = false else {
                warn("Symphony pause failed channel=$i")
                stop(voice, i)
                complete = false
            }
        }
        if (!complete) discard()
    }

    fun resume(): Boolean {
        if (!suspended) return false
        suspended = false
        if (voices.none { it.paused }) return false
        var active = 0
        for (i in voices.indices) {
            val voice = voices[i]
            if (voice.paused && runCatching { voice.resume() }.getOrDefault(false)) {
                voice.paused = false
                voice.playing = true
                if (runCatching { voice.isPlaying() }.getOrDefault(false)) {
                    active++
                    continue
                }
            }
            warn("Symphony resume failed channel=$i")
        }
        if (active != count) {
            retry("resume failed $active/$count")
            return false
        }
        playing = true
        return true
    }

    private fun stop(voice: SpatialVoice, index: Int) {
        if (!voice.playing && !voice.paused) return
        if (!voice.mute()) warn("Symphony mute failed channel=$index")
        if (runCatching { voice.stop() }.getOrDefault(false)) {
            voice.playing = false
            voice.paused = false
        } else warn("Symphony stop failed channel=$index")
    }

    private fun discard() {
        playing = false
        for (i in voices.indices) {
            val voice = voices[i]
            runCatching { stop(voice, i) }
            runCatching { voice.close() }.onFailure { warn("Symphony close failed channel=$i") }
        }
        voices.clear()
    }

    override fun close() {
        suspended = true
        discard()
    }

    private companion object {
        const val MAX_RETRIES = 3
    }
}
