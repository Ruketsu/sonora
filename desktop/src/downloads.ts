import { useSyncExternalStore } from "react";
import { convertFileSrc } from "@tauri-apps/api/core";
import { api, canDownload, Downloaded, errText, Track, trackCover } from "./api";

export type DlStatus = "queued" | "loading" | "error";

interface DlState {
  /** Скачанные треки по id. */
  done: Map<string, Downloaded>;
  /** Треки в очереди / в процессе / с ошибкой. */
  pending: Map<string, DlStatus>;
  lastError: string | null;
}

let state: DlState = { done: new Map(), pending: new Map(), lastError: null };
const listeners = new Set<() => void>();
function set(patch: Partial<DlState>) {
  state = { ...state, ...patch };
  listeners.forEach((l) => l());
}

export function useDownloads() {
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => state,
  );
}

export async function loadDownloads() {
  try {
    const list = await api.downloadsList();
    set({ done: new Map(list.map((d) => [d.track.id, d])) });
  } catch {
    /* пустой список */
  }
}

/** Все скачанные треки (для волны и «Медиатеки»). */
export function getDownloadedList(): Track[] {
  return [...state.done.values()].map((d) => d.track);
}

export function getDownloaded(id: string) {
  return state.done.get(id);
}

/** Адрес локального файла для <audio>/<img> через asset-протокол Tauri. */
export function localSrc(path: string) {
  return convertFileSrc(path);
}

export function localCover(t: Track): string | undefined {
  const d = state.done.get(t.id);
  return d?.cover ? convertFileSrc(d.cover) : undefined;
}

/** Обложка трека: локальная для скачанных (работает офлайн), иначе из сети. */
export function coverOf(t: Track, size = 200): string | undefined {
  if (t.localCover) return convertFileSrc(t.localCover);
  return localCover(t) ?? trackCover(t, size);
}

// ---------- очередь скачивания ----------

const PARALLEL = 3;
const queue: Track[] = [];
let running = 0;
/** Отменённые во время скачивания: файл удалим, как только загрузка закончится. */
const cancelled = new Set<string>();

function setPending(id: string, s: DlStatus | null) {
  const p = new Map(state.pending);
  if (s) p.set(id, s);
  else p.delete(id);
  set({ pending: p });
}

function pump() {
  while (running < PARALLEL && queue.length) {
    const t = queue.shift()!;
    running++;
    setPending(t.id, "loading");
    api
      .downloadTrack(t)
      .then((d) => {
        if (cancelled.delete(t.id)) {
          void api.deleteDownload(t.id).catch(() => {});
          return;
        }
        const done = new Map(state.done);
        done.set(t.id, d);
        set({ done });
        setPending(t.id, null);
      })
      .catch((e) => {
        if (cancelled.delete(t.id)) return;
        setPending(t.id, "error");
        set({ lastError: errText(e) });
      })
      .finally(() => {
        running--;
        pump();
      });
  }
}

/** Ставит треки в очередь скачивания (уже скачанные и недоступные пропускаются). */
export function download(tracks: Track[]) {
  for (const t of tracks) {
    if (!canDownload(t) || state.done.has(t.id)) continue;
    const s = state.pending.get(t.id);
    if (s === "queued" || s === "loading") continue;
    queue.push(t);
    setPending(t.id, "queued");
  }
  pump();
}

/** Прервать скачивание треков: из очереди убираем сразу, начатые — отбрасываем по окончании. */
export function cancelDownloads(ids: string[]) {
  const set_ = new Set(ids);
  for (let i = queue.length - 1; i >= 0; i--) if (set_.has(queue[i].id)) queue.splice(i, 1);
  const p = new Map(state.pending);
  for (const id of ids) {
    const s = p.get(id);
    if (s === "loading") cancelled.add(id);
    if (s === "queued" || s === "loading") p.delete(id);
  }
  set({ pending: p });
}

export function cancelQueued() {
  const p = new Map(state.pending);
  for (const t of queue) p.delete(t.id);
  queue.length = 0;
  set({ pending: p });
}

export async function removeDownload(id: string) {
  await api.deleteDownload(id);
  const done = new Map(state.done);
  done.delete(id);
  set({ done });
}

export async function removeAllDownloads() {
  cancelQueued();
  await api.deleteAllDownloads();
  set({ done: new Map(), pending: new Map() });
}

export function clearDlError() {
  set({ lastError: null });
}
