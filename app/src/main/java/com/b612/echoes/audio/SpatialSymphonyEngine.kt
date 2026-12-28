package com.b612.echoes.audio

import android.content.Context
import android.util.Log
import androidx.annotation.MainThread
import com.b612.echoes.R
import com.b612.echoes.model.Body
import com.b612.echoes.model.GameState
import com.b612.echoes.model.Signals
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.Vec
import com.pico.spatial.core.ecs.Entity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.InputStream
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal data class DecodedWav(
    val sampleRate: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val pcmBytes: ByteArray,
) {
    val frameCount: Int get() = pcmBytes.size / (channels * (bitsPerSample / 8))

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DecodedWav) return false
        return sampleRate == other.sampleRate &&
            channels == other.channels &&
            bitsPerSample == other.bitsPerSample &&
            pcmBytes.contentEquals(other.pcmBytes)
    }

    override fun hashCode(): Int {
        var result = sampleRate
        result = 31 * result + channels
        result = 31 * result + bitsPerSample
        result = 31 * result + pcmBytes.contentHashCode()
        return result
    }
}

/** Pure-Kotlin RIFF/WAVE PCM reader that safely skips auxiliary chunks before `data`. */
internal object WavPcmReader {
    fun read(stream: InputStream): DecodedWav = stream.use { parse(it.readBytes()) }

    fun parse(bytes: ByteArray): DecodedWav {
        require(bytes.size >= 12) { "WAV header too short (${bytes.size} bytes)" }
        require(chunkId(bytes, 0) == "RIFF" && chunkId(bytes, 8) == "WAVE") {
            "Not a RIFF/WAVE stream"
        }
        var sampleRate = 0
        var channels = 0
        var bitsPerSample = 0
        var fmtFound = false
        var pcmBytes: ByteArray? = null

        var offset = 12
        while (offset + 8 <= bytes.size) {
            val id = chunkId(bytes, offset)
            val sizeLong = readUInt32LE(bytes, offset + 4)
            val bodyStart = offset + 8
            require(sizeLong <= (bytes.size - bodyStart).toLong()) {
                "Truncated WAV chunk '$id' ($sizeLong bytes)"
            }
            val size = sizeLong.toInt()
            when (id) {
                "fmt " -> {
                    require(size >= 16) { "WAV fmt chunk too short ($size bytes)" }
                    val audioFormat = readUInt16LE(bytes, bodyStart)
                    require(audioFormat == 1) { "Unsupported WAV audio format $audioFormat (expected PCM)" }
                    channels = readUInt16LE(bytes, bodyStart + 2)
                    sampleRate = readUInt32LE(bytes, bodyStart + 4).toInt()
                    bitsPerSample = readUInt16LE(bytes, bodyStart + 14)
                    require(channels > 0 && sampleRate > 0 && bitsPerSample > 0 && bitsPerSample % 8 == 0) {
                        "Invalid WAV format ch=$channels sr=$sampleRate bps=$bitsPerSample"
                    }
                    fmtFound = true
                }
                "data" -> {
                    pcmBytes = bytes.copyOfRange(bodyStart, bodyStart + size)
                }
            }
            val padded = size + (size and 1)
            val nextOffset = bodyStart.toLong() + padded.toLong()
            if (nextOffset > bytes.size.toLong() || nextOffset <= offset.toLong()) break
            offset = nextOffset.toInt()
            if (fmtFound && pcmBytes != null) break
        }
        require(fmtFound) { "Missing WAV fmt chunk" }
        val pcm = requireNotNull(pcmBytes) { "Missing WAV data chunk" }
        val frameBytes = channels * (bitsPerSample / 8)
        require(pcm.isNotEmpty() && pcm.size % frameBytes == 0) {
            "Invalid WAV data length ${pcm.size} for frameBytes=$frameBytes"
        }
        return DecodedWav(sampleRate, channels, bitsPerSample, pcm)
    }

    private fun chunkId(bytes: ByteArray, offset: Int): String =
        String(bytes, offset, 4, Charsets.US_ASCII)

    private fun readUInt16LE(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun readUInt32LE(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xFFL) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFFL) shl 24)
}

/** Simulation-facing side. Only ECS binding and source poses run on Main. */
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
    private val cues = intArrayOf(R.raw.sfx_awaken, R.raw.sfx_sunset, R.raw.sfx_shortwave)
    private val resources = AudioResourceCache<PreparedAudio>(sources.size + cues.size) {
        Log.w("B612", "Symphony buffer cleanup issue", it)
    }
    private val score = SymphonyScore()
    private var ringBlend = 0.0
    private var lastAudition: String? = null
    private var output: SymphonyOutput? = null
    private var owned = emptyArray<PreparedAudio>()
    private var closed = false

    /** I/O and static buffer construction overlap world loading. No PCM copies in a frame. */
    suspend fun preload(context: Context) {
        val raw = context.applicationContext.resources
        resources.preload { index ->
            val loop = index < sources.size
            val id = if (loop) sources[index].res else cues[index - sources.size]
            val name = raw.getResourceEntryName(id)
            val wav = WavPcmReader.read(raw.openRawResource(id))
            PreparedAudio.prepare(name, wav, loop)
        }
    }

    @MainThread
    suspend fun open(context: Context, listenerFrame: Entity) {
        if (output != null) return
        preload(context)
        currentCoroutineContext().ensureActive()
        check(!closed)
        try {
            owned = Array(sources.size + cues.size) { resources[it] }
            for (asset in owned) asset.attach(listenerFrame)
            val mixer = SymphonyOutput(owned, sources.size, musicCount, resources::close)
            mixer.start()
            output = mixer
            Log.i("B612", "Symphony prepared ${sources.size} spatial sources + ${cues.size} object cues")
        } catch (failure: Throwable) {
            close()
            throw failure
        }
    }

    @MainThread
    fun update(
        state: GameState, forward: Vec, dt: Double, auditionId: String?,
        finaleElapsed: Double?, reading: Signals.Reading?,
    ) {
        val mixer = output ?: return
        if (mixer.paused) return
        score.update(state.journal, state.time, finaleElapsed)
        val ear = state.eyeWorldPosition
        val inverse = state.eyeWorldOrientation.inverse()
        val listening = forward.unit()
        val station = state.landedBodyId == Solar.station.id && reading?.canReceive == true
        val listeningPreview = station && !state.journal.playing && Solar.station.id !in state.journal.discovered
        val ensemble = state.journal.playing || station || score.surround
        val audition = SignalMix.audition(state.journal, auditionId)
        if (audition != lastAudition) {
            Log.i("B612", "Album solo=$audition")
            lastAudition = audition
        }
        val alpha = SignalMix.smoothingAlpha(dt)
        ringBlend += ((if (ensemble) 1.0 else 0.0) - ringBlend) * alpha
        val directionalScale = 2.5 * (1.0 - ringBlend)
        val surroundScale = 2.5 * ringBlend
        for (location in uniqueLocations) location.sample(state, ear)
        for (i in sources.indices) {
            val track = owned[i]
            val source = sources[i]
            val location = channelLocations[i]
            val goal: Double
            val position: Vec?
            if (source.music) {
                val direction = location.direction(inverse)
                val alignment = (listening dot direction).coerceIn(0.0, 1.0)
                val ordinary = SignalMix.music(state.journal, source.body.id, location.distance,
                    alignment, audition, station)
                goal = score.gain(i, if (listeningPreview && audition == null) ordinary * .42 else ordinary)
                val ring = surround[i]
                position = if (finaleElapsed != null) SymphonyScore.concertPosition(i, finaleElapsed) else Vec(
                    direction.x * directionalScale + ring.x * surroundScale,
                    direction.y * directionalScale + ring.y * surroundScale,
                    direction.z * directionalScale + ring.z * surroundScale,
                )
            } else {
                goal = SignalMix.ambience(location.distance - source.body.radius) * score.ambienceScale
                position = if (goal <= 0.0) null else location.direction(inverse) * 2.0
            }
            if (position != null) track.place(position, track.target == 0.0 && goal > 0.0)
            track.target = goal
        }
        val cue = score.cue
        if (cue != null) {
            val source = owned[sources.size + cue.ordinal]
            val signal = score.signal
            val delta = when {
                signal == null -> ear * -1.0
                reading?.signal == signal -> reading.toLandmark
                else -> {
                    val orbit = state.bodies.first { it.body.id == signal.id }
                    signal.worldPoint(orbit, state.time) - ear
                }
            }
            source.place(score.cuePosition(inverse.rotate(delta)), score.trigger)
            if (score.trigger) {
                source.target = if (finaleElapsed != null) .30 else cue.trim
                source.event++
            }
        }
        mixer.publish(dt, state.demo)
    }

    fun pause() = output?.setSuspended(true)
    fun resume() = output?.setSuspended(false)

    @MainThread
    override fun close() {
        if (closed) return
        closed = true
        val mixer = output
        output = null
        for (asset in owned) asset.detach()
        owned = emptyArray()
        // A failed or cancelled open may never have transferred ownership to a worker.
        if (mixer != null) mixer.close()
        else Dispatchers.IO.dispatch(EmptyCoroutineContext, Runnable { resources.close() })
    }
}

/** One owner for every prepared hardware buffer, including a batch still in flight. A null batch
 * means the owner was closed. Concurrent preload callers share one successful load. */
internal class AudioResourceCache<T : Closeable>(
    private val count: Int, private val onCloseError: (Throwable) -> Unit,
) : Closeable {
    private val loading = Mutex()
    private val empty = emptyList<T>()
    private val published = AtomicReference<List<T>?>(empty)

    private fun batch() = published.get() ?: throw CancellationException("Symphony closed")

    operator fun get(index: Int): T = batch()[index]

    suspend fun preload(validate: (T) -> Unit = {}, load: (Int) -> T) {
        if (batch().isNotEmpty()) return
        withContext(Dispatchers.IO) {
            loading.withLock {
                val caller = currentCoroutineContext()
                caller.ensureActive()
                if (batch().isNotEmpty()) return@withLock
                // Until atomic publication the loading coroutine owns every pending handle.
                val pending = ArrayList<T>(count)
                try {
                    for (i in 0 until count) {
                        ensureActive()
                        batch() // A concurrent close cancels the rest of the batch.
                        val resource = load(i)
                        pending.add(resource)
                        ensureActive()
                        validate(resource)
                    }
                    caller.ensureActive()
                    if (!published.compareAndSet(empty, pending)) throw CancellationException("Symphony closed")
                } catch (failure: Throwable) {
                    release(pending)
                    throw failure
                }
            }
        }
    }

    override fun close() {
        release(published.getAndSet(null) ?: return)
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
            if (unmuting || x.isNaN() || abs(px - x) + abs(py - y) + abs(pz - z) >= POSITION_DEADBAND) {
                // Never reveal a previously silent source at a stale position.
                if (runCatching { writePosition(px, py, pz) }.isSuccess) {
                    x = px
                    y = py
                    z = pz
                } else if (next > volume) return
            }
        } else if (unmuting) return
        if (next != volume && (next == 0f || abs(next - volume) >= VOLUME_DEADBAND)) {
            if (runCatching { writeVolume(next) }.getOrDefault(false)) volume = next
        }
    }

    companion object {
        const val POSITION_DEADBAND = 0.015f
        const val VOLUME_DEADBAND = 0.008f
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
