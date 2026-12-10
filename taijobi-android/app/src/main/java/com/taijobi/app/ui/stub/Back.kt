package com.taijobi.app.ui.stub

import com.taijobi.app.Entry
import com.taijobi.app.Meaning
import com.taijobi.app.Sighting
import com.taijobi.app.Source
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * What the back of the stub reads (board "the entry"): meanings grouped by
 * part of speech, numbers starting again in each group, and the places a
 * word was found as a route.
 */

/** One run of meanings under one heading ("NOUN · DAS HERZ"), from one dictionary. */
data class MeaningGroup(val title: String?, val dictionary: String, val meanings: List<Meaning>)

/**
 * The entry's blocks as groups. Blocks next to each other with the same
 * heading and dictionary become one group. Chinese has no part of speech in
 * CC-CEDICT, so its groups are headed by the reading when there is more than one.
 */
fun groupsOf(e: Entry): List<MeaningGroup> {
    val readings = e.blocks.mapNotNull { it.reading }.distinct()
    val idiom = e.lang == "zh" && e.blocks.any { b -> b.meanings.any { "(idiom)" in it.text } }
    val out = mutableListOf<MeaningGroup>()
    for (b in e.blocks) {
        val title = when {
            b.pos != null -> heading(b.pos, e.word)
            e.lang == "zh" && readings.size > 1 && b.reading != null -> b.reading.uppercase()
            idiom -> "IDIOM"
            else -> null
        }
        val last = out.lastOrNull()
        if (last != null && last.title == title && last.dictionary == b.dictionary) {
            out[out.lastIndex] = last.copy(meanings = last.meanings + b.meanings)
        } else {
            out += MeaningGroup(title, b.dictionary, b.meanings)
        }
    }
    return out
}

/** "noun · das" for "Herz" → "NOUN · DAS HERZ"; "verb" → "VERB". */
fun heading(pos: String, word: String): String {
    val bits = pos.split(" · ")
    val article = bits.getOrNull(1)
    return if (article == null) bits[0].uppercase() else "${bits[0].uppercase()} · ${article.uppercase()} ${word.uppercase()}"
}

/** The places shown on the back: the last [SHOWN], oldest first, unless all are asked for. */
data class Route(val shown: List<Sighting>, val more: Int)

const val SHOWN = 3

fun routeOf(sightings: List<Sighting>, all: Boolean = false): Route {
    val sorted = sightings.sortedBy { it.t }
    if (all || sorted.size <= SHOWN) return Route(sorted, 0)
    return Route(sorted.takeLast(SHOWN), sorted.size - SHOWN)
}

/** "Der Steppenwolf, p. 34", "tagesschau.de", "Signal"; null when nothing was noted. */
fun placeOf(s: Source?): String? = when {
    s == null -> null
    s.kind == "file" && s.page != null -> "${s.name}, p. ${s.page}"
    else -> s.name.ifBlank { null }
}

/** "8 Dec" */
fun shortDay(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH).format(Instant.ofEpochMilli(ms).atZone(zone))

/** "German · n. das", "Chinese · idiom" */
fun languageLine(e: Entry): String {
    val name = when (e.lang) { "zh" -> "Chinese"; "de" -> "German"; "tr" -> "Turkish"; else -> "English" }
    val (pos, article) = grammarOf(e.blocks.firstOrNull()?.pos)
    val grammar = when {
        pos != null -> listOfNotNull(if (pos.length <= 6) "$pos." else pos, article).joinToString(" ")
        e.lang == "zh" && e.blocks.any { b -> b.meanings.any { "(idiom)" in it.text } } -> "idiom"
        else -> null
    }
    return listOfNotNull(name, grammar).joinToString(" · ")
}
