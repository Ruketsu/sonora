package ru.ruketsu.sonora.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.encodeToString
import java.io.File

enum class DlStatus { Queued, Loading, Error }

/**
 * Офлайн-загрузки: mp3 + обложка + текст в filesDir/downloads, индекс — index.json.
 * Само скачивание выполняет Rust-ядро (то же, что на ПК). Параллельно — до 3 треков.
 */
object Downloads {
    private lateinit var dir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val limit = Semaphore(3)

    private val _done = MutableStateFlow<Map<String, Downloaded>>(emptyMap())
    val done: StateFlow<Map<String, Downloaded>> = _done

    private val _pending = MutableStateFlow<Map<String, DlStatus>>(emptyMap())
    val pending: StateFlow<Map<String, DlStatus>> = _pending

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError

    fun init(context: Context) {
        dir = File(context.filesDir, "downloads").apply { mkdirs() }
        val index = File(dir, "index.json")
        val list: List<Downloaded> = runCatching {
            Ym.json.decodeFromString<List<Downloaded>>(index.readText())
        }.getOrDefault(emptyList())
        _done.value = list.filter { File(it.file).exists() }.associateBy { it.track.id }
    }

    fun get(id: String): Downloaded? = _done.value[id]

    private fun save() {
        val list = _done.value.values.sortedByDescending { it.added }
        val tmp = File(dir, "index.json.tmp")
        tmp.writeText(Ym.json.encodeToString(list))
        tmp.renameTo(File(dir, "index.json"))
    }

    private fun safe(id: String) = id.substringBefore(':').filter { it.isLetterOrDigit() }

    /** Ставит треки в очередь (скачанные, уже ждущие и недоступные пропускаются). */
    fun download(tracks: List<Track>) {
        for (t in tracks) {
            if (!t.playable || _done.value.containsKey(t.id)) continue
            val s = _pending.value[t.id]
            if (s == DlStatus.Queued || s == DlStatus.Loading) continue
            _pending.update { it + (t.id to DlStatus.Queued) }
            scope.launch {
                limit.withPermit {
                    if (_pending.value[t.id] != DlStatus.Queued) return@withPermit // отменено
                    _pending.update { it + (t.id to DlStatus.Loading) }
                    try {
                        val d = fetch(t)
                        synchronized(this@Downloads) {
                            _done.update { it + (t.id to d) }
                            save()
                        }
                        _pending.update { it - t.id }
                    } catch (e: Exception) {
                        _pending.update { it + (t.id to DlStatus.Error) }
                        _lastError.value = e.text()
                    }
                }
            }
        }
    }

    private suspend fun fetch(t: Track): Downloaded {
        val name = safe(t.id)
        val file = File(dir, "$name.mp3")
        val size = Ym.client.downloadTrack(t.id, file.absolutePath).toLong()

        var cover: String? = null
        t.coverUrl(400)?.let { url ->
            val dest = File(dir, "covers/$name.jpg")
            if (runCatching { Ym.client.downloadUrl(url, dest.absolutePath) }.isSuccess) cover = dest.absolutePath
        }
        val lyrics = runCatching { Ym.lyrics(t.id) }.getOrNull()
        return Downloaded(t, file.absolutePath, cover, size, System.currentTimeMillis() / 1000, lyrics)
    }

    fun cancelQueued() {
        _pending.update { m -> m.filterValues { it != DlStatus.Queued } }
    }

    fun remove(id: String) {
        val d = _done.value[id] ?: return
        File(d.file).delete()
        d.cover?.let { File(it).delete() }
        synchronized(this) {
            _done.update { it - id }
            save()
        }
    }

    fun removeAll() {
        cancelQueued()
        _done.value.values.forEach { d ->
            File(d.file).delete()
            d.cover?.let { File(it).delete() }
        }
        synchronized(this) {
            _done.value = emptyMap()
            save()
        }
        _pending.value = emptyMap()
    }

    fun clearError() {
        _lastError.value = null
    }
}
