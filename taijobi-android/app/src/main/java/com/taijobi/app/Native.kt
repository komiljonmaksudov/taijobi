package com.taijobi.app

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * libtaijobi over JNI. The library has one shared result buffer, so every call
 * goes through [lock] (same rule as wimg's LibWimg).
 */
object Native {
    init {
        System.loadLibrary("taijobi")
        System.loadLibrary("taijobi-jni")
    }

    @JvmStatic private external fun call(op: Int, input: ByteArray): ByteArray?
    @JvmStatic private external fun openDict(path: ByteArray): Int
    @JvmStatic private external fun closeDict(kind: Int)

    private val lock = ReentrantLock()

    private fun json(op: Int, input: String): String? =
        lock.withLock { call(op, input.toByteArray())?.toString(Charsets.UTF_8) }

    /** Returns the dictionary kind (1 cedict … 5 dedict) or a negative error. */
    fun open(path: String): Int = lock.withLock { openDict(path.toByteArray()) }

    fun close(kind: Int) = lock.withLock { closeDict(kind) }

    fun search(query: String): SearchResult {
        // Turkish keys store "İ" as "i"; the engine only lowercases ASCII.
        val o = json(1, query.replace('İ', 'i'))?.let(::JSONObject) ?: return SearchResult.EMPTY
        val zh = o.optJSONArray("zh").objects().map(::cedictHit).distinctBy { it.simplified + it.pinyin }
        return SearchResult(
            zh = zh,
            de = o.optJSONArray("de").objects().map(::wiktEntry),
            en = o.optJSONArray("en").objects().map(::wiktEntry),
            tr = o.optJSONArray("tr").objects().map(::wiktEntry),
            umlaut = o.optString("umlaut").ifEmpty { null },
        )
    }

    /** CEDICT entries whose headword is exactly [word]. */
    fun cedict(word: String): List<CedictHit> =
        json(2, word)?.let(::JSONArray).objects().map(::cedictHit).filter { it.simplified == word }

    /** The Wiktionary entry for [word] (German or English, whichever has it). */
    fun wiktionary(word: String): WiktEntry? =
        json(3, word)?.let(::JSONArray).objects().map(::wiktEntry)
            .firstOrNull { it.word.equals(word, ignoreCase = true) }

    fun splitSentence(text: String): List<Token> =
        json(4, text)?.let(::JSONArray).objects().map {
            Token(it.getString("t"), it.getString("k") == "zh", it.getBoolean("hit"))
        }

    fun splitCompound(word: String): List<CompoundPart> =
        json(5, word)?.let(::JSONObject)?.optJSONArray("parts").objects().map {
            CompoundPart(it.getString("text"), it.getString("base"), it.getString("link"), it.optString("gloss"))
        }

    fun decompose(ch: String): Decomposition? = json(6, ch)?.let(::JSONObject)?.let { o ->
        Decomposition(
            radical = o.optString("radical"),
            definition = o.optString("definition"),
            components = o.optJSONArray("components").objects().map {
                Component(it.getString("char"), it.optString("definition"), it.optString("type") == "radical")
            },
        )
    }

    fun strokes(ch: String): Strokes? = json(7, ch)?.let(::JSONObject)?.let { o ->
        val paths = o.optJSONArray("strokes") ?: JSONArray()
        val medians = o.optJSONArray("medians") ?: JSONArray()
        Strokes(
            paths = List(paths.length()) { paths.getString(it) },
            medians = List(medians.length()) { i ->
                val m = medians.getJSONArray(i)
                List(m.length()) { j -> m.getJSONArray(j).let { p -> p.getInt(0) to p.getInt(1) } }
            },
        )
    }

    /** Raw merge output (see WordList). */
    fun mergeWords(framed: ByteArray): String? =
        lock.withLock { call(8, framed)?.toString(Charsets.UTF_8) }

    // Word notes (notes.zig). Each returns JSON or the note's text; null on bad input.
    fun notesRead(framed: ByteArray): String? = lock.withLock { call(9, framed)?.toString(Charsets.UTF_8) }
    fun noteSave(request: String): String? = json(10, request)
    fun noteEdit(request: String): String? = json(11, request)
    fun notePath(lang: String, title: String): String? =
        json(12, JSONObject().put("lang", lang).put("title", title).toString())
    fun notesMigrate(framed: ByteArray): String? = lock.withLock { call(13, framed)?.toString(Charsets.UTF_8) }
}

fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else List(length()) { getJSONObject(it) }

fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else List(length()) { getString(it) }

private fun cedictHit(o: JSONObject) =
    CedictHit(o.getString("simplified"), o.getString("pinyin"), o.getString("english"))

private fun wiktEntry(o: JSONObject) = WiktEntry(
    word = o.getString("word"),
    groups = o.optJSONArray("groups").objects().map { g ->
        WiktGroup(
            pos = g.optString("pos"),
            senses = g.optJSONArray("senses").objects().map { s ->
                WiktSense(s.optString("gloss"), s.optString("example"), s.optJSONArray("tags").strings())
            },
            ipa = g.optString("ipa"),
            gender = g.optString("gender"),
        )
    },
)
