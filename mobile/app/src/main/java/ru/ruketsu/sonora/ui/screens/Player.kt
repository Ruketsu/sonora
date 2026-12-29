package ru.ruketsu.sonora.ui.screens

import ru.ruketsu.sonora.ui.rounded
import androidx.compose.ui.graphics.luminance
import coil3.toBitmap
import coil3.request.allowHardware
import ru.ruketsu.sonora.data.coverUrl
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch

import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.filled.Mic
import ru.ruketsu.sonora.data.Track

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import ru.ruketsu.sonora.data.Downloads
import ru.ruketsu.sonora.data.Lyrics
import ru.ruketsu.sonora.data.Ym
import ru.ruketsu.sonora.data.artistNames
import ru.ruketsu.sonora.data.fmtTime
import ru.ruketsu.sonora.data.isLocal
import ru.ruketsu.sonora.data.isYa
import ru.ruketsu.sonora.data.text
import ru.ruketsu.sonora.player.PlayerHub
import ru.ruketsu.sonora.player.Sleep
import ru.ruketsu.sonora.ui.Accent
import ru.ruketsu.sonora.ui.Accent2
import ru.ruketsu.sonora.ui.Bg
import ru.ruketsu.sonora.ui.Bg2
import ru.ruketsu.sonora.ui.Danger
import ru.ruketsu.sonora.ui.LocalNav
import ru.ruketsu.sonora.ui.Ink
import ru.ruketsu.sonora.ui.InkSoft
import ru.ruketsu.sonora.ui.Muted
import ru.ruketsu.sonora.ui.Routes
import ru.ruketsu.sonora.ui.TrackCover

// ---------- мини-плеер ----------

@Composable
fun MiniPlayer(onOpen: () -> Unit) {
    val t by PlayerHub.current.collectAsState()
    val playing by PlayerHub.playing.collectAsState()
    val buffering by PlayerHub.buffering.collectAsState()
    val pos by PlayerHub.position.collectAsState()
    val dur by PlayerHub.duration.collectAsState()
    val track = t ?: return
    // Смещение меняем синхронно: корутина на каждый сдвиг пальца могла сработать уже
    // после отпускания и оборвать анимацию возврата — плеер «застревал» на полпути.
    val shift = remember { mutableFloatStateOf(0f) }
    val lift = remember { mutableFloatStateOf(0f) }
    val hDrag = rememberDraggableState { d -> shift.floatValue += d }
    val vDrag = rememberDraggableState { d -> lift.floatValue = (lift.floatValue + d).coerceIn(-200f, 0f) }
    Column(
        Modifier
            .background(Bg2)
            .draggable(vDrag, Orientation.Vertical, onDragStopped = { v ->
                if (lift.floatValue < -60f || v < -1200f) onOpen()
                lift.animateTo(0f, spring())
            })
            .draggable(hDrag, Orientation.Horizontal, onDragStopped = { v ->
                val w = 300f
                when {
                    shift.floatValue < -w / 2 || v < -1500f -> { shift.animateTo(-900f, tween(140)); PlayerHub.next(); shift.floatValue = 900f; shift.animateTo(0f, tween(180)) }
                    shift.floatValue > w / 2 || v > 1500f -> { shift.animateTo(900f, tween(140)); PlayerHub.prev(); shift.floatValue = -900f; shift.animateTo(0f, tween(180)) }
                    else -> shift.animateTo(0f, spring())
                }
            })
            .graphicsLayer { translationY = lift.floatValue / 3 }
            .clickable(onClick = onOpen),
    ) {
        LinearProgressIndicator(
            progress = { if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth().height(2.dp),
            color = Accent,
            trackColor = Color.Transparent,
            drawStopIndicator = {},
        )
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp).graphicsLayer {
                translationX = shift.value
                alpha = 1f - (kotlin.math.abs(shift.value) / 900f).coerceIn(0f, 0.8f)
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackCover(track, 44.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text(track.artistNames, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 13.sp)
            }
            IconButton(onClick = { PlayerHub.toggle() }) {
                if (buffering && !playing) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Accent)
                else Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Играть/пауза")
            }
            IconButton(onClick = { PlayerHub.next() }) { Icon(Icons.Default.SkipNext, "Дальше") }
        }
    }
}

// ---------- полноэкранный плеер ----------

private enum class Pane { Cover, Lyrics, Queue }

@Composable
fun PlayerScreen(onClose: () -> Unit) {
    val nav = LocalNav.current
    val t by PlayerHub.current.collectAsState()
    val playing by PlayerHub.playing.collectAsState()
    val buffering by PlayerHub.buffering.collectAsState()
    val pos by PlayerHub.position.collectAsState()
    val dur by PlayerHub.duration.collectAsState()
    val liked by PlayerHub.liked.collectAsState()
    val wave by PlayerHub.wave.collectAsState()
    val own by PlayerHub.own.collectAsState()
    val shuffle by PlayerHub.shuffle.collectAsState()
    val repeat by PlayerHub.repeat.collectAsState()
    val sleep by PlayerHub.sleep.collectAsState()
    val done by Downloads.done.collectAsState()
    var pane by remember { mutableStateOf(Pane.Cover) }
    var dragging by remember { mutableStateOf(false) }
    var dragPos by remember { mutableFloatStateOf(0f) }
    var sleepDialog by remember { mutableStateOf(false) }
    var karaoke by remember { mutableStateOf(false) }

    val track = t
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    // Смахивание вниз: плеер едет за пальцем; дальше порога или резко — закрыть, иначе пружинит назад.
    val pull = remember { mutableFloatStateOf(0f) }
    val closeAt = with(density) { 160.dp.toPx() }
    val pullDrag = rememberDraggableState { d -> pull.floatValue = (pull.floatValue + d).coerceAtLeast(0f) }
    val tint = coverTint(track)
    if (karaoke && track != null) {
        androidx.activity.compose.BackHandler { karaoke = false }
        KaraokeScreen(track, pos, dur, playing) { karaoke = false }
        return
    }
    Column(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = pull.floatValue
                val k = (pull.floatValue / (size.height.coerceAtLeast(1f))).coerceIn(0f, 1f)
                scaleX = 1f - k * 0.08f
                scaleY = 1f - k * 0.08f
                shape = RoundedCornerShape((k * 120).dp)
                clip = pull.floatValue > 0f
            }
            .draggable(
                pullDrag,
                Orientation.Vertical,
                onDragStopped = { v ->
                    if (pull.floatValue > closeAt || v > 2500f) {
                        pull.animateTo(pull.floatValue + 2000f, tween(180))
                        onClose()
                    } else {
                        pull.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow))
                    }
                },
            )
            .background(Bg)
            .background(Brush.verticalGradient(0f to tint, 0.55f to androidx.compose.ui.graphics.lerp(tint, Bg, 0.65f), 1f to Bg))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Default.KeyboardArrowDown, "Свернуть") }
            Text(
                listOfNotNull(
                    wave?.title ?: own,
                    if (track != null && (track.isLocal || done.containsKey(track.id))) "с устройства" else null,
                ).joinToString(" · "),
                color = Accent2,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if ((wave != null || own != null) && PlayerHub.isTrackWave()) IconButton(onClick = { PlayerHub.dropTrackWave() }) {
                Icon(Icons.Default.Close, "Убрать волну по треку", Modifier.size(18.dp), tint = Accent2)
            }
        }

        val coverMode = track != null && pane == Pane.Cover
        // С обложкой блок «обложка + кнопки» стоит по центру экрана, а не прижат к низу.
        if (coverMode) Spacer(Modifier.weight(1f))
        Box(if (coverMode) Modifier.fillMaxWidth() else Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                track == null -> Text("Ничего не играет", color = Muted)
                pane == Pane.Lyrics -> LyricsPane(track.id, pos)
                pane == Pane.Queue -> QueueOrHistory()
                else -> SwipeCover(track)
            }
        }

        if (track != null) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                Column(Modifier.weight(1f)) {
                    ru.ruketsu.sonora.ui.Heading(track.title, 22.sp)
                    Text(
                        track.artistNames,
                        color = Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable {
                            val a = track.artists.firstOrNull()
                            when {
                                a == null || a.name.isBlank() -> {}
                                a.id.isNotBlank() && track.isYa -> { onClose(); nav.navigate(Routes.artist(a.id)) }
                                // У VK и своих файлов нет страницы исполнителя — ищем его по имени.
                                else -> { onClose(); nav.navigate(Routes.search(a.name)) }
                            }
                        },
                    )
                    val subName by PlayerHub.subName.collectAsState()
                    subName[track.id]?.let { Text(if (track.id.startsWith("sp:")) "Играет такой же из $it" else "Недоступен — играет такой же из $it", color = Muted, fontSize = 12.sp, maxLines = 1) }
                    val ad by PlayerHub.ad.collectAsState()
                    if (ad) Text("Реклама Spotify — трек начнётся после неё", color = SP_GREEN, fontSize = 12.sp, maxLines = 1)
                }
                val ownWave by PlayerHub.own.collectAsState()
                if (wave != null || ownWave != null) IconButton(onClick = { if (wave != null) PlayerHub.dislikeCurrent() else PlayerHub.neverPlay(track) }) {
                    Icon(Icons.Default.Block, if (wave != null) "Не рекомендовать" else "Больше не ставить в волне", tint = Muted)
                }
                if (!track.isLocal) {
                    IconButton(onClick = { PlayerHub.toggleLike(track) }) {
                        val on = track.id in liked
                        Icon(if (on) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Мне нравится", tint = if (on) Danger else Muted)
                    }
                }
            }

            val total = (if (dur > 0) dur else track.durationMs ?: 0).coerceAtLeast(1)
            Slider(
                value = if (dragging) dragPos else pos.toFloat().coerceIn(0f, total.toFloat()),
                onValueChange = { dragging = true; dragPos = it },
                onValueChangeFinished = { PlayerHub.seekTo(dragPos.toLong()); dragging = false },
                valueRange = 0f..total.toFloat(),
                colors = SliderDefaults.colors(thumbColor = Ink, activeTrackColor = Ink),
            )
            Row {
                Text(fmtTime(if (dragging) dragPos.toLong() else pos), color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text(fmtTime(total), color = Muted, fontSize = 12.sp)
            }

            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                // «Вперемешку» — крупно и подсвечено, когда включено.
                Box(
                    Modifier.size(46.dp).clip(CircleShape)
                        .background(if (shuffle) Accent.copy(alpha = 0.25f) else Ink.copy(alpha = 0.08f))
                        .clickable(enabled = wave == null && own == null) { PlayerHub.toggleShuffle() },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Default.Shuffle, "Вперемешку", tint = if (shuffle) Accent else if (wave == null && own == null) Ink else Muted) }
                IconButton(onClick = { PlayerHub.prev() }) { Icon(Icons.Default.SkipPrevious, "Назад", Modifier.size(36.dp)) }
                ru.ruketsu.sonora.ui.PlayButton(72.dp, false, { PlayerHub.toggle() }) { ink ->
                    if (buffering && !playing) CircularProgressIndicator(Modifier.size(28.dp), color = ink)
                    else Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Играть/пауза", tint = ink, modifier = Modifier.size(40.dp))
                }
                IconButton(onClick = { PlayerHub.next() }) { Icon(Icons.Default.SkipNext, "Дальше", Modifier.size(36.dp)) }
                IconButton(onClick = { PlayerHub.cycleRepeat() }) {
                    Icon(
                        if (repeat == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        "Повтор",
                        tint = if (repeat != Player.REPEAT_MODE_OFF) Accent else Muted,
                    )
                }
            }
        }

        // Нижний ряд — иконки: текст, очередь, таймер сна, эквалайзер, караоке.
        val eqOn = ru.ruketsu.sonora.player.AudioFx.prefs.collectAsState().value.eqOn
        Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            PaneButton(Icons.Default.Lyrics, "Текст песни", pane == Pane.Lyrics) { pane = if (pane == Pane.Lyrics) Pane.Cover else Pane.Lyrics }
            PaneButton(Icons.AutoMirrored.Filled.QueueMusic, "Очередь", pane == Pane.Queue) { pane = if (pane == Pane.Queue) Pane.Cover else Pane.Queue }
            PaneButton(Icons.Default.Bedtime, "Таймер сна", sleep != null) { sleepDialog = true }
            PaneButton(Icons.Default.GraphicEq, "Эквалайзер", eqOn) { onClose(); nav.navigate(Routes.EQ) }
            PaneButton(Icons.Default.Mic, "Караоке", false) { karaoke = true }
        }
        if (coverMode) Spacer(Modifier.weight(0.7f))
        Spacer(Modifier.height(12.dp))
    }

    if (sleepDialog) SleepDialog(sleep) { sleepDialog = false }
}

/**
 * Цвет фона плеера из обложки: средний по насыщенным точкам, приглушённый под тему, —
 * чтобы белый текст читался на любой картинке. Меняется плавно вместе с треком.
 */
@Composable
private fun coverTint(t: Track?): Color {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val light = Bg.luminance() > 0.5f
    val done by Downloads.done.collectAsState()
    val model: Any? = t?.let { x -> (x.localCover ?: done[x.id]?.cover)?.let { java.io.File(it) } ?: x.coverUrl(100) }
    var target by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(model, light) {
        target = if (model == null) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching {
                val req = coil3.request.ImageRequest.Builder(ctx).data(model).size(48).allowHardware(false).build()
                val bmp = coil3.SingletonImageLoader.get(ctx).execute(req).image?.toBitmap() ?: return@runCatching null
                tintOf(bmp, light)
            }.getOrNull()
        }
    }
    val c by androidx.compose.animation.animateColorAsState(target ?: Bg, tween(700), label = "tint")
    return c
}

private fun tintOf(b: android.graphics.Bitmap, light: Boolean): Color? {
    var r = 0.0; var g = 0.0; var bl = 0.0; var sum = 0.0
    val hsv = FloatArray(3)
    for (y in 0 until b.height step 2) for (x in 0 until b.width step 2) {
        val p = b.getPixel(x, y)
        android.graphics.Color.colorToHSV(p, hsv)
        // Насыщенные и не чёрные точки важнее серого фона.
        val w = 0.02 + hsv[1] * hsv[1] * hsv[2]
        r += android.graphics.Color.red(p) * w; g += android.graphics.Color.green(p) * w; bl += android.graphics.Color.blue(p) * w; sum += w
    }
    if (sum == 0.0) return null
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.RGBToHSL((r / sum).toInt(), (g / sum).toInt(), (bl / sum).toInt(), hsl)
    hsl[1] = if (hsl[1] < 0.08f) hsl[1] else hsl[1].coerceIn(0.3f, 0.6f) // чёрно-белую обложку не красим
    hsl[2] = if (light) 0.82f else 0.27f
    return Color(androidx.core.graphics.ColorUtils.HSLToColor(hsl))
}

@Composable
private fun PaneButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(if (on) Ink.copy(alpha = 0.2f) else Ink.copy(alpha = 0.07f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = if (on) Ink else InkSoft, modifier = Modifier.size(23.dp)) }
}

// ---------- таймер сна ----------

@Composable
private fun SleepButton(sleep: Sleep?, onClick: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(sleep) {
        while (sleep is Sleep.At) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    TextButton(onClick = onClick) {
        Icon(Icons.Default.Bedtime, "Таймер сна", tint = if (sleep != null) Accent else Muted)
        when (sleep) {
            is Sleep.At -> Text(" " + fmtTime((sleep.endsAt - now).coerceAtLeast(0)), color = Accent)
            Sleep.EndOfTrack -> Text(" конец трека", color = Accent)
            null -> {}
        }
    }
}

@Composable
private fun SleepDialog(sleep: Sleep?, onClose: () -> Unit) {
    var custom by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Таймер сна") },
        text = {
            Column {
                listOf(5, 15, 30, 45, 60, 90, 120).forEach { m ->
                    val label = if (m < 60) "через $m мин" else if (m % 60 == 0) "через ${m / 60} ч" else "через ${m / 60} ч ${m % 60} мин"
                    val on = sleep is Sleep.At && sleep.minutes == m
                    Text(
                        label,
                        color = if (on) Accent else Color.Unspecified,
                        fontWeight = if (on) FontWeight.Bold else null,
                        modifier = Modifier.fillMaxWidth().clickable { PlayerHub.setSleep(m); onClose() }.padding(vertical = 10.dp),
                    )
                }
                Text(
                    "в конце трека",
                    color = if (sleep == Sleep.EndOfTrack) Accent else Color.Unspecified,
                    modifier = Modifier.fillMaxWidth().clickable { PlayerHub.setSleep(null, endOfTrack = true); onClose() }.padding(vertical = 10.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        custom,
                        { v -> custom = v.filter { it.isDigit() }.take(3) },
                        label = { Text("Своё, мин") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(enabled = (custom.toIntOrNull() ?: 0) > 0, onClick = { PlayerHub.setSleep(custom.toInt()); onClose() }) { Text("OK") }
                }
                Text("В последние 10 секунд звук плавно затихает.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            if (sleep != null) TextButton(onClick = { PlayerHub.setSleep(null); onClose() }) { Text("Выключить", color = Danger) }
            else TextButton(onClick = onClose) { Text("Закрыть") }
        },
    )
}

// ---------- текст песни ----------

private data class LrcLine(val ms: Long, val text: String)

private fun parseLrc(text: String): List<LrcLine> {
    val re = Regex("""\[(\d+):(\d+(?:\.\d+)?)]""")
    return text.lines().flatMap { raw ->
        val stamps = re.findAll(raw).toList()
        val s = raw.replace(Regex("""\[[^]]*]"""), "").trim()
        stamps.map { m -> LrcLine((m.groupValues[1].toLong() * 60_000 + (m.groupValues[2].toDouble() * 1000).toLong()), s) }
    }.sortedBy { it.ms }
}

@Composable
private fun LyricsPane(trackId: String, pos: Long) {
    val (lyrics, state) = rememberLyrics(trackId)
    when (state) {
        "loading" -> CircularProgressIndicator(color = Accent)
        "none" -> Text("Текста нет", color = Muted)
        "ok" -> {
            val l = lyrics!!
            if (l.synced) {
                val lines = remember(l) { parseLrc(l.text) }
                val cur = lines.indexOfLast { it.ms <= pos + 300 }
                val list = rememberLazyListState()
                LaunchedEffect(cur) { if (cur > 2) list.animateScrollToItem(cur - 2) }
                LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(lines) { i, line ->
                        Text(
                            line.text.ifBlank { "♪" },
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (i == cur) Ink else Muted.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth().clickable { PlayerHub.seekTo(line.ms) }.padding(vertical = 6.dp),
                        )
                    }
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) { item { Text(l.text, fontSize = 16.sp, lineHeight = 26.sp) } }
            }
        }
        else -> Text(state, color = Danger)
    }
}

// ---------- очередь ----------

@Composable
private fun QueuePane() {
    val queue by PlayerHub.queue.collectAsState()
    val index by PlayerHub.index.collectAsState()
    val list = rememberLazyListState()
    LaunchedEffect(Unit) { if (index > 0) list.scrollToItem(index) }
    if (queue.isEmpty()) return Text("Очередь пуста", color = Muted)
    LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
        itemsIndexed(queue) { i, t ->
            Row(
                Modifier.fillMaxWidth().clickable { PlayerHub.playAt(i) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrackCover(t, 40.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(
                        t.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (i == index) Accent else if (i < index) Muted else Color.Unspecified,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(t.artistNames, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 12.sp)
                }
                if (i != index) IconButton(onClick = { PlayerHub.removeAt(i) }) { Icon(Icons.Default.Close, "Убрать", tint = Muted) }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

/** Текст трека: состояние "loading" | "none" | "ok" | текст ошибки. */
@Composable
private fun rememberLyrics(trackId: String): Pair<Lyrics?, String> {
    var lyrics by remember(trackId) { mutableStateOf<Lyrics?>(null) }
    var state by remember(trackId) { mutableStateOf("loading") }
    LaunchedEffect(trackId) {
        val local = Downloads.get(trackId)?.lyrics
        state = try {
            // У своих файлов («local:…») и треков VK текста из сервиса нет.
            lyrics = local ?: if (trackId.startsWith("local:") || trackId.startsWith("vk:") || trackId.startsWith("sc:") || trackId.startsWith("sp:")) null else Ym.lyrics(trackId)
            if (lyrics == null) "none" else "ok"
        } catch (e: Exception) {
            e.text()
        }
    }
    return lyrics to state
}

// ---------- текст на весь экран (караоке) ----------

/**
 * Караоке: размытая обложка на фоне, крупные строки, текущая «заливается»
 * по мере пения; тап по строке — перемотка, «назад» — выход.
 */
@Composable
private fun KaraokeScreen(track: Track, pos: Long, dur: Long, playing: Boolean, onClose: () -> Unit) {
    val (lyrics, state) = rememberLyrics(track.id)
    Box(Modifier.fillMaxSize().background(Color(0xFF0B0912))) {
        // Фон: обложка, сильно размытая (blur работает с Android 12; ниже — просто затемнена).
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = 0.5f }
                .then(if (android.os.Build.VERSION.SDK_INT >= 31) Modifier.blur(60.dp) else Modifier),
        ) { TrackCover(track, 800.dp, rounded(0.dp)) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x8C08060E), Color(0xD908060E)))))

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                TrackCover(track, 48.dp, rounded(8.dp))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(track.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artistNames, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, maxLines = 1)
                }
                IconButton(onClick = { PlayerHub.toggle() }) {
                    Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Пауза", tint = Color.White)
                }
                IconButton(onClick = onClose) { Icon(Icons.Default.KeyboardArrowDown, "Закрыть", tint = Color.White) }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                when (state) {
                    "loading" -> CircularProgressIndicator(color = Accent)
                    "none" -> Text("У этого трека нет текста", color = Color.White.copy(alpha = 0.7f))
                    "ok" -> {
                        val l = lyrics!!
                        if (l.synced) KaraokeLines(parseLrc(l.text), pos, dur)
                        else LazyColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
                            item { Text(l.text, color = Color.White, fontSize = 20.sp, lineHeight = 30.sp) }
                        }
                    }
                    else -> Text(state, color = Danger)
                }
            }
        }
    }
}

@Composable
private fun KaraokeLines(lines: List<LrcLine>, pos: Long, dur: Long) {
    val cur = lines.indexOfLast { it.ms <= pos + 300 }
    val list = rememberLazyListState()
    // Текущая строка держится примерно в трети экрана сверху.
    LaunchedEffect(cur) { if (cur >= 0) list.animateScrollToItem(cur, -250) }
    val fill = if (cur >= 0) {
        val start = lines[cur].ms
        val end = lines.getOrNull(cur + 1)?.ms ?: (if (dur > start) dur else start + 5000)
        ((pos + 300 - start).toFloat() / (end - start).coerceAtLeast(500)).coerceIn(0f, 1f)
    } else 0f
    LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 250.dp, bottom = 400.dp)) {
        itemsIndexed(lines) { i, line ->
            val text = line.text.ifBlank { "♪" }
            val base = Modifier.fillMaxWidth().clickable { PlayerHub.seekTo(line.ms) }.padding(vertical = 8.dp)
            if (i == cur) {
                // Заливка идёт по символам в порядке чтения: при переносе строки
                // сначала закрашивается первая строка, потом вторая, а не все сразу.
                val dim = Color.White.copy(alpha = 0.35f)
                val sung = (text.length * fill).toInt().coerceIn(0, text.length)
                val shown = androidx.compose.ui.text.buildAnnotatedString {
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = Color.White)); append(text.substring(0, sung)); pop()
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = dim)); append(text.substring(sung)); pop()
                }
                Text(
                    shown,
                    style = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 40.sp),
                    modifier = base,
                )
            } else {
                Text(
                    text,
                    color = Color.White.copy(alpha = if (i < cur) 0.4f else 0.25f),
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 36.sp,
                    modifier = base,
                )
            }
        }
    }
}

/** Обложка, которую можно смахнуть: влево — следующий трек, вправо — предыдущий. */
@Composable
private fun SwipeCover(track: Track) = androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
    val side = maxWidth
    val x = remember { mutableFloatStateOf(0f) }
    var width by remember { mutableFloatStateOf(1f) }
    val drag = rememberDraggableState { d -> x.floatValue += d }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .draggable(drag, Orientation.Horizontal, onDragStopped = { v ->
                when {
                    x.floatValue < -width / 4 || v < -1800f -> { x.animateTo(-width * 1.2f, tween(160)); PlayerHub.next(); x.floatValue = width * 1.2f; x.animateTo(0f, tween(220)) }
                    x.floatValue > width / 4 || v > 1800f -> { x.animateTo(width * 1.2f, tween(160)); PlayerHub.prev(); x.floatValue = -width * 1.2f; x.animateTo(0f, tween(220)) }
                    else -> x.animateTo(0f, spring(dampingRatio = 0.6f))
                }
            })
            .graphicsLayer {
                translationX = x.floatValue
                rotationZ = x.floatValue / width * 8f
                alpha = 1f - (kotlin.math.abs(x.floatValue) / width).coerceIn(0f, 0.6f)
            },
    ) { TrackCover(track, side, rounded(20.dp)) }
}

/** Очередь | История (повторы подряд — одна строка с «×N»). */
@Composable
private fun QueueOrHistory() {
    var tab by remember { mutableStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        PickChips(listOf("Очередь", "История"), tab) { tab = it }
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp)) {
            if (tab == 0) QueuePane() else HistoryPane()
        }
    }
}

@Composable
private fun HistoryPane() {
    val current by PlayerHub.current.collectAsState()
    var items by remember { mutableStateOf<List<Triple<Track, Long, Int>>?>(null) }
    LaunchedEffect(current?.id) { items = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ru.ruketsu.sonora.data.Local.history() } }
    val list = items ?: return CircularProgressIndicator(color = Accent)
    if (list.isEmpty()) return Text("Здесь появятся треки, которые вы слушали", color = Muted)
    val day = java.text.SimpleDateFormat("d MMM", java.util.Locale("ru"))
    val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale("ru"))
    val today = day.format(java.util.Date())
    LazyColumn(Modifier.fillMaxSize()) {
        itemsIndexed(list) { _, (t, at, count) ->
            Row(
                Modifier.fillMaxWidth().clickable { PlayerHub.playTracks(listOf(t)) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrackCover(t, 40.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    Text(t.artistNames, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 13.sp)
                }
                val d = java.util.Date(at * 1000)
                Text(
                    (if (count > 1) "×$count  " else "") + if (day.format(d) == today) time.format(d) else day.format(d),
                    color = if (count > 1) Accent else Muted,
                    fontSize = 12.sp,
                )
            }
        }
        item {
            TextButton(onClick = { ru.ruketsu.sonora.data.Local.historyClear(); items = emptyList() }) { Text("Очистить историю") }
        }
    }
}

/** Плавно ведёт значение к цели (для смещений, которые во время жеста меняются синхронно). */
private suspend fun MutableFloatState.animateTo(target: Float, spec: AnimationSpec<Float>) {
    androidx.compose.animation.core.animate(floatValue, target, animationSpec = spec) { v, _ -> floatValue = v }
}
