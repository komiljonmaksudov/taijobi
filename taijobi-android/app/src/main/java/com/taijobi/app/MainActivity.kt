package com.taijobi.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.taijobi.app.ui.CharacterScreen
import com.taijobi.app.ui.Context
import com.taijobi.app.ui.EntryScreen
import androidx.compose.foundation.isSystemInDarkTheme
import com.taijobi.app.ui.stub.Paper
import com.taijobi.app.ui.Grey
import com.taijobi.app.ui.SearchScreen
import com.taijobi.app.ui.SettingsSheet
import com.taijobi.app.ui.TaijobiTheme
import com.taijobi.app.ui.WordListScreen
import org.json.JSONObject

sealed interface Screen {
    data class Entry(val word: String, val lang: String?, val ctx: Context?, val front: Boolean = false) : Screen
    data class Character(val ch: String) : Screen
}

class MainActivity : ComponentActivity() {
    private val stack = mutableStateListOf<Screen>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        open(intent)
        setContent { TaijobiTheme { Surface(color = MaterialTheme.colorScheme.background) { App() } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    override fun onResume() {
        super.onResume()
        Boot.start(this)
    }

    /** From the lookup sheet ("Open in taijobi"). */
    private fun open(i: Intent) {
        val word = i.getStringExtra("word") ?: return
        val ctx = intentContext(i)
        stack.clear()
        stack += Screen.Entry(word, i.getStringExtra("lang"), ctx)
    }

    @Composable
    private fun App() {
        if (!Boot.canRead) { Permission(); return }
        var tab by rememberSaveable { mutableStateOf(0) }
        var settings by rememberSaveable { mutableStateOf(false) }
        fun push(s: Screen) { stack += s }
        BackHandler(stack.isNotEmpty() || tab == 1) { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) else tab = 0 }

        var focusSearch by remember { mutableStateOf(false) }
        val top = stack.lastOrNull()
        // The entry sits on paper up to the top edge.
        val ground = if (top is Screen.Entry) Paper.ground(isSystemInDarkTheme()) else MaterialTheme.colorScheme.background
        Box(Modifier.fillMaxSize().background(ground).statusBarsPadding()) {
            when (top) {
                is Screen.Entry -> EntryScreen(top.word, top.lang, top.ctx, top.front, onBack = { stack.removeAt(stack.lastIndex) },
                    onCharacter = { push(Screen.Character(it)) }, onWord = { w, l -> push(Screen.Entry(w, l, null)) })
                is Screen.Character -> CharacterScreen(top.ch, onBack = { stack.removeAt(stack.lastIndex) }, onCharacter = { push(Screen.Character(it)) },
                    onWord = { w -> push(Screen.Entry(w.word, w.lang, w.sightings.firstOrNull()?.let { Context(it.sentence, it.at, it.source) }, front = true)) })
                null -> if (tab == 0) {
                    SearchScreen(focusSearch, onOpen = { w, l, c -> push(Screen.Entry(w, l, c)) },
                        onWordList = { tab = 1 }, onSettings = { settings = true })
                } else {
                    WordListScreen(onOpen = { w, s -> push(Screen.Entry(w.word, w.lang, s?.let { Context(it.sentence, it.at, it.source) }, front = true)) },
                        onSearch = { tab = 0; focusSearch = true }, onSettings = { settings = true })
                }
            }
            if (settings) SettingsSheet(onDismiss = { settings = false }, onReload = { Boot.refresh(this@MainActivity) })
        }
    }

    @Composable
    private fun Permission() {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp)) {
            Text("taijobi reads your Eigenheim folder", style = MaterialTheme.typography.headlineSmall)
            Grey(
                "Dictionaries come from Eigenheim/Dictionaries and your word list lives in Eigenheim/Taijobi, as plain files. " +
                    "Android calls this “All files access”. taijobi reads and writes only those two folders.",
                MaterialTheme.typography.bodyLarge, Modifier.padding(vertical = 16.dp),
            )
            Button(onClick = {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
            }) { Text("Allow in Android settings") }
        }
    }
}

fun intentContext(i: Intent): Context? {
    val sentence = i.getStringExtra("sentence") ?: return null
    val at = if (i.hasExtra("at_start")) i.getIntExtra("at_start", 0) to i.getIntExtra("at_len", 0) else null
    val source = i.getStringExtra("source")?.let { JSONObject(it) }?.let {
        Source(it.optString("kind", "app"), it.optString("name"), if (it.has("page")) it.optInt("page") else null,
            it.optString("url").ifEmpty { null }, it.optString("app").ifEmpty { null }, it.optString("path").ifEmpty { null })
    }
    return Context(sentence, at, source)
}

fun Intent.putContext(c: Context?): Intent {
    if (c == null) return this
    putExtra("sentence", c.sentence)
    c.at?.let { putExtra("at_start", it.first); putExtra("at_len", it.second) }
    c.source?.let { putExtra("source", WordList.sourceJson(it).toString()) }
    return this
}
