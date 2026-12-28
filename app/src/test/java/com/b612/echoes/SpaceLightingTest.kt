package com.b612.echoes

import com.b612.echoes.model.Body
import com.b612.echoes.model.ExplorationSettings
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.GameState
import com.b612.echoes.model.PlayerRig
import com.b612.echoes.model.Ship
import com.b612.echoes.model.ShipSystems
import com.b612.echoes.model.Signals
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.ShipFlightPhysics
import com.b612.echoes.physics.SurfaceGeometry
import com.b612.echoes.physics.Vec
import com.b612.echoes.scene.PinpointStarfield
import com.b612.echoes.scene.RgbColor
import com.b612.echoes.scene.SolarBillboardTracker
import com.b612.echoes.scene.SpaceLighting
import com.b612.echoes.scene.SurfaceGuidePath
import com.b612.echoes.scene.atmosphereDomePixels
import com.b612.echoes.scene.atmosphereDomeTextureAlpha
import com.b612.echoes.scene.effectiveAtmosphereAlpha
import com.b612.echoes.scene.renderCompressedDistance
import com.b612.echoes.scene.wrapSpaceDriftCoord
import com.b612.echoes.scene.wrapStereoPinpointCoord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

class SpaceLightingTest {
    private fun flightAt(
        position: Vec,
        time: Double = 0.0,
        mixedReality: Boolean = false,
        systems: ShipSystems = ShipSystems(),
        phase: GamePhase = GamePhase.COCKPIT_FLIGHT,
        player: PlayerRig = PlayerRig(),
        landedBodyId: String? = null,
    ): GameState = GameState(
        time = time,
        bodies = Solar.sample(time),
        ship = Ship(position = position, velocity = Vec.ZERO),
        phase = phase,
        player = player,
        systems = systems,
        landedBodyId = landedBodyId,
        settings = ExplorationSettings(mixedReality = mixedReality),
    )

    private fun deepSpacePos(): Vec = Vec(0.0, Solar.sun.radius + 320.0, 0.0)

    /**
     * Place an explorer on [body] at an exact solar elevation (`outwardNormal dot towardSun` == [targetSinElev]),
     * accounting for the finite distance to the Sun so noon (+1), sunset (+0.045), dusk (-0.05), and
     * midnight (-1) are exact across both legacy and v1.3 scaled planet radii.
     */
    private fun landedAtElevation(
        body: Body,
        targetSinElev: Double,
        altitudeMeters: Double = 1.5,
        landed: Boolean = true,
    ): GameState {
        val bodies = Solar.sample(0.0)
        val orbit = bodies.first { it.body == body }
        val orbitDist = orbit.center.length
        val r = body.radius + altitudeMeters
        val target = targetSinElev.coerceIn(-1.0, 1.0)
        var lo = 0.0
        var hi = PI
        repeat(55) {
            val mid = 0.5 * (lo + hi)
            val c = cos(mid)
            val elev = (orbitDist * c - r) / sqrt((orbitDist * orbitDist + r * r - 2.0 * orbitDist * r * c).coerceAtLeast(1e-9))
            if (elev > target) lo = mid else hi = mid
        }
        val alpha = 0.5 * (lo + hi)
        val toSun = (Vec.ZERO - orbit.center).unit()
        val tangent = (toSun cross Vec.UP).let { if (it.length > 1e-4) it.unit() else Vec.RIGHT }
        val outward = (toSun * cos(alpha) + tangent * sin(alpha)).unit()
        val pos = orbit.center + outward * r
        return GameState(
            time = 0.0,
            bodies = bodies,
            ship = Ship(position = pos, velocity = orbit.velocity),
            phase = if (landed) GamePhase.ON_FOOT_SURFACE else GamePhase.COCKPIT_FLIGHT,
            landedBodyId = if (landed) body.id else null,
        )
    }

    @Test
    fun hexPreservesNormalizedSrgbChannelsForColor4() {
        val color = RgbColor.fromHex(0xff8000)
        assertEquals(1f, color.r, 0f)
        assertEquals(128f / 255f, color.g, 0f)
        assertEquals(0f, color.b, 0f)
        assertEquals(RgbColor(128f / 255f, 0f, 1f), RgbColor.fromHex(0x8000ff))

        val black = RgbColor.fromHex(0x000000)
        val white = RgbColor.fromHex(0xffffff)
        assertEquals(black, black.lerp(white, 0f))
        assertEquals(RgbColor(0.5f, 0.5f, 0.5f), black.lerp(white, 0.5f))
        assertEquals(white, black.lerp(white, 1f))
        assertEquals(0f, color.maxDelta(color), 0f)
        assertEquals(1f, color.maxDelta(black), 0f)
    }

    @Test
    fun warmWhiteKeyAndCoolRimBalanceTheDefaultAndNightFill() {
        assertEquals(4200f, SpaceLighting.KEY_DEFAULT_INTENSITY, 0f)
        assertEquals(RgbColor.fromHex(0xfff4e6), SpaceLighting.KEY_DEFAULT_COLOR)
        assertEquals(5800f, SpaceLighting.KEY_SOLAR_INTENSITY, 0f)
        assertEquals(RgbColor.fromHex(0xffe0b8), SpaceLighting.KEY_SOLAR_COLOR)
        assertEquals(RgbColor.fromHex(0xff9148), SpaceLighting.KEY_TWILIGHT_COLOR)
        assertEquals(450f, SpaceLighting.KEY_ECLIPSE_INTENSITY, 0f)
        assertEquals(RgbColor.fromHex(0x8aa2cf), SpaceLighting.KEY_ECLIPSE_COLOR)
        assertEquals(680f, SpaceLighting.RIM_DEFAULT_INTENSITY, 0f)
        assertEquals(RgbColor.fromHex(0x8caee8), SpaceLighting.RIM_DEFAULT_COLOR)
        assertEquals(520f, SpaceLighting.RIM_SOLAR_INTENSITY, 0f)
        assertEquals(RgbColor.fromHex(0x6d7fd6), SpaceLighting.RIM_SOLAR_COLOR)
        assertEquals(360f, SpaceLighting.RIM_ECLIPSE_INTENSITY, 0f)
        assertEquals(RgbColor.fromHex(0x3b60b4), SpaceLighting.RIM_ECLIPSE_COLOR)
        assertEquals(380f, SpaceLighting.RIM_NIGHT_INTENSITY, 0f)
        assertEquals(RgbColor.fromHex(0x587ec4), SpaceLighting.RIM_NIGHT_COLOR)
        assertEquals(320f, SpaceLighting.FILL_DEFAULT_INTENSITY, 0f)
        assertEquals(RgbColor.fromHex(0x9cb0d4), SpaceLighting.FILL_DEFAULT_COLOR)
        assertEquals(680f, SpaceLighting.FILL_NIGHT_INTENSITY, 0f)
        assertEquals(RgbColor.fromHex(0x6e94d8), SpaceLighting.FILL_NIGHT_COLOR)
        assertEquals(8.2f, SpaceLighting.SPACE_IBL_EXPONENT_DEFAULT, 0f)
        assertEquals(8.5f, SpaceLighting.SPACE_IBL_EXPONENT_SOLAR, 0f)
        assertEquals(7.4f, SpaceLighting.SPACE_IBL_EXPONENT_ECLIPSE, 0f)
        assertEquals(7.8f, SpaceLighting.SPACE_IBL_EXPONENT_NIGHT, 0f)
    }

    @Test
    fun homePierCombinesMorningSunriseAtmosphereWithPierAndBoardingLights() {
        val pier = SpaceLighting.evaluate(ShipFlightPhysics.onPier())
        assertEquals(Solar.home.id, pier.nearestPlanetId)
        assertEquals(1f, pier.surfaceWeight, 1e-4f)
        // Home pier spawns right at golden sunrise over the Sahara horizon.
        assertTrue("Expected rising sun above horizon on pier (elev=${pier.solarElevation})", pier.solarElevation > 0f)
        assertTrue("Expected sunrise daylight on pier", pier.daylightFactor in 0.30f..0.75f)
        assertTrue("Expected strong golden-hour twilight on sunrise pier", pier.twilightFactor > 0.90f)
        assertTrue("Expected glowing sunrise sky dome on pier", pier.atmosphereAlpha > 0.45f)
        assertTrue("Sahara sunrise sky should glow fiery apricot-amber (r > g > b)",
            pier.atmosphereColor.r > pier.atmosphereColor.g && pier.atmosphereColor.g > pier.atmosphereColor.b)
        assertTrue("Expected sunrise bounce fill intensity between day bounce and moonlit fill",
            pier.fillIntensity in 480f..620f)
        assertNotNull("Home harbor compass landmark lamp should illuminate the sunrise pier", pier.landmarkLight)
        assertEquals(Solar.home.id, pier.landmarkLight!!.bodyId)
        assertEquals(RgbColor.fromHex(0xffcf86), pier.landmarkLight!!.color)
        assertEquals(18f, pier.landmarkLight!!.attenuationRadius, 0f)
        assertTrue("Dawn compass lamp should receive slight twilight boost", pier.landmarkLight!!.intensity > 1800f)
        assertEquals(RgbColor.fromHex(0xffe2be), SpaceLighting.PIER_LAMP_COLOR)
        assertEquals(4600f, SpaceLighting.PIER_LAMP_INTENSITY, 0f)
        assertEquals(9.0f, SpaceLighting.PIER_LAMP_RADIUS, 0f)
        assertEquals(28f, SpaceLighting.PIER_LAMP_INNER_ANGLE, 0f)
        assertEquals(58f, SpaceLighting.PIER_LAMP_OUTER_ANGLE, 0f)
        assertEquals(RgbColor.fromHex(0xffd28c), SpaceLighting.BEAM_LIGHT_COLOR)
        assertEquals(650f, SpaceLighting.BEAM_LIGHT_INTENSITY, 0f)
        assertEquals(4.2f, SpaceLighting.BEAM_LIGHT_RADIUS, 0f)
    }

    @Test
    fun deepSpaceBaselineHasFilmicKeyRimContrastAndOnlySpaceIbl() {
        val state = flightAt(deepSpacePos())
        val profile = SpaceLighting.evaluate(state)

        assertEquals(SpaceLighting.KEY_DEFAULT_INTENSITY, profile.keyIntensity, 1e-2f)
        assertEquals(SpaceLighting.KEY_DEFAULT_COLOR, profile.keyColor)
        assertEquals(SpaceLighting.RIM_DEFAULT_INTENSITY, profile.rimIntensity, 1e-2f)
        assertEquals(SpaceLighting.RIM_DEFAULT_COLOR, profile.rimColor)
        assertTrue("Expected dramatic key:rim contrast (> 6:1)", profile.keyIntensity / profile.rimIntensity > 6f)
        assertEquals(SpaceLighting.FILL_DEFAULT_INTENSITY, profile.fillIntensity, 1e-2f)
        assertEquals(SpaceLighting.FILL_DEFAULT_COLOR, profile.fillColor)
        assertEquals(0f, profile.solarProximity, 1e-4f)
        assertEquals(0f, profile.eclipseFactor, 1e-4f)
        assertEquals(0f, profile.surfaceWeight, 1e-4f)
        assertEquals(1f, profile.daylightFactor, 1e-4f)
        assertEquals(0f, profile.twilightFactor, 1e-4f)
        assertEquals(0f, profile.nightFactor, 1e-4f)
        assertEquals(0f, profile.atmosphereAlpha, 1e-4f)
        assertEquals(0f, profile.targetIblScale, 0f)
        assertTrue(profile.useSpaceIbl)
        assertEquals(8.2f, profile.spaceIblExponent, 0f)
        assertNull(profile.nearestPlanetId)
        assertNull(profile.landmarkLight)
    }

    @Test
    fun planetaryDayTwilightAndMidnightLightingCycle() {
        val noon = SpaceLighting.evaluate(landedAtElevation(Solar.home, targetSinElev = 1.0))
        val sunset = SpaceLighting.evaluate(landedAtElevation(Solar.home, targetSinElev = 0.045))
        val dusk = SpaceLighting.evaluate(landedAtElevation(Solar.home, targetSinElev = -0.05))
        val midnight = SpaceLighting.evaluate(landedAtElevation(Solar.home, targetSinElev = -1.0))

        // 1. High Noon: full sunlight, zero twilight/night, crisp cerulean Sahara sky dome.
        assertEquals(1f, noon.surfaceWeight, 1e-4f)
        assertTrue(noon.solarElevation > 0.99f)
        assertEquals(1f, noon.daylightFactor, 1e-4f)
        assertEquals(0f, noon.twilightFactor, 1e-4f)
        assertEquals(0f, noon.nightFactor, 1e-4f)
        assertEquals(SpaceLighting.KEY_DEFAULT_INTENSITY, noon.keyIntensity, 1e-2f)
        assertEquals(SpaceLighting.KEY_DEFAULT_COLOR, noon.keyColor)
        assertEquals(SpaceLighting.RIM_DEFAULT_INTENSITY, noon.rimIntensity, 1e-2f)
        assertEquals(460f, noon.fillIntensity, 1e-2f)
        assertEquals(SpaceLighting.SPACE_IBL_EXPONENT_DEFAULT, noon.spaceIblExponent, 1e-4f)
        assertEquals(RgbColor.fromHex(0x4d82b8), noon.atmosphereColor)
        assertEquals(0.38f, noon.atmosphereAlpha, 1e-3f)

        // 2. Sunrise / Sunset: twilight peaks warmly near 1.0, key shifts deeply amber-orange, fiery sky dome.
        assertTrue("Twilight should peak strongly near horizon", sunset.twilightFactor > 0.90f)
        assertTrue("Sunlight should still cast long shadows right at sunset",
            sunset.keyIntensity > 500f && sunset.keyIntensity < noon.keyIntensity)
        val noonBlueRatio = noon.keyColor.b / noon.keyColor.r
        val sunsetBlueRatio = sunset.keyColor.b / sunset.keyColor.r
        assertTrue("Sunset key should shift deeply warm amber-orange", sunsetBlueRatio < noonBlueRatio * 0.55f)
        assertTrue("Sunset sky dome should glow warmly above daytime alpha",
            sunset.atmosphereAlpha > noon.atmosphereAlpha && sunset.atmosphereAlpha <= 0.56f)
        assertTrue("Sunset atmosphere should shift fiery apricot-amber (r > g > b)",
            sunset.atmosphereColor.r > sunset.atmosphereColor.g &&
                sunset.atmosphereColor.g > sunset.atmosphereColor.b)

        // 3. Civil Dusk: fading glow after sunset, dimming below sunset.
        assertTrue("Civil dusk should still hold horizon afterglow", dusk.twilightFactor > 0.3f)
        assertTrue("Civil dusk key should drop well below sunset", dusk.keyIntensity < sunset.keyIntensity * 0.5f)
        assertTrue("Civil dusk atmosphere alpha should fade toward starry night",
            dusk.atmosphereAlpha in 0.05f..sunset.atmosphereAlpha)

        // 4. Deep Midnight: direct sunlight extinguished to exact 0f, deep starlight fill & moonlight rim, dark IBL.
        assertEquals(1f, midnight.surfaceWeight, 1e-4f)
        assertTrue(midnight.solarElevation < -0.95f)
        assertEquals(0f, midnight.daylightFactor, 1e-4f)
        assertEquals(0f, midnight.twilightFactor, 1e-4f)
        assertEquals(1f, midnight.nightFactor, 1e-4f)
        assertEquals(0f, midnight.keyIntensity, 0f)
        assertEquals(SpaceLighting.RIM_NIGHT_INTENSITY, midnight.rimIntensity, 1e-3f)
        assertEquals(SpaceLighting.RIM_NIGHT_COLOR, midnight.rimColor)
        assertEquals(SpaceLighting.FILL_NIGHT_INTENSITY, midnight.fillIntensity, 1e-3f)
        assertEquals(SpaceLighting.FILL_NIGHT_COLOR, midnight.fillColor)
        assertEquals(SpaceLighting.SPACE_IBL_EXPONENT_NIGHT, midnight.spaceIblExponent, 1e-4f)
        assertEquals(0f, midnight.atmosphereAlpha, 1e-4f)

        // Headlights boost on the pitch-dark planetary night hemisphere.
        val noonCockpit = SpaceLighting.evaluateCockpit(landedAtElevation(Solar.home, 1.0), noon)
        val nightCockpit = SpaceLighting.evaluateCockpit(landedAtElevation(Solar.home, -1.0), midnight)
        assertEquals(SpaceLighting.HEADLIGHT_BASE_INTENSITY, noonCockpit.headlightIntensity, 0f)
        assertEquals(SpaceLighting.HEADLIGHT_ECLIPSE_INTENSITY, nightCockpit.headlightIntensity, 0f)

        // Verify per-planet daytime & twilight sky palettes across worlds.
        val roseNoon = SpaceLighting.evaluate(landedAtElevation(Solar.rose, 1.0))
        val roseDusk = SpaceLighting.evaluate(landedAtElevation(Solar.rose, 0.045))
        assertEquals(RgbColor.fromHex(0x6b6078), roseNoon.atmosphereColor)
        assertTrue("Rose dusk should warm toward terracotta", roseDusk.atmosphereColor.r > roseNoon.atmosphereColor.r)

        val twilightNoon = SpaceLighting.evaluate(landedAtElevation(Solar.twilight, 1.0))
        assertEquals(RgbColor.fromHex(0x4e3c82), twilightNoon.atmosphereColor)
        val wellNoon = SpaceLighting.evaluate(landedAtElevation(Solar.well, 1.0))
        assertEquals(RgbColor.fromHex(0x5e88a8), wellNoon.atmosphereColor)
        val ridgeNoon = SpaceLighting.evaluate(landedAtElevation(Solar.ridge, 1.0))
        assertEquals(RgbColor.fromHex(0x5a96c4), ridgeNoon.atmosphereColor)
    }

    @Test
    fun spaceToSurfaceTransitionBlendsDayNightAndAtmosphereSmoothly() {
        val r = Solar.home.radius
        // Ascending straight out of Sahara's night hemisphere transitions smoothly from pitch-dark night into space.
        val surfaceNight = SpaceLighting.evaluate(
            landedAtElevation(Solar.home, targetSinElev = -1.0, altitudeMeters = r * 0.15, landed = false),
        )
        val midNight = SpaceLighting.evaluate(
            landedAtElevation(Solar.home, targetSinElev = -1.0, altitudeMeters = r * 0.875, landed = false),
        )
        val highSpace = SpaceLighting.evaluate(
            landedAtElevation(Solar.home, targetSinElev = -1.0, altitudeMeters = r * 1.6, landed = false),
        )

        assertEquals(1f, surfaceNight.surfaceWeight, 1e-4f)
        assertEquals(0f, surfaceNight.daylightFactor, 1e-4f)
        assertEquals(0f, surfaceNight.keyIntensity, 0f)
        assertEquals(SpaceLighting.SPACE_IBL_EXPONENT_NIGHT, surfaceNight.spaceIblExponent, 1e-4f)

        assertTrue("Mid-altitude should blend surfaceWeight smoothly", midNight.surfaceWeight in 0.35f..0.65f)
        assertTrue("Mid-altitude daylight should be between night and space",
            midNight.daylightFactor in 0.35f..0.65f)
        assertTrue("Mid-altitude key intensity should rise monotonically",
            surfaceNight.keyIntensity < midNight.keyIntensity && midNight.keyIntensity < highSpace.keyIntensity)
        assertTrue("Mid-altitude space IBL exponent should ease monotonically",
            surfaceNight.spaceIblExponent < midNight.spaceIblExponent &&
                midNight.spaceIblExponent < highSpace.spaceIblExponent)

        assertEquals(0f, highSpace.surfaceWeight, 1e-4f)
        assertEquals(1f, highSpace.daylightFactor, 1e-4f)
        assertEquals(0f, highSpace.nightFactor, 1e-4f)
        assertEquals(SpaceLighting.KEY_DEFAULT_INTENSITY, highSpace.keyIntensity, 1e-2f)
        assertEquals(SpaceLighting.SPACE_IBL_EXPONENT_DEFAULT, highSpace.spaceIblExponent, 1e-4f)

        // Ascending out of Sahara's day hemisphere smoothly fades the daytime blue sky dome to 0 in space.
        val surfaceDay = SpaceLighting.evaluate(
            landedAtElevation(Solar.home, targetSinElev = 1.0, altitudeMeters = r * 0.15, landed = false),
        )
        val midDay = SpaceLighting.evaluate(
            landedAtElevation(Solar.home, targetSinElev = 1.0, altitudeMeters = r * 0.875, landed = false),
        )
        val spaceDay = SpaceLighting.evaluate(
            landedAtElevation(Solar.home, targetSinElev = 1.0, altitudeMeters = r * 1.6, landed = false),
        )
        assertEquals(0.38f, surfaceDay.atmosphereAlpha, 1e-3f)
        assertTrue("Mid-altitude daytime atmosphere should partially fade",
            midDay.atmosphereAlpha in 0.10f..0.28f)
        assertEquals(0f, spaceDay.atmosphereAlpha, 1e-4f)
    }

    @Test
    fun solarProximitySmoothlyBoostsKeyWarmsTintAndWarmsConsole() {
        val near = SpaceLighting.SOLAR_PROXIMITY_NEAR
        val farEdge = SpaceLighting.SOLAR_PROXIMITY_FAR
        val midDist = (near + farEdge) * 0.5
        val far = SpaceLighting.evaluate(flightAt(Vec(0.0, farEdge + 40.0, 0.0)))
        val edge = SpaceLighting.evaluate(flightAt(Vec(0.0, farEdge, 0.0)))
        val mid = SpaceLighting.evaluate(flightAt(Vec(0.0, midDist, 0.0)))
        val stationOrbit = SpaceLighting.evaluate(flightAt(Vec(0.0, Solar.station.orbit, 0.0)))
        val close = SpaceLighting.evaluate(flightAt(Vec(0.0, near, 0.0)))

        assertEquals(Solar.sun.radius + 25.0, near, 1e-6)
        assertEquals(Solar.sun.radius + 140.0, farEdge, 1e-6)
        assertEquals(0f, far.solarProximity, 1e-4f)
        assertEquals(0f, edge.solarProximity, 1e-4f)
        assertEquals(SpaceLighting.KEY_DEFAULT_INTENSITY, edge.keyIntensity, 1e-2f)
        assertTrue("Solar proximity should rise monotonically", mid.solarProximity > edge.solarProximity)
        assertTrue("Station orbit should be strongly solar-lit", stationOrbit.solarProximity > 0.80f)
        assertEquals(1f, close.solarProximity, 1e-4f)
        assertEquals(SpaceLighting.KEY_SOLAR_INTENSITY, close.keyIntensity, 1f)
        assertEquals(SpaceLighting.KEY_SOLAR_COLOR, close.keyColor)
        assertEquals(SpaceLighting.RIM_SOLAR_INTENSITY, close.rimIntensity, 0f)
        assertEquals(SpaceLighting.RIM_SOLAR_COLOR, close.rimColor)
        assertEquals(0f, close.targetIblScale, 0f)
        assertTrue(close.useSpaceIbl)
        assertEquals(8.5f, close.spaceIblExponent, 0f)
        assertTrue(edge.spaceIblExponent < mid.spaceIblExponent &&
            mid.spaceIblExponent < stationOrbit.spaceIblExponent &&
            stationOrbit.spaceIblExponent < close.spaceIblExponent)
        assertTrue("Key intensity should rise monotonically toward Sun",
            edge.keyIntensity < mid.keyIntensity && mid.keyIntensity < stationOrbit.keyIntensity &&
                stationOrbit.keyIntensity <= close.keyIntensity)

        // Closer to the Sun shifts tint warmer (lower blue/red ratio toward golden-amber).
        val defaultWarmth = far.keyColor.b / far.keyColor.r
        val closeWarmth = close.keyColor.b / close.keyColor.r
        assertTrue("Solar proximity key should warm toward golden-amber", closeWarmth < defaultWarmth)

        // Approaching 44th Sunset Station warms and lifts cockpit ConsoleFill without planetary atmosphere.
        val stationApproach = ShipFlightPhysics.approachingBody(Solar.station, 28.0)
        val stationProfile = SpaceLighting.evaluate(stationApproach)
        assertEquals(0f, stationProfile.surfaceWeight, 0f)
        assertEquals(0f, stationProfile.nightFactor, 0f)
        assertEquals(0f, stationProfile.atmosphereAlpha, 0f)
        assertTrue("Station approach should boost solar key",
            stationProfile.keyIntensity > far.keyIntensity && stationProfile.keyIntensity < close.keyIntensity)
        assertTrue(stationProfile.spaceIblExponent > far.spaceIblExponent)
        assertEquals(0f, stationProfile.targetIblScale, 0f)
        val deepCockpit = SpaceLighting.evaluateCockpit(flightAt(deepSpacePos()), far)
        val solarCockpit = SpaceLighting.evaluateCockpit(flightAt(Vec(0.0, near, 0.0)), close)
        assertEquals(deepCockpit.cabinIntensity + 25f, solarCockpit.cabinIntensity, 0f)
        assertEquals(deepCockpit.consoleIntensity + 42f, solarCockpit.consoleIntensity, 0f)
        val stationCockpit = SpaceLighting.evaluateCockpit(stationApproach, stationProfile)
        assertEquals(deepCockpit.consoleIntensity + 42f * stationProfile.solarProximity,
            stationCockpit.consoleIntensity, 1e-4f)
        assertTrue("Solar proximity should warm ConsoleFill",
            stationCockpit.consoleColor.b / stationCockpit.consoleColor.r <
                deepCockpit.consoleColor.b / deepCockpit.consoleColor.r)
    }

    @Test
    fun ridgeUmbraAndB613EclipseAttenuateSunlightAndBoostHeadlights() {
        // Ridge sunlit approach outside its atmosphere shell must NOT trigger eclipse dimming.
        val sunlitRidge = ShipFlightPhysics.approachingBody(Solar.ridge, maxOf(112.0, Solar.ridge.radius * 1.6))
        val ridgeProfile = SpaceLighting.evaluate(sunlitRidge)
        assertEquals(0f, ridgeProfile.eclipseFactor, 1e-3f)
        assertEquals(SpaceLighting.KEY_DEFAULT_INTENSITY, ridgeProfile.keyIntensity, 1f)

        // Inside Ridge's anti-solar umbra shadow cone (directly behind Ridge away from Sun,
        // beyond B-613's local proximity fade so the umbra cone itself supplies full eclipse).
        val bodies = Solar.sample(0.0)
        val ridgeOrbit = bodies.first { it.body == Solar.ridge }
        val antiSolar = ridgeOrbit.center.unit()
        val umbraAxial = (Solar.shadow.orbit - Solar.ridge.orbit) +
            Solar.shadow.radius + maxOf(95.0, Solar.shadow.radius * 4.5)
        val umbraState = flightAt(ridgeOrbit.center + antiSolar * umbraAxial)
        val umbraProfile = SpaceLighting.evaluate(umbraState)
        assertTrue("Inside Ridge umbra should enter deep eclipse", umbraProfile.eclipseFactor > 0.9f)
        assertEquals(SpaceLighting.KEY_ECLIPSE_INTENSITY, umbraProfile.keyIntensity, 0f)
        assertEquals(SpaceLighting.KEY_ECLIPSE_COLOR, umbraProfile.keyColor)
        assertEquals(SpaceLighting.RIM_ECLIPSE_INTENSITY, umbraProfile.rimIntensity, 0f)
        assertEquals(SpaceLighting.RIM_ECLIPSE_COLOR, umbraProfile.rimColor)
        assertEquals(7.4f, umbraProfile.spaceIblExponent, 0f)
        assertEquals(0f, umbraProfile.targetIblScale, 0f)
        assertTrue(umbraProfile.useSpaceIbl)
        assertTrue("Eclipse key should cool to blue-slate (b > r)", umbraProfile.keyColor.b > umbraProfile.keyColor.r)

        // Laterally well outside Ridge's shadow cylinder stays sunlit.
        val side = (antiSolar cross Vec.UP).unit()
        val outsideUmbra = SpaceLighting.evaluate(
            flightAt(ridgeOrbit.center + antiSolar * (Solar.ridge.radius * 1.6) + side * (Solar.ridge.radius * 2.0)),
        )
        assertEquals(0f, outsideUmbra.eclipseFactor, 1e-3f)

        // Approaching B-613 Shadow asteroid triggers full eclipse & boosts Headlights.
        val shadowApproach = ShipFlightPhysics.approachingBody(Solar.shadow, 36.0)
        val shadowProfile = SpaceLighting.evaluate(shadowApproach)
        assertEquals(1f, shadowProfile.eclipseFactor, 1e-3f)
        assertEquals(0f, shadowProfile.surfaceWeight, 0f)
        assertEquals(0f, shadowProfile.atmosphereAlpha, 0f)
        assertEquals(SpaceLighting.KEY_ECLIPSE_INTENSITY, shadowProfile.keyIntensity, 1f)
        assertTrue("B-613 eclipse key should be cool blue-slate", shadowProfile.keyColor.b > shadowProfile.keyColor.r)
        assertTrue(shadowProfile.useSpaceIbl)
        assertEquals(7.4f, shadowProfile.spaceIblExponent, 0f)
        assertEquals(0f, shadowProfile.targetIblScale, 0f)

        val sunlitCockpit = SpaceLighting.evaluateCockpit(sunlitRidge, ridgeProfile)
        val eclipseCockpit = SpaceLighting.evaluateCockpit(shadowApproach, shadowProfile)
        assertEquals(420_000f, sunlitCockpit.headlightIntensity, 0f)
        assertEquals(820_000f, eclipseCockpit.headlightIntensity, 0f)
        assertEquals(sunlitCockpit.headlightColor, eclipseCockpit.headlightColor)
        assertEquals(sunlitCockpit.cabinIntensity + 40f, eclipseCockpit.cabinIntensity, 0f)
        assertEquals(sunlitCockpit.consoleIntensity, eclipseCockpit.consoleIntensity, 0f)
    }

    @Test
    fun planetarySurfaceBounceTintsZenithFillPerWorld() {
        val bodies = Solar.sample(0.0)
        fun nearSunlitSurface(body: Body): Pair<com.b612.echoes.scene.SpaceLightingProfile, Vec> {
            val orbit = bodies.first { it.body == body }
            // Stand 5m off the subsolar point (high noon) so day/night cycle is purely daytime.
            val outward = (Vec.ZERO - orbit.center).unit()
            val pos = orbit.center + outward * (body.radius + 5.0)
            return SpaceLighting.evaluate(flightAt(pos)) to outward
        }

        val (home, homeOut) = nearSunlitSurface(Solar.home)
        assertEquals(Solar.home.id, home.nearestPlanetId)
        assertTrue(home.fillBounceWeight > 0.98f)
        assertTrue("Sahara bounce should be warm sand (r > g > b)",
            home.fillColor.r > home.fillColor.g && home.fillColor.g > home.fillColor.b)
        assertNotNull(home.fillBounceDirection)
        assertTrue("Bounce direction points outward from ground", (home.fillBounceDirection!! dot homeOut) > 0.99)

        val (rose, _) = nearSunlitSurface(Solar.rose)
        assertEquals(Solar.rose.id, rose.nearestPlanetId)
        val (r, g, b) = rose.fillColor
        val roseHue = 60f * (g - b) / (r - b)
        val roseSaturation = (r - b) / r
        assertTrue(
            "Rose bounce should be warm dry clay with moderate saturation",
            r > g && g > b && roseHue in 22f..34f && roseSaturation in 0.25f..0.50f,
        )

        val (twilight, _) = nearSunlitSurface(Solar.twilight)
        assertEquals(Solar.twilight.id, twilight.nearestPlanetId)
        assertTrue("Twilight bounce should be dusk violet (b > r > g)",
            twilight.fillColor.b > twilight.fillColor.r && twilight.fillColor.r > twilight.fillColor.g)

        val (ring, _) = nearSunlitSurface(Solar.ring)
        assertEquals(Solar.ring.id, ring.nearestPlanetId)
        assertTrue("Ring bounce should be antique brass (r > g > b)",
            ring.fillColor.r > ring.fillColor.g && ring.fillColor.g > ring.fillColor.b)

        val (well, _) = nearSunlitSurface(Solar.well)
        assertEquals(Solar.well.id, well.nearestPlanetId)
        assertTrue("Well bounce should be golden wheat (r > g > b)",
            well.fillColor.r > well.fillColor.g && well.fillColor.g > well.fillColor.b)

        val (ridge, _) = nearSunlitSurface(Solar.ridge)
        assertEquals(Solar.ridge.id, ridge.nearestPlanetId)
        assertTrue("Ridge bounce should be glacial ice-blue (b > g > r)",
            ridge.fillColor.b > ridge.fillColor.g && ridge.fillColor.g > ridge.fillColor.r)

        val (station, _) = nearSunlitSurface(Solar.station)
        assertEquals(Solar.station.id, station.nearestPlanetId)
        assertTrue("Station bounce should be solar amber (r > g > b)",
            station.fillColor.r > station.fillColor.g && station.fillColor.g > station.fillColor.b)

        val (shadow, _) = nearSunlitSurface(Solar.shadow)
        assertEquals(Solar.shadow.id, shadow.nearestPlanetId)

        for ((profile, tint, intensity) in listOf(
            Triple(home, 0xf0d6b4, 460f),
            Triple(rose, 0xc9a086, 340f),
            Triple(twilight, 0xa89ad8, 340f),
            Triple(ring, 0xdcc59b, 350f),
            Triple(well, 0xebd8a4, 360f),
            Triple(ridge, 0x9ed4f5, 380f),
            Triple(station, 0xffcf94, 520f),
            Triple(shadow, 0x556894, 160f),
        )) {
            assertEquals(profile.nearestPlanetId, RgbColor.fromHex(tint), profile.fillColor)
            assertEquals(profile.nearestPlanetId, intensity, profile.fillIntensity, 0f)
        }
    }

    @Test
    fun roomIblDependsOnlyOnModeAndSpaceTextureAvailability() {
        for (state in listOf(
            ShipFlightPhysics.onPier(),
            flightAt(deepSpacePos()),
            ShipFlightPhysics.approachingBody(Solar.station, 28.0),
            ShipFlightPhysics.approachingBody(Solar.shadow, 36.0),
        )) {
            val vr = SpaceLighting.evaluate(state)
            assertTrue(vr.useSpaceIbl)
            assertEquals(0f, SpaceLighting.targetIblScale(state), 0f)
            assertEquals(0f, vr.targetIblScale, 0f)
            assertEquals(0f, vr.envIblScale(spaceIblAvailable = true), 0f)
            assertEquals(0.22f, vr.envIblScale(spaceIblAvailable = false), 0f)

            val passthrough = state.copy(settings = state.settings.copy(mixedReality = true))
            val mr = SpaceLighting.evaluate(passthrough)
            assertFalse(mr.useSpaceIbl)
            assertEquals(1f, SpaceLighting.targetIblScale(passthrough), 0f)
            assertEquals(1f, mr.targetIblScale, 0f)
            assertEquals(1f, mr.envIblScale(spaceIblAvailable = true), 0f)
            assertEquals(1f, mr.envIblScale(spaceIblAvailable = false), 0f)
            assertEquals(vr, SpaceLighting.evaluate(passthrough.copy(settings = state.settings)))
        }
    }

    private fun assertSmoothTransition(start: Float, target: Float, step: (Float, Float, Double) -> Float) {
        val dt = 1.0 / 60.0
        var value = start
        repeat(90) {
            val next = step(value, target, dt)
            assertTrue("Step from $value to $next overshot $target",
                next in minOf(value, target)..maxOf(value, target))
            if (it == 0) assertTrue("First frame must ease toward the target", next != start && next != target)
            value = next
        }
        assertEquals(target, value, 0f)
        assertEquals(target, step(start, target, 0.0), 0f)
        assertEquals(target, step(start, target, -1.0), 0f)
        assertEquals(target, step(Float.NaN, target, dt), 0f)
        assertEquals(target, step(target + 0.003f, target, dt), 0f)
    }

    @Test
    fun roomScaleAndSignedSpaceExponentEaseInBothDirections() {
        assertSmoothTransition(0f, 1f, SpaceLighting::stepIblScale)
        assertSmoothTransition(1f, 0f, SpaceLighting::stepIblScale)
        val space = SpaceLighting.SPACE_IBL_EXPONENT_DEFAULT
        val solar = SpaceLighting.SPACE_IBL_EXPONENT_SOLAR
        val eclipse = SpaceLighting.SPACE_IBL_EXPONENT_ECLIPSE
        val night = SpaceLighting.SPACE_IBL_EXPONENT_NIGHT
        for ((from, to) in listOf(eclipse to space, space to solar, eclipse to solar, night to space)) {
            assertSmoothTransition(from, to, SpaceLighting::stepSpaceIblExponent)
            assertSmoothTransition(to, from, SpaceLighting::stepSpaceIblExponent)
        }
        val tau = SpaceLighting.IBL_TRANSITION_TAU
        val response = 0.63212055f // 1 - exp(-1) after one time constant
        assertEquals(response, SpaceLighting.stepIblScale(0f, 1f, tau), 1e-6f)
        assertEquals(eclipse + (solar - eclipse) * response,
            SpaceLighting.stepSpaceIblExponent(eclipse, solar, tau), 1e-6f)
        assertEquals(8.35f, SpaceLighting.targetSpaceIblExponent(0.5f, 0f), 1e-5f)
        assertEquals(7.95f, SpaceLighting.targetSpaceIblExponent(1f, 0.5f), 1e-5f)
        assertEquals(7.4f, SpaceLighting.targetSpaceIblExponent(1f, 1f), 0f)
        assertEquals(7.8f, SpaceLighting.targetSpaceIblExponent(0f, 0f, 1f), 0f)
        assertEquals(8.0f, SpaceLighting.targetSpaceIblExponent(0f, 0f, 0.5f), 1e-5f)
    }

    @Test
    fun iblDirtyChecksAccumulateSmallChangesAndApplyTheSettledValueOnce() {
        val dt = 1.0 / 60.0
        val scale = SpaceLighting.IblWriteGate()
        assertTrue(scale.shouldWrite(0f, 0f, 0.0))
        assertFalse(scale.shouldWrite(0f, 0f, dt))
        assertTrue(scale.shouldWrite(0.995f, 1f, dt))
        assertTrue(scale.shouldWrite(1f, 1f, dt))
        assertFalse(scale.shouldWrite(1f, 1f, dt))

        // Slow travel can move the target less than the 0.004 snap tolerance every frame.
        val start = SpaceLighting.SPACE_IBL_EXPONENT_DEFAULT
        val exponent = SpaceLighting.IblWriteGate(start)
        var current = start
        for (i in 1..5) {
            val target = start + i * 0.003f
            current = SpaceLighting.stepSpaceIblExponent(current, target, dt)
            assertEquals(i == 4, exponent.shouldWrite(current, target, dt))
        }
        assertTrue(exponent.shouldWrite(current, current, dt))
        assertFalse(exponent.shouldWrite(current, current, dt))
        assertTrue(exponent.shouldWrite(current + 0.001f, current + 0.001f, 0.0))
    }

    @Test
    fun spaceIblRotationIgnoresTinyChangesAndUndefinedSunDirection() {
        assertTrue(SpaceLighting.shouldRotateSpaceIbl(null, Vec.FORWARD))
        assertFalse(SpaceLighting.shouldRotateSpaceIbl(Vec.FORWARD, Vec.ZERO))
        assertFalse(SpaceLighting.shouldRotateSpaceIbl(Vec.FORWARD, Vec.FORWARD))
        assertFalse(SpaceLighting.shouldRotateSpaceIbl(Vec.FORWARD, Vec(0.01, 0.0, -1.0).unit()))
        assertTrue(SpaceLighting.shouldRotateSpaceIbl(Vec.FORWARD, Vec(0.02, 0.0, -1.0).unit()))
    }

    @Test
    fun landmarkPointLightsMatchTheirColorsRadiiFadeRangesAndNightBoost() {
        fun checkLandmark(
            body: Body, anchor: Vec, tint: Int, peak: Float, radius: Float,
            fadeStart: Double = 18.0, maxRange: Double = 30.0,
        ) {
            val origin = body.at(0.0).center + SurfaceGeometry.rotation(body, 0.0).rotate(anchor * body.radius)
            fun evalAt(distance: Double) =
                SpaceLighting.evaluate(flightAt(origin + Vec.UP * distance))

            val nearProfile = evalAt(0.0)
            val near = nearProfile.landmarkLight
            assertNotNull("Expected light at ${body.id}", near)
            assertEquals(body.id, near!!.bodyId)
            assertEquals(0.0, (near.worldPosition - origin).length, 1e-6)
            assertEquals(body.id, RgbColor.fromHex(tint), near.color)
            assertEquals(body.id, radius, near.attenuationRadius, 0f)
            val nearBoost = if (body == Solar.station) 1f else 1f + SpaceLighting.LANDMARK_NIGHT_BOOST * nearProfile.nightFactor
            assertEquals(body.id, peak * nearBoost, near.intensity, 0.5f)

            val edgeProfile = evalAt(fadeStart)
            val edgeBoost = if (body == Solar.station) 1f else 1f + SpaceLighting.LANDMARK_NIGHT_BOOST * edgeProfile.nightFactor
            assertEquals(body.id, peak * edgeBoost, edgeProfile.landmarkLight!!.intensity, 0.5f)

            val midProfile = evalAt((fadeStart + maxRange) / 2.0)
            val midBoost = if (body == Solar.station) 1f else 1f + SpaceLighting.LANDMARK_NIGHT_BOOST * midProfile.nightFactor
            assertEquals(body.id, (peak / 2f) * midBoost, midProfile.landmarkLight!!.intensity, 0.5f)
            assertNull("Expected ${body.id} light off at ${maxRange}m", evalAt(maxRange).landmarkLight)
        }

        checkLandmark(Solar.home, SpaceLighting.HOME_COMPASS_ANCHOR, 0xffcf86, 1800f, 18f)
        checkLandmark(Solar.twilight, SpaceLighting.TWILIGHT_LAMP_ANCHOR, 0xffbe68, 2400f, 16f)
        checkLandmark(Solar.rose, SpaceLighting.ROSE_DOME_ANCHOR, 0xfff0dc, 2400f, 24f)
        checkLandmark(Solar.ring, SpaceLighting.RING_SCALE_ANCHOR, 0xffd896, 1800f, 18f)
        checkLandmark(Solar.well, SpaceLighting.WELL_CURB_ANCHOR, 0xffe19c, 1600f, 18f)
        checkLandmark(Solar.ridge, SpaceLighting.RIDGE_OBSERVATORY_ANCHOR, 0x9ad8ff, 1900f, 20f)
        checkLandmark(Solar.shadow, SpaceLighting.SHADOW_CAMP_ANCHOR, 0xffc472, 1600f, 16f)
        checkLandmark(
            Solar.station, SpaceLighting.STATION_DECK_ANCHOR, 0xffd8a4, 120_000f, 28f,
            fadeStart = 36.0, maxRange = 46.0,
        )

        // Verify night-time landmark boost directly on Rose (roseTilt tilts the North Pole toward/away from Sun).
        val roseAt0 = Solar.rose.at(0.0).center +
            SurfaceGeometry.rotation(Solar.rose, 0.0).rotate(SpaceLighting.ROSE_DOME_ANCHOR * Solar.rose.radius)
        val nightRose = SpaceLighting.evaluate(flightAt(roseAt0, landedBodyId = Solar.rose.id))
        assertTrue("Expected B-612 cloche to be in night/dusk at t=0", nightRose.nightFactor > 0.5f)
        assertEquals(
            2400f * (1f + SpaceLighting.LANDMARK_NIGHT_BOOST * nightRose.nightFactor),
            nightRose.landmarkLight!!.intensity,
            0.5f,
        )
        assertTrue("Nighttime landmark light should glow brighter than daytime baseline",
            nightRose.landmarkLight!!.intensity > 2400f * 1.4f)

        val stationApproach = ShipFlightPhysics.approachingBody(Solar.station, 28.0)
        val stationLight = SpaceLighting.evaluate(stationApproach).landmarkLight
        assertNotNull("Station deck light should illuminate the terrace on approach", stationLight)
        assertEquals(Solar.station.id, stationLight!!.bodyId)
        assertTrue(stationLight.intensity in 108_000f..120_000f)
    }

    @Test
    fun cockpitLightingReactsToThrustRetroBrakeAndTractorBeam() {
        val basePos = deepSpacePos()
        val baseProfile = SpaceLighting.evaluate(flightAt(basePos))
        val idle = SpaceLighting.evaluateCockpit(flightAt(basePos), baseProfile)
        assertEquals(RgbColor.fromHex(0xffd29e), idle.cabinColor)
        assertEquals(320f, idle.cabinIntensity, 0f)
        assertEquals(RgbColor.fromHex(0xffe5c2), idle.consoleColor)
        assertEquals(155f, idle.consoleIntensity, 0f)
        assertEquals(RgbColor.fromHex(0xfff8ec), idle.headlightColor)
        assertEquals(420_000f, idle.headlightIntensity, 0f)

        val forwardState = flightAt(basePos, systems = ShipSystems(thrust = Vec(0.0, 0.0, -1.0)))
        val forward = SpaceLighting.evaluateCockpit(forwardState, baseProfile)
        assertEquals(idle.cabinIntensity + 20f, forward.cabinIntensity, 0f)
        assertEquals(idle.consoleIntensity + 32f, forward.consoleIntensity, 0f)
        assertTrue("Forward thrust should add cool ice reflection", forward.consoleColor.b > idle.consoleColor.b)

        val lift = SpaceLighting.evaluateCockpit(flightAt(basePos, systems = ShipSystems(thrust = Vec.UP)), baseProfile)
        assertEquals(idle.cabinIntensity + 20f, lift.cabinIntensity, 0f)
        assertEquals(idle.consoleIntensity + 25f, lift.consoleIntensity, 0f)

        val retroState = flightAt(basePos, systems = ShipSystems(braking = true, thrust = Vec(0.0, 0.0, 1.0)))
        val retro = SpaceLighting.evaluateCockpit(retroState, baseProfile)
        assertEquals(idle.cabinIntensity + 20f, retro.cabinIntensity, 0f)
        assertEquals(idle.consoleIntensity + 48f, retro.consoleIntensity, 0f)
        assertTrue("Retro-brake should warm ConsoleFill toward coral-amber",
            retro.consoleColor.b / retro.consoleColor.r < idle.consoleColor.b / idle.consoleColor.r)

        val beamState = ShipFlightPhysics.boardingMidway()
        val beamProfile = SpaceLighting.evaluate(beamState)
        val beam = SpaceLighting.evaluateCockpit(beamState, beamProfile)
        assertEquals(idle.cabinIntensity + 55f, beam.cabinIntensity, 0f)
        assertEquals(idle.consoleIntensity + 32f, beam.consoleIntensity, 0f)
    }

    @Test
    fun sunBillboardEliminatesMovementInducedRollSpinAcrossEclipticAndPoles() {
        val dt = 1.0 / 60.0

        // 1. Full 360-degree high-speed orbit in the ecliptic passing straight through the +Z hemisphere.
        val eclipticTracker = SolarBillboardTracker()
        for (step in 0..360) {
            val angle = step * (2.0 * PI / 360.0)
            val dir = Vec(sin(angle), 0.0, cos(angle)).unit()
            val facing = eclipticTracker.orient(dir, dt)
            val forward = facing.rotate(Vec.FORWARD)
            val up = facing.rotate(Vec.UP)
            assertEquals("Billboard -Z must face Sun", 1.0, forward dot dir, 1e-6)
            assertEquals("Billboard +Y must stay strictly upright with zero roll", 1.0, up dot Vec.UP, 1e-6)
        }

        // 2. Vertical crossing straight across the +Z antipode (where shortest-arc facingRotation flipped 180 deg).
        val antipodeTracker = SolarBillboardTracker()
        var prevUp: Vec? = null
        for (i in -30..30) {
            val dir = Vec(0.0, i * 0.008, 1.0).unit()
            val facing = antipodeTracker.orient(dir, dt)
            assertEquals(1.0, facing.rotate(Vec.FORWARD) dot dir, 1e-6)
            val up = facing.rotate(Vec.UP)
            prevUp?.let { prev ->
                val stepAngle = acos((prev dot up).coerceIn(-1.0, 1.0))
                assertTrue("Crossing +Z must not cause roll twist (got $stepAngle rad)", stepAngle < 0.02)
            }
            prevUp = up
        }

        // 3. Fast flyover straight across the North Pole (+Y) stays smooth with zero sudden roll jump.
        val poleTracker = SolarBillboardTracker()
        var prevPoleUp: Vec? = null
        for (i in -60..60) {
            val theta = (i / 60.0) * 0.6 // passes directly through (0, +1, 0) at i = 0
            val dir = Vec(0.0, cos(theta), sin(theta)).unit()
            val facing = poleTracker.orient(dir, dt)
            assertEquals(1.0, facing.rotate(Vec.FORWARD) dot dir, 1e-5)
            val up = facing.rotate(Vec.UP)
            prevPoleUp?.let { prev ->
                val stepAngle = acos((prev dot up).coerceIn(-1.0, 1.0))
                assertTrue("Crossing Sun pole must not jump (got $stepAngle rad)", stepAngle < 0.03)
            }
            prevPoleUp = up
        }
    }

    @Test
    fun geodesicFireflyTrailFollowsGreatCircleAndStopsBeforeLandmark() {
        val bodies = Solar.sample(0.0)
        val roseOrbit = bodies.first { it.body == Solar.rose }
        val roseSignal = Signals.byId.getValue(Solar.rose.id)
        val landmarkWorld = roseSignal.worldPoint(roseOrbit, 0.0)
        val landmarkNormal = SurfaceGuidePath.landmarkNormal(flightAt(landmarkWorld), roseOrbit, landmarkWorld)
        assertEquals(1.0, landmarkNormal.length, 1e-6)

        // Pick a tangent perpendicular to landmarkNormal to place the explorer at controlled geodesic distances.
        val tangent = (landmarkNormal cross Vec.RIGHT).let { if (it.length > 1e-4) it.unit() else Vec.FORWARD }
        fun explorerAtArc(arcMeters: Double): GameState {
            val angle = arcMeters / Solar.rose.radius
            val playerNormal = (landmarkNormal * cos(angle) + tangent * sin(angle)).unit()
            val pos = roseOrbit.center + playerNormal * (Solar.rose.radius + 1.43)
            return flightAt(pos, phase = GamePhase.ON_FOOT_SURFACE, landedBodyId = Solar.rose.id)
        }

        // 1. Far away on curved planet: 12 motes spanning 2.5m..26.0m hovering 0.95m above terrain.
        val farArc = Solar.rose.radius * (PI / 2.0) // quarter-circumference (~34.5m old / ~62.8m v1.3)
        val farState = explorerAtArc(farArc)
        val farTrail = SurfaceGuidePath.sampleTrail(farState, roseOrbit, farState.eyeWorldPosition, landmarkWorld)
        assertEquals(SurfaceGuidePath.MOTE_COUNT, farTrail.size)
        assertEquals(SurfaceGuidePath.TRAIL_START_METERS, farTrail.first().arcDistance, 1e-4)
        assertEquals(SurfaceGuidePath.TRAIL_MAX_METERS, farTrail.last().arcDistance, 1e-4)
        var prevDistToLandmark = Double.POSITIVE_INFINITY
        for (mote in farTrail) {
            val radialHeight = (mote.worldPosition - roseOrbit.center).length - Solar.rose.radius
            assertEquals(SurfaceGuidePath.MOTE_HOVER_HEIGHT, radialHeight, 1e-4)
            val distToLandmark = (mote.worldPosition - landmarkWorld).length
            assertTrue("Firefly trail must advance monotonically toward landmark", distToLandmark < prevDistToLandmark)
            prevDistToLandmark = distToLandmark
        }

        // 2. Medium distance (12m away): stops 1.4m before landmark without crowding.
        val nearState = explorerAtArc(12.0)
        val nearTrail = SurfaceGuidePath.sampleTrail(nearState, roseOrbit, nearState.eyeWorldPosition, landmarkWorld)
        assertTrue("Expected compact trail when 12m away", nearTrail.size in 3..8)
        assertEquals(SurfaceGuidePath.TRAIL_START_METERS, nearTrail.first().arcDistance, 1e-4)
        assertEquals(12.0 - SurfaceGuidePath.LANDMARK_STOP_CLEARANCE, nearTrail.last().arcDistance, 1e-4)

        // 3. Arrived right beside landmark: trail hides cleanly.
        val arrivedState = explorerAtArc(3.0)
        val arrivedTrail = SurfaceGuidePath.sampleTrail(
            arrivedState, roseOrbit, arrivedState.eyeWorldPosition, landmarkWorld,
        )
        assertTrue("Trail must hide once player reaches the landmark", arrivedTrail.isEmpty())

        // 4. Exact antipode (180 deg opposite side): produces 12 finite, valid unit-normal motes.
        val antipodePos = roseOrbit.center - landmarkNormal * (Solar.rose.radius + 1.43)
        val antipodeState = flightAt(antipodePos, phase = GamePhase.ON_FOOT_SURFACE, landedBodyId = Solar.rose.id)
        val antipodeTrail = SurfaceGuidePath.sampleTrail(
            antipodeState, roseOrbit, antipodeState.eyeWorldPosition, landmarkWorld,
        )
        assertEquals(SurfaceGuidePath.MOTE_COUNT, antipodeTrail.size)
        for (mote in antipodeTrail) {
            assertTrue(mote.worldPosition.x.isFinite() && mote.worldPosition.y.isFinite() && mote.worldPosition.z.isFinite())
            assertEquals(1.0, mote.surfaceNormal.length, 1e-5)
        }
    }

    @Test
    fun moonlitSkyFillPointsDownwardAtThirtyTwoDegreesOffZenith() {
        val normals = listOf(
            Vec.UP,
            Vec.UP * -1.0,
            Vec.RIGHT,
            Vec.FORWARD,
            Vec(1.0, 2.0, 3.0).unit(),
            Vec(-0.4, -0.95, 0.2).unit(),
        )
        for (outward in normals) {
            val skyDownRay = SpaceLighting.skyFillDirection(outward)
            assertEquals("skyDownRay must be unit length", 1.0, skyDownRay.length, 1e-6)
            // DirectionalLight emits along -Z: light ray travels along skyDownRay, so N·(-L) = outward·(-skyDownRay).
            val surfaceIrradianceDot = outward dot (skyDownRay * -1.0)
            assertTrue("skyDownRay must point downward into terrain (got N·(-L)=$surfaceIrradianceDot)",
                surfaceIrradianceDot > 0.80)
            assertEquals(0.85, surfaceIrradianceDot, 0.01)
            val offZenithDeg = Math.toDegrees(acos(surfaceIrradianceDot.coerceIn(-1.0, 1.0)))
            assertEquals(31.8, offZenithDeg, 0.5)
        }
    }

    @Test
    fun atmosphereDomeIsHorizonOnlyAndSuppressedInDeepFlight() {
        var previous = 0.0
        for (step in 0..10_000) {
            val v = step / 10_000.0
            val alpha = atmosphereDomeTextureAlpha(v)
            assertTrue("Invalid alpha at v=$v", alpha in 0.0..0.34)
            if (v <= 0.36 || v >= 0.62) assertEquals(0.0, alpha, 0.0)
            if (v <= 0.49) assertTrue(alpha >= previous) else assertTrue(alpha <= previous)
            previous = alpha
        }
        assertEquals(0.34, atmosphereDomeTextureAlpha(0.49), 0.0)
        // Both flanks have zero slope where they join clear sky and at the crest.
        for (v in listOf(0.36, 0.49, 0.62)) {
            val alpha = atmosphereDomeTextureAlpha(v)
            assertEquals(alpha, atmosphereDomeTextureAlpha(v - 1e-6), 1e-10)
            assertEquals(alpha, atmosphereDomeTextureAlpha(v + 1e-6), 1e-10)
        }

        val pixels = atmosphereDomePixels()
        assertEquals(128 * 128, pixels.size)
        var dithered = false
        for (index in pixels.indices) {
            val v = (index / 128 + 0.5) / 128.0
            val pixel = pixels[index]
            if (v <= 0.36 || v >= 0.62) assertEquals(0, pixel)
            val alpha = (pixel ushr 24) / 255.0
            assertTrue(alpha <= 0.34)
            assertEquals(atmosphereDomeTextureAlpha(v), alpha, 1.0 / 255.0)
            if (index % 128 >= 4) assertEquals(pixels[index - 4], pixel)
            if (index % 128 != 0 && pixels[index - 1] != pixel) dithered = true
        }
        assertTrue("Expected sub-byte dithering across the horizon", dithered)

        val profile = SpaceLighting.evaluate(landedAtElevation(Solar.home, 0.045, altitudeMeters = 2.0))
        val full = profile.atmosphereAlpha
        assertTrue(full > 0f)
        for (phase in GamePhase.entries) {
            if (phase == GamePhase.COCKPIT_FLIGHT) continue
            assertEquals(full, effectiveAtmosphereAlpha(phase, profile, 2.0), 0f)
            assertEquals(full, effectiveAtmosphereAlpha(phase, profile.copy(surfaceWeight = 0.5f), 30.0), 0f)
        }
        fun flightAlpha(altitude: Double, weight: Float = profile.surfaceWeight) =
            effectiveAtmosphereAlpha(GamePhase.COCKPIT_FLIGHT, profile.copy(surfaceWeight = weight), altitude)

        assertEquals(full, flightAlpha(2.0), 0f)
        assertEquals(full, flightAlpha(4.0, 0.98f), 0f)
        assertEquals(full * 0.84375f, flightAlpha(6.5), 1e-6f)
        assertEquals(full * 0.5f, flightAlpha(9.0), 1e-6f)
        assertEquals(full * 0.15625f, flightAlpha(11.5), 1e-6f)
        assertEquals(full * 0.5f, flightAlpha(2.0, 0.915f), 1e-6f)
        assertEquals(full * 0.25f, flightAlpha(9.0, 0.915f), 1e-6f)
        for (altitude in listOf(14.0, 30.0, 1000.0, Double.POSITIVE_INFINITY)) {
            assertEquals(0f, flightAlpha(altitude), 0f)
        }
        for (weight in listOf(0f, 0.5f, 0.84999f, 0.85f)) {
            assertEquals(0f, flightAlpha(2.0, weight), 0f)
        }
    }

    @Test
    fun pinpointStarfieldMaintainsTinyAngularSizeZeroCrossesAndSafeParallaxShells() {
        val shells = PinpointStarfield.SHELLS
        val meshes = PinpointStarfield.generate()
        assertEquals(listOf(160, 300, 440, 520), shells.map { it.count })
        assertEquals(shells.size, meshes.size)
        assertEquals(1420, meshes.sumOf { it.starCount })
        var previousMax = 415.5
        for ((index, spec) in shells.withIndex()) {
            val minRadius = spec.radius - spec.maxShift
            val maxRadius = spec.radius + spec.maxShift
            assertTrue(minRadius > previousMax && maxRadius < 439.5)
            previousMax = maxRadius
            val diameter = Math.toDegrees(2.0 * atan(spec.maxR / minRadius))
            assertTrue("Shell $index exceeds 0.065°", diameter <= 0.065)
            assertTrue("Shell $index reaches $diameter°", diameter <= 0.0585)

            val mesh = meshes[index]
            assertEquals(spec.count, mesh.starCount)
            assertEquals(spec.count * 6, mesh.positions.size)
            assertEquals(mesh.positions.size, mesh.normals.size)
            assertEquals(spec.count * 12, mesh.indices.size)
            repeat(spec.count) { star ->
                val base = star * 6
                val center = (mesh.positions[base] + mesh.positions[base + 3]) * 0.5
                assertEquals(spec.radius, center.length, 1e-9)
                val inward = center.unit() * -1.0
                val radius = (mesh.positions[base] - center).length
                repeat(6) { k ->
                    val radial = mesh.positions[base + k] - center
                    assertTrue(radial.length in spec.minR..spec.maxR)
                    assertEquals(radius, radial.length, 1e-9)
                    assertEquals(0.0, radial dot inward, 1e-9)
                    assertEquals(1.0, mesh.normals[base + k] dot inward, 1e-9)
                }
                repeat(4) { triangle ->
                    val start = star * 12 + triangle * 3
                    val a = mesh.indices[start]
                    val b = mesh.indices[start + 1]
                    val c = mesh.indices[start + 2]
                    assertEquals(base, a)
                    assertEquals(base + triangle + 1, b)
                    assertEquals(base + triangle + 2, c)
                    val ab = mesh.positions[b] - mesh.positions[a]
                    val ac = mesh.positions[c] - mesh.positions[a]
                    val normal = (ab cross ac).unit()
                    assertTrue("Outward or degenerate fan in shell $index star $star", (normal dot inward) > 0.999)
                }
            }
        }

        val rays = buildList {
            for (x in -1..1) for (y in -1..1) for (z in -1..1) {
                val ray = Vec(x.toDouble(), y.toDouble(), z.toDouble())
                if (ray != Vec.ZERO) add(ray.unit())
            }
        }
        for (eyePos in listOf(
            Vec.ZERO, Vec(120.0, -45.0, 260.0),
            Vec(5000.0, -3000.0, 4000.0), Vec(-5000.0, 3000.0, -4000.0),
        )) {
            val previousHits = DoubleArray(rays.size) { 415.5 }
            var outerBound = 415.5
            for (spec in shells) {
                val offset = PinpointStarfield.shellParallaxOffset(eyePos, spec)
                if (eyePos == Vec.ZERO || spec.maxShift == 0.0) {
                    assertEquals(Vec.ZERO, offset)
                } else {
                    assertEquals(-1.0, offset.unit() dot eyePos.unit(), 1e-9)
                    val expected = spec.maxShift * tanh(eyePos.length * spec.parallaxFactor / spec.maxShift)
                    assertEquals(expected, offset.length, 1e-9)
                }
                assertTrue(spec.radius - offset.length > outerBound)
                outerBound = spec.radius + offset.length
                assertTrue(outerBound < 439.5)
                for ((i, ray) in rays.withIndex()) {
                    // Positive intersection of the eye ray with the translated shell.
                    val projection = ray dot offset
                    val hit = projection + sqrt(spec.radius * spec.radius - (offset dot offset) + projection * projection)
                    assertTrue(hit > previousHits[i] && hit < 439.5)
                    previousHits[i] = hit
                }
            }
        }

        for (coord in listOf(
            Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY,
            -Double.MAX_VALUE, -1e6, -12345.67, -126.0, -42.0 - 1e-12, -42.0 - 1e-16,
            -42.0, -42.0 + 1e-12, -1e-16, 0.0, 1e-16, 42.0 - 1e-12, 42.0, 42.0 + 1e-12,
            126.0, 98765.43, 1e6, Double.MAX_VALUE,
        )) {
            val wrapped = wrapStereoPinpointCoord(coord)
            assertTrue("Wrapped $coord to $wrapped", wrapped >= -42.0 && wrapped < 42.0)
            if (coord >= -42.0 && coord < 42.0) assertEquals(coord, wrapped, 0.0)
        }
        assertEquals(-42.0, wrapStereoPinpointCoord(42.0), 0.0)
        assertEquals(-42.0, wrapStereoPinpointCoord(-126.0), 0.0)
        assertEquals(Math.nextDown(42.0), wrapStereoPinpointCoord(Math.nextDown(-42.0)), 0.0)
    }

    @Test
    fun softLogDepthCompressionIsStrictlyMonotonicAndBoundedBelowStarfield() {
        // Exact 1:1 scale up to 300 m.
        for (d in listOf(0.0, 12.5, 180.0, 300.0)) {
            assertEquals(d, renderCompressedDistance(d), 1e-9)
        }
        // Strictly monotonic across all distances and strictly < 415 m inside the 416..436 m starfield shells.
        val samples = listOf(300.0, 301.0, 340.0, 440.0, 600.0, 780.0, 1000.0, 1340.0, 1505.0, 2200.0, 3200.0, 5000.0)
        var prev = -1.0
        for (d in samples) {
            val c = renderCompressedDistance(d)
            assertTrue("Compression must increase strictly at $d m (prev=$prev, cur=$c)", c > prev)
            assertTrue("Compression must stay strictly below 415 m at $d m (got $c)", c < 415.0)
            prev = c
        }
        // Bodies behind the Sun maintain strict depth separation.
        assertTrue(renderCompressedDistance(1505.0) > renderCompressedDistance(780.0) + 30.0)

        // Drift mote coordinate wrapping stays inside [-18, +18).
        for (x in listOf(-1234.5, -18.0, -0.1, 0.0, 17.99, 18.0, 999.25)) {
            val w = wrapSpaceDriftCoord(x)
            assertTrue("Wrapped coord out of [-18, 18): $w", w >= -18.0 && w < 18.0)
        }
    }
}
