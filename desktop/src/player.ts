import { useSyncExternalStore } from "react";
import { SC_DOWN, scBlocked, scRecheck, scUsable } from "./scNet";
import { api, artistNames, Candidate, errText, isLocal, isSc, isVk, Track, trackKey, vkToTrack } from "./api";
import { onLiked, syncAutoDownload } from "./autodl";
import { coverOf, getDownloaded } from "./downloads";
import * as fx from "./audioFx";

export type Repeat = "off" | "all" | "one";

/** Таймер сна: остановить в момент `at` (мс) или по окончании текущего трека. */
export type Sleep = { mode: "time"; at: number; minutes: number } | { mode: "track" } | null;

export interface WaveSource {
  station: string;
  batchId: string;
  title: string;
}

export interface PlayerState {
  queue: Track[];
  index: number;
  playing: boolean;
  loading: boolean;
  position: number;
  duration: number;
  volume: number;
  muted: boolean;
  shuffle: boolean;
  repeat: Repeat;
  wave: WaveSource | null;
  /** Своя волна (по локальным/скачанным/лайкам) — название набора. */
  own: { title: string } | null;
  liked: Set<string>;
  error: string | null;
  sleep: Sleep;
  /** Источник текущего трека: файл на диске или сеть. */
  offline: boolean;
  /** Станции, прикреплённые к Моей волне как фильтры (как в Яндексе). */
  waveFilters: { id: string; name: string }[];
}

function loadNum(key: string, def: number) {
  try {
    const v = localStorage.getItem(key);
    return v == null ? def : Number(v);
  } catch {
    return def;
  }
}

function saveNum(key: string, v: number) {
  try {
    localStorage.setItem(key, String(v));
  } catch {
    /* хранилище недоступно — не страшно */
  }
}

const audio = new Audio();
audio.preload = "auto";
// Звук идёт через Web Audio (эквалайзер, плавный переход) и протокол saudio://.
fx.attach(audio);

let state: PlayerState = {
  queue: [],
  index: -1,
  playing: false,
  loading: false,
  position: 0,
  duration: 0,
  volume: loadNum("volume", 0.8),
  muted: false,
  shuffle: false,
  repeat: "off",
  wave: null,
  own: null,
  liked: new Set(),
  error: null,
  sleep: null,
  offline: false,
  waveFilters: [],
};
audio.volume = state.volume;

const listeners = new Set<() => void>();
function set(patch: Partial<PlayerState>) {
  state = { ...state, ...patch };
  listeners.forEach((l) => l());
}
export function subscribe(l: () => void) {
  listeners.add(l);
  return () => listeners.delete(l);
}

export function usePlayer() {
  return useSyncExternalStore(subscribe, () => state);
}
export function getPlayer() {
  return state;
}
export function currentTrack(): Track | undefined {
  return state.queue[state.index];
}

// ---------- события <audio> ----------

audio.addEventListener("timeupdate", () => {
  // Пока грузится следующий трек, старый не должен двигать полоску.
  if (state.loading) return;
  set({ position: audio.currentTime });
  if (playing && audio.currentTime > playing.maxSec) playing.maxSec = audio.currentTime;
  fx.tick(audio.currentTime, audio.duration);
});
audio.addEventListener("seeked", () => fx.seeked(audio.currentTime, audio.duration));

// ---------- история прослушиваний (для своей волны) ----------

/** Текущий трек и сколько из него реально прослушано. */
let playing: { key: string; durationMs: number; maxSec: number } | null = null;

function finishPlay(completed = false) {
  const p = playing;
  playing = null;
  if (!p) return;
  const played = completed ? p.durationMs : p.maxSec * 1000;
  if (played < 1000 && !completed) return; // случайный клик — не считаем
  api.recordPlay(p.key, played, p.durationMs).catch(() => {});
}
audio.addEventListener("durationchange", () => {
  if (isFinite(audio.duration)) set({ duration: audio.duration });
});
audio.addEventListener("play", () => set({ playing: true }));
// В историю — только когда звук реально пошёл: удалённый или недоступный трек туда не попадает.
let historyFor: string | null = null;
audio.addEventListener("playing", () => {
  const t = currentTrack();
  if (t && playing?.key === t.id && historyFor !== t.id) {
    historyFor = t.id;
    api.historyAdd(t.id, t).catch(() => {});
  }
});
audio.addEventListener("pause", () => set({ playing: false }));
audio.addEventListener("ended", () => void onEnded());
audio.addEventListener("error", () => {
  if (!audio.src) return;
  set({ error: "не удалось воспроизвести трек", playing: false });
});

// ---------- загрузка трека ----------

let loadToken = 0;
/** Сколько треков подряд не загрузилось — чтобы не пропускать бесконечно. */
let failsInRow = 0;

async function scFile(t: Track, picked: boolean) {
  if (!picked && scBlocked()) throw new Error(SC_DOWN);
  return api.scFile(t.id);
}

/** Ближайший после `i` трек не из SoundCloud; в своей волне при нужде подбирает ещё. −1 — нет. */
async function afterSc(i: number) {
  const find = () => state.queue.findIndex((x, k) => k > i && !isSc(x));
  let j = find();
  if (j < 0 && state.own && !vkWave) {
    await extendOwn();
    j = find();
  }
  return j;
}

/** Набор волны без SoundCloud, пока он закрыт. Если кроме него ничего нет — как есть. */
function livePool() {
  if (scUsable()) return ownPool;
  const rest = ownPool.filter((c) => !c.key.startsWith("sc:"));
  return rest.length ? rest : ownPool;
}

/** Заранее кладёт следующий трек VK или SoundCloud в кэш — «Дальше» срабатывает сразу. */
function prefetch(t: Track | undefined) {
  if (!t || state.shuffle || t.available === false || getDownloaded(t.id)) return;
  if (isVk(t)) api.vkFile(t.vkId ?? t.id.slice(3)).catch(() => {});
  else if (isSc(t) && !scBlocked()) api.scFile(t.id).catch(() => {});
}

/** `picked` — трек выбрал сам пользователь: недоступный не пропускаем молча. */
async function loadIndex(i: number, autoplay = true, picked = false) {
  const t = state.queue[i];
  if (!t) return;
  const my = ++loadToken;
  finishPlay();
  audio.pause();
  // Убираем старый файл: иначе, если новый не загрузится, «Играть» продолжит предыдущий трек.
  audio.removeAttribute("src");
  audio.load();
  set({ index: i, loading: true, position: 0, duration: (t.durationMs ?? 0) / 1000, error: null });
  updateMediaSession(t);
  try {
    // Свои файлы и скачанные треки играем с диска — без сети и без трафика.
    const local = t.file ?? getDownloaded(t.id)?.file;
    const raw = local
      ? local
      : isVk(t)
        ? await api.vkFile(t.vkId ?? t.id.slice(3))
        : isSc(t)
          ? await scFile(t, picked)
          : await api.trackUrl(t.id, fx.getAudioPrefs().quality ?? 0);
    if (my !== loadToken) return;
    set({ offline: !!local, position: 0 });
    audio.src = fx.streamSrc(raw);
    playing = { key: t.id, durationMs: t.durationMs ?? 0, maxSec: 0 };
    historyFor = null;
    fx.trackStarted();
    if (autoplay) {
      await fx.beforePlay();
      await audio.play();
    }
    sendWave("trackStarted", t, null);
    failsInRow = 0;
    prefetch(state.queue[i + 1]);
  } catch (e) {
    if (my === loadToken) {
      set({ error: errText(e), playing: false });
      if (isSc(t) && errText(e).includes(SC_DOWN)) {
        failsInRow = 0;
        // SoundCloud закрыт: в волне и очереди сразу идём к треку из другого места.
        const j = picked || !autoplay ? -1 : await afterSc(i);
        if (my === loadToken && j >= 0) return void loadIndex(j);
        if (my === loadToken) set({ error: "SoundCloud недоступен — в этой сети он открывается только через VPN" });
        return;
      }
      // Удалённый или недоступный трек пропускаем, но не бесконечно.
      if (autoplay && ++failsInRow < Math.min(5, state.queue.length) && i + 1 < state.queue.length) {
        set({ loading: false });
        return void loadIndex(i + 1);
      }
      failsInRow = 0;
    }
  } finally {
    if (my === loadToken) set({ loading: false });
  }
  if (state.wave && i >= state.queue.length - 2) void extendWave();
  if (state.own && !vkWave && i >= state.queue.length - 2) void extendOwn();
  if (vkWave && i >= state.queue.length - 3) void extendVkWave();
}

/** Играть список с позиции `start` (обычный режим, не волна). */
export function playTracks(tracks: Track[], start = 0) {
  vkWave = false;
  const playable = tracks.filter((t) => t.available !== false);
  const startTrack = tracks[start];
  const idx = Math.max(0, startTrack ? playable.indexOf(startTrack) : 0);
  set({ queue: playable, wave: null, own: null });
  void loadIndex(idx, true, true);
}

// ---------- своя волна ----------

/** Набор, по которому идёт своя волна, и быстрый доступ к трекам по ключу. */
let ownPool: Candidate[] = [];
let ownTracks = new Map<string, Track>();
/** Доля «нового» (0..1): похожие треки не из набора, подмешиваемые в волну. */
let ownNovelty = 0;

/**
 * Своя волна по набору треков (локальные, скачанные, лайки): движок в Rust-ядре
 * подбирает следующие треки по истории, лайкам и графу похожести.
 */
export async function startOwnWave(title: string, tracks: Track[], novelty = 0) {
  vkWave = false;
  const playable = tracks.filter((t) => t.available !== false);
  if (!playable.length) return;
  scRecheck();
  ownNovelty = Math.min(1, Math.max(0, novelty));
  ownTracks = new Map(playable.map((t) => [t.id, t]));
  ownPool = playable.map((t) => ({
    key: t.id,
    artist: t.artists[0]?.name ?? "",
    liked: state.liked.has(t.id),
  }));
  try {
    set({ loading: true, error: null });
    const keys = await api.waveNext(livePool(), null, [], 6);
    const queue = keys.map((k) => ownTracks.get(k)).filter((t): t is Track => !!t);
    set({ queue, wave: null, own: { title }, shuffle: false, repeat: "off" });
    await loadIndex(0);
  } catch (e) {
    set({ error: errText(e), loading: false });
  }
  // Пока есть сеть, дособираем граф похожести для треков Яндекса — волна станет «плавнее».
  const yandexIds = playable.filter((t) => !isLocal(t) && !isVk(t) && !isSc(t)).map((t) => t.id);
  if (yandexIds.length) api.similarBackfill(yandexIds, 25).catch(() => {});
}

/**
 * Подмешивает «новое» — похожие на текущий трек, которых нет в наборе и в очереди.
 * Каждый из треков порции с вероятностью `ownNovelty` заменяется находкой.
 */
async function mixNew(batch: Track[], seed: string): Promise<Track[]> {
  const slots = batch.map(() => Math.random() < ownNovelty);
  if (!slots.some(Boolean)) return batch;
  let similar: Track[] = [];
  try {
    similar = await api.similarTracks(seed);
  } catch {
    return batch; // нет сети — только знакомое
  }
  const inQueue = new Set(state.queue.map((t) => t.id));
  const fresh = similar.filter((t) => t.available !== false && !ownTracks.has(t.id) && !inQueue.has(t.id));
  return batch.map((t, i) => (slots[i] && fresh.length ? fresh.shift()! : t));
}

let extendingOwn = false;
async function extendOwn() {
  if (!state.own || extendingOwn) return;
  extendingOwn = true;
  scRecheck();
  try {
    const seed = state.queue[state.queue.length - 1]?.id ?? null;
    const session = state.queue.slice(-60).map((t) => t.id);
    const keys = await api.waveNext(livePool(), seed, session, 5);
    if (!state.own) return;
    let more = keys.map((k) => ownTracks.get(k)).filter((t): t is Track => !!t);
    if (ownNovelty > 0 && seed && !seed.startsWith("local:") && !seed.startsWith("vk:") && !seed.startsWith("sc:")) more = await mixNew(more, seed);
    set({ queue: [...state.queue, ...more] });
  } catch {
    /* повторим на следующем треке */
  } finally {
    extendingOwn = false;
  }
}

export function playAt(i: number) {
  void loadIndex(i, true, true);
}

export function addToQueue(t: Track, next = false) {
  const q = [...state.queue];
  if (next && state.index >= 0) q.splice(state.index + 1, 0, t);
  else q.push(t);
  set({ queue: q });
  if (state.index < 0) void loadIndex(0);
}

export function removeFromQueue(i: number) {
  if (i === state.index) return;
  const q = state.queue.filter((_, j) => j !== i);
  set({ queue: q, index: i < state.index ? state.index - 1 : state.index });
}

// ---------- Моя волна ----------

function sendWave(kind: "trackStarted" | "trackFinished" | "skip", t: Track, played: number | null) {
  const w = state.wave;
  if (!w) return;
  api.stationFeedback(w.station, w.batchId, kind, trackKey(t), played).catch(() => {});
}

// ---------- Моя волна с фильтрами ----------

/**
 * Прикрепить станцию к Моей волне или открепить её (до 3 фильтров).
 * Волна сразу перестраивается; без фильтров — обычная Моя волна.
 */
export function toggleWaveFilter(s: { id: string; name: string }) {
  const has = state.waveFilters.some((f) => f.id === s.id);
  const filters = has ? state.waveFilters.filter((f) => f.id !== s.id) : [...state.waveFilters, { id: s.id, name: s.name }].slice(-3);
  set({ waveFilters: filters });
  void startWave();
}

/** Задать фильтры разом (окно «Настроить волну») и включить волну с ними. */
export function setWaveFilters(filters: { id: string; name: string }[]) {
  set({ waveFilters: filters.slice(-3) });
  void startWave();
}

export function clearWaveFilters() {
  set({ waveFilters: [] });
  void startWave();
}

function myWaveId() {
  const f = state.waveFilters;
  return f.length ? "wave:" + f.map((x) => x.id).join("+") : "user:onyourwave";
}

/** Моя волна (с фильтрами, если есть) — для проверки «играет ли волна». */
export function isMyWave(station?: string | null) {
  return !!station && (station === "user:onyourwave" || station.startsWith("wave:"));
}

// ---------- Волна VK (VK Микс) ----------

/** Играет ли сейчас волна VK: бесконечный поток рекомендаций VK, подгружается порциями. */
let vkWave = false;
/** Волна VK по треку: порции — похожие на последний трек очереди, а не VK Микс. */
let vkSeeded = false;
let extendingVk = false;

async function mixBatch(): Promise<Track[]> {
  const recent = new Set(state.queue.slice(-300).map((t) => t.id));
  const out: Track[] = [];
  if (vkSeeded) {
    // Похожие на последние треки по очереди, пока не наберём порцию.
    const seeds = state.queue.slice(-3).reverse().filter((t) => isVk(t) || isSc(t));
    for (const s of seeds) {
      const batch = isSc(s)
        ? (await api.scRelated(s.id).catch(() => [])).filter((t) => t.available !== false)
        : (await api.vkSimilar(s.vkId ?? s.id.slice(3)).catch(() => [])).map(vkToTrack);
      for (const t of batch) if (!recent.has(t.id) && !out.some((x) => x.id === t.id)) out.push(t);
      if (out.length >= 6) break;
    }
    // Волна от трека SoundCloud не должна уходить в рекомендации VK.
    if (out.length || seeds.some(isSc)) return out.slice(0, 10);
  }
  // VK отдаёт по 3–10 треков; берём пару порций, отбрасывая повторы.
  for (let i = 0; i < 3 && out.length < 6; i++) {
    const batch = (await api.vkMix()).map(vkToTrack);
    for (const t of batch) if (!recent.has(t.id) && !out.some((x) => x.id === t.id)) out.push(t);
  }
  return out;
}

export async function startVkWave() {
  try {
    set({ loading: true, error: null });
    vkWave = false;
    vkSeeded = false;
    const tracks = await mixBatch();
    if (!tracks.length) throw new Error("VK не прислал треки для волны");
    set({ queue: tracks, wave: null, own: { title: "Волна VK" }, shuffle: false, repeat: "off" });
    vkWave = true;
    await loadIndex(0);
  } catch (e) {
    set({ error: errText(e), loading: false });
  }
}

async function extendVkWave() {
  if (!vkWave || extendingVk) return;
  extendingVk = true;
  try {
    const more = await mixBatch();
    if (vkWave) set({ queue: [...state.queue, ...more] });
  } catch {
    /* повторим на следующем треке */
  } finally {
    extendingVk = false;
  }
}

/**
 * Моя волна по треку: когда очередь доиграла, продолжаем похожими на последний трек.
 * Прежняя очередь остаётся — «Назад» вернёт к ней. Яндекс — станция track:<id>, VK — похожие из VK.
 */
export async function startTrackWave(t: Track) {
  const title = "Моя волна · " + t.title;
  const keep = state.queue.slice(0, state.index + 1);
  try {
    set({ loading: true, error: null });
    if (isLocal(t)) {
      audio.pause();
      set({ loading: false });
      return;
    }
    let tracks: Track[];
    if (isVk(t) || isSc(t)) {
      vkWave = false;
      vkSeeded = true;
      set({ queue: keep });
      tracks = await mixBatch();
      if (!tracks.length) throw new Error(`${isSc(t) ? "SoundCloud" : "VK"} не нашёл похожих треков`);
      set({ queue: [...keep, ...tracks], wave: null, own: { title } });
      vkWave = true;
    } else {
      vkWave = false;
      const station = "track:" + t.id;
      const r = await api.stationTracks(station, t.id);
      tracks = r.sequence.map((s) => s.track).filter((x) => x.id !== t.id);
      if (!tracks.length) throw new Error("Яндекс не нашёл похожих треков");
      set({ queue: [...keep, ...tracks], wave: { station, batchId: r.batchId, title }, own: null });
      api.stationFeedback(station, r.batchId, "radioStarted", null, null).catch(() => {});
    }
    await loadIndex(keep.length);
  } catch (e) {
    audio.pause();
    set({ error: errText(e), loading: false });
  }
}

export function isVkWave() {
  return vkWave && !!state.own;
}

export async function startWave(station?: string, title?: string) {
  if (!station) {
    station = myWaveId();
    title = state.waveFilters.length ? "Моя волна · " + state.waveFilters.map((f) => f.name).join(", ") : "Моя волна";
  }
  title ??= "Моя волна";
  vkWave = false;
  vkSeeded = false;
  try {
    set({ loading: true, error: null });
    const r = await api.stationTracks(station, null);
    const tracks = r.sequence.map((s) => s.track);
    set({ queue: tracks, wave: { station, batchId: r.batchId, title }, own: null });
    api.stationFeedback(station, r.batchId, "radioStarted", null, null).catch(() => {});
    await loadIndex(0);
  } catch (e) {
    set({ error: errText(e), loading: false });
  }
}

let extending = false;
async function extendWave() {
  const w = state.wave;
  const last = state.queue[state.queue.length - 1];
  if (!w || extending) return;
  extending = true;
  try {
    const r = await api.stationTracks(w.station, last ? last.id : null);
    if (state.wave?.station !== w.station) return;
    const have = new Set(state.queue.map((t) => t.id));
    const fresh = r.sequence.map((s) => s.track).filter((t) => !have.has(t.id));
    set({ queue: [...state.queue, ...fresh], wave: { ...w, batchId: r.batchId } });
  } catch {
    /* повторим при следующем треке */
  } finally {
    extending = false;
  }
}

// ---------- управление ----------

export function toggle() {
  if (state.index < 0) return void startWave();
  // Трек не загрузился (или ещё грузится) — пробуем загрузить его заново, а не играть прошлый.
  if (!audio.getAttribute("src")) return void (state.loading ? undefined : loadIndex(state.index));
  if (audio.paused) void fx.beforePlay().then(() => audio.play()).catch((e) => set({ error: errText(e) }));
  else audio.pause();
}

export function next(manual = true) {
  const cur = currentTrack();
  if (manual && cur) sendWave("skip", cur, audio.currentTime);
  if (!state.queue.length) return;
  let i: number;
  if (state.shuffle && !state.wave && state.queue.length > 1) {
    do i = Math.floor(Math.random() * state.queue.length);
    while (i === state.index);
  } else {
    i = state.index + 1;
  }
  if (i >= state.queue.length) {
    if (state.repeat === "all") i = 0;
    else {
      // Очередь кончилась — как в Яндексе, продолжаем волной по последнему треку.
      if (cur && !state.wave && !state.own && fx.getAudioPrefs().autoWave !== false) return void startTrackWave(cur);
      audio.pause();
      return;
    }
  }
  void loadIndex(i);
}

export function prev() {
  if (audio.currentTime > 3 || state.index <= 0) {
    audio.currentTime = 0;
    return;
  }
  void loadIndex(state.index - 1);
}

async function onEnded() {
  const cur = currentTrack();
  if (cur) sendWave("trackFinished", cur, audio.duration || audio.currentTime);
  finishPlay(true);
  if (state.sleep?.mode === "track") {
    set({ sleep: null });
    return;
  }
  if (state.repeat === "one") {
    audio.currentTime = 0;
    fx.trackStarted();
    void audio.play();
    return;
  }
  next(false);
}

export function seek(sec: number) {
  if (isFinite(sec)) audio.currentTime = sec;
}

export function setVolume(v: number) {
  v = Math.min(1, Math.max(0, v));
  audio.volume = v;
  audio.muted = false;
  saveNum("volume", v);
  set({ volume: v, muted: false });
}

export function toggleMute() {
  audio.muted = !audio.muted;
  set({ muted: audio.muted });
}

export function toggleShuffle() {
  if (state.wave || state.own) return;
  set({ shuffle: !state.shuffle });
}

export function cycleRepeat() {
  // В волне очередь бесконечная: «повтор всего» не нужен, а повтор трека — да.
  if (state.wave || state.own) {
    set({ repeat: state.repeat === "one" ? "off" : "one" });
    return;
  }
  const order: Repeat[] = ["off", "all", "one"];
  set({ repeat: order[(order.indexOf(state.repeat) + 1) % order.length] });
}

// ---------- таймер сна ----------

const FADE_MS = 10_000;
let sleepTimer: number | undefined;
let fading = false;

/** minutes > 0 — остановить через N минут; "track" — после текущего трека; null — выключить. */
export function setSleep(v: number | "track" | null) {
  window.clearInterval(sleepTimer);
  sleepTimer = undefined;
  if (fading) restoreVolume();
  if (v === null) return set({ sleep: null });
  if (v === "track") return set({ sleep: { mode: "track" } });
  set({ sleep: { mode: "time", at: Date.now() + v * 60_000, minutes: v } });
  sleepTimer = window.setInterval(sleepTick, 500);
}

function restoreVolume() {
  fading = false;
  audio.volume = state.volume;
}

function sleepTick() {
  const s = state.sleep;
  if (!s || s.mode !== "time") return;
  const left = s.at - Date.now();
  if (left <= 0) {
    window.clearInterval(sleepTimer);
    sleepTimer = undefined;
    audio.pause();
    restoreVolume();
    set({ sleep: null });
  } else if (left < FADE_MS && !audio.paused) {
    // Плавное затухание в последние 10 секунд.
    fading = true;
    audio.volume = state.volume * (left / FADE_MS);
  }
}

export function stop() {
  vkWave = false;
  audio.pause();
  finishPlay();
  audio.removeAttribute("src");
  set({ queue: [], index: -1, wave: null, own: null, playing: false, position: 0, duration: 0 });
}

// ---------- лайки ----------

export async function loadLikes() {
  try {
    const ids = await api.likedIds();
    yandexLiked = new Set(ids);
    set({ liked: union() });
    syncAutoDownload(ids).catch(() => {});
  } catch {
    /* без лайков приложение всё равно работает */
  }
}

export function isLiked(t: Track) {
  return state.liked.has(t.id) || (isVk(t) && vkLikedByName(t));
}

/** Лайки Яндекса и VK в одном множестве: id VK начинаются с «vk:» и не пересекаются. */
let yandexLiked = new Set<string>();
let vkLiked = new Set<string>();
let vkLikedNames = new Set<string>();
function union() {
  return new Set([...yandexLiked, ...vkLiked, ...scLiked]);
}

let scLiked = new Set<string>();
/** SoundCloud сообщает свои лайки. */
export function setScLiked(ids: Set<string>) {
  scLiked = ids;
  set({ liked: union() });
}

/** VK сообщает свои лайки; чужие треки, совпавшие с «моими» по названию, тоже отмечаются. */
export function setVkLiked(ids: Set<string>, names: Set<string>) {
  vkLiked = ids;
  vkLikedNames = names;
  set({ liked: union() });
}

export function vkLikedByName(t: Track) {
  return vkLikedNames.has(`${t.artists[0]?.name ?? ""}|${t.title}`.toLowerCase().trim());
}

export async function toggleLike(t: Track) {
  if (isSc(t)) {
    try {
      const { scToggleLike } = await import("./sc");
      scToggleLike(t);
    } catch (e) {
      set({ error: errText(e) });
    }
    return;
  }
  if (isVk(t)) {
    const was = state.liked.has(t.id) || vkLikedByName(t);
    try {
      const { vkToggleLike } = await import("./vk");
      await vkToggleLike(t, was);
    } catch (e) {
      set({ error: errText(e) });
    }
    return;
  }
  const like = !state.liked.has(t.id);
  const upd = (on: boolean) => {
    if (on) yandexLiked.add(t.id);
    else yandexLiked.delete(t.id);
    set({ liked: union() });
  };
  upd(like);
  try {
    await api.setTrackLike(t.id, like);
    if (like) onLiked(t).catch(() => {});
  } catch (e) {
    upd(!like);
    set({ error: errText(e) });
  }
}

export async function dislikeCurrent() {
  const t = currentTrack();
  if (!t) return;
  api.dislikeTrack(t.id).catch(() => {});
  next(true);
}

export function clearError() {
  set({ error: null });
}

// ---------- системные медиаклавиши (Windows SMTC через WebView2) ----------

function updateMediaSession(t: Track) {
  if (!("mediaSession" in navigator)) return;
  const art = coverOf(t, 400);
  navigator.mediaSession.metadata = new MediaMetadata({
    title: t.title,
    artist: artistNames(t.artists),
    album: t.albums[0]?.title ?? "",
    artwork: art ? [{ src: art, sizes: "400x400", type: "image/jpeg" }] : [],
  });
}

if ("mediaSession" in navigator) {
  const ms = navigator.mediaSession;
  ms.setActionHandler("play", () => toggle());
  ms.setActionHandler("pause", () => toggle());
  ms.setActionHandler("nexttrack", () => next(true));
  ms.setActionHandler("previoustrack", () => prev());
  ms.setActionHandler("seekto", (d) => d.seekTime != null && seek(d.seekTime));
}
