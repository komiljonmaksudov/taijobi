package com.taijobi.app.ui.stub

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Stand-in ornaments, drawn in code from the boards (Stub round 1, "ornament
 * sets"): a band across the top, a crest above the headword, a small mark
 * beside the language. Chinese key fret, German folk vine and hearts, Turkish
 * tiles and stars, English egg-and-dart and laurel. When Claude Design's SVGs
 * arrive they replace these three functions; the stub layout stays.
 */
object Ornaments {

    fun band(d: DrawScope, lang: String, ink: Color, second: Color) = with(d) {
        val w = size.width
        val h = size.height
        val line = h * 0.07f
        drawLine(ink, Offset(0f, line / 2), Offset(w, line / 2), line)
        drawLine(ink, Offset(0f, h - line / 2), Offset(w, h - line / 2), line)
        val top = line * 2.2f
        val bh = h - top * 2
        when (lang) {
            "zh" -> keyFret(this, top, bh, ink)
            "tr" -> tiles(this, top, bh, ink, second)
            "en" -> eggAndDart(this, top, bh, ink, second)
            else -> vine(this, top, bh, ink, second)
        }
    }

    private fun vine(d: DrawScope, top: Float, h: Float, ink: Color, second: Color) = with(d) {
        val period = h * 2.4f
        val n = (size.width / period).toInt().coerceAtLeast(1)
        val p = size.width / n
        val mid = top + h / 2
        val path = Path().apply {
            moveTo(0f, mid)
            var x = 0f
            while (x < size.width) {
                cubicTo(x + p * 0.25f, mid - h * 0.42f, x + p * 0.25f, mid - h * 0.42f, x + p * 0.5f, mid)
                cubicTo(x + p * 0.75f, mid + h * 0.42f, x + p * 0.75f, mid + h * 0.42f, x + p, mid)
                x += p
            }
        }
        drawPath(path, ink, style = Stroke(h * 0.11f, cap = StrokeCap.Round))
        for (i in 0 until n) {
            val cx = i * p + p * 0.25f
            tulip(this, Offset(cx, mid - h * 0.1f), h * 0.42f, second, ink)
            drawCircle(ink, h * 0.07f, Offset(i * p + p * 0.75f, mid + h * 0.42f))
        }
    }

    private fun tulip(d: DrawScope, c: Offset, s: Float, fill: Color, ink: Color) = with(d) {
        val cup = Path().apply {
            moveTo(c.x - s * 0.5f, c.y - s * 0.55f)
            quadraticTo(c.x - s * 0.5f, c.y + s * 0.35f, c.x, c.y + s * 0.35f)
            quadraticTo(c.x + s * 0.5f, c.y + s * 0.35f, c.x + s * 0.5f, c.y - s * 0.55f)
            lineTo(c.x + s * 0.2f, c.y - s * 0.25f)
            lineTo(c.x, c.y - s * 0.6f)
            lineTo(c.x - s * 0.2f, c.y - s * 0.25f)
            close()
        }
        drawPath(cup, fill)
        drawPath(cup, ink, style = Stroke(s * 0.08f, join = StrokeJoin.Round))
    }

    private fun keyFret(d: DrawScope, top: Float, h: Float, ink: Color) = with(d) {
        val u = h / 4f
        val period = u * 6
        val n = (size.width / period).toInt().coerceAtLeast(1)
        val p = size.width / n
        val s = p / 6
        val path = Path()
        for (i in 0 until n) {
            val x = i * p
            val b = top + h
            // One meander unit: up, over, down, in, up, back.
            path.moveTo(x, b)
            path.lineTo(x, top)
            path.lineTo(x + s * 4, top)
            path.lineTo(x + s * 4, top + u * 3)
            path.lineTo(x + s * 2, top + u * 3)
            path.lineTo(x + s * 2, top + u * 1.5f)
            path.moveTo(x, b)
            path.lineTo(x + p, b)
        }
        drawPath(path, ink, style = Stroke(u * 0.55f, join = StrokeJoin.Miter))
    }

    private fun tiles(d: DrawScope, top: Float, h: Float, ink: Color, second: Color) = with(d) {
        val n = (size.width / (h * 1.25f)).toInt().coerceAtLeast(1)
        val p = size.width / n
        for (i in 0 until n) {
            val cx = i * p + p / 2
            val cy = top + h / 2
            val half = h * 0.42f
            drawRect(ink, Offset(cx - half, cy - half), Size(half * 2, half * 2), style = Stroke(h * 0.08f))
            star(this, Offset(cx, cy), half * 0.78f, if (i % 2 == 0) second else ink)
        }
    }

    /** Eight-point star: two squares, one turned 45°. */
    fun star(d: DrawScope, c: Offset, r: Float, color: Color) = with(d) {
        val path = Path()
        for (k in 0 until 16) {
            val a = PI / 8 * k - PI / 2
            val rr = if (k % 2 == 0) r else r * 0.62f
            val x = c.x + (rr * cos(a)).toFloat()
            val y = c.y + (rr * sin(a)).toFloat()
            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, color)
    }

    private fun eggAndDart(d: DrawScope, top: Float, h: Float, ink: Color, second: Color) = with(d) {
        val n = (size.width / (h * 1.1f)).toInt().coerceAtLeast(1)
        val p = size.width / n
        for (i in 0 until n) {
            val cx = i * p + p / 2
            drawOval(ink, Offset(cx - p * 0.3f, top), Size(p * 0.6f, h), style = Stroke(h * 0.09f))
            drawOval(second, Offset(cx - p * 0.16f, top + h * 0.2f), Size(p * 0.32f, h * 0.6f))
            val dx = i * p
            val dart = Path().apply {
                moveTo(dx - h * 0.08f, top); lineTo(dx + h * 0.08f, top); lineTo(dx, top + h * 0.85f); close()
            }
            drawPath(dart, ink)
        }
    }

    /** The crest above the headword, centred in a box of [s]. */
    fun crest(d: DrawScope, lang: String, s: Float, ink: Color, second: Color) = with(d) {
        val c = Offset(size.width / 2, size.height / 2)
        when (lang) {
            "zh" -> cloud(this, c, s, ink, second)
            "tr" -> arch(this, c, s, ink, second)
            "en" -> laurel(this, c, s, ink, second)
            else -> heart(this, c, s, ink, second)
        }
    }

    private fun heartPath(c: Offset, r: Float) = Path().apply {
        moveTo(c.x, c.y + r)
        cubicTo(c.x - r * 1.6f, c.y - r * 0.1f, c.x - r * 0.9f, c.y - r * 1.25f, c.x, c.y - r * 0.45f)
        cubicTo(c.x + r * 0.9f, c.y - r * 1.25f, c.x + r * 1.6f, c.y - r * 0.1f, c.x, c.y + r)
        close()
    }

    private fun heart(d: DrawScope, c: Offset, s: Float, ink: Color, second: Color) = with(d) {
        drawPath(heartPath(c, s * 0.22f), ink)
        drawCircle(second, s * 0.07f, c.copy(y = c.y - s * 0.01f))
        tulip(this, Offset(c.x - s * 0.36f, c.y - s * 0.02f), s * 0.2f, second, ink)
        tulip(this, Offset(c.x + s * 0.36f, c.y - s * 0.02f), s * 0.2f, second, ink)
        drawLine(ink, Offset(c.x, c.y - s * 0.28f), Offset(c.x, c.y - s * 0.42f), s * 0.03f, cap = StrokeCap.Round)
        star(this, Offset(c.x - s * 0.58f, c.y + s * 0.2f), s * 0.06f, ink)
        star(this, Offset(c.x + s * 0.58f, c.y + s * 0.2f), s * 0.06f, ink)
    }

    private fun cloud(d: DrawScope, c: Offset, s: Float, ink: Color, second: Color) = with(d) {
        val r = s * 0.13f
        val stroke = Stroke(s * 0.035f, cap = StrokeCap.Round)
        for ((dx, dy) in listOf(-1.3f to 0.25f, 0f to -0.35f, 1.3f to 0.25f)) {
            val o = Offset(c.x + dx * r * 1.2f, c.y + dy * r * 1.4f)
            drawCircle(second, r, o)
            drawArc(ink, -200f, 290f, false, Offset(o.x - r * 0.55f, o.y - r * 0.55f), Size(r * 1.1f, r * 1.1f), style = stroke)
        }
        drawLine(ink, Offset(c.x - s * 0.36f, c.y + s * 0.28f), Offset(c.x + s * 0.36f, c.y + s * 0.28f), s * 0.035f, cap = StrokeCap.Round)
    }

    private fun arch(d: DrawScope, c: Offset, s: Float, ink: Color, second: Color) = with(d) {
        val w = s * 0.42f
        val path = Path().apply {
            moveTo(c.x - w / 2, c.y + s * 0.3f)
            lineTo(c.x - w / 2, c.y - s * 0.05f)
            quadraticTo(c.x - w / 2, c.y - s * 0.32f, c.x, c.y - s * 0.4f)
            quadraticTo(c.x + w / 2, c.y - s * 0.32f, c.x + w / 2, c.y - s * 0.05f)
            lineTo(c.x + w / 2, c.y + s * 0.3f)
        }
        drawPath(path, ink, style = Stroke(s * 0.04f, cap = StrokeCap.Round))
        tulip(this, Offset(c.x, c.y), s * 0.2f, second, ink)
        drawLine(ink, Offset(c.x, c.y + s * 0.08f), Offset(c.x, c.y + s * 0.28f), s * 0.03f)
        star(this, Offset(c.x - s * 0.4f, c.y + s * 0.15f), s * 0.06f, ink)
        star(this, Offset(c.x + s * 0.4f, c.y + s * 0.15f), s * 0.06f, ink)
    }

    private fun laurel(d: DrawScope, c: Offset, s: Float, ink: Color, second: Color) = with(d) {
        val r = s * 0.3f
        for (side in listOf(-1f, 1f)) {
            for (k in 0 until 5) {
                val a = (PI / 2 + side * (0.35 + k * 0.42)).toFloat()
                val o = Offset(c.x + r * cos(a), c.y + r * sin(a) * 0.85f)
                translate(o.x, o.y) {
                    drawOval(if (k % 2 == 0) ink else second, Offset(-s * 0.05f, -s * 0.025f), Size(s * 0.1f, s * 0.05f))
                }
            }
        }
        drawCircle(second, s * 0.07f, c)
        drawCircle(ink, s * 0.07f, c, style = Stroke(s * 0.025f))
    }

    /** The small mark beside the language name, repeated three times. */
    fun mark(d: DrawScope, lang: String, color: Color) = with(d) {
        val c = Offset(size.width / 2, size.height / 2)
        val r = size.minDimension / 2
        when (lang) {
            "zh" -> drawPath(Path().apply {
                moveTo(c.x, c.y - r); lineTo(c.x + r, c.y); lineTo(c.x, c.y + r); lineTo(c.x - r, c.y); close()
            }, color)
            "tr" -> star(this, c, r, color)
            "en" -> drawCircle(color, r * 0.8f, c)
            else -> drawPath(heartPath(c, r * 0.85f), color)
        }
    }

    fun rect(o: Offset, s: Size) = Rect(o, s)
}
