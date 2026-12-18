package com.b612.echoes

import com.b612.echoes.physics.SaharaRig
import com.b612.echoes.physics.ShipFlightPhysics
import com.b612.echoes.physics.Vec
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class SaharaRigTest {
    @Test fun assetExportsOneRigidPairPerCorner() {
        val glb = ByteBuffer.wrap(File("src/main/assets/sahara/Sahara.glb").readBytes())
            .order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x46546c67, glb.int)
        assertEquals(2, glb.int)
        assertEquals(glb.capacity(), glb.int)
        val json = ByteArray(glb.int)
        assertEquals(0x4e4f534a, glb.int)
        glb.get(json)
        val document = String(json, Charsets.UTF_8)
        // The first "nodes" in a Blender export contains root indices.
        val nodes = document.substringAfter("\"nodes\":[{").substringBefore("}]")
        val names = Regex("\"name\":\"([^\"]+)\"").findAll(nodes).map { it.groupValues[1] }.toList()
        assertEquals(4, SaharaRig.legs.map { it.tag }.distinct().size)
        for (leg in SaharaRig.legs) for (part in listOf("Oleo", "Ski")) {
            assertEquals(part + leg.tag, 1, names.count { it == part + leg.tag })
        }
        assertTrue(names.containsAll(listOf("PortDoor", "StarDoor", "Harbor", "Cabin")))
    }

    @Test fun angledTravelKeepsEveryFootCloseToItsSocketAtCruise() {
        val t = SaharaRig.stroke(22.0, 0.0)
        val deck = -ShipFlightPhysics.EYE_CLEARANCE
        for (leg in SaharaRig.legs) {
            assertEquals(deck, leg.axle.y - .15, 1e-7)
            assertEquals(1.43, leg.mount.y - leg.axle.y, 1e-7)
            val folded = leg.axle + leg.travel * t
            assertEquals(.1716, leg.mount.y - folded.y, 1e-7)
            assertTrue((leg.mount - folded).length < .19)
            assertTrue(kotlin.math.abs(folded.x) < kotlin.math.abs(leg.axle.x))
            val offset = leg.travel * (t * SaharaRig.SLEEVE_RATIO)
            assertTrue(offset.length in 0.77..0.80)
            assertEquals(0.0, (offset cross (folded - leg.axle)).length, 1e-7)
        }
        assertEquals(0.0, SaharaRig.legs.map { it.travel.copy(y = 0.0) }.reduce(Vec::plus).length, 1e-7)
    }

    @Test fun approachAndTouchdownShareASingleBoundedStroke() {
        assertEquals(0.0, SaharaRig.stroke(7.0, 0.0), 0.0)
        assertEquals(.34, SaharaRig.stroke(0.0, .34) * SaharaRig.LEG_GAP, 1e-8)
        val cruise = SaharaRig.stroke(100.0, 0.0)
        assertEquals(cruise, SaharaRig.stroke(22.0, .34), 0.0)
        for (impact in listOf(0.0, .05, .34)) {
            var previous = 0.0
            for (i in -20..260) {
                val travel = SaharaRig.stroke(i / 10.0, impact)
                assertTrue(travel in previous..cruise)
                previous = travel
            }
        }
    }
}
