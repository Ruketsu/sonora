package ru.ruketsu.sonora.ui.screens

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

/** Настройки: оформление, питомец, загрузки, обновления. */
@Composable
fun SettingsScreen() {
    val nav = LocalNav.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
            Text("Настройки", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        }
        AppearanceCard()
        CatCard()
        SoundCard()
        DownloadsCard()
        UpdatesCard()
        // Запас снизу: последняя строка не должна прятаться под нижней панелью.
        androidx.compose.foundation.layout.Spacer(Modifier.height(96.dp))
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
    Card("Обновления") {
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

