package ru.ruketsu.sonora.ui.screens

import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ru.ruketsu.sonora.BuildConfig
import ru.ruketsu.sonora.data.AutoDownload
import ru.ruketsu.sonora.data.Updater
import ru.ruketsu.sonora.player.PlayerHub
import ru.ruketsu.sonora.ui.Accent
import ru.ruketsu.sonora.ui.Bg2
import ru.ruketsu.sonora.ui.Bg3
import ru.ruketsu.sonora.ui.LocalNav
import ru.ruketsu.sonora.ui.Muted
import ru.ruketsu.sonora.ui.Danger
import ru.ruketsu.sonora.ui.PixelCat
import ru.ruketsu.sonora.ui.Prefs

/** Раздел настроек: id, название и слова для поиска. */
private data class SetSection(val id: String, val title: String, val words: String)

private val SECTIONS = listOf(
    SetSection("look", "Оформление", "тема цвет акцент размер масштаб анимация снег светлая тёмная oled"),
    SetSection("pet", "Питомец", "котик питомец стиль цвет эмоция шапка код секретный"),
    SetSection("sound", "Звук", "звук переход кроссфейд эквалайзер пресет бас частоты"),
    SetSection("accounts", "Аккаунты", "аккаунт вход выход яндекс vk вк плюс"),
    SetSection("downloads", "Загрузки", "загрузки скачивание автоскачивание лайки wi-fi"),
    SetSection("about", "О приложении", "версия обновление о приложении"),
)

/** Настройки: быстрые плитки сверху, прилипающие чипы разделов, поиск, разделы одной страницей. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen() {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()
    val shown = SECTIONS.filter { q.isEmpty() || it.title.lowercase().contains(q) || it.words.contains(q) }
    // Над разделами: шапка, (плитки), чипы — 3 элемента или 2 при поиске.
    val head = if (q.isEmpty()) 3 else 2
    val active by remember(shown, head) {
        androidx.compose.runtime.derivedStateOf { shown.getOrNull((list.firstVisibleItemIndex - head + if (list.firstVisibleItemScrollOffset > 200) 1 else 0).coerceAtLeast(0))?.id }
    }
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), state = list) {
        item {
            Column {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
                    Text("Настройки", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                }
                androidx.compose.material3.OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Найти настройку") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "Очистить") } },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }
        if (q.isEmpty()) item { QuickTiles() }
        stickyHeader {
            androidx.compose.foundation.lazy.LazyRow(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(vertical = 8.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(shown.size) { i ->
                    val sct = shown[i]
                    Chip(sct.title, active == sct.id) { scope.launch { list.animateScrollToItem(head + i) } }
                }
            }
        }
        if (shown.isEmpty()) item { Label("Ничего не нашлось") }
        shown.forEach { sct ->
            item(key = sct.id) {
                when (sct.id) {
                    "look" -> AppearanceCard()
                    "pet" -> CatCard()
                    "sound" -> SoundCard()
                    "accounts" -> AccountsCard()
                    "downloads" -> DownloadsCard()
                    "about" -> UpdatesCard()
                }
            }
        }
        // Запас снизу: последняя строка не должна прятаться под нижней панелью.
        item { androidx.compose.foundation.layout.Spacer(Modifier.height(96.dp)) }
    }
}

/** Быстрые переключатели: анимация темы, эквалайзер, переход, автоскачивание. */
@Composable
private fun QuickTiles() {
    val ui by Prefs.ui.collectAsState()
    val audio by ru.ruketsu.sonora.player.AudioFx.prefs.collectAsState()
    val mode by AutoDownload.mode.collectAsState()
    val fx = Prefs.theme(ui.theme).fx != null
    var lastFade by remember { mutableStateOf(6) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickTile("❄", "Анимация", if (!fx) "Нет в теме" else if (ui.snow) "Вкл" else "Выкл", fx && ui.snow, fx, Modifier.weight(1f)) {
                Prefs.setUi(ui.copy(snow = !ui.snow))
            }
            QuickTile("🎚", "Эквалайзер", if (audio.eqOn) audio.preset else "Выкл", audio.eqOn, true, Modifier.weight(1f)) {
                ru.ruketsu.sonora.player.AudioFx.set(audio.copy(eqOn = !audio.eqOn))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickTile("〰", "Переход", if (audio.crossfade > 0) "${audio.crossfade} с" else "Выкл", audio.crossfade > 0, true, Modifier.weight(1f)) {
                if (audio.crossfade > 0) lastFade = audio.crossfade
                ru.ruketsu.sonora.player.AudioFx.set(audio.copy(crossfade = if (audio.crossfade > 0) 0 else lastFade))
            }
            QuickTile("⬇", "Автоскачивание", mode.label, mode != AutoDownload.Mode.Off, true, Modifier.weight(1f)) {
                AutoDownload.setMode(if (mode == AutoDownload.Mode.Off) AutoDownload.Mode.Wifi else AutoDownload.Mode.Off, PlayerHub.liked.value)
            }
        }
    }
}

@Composable
private fun QuickTile(icon: String, title: String, sub: String, on: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp))
            .background(if (on) Accent else Bg2)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(14.dp),
    ) {
        Text(icon, fontSize = 18.sp)
        Text(title, fontWeight = FontWeight.Bold, color = if (on) Color.White else MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.5f), modifier = Modifier.padding(top = 6.dp))
        Text(sub, fontSize = 12.sp, color = if (on) Color.White.copy(alpha = 0.8f) else Muted)
    }
}

/** Аккаунты: Яндекс и VK — вход и выход в одном месте. */
@Composable
private fun AccountsCard() {
    val nav = LocalNav.current
    val ya by ru.ruketsu.sonora.data.YandexSession.account.collectAsState()
    val vk by ru.ruketsu.sonora.data.Vk.user.collectAsState()
    Card("Аккаунты") {
        val yName = ya?.account?.displayName ?: ya?.account?.login
        AccountRow(
            badge = "Я", color = Color(0xFFE5394A),
            title = yName ?: "Яндекс Музыка",
            sub = if (ya == null) "Не подключено" else if (ya?.plus?.hasPlus == true) "Плюс активен" else "Без Плюса — 30 секунд трека",
            loggedIn = ya != null,
            onLogin = { nav.navigate(ru.ruketsu.sonora.ui.Routes.YANDEX) },
            onLogout = { ru.ruketsu.sonora.data.YandexSession.logout() },
        )
        val vName = vk?.let { "${it.first_name} ${it.last_name}".trim() }
        AccountRow(
            badge = "VK", color = Color(0xFF2787F5),
            title = vName ?: "VK Музыка",
            sub = if (vName != null) "Подключено" else "Не подключено",
            loggedIn = vName != null,
            onLogin = { nav.navigate(ru.ruketsu.sonora.ui.Routes.VK) },
            onLogout = { ru.ruketsu.sonora.data.Vk.logout() },
        )
        Label("🔒 Пароли Sonora не видит: на телефоне хранится только токен доступа.")
    }
}

@Composable
private fun AccountRow(badge: String, color: Color, title: String, sub: String, loggedIn: Boolean, onLogin: () -> Unit, onLogout: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
            Text(badge, color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (badge.length > 1) 12.sp else 15.sp)
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(sub, color = Muted, fontSize = 12.sp)
        }
        if (loggedIn) androidx.compose.material3.OutlinedButton(onClick = onLogout) { Text("Выйти") }
        else androidx.compose.material3.Button(onClick = onLogin) { Text("Войти") }
    }
}

@Composable
private fun Card(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(Bg2).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun Label(text: String) = Text(text, color = Muted, fontSize = 13.sp)

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) = FilterChip(
    selected, onClick, { Text(text) },
    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent.copy(alpha = 0.25f), selectedLabelColor = Accent),
)

@Composable
private fun Swatch(color: Color, selected: Boolean, size: androidx.compose.ui.unit.Dp = 36.dp, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(color)
            .border(if (selected) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { if (selected) Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceCard() {
    val ui by Prefs.ui.collectAsState()
    Card("Оформление") {
        Label("Тема")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Prefs.THEMES.forEach { (id, name) -> Chip(name, ui.theme == id) { Prefs.setUi(ui.copy(theme = id)) } }
        }
        if (Prefs.theme(ui.theme).fx != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Анимация темы", modifier = Modifier.weight(1f))
                androidx.compose.material3.Switch(checked = ui.snow, onCheckedChange = { Prefs.setUi(ui.copy(snow = it)) })
            }
        }
        Label("Акцент")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Prefs.ACCENTS.forEach { a -> Swatch(Color(a.color), ui.accent == a.id) { Prefs.setUi(ui.copy(accent = a.id)) } }
        }
        Label("Размер интерфейса")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val w = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
            Prefs.SCALES.forEach { s ->
                val label = if (s > 0f) "${(s * 100).toInt()}%" else "Авто (${(Prefs.autoScale(w) * 100).toInt()}%)"
                Chip(label, ui.scale == s) { Prefs.setUi(ui.copy(scale = s)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatCard() {
    val cat by Prefs.cat.collectAsState()
    val data = Prefs.cats
    Card("Питомец") {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { PixelCat(120.dp, pick = true) }
        Text("Нажмите на питомца, чтобы выбрать эмоцию и шапку", color = Muted, fontSize = 12.sp, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Label("Стиль")
        data.styles.filter { Prefs.styleAvailable(it.id, cat) }.groupBy { it.group }.forEach { (group, list) ->
            if (group.isNotEmpty()) Text(group, color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                list.forEach { s ->
                    val on = cat.style == s.id
                    Column(
                        Modifier.width(96.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (on) Accent.copy(alpha = 0.22f) else Bg3)
                            .clickable { Prefs.setCat(cat.copy(style = s.id)) }
                            .padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // В выборе стиля — без эмоций и шапок: они только у выбранного питомца.
                        PixelCat(56.dp, style = s.id, emotion = "normal", hat = "none")
                        Text(s.name, fontSize = 12.sp, color = if (on) Accent else Muted, maxLines = 1)
                    }
                }
            }
        }
        Label("Цвет")
        if (data.styles.firstOrNull { it.id == cat.style }?.fixedColors == true) {
            Text("У этого питомца свои цвета — выбор цвета на него не действует.", color = Muted, fontSize = 12.sp)
        }
        data.palettes.groupBy { it.group }.forEach { (group, list) ->
            if (group.isNotEmpty()) Text(group, color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                list.forEach { p ->
                    Swatch(Color(android.graphics.Color.parseColor(p.P)), cat.color == p.id, 42.dp) { Prefs.setCat(cat.copy(color = p.id)) }
                }
            }
        }
        SecretCodeField()
    }
}

/** Поле секретного кода: открывает скрытых питомцев и другие фишки. */
@Composable
private fun SecretCodeField() {
    var code by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    fun submit() {
        val title = Prefs.redeem(code)
        msg = if (title != null) true to "Открыто: $title" else false to "Такого кода нет"
        if (title != null) code = ""
    }
    Label("Секретный код")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.material3.OutlinedTextField(
            value = code,
            onValueChange = { code = it },
            placeholder = { Text("Введите код") },
            singleLine = true,
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { submit() }),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
            modifier = Modifier.weight(1f),
        )
        Button(onClick = { submit() }, enabled = code.isNotBlank()) { Text("ОК") }
    }
    msg?.let { (ok, text) -> Text(text, color = if (ok) Accent else Danger, fontSize = 13.sp) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadsCard() {
    val mode by AutoDownload.mode.collectAsState()
    Card("Загрузки") {
        Label("Автоскачивание новых лайков в Music/Sonora")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AutoDownload.Mode.entries.forEach { m ->
                Chip(m.label, mode == m) { AutoDownload.setMode(m, PlayerHub.liked.value) }
            }
        }
    }
}

@Composable
private fun UpdatesCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var update by remember { mutableStateOf<Updater.Update?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var busy by remember { mutableStateOf(false) }
    Card("О приложении") {
        Label("Версия ${BuildConfig.VERSION_NAME}")
        val u = update
        if (u == null) {
            Button(enabled = !busy, onClick = {
                busy = true
                status = "Проверяю…"
                scope.launch {
                    runCatching { Updater.check(BuildConfig.VERSION_NAME) }
                        .onSuccess { update = it; status = if (it == null) "Установлена последняя версия" else null }
                        .onFailure { status = "Не удалось проверить: ${it.message}" }
                    busy = false
                }
            }) { Text("Проверить обновления") }
        } else {
            Text("Доступна версия ${u.version}", fontWeight = FontWeight.Bold)
            if (u.notes.isNotBlank()) Text(u.notes.take(600), color = Muted, fontSize = 13.sp)
            Button(enabled = !busy, onClick = {
                busy = true
                progress = 0f
                scope.launch {
                    runCatching { Updater.download(ctx, u) { p -> progress = p } }
                        .onSuccess { Updater.install(ctx, it); status = "Подтвердите установку" }
                        .onFailure { status = "Ошибка загрузки: ${it.message}" }
                    progress = null
                    busy = false
                }
            }) { Text("Обновить") }
            progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth(), color = Accent) }
        }
        status?.let { Text(it, color = Muted, fontSize = 13.sp) }
        // Текст последнего падения — чтобы прислать разработчику.
        var crash by remember { mutableStateOf(ru.ruketsu.sonora.CrashLog.read(ctx)) }
        crash?.let { c ->
            Text("Был сбой: " + c.lineSequence().drop(1).firstOrNull().orEmpty(), fontWeight = FontWeight.Bold)
            Label("Скопируйте отчёт и пришлите разработчику — по нему видно, где упало.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("Отчёт о сбое Sonora", c))
                    android.widget.Toast.makeText(ctx, "Отчёт скопирован", android.widget.Toast.LENGTH_SHORT).show()
                }) { Text("Скопировать отчёт") }
                androidx.compose.material3.OutlinedButton(onClick = { ru.ruketsu.sonora.CrashLog.clear(ctx); crash = null }) { Text("Удалить") }
            }
        }
    }
}

/** Плавный переход и эквалайзер — те же настройки, что на ПК. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SoundCard() {
    val a by ru.ruketsu.sonora.player.AudioFx.prefs.collectAsState()
    val fx = ru.ruketsu.sonora.player.AudioFx
    Card("Звук") {
        Label("Плавный переход между треками: " + if (a.crossfade > 0) "${a.crossfade} с" else "выключен")
        androidx.compose.material3.Slider(
            value = a.crossfade.toFloat(),
            onValueChange = { fx.set(a.copy(crossfade = it.toInt())) },
            valueRange = 0f..12f,
            steps = 11,
        )
        Label("Качество потока Яндекса по Wi‑Fi")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            fx.QUALITIES.forEach { (k, n) -> Chip(n, a.quality == k) { fx.set(a.copy(quality = k)) } }
        }
        Label("По мобильной сети")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            fx.QUALITIES.forEach { (k, n) -> Chip(n, a.qualityMobile == k) { fx.set(a.copy(qualityMobile = k)) } }
        }
        Label("Высокое — до 320 кбит/с, обычное — 192, экономия — 128 (меньше трафика). Скачанные треки всегда в лучшем качестве.")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Моя волна по треку, когда треки закончились", modifier = Modifier.weight(1f))
            androidx.compose.material3.Switch(checked = a.autoWave, onCheckedChange = { fx.set(a.copy(autoWave = it)) })
        }
        Label("Как в Яндексе: включили трек из поиска — после него пойдут похожие (Яндекс и VK).")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Эквалайзер", modifier = Modifier.weight(1f))
            androidx.compose.material3.Switch(checked = a.eqOn, onCheckedChange = { fx.set(a.copy(eqOn = it)) })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            fx.PRESETS.forEach { (name, gains) -> Chip(name, a.preset == name) { fx.set(a.copy(preset = name, gains = gains, eqOn = true)) } }
            if (a.preset == "Свой") Chip("Свой", true) {}
        }
        if (a.eqOn) {
            fx.BANDS.forEachIndexed { i, hz ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (hz >= 1000) "${hz / 1000} кГц" else "$hz Гц", fontSize = 12.sp, color = Muted, modifier = Modifier.width(56.dp))
                    androidx.compose.material3.Slider(
                        value = a.gains.getOrElse(i) { 0 }.toFloat(),
                        onValueChange = { v ->
                            val g = a.gains.toMutableList().also { it[i] = v.toInt() }
                            fx.set(a.copy(gains = g, preset = "Свой"))
                        },
                        valueRange = -12f..12f,
                        steps = 23,
                        modifier = Modifier.weight(1f),
                    )
                    val g = a.gains.getOrElse(i) { 0 }
                    Text((if (g > 0) "+" else "") + g, fontSize = 12.sp, modifier = Modifier.width(32.dp))
                }
            }
            Label("Системный эквалайзер телефона обычно имеет 5 полос — соседние полосы объединяются.")
        }
    }
}

