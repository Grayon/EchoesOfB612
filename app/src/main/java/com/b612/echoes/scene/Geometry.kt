package com.b612.echoes.scene

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.Log
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.Vec
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import java.io.Closeable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal val Entity.pose get() = checkNotNull(components.get<TransformComponent>())
internal fun Vec.vector() = Vector3(x.toFloat(), y.toFloat(), z.toFloat())
internal fun Vector3.vec() = Vec(x.toDouble(), y.toDouble(), z.toDouble())
internal fun Attitude.quat() = Quat(xyz.x.toFloat(), xyz.y.toFloat(), xyz.z.toFloat(), w.toFloat())
internal fun Quat.attitude() = Attitude(Vec(x.toDouble(), y.toDouble(), z.toDouble()), w.toDouble())

/** Record acquisitions immediately. Roll back in reverse order even if an SDK release fails. */
internal class SceneCleanup : Closeable {
    private val actions = ArrayDeque<() -> Unit>()

    fun onClose(action: () -> Unit) { actions.addLast(action) }

    override fun close() {
        var cancellation: CancellationException? = null
        while (actions.isNotEmpty()) {
            try {
                actions.removeLast().invoke()
            } catch (cancelled: CancellationException) {
                cancellation = cancelled
            } catch (failure: Exception) {
                Log.e("B612", "Scene cleanup failed", failure)
            }
        }
        cancellation?.let { throw it }
    }
}

/** A new or detached entity belongs to its parent only after addChild succeeds. */
internal fun Entity.adopt(child: Entity): Entity {
    var attached = false
    try {
        attached = addChild(child)
        check(attached) { "Cannot attach scene entity" }
        return child
    } finally {
        if (!attached) child.destroy(true)
    }
}

/** A native load can finish after its caller was cancelled. Never attach that result. */
internal suspend fun Entity.loadChild(path: String): Entity {
    val child = Entity.loadSuspend(path)
    try {
        currentCoroutineContext().ensureActive()
    } catch (cancelled: CancellationException) {
        child.destroy(true)
        throw cancelled
    }
    return adopt(child)
}

/** Attachment panels are borrowed from SpatialView, never destroyed with scene-owned children. */
internal fun Entity.attachPanel(panel: Entity, cleanup: SceneCleanup) {
    check(addChild(panel)) { "Cannot attach SpatialView panel" }
    cleanup.onClose { panel.removeFromParent() }
}

internal fun Entity.node(name: String, at: Vec = Vec.ZERO) = adopt(Entity()).also {
    it.setName(name)
    it.pose.position = at.vector()
}

internal fun Color4.scaled(intensity: Float, alpha: Float = 1f) =
    Color4(red * intensity, green * intensity, blue * intensity, alpha)

internal fun rgb(hex: Int, intensity: Float = 1f, alpha: Float = 1f): Color4 {
    fun channel(offset: Int) = (((hex shr offset) and 255) / 255f).pow(2.2f) * intensity
    return Color4(channel(16), channel(8), channel(0), alpha)
}

/** ModelEntity retains the native resources after the creator releases its own handles. */
internal fun Entity.model(
    name: String,
    mesh: MeshResource,
    color: Int,
    at: Vec = Vec.ZERO,
    lit: Boolean = false,
    metallic: Float = 0f,
    emissive: Float = 0.28f,
): Entity {
    try {
        val material = if (lit) PhysicallyBasedMaterial.create() else UnlitMaterial.create()
        material.use {
            if (it is PhysicallyBasedMaterial) {
                it.setBaseColor(rgb(color))
                it.setMetallic(metallic)
                it.setRoughness(if (metallic > 0f) 0.34f else 0.78f)
                it.setEmissiveColor(rgb(color, emissive))
            } else if (it is UnlitMaterial) {
                it.setApplyToneMapping(false)
                it.setBaseColor(rgb(color))
            }
            return adopt(ModelEntity(mesh, material)).also { model ->
                model.setName(name)
                model.pose.position = at.vector()
            }
        }
    } finally { mesh.close() }
}

/** Translucent or additive unlit visual mesh (tractor beam, rings, air-anchor tethers, halos). */
internal fun Entity.fxModel(
    name: String,
    mesh: MeshResource,
    color: Int,
    intensity: Float = 1f,
    alpha: Float = 1f,
    blend: BlendingMode = BlendingMode.ADD,
    doubleSided: Boolean = true,
    at: Vec = Vec.ZERO,
): Entity {
    try {
        UnlitMaterial.create(blend).use { material ->
            material.setApplyToneMapping(false)
            material.setBaseColor(rgb(color, intensity, alpha))
            if (blend == BlendingMode.ADD || blend == BlendingMode.TRANSPARENT) {
                material.setDepthWrite(false)
            }
            if (doubleSided) {
                material.setCullingMode(MaterialCullingMode.NONE)
            }
            return adopt(ModelEntity(mesh, material)).also {
                it.setName(name)
                it.pose.position = at.vector()
            }
        }
    } finally { mesh.close() }
}

/** Batch solid shapes with the same finish. Supports flat or smooth per-vertex normals. */
internal class Facets {
    private val vertices = ArrayList<Vector3>()
    private val normals = ArrayList<Vector3>()
    private val indices = ArrayList<Int>()

    fun triangle(a: Vec, b: Vec, c: Vec) {
        val n = ((b - a) cross (c - a)).unit()
        if (n == Vec.ZERO) return
        val normal = n.vector()
        for (point in arrayOf(a, b, c)) {
            indices.add(vertices.size)
            vertices.add(point.vector())
            normals.add(normal)
        }
    }

    fun smoothTriangle(a: Vec, b: Vec, c: Vec, na: Vec = a.unit(), nb: Vec = b.unit(), nc: Vec = c.unit()) {
        indices.add(vertices.size)
        vertices.add(a.vector())
        normals.add(na.vector())
        indices.add(vertices.size)
        vertices.add(b.vector())
        normals.add(nb.vector())
        indices.add(vertices.size)
        vertices.add(c.vector())
        normals.add(nc.vector())
    }

    private fun quad(a: Vec, b: Vec, c: Vec, d: Vec) {
        triangle(a, b, c)
        triangle(a, c, d)
    }

    fun box(center: Vec, size: Vec, rotation: Attitude = Attitude()) {
        val x = rotation.rotate(Vec.RIGHT) * (size.x / 2)
        val y = rotation.rotate(Vec.UP) * (size.y / 2)
        val z = rotation.rotate(Vec.FORWARD) * (-size.z / 2)
        fun face(normal: Vec, u: Vec, v: Vec) {
            val p = center + normal
            quad(p - u - v, p + u - v, p + u + v, p - u + v)
        }
        face(x, y, z)
        face(x * -1.0, z, y)
        face(y, z, x)
        face(y * -1.0, x, z)
        face(z, x, y)
        face(z * -1.0, y, x)
    }

    /** Annulus in the XY plane. */
    fun arc(
        center: Vec,
        radius: Double,
        width: Double,
        depth: Double,
        from: Double = 0.0,
        to: Double = 2 * PI,
        segments: Int = 48,
    ) {
        fun point(i: Int, outer: Int, front: Int): Vec {
            val a = from + (to - from) * i / segments
            val r = radius + width * outer / 2
            return center + Vec(cos(a) * r, sin(a) * r, depth * front / 2)
        }
        for (i in 0 until segments) {
            val a = point(i, -1, 1)
            val b = point(i, 1, 1)
            val c = point(i + 1, 1, 1)
            val d = point(i + 1, -1, 1)
            val e = point(i, -1, -1)
            val f = point(i, 1, -1)
            val g = point(i + 1, 1, -1)
            val h = point(i + 1, -1, -1)
            quad(a, b, c, d)
            quad(h, g, f, e)
            quad(b, f, g, c)
            quad(e, a, d, h)
            if (i == 0) quad(e, f, b, a)
            if (i == segments - 1) quad(d, c, g, h)
        }
    }

    /** Bake rigid copies into one draw mesh, preserving the SDK primitive's winding and normals. */
    fun copiesOf(source: MeshResource, placements: List<Pair<Vec, Attitude>>) {
        val positions = source.getPositions()
        val directions = source.getNormals() ?: return
        val triangles = source.getTriangleIndices()
        if (positions.isEmpty() || positions.size != directions.size || triangles.isEmpty()) return
        fun FloatArray.point(i: Int) = Vec(this[i].toDouble(), this[i + 1].toDouble(), this[i + 2].toDouble())
        for ((origin, rotation) in placements) {
            val base = vertices.size
            for (i in positions.indices step 3) {
                vertices.add((origin + rotation.rotate(positions.point(i))).vector())
                normals.add(rotation.rotate(directions.point(i)).vector())
            }
            for (index in triangles) indices.add(base + index)
        }
    }

    fun isEmpty() = vertices.isEmpty()

    fun mesh(name: String) = MeshResource.createWithMeshModel(
        model = MeshModel(positions = vertices, triangleIndices = indices, normals = normals),
        name = name,
    )
}

internal fun Entity.staticCopies(
    name: String, mesh: MeshResource, color: Int, placements: List<Pair<Vec, Attitude>>,
) {
    mesh.use {
        val facets = Facets().apply { copiesOf(mesh, placements) }
        if (!facets.isEmpty()) {
            model(name, facets.mesh(name), color)
            return
        }
        // Some native primitives have no CPU snapshot. Retain the original geometry on such runtimes.
        Log.w("B612", "No mesh snapshot for $name, sharing primitive instances")
        UnlitMaterial.create().use { material ->
            material.setApplyToneMapping(false)
            material.setBaseColor(rgb(color))
            for ((position, rotation) in placements) {
                val model = adopt(ModelEntity(mesh, material))
                model.setName(name)
                model.pose.position = position.vector()
                model.pose.quaternion = rotation.quat()
            }
        }
    }
}

internal fun Entity.batch(
    name: String,
    color: Int,
    lit: Boolean = false,
    metal: Float = 0f,
    emissive: Float = 0.28f,
    build: Facets.() -> Unit,
) = model(name, Facets().apply(build).mesh(name), color, lit = lit, metallic = metal, emissive = emissive)

internal fun Entity.assetPlane(
    name: String,
    assetPath: String,
    width: Float,
    height: Float,
    blend: BlendingMode = BlendingMode.ADD,
): Entity {
    TextureResource.load(assetPath).use { texture ->
        UnlitMaterial.create(blend).use { material ->
            material.setApplyToneMapping(false)
            material.setBaseColor(Color4.WHITE)
            material.setBaseColorTexture(texture)
            if (blend == BlendingMode.ADD || blend == BlendingMode.TRANSPARENT) {
                material.setDepthWrite(false)
            }
            material.setCullingMode(MaterialCullingMode.NONE)
            MeshResource.createPlane(width, height).use { mesh ->
                return adopt(ModelEntity(mesh, material)).also {
                    it.setName(name)
                }
            }
        }
    }
}

internal fun Entity.atmosphereHalo(name: String, hexColor: Int, size: Float = 2.48f): Entity {
    val image = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
    val r = (hexColor shr 16) and 0xff
    val g = (hexColor shr 8) and 0xff
    val b = hexColor and 0xff
    fun argb(a: Int, scale: Float = 1f) =
        ((a and 0xff) shl 24) or
            (((r * scale).toInt().coerceIn(0, 255)) shl 16) or
            (((g * scale).toInt().coerceIn(0, 255)) shl 8) or
            (b * scale).toInt().coerceIn(0, 255)
    val paint = Paint().apply {
        shader = RadialGradient(
            128f, 128f, 128f,
            intArrayOf(
                argb(0, 0f),
                argb(0, 0f),
                argb(58, 0.72f),
                argb(108, 1.0f),
                argb(38, 0.55f),
                argb(0, 0f),
            ),
            floatArrayOf(0f, 0.72f, 0.80f, 0.85f, 0.93f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    Canvas(image).drawPaint(paint)
    val texture = try { TextureResource.create(image) } finally { image.recycle() }
    texture.use {
        UnlitMaterial.create(BlendingMode.ADD).use { material ->
            material.setApplyToneMapping(false)
            material.setBaseColor(Color4.WHITE)
            material.setBaseColorTexture(texture)
            material.setDepthWrite(false)
            material.setCullingMode(MaterialCullingMode.NONE)
            MeshResource.createPlane(size, size).use { mesh ->
                return adopt(ModelEntity(mesh, material)).also {
                    it.setName(name)
                }
            }
        }
    }
}

/** Build once. Both RGB and alpha reach black at the boundary, including on additive render paths. */
internal fun glowTexture(size: Int, profile: (Double, Double) -> Double): TextureResource {
    val pixels = IntArray(size * size) { i ->
        val u = (i % size).toDouble() / (size - 1)
        val v = (i / size).toDouble() / (size - 1)
        val level = (255.0 * sqrt(profile(u, v).coerceIn(0.0, 1.0))).roundToInt()
        (level shl 24) or (level * 0x010101)
    }
    val bitmap = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    return try { TextureResource.create(bitmap) } finally { bitmap.recycle() }
}

internal fun glowMaterial(texture: TextureResource, color: Color4): UnlitMaterial {
    val material = UnlitMaterial.create(BlendingMode.ADD)
    try {
        return material.apply {
            setApplyToneMapping(false)
            setBaseColor(color)
            setBaseColorTexture(texture)
            setDepthWrite(false)
            setCullingMode(MaterialCullingMode.NONE)
        }
    } catch (failure: Throwable) {
        material.close()
        throw failure
    }
}

/** Each source uses two crossed longitudinal quads. Paired lamps share geometry and a single mask. */
internal fun Entity.volumetricLightShaft(
    length: Float,
    width: Float,
    rotation: Attitude,
    color: Color4,
    sourceOffsetsX: List<Float> = listOf(0f),
) {
    val r = width * 0.5f
    val uv = listOf(Vector2(0f, 0f), Vector2(1f, 0f), Vector2(1f, 1f), Vector2(0f, 1f))
    val shaft = MeshModel(
        positions = listOf(
            Vector3(-r, 0f, 0f), Vector3(r, 0f, 0f), Vector3(r, length, 0f), Vector3(-r, length, 0f),
            Vector3(0f, 0f, -r), Vector3(0f, 0f, r), Vector3(0f, length, r), Vector3(0f, length, -r),
        ),
        triangleIndices = listOf(0, 1, 2, 0, 2, 3, 4, 5, 6, 4, 6, 7),
        uv0 = uv + uv,
    )
    glowTexture(128) { u, distance ->
        val x = 2.0 * u - 1.0
        val across = x / (0.065 + 0.72 * distance)
        val d2 = distance * distance
        val feather = (1.0 - x * x) * (1.0 - d2)
        val taper = (1.0 - exp(-2200.0 * d2)) * exp(-2.1 * distance)
        exp(-2.6 * across * across) * feather * feather * taper
    }.use { texture ->
        glowMaterial(texture, color).use { material ->
            MeshResource.createWithMeshModel(model = shaft, name = "LampShaft").use { mesh ->
                for ((index, x) in sourceOffsetsX.withIndex()) {
                    adopt(ModelEntity(mesh, material)).apply {
                        setName("LampShaft$index")
                        pose.position = Vector3(x, 0f, 0f)
                        pose.quaternion = rotation.quat()
                    }
                }
            }
        }
    }
}

internal fun Entity.lanternHalo(): Entity {
    glowTexture(64) { u, v ->
        val x = 2.0 * u - 1.0
        val y = 2.0 * v - 1.0
        val r2 = x * x + y * y
        exp(-4.0 * r2) * (1.0 - r2).coerceAtLeast(0.0)
    }.use { texture ->
        glowMaterial(texture, rgb(0xffdb91, 0.85f)).use { material ->
            MeshResource.createPlane(0.52f, 0.52f).use { mesh ->
                return adopt(ModelEntity(mesh, material)).also {
                    it.setName("LanternHalo")
                }
            }
        }
    }
}

/** A thin, double-sided ribbon avoids shading the empty area inside each wave. */
internal fun echoArcMesh(): MeshResource {
    val segments = 24
    val positions = ArrayList<Vector3>()
    val uv = ArrayList<Vector2>()
    val indices = ArrayList<Int>()
    for (i in 0..segments) {
        val t = i.toDouble() / segments
        val angle = (t - 0.5) * 1.32
        val radial = Vec(cos(angle), sin(angle), 0.0)
        positions.add((radial * 0.973).vector())
        positions.add((radial * 1.027).vector())
        uv.add(Vector2(t.toFloat(), 0f))
        uv.add(Vector2(t.toFloat(), 1f))
        if (i < segments) {
            val j = i * 2
            indices.addAll(listOf(j, j + 1, j + 3, j, j + 3, j + 2))
        }
    }
    return MeshResource.createWithMeshModel(
        model = MeshModel(positions = positions, triangleIndices = indices, uv0 = uv),
        name = "EchoArc",
    )
}

internal fun Entity.deepSpace() {
    UnlitMaterial.create().use { material ->
        material.setCullingMode(MaterialCullingMode.FRONT)
        material.setApplyToneMapping(false)
        runCatching {
            TextureResource.load("sahara/skybox.jpg").use { texture ->
                material.setBaseColor(Color4.WHITE)
                material.setBaseColorTexture(texture)
            }
        }.onFailure { error ->
            if (error is CancellationException) throw error
            Log.w("B612", "Skybox unavailable, using midnight blue: ${error.message}")
            material.setBaseColor(rgb(0x070d1f))
        }
        MeshResource.createSphere(425f).use { mesh ->
            adopt(ModelEntity(mesh, material)).setName("Midnight")
        }
    }
}
