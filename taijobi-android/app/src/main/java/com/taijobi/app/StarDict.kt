package com.taijobi.app

import java.io.File
import java.io.RandomAccessFile
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater

/**
 * A StarDict dictionary: name.ifo + name.idx + name.dict or name.dict.dz.
 * The index is read into memory once; definitions are read on demand
 * (dictzip chunks are inflated one at a time, so a 100 MB .dict.dz costs
 * only what is looked up).
 */
class StarDict private constructor(
    val name: String,
    private val words: Array<String>,
    private val offsets: LongArray,
    private val sizes: IntArray,
    private val types: String?,
    private val body: Body,
) {
    val size get() = words.size

    fun lookup(word: String): String? {
        val i = find(word)
        return if (i >= 0) read(i) else null
    }

    /** Headwords starting with [prefix], up to [max], with their definitions. */
    fun search(prefix: String, max: Int = 8): List<Pair<String, String>> {
        if (prefix.isEmpty()) return emptyList()
        var i = lowerBound(prefix)
        val out = mutableListOf<Pair<String, String>>()
        while (i < words.size && out.size < max && words[i].startsWith(prefix, ignoreCase = true)) {
            out += words[i] to read(i)
            i++
        }
        return out
    }

    private fun find(word: String): Int {
        val i = lowerBound(word)
        for (j in i until words.size) {
            if (!words[j].equals(word, ignoreCase = true)) break
            if (words[j] == word) return j
        }
        return if (i < words.size && words[i].equals(word, ignoreCase = true)) i else -1
    }

    // StarDict sorts by ASCII-case-insensitive compare, then by plain compare.
    private fun lowerBound(key: String): Int {
        var lo = 0
        var hi = words.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (compare(words[mid], key) < 0) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun read(i: Int): String = text(body.read(offsets[i], sizes[i]), types)

    private interface Body {
        fun read(offset: Long, size: Int): ByteArray
    }

    private class Memory(private val bytes: ByteArray) : Body {
        override fun read(offset: Long, size: Int) = bytes.copyOfRange(offset.toInt(), offset.toInt() + size)
    }

    private class PlainFile(private val file: File) : Body {
        override fun read(offset: Long, size: Int) = ByteArray(size).also { b ->
            RandomAccessFile(file, "r").use { it.seek(offset); it.readFully(b) }
        }
    }

    private class Dictzip(private val file: File, private val chunkLen: Int, private val chunkStarts: LongArray) : Body {
        override fun read(offset: Long, size: Int): ByteArray {
            val first = (offset / chunkLen).toInt()
            val last = ((offset + size - 1) / chunkLen).toInt()
            val out = java.io.ByteArrayOutputStream()
            RandomAccessFile(file, "r").use { raf ->
                for (c in first..last) {
                    val len = (chunkStarts[c + 1] - chunkStarts[c]).toInt()
                    val packed = ByteArray(len)
                    raf.seek(chunkStarts[c])
                    raf.readFully(packed)
                    val inf = Inflater(true)
                    inf.setInput(packed)
                    val chunk = ByteArray(chunkLen)
                    val n = inf.inflate(chunk)
                    inf.end()
                    out.write(chunk, 0, n)
                }
            }
            val all = out.toByteArray()
            val start = (offset - first.toLong() * chunkLen).toInt()
            return all.copyOfRange(start, start + size)
        }
    }

    companion object {
        /** Opens the dictionary named by [ifo], or throws with a short reason. */
        fun open(ifo: File): StarDict {
            val info = parseIfo(ifo)
            val base = ifo.path.removeSuffix(".ifo")
            val idx = File("$base.idx").takeIf { it.exists() } ?: error("missing .idx")
            val body: Body = File("$base.dict").takeIf { it.exists() }?.let(::PlainFile)
                ?: File("$base.dict.dz").takeIf { it.exists() }?.let(::openDz)
                ?: error("missing .dict")
            val offsetBits = if (info["idxoffsetbits"] == "64") 64 else 32
            val (words, offsets, sizes) = parseIdx(idx.readBytes(), offsetBits)
            return StarDict(info["bookname"] ?: ifo.nameWithoutExtension, words, offsets, sizes, info["sametypesequence"], body)
        }

        fun parseIfo(ifo: File): Map<String, String> {
            val lines = ifo.readLines()
            if (lines.firstOrNull()?.trim() != "StarDict's dict ifo file") error("not a StarDict .ifo")
            return lines.drop(1).mapNotNull { line ->
                val eq = line.indexOf('=')
                if (eq > 0) line.substring(0, eq).trim() to line.substring(eq + 1).trim() else null
            }.toMap()
        }

        private fun parseIdx(b: ByteArray, offsetBits: Int): Triple<Array<String>, LongArray, IntArray> {
            val words = ArrayList<String>()
            val offsets = ArrayList<Long>()
            val sizes = ArrayList<Int>()
            var p = 0
            val tail = if (offsetBits == 64) 12 else 8
            while (p < b.size) {
                var end = p
                while (end < b.size && b[end] != 0.toByte()) end++
                if (end + 1 + tail > b.size) error("broken .idx")
                words += String(b, p, end - p, Charsets.UTF_8)
                p = end + 1
                offsets += if (offsetBits == 64) beLong(b, p) else beInt(b, p).toLong() and 0xFFFFFFFFL
                p += if (offsetBits == 64) 8 else 4
                sizes += beInt(b, p)
                p += 4
            }
            return Triple(words.toTypedArray(), offsets.toLongArray(), sizes.toIntArray())
        }

        /** dictzip: a gzip file whose FEXTRA "RA" field lists its chunk sizes. Plain gzip is read whole. */
        private fun openDz(f: File): Body {
            val head = ByteArray(minOf(f.length(), 65_536L).toInt())
            RandomAccessFile(f, "r").use { it.readFully(head) }
            val flags = head[3].toInt()
            if (head[0] != 0x1f.toByte() || head[1] != 0x8b.toByte()) error("not gzip")
            if (flags and 4 == 0) return Memory(GZIPInputStream(f.inputStream()).use { it.readBytes() })
            val xlen = le16(head, 10)
            var p = 12
            var chunkLen = 0
            var counts: IntArray? = null
            while (p < 12 + xlen) {
                val id = String(head, p, 2, Charsets.US_ASCII)
                val len = le16(head, p + 2)
                if (id == "RA") {
                    chunkLen = le16(head, p + 6)
                    val n = le16(head, p + 8)
                    counts = IntArray(n) { le16(head, p + 10 + it * 2) }
                }
                p += 4 + len
            }
            val sizes = counts ?: return Memory(GZIPInputStream(f.inputStream()).use { it.readBytes() })
            // Skip the optional name and comment after FEXTRA.
            if (flags and 8 != 0) { while (head[p] != 0.toByte()) p++; p++ }
            if (flags and 16 != 0) { while (head[p] != 0.toByte()) p++; p++ }
            if (flags and 2 != 0) p += 2
            val starts = LongArray(sizes.size + 1)
            starts[0] = p.toLong()
            for (i in sizes.indices) starts[i + 1] = starts[i] + sizes[i]
            return Dictzip(f, chunkLen, starts)
        }

        /** The readable text of an entry; HTML-ish types lose their tags. */
        fun text(data: ByteArray, types: String?): String {
            val parts = mutableListOf<String>()
            if (types != null) {
                var p = 0
                types.forEachIndexed { i, t ->
                    val last = i == types.length - 1
                    var end = if (last) data.size else data.indexOf(0, p)
                    if (end < 0) end = data.size
                    if (t.isLowerCase()) parts += clean(String(data, p, end - p, Charsets.UTF_8), t)
                    p = end + 1
                }
            } else {
                var p = 0
                while (p < data.size) {
                    val t = data[p].toInt().toChar()
                    p++
                    var end = data.indexOf(0, p)
                    if (end < 0) end = data.size
                    if (t.isLowerCase()) parts += clean(String(data, p, end - p, Charsets.UTF_8), t)
                    p = end + 1
                }
            }
            return parts.joinToString("\n").trim()
        }

        private fun clean(s: String, type: Char) =
            if (type in "ghx") s.replace(Regex("<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), "")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").replace("&quot;", "\"").replace("&nbsp;", " ")
            else s

        fun compare(a: String, b: String): Int {
            val c = a.lowercaseAscii().compareTo(b.lowercaseAscii())
            return if (c != 0) c else a.compareTo(b)
        }

        private fun String.lowercaseAscii() = buildString(length) {
            for (ch in this@lowercaseAscii) append(if (ch in 'A'..'Z') ch + 32 else ch)
        }

        private fun ByteArray.indexOf(b: Int, from: Int): Int {
            for (i in from until size) if (this[i] == b.toByte()) return i
            return -1
        }

        private fun beInt(b: ByteArray, p: Int) =
            (b[p].toInt() and 0xff shl 24) or (b[p + 1].toInt() and 0xff shl 16) or (b[p + 2].toInt() and 0xff shl 8) or (b[p + 3].toInt() and 0xff)

        private fun beLong(b: ByteArray, p: Int) = (beInt(b, p).toLong() shl 32) or (beInt(b, p + 4).toLong() and 0xFFFFFFFFL)
        private fun le16(b: ByteArray, p: Int) = (b[p].toInt() and 0xff) or (b[p + 1].toInt() and 0xff shl 8)
    }
}
