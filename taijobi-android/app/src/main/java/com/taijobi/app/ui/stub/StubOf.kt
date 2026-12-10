package com.taijobi.app.ui.stub

import com.taijobi.app.Entry
import com.taijobi.app.Source
import com.taijobi.app.Word
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A stub for [entry]: facts from the dictionary, number and places from the
 * saved [word] (null = just met). [met] is where the word is being looked up
 * now (the sentence and source another app handed over), if anywhere.
 */
fun stubOf(entry: Entry, word: Word?, total: Int, met: Met? = null, zone: ZoneId = ZoneId.systemDefault()): StubData {
    val first = word?.sightings?.minByOrNull { it.t }
    val source = first?.source ?: if (word == null) met?.source else null
    val (pos, article) = grammarOf(entry.blocks.firstOrNull()?.pos)
    return StubData(
        word = word?.word ?: entry.word,
        lang = entry.lang,
        reading = entry.reading,
        pos = pos,
        article = article,
        number = word?.number?.takeIf { it > 0 },
        total = total,
        source = source?.name,
        // A web page's site is already the source; the second field says which app it was read in.
        place = if (source?.kind == "web") source.app else source?.page?.let { "p. $it" },
        placeLabel = if (source?.kind == "web") "VIA" else "PAGE",
        date = word?.added?.takeIf { it > 0 }?.let { day(it, zone) },
        sentence = first?.sentence ?: met?.sentence,
        at = if (first != null) first.at else met?.at,
        sightings = word?.sightings?.size ?: 0,
        putAway = word?.putAway ?: false,
        parts = entry.parts.map { it.text },
    )
}

/** Where a word is being met right now. */
data class Met(val sentence: String?, val at: Pair<Int, Int>?, val source: Source?)

/** "noun · das" (as Lookup writes a block's part of speech) → ("n", "das"). */
fun grammarOf(pos: String?): Pair<String?, String?> {
    if (pos.isNullOrBlank()) return null to null
    val bits = pos.split(" · ")
    val article = bits.getOrNull(1)?.takeIf { it in setOf("der", "die", "das", "der/das", "der/die", "die/das") }
    val short = when (bits[0]) {
        "noun" -> "n"; "verb" -> "v"; "adjective" -> "adj"; "adverb" -> "adv"
        "pronoun" -> "pron"; "preposition" -> "prep"; "conjunction" -> "conj"
        "interjection" -> "interj"; "numeral" -> "num"; "particle" -> "part"
        else -> bits[0]
    }
    return short to article
}

/** "8 Dec 2026" */
fun day(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).format(Instant.ofEpochMilli(ms).atZone(zone))

/**
 * The typewriter line under the lookup sheet's tear line. Just met: where
 * it was met. Saved: how many places, and whether this one is new.
 */
fun sheetNote(word: Word?, met: Met?): String? {
    val from = met?.source?.label?.takeIf { it.isNotBlank() }?.let { "from $it" }
    if (word == null) return from
    val n = word.sightings.size
    return when {
        n == 0 && isNewPlace(word, met) -> "Saved · this sentence isn't kept yet"
        n == 0 -> "Saved · no sentence kept yet"
        isNewPlace(word, met) -> "Saved · ${foundIn(n)} · not this one yet"
        else -> "Saved · ${foundIn(n)}"
    }
}

/** "found in 1 place", "found in 4 places" */
fun foundIn(n: Int) = if (n == 1) "found in 1 place" else "found in $n places"

/** True when [met] carries a sentence the saved [word] doesn't have yet. */
fun isNewPlace(word: Word?, met: Met?): Boolean {
    val s = met?.sentence?.trim()
    if (word == null || s.isNullOrEmpty()) return false
    return word.sightings.none { it.sentence.trim() == s }
}
