import { useSyncExternalStore } from "react";
import { getCurrentWebview } from "@tauri-apps/api/webview";
import { api } from "./api";

/** Оформление: тема, акцентный цвет, масштаб интерфейса. Хранится в базе приложения. */
export type ThemeId = "dark" | "light" | "oled" | "system";

export interface UiPrefs {
  theme: ThemeId;
  accent: string;
  scale: number;
}

export const THEMES: { id: ThemeId; name: string }[] = [
  { id: "dark", name: "Тёмная" },
  { id: "light", name: "Светлая" },
  { id: "oled", name: "Чёрная (OLED)" },
  { id: "system", name: "Как в системе" },
];

export const ACCENTS: { id: string; name: string; color: string }[] = [
  { id: "violet", name: "Фиолетовый", color: "#8b6cff" },
  { id: "blue", name: "Синий", color: "#4f8cff" },
  { id: "teal", name: "Бирюзовый", color: "#22b8b0" },
  { id: "pink", name: "Розовый", color: "#ff5fa2" },
  { id: "orange", name: "Оранжевый", color: "#ff8a3d" },
  { id: "green", name: "Зелёный", color: "#36c26b" },
  { id: "red", name: "Красный", color: "#ff4f6a" },
];

export const SCALES = [0.9, 1, 1.1, 1.25];

const KEY = "ui_prefs";
let prefs: UiPrefs = { theme: "dark", accent: "violet", scale: 1 };
const listeners = new Set<() => void>();
const media = window.matchMedia("(prefers-color-scheme: light)");

/** Применяет оформление к странице через data-атрибуты и CSS-переменные. */
function apply() {
  const root = document.documentElement;
  const theme = prefs.theme === "system" ? (media.matches ? "light" : "dark") : prefs.theme;
  root.dataset.theme = theme;
  const accent = ACCENTS.find((a) => a.id === prefs.accent) ?? ACCENTS[0];
  root.style.setProperty("--accent", accent.color);
  // Зум WebView пересчитывает раскладку целиком; вне Tauri (в браузере) — CSS zoom.
  const cssZoom = () => root.style.setProperty("zoom", String(prefs.scale));
  try {
    getCurrentWebview().setZoom(prefs.scale).catch(cssZoom);
  } catch {
    cssZoom(); // не в Tauri: getCurrentWebview бросает исключение синхронно
  }
}

media.addEventListener("change", () => prefs.theme === "system" && apply());
apply();

api
  .getSetting(KEY)
  .then((v) => {
    if (v) {
      prefs = { ...prefs, ...JSON.parse(v) };
      apply();
      listeners.forEach((l) => l());
    }
  })
  .catch(() => {});

export function useUiPrefs() {
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => prefs,
  );
}

export function setUiPrefs(patch: Partial<UiPrefs>) {
  prefs = { ...prefs, ...patch };
  apply();
  listeners.forEach((l) => l());
  api.setSetting(KEY, JSON.stringify(prefs)).catch(() => {});
}
