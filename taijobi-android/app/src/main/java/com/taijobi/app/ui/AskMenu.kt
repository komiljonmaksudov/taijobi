package com.taijobi.app.ui

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.taijobi.app.Ask
import com.taijobi.app.Entry
import com.taijobi.app.Prompt

/**
 * An Ask button and the menu it opens: copy the prompt, or open it in ChatGPT or
 * Claude. [anchor] draws the button and gets the function that opens the menu.
 */
@Composable
fun AskMenu(entry: Entry, context: Context?, question: String? = null, anchor: @Composable (open: () -> Unit) -> Unit) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val prompt = { Prompt.text(entry, context?.sentence, context?.source?.label, question) }
    Box {
        anchor { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Copy prompt") },
                leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
                onClick = {
                    open = false
                    Ask.copy(ctx, prompt())
                    // Android 13+ shows its own "Copied" confirmation.
                    if (Build.VERSION.SDK_INT < 33) Toast.makeText(ctx, "Prompt copied", Toast.LENGTH_SHORT).show()
                },
            )
            DropdownMenuItem(
                text = { Text("Open in ChatGPT") },
                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
                onClick = { open = false; Ask.open(ctx, Ask.chatGptUrl(prompt())) },
            )
            DropdownMenuItem(
                text = { Text("Open in Claude") },
                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
                onClick = { open = false; Ask.open(ctx, Ask.claudeUrl(prompt())) },
            )
        }
    }
}
