import { scCall, scImage } from "./scNet";
import { invoke } from "@tauri-apps/api/core";

// Типы зеркалят ym-core/src/models.rs (serde camelCase).
export interface Artist {
  id: string;
  name: string;
  cover?: { uri?: string | null } | null;
  ogImage?: string | null;
  genres: string[];
}

export interface Album {
  id: string;
  title: string;
  version?: string | null;
  year?: number | null;
  coverUri?: string | null;
  artists: Artist[];
  trackCount?: number | null;
  genre?: string | null;
  type?: string | null;
  volumes?: Track[][] | null;
}

export interface Track {
  id: string;
  title: string;
  version?: string | null;
  durationMs?: number | null;
  artists: Artist[];
  albums: Album[];
  coverUri?: string | null;
  available?: boolean | null;
  contentWarning?: string | null;
  lyricsInfo?: { hasAvailableSyncLyrics: boolean; hasAvailableTextLyrics: boolean } | null;
  /** Откуда трек. Нет поля — Яндекс Музыка. */
  source?: "yandex" | "local" | "vk" | "sc" | "sp";
  /** VK: полный id «owner_id_id[_access_key]» для audio.getById. */
  vkId?: string;
  /** Путь к файлу для своих локальных треков. */
  file?: string;
  /** Обложка из тегов локального файла. */
  localCover?: string | null;
  /** SoundCloud и Spotify: страница трека. */
  link?: string | null;
  /** SoundCloud отдаёт только 30-секундный отрывок. */
  preview?: boolean;
  /** Тот же трек в других сервисах и файлах (склеенная строка списка, см. dupes.ts). */
  also?: Track[];
}

/** Как сохранять скачанное (src-tauri/src/downloads.rs). */
export interface DownloadOptions {
  /** null — «Музыка\\Sonora». */
  folder: string | null;
  pattern: "artistTitle" | "titleArtist" | "title";
  byArtist: boolean;
  tags: boolean;
  /** Кнопка «Скачать» хранит треки только внутри приложения. */
  inApp: boolean;
  /** Действующая папка — для показа. */
  current: string;
}

/** Свой файл из папки (sonora-core/src/library.rs). */
export interface LocalTrack {
  key: string;
  file: string;
  title: string;
  artist: string;
  album: string;
  year?: number | null;
  durationMs: number;
  cover?: string | null;
}

/** Кандидат своей волны (sonora-core/src/wave.rs). */
export interface Candidate {
  key: string;
  artist: string;
  liked: boolean;
}

export function localToTrack(l: LocalTrack): Track {
  return {
    id: l.key,
    title: l.title,
    durationMs: l.durationMs,
    artists: l.artist ? [{ id: "", name: l.artist, genres: [] }] : [],
    albums: l.album ? [{ id: "", title: l.album, year: l.year, artists: [] }] : [],
    source: "local",
    file: l.file,
    localCover: l.cover,
  };
}

export const isLocal = (t: Track) => t.source === "local";
export const isVk = (t: Track) => t.source === "vk" || t.id.startsWith("vk:");
export const isSc = (t: Track) => t.source === "sc" || t.id.startsWith("sc:");
export const isSp = (t: Track) => t.source === "sp" || t.id.startsWith("sp:");
export const isYa = (t: Track) => !isLocal(t) && !isVk(t) && !isSc(t) && !isSp(t);
/** Можно ли скачать: SoundCloud и Spotify сохранять треки не разрешают. */
export const canDownload = (t: Track) => t.available !== false && !isLocal(t) && !isSc(t) && !isSp(t);

// ---------- Spotify (shared/spotify-bridge.js) ----------

export interface SpUser {
  id: string;
  name: string;
  avatar?: string | null;
  premium: boolean;
  /** Умеет ли это устройство играть защищённый звук Spotify. */
  sound: boolean;
}
export interface SpList {
  uri: string;
  kind: "playlist" | "album";
  title: string;
  author: string;
  cover?: string | null;
}
export interface SpFull extends SpList {
  tracks: Track[];
}
export interface SpFound {
  tracks: Track[];
  lists: SpList[];
}
/** События проигрывания из окна Spotify. */
export type SpPlayback =
  | { t: "state"; id: string; ad: boolean; began: boolean; paused: boolean; buffering: boolean; ms: number; duration: number }
  | { t: "ended"; id: string }
  | { t: "error"; id: string; text: string };

// ---------- SoundCloud (sc-core) ----------

export interface ScPlaylist {
  id: number;
  title: string;
  author: string;
  count: number;
  cover?: string | null;
  tracks?: Track[];
}
export interface ScUser {
  id: number;
  name: string;
  avatar?: string | null;
  link: string;
  likes: number;
  playlists: number;
}
export interface ScResolved {
  kind: "user" | "playlist" | "track";
  user?: ScUser;
  playlist?: ScPlaylist;
  track?: Track;
}
/** У треков SoundCloud нет альбомов — дополняем до общего вида. */
const scTracks = (l: Track[]) => l.map((t) => ({ ...t, albums: [] }));

// ---------- VK Музыка (vk-core) ----------

export interface VkThumb {
  photo_300?: string | null;
  photo_600?: string | null;
  photo_1200?: string | null;
}
export interface VkAudio {
  id: number;
  owner_id: number;
  artist: string;
  title: string;
  duration: number;
  url: string;
  access_key?: string | null;
  album?: { id: number; owner_id: number; title: string; access_key?: string | null; thumb?: VkThumb | null } | null;
}
export interface VkPlaylist {
  id: number;
  owner_id: number;
  title: string;
  description: string;
  count: number;
  access_key?: string | null;
  photo?: VkThumb | null;
  thumbs: VkThumb[];
}
export interface VkUser {
  id: number;
  first_name: string;
  last_name: string;
  photo_100?: string | null;
}
export interface VkItems<T> {
  count: number;
  items: T[];
}
export interface VkCatalogBlock {
  title: string;
  audios: VkAudio[];
  playlists: VkPlaylist[];
}

export function vkFullId(a: { owner_id: number; id: number; access_key?: string | null }) {
  return a.access_key ? `${a.owner_id}_${a.id}_${a.access_key}` : `${a.owner_id}_${a.id}`;
}

export function vkToTrack(a: VkAudio): Track {
  const th = a.album?.thumb;
  const img = th?.photo_600 ?? th?.photo_300 ?? th?.photo_1200 ?? null;
  return {
    id: `vk:${a.owner_id}_${a.id}`,
    title: a.title,
    durationMs: a.duration * 1000,
    artists: a.artist ? [{ id: "", name: a.artist, genres: [] }] : [],
    albums: a.album?.title ? [{ id: "", title: a.album.title, artists: [], coverUri: img }] : [],
    coverUri: img,
    source: "vk",
    vkId: vkFullId(a),
  };
}

export function vkPlaylistCover(p: VkPlaylist) {
  const t = p.photo ?? p.thumbs[0];
  return t?.photo_300 ?? t?.photo_600 ?? undefined;
}

// ---------- этап 2: умные плейлисты, статистика, экспорт (sonora-core) ----------

export interface SmartItem {
  key: string;
  artist: string;
  title: string;
  album: string;
  year?: number | null;
  durationMs: number;
  downloaded: boolean;
}

export type SortBy = "original" | "mostPlayed" | "leastRecent" | "random";

export interface Rules {
  name: string;
  artist?: string | null;
  text?: string | null;
  yearFrom?: number | null;
  yearTo?: number | null;
  minDurationSec?: number | null;
  maxDurationSec?: number | null;
  neverPlayed: boolean;
  minPlays?: number | null;
  notPlayedDays?: number | null;
  downloadedOnly: boolean;
  sort: SortBy;
  limit?: number | null;
}

export const emptyRules = (name = "Новый плейлист"): Rules => ({
  name,
  neverPlayed: false,
  downloadedOnly: false,
  sort: "original",
});

export interface Summary {
  totalPlays: number;
  totalMs: number;
  playsWeek: number;
  playsMonth: number;
  playedTracks: number;
  since: number;
  topArtists: { artist: string; plays: number; playedMs: number }[];
  topTracks: { key: string; plays: number }[];
}

/** Трек для поиска совпадения: импорт CSV/M3U и перенос плейлистов (с длительностью — точнее). */
export interface Wanted {
  artist: string;
  title: string;
  durationMs?: number;
}

export function toSmartItem(t: Track, downloaded: boolean): SmartItem {
  return {
    key: t.id,
    artist: t.artists[0]?.name ?? "",
    title: t.title,
    album: t.albums[0]?.title ?? "",
    year: t.albums[0]?.year ?? null,
    durationMs: t.durationMs ?? 0,
    downloaded,
  };
}

export interface Playlist {
  uid: string;
  kind: string;
  title: string;
  description?: string | null;
  trackCount?: number | null;
  durationMs?: number | null;
  cover?: { type?: string | null; uri?: string | null; itemsUri: string[] } | null;
  ogImage?: string | null;
  owner?: { uid: string; login?: string | null; name?: string | null } | null;
  playlistUuid?: string | null;
  tracks: { id: string; track?: Track | null }[];
}

export interface Block<T> {
  total: number;
  results: T[];
}

export interface SearchResult {
  text: string;
  misspellCorrected: boolean;
  misspellResult?: string | null;
  best?: { type: string; result: unknown } | null;
  tracks?: Block<Track> | null;
  albums?: Block<Album> | null;
  artists?: Block<Artist> | null;
  playlists?: Block<Playlist> | null;
}

export interface ArtistBrief {
  artist: Artist;
  albums: Album[];
  alsoAlbums: Album[];
  popularTracks: Track[];
  similarArtists: Artist[];
}

export interface StationTracks {
  batchId: string;
  sequence: { track: Track; liked: boolean }[];
}

export interface StationInfo {
  id: string;
  name: string;
  iconUri?: string | null;
  color?: string | null;
  /** genre, mood, activity, epoch, micro-genre, … */
  kind?: string | null;
}

export interface AccountStatus {
  account: { uid: string; login?: string | null; displayName?: string | null; fullName?: string | null };
  plus?: { hasPlus: boolean } | null;
}

export interface Lyrics {
  synced: boolean;
  text: string;
}

export interface Downloaded {
  track: Track;
  file: string;
  cover?: string | null;
  size: number;
  added: number;
  lyrics?: Lyrics | null;
  /** device — файл в папке пользователя; app — только в приложении; stuck — не удалось вынести в папку. */
  place: "device" | "app" | "stuck";
}

export const api = {
  account: () => invoke<AccountStatus | null>("account"),
  loginWithToken: (token: string) => invoke<AccountStatus>("login_with_token", { token }),
  openLoginWindow: () => invoke<void>("open_login_window"),
  logout: () => invoke<void>("logout"),

  likedIds: () => invoke<string[]>("liked_ids"),
  likedTracks: () => invoke<Track[]>("liked_tracks"),
  setTrackLike: (id: string, like: boolean) => invoke<void>("set_track_like", { id, like }),
  setLike: (kind: "album" | "artist" | "playlist", id: string, like: boolean) =>
    invoke<void>("set_like", { kind, id, like }),
  dislikeTrack: (id: string) => invoke<void>("dislike_track", { id }),
  likedAlbums: () => invoke<Album[]>("liked_albums"),
  likedArtists: () => invoke<Artist[]>("liked_artists"),
  likedPlaylists: () => invoke<Playlist[]>("liked_playlists"),

  myPlaylists: () => invoke<Playlist[]>("my_playlists"),
  playlist: (owner: string, kind: string) => invoke<Playlist>("playlist", { owner, kind }),
  createPlaylist: (title: string) => invoke<Playlist>("create_playlist", { title }),
  renamePlaylist: (kind: string, title: string) => invoke<Playlist>("rename_playlist", { kind, title }),
  deletePlaylist: (kind: string) => invoke<void>("delete_playlist", { kind }),
  playlistAddTrack: (kind: string, track: Track) => invoke<Playlist>("playlist_add_track", { kind, track }),
  playlistRemoveTrack: (kind: string, index: number) =>
    invoke<Playlist>("playlist_remove_track", { kind, index }),

  search: (text: string, kind = "all", page = 0) => invoke<SearchResult>("search", { text, kind, page }),
  searchSuggest: (part: string) => invoke<string[]>("search_suggest", { part }),
  album: (id: string) => invoke<Album>("album", { id }),
  artist: (id: string) => invoke<ArtistBrief>("artist", { id }),
  artistTracks: (id: string, page = 0) => invoke<Track[]>("artist_tracks", { id, page }),
  artistAlbums: (id: string, page = 0) => invoke<Album[]>("artist_albums", { id, page }),
  similarTracks: (id: string) => invoke<Track[]>("similar_tracks", { id }),
  personalPlaylists: () => invoke<Playlist[]>("personal_playlists"),
  chart: () => invoke<Playlist>("chart"),
  newReleases: () => invoke<Album[]>("new_releases"),
  newPlaylists: () => invoke<Playlist[]>("new_playlists"),

  stations: () => invoke<StationInfo[]>("stations"),
  stationsAll: () => invoke<StationInfo[]>("stations_all"),
  stationTracks: (station: string, queue: string | null) =>
    invoke<StationTracks>("station_tracks", { station, queue }),
  stationFeedback: (
    station: string,
    batchId: string | null,
    kind: "radioStarted" | "trackStarted" | "trackFinished" | "skip",
    trackId: string | null,
    playedSeconds: number | null,
  ) => invoke<void>("station_feedback", { station, batchId, kind, trackId, playedSeconds }),

  trackUrl: (id: string, maxKbps = 0) => invoke<string>("track_url", { id, maxKbps }),
  lyrics: (id: string) => invoke<Lyrics | null>("lyrics", { id }),

  downloadsList: () => invoke<Downloaded[]>("downloads_list"),
  /** inApp: true — только в приложении, false — файлом, не задано — как в настройках. */
  downloadTrack: (track: Track, inApp?: boolean) =>
    isVk(track)
      ? invoke<Downloaded>("vk_download", { track, fullId: track.vkId, cover: track.coverUri ?? null, inApp: inApp ?? null })
      : invoke<Downloaded>("download_track", { track, inApp: inApp ?? null }),
  vkAccount: () => invoke<VkUser | null>("vk_account"),
  vkOpenLogin: () => invoke<void>("vk_open_login"),
  vkLogout: () => invoke<void>("vk_logout"),
  vkMy: () => invoke<VkAudio[]>("vk_my"),
  vkSearch: (q: string, offset = 0) => invoke<VkItems<VkAudio>>("vk_search", { q, offset }),
  ymFind: (artist: string, title: string, durationMs: number) => invoke<Track | null>("ym_find", { artist, title, durationMs }),
  vkFind: (artist: string, title: string, durationMs: number) => invoke<VkAudio | null>("vk_find", { artist, title, durationMs }),
  scFind: (artist: string, title: string, durationMs: number) => scCall<Track | null>("sc_find", { artist, title, durationMs }),
  netOk: () => invoke<boolean>("net_ok"),
  vkPlaylists: () => invoke<VkItems<VkPlaylist>>("vk_playlists"),
  vkPlaylist: (ownerId: number, playlistId: number, accessKey?: string | null) =>
    invoke<VkItems<VkAudio>>("vk_playlist", { ownerId, playlistId, accessKey: accessKey ?? null }),
  vkCatalog: () => invoke<VkCatalogBlock[]>("vk_catalog"),
  vkMix: () => invoke<VkAudio[]>("vk_mix"),
  vkSimilar: (target: string) => invoke<VkAudio[]>("vk_similar", { target }),
  vkAdd: (ownerId: number, id: number, accessKey?: string | null) =>
    invoke<number>("vk_add", { ownerId, id, accessKey: accessKey ?? null }),
  vkDelete: (ownerId: number, id: number) => invoke<number>("vk_delete", { ownerId, id }),
  scSearch: (q: string) => scCall<Track[]>("sc_search", { q }).then(scTracks),
  scSearchPlaylists: (q: string) => scCall<ScPlaylist[]>("sc_search_playlists", { q }),
  scRelated: (id: string) => scCall<Track[]>("sc_related", { id }).then(scTracks),
  scResolve: (link: string) => scCall<ScResolved>("sc_resolve", { link }).then((r) => (r.track ? { ...r, track: { ...r.track, albums: [] } } : r)),
  scLikes: (userId: number) => scCall<Track[]>("sc_likes", { userId }).then(scTracks),
  scPlaylists: (userId: number) => scCall<ScPlaylist[]>("sc_playlists", { userId }),
  scPlaylist: (id: number) => scCall<ScPlaylist>("sc_playlist", { id }).then((p) => ({ ...p, tracks: scTracks(p.tracks ?? []) })),
  scFile: (id: string) => scCall<string>("sc_file", { id }),
  vkFile: (fullId: string) => invoke<string>("vk_file", { fullId }),
  deleteDownload: (id: string) => invoke<void>("delete_download", { id }),
  deleteAllDownloads: () => invoke<void>("delete_all_downloads"),

  downloadOptions: () => invoke<DownloadOptions>("download_options"),
  setDownloadOptions: (options: Omit<DownloadOptions, "current">) => invoke<DownloadOptions>("set_download_options", { options }),
  rearrangeDownloads: () => invoke<[number, number]>("rearrange_downloads"),
  unstickDownloads: () => invoke<[number, number]>("unstick_downloads"),
  downloadToDevice: (id: string) => invoke<Downloaded>("download_to_device", { id }),
  revealDownload: (id: string) => invoke<void>("reveal_download", { id }),
  copyDownload: (id: string) => invoke<void>("copy_download", { id }),
  openDownloadsFolder: () => invoke<void>("open_downloads_folder"),

  historyAdd: (key: string, track: Track) => invoke<void>("history_add", { key, track: JSON.stringify({ ...track, also: undefined }) }),
  history: (limit = 200) => invoke<{ key: string; track: string; at: number; count: number }[]>("history", { limit }),
  historyClear: () => invoke<void>("history_clear"),
  recordPlay: (key: string, playedMs: number, durationMs: number) =>
    invoke<void>("record_play", { key, playedMs: Math.round(playedMs), durationMs: Math.round(durationMs) }),
  localFolders: () => invoke<string[]>("local_folders"),
  setLocalFolders: (list: string[]) => invoke<void>("set_local_folders", { list }),
  localScan: () => invoke<LocalTrack[]>("local_scan"),
  waveNext: (pool: Candidate[], seed: string | null, session: string[], count: number) =>
    invoke<string[]>("wave_next", { pool, seed, session, count }),
  similarBackfill: (ids: string[], limit: number) => invoke<number>("similar_backfill", { ids, limit }),

  tracksByIds: (ids: string[]) => invoke<Track[]>("tracks_by_ids", { ids }),
  smartApply: (items: SmartItem[], rules: Rules) => invoke<string[]>("smart_apply", { items, rules }),
  onRepeat: (days: number, limit: number) => invoke<{ track: string; plays: number }[]>("on_repeat", { days, limit }),
  dupeGroups: (items: { key: string; src: string; artist: string; title: string; durationMs: number }[]) => invoke<number[][]>("dupe_groups", { items }),
  smartPresets: () => invoke<Rules[]>("smart_presets"),
  listened: () => invoke<[number, number]>("listened"),
  listenStats: (items: SmartItem[]) => invoke<Summary>("listen_stats", { items }),
  exportList: (path: string, format: "csv" | "m3u", items: (SmartItem & { location: string })[]) =>
    invoke<void>("export_list", { path, format, items }),
  importParse: (path: string) => invoke<Wanted[]>("import_parse", { path }),
  getSetting: (name: string) => invoke<string | null>("get_setting", { name }),
  setSetting: (name: string, value: string) => invoke<void>("set_setting", { name, value }),
  transferToVk: (owner: string, kind: string) => invoke<TransferResult>("transfer_to_vk", { owner, kind }),
  transferVkToYandex: (ownerId: number, playlistId: number | null, accessKey: string | null | undefined, title: string) =>
    invoke<TransferResult>("transfer_vk_to_yandex", { ownerId, playlistId, accessKey: accessKey ?? null, title }),
  vkQrStart: () => invoke<{ authUrl: string; svg: string; login: string }>("vk_qr_start"),
  vkQrCheck: (login: string, code?: string) => invoke<{ status: string; info?: string }>("vk_qr_check", { login, code: code ?? null }),
  linkRead: (url: string) => invoke<{ title: string; items: Wanted[] }>("link_read", { url }),
  importTracks: (target: "yandex" | "vk", title: string, items: Wanted[]) => invoke<TransferResult>("import_tracks", { target, title, items }),
};



export interface TransferResult {
  title: string;
  total: number;
  added: number;
  missing: string[];
}

export function fmtSize(bytes: number) {
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} КБ`;
  if (bytes < 1024 ** 3) return `${(bytes / 1024 ** 2).toFixed(1)} МБ`;
  return `${(bytes / 1024 ** 3).toFixed(2)} ГБ`;
}

// ---------- помощники ----------

/** Адреса обложек приходят как `avatars.yandex.net/.../%%` — подставляем размер. */
export function cover(uri: string | null | undefined, size = 200): string | undefined {
  if (!uri) return undefined;
  if (uri.startsWith("http")) return scImage(uri); // VK отдаёт полные адреса
  return "https://" + uri.replace("%%", `${size}x${size}`);
}

export function trackCover(t: Track, size = 200) {
  return cover(t.coverUri ?? t.albums[0]?.coverUri, size);
}

export function playlistCover(p: Playlist, size = 200) {
  return cover(p.cover?.uri ?? p.cover?.itemsUri?.[0] ?? p.ogImage, size);
}

export function artistCover(a: Artist, size = 200) {
  return cover(a.cover?.uri ?? a.ogImage, size);
}

export function artistNames(list: { name: string }[]) {
  return list.map((a) => a.name).join(", ");
}

export function fmtTime(sec: number) {
  if (!isFinite(sec) || sec < 0) sec = 0;
  const s = Math.floor(sec % 60);
  const m = Math.floor(sec / 60) % 60;
  const h = Math.floor(sec / 3600);
  const ss = String(s).padStart(2, "0");
  return h ? `${h}:${String(m).padStart(2, "0")}:${ss}` : `${m}:${ss}`;
}

/** «trackId:albumId» — формат, который ждёт обратная связь волны. */
export function trackKey(t: Track) {
  const album = t.albums[0]?.id;
  return album ? `${t.id}:${album}` : t.id;
}

export function playlistTracks(p: Playlist): Track[] {
  return p.tracks.map((i) => i.track).filter((t): t is Track => !!t);
}

export function errText(e: unknown) {
  return typeof e === "string" ? e : e instanceof Error ? e.message : JSON.stringify(e);
}
