package ru.ruketsu.sonora.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.encodeToString

/**
 * Автоскачивание НОВЫХ лайков. Режим выбирается в «Мне нравится»: выкл / только Wi‑Fi / всегда.
 * При включении текущие лайки запоминаются как известные — качаются только появившиеся после.
 */
object AutoDownload {
    enum class Mode(val label: String) { Off("Выкл"), Wifi("Только Wi‑Fi"), Always("Всегда") }

    private lateinit var cm: ConnectivityManager
    private val _mode = MutableStateFlow(Mode.Off)
    val mode: StateFlow<Mode> = _mode

    fun init(context: Context) {
        cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        _mode.value = runCatching { Mode.valueOf(Local.setting(MODE) ?: "Off") }.getOrDefault(Mode.Off)
    }

    fun setMode(m: Mode, currentLikedIds: Collection<String>) {
        if (_mode.value == Mode.Off && m != Mode.Off) Local.setSetting(SEEN, Ym.json.encodeToString(currentLikedIds.toList()))
        _mode.value = m
        Local.setSetting(MODE, m.name)
    }

    private fun allowedNow(): Boolean = when (_mode.value) {
        Mode.Off -> false
        Mode.Always -> true
        Mode.Wifi -> cm.getNetworkCapabilities(cm.activeNetwork)?.let {
            it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        } == true
    }

    /** Лайк из приложения. */
    fun onLiked(t: Track) {
        if (allowedNow()) Downloads.download(listOf(t))
    }

    /** Скачивает лайки, появившиеся с прошлой проверки (например, лайкнутые на ПК). */
    suspend fun sync(likedIds: List<String>) {
        if (_mode.value == Mode.Off) return
        val seen = runCatching { Ym.json.decodeFromString<List<String>>(Local.setting(SEEN) ?: "[]") }.getOrDefault(emptyList()).toSet()
        val fresh = likedIds.filter { it !in seen }
        if (fresh.isNotEmpty() && allowedNow()) {
            Downloads.download(runCatching { Ym.tracks(fresh.take(200)) }.getOrDefault(emptyList()))
            Local.setSetting(SEEN, Ym.json.encodeToString(likedIds))
        } else if (fresh.isEmpty()) {
            Local.setSetting(SEEN, Ym.json.encodeToString(likedIds))
        }
        // Если сейчас не Wi‑Fi — «seen» не обновляем, скачаем при следующей проверке.
    }

    private const val MODE = "auto_download_mode"
    private const val SEEN = "auto_download_seen"
}
