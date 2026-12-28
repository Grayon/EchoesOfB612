package com.b612.echoes

import com.b612.echoes.model.Signals
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.scene.ConstellationGeometry
import com.b612.echoes.scene.LightMesh
import org.junit.Assert.*
import org.junit.Test

class ConstellationGeometryTest {
    private val ids = Signals.primary.map { it.id } + Solar.shadow.id
    private fun figure(id: String) = LightMesh().apply { ConstellationGeometry.build(id, this) }

    @Test fun sixAwakeningsAndScarfHaveDistinctStableMeshesForTheTwoShows() {
        assertEquals(7, ids.map { ConstellationGeometry.key(it) }.distinct().size)
        val figures = ids.map { figure(it).positions }
        assertEquals(7, figures.distinct().size)
        ids.forEachIndexed { i, id -> assertEquals(id, figures[i], figure(id).positions) }
    }

    @Test fun allSculpturesOccupyVolumeAndStayInsideTheSharedPoseEnvelope() {
        for (id in ids) {
            val points = figure(id).positions
            assertTrue(id, points.all { it.length.isFinite() && it.length <= 1.1 })
            assertTrue(id, points.maxOf { it.length } >= .85)
            assertTrue(id, points.maxOf { it.x } - points.minOf { it.x } > 1.0)
            assertTrue(id, points.maxOf { it.y } - points.minOf { it.y } > .8)
            assertTrue(id, points.maxOf { it.z } - points.minOf { it.z } > .6)
        }
    }

    @Test fun allStrokeFacesAreNonDegenerateAndFitWithinTheTriangleBudget() {
        for (id in ids) {
            val mesh = figure(id)
            assertTrue(id, mesh.indices.size / 3 in 1..1600)
            assertEquals(id, 0, mesh.indices.size % 3)
            assertEquals(id, mesh.positions.size, mesh.brightnessU.size)
            assertTrue(id, mesh.brightnessU.all { it in 0f..1f })
            for (i in mesh.indices.indices step 3) {
                val a = mesh.positions[mesh.indices[i]]
                val b = mesh.positions[mesh.indices[i + 1]]
                val c = mesh.positions[mesh.indices[i + 2]]
                assertTrue(id, ((b - a) cross (c - a)).length > 1e-10)
            }
        }
    }
}
