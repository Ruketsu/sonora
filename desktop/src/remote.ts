import { useSyncExternalStore } from "react";
import { invoke } from "@tauri-apps/api/core";
import { emitTo, listen } from "@tauri-apps/api/event";
import { api, artistNames } from "./api";
import { coverOf } from "./downloads";
import { currentTrack, getPlayer, next, prev, setVolume, subscribe, toggle } from "./player";

/** Горячие клавиши (Ctrl+Alt+…) и связь с окном мини-плеера. */
const KEY = "hotkeys_on";
const MINI_KEY = "mini_on";
let on = true;
/** Мини-плеер по умолчанию выключен — включается только в настройках. */
let miniOn = false;
let busy: string[] = [];
const listeners = new Set<() => void>();
const notify = () => listeners.forEach((l) => l());

async function apply() {
  busy = await invoke<string[]>("hotkeys_enable", { enabled: on }).catch(() => []);
  notify();
}

api
  .getSetting(MINI_KEY)
  .then((v) => {
    miniOn = v === "1";
    notify();
  })
  .catch(() => {});

api
  .getSetting(KEY)
  .then((v) => {
    on = v !== "0";
    void apply();
  })
  .catch(() => void apply());

export function useHotkeys() {
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => (on ? (busy.length ? "busy:" + busy.join(",") : "on") : "off"),
  );
}

export function useMiniOn() {
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => miniOn,
  );
}

/** Включить/выключить мини-плеер; при выключении открытое окно закрывается. */
export function setMiniOn(v: boolean) {
  miniOn = v;
  api.setSetting(MINI_KEY, v ? "1" : "0").catch(() => {});
  if (!v && miniOpen) toggleMini();
  notify();
}

export function setHotkeysOn(v: boolean) {
  on = v;
  api.setSetting(KEY, v ? "1" : "0").catch(() => {});
  void apply();
}

export const HOTKEYS: [string, string][] = [
  ["Ctrl + Alt + Пробел", "Пауза / воспроизведение"],
  ["Ctrl + Alt + →", "Следующий трек"],
  ["Ctrl + Alt + ←", "Предыдущий трек"],
  ["Ctrl + Alt + ↑ / ↓", "Громкость"],
  ["Ctrl + Alt + M", "Мини-плеер (если включён)"],
];

function act(a: string) {
  const p = getPlayer();
  if (a === "toggle") toggle();
  else if (a === "next") next();
  else if (a === "prev") prev();
  else if (a === "volUp") setVolume(p.volume + 0.1);
  else if (a === "volDown") setVolume(p.volume - 0.1);
  else if (a === "mini" && miniOn) toggleMini();
}

void listen<string>("hotkey", (e) => act(e.payload));

// ---------- мини-плеер ----------

let miniOpen = false;
let timer: number | undefined;

export function toggleMini() {
  void invoke("mini_toggle").catch(() => {});
}

/** Снимок состояния для мини-плеера. */
function sendState() {
  if (!miniOpen) return;
  const p = getPlayer();
  const t = currentTrack();
  void emitTo("mini", "player-state", {
    title: t?.title ?? null,
    artist: t ? artistNames(t.artists ?? []) : null,
    cover: t ? coverOf(t, 200) ?? null : null,
    playing: p.playing,
    position: p.position,
    duration: p.duration,
  }).catch(() => {});
}

subscribe(() => {
  // Не чаще 4 раз в секунду: позиция меняется постоянно.
  if (!miniOpen || timer) return;
  timer = window.setTimeout(() => {
    timer = undefined;
    sendState();
  }, 250);
});

void listen<boolean>("mini-open", (e) => {
  miniOpen = e.payload;
  sendState();
});
void listen("mini-ready", () => {
  miniOpen = true;
  sendState();
});
void listen<string>("mini-cmd", (e) => act(e.payload));
