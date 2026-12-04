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
  source?: "yandex" | "local";
  /** Путь к файлу для своих локальных треков. */
  file?: string;
  /** Обложка из тегов локального файла. */
  localCover?: string | null;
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

export interface Wanted {
  artist: string;
  title: string;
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
  stationTracks: (station: string, queue: string | null) =>
    invoke<StationTracks>("station_tracks", { station, queue }),
  stationFeedback: (
    station: string,
    batchId: string | null,
    kind: "radioStarted" | "trackStarted" | "trackFinished" | "skip",
    trackId: string | null,
    playedSeconds: number | null,
  ) => invoke<void>("station_feedback", { station, batchId, kind, trackId, playedSeconds }),

  trackUrl: (id: string) => invoke<string>("track_url", { id }),
  lyrics: (id: string) => invoke<Lyrics | null>("lyrics", { id }),

  downloadsList: () => invoke<Downloaded[]>("downloads_list"),
  downloadTrack: (track: Track) => invoke<Downloaded>("download_track", { track }),
  deleteDownload: (id: string) => invoke<void>("delete_download", { id }),
  deleteAllDownloads: () => invoke<void>("delete_all_downloads"),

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
  smartPresets: () => invoke<Rules[]>("smart_presets"),
  listenStats: (items: SmartItem[]) => invoke<Summary>("listen_stats", { items }),
  exportList: (path: string, format: "csv" | "m3u", items: (SmartItem & { location: string })[]) =>
    invoke<void>("export_list", { path, format, items }),
  importParse: (path: string) => invoke<Wanted[]>("import_parse", { path }),
  getSetting: (name: string) => invoke<string | null>("get_setting", { name }),
  setSetting: (name: string, value: string) => invoke<void>("set_setting", { name, value }),
};

export function fmtSize(bytes: number) {
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} КБ`;
  if (bytes < 1024 ** 3) return `${(bytes / 1024 ** 2).toFixed(1)} МБ`;
  return `${(bytes / 1024 ** 3).toFixed(2)} ГБ`;
}

// ---------- помощники ----------

/** Адреса обложек приходят как `avatars.yandex.net/.../%%` — подставляем размер. */
export function cover(uri: string | null | undefined, size = 200): string | undefined {
  if (!uri) return undefined;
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
