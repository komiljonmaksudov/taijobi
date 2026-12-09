package com.taijobi.app

import android.content.Context
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File

/** The Eigenheim folder: your own dictionaries in, the word list in and out. */
object Folder {
    var root: File = File(Environment.getExternalStorageDirectory(), "Eigenheim")
    val dictionaries get() = File(root, "Dictionaries")
    /** taijobi's own folder, where Eigenheim keeps app files (its docs/apps-folder.md). */
    val app get() = File(root, APP)
    val words get() = File(app, "words")

    const val APP = "Apps/taijobi"
    /** Where the word list lived until 2026-12-09. */
    const val OLD = "Taijobi"

    /**
     * Moves the old folder (Eigenheim/Taijobi) to Apps/taijobi in one rename,
     * so Eigenheim syncs one move and the files keep their dates. Does nothing
     * when there is no old folder or the new one is already there (another
     * device moved it; Eigenheim brings that move here). Returns what it did.
     */
    fun moveOld(root: File = this.root): Moved {
        val old = File(root, OLD)
        val new = File(root, APP)
        if (!old.isDirectory) return Moved.NOTHING
        if (new.exists()) return Moved.BOTH
        new.parentFile?.mkdirs()
        return if (old.renameTo(new)) Moved.MOVED else Moved.FAILED
    }

    enum class Moved { NOTHING, MOVED, BOTH, FAILED }
}

enum class DictKind(val native: Int, val title: String, val about: String) {
    CEDICT(1, "CC-CEDICT", "中文–English · CC BY-SA"),
    DECOMP(2, "Make Me a Hanzi", "Characters · LGPL"),
    STROKES(3, "Make Me a Hanzi strokes", "Stroke order · LGPL"),
    ENDICT(4, "Wiktionary English", "kaikki.org · CC BY-SA"),
    DEDICT(5, "Wiktionary Deutsch", "kaikki.org · CC BY-SA"),
    TRDICT(6, "Wiktionary Türkçe", "kaikki.org · CC BY-SA"),
    STARDICT(0, "StarDict", "StarDict"),
    MDX(0, "MDX", "MDX"),
    UNKNOWN(0, "", ""),
}

enum class DictState { OK, NEW, UNREADABLE, MISSING }

/** One row on the Dictionaries sheet. [key] is stable across renames for taijobi's own files. */
data class DictInfo(
    val key: String,
    val kind: DictKind,
    val title: String,
    val detail: String,
    val state: DictState,
    val file: File?,
    /** Downloaded into the app (taijobi's own), not from Eigenheim. */
    val builtIn: Boolean = false,
)

object DictScan {
    private val MAGIC = mapOf(
        "CEDI" to DictKind.CEDICT, "DCMP" to DictKind.DECOMP, "STRK" to DictKind.STROKES,
        "WKE4" to DictKind.ENDICT, "WKD4" to DictKind.DEDICT, "WKT4" to DictKind.TRDICT,
    )

    /** Built-in kinds in an older format: listed as being updated, and downloaded again. */
    private val OLD = mapOf("WKE3" to DictKind.ENDICT, "WKD3" to DictKind.DEDICT, "WKT3" to DictKind.TRDICT)

    /** Kinds in [dir] (the app's own downloads) whose file is an older format. */
    fun outdated(dir: File): List<DictKind> = dir.listFiles().orEmpty().filter { it.name.endsWith(".bin") }.mapNotNull { f ->
        val head = ByteArray(4)
        val n = runCatching { f.inputStream().use { it.read(head) } }.getOrDefault(-1)
        if (n == 4) OLD[String(head, Charsets.US_ASCII)] else null
    }

    /**
     * Everything in [dir] that is or looks like a dictionary, plus a MISSING row for each
     * [known] key (key → title) that is gone. Keys not in [known] are NEW.
     */
    fun scan(dir: File, known: Map<String, String>): List<DictInfo> {
        val files = dir.listFiles()?.filter { it.isFile }?.sortedBy { it.name }.orEmpty()
        val out = mutableListOf<DictInfo>()
        for (f in files) {
            val name = f.name.lowercase()
            val row = when {
                name.endsWith(".bin") -> bin(f)
                name.endsWith(".ifo") -> stardict(f)
                name.endsWith(".mdx") -> DictInfo("file:${f.name}", DictKind.MDX, f.name,
                    "MDX · can't be read yet · ${size(f.length())}", DictState.UNREADABLE, f)
                else -> null
            } ?: continue
            // Two files with the same magic: the first one wins, the second says so.
            out += if (out.any { it.key == row.key }) {
                row.copy(key = "file:${f.name}", state = DictState.UNREADABLE, detail = "a second ${row.title}, not used")
            } else row
        }
        val present = out.map { it.key }.toSet()
        val withNew = out.map {
            if (it.state == DictState.OK && it.key !in known) it.copy(state = DictState.NEW) else it
        }
        val missing = known.filterKeys { it !in present }.map { (key, title) ->
            val kind = DictKind.entries.firstOrNull { "taijobi:${it.name}" == key } ?: DictKind.UNKNOWN
            DictInfo(key, kind, title, "missing from the folder", DictState.MISSING, null)
        }
        return withNew + missing
    }

    private fun bin(f: File): DictInfo {
        val head = ByteArray(8)
        val n = runCatching { f.inputStream().use { it.read(head) } }.getOrDefault(-1)
        val kind = if (n == 8) MAGIC[String(head, 0, 4, Charsets.US_ASCII)] else null
        if (kind == null) {
            OLD[String(head, 0, 4, Charsets.US_ASCII)]?.let { old ->
                return DictInfo("file:${f.name}", old, old.title, "older format · updating", DictState.UNREADABLE, f)
            }
            return DictInfo("file:${f.name}", DictKind.UNKNOWN, f.name, "not a taijobi dictionary", DictState.UNREADABLE, f)
        }
        val count = (head[4].toLong() and 0xff) or (head[5].toLong() and 0xff shl 8) or
            (head[6].toLong() and 0xff shl 16) or (head[7].toLong() and 0xff shl 24)
        return DictInfo("taijobi:${kind.name}", kind, kind.title,
            "${kind.about} · ${size(f.length())} · ${"%,d".format(count)} entries", DictState.OK, f)
    }

    private fun stardict(ifo: File): DictInfo {
        val key = "file:${ifo.name}"
        return try {
            val info = StarDict.parseIfo(ifo)
            val base = ifo.path.removeSuffix(".ifo")
            val problem = when {
                !File("$base.idx").exists() -> "the .idx file is missing"
                !File("$base.dict").exists() && !File("$base.dict.dz").exists() -> "the .dict file is missing"
                else -> null
            }
            val title = info["bookname"] ?: ifo.nameWithoutExtension
            if (problem != null) DictInfo(key, DictKind.STARDICT, title, "StarDict · $problem", DictState.UNREADABLE, ifo)
            else DictInfo(key, DictKind.STARDICT, title,
                "StarDict · ${info["wordcount"]?.toLongOrNull()?.let { "%,d entries".format(it) } ?: "?"}", DictState.OK, ifo)
        } catch (e: Exception) {
            DictInfo(key, DictKind.STARDICT, ifo.name, "StarDict · ${e.message}", DictState.UNREADABLE, ifo)
        }
    }

    /**
     * The app's downloaded dictionaries plus the Eigenheim folder. A taijobi file of a
     * kind the app already has is listed but not used: the app's copy wins.
     */
    fun merge(app: List<DictInfo>, yours: List<DictInfo>): List<DictInfo> {
        val mine = app.filter { it.state != DictState.UNREADABLE && it.state != DictState.MISSING }
            .map { it.copy(state = DictState.OK, builtIn = true) }
        val have = mine.map { it.key }.toSet()
        return mine + yours.mapNotNull { r ->
            when {
                // taijobi's own kinds come from the app now; one gone from Eigenheim isn't missed.
                r.state == DictState.MISSING && r.key.startsWith("taijobi:") -> null
                r.key !in have -> r
                else -> r.copy(key = "file:${r.file!!.name}", state = DictState.UNREADABLE, detail = "already downloaded in the app, this copy isn't used")
            }
        }
    }

    fun size(bytes: Long): String = when {
        bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
        bytes >= 1_000 -> "${bytes / 1_000} KB"
        else -> "$bytes B"
    }
}

/** What's loaded, what's off, and what the Settings sheet shows. */
object Dictionaries {
    var rows by mutableStateOf<List<DictInfo>>(emptyList())
        private set
    var version by mutableStateOf(0)
        private set
    var starDicts: List<StarDict> = emptyList()
        private set

    private lateinit var prefs: android.content.SharedPreferences
    private val open = mutableMapOf<String, File>()

    fun isOn(key: String) = key !in prefs.getStringSet("off", emptySet())!!

    fun setOn(key: String, on: Boolean) {
        val off = prefs.getStringSet("off", emptySet())!!.toMutableSet()
        if (on) off -= key else off += key
        prefs.edit().putStringSet("off", off).apply()
    }

    /** Rescan the folder and (re)load what's on. Call off the main thread. */
    @Synchronized
    fun reload(context: Context) {
        if (!::prefs.isInitialized) prefs = context.getSharedPreferences("dictionaries", Context.MODE_PRIVATE)
        val known = prefs.getString("known", null)?.let(::JSONObject)?.let { o ->
            o.keys().asSequence().associateWith { o.getString(it) }
        }.orEmpty()
        val scanned = DictScan.merge(
            DictScan.scan(Downloads.dir(context), emptyMap()),
            DictScan.scan(Folder.dictionaries, known),
        )

        for (kind in DictKind.entries.filter { it.native > 0 }) {
            val row = scanned.firstOrNull { it.key == "taijobi:${kind.name}" && it.state != DictState.MISSING }
            val want = row?.file?.takeIf { isOn(row.key) }
            val had = open[kind.name]
            if (want == null) {
                if (had != null) { Native.close(kind.native); open.remove(kind.name) }
            } else if (had != want || want.lastModified() != lastModified[kind.name]) {
                if (Native.open(want.path) == kind.native) {
                    open[kind.name] = want
                    lastModified[kind.name] = want.lastModified()
                }
            }
        }
        starDicts = scanned.filter { it.kind == DictKind.STARDICT && it.state != DictState.UNREADABLE && it.state != DictState.MISSING && isOn(it.key) }
            .mapNotNull { row -> runCatching { StarDict.open(row.file!!) }.getOrNull() }
        rows = scanned
        version++
    }

    private val lastModified = mutableMapOf<String, Long>()

    /** After the sheet was seen: NEW rows become known, MISSING ones stay known until they're back. */
    fun markSeen() {
        val known = JSONObject(prefs.getString("known", "{}")!!)
        for (r in rows) if (r.state != DictState.UNREADABLE) known.put(r.key, r.title)
        prefs.edit().putString("known", known.toString()).apply()
        rows = rows.map { if (it.state == DictState.NEW) it.copy(state = DictState.OK) else it }
    }

    /** Forget a missing dictionary. */
    fun forget(key: String) {
        val known = JSONObject(prefs.getString("known", "{}")!!)
        known.remove(key)
        prefs.edit().putString("known", known.toString()).apply()
        rows = rows.filterNot { it.key == key }
    }

    val hasChinese get() = open.containsKey(DictKind.CEDICT.name)
    val hasStrokes get() = open.containsKey(DictKind.STROKES.name)
}
