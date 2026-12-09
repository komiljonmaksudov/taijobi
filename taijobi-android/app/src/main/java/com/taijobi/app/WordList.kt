package com.taijobi.app

import android.content.Context
import android.os.Build
import android.os.FileObserver
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/**
 * The word list: one Markdown note per word in Eigenheim/Apps/taijobi/words/<lang>/<Word>.md,
 * read and written by libtaijobi (notes.zig), readable in Obsidian. A note is
 * rewritten whole (temp file, then rename); a conflict copy Eigenheim makes is
 * folded back into its note. The old JSONL files are moved to notes once and
 * kept in Apps/taijobi/archive. Format: .claude/rules/android.md › "Word notes".
 */
object WordList {
    var words by mutableStateOf<List<Word>>(emptyList())
        private set
    /** Notes that couldn't be read (no front matter or no title), relative to words/. */
    var skipped by mutableStateOf<List<String>>(emptyList())
        private set
    /** "Moved 51 words and 63 places from the old list" after the one-time move, else null. */
    var moved by mutableStateOf<String?>(null)
        private set

    /** This device's name, as the notes' `device` field. */
    lateinit var device: String
        private set
    private var observer: FileObserver? = null
    private var migrated = false

    private val root get() = Folder.words
    private var folderChecked = false
    /** What the one-time move of Eigenheim/Taijobi to Apps/taijobi did at this start. */
    var folderMove by mutableStateOf(Folder.Moved.NOTHING)
        private set

    fun init(context: Context) {
        device = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL
    }

    /** Read all notes (and move an old JSONL list first). Call off the main thread. */
    @Synchronized
    fun reload() {
        if (!folderChecked) {
            folderChecked = true
            folderMove = Folder.moveOld()
        }
        migrate()
        if (fill(read())) read()
    }

    private fun read(): JSONObject? {
        val files = noteFiles()
        val out = Native.notesRead(frame(files.map { it.relativeTo(root).path to it.readBytes() })) ?: return null
        val o = JSONObject(out)
        for (w in o.optJSONArray("writes").objects()) write(File(root, w.getString("path")), w.getString("text"))
        for (p in o.optJSONArray("deletes").strings()) File(root, p).delete()
        skipped = o.optJSONArray("skipped").strings()
        words = parse(o)
        return o
    }

    /**
     * Notes with no reading and no meaning yet (saved or moved before their
     * dictionary was installed) get the dictionary's copy. `changed` stays:
     * it isn't the person's change. True when a note was written.
     */
    private fun fill(o: JSONObject?): Boolean {
        var wrote = false
        for (n in o?.optJSONArray("notes").objects()) {
            if (n.optString("reading").isNotEmpty() || n.optString("meaning").isNotEmpty()) continue
            val lang = n.optString("lang").substringBefore('-')
            val (reading, meaning) = copyOf(runCatching { Lookup.entry(n.optString("title"), lang) }.getOrNull(), lang)
            if (reading.isEmpty() && meaning.isEmpty()) continue
            val file = File(root, n.optString("path"))
            if (!file.exists()) continue
            val edit = JSONObject().put("now", now()).put("reading", reading).put("meaning", meaning)
            Native.noteEdit(JSONObject().put("text", file.readText()).put("edit", edit).toString())?.let { write(file, it); wrote = true }
        }
        return wrote
    }

    /** Watch words/ and its language folders: Eigenheim writes other devices' notes there. */
    fun watch(onChange: () -> Unit) {
        root.mkdirs()
        observer?.stopWatching()
        val dirs = listOf(root) + root.listFiles { f -> f.isDirectory }.orEmpty()
        observer = object : FileObserver(dirs, CLOSE_WRITE or MOVED_TO or DELETE or CREATE) {
            override fun onEvent(event: Int, path: String?) {
                if (path == null) return
                if (event and CREATE != 0 && File(root, path).isDirectory) watch(onChange)
                if (path.endsWith(".md")) onChange()
            }
        }.also { it.startWatching() }
    }

    /** Save [word] with the sentence it was found in. Saving again adds another place. */
    fun save(word0: String, lang: String, sentence: String?, at: Pair<Int, Int>?, source: Source?) {
        val word = nfc(word0.trim())
        val existing = find(lang, word)
        val entry = runCatching { Lookup.entry(word, lang) }.getOrNull()
        val tag = if (lang == "zh") (if (Native.cedict(word).isNotEmpty()) "zh-Hans" else "zh") else lang
        val note = JSONObject()
            .put("title", existing?.word ?: word)
            .put("lang", tag)
            .put("now", now())
            .put("device", device)
            .put("reading", copyOf(entry, lang).first)
            .put("meaning", copyOf(entry, lang).second)
            .put("tags", JSONArray(tagsOf(entry)))
            .put("number", (words.maxOfOrNull { it.number } ?: 0) + 1)
        if (!sentence.isNullOrBlank()) note.put("found", JSONArray().put(foundJson(sentence, at, source)))
        val file = existing?.let { File(root, it.path) } ?: newFile(tag, word)
        val text = Native.noteSave(saveRequest(file, note)) ?: return
        write(file, text)
        reload()
    }

    fun remove(wordId: String) {
        words.firstOrNull { it.id == wordId }?.let { File(root, it.path).delete() }
        reload()
    }

    fun removeSighting(id: String) {
        val w = words.firstOrNull { w -> w.sightings.any { it.id == id } } ?: return
        edit(w, JSONObject().put("remove_found", id))
    }

    /** Put away (or take back) a word: it stays, quieter. */
    fun putAway(wordId: String, away: Boolean) {
        val w = words.firstOrNull { it.id == wordId } ?: return
        edit(w, JSONObject().put("put_away", away))
    }

    fun find(lang: String, word: String): Word? = words.firstOrNull { it.id == wordId(lang, word) }

    fun wordId(lang: String, word: String) = "$lang:${nfc(word.trim()).lowercase()}"

    private fun edit(w: Word, change: JSONObject) {
        val file = File(root, w.path)
        if (!file.exists()) return
        val req = JSONObject().put("text", file.readText()).put("edit", change.put("now", now()))
        Native.noteEdit(req.toString())?.let { write(file, it) }
        reload()
    }

    private fun noteFiles(): List<File> =
        root.walkTopDown().maxDepth(2).filter { it.isFile && it.name.endsWith(".md") && !it.name.startsWith(".") }
            .sortedBy { it.path }.toList()

    /** A path for a new word; a different word already there (same name after cleaning) gets " 2", " 3", … */
    private fun newFile(lang: String, word: String): File {
        var n = 1
        while (true) {
            val rel = Native.notePath(lang, if (n == 1) word else "$word $n") ?: "und/$word.md"
            val f = File(root, rel)
            if (!f.exists()) return f
            n++
        }
    }

    /** Whole-file write: a temp file beside it, then rename, so a sync never sees half a note. */
    private fun write(file: File, text: String) {
        // Unchanged: don't touch it (a write wakes the folder watcher and Eigenheim).
        if (file.exists() && file.readText() == text) return
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, ".${file.name}.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    private fun saveRequest(file: File, note: JSONObject): String =
        JSONObject().put("text", if (file.exists()) file.readText() else JSONObject.NULL).put("note", note).toString()

    /**
     * The JSONL list (words/<device>.jsonl) becomes notes once. Each word is
     * saved into its note (places already there are not added again), then
     * the counts are checked: only when every word's note has all its places
     * are the JSONL files moved to Apps/taijobi/archive. Otherwise they stay and
     * the move runs again at the next start (once per start).
     */
    private fun migrate() {
        if (migrated) return
        migrated = true
        val jsonl = root.listFiles { f -> f.isFile && f.name.endsWith(".jsonl") }.orEmpty().sortedBy { it.name }
        if (jsonl.isEmpty()) return
        val out = Native.notesMigrate(frame(jsonl.map { it.name to it.readBytes() })) ?: return
        val mig = JSONObject(out)
        val planned = mig.optJSONArray("notes").objects()
        for (p in planned) {
            val note = p.getJSONObject("note")
            val lang = note.getString("lang").substringBefore('-')
            val entry = runCatching { Lookup.entry(note.getString("title"), lang) }.getOrNull()
            val (reading, meaning) = copyOf(entry, lang)
            note.put("reading", reading).put("meaning", meaning)
            note.put("tags", JSONArray(tagsOf(entry)))
            val file = File(root, p.getString("path"))
            Native.noteSave(saveRequest(file, note))?.let { write(file, it) }
        }
        // Check: every planned note exists and holds at least its places.
        val read = Native.notesRead(frame(noteFiles().map { it.relativeTo(root).path to it.readBytes() }))
            ?.let(::JSONObject) ?: return
        val have = read.optJSONArray("notes").objects().associate { it.getString("path") to it.optJSONArray("found").length() }
        val ok = planned.all { p -> (have[p.getString("path")] ?: -1) >= p.getJSONObject("note").optJSONArray("found").length() }
        if (!ok) return
        val archive = File(root.parentFile, "archive").apply { mkdirs() }
        // A name already archived (a later file from the same device) gets " 2", " 3", …
        for (f in jsonl) f.renameTo(archiveName(archive, f.name))
        moved = "Moved ${mig.optInt("words")} words and ${mig.optInt("places")} places from the old list to notes."
    }

    private fun archiveName(dir: File, name: String): File {
        var f = File(dir, name)
        var n = 2
        while (f.exists()) f = File(dir, "${name.removeSuffix(".jsonl")} ${n++}.jsonl")
        return f
    }

    // --- pure helpers (unit-tested) ---

    fun nfc(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC)

    /** ISO 8601 with this device's offset, to the second: "2026-12-09T11:20:00+01:00". */
    fun now(): String = OffsetDateTime.now().format(ISO)

    private val ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX")

    private val OWN = mapOf("zh" to "CC-CEDICT", "de" to "Wiktionary Deutsch", "en" to "Wiktionary English", "tr" to "Wiktionary Türkçe")

    /**
     * Reading and meaning for a note's copy, only from the note's own
     * language's dictionary: Lookup puts other languages' blocks first when its
     * own has nothing, and a German "Zeitgeist" must not land in an English note.
     */
    fun copyOf(e: Entry?, lang: String): Pair<String, String> {
        val own = e?.blocks?.filter { it.dictionary == OWN[lang] }.orEmpty()
        val first = own.firstOrNull() ?: return "" to ""
        return (own.firstNotNullOfOrNull { it.reading } ?: "") to (first.meanings.firstOrNull()?.text ?: "")
    }

    private fun tagsOf(e: Entry?): List<String> =
        if (e?.lang == "zh" && e.blocks.any { b -> b.meanings.any { "(idiom)" in it.text } }) listOf("idiom") else emptyList()

    fun foundJson(sentence: String, at: Pair<Int, Int>?, source: Source?): JSONObject = JSONObject().put("sentence", sentence).apply {
        at?.let { put("at", JSONArray().put(it.first).put(it.second)) }
        source?.let { s ->
            put("source", sourceText(s))
            s.path?.let { put("path", it) }
        }
    }

    /** A source as the note's `source`: a file as an Obsidian link, a page as its URL, an app by name (notes.zig `sourceText`). */
    fun sourceText(s: Source): String = when (s.kind) {
        "file" -> "[[${s.name}${s.page?.let { "#page=$it" }.orEmpty()}]]"
        "web" -> s.url ?: s.name
        else -> s.name
    }

    /** Back from a note's `source` (and the file's `path`, when it was saved). */
    fun sourceOf(text: String, path: String?): Source? {
        val t = text.trim()
        if (t.isEmpty()) return null
        if (t.startsWith("[[") && t.endsWith("]]")) {
            val inner = t.substring(2, t.length - 2).substringBefore('|')
            val page = inner.substringAfter("#page=", "").toIntOrNull()
            return Source("file", inner.substringBefore('#'), page = page, path = path?.ifEmpty { null })
        }
        if (t.startsWith("http://") || t.startsWith("https://")) {
            val host = runCatching { java.net.URI(t).host }.getOrNull()?.removePrefix("www.") ?: t
            return Source("web", host, url = t)
        }
        return Source("app", t, path = path?.ifEmpty { null })
    }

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

    /** Words from hanzi_notes_read, newest change first; places newest first. */
    fun parse(o: JSONObject): List<Word> = o.optJSONArray("notes").objects().map { n ->
        val lang = n.optString("lang").substringBefore('-').ifEmpty { "und" }
        val title = n.optString("title")
        Word(
            id = wordId(lang, title),
            t = n.optLong("changed_ms"),
            word = title,
            lang = lang,
            sightings = n.optJSONArray("found").objects().map { f ->
                val at = f.optJSONArray("at")
                Sighting(
                    id = f.optString("added"),
                    t = f.optLong("added_ms"),
                    sentence = f.optString("sentence"),
                    at = if (at != null && at.length() == 2) at.getInt(0) to at.getInt(1) else null,
                    source = sourceOf(f.optString("source"), f.optString("path")),
                )
            }.sortedByDescending { it.t },
            path = n.optString("path"),
            number = n.optInt("number"),
            putAway = n.optBoolean("put_away"),
            added = n.optLong("added_ms"),
            tags = n.optJSONArray("tags").strings(),
        )
    }

    /** For intents between the app's activities (not stored). */
    fun sourceJson(s: Source): JSONObject = JSONObject().put("kind", s.kind).put("name", s.name).apply {
        s.page?.let { put("page", it) }
        s.url?.let { put("url", it) }
        s.app?.let { put("app", it) }
        s.path?.let { put("path", it) }
    }
}
