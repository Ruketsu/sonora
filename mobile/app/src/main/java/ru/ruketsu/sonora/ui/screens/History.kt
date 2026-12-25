package ru.ruketsu.sonora.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.ruketsu.sonora.data.Local
import ru.ruketsu.sonora.data.Track
import ru.ruketsu.sonora.data.artistNames
import ru.ruketsu.sonora.data.isLocal
import ru.ruketsu.sonora.data.isSc
import ru.ruketsu.sonora.data.isSp
import ru.ruketsu.sonora.data.isVk
import ru.ruketsu.sonora.player.PlayerHub
import ru.ruketsu.sonora.ui.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun srcOf(t: Track) = when { t.isLocal -> "files"; t.isVk -> "vk"; t.isSc -> "sc"; t.isSp -> "sp"; else -> "yandex" }
private val SOURCES = listOf("yandex" to "Яндекс", "vk" to "VK", "sc" to "SoundCloud", "sp" to "Spotify", "files" to "Файлы")

/** «Сегодня», «Вчера», «23 декабря», а для прошлых лет — с годом. */
private fun dayTitle(d: LocalDate, today: LocalDate): String = when {
    d == today -> "Сегодня"
    d == today.minusDays(1) -> "Вчера"
    else -> d.format(DateTimeFormatter.ofPattern(if (d.year == today.year) "d MMMM" else "d MMMM yyyy", Locale("ru")))
}

/** История по дням: источники чипами, поиск по лупе, любой день — одной кнопкой. */
@Composable
fun HistoryScreen() {
    var all by remember { mutableStateOf<List<Triple<Track, Long, Int>>?>(null) }
    var src by rememberSaveable { mutableStateOf("all") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var q by rememberSaveable { mutableStateOf("") }
    var askClear by remember { mutableStateOf(false) }
    val current by PlayerHub.current.collectAsState()
    LaunchedEffect(current?.id) { all = withContext(Dispatchers.IO) { Local.history(5000) } }

    val list = all
    val present = remember(list) { list.orEmpty().map { srcOf(it.first) }.toSet() }
    val days = remember(list, src, q) {
        val f = q.trim().lowercase()
        val zone = ZoneId.systemDefault()
        list.orEmpty()
            .filter { (t, _, _) -> (src == "all" || srcOf(t) == src) && (f.isEmpty() || "${t.title} ${t.artistNames}".lowercase().contains(f)) }
            .groupBy { Instant.ofEpochSecond(it.second).atZone(zone).toLocalDate() }
            .toList()
    }
    val today = LocalDate.now()
    val time = DateTimeFormatter.ofPattern("HH:mm")

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            PageBar("История") {
                ActionIcon(Icons.Default.Search, "Найти в истории", tint = if (searching) Accent else MaterialTheme.colorScheme.onSurface) { searching = !searching; if (!searching) q = "" }
                if (!list.isNullOrEmpty()) MoreMenu(listOf("Очистить историю" to { askClear = true }))
            }
            if (present.size > 1) {
                val items = listOf("all" to "Всё") + SOURCES.filter { it.first in present }
                PickChips(items.map { it.second }, items.indexOfFirst { it.first == src }) { src = items[it].first }
            }
            if (searching) ListSearch(q, { q = it }) { searching = false }
        }
        if (list == null) item { Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator(color = Accent) } }
        else if (days.isEmpty()) item { Empty(if (list.isEmpty()) "Здесь появятся треки, которые вы слушали" else "Ничего не нашлось") }
        days.forEach { (day, rows) ->
            val tracks = rows.map { it.first }.distinctBy { it.id }
            item(key = "d$day") {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(dayTitle(day, today), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("  ${tracks.size}", color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { PlayerHub.playTracks(tracks) }) { Text("▶ Слушать") }
                }
            }
            itemsIndexed(rows, key = { i, r -> "$day:$i:${r.second}" }) { _, (t, at, count) ->
                Row(Modifier.fillMaxWidth().clickable { PlayerHub.playTracks(tracks, tracks.indexOfFirst { it.id == t.id }) }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TrackCover(t, 48.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, color = if (current?.id == t.id) Accent else MaterialTheme.colorScheme.onBackground)
                        Text(t.artistNames + "  ·  " + Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).format(time), maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 13.sp)
                    }
                    if (count > 1) Text("×$count", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
    if (askClear) AlertDialog(
        onDismissRequest = { askClear = false },
        title = { Text("Очистить историю?") },
        text = { Text("Список прослушанного удалится с этого телефона. Лайки и статистика останутся.") },
        confirmButton = { TextButton(onClick = { askClear = false; Local.historyClear(); all = emptyList() }) { Text("Очистить", color = Danger) } },
        dismissButton = { TextButton(onClick = { askClear = false }) { Text("Отмена") } },
    )
}
