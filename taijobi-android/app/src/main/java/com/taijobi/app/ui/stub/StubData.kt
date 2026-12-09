package com.taijobi.app.ui.stub

/**
 * What a stub shows. Facts (reading, part of speech, gender) come from the
 * dictionaries; number, sightings and the put-away flag from the word list.
 */
data class StubData(
    val word: String,
    /** "zh" | "de" | "en" | "tr" */
    val lang: String,
    /** IPA as the dictionary writes it ("/hɛrts/"), pinyin for Chinese; null when there is none. */
    val reading: String? = null,
    /** Short part of speech as the dictionary gives it ("n", "v", "adj", …). */
    val pos: String? = null,
    /** German nouns: "der" | "die" | "das". */
    val article: String? = null,
    /** Stub number, counted in the order words were first saved; null = not saved yet. */
    val number: Int? = null,
    /** Words in the binder, for "OF 51". */
    val total: Int = 0,
    val source: String? = null,
    /** "p. 34" for files, the site for web pages. */
    val place: String? = null,
    val placeLabel: String = "PAGE",
    val date: String? = null,
    /** The sentence the word was met in, and where it sits (code points). */
    val sentence: String? = null,
    val at: Pair<Int, Int>? = null,
    /** How many places it was found in (1 = only where it was saved). */
    val sightings: Int = 0,
    val putAway: Boolean = false,
    /** German compound joins, for breaking a long headword: "Donau", "dampf", … */
    val parts: List<String> = emptyList(),
)

/** The five states of board "word states", in the order a word goes through them. */
enum class StubState { JustMet, Saved, MetAgain, FoundOften, PutAway }

/** From this many sightings the round stamp goes on. */
const val FOUND_OFTEN = 12

val StubData.state: StubState
    get() = when {
        number == null -> StubState.JustMet
        putAway -> StubState.PutAway
        sightings >= FOUND_OFTEN -> StubState.FoundOften
        sightings >= 2 -> StubState.MetAgain
        else -> StubState.Saved
    }

/** Punch holes: one per sighting after the first, at most what fits on the edge. */
val StubData.punches: Int get() = if (number == null) 0 else (sightings - 1).coerceIn(0, 5)

val StubData.isCjk: Boolean get() = lang == "zh"

/** "Deutsch", "中文", … as the stub prints the language. */
val StubData.languageName: String
    get() = when (lang) {
        "de" -> "Deutsch"
        "zh" -> "中文"
        "tr" -> "Türkçe"
        else -> "English"
    }

/** "n. das", "v.", "adj." — only what the dictionary gave. */
val StubData.grammar: String?
    get() {
        val p = pos?.let { if (it.endsWith(".")) it else "$it." }
        return listOfNotNull(p, article).joinToString(" ").ifEmpty { null }
    }
