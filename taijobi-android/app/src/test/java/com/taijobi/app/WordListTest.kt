package com.taijobi.app

import com.taijobi.app.ui.findWord
import com.taijobi.app.ui.marked
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Notes are read and written in Zig (notes.zig, tested there); here the Kotlin side. */
class WordListTest {
    @Test fun `framing matches the Zig parser`() {
        val f = WordList.frame(listOf("de/Herz.md" to "{}".toByteArray()))
        assertEquals(listOf<Byte>(10, 0, 0, 0), f.take(4))
        assertEquals("de/Herz.md", String(f, 4, 10))
        assertEquals(listOf<Byte>(2, 0, 0, 0), f.drop(14).take(4))
        assertEquals("{}", String(f, 18, 2))
    }

    @Test fun `parse what hanzi_notes_read returns`() {
        val words = WordList.parse(JSONObject("""
            {"notes":[{"path":"zh/了.md","title":"了","lang":"zh-Hans","added_ms":5,"changed_ms":9,"number":3,"put_away":true,
              "tags":["hsk1"],"found":[
              {"added":"2026-12-09T11:20:00+01:00","added_ms":5,"sentence":"我去过北京，又去了一次。","at":[7,1],"source":"https://www.zhihu.com/q"},
              {"added":"2026-12-10T11:20:00+01:00","added_ms":8,"sentence":"later","source":""}]}],
             "writes":[],"deletes":[],"skipped":[]}
        """))
        val w = words.single()
        assertEquals("zh:了", w.id)
        assertEquals("zh", w.lang)
        assertEquals(3, w.number)
        assertTrue(w.putAway)
        assertEquals(listOf("hsk1"), w.tags)
        // Newest place first; the id is the place's `added`, used to remove it.
        assertEquals("later", w.sightings.first().sentence)
        val s = w.sightings.last()
        assertEquals("2026-12-09T11:20:00+01:00", s.id)
        assertEquals(7 to 1, s.at)
        assertEquals(Source("web", "zhihu.com", url = "https://www.zhihu.com/q"), s.source)
        assertNull(w.sightings.first().source)
    }

    @Test fun `sources round trip through the note's source text`() {
        val file = Source("file", "chengyu-reader.pdf", page = 4, path = "/sdcard/Eigenheim/chengyu-reader.pdf")
        assertEquals("[[chengyu-reader.pdf#page=4]]", WordList.sourceText(file))
        assertEquals(file, WordList.sourceOf(WordList.sourceText(file), file.path))
        assertEquals(Source("file", "notes.md"), WordList.sourceOf("[[notes.md]]", ""))
        assertEquals(Source("app", "Telegram"), WordList.sourceOf(WordList.sourceText(Source("app", "Telegram")), null))
        assertEquals("chengyu-reader.pdf · page 4", file.label)
    }

    @Test fun `dates are ISO 8601 with an offset, to the second`() {
        assertTrue(Regex("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(Z|[+-]\d{2}:\d{2})""").matches(WordList.now()))
    }

    @Test fun `word ids ignore case and spaces`() {
        assertEquals("de:fernweh", WordList.wordId("de", " Fernweh "))
    }

    @Test fun `the word is found in its sentence by code point`() {
        assertEquals(4 to 4, findWord("否则就是画蛇添足，反而", "画蛇添足"))
        // 𠀀 is outside the BMP: two UTF-16 units, one code point.
        assertEquals(2 to 1, findWord("𠀀a了", "了"))
        assertNull(findWord("abc", "x"))
    }

    @Test fun `a long sentence is cut around the word`() {
        val s = "一二三四五六七八九十" + "画蛇添足" + "甲乙丙丁戊己庚辛壬癸"
        val m = marked(s, 10 to 4, max = 8).text
        assertEquals("…九十画蛇添足甲乙…", m)
        assertEquals(s, marked(s, 10 to 4).text)
    }

    @Test fun copyComesOnlyFromTheNotesOwnDictionary() {
        val de = Block("Wiktionary Deutsch", "/ˈtsaɪ̯t.ɡaɪ̯st/", "noun · der", listOf(Meaning("spirit of the age")))
        val en = Block("Wiktionary English", null, "noun", listOf(Meaning("the spirit of an era")))
        val german = Entry("Zeitgeist", "en", listOf(de), emptyList())
        assertEquals("" to "", WordList.copyOf(german, "en"))
        assertEquals("/ˈtsaɪ̯t.ɡaɪ̯st/" to "spirit of the age", WordList.copyOf(german, "de"))
        assertEquals("" to "the spirit of an era", WordList.copyOf(Entry("zeitgeist", "en", listOf(de, en), emptyList()), "en"))
        assertEquals("" to "", WordList.copyOf(null, "de"))
    }
}
