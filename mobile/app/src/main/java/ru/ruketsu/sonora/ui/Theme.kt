package ru.ruketsu.sonora.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.setValue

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

private fun hex(s: String) = Color(android.graphics.Color.parseColor(s))

/** Палитра из shared/themes.json; у новогодней темы свой акцент. */
private fun palette(t: ThemeDef, accent: Color): Palette =
    Palette(hex(t.bg), hex(t.bg2), hex(t.bg3), hex(t.text), hex(t.muted), t.accent?.let(::hex) ?: accent, hex(t.accent2), t.light)

val LocalPalette = staticCompositionLocalOf {
    Palette(Color(0xFF0F0E14), Color(0xFF16141E), Color(0xFF1F1C2A), Color(0xFFECEBF2), Color(0xFF8F8BA3), Color(0xFF8B6CFF), Color(0xFF3FD0C9), false)
}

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
    val def = Prefs.theme(theme)
    val p = palette(def, accent)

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
    CompositionLocalProvider(LocalPalette provides p, LocalDensity provides Density(d.density * (if (ui.scale > 0f) ui.scale else Prefs.autoScale(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp)), d.fontScale)) {
        MaterialTheme(colorScheme = scheme) {
            Surface(color = p.bg, contentColor = p.text) {
                androidx.compose.foundation.layout.Box {
                    content()
                    if (def.snow && ui.snow) Snow()
                }
            }
        }
    }
}

/** Снегопад поверх приложения (новогодняя тема); касания проходят насквозь. */
@Composable
private fun Snow() {
    data class Flake(var x: Float, var y: Float, val r: Float, val v: Float, var phase: Float)
    val flakes = androidx.compose.runtime.remember {
        List(70) { Flake(Math.random().toFloat(), Math.random().toFloat(), 1.5f + Math.random().toFloat() * 3.5f, 0.0006f + Math.random().toFloat() * 0.0012f, Math.random().toFloat() * 6.28f) }
    }
    var tick by androidx.compose.runtime.remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                val dt = if (last == 0L) 1f else ((now - last) / 16_000_000f).coerceAtMost(3f)
                last = now
                for (f in flakes) {
                    f.y += f.v * dt
                    f.phase += 0.01f * dt
                    f.x += kotlin.math.sin(f.phase) * 0.0006f * dt
                    if (f.y > 1.02f) { f.y = -0.02f; f.x = Math.random().toFloat() }
                }
                tick = now
            }
        }
    }
    androidx.compose.foundation.Canvas(androidx.compose.ui.Modifier.fillMaxSize()) {
        tick // перерисовка на каждом кадре
        for (f in flakes) {
            drawCircle(Color.White.copy(alpha = 0.35f + f.r / 10f), radius = f.r, center = androidx.compose.ui.geometry.Offset(f.x * size.width, f.y * size.height))
        }
    }
}
