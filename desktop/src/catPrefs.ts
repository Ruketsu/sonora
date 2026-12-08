import { useSyncExternalStore } from "react";
import cats from "../../shared/cats.json";
import { api } from "./api";

/** Карты котиков и палитры — общий файл shared/cats.json (тот же читает Android). */
export const CATS = cats as unknown as {
  fixed: Record<string, string>;
  palettes: { id: string; name: string; group?: string; P: string; L: string; D: string; O: string }[];
  styles: {
    id: string;
    name: string;
    map: string[];
    eyes: [number, number, string][];
    blink: [number, number][];
    /** Макушка: центр по x и верхняя строка головы — куда садится шапка. */
    head?: [number, number];
    /** Пиксели эмоций поверх глаз. */
    faces?: Record<string, [number, number, string][]>;
    /** Свои эмоции питомца (id и название); "-" в пикселях эмоции стирает пиксель. */
    moods?: { id: string; name: string }[];
    /** Группа в выборе стиля: Котики, Другие звери, Секретные. */
    group?: string;
    /** Открывается секретным кодом. */
    locked?: boolean;
    /** Свои цвета — выбор цвета на него не действует. */
    fixedColors?: boolean;
  }[];
  /** Секретные коды: в файле только SHA-256, сам код не хранится. */
  codes?: { hash: string; unlocks: string[]; title: string }[];
  emotions: { id: string; name: string }[];
  hats: { id: string; name: string; map: string[] }[];
};

export interface CatPrefs {
  style: string;
  color: string;
  emotion?: string;
  hat?: string;
  /** Открытое кодами, например "style:furry". */
  unlocked?: string[];
}

const KEY = "cat_prefs";
let prefs: CatPrefs = { style: "sit", color: "violet" };
const listeners = new Set<() => void>();

// Значение из базы приложения (если не получилось — остаётся по умолчанию).
api
  .getSetting(KEY)
  .then((v) => {
    if (v) {
      prefs = { ...prefs, ...JSON.parse(v) };
      listeners.forEach((l) => l());
    }
  })
  .catch(() => {});

export function useCatPrefs() {
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => prefs,
  );
}

export function setCatPrefs(patch: Partial<CatPrefs>) {
  prefs = { ...prefs, ...patch };
  listeners.forEach((l) => l());
  api.setSetting(KEY, JSON.stringify(prefs)).catch(() => {});
}

/** Доступен ли стиль: обычные — всегда, закрытые — после ввода кода. */
export function styleAvailable(id: string, p: CatPrefs = prefs) {
  const s = CATS.styles.find((x) => x.id === id);
  return !!s && (!s.locked || !!p.unlocked?.includes(`style:${id}`));
}

/** Ввод секретного кода. Возвращает название открытого или null, если код неверный. */
export async function redeemCode(code: string): Promise<string | null> {
  const clean = code.trim().toUpperCase();
  if (!clean) return null;
  const buf = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(clean));
  const hash = [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");
  const hit = CATS.codes?.find((c) => c.hash === hash);
  if (!hit) return null;
  const unlocked = [...new Set([...(prefs.unlocked ?? []), ...hit.unlocks])];
  const style = hit.unlocks.find((u) => u.startsWith("style:"))?.slice(6);
  setCatPrefs({ unlocked, ...(style ? { style } : {}) });
  return hit.title;
}
