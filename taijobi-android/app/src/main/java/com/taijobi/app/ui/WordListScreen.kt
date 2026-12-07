package com.taijobi.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.taijobi.app.Dictionaries
import com.taijobi.app.Lookup
import com.taijobi.app.Sighting
import com.taijobi.app.Word
import com.taijobi.app.WordList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar

@Composable
fun WordListScreen(onOpen: (Word, Sighting?) -> Unit, onSearch: () -> Unit, onSettings: () -> Unit) {
    var bySource by rememberSaveable { mutableStateOf(false) }
    val words = WordList.words
    var shorts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    LaunchedEffect(words, Dictionaries.version) {
        shorts = withContext(Dispatchers.IO) { words.associate { it.id to Lookup.short(it.word, it.lang) } }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), contentPadding = barPadding()) {
            item {
                Title("Word list", Modifier.padding(top = 12.dp, bottom = 4.dp), note = if (words.size == 1) "1 word" else "${words.size} words")
            }
            if (words.isEmpty()) item {
                Grey(
                    "No saved words yet. Look a word up, here or from any app's text selection menu, and save it with its sentence.",
                    MaterialTheme.typography.bodyLarge, Modifier.padding(vertical = 24.dp),
                )
            }
            if (!bySource) {
                byDate(words).forEach { (label, list) ->
                    item(key = "h-$label") { Label(label, Modifier.padding(top = 8.dp)) }
                    items(list, key = { it.id }) { w ->
                        Row(w, w.sightings.firstOrNull(), shorts[w.id].orEmpty()) { onOpen(w, w.sightings.firstOrNull()) }
                    }
                }
            } else {
                bySourceGroups(words).forEach { (label, list) ->
                    item(key = "h-$label") {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                            Label(label, Modifier.weight(1f, fill = false))
                            Spacer(Modifier.width(8.dp))
                            Grey("${list.size}")
                        }
                    }
                    items(list, key = { "${label}-${it.second.id}" }) { (w, s) ->
                        Row(w, s, shorts[w.id].orEmpty(), showSource = false) { onOpen(w, s) }
                    }
                }
            }
        }
        FloatingBar {
            BarIcon(Icons.Outlined.Search, "Search", onClick = onSearch)
            BarIcon(Icons.Outlined.Bookmark, "Word list", selected = true) {}
            BarFill()
            SingleChoiceSegmentedButtonRow(Modifier.width(150.dp)) {
                SegmentedButton(!bySource, { bySource = false }, SegmentedButtonDefaults.itemShape(0, 2), icon = {}) { Text("Date") }
                SegmentedButton(bySource, { bySource = true }, SegmentedButtonDefaults.itemShape(1, 2), icon = {}) { Text("Source") }
            }
            BarIcon(Icons.Outlined.Settings, "Settings", onClick = onSettings)
        }
    }
}

@Composable
private fun Row(w: Word, s: Sighting?, short: String, showSource: Boolean = true, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            val cjk = Lookup.isCjk(w.word)
            Text(w.word, fontFamily = if (cjk) Serif else null, fontSize = if (cjk) 26.sp else 22.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(10.dp))
            Text(short, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (s != null) {
            Text(marked(s.sentence, s.at, 34), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            if (showSource) SourceLine(s?.source, Modifier.weight(1f, fill = false))
            if (w.sightings.size > 1) {
                Spacer(Modifier.width(8.dp))
                Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Text("found in ${w.sightings.size} places", style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

private fun byDate(words: List<Word>): List<Pair<String, List<Word>>> {
    val day = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    val d = 86_400_000L
    return words.groupBy {
        when {
            it.t >= day -> "Today"
            it.t >= day - d -> "Yesterday"
            it.t >= day - 7 * d -> "Last week"
            it.t >= day - 31 * d -> "Last month"
            else -> "Earlier"
        }
    }.toList()
}

/** One group per source (a PDF, a website, an app); a word found in two places shows in both. */
private fun bySourceGroups(words: List<Word>): List<Pair<String, List<Pair<Word, Sighting>>>> =
    words.flatMap { w -> w.sightings.map { w to it } }
        .groupBy { it.second.source?.let { s -> if (s.kind == "web") s.name else s.label.substringBefore(" · page") } ?: "No source" }
        .toList()
        .sortedByDescending { (_, l) -> l.maxOf { it.second.t } }
