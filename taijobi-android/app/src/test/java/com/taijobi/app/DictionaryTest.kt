package com.taijobi.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.Deflater

class DictionaryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun bin(name: String, magic: String, count: Int = 3) = File(tmp.root, name).apply {
        writeBytes(magic.toByteArray() + byteArrayOf(count.toByte(), 0, 0, 0) + ByteArray(16))
    }

    /** A StarDict set with entries in StarDict's sort order. */
    private fun starDict(base: String, entries: List<Pair<String, String>>, dz: Boolean = false, chunk: Int = 16): File {
        val sorted = entries.sortedWith { a, b -> StarDict.compare(a.first, b.first) }
        val dict = ByteArrayOutputStream()
        val idx = ByteArrayOutputStream()
        for ((w, def) in sorted) {
            val d = def.toByteArray()
            idx.write(w.toByteArray()); idx.write(0)
            idx.write(be(dict.size())); idx.write(be(d.size))
            dict.write(d)
        }
        File(tmp.root, "$base.idx").writeBytes(idx.toByteArray())
        if (dz) File(tmp.root, "$base.dict.dz").writeBytes(dictzip(dict.toByteArray(), chunk))
        else File(tmp.root, "$base.dict").writeBytes(dict.toByteArray())
        return File(tmp.root, "$base.ifo").apply {
            writeText("StarDict's dict ifo file\nversion=2.4.2\nbookname=Test $base\nwordcount=${entries.size}\nsametypesequence=m\n")
        }
    }

    private fun be(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())

    /** dictzip: gzip with an "RA" extra field and independently flushed chunks. */
    private fun dictzip(data: ByteArray, chunk: Int): ByteArray {
        val chunks = data.toList().chunked(chunk).map { it.toByteArray() }
        val def = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        val packed = chunks.map { c ->
            def.setInput(c)
            val buf = ByteArray(c.size * 2 + 64)
            val n = def.deflate(buf, 0, buf.size, Deflater.FULL_FLUSH)
            buf.copyOf(n)
        }
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x1f, 0x8b.toByte(), 8, 4, 0, 0, 0, 0, 0, 3))
        val raLen = 6 + 2 * chunks.size
        val xlen = 4 + raLen
        out.write(byteArrayOf(xlen.toByte(), (xlen shr 8).toByte(), 'R'.code.toByte(), 'A'.code.toByte(), raLen.toByte(), (raLen shr 8).toByte()))
        out.write(byteArrayOf(1, 0, chunk.toByte(), (chunk shr 8).toByte(), chunks.size.toByte(), (chunks.size shr 8).toByte()))
        packed.forEach { out.write(byteArrayOf(it.size.toByte(), (it.size shr 8).toByte())) }
        packed.forEach { out.write(it) }
        val tail = ByteArray(8)
        val crc = CRC32().apply { update(data) }.value
        for (i in 0..3) { tail[i] = (crc shr (8 * i)).toByte(); tail[4 + i] = (data.size shr (8 * i)).toByte() }
        out.write(tail)
        return out.toByteArray()
    }

    @Test fun `taijobi files are found by magic, not by name`() {
        bin("whatever.bin", "CEDI", 124)
        bin("dedict.bin", "WKD4")
        val rows = DictScan.scan(tmp.root, emptyMap())
        assertEquals(setOf("taijobi:CEDICT", "taijobi:DEDICT"), rows.map { it.key }.toSet())
        assertTrue(rows.first { it.key == "taijobi:CEDICT" }.detail.contains("124 entries"))
    }

    @Test fun `new, known, unreadable and missing`() {
        bin("cedict.bin", "CEDI")
        bin("old-wiktionary.bin", "WKE2") // stale v2 format
        File(tmp.root, "notes.txt").writeText("not a dictionary")
        File(tmp.root, "broken.ifo").writeText("hello")
        val known = mapOf("taijobi:CEDICT" to "CC-CEDICT", "taijobi:ENDICT" to "Wiktionary English")
        val rows = DictScan.scan(tmp.root, known).associateBy { it.key }
        assertEquals(DictState.OK, rows["taijobi:CEDICT"]!!.state)
        assertEquals(DictState.UNREADABLE, rows["file:old-wiktionary.bin"]!!.state)
        assertEquals(DictState.UNREADABLE, rows["file:broken.ifo"]!!.state)
        assertEquals(DictState.MISSING, rows["taijobi:ENDICT"]!!.state)
        assertEquals(DictKind.ENDICT, rows["taijobi:ENDICT"]!!.kind)
        assertEquals(4, rows.size) // notes.txt is ignored
        bin("strokes.bin", "STRK")
        assertEquals(DictState.NEW, DictScan.scan(tmp.root, known).first { it.key == "taijobi:STROKES" }.state)
    }

    @Test fun `an older built-in format is listed as updating and queued again`() {
        bin("dedict.bin", "WKD3")
        bin("cedict.bin", "CEDI")
        val row = DictScan.scan(tmp.root, emptyMap()).first { it.key == "file:dedict.bin" }
        assertEquals(DictState.UNREADABLE, row.state)
        assertEquals(DictKind.DEDICT, row.kind)
        assertEquals(listOf(DictKind.DEDICT), DictScan.outdated(tmp.root))
    }

    @Test fun `two files of one kind - the second is flagged, not loaded`() {
        bin("a.bin", "CEDI")
        bin("b.bin", "CEDI")
        val rows = DictScan.scan(tmp.root, emptyMap())
        assertEquals(1, rows.count { it.key == "taijobi:CEDICT" })
        assertEquals(DictState.UNREADABLE, rows.first { it.key == "file:b.bin" }.state)
    }

    @Test fun `stardict without its idx is unreadable, mdx is listed`() {
        starDict("de-zh", listOf("Haus" to "房子"))
        File(tmp.root, "de-zh.idx").delete()
        File(tmp.root, "big.mdx").writeBytes(ByteArray(10))
        val rows = DictScan.scan(tmp.root, emptyMap()).associateBy { it.key }
        assertTrue(rows["file:de-zh.ifo"]!!.detail.contains(".idx"))
        assertEquals(DictKind.MDX, rows["file:big.mdx"]!!.kind)
    }

    @Test fun `stardict lookup and prefix search`() {
        val d = StarDict.open(starDict("t", listOf("Haus" to "house", "haus" to "lower", "Hausaufgabe" to "homework", "Baum" to "tree")))
        assertEquals("Test t", d.name)
        assertEquals("house", d.lookup("Haus"))
        assertEquals("lower", d.lookup("haus"))
        assertEquals("tree", d.lookup("BAUM"))
        assertNull(d.lookup("Hau"))
        assertEquals(listOf("Haus", "haus", "Hausaufgabe").sorted(), d.search("hau").map { it.first }.sorted())
    }

    @Test fun `dictzip entries across chunk borders`() {
        val long = "x".repeat(40) + "END"
        val d = StarDict.open(starDict("z", listOf("a" to "first", "b" to long, "c" to "画蛇添足"), dz = true, chunk = 16))
        assertEquals(long, d.lookup("b"))
        assertEquals("画蛇添足", d.lookup("c"))
        assertEquals("first", d.lookup("a"))
    }

    @Test fun `html entries lose their tags`() {
        assertEquals("one\ntwo & three", StarDict.text("<b>one</b><br>two &amp; three".toByteArray(), "h"))
    }

    @Test fun `german nouns get their capital back, verbs don't`() {
        fun e(w: String, pos: String) = WiktEntry(w, listOf(WiktGroup(pos, emptyList())))
        assertEquals("Frühstück", e("frühstück", "n").germanSpelling)
        assertEquals("Berlin", e("berlin", "name").germanSpelling)
        assertEquals("frühstücken", e("frühstücken", "v").germanSpelling)
    }
}
