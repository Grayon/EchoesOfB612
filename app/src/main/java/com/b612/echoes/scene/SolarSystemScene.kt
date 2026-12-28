package com.b612.echoes.scene

import android.graphics.Bitmap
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
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.EnvironmentLightingSettingsComponent
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.ImageBasedLightComponent
import com.pico.spatial.core.ecs.ImageBasedLightSource
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.light.ShadowProjectionType
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.ImageBasedLightingGenerationOption
import com.pico.spatial.core.ecs.resource.ImageBasedLightingSampleQuality
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureColorSpace
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

// Keep hit targets at a fixed depth while matching each planet's apparent size in the sky.
internal const val PLANET_TAP_SHELL_METERS = 16.0

internal fun planetTapEnabled(phase: GamePhase, body: Body, distance: Double, landedBodyId: String?): Boolean =
    body.lockable && (phase == GamePhase.COCKPIT_FLIGHT || phase == GamePhase.LANDED_IDLE) &&
        distance - body.radius > body.radius * 0.65 && body.id != landedBodyId

internal fun planetTapTriggerScale(bodyRadius: Double, distance: Double): Float =
    maxOf(PLANET_TAP_SHELL_METERS * (bodyRadius / distance) * 1.35, 1.35).toFloat()

internal fun planetTapTriggerName(body: Body): String = "PlanetTap_${body.id.replace('-', '_')}"

/**
 * Strictly monotonic soft-log depth compression keeping all solar system bodies, halos,
 * and orbital wake arcs strictly inside the outer starfield shells (< 415 m) while
 * preserving exact 1:1 scale within 300 m and far-to-near depth ordering behind the Sun.
 */
internal fun renderCompressedDistance(distance: Double): Double =
    if (distance <= 300.0) distance
    else 300.0 + 115.0 * (1.0 - exp(-(distance - 300.0) / 650.0))

internal fun wrapSpaceDriftCoord(coord: Double): Double {
    var wrapped = (coord + 18.0) % 36.0
    if (wrapped < 0.0) wrapped += 36.0
    return wrapped - 18.0
}

internal fun wrapStereoPinpointCoord(coord: Double): Double {
    if (!coord.isFinite()) return 0.0
    // Reduce first so adding half a cell cannot round a point just inside +42 across the seam.
    val remainder = coord % 84.0
    return when {
        remainder < -42.0 -> remainder + 84.0
        remainder >= 42.0 -> remainder - 84.0
        else -> remainder
    }
}

private fun smoothStep(edge0: Double, edge1: Double, x: Double): Double {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)
}

private const val DOME_PEAK_ALPHA = 0.34
private const val DOME_TEXTURE_SIZE = 128

/** The sphere's V coordinate runs from local zenith (0) through the horizon (0.5) to nadir (1). */
internal fun atmosphereDomeTextureAlpha(v: Double): Double = when {
    v <= 0.36 || v >= 0.62 -> 0.0
    v <= 0.49 -> DOME_PEAK_ALPHA * smoothStep(0.36, 0.49, v)
    else -> DOME_PEAK_ALPHA * (1.0 - smoothStep(0.49, 0.62, v))
}

internal fun atmosphereDomePixels(): IntArray {
    val bayer4 = intArrayOf(
        0, 8, 2, 10,
        12, 4, 14, 6,
        3, 11, 1, 9,
        15, 7, 13, 5,
    )
    val maxByte = (DOME_PEAK_ALPHA * 255.0).toInt()
    return IntArray(DOME_TEXTURE_SIZE * DOME_TEXTURE_SIZE) { index ->
        val py = index / DOME_TEXTURE_SIZE
        val alpha = atmosphereDomeTextureAlpha((py + 0.5) / DOME_TEXTURE_SIZE)
        if (alpha <= 0.0) return@IntArray 0
        val px = index % DOME_TEXTURE_SIZE
        val dither = (bayer4[(py and 3) * 4 + (px and 3)] / 16.0 - 0.5) / 255.0
        val aByte = ((alpha + dither) * 255.0).roundToInt().coerceIn(0, maxByte)
        // White leaves the regional material tint intact. Keep transparent texels completely clear.
        if (aByte == 0) 0 else (aByte shl 24) or 0xffffff
    }
}

internal fun effectiveAtmosphereAlpha(
    phase: GamePhase,
    profile: SpaceLightingProfile,
    nearestNonSunSurfaceDist: Double,
): Float {
    if (phase != GamePhase.COCKPIT_FLIGHT) return profile.atmosphereAlpha
    val proximity = 1.0 - smoothStep(4.0, 14.0, nearestNonSunSurfaceDist)
    val surface = smoothStep(0.85f.toDouble(), 0.98f.toDouble(), profile.surfaceWeight.toDouble())
    return (profile.atmosphereAlpha * proximity * surface).toFloat()
}

internal data class StarShellSpec(
    val radius: Double,
    val tint: Int,
    val count: Int,
    val minR: Double,
    val maxR: Double,
    val parallaxFactor: Double,
    val maxShift: Double,
)

internal data class StarShellGeometry(
    val positions: List<Vec>,
    val normals: List<Vec>,
    val indices: List<Int>,
) {
    val starCount get() = positions.size / 6
}

internal object PinpointStarfield {
    // Even at maximum shift the shells stay disjoint between the planet ceiling and Midnight.
    val SHELLS = listOf(
        StarShellSpec(419.0, 0xfff0d4, 160, 0.17, 0.21, 0.018, 2.4),
        StarShellSpec(425.0, 0xe8f2ff, 300, 0.14, 0.19, 0.011, 2.0),
        StarShellSpec(431.0, 0xb9d1f5, 440, 0.105, 0.165, 0.005, 1.4),
        StarShellSpec(437.0, 0x7c97c7, 520, 0.080, 0.125, 0.0, 0.0),
    )

    fun shellParallaxOffset(eyePos: Vec, spec: StarShellSpec): Vec {
        if (spec.parallaxFactor == 0.0 || spec.maxShift <= 0.0) return Vec.ZERO
        val raw = eyePos * -spec.parallaxFactor
        val len = raw.length
        return if (len < 1e-6) Vec.ZERO else raw * (spec.maxShift * tanh(len / spec.maxShift) / len)
    }

    fun generate(): List<StarShellGeometry> {
        val rng = Random(61215)
        fun randomUnit(): Vec {
            val azimuth = rng.nextDouble() * 2.0 * PI
            val y = rng.nextDouble(-1.0, 1.0)
            val horizontal = sqrt(1.0 - y * y)
            return Vec(horizontal * cos(azimuth), y, horizontal * sin(azimuth))
        }

        // Share the same loose groups and soft voids across depths, with no preferred sky plane.
        val groups = List(10) { randomUnit() to rng.nextDouble(0.16, 0.29) }
        val voids = List(5) { randomUnit() }
        val voidEdge = cos(0.30)
        fun nextDirection(): Vec {
            while (true) {
                val dir = if (rng.nextDouble() < 0.18) {
                    val (center, spread) = groups.random(rng)
                    (center + randomUnit() * (spread * sqrt(rng.nextDouble()))).unit()
                } else randomUnit()
                val alignment = voids.maxOf { it dot dir }
                if (rng.nextDouble() >= 0.85 * smoothStep(voidEdge, 1.0, alignment)) return dir
            }
        }

        return SHELLS.map { spec ->
            val positions = ArrayList<Vec>(spec.count * 6)
            val normals = ArrayList<Vec>(spec.count * 6)
            val indices = ArrayList<Int>(spec.count * 12)
            repeat(spec.count) {
                val dir = nextDirection()
                val center = dir * spec.radius
                val r = rng.nextDouble(spec.minR, spec.maxR)
                val ref = if (abs(dir.y) < 0.92) Vec.UP else Vec.RIGHT
                val u = (dir cross ref).unit() * r
                val v = u cross dir
                // u × (u × dir) = -r² dir, so the entire fan faces the viewer with back-face culling.
                val inward = dir * -1.0
                val base = positions.size
                repeat(6) { k ->
                    val angle = k * PI / 3.0
                    positions.add(center + u * cos(angle) + v * sin(angle))
                    normals.add(inward)
                }
                for (k in 1..4) {
                    indices.add(base)
                    indices.add(base + k)
                    indices.add(base + k + 1)
                }
            }
            StarShellGeometry(positions, normals, indices)
        }
    }
}

/** Pure-Kotlin, JVM-testable sRGB channels in `[0, 1]`, matching [Color4] before SDK linearization. */
internal data class RgbColor(val r: Float, val g: Float, val b: Float) {
    fun lerp(other: RgbColor, t: Float): RgbColor {
        if (t <= 0f) return this
        if (t >= 1f) return other
        return RgbColor(r + (other.r - r) * t, g + (other.g - g) * t, b + (other.b - b) * t)
    }

    fun maxDelta(other: RgbColor): Float =
        maxOf(abs(r - other.r), abs(g - other.g), abs(b - other.b))

    companion object {
        fun fromHex(hex: Int): RgbColor {
            fun channel(offset: Int) = ((hex shr offset) and 255) / 255f
            return RgbColor(channel(16), channel(8), channel(0))
        }
    }
}

internal fun RgbColor.toColor4(intensity: Float = 1f, alpha: Float = 1f) =
    Color4(r * intensity, g * intensity, b * intensity, alpha)

internal fun RgbColor.toLinearColor4(intensity: Float = 1f, alpha: Float = 1f) =
    Color4(r.pow(2.2f) * intensity, g.pow(2.2f) * intensity, b.pow(2.2f) * intensity, alpha)

internal data class LandmarkLightSample(
    val bodyId: String,
    val worldPosition: Vec,
    val color: RgbColor,
    val intensity: Float,
    val attenuationRadius: Float,
)

internal data class SpaceLightingProfile(
    val keyColor: RgbColor,
    val keyIntensity: Float,
    val rimColor: RgbColor,
    val rimIntensity: Float,
    val fillColor: RgbColor,
    val fillIntensity: Float,
    val fillBounceWeight: Float,
    val fillBounceDirection: Vec?,
    val targetIblScale: Float,
    val spaceIblExponent: Float,
    val useSpaceIbl: Boolean,
    val solarProximity: Float,
    val eclipseFactor: Float,
    val nearestPlanetId: String?,
    val landmarkLight: LandmarkLightSample?,
    val solarElevation: Float = 1f,
    val daylightFactor: Float = 1f,
    val twilightFactor: Float = 0f,
    val nightFactor: Float = 0f,
    val surfaceWeight: Float = 0f,
    val atmosphereColor: RgbColor = RgbColor(0f, 0f, 0f),
    val atmosphereAlpha: Float = 0f,
) {
    fun envIblScale(spaceIblAvailable: Boolean): Float =
        if (useSpaceIbl && !spaceIblAvailable) SpaceLighting.IBL_VR_FALLBACK else targetIblScale
}

internal data class CockpitLightingProfile(
    val cabinColor: RgbColor,
    val cabinIntensity: Float,
    val consoleColor: RgbColor,
    val consoleIntensity: Float,
    val headlightColor: RgbColor,
    val headlightIntensity: Float,
)

/**
 * Pure-Kotlin regional lighting curves for filmic deep-space key/rim contrast, solar proximity glow,
 * B-613 eclipse umbra dimming, per-world surface bounce fill, proximity-gated landmark point lights,
 * VR/MR IBL scaling, and dynamic cockpit gauge illumination.
 */
internal object SpaceLighting {
    // The finale moves this shadowless accent in and out of range. Its colour
    // and luminous power stay fixed even at the peak of the score.
    val FINALE_RIM_COLOR = RgbColor.fromHex(0xffb65a)
    const val FINALE_RIM_INTENSITY = 86f
    const val FINALE_RIM_RADIUS = 2.8f

    // Warm-white sunlight shifts toward amber near the Sun, fiery orange at twilight, and cools in eclipse.
    val KEY_DEFAULT_COLOR = RgbColor.fromHex(0xfff4e6)
    const val KEY_DEFAULT_INTENSITY = 4200f
    val KEY_SOLAR_COLOR = RgbColor.fromHex(0xffe0b8)
    const val KEY_SOLAR_INTENSITY = 5800f
    val KEY_TWILIGHT_COLOR = RgbColor.fromHex(0xff9148)
    const val KEY_TWILIGHT_ATTENUATION = 0.78f
    val KEY_ECLIPSE_COLOR = RgbColor.fromHex(0x8aa2cf)
    const val KEY_ECLIPSE_INTENSITY = 450f

    val RIM_DEFAULT_COLOR = RgbColor.fromHex(0x8caee8)
    const val RIM_DEFAULT_INTENSITY = 680f
    val RIM_SOLAR_COLOR = RgbColor.fromHex(0x6d7fd6)
    const val RIM_SOLAR_INTENSITY = 520f
    val RIM_ECLIPSE_COLOR = RgbColor.fromHex(0x3b60b4)
    const val RIM_ECLIPSE_INTENSITY = 360f
    val RIM_NIGHT_COLOR = RgbColor.fromHex(0x587ec4)
    const val RIM_NIGHT_INTENSITY = 380f

    val FILL_DEFAULT_COLOR = RgbColor.fromHex(0x9cb0d4)
    const val FILL_DEFAULT_INTENSITY = 320f
    val FILL_NIGHT_COLOR = RgbColor.fromHex(0x6e94d8)
    const val FILL_NIGHT_INTENSITY = 680f

    const val IBL_VR_ENV_SCALE = 0.0f
    const val IBL_VR_FALLBACK = 0.22f
    const val IBL_MR_PASSTHROUGH = 1.0f
    const val SPACE_IBL_EXPONENT_DEFAULT = 8.2f
    const val SPACE_IBL_EXPONENT_SOLAR = 8.5f
    const val SPACE_IBL_EXPONENT_ECLIPSE = 7.4f
    const val SPACE_IBL_EXPONENT_NIGHT = 7.8f
    const val IBL_TRANSITION_TAU = 0.22

    const val LANDMARK_NIGHT_BOOST = 0.85f

    val SOLAR_PROXIMITY_NEAR: Double get() = Solar.sun.radius + 25.0
    val SOLAR_PROXIMITY_FAR: Double get() = Solar.sun.radius + 140.0

    const val LANDMARK_LIGHT_FADE_START = 18.0
    const val LANDMARK_LIGHT_MAX_RANGE = 30.0
    const val STATION_LIGHT_FADE_START = 36.0
    const val STATION_LIGHT_MAX_RANGE = 46.0

    val PIER_LAMP_COLOR = RgbColor.fromHex(0xffe2be)
    const val PIER_LAMP_INTENSITY = 4600f
    const val PIER_LAMP_RADIUS = 9.0f
    const val PIER_LAMP_INNER_ANGLE = 28f
    const val PIER_LAMP_OUTER_ANGLE = 58f
    val BEAM_LIGHT_COLOR = RgbColor.fromHex(0xffd28c)
    const val BEAM_LIGHT_INTENSITY = 650f
    const val BEAM_LIGHT_RADIUS = 4.2f

    val CABIN_BASE_COLOR = RgbColor.fromHex(0xffd29e)
    const val CABIN_BASE_INTENSITY = 320f
    val CONSOLE_BASE_COLOR = RgbColor.fromHex(0xffe5c2)
    const val CONSOLE_BASE_INTENSITY = 155f
    val HEADLIGHT_COLOR = RgbColor.fromHex(0xfff8ec)
    const val HEADLIGHT_BASE_INTENSITY = 420_000f
    const val HEADLIGHT_ECLIPSE_INTENSITY = 820_000f

    private val CONSOLE_SOLAR_TINT = RgbColor.fromHex(0xffb454)
    private val CONSOLE_ICE_TINT = RgbColor.fromHex(0x8ef2ff)
    private val CONSOLE_RETRO_TINT = RgbColor.fromHex(0xff8042)
    private val CONSOLE_AMBER_TINT = RgbColor.fromHex(0xffc85a)
    private val CABIN_SOLAR_TINT = RgbColor.fromHex(0xffa852)
    private val CABIN_BEAM_TINT = RgbColor.fromHex(0xffc864)

    val HOME_COMPASS_ANCHOR = Vec(2.10 / Solar.home.radius, 1.0 + 2.20 / Solar.home.radius, -0.35 / Solar.home.radius)
    val TWILIGHT_LAMP_ANCHOR = Vec(-0.02, 1.232, 0.06)
    val ROSE_DOME_ANCHOR = Vec(0.0, 1.078, 0.0)
    val RING_SCALE_ANCHOR = Vec(-0.058, 1.055, -0.029)
    val WELL_CURB_ANCHOR = Vec(-0.183, 0.967, 0.104)
    val RIDGE_OBSERVATORY_ANCHOR = Vec(-0.160, 1.005, 0.051)
    val SHADOW_CAMP_ANCHOR = Vec(0.062, 0.832, 0.026)
    val STATION_DECK_ANCHOR = Vec(0.02, 0.72, -0.78)

    private data class BounceSpec(val color: RgbColor, val intensity: Float)
    internal data class AtmosphereSpec(
        val dayColor: RgbColor,
        val twilightColor: RgbColor,
        val dayAlpha: Float,
        val twilightAlpha: Float,
    )
    private data class LandmarkSpec(
        val body: Body,
        val anchor: Vec,
        val color: RgbColor,
        val peakIntensity: Float,
        val radius: Float,
        val fadeStart: Double = LANDMARK_LIGHT_FADE_START,
        val maxRange: Double = LANDMARK_LIGHT_MAX_RANGE,
    )

    private val planetBounce = mapOf(
        Solar.home.id to BounceSpec(RgbColor.fromHex(0xf0d6b4), 460f),      // Sahara warm sand
        Solar.rose.id to BounceSpec(RgbColor.fromHex(0xc9a086), 340f),      // Rose warm dry terracotta clay
        Solar.twilight.id to BounceSpec(RgbColor.fromHex(0xa89ad8), 340f),  // Twilight dusk violet
        Solar.ring.id to BounceSpec(RgbColor.fromHex(0xdcc59b), 350f),      // Ring antique brass
        Solar.well.id to BounceSpec(RgbColor.fromHex(0xebd8a4), 360f),      // Well golden wheat
        Solar.ridge.id to BounceSpec(RgbColor.fromHex(0x9ed4f5), 380f),     // Ridge glacial ice-blue
        Solar.station.id to BounceSpec(RgbColor.fromHex(0xffcf94), 520f),   // Station solar amber
        Solar.shadow.id to BounceSpec(RgbColor.fromHex(0x556894), 160f),    // B-613 faint eclipse slate
    )

    val planetAtmosphere = mapOf(
        Solar.home.id to AtmosphereSpec(
            dayColor = RgbColor.fromHex(0x4d82b8),
            twilightColor = RgbColor.fromHex(0xd9733a),
            dayAlpha = 0.38f,
            twilightAlpha = 0.52f,
        ),
        Solar.rose.id to AtmosphereSpec(
            dayColor = RgbColor.fromHex(0x6b6078),
            twilightColor = RgbColor.fromHex(0xc96c4c),
            dayAlpha = 0.36f,
            twilightAlpha = 0.50f,
        ),
        Solar.twilight.id to AtmosphereSpec(
            dayColor = RgbColor.fromHex(0x4e3c82),
            twilightColor = RgbColor.fromHex(0x9b5478),
            dayAlpha = 0.40f,
            twilightAlpha = 0.52f,
        ),
        Solar.ring.id to AtmosphereSpec(
            dayColor = RgbColor.fromHex(0x647892),
            twilightColor = RgbColor.fromHex(0xc97e46),
            dayAlpha = 0.36f,
            twilightAlpha = 0.48f,
        ),
        Solar.well.id to AtmosphereSpec(
            dayColor = RgbColor.fromHex(0x5e88a8),
            twilightColor = RgbColor.fromHex(0xd98742),
            dayAlpha = 0.38f,
            twilightAlpha = 0.52f,
        ),
        Solar.ridge.id to AtmosphereSpec(
            dayColor = RgbColor.fromHex(0x5a96c4),
            twilightColor = RgbColor.fromHex(0xbc6c7e),
            dayAlpha = 0.40f,
            twilightAlpha = 0.52f,
        ),
    )

    private val landmarkSpecs = listOf(
        LandmarkSpec(Solar.home, HOME_COMPASS_ANCHOR, RgbColor.fromHex(0xffcf86), 1800f, 18f),
        LandmarkSpec(Solar.twilight, TWILIGHT_LAMP_ANCHOR, RgbColor.fromHex(0xffbe68), 2400f, 16f),
        LandmarkSpec(Solar.rose, ROSE_DOME_ANCHOR, RgbColor.fromHex(0xfff0dc), 2400f, 24f),
        LandmarkSpec(Solar.ring, RING_SCALE_ANCHOR, RgbColor.fromHex(0xffd896), 1800f, 18f),
        LandmarkSpec(Solar.well, WELL_CURB_ANCHOR, RgbColor.fromHex(0xffe19c), 1600f, 18f),
        LandmarkSpec(Solar.ridge, RIDGE_OBSERVATORY_ANCHOR, RgbColor.fromHex(0x9ad8ff), 1900f, 20f),
        LandmarkSpec(Solar.shadow, SHADOW_CAMP_ANCHOR, RgbColor.fromHex(0xffc472), 1600f, 16f),
        LandmarkSpec(
            Solar.station,
            STATION_DECK_ANCHOR,
            RgbColor.fromHex(0xffd8a4),
            120_000f,
            28f,
            fadeStart = STATION_LIGHT_FADE_START,
            maxRange = STATION_LIGHT_MAX_RANGE,
        ),
    )

    val DEFAULT = SpaceLightingProfile(
        keyColor = KEY_DEFAULT_COLOR,
        keyIntensity = KEY_DEFAULT_INTENSITY,
        rimColor = RIM_DEFAULT_COLOR,
        rimIntensity = RIM_DEFAULT_INTENSITY,
        fillColor = FILL_DEFAULT_COLOR,
        fillIntensity = FILL_DEFAULT_INTENSITY,
        fillBounceWeight = 0f,
        fillBounceDirection = null,
        targetIblScale = IBL_VR_ENV_SCALE,
        spaceIblExponent = SPACE_IBL_EXPONENT_DEFAULT,
        useSpaceIbl = true,
        solarProximity = 0f,
        eclipseFactor = 0f,
        nearestPlanetId = null,
        landmarkLight = null,
        solarElevation = 1f,
        daylightFactor = 1f,
        twilightFactor = 0f,
        nightFactor = 0f,
        surfaceWeight = 0f,
        atmosphereColor = RgbColor(0f, 0f, 0f),
        atmosphereAlpha = 0f,
    )

    fun bounceColorFor(bodyId: String): RgbColor = planetBounce[bodyId]?.color ?: FILL_DEFAULT_COLOR

    fun targetIblScale(mixedReality: Boolean): Float =
        if (mixedReality) IBL_MR_PASSTHROUGH else IBL_VR_ENV_SCALE

    fun targetIblScale(state: GameState): Float = targetIblScale(state.settings.mixedReality)

    fun targetSpaceIblExponent(
        solarProximity: Float,
        eclipseFactor: Float,
        nightFactor: Float = 0f,
    ): Float {
        val sunlit = lerp(SPACE_IBL_EXPONENT_DEFAULT, SPACE_IBL_EXPONENT_SOLAR, solarProximity)
        val space = lerp(sunlit, SPACE_IBL_EXPONENT_ECLIPSE, eclipseFactor)
        return lerp(space, SPACE_IBL_EXPONENT_NIGHT, nightFactor)
    }

    fun stepIblScale(current: Float, target: Float, dt: Double): Float =
        stepIbl(current, target, dt).coerceAtLeast(0f)

    fun stepSpaceIblExponent(current: Float, target: Float, dt: Double): Float =
        stepIbl(current, target, dt)

    private fun stepIbl(current: Float, target: Float, dt: Double): Float {
        if (current == target || !dt.isFinite() || dt <= 0.0 || !current.isFinite()) return target
        val next = current + (target - current) * (1.0 - exp(-dt / IBL_TRANSITION_TAU)).toFloat()
        return if (abs(next - target) <= 0.004f) target else next
    }

    /** A moving target can snap every frame. Only flush a sub-threshold change once it stops. */
    class IblWriteGate(initial: Float = Float.NaN) {
        private var lastApplied = initial
        private var lastTarget = initial

        fun shouldWrite(next: Float, target: Float, dt: Double): Boolean {
            val settled = next == target && (target == lastTarget || dt <= 0.0)
            lastTarget = target
            if (next == lastApplied || (!settled && abs(next - lastApplied) < 0.01f)) return false
            lastApplied = next
            return true
        }
    }

    fun shouldRotateSpaceIbl(previous: Vec?, towardSun: Vec): Boolean =
        towardSun != Vec.ZERO && (previous == null || (previous dot towardSun) < 0.9999)

    /**
     * Downward moonlit sky-fill ray (~32° off local zenith) given outward surface normal [outward].
     * PICO [DirectionalLightComponent] emits along local `-Z`, so pointing the ray downward along
     * [skyFillDirection] yields `N · (-L) = +0.85` instead of shining upward from underground.
     */
    fun skyFillDirection(outward: Vec): Vec {
        val n = outward.unit()
        if (n == Vec.ZERO) return Vec.UP * -1.0
        val ref = if (abs(n.y) < 0.9) Vec.UP else Vec.RIGHT
        val tangent = (ref cross n).unit()
        return (n * -0.85 + tangent * 0.526).unit()
    }

    fun evaluate(state: GameState): SpaceLightingProfile {
        val eyePos = state.eyeWorldPosition
        var sunCenter = Vec.ZERO
        var ridgeCenter: Vec? = null
        var shadowCenter: Vec? = null
        var nearestOrbit: com.b612.echoes.model.OrbitState? = null
        var nearestSurfaceDist = Double.POSITIVE_INFINITY
        var bestLandmark: LandmarkLightSample? = null
        var bestLandmarkDist = Double.POSITIVE_INFINITY

        for (index in state.bodies.indices) {
            val orbit = state.bodies[index]
            val body = orbit.body
            when (body) {
                Solar.sun -> {
                    sunCenter = orbit.center
                    continue
                }
                Solar.ridge -> ridgeCenter = orbit.center
                Solar.shadow -> shadowCenter = orbit.center
            }
            val distToCenter = (eyePos - orbit.center).length
            val surfaceDist = distToCenter - body.radius
            if (surfaceDist < nearestSurfaceDist) {
                nearestSurfaceDist = surfaceDist
                nearestOrbit = orbit
            }

            // Proximity-gated local point light: only evaluate rotation when within coarse range.
            if (distToCenter < body.radius + STATION_LIGHT_MAX_RANGE + 18.0) {
                for (spec in landmarkSpecs) {
                    if (spec.body != body) continue
                    val worldPos = orbit.center +
                        SurfaceGeometry.rotation(body, state.time).rotate(spec.anchor * body.radius)
                    val dist = (worldPos - eyePos).length
                    if (dist < spec.maxRange && dist < bestLandmarkDist) {
                        val fade = (1.0 - smoothStep(spec.fadeStart, spec.maxRange, dist)).toFloat()
                        if (fade > 0.01f) {
                            bestLandmarkDist = dist
                            bestLandmark = LandmarkLightSample(
                                bodyId = body.id,
                                worldPosition = worldPos,
                                color = spec.color,
                                intensity = spec.peakIntensity * fade,
                                attenuationRadius = spec.radius,
                            )
                        }
                    }
                }
            }
        }

        // 1. Solar proximity glow (scales dynamically with Solar.sun.radius).
        val sunDist = (eyePos - sunCenter).length
        val solarProximity = (1.0 - smoothStep(SOLAR_PROXIMITY_NEAR, SOLAR_PROXIMITY_FAR, sunDist)).toFloat()

        // 2. B-613 Shadow Eclipse Umbra: behind Ridge's anti-solar shadow cone or approaching B-613.
        val umbraGap = (Solar.shadow.orbit - Solar.ridge.orbit).coerceAtLeast(Solar.ridge.radius * 2.2)
        val umbraTailStart = umbraGap + Solar.shadow.radius * 2.5 + 80.0
        val umbraTailEnd = umbraTailStart + 80.0
        var umbra = 0.0
        if (ridgeCenter != null) {
            val sunToRidge = ridgeCenter - sunCenter
            if (sunToRidge.length > 1e-3) {
                val axis = sunToRidge.unit()
                val rel = eyePos - ridgeCenter
                val axial = rel dot axis
                if (axial > 0.0 && axial < umbraTailEnd) {
                    val perp = (rel - axis * axial).length
                    val behind = smoothStep(0.0, Solar.ridge.radius * 0.85, axial)
                    val tail = 1.0 - smoothStep(umbraTailStart, umbraTailEnd, axial)
                    val radial = 1.0 - smoothStep(Solar.ridge.radius * 0.72, Solar.ridge.radius * 1.45, perp)
                    umbra = behind * tail * radial
                }
            }
        }
        val shadowNear = if (shadowCenter != null) {
            val shadowSurface = (eyePos - shadowCenter).length - Solar.shadow.radius
            val fadeStart = maxOf(38.0, Solar.shadow.radius * 2.0)
            val fadeEnd = maxOf(88.0, Solar.shadow.radius * 4.0)
            1.0 - smoothStep(fadeStart, fadeEnd, shadowSurface)
        } else 0.0
        val eclipseFactor = maxOf(umbra, shadowNear).coerceIn(0.0, 1.0).toFloat()

        // 3. True Planetary Day / Sunset / Night evaluation.
        val nearest = nearestOrbit
        val hasDayNight = nearest != null && nearest.body != Solar.station && nearest.body != Solar.shadow
        var solarElevation = 1f
        var surfaceWeight = 0f
        var daylightFactor = 1f
        var twilightFactor = 0f
        var nightFactor = 0f
        var atmosphereColor = RgbColor(0f, 0f, 0f)
        var atmosphereAlpha = 0f
        if (hasDayNight) {
            val planet = nearest!!
            val outwardNormal = (eyePos - planet.center).unit()
            val towardSun = (sunCenter - eyePos).unit()
            val rawElevation = (outwardNormal dot towardSun).coerceIn(-1.0, 1.0)
            solarElevation = rawElevation.toFloat()
            val weightD = if (state.landedBodyId == planet.body.id) {
                1.0
            } else {
                1.0 - smoothStep(planet.body.radius * 0.35, planet.body.radius * 1.4, nearestSurfaceDist)
            }
            surfaceWeight = weightD.toFloat().coerceIn(0f, 1f)
            if (surfaceWeight > 0f) {
                val horizonDay = smoothStep(-0.14, 0.24, rawElevation).toFloat()
                daylightFactor = lerp(1f, horizonDay, surfaceWeight).coerceIn(0f, 1f)
                twilightFactor = (weightD *
                    smoothStep(-0.18, 0.03, rawElevation) *
                    (1.0 - smoothStep(0.06, 0.36, rawElevation))).toFloat().coerceIn(0f, 1f)
                nightFactor = (1f - daylightFactor).coerceIn(0f, 1f)

                val atmoSpec = planetAtmosphere[planet.body.id]
                if (atmoSpec != null) {
                    val dayPart = surfaceWeight * daylightFactor * (1f - twilightFactor) * atmoSpec.dayAlpha
                    val twilightPart = twilightFactor * atmoSpec.twilightAlpha
                    val rawAlpha = dayPart + twilightPart
                    atmosphereAlpha = (rawAlpha * (1f - eclipseFactor)).coerceIn(0f, 1f)
                    val colorMix = if (rawAlpha > 1e-4f) (twilightPart / rawAlpha).coerceIn(0f, 1f) else 0f
                    atmosphereColor = atmoSpec.dayColor.lerp(atmoSpec.twilightColor, colorMix)
                }
            }
        }

        // 4. Filmic key & cosmic rim composition with real twilight warmth and horizon night extinction.
        val baseKeyColor = KEY_DEFAULT_COLOR
            .lerp(KEY_SOLAR_COLOR, solarProximity)
            .lerp(KEY_ECLIPSE_COLOR, eclipseFactor)
        val baseKeyIntensity = lerp(
            lerp(KEY_DEFAULT_INTENSITY, KEY_SOLAR_INTENSITY, solarProximity),
            KEY_ECLIPSE_INTENSITY,
            eclipseFactor,
        )
        val keyColor = baseKeyColor.lerp(KEY_TWILIGHT_COLOR, twilightFactor * (1f - eclipseFactor))
        val keyIntensity = baseKeyIntensity * lerp(1f, KEY_TWILIGHT_ATTENUATION, twilightFactor) * daylightFactor

        val baseRimColor = RIM_DEFAULT_COLOR
            .lerp(RIM_SOLAR_COLOR, solarProximity)
            .lerp(RIM_ECLIPSE_COLOR, eclipseFactor)
        val baseRimIntensity = lerp(
            lerp(RIM_DEFAULT_INTENSITY, RIM_SOLAR_INTENSITY, solarProximity),
            RIM_ECLIPSE_INTENSITY,
            eclipseFactor,
        )
        val rimColor = baseRimColor.lerp(RIM_NIGHT_COLOR, nightFactor)
        val rimIntensity = lerp(baseRimIntensity, RIM_NIGHT_INTENSITY, nightFactor)

        // 5. Planetary surface bounce fill (warm sunlit bounce by day, subtle indigo starlight at night).
        var bounceWeight = 0f
        var bounceDir: Vec? = null
        var fillColor = FILL_DEFAULT_COLOR
        var fillIntensity = FILL_DEFAULT_INTENSITY
        if (nearest != null) {
            val body = nearest.body
            val reach = if (body.soi > body.radius) {
                (body.soi - body.radius).coerceIn(maxOf(38.0, body.radius * 1.1), maxOf(85.0, body.radius * 1.8))
            } else 45.0
            bounceWeight = if (state.landedBodyId == body.id) {
                1f
            } else {
                (1.0 - smoothStep(6.0, reach, nearestSurfaceDist)).toFloat()
            }
            if (bounceWeight > 0.001f) {
                val spec = planetBounce[body.id]
                if (spec != null) {
                    fillColor = FILL_DEFAULT_COLOR.lerp(spec.color, bounceWeight)
                    fillIntensity = lerp(FILL_DEFAULT_INTENSITY, spec.intensity, bounceWeight)
                }
                val outward = eyePos - nearest.center
                if (outward.length > 1e-4) bounceDir = outward.unit()
            }
        }
        if (eclipseFactor > 0f && nearest?.body != Solar.shadow) {
            fillIntensity *= lerp(1f, 0.55f, eclipseFactor)
        }
        if (twilightFactor > 0f && eclipseFactor < 1f) {
            fillColor = fillColor.lerp(KEY_TWILIGHT_COLOR, 0.22f * twilightFactor * (1f - eclipseFactor))
        }
        if (nightFactor > 0f) {
            fillColor = fillColor.lerp(FILL_NIGHT_COLOR, nightFactor)
            fillIntensity = lerp(fillIntensity, FILL_NIGHT_INTENSITY, nightFactor)
        }

        // 6. Planetary landmark point lights come alive at dusk & night.
        val landmark = bestLandmark?.let { sample ->
            if (sample.bodyId != Solar.station.id && nightFactor > 0f) {
                sample.copy(intensity = sample.intensity * (1f + LANDMARK_NIGHT_BOOST * nightFactor))
            } else {
                sample
            }
        }

        return SpaceLightingProfile(
            keyColor = keyColor,
            keyIntensity = keyIntensity,
            rimColor = rimColor,
            rimIntensity = rimIntensity,
            fillColor = fillColor,
            fillIntensity = fillIntensity,
            fillBounceWeight = bounceWeight,
            fillBounceDirection = bounceDir,
            targetIblScale = targetIblScale(state),
            spaceIblExponent = targetSpaceIblExponent(solarProximity, eclipseFactor, nightFactor),
            useSpaceIbl = !state.settings.mixedReality,
            solarProximity = solarProximity,
            eclipseFactor = eclipseFactor,
            nearestPlanetId = nearest?.body?.id?.takeIf { bounceWeight > 0.01f },
            landmarkLight = landmark,
            solarElevation = solarElevation,
            daylightFactor = daylightFactor,
            twilightFactor = twilightFactor,
            nightFactor = nightFactor,
            surfaceWeight = surfaceWeight,
            atmosphereColor = atmosphereColor,
            atmosphereAlpha = atmosphereAlpha,
        )
    }

    fun evaluateCockpit(state: GameState, profile: SpaceLightingProfile): CockpitLightingProfile {
        val activeFlight = state.phase == GamePhase.COCKPIT_FLIGHT || state.phase == GamePhase.LANDED_IDLE
        val thrust = if (activeFlight) state.systems.thrust else Vec.ZERO
        val fore = (-thrust.z).coerceIn(0.0, 1.0).toFloat()
        val retro = if (activeFlight && state.systems.braking) {
            maxOf(thrust.z, 0.45).coerceIn(0.0, 1.0).toFloat()
        } else {
            thrust.z.coerceIn(0.0, 1.0).toFloat()
        }
        val lift = thrust.y.coerceIn(0.0, 1.0).toFloat()
        val hatch = if (state.phase != GamePhase.COCKPIT_FLIGHT) {
            state.player.hatchOpen.coerceIn(0.0, 1.0).toFloat()
        } else 0f

        val consoleColor = CONSOLE_BASE_COLOR
            .lerp(CONSOLE_SOLAR_TINT, 0.55f * profile.solarProximity)
            .lerp(CONSOLE_ICE_TINT, 0.24f * fore)
            .lerp(CONSOLE_RETRO_TINT, 0.36f * retro)
            .lerp(CONSOLE_AMBER_TINT, 0.22f * lift)
            .lerp(CONSOLE_AMBER_TINT, 0.30f * hatch)
        val consoleIntensity = CONSOLE_BASE_INTENSITY +
            42f * profile.solarProximity +
            32f * fore +
            48f * retro +
            25f * lift +
            32f * hatch

        val thrustPeak = maxOf(fore, retro, lift)
        val cabinTintTarget = when {
            retro >= fore && retro >= lift -> CONSOLE_RETRO_TINT
            fore > lift -> CONSOLE_ICE_TINT
            else -> CONSOLE_AMBER_TINT
        }
        val cabinColor = CABIN_BASE_COLOR
            .lerp(CABIN_SOLAR_TINT, 0.35f * profile.solarProximity)
            .lerp(CABIN_BEAM_TINT, 0.32f * hatch)
            .lerp(cabinTintTarget, 0.14f * thrustPeak)
        val cabinIntensity = CABIN_BASE_INTENSITY +
            25f * profile.solarProximity +
            40f * profile.eclipseFactor +
            55f * hatch +
            20f * thrustPeak

        val darkness = maxOf(profile.eclipseFactor, profile.nightFactor)
        val headlightIntensity = lerp(HEADLIGHT_BASE_INTENSITY, HEADLIGHT_ECLIPSE_INTENSITY, darkness)
        return CockpitLightingProfile(
            cabinColor = cabinColor,
            cabinIntensity = cabinIntensity,
            consoleColor = consoleColor,
            consoleIntensity = consoleIntensity,
            headlightColor = HEADLIGHT_COLOR,
            headlightIntensity = headlightIntensity,
        )
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = when {
        t <= 0f -> a
        t >= 1f -> b
        else -> a + (b - a) * t
    }
}

/**
 * Roll-stabilized orientation for the hollow solar limb and light rig.
 * Uses world-+Y-up yaw/pitch across the ecliptic and mid-latitudes, smoothly switching to
 * parallel transport inside the ±Y polar caps (|dir.y| > 0.94) so rapid trajectories around
 * or straight over the Sun produce zero movement-induced spinning.
 */
internal class SolarBillboardTracker {
    private var lastDir: Vec? = null
    private var lastFacing: Attitude? = null

    fun orient(towardTarget: Vec, dt: Double = 0.0): Attitude {
        val dir = towardTarget.unit()
        if (dir == Vec.ZERO) return lastFacing ?: Attitude()
        val prevDir = lastDir
        val prevFacing = lastFacing
        val facing = if (prevDir == null || prevFacing == null || (prevDir dot dir) < 0.0) {
            uprightFacing(dir)
        } else if (abs(dir.y) > 0.94) {
            Attitude.between(prevDir, dir) * prevFacing
        } else {
            val target = uprightFacing(dir)
            val transported = Attitude.between(prevDir, dir) * prevFacing
            val rollDiff = rollDifference(transported, target, dir)
            if (abs(rollDiff) < 1e-4) {
                target
            } else {
                val maxStep = if (dt.isFinite() && dt > 0.0) 0.35 * dt else 0.0
                if (abs(rollDiff) <= maxStep) target
                else Attitude.axisAngle(dir, rollDiff.coerceIn(-maxStep, maxStep)) * transported
            }
        }
        lastDir = dir
        lastFacing = facing
        return facing
    }

    companion object {
        internal fun uprightFacing(offset: Vec): Attitude {
            val dir = offset.unit()
            if (dir == Vec.ZERO) return Attitude()
            val horiz = hypot(dir.x, dir.z)
            val yaw = if (horiz > 1e-6) atan2(-dir.x, -dir.z) else 0.0
            return Attitude.axisAngle(Vec.UP, yaw) *
                Attitude.axisAngle(Vec.RIGHT, asin(dir.y.coerceIn(-1.0, 1.0)))
        }

        private fun rollDifference(from: Attitude, to: Attitude, forwardDir: Vec): Double {
            val fromUp = from.rotate(Vec.UP)
            val toUp = to.rotate(Vec.UP)
            val sinAngle = (fromUp cross toUp) dot forwardDir
            val cosAngle = (fromUp dot toUp).coerceIn(-1.0, 1.0)
            return atan2(sinAngle, cosAngle)
        }
    }
}

/** One frozen local cubemap for all worlds and the ship, independent of the visible sky mesh. */
private class SpaceIbl(sky: Entity, iblTex: TextureResource, initiallyEnabled: Boolean) {
    private val source = ImageBasedLightSource.Single(iblTex)
    private var enabled = initiallyEnabled
    private val spaceIblComp = ImageBasedLightComponent(
        if (enabled) source else ImageBasedLightSource.None,
        SpaceLighting.SPACE_IBL_EXPONENT_DEFAULT,
    ).apply {
        rotation = Quat.identity()
    }
    val node = sky.node("SpaceIblSource").apply { components.set(spaceIblComp) }
    private val receivers = mutableSetOf<Entity>()

    fun register(targets: List<Entity>) {
        for (target in targets) {
            if (receivers.add(target) && enabled) target.setSpaceIblReceiver(node)
        }
    }

    fun update(profile: SpaceLightingProfile, @Suppress("UNUSED_PARAMETER") dt: Double) {
        if (enabled != profile.useSpaceIbl) {
            enabled = profile.useSpaceIbl
            spaceIblComp.source = if (enabled) source else ImageBasedLightSource.None
            // A receiver pointing at None can still override the room environment in passthrough.
            val receiverSource = if (enabled) node else null
            for (target in receivers) target.setSpaceIblReceiver(receiverSource)
        }
    }
}

/**
 * Renders the complete living solar system with photorealistic PBR GLB worlds (Sahara Home, B-612 Rose,
 * 329 Lamplighter, 328 Ringed Merchant, Wheat & Well, 330 Azure Observatory, 44th Sunset Station,
 * and Boa-Fox Hidden Asteroid), blazing granulated Sun, warm/cool filmic space rim lighting,
 * layered pinpoint starfield, detached home harbor, and fine-line cyan target-lock ring.
 */
internal class SolarSystemScene(
    seat: Entity,
    private val targetLabel: Entity?,
    closingLine: Entity?,
    private val envLighting: EnvironmentLightingSettingsComponent? = null,
) {
    private val cleanup = SceneCleanup()
    private val echoColor = rgb(0xffc966)
    private var lastPadScale = Float.NaN
    private val lastSizes = FloatArray(Solar.bodies.size) { Float.NaN }
    private val sky = seat.node("Firmament")
    private val background = sky.node("DeepSpace")
    private val starShellNodes = mutableListOf<Entity>()
    private val driftMotesRoot = sky.node("SpaceDriftMotes").apply { enabled = false }
    private val stereoPinpointsRoot = sky.node("StereoPinpoints").apply { enabled = false }
    private val atmosphereDome = sky.node("AtmosphereDome").apply { enabled = false }
    private val atmospheres = mutableMapOf<String, Horizon>()
    private var activeHorizon: Horizon? = null
    private var lastAtmoUp: Vec? = null
    private val sunBillboard = SolarBillboardTracker()
    private var spaceIbl: SpaceIbl? = null
    val spaceIblEntity: Entity? get() = spaceIbl?.node
    private val light = sky.node("Sunlight")
    private val rimLight = sky.node("CosmicRimLight")
    private val zenithFill = sky.node("ZenithFill")
    private lateinit var sunLightComp: DirectionalLightComponent
    private lateinit var rimLightComp: DirectionalLightComponent
    private lateinit var zenithFillComp: DirectionalLightComponent
    private lateinit var landmarkLightNode: Entity
    private lateinit var landmarkLightComp: PointLightComponent
    private val galacticFillAttitude = Attitude.axisAngle(Vec.RIGHT, 1.05) * Attitude.axisAngle(Vec.UP, 0.7)
    private val galacticFillDir = galacticFillAttitude.rotate(Vec.FORWARD)
    // Offset ~25° yaw + 12° pitch off anti-solar so rim carves edges instead of flattening night sides.
    private val rimAngleOffset = Attitude.axisAngle(Vec.UP, Math.toRadians(25.0)) *
        Attitude.axisAngle(Vec.RIGHT, Math.toRadians(12.0))
    private val planets = Solar.bodies.associateWith { sky.node(it.id) }
    private val planetTriggers = mutableMapOf<Entity, Body>()
    private val triggerByBody = mutableMapOf<Body, Entity>()
    private val halos = mutableMapOf<Body, Entity>()
    // Positions in unit-radius glTF space, at the lantern mantle and the shortwave antenna.
    private val lampOrigin = SpaceLighting.TWILIGHT_LAMP_ANCHOR
    private val radioOrigin = Vec(0.144, 0.714, -0.056)
    private lateinit var lanternHalo: Entity
    private val roseWaves = planets.getValue(Solar.rose).node("RoseEchoWaves")
    private val radioWaves = planets.getValue(Solar.shadow).node("ShadowRadioWaves", radioOrigin)
    private var scarf: List<Entity> = emptyList()
    private var eclipseNeedle: Entity? = null
    private val echoes = mutableListOf<EchoPair>()
    private val driftMotes = mutableListOf<DustCluster>()
    private val stereoPinpoints = mutableListOf<DustCluster>()
    private val bodyDistances = DoubleArray(Solar.bodies.size) { Double.POSITIVE_INFINITY }
    private val solarPlasma = SolarPlasma(planets.getValue(Solar.sun), sky)
    private val stationIndex = Solar.bodies.indexOf(Solar.station)
    val resonance = ResonanceScene(seat, sky, closingLine)
    private val targetReticle = sky.node("TargetLockRing")
    private val driftPivot = targetReticle.node("DriftBearing")
    private lateinit var arrow: Entity
    val homePadAnchor: Entity = sky.node("HomeHarborAnchor")

    var lighting: SpaceLightingProfile = SpaceLighting.DEFAULT
        private set

    // Dirty caches to prevent per-frame native light/IBL setter spam.
    private var lastKeyColor = SpaceLighting.KEY_DEFAULT_COLOR
    private var lastKeyIntensity = SpaceLighting.KEY_DEFAULT_INTENSITY
    private var lastRimColor = SpaceLighting.RIM_DEFAULT_COLOR
    private var lastRimIntensity = SpaceLighting.RIM_DEFAULT_INTENSITY
    private var lastFillColor = SpaceLighting.FILL_DEFAULT_COLOR
    private var lastFillIntensity = SpaceLighting.FILL_DEFAULT_INTENSITY
    private var lastFillDir: Vec? = null
    private var currentIblScale = Float.NaN
    private val envScaleWrites = SpaceLighting.IblWriteGate()
    private var lastLandmarkColor: RgbColor? = null
    private var lastLandmarkIntensity = Float.NaN
    private var lastLandmarkRadius = Float.NaN

    private fun buildSpaceIbl(mixedReality: Boolean) {
        val iblOption = ImageBasedLightingGenerationOption().apply {
            name = "SpaceIBL"
            textureEncoding = TextureEncoding.SRGB
            colorSpace = TextureColorSpace.SRGB
            desiredCubemapFaceSize = 128L
            sampleQuality = ImageBasedLightingSampleQuality.NORMAL
        }
        fun load(path: String): TextureResource? = runCatching {
            TextureResource.load(path, LoadType.FROM_ASSETS, iblOption)
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            Log.w("B612", "Cannot generate space IBL from $path: ${error.message}")
            null
        }

        val iblTex = load("sahara/space_ibl.jpg") ?: load("sahara/skybox.jpg") ?: return
        cleanup.onClose(iblTex::close)
        spaceIbl = SpaceIbl(sky, iblTex, initiallyEnabled = !mixedReality)
    }

    fun registerSpaceIblReceivers(targets: List<Entity>) {
        spaceIbl?.register(targets)
    }

    fun planetBodyFor(entity: Entity?): Body? = entity?.let(planetTriggers::get)

    suspend fun build(verbose: Boolean, mixedReality: Boolean) {
        cleanup.onClose(resonance::close)
        resonance.build()
        buildSpaceIbl(mixedReality)
        // Primary warm solar key casts real shadows; angled indigo rim & planetary bounce stay shadowless.
        sunLightComp = DirectionalLightComponent(
            color = SpaceLighting.KEY_DEFAULT_COLOR.toColor4(),
            intensity = SpaceLighting.KEY_DEFAULT_INTENSITY,
            castsShadowEnabled = true,
        ).apply {
            shadowDepthBias = 0.0035f
            shadowProjectionType = ShadowProjectionType.Auto(28f)
        }
        rimLightComp = DirectionalLightComponent(
            color = SpaceLighting.RIM_DEFAULT_COLOR.toColor4(),
            intensity = SpaceLighting.RIM_DEFAULT_INTENSITY,
            castsShadowEnabled = false,
        )
        zenithFillComp = DirectionalLightComponent(
            color = SpaceLighting.FILL_DEFAULT_COLOR.toColor4(),
            intensity = SpaceLighting.FILL_DEFAULT_INTENSITY,
            castsShadowEnabled = false,
        )
        light.components.set(sunLightComp)
        rimLight.components.set(rimLightComp)
        zenithFill.components.set(zenithFillComp)
        zenithFill.pose.quaternion = galacticFillAttitude.quat()
        lastFillDir = galacticFillDir

        // Reuse one unit-scale point light for the nearest landmark in range.
        landmarkLightNode = sky.node("LandmarkLocalLight").apply {
            landmarkLightComp = PointLightComponent(RgbColor.fromHex(0xffbe68).toColor4(), 0f, 16f)
            components.set(landmarkLightComp)
            enabled = false
        }
        background.deepSpace()
        buildAtmosphereDome()
        buildPinpointStarfield()
        buildSpaceParticles()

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
                registerSpaceIblReceivers(glb.tunePbrMaterials(isTerrain = body != Solar.station))
                glb.configureDynamicShadows(
                    casts = false,
                    receives = false,
                    excludeAllNames = TRANSPARENT_WORLD_NODES,
                )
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
            Solar.rose to Triple(0xc4956e, 0x997050, 0xdcb490),
            Solar.twilight to Triple(0x52468f, 0x342a63, 0x7a6db5),
            Solar.ring to Triple(0x9a756c, 0x6f514b, 0xc7a38e),
            Solar.well to Triple(0xebb84d, 0xc98f32, 0xffdc7d),
            Solar.ridge to Triple(0x4b7fb3, 0x2d537d, 0x7cb0db),
            Solar.shadow to Triple(0x1b1e33, 0x121424, 0x2d3354),
        )
        for ((body, colors) in palettes) {
            if (body in loadedBodies) continue
            val surfaces = globe(planets.getValue(body), body, colors)
            for (surface in surfaces) registerSpaceIblReceivers(surface.tunePbrMaterials(isTerrain = true))
            surfaces.forEach { it.configureDynamicShadows(casts = false, receives = false) }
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
            val rings = planets.getValue(Solar.ring).batch("PlanetaryRings", 0xe8c488, lit = true, emissive = 0.28f) {
                arc(Vec.ZERO, 1.44, 0.14, 0.008, segments = 72)
                arc(Vec.ZERO, 1.72, 0.22, 0.008, segments = 72)
            }
            rings.pose.quaternion = Attitude.axisAngle(Vec.RIGHT, PI / 2).quat()
            registerSpaceIblReceivers(rings.tunePbrMaterials(isTerrain = true))
        }
        if (Solar.station !in loadedBodies) {
            val deck = planets.getValue(Solar.station).batch("StationDeck", 0xdfb072, lit = true, metal = 0.55f) {
                arc(Vec.ZERO, 0.87, 0.26, 0.15, segments = 56)
                box(Vec.ZERO, Vec(1.65, 0.14, 0.1))
            }
            deck.pose.quaternion = Attitude.axisAngle(Vec.RIGHT, PI / 2).quat()
            registerSpaceIblReceivers(deck.tunePbrMaterials(isTerrain = false))
        }

        // Subtle atmospheric limb halos calibrated to each world's visual palette.
        val haloSpecs = mapOf(
            Solar.home to (0xffbe73 to 0.95f),
            Solar.rose to (0xd8b8a4 to 0.50f),
            Solar.twilight to (0x9b88ff to 0.76f),
            Solar.ring to (0xe8c47a to 0.72f),
            Solar.well to (0xffd773 to 0.92f),
            Solar.ridge to (0x6cd0ff to 0.96f),
        )
        for ((body, spec) in haloSpecs) {
            halos[body] = sky.atmosphereHalo("Halo_${body.id}", spec.first, size = 2.48f, intensity = spec.second)
        }

        solarPlasma.build()

        for (body in Solar.bodies.filter { it.lockable }) {
            val trigger = sky.node(planetTapTriggerName(body)).apply { enabled = false }
            ShapeResource.createSphere(1f).use { shape ->
                PhysicsMaterialResource().use { material ->
                    trigger.components.set(CollisionComponent(collisionShape = listOf(shape), physicsMaterial = material))
                    trigger.components.set(InteractableComponent())
                    trigger.components.set(HoverEffectComponent())
                }
            }
            planetTriggers[trigger] = body
            triggerByBody[body] = trigger
        }

        // Minimalist fine-line cyan target-lock ring (4 broken arcs + outer compass ticks + center crosshair).
        buildTargetReticle()
    }

    /** Each atmosphere uses two baked tints sharing the sphere and opacity map.
     * Adjust their angular thickness around the horizon instead of rewriting a material. */
    private class Horizon(val day: Entity, val dusk: Entity, val spec: SpaceLighting.AtmosphereSpec) {
        private var dayScale = 0f
        private var duskScale = 0f

        fun setWidths(daylight: Float, twilight: Float) {
            dayScale = resize(day, daylight, dayScale)
            duskScale = resize(dusk, twilight, duskScale)
        }

        private fun resize(node: Entity, weight: Float, previous: Float): Float {
            val size = weight.coerceIn(0f, 1f)
            val visible = size > 0.02f
            if (visible != (previous > 0.02f)) node.enabled = visible
            if (!visible) return 0f
            if (abs(size - previous) < 0.01f) return previous
            node.pose.scaleVector = Vector3(1f, size, 1f)
            return size
        }
    }

    private fun buildAtmosphereDome() {
        val bitmap = Bitmap.createBitmap(
            atmosphereDomePixels(), DOME_TEXTURE_SIZE, DOME_TEXTURE_SIZE, Bitmap.Config.ARGB_8888,
        )
        val texture = try { TextureResource.create(bitmap) } finally { bitmap.recycle() }
        texture.use { tex ->
            MeshResource.createSphere(365f).use { mesh ->
                fun layer(name: String, tint: RgbColor, alpha: Float): Entity =
                    UnlitMaterial.create(BlendingMode.TRANSPARENT).use { material ->
                        material.setApplyToneMapping(false)
                        material.setDepthWrite(false)
                        material.setCullingMode(MaterialCullingMode.NONE)
                        material.setBaseColor(tint.toLinearColor4(alpha = alpha))
                        material.setBaseColorTexture(tex)
                        atmosphereDome.adopt(ModelEntity(mesh, material)).apply {
                            setName(name)
                            disableShadows()
                            enabled = false
                        }
                    }
                for ((id, spec) in SpaceLighting.planetAtmosphere) {
                    atmospheres[id] = Horizon(
                        layer("Day_$id", spec.dayColor, spec.dayAlpha),
                        layer("Dusk_$id", spec.twilightColor, spec.twilightAlpha),
                        spec,
                    )
                }
            }
        }
    }

    private class DustCluster(val entity: Entity, val ax: Double, val ay: Double, val az: Double)

    private suspend fun buildPinpointStarfield() {
        val models = withContext(Dispatchers.Default) {
            PinpointStarfield.generate().map { geometry ->
                MeshModel(
                    positions = geometry.positions.map { it.vector() },
                    normals = geometry.normals.map { it.vector() },
                    triangleIndices = geometry.indices,
                )
            }
        }
        models.forEachIndexed { index, model ->
            val mesh = MeshResource.createWithMeshModel(model = model, name = "stars$index")
            starShellNodes += background.model("Starfield$index", mesh, PinpointStarfield.SHELLS[index].tint)
        }
    }

    private fun buildSpaceParticles() {
        val rng = Random(61236)
        // Four independently wrapping meshes per depth replace 80 model entities.
        // The radius never exceeds the width of the inner fade, keeping particles
        // outside the cockpit as the cluster shrinks down through the safety zone.
        fun populate(
            root: Entity,
            prefix: String,
            color: Color4,
            count: Int,
            cellSize: Double,
            spread: Double,
            minScale: Double,
            maxScale: Double,
        ): List<DustCluster> = UnlitMaterial.create(BlendingMode.ADD).use { material ->
            material.setApplyToneMapping(false)
            material.setBaseColor(color)
            material.setDepthWrite(false)
            material.setCullingMode(MaterialCullingMode.NONE)
            List(4) { i ->
                val batch = Facets()
                repeat(count) {
                    val offset = Vec(
                        rng.nextDouble(-1.0, 1.0), rng.nextDouble(-1.0, 1.0), rng.nextDouble(-1.0, 1.0),
                    ).limited(1.0) * spread
                    val r = rng.nextDouble(minScale, maxScale)
                    val top = offset + Vec.UP * r
                    val bottom = offset - Vec.UP * r
                    val left = offset - Vec.RIGHT * r
                    val right = offset + Vec.RIGHT * r
                    val back = offset - Vec.FORWARD * r
                    val front = offset + Vec.FORWARD * r
                    batch.triangle(top, back, right)
                    batch.triangle(top, right, front)
                    batch.triangle(top, front, left)
                    batch.triangle(top, left, back)
                    batch.triangle(bottom, right, back)
                    batch.triangle(bottom, front, right)
                    batch.triangle(bottom, left, front)
                    batch.triangle(bottom, back, left)
                }
                val entity = batch.mesh("$prefix$i").use { mesh ->
                    root.adopt(ModelEntity(mesh, material)).apply {
                        setName("$prefix$i")
                        disableShadows()
                    }
                }
                DustCluster(entity, rng.nextDouble(cellSize), rng.nextDouble(cellSize), rng.nextDouble(cellSize))
            }
        }

        driftMotes += populate(
            driftMotesRoot, "DriftMotes", rgb(0xd4e9ff, 0.34f),
            count = 9, cellSize = 36.0, spread = 2.1, minScale = 0.005, maxScale = 0.011,
        )
        stereoPinpoints += populate(
            stereoPinpointsRoot, "StereoPinpoints", rgb(0xdcebff, 0.28f),
            count = 11, cellSize = 84.0, spread = 4.2, minScale = 0.007, maxScale = 0.014,
        )
    }

    private fun drawStereoPinpoints(state: GameState, eyePos: Vec, nearestNonSunSurfaceDist: Double) {
        val show = !state.settings.mixedReality && state.phase == GamePhase.COCKPIT_FLIGHT &&
            nearestNonSunSurfaceDist > 22.0
        if (stereoPinpointsRoot.selfEnabled != show) stereoPinpointsRoot.enabled = show
        if (!show) return

        val clearanceFade = smoothStep(22.0, 30.0, nearestNonSunSurfaceDist)
        for (i in stereoPinpoints.indices) {
            val point = stereoPinpoints[i]
            val dx = wrapStereoPinpointCoord(point.ax - eyePos.x)
            val dy = wrapStereoPinpointCoord(point.ay - eyePos.y)
            val dz = wrapStereoPinpointCoord(point.az - eyePos.z)
            val distance = sqrt(dx * dx + dy * dy + dz * dz)
            val maxAxis = maxOf(abs(dx), abs(dy), abs(dz))
            val innerFade = smoothStep(10.0, 15.0, distance)
            val outerFade = 1.0 - smoothStep(36.0, 42.0, maxAxis)
            val scale = clearanceFade * innerFade * outerFade
            val visible = scale > 1e-5
            if (point.entity.selfEnabled != visible) point.entity.enabled = visible
            if (!visible) continue
            val pose = point.entity.pose
            pose.position = Vector3(dx.toFloat(), dy.toFloat(), dz.toFloat())
            pose.scaleVector = Vector3(scale.toFloat())
        }
    }

    private fun drawSpaceDriftMotes(state: GameState, eyePos: Vec) {
        val speed = state.ship.velocity.length
        val show = state.phase == GamePhase.COCKPIT_FLIGHT && speed > 6.0
        if (driftMotesRoot.selfEnabled != show) driftMotesRoot.enabled = show
        if (!show) return
        val speedFade = ((speed - 6.0) / 14.0).coerceIn(0.0, 1.0)
        for (i in driftMotes.indices) {
            val mote = driftMotes[i]
            val dx = wrapSpaceDriftCoord(mote.ax - eyePos.x)
            val dy = wrapSpaceDriftCoord(mote.ay - eyePos.y)
            val dz = wrapSpaceDriftCoord(mote.az - eyePos.z)
            val maxAxis = maxOf(abs(dx), maxOf(abs(dy), abs(dz)))
            val edgeFade = ((18.0 - maxAxis) / 3.5).coerceIn(0.0, 1.0)
            val dist = sqrt(dx * dx + dy * dy + dz * dz)
            val innerFade = ((dist - 3.2) / 2.2).coerceIn(0.0, 1.0)
            val scale = (edgeFade * innerFade * speedFade).toFloat().coerceAtLeast(0.0001f)
            val pose = mote.entity.pose
            pose.position = Vector3(dx.toFloat(), dy.toFloat(), dz.toFloat())
            pose.scaleVector = Vector3(scale)
        }
    }

    private class EchoPair(
        val rose: Entity,
        val radio: Entity,
    )

    private fun buildEchoWaves() {
        // Three phases share one ribbon mesh, texture, and static material across both worlds (zero per-frame setBaseColor).
        echoArcMesh().use { mesh ->
            glowTexture(64) { along, across ->
                val x = across * 2.0 - 1.0
                val edge = sin(PI * along)
                edge * edge * (1.0 - x * x) * (0.72 * exp(-32.0 * x * x) + 0.28 * exp(-5.0 * x * x))
            }.use { texture ->
                glowMaterial(texture, echoColor.scaled(0.32f)).use { material ->
                    repeat(3) { i ->
                        val rose = roseWaves.adopt(ModelEntity(mesh, material)).apply {
                            setName("RoseEcho$i")
                            disableShadows()
                        }
                        val radio = radioWaves.adopt(ModelEntity(mesh, material)).apply {
                            setName("RadioEcho$i")
                            disableShadows()
                        }
                        echoes += EchoPair(rose, radio)
                    }
                }
            }
        }
    }

    private fun drawEchoWaves(time: Double, roseDist: Double, shadowDist: Double, radioFade: Double) {
        val showRose = roseDist <= 160.0
        if (roseWaves.selfEnabled != showRose) roseWaves.enabled = showRose
        val showRadio = shadowDist <= 160.0 && radioFade > 0.01
        if (radioWaves.selfEnabled != showRadio) radioWaves.enabled = showRadio
        if (!showRose && !showRadio) return

        for ((i, pair) in echoes.withIndex()) {
            val phase = (time / 3.6 + i / 3.0) % 1.0
            val pulse = sin(PI * phase).coerceAtLeast(0.0)
            if (showRose) {
                val radial = 1.08 + 0.72 * phase
                pair.rose.pose.scaleVector = if (pulse <= 0.015) {
                    Vector3(0.001f)
                } else {
                    Vector3(radial.toFloat(), (radial * pulse).coerceAtLeast(0.001).toFloat(), 1f)
                }
            }
            if (showRadio) {
                val radial = (0.15 + 0.72 * phase) * radioFade
                pair.radio.pose.scaleVector = if (pulse <= 0.015) {
                    Vector3(0.001f)
                } else {
                    Vector3(radial.coerceAtLeast(0.001).toFloat(), (radial * pulse).coerceAtLeast(0.001).toFloat(), 1f)
                }
            }
        }
    }

    fun close() {
        spaceIbl = null
        activeHorizon = null
        atmospheres.clear()
        planetTriggers.clear()
        triggerByBody.clear()
        echoes.clear()
        starShellNodes.clear()
        driftMotes.clear()
        stereoPinpoints.clear()
        cleanup.close()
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

    private suspend fun globe(parent: Entity, body: Body, colors: Triple<Int, Int, Int>): List<Entity> {
        val faces = withContext(Dispatchers.Default) { smoothSurface(body) }
        val list = listOf(colors.first, colors.second, colors.third)
        val created = mutableListOf<Entity>()
        faces.forEachIndexed { i, face ->
            if (!face.isEmpty()) {
                created += parent.model("Surface$i", face.mesh(body.id + i), list[i], lit = true, emissive = 0.14f)
            }
        }
        delay(1)
        return created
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

    fun draw(
        state: GameState,
        lock: TargetLock?,
        reading: Signals.Reading?,
        dt: Double = 0.0,
        finaleElapsed: Double? = null,
        showFinaleCard: Boolean = false,
    ) {
        val eyePos = state.eyeWorldPosition
        val eyeOri = state.eyeWorldOrientation
        val inverseEye = eyeOri.inverse()
        sky.pose.quaternion = inverseEye.quat()
        // A Mixed Stage keeps the same tracking origin. Occlude passthrough with
        // the opaque sky mesh by default, expose it on demand without a restart.
        if (background.selfEnabled == state.settings.mixedReality) background.enabled = !state.settings.mixedReality
        if (!state.settings.mixedReality) {
            for (index in starShellNodes.indices) {
                val spec = PinpointStarfield.SHELLS[index]
                if (spec.maxShift <= 0.0) continue
                starShellNodes[index].pose.position = PinpointStarfield.shellParallaxOffset(eyePos, spec).vector()
            }
        }

        // Keep the wooden harbor & desert dunes glued to planet_home at exact 1:1 scale near the pad.
        val pad = ShipFlightPhysics.padShip(state.time, state.bodies)
        val padOffset = pad.position - eyePos
        val padDist = padOffset.length
        val harborVisible = padDist < 540.0
        if (homePadAnchor.selfEnabled != harborVisible) homePadAnchor.enabled = harborVisible
        if (harborVisible) {
            val padScale = if (padDist > 1e-3) renderCompressedDistance(padDist) / padDist else 1.0
            val padPose = homePadAnchor.pose
            padPose.position = (padOffset * padScale).vector()
            padPose.quaternion = pad.orientation.quat()
            if (lastPadScale != padScale.toFloat()) {
                lastPadScale = padScale.toFloat()
                padPose.scaleVector = Vector3(lastPadScale)
            }
        }

        var radioFade = 0.0
        var roseDist = Double.POSITIVE_INFINITY
        var shadowDist = Double.POSITIVE_INFINITY
        var sunOffset = Vec.ZERO
        var nearestNonSunSurfaceDist = Double.POSITIVE_INFINITY
        bodyDistances.fill(Double.POSITIVE_INFINITY)
        for (index in state.bodies.indices) {
            val (body, center) = state.bodies[index]
            val offset = center - eyePos
            val distance = offset.length.coerceAtLeast(1e-3)
            if (body != Solar.sun) {
                nearestNonSunSurfaceDist = min(nearestNonSunSurfaceDist, distance - body.radius)
            }
            val bodyIdx = Solar.bodies.indexOf(body)
            if (bodyIdx >= 0) bodyDistances[bodyIdx] = distance
            when (body) {
                Solar.sun -> sunOffset = offset
                Solar.rose -> roseDist = distance
                Solar.shadow -> shadowDist = distance
            }
            triggerByBody[body]?.let { trigger ->
                val enableTrigger = planetTapEnabled(state.phase, body, distance, state.landedBodyId)
                if (trigger.selfEnabled != enableTrigger) trigger.enabled = enableTrigger
                if (enableTrigger) {
                    val triggerPose = trigger.pose
                    triggerPose.position = (offset.unit() * PLANET_TAP_SHELL_METERS).vector()
                    triggerPose.scaleVector = Vector3(planetTapTriggerScale(body.radius, distance))
                }
            }
            val planet = planets.getValue(body)
            if (body == Solar.station || body == Solar.shadow) {
                val visible = ShipFlightPhysics.isEasterEggVisible(body, distance, state.systems.headlightsOn)
                if (planet.selfEnabled != visible) planet.enabled = visible
                if (body == Solar.shadow) {
                    val fade = ShipFlightPhysics.shadowRadioVisibility(distance, state.systems.headlightsOn)
                    if (visible && fade > 0.01) radioFade = fade
                }
                if (!visible) continue
            }
            val compressedDist = renderCompressedDistance(distance)
            val scale = compressedDist / distance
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
                Solar.rose -> if (distance <= 160.0) {
                    val local = rotation.inverse().rotate(offset)
                    roseWaves.pose.quaternion = (uprightFacing(local) * Attitude.axisAngle(Vec.FORWARD, PI)).quat()
                }
                Solar.shadow -> {
                    if (distance <= 160.0 && radioFade > 0.01) {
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
                val stabilizedFacing = sunBillboard.orient(towardBody, dt)
                // Main warm solar key shines away from Sun; deep-indigo rim sits ~25° off anti-solar to sculpt edges.
                light.pose.quaternion = (stabilizedFacing * Attitude.axisAngle(Vec.UP, PI)).quat()
                rimLight.pose.quaternion = (stabilizedFacing * rimAngleOffset).quat()
                solarPlasma.drawSun(state.time, towardBody, distance, compressedDist, size, stabilizedFacing)
            }
        }

        lighting = SpaceLighting.evaluate(state)
        applyRegionalLighting(state, lighting, eyePos, dt, nearestNonSunSurfaceDist)
        solarPlasma.drawWind(state.time, sunOffset, bodyDistances[stationIndex])
        drawSpaceDriftMotes(state, eyePos)
        drawStereoPinpoints(state, eyePos, nearestNonSunSurfaceDist)
        drawEchoWaves(
            state.time,
            if (Solar.rose.id in state.journal.discovered) Double.POSITIVE_INFINITY else roseDist,
            if (Solar.shadow.id in state.journal.discovered) Double.POSITIVE_INFINITY else shadowDist,
            radioFade,
        )
        resonance.draw(state, reading, eyePos, finaleElapsed, showFinaleCard)

        // Fine-line cyan target-lock ring around the locked forward planet while seated.
        val activeLock = if (state.phase == GamePhase.COCKPIT_FLIGHT || state.phase == GamePhase.LANDED_IDLE) lock else null
        val showReticle = activeLock != null && activeLock.surfaceDistance > activeLock.orbit.body.radius * 0.42
        if (targetReticle.selfEnabled != showReticle) targetReticle.enabled = showReticle
        targetLabel?.let { if (it.selfEnabled != showReticle) it.enabled = showReticle }
        if (showReticle) {
            val offset = activeLock.orbit.center - eyePos
            val distance = offset.length.coerceAtLeast(1.0)
            val compressedDist = renderCompressedDistance(distance)
            val scale = compressedDist / distance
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

    private fun applyRegionalLighting(
        state: GameState,
        profile: SpaceLightingProfile,
        eyePos: Vec,
        dt: Double,
        nearestNonSunSurfaceDist: Double,
    ) {
        if (abs(profile.keyIntensity - lastKeyIntensity) >= 12f ||
            (profile.keyIntensity == 0f && lastKeyIntensity != 0f)
        ) {
            sunLightComp.intensity = profile.keyIntensity
            lastKeyIntensity = profile.keyIntensity
        }
        if (profile.keyColor.maxDelta(lastKeyColor) >= 0.008f) {
            sunLightComp.color = profile.keyColor.toColor4()
            lastKeyColor = profile.keyColor
        }
        if (abs(profile.rimIntensity - lastRimIntensity) >= 6f ||
            (profile.rimIntensity == SpaceLighting.RIM_NIGHT_INTENSITY && lastRimIntensity != profile.rimIntensity)
        ) {
            rimLightComp.intensity = profile.rimIntensity
            lastRimIntensity = profile.rimIntensity
        }
        if (profile.rimColor.maxDelta(lastRimColor) >= 0.008f) {
            rimLightComp.color = profile.rimColor.toColor4()
            lastRimColor = profile.rimColor
        }
        if (abs(profile.fillIntensity - lastFillIntensity) >= 4f ||
            (profile.fillIntensity == SpaceLighting.FILL_NIGHT_INTENSITY && lastFillIntensity != profile.fillIntensity)
        ) {
            zenithFillComp.intensity = profile.fillIntensity
            lastFillIntensity = profile.fillIntensity
        }
        if (profile.fillColor.maxDelta(lastFillColor) >= 0.008f) {
            zenithFillComp.color = profile.fillColor.toColor4()
            lastFillColor = profile.fillColor
        }

        val bounceDir = profile.fillBounceDirection
        val desiredFillDir = if (bounceDir != null && profile.fillBounceWeight > 0.01f) {
            val skyDownRay = SpaceLighting.skyFillDirection(bounceDir)
            val w = profile.fillBounceWeight.toDouble()
            val blended = galacticFillDir * (1.0 - w) + skyDownRay * w
            if (blended.length > 1e-4) blended.unit() else skyDownRay
        } else {
            galacticFillDir
        }
        val prevDir = lastFillDir
        if (prevDir == null || (prevDir dot desiredFillDir) < 0.9998) {
            zenithFill.pose.quaternion = facingRotation(desiredFillDir).quat()
            lastFillDir = desiredFillDir
        }

        // Translucent day/dusk atmospheric sky dome aligned to the planet's local zenith.
        val alpha = effectiveAtmosphereAlpha(state.phase, profile, nearestNonSunSurfaceDist)
        val horizon = if (!state.settings.mixedReality && alpha > 0.01f) {
            profile.nearestPlanetId?.let { atmospheres[it] }
        } else null
        if (horizon !== activeHorizon) {
            activeHorizon?.setWidths(0f, 0f)
            atmosphereDome.enabled = horizon != null
            activeHorizon = horizon
        }
        if (horizon != null) {
            val spec = horizon.spec
            val duskPart = profile.atmosphereColor.maxDelta(spec.dayColor) /
                spec.twilightColor.maxDelta(spec.dayColor).coerceAtLeast(0.001f)
            horizon.setWidths(alpha * (1 - duskPart) / spec.dayAlpha, alpha * duskPart / spec.twilightAlpha)
            val atmoUp = bounceDir ?: Vec.UP
            val prevAtmoUp = lastAtmoUp
            if (prevAtmoUp == null || (prevAtmoUp dot atmoUp) < 0.9998) {
                atmosphereDome.pose.quaternion = Attitude.between(Vec.UP, atmoUp).quat()
                lastAtmoUp = atmoUp
            }
        }

        // Only retain a little room light in VR if both cubemap inputs failed.
        spaceIbl?.update(profile, dt)
        envLighting?.let { env ->
            val target = profile.envIblScale(spaceIblAvailable = spaceIblEntity != null)
            currentIblScale = SpaceLighting.stepIblScale(currentIblScale, target, dt)
            if (envScaleWrites.shouldWrite(currentIblScale, target, dt)) {
                env.scale = currentIblScale
            }
        }

        // The station has a longer fade range than the planetary landmarks.
        val sample = profile.landmarkLight
        if (sample == null) {
            if (landmarkLightNode.selfEnabled) landmarkLightNode.enabled = false
        } else {
            landmarkLightNode.pose.position = (sample.worldPosition - eyePos).vector()
            if (lastLandmarkColor == null || sample.color.maxDelta(lastLandmarkColor!!) >= 0.008f) {
                landmarkLightComp.color = sample.color.toColor4()
                lastLandmarkColor = sample.color
            }
            val intensityThreshold = maxOf(12f, sample.intensity * 0.01f)
            if (lastLandmarkIntensity.isNaN() || abs(sample.intensity - lastLandmarkIntensity) >= intensityThreshold) {
                landmarkLightComp.intensity = sample.intensity
                lastLandmarkIntensity = sample.intensity
            }
            if (lastLandmarkRadius.isNaN() || abs(sample.attenuationRadius - lastLandmarkRadius) >= 0.25f) {
                landmarkLightComp.attenuationRadius = sample.attenuationRadius
                lastLandmarkRadius = sample.attenuationRadius
            }
            if (!landmarkLightNode.selfEnabled) landmarkLightNode.enabled = true
        }
    }

    private fun uprightFacing(offset: Vec): Attitude = SolarBillboardTracker.uprightFacing(offset)

    private fun facingRotation(towardTarget: Vec): Attitude {
        val cross = Vec.FORWARD cross towardTarget
        val dot = (Vec.FORWARD dot towardTarget).coerceIn(-1.0, 1.0)
        return if (cross.length < 1e-8) {
            if (dot < 0.0) Attitude.axisAngle(Vec.UP, PI) else Attitude()
        } else {
            Attitude.axisAngle(cross, acos(dot))
        }
    }

    companion object {
        // Transparent glass, dust, wisps, and self-lit flame nodes must never cast shadows.
        private val TRANSPARENT_WORLD_NODES = setOf(
            "ClocheDome",
            "VentWisps",
            "LanternGlass",
            "LanternFlame",
            "RingDust",
            "Station glass",
            "Shadow glass",
            "Shadow glow",
        )
    }
}
