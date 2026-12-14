package ru.ruketsu.sonora.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toArgb
import kotlin.math.sin
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.ruketsu.sonora.data.Downloads
import ru.ruketsu.sonora.data.Local
import ru.ruketsu.sonora.data.StationInfo
import ru.ruketsu.sonora.data.Track
import ru.ruketsu.sonora.data.Vk
import ru.ruketsu.sonora.data.Ym
import ru.ruketsu.sonora.data.artistNames
import ru.ruketsu.sonora.data.trackList
import androidx.compose.ui.focus.focusRequester
import ru.ruketsu.sonora.data.YandexSession
import ru.ruketsu.sonora.player.AudioFx
import ru.ruketsu.sonora.player.PlayerHub
import ru.ruketsu.sonora.ui.*

// ---------- общая шапка разделов ----------

/** Шапка трёх главных разделов: шестерёнка — настройки, питомец по центру, лупа — поиск. */
@Composable
fun TopHeader(title: String? = null) {
    val nav = LocalNav.current
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIcon(Icons.Default.Settings, "Настройки") { nav.navigate(Routes.SETTINGS) }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (title != null) Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            else Box(
                Modifier.size(46.dp).clip(CircleShape).background(Bg2).border(2.dp, Color(0xFFC9437A), CircleShape),
                contentAlignment = Alignment.Center,
            ) { PixelCat(32.dp, pick = true) }
        }
        RoundIcon(Icons.Default.Search, "Поиск") { nav.navigate(Routes.SEARCH) }
    }
}

/** Шапка вложенного экрана: «назад» и заголовок. */
@Composable
fun BackHeader(title: String, action: (@Composable () -> Unit)? = null) {
    val nav = LocalNav.current
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(Bg2).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color(0xFFD6D2E6), modifier = Modifier.size(21.dp))
    }
}

// ---------- Главная: волна и станции ----------

const val ALL_WAVE = "Моя волна · Общая"
private val SRC = listOf("all" to "Общая", "yandex" to "Яндекс", "vk" to "VK")

private fun ids(key: String) = Local.setting(key)?.split(",")?.filter { it.isNotBlank() }.orEmpty()

/** Включить станцию Яндекса целиком и запомнить её в недавних. */
fun playStation(s: StationInfo) {
    Local.setSetting("recent_stations", (listOf(s.id) + ids("recent_stations").filter { it != s.id }).take(12).joinToString(","))
    Local.setSetting("wave_src", "yandex")
    PlayerHub.startWave(s.id, s.name)
}

@Composable
fun WaveHomeScreen() {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val account by YandexSession.account.collectAsState()
    val vkUser by Vk.user.collectAsState()
    val vkMine by Vk.mine.collectAsState()
    val wave by PlayerHub.wave.collectAsState()
    val own by PlayerHub.own.collectAsState()
    val playing by PlayerHub.playing.collectAsState()
    val buffering by PlayerHub.buffering.collectAsState()
    var src by rememberSaveable { mutableStateOf(Local.setting("wave_src") ?: "all") }
    var busy by remember { mutableStateOf(false) }
    val yaReady = account != null
    val forYou = rememberLoad(yaReady) { if (yaReady) Ym.stations() else emptyList() }
    val all = rememberLoad(yaReady) { if (yaReady) Ym.stationsAll() else emptyList() }

    val active = when {
        wave != null -> "yandex"
        own == PlayerHub.VK_WAVE -> "vk"
        own == ALL_WAVE -> "all"
        else -> null
    }
    val mine = active == src
    val canPlay = when (src) { "yandex" -> yaReady; "vk" -> vkUser != null; else -> true }

    fun play() {
        if (mine) return PlayerHub.toggle()
        when (src) {
            "yandex" -> PlayerHub.startWave()
            "vk" -> PlayerHub.startVkWave()
            else -> scope.launch {
                busy = true
                val tracks = buildList {
                    if (yaReady) addAll(runCatching { Ym.likedTracks() }.getOrDefault(emptyList()))
                    addAll(vkMine.orEmpty())
                    addAll(Downloads.done.value.values.map { it.track })
                    addAll(Local.files.value.orEmpty())
                }.distinctBy { it.id }
                busy = false
                if (tracks.isNotEmpty()) PlayerHub.startOwnWave(ALL_WAVE, tracks, 0.3f)
            }
        }
    }

    val fav = remember(wave) { ids("fav_stations") }
    val shelf = remember(forYou.data, all.data, wave) {
        val byId = (forYou.data.orEmpty() + all.data.orEmpty()).associateBy { it.id }
        val list = (fav + ids("recent_stations")).distinct().mapNotNull { id -> byId[id]?.let { it to (id in fav) } }.toMutableList()
        forYou.data.orEmpty().filter { it.id != "user:onyourwave" && list.none { p -> p.first.id == it.id } }.forEach { if (list.size < 3) list += it to false }
        list.take(3)
    }

    LazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        item { TopHeader() }
        item {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Bg2).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SRC.forEach { (k, label) ->
                    val on = src == k
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (on) Bg3 else Color.Transparent)
                            .clickable { src = k; Local.setSetting("wave_src", k) }.padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            color = when {
                                !on -> Muted
                                k == "yandex" -> Color(0xFFF2C94C)
                                k == "vk" -> Color(0xFF6EA2FF)
                                else -> Color.White
                            },
                        )
                    }
                }
            }
        }
        item {
            val w = wave
            val title = if (mine && w != null && w.station != "user:onyourwave" && !w.station.startsWith("wave:")) w.title else "Моя волна"
            Box(Modifier.fillMaxWidth().height(430.dp).padding(top = 8.dp), contentAlignment = Alignment.TopCenter) {
                Horizon(waveBase(src), mine && playing, Modifier.matchParentSize())
                Column(Modifier.padding(top = 46.dp, start = 24.dp, end = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(76.dp).clip(CircleShape).background(Color.White).clickable {
                            if (canPlay) play() else nav.navigate(Routes.SETTINGS)
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (busy || (mine && buffering)) CircularProgressIndicator(color = Color(0xFF121018), modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                        else Icon(if (mine && playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = Color(0xFF121018), modifier = Modifier.size(40.dp))
                    }
                    Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when (src) {
                            "all" -> "Яндекс, VK и ваши файлы — вперемешку"
                            "yandex" -> if (yaReady) "По вашему вкусу в Яндекс Музыке" else "Войдите в Яндекс Музыку в настройках"
                            else -> if (vkUser != null) "Рекомендации VK Музыки" else "Подключите VK в настройках"
                        },
                        color = Muted, fontSize = 13.sp,
                    )
                }
            }
        }
        if (src != "vk" && yaReady) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Избранные и недавние", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    shelf.forEach { (s, isFav) -> StationCard(s, isFav, wave?.station == s.id, Modifier.weight(1f)) { playStation(s) } }
                    repeat(3 - shelf.size) { Spacer(Modifier.weight(1f)) }
                }
                Box(
                    Modifier.padding(16.dp).fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).background(Bg2).clickable { nav.navigate(Routes.STATIONS) },
                    contentAlignment = Alignment.Center,
                ) { Text("Все станции  ›", fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
private fun waveBase(src: String): Color = when (src) {
    "yandex" -> Color(0xFFFF8A1E)
    "vk" -> Color(0xFF3F7EE8)
    else -> Accent
}

private class HorizonPalette(val glow: Color, val layers: List<Color>, val edges: List<Color>)

/** Палитра из одного цвета: соседние оттенки, дальняя волна светлее, ближняя глубже. */
private fun horizonPalette(base: Color): HorizonPalette {
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.colorToHSL(base.toArgb(), hsl)
    val h = hsl[0]
    val s = hsl[1].coerceIn(0.5f, 0.85f)
    fun c(dh: Float, sat: Float, l: Float): Color {
        val hh = ((h + dh) % 360f + 360f) % 360f
        return Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(hh, sat.coerceIn(0f, 1f), l)))
    }
    return HorizonPalette(
        glow = c(8f, s, 0.66f),
        layers = listOf(c(16f, s * 0.6f, 0.42f), c(4f, s * 0.8f, 0.34f), c(-8f, s * 0.85f, 0.22f)),
        edges = listOf(c(16f, s * 0.7f, 0.7f), c(4f, s, 0.66f), c(-8f, s, 0.6f)),
    )
}

/** «Горизонт»: слои волн и свечение над ними; при игре волны выше и быстрее. */
@Composable
private fun Horizon(base: Color, playing: Boolean, modifier: Modifier) {
    val pal = remember(base) { horizonPalette(base) }
    val amp by animateFloatAsState(if (playing) 1f else 0f, tween(1400), label = "horizon")
    val ampNow by rememberUpdatedState(amp)
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { n ->
                if (last != 0L) t += ((n - last) / 1e9f).coerceAtMost(0.05f) * (0.35f + ampNow * 0.9f)
                last = n
            }
        }
    }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val s = h / 400f
        drawRect(Brush.radialGradient(0f to pal.glow.copy(alpha = 0.42f + amp * 0.18f), 0.5f to pal.glow.copy(alpha = 0.12f + amp * 0.06f), 1f to Color.Transparent, center = Offset(w / 2, h * 0.3f), radius = h * 0.42f))
        val layers = listOf(Triple(0.5f, 0.9f, pal.layers[0]), Triple(0.64f, 0.95f, pal.layers[1]), Triple(0.8f, 1f, pal.layers[2]))
        val step = maxOf(6f, w / 120f)
        val fx = 6f / w
        layers.forEachIndexed { i, (lv, alpha, c) ->
            val a = (14f + amp * 26f) * (1f + i * 0.25f) * s
            val crest = Path()
            val path = Path().apply {
                moveTo(0f, h)
                var x = 0f
                while (x <= w + step) {
                    val y = h * lv + sin(x * fx * 1.6f + t * (0.6f + i * 0.25f) + i) * a + sin(x * fx * 4.5f + t * 0.9f + i * 2) * a * 0.35f
                    lineTo(x, y)
                    if (x == 0f) crest.moveTo(x, y) else crest.lineTo(x, y)
                    x += step
                }
                lineTo(w, h)
                close()
            }
            drawPath(path, Brush.verticalGradient(0f to c.copy(alpha = alpha), 0.5f to c.copy(alpha = alpha * 0.75f), 1f to Color.Transparent, startY = h * lv - a, endY = h))
            drawPath(crest, pal.edges[i].copy(alpha = 0.55f + amp * 0.25f), style = androidx.compose.ui.graphics.drawscope.Stroke(width = maxOf(1f, 1.5f * h / 400f)))
        }
    }
}

private fun stationColor(s: StationInfo): Color =
    runCatching { Color(android.graphics.Color.parseColor(s.color)) }.getOrDefault(Color(0xFF7A5CFF))

@Composable
private fun StationCard(s: StationInfo, fav: Boolean, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.height(66.dp).clip(RoundedCornerShape(14.dp)).background(stationColor(s))
            .then(if (on) Modifier.border(2.dp, Color.White, RoundedCornerShape(14.dp)) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(if (fav) "★ избранное" else "недавно", fontSize = 10.sp, color = Color.White.copy(alpha = 0.85f))
        Text(s.name, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private val GROUPS = listOf(
    "fav" to listOf<String>(),
    "Настроение" to listOf("mood", "mix-by-mood"),
    "Занятие" to listOf("activity", "tempo", "mix-by-activity", "mix-by-tempo"),
    "Жанр" to listOf("genre", "mix-by-genre", "micro-genre", "mix-by-micro-genre"),
    "Эпоха" to listOf("epoch"),
    "Язык" to listOf("local-language"),
    "Подборки" to listOf("personal", "editorial", "author"),
)

/** «Все станции»: группы, поиск, звёздочка — в избранное на главной. */
@Composable
fun StationsScreen() {
    val all = rememberLoad { Ym.stationsAll() }
    val wave by PlayerHub.wave.collectAsState()
    var fav by remember { mutableStateOf(ids("fav_stations")) }
    var tab by rememberSaveable { mutableStateOf(if (ids("fav_stations").isNotEmpty()) 0 else 1) }
    var q by rememberSaveable { mutableStateOf("") }
    val f = q.trim().lowercase()
    val list = when {
        f.isNotEmpty() -> all.data.orEmpty().filter { it.name.lowercase().contains(f) }
        tab == 0 -> fav.mapNotNull { id -> all.data.orEmpty().firstOrNull { it.id == id } }
        else -> all.data.orEmpty().filter { it.kind in GROUPS[tab].second }
    }.distinctBy { it.id }
    fun toggleFav(id: String) {
        fav = if (id in fav) fav - id else listOf(id) + fav
        Local.setSetting("fav_stations", fav.joinToString(","))
    }
    Column(Modifier.fillMaxSize()) {
        BackHeader("Станции")
        OutlinedTextField(
            q, { q = it },
            placeholder = { Text(all.data?.let { "Поиск по ${it.size} станциям" } ?: "Поиск станции") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Icons.Default.Clear, "Очистить") } },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (f.isEmpty()) {
            LazyRow(contentPadding = PaddingValues(16.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(GROUPS) { i, (name, _) -> ChipPill(if (i == 0) "★ Избранное" else name, tab == i) { tab = i } }
            }
        }
        LoadBox(all) {
            if (list.isEmpty()) Empty(if (tab == 0 && f.isEmpty()) "Отметьте звёздочкой станции — они появятся здесь и на главной." else "Ничего не нашлось")
            LazyColumn(contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list.chunked(2)) { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { s ->
                            Box(
                                Modifier.weight(1f).height(68.dp).clip(RoundedCornerShape(14.dp)).background(stationColor(s))
                                    .then(if (wave?.station == s.id) Modifier.border(2.dp, Color.White, RoundedCornerShape(14.dp)) else Modifier)
                                    .clickable { playStation(s) }.padding(10.dp),
                            ) {
                                Text(s.name, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart).padding(end = 22.dp))
                                Text(
                                    if (s.id in fav) "★" else "☆",
                                    color = if (s.id in fav) Color(0xFFFFD75E) else Color.White.copy(alpha = 0.8f),
                                    fontSize = 19.sp,
                                    modifier = Modifier.align(Alignment.TopEnd).clickable { toggleFav(s.id) },
                                )
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ChipPill(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) Accent else Bg2).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
    ) { Text(label, color = if (on) Color.White else Color(0xFFC9C4DA), fontSize = 13.sp, maxLines = 1, softWrap = false) }
}

// ---------- Коллекция ----------

@Composable
fun CollectionHubScreen() {
    val nav = LocalNav.current
    val account by YandexSession.account.collectAsState()
    val vkUser by Vk.user.collectAsState()
    val yaReady = account != null
    val vkReady = vkUser != null
    var src by rememberSaveable { mutableStateOf(Local.setting("coll_src") ?: "all") }
    val ya = yaReady && src != "vk"
    val vkOn = vkReady && src != "yandex"
    val mine = rememberLoad(yaReady) { if (yaReady) Ym.myPlaylists() + Ym.likedPlaylists() else emptyList() }
    val albums = rememberLoad(yaReady) { if (yaReady) Ym.likedAlbums() else emptyList() }
    val artists = rememberLoad(yaReady) { if (yaReady) Ym.likedArtists() else emptyList() }
    val chart = rememberLoad(yaReady) { if (yaReady) Ym.chart() else null }
    val releases = rememberLoad(yaReady) { if (yaReady) Ym.newReleases() else emptyList() }
    val vkPl = rememberLoad(vkReady) { if (vkReady) Vk.playlists() else emptyList() }

    LazyColumn(Modifier.fillMaxSize()) {
        item { TopHeader() }
        item {
            LazyRow(contentPadding = PaddingValues(16.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf("all" to "Все", "yandex" to "Яндекс", "vk" to "VK")) { (k, label) ->
                    ChipPill(label, src == k) { src = k; Local.setSetting("coll_src", k) }
                }
            }
        }
        if (!yaReady && !vkReady) item { Empty("Подключите Яндекс Музыку или VK в настройках — здесь появятся плейлисты, альбомы и исполнители.") }
        val yaLists = if (ya) mine.data.orEmpty() else emptyList()
        val vkLists = if (vkOn) vkPl.data.orEmpty() else emptyList()
        if (yaLists.isNotEmpty() || vkLists.isNotEmpty()) item {
            ShelfTitle("Плейлисты", "Все") { if (src == "vk") nav.navigate(Routes.vk(2)) else nav.navigate(Routes.yaColl(1)) }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(yaLists) { PlaylistCard(it) }
                items(vkLists) { p -> MediaCard(p.cover, p.title, "VK · ${p.count}") { nav.navigate(Routes.vkPlaylist(p.owner_id, p.id, p.access_key, p.title)) } }
            }
        }
        if (ya && albums.data.orEmpty().isNotEmpty()) item {
            ShelfTitle("Альбомы", "Все") { nav.navigate(Routes.yaColl(2)) }
            CardRow(albums.data.orEmpty()) { AlbumCard(it) }
        }
        if (ya && artists.data.orEmpty().isNotEmpty()) item {
            ShelfTitle("Исполнители", "Все") { nav.navigate(Routes.yaColl(3)) }
            CardRow(artists.data.orEmpty()) { ArtistCard(it) }
        }
        if (vkOn) item {
            ShelfTitle("VK Музыка")
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HubLink("Мои аудио", Icons.Default.LibraryMusic, Modifier.weight(1f)) { nav.navigate(Routes.vk(0)) }
                HubLink("Подборки", Icons.Default.AutoAwesome, Modifier.weight(1f)) { nav.navigate(Routes.vk(3)) }
            }
        }
        val tracks = chart.data?.trackList()?.take(5)
        if (ya && tracks != null) {
            item { ShelfTitle("Чарт", "Весь чарт") { nav.navigate(Routes.CHART) } }
            itemsIndexed(tracks) { i, t -> TrackRow(t, { PlayerHub.playTracks(tracks, i) }, number = i + 1) }
        }
        if (ya && releases.data.orEmpty().isNotEmpty()) item {
            ShelfTitle("Новые релизы")
            CardRow(releases.data.orEmpty().take(20)) { AlbumCard(it) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun ShelfTitle(title: String, more: String? = null, onMore: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (more != null) TextButton(onClick = onMore) { Text("$more ›", color = Accent) }
    }
}

@Composable
private fun HubLink(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(54.dp).clip(RoundedCornerShape(14.dp)).background(Bg2).clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, tint = Color(0xFF6EA2FF))
        Text(label, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

// ---------- Медиатека ----------

@Composable
fun LibraryScreen() {
    val nav = LocalNav.current
    val account by YandexSession.account.collectAsState()
    val vkUser by Vk.user.collectAsState()
    val vkMine by Vk.mine.collectAsState()
    val done by Downloads.done.collectAsState()
    val files by Local.files.collectAsState()
    val yaReady = account != null
    val likes = rememberLoad(yaReady) { if (yaReady) Ym.likedTracks() else emptyList() }
    LaunchedEffect(Unit) { if (Local.files.value == null) Local.rescan() }
    val liked = (likes.data.orEmpty() + vkMine.orEmpty()).distinctBy { it.id }
    val downloaded = done.values.sortedByDescending { it.added }.map { it.track }
    val paths = done.values.map { it.file }.toSet()
    val own = files.orEmpty().filter { it.file !in paths }
    val history = remember { Local.history(10).map { it.first } }

    LazyColumn(Modifier.fillMaxSize()) {
        item { TopHeader() }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val services = listOfNotNull(if (yaReady) "Яндекс" else null, if (vkUser != null) "VK" else null).joinToString(", ").ifEmpty { "нет сервисов" }
                LibCard("Мне нравится", "${liked.size} треков · $services", Icons.Default.Favorite, listOf(Color(0xFF8A2E5A), Color(0xFF4B2A8A)), liked) { nav.navigate(Routes.LIKES) }
                LibCard(
                    "На устройстве",
                    "${downloaded.size} скачано · " + (files?.let { "${own.size} своих файлов" } ?: "ищу файлы…"),
                    Icons.Default.Download, listOf(Color(0xFF1F6B5F), Color(0xFF24455F)), downloaded + own,
                ) { nav.navigate(Routes.local(0)) }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Bg2).clickable { nav.navigate(Routes.STATS) }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF3B2D6B)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.GraphicEq, null, tint = Color.White)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Статистика", fontWeight = FontWeight.Bold)
                        Text("Сколько слушали, топ исполнителей и треков", color = Muted, fontSize = 12.sp)
                    }
                    Text("›", color = Muted, fontSize = 22.sp)
                }
            }
        }
        if (history.isNotEmpty()) {
            item { ShelfTitle("Недавно слушали") }
            itemsIndexed(history) { _, t -> TrackRow(t, { PlayerHub.playTracks(listOf(t)) }) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun LibCard(title: String, sub: String, icon: ImageVector, colors: List<Color>, tracks: List<Track>, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(colors)).clickable(onClick = onOpen).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(54.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(sub, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, maxLines = 2)
        }
        Box(
            Modifier.size(42.dp).clip(CircleShape).background(if (tracks.isEmpty()) Color.White.copy(alpha = 0.4f) else Color.White)
                .clickable(enabled = tracks.isNotEmpty()) { PlayerHub.playTracks(tracks) },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Default.PlayArrow, "Слушать", tint = Color(0xFF121018)) }
    }
}

// ---------- Поиск по всем сервисам ----------

@Composable
fun GlobalSearchScreen(initial: String = "") {
    val account by YandexSession.account.collectAsState()
    val vkUser by Vk.user.collectAsState()
    val files by Local.files.collectAsState()
    val done by Downloads.done.collectAsState()
    var text by rememberSaveable { mutableStateOf(initial) }
    var query by rememberSaveable { mutableStateOf(initial) }
    var src by rememberSaveable { mutableStateOf("all") }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { if (initial.isBlank()) runCatching { focus.requestFocus() } }
    LaunchedEffect(text) {
        delay(450)
        query = text.trim()
    }
    val yaRes = rememberLoad(query, account != null) { if (query.isBlank() || account == null) null else Ym.search(query, "all") }
    val vkRes = rememberLoad(query, vkUser != null) { if (query.isBlank() || vkUser == null) null else Vk.search(query) }
    val norm = { s: String -> s.lowercase().replace('ё', 'е') }
    val local = if (query.isBlank()) emptyList() else (done.values.map { it.track } + files.orEmpty()).distinctBy { it.id }
        .filter { norm(it.title + " " + it.artistNames).contains(norm(query)) }
    val nav = LocalNav.current

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 14.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
            OutlinedTextField(
                text, { text = it },
                placeholder = { Text("Трек, исполнитель, альбом") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { text = "" }) { Icon(Icons.Default.Clear, "Очистить") } },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f).focusRequester(focus),
            )
        }
        LazyRow(contentPadding = PaddingValues(16.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(listOf("all" to "Все", "yandex" to "Яндекс", "vk" to "VK", "files" to "Файлы")) { (k, label) -> ChipPill(label, src == k) { src = k } }
        }
        if (query.isBlank()) {
            Empty("Ищите сразу в Яндекс Музыке, VK и своих файлах. Трек из поиска играет один, дальше — волна по нему.")
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            val ya = yaRes.data
            if (src == "all" || src == "yandex") {
                val tr = ya?.tracks?.results.orEmpty()
                if (tr.isNotEmpty()) {
                    item { ShelfTitle("Яндекс Музыка") }
                    items(if (src == "all") tr.take(6) else tr) { t -> TrackRow(t, { PlayerHub.playTracks(listOf(t)) }) }
                }
                ya?.artists?.results?.takeIf { it.isNotEmpty() }?.let { list -> item { ShelfTitle("Исполнители"); CardRow(list) { ArtistCard(it) } } }
                ya?.albums?.results?.takeIf { it.isNotEmpty() }?.let { list -> item { ShelfTitle("Альбомы"); CardRow(list) { AlbumCard(it) } } }
                if (account != null && yaRes.data == null) item { LoadBox(yaRes) {} }
            }
            if (src == "all" || src == "vk") {
                val v = vkRes.data.orEmpty()
                if (v.isNotEmpty()) {
                    item { ShelfTitle("VK Музыка") }
                    items(if (src == "all") v.take(6) else v) { t -> TrackRow(t, { PlayerHub.playTracks(listOf(t)) }) }
                }
            }
            if ((src == "all" || src == "files") && local.isNotEmpty()) {
                item { ShelfTitle("На телефоне") }
                items(local) { t -> TrackRow(t, { PlayerHub.playTracks(listOf(t)) }) }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

// ---------- Эквалайзер ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EqualizerScreen() {
    val a by AudioFx.prefs.collectAsState()
    val fx = AudioFx
    Column(Modifier.fillMaxSize()) {
        BackHeader("Эквалайзер") { Switch(checked = a.eqOn, onCheckedChange = { fx.set(a.copy(eqOn = it)) }, modifier = Modifier.padding(end = 10.dp)) }
        LazyColumn(contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp)) {
            item { Text("Работает для всех треков: Яндекс, VK и файлы", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp)) }
            item {
                fx.BANDS.forEachIndexed { i, hz ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (hz >= 1000) "${hz / 1000} кГц" else "$hz Гц", fontSize = 12.sp, color = Muted, modifier = Modifier.width(58.dp))
                        Slider(
                            value = a.gains.getOrElse(i) { 0 }.toFloat(),
                            onValueChange = { v -> fx.set(a.copy(gains = a.gains.toMutableList().also { it[i] = v.toInt() }, preset = "Свой", eqOn = true)) },
                            valueRange = -12f..12f,
                            steps = 23,
                            enabled = a.eqOn,
                            modifier = Modifier.weight(1f),
                        )
                        val g = a.gains.getOrElse(i) { 0 }
                        Text((if (g > 0) "+" else "") + g, fontSize = 12.sp, modifier = Modifier.width(32.dp))
                    }
                }
            }
            item {
                Text("Пресеты", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    fx.PRESETS.forEach { (name, gains) -> ChipPill(name, a.preset == name) { fx.set(a.copy(preset = name, gains = gains, eqOn = true)) } }
                    if (a.preset == "Свой") ChipPill("Свой", true) {}
                }
            }
            item {
                Column(Modifier.padding(top = 18.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Bg2).padding(14.dp)) {
                    Text("Плавный переход: " + if (a.crossfade > 0) "${a.crossfade} с" else "выключен", fontWeight = FontWeight.SemiBold)
                    Slider(value = a.crossfade.toFloat(), onValueChange = { fx.set(a.copy(crossfade = it.toInt())) }, valueRange = 0f..12f, steps = 11)
                    Text("Конец трека плавно затихает, следующий плавно нарастает.", color = Muted, fontSize = 12.sp)
                }
            }
            item { Text("Системный эквалайзер телефона обычно имеет 5 полос — соседние полосы объединяются.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp)) }
        }
    }
}
