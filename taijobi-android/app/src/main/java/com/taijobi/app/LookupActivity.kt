package com.taijobi.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.taijobi.app.ui.AskMenu
import com.taijobi.app.ui.Context
import com.taijobi.app.ui.Grey
import com.taijobi.app.ui.Label
import com.taijobi.app.ui.Serif
import com.taijobi.app.ui.SourceLine
import com.taijobi.app.ui.TaijobiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The half-height sheet from another app's text selection menu (PROCESS_TEXT)
 * or share sheet (SEND). A sentence becomes tappable words; a single word is
 * looked up directly. Save keeps the sentence and where it came from.
 */
class LookupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shared = Shared.from(intent, referrer?.host?.let(::appLabel))
        if (shared == null || !Boot.canRead) {
            startActivity(Intent(this, MainActivity::class.java))
            finish(); return
        }
        Boot.start(this)
        setContent { TaijobiTheme { Sheet(shared) } }
    }

    private fun appLabel(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
    @Composable
    private fun Sheet(s: Shared) {
        val single = !s.isSentence
        var picked by remember { mutableStateOf(if (single) s.text.trim() else null) }
        var at by remember { mutableStateOf<Pair<Int, Int>?>(null) }
        var tokens by remember { mutableStateOf<List<Token>>(emptyList()) }
        var entry by remember { mutableStateOf<Entry?>(null) }
        LaunchedEffect(Boot.ready) {
            if (Boot.ready && !single) tokens = withContext(Dispatchers.IO) { Native.splitSentence(s.text) }
        }
        LaunchedEffect(picked, Boot.ready) {
            val w = picked ?: return@LaunchedEffect
            if (Boot.ready) entry = withContext(Dispatchers.IO) { Lookup.entry(w) }
        }
        val ctx = if (single) null else Context(s.text, at, s.source)
        val e = entry
        val saved = e != null && WordList.find(e.lang, e.word) != null

        ModalBottomSheet(onDismissRequest = { finish() }) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding()) {
                SourceLine(s.source)
                if (!single) {
                    Label("Tap the word you're looking up", Modifier.padding(top = 4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        var cp = 0
                        tokens.forEach { t ->
                            val start = cp
                            val len = t.text.codePointCount(0, t.text.length)
                            cp += len
                            val word = t.cjk || t.text.any { it.isLetter() }
                            val isPicked = picked == t.text && at?.first == start
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isPicked) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = if (word) Modifier.clickable { picked = t.text; at = start to len } else Modifier,
                            ) {
                                Text(t.text, fontFamily = if (t.cjk) Serif else null, fontSize = 22.sp,
                                    modifier = Modifier.padding(horizontal = if (word) 4.dp else 0.dp, vertical = 2.dp))
                            }
                        }
                    }
                }
                if (e != null) {
                    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 16.dp)) {
                        Text(e.word, fontFamily = if (Lookup.isCjk(e.word)) Serif else null, fontSize = 36.sp, fontWeight = FontWeight.Medium)
                        e.reading?.let { Spacer(Modifier.width(12.dp)); Text(it, style = MaterialTheme.typography.titleLarge) }
                    }
                    if (e.blocks.isEmpty()) Grey("Not in any dictionary on this phone.", MaterialTheme.typography.bodyLarge)
                    e.blocks.firstOrNull()?.let { b ->
                        b.meanings.take(3).forEachIndexed { i, m -> Text("${i + 1}. ${m.text}", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp)) }
                        Grey(b.dictionary, MaterialTheme.typography.labelMedium, Modifier.padding(top = 4.dp))
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (saved) WordList.remove(WordList.wordId(e.lang, e.word))
                                else WordList.save(e.word, e.lang, ctx?.sentence, ctx?.at, ctx?.source)
                            },
                            enabled = e.blocks.isNotEmpty(), modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Icon(if (saved) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (saved) "Saved" else "Save")
                        }
                        Box(Modifier.weight(1f)) {
                            AskMenu(e, ctx) { open ->
                                Button(onClick = open, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                                    Icon(Icons.AutoMirrored.Outlined.Chat, null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Ask")
                                }
                            }
                        }
                    }
                    TextButton(onClick = { openApp(e, ctx) }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("Open in taijobi")
                    }
                } else if (single && Boot.ready) {
                    Grey("Looking up…", MaterialTheme.typography.bodyLarge, Modifier.padding(top = 16.dp))
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    private fun openApp(e: Entry, c: Context?) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("word", e.word).putExtra("lang", e.lang)
                .putContext(c),
        )
        finish()
    }
}

/** What another app handed us: the text and, where we can tell, where it came from. */
data class Shared(val text: String, val source: Source?) {
    val isSentence: Boolean
        get() = if (Lookup.isCjk(text)) text.codePointCount(0, text.length) > 4 || text.any { it in "，。！？；：、,.!?" }
        else text.trim().split(Regex("\\s+")).size > 2

    companion object {
        private val URL = Regex("https?://\\S+")

        fun from(i: Intent, fromApp: String?): Shared? {
            val raw = when (i.action) {
                Intent.ACTION_PROCESS_TEXT -> i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
                Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)
                else -> null
            } ?: return null
            // Chrome shares selected text as "“text”\nhttps://…#:~:text=…".
            val url = URL.find(raw)?.value
            val text = raw.replace(URL, "").trim().trim('"', '“', '”', '「', '」').trim()
            if (text.isEmpty()) return null
            val host = url?.let { runCatching { Uri.parse(it).host?.removePrefix("www.") }.getOrNull() }
            val source = when {
                host != null -> Source("web", host, url = url?.substringBefore("#"), app = fromApp)
                fromApp != null -> Source("app", fromApp)
                else -> null
            }
            return Shared(text, source)
        }
    }
}
