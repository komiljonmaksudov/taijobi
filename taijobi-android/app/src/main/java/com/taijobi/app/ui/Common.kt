package com.taijobi.app.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.taijobi.app.Source
import java.io.File

/** A sentence and where the looked-up word sits in it (code points). */
data class Context(val sentence: String, val at: Pair<Int, Int>?, val source: Source?)

/**
 * [sentence] with the word underlined. Longer than [max] code points: cut around
 * the word with "…" on the cut sides.
 */
fun marked(sentence: String, at: Pair<Int, Int>?, max: Int = Int.MAX_VALUE): AnnotatedString {
    val cps = sentence.codePoints().toArray()
    var from = 0
    var to = cps.size
    if (cps.size > max) {
        val center = at?.let { it.first + it.second / 2 } ?: 0
        from = (center - max / 2).coerceIn(0, cps.size - max)
        to = from + max
    }
    fun s(a: Int, b: Int) = String(cps, a.coerceIn(from, to), (b.coerceIn(from, to) - a.coerceIn(from, to)))
    return buildAnnotatedString {
        if (from > 0) append("…")
        if (at == null || at.first < 0 || at.first + at.second > cps.size) {
            append(s(from, to))
        } else {
            append(s(from, at.first))
            withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) { append(s(at.first, at.first + at.second)) }
            append(s(at.first + at.second, to))
        }
        if (to < cps.size) append("…")
    }
}

/** Where [word] first occurs in [sentence], as (start, length) in code points. */
fun findWord(sentence: String, word: String): Pair<Int, Int>? {
    val i = sentence.indexOf(word).takeIf { it >= 0 } ?: sentence.lowercase().indexOf(word.lowercase()).takeIf { it >= 0 } ?: return null
    return sentence.codePointCount(0, i) to word.codePointCount(0, word.length)
}

fun sourceGone(s: Source?) = s?.path != null && !File(s.path).exists()

@Composable
fun SourceLine(source: Source?, modifier: Modifier = Modifier) {
    if (source == null) return
    val gone = sourceGone(source)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        val icon = when (source.kind) {
            "file" -> Icons.Outlined.Description
            "web" -> Icons.Outlined.Public
            else -> Icons.Outlined.Apps
        }
        Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(6.dp))
        Text(
            source.label,
            style = MaterialTheme.typography.bodySmall.copy(
                textDecoration = if (gone) TextDecoration.LineThrough else null,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
        if (gone) {
            Spacer(Modifier.width(8.dp))
            Text("source gone · sentence kept", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = 8.dp, bottom = 4.dp))
}

@Composable
fun Grey(text: String, style: TextStyle = MaterialTheme.typography.bodySmall, modifier: Modifier = Modifier) {
    Text(text, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

/** A screen's heading: words only, nothing to press (actions live in the bar). */
@Composable
fun Title(text: String, modifier: Modifier = Modifier, note: String? = null) {
    androidx.compose.foundation.layout.Row(modifier, verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
        Text(text, style = MaterialTheme.typography.headlineMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
        if (note != null) Grey(note, MaterialTheme.typography.titleMedium, Modifier.padding(start = 12.dp, bottom = 4.dp))
    }
}
