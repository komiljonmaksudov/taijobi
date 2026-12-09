package com.taijobi.app.ui.stub

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.taijobi.app.R

/**
 * The stub's two-ink print (Stub round 2, board "type and assets").
 * Colours are read off the boards until Claude Design exports `inks.json`;
 * then only the numbers here change.
 */
data class InkPair(val ink: Color, val second: Color)

/** What a stub is printed with: paper, the two inks, and the text on it. */
data class StubColors(
    val paper: Color,
    val ink: Color,
    val second: Color,
    val text: Color,
    val muted: Color,
    val rule: Color,
    val highlight: Color,
    val pencil: Color,
)

object Inks {
    val pencil = Color(0xFFB8352A)
    private val paperLight = Color(0xFFEDE4D3)
    private val textLight = Color(0xFF221F1A)
    private val mutedLight = Color(0xFF6B6458)
    private val cream = Color(0xFFF1E9D8)

    /** Three pairs per language; the source picks one, so stubs from one book share a colour. */
    private val pairs: Map<String, List<InkPair>> = mapOf(
        "de" to listOf(
            InkPair(Color(0xFF3A55A4), Color(0xFFE0A93B)),
            InkPair(Color(0xFF2F6B4F), Color(0xFFD9823B)),
            InkPair(Color(0xFF8A2F3A), Color(0xFF3A55A4)),
        ),
        "zh" to listOf(
            InkPair(Color(0xFF9E2B25), Color(0xFFC79A3A)),
            InkPair(Color(0xFF1F5E57), Color(0xFFC0442E)),
            InkPair(Color(0xFF2C3E73), Color(0xFFB5452F)),
        ),
        "tr" to listOf(
            InkPair(Color(0xFF26727B), Color(0xFF2F4E9C)),
            InkPair(Color(0xFF1E4F8A), Color(0xFFB8452F)),
            InkPair(Color(0xFF3E6B3A), Color(0xFF26727B)),
        ),
        "en" to listOf(
            InkPair(Color(0xFF3B3F6B), Color(0xFFB5793A)),
            InkPair(Color(0xFF6B2E3A), Color(0xFF4F6B8A)),
            InkPair(Color(0xFF2F5A4A), Color(0xFF9A6A2F)),
        ),
    )

    fun pair(lang: String, source: String?): InkPair {
        val list = pairs[lang] ?: pairs.getValue("en")
        val i = if (source.isNullOrEmpty()) 0 else Math.floorMod(source.hashCode(), list.size)
        return list[i]
    }

    /** Light: cream paper, two inks. Dark: the paper is flooded with the ink and the print knocked out. */
    fun colors(pair: InkPair, dark: Boolean, quiet: Boolean = false): StubColors {
        val c = if (dark) StubColors(
            paper = darken(pair.ink, 0.72f),
            ink = cream,
            second = pair.second,
            text = cream,
            muted = cream.copy(alpha = 0.66f),
            rule = cream.copy(alpha = 0.5f),
            highlight = pair.second.copy(alpha = 0.35f),
            pencil = Color(0xFFE0574A),
        ) else StubColors(
            paper = paperLight,
            ink = pair.ink,
            second = pair.second,
            text = textLight,
            muted = mutedLight,
            rule = mutedLight.copy(alpha = 0.55f),
            highlight = Color(0x55E8B94A),
            pencil = pencil,
        )
        if (!quiet) return c
        // Put away: the ink goes quiet, the paper a little grey.
        fun q(x: Color) = x.copy(alpha = x.alpha * 0.5f)
        return c.copy(
            paper = if (dark) darken(c.paper, 0.85f) else Color(0xFFE7E3DA),
            ink = q(c.ink), second = q(c.second), muted = q(c.muted), pencil = q(c.pencil),
            text = c.text.copy(alpha = 0.62f),
        )
    }

    private fun darken(x: Color, f: Float) = Color(x.red * f, x.green * f, x.blue * f, x.alpha)
}

object StubFonts {
    /** Headwords and sentences: the phone's serif (Noto Serif, Noto Serif CJK for Chinese). */
    val serif: FontFamily = FontFamily.Serif
    val inter = FontFamily(
        Font(R.font.inter, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
        Font(R.font.inter, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
        Font(R.font.inter, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    )
    /** The stub's typewriter fields. */
    val mono = FontFamily(Font(R.font.anonymous_pro), Font(R.font.anonymous_pro_bold, FontWeight.Bold))
    /** The stamped number. */
    val stamp = FontFamily(Font(R.font.anton))
}
