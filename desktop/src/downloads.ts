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
  /** Плашка «Сохранено…» после скачивания. */
  notice: Notice | null;
}

export interface Notice {
  title: string;
  text: string;
  /** Трек, чей файл можно показать; "folder" — открыть папку. */
  show?: string;
  /** Папка недоступна — предлагаем настройки. */
  fix?: boolean;
}

let state: DlState = { done: new Map(), pending: new Map(), lastError: null, notice: null };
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
    if (list.some((d) => d.place === "stuck")) void unstick();
  } catch {
    /* пустой список */
  }
}

/** Выносит в папку с музыкой треки, застрявшие внутри приложения. */
async function unstick() {
  const [ok] = await api.unstickDownloads().catch(() => [0, 0]);
  if (!ok) return;
  const list = await api.downloadsList();
  const o = await api.downloadOptions();
  set({ done: new Map(list.map((d) => [d.track.id, d])), notice: { title: `Вынес из приложения в папку: ${ok} тр.`, text: o.current, show: "folder" } });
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
/** Место, выбранное для трека в меню; нет записи — как в настройках. */
const places = new Map<string, boolean>();
/** Скачанное с момента, когда очередь была пуста, — для одной общей плашки. */
let batch: Downloaded[] = [];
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
      .downloadTrack(t, places.get(t.id))
      .then((d) => {
        if (cancelled.delete(t.id)) {
          void api.deleteDownload(t.id).catch(() => {});
          return;
        }
        const done = new Map(state.done);
        done.set(t.id, d);
        set({ done });
        setPending(t.id, null);
        batch.push(d);
      })
      .catch((e) => {
        if (cancelled.delete(t.id)) return;
        setPending(t.id, "error");
        set({ lastError: errText(e) });
      })
      .finally(() => {
        running--;
        places.delete(t.id);
        pump();
        if (!running && !queue.length) announce();
      });
  }
}

const dirOf = (file: string) => file.replace(/[\\/][^\\/]*$/, "");

/** Говорит, куда сохранилось: один трек — с путём, несколько — одной плашкой. */
function announce() {
  const got = batch;
  batch = [];
  if (!got.length) return;
  const one = got.length === 1 ? got[0] : null;
  const stuck = got.filter((d) => d.place === "stuck");
  if (stuck.length) {
    set({ notice: { title: "Не удалось записать в вашу папку", text: `${one ? "Трек остался" : `Треки (${stuck.length}) остались`} внутри Sonora. Проверьте папку в настройках загрузок.`, fix: true } });
    return;
  }
  const files = got.filter((d) => d.place === "device");
  if (!files.length) {
    set({ notice: { title: one ? "Скачано в приложение" : `Скачано в приложение: ${got.length} тр.`, text: one ? one.track.title : "Отдельных файлов на компьютере нет" } });
    return;
  }
  if (one) set({ notice: { title: "Сохранено на компьютер", text: one.file, show: one.track.id } });
  else void api.downloadOptions().then((o) => set({ notice: { title: `Сохранено на компьютер: ${files.length} тр.`, text: o.current, show: "folder" } }));
}

export function clearNotice() {
  set({ notice: null });
}

const fail = (e: unknown) => set({ lastError: errText(e) });

export function showFile(id: string) {
  void (id === "folder" ? api.openDownloadsFolder() : api.revealDownload(id)).catch(fail);
}

export function shareFile(id: string) {
  void api
    .copyDownload(id)
    .then(() => set({ notice: { title: "Файл скопирован", text: "Вставьте его в чат, письмо или папку: Ctrl + V", show: id } }))
    .catch(fail);
}

/** Трек из приложения становится обычным файлом. */
export function saveAsFile(id: string) {
  void api
    .downloadToDevice(id)
    .then((d) => {
      set({ done: new Map(state.done).set(id, d), notice: { title: "Сохранено на компьютер", text: dirOf(d.file), show: id } });
    })
    .catch(fail);
}

/** Ставит треки в очередь скачивания (уже скачанные и недоступные пропускаются). */
export function download(tracks: Track[], inApp?: boolean) {
  for (const t of tracks) {
    if (!canDownload(t) || state.done.has(t.id)) continue;
    const s = state.pending.get(t.id);
    if (s === "queued" || s === "loading") continue;
    if (inApp !== undefined) places.set(t.id, inApp);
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
