package com.sniffbrowser.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Background = Color(0xFF0D0D0D)
val Surface = Color(0xFF1A1A1A)
val Border = Color(0xFF2C2C2C)
val Accent = Color(0xFFFFC107)
val SecondaryText = Color(0xFFA0A0A0)

private val DarkColors = darkColorScheme(
    primary = Accent,
    onPrimary = Background,
    background = Background,
    onBackground = Color.White,
    surface = Surface,
    onSurface = Color.White,
    surfaceVariant = Border,
    onSurfaceVariant = SecondaryText,
    secondary = Accent,
)

@Composable
fun SniffBrowserTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, content = content)
}
