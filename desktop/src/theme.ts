import { useSyncExternalStore } from "react";
import { getCurrentWebview } from "@tauri-apps/api/webview";
import { api } from "./api";
import themes from "../../shared/themes.json";

/** Оформление: тема, её день или ночь, акцент, масштаб интерфейса. Хранится в базе приложения. */
export interface ThemeLook {
  bg: string;
  bg2: string;
  bg3: string;
  line: string;
  text: string;
  muted: string;
  accent2: string;
  /** Текст поверх акцента. */
  on: string;
  /** Свой акцент: выбор акцента в настройках в такой теме не действует. */
  accent?: string;
  /** Кнопка «Играть»: заливка и значок. Нет — как в «Простой». */
  play?: string;
  playInk?: string;
  playLine?: string;
  /** Жёсткая тень под кнопкой (кассета, манга, пиксель) или свечение (сияние, винил). */
  drop?: string;
  glow?: string;
  /** Цвет под сценой: продолжает её низ за карточками станций. */
  ground?: string;
  /** Краски сцены. */
  sc?: string[];
}
/** Темы — общие с Android (shared/themes.json). */
export interface ThemeDef {
  id: string;
  name: string;
  desc: string;
  scene: string;
  day?: ThemeLook;
  night?: ThemeLook;
  font?: string;
  fontK?: number;
  /** Множитель скруглений, толщина рамок, скругление кнопки «Играть» в процентах. */
  r?: number;
  bw?: number;
  playR?: number;
  dropX?: number;
}
export const THEME_DEFS = themes as ThemeDef[];

export type ThemeMode = "day" | "night" | "system";
export interface UiPrefs {
  theme: string;
  mode: ThemeMode;
  accent: string;
  scale: number;
  /** Живая сцена темы (раньше — снег и лепестки, отсюда имя поля). */
  snow: boolean;
}

export const MODES: { id: ThemeMode; name: string }[] = [
  { id: "day", name: "Светлая" },
  { id: "night", name: "Тёмная" },
  { id: "system", name: "Как в системе" },
];

export function themeDef(id: string): ThemeDef {
  return THEME_DEFS.find((t) => t.id === id) ?? THEME_DEFS[0];
}

/** День или ночь сейчас. Тема с одним видом всегда показывает его. */
export function themeLook(t: ThemeDef, mode: ThemeMode): { look: ThemeLook; light: boolean } {
  const light = !t.night || (!!t.day && (mode === "day" || (mode === "system" && media.matches)));
  return { look: (light ? t.day : t.night)!, light };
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
export const accentColor = (id: string) => (ACCENTS.find((a) => a.id === id) ?? ACCENTS[0]).color;

/** 0 — «Авто»: подбирается по размеру экрана. */
export const SCALES = [0, 0.9, 1, 1.1, 1.25];

/** Авто-масштаб: от ширины экрана (в CSS-пикселях, уже с учётом масштаба Windows). */
export function autoScale() {
  const k = (window.screen.availWidth || 1600) / 1700;
  return Math.round(Math.min(1.3, Math.max(0.85, k)) * 20) / 20;
}

const KEY = "ui_prefs";
let prefs: UiPrefs = { theme: "plain", mode: "night", accent: "violet", scale: 0, snow: true };
const listeners = new Set<() => void>();
const media = window.matchMedia("(prefers-color-scheme: light)");

/** Старые темы (до 0.9): «Чёрная» осталась, остальные стали «Простой» — светлой или тёмной. */
const OLD_LIGHT = ["light", "sand", "lavender", "sakura"];
function migrate(p: Partial<UiPrefs>): Partial<UiPrefs> {
  if (p.mode) return p;
  if (p.theme === "oled") return { ...p, theme: "black", mode: "night" };
  if (p.theme === "system") return { ...p, theme: "plain", mode: "system" };
  return { ...p, theme: "plain", mode: OLD_LIGHT.includes(p.theme ?? "") ? "day" : "night" };
}

/** CSS-переменные темы: для всей страницы или для превью отдельной темы. */
export function themeVars(t: ThemeDef, look: ThemeLook, accent: string): Record<string, string> {
  const v: Record<string, string> = {};
  for (const k of ["bg", "bg2", "bg3", "line", "text", "muted", "accent2", "on"] as const) v[`--${k}`] = look[k];
  v["--accent"] = look.accent ?? accentColor(accent);
  v["--rk"] = String(t.r ?? 1);
  v["--bw"] = `${t.bw ?? 1}px`;
  v["--hf"] = t.font ? `"theme-${t.font}", "Segoe UI Variable", "Segoe UI", sans-serif` : "inherit";
  v["--hk"] = String(t.fontK ?? 1);
  v["--play"] = look.play ?? "#fff";
  v["--play-ink"] = look.playInk ?? "#121018";
  v["--btn"] = look.play ?? look.text;
  v["--btn-ink"] = look.playInk ?? look.bg;
  v["--play-r"] = `${t.playR ?? 50}%`;
  v["--play-line"] = look.playLine ? `3px solid ${look.playLine}` : "0 solid transparent";
  v["--play-sh"] = look.drop
    ? `${t.dropX ? 5 : 0}px 5px 0 ${look.drop}`
    : look.glow
      ? `0 0 38px color-mix(in srgb, ${look.glow} 40%, transparent)`
      : "0 12px 34px rgba(0, 0, 0, 0.3)";
  v["--btn-sh"] = look.drop ? `${t.dropX ? 2 : 0}px 3px 0 ${look.drop}` : "none";
  v["--ground"] = look.ground ?? look.bg;
  return v;
}

function apply() {
  const root = document.documentElement;
  const t = themeDef(prefs.theme);
  const { look, light } = themeLook(t, prefs.mode);
  root.dataset.theme = t.id;
  root.dataset.light = light ? "1" : "0";
  const vars = themeVars(t, look, prefs.accent);
  for (const k in vars) root.style.setProperty(k, vars[k]);
  root.style.colorScheme = light ? "light" : "dark";
  // Зум WebView пересчитывает раскладку целиком; вне Tauri (в браузере) — CSS zoom.
  const zoom = prefs.scale > 0 ? prefs.scale : autoScale();
  const cssZoom = () => root.style.setProperty("zoom", String(zoom));
  try {
    getCurrentWebview().setZoom(zoom).catch(cssZoom);
  } catch {
    cssZoom(); // не в Tauri: getCurrentWebview бросает исключение синхронно
  }
}

function changed() {
  apply();
  listeners.forEach((l) => l());
}

media.addEventListener("change", () => {
  if (prefs.mode !== "system") return;
  prefs = { ...prefs };
  changed();
});
apply();

api
  .getSetting(KEY)
  .then((v) => {
    if (v) {
      prefs = { ...prefs, ...migrate(JSON.parse(v)) };
      changed();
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
  changed();
  api.setSetting(KEY, JSON.stringify(prefs)).catch(() => {});
}
