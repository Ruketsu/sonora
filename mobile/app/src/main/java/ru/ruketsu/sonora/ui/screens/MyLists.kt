package ru.ruketsu.sonora.ui.screens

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ru.ruketsu.sonora.data.*
import ru.ruketsu.sonora.player.PlayerHub
import ru.ruketsu.sonora.ui.*

fun countText(n: Int) = "$n " + when {
    n % 10 == 1 && n % 100 != 11 -> "трек"
    n % 10 in 2..4 && n % 100 !in 12..14 -> "трека"
    else -> "треков"
}

/** Метка источника: Я, VK, SC, файл. */
@Composable
fun SrcTag(s: Source) = Text(
    s.tag, color = Color(s.color), fontSize = 9.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold,
    modifier = Modifier.clip(rounded(4.dp)).background(Bg3).padding(horizontal = 5.dp, vertical = 1.dp),
)

/** Обложка из первых четырёх разных треков. */
@Composable
fun Mosaic(l: MyList, size: Dp, corner: Dp = 10.dp) {
    val pics = remember(l.tracks) { l.tracks.distinctBy { it.localCover ?: it.coverUri ?: "" }.filter { it.coverUri != null || it.localCover != null }.take(4) }
    Box(Modifier.size(size).clip(rounded(corner)).background(Bg3)) {
        val none = rounded(0.dp)
        when {
            pics.isEmpty() -> CoverImage(null, size, none)
            pics.size < 4 -> TrackCover(pics[0], size, none)
            else -> Column { pics.chunked(2).forEach { r -> Row { r.forEach { TrackCover(it, size / 2, none) } } } }
        }
    }
}

@Composable
fun MyListCard(l: MyList?, onClick: () -> Unit) {
    val w = LocalCardWidth.current
    Column(Modifier.width(w).clickable(onClick = onClick)) {
        if (l != null) Mosaic(l, w, 12.dp)
        else Box(Modifier.size(w).clip(rounded(12.dp)).background(Bg2), Alignment.Center) { Icon(Icons.Default.Add, null, tint = Accent, modifier = Modifier.size(40.dp)) }
        Text(l?.title ?: "Новый плейлист", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
        Text(if (l != null) "Sonora · ${countText(l.tracks.size)}" else "из любых сервисов", maxLines = 1, color = Muted, fontSize = 12.sp)
    }
}

/** Строка плейлиста — одна и та же на странице «Плейлисты» и в окне «Добавить». */
@Composable
private fun ListRow(title: String, sub: String, pic: @Composable () -> Unit, enabled: Boolean = true, pad: Dp = 16.dp, onClick: () -> Unit, right: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = pad, vertical = 7.dp).graphicsLayer { alpha = if (enabled) 1f else 0.5f },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        pic()
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) Text(sub, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        right()
    }
}

@Composable
private fun NewRow(pad: Dp, onCreate: (String) -> Unit) {
    var ask by remember { mutableStateOf(false) }
    ListRow("Новый плейлист", "", { Box(Modifier.size(46.dp).clip(rounded(10.dp)).background(Accent.copy(alpha = 0.18f)), Alignment.Center) { Icon(Icons.Default.Add, null, tint = Accent) } }, pad = pad, onClick = { ask = true })
    if (ask) NameDialog("Новый плейлист", "", { ask = false }) { onCreate(it); ask = false }
}

@Composable
private fun NameDialog(title: String, start: String, onClose: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(start) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Название") }) },
        confirmButton = { TextButton(onClick = { onDone(text) }, enabled = text.isNotBlank()) { Text(if (start.isEmpty()) "Создать" else "Сохранить") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Отмена") } },
    )
}

@Composable
private fun SecTitle(t: String, pad: Dp = 16.dp) = Text(t, color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = pad, end = pad, top = 14.dp, bottom = 4.dp))

/** «Плейлисты»: свои из любых сервисов и ниже — плейлисты каждого сервиса. */
@Composable
fun ListsScreen() {
    val nav = LocalNav.current
    val my by MyLists.lists.collectAsState()
    val yaReady = YandexSession.account.collectAsState().value != null
    val vkReady = Vk.user.collectAsState().value != null
    val scUser by Sc.user.collectAsState()
    val spUser by ru.ruketsu.sonora.data.Sp.user.collectAsState()
    val spLists by ru.ruketsu.sonora.data.Sp.lists.collectAsState()
    val ya = rememberLoad(yaReady) { if (yaReady) Ym.myPlaylists() + runCatching { Ym.likedPlaylists() }.getOrDefault(emptyList()) else emptyList() }
    val vk = rememberLoad(vkReady) { if (vkReady) Vk.playlists() else emptyList() }
    val sc = rememberLoad(scUser?.id) { Sc.playlists() }
    val repeat = rememberRepeat()
    var src by rememberSaveable { mutableStateOf("all") }
    var imp by remember { mutableStateOf(false) }
    if (imp) LinkImportDialog("sonora") { imp = false }
    fun on(k: String) = src == "all" || src == k

    LazyColumn(Modifier.fillMaxSize()) {
        item { PageBar("Плейлисты") }
        item {
            val chips = listOfNotNull("all" to "Все", "sonora" to "Sonora", if (yaReady) "yandex" to "Яндекс" else null, if (vkReady) "vk" to "VK" else null, if (scUser != null) "sc" to "SoundCloud" else null, if (spUser != null) "sp" to "Spotify" else null)
            LazyRow(contentPadding = PaddingValues(16.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(chips) { (k, n) -> ChipPill(n, src == k) { src = k } } }
        }
        if (on("sonora")) {
            item { SecTitle("Sonora — треки из любого сервиса") }
            item { NewRow(16.dp) { nav.navigate(Routes.myList(MyLists.create(it))) } }
            item {
                ListRow("Импорт по ссылке", "плейлист или альбом из Spotify и Apple Music", { Box(Modifier.size(46.dp).clip(rounded(10.dp)).background(Bg3), Alignment.Center) { Icon(Icons.Default.Download, null, tint = Accent) } }, onClick = { imp = true })
            }
            if (repeat.isNotEmpty()) item {
                ListRow(REPEAT, countText(repeat.size) + " · собирается сам", { Mosaic(MyList(tracks = repeat), 46.dp) }, onClick = { nav.navigate(Routes.REPEAT) })
            }
            items(my, key = { it.id }) { l ->
                ListRow(l.title, countText(l.tracks.size), { Mosaic(l, 46.dp) }, onClick = { nav.navigate(Routes.myList(l.id)) }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { l.sources.forEach { SrcTag(it) } }
                }
            }
        }
        fun <T> part(k: String, title: String, ready: Boolean, l: Load<List<T>>, row: @Composable (T) -> Unit) {
            if (!ready || !on(k)) return
            item { SecTitle(title) }
            val list = l.data.orEmpty()
            when {
                list.isNotEmpty() -> items(list) { row(it) }
                l.loading -> item { Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp)) } }
                else -> item { Text(l.error ?: "Здесь пока пусто", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp)) }
            }
        }
        part("yandex", "Яндекс Музыка", yaReady, ya) { p -> ListRow(p.title, countText(p.trackCount ?: 0), { CoverImage(p.coverUrl(100), 46.dp) }, onClick = { nav.navigate(Routes.playlist(p.uid, p.kind)) }) }
        part("vk", "VK Музыка", vkReady, vk) { p -> ListRow(p.title, countText(p.count), { CoverImage(p.cover, 46.dp) }, onClick = { nav.navigate(Routes.vkPlaylist(p.owner_id, p.id, p.access_key, p.title, p.cover)) }) }
        part("sc", "SoundCloud", scUser != null, sc) { p -> ListRow(p.title, countText(p.count), { CoverImage(p.cover, 46.dp) }, onClick = { nav.navigate(Routes.scPlaylist(p.id)) }) }
        part("sp", "Spotify", spUser != null, Load(spLists, null, spLists == null) {}) { p -> ListRow(p.title, (if (p.kind == "album") "альбом · " else "") + p.author, { CoverImage(p.cover, 46.dp) }, onClick = { nav.navigate(Routes.spList(p.uri)) }) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** Одно окно «Добавить в плейлист» для трека из любого места. */
@Composable
fun AddToPlaylistDialog(t: Track, onClose: () -> Unit) {
    val my by MyLists.lists.collectAsState()
    val yaReady = YandexSession.account.collectAsState().value != null
    val ya = rememberLoad(yaReady) { if (yaReady) Ym.myPlaylists() else emptyList() }
    val scope = rememberCoroutineScope()
    val state = remember { mutableStateMapOf<String, String>() }
    val own = t.src == Source.YANDEX
    @Composable
    fun mark(on: Boolean) = Box(Modifier.size(28.dp).clip(rounded(14.dp)).background(if (on) Accent else Bg3), Alignment.Center) {
        Icon(if (on) Icons.Default.Check else Icons.Default.Add, if (on) "Уже внутри" else "Добавить", tint = if (on) OnAccent else ru.ruketsu.sonora.ui.Ink, modifier = Modifier.size(16.dp))
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Добавить «${t.title}»", fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            LazyColumn(Modifier.heightIn(max = 440.dp)) {
                item { NewRow(0.dp) { MyLists.create(it, listOf(t)) } }
                if (my.isNotEmpty()) item { SecTitle("Sonora — можно из любого сервиса", 0.dp) }
                items(my) { l ->
                    val has = l.tracks.any { it.id == t.id }
                    ListRow(l.title, if (has) "уже внутри" else countText(l.tracks.size), { Mosaic(l, 46.dp) }, pad = 0.dp, onClick = { MyLists.toggle(l.id, t) }) { mark(has) }
                }
                val lists = ya.data.orEmpty()
                if (lists.isNotEmpty()) item { SecTitle("Яндекс — только его треки", 0.dp) }
                items(lists) { p ->
                    val st = state[p.kind]
                    ListRow(
                        p.title,
                        when {
                            !own -> if (t.isLocal) "это свой файл" else "этот трек из ${t.src.title}"
                            st == "ok" -> "добавлено"
                            st != null && st != "…" -> st
                            else -> countText(p.trackCount ?: 0)
                        },
                        { CoverImage(p.coverUrl(100), 46.dp) }, enabled = own && st != "ok" && st != "…", pad = 0.dp,
                        onClick = {
                            state[p.kind] = "…"
                            scope.launch { state[p.kind] = try { Ym.playlistAddTrack(p.kind, t); "ok" } catch (e: Exception) { e.text() } }
                        },
                    ) { if (own) mark(st == "ok") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Готово") } },
    )
}

const val REPEAT = "Сейчас на повторе"

/** Плейлист самых прослушиваемых: пересчитывается при каждом открытии и после каждого трека. */
@Composable
fun rememberRepeat(): List<Track> {
    val current by PlayerHub.current.collectAsState()
    val list by produceState(emptyList<Track>(), current?.id) { value = Local.onRepeat() }
    return list
}

@Composable
fun RepeatScreen() {
    val nav = LocalNav.current
    val list = rememberRepeat()
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row { IconButton(onClick = { nav.popBackStack() }, modifier = Modifier.padding(start = 4.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") } }
            val sub = countText(list.size) + " · " + fmtTime(list.sumOf { it.durationMs ?: 0 }) + "\nЧаще всего за 30 дней"
            Header(list.firstOrNull()?.coverUrl(400), "Собирается сам", REPEAT, sub, art = { Mosaic(MyList(tracks = list), 124.dp, 14.dp) }) {
                ListActions(
                    list,
                    more = if (list.isEmpty()) emptyList() else listOf(
                        "Своя волна по плейлисту" to { PlayerHub.startOwnWave("Волна: $REPEAT", list) },
                        "Сохранить как плейлист" to {
                            val day = java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT, java.util.Locale("ru")).format(java.util.Date())
                            nav.navigate(Routes.myList(MyLists.create("На повторе, $day", list)))
                        },
                    ),
                )
            }
        }
        if (list.isEmpty()) item { Empty("Здесь появятся треки, которые вы слушали хотя бы дважды за месяц.") }
        itemsIndexed(list, key = { _, t -> t.id }) { i, t -> TrackRow(t, { PlayerHub.playTracks(list, i) }, number = i + 1, tagged = true) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** Страница плейлиста Sonora. */
@Composable
fun MyListScreen(id: String) {
    val nav = LocalNav.current
    val lists by MyLists.lists.collectAsState()
    val l = lists.firstOrNull { it.id == id }
    var name by remember { mutableStateOf(false) }
    var del by remember { mutableStateOf(false) }
    var order by remember { mutableStateOf(false) }
    if (l == null) return Empty("Такого плейлиста нет")
    if (name) NameDialog("Название плейлиста", l.title, { name = false }) { MyLists.rename(id, it); name = false }
    if (del) AlertDialog(
        onDismissRequest = { del = false },
        title = { Text("Удалить плейлист?") },
        text = { Text("«${l.title}» исчезнет с этого устройства, сами треки останутся.") },
        confirmButton = { TextButton(onClick = { del = false; nav.popBackStack(); MyLists.remove(id) }) { Text("Удалить", color = Danger) } },
        dismissButton = { TextButton(onClick = { del = false }) { Text("Отмена") } },
    )
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (order) order = false else nav.popBackStack() }, modifier = Modifier.padding(start = 4.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
                Spacer(Modifier.weight(1f))
                if (order) TextButton(onClick = { order = false }) { Text("Готово") }
            }
            val sub = countText(l.tracks.size) + " · " + fmtTime(l.tracks.sumOf { it.durationMs ?: 0 }) + l.sources.joinToString(", ") { it.title }.let { if (it.isEmpty()) "" else "\n$it" }
            Header(l.tracks.firstOrNull()?.coverUrl(400), "Плейлист Sonora", l.title, sub, art = { Mosaic(l, 124.dp, 14.dp) }) {
                ListActions(
                    l.tracks,
                    more = listOfNotNull(
                        if (l.tracks.isNotEmpty()) "Своя волна по плейлисту" to { PlayerHub.startOwnWave("Волна: ${l.title}", l.tracks) } else null,
                        if (l.tracks.size > 1) "Изменить порядок" to { order = true } else null,
                        "Переименовать" to { name = true },
                        "Удалить плейлист" to { del = true },
                    ),
                )
            }
        }
        if (l.tracks.isEmpty()) item { Empty("Добавляйте треки через меню «⋮» — из Яндекса, VK, SoundCloud и своих файлов.") }
        itemsIndexed(l.tracks, key = { _, t -> t.id }) { i, t ->
            if (!order) TrackRow(t, { PlayerHub.playTracks(l.tracks, i) }, onRemove = { MyLists.removeAt(id, i) }, tagged = true)
            else Row(Modifier.animateItem().fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TrackCover(t, 44.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    Text(t.artistNames, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 13.sp)
                }
                IconButton(onClick = { MyLists.move(id, i, i - 1) }, enabled = i > 0) { Icon(Icons.Default.KeyboardArrowUp, "Выше") }
                IconButton(onClick = { MyLists.move(id, i, i + 1) }, enabled = i < l.tracks.lastIndex) { Icon(Icons.Default.KeyboardArrowDown, "Ниже") }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
