package com.taijobi.app

import com.taijobi.app.ui.stub.groupsOf
import com.taijobi.app.ui.stub.heading
import com.taijobi.app.ui.stub.languageLine
import com.taijobi.app.ui.stub.placeOf
import com.taijobi.app.ui.stub.routeOf
import com.taijobi.app.ui.stub.shortDay
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId

class BackTest {
    private val wd = "Wiktionary Deutsch"
    private val we = "Wiktionary English"

    @Test fun meaningsGroupByPartOfSpeech() {
        val e = Entry("Herz", "de", listOf(
            Block(wd, "/hɛrts/", "noun · das", listOf(Meaning("heart"), Meaning("core"))),
            Block(wd, "/hɛrts/", "noun · das", listOf(Meaning("courage"))),
            Block(wd, null, "verb", listOf(Meaning("to hug"))),
            Block(we, null, "noun", listOf(Meaning("a hart"))),
        ), emptyList())
        val g = groupsOf(e)
        assertEquals(listOf("NOUN · DAS HERZ", "VERB", "NOUN"), g.map { it.title })
        assertEquals(3, g[0].meanings.size)
        assertEquals(we, g[2].dictionary)
        assertEquals("German · n. das", languageLine(e))
    }

    @Test fun chineseGroupsByReadingOnlyWhenThereAreSeveral() {
        val two = Entry("打", "zh", listOf(
            Block("CC-CEDICT", "dǎ", null, listOf(Meaning("to hit"))),
            Block("CC-CEDICT", "dá", null, listOf(Meaning("dozen"))),
        ), emptyList())
        assertEquals(listOf("DǍ", "DÁ"), groupsOf(two).map { it.title })
        val idiom = Entry("画蛇添足", "zh", listOf(Block("CC-CEDICT", "huà shé tiān zú", null, listOf(Meaning("(idiom) to ruin by adding")))), emptyList())
        assertEquals(listOf("IDIOM"), groupsOf(idiom).map { it.title })
        assertEquals("Chinese · idiom", languageLine(idiom))
        val one = Entry("书", "zh", listOf(Block("CC-CEDICT", "shū", null, listOf(Meaning("book")))), emptyList())
        assertEquals(listOf(null), groupsOf(one).map { it.title })
    }

    @Test fun headingNamesTheArticleAndWord() {
        assertEquals("NOUN · DIE DONAU", heading("noun · die", "Donau"))
        assertEquals("ADVERB", heading("adverb", "eigentlich"))
    }

    @Test fun routeShowsTheLastThreeOldestFirst() {
        val s = (1..5).map { Sighting("s$it", it * 1000L, "sentence $it", null, null) }.shuffled()
        val r = routeOf(s)
        assertEquals(listOf("s3", "s4", "s5"), r.shown.map { it.id })
        assertEquals(2, r.more)
        assertEquals(5, routeOf(s, all = true).shown.size)
        assertEquals(0, routeOf(s.take(3)).more)
    }

    @Test fun placesReadLikeABookOrASite() {
        assertEquals("Der Steppenwolf, p. 34", placeOf(Source("file", "Der Steppenwolf", page = 34)))
        assertEquals("tagesschau.de", placeOf(Source("web", "tagesschau.de", app = "Chrome")))
        assertEquals(null, placeOf(null))
        assertEquals("8 Dec", shortDay(1_796_700_000_000L, ZoneId.of("Europe/Berlin")))
    }
}
