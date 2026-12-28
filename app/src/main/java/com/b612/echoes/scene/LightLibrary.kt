package com.b612.echoes.scene

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Vector2
import java.io.Closeable
import kotlin.math.exp

/**
 * Short-lived build cache shared by the two scores. The stage's ModelEntities
 * retain native references after construction, just like Entity.fxModel.
 */
internal class LightLibrary : Closeable {
    private val cleanup = SceneCleanup()
    private val meshes = HashMap<String, MeshResource>()
    private val palette = HashMap<Pair<Int, Float>, UnlitMaterial>()
    private val profile by lazy {
        glowTexture(64) { u, _ ->
            val x = 2.0 * u - 1.0
            .78 * exp(-4.8 * x * x) + .22 * (1.0 - x * x)
        }.also { cleanup.onClose(it::close) }
    }
    private var sealed = false
    private var triangles = 0
    private var batches = 0

    fun model(
        parent: Entity, name: String, color: Int, intensity: Float = 1f,
        meshKey: String = name, build: LightMesh.() -> Unit,
    ): Entity {
        check(!sealed)
        val mesh = meshes.getOrPut(meshKey) {
            val data = LightMesh().apply(build)
            require(data.indices.isNotEmpty()) { "Empty mesh: $meshKey" }
            triangles += data.indices.size / 3
            val model = MeshModel(
                positions = data.positions.map { it.vector() },
                triangleIndices = data.indices,
                uv0 = data.brightnessU.map { Vector2(it, .5f) },
            )
            MeshResource.createWithMeshModel(model = model, name = "LightMesh${meshes.size}")
                .also { cleanup.onClose(it::close) }
        }
        val pigment = palette.getOrPut(color to intensity) {
            glowMaterial(profile, rgb(color, intensity)).also { cleanup.onClose(it::close) }
        }
        batches++
        return parent.adopt(ModelEntity(mesh, pigment)).apply {
            setName(name.replace('-', '_'))
            disableShadows()
            enabled = false
        }
    }

    override fun close() {
        if (sealed) return
        sealed = true
        android.util.Log.i("B612", "Resonance library: $batches models, ${meshes.size} unique meshes, " +
            "$triangles unique triangles, ${palette.size} static materials")
        cleanup.close()
        meshes.clear()
        palette.clear()
    }
}
