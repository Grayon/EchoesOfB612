package com.b612.echoes.scene

import com.b612.echoes.model.GameState
import com.b612.echoes.model.OrbitState
import com.b612.echoes.model.Signals
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.SurfaceGeometry
import com.b612.echoes.physics.Vec
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import java.io.Closeable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

/** Pure-Kotlin sample along the geodesic firefly trail guiding an on-foot explorer to a landmark. */
internal data class GuideMoteSample(
    val worldPosition: Vec,
    val surfaceNormal: Vec,
    val arcDistance: Double,
    val fraction: Double,
)

/**
 * Pure-Kotlin spherical great-circle (slerp) path solver and world-space card orientation helpers
 * for on-foot exploration guidance.
 */
internal object SurfaceGuidePath {
    const val SKY_BEAM_HEIGHT = 38.0f
    const val ON_FOOT_MARKER_LIFT = 1.25
    const val FLIGHT_MARKER_LIFT = 1.4
    const val MOTE_COUNT = 12
    const val TRAIL_START_METERS = 2.5
    const val TRAIL_MAX_METERS = 26.0
    const val LANDMARK_STOP_CLEARANCE = 1.4
    const val MOTE_HOVER_HEIGHT = 0.95
    const val CRYSTAL_VISIBLE_METERS = 9.5
    const val CRYSTAL_LIFT_METERS = 0.42
    const val CRYSTAL_MIN_EYE_METERS = 0.05
    const val CRYSTAL_MAX_EYE_METERS = 0.48
    const val CRYSTAL_TALL_FRONT_METERS = 1.08
    const val CRYSTAL_LOW_FRONT_METERS = 0.42
    const val STORY_CARD_VISIBLE_METERS = 8.8
    const val STORY_CARD_LIFT_METERS = 0.24
    const val STORY_CARD_MIN_EYE_METERS = -0.05
    const val STORY_CARD_MAX_EYE_METERS = 0.34
    const val STORY_CARD_SIDE_METERS = 1.32
    const val STORY_CARD_FRONT_METERS = 0.42
    private const val MOTE_MIN_SPACING = 2.10

    fun landmarkNormal(state: GameState, orbit: OrbitState, landmarkWorldPos: Vec): Vec {
        if (orbit.body.id == Signals.station.id) {
            return SurfaceGeometry.rotation(orbit.body, state.time).rotate(Vec.UP)
        }
        val outward = landmarkWorldPos - orbit.center
        return if (outward.length > 1e-6) outward.unit() else Vec.UP
    }

    /**
     * Orient a panel whose front face is `+Z` and top is `+Y` so its top aligns with [up]
     * and its front faces back toward the eye (along `-[toCard]` projected onto the tangent plane).
     */
    fun uprightPanelFacing(toCard: Vec, up: Vec): Attitude {
        val normal = up.unit().let { if (it == Vec.ZERO) Vec.UP else it }
        val alignUp = Attitude.between(Vec.UP, normal)
        val flat = toCard - normal * (toCard dot normal)
        if (flat.length < 1e-6) return alignUp
        val targetForward = flat.unit()
        val currentForward = alignUp.rotate(Vec.FORWARD)
        val sinA = (currentForward cross targetForward) dot normal
        val cosA = (currentForward dot targetForward).coerceIn(-1.0, 1.0)
        return Attitude.axisAngle(normal, atan2(sinA, cosA)) * alignUp
    }

    /** Place the interactive 3D crystal in front of the landmark at comfortable chest-to-eye reach. */
    fun crystalBaseOffset(toLandmark: Vec, landmarkUp: Vec): Vec {
        val up = landmarkUp.unit().let { if (it == Vec.ZERO) Vec.UP else it }
        val anchorEyeHeight = toLandmark dot up
        val flat = toLandmark - up * anchorEyeHeight
        val targetFront = if (anchorEyeHeight > 0.45) CRYSTAL_TALL_FRONT_METERS else CRYSTAL_LOW_FRONT_METERS
        val frontPull = if (flat.length > 1e-4) {
            (flat * -1.0).unit() * minOf(targetFront, flat.length * 0.38)
        } else {
            Vec.ZERO
        }
        val eyeHeight = (anchorEyeHeight + CRYSTAL_LIFT_METERS)
            .coerceIn(CRYSTAL_MIN_EYE_METERS, CRYSTAL_MAX_EYE_METERS)
        return flat + frontPull + up * eyeHeight
    }

    /** Place the world-space story card beside the landmark at comfortable eye height so it never clips or obscures the prop. */
    fun storyCardPose(toLandmark: Vec, landmarkUp: Vec, fallbackRight: Vec): Pair<Vec, Attitude> {
        val up = landmarkUp.unit().let { if (it == Vec.ZERO) Vec.UP else it }
        val anchorEyeHeight = toLandmark dot up
        val flat = toLandmark - up * anchorEyeHeight
        val toEyeFlat = flat * -1.0
        val sideOffset = if (toEyeFlat.length > 1e-4) {
            (up cross toEyeFlat.unit()).unit()
        } else {
            val projected = fallbackRight - up * (fallbackRight dot up)
            if (projected.length > 1e-4) projected.unit() else Attitude.between(Vec.UP, up).rotate(Vec.RIGHT)
        }
        val frontPull = if (toEyeFlat.length > 1e-4) {
            toEyeFlat.unit() * minOf(STORY_CARD_FRONT_METERS, toEyeFlat.length * 0.32)
        } else {
            Vec.ZERO
        }
        val eyeHeight = (anchorEyeHeight + STORY_CARD_LIFT_METERS)
            .coerceIn(STORY_CARD_MIN_EYE_METERS, STORY_CARD_MAX_EYE_METERS)
        val position = flat + frontPull + up * eyeHeight + sideOffset * STORY_CARD_SIDE_METERS
        return position to uprightPanelFacing(position, up)
    }

    fun sampleTrail(
        state: GameState,
        orbit: OrbitState,
        eyePosition: Vec,
        landmarkWorldPos: Vec,
        count: Int = MOTE_COUNT,
    ): List<GuideMoteSample> {
        if (count <= 0) return emptyList()
        val body = orbit.body
        val bodyRot = SurfaceGeometry.rotation(body, state.time)

        if (body == Solar.station) {
            val up = bodyRot.rotate(Vec.UP)
            val playerFeet = eyePosition - up * 1.43
            val delta = landmarkWorldPos - playerFeet
            val flat = delta - up * (delta dot up)
            val totalDist = flat.length
            val endDist = minOf(TRAIL_MAX_METERS, totalDist - LANDMARK_STOP_CLEARANCE)
            if (endDist < TRAIL_START_METERS || totalDist < 1e-4) return emptyList()
            val dir = flat.unit()
            val span = endDist - TRAIL_START_METERS
            val activeCount = ((span / MOTE_MIN_SPACING).toInt() + 1).coerceIn(1, count)
            return List(activeCount) { i ->
                val t = if (activeCount == 1) 0.5 else i.toDouble() / (activeCount - 1)
                val dist = TRAIL_START_METERS + span * t
                val pos = playerFeet + dir * dist + up * MOTE_HOVER_HEIGHT
                GuideMoteSample(pos, up, dist, (dist / totalDist).coerceIn(0.0, 1.0))
            }
        }

        val playerNormal = (eyePosition - orbit.center).unit()
        val landmarkNormal = (landmarkWorldPos - orbit.center).unit()
        if (playerNormal == Vec.ZERO || landmarkNormal == Vec.ZERO) return emptyList()

        val cosTheta = (playerNormal dot landmarkNormal).coerceIn(-1.0, 1.0)
        val theta = acos(cosTheta)
        val arcMeters = theta * body.radius
        val endDist = minOf(TRAIL_MAX_METERS, arcMeters - LANDMARK_STOP_CLEARANCE)
        if (endDist < TRAIL_START_METERS || theta < 1e-5) return emptyList()

        // Tangent along the great circle from playerNormal toward landmarkNormal (antipode-safe).
        val rawTangent = landmarkNormal - playerNormal * cosTheta
        val tangent = if (rawTangent.length > 1e-5) {
            rawTangent.unit()
        } else {
            val ref = if (abs(playerNormal.y) < 0.9) Vec.UP else Vec.RIGHT
            (playerNormal cross ref).unit()
        }

        val invBodyRot = bodyRot.inverse()
        val span = endDist - TRAIL_START_METERS
        val activeCount = ((span / MOTE_MIN_SPACING).toInt() + 1).coerceIn(1, count)
        return List(activeCount) { i ->
            val t = if (activeCount == 1) 0.5 else i.toDouble() / (activeCount - 1)
            val dist = TRAIL_START_METERS + span * t
            val frac = (dist / arcMeters).coerceIn(0.0, 1.0)
            val angle = theta * frac
            val normal = (playerNormal * cos(angle) + tangent * sin(angle)).unit()
            val localNormal = invBodyRot.rotate(normal)
            val surfaceRadius = state.terrain.radius(body, localNormal)
            val worldPos = orbit.center + normal * (surfaceRadius + MOTE_HOVER_HEIGHT)
            GuideMoteSample(worldPos, normal, dist, frac)
        }
    }
}

/** Landmark interaction and stage-owned scores share an observer-centred inertial sky. */
internal class ResonanceScene(
    private val seat: Entity,
    private val sky: Entity,
    private val closingLine: Entity?,
    private var landmarkStoryPanel: Entity? = null,
) : Closeable {
    private val beacon = sky.fxModel("SignalMarker", Facets().apply {
        for (i in 0..3) {
            val a = i * PI / 2
            arc(Vec.ZERO, .147, .011, .004, a + .13, a + 1.30, 9)
            val d = Vec(cos(a), sin(a), 0.0)
            val e = d cross Vec.FORWARD
            triangle(d * .11, d * .035 + e * .025, d * .035 - e * .025)
        }
    }.mesh("SignalStar"), 0xffda85, intensity = .88f)
    private val library = LightLibrary()
    private val celebrations = CelebrationScene(sky, library)
    private val finale = FinaleScene(sky, seat, closingLine, library)

    // Interactive 3D faceted golden resonance crystal hovering above the active on-foot landmark.
    val landmarkTrigger: Entity = sky.node("LandmarkResonanceCrystal").apply { enabled = false }
    // On-foot guidance: 38m Sky Beacon Pillar + 12 geodesic surface firefly motes sharing ONE material.
    private val skyBeamRoot = sky.node("SignalSkyBeam").apply { enabled = false }
    private var skyBeamCoreMaterial: UnlitMaterial? = null
    private var skyBeamHaloMaterial: UnlitMaterial? = null
    private var guideMoteMaterial: UnlitMaterial? = null
    private var lastGuideSignalId: String? = null
    private val motesRoot = sky.node("SurfaceGuideMotes").apply { enabled = false }
    private val guideMotes = mutableListOf<Entity>()
    private var storyPanelAttached = false

    private val cleanup = SceneCleanup()

    /** Attach a world-space story panel before [build] when constructed via [SolarSystemScene]. */
    fun setLandmarkStoryPanel(panel: Entity?) {
        if (storyPanelAttached) return
        landmarkStoryPanel = panel
    }

    suspend fun build() {
        closingLine?.let {
            seat.attachPanel(it, cleanup)
            it.enabled = false
        }
        landmarkStoryPanel?.let {
            sky.attachPanel(it, cleanup)
            it.enabled = false
            storyPanelAttached = true
        }
        buildLandmarkCrystal()
        buildOnFootGuidance()
        // Release every creator handle, including on cancellation between batched uploads.
        library.use {
            cleanup.onClose(celebrations::close)
            cleanup.onClose(finale::close)
            celebrations.build()
            finale.build()
        }
    }

    private fun buildLandmarkCrystal() {
        // Faceted golden resonance bipyramid + inner luminous star core + tilted equatorial tuning ring.
        val crystalMesh = Facets().apply {
            val top = Vec(0.0, 0.24, 0.0)
            val bottom = Vec(0.0, -0.24, 0.0)
            val facets = 6
            val radius = 0.125
            for (i in 0 until facets) {
                val a0 = i * (2.0 * PI / facets)
                val a1 = (i + 1) * (2.0 * PI / facets)
                val p0 = Vec(cos(a0) * radius, 0.0, sin(a0) * radius)
                val p1 = Vec(cos(a1) * radius, 0.0, sin(a1) * radius)
                triangle(top, p1, p0)
                triangle(bottom, p0, p1)
            }
        }.mesh("ResonanceCrystalBody")
        landmarkTrigger.fxModel(
            name = "ResonanceCrystalBody",
            mesh = crystalMesh,
            color = 0xffd978,
            intensity = 0.92f,
        )
        val coreMesh = Facets().apply {
            val top = Vec(0.0, 0.14, 0.0)
            val bottom = Vec(0.0, -0.14, 0.0)
            val r = 0.068
            val ring = arrayOf(Vec(r, 0.0, 0.0), Vec(0.0, 0.0, r), Vec(-r, 0.0, 0.0), Vec(0.0, 0.0, -r))
            for (i in 0 until 4) {
                val a = ring[i]
                val b = ring[(i + 1) % 4]
                triangle(top, b, a)
                triangle(bottom, a, b)
            }
        }.mesh("ResonanceCrystalCore")
        landmarkTrigger.fxModel(
            name = "ResonanceCrystalCore",
            mesh = coreMesh,
            color = 0xfff5d1,
            intensity = 1.15f,
        )
        val tuningRing = landmarkTrigger.fxModel(
            name = "ResonanceTuningRing",
            mesh = Facets().apply {
                arc(Vec.ZERO, 0.27, 0.015, 0.008, segments = 40)
            }.mesh("ResonanceTuningRing"),
            color = 0xffe49c,
            intensity = 0.72f,
        )
        tuningRing.pose.quaternion = (Attitude.axisAngle(Vec.RIGHT, PI / 2 + 0.42)).quat()

        ShapeResource.createSphere(0.45f).use { shape ->
            PhysicsMaterialResource().use { material ->
                landmarkTrigger.components.set(
                    CollisionComponent(collisionShape = listOf(shape), physicsMaterial = material)
                )
                landmarkTrigger.components.set(InteractableComponent())
                landmarkTrigger.components.set(HoverEffectComponent())
            }
        }
    }

    /** Three crossed planes, rooted at y = 0 and stretched along +Y by the parent. */
    private fun pillarMesh(name: String, baseRadius: Float, topRadius: Float): MeshResource {
        val positions = ArrayList<Vector3>(12)
        val uv = ArrayList<Vector2>(12)
        val indices = ArrayList<Int>(18)
        for (p in 0 until 3) {
            val a = p * PI / 3.0
            val cx = cos(a).toFloat()
            val cz = sin(a).toFloat()
            val base = p * 4
            positions.add(Vector3(-cx * baseRadius, 0f, -cz * baseRadius))
            positions.add(Vector3(cx * baseRadius, 0f, cz * baseRadius))
            positions.add(Vector3(cx * topRadius, 1f, cz * topRadius))
            positions.add(Vector3(-cx * topRadius, 1f, -cz * topRadius))
            uv.add(Vector2(0f, 0f))
            uv.add(Vector2(1f, 0f))
            uv.add(Vector2(1f, 1f))
            uv.add(Vector2(0f, 1f))
            indices.addAll(listOf(base, base + 1, base + 2, base, base + 2, base + 3))
        }
        return MeshResource.createWithMeshModel(
            model = MeshModel(positions = positions, triangleIndices = indices, uv0 = uv),
            name = name,
        )
    }

    private fun buildOnFootGuidance() {
        // 1. Tall tapering volumetric Sky Beacon Pillar (3 crossed planes x 2 layers: inner core + outer halo).
        glowTexture(128) { u, v ->
            val x = 2.0 * u - 1.0
            val radial = exp(-5.2 * x * x) * (1.0 - x * x)
            val baseIn = (v / 0.03).coerceIn(0.0, 1.0).let { t -> t * t * (3.0 - 2.0 * t) }
            val skyFade = (1.0 - v).coerceIn(0.0, 1.0).pow(1.45)
            radial * baseIn * skyFade
        }.use { beamTex ->
            val coreMat = glowMaterial(beamTex, rgb(0xffda85, 0f))
            cleanup.onClose(coreMat::close)
            skyBeamCoreMaterial = coreMat
            val haloMat = glowMaterial(beamTex, rgb(0xffda85, 0f))
            cleanup.onClose(haloMat::close)
            skyBeamHaloMaterial = haloMat

            pillarMesh("SkyBeamCore", baseRadius = 0.22f, topRadius = 0.08f).use { mesh ->
                skyBeamRoot.adopt(ModelEntity(mesh, coreMat)).apply {
                    setName("SkyBeamCore")
                    disableShadows()
                }
            }
            pillarMesh("SkyBeamHalo", baseRadius = 0.92f, topRadius = 0.56f).use { mesh ->
                skyBeamRoot.adopt(ModelEntity(mesh, haloMat)).apply {
                    setName("SkyBeamHalo")
                    disableShadows()
                }
            }
        }

        // 2. Reusable 4-point star/diamond firefly mesh + ONE shared material across all 12 motes.
        val moteMesh = Facets().apply {
            val arm = 0.165
            val waist = 0.044
            for (side in listOf(-1.0, 1.0)) {
                triangle(Vec(arm * side, 0.0, 0.0), Vec(0.0, waist, 0.0), Vec(0.0, -waist, 0.0))
                triangle(Vec(0.0, arm * 1.22 * side, 0.0), Vec(waist, 0.0, 0.0), Vec(-waist, 0.0, 0.0))
                triangle(Vec(0.0, 0.0, arm * side), Vec(0.0, waist, 0.0), Vec(0.0, -waist, 0.0))
                triangle(Vec(0.0, arm * 1.22 * side, 0.0), Vec(0.0, 0.0, waist), Vec(0.0, 0.0, -waist))
            }
        }.mesh("SurfaceGuideMote")

        val sharedMoteMat = UnlitMaterial.create(BlendingMode.ADD)
        cleanup.onClose(sharedMoteMat::close)
        sharedMoteMat.apply {
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setBaseColor(rgb(0xffe59e, 0.85f))
        }
        guideMoteMaterial = sharedMoteMat

        moteMesh.use { mesh ->
            repeat(SurfaceGuidePath.MOTE_COUNT) { i ->
                val entity = motesRoot.adopt(ModelEntity(mesh, sharedMoteMat)).apply {
                    setName("GuideMote$i")
                    disableShadows()
                    enabled = false
                }
                guideMotes += entity
            }
        }
    }

    // Only the discrete transition between landmarks may change these three tints.
    private fun changeGuidePalette(id: String, color: Int) {
        if (id == lastGuideSignalId) return
        val signal = RgbColor.fromHex(color)
        val beacon = signal.lerp(RgbColor.fromHex(0xffda85), 0.28f)
        val mote = signal.lerp(RgbColor.fromHex(0xffe59e), 0.42f)
        skyBeamCoreMaterial?.setBaseColor(beacon.toLinearColor4(intensity = 1.08f))
        skyBeamHaloMaterial?.setBaseColor(signal.toLinearColor4(intensity = 0.44f))
        guideMoteMaterial?.setBaseColor(mote.toLinearColor4(intensity = 0.90f))
        lastGuideSignalId = id
    }

    fun draw(
        state: GameState,
        reading: Signals.Reading?,
        eyePosition: Vec,
        finaleElapsed: Double? = null,
        showFinaleCard: Boolean = false,
    ) {
        val time = state.time
        val journal = state.journal
        val celebrate = CelebrationTimeline.active(journal, time)
        val landmarksVisible = !showFinaleCard && finaleElapsed == null && !celebrate
        val orbit = reading?.let { r -> state.bodies.firstOrNull { it.body.id == r.signal.id } }
        val landmarkWorld = if (reading != null) eyePosition + reading.toLandmark else null
        val landmarkUp = if (orbit != null && landmarkWorld != null) {
            SurfaceGuidePath.landmarkNormal(state, orbit, landmarkWorld)
        } else Vec.UP

        val marker = landmarksVisible && reading != null && reading.signal.id !in journal.discovered &&
            (reading.onFoot || reading.distance < 32) && reading.distance > .55
        if (beacon.selfEnabled != marker) beacon.enabled = marker
        if (marker) {
            val activeReading = reading!!
            val delta = activeReading.toLandmark
            val lift = if (activeReading.onFoot) SurfaceGuidePath.ON_FOOT_MARKER_LIFT else SurfaceGuidePath.FLIGHT_MARKER_LIFT
            val origin = delta + landmarkUp * lift
            val size = (.88 + .12 * sin(time * 3)) * (activeReading.distance * .076).coerceIn(.7, 3.5)
            beacon.pose.position = origin.vector()
            beacon.pose.quaternion = Attitude.between(Vec.FORWARD, origin.unit()).quat()
            beacon.pose.scaleVector = Vector3(size.toFloat())
        }

        // Interactive 3D Resonance Crystal floating above the landmark when exploring on foot.
        val showCrystal = landmarksVisible && reading != null && reading.onFoot &&
            reading.signal.id !in journal.discovered && reading.distance <= SurfaceGuidePath.CRYSTAL_VISIBLE_METERS
        if (landmarkTrigger.selfEnabled != showCrystal) landmarkTrigger.enabled = showCrystal
        if (showCrystal) {
            val activeReading = reading!!
            val bob = 0.075 * sin(time * 2.4)
            val scale = (0.94 + 0.12 * sin(time * 3.4)).toFloat()
            val crystalBase = SurfaceGuidePath.crystalBaseOffset(activeReading.toLandmark, landmarkUp)
            landmarkTrigger.pose.apply {
                position = (crystalBase + landmarkUp * bob).vector()
                quaternion = (Attitude.between(Vec.UP, landmarkUp) * Attitude.axisAngle(Vec.UP, time * 1.15)).quat()
                scaleVector = Vector3(scale)
            }
        }

        // World-space Landmark Story Card anchored upright beside the landmark, facing eyePosition.
        landmarkStoryPanel?.let { panel ->
            val showCard = landmarksVisible && reading != null && reading.onFoot &&
                reading.distance <= SurfaceGuidePath.STORY_CARD_VISIBLE_METERS
            if (panel.selfEnabled != showCard) panel.enabled = showCard
            if (showCard) {
                val activeReading = reading!!
                val fallbackRight = state.eyeWorldOrientation.rotate(Vec.RIGHT)
                val (cardPos, cardRot) = SurfaceGuidePath.storyCardPose(
                    activeReading.toLandmark,
                    landmarkUp,
                    fallbackRight,
                )
                panel.pose.position = cardPos.vector()
                panel.pose.quaternion = cardRot.quat()
            }
        }

        // On-foot exploration guidance: 38m Sky Beacon Pillar + 12 geodesic firefly motes.
        // Material colors update at most ONCE per planet; animation uses purely pose.scaleVector.
        val guideActive = landmarksVisible && reading != null && orbit != null && landmarkWorld != null &&
            reading.onFoot && reading.signal.id !in journal.discovered
        if (skyBeamRoot.selfEnabled != guideActive) skyBeamRoot.enabled = guideActive
        if (guideActive) {
            val activeReading = reading!!
            val activeOrbit = orbit!!
            val activeLandmark = landmarkWorld!!
            changeGuidePalette(activeReading.signal.id, activeReading.signal.color)
            val widthPulse = (0.88 + 0.12 * sin(time * 1.95)).toFloat()
            skyBeamRoot.pose.apply {
                position = activeReading.toLandmark.vector()
                quaternion = Attitude.between(Vec.UP, landmarkUp).quat()
                scaleVector = Vector3(widthPulse, SurfaceGuidePath.SKY_BEAM_HEIGHT, widthPulse)
            }

            val samples = SurfaceGuidePath.sampleTrail(state, activeOrbit, eyePosition, activeLandmark, guideMotes.size)
            val showMotes = samples.isNotEmpty()
            if (motesRoot.selfEnabled != showMotes) motesRoot.enabled = showMotes
            if (showMotes) {
                val countF = SurfaceGuidePath.MOTE_COUNT.toDouble()
                for (i in guideMotes.indices) {
                    val mote = guideMotes[i]
                    if (i < samples.size) {
                        val s = samples[i]
                        val bob = 0.09 * sin(time * 2.7 - i * 0.62)
                        val relPos = (s.worldPosition + s.surfaceNormal * bob) - eyePosition
                        val wavePhase = (i / countF - time * 0.58).let { it - floor(it) }
                        val waveDist = minOf(wavePhase, 1.0 - wavePhase)
                        val wave = exp(-waveDist * waveDist * 26.0)
                        val edgeFade = sin(PI * ((i + 0.5) / samples.size)).coerceIn(0.35, 1.0)
                        val scale = ((0.70 + 0.62 * wave) * edgeFade *
                            (1.0 + 0.020 * s.arcDistance).coerceAtMost(1.70)).toFloat().coerceAtLeast(0.01f)
                        val pose = mote.pose
                        pose.position = relPos.vector()
                        pose.quaternion = (Attitude.between(Vec.FORWARD, relPos.unit()) *
                            Attitude.axisAngle(Vec.FORWARD, time * 0.85 + i * 0.52)).quat()
                        pose.scaleVector = Vector3(scale)
                        if (!mote.selfEnabled) mote.enabled = true
                    } else if (mote.selfEnabled) {
                        mote.enabled = false
                    }
                }
            }
        } else {
            if (motesRoot.selfEnabled) motesRoot.enabled = false
        }

        celebrations.draw(state, eyePosition, finaleElapsed)
        finale.draw(state, eyePosition, finaleElapsed, showFinaleCard)
    }

    override fun close() {
        library.close()
        cleanup.close()
        guideMotes.clear()
        skyBeamCoreMaterial = null
        skyBeamHaloMaterial = null
        guideMoteMaterial = null
        lastGuideSignalId = null
        storyPanelAttached = false
    }
}
