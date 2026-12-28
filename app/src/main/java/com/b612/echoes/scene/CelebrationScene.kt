package com.b612.echoes.scene

import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.GameState
import com.b612.echoes.model.OrbitState
import com.b612.echoes.model.Signal
import com.b612.echoes.model.Signals
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.SurfaceGeometry
import com.b612.echoes.physics.Vec
import com.b612.echoes.scene.CelebrationGeometry as Forms
import com.b612.echoes.scene.CelebrationTimeline as Cue
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3
import java.io.Closeable
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.yield

/** A single event clock, independent of the current targeting readout. Positions here are in
 * observer-centred inertial metres, like the parent Firmament. The seat owns all child models. */
internal class CelebrationScene(
    private val sky: Entity,
    private val fx: LightLibrary,
) : Closeable {
    private val layers = ArrayList<Layer>()
    private var stamp = 0

    // Skip native visibility reads, and only toggle enabled when a layer actually enters or leaves.
    private inner class Layer(private val model: Entity) {
        private var shown = false
        private var last = -1
        fun show(at: Vec, turn: Attitude, width: Double, height: Double = width) {
            if (width < .001 || height < .001) return
            val pose = model.pose
            pose.position = at.vector()
            pose.quaternion = turn.quat()
            pose.scaleVector = Vector3(width.toFloat(), height.toFloat(), width.toFloat())
            last = stamp
            if (!shown) {
                model.enabled = true
                shown = true
            }
        }

        fun retire() {
            if (shown && last != stamp) {
                model.enabled = false
                shown = false
            }
        }
    }

    private fun layer(
        name: String, color: Int, intensity: Float, key: String = name, make: LightMesh.() -> Unit,
    ) = Layer(fx.model(sky, name, color, intensity, key, make)).also { layers.add(it) }

    private lateinit var crystal: Layer
    private lateinit var waves: Array<Layer>
    private lateinit var sparks: Layer
    private lateinit var ribbon: Layer
    private lateinit var pillar: Layer
    private val figures = ArrayList<Layer>()
    private val halos = ArrayList<Layer>()
    private val crowns = ArrayList<Layer>()
    private lateinit var orrery: Layer
    private lateinit var inner: Layer
    private lateinit var outer: Layer
    private lateinit var dust: Layer
    private lateinit var crimson: Layer
    private lateinit var gold: Layer
    private lateinit var scarf: Layer
    private lateinit var aurora: Layer
    private lateinit var domes: Array<Layer>
    private lateinit var charts: Array<Layer>
    private lateinit var grass: Layer

    private var acquired = Double.NaN
    private var source: Signal? = null
    private var bodyOrigin = Vec.ZERO
    private var onFoot = false
    private var lead = Vec.ZERO

    suspend fun build() {
        crystal = layer("RisingCrystal", 0xffd678, .80f) { Forms.crystal(this) }
        waves = Array(Cue.WAVE_COUNT) { i ->
            layer("Ripple$i", if (i == 1) 0xffbd74 else 0xffecb2, .52f, "EchoFront") { Forms.wave(this) }
        }
        sparks = layer("Fountain", 0xffdf8d, .74f) { Forms.sparks(this) }
        ribbon = layer("SongRibbon", 0xffc97b, .58f) { Forms.ribbon(this) }
        pillar = layer("SkyChord", 0xfff3c2, .48f) { Forms.pillar(this) }
        for (signal in Signals.primary) {
            yield()
            val id = signal.id
            figures.add(layer("Awaken_$id", signal.color, 1.25f, ConstellationGeometry.key(id)) {
                ConstellationGeometry.build(id, this)
            })
            halos.add(layer("HaloEcho_$id", signal.color, .38f, "ResonantCrown") { Forms.crown(this) })
            crowns.add(layer("Fireflies_$id", signal.color, .38f, "ResonantCrown") { Forms.crown(this) })
        }
        yield()
        orrery = layer("Orrery", 0xffdf91, 1.4f) { Forms.orrery(this) }
        inner = layer("InnerLights", 0xffedb6, 1.45f) { Forms.planets(this, 0) }
        outer = layer("OuterLights", 0xffedb6, 1.45f) { Forms.planets(this, 3) }
        dust = layer("GoldenRecord", 0xffdf8d, .74f) { Forms.recordDust(this) }
        crimson = layer("SunsetSilk", 0xff3323, .65f, "SunsetArch") { Forms.sunset(this) }
        gold = layer("SunsetGilt", 0xffc557, .86f, "SunsetArch") { Forms.sunset(this) }
        yield()
        scarf = layer("SilkenBreeze", 0xffce62, .55f, "Silk") { Forms.scarf(this) }
        aurora = layer("GuardianAurora", 0xffa458, .43f, "Silk") { Forms.scarf(this) }
        domes = Array(Cue.WAVE_COUNT) { i ->
            layer("RadioDome$i", if (i == 1) 0xffcc6c else 0x73bcff, .45f, "Shortwave") { Forms.radioDome(this) }
        }
        charts = Array(3) { i -> layer("Cipher$i", 0xffdf8d, .60f, "NightCipher") { Forms.starChart(this) } }
        grass = layer("MidnightMeadow", 0x74caff, .63f) { Forms.grass(this) }
    }

    fun draw(state: GameState, eyePosition: Vec, finaleElapsed: Double?) {
        stamp++
        val journal = state.journal
        val time = state.time
        val active = if (Cue.active(journal, time)) journal.latest else null
        val age = time - journal.acquiredAt
        val restore = if (finaleElapsed == null) 1.0 else
            Cue.smooth(FinaleChoreography.WAVE, FinaleChoreography.CROSSING, finaleElapsed)
        for (index in state.bodies.indices) {
            val orbit = state.bodies[index]
            val id = orbit.body.id
            if (id !in journal.discovered) continue
            val signal = Signals.byId[id] ?: continue
            val center = orbit.center - eyePosition
            val distance = center.length.coerceAtLeast(.001)
            val t = if (id == journal.latest) age.coerceAtLeast(0.0) else Cue.ENCORE
            when (orbit.body) {
                Solar.station -> if (distance < 90.0) station(time, t, center, eyePosition)
                Solar.shadow -> if (distance < 120.0) shadow(time, t, center, distance)
                else -> {
                    val i = Signals.primary.indexOf(signal)
                    if (i < 0) continue
                    if (id == active) awakening(i, state, orbit, center, t)
                    if (restore > 0.0) afterglow(i, signal, center, distance, time, Cue.crown(t) * restore)
                }
            }
        }
        for (i in layers.indices) layers[i].retire()
    }

    private fun yaw(angle: Double) = Attitude.axisAngle(Vec.UP, angle)

    private fun awakening(index: Int, state: GameState, orbit: OrbitState, center: Vec, t: Double) {
        val signal = Signals.primary[index]
        val frame = SurfaceGeometry.rotation(orbit.body, state.time)
        if (source !== signal || state.journal.acquiredAt != acquired) {
            acquired = state.journal.acquiredAt
            source = signal
            onFoot = state.phase == GamePhase.ON_FOOT_SURFACE
            val local = frame.inverse()
            val eye = local.rotate(center * -1.0)
            val forward = local.rotate(state.eyeWorldOrientation.rotate(Vec.FORWARD))
            bodyOrigin = Cue.origin(signal, eye, forward, onFoot, state.terrain)
            lead = Cue.skyLead(signal, bodyOrigin, eye, forward, onFoot)
        }
        val up = frame.rotate(bodyOrigin.unit())
        val align = frame * Attitude.between(Vec.UP, bodyOrigin.unit())
        val origin = center + frame.rotate(bodyOrigin)
        val beat = cos(Cue.BEAT * t)
        if (t < 1.4) {
            val launch = if (onFoot) SurfaceGuidePath.crystalBaseOffset(origin, up) else origin
            val rise = Cue.crystalRise(t)
            val size = (1.0 + 1.1 * rise) * (1.0 - Cue.smooth(.82, 1.4, t))
            crystal.show(launch * (1.0 - rise) + (origin + up * 5.8) * rise, align * yaw(4.0 * t),
                size * if (onFoot) 1.0 else 2.6)
            for (i in waves.indices) {
                val f = Cue.wave(t, i)
                if (f <= 0.0 || f >= 1.0) continue
                val height = f * (1.3 + i * 1.6)
                waves[i].show(launch + up * height, align * yaw(i + .66 * f),
                    Cue.waveRadius(f), 4.8 * sin(PI * f))
            }
        }
        if (t < 2.65) {
            val life = Cue.envelope(t, .0, .38, 1.5, 2.65)
            // Full azimuth, with an empty centre wider than the cockpit; never sweep across the eyes.
            sparks.show(up * (-2.5 + 4.3 * Cue.smooth(.0, 2.65, t)),
                align * yaw(.24 * t), 1.0 + .17 * t, life)
        }
        val ascent = frame.rotate(lead) + up * Cue.totemHeight(t)
        val helix = Cue.helix(t)
        if (helix > .001) {
            val turn = Attitude.between(up, ascent.unit()) * align * yaw(1.85 * t)
            ribbon.show(origin, turn, helix * (1.0 + .055 * beat), helix * ascent.length / 8.8)
            pillar.show(origin, align * yaw(-.72 * t), helix, helix * (1.0 + .026 * beat))
        }
        val reveal = Cue.totem(t)
        if (reveal > .001) {
            val at = origin + ascent
            // Project local +Z towards the observer, even from directly beneath the sculpture.
            val pitch = asin((at.unit() dot up).coerceIn(-1.0, 1.0))
            val pose = SurfaceGuidePath.uprightPanelFacing(at, up) *
                Attitude.axisAngle(Vec.RIGHT, pitch) * yaw(.49 * sin(1.34 * t))
            val radius = reveal * ((if (onFoot) 3.4 else 3.0) + .12 * beat)
            figures[index].show(at, pose, radius * (1.0 + .22 * (1.0 - reveal)), radius)
        }
    }

    private fun afterglow(
        index: Int, signal: Signal, center: Vec, distance: Double, time: Double, reveal: Double,
    ) {
        if (reveal < .001) return
        val r = signal.body.radius
        val angle = time * .14 + index
        if (distance < r + 56.0) {
            val anchor = SurfaceGeometry.rotation(signal.body, time).rotate(signal.anchor * r)
            val at = center + anchor
            if (at.length < 56.0) {
                val up = anchor.unit()
                crowns[index].show(at + up * (3.45 + .16 * sin(angle * 5)),
                    Attitude.between(Vec.UP, up) * yaw(2.0 * angle), reveal * 1.72)
            }
        }
        if (distance > r * 1.28) {
            val scale = renderCompressedDistance(distance) / distance
            val size = r * scale * (1.17 + .023 * sin(4.0 * angle)) * reveal
            val face = Attitude.between(Vec.UP, center.unit()) * yaw(angle)
            halos[index].show(center * scale, face, size)
        }
    }

    private fun station(time: Double, t: Double, center: Vec, eye: Vec) {
        val frame = SurfaceGeometry.rotation(Solar.station, time)
        val horn = center + frame.rotate(Signals.station.anchor * Solar.station.radius + Cue.horn)
        val up = frame.rotate(Vec.UP)
        val accent = cos(t * Cue.BEAT)
        val size = Cue.orrery(t) * (1.0 + .027 * accent)
        val lift = .84 + .19 * size + .026 * sin(1.7 * time)
        val focus = horn + up * lift
        val tilt = frame * yaw(time * .17) * Attitude.axisAngle(Vec.RIGHT, .47)
        orrery.show(focus, tilt, size)
        inner.show(focus, tilt * yaw(-time * .94), size)
        outer.show(focus, tilt * yaw(-time * .49), size)
        if (t >= Cue.ENCORE) return
        val cloud = Cue.envelope(t, .0, 1.0, 5.35, Cue.ENCORE)
        dust.show(center + up * (1.68 * Cue.smooth(.0, Cue.ENCORE, t)), frame * yaw(t * .55), 1.0, cloud)
        // A pair of growing peaks erupts from behind the rotating solar limb, then sinks into it.
        val red = Cue.sunset(t, 0)
        val amber = Cue.sunset(t, 1)
        val sun = eye * -1.0
        val radius = Solar.sun.radius
        if (red > 0.0) crimson.show(sun, frame * Attitude.axisAngle(Vec.FORWARD, -.19 + .048 * t),
            radius * (.70 + red * (.36 + .015 * accent)))
        if (amber > 0.0) gold.show(sun, frame * Attitude.axisAngle(Vec.FORWARD, .24 - .056 * t),
            radius * (.70 + amber * (.315 + .012 * accent)))
    }

    private fun shadow(time: Double, t: Double, center: Vec, distance: Double) {
        val anchor = Signals.shadow.anchor
        val rotation = SurfaceGeometry.rotation(Solar.shadow, time)
        val frame = rotation * Attitude.between(Vec.UP, anchor.unit())
        val knot = center + rotation.rotate(anchor * Solar.shadow.radius)
        val up = frame.rotate(Vec.UP)
        val flow = Cue.scarf(t)
        // One high belt wraps the asteroid, a second lobed belt curls through the local sky.
        aurora.show(center, frame * yaw(-.085 * time), 3.3, 3.95 * flow)
        if (distance > 65.0) return
        scarf.show(knot + up * 1.35, frame * yaw(.13 * time), 1.06, flow * (1.0 + .073 * sin(time)))
        grass.show(knot + up * (.18 * sin(1.4 * time)), frame * yaw(.062 * time),
            1.0, Cue.smooth(.0, .95, t) * (.93 + .07 * cos(t * Cue.BEAT)))
        for (i in domes.indices) {
            val f = Cue.radioWave(t, i)
            if (f <= .0 || f >= 1.0) continue
            val r = 1.0 + 33.0 * f
            domes[i].show(knot, frame * yaw(i * .52 - f * .8), r, r * (1 - Cue.smooth(.73, 1.0, f)))
        }
        for (i in charts.indices) {
            val lit = Cue.nightSky(t, i)
            if (lit > 0.0) charts[i].show(knot - up * (14 * (1.0 - lit)),
                frame * yaw(2.58 * i + .018 * time), 1.0 + i * .24, lit)
        }
    }

    override fun close() {
        // Native ownership remains with the seat's recursive destruction, including partial builds.
        layers.clear()
        figures.clear()
        halos.clear()
        crowns.clear()
    }
}
