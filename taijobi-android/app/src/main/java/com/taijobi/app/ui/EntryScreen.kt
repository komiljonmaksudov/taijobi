package com.taijobi.app.ui

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.taijobi.app.Boot
import com.taijobi.app.Dictionaries
import com.taijobi.app.Entry
import com.taijobi.app.Lookup
import com.taijobi.app.Native
import com.taijobi.app.Speech
import com.taijobi.app.WordList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SENTENCE_MAX = 60

/** Facts for the character tiles: pinyin from CEDICT, stroke count from Make Me a Hanzi. */
data class Tile(val ch: String, val pinyin: String, val strokes: Int?)

@Composable
fun EntryScreen(
    word: String,
    lang: String?,
    context: Context?,
    autoAsk: Boolean,
    onBack: () -> Unit,
    onCharacter: (String) -> Unit,
    onAsk: (Entry, String?) -> Unit,
) {
    val ctx = LocalContext.current
    var entry by remember(word, lang) { mutableStateOf<Entry?>(null) }
    var tiles by remember(word) { mutableStateOf<List<Tile>>(emptyList()) }
    LaunchedEffect(word, lang, Dictionaries.version, Boot.ready) {
        if (!Boot.ready) return@LaunchedEffect
        val e = withContext(Dispatchers.IO) {
            Lookup.entry(word, lang).also { if (it.lang == "zh") tiles = tiles(it) }
        }
        entry = e
        if (autoAsk) onAsk(e, null)
    }
    val e = entry
    val saved = e != null && WordList.find(e.lang, e.word) != null

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Grey(e?.let { langLabel(it) } ?: "", MaterialTheme.typography.titleMedium, Modifier.weight(1f))
            IconButton(onClick = {
                val text = buildString {
                    append(word)
                    e?.reading?.let { append(" · $it") }
                    e?.short?.takeIf { it.isNotEmpty() }?.let { append("\n$it") }
                    context?.let { append("\n\n${it.sentence}") }
                }
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
            }) { Icon(Icons.Outlined.Share, "Share") }
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            if (context != null) SentenceCard(context)

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 16.dp)) {
                val cjk = Lookup.isCjk(word)
                Text(
                    word,
                    fontFamily = if (cjk) Serif else null,
                    fontSize = if (cjk) 56.sp else 40.sp,
                    fontWeight = if (cjk) FontWeight.Normal else FontWeight.Medium,
                    lineHeight = if (cjk) 64.sp else 46.sp,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(12.dp))
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.size(48.dp).clip(CircleShape).clickable { Speech.say(ctx, word, e?.lang ?: "en") }) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Outlined.VolumeUp, "Say it") }
                }
            }
            e?.reading?.let { Text(it, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Normal) }

            when {
                e == null -> {}
                e.blocks.isEmpty() -> Grey("Not in any dictionary on this phone.", MaterialTheme.typography.bodyLarge, Modifier.padding(top = 16.dp))
                else -> Blocks(e)
            }

            if (e != null && e.parts.size > 1) Parts(e)

            if (e != null) {
                Spacer(Modifier.height(20.dp))
                Button(onClick = { onAsk(e, null) }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Chat, null)
                    Spacer(Modifier.width(10.dp))
                    Text(if (context != null) "Ask about this sentence" else "Ask about this word", style = MaterialTheme.typography.titleMedium)
                }
                Suggestions(e, context != null) { onAsk(e, it) }
            }

            if (tiles.isNotEmpty()) {
                Label("Characters · tap for stroke order", Modifier.padding(top = 12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    tiles.take(6).forEach { t -> CharTile(t, Modifier.weight(1f)) { onCharacter(t.ch) } }
                }
            }
            Spacer(Modifier.height(24.dp))
        }

        if (e != null && e.blocks.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                OutlinedButton(
                    onClick = {
                        if (saved) WordList.remove(WordList.wordId(e.lang, e.word))
                        else WordList.save(e.word, e.lang, context?.sentence, context?.at, context?.source)
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Icon(if (saved) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, null)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        when {
                            saved -> "Saved · tap to remove"
                            context != null -> "Save with sentence"
                            else -> "Save to word list"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}

private fun langLabel(e: Entry): String {
    val l = when (e.lang) { "zh" -> "中文"; "de" -> "Deutsch"; else -> "English" }
    val pos = e.blocks.firstOrNull()?.pos?.takeIf { it.isNotBlank() }
        ?: if (e.lang == "zh" && e.blocks.any { b -> b.meanings.any { "(idiom)" in it.text } }) "idiom" else null
    return listOfNotNull(l, pos).joinToString(" · ")
}

private fun tiles(e: Entry): List<Tile> =
    e.word.codePoints().toArray().map { String(Character.toChars(it)) }.filter { Lookup.isCjk(it) }.map(::tile)

private fun tile(ch: String): Tile {
    val pinyin = Native.cedict(ch).firstOrNull()?.pinyin.orEmpty()
    return Tile(ch, pinyin, Native.strokes(ch)?.paths?.size)
}

@Composable
private fun SentenceCard(c: Context) {
    var full by remember(c) { mutableStateOf(false) }
    val length = c.sentence.codePointCount(0, c.sentence.length)
    val uri = c.source?.url
    val ctx = LocalContext.current
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(Modifier.padding(20.dp)) {
            SourceLine(c.source)
            Text(
                marked(c.sentence, c.at, if (full) Int.MAX_VALUE else SENTENCE_MAX),
                style = MaterialTheme.typography.titleLarge.copy(lineHeight = 34.sp),
                modifier = Modifier.padding(top = 8.dp),
            )
            if (length > SENTENCE_MAX || uri != null) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (length > SENTENCE_MAX) {
                        TextButton(onClick = { full = !full }) {
                            Text(if (full) "Shorter" else "Full sentence · $length characters", fontWeight = FontWeight.Medium)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (uri != null) TextButton(onClick = {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(uri))) }
                    }) { Text("Open page") }
                }
            }
        }
    }
}

@Composable
private fun Blocks(e: Entry) {
    var n = 0
    var lastDict: String? = null
    e.blocks.forEachIndexed { i, b ->
        val nextDict = e.blocks.getOrNull(i + 1)?.dictionary
        if (b.reading != null && i > 0) Text(b.reading, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
        if (b.pos != null && (b.pos != e.blocks.getOrNull(i - 1)?.pos || lastDict != b.dictionary)) {
            Grey(b.pos, MaterialTheme.typography.labelLarge, Modifier.padding(top = 12.dp))
        }
        if (lastDict != b.dictionary) n = 0
        Column(Modifier.padding(top = 12.dp)) {
            b.meanings.forEach { m ->
                n++
                Row(Modifier.padding(vertical = 3.dp)) {
                    Text("$n.", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(28.dp), textAlign = TextAlign.End)
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(m.text, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 26.sp))
                        if (m.example.isNotBlank()) Grey(m.example, MaterialTheme.typography.bodyMedium, Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
        if (nextDict != b.dictionary) Grey(b.dictionary, MaterialTheme.typography.labelMedium, Modifier.padding(top = 6.dp))
        lastDict = b.dictionary
    }
}

@Composable
private fun Parts(e: Entry) {
    Label("Parts", Modifier.padding(top = 12.dp))
    e.parts.forEach { p ->
        Row(Modifier.padding(vertical = 2.dp)) {
            Text(if (p.link.isEmpty()) p.base else "${p.base} + ${p.link}", fontWeight = FontWeight.Medium, modifier = Modifier.width(140.dp))
            Grey(p.gloss, MaterialTheme.typography.bodyMedium)
        }
    }
    Grey("Wiktionary Deutsch · each part's first meaning", MaterialTheme.typography.labelMedium, Modifier.padding(top = 4.dp))
}

/** Fixed questions: the model only explains, so the suggestions come from us, not from it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Suggestions(e: Entry, hasSentence: Boolean, onPick: (String) -> Unit) {
    val qs = suggestions(e, hasSentence)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        qs.forEach { q ->
            OutlinedButton(onClick = { onPick(q) }, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Text(q, fontWeight = FontWeight.Normal)
            }
        }
    }
}

fun suggestions(e: Entry, hasSentence: Boolean): List<String> = when {
    hasSentence && e.lang == "zh" -> listOf("What does ${e.word} do here?", "Formal or casual?")
    hasSentence -> listOf("What does it mean here?", "Formal or casual?")
    e.lang == "zh" -> listOf("How is ${e.word} used?", "Formal or casual?")
    else -> listOf("How is it used?", "Formal or casual?")
}

@Composable
private fun CharTile(t: Tile, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = MaterialTheme.colorScheme.background,
        modifier = modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(t.ch, fontFamily = Serif, fontSize = 30.sp)
            Grey(listOfNotNull(t.pinyin.ifEmpty { null }, t.strokes?.toString()).joinToString(" · "), MaterialTheme.typography.bodySmall)
        }
    }
}
