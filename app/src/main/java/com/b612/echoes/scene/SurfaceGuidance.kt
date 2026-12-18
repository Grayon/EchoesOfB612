package com.b612.echoes.scene

import com.b612.echoes.input.FlightInputState
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.GameState
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.PlayerSurfaceLocomotion as Walk
import com.b612.echoes.physics.Vec
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin

/** Reuse all entities and materials across aim frames, including the comfort fade. */
internal class SurfaceGuidance(private val root: Entity) {
    private val arcRoot = root.node("SurfaceAim")
    private val ring = arcRoot.fxModel("TeleportReticle", Facets().apply {
        arc(Vec.ZERO, .38, .032, .006, segments = 40)
        arc(Vec.ZERO, .16, .012, .006, segments = 24)
    }.mesh("TeleportRing"), 0xffc85a)
    private var lastStart: Vec? = null
    private var lastEnd: Vec? = null
    private var lastUp: Vec? = null
    private val defaultOrigin = Vec(.18, -.26, -.33)
    private val dashes = Facets().apply {
        box(Vec.ZERO, Vec(.009, 1.0, .009))
    }.mesh("Tangent").use { mesh ->
        UnlitMaterial.create(BlendingMode.ADD).use { material ->
            material.setApplyToneMapping(false)
            material.setBaseColor(rgb(0xffcd72))
            material.setDepthWrite(false)
            material.setCullingMode(MaterialCullingMode.NONE)
            List(16) { i -> arcRoot.adopt(ModelEntity(mesh, material)).apply { setName("Arc$i") } }
        }
    }
    private val blink = glowTexture(128) { u, v ->
        val r = hypot(u - .5, v - .5)
        ((r - .04) / .29).coerceIn(0.0, 1.0).let { it * it }
    }.use { mask ->
        UnlitMaterial.create(BlendingMode.TRANSPARENT).use { material ->
            material.setApplyToneMapping(false)
            material.setBaseColor(rgb(0x02060b, alpha = .96f))
            material.setBaseColorTexture(mask)
            material.setDepthWrite(false)
            material.setCullingMode(MaterialCullingMode.NONE)
            MeshResource.createPlane(1.5f, 1.5f).use { mesh ->
                root.adopt(ModelEntity(mesh, material)).also {
                    it.setName("ComfortBlink")
                    it.enabled = false
                }
            }
        }
    }

    fun draw(state: GameState, input: FlightInputState, headPosition: Vec, headRotation: Attitude) {
        val age = (state.time - state.player.blinkStart) / Walk.BLINK_SECONDS
        val fading = age in 0.0..1.0
        if (blink.selfEnabled != fading) blink.enabled = fading
        if (fading) {
            val strength = sin(PI * age)
            blink.pose.scaleVector = Vector3((1.0 + 5.0 * (1.0 - strength)).toFloat())
            blink.pose.position = (headPosition + headRotation.rotate(Vec.FORWARD * .25)).vector()
            blink.pose.quaternion = headRotation.quat()
        }

        val aim = input.teleportAim
        val show = state.phase == GamePhase.ON_FOOT_SURFACE && aim != null && !fading
        if (arcRoot.selfEnabled != show) arcRoot.enabled = show
        if (!show) return
        val surface = Walk.aimPoint(state, aim)
        val inverse = state.player.localOrientation.inverse()
        val up = inverse.rotate(surface.up)
        val end = inverse.rotate(surface.feet - state.player.localPosition) + up * .035
        val start = input.teleportOrigin ?: defaultOrigin
        if (start == lastStart && end == lastEnd && up == lastUp) return
        lastStart = start
        lastEnd = end
        lastUp = up
        val ringPose = ring.pose
        ringPose.position = end.vector()
        ringPose.quaternion = (Attitude.between(Vec.UP, up) * Attitude.axisAngle(Vec.RIGHT, -PI / 2)).quat()
        val delta = end - start
        fun point(t: Double) = start + delta * t + Vec.UP * (3.2 * t * (1.0 - t))
        var a = start
        dashes.forEachIndexed { i, dash ->
            val b = point((i + 1.0) / dashes.size)
            val axis = b - a
            val pose = dash.pose
            pose.position = ((a + b) * .5).vector()
            pose.quaternion = Attitude.between(Vec.UP, axis.unit()).quat()
            pose.scaleVector = Vector3(1f, maxOf(.001, axis.length * .69).toFloat(), 1f)
            a = b
        }
    }
}
