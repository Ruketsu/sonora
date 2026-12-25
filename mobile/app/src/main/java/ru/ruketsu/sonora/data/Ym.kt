package ru.ruketsu.sonora.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import uniffi.ym_ffi.YmClient
import uniffi.ym_ffi.YmException

/**
 * Обёртка над Rust-клиентом (ym-core через UniFFI). Rust отдаёт JSON-строки,
 * здесь они разбираются в Kotlin-модели. Токен и последний аккаунт — в SharedPreferences.
 */
object Ym {
    val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
        isLenient = true
    }

    val client: YmClient by lazy { YmClient() }
    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        prefs = context.getSharedPreferences("sonora", Context.MODE_PRIVATE)
        prefs.getString("token", null)?.let { client.setToken(it) }
    }

    val hasToken: Boolean get() = client.token() != null

    private inline fun <reified T> decode(s: String): T = json.decodeFromString(s)

    private suspend inline fun <reified T> call(crossinline block: suspend YmClient.() -> String): T =
        withContext(Dispatchers.IO) { decode<T>(client.block()) }

    // ---------- вход ----------

    /**
     * Текущий аккаунт; null — не вошли или токен недействителен.
     * Без сети возвращает сохранённый аккаунт, чтобы можно было слушать загрузки.
     */
    suspend fun account(): AccountStatus? {
        if (!hasToken) return null
        return try {
            val a: AccountStatus = call { account() }
            prefs.edit().putString("account", json.encodeToString(a)).apply()
            a
        } catch (e: YmException.Unauthorized) {
            logout()
            null
        } catch (e: Exception) {
            prefs.getString("account", null)?.let { decode<AccountStatus>(it) } ?: throw e
        }
    }

    /** Принимает токен или целиком ссылку редиректа с `#access_token=`. */
    suspend fun login(tokenOrUrl: String): AccountStatus {
        val token = uniffi.ym_ffi.tokenFromUrl(tokenOrUrl) ?: tokenOrUrl.trim()
        client.setToken(token)
        return try {
            val a: AccountStatus = call { account() }
            prefs.edit().putString("token", token).putString("account", json.encodeToString(a)).apply()
            a
        } catch (e: Exception) {
            client.setToken(null)
            throw e
        }
    }

    fun logout() {
        client.setToken(null)
        prefs.edit().remove("token").remove("account").apply()
    }

    fun authUrl(): String = uniffi.ym_ffi.authUrl()
    fun tokenFromUrl(url: String): String? = uniffi.ym_ffi.tokenFromUrl(url)

    // ---------- коллекция ----------

    suspend fun likedIds(): List<String> = call { likedIds() }
    suspend fun likedTracks(): List<Track> = call { likedTracks() }

    /** Треки по id (через поиск по лайкам нельзя — используем мост к /tracks). */
    suspend fun tracks(ids: List<String>): List<Track> =
        if (ids.isEmpty()) emptyList() else call { tracks(json.encodeToString(ids)) }
    suspend fun setTrackLike(id: String, like: Boolean) = withContext(Dispatchers.IO) { client.setTrackLike(id, like) }
    suspend fun setLike(kind: String, id: String, like: Boolean) =
        withContext(Dispatchers.IO) { client.setLike(kind, id, like) }
    suspend fun dislikeTrack(id: String) = withContext(Dispatchers.IO) { client.dislikeTrack(id) }
    suspend fun likedAlbums(): List<Album> = call { likedAlbums() }
    suspend fun likedArtists(): List<Artist> = call { likedArtists() }
    suspend fun likedPlaylists(): List<Playlist> = call { likedPlaylists() }

    // ---------- плейлисты ----------

    suspend fun myPlaylists(): List<Playlist> = call { myPlaylists() }
    suspend fun playlist(owner: String, kind: String): Playlist = call { playlist(owner, kind) }
    suspend fun createPlaylist(title: String): Playlist = call { createPlaylist(title) }

    /** Публичный плейлист или альбом Spotify по ссылке (без входа, до 100 треков). */
    suspend fun spotifyRead(url: String): SpotifyList = call { spotifyRead(url) }

    /** Тот же трек в Яндексе — для замены недоступного. */
    suspend fun find(w: Wanted): Track? = withContext(Dispatchers.IO) { client.findMatch(json.encodeToString(w)) }?.let { json.decodeFromString<Track>(it) }

    /** Ищет каждый трек в Яндекс Музыке и складывает найденное в новый плейлист `title`. */
    suspend fun importTo(title: String, items: List<Wanted>, progress: (done: Int, total: Int, found: Int) -> Unit): TransferResult {
        val found = mutableListOf<Track>()
        val missing = mutableListOf<String>()
        items.forEachIndexed { i, w ->
            val t = runCatching { withContext(Dispatchers.IO) { client.findMatch(json.encodeToString(w)) } }.getOrNull()
                ?.let { runCatching { json.decodeFromString<Track>(it) }.getOrNull() }
            if (t != null) found += t else missing += "${w.artist} — ${w.title}"
            progress(i + 1, items.size, found.size)
            kotlinx.coroutines.delay(120)
        }
        val unique = found.distinctBy { it.id }
        if (unique.isNotEmpty()) {
            // Повторный перенос — дописываем в уже созданный плейлист вместо дубля.
            val existing = runCatching { myPlaylists() }.getOrDefault(emptyList()).firstOrNull { it.title.trim() == title.trim() }
            val kind = existing?.kind ?: createPlaylist(title).kind
            val have = if (existing != null) runCatching { playlist(existing.uid.toString(), existing.kind).trackList().map { it.id }.toSet() }.getOrDefault(emptySet()) else emptySet()
            val add = unique.filter { it.id !in have }
            if (add.isNotEmpty()) withContext(Dispatchers.IO) { client.playlistAddTracks(kind, json.encodeToString(add)) }
        }
        return TransferResult(items.size, unique.size, missing)
    }
    suspend fun renamePlaylist(kind: String, title: String): Playlist = call { renamePlaylist(kind, title) }
    suspend fun deletePlaylist(kind: String) = withContext(Dispatchers.IO) { client.deletePlaylist(kind) }
    suspend fun playlistAddTrack(kind: String, track: Track): Playlist =
        call { playlistAddTrack(kind, json.encodeToString(track)) }
    suspend fun playlistRemoveTrack(kind: String, index: Int): Playlist =
        call { playlistRemoveTrack(kind, index.toUInt()) }

    // ---------- каталог ----------

    suspend fun search(text: String, kind: String = "all", page: Int = 0): SearchResult =
        call { search(text, kind, page.toUInt()) }
    suspend fun searchSuggest(part: String): List<String> = call { searchSuggest(part) }
    suspend fun album(id: String): Album = call { album(id) }
    suspend fun artist(id: String): ArtistBrief = call { artist(id) }
    suspend fun artistTracks(id: String, page: Int = 0): List<Track> = call { artistTracks(id, page.toUInt()) }
    suspend fun artistAlbums(id: String, page: Int = 0): List<Album> = call { artistAlbums(id, page.toUInt()) }
    suspend fun similarTracks(id: String): List<Track> = call { similarTracks(id) }
    suspend fun personalPlaylists(): List<Playlist> = call { personalPlaylists() }
    suspend fun chart(): Playlist = call { chart() }
    suspend fun newReleases(): List<Album> = call { newReleases() }
    suspend fun newPlaylists(): List<Playlist> = call { newPlaylists() }

    // ---------- волна ----------

    suspend fun stations(): List<StationInfo> = call { stations() }
    suspend fun stationsAll(): List<StationInfo> = call { stationsAll() }
    suspend fun stationTracks(station: String, queue: String?): StationTracks = call { stationTracks(station, queue) }
    suspend fun stationFeedback(station: String, batchId: String?, kind: String, trackId: String?, played: Double?) =
        withContext(Dispatchers.IO) { client.stationFeedback(station, batchId, kind, trackId, played) }

    // ---------- аудио ----------

    suspend fun trackUrl(id: String, maxKbps: Int = 0): String = withContext(Dispatchers.IO) { client.trackUrlQ(id, maxKbps.toUInt()) }
    suspend fun lyrics(id: String): Lyrics? = call { lyrics(id) }
}

/** Человекочитаемый текст ошибки из исключения Rust или сети. */
fun Throwable.text(): String = when (this) {
    is YmException.Unauthorized -> "Нужно войти заново"
    is YmException -> message ?: "Ошибка"
    else -> message ?: toString()
}
