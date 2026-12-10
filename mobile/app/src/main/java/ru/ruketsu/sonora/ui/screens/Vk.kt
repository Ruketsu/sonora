package ru.ruketsu.sonora.ui.screens

import ru.ruketsu.sonora.data.Ym
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Clear
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebChromeClient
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import ru.ruketsu.sonora.data.text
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
    var stuck by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf("") }
    var lastError by remember { mutableStateOf("") }
    var reloads by remember { mutableStateOf(0) }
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
            Box(Modifier.weight(1f)) {
                // key: «Обновить» пересоздаёт окно целиком (с чистым кэшем).
                androidx.compose.runtime.key(reloads) {
                    VkAuthWebView(onStuck = { stuck = true }, onPage = { page = it }, onError = { lastError = it }) { accept(it) }
                }
            }
            // Запасной путь, если страница VK зависла.
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                Text(
                    if (stuck) "Подтвердите вход в приложении VK и вернитесь сюда — вход завершится сам. Если страница осталась пустой:"
                    else "Страница пустая или не грузится?",
                    color = Muted,
                    fontSize = 13.sp,
                )
                Row {
                    TextButton(onClick = { lastError = ""; reloads++ }) { Text("Обновить страницу") }
                    TextButton(onClick = { web = false; manual = true }) { Text("Через браузер") }
                }
                if (lastError.isNotEmpty()) Text(lastError, color = Muted, fontSize = 10.sp, maxLines = 2)
                // Адрес без параметров — чтобы по скриншоту было видно, где встал вход.
                if (page.isNotEmpty()) Text(page.removePrefix("https://"), color = Muted, fontSize = 10.sp, maxLines = 1)
            }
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
        VkAppLogin(onDone = { Vk.check() })
        (error ?: sessionError)?.let { msg ->
            Text(msg, color = Danger, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
            TextButton(onClick = { Vk.check() }) { Text("Повторить") }
        }
        Text(
            "Вход подтверждается в приложении VK — пароль Sonora не видит. На этом устройстве хранится только токен доступа.",
            color = Muted,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 24.dp),
        )
    }
}

/**
 * Вход через приложение VK без страницы VK ID. VK выдаёт ссылку: на этом телефоне её
 * открывает приложение VK, на другом устройстве — сканер QR в приложении VK. Затем VK
 * показывает «Запрос входа с нового устройства» с 6 цифрами — их вводят здесь.
 */
@Composable
private fun VkAppLogin(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var login by remember { mutableStateOf<Pair<Vk.AppLogin, String>?>(null) }
    var state by remember { mutableStateOf<Vk.AppLoginState?>(null) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var showQr by remember { mutableStateOf(false) }

    fun openVk(url: String) {
        val viaApp = Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage("com.vkontakte.android")
        if (runCatching { ctx.startActivity(viaApp) }.isFailure) {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        }
    }

    fun start(qr: Boolean) {
        busy = true; err = null; state = null; code = ""; showQr = qr
        scope.launch {
            try {
                val l = Vk.appLoginStart()
                login = l
                state = Vk.AppLoginState.Waiting
                if (!qr) openVk(l.first.authUrl)
            } catch (e: Exception) {
                err = e.text()
            }
            busy = false
        }
    }

    fun finish() { login = null; showQr = false; onDone() }

    // Опрос статуса, пока ждём (продолжается и пока открыто приложение VK).
    LaunchedEffect(login) {
        val l = login ?: return@LaunchedEffect
        while (true) {
            delay(2000)
            if (checking) continue
            val r = runCatching { Vk.appLoginCheck(l.second) }
            val s = r.getOrNull()
            if (s == null) { err = r.exceptionOrNull()?.text(); continue }
            err = null
            state = s
            if (s == Vk.AppLoginState.Done) { finish(); break }
            if (s == Vk.AppLoginState.Expired) { login = null; break }
        }
    }

    val l = login
    if (l == null) {
        Button(onClick = { start(qr = false) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Войти через приложение VK") }
        OutlinedButton(onClick = { start(qr = true) }, enabled = !busy, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text("Показать QR-код для другого телефона")
        }
        if (state == Vk.AppLoginState.Expired) {
            Text("Время на подтверждение вышло — начните ещё раз.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        }
    } else {
        val needCode = state == Vk.AppLoginState.NeedCode
        if (showQr && !needCode) {
            QrImage(l.first.authUrl, Modifier.padding(top = 4.dp).size(240.dp))
            Text(
                "Откройте приложение VK на телефоне, где вы вошли, → сканер QR и наведите на этот код.",
                color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp),
            )
        } else if (!needCode) {
            Text(
                "Подтвердите вход в открывшемся приложении VK и вернитесь сюда.",
                color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp),
            )
            TextButton(onClick = { openVk(l.first.authUrl) }) { Text("Открыть приложение VK ещё раз") }
        }
        if (needCode) {
            Text(
                "VK показал «Запрос входа с нового устройства» и 6 цифр — введите их здесь:",
                color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp),
            )
            OutlinedTextField(
                value = code,
                onValueChange = { code = it.filter(Char::isDigit).take(6) },
                label = { Text("6 цифр из VK") },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Button(
                onClick = {
                    checking = true
                    err = null
                    scope.launch {
                        val r = runCatching { Vk.appLoginCheck(l.second, code) }
                        checking = false
                        when (val s = r.getOrNull()) {
                            null -> err = r.exceptionOrNull()?.text()
                            Vk.AppLoginState.Done -> finish()
                            is Vk.AppLoginState.Other -> err = s.info
                            Vk.AppLoginState.Expired -> { state = s; login = null }
                            else -> err = "VK не принял код — проверьте цифры"
                        }
                    }
                },
                enabled = code.length == 6 && !checking,
                modifier = Modifier.padding(top = 8.dp),
            ) { Text(if (checking) "Проверяю…" else "Войти") }
        }
        TextButton(onClick = { login = null; showQr = false; state = null }) { Text("Отмена") }
    }
    err?.let { Text(it, color = Danger, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp)) }
}

/** QR-код (рисуется из матрицы, которую строит ядро). */
@Composable
private fun QrImage(text: String, modifier: Modifier = Modifier) {
    val cells = remember(text) { uniffi.ym_ffi.qrMatrix(text) }
    val n = kotlin.math.sqrt(cells.size.toDouble()).toInt()
    androidx.compose.foundation.Canvas(modifier.background(Color.White, RoundedCornerShape(12.dp)).padding(12.dp)) {
        if (n == 0) return@Canvas
        val cell = size.minDimension / n
        cells.forEachIndexed { i, dark ->
            if (dark) drawRect(Color.Black, topLeft = androidx.compose.ui.geometry.Offset((i % n) * cell, (i / n) * cell), size = androidx.compose.ui.geometry.Size(cell + 0.5f, cell + 0.5f))
        }
    }
}

/**
 * На части телефонов (замечено на Samsung) у страницы VK ID высота html/body выходит 0,
 * и форма входа обрезается до серого фона. Задаём высоту по окну явно и держим её
 * при перестройках страницы (VK ID — одностраничное приложение).
 */
private const val VKID_HEIGHT_FIX = """(function(){
  function fix(){
    var h = window.innerHeight + 'px';
    ['html','body','#root','.vkuiAppRoot__host'].forEach(function(s){
      var e = document.querySelector(s);
      if (e && e.style.getPropertyValue('height') !== h) e.style.setProperty('height', h, 'important');
    });
  }
  fix();
  if (!window.__sonoraHeightFix) {
    window.__sonoraHeightFix = 1;
    window.addEventListener('resize', fix);
    new MutationObserver(fix).observe(document.documentElement, {childList: true, subtree: true});
  }
})();"""

/** Страница VK ID; перехватываем только переход на blank.html с токеном. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun VkAuthWebView(
    onStuck: (String) -> Unit = {},
    onPage: (String) -> Unit = {},
    onError: (String) -> Unit = {},
    onUrl: (String) -> Unit,
) {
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
                settings.javaScriptCanOpenWindowsAutomatically = true
                // User-Agent не подменяем: выдав себя за обычный Chrome, окно получало от VK ID
                // способы подтверждения, недоступные во встроенном браузере («Unknown method passed»).
                Vk.keepCookies(this)
                // Старый кэш VK ID после выхода/обновления их сайта даёт пустую страницу.
                clearCache(true)
                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                        if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) {
                            onError("JS: " + m.message().take(140) + " @" + m.sourceId().substringAfterLast('/').substringBefore('?') + ":" + m.lineNumber())
                        }
                        return false
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val u = request.url.toString()
                        if (check(u)) return true
                        if (u.startsWith("http")) return false
                        // Подтверждение входа в приложении VK (vkontakte://, intent://): открываем
                        // приложение, а эта страница ждёт подтверждения и сама завершит вход.
                        val intent = runCatching {
                            if (u.startsWith("intent:")) Intent.parseUri(u, Intent.URI_INTENT_SCHEME).apply { selector = null; component = null }
                            else Intent(Intent.ACTION_VIEW, Uri.parse(u))
                        }.getOrNull()
                        val opened = intent != null && runCatching { ctx.startActivity(intent) }.isSuccess
                        if (!opened) {
                            intent?.getStringExtra("browser_fallback_url")?.let { view.loadUrl(it) }
                        }
                        onStuck(u)
                        return true
                    }

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                        onError("сеть: ${request.url.host}${request.url.path?.take(40) ?: ""} — ${error.description}")
                    }

                    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: android.webkit.WebResourceResponse) {
                        if (response.statusCode >= 400) onError("HTTP ${response.statusCode}: ${request.url.host}${request.url.path?.take(40) ?: ""}")
                    }

                    override fun onPageCommitVisible(view: WebView, url: String?) = view.evaluateJavascript(VKID_HEIGHT_FIX, null)

                    override fun onPageFinished(view: WebView, url: String?) = view.evaluateJavascript(VKID_HEIGHT_FIX, null)

                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                        if (check(url)) view.stopLoading()
                        else url?.let { onPage(it.substringBefore('?').substringBefore('#')) }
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
fun VkScreen(initialTab: Int = 0) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    val user by Vk.user.collectAsState()
    var askLogout by remember { mutableStateOf(false) }
    VkGate {
        Column(Modifier.fillMaxSize()) {
            SectionHeader("VK Музыка", user?.name) {
                IconButton(onClick = { askLogout = true }) { Icon(Icons.AutoMirrored.Filled.Logout, "Выйти", tint = Muted) }
            }
            PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 16.dp, containerColor = Color.Transparent) {
                listOf("Мои", "Поиск", "Плейлисты", "Подборки").forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, fontSize = 13.sp, maxLines = 1, softWrap = false) })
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
    var transfer by remember { mutableStateOf(false) }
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
            Row(Modifier.fillMaxWidth().padding(16.dp, 4.dp, 16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { PlayerHub.playTracks(shown) }, enabled = shown.isNotEmpty()) { Text("Слушать") }
                Spacer(Modifier.weight(1f))
                DownloadAllButton(shown)
            }
            TextButton(onClick = { transfer = true }, enabled = all.orEmpty().isNotEmpty(), modifier = Modifier.padding(horizontal = 8.dp)) { Text("Перенести в Яндекс") }
            if (transfer) {
                val items = Vk.wanted(all.orEmpty())
                TransferDialog("Мои аудиозаписи VK", "Яндекс", { p -> Ym.importTo("Мои аудиозаписи VK", items, p) }) { transfer = false }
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
                leadingIcon = { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.Search, null) },
                trailingIcon = { if (text.isNotEmpty()) androidx.compose.material3.IconButton(onClick = { text = "" }) { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.Clear, "Очистить") } },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
        }
        if (query.isEmpty()) item { Empty("Начните вводить запрос") }
        else item {
            LoadBox(res) { list ->
                Column {
                    if (list.isEmpty()) Empty("Ничего не нашлось")
                    // Из поиска — только выбранный трек, дальше волна по нему.
                    list.forEach { t -> TrackRow(t, { PlayerHub.playTracks(listOf(t)) }) }
                }
            }
        }
    }
}

@Composable
private fun VkPlaylists() {
    val nav = LocalNav.current
    val res = rememberLoad(Unit) { Vk.playlists() }
    var spotify by remember { mutableStateOf(false) }
    if (spotify) SpotifyImportDialog(defaultVk = true) { spotify = false }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
        TextButton(onClick = { spotify = true }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Импорт из Spotify") }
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
    var transfer by remember { mutableStateOf(false) }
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
                        Row(Modifier.fillMaxWidth().padding(16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button(onClick = { PlayerHub.playTracks(list) }, enabled = list.isNotEmpty()) { Text("Слушать") }
                            Spacer(Modifier.weight(1f))
                            DownloadAllButton(list)
                        }
                        TextButton(onClick = { transfer = true }, enabled = list.isNotEmpty(), modifier = Modifier.padding(horizontal = 8.dp)) { Text("Перенести в Яндекс") }
                        if (transfer) {
                            val items = Vk.wanted(list)
                            TransferDialog(title, "Яндекс", { p -> Ym.importTo(title, items, p) }) { transfer = false }
                        }
                        list.forEachIndexed { i, t -> TrackRow(t, { PlayerHub.playTracks(list, i) }) }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

