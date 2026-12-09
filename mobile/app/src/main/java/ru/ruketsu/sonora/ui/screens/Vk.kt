package ru.ruketsu.sonora.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import ru.ruketsu.sonora.data.Track
import ru.ruketsu.sonora.data.Vk
import ru.ruketsu.sonora.data.toTrack
import ru.ruketsu.sonora.player.PlayerHub
import ru.ruketsu.sonora.ui.Accent
import ru.ruketsu.sonora.ui.Accent2
import ru.ruketsu.sonora.ui.Bg3
import ru.ruketsu.sonora.ui.CardRow
import ru.ruketsu.sonora.ui.Danger
import ru.ruketsu.sonora.ui.DownloadAllButton
import ru.ruketsu.sonora.ui.Empty
import ru.ruketsu.sonora.ui.ErrorBox
import ru.ruketsu.sonora.ui.LoadBox
import ru.ruketsu.sonora.ui.LocalNav
import ru.ruketsu.sonora.ui.MediaCard
import ru.ruketsu.sonora.ui.Muted
import ru.ruketsu.sonora.ui.PixelCat
import ru.ruketsu.sonora.ui.Routes
import ru.ruketsu.sonora.ui.SectionTitle
import ru.ruketsu.sonora.ui.TrackRow
import ru.ruketsu.sonora.ui.rememberLoad

// ---------- вход ----------

/** Вход в VK внутри раздела: страница VK ID или ссылка из браузера телефона. */
@Composable
private fun VkLoginPanel() {
    val ctx = LocalContext.current
    val sessionError by Vk.error.collectAsState()
    var web by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    fun accept(url: String) {
        if (Vk.acceptUrl(url)) {
            Vk.keepCookies()
            web = false
            Vk.check()
        } else {
            error = "В ссылке нет токена VK — скопируйте адрес страницы целиком после входа"
        }
    }

    if (web) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { web = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
                Text("Вход в VK", fontWeight = FontWeight.SemiBold)
            }
            VkAuthWebView { accept(it) }
        }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PixelCat(140.dp, pick = true)
        Text("VK Музыка", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
        Text(
            "Войдите, чтобы слушать свои аудиозаписи, плейлисты, подборки и волну VK.",
            color = Muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        Button(onClick = { web = true }, modifier = Modifier.fillMaxWidth()) { Text("Войти через VK") }
        TextButton(onClick = { manual = !manual }) { Text("Войти через браузер телефона") }
        if (manual) {
            Text(
                "1. Откройте страницу входа в браузере (там вы, возможно, уже вошли в VK).\n" +
                    "2. После входа скопируйте адрес страницы целиком и вставьте сюда.\n" +
                    "При таком входе приложение не сможет само его продлевать — раз в сутки придётся входить заново. Надёжнее кнопка «Войти через VK».",
                color = Muted,
                fontSize = 13.sp,
            )
            OutlinedButton(
                onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Vk.authUrl()))) },
                modifier = Modifier.padding(top = 8.dp),
            ) { Text("Открыть в браузере") }
            OutlinedTextField(
                value = link,
                onValueChange = { link = it },
                label = { Text("Ссылка с #access_token=") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Button(onClick = { accept(link) }, enabled = link.isNotBlank(), modifier = Modifier.padding(top = 8.dp)) { Text("Войти") }
        }
        (error ?: sessionError)?.let { msg ->
            Text(msg, color = Danger, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
            TextButton(onClick = { Vk.check() }) { Text("Повторить") }
        }
        Text(
            "Пароль и коды вводятся только на странице VK. Приложение хранит лишь токен доступа на этом устройстве и само продлевает его раз в сутки.",
            color = Muted,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 24.dp),
        )
    }
}

/** Страница VK ID; перехватываем только переход на blank.html с токеном. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun VkAuthWebView(onUrl: (String) -> Unit) {
    var delivered by remember { mutableStateOf(false) }
    fun check(url: String?): Boolean {
        if (url == null || !url.contains("access_token=")) return false
        if (!delivered) {
            delivered = true
            onUrl(url)
        }
        return true
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                Vk.keepCookies(this)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val u = request.url.toString()
                        if (check(u)) return true
                        // Кнопки «войти через приложение VK» и т. п. — во внешнее приложение.
                        if (!u.startsWith("http")) {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) }
                            return true
                        }
                        return false
                    }

                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                        if (check(url)) view.stopLoading()
                    }
                }
                loadUrl(Vk.authUrl())
            }
        },
    )
}

/** Показывает раздел VK только после входа. */
@Composable
fun VkGate(content: @Composable () -> Unit) {
    val checked by Vk.checked.collectAsState()
    val user by Vk.user.collectAsState()
    when {
        user != null -> content()
        !checked -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = Accent) }
        else -> VkLoginPanel()
    }
}

// ---------- раздел ----------

@Composable
fun VkScreen() {
    var tab by rememberSaveable { mutableStateOf(0) }
    val user by Vk.user.collectAsState()
    var askLogout by remember { mutableStateOf(false) }
    VkGate {
        Column(Modifier.fillMaxSize()) {
            SectionHeader("VK Музыка", user?.name) {
                IconButton(onClick = { askLogout = true }) { Icon(Icons.AutoMirrored.Filled.Logout, "Выйти", tint = Muted) }
            }
            PrimaryTabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
                listOf("Мои", "Поиск", "Плейлисты", "Подборки").forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, fontSize = 13.sp, maxLines = 1) })
                }
            }
            when (tab) {
                0 -> VkMine()
                1 -> VkSearch()
                2 -> VkPlaylists()
                else -> VkCatalog()
            }
        }
    }
    if (askLogout) {
        AlertDialog(
            onDismissRequest = { askLogout = false },
            title = { Text("Выйти из VK?") },
            text = { Text("Скачанные треки останутся на устройстве.") },
            confirmButton = { TextButton(onClick = { askLogout = false; PlayerHub.stop(); Vk.logout() }) { Text("Выйти") } },
            dismissButton = { TextButton(onClick = { askLogout = false }) { Text("Отмена") } },
        )
    }
}

/** Волна VK — рекомендации самого VK (VK Микс). */
@Composable
private fun VkWaveCard() {
    val own by PlayerHub.own.collectAsState()
    val playing by PlayerHub.playing.collectAsState()
    val on = own == PlayerHub.VK_WAVE
    Row(
        Modifier
            .fillMaxWidth()
            .padding(16.dp, 12.dp, 16.dp, 4.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(Accent.copy(alpha = 0.4f), Accent2.copy(alpha = 0.2f), Bg3)))
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Волна VK", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Бесконечные рекомендации VK Микс", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
        }
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(Color.White)
                .clickable { if (on) PlayerHub.toggle() else PlayerHub.startVkWave() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (on && playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Волна VK", tint = Color.Black)
        }
    }
}

@Composable
private fun VkMine() {
    val mine by Vk.mine.collectAsState()
    val mineError by Vk.mineError.collectAsState()
    var filter by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(Sort.Added) }
    val all = mine
    val shown = all.orEmpty().filtered(filter).sortedBy(sort)
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            VkWaveCard()
            OwnWaveCard("Своя волна VK", "По вашим ${all?.size ?: "…"} аудиозаписям", all.orEmpty())
            Row(Modifier.padding(16.dp, 4.dp, 16.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { PlayerHub.playTracks(shown) }, enabled = shown.isNotEmpty()) { Text("Слушать") }
                DownloadAllButton(shown)
            }
            SortAndFilter(sort, { sort = it }, filter, { filter = it })
        }
        when {
            all == null && mineError != null -> item { ErrorBox(mineError!!, { Vk.loadMine() }) }
            all == null -> item { Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator(color = Accent) } }
            shown.isEmpty() -> item { Empty("Здесь пока пусто") }
        }
        itemsIndexed(shown, key = { i, t -> "${t.id}:$i" }) { i, t -> TrackRow(t, { PlayerHub.playTracks(shown, i) }) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun VkSearch() {
    var text by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(text) {
        delay(450)
        query = text.trim()
    }
    val res = rememberLoad(query) { if (query.isEmpty()) emptyList() else Vk.search(query) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Треки и исполнители в VK") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
        }
        if (query.isEmpty()) item { Empty("Начните вводить запрос") }
        else item {
            LoadBox(res) { list ->
                Column {
                    if (list.isEmpty()) Empty("Ничего не нашлось")
                    list.forEachIndexed { i, t -> TrackRow(t, { PlayerHub.playTracks(list, i) }) }
                }
            }
        }
    }
}

@Composable
private fun VkPlaylists() {
    val nav = LocalNav.current
    val res = rememberLoad(Unit) { Vk.playlists() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
        LoadBox(res) { list ->
            if (list.isEmpty()) Empty("Плейлистов пока нет")
            Box(Modifier.padding(horizontal = 16.dp)) {
                ru.ruketsu.sonora.ui.CardGrid(list) { p ->
                    MediaCard(p.cover, p.title, "${p.count} треков") { nav.navigate(Routes.vkPlaylist(p.owner_id, p.id, p.access_key, p.title)) }
                }
            }
        }
    }
}

@Composable
private fun VkCatalog() {
    val nav = LocalNav.current
    val res = rememberLoad(Unit) { Vk.catalog() }
    LazyColumn(Modifier.fillMaxSize()) {
        item { VkWaveCard() }
        item {
            LoadBox(res) { blocks ->
                Column {
                    if (blocks.isEmpty()) Empty("VK не прислал подборок")
                    blocks.forEach { b ->
                        val tracks = b.audios.map { it.toTrack() }
                        SectionTitle(b.title) {
                            if (tracks.isNotEmpty()) TextButton(onClick = { PlayerHub.playTracks(tracks) }) { Text("Слушать") }
                        }
                        tracks.take(6).forEachIndexed { i, t -> TrackRow(t, { PlayerHub.playTracks(tracks, i) }) }
                        if (b.playlists.isNotEmpty()) {
                            CardRow(b.playlists) { p ->
                                MediaCard(p.cover, p.title, if (p.count > 0) "${p.count} треков" else null) {
                                    nav.navigate(Routes.vkPlaylist(p.owner_id, p.id, p.access_key, p.title))
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
fun VkPlaylistScreen(owner: Long, id: Long, key: String?, title: String) {
    val nav = LocalNav.current
    val res = rememberLoad(owner, id) { Vk.playlist(owner, id, key) }
    VkGate {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Row(Modifier.padding(top = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2)
                }
            }
            item {
                LoadBox(res) { list ->
                    Column {
                        OwnWaveCard("Волна: $title", "Своя волна по этому плейлисту", list)
                        Row(Modifier.padding(16.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { PlayerHub.playTracks(list) }, enabled = list.isNotEmpty()) { Text("Слушать") }
                            DownloadAllButton(list)
                        }
                        list.forEachIndexed { i, t -> TrackRow(t, { PlayerHub.playTracks(list, i) }) }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

