package com.b612.echoes.scene

import android.util.Log
import com.b612.echoes.input.FlightInputState
import com.b612.echoes.input.HandGestureFlight
import com.b612.echoes.input.HandGestureOutput
import com.b612.echoes.input.JoystickVisual
import com.b612.echoes.input.PinchTetherVisual
import com.b612.echoes.input.ThrustOrbVisual
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.GameState
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.SaharaRig
import com.b612.echoes.physics.ShipFlightPhysics
import com.b612.echoes.physics.Vec
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.SpotLightComponent
import com.pico.spatial.core.ecs.light.ShadowClippingPlaneType
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

private const val AMBER = 0xffc85a
private const val CORAL = 0xff5e2b
private const val ICE = 0x5ee7ee
private const val BEACON_HEIGHT = 2.91f
private const val BEACON_RADIUS = 0.62
private val DOCK_ROTATION = Attitude.axisAngle(Vec.RIGHT, 0.24) * Attitude.axisAngle(Vec.UP, -0.32)

/**
 * Loads the photorealistic PBR Sahara.glb craft, drives its bottom hatch, sprung skids,
 * low console instruments, nacelle plumes, and tactile hand feedback.
 */
internal class CockpitBuilder(private val seatRoot: Entity) {
    /** Moves opposite to the player's local walking/boarding rig so seated eye sits cleanly at (0,0,0). */
    val shipNode: Entity = seatRoot.node("SaharaShip")

    private var pilotSeat: Entity? = null
    private var canopyGlass: Entity? = null
    private var headlights: Entity? = null
    private var pierLight: Entity? = null
    private var pierSpot: SpotLightComponent? = null
    private var pierShadowEnabled = true
    private lateinit var cabinLampComp: PointLightComponent
    private lateinit var consoleFillComp: PointLightComponent
    private lateinit var headlightSpotComp: SpotLightComponent
    private var lastCabinColor = SpaceLighting.CABIN_BASE_COLOR
    private var lastCabinIntensity = SpaceLighting.CABIN_BASE_INTENSITY
    private var lastConsoleColor = SpaceLighting.CONSOLE_BASE_COLOR
    private var lastConsoleIntensity = SpaceLighting.CONSOLE_BASE_INTENSITY
    private var lastHeadlightIntensity = SpaceLighting.HEADLIGHT_BASE_INTENSITY
    private var tractorBeamRoot: Entity? = null
    private val beamRings = mutableListOf<Entity>()
    private val needles = mutableListOf<Entity>()
    private val thrustBars = mutableListOf<Entity>()
    private val aftJets = mutableListOf<Entity>()
    private val liftJets = mutableListOf<Entity>()
    private val retroJets = mutableListOf<Entity>()
    private val cleanup = SceneCleanup()
    private lateinit var aftPlumes: Entity
    private lateinit var liftPlumes: Entity
    private var aftActive = false
    private var liftActive = false
    private var retroActive = false
    private var lastPosition: Vec? = null
    private var lastOrientation: Attitude? = null
    private var lastStow = Double.NaN
    private val needleAngles = DoubleArray(2) { Double.NaN }
    private val barScales = FloatArray(6) { Float.NaN }

    // Direct spatial tap / accessibility trigger for boarding from the pier
    lateinit var beamTrigger: Entity
        private set

    lateinit var orbTrigger: Entity
        private set
    lateinit var orbKnobTrigger: Entity
        private set
    private lateinit var cross: Entity
    private lateinit var crossHub: Entity
    private lateinit var orbHoverRing: Entity
    private lateinit var orbCage: Entity
    private lateinit var orbBeam: Entity
    private var lastOrb: ThrustOrbVisual? = null

    // The two hand guides live directly in SeatedOrigin space.
    private lateinit var leftTether: TetherNodes
    private lateinit var rightJoystick: JoystickNodes
    private lateinit var landingGear: LandingGearAndHatch
    private lateinit var guidance: SurfaceGuidance

    private var promptPanel: Entity? = null
    private var palmPanel: Entity? = null
    private var guidePanel: Entity? = null
    private var showGestureDemo = false
    private val wireframeHandStage = seatRoot.node("WireframeHandDemo").apply { enabled = false }
    private val wireframeHandDemo by lazy(LazyThreadSafetyMode.NONE) {
        WireframeHandDemo(wireframeHandStage)
    }

    /** Transfer Harbor directly to the planet, without a suspend point while it is detached. */
    suspend fun build(
        oledPanel: Entity?, promptPanel: Entity?, palmPanel: Entity?, guidePanel: Entity?,
        homePadAnchor: Entity, verbose: Boolean,
        registerSpaceIblReceivers: (List<Entity>) -> Unit,
    ) {
        this.promptPanel = promptPanel
        this.palmPanel = palmPanel
        this.guidePanel = guidePanel

        val glb = shipNode.loadChild("asset://sahara/Sahara.glb")
        glb.setName("SaharaModel")
        landingGear = LandingGearAndHatch(glb, shipNode)
        val cabin = glb.findEntity("Cabin")
        val rail = glb.findEntity("Rail")
        val hull = glb.findEntity("Hull")
        pilotSeat = glb.findEntity("Pilot")
        canopyGlass = glb.findEntity("CanopyGlass")
        val harbor = glb.findEntity("Harbor")
        if (verbose) Log.i(
            "B612",
            "Sahara.glb loaded: cabin=${cabin != null} rail=${rail != null} hull=${hull != null} " +
                "pilot=${pilotSeat != null} glass=${canopyGlass != null} harbor=${harbor != null}"
        )
        check(cabin != null && rail != null && hull != null && pilotSeat != null && canopyGlass != null) {
            "Sahara.glb is missing a cockpit or hull component"
        }
        checkNotNull(harbor) { "Sahara.glb is missing Harbor" }
        check(harbor.removeFromParent()) { "Cannot detach Harbor from Sahara" }
        homePadAnchor.adopt(harbor)
        // Traverse each hierarchy once after the split, before adding unlit instruments and FX.
        registerSpaceIblReceivers(glb.tunePbrMaterials(isTerrain = false))
        registerSpaceIblReceivers(harbor.tunePbrMaterials(isTerrain = false))
        // Real shadows on solid ship structure & harbor planks; exclude transparent CanopyGlass.
        glb.configureDynamicShadows(casts = true, receives = true, excludeAllNames = setOf("CanopyGlass"))
        harbor.configureDynamicShadows(casts = true, receives = true)
        // The inner lamp on the first pair of pier posts grazes the brass and springs.
        // Offset 14 cm out of the frosted bollard housing so shadow casting never self-occludes.
        val lampCenter = Vec(1.585, -3.248, 4.81)
        val target = SaharaRig.outer(0.0, -.67, 2.12)
        val lampDir = (target - lampCenter).unit()
        pierLight = harbor.node("PierLamp", lampCenter + lampDir * 0.14).apply {
            pose.quaternion = Attitude.between(Vec.FORWARD, lampDir).quat()
            val spot = SpotLightComponent(
                color = SpaceLighting.PIER_LAMP_COLOR.toColor4(),
                intensity = SpaceLighting.PIER_LAMP_INTENSITY,
                attenuationRadius = SpaceLighting.PIER_LAMP_RADIUS,
                innerAngle = SpaceLighting.PIER_LAMP_INNER_ANGLE,
                outerAngle = SpaceLighting.PIER_LAMP_OUTER_ANGLE,
                castsShadowEnabled = true,
            ).apply {
                shadowClippingPlaneType = ShadowClippingPlaneType.Fixed(0.20f, SpaceLighting.PIER_LAMP_RADIUS)
            }
            pierSpot = spot
            components.set(spot)
        }

        setupLighting()
        setupBoardingBeacon()
        setupLowConsoleInstruments(oledPanel)
        setupExternalPlumes()
        setupHandFeedback()

        promptPanel?.let {
            seatRoot.attachPanel(it, cleanup)
            it.enabled = false
        }
        palmPanel?.let {
            seatRoot.attachPanel(it, cleanup)
            it.enabled = false
        }
        guidePanel?.let {
            seatRoot.attachPanel(it, cleanup)
            it.enabled = false
        }
        placeStageHints(showGuide = false)
    }

    // Both tutorials share the seat's forward axis. Only the action dock moves to clear the card.
    private fun placeStageHints(showGuide: Boolean) {
        guidePanel?.pose?.apply {
            position = Vec(0.0, -0.09, -1.18).vector()
            quaternion = Attitude.axisAngle(Vec.RIGHT, -0.10).quat()
        }
        wireframeHandStage.pose.apply {
            position = Vec(0.0, 0.22, -1.14).vector()
            quaternion = Quat.identity()
        }
        promptPanel?.pose?.apply {
            position = Vec(0.0, if (showGuide) -0.35 else -0.26, -1.08).vector()
            quaternion = Attitude.axisAngle(Vec.RIGHT, if (showGuide) -0.22 else -0.18).quat()
        }
    }

    fun setStageHints(showPrompt: Boolean, showGuide: Boolean) {
        if (showGestureDemo != showGuide) {
            placeStageHints(showGuide)
            showGestureDemo = showGuide
            wireframeHandDemo.setVisible(showGuide)
        }
        promptPanel?.let { if (it.selfEnabled != showPrompt) it.enabled = showPrompt }
        guidePanel?.let { if (it.selfEnabled != showGuide) it.enabled = showGuide }
    }

    fun drawGestureDemo(activeGestureDemo: GestureDemoMode, demoElapsedSeconds: Double) {
        if (showGestureDemo) wireframeHandDemo.draw(activeGestureDemo, demoElapsedSeconds)
    }

    // All owned meshes are descendants of SeatedOrigin. Only the borrowed panels need detaching.
    fun close() = cleanup.close()

    private fun setupLighting() {
        // Warm, short-range reflections on the brass and leather (dynamically modulated by thrust/sun/beam).
        cabinLampComp = PointLightComponent(
            SpaceLighting.CABIN_BASE_COLOR.toColor4(),
            SpaceLighting.CABIN_BASE_INTENSITY,
            4.5f,
        )
        shipNode.node("CabinLamp", Vec(0.0, 0.65, 0.58)).components.set(cabinLampComp)
        consoleFillComp = PointLightComponent(
            SpaceLighting.CONSOLE_BASE_COLOR.toColor4(),
            SpaceLighting.CONSOLE_BASE_INTENSITY,
            2.4f,
        )
        shipNode.node("ConsoleFill", Vec(0.0, -0.34, -0.58)).components.set(consoleFillComp)
        // Crisp warm-white searchlight headlights tuned to carve B-613 rock out of eclipse darkness at 36m+.
        headlightSpotComp = SpotLightComponent(
            color = SpaceLighting.HEADLIGHT_COLOR.toColor4(),
            intensity = SpaceLighting.HEADLIGHT_BASE_INTENSITY,
            attenuationRadius = 140f,
            innerAngle = 16f,
            outerAngle = 38f,
            castsShadowEnabled = false,
        )
        headlights = shipNode.node("Headlights", SaharaRig.outer(0.0, -.839, -.42)).apply {
            components.set(headlightSpotComp)
            volumetricLightShaft(
                length = 6.8f,
                width = 1.68f,
                rotation = Attitude.axisAngle(Vec.RIGHT, -PI / 2),
                color = rgb(0xfff4de, 0.092f),
                sourceOffsetsX = listOf(-1.15, 1.15).map { (it * SaharaRig.SKIN_SCALE).toFloat() },
            )
            enabled = false
        }
    }

    private fun setupBoardingBeacon() {
        val center = ShipFlightPhysics.BOARDING_RING
        val beam = shipNode.node("BoardingBeacon", center.copy(y = -ShipFlightPhysics.EYE_CLEARANCE + .008))
        tractorBeamRoot = beam
        buildLightCurtain(beam)
        val horizontal = Attitude.axisAngle(Vec.RIGHT, PI / 2).quat()
        beam.fxModel(
            name = "BeaconRim",
            mesh = Facets().apply { arc(Vec.ZERO, BEACON_RADIUS, 0.018, 0.008, segments = 64) }.mesh("BeaconRim"),
            color = AMBER,
            intensity = 0.72f,
            at = Vec.UP * 0.012,
        ).pose.quaternion = horizontal
        repeat(3) { i ->
            val ring = beam.fxModel(
                name = "BeamRing$i",
                mesh = Facets().apply { arc(Vec.ZERO, BEACON_RADIUS, 0.009, 0.004) }.mesh("beamRing$i"),
                color = if (i == 1) 0xffe1a1 else AMBER,
                intensity = 0.38f,
            )
            ring.pose.quaternion = horizontal
            beamRings += ring
        }
        beam.node("BeamLight", Vec.UP * 0.62).components.set(
            PointLightComponent(
                color = SpaceLighting.BEAM_LIGHT_COLOR.toColor4(),
                intensity = SpaceLighting.BEAM_LIGHT_INTENSITY,
                attenuationRadius = SpaceLighting.BEAM_LIGHT_RADIUS,
            )
        )
        beamTrigger = shipNode.node("BeamTrigger", center)
        attachInteractable(beamTrigger, ShipFlightPhysics.BEAM_TRIGGER_RADIUS.toFloat())
    }

    // Open cylinder with a feathered top so there is no glowing lid at eye height.
    private fun buildLightCurtain(beam: Entity) {
        val segments = 64
        val positions = ArrayList<Vector3>()
        val uv = ArrayList<Vector2>()
        val indices = ArrayList<Int>()
        for (i in 0..segments) {
            val u = i.toDouble() / segments
            val x = (BEACON_RADIUS * cos(2 * PI * u)).toFloat()
            val z = (BEACON_RADIUS * sin(2 * PI * u)).toFloat()
            positions.add(Vector3(x, 0f, z))
            positions.add(Vector3(x, BEACON_HEIGHT, z))
            uv.add(Vector2(u.toFloat(), 0f))
            uv.add(Vector2(u.toFloat(), 1f))
            if (i < segments) {
                val j = 2 * i
                indices.addAll(listOf(j, j + 1, j + 2, j + 2, j + 1, j + 3))
            }
        }
        val curtain = MeshModel(positions = positions, triangleIndices = indices, uv0 = uv)
        glowTexture(128) { u, v ->
            val strand = 0.5 + 0.5 * cos(2 * PI * 24 * u)
            (1.0 - v) * (1.0 - v) * (0.22 + 0.78 * strand * strand)
        }.use { texture ->
            glowMaterial(texture, rgb(AMBER, intensity = 0.38f, alpha = 0.64f)).use { material ->
                MeshResource.createWithMeshModel(model = curtain, name = "BeaconCurtain").use { mesh ->
                    beam.adopt(ModelEntity(mesh, material)).apply {
                        setName("BeaconCurtain")
                        disableShadows()
                    }
                }
            }
        }
    }

    private fun setupLowConsoleInstruments(oledPanel: Entity?) {
        // Two live enamel needles mounted onto the M/S and ALT brass dials of rebuilt Sahara.glb Rail.
        for ((index, x) in listOf(-0.34, 0.34).withIndex()) {
            val hub = shipNode.node("DialNeedle$index", Vec(x, -0.648, -0.66))
            hub.pose.quaternion = Attitude.axisAngle(Vec.RIGHT, -0.26).quat()
            needles += hub.batch("NeedleFace$index", ICE) {
                box(Vec(0.0, 0.020, 0.0), Vec(0.004, 0.044, 0.003))
            }
        }

        setupThrustOrb()

        // The inset graphite face sits 1.5 mm behind this display plane.
        oledPanel?.let { panel ->
            shipNode.attachPanel(panel, cleanup)
            panel.pose.position = Vec(0.0, -0.475, -0.84).vector()
            panel.pose.quaternion = Attitude.axisAngle(Vec.RIGHT, -0.52).quat()
        }
    }

    private fun setupThrustOrb() {
        // Separate tap and drag targets in ship space so neither inherits the cross scale.
        val dock = HandGestureFlight.CONSOLE_ORB_POS
        orbTrigger = shipNode.node("OrbTrigger", dock).apply { enabled = false }
        attachInteractable(orbTrigger, 0.11f)
        orbKnobTrigger = shipNode.node("OrbKnobTrigger", dock).apply { enabled = false }
        attachInteractable(orbKnobTrigger, 0.12f)
        cross = shipNode.node("ThrustCross", dock)
        cross.pose.quaternion = DOCK_ROTATION.quat()
        crossHub = cross.model("CrossHub", MeshResource.createSphere(0.013f), AMBER)
        crossHub.fxModel("OrbHalo", MeshResource.createSphere(0.016f), AMBER,
            intensity = 0.22f, doubleSided = false)
        orbHoverRing = crossHub.fxModel(
            "OrbHoverRing", Facets().apply { arc(Vec.ZERO, 0.021, 0.0022, 0.001) }.mesh("OrbHoverRing"),
            ICE, intensity = 1.6f, doubleSided = false,
        ).apply { enabled = false }
        orbBeam = cross.fxModel("OrbBeam", MeshResource.createCylinder(1f, 0.0016f), AMBER,
            intensity = 0.9f, doubleSided = false).apply { enabled = false }
        orbCage = cross.node("OrbCage").apply { enabled = false }
        fun ring(name: String, color: Int, rotation: Attitude) {
            val mesh = Facets().apply { arc(Vec.ZERO, 0.056, 0.0018, 0.0014, segments = 64) }.mesh(name)
            orbCage.fxModel(name, mesh, color, intensity = 1.15f, alpha = 0.72f,
                blend = BlendingMode.TRANSPARENT, doubleSided = false).pose.quaternion = rotation.quat()
        }
        ring("OrbXY", 0xffd27a, Attitude())
        ring("OrbXZ", ICE, Attitude.axisAngle(Vec.RIGHT, PI / 2))
        ring("OrbYZ", ICE, Attitude.axisAngle(Vec.UP, PI / 2))

        val rails = mutableListOf<Pair<Vec, Attitude>>()
        val tips = mutableListOf<Pair<Vec, Attitude>>()
        for (axis in listOf(Vec.RIGHT, Vec.UP, Vec.FORWARD)) {
            for (sign in listOf(1.0, -1.0)) {
                val dir = axis * sign
                val boom = cross.node("ThrustAxis")
                val rotation = when (axis) {
                    Vec.RIGHT -> Attitude.axisAngle(Vec.FORWARD, sign * PI / 2)
                    Vec.UP -> Attitude.axisAngle(Vec.RIGHT, if (sign > 0) 0.0 else PI)
                    else -> Attitude.axisAngle(Vec.RIGHT, -sign * PI / 2)
                }
                boom.pose.quaternion = rotation.quat()
                tips += dir * 0.056 to Attitude()
                rails += rotation.rotate(Vec.UP * 0.027) to rotation
                thrustBars += boom.batch("AxisBar", if (sign > 0) AMBER else CORAL) {
                    box(Vec.UP * 0.026, Vec(0.009, 0.052, 0.009))
                }
            }
        }

        cross.staticCopies("AxisRails", MeshResource.createCylinder(0.050f, 0.0022f), 0xb06c28, rails)
        cross.staticCopies("AxisTips", MeshResource.createSphere(0.004f), AMBER, tips)
    }

    private fun drawThrustOrb(orb: ThrustOrbVisual, inCockpit: Boolean) {
        val canSummon = inCockpit && !orb.floating
        val canDrag = inCockpit && orb.floating && orb.deployProgress > 0.5
        if (orbTrigger.selfEnabled != canSummon) orbTrigger.enabled = canSummon
        if (orbKnobTrigger.selfEnabled != canDrag) orbKnobTrigger.enabled = canDrag
        val previous = lastOrb
        if (orb == previous) return
        lastOrb = orb
        val p = orb.deployProgress
        val t = p * p * (3.0 - 2.0 * p)
        val crossScale = 1.0 + 0.75 * t
        val crossPos = HandGestureFlight.CONSOLE_ORB_POS * (1.0 - t) + orb.center * t
        orbKnobTrigger.pose.position = (crossPos + orb.knobOffset).vector()
        val highlight = orb.hovered || orb.grabbed
        if (orbHoverRing.selfEnabled != highlight) orbHoverRing.enabled = highlight
        if (previous == null || previous.deployProgress != p || previous.center != orb.center) {
            cross.pose.apply {
                position = crossPos.vector()
                quaternion = Quat.slerp(DOCK_ROTATION.quat(), Quat.identity(), t.toFloat())
                scaleVector = Vector3(crossScale.toFloat())
            }
            if (orbCage.selfEnabled != (p > 0.05)) orbCage.enabled = p > 0.05
        }
        if (previous?.grabbed != orb.grabbed) {
            crossHub.pose.scaleVector = Vector3(if (orb.grabbed) 1.18f else 1f)
        }
        // Hand travel is in metres, whereas hub and beam are children of the scaled cross.
        val offset = orb.knobOffset * (1.0 / crossScale)
        crossHub.pose.position = offset.vector()
        val showBeam = orb.knobOffset.length > 0.003
        if (orbBeam.selfEnabled != showBeam) orbBeam.enabled = showBeam
        if (showBeam) {
            orbBeam.pose.apply {
                position = (offset * 0.5).vector()
                quaternion = alignYTo(offset.unit()).quat()
                scaleVector = Vector3(1f, offset.length.toFloat(), 1f)
            }
        }
    }

    private fun setupExternalPlumes() {
        val hullScale = Vector3(SaharaRig.SKIN_SCALE.toFloat())
        for (side in listOf(-1.0, 1.0)) {
            val vent = shipNode.node("RetroVent", SaharaRig.outer(1.10 * side, -0.46, -1.18)).apply {
                pose.scaleVector = hullScale
            }
            repeat(5) { index ->
                retroJets += vent.fxModel(
                    "RetroPulse$index", MeshResource.createCone(0.24f, 0.052f),
                    if (index % 2 == 0) CORAL else AMBER, intensity = 0.8f, blend = BlendingMode.ADD,
                ).apply {
                    pose.quaternion = Attitude.axisAngle(Vec.RIGHT, -1.37).quat()
                    enabled = false
                }
            }
        }
        // Stern 5-nozzle cluster matching rebuilt tools/ship/hull.py (1 central main bell + 4 stacked pods).
        aftPlumes = shipNode.node("AftPlumes").apply { enabled = false }
        liftPlumes = shipNode.node("LiftPlumes").apply { enabled = false }
        val sternNozzles = listOf(
            Vec(0.0, -0.10, 2.42) to 1.30f,
            Vec(-1.08, 0.52, 1.96) to 0.72f,
            Vec(1.08, 0.52, 1.96) to 0.72f,
            Vec(-1.08, -0.58, 1.96) to 0.72f,
            Vec(1.08, -0.58, 1.96) to 0.72f,
        )
        for ((pos, scale) in sternNozzles) {
            val aft = aftPlumes.node("AftNozzle", SaharaRig.outer(pos.x, pos.y, pos.z)).apply {
                pose.scaleVector = hullScale
            }
            repeat(3) { i ->
                aftJets += aft.fxModel(
                    name = "AftJet$i",
                    mesh = MeshResource.createCone(0.42f * scale, 0.16f * scale),
                    color = if (i % 2 == 0) ICE else 0x8ef2ff,
                    intensity = 0.85f,
                    blend = BlendingMode.ADD,
                ).apply {
                    pose.quaternion = Attitude.axisAngle(Vec.RIGHT, PI / 2).quat()
                }
            }
        }
        // hull.py LIFT_EXIT in Blender (x, y, z) becomes glTF (x, z, -y).
        for (side in listOf(-1.0, 1.0)) {
            val lift = liftPlumes.node("LiftNozzle", SaharaRig.outer(side * 1.46, -0.64, -0.34)).apply {
                pose.scaleVector = hullScale
            }
            repeat(4) { i ->
                liftJets += lift.fxModel(
                    name = "LiftJet$i",
                    mesh = MeshResource.createCone(0.36f, 0.13f),
                    color = if (i % 2 == 0) AMBER else CORAL,
                    intensity = 0.85f,
                    blend = BlendingMode.ADD,
                ).apply {
                    pose.quaternion = Attitude.axisAngle(Vec.RIGHT, PI).quat()
                }
            }
        }
    }

    private fun setupHandFeedback() {
        leftTether = createTether("LeftTether", AMBER)
        rightJoystick = createJoystick()
        guidance = SurfaceGuidance(seatRoot)
    }

    private fun createJoystick(): JoystickNodes {
        val root = seatRoot.node("RightJoystick").apply { enabled = false }
        val fade = OpacityControllerComponent()
        root.components.set(fade)
        val neutral = root.node("JoystickNeutral")
        val ring = Facets().apply { arc(Vec.ZERO, 0.019, 0.0016, 0.001, segments = 40) }
        neutral.fxModel("JoystickBase", ring.mesh("JoystickBase"), ICE, alpha = 0.62f,
            blend = BlendingMode.TRANSPARENT, doubleSided = false)
            .pose.quaternion = Attitude.axisAngle(Vec.RIGHT, PI / 2).quat()
        neutral.fxModel("JoystickReference", MeshResource.createCylinder(0.082f, 0.0009f), ICE,
            alpha = 0.32f, blend = BlendingMode.TRANSPARENT, doubleSided = false, at = Vec.UP * 0.041)
        val stick = root.node("JoystickTilt")
        stick.fxModel("JoystickStick", MeshResource.createCylinder(0.082f, 0.0022f), ICE,
            intensity = 0.9f, doubleSided = false, at = Vec.UP * 0.041)
        stick.fxModel("JoystickTip", MeshResource.createSphere(0.006f), 0x96ffff,
            doubleSided = false, at = Vec.UP * 0.082)
        return JoystickNodes(root, fade, neutral, stick)
    }

    private fun createTether(name: String, color: Int): TetherNodes {
        val root = seatRoot.node(name)
        val fade = OpacityControllerComponent()
        root.components.set(fade)
        val anchorRing = root.fxModel(
            name = "${name}Anchor",
            mesh = Facets().apply { arc(Vec.ZERO, 0.012, 0.003, 0.003, segments = 24) }.mesh("${name}Ring"),
            color = color,
            intensity = 0.9f,
            blend = BlendingMode.ADD,
        )
        val tipBead = root.fxModel(
            name = "${name}Tip",
            mesh = MeshResource.createSphere(0.006f),
            color = color,
            intensity = 1.0f,
            blend = BlendingMode.ADD,
        )
        val rod = root.fxModel(
            name = "${name}Rod",
            mesh = MeshResource.createCylinder(1.0f, 0.0022f),
            color = color,
            intensity = 0.85f,
            blend = BlendingMode.ADD,
        )
        root.enabled = false
        return TetherNodes(root, fade, anchorRing, tipBead, rod)
    }

    private fun attachInteractable(entity: Entity, radius: Float) {
        ShapeResource.createSphere(radius).use { shape ->
            PhysicsMaterialResource().use { material ->
                entity.components.set(CollisionComponent(collisionShape = listOf(shape), physicsMaterial = material))
                entity.components.set(InteractableComponent())
                entity.components.set(HoverEffectComponent())
            }
        }
    }

    fun draw(
        state: GameState, input: FlightInputState, handOut: HandGestureOutput,
        headPosition: Vec = Vec.ZERO, headRotation: Attitude = Attitude(),
        lighting: SpaceLightingProfile = SpaceLighting.DEFAULT,
        activeGestureDemo: GestureDemoMode, demoElapsedSeconds: Double,
    ) {
        // 1. Move the entire ship opposite to the player's body rig (zero offset once seated at (0,0,0)).
        val position = state.player.localPosition
        val orientation = state.player.localOrientation
        if (position != lastPosition || orientation != lastOrientation) {
            val inverse = orientation.inverse()
            val pose = shipNode.pose
            if (orientation != lastOrientation) pose.quaternion = inverse.quat()
            pose.position = inverse.rotate(position * -1.0).vector()
            lastOrientation = orientation
            lastPosition = position
        }

        // 2. Slide the two lower doors and fold the landing gear.
        landingGear.draw(state)
        pierLight?.let { lamp ->
            val visible = state.onHomePad &&
                state.phase != GamePhase.COCKPIT_FLIGHT &&
                state.phase != GamePhase.LANDED_IDLE
            if (lamp.selfEnabled != visible) lamp.enabled = visible
            if (pierShadowEnabled != visible) {
                pierSpot?.castsShadowEnabled = visible
                pierShadowEnabled = visible
            }
        }
        val open = state.player.hatchOpen.coerceIn(0.0, 1.0)
        pilotSeat?.let { seat ->
            val stow = ShipFlightPhysics.pilotSeatStowFactor(state.phase, state.player.transition)
            if (stow == lastStow) return@let
            lastStow = stow
            val pose = seat.pose
            pose.position = ShipFlightPhysics.pilotSeatOffset(stow).vector()
            pose.quaternion = ShipFlightPhysics.pilotSeatTilt(stow).quat()
        }
        val onFoot = state.phase == GamePhase.ON_FOOT_SURFACE
        canopyGlass?.let { glass ->
            // No glass polygon in front of the pilot, even while the seat deploys.
            val showGlass = onFoot || state.player.localPosition.y < -1.30
            if (glass.selfEnabled != showGlass) glass.enabled = showGlass
        }

        // 3. Keep the rim aligned with the deck inlay as the three rings rise.
        tractorBeamRoot?.let { beam ->
            val showBeam = open > 0.04 && state.phase != GamePhase.COCKPIT_FLIGHT
            if (beam.selfEnabled != showBeam) beam.enabled = showBeam
            if (showBeam) {
                for ((i, ring) in beamRings.withIndex()) {
                    val phase = (state.time * 0.42 + i / 3.0) % 1.0
                    val y = BEACON_HEIGHT * phase.toFloat()
                    val s = (0.93 + 0.07 * sin(phase * PI)).toFloat()
                    ring.pose.position = Vector3(0f, y, 0f)
                    ring.pose.scaleVector = Vector3(s, s, 1f)
                }
            }
        }

        // 4. The boarding trigger is only available on foot.
        if (beamTrigger.selfEnabled != onFoot) beamTrigger.enabled = onFoot

        // 5. Ship headlights toggle & dynamic cockpit brass/gauge illumination (dirty-checked).
        val cockpitLight = SpaceLighting.evaluateCockpit(state, lighting)
        if (abs(cockpitLight.cabinIntensity - lastCabinIntensity) >= 4f) {
            cabinLampComp.intensity = cockpitLight.cabinIntensity
            lastCabinIntensity = cockpitLight.cabinIntensity
        }
        if (cockpitLight.cabinColor.maxDelta(lastCabinColor) >= 0.008f) {
            cabinLampComp.color = cockpitLight.cabinColor.toColor4()
            lastCabinColor = cockpitLight.cabinColor
        }
        if (abs(cockpitLight.consoleIntensity - lastConsoleIntensity) >= 4f) {
            consoleFillComp.intensity = cockpitLight.consoleIntensity
            lastConsoleIntensity = cockpitLight.consoleIntensity
        }
        if (cockpitLight.consoleColor.maxDelta(lastConsoleColor) >= 0.008f) {
            consoleFillComp.color = cockpitLight.consoleColor.toColor4()
            lastConsoleColor = cockpitLight.consoleColor
        }
        headlights?.let { spot ->
            if (spot.selfEnabled != state.systems.headlightsOn) {
                spot.enabled = state.systems.headlightsOn
            }
            if (state.systems.headlightsOn && abs(cockpitLight.headlightIntensity - lastHeadlightIntensity) >= 1500f) {
                headlightSpotComp.intensity = cockpitLight.headlightIntensity
                lastHeadlightIntensity = cockpitLight.headlightIntensity
            }
        }

        // 6. Low console instruments (live M/S & ALT dial needles + mini 6-axis thrust cross).
        val speed = state.ship.velocity.length
        val altitude = state.bodies.minOf { (it.center - state.ship.position).length - it.body.radius }
            .coerceAtLeast(0.0)
        drawNeedle(0, speed / 160.0)
        drawNeedle(1, altitude / 135.0)

        val inCockpit = state.phase == GamePhase.COCKPIT_FLIGHT || state.phase == GamePhase.LANDED_IDLE
        drawThrustOrb(handOut.thrustOrb, inCockpit)
        val thrust = if (inCockpit) state.systems.thrust else Vec.ZERO
        for (i in thrustBars.indices) {
            val axis = when (i / 2) {
                0 -> thrust.x
                1 -> thrust.y
                else -> -thrust.z
            }
            val amount = if (i % 2 == 0) axis else -axis
            val scale = if (amount > 0.02) amount.toFloat() else 0f
            val previous = barScales[i]
            if (scale == previous) continue
            val bar = thrustBars[i]
            if (scale > 0f) bar.pose.scaleVector = Vector3(1f, scale, 1f)
            if (previous.isNaN() || (scale > 0f) != (previous > 0f)) bar.enabled = scale > 0f
            barScales[i] = scale
        }

        // 7. Compute the current phase before revealing a plume, including after a long idle.
        val retro = state.systems.braking && thrust.z > 0.03
        if (retro || retroActive) {
            for (i in retroJets.indices) {
                val jet = retroJets[i]
                if (retro) {
                    val t = (state.time * 2.9 + (i % 5) * 0.2) % 1.0
                    val pose = jet.pose
                    pose.position = Vec(0.0, 0.14 * t, -0.62 * t).vector()
                    pose.scaleVector = Vector3(((1.0 - t) * thrust.z).toFloat())
                }
                if (retro != retroActive) jet.enabled = retro
            }
            retroActive = retro
        }
        val foreMag = -thrust.z
        val aft = foreMag > 0.05
        if (aft) for (i in aftJets.indices) {
            val t = (state.time * 3.0 + (i % 3) / 3.0) % 1.0
            val pose = aftJets[i].pose
            pose.position = Vector3(0f, 0f, (t * 0.85 * foreMag).toFloat())
            pose.scaleVector = Vector3(((1.0 - t) * (0.4 + 0.9 * foreMag)).toFloat())
        }
        if (aft != aftActive) {
            aftPlumes.enabled = aft
            aftActive = aft
        }
        val liftMag = thrust.y
        val lift = liftMag > 0.05
        if (lift) for (i in liftJets.indices) {
            val t = (state.time * 3.2 + (i % 4) / 4.0) % 1.0
            val pose = liftJets[i].pose
            pose.position = Vector3(0f, (-t * 0.72 * liftMag).toFloat(), 0f)
            pose.scaleVector = Vector3(((1.0 - t) * (0.4 + 0.9 * liftMag)).toFloat())
        }
        if (lift != liftActive) {
            liftPlumes.enabled = lift
            liftActive = lift
        }

        // 8. Temporary hand guides retain their last poses through the release fade.
        updateTether(leftTether, handOut.leftTether)
        updateJoystick(rightJoystick, handOut.joystick)
        drawGestureDemo(activeGestureDemo, demoElapsedSeconds)

        // 9. On-foot ground teleport aim reticle.
        guidance.draw(state, input, headPosition, headRotation)

        // 10. Left-hand palm flip micro-menu (zero permanent floating UI).
        palmPanel?.let { panel ->
            val menu = handOut.palmMenu
            if (panel.selfEnabled != menu.visible) panel.enabled = menu.visible
            if (menu.visible) {
                val pos = menu.palmPosition + menu.palmNormal * 0.065
                panel.pose.position = pos.vector()
                val toEye = (headPosition - pos).unit()
                panel.pose.quaternion = faceToward(toEye).quat()
            }
        }
    }

    private fun drawNeedle(index: Int, fraction: Double) {
        val angle = (-0.75 + 1.50 * fraction.coerceIn(0.0, 1.0)) * PI
        if (angle == needleAngles[index]) return
        needles[index].pose.quaternion = Attitude.axisAngle(Vec.FORWARD, angle).quat()
        needleAngles[index] = angle
    }

    private fun updateTether(nodes: TetherNodes, state: PinchTetherVisual) {
        val visible = state.active && state.alpha > 0.02
        if (nodes.root.selfEnabled != visible) nodes.root.enabled = visible
        if (!visible) return
        // Shrink additive geometry in place while keeping the tether's endpoints fixed.
        val scale = state.alpha.toFloat()
        nodes.fade.opacity = scale
        nodes.anchorRing.pose.position = state.anchor.vector()
        nodes.anchorRing.pose.scaleVector = Vector3(scale)
        nodes.tipBead.pose.position = state.tip.vector()
        nodes.tipBead.pose.scaleVector = Vector3(scale)

        val diff = state.tip - state.anchor
        val len = diff.length
        if (len < 0.004) {
            nodes.rod.pose.scaleVector = Vector3(0.0001f)
        } else {
            nodes.rod.pose.position = ((state.anchor + state.tip) * 0.5).vector()
            nodes.rod.pose.quaternion = alignYTo(diff.unit()).quat()
            nodes.rod.pose.scaleVector = Vector3(scale, len.toFloat(), scale)
        }
    }

    private fun updateJoystick(nodes: JoystickNodes, state: JoystickVisual) {
        val visible = state.active && state.alpha > 0.02
        if (nodes.root.selfEnabled != visible) nodes.root.enabled = visible
        if (!visible) return
        val scale = state.alpha.toFloat()
        nodes.fade.opacity = scale
        nodes.root.pose.position = state.origin.vector()
        nodes.root.pose.scaleVector = Vector3(scale)
        nodes.neutral.pose.quaternion = alignYTo(state.neutralAxis).quat()
        nodes.stick.pose.quaternion = alignYTo(state.currentAxis).quat()
    }

    private fun alignYTo(dir: Vec): Attitude {
        val cross = Vec.UP cross dir
        val dot = (Vec.UP dot dir).coerceIn(-1.0, 1.0)
        return when {
            cross.length < 1e-6 && dot < 0.0 -> Attitude.axisAngle(Vec.RIGHT, PI)
            cross.length < 1e-6 -> Attitude()
            else -> Attitude.axisAngle(cross, acos(dot))
        }
    }

    private fun faceToward(forwardPlusZ: Vec): Attitude {
        val target = Vec(forwardPlusZ.x, forwardPlusZ.y, forwardPlusZ.z).unit()
        val ref = Vec(0.0, 0.0, 1.0)
        val cross = ref cross target
        val dot = (ref dot target).coerceIn(-1.0, 1.0)
        return when {
            cross.length < 1e-6 && dot < 0.0 -> Attitude.axisAngle(Vec.UP, PI)
            cross.length < 1e-6 -> Attitude()
            else -> Attitude.axisAngle(cross, acos(dot))
        }
    }

    private data class TetherNodes(
        val root: Entity,
        val fade: OpacityControllerComponent,
        val anchorRing: Entity,
        val tipBead: Entity,
        val rod: Entity,
    )

    private data class JoystickNodes(
        val root: Entity,
        val fade: OpacityControllerComponent,
        val neutral: Entity,
        val stick: Entity,
    )
}
