package ru.ruketsu.sonora.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import uniffi.ym_ffi.SonoraStore
import java.io.File

/**
 * Обёртка над sonora-core на устройстве: история прослушиваний, своя волна,
 * свои файлы из выбранных папок. Та же логика, что на ПК.
 */
object Local {
    private lateinit var store: SonoraStore
    private lateinit var coverDir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _folders = MutableStateFlow<List<String>>(emptyList())
    val folders: StateFlow<List<String>> = _folders

    private val _files = MutableStateFlow<List<Track>?>(null)
    /** Свои файлы; null — ещё не сканировали. */
    val files: StateFlow<List<Track>?> = _files

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning

    fun init(context: Context) {
        store = SonoraStore.open(File(context.filesDir, "sonora.db").absolutePath)
        coverDir = File(context.filesDir, "covers")
        _folders.value = runCatching {
            store.setting(FOLDERS)?.let { Ym.json.decodeFromString<List<String>>(it) }
        }.getOrNull().orEmpty()
    }

    // ---------- папки и сканирование ----------

    fun setFolders(list: List<String>) {
        val clean = list.filter { it.isNotBlank() }.distinct().sorted()
        store.setSetting(FOLDERS, Ym.json.encodeToString(clean))
        _folders.value = clean
        rescan()
    }

    fun rescan() {
        if (_scanning.value) return
        _scanning.value = true
        scope.launch {
            try {
                val json = store.scan(Ym.json.encodeToString(_folders.value), coverDir.absolutePath)
                _files.value = Ym.json.decodeFromString<List<LocalTrack>>(json).map { it.toTrack() }
            } catch (_: Exception) {
                if (_files.value == null) _files.value = emptyList()
            } finally {
                _scanning.value = false
            }
        }
    }

    // ---------- история и волна ----------

    @kotlinx.serialization.Serializable
    data class HistoryRow(val key: String = "", val track: String = "", val at: Long = 0, val count: Int = 1)

    fun historyAdd(t: Track) {
        scope.launch { runCatching { store.historyAdd(t.id, Ym.json.encodeToString(Track.serializer(), t)) } }
    }

    /** История: (трек, время в сек, сколько раз подряд), новые сверху. */
    fun history(limit: Int = 200): List<Triple<Track, Long, Int>> = runCatching {
        Ym.json.decodeFromString<List<HistoryRow>>(store.history(limit.toUInt())).mapNotNull { h ->
            runCatching { Triple(Ym.json.decodeFromString(Track.serializer(), h.track), h.at, h.count) }.getOrNull()
        }
    }.getOrDefault(emptyList())

    @kotlinx.serialization.Serializable
    private data class RepeatRow(val track: String = "", val plays: Int = 0)

    /** «Сейчас на повторе»: чаще всего слушали за 30 дней. */
    suspend fun onRepeat(): List<Track> = withContext(Dispatchers.IO) {
        runCatching {
            Ym.json.decodeFromString<List<RepeatRow>>(store.onRepeat(30u, 30u)).mapNotNull { r ->
                runCatching { Ym.json.decodeFromString(Track.serializer(), r.track) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    fun historyClear() {
        runCatching { store.historyClear() }
    }

    fun recordPlay(key: String, playedMs: Long, durationMs: Long) {
        scope.launch {
            runCatching { store.recordPlay(key, playedMs.toULong(), durationMs.toULong()) }
            ru.ruketsu.sonora.ui.Prefs.checkHats()
        }
    }

    /** Для наград питомца: секунд всего и ночей подряд. */
    suspend fun listened(): Pair<Long, Int>? = withContext(Dispatchers.IO) {
        runCatching { Ym.json.decodeFromString<List<Long>>(store.listened()).let { it[0] to it[1].toInt() } }.getOrNull()
    }

    suspend fun waveNext(pool: List<Candidate>, seed: String?, session: List<String>, count: Int): List<String> =
        withContext(Dispatchers.IO) {
            val json = store.waveNext(Ym.json.encodeToString(pool), seed, Ym.json.encodeToString(session), count.toUInt())
            Ym.json.decodeFromString<List<String>>(json)
        }

    /** Пока есть сеть — собирает граф похожести для треков Яндекса (не больше `limit` за раз). */
    suspend fun similarBackfill(ids: List<String>, limit: Int) = withContext(Dispatchers.IO) {
        val missing = runCatching {
            Ym.json.decodeFromString<List<String>>(store.missingSimilar(Ym.json.encodeToString(ids)))
        }.getOrDefault(emptyList())
        for (id in missing.take(limit)) {
            val similar = try {
                Ym.similarTracks(id).map { it.id }
            } catch (e: Exception) {
                if (e is java.io.IOException || e.text().contains("сети")) break else emptyList()
            }
            runCatching { store.setSimilar(id, Ym.json.encodeToString(similar)) }
        }
    }

    // ---------- этап 2 ----------

    suspend fun smartApply(items: List<SmartItem>, rules: Rules): List<String> = withContext(Dispatchers.IO) {
        Ym.json.decodeFromString(store.smartApply(Ym.json.encodeToString(items), Ym.json.encodeToString(rules)))
    }

    /** [«Давно не слушал», «Ещё не слушал»]. */
    fun presets(): List<Rules> = Ym.json.decodeFromString(store.smartPresets())

    suspend fun stats(items: List<SmartItem>): Summary = withContext(Dispatchers.IO) {
        Ym.json.decodeFromString(store.listenStats(Ym.json.encodeToString(items)))
    }

    fun exportText(format: String, items: List<ExportItem>): String = store.exportText(format, Ym.json.encodeToString(items))

    fun importParse(text: String): List<Wanted> = Ym.json.decodeFromString(store.importParse(text))

    fun setting(name: String): String? = runCatching { store.setting(name) }.getOrNull()
    fun setSetting(name: String, value: String) {
        runCatching { store.setSetting(name, value) }
    }

    private const val FOLDERS = "local_folders"
}
