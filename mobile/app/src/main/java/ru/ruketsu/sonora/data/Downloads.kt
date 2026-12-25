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

    /** Как сохранять файлы: папка (null — Music/Sonora), вид имени, папки по исполнителям, теги внутри файла. */
    @kotlinx.serialization.Serializable
    data class Opts(val folder: String? = null, val pattern: String = "artistTitle", val byArtist: Boolean = false, val tags: Boolean = true)

    private val _opts = MutableStateFlow(Opts())
    val opts: StateFlow<Opts> = _opts

    fun setOpts(o: Opts) {
        _opts.value = o
        Local.setSetting("dl_opts", Ym.json.encodeToString(o))
    }

    val defaultFolder: File get() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Sonora")
    val folder: File get() = _opts.value.folder?.let(::File) ?: defaultFolder

    /** Можно ли создавать музыку в этой папке. Android 11+ пускает не во все. */
    fun canSaveTo(path: String): Boolean = runCatching {
        val d = File(path).apply { mkdirs() }
        val f = File(d, "sonora-test-${System.currentTimeMillis()}.mp3")
        f.writeBytes(byteArrayOf(0))
        f.delete()
    }.getOrDefault(false)

    /** Куда класть: выбранная папка, затем Music/Sonora, на крайний случай — память приложения. */
    private fun places() = listOf(folder, defaultFolder, dir).distinct()

    /** Свободное имя для трека. Чужой файл с таким же именем не затираем — добавляем id. */
    private fun target(root: File, t: Track, ext: String, own: File? = null): File {
        val o = _opts.value
        val title = t.title + (t.version?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
        val base = uniffi.ym_ffi.fileBaseName(t.artistNames, title, o.pattern, o.byArtist)
        val f = File(root, "$base.$ext")
        return if (f == own || !f.exists()) f else File(root, "$base [${safe(t.id)}].$ext")
    }

    private fun tag(t: Track, f: File, cover: String?) {
        // Теги — удобство: если формат их не принял, трек всё равно сохраняем.
        runCatching { uniffi.ym_ffi.writeFileTags(f.absolutePath, t.title, t.artistNames, t.albums.firstOrNull()?.title, t.albums.firstOrNull()?.year?.toUInt(), cover) }
    }

    /** Теги и перенос готового файла из памяти приложения в папку музыки. */
    private fun finish(t: Track, tmp: File, cover: String?): File {
        if (_opts.value.tags) tag(t, tmp, cover)
        var last: Exception? = null
        for (root in places()) {
            val to = target(root, t, tmp.extension)
            try {
                to.parentFile?.mkdirs()
                tmp.copyTo(to)
                tmp.delete()
                scan(to)
                return to
            } catch (e: Exception) {
                last = e
            }
        }
        tmp.delete()
        throw last ?: java.io.IOException("Не удалось сохранить файл")
    }

    /** Сообщаем системе о файлах, чтобы их увидели другие плееры. */
    private fun scan(vararg f: File) = MediaScannerConnection.scanFile(appContext, f.map { it.absolutePath }.toTypedArray(), null, null)

    /** Опустевшую папку исполнителя убираем; непустую система не удалит. */
    private fun dropEmpty(f: File) {
        f.parentFile?.takeIf { it.parentFile == folder || it.parentFile == defaultFolder }?.delete()
    }

    /** Приводит уже скачанное к нынешним настройкам: папка, имена, теги. Возвращает (сделано, не вышло). */
    suspend fun rearrange(): Pair<Int, Int> = kotlinx.coroutines.withContext(Dispatchers.IO) {
        var ok = 0
        var bad = 0
        for (d in _done.value.values.toList()) {
            val from = File(d.file)
            if (!from.exists()) continue
            if (_opts.value.tags) tag(d.track, from, d.cover)
            val to = target(folder, d.track, from.extension, from)
            if (to != from) {
                val moved = runCatching {
                    to.parentFile?.mkdirs()
                    if (!from.renameTo(to)) {
                        from.copyTo(to)
                        from.delete()
                    }
                }.isSuccess
                if (!moved) { bad++; continue }
                dropEmpty(from)
            }
            ok++
            scan(from, to)
            synchronized(this@Downloads) {
                if (_done.value.containsKey(d.track.id)) _done.update { it + (d.track.id to d.copy(file = to.absolutePath, size = to.length())) }
            }
        }
        synchronized(this@Downloads) { save() }
        ok to bad
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        // В dir — индекс и обложки; сами mp3 — в musicDir().
        dir = File(context.filesDir, "downloads").apply { mkdirs() }
        _opts.value = runCatching { Ym.json.decodeFromString<Opts>(Local.setting("dl_opts") ?: "{}") }.getOrDefault(Opts())
        dir.listFiles()?.filter { ".part." in it.name }?.forEach { it.delete() } // недокачанное с прошлого раза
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

    /** Ставит треки в очередь (скачанные, уже ждущие и недоступные пропускаются). */
    fun download(tracks: List<Track>) {
        for (t in tracks) {
            if (!t.canDownload || _done.value.containsKey(t.id)) continue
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
        val tmp = File(dir, "$name.part.mp3")
        Ym.client.downloadTrack(t.id, tmp.absolutePath)
        // Похожие — сразу, для офлайн-волны по скачанному.
        runCatching { Local.similarBackfill(listOf(t.id), 1) }

        var cover: String? = null
        t.coverUrl(400)?.let { url ->
            val dest = File(dir, "covers/$name.jpg")
            if (runCatching { Ym.client.downloadUrl(url, dest.absolutePath) }.isSuccess) cover = dest.absolutePath
        }
        val lyrics = runCatching { Ym.lyrics(t.id) }.getOrNull()
        val file = finish(t, tmp, cover)
        return Downloaded(t, file.absolutePath, cover, file.length(), System.currentTimeMillis() / 1000, lyrics)
    }

    /** VK: поток → mp3/aac через Rust, обложка по прямой ссылке. */
    private suspend fun fetchVk(t: Track, name: String): Downloaded {
        val tmp = File(Vk.fetchTo(t, File(dir, "$name.part.0")))
        var cover: String? = null
        t.coverUrl(400)?.let { url ->
            val dest = File(dir, "covers/$name.jpg")
            if (runCatching { Ym.client.downloadUrl(url, dest.absolutePath) }.isSuccess) cover = dest.absolutePath
        }
        val file = finish(t, tmp, cover)
        return Downloaded(t, file.absolutePath, cover, file.length(), System.currentTimeMillis() / 1000, null)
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
        dropEmpty(File(d.file))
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
            dropEmpty(File(d.file))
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
