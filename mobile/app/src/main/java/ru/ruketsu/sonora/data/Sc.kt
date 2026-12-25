package ru.ruketsu.sonora.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import uniffi.ym_ffi.ScClient
import java.io.File

/**
 * SoundCloud: поиск и потоки без входа. Профиль подключается публичной ссылкой —
 * из него берутся лайки и плейлисты. Сердечко в Sonora хранится на телефоне:
 * в сам профиль SoundCloud без входа ничего не записать.
 */
object Sc {
    private val client: ScClient by lazy { ScClient() }
    private lateinit var prefs: SharedPreferences
    private lateinit var dir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _user = MutableStateFlow<ScUser?>(null)
    val user: StateFlow<ScUser?> = _user

    /** Лайки из профиля (последние известные — показываем сразу, потом обновляем). */
    private var profile: List<Track> = emptyList()
    /** Лайки, поставленные в Sonora. */
    private var own: List<Track> = emptyList()

    private val _mine = MutableStateFlow<List<Track>>(emptyList())
    /** Всё понравившееся из SoundCloud: своё и из профиля. */
    val mine: StateFlow<List<Track>> = _mine
    private val _liked = MutableStateFlow<Set<String>>(emptySet())
    val liked: StateFlow<Set<String>> = _liked
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private inline fun <reified T> decode(s: String): T = Ym.json.decodeFromString(s)
    /** Каждый запрос заодно обновляет статус связи. */
    private suspend fun <T> io(block: suspend ScClient.() -> T): T = withContext(Dispatchers.IO) {
        try {
            client.block().also { setDown(false) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isDownError(e)) setDown(true)
            throw e
        }
    }

    // ---------- доступность: в некоторых сетях SoundCloud закрыт ----------

    private val _down = MutableStateFlow(false)
    /** true — SoundCloud сейчас не открывается: волна обходится без него. */
    val down: StateFlow<Boolean> = _down
    @Volatile private var checkedAt = 0L

    private fun setDown(v: Boolean) {
        checkedAt = System.currentTimeMillis()
        _down.value = v
    }

    fun isDownError(e: Throwable) = "SoundCloud недоступен" in e.text()

    /** Связь проверена и есть. Пока проверка не закончилась — волна начинает с других источников. */
    val usable get() = checkedAt > 0 && !_down.value

    /** Недоступность проверена только что — пробовать снова незачем. */
    val blocked get() = _down.value && System.currentTimeMillis() - checkedAt < 60_000

    /** Проверяет связь; true — SoundCloud открывается. */
    suspend fun check(): Boolean = withContext(Dispatchers.IO) { runCatching { client.ping() }.getOrDefault(false) }.also { setDown(!it) }

    private val used get() = _user.value != null || _mine.value.isNotEmpty()

    /** Перед волной: если раньше было закрыто, в фоне смотрим, не открылось ли. */
    fun recheck() {
        if (_down.value && !blocked) scope.launch { check() }
    }

    /** Тот же трек на SoundCloud — для замены недоступного. */
    suspend fun find(w: Wanted): Track? = io { findMatch(w.artist, w.title, w.durationMs.toULong()) }.takeIf { it != "null" }?.let { decode<Track>(it) }

    // ---------- свой прокси ----------

    private val _proxy = MutableStateFlow<String?>(null)
    /** Полный адрес включённого прокси; показывать — через ScProxy.label. */
    val proxy: StateFlow<String?> = _proxy

    private fun applyProxy(url: String?) {
        ScProxy.set(url)
        client.useProxy(url)
        _proxy.value = url
    }

    /** Проверяет прокси и включает; если SoundCloud через него не открылся — ошибка, всё остаётся как было. */
    suspend fun setProxy(text: String) {
        val url = withContext(Dispatchers.IO) { client.connectProxy(text) }
        ScProxy.set(url)
        _proxy.value = url
        prefs.edit().putString("sc_proxy", url).apply()
        setDown(false)
        if (_user.value != null) refresh()
    }

    fun clearProxy() {
        prefs.edit().remove("sc_proxy").apply()
        applyProxy(null)
        scope.launch { check() }
    }

    private fun watchNetwork(context: Context) {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return
        // Срабатывает при запуске и при каждой смене сети, в том числе при включении VPN.
        runCatching {
            cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    if (used) scope.launch { check() }
                }
            })
        }
    }

    private fun read(name: String): List<Track> =
        runCatching { decode<List<Track>>(File(dir, name).readText()) }.getOrDefault(emptyList())

    private fun write(name: String, list: List<Track>) {
        runCatching {
            val tmp = File(dir, "$name.tmp")
            tmp.writeText(Ym.json.encodeToString(list))
            tmp.renameTo(File(dir, name))
        }
    }

    fun init(context: Context) {
        prefs = context.getSharedPreferences("sonora", Context.MODE_PRIVATE)
        dir = File(context.filesDir, "soundcloud").apply { mkdirs() }
        prefs.getString("sc_proxy", null)?.let { applyProxy(it) }
        own = read("likes.json")
        _user.value = prefs.getString("sc_user", null)?.let { runCatching { decode<ScUser>(it) }.getOrNull() }
        if (_user.value != null) profile = read("profile.json")
        sync()
        if (_user.value != null) refresh()
        watchNetwork(context)
    }

    private fun sync() {
        _mine.value = (own + profile).distinctBy { it.id }
        _liked.value = _mine.value.map { it.id }.toSet()
    }

    /** Подключить профиль по ссылке или имени. */
    suspend fun connect(link: String) {
        val r: ScResolved = decode(io { resolve(link) })
        val u = r.user ?: throw IllegalStateException("Это ссылка не на профиль. Нужна вида soundcloud.com/имя")
        prefs.edit().putString("sc_user", Ym.json.encodeToString(u)).apply()
        profile = emptyList()
        _user.value = u
        sync()
        refresh()
    }

    fun disconnect() {
        prefs.edit().remove("sc_user").apply()
        File(dir, "profile.json").delete()
        profile = emptyList()
        _user.value = null
        _error.value = null
        sync()
    }

    fun refresh() {
        val u = _user.value ?: return
        scope.launch {
            try {
                val list: List<Track> = decode(io { likes(u.id.toULong()) })
                if (_user.value?.id != u.id) return@launch // профиль уже сменили
                profile = list
                _error.value = null
                withContext(Dispatchers.IO) { write("profile.json", list) }
                sync()
            } catch (e: Exception) {
                _error.value = e.text()
            }
        }
    }

    fun toggleLike(t: Track) {
        if (own.any { it.id == t.id }) own = own.filter { it.id != t.id }
        else if (profile.any { it.id == t.id }) throw IllegalStateException("Этот лайк стоит в вашем профиле SoundCloud — снять его можно там")
        else own = listOf(t) + own
        val list = own
        scope.launch(Dispatchers.IO) { write("likes.json", list) }
        sync()
    }

    suspend fun search(q: String): List<Track> = decode(io { search(q) })
    suspend fun searchPlaylists(q: String): List<ScPlaylist> = decode(io { searchPlaylists(q) })
    suspend fun related(id: String): List<Track> = decode<List<Track>>(io { related(id) }).filter { it.playable }
    suspend fun resolve(link: String): ScResolved = decode(io { resolve(link) })
    suspend fun playlists(): List<ScPlaylist> = _user.value?.let { u -> decode<List<ScPlaylist>>(io { playlists(u.id.toULong()) }) }.orEmpty()
    suspend fun playlist(id: Long): ScPlaylist = decode(io { playlist(id.toULong()) })
    suspend fun streamUrl(id: String): String = io { streamUrl(id) }
}
