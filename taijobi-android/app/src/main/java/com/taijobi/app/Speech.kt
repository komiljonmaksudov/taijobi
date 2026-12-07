package com.taijobi.app

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** The phone's own text-to-speech. Started on first use. */
object Speech {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: Pair<String, String>? = null

    fun say(context: Context, text: String, lang: String) {
        val t = tts
        if (t == null) {
            pending = text to lang
            tts = TextToSpeech(context.applicationContext) { status ->
                ready = status == TextToSpeech.SUCCESS
                pending?.let { (x, l) -> speak(x, l) }
                pending = null
            }
            return
        }
        if (ready) speak(text, lang)
    }

    private fun speak(text: String, lang: String) {
        val t = tts ?: return
        t.language = when (lang) {
            "zh" -> Locale.SIMPLIFIED_CHINESE
            "de" -> Locale.GERMAN
            "tr" -> Locale.forLanguageTag("tr")
            else -> Locale.ENGLISH
        }
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "say")
    }
}
