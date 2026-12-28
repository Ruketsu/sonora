package ru.ruketsu.sonora.ui

import ru.ruketsu.sonora.data.isSc
import ru.ruketsu.sonora.data.isSp
import ru.ruketsu.sonora.data.isYa
import ru.ruketsu.sonora.data.src
import ru.ruketsu.sonora.data.canDownload
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.blur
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import ru.ruketsu.sonora.data.DlStatus
import ru.ruketsu.sonora.data.Downloads
import ru.ruketsu.sonora.data.Playlist
import ru.ruketsu.sonora.data.Track
import ru.ruketsu.sonora.data.Ym
import ru.ruketsu.sonora.data.artistNames
import ru.ruketsu.sonora.data.coverUrl
import ru.ruketsu.sonora.data.fmtTime
import ru.ruketsu.sonora.data.isLocal
import ru.ruketsu.sonora.data.isVk
import ru.ruketsu.sonora.data.playable
import ru.ruketsu.sonora.data.text
import ru.ruketsu.sonora.player.PlayerHub
import java.io.File

val LocalNav = staticCompositionLocalOf<NavController> { error("нет навигации") }

/** Ширина карточки: 140 dp в горизонтальных лентах, в сетках — по ширине экрана. */
val LocalCardWidth = androidx.compose.runtime.compositionLocalOf { 140.dp }

/**
 * Сетка карточек на всю ширину: колонок столько, сколько влезает карточек от 140 dp,
 * а сами карточки растягиваются, чтобы не оставалось пустоты справа.
 */
@Composable
fun <T> CardGrid(items: List<T>, card: @Composable (T) -> Unit) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 16.dp
        val cols = maxOf(2, ((maxWidth + gap) / (140.dp + gap)).toInt())
        val w = (maxWidth - gap * (cols - 1)) / cols
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            items.chunked(cols).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalCardWidth provides w) { row.forEach { card(it) } }
                }
            }
        }
    }
}

object Routes {
    // Разделы в порядке нижней панели.
    const val LIKES = "likes"
    const val YANDEX = "yandex"
    const val VK = "vk"
    const val LOCAL = "local"
    const val CHART = "chart"
    const val SETTINGS = "settings"
    fun settings(sec: String) = "settings?sec=$sec"
    // 0.5.0: три главных раздела и вложенные экраны.
    const val HOME = "home"
    const val COLLECTION = "collection"
    const val LIBRARY = "library"
    const val STATIONS = "stations"
    const val SEARCH = "search"
    const val STATS = "stats"
    const val HISTORY = "history"
    fun search(q: String) = "search?q=" + android.net.Uri.encode(q)
    const val EQ = "eq"
    const val YA_COLL = "yacoll/{tab}"
    const val VK_TAB = "vktab/{tab}"
    const val LOCAL_TAB = "localtab/{tab}"
    fun yaColl(tab: Int) = "yacoll/$tab"
    fun vk(tab: Int) = "vktab/$tab"
    fun local(tab: Int) = "localtab/$tab"
    const val VK_PLAYLIST = "vkplaylist/{owner}/{id}?key={key}&title={title}&cover={cover}"
    fun vkPlaylist(owner: Long, id: Long, key: String?, title: String, cover: String? = null) =
        "vkplaylist/$owner/$id?key=${android.net.Uri.encode(key.orEmpty())}&title=${android.net.Uri.encode(title)}&cover=${android.net.Uri.encode(cover.orEmpty())}"
    const val SC_TAB = "soundcloud/{tab}"
    fun sc(tab: Int) = "soundcloud/$tab"
    const val SC_PLAYLIST = "scplaylist/{id}"
    fun scPlaylist(id: Long) = "scplaylist/$id"
    const val SP_TAB = "spotify/{tab}"
    fun sp(tab: Int) = "spotify/$tab"
    const val SP_LIST = "splist/{uri}"
    fun spList(uri: String) = "splist/" + android.net.Uri.encode(uri)
    const val LISTS = "lists"
    const val REPEAT = "repeat"
    fun myList(id: String) = "mylist/$id"
    fun playlist(owner: String, kind: String) = "playlist/$owner/$kind"
    fun album(id: String) = "album/$id"
    fun artist(id: String) = "artist/$id"
}

// ---------- загрузка данных ----------

class Load<T>(val data: T?, val error: String?, val loading: Boolean, val reload: () -> Unit)

@Composable
fun <T> rememberLoad(vararg keys: Any?, block: suspend () -> T): Load<T> {
    var data by remember(*keys) { mutableStateOf<T?>(null) }
    var error by remember(*keys) { mutableStateOf<String?>(null) }
    var loading by remember(*keys) { mutableStateOf(true) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(*keys, tick) {
        loading = true
        error = null
        try {
            data = block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e // ушли с экрана — загрузка отменена, это не ошибка
        } catch (e: Exception) {
            error = e.text()
        }
        loading = false
    }
    return Load(data, error, loading) { tick++ }
}

@Composable
fun <T> LoadBox(load: Load<T>, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    when {
        load.error != null && load.data == null -> ErrorBox(load.error, load.reload, modifier)
        load.data == null -> Box(modifier.fillMaxWidth().padding(32.dp), Alignment.Center) {
            CircularProgressIndicator(color = Accent)
        }
        else -> content(load.data)
    }
}

@Composable
fun ErrorBox(text: String, onRetry: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(16.dp)
            .clip(rounded(12.dp))
            .background(Danger.copy(alpha = 0.12f))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = Danger, modifier = Modifier.weight(1f))
        if (onRetry != null) TextButton(onClick = onRetry) { Text("Повторить") }
    }
}

@Composable
fun Empty(text: String) {
    Text(text, color = Muted, modifier = Modifier.padding(24.dp))
}

// ---------- обложки и карточки ----------

/** Обложка: локальный файл для скачанных треков (работает офлайн) или адрес из сети. */
@Composable
fun CoverImage(url: String?, size: Dp, shape: Shape = rounded(8.dp), localFile: String? = null) {
    Box(
        Modifier.size(size).clip(shape).background(Bg3),
        contentAlignment = Alignment.Center,
    ) {
        val model: Any? = localFile?.let { File(it) } ?: url
        if (model != null) {
            AsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(Icons.Default.MusicNote, null, tint = Muted)
        }
    }
}

@Composable
fun TrackCover(t: Track, size: Dp, shape: Shape = rounded(8.dp)) {
    val done by Downloads.done.collectAsState()
    CoverImage(t.coverUrl(if (size > 100.dp) 400 else 100), size, shape, t.localCover ?: done[t.id]?.cover)
}

@Composable
fun MediaCard(image: String?, title: String, subtitle: String? = null, round: Boolean = false, onClick: () -> Unit) {
    val w = LocalCardWidth.current
    Column(Modifier.width(w).clickable(onClick = onClick)) {
        CoverImage(image, w, if (round) CircleShape else rounded(12.dp))
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
        if (subtitle != null) Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 12.sp)
    }
}

@Composable
fun <T> CardRow(items: List<T>, card: @Composable (T) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(items) { card(it) }
    }
}

@Composable
fun SectionTitle(title: String, action: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 24.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

@Composable
fun PlaylistCard(p: Playlist) {
    val nav = LocalNav.current
    MediaCard(p.coverUrl(), p.title, p.trackCount?.let { "$it треков" } ?: p.owner?.name) {
        nav.navigate(Routes.playlist(p.uid, p.kind))
    }
}

// ---------- строка трека ----------

@Composable
fun TrackRow(
    t: Track,
    onPlay: () -> Unit,
    number: Int? = null,
    onRemove: (() -> Unit)? = null,
    /** Показывать, из какого сервиса трек. */
    tagged: Boolean = false,
    /** Включить копию склеенного трека из другого сервиса. */
    onPick: (Track) -> Unit = { PlayerHub.playTracks(listOf(it)) },
) {
    val current by PlayerHub.current.collectAsState()
    val playing by PlayerHub.playing.collectAsState()
    val liked by PlayerHub.liked.collectAsState()
    val done by Downloads.done.collectAsState()
    val pending by Downloads.pending.collectAsState()
    val copies = listOf(t) + t.also
    val active = current != null && copies.any { it.id == current?.id }
    val tags = tagged || t.also.isNotEmpty()
    var menu by remember { mutableStateOf(false) }
    val alpha = if (t.playable) 1f else 0.4f

    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number != null) {
            Text("$number", color = Muted, modifier = Modifier.width(28.dp), fontSize = 13.sp)
        }
        Box(contentAlignment = Alignment.Center) {
            TrackCover(t, 48.dp)
            if (active) {
                Box(Modifier.size(48.dp).clip(rounded(8.dp)).background(Bg.copy(alpha = 0.55f)), Alignment.Center) {
                    Icon(Icons.Default.GraphicEq, null, tint = if (playing) Accent else Muted)
                }
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                t.title + (t.version?.let { " ($it)" } ?: ""),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.SemiBold,
                color = if (active) Accent else MaterialTheme.colorScheme.onBackground.copy(alpha = alpha),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (tags) copies.map { it.src }.distinct().forEach { ru.ruketsu.sonora.ui.screens.SrcTag(it); Spacer(Modifier.width(4.dp)) }
                when {
                    t.isLocal && tags -> {}
                    t.isLocal -> Icon(Icons.Default.Folder, "Свой файл", tint = Accent2, modifier = Modifier.size(14.dp).padding(end = 2.dp))
                    done.containsKey(t.id) -> Icon(Icons.Default.CheckCircle, "Скачан", tint = Accent2, modifier = Modifier.size(14.dp).padding(end = 2.dp))
                    pending[t.id] == DlStatus.Loading || pending[t.id] == DlStatus.Queued ->
                        // Нажатие на кружок прерывает скачивание этого трека.
                        Box(Modifier.size(22.dp).clickable { Downloads.cancel(listOf(t.id)) }, contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp, color = Accent2)
                        }
                    pending[t.id] == DlStatus.Error -> Icon(Icons.Default.ErrorOutline, "Ошибка загрузки", tint = Danger, modifier = Modifier.size(14.dp).padding(end = 2.dp))
                }
                if (t.preview) Text("30 с ", color = Accent2, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                if (t.contentWarning == "explicit") Text("E ", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    t.artistNames + "  ·  " + fmtTime(t.durationMs ?: 0),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = Muted,
                    fontSize = 13.sp,
                )
            }
        }
        // Склеенная строка: сердечко относится к той копии, что уже в лайках.
        val service = copies.filter { !it.isLocal }
        if (service.isNotEmpty()) {
            val loved = service.firstOrNull { it.id in liked }
            IconButton(onClick = { PlayerHub.toggleLike(loved ?: service.first()) }) {
                val on = loved != null
                Icon(if (on) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Мне нравится", tint = if (on) Danger else Muted)
            }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Ещё", tint = Muted) }
            TrackMenu(t, menu, { menu = false }, onRemove, onPick)
        }
    }
}

@Composable
fun TrackMenu(t: Track, expanded: Boolean, onDismiss: () -> Unit, onRemove: (() -> Unit)? = null, onPick: (Track) -> Unit = {}) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val done by Downloads.done.collectAsState()
    var pickPlaylist by remember { mutableStateOf(false) }

    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem({ Text("Играть следующим") }, { PlayerHub.playNext(t); onDismiss() })
        DropdownMenuItem({ Text("Добавить в очередь") }, { PlayerHub.addToQueue(t); onDismiss() })
        t.also.forEach { c ->
            DropdownMenuItem({ Text(if (c.isLocal) "Включить свой файл" else "Включить из ${c.src.title}" + if (c.isYa) "а" else "") }, { onDismiss(); onPick(c) })
        }
        DropdownMenuItem({ Text("Добавить в плейлист…") }, { pickPlaylist = true; onDismiss() })
        // Для своих файлов действия сервиса не имеют смысла.
        if (!t.isLocal) {
            val dlState = Downloads.pending.value[t.id]
            if (done.containsKey(t.id)) {
                val d = done.getValue(t.id)
                val ctx = androidx.compose.ui.platform.LocalContext.current
                if (d.place == ru.ruketsu.sonora.data.Place.Device) DropdownMenuItem({ Text("Показать файл") }, { onDismiss(); showFile(ctx, java.io.File(d.file)) })
                else DropdownMenuItem({ Text("Сохранить файлом") }, { onDismiss(); Downloads.saveAsFile(t.id) })
                DropdownMenuItem({ Text("Поделиться файлом") }, { onDismiss(); shareFile(ctx, java.io.File(d.file)) })
                DropdownMenuItem({ Text("Удалить загрузку") }, { Downloads.remove(t.id); onDismiss() })
            } else if (dlState == DlStatus.Queued || dlState == DlStatus.Loading) {
                DropdownMenuItem({ Text("Отменить скачивание") }, { Downloads.cancel(listOf(t.id)); onDismiss() })
            } else if (t.canDownload) {
                DropdownMenuItem({ Text("Скачать в приложение") }, { Downloads.download(listOf(t), inApp = true); onDismiss() })
                DropdownMenuItem({ Text("Сохранить файлом") }, { Downloads.download(listOf(t), inApp = false); onDismiss() })
            }
            if (t.isVk || t.isSc || t.isSp) DropdownMenuItem({ Text("Похожие треки") }, { PlayerHub.startTrackWave(t); onDismiss() })
            if ((t.isSc || t.isSp) && t.link != null) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                DropdownMenuItem({ Text(if (t.isSp) "Открыть в Spotify" else "Открыть на SoundCloud") }, {
                    runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(t.link))) }
                    onDismiss()
                })
            }
            if (t.isYa) {
            t.albums.firstOrNull()?.let { a -> DropdownMenuItem({ Text("К альбому") }, { nav.navigate(Routes.album(a.id)); onDismiss() }) }
            t.artists.firstOrNull()?.let { a -> DropdownMenuItem({ Text("К исполнителю") }, { nav.navigate(Routes.artist(a.id)); onDismiss() }) }
            DropdownMenuItem({ Text("Похожие треки") }, {
                onDismiss()
                scope.launch { runCatching { Ym.similarTracks(t.id) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { PlayerHub.playTracks(it) } }
            })
            }
        }
        DropdownMenuItem({ Text("Не ставить в волне") }, { PlayerHub.neverPlay(t); onDismiss() })
        t.artists.firstOrNull()?.name?.takeIf { it.isNotBlank() }?.let { a ->
            DropdownMenuItem({ Text("Не ставить исполнителя") }, { PlayerHub.neverPlayArtist(a); onDismiss() })
        }
        if (onRemove != null) DropdownMenuItem({ Text("Удалить из плейлиста", color = Danger) }, { onRemove(); onDismiss() })
    }
    if (pickPlaylist) ru.ruketsu.sonora.ui.screens.AddToPlaylistDialog(t) { pickPlaylist = false }
}

// ---------- кнопки над списками ----------

/** Круглая кнопка-значок рядом с «Слушать». */
@Composable
fun ActionIcon(icon: ImageVector, desc: String, enabled: Boolean = true, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, Modifier.size(22.dp), tint = if (enabled) tint else tint.copy(alpha = 0.35f)) }
}

/** Меню ⋮ с редкими действиями (перенос, переименование, удаление) — подальше от «Слушать». */
@Composable
fun MoreMenu(items: List<Pair<String, () -> Unit>>) {
    if (items.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        ActionIcon(Icons.Default.MoreVert, "Ещё") { open = true }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEach { (label, action) ->
                androidx.compose.material3.DropdownMenuItem(text = { Text(label) }, onClick = { open = false; action() })
            }
        }
    }
}

/**
 * Ряд действий над списком: «Слушать», значки «Вперемешку» и «Скачать всё»,
 * дальше — свои значки (`extra`) и меню ⋮.
 */
@Composable
fun ListActions(tracks: List<Track>, shuffle: Boolean = true, download: Boolean = true, more: List<Pair<String, () -> Unit>> = emptyList(), extra: @Composable () -> Unit = {}) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = { PlayerHub.playTracks(tracks) }, enabled = tracks.isNotEmpty(), modifier = Modifier.height(44.dp)) {
            Icon(Icons.Default.PlayArrow, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text("Слушать")
        }
        if (shuffle) ActionIcon(Icons.Default.Shuffle, "Вперемешку", enabled = tracks.isNotEmpty()) { PlayerHub.playTracks(tracks.shuffled()) }
        if (download) DownloadAllButton(tracks)
        extra()
        MoreMenu(more)
    }
}

@Composable
fun PlayButtons(tracks: List<Track>, shuffle: Boolean = true) = ListActions(tracks, shuffle = shuffle, download = false)

/** Скачать все треки списка: значок; во время скачивания — кольцо прогресса, нажатие отменяет. */
@Composable
fun DownloadAllButton(tracks: List<Track>) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val done by Downloads.done.collectAsState()
    val pending by Downloads.pending.collectAsState()
    val playable = tracks.filter { it.canDownload }
    val got = playable.count { done.containsKey(it.id) }
    val active = playable.count { pending[it.id] == DlStatus.Queued || pending[it.id] == DlStatus.Loading }
    val all = playable.isNotEmpty() && got == playable.size
    if (active > 0) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable { Downloads.cancel(playable.map { it.id }) },
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.material3.CircularProgressIndicator(
                progress = { if (playable.isEmpty()) 0f else got.toFloat() / playable.size },
                modifier = Modifier.size(38.dp), strokeWidth = 3.dp,
            )
            Icon(Icons.Default.Close, "Отменить скачивание ($got из ${playable.size})", Modifier.size(16.dp))
        }
        return
    }
    ActionIcon(
        if (all) Icons.Default.CheckCircle else Icons.Default.Download,
        if (all) "Все треки скачаны" else "Скачать все треки",
        enabled = playable.isNotEmpty(),
        tint = if (all) Accent2 else MaterialTheme.colorScheme.onSurface,
    ) {
        if (all) android.widget.Toast.makeText(ctx, "Все треки уже скачаны", android.widget.Toast.LENGTH_SHORT).show()
        else {
            Downloads.download(playable)
            android.widget.Toast.makeText(ctx, "Скачиваю ${playable.size - got} тр.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

/**
 * Шапка страницы плейлиста, альбома, исполнителя: фон — размытая обложка, уходящая в цвет фона.
 * Плейлист и альбом — обложка слева, название справа (компактно, больше места трекам);
 * исполнитель — круглое фото по центру.
 */
@Composable
fun Header(image: String?, type: String, title: String, subtitle: String?, round: Boolean = false, art: (@Composable () -> Unit)? = null, actions: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        if (image != null) {
            AsyncImage(
                model = image, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().graphicsLayer { alpha = 0.55f }
                    .then(if (android.os.Build.VERSION.SDK_INT >= 31) Modifier.blur(48.dp) else Modifier),
            )
        }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Bg.copy(alpha = 0.25f), Bg.copy(alpha = 0.7f), Bg))))
        if (round) {
            Column(Modifier.fillMaxWidth().padding(16.dp, 8.dp, 16.dp, 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                CoverImage(image, 132.dp, CircleShape)
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
                if (subtitle != null) Text(subtitle, color = Ink.copy(alpha = 0.7f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(12.dp))
                actions()
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(16.dp, 8.dp, 16.dp, 12.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Box(Modifier.shadow(14.dp, rounded(14.dp))) { art?.invoke() ?: CoverImage(image, 124.dp, rounded(14.dp)) }
                    Column(Modifier.padding(start = 14.dp)) {
                        Text(type.uppercase(), color = Ink.copy(alpha = 0.7f), fontSize = 11.sp, letterSpacing = 1.sp)
                        Text(title, fontSize = 21.sp, lineHeight = 25.sp, fontWeight = FontWeight.ExtraBold, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 2.dp))
                        if (subtitle != null) Text(subtitle, color = Ink.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(14.dp))
                actions()
            }
        }
    }
}
