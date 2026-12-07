package com.taijobi.app.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily

// Design: Gramophone round 2 — neutral surfaces, one accent (Material You
// where the phone has it), Roboto for text, a serif for CJK headwords.

private val Light = lightColorScheme(
    primary = Color(0xFF2C5AA8), onPrimary = Color.White,
    background = Color(0xFFF9F8F6), surface = Color(0xFFF9F8F6),
    surfaceContainer = Color(0xFFF1EFEC), surfaceContainerHigh = Color(0xFFEAE7E3),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFAFC6FF), onPrimary = Color(0xFF0E2A5C),
    background = Color(0xFF131313), surface = Color(0xFF131313),
    surfaceContainer = Color(0xFF1E1E1E), surfaceContainerHigh = Color(0xFF282828),
)

val Serif = FontFamily.Serif

@Composable
fun TaijobiTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(ctx)
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
