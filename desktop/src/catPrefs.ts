import { useSyncExternalStore } from "react";
import cats from "../../shared/cats.json";
import { api } from "./api";

export interface Hat {
  id: string;
  name: string;
  map: string[];
  /** На сколько строк ниже макушки (наушники, шлем). */
  down?: number;
  /** Награда: сколько часов музыки или ночей подряд нужно. */
  hours?: number;
  nights?: number;
  /** Название скрыто, пока не открыта. */
  secret?: boolean;
}

/** Карты питомцев и палитры — общий файл shared/cats.json (тот же читает Android). */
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
    /** Группа в выборе: только у секретных. */
    group?: string;
    /** Открывается секретным кодом. */
    locked?: boolean;
    /** Свои цвета — выбор цвета на него не действует. */
    fixedColors?: boolean;
  }[];
  /** Секретные коды: в файле только SHA-256, сам код не хранится. */
  codes?: { hash: string; unlocks: string[]; title: string }[];
  emotions: { id: string; name: string }[];
  hats: Hat[];
  /** Старые виды котика → общий котик с эмоцией или шапкой. */
  moved: Record<string, { style: string; emotion?: string; hat?: string }>;
  movedEmotions: Record<string, string>;
};

export interface CatPrefs {
  style: string;
  color: string;
  emotion?: string;
  hat?: string;
  /** Открытое кодами и наградами, например "style:furry", "hat:top". */
  unlocked?: string[];
  /** Реагирует на музыку. Нет поля — да. */
  live?: boolean;
  /** Сидит на волне главной; нет поля — да. */
  wave?: boolean;
}

const KEY = "cat_prefs";
let prefs: CatPrefs = { style: "cat", color: "violet" };
const listeners = new Set<() => void>();

// Значение из базы приложения (если не получилось — остаётся по умолчанию).
api
  .getSetting(KEY)
  .then((v) => {
    if (v) {
      prefs = migrate({ ...prefs, ...JSON.parse(v) });
      listeners.forEach((l) => l());
    }
  })
  .catch(() => {})
  .then(() => window.setTimeout(() => void checkHats(), 4000));

function migrate(p: CatPrefs): CatPrefs {
  const m = CATS.moved[p.style];
  const emotion = CATS.movedEmotions[p.emotion ?? ""] ?? p.emotion;
  if (!m) return { ...p, emotion };
  const plain = !emotion || emotion === "normal";
  return { ...p, style: m.style, emotion: plain ? (m.emotion ?? emotion) : emotion, hat: m.hat && (p.hat ?? "none") === "none" ? m.hat : p.hat };
}

// ---------- шапки за музыку ----------

/** Наслушано: [секунд, ночей подряд]. */
let listened: [number, number] = [0, 0];
let fresh: Hat[] = [];

export const isPrize = (h: Hat) => !!(h.hours || h.nights);
export const hatOpen = (h: Hat, p: CatPrefs = prefs) => !isPrize(h) || opened("hat:" + h.id, p);
/** «all» — код, открывающий сразу всё, в том числе то, что появится позже. */
const opened = (key: string, p: CatPrefs) => !!p.unlocked?.some((u) => u === key || u === "all");
export const getListened = () => listened;

/** Считает часы и открывает заработанные шапки. Открытое остаётся навсегда. */
export async function checkHats() {
  try {
    listened = await api.listened();
  } catch {
    return;
  }
  const won = CATS.hats.filter((h) => !hatOpen(h) && ((h.hours && listened[0] >= h.hours * 3600) || (h.nights && listened[1] >= h.nights)));
  if (won.length) {
    fresh = [...fresh, ...won];
    setCatPrefs({ unlocked: [...(prefs.unlocked ?? []), ...won.map((h) => "hat:" + h.id)] });
  } else listeners.forEach((l) => l());
}

/** Только что открытые шапки — для уведомления. */
export const useFreshHats = () =>
  useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => fresh,
  );
export function hideFreshHats() {
  fresh = [];
  listeners.forEach((l) => l());
}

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
  return !!s && (!s.locked || opened(`style:${id}`, p));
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
