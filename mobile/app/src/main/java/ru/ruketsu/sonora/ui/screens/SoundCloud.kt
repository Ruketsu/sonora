package ru.ruketsu.sonora.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.ruketsu.sonora.data.Sc
import ru.ruketsu.sonora.data.ScPlaylist
import ru.ruketsu.sonora.data.ScProxy
import ru.ruketsu.sonora.data.text
import ru.ruketsu.sonora.player.PlayerHub
import ru.ruketsu.sonora.ui.*

val SC_ORANGE = Color(0xFFFF6A1F)

/** Вкладки: 0 — лайки, 1 — плейлисты, 2 — поиск. */
@Composable
fun ScScreen(initialTab: Int = 0) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    var dialog by remember { mutableStateOf(false) }
    val nav = LocalNav.current
    val user by Sc.user.collectAsState()
    val top: @Composable () -> Unit = {
        PageBar("SoundCloud") {
            MoreMenu(
                buildList {
                    add((if (user == null) "Подключить профиль" else "Сменить профиль") to { dialog = true })
                    if (user != null) {
                        add("Обновить" to { Sc.refresh() })
                        add("Отключить профиль" to { Sc.disconnect() })
                    }
                },
            )
        }
        PickChips(listOf("Лайки", "Плейлисты", "Поиск"), tab) { tab = it }
    }
    when (tab) {
        0 -> {
            val mine by Sc.mine.collectAsState()
            val error by Sc.error.collectAsState()
            if (user == null && mine.isEmpty()) LazyColumn(Modifier.fillMaxSize()) { item { top(); ScConnectCard { dialog = true } } }
            else ServiceTracks(
                top = top,
                all = mine.ifEmpty { if (error == null && (user?.likes ?: 0) > 0) null else mine },
                error = error,
                onRetry = { Sc.refresh() },
                waveTitle = "Волна SoundCloud",
                hint = (user?.let { "Лайки профиля «${it.name}» и то, что вы отметили в Sonora." } ?: "Треки, которые вы отметили сердечком в Sonora.") + (error?.let { " Не удалось обновить: $it" } ?: ""),
                more = emptyList(),
                empty = "Отмечайте треки сердечком — они появятся здесь",
                download = false,
            )
        }
        1 -> ScPlaylists(top) { dialog = true }
        else -> ScSearch(top)
    }
    if (dialog) ScLinkDialog(onPlaylist = { nav.navigate(Routes.scPlaylist(it)) }) { dialog = false }
}

@Composable
private fun ScConnectCard(onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(18.dp)).background(Bg2).padding(18.dp)) {
        Icon(Icons.Default.Cloud, null, tint = SC_ORANGE, modifier = Modifier.size(34.dp))
        Text("Подключите профиль", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 8.dp))
        Text(
            "Пароль не нужен: вставьте ссылку на профиль, и здесь появятся его лайки и плейлисты. Профиль должен быть открытым. Искать музыку можно и без него.",
            color = Muted, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(vertical = 8.dp),
        )
        Button(onClick = onClick) { Text("Вставить ссылку") }
    }
}

/** Ссылка на профиль подключает его, ссылка на плейлист или трек — открывает. */
@Composable
fun ScLinkDialog(onPlaylist: (Long) -> Unit = {}, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("SoundCloud") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Ссылка на профиль или его имя. Подойдёт и ссылка на плейлист или трек.", color = Muted, fontSize = 13.sp)
                OutlinedTextField(link, { link = it; error = null }, placeholder = { Text("soundcloud.com/имя") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = Danger, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            TextButton(enabled = link.isNotBlank() && !busy, onClick = {
                busy = true
                scope.launch {
                    try {
                        val r = Sc.resolve(link)
                        when {
                            r.playlist != null -> onPlaylist(r.playlist.id)
                            r.track != null -> PlayerHub.playTracks(listOf(r.track))
                            else -> Sc.connect(link)
                        }
                        onClose()
                    } catch (e: Exception) {
                        error = e.text()
                    }
                    busy = false
                }
            }) { Text(if (busy) "Проверяю…" else "Открыть") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Отмена") } },
    )
}

/** Свой прокси только для SoundCloud. */
@Composable
fun ScProxyDialog(onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val now by Sc.proxy.collectAsState()
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Прокси для SoundCloud") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("HTTP или SOCKS5. Через него пойдёт только SoundCloud, Яндекс и VK останутся напрямую. Адрес и пароль хранятся только на этом телефоне.", color = Muted, fontSize = 13.sp)
                now?.let { Text("Сейчас: ${ScProxy.label(it)}", fontSize = 13.sp) }
                OutlinedTextField(
                    text, { text = it; error = null },
                    placeholder = { Text("адрес:порт") },
                    supportingText = { Text("С паролем: логин:пароль@адрес:порт") },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { Text(it, color = Danger, fontSize = 13.sp) }
                if (now != null) TextButton(enabled = !busy, onClick = { Sc.clearProxy(); onClose() }) { Text("Выключить прокси", color = Danger) }
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank() && !busy, onClick = {
                busy = true
                error = null
                scope.launch {
                    try {
                        Sc.setProxy(text)
                        onClose()
                    } catch (e: Exception) {
                        error = e.text()
                    }
                    busy = false
                }
            }) { Text(if (busy) "Проверяю…" else "Включить") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Отмена") } },
    )
}

@Composable
private fun ScPlaylists(top: @Composable () -> Unit, connect: () -> Unit) {
    val nav = LocalNav.current
    val user by Sc.user.collectAsState()
    val res = rememberLoad(user?.id) { Sc.playlists() }
    LazyColumn(Modifier.fillMaxSize()) {
        item { top() }
        item {
            if (user == null) ScConnectCard(connect)
            else LoadBox(res) { list ->
                if (list.isEmpty()) Empty("В профиле нет открытых плейлистов")
                Box(Modifier.padding(16.dp, 6.dp)) { CardGrid(list) { ScPlaylistCard(it) { nav.navigate(Routes.scPlaylist(it.id)) } } }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
fun ScPlaylistCard(p: ScPlaylist, onClick: () -> Unit) = MediaCard(p.cover, p.title, "SoundCloud · ${p.count}", onClick = onClick)

@Composable
private fun ScSearch(top: @Composable () -> Unit) {
    val nav = LocalNav.current
    var text by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(text) {
        delay(450)
        query = text.trim()
    }
    val res = rememberLoad(query) { if (query.isEmpty()) emptyList() else Sc.search(query) }
    val lists = rememberLoad(query) { if (query.isEmpty()) emptyList() else Sc.searchPlaylists(query) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            top()
            ServiceSearchField(text, { text = it }, "Треки и плейлисты в SoundCloud")
        }
        if (query.isEmpty()) item { Empty("Начните вводить запрос. Часть треков SoundCloud отдаёт отрывком — они помечены «30 с».") }
        else {
            lists.data?.takeIf { it.isNotEmpty() }?.let { l -> item { CardRow(l) { p -> ScPlaylistCard(p) { nav.navigate(Routes.scPlaylist(p.id)) } } } }
            val list = res.data
            if (list == null) item { LoadBox(res) {} }
            else if (list.isEmpty()) item { Empty("Ничего не нашлось") }
            else itemsIndexed(list, key = { i, t -> "${t.id}:$i" }) { _, t -> TrackRow(t, { PlayerHub.playTracks(listOf(t)) }) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
fun ScPlaylistScreen(id: Long) {
    val info = rememberLoad(id) { Sc.playlist(id) }
    val p = info.data
    PlaylistPage(Load(p?.tracks, info.error, info.loading, info.reload), p?.cover, "Плейлист SoundCloud", p?.title ?: "Загружаю…", p?.author) { list ->
        ListActions(list, download = false, more = if (list.isEmpty()) emptyList() else listOf("Своя волна по плейлисту" to { PlayerHub.startOwnWave("Волна: ${p?.title}", list) }))
    }
}
