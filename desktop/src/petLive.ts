import { useEffect, useState } from "react";
import { isSp } from "./api";
import { bassLevel } from "./audioFx";
import { getPlayer, subscribe } from "./player";

/** Что делает питомец: idle — как выбрал хозяин, calm — качается, dance — прыгает, sleep — дремлет, joy — радуется лайку. */
export type Mood = "idle" | "calm" | "dance" | "sleep" | "joy";

let mood: Mood = "idle";
let joyUntil = 0;
let pausedAt = 0;
let started = false;
let users = 0;
const moods = new Set<(m: Mood) => void>();
const beats = new Set<() => void>();

const calmOnly = () => window.matchMedia("(prefers-reduced-motion: reduce)").matches;

/** Поставили лайк — пару секунд радости. */
export function petJoy() {
  joyUntil = Date.now() + 2600;
  update();
}

// Удары: бас заметно выше своего среднего. Сколько их за последние секунды — столько и бодрости.
let avg = 0;
let lastBeat = 0;
let hits: number[] = [];

function listen() {
  const now = Date.now();
  const p = getPlayer();
  if (p.playing && !document.hidden) {
    // Звук Spotify приложению не слышен — питомец просто качается под музыку.
    const t = p.queue[p.index];
    const e = t && isSp(t) && !p.sub ? null : bassLevel();
    if (e !== null) {
      if (e > 0.02 && e > avg * 1.3 && now - lastBeat > 260) {
        lastBeat = now;
        hits.push(now);
        if (mood === "dance" || mood === "joy") beats.forEach((b) => b());
      }
      avg += (e - avg) * 0.08;
    }
  }
  hits = hits.filter((t) => now - t < 6000);
  update();
}

function update() {
  const now = Date.now();
  const p = getPlayer();
  if (p.playing) pausedAt = 0;
  else pausedAt ||= now;
  const has = p.queue.length > 0;
  // Порог с запасом в обе стороны, чтобы питомец не дёргался между танцем и покачиванием.
  const lively = hits.length >= (mood === "dance" ? 5 : 8);
  const m: Mood = now < joyUntil ? "joy" : !has ? "idle" : p.playing ? (lively && !calmOnly() ? "dance" : "calm") : now - pausedAt > 5000 ? "sleep" : "idle";
  if (m !== mood) {
    mood = m;
    moods.forEach((l) => l(m));
  }
}

let timer = 0;
function run(d: number) {
  users += d;
  if (!started) {
    started = true;
    subscribe(update);
  }
  if (users > 0 && !timer) timer = window.setInterval(listen, 45);
  if (users <= 0) {
    window.clearInterval(timer);
    timer = 0;
  }
}

/** Настроение питомца; `on` = false — не следить за музыкой. `beat` — на каждый удар. */
export function usePetMood(on: boolean, beat: () => void): Mood {
  const [m, setM] = useState<Mood>(on ? mood : "idle");
  useEffect(() => {
    if (!on) return setM("idle");
    setM(mood);
    moods.add(setM);
    beats.add(beat);
    run(1);
    return () => {
      moods.delete(setM);
      beats.delete(beat);
      run(-1);
    };
  }, [on, beat]);
  return m;
}
