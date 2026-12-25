package ru.ruketsu.sonora.ui.screens

import androidx.compose.material.icons.filled.Key
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.automirrored.filled.VolumeUp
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
import ru.ruketsu.sonora.ui.Accent2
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
    SetSection("pet", "Питомец", "котик питомец стиль цвет эмоция шапка"),
    SetSection("sound", "Звук", "звук переход кроссфейд эквалайзер пресет бас частоты"),
    SetSection("never", "Не ставить в волне", "не ставить волна исполнитель трек скрыть"),
    SetSection("accounts", "Аккаунты", "аккаунт вход выход яндекс vk вк плюс"),
    SetSection("downloads", "Загрузки", "папка имя файла теги загрузки скачивание автоскачивание лайки wi-fi"),
    SetSection("about", "О приложении", "версия обновление о приложении"),
)

/**
 * Настройки: главная — группы крупных строк (как на ПК), каждая ведёт в свой раздел;
 * частые переключатели прямо в строке; внизу обновления и версия. `sec` — открыть раздел.
 */
@Composable
fun SettingsScreen(sec: String = "") {
    if (sec.isNotEmpty()) {
        val title = SECTIONS.firstOrNull { it.id == sec }?.title ?: "Настройки"
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize()) {
            item { ru.ruketsu.sonora.ui.screens.PageBar(title) }
            item {
                when (sec) {
                    "look" -> AppearanceCard()
                    "pet" -> CatCard()
                    "sound" -> SoundCard()
                    "never" -> NeverCard()
                    "accounts" -> AccountsCard()
                    "downloads" -> DownloadsCard()
                    else -> UpdatesCard()
                }
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.height(96.dp)) }
        }
        return
    }
    SettingsHome()
}

@Composable
private fun SettingsHome() {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("sonora", android.content.Context.MODE_PRIVATE) }
    val ya by ru.ruketsu.sonora.data.YandexSession.account.collectAsState()
    val vk by ru.ruketsu.sonora.data.Vk.user.collectAsState()
    val sc by ru.ruketsu.sonora.data.Sc.user.collectAsState()
    val sp by ru.ruketsu.sonora.data.Sp.user.collectAsState()
    val a by ru.ruketsu.sonora.player.AudioFx.prefs.collectAsState()
    val blocked by ru.ruketsu.sonora.data.Blocked.state.collectAsState()
    val ui by Prefs.ui.collectAsState()
    val cat by Prefs.cat.collectAsState()
    val mode by AutoDownload.mode.collectAsState()
    val done by ru.ruketsu.sonora.data.Downloads.done.collectAsState()
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var autoUpd by remember { mutableStateOf(prefs.getBoolean("update_auto", true)) }
    val q = query.trim().lowercase()
    val qName = { id: Int -> ru.ruketsu.sonora.player.AudioFx.QUALITIES.firstOrNull { it.first == id }?.second?.lowercase() ?: "$id" }
    fun open(sec: String) = nav.navigate(ru.ruketsu.sonora.ui.Routes.settings(sec))

    // Все строки главной: группа, значок, цвет, заголовок, подпись, слова для поиска, действие или переключатель.
    data class R(val group: String, val icon: ImageVector, val tint: Color, val title: String, val sub: String, val words: String, val toggle: Boolean? = null, val onToggle: ((Boolean) -> Unit)? = null, val onClick: (() -> Unit)? = null, val badge: String? = null)
    val rows = listOf(
        R("Аккаунты", Icons.Default.MusicNote, Color(0xFFF2C94C), "Яндекс Музыка",
            if (ya == null) "не подключено" else (ya?.account?.displayName ?: "вход выполнен") + if (ya?.plus?.hasPlus == true) " · Плюс" else "",
            "аккаунт вход выход яндекс плюс", onClick = { open("accounts") }, badge = "Я"),
        R("Аккаунты", Icons.Default.MusicNote, Color(0xFF2787F5), "VK Музыка",
            vk?.let { "${it.first_name} ${it.last_name}".trim() } ?: "не подключено", "аккаунт вход выход vk вк", onClick = { open("accounts") }, badge = "VK"),
        R("Аккаунты", Icons.Default.MusicNote, SC_ORANGE, "SoundCloud", sc?.name ?: "не подключено", "аккаунт soundcloud саундклауд профиль прокси proxy socks", onClick = { open("accounts") }, badge = "SC"),
        R("Аккаунты", Icons.Default.MusicNote, SP_GREEN, "Spotify", sp?.let { it.name + if (it.premium) " · Premium" else " · бесплатный" } ?: "не подключено", "аккаунт вход выход spotify спотифай premium премиум", onClick = { if (sp == null) nav.navigate(ru.ruketsu.sonora.ui.Routes.sp(0)) else open("accounts") }, badge = "SP"),
        R("Звук", Icons.Default.GraphicEq, Color(0xFF3B2D6B), "Эквалайзер и переход",
            (if (a.eqOn) a.preset else "эквалайзер выключен") + " · переход " + (if (a.crossfade > 0) "${a.crossfade} с" else "выкл"),
            "звук эквалайзер переход кроссфейд пресет бас", onClick = { nav.navigate(ru.ruketsu.sonora.ui.Routes.EQ) }),
        R("Звук", Icons.Default.Tune, Color(0xFF2D4A6B), "Качество звука", "Wi‑Fi: ${qName(a.quality)} · сеть: ${qName(a.qualityMobile)}",
            "качество трафик кбит wi-fi мобильная", onClick = { open("sound") }),
        R("Звук", Icons.Default.Waves, Color(0xFF2D6B55), "Волна после трека", "похожие, когда очередь закончилась",
            "волна похожие трек очередь", toggle = a.autoWave, onToggle = { ru.ruketsu.sonora.player.AudioFx.set(a.copy(autoWave = it)) }),
        R("Звук", Icons.AutoMirrored.Filled.VolumeUp, Color(0xFF2D556B), "Одинаковая громкость", "тихие и громкие треки звучат ровно",
            "одинаковая громкость выравнивание нормализация тихо громко", toggle = a.norm, onToggle = { ru.ruketsu.sonora.player.AudioFx.set(a.copy(norm = it)) }),
        R("Звук", Icons.Default.Block, Color(0xFF6B2D2D), "Не ставить в волне", if (blocked.size == 0) "список пуст" else "${blocked.size} в списке",
            "не ставить волна исполнитель трек скрыть", onClick = { open("never") }),
        R("Приложение", Icons.Default.Palette, Color(0xFF6B2D55), "Тема и масштаб",
            Prefs.theme(ui.theme).name + " · масштаб " + (if (ui.scale > 0f) "${(ui.scale * 100).toInt()}%" else "авто"), "тема цвет акцент размер масштаб анимация снег", onClick = { open("look") }),
        R("Приложение", Icons.Default.Pets, Color(0xFF6B552D), "Питомец",
            Prefs.cats.styles.firstOrNull { it.id == cat.style }?.name ?: "питомец", "котик питомец стиль цвет эмоция шапка код секретный", onClick = { open("pet") }),
        R("Приложение", Icons.Default.Download, Color(0xFF2D5A6B), "Загрузки",
            "${done.size} скачано · папка, имена файлов, теги", "папка имя файла теги обложка загрузки скачивание автоскачивание лайки", onClick = { open("downloads") }),
        R("Приложение", Icons.Default.Info, Color(0xFF4A2D6B), "О приложении", "отчёт о сбое, версия", "версия о приложении сбой отчёт", onClick = { open("about") }),
    )
    val shown = rows.filter { q.isEmpty() || it.title.lowercase().contains(q) || it.words.contains(q) || it.group.lowercase().contains(q) }

    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize()) {
        item {
            ru.ruketsu.sonora.ui.screens.PageBar("Настройки") {
                ru.ruketsu.sonora.ui.ActionIcon(Icons.Default.Search, "Найти настройку", tint = if (searching) Accent else MaterialTheme.colorScheme.onSurface) { searching = !searching; if (!searching) query = "" }
            }
            if (searching) ru.ruketsu.sonora.ui.screens.ListSearch(query, { query = it }) { searching = false }
        }
        shown.groupBy { it.group }.forEach { (group, list) ->
            item {
                Text(group.uppercase(), color = Muted, fontSize = 12.sp, letterSpacing = 1.sp, modifier = Modifier.padding(start = 22.dp, top = 16.dp, bottom = 6.dp))
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(18.dp)).background(Bg2)) {
                    list.forEachIndexed { i, r ->
                        if (i > 0) Box(Modifier.fillMaxWidth().padding(start = 62.dp).height(1.dp).background(Bg3))
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { r.onClick?.invoke() ?: r.onToggle?.invoke(!(r.toggle ?: false)) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(Modifier.size(36.dp).clip(if (r.badge != null) CircleShape else RoundedCornerShape(10.dp)).background(r.tint), contentAlignment = Alignment.Center) {
                                if (r.badge != null) Text(r.badge, color = if (r.badge == "Я") Color(0xFF1A1500) else Color.White, fontWeight = FontWeight.Bold, fontSize = if (r.badge.length > 1) 12.sp else 15.sp)
                                else Icon(r.icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(r.title, fontWeight = FontWeight.SemiBold)
                                Text(r.sub, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                            if (r.toggle != null) androidx.compose.material3.Switch(checked = r.toggle, onCheckedChange = { r.onToggle?.invoke(it) })
                            else Text("›", color = Muted, fontSize = 22.sp)
                        }
                    }
                }
            }
        }
        if (shown.isEmpty()) item { Text("Ничего не нашлось", color = Muted, modifier = Modifier.padding(22.dp)) }
        if (q.isEmpty() || "секретный код коды фишки".contains(q)) item { CodeRow() }
        if (q.isEmpty()) item { UpdateRow(autoUpd) { autoUpd = it; prefs.edit().putBoolean("update_auto", it).apply() } }
        item { androidx.compose.foundation.layout.Spacer(Modifier.height(96.dp)) }
    }
}

/** Строка ввода секретного кода прямо в настройках: открывает скрытых питомцев и другие фишки. */
@Composable
private fun CodeRow() {
    var code by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    fun submit() {
        val title = Prefs.redeem(code)
        msg = if (title != null) true to "Открыто: $title" else false to "Такого кода нет"
        if (title != null) code = ""
    }
    Text("СЕКРЕТНЫЙ КОД", color = Muted, fontSize = 12.sp, letterSpacing = 1.sp, modifier = Modifier.padding(start = 22.dp, top = 16.dp, bottom = 6.dp))
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(18.dp)).background(Bg2).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF8A2E5A)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Key, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
            androidx.compose.foundation.text.BasicTextField(
                value = code,
                onValueChange = { code = it; msg = null },
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Accent),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { submit() }),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                modifier = Modifier.weight(1f),
                decorationBox = { inner -> Box { if (code.isEmpty()) Text("Введите код", color = Muted, fontSize = 15.sp); inner() } },
            )
            androidx.compose.material3.TextButton(onClick = { submit() }, enabled = code.isNotBlank()) { Text("ОК") }
        }
        msg?.let { (ok, text) -> Text(text, color = if (ok) Accent2 else Danger, fontSize = 13.sp, modifier = Modifier.padding(start = 48.dp, bottom = 4.dp)) }
    }
}

/** Низ главной настроек: проверка обновлений, автопроверка при запуске и версия. */
@Composable
private fun UpdateRow(auto: Boolean, onAuto: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var update by remember { mutableStateOf<Updater.Update?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var busy by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(16.dp, 18.dp, 16.dp, 0.dp).clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(listOf(Accent.copy(alpha = 0.28f), Bg2))).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Accent), contentAlignment = Alignment.Center) {
                if (busy && progress == null) androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                else Icon(Icons.Default.Refresh, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f).clickable(enabled = !busy && update == null) {
                busy = true
                status = "Проверяю…"
                scope.launch {
                    runCatching { Updater.check(BuildConfig.VERSION_NAME) }
                        .onSuccess { update = it; status = if (it == null) "Установлена последняя версия" else null }
                        .onFailure { status = "Не удалось проверить: ${it.message}" }
                    busy = false
                }
            }) {
                Text(if (update != null) "Доступна версия ${update!!.version}" else "Проверить обновления", fontWeight = FontWeight.SemiBold)
                Text("Sonora ${BuildConfig.VERSION_NAME} · при запуске", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = Muted, fontSize = 12.sp)
            }
            androidx.compose.material3.Switch(checked = auto, onCheckedChange = onAuto)
        }
        status?.let { Text(it, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
        update?.let { u ->
            if (u.notes.isNotBlank()) Text(u.notes.take(500), color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            Button(enabled = !busy, modifier = Modifier.padding(top = 8.dp), onClick = {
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
            progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), color = Accent) }
        }
    }
}

/** Быстрые переключатели: анимация темы, эквалайзер, переход, автоскачивание. */
@Composable
private fun QuickTiles() {
    val nav = LocalNav.current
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
            // Эквалайзер — своя страница с ползунками и пресетами.
            QuickTile("🎚", "Эквалайзер", if (audio.eqOn) audio.preset else "Выкл", audio.eqOn, true, Modifier.weight(1f)) {
                nav.navigate(ru.ruketsu.sonora.ui.Routes.EQ)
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
        val sc by ru.ruketsu.sonora.data.Sc.user.collectAsState()
        var scLink by remember { mutableStateOf(false) }
        AccountRow(
            badge = "SC", color = SC_ORANGE,
            title = sc?.name ?: "SoundCloud",
            sub = if (sc != null) "Профиль подключён по ссылке" else "По ссылке на профиль, без пароля",
            loggedIn = sc != null,
            onLogin = { scLink = true },
            onLogout = { ru.ruketsu.sonora.data.Sc.disconnect() },
        )
        if (scLink) ScLinkDialog { scLink = false }
        val sp by ru.ruketsu.sonora.data.Sp.user.collectAsState()
        val spOwn by ru.ruketsu.sonora.data.Sp.own.collectAsState()
        AccountRow(
            badge = "SP", color = SP_GREEN,
            title = sp?.name ?: "Spotify",
            sub = sp?.let { (if (it.premium) "Premium" else "Бесплатный") + if (spOwn && it.sound) " · звук из Spotify" else " · звук из других сервисов" } ?: "Подойдёт и бесплатный аккаунт",
            loggedIn = sp != null,
            onLogin = { nav.navigate(ru.ruketsu.sonora.ui.Routes.sp(0)) },
            onLogout = { ru.ruketsu.sonora.data.Sp.logout() },
        )
        val proxy by ru.ruketsu.sonora.data.Sc.proxy.collectAsState()
        val scDown by ru.ruketsu.sonora.data.Sc.down.collectAsState()
        var proxyOpen by remember { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(SC_ORANGE), contentAlignment = Alignment.Center) {
                Text("⇄", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            }
            Column(Modifier.weight(1f)) {
                Text("Прокси SoundCloud", fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(
                    proxy?.let { ru.ruketsu.sonora.data.ScProxy.label(it) + if (scDown) " · не отвечает" else "" } ?: "Если он закрыт в вашей сети",
                    color = Muted, fontSize = 12.sp,
                )
            }
            androidx.compose.material3.OutlinedButton(onClick = { proxyOpen = true }) { Text(if (proxy == null) "Добавить" else "Изменить") }
        }
        if (proxyOpen) ScProxyDialog { proxyOpen = false }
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
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Реагирует на музыку", modifier = Modifier.weight(1f))
            androidx.compose.material3.Switch(checked = cat.live, onCheckedChange = { Prefs.setCat(cat.copy(live = it)) })
        }
        Label("Прыгает в такт, качается под спокойное, дремлет на паузе и радуется лайкам.")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Питомец на волне", modifier = Modifier.weight(1f))
            androidx.compose.material3.Switch(checked = cat.wave, onCheckedChange = { Prefs.setCat(cat.copy(wave = it)) })
        }
        Label("Большой питомец на главной. Если выключить, останется только маленький в шапке.")
        Label("Кто это")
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

private val NAME_PATTERNS = listOf("artistTitle" to "Исполнитель - Название", "titleArtist" to "Название - Исполнитель", "title" to "Название")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadsCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dl = ru.ruketsu.sonora.data.Downloads
    val mode by AutoDownload.mode.collectAsState()
    val o by dl.opts.collectAsState()
    val done by dl.done.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var changed by remember { mutableStateOf(false) }
    fun say(t: String) = android.widget.Toast.makeText(ctx, t, android.widget.Toast.LENGTH_LONG).show()
    fun set(n: ru.ruketsu.sonora.data.Downloads.Opts) { if (n != o) { dl.setOpts(n); changed = true } }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
        val path = uri?.let(::treeToPath)
        when {
            uri == null -> {}
            path == null || !dl.canSaveTo(path) -> say("Android не даёт сохранять музыку в эту папку. Выберите папку внутри «Музыка» или «Загрузки».")
            else -> set(o.copy(folder = path))
        }
    }
    Card("Файлы") {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { picker.launch(null) }.padding(vertical = 6.dp)) {
            Text("Папка", fontWeight = FontWeight.SemiBold)
            Text(dl.folder.path.replace("/storage/emulated/0/", "").replace("/", " / "), color = Muted, fontSize = 13.sp)
        }
        if (o.folder != null) androidx.compose.material3.TextButton(onClick = { set(o.copy(folder = null)) }) { Text("Вернуть Music / Sonora") }
        Label("Имя файла")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { NAME_PATTERNS.forEach { (k, n) -> Chip(n, o.pattern == k) { set(o.copy(pattern = k)) } } }
        SwitchLine("Обложка и теги в файле", "название, исполнитель и обложка видны в любом плеере", o.tags) { set(o.copy(tags = it)) }
        SwitchLine("Папки по исполнителям", "Sonora / Исполнитель / трек", o.byArtist) { set(o.copy(byArtist = it)) }
        if (done.isNotEmpty()) {
            if (changed) Label("Новые правила действуют на следующие загрузки. Уже скачанное можно привести к ним кнопкой ниже.")
            androidx.compose.material3.OutlinedButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    val (ok, bad) = dl.rearrange()
                    say("Готово: $ok" + if (bad > 0) ", не удалось перенести: $bad" else "")
                    busy = false
                    changed = false
                }
            }) { Text(if (busy) "Обрабатываю…" else "Применить к скачанному (${done.size})") }
        }
    }
    Card("Автоскачивание новых лайков") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AutoDownload.Mode.entries.forEach { m ->
                Chip(m.label, mode == m) { AutoDownload.setMode(m, PlayerHub.liked.value) }
            }
        }
        Label("Треки SoundCloud не скачиваются: сервис этого не разрешает.")
    }
}

@Composable
private fun SwitchLine(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!on) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(sub, color = Muted, fontSize = 12.sp)
        }
        androidx.compose.material3.Switch(checked = on, onCheckedChange = onChange)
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
/** Треки и исполнители, которых волна обходит: посмотреть и вернуть. */
@Composable
private fun NeverCard() {
    val b by ru.ruketsu.sonora.data.Blocked.state.collectAsState()
    @Composable
    fun line(title: String, sub: String, back: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(sub, color = Muted, fontSize = 12.sp, maxLines = 1)
        }
        androidx.compose.material3.OutlinedButton(onClick = back) { Text("Вернуть") }
    }
    Card("Не ставить в волне") {
        Label("Волна обходит эти треки и исполнителей. В альбомах, плейлистах и поиске они остаются. Добавить — через меню «⋮» у трека.")
        b.artists.forEach { a -> line(a, "Исполнитель") { ru.ruketsu.sonora.data.Blocked.removeArtist(a) } }
        b.tracks.forEach { t -> line(t.title, t.artist) { ru.ruketsu.sonora.data.Blocked.remove(t.id) } }
        if (b.size == 0) Text("Здесь пока пусто", color = Muted)
    }
}

@Composable
private fun SoundCard() {
    val a by ru.ruketsu.sonora.player.AudioFx.prefs.collectAsState()
    val fx = ru.ruketsu.sonora.player.AudioFx
    val nav = ru.ruketsu.sonora.ui.LocalNav.current
    Card("Звук") {
        Row(
            Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).clickable { nav.navigate(ru.ruketsu.sonora.ui.Routes.EQ) }.padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Эквалайзер и плавный переход", fontWeight = FontWeight.SemiBold)
                Text(
                    (if (a.eqOn) a.preset else "Эквалайзер выключен") + " · переход " + (if (a.crossfade > 0) "${a.crossfade} с" else "выкл"),
                    color = Muted, fontSize = 13.sp,
                )
            }
            Text("›", fontSize = 22.sp, color = Muted)
        }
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
    }
}

