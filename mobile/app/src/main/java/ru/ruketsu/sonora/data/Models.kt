package ru.ruketsu.sonora.data

import kotlinx.serialization.Serializable

// Модели зеркалят ym-core/src/models.rs (JSON camelCase). Все поля со значениями по умолчанию:
// API неофициальный и иногда опускает поля.

@Serializable
data class Cover(val uri: String? = null)

@Serializable
data class Artist(
    val id: String = "",
    val name: String = "",
    val cover: Cover? = null,
    val ogImage: String? = null,
    val genres: List<String> = emptyList(),
)

@Serializable
data class Album(
    val id: String = "",
    val title: String = "",
    val version: String? = null,
    val year: Int? = null,
    val coverUri: String? = null,
    val artists: List<Artist> = emptyList(),
    val trackCount: Int? = null,
    val genre: String? = null,
    val type: String? = null,
    val volumes: List<List<Track>>? = null,
)

@Serializable
data class Track(
    val id: String = "",
    val title: String = "",
    val version: String? = null,
    val durationMs: Long? = null,
    val artists: List<Artist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val coverUri: String? = null,
    val available: Boolean? = null,
    val contentWarning: String? = null,
    /** "local" — свой файл; null — Яндекс Музыка. */
    val source: String? = null,
    /** Путь к файлу для своих треков. */
    val file: String? = null,
    /** Обложка из тегов своего файла. */
    val localCover: String? = null,
    /** VK: полный id «owner_id_id[_access_key]» для audio.getById. */
    val vkId: String? = null,
    /** SoundCloud и Spotify: страница трека. */
    val link: String? = null,
    /** SoundCloud отдаёт только 30-секундный отрывок. */
    val preview: Boolean = false,
    /** Тот же трек в других сервисах и файлах (склеенная строка списка, см. ui/Dupes.kt). Не сохраняется. */
    @kotlinx.serialization.Transient val also: List<Track> = emptyList(),
)

/** Свой файл из папки (sonora-core/src/library.rs). */
@Serializable
data class LocalTrack(
    val key: String = "",
    val file: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val year: Int? = null,
    val durationMs: Long = 0,
    val cover: String? = null,
)

/** Кандидат своей волны (sonora-core/src/wave.rs). */
@Serializable
data class Candidate(val key: String, val artist: String, val liked: Boolean)

fun LocalTrack.toTrack() = Track(
    id = key,
    title = title,
    durationMs = durationMs,
    artists = if (artist.isNotBlank()) listOf(Artist(name = artist)) else emptyList(),
    albums = if (album.isNotBlank()) listOf(Album(title = album, year = year)) else emptyList(),
    source = "local",
    file = file,
    localCover = cover,
)

val Track.isLocal get() = source == "local"
val Track.isVk get() = source == "vk" || id.startsWith("vk:")
val Track.isSc get() = source == "sc" || id.startsWith("sc:")

val Track.isSp get() = source == "sp" || id.startsWith("sp:")
val Track.isYa get() = !isLocal && !isVk && !isSc && !isSp

/** Можно ли скачать: SoundCloud и Spotify сохранять треки не разрешают. */
val Track.canDownload get() = playable && !isLocal && !isSc && !isSp

// ---------- этап 2: умные плейлисты, статистика, экспорт (sonora-core) ----------

@Serializable
data class SmartItem(
    val key: String,
    val artist: String = "",
    val title: String = "",
    val album: String = "",
    val year: Int? = null,
    val durationMs: Long = 0,
    val downloaded: Boolean = false,
)

fun Track.toSmartItem(downloaded: Boolean) = SmartItem(
    key = id,
    artist = artists.firstOrNull()?.name.orEmpty(),
    title = title,
    album = albums.firstOrNull()?.title.orEmpty(),
    year = albums.firstOrNull()?.year,
    durationMs = durationMs ?: 0,
    downloaded = downloaded,
)

@Serializable
data class Rules(
    val name: String = "Новый плейлист",
    val artist: String? = null,
    val text: String? = null,
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    val minDurationSec: Int? = null,
    val maxDurationSec: Int? = null,
    val neverPlayed: Boolean = false,
    val minPlays: Int? = null,
    val notPlayedDays: Int? = null,
    val downloadedOnly: Boolean = false,
    /** original | mostPlayed | leastRecent | random */
    val sort: String = "original",
    val limit: Int? = null,
)

@Serializable
data class ArtistStat(val artist: String = "", val plays: Int = 0, val playedMs: Long = 0)

@Serializable
data class TrackStat(val key: String = "", val plays: Int = 0)

@Serializable
data class Summary(
    val totalPlays: Int = 0,
    val totalMs: Long = 0,
    val playsWeek: Int = 0,
    val playsMonth: Int = 0,
    val playedTracks: Int = 0,
    val since: Long = 0,
    val topArtists: List<ArtistStat> = emptyList(),
    val topTracks: List<TrackStat> = emptyList(),
)

/** Трек для поиска совпадения: импорт CSV/M3U и перенос плейлистов между сервисами. */
@Serializable
data class Wanted(val artist: String = "", val title: String = "", val durationMs: Long = 0)

/** Строка экспорта: поля SmartItem + location (путь к файлу или ссылка). */
@Serializable
data class ExportItem(
    val key: String,
    val artist: String,
    val title: String,
    val album: String,
    val year: Int? = null,
    val durationMs: Long,
    val downloaded: Boolean,
    val location: String,
)

@Serializable
data class PlaylistCover(
    val type: String? = null,
    val uri: String? = null,
    val itemsUri: List<String> = emptyList(),
)

@Serializable
data class Owner(val uid: String = "", val login: String? = null, val name: String? = null)

@Serializable
data class PlaylistItem(val id: String = "", val track: Track? = null)

@Serializable
data class Playlist(
    val uid: String = "",
    val kind: String = "",
    val title: String = "",
    val description: String? = null,
    val trackCount: Int? = null,
    val durationMs: Long? = null,
    val cover: PlaylistCover? = null,
    val ogImage: String? = null,
    val owner: Owner? = null,
    val tracks: List<PlaylistItem> = emptyList(),
)

@Serializable
data class Block<T>(val total: Long = 0, val results: List<T> = emptyList())

@Serializable
data class SearchResult(
    val text: String = "",
    val misspellCorrected: Boolean = false,
    val misspellResult: String? = null,
    val tracks: Block<Track>? = null,
    val albums: Block<Album>? = null,
    val artists: Block<Artist>? = null,
    val playlists: Block<Playlist>? = null,
)

@Serializable
data class ArtistBrief(
    val artist: Artist = Artist(),
    val albums: List<Album> = emptyList(),
    val alsoAlbums: List<Album> = emptyList(),
    val popularTracks: List<Track> = emptyList(),
    val similarArtists: List<Artist> = emptyList(),
)

@Serializable
data class SequenceItem(val track: Track = Track(), val liked: Boolean = false)

@Serializable
data class StationTracks(val batchId: String = "", val sequence: List<SequenceItem> = emptyList())

@Serializable
data class StationInfo(
    val id: String = "",
    val name: String = "",
    val iconUri: String? = null,
    val color: String? = null,
    /** genre, mood, activity, epoch, micro-genre, … */
    val kind: String? = null,
)

@Serializable
data class Account(
    val uid: String = "",
    val login: String? = null,
    val displayName: String? = null,
    val fullName: String? = null,
)

@Serializable
data class Plus(val hasPlus: Boolean = false)

@Serializable
data class LinkList(val title: String = "", val items: List<Wanted> = emptyList())

/** Итог переноса: сколько было, сколько перенесено, что не нашлось. */
data class TransferResult(val total: Int, val added: Int, val missing: List<String>)

@Serializable
data class AccountStatus(val account: Account = Account(), val plus: Plus? = null)

@Serializable
data class Lyrics(val synced: Boolean = false, val text: String = "")

/** Запись офлайн-загрузки (индекс хранится в filesDir/downloads/index.json). */
@Serializable
data class Downloaded(
    val track: Track,
    val file: String,
    val cover: String? = null,
    val size: Long = 0,
    val added: Long = 0,
    val lyrics: Lyrics? = null,
    val place: Place = Place.Device,
)

/** Где лежит файл: в папке пользователя, в приложении по его выбору или застрял там, потому что записать не вышло. */
enum class Place { Device, App, Stuck }

// ---------- помощники ----------

/** Адреса обложек приходят как `avatars.yandex.net/.../%%` — подставляем размер. */
fun coverUrl(uri: String?, size: Int = 200): String? =
    uri?.takeIf { it.isNotBlank() }?.let { if (it.startsWith("http")) it else "https://" + it.replace("%%", "${size}x$size") }

fun Track.coverUrl(size: Int = 200) = coverUrl(coverUri ?: albums.firstOrNull()?.coverUri, size)
fun Album.coverUrl(size: Int = 200) = coverUrl(coverUri, size)
fun Artist.coverUrl(size: Int = 200) = coverUrl(cover?.uri ?: ogImage, size)
fun Playlist.coverUrl(size: Int = 200) = coverUrl(cover?.uri ?: cover?.itemsUri?.firstOrNull() ?: ogImage, size)

val Track.artistNames get() = artists.joinToString(", ") { it.name }

/** «trackId:albumId» — формат, который ждёт обратная связь волны. */
val Track.key get() = albums.firstOrNull()?.id?.let { "$id:$it" } ?: id

val Track.playable get() = available != false

fun Playlist.trackList() = tracks.mapNotNull { it.track }

fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s / 60) % 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

fun fmtSize(bytes: Long): String = when {
    bytes < 1024 * 1024 -> "${bytes / 1024} КБ"
    bytes < 1024L * 1024 * 1024 -> "%.1f МБ".format(bytes / 1048576.0)
    else -> "%.2f ГБ".format(bytes / 1073741824.0)
}

// ---------- VK Музыка (поля как в API VK, snake_case) ----------

@Serializable
data class VkThumb(val photo_300: String? = null, val photo_600: String? = null, val photo_1200: String? = null)

@Serializable
data class VkAlbum(val id: Long = 0, val owner_id: Long = 0, val title: String = "", val thumb: VkThumb? = null)

@Serializable
data class VkAudio(
    val id: Long = 0,
    val owner_id: Long = 0,
    val artist: String = "",
    val title: String = "",
    val duration: Long = 0,
    val url: String = "",
    val access_key: String? = null,
    val album: VkAlbum? = null,
)

@Serializable
data class VkPlaylist(
    val id: Long = 0,
    val owner_id: Long = 0,
    val title: String = "",
    val description: String = "",
    val count: Int = 0,
    val access_key: String? = null,
    val photo: VkThumb? = null,
    val thumbs: List<VkThumb> = emptyList(),
) {
    val cover get() = (photo ?: thumbs.firstOrNull())?.let { it.photo_300 ?: it.photo_600 }
}

@Serializable
data class VkUser(val id: Long = 0, val first_name: String = "", val last_name: String = "", val photo_100: String? = null) {
    val name get() = "$first_name $last_name".trim()
}

@Serializable
data class VkItems<T>(val count: Int = 0, val items: List<T> = emptyList())

@Serializable
data class VkCatalogBlock(val title: String = "", val audios: List<VkAudio> = emptyList(), val playlists: List<VkPlaylist> = emptyList())

fun VkAudio.fullId() = if (access_key.isNullOrEmpty()) "${owner_id}_$id" else "${owner_id}_${id}_$access_key"

fun VkAudio.toTrack(): Track {
    val img = album?.thumb?.let { it.photo_600 ?: it.photo_300 ?: it.photo_1200 }
    return Track(
        id = "vk:${owner_id}_$id",
        title = title,
        durationMs = duration * 1000,
        artists = if (artist.isNotBlank()) listOf(Artist(name = artist)) else emptyList(),
        albums = album?.title?.takeIf { it.isNotBlank() }?.let { listOf(Album(title = it, coverUri = img)) } ?: emptyList(),
        coverUri = img,
        source = "vk",
        vkId = fullId(),
    )
}

// ---------- SoundCloud (sc-core) ----------

@Serializable
data class ScPlaylist(
    val id: Long = 0,
    val title: String = "",
    val author: String = "",
    val count: Int = 0,
    val cover: String? = null,
    val tracks: List<Track> = emptyList(),
)

@Serializable
data class ScUser(
    val id: Long = 0,
    val name: String = "",
    val avatar: String? = null,
    val link: String = "",
    val likes: Int = 0,
    val playlists: Int = 0,
)

/** Что нашлось по ссылке: kind = user | playlist | track. */
@Serializable
data class ScResolved(val kind: String = "", val user: ScUser? = null, val playlist: ScPlaylist? = null, val track: Track? = null)
