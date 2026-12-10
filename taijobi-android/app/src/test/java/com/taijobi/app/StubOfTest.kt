package com.taijobi.app

import com.taijobi.app.ui.stub.Met
import com.taijobi.app.ui.stub.StubState
import com.taijobi.app.ui.stub.grammarOf
import com.taijobi.app.ui.stub.isNewPlace
import com.taijobi.app.ui.stub.sheetNote
import com.taijobi.app.ui.stub.state
import com.taijobi.app.ui.stub.stubOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class StubOfTest {
    private val herz = Entry(
        "Herz", "de",
        listOf(Block("Wiktionary Deutsch", "/hɛrts/", "noun · das", listOf(Meaning("heart")))),
        emptyList(),
    )
    private val steppenwolf = Source("file", "Der Steppenwolf", page = 34)
    private val saved = Word(
        id = "de:herz", t = 0, word = "Herz", lang = "de",
        sightings = listOf(
            Sighting("a", 1_765_100_000_000, "Er hörte sein Herz.", 14 to 4, steppenwolf),
            Sighting("b", 1_765_200_000_000, "Herz über Kopf.", 0 to 4, Source("web", "zeit.de")),
        ),
        number = 35, added = 1_765_100_000_000,
    )

    @Test fun justMetTakesTheSentenceBeingRead() {
        val met = Met("Er hörte sein Herz laut.", 14 to 4, Source("app", "Reader"))
        val d = stubOf(herz, null, 51, met)
        assertEquals(StubState.JustMet, d.state)
        assertNull(d.number)
        assertEquals("Er hörte sein Herz laut.", d.sentence)
        assertEquals("/hɛrts/", d.reading)
        assertEquals("n" to "das", d.pos to d.article)
        assertEquals("from Reader", sheetNote(null, met))
    }

    @Test fun savedShowsTheFirstPlace() {
        val d = stubOf(herz, saved, 51, null, ZoneOffset.UTC)
        assertEquals(35, d.number)
        assertEquals(StubState.MetAgain, d.state)
        assertEquals("Der Steppenwolf", d.source)
        assertEquals("p. 34", d.place)
        val web = stubOf(herz, saved.copy(sightings = listOf(Sighting("w", 1L, "Mein Herz.", null, Source("web", "zeit.de", app = "Chrome")))), 1)
        assertEquals("zeit.de" to "Chrome", web.source to web.place)
        assertEquals("VIA", web.placeLabel)
        assertEquals("7 Dec 2025", d.date)
        assertEquals("Er hörte sein Herz.", d.sentence)
    }

    @Test fun aNewSentenceIsANewPlace() {
        val again = Met("Er hörte sein Herz.", 14 to 4, steppenwolf)
        val fresh = Met("Mein Herz schlägt.", 5 to 4, null)
        assertFalse(isNewPlace(saved, again))
        assertTrue(isNewPlace(saved, fresh))
        assertFalse(isNewPlace(saved, Met(null, null, null)))
        assertFalse(isNewPlace(null, fresh))
        assertEquals("Saved · found in 2 places", sheetNote(saved, again))
        assertEquals("Saved · found in 2 places · not this one yet", sheetNote(saved, fresh))
        assertEquals("Saved · no sentence kept yet", sheetNote(saved.copy(sightings = emptyList()), null))
        assertEquals("Saved · this sentence isn't kept yet", sheetNote(saved.copy(sightings = emptyList()), fresh))
        assertEquals("Saved · found in 1 place", sheetNote(saved.copy(sightings = saved.sightings.take(1)), again))
    }

    @Test fun grammarFromLookupsPartOfSpeech() {
        assertEquals("v" to null, grammarOf("verb"))
        assertEquals("n" to "der/das", grammarOf("noun · der/das"))
        assertEquals("idiom" to null, grammarOf("idiom"))
        assertEquals(null to null, grammarOf(null))
    }
}
