package com.taijobi.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.taijobi.app.ui.AskMenu
import com.taijobi.app.ui.Context
import com.taijobi.app.ui.Grey
import com.taijobi.app.ui.Label
import com.taijobi.app.ui.TaijobiTheme
import com.taijobi.app.ui.stub.Met
import com.taijobi.app.ui.stub.StubFonts
import com.taijobi.app.ui.stub.StubSide
import com.taijobi.app.ui.stub.foundIn
import com.taijobi.app.ui.stub.isNewPlace
import com.taijobi.app.ui.stub.sheetNote
import com.taijobi.app.ui.stub.stubOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The sheet's paper and its bar (board "lookup sheet").
private val SheetLight = Color(0xFFF4EFE6)
private val SheetDark = Color(0xFF1C1B19)
private val BarLight = Color(0xFFFFFCF6)
private val BarDark = Color(0xFF2B2926)
private val ChipLight = Color(0xFFE6DECF)
private val ChipDark = Color(0xFF35322D)

/**
 * The half-height sheet from another app's text selection menu (PROCESS_TEXT)
 * or share sheet (SEND). A sentence becomes tappable words; a single word is
 * looked up directly. The word shows as its stub laid on its side; Save keeps
 * the sentence and where it came from, and a saved word met in a new sentence
 * gets "Add place". Removing a word is done in the app, not here.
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
        val dark = isSystemInDarkTheme()
        var picked by remember { mutableStateOf(if (single) s.text.trim() else null) }
        var at by remember { mutableStateOf<Pair<Int, Int>?>(null) }
        var tokens by remember { mutableStateOf<List<Token>>(emptyList()) }
        var entry by remember { mutableStateOf<Entry?>(null) }
        var punched by remember { mutableStateOf(false) }
        LaunchedEffect(Boot.ready) {
            if (Boot.ready && !single) tokens = withContext(Dispatchers.IO) { Native.splitSentence(s.text) }
        }
        LaunchedEffect(picked, Boot.ready) {
            val w = picked ?: return@LaunchedEffect
            punched = false
            if (Boot.ready) entry = withContext(Dispatchers.IO) { Lookup.entry(w) }
        }
        val ctx = if (single) null else Context(s.text, at, s.source)
        val met = Met(ctx?.sentence, ctx?.at, s.source)
        val e = entry
        val word = e?.let { WordList.find(it.lang, it.word) }

        ModalBottomSheet(
            onDismissRequest = { finish() },
            containerColor = if (dark) SheetDark else SheetLight,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding()) {
                if (!single) {
                    Label("Tap the word you're looking up", Modifier.padding(start = 4.dp, bottom = 6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        var cp = 0
                        tokens.forEach { t ->
                            val start = cp
                            val len = t.text.codePointCount(0, t.text.length)
                            cp += len
                            val isWord = t.cjk || t.text.any { it.isLetter() }
                            val isPicked = picked == t.text && at?.first == start
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isPicked) (if (dark) ChipDark else ChipLight) else Color.Transparent,
                                modifier = if (isWord) Modifier.clickable { picked = t.text; at = start to len } else Modifier,
                            ) {
                                Text(t.text, fontFamily = StubFonts.serif, fontSize = 20.sp,
                                    modifier = Modifier.padding(horizontal = if (isWord) 3.dp else 0.dp, vertical = 2.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
                when {
                    e == null && picked != null -> Grey("Looking up…", MaterialTheme.typography.bodyLarge, Modifier.padding(4.dp))
                    e == null -> {}
                    e.blocks.isEmpty() -> NoHit(e) { picked = it; at = null }
                    else -> {
                        val data = stubOf(e, word, WordList.words.size, met)
                        val note = if (punched && word != null) "Saved · new place punched · now ${foundIn(word.sightings.size)}" else sheetNote(word, met)
                        StubSide(data, e.short, note, dark, Modifier.fillMaxWidth().clickable { openApp(e, ctx) })
                        Spacer(Modifier.height(14.dp))
                        SheetBar(e, ctx, dark) {
                            when {
                                word == null -> BarText("Save", Icons.Outlined.BookmarkBorder) {
                                    WordList.save(e.word, e.lang, ctx?.sentence, ctx?.at, ctx?.source)
                                }
                                isNewPlace(word, met) -> BarText("Add place", Icons.Outlined.BookmarkAdd) {
                                    WordList.save(e.word, e.lang, ctx?.sentence, ctx?.at, ctx?.source)
                                    punched = true
                                }
                                else -> BarText("№ %04d".format(word.number), Icons.Filled.Bookmark, mono = true) { openApp(e, ctx) }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    /** Nothing found: say what was searched, offer the compound's parts. */
    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun NoHit(e: Entry, pick: (String) -> Unit) {
        Column(Modifier.padding(horizontal = 6.dp)) {
            Text("Nothing for \u201C${e.word}\u201D", fontFamily = StubFonts.serif, fontSize = 24.sp, lineHeight = 30.sp)
            if (Dictionaries.rows.none { it.state == DictState.OK }) {
                Grey("No dictionaries on this phone yet.", MaterialTheme.typography.bodyLarge, Modifier.padding(top = 6.dp))
            } else if (e.parts.size >= 2) {
                Grey("Try a part:", MaterialTheme.typography.bodyLarge, Modifier.padding(top = 10.dp, bottom = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    e.parts.forEach { p ->
                        Surface(shape = RoundedCornerShape(20.dp), color = if (isSystemInDarkTheme()) ChipDark else ChipLight, modifier = Modifier.clickable { pick(p.base.ifBlank { p.text }) }) {
                            Text(p.text, fontFamily = StubFonts.serif, fontSize = 19.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                        }
                    }
                }
            }
            TextButton(onClick = { openApp(e, null) }, modifier = Modifier.padding(top = 8.dp)) { Text("Open in taijobi") }
        }
    }

    /** The sheet's bar: speak, Ask, and one action at the right end. */
    @Composable
    private fun SheetBar(e: Entry, ctx: Context?, dark: Boolean, action: @Composable () -> Unit) {
        val c = LocalContext.current
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = if (dark) BarDark else BarLight,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth().height(60.dp),
        ) {
            Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { Speech.say(c, e.word, e.lang) }) { Icon(Icons.AutoMirrored.Outlined.VolumeUp, "Speak") }
                AskMenu(e, ctx) { open -> IconButton(onClick = open) { Icon(Icons.Outlined.ContentCopy, "Ask a chat model") } }
                Spacer(Modifier.weight(1f))
                action()
            }
        }
    }

    @Composable
    private fun BarText(text: String, icon: ImageVector, mono: Boolean = false, onClick: () -> Unit) {
        TextButton(onClick = onClick, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
            Icon(icon, null, Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, fontFamily = if (mono) StubFonts.mono else StubFonts.inter, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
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
