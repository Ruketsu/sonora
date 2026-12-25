package ru.ruketsu.sonora.ui.screens

import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.ui.text.style.TextOverflow
import ru.ruketsu.sonora.ui.Bg2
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
import ru.ruketsu.sonora.ui.ListActions
import ru.ruketsu.sonora.ui.ActionIcon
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

/** Номера вкладок в маршрутах: 0 — мои, 1 — поиск, 2 — плейлисты, 3 — подборки. */
private val VK_TABS = listOf(0 to "Мои аудио", 2 to "Плейлисты", 3 to "Подборки", 1 to "Поиск")

@Composable
fun VkScreen(initialTab: Int = 0) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    var askLogout by remember { mutableStateOf(false) }
    var spotify by remember { mutableStateOf(false) }
    val user by Vk.user.collectAsState()
    if (user == null) return VkGate {}
    val top: @Composable () -> Unit = {
        PageBar("VK Музыка") {
            ru.ruketsu.sonora.ui.MoreMenu(listOf("Импорт из Spotify" to { spotify = true }, "Обновить список" to { Vk.loadMine() }, "Выйти из VK" to { askLogout = true }))
        }
        PickChips(VK_TABS.map { it.second }, VK_TABS.indexOfFirst { it.first == tab }) { tab = VK_TABS[it].first }
    }
    when (tab) {
        0 -> VkMine(top)
        1 -> VkSearch(top)
        2 -> VkPlaylists(top)
        else -> VkCatalog(top)
    }
    if (spotify) SpotifyImportDialog(defaultVk = true) { spotify = false }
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

@Composable
private fun VkMine(top: @Composable () -> Unit) {
    var transfer by remember { mutableStateOf(false) }
    val mine by Vk.mine.collectAsState()
    val mineError by Vk.mineError.collectAsState()
    ServiceTracks(
        top = top,
        all = mine,
        error = mineError,
        onRetry = { Vk.loadMine() },
        waveTitle = "Своя волна VK",
        hint = "Это и есть ваши лайки VK: сердечко у трека VK добавляет его сюда. В «Мне нравится» они собраны вместе с другими сервисами.",
        more = if (mine.orEmpty().isNotEmpty()) listOf("Перенести в Яндекс" to { transfer = true }) else emptyList(),
        empty = "Здесь пока пусто",
    )
    if (transfer) {
        val items = remember { Vk.wanted(mine.orEmpty()) }
        TransferDialog("Мои аудиозаписи VK", "Яндекс", { p -> Ym.importTo("Мои аудиозаписи VK", items, p) }) { transfer = false }
    }
}

/** Список треков сервиса: «Слушать» и значки, поиск по лупе, сортировка значком — как в «Мне нравится». */
@Composable
internal fun ServiceTracks(
    top: @Composable () -> Unit,
    all: List<Track>?,
    error: String?,
    onRetry: () -> Unit,
    waveTitle: String,
    hint: String,
    more: List<Pair<String, () -> Unit>>,
    empty: String,
    download: Boolean = true,
) {
    var filter by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(Sort.Added) }
    val own by PlayerHub.own.collectAsState()
    val shown = remember(all, filter, sort) { all.orEmpty().filtered(filter).sortedBy(sort) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            top()
            Box(Modifier.padding(16.dp, 6.dp)) {
                ListActions(
                    shown,
                    download = false,
                    more = buildList {
                        if (download && shown.isNotEmpty()) add("Скачать все" to { ru.ruketsu.sonora.data.Downloads.download(shown) })
                        addAll(more)
                    },
                ) {
                    ActionIcon(Icons.Default.GraphicEq, waveTitle, enabled = all.orEmpty().isNotEmpty(), tint = if (own == waveTitle) Accent else MaterialTheme.colorScheme.onSurface) { PlayerHub.startOwnWave(waveTitle, all.orEmpty()) }
                    ActionIcon(Icons.Default.Search, "Найти в списке", tint = if (searching) Accent else MaterialTheme.colorScheme.onSurface) { searching = !searching; if (!searching) filter = "" }
                    SortButton(sort) { sort = it }
                }
            }
            if (searching) ListSearch(filter, { filter = it }) { searching = false }
            if (all != null) Text("${shown.size} треков", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp))
            Text(hint, color = Muted, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(16.dp, 2.dp, 16.dp, 8.dp))
        }
        when {
            all == null && error != null -> item { ErrorBox(error, onRetry) }
            all == null -> item { Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator(color = Accent) } }
            shown.isEmpty() -> item { Empty(if (filter.isBlank()) empty else "Ничего не нашлось") }
        }
        itemsIndexed(shown, key = { i, t -> "${t.id}:$i" }) { i, t -> TrackRow(t, { PlayerHub.playTracks(shown, i) }) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** Поле поиска внутри раздела сервиса; запрос уходит через полсекунды после ввода. */
@Composable
internal fun ServiceSearchField(text: String, onText: (String) -> Unit, hint: String) {
    OutlinedTextField(
        value = text,
        onValueChange = onText,
        placeholder = { Text(hint) },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { onText("") }) { Icon(Icons.Default.Clear, "Очистить") } },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

@Composable
private fun VkSearch(top: @Composable () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(text) {
        delay(450)
        query = text.trim()
    }
    val res = rememberLoad(query) { if (query.isEmpty()) emptyList() else Vk.search(query) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            top()
            ServiceSearchField(text, { text = it }, "Треки и исполнители в VK")
        }
        if (query.isEmpty()) item { Empty("Начните вводить запрос") }
        else {
            val list = res.data
            if (list == null) item { LoadBox(res) {} }
            else if (list.isEmpty()) item { Empty("Ничего не нашлось") }
            // Из поиска — только выбранный трек, дальше волна по нему.
            else itemsIndexed(list, key = { i, t -> "${t.id}:$i" }) { _, t -> TrackRow(t, { PlayerHub.playTracks(listOf(t)) }) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun VkPlaylists(top: @Composable () -> Unit) {
    val nav = LocalNav.current
    val res = rememberLoad(Unit) { Vk.playlists() }
    LazyColumn(Modifier.fillMaxSize()) {
        item { top() }
        item {
            LoadBox(res) { list ->
                if (list.isEmpty()) Empty("Плейлистов пока нет")
                Box(Modifier.padding(16.dp, 6.dp)) {
                    ru.ruketsu.sonora.ui.CardGrid(list) { p ->
                        MediaCard(p.cover, p.title, "${p.count} треков") { nav.navigate(Routes.vkPlaylist(p.owner_id, p.id, p.access_key, p.title, p.cover)) }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun VkCatalog(top: @Composable () -> Unit) {
    val nav = LocalNav.current
    val res = rememberLoad(Unit) { Vk.catalog() }
    val own by PlayerHub.own.collectAsState()
    val playing by PlayerHub.playing.collectAsState()
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            top()
            val on = own == PlayerHub.VK_WAVE
            WaveRow("Волна VK", "Бесконечные рекомендации VK", Color(0xFF2A5BD7), on && playing) { if (on) PlayerHub.toggle() else PlayerHub.startVkWave() }
        }
        val blocks = res.data
        if (blocks == null) item { LoadBox(res) {} }
        else if (blocks.isEmpty()) item { Empty("VK не прислал подборок") }
        else blocks.forEachIndexed { b, block ->
            val tracks = block.audios.map { it.toTrack() }
            item {
                SectionTitle(block.title) { if (tracks.isNotEmpty()) TextButton(onClick = { PlayerHub.playTracks(tracks) }) { Text("Слушать") } }
            }
            itemsIndexed(tracks.take(6), key = { i, t -> "$b:${t.id}:$i" }) { i, t -> TrackRow(t, { PlayerHub.playTracks(tracks, i) }) }
            if (block.playlists.isNotEmpty()) item {
                CardRow(block.playlists) { p ->
                    MediaCard(p.cover, p.title, if (p.count > 0) "${p.count} треков" else null) { nav.navigate(Routes.vkPlaylist(p.owner_id, p.id, p.access_key, p.title, p.cover)) }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** Узкая строка запуска волны: значок, название, круглая кнопка. */
@Composable
internal fun WaveRow(title: String, sub: String, color: Color, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(16.dp, 6.dp).clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(color.copy(alpha = 0.55f), Bg2))).clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(sub, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(42.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
            Icon(if (on) Icons.Default.Pause else Icons.Default.PlayArrow, title, tint = Color(0xFF121018))
        }
    }
}

@Composable
fun VkPlaylistScreen(owner: Long, id: Long, key: String?, title: String, cover: String? = null) {
    val res = rememberLoad(owner, id) { Vk.playlist(owner, id, key) }
    var transfer by remember { mutableStateOf(false) }
    VkGate {
        PlaylistPage(res, cover, "Плейлист VK", title, null) { list ->
            if (transfer) {
                val items = remember { Vk.wanted(list) }
                TransferDialog(title, "Яндекс", { p -> Ym.importTo(title, items, p) }) { transfer = false }
            }
            ListActions(list, more = listOf("Своя волна по плейлисту" to { PlayerHub.startOwnWave("Волна: $title", list) }, "Перенести в Яндекс" to { transfer = true }).filter { list.isNotEmpty() })
        }
    }
}

/** Страница плейлиста VK и SoundCloud: та же шапка с размытой обложкой, что у Яндекса. */
@Composable
internal fun PlaylistPage(res: ru.ruketsu.sonora.ui.Load<List<Track>>, cover: String?, type: String, title: String, author: String?, actions: @Composable (List<Track>) -> Unit) {
    val nav = LocalNav.current
    val list = res.data
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            IconButton(onClick = { nav.popBackStack() }, modifier = Modifier.padding(start = 4.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
            val sub = listOfNotNull(author?.ifBlank { null }, list?.let { l -> "${l.size} треков · " + ru.ruketsu.sonora.data.fmtTime(l.sumOf { it.durationMs ?: 0 }) }).joinToString(" · ")
            ru.ruketsu.sonora.ui.Header(cover ?: list?.firstNotNullOfOrNull { it.coverUri }, type, title, sub.ifEmpty { null }) { actions(list.orEmpty()) }
        }
        if (list == null) item { LoadBox(res) {} }
        else if (list.isEmpty()) item { Empty("В плейлисте пока пусто") }
        else itemsIndexed(list, key = { i, t -> "${t.id}:$i" }) { i, t -> TrackRow(t, { PlayerHub.playTracks(list, i) }) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
