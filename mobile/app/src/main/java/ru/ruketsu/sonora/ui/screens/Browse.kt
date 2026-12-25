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
import ru.ruketsu.sonora.ui.ListActions
import ru.ruketsu.sonora.ui.ActionIcon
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

// ---------- Коллекция ----------

/** Плейлисты, альбомы и исполнители Яндекса сеткой. Вкладки: 1, 2, 3 (лайки — в «Мне нравится»). */
@Composable
fun CollectionScreen(initialTab: Int = 1) {
    var tab by rememberSaveable { mutableStateOf(initialTab.coerceIn(1, 3)) }
    Column(Modifier.fillMaxSize()) {
        PickChips(listOf("Плейлисты", "Альбомы", "Исполнители"), tab - 1) { tab = it + 1 }
        when (tab) {
            1 -> MyPlaylists()
            2 -> {
                val s = rememberLoad { Ym.likedAlbums() }
                LoadBox(s) { list -> GridList(list) { AlbumCard(it) } }
            }
            else -> {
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
            Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Мои плейлисты", fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                ru.ruketsu.sonora.ui.ActionIcon(Icons.Default.Add, "Создать плейлист") { create = true }
                ru.ruketsu.sonora.ui.MoreMenu(listOf("Импорт из Spotify" to { spotify = true }))
            }
            LoadBox(mine) { if (it.isEmpty()) Empty("Своих плейлистов пока нет") else Box(Modifier.padding(horizontal = 16.dp)) { ru.ruketsu.sonora.ui.CardGrid(it) { p -> PlaylistCard(p) } } }
        }
        item {
            Text("Понравившиеся", fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 18.dp, 16.dp, 8.dp))
            LoadBox(liked) { if (it.isEmpty()) Empty("Пока пусто") else Box(Modifier.padding(horizontal = 16.dp)) { ru.ruketsu.sonora.ui.CardGrid(it) { p -> PlaylistCard(p) } } }
        }
        item { Spacer(Modifier.height(24.dp)) }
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
