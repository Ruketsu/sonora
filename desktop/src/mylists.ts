import { useSyncExternalStore } from "react";
import { api, isLocal, isSc, isSp, isVk, Track } from "./api";

/** Плейлисты Sonora: треки из любых сервисов и свои файлы вместе. Хранятся на этом устройстве. */
export interface MyList {
  id: string;
  title: string;
  /** Когда меняли, мс. */
  at: number;
  tracks: Track[];
}

const KEY = "my_playlists";
let lists: MyList[] = [];
let ready = false;
const listeners = new Set<() => void>();
const emit = () => listeners.forEach((l) => l());

const loaded = api
  .getSetting(KEY)
  .then((s) => {
    if (s) lists = JSON.parse(s) as MyList[];
    ready = true;
  })
  .catch(() => {})
  .then(emit);

async function save(next: MyList[]) {
  lists = next;
  emit();
  // Не прочитали старое — не затираем его.
  if (ready) await api.setSetting(KEY, JSON.stringify(lists));
}

export function useMyLists() {
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => lists,
  );
}

/** Без списка копий из других сервисов: в плейлисте хранится сам трек. */
const plain = (t: Track): Track => (t.also ? { ...t, also: undefined } : t);

const patch = (id: string, f: (l: MyList) => MyList) => save(lists.map((l) => (l.id === id ? { ...f(l), at: Date.now() } : l)));

export async function createList(title: string, tracks: Track[] = []) {
  await loaded;
  const id = Date.now().toString(36) + Math.random().toString(36).slice(2, 6);
  await save([{ id, title: title.trim() || "Новый плейлист", at: Date.now(), tracks: tracks.map(plain) }, ...lists]);
  return id;
}
/** Импорт: дописывает в плейлист с тем же названием, иначе создаёт новый. */
export async function importList(title: string, tracks: Track[]) {
  await loaded;
  const old = lists.find((l) => l.title.trim() === title.trim());
  if (!old) return createList(title, tracks);
  await patch(old.id, (l) => ({ ...l, tracks: [...l.tracks, ...tracks.filter((t) => !hasTrack(l, t))] }));
  return old.id;
}
export const renameList = (id: string, title: string) => patch(id, (l) => ({ ...l, title: title.trim() || l.title }));
export const removeList = (id: string) => save(lists.filter((l) => l.id !== id));
export const hasTrack = (l: MyList, t: Track) => l.tracks.some((x) => x.id === t.id);
/** Добавить или, если трек уже внутри, убрать. */
export const toggleInList = (id: string, t: Track) => patch(id, (l) => ({ ...l, tracks: hasTrack(l, t) ? l.tracks.filter((x) => x.id !== t.id) : [...l.tracks, plain(t)] }));
export const removeAt = (id: string, i: number) => patch(id, (l) => ({ ...l, tracks: l.tracks.filter((_, k) => k !== i) }));
export const moveTrack = (id: string, from: number, to: number) =>
  patch(id, (l) => {
    const tracks = [...l.tracks];
    tracks.splice(to, 0, ...tracks.splice(from, 1));
    return { ...l, tracks };
  });

export type SrcKey = "yandex" | "vk" | "sc" | "sp" | "file";
export const srcOf = (t: Track): SrcKey => (isLocal(t) ? "file" : isVk(t) ? "vk" : isSc(t) ? "sc" : isSp(t) ? "sp" : "yandex");
export const SRC_TAG: Record<SrcKey, [tag: string, name: string]> = { yandex: ["Я", "Яндекс"], vk: ["VK", "VK"], sc: ["SC", "SoundCloud"], sp: ["SP", "Spotify"], file: ["файл", "файлы"] };
/** Источники плейлиста в постоянном порядке. */
export const sourcesOf = (l: MyList) => (Object.keys(SRC_TAG) as SrcKey[]).filter((k) => l.tracks.some((t) => srcOf(t) === k));
