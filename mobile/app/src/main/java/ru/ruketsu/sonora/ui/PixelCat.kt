package ru.ruketsu.sonora.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
import ru.ruketsu.sonora.player.PetLive.Mood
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
    /** Живёт под музыку: танцует, качается, дремлет. */
    live: Boolean = false,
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
    val alive = live && prefs.live
    val moodNow by ru.ruketsu.sonora.player.PetLive.mood.collectAsState()
    val mood = if (alive) moodNow else Mood.IDLE
    val hop = remember { Animatable(0f) }
    if (alive) {
        androidx.lifecycle.compose.LifecycleStartEffect(Unit) {
            ru.ruketsu.sonora.player.PetLive.attach()
            onStopOrDispose { ru.ruketsu.sonora.player.PetLive.detach() }
        }
        LaunchedEffect(Unit) {
            ru.ruketsu.sonora.player.PetLive.beat.collect {
                launch {
                    delay(180) // звук доходит до динамика чуть позже, чем до питомца
                    hop.animateTo(1f, tween(95))
                    hop.animateTo(0f, tween(140))
                }
            }
        }
    }
    // Покачивание и дыхание: 0…1…0. Не нужно — не крутим кадры зря.
    val swing = if (mood == Mood.CALM || mood == Mood.SLEEP || mood == Mood.JOY) {
        rememberInfiniteTransition(label = "pet").animateFloat(
            0f, 1f, infiniteRepeatable(tween(if (mood == Mood.JOY) 380 else 2600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "swing",
        )
    } else null
    val emo = emotion ?: when (mood) {
        Mood.SLEEP -> "sleep"
        Mood.JOY -> "love"
        else -> prefs.emotion
    }
    val face = if (emo != "normal") s.faces[emo] else null
    val hatDef = data.hats.firstOrNull { it.id == (hat ?: prefs.hat) }
    val hatMap = hatDef?.map.orEmpty()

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
    val hy = top - hatMap.size + 1 + (hatDef?.down ?: 0)
    // Шапка может выступать над картой — сдвигаем рисунок вниз на её высоту.
    val off = if (hatMap.isNotEmpty()) maxOf(0, -hy) else 0
    val h = s.map.size + off

    val m = (if (pick) modifier.clickable(remember { MutableInteractionSource() }, null) { picking = true } else modifier).graphicsLayer {
        if (!alive) return@graphicsLayer
        transformOrigin = TransformOrigin(0.5f, 1f)
        val k = swing?.value ?: 0f
        when (mood) {
            Mood.CALM -> rotationZ = -5f + 10f * k
            Mood.SLEEP -> scaleY = 1f - 0.05f * k
            Mood.JOY -> { translationY = -this.size.height * 0.16f * k; rotationZ = 4f * k }
            else -> { translationY = -this.size.height * 0.13f * hop.value; scaleY = 0.97f + 0.06f * hop.value }
        }
    }
    if (alive && size > 60.dp && (mood == Mood.DANCE || mood == Mood.CALM)) Notes(size, mood == Mood.DANCE)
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

/** Нотки рядом с крупным питомцем. */
@Composable
private fun Notes(size: Dp, two: Boolean) {
    val t by rememberInfiniteTransition(label = "notes").animateFloat(0f, 1f, infiniteRepeatable(tween(if (two) 2400 else 4500, easing = LinearEasing)), label = "note")
    Box(Modifier.size(size)) {
        @Composable
        fun note(s: String, x: Dp, shift: Float) = Text(
            s, color = Accent2, fontWeight = FontWeight.Bold, fontSize = 18.sp,
            modifier = Modifier.offset(x, size * 0.3f).graphicsLayer {
                val k = (t + shift) % 1f
                translationY = -46.dp.toPx() * k
                translationX = 12.dp.toPx() * k
                rotationZ = 14f * k
                alpha = if (k < 0.25f) k * 4 else (1f - k) * 1.3f
            },
        )
        note("♪", size, 0f)
        if (two) note("♫", (-14).dp, 0.5f)
    }
}

private fun hoursText(n: Int) = "$n " + when {
    n % 10 == 1 && n % 100 != 11 -> "час"
    n % 10 in 2..4 && n % 100 !in 12..14 -> "часа"
    else -> "часов"
}

/** Сколько наслушано и сколько осталось до следующей шапки. */
@Composable
private fun HatProgress() {
    val l by Prefs.listened.collectAsState()
    val hours = (l.first / 3600).toInt()
    val next = Prefs.cats.hats.filter { it.hours > 0 && !Prefs.hatOpen(it) }.minByOrNull { it.hours }
    if (next == null) {
        Text("Наслушано ${hoursText(hours)} — все шапки за часы открыты", color = Muted, fontSize = 12.sp)
        return
    }
    val left = maxOf(1, kotlin.math.ceil(next.hours - l.first / 3600.0).toInt())
    Text("До «${if (next.secret) "???" else next.name}» — ${hoursText(left)}", fontSize = 13.sp)
    androidx.compose.material3.LinearProgressIndicator({ (l.first / 3600f / next.hours).coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = Accent, trackColor = Bg3)
    Text("Наслушано ${hoursText(hours)}", color = Muted, fontSize = 12.sp)
}

/** «Новая шапка!» — над плеером, само исчезает. */
@Composable
fun HatToast() {
    val won by Prefs.freshHats.collectAsState()
    LaunchedEffect(Unit) { delay(4000); Prefs.checkHats() }
    LaunchedEffect(won) {
        if (won.isEmpty()) return@LaunchedEffect
        delay(15_000)
        Prefs.hideFreshHats()
    }
    val last = won.lastOrNull() ?: return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(Bg3).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PixelCat(40.dp, hat = last.id, emotion = "happy")
        Column(Modifier.weight(1f)) {
            Text(if (won.size > 1) "Новые шапки!" else "Новая шапка!", fontWeight = FontWeight.Bold)
            Text(won.joinToString(", ") { it.name } + " — за музыку вместе", color = Muted, fontSize = 12.sp, maxLines = 2)
        }
        TextButton(onClick = { Prefs.setCat(Prefs.cat.value.copy(hat = last.id)); Prefs.hideFreshHats() }) { Text("Надеть") }
        TextButton(onClick = { Prefs.hideFreshHats() }) { Text("✕", color = Muted) }
    }
}

/** Выбор эмоции и шапки питомца. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PetPickerDialog(onClose: () -> Unit) {
    val prefs by Prefs.cat.collectAsState()
    val data = Prefs.cats
    LaunchedEffect(Unit) { Prefs.checkHats() }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Готово") } },
        title = { Text("Питомец") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { PixelCat(110.dp) }
                Text("Эмоция", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    data.emotions.forEach { e ->
                        PetOption(e.name, prefs.emotion == e.id, { Prefs.setCat(prefs.copy(emotion = e.id)) }) {
                            PixelCat(44.dp, emotion = e.id, hat = "none")
                        }
                    }
                }
                Text("Шапка", fontWeight = FontWeight.SemiBold)
                HatProgress()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    data.hats.forEach { hOpt ->
                        val open = Prefs.hatOpen(hOpt, prefs)
                        val hidden = hOpt.secret && !open
                        val note = when {
                            !hOpt.prize -> null
                            open -> "награда"
                            hidden -> "секрет"
                            hOpt.hours > 0 -> hoursText(hOpt.hours)
                            else -> "${hOpt.nights} ночей подряд"
                        }
                        PetOption(if (hidden) "???" else hOpt.name, prefs.hat == hOpt.id, { if (open) Prefs.setCat(prefs.copy(hat = hOpt.id)) }, open, note) {
                            if (hidden) Text("?", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Muted)
                            else PixelCat(44.dp, emotion = "normal", hat = hOpt.id)
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun PetOption(name: String, on: Boolean, onClick: () -> Unit, open: Boolean = true, note: String? = null, pet: @Composable () -> Unit) {
    Column(
        Modifier.width(72.dp).graphicsLayer { alpha = if (open) 1f else 0.45f }.clip(RoundedCornerShape(12.dp)).background(Bg3)
            .border(2.dp, if (on) Accent else Color.Transparent, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        pet()
        Text(name, fontSize = 11.sp, color = if (on) Accent else Muted, maxLines = 1)
        if (note != null) Text(note, fontSize = 9.sp, lineHeight = 11.sp, color = Muted, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
