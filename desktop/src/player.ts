import { useSyncExternalStore } from "react";
import { SC_DOWN, scBlocked, scRecheck, scUsable } from "./scNet";
import { api, artistNames, Candidate, errText, isLocal, isSc, isSp, isVk, isYa, localToTrack, SpPlayback, Track, trackKey, vkToTrack } from "./api";
import { onLiked, syncAutoDownload } from "./autodl";
import { coverOf, getDownloaded, getDownloadedList } from "./downloads";
import * as fx from "./audioFx";
import { blockArtist, blockTrack, isBlocked } from "./blocked";
import { checkHats } from "./catPrefs";
import { petJoy } from "./petLive";
import { checkNet, isOnline, onBackOnline } from "./net";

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
  /** Трек недоступен и играет из другого сервиса: его название. */
  sub: string | null;
  /** Нет интернета — вместо волны играет скачанное. */
  offlineWave: boolean;
  /** Идёт реклама бесплатного Spotify. */
  ad: boolean;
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
  sub: null,
  offlineWave: false,
  ad: false,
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
  api.recordPlay(p.key, played, p.durationMs).then(checkHats).catch(() => {}).then(() => import("./repeat")).then((m) => m.refreshRepeat());
}
audio.addEventListener("durationchange", () => {
  if (isFinite(audio.duration) && !spNow) set({ duration: audio.duration });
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
  // Сеть пропала посреди трека: волна продолжается скачанным.
  if (waving() && !state.offline) void checkNet().then((ok) => !ok && goOffline());
});

// ---------- звук Spotify ----------

/**
 * Трек Spotify звучит в его собственном окне, а здесь рядом идёт беззвучная дорожка той же длины:
 * так очередь, история, таймер сна и медиаклавиши работают как с любым другим треком.
 */
let spNow: { id: string; ok?: () => void; fail?: (e: Error) => void } | null = null;
let sp: { call: <T>(method: string, args?: Record<string, unknown>, ms?: number) => Promise<T>; sounds: () => boolean } | null = null;
export function connectSp(x: NonNullable<typeof sp>) {
  sp = x;
}
/** Треки, которые Spotify не смог включить, — ищем их в других сервисах. */
const spFailed = new Set<string>();
/** Два отказа подряд — дело не в треке: 10 минут Spotify не ждём. */
let spMisses = 0;
let spDownUntil = 0;
/** Когда сами дали команду: сразу после неё состояние Spotify ещё старое. */
let spAt = 0;
const spSend = (method: string, args?: Record<string, unknown>) => {
  spAt = Date.now();
  void sp?.call(method, args).catch(() => {});
};
const spVolume = () => (audio.muted ? 0 : audio.volume);

/** Запас в конце: трек заканчивает сам Spotify, а не наша дорожка. */
const TAIL = 6;
let quietUrl: string | null = null;
function quiet(sec: number) {
  const rate = 4000;
  const n = Math.ceil((sec + TAIL) * rate);
  const b = new Uint8Array(44 + n).fill(128, 44);
  const v = new DataView(b.buffer);
  const text = (at: number, s: string) => [...s].forEach((c, i) => v.setUint8(at + i, c.charCodeAt(0)));
  text(0, "RIFF");
  v.setUint32(4, 36 + n, true);
  text(8, "WAVEfmt ");
  v.setUint32(16, 16, true);
  v.setUint16(20, 1, true);
  v.setUint16(22, 1, true);
  v.setUint32(24, rate, true);
  v.setUint32(28, rate, true);
  v.setUint16(32, 1, true);
  v.setUint16(34, 8, true);
  text(36, "data");
  v.setUint32(40, n, true);
  if (quietUrl) URL.revokeObjectURL(quietUrl);
  return (quietUrl = URL.createObjectURL(new Blob([b], { type: "audio/wav" })));
}

/** Включает трек и ждёт, пока он действительно зазвучит (перед ним бывает реклама). */
function spStart(t: Track) {
  const id = t.id.slice(3);
  return new Promise<void>((ok, fail) => {
    spNow = { id, ok, fail };
    spAt = Date.now();
    sp!.call("play", { id, volume: spVolume() }, 180_000).catch((e) => spNow?.id === id && spNow.fail?.(e instanceof Error ? e : new Error(String(e))));
  });
}
function spStop() {
  if (!spNow) return;
  spNow = null;
  if (state.ad) set({ ad: false });
  spSend("stop");
}

/** События из окна Spotify. */
export function spPlayback(m: SpPlayback) {
  const s = spNow;
  if (!s || (m.id && m.id !== s.id)) return;
  if (m.t === "error") {
    if (s.fail) return s.fail(new Error(m.text));
    spNow = null;
    audio.pause();
    return set({ error: m.text, ad: false });
  }
  if (m.t === "ended") {
    if (s.ok) return;
    spNow = null;
    audio.pause();
    audio.removeAttribute("src");
    return void onEnded();
  }
  if (m.ad !== state.ad) set({ ad: m.ad });
  if (s.ok) {
    // Ещё ждём звук: кнопка паузы управляет рекламой.
    if (m.began) {
      const ok = s.ok;
      s.ok = s.fail = undefined;
      spMisses = 0;
      ok();
    } else if (m.ad) set({ playing: !m.paused });
    return;
  }
  if (Date.now() - spAt < 1500 || m.buffering) return;
  // Паузу могли поставить и в самом Spotify, например с телефона.
  if (m.paused !== audio.paused) {
    if (m.paused) audio.pause();
    else void audio.play().catch(() => {});
  }
  if (!m.paused && Math.abs(m.ms / 1000 - audio.currentTime) > 1.5) audio.currentTime = m.ms / 1000;
}
audio.addEventListener("play", () => spNow && !spNow.ok && spSend("resume"));
audio.addEventListener("pause", () => spNow && !spNow.ok && spSend("pause"));
let volTimer: number | undefined;
audio.addEventListener("volumechange", () => {
  if (!spNow || volTimer) return;
  volTimer = window.setTimeout(() => {
    volTimer = undefined;
    if (spNow) void sp?.call("volume", { v: spVolume() }).catch(() => {});
  }, 80);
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
  const pool = ownPool.filter((c) => {
    const t = ownTracks.get(c.key);
    return !t || !isBlocked(t);
  });
  if (scUsable()) return pool;
  const rest = pool.filter((c) => !c.key.startsWith("sc:"));
  return rest.length ? rest : pool;
}

// ---------- замена недоступного трека ----------

/** Найденные замены (null — не нашлось), до перезапуска приложения. */
const subs = new Map<string, Track | null>();
/** Куда можно пойти за заменой. Яндекс без Плюса отдаёт отрывки — не подходит. */
const subSources = { yandex: false, vk: false };
export function setSubSource(k: "yandex" | "vk", on: boolean) {
  if (on && !subSources[k]) subs.forEach((v, id) => v === null && subs.delete(id));
  subSources[k] = on;
}
const serviceOf = (t: Track) => (isVk(t) ? "VK" : isSc(t) ? "SoundCloud" : "Яндекса");
const keyOf = (t: Track) => (isVk(t) ? "vk" : isSc(t) ? "sc" : isSp(t) ? undefined : "yandex");

async function findSub(t: Track): Promise<Track | null> {
  if (isLocal(t) || !t.title || !t.artists[0]?.name) return null;
  const hit = subs.get(t.id);
  if (hit !== undefined) return hit;
  // У отрывка длина не настоящая — сравнивать по ней нельзя.
  const ms = t.preview && (t.durationMs ?? 0) <= 31_000 ? 0 : (t.durationMs ?? 0);
  const { track, failed } = await findAnywhere(t.artists[0].name, t.title, ms, keyOf(t));
  if (track || !failed) subs.set(t.id, track);
  return track;
}

/** Ищет трек по очереди во всех подключённых сервисах, кроме `skip`. `failed` — кто-то не ответил. */
export async function findAnywhere(artist: string, title: string, ms: number, skip?: "yandex" | "vk" | "sc"): Promise<{ track: Track | null; failed: boolean }> {
  let failed = false;
  const ask = <T,>(p: Promise<T | null>) => p.catch(() => ((failed = true), null));
  let track: Track | null = null;
  // Яндекс без Плюса отдаёт отрывки — тогда его нет в источниках.
  if (subSources.yandex && skip !== "yandex") track = await ask(api.ymFind(artist, title, ms));
  if (!track && subSources.vk && skip !== "vk") {
    const a = await ask(api.vkFind(artist, title, ms));
    track = a && vkToTrack(a);
  }
  if (!track && skip !== "sc" && !scBlocked()) track = await ask(api.scFind(artist, title, ms));
  return { track, failed };
}

/** Адрес звука самого трека или его замены; `sp` — играет само окно Spotify. */
async function source(t: Track, picked: boolean): Promise<{ raw: string; local: boolean; sub: string | null; sp?: boolean }> {
  // Свои файлы и скачанные треки играем с диска — без сети и без трафика.
  const file = t.file ?? getDownloaded(t.id)?.file;
  if (file) return { raw: file, local: true, sub: null };
  const url = (x: Track) =>
    isVk(x) ? api.vkFile(x.vkId ?? x.id.slice(3)) : isSc(x) ? scFile(x, picked) : api.trackUrl(x.id, fx.getAudioPrefs().quality ?? 0);
  const viaSub = async () => {
    const s = await findSub(t);
    return s && { raw: await url(s), local: false, sub: serviceOf(s) };
  };
  if (isSp(t)) {
    if (t.available !== false && sp?.sounds() && !spFailed.has(t.id) && Date.now() > spDownUntil) return { raw: "", local: false, sub: null, sp: true };
    const r = await viaSub();
    if (r) return r;
    throw new Error("В Яндексе, VK и SoundCloud такого трека не нашлось");
  }
  if (t.preview) {
    const r = await viaSub().catch(() => null);
    if (r) return r; // целый трек лучше отрывка
  }
  try {
    if (t.available === false || subs.get(t.id)) throw new Error("Трек недоступен, в других сервисах он не нашёлся");
    return { raw: await url(t), local: false, sub: null };
  } catch (e) {
    // В волне закрытый SoundCloud просто обходим — так быстрее, чем искать каждый трек.
    if (!picked && state.own && isSc(t) && errText(e).includes(SC_DOWN)) throw e;
    if (!isOnline() || !(await checkNet())) throw e;
    const r = await viaSub().catch(() => null);
    if (r) return r;
    throw e;
  }
}

// ---------- без интернета ----------

type Back =
  | { kind: "wave"; station: string; title: string }
  | { kind: "vk"; seeded: boolean; title: string }
  | { kind: "own"; title: string; pool: Candidate[]; tracks: Map<string, Track>; novelty: number };
/** Волна, к которой вернёмся, когда появится сеть. */
let back: Back | null = null;

const waving = () => !!state.wave || !!state.own;

function currentWave(): Back | null {
  if (state.wave) return { kind: "wave", station: state.wave.station, title: state.wave.title };
  if (vkWave && state.own) return { kind: "vk", seeded: vkSeeded, title: state.own.title };
  if (state.own) return { kind: "own", title: state.own.title, pool: ownPool, tracks: ownTracks, novelty: ownNovelty };
  return null;
}

/** Пользователь включил что-то другое — возвращать нечего. */
function dropOffline() {
  back = null;
  if (state.offlineWave) set({ offlineWave: false });
}

/** Сети нет: волна идёт дальше по скачанному и своим файлам. false — играть нечего. */
async function goOffline(from: Back | null = currentWave(), keepQueue = true): Promise<boolean> {
  if (back || !from) return false;
  const my = loadToken;
  const files = (await api.localScan().catch(() => [])).map(localToTrack);
  const all = [...getDownloadedList(), ...files].filter((t) => !isBlocked(t));
  // Если в самой волне хватает скачанного — остаёмся в ней.
  const same = from.kind === "own" ? all.filter((t) => from.tracks.has(t.id)) : [];
  const list = same.length >= 10 ? same : all;
  if (my !== loadToken || back) return false;
  if (!list.length) {
    set({ error: "Нет интернета, а скачанных треков пока нет", loading: false });
    return false;
  }
  back = from;
  vkWave = false;
  ownNovelty = 0;
  ownTracks = new Map(list.map((t) => [t.id, t]));
  ownPool = list.map(candidate);
  const keep = keepQueue ? state.queue.slice(0, state.index + 1) : [];
  const keys = await api.waveNext(ownPool, null, keep.slice(-60).map((t) => t.id), 6);
  if (my !== loadToken) return false;
  const more = keys.map((k) => ownTracks.get(k)).filter((t): t is Track => !!t);
  set({ queue: [...keep, ...more], wave: null, own: { title: from.title }, offlineWave: true, shuffle: false, error: null });
  await loadIndex(keep.length);
  return true;
}

/** Сеть вернулась: текущий трек доигрывает, дальше — прежняя волна. */
async function goBack() {
  const b = back;
  if (!b) return;
  const keep = () => state.queue.slice(0, state.index + 1);
  try {
    if (b.kind === "wave") {
      const r = await api.stationTracks(b.station, null);
      const tracks = r.sequence.map((s) => s.track).filter((t) => !isBlocked(t));
      if (back !== b || !tracks.length) return;
      set({ queue: [...keep(), ...tracks], wave: { station: b.station, batchId: r.batchId, title: b.title }, own: null });
      api.stationFeedback(b.station, r.batchId, "radioStarted", null, null).catch(() => {});
    } else if (b.kind === "vk") {
      vkSeeded = b.seeded;
      const tracks = await mixBatch();
      if (back !== b || !tracks.length) return;
      set({ queue: [...keep(), ...tracks], own: { title: b.title } });
      vkWave = true;
    } else {
      ownPool = b.pool;
      ownTracks = b.tracks;
      ownNovelty = b.novelty;
      set({ queue: keep() });
      await extendOwn();
      if (back !== b) return;
    }
    back = null;
    set({ offlineWave: false });
  } catch {
    window.setTimeout(() => isOnline() && void goBack(), 15_000);
  }
}
onBackOnline(() => void goBack());

// ---------- «не ставить такое» ----------

/** Убирает лишнее из идущей волны; если такое играет сейчас — идёт дальше. */
function applyBlocked() {
  if (!waving()) return;
  const cur = currentTrack();
  set({ queue: state.queue.filter((t, i) => i <= state.index || !isBlocked(t)) });
  if (cur && isBlocked(cur)) next(true);
  else if (state.own && !vkWave) void extendOwn();
}
export function neverPlay(t: Track) {
  blockTrack(t);
  applyBlocked();
}
export function neverPlayArtist(name: string) {
  blockArtist(name);
  applyBlocked();
}

const candidate = (t: Track): Candidate => ({ key: t.id, artist: t.artists[0]?.name ?? "", liked: state.liked.has(t.id) });

/** «Вперемешку»: следующий трек выбираем заранее, чтобы успеть его подготовить. */
let soon: Track | null = null;
const shuffling = () => state.shuffle && !state.wave && state.queue.length > 1;
function upNext(): number {
  if (!shuffling()) return state.index + 1;
  let i = soon ? state.queue.indexOf(soon) : -1;
  if (i < 0 || i === state.index) {
    do i = Math.floor(Math.random() * state.queue.length);
    while (i === state.index);
    soon = state.queue[i];
  }
  return i;
}
const prefetchNext = () => prefetch(state.queue[upNext()]);

/** Заранее кладёт следующий трек VK или SoundCloud в кэш — «Дальше» срабатывает сразу. */
function prefetch(t: Track | undefined) {
  if (!t || t.available === false || getDownloaded(t.id)) return;
  if (isVk(t)) api.vkFile(t.vkId ?? t.id.slice(3)).catch(() => {});
  else if (isSc(t) && !scBlocked()) api.scFile(t.id).catch(() => {});
}

/** `picked` — трек выбрал сам пользователь: недоступный не пропускаем молча. */
async function loadIndex(i: number, autoplay = true, picked = false) {
  const t = state.queue[i];
  if (!t) return;
  const my = ++loadToken;
  finishPlay();
  spStop();
  audio.pause();
  // Убираем старый файл: иначе, если новый не загрузится, «Играть» продолжит предыдущий трек.
  audio.removeAttribute("src");
  audio.load();
  set({ index: i, loading: true, position: 0, duration: (t.durationMs ?? 0) / 1000, error: null, sub: null });
  updateMediaSession(t);
  try {
    let src = await source(t, picked);
    if (my !== loadToken) return;
    if (src.sp) {
      try {
        await spStart(t);
      } catch (e) {
        if (my !== loadToken) return;
        spStop();
        spFailed.add(t.id);
        if (++spMisses >= 2) {
          spMisses = 0;
          spDownUntil = Date.now() + 600_000;
        }
        // Spotify не справился — тот же трек из другого сервиса.
        src = await source(t, picked).catch(() => {
          throw e;
        });
      }
      if (my !== loadToken) return;
    }
    const { raw, local, sub } = src;
    set({ offline: local, sub, position: 0, ad: false });
    audio.src = src.sp ? quiet((t.durationMs ?? 0) / 1000 || 600) : fx.streamSrc(raw);
    playing = { key: t.id, durationMs: t.durationMs ?? 0, maxSec: 0 };
    historyFor = null;
    fx.trackStarted(t.id);
    if (autoplay) {
      await fx.beforePlay();
      await audio.play();
    }
    sendWave("trackStarted", t, null);
    failsInRow = 0;
    prefetchNext();
  } catch (e) {
    if (my === loadToken) {
      set({ error: errText(e), playing: false });
      // Нет интернета: волна переходит на скачанное, очередь честно останавливается.
      if (autoplay && !(await checkNet())) {
        if (my !== loadToken) return;
        failsInRow = 0;
        if (back) return void loadIndex(i + 1);
        if (await goOffline()) return;
        if (my === loadToken && !waving()) set({ error: "Нет интернета" });
        return;
      }
      if (my !== loadToken) return;
      if (isSc(t) && errText(e).includes(SC_DOWN)) {
        failsInRow = 0;
        // SoundCloud закрыт: в волне и очереди сразу идём к треку из другого места.
        const j = picked || !autoplay ? -1 : await afterSc(i);
        if (my === loadToken && j >= 0) return void loadIndex(j);
        if (my === loadToken) set({ error: "SoundCloud недоступен в этой сети. Свой прокси можно указать в разделе «Аккаунты»" });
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
  noWaveAfter = null;
  dropOffline();
  vkWave = false;
  // Недоступный трек попробуем найти в другом сервисе; совсем пустые записи пропускаем.
  const playable = tracks.filter((t) => t.available !== false || (!!t.title && !!t.artists[0]?.name));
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
  dropOffline();
  vkWave = false;
  const playable = tracks.filter((t) => t.available !== false && !isBlocked(t));
  if (!playable.length) return set({ error: "В этой волне не осталось треков — проверьте список «Не ставить»" });
  scRecheck();
  ownNovelty = Math.min(1, Math.max(0, novelty));
  ownTracks = new Map(playable.map((t) => [t.id, t]));
  ownPool = playable.map(candidate);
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
  const yandexIds = playable.filter(isYa).map((t) => t.id);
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
  const fresh = similar.filter((t) => t.available !== false && !ownTracks.has(t.id) && !inQueue.has(t.id) && !isBlocked(t));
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
    if (ownNovelty > 0 && seed && !seed.startsWith("local:") && !seed.startsWith("vk:") && !seed.startsWith("sc:") && !seed.startsWith("sp:")) more = await mixNew(more, seed);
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
  else prefetchNext();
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

/** `from` — начать с похожих именно на этот трек, а не на последние в очереди. */
async function mixBatch(from?: Track): Promise<Track[]> {
  const recent = new Set(state.queue.slice(-300).map((t) => t.id));
  if (from) recent.add(from.id);
  const out: Track[] = [];
  if (vkSeeded) {
    // Похожие на последние треки по очереди, пока не наберём порцию.
    const seeds = from ? [from] : state.queue.slice(-3).reverse().filter((t) => isVk(t) || isSc(t));
    for (const s of seeds) {
      const batch = isSc(s)
        ? (await api.scRelated(s.id).catch(() => [])).filter((t) => t.available !== false)
        : (await api.vkSimilar(s.vkId ?? s.id.slice(3)).catch(() => [])).map(vkToTrack);
      for (const t of batch) if (!recent.has(t.id) && !out.some((x) => x.id === t.id) && !isBlocked(t)) out.push(t);
      if (out.length >= 6) break;
    }
    // Волна от трека SoundCloud не должна уходить в рекомендации VK.
    if (out.length || seeds.some(isSc)) return out.slice(0, 10);
  }
  // VK отдаёт по 3–10 треков; берём пару порций, отбрасывая повторы.
  for (let i = 0; i < 3 && out.length < 6; i++) {
    const batch = (await api.vkMix()).map(vkToTrack);
    for (const t of batch) if (!recent.has(t.id) && !out.some((x) => x.id === t.id) && !isBlocked(t)) out.push(t);
  }
  return out;
}

export async function startVkWave() {
  dropOffline();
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
    if (!(await checkNet()) && (await goOffline({ kind: "vk", seeded: false, title: "Волна VK" }, false))) return;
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
  noWaveAfter = null;
  dropOffline();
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
    if (isSp(t)) {
      // У Spotify похожее не спрашиваем: ведём волну от такого же трека в другом сервисе.
      const same = await findSub(t);
      if (!same) throw new Error("Похожие не нашлись: этого трека нет в Яндексе, VK и SoundCloud");
      t = same;
    }
    if (isVk(t) || isSc(t)) {
      vkWave = false;
      vkSeeded = true;
      set({ queue: keep });
      tracks = await mixBatch(t);
      if (!tracks.length) throw new Error(`${isSc(t) ? "SoundCloud" : "VK"} не нашёл похожих треков`);
      set({ queue: [...keep, ...tracks], wave: null, own: { title } });
      vkWave = true;
    } else {
      vkWave = false;
      const station = "track:" + t.id;
      const r = await api.stationTracks(station, t.id);
      tracks = r.sequence.map((s) => s.track).filter((x) => x.id !== t.id && !isBlocked(x));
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

/** Идёт ли сейчас волна по треку (её можно убрать крестиком). */
export function isTrackWave() {
  return !!state.wave?.station.startsWith("track:") || (vkWave && vkSeeded && !!state.own);
}

/** Трек, после которого волну по нему сами не включаем: её только что убрали. */
let noWaveAfter: string | null = null;

/** Убрать волну по треку: текущий доигрывает, дальше — обычная Моя волна (без Яндекса музыка остановится). */
export async function dropTrackWave() {
  const cur = currentTrack();
  if (!cur || !isTrackWave()) return;
  vkWave = false;
  vkSeeded = false;
  noWaveAfter = cur.id;
  const queue = state.queue.slice(0, state.index + 1);
  set({ queue, wave: null, own: null, error: null });
  try {
    if (!(await api.account())) return;
    const station = myWaveId();
    const title = state.waveFilters.length ? "Моя волна · " + state.waveFilters.map((f) => f.name).join(", ") : "Моя волна";
    const r = await api.stationTracks(station, null);
    if (state.queue !== queue) return; // уже включили что-то другое
    const have = new Set(queue.map((t) => t.id));
    const tracks = r.sequence.map((s) => s.track).filter((t) => !have.has(t.id) && !isBlocked(t));
    if (!tracks.length) return;
    set({ queue: [...queue, ...tracks], wave: { station, batchId: r.batchId, title }, shuffle: false });
    api.stationFeedback(station, r.batchId, "radioStarted", null, null).catch(() => {});
    prefetchNext();
  } catch {
    /* Моя волна не ответила — музыка закончится на текущем треке */
  }
}

export function isVkWave() {
  return vkWave && !!state.own;
}

export async function startWave(station?: string, title?: string) {
  dropOffline();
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
    const tracks = r.sequence.map((s) => s.track).filter((t) => !isBlocked(t));
    set({ queue: tracks, wave: { station, batchId: r.batchId, title }, own: null });
    api.stationFeedback(station, r.batchId, "radioStarted", null, null).catch(() => {});
    await loadIndex(0);
  } catch (e) {
    if (!(await checkNet()) && (await goOffline({ kind: "wave", station, title }, false))) return;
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
    const fresh = r.sequence.map((s) => s.track).filter((t) => !have.has(t.id) && !isBlocked(t));
    set({ queue: [...state.queue, ...fresh], wave: { ...w, batchId: r.batchId } });
  } catch {
    /* повторим при следующем треке */
  } finally {
    extending = false;
  }
}

// ---------- управление ----------

/** Что включать, когда ничего не играет, а Яндекс не подключён: волну из источников с главной. */
let emptyPlay: (() => void) | null = null;
export const setEmptyPlay = (f: (() => void) | null) => void (emptyPlay = f);

export function toggle() {
  if (state.index < 0) return emptyPlay ? emptyPlay() : void startWave();
  // Перед треком идёт реклама Spotify — её можно поставить на паузу.
  if (spNow?.ok) {
    if (state.ad) spSend(state.playing ? "pause" : "resume");
    return;
  }
  // Трек не загрузился (или ещё грузится) — пробуем загрузить его заново, а не играть прошлый.
  if (!audio.getAttribute("src")) return void (state.loading ? undefined : loadIndex(state.index));
  if (audio.paused) void fx.beforePlay().then(() => audio.play()).catch((e) => set({ error: errText(e) }));
  else audio.pause();
}

export function next(manual = true) {
  const cur = currentTrack();
  if (manual && cur) sendWave("skip", cur, audio.currentTime);
  if (!state.queue.length) return;
  let i = upNext();
  soon = null;
  if (i >= state.queue.length) {
    if (state.repeat === "all") i = 0;
    else {
      // Очередь кончилась — как в Яндексе, продолжаем волной по последнему треку.
      if (cur && cur.id !== noWaveAfter && !state.wave && !state.own && fx.getAudioPrefs().autoWave !== false) return void startTrackWave(cur);
      audio.pause();
      return;
    }
  }
  void loadIndex(i);
}

export function prev() {
  if (audio.currentTime > 3 || state.index <= 0) {
    seek(0);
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
    if (cur && isSp(cur) && !audio.getAttribute("src")) return void loadIndex(state.index);
    audio.currentTime = 0;
    fx.trackStarted();
    void audio.play();
    return;
  }
  next(false);
}

export function seek(sec: number) {
  if (!isFinite(sec)) return;
  audio.currentTime = sec;
  if (spNow && !spNow.ok) spSend("seek", { ms: Math.round(sec * 1000) });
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
  if (state.index >= 0) prefetchNext();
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
  dropOffline();
  vkWave = false;
  spStop();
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
  return new Set([...yandexLiked, ...vkLiked, ...scLiked, ...spLiked]);
}

let scLiked = new Set<string>();
/** SoundCloud сообщает свои лайки. */
export function setScLiked(ids: Set<string>) {
  scLiked = ids;
  set({ liked: union() });
}

let spLiked = new Set<string>();
/** Spotify сообщает свои лайки. */
export function setSpLiked(ids: Set<string>) {
  spLiked = ids;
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
  if (!isLiked(t)) petJoy();
  if (isSc(t)) {
    try {
      const { scToggleLike } = await import("./sc");
      scToggleLike(t);
    } catch (e) {
      set({ error: errText(e) });
    }
    return;
  }
  if (isSp(t)) {
    try {
      const { spToggleLike } = await import("./sp");
      await spToggleLike(t);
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
  if (isYa(t)) api.dislikeTrack(t.id).catch(() => {});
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
