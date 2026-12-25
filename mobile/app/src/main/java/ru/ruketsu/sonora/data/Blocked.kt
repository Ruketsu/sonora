package ru.ruketsu.sonora.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** «Не ставить такое»: треки и исполнители, которых волна обходит. Формат общий с ПК («wave_blocked»). */
object Blocked {
    @Serializable
    data class Item(val id: String = "", val title: String = "", val artist: String = "")

    @Serializable
    data class State(val tracks: List<Item> = emptyList(), val artists: List<String> = emptyList()) {
        val size get() = tracks.size + artists.size
    }

    private const val KEY = "wave_blocked"
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    @Volatile private var ids = emptySet<String>()
    @Volatile private var songs = emptySet<String>()
    @Volatile private var names = emptySet<String>()

    private fun low(s: String) = s.trim().lowercase()
    private val SPLIT = Regex(",|;| & | feat\\.? | ft\\.? ", RegexOption.IGNORE_CASE)

    /** «Артист, Другой feat. Третий» — это и вся строка, и каждый по отдельности. */
    private fun split(n: String) = (listOf(n) + n.split(SPLIT)).map(::low).filter { it.isNotEmpty() }

    fun init() {
        Local.setting(KEY)?.let { s -> runCatching { Ym.json.decodeFromString<State>(s) }.getOrNull()?.let(::apply) }
    }

    private fun apply(s: State) {
        ids = s.tracks.map { it.id }.toSet()
        songs = s.tracks.map { low(it.artist) + "|" + low(it.title) }.toSet()
        names = s.artists.map(::low).toSet()
        _state.value = s
    }

    private fun save(s: State) {
        apply(s)
        Local.setSetting(KEY, Ym.json.encodeToString(s))
    }

    fun has(t: Track) = t.id in ids || (low(t.artists.firstOrNull()?.name.orEmpty()) + "|" + low(t.title)) in songs ||
        t.artists.any { a -> split(a.name).any { it in names } }

    fun add(t: Track) {
        if (t.id !in ids) save(_state.value.let { it.copy(tracks = listOf(Item(t.id, t.title, t.artists.firstOrNull()?.name.orEmpty())) + it.tracks) })
    }

    fun addArtist(name: String) {
        if (name.isNotBlank() && low(name) !in names) save(_state.value.let { it.copy(artists = listOf(name.trim()) + it.artists) })
    }

    fun remove(id: String) = save(_state.value.let { s -> s.copy(tracks = s.tracks.filter { it.id != id }) })
    fun removeArtist(name: String) = save(_state.value.let { s -> s.copy(artists = s.artists.filter { it != name }) })
}
