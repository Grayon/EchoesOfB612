package com.b612.echoes.scene

import android.graphics.Bitmap
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.Vec
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.exp

/** The core, convection, arches and spicules are parented to the actual rotating Sun.
 * Only the hollow corona is viewer-aligned. The wind occupies an independent orbit. */
internal class SolarPlasma(private val sun: Entity, sky: Entity) {
    private val limb = sky.node("SolarLimb")
    private val wind = sky.node("SolarWind").apply { enabled = false }
    private lateinit var convection: Entity
    private lateinit var plumes: Entity
    private lateinit var embers: Entity
    private lateinit var stream: Entity

    suspend fun build() {
        // All CPU synthesis and vertex packing stays off the scene thread. Native
        // resources are uploaded once and retained by their owning ModelEntity.
        val maps = withContext(Dispatchers.Default) { OrbitVisuals.SurfaceMaps() }
        val shell = withContext(Dispatchers.Default) {
            val grid = OrbitVisuals.SurfaceSphere()
            MeshModel(
                positions = grid.positions.map { it.vector() },
                triangleIndices = grid.indices,
                uv0 = List(grid.positions.size) {
                    Vector2((it % grid.stride).toFloat() / grid.columns, (it / grid.stride).toFloat() / grid.rows)
                },
            )
        }
        MeshResource.createWithMeshModel(model = shell, name = "SolarShell").use { sphere ->
            surface(sphere, "SolarCore", maps.core, BlendingMode.OPAQUE)
            convection = surface(sphere, "SolarConvection", maps.convection, BlendingMode.ADD)
            convection.pose.scaleVector = Vector3(1.012f)
        }
        val halo = withContext(Dispatchers.Default) { OrbitVisuals.halo().model() }
        glowTexture(128, OrbitVisuals::haloBrightness).use { texture ->
            limb.attach("SolarLimbGlow", halo, texture, rgb(0xff9947, 0.86f))
        }
        glowTexture(96) { u, v ->
            val x = 2.0 * v - 1.0
            val core = 0.62 * exp(-26.0 * x * x) + 0.38 * exp(-4.6 * x * x)
            core * (1.0 - x * x) * (1 - exp(-21 * u)) * (1 - exp(-21 * (1.0 - u)))
        }.use { texture ->
            val arches = withContext(Dispatchers.Default) { OrbitVisuals.prominences().model() }
            sun.attach("Prominences", arches, texture, rgb(0xffe5ae, 1.6f))
            val jets = withContext(Dispatchers.Default) { OrbitVisuals.plumes().model() }
            plumes = sun.attach("SolarPlumes", jets, texture, rgb(0xffad54, 1.15f))
            val innerWind = withContext(Dispatchers.Default) { OrbitVisuals.wind(false).model() }
            embers = wind.attach("SolarWindEmbers", innerWind, texture, rgb(0xffe0a3, 1.34f))
            val outerWind = withContext(Dispatchers.Default) { OrbitVisuals.wind(true).model() }
            stream = wind.attach("SolarWindStream", outerWind, texture, rgb(0xff8244, 0.86f))
        }
    }

    private fun surface(sphere: MeshResource, name: String, pixels: IntArray, blend: BlendingMode): Entity {
        val bitmap = Bitmap.createBitmap(pixels, OrbitVisuals.WIDTH, OrbitVisuals.HEIGHT, Bitmap.Config.ARGB_8888)
        val texture = try { TextureResource.create(bitmap) } finally { bitmap.recycle() }
        texture.use {
            UnlitMaterial.create(blend).use { material ->
                material.setApplyToneMapping(false)
                material.setBaseColor(Color4.WHITE)
                material.setBaseColorTexture(texture)
                if (blend == BlendingMode.ADD) material.setDepthWrite(false)
                return sun.adopt(ModelEntity(sphere, material)).apply {
                    setName(name)
                    disableShadows()
                }
            }
        }
    }

    private fun OrbitVisuals.Strips.model() = MeshModel(
        positions = positions.map { it.vector() },
        triangleIndices = indices,
        uv0 = List(positions.size) { Vector2(u[it / 2], (it % 2).toFloat()) },
    )

    private fun Entity.attach(name: String, model: MeshModel, texture: TextureResource, color: Color4): Entity =
        MeshResource.createWithMeshModel(model = model, name = name).use { mesh ->
            glowMaterial(texture, color).use { material ->
                adopt(ModelEntity(mesh, material)).apply {
                    setName(name)
                    disableShadows()
                }
            }
        }

    fun drawSun(
        time: Double, towardSun: Vec, distance: Double, compressed: Double, size: Double, facing: Attitude,
    ) {
        val cosine = OrbitVisuals.limbCosine(distance)
        val pose = limb.pose
        pose.position = (towardSun * (compressed * cosine * cosine)).vector()
        pose.scaleVector = Vector3((size * cosine).toFloat())
        pose.quaternion = facing.quat()
        convection.pose.quaternion = OrbitVisuals.convection(time).quat()
        plumes.pose.quaternion = OrbitVisuals.spicules(time).quat()
    }

    fun drawWind(time: Double, sunOffset: Vec, stationDistance: Double) {
        val visible = OrbitVisuals.windVisible(stationDistance)
        if (wind.selfEnabled != visible) wind.enabled = visible
        if (!visible) return
        // World metres near SUN-44, including the tilted terrace and the aft berth.
        // No flight-mode or craft-speed gate, so disembarking never restarts the stream.
        wind.pose.position = sunOffset.vector()
        embers.pose.quaternion = OrbitVisuals.windFrame(time, false).quat()
        stream.pose.quaternion = OrbitVisuals.windFrame(time, true).quat()
    }
}
