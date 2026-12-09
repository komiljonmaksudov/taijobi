package com.taijobi.app

import com.taijobi.app.ui.stub.StubData
import com.taijobi.app.ui.stub.StubState
import com.taijobi.app.ui.stub.breakable
import com.taijobi.app.ui.stub.punches
import com.taijobi.app.ui.stub.state
import org.junit.Assert.assertEquals
import org.junit.Test

class StubTest {
    private val shy = "­"

    @Test fun breaksAtJoins() {
        assertEquals("Haus${shy}tür", breakable("Haustür", listOf("Haus", "tür")))
    }

    @Test fun neverChangesALetter() {
        // Old spelling: three f collapsed to two; the parts say "schiff" + "fahrts".
        val word = "Donaudampfschiffahrtsgesellschaft"
        val out = breakable(word, listOf("Donau", "dampf", "schiff", "fahrts", "gesellschaft"))
        assertEquals(word, out.replace(shy, ""))
        assertEquals("Donau${shy}dampf${shy}schiffahrts${shy}gesellschaft", out)
    }

    @Test fun partsThatDontMatchLeaveTheWord() {
        assertEquals("Fernweh", breakable("Fernweh", listOf("Fern", "sucht")))
        assertEquals("Herz", breakable("Herz", listOf("Herz")))
    }

    @Test fun states() {
        val w = StubData(word = "Herz", lang = "de")
        assertEquals(StubState.JustMet, w.state)
        assertEquals(StubState.Saved, w.copy(number = 1, sightings = 1).state)
        assertEquals(StubState.MetAgain, w.copy(number = 1, sightings = 4).state)
        assertEquals(StubState.FoundOften, w.copy(number = 1, sightings = 12).state)
        assertEquals(StubState.PutAway, w.copy(number = 1, sightings = 12, putAway = true).state)
        assertEquals(0, w.copy(sightings = 4).punches)
        assertEquals(5, w.copy(number = 1, sightings = 40).punches)
    }

    @Test fun articleFromGender() {
        assertEquals("das", WiktGroup("n", emptyList(), gender = "n").article)
        assertEquals("der/das", WiktGroup("n", emptyList(), gender = "m/n").article)
        assertEquals(null, WiktGroup("v", emptyList()).article)
    }
}
