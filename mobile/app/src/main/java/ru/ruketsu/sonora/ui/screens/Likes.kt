package ru.ruketsu.sonora.ui.screens

import androidx.compose.material.icons.automirrored.filled.ArrowBack
import ru.ruketsu.sonora.data.playable
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.MoreVert
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import ru.ruketsu.sonora.data.AutoDownload
import ru.ruketsu.sonora.data.Downloads
import ru.ruketsu.sonora.data.ExportItem
import ru.ruketsu.sonora.data.Local
import ru.ruketsu.sonora.data.Rules
import ru.ruketsu.sonora.data.Summary
import ru.ruketsu.sonora.data.Track
import ru.ruketsu.sonora.data.Wanted
import ru.ruketsu.sonora.data.YandexSession
import ru.ruketsu.sonora.data.Ym
import ru.ruketsu.sonora.data.artistNames
import ru.ruketsu.sonora.data.fmtTime
import ru.ruketsu.sonora.data.text
import ru.ruketsu.sonora.data.toSmartItem
import ru.ruketsu.sonora.player.PlayerHub
import ru.ruketsu.sonora.ui.Accent
import ru.ruketsu.sonora.ui.Accent2
import ru.ruketsu.sonora.ui.Bg2
import ru.ruketsu.sonora.ui.Bg3
import ru.ruketsu.sonora.ui.DownloadAllButton
import ru.ruketsu.sonora.ui.ListActions
import ru.ruketsu.sonora.ui.ActionIcon
import ru.ruketsu.sonora.ui.Empty
import ru.ruketsu.sonora.ui.LoadBox
import ru.ruketsu.sonora.ui.LocalNav
import ru.ruketsu.sonora.ui.Ink
import ru.ruketsu.sonora.ui.Muted
import ru.ruketsu.sonora.ui.PixelCat
import ru.ruketsu.sonora.ui.Routes
import ru.ruketsu.sonora.ui.TrackRow
import ru.ruketsu.sonora.ui.rememberLoad


private const val SMART_KEY = "smart_playlists"
private const val NOVELTY_KEY = "likes_novelty"

private fun itemsOf(tracks: List<Track>) = tracks.map { it.toSmartItem(Downloads.get(it.id) != null) }

/**
 * Общая вкладка «Мне нравится»: лайки подключённых сервисов (пока Яндекс), волна с долей
 * «нового», давно не слушал, умные плейлисты, статистика, экспорт/импорт, автоскачивание.
 */
@Composable
fun LikesScreen() {
    val nav = LocalNav.current
    val account by YandexSession.account.collectAsState()
    var reloadTick by remember { mutableStateOf(0) }
    val vkUser by ru.ruketsu.sonora.data.Vk.user.collectAsState()
    val vkMine by ru.ruketsu.sonora.data.Vk.mine.collectAsState()
    val likes = rememberLoad(account?.account?.uid, reloadTick) { if (account == null) emptyList() else Ym.likedTracks() }
    var source by rememberSaveable { mutableStateOf(0) } // 0 — все, 1 — Яндекс, 2 — VK
    val sc by ru.ruketsu.sonora.data.Sc.mine.collectAsState()
    val spUser by ru.ruketsu.sonora.data.Sp.user.collectAsState()
    val spMine by ru.ruketsu.sonora.data.Sp.mine.collectAsState()
    val spAll = spMine.orEmpty()
    val ready = account != null || vkUser != null || sc.isNotEmpty() || spUser != null

    // Яндекс + «Мои аудиозаписи» VK; трек VK, который уже есть в лайках Яндекса, не дублируем.
    val ya = likes.data
    val vk = vkMine.orEmpty()
    val seen = ya.orEmpty().map { dupKey(it) }.toSet()
    val vkOnly = vk.filter { dupKey(it) !in seen }
    val seenAll = seen + vkOnly.map { dupKey(it) }
    val spOnly = spAll.filter { dupKey(it) !in seenAll }
    val merged: List<Track>? = when {
        account != null && ya == null -> null
        vkUser != null && vkMine == null && account == null -> null
        source == 1 -> ya.orEmpty()
        source == 2 -> vk
        source == 3 -> sc
        source == 4 -> spAll
        else -> ya.orEmpty() + vkOnly + spOnly + sc
    }

    var open by rememberSaveable { mutableStateOf<String?>(null) } // раздел из меню ⋮: давно/ещё/статистика/умные/волна
    var filter by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(Sort.Added) }
    androidx.activity.compose.BackHandler(enabled = open != null) { open = null }

    if (!ready) {
        Column(Modifier.fillMaxSize()) {
            PageBar("Мне нравится")
            Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                PixelCat(120.dp, pick = true)
                Text("Подключите сервис, чтобы здесь появились ваши лайки", color = Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp))
                Button(onClick = { nav.navigate(Routes.YANDEX) }) { Text("Подключить Яндекс Музыку") }
                OutlinedButton(onClick = { nav.navigate(Routes.VK) }, modifier = Modifier.padding(top = 8.dp)) { Text("Подключить VK Музыку") }
            }
        }
        return
    }
    val all = merged
    if (all == null) {
        Column(Modifier.fillMaxSize()) { PageBar("Мне нравится"); LoadBox(likes) {} }
        return
    }

    // Разделы бывшего «Обзора» открываются из меню ⋮ поверх списка.
    open?.let { sec ->
        val titles = mapOf("forgotten" to "Давно не слушал", "never" to "Ещё не слушал", "stats" to "Статистика", "smart" to "Умные плейлисты", "wave" to "Волна по лайкам")
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { open = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
                    Text(titles[sec] ?: "", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                when (sec) {
                    "forgotten" -> PresetList(all, 0)
                    "never" -> PresetList(all, 1)
                    "smart" -> SmartPlaylists(all)
                    else -> NoveltyWave(all)
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
        return
    }

    val shown = all.filtered(filter).sortedBy(sort)
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            PageBar("Мне нравится") {
                ru.ruketsu.sonora.ui.ActionIcon(Icons.Default.Search, "Найти в списке", tint = if (searching) Accent else MaterialTheme.colorScheme.onSurface) { searching = !searching; if (!searching) filter = "" }
            }
            LikesHero(ya?.size ?: 0, vk.size, sc.size, spAll.size, account != null, vkUser != null, all.size, all.sumOf { it.durationMs ?: 0 })
            LikesActions(all, shown, sort, { sort = it }, { open = it }) { reloadTick++ }
            val sources = listOfNotNull(0 to "Все", (1 to "Яндекс").takeIf { account != null }, (2 to "VK").takeIf { vkUser != null }, (3 to "SoundCloud").takeIf { sc.isNotEmpty() }, (4 to "Spotify").takeIf { spUser != null })
            if (sources.size > 2) PickChips(sources.map { it.second }, sources.indexOfFirst { it.first == source }) { source = sources[it].first }
            if (searching) ListSearch(filter, { filter = it }) { searching = false }
            if (source == 0 && vk.size > vkOnly.size) {
                Text("Одинаковые треки из Яндекса и VK склеены: ${vk.size - vkOnly.size}", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
            }
            if (shown.isEmpty()) Text(if (filter.isBlank()) "Пока пусто" else "Ничего не нашлось", color = Muted, modifier = Modifier.padding(16.dp))
        }
        // Треки — отдельными элементами ленивого списка: длинный список не тормозит.
        itemsIndexed(shown, key = { i, t -> "${t.id}:$i" }) { i, t -> TrackRow(t, { PlayerHub.playTracks(shown, i) }) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** Шапка: плитка с сердцем, сколько треков и сколько из каждого сервиса. */
@Composable
private fun LikesHero(ya: Int, vk: Int, sc: Int, sp: Int, hasYa: Boolean, hasVk: Boolean, total: Int, ms: Long) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(84.dp).clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(Color(0xFFFF4D6D), Color(0xFFA83279)))),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Default.Favorite, null, tint = Color.White, modifier = Modifier.size(40.dp)) }
        Column(Modifier.padding(start = 14.dp)) {
            Text("$total треков", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text(fmtTime(ms), color = Muted, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                if (hasYa) SourceTag("Яндекс $ya", Color(0xFFF2C94C), Color(0xFF1A1500))
                if (hasVk) SourceTag("VK $vk", Color(0xFF5B8CFF), Color.White)
                if (sc > 0) SourceTag("SC $sc", SC_ORANGE, Color.White)
                if (sp > 0) SourceTag("SP $sp", SP_GREEN, Color(0xFF06210F))
            }
        }
    }
}

@Composable
private fun SourceTag(text: String, bg: Color, fg: Color) {
    Text(text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 6.dp, vertical = 1.dp))
}

/** Ряд действий: «Слушать», вперемешку, скачать всё, волна, сортировка и ⋮ (экспорт, импорт, разделы). */
@Composable
private fun LikesActions(all: List<Track>, shown: List<Track>, sort: Sort, onSort: (Sort) -> Unit, onOpen: (String) -> Unit, reload: () -> Unit) {
    val ctx = LocalContext.current
    val mode by AutoDownload.mode.collectAsState()
    var msg by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf<List<Wanted>?>(null) }
    var exportFormat by remember { mutableStateOf("csv") }
    var autoDlg by remember { mutableStateOf(false) }
    val own by PlayerHub.own.collectAsState()

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val items = shown.map { t ->
                val d = Downloads.get(t.id)
                val s = t.toSmartItem(d != null)
                ExportItem(s.key, s.artist, s.title, s.album, s.year, s.durationMs, s.downloaded, d?.file ?: if (t.id.startsWith("vk:")) "https://vk.com/audio${t.id.removePrefix("vk:")}" else if (t.link != null) t.link else "https://music.yandex.ru/track/${t.id}")
            }
            val text = Local.exportText(exportFormat, items)
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
        }.onSuccess { msg = "Сохранено: ${shown.size} треков" }.onFailure { msg = it.text() }
    }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }.orEmpty()
            Local.importParse(text)
        }.onSuccess { list -> if (list.isEmpty()) msg = "В файле не нашлось строк «Исполнитель - Название»" else importing = list }
            .onFailure { msg = it.text() }
    }

    Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        ru.ruketsu.sonora.ui.ListActions(
            shown,
            download = false,
            more = listOf(
                "Волна: доля нового…" to { onOpen("wave") },
                "Давно не слушал" to { onOpen("forgotten") },
                "Ещё не слушал" to { onOpen("never") },
                "Умные плейлисты" to { onOpen("smart") },
                "Скачать все лайки" to { Downloads.download(all.filter { it.playable }); msg = "Скачиваю ${all.size} треков" },
                "Автоскачивание: ${mode.label.lowercase()}" to { autoDlg = true },
                "Экспорт CSV" to { exportFormat = "csv"; saver.launch("Мне нравится.csv") },
                "Экспорт M3U" to { exportFormat = "m3u"; saver.launch("Мне нравится.m3u") },
                "Импорт из файла…" to { opener.launch(arrayOf("*/*")) },
            ),
        ) {
            ru.ruketsu.sonora.ui.ActionIcon(Icons.Default.GraphicEq, "Волна по лайкам", enabled = all.isNotEmpty(), tint = if (own == "Волна по лайкам") Accent else MaterialTheme.colorScheme.onSurface) {
                PlayerHub.startOwnWave("Волна по лайкам", all, Local.setting(NOVELTY_KEY)?.toFloatOrNull() ?: 0f)
            }
            SortButton(sort, onSort)
        }
    }
    msg?.let { Text(it, color = Accent2, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp).clickable { msg = null }) }
    if (autoDlg) {
        AlertDialog(
            onDismissRequest = { autoDlg = false },
            title = { Text("Автоскачивание новых лайков") },
            text = {
                Column {
                    AutoDownload.Mode.entries.forEach { m ->
                        Row(Modifier.fillMaxWidth().clickable {
                            AutoDownload.setMode(m, all.map { it.id })
                            msg = if (m == AutoDownload.Mode.Off) "Автоскачивание выключено" else "Новые лайки будут скачиваться: ${m.label.lowercase()}"
                            autoDlg = false
                        }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.RadioButton(mode == m, null)
                            Text(m.label, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { autoDlg = false }) { Text("Готово") } },
        )
    }
    importing?.let { list ->
        ImportDialog(list, all.map { it.id }.toSet()) { added ->
            importing = null
            if (added > 0) {
                msg = "Добавлено в «Мне нравится»: $added"
                reload()
                PlayerHub.loadLikes()
            }
        }
    }
}

// ---------- волна с ползунком «Знакомое ↔ Новое» ----------

@Composable
private fun NoveltyWave(all: List<Track>) {
    val own by PlayerHub.own.collectAsState()
    val playing by PlayerHub.playing.collectAsState()
    var novelty by remember { mutableFloatStateOf(Local.setting(NOVELTY_KEY)?.toFloatOrNull() ?: 0f) }
    val on = own == "Волна по лайкам"
    Column(
        Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(Accent.copy(alpha = 0.4f), Accent2.copy(alpha = 0.2f), Bg3)))
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Волна по лайкам", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Сдвиньте вправо — подмешаю похожие, которых у вас нет", color = Ink.copy(alpha = 0.7f), fontSize = 13.sp)
            }
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(if (all.isEmpty()) Muted else Color.White)
                    .clickable(enabled = all.isNotEmpty()) { if (on) PlayerHub.toggle() else PlayerHub.startOwnWave("Волна по лайкам", all, novelty) },
                contentAlignment = Alignment.Center,
            ) { Icon(if (on && playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Запустить волну", tint = Color.Black) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Знакомое", fontSize = 12.sp, color = Ink.copy(alpha = 0.7f))
            Slider(
                value = novelty,
                onValueChange = { novelty = it },
                onValueChangeFinished = { Local.setSetting(NOVELTY_KEY, novelty.toString()) },
                valueRange = 0f..0.5f,
                steps = 9,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Text("Новое ${(novelty * 100).toInt()}%", fontSize = 12.sp, color = Ink.copy(alpha = 0.7f))
        }
    }
}

// ---------- импорт ----------

private data class Match(val wanted: Wanted, val track: Track?, val pick: Boolean)

private fun norm(s: String) = s.lowercase().replace('ё', 'е').replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

@Composable
private fun ImportDialog(wanted: List<Wanted>, liked: Set<String>, onClose: (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    val matches = remember { mutableStateListOf<Match>() }
    var busy by remember { mutableStateOf(false) }
    val total = wanted.size.coerceAtMost(300)

    LaunchedEffect(wanted) {
        for (w in wanted.take(300)) {
            val track = runCatching {
                val list = Ym.search("${w.artist} ${w.title}", "track").tracks?.results.orEmpty()
                list.firstOrNull { norm(it.title) == norm(w.title) } ?: list.firstOrNull()
            }.getOrNull()
            matches.add(Match(w, track, track != null && track.id !in liked))
        }
    }
    val picked = matches.filter { it.pick && it.track != null }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose(0) },
        title = { Text("Импорт в «Мне нравится»") },
        text = {
            Column {
                Text("Найдено ${matches.size} из $total", color = Muted, fontSize = 13.sp)
                if (matches.size < total) LinearProgressIndicator(progress = { matches.size / total.toFloat() }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    matches.forEachIndexed { i, m ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = m.pick,
                                enabled = m.track != null && m.track.id !in liked,
                                onCheckedChange = { matches[i] = m.copy(pick = it) },
                            )
                            Column(Modifier.weight(1f)) {
                                Text("${m.wanted.artist} — ${m.wanted.title}", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                                Text(
                                    when {
                                        m.track == null -> "не найдено"
                                        m.track.id in liked -> "уже в лайках"
                                        else -> "${m.track.artistNames} — ${m.track.title}"
                                    },
                                    color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = picked.isNotEmpty() && !busy, onClick = {
                busy = true
                scope.launch {
                    var n = 0
                    for (m in picked) if (runCatching { Ym.setTrackLike(m.track!!.id, true) }.isSuccess) n++
                    onClose(n)
                }
            }) { Text(if (busy) "Добавляю…" else "Лайкнуть ${picked.size}") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { onClose(0) }) { Text("Отмена") } },
    )
}

// ---------- «Давно не слушал» / «Ещё не слушал» ----------

@Composable
private fun PresetList(all: List<Track>, preset: Int) {
    val done by Downloads.done.collectAsState()
    val res = rememberLoad(all, preset, done.size) { Local.smartApply(itemsOf(all), Local.presets()[preset]) }
    val byId = remember(all) { all.associateBy { it.id } }
    Column {
        Text(
            if (preset == 0) "Лайки, которые вы слушали, но не возвращались больше месяца — сначала самые давние."
            else "Лайкнуто, но в Sonora ещё ни разу не играло.",
            color = Muted, fontSize = 13.sp, modifier = Modifier.padding(16.dp),
        )
        LoadBox(res) { keys ->
            val tracks = keys.mapNotNull { byId[it] }
            Column {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { PlayerHub.playTracks(tracks) }, enabled = tracks.isNotEmpty()) { Text("Слушать") }
                    OutlinedButton(
                        onClick = { PlayerHub.startOwnWave(if (preset == 0) "Волна: давно не слушал" else "Волна: ещё не слушал", tracks) },
                        enabled = tracks.isNotEmpty(),
                    ) { Text("Волна по ним") }
                }
                Text("${tracks.size} треков", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(16.dp, 8.dp))
                if (tracks.isEmpty()) Empty(if (preset == 0) "Таких пока нет — история прослушиваний только копится." else "Вы послушали все свои лайки!")
                tracks.forEachIndexed { i, t -> TrackRow(t, { PlayerHub.playTracks(tracks, i) }) }
            }
        }
    }
}

// ---------- умные плейлисты ----------

@Composable
private fun SmartPlaylists(all: List<Track>) {
    var lists by remember {
        mutableStateOf(runCatching { Ym.json.decodeFromString<List<Rules>>(Local.setting(SMART_KEY) ?: "[]") }.getOrDefault(emptyList()))
    }
    var current by remember { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf<Pair<Int?, Rules>?>(null) }
    var askDelete by remember { mutableStateOf(false) }
    fun persist(next: List<Rules>) {
        lists = next
        Local.setSetting(SMART_KEY, Ym.json.encodeToString(next))
    }

    Column(Modifier.padding(top = 8.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { editing = null to Rules() }) { Text("Новый умный плейлист") }
        }
        if (lists.isEmpty()) {
            Text("Плейлисты собираются сами по правилам — например, «рок 2000-х, давно не слушал».", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
        }
        if (lists.isNotEmpty()) PickChips(lists.map { it.name }, current ?: -1) { current = it }
        current?.let { idx ->
            lists.getOrNull(idx)?.let { rules ->
                SmartView(all, rules, onEdit = { editing = idx to rules }, onDelete = { askDelete = true })
            }
        }
    }

    editing?.let { (idx, rules) ->
        RulesDialog(rules, onClose = { editing = null }) { r ->
            val next = if (idx == null) lists + r else lists.mapIndexed { i, x -> if (i == idx) r else x }
            persist(next)
            current = idx ?: (next.size - 1)
            editing = null
        }
    }
    if (askDelete) {
        val idx = current
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text("Удалить умный плейлист?") },
            confirmButton = {
                TextButton(onClick = {
                    askDelete = false
                    if (idx != null) persist(lists.filterIndexed { i, _ -> i != idx })
                    current = null
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun SmartView(all: List<Track>, rules: Rules, onEdit: () -> Unit, onDelete: () -> Unit) {
    val res = rememberLoad(all, rules) { Local.smartApply(itemsOf(all), rules) }
    val byId = remember(all) { all.associateBy { it.id } }
    LoadBox(res) { keys ->
        val tracks = keys.mapNotNull { byId[it] }
        Column {
            Box(Modifier.padding(horizontal = 16.dp)) {
                ListActions(tracks, more = listOf("Волна по списку" to { PlayerHub.startOwnWave("Волна: ${rules.name}", tracks) }, "Правила" to onEdit, "Удалить" to onDelete))
            }
            Text("${tracks.size} треков", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(16.dp, 8.dp))
            if (tracks.isEmpty()) Empty("Под правила пока ничего не подходит.")
            tracks.forEachIndexed { i, t -> TrackRow(t, { PlayerHub.playTracks(tracks, i) }) }
        }
    }
}

@Composable
private fun RulesDialog(initial: Rules, onClose: () -> Unit, onSave: (Rules) -> Unit) {
    var r by remember { mutableStateOf(initial) }
    @Composable
    fun numField(label: String, value: Int?, set: (Int?) -> Unit, modifier: Modifier = Modifier) = OutlinedTextField(
        value = value?.toString().orEmpty(),
        onValueChange = { v -> set(v.filter { it.isDigit() }.take(6).toIntOrNull()) },
        label = { Text(label, fontSize = 12.sp) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Умный плейлист") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(r.name, { r = r.copy(name = it) }, label = { Text("Название") }, singleLine = true)
                OutlinedTextField(r.artist.orEmpty(), { r = r.copy(artist = it.ifBlank { null }) }, label = { Text("Исполнитель содержит") }, singleLine = true)
                OutlinedTextField(r.text.orEmpty(), { r = r.copy(text = it.ifBlank { null }) }, label = { Text("Исполнитель/название/альбом") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    numField("Год от", r.yearFrom, { r = r.copy(yearFrom = it) }, Modifier.weight(1f))
                    numField("до", r.yearTo, { r = r.copy(yearTo = it) }, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    numField("Длит. от, сек", r.minDurationSec, { r = r.copy(minDurationSec = it) }, Modifier.weight(1f))
                    numField("до", r.maxDurationSec, { r = r.copy(maxDurationSec = it) }, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    numField("Слушал ≥ раз", r.minPlays, { r = r.copy(minPlays = it) }, Modifier.weight(1f))
                    numField("Не слушал > дней", r.notPlayedDays, { r = r.copy(notPlayedDays = it) }, Modifier.weight(1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(r.neverPlayed, { r = r.copy(neverPlayed = it) }); Text("ни разу не слушал", fontSize = 14.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(r.downloadedOnly, { r = r.copy(downloadedOnly = it) }); Text("только скачанные", fontSize = 14.sp)
                }
                Text("Порядок", color = Muted, fontSize = 12.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf("original" to "как в лайках", "mostPlayed" to "чаще слушаю", "leastRecent" to "давно не слушал", "random" to "случайно")) { (k, l) ->
                        FilterChip(r.sort == k, { r = r.copy(sort = k) }, { Text(l, fontSize = 12.sp) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent))
                    }
                }
                numField("Не больше треков", r.limit, { r = r.copy(limit = it) }, Modifier.width(180.dp))
            }
        },
        confirmButton = { TextButton(enabled = r.name.isNotBlank(), onClick = { onSave(r.copy(name = r.name.trim())) }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Отмена") } },
    )
}

// ---------- статистика ----------

/** Статистика прослушиваний — отдельный экран из Медиатеки (лайки, скачанное и свои файлы). */
@Composable
fun StatsScreen() {
    val account by YandexSession.account.collectAsState()
    val vkMine by ru.ruketsu.sonora.data.Vk.mine.collectAsState()
    val done by Downloads.done.collectAsState()
    val files by Local.files.collectAsState()
    val likes = rememberLoad(account?.account?.uid) { if (account == null) emptyList() else Ym.likedTracks() }
    // История — чтобы считались и треки, которых нет в лайках.
    val heard = rememberLoad(Unit) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Local.history(5000).map { it.first } } }
    val all = remember(likes.data, vkMine, done, files, heard.data) {
        (likes.data.orEmpty() + vkMine.orEmpty() + done.values.map { it.track } + files.orEmpty() + heard.data.orEmpty()).distinctBy { it.id }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            PageBar("Статистика")
            if (account != null && likes.data == null) LoadBox(likes) {} else StatsView(all)
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun StatsView(all: List<Track>) {
    val res = rememberLoad(all) { Local.stats(itemsOf(all)) }
    val byId = remember(all) { all.associateBy { it.id } }
    LoadBox(res) { sum: Summary ->
        val hours = sum.totalMs / 3_600_000.0
        Column(Modifier.padding(top = 8.dp)) {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(if (hours >= 10) "${hours.toInt()}" else "%.1f".format(hours), "часов", Modifier.weight(1f))
                StatTile("${sum.totalPlays}", "прослушиваний", Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("${sum.playsWeek}", "за неделю", Modifier.weight(1f))
                StatTile("${sum.playedTracks}", "разных треков", Modifier.weight(1f))
            }
            if (sum.totalPlays == 0) {
                Empty("Статистика появится, когда вы послушаете что-нибудь в Sonora.")
                return@Column
            }
            if (sum.topArtists.isNotEmpty()) Text("Топ исполнителей", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 20.dp, 16.dp, 8.dp))
            val maxMs = (sum.topArtists.maxOfOrNull { it.playedMs } ?: 1L).coerceAtLeast(1L)
            sum.topArtists.forEach { a ->
                Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(a.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(120.dp), fontSize = 14.sp)
                    Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(Bg3)) {
                        Box(
                            Modifier.fillMaxWidth(a.playedMs / maxMs.toFloat()).height(10.dp)
                                .background(Brush.horizontalGradient(listOf(Accent, Accent2))),
                        )
                    }
                    Text(fmtTime(a.playedMs), color = Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
                }
            }
            val top = sum.topTracks.mapNotNull { byId[it.key] }
            if (top.isNotEmpty()) Text("Чаще всего", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 20.dp, 16.dp, 8.dp))
            top.forEachIndexed { i, t -> TrackRow(t, { PlayerHub.playTracks(top, i) }, number = i + 1) }
        }
    }
}

@Composable
private fun StatTile(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Bg2).padding(14.dp)) {
        Text(value, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Muted, fontSize = 13.sp)
    }
}

/** Ключ для склейки одного и того же трека из разных сервисов. */
internal fun dupKey(t: Track): String {
    fun n(s: String) = s.lowercase().replace('ё', 'е').replace(Regex("""\(.*?\)|\[.*?]"""), "")
        .replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()
    return "${n(t.artists.firstOrNull()?.name.orEmpty())}|${n(t.title)}"
}

/** Сводка «Обзора»: давно не слушал, ещё не слушал, статистика — с переходами. */
@Composable
private fun OverviewCards(all: List<Track>, onOpen: (String) -> Unit) {
    val counts = rememberLoad(all.size) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val items = itemsOf(all)
            val presets = Local.presets()
            val f = Local.smartApply(items, presets[0]).size
            val n = Local.smartApply(items, presets[1]).size
            val st = Local.stats(items)
            Triple(f, n, st.totalMs / 3_600_000.0)
        }
    }
    val c = counts.data
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            Triple(c?.first?.toString() ?: "…", "давно не слушал", "forgotten"),
            Triple(c?.second?.toString() ?: "…", "ещё не слушал", "never"),
            Triple(c?.third?.let { if (it >= 10) "${it.toInt()} ч" else "%.1f ч".format(it) } ?: "…", "статистика", "stats"),
        ).forEach { (value, label, id) ->
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Bg2).clickable { onOpen(id) }.padding(12.dp),
            ) {
                Text(value, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text("$label →", color = Muted, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}
