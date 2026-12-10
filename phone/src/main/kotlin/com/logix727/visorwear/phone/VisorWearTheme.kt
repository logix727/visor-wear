package com.logix727.visorwear.phone

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * Pixel look: Material 3 Expressive (springy motion, expressive shapes) with Material You dynamic
 * color taken from the wallpaper, following the system light/dark setting.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VisorWearTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val scheme = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    MaterialExpressiveTheme(colorScheme = scheme, content = content)
}
