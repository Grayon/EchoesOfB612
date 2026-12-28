package com.b612.echoes

import com.b612.echoes.physics.Vec
import com.b612.echoes.scene.GestureDemoMode
import com.b612.echoes.scene.GestureDemoMode.*
import com.b612.echoes.scene.WireframeHandAnimator.evaluate
import com.b612.echoes.scene.WireframeHandDemoFrame
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class WireframeHandAnimatorTest {
    private fun period(mode: GestureDemoMode) = when (mode) {
        LEFT_THROTTLE -> 5.2
        RIGHT_THUMBS_UP, RIGHT_FLOATING_ORB -> 4.0
        LEFT_PALM_MENU, SURFACE_TELEPORT -> 3.4
    }

    private fun samples(mode: GestureDemoMode) =
        List(401) { evaluate(mode, it * period(mode) / 400).also { frame -> checkFrame(mode, frame) } }

    private fun checkFrame(mode: GestureDemoMode, frame: WireframeHandDemoFrame) = with(frame) {
        assertEquals(mode == LEFT_THROTTLE || mode == LEFT_PALM_MENU, isLeft)
        assertFalse(highlightThumb)
        assertEquals(mode == RIGHT_FLOATING_ORB, orbVisible)
        assertTrue(handOffset.length < .20)
        assertEquals(1.0, (handRotation.xyz dot handRotation.xyz) + handRotation.w * handRotation.w, 1e-10)
        assertEquals(5, fingerCurls.size)
        assertTrue(fingerCurls.all { it in 0f..1f })
        assertFalse("Upright thumb in $mode", fingerCurls[0] < .25f && (1..4).all { fingerCurls[it] > .75f })
        assertTrue(thumbAbduct in 0f..1f)
        if (mode == LEFT_THROTTLE || mode == RIGHT_THUMBS_UP || mode == SURFACE_TELEPORT) {
            assertArrayEquals(floatArrayOf(.75f, .94f, .96f, .96f, .94f), fingerCurls, 0f)
            assertEquals(.18f, thumbAbduct, 0f)
        }
        assertTrue(throttlePhase in -1f..1f)
        assertTrue(liftPhase in 0f..1f)
        assertTrue(strafePhase in -1f..1f)
        assertTrue(joystickTilt.x in -1.0..1.0 && joystickTilt.y in -1.0..1.0)
        assertEquals(0.0, joystickTilt.z, 0.0)
        assertTrue(orbKnobOffset.length <= .052001)
        assertTrue(palmMenuPopup in 0f..1f && teleportArcAlpha in 0f..1f && teleportFlash in 0f..1f)
        if (mode != LEFT_THROTTLE) {
            assertEquals(0f, liftPhase, 0f)
            assertEquals(0f, throttlePhase, 0f)
            assertEquals(0f, strafePhase, 0f)
        }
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
            val start = evaluate(mode, 0.0)
            assertEquals(start, evaluate(mode, duration))
            assertEquals(start, evaluate(mode, -duration))
            // Cross the seam in both directions, including the samples on either side.
            var previous = evaluate(mode, -duration / 1000)
            for (i in 0..1001) {
                val t = i * duration / 1000
                val current = evaluate(mode, t)
                checkFrame(mode, current)
                assertEquals(evaluate(mode, t - duration), current)
                assertEquals(current, evaluate(mode, t + duration))
                assertTrue((current.handOffset - previous.handOffset).length < .004)
                assertTrue((current.orbKnobOffset - previous.orbKnobOffset).length < .004)
                val a = previous.handRotation
                val b = current.handRotation
                assertTrue((a.xyz dot b.xyz) + a.w * b.w > .999)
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
                val frame = evaluate(mode, t)
                checkFrame(mode, frame)
                assertEquals(evaluate(mode, t % period(mode)), frame)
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
            assertNotEquals(frame.hashCode(), other.hashCode())
            assertEquals(frame, evaluate(mode, 1.2))
        }
        val lifted = evaluate(LEFT_THROTTLE, .7)
        val withoutLift = lifted.copy(liftPhase = 0f)
        assertNotEquals(lifted, withoutLift)
        assertNotEquals(lifted.hashCode(), withoutLift.hashCode())
        val strafed = evaluate(LEFT_THROTTLE, 3.15)
        val withoutStrafe = strafed.copy(strafePhase = 0f)
        assertNotEquals(strafed, withoutStrafe)
        assertNotEquals(strafed.hashCode(), withoutStrafe.hashCode())
    }

    @Test fun throttleFistDemonstratesSixAxisOmnidirectionalPullsFromOrigin() {
        val frames = samples(LEFT_THROTTLE)
        for (f in listOf(frames.first(), frames.last())) {
            assertEquals(Vec.ZERO, f.handOffset)
            assertEquals(0f, f.liftPhase, 0f)
            assertEquals(0f, f.throttlePhase, 0f)
            assertEquals(0f, f.strafePhase, 0f)
        }
        for (f in frames) {
            assertTrue(f.handRotation.rotate(Vec.FORWARD * -1.0).y < -.9)
            assertTrue(f.handRotation.rotate(Vec.UP).z < -.8)
            assertTrue(listOf(f.liftPhase, f.throttlePhase, f.strafePhase).count { it != 0f } <= 1)
            assertEquals(.066 * f.strafePhase, f.handOffset.x, 1e-8)
            assertEquals(.068 * f.liftPhase, f.handOffset.y, 1e-8)
            assertEquals(-.072 * f.throttlePhase, f.handOffset.z, 1e-8)
        }
        val lift = frames.indexOfFirst { it.liftPhase > .99f && it.handOffset.y > .067 }
        val push = frames.indexOfFirst { it.throttlePhase > .99f && it.handOffset.z < -.071 }
        val strafe = frames.indexOfFirst { it.strafePhase > .99f && it.handOffset.x > .065 }
        val pull = frames.indexOfFirst { it.throttlePhase < -.99f && it.handOffset.z > .071 }
        assertTrue(lift > 0 && push > lift && strafe > push && pull > strafe)
        assertTrue(frames.subList(lift, push).any { it.handOffset == Vec.ZERO })
        assertTrue(frames.subList(push, strafe).any { it.handOffset == Vec.ZERO })
        assertTrue(frames.subList(strafe, pull).any { it.handOffset == Vec.ZERO })
        assertEquals(1f, frames.maxOf { it.liftPhase }, 0f)
        assertEquals(1f, frames.maxOf { it.throttlePhase }, 0f)
        assertEquals(1f, frames.maxOf { it.strafePhase }, 0f)
        assertEquals(-1f, frames.minOf { it.throttlePhase }, 0f)
    }

    @Test fun mirroredRightFistTranslatesLeftRightUpDownWithCompass() {
        val frames = samples(RIGHT_THUMBS_UP)
        val leftGrip = evaluate(LEFT_THROTTLE, 0.0).handRotation
        val rightGrip = frames.first().handRotation
        fun mirror(v: Vec) = Vec(-v.x, v.y, v.z)
        for (axis in listOf(Vec.RIGHT, Vec.UP, Vec.FORWARD)) {
            val mirrored = mirror(leftGrip.rotate(mirror(axis)))
            assertEquals(0.0, (rightGrip.rotate(axis) - mirrored).length, 1e-9)
        }
        assertEquals(Vec.ZERO, frames.first().handOffset)
        for (f in frames) {
            assertEquals(rightGrip, f.handRotation)
            assertEquals(f.joystickTilt * .052, f.handOffset)
            assertEquals(0.0, f.handOffset.z, 0.0)
            assertTrue(f.handOffset.x == 0.0 || f.handOffset.y == 0.0)
        }
        val left = frames.indexOfFirst { it.handOffset.x == -.052 }
        val right = frames.indexOfFirst { it.handOffset.x == .052 }
        val up = frames.indexOfFirst { it.handOffset.y == .052 }
        val down = frames.indexOfFirst { it.handOffset.y == -.052 }
        assertTrue(left > 0 && right > left && up > right && down > up)
        assertEquals(Vec.ZERO, frames.last().joystickTilt)
        assertEquals(Vec.ZERO, frames.last().handOffset)
    }

    @Test fun orbApproachCupLiftRightForwardReleaseAndSpringReturn() {
        val frames = samples(RIGHT_FLOATING_ORB)
        val ready = frames.first()
        assertFalse(ready.orbGrabbed)
        assertTrue(ready.fingerCurls.all { it < .12f })
        val held = frames.filter { it.orbGrabbed }
        val contact = held.first().handOffset
        assertTrue(ready.handOffset.length > contact.length + .045)
        val approach = frames.takeWhile { !it.orbGrabbed }
        assertTrue(approach.all { it.orbKnobOffset == Vec.ZERO })
        assertTrue(approach.any {
            it.fingerCurls.all { curl -> curl < .12f } &&
                (it.handOffset - ready.handOffset).length > .03
        })
        assertEquals(Vec.ZERO, held.first().orbKnobOffset)
        for (f in held) {
            assertTrue(f.fingerCurls[0] in 0.55f..0.75f && f.fingerCurls[1] in 0.55f..0.75f)
            assertTrue(f.thumbAbduct < ready.thumbAbduct)
            assertTrue((2..4).all { f.fingerCurls[it] > f.fingerCurls[1] })
            assertEquals(0.0, (f.handOffset - f.orbKnobOffset - contact).length, 1e-9)
        }
        for (f in frames) {
            val p = f.orbKnobOffset
            assertTrue(listOf(p.x, p.y, p.z).count { it != 0.0 } <= 1)
        }
        val up = held.indexOfFirst { it.orbKnobOffset.y == .052 }
        val right = held.indexOfFirst { it.orbKnobOffset.x == .052 }
        val forward = held.indexOfFirst { it.orbKnobOffset.z == -.052 }
        assertTrue(up > 0 && right > up && forward > right)
        val released = frames.drop(frames.indexOfLast { it.orbGrabbed } + 1)
        assertEquals(frames.size, approach.size + held.size + released.size)
        assertTrue(released.first().orbKnobOffset.z < -.05)
        assertTrue(released.any { it.fingerCurls.all { curl -> curl < .12f } && it.orbKnobOffset.z < -.01 })
        assertTrue(released.any { it.orbKnobOffset.z in 0.001..0.004 })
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

    @Test fun surfaceFistWalksForwardThenTurnsLeftAndRightOnTheHorizontalPlane() {
        val frames = samples(SURFACE_TELEPORT)
        assertEquals(Vec.ZERO, frames.first().handOffset)
        val grip = evaluate(RIGHT_THUMBS_UP, 0.0).handRotation
        for (f in frames) {
            assertEquals(grip, f.handRotation)
            assertEquals(0.0, f.handOffset.y, 0.0)
            assertEquals(-.062 * f.teleportArcAlpha, f.handOffset.z, 1e-8)
            assertEquals(.052 * f.teleportFlash, abs(f.handOffset.x), 1e-8)
            assertTrue(f.teleportArcAlpha == 0f || f.teleportFlash == 0f)
        }
        val walk = frames.indexOfFirst { it.handOffset.z == -.062 && it.teleportArcAlpha > .95f }
        val left = frames.indexOfFirst { it.handOffset.x == -.052 && it.teleportFlash > .95f }
        val right = frames.indexOfFirst { it.handOffset.x == .052 && it.teleportFlash > .95f }
        assertTrue(walk > 0 && left > walk && right > left)
        assertTrue(frames.subList(walk, left).any { it.handOffset == Vec.ZERO })
        assertEquals(Vec.ZERO, frames.last().handOffset)
        assertEquals(frames.first(), frames.last())
    }
}
