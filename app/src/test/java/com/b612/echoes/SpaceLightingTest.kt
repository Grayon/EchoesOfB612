package com.b612.echoes

import com.b612.echoes.model.Body
import com.b612.echoes.model.ExplorationSettings
import com.b612.echoes.model.GamePhase
import com.b612.echoes.model.GameState
import com.b612.echoes.model.PlayerRig
import com.b612.echoes.model.Ship
import com.b612.echoes.model.ShipSystems
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.ShipFlightPhysics
import com.b612.echoes.physics.SurfaceGeometry
import com.b612.echoes.physics.Vec
import com.b612.echoes.scene.RgbColor
import com.b612.echoes.scene.SpaceLighting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun warmWhiteKeyAndCoolRimBalanceTheDefaultFill() {
        assertEquals(4200f, SpaceLighting.KEY_DEFAULT_INTENSITY, 0f)
        assertEquals(RgbColor.fromHex(0xfff4e6), SpaceLighting.KEY_DEFAULT_COLOR)
        assertEquals(5800f, SpaceLighting.KEY_SOLAR_INTENSITY, 0f)
        assertEquals(RgbColor.fromHex(0xffe0b8), SpaceLighting.KEY_SOLAR_COLOR)
        assertEquals(450f, SpaceLighting.KEY_ECLIPSE_INTENSITY, 0f)
        assertEquals(RgbColor.fromHex(0x8aa2cf), SpaceLighting.KEY_ECLIPSE_COLOR)
        assertEquals(680f, SpaceLighting.RIM_DEFAULT_INTENSITY, 0f)
        assertEquals(RgbColor.fromHex(0x8caee8), SpaceLighting.RIM_DEFAULT_COLOR)
        assertEquals(520f, SpaceLighting.RIM_SOLAR_INTENSITY, 0f)
        assertEquals(RgbColor.fromHex(0x6d7fd6), SpaceLighting.RIM_SOLAR_COLOR)
        assertEquals(360f, SpaceLighting.RIM_ECLIPSE_INTENSITY, 0f)
        assertEquals(RgbColor.fromHex(0x3b60b4), SpaceLighting.RIM_ECLIPSE_COLOR)
        assertEquals(320f, SpaceLighting.FILL_DEFAULT_INTENSITY, 0f)
        assertEquals(RgbColor.fromHex(0x9cb0d4), SpaceLighting.FILL_DEFAULT_COLOR)
    }

    @Test
    fun homePierCombinesWarmSurfaceBounceWithPierAndBoardingLights() {
        val pier = SpaceLighting.evaluate(ShipFlightPhysics.onPier())
        assertEquals(Solar.home.id, pier.nearestPlanetId)
        assertEquals(RgbColor.fromHex(0xf0d6b4), pier.fillColor)
        assertEquals(460f, pier.fillIntensity, 0f)
        assertNull(pier.landmarkLight)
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
        // High above the ecliptic at 450m from the Sun, far from every planet.
        val state = flightAt(Vec(0.0, 450.0, 0.0))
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
        assertEquals(0f, profile.targetIblScale, 0f)
        assertTrue(profile.useSpaceIbl)
        assertEquals(0.35f, profile.spaceIblExponent, 0f)
        assertNull(profile.nearestPlanetId)
        assertNull(profile.landmarkLight)
    }

    @Test
    fun solarProximitySmoothlyBoostsKeyWarmsTintAndWarmsConsole() {
        val far = SpaceLighting.evaluate(flightAt(Vec(0.0, 300.0, 0.0)))
        val edge = SpaceLighting.evaluate(flightAt(Vec(0.0, 260.0, 0.0)))
        val mid = SpaceLighting.evaluate(flightAt(Vec(0.0, 210.0, 0.0)))
        val stationOrbit = SpaceLighting.evaluate(flightAt(Vec(0.0, 178.0, 0.0)))
        val close = SpaceLighting.evaluate(flightAt(Vec(0.0, 165.0, 0.0)))

        assertEquals(0f, far.solarProximity, 1e-4f)
        assertEquals(0f, edge.solarProximity, 1e-4f)
        assertEquals(SpaceLighting.KEY_DEFAULT_INTENSITY, edge.keyIntensity, 1e-2f)
        assertTrue("Solar proximity should rise monotonically", mid.solarProximity > edge.solarProximity)
        assertTrue("Station orbit should be strongly solar-lit", stationOrbit.solarProximity > 0.9f)
        assertEquals(1f, close.solarProximity, 1e-4f)
        assertEquals(SpaceLighting.KEY_SOLAR_INTENSITY, close.keyIntensity, 1f)
        assertEquals(SpaceLighting.KEY_SOLAR_COLOR, close.keyColor)
        assertEquals(SpaceLighting.RIM_SOLAR_INTENSITY, close.rimIntensity, 0f)
        assertEquals(SpaceLighting.RIM_SOLAR_COLOR, close.rimColor)
        assertEquals(0f, close.targetIblScale, 0f)
        assertTrue(close.useSpaceIbl)
        assertEquals(0.55f, close.spaceIblExponent, 0f)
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

        // Approaching 44th Sunset Station warms and lifts cockpit ConsoleFill.
        val stationApproach = ShipFlightPhysics.approachingBody(Solar.station, 28.0)
        val stationProfile = SpaceLighting.evaluate(stationApproach)
        assertTrue("Station approach should boost solar key",
            stationProfile.keyIntensity > far.keyIntensity && stationProfile.keyIntensity < close.keyIntensity)
        assertTrue(stationProfile.spaceIblExponent > far.spaceIblExponent)
        assertEquals(0f, stationProfile.targetIblScale, 0f)
        val deepCockpit = SpaceLighting.evaluateCockpit(flightAt(Vec(0.0, 450.0, 0.0)), far)
        val solarCockpit = SpaceLighting.evaluateCockpit(flightAt(Vec(0.0, 165.0, 0.0)), close)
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
        // Ridge sunlit approach must NOT trigger eclipse dimming.
        val sunlitRidge = ShipFlightPhysics.approachingBody(Solar.ridge, 112.0)
        val ridgeProfile = SpaceLighting.evaluate(sunlitRidge)
        assertEquals(0f, ridgeProfile.eclipseFactor, 1e-3f)
        assertEquals(SpaceLighting.KEY_DEFAULT_INTENSITY, ridgeProfile.keyIntensity, 1f)

        // Inside Ridge's anti-solar umbra shadow cone (directly behind Ridge away from Sun).
        val bodies = Solar.sample(0.0)
        val ridgeOrbit = bodies.first { it.body == Solar.ridge }
        val antiSolar = ridgeOrbit.center.unit()
        // Beyond B-613's full proximity effect, so the umbra itself must supply full eclipse.
        val umbraState = flightAt(ridgeOrbit.center + antiSolar * 185.0)
        val umbraProfile = SpaceLighting.evaluate(umbraState)
        assertTrue("Inside Ridge umbra should enter deep eclipse", umbraProfile.eclipseFactor > 0.9f)
        assertEquals(SpaceLighting.KEY_ECLIPSE_INTENSITY, umbraProfile.keyIntensity, 0f)
        assertEquals(SpaceLighting.KEY_ECLIPSE_COLOR, umbraProfile.keyColor)
        assertEquals(SpaceLighting.RIM_ECLIPSE_INTENSITY, umbraProfile.rimIntensity, 0f)
        assertEquals(SpaceLighting.RIM_ECLIPSE_COLOR, umbraProfile.rimColor)
        assertEquals(-0.75f, umbraProfile.spaceIblExponent, 0f)
        assertEquals(0f, umbraProfile.targetIblScale, 0f)
        assertTrue(umbraProfile.useSpaceIbl)
        assertTrue("Eclipse key should cool to blue-slate (b > r)", umbraProfile.keyColor.b > umbraProfile.keyColor.r)

        // Laterally well outside Ridge's shadow cylinder stays sunlit.
        val side = (antiSolar cross Vec.UP).unit()
        val outsideUmbra = SpaceLighting.evaluate(flightAt(ridgeOrbit.center + antiSolar * 75.0 + side * 95.0))
        assertEquals(0f, outsideUmbra.eclipseFactor, 1e-3f)

        // Approaching B-613 Shadow asteroid triggers full eclipse & boosts Headlights.
        val shadowApproach = ShipFlightPhysics.approachingBody(Solar.shadow, 36.0)
        val shadowProfile = SpaceLighting.evaluate(shadowApproach)
        assertEquals(1f, shadowProfile.eclipseFactor, 1e-3f)
        assertEquals(SpaceLighting.KEY_ECLIPSE_INTENSITY, shadowProfile.keyIntensity, 1f)
        assertTrue("B-613 eclipse key should be cool blue-slate", shadowProfile.keyColor.b > shadowProfile.keyColor.r)
        assertTrue(shadowProfile.useSpaceIbl)
        assertEquals(-0.75f, shadowProfile.spaceIblExponent, 0f)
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
            // Stand 5m off the sunward hemisphere so Ridge stays sunlit while close to surface.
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
            flightAt(Vec(0.0, 450.0, 0.0)),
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
        for ((from, to) in listOf(eclipse to space, space to solar, eclipse to solar)) {
            assertSmoothTransition(from, to, SpaceLighting::stepSpaceIblExponent)
            assertSmoothTransition(to, from, SpaceLighting::stepSpaceIblExponent)
        }
        val tau = SpaceLighting.IBL_TRANSITION_TAU
        val response = 0.63212055f // 1 - exp(-1) after one time constant
        assertEquals(response, SpaceLighting.stepIblScale(0f, 1f, tau), 1e-6f)
        assertEquals(eclipse + (solar - eclipse) * response,
            SpaceLighting.stepSpaceIblExponent(eclipse, solar, tau), 1e-6f)
        assertEquals(0.45f, SpaceLighting.targetSpaceIblExponent(0.5f, 0f), 1e-6f)
        assertEquals(-0.10f, SpaceLighting.targetSpaceIblExponent(1f, 0.5f), 1e-6f)
        assertEquals(-0.75f, SpaceLighting.targetSpaceIblExponent(1f, 1f), 0f)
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
    fun landmarkPointLightsMatchTheirColorsRadiiAndFadeRanges() {
        fun checkLandmark(
            body: Body, anchor: Vec, tint: Int, peak: Float, radius: Float,
            fadeStart: Double = 18.0, maxRange: Double = 30.0,
        ) {
            val origin = body.at(0.0).center + SurfaceGeometry.rotation(body, 0.0).rotate(anchor * body.radius)
            fun lightAt(distance: Double) =
                SpaceLighting.evaluate(flightAt(origin + Vec.UP * distance)).landmarkLight

            val near = lightAt(0.0)
            assertNotNull("Expected light at ${body.id}", near)
            assertEquals(body.id, near!!.bodyId)
            assertEquals(0.0, (near.worldPosition - origin).length, 1e-6)
            assertEquals(body.id, RgbColor.fromHex(tint), near.color)
            assertEquals(body.id, radius, near.attenuationRadius, 0f)
            assertEquals(body.id, peak, near.intensity, 0f)
            assertEquals(body.id, peak, lightAt(fadeStart)!!.intensity, 0f)
            val mid = lightAt((fadeStart + maxRange) / 2.0)
            assertEquals(body.id, peak / 2f, mid!!.intensity, 0.01f)
            assertNull("Expected ${body.id} light off at ${maxRange}m", lightAt(maxRange))
        }

        checkLandmark(Solar.twilight, SpaceLighting.TWILIGHT_LAMP_ANCHOR, 0xffbe68, 2400f, 16f)
        checkLandmark(Solar.rose, SpaceLighting.ROSE_DOME_ANCHOR, 0xfff0dc, 1350f, 14f)
        checkLandmark(Solar.well, SpaceLighting.WELL_CURB_ANCHOR, 0xffe19c, 1600f, 18f)
        checkLandmark(
            Solar.station, SpaceLighting.STATION_DECK_ANCHOR, 0xffd8a4, 120_000f, 28f,
            fadeStart = 36.0, maxRange = 46.0,
        )

        val stationApproach = ShipFlightPhysics.approachingBody(Solar.station, 28.0)
        val stationLight = SpaceLighting.evaluate(stationApproach).landmarkLight
        assertNotNull("Station deck light should illuminate the terrace on approach", stationLight)
        assertEquals(Solar.station.id, stationLight!!.bodyId)
        assertTrue(stationLight.intensity in 108_000f..120_000f)
    }

    @Test
    fun cockpitLightingReactsToThrustRetroBrakeAndTractorBeam() {
        val basePos = Vec(0.0, 450.0, 0.0)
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
}
