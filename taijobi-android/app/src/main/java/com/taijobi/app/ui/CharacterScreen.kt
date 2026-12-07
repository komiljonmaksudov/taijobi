package com.taijobi.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.taijobi.app.Decomposition
import com.taijobi.app.Lookup
import com.taijobi.app.Native
import com.taijobi.app.Strokes
import com.taijobi.app.Word
import com.taijobi.app.WordList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val STROKE_MS = 550

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CharacterScreen(ch: String, onBack: () -> Unit, onCharacter: (String) -> Unit, onWord: (Word) -> Unit) {
    var strokes by remember(ch) { mutableStateOf<Strokes?>(null) }
    var decomp by remember(ch) { mutableStateOf<Decomposition?>(null) }
    var pinyin by remember(ch) { mutableStateOf("") }
    var meaning by remember(ch) { mutableStateOf("") }
    LaunchedEffect(ch) {
        withContext(Dispatchers.IO) {
            strokes = Native.strokes(ch)
            decomp = Native.decompose(ch)
            Native.cedict(ch).firstOrNull()?.let { pinyin = it.pinyin; meaning = it.senses.firstOrNull().orEmpty() }
        }
    }
    val inList = WordList.words.filter { ch in it.word }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Grey("Character", MaterialTheme.typography.titleMedium)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            val s = strokes
            if (s != null && s.paths.isNotEmpty()) {
                var run by remember(ch) { mutableIntStateOf(0) }
                Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                    StrokeOrder(s, run, Modifier.fillMaxWidth().aspectRatio(1f))
                    IconButton(onClick = { run++ }, modifier = Modifier.align(Alignment.BottomEnd)) {
                        Icon(Icons.Outlined.Replay, "Draw again")
                    }
                }
            } else {
                Text(ch, fontFamily = Serif, fontSize = 160.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                if (s == null && strokes == null) Grey("No stroke data for this character.")
            }

            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 8.dp)) {
                Text(pinyin, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.width(12.dp))
                s?.let { Grey("${it.paths.size} strokes", MaterialTheme.typography.titleMedium) }
            }
            if (meaning.isNotEmpty()) Text(meaning, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp))
            Grey("CC-CEDICT · Make Me a Hanzi", MaterialTheme.typography.labelMedium, Modifier.padding(top = 4.dp))

            decomp?.let { d ->
                if (d.radical.isNotEmpty()) {
                    Label("Radical", Modifier.padding(top = 16.dp))
                    Text(d.radical, fontFamily = Serif, fontSize = 28.sp)
                }
                if (d.components.isNotEmpty()) {
                    Label("Components", Modifier.padding(top = 12.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        d.components.forEach { c ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                color = MaterialTheme.colorScheme.background,
                                modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable { if (Lookup.isCjk(c.char)) onCharacter(c.char) },
                            ) {
                                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(c.char, fontFamily = Serif, fontSize = 24.sp)
                                    if (c.definition.isNotEmpty()) {
                                        Spacer(Modifier.width(8.dp))
                                        Grey(c.definition.take(28), MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Label("In your word list", Modifier.padding(top = 16.dp))
            if (inList.isEmpty()) Grey("No saved word uses $ch yet.", MaterialTheme.typography.bodyMedium)
            inList.forEach { w ->
                Row(Modifier.fillMaxWidth().clickable { onWord(w) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(w.word, fontFamily = Serif, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.width(12.dp))
                    Grey(Lookup.short(w.word, w.lang), MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

/** Make Me a Hanzi strokes, drawn one after another along their medians. */
@Composable
fun StrokeOrder(s: Strokes, run: Int, modifier: Modifier) {
    val outlines = remember(s) { s.paths.map { PathParser().parsePathString(it).toPath() } }
    val medians = remember(s) {
        s.medians.map { pts ->
            Path().apply { pts.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x.toFloat(), y.toFloat()) else lineTo(x.toFloat(), y.toFloat()) } }
        }
    }
    val t = remember(s) { Animatable(0f) }
    LaunchedEffect(s, run) {
        t.snapTo(0f)
        t.animateTo(outlines.size.toFloat(), tween(outlines.size * STROKE_MS, easing = LinearEasing))
    }
    val ink = MaterialTheme.colorScheme.onSurface
    val ghost = MaterialTheme.colorScheme.surfaceContainerHigh
    Canvas(modifier) {
        val k = size.width / 1024f
        // Make Me a Hanzi: 1024 box, y up, baseline at 900.
        withTransform({
            translate(top = 900f * k)
            scale(k, -k, pivot = Offset.Zero)
        }) {
            outlines.forEach { drawPath(it, ghost) }
            outlines.forEachIndexed { i, outline ->
                val p = (t.value - i).coerceIn(0f, 1f)
                if (p >= 1f) drawPath(outline, ink)
                else if (p > 0f) clipPath(outline) {
                    val m = PathMeasure().apply { setPath(medians.getOrNull(i) ?: Path(), false) }
                    val seg = Path()
                    m.getSegment(0f, m.length * p, seg, true)
                    drawPath(seg, ink, style = Stroke(width = 150f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}
