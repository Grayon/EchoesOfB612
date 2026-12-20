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

/** Pure-Kotlin geometry helper for the low-profile, distance-adaptive VR teleport parabola. */
internal object TeleportArc {
    const val DASH_COUNT = 18
    const val DASH_THICKNESS = 0.0065
    const val MIN_APEX = 0.08
    const val MAX_FLAT_APEX = 0.30
    const val MAX_APEX = 0.34
    const val DISTANCE_LIFT_RATIO = 0.065
    const val UPHILL_LIFT_RATIO = 0.08
    const val MAX_UPHILL_BONUS = 0.04

    fun horizontalDistance(start: Vec, end: Vec): Double =
        hypot(end.x - start.x, end.z - start.z)

    /**
     * Vertical midpoint lift above the straight chord from [start] to [end].
     * Scales gently with horizontal aim distance and stays tightly capped so the arc never
     * intrudes into upper VR sightlines, adding only slight clearance when aiming uphill.
     */
    fun apexLift(start: Vec, end: Vec): Double {
        val horizDist = horizontalDistance(start, end)
        val base = (horizDist * DISTANCE_LIFT_RATIO).coerceIn(MIN_APEX, MAX_FLAT_APEX)
        val climb = (end.y - start.y).coerceAtLeast(0.0)
        val uphillBonus = (climb * UPHILL_LIFT_RATIO).coerceAtMost(MAX_UPHILL_BONUS)
        return (base + uphillBonus).coerceAtMost(MAX_APEX)
    }

    fun point(start: Vec, end: Vec, t: Double, apex: Double = apexLift(start, end)): Vec {
        val u = t.coerceIn(0.0, 1.0)
        if (u == 0.0) return start
        if (u == 1.0) return end
        val lift = 4.0 * apex * u * (1.0 - u)
        return Vec(
            start.x + (end.x - start.x) * u,
            start.y + (end.y - start.y) * u + lift,
            start.z + (end.z - start.z) * u,
        )
    }

    /** Symmetric cross-section taper: slim at hand/reticle ends, full thickness at mid-arc. */
    fun dashThicknessScale(t: Double): Double =
        0.55 + 0.45 * sin(PI * t.coerceIn(0.0, 1.0))

    /** Segment fill ratio along each dash step, slightly lighter near the endpoints. */
    fun dashFillRatio(t: Double): Double =
        0.56 + 0.12 * sin(PI * t.coerceIn(0.0, 1.0))
}

/** Reuse all entities and materials across aim frames, including the comfort fade. */
internal class SurfaceGuidance(private val root: Entity) {
    private val arcRoot = root.node("SurfaceAim")
    private val ring = arcRoot.fxModel("TeleportReticle", Facets().apply {
        arc(Vec.ZERO, .30, .022, .004, segments = 48)
        arc(Vec.ZERO, .13, .010, .004, segments = 32)
    }.mesh("TeleportRing"), 0xffc85a)
    private var lastStart: Vec? = null
    private var lastEnd: Vec? = null
    private var lastUp: Vec? = null
    private val defaultOrigin = Vec(.18, -.26, -.33)
    private val dashWidthScales = FloatArray(TeleportArc.DASH_COUNT) { i ->
        TeleportArc.dashThicknessScale((i + 0.5) / TeleportArc.DASH_COUNT).toFloat()
    }
    private val dashFillRatios = DoubleArray(TeleportArc.DASH_COUNT) { i ->
        TeleportArc.dashFillRatio((i + 0.5) / TeleportArc.DASH_COUNT)
    }
    private val dashes = Facets().apply {
        box(Vec.ZERO, Vec(TeleportArc.DASH_THICKNESS, 1.0, TeleportArc.DASH_THICKNESS))
    }.mesh("Tangent").use { mesh ->
        UnlitMaterial.create(BlendingMode.ADD).use { material ->
            material.setApplyToneMapping(false)
            material.setBaseColor(rgb(0xffcd72))
            material.setDepthWrite(false)
            material.setCullingMode(MaterialCullingMode.NONE)
            List(TeleportArc.DASH_COUNT) { i ->
                arcRoot.adopt(ModelEntity(mesh, material)).apply { setName("Arc$i") }
            }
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
        val apex = TeleportArc.apexLift(start, end)
        val count = dashes.size.toDouble()
        var a = start
        for (i in dashes.indices) {
            val b = TeleportArc.point(start, end, (i + 1) / count, apex)
            val axis = b - a
            val pose = dashes[i].pose
            pose.position = ((a + b) * .5).vector()
            pose.quaternion = Attitude.between(Vec.UP, axis.unit()).quat()
            val width = dashWidthScales[i]
            val length = maxOf(.001, axis.length * dashFillRatios[i]).toFloat()
            pose.scaleVector = Vector3(width, length, width)
            a = b
        }
    }
}
