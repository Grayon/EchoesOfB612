package com.b612.echoes

import com.b612.echoes.physics.Vec
import com.b612.echoes.scene.GestureDemoMode
import com.b612.echoes.scene.GestureDemoMode.*
import com.b612.echoes.scene.WireframeHandAnimator.evaluate
import com.b612.echoes.scene.WireframeHandDemoFrame
import kotlin.math.abs
import kotlin.math.atan2
import org.junit.Assert.*
import org.junit.Test

class WireframeHandAnimatorTest {
    private fun period(mode: GestureDemoMode) = when (mode) {
        LEFT_THROTTLE -> 3.6
        RIGHT_THUMBS_UP, RIGHT_FLOATING_ORB -> 4.0
        LEFT_PALM_MENU, SURFACE_TELEPORT -> 3.4
    }

    private fun samples(mode: GestureDemoMode) =
        List(401) { evaluate(mode, it * period(mode) / 400) }

    private fun checkFrame(mode: GestureDemoMode, frame: WireframeHandDemoFrame) = with(frame) {
        assertEquals(mode == LEFT_THROTTLE || mode == LEFT_PALM_MENU, isLeft)
        assertEquals(mode == RIGHT_THUMBS_UP || mode == SURFACE_TELEPORT, highlightThumb)
        assertEquals(mode == RIGHT_FLOATING_ORB, orbVisible)
        assertTrue(handOffset.length < .20)
        assertEquals(1.0, (handRotation.xyz dot handRotation.xyz) + handRotation.w * handRotation.w, 1e-10)
        assertEquals(5, fingerCurls.size)
        assertTrue(fingerCurls.all { it in 0f..1f })
        assertTrue(thumbAbduct in 0f..1f)
        assertTrue(throttlePhase in -1f..1f)
        assertTrue(joystickTilt.x in -1.0..1.0 && joystickTilt.y in -1.0..1.0)
        assertEquals(0.0, joystickTilt.z, 0.0)
        assertTrue(orbKnobOffset.length <= .052001)
        assertTrue(palmMenuPopup in 0f..1f && teleportArcAlpha in 0f..1f && teleportFlash in 0f..1f)
        if (mode != LEFT_THROTTLE) assertEquals(0f, throttlePhase, 0f)
        if (mode != RIGHT_THUMBS_UP) assertEquals(Vec.ZERO, joystickTilt)
        if (!orbVisible) {
            assertFalse(orbGrabbed)
            assertEquals(Vec.ZERO, orbKnobOffset)
        }
        if (mode != LEFT_PALM_MENU) assertEquals(0f, palmMenuPopup, 0f)
        if (mode != SURFACE_TELEPORT) {
            assertEquals(0f, teleportArcAlpha, 0f)
            assertEquals(0f, teleportFlash, 0f)
        }
    }

    @Test fun loopsAreBoundedContinuousAndPeriodicInBothTimeDirections() {
        for (mode in GestureDemoMode.entries) {
            val duration = period(mode)
            var previous = evaluate(mode, 0.0)
            for (i in 0..1000) {
                val t = i * duration / 1000
                val current = evaluate(mode, t)
                checkFrame(mode, current)
                assertEquals(evaluate(mode, t - duration), current)
                assertEquals(current, evaluate(mode, t + duration))
                assertTrue((current.handOffset - previous.handOffset).length < .004)
                assertTrue((current.orbKnobOffset - previous.orbKnobOffset).length < .004)
                val a = previous.handRotation
                val b = current.handRotation
                assertTrue(abs((a.xyz dot b.xyz) + a.w * b.w) > .999)
                for (finger in 0..4) {
                    assertTrue(abs(current.fingerCurls[finger] - previous.fingerCurls[finger]) < .04f)
                }
                previous = current
            }
        }
    }

    @Test fun nonFiniteTimeRestartsAndLargeTimesStayValid() {
        for (mode in GestureDemoMode.entries) {
            for (t in listOf(Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)) {
                assertEquals(evaluate(mode, 0.0), evaluate(mode, t))
            }
            for (t in listOf(-Double.MAX_VALUE, -1e12, -1e-12, 0.0, 1e12, Double.MAX_VALUE)) {
                checkFrame(mode, evaluate(mode, t))
            }
        }
    }

    @Test fun framesOwnTheirCurlArraysAndCompareByContent() {
        for (mode in GestureDemoMode.entries) {
            val frame = evaluate(mode, 1.2)
            val other = evaluate(mode, 1.2)
            assertNotSame(frame.fingerCurls, other.fingerCurls)
            assertEquals(frame, other)
            assertEquals(frame.hashCode(), other.hashCode())
            other.fingerCurls[2] = 0f
            assertNotEquals(frame, other)
            assertEquals(frame, evaluate(mode, 1.2))
        }
    }

    @Test fun throttleFistPushesThenPullsAlongOneRail() {
        val frames = samples(LEFT_THROTTLE)
        assertEquals(Vec.ZERO, frames.first().handOffset)
        for (f in frames) {
            assertArrayEquals(floatArrayOf(.75f, .94f, .96f, .96f, .94f), f.fingerCurls, 0f)
            assertEquals(.18f, f.thumbAbduct, 0f)
            assertTrue(f.handRotation.rotate(Vec.FORWARD * -1.0).y < -.9)
            assertTrue(f.handRotation.rotate(Vec.UP).z < -.8)
            assertEquals(0.0, (f.handOffset - Vec.FORWARD * (.075 * f.throttlePhase)).length, 1e-8)
        }
        val push = frames.indexOfFirst { it.throttlePhase > .99f && it.handOffset.z < -.074 }
        val pull = frames.indexOfFirst { it.throttlePhase < -.99f && it.handOffset.z > .074 }
        assertTrue(push > 0 && pull > push)
    }

    @Test fun thumbsUpTiltsTheActualThumbWithTheCompassInPilotOrder() {
        val frames = samples(RIGHT_THUMBS_UP)
        val neutral = frames.first().handRotation
        assertEquals(0.0, (neutral.rotate(Vec.UP) - Vec.FORWARD).length, 1e-9)
        assertEquals(0.0, (neutral.rotate(Vec.FORWARD) - Vec.RIGHT).length, 1e-9)
        for (f in frames) {
            assertTrue(f.fingerCurls[0] < .1f && f.thumbAbduct > .8f)
            assertTrue((1..4).all { f.fingerCurls[it] > .85f })
            val thumb = f.handRotation.rotate(Vec.RIGHT)
            assertEquals(f.joystickTilt.x * .65, atan2(thumb.x, thumb.y), 1e-9)
            assertEquals(f.joystickTilt.y * .65, atan2(thumb.z, thumb.y), 1e-9)
        }
        val tilt = frames.map { it.joystickTilt }
        val left = tilt.indexOfFirst { it.x < -.95 }
        val right = tilt.indexOfFirst { it.x > .95 }
        val back = tilt.indexOfFirst { it.y > .95 }
        val forward = tilt.indexOfFirst { it.y < -.95 }
        assertTrue(left > 0 && right > left && back > right && forward > back)
        assertEquals(Vec.ZERO, tilt.last())
    }

    @Test fun orbMovesWithTheGripThenSpringsBackAfterRelease() {
        val frames = samples(RIGHT_FLOATING_ORB)
        val ready = frames.first()
        assertFalse(ready.orbGrabbed)
        assertTrue(ready.fingerCurls.all { it < .12f })
        val held = frames.filter { it.orbGrabbed }
        val contact = held.first().handOffset
        assertTrue(ready.handOffset.length > contact.length + .045)
        for (f in held) {
            assertTrue(f.fingerCurls.all { it in 0.60f..0.85f })
            assertEquals(0.0, (f.handOffset - f.orbKnobOffset - contact).length, 1e-9)
        }
        val up = held.indexOfFirst { it.orbKnobOffset.y > .05 }
        val right = held.indexOfFirst { it.orbKnobOffset.x > .05 }
        val forward = held.indexOfFirst { it.orbKnobOffset.z < -.05 }
        assertTrue(up > 0 && right > up && forward > right)
        val released = frames.drop(frames.indexOfLast { it.orbGrabbed } + 1)
        assertTrue(released.first().orbKnobOffset.z < -.05)
        assertTrue(released.any { it.fingerCurls.all { curl -> curl < .12f } && it.orbKnobOffset.z < -.01 })
        assertEquals(Vec.ZERO, released.last().orbKnobOffset)
        assertEquals(ready.handOffset, released.last().handOffset)
    }

    @Test fun menuAppearsAboveAnOpenPalmOnlyAfterThePalmTurnsTowardThePilot() {
        val frames = samples(LEFT_PALM_MENU)
        val palmNormal = Vec.FORWARD * -1.0
        assertTrue(frames.first().handRotation.rotate(palmNormal).y < -.99)
        assertTrue(frames.first().handRotation.rotate(Vec.UP).z < -.99)
        assertEquals(0f, frames.first().palmMenuPopup, 0f)
        assertEquals(0f, frames.last().palmMenuPopup, 0f)
        assertTrue(frames.count { it.palmMenuPopup > .9f } > 80)
        for (f in frames) {
            assertTrue(f.fingerCurls.all { it < .15f })
            if (f.palmMenuPopup > .1f) {
                val normal = f.handRotation.rotate(palmNormal)
                assertTrue(normal.z > .9 && normal.y > 0.0)
            }
        }
    }

    @Test fun teleportAimHoldsThenOpensAllFingersForTheBlinkPulse() {
        val frames = samples(SURFACE_TELEPORT)
        for (f in frames.take(120)) {
            assertTrue(f.teleportArcAlpha > .8f && f.teleportFlash == 0f)
            assertTrue(f.fingerCurls[0] < .1f && f.thumbAbduct > .8f)
            assertTrue((1..4).all { f.fingerCurls[it] > .85f })
            val aim = f.handRotation.rotate(Vec.UP)
            assertTrue(aim.z < 0.0 && aim.y < 0.0)
        }
        val flash = frames.filter { it.teleportFlash > .8f }
        assertTrue(flash.isNotEmpty())
        for (f in flash) {
            assertTrue(f.fingerCurls.all { it < .15f })
            assertTrue(f.teleportArcAlpha < .3f)
        }
        assertTrue(frames.any { it.teleportFlash == 0f && it.teleportArcAlpha == 0f })
        assertEquals(frames.first(), frames.last())
    }
}
