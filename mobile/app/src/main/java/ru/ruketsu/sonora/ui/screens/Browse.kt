package ru.ruketsu.sonora.ui.screens

import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.width
import ru.ruketsu.sonora.data.StationInfo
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
fun HomeScreen() {
    val nav = LocalNav.current
    val wave by PlayerHub.wave.collectAsState()
    val playing by PlayerHub.playing.collectAsState()
    val stations = rememberLoad { Ym.stations() }
    val personal = rememberLoad { Ym.personalPlaylists() }
    val chart = rememberLoad { Ym.chart() }
    val releases = rememberLoad { Ym.newReleases() }
    val waveOn = PlayerHub.isMyWave(wave?.station)
    val filters by PlayerHub.waveFilters.collectAsState()

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(Accent.copy(alpha = 0.45f), Accent2.copy(alpha = 0.25f), Bg3)))
                    .clickable { if (waveOn) PlayerHub.toggle() else PlayerHub.startMyWave() }
                    .padding(24.dp),
            ) {
                Column {
                    Text("Моя волна", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("Бесконечный поток под ваш вкус", color = Color.White.copy(alpha = 0.7f))
                    if (filters.isNotEmpty()) {
                        androidx.compose.foundation.layout.FlowRow(
                            Modifier.padding(top = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            filters.forEach { (id, name) ->
                                Row(
                                    Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.18f))
                                        .clickable { PlayerHub.toggleWaveFilter(id, name) }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Icon(Icons.Default.Close, "Убрать фильтр", tint = Color.White, modifier = Modifier.padding(start = 4.dp).size(14.dp))
                                }
                            }
                            Text("Сбросить", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.clickable { PlayerHub.clearWaveFilters() }.padding(5.dp))
                        }
                    }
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
        item { StationsBlock(stations.data.orEmpty()) }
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
                // Из поиска играем только выбранный трек — дальше волна по нему, как в Яндексе.
                itemsIndexed(shown) { _, t -> TrackRow(t, { PlayerHub.playTracks(listOf(t)) }) }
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
fun CollectionScreen(initialTab: Int = 0) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    val tabs = listOf("Мне нравится", "Плейлисты", "Альбомы", "Исполнители")
    Column(Modifier.fillMaxSize()) {
        PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 16.dp, containerColor = Color.Transparent) {
            tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, maxLines = 1, softWrap = false) }) }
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
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        item { ru.ruketsu.sonora.ui.CardGrid(items, card) }
    }
}

@Composable
internal fun LikedTracks() {
    val s = rememberLoad { Ym.likedTracks() }
    var filter by rememberSaveable { mutableStateOf("") }
    LoadBox(s) { tracks ->
        val f = filter.lowercase()
        val shown = if (f.isBlank()) tracks else tracks.filter { (it.title + " " + it.artistNames).lowercase().contains(f) }
        LazyColumn(Modifier.fillMaxSize()) {
            item { OwnWaveCard("Волна по лайкам Яндекса", "Только ваши лайки в Яндекс Музыке", tracks) }
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayButtons(shown)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DownloadAllButton(tracks)
                        Text("  ${tracks.size} треков", color = Muted)
                    }
                    OutlinedTextField(filter, { filter = it }, placeholder = { Text("Фильтр") }, trailingIcon = { if (filter.isNotEmpty()) androidx.compose.material3.IconButton(onClick = { filter = "" }) { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.Clear, "Очистить") } }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
    var spotify by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    if (spotify) SpotifyImportDialog(defaultVk = false) { spotify = false }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            SectionTitle("Мои плейлисты") {
                TextButton(onClick = { spotify = true }) { Text("Из Spotify") }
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


/** Вкладки станций: какие типы Яндекса в них попадают. */
private val STATION_TABS = listOf(
    "Для вас" to listOf("personal"),
    "Настроение" to listOf("mood", "mix-by-mood"),
    "Занятия" to listOf("activity", "tempo", "mix-by-activity", "mix-by-tempo"),
    "Жанры" to listOf("genre", "mix-by-genre"),
    "Поджанры" to listOf("micro-genre", "mix-by-micro-genre"),
    "Эпохи" to listOf("epoch"),
    "Языки" to listOf("local-language"),
    "Подборки" to listOf("editorial", "author"),
)

/** Все станции Яндекса (~700): вкладки по категориям и поиск. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun StationsBlock(forYou: List<StationInfo>) {
    val filters by PlayerHub.waveFilters.collectAsState()
    val all = rememberLoad { Ym.stationsAll() }
    var tab by rememberSaveable { mutableStateOf(0) }
    var q by rememberSaveable { mutableStateOf("") }
    val f = q.trim().lowercase()
    val kinds = STATION_TABS[tab].second
    val fromAll = all.data.orEmpty().filter { it.kind in kinds }
    val list = when {
        f.isNotEmpty() -> all.data.orEmpty().filter { it.name.lowercase().contains(f) }
        tab == 0 -> forYou.filter { it.id != "user:onyourwave" } + fromAll
        else -> fromAll
    }.distinctBy { it.id }

    var recent by remember { mutableStateOf(ru.ruketsu.sonora.data.Local.setting("recent_stations")?.split(",")?.filter { it.isNotBlank() }.orEmpty()) }
    fun play(s: StationInfo) {
        recent = (listOf(s.id) + recent.filter { it != s.id }).take(8)
        ru.ruketsu.sonora.data.Local.setSetting("recent_stations", recent.joinToString(","))
        PlayerHub.toggleWaveFilter(s.id, s.name)
    }
    val byId = (forYou + all.data.orEmpty()).associateBy { it.id }
    val recentList = recent.mapNotNull { byId[it] }

    SectionTitle("Станции")
    OutlinedTextField(
        value = q,
        onValueChange = { q = it },
        placeholder = { Text(if (all.data != null) "Поиск по ${all.data.size} станциям" else "Поиск станции") },
        trailingIcon = { if (q.isNotEmpty()) androidx.compose.material3.IconButton(onClick = { q = "" }) { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.Clear, "Очистить") } },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
    if (f.isEmpty()) {
        LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(STATION_TABS.size) { i ->
                FilterChip(
                    selected = tab == i,
                    onClick = { tab = i },
                    label = { Text(STATION_TABS[i].first) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent),
                )
            }
        }
    }
    if (f.isEmpty() && recentList.isNotEmpty()) {
        Text("Недавние", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, top = 8.dp))
        LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(recentList.size) { i -> StationTile(recentList[i], filters.any { it.first == recentList[i].id }, Modifier.width(140.dp)) { play(recentList[i]) } }
        }
    }
    // Поджанров сотни — показываем первые 80, остальное через поиск.
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        list.take(80).chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { s -> StationTile(s, filters.any { it.first == s.id }, Modifier.weight(1f)) { play(s) } }
                if (row.size == 1) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            }
        }
        if (list.isEmpty()) Text(if (all.loading) "Загружаю станции…" else "Ничего не нашлось", color = Muted)
    }
    if (list.size > 80) Text("и ещё ${list.size - 80} — найдите через поиск", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))
}

/** Плитка станции: цвет станции фоном, иконка и название. */
@Composable
private fun StationTile(s: StationInfo, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val base = runCatching { Color(android.graphics.Color.parseColor(s.color)) }.getOrDefault(Accent)
    Box(
        modifier
            .height(96.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(base.copy(alpha = 0.85f), base.copy(alpha = 0.3f))))
            .then(if (on) Modifier.border(2.dp, Color.White, RoundedCornerShape(14.dp)) else Modifier)
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        var broken by remember(s.id) { mutableStateOf(false) }
        if (s.iconUri != null && !broken) {
            coil3.compose.AsyncImage(
                model = coverUrl(s.iconUri, 100),
                contentDescription = null,
                onError = { broken = true },
                modifier = Modifier.size(28.dp),
            )
        } else {
            Text(KIND_EMOJI[s.kind] ?: "🎵", fontSize = 22.sp)
        }
        if (on) Icon(Icons.Default.Check, "В Моей волне", tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).size(20.dp))
        Text(
            s.name,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = if (s.name.length > 18) 11.sp else 13.sp,
            maxLines = 2,
            lineHeight = 14.sp,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth(),
        )
    }
}

/** Запасной значок, если картинка станции не загрузилась. */
private val KIND_EMOJI = mapOf(
    "personal" to "💜", "mood" to "😊", "mix-by-mood" to "😊", "activity" to "🏃", "mix-by-activity" to "🏃",
    "tempo" to "⏱️", "mix-by-tempo" to "⏱️", "genre" to "🎸", "mix-by-genre" to "🎸", "micro-genre" to "🎧",
    "mix-by-micro-genre" to "🎧", "epoch" to "📻", "local-language" to "🌐", "editorial" to "✨", "author" to "🎤",
)
