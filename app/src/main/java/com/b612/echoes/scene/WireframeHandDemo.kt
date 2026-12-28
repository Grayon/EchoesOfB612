package com.b612.echoes.scene

import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.Vec
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val HAND_SCALE = 1.45f
private const val ORB_STEP = .00025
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

private fun Facets.chevron(tip: Vec, back: Vec, wing: Vec, thickness: Double = .002) {
    wireSegment(tip, tip + back + wing, thickness)
    wireSegment(tip, tip + back - wing, thickness)
}

private fun glow(timeSeconds: Double, period: Double): Float {
    val phase = if (timeSeconds.isFinite()) (timeSeconds % period) / period else 0.0
    return (.84 - .16 * cos(2 * PI * phase)).toFloat()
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

private fun Entity.pulseScale(strength: Float) {
    show(strength > .01f)
    if (strength > .01f) pose.scaleVector = Vector3(.38f + .62f * strength)
}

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
) {
    fun applyFrame(frame: WireframeHandDemoFrame, previous: WireframeHandDemoFrame?) {
        if (previous?.handOffset != frame.handOffset) root.pose.position = frame.handOffset.vector()
        if (previous?.handRotation != frame.handRotation) root.pose.quaternion = frame.handRotation.quat()
        val side = if (frame.isLeft) -1.0 else 1.0
        for (i in joints.indices) {
            val curl = frame.fingerCurls[i]
            if (previous != null && previous.fingerCurls[i] == curl &&
                (i != 0 || previous.thumbAbduct == frame.thumbAbduct)) continue
            val (base, middle, end) = joints[i]
            if (i == 0) {
                // CMC opposition turns the flexion plane across the palm.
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

private class ThrottleArrow(parent: Entity, name: String, direction: Vec, color: Int) {
    private val axis = direction.unit()
    private val arrow = parent.wires(name, color, 1.25f, axis * .115) {
        val reference = if (abs(axis.x) > .9) Vec.UP else Vec.RIGHT
        val sideB = (axis cross reference).unit()
        val sideA = sideB cross axis
        val tip = axis * .033
        wireSegment(axis * -.019, tip, .0025)
        chevron(tip, axis * -.033, sideA * .016, .0024)
        chevron(tip, axis * -.033, sideB * .016, .0024)
        repeat(2) { i ->
            val p = axis * (-.018 - .014 * i)
            wireRing(p, .019 + .004 * i, axis, 24, .0012)
            chevron(p + axis * .013, axis * -.013, sideA * .017, .0016)
        }
    }

    fun draw(strength: Float) {
        arrow.pulseScale(strength)
    }
}

private class DemoTether(parent: Entity, name: String, color: Int, tipColor: Int) {
    private val anchor = parent.fxModel("${name}Anchor", MeshResource.createSphere(.011f), color,
        intensity = 1.0f, alpha = .92f, blend = BlendingMode.ADD, doubleSided = false)
    private val rod = parent.stem("${name}Rod", color, .0024f, 1.0f)
    private val tip = parent.fxModel("${name}Tip", MeshResource.createSphere(.007f), tipColor,
        intensity = 1.15f, blend = BlendingMode.ADD, doubleSided = false)

    init {
        anchor.wires("${name}AnchorHalo", color, .75f) {
            wireRing(Vec.ZERO, .017, FRONT, 24, .0013)
            wireRing(Vec.ZERO, .017, Vec.UP, 24, .0013)
        }
        rod.show(false)
        tip.show(false)
    }

    fun draw(offset: Vec) {
        val active = offset.length > .003
        rod.aimStem(offset)
        tip.show(active)
        if (active) tip.pose.position = offset.vector()
    }
}

private class ThrottleRail(parent: Entity) {
    // Show the 6-axis X/Y/Z diagram obliquely beside the left fist so depth & strafe arrows separate clearly.
    private val rail = parent.node("DemoRail", Vec(.188, .014, 0.0)).apply {
        pose.quaternion = Attitude.axisAngle(Vec.UP, .40).quat()
    }
    private val push = ThrottleArrow(rail, "PushArrow", Vec.FORWARD, GOLD)
    private val pull = ThrottleArrow(rail, "PullArrow", FRONT, REVERSE)
    private val climb = ThrottleArrow(rail, "LiftArrow", Vec.UP, GOLD)
    private val strafe = ThrottleArrow(rail, "StrafeArrow", Vec.RIGHT, GOLD)
    private val chevrons = rail.wires("LiftChevrons", CYAN, 1.2f) {
        repeat(3) { i ->
            chevron(Vec.UP * (.032 + .020 * i), Vec.UP * -.011, Vec.RIGHT * .014, .0022)
        }
    }

    init {
        rail.wires("ThrottleAxis", ICE_BLUE, .48f) {
            wireSegment(Vec.FORWARD * .12, FRONT * .12, .0016)
            wireRing(Vec.ZERO, .012, FRONT, 24, .0016)
            wireSegment(Vec.RIGHT * -.095, Vec.RIGHT * .095, .0016)
            wireSegment(Vec.UP * -.065, Vec.UP * .115, .0016)
            for (i in 1..5) {
                val rung = Vec.UP * (.018 * i)
                val half = Vec.RIGHT * (if (i % 2 == 0) .009 else .006)
                wireSegment(rung - half, rung + half)
            }
        }
    }

    fun draw(throttlePhase: Float, liftPhase: Float, strafePhase: Float, timeSeconds: Double) {
        val pulse = glow(timeSeconds, .6)
        push.draw(throttlePhase * pulse)
        pull.draw(-throttlePhase * pulse)
        climb.draw(liftPhase * pulse)
        strafe.draw(strafePhase * pulse)
        chevrons.pulseScale(liftPhase * pulse)
    }
}

private class TiltCompass(parent: Entity) {
    // The rightmost wrist travels another 52 mm beyond the neutral silhouette.
    private val compass = parent.node("TiltCompass", Vec(.207, .012, 0.0))
    private val needle = compass.stem("TiltVector", CYAN, .0016f, 1.0f)
    private val bead = compass.fxModel("TiltBead", MeshResource.createSphere(.005f), ICE_BLUE,
        intensity = 1.15f, doubleSided = false)

    init {
        compass.wires("CompassTicks", CYAN, .6f) {
            wireRing(Vec.ZERO, .049, FRONT, 48, .0016)
            wireRing(Vec.ZERO, .006, FRONT, 16)
            for (axis in listOf(Vec.RIGHT, Vec.UP)) {
                wireSegment(axis * -.042, axis * -.006, .0013)
                wireSegment(axis * .006, axis * .042, .0013)
            }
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
    // Each excursion follows one axis. Rotate the entire track at neutral and reuse
    // immutable SDK vectors at 0.25 mm intervals for both knob position and tether length.
    private val track = root.node("OrbTrack")
    private val trackPose = track.pose
    private val up = Attitude().quat()
    private val right = Attitude.between(Vec.UP, Vec.RIGHT).quat()
    private val forward = Attitude.between(Vec.UP, Vec.FORWARD).quat()
    private val back = Attitude.between(Vec.UP, FRONT).quat()
    private val positions = Array((WireframeHandAnimator.ORB_TRAVEL / ORB_STEP).roundToInt() + 1) {
        Vector3(0f, (it * ORB_STEP).toFloat(), 0f)
    }
    private val scales = Array(positions.size) { Vector3(1f, positions[it].y, 1f) }
    private val knob = track.fxModel("DemoOrbKnob", MeshResource.createSphere(.013f), GOLD,
        intensity = .85f, alpha = .85f, doubleSided = false)
    private val knobPose = knob.pose
    private val halo = knob.wires("KnobHalo", GOLD, 1.2f) {
        wireRing(Vec.ZERO, .017, FRONT, 24)
        wireRing(Vec.ZERO, .017, Vec.UP, 24)
        wireRing(Vec.ZERO, .017, Vec.RIGHT, 24)
    }
    private val beam = track.node("OrbBeam")
    private val beamPose = beam.pose
    private val thrust = beam.stem("DemoOrbThrust", GOLD, .0038f, .7f)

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
        beam.stem("DemoOrbTether", GOLD, .0015f, .8f).pose.position = Vector3(0f, .5f, 0f)
        thrust.pose.position = Vector3(0f, .725f, 0f)
        thrust.pose.scaleVector = Vector3(1f, 1.45f, 1f)
    }

    fun draw(frame: WireframeHandDemoFrame) {
        val offset = frame.orbKnobOffset
        val step = (offset.length / ORB_STEP).roundToInt().coerceIn(0, positions.lastIndex)
        halo.show(frame.orbGrabbed)
        knobPose.position = positions[step]
        beam.show(step > 0)
        if (step == 0) return
        trackPose.quaternion = when {
            offset.x > 0.0 -> right
            offset.z < 0.0 -> forward
            offset.z > 0.0 -> back // spring overshoot
            else -> up
        }
        beamPose.scaleVector = scales[step]
        thrust.show(frame.orbGrabbed)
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

    fun draw(amount: Float) {
        bar.show(amount > .01f)
        if (amount <= .01f) return
        bar.pose.position = Vector3(0f, .068f + .14f * amount, .048f)
        bar.pose.scaleVector = Vector3(.35f + .65f * amount)
    }
}

private class WalkTurnGuide(parent: Entity) {
    private val floor = parent.node("WalkTurnPlane", Vec.UP * -.108)
    private val walk = floor.wires("WalkForward", GOLD, 1.25f) {
        for (side in listOf(-1.0, 1.0)) {
            val edge = Vec.RIGHT * (.028 * side)
            wireSegment(edge + FRONT * .116, edge + Vec.FORWARD * .106, .0016)
        }
        for (i in -1..1) {
            chevron(Vec.FORWARD * (.067 * i), FRONT * .038, Vec.RIGHT * .018, .0025)
        }
        chevron(Vec.FORWARD * .167, FRONT * .065, Vec.RIGHT * .034, .003)
        // Subtle sky-beacon pillar marker at the far end of the trail.
        val beacon = Vec.FORWARD * .178
        wireRing(beacon, .016, Vec.UP, 20, .0014)
        wireSegment(beacon, beacon + Vec.UP * .105, .0022)
    }
    private val left = turnArc("TurnLeft", -1.0)
    private val right = turnArc("TurnRight", 1.0)

    private fun turnArc(name: String, side: Double) = floor.wires(name, CYAN, 1.25f) {
        // Enter along -Z. The quarter circle ends facing left or right, broadside to the pilot.
        fun point(angle: Double) = Vec(side * .142 * (1 - cos(angle)), 0.0, .068 - .142 * sin(angle))
        val sweep = PI / 2
        repeat(20) { i ->
            wireSegment(point(i * sweep / 20), point((i + 1) * sweep / 20), .0027)
        }
        chevron(point(sweep), Vec.RIGHT * (-side * .036), FRONT * .052, .003)
    }

    fun draw(frame: WireframeHandDemoFrame, timeSeconds: Double) {
        val pulse = glow(timeSeconds, .68)
        walk.pulseScale(frame.teleportArcAlpha * pulse)
        left.pulseScale(if (frame.handOffset.x < 0.0) frame.teleportFlash * pulse else 0f)
        right.pulseScale(if (frame.handOffset.x > 0.0) frame.teleportFlash * pulse else 0f)
    }
}

/** Seat-local demonstration. All meshes are owned by the stage and reused across frames. */
internal class WireframeHandDemo(private val stage: Entity) {
    // The guide card starts 10 cm below the stage. Leave room for the low fist
    // and the far end of the walkway above both the pedestal and the card.
    private val display = stage.node("HandDisplay", Vec.UP * .080)
    private val left = buildWireframeHand(isLeft = true)
    private val right = buildWireframeHand(isLeft = false)
    private val props = GestureDemoMode.entries.associateWith { mode ->
        display.node("Props_${mode.name}").apply { enabled = false }
    }
    private val leftPull = DemoTether(props.getValue(GestureDemoMode.LEFT_THROTTLE), "LeftPull", GOLD, 0xffe8a6)
    private val rail = ThrottleRail(props.getValue(GestureDemoMode.LEFT_THROTTLE))
    private val rightPull = DemoTether(props.getValue(GestureDemoMode.RIGHT_THUMBS_UP), "RightPull", CYAN, ICE_BLUE)
    private val compass = TiltCompass(props.getValue(GestureDemoMode.RIGHT_THUMBS_UP))
    private val orb = MiniOrb(props.getValue(GestureDemoMode.RIGHT_FLOATING_ORB))
    private val menu = PalmBar(props.getValue(GestureDemoMode.LEFT_PALM_MENU))
    private val surface = WalkTurnGuide(props.getValue(GestureDemoMode.SURFACE_TELEPORT))
    private var lastMode: GestureDemoMode? = null
    private var lastTime = Double.NaN
    private var lastFrame: WireframeHandDemoFrame? = null

    init {
        stage.wires("HologramPedestal", CYAN, .36f, Vec.UP * -.077) {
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
        val root = display.node(name).apply {
            enabled = false
            pose.scaleVector = Vector3(HAND_SCALE)
        }
        val bases = digits.map { it.base.copy(x = it.base.x * side) }
        root.wires("${name}Palm", CYAN, .65f) { palmCage(side, bases) }
        root.wires("${name}Knuckles", ICE_BLUE, .95f) {
            for (i in bases.indices) wireRing(bases[i], digits[i].radius, Vec.UP, 10, .00135, .86)
        }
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
                parent = bone
                pivot = Vec.UP * length
                bone
            }
        }
        return Hand(root, joints)
    }

    fun setVisible(visible: Boolean) = stage.show(visible)

    fun draw(mode: GestureDemoMode, timeSeconds: Double) {
        // HUD publication and the render tick may describe exactly the same instant.
        if (lastMode == mode && lastTime == timeSeconds) return
        val frame = WireframeHandAnimator.evaluate(mode, timeSeconds)
        if (lastMode != mode) {
            lastMode?.let { props.getValue(it).enabled = false }
            props.getValue(mode).enabled = true
            lastMode = mode
        }
        left.root.show(frame.isLeft)
        right.root.show(!frame.isLeft)
        val previous = lastFrame?.takeIf { it.isLeft == frame.isLeft }
        val hand = if (frame.isLeft) left else right
        hand.applyFrame(frame, previous)
        when (mode) {
            GestureDemoMode.LEFT_THROTTLE -> {
                leftPull.draw(frame.handOffset)
                rail.draw(frame.throttlePhase, frame.liftPhase, frame.strafePhase, timeSeconds)
            }
            GestureDemoMode.RIGHT_THUMBS_UP -> {
                rightPull.draw(frame.handOffset)
                compass.draw(frame.joystickTilt)
            }
            GestureDemoMode.RIGHT_FLOATING_ORB -> orb.draw(frame)
            GestureDemoMode.LEFT_PALM_MENU -> menu.draw(frame.palmMenuPopup)
            GestureDemoMode.SURFACE_TELEPORT -> surface.draw(frame, timeSeconds)
        }
        lastFrame = frame
        lastTime = timeSeconds
    }
}
