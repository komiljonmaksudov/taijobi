package com.taijobi.app.ui.stub

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The paper the stub screens sit on (lookup sheet, entry), and their bar. */
object Paper {
    fun ground(dark: Boolean) = if (dark) Color(0xFF1C1B19) else Color(0xFFF4EFE6)
    fun bar(dark: Boolean) = if (dark) Color(0xFF2B2926) else Color(0xFFFFFCF6)
    fun chip(dark: Boolean) = if (dark) Color(0xFF35322D) else Color(0xFFE6DECF)
}

/** The pill bar on paper: icons on the left, one action at the right end. */
@Composable
fun PaperBar(dark: Boolean, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(30.dp),
        color = Paper.bar(dark),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 2.dp,
        modifier = modifier.fillMaxWidth().height(60.dp),
    ) {
        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

/** The bar's action: Save, Add place, or the stub's number in typewriter type. */
@Composable
fun BarText(text: String, icon: ImageVector, mono: Boolean = false, onClick: () -> Unit) {
    TextButton(onClick = onClick, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
        Icon(icon, null, Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, fontFamily = if (mono) StubFonts.mono else StubFonts.inter, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
    }
}
