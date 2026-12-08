package ru.ruketsu.sonora.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat

/** Цвета текущей темы. Читаются через геттеры ниже (Accent, Bg, Muted…). */
data class Palette(
    val bg: Color,
    val bg2: Color,
    val bg3: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val accent2: Color,
    val light: Boolean,
)

private fun palette(theme: String, accent: Color): Palette = when (theme) {
    "light" -> Palette(Color(0xFFF6F5FA), Color(0xFFFFFFFF), Color(0xFFECEAF3), Color(0xFF1B1924), Color(0xFF6B6780), accent, Color(0xFF149E97), true)
    "oled" -> Palette(Color(0xFF000000), Color(0xFF09090C), Color(0xFF141319), Color(0xFFECEBF2), Color(0xFF8F8BA3), accent, Color(0xFF3FD0C9), false)
    else -> Palette(Color(0xFF0F0E14), Color(0xFF16141E), Color(0xFF1F1C2A), Color(0xFFECEBF2), Color(0xFF8F8BA3), accent, Color(0xFF3FD0C9), false)
}

val LocalPalette = staticCompositionLocalOf { palette("dark", Color(0xFF8B6CFF)) }

val Accent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent
val Accent2: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent2
val Muted: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.muted
val Bg: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.bg
val Bg2: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.bg2
val Bg3: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.bg3
val Danger = Color(0xFFFF5C7A)

@Composable
fun SonoraTheme(content: @Composable () -> Unit) {
    val ui by Prefs.ui.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val theme = if (ui.theme == "system") (if (systemDark) "dark" else "light") else ui.theme
    val accent = Color(Prefs.ACCENTS.firstOrNull { it.id == ui.accent }?.color ?: 0xFF8B6CFF)
    val p = palette(theme, accent)

    val scheme = if (p.light) {
        lightColorScheme(
            primary = p.accent, onPrimary = Color.White, secondary = p.accent2, background = p.bg, onBackground = p.text,
            surface = p.bg2, onSurface = p.text, surfaceVariant = p.bg3, onSurfaceVariant = p.muted,
            surfaceContainer = p.bg2, surfaceContainerHigh = p.bg3, surfaceContainerHighest = p.bg3, error = Danger,
        )
    } else {
        darkColorScheme(
            primary = p.accent, onPrimary = Color.White, secondary = p.accent2, background = p.bg, onBackground = p.text,
            surface = p.bg2, onSurface = p.text, surfaceVariant = p.bg3, onSurfaceVariant = p.muted,
            surfaceContainer = p.bg2, surfaceContainerHigh = p.bg3, surfaceContainerHighest = p.bg3, error = Danger,
        )
    }

    // Значки статус-бара: тёмные на светлой теме, светлые на тёмной.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = p.light
                isAppearanceLightNavigationBars = p.light
            }
        }
    }

    // Размер интерфейса: масштабируем плотность (и шрифты вместе с ней).
    val d = LocalDensity.current
    CompositionLocalProvider(LocalPalette provides p, LocalDensity provides Density(d.density * ui.scale, d.fontScale)) {
        MaterialTheme(colorScheme = scheme) {
            Surface(color = p.bg, contentColor = p.text, content = content)
        }
    }
}
