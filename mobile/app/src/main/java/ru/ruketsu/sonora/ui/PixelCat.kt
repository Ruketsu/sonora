package ru.ruketsu.sonora.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private fun hex(s: String) = Color(android.graphics.Color.parseColor(s))

/**
 * Пиксельный котик: стиль и цвет — из настроек (или переданные явно).
 * Карты — общий с ПК файл shared/cats.json; глаза — отдельно, чтобы котик моргал.
 */
@Composable
fun PixelCat(size: Dp = 96.dp, modifier: Modifier = Modifier, style: String? = null, color: String? = null) {
    val prefs by Prefs.cat.collectAsState()
    val data = Prefs.cats
    val s = data.styles.firstOrNull { it.id == (style ?: prefs.style) } ?: data.styles.first()
    val pal = data.palettes.firstOrNull { it.id == (color ?: prefs.color) } ?: data.palettes.first()
    val colors = remember(s.id, pal.id) {
        buildMap {
            data.fixed.forEach { (k, v) -> put(k[0], hex(v)) }
            put('P', hex(pal.P)); put('L', hex(pal.L)); put('D', hex(pal.D)); put('O', hex(pal.O))
        }
    }
    var blink by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3800)
            blink = true
            delay(160)
            blink = false
        }
    }
    val w = s.map.first().length
    val h = s.map.size
    Canvas(modifier.size(size, size * h.toFloat() / w)) {
        val px = this.size.width / w
        val cell = Size(px + 0.5f, px + 0.5f) // +0.5 — без щелей между пикселями
        s.map.forEachIndexed { y, row ->
            row.forEachIndexed { x, c -> colors[c]?.let { drawRect(it, Offset(x * px, y * px), cell) } }
        }
        if (s.eyes.isEmpty()) return@Canvas
        if (blink) {
            s.blink.forEach { (x, y) -> drawRect(colors.getValue('E'), Offset(x * px, y * px), cell) }
        } else {
            s.eyes.forEach { e ->
                val x = e[0].content.toInt()
                val y = e[1].content.toInt()
                colors[e[2].content[0]]?.let { drawRect(it, Offset(x * px, y * px), cell) }
            }
        }
    }
}
