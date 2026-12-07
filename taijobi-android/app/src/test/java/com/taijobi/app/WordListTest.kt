package com.taijobi.app

import com.taijobi.app.ui.findWord
import com.taijobi.app.ui.marked
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The merge itself is tested in Zig (wordlist.zig); here the Kotlin side of the format. */
class WordListTest {
    @Test fun `framing matches the Zig parser`() {
        val f = WordList.frame(listOf("poco-1.jsonl" to "{}".toByteArray()))
        assertEquals(listOf<Byte>(12, 0, 0, 0), f.take(4))
        assertEquals("poco-1.jsonl", String(f, 4, 12))
        assertEquals(listOf<Byte>(2, 0, 0, 0), f.drop(16).take(4))
        assertEquals("{}", String(f, 20, 2))
    }

    @Test fun `parse the merge output`() {
        val words = WordList.parse(JSONObject("""
            {"max_t":5,"skipped":0,"words":[{"id":"zh:了","t":5,"lang":"zh","word":"了","sightings":[
              {"id":"s1","t":5,"at":[7,1],"sentence":"我去过北京，又去了一次。","w":"zh:了",
               "src":{"kind":"web","name":"zhihu.com","url":"https://zhihu.com/q","app":"Chrome"}}]}]}
        """))
        val s = words.single().sightings.single()
        assertEquals(7 to 1, s.at)
        assertEquals("Chrome · zhihu.com", s.source!!.label)
    }

    @Test fun `source round trip`() {
        val src = Source("file", "chengyu-reader.pdf", page = 4, path = "/sdcard/Eigenheim/chengyu-reader.pdf")
        val back = WordList.parse(JSONObject().put("words", org.json.JSONArray().put(JSONObject()
            .put("id", "zh:x").put("word", "x").put("sightings", org.json.JSONArray().put(JSONObject()
                .put("id", "s").put("sentence", "x").put("src", WordList.sourceJson(src)))))))
        assertEquals(src, back.single().sightings.single().source)
        assertEquals("chengyu-reader.pdf · page 4", src.label)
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
}
