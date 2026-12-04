package ru.ruketsu.sonora.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Accent = Color(0xFF8B6CFF)
val Accent2 = Color(0xFF3FD0C9)
val Danger = Color(0xFFFF5C7A)
val Muted = Color(0xFF8F8BA3)
val Bg = Color(0xFF0F0E14)
val Bg2 = Color(0xFF16141E)
val Bg3 = Color(0xFF1F1C2A)

private val scheme = darkColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    secondary = Accent2,
    background = Bg,
    onBackground = Color(0xFFECEBF2),
    surface = Bg2,
    onSurface = Color(0xFFECEBF2),
    surfaceVariant = Bg3,
    onSurfaceVariant = Muted,
    surfaceContainer = Bg2,
    surfaceContainerHigh = Bg3,
    surfaceContainerHighest = Bg3,
    error = Danger,
)

@Composable
fun SonoraTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme) {
        // Surface задаёт светлый цвет текста по умолчанию для всего, что вне карточек и списков.
        Surface(color = Bg, contentColor = scheme.onBackground, content = content)
    }
}
