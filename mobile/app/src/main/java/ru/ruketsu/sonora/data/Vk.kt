package ru.ruketsu.sonora.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import uniffi.ym_ffi.VkClient
import uniffi.ym_ffi.YmException
import uniffi.ym_ffi.vkAuthUrl
import uniffi.ym_ffi.vkTokenFromUrl
import java.io.File
import kotlin.coroutines.resume

/**
 * VK Музыка: вход через страницу VK ID (от имени vk.com), тихое продление суточного
 * токена в невидимом WebView (сессия VK живёт в общих cookie WebView), треки, поиск,
 * плейлисты, каталог, волна VK. Само API и скачивание потока — в Rust (vk-core).
 */
object Vk {
    @Serializable
    private data class Saved(val token: String, val userId: Long, val expiresAt: Long = 0)

    @Serializable
    private data class Got(val token: String, val userId: Long, val expiresIn: Long = 0)

    private val client: VkClient by lazy { VkClient() }
    private lateinit var prefs: SharedPreferences
    private lateinit var app: Context
    private lateinit var cache: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val renewLock = Mutex()
    private var expiresAt = 0L

    private val _checked = MutableStateFlow(false)
    val checked: StateFlow<Boolean> = _checked
    private val _user = MutableStateFlow<VkUser?>(null)
    val user: StateFlow<VkUser?> = _user
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    /** «Мои аудиозаписи» — лайки VK. null — ещё не загружены. */
    private val _mine = MutableStateFlow<List<Track>?>(null)
    val mine: StateFlow<List<Track>?> = _mine
    private val _mineError = MutableStateFlow<String?>(null)
    val mineError: StateFlow<String?> = _mineError
    /** id треков VK с сердечком: свои + добавленные в этой сессии чужие. */
    private val _liked = MutableStateFlow<Set<String>>(emptySet())
    val liked: StateFlow<Set<String>> = _liked
    private val copies = HashMap<String, String>()

    fun init(context: Context) {
        app = context.applicationContext
        cache = File(context.cacheDir, "vk")
        prefs = context.getSharedPreferences("sonora", Context.MODE_PRIVATE)
        prefs.getString("vk_token", null)?.let { s ->
            runCatching { Ym.json.decodeFromString<Saved>(s) }.getOrNull()?.let {
                client.setToken(it.token, it.userId)
                expiresAt = it.expiresAt
            }
        }
    }

    val hasToken get() = prefs.getString("vk_token", null) != null

    fun authUrl(): String = vkAuthUrl()

    /** Сохраняет токен из адреса после входа; false — в адресе токена нет. */
    fun acceptUrl(url: String): Boolean {
        val g = vkTokenFromUrl(url)?.let { runCatching { Ym.json.decodeFromString<Got>(it) }.getOrNull() } ?: return false
        save(g)
        return true
    }

    // ---------- вход через приложение VK (без страницы VK ID) ----------

    @Serializable
    data class AppLogin(val authUrl: String, val authCode: String = "", val expiresIn: Long = 120)

    /** Состояние входа через приложение VK. */
    sealed interface AppLoginState {
        data object Waiting : AppLoginState
        data object Scanned : AppLoginState
        data object NeedCode : AppLoginState
        data object Expired : AppLoginState
        data object Done : AppLoginState
        data class Other(val info: String) : AppLoginState
    }

    @Serializable
    private data class QrStatusJson(val status: String, val token: String? = null, val userId: Long = 0, val info: String? = null)

    /** Начинает вход: VK выдаёт ссылку (её открывает приложение VK) и код для сверки. Возвращает (данные, сырой JSON для проверки). */
    suspend fun appLoginStart(): Pair<AppLogin, String> {
        val raw = withContext(Dispatchers.IO) { client.qrStart() }
        return Ym.json.decodeFromString<AppLogin>(raw) to raw
    }

    /** Проверяет, подтвердил ли пользователь вход в приложении VK; при успехе сохраняет токен. */
    suspend fun appLoginCheck(raw: String, code: String? = null): AppLoginState {
        val s = Ym.json.decodeFromString<QrStatusJson>(withContext(Dispatchers.IO) { client.qrCheck(raw, code) })
        return when (s.status) {
            "done" -> {
                // Срок такого токена VK не сообщает: продлеваем только если VK его отвергнет.
                save(Got(s.token ?: return AppLoginState.Other("нет токена"), s.userId, 0))
                AppLoginState.Done
            }
            "waiting" -> AppLoginState.Waiting
            "scanned" -> AppLoginState.Scanned
            "needCode" -> AppLoginState.NeedCode
            "expired" -> AppLoginState.Expired
            else -> AppLoginState.Other(s.info ?: s.status)
        }
    }

    private fun save(g: Got) {
        expiresAt = if (g.expiresIn == 0L) 0 else System.currentTimeMillis() / 1000 + g.expiresIn
        client.setToken(g.token, g.userId)
        prefs.edit().putString("vk_token", Ym.json.encodeToString(Saved(g.token, g.userId, expiresAt))).apply()
    }

    private fun clear() {
        client.setToken(null, 0)
        expiresAt = 0
        prefs.edit().remove("vk_token").remove("vk_user").apply()
        _user.value = null
        _mine.value = null
        copies.clear()
        _liked.value = emptySet()
    }

    /** Выход: кроме токена стираем и сессию VK в WebView — иначе повторный вход застревает на пустой странице. */
    fun logout() {
        clear()
        mineFile.delete()
        val cm = CookieManager.getInstance()
        val hosts = listOf("vk.ru", "vk.com", "id.vk.ru", "id.vk.com", "login.vk.ru", "login.vk.com", "oauth.vk.ru", "oauth.vk.com", "m.vk.ru", "m.vk.com")
        for (h in hosts) {
            val url = "https://$h"
            cm.getCookie(url)?.split(';')?.map { it.substringBefore('=').trim() }?.filter { it.isNotEmpty() }?.forEach { name ->
                val expired = "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT"
                cm.setCookie(url, "$expired; Path=/")
                cm.setCookie(url, "$expired; Path=/; Domain=.${h.substringAfter("id.").substringAfter("login.").substringAfter("oauth.").substringAfter("m.")}")
                cm.setCookie(url, "$expired; Path=/; Domain=$h")
            }
        }
        cm.flush()
        android.webkit.WebStorage.getInstance().deleteAllData()
    }

    private fun expiresWithin(secs: Long) = expiresAt != 0L && System.currentTimeMillis() / 1000 + secs >= expiresAt
    private fun expiring() = expiresWithin(3600)
    private fun expired() = expiresWithin(0)

    private enum class Renew { OK, NEED_LOGIN, FAILED }
    private const val RENEW_FAILED = "не удалось продлить вход в VK — проверьте связь и повторите"

    /** Cookie сессии VK живут в общем хранилище WebView: сохраняем их на диск сразу после входа. */
    fun keepCookies(web: WebView? = null) {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        web?.let { cm.setAcceptThirdPartyCookies(it, true) }
        cm.flush()
    }

    /**
     * Тихое продление: невидимый WebView открывает страницу входа; при живой сессии VK
     * отдаёт новый токен. VK ID при этом сам проходит через id.vk.ru, поэтому страница
     * VK ID — ещё не отказ: ждём токен до таймаута.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun renew(ahead: Long = 3600): Renew = renewLock.withLock {
        if (hasToken && !expiresWithin(ahead)) return Renew.OK
        var sawLogin = false
        var netError = false
        val url = withContext(Dispatchers.Main) {
            withTimeoutOrNull(25_000) {
                suspendCancellableCoroutine<String?> { cont ->
                    val web = WebView(app)
                    fun done(v: String?) {
                        if (cont.isActive) cont.resume(v)
                        Handler(Looper.getMainLooper()).post { web.stopLoading(); web.destroy() }
                    }
                    web.settings.javaScriptEnabled = true
                    web.settings.domStorageEnabled = true
                    keepCookies(web)
                    web.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val u = request.url.toString()
                            if (vkTokenFromUrl(u) != null) { done(u); return true }
                            return !u.startsWith("http")
                        }

                        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                            val u = url ?: return
                            if (vkTokenFromUrl(u) != null) done(u)
                            else if (u.contains("id.vk.") || u.contains("login.vk.")) sawLogin = true
                        }

                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame) { netError = true; done(null) }
                        }
                    }
                    web.loadUrl(authUrl())
                    cont.invokeOnCancellation { Handler(Looper.getMainLooper()).post { web.destroy() } }
                }
            }
        }
        when {
            url != null && acceptUrl(url) -> { keepCookies(); Renew.OK }
            sawLogin && !netError -> Renew.NEED_LOGIN
            else -> Renew.FAILED
        }
    }

    private fun sessionLost(e: Throwable): Nothing {
        clear()
        _error.value = "Сессия VK истекла — войдите снова"
        throw e
    }

    /** Вызов API: продление по сроку и одна повторная попытка, если VK отверг токен. */
    private suspend fun <T> call(block: suspend VkClient.() -> T): T {
        if (!hasToken) throw IllegalStateException("не выполнен вход в VK")
        if (expiring()) {
            val r = renew()
            // Если старый токен ещё жив — работаем с ним и продлим в следующий раз.
            if (r != Renew.OK && expired()) {
                if (r == Renew.NEED_LOGIN) sessionLost(IllegalStateException("сессия VK истекла"))
                // Нет связи: токен не трогаем, вход не теряется.
                throw IllegalStateException(RENEW_FAILED)
            }
        }
        return try {
            withContext(Dispatchers.IO) { client.block() }
        } catch (e: YmException.Unauthorized) {
            expiresAt = 1
            when (renew()) {
                Renew.OK -> withContext(Dispatchers.IO) { client.block() }
                Renew.NEED_LOGIN -> sessionLost(e)
                Renew.FAILED -> throw IllegalStateException(RENEW_FAILED)
            }
        }
    }

    private inline fun <reified T> decode(s: String): T = Ym.json.decodeFromString(s)

    fun check() {
        _checked.value = false
        _error.value = null
        scope.launch {
            if (!hasToken) {
                _user.value = null
            } else {
                // Суточный токен продлеваем заранее, пока сессия VK заведомо жива.
                if (expiresWithin(12 * 3600) && !expiring()) scope.launch { renew(12 * 3600) }
                try {
                    val u: VkUser = decode(call { me() })
                    prefs.edit().putString("vk_user", Ym.json.encodeToString(u)).apply()
                    _user.value = u
                    loadMine()
                } catch (e: Exception) {
                    // Нет сети — показываем сохранённый профиль.
                    val cached = prefs.getString("vk_user", null)?.let { runCatching { decode<VkUser>(it) }.getOrNull() }
                    _user.value = if (hasToken) cached else null
                    if (_user.value == null) _error.value = e.text()
                }
            }
            _checked.value = true
        }
    }

    private val mineFile by lazy { File(app.filesDir, "vk_mine.json") }

    fun loadMine() {
        scope.launch {
            val uid = _user.value?.id ?: 0
            // Сначала — список с прошлого раза: большие медиатеки VK отдаёт несколько секунд.
            if (_mine.value == null) {
                val saved = withContext(Dispatchers.IO) {
                    runCatching { decode<List<Track>>(mineFile.readText()) }.getOrNull()
                }?.takeIf { prefs.getLong("vk_mine_uid", 0) == uid }
                if (saved != null && _mine.value == null) {
                    _mine.value = saved
                    syncLiked()
                }
            }
            try {
                val json = call { my(10_000u) }
                val list = withContext(Dispatchers.Default) { decode<List<VkAudio>>(json).map { it.toTrack() } }
                _mine.value = list
                _mineError.value = null
                syncLiked()
                withContext(Dispatchers.IO) { runCatching { mineFile.writeText(Ym.json.encodeToString(list)) } }
                prefs.edit().putLong("vk_mine_uid", uid).apply()
            } catch (e: Exception) {
                _mineError.value = e.text()
            }
        }
    }

    private fun syncLiked() {
        _liked.value = (_mine.value.orEmpty().map { it.id } + copies.keys).toSet()
    }

    /** Треки Sonora → искомые для другого сервиса (первый артист, название, длительность). */
    fun wanted(tracks: List<Track>) = tracks.map { Wanted(it.artists.firstOrNull()?.name ?: "", it.title, it.durationMs ?: 0) }

    /** Ищет каждый трек в VK и складывает найденное в плейлист VK `title` (новый или уже существующий). */
    suspend fun transfer(title: String, tracks: List<Track>, cover: String? = null, progress: (done: Int, total: Int, found: Int) -> Unit): TransferResult =
        importTo(title, wanted(tracks), cover, progress)

    /** Тот же трек в VK — для замены недоступного. */
    suspend fun find(w: Wanted): Track? = call { findMatch(w.artist, w.title, (w.durationMs / 1000).toUInt()) }?.let { decode<VkAudio>(it).toTrack() }

    suspend fun importTo(title: String, items: List<Wanted>, cover: String? = null, progress: (done: Int, total: Int, found: Int) -> Unit): TransferResult {
        val ids = mutableListOf<String>()
        val missing = mutableListOf<String>()
        items.forEachIndexed { i, w ->
            val json = runCatching { call { findMatch(w.artist, w.title, (w.durationMs / 1000).toUInt()) } }.getOrNull()
            val a = json?.let { runCatching { decode<VkAudio>(it) }.getOrNull() }
            if (a != null) ids += "${a.owner_id}_${a.id}" else missing += "${w.artist} — ${w.title}"
            progress(i + 1, items.size, ids.size)
            // VK ограничивает частоту запросов (~3 в секунду); ядро ещё и повторяет при отказе.
            kotlinx.coroutines.delay(350)
        }
        val unique = ids.distinct()
        if (unique.isNotEmpty()) {
            // Плейлист с таким названием уже есть (повторный перенос) — дописываем недостающее, а не плодим дубль.
            val existing = runCatching { call { findOwnPlaylist(title) } }.getOrNull()
            val pid = existing ?: call { createPlaylist(title) }
            val have = if (existing != null) runCatching { call { playlistIds(existing) } }.getOrDefault(emptyList()).toSet() else emptySet()
            val add = unique.filter { it !in have }
            if (add.isNotEmpty()) call { addToPlaylist(pid, add) }
            if (existing == null && !cover.isNullOrBlank()) runCatching { call { setPlaylistCover(pid, cover) } }
        }
        return TransferResult(items.size, unique.size, missing)
    }

    suspend fun search(q: String): List<Track> = decode<VkItems<VkAudio>>(call { search(q, 0u) }).items.map { it.toTrack() }
    suspend fun playlists(): List<VkPlaylist> = decode<VkItems<VkPlaylist>>(call { playlists() }).items
    suspend fun playlist(ownerId: Long, id: Long, key: String?): List<Track> =
        decode<VkItems<VkAudio>>(call { playlist(ownerId, id, key) }).items.map { it.toTrack() }
    suspend fun catalog(): List<VkCatalogBlock> = decode(call { catalog() })
    suspend fun mix(): List<Track> = decode<List<VkAudio>>(call { mix() }).map { it.toTrack() }

    /** Похожие на трек VK (id вида «vk:owner_id»). */
    suspend fun similar(id: String): List<Track> = decode<List<VkAudio>>(call { similar(id.removePrefix("vk:")) }).map { it.toTrack() }

    private fun parse(id: String): Pair<Long, Long> {
        val (o, i) = id.removePrefix("vk:").split("_")
        return o.toLong() to i.toLong()
    }

    /** Лайк VK = добавить в «Мои аудиозаписи»; снять — удалить свою копию. */
    suspend fun toggleLike(t: Track) {
        val mine = _mine.value.orEmpty()
        if (t.id !in _liked.value) {
            val (o, i) = parse(t.id)
            val newId = call { add(o, i, t.vkId?.split("_")?.getOrNull(2)) }
            val uid = _user.value?.id ?: 0
            val copy = t.copy(id = "vk:${uid}_$newId", vkId = "${uid}_$newId")
            if (copy.id != t.id) copies[t.id] = copy.id
            _mine.value = listOf(copy) + mine
        } else {
            val own = mine.firstOrNull { it.id == t.id } ?: mine.firstOrNull { it.id == copies[t.id] }
            if (own != null) {
                val (o, i) = parse(own.id)
                call { delete(o, i) }
                _mine.value = mine - own
            }
            copies.remove(t.id)
        }
        syncLiked()
    }

    private fun safe(t: Track) = t.id.removePrefix("vk:").filter { it.isDigit() || it == '_' || it == '-' }

    /** Свежая ссылка на поток: плеер начинает играть, не дожидаясь всего файла. */
    suspend fun streamUrl(t: Track): String = call { streamUrl(t.vkId ?: t.id.removePrefix("vk:")) }

    val userAgent: String by lazy { client.userAgent() }

    /** Файл трека в кэше для плеера (блокирующий вызов — только на фоновом потоке). */
    suspend fun cached(t: Track): String {
        val full = t.vkId ?: t.id.removePrefix("vk:")
        val path = call { fetch(full, File(cache, safe(t)).absolutePath) }
        trimCache()
        return path
    }

    /** Скачивает трек в `base` + расширение (для загрузок в Music/Sonora). */
    suspend fun fetchTo(t: Track, base: File): String {
        val full = t.vkId ?: t.id.removePrefix("vk:")
        return call { fetch(full, base.absolutePath) }
    }

    private fun trimCache(keep: Int = 30) {
        val files = cache.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        files.drop(keep).forEach { it.delete() }
    }
}
