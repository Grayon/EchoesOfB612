package com.b612.echoes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.b612.echoes.model.Signals
import com.b612.echoes.model.StoryPhase
import com.pico.spatial.ui.design.Text
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

@Composable
internal fun SignalAlbum(deck: FlightDeck) {
    val journal = deck.observeHud { it.journal }
    val entries = remember(journal.discovered) { Signals.all.filter { !it.hidden || it.id in journal.discovered } }
    var selected by remember(journal.latest) {
        mutableIntStateOf(entries.indexOfFirst { it.id == journal.latest }.coerceAtLeast(0))
    }
    val card = entries[selected.coerceIn(entries.indices)]
    val known = card.id in journal.discovered
    val finale = journal.phase == StoryPhase.FINALE_SYMPHONY
    val solo = deck.auditionId == card.id && known && !finale
    DisposableEffect(deck, card.id, known) {
        onDispose { deck.audition(null) }
    }
    val color = if (known) Color(card.color or 0xff000000.toInt()) else Mist
    Reading(card.body.displayName, "${selected + 1} / ${entries.size}", color)
    Box(Modifier.fillMaxWidth().height(118.dp).background(color.copy(alpha = .055f), RoundedCornerShape(18.dp))
        .clickable { selected = (selected + 1) % entries.size }) {
        Postcard(if (known) Signals.all.indexOf(card) else -1, color)
    }
    Text(if (known) card.title else "未收录的旋律", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = color)
    Text(if (known) card.note else "寻找${card.landmark}，或在星球附近悬停采集。",
        color = Paper, lineHeight = 24.sp, fontSize = 17.sp)
    if (known && !card.hidden) {
        Command(if (solo) "停止试听" else "试听旋律", enabled = !finale, color = color) {
            deck.audition(if (solo) null else card.id)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        for (step in listOf(-1, 1)) {
            Box(Modifier.weight(1f).clickable {
                selected = (selected + step + entries.size) % entries.size
            }.padding(vertical = 12.dp)) {
                Text(if (step < 0) "  ‹  上一页" else "下一页  ›", color = Cyan, fontSize = 18.sp)
            }
        }
    }
}

/** Ink studies of the eight landmarks. Use the same coordinates at every panel density. */
@Composable
private fun Postcard(index: Int, ink: Color) {
    Spacer(Modifier.fillMaxSize().drawWithCache {
        val unit = size.height / 100
        val origin = Offset(size.width * .5f, size.height * .5f)
        val strokes = ArrayList<DrawScope.() -> Unit>()
        fun p(x: Number, y: Number) = origin + Offset(x.toFloat() * unit, y.toFloat() * unit)
        fun line(x: Number, y: Number, a: Number, b: Number, w: Float = 1.35f) {
            val start = p(x, y)
            val end = p(a, b)
            strokes.add { drawLine(ink, start, end, w * unit, StrokeCap.Round) }
        }
        val outline = Stroke(unit * 1.3f)
        fun oval(x: Number, y: Number, w: Number, h: Number) {
            val corner = p(x, y)
            val bounds = Size(w.toFloat() * unit, h.toFloat() * unit)
            strokes.add { drawOval(ink, corner, bounds, style = outline) }
        }
        fun circle(color: Color, radius: Float, point: Offset) {
            strokes.add { drawCircle(color, radius, point) }
        }
        fun arc(corner: Offset, diameter: Float, width: Float) {
            val bounds = Size(diameter, diameter)
            val stroke = Stroke(width)
            strokes.add { drawArc(ink, 180f, 180f, false, corner, bounds, style = stroke) }
        }
        val random = Random(612 + index)
        repeat(62) {
            val x = random.nextDouble(-105.0, 105.0)
            val y = random.nextDouble(-42.0, 42.0)
            if (x * x + y * y > 1550) circle(ink.copy(alpha = .64f), unit * random.nextFloat(), p(x, y))
        }
        when (index) {
            0 -> {
                oval(-30, -30, 60, 60)
                oval(-25, -25, 50, 50)
                for (i in 0..7) {
                    val a = i * PI / 4
                    line(cos(a) * 27, sin(a) * 27, cos(a) * 33, sin(a) * 33)
                }
                line(-12, 17, 1, 4)
                line(-12, 17, -3, -3)
                line(1, 4, 12, -17, 3f)
                line(-3, -3, 12, -17)
            }
            1 -> {
                oval(-26, 26, 52, 7)
                arc(p(-22, -35), 44 * unit, unit * 1.5f)
                for (s in listOf(-22, 22)) line(s, -13, s, 28)
                line(0, 27, -2, -2)
                line(0, 15, 10, 8)
                line(-1, 11, -10, 4)
                for (i in 0..4) oval(-11 + i * 2, -17 + i, 15, 12)
            }
            2 -> {
                line(0, -2, 0, 30, 3f)
                line(-10, 32, 10, 32, 3f)
                line(-13, -22, 13, -22, 2.5f)
                for (s in listOf(-1, 1)) {
                    line(12 * s, -22, 7 * s, -3)
                    line(12 * s, -22, 0, -33)
                    line(0, -3, 7 * s, -3)
                    line(20 * s, -14, 30 * s, -16)
                }
                circle(ink, unit * 4, p(0, -12))
            }
            3 -> {
                oval(-24, -24, 48, 48)
                oval(-45, -10, 90, 20)
                oval(-40, -7, 80, 14)
                circle(ink, unit * 3, p(32, 8))
            }
            4 -> {
                oval(-23, 6, 46, 13)
                oval(-23, 21, 46, 13)
                for (x in listOf(-19, 19)) {
                    line(x, 11, x, -18, 2.5f)
                    line(x, -18, 0, -35)
                }
                line(-27, -17, 27, -17, 2f)
                line(0, -15, 0, 12)
                for (x in listOf(-23, 23)) line(x, 12, x, 27)
            }
            5 -> {
                oval(-28, -28, 56, 56)
                oval(-10, -28, 20, 56)
                oval(-28, -8, 56, 16)
                line(-24, 25, 24, -25, 2f)
                line(-13, 32, 13, 32, 2f)
            }
            6 -> {
                arc(p(-31, -26), 62 * unit, unit * 2)
                for (i in 0..7) {
                    val a = PI * i / 7
                    line(35 * cos(a), 5 - 35 * sin(a), 40 * cos(a), 5 - 40 * sin(a))
                    line(-42 + 4 * i, 5 + 3 * i, 42 - 4 * i, 5 + 3 * i)
                }
            }
            7 -> for (i in -39..38) {
                val from = 11 * sin(i * .11)
                val to = 11 * sin((i + 1) * .11)
                line(i, -5 + from, i + 1, -5 + to)
                line(i, 5 + from, i + 1, 5 + to)
            }
            else -> for (i in -5..5) {
                val y = 2 + (5 - kotlin.math.abs(i)) * (3 + i % 2)
                line(i * 5, -y, i * 5, y)
            }
        }
        onDrawBehind { for (i in strokes.indices) strokes[i].invoke(this) }
    })
}
