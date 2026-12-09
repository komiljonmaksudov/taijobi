package com.taijobi.app.ui.stub

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Centre y of punch [i]; the shape and its ring drawing use the same spacing. */
fun punchCentreY(i: Int, top: Dp = 96.dp, gap: Dp = 15.dp): Dp = top + gap * i

/**
 * The ticket outline, drawn in code (no images): scalloped top and bottom
 * edges, a notch at both ends of the tear line, punch holes along the right
 * edge (one per sighting after the first), and a clipped corner when the word
 * is put away. Everything is cut out of a rectangle, so the screen shows
 * through the holes.
 */
class StubShape(
    private val tearY: Dp,
    private val punches: Int = 0,
    private val clipped: Boolean = false,
    private val scallop: Dp = 4.dp,
    private val pitch: Dp = 11.dp,
    private val notch: Dp = 7.dp,
    private val punch: Dp = 4.dp,
    private val punchTop: Dp = 96.dp,
    private val punchGap: Dp = 15.dp,
    private val corner: Dp = 34.dp,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        var path = Path().apply { addRect(Rect(Offset.Zero, size)) }
        val cut = Path()
        // Scallops: half-circles bitten out of the top and bottom edges, centred
        // so both ends of each edge finish on a whole bite.
        val r = scallop.toPx()
        val n = maxOf(1, (size.width / pitch.toPx()).toInt())
        val step = size.width / n
        for (i in 0..n) {
            val x = i * step
            cut.addOval(Rect(Offset(x, 0f), r))
            cut.addOval(Rect(Offset(x, size.height), r))
        }
        // Tear-line notches.
        val y = tearY.toPx()
        cut.addOval(Rect(Offset(0f, y), notch.toPx()))
        cut.addOval(Rect(Offset(size.width, y), notch.toPx()))
        // Punches along the right edge, inside the paper.
        val pr = punch.toPx()
        for (i in 0 until punches) {
            val cy = punchTop.toPx() + i * punchGap.toPx()
            if (cy > y - punchGap.toPx()) break
            cut.addOval(Rect(Offset(size.width - pr - 3.dp.toPx(), cy), pr))
        }
        if (clipped) {
            val c = corner.toPx()
            cut.moveTo(size.width - c, 0f)
            cut.lineTo(size.width, 0f)
            cut.lineTo(size.width, c)
            cut.close()
        }
        path = Path.combine(PathOperation.Difference, path, cut)
        Outline.Generic(path)
    }
}
