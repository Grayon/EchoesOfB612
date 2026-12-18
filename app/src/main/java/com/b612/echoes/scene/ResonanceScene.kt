package com.b612.echoes.scene

import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.GameState
import com.b612.echoes.model.Signals
import com.b612.echoes.model.StoryPhase
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.Vec
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Vector3
import java.io.Closeable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Effects live in the observer-centred inertial frame. The solar rings share
 * the photosphere's perspective correction, even on an extremely close pass. */
internal class ResonanceScene(
    private val seat: Entity, sky: Entity, sun: Entity, private val closingLine: Entity?,
) : Closeable {
    private val beam = sky.fxModel("ResonanceBeam", Facets().apply {
        box(Vec.ZERO, Vec(.027, 1.0, .027))
        box(Vec.ZERO, Vec(.009, 1.0, .009))
    }.mesh("ResonanceBeam"), 0xffcf75, intensity = .55f)
    private val beacon = sky.fxModel("SignalMarker", Facets().apply {
        for (i in 0..3) {
            val a = i * PI / 2
            arc(Vec.ZERO, .147, .011, .004, a + .13, a + 1.30, 9)
            val d = Vec(cos(a), sin(a), 0.0)
            val e = d cross Vec.FORWARD
            triangle(d * .11, d * .035 + e * .025, d * .035 - e * .025)
        }
    }.mesh("SignalStar"), 0xffda85, intensity = .88f)
    private val corona = sun.node("SolarResonance")
    private val rings = List(3) { i ->
        corona.fxModel("Corona$i", Facets().apply {
            val radius = 1.09 + .089 * i
            arc(Vec.ZERO, radius, .0029, .0007, segments = 144)
            for (k in 0..11) {
                val a = k * PI / 6 + .17 * i
                arc(Vec.ZERO, radius + .009, .0054, .001, a, a + .075, 4)
            }
        }.mesh("Corona$i"), 0xffc367, intensity = .72f)
    }
    private val dust = sky.node("Stardust")
    private class Layer(val stars: Entity, val material: UnlitMaterial, i: Int) {
        val color = rgb(if (i % 2 == 0) 0xffc064 else 0xffebbf)
        val axis = Vec(cos(i.toDouble()), 1.0, sin(i.toDouble()))
        var visible = false
    }
    private val layers = mutableListOf<Layer>()
    private val cleanup = SceneCleanup()

    fun build() {
        closingLine?.let {
            seat.attachPanel(it, cleanup)
            it.enabled = false
        }
        val random = Random(4412)
        // Six draw calls, 1,080 four-point motes at distinct depths.
        repeat(6) { layer ->
            val points = Facets()
            repeat(180) {
                val angle = random.nextDouble(0.0, 2 * PI)
                val h = random.nextDouble(-1.0, 1.0)
                val r = sqrt(1.0 - h * h)
                val dir = Vec(cos(angle) * r, h, sin(angle) * r)
                val center = dir * random.nextDouble(7.0, 85.0)
                val x = (dir cross Vec.UP).unit() * (center.length * random.nextDouble(.0012, .005))
                val y = (x cross dir) * 1.32
                for (side in listOf(-1.0, 1.0)) {
                    points.triangle(center + x * side, center + y * .28, center - y * .28)
                    points.triangle(center + y * side, center + x * .27, center - x * .27)
                }
            }
            val material = UnlitMaterial.create(BlendingMode.ADD)
            cleanup.onClose(material::close)
            material.apply {
                setApplyToneMapping(false)
                setCullingMode(MaterialCullingMode.NONE)
                setDepthWrite(false)
                setBaseColor(rgb(0xffce78, 0f))
            }
            points.mesh("Motes$layer").use { mesh ->
                val stars = dust.adopt(ModelEntity(mesh, material))
                stars.setName("Motes$layer")
                stars.enabled = false
                layers += Layer(stars, material, layer)
            }
        }
        corona.enabled = false
        dust.enabled = false
    }

    fun draw(state: GameState, reading: Signals.Reading?, eyePosition: Vec) {
        val time = state.time
        val journal = state.journal
        val elapsed = time - journal.concertStart
        val age = time - journal.acquiredAt
        val burst = reading != null && journal.latest == reading.signal.id && age in 0.0..1.5
        val marker = reading != null && (reading.signal.id !in journal.discovered || burst) &&
            (reading.onFoot || reading.distance < 32) && reading.distance > .55
        if (beacon.selfEnabled != marker) beacon.enabled = marker
        if (marker) {
            val delta = reading.toLandmark
            val up = SurfaceUpright.normal(state, reading.signal.id, eyePosition)
            val origin = delta + up * if (reading.onFoot) .42 else 1.4
            val size = (.88 + .12 * sin(time * 3)) * (reading.distance * .076).coerceIn(.7, 3.5)
            beacon.pose.position = origin.vector()
            beacon.pose.quaternion = Attitude.between(Vec.FORWARD, origin.unit()).quat()
            beacon.pose.scaleVector = Vector3((size * if (burst) 1 + age else 1.0).toFloat())
        }
        val pulse = burst && (state.phase == GamePhase.COCKPIT_FLIGHT || state.phase == GamePhase.LANDED_IDLE)
        if (beam.selfEnabled != pulse) beam.enabled = pulse
        if (pulse) {
            val from = state.ship.orientation.rotate(Vec(0.0, -1.22, -.44))
            val ray = reading.toLandmark - from
            val width = (.3 + 1.7 * sin(age * PI / 1.5)).toFloat()
            beam.pose.position = (from + ray * .5).vector()
            beam.pose.quaternion = Attitude.between(Vec.UP, ray.unit()).quat()
            beam.pose.scaleVector = Vector3(width, ray.length.toFloat(), width)
        }

        if (corona.selfEnabled != journal.complete) corona.enabled = journal.complete
        if (journal.complete) rings.forEachIndexed { i, ring ->
            ring.pose.scaleVector = Vector3((1 + .012 * sin(time * 1.4 - i)).toFloat())
        }
        val concert = journal.phase == StoryPhase.FINALE_SYMPHONY
        if (journal.playing) layers.forEachIndexed { i, layer ->
            val reveal = if (concert) ((elapsed - i * .82) / 3.5).coerceIn(0.0, 1.0) else 1.0
            if (reveal <= 0.0) {
                if (layer.visible) {
                    layer.stars.enabled = false
                    layer.visible = false
                }
                return@forEachIndexed
            }
            val intensity = .46 + .29 * sin(time * (1.1 + i * .12) + i) + .08 * sin(time * 3.3 + i)
            layer.material.setBaseColor(layer.color.scaled((intensity * reveal).toFloat()))
            layer.stars.pose.quaternion = Attitude.axisAngle(layer.axis, time * (.006 + i * .001)).quat()
            if (!layer.visible) {
                layer.stars.enabled = true
                layer.visible = true
            }
        }
        if (dust.selfEnabled != journal.playing) dust.enabled = journal.playing
        closingLine?.let { panel ->
            val visible = concert && elapsed in 6.0..24.8
            if (panel.selfEnabled != visible) panel.enabled = visible
            if (visible) panel.pose.position = Vec(0.0, -.10 + .06 * ((elapsed - 6) / 16), -1.52).vector()
        }
    }

    override fun close() {
        cleanup.close()
        layers.clear()
    }
}

private object SurfaceUpright {
    fun normal(state: GameState, id: String, eyePosition: Vec): Vec {
        val orbit = state.bodies.first { it.body.id == id }
        if (id == Signals.station.id) return com.b612.echoes.physics.SurfaceGeometry.rotation(orbit.body, state.time).rotate(Vec.UP)
        return (eyePosition - orbit.center).unit()
    }
}
