package ru.ruketsu.sonora.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import ru.ruketsu.sonora.data.DlStatus
import ru.ruketsu.sonora.data.Downloads
import ru.ruketsu.sonora.data.Local
import ru.ruketsu.sonora.data.Track
import ru.ruketsu.sonora.data.YandexSession
import ru.ruketsu.sonora.data.Ym
import ru.ruketsu.sonora.data.artistNames
import ru.ruketsu.sonora.data.fmtSize
import ru.ruketsu.sonora.data.fmtTime
import ru.ruketsu.sonora.player.PlayerHub
import ru.ruketsu.sonora.ui.Accent
import ru.ruketsu.sonora.ui.Accent2
import ru.ruketsu.sonora.ui.Bg2
import ru.ruketsu.sonora.ui.Bg3
import ru.ruketsu.sonora.ui.DownloadAllButton
import ru.ruketsu.sonora.ui.Empty
import ru.ruketsu.sonora.ui.LoadBox
import ru.ruketsu.sonora.ui.LocalNav
import ru.ruketsu.sonora.ui.Muted
import ru.ruketsu.sonora.ui.PixelCat
import ru.ruketsu.sonora.ui.Routes
import ru.ruketsu.sonora.ui.TrackRow
import ru.ruketsu.sonora.ui.rememberLoad

// ---------- общие куски ----------

@Composable
fun SectionHeader(title: String, subtitle: String? = null, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            if (subtitle != null) Text(subtitle, color = Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        action?.invoke()
    }
}

/** Карточка «своей волны» с кнопкой запуска. */
@Composable
fun OwnWaveCard(title: String, text: String, tracks: List<Track>) {
    val own by PlayerHub.own.collectAsState()
    val playing by PlayerHub.playing.collectAsState()
    val on = own == title
    Row(
        Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(Accent.copy(alpha = 0.4f), Accent2.copy(alpha = 0.2f), Bg3)))
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(text, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
        }
        Box(
            Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(if (tracks.isEmpty()) Muted else Color.White)
                .clickable(enabled = tracks.isNotEmpty()) { if (on) PlayerHub.toggle() else PlayerHub.startOwnWave(title, tracks) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (on && playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Запустить волну", tint = Color.Black)
        }
    }
}

private enum class Sort(val label: String) { Added("Новые"), Artist("Исполнитель"), Title("Название"), Duration("Длительность") }

private fun List<Track>.sortedBy(s: Sort): List<Track> = when (s) {
    Sort.Added -> this
    Sort.Artist -> sortedBy { it.artists.firstOrNull()?.name?.lowercase().orEmpty() }
    Sort.Title -> sortedBy { it.title.lowercase() }
    Sort.Duration -> sortedBy { it.durationMs ?: 0 }
}

private fun List<Track>.filtered(q: String): List<Track> {
    val f = q.trim().lowercase()
    if (f.isEmpty()) return this
    return filter { "${it.title} ${it.artistNames} ${it.albums.firstOrNull()?.title.orEmpty()}".lowercase().contains(f) }
}

@Composable
private fun SortAndFilter(sort: Sort, onSort: (Sort) -> Unit, filter: String, onFilter: (String) -> Unit) {
    OutlinedTextField(
        filter,
        onFilter,
        placeholder = { Text("Фильтр") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    )
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(Sort.entries) { s ->
            FilterChip(sort == s, { onSort(s) }, { Text(s.label) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent))
        }
    }
}

// ---------- Мне нравится (общая) ----------

@Composable
fun LikesScreen() {
    val nav = LocalNav.current
    val account by YandexSession.account.collectAsState()
    val likes = rememberLoad(account?.account?.uid) { if (account == null) emptyList() else Ym.likedTracks() }
    var filter by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(Sort.Added) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            SectionHeader("Мне нравится", "Лайки всех подключённых сервисов")
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SourceChip("Яндекс Музыка", account != null)
                SourceChip("VK Музыка — скоро", false)
            }
        }
        if (account == null) {
            item {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    PixelCat(120.dp)
                    Text("Подключите сервис, чтобы здесь появились ваши лайки", color = Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp))
                    Button(onClick = { nav.navigate(Routes.YANDEX) }) { Text("Подключить Яндекс Музыку") }
                }
            }
            return@LazyColumn
        }
        val all = likes.data
        if (all == null) {
            item { LoadBox(likes) {} }
            return@LazyColumn
        }
        val shown = all.filtered(filter).sortedBy(sort)
        item {
            OwnWaveCard("Волна по лайкам", "Только любимые треки — по истории и похожести", all)
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { PlayerHub.playTracks(shown) }, enabled = shown.isNotEmpty()) { Text("Слушать") }
                DownloadAllButton(all)
            }
            Text("${shown.size} треков · ${fmtTime(shown.sumOf { it.durationMs ?: 0 })}", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(16.dp, 8.dp))
            SortAndFilter(sort, { sort = it }, filter, { filter = it })
        }
        itemsIndexed(shown, key = { i, t -> "${t.id}:$i" }) { i, t -> TrackRow(t, { PlayerHub.playTracks(shown, i) }) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun SourceChip(label: String, on: Boolean) {
    Text(
        (if (on) "✓ " else "") + label,
        color = if (on) Accent2 else Muted,
        fontSize = 13.sp,
        modifier = Modifier.clip(RoundedCornerShape(15.dp)).background(Bg3).padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

// ---------- Яндекс Музыка ----------

/** Показывает содержимое Яндекса только после входа; до этого — форму входа. */
@Composable
fun YandexGate(content: @Composable () -> Unit) {
    val checked by YandexSession.checked.collectAsState()
    val account by YandexSession.account.collectAsState()
    when {
        !checked -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = Accent) }
        account == null -> YandexLoginPanel()
        else -> content()
    }
}

@Composable
fun YandexScreen() {
    var tab by rememberSaveable { mutableStateOf(0) }
    val account by YandexSession.account.collectAsState()
    var askLogout by remember { mutableStateOf(false) }
    YandexGate {
        Column(Modifier.fillMaxSize()) {
            val a = account
            val plus = a?.plus?.hasPlus == true
            SectionHeader(
                "Яндекс Музыка",
                listOfNotNull(a?.account?.displayName ?: a?.account?.login, if (plus) "Плюс активен" else "без Плюса — 30 сек").joinToString(" · "),
            ) {
                IconButton(onClick = { askLogout = true }) { Icon(Icons.AutoMirrored.Filled.Logout, "Выйти", tint = Muted) }
            }
            PrimaryTabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
                listOf("Главная", "Поиск", "Коллекция").forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
                }
            }
            when (tab) {
                0 -> HomeScreen()
                1 -> SearchScreen()
                else -> CollectionScreen()
            }
        }
    }
    if (askLogout) {
        AlertDialog(
            onDismissRequest = { askLogout = false },
            title = { Text("Выйти из Яндекс Музыки?") },
            text = { Text("Загрузки и свои файлы останутся на устройстве.") },
            confirmButton = { TextButton(onClick = { askLogout = false; YandexSession.logout() }) { Text("Выйти") } },
            dismissButton = { TextButton(onClick = { askLogout = false }) { Text("Отмена") } },
        )
    }
}

// ---------- VK Музыка ----------

@Composable
fun VkScreen() {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        PixelCat(140.dp)
        Text("VK Музыка", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
        Text("Скоро: вход в VK, своя волна, поиск и коллекция.", color = Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
    }
}

// ---------- Локально ----------

/** Путь в файловой системе из папки, выбранной системным диалогом (SAF). */
private fun treeToPath(uri: Uri): String? = runCatching {
    val docId = DocumentsContract.getTreeDocumentId(uri) // «primary:Music/Rock»
    val volume = docId.substringBefore(':')
    val rel = docId.substringAfter(':', "")
    val base = if (volume.equals("primary", true)) Environment.getExternalStorageDirectory().path else "/storage/$volume"
    if (rel.isBlank()) base else "$base/$rel"
}.getOrNull()

private val audioPermission =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

@Composable
fun LocalScreen() {
    val ctx = LocalContext.current
    val done by Downloads.done.collectAsState()
    val pending by Downloads.pending.collectAsState()
    val files by Local.files.collectAsState()
    val folders by Local.folders.collectAsState()
    val scanning by Local.scanning.collectAsState()
    var tab by rememberSaveable { mutableStateOf(0) }
    var filter by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(Sort.Added) }
    var showFolders by rememberSaveable { mutableStateOf(false) }
    var askClear by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { if (Local.files.value == null) Local.rescan() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(::treeToPath)?.let { Local.setFolders(Local.folders.value + it) }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { picker.launch(null) }
    fun addFolder() {
        if (ContextCompat.checkSelfPermission(ctx, audioPermission) == PackageManager.PERMISSION_GRANTED) picker.launch(null)
        else permission.launch(audioPermission)
    }

    val downloaded = done.values.sortedByDescending { it.added }
    val downloadedPaths = downloaded.map { it.file }.toSet()
    // Скачанное лежит в Music/Sonora — если эта папка добавлена, не показываем файлы дважды.
    val own = files.orEmpty().filter { it.file !in downloadedPaths }
    val all = downloaded.map { it.track } + own
    val base = when (tab) {
        1 -> downloaded.map { it.track }
        2 -> own
        else -> all
    }
    val shown = base.filtered(filter).sortedBy(sort)
    val size = downloaded.sumOf { it.size }
    val inQueue = pending.values.count { it == DlStatus.Queued || it == DlStatus.Loading }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            SectionHeader(
                "Локально",
                "Скачано ${downloaded.size} (${fmtSize(size)}), своих файлов ${files?.size ?: "…"}" + (if (inQueue > 0) " · в очереди $inQueue" else ""),
            ) {
                IconButton(onClick = { showFolders = !showFolders }) { Icon(Icons.Default.Folder, "Папки", tint = if (showFolders) Accent else Muted) }
            }
            OwnWaveCard("Волна по локальным", "Работает без интернета — по истории, лайкам и похожести", all)
            if (showFolders) FoldersPanel(folders, scanning, ::addFolder, inQueue > 0, downloaded.isNotEmpty()) { askClear = true }
            PrimaryTabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
                listOf("Все (${all.size})", "Скачанные (${downloaded.size})", "Мои файлы (${own.size})").forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, fontSize = 13.sp) })
                }
            }
            Row(Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { PlayerHub.playTracks(shown) }, enabled = shown.isNotEmpty()) { Text("Слушать") }
                OutlinedButton(onClick = { PlayerHub.playTracks(shown.shuffled()) }, enabled = shown.isNotEmpty()) { Text("Вперемешку") }
            }
            SortAndFilter(sort, { sort = it }, filter, { filter = it })
        }
        if (files == null && scanning) {
            item { Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator(color = Accent) } }
        } else if (shown.isEmpty()) {
            item {
                Empty(
                    if (tab == 2) "Своих файлов пока нет. Нажмите на значок папки вверху и добавьте папку с музыкой."
                    else "Пока пусто. Скачайте треки кнопкой «Скачать» или добавьте папку со своей музыкой.",
                )
            }
        }
        itemsIndexed(shown, key = { i, t -> "${t.id}:$i" }) { i, t -> TrackRow(t, { PlayerHub.playTracks(shown, i) }) }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (askClear) {
        AlertDialog(
            onDismissRequest = { askClear = false },
            title = { Text("Удалить все скачанные треки?") },
            text = { Text("Будет освобождено ${fmtSize(size)}. Свои файлы не затрагиваются.") },
            confirmButton = { TextButton(onClick = { askClear = false; Downloads.removeAll() }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { askClear = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun FoldersPanel(
    folders: List<String>,
    scanning: Boolean,
    onAdd: () -> Unit,
    queueActive: Boolean,
    hasDownloads: Boolean,
    onClearDownloads: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(14.dp)).background(Bg2).padding(12.dp)) {
        Text("Папки со своей музыкой", fontWeight = FontWeight.SemiBold)
        if (folders.isEmpty()) Text("Не выбраны", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
        folders.forEach { f ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Folder, null, tint = Muted, modifier = Modifier.size(18.dp))
                Text(f, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                IconButton(onClick = { Local.setFolders(folders - f) }) { Icon(Icons.Default.Close, "Убрать папку", tint = Muted) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onAdd) { Icon(Icons.Default.CreateNewFolder, null); Text(" Добавить") }
            TextButton(onClick = { Local.rescan() }, enabled = !scanning) { Icon(Icons.Default.Refresh, null); Text(if (scanning) " Сканирую…" else " Обновить") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (queueActive) TextButton(onClick = { Downloads.cancelQueued() }) { Text("Остановить скачивание") }
            if (hasDownloads) TextButton(onClick = onClearDownloads) { Icon(Icons.Default.Delete, null); Text(" Удалить скачанное") }
        }
    }
}
