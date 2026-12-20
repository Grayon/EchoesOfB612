package com.b612.echoes

import com.b612.echoes.physics.Vec
import com.b612.echoes.scene.TeleportArc
import kotlin.math.sqrt
import org.junit.Assert.*
import org.junit.Test

class SurfaceGuidanceArcTest {
    private fun near(expected: Vec, actual: Vec, tolerance: Double = 1e-9) =
        assertEquals(0.0, (actual - expected).length, tolerance)

    @Test fun endpointsMatchStartAndEndExactly() {
        val cases = listOf(
            Vec.ZERO to Vec(0.0, 0.0, -2.0),
            Vec(0.18, -0.26, -0.33) to Vec(1.4, -1.395, -4.8),
            Vec(0.0, -0.26, 0.0) to Vec(-2.5, 0.45, -3.0),
            Vec(0.5, -0.2, -0.4) to Vec(0.5, -0.2, -0.4),
        )
        for ((start, end) in cases) {
            assertEquals(start, TeleportArc.point(start, end, 0.0))
            assertEquals(end, TeleportArc.point(start, end, 1.0))
            assertEquals(start, TeleportArc.point(start, end, -0.25))
            assertEquals(end, TeleportArc.point(start, end, 1.5))
        }
    }

    @Test fun apexScalesWithDistanceAndStaysLowAcrossAllRanges() {
        val start = Vec.ZERO
        val expectedByDistance = listOf(
            1.0 to 0.08,
            2.0 to 0.13,
            5.0 to 0.30,
            10.0 to 0.30,
        )
        for ((distance, expectedApex) in expectedByDistance) {
            val end = Vec(0.0, 0.0, -distance)
            val apex = TeleportArc.apexLift(start, end)
            assertEquals("distance=$distance", expectedApex, apex, 1e-9)
            assertTrue("distance=$distance exceeded 0.34m cap: $apex", apex <= 0.34)
            if (distance <= 2.0) {
                assertTrue("short range distance=$distance exceeded 0.16m: $apex", apex <= 0.16)
            }
            val mid = TeleportArc.point(start, end, 0.5)
            near(Vec(0.0, expectedApex, -distance * 0.5), mid)
        }

        // Realistic standing VR pose: hand at y = -0.26m, flat ground reticle at y = -1.395m.
        // The arc must never arch up near eye level (y = 0.0m) across 1m..10m aim distances.
        val hand = Vec(0.18, -0.26, -0.33)
        for (distance in listOf(1.0, 2.0, 5.0, 10.0)) {
            val ground = Vec(hand.x, -1.395, hand.z - distance)
            for (step in 0..40) {
                val p = TeleportArc.point(hand, ground, step / 40.0)
                assertTrue("Arc intruded near eye level at d=$distance, t=${step / 40.0}: y=${p.y}", p.y < -0.20)
            }
        }
    }

    @Test fun apexAndCurveExhibitSmoothMonotonicity() {
        val distances = listOf(0.0, 0.5, 1.0, 1.5, 2.0, 2.5, 3.0, 4.0, 4.5, 5.0, 7.5, 10.0)
        val apexes = distances.map { d -> TeleportArc.apexLift(Vec.ZERO, Vec(d * 0.6, 0.0, -d * 0.8)) }
        for (i in 1 until apexes.size) {
            assertTrue("Apex decreased from ${distances[i - 1]}m to ${distances[i]}m", apexes[i] >= apexes[i - 1])
        }
        assertTrue(TeleportArc.apexLift(Vec.ZERO, Vec(0.0, 0.0, -1.5)) < TeleportArc.apexLift(Vec.ZERO, Vec(0.0, 0.0, -2.0)))
        assertTrue(TeleportArc.apexLift(Vec.ZERO, Vec(0.0, 0.0, -2.0)) < TeleportArc.apexLift(Vec.ZERO, Vec(0.0, 0.0, -3.0)))
        assertTrue(TeleportArc.apexLift(Vec.ZERO, Vec(0.0, 0.0, -3.0)) < TeleportArc.apexLift(Vec.ZERO, Vec(0.0, 0.0, -4.0)))
        assertTrue(TeleportArc.apexLift(Vec.ZERO, Vec(0.0, 0.0, -4.0)) < TeleportArc.apexLift(Vec.ZERO, Vec(0.0, 0.0, -5.0)))

        val start = Vec(0.18, -0.26, -0.33)
        val end = Vec(2.58, -1.16, -3.53) // 4.0 m horizontal distance
        val horizDir = Vec(end.x - start.x, 0.0, end.z - start.z).unit()
        val apex = TeleportArc.apexLift(start, end)
        val steps = TeleportArc.DASH_COUNT
        val points = List(steps + 1) { i -> TeleportArc.point(start, end, i.toDouble() / steps) }

        var prevProgress = -1.0
        var prevTangent: Vec? = null
        for (i in 0..steps) {
            val t = i.toDouble() / steps
            val p = points[i]
            val progress = (p - start) dot horizDir
            assertTrue("Horizontal progress must strictly increase at step $i", progress > prevProgress)
            prevProgress = progress

            val chordY = start.y + (end.y - start.y) * t
            val lift = p.y - chordY
            val mirror = TeleportArc.point(start, end, 1.0 - t)
            val mirrorLift = mirror.y - (start.y + (end.y - start.y) * (1.0 - t))
            assertEquals(lift, mirrorLift, 1e-9)

            if (i > 0) {
                val prevT = (i - 1).toDouble() / steps
                val prevLift = points[i - 1].y - (start.y + (end.y - start.y) * prevT)
                if (t <= 0.5) {
                    assertTrue("Lift must rise on [0, 0.5] at step $i", lift > prevLift)
                } else if (prevT >= 0.5) {
                    assertTrue("Lift must fall on [0.5, 1.0] at step $i", lift < prevLift)
                }

                val tangent = (p - points[i - 1]).unit()
                prevTangent?.let { prev ->
                    assertTrue("Adjacent segments should bend smoothly (dot=${prev dot tangent})", (prev dot tangent) > 0.99)
                }
                prevTangent = tangent
            }
        }
        val midChordY = (start.y + end.y) * 0.5
        assertEquals(apex, points[steps / 2].y - midChordY, 1e-9)
    }

    @Test fun downhillAndUphillSlopesClearTerrainWithoutBallooning() {
        val start = Vec(0.0, -0.26, 0.0)
        for (distance in listOf(1.0, 2.0, 5.0, 10.0)) {
            val flat = TeleportArc.apexLift(start, Vec(0.0, start.y, -distance))
            val gentleDownhill = TeleportArc.apexLift(start, Vec(0.0, start.y - 0.6, -distance))
            val steepDownhill = TeleportArc.apexLift(start, Vec(0.0, start.y - 3.0, -distance))
            assertEquals(flat, gentleDownhill, 1e-9)
            assertEquals(flat, steepDownhill, 1e-9)
            assertTrue(steepDownhill <= 0.30)

            val gentleUphill = TeleportArc.apexLift(start, Vec(0.0, start.y + 0.25, -distance))
            val mediumUphill = TeleportArc.apexLift(start, Vec(0.0, start.y + 0.5, -distance))
            val steepUphill = TeleportArc.apexLift(start, Vec(0.0, start.y + 2.0, -distance))
            assertTrue("Uphill should add gentle clearance at d=$distance", gentleUphill > flat)
            assertTrue(mediumUphill >= gentleUphill)
            assertTrue(steepUphill >= mediumUphill)
            assertTrue("Uphill apex must stay capped <= 0.34m at d=$distance", steepUphill <= 0.34)
        }

        // Gentle short-range uphill still remains compact.
        assertTrue(TeleportArc.apexLift(start, Vec(0.0, start.y + 0.3, -1.0)) <= 0.16)
        assertTrue(TeleportArc.apexLift(start, Vec(0.0, start.y + 0.3, -1.5)) <= 0.16)

        // Smallest miniature planet (R = 12m, standing eye 1.43m above surface -> center at y = -13.43m).
        // Verify downhill curvature across 2m, 5m, 10m clears the convex sphere cleanly.
        val planetRadius = 12.0
        val center = Vec(0.0, -(planetRadius + 1.43), 0.0)
        val hand = Vec(0.0, -0.26, -0.33)
        for (aimDist in listOf(2.0, 5.0, 10.0)) {
            val rayDir = (Vec(0.0, 0.0, -aimDist) - center).unit()
            val landing = center + rayDir * (planetRadius + 0.035)
            for (i in 1 until TeleportArc.DASH_COUNT) {
                val p = TeleportArc.point(hand, landing, i.toDouble() / TeleportArc.DASH_COUNT)
                val radialDist = sqrt((p.x - center.x) * (p.x - center.x) +
                    (p.y - center.y) * (p.y - center.y) +
                    (p.z - center.z) * (p.z - center.z))
                assertTrue("Arc clipped convex mini-planet at d=$aimDist, i=$i: r=$radialDist", radialDist > planetRadius + 0.02)
                assertTrue("Arc rose near eye level at d=$aimDist, i=$i: y=${p.y}", p.y < -0.20)
            }
        }
    }

    @Test fun dashTaperIsSymmetricAndRefinedAtEnds() {
        assertEquals(18, TeleportArc.DASH_COUNT)
        assertEquals(0.0065, TeleportArc.DASH_THICKNESS, 1e-9)

        val endThickness = TeleportArc.dashThicknessScale(0.5 / TeleportArc.DASH_COUNT)
        val midThickness = TeleportArc.dashThicknessScale(0.5)
        assertTrue(endThickness in 0.5..0.7)
        assertEquals(1.0, midThickness, 1e-9)
        assertTrue(endThickness < midThickness)

        val endFill = TeleportArc.dashFillRatio(0.5 / TeleportArc.DASH_COUNT)
        val midFill = TeleportArc.dashFillRatio(0.5)
        assertTrue(endFill in 0.5..0.65)
        assertTrue(midFill in 0.65..0.72)
        assertTrue(endFill < midFill)

        for (i in 0 until TeleportArc.DASH_COUNT) {
            val t = (i + 0.5) / TeleportArc.DASH_COUNT
            assertEquals(
                TeleportArc.dashThicknessScale(t),
                TeleportArc.dashThicknessScale(1.0 - t),
                1e-9,
            )
            assertEquals(
                TeleportArc.dashFillRatio(t),
                TeleportArc.dashFillRatio(1.0 - t),
                1e-9,
            )
        }
    }
}
