package com.taijobi.app

data class CedictHit(val simplified: String, val pinyin: String, val english: String) {
    /** CEDICT joins its senses with "; ". */
    val senses: List<String> get() = english.split("; ").filter { it.isNotBlank() }
}

data class WiktSense(val gloss: String, val example: String, val tags: List<String>)
/**
 * [ipa] as Wiktionary writes it ("/hɛrts/" or "[hɛʁt͡s]"), [gender] "m", "f", "n" or
 * "m/n"; both empty when the dictionary has none.
 */
data class WiktGroup(val pos: String, val senses: List<WiktSense>, val ipa: String = "", val gender: String = "") {
    /** "der", "die", "das" or "der/das" for a German noun. */
    val article: String?
        get() = gender.split("/").mapNotNull { mapOf("m" to "der", "f" to "die", "n" to "das")[it] }
            .joinToString("/").ifEmpty { null }
}
data class WiktEntry(val word: String, val groups: List<WiktGroup>) {
    val firstGloss: String get() = groups.firstOrNull()?.senses?.firstOrNull()?.gloss.orEmpty()

    /** The dictionary keys words in lowercase; German nouns and names are written capitalised. */
    val germanSpelling: String
        get() = if (groups.any { it.pos == "n" || it.pos == "name" }) word.replaceFirstChar { it.uppercaseChar() } else word

    /** Turkish keys are lowercase too; names get their capital back, Turkish-style (i → İ). */
    val turkishSpelling: String
        get() = if (groups.any { it.pos == "name" }) word.replaceFirstChar { it.titlecase(java.util.Locale.forLanguageTag("tr")) } else word
}

data class SearchResult(
    val zh: List<CedictHit>,
    val de: List<WiktEntry>,
    val en: List<WiktEntry>,
    val tr: List<WiktEntry>,
    /** Set when German only matched with umlauts added ("Hauser" → "Häuser"). */
    val umlaut: String?,
) {
    val isEmpty get() = zh.isEmpty() && de.isEmpty() && en.isEmpty() && tr.isEmpty()

    companion object {
        val EMPTY = SearchResult(emptyList(), emptyList(), emptyList(), emptyList(), null)
    }
}

data class Token(val text: String, val cjk: Boolean, val inDictionary: Boolean)

data class CompoundPart(val text: String, val base: String, val link: String, val gloss: String)

data class Component(val char: String, val definition: String, val isRadical: Boolean)
data class Decomposition(val radical: String, val definition: String, val components: List<Component>)

/** Make Me a Hanzi strokes: SVG paths and median points, 1024 box, y up. */
data class Strokes(val paths: List<String>, val medians: List<List<Pair<Int, Int>>>)

/** Where a word was found. */
data class Source(
    val kind: String, // "file" | "web" | "app"
    val name: String, // file name, site, or app label
    val page: Int? = null,
    val url: String? = null,
    val app: String? = null, // package name
    /** Full path when known (files in the Eigenheim folder): lets the list say "source gone". */
    val path: String? = null,
) {
    val label: String
        get() = when (kind) {
            "web" -> listOfNotNull(app, name).joinToString(" · ")
            "file" -> listOfNotNull(name, page?.let { "page $it" }).joinToString(" · ")
            else -> name
        }
}

/** A word looked up somewhere: the sentence, where the word sits in it, and where it was. */
data class Sighting(
    val id: String,
    val t: Long,
    val sentence: String,
    /** Start and length of the word in [sentence], in code points. */
    val at: Pair<Int, Int>?,
    val source: Source?,
)

data class Word(
    val id: String, // "lang:word"
    /** Last change, ms. */
    val t: Long,
    val word: String,
    val lang: String,
    val sightings: List<Sighting>,
    /** The note, relative to words/: "de/Herz.md". */
    val path: String = "",
    /** Stub number: the order words were first saved in. */
    val number: Int = 0,
    val putAway: Boolean = false,
    /** First saved, ms. */
    val added: Long = 0,
    val tags: List<String> = emptyList(),
)
