package com.b612.echoes.scene

import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.Vec
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private const val HAND_SCALE = 1.45f
private const val CYAN = 0x66f0ff
private const val ICE_BLUE = 0x9cf7ff
private const val GOLD = 0xffc85a
private const val REVERSE = 0xff6842
private val FRONT = Vec(0.0, 0.0, 1.0)

/** One additive draw per rigid part. The struts have closed cross sections even edge-on. */
private fun Entity.wires(
    name: String, color: Int, intensity: Float, at: Vec = Vec.ZERO, build: Facets.() -> Unit,
) = fxModel(name, Facets().apply(build).mesh(name), color, intensity, alpha = .8f,
    blend = BlendingMode.ADD, doubleSided = false, at = at)

private fun Facets.wireSegment(a: Vec, b: Vec, thickness: Double = .0011) {
    val axis = b - a
    box((a + b) * .5, Vec(thickness, axis.length, thickness), Attitude.between(Vec.UP, axis.unit()))
}

private fun Facets.wireRing(
    center: Vec, radius: Double, normal: Vec, segments: Int = 32,
    thickness: Double = .0011, aspect: Double = 1.0,
) {
    val reference = if (abs(normal.x) > .9) Vec.UP else Vec.RIGHT
    val v = (normal cross reference).unit()
    val u = v cross normal
    fun point(i: Int): Vec {
        val angle = 2 * PI * i / segments
        return center + u * (radius * cos(angle)) + v * (radius * aspect * sin(angle))
    }
    var start = point(0)
    for (i in 1..segments) {
        val end = point(i)
        wireSegment(start, end, thickness)
        start = end
    }
}

private fun Facets.wireCagePhalanx(length: Double, radius: Double, tip: Boolean, thickness: Double) {
    val start = Vec.UP * .0008
    val end = Vec.UP * (length - if (tip) .003 else .0008)
    val distal = radius * if (tip) .69 else .91
    wireRing(start, radius, Vec.UP, 8, thickness, .86)
    wireRing(end, distal, Vec.UP, 8, thickness, .86)
    repeat(4) { i ->
        val a = PI * (.25 + i * .5)
        val rib = Vec(cos(a), 0.0, .86 * sin(a))
        wireSegment(start + rib * radius, end + rib * distal, thickness)
        if (tip) wireSegment(end + rib * distal, Vec.UP * length, thickness)
    }
}

private fun Entity.fadeControl() = OpacityControllerComponent().also { components.set(it) }

private fun Entity.show(visible: Boolean) {
    if (selfEnabled != visible) enabled = visible
}

/** A unit-length Y cylinder whose origin and endpoint are in its parent's coordinates. */
private fun Entity.stem(name: String, color: Int, radius: Float, intensity: Float) =
    fxModel(name, MeshResource.createCylinder(1f, radius), color, intensity, doubleSided = false)

private fun Entity.aimStem(offset: Vec) {
    val length = offset.length
    show(length > .001)
    if (length <= .001) return
    pose.apply {
        position = (offset * .5).vector()
        quaternion = Attitude.between(Vec.UP, offset.unit()).quat()
        scaleVector = Vector3(1f, length.toFloat(), 1f)
    }
}

/** Lengths and base positions in metres before magnification, ordered from thumb to little. */
private class Digit(val base: Vec, val radius: Double, val spread: Double, vararg val lengths: Double)

private val digits = listOf(
    Digit(Vec(.027, -.013, .009), .0095, 0.0, .029, .023, .018),
    Digit(Vec(.026, .032, .001), .0084, .10, .036, .023, .017),
    Digit(Vec(.009, .036, .000), .0087, .03, .040, .025, .018),
    Digit(Vec(-.009, .033, .001), .0082, -.04, .037, .023, .017),
    Digit(Vec(-.025, .026, .003), .0072, -.14, .029, .018, .015),
)

private fun Facets.palmCage(side: Double, bases: List<Vec>) {
    val wrist = Vec.UP * -.037
    wireRing(wrist, .026, Vec.UP, 8, .0014, .55)
    wireRing(Vec.UP * -.042, .025, Vec.UP, 8, .001, .55)
    wireRing(Vec.UP * -.052, .022, Vec.UP, 8, .0008, .55)
    repeat(4) { i ->
        val a = PI * (.25 + i * .5)
        val corner = Vec(cos(a), 0.0, .55 * sin(a))
        wireSegment(wrist + corner * .026, Vec.UP * -.052 + corner * .022)
    }

    // Both faces follow the knuckle arch and narrow towards the cuff.
    val outline = listOf(
        Vec(.022, -.037, .007), Vec(.035, -.013, .013), Vec(.034, .030, .009),
        Vec(.009, .036, .010), Vec(-.010, .033, .010), Vec(-.032, .025, .009),
        Vec(-.034, -.006, .011), Vec(-.022, -.037, .007),
    )
    fun surface(i: Int, face: Double): Vec {
        val p = outline[i % outline.size]
        return Vec(side * p.x, p.y, face * p.z)
    }
    for (i in outline.indices) {
        for (face in listOf(-1.0, 1.0)) wireSegment(surface(i, face), surface(i + 1, face))
        wireSegment(surface(i, -1.0), surface(i, 1.0), .00085)
    }
    val arch = Vec(0.0, .010, -.014)
    for (i in listOf(0, 2, 5, 7)) wireSegment(surface(i, -1.0), arch, .0008)
    for (base in bases) wireSegment(wrist + Vec.RIGHT * (base.x * .35), base, .00095)
}

private class Hand(
    val root: Entity,
    private val joints: List<List<Entity>>,
    private val thumbGlow: List<Entity>,
) {
    fun applyFrame(frame: WireframeHandDemoFrame, previous: WireframeHandDemoFrame?) {
        if (previous?.handOffset != frame.handOffset) root.pose.position = frame.handOffset.vector()
        if (previous?.handRotation != frame.handRotation) root.pose.quaternion = frame.handRotation.quat()
        if (previous?.highlightThumb != frame.highlightThumb) {
            for (glow in thumbGlow) glow.show(frame.highlightThumb)
        }
        val side = if (frame.isLeft) -1.0 else 1.0
        for (i in joints.indices) {
            val curl = frame.fingerCurls[i]
            if (previous != null && previous.fingerCurls[i] == curl &&
                (i != 0 || previous.thumbAbduct == frame.thumbAbduct)) continue
            val (base, middle, end) = joints[i]
            if (i == 0) {
                // CMC opposition turns the flexion plane across the palm. At full extension
                // the digit follows local +/-X, aligned with the animator's upright thumb.
                val flex = (curl - .02f).coerceAtLeast(0f)
                val spread = (frame.thumbAbduct / .90f) * (1.0 - flex) * PI / 2
                base.pose.quaternion = (Attitude.axisAngle(Vec.FORWARD, side * spread) *
                    Attitude.axisAngle(Vec.RIGHT, 1.34 * flex) *
                    Attitude.axisAngle(Vec.UP, -side * 1.95 * flex)).quat()
                middle.pose.quaternion = Attitude.axisAngle(Vec.RIGHT, .96 * flex).quat()
                end.pose.quaternion = Attitude.axisAngle(Vec.RIGHT, 1.05 * flex).quat()
            } else {
                val spread = side * digits[i].spread * (1.0 - curl)
                base.pose.quaternion = (Attitude.axisAngle(Vec.FORWARD, spread) *
                    Attitude.axisAngle(Vec.RIGHT, 1.46 * curl)).quat()
                middle.pose.quaternion = Attitude.axisAngle(Vec.RIGHT, 1.78 * curl).quat()
                end.pose.quaternion = Attitude.axisAngle(Vec.RIGHT, 1.09 * curl).quat()
            }
        }
    }
}

/** Keep the longitudinal rail beside the hand so both ends remain readable along the sightline. */
private class ThrottleArrow(parent: Entity, name: String, private val direction: Vec, color: Int) {
    private val arrow = parent.wires(name, color, 1.1f) {
        val tip = direction * .032
        wireSegment(direction * -.019, tip, .0025)
        for (wing in listOf(Vec.RIGHT, Vec.UP)) {
            wireSegment(tip, wing * .014, .002)
            wireSegment(tip, wing * -.014, .002)
        }
        repeat(2) { i ->
            val p = direction * (-.018 - .014 * i)
            wireRing(p, .019 + .004 * i, FRONT, 24, .0012)
            wireSegment(p + Vec.RIGHT * .017, p + direction * .013, .0016)
            wireSegment(p - Vec.RIGHT * .017, p + direction * .013, .0016)
        }
    }
    private val fade = arrow.fadeControl()

    fun draw(strength: Float, time: Double) {
        val pulse = (.5 - .5 * cos(2 * PI * time / .6)).toFloat()
        val active = ((strength - .1f) / .9f).coerceIn(0f, 1f)
        fade.opacity = .25f + active * (.5f + .25f * pulse)
        arrow.pose.position = (direction * (.115 + .022 * active * pulse)).vector()
        arrow.pose.scaleVector = Vector3(.76f + active * (.38f + .22f * pulse))
    }
}

private class ThrottleRail(parent: Entity) {
    private val rail = parent.node("DemoRail", Vec(.132, .014, 0.0))
    private val push = ThrottleArrow(rail, "PushArrow", Vec.FORWARD, GOLD)
    private val pull = ThrottleArrow(rail, "PullArrow", FRONT, REVERSE)

    init {
        rail.wires("ThrottleAxis", ICE_BLUE, .48f) {
            wireSegment(Vec.FORWARD * .12, FRONT * .12, .0016)
            wireRing(Vec.ZERO, .012, FRONT, 24, .0016)
            wireSegment(Vec.RIGHT * -.023, Vec.RIGHT * .023)
        }
    }

    fun draw(phase: Float, time: Double) {
        push.draw(phase, time)
        pull.draw(-phase, time)
    }
}

private class TiltCompass(parent: Entity) {
    private val compass = parent.node("TiltCompass", Vec(.118, .012, 0.0))
    private val needle = compass.stem("TiltVector", CYAN, .0016f, 1.0f)
    private val bead = compass.fxModel("TiltBead", MeshResource.createSphere(.005f), ICE_BLUE,
        intensity = 1.15f, doubleSided = false)

    init {
        compass.wires("CompassTicks", CYAN, .6f) {
            wireRing(Vec.ZERO, .049, FRONT, 48, .0016)
            repeat(16) { i ->
                val angle = i * PI / 8
                val v = Vec(cos(angle), sin(angle), 0.0)
                val cardinal = i % 4 == 0
                wireSegment(v * (if (cardinal) .042 else .046), v * .053, if (cardinal) .0022 else .001)
            }
        }
    }

    fun draw(tilt: Vec) {
        val offset = tilt * .043
        needle.aimStem(offset)
        bead.pose.position = offset.vector()
    }
}

private class MiniOrb(root: Entity) {
    private val knob = root.fxModel("DemoOrbKnob", MeshResource.createSphere(.013f), GOLD,
        intensity = .85f, alpha = .85f, doubleSided = false)
    private val tether = root.stem("DemoOrbTether", GOLD, .0015f, .8f)
    private val thrust = root.stem("DemoOrbThrust", GOLD, .0038f, .7f)

    init {
        root.wires("DemoGimbals", CYAN, .49f) {
            wireRing(Vec.ZERO, .068, FRONT, 48, .0014)
            wireRing(Vec.ZERO, .068, Vec.UP, 48, .0014)
        }
        root.wires("DemoOrbAxes", 0xe59d4c, .75f) {
            for (axis in listOf(Vec.RIGHT, Vec.UP, Vec.FORWARD)) {
                for (sign in listOf(-1.0, 1.0)) {
                    val end = axis * (.078 * sign)
                    wireSegment(Vec.ZERO, end, .0013)
                    wireRing(end, .004, axis, 8, .0014)
                }
            }
        }
        knob.wires("KnobShell", GOLD, .92f) {
            wireRing(Vec.ZERO, .016, FRONT, 24)
            wireRing(Vec.ZERO, .016, Vec.UP, 24)
        }
    }

    fun draw(frame: WireframeHandDemoFrame) {
        val offset = frame.orbKnobOffset
        knob.pose.position = offset.vector()
        knob.pose.scaleVector = Vector3(if (frame.orbGrabbed) 1.17f else 1f)
        tether.aimStem(offset)
        // The tether follows the spring. Thrust only lights during an actual drag.
        thrust.aimStem(if (frame.orbGrabbed) offset * 1.45 else Vec.ZERO)
    }
}

private class PalmBar(parent: Entity) {
    private val bar = parent.wires("PalmBar", CYAN, .92f) {
        fun chip(x: Double, width: Double, height: Double, line: Double) {
            val a = Vec(x - width, -height, 0.0)
            val b = Vec(x + width, -height, 0.0)
            val c = Vec(x + width, height, 0.0)
            val d = Vec(x - width, height, 0.0)
            wireSegment(a, b, line)
            wireSegment(b, c, line)
            wireSegment(c, d, line)
            wireSegment(d, a, line)
        }
        chip(0.0, .093, .023, .0016)
        for (i in -1..1) chip(.058 * i, .025, .015, .0012)
        wireSegment(Vec(-.065, 0.0, 0.0), Vec(-.051, 0.0, 0.0), .002)
        wireSegment(Vec(-.058, -.007, 0.0), Vec(-.058, .007, 0.0), .002)
        wireRing(Vec.ZERO, .007, FRONT, 16, .002)
        for (i in -1..1) wireRing(Vec(.058 + .009 * i, 0.0, 0.0), .0016, FRONT, 8, .0014)
    }
    private val fade = bar.fadeControl()

    fun draw(amount: Float) {
        bar.show(amount > .01f)
        if (amount <= .01f) return
        fade.opacity = amount
        bar.pose.position = Vector3(0f, .068f + .14f * amount, .048f)
        bar.pose.scaleVector = Vector3(.35f + .65f * amount)
    }
}

private class BlinkArc(parent: Entity) {
    private val landing = Vec(-.099, -.088, -.118)
    private val arc = parent.wires("DemoBlinkArc", GOLD, 1f) {
        val aim = WireframeHandAnimator.evaluate(GestureDemoMode.SURFACE_TELEPORT, 0.0)
        val start = aim.handOffset + aim.handRotation.rotate(Vec(.022, .056, .019))
        fun point(t: Double) = TeleportArc.point(start, landing, t, apex = .032)
        repeat(12) { i ->
            wireSegment(point(i / 12.0), point((i + .64) / 12.0), .0025)
        }
    }
    private val reticle = parent.wires("DemoLandingRing", GOLD, 1f, landing) {
        wireRing(Vec.ZERO, .030, Vec.UP, 32, .0025)
        wireRing(Vec.ZERO, .013, Vec.UP, 24, .0018)
    }
    private val flash = parent.wires("BlinkFlash", GOLD, 1.6f, landing) {
        wireRing(Vec.ZERO, .034, Vec.UP, 36, .0035)
    }
    private val arcFade = arc.fadeControl()
    private val ringFade = reticle.fadeControl()
    private val flashFade = flash.fadeControl()

    fun draw(frame: WireframeHandDemoFrame, time: Double) {
        val alpha = frame.teleportArcAlpha
        val pulse = frame.teleportFlash
        arc.show(alpha > .01f)
        reticle.show(alpha + pulse > .01f)
        flash.show(pulse > .01f)
        arcFade.opacity = alpha
        ringFade.opacity = maxOf(alpha, pulse)
        flashFade.opacity = pulse
        reticle.pose.scaleVector = Vector3(1f + .13f * sin(time * 10 * PI / 3.4).toFloat())
        flash.pose.scaleVector = Vector3(1f + 1.25f * (1f - pulse))
    }
}

/** Seat-local demonstration. All meshes are owned by the stage and reused across frames. */
internal class WireframeHandDemo(private val stage: Entity) {
    private val left = buildWireframeHand(isLeft = true)
    private val right = buildWireframeHand(isLeft = false)
    private val props = GestureDemoMode.entries.associateWith { mode ->
        stage.node("Props_${mode.name}").apply { enabled = false }
    }
    private val rail = ThrottleRail(props.getValue(GestureDemoMode.LEFT_THROTTLE))
    private val compass = TiltCompass(props.getValue(GestureDemoMode.RIGHT_THUMBS_UP))
    private val orb = MiniOrb(props.getValue(GestureDemoMode.RIGHT_FLOATING_ORB))
    private val menu = PalmBar(props.getValue(GestureDemoMode.LEFT_PALM_MENU))
    private val blink = BlinkArc(props.getValue(GestureDemoMode.SURFACE_TELEPORT))
    private var lastMode: GestureDemoMode? = null
    private var lastTime = Double.NaN
    private var lastFrame: WireframeHandDemoFrame? = null

    init {
        stage.wires("HologramPedestal", CYAN, .36f, Vec.UP * -.095) {
            wireRing(Vec.ZERO, .11, Vec.UP, 64, .0015)
            repeat(24) { i ->
                val a = i * PI / 12
                val v = Vec(cos(a), 0.0, sin(a))
                wireSegment(v * .102, v * .107)
            }
        }
    }

    private fun buildWireframeHand(isLeft: Boolean): Hand {
        val side = if (isLeft) -1.0 else 1.0
        val name = if (isLeft) "DemoLeft" else "DemoRight"
        val root = stage.node(name).apply {
            enabled = false
            pose.scaleVector = Vector3(HAND_SCALE)
        }
        val bases = digits.map { it.base.copy(x = it.base.x * side) }
        root.wires("${name}Palm", CYAN, .65f) { palmCage(side, bases) }
        root.wires("${name}Knuckles", ICE_BLUE, .95f) {
            for (i in bases.indices) wireRing(bases[i], digits[i].radius, Vec.UP, 10, .00135, .86)
        }
        val highlights = mutableListOf<Entity>()
        val joints = digits.mapIndexed { i, digit ->
            // Thumb CMC/MCP/IP and finger MCP/PIP/DIP each inherit their parent's flexion.
            var parent = root
            var pivot = bases[i]
            digit.lengths.mapIndexed { joint, length ->
                val radius = digit.radius * (1.0 - .11 * joint)
                val tip = joint == digit.lengths.lastIndex
                val bone = parent.wires("${name}Digit${i}_$joint", CYAN, .68f, pivot) {
                    wireCagePhalanx(length, radius, tip, .00095)
                }
                if (i == 0 && !isLeft) {
                    highlights += bone.wires("ThumbHighlight$joint", GOLD, 1.25f) {
                        wireCagePhalanx(length, radius * 1.10, tip, .00145)
                    }.apply { enabled = false }
                }
                parent = bone
                pivot = Vec.UP * length
                bone
            }
        }
        return Hand(root, joints, highlights)
    }

    fun setVisible(visible: Boolean) = stage.show(visible)

    fun draw(mode: GestureDemoMode, timeSeconds: Double) {
        // HUD publication and the render tick may describe exactly the same instant.
        if (lastMode == mode && lastTime == timeSeconds) return
        val frame = WireframeHandAnimator.evaluate(mode, timeSeconds)
        if (lastMode != mode) {
            lastMode?.let { props.getValue(it).enabled = false }
            props.getValue(mode).enabled = true
            left.root.show(frame.isLeft)
            right.root.show(!frame.isLeft)
            lastFrame = null
            lastMode = mode
        }
        val hand = if (frame.isLeft) left else right
        hand.applyFrame(frame, lastFrame)
        when (mode) {
            GestureDemoMode.LEFT_THROTTLE -> rail.draw(frame.throttlePhase, timeSeconds)
            GestureDemoMode.RIGHT_THUMBS_UP -> compass.draw(frame.joystickTilt)
            GestureDemoMode.RIGHT_FLOATING_ORB -> orb.draw(frame)
            GestureDemoMode.LEFT_PALM_MENU -> menu.draw(frame.palmMenuPopup)
            GestureDemoMode.SURFACE_TELEPORT -> blink.draw(frame, timeSeconds)
        }
        lastFrame = frame
        lastTime = timeSeconds
    }
}
