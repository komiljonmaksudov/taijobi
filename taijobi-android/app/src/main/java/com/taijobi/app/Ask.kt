package com.taijobi.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.URLEncoder

/**
 * What a chat model is asked. taijobi has no model of its own: the prompt is copied
 * or opened in ChatGPT or Claude. Facts never come from the model: the dictionary
 * entry and the user's sentence go in, and the model is asked only to explain them.
 */
object Prompt {
    fun text(entry: Entry, sentence: String?, source: String?, question: String?): String = buildString {
        append("I'm learning words and looked one up. The dictionary entry below is the source of truth. ")
        append("Explain how the word works: its role in the sentence, grammar, nuance, register. ")
        append("Don't give your own pronunciation, meanings, word splits or example sentences, ")
        append("and don't correct the dictionary. If the question needs a fact the entry doesn't give, say so. ")
        append("Answer in plain words, in a short paragraph.")
        append("\n\nDictionary entry:\n")
        append(facts(entry))
        if (!sentence.isNullOrBlank()) {
            append("\n\nThe sentence I found it in")
            if (!source.isNullOrBlank()) append(" ($source)")
            append(":\n").append(sentence)
        }
        append("\n\nMy question: ").append(question(entry, question, !sentence.isNullOrBlank()))
    }

    fun facts(e: Entry): String = buildString {
        append(e.word)
        e.reading?.let { append(" ($it)") }
        for (b in e.blocks) {
            append("\n").append(b.dictionary)
            b.pos?.let { append(", ").append(it) }
            if (b.reading != null && b.reading != e.reading) append(", ").append(b.reading)
            append(":")
            b.meanings.take(8).forEachIndexed { i, m -> append("\n  ${i + 1}. ${m.text}") }
        }
        if (e.parts.size > 1) {
            append("\nParts: ").append(e.parts.joinToString(" + ") { if (it.link.isEmpty()) it.base else "${it.base}(+${it.link})" })
        }
    }

    fun question(entry: Entry, q: String?, hasSentence: Boolean) = q?.takeIf { it.isNotBlank() }
        ?: if (hasSentence) "What does ${entry.word} mean in this sentence?" else "How is ${entry.word} used?"
}

/** Where the prompt goes: the clipboard, or a new chat in the browser or the installed app. */
object Ask {
    fun chatGptUrl(prompt: String) = "https://chatgpt.com/?q=" + enc(prompt)
    fun claudeUrl(prompt: String) = "https://claude.ai/new?q=" + enc(prompt)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun copy(c: Context, prompt: String) {
        c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("taijobi prompt", prompt))
    }

    fun open(c: Context, url: String) {
        c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
