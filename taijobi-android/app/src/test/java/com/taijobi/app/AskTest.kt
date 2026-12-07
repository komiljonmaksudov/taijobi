package com.taijobi.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Facts come from the dictionary; the model only explains them. */
class AskTest {
    private val idiom = Entry(
        "画蛇添足", "zh",
        listOf(Block("CC-CEDICT", "huà shé tiān zú", null, listOf(
            Meaning("lit. draw legs on a snake (idiom)"),
            Meaning("fig. to ruin the effect by adding sth superfluous"),
        ))),
        emptyList(),
    )
    private val sentence = "否则就是画蛇添足，反而会削弱文章的说服力。"

    @Test fun `the prompt carries every fact and the sentence`() {
        val p = Prompt.system(idiom, sentence, "chengyu-reader.pdf · page 4", short = false)
        assertTrue("huà shé tiān zú" in p)
        assertTrue("lit. draw legs on a snake (idiom)" in p)
        assertTrue("fig. to ruin the effect by adding sth superfluous" in p)
        assertTrue("CC-CEDICT" in p)
        assertTrue(sentence in p)
        assertTrue("chengyu-reader.pdf" in p)
    }

    @Test fun `the model is told not to supply facts of its own`() {
        val p = Prompt.system(idiom, sentence, null, short = true)
        assertTrue("Do not give your own pronunciation, readings, meanings, word splits or example sentences" in p)
        assertTrue("not generated" in p)
        assertTrue("two sentences" in p)
    }

    @Test fun `no sentence, no sentence section`() {
        assertFalse("found in" in Prompt.system(idiom, null, null, short = false))
    }

    @Test fun `compound parts come from the dictionary split`() {
        val e = Entry("Bundesverfassungsgericht", "de",
            listOf(Block("Wiktionary Deutsch", null, "noun", listOf(Meaning("Federal Constitutional Court")))),
            listOf(CompoundPart("Bundes", "Bund", "es", "federation"), CompoundPart("verfassungsgericht", "verfassungsgericht", "", "constitutional court")))
        assertTrue("Parts: Bund(+es) + verfassungsgericht" in Prompt.facts(e))
    }

    @Test fun `a question chip or the default question`() {
        assertEquals("Formal or casual?", Prompt.question(idiom, "Formal or casual?", true))
        assertEquals("What does 画蛇添足 mean in this sentence?", Prompt.question(idiom, null, true))
        assertEquals("How is 画蛇添足 used?", Prompt.question(idiom, " ", false))
    }

    @Test fun `ollama addresses`() {
        assertEquals("http://mac.local:11434", Ollama.base("mac.local"))
        assertEquals("http://192.168.1.20:8080", Ollama.base("192.168.1.20:8080"))
        assertEquals("https://x.example", Ollama.base("https://x.example"))
    }
}
