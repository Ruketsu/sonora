import { useSyncExternalStore } from "react";
import { invoke } from "@tauri-apps/api/core";
import { api, artistNames, isLocal, isSc, isSp, isVk, trackCover } from "./api";
import { currentTrack, getPlayer, subscribe } from "./player";

/** Статус в Discord «Слушает …»: включается в настройках, по умолчанию выключен. */
const KEY = "discord_on";
let on = false;
const listeners = new Set<() => void>();

api
  .getSetting(KEY)
  .then((v) => {
    on = v === "1";
    listeners.forEach((l) => l());
    push(true);
  })
  .catch(() => {});

export function useDiscordOn() {
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => on,
  );
}

export function setDiscordOn(v: boolean) {
  on = v;
  listeners.forEach((l) => l());
  api.setSetting(KEY, v ? "1" : "0").catch(() => {});
  push(true);
}

let last = "";
let lastPos = 0;

/** Отправляет статус, если поменялся трек, пауза или была перемотка. */
function push(force = false) {
  const p = getPlayer();
  const t = currentTrack();
  if (!on || !t) {
    if (last !== "off") {
      last = "off";
      void invoke("discord_presence", { p: null }).catch(() => {});
    }
    return;
  }
  const key = `${t.id}|${p.playing}`;
  // Перемотка: позиция ушла от ожидаемой больше чем на 3 с.
  const jumped = Math.abs(p.position - lastPos) > 3;
  lastPos = p.position;
  if (!force && key === last && !jumped) return;
  last = key;
  void invoke("discord_presence", {
    p: {
      title: t.title,
      artist: artistNames(t.artists ?? []) || "Неизвестный исполнитель",
      album: t.albums?.[0]?.title,
      cover: isLocal(t) ? undefined : t.coverUri?.startsWith("https://") ? t.coverUri : trackCover(t, 400),
      source: isVk(t) ? "VK Музыка" : isSc(t) ? "SoundCloud" : isSp(t) ? "Spotify" : isLocal(t) ? "С устройства" : "Яндекс Музыка",
      position: p.position,
      duration: p.duration || (t.durationMs ?? 0) / 1000,
      playing: p.playing && !p.loading,
    },
  }).catch(() => {});
}

subscribe(() => push());
