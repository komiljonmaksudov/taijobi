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
import com.taijobi.app.DictInfo
import com.taijobi.app.DictKind
import com.taijobi.app.DictScan
import com.taijobi.app.Downloads
import com.taijobi.app.DictState
import com.taijobi.app.Dictionaries
import com.taijobi.app.Folder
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

            Label("Word list")
            Text("Eigenheim/Apps/taijobi/words", style = MaterialTheme.typography.bodyLarge)
            when (WordList.folderMove) {
                Folder.Moved.MOVED -> Grey("Moved here from Eigenheim/Taijobi.", MaterialTheme.typography.bodyMedium)
                Folder.Moved.BOTH -> Grey("An old Eigenheim/Taijobi folder is still there; this app reads only Apps/taijobi.", MaterialTheme.typography.bodyMedium)
                Folder.Moved.FAILED -> Grey("Eigenheim/Taijobi couldn't be moved to Apps/taijobi.", MaterialTheme.typography.bodyMedium)
                Folder.Moved.NOTHING -> {}
            }
            Grey("One note per word, readable in Obsidian. Eigenheim syncs them; this phone writes as ${WordList.device}.", MaterialTheme.typography.bodyMedium)
            WordList.moved?.let { Grey(it, MaterialTheme.typography.bodyMedium, Modifier.padding(top = 4.dp)) }
            if (WordList.skipped.isNotEmpty()) Grey("${WordList.skipped.size} notes couldn't be read: ${WordList.skipped.take(3).joinToString()}", MaterialTheme.typography.bodyMedium, Modifier.padding(top = 4.dp))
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

