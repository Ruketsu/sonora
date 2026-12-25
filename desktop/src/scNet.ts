import { useSyncExternalStore } from "react";
import { convertFileSrc, invoke } from "@tauri-apps/api/core";

/**
 * Доступность SoundCloud: в некоторых сетях он закрыт. Пока закрыт, волна и очередь
 * обходятся без него, а не ждут каждый трек.
 */
export const SC_DOWN = "SoundCloud недоступен";
let down = false;
let checkedAt = 0;
const listeners = new Set<() => void>();

function setDown(v: boolean) {
  checkedAt = Date.now();
  if (down === v) return;
  down = v;
  listeners.forEach((l) => l());
}

/** Связь проверена и есть. Пока проверка не закончилась — волна начинает с других источников. */
export const scUsable = () => checkedAt > 0 && !down;
/** Недоступность проверена только что — пробовать снова незачем. */
export const scBlocked = () => down && Date.now() - checkedAt < 60_000;

export function useScDown() {
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => down,
  );
}

export async function scCheck() {
  setDown(!(await invoke<boolean>("sc_ping").catch(() => false)));
}

/** Перед волной: если раньше было закрыто, в фоне смотрим, не открылось ли. */
export function scRecheck() {
  if (down && !scBlocked()) void scCheck();
}

/** Каждый запрос к SoundCloud заодно обновляет статус связи. */
export async function scCall<T>(cmd: string, args: Record<string, unknown>): Promise<T> {
  try {
    const r = await invoke<T>(cmd, args);
    setDown(false);
    return r;
  } catch (e) {
    if (String(e).includes(SC_DOWN)) setDown(true);
    throw e;
  }
}

// ---------- свой прокси: через него идут только запросы, звук и обложки SoundCloud ----------

let proxy: string | null = null;
function setProxy(p: string | null) {
  proxy = p;
  listeners.forEach((l) => l());
}

/** «HTTP адрес:порт» или null. */
export function useScProxy() {
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => proxy,
  );
}

export async function scProxyInit() {
  setProxy(await invoke<string | null>("sc_proxy").catch(() => null));
}

/** Проверяет и включает прокси; пустая строка — выключить. */
export async function scSetProxy(text: string) {
  setProxy(await invoke<string | null>("sc_set_proxy", { text }));
  void scCheck();
}

/** Обложка SoundCloud при включённом прокси тоже грузится через него. */
export function scImage(url: string) {
  return proxy && /^https:\/\/[^/]+\.sndcdn\.com\//.test(url) ? convertFileSrc(url, "scimg") : url;
}
