package ru.ruketsu.sonora.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** Плейлист Sonora: треки из любых сервисов и свои файлы вместе. Формат общий с ПК («my_playlists»). */
@Serializable
data class MyList(val id: String = "", val title: String = "", val at: Long = 0, val tracks: List<Track> = emptyList()) {
    /** Источники в постоянном порядке. */
    val sources get() = Source.entries.filter { s -> tracks.any { it.src == s } }
}

enum class Source(val tag: String, val title: String, val color: Long) {
    YANDEX("Я", "Яндекс", 0xFFFFB14A), VK("VK", "VK", 0xFF6EA2FF), SC("SC", "SoundCloud", 0xFFFF7A4D), FILE("файл", "файлы", 0xFF58C793)
}

val Track.src get() = when {
    isLocal -> Source.FILE
    isVk -> Source.VK
    isSc -> Source.SC
    else -> Source.YANDEX
}

object MyLists {
    private const val KEY = "my_playlists"
    private val _lists = MutableStateFlow<List<MyList>>(emptyList())
    val lists: StateFlow<List<MyList>> = _lists
    // Запись по одной, чтобы поздняя не затёрлась ранней.
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    fun init() {
        Local.setting(KEY)?.let { s -> runCatching { _lists.value = Ym.json.decodeFromString(s) } }
    }

    private fun save(l: List<MyList>) {
        _lists.value = l
        io.launch { Local.setSetting(KEY, Ym.json.encodeToString(_lists.value)) }
    }

    private fun patch(id: String, f: (MyList) -> MyList) = save(_lists.value.map { if (it.id == id) f(it).copy(at = System.currentTimeMillis()) else it })

    fun create(title: String, tracks: List<Track> = emptyList()): String {
        val now = System.currentTimeMillis()
        val id = now.toString(36) + (1000..9999).random()
        save(listOf(MyList(id, title.trim().ifEmpty { "Новый плейлист" }, now, tracks)) + _lists.value)
        return id
    }

    fun rename(id: String, title: String) = patch(id) { it.copy(title = title.trim().ifEmpty { it.title }) }
    fun remove(id: String) = save(_lists.value.filter { it.id != id })
    /** Добавить или, если трек уже внутри, убрать. */
    fun toggle(id: String, t: Track) = patch(id) { l -> l.copy(tracks = if (l.tracks.any { it.id == t.id }) l.tracks.filter { it.id != t.id } else l.tracks + t) }
    fun removeAt(id: String, i: Int) = patch(id) { l -> l.copy(tracks = l.tracks.filterIndexed { k, _ -> k != i }) }
    fun move(id: String, from: Int, to: Int) = patch(id) { l ->
        if (to !in l.tracks.indices) l else l.copy(tracks = l.tracks.toMutableList().apply { add(to, removeAt(from)) })
    }
}
