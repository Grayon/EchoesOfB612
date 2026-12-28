package com.b612.echoes.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import androidx.annotation.MainThread
import com.b612.echoes.physics.Vec
import com.b612.echoes.scene.pose
import com.pico.spatial.audio.SpatialAudioTrackExtension
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.Dispatchers
import java.io.Closeable
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * One preloaded hardware buffer. The extension is attached/detached only on the ECS thread.
 * The UI publishes the last desired level and pose. Android playback calls belong exclusively
 * to the mixer after startup. A missing extension still has a phase-coherent stereo path.
 */
internal class PreparedAudio private constructor(
    val name: String,
    val track: AudioTrack,
    val frames: Int,
    val sampleRate: Int,
    extension: SpatialAudioTrackExtension?,
) : Closeable {
    private val attachment = AtomicReference(extension)
    private var node: Entity? = null
    private var spatial = false
    @Volatile var target = 0.0
    @Volatile var position = Vec.FORWARD
    @Volatile var event = 0L

    @MainThread
    fun attach(parent: Entity) {
        val ext = attachment.get() ?: return
        try {
            val child = Entity()
            node = child
            child.setName("Audio_$name")
            check(parent.addChild(child))
            ext.attachToEntityWithAudioTrack(child, track)
            spatial = ext.enableSpatialAudio(true, track)
            check(spatial)
        } catch (failure: Throwable) {
            if (failure !is Exception && failure !is LinkageError) throw failure
            Log.w("B612", "Stereo fallback for $name", failure)
            detach()
        }
    }

    @MainThread
    fun detach() {
        val child = node
        node = null
        runCatching { attachment.getAndSet(null)?.release() }
        runCatching { child?.destroy() }
    }

    @MainThread
    fun place(p: Vec, force: Boolean = false) {
        val old = position
        if (!force && abs(old.x-p.x) + abs(old.y-p.y) + abs(old.z-p.z) < SpatialVoice.POSITION_DEADBAND) return
        node?.pose?.position = Vector3(p.x.toFloat(), p.y.toFloat(), p.z.toFloat())
        position = p
    }

    @Suppress("DEPRECATION") // Per-channel gains are required only on non-spatial devices.
    fun setVolume(level: Float): Boolean {
        if (spatial) return track.setVolume(level) == AudioTrack.SUCCESS
        val p = position
        val pan = (p.x / p.length.coerceAtLeast(.01)).coerceIn(-1.0, 1.0)
        return track.setStereoVolume(
            level * sqrt(.5 - .45 * pan).toFloat(),
            level * sqrt(.5 + .45 * pan).toFloat(),
        ) == AudioTrack.SUCCESS
    }

    fun refreshPan(level: Float) {
        if (!spatial) check(setVolume(level))
    }

    override fun close() {
        // A cancelled preload may have configured an extension without ever attaching it.
        attachment.getAndSet(null)?.let { releaseOnMain(it) }
        track.release()
    }

    companion object {
        private fun releaseOnMain(ext: SpatialAudioTrackExtension) {
            Dispatchers.Main.dispatch(EmptyCoroutineContext, Runnable { runCatching { ext.release() } })
        }

        /** Called by AudioResourceCache on Dispatchers.IO, including the initial PCM copy. */
        fun prepare(name: String, wav: DecodedWav, loop: Boolean): PreparedAudio {
            check(wav.channels == 1 && wav.bitsPerSample == 16 && wav.frameCount > 0)
            fun build(spatial: Boolean): PreparedAudio {
                val builder = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(wav.sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(wav.pcmBytes.size)
                val ext = if (spatial) SpatialAudioTrackExtension() else null
                var pending: AudioTrack? = null
                try {
                    ext?.spatialAudioTrackExtensionConfig(SpatialAudioTrackExtension.SpatialAudioMode.OBJECT, false, builder)
                    val track = builder.build()
                    pending = track
                    // A static track only becomes INITIALIZED once its first PCM data has arrived.
                    val pcm = wav.pcmBytes
                    check(track.write(pcm, 0, pcm.size, AudioTrack.WRITE_NON_BLOCKING) == pcm.size)
                    check(track.state == AudioTrack.STATE_INITIALIZED)
                    if (loop) check(track.setLoopPoints(0, wav.frameCount, -1) == AudioTrack.SUCCESS)
                    check(track.setVolume(0f) == AudioTrack.SUCCESS)
                    return PreparedAudio(name, track, wav.frameCount, wav.sampleRate, ext)
                } catch (failure: Throwable) {
                    if (ext != null) releaseOnMain(ext)
                    pending?.release()
                    throw failure
                }
            }
            return try {
                build(true)
            } catch (failure: Throwable) {
                if (failure !is Exception && failure !is LinkageError) throw failure
                Log.i("B612", "Spatial extension unavailable for $name, using stereo")
                build(false)
            }
        }
    }
}

/** Own all transport, gain, pitch, phase polling and AudioTrack disposal on one background
 * thread. A frame writes only the latest targets and unparks the consumer. No runnable or
 * queue per frame, and a pause / close wakes the worker even without further simulation ticks. */
internal class SymphonyOutput(
    private val tracks: Array<PreparedAudio>,
    private val loops: Int,
    private val music: Int,
    private val release: () -> Unit,
) : Closeable {
    private val thread = Thread(::pump, "B612-Symphony")
    @Volatile private var closed = false
    @Volatile var paused = false
        private set
    @Volatile private var seconds = 0.0
    @Volatile private var demo = false
    private val group = SymphonyPlayback(loops, { i -> LoopVoice(tracks[i], i < music) }) {
        Log.w("B612", it)
    }
    private var clock = SignalMix.MusicClock(music)
    private var elapsed = 0.0
    private var checkIn = .45
    private var reportAt = 0.0
    private val consumed = LongArray(tracks.size)
    private var active = -1

    fun start() = thread.start()

    fun publish(dt: Double, verbose: Boolean) {
        demo = verbose
        seconds += dt.coerceAtLeast(1e-6)
        LockSupport.unpark(thread)
    }

    fun setSuspended(value: Boolean) {
        paused = value
        LockSupport.unpark(thread)
    }

    override fun close() {
        closed = true
        LockSupport.unpark(thread)
    }

    private fun pump() {
        var last = 0.0
        try {
            while (!closed) {
                if (paused != group.suspended) {
                    if (paused) {
                        group.pause()
                        if (active >= 0) runCatching { tracks[active].track.pause() }
                    } else {
                        if (group.resume()) {
                            clock.resetFilters()
                            checkIn = .6
                        }
                        if (active >= 0) runCatching { tracks[active].track.play() }
                    }
                }
                val now = seconds
                if (paused || now == last) {
                    LockSupport.park()
                    continue
                }
                val dt = (now - last).coerceAtMost(.15)
                last = now
                updateCues()
                updateGroup(dt)
            }
        } finally {
            group.close()
            release()
        }
    }

    private fun updateCues() {
        for (i in loops until tracks.size) {
            val asset = tracks[i]
            val event = asset.event
            if (event == consumed[i]) continue
            consumed[i] = event
            runCatching {
                if (active >= 0) tracks[active].track.stop()
                active = -1
                val t = asset.track
                if (t.playState != AudioTrack.PLAYSTATE_STOPPED) t.stop()
                check(t.setPlaybackHeadPosition(0) == AudioTrack.SUCCESS)
                check(asset.setVolume(asset.target.toFloat()))
                t.play()
                active = i
            }.onFailure { Log.w("B612", "Object cue unavailable: ${asset.name}", it) }
        }
        if (active >= 0) {
            val asset = tracks[active]
            if (asset.track.playbackHeadPosition >= asset.frames ||
                asset.track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                active = -1
            }
        }
    }

    private fun updateGroup(dt: Double) {
        if (!group.playing) {
            if (!group.start(dt)) return
            clock = SignalMix.MusicClock(music)
            elapsed = 0.0
            checkIn = .45
            reportAt = 0.0
            Log.i("B612", "Symphony same-frame play ${group.channels.size}/$loops")
        }
        elapsed += dt
        val alpha = SignalMix.smoothingAlpha(dt)
        val fade = clock.gain(elapsed)
        for (i in 0 until loops) {
            val asset = tracks[i]
            val goal = if (i < music) asset.target * fade else asset.target
            group.channels[i].mix(goal, alpha, asset.position)
        }
        checkIn -= dt
        if (checkIn <= 0) {
            synchronize()
            checkIn = if (clock.warmingUp) .30 else .65
        }
    }

    private fun synchronize() {
        val voices = group.channels
        val cursor = List(music) { i -> runCatching { voices[i].cursor() }.getOrDefault(-1L) }
        val warmingUp = clock.warmingUp
        val rates = clock.sample(cursor, elapsed)
        if (warmingUp != clock.warmingUp ||
            (elapsed >= reportAt && (demo || Log.isLoggable("B612", Log.DEBUG)))) {
            val playing = (0 until music).count { i -> runCatching { voices[i].isPlaying() }.getOrDefault(false) }
            val skew = clock.skewMs?.let { "${it}ms" } ?: "unavailable"
            Log.i("B612", "Symphony active=$playing/$music positions=$cursor skew=$skew " +
                "warmup=${clock.warmingUp} elapsed=$elapsed")
            reportAt = elapsed + if (elapsed < 5.0) .6 else 5.0
        }
        for (i in rates.indices) voices[i].tune(rates[i])
    }

    /** New wrappers on retry reset the static buffer cursor. Native tracks live until shutdown. */
    private class LoopVoice(private val asset: PreparedAudio, private val music: Boolean) : SpatialVoice() {
        private val track = asset.track
        private val trim = if (music) SignalMix.MUSIC_TRIM else .42f
        private var volume = 0f

        init {
            check(asset.setVolume(0f))
            check(track.setPlaybackHeadPosition(0) == AudioTrack.SUCCESS)
            check(track.setLoopPoints(0, asset.frames, -1) == AudioTrack.SUCCESS)
        }

        override fun play(): Boolean = resume()

        override fun pause(): Boolean {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
            return track.playState != AudioTrack.PLAYSTATE_PLAYING
        }

        override fun resume(): Boolean {
            if (!music && volume == 0f) return true
            track.play()
            return track.playState == AudioTrack.PLAYSTATE_PLAYING
        }

        override fun stop(): Boolean {
            if (track.playState != AudioTrack.PLAYSTATE_STOPPED) track.stop()
            return true
        }

        override fun isPlaying() =
            if (music) track.playState == AudioTrack.PLAYSTATE_PLAYING else playing && !paused

        override fun cursor(): Long {
            val frames = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
            return (frames * 1000L / asset.sampleRate) % SignalMix.LOOP_MS
        }

        override fun writeVolume(volume: Float): Boolean {
            val next = (volume * trim).coerceIn(0f, 1f)
            if (!asset.setVolume(next)) return false
            this.volume = next
            if (!music) {
                if (next == 0f) return pause()
                if (playing && !paused && track.playState != AudioTrack.PLAYSTATE_PLAYING) track.play()
            }
            return true
        }

        override fun writeRate(rate: Float): Boolean {
            track.playbackParams = track.playbackParams.setSpeed(rate)
            return true
        }

        override fun writePosition(x: Float, y: Float, z: Float) {
            // The bound ECS entity already moved on Main. Re-pan only the stereo fallback.
            if (volume > 0f) asset.refreshPan(volume)
        }

        override fun close() {
            stop()
        }
    }
}
