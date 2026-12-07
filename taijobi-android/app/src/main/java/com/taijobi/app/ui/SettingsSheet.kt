package com.taijobi.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.taijobi.app.AskSettings
import com.taijobi.app.DictInfo
import com.taijobi.app.DictKind
import com.taijobi.app.DictScan
import com.taijobi.app.Downloads
import com.taijobi.app.DictState
import com.taijobi.app.Dictionaries
import com.taijobi.app.Ollama
import com.taijobi.app.PhoneModel
import com.taijobi.app.WordList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(onDismiss: () -> Unit, onReload: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun close() { Dictionaries.markSeen(); onDismiss() }

    ModalBottomSheet(onDismissRequest = ::close, sheetState = sheet) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Text("Settings", style = MaterialTheme.typography.headlineSmall)

            Label("Dictionaries in the app", Modifier.padding(top = 16.dp))
            Grey("The same for everyone, so they stay on this phone and aren't synced. Downloaded from taijobi.com.",
                MaterialTheme.typography.bodyMedium)
            val rows = Dictionaries.rows
            BuiltIn(rows, onReload)

            Label("Your dictionaries · Eigenheim/Dictionaries", Modifier.padding(top = 20.dp))
            val yours = rows.filter { !it.builtIn }
            if (yours.isEmpty()) {
                Grey("StarDict files you put into this folder on your Mac arrive here by themselves.", MaterialTheme.typography.bodyMedium)
            }
            yours.filter { it.state != DictState.MISSING }.forEach { r -> DictRow(r) { on -> Dictionaries.setOn(r.key, on); onReload() } }
            yours.filter { it.state == DictState.MISSING }.forEach { r ->
                Row(Modifier.padding(vertical = 10.dp)) {
                    Icon(Icons.Outlined.WarningAmber, null, Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${r.title} is missing from the folder. Its results are off until it syncs back.", style = MaterialTheme.typography.bodyLarge)
                        TextButton(onClick = { Dictionaries.forget(r.key) }) { Text("Forget it") }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))

            AskSection()
            HorizontalDivider(Modifier.padding(vertical = 12.dp))

            Label("Word list")
            Text("Eigenheim/Taijobi/words/${WordList.device}.jsonl", style = MaterialTheme.typography.bodyLarge)
            Grey("A plain file, one per device. Eigenheim syncs it to your Mac; taijobi merges them all.", MaterialTheme.typography.bodyMedium)
            if (WordList.skipped > 0) Grey("${WordList.skipped} lines couldn't be read and were skipped.", MaterialTheme.typography.bodyMedium, Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun BuiltIn(rows: List<DictInfo>, onReload: () -> Unit) {
    val ctx = LocalContext.current
    val missing = Downloads.items.filter { i -> rows.none { it.builtIn && it.kind == i.kind } }
    Downloads.items.forEach { item ->
        val row = rows.firstOrNull { it.builtIn && it.kind == item.kind }
        if (row != null) DictRow(row) { on -> Dictionaries.setOn(row.key, on); onReload() }
        else Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.kind.title, style = MaterialTheme.typography.titleMedium)
                Grey("${item.kind.about} · ${DictScan.size(item.bytes)}", MaterialTheme.typography.bodyMedium)
            }
            val p = Downloads.progress[item.kind]
            when {
                p == null -> TextButton(onClick = { Downloads.start(ctx, listOf(item.kind)) }) { Text("Download") }
                p < 0f -> Grey("waiting")
                else -> Grey("${(p * 100).toInt()} %")
            }
        }
    }
    if (missing.size > 1 && missing.none { it.kind in Downloads.progress }) {
        OutlinedButton(onClick = { Downloads.start(ctx, missing.map { it.kind }) }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text("Download all · ${DictScan.size(missing.sumOf { it.bytes })}")
        }
    }
    if (missing.any { it.kind == DictKind.ENDICT }) Grey("Wiktionary English is big; Wi-Fi is better for it.", MaterialTheme.typography.bodySmall, Modifier.padding(top = 4.dp))
    Downloads.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp)) }
}

@Composable
private fun DictRow(r: DictInfo, onToggle: (Boolean) -> Unit) {
    var on by remember(r.key) { mutableStateOf(Dictionaries.isOn(r.key)) }
    val usable = r.state == DictState.OK || r.state == DictState.NEW
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (r.state == DictState.NEW) "${r.title} · new" else r.title, style = MaterialTheme.typography.titleMedium)
            Grey(r.detail, MaterialTheme.typography.bodyMedium)
        }
        Switch(checked = on && usable, enabled = usable, onCheckedChange = { on = it; onToggle(it) })
    }
}

@Composable
private fun AskSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var phoneFirst by remember { mutableStateOf(AskSettings.phoneFirst(ctx)) }
    var url by remember { mutableStateOf(AskSettings.macUrl(ctx)) }
    var model by remember { mutableStateOf(AskSettings.macModel(ctx)) }
    var status by remember { mutableStateOf("") }
    var phoneReady by remember { mutableStateOf(PhoneModel.available(ctx)) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            status = "Copying the model…"
            withContext(Dispatchers.IO) {
                val f = PhoneModel.file(ctx)
                f.parentFile?.mkdirs()
                ctx.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } }
            }
            phoneReady = PhoneModel.available(ctx)
            status = if (phoneReady) "" else "That file couldn't be copied."
        }
    }

    Label("Ask · answers come from")
    Row(Modifier.fillMaxWidth().clickable { phoneFirst = false; AskSettings.set(ctx, phoneFirst = false) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = !phoneFirst, onClick = null)
        Spacer(Modifier.width(12.dp))
        Column {
            Text("Ollama on your Mac", style = MaterialTheme.typography.titleMedium)
            Grey("Private. Needs the Mac to be on, on the same Wi-Fi.", MaterialTheme.typography.bodyMedium)
        }
    }
    OutlinedTextField(
        value = url, onValueChange = { url = it; AskSettings.set(ctx, mac = it) },
        label = { Text("Mac address") }, placeholder = { Text("my-mac.local or 192.168.1.20") },
        singleLine = true, modifier = Modifier.fillMaxWidth().padding(start = 36.dp, top = 4.dp),
    )
    Row(Modifier.padding(start = 36.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = {
            scope.launch {
                status = "Asking the Mac…"
                val models = Ollama.models(url)
                status = when {
                    models == null -> "No answer from ${Ollama.base(url)}. On the Mac: OLLAMA_HOST=0.0.0.0 ollama serve"
                    models.isEmpty() -> "Ollama answers but has no model (ollama pull …)."
                    else -> {
                        if (model !in models) { model = models.first(); AskSettings.set(ctx, model = model) }
                        "Reachable · models: ${models.joinToString(", ")}"
                    }
                }
            }
        }) { Text("Test") }
        if (model.isNotEmpty()) Grey("Model: $model")
    }
    if (status.isNotEmpty()) Grey(status, MaterialTheme.typography.bodyMedium, Modifier.padding(start = 36.dp))

    if (PhoneModel.SUPPORTED) {
        Row(Modifier.fillMaxWidth().clickable { phoneFirst = true; AskSettings.set(ctx, phoneFirst = true) }.padding(vertical = 6.dp, ), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = phoneFirst, onClick = null)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("This phone · ${PhoneModel.NAME}", style = MaterialTheme.typography.titleMedium)
                Grey("Short answers, slower. Nothing leaves the phone. Also the fallback when the Mac is off.", MaterialTheme.typography.bodyMedium)
            }
        }
        Row(Modifier.padding(start = 36.dp), verticalAlignment = Alignment.CenterVertically) {
            Grey(if (phoneReady) "Model file ready." else "No model file yet.", modifier = Modifier.weight(1f))
            TextButton(onClick = { pick.launch(arrayOf("*/*")) }) { Text(if (phoneReady) "Replace" else "Choose .litertlm file") }
        }
    }
}
