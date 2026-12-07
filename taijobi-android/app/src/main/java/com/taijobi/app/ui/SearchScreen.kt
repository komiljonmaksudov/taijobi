package com.taijobi.app.ui

import android.content.Context as AndroidContext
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.taijobi.app.Boot
import com.taijobi.app.Dictionaries
import com.taijobi.app.Downloads
import com.taijobi.app.DictScan
import com.taijobi.app.DictKind
import com.taijobi.app.Lookup
import com.taijobi.app.Native
import com.taijobi.app.SearchResult
import com.taijobi.app.Token
import com.taijobi.app.WordList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Last lookups, newest first, on this device only. */
object Recent {
    fun list(ctx: AndroidContext): List<String> =
        ctx.getSharedPreferences("recent", 0).getString("q", "")!!.split('\n').filter { it.isNotBlank() }

    fun add(ctx: AndroidContext, q: String) {
        val l = (listOf(q) + list(ctx).filter { it != q }).take(12)
        ctx.getSharedPreferences("recent", 0).edit().putString("q", l.joinToString("\n")).apply()
    }
}

/** A pasted Chinese sentence rather than a word. */
fun isSentence(q: String) = Lookup.isCjk(q) && (q.codePointCount(0, q.length) > 6 || q.any { it in "，。！？；：、,.!?" })

data class Hit(val word: String, val lang: String?, val reading: String, val meaning: String)
data class Group(val name: String, val note: String?, val hits: List<Hit>)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(focus: Boolean, onOpen: (word: String, lang: String?, ctx: Context?) -> Unit, onWordList: () -> Unit, onSettings: () -> Unit) {
    val ctx = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var groups by remember { mutableStateOf<List<Group>>(emptyList()) }
    var tokens by remember { mutableStateOf<List<Token>>(emptyList()) }
    val q = query.trim()
    LaunchedEffect(q, Dictionaries.version, Boot.ready) {
        delay(150)
        // Assigned after withContext, so a search overtaken by newer typing never lands.
        val (t, g) = withContext(Dispatchers.IO) {
            val t = if (isSentence(q)) Native.splitSentence(q) else emptyList()
            t to if (q.isEmpty() || t.isNotEmpty()) emptyList() else groups(Native.search(q), q)
        }
        tokens = t
        groups = g
    }
    fun open(word: String, lang: String?, c: Context? = null) {
        Recent.add(ctx, word)
        onOpen(word, lang, c)
    }

    val focuser = remember { FocusRequester() }
    LaunchedEffect(focus) { if (focus) focuser.requestFocus() }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        LazyColumn(Modifier.fillMaxSize().imePadding().padding(horizontal = 20.dp), contentPadding = barPadding()) {
            item { Title("Search", Modifier.padding(top = 12.dp)) }
            if (Dictionaries.rows.none { it.state.name == "OK" || it.state.name == "NEW" }) {
                item { NoDictionaries(onSettings) }
            }
            if (tokens.isNotEmpty()) item {
                Label("Sentence · tap a word", Modifier.padding(top = 12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    var cp = 0
                    tokens.forEach { t ->
                        val start = cp
                        cp += t.text.codePointCount(0, t.text.length)
                        if (t.cjk) {
                            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.clickable { open(t.text, "zh", Context(q, start to t.text.codePointCount(0, t.text.length), null)) }) {
                                Text(t.text, fontFamily = Serif, fontSize = 24.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                            }
                        } else {
                            Text(t.text, fontSize = 24.sp, modifier = Modifier.padding(vertical = 4.dp))
                        }
                    }
                }
            }
            if (q.isEmpty()) {
                val recent = Recent.list(ctx)
                if (recent.isNotEmpty()) item {
                    Label("Recent lookups", Modifier.padding(top = 12.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        recent.forEach { r -> AssistChip(onClick = { open(r, null) }, label = { Text(r) }) }
                    }
                }
                val sentences = WordList.words.flatMap { w -> w.sightings.map { w to it } }.sortedByDescending { it.second.t }.take(5)
                if (sentences.isNotEmpty()) item { Label("Last sentences", Modifier.padding(top = 16.dp)) }
                items(sentences, key = { it.second.id }) { (w, s) ->
                    Column(Modifier.fillMaxWidth().clickable { open(w.word, w.lang, Context(s.sentence, s.at, s.source)) }.padding(vertical = 10.dp)) {
                        Text(marked(s.sentence, s.at, 40), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        SourceLine(s.source, Modifier.padding(top = 2.dp))
                    }
                }
            }
            if (q.isNotEmpty() && tokens.isEmpty() && groups.all { it.hits.isEmpty() }) item {
                Grey("Nothing for “$q” in the dictionaries on this phone.", MaterialTheme.typography.bodyLarge, Modifier.padding(top = 24.dp))
            }
            groups.filter { it.hits.isNotEmpty() }.forEach { g ->
                item(key = "g-${g.name}") {
                    Label(g.name, Modifier.padding(top = 16.dp))
                    g.note?.let { Grey(it, MaterialTheme.typography.bodySmall) }
                }
                items(g.hits, key = { "${g.name}-${it.word}-${it.reading}" }) { h ->
                    Column(Modifier.fillMaxWidth().clickable { open(h.word, h.lang) }.padding(vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            val cjk = Lookup.isCjk(h.word)
                            Text(h.word, fontFamily = if (cjk) Serif else null, fontSize = if (cjk) 26.sp else 20.sp, fontWeight = FontWeight.Medium)
                            if (h.reading.isNotEmpty()) {
                                Spacer(Modifier.width(10.dp))
                                Text(h.reading, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                        Grey(h.meaning, MaterialTheme.typography.bodyMedium, Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
        FloatingBar {
            TextField(
                value = query, onValueChange = { query = it },
                placeholder = { Text("Look up a word", maxLines = 1) },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, "Clear") } },
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                ),
                modifier = Modifier.weight(1f).focusRequester(focuser),
            )
            BarIcon(Icons.Outlined.BookmarkBorder, "Word list", onClick = onWordList)
            BarIcon(Icons.Outlined.Settings, "Settings", onClick = onSettings)
        }
    }
}

private fun groups(r: SearchResult, q: String): List<Group> {
    fun wikt(name: String, lang: String, list: List<com.taijobi.app.WiktEntry>, note: String? = null) =
        Group(name, note, list.map { Hit(when (lang) { "de" -> it.germanSpelling; "tr" -> it.turkishSpelling; else -> it.word }, lang, "", it.firstGloss) })
    // The best match first: an exact headword moves its dictionary to the top.
    val all = listOf(
        Group("CC-CEDICT", null, r.zh.map { Hit(it.simplified, "zh", it.pinyin, it.senses.take(3).joinToString("; ")) }),
        wikt("Wiktionary Deutsch", "de", r.de, r.umlaut?.let { "Showing results for $it" }),
        wikt("Wiktionary English", "en", r.en),
        wikt("Wiktionary Türkçe", "tr", r.tr),
    ) + Dictionaries.starDicts.map { d -> Group(d.name, null, d.search(q).map { (w, text) -> Hit(w, null, "", text.lineSequence().first()) }) }
    return all.sortedByDescending { g -> g.hits.any { it.word.equals(q, ignoreCase = true) || it.word == r.umlaut } }
}

@Composable
private fun NoDictionaries(onSettings: () -> Unit) {
    val ctx = LocalContext.current
    val chinese = listOf(DictKind.CEDICT, DictKind.DECOMP, DictKind.STROKES)
    val busy = Downloads.progress.isNotEmpty()
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Column(Modifier.padding(20.dp)) {
            Text("No dictionaries yet", style = MaterialTheme.typography.titleMedium)
            Grey("They download once from taijobi.com and stay on this phone.", MaterialTheme.typography.bodyMedium, Modifier.padding(top = 4.dp))
            if (busy) {
                val done = Downloads.progress.values.filter { it >= 0f }
                Grey("Downloading… ${if (done.isEmpty()) "" else "${(done.first() * 100).toInt()} %"}", MaterialTheme.typography.titleSmall, Modifier.padding(top = 12.dp))
            } else {
                fun mb(k: List<DictKind>) = DictScan.size(Downloads.items.filter { it.kind in k }.sumOf { it.bytes })
                Button(onClick = { Downloads.start(ctx, chinese + DictKind.DEDICT) }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Text("Chinese + German · ${mb(chinese + DictKind.DEDICT)}")
                }
                TextButton(onClick = onSettings, modifier = Modifier.fillMaxWidth()) { Text("Choose in Settings (English is ${mb(listOf(DictKind.ENDICT))})") }
            }
            Downloads.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
