package com.taijobi.app.ui.stub

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.random.Random

/**
 * The front of a stub (Stub round 2, boards "word states" and "the entry").
 * One component for all five states; [StubData.state] decides what is on top.
 */
@Composable
fun StubFront(data: StubData, dark: Boolean, modifier: Modifier = Modifier) {
    val state = data.state
    val pair = Inks.pair(data.lang, data.source)
    val c = Inks.colors(pair, dark, quiet = state == StubState.PutAway)
    val density = LocalDensity.current
    var tearY by remember { mutableStateOf(300.dp) }
    val shape = StubShape(tearY = tearY, punches = data.punches, clipped = state == StubState.PutAway)

    Box(
        modifier
            .shadow(3.dp, shape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
            .clip(shape)
            .background(c.paper),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 14.dp, bottom = 14.dp)) {
            Canvas(Modifier.fillMaxWidth().height(22.dp)) { Ornaments.band(this, data.lang, c.ink, c.second) }
            Spacer(Modifier.height(12.dp))
            Frame(c) {
                if (state == StubState.JustMet) JustMetFace(data, c) else IssuedFace(data, c)
            }
            Spacer(Modifier.height(12.dp))
            LanguageRow(data, c)
            Spacer(Modifier.height(8.dp))
            NumberRow(data, c)
            Spacer(Modifier.height(14.dp))
            // The tear line; its position also places the notches.
            Canvas(
                Modifier.fillMaxWidth().height(1.dp).onGloballyPositioned {
                    val y = with(density) { (it.positionInParent().y + 14.dp.toPx()).toDp() }
                    if (abs((y - tearY).value) > 0.5f) tearY = y
                },
            ) {
                drawLine(
                    c.rule, Offset(-14.dp.toPx(), 0f), Offset(size.width + 14.dp.toPx(), 0f), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
                )
            }
            Spacer(Modifier.height(14.dp))
            Fields(data, c)
        }
        // A thin ring around each punch hole, so it reads as punched paper.
        if (data.punches > 0) {
            Canvas(Modifier.matchParentSize()) {
                val r = 4.dp.toPx()
                for (i in 0 until data.punches) {
                    val y = punchCentreY(i).toPx()
                    if (y > tearY.toPx() - 15.dp.toPx()) break
                    drawCircle(c.rule, r + 0.6.dp.toPx(), Offset(size.width - r - 3.dp.toPx(), y), style = Stroke(1.dp.toPx()))
                }
            }
        }
        if (state == StubState.FoundOften) {
            RoundStamp(data.sightings, c, Modifier.align(Alignment.BottomEnd).offset(x = (-18).dp, y = (-22).dp))
        }
    }
}

/** Double rule in the first ink around the face. */
@Composable
private fun Frame(c: StubColors, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxWidth()
            .border(2.dp, c.ink)
            .padding(4.dp)
            .border(1.dp, c.ink)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun IssuedFace(data: StubData, c: StubColors) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.width(120.dp).height(52.dp)) { Ornaments.crest(this, data.lang, size.height * 1.35f, c.ink, c.second) }
        Spacer(Modifier.height(6.dp))
        Headword(data, c, max = if (data.isCjk) (if (data.word.codePointCount(0, data.word.length) == 1) 96.dp else 60.dp) else 64.dp)
        data.reading?.let {
            Spacer(Modifier.height(6.dp))
            BasicText(
                if (data.isCjk) it else "/$it/",
                style = TextStyle(fontFamily = StubFonts.serif, fontStyle = FontStyle.Italic, fontSize = 17.sp, color = c.muted, textAlign = TextAlign.Center),
            )
        }
    }
}

/** Looked up, not saved: the sentence is the biggest thing on the stub. */
@Composable
private fun JustMetFace(data: StubData, c: StubColors) {
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText(data.word, style = TextStyle(fontFamily = StubFonts.serif, fontWeight = FontWeight.Bold, fontSize = 30.sp, color = c.text))
            data.reading?.let {
                BasicText(if (data.isCjk) it else "/$it/", style = TextStyle(fontFamily = StubFonts.serif, fontStyle = FontStyle.Italic, fontSize = 15.sp, color = c.muted))
            }
        }
        Spacer(Modifier.height(10.dp))
        if (data.sentence != null) {
            MarkedSentence(data.sentence, data.at, c, data.word.hashCode())
        } else {
            BasicText(
                "No sentence yet.",
                style = TextStyle(fontFamily = StubFonts.serif, fontSize = 19.sp, color = c.muted, lineHeight = 1.5.em),
            )
        }
    }
}

/**
 * The headword as big as it fits, from [max] down to 26 sp, on one line; a
 * German compound that still doesn't fit breaks at its joins (soft hyphens).
 * Never grows with the system font past [max]: it wraps instead.
 */
@Composable
private fun Headword(data: StubData, c: StubColors, max: Dp) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val maxPx = constraints.maxWidth
        val base = TextStyle(fontFamily = StubFonts.serif, fontWeight = FontWeight.Bold, color = c.text, textAlign = TextAlign.Center, lineHeight = 1.08.em)
        val fit = remember(data.word, maxPx, max) {
            val top = with(density) { max.toSp() }.value
            val min = 26f
            var s = top
            var single: Float? = null
            while (s >= min) {
                val r = measurer.measure(AnnotatedString(data.word), base.copy(fontSize = s.sp), softWrap = false, maxLines = 1)
                if (r.size.width <= maxPx) { single = s; break }
                s -= 2f
            }
            single
        }
        val text = if (fit != null) data.word else breakable(data.word, data.parts)
        val size = (fit ?: with(density) { (max * 0.56f).toSp() }.value.coerceAtLeast(26f)).sp
        var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
        BasicText(
            text,
            style = base.copy(fontSize = size, hyphens = Hyphens.Auto, lineBreak = LineBreak.Heading),
            softWrap = fit == null,
            onTextLayout = { layout = it },
            modifier = Modifier.padding(bottom = 8.dp).drawBehind {
                val l = layout ?: return@drawBehind
                // The red pencil line under the last line of the word.
                val last = l.lineCount - 1
                val left = l.getLineLeft(last)
                val right = l.getLineRight(last)
                val y = l.getLineBottom(last) + 2.dp.toPx()
                pencil(this, left - 4.dp.toPx(), right + 4.dp.toPx(), y, c.pencil, data.word.hashCode(), 3.dp.toPx())
            },
        )
    }
}

/**
 * [word] with soft hyphens at its compound joins, never changing a letter.
 * Joins are placed only where the parts line up with the word; where they
 * don't (old spelling "Schiffahrt" from "Schiff" + "fahrt"), that join gets no
 * break rather than a word that differs from the one saved.
 */
fun breakable(word: String, parts: List<String>): String {
    if (parts.size < 2) return word
    val shy = '\u00AD'
    val out = StringBuilder()
    var i = 0
    for ((k, part) in parts.withIndex()) {
        val p = part.lowercase()
        val rest = word.substring(i).lowercase()
        val take = when {
            rest.startsWith(p) -> p.length
            // Elided letter: the part's first letter is the previous part's last.
            k > 0 && p.length > 1 && rest.startsWith(p.substring(1)) -> {
                if (out.isNotEmpty() && out.last() == shy) out.setLength(out.length - 1)
                p.length - 1
            }
            else -> return word
        }
        out.append(word, i, i + take)
        i += take
        if (k < parts.size - 1) out.append(shy)
    }
    return if (i == word.length) out.toString() else word
}

/** A slightly irregular hand-drawn stroke, the same for the same word every time. */
fun pencil(d: DrawScope, x0: Float, x1: Float, y: Float, color: Color, seed: Int, width: Float) = with(d) {
    val r = Random(seed)
    val w = x1 - x0
    val wob = width * 0.6f
    val path = Path().apply {
        moveTo(x0, y + r.nextFloat() * wob)
        cubicTo(
            x0 + w * 0.3f, y - wob + r.nextFloat() * wob,
            x0 + w * 0.7f, y + r.nextFloat() * wob,
            x1, y - wob * 0.5f + r.nextFloat() * wob,
        )
    }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round))
}

/** The sentence with the word highlighted and pencil-underlined. */
@Composable
private fun MarkedSentence(sentence: String, at: Pair<Int, Int>?, c: StubColors, seed: Int) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val range = remember(sentence, at) {
        at?.let {
            val cps = sentence.codePoints().toArray()
            if (it.first < 0 || it.first + it.second > cps.size) null
            else {
                val start = sentence.offsetByCodePoints(0, it.first)
                start to sentence.offsetByCodePoints(start, it.second)
            }
        }
    }
    BasicText(
        sentence,
        style = TextStyle(fontFamily = StubFonts.serif, fontSize = 19.sp, lineHeight = 1.6.em, color = c.text),
        onTextLayout = { layout = it },
        modifier = Modifier.drawBehind {
            val l = layout ?: return@drawBehind
            val (a, b) = range ?: return@drawBehind
            drawPath(l.getPathForRange(a, b), c.highlight)
            val first = l.getLineForOffset(a)
            val last = l.getLineForOffset(b - 1)
            for (line in first..last) {
                val x0 = if (line == first) l.getHorizontalPosition(a, true) else l.getLineLeft(line)
                val x1 = if (line == last) l.getHorizontalPosition(b, true) else l.getLineRight(line)
                pencil(this, x0, x1, l.getLineBaseline(line) + 4.dp.toPx(), c.pencil, seed + line, 1.8.dp.toPx())
            }
        },
    )
}

@Composable
private fun LanguageRow(data: StubData, c: StubColors) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BasicText(data.languageName, style = TextStyle(fontFamily = StubFonts.serif, fontSize = 19.sp, color = c.text))
        data.grammar?.let {
            Spacer(Modifier.width(8.dp))
            BasicText(it, style = TextStyle(fontFamily = StubFonts.serif, fontStyle = FontStyle.Italic, fontSize = 16.sp, color = c.muted))
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(3) { Canvas(Modifier.size(7.dp)) { Ornaments.mark(this, data.lang, c.ink) } }
        }
    }
}

@Composable
private fun NumberRow(data: StubData, c: StubColors) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (data.number == null) {
            BasicText("№ ––––", style = TextStyle(fontFamily = StubFonts.mono, fontSize = capped(15.sp), color = c.muted))
            Spacer(Modifier.weight(1f))
            BasicText("NOT SAVED", style = label(c))
        } else {
            Box(
                Modifier.rotate(-2f)
                    .border(1.8.dp, c.text.copy(alpha = c.text.alpha * 0.9f), RoundedCornerShape(3.dp))
                    .padding(horizontal = 8.dp, vertical = 1.dp),
            ) {
                BasicText(
                    "№ %04d".format(data.number),
                    style = TextStyle(fontFamily = StubFonts.stamp, fontSize = capped(24.sp), color = c.text, fontFeatureSettings = "tnum"),
                )
            }
            Spacer(Modifier.weight(1f))
            if (data.total > 0) BasicText("OF ${data.total}", style = label(c))
        }
    }
}

@Composable
private fun Fields(data: StubData, c: StubColors) {
    val saved = data.number != null
    Column {
        Field("SOURCE", if (saved) data.source ?: "not noted yet" else "–", c, faint = saved && data.source == null)
        Spacer(Modifier.height(12.dp))
        Row {
            Box(Modifier.weight(1f)) { Field(data.placeLabel, if (saved) data.place ?: "–" else "–", c) }
            Box(Modifier.weight(1f)) { Field("DATE", if (saved) data.date ?: "–" else "–", c) }
        }
    }
}

@Composable
private fun Field(name: String, value: String, c: StubColors, faint: Boolean = false) {
    Column {
        BasicText(name, style = label(c))
        Spacer(Modifier.height(3.dp))
        BasicText(
            value,
            maxLines = 2,
            style = TextStyle(fontFamily = StubFonts.mono, fontSize = capped(15.sp), color = if (faint) c.muted else c.text, fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun label(c: StubColors) = TextStyle(
    fontFamily = StubFonts.mono, fontWeight = FontWeight.Bold, fontSize = capped(12.sp),
    letterSpacing = 0.12.em, color = c.text, fontFeatureSettings = "tnum",
)

/** The round "12× FOUND" stamp, struck a little crooked. */
@Composable
private fun RoundStamp(n: Int, c: StubColors, modifier: Modifier) {
    Box(
        modifier.rotate(-14f).size(62.dp).border(1.8.dp, c.ink, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText("$n×", style = TextStyle(fontFamily = StubFonts.stamp, fontSize = 20.sp, color = c.ink, fontFeatureSettings = "tnum"))
            BasicText("FOUND", style = TextStyle(fontFamily = StubFonts.mono, fontWeight = FontWeight.Bold, fontSize = 7.sp, letterSpacing = 0.2.em, color = c.ink))
        }
    }
}

/** Stub labels and fields grow with the system font only up to 130 %, so the stub keeps its shape. */
@Composable
private fun capped(size: TextUnit): TextUnit {
    val scale = LocalDensity.current.fontScale
    return if (scale <= 1.3f) size else (size.value * 1.3f / scale).sp
}
