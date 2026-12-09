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
    val vkUser by ru.ruketsu.sonora.data.Vk.user.collectAsState()

    Column(Modifier.fillMaxSize()) {
        BackBar()
        LoadBox(s) { pl ->
            val tracks = pl.trackList()
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Header(pl.coverUrl(400), "Плейлист", pl.title, listOfNotNull(pl.owner?.name, "${tracks.size} треков · ${total(tracks)}").joinToString(" · ")) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            PlayButtons(tracks)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                DownloadAllButton(tracks)
                                if (vkUser != null && tracks.isNotEmpty()) {
                                    androidx.compose.material3.TextButton(onClick = { transfer = pl.title to tracks }) { Text("В VK") }
                                }
                                if (mine) {
                                    IconButton(onClick = { rename = pl.title }) { Icon(Icons.Default.Edit, "Переименовать", tint = Muted) }
                                    IconButton(onClick = { askDelete = true }) { Icon(Icons.Default.Delete, "Удалить", tint = Muted) }
                                } else {
                                    LikeButton("playlist", "${pl.uid}:${pl.kind}")
                                }
                            }
                        }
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

    transfer?.let { (title, list) -> TransferDialog(title, list) { transfer = null } }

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
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            PlayButtons(tracks, shuffle = false)
                            DownloadAllButton(tracks)
                        }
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
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            PlayButtons(tracks)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                DownloadAllButton(tracks)
                                LikeButton("album", a.id)
                                a.artists.firstOrNull()?.let { ar -> TextButton(onClick = { nav.navigate("artist/${ar.id}") }) { Text(ar.name) } }
                            }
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
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PlayButtons(b.popularTracks, shuffle = false)
                                LikeButton("artist", id)
                            }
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

/** Перенос плейлиста Яндекса в новый плейлист VK с прогрессом. */
@Composable
private fun TransferDialog(title: String, tracks: List<ru.ruketsu.sonora.data.Track>, onClose: () -> Unit) {
    var done by remember { mutableStateOf(0) }
    var found by remember { mutableStateOf(0) }
    var result by remember { mutableStateOf<ru.ruketsu.sonora.data.Vk.TransferResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val busy = result == null && error == null
    LaunchedEffect(Unit) {
        try {
            result = ru.ruketsu.sonora.data.Vk.transfer(title, tracks) { d, _, f -> done = d; found = f }
        } catch (e: Exception) {
            error = e.message ?: "Ошибка переноса"
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Перенос в VK") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("«$title»", color = Muted)
                val r = result
                when {
                    r != null -> {
                        Text(if (r.added > 0) "Готово: в VK создан плейлист «$title», перенесено ${r.added} из ${r.total}." else "Ни одного трека не нашлось в VK — плейлист не создан.")
                        if (r.missing.isNotEmpty()) {
                            Text("Не нашлось в VK (${r.missing.size}):", color = Muted)
                            Text(r.missing.take(30).joinToString("\n") + if (r.missing.size > 30) "\n…" else "", fontSize = 12.sp)
                        }
                    }
                    error != null -> Text(error!!, color = androidx.compose.ui.graphics.Color(0xFFE5484D))
                    else -> {
                        Text("Ищу треки в VK: $done из ${tracks.size} · найдено $found")
                        androidx.compose.material3.LinearProgressIndicator(progress = { if (tracks.isEmpty()) 0f else done.toFloat() / tracks.size }, modifier = Modifier.fillMaxWidth())
                        Text("VK ограничивает частоту запросов, поэтому большой плейлист переносится несколько минут.", color = Muted, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onClose, enabled = !busy) { Text("Закрыть") } },
    )
}
