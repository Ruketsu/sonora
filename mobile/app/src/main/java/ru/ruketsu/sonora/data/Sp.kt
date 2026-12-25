package ru.ruketsu.sonora.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put
import kotlinx.serialization.json.buildJsonObject
import ru.ruketsu.sonora.BuildConfig
import ru.ruketsu.sonora.player.PlayerHub
import java.io.File

@Serializable
data class SpUser(val id: String = "", val name: String = "", val avatar: String? = null, val premium: Boolean = false, /** Умеет ли телефон играть защищённый звук Spotify. */ val sound: Boolean = false)

@Serializable
data class SpList(val uri: String = "", val kind: String = "", val title: String = "", val author: String = "", val cover: String? = null, val tracks: List<Track> = emptyList())

@Serializable
data class SpFound(val tracks: List<Track> = emptyList(), val lists: List<SpList> = emptyList())

/** Сообщение страницы Spotify: ready | reply | state | ended | error (см. shared/spotify-bridge.js). */
@Serializable
data class SpMsg(
    val t: String = "", val id: JsonPrimitive? = null, val user: SpUser? = null, val error: String? = null,
    val ok: Boolean = false, val r: JsonElement? = null, val text: String? = null,
    val ad: Boolean = false, val began: Boolean = false, val paused: Boolean = false, val buffering: Boolean = false,
    val ms: Long = 0,
)

/**
 * Spotify: пользователь входит на странице Spotify, дальше эта страница живёт скрыто
 * и играет музыку обычным веб-плеером. Sonora просит у неё библиотеку и отдаёт команды.
 * Методы вызываются с главного потока.
 */
@SuppressLint("StaticFieldLeak") // WebView создан от контекста приложения, экран подставляется только на время показа
object Sp {
    private const val ORIGIN = "https://open.spotify.com"
    private const val HOME = "$ORIGIN/"
    private const val LOGIN = "https://accounts.spotify.com/ru/login?continue=https%3A%2F%2Fopen.spotify.com%2F"

    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var dir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _user = MutableStateFlow<SpUser?>(null)
    val user: StateFlow<SpUser?> = _user
    private val _starting = MutableStateFlow(false)
    val starting: StateFlow<Boolean> = _starting
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _mine = MutableStateFlow<List<Track>?>(null)
    /** «Любимые треки» Spotify; null — ещё не загружены. */
    val mine: StateFlow<List<Track>?> = _mine
    private val _mineError = MutableStateFlow<String?>(null)
    val mineError: StateFlow<String?> = _mineError
    private val _liked = MutableStateFlow<Set<String>>(emptySet())
    val liked: StateFlow<Set<String>> = _liked
    private val _lists = MutableStateFlow<List<SpList>?>(null)
    val lists: StateFlow<List<SpList>?> = _lists
    private val _own = MutableStateFlow(true)
    /** true — звук самого Spotify, false — такие же треки из других сервисов. */
    val own: StateFlow<Boolean> = _own
    private val _login = MutableStateFlow(false)
    /** Идёт вход: экран показывает страницу Spotify. */
    val login: StateFlow<Boolean> = _login

    private var web: WebView? = null
    private var ready = CompletableDeferred<Unit>()
    private var seq = 0
    private val pending = HashMap<String, CompletableDeferred<JsonElement?>>()

    /** Может ли звук идти из самого Spotify. */
    val sounds get() = _own.value && _user.value?.sound == true && (_error.value == null || ready.isCompleted)

    fun init(context: Context) {
        app = context.applicationContext
        prefs = context.getSharedPreferences("sonora", Context.MODE_PRIVATE)
        dir = File(context.filesDir, "spotify").apply { mkdirs() }
        _own.value = prefs.getBoolean("sp_own", true)
        _user.value = prefs.getString("sp_user", null)?.let { runCatching { Ym.json.decodeFromString<SpUser>(it) }.getOrNull() } ?: return
        setMine(read("likes.json"))
        _lists.value = read("lists.json")
        // Страница тяжёлая — поднимаем её, когда само приложение уже открылось.
        Handler(Looper.getMainLooper()).postDelayed({ if (web == null && _user.value != null) start() }, 1500)
    }

    private inline fun <reified T> read(name: String): T? = runCatching { Ym.json.decodeFromString<T>(File(dir, name).readText()) }.getOrNull()
    private inline fun <reified T> write(name: String, v: T) {
        val s = Ym.json.encodeToString(v)
        scope.launch(Dispatchers.IO) {
            runCatching {
                val tmp = File(dir, "$name.tmp")
                tmp.writeText(s)
                tmp.renameTo(File(dir, name))
            }
        }
    }

    private fun setMine(l: List<Track>?) {
        _mine.value = l
        _liked.value = l.orEmpty().map { it.id }.toSet()
    }

    // ---------- страница Spotify ----------

    @SuppressLint("SetJavaScriptEnabled")
    private fun page(): WebView {
        web?.let { return it }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))
            error("Обновите «Android System WebView» в Google Play — старая версия не подходит для Spotify")
        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
        val w = WebView(MutableContextWrapper(app))
        // Свой профиль: выход из Spotify не трогает вход в другие сервисы.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) runCatching { WebViewCompat.setProfile(w, "spotify") }
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            // «Версия для компьютера»: мобильная страница Spotify вместо плеера предлагает своё приложение.
            val chrome = Regex("Chrome/(\\d+)").find(WebSettings.getDefaultUserAgent(app))?.groupValues?.get(1) ?: "140"
            userAgentString = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome.0.0.0 Safari/537.36"
            if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) runCatching {
                val m = WebSettingsCompat.getUserAgentMetadata(this)
                WebSettingsCompat.setUserAgentMetadata(this, androidx.webkit.UserAgentMetadata.Builder(m).setMobile(false).setPlatform("Linux").setModel("").build())
            }
        }
        // Без явного размера страница считает высоту экрана нулевой и показывает пустоту.
        w.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        cookies(w).setAcceptThirdPartyCookies(w, true)
        w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        w.webViewClient = object : WebViewClient() {
            // Ссылки вида spotify:// и intent:// открыли бы другое приложение.
            override fun shouldOverrideUrlLoading(view: WebView, r: WebResourceRequest) = r.url.scheme != "https"

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                // Системе не хватило памяти: поднимаем страницу заново, приложение живёт дальше.
                drop()
                if (_user.value != null) start()
                PlayerHub.onSp(SpMsg(t = "error", text = "Страница Spotify перезапустилась"))
                return true
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(r: PermissionRequest) {
                // Странице нужен только защищённый звук; остальное (микрофон, камера) не даём.
                val ok = r.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }.toTypedArray()
                if (ok.isNotEmpty() && r.origin.host == "open.spotify.com") r.grant(ok) else r.deny()
            }
        }
        WebViewCompat.addWebMessageListener(w, "SonoraHost", setOf(ORIGIN)) { _, m, _, main, _ ->
            if (main) m.data?.let { s -> runCatching { Ym.json.decodeFromString<SpMsg>(s) }.getOrNull()?.let(::onMsg) }
        }
        val js = app.assets.open("spotify-bridge.js").bufferedReader().use { it.readText() }
        WebViewCompat.addDocumentStartJavaScript(w, js, setOf(ORIGIN))
        size(w)
        web = w
        return w
    }

    /** Вне экрана странице всё равно нужен размер — как у окна на компьютере. */
    private fun size(w: WebView) {
        w.measure(View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
        w.layout(0, 0, 1280, 800)
    }

    private fun profile(w: WebView) = if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) runCatching { WebViewCompat.getProfile(w) }.getOrNull() else null
    private fun cookies(w: WebView): CookieManager = profile(w)?.cookieManager ?: CookieManager.getInstance()

    /** Показать страницу на экране (вход или «Показать страницу Spotify»). */
    fun attach(activity: Context): View = page().also {
        (it.parent as? ViewGroup)?.removeView(it)
        it.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        (it.context as MutableContextWrapper).baseContext = activity
    }

    fun detach() {
        val w = web ?: return
        (w.parent as? ViewGroup)?.removeView(w)
        (w.context as MutableContextWrapper).baseContext = app
        size(w)
    }

    private fun drop() {
        val w = web ?: return
        web = null
        ready = CompletableDeferred()
        pending.values.forEach { it.completeExceptionally(IllegalStateException("Spotify перезапускается")) }
        pending.clear()
        (w.parent as? ViewGroup)?.removeView(w)
        w.destroy()
    }

    private fun open(url: String) {
        ready = CompletableDeferred()
        _starting.value = true
        _error.value = null
        try {
            page().loadUrl(url)
        } catch (e: Exception) {
            _starting.value = false
            _login.value = false
            _error.value = e.text()
            return
        }
        if (url == HOME) scope.launch {
            val r = ready
            if (withTimeoutOrNull(70_000) { r.await() } == null && r === ready && _error.value == null) {
                _starting.value = false
                _error.value = "Spotify не загрузился — проверьте связь"
            }
        }
    }

    fun start() = open(HOME)

    fun startLogin() {
        _login.value = true
        open(LOGIN)
    }

    /** Закрыли страницу, не войдя. */
    fun cancelLogin() {
        if (!_login.value) return
        _login.value = false
        _starting.value = false
        if (_user.value == null) drop()
    }

    private fun onMsg(m: SpMsg) {
        when (m.t) {
            "reply" -> pending.remove(m.id?.content)?.let { if (m.ok) it.complete(m.r) else it.completeExceptionally(IllegalStateException(m.error ?: "Ошибка Spotify")) }
            "ready" -> {
                val u = m.user
                if (u == null) {
                    if (_login.value) return // страница открылась до входа
                    _starting.value = false
                    _error.value = m.error ?: "Сессия Spotify закончилась — войдите снова"
                    return
                }
                prefs.edit().putString("sp_user", Ym.json.encodeToString(u)).apply()
                _user.value = u
                _starting.value = false
                _error.value = null
                _login.value = false
                ready.complete(Unit)
                refresh()
            }
            else -> PlayerHub.onSp(m)
        }
    }

    suspend fun call(method: String, args: JsonObject = JsonObject(emptyMap()), ms: Long = 30_000): JsonElement? = withContext(Dispatchers.Main.immediate) {
        if (web == null && _user.value != null) start()
        withTimeoutOrNull(45_000) { ready.await() } ?: error("Spotify не загрузился — проверьте связь")
        val id = (++seq).toString()
        val d = CompletableDeferred<JsonElement?>()
        pending[id] = d
        // Имя и параметры уходят как JSON — в код страницы они не подставляются.
        web?.evaluateJavascript("window.__sonoraSp && window.__sonoraSp.call($id, ${JsonPrimitive(method)}, $args)", null)
        try {
            // Обёртка: сам ответ может быть null.
            (withTimeoutOrNull(ms) { listOf(d.await()) } ?: error("Spotify долго не отвечает")).first()
        } finally {
            pending.remove(id)
        }
    }

    /** Команда плееру без ответа. */
    fun send(method: String, args: JsonObject = JsonObject(emptyMap())) {
        scope.launch { runCatching { call(method, args) } }
    }

    fun logout() {
        val w = web
        if (w != null) {
            val c = cookies(w)
            if (profile(w) != null) {
                c.removeAllCookies(null)
                profile(w)?.webStorage?.deleteAllData()
            } else {
                for (host in listOf("https://open.spotify.com", "https://accounts.spotify.com"))
                    c.getCookie(host).orEmpty().split(";").map { it.substringBefore("=").trim() }.filter { it.isNotEmpty() }.forEach { n ->
                        for (d in listOf("", "; Domain=.spotify.com")) c.setCookie(host, "$n=; Max-Age=0; Path=/$d")
                    }
                WebStorage.getInstance().deleteOrigin(ORIGIN)
            }
            c.flush()
            w.clearCache(true)
        }
        prefs.edit().remove("sp_user").apply()
        _user.value = null
        PlayerHub.onSp(SpMsg(t = "error", text = "Вы вышли из Spotify"))
        drop()
        setMine(null)
        _lists.value = null
        _error.value = null
        _mineError.value = null
        _starting.value = false
        dir.listFiles()?.forEach { it.delete() }
    }

    fun setOwn(v: Boolean) {
        prefs.edit().putBoolean("sp_own", v).apply()
        _own.value = v
        PlayerHub.resetSpSubs()
    }

    // ---------- библиотека ----------

    fun refresh() {
        scope.launch {
            launch {
                try {
                    val l: List<Track> = Ym.json.decodeFromJsonElement(call("likes", ms = 120_000)!!)
                    if (_user.value == null) return@launch
                    setMine(l)
                    _mineError.value = null
                    write("likes.json", l)
                } catch (e: Exception) {
                    _mineError.value = e.text()
                }
            }
            launch {
                try {
                    val l: List<SpList> = Ym.json.decodeFromJsonElement(call("lists", ms = 60_000)!!)
                    if (_user.value == null) return@launch
                    _lists.value = l
                    write("lists.json", l)
                } catch (_: Exception) {
                    if (_lists.value == null) _lists.value = emptyList()
                }
            }
        }
    }

    suspend fun list(uri: String): SpList = Ym.json.decodeFromJsonElement(call("list", buildJsonObject { put("uri", uri) }, 90_000)!!)

    suspend fun search(q: String, limit: Int = 30): SpFound = Ym.json.decodeFromJsonElement(call("search", buildJsonObject { put("q", q); put("limit", limit) })!!)

    /** Лайк сразу уходит в Spotify; если не вышло — возвращаем как было. */
    suspend fun toggleLike(t: Track) {
        if (_user.value == null) error("Сначала войдите в Spotify")
        val before = _mine.value.orEmpty()
        val was = before.any { it.id == t.id }
        setMine(if (was) before.filter { it.id != t.id } else listOf(t) + before)
        try {
            call("like", buildJsonObject { put("id", t.id.removePrefix("sp:")); put("on", !was) })
            write("likes.json", _mine.value.orEmpty())
        } catch (e: Exception) {
            setMine(before)
            throw e
        }
    }
}
