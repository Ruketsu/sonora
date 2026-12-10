package ru.ruketsu.sonora.data

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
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

    private lateinit var appContext: Context

    /** Куда кладутся mp3: общая папка Music/Sonora (видна другим плеерам), иначе — внутренняя. */
    private fun musicDir(): File {
        val shared = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Sonora")
        return if ((shared.isDirectory || shared.mkdirs()) && shared.canWrite()) shared else dir
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        // В dir — индекс и обложки; сами mp3 — в musicDir().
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

    private fun safe(id: String) =
        if (id.startsWith("vk:")) "vk" + id.removePrefix("vk:").filter { it.isDigit() || it == '_' || it == '-' }
        else id.substringBefore(':').filter { it.isLetterOrDigit() }

    /** «Исполнитель - Название [id].mp3» — понятно в файловом менеджере и без коллизий. */
    private fun fileName(t: Track, id: String): String {
        val raw = "${t.artistNames} - ${t.title} [$id]"
        val clean = raw.replace(Regex("""[\\/:*?"<>|\n\r\t]"""), "_").trim().take(150)
        return "$clean.mp3"
    }

    /** Ставит треки в очередь (скачанные, уже ждущие и недоступные пропускаются). */
    fun download(tracks: List<Track>) {
        for (t in tracks) {
            if (!t.playable || _done.value.containsKey(t.id)) continue
            val s = _pending.value[t.id]
            if (s == DlStatus.Queued || s == DlStatus.Loading) continue
            _pending.update { it + (t.id to DlStatus.Queued) }
            jobs[t.id] = scope.launch {
                limit.withPermit {
                    if (_pending.value[t.id] != DlStatus.Queued) return@withPermit // отменено
                    _pending.update { it + (t.id to DlStatus.Loading) }
                    try {
                        val d = fetch(t)
                        if (cancelled.remove(t.id)) {
                            // Отменили, пока качалось: файл не нужен.
                            File(d.file).delete()
                            d.cover?.let { File(it).delete() }
                            return@withPermit
                        }
                        synchronized(this@Downloads) {
                            _done.update { it + (t.id to d) }
                            save()
                        }
                        _pending.update { it - t.id }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        cancelled.remove(t.id)
                        throw e
                    } catch (e: Exception) {
                        if (cancelled.remove(t.id)) return@withPermit
                        _pending.update { it + (t.id to DlStatus.Error) }
                        _lastError.value = e.text()
                    }
                }
                jobs.remove(t.id)
            }
        }
    }

    private suspend fun fetch(t: Track): Downloaded {
        val name = safe(t.id)
        if (t.isVk) return fetchVk(t, name)
        val file = File(musicDir(), fileName(t, name))
        val size = Ym.client.downloadTrack(t.id, file.absolutePath).toLong()
        // Сообщаем системе о новом файле, чтобы его увидели другие плееры.
        MediaScannerConnection.scanFile(appContext, arrayOf(file.absolutePath), null, null)
        // Похожие — сразу, для офлайн-волны по скачанному.
        runCatching { Local.similarBackfill(listOf(t.id), 1) }

        var cover: String? = null
        t.coverUrl(400)?.let { url ->
            val dest = File(dir, "covers/$name.jpg")
            if (runCatching { Ym.client.downloadUrl(url, dest.absolutePath) }.isSuccess) cover = dest.absolutePath
        }
        val lyrics = runCatching { Ym.lyrics(t.id) }.getOrNull()
        return Downloaded(t, file.absolutePath, cover, size, System.currentTimeMillis() / 1000, lyrics)
    }

    /** VK: поток → mp3/aac через Rust, обложка по прямой ссылке. */
    private suspend fun fetchVk(t: Track, name: String): Downloaded {
        val base = File(musicDir(), fileName(t, name).removeSuffix(".mp3"))
        val path = Vk.fetchTo(t, base)
        MediaScannerConnection.scanFile(appContext, arrayOf(path), null, null)
        var cover: String? = null
        t.coverUrl(400)?.let { url ->
            val dest = File(dir, "covers/$name.jpg")
            if (runCatching { Ym.client.downloadUrl(url, dest.absolutePath) }.isSuccess) cover = dest.absolutePath
        }
        return Downloaded(t, path, cover, File(path).length(), System.currentTimeMillis() / 1000, null)
    }

    private val jobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    private val cancelled = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    /** Прервать скачивание треков: ждущие убираем сразу, начатые останавливаем и удаляем недокачанное. */
    fun cancel(ids: Collection<String>) {
        for (id in ids) {
            val s = _pending.value[id] ?: continue
            if (s == DlStatus.Loading) {
                cancelled.add(id)
                jobs.remove(id)?.cancel()
            }
            if (s == DlStatus.Queued || s == DlStatus.Loading) _pending.update { it - id }
        }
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
