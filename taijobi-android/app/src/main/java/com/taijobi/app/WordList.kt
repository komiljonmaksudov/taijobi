package com.taijobi.app

import android.content.Context
import android.os.Build
import android.os.FileObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * The word list: one append-only JSONL file per device in Eigenheim/Taijobi/words,
 * merged by libtaijobi (per field, last writer wins). This device only ever
 * appends to its own file, so Eigenheim never sees two writers on one file.
 * Format: .claude/rules/android.md › "Word list format".
 */
object WordList {
    var words by mutableStateOf<List<Word>>(emptyList())
        private set
    /** Lines in other devices' files that couldn't be read (shown in Settings). */
    var skipped by mutableStateOf(0)
        private set

    lateinit var device: String
        private set
    private var maxT = 0L
    private var observer: FileObserver? = null

    val file get() = File(Folder.words, "$device.jsonl")

    fun init(context: Context) {
        val prefs = context.getSharedPreferences("device", Context.MODE_PRIVATE)
        device = prefs.getString("id", null) ?: run {
            val brand = Build.BRAND.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.ifEmpty { "android" }
            "$brand-${UUID.randomUUID().toString().take(8)}".also { prefs.edit().putString("id", it).apply() }
        }
    }

    /** Re-merge all files. Call off the main thread. */
    @Synchronized
    fun reload() {
        val files = Folder.words.listFiles { f -> f.name.endsWith(".jsonl") }.orEmpty().sortedBy { it.name }
        val out = Native.mergeWords(frame(files.map { it.name to it.readBytes() })) ?: return
        val o = JSONObject(out)
        maxT = maxOf(maxT, o.optLong("max_t"))
        skipped = o.optInt("skipped")
        words = parse(o)
    }

    /** Watch the folder: Eigenheim writes other devices' files there. */
    fun watch(onChange: () -> Unit) {
        Folder.words.mkdirs()
        observer?.stopWatching()
        observer = object : FileObserver(Folder.words, CLOSE_WRITE or MOVED_TO or DELETE) {
            override fun onEvent(event: Int, path: String?) {
                if (path?.endsWith(".jsonl") == true) onChange()
            }
        }.also { it.startWatching() }
    }

    /** Save [word] with the sentence it was found in. Saving again adds another sighting. */
    fun save(word: String, lang: String, sentence: String?, at: Pair<Int, Int>?, source: Source?) {
        val id = wordId(lang, word)
        val lines = mutableListOf(line("w", id, JSONObject().put("word", word).put("lang", lang).put("deleted", false)))
        if (!sentence.isNullOrBlank()) {
            val set = JSONObject().put("w", id).put("sentence", sentence)
            if (at != null) set.put("at", JSONArray().put(at.first).put(at.second))
            if (source != null) set.put("src", sourceJson(source))
            lines += line("s", UUID.randomUUID().toString(), set)
        }
        append(lines)
    }

    fun remove(wordId: String) = append(listOf(line("w", wordId, JSONObject().put("deleted", true))))

    fun removeSighting(id: String) = append(listOf(line("s", id, JSONObject().put("deleted", true))))

    fun find(lang: String, word: String): Word? = words.firstOrNull { it.id == wordId(lang, word) }

    fun wordId(lang: String, word: String) = "$lang:${word.trim().lowercase()}"

    @Synchronized
    private fun line(kind: String, id: String, set: JSONObject): String {
        val t = maxOf(System.currentTimeMillis(), maxT + 1)
        maxT = t
        return JSONObject().put("k", kind).put("id", id).put("t", t).put("set", set).toString()
    }

    @Synchronized
    private fun append(lines: List<String>) {
        Folder.words.mkdirs()
        // One write, so a sync never sees half of a save.
        FileOutputStream(file, true).use { it.write(lines.joinToString("") { "$it\n" }.toByteArray()) }
        reload()
    }

    // --- pure helpers (unit-tested) ---

    fun frame(files: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        val len = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
        fun chunk(b: ByteArray) {
            len.clear(); len.putInt(b.size); out.write(len.array()); out.write(b)
        }
        for ((name, data) in files) {
            chunk(name.toByteArray()); chunk(data)
        }
        return out.toByteArray()
    }

    fun parse(o: JSONObject): List<Word> = o.optJSONArray("words").objects().map { w ->
        Word(
            id = w.getString("id"),
            t = w.optLong("t"),
            word = w.optString("word"),
            lang = w.optString("lang", w.getString("id").substringBefore(':')),
            sightings = w.optJSONArray("sightings").objects().map { s ->
                val at = s.optJSONArray("at")
                Sighting(
                    id = s.getString("id"),
                    t = s.optLong("t"),
                    sentence = s.optString("sentence"),
                    at = if (at != null && at.length() == 2) at.getInt(0) to at.getInt(1) else null,
                    source = s.optJSONObject("src")?.let { src ->
                        Source(
                            kind = src.optString("kind", "app"),
                            name = src.optString("name"),
                            page = if (src.has("page")) src.optInt("page") else null,
                            url = src.optString("url").ifEmpty { null },
                            app = src.optString("app").ifEmpty { null },
                            path = src.optString("path").ifEmpty { null },
                        )
                    },
                )
            },
        )
    }

    fun sourceJson(s: Source): JSONObject = JSONObject().put("kind", s.kind).put("name", s.name).apply {
        s.page?.let { put("page", it) }
        s.url?.let { put("url", it) }
        s.app?.let { put("app", it) }
        s.path?.let { put("path", it) }
    }
}
