import { useSyncExternalStore } from "react";
import { getCurrentWebview } from "@tauri-apps/api/webview";
import { api } from "./api";
import themes from "../../shared/themes.json";

/** Оформление: тема, акцентный цвет, масштаб интерфейса. Хранится в базе приложения. */
export type ThemeId = string;

/** Палитры тем — общие с Android (shared/themes.json). */
export interface ThemeDef {
  id: string;
  name: string;
  light: boolean;
  bg: string;
  bg2: string;
  bg3: string;
  line: string;
  text: string;
  muted: string;
  accent2: string;
  /** Тема со своим акцентом (новогодняя) — выбор акцента в ней не действует. */
  accent?: string;
  /** Анимация темы: снег, лепестки, листья, светлячки. */
  fx?: "snow" | "petals" | "leaves" | "fireflies" | "rain";
}
export const THEME_DEFS = themes as ThemeDef[];

export interface UiPrefs {
  theme: ThemeId;
  accent: string;
  scale: number;
  /** Анимация сезонной темы (снег, лепестки, листья, светлячки). */
  snow: boolean;
}

export const THEMES: { id: ThemeId; name: string }[] = [
  ...THEME_DEFS.map((t) => ({ id: t.id, name: t.name })),
  { id: "system", name: "Как в системе" },
];

export function themeDef(id: string): ThemeDef {
  const real = id === "system" ? (media.matches ? "light" : "dark") : id;
  return THEME_DEFS.find((t) => t.id === real) ?? THEME_DEFS[0];
}

export const ACCENTS: { id: string; name: string; color: string }[] = [
  { id: "violet", name: "Фиолетовый", color: "#8b6cff" },
  { id: "blue", name: "Синий", color: "#4f8cff" },
  { id: "teal", name: "Бирюзовый", color: "#22b8b0" },
  { id: "pink", name: "Розовый", color: "#ff5fa2" },
  { id: "orange", name: "Оранжевый", color: "#ff8a3d" },
  { id: "green", name: "Зелёный", color: "#36c26b" },
  { id: "red", name: "Красный", color: "#ff4f6a" },
];

/** 0 — «Авто»: подбирается по размеру экрана. */
export const SCALES = [0, 0.9, 1, 1.1, 1.25];

/** Авто-масштаб: от ширины экрана (в CSS-пикселях, уже с учётом масштаба Windows). */
export function autoScale() {
  const k = (window.screen.availWidth || 1600) / 1700;
  return Math.round(Math.min(1.3, Math.max(0.85, k)) * 20) / 20;
}

const KEY = "ui_prefs";
let prefs: UiPrefs = { theme: "dark", accent: "violet", scale: 0, snow: true };
const listeners = new Set<() => void>();
const media = window.matchMedia("(prefers-color-scheme: light)");

/** Применяет оформление к странице через data-атрибуты и CSS-переменные. */
function apply() {
  const root = document.documentElement;
  const t = themeDef(prefs.theme);
  root.dataset.theme = t.id;
  for (const k of ["bg", "bg2", "bg3", "line", "text", "muted", "accent2"] as const) root.style.setProperty(`--${k}`, t[k]);
  root.style.colorScheme = t.light ? "light" : "dark";
  const accent = ACCENTS.find((a) => a.id === prefs.accent) ?? ACCENTS[0];
  root.style.setProperty("--accent", t.accent ?? accent.color);
  // Зум WebView пересчитывает раскладку целиком; вне Tauri (в браузере) — CSS zoom.
  const zoom = prefs.scale > 0 ? prefs.scale : autoScale();
  const cssZoom = () => root.style.setProperty("zoom", String(zoom));
  try {
    getCurrentWebview().setZoom(zoom).catch(cssZoom);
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
