package com.taijobi.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** One file over HTTP, into [dest] only once it is whole. */
object Fetch {
    /**
     * Downloads [url] to `dest.part`, continuing a part left by an earlier try, then
     * checks the length and the first four bytes ([magic]) and renames it to [dest].
     * A half or wrong file never gets the real name, so it is never opened.
     */
    fun file(url: String, dest: File, magic: String, onProgress: (done: Long, total: Long) -> Unit = { _, _ -> }) {
        val part = File(dest.path + ".part")
        var have = if (part.exists()) part.length() else 0L
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
        try {
            when (val code = c.responseCode) {
                206 -> {}
                200 -> have = 0
                416 -> { part.delete(); c.disconnect(); return file(url, dest, magic, onProgress) }
                else -> throw IOException("the server answered $code")
            }
            val total = c.contentLengthLong.let { if (it < 0) -1 else have + it }
            c.inputStream.use { input ->
                FileOutputStream(part, have > 0).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = have
                    var last = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (done - last >= 512 * 1024) { last = done; onProgress(done, total) }
                    }
                    onProgress(done, total)
                }
            }
        } finally {
            c.disconnect()
        }
        if (c.contentLengthLong >= 0 && part.length() != have + c.contentLengthLong) throw IOException("the download stopped early")
        val head = ByteArray(4)
        val n = part.inputStream().use { it.read(head) }
        if (n != 4 || String(head, Charsets.US_ASCII) != magic) {
            part.delete()
            throw IOException("the file isn't a ${dest.nameWithoutExtension} dictionary")
        }
        if (!part.renameTo(dest)) throw IOException("couldn't move the file into place")
    }
}

/**
 * The built-in dictionaries: the same for everyone, downloaded from taijobi.com into
 * the app's own storage. Not in Eigenheim, so they are never synced.
 */
object Downloads {
    const val BASE = "https://taijobi.com/data/"

    /** Kind, file name on the server and in the app, magic, size in bytes (as served). */
    data class Item(val kind: DictKind, val name: String, val magic: String, val bytes: Long)

    val items = listOf(
        Item(DictKind.CEDICT, "cedict", "CEDI", 8_859_260),
        Item(DictKind.DECOMP, "decomp", "DCMP", 812_283),
        Item(DictKind.STROKES, "strokes", "STRK", 9_418_787),
        Item(DictKind.DEDICT, "dedict", "WKD4", 13_357_874),
        Item(DictKind.ENDICT, "endict", "WKE4", 152_915_948),
        Item(DictKind.TRDICT, "trdict", "WKT4", 4_955_711),
    )

    fun dir(c: Context) = File(c.filesDir, "dictionaries")

    /** Progress per kind while it downloads, 0..1, or -1 while waiting its turn. */
    var progress by mutableStateOf<Map<DictKind, Float>>(emptyMap())
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    fun start(c: Context, kinds: List<DictKind>) {
        val app = c.applicationContext
        val queue = items.filter { it.kind in kinds && it.kind !in progress }
        if (queue.isEmpty()) return
        error = null
        progress = progress + queue.associate { it.kind to -1f }
        val before = job
        job = scope.launch {
            before?.join()
            val dir = dir(app).apply { mkdirs() }
            for (item in queue) {
                try {
                    Fetch.file(BASE + item.name + ".bin", File(dir, item.name + ".bin"), item.magic) { done, total ->
                        progress = progress + (item.kind to done.toFloat() / (if (total > 0) total else item.bytes))
                    }
                    Dictionaries.reload(app)
                    // Notes saved before this dictionary was there get its reading and meaning.
                    WordList.reload()
                } catch (e: IOException) {
                    error = "${item.kind.title}: ${e.message ?: "no connection"}. Try again to continue where it stopped."
                    progress = progress - queue.map { it.kind }.toSet()
                    return@launch
                }
                progress = progress - item.kind
            }
        }
    }
}
