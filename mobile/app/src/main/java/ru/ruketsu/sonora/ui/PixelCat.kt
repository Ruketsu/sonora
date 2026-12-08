package ru.ruketsu.sonora.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private fun hex(s: String) = Color(android.graphics.Color.parseColor(s))

/**
 * Пиксельный питомец: стиль, цвет, эмоция и шапка — из настроек (или переданные явно).
 * Карты, эмоции и шапки — общий с ПК файл shared/cats.json; глаза — отдельно, чтобы
 * питомец моргал (только с обычной эмоцией). [pick] — тап открывает выбор эмоции и шапки.
 */
@Composable
fun PixelCat(
    size: Dp = 96.dp,
    modifier: Modifier = Modifier,
    style: String? = null,
    color: String? = null,
    emotion: String? = null,
    hat: String? = null,
    pick: Boolean = false,
) {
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
    val emo = emotion ?: prefs.emotion
    val face = if (emo != "normal") s.faces[emo] else null
    val hatMap = data.hats.firstOrNull { it.id == (hat ?: prefs.hat) }?.map.orEmpty()

    var blink by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3800)
            blink = true
            delay(160)
            blink = false
        }
    }
    var picking by remember { mutableStateOf(false) }

    val w = s.map.first().length
    val cx = s.head.getOrNull(0) ?: (w / 2)
    val top = s.head.getOrNull(1) ?: 0
    val hx = cx - (hatMap.firstOrNull()?.length ?: 0) / 2
    val hy = top - hatMap.size + 1
    // Шапка может выступать над картой — сдвигаем рисунок вниз на её высоту.
    val off = if (hatMap.isNotEmpty()) maxOf(0, -hy) else 0
    val h = s.map.size + off

    val m = if (pick) modifier.clickable { picking = true } else modifier
    Canvas(m.size(size, size * h.toFloat() / w)) {
        val px = this.size.width / w
        val cell = Size(px + 0.5f, px + 0.5f) // +0.5 — без щелей между пикселями
        fun dot(x: Int, y: Int, c: Char) { colors[c]?.let { drawRect(it, Offset(x * px, (y + off) * px), cell) } }
        val erased = face.orEmpty().filter { it[2].content == "-" }.map { it[0].content.toInt() to it[1].content.toInt() }.toSet()
        s.map.forEachIndexed { y, row -> row.forEachIndexed { x, c -> if ((x to y) !in erased) dot(x, y, c) } }
        if (s.eyes.isNotEmpty()) {
            if (blink && face == null) {
                s.blink.forEach { (x, y) -> dot(x, y, 'E') }
            } else {
                s.eyes.forEach { e -> dot(e[0].content.toInt(), e[1].content.toInt(), e[2].content[0]) }
            }
        }
        // Эмоция — и у питомцев без глаз (спящий котик).
        face?.forEach { f -> dot(f[0].content.toInt(), f[1].content.toInt(), f[2].content[0]) }
        hatMap.forEachIndexed { y, row -> row.forEachIndexed { x, c -> dot(hx + x, hy + y, c) } }
    }
    if (picking) PetPickerDialog { picking = false }
}

/** Выбор эмоции и шапки питомца. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PetPickerDialog(onClose: () -> Unit) {
    val prefs by Prefs.cat.collectAsState()
    val data = Prefs.cats
    val style = data.styles.firstOrNull { it.id == prefs.style } ?: data.styles.first()
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Готово") } },
        title = { Text("Питомец") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { PixelCat(110.dp) }
                Text("Эмоция", fontWeight = FontWeight.SemiBold)
                val moods = style.moods.ifEmpty { data.emotions }
                if (moods.size <= 1) {
                    Text("У этого питомца нет эмоций.", color = Muted, fontSize = 13.sp)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        moods.forEach { e ->
                            PetOption(e.name, prefs.emotion == e.id, { Prefs.setCat(prefs.copy(emotion = e.id)) }) {
                                PixelCat(44.dp, emotion = e.id, hat = "none")
                            }
                        }
                    }
                }
                Text("Шапка", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    data.hats.forEach { hOpt ->
                        PetOption(hOpt.name, prefs.hat == hOpt.id, { Prefs.setCat(prefs.copy(hat = hOpt.id)) }) {
                            PixelCat(44.dp, emotion = "normal", hat = hOpt.id)
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun PetOption(name: String, on: Boolean, onClick: () -> Unit, pet: @Composable () -> Unit) {
    Column(
        Modifier.width(72.dp).clip(RoundedCornerShape(12.dp)).background(Bg3)
            .border(2.dp, if (on) Accent else Color.Transparent, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        pet()
        Text(name, fontSize = 11.sp, color = if (on) Accent else Muted, maxLines = 1)
    }
}
