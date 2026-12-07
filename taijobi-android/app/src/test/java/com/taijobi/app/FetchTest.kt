package com.taijobi.app

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress

/** A half or wrong dictionary must never get the real name: the app mmaps whatever has it. */
class FetchTest {
    @get:Rule val tmp = TemporaryFolder()

    private val body = "CEDI".toByteArray() + ByteArray(300_000) { (it % 251).toByte() }
    private var ranges = mutableListOf<String?>()
    /** Bytes the server sends before it drops the connection (null: all of them). */
    private var cutAt: Int? = null
    private var payload = body

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/d.bin") { x ->
            val range = x.requestHeaders.getFirst("Range")
            ranges += range
            val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
            val rest = payload.copyOfRange(from, payload.size)
            x.sendResponseHeaders(if (range != null) 206 else 200, rest.size.toLong())
            val n = cutAt?.coerceAtMost(rest.size) ?: rest.size
            x.responseBody.write(rest, 0, n)
            if (cutAt != null) { cutAt = null; x.responseBody.flush(); x.close() } else x.responseBody.close()
        }
        start()
    }
    private val url get() = "http://127.0.0.1:${server.address.port}/d.bin"

    @After fun stop() = server.stop(0)

    @Test fun `whole file gets the name`() {
        val dest = File(tmp.root, "cedict.bin")
        Fetch.file(url, dest, "CEDI")
        assertArrayEquals(body, dest.readBytes())
        assertFalse(File(dest.path + ".part").exists())
    }

    @Test fun `a cut download stays a part and continues where it stopped`() {
        val dest = File(tmp.root, "cedict.bin")
        cutAt = 100_000
        assertThrowsIo { Fetch.file(url, dest, "CEDI") }
        assertFalse(dest.exists())
        assertEquals(100_000L, File(dest.path + ".part").length())
        Fetch.file(url, dest, "CEDI")
        assertEquals("bytes=100000-", ranges.last())
        assertArrayEquals(body, dest.readBytes())
    }

    @Test fun `a file with the wrong magic is thrown away`() {
        payload = "<html>not found</html>".toByteArray()
        val dest = File(tmp.root, "cedict.bin")
        assertThrowsIo { Fetch.file(url, dest, "CEDI") }
        assertFalse(dest.exists())
        assertFalse(File(dest.path + ".part").exists())
    }

    @Test fun `the app's copy wins over one in Eigenheim`() {
        fun row(key: String, name: String, state: DictState = DictState.OK) =
            DictInfo(key, DictKind.CEDICT, "CC-CEDICT", "", state, File(name))
        val merged = DictScan.merge(
            listOf(row("taijobi:CEDICT", "app/cedict.bin", DictState.NEW)),
            listOf(row("taijobi:CEDICT", "eigenheim/cedict.bin"), row("taijobi:CEDICT", "x", DictState.MISSING),
                DictInfo("file:de.ifo", DictKind.STARDICT, "de", "", DictState.OK, File("de.ifo"))),
        )
        val app = merged.single { it.key == "taijobi:CEDICT" }
        assertTrue(app.builtIn)
        assertEquals(DictState.OK, app.state)
        assertEquals(DictState.UNREADABLE, merged.single { it.key == "file:cedict.bin" }.state)
        assertTrue(merged.any { it.key == "file:de.ifo" && !it.builtIn })
        assertEquals(3, merged.size) // the MISSING row is dropped: the app has it
        // A taijobi kind the app hasn't downloaded yet isn't "missing from Eigenheim" either.
        assertTrue(DictScan.merge(emptyList(), listOf(row("taijobi:ENDICT", "x", DictState.MISSING))).isEmpty())
    }

    private fun assertThrowsIo(f: () -> Unit) {
        try { f(); throw AssertionError("expected an IOException") } catch (_: IOException) {}
    }
}
