package ru.ruketsu.sonora.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.drawscope.rotate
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
/** Значки и текст поверх фона темы: белые на тёмной, тёмные на светлой. */
val Ink: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.let { if (it.light) it.text else Color.White }
val InkSoft: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.let { if (it.light) it.text.copy(alpha = 0.75f) else Color(0xFFD6D2E6) }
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
                    if (def.fx != null && ui.snow) SeasonFx(def.fx)
                }
            }
        }
    }
}


/** Анимация сезонной темы поверх приложения; касания проходят насквозь. */
@Composable
private fun SeasonFx(fx: String) {
    class Pt(var x: Float, var y: Float, var r: Float, var v: Float, var phase: Float, var rot: Float, val spin: Float, val color: Color)
    val leafColors = listOf(Color(0xFFE0782F), Color(0xFFD9A441), Color(0xFFC2452D), Color(0xFFA8612A))
    fun rnd() = Math.random().toFloat()
    fun make(top: Boolean) = Pt(
        rnd(), if (top) -0.02f else rnd(),
        when (fx) { "snow" -> 1.5f + rnd() * 3.5f; "fireflies" -> 2f + rnd() * 2f; else -> 6f + rnd() * 6f },
        when (fx) { "rain" -> 0.012f + rnd() * 0.008f; "fireflies" -> 0.0002f + rnd() * 0.0003f; "snow" -> 0.0006f + rnd() * 0.0012f; else -> 0.0008f + rnd() * 0.001f },
        rnd() * 6.28f, rnd() * 6.28f, (rnd() - 0.5f) * 0.05f,
        when (fx) {
            "leaves" -> leafColors[(rnd() * leafColors.size).toInt().coerceAtMost(leafColors.size - 1)]
            "petals" -> if (rnd() < 0.5f) Color(0xFFF7A8C4) else Color(0xFFFBC9DA)
            "fireflies" -> Color(0xFFFFD76A)
            else -> Color.White
        },
    )
    val pts = androidx.compose.runtime.remember(fx) { MutableList(when (fx) { "snow" -> 70; "rain" -> 80; "fireflies" -> 24; else -> 34 }) { make(false) } }
    var tick by androidx.compose.runtime.remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    androidx.compose.runtime.LaunchedEffect(fx) {
        var last = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                val dt = if (last == 0L) 1f else ((now - last) / 16_000_000f).coerceAtMost(3f)
                last = now
                for (i in pts.indices) {
                    val p = pts[i]
                    p.phase += 0.01f * dt
                    p.rot += p.spin * dt
                    if (fx == "fireflies") {
                        p.y -= p.v * dt
                        p.x += kotlin.math.sin(p.phase * 1.3f) * 0.0008f * dt
                        if (p.y < -0.02f) pts[i] = make(false).also { it.y = 1.02f }
                    } else if (fx == "rain") {
                        p.y += p.v * dt
                        p.x -= p.v * 0.18f * dt
                        if (p.y > 1.05f) pts[i] = make(true).also { it.x = rnd() * 1.2f }
                    } else {
                        p.y += p.v * dt
                        p.x += kotlin.math.sin(p.phase) * (if (fx == "snow") 0.0006f else 0.0012f) * dt
                        if (p.y > 1.02f) pts[i] = make(true)
                    }
                }
                tick = now
            }
        }
    }
    androidx.compose.foundation.Canvas(androidx.compose.ui.Modifier.fillMaxSize()) {
        tick // перерисовка на каждом кадре
        for (p in pts) {
            val c = androidx.compose.ui.geometry.Offset(p.x * size.width, p.y * size.height)
            when (fx) {
                "snow" -> drawCircle(Color.White.copy(alpha = 0.35f + p.r / 10f), p.r, c)
                "rain" -> {
                    val len = p.v * size.height * 2.2f
                    drawLine(
                        Color(0xFFA9C7DD).copy(alpha = 0.25f + (p.v - 0.012f) * 15f),
                        c,
                        androidx.compose.ui.geometry.Offset(c.x + len * 0.18f, c.y - len),
                        strokeWidth = 2.5f,
                    )
                }
                "fireflies" -> {
                    val glow = 0.35f + 0.65f * kotlin.math.abs(kotlin.math.sin(p.phase * 2f))
                    drawCircle(p.color.copy(alpha = glow * 0.25f), p.r * 4f, c)
                    drawCircle(p.color.copy(alpha = glow), p.r, c)
                }
                else -> rotate(Math.toDegrees(p.rot.toDouble()).toFloat(), c) {
                    if (fx == "petals") {
                        drawOval(p.color.copy(alpha = 0.85f), androidx.compose.ui.geometry.Offset(c.x - p.r, c.y - p.r * 0.55f), androidx.compose.ui.geometry.Size(p.r * 2, p.r * 1.1f))
                    } else {
                        val path = androidx.compose.ui.graphics.Path().apply {
                            moveTo(c.x, c.y - p.r)
                            quadraticTo(c.x + p.r * 0.8f, c.y, c.x, c.y + p.r)
                            quadraticTo(c.x - p.r * 0.8f, c.y, c.x, c.y - p.r)
                        }
                        drawPath(path, p.color.copy(alpha = 0.85f))
                    }
                }
            }
        }
    }
}
