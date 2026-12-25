import { useSyncExternalStore } from "react";
import { convertFileSrc } from "@tauri-apps/api/core";
import { api } from "./api";

/** Настройки звука: плавный переход и эквалайзер. */
export interface AudioPrefs {
  /** Секунды затухания в конце трека и нарастания в начале; 0 — выключено. */
  crossfade: number;
  eqOn: boolean;
  preset: string;
  /** Усиление по полосам, дБ (−12…+12). */
  gains: number[];
  /** Битрейт потока Яндекса, кбит/с: 0 — лучший, 192 — обычный, 128 — экономия. */
  quality?: number;
  /** На телефоне — отдельно для мобильной сети. */
  qualityMobile?: number;
  /** Когда очередь закончилась — включать волну по последнему треку (как в Яндексе). По умолчанию да. */
  autoWave?: boolean;
  /** Выравнивать громкость треков. По умолчанию выключено. */
  norm?: boolean;
}

export const QUALITIES: { kbps: number; name: string; hint: string }[] = [
  { kbps: 0, name: "Высокое", hint: "до 320 кбит/с" },
  { kbps: 192, name: "Обычное", hint: "192 кбит/с" },
  { kbps: 128, name: "Экономия", hint: "128 кбит/с — меньше трафика" },
];

export const EQ_BANDS = [32, 64, 125, 250, 500, 1000, 2000, 4000, 8000, 16000];
export const EQ_PRESETS: Record<string, number[]> = {
  Обычный: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0],
  "Больше баса": [6, 5, 4, 2, 0, 0, 0, 0, 0, 0],
  "Больше высоких": [0, 0, 0, 0, 0, 1, 2, 4, 5, 6],
  Вокал: [-2, -2, -1, 1, 3, 4, 3, 1, 0, -1],
  Рок: [4, 3, 2, 0, -1, -1, 1, 3, 4, 4],
  Электроника: [5, 4, 1, 0, -2, 1, 0, 2, 4, 5],
  Классика: [0, 0, 0, 0, 0, 0, -2, -2, -2, -4],
  "Тихо ночью": [-3, -2, -1, 0, 1, 1, 0, -1, -2, -3],
};

const KEY = "audio_prefs";
let prefs: AudioPrefs = { crossfade: 0, eqOn: false, preset: "Обычный", gains: [...EQ_PRESETS["Обычный"]] };
const listeners = new Set<() => void>();

api
  .getSetting(KEY)
  .then((s) => {
    if (!s) return;
    prefs = { ...prefs, ...JSON.parse(s) };
    applyEq();
    listeners.forEach((l) => l());
  })
  .catch(() => {});

export function useAudioPrefs() {
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => prefs,
  );
}

export function getAudioPrefs() {
  return prefs;
}

export function setAudioPrefs(patch: Partial<AudioPrefs>) {
  prefs = { ...prefs, ...patch };
  listeners.forEach((l) => l());
  applyEq();
  applyLevel(0.3);
  api.setSetting(KEY, JSON.stringify(prefs)).catch(() => {});
}

// ---------- граф Web Audio ----------

let ctx: AudioContext | null = null;
let filters: BiquadFilterNode[] = [];
let fade: GainNode | null = null;
let el: HTMLAudioElement | null = null;
let level: GainNode | null = null;
let meter: AnalyserNode | null = null;
let bass: AnalyserNode | null = null;

/** Источник звука через протокол saudio:// (с CORS — иначе Web Audio молчит). */
export function streamSrc(urlOrPath: string) {
  return convertFileSrc(urlOrPath, "saudio");
}

/** Подключает <audio> к цепочке «эквалайзер → затухание → выход» (один раз). */
export function attach(audio: HTMLAudioElement) {
  if (ctx || el) return;
  el = audio;
  audio.crossOrigin = "anonymous";
}

function ensureGraph() {
  if (ctx || !el) return;
  try {
    ctx = new AudioContext();
    const src = ctx.createMediaElementSource(el);
    filters = EQ_BANDS.map((f, i) => {
      const b = ctx!.createBiquadFilter();
      b.type = i === 0 ? "lowshelf" : i === EQ_BANDS.length - 1 ? "highshelf" : "peaking";
      b.frequency.value = f;
      b.Q.value = 1.1;
      return b;
    });
    fade = ctx.createGain();
    let node: AudioNode = src;
    for (const f of filters) {
      node.connect(f);
      node = f;
    }
    node.connect(fade);
    // Громкость трека меряем до эквалайзера и без баса (ухо к нему менее чувствительно).
    const cut = ctx.createBiquadFilter();
    cut.type = "highpass";
    cut.frequency.value = 120;
    meter = ctx.createAnalyser();
    meter.fftSize = 8192;
    src.connect(cut);
    cut.connect(meter);
    // Питомец слышит бас и ударные.
    const low = ctx.createBiquadFilter();
    low.type = "lowpass";
    low.frequency.value = 140;
    bass = ctx.createAnalyser();
    bass.fftSize = 1024;
    src.connect(low);
    low.connect(bass);
    level = ctx.createGain();
    fade.connect(level);
    level.connect(ctx.destination);
    applyEq();
  } catch {
    ctx = null; // без Web Audio просто играем как раньше
  }
}

function applyEq() {
  filters.forEach((f, i) => {
    f.gain.value = prefs.eqOn ? prefs.gains[i] ?? 0 : 0;
  });
}

// ---------- одинаковая громкость ----------

/** К этой громкости приводим треки, дБ. Немного тише обычной записи — чтобы тихие было куда поднять. */
const TARGET = -16;
/** Измеренное: средняя мощность, сколько замеров, пик. Помним между запусками. */
interface Loud {
  p: number;
  n: number;
  peak: number;
}
const LOUD_KEY = "loudness";
const LOUD_MAX = 3000;
let known: Record<string, Loud> = {};
let cur: (Loud & { key: string }) | null = null;
api
  .getSetting(LOUD_KEY)
  .then((s) => s && (known = { ...JSON.parse(s), ...known }))
  .catch(() => {});

const db = (p: number) => 10 * Math.log10(Math.max(p, 1e-10));
/** Во сколько раз изменить громкость трека; пока не измерен — осторожно тише. */
export function levelGain(l: Loud | null) {
  if (!l || l.n < 6) return 10 ** (-5 / 20);
  const want = Math.min(6, Math.max(-14, TARGET - db(l.p)));
  // Усиливать можно только до пика записи, иначе будет хрип.
  return want > 0 ? Math.min(10 ** (want / 20), Math.max(1, 0.98 / Math.max(l.peak, 0.01))) : 10 ** (want / 20);
}

function applyLevel(sec: number) {
  if (!ctx || !level) return;
  const t = ctx.currentTime;
  level.gain.cancelScheduledValues(t);
  level.gain.setTargetAtTime(prefs.norm ? levelGain(cur) : 1, t, Math.max(sec, 0.01));
}

function startLevel(key: string) {
  saveLevel();
  cur = { key, ...(known[key] ?? { p: 0, n: 0, peak: 0 }) };
  applyLevel(0);
}

function saveLevel() {
  if (!cur || cur.n < 60) return; // меньше 15 секунд — судить рано
  const { key, ...l } = cur;
  delete known[key];
  known[key] = { p: Number(l.p.toPrecision(4)), n: Math.min(l.n, 400), peak: Number(l.peak.toFixed(3)) };
  const keys = Object.keys(known);
  for (const k of keys.slice(0, Math.max(0, keys.length - LOUD_MAX))) delete known[k];
  api.setSetting(LOUD_KEY, JSON.stringify(known)).catch(() => {});
}

const buf = new Float32Array(8192);
window.setInterval(() => {
  if (!prefs.norm || !cur || !meter || !el || el.paused || ctx?.state !== "running") return;
  // Ползунок громкости действует до измерителя — вычитаем его.
  const v = el.muted ? 0 : el.volume;
  if (v < 0.03) return;
  meter.getFloatTimeDomainData(buf);
  let sum = 0;
  let peak = 0;
  for (const x of buf) {
    sum += x * x;
    peak = Math.max(peak, Math.abs(x));
  }
  const p = sum / buf.length / (v * v);
  if (db(p) < -45) return; // тишина в начале и паузы не считаются
  cur.p = (cur.p * cur.n + p) / (cur.n + 1);
  cur.n++;
  cur.peak = Math.max(cur.peak, peak / v);
  if (cur.n >= 6) applyLevel(cur.n < 40 ? 0.8 : 3);
}, 250);

/** Перед воспроизведением: включить граф и «разбудить» контекст. */
export async function beforePlay() {
  ensureGraph();
  if (ctx?.state === "suspended") await ctx.resume().catch(() => {});
}

const bassBuf = new Float32Array(1024);
/** Сила баса прямо сейчас (0…1); null — звук выключен или не слышен приложению. */
export function bassLevel(): number | null {
  const v = !el || el.muted ? 0 : el.volume;
  if (!bass || v < 0.02 || ctx?.state !== "running") return null;
  bass.getFloatTimeDomainData(bassBuf);
  let sum = 0;
  for (const x of bassBuf) sum += x * x;
  return Math.sqrt(sum / bassBuf.length) / v;
}

let fadingOut = false;

/** Новый трек: плавное нарастание, если переход включён. */
export function trackStarted(key?: string) {
  fadingOut = false;
  if (key) startLevel(key);
  if (!ctx || !fade) return;
  const t = ctx.currentTime;
  fade.gain.cancelScheduledValues(t);
  const s = prefs.crossfade;
  if (s > 0) {
    fade.gain.setValueAtTime(0, t);
    fade.gain.linearRampToValueAtTime(1, t + Math.min(s, 6));
  } else {
    fade.gain.setValueAtTime(1, t);
  }
}

/** Каждый тик позиции: за `crossfade` секунд до конца плавно убираем звук. */
export function tick(position: number, duration: number) {
  const s = prefs.crossfade;
  if (!ctx || !fade || s <= 0 || fadingOut || !isFinite(duration) || duration < s * 3) return;
  const left = duration - position;
  if (left > 0 && left <= s) {
    fadingOut = true;
    const t = ctx.currentTime;
    fade.gain.cancelScheduledValues(t);
    fade.gain.setValueAtTime(fade.gain.value, t);
    fade.gain.linearRampToValueAtTime(0, t + left);
  }
}

/** Перемотка назад после начала затухания — вернуть громкость. */
export function seeked(position: number, duration: number) {
  if (!ctx || !fade || !fadingOut) return;
  if (duration - position > prefs.crossfade) {
    fadingOut = false;
    const t = ctx.currentTime;
    fade.gain.cancelScheduledValues(t);
    fade.gain.setValueAtTime(1, t);
  }
}
