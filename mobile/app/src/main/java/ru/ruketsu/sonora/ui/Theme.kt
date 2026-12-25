package ru.ruketsu.sonora.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.times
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
    val line: Color,
    /** Текст поверх акцента. */
    val on: Color,
    val def: ThemeDef,
    val look: ThemeLook,
    /** Шрифт заголовков. */
    val head: FontFamily?,
)

private fun hex(s: String) = Color(android.graphics.Color.parseColor(s))

private fun palette(t: ThemeDef, light: Boolean, accent: Color, head: FontFamily?): Palette {
    val l = t.look(light)
    return Palette(hex(l.bg), hex(l.bg2), hex(l.bg3), hex(l.text), hex(l.muted), l.accent?.let(::hex) ?: accent, hex(l.accent2), light, hex(l.line), hex(l.on), t, l, head)
}

val LocalPalette = staticCompositionLocalOf<Palette> { error("Нет темы") }

/** Скругление с учётом темы: у «Манги» и «Пикселя» углы острые, у «Акварели» мягче. */
@Composable
@ReadOnlyComposable
fun rounded(r: Dp) = RoundedCornerShape(r * LocalPalette.current.def.r)

/** Рамка темы. */
@Composable
fun Modifier.themeLine(shape: Shape) = LocalPalette.current.let { border(it.def.bw.dp, it.line, shape) }

/** Заголовок шрифтом темы. */
@Composable
fun Heading(text: String, size: TextUnit, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    val p = LocalPalette.current
    // У рукописных и пиксельных шрифтов есть только одно начертание — жирное рисовалось бы искусственно.
    Text(text, modifier, color, fontSize = size * p.def.fontK, fontFamily = p.head, fontWeight = if (p.head == null) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Кнопка «Играть» в форме и цвете темы. `hero` — большая на главной, иначе — в плеере. */
@Composable
fun PlayButton(size: Dp, hero: Boolean, onClick: () -> Unit, content: @Composable (Color) -> Unit) {
    val p = LocalPalette.current
    val l = p.look
    val shape = RoundedCornerShape(p.def.playR)
    val fill = l.play?.let(::hex) ?: if (hero) Color.White else Ink
    val ink = l.playInk?.let(::hex) ?: if (hero) Color(0xFF121018) else p.bg
    val drop = l.drop?.let(::hex)
    val glow = l.glow?.let(::hex)
    Box(
        Modifier.size(size)
            .drawBehind {
                if (drop != null) {
                    val r = this.size.minDimension * p.def.playR / 100
                    drawRoundRect(drop, Offset(if (p.def.dropX > 0) 4.dp.toPx() else 0f, 4.dp.toPx()), this.size, CornerRadius(r, r))
                }
                if (glow != null) this.size.minDimension.let { drawCircle(Brush.radialGradient(0.4f to glow.copy(alpha = 0.35f), 1f to Color.Transparent, radius = it), it) }
            }
            .then(if (p.light && drop == null) Modifier.shadow(8.dp, shape) else Modifier)
            .clip(shape).background(fill)
            .then(l.playLine?.let { Modifier.border(3.dp, hex(it), shape) } ?: Modifier)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content(ink) }
}

val Accent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent
/** Текст и значки поверх акцента. */
val OnAccent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.on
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
    val accent = Color(Prefs.ACCENTS.firstOrNull { it.id == ui.accent }?.color ?: 0xFF8B6CFF)
    val def = Prefs.theme(ui.theme)
    val assets = LocalContext.current.assets
    val head = remember(def.font) { def.font?.let { FontFamily(Font("fonts/$it.ttf", assets)) } }
    val light = def.light(ui.mode, systemDark)
    val p = remember(def, light, accent, head) { palette(def, light, accent, head) }

    val scheme = if (p.light) {
        lightColorScheme(
            primary = p.accent, onPrimary = p.on, secondaryContainer = p.bg3, onSecondaryContainer = p.text, surfaceContainerLow = p.bg2, surfaceContainerLowest = p.bg, outline = p.line, outlineVariant = p.line, secondary = p.accent2, background = p.bg, onBackground = p.text,
            surface = p.bg2, onSurface = p.text, surfaceVariant = p.bg3, onSurfaceVariant = p.muted,
            surfaceContainer = p.bg2, surfaceContainerHigh = p.bg3, surfaceContainerHighest = p.bg3, error = Danger,
        )
    } else {
        darkColorScheme(
            primary = p.accent, onPrimary = p.on, secondaryContainer = p.bg3, onSecondaryContainer = p.text, surfaceContainerLow = p.bg2, surfaceContainerLowest = p.bg, outline = p.line, outlineVariant = p.line, secondary = p.accent2, background = p.bg, onBackground = p.text,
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
        val shapes = Shapes(rounded(4.dp), rounded(8.dp), rounded(12.dp), rounded(16.dp), rounded(28.dp))
        MaterialTheme(colorScheme = scheme, shapes = shapes) {
            Surface(color = p.bg, contentColor = p.text) { content() }
        }
    }
}
