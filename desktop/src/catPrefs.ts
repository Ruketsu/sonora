import { useSyncExternalStore } from "react";
import cats from "../../shared/cats.json";
import { api } from "./api";

/** Карты котиков и палитры — общий файл shared/cats.json (тот же читает Android). */
export const CATS = cats as unknown as {
  fixed: Record<string, string>;
  palettes: { id: string; name: string; P: string; L: string; D: string; O: string }[];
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
  }[];
  emotions: { id: string; name: string }[];
  hats: { id: string; name: string; map: string[] }[];
};

export interface CatPrefs {
  style: string;
  color: string;
  emotion?: string;
  hat?: string;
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
