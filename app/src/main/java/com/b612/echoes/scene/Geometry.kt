package com.b612.echoes.scene

import android.graphics.Bitmap
import android.util.Log
import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.Vec
import com.pico.spatial.core.ecs.DynamicShadowComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ImageBasedLightReceiverComponent
import com.pico.spatial.core.ecs.ModelComponent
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

internal fun Entity.disableShadows() {
    components.set(
        DynamicShadowComponent(
            castsShadowEnabled = false,
            receivesShadowEnabled = false,
            shadowOnlyEnabled = false,
        )
    )
}

/** A released native handle must not prevent other meshes or material slots from loading. */
private inline fun Entity.withMaterialAccess(block: () -> Unit) {
    try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Log.w("B612", "Skipping unavailable material on ${getName()}: ${failure.message}")
    }
}

private fun PhysicallyBasedMaterial.tuneSpecularHighlights(isTerrain: Boolean) {
    setSpecularAntiAliasingVariance(if (isTerrain) 0.24f else 0.08f)
    setSpecularAntiAliasingThreshold(if (isTerrain) 0.18f else 0.10f)
    if (isTerrain && getMetallic() <= 0.12f) setNormalScale(0.78f)
}

/** Tune once at load time and collect the root and all mesh nodes for explicit local IBL binding. */
internal fun Entity.tunePbrMaterials(isTerrain: Boolean): List<Entity> {
    val receivers = mutableListOf<Entity>()
    fun visit(current: Entity) {
        val model = current.components.get<ModelComponent>()
        if (current === this || model != null) receivers += current
        if (model != null) current.withMaterialAccess {
            val materials = model.materials
            for (i in 0 until materials.size) {
                current.withMaterialAccess {
                    (materials[i] as? PhysicallyBasedMaterial)?.tuneSpecularHighlights(isTerrain)
                }
            }
        }
        for (child in current.getChildren()) visit(child)
    }
    visit(this)
    return receivers
}

internal fun Entity.setSpaceIblReceiver(source: Entity?) {
    if (source == null) {
        components.remove(ImageBasedLightReceiverComponent::class.java)
    } else {
        components.set(ImageBasedLightReceiverComponent(source))
    }
}

/**
 * Configure dynamic shadow casting/receiving across a loaded GLB hierarchy, recursively propagating
 * exclusion down entire subtrees of transparent glass/FX nodes (including AssimpLoader primitive
 * child meshes) so they never self-shadow or cause faceted triangle artifacts.
 */
internal fun Entity.configureDynamicShadows(
    casts: Boolean,
    receives: Boolean,
    excludeAllNames: Set<String> = emptySet(),
): List<DynamicShadowComponent> {
    val active = mutableListOf<DynamicShadowComponent>()
    val stack = ArrayDeque<Pair<Entity, Boolean>>()
    stack.addLast(this to false)
    while (stack.isNotEmpty()) {
        val (current, inheritedExcluded) = stack.removeLast()
        val excluded = inheritedExcluded || current.getName() in excludeAllNames
        if (excluded) {
            current.disableShadows()
        } else {
            val component = DynamicShadowComponent(
                castsShadowEnabled = casts,
                receivesShadowEnabled = receives,
                shadowOnlyEnabled = false,
            )
            current.components.set(component)
            active += component
        }
        for (child in current.getChildren()) {
            stack.addLast(child to excluded)
        }
    }
    return active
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
                if (!lit) model.disableShadows()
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
                it.disableShadows()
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
                    it.disableShadows()
                }
            }
        }
    }
}

internal fun Entity.atmosphereHalo(
    name: String,
    hexColor: Int,
    size: Float = 2.48f,
    intensity: Float = 1f,
): Entity {
    val texSize = 256
    val rBase = (((hexColor shr 16) and 0xff) / 255.0).pow(2.2)
    val gBase = (((hexColor shr 8) and 0xff) / 255.0).pow(2.2)
    val bBase = ((hexColor and 0xff) / 255.0).pow(2.2)
    // Planet visual horizon on the billboard plane sits at 1 / (size * 0.5) ~= 0.8065.
    val limb = (2.0 / size.toDouble()).coerceIn(0.68, 0.86)
    val peak = (limb + 0.012).coerceAtMost(0.90)
    // 4x4 Bayer ordered dithering eliminates 8-bit concentric ring banding in dark space.
    val bayer4 = intArrayOf(
        0, 8, 2, 10,
        12, 4, 14, 6,
        3, 11, 1, 9,
        15, 7, 13, 5,
    )
    fun smooth(a: Double, b: Double, x: Double): Double {
        val t = ((x - a) / (b - a)).coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    val pixels = IntArray(texSize * texSize) { idx ->
        val px = idx % texSize
        val py = idx / texSize
        val dx = (px + 0.5) / (texSize * 0.5) - 1.0
        val dy = (py + 0.5) / (texSize * 0.5) - 1.0
        val dist = sqrt(dx * dx + dy * dy)
        if (dist >= 0.996) {
            0
        } else {
            val edgeFade = 1.0 - smooth(0.89, 0.996, dist)
            val linearGlow = if (dist <= peak) {
                // Silky Fresnel-like inner limb scatter rising smoothly to the horizon.
                val rise = smooth(limb - 0.24, peak, dist)
                val inner = rise * rise * (0.28 + 0.72 * rise)
                0.44 * inner
            } else {
                // Continuous Rayleigh + Mie outer atmosphere decay (no piecewise gradient stops).
                val d = dist - peak
                val core = exp(-((d / 0.048).pow(1.65)))
                val skirt = exp(-((d / 0.115).pow(1.45)))
                0.44 * (0.68 * core + 0.32 * skirt)
            } * edgeFade * intensity.toDouble()

            val glow = linearGlow.coerceIn(0.0, 1.0)
            if (glow <= 1e-5) {
                0
            } else {
                // Subtle pale Rayleigh highlight right on the limb peak, pure tint across the skirt.
                val limbCore = (glow / 0.44).coerceIn(0.0, 1.0).pow(1.8) * 0.18
                val dither = (bayer4[(py and 3) * 4 + (px and 3)] / 16.0 - 0.5) / 255.0
                fun encode(channel: Double): Int {
                    val mixed = channel + (1.0 - channel) * limbCore
                    val srgb = (glow * mixed).coerceIn(0.0, 1.0).pow(1.0 / 2.2) + dither
                    return (srgb * 255.0).roundToInt().coerceIn(0, 255)
                }
                val alpha = (glow.pow(1.0 / 2.2) + dither) * 255.0
                val aByte = alpha.roundToInt().coerceIn(0, 255)
                (aByte shl 24) or (encode(rBase) shl 16) or (encode(gBase) shl 8) or encode(bBase)
            }
        }
    }
    val image = Bitmap.createBitmap(pixels, texSize, texSize, Bitmap.Config.ARGB_8888)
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
                    it.disableShadows()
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
                        disableShadows()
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
                    it.disableShadows()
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
            adopt(ModelEntity(mesh, material)).apply {
                setName("Midnight")
                disableShadows()
            }
        }
    }
}
