package ru.ruketsu.sonora.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import kotlinx.coroutines.flow.combine
import ru.ruketsu.sonora.data.Vk
import ru.ruketsu.sonora.data.isVk
import ru.ruketsu.sonora.data.isSc
import ru.ruketsu.sonora.data.isSp
import ru.ruketsu.sonora.data.isYa
import ru.ruketsu.sonora.data.Sp
import ru.ruketsu.sonora.data.SpMsg
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource
import ru.ruketsu.sonora.data.Sc
import ru.ruketsu.sonora.data.ScProxy
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import ru.ruketsu.sonora.data.AutoDownload
import ru.ruketsu.sonora.data.Candidate
import ru.ruketsu.sonora.data.Downloads
import kotlinx.coroutines.flow.first
import ru.ruketsu.sonora.data.Blocked
import ru.ruketsu.sonora.data.Local
import ru.ruketsu.sonora.data.Net
import kotlin.math.abs
import ru.ruketsu.sonora.data.isLocal
import ru.ruketsu.sonora.data.Source
import ru.ruketsu.sonora.data.src
import ru.ruketsu.sonora.data.Track
import ru.ruketsu.sonora.data.Ym
import ru.ruketsu.sonora.data.artistNames
import ru.ruketsu.sonora.data.coverUrl
import ru.ruketsu.sonora.data.key
import ru.ruketsu.sonora.data.playable
import ru.ruketsu.sonora.data.text
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

data class WaveSource(val station: String, val batchId: String, val title: String)

sealed interface Sleep {
    data class At(val endsAt: Long, val minutes: Int) : Sleep
    data object EndOfTrack : Sleep
}

/**
 * Единый плеер приложения. UI работает с ним напрямую (один процесс),
 * а PlaybackService публикует этот же ExoPlayer через MediaSession —
 * отсюда уведомление, экран блокировки, гарнитура и Bluetooth.
 */
@OptIn(UnstableApi::class)
object PlayerHub {
    lateinit var player: ExoPlayer
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val tracks = ConcurrentHashMap<String, Track>()

    private val _queue = MutableStateFlow<List<Track>>(emptyList())
    val queue: StateFlow<List<Track>> = _queue
    private val _index = MutableStateFlow(-1)
    val index: StateFlow<Int> = _index
    private val _current = MutableStateFlow<Track?>(null)
    val current: StateFlow<Track?> = _current
    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing
    private val _buffering = MutableStateFlow(false)
    val buffering: StateFlow<Boolean> = _buffering
    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position
    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> = _duration
    private val _wave = MutableStateFlow<WaveSource?>(null)
    val wave: StateFlow<WaveSource?> = _wave
    private val _liked = MutableStateFlow<Set<String>>(emptySet())
    /** Лайки Яндекса и VK вместе (id VK начинаются с «vk:» и не пересекаются). */
    val liked: StateFlow<Set<String>> get() = combinedLiked
    private val combinedLiked = MutableStateFlow<Set<String>>(emptySet())
    private val _sleep = MutableStateFlow<Sleep?>(null)
    val sleep: StateFlow<Sleep?> = _sleep
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _shuffle = MutableStateFlow(false)
    val shuffle: StateFlow<Boolean> = _shuffle
    private val _repeat = MutableStateFlow(Player.REPEAT_MODE_OFF)
    val repeat: StateFlow<Int> = _repeat
    /** Своя волна (по локальным/лайкам) — её название; null — не играет. */
    private val _own = MutableStateFlow<String?>(null)
    val own: StateFlow<String?> = _own

    /** Подписанные ссылки на mp3 живут недолго — кэшируем на 10 минут. */
    private val urlCache = ConcurrentHashMap<String, Pair<String, Long>>()
    private var lastStarted: Track? = null

    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        // Встроенный загрузчик Android не входит на HTTP-прокси с паролем, поэтому при своём прокси берём OkHttp.
        val plainHttp = DefaultHttpDataSource.Factory()
        val proxyHttp by lazy { OkHttpDataSource.Factory(ScProxy.http) }
        val upstream = DefaultDataSource.Factory(context) { if (ScProxy.on) proxyHttp.createDataSource() else plainHttp.createDataSource() }
        val resolving = ResolvingDataSource.Factory(upstream) { spec ->
            if (spec.uri.scheme != "ym") {
                // Сегменты потока VK отдаёт только «своему» клиенту.
                val host = spec.uri.host.orEmpty()
                return@Factory if (VK_CDN.any { it in host }) spec.withAdditionalHeaders(mapOf("User-Agent" to Vk.userAgent)) else spec
            }
            val id = spec.uri.lastPathSegment ?: throw IOException("нет id трека")
            val uri = resolve(id)
            if (VK_CDN.any { it in uri.host.orEmpty() }) spec.withUri(uri).withAdditionalHeaders(mapOf("User-Agent" to Vk.userAgent)) else spec.withUri(uri)
        }
        val renderers = object : androidx.media3.exoplayer.DefaultRenderersFactory(context) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean) =
                androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(Loudness)).build()
        }
        player = ExoPlayer.Builder(context, renderers)
            // Больше повторов загрузки: при гашении экрана телефон часто переключает
            // Wi-Fi ↔ мобильную сеть, и соединение рвётся на несколько секунд.
            .setMediaSourceFactory(Sources(DefaultMediaSourceFactory(resolving).setLoadErrorHandlingPolicy(LoadPolicy)))
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        // Когда текущий трек набрал запас, заранее берём ссылку и начало следующего: «Дальше» без ожидания.
        player.preloadConfiguration = ExoPlayer.PreloadConfiguration(15_000_000L)
        player.addListener(listener)
        AudioFx.attach(player.audioSessionId)
        scope.launch { Net.online.collect { if (it) goBack() else goOffline() } }
        scope.launch { combine(_liked, Vk.liked, Sc.liked, Sp.liked) { a, b, c, d -> a + b + c + d }.collect { combinedLiked.value = it } }
        scope.launch {
            var tick = 0
            while (isActive) {
                if (player.isPlaying) {
                    // Spotify ещё не заиграл — на экране ноль; саму дорожку отматываем редко, чтобы не мигала загрузка.
                    val hold = sp?.began == false
                    if (hold && player.currentPosition > 20_000) spSeek(0)
                    if (tick % 5 == 0) _position.value = if (hold) 0 else player.currentPosition
                    listening?.let { if (player.currentPosition > it.maxMs) it.maxMs = player.currentPosition }
                    // Плавный переход: громкость по позиции (таймер сна управляет ею сам).
                    if (_sleep.value == null && sp == null) {
                        val v = AudioFx.crossfadeVolume(player.currentPosition, player.duration.coerceAtLeast(0))
                        if (abs(player.volume - v) > 0.01f) player.volume = v
                    }
                }
                tick++
                delay(100)
            }
        }
    }

    // ---------- звук Spotify ----------

    /**
     * Трек Spotify звучит в его собственной странице, а здесь рядом идёт беззвучная дорожка той же
     * длины: так очередь, история, уведомление, гарнитура и таймер сна работают как обычно.
     */
    private const val SP = "sonora-sp"
    /** Запас в конце: трек заканчивает сам Spotify, а не наша дорожка. */
    private const val SP_TAIL = 6_000L
    private val attrs = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()

    private class Sources(private val base: DefaultMediaSourceFactory) : MediaSource.Factory by base {
        override fun createMediaSource(item: MediaItem): MediaSource {
            val uri = item.localConfiguration?.uri
            if (uri?.scheme != SP) return base.createMediaSource(item)
            val ms = (uri.getQueryParameter("ms")?.toLongOrNull()?.takeIf { it > 0 } ?: 600_000L) + SP_TAIL
            val silence = SilenceMediaSource.Factory().setDurationUs(ms * 1000).createMediaSource().apply { updateMediaItem(item) }
            return object : WrappingMediaSource(silence) {
                // Замена из другого сервиса — другой адрес: дорожку надо пересоздать.
                override fun canUpdateMediaItem(mediaItem: MediaItem) = mediaItem.localConfiguration?.uri == uri
            }
        }
    }

    private class SpNow(val id: String) { var started = false; var began = false }
    private var sp: SpNow? = null
    /** Когда сами дали команду: сразу после неё состояние Spotify ещё старое. */
    private var spAt = 0L
    private var spOwnSeek = -1L
    /** Spotify не смог включить — ищем в других сервисах. */
    private val spFailed = ConcurrentHashMap.newKeySet<String>()
    /** Два отказа подряд — дело не в треке: 10 минут Spotify не ждём. */
    private var spMisses = 0
    private var spDownUntil = 0L
    private val spDown get() = System.currentTimeMillis() < spDownUntil
    /** Такой же трек в другом сервисе — от него ведём волну. */
    private val spTwin = ConcurrentHashMap<String, Track>()
    private val _ad = MutableStateFlow(false)
    /** Идёт реклама бесплатного Spotify. */
    val ad: StateFlow<Boolean> = _ad

    private fun viaSp(t: Track) = t.isSp && t.playable && Sp.sounds && !spDown && subs[t.id] == null && t.id !in spFailed

    fun resetSpSubs() {
        spFailed.clear()
        spMisses = 0
        spDownUntil = 0
        subs.keys.removeAll { it.startsWith("sp:") }
        noSub.removeAll { it.startsWith("sp:") }
        _subName.value = _subName.value.filterKeys { !it.startsWith("sp:") }
    }

    private fun spSend(method: String, ms: Long? = null) {
        spAt = System.currentTimeMillis()
        Sp.send(method, buildJsonObject { if (ms != null) put("ms", ms) })
    }

    private fun spSeek(ms: Long) {
        spOwnSeek = ms
        player.seekTo(ms)
    }

    /** Сменился трек: включаем Spotify или останавливаем его. */
    private fun spOnTrack(item: MediaItem?) {
        val now = item?.takeIf { it.localConfiguration?.uri?.scheme == SP }
        _ad.value = false
        if (now == null) {
            if (sp == null) return
            sp = null
            spSend("stop")
            player.setAudioAttributes(attrs, true)
            return
        }
        // Аудиофокус держит сама страница Spotify: иначе она и плеер ставили бы друг друга на паузу.
        if (sp == null) player.setAudioAttributes(attrs, false)
        else if (!player.playWhenReady) spSend("stop")
        sp = SpNow(now.mediaId)
        if (player.playWhenReady) spStart()
    }

    private fun spStart() {
        val s = sp ?: return
        s.started = true
        s.began = false
        // Трек встал в очередь, когда Spotify ещё работал.
        if (spDown) return spFail(s, "Spotify не отвечает", count = false)
        spAt = System.currentTimeMillis()
        _buffering.value = true
        val from = player.currentPosition.takeIf { it > 1500 } ?: 0
        val volume = if (_sleep.value == null) 1f else player.volume
        scope.launch {
            try {
                Sp.call("play", buildJsonObject { put("id", s.id.removePrefix("sp:")); put("ms", from); put("volume", volume) }, 180_000)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (sp === s) spFail(s, e.text())
            }
        }
    }

    /** Spotify не справился — тот же трек из другого сервиса, а если его нет — дальше по очереди. */
    private fun spFail(s: SpNow, text: String, count: Boolean = true) {
        spFailed += s.id
        if (count && ++spMisses >= 2) {
            spMisses = 0
            spDownUntil = System.currentTimeMillis() + 600_000
        }
        _ad.value = false
        scope.launch {
            if (Net.online.value && trySub(s.id)) return@launch
            if (sp !== s) return@launch
            _buffering.value = false
            _error.value = text
            if (player.hasNextMediaItem()) {
                delay(1500)
                if (sp === s) player.seekToNextMediaItem()
            } else player.pause()
        }
    }

    /** События страницы Spotify. */
    fun onSp(m: SpMsg) {
        val s = sp ?: return
        if (m.id != null && m.id.content != s.id.removePrefix("sp:")) return
        when (m.t) {
            "error" -> spFail(s, m.text ?: "Ошибка Spotify")
            // Дорожка доигрывает последний миг сама: переход, повтор и таймер «до конца трека» — как у всех.
            "ended" -> if (s.began) spSeek((player.duration - 40).coerceAtLeast(0))
            "state" -> {
                _ad.value = m.ad
                if (m.ad) _buffering.value = false
                if (!s.began) {
                    if (!m.began) return
                    s.began = true
                    spMisses = 0
                    _buffering.value = false
                    listening?.maxMs = 0
                    spSeek(m.ms)
                    if (!player.playWhenReady) spSend("pause")
                    return
                }
                if (System.currentTimeMillis() - spAt < 1500 || m.buffering) return
                // Паузу могли поставить звонок, другое приложение или сам Spotify с другого устройства.
                if (m.paused == player.playWhenReady) {
                    spQuiet = true
                    if (m.paused) player.pause() else player.play()
                    spQuiet = false
                }
                if (!m.paused && abs(m.ms - player.currentPosition) > 1500) spSeek(m.ms)
            }
        }
    }
    private var spQuiet = false

    // ---------- история прослушиваний (для своей волны) ----------

    private class Listening(val key: String, val durationMs: Long, var maxMs: Long = 0)
    private var listening: Listening? = null

    /** Закрывает прослушивание текущего трека и пишет его в историю. */
    private fun finishListening(completed: Boolean) {
        val l = listening ?: return
        listening = null
        val played = if (completed) l.durationMs else l.maxMs
        if (played < 1000 && !completed) return
        Local.recordPlay(l.key, played, l.durationMs)
    }

    private fun startListening(t: Track?) {
        listening = t?.let { Listening(it.id, it.durationMs ?: player.duration.coerceAtLeast(0)) }
    }

    /** Адреса, с которых VK раздаёт музыку. */
    private val VK_CDN = listOf("vkuser", "userapi", "vk.com", "vk.ru", "vk-cdn")

    /** Трек недоступен насовсем (удалён, закрыт, защищён) — ждать и повторять бесполезно. */
    private class Unavailable(msg: String, cause: Throwable?) : IOException(msg, cause)

    /** SoundCloud закрыт в этой сети. */
    private class ScDown(msg: String, cause: Throwable?) : IOException(msg, cause)

    private fun loadError(e: Exception): IOException {
        val m = e.text()
        if (Sc.isDownError(e)) return ScDown(m, e)
        return if (listOf("недоступен", "не найдено", "защищён").any { it in m } && "SoundCloud недоступен" !in m) Unavailable(m, e) else IOException(m, e)
    }

    /** Сетевые сбои повторяем долго, недоступный трек — ни разу. */
    private object LoadPolicy : DefaultLoadErrorHandlingPolicy(8) {
        override fun getRetryDelayMsFor(info: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long =
            if (generateSequence<Throwable>(info.exception) { it.cause }.any { it is Unavailable || it is ScDown } || (!Net.online.value && back != null)) C.TIME_UNSET else super.getRetryDelayMsFor(info)
    }

    /**
     * Треки, которые не пошли потоком: VK играем из файла в кэше, SoundCloud — как обычный файл.
     */
    private val plain = ConcurrentHashMap.newKeySet<String>()

    /** Играть потоком HLS: звук начинается после первого куска, а не после всего трека. */
    private fun asStream(t: Track): Boolean {
        val s = subs[t.id] ?: t
        return t.file == null && t.id !in plain && Downloads.get(t.id) == null && (s.isVk || (s.isSc && !s.preview))
    }

    // ---------- замена недоступного трека ----------

    /** Недоступные треки и то, что играет вместо них. */
    private val subs = ConcurrentHashMap<String, Track>()
    /** Для каких уже искали и не нашли. */
    private val noSub = ConcurrentHashMap.newKeySet<String>()
    private val _subName = MutableStateFlow<Map<String, String>>(emptyMap())
    /** id трека → откуда он играет на самом деле («VK», «SoundCloud», «Яндекса»). */
    val subName: StateFlow<Map<String, String>> = _subName

    private suspend fun findSub(t: Track): Track? {
        subs[t.id]?.let { return it }
        val artist = t.artists.firstOrNull()?.name.orEmpty()
        if (t.isLocal || t.id in noSub || t.title.isBlank() || artist.isBlank() || !Net.online.value) return null
        // У отрывка длина не настоящая — сравнивать по ней нельзя.
        val w = ru.ruketsu.sonora.data.Wanted(artist, t.title, if (t.preview && (t.durationMs ?: 0) <= 31_000) 0 else t.durationMs ?: 0)
        val (r, failed) = findAnywhere(w, t.src)
        if (r != null) {
            subs[t.id] = r
            _subName.value += t.id to if (r.isVk) "VK" else if (r.isSc) "SoundCloud" else "Яндекса"
        } else if (!failed) noSub += t.id
        return r
    }

    /** Ищет трек по очереди во всех подключённых сервисах, кроме [skip]. Второе значение — кто-то не ответил. */
    suspend fun findAnywhere(w: ru.ruketsu.sonora.data.Wanted, skip: Source? = null): Pair<Track?, Boolean> {
        var failed = false
        suspend fun ask(f: suspend () -> Track?): Track? = try {
            f()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
            null
        }
        // Яндекс без Плюса отдаёт отрывки — не подходит.
        val plus = ru.ruketsu.sonora.data.YandexSession.account.value?.plus?.hasPlus == true
        val r = (if (plus && skip != Source.YANDEX) ask { Ym.find(w) } else null)
            ?: (if (skip != Source.VK && Vk.user.value != null) ask { Vk.find(w) } else null)
            ?: (if (skip != Source.SC && !Sc.blocked) ask { Sc.find(w) } else null)
        return r to failed
    }

    /** Ставит замену вместо текущего трека; false — не нашлась. */
    private suspend fun trySub(id: String): Boolean {
        val t = tracks[id] ?: return false
        if (subs.containsKey(id) || findSub(t) == null) return false // замена уже не помогла
        if (player.currentMediaItem?.mediaId != id) return true
        plain -= id
        urlCache.remove(id)
        retries = 0
        val i = player.currentMediaItemIndex
        player.replaceMediaItem(i, mediaItem(t))
        player.seekTo(i, 0)
        player.prepare()
        player.play()
        return true
    }

    /** Вызывается на потоке загрузчика ExoPlayer: блокировка здесь допустима. */
    private fun resolve(id: String): Uri {
        tracks[id]?.file?.let { return Uri.fromFile(File(it)) } // свой файл
        Downloads.get(id)?.let { return Uri.fromFile(File(it.file)) }
        urlCache[id]?.let { (url, at) -> if (System.currentTimeMillis() - at < 10 * 60_000) return Uri.parse(url) }
        val url = try {
            // Качество зависит от сети: на мобильной (лимитной) — своя настройка.
            tracks[id]?.let { orig ->
                // Целый трек из другого сервиса лучше отрывка.
                if (orig.preview && !subs.containsKey(id)) runBlocking { kotlinx.coroutines.withTimeoutOrNull(6000) { findSub(orig) } }?.let { if (it.isVk || it.isSc) plain += id }
                val t = subs[id] ?: orig
                if (t.isSp) throw Unavailable("В Яндексе, VK и SoundCloud такого трека не нашлось", null)
                if (t === orig && !t.playable) throw Unavailable("Трек недоступен, в других сервисах он не нашёлся", null)
                if (t.isVk) {
                    // Запасной путь: весь трек в кэш обычным файлом.
                    if (id in plain) return Uri.fromFile(File(runBlocking { Vk.cached(t) }))
                    return Uri.parse(runBlocking { Vk.streamUrl(t) }).also { urlCache[id] = it.toString() to System.currentTimeMillis() }
                }
                if (t.isSc && Sc.blocked && id != userPick) throw ScDown("SoundCloud недоступен", null)
                if (t.isSc) return Uri.parse(runBlocking { Sc.streamUrl(t.id) }).also { urlCache[id] = it.toString() to System.currentTimeMillis() }
            }
            val p = AudioFx.prefs.value
            val metered = appContext?.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered == true
            runBlocking { Ym.trackUrl(subs[id]?.id ?: id, if (metered) p.qualityMobile else p.quality) }
        } catch (e: ScDown) {
            throw e
        } catch (e: Unavailable) {
            throw e
        } catch (e: Exception) {
            throw loadError(e)
        }
        urlCache[id] = url to System.currentTimeMillis()
        return Uri.parse(url)
    }

    private fun mediaItem(t: Track): MediaItem {
        tracks[t.id] = t
        val local = (t.localCover ?: Downloads.get(t.id)?.cover)?.let { Uri.fromFile(File(it)) }
        val art = local ?: t.coverUrl(400)?.let(Uri::parse)
        return MediaItem.Builder()
            .setMediaId(t.id)
            // Вид источника — в адресе: при том же адресе плеер обновит запись «на месте» и не сменит способ загрузки.
            .setUri(if (viaSp(t)) Uri.Builder().scheme(SP).authority("track").appendPath(t.id).appendQueryParameter("ms", "${t.durationMs ?: 0}").build() else Uri.Builder().scheme("ym").authority("track").appendPath(t.id).appendQueryParameter("as", (if (asStream(t)) "hls" else "file") + (subs[t.id]?.id ?: "")).build())
            .setMimeType(if (asStream(t)) androidx.media3.common.MimeTypes.APPLICATION_M3U8 else null)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(t.title)
                    .setArtist(t.artistNames)
                    .setAlbumTitle(t.albums.firstOrNull()?.title)
                    .setArtworkUri(art)
                    .build(),
            )
            .build()
    }

    // ---------- события плеера ----------

    /** Трек, который запишем в историю, как только он начнёт играть. */
    private var pendingHistory: Track? = null

    /** Повторы после сетевого сбоя: для какого трека и сколько уже было. */
    private var retryId: String? = null
    private var retries = 0

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _playing.value = isPlaying
            if (isPlaying) {
                val h = pendingHistory
                if (h != null && h.id == player.currentMediaItem?.mediaId) {
                    pendingHistory = null
                    Local.historyAdd(h)
                }
            }
            if (isPlaying) { retries = 0; userPick = null }
            _position.value = if (sp?.began == false) 0 else player.currentPosition
        }

        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            val own = new.positionMs == spOwnSeek
            spOwnSeek = -1
            // Перемотали мы или кнопками уведомления — Spotify должен узнать.
            if (reason == Player.DISCONTINUITY_REASON_SEEK && !own && old.mediaItemIndex == new.mediaItemIndex && sp?.started == true) spSend("seek", new.positionMs)
        }

        override fun onVolumeChanged(volume: Float) {
            // Таймер сна затихает плавно и для Spotify.
            if (sp?.began == true) Sp.send("volume", buildJsonObject { put("v", volume) })
        }

        override fun onPlaybackStateChanged(state: Int) {
            _buffering.value = state == Player.STATE_BUFFERING || (sp?.began == false && player.playWhenReady && !_ad.value)
            if (state == Player.STATE_READY) _duration.value = sp?.let { _current.value?.durationMs } ?: player.duration.coerceAtLeast(0)
            if (state == Player.STATE_ENDED) {
                finishListening(completed = true) // доиграли последний трек
                // Очередь кончилась — как в Яндексе, продолжаем волной по последнему треку.
                _current.value?.let { if (canTrackWave()) startTrackWave(it) }
            }
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) = syncQueue()

        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            val prev = lastStarted
            val auto = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
            if (prev != null && auto) {
                feedback("trackFinished", prev, (_duration.value / 1000.0))
            }
            finishListening(completed = auto)
            spOnTrack(item)
            Loudness.start(item?.mediaId)
            startListening(item?.mediaId?.let { tracks[it] })
            syncQueue()
            _position.value = 0
            _duration.value = _current.value?.durationMs ?: 0
            _current.value?.let {
                feedback("trackStarted", it, null)
                lastStarted = it
                // В историю — только когда трек реально заиграет (удалённый или недоступный не должен попадать).
                pendingHistory = it
            }
            val nearEnd = player.currentMediaItemIndex >= player.mediaItemCount - 2
            if (_wave.value != null && nearEnd) extendWave()
            if (_own.value != null && !vkWave && nearEnd) extendOwn()
            if (vkWave && player.currentMediaItemIndex >= player.mediaItemCount - 3) extendVkWave()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            sp?.takeIf { !spQuiet }?.let { if (!it.started) { if (playWhenReady) spStart() } else spSend(if (playWhenReady) "resume" else "pause") }
            // Таймер «в конце трека» сработал.
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                player.pauseAtEndOfMediaItems = false
                _sleep.value = null
            }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) = AudioFx.attach(audioSessionId)

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            _shuffle.value = shuffleModeEnabled
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            _repeat.value = repeatMode
        }

        override fun onPlayerError(error: PlaybackException) {
            val id = player.currentMediaItem?.mediaId
            // Сети нет и волна уже перешла на скачанное — не ждём, идём к нему.
            if (!Net.online.value && back != null && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
                return
            }
            // Сбой сети — не повод бросать трек: ждём и продолжаем с того же места
            // (ссылку берём заново — старая могла протухнуть).
            val network = error.errorCode in setOf(
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                PlaybackException.ERROR_CODE_TIMEOUT,
            )
            if (network && id != null) {
                if (retryId != id) { retryId = id; retries = 0 }
            }
            val gone = generateSequence<Throwable>(error) { it.cause }.any { it is Unavailable }
            if (id != null && network && !gone && tracks[id]?.isSc == true) {
                val down = generateSequence<Throwable>(error) { it.cause }.any { it is ScDown }
                if (down || retries >= 1) return onScTrouble(id, down, error)
            }
            // Поток не пошёл (формат, CDN) — сразу или после одной сетевой попытки играем файлом.
            val t = id?.let { tracks[it] }
            if (!gone && t != null && asStream(t) && (!network || retries >= 1)) {
                plain += t.id
                urlCache.remove(t.id)
                val at = player.currentPosition
                val i = player.currentMediaItemIndex
                retries = 0
                player.replaceMediaItem(i, mediaItem(t))
                player.seekTo(i, at)
                player.prepare()
                player.play()
                return
            }
            if (network && !gone && id != null && retries < 4) {
                retries++
                urlCache.remove(id)
                scope.launch {
                    delay(2000L * retries)
                    if (player.currentMediaItem?.mediaId == id && player.playbackState == Player.STATE_IDLE) {
                        player.prepare()
                        player.play()
                    }
                }
                return
            }
            scope.launch {
                // Сначала ищем такой же трек в другом сервисе.
                if (id != null && Net.online.value && trySub(id)) return@launch
                if (player.currentMediaItem?.mediaId != id) return@launch
                _error.value = generateSequence<Throwable>(error) { it.cause }.mapNotNull { it.message }.firstOrNull { m -> m.any { it in 'а'..'я' } } ?: "Не удалось воспроизвести трек"
                // Недоступный трек не должен останавливать всю очередь.
                if (player.hasNextMediaItem()) {
                    delay(1500)
                    if (player.currentMediaItem?.mediaId != id) return@launch
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                }
            }
        }
    }

    /** Трек SoundCloud, который выбрал сам пользователь: его не пропускаем молча. */
    @Volatile private var userPick: String? = null

    /**
     * SoundCloud не отвечает. В волне и очереди сразу идём к ближайшему треку из другого места;
     * если заменить нечем или трек выбран вручную — повторяем и объясняем, в чём дело.
     */
    private fun onScTrouble(id: String, knownDown: Boolean, error: PlaybackException) {
        scope.launch {
            val down = knownDown || !Sc.check()
            if (player.currentMediaItem?.mediaId != id) return@launch
            // В волне закрытый SoundCloud просто обходим; в очереди и по выбору — ищем такой же в другом сервисе.
            if (down && (_own.value == null || id == userPick) && trySub(id)) return@launch
            if (down && id != userPick && skipSc()) return@launch
            if (retries < (if (id == userPick) 1 else 4)) {
                retries++
                urlCache.remove(id)
                delay(2000L * retries)
                if (player.currentMediaItem?.mediaId == id && player.playbackState == Player.STATE_IDLE) {
                    player.prepare()
                    player.play()
                }
            } else {
                _error.value = if (down) "SoundCloud недоступен в этой сети. Свой прокси можно указать в разделе «Аккаунты»" else error.cause?.message ?: "Ошибка воспроизведения"
            }
        }
    }

    /** Переходит к ближайшему треку не из SoundCloud; false — такого нет. */
    private suspend fun skipSc(): Boolean {
        fun find() = (player.currentMediaItemIndex + 1 until player.mediaItemCount).firstOrNull { tracks[player.getMediaItemAt(it).mediaId]?.isSc == false }
        var i = find()
        if (i == null && _own.value != null && !vkWave) {
            extendOwn()
            extendingOwn?.join()
            i = find()
        }
        if (i == null) return false
        retries = 0
        player.seekTo(i, 0)
        player.prepare()
        player.play()
        return true
    }

    /** Набор волны без SoundCloud, пока он закрыт. Если кроме него ничего нет — как есть. */
    private fun livePool(): List<Candidate> {
        val pool = ownPool.filter { c -> ownTracks[c.key]?.let { !Blocked.has(it) } ?: true }
        return if (Sc.usable) pool else pool.filter { !it.key.startsWith("sc:") }.ifEmpty { pool }
    }

    private fun candidate(t: Track) = Candidate(t.id, t.artists.firstOrNull()?.name.orEmpty(), t.id in liked.value)

    // ---------- без интернета ----------

    private sealed interface Back {
        val title: String
        class Station(val id: String, override val title: String) : Back
        class VkMix(val seeded: Boolean, override val title: String) : Back
        class Own(override val title: String, val pool: List<Candidate>, val tracks: Map<String, Track>, val novelty: Float) : Back
    }

    /** Волна, к которой вернёмся, когда появится сеть. */
    @Volatile private var back: Back? = null
    private val _offlineWave = MutableStateFlow(false)
    /** Нет интернета — вместо волны играет скачанное. */
    val offlineWave: StateFlow<Boolean> = _offlineWave
    private var netJob: Job? = null

    private fun currentWave(): Back? {
        _wave.value?.let { return Back.Station(it.station, it.title) }
        val title = _own.value ?: return null
        return if (vkWave) Back.VkMix(vkSeeded, title) else Back.Own(title, ownPool, ownTracks, ownNovelty)
    }

    /** Пользователь включил что-то другое — возвращать нечего. */
    private fun dropOffline() {
        netJob?.cancel()
        back = null
        _offlineWave.value = false
    }

    private fun trimAfterCurrent() {
        val cur = player.currentMediaItemIndex
        if (player.mediaItemCount > cur + 1) player.removeMediaItems(cur + 1, player.mediaItemCount)
    }

    /** Сети нет: волна идёт дальше по скачанному и своим файлам. `fresh` — волну только что включили. */
    private fun goOffline(from: Back? = currentWave(), fresh: Boolean = false) {
        if (from == null || back != null) return
        netJob?.cancel()
        netJob = scope.launch {
            if (Local.files.value == null) Local.rescan()
            val files = kotlinx.coroutines.withTimeoutOrNull(8000) { Local.files.first { it != null } }.orEmpty()
            val all = (Downloads.done.value.values.map { it.track } + files).distinctBy { it.id }.filter { !Blocked.has(it) }
            // Если в самой волне хватает скачанного — остаёмся в ней.
            val same = if (from is Back.Own) all.filter { it.id in from.tracks } else emptyList()
            val list = if (same.size >= 10) same else all
            if (list.isEmpty()) {
                _error.value = "Нет интернета, а скачанных треков пока нет"
                _buffering.value = false
                return@launch
            }
            back = from
            vkWave = false
            ownNovelty = 0f
            ownTracks = list.associateBy { it.id }
            ownPool = list.map(::candidate)
            val next = Local.waveNext(ownPool, null, if (fresh) emptyList() else _queue.value.takeLast(60).map { it.id }, 6).mapNotNull { ownTracks[it] }
            _wave.value = null
            _own.value = from.title
            _offlineWave.value = true
            _error.value = null
            player.shuffleModeEnabled = false
            if (fresh) {
                player.setMediaItems(next.map(::mediaItem), 0, 0)
                player.prepare()
                player.play()
                return@launch
            }
            trimAfterCurrent()
            player.addMediaItems(next.map(::mediaItem))
            // Сетевой трек доигрывает то, что успел загрузить; застрял — сразу дальше.
            val id = player.currentMediaItem?.mediaId
            while (player.currentMediaItem?.mediaId == id && id != null && tracks[id]?.let { it.isLocal || Downloads.get(it.id) != null } == false) {
                if (player.playWhenReady && player.playbackState != Player.STATE_READY) {
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                    break
                }
                delay(500)
            }
        }
    }

    /** Сеть вернулась: текущий трек доигрывает, дальше — прежняя волна. */
    private fun goBack() {
        val b = back ?: return
        netJob?.cancel()
        netJob = scope.launch {
            while (back === b && Net.online.value) {
                val ok = runCatching {
                    when (b) {
                        is Back.Station -> {
                            val r = Ym.stationTracks(b.id, null)
                            val list = r.sequence.map { it.track }.filter { it.playable && !Blocked.has(it) }
                            if (list.isEmpty()) return@runCatching false
                            _wave.value = WaveSource(b.id, r.batchId, b.title)
                            _own.value = null
                            trimAfterCurrent()
                            player.addMediaItems(list.map(::mediaItem))
                            runCatching { Ym.stationFeedback(b.id, r.batchId, "radioStarted", null, null) }
                        }
                        is Back.VkMix -> {
                            vkSeeded = b.seeded
                            val list = mixBatch()
                            if (list.isEmpty()) return@runCatching false
                            vkWave = true
                            trimAfterCurrent()
                            player.addMediaItems(list.map(::mediaItem))
                        }
                        is Back.Own -> {
                            extendingOwn?.cancel()
                            ownPool = b.pool
                            ownTracks = b.tracks
                            ownNovelty = b.novelty
                            trimAfterCurrent()
                            extendOwn()
                        }
                    }
                    true
                }.getOrDefault(false)
                if (ok) {
                    back = null
                    _offlineWave.value = false
                    return@launch
                }
                delay(10_000) // сеть есть, но сервис ещё не отвечает
            }
        }
    }

    // ---------- «не ставить такое» ----------

    fun neverPlay(t: Track) {
        Blocked.add(t)
        applyBlocked()
    }

    fun neverPlayArtist(name: String) {
        Blocked.addArtist(name)
        applyBlocked()
    }

    /** Убирает лишнее из идущей волны; если такое играет сейчас — идёт дальше. */
    private fun applyBlocked() {
        if (_wave.value == null && _own.value == null) return
        for (i in player.mediaItemCount - 1 downTo player.currentMediaItemIndex + 1)
            if (tracks[player.getMediaItemAt(i).mediaId]?.let(Blocked::has) == true) player.removeMediaItem(i)
        val skip = _current.value?.let(Blocked::has) == true
        scope.launch {
            if (!player.hasNextMediaItem()) {
                when {
                    _wave.value != null -> { extendWave(); extending?.join() }
                    vkWave -> { extendVkWave(); extendingVk?.join() }
                    else -> { extendOwn(); extendingOwn?.join() }
                }
            }
            if (skip) next()
        }
    }

    private fun syncQueue() {
        val list = (0 until player.mediaItemCount).mapNotNull { tracks[player.getMediaItemAt(it).mediaId] }
        _queue.value = list
        _index.value = player.currentMediaItemIndex.takeIf { list.isNotEmpty() } ?: -1
        _current.value = player.currentMediaItem?.mediaId?.let { tracks[it] }
    }

    // ---------- воспроизведение ----------

    fun playTracks(list: List<Track>, start: Int = 0) {
        noWaveAfter = null
        dropOffline()
        vkWave = false
        // Недоступный трек попробуем найти в другом сервисе; совсем пустые записи пропускаем.
        val playable = list.filter { it.playable || (it.title.isNotBlank() && it.artists.firstOrNull()?.name?.isNotBlank() == true) }
        if (playable.isEmpty()) return
        val startTrack = list.getOrNull(start)
        val idx = playable.indexOf(startTrack).coerceAtLeast(0)
        userPick = playable[idx].id
        _wave.value = null
        _own.value = null
        _error.value = null
        player.shuffleModeEnabled = false
        player.setMediaItems(playable.map(::mediaItem), idx, 0)
        player.prepare()
        player.play()
    }

    // ---------- Волна VK (VK Микс) ----------

    /** Играет ли волна VK: бесконечные рекомендации VK, подгружаются порциями по 3–10. */
    private var vkWave = false
    /** Волна VK по треку: порции — похожие на последние треки очереди, а не VK Микс. */
    private var vkSeeded = false
    const val VK_WAVE = "Волна VK"

    /** [from] — начать с похожих именно на этот трек, а не на последние в очереди. */
    private suspend fun mixBatch(from: Track? = null): List<Track> {
        val recent = _queue.value.takeLast(300).map { it.id }.toSet() + setOfNotNull(from?.id)
        val out = mutableListOf<Track>()
        if (vkSeeded) {
            val seeds = if (from != null) listOf(from) else _queue.value.takeLast(3).reversed().map { spTwin[it.id] ?: it }.filter { it.isVk || it.isSc }
            for (s in seeds) {
                for (t in runCatching { if (s.isSc) Sc.related(s.id) else Vk.similar(s.id) }.getOrDefault(emptyList())) if (t.id !in recent && out.none { it.id == t.id } && !Blocked.has(t)) out += t
                if (out.size >= 6) break
            }
            // Волна от трека SoundCloud не должна уходить в рекомендации VK.
            if (out.isNotEmpty() || seeds.any { it.isSc }) return out.take(10)
        }
        repeat(3) {
            if (out.size >= 6) return@repeat
            for (t in Vk.mix()) if (t.id !in recent && out.none { it.id == t.id } && !Blocked.has(t)) out += t
        }
        return out
    }

    fun startVkWave() {
        dropOffline()
        if (!Net.online.value) return goOffline(Back.VkMix(false, VK_WAVE), fresh = true)
        scope.launch {
            try {
                _error.value = null
                _buffering.value = true
                vkWave = false
                vkSeeded = false
                val list = mixBatch()
                if (list.isEmpty()) throw IllegalStateException("VK не прислал треки для волны")
                _wave.value = null
                _own.value = VK_WAVE
                vkWave = true
                player.shuffleModeEnabled = false
                player.repeatMode = Player.REPEAT_MODE_OFF
                player.setMediaItems(list.map(::mediaItem), 0, 0)
                player.prepare()
                player.play()
            } catch (e: Exception) {
                _error.value = e.text()
                _buffering.value = false
            }
        }
    }

    private var extendingVk: Job? = null
    private fun extendVkWave() {
        if (!vkWave || extendingVk?.isActive == true) return
        extendingVk = scope.launch {
            runCatching {
                val more = mixBatch()
                if (vkWave) player.addMediaItems(more.map(::mediaItem))
            }
        }
    }

    // ---------- Моя волна по треку ----------

    private fun canTrackWave() = _wave.value == null && _own.value == null && AudioFx.prefs.value.autoWave && _current.value?.id != noWaveAfter &&
        player.repeatMode == Player.REPEAT_MODE_OFF

    /**
     * Очередь доиграла — продолжаем похожими на последний трек. Прежние треки остаются
     * в очереди («Назад» вернёт к ним). Яндекс — станция track:<id>, VK — похожие из VK.
     */
    fun startTrackWave(from: Track) {
        if (from.id.startsWith("local:")) return
        noWaveAfter = null
        dropOffline()
        val title = "Моя волна · " + from.title
        scope.launch {
            try {
                _error.value = null
                _buffering.value = true
                val list: List<Track>
                var t = from
                if (t.isSp) {
                    // У Spotify похожее не спрашиваем: ведём волну от такого же трека в другом сервисе.
                    val w = ru.ruketsu.sonora.data.Wanted(t.artists.firstOrNull()?.name.orEmpty(), t.title, t.durationMs ?: 0)
                    t = subs[t.id] ?: spTwin[t.id] ?: findAnywhere(w).first ?: throw IllegalStateException("Похожие не нашлись: этого трека нет в Яндексе, VK и SoundCloud")
                    spTwin[from.id] = t
                }
                if (t.isVk || t.isSc) {
                    vkWave = false
                    vkSeeded = true
                    list = mixBatch(t)
                    if (list.isEmpty()) throw IllegalStateException(if (t.isSc) "SoundCloud не нашёл похожих треков" else "VK не нашёл похожих треков")
                    _wave.value = null
                    _own.value = title
                    vkWave = true
                } else {
                    vkWave = false
                    val station = "track:" + t.id
                    val r = Ym.stationTracks(station, t.id)
                    list = r.sequence.map { it.track }.filter { it.playable && it.id != t.id && !Blocked.has(it) }
                    if (list.isEmpty()) throw IllegalStateException("Яндекс не нашёл похожих треков")
                    _wave.value = WaveSource(station, r.batchId, title)
                    _own.value = null
                    runCatching { Ym.stationFeedback(station, r.batchId, "radioStarted", null, null) }
                }
                // Убираем то, что стояло после текущего, и дописываем волну.
                val cur = player.currentMediaItemIndex
                if (player.mediaItemCount > cur + 1) player.removeMediaItems(cur + 1, player.mediaItemCount)
                player.shuffleModeEnabled = false
                player.addMediaItems(list.map(::mediaItem))
                player.seekTo(if (player.mediaItemCount == list.size) 0 else cur + 1, 0)
                player.prepare()
                player.play()
            } catch (e: Exception) {
                _error.value = e.text()
                _buffering.value = false
            }
        }
    }

    /** Идёт ли волна по треку (её можно убрать крестиком). Зависит от [wave] и [own]. */
    fun isTrackWave() = _wave.value?.station?.startsWith("track:") == true || (vkWave && vkSeeded && _own.value != null)

    /** Трек, после которого волну по нему сами не включаем: её только что убрали. */
    private var noWaveAfter: String? = null

    /** Убрать волну по треку: текущий доигрывает, дальше — обычная Моя волна (без Яндекса музыка остановится). */
    fun dropTrackWave() {
        val cur = _current.value ?: return
        if (!isTrackWave()) return
        vkWave = false
        vkSeeded = false
        noWaveAfter = cur.id
        _wave.value = null
        _own.value = null
        val at = player.currentMediaItemIndex
        if (player.mediaItemCount > at + 1) player.removeMediaItems(at + 1, player.mediaItemCount)
        if (ru.ruketsu.sonora.data.YandexSession.account.value == null) return
        val size = player.mediaItemCount
        scope.launch {
            runCatching {
                val (station, title) = myWave()
                val r = Ym.stationTracks(station, null)
                // Пока ждали ответ, могли включить что-то другое.
                if (noWaveAfter != cur.id || _wave.value != null || _own.value != null || player.mediaItemCount != size) return@launch
                val have = _queue.value.map { it.id }.toSet()
                val list = r.sequence.map { it.track }.filter { it.playable && it.id !in have && !Blocked.has(it) }
                if (list.isEmpty()) return@launch
                _wave.value = WaveSource(station, r.batchId, title)
                player.addMediaItems(list.map(::mediaItem))
                Ym.stationFeedback(station, r.batchId, "radioStarted", null, null)
            }
        }
    }

    // ---------- Моя волна с фильтрами ----------

    /** Станции, прикреплённые к Моей волне как фильтры: пары (id, название). */
    private val _waveFilters = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val waveFilters: StateFlow<List<Pair<String, String>>> = _waveFilters

    /** Прикрепить станцию к Моей волне или открепить (до 3); волна сразу перестраивается. */
    fun toggleWaveFilter(id: String, name: String) {
        val cur = _waveFilters.value
        _waveFilters.value = if (cur.any { it.first == id }) cur.filter { it.first != id } else (cur + (id to name)).takeLast(3)
        startMyWave()
    }

    /** Задать фильтры разом (окно «Настроить волну») и включить волну с ними. */
    fun setWaveFilters(list: List<Pair<String, String>>) {
        _waveFilters.value = list.takeLast(3)
        startMyWave()
    }

    fun clearWaveFilters() {
        _waveFilters.value = emptyList()
        startMyWave()
    }

    fun isMyWave(station: String?) = station != null && (station == "user:onyourwave" || station.startsWith("wave:"))

    /** Моя волна с текущими фильтрами (без них — обычная). */
    fun startMyWave() = myWave().let { (station, title) -> startWave(station, title) }

    private fun myWave(): Pair<String, String> {
        val f = _waveFilters.value
        return if (f.isEmpty()) "user:onyourwave" to "Моя волна"
        else "wave:" + f.joinToString("+") { it.first } to "Моя волна · " + f.joinToString(", ") { it.second }
    }

    fun startWave(station: String = "user:onyourwave", title: String = "Моя волна") {
        dropOffline()
        if (!Net.online.value) return goOffline(Back.Station(station, title), fresh = true)
        vkWave = false
        vkSeeded = false
        scope.launch {
            try {
                _error.value = null
                _buffering.value = true
                val r = Ym.stationTracks(station, null)
                val list = r.sequence.map { it.track }.filter { it.playable && !Blocked.has(it) }
                _wave.value = WaveSource(station, r.batchId, title)
                _own.value = null
                player.shuffleModeEnabled = false
                player.repeatMode = Player.REPEAT_MODE_OFF
                player.setMediaItems(list.map(::mediaItem), 0, 0)
                player.prepare()
                player.play()
                runCatching { Ym.stationFeedback(station, r.batchId, "radioStarted", null, null) }
            } catch (e: Exception) {
                _error.value = e.text()
                _buffering.value = false
            }
        }
    }

    private var extending: Job? = null
    private fun extendWave() {
        val w = _wave.value ?: return
        if (extending?.isActive == true) return
        extending = scope.launch {
            runCatching {
                val last = _queue.value.lastOrNull()
                val r = Ym.stationTracks(w.station, last?.id)
                if (_wave.value?.station != w.station) return@launch
                val have = _queue.value.map { it.id }.toSet()
                val fresh = r.sequence.map { it.track }.filter { it.playable && it.id !in have && !Blocked.has(it) }
                player.addMediaItems(fresh.map(::mediaItem))
                _wave.value = w.copy(batchId = r.batchId)
            }
        }
    }

    // ---------- своя волна ----------

    private var ownPool: List<Candidate> = emptyList()
    private var ownTracks: Map<String, Track> = emptyMap()
    /** Доля «нового» (0..1): похожие треки не из набора, подмешиваемые в волну. */
    private var ownNovelty = 0f

    /**
     * Своя волна по набору треков (локальные, скачанные, лайки): следующие треки
     * подбирает движок sonora-core по истории, лайкам и графу похожести. Работает офлайн.
     */
    fun startOwnWave(title: String, list: List<Track>, novelty: Float = 0f) {
        vkWave = false
        dropOffline()
        val playable = list.filter { it.playable && !Blocked.has(it) }
        if (playable.isEmpty()) {
            _error.value = "В этой волне не осталось треков — проверьте список «Не ставить»"
            return
        }
        ownNovelty = novelty.coerceIn(0f, 1f)
        ownTracks = playable.associateBy { it.id }
        userPick = null
        Sc.recheck()
        ownPool = playable.map(::candidate)
        if (!Net.online.value) return goOffline(Back.Own(title, ownPool, ownTracks, ownNovelty), fresh = true)
        scope.launch {
            try {
                _error.value = null
                _buffering.value = true
                val keys = Local.waveNext(livePool(), null, emptyList(), 6)
                val first = keys.mapNotNull { ownTracks[it] }
                _wave.value = null
                _own.value = title
                player.shuffleModeEnabled = false
                player.repeatMode = Player.REPEAT_MODE_OFF
                player.setMediaItems(first.map(::mediaItem), 0, 0)
                player.prepare()
                player.play()
            } catch (e: Exception) {
                _error.value = e.text()
                _buffering.value = false
            }
            // Пока есть сеть — дособираем граф похожести для треков Яндекса.
            val yandex = playable.filter { it.isYa }.map { it.id }
            if (yandex.isNotEmpty()) runCatching { Local.similarBackfill(yandex, 25) }
        }
    }

    /** Каждый трек порции с вероятностью ownNovelty заменяется похожим, которого нет в наборе и очереди. */
    private suspend fun mixNew(batch: List<Track>, seed: String): List<Track> {
        val slots = batch.map { Math.random() < ownNovelty }
        if (slots.none { it }) return batch
        val similar = runCatching { Ym.similarTracks(seed) }.getOrNull() ?: return batch
        val inQueue = _queue.value.map { it.id }.toSet()
        val fresh = similar.filter { it.playable && it.id !in ownTracks && it.id !in inQueue && !Blocked.has(it) }.toMutableList()
        return batch.mapIndexed { i, t -> if (slots[i] && fresh.isNotEmpty()) fresh.removeAt(0) else t }
    }

    private var extendingOwn: Job? = null
    private fun extendOwn() {
        if (_own.value == null || extendingOwn?.isActive == true) return
        Sc.recheck()
        extendingOwn = scope.launch {
            runCatching {
                val q = _queue.value
                val seed = q.lastOrNull()?.id
                val keys = Local.waveNext(livePool(), seed, q.takeLast(60).map { it.id }, 5)
                var batch = keys.mapNotNull { ownTracks[it] }
                if (ownNovelty > 0f && seed != null && !seed.startsWith("local:") && !seed.startsWith("vk:") && !seed.startsWith("sc:") && !seed.startsWith("sp:")) batch = mixNew(batch, seed)
                if (_own.value != null) player.addMediaItems(batch.map(::mediaItem))
            }
        }
    }

    private fun feedback(kind: String, t: Track, played: Double?) {
        val w = _wave.value ?: return
        scope.launch { runCatching { Ym.stationFeedback(w.station, w.batchId, kind, t.key, played) } }
    }

    fun toggle() {
        if (player.mediaItemCount == 0) return startWave()
        if (player.isPlaying) player.pause() else {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
        }
    }

    fun next() {
        _current.value?.let { feedback("skip", it, player.currentPosition / 1000.0) }
        if (player.hasNextMediaItem()) player.seekToNextMediaItem()
        else _current.value?.let { if (canTrackWave()) startTrackWave(it) }
    }

    fun prev() {
        if (player.currentPosition > 3000 || !player.hasPreviousMediaItem()) player.seekTo(0)
        else player.seekToPreviousMediaItem()
    }

    fun seekTo(ms: Long) {
        player.seekTo(ms)
        _position.value = ms
    }

    fun playAt(i: Int) {
        if (i in 0 until player.mediaItemCount) {
            userPick = player.getMediaItemAt(i).mediaId
            player.seekTo(i, 0)
            player.prepare()
            player.play()
        }
    }

    fun playNext(t: Track) {
        val at = if (player.mediaItemCount == 0) 0 else player.currentMediaItemIndex + 1
        player.addMediaItem(at, mediaItem(t))
        if (player.mediaItemCount == 1) { player.prepare(); player.play() }
    }

    fun addToQueue(t: Track) {
        player.addMediaItem(mediaItem(t))
        if (player.mediaItemCount == 1) { player.prepare(); player.play() }
    }

    fun removeAt(i: Int) {
        if (i != player.currentMediaItemIndex && i in 0 until player.mediaItemCount) player.removeMediaItem(i)
    }

    fun toggleShuffle() {
        if (_wave.value == null && _own.value == null) player.shuffleModeEnabled = !player.shuffleModeEnabled
    }

    fun cycleRepeat() {
        // В волне очередь бесконечная — «повтор всего» не имеет смысла, а повтор трека нужен.
        if (_wave.value != null || _own.value != null) {
            player.repeatMode = if (player.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
            return
        }
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun clearError() {
        _error.value = null
    }

    // ---------- лайки ----------

    fun loadLikes() {
        scope.launch {
            runCatching {
                val ids = Ym.likedIds()
                _liked.value = ids.toSet()
                AutoDownload.sync(ids)
            }
        }
    }

    fun toggleLike(t: Track) {
        if (t.id !in liked.value) PetLive.joy()
        if (t.isSc) {
            runCatching { Sc.toggleLike(t) }.onFailure { _error.value = it.text() }
            return
        }
        if (t.isSp) {
            scope.launch { runCatching { Sp.toggleLike(t) }.onFailure { _error.value = it.text() } }
            return
        }
        if (t.isVk) {
            scope.launch { runCatching { Vk.toggleLike(t) }.onFailure { _error.value = it.text() } }
            return
        }
        val like = t.id !in _liked.value
        _liked.value = if (like) _liked.value + t.id else _liked.value - t.id
        scope.launch {
            try {
                Ym.setTrackLike(t.id, like)
                if (like) AutoDownload.onLiked(t)
            } catch (e: Exception) {
                _liked.value = if (like) _liked.value - t.id else _liked.value + t.id
                _error.value = e.text()
            }
        }
    }

    fun dislikeCurrent() {
        val t = _current.value ?: return
        if (t.isYa) scope.launch { runCatching { Ym.dislikeTrack(t.id) } }
        next()
    }

    // ---------- таймер сна ----------

    private var sleepJob: Job? = null
    private const val FADE_MS = 10_000L

    /** minutes > 0 — остановить через N минут; endOfTrack — после текущего трека; оба null — выключить. */
    fun setSleep(minutes: Int?, endOfTrack: Boolean = false) {
        sleepJob?.cancel()
        player.volume = 1f
        player.pauseAtEndOfMediaItems = false
        when {
            endOfTrack -> {
                player.pauseAtEndOfMediaItems = true
                _sleep.value = Sleep.EndOfTrack
            }
            minutes != null && minutes > 0 -> {
                val endsAt = System.currentTimeMillis() + minutes * 60_000L
                _sleep.value = Sleep.At(endsAt, minutes)
                sleepJob = scope.launch {
                    while (isActive) {
                        val left = endsAt - System.currentTimeMillis()
                        if (left <= 0) {
                            player.pause()
                            player.volume = 1f
                            _sleep.value = null
                            break
                        }
                        // Плавное затухание в последние 10 секунд.
                        if (left < FADE_MS && player.isPlaying) player.volume = left / FADE_MS.toFloat()
                        delay(250)
                    }
                }
            }
            else -> _sleep.value = null
        }
    }

    fun stop() {
        dropOffline()
        Loudness.start(null)
        vkWave = false
        finishListening(completed = false)
        player.stop()
        player.clearMediaItems()
        _wave.value = null
        _own.value = null
        setSleep(null)
    }
}
