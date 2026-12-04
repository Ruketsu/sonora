package ru.ruketsu.sonora.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.ruketsu.sonora.data.AccountStatus
import ru.ruketsu.sonora.data.Album
import ru.ruketsu.sonora.data.Artist
import ru.ruketsu.sonora.data.Downloads
import ru.ruketsu.sonora.data.Playlist
import ru.ruketsu.sonora.data.Ym
import ru.ruketsu.sonora.data.artistNames
import ru.ruketsu.sonora.data.coverUrl
import ru.ruketsu.sonora.data.fmtSize
import ru.ruketsu.sonora.data.text
import ru.ruketsu.sonora.data.trackList
import ru.ruketsu.sonora.player.PlayerHub
import ru.ruketsu.sonora.ui.Accent
import ru.ruketsu.sonora.ui.Accent2
import ru.ruketsu.sonora.ui.Bg3
import ru.ruketsu.sonora.ui.CardRow
import ru.ruketsu.sonora.ui.CoverImage
import ru.ruketsu.sonora.ui.DownloadAllButton
import ru.ruketsu.sonora.ui.Empty
import ru.ruketsu.sonora.ui.LoadBox
import ru.ruketsu.sonora.ui.LocalNav
import ru.ruketsu.sonora.ui.MediaCard
import ru.ruketsu.sonora.ui.Muted
import ru.ruketsu.sonora.ui.PlayButtons
import ru.ruketsu.sonora.ui.PlaylistCard
import ru.ruketsu.sonora.ui.Routes
import ru.ruketsu.sonora.ui.SectionTitle
import ru.ruketsu.sonora.ui.TrackRow
import ru.ruketsu.sonora.ui.rememberLoad

// ---------- общие ----------

@Composable
fun AlbumCard(a: Album) {
    val nav = LocalNav.current
    MediaCard(a.coverUrl(), a.title, listOfNotNull(a.year?.toString(), a.artists.joinToString(", ") { it.name }).joinToString(" · ")) {
        nav.navigate(Routes.album(a.id))
    }
}

@Composable
fun ArtistCard(a: Artist) {
    val nav = LocalNav.current
    MediaCard(a.coverUrl(), a.name, a.genres.take(2).joinToString(", ").ifBlank { null }, round = true) {
        nav.navigate(Routes.artist(a.id))
    }
}

@Composable
fun ScreenTitle(title: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 4.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

// ---------- Главная ----------

@Composable
fun HomeScreen(account: AccountStatus, onLogout: () -> Unit) {
    val nav = LocalNav.current
    val wave by PlayerHub.wave.collectAsState()
    val playing by PlayerHub.playing.collectAsState()
    val stations = rememberLoad { Ym.stations() }
    val personal = rememberLoad { Ym.personalPlaylists() }
    val chart = rememberLoad { Ym.chart() }
    val releases = rememberLoad { Ym.newReleases() }
    var askLogout by remember { mutableStateOf(false) }
    val waveOn = wave?.station == "user:onyourwave"

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            ScreenTitle("Главная") {
                IconButton(onClick = { askLogout = true }) { Icon(Icons.AutoMirrored.Filled.Logout, "Выйти", tint = Muted) }
            }
            val name = account.account.displayName ?: account.account.login
            val plus = account.plus?.hasPlus == true
            Text(
                listOfNotNull(name, if (plus) "Плюс активен" else "без Плюса — 30 сек").joinToString(" · "),
                color = if (plus) Accent2 else Muted,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        item {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(Accent.copy(alpha = 0.45f), Accent2.copy(alpha = 0.25f), Bg3)))
                    .clickable { if (waveOn) PlayerHub.toggle() else PlayerHub.startWave() }
                    .padding(24.dp),
            ) {
                Column {
                    Text("Моя волна", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("Бесконечный поток под ваш вкус", color = Color.White.copy(alpha = 0.7f))
                    Spacer(Modifier.height(16.dp))
                    Row(
                        Modifier.clip(CircleShape).background(Color.White).padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(if (waveOn && playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = Color.Black)
                        Text(if (waveOn) (if (playing) "Пауза" else "Продолжить") else "Запустить", color = Color.Black, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        stations.data?.filter { it.id != "user:onyourwave" }?.takeIf { it.isNotEmpty() }?.let { list ->
            item {
                SectionTitle("Станции")
                LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(list) { s ->
                        FilterChip(
                            selected = wave?.station == s.id,
                            onClick = { PlayerHub.startWave(s.id, s.name) },
                            label = { Text(s.name) },
                            leadingIcon = { CoverImage(coverUrl(s.iconUri, 50), 24.dp, CircleShape) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent),
                        )
                    }
                }
            }
        }
        item {
            SectionTitle("Собрано для вас")
            LoadBox(personal) { CardRow(it) { p -> PlaylistCard(p) } }
        }
        item {
            SectionTitle("Чарт") { TextButton(onClick = { nav.navigate(Routes.CHART) }) { Text("Все") } }
        }
        chart.data?.trackList()?.take(10)?.let { tracks ->
            itemsIndexed(tracks) { i, t -> TrackRow(t, { PlayerHub.playTracks(tracks, i) }, number = i + 1) }
        } ?: item { LoadBox(chart) {} }
        item {
            SectionTitle("Новые релизы")
            LoadBox(releases) { CardRow(it.take(20)) { a -> AlbumCard(a) } }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (askLogout) {
        AlertDialog(
            onDismissRequest = { askLogout = false },
            title = { Text("Выйти из аккаунта?") },
            text = { Text("Загрузки останутся на устройстве.") },
            confirmButton = { TextButton(onClick = { askLogout = false; onLogout() }) { Text("Выйти") } },
            dismissButton = { TextButton(onClick = { askLogout = false }) { Text("Отмена") } },
        )
    }
}

// ---------- Поиск ----------

private val SEARCH_TABS = listOf("all" to "Всё", "track" to "Треки", "artist" to "Исполнители", "album" to "Альбомы", "playlist" to "Плейлисты", "podcast" to "Подкасты")

@Composable
fun SearchScreen() {
    var text by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf("all") }
    LaunchedEffect(text) {
        delay(450)
        query = text.trim()
    }
    val res = rememberLoad(query, tab) { if (query.isBlank()) null else Ym.search(query, tab) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            ScreenTitle("Поиск")
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Треки, альбомы, исполнители") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { text = "" }) { Icon(Icons.Default.Clear, "Очистить") } },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
            LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SEARCH_TABS) { (k, label) ->
                    FilterChip(tab == k, { tab = k }, { Text(label) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent))
                }
            }
        }
        if (query.isBlank()) {
            item { Empty("Начните вводить запрос") }
        } else if (res.data == null) {
            item { LoadBox(res) {} }
        } else {
            val r = res.data
            if (r.misspellCorrected && r.misspellResult != null) item { Text("Показаны результаты для «${r.misspellResult}»", color = Muted, modifier = Modifier.padding(16.dp)) }
            r.tracks?.results?.takeIf { it.isNotEmpty() }?.let { list ->
                val shown = if (tab == "all") list.take(6) else list
                item { SectionTitle("Треки") }
                itemsIndexed(shown) { i, t -> TrackRow(t, { PlayerHub.playTracks(shown, i) }) }
            }
            r.artists?.results?.takeIf { it.isNotEmpty() }?.let { list -> item { SectionTitle("Исполнители"); CardRow(list) { ArtistCard(it) } } }
            r.albums?.results?.takeIf { it.isNotEmpty() }?.let { list -> item { SectionTitle(if (tab == "podcast") "Подкасты" else "Альбомы"); CardRow(list) { AlbumCard(it) } } }
            r.playlists?.results?.takeIf { it.isNotEmpty() }?.let { list -> item { SectionTitle("Плейлисты"); CardRow(list) { PlaylistCard(it) } } }
            if (r.tracks?.results.isNullOrEmpty() && r.artists?.results.isNullOrEmpty() && r.albums?.results.isNullOrEmpty() && r.playlists?.results.isNullOrEmpty()) {
                item { Empty("Ничего не найдено") }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

// ---------- Коллекция ----------

@Composable
fun CollectionScreen() {
    var tab by rememberSaveable { mutableStateOf(0) }
    val tabs = listOf("Мне нравится", "Плейлисты", "Альбомы", "Исполнители")
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Коллекция")
        PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 16.dp, containerColor = Color.Transparent) {
            tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
        }
        when (tab) {
            0 -> LikedTracks()
            1 -> MyPlaylists()
            2 -> {
                val s = rememberLoad { Ym.likedAlbums() }
                LoadBox(s) { list -> GridList(list) { AlbumCard(it) } }
            }
            3 -> {
                val s = rememberLoad { Ym.likedArtists() }
                LoadBox(s) { list -> GridList(list) { ArtistCard(it) } }
            }
        }
    }
}

/** Сетка карточек по 2 в ряд на LazyColumn. */
@Composable
private fun <T> GridList(items: List<T>, card: @Composable (T) -> Unit) {
    if (items.isEmpty()) return Empty("Здесь пока пусто")
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        items(items.chunked(2)) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { row.forEach { card(it) } }
        }
    }
}

@Composable
private fun LikedTracks() {
    val s = rememberLoad { Ym.likedTracks() }
    var filter by rememberSaveable { mutableStateOf("") }
    LoadBox(s) { tracks ->
        val f = filter.lowercase()
        val shown = if (f.isBlank()) tracks else tracks.filter { (it.title + " " + it.artistNames).lowercase().contains(f) }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayButtons(shown)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DownloadAllButton(tracks)
                        Text("  ${tracks.size} треков", color = Muted)
                    }
                    OutlinedTextField(filter, { filter = it }, placeholder = { Text("Фильтр") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }
            itemsIndexed(shown, key = { i, t -> "${t.id}:$i" }) { i, t -> TrackRow(t, { PlayerHub.playTracks(shown, i) }) }
        }
    }
}

@Composable
private fun MyPlaylists() {
    val mine = rememberLoad { Ym.myPlaylists() }
    val liked = rememberLoad { Ym.likedPlaylists() }
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var create by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            SectionTitle("Мои плейлисты") {
                TextButton(onClick = { create = true }) { Icon(Icons.Default.Add, null); Text("Создать") }
            }
            LoadBox(mine) { if (it.isEmpty()) Empty("Своих плейлистов пока нет") else CardRow(it) { p -> PlaylistCard(p) } }
        }
        item {
            SectionTitle("Понравившиеся")
            LoadBox(liked) { if (it.isEmpty()) Empty("Пока пусто") else CardRow(it) { p -> PlaylistCard(p) } }
        }
    }
    if (create) {
        AlertDialog(
            onDismissRequest = { create = false },
            title = { Text("Новый плейлист") },
            text = { OutlinedTextField(title, { title = it }, label = { Text("Название") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = title.isNotBlank(), onClick = {
                    create = false
                    scope.launch { runCatching { Ym.createPlaylist(title.trim()) }.onSuccess { nav.navigate(Routes.playlist(it.uid, it.kind)) } }
                }) { Text("Создать") }
            },
            dismissButton = { TextButton(onClick = { create = false }) { Text("Отмена") } },
        )
    }
}

// ---------- Загрузки ----------

@Composable
fun DownloadsScreen() {
    val done by Downloads.done.collectAsState()
    val pending by Downloads.pending.collectAsState()
    var filter by rememberSaveable { mutableStateOf("") }
    var askClear by remember { mutableStateOf(false) }
    val items = done.values.sortedByDescending { it.added }
    val tracks = items.map { it.track }
    val size = items.sumOf { it.size }
    val inQueue = pending.values.count { it == ru.ruketsu.sonora.data.DlStatus.Queued || it == ru.ruketsu.sonora.data.DlStatus.Loading }
    val f = filter.lowercase()
    val shown = if (f.isBlank()) tracks else tracks.filter { (it.title + " " + it.artistNames).lowercase().contains(f) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            ScreenTitle("Загрузки") {
                if (tracks.isNotEmpty()) IconButton(onClick = { askClear = true }) { Icon(Icons.Default.Delete, "Удалить всё", tint = Muted) }
            }
            Text(
                "Играют без интернета. ${tracks.size} треков · ${fmtSize(size)}" + (if (inQueue > 0) " · в очереди $inQueue" else ""),
                color = Muted,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PlayButtons(shown)
                if (inQueue > 0) OutlinedButton(onClick = { Downloads.cancelQueued() }) { Text("Остановить очередь") }
                if (tracks.size > 8) OutlinedTextField(filter, { filter = it }, placeholder = { Text("Фильтр") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }
        if (tracks.isEmpty()) {
            item { Empty("Пока ничего не скачано. Нажмите «Скачать» на альбоме, плейлисте или в «Мне нравится», либо выберите «Скачать» в меню трека.") }
        }
        itemsIndexed(shown, key = { _, t -> t.id }) { i, t -> TrackRow(t, { PlayerHub.playTracks(shown, i) }) }
    }

    if (askClear) {
        AlertDialog(
            onDismissRequest = { askClear = false },
            title = { Text("Удалить все загрузки?") },
            text = { Text("Будет освобождено ${fmtSize(size)}. Треки останутся доступны онлайн.") },
            confirmButton = { TextButton(onClick = { askClear = false; Downloads.removeAll() }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { askClear = false }) { Text("Отмена") } },
        )
    }
}
