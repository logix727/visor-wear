package com.logix727.visorwear.wear

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.dynamicColorScheme

/** Wear OS Material 3 Expressive with the watch's dynamic (wallpaper / watch-face) colors when available. */
@Composable
fun VisorWatchTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dynamic = dynamicColorScheme(context)
    if (dynamic != null) MaterialTheme(colorScheme = dynamic, content = content) else MaterialTheme(content = content)
}
