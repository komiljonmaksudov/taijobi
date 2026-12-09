package com.taijobi.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.taijobi.app.ui.stub.StubData
import com.taijobi.app.ui.stub.StubFront

/**
 * Every stub state and worst case at real size (Stub round 2). Debug builds only.
 *   adb shell am start -n com.taijobi.app/.StubGalleryActivity --ei page 0 --ez dark false
 */
class StubGalleryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val page = intent.getIntExtra("page", 0)
        val dark = intent.getBooleanExtra("dark", false)
        val cases = if (page == 0) states else worst
        setContent {
            Column(
                Modifier.fillMaxSize().background(if (dark) Color(0xFF161513) else Color(0xFFF3EFE4))
                    .verticalScroll(rememberScrollState()).padding(24.dp),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
                    for ((title, d) in cases) {
                        Column(Modifier.width(330.dp)) {
                            BasicText(title, style = TextStyle(fontSize = 13.sp, color = if (dark) Color(0xFFBBB5A8) else Color(0xFF6B6458)), modifier = Modifier.padding(bottom = 8.dp))
                            StubFront(d, dark)
                        }
                    }
                }
            }
        }
    }

    companion object {
        private val herz = StubData(
            word = "Herz", lang = "de", reading = "/hɛʁts/", pos = "n", article = "das",
            total = 51, source = "Der Steppenwolf", place = "p. 34", date = "8 Dec 2026",
            sentence = "Er hörte sein Herz in der stillen Wohnung laut schlagen.", at = 14 to 4,
        )
        val states = listOf(
            "1. Just met" to herz,
            "2. Saved" to herz.copy(number = 35, sightings = 1),
            "3. Met again (4 places)" to herz.copy(number = 35, sightings = 4),
            "4. Found often (12×)" to herz.copy(number = 35, sightings = 12),
            "5. Put away" to herz.copy(number = 35, sightings = 4, putAway = true),
        )
        val worst = listOf(
            "Long compound" to StubData(
                word = "Donaudampfschiffahrtsgesellschaft", lang = "de", reading = "/ˈdoːnaʊ̯ˌdampfʃɪfaːɐ̯tsɡəˌzɛlʃaft/", pos = "n", article = "die",
                number = 41, total = 51, source = "de.wikipedia.org", placeLabel = "SITE", place = "wikipedia.org", date = "5 Dec 2026", sightings = 1,
                parts = listOf("Donau", "dampf", "schiff", "fahrts", "gesellschaft"),
            ),
            "One character" to StubData(word = "了", lang = "zh", reading = "le", number = 3, total = 51, source = "小王子", place = "p. 9", date = "1 Dec 2026", sightings = 40),
            "Idiom" to StubData(word = "画蛇添足", lang = "zh", reading = "huà shé tiān zú", number = 12, total = 51, source = "围城 · 钱锺书", place = "p. 112", date = "3 Dec 2026", sightings = 2),
            "No source" to StubData(word = "Fernweh", lang = "de", reading = "/ˈfɛʁnˌveː/", pos = "n", article = "das", number = 51, total = 51, date = "7 Dec 2026", sightings = 1),
            "Turkish" to StubData(word = "kitap", lang = "tr", reading = "/ciˈtap/", pos = "n", number = 7, total = 51, source = "Türkçe A1, Ders 4", place = "p. 27", date = "2 Dec 2026", sightings = 3),
            "English, just met" to StubData(word = "serendipity", lang = "en", reading = "/ˌsɛɹənˈdɪpɪti/", pos = "n", sentence = "Half the records in the shop were found by pure serendipity.", at = 48 to 11),
        )
    }
}
