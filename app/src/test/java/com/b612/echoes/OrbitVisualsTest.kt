package com.b612.echoes

import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.SurfaceGeometry
import com.b612.echoes.physics.Vec
import com.b612.echoes.scene.OrbitVisuals
import com.b612.echoes.scene.renderCompressedDistance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

class OrbitVisualsTest {
    @Test fun coronaFadesFromTheTangentCircleToZeroAtTheOuterRim() {
        for (column in 0..32) {
            val u = column / 32.0
            var last = OrbitVisuals.haloBrightness(u, 0.0)
            assertEquals(0.0, last, 0.0)
            for (row in 1..127) {
                val value = OrbitVisuals.haloBrightness(u, row / 127.0)
                assertTrue(value > last)
                last = value
            }
            assertTrue(last in .83..1.0)
        }
    }

    @Test fun apparentLimbIsTangentFromTheThermalLimitToTheOuterOrbits() {
        val r = Solar.sun.radius
        for (d in listOf(r + 4.2, Solar.station.orbit, 299.999, 300.0, 300.001, 780.0, 3100.0)) {
            val c = OrbitVisuals.limbCosine(d)
            val center = renderCompressedDistance(d)
            val radius = center * r / d
            val depth = center * c * c
            val edge = radius * c
            assertEquals(asin(r / d), atan2(edge, depth), 1e-10)
            assertEquals(radius, hypot(center - depth, edge), 1e-10)
        }
        val halo = OrbitVisuals.halo()
        // A chord joining adjacent inner vertices must clear the visible disk too.
        for (i in 2 until halo.positions.size step 2) {
            assertTrue(((halo.positions[i - 2] + halo.positions[i]) * 0.5).length > 1.0)
        }
    }

    @Test fun sphereUsesFullRadiusOutwardWindingAndSeamlessGranulation() {
        val grid = OrbitVisuals.SurfaceSphere()
        assertTrue(grid.positions.all { abs(it.length - 1.0) < 1e-9 })
        assertEquals(9024, grid.indices.size / 3)
        for (k in grid.indices.indices step 3) {
            val a = grid.positions[grid.indices[k]]
            val b = grid.positions[grid.indices[k + 1]]
            val c = grid.positions[grid.indices[k + 2]]
            assertTrue((((b - a) cross (c - a)) dot a) > 0.0)
        }
        val maps = OrbitVisuals.SurfaceMaps()
        for (pixels in listOf(maps.core, maps.convection)) {
            for (row in 0 until OrbitVisuals.HEIGHT) {
                val start = row * OrbitVisuals.WIDTH
                assertEquals(pixels[start], pixels[start + OrbitVisuals.WIDTH - 1])
            }
            val greenRange = pixels.maxOf { (it shr 8) and 255 } - pixels.minOf { (it shr 8) and 255 }
            assertTrue("Granulation lacks contrast: $greenRange", greenRange > 95)
        }
    }

    @Test fun prominencesAreRootedInTheSunAndClearTheTerrace() {
        val arches = OrbitVisuals.prominences()
        val strands = 3 * 2 // Three strands, each with two crossed strips.
        val samples = 29
        val perArch = samples * strands
        assertEquals(OrbitVisuals.ARCH_COUNT * perArch, arches.u.size)
        fun altitude(i: Int): Double {
            val center = (arches.positions[2 * i] + arches.positions[2 * i + 1]) * 0.5
            return (center.length - 1.0) * Solar.sun.radius
        }
        for (index in 0 until OrbitVisuals.ARCH_COUNT) {
            val start = index * perArch + 2 * samples
            assertTrue(altitude(start) < 0.0)
            assertTrue(altitude(start + samples / 2) in 15.0..45.0)
            assertTrue(altitude(start + samples - 1) < 0.0)
        }
        assertTrue(arches.positions.all { it.length * Solar.sun.radius < Solar.station.orbit - Solar.station.radius })
        val layers = listOf(arches, OrbitVisuals.plumes(), OrbitVisuals.halo(), OrbitVisuals.wind(false), OrbitVisuals.wind(true))
        for (layer in layers) {
            assertEquals(layer.u.size * 2, layer.positions.size)
            assertTrue(layer.indices.all { it in layer.positions.indices })
            assertTrue(layer.positions.size < 65536)
        }
        assertTrue(layers.sumOf { it.indices.size / 3 } < 18_000)
    }

    @Test fun surfaceFeaturesSweepAcrossTheTidallyLockedViewWhileSolarBearingStaysFixed() {
        val foot = Solar.station.at(0.0).center.unit() * Solar.sun.radius
        fun view(time: Double, feature: Vec): Vec {
            val relative = SurfaceGeometry.rotation(Solar.sun, time).rotate(feature) - Solar.station.at(time).center
            return SurfaceGeometry.rotation(Solar.station, time).inverse().rotate(relative).unit()
        }
        assertEquals(1.0, view(0.0, Vec.ZERO) dot view(1.0, Vec.ZERO), 1e-9)
        assertTrue((view(0.0, foot) dot view(1.0, foot)) < cos(15 * PI / 180))
        val convection = view(1.0, OrbitVisuals.convection(1.0).rotate(foot))
        val plumes = view(1.0, OrbitVisuals.spicules(1.0).rotate(foot))
        assertTrue((convection dot plumes) < cos(8 * PI / 180))
    }

    @Test fun twoWindLayersCrossInTheAntiVelocityDirectionWithoutTouchingTheDeck() {
        val dt = 0.001
        for (outer in listOf(false, true)) {
            val particles = OrbitVisuals.wind(outer)
            for (p in particles.positions) {
                val radialGap = hypot(p.x, p.z) - Solar.station.orbit
                assertTrue(if (outer) radialGap > 23.0 else radialGap < -9.0)
            }
            for (i in 0..16) {
                val t = i * Solar.station.period / 16
                val center = Solar.station.at(t).center
                val radial = center.unit() * if (outer) 260.0 else 214.0
                val seed = OrbitVisuals.windFrame(t, outer).inverse().rotate(radial)
                fun onDeck(time: Double): Vec {
                    val wind = OrbitVisuals.windFrame(time, outer).rotate(seed)
                    return SurfaceGeometry.rotation(Solar.station, time).inverse().rotate(wind - Solar.station.at(time).center)
                }
                val velocity = (onDeck(t + dt) - onDeck(t)) * (1 / dt)
                assertTrue(velocity.x in 33.0..41.0)
                assertEquals(0.0, velocity.y, 1e-6)
                assertEquals(0.0, velocity.z, 0.01)
            }
        }
    }

    @Test fun solarWindPersistsOnTheTerraceAndStopsOutsideTheWindRange() {
        for (distance in listOf(0.0, 1.65, SurfaceGeometry.berth.length, 21.0, 58.0)) {
            assertTrue(OrbitVisuals.windVisible(distance))
        }
        assertFalse(OrbitVisuals.windVisible(OrbitVisuals.WIND_RANGE))
    }
}
