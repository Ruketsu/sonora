package ru.ruketsu.sonora.ui.screens

import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Clear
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
import androidx.compose.material.icons.filled.Settings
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
        val nav = LocalNav.current
        IconButton(onClick = { nav.navigate(Routes.SETTINGS) { launchSingleTop = true } }) {
            Icon(Icons.Default.Settings, "Настройки", tint = Muted)
        }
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

internal enum class Sort(val label: String) { Added("Новые"), Artist("Исполнитель"), Title("Название"), Duration("Длительность") }

internal fun List<Track>.sortedBy(s: Sort): List<Track> = when (s) {
    Sort.Added -> this
    Sort.Artist -> sortedBy { it.artists.firstOrNull()?.name?.lowercase().orEmpty() }
    Sort.Title -> sortedBy { it.title.lowercase() }
    Sort.Duration -> sortedBy { it.durationMs ?: 0 }
}

internal fun List<Track>.filtered(q: String): List<Track> {
    val f = q.trim().lowercase()
    if (f.isEmpty()) return this
    return filter { "${it.title} ${it.artistNames} ${it.albums.firstOrNull()?.title.orEmpty()}".lowercase().contains(f) }
}

@Composable
internal fun SortAndFilter(sort: Sort, onSort: (Sort) -> Unit, filter: String, onFilter: (String) -> Unit) {
    OutlinedTextField(
        filter,
        onFilter,
        placeholder = { Text("Фильтр") },
        trailingIcon = { if (filter.isNotEmpty()) androidx.compose.material3.IconButton(onClick = { onFilter("") }) { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.Clear, "Очистить") } },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    )
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(Sort.entries) { s ->
            FilterChip(sort == s, { onSort(s) }, { Text(s.label) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent))
        }
    }
}

/** Шапка страницы: «назад» (если есть куда), заголовок, значки справа. */
@Composable
internal fun PageBar(title: String, back: Boolean = true, actions: @Composable () -> Unit = {}) {
    val nav = LocalNav.current
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back) IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
        else Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { actions() }
    }
}

/** Поле поиска по списку, которое появляется по значку лупы. */
@Composable
internal fun ListSearch(filter: String, onFilter: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    OutlinedTextField(
        filter,
        onFilter,
        placeholder = { Text("Найти в списке") },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = { IconButton(onClick = { onFilter(""); onClose() }) { Icon(Icons.Default.Close, "Закрыть поиск") } },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(focus),
    )
}

/** Сортировка значком: меню с галочкой у текущей. */
@Composable
internal fun SortButton(sort: Sort, onSort: (Sort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ru.ruketsu.sonora.ui.ActionIcon(Icons.AutoMirrored.Filled.Sort, "Сортировка: ${sort.label}", tint = if (sort != Sort.Added) Accent else MaterialTheme.colorScheme.onSurface) { open = true }
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            Sort.entries.forEach { s ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(s.label, color = if (s == sort) Accent else Color.Unspecified) },
                    leadingIcon = { if (s == sort) Icon(Icons.Default.Check, null, tint = Accent) else Spacer(Modifier.size(24.dp)) },
                    onClick = { open = false; onSort(s) },
                )
            }
        }
    }
}

/** Чипы выбора (источник, раздел). */
@Composable
internal fun PickChips(items: List<String>, selected: Int, onPick: (Int) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(items.size) { i ->
            val on = i == selected
            Text(
                items[i],
                color = if (on) Color.White else Muted,
                fontWeight = if (on) FontWeight.SemiBold else null,
                fontSize = 13.sp,
                maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) Accent else Bg2).clickable { onPick(i) }.padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
    }
}

@Composable
internal fun SourceChip(label: String, on: Boolean) {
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
            PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 16.dp, containerColor = Color.Transparent) {
                listOf("Главная", "Поиск", "Нравится", "Коллекция").forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, maxLines = 1, softWrap = false) })
                }
            }
            when (tab) {
                0 -> HomeScreen()
                1 -> SearchScreen()
                2 -> LikedTracks()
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
fun LocalScreen(initialTab: Int = 0) {
    val ctx = LocalContext.current
    val done by Downloads.done.collectAsState()
    val pending by Downloads.pending.collectAsState()
    val files by Local.files.collectAsState()
    val folders by Local.folders.collectAsState()
    val scanning by Local.scanning.collectAsState()
    var tab by rememberSaveable { mutableStateOf(initialTab) }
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

    var searching by rememberSaveable { mutableStateOf(false) }
    val ownWave by PlayerHub.own.collectAsState()
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            PageBar("На устройстве") {
                ru.ruketsu.sonora.ui.ActionIcon(Icons.Default.Search, "Найти в списке", tint = if (searching) Accent else MaterialTheme.colorScheme.onSurface) { searching = !searching; if (!searching) filter = "" }
            }
            StorageCard(downloaded.size, size, files?.size, inQueue)
            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                ru.ruketsu.sonora.ui.ListActions(
                    shown,
                    download = false,
                    more = buildList {
                        add((if (showFolders) "Скрыть папки" else "Папки со своей музыкой") to { showFolders = !showFolders })
                        add("Пересканировать папки" to { Local.rescan() })
                        if (inQueue > 0) add("Остановить скачивание" to { Downloads.cancelQueued() })
                        if (downloaded.isNotEmpty()) add("Удалить всё скачанное" to { askClear = true })
                    },
                ) {
                    ru.ruketsu.sonora.ui.ActionIcon(Icons.Default.GraphicEq, "Волна по локальным", enabled = all.isNotEmpty(), tint = if (ownWave == "Волна по локальным") Accent else MaterialTheme.colorScheme.onSurface) {
                        PlayerHub.startOwnWave("Волна по локальным", all)
                    }
                    SortButton(sort) { sort = it }
                }
            }
            PickChips(listOf("Все · ${all.size}", "Скачанное · ${downloaded.size}", "Мои файлы · ${own.size}"), tab) { tab = it }
            if (showFolders) FoldersPanel(folders, scanning, ::addFolder, inQueue > 0, downloaded.isNotEmpty()) { askClear = true }
            if (searching) ListSearch(filter, { filter = it }) { searching = false }
        }
        if (files == null && scanning) {
            item { Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator(color = Accent) } }
        } else if (shown.isEmpty()) {
            item {
                Empty(
                    if (tab == 2) "Своих файлов пока нет. В меню ⋮ → «Папки со своей музыкой» добавьте папку."
                    else "Пока пусто. Скачайте треки значком ⬇ на странице плейлиста или добавьте папку со своей музыкой через меню ⋮.",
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

/** Сколько занято скачанным и сколько свободно на телефоне. */
@Composable
private fun StorageCard(count: Int, bytes: Long, ownFiles: Int?, inQueue: Int) {
    val free = remember { runCatching { android.os.StatFs(android.os.Environment.getExternalStorageDirectory().path).availableBytes }.getOrDefault(0L) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(Bg2).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Скачано $count · ${fmtSize(bytes)}", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (free > 0) Text("свободно ${fmtSize(free)}", color = Muted, fontSize = 12.sp)
        }
        Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Bg3)) {
            val k = if (free + bytes > 0) (bytes.toFloat() / (free + bytes)).coerceIn(0.02f, 1f) else 0f
            Box(Modifier.fillMaxWidth(k).height(6.dp).background(Accent2))
        }
        Text(
            listOfNotNull(ownFiles?.let { "своих файлов $it" }, if (inQueue > 0) "в очереди $inQueue" else null).joinToString(" · ").ifEmpty { "работает без интернета" },
            color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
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
