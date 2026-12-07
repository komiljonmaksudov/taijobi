package com.taijobi.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/*
 * The floating bar: every action sits at the bottom, where the thumb is
 * (after Eigenheim's and wimg's bar). Screens put a title at the top and
 * nothing to press there.
 */

private val BarHeight = 60.dp
private val BarGap = 12.dp

/** Bottom padding for a screen's scrolling content, so its last row clears the bar. */
@Composable
fun barPadding(): PaddingValues =
    PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight + BarGap + 24.dp)

/** The pill itself, for a screen that lays it out in a column (Ask). */
@Composable
fun BarSurface(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(BarHeight / 2),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, bottom = BarGap).fillMaxWidth().height(BarHeight),
    ) {
        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

/** The bar floating over a screen: above the gesture area, and above the keyboard while it is up. */
@Composable
fun BoxScope.FloatingBar(content: @Composable RowScope.() -> Unit) {
    Box(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))) {
        BarSurface(content = content)
    }
}

/** A round icon button in the bar; [selected] fills it (the place you are in). */
@Composable
fun BarIcon(icon: ImageVector, label: String, selected: Boolean = false, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(48.dp),
        colors = if (selected) IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) else IconButtonDefaults.iconButtonColors(),
        shape = CircleShape,
    ) { Icon(icon, label) }
}

/** The screen's one main action, at the bar's right end. */
@Composable
fun BarAction(text: String, icon: ImageVector, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.height(48.dp), contentPadding = PaddingValues(horizontal = 18.dp)) {
        Icon(icon, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.titleSmall)
    }
}

/** Pushes what follows to the bar's right end. */
@Composable
fun RowScope.BarFill() = Spacer(Modifier.weight(1f))
