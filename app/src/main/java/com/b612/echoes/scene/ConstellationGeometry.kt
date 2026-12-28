package com.b612.echoes.scene

import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.Vec
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Shared, unit-radius light sculptures. Local +Y is up and +Z faces the spectator.
 * Every stroke and spark of a figure belongs to a single static mesh, including
 * the wind, falling stars and water. Only its containing pose is animated.
 */
internal object ConstellationGeometry {
    private const val TURN = 2.0 * PI
    private const val FINE = .006
    private const val INK = .010

    fun key(id: String) = "constellation-$id"

    fun build(id: String, mesh: LightMesh) {
        with(mesh) {
            when (id) {
                Solar.home.id -> compass()
                Solar.rose.id -> rose()
                Solar.twilight.id -> lamplight()
                Solar.ring.id -> scales()
                Solar.well.id -> fox()
                Solar.ridge.id -> armillary()
                Solar.shadow.id -> scarf()
                else -> error("No constellation for $id")
            }
        }
    }

    private fun radial(angle: Double, radius: Double, y: Double) =
        Vec(radius * cos(angle), y, radius * sin(angle))

    private fun LightMesh.path(vararg points: Vec) {
        for (i in 1 until points.size) line(points[i - 1], points[i], INK)
    }

    private fun LightMesh.glint(p: Vec, size: Double) {
        star(p, size)
        val ray = Vec.UP * (size * 2.4)
        val wing = Vec.RIGHT * (size * 1.75)
        line(p - ray, p + ray, size * .16)
        line(p - wing, p + wing, size * .16)
    }

    private fun LightMesh.compass() {
        // A cambered, tilted compass rose. Wind starts below the rim and lifts off in stereo.
        fun dial(a: Double, r: Double, depth: Double = 0.0) =
            Vec(r * cos(a), .84 * r * sin(a) - .54 * depth, .54 * r * sin(a) + .84 * depth)
        stroke(48, INK) { dial(TURN * it, .76) }
        repeat(32) { tick ->
            val a = tick * TURN / 32
            if (tick % 4 == 0) {
                val tip = dial(a, if (tick % 8 == 0) .94 else .61)
                path(dial(a - PI / 8, .21), tip, dial(a + PI / 8, .21))
                line(dial(a, .0, .22), tip, FINE)
                star(tip, if (tick % 8 == 0) .034 else .021)
            } else {
                line(dial(a, if (tick % 2 == 0) .64 else .7), dial(a, .76), FINE)
            }
        }
        glint(dial(.0, .0, .22), .07)
        repeat(2) { side ->
            fun sand(t: Double) = radial(side * PI + t * TURN * .85, .27 + .64 * t, -.76 + .94 * t)
            stroke(32, FINE) { sand(it) }
            repeat(11) { i ->
                val t = (i + .5) / 11
                star(sand(t) + Vec.UP * (.065 * sin(i * 1.4)), .011 + .013 * t)
            }
        }
    }

    private fun LightMesh.rose() {
        // Petal seams curl in the same direction, with successively tighter whorls.
        for (layer in 0..2) {
            val count = 7 - 2 * layer
            repeat(count) { i ->
                val a = i * TURN / count + layer * 2.4
                val reach = .79 - layer * .221 + .036 * cos(i * 2.4)
                val height = .52 + .18 * layer + .056 * sin(2 * a)
                fun petal(t: Double, side: Int): Vec {
                    val fold = sin(PI * t)
                    val theta = a + .52 * t + side * (3.5 / count) * fold
                    val base = .05 + layer * .07
                    val r = base + (reach - base) * (sin(PI * .62 * t) + .064 * fold)
                    val y = -.28 + layer * .14 * (1 - t) + height * t + (.067 - .048 * side) * fold
                    return radial(theta, r, y)
                }
                stroke(10, INK) { petal(it, 1) }
                stroke(10, FINE) { petal(it, -1) }
                star(petal(1.0, 0), .029)
            }
        }
        stroke(24, INK) { radial(it * TURN * 1.3, .18 * (1 - it), .42 + it * .25) }
        glint(Vec.UP * .67, .043)
        fun stem(t: Double) = Vec(-.105 * sin(PI * t), -.27 - .67 * t, .08 * t)
        stroke(10, INK) { stem(it) }
        for (side in listOf(-1, 1)) {
            val root = stem(.53 + .12 * side)
            val tip = Vec(.52 * side, -.39 - .07 * side, -.21 * side)
            val mid = (root + tip) * .5
            path(root, mid + Vec.UP * .15, tip, mid - Vec.UP * .09, root)
            line(root, tip, FINE)
            star(tip, .028)
        }
    }

    private fun LightMesh.lamplight() {
        val light = Vec.UP * .32
        glint(light, .078)
        // Four glazing bars, a vaulted cap, a foot and a scrolled iron bracket.
        val finial = Vec.UP * .82
        star(finial, .036)
        repeat(4) { i ->
            val a = PI * .25 + i * PI * .5
            val sill = radial(a, .195, .07)
            val eave = radial(a, .31, .56)
            path(Vec.UP * -.056, sill, eave, finial)
            path(sill, radial(a + PI * .5, .195, .07))
            path(eave, radial(a + PI * .5, .31, .56))
            star(eave, .025)
        }
        line(Vec.UP * -.056, Vec.UP * -.90, .018)
        stroke(16, INK) { radial(it * TURN, .16, -.90) }
        for (side in listOf(-1, 1)) {
            stroke(16, INK) {
                val r = .19 - .15 * it
                val theta = 1.6 * PI * it
                Vec(side * (.19 - r * cos(theta)), -.29 + r * sin(theta), .045 * side)
            }
        }
        repeat(24) { i ->
            val a = i * TURN / 24
            val direction = Vec(cos(a), sin(a), .45 * sin(3 * a + .5)).unit()
            val r = .56 + .21 * (1 - sin(a)) + .04 * cos(6 * a)
            val spark = light + direction * r
            if (i % 2 == 0) line(light + direction * .37, spark, FINE)
            star(spark, if (i % 3 == 0) .036 else .019)
        }
        repeat(36) { i ->
            val a = 2.4 * i
            star(radial(a, .54 + .26 * sin(i * .92), .31 + .13 * cos(5 * a)), .012 + .004 * (i % 4))
        }
    }

    private fun LightMesh.scales() {
        // Crossing ecliptics behind two pans hanging at slightly different heights.
        val pivot = Vec.UP * .43
        glint(pivot, .055)
        path(Vec.UP * -.48, pivot, Vec.UP * .82)
        star(Vec.UP * .82, .036)
        stroke(20, INK) { radial(it * TURN, .17, -.48) }
        for (side in listOf(-1, 1)) {
            stroke(48, FINE) {
                val s = sin(TURN * it)
                Vec(.95 * cos(TURN * it), .59 * s + .16 * side * cos(TURN * it), .62 * s * side)
            }
            val hook = Vec(.57 * side, .43 + .07 * side, 0.0)
            path(hook, (hook + pivot) * .5 + Vec.UP * .10, pivot)
            star(hook, .032)
            val bowl = hook - Vec.UP * .57
            stroke(20, INK) { bowl + radial(it * TURN, .245, .0) }
            repeat(3) { i ->
                val rim = bowl + radial(TURN * i / 3, .245, .0)
                path(hook, rim, bowl - Vec.UP * .11)
            }
            glint(bowl + Vec.UP * .085, .042)
            repeat(17) { i ->
                val fall = (i + .5) / 17
                val p = bowl + radial(2.4 * i, .15 * (1 - .57 * fall), -.16 - .46 * fall)
                if (i % 3 == 0) line(p, p + Vec.UP * .088, FINE)
                star(p, .027 - .015 * fall)
            }
        }
    }

    private fun LightMesh.fox() {
        // A leaping silhouette against a curtain of drops. Offset paws and ears
        // preserve the gesture as the viewer walks around the constellation.
        val nose = Vec(.88, .26, .0)
        val nape = Vec(.25, .29, .0)
        val rump = Vec(-.38, .06, .0)
        val chest = Vec(.38, -.04, .0)
        path(rump, Vec(-.21, .19, -.025), Vec(.11, .16, -.035), nape)
        path(rump, Vec(-.20, -.13, .05), Vec(.06, -.075, .078), chest)
        path(nose, Vec(.57, .105, .0), chest)
        glint(nose, .027)
        star(chest, .036)
        star(rump, .034)
        for (side in listOf(-1, 1)) {
            val z = .12 * side
            val ear = Vec(.29 - .074 * side, .64 - .035 * side, z)
            val brow = Vec(.57, .38, z)
            val eye = Vec(.573, .285, z)
            path(nape, ear, Vec(.468, .41, z), brow, Vec(.67, .28, .74 * z), nose)
            path(ear, Vec(.444, .256, z), chest)
            star(eye, .028)
            star(ear, .028)
            val fore = Vec(.74 + .075 * side, -.16 + .092 * side, z)
            val hind = Vec(-.66 + .11 * side, -.31 - .061 * side, z)
            path(chest, Vec(.53, -.12 + .068 * side, z), fore)
            path(rump, Vec(-.31, -.12, z), Vec(-.54, -.19 - .075 * side, z), hind)
            star(fore, .027)
            star(hind, .027)
        }
        val tail = Vec(-.84, .57, -.08)
        path(rump, Vec(-.54, .31, -.08), Vec(-.78, .36, -.13), tail)
        path(rump, Vec(-.69, .018, .03), Vec(-.895, .24, .04), tail)
        path(rump, Vec(-.69, .17, .17), tail)
        star(tail, .03)
        repeat(3) { i ->
            stroke(32, FINE) { radial(TURN * it, .30 + .205 * i, -.56 - .038 * i + .035 * sin(4 * PI * it)) }
        }
        repeat(16) { i ->
            val drop = radial(i * TURN / 16, .695, -.31 + .12 * sin(i * 2.4))
            val base = Vec(drop.x, -.635, drop.z)
            line(base, (drop + base) * .5, FINE)
            star(drop, .016 + .005 * (i % 3))
        }
    }

    private fun LightMesh.armillary() {
        val pole = Vec(.42, .87, -.26).unit()
        val east = (pole cross Vec.FORWARD).unit()
        val north = (pole cross east).unit()
        fun equator(a: Double) = east * cos(a) + north * sin(a)
        line(pole * -.94, pole * .94, INK)
        glint(pole * .94, .046)
        glint(Vec.ZERO, .073)
        star(pole * -.94, .033)
        stroke(48, INK) { equator(it * TURN) * .71 }
        repeat(3) { i ->
            val arc = equator(i * PI / 3)
            stroke(40, if (i == 0) INK else FINE) {
                (arc * cos(it * TURN) + pole * sin(it * TURN)) * (.76 - i * .097)
            }
        }
        repeat(24) { i ->
            val d = equator(i * TURN / 24)
            line(d * .71, d * (if (i % 3 == 0) .82 else .755), FINE)
            if (i % 3 == 0) star(d * .82, .025)
        }
        // Discontinuous, pleated curtain of light running round the far hemisphere.
        fun veil(t: Double) = radial(PI + PI * t, .83 + .051 * cos(6 * PI * t), .34 + .19 * sin(4 * PI * t))
        stroke(32, FINE) { veil(it) }
        repeat(33) { i ->
            val top = veil(i / 32.0)
            val low = top - Vec.UP * (.32 + .165 * cos(i * .86) + .14 * sin(i * .39))
            line(top, low, FINE)
            if (i % 3 == 0) star(low, .019)
        }
    }

    private fun LightMesh.scarf() {
        // Two open woven tails leave a neck loop. Each hem twists around the
        // same centreline so the pair reads as fabric at an oblique angle.
        val knot = Vec(-.50, .19, .0)
        repeat(2) { i ->
            stroke(28, INK) {
                val a = TURN * it
                knot + Vec(.245 * (cos(a) - 1), .09 * sin(2 * a) + .105 * i, .245 * sin(a))
            }
        }
        glint(knot, .05)
        repeat(2) { i ->
            fun hem(t: Double, edge: Double): Vec {
                val wave = t * TURN + i * .85
                val twist = wave * .68
                val middle = knot + Vec(
                    (1.35 - i * .30) * t,
                    (.18 - .76 * i) * t + .19 * sin(wave) - .19 * sin(i * .85),
                    .28 * sin(PI * t * 2.4) - .21 * i * t,
                )
                return middle + Vec(.0, cos(twist), sin(twist)) * (.107 * edge)
            }
            for (edge in listOf(-1.0, 1.0)) stroke(32, INK) { hem(it, edge) }
            for (t in listOf(.88, .94, 1.0)) line(hem(t, -1.0), hem(t, 1.0), FINE)
            repeat(5) { j ->
                val edge = j * .5 - 1.0
                val tip = hem(1.0, edge) + Vec(.074, -.061 + .023 * sin(j * 3.5), .0)
                line(hem(1.0, edge), tip, FINE)
                star(tip, .016)
            }
            repeat(17) { j ->
                val t = j / 17.0
                star(hem(t, if (j % 2 == 0) -.68 else .68), if (j % 4 == 0) .021 else .012)
            }
        }
    }
}
