package ru.ruketsu.sonora.ui.screens

import ru.ruketsu.sonora.data.Sc
import ru.ruketsu.sonora.data.Sp
import ru.ruketsu.sonora.data.playable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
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
import kotlinx.coroutines.flow.first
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
            if (title != null) ru.ruketsu.sonora.ui.Heading(title, 18.sp)
            else Box(
                Modifier.size(46.dp).clip(CircleShape).background(Bg2).border(2.dp, Color(0xFFC9437A), CircleShape),
                contentAlignment = Alignment.Center,
            ) { PixelCat(32.dp, pick = true, live = true) }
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
        ru.ruketsu.sonora.ui.Heading(title, 18.sp, Modifier.weight(1f))
        action?.invoke()
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(Bg2).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = InkSoft, modifier = Modifier.size(21.dp))
    }
}

// ---------- Главная: волна и станции ----------

/** Источники волны на главной: ключ, название, цвет. */
private class Src(val key: String, val name: String, val mark: String, val color: Color)
private val SRC = listOf(
    Src("yandex", "Яндекс", "Я", Color(0xFFFF8A1E)),
    Src("vk", "VK", "VK", Color(0xFF3F7EE8)),
    Src("sc", "SoundCloud", "SC", Color(0xFFE2471A)),
    Src("sp", "Spotify", "SP", SP_GREEN),
    Src("files", "Файлы", "♪", Color(0xFF2FA36B)),
)

/** Отмеченные источники. Старый выбор «Общая · Яндекс · VK» переносится. */
private val waveSel by lazy {
    val all = SRC.map { it.key }.toSet()
    kotlinx.coroutines.flow.MutableStateFlow(
        Local.setting("wave_srcs")?.split(",")?.filter { it in all }?.toSet()?.ifEmpty { null }
            ?: Local.setting("wave_src")?.takeIf { it in all }?.let { setOf(it) } ?: all,
    )
}

private fun setWaveSel(s: Set<String>) {
    waveSel.value = s
    Local.setSetting("wave_srcs", s.joinToString(","))
}

private fun ids(key: String) = Local.setting(key)?.split(",")?.filter { it.isNotBlank() }.orEmpty()

/** Включить станцию Яндекса целиком и запомнить её в недавних. */
fun playStation(s: StationInfo) {
    Local.setSetting("recent_stations", (listOf(s.id) + ids("recent_stations").filter { it != s.id }).take(12).joinToString(","))
    setWaveSel(setOf("yandex"))
    PlayerHub.startWave(s.id, s.name)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WaveHomeScreen() {
    val cat by Prefs.cat.collectAsState()
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val account by YandexSession.account.collectAsState()
    val vkUser by Vk.user.collectAsState()
    val vkMine by Vk.mine.collectAsState()
    val wave by PlayerHub.wave.collectAsState()
    val own by PlayerHub.own.collectAsState()
    val playing by PlayerHub.playing.collectAsState()
    val buffering by PlayerHub.buffering.collectAsState()
    val scUser by Sc.user.collectAsState()
    val scMine by Sc.mine.collectAsState()
    val spUser by Sp.user.collectAsState()
    val spMine by Sp.mine.collectAsState()
    val picked by waveSel.collectAsState()
    val scDown by Sc.down.collectAsState()
    val filters by PlayerHub.waveFilters.collectAsState()
    var filterSheet by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var busy by remember { mutableStateOf(false) }
    val yaReady = account != null
    val forYou = rememberLoad(yaReady) { if (yaReady) Ym.stations() else emptyList() }
    val all = rememberLoad(yaReady) { if (yaReady) Ym.stationsAll() else emptyList() }

    val connected = buildSet {
        if (yaReady) add("yandex")
        if (vkUser != null) add("vk")
        if (scUser != null || scMine.isNotEmpty()) add("sc")
        if (spUser != null) add("sp")
        add("files")
    }
    // Играть можно только из подключённого; если отмечено одно неподключённое — ведём подключать.
    val sel = picked intersect connected
    val names = SRC.filter { it.key in sel }.map { it.name }
    val only = sel.singleOrNull()
    val ownTitle = "Моя волна · " + if (sel == connected && sel.size > 2) "всё вместе" else names.joinToString(", ")
    // Один Яндекс или один VK — их собственная волна, любое сочетание — общая из вашей музыки.
    val offline by PlayerHub.offlineWave.collectAsState()
    val mine = offline || when (only) {
        "yandex" -> wave != null
        "vk" -> own == PlayerHub.VK_WAVE
        else -> sel.isNotEmpty() && own == ownTitle
    }

    fun connect(key: String) = when (key) {
        "yandex" -> nav.navigate(Routes.YANDEX)
        "vk" -> nav.navigate(Routes.VK)
        "sp" -> nav.navigate(Routes.sp(0))
        else -> nav.navigate(Routes.sc(0))
    }

    fun play() {
        if (mine) return PlayerHub.toggle()
        when (only) {
            "yandex" -> PlayerHub.startMyWave()
            "vk" -> PlayerHub.startVkWave()
            else -> scope.launch {
                busy = true
                val tracks = buildList {
                    if ("yandex" in sel) addAll(runCatching { Ym.likedTracks() }.getOrDefault(emptyList()))
                    if ("vk" in sel) addAll(vkMine.orEmpty())
                    if ("sc" in sel) addAll(scMine.filter { !it.preview })
                    if ("sp" in sel) addAll(spMine.orEmpty())
                    if ("files" in sel) {
                        addAll(Downloads.done.value.values.map { it.track })
                        // Папки сканируются при первом заходе в Медиатеку — волне они нужны сразу.
                        if (Local.files.value == null) Local.rescan()
                        addAll(kotlinx.coroutines.withTimeoutOrNull(8000) { Local.files.first { it != null } }.orEmpty())
                    }
                }.filter { it.playable }.distinctBy { it.id }
                busy = false
                // «Новое» подмешивается из Яндекса — только если он отмечен.
                if (tracks.isNotEmpty()) PlayerHub.startOwnWave(ownTitle, tracks, if ("yandex" in sel) 0.3f else 0f)
                else android.widget.Toast.makeText(ctx, "Здесь пока нет треков — отметьте ещё один источник", android.widget.Toast.LENGTH_LONG).show()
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

    if (filterSheet) FilterSheet(all.data.orEmpty()) { filterSheet = false }

    // Низ сцены продолжается за станциями тем же цветом.
    val pal = ru.ruketsu.sonora.ui.LocalPalette.current
    val ground = pal.look.ground?.let { Color(android.graphics.Color.parseColor(it)) } ?: Bg
    val onGround = if (androidx.core.graphics.ColorUtils.calculateLuminance(ground.toArgb()) < 0.35) Color.White else MaterialTheme.colorScheme.onSurface
    LazyColumn(Modifier.fillMaxSize().background(ground), horizontalAlignment = Alignment.CenterHorizontally) {
        // Без станций сцена занимает весь экран.
        item { Box((if ("yandex" in sel) Modifier.height(590.dp) else Modifier.fillParentMaxHeight().heightIn(min = 480.dp)).fillMaxWidth().background(Bg), contentAlignment = Alignment.TopCenter) {
            ThemeBack(waveColors(SRC.filter { it.key in sel }.map { it.color }), playing && (mine || pal.def.scene != "waves")) { if (cat.wave) PixelCat(63.dp, pick = true, live = true) }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            TopHeader()
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.TopCenter) {
                SourcePicker(sel, connected) { k ->
                    when {
                        k !in connected -> { setWaveSel(picked + k); connect(k) }
                        k !in sel -> setWaveSel(sel + k)
                        sel.size > 1 -> setWaveSel(sel - k)
                        else -> android.widget.Toast.makeText(ctx, "Нужен хотя бы один источник", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
            val w = wave
            val title = if (mine && w != null && w.station != "user:onyourwave" && !w.station.startsWith("wave:")) w.title else "Моя волна"
                Column(Modifier.padding(top = if (pal.def.scene == "waves") 46.dp else 26.dp, start = 24.dp, end = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    ru.ruketsu.sonora.ui.PlayButton(76.dp, true, { if (sel.isNotEmpty()) play() else connect(picked.first()) }) { ink ->
                        if (busy || (mine && buffering)) CircularProgressIndicator(color = ink, modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                        else Icon(if (mine && playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = ink, modifier = Modifier.size(40.dp))
                    }
                    ru.ruketsu.sonora.ui.Heading(title, 25.sp, Modifier.padding(top = 14.dp))
                    Text(
                        when {
                            sel.isEmpty() -> "Подключите ${SRC.first { it.key in picked }.name}, чтобы слушать"
                            offline -> "Нет интернета — играет скачанное"
                            scDown && only == "sc" -> "SoundCloud недоступен в этой сети"
                            scDown && "sc" in sel -> "SoundCloud недоступен — играем без него"
                            only == "yandex" -> if (filters.isEmpty()) "По вашему вкусу в Яндекс Музыке" else filters.joinToString(" · ") { it.second }
                            only == "vk" -> "Рекомендации VK Музыки"
                            only == "sc" -> "Ваши лайки SoundCloud"
                            only == "sp" -> "Ваши любимые треки Spotify"
                            only == "files" -> "Скачанное и свои файлы, без интернета"
                            else -> names.joinToString(", ").replace(", Файлы", ", файлы") + " — вперемешку"
                        },
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = Muted, fontSize = 13.sp,
                    )
                    if (yaReady && "yandex" in sel) Row(
                        Modifier.padding(top = 10.dp).clip(rounded(16.dp)).background(Bg2).themeLine(rounded(16.dp)).clickable { filterSheet = true }.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Tune, null, modifier = Modifier.size(16.dp))
                        Text(if (filters.isEmpty()) " Настроить" else " Фильтры: ${filters.size}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        } }
        if ("yandex" in sel) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Избранные и недавние", color = onGround, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    shelf.forEach { (s, isFav) -> StationCard(s, isFav, wave?.station == s.id, Modifier.weight(1f)) { playStation(s) } }
                    repeat(3 - shelf.size) { Spacer(Modifier.weight(1f)) }
                }
                Box(
                    Modifier.padding(16.dp).fillMaxWidth().height(44.dp).clip(rounded(12.dp)).background(Bg2).clickable { nav.navigate(Routes.STATIONS) },
                    contentAlignment = Alignment.Center,
                ) { Text("Все станции  ›", fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
private fun SrcIcon(s: Src, modifier: Modifier = Modifier) = Box(modifier.size(28.dp).clip(CircleShape).background(s.color), Alignment.Center) {
    Text(s.mark, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp, maxLines = 1)
}

/** «Из чего волна»: одна кнопка, по нажатию — список с переключателями и подключением. */
@Composable
private fun SourcePicker(sel: Set<String>, connected: Set<String>, onToggle: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    // Нажатие на кнопку при открытом списке сначала закрывает его — не открываем тут же снова.
    var closedAt by remember { mutableLongStateOf(0L) }
    val on = SRC.filter { it.key in sel }
    val label = when {
        on.isEmpty() -> "Выберите источник"
        on.size < 3 -> on.joinToString(" и ") { it.name }
        else -> "${on.size} " + if (on.size < 5) "источника" else "источников"
    }
    Box(contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier.clip(rounded(23.dp)).background(if (open) Bg3 else Bg2).themeLine(rounded(23.dp))
                .clickable(onClickLabel = "Из чего собирать волну") { if (android.os.SystemClock.uptimeMillis() - closedAt > 250) open = true }
                .heightIn(min = 46.dp).padding(start = 10.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy((-3).dp)) {
                on.forEach { s -> Box(Modifier.clip(CircleShape).background(Bg2).padding(1.5.dp)) { SrcIcon(s) } }
            }
            Text(label, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, modifier = Modifier.padding(start = 10.dp, end = 4.dp))
            Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = Muted, modifier = Modifier.size(20.dp))
        }
        if (open) androidx.compose.ui.window.Popup(
            alignment = Alignment.TopCenter,
            offset = androidx.compose.ui.unit.IntOffset(0, with(androidx.compose.ui.platform.LocalDensity.current) { 54.dp.roundToPx() }),
            onDismissRequest = { open = false; closedAt = android.os.SystemClock.uptimeMillis() },
            properties = androidx.compose.ui.window.PopupProperties(focusable = true),
        ) {
            Surface(color = Bg2, shape = rounded(18.dp), shadowElevation = 16.dp, border = androidx.compose.foundation.BorderStroke(1.dp, Bg3)) {
                Column(Modifier.width(290.dp).padding(6.dp)) {
                    SRC.forEach { s ->
                        val ready = s.key in connected
                        Row(
                            Modifier.fillMaxWidth().clip(rounded(12.dp)).clickable { if (!ready) open = false; onToggle(s.key) }.heightIn(min = 50.dp).padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            SrcIcon(s)
                            Text(s.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            if (ready) Switch(checked = s.key in sel, onCheckedChange = null, modifier = Modifier.graphicsLayer(scaleX = 0.8f, scaleY = 0.8f))
                            else Text("Подключить", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

/** Цвета волн: один источник — его цвет, два — переход от одного к другому, больше — цвет темы. */
@Composable
private fun waveColors(c: List<Color>): List<Color> = when (c.size) {
    1 -> c
    2 -> listOf(c[0], androidx.compose.ui.graphics.lerp(c[0], c[1], 0.5f), c[1])
    else -> listOf(Accent)
}

/** «Настроить волну»: до трёх станций Яндекса сразу — настроение, занятие, жанр, эпоха, язык. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(all: List<StationInfo>, onClose: () -> Unit) {
    val active by PlayerHub.waveFilters.collectAsState()
    var pick by remember { mutableStateOf(active) }
    var more by remember { mutableStateOf(setOf<String>()) }
    ModalBottomSheet(onDismissRequest = onClose, containerColor = Bg2, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Настроить волну", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text("До трёх сразу. Работает в волне Яндекса.", color = Muted, fontSize = 12.sp)
            }
            if (pick.isNotEmpty()) TextButton(onClick = { pick = emptyList() }) { Text("Сбросить") }
            Button(onClick = {
                setWaveSel(setOf("yandex"))
                PlayerHub.setWaveFilters(pick)
                onClose()
            }) { Text("Слушать") }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp), contentPadding = PaddingValues(18.dp, 4.dp, 18.dp, 24.dp)) {
            if (all.isEmpty()) item { Text("Загружаю станции…", color = Muted, modifier = Modifier.padding(vertical = 20.dp)) }
            items(FILTER_GROUPS) { (name, kind) ->
                val list = all.filter { it.kind == kind }.distinctBy { it.id }
                if (list.isEmpty()) return@items
                val open = name in more
                Text(name, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Выбранное видно всегда, даже если группа свёрнута.
                    list.filterIndexed { i, s -> open || i < 10 || pick.any { it.first == s.id } }.forEach { s ->
                        val on = pick.any { it.first == s.id }
                        ChipPill(s.name, on) { pick = if (on) pick.filter { it.first != s.id } else (pick + (s.id to s.name)).takeLast(3) }
                    }
                    if (list.size > 10) ChipPill(if (open) "Свернуть" else "Ещё ${list.size - 10}", false) { more = if (open) more - name else more + name }
                }
            }
        }
    }
}

private val FILTER_GROUPS = listOf("Настроение" to "mood", "Занятие" to "activity", "Жанр" to "genre", "Эпоха" to "epoch", "Язык" to "local-language")

private class HorizonPalette(val glow: Color, val layers: List<Color>, val edges: List<Color>)

/** Палитра для нескольких цветов: дальняя волна — от первого, ближняя — от последнего. */
private fun horizonPalette(c: List<Color>): HorizonPalette {
    val p = c.map(::horizonPalette)
    if (p.size == 1) return p[0]
    return HorizonPalette(p[0].glow, List(3) { p[it].layers[it] }, List(3) { p[it].edges[it] })
}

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

/** Задник главной и страницы «Оформление»: волны «Простой» или сцена темы. */
@Composable
internal fun BoxScope.ThemeBack(waves: List<Color>, playing: Boolean, rider: @Composable () -> Unit) {
    val p = ru.ruketsu.sonora.ui.LocalPalette.current
    if (p.def.scene == "waves") Horizon(waves, playing, Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.78f), rider)
    else ru.ruketsu.sonora.ui.ThemeScene(p.def, p.look, playing, Modifier.matchParentSize(), rider)
}

/** «Горизонт»: слои волн и свечение над ними; при игре волны выше и быстрее. */
@Composable
private fun Horizon(base: List<Color>, playing: Boolean, modifier: Modifier, rider: @Composable () -> Unit) {
    val pal = remember(base) { horizonPalette(base) }
    val amp by animateFloatAsState(if (playing) 1f else 0f, tween(1400), label = "horizon")
    val ampNow by rememberUpdatedState(amp)
    var t by remember { mutableFloatStateOf(0f) }
    val live = Prefs.ui.collectAsState().value.snow
    LaunchedEffect(live) {
        var last = 0L
        while (live) {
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
        drawRect(Brush.radialGradient(0f to pal.glow.copy(alpha = 0.42f + amp * 0.18f), 0.5f to pal.glow.copy(alpha = 0.12f + amp * 0.06f), 1f to Color.Transparent, center = Offset(w / 2, h * 0.33f), radius = h * 0.33f))
        val layers = listOf(Triple(0.61f, 0.9f, pal.layers[0]), Triple(0.72f, 0.95f, pal.layers[1]), Triple(0.85f, 1f, pal.layers[2]))
        val step = maxOf(6f, w / 120f)
        val fx = 6f / w
        layers.forEachIndexed { i, (lv, alpha, c) ->
            val a = (13f + amp * 13f) * (1f + i * 0.25f) * s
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
    // Питомец стоит на среднем гребне справа и качается вместе с ним.
    androidx.compose.ui.layout.Layout(rider, modifier) { items, c ->
        val p = items.map { it.measure(androidx.compose.ui.unit.Constraints()) }
        layout(c.maxWidth, c.maxHeight) {
            p.forEach {
                val x = c.maxWidth * 0.8f
                it.placeWithLayer((x - it.width / 2).toInt(), 0) {
                    val h = c.maxHeight.toFloat()
                    val a = (13f + amp * 13f) * 1.25f * h / 400f
                    val k = x * 6f / c.maxWidth
                    translationY = h * 0.72f + kotlin.math.sin(k * 1.6f + t * 0.85f + 1) * a + kotlin.math.sin(k * 4.5f + t * 0.9f + 2) * a * 0.35f - it.height + 3.dp.toPx()
                }
            }
        }
    }
}

private fun stationColor(s: StationInfo): Color =
    runCatching { Color(android.graphics.Color.parseColor(s.color)) }.getOrDefault(Color(0xFF7A5CFF))

@Composable
private fun StationCard(s: StationInfo, fav: Boolean, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.height(66.dp).clip(rounded(14.dp)).background(stationColor(s))
            .then(if (on) Modifier.border(2.dp, Color.White, rounded(14.dp)) else Modifier)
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
            shape = rounded(14.dp),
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
                                Modifier.weight(1f).height(68.dp).clip(rounded(14.dp)).background(stationColor(s))
                                    .then(if (wave?.station == s.id) Modifier.border(2.dp, Color.White, rounded(14.dp)) else Modifier)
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
fun ChipPill(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(rounded(16.dp)).background(if (on) Accent else Bg2).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
    ) { Text(label, color = if (on) OnAccent else InkSoft, fontSize = 13.sp, maxLines = 1, softWrap = false) }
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
    val ya = yaReady && (src == "all" || src == "yandex")
    val vkOn = vkReady && (src == "all" || src == "vk")
    val scUser by Sc.user.collectAsState()
    val scMine by Sc.mine.collectAsState()
    val vkMine by Vk.mine.collectAsState()
    val scOn = src == "sc" || (src == "all" && (scUser != null || scMine.isNotEmpty()))
    val spUser by Sp.user.collectAsState()
    val spMine by Sp.mine.collectAsState()
    val spLists by Sp.lists.collectAsState()
    val spOn = src == "sp" || (src == "all" && spUser != null)
    val scPl = rememberLoad(scUser?.id) { Sc.playlists() }
    val personal = rememberLoad(yaReady) { if (yaReady) Ym.personalPlaylists() else emptyList() }
    var scLink by remember { mutableStateOf(false) }
    if (scLink) ScLinkDialog(onPlaylist = { nav.navigate(Routes.scPlaylist(it)) }) { scLink = false }
    val mine = rememberLoad(yaReady) { if (yaReady) Ym.myPlaylists() + Ym.likedPlaylists() else emptyList() }
    val albums = rememberLoad(yaReady) { if (yaReady) Ym.likedAlbums() else emptyList() }
    val artists = rememberLoad(yaReady) { if (yaReady) Ym.likedArtists() else emptyList() }
    val chart = rememberLoad(yaReady) { if (yaReady) Ym.chart() else null }
    val releases = rememberLoad(yaReady) { if (yaReady) Ym.newReleases() else emptyList() }
    val vkPl = rememberLoad(vkReady) { if (vkReady) Vk.playlists() else emptyList() }
    val myLists by ru.ruketsu.sonora.data.MyLists.lists.collectAsState()

    LazyColumn(Modifier.fillMaxSize()) {
        item { TopHeader() }
        item {
            LazyRow(contentPadding = PaddingValues(16.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf("all" to "Все", "yandex" to "Яндекс", "vk" to "VK", "sc" to "SoundCloud", "sp" to "Spotify")) { (k, label) ->
                    ChipPill(label, src == k) { src = k; Local.setSetting("coll_src", k) }
                }
            }
        }
        // Вход в плейлисты виден всегда, какой бы сервис ни был выбран.
        item {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().clip(rounded(18.dp)).background(Bg2).clickable { nav.navigate(Routes.LISTS) }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.QueueMusic, null, tint = Accent)
                Column(Modifier.weight(1f)) {
                    Text("Плейлисты", fontWeight = FontWeight.Bold)
                    Text(if (myLists.isEmpty()) "Соберите свой из любых сервисов" else myLists.take(3).joinToString(", ") { it.title }, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("›", fontSize = 22.sp, color = Muted)
            }
        }
        if (!yaReady && !vkReady && !scOn && !spOn) item { Empty("Подключите Яндекс Музыку, VK, SoundCloud или Spotify в настройках — здесь появятся плейлисты, альбомы и исполнители.") }
        if (!vkReady && src == "vk") item { ServiceCard("Войти в VK", "Свои аудио, плейлисты и подборки", Icons.Default.LibraryMusic, Color(0xFF2A5BD7)) { nav.navigate(Routes.VK) } }
        if (!yaReady && src == "yandex") item { ServiceCard("Войти в Яндекс Музыку", "Плейлисты, альбомы и исполнители", Icons.Default.LibraryMusic, Color(0xFFB98A12)) { nav.navigate(Routes.YANDEX) } }
        // Треки сервиса — первыми и крупно: раньше их искали под плейлистами.
        if (vkOn) item {
            ServiceCard("Мои аудио VK", vkMine?.let { "${it.size} треков · они же лайки VK" } ?: "загружаю…", Icons.Default.LibraryMusic, Color(0xFF2A5BD7), vkMine.orEmpty()) { nav.navigate(Routes.vk(0)) }
        }
        if (scOn) item {
            if (scUser == null && scMine.isEmpty()) ServiceCard("Подключить SoundCloud", "По ссылке на профиль, без пароля", Icons.Default.Cloud, SC_ORANGE) { scLink = true }
            else ServiceCard("Лайки SoundCloud", "${scMine.size} треков" + (scUser?.let { " · ${it.name}" } ?: ""), Icons.Default.Cloud, SC_ORANGE, scMine) { nav.navigate(Routes.sc(0)) }
        }
        if (spOn) item {
            if (spUser == null) ServiceCard("Войти в Spotify", "Подойдёт и бесплатный аккаунт", Icons.Default.GraphicEq, SP_GREEN) { nav.navigate(Routes.sp(0)) }
            else ServiceCard("Любимое в Spotify", spMine?.let { "${it.size} треков · ${spUser?.name}" } ?: "загружаю…", Icons.Default.Favorite, SP_GREEN, spMine.orEmpty()) { nav.navigate(Routes.sp(0)) }
        }
        val spAll = if (spOn) spLists.orEmpty() else emptyList()
        val yaLists = if (ya) mine.data.orEmpty() else emptyList()
        val vkLists = if (vkOn) vkPl.data.orEmpty() else emptyList()
        val scLists = if (scOn) scPl.data.orEmpty() else emptyList()
        if (src == "all" || yaLists.isNotEmpty() || vkLists.isNotEmpty() || scLists.isNotEmpty() || spAll.isNotEmpty()) item {
            ShelfTitle("Плейлисты", "Все") {
                nav.navigate(when (src) { "vk" -> Routes.vk(2); "sc" -> Routes.sc(1); "sp" -> Routes.sp(1); "all" -> Routes.LISTS; else -> Routes.yaColl(1) })
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (src == "all") {
                    if (myLists.isEmpty()) item { MyListCard(null) { nav.navigate(Routes.LISTS) } }
                    items(myLists) { l -> MyListCard(l) { nav.navigate(Routes.myList(l.id)) } }
                }
                items(yaLists) { PlaylistCard(it) }
                items(vkLists) { p -> MediaCard(p.cover, p.title, "VK · ${p.count}") { nav.navigate(Routes.vkPlaylist(p.owner_id, p.id, p.access_key, p.title, p.cover)) } }
                items(spAll) { SpListCard(it) }
                items(scLists) { p -> ScPlaylistCard(p) { nav.navigate(Routes.scPlaylist(p.id)) } }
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
        if (vkOn || src == "sc" || (src == "sp" && spUser != null)) item {
            ShelfTitle("Ещё в сервисах")
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (vkOn) HubLink("Подборки VK", Icons.Default.AutoAwesome, Modifier.weight(1f)) { nav.navigate(Routes.vk(3)) }
                if (vkOn && src == "vk") HubLink("Поиск в VK", Icons.Default.Search, Modifier.weight(1f)) { nav.navigate(Routes.vk(1)) }
                if (src == "sc") HubLink("Поиск в SoundCloud", Icons.Default.Search, Modifier.weight(1f)) { nav.navigate(Routes.sc(2)) }
                if (src == "sp") HubLink("Поиск в Spotify", Icons.Default.Search, Modifier.weight(1f)) { nav.navigate(Routes.sp(2)) }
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
        if (ya && personal.data.orEmpty().isNotEmpty()) item {
            ShelfTitle("Собрано для вас")
            CardRow(personal.data.orEmpty()) { PlaylistCard(it) }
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

/** Крупная карточка сервиса: открыть список или сразу слушать. */
@Composable
private fun ServiceCard(title: String, sub: String, icon: ImageVector, color: Color, tracks: List<Track>? = null, onOpen: () -> Unit) {
    Box(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
        LibCard(title, sub, icon, listOf(color.copy(alpha = 0.85f), color.copy(alpha = 0.3f)), tracks.orEmpty(), play = tracks != null, onOpen = onOpen)
    }
}

@Composable
private fun HubLink(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(54.dp).clip(rounded(14.dp)).background(Bg2).clickable(onClick = onClick).padding(horizontal = 14.dp),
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
    val scMine by Sc.mine.collectAsState()
    val spUser by Sp.user.collectAsState()
    val spMine by Sp.mine.collectAsState()
    val liked = rememberMerged(remember(likes.data, vkMine, spMine, scMine) { likes.data.orEmpty() + vkMine.orEmpty() + spMine.orEmpty() + scMine })
    val repeat = rememberRepeat()
    val downloaded = done.values.sortedByDescending { it.added }.map { it.track }
    val paths = done.values.map { it.file }.toSet()
    val own = files.orEmpty().filter { it.file !in paths }
    val history = remember { Local.history(10).map { it.first } }

    LazyColumn(Modifier.fillMaxSize()) {
        item { TopHeader() }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val services = listOfNotNull(if (yaReady) "Яндекс" else null, if (vkUser != null) "VK" else null, if (spUser != null) "Spotify" else null, if (scMine.isNotEmpty()) "SoundCloud" else null).joinToString(", ").ifEmpty { "нет сервисов" }
                LibCard("Мне нравится", "${liked.size} треков · $services", Icons.Default.Favorite, listOf(Color(0xFF8A2E5A), Color(0xFF4B2A8A)), liked) { nav.navigate(Routes.LIKES) }
                LibCard(
                    "На устройстве",
                    "${downloaded.size} скачано · " + (files?.let { "${own.size} своих файлов" } ?: "ищу файлы…"),
                    Icons.Default.Download, listOf(Color(0xFF1F6B5F), Color(0xFF24455F)), downloaded + own,
                ) { nav.navigate(Routes.local(0)) }
                Row(
                    Modifier.fillMaxWidth().clip(rounded(18.dp)).background(Bg2).clickable { nav.navigate(Routes.STATS) }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(42.dp).clip(rounded(12.dp)).background(Color(0xFF3B2D6B)), contentAlignment = Alignment.Center) {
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
        if (repeat.isNotEmpty()) {
            item { ShelfTitle(REPEAT, "Весь плейлист") { nav.navigate(Routes.REPEAT) } }
            itemsIndexed(repeat.take(3)) { i, t -> TrackRow(t, { PlayerHub.playTracks(repeat, i) }, number = i + 1) }
        }
        if (history.isNotEmpty()) {
            item { ShelfTitle("Недавно слушали", "Вся история") { nav.navigate(Routes.HISTORY) } }
            itemsIndexed(history) { _, t -> TrackRow(t, { PlayerHub.playTracks(listOf(t)) }) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun LibCard(title: String, sub: String, icon: ImageVector, colors: List<Color>, tracks: List<Track>, play: Boolean = true, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(rounded(18.dp)).background(Brush.linearGradient(colors)).clickable(onClick = onOpen).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(54.dp).clip(rounded(12.dp)).background(Color.White.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(sub, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, maxLines = 2)
        }
        if (play) Box(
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
    val spUser by Sp.user.collectAsState()
    val spRes = rememberLoad(query, spUser != null) { if (query.isBlank() || spUser == null) null else Sp.search(query, 15).tracks }
    val scRes = rememberLoad(query) { if (query.isBlank()) null else Sc.search(query) }
    val norm = { s: String -> s.lowercase().replace('ё', 'е') }
    val local = remember(query, done, files) {
        if (query.isBlank()) emptyList() else (done.values.map { it.track } + files.orEmpty()).distinctBy { it.id }
            .filter { norm(it.title + " " + it.artistNames).contains(norm(query)) }
    }
    // «Все»: один и тот же трек показываем один раз — в верхнем разделе, где он нашёлся.
    val parts = remember(yaRes.data, vkRes.data, scRes.data, spRes.data, local) {
        listOf(yaRes.data?.tracks?.results.orEmpty(), vkRes.data.orEmpty(), scRes.data.orEmpty(), spRes.data.orEmpty()).map { it.take(6) } + listOf(local)
    }
    val flat = remember(parts) { parts.flatten() }
    val groups = rememberGroups(flat)
    val rows = remember(groups, parts, done) {
        if (groups == null) parts else {
            val owner = parts.flatMapIndexed { k, l -> l.map { k } }
            parts.indices.map { k -> groups.filter { owner[it[0]] == k }.map { glue(flat, it, done.keys) } }
        }
    }
    fun part(k: Int, own: List<Track>) = if (src == "all") rows[k] else own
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
                shape = rounded(14.dp),
                modifier = Modifier.weight(1f).focusRequester(focus),
            )
        }
        LazyRow(contentPadding = PaddingValues(16.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(listOf("all" to "Все", "yandex" to "Яндекс", "vk" to "VK", "sc" to "SoundCloud", "sp" to "Spotify", "files" to "Файлы")) { (k, label) -> ChipPill(label, src == k) { src = k } }
        }
        if (query.isBlank()) {
            Empty("Ищите сразу во всех сервисах и своих файлах. Трек из поиска играет один, дальше — волна по нему.")
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            val ya = yaRes.data
            if (src == "all" || src == "yandex") {
                val tr = part(0, ya?.tracks?.results.orEmpty())
                if (tr.isNotEmpty()) {
                    item { ShelfTitle("Яндекс Музыка") }
                    items(tr) { t -> TrackRow(t, { PlayerHub.playTracks(listOf(t)) }) }
                }
                ya?.artists?.results?.takeIf { it.isNotEmpty() }?.let { list -> item { ShelfTitle("Исполнители"); CardRow(list) { ArtistCard(it) } } }
                ya?.albums?.results?.takeIf { it.isNotEmpty() }?.let { list -> item { ShelfTitle("Альбомы"); CardRow(list) { AlbumCard(it) } } }
                if (account != null && yaRes.data == null) item { LoadBox(yaRes) {} }
            }
            if (src == "all" || src == "vk") {
                val v = part(1, vkRes.data.orEmpty())
                if (v.isNotEmpty()) {
                    item { ShelfTitle("VK Музыка") }
                    items(v) { t -> TrackRow(t, { PlayerHub.playTracks(listOf(t)) }) }
                }
            }
            if (src == "all" || src == "sc") {
                val v = part(2, scRes.data.orEmpty())
                if (v.isNotEmpty()) {
                    item { ShelfTitle("SoundCloud") }
                    items(v) { t -> TrackRow(t, { PlayerHub.playTracks(listOf(t)) }) }
                } else if (src == "sc") item { LoadBox(scRes) { Empty("Ничего не нашлось") } }
            }
            if (src == "all" || src == "sp") {
                val v = part(3, spRes.data.orEmpty())
                if (v.isNotEmpty()) {
                    item { ShelfTitle("Spotify") }
                    items(v) { t -> TrackRow(t, { PlayerHub.playTracks(listOf(t)) }) }
                } else if (src == "sp") item {
                    if (spUser == null) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Empty("Для поиска в Spotify нужен вход")
                        Button(onClick = { nav.navigate(Routes.sp(0)) }) { Text("Войти в Spotify") }
                    } else LoadBox(spRes) { Empty("Ничего не нашлось") }
                }
            }
            val onPhone = part(4, local)
            if ((src == "all" || src == "files") && onPhone.isNotEmpty()) {
                item { ShelfTitle("На телефоне") }
                items(onPhone) { t -> TrackRow(t, { PlayerHub.playTracks(listOf(t)) }) }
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
            item { Text("Работает для всех треков, кроме звука самого Spotify", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp)) }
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
                Column(Modifier.padding(top = 18.dp).fillMaxWidth().clip(rounded(14.dp)).background(Bg2).padding(14.dp)) {
                    Text("Плавный переход: " + if (a.crossfade > 0) "${a.crossfade} с" else "выключен", fontWeight = FontWeight.SemiBold)
                    Slider(value = a.crossfade.toFloat(), onValueChange = { fx.set(a.copy(crossfade = it.toInt())) }, valueRange = 0f..12f, steps = 11)
                    Text("Конец трека плавно затихает, следующий плавно нарастает.", color = Muted, fontSize = 12.sp)
                }
            }
            item { Text("Системный эквалайзер телефона обычно имеет 5 полос — соседние полосы объединяются.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp)) }
        }
    }
}
