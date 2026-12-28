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
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.encodeToString
import java.io.File

enum class DlStatus { Queued, Loading, Error }

/**
 * Офлайн-загрузки. Трек — файлом в «Музыке» или только внутри приложения (выбирает пользователь);
 * обложки, тексты и индекс index.json — в filesDir/downloads.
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
    data class Opts(val folder: String? = null, val pattern: String = "artistTitle", val byArtist: Boolean = false, val tags: Boolean = true, val inApp: Boolean = false)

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

    /** Хранилище внутри приложения. */
    private val inner get() = File(dir, "files")

    /** Куда класть: выбранная папка, затем Music/Sonora, на крайний случай — память приложения. */
    private fun places(inApp: Boolean) = if (inApp) listOf(inner) else listOf(folder, defaultFolder, inner).distinct()

    private fun placeOf(f: File, inApp: Boolean) = if (!f.startsWith(dir)) Place.Device else if (inApp) Place.App else Place.Stuck

    /** Плашка после скачивания: куда сохранилось. */
    data class Notice(val title: String, val text: String, val show: File? = null, val fix: Boolean = false)

    private val _notice = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = _notice

    fun clearNotice() { _notice.value = null }

    /** «Музыка / Sonora / трек.mp3» вместо полного пути. */
    fun pretty(f: File) = f.path.replace("/storage/emulated/0/", "").replace("/", " / ")

    /** Скачанное с тех пор, как очередь была пуста, — для одной общей плашки. */
    private val batch = mutableListOf<Downloaded>()

    private fun announce() {
        val got = synchronized(batch) {
            if (_pending.value.values.any { it == DlStatus.Queued || it == DlStatus.Loading }) return
            batch.toList().also { batch.clear() }
        }
        if (got.isEmpty()) return
        val one = got.singleOrNull()
        val stuck = got.count { it.place == Place.Stuck }
        val files = got.filter { it.place == Place.Device }
        _notice.value = when {
            stuck > 0 -> Notice("Не удалось записать в папку", (if (one != null) "Трек остался" else "Треки ($stuck) остались") + " внутри Sonora. Выберите папку в настройках загрузок.", fix = true)
            files.isEmpty() -> Notice(if (one != null) "Скачано в приложение" else "Скачано в приложение: ${got.size} тр.", one?.track?.title ?: "Отдельных файлов на телефоне нет")
            one != null -> Notice("Сохранено на телефон", pretty(File(one.file)), File(one.file))
            else -> Notice("Сохранено на телефон: ${files.size} тр.", pretty(folder), File(files.last().file))
        }
    }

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
    private fun finish(t: Track, tmp: File, cover: String?, inApp: Boolean): File {
        if (_opts.value.tags) tag(t, tmp, cover)
        var last: Exception? = null
        for (root in places(inApp)) {
            val to = target(root, t, tmp.extension)
            try {
                to.parentFile?.mkdirs()
                tmp.copyTo(to)
                tmp.delete()
                if (!to.startsWith(dir)) scan(to)
                return to
            } catch (e: Exception) {
                if (to.length() < tmp.length()) to.delete() // место кончилось на середине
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
        f.parentFile?.takeIf { it != folder && it != defaultFolder && it != inner && (it.parentFile == folder || it.parentFile == defaultFolder || it.parentFile == inner) }?.delete()
    }

    /** Приводит уже скачанное к нынешним настройкам: место, имена, теги. Возвращает (сделано, не вышло). */
    suspend fun rearrange(): Pair<Int, Int> = relocate(_done.value.values.toList(), _opts.value.inApp, _opts.value.tags)

    /** Выносит в папку с музыкой треки, застрявшие внутри приложения. */
    fun unstick() {
        scope.launch {
            val stuck = _done.value.values.filter { it.place == Place.Stuck }
            if (stuck.isEmpty()) return@launch
            val (ok, _) = relocate(stuck, inApp = false, tags = false)
            if (ok > 0) _notice.value = Notice("Вынес из приложения в папку: $ok тр.", pretty(folder), stuck.firstNotNullOfOrNull { s -> _done.value[s.track.id]?.takeIf { it.place == Place.Device }?.let { File(it.file) } })
        }
    }

    /** «Сохранить файлом»: трек из приложения становится обычным файлом, без второй копии. */
    fun saveAsFile(id: String) {
        val d = _done.value[id] ?: return
        scope.launch {
            val (ok, _) = relocate(listOf(d), inApp = false, tags = false)
            val f = _done.value[id]?.let { File(it.file) }
            _notice.value = if (ok > 0 && f != null) Notice("Сохранено на телефон", pretty(f), f)
            else Notice("Не удалось записать в папку", "Трек остался внутри Sonora. Выберите папку в настройках загрузок.", fix = true)
        }
    }

    private val moving = kotlinx.coroutines.sync.Mutex()

    private suspend fun relocate(list: List<Downloaded>, inApp: Boolean, tags: Boolean): Pair<Int, Int> = kotlinx.coroutines.withContext(Dispatchers.IO) { moving.withLock {
        var ok = 0
        var bad = 0
        for (id in list.map { it.track.id }) {
            val d = _done.value[id] ?: continue
            val from = File(d.file)
            if (!from.exists()) continue
            if (tags) tag(d.track, from, d.cover)
            val to = target(if (inApp) inner else folder, d.track, from.extension, from)
            if (to != from) {
                val moved = runCatching {
                    to.parentFile?.mkdirs()
                    if (!from.renameTo(to)) {
                        from.copyTo(to)
                        from.delete()
                    }
                }.onFailure { if (from.exists() && to.length() < from.length()) to.delete() }.isSuccess
                if (!moved) { bad++; continue }
                dropEmpty(from)
            }
            ok++
            scan(from, to)
            synchronized(this@Downloads) {
                if (_done.value.containsKey(d.track.id)) _done.update { it + (d.track.id to d.copy(file = to.absolutePath, size = to.length(), place = if (inApp) Place.App else Place.Device)) }
            }
        }
        if (ok > 0) synchronized(this@Downloads) { save() }
        ok to bad
    } }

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
        // Старые записи без пометки, но с файлом внутри приложения — застрявшие.
        _done.value = list.filter { File(it.file).exists() }
            .map { if (it.place == Place.Device && File(it.file).startsWith(dir)) it.copy(place = Place.Stuck) else it }
            .associateBy { it.track.id }
        unstick()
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

    /** Ставит треки в очередь (скачанные, уже ждущие и недоступные пропускаются). `inApp`: null — как в настройках. */
    fun download(tracks: List<Track>, inApp: Boolean? = null) {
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
                        val d = fetch(t, inApp ?: _opts.value.inApp)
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
                        synchronized(batch) { batch.add(d) }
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
                announce()
            }
        }
    }

    private suspend fun fetch(t: Track, inApp: Boolean): Downloaded {
        val name = safe(t.id)
        if (t.isVk) return fetchVk(t, name, inApp)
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
        val file = finish(t, tmp, cover, inApp)
        return Downloaded(t, file.absolutePath, cover, file.length(), System.currentTimeMillis() / 1000, lyrics, placeOf(file, inApp))
    }

    /** VK: поток → mp3/aac через Rust, обложка по прямой ссылке. */
    private suspend fun fetchVk(t: Track, name: String, inApp: Boolean): Downloaded {
        val tmp = File(Vk.fetchTo(t, File(dir, "$name.part.0")))
        var cover: String? = null
        t.coverUrl(400)?.let { url ->
            val dest = File(dir, "covers/$name.jpg")
            if (runCatching { Ym.client.downloadUrl(url, dest.absolutePath) }.isSuccess) cover = dest.absolutePath
        }
        val file = finish(t, tmp, cover, inApp)
        return Downloaded(t, file.absolutePath, cover, file.length(), System.currentTimeMillis() / 1000, null, placeOf(file, inApp))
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
        announce()
    }

    fun cancelQueued() {
        _pending.update { m -> m.filterValues { it != DlStatus.Queued } }
        announce()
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
