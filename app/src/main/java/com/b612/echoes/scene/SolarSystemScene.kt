package com.b612.echoes.scene

import android.util.Log
import com.b612.echoes.model.Body
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.GameState
import com.b612.echoes.model.Signals
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.SurfaceGeometry
import com.b612.echoes.physics.ShipFlightPhysics
import com.b612.echoes.physics.TargetLock
import com.b612.echoes.physics.Vec
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Renders the complete living solar system with photorealistic PBR GLB worlds (Sahara Home, B-612 Rose,
 * 329 Lamplighter, 328 Ringed Merchant, Wheat & Well, 330 Azure Observatory, 44th Sunset Station,
 * and Boa-Fox Hidden Asteroid), blazing granulated Sun, warm/cool filmic space rim lighting,
 * Milky Way starfield, detached home harbor, and fine-line cyan target-lock ring.
 */
internal class SolarSystemScene(seat: Entity, private val targetLabel: Entity?, closingLine: Entity?) {
    private val cleanup = SceneCleanup()
    private val echoColor = rgb(0xffc966)
    private var lastPadScale = Float.NaN
    private val lastSizes = FloatArray(Solar.bodies.size) { Float.NaN }
    private val sky = seat.node("Firmament")
    private val background = sky.node("DeepSpace")
    private val light = sky.node("Sunlight")
    private val rimLight = sky.node("CosmicRimLight")
    private val zenithFill = sky.node("ZenithFill")
    private val planets = Solar.bodies.associateWith { sky.node(it.id) }
    private val halos = mutableMapOf<Body, Entity>()
    // Positions in unit-radius glTF space, at the lantern mantle and the shortwave antenna.
    private val lampOrigin = Vec(-0.02, 1.232, 0.06)
    private val radioOrigin = Vec(0.144, 0.714, -0.056)
    private lateinit var lanternHalo: Entity
    private val roseWaves = planets.getValue(Solar.rose).node("RoseEchoWaves")
    private val radioWaves = planets.getValue(Solar.shadow).node("ShadowRadioWaves", radioOrigin)
    private var scarf: List<Entity> = emptyList()
    private var eclipseNeedle: Entity? = null
    private val echoes = mutableListOf<EchoPair>()
    private val photosphere = sky.node("Photosphere")
    private val resonance = ResonanceScene(seat, sky, photosphere, closingLine)
    private val targetReticle = sky.node("TargetLockRing")
    private val driftPivot = targetReticle.node("DriftBearing")
    private lateinit var arrow: Entity
    val homePadAnchor: Entity = sky.node("HomeHarborAnchor")

    suspend fun build(verbose: Boolean) {
        cleanup.onClose(resonance::close)
        resonance.build()
        // The key and counter-rim track the Sun. The diffuse bounce stays fixed in galactic space.
        light.components.set(DirectionalLightComponent(rgb(0xffe8c6), 4600f, false))
        rimLight.components.set(DirectionalLightComponent(rgb(0x6398f0), 1150f, false))
        zenithFill.components.set(DirectionalLightComponent(rgb(0x8899c4), 480f, false))
        zenithFill.pose.quaternion = (Attitude.axisAngle(Vec.RIGHT, 1.05) * Attitude.axisAngle(Vec.UP, 0.7)).quat()
        background.deepSpace()

        // Starfield + inclined Milky Way star band for deep cosmic richness.
        val stars = Random(612)
        val galacticTilt = Attitude.axisAngle(Vec.RIGHT, 0.48) * Attitude.axisAngle(Vec.FORWARD, -0.35)
        for ((group, tint) in listOf(0x9fc2f5, 0xffe5bf, 0xe1f2ff, 0x6f92cc).withIndex()) {
            val starsMesh = withContext(Dispatchers.Default) {
                Facets().apply {
                    val count = when (group) {
                        0 -> 860
                        3 -> 720
                        else -> 290
                    }
                    repeat(count) { index ->
                        val direction = if (group == 3) {
                            val angle = stars.nextDouble() * 2 * PI
                            val bandY = (stars.nextDouble(-1.0, 1.0) + stars.nextDouble(-1.0, 1.0)) * 0.16
                            val h = sqrt((1.0 - bandY * bandY).coerceAtLeast(0.01))
                            galacticTilt.rotate(Vec(h * cos(angle), bandY, h * sin(angle)))
                        } else {
                            val angle = stars.nextDouble() * 2 * PI
                            val y = stars.nextDouble(-1.0, 1.0)
                            val h = sqrt(1.0 - y * y)
                            Vec(h * cos(angle), y, h * sin(angle))
                        }
                        val center = direction * 350.0
                        val hero = (group == 1 || group == 2) && index % 15 == 0
                        val r = when {
                            hero -> stars.nextDouble(0.54, 0.76)
                            group == 3 -> stars.nextDouble(0.14, 0.33)
                            else -> stars.nextDouble(0.20, 0.52)
                        }
                        val a = (direction cross Vec.UP).unit() * r
                        val b = a cross direction
                        triangle(center + a, center + b, center - a)
                        triangle(center - a, center - b, center + a)
                        if (hero) {
                            for (sign in listOf(-1.0, 1.0)) {
                                val x = a * sign
                                val y = b * sign
                                triangle(center + x * 0.22, center + y * 3.2, center - x * 0.22)
                                triangle(center - y * 0.18, center + x * 2.4, center + y * 0.18)
                            }
                        }
                    }
                }
            }
            background.model("Starfield$group", starsMesh.mesh("stars$group"), tint)
        }

        // Load all 8 bespoke PBR world GLBs (unit radius 1.0, scaled by body.radius at runtime).
        val worldAssets = mapOf(
            Solar.home to "asset://worlds/PlanetHome.glb",
            Solar.rose to "asset://worlds/PlanetRose.glb",
            Solar.twilight to "asset://worlds/PlanetTwilight.glb",
            Solar.ring to "asset://worlds/PlanetRing.glb",
            Solar.well to "asset://worlds/PlanetWell.glb",
            Solar.ridge to "asset://worlds/PlanetRidge.glb",
            Solar.station to "asset://worlds/StationSun.glb",
            Solar.shadow to "asset://worlds/PlanetShadow.glb",
        )
        val loadedBodies = mutableSetOf<Body>()
        for ((body, assetPath) in worldAssets) {
            val node = planets.getValue(body)
            val glb = try {
                node.loadChild(assetPath)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (err: Exception) {
                currentCoroutineContext().ensureActive()
                Log.w("B612", "Failed to load $assetPath, using fallback: ${err.message}")
                null
            }
            if (glb != null) {
                glb.setName("Model_${body.id}")
                if (body == Solar.shadow) scarf = (0..5).mapNotNull { glb.findEntity("Scarf$it") }
                if (body == Solar.ridge) eclipseNeedle = glb.findEntity("EclipseNeedle")
                loadedBodies += body
            }
            delay(1)
        }
        if (verbose) Log.i("B612", "Loaded ${loadedBodies.size}/${worldAssets.size} PBR world GLBs, " +
            "scarf=${scarf.size}/6 needle=${eclipseNeedle != null}")

        // Fallback procedural spheres ONLY if a GLB fails to load.
        val palettes = mapOf(
            Solar.home to Triple(0xe0964c, 0xc47335, 0xf2ba75),
            Solar.rose to Triple(0xd8533b, 0x9c3224, 0xf08558),
            Solar.twilight to Triple(0x52468f, 0x342a63, 0x7a6db5),
            Solar.ring to Triple(0x9a756c, 0x6f514b, 0xc7a38e),
            Solar.well to Triple(0xebb84d, 0xc98f32, 0xffdc7d),
            Solar.ridge to Triple(0x4b7fb3, 0x2d537d, 0x7cb0db),
            Solar.shadow to Triple(0x1b1e33, 0x121424, 0x2d3354),
        )
        for ((body, colors) in palettes) {
            if (body in loadedBodies) continue
            globe(planets.getValue(body), body, colors)
        }

        val lamp = planets.getValue(Solar.twilight).node("StreetlampBeam", lampOrigin)
        lamp.volumetricLightShaft(
            length = 2.6f,
            width = 1.35f,
            rotation = Attitude.axisAngle(Vec.FORWARD, 1.86),
            color = rgb(0xffce80, 0.38f),
        )
        lanternHalo = lamp.lanternHalo()
        buildEchoWaves()

        // Fallback ring/deck only if GLBs failed.
        if (Solar.ring !in loadedBodies) {
            planets.getValue(Solar.ring).batch("PlanetaryRings", 0xe8c488, lit = true, emissive = 0.28f) {
                arc(Vec.ZERO, 1.44, 0.14, 0.008, segments = 72)
                arc(Vec.ZERO, 1.72, 0.22, 0.008, segments = 72)
            }.pose.quaternion = Attitude.axisAngle(Vec.RIGHT, PI / 2).quat()
        }
        if (Solar.station !in loadedBodies) {
            planets.getValue(Solar.station).batch("StationDeck", 0xdfb072, lit = true, metal = 0.55f) {
                arc(Vec.ZERO, 0.87, 0.26, 0.15, segments = 56)
                box(Vec.ZERO, Vec(1.65, 0.14, 0.1))
            }.pose.quaternion = Attitude.axisAngle(Vec.RIGHT, PI / 2).quat()
        }

        // Subtle atmospheric limb halos calibrated to each world's visual palette.
        val haloSpecs = mapOf(
            Solar.home to 0xffbe73,
            Solar.rose to 0xff7c54,
            Solar.well to 0xffd773,
            Solar.ridge to 0x6cd0ff,
        )
        for ((body, tint) in haloSpecs) {
            halos[body] = sky.atmosphereHalo("Halo_${body.id}", tint, size = 2.48f)
        }

        // Photorealistic Sun: opaque black core occludes stars behind the disc without blowing out additive sol.png.
        planets.getValue(Solar.sun).model(
            name = "SolarCore",
            mesh = MeshResource.createSphere(0.94f),
            color = 0x000000,
            lit = false,
        )
        photosphere.assetPlane(
            name = "SolarPhotosphere",
            assetPath = "sahara/sol.png",
            width = 3.8f,
            height = 3.8f,
            blend = BlendingMode.ADD,
        )

        // Minimalist fine-line cyan target-lock ring (4 broken arcs + outer compass ticks + center crosshair).
        buildTargetReticle()
    }

    private class EchoPair(
        val rose: Entity,
        val roseMaterial: UnlitMaterial,
        val radio: Entity,
        val radioMaterial: UnlitMaterial,
    )

    private fun buildEchoWaves() {
        // Three phases share one ribbon mesh and texture across both worlds (6 × 48 triangles).
        echoArcMesh().use { mesh ->
            glowTexture(64) { along, across ->
                val x = across * 2.0 - 1.0
                val edge = sin(PI * along)
                edge * edge * (1.0 - x * x) * (0.72 * exp(-32.0 * x * x) + 0.28 * exp(-5.0 * x * x))
            }.use { texture ->
                repeat(3) { i ->
                    val roseMaterial = glowMaterial(texture, echoColor.scaled(0.35f))
                    cleanup.onClose(roseMaterial::close)
                    val radioMaterial = glowMaterial(texture, echoColor.scaled(0.35f, alpha = 0f))
                    cleanup.onClose(radioMaterial::close)
                    val rose = roseWaves.adopt(ModelEntity(mesh, roseMaterial)).apply { setName("RoseEcho$i") }
                    val radio = radioWaves.adopt(ModelEntity(mesh, radioMaterial)).apply { setName("RadioEcho$i") }
                    echoes += EchoPair(rose, roseMaterial, radio, radioMaterial)
                }
            }
        }
    }

    private fun drawEchoWaves(time: Double, radioFade: Double) {
        for ((i, pair) in echoes.withIndex()) {
            val phase = (time / 3.6 + i / 3.0) % 1.0
            val pulse = sin(PI * phase)
            val intensity = 0.35f * (pulse * pulse).toFloat()
            pair.roseMaterial.setBaseColor(echoColor.scaled(intensity))
            pair.rose.pose.scaleVector = Vector3((1.08 + 0.72 * phase).toFloat())
            if (radioFade > 0.0) {
                pair.radioMaterial.setBaseColor(echoColor.scaled(intensity, alpha = radioFade.toFloat()))
                pair.radio.pose.scaleVector = Vector3((0.15 + 0.72 * phase).toFloat())
            }
        }
    }

    fun close() {
        cleanup.close()
        echoes.clear()
    }

    private fun buildTargetReticle() {
        targetLabel?.let { sky.attachPanel(it, cleanup); it.enabled = false }
        val mesh = Facets().apply {
            for (q in 0 until 4) {
                val start = q * (PI / 2.0) + 0.18
                val end = (q + 1) * (PI / 2.0) - 0.18
                arc(Vec.ZERO, 1.48, 0.024, 0.008, from = start, to = end, segments = 16)
            }
            for (q in 0 until 4) {
                val a = q * (PI / 2.0)
                val p = Vec(cos(a) * 1.66, sin(a) * 1.66, 0.0)
                val size = if (q % 2 == 0) Vec(0.28, 0.022, 0.008) else Vec(0.022, 0.28, 0.008)
                box(p, size)
            }
        }.mesh("targetReticle")
        targetReticle.fxModel(
            name = "ReticleLines",
            mesh = mesh,
            color = 0x5ee7ee,
            intensity = 0.78f,
            blend = BlendingMode.ADD,
        )
        arrow = driftPivot.fxModel(
            name = "TangentialDrift",
            mesh = Facets().apply {
                box(Vec(0.26, 0.0, 0.0), Vec(0.52, 0.045, 0.012))
                for (side in listOf(-1.0, 1.0)) {
                    box(Vec(0.46, side * 0.07, 0.0), Vec(0.22, 0.048, 0.012),
                        Attitude.axisAngle(Vec.FORWARD, side * 0.7))
                }
            }.mesh("driftVector"),
            color = 0xffbf57, intensity = 1.0f, blend = BlendingMode.ADD,
        )
        arrow.pose.position = Vector3(1.86f, 0f, 0f)
        targetReticle.enabled = false
    }

    private suspend fun globe(parent: Entity, body: Body, colors: Triple<Int, Int, Int>) {
        val faces = withContext(Dispatchers.Default) { smoothSurface(body) }
        val list = listOf(colors.first, colors.second, colors.third)
        faces.forEachIndexed { i, face ->
            if (!face.isEmpty()) {
                parent.model("Surface$i", face.mesh(body.id + i), list[i], lit = true, emissive = 0.14f)
            }
        }
        delay(1)
    }

    private fun smoothSurface(body: Body): List<Facets> {
        val rows = if (body == Solar.home) 32 else 22
        val rng = Random(body.id.hashCode())
        val faces = List(3) { Facets() }
        fun point(i: Int, j: Int): Vec {
            val a = i * PI / rows
            val b = j * PI / rows
            val dir = Vec(sin(a) * cos(b), cos(a), sin(a) * sin(b))
            val relief = if (body == Solar.home) 0.0 else 0.014 * sin(a * 7.0 + b * 3.0) * cos(b * 5.0 - a * 4.0)
            return dir * (1.0 + relief)
        }
        for (i in 0 until rows) for (j in 0 until rows * 2) {
            val a = point(i, j)
            val b = point(i, j + 1)
            val c = point(i + 1, j + 1)
            val d = point(i + 1, j)
            val lat = i.toDouble() / rows
            val lon = j.toDouble() / rows
            val swirl = sin(lat * 11.0 + sin(lon * PI * 3.0) * 1.4) + 0.5 * cos(lon * 7.0 - lat * 6.0)
            val patch = when {
                swirl + rng.nextDouble(-0.22, 0.22) > 0.72 -> 1
                swirl + rng.nextDouble(-0.22, 0.22) < -0.68 -> 2
                else -> 0
            }
            if (i > 0) faces[patch].smoothTriangle(a, b, c)
            if (i < rows - 1) faces[patch].smoothTriangle(a, c, d)
        }
        return faces
    }

    fun draw(state: GameState, lock: TargetLock?, reading: Signals.Reading?) {
        val eyePos = state.eyeWorldPosition
        val eyeOri = state.eyeWorldOrientation
        val inverseEye = eyeOri.inverse()
        sky.pose.quaternion = inverseEye.quat()
        // A Mixed Stage keeps the same tracking origin. Occlude passthrough with
        // the opaque sky mesh by default, expose it on demand without a restart.
        if (background.selfEnabled == state.settings.mixedReality) background.enabled = !state.settings.mixedReality

        // Keep the wooden harbor & desert dunes glued to planet_home at exact 1:1 scale near the pad.
        val pad = ShipFlightPhysics.padShip(state.time, state.bodies)
        val padOffset = pad.position - eyePos
        val padDist = padOffset.length
        val harborVisible = padDist < 360.0
        if (homePadAnchor.selfEnabled != harborVisible) homePadAnchor.enabled = harborVisible
        if (harborVisible) {
            val padScale = if (padDist > 175.0) 175.0 / padDist else 1.0
            val padPose = homePadAnchor.pose
            padPose.position = (padOffset * padScale).vector()
            padPose.quaternion = pad.orientation.quat()
            if (lastPadScale != padScale.toFloat()) {
                lastPadScale = padScale.toFloat()
                padPose.scaleVector = Vector3(lastPadScale)
            }
        }

        var radioFade = 0.0
        for (index in state.bodies.indices) {
            val (body, center) = state.bodies[index]
            val offset = center - eyePos
            val distance = offset.length.coerceAtLeast(1e-3)
            val planet = planets.getValue(body)
            if (body == Solar.station || body == Solar.shadow) {
                val visible = ShipFlightPhysics.isEasterEggVisible(body, distance, state.systems.headlightsOn)
                if (planet.selfEnabled != visible) planet.enabled = visible
                if (body == Solar.shadow) {
                    val fade = ShipFlightPhysics.shadowRadioVisibility(distance, state.systems.headlightsOn)
                    val showRadio = visible && fade > 0.01
                    if (radioWaves.selfEnabled != showRadio) radioWaves.enabled = showRadio
                    if (showRadio) radioFade = fade
                }
                if (!visible) continue
            }
            val scale = min(1.0, 175.0 / distance)
            val visualRadius = body.radius
            val size = visualRadius * scale
            val pose = planet.pose
            pose.position = (offset * scale).vector()
            val modelSize = size.toFloat()
            if (lastSizes[index] != modelSize) {
                pose.scaleVector = Vector3(modelSize)
                lastSizes[index] = modelSize
            }

            val rotation = SurfaceGeometry.rotation(body, state.time)
            pose.quaternion = rotation.quat()

            // Keep the origins attached to the spinning models, even when distances are compressed.
            // Face the ribbons toward the viewer so they never disappear edge-on.
            when (body) {
                Solar.rose -> {
                    val local = rotation.inverse().rotate(offset)
                    roseWaves.pose.quaternion = (uprightFacing(local) * Attitude.axisAngle(Vec.FORWARD, PI)).quat()
                }
                Solar.shadow -> {
                    if (radioFade > 0.0) {
                        val local = rotation.inverse().rotate(offset) + radioOrigin * body.radius
                        radioWaves.pose.quaternion = (uprightFacing(local) * Attitude.axisAngle(Vec.FORWARD, -0.32)).quat()
                    }
                    if (distance < 65.0) scarf.forEachIndexed { i, hinge ->
                        val phase = 3.1 * state.time - i * 1.2
                        hinge.pose.quaternion = (Attitude.axisAngle(Vec.FORWARD, .084 * sin(phase)) *
                            Attitude.axisAngle(Vec.UP, .055 * sin(phase + .8))).quat()
                    }
                }
                Solar.ridge -> if (distance < 190.0) {
                    // The ring end points along the ridge's umbra to B-613.
                    val towardSun = rotation.inverse().rotate(center.unit() * -1.0)
                    eclipseNeedle?.pose?.quaternion = Attitude.between(Vec.FORWARD, towardSun).quat()
                }
                Solar.twilight -> {
                    val local = rotation.inverse().rotate(offset) + lampOrigin * body.radius
                    lanternHalo.pose.quaternion = facingRotation(local.unit()).quat()
                }
            }

            halos[body]?.let { halo ->
                val showHalo = distance > body.radius * 1.35
                if (halo.selfEnabled != showHalo) halo.enabled = showHalo
                if (showHalo) {
                    val towardBody = offset.unit()
                    val facing = facingRotation(towardBody)
                    val compressedDist = distance * scale
                    val haloDist = (compressedDist - size * 0.96).coerceAtLeast(1.0)
                    val limbFactor = sqrt((1.0 - (body.radius / distance).let { it * it }).coerceAtLeast(0.08))
                    val haloScale = size * (haloDist / compressedDist) / limbFactor
                    val haloPose = halo.pose
                    haloPose.position = (towardBody * haloDist).vector()
                    haloPose.scaleVector = Vector3(haloScale.toFloat())
                    haloPose.quaternion = facing.quat()
                }
            }

            if (body == Solar.sun) {
                val towardBody = offset.unit()
                val facing = facingRotation(towardBody)
                // Main warm solar directional light shines away from Sun; cosmic indigo rim counter-fills dark sides.
                light.pose.quaternion = (facing * Attitude.axisAngle(Vec.UP, PI)).quat()
                rimLight.pose.quaternion = facing.quat()
                val compressedDist = distance * scale
                val solarR = body.radius * scale
                val limbFactor = sqrt((1.0 - (body.radius / distance).let { it * it }).coerceAtLeast(0.08))
                val billboardDist = (compressedDist - solarR * 0.96).coerceAtLeast(1.5)
                val billboardScale = solarR * (billboardDist / compressedDist) / limbFactor
                photosphere.pose.position = (towardBody * billboardDist).vector()
                photosphere.pose.scaleVector = Vector3(billboardScale.toFloat())
                photosphere.pose.quaternion = (facing * Attitude.axisAngle(Vec.FORWARD, state.time * 0.022)).quat()
            }
        }

        drawEchoWaves(state.time, radioFade)
        resonance.draw(state, reading, eyePos)

        // Fine-line cyan target-lock ring around the locked forward planet while seated.
        val activeLock = if (state.phase == GamePhase.COCKPIT_FLIGHT || state.phase == GamePhase.LANDED_IDLE) lock else null
        val showReticle = activeLock != null && activeLock.surfaceDistance > activeLock.orbit.body.radius * 0.42
        if (targetReticle.selfEnabled != showReticle) targetReticle.enabled = showReticle
        targetLabel?.let { if (it.selfEnabled != showReticle) it.enabled = showReticle }
        if (showReticle) {
            val offset = activeLock.orbit.center - eyePos
            val distance = offset.length.coerceAtLeast(1.0)
            val scale = min(1.0, 175.0 / distance)
            val compressedDist = distance * scale
            val planetR = activeLock.orbit.body.radius * scale
            val reticleDist = (compressedDist - planetR * 1.15).coerceAtLeast(2.0)
            val reticleScale = maxOf(planetR * (reticleDist / compressedDist) * 0.91, reticleDist * 0.042)
            val dir = offset * (1.0 / distance)
            targetReticle.pose.position = (dir * reticleDist).vector()
            targetReticle.pose.scaleVector = Vector3(reticleScale.toFloat())
            val face = eyeOri * facingRotation(inverseEye.rotate(dir))
            targetReticle.pose.quaternion = face.quat()
            val drift = activeLock.drift
            if (driftPivot.selfEnabled != (drift.length > 0.0)) driftPivot.enabled = drift.length > 0.0
            if (drift.length > 0.0) {
                driftPivot.pose.quaternion = Attitude.axisAngle(Vec.FORWARD, -atan2(drift.y, drift.x)).quat()
                arrow.pose.scaleVector = Vector3((0.7 + min(1.8, drift.length / 20.0)).toFloat(), 1f, 1f)
            }
            targetLabel?.let { panel ->
                panel.pose.position = (dir * reticleDist - face.rotate(Vec.UP) * (1.9 * reticleScale + 0.04 * reticleDist)).vector()
                panel.pose.scaleVector = Vector3(reticleDist.toFloat())
                panel.pose.quaternion = face.quat()
            }
        }
    }

    private fun uprightFacing(offset: Vec): Attitude {
        val dir = offset.unit()
        return Attitude.axisAngle(Vec.UP, atan2(-dir.x, -dir.z)) *
            Attitude.axisAngle(Vec.RIGHT, asin(dir.y.coerceIn(-1.0, 1.0)))
    }

    private fun facingRotation(towardTarget: Vec): Attitude {
        val cross = Vec.FORWARD cross towardTarget
        val dot = (Vec.FORWARD dot towardTarget).coerceIn(-1.0, 1.0)
        return if (cross.length < 1e-8) {
            if (dot < 0.0) Attitude.axisAngle(Vec.UP, PI) else Attitude()
        } else {
            Attitude.axisAngle(cross, acos(dot))
        }
    }
}
