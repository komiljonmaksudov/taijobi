package com.taijobi.app.ui.stub

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/**
 * The stub front laid on its side, for the lookup sheet (Stub round 2,
 * board "lookup sheet"): ornament band, headword with its red pencil line,
 * reading, number or "№ ––––", one line of meaning, the tear line and a
 * typewriter [note] under it. Readable in a second; nothing else on it.
 */
@Composable
fun StubSide(data: StubData, meaning: String, note: String?, dark: Boolean, modifier: Modifier = Modifier) {
    val state = data.state
    val c = Inks.colors(Inks.pair(data.lang, data.source), dark, quiet = state == StubState.PutAway)
    val density = LocalDensity.current
    var tearY by remember { mutableStateOf(110.dp) }
    val shape = StubShape(tearY = tearY, punches = data.punches, clipped = state == StubState.PutAway, punchTop = 52.dp)

    Box(
        modifier
            .shadow(2.dp, shape, ambientColor = Color.Black.copy(alpha = 0.2f), spotColor = Color.Black.copy(alpha = 0.2f))
            .clip(shape)
            .background(c.paper),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 14.dp)) {
            Canvas(Modifier.fillMaxWidth().height(18.dp).clipToBounds()) { Ornaments.band(this, data.lang, c.ink, c.second) }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                // Word and reading share what the number leaves; the word gets two thirds.
                Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
                    SideHeadword(data, c, Modifier.weight(2f, fill = false))
                    data.reading?.let {
                        Spacer(Modifier.width(10.dp))
                        BasicText(
                            it, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = TextStyle(fontFamily = StubFonts.serif, fontStyle = FontStyle.Italic, fontSize = 17.sp, color = c.muted),
                            modifier = Modifier.weight(1f, fill = false).padding(bottom = 10.dp),
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Box(Modifier.padding(bottom = 10.dp)) { SideNumber(data, c) }
            }
            if (meaning.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                BasicText(
                    meaning, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFamily = StubFonts.inter, fontSize = 17.sp, lineHeight = 1.35.em, color = c.text),
                )
            }
            Spacer(Modifier.height(12.dp))
            Canvas(
                Modifier.fillMaxWidth().height(1.dp).onGloballyPositioned {
                    val y = with(density) { (it.positionInParent().y + 12.dp.toPx()).toDp() }
                    if (abs((y - tearY).value) > 0.5f) tearY = y
                },
            ) {
                drawLine(
                    c.rule, Offset(-16.dp.toPx(), 0f), Offset(size.width + 16.dp.toPx(), 0f), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
                )
            }
            Spacer(Modifier.height(10.dp))
            BasicText(
                note ?: " ", maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = StubFonts.mono, fontSize = 14.sp, color = c.muted, fontFeatureSettings = "tnum"),
            )
        }
    }
}

/** One line, 40 sp down to 22 sp, with the red pencil line under it. */
@Composable
private fun SideHeadword(data: StubData, c: StubColors, modifier: Modifier) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    BasicText(
        data.word,
        maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 22.sp, maxFontSize = 40.sp, stepSize = 2.sp),
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(fontFamily = StubFonts.serif, fontWeight = FontWeight.Bold, color = c.text, lineHeight = 1.1.em),
        onTextLayout = { layout = it },
        modifier = modifier.padding(bottom = 8.dp).drawBehind {
            val l = layout ?: return@drawBehind
            pencil(this, l.getLineLeft(0) - 2.dp.toPx(), l.getLineRight(0) + 3.dp.toPx(), l.getLineBottom(0) + 3.dp.toPx(), c.pencil, data.word.hashCode(), 2.6.dp.toPx())
        },
    )
}

@Composable
private fun SideNumber(data: StubData, c: StubColors) {
    val n = data.number
    if (n == null) {
        BasicText("№ ––––", style = TextStyle(fontFamily = StubFonts.mono, fontSize = 15.sp, color = c.muted))
    } else {
        Box(
            Modifier.rotate(-2f)
                .border(1.6.dp, c.text.copy(alpha = c.text.alpha * 0.9f), RoundedCornerShape(3.dp))
                .padding(horizontal = 6.dp),
        ) {
            BasicText("№ %04d".format(n), style = TextStyle(fontFamily = StubFonts.stamp, fontSize = 20.sp, color = c.text, fontFeatureSettings = "tnum"))
        }
    }
}
