package ru.ruketsu.sonora.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MusicNote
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import ru.ruketsu.sonora.data.Sp
import ru.ruketsu.sonora.data.SpFound
import ru.ruketsu.sonora.data.SpList
import ru.ruketsu.sonora.player.PlayerHub
import ru.ruketsu.sonora.ui.*

val SP_GREEN = Color(0xFF1FB45A)
private val SP_DARK = Color(0xFF06210F)

/** Вкладки: 0 — любимые, 1 — плейлисты и альбомы, 2 — поиск. */
@Composable
fun SpScreen(initialTab: Int = 0) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    var page by remember { mutableStateOf(false) }
    val user by Sp.user.collectAsState()
    val login by Sp.login.collectAsState()
    if (login) return SpPage("Вход в Spotify") { Sp.cancelLogin() }
    if (page) return SpPage("Страница Spotify") { page = false }
    if (user == null) return SpLogin()
    val top: @Composable () -> Unit = {
        PageBar("Spotify") {
            MoreMenu(listOf("Обновить" to { Sp.refresh() }, "Показать страницу Spotify" to { page = true }, "Выйти из Spotify" to { Sp.logout() }))
        }
        SpBeta(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        SpStatus()
        PickChips(listOf("Любимые", "Плейлисты и альбомы", "Поиск"), tab) { tab = it }
    }
    when (tab) {
        0 -> {
            val mine by Sp.mine.collectAsState()
            val mineError by Sp.mineError.collectAsState()
            val error by Sp.error.collectAsState()
            ServiceTracks(
                top = top,
                all = mine,
                error = mineError ?: error,
                onRetry = { Sp.refresh() },
                waveTitle = "Волна Spotify",
                hint = "Ваши «Любимые треки». Сердечко в Sonora ставит и снимает лайк в самом Spotify.",
                more = emptyList(),
                empty = "Отмечайте треки сердечком — они появятся здесь и в Spotify",
                download = false,
            )
        }
        1 -> SpLists(top)
        else -> SpSearch(top)
    }
}

/** Настоящая страница Spotify: вход и всё, что он просит подтвердить. */
@Composable
private fun SpPage(title: String, onClose: () -> Unit) {
    androidx.activity.compose.BackHandler { onClose() }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
            Text(title, fontWeight = FontWeight.SemiBold)
        }
        AndroidView(factory = { Sp.attach(it) }, onRelease = { Sp.detach() }, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun SpLogin() {
    val error by Sp.error.collectAsState()
    LazyColumn(Modifier.fillMaxSize()) {
        item { PageBar("Spotify") }
        item {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(76.dp).clip(rounded(22.dp)).background(Brush.linearGradient(listOf(Color(0xFF23C465), Color(0xFF127A3B)))), Alignment.Center) {
                    Icon(Icons.Default.GraphicEq, null, tint = SP_DARK, modifier = Modifier.size(40.dp))
                }
                Text("Spotify в Sonora", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                SpBeta()
                Point(Icons.Default.Favorite, "Любимые треки, плейлисты, альбомы и поиск — рядом с остальной музыкой")
                Point(Icons.Default.MusicNote, "Подходит и бесплатный аккаунт, и Premium. На бесплатном остаётся реклама Spotify")
                Point(Icons.Default.Lock, "Вход на странице Spotify: пароль Sonora не видит")
                Button(
                    onClick = { Sp.startLogin() },
                    colors = ButtonDefaults.buttonColors(containerColor = SP_GREEN, contentColor = SP_DARK),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) { Text("Войти в Spotify", fontWeight = FontWeight.Bold) }
                error?.let { Text(it, color = Danger, fontSize = 13.sp, textAlign = TextAlign.Center) }
                Text(
                    "Это неофициальный способ: он может перестать работать после обновления Spotify, а сам Spotify вправе ограничить аккаунт. Если аккаунт важен, войдите в запасной.",
                    color = Muted, fontSize = 12.sp, lineHeight = 17.sp, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun Point(icon: ImageVector, text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, tint = SP_GREEN, modifier = Modifier.size(20.dp))
        Text(text, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
    }
}

/** Предупреждение: Spotify ещё тестируется. */
@Composable
private fun SpBeta(modifier: Modifier = Modifier) {
    val amber = Color(0xFFE0A02C)
    Row(
        modifier.fillMaxWidth().clip(rounded(16.dp)).background(Bg2).background(amber.copy(alpha = 0.16f)).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(20.dp).clip(CircleShape).background(amber), Alignment.Center) { Text("!", color = Color(0xFF1D1400), fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 13.sp) }
        Column(Modifier.weight(1f)) {
            Text("Spotify ещё тестируется", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text("Возможны ошибки: трек может не включиться или лайк — не сохраниться.", fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}

/** Кто вошёл и откуда идёт звук. */
@Composable
fun SpStatus() {
    val u = Sp.user.collectAsState().value ?: return
    val own by Sp.own.collectAsState()
    val error by Sp.error.collectAsState()
    val starting by Sp.starting.collectAsState()
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(rounded(16.dp)).background(Bg2).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (u.avatar != null) CoverImage(u.avatar, 40.dp, CircleShape)
            else Box(Modifier.size(40.dp).clip(CircleShape).background(SP_GREEN), Alignment.Center) { Text("SP", color = SP_DARK, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(u.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text(
                        if (u.premium) "Premium" else "Бесплатный", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
                        color = if (u.premium) SP_DARK else Muted,
                        modifier = Modifier.clip(rounded(6.dp)).background(if (u.premium) SP_GREEN else Bg3).padding(horizontal = 7.dp, vertical = 1.dp),
                    )
                }
                Text(
                    error ?: when {
                        starting -> "Подключаюсь…"
                        !u.sound -> "Защищённый звук здесь не поддерживается — треки ищутся в других сервисах"
                        !own -> "Треки ищутся в Яндексе, VK и SoundCloud"
                        u.premium -> "Звук идёт из Spotify"
                        else -> "Звук идёт из Spotify, между треками бывает его реклама"
                    },
                    color = if (error != null) Danger else Muted, fontSize = 12.sp, lineHeight = 16.sp,
                )
            }
            error?.let { e ->
                val again = "войдите" in e
                TextButton(onClick = { if (again) Sp.startLogin() else Sp.start() }) { Text(if (again) "Войти" else "Повторить") }
            }
        }
        if (u.sound) Row(Modifier.fillMaxWidth().clip(rounded(12.dp)).background(Bg3).padding(3.dp)) {
            for ((v, label) in listOf(true to "Звук Spotify", false to "Другие сервисы")) Box(
                Modifier.weight(1f).clip(rounded(10.dp)).background(if (own == v) Accent else Color.Transparent).clickable { Sp.setOwn(v) }.padding(vertical = 8.dp),
                Alignment.Center,
            ) { Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (own == v) OnAccent else Muted, maxLines = 1) }
        }
    }
}

@Composable
fun SpListCard(p: SpList) {
    val nav = LocalNav.current
    MediaCard(p.cover, p.title, "Spotify · " + if (p.kind == "album") "альбом" else p.author) { nav.navigate(Routes.spList(p.uri)) }
}

@Composable
private fun SpLists(top: @Composable () -> Unit) {
    val lists by Sp.lists.collectAsState()
    LazyColumn(Modifier.fillMaxSize()) {
        item { top() }
        item {
            val l = lists
            when {
                l == null -> Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator(color = Accent) }
                l.isEmpty() -> Empty("В библиотеке пока нет плейлистов и альбомов")
                else -> Box(Modifier.padding(16.dp, 6.dp)) { CardGrid(l) { SpListCard(it) } }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun SpSearch(top: @Composable () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(text) {
        delay(450)
        query = text.trim()
    }
    val res = rememberLoad(query) { if (query.isEmpty()) SpFound() else Sp.search(query) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            top()
            ServiceSearchField(text, { text = it }, "Треки и плейлисты в Spotify")
        }
        val r = res.data
        if (query.isEmpty()) item { Empty("Начните вводить название трека, исполнителя или плейлиста") }
        else if (r == null) item { LoadBox(res) {} }
        else {
            if (r.lists.isNotEmpty()) item { CardRow(r.lists) { SpListCard(it) } }
            if (r.tracks.isEmpty()) item { Empty("Ничего не нашлось") }
            else itemsIndexed(r.tracks, key = { i, t -> "${t.id}:$i" }) { _, t -> TrackRow(t, { PlayerHub.playTracks(listOf(t)) }) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
fun SpListScreen(uri: String) {
    val info = rememberLoad(uri) { Sp.list(uri) }
    val p = info.data
    PlaylistPage(Load(p?.tracks, info.error, info.loading, info.reload), p?.cover, if (":album:" in uri) "Альбом Spotify" else "Плейлист Spotify", p?.title ?: "Загружаю…", p?.author) { list ->
        ListActions(list, download = false, more = if (list.isEmpty()) emptyList() else listOf("Своя волна по плейлисту" to { PlayerHub.startOwnWave("Волна: ${p?.title}", list) }))
    }
}
