package com.taijobi.app.ui

import android.os.Build
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.taijobi.app.Ask
import com.taijobi.app.Boot
import com.taijobi.app.Dictionaries
import com.taijobi.app.Entry
import com.taijobi.app.Lookup
import com.taijobi.app.Native
import com.taijobi.app.Prompt
import com.taijobi.app.Speech
import com.taijobi.app.Word
import com.taijobi.app.WordList
import com.taijobi.app.ui.stub.BarText
import com.taijobi.app.ui.stub.Inks
import com.taijobi.app.ui.stub.MarkedSentence
import com.taijobi.app.ui.stub.Met
import com.taijobi.app.ui.stub.Ornaments
import com.taijobi.app.ui.stub.Paper
import com.taijobi.app.ui.stub.PaperBar
import com.taijobi.app.ui.stub.StubFonts
import com.taijobi.app.ui.stub.StubFront
import com.taijobi.app.ui.stub.foundIn
import com.taijobi.app.ui.stub.groupsOf
import com.taijobi.app.ui.stub.isNewPlace
import com.taijobi.app.ui.stub.languageLine
import com.taijobi.app.ui.stub.placeOf
import com.taijobi.app.ui.stub.routeOf
import com.taijobi.app.ui.stub.shortDay
import com.taijobi.app.ui.stub.stubOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Facts for the character tiles: pinyin from CEDICT, stroke count from Make Me a Hanzi. */
data class Tile(val ch: String, val pinyin: String, val strokes: Int?)

/**
 * The entry is the stub (board "the entry"): the front for the glance, the
 * back for reading. Flip in the bar or by tapping the stub. [startFront]
 * opens on the front (from the word list); a lookup opens on the back.
 */
@Composable
fun EntryScreen(
    word: String,
    lang: String?,
    context: Context?,
    startFront: Boolean,
    onBack: () -> Unit,
    onCharacter: (String) -> Unit,
    onWord: (String, String?) -> Unit,
) {
    val dark = isSystemInDarkTheme()
    var entry by remember(word, lang) { mutableStateOf<Entry?>(null) }
    var tiles by remember(word) { mutableStateOf<List<Tile>>(emptyList()) }
    LaunchedEffect(word, lang, Dictionaries.version, Boot.ready) {
        if (!Boot.ready) return@LaunchedEffect
        val e = withContext(Dispatchers.IO) {
            Lookup.entry(word, lang).also { if (it.lang == "zh") tiles = tiles(it) }
        }
        entry = e
    }
    val e = entry
    val saved = e?.let { WordList.find(it.lang, it.word) }
    var front by rememberSaveable(word) { mutableStateOf(startFront) }
    val turn by animateFloatAsState(if (front) 0f else 1f, tween(420), label = "flip")
    // The sentence the back shows; a tap on a place shows that one.
    var shown by remember(word, context) { mutableStateOf(context) }
    val met = context?.let { Met(it.sentence, it.at, it.source) }

    Box(Modifier.fillMaxSize().background(Paper.ground(dark))) {
        if (e != null) {
            val onFront = turn < 0.5f
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    rotationY = if (onFront) turn * 180f else turn * 180f - 180f
                    cameraDistance = 16f * density
                },
            ) {
                if (onFront) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(barPadding())) {
                        Spacer(Modifier.height(16.dp))
                        val data = stubOf(e, saved, WordList.words.size, if (saved == null) met else null)
                        StubFront(data, dark, Modifier.fillMaxWidth().clickable { front = false })
                    }
                } else {
                    Back(e, saved, shown ?: saved?.let { latest(it) }, tiles, dark,
                        onPlace = { shown = it }, onWord = onWord, onCharacter = onCharacter)
                }
            }
        }

        Box(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            PaperBar(dark) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
                if (e != null) {
                    val c = LocalContext.current
                    IconButton(onClick = { Speech.say(c, e.word, e.lang) }) { Icon(Icons.AutoMirrored.Outlined.VolumeUp, "Speak") }
                    IconButton(onClick = { front = !front }) { Icon(Icons.Outlined.SwapHoriz, if (front) "Show the back" else "Show the front") }
                    AskMenu(e, shown) { open -> IconButton(onClick = open) { Icon(Icons.Outlined.ContentCopy, "Ask a chat model") } }
                    Spacer(Modifier.weight(1f))
                    if (e.blocks.isNotEmpty()) SaveAction(e, saved, context, met)
                } else {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** Save, Add place (a sentence the saved word doesn't have yet), or the number with a way to remove the word. */
@Composable
private fun SaveAction(e: Entry, saved: Word?, context: Context?, met: Met?) {
    val save = { WordList.save(e.word, e.lang, context?.sentence, context?.at, context?.source) }
    when {
        saved == null -> BarText("Save", Icons.Outlined.BookmarkBorder) { save() }
        isNewPlace(saved, met) -> BarText("Add place", Icons.Outlined.BookmarkAdd) { save() }
        else -> {
            var open by remember { mutableStateOf(false) }
            Box {
                BarText("№ %04d".format(saved.number), Icons.Filled.Bookmark, mono = true) { open = true }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(
                        text = { Text("Remove from word list") },
                        onClick = { open = false; WordList.remove(saved.id) },
                    )
                }
            }
        }
    }
}

/** "hours, o'clock (indicating …)" → "hours": a chip has room for one sense. */
private fun firstSense(gloss: String) = gloss.split(", ", "; ", " (").first().trim()

private fun latest(w: Word): Context? = w.sightings.maxByOrNull { it.t }?.let { Context(it.sentence, it.at, it.source) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Back(
    e: Entry,
    saved: Word?,
    shown: Context?,
    tiles: List<Tile>,
    dark: Boolean,
    onPlace: (Context) -> Unit,
    onWord: (String, String?) -> Unit,
    onCharacter: (String) -> Unit,
) {
    val ink = Inks.colors(Inks.pair(e.lang, null), dark).copy(text = MaterialTheme.colorScheme.onSurface)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(barPadding())) {
        Spacer(Modifier.height(20.dp))
        FlowRow(verticalArrangement = Arrangement.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(e.word, fontFamily = StubFonts.serif, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 36.sp,
                modifier = Modifier.align(Alignment.Bottom))
            e.reading?.let {
                Text(it, fontFamily = StubFonts.serif, fontStyle = FontStyle.Italic, fontSize = 18.sp, color = muted,
                    modifier = Modifier.align(Alignment.Bottom).padding(bottom = 4.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Canvas(Modifier.size(8.dp)) { Ornaments.mark(this, e.lang, ink.ink) }
            Spacer(Modifier.width(8.dp))
            Text(languageLine(e), fontSize = 14.sp, color = muted)
        }

        Section("Where I read it")
        if (shown != null) {
            MarkedSentence(shown.sentence, shown.at, ink, e.word.hashCode(), 20.sp)
            placeOf(shown.source)?.let { Text(it, fontFamily = StubFonts.mono, fontSize = 14.sp, color = muted, modifier = Modifier.padding(top = 4.dp)) }
        } else {
            Text(
                "No sentence yet. Next time you look it up while reading, the sentence is kept here.",
                fontSize = 16.sp, lineHeight = 23.sp, color = muted,
            )
        }

        if (tiles.isNotEmpty()) {
            Section("Characters")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                tiles.take(6).forEach { t -> CharTile(t, dark) { onCharacter(t.ch) } }
            }
        }

        if (e.parts.size > 1) {
            Section("Parts")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                e.parts.forEach { p ->
                    Surface(shape = RoundedCornerShape(10.dp), color = Paper.chip(dark),
                        modifier = Modifier.clickable { onWord(p.base.ifBlank { p.text }, "de") }) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                            Text(p.text, fontFamily = StubFonts.serif, fontSize = 18.sp)
                            if (p.gloss.isNotBlank()) Text(firstSense(p.gloss), fontSize = 12.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        if (e.blocks.isEmpty()) {
            Section("Meaning")
            Text("Not in any dictionary on this phone.", fontSize = 16.sp, color = muted)
        }
        val groups = groupsOf(e)
        groups.forEachIndexed { i, g ->
            Section(g.title ?: g.dictionary)
            g.meanings.forEachIndexed { n, m ->
                Row(Modifier.padding(vertical = 4.dp)) {
                    Text("${n + 1}", fontSize = 14.sp, color = muted, modifier = Modifier.width(26.dp).padding(top = 2.dp))
                    Column {
                        Text(m.text, fontSize = 16.sp, lineHeight = 23.sp)
                        if (m.example.isNotBlank()) Text(m.example, fontSize = 14.sp, lineHeight = 20.sp, color = muted, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
            // Credit the dictionary once, under its last group.
            if (groups.getOrNull(i + 1)?.dictionary != g.dictionary && g.title != null) {
                Text(g.dictionary, fontSize = 12.sp, color = muted, modifier = Modifier.padding(top = 4.dp))
            }
        }

        if (saved != null && saved.sightings.isNotEmpty()) {
            Section(foundIn(saved.sightings.size))
            PlaceRoute(saved, shown, onPlace)
        }

        Section("Ask a chat model")
        AskRows(e, shown)
    }
}

/** A section heading: small capitals, spaced, muted. */
@Composable
private fun Section(text: String) {
    Text(
        text.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.08.em,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 26.dp, bottom = 8.dp),
    )
}

/** The places as a route: a ring per place on a dotted line; the last three, "show all" for the rest. */
@Composable
private fun PlaceRoute(w: Word, shown: Context?, onPlace: (Context) -> Unit) {
    var all by remember(w.id) { mutableStateOf(false) }
    val route = routeOf(w.sightings, all)
    val line = MaterialTheme.colorScheme.onSurfaceVariant
    val rows = route.shown.size + if (route.more > 0) 1 else 0
    route.shown.forEachIndexed { i, s ->
        val here = shown?.sentence == s.sentence
        Row(
            Modifier.fillMaxWidth().height(36.dp).clickable { onPlace(Context(s.sentence, s.at, s.source)) }
                .drawBehind { routeMark(line, first = i == 0, last = i == rows - 1, ring = true) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(26.dp))
            Text(placeOf(s.source) ?: "no source noted", fontSize = 16.sp,
                fontWeight = if (here) FontWeight.SemiBold else FontWeight.Normal,
                color = if (s.source == null) line else MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(shortDay(s.t), fontFamily = StubFonts.mono, fontSize = 13.sp, color = line)
        }
    }
    if (route.more > 0) {
        Row(
            Modifier.fillMaxWidth().height(32.dp).clickable { all = true }
                .drawBehind { routeMark(line, first = false, last = true, ring = false) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(26.dp))
            Text("and ${route.more} more · show all", fontSize = 15.sp, color = line)
        }
    }
}

/** One stop on the route: a ring, and the dotted line to the stops above and below. */
private fun DrawScope.routeMark(color: Color, first: Boolean, last: Boolean, ring: Boolean) {
    val x = 7.dp.toPx()
    val y = size.height / 2
    val r = 6.dp.toPx()
    val dots = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()))
    val w = 1.2.dp.toPx()
    if (!first) drawLine(color, Offset(x, 0f), Offset(x, if (ring) y - r else y), w, pathEffect = dots)
    if (!last) drawLine(color, Offset(x, if (ring) y + r else y), Offset(x, size.height), w, pathEffect = dots)
    if (ring) drawCircle(color, r, Offset(x, y), style = Stroke(1.6.dp.toPx()))
}

/** Copy the prompt, or open it in ChatGPT or Claude, as plain rows. */
@Composable
private fun AskRows(e: Entry, shown: Context?) {
    val c = LocalContext.current
    val prompt = { Prompt.text(e, shown?.sentence, shown?.source?.label, null) }
    val divider = MaterialTheme.colorScheme.outlineVariant
    AskRow(Icons.Outlined.ContentCopy, "Copy prompt") {
        Ask.copy(c, prompt())
        // Android 13+ shows its own "Copied" confirmation.
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(c, "Prompt copied", Toast.LENGTH_SHORT).show()
    }
    HorizontalDivider(color = divider)
    AskRow(Icons.AutoMirrored.Outlined.OpenInNew, "Open in ChatGPT") { Ask.open(c, Ask.chatGptUrl(prompt())) }
    HorizontalDivider(color = divider)
    AskRow(Icons.AutoMirrored.Outlined.OpenInNew, "Open in Claude") { Ask.open(c, Ask.claudeUrl(prompt())) }
}

@Composable
private fun AskRow(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(48.dp).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(14.dp))
        Text(text, fontSize = 16.sp)
    }
}

private fun tiles(e: Entry): List<Tile> {
    val chars = e.word.codePoints().toArray().map { String(Character.toChars(it)) }
    // Each character's syllable in this word (足 is zú in 画蛇添足, not its first entry's jù).
    val syllables = e.reading?.split(" ")?.takeIf { it.size == chars.size }
    return chars.mapIndexedNotNull { i, ch -> if (Lookup.isCjk(ch)) tile(ch, syllables?.get(i)) else null }
}

private fun tile(ch: String, syllable: String?): Tile {
    val pinyin = syllable ?: Native.cedict(ch).firstOrNull()?.pinyin.orEmpty()
    return Tile(ch, pinyin, Native.strokes(ch)?.paths?.size)
}

@Composable
private fun CharTile(t: Tile, dark: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = Paper.bar(dark),
        modifier = Modifier.size(width = 60.dp, height = 70.dp).clickable(onClick = onClick),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(t.ch, fontFamily = StubFonts.serif, fontSize = 28.sp)
            Text(t.pinyin, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
