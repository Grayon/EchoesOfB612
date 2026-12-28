package com.b612.echoes.scene

import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.GameState
import com.b612.echoes.model.Signals
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.Vec
import com.b612.echoes.scene.FinaleChoreography as Score
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.yield
import kotlin.math.PI
import kotlin.math.sin

/**
 * The bridges, lotus and expanding wave are in the observer-centred inertial sky.
 * Near memories live around the vessel. Neither space follows the tracked head.
 * All entities are owned by the seat hierarchy, except the borrowed closing panel.
 */
internal class FinaleScene(
    private val sky: Entity,
    private val seat: Entity,
    private val closingLine: Entity?,
    private val fx: LightLibrary,
) {
    private class Voice(val dial: Entity, val bridge: Entity, val comet: Entity, val tilt: Attitude)
    private val voices = ArrayList<Voice>(6)
    private val petals = ArrayList<Entity>(Score.LAYERS)
    private val memories = ArrayList<Entity>(5)
    private val aurora = ArrayList<Entity>(2)
    private val waves = ArrayList<Entity>(2)
    private val crown = sky.node("SolarMandala").apply { enabled = false }
    private val solarFacing = SolarBillboardTracker()
    private val distant = sky.node("SymphonySky").apply { enabled = false }
    private val cabin = seat.node("SymphonyCanopy").apply { enabled = false }
    private val rim = cabin.node("SymphonyRim").apply { enabled = false }
    private lateinit var curtain: Entity
    private var turn = 0.0
    private var previousTime = 0.0
    private var visible = false
    private var lastCardSize = 1f

    fun close() {
        // The enclosing session destroys all seat descendants and detaches the borrowed panel.
        voices.clear()
        petals.clear()
        memories.clear()
        aurora.clear()
        waves.clear()
    }

    suspend fun build() {
        closingLine?.pose?.apply {
            position = Score.cardPosition.vector()
            quaternion = Attitude.axisAngle(Vec.RIGHT, Score.CARD_TILT).quat()
        }
        rim.components.set(PointLightComponent(
            SpaceLighting.FINALE_RIM_COLOR.toColor4(), SpaceLighting.FINALE_RIM_INTENSITY,
            SpaceLighting.FINALE_RIM_RADIUS,
        ))
        Signals.primary.forEachIndexed { i, signal ->
            voices += Voice(
                fx.model(distant, "StarDial$i", signal.color, .82f, "StarDial") { FinaleGeometry.planet(this) },
                fx.model(distant, "StarBridge$i", signal.color, 1.02f, "StarBridge") { FinaleGeometry.bridge(this) },
                fx.model(distant, "StarComet$i", 0xfff1c7, 1.12f, "StarComet") { FinaleGeometry.comet(this) },
                Attitude.axisAngle(Vec.UP, i * 2.4 + .56),
            )
            if (i % 2 == 0) yield()
        }
        repeat(Score.LAYERS) { i ->
            val color = if (i % 2 == 0) 0xffcd70 else 0xffedbb
            petals += fx.model(crown, "MandalaPetal$i", color, .69f) { FinaleGeometry.lotus(this, i) }
            yield()
        }
        curtain = fx.model(crown, "MandalaCurtain", 0xff944e, .23f) { FinaleGeometry.corona(this) }
        val landmarks = listOf(Solar.rose, Solar.well, Solar.twilight, Solar.ring, Solar.shadow)
        landmarks.forEachIndexed { i, body ->
            val signal = Signals.byId.getValue(body.id)
            val tint = if (body == Solar.shadow) 0xffcb70 else signal.color
            memories += fx.model(cabin, "SymphonyMemory$i", tint, 1.25f, ConstellationGeometry.key(body.id)) {
                ConstellationGeometry.build(body.id, this)
            }
            if (i % 2 == 0) yield()
        }
        repeat(2) { i ->
            aurora += fx.model(cabin, "CanopyStream$i", if (i == 0) 0xffc471 else 0xffe6ad, .42f) {
                FinaleGeometry.aurora(this, i)
            }
            yield()
            waves += fx.model(distant, "AuroraFront$i", if (i == 0) 0x7bbfff else 0xffd788, .32f, "AuroraFront") {
                FinaleGeometry.wave(this)
            }
            yield()
        }
    }

    private fun Entity.show(value: Boolean): Boolean {
        if (selfEnabled != value) enabled = value
        return value
    }

    fun draw(state: GameState, eyePosition: Vec, finaleElapsed: Double?, showFinaleCard: Boolean) {
        val active = finaleElapsed != null
        val unlocked = state.journal.complete || active
        if (!unlocked && !visible) return
        visible = unlocked
        val t = finaleElapsed ?: Signals.DURATION
        val delta = (state.time - previousTime).coerceIn(0.0, .1)
        previousTime = state.time
        cabin.show(active)
        distant.show(active)
        closingLine?.let { panel ->
            if (panel.show(showFinaleCard && (t < Score.LOTUS || t >= Score.WAVE))) {
                val size = if (t < Score.WAVE) 1f else (.83 + .17 * Score.ease(t, Score.WAVE, Score.WAVE + .9)).toFloat()
                if (size != lastCardSize) {
                    panel.pose.scaleVector = Vector3(size)
                    lastCardSize = size
                }
            }
        }
        if (!crown.show(unlocked)) return

        // Solar centre is the world origin. Apply the same perspective as SolarSystemScene.
        val distance = eyePosition.length.coerceAtLeast(.001)
        val depth = renderCompressedDistance(distance)
        val sun = eyePosition * (-depth / distance)
        val radius = Solar.sun.radius * depth / distance
        val normal = sun.unit()
        val facing = solarFacing.orient(normal, delta)
        val c = OrbitVisuals.limbCosine(distance)
        turn += delta * (.16 + .84 * Score.petal(t, 0))
        drawLotus(t, sun * (c * c), facing, radius * c, active || state.journal.playing)
        if (!active) return
        drawVoices(t, state, eyePosition, sun, radius)
        drawCanopy(t)
        if (rim.show(t > Score.LOTUS - 1.0 && t < Signals.DURATION &&
                (state.phase == GamePhase.COCKPIT_FLIGHT || state.phase == GamePhase.LANDED_IDLE))) {
            rim.pose.position = Score.rimPosition(t).vector()
        }
        for (i in waves.indices) {
            val age = t - i * .38
            val wave = waves[i]
            if (!wave.show(age >= Score.WAVE && age < 24.0)) continue
            wave.pose.apply {
                position = sun.vector()
                quaternion = (facing * Attitude.axisAngle(Vec.FORWARD, i * .28 + .085 * age)).quat()
                scaleVector = Vector3(Score.waveRadius(age, radius, depth).toFloat())
            }
        }
    }

    private fun drawVoices(t: Double, state: GameState, eye: Vec, sun: Vec, solarRadius: Double) {
        for (i in voices.indices) {
            val voice = voices[i]
            val body = Signals.primary[i].body
            val orbit = state.bodies.firstOrNull { it.body == body }
            val fire = Score.ignition(t, i)
            if (!voice.dial.show(fire > .002 && orbit != null) || orbit == null) {
                voice.bridge.show(false)
                voice.comet.show(false)
                continue
            }
            val offset = orbit.center - eye
            val distance = offset.length.coerceAtLeast(.001)
            val compression = renderCompressedDistance(distance) / distance
            val center = offset * compression
            val beat = Score.pulse(t, .54 * i)
            voice.dial.pose.apply {
                position = center.vector()
                quaternion = (Attitude.between(Vec.FORWARD, offset.unit()) *
                    Attitude.axisAngle(Vec.FORWARD, .28 * t + i)).quat()
                scaleVector = Vector3((body.radius * compression * fire * (1.0 + .034 * beat)).toFloat())
            }
            val growth = Score.bridgeScale(t, i)
            val span = sun - center
            val length = span.length
            val show = growth > .002 && length > .001
            voice.comet.show(show)
            if (!voice.bridge.show(show)) continue

            val orient = Attitude.between(Vec.UP, span.unit()) * voice.tilt
            // Collinear distant worlds often compress almost onto the Sun. Bow their
            // arcs beyond the limb rather than losing both filaments inside the sphere.
            val bow = maxOf(length, solarRadius * 5.1) * growth
            val reach = length * growth
            voice.bridge.pose.apply {
                position = center.vector()
                quaternion = orient.quat()
                scaleVector = Vector3(bow.toFloat(), reach.toFloat(), bow.toFloat())
            }
            val u = Score.cometFraction(t, i)
            val path = Score.braid(u, 1.0)
            val point = center + orient.rotate(Vec(path.x * bow, path.y * reach, path.z * bow))
            val tangent = Score.braid(u + .002, 1.0) - path
            voice.comet.pose.apply {
                position = point.vector()
                quaternion = (orient * Attitude.between(Vec.UP,
                    Vec(tangent.x * bow, tangent.y * reach, tangent.z * bow).unit())).quat()
                val scale = point.length * (.020 + .003 * beat) * growth * sin(PI * u)
                scaleVector = Vector3(scale.toFloat().coerceAtLeast(.001f))
            }
        }
    }

    private fun drawLotus(t: Double, center: Vec, facing: Attitude, radius: Double, performed: Boolean) {
        crown.pose.apply {
            position = center.vector()
            quaternion = facing.quat()
            scaleVector = Vector3(radius.toFloat())
        }
        for (i in petals.indices) {
            val petal = petals[i]
            val amount = Score.petal(t, i)
            // One glint marks 6/6. The inner pair survives as the free-roam gold crown.
            if (!petal.show(i == 0 || (i == 1 && performed) || amount > .002)) continue
            val radiusFactor = if (i < 2) .966 + amount * .08 else .48 + amount * .52
            val tilt = (.043 + .022 * i) * sin(.52 * turn + i)
            petal.pose.apply {
                quaternion = (Attitude.axisAngle(Vec.RIGHT, tilt) *
                    Attitude.axisAngle(Vec.FORWARD, turn * Score.petalSpeed(i))).quat()
                scaleVector = Vector3((radiusFactor * (1.0 + .017 * amount * Score.pulse(t, i * .71))).toFloat())
            }
        }
        val bloom = Score.petal(t, 2)
        if (curtain.show(bloom > .002)) {
            curtain.pose.apply {
                scaleVector = Vector3((.47 + bloom * .55).toFloat())
                quaternion = Attitude.axisAngle(Vec.FORWARD, turn * .24).quat()
            }
        }
    }

    private fun drawCanopy(t: Double) {
        for (i in aurora.indices) {
            val age = t - i * .43
            val visibility = Score.ease(age, Score.LOTUS, 10.3) * (1.0 - Score.ease(age, 17.85, 20.1))
            val ribbon = aurora[i]
            if (!ribbon.show(visibility > .002)) continue
            ribbon.pose.apply {
                quaternion = Attitude.axisAngle(Vec.UP, .134 * t + i * .37).quat()
                scaleVector = Vector3(1f, visibility.toFloat(), 1f)
            }
        }
        for (i in memories.indices) {
            val memory = memories[i]
            val entry = Score.procession(t, i)
            if (!memory.show(entry > .002)) continue
            val a = Score.azimuth(t, i)
            val point = Score.memoryPosition(t, i, a)
            memory.pose.apply {
                position = point.vector()
                quaternion = (Attitude.axisAngle(Vec.UP, -a + .34 * sin(t + i)) *
                    Attitude.axisAngle(Vec.RIGHT, .15)).quat()
                val size = point.length * (.211 + .005 * Score.pulse(t, i * .64))
                scaleVector = Vector3((size * entry).toFloat())
            }
        }
    }
}
