import { useSyncExternalStore } from "react";
import { api, Track } from "./api";

/** «Не ставить такое»: треки и исполнители, которых волна обходит. Из альбомов и плейлистов не пропадают. */
export interface Blocked {
  tracks: { id: string; title: string; artist: string }[];
  artists: string[];
}

const KEY = "wave_blocked";
let state: Blocked = { tracks: [], artists: [] };
let ids = new Set<string>();
let songs = new Set<string>();
let names = new Set<string>();
const listeners = new Set<() => void>();

const low = (s: string) => s.trim().toLowerCase();
const song = (artist: string, title: string) => `${low(artist)}|${low(title)}`;
/** «Артист, Другой feat. Третий» — это и вся строка, и каждый по отдельности. */
const split = (n: string) => [n, ...n.split(/,|;| & | feat\.? | ft\.? /i)].map(low).filter(Boolean);

function apply(b: Blocked) {
  state = b;
  ids = new Set(b.tracks.map((t) => t.id));
  songs = new Set(b.tracks.map((t) => song(t.artist, t.title)));
  names = new Set(b.artists.map(low));
  listeners.forEach((l) => l());
}
function save(b: Blocked) {
  apply(b);
  api.setSetting(KEY, JSON.stringify(b)).catch(() => {});
}

api
  .getSetting(KEY)
  .then((s) => s && apply({ ...state, ...JSON.parse(s) }))
  .catch(() => {});

export function useBlocked() {
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => state,
  );
}

export function isBlocked(t: Track) {
  return ids.has(t.id) || songs.has(song(t.artists[0]?.name ?? "", t.title)) || t.artists.some((a) => split(a.name).some((n) => names.has(n)));
}

export function blockTrack(t: Track) {
  if (!ids.has(t.id)) save({ ...state, tracks: [{ id: t.id, title: t.title, artist: t.artists[0]?.name ?? "" }, ...state.tracks] });
}
export function blockArtist(name: string) {
  if (name.trim() && !names.has(low(name))) save({ ...state, artists: [name.trim(), ...state.artists] });
}
export const unblockTrack = (id: string) => save({ ...state, tracks: state.tracks.filter((t) => t.id !== id) });
export const unblockArtist = (name: string) => save({ ...state, artists: state.artists.filter((a) => a !== name) });
