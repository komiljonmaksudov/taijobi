package com.taijobi.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DesktopAccessDisabled
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.taijobi.app.AskLater
import com.taijobi.app.AskSettings
import com.taijobi.app.Entry
import com.taijobi.app.Lookup
import com.taijobi.app.Ollama
import com.taijobi.app.PhoneModel
import com.taijobi.app.Prompt
import com.taijobi.app.Turn
import kotlinx.coroutines.launch

/** Where the answer in progress comes from, or why there is none. */
private sealed interface State {
    data object Idle : State
    data class Answering(val question: String, val from: String, val text: String) : State
    data class MacGone(val question: String) : State
    data class Queued(val question: String) : State
    data class Failed(val question: String, val message: String) : State
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AskScreen(entry: Entry, context: Context?, firstQuestion: String?, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val key = AskLater.key(entry.word, context?.sentence)
    val turns = remember(key) { mutableStateListOf<Turn>().apply { addAll(AskLater.answers(ctx, key)) } }
    var state by remember { mutableStateOf<State>(State.Idle) }
    var input by remember { mutableStateOf("") }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    fun system(short: Boolean) = Prompt.system(entry, context?.sentence, context?.source?.label, short)

    fun onPhone(question: String) = scope.launch {
        state = State.Answering(question, "phone", "")
        runCatching {
            PhoneModel.answer(ctx, system(short = true), turns, question) { state = State.Answering(question, "phone", it) }
        }.onSuccess { a ->
            turns += Turn(question, a, "phone"); AskLater.saveAnswer(ctx, key, turns.last()); state = State.Idle
        }.onFailure { state = State.Failed(question, it.message ?: "The phone model didn't answer.") }
    }

    fun ask(question: String, forceMac: Boolean = false) = scope.launch {
        val q = Prompt.question(entry, question, context != null)
        val url = AskSettings.macUrl(ctx)
        if (!forceMac && (AskSettings.phoneFirst(ctx) || url.isBlank()) && PhoneModel.available(ctx)) {
            onPhone(q); return@launch
        }
        val models = Ollama.models(url)
        if (models == null) { state = State.MacGone(q); return@launch }
        val model = AskSettings.macModel(ctx).takeIf { it in models } ?: models.firstOrNull()
        if (model == null) { state = State.Failed(q, "Ollama on your Mac has no model yet (ollama pull …)."); return@launch }
        state = State.Answering(q, "mac:$model", "")
        runCatching {
            Ollama.chat(url, model, system(short = false), turns, q) { state = State.Answering(q, "mac:$model", it) }
        }.onSuccess { a ->
            turns += Turn(q, a, "mac:$model"); AskLater.saveAnswer(ctx, key, turns.last()); state = State.Idle
        }.onFailure { state = State.MacGone(q) }
    }

    LaunchedEffect(Unit) { if (firstQuestion != null) ask(firstQuestion) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Text("Ask", style = MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            if (context != null) {
                SourceLine(context.source)
                Text(marked(context.sentence, context.at, 80), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
            }
            Facts(entry)

            turns.forEach { t ->
                Question(t.question)
                Answer(t.from, t.answer)
            }
            when (val s = state) {
                is State.Answering -> { Question(s.question); Answer(s.from, s.text.ifEmpty { "…" }) }
                is State.MacGone -> { Question(s.question); MacGone(
                    phone = PhoneModel.available(ctx),
                    onPhone = { onPhone(s.question) },
                    onLater = {
                        if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        AskLater.enqueue(ctx, entry.word, context?.sentence, system(short = false), s.question)
                        state = State.Queued(s.question)
                    },
                ) }
                is State.Queued -> { Question(s.question); Grey("The question waits. You get a notification when the Mac has answered.", MaterialTheme.typography.bodyMedium, Modifier.padding(vertical = 12.dp)) }
                is State.Failed -> { Question(s.question); Grey(s.message, MaterialTheme.typography.bodyMedium, Modifier.padding(vertical = 12.dp)) }
                State.Idle -> {}
            }

            val last = turns.lastOrNull()
            if (state == State.Idle && last?.from == "phone" && AskSettings.macUrl(ctx).isNotBlank()) {
                Button(onClick = { ask(last.question, forceMac = true) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(48.dp)) {
                    Text("Ask your Mac for more")
                }
            } else if (state == State.Idle) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
                    suggestions(entry, context != null).forEach { q ->
                        OutlinedButton(onClick = { ask(q) }, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                            Text(q, fontWeight = FontWeight.Normal)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                value = input, onValueChange = { input = it },
                placeholder = { Text(if (context != null) "Ask about this sentence…" else "Ask about this word…") },
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            FilledIconButton(
                onClick = { if (input.isNotBlank()) { ask(input.trim()); input = "" } },
                modifier = Modifier.size(52.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface),
            ) { Icon(Icons.Outlined.ArrowUpward, "Ask") }
        }
    }
}

/** The dictionary's facts, fixed above everything a model says. */
@Composable
private fun Facts(e: Entry) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.MenuBook, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Grey("From the dictionary · not generated")
            }
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 6.dp)) {
                Text(e.word, fontFamily = if (Lookup.isCjk(e.word)) Serif else null, fontSize = 30.sp)
                e.reading?.let { Spacer(Modifier.width(10.dp)); Text(it, style = MaterialTheme.typography.titleMedium) }
            }
            Text(e.blocks.firstOrNull()?.meanings?.take(3)?.joinToString("; ") { it.text }.orEmpty(), style = MaterialTheme.typography.bodyLarge)
            e.blocks.firstOrNull()?.let { Grey(it.dictionary, MaterialTheme.typography.labelMedium, Modifier.padding(top = 2.dp)) }
        }
    }
}

@Composable
private fun Question(q: String) {
    Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.CenterEnd) {
        Surface(shape = RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.widthIn(max = 300.dp)) {
            Text(q, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
        }
    }
}

@Composable
private fun Answer(from: String, text: String) {
    Column(Modifier.padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (from == "phone") Icons.Outlined.PhoneAndroid else Icons.Outlined.Computer, null,
                Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Grey(
                if (from == "phone") "Short answer from this phone · ${PhoneModel.NAME}"
                else "From your Mac · stays on your devices · Ollama ${from.removePrefix("mac:")}",
            )
        }
        Text(text, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp), modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun MacGone(phone: Boolean, onPhone: () -> Unit, onLater: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.DesktopAccessDisabled, null)
                Spacer(Modifier.width(10.dp))
                Text("Your Mac isn’t reachable.", style = MaterialTheme.typography.titleMedium)
            }
            Grey("It may be asleep or offline. The facts above come from the dictionary on this phone and are still here.",
                MaterialTheme.typography.bodyMedium, Modifier.padding(top = 6.dp))
            if (PhoneModel.SUPPORTED) {
                Button(onClick = onPhone, enabled = phone, modifier = Modifier.fillMaxWidth().padding(top = 14.dp).height(48.dp)) {
                    Icon(Icons.Outlined.PhoneAndroid, null); Spacer(Modifier.width(8.dp)); Text("Short answer from this phone")
                }
                if (!phone) Grey("No model on this phone yet: Settings › Ask.", modifier = Modifier.padding(top = 4.dp))
            }
            OutlinedButton(onClick = onLater, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(48.dp)) {
                Icon(Icons.Outlined.NotificationsNone, null); Spacer(Modifier.width(8.dp)); Text("Ask when the Mac is back")
            }
            Grey("The question waits. You get a notification when the Mac has answered.", MaterialTheme.typography.bodySmall, Modifier.padding(top = 8.dp))
        }
    }
}

