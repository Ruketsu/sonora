package ru.ruketsu.sonora.ui.screens

import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.ruketsu.sonora.data.Track
import ru.ruketsu.sonora.data.Ym
import ru.ruketsu.sonora.data.coverUrl
import ru.ruketsu.sonora.data.fmtTime
import ru.ruketsu.sonora.data.trackList
import ru.ruketsu.sonora.player.PlayerHub
import ru.ruketsu.sonora.ui.CardRow
import ru.ruketsu.sonora.ui.Danger
import ru.ruketsu.sonora.ui.DownloadAllButton
import ru.ruketsu.sonora.ui.ListActions
import ru.ruketsu.sonora.ui.ActionIcon
import ru.ruketsu.sonora.ui.Header
import ru.ruketsu.sonora.ui.LoadBox
import ru.ruketsu.sonora.ui.LocalNav
import ru.ruketsu.sonora.ui.Muted
import ru.ruketsu.sonora.ui.PlayButtons
import ru.ruketsu.sonora.ui.SectionTitle
import ru.ruketsu.sonora.ui.TrackRow
import ru.ruketsu.sonora.ui.rememberLoad

private fun total(tracks: List<Track>) = fmtTime(tracks.sumOf { it.durationMs ?: 0 })

@Composable
private fun BackBar() {
    val nav = LocalNav.current
    Row(Modifier.statusBarsPadding()) {
        IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
    }
}

@Composable
private fun LikeButton(kind: String, id: String) {
    val scope = rememberCoroutineScope()
    var liked by remember { mutableStateOf(false) }
    IconButton(onClick = {
        val v = !liked
        liked = v
        scope.launch { runCatching { Ym.setLike(kind, id, v) }.onFailure { liked = !v } }
    }) {
        Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Мне нравится", tint = if (liked) Danger else Muted)
    }
}

// ---------- Плейлист ----------

@Composable
fun PlaylistScreen(owner: String, kind: String, myUid: String) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val s = rememberLoad(owner, kind) { Ym.playlist(owner, kind) }
    val mine = owner == myUid
    var rename by remember { mutableStateOf<String?>(null) }
    var askDelete by remember { mutableStateOf(false) }
    var transfer by remember { mutableStateOf<Pair<String, List<ru.ruketsu.sonora.data.Track>>?>(null) }
    var transferCover by remember { mutableStateOf<String?>(null) }
    val vkUser by ru.ruketsu.sonora.data.Vk.user.collectAsState()

    Column(Modifier.fillMaxSize()) {
        BackBar()
        LoadBox(s) { pl ->
            val tracks = pl.trackList()
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Header(pl.coverUrl(400), "Плейлист", pl.title, listOfNotNull(pl.owner?.name, "${tracks.size} треков · ${total(tracks)}").joinToString(" · ")) {
                        ListActions(
                            tracks,
                            more = buildList {
                                if (vkUser != null && tracks.isNotEmpty()) add("Перенести в VK" to { transferCover = pl.coverUrl(400); transfer = pl.title to tracks })
                                if (mine) {
                                    add("Переименовать" to { rename = pl.title })
                                    add("Удалить плейлист" to { askDelete = true })
                                }
                            },
                        ) { if (!mine) LikeButton("playlist", "${pl.uid}:${pl.kind}") }
                    }
                    pl.description?.takeIf { it.isNotBlank() }?.let { Text(it, color = Muted, modifier = Modifier.padding(horizontal = 16.dp)) }
                }
                itemsIndexed(tracks) { i, t ->
                    TrackRow(
                        t,
                        { PlayerHub.playTracks(tracks, i) },
                        onRemove = if (mine) ({ scope.launch { runCatching { Ym.playlistRemoveTrack(kind, i) }; s.reload() } }) else null,
                    )
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    transfer?.let { (title, list) -> TransferDialog(title, "VK", { p -> ru.ruketsu.sonora.data.Vk.transfer(title, list, transferCover, p) }) { transfer = null } }

    rename?.let { current ->
        AlertDialog(
            onDismissRequest = { rename = null },
            title = { Text("Название плейлиста") },
            text = { OutlinedTextField(current, { rename = it }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = current.isNotBlank(), onClick = {
                    rename = null
                    scope.launch { runCatching { Ym.renamePlaylist(kind, current.trim()) }; s.reload() }
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { rename = null }) { Text("Отмена") } },
        )
    }
    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text("Удалить плейлист?") },
            text = { Text("Плейлист удалится из вашего аккаунта Яндекс Музыки.") },
            confirmButton = {
                TextButton(onClick = {
                    askDelete = false
                    scope.launch { runCatching { Ym.deletePlaylist(kind) }.onSuccess { nav.popBackStack() } }
                }) { Text("Удалить", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Отмена") } },
        )
    }
}

// ---------- Чарт ----------

@Composable
fun ChartScreen() {
    val s = rememberLoad { Ym.chart() }
    Column(Modifier.fillMaxSize()) {
        BackBar()
        LoadBox(s) { pl ->
            val tracks = pl.trackList()
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Header(pl.coverUrl(400), "Чарт", pl.title.ifBlank { "Чарт" }, "${tracks.size} треков") {
                        ListActions(tracks, shuffle = false)
                    }
                }
                itemsIndexed(tracks) { i, t -> TrackRow(t, { PlayerHub.playTracks(tracks, i) }, number = i + 1) }
            }
        }
    }
}

// ---------- Альбом ----------

@Composable
fun AlbumScreen(id: String) {
    val nav = LocalNav.current
    val s = rememberLoad(id) { Ym.album(id) }
    Column(Modifier.fillMaxSize()) {
        BackBar()
        LoadBox(s) { a ->
            val volumes = a.volumes.orEmpty()
            val tracks = volumes.flatten()
            val type = when (a.type) { "single" -> "Сингл"; "podcast" -> "Подкаст"; else -> "Альбом" }
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Header(
                        a.coverUrl(400),
                        type,
                        a.title + (a.version?.let { " ($it)" } ?: ""),
                        listOfNotNull(a.artists.joinToString(", ") { it.name }, a.year?.toString(), a.genre, "${tracks.size} треков · ${total(tracks)}").joinToString(" · "),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            ListActions(tracks) { LikeButton("album", a.id) }
                            a.artists.firstOrNull()?.let { ar -> TextButton(onClick = { nav.navigate("artist/${ar.id}") }) { Text(ar.name) } }
                        }
                    }
                }
                volumes.forEachIndexed { v, vol ->
                    if (volumes.size > 1) item { SectionTitle("Диск ${v + 1}") }
                    itemsIndexed(vol) { i, t -> TrackRow(t, { PlayerHub.playTracks(tracks, tracks.indexOf(t)) }, number = i + 1) }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

// ---------- Исполнитель ----------

@Composable
fun ArtistScreen(id: String) {
    val scope = rememberCoroutineScope()
    val s = rememberLoad(id) { Ym.artist(id) }
    var all by remember(id) { mutableStateOf<List<Track>?>(null) }
    Column(Modifier.fillMaxSize()) {
        BackBar()
        LoadBox(s) { b ->
            val tracks = all ?: b.popularTracks.take(10)
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Header(b.artist.coverUrl(400), "Исполнитель", b.artist.name, b.artist.genres.joinToString(", ").ifBlank { null }, round = true) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { PlayerHub.startWave("artist:$id", b.artist.name) }) { Text("Волна по исполнителю") }
                            ListActions(b.popularTracks, shuffle = false, download = false) { LikeButton("artist", id) }
                        }
                    }
                    SectionTitle(if (all == null) "Популярные треки" else "Все треки") {
                        if (all == null) TextButton(onClick = { scope.launch { all = runCatching { Ym.artistTracks(id) }.getOrNull() } }) { Text("Все") }
                    }
                }
                itemsIndexed(tracks) { i, t -> TrackRow(t, { PlayerHub.playTracks(tracks, i) }) }
                if (b.albums.isNotEmpty()) item { SectionTitle("Альбомы"); CardRow(b.albums) { AlbumCard(it) } }
                if (b.alsoAlbums.isNotEmpty()) item { SectionTitle("Сборники и участие"); CardRow(b.alsoAlbums) { AlbumCard(it) } }
                if (b.similarArtists.isNotEmpty()) item { SectionTitle("Похожие исполнители"); CardRow(b.similarArtists) { ArtistCard(it) } }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Suppress("unused")
private val keepShape = CircleShape

/**
 * Перенос в другой сервис с прогрессом: `run` ищет треки и создаёт плейлист,
 * сообщая (сделано, всего, найдено). `target` — куда переносим («VK», «Яндекс»).
 */
@Composable
internal fun TransferDialog(
    title: String,
    target: String,
    run: suspend ((Int, Int, Int) -> Unit) -> ru.ruketsu.sonora.data.TransferResult,
    onClose: () -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val key = remember { ru.ruketsu.sonora.data.Transfers.start(ctx, title, target, run) }
    androidx.compose.runtime.DisposableEffect(key) {
        ru.ruketsu.sonora.data.Transfers.watch(key, true)
        onDispose { ru.ruketsu.sonora.data.Transfers.watch(key, false) }
    }
    val jobs by ru.ruketsu.sonora.data.Transfers.jobs.collectAsState()
    val st = jobs[key] ?: ru.ruketsu.sonora.data.Transfers.State(title, target)
    val close = {
        if (st.busy) {
            android.widget.Toast.makeText(ctx, "Перенос продолжается в фоне — сообщу, когда закончится", android.widget.Toast.LENGTH_SHORT).show()
        } else {
            ru.ruketsu.sonora.data.Transfers.clear(key)
        }
        onClose()
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Перенос в $target") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("«$title»", color = Muted)
                val r = st.result
                when {
                    r != null -> {
                        Text(if (r.added > 0) "Готово: в $target плейлист «$title», перенесено ${r.added} из ${r.total}." else "Ни одного трека не нашлось в $target — плейлист не создан.")
                        if (r.missing.isNotEmpty()) {
                            Text("Не нашлось в $target (${r.missing.size}):", color = Muted)
                            Text(r.missing.take(30).joinToString("\n") + if (r.missing.size > 30) "\n…" else "", fontSize = 12.sp)
                        }
                    }
                    st.error != null -> Text(st.error, color = androidx.compose.ui.graphics.Color(0xFFE5484D))
                    else -> {
                        Text("Ищу треки в $target: ${st.done} из ${if (st.total > 0) st.total else "…"} · найдено ${st.found}")
                        androidx.compose.material3.LinearProgressIndicator(progress = { if (st.total == 0) 0f else st.done.toFloat() / st.total }, modifier = Modifier.fillMaxWidth())
                        Text("Можно свернуть окно — перенос продолжится, а по окончании придёт сообщение.", color = Muted, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = close) { Text(if (st.busy) "Свернуть" else "Закрыть") } },
    )
}

/** Импорт публичного плейлиста или альбома по ссылке Spotify или Apple Music — в Sonora («sonora»), Яндекс или VK. */
@Composable
internal fun LinkImportDialog(target: String, onClose: () -> Unit) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var list by remember { mutableStateOf<ru.ruketsu.sonora.data.LinkList?>(null) }
    var to by remember { mutableStateOf(target) }
    val yandex = ru.ruketsu.sonora.data.YandexSession.account.collectAsState().value != null
    val vk = ru.ruketsu.sonora.data.Vk.user.collectAsState().value != null
    val targets = listOfNotNull("sonora" to "Sonora", if (yandex) "yandex" to "Яндекс" else null, if (vk) "vk" to "VK" else null)
    var go by remember { mutableStateOf(false) }
    val l = list
    if (go && l != null) {
        TransferDialog(l.title, targets.first { it.first == to }.second, { p ->
            when (to) {
                "vk" -> ru.ruketsu.sonora.data.Vk.importTo(l.title, l.items, progress = p)
                "yandex" -> Ym.importTo(l.title, l.items, p)
                else -> ru.ruketsu.sonora.data.MyLists.importTo(l.title, l.items, p)
            }
        }, onClose)
        return
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Импорт по ссылке") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Вставьте ссылку на публичный плейлист или альбом Spotify или Apple Music. Входить туда не нужно. Из Spotify берутся первые 100 треков; очень длинные плейлисты Apple Music тоже приходят не целиком.", color = Muted, fontSize = 13.sp)
                androidx.compose.material3.OutlinedTextField(
                    value = url,
                    onValueChange = { url = it; list = null },
                    placeholder = { Text("Ссылка на плейлист") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                androidx.compose.material3.OutlinedButton(
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            runCatching { Ym.linkRead(url) }.onSuccess { list = it }.onFailure { error = it.message }
                            busy = false
                        }
                    },
                    enabled = url.isNotBlank() && !busy,
                ) { Text(if (busy) "Читаю…" else "Найти") }
                l?.let {
                    Text("«${it.title}» — треков: ${it.items.size}. Куда перенести?")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        targets.forEach { (k, name) -> androidx.compose.material3.FilterChip(to == k, { to = k }, { Text(name) }) }
                    }
                    if (to == "sonora") Text("Плейлист на этом устройстве. Треки ищутся во всех подключённых сервисах и в SoundCloud.", color = Muted, fontSize = 12.sp)
                }
                error?.let { Text(it, color = androidx.compose.ui.graphics.Color(0xFFE5484D), fontSize = 13.sp) }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { go = true }, enabled = l != null && l.items.isNotEmpty()) { Text("Перенести") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onClose, enabled = !busy) { Text("Отмена") } },
    )
}
