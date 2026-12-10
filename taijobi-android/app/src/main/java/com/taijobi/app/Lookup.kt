package com.taijobi.app

/** One dictionary's say about a word. */
data class Meaning(val text: String, val example: String = "")
data class Block(val dictionary: String, val reading: String?, val pos: String?, val meanings: List<Meaning>)

/** Everything the entry screen shows as fact. All of it comes from the dictionaries. */
data class Entry(val word: String, val lang: String, val blocks: List<Block>, val parts: List<CompoundPart>) {
    val reading get() = blocks.firstNotNullOfOrNull { it.reading }
    val short get() = blocks.firstOrNull()?.meanings?.firstOrNull()?.text.orEmpty()
}

object Lookup {
    fun isCjk(s: String) = s.codePoints().anyMatch { Character.UnicodeScript.of(it) == Character.UnicodeScript.HAN }

    /** [lang] is a hint ("de", "en", "tr", "zh"); null lets the dictionaries decide. */
    fun entry(word: String, lang: String? = null): Entry {
        val w = word.trim()
        if (isCjk(w)) {
            val blocks = Native.cedict(w).map { h ->
                Block("CC-CEDICT", h.pinyin, null, h.senses.map { Meaning(it) })
            } + starDict(w)
            return Entry(w, "zh", blocks, emptyList())
        }
        val found = Native.search(w)
        val deHits = found.de.filter { it.word.equals(w, ignoreCase = true) }
        val de = deHits.flatMap { wikt(it, "Wiktionary Deutsch") }
        val en = found.en.filter { it.word.equals(w, ignoreCase = true) }.flatMap { wikt(it, "Wiktionary English") }
        val key = w.replace('İ', 'i')
        val trHits = found.tr.filter { it.word.equals(key, ignoreCase = true) }
        val tr = trHits.flatMap { wikt(it, "Wiktionary Türkçe") }
        val l = lang ?: when { de.isNotEmpty() -> "de"; tr.isNotEmpty() && en.isEmpty() -> "tr"; else -> "en" }
        val blocks = when (l) { "de" -> de + en + tr; "tr" -> tr + en + de; else -> en + de + tr } + starDict(w)
        // A word no dictionary has may still be a German compound of words it has.
        val parts = if (l == "de" || de.isNotEmpty() || blocks.isEmpty()) Native.splitCompound(w) else emptyList()
        val spelled = when (l) {
            "de" -> deHits.firstOrNull()?.germanSpelling ?: w
            "tr" -> trHits.firstOrNull()?.turkishSpelling ?: w
            else -> w
        }
        return Entry(spelled, l, blocks, parts)
    }

    private fun wikt(e: WiktEntry, name: String) = e.groups.map { g ->
        val pos = listOfNotNull(POS[g.pos] ?: g.pos.ifBlank { null }, g.article).joinToString(" · ").ifEmpty { null }
        Block(name, g.ipa.ifBlank { null }, pos, g.senses.map { s ->
            val tags = s.tags.filter { it.isNotBlank() }.joinToString(", ")
            Meaning(if (tags.isEmpty()) s.gloss else "($tags) ${s.gloss}", s.example)
        })
    }

    /** The codes compile-wiktdict.ts writes, spelled out. */
    private val POS = mapOf(
        "n" to "noun", "v" to "verb", "adj" to "adjective", "adv" to "adverb", "prep" to "preposition",
        "conj" to "conjunction", "pron" to "pronoun", "det" to "determiner", "intj" to "interjection",
        "num" to "numeral", "part" to "particle", "pfx" to "prefix", "sfx" to "suffix", "phr" to "phrase",
        "prov" to "proverb", "name" to "name", "abbr" to "abbreviation",
    )

    private fun starDict(w: String) = Dictionaries.starDicts.mapNotNull { d ->
        d.lookup(w)?.let { text -> Block(d.name, null, null, text.lines().filter { it.isNotBlank() }.map { Meaning(it) }) }
    }

    private val shortCache = HashMap<String, String>()

    /** The first meaning, for word list rows. Cached until the dictionaries change. */
    fun short(word: String, lang: String): String = synchronized(shortCache) {
        shortCache.getOrPut("$lang:$word:${Dictionaries.version}") { entry(word, lang).short }
    }
}
