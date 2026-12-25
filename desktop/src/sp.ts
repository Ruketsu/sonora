import { useSyncExternalStore } from "react";
import { invoke } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";
import { api, errText, SpList, SpPlayback, SpUser, Track } from "./api";
import { connectSp, setSpLiked, spPlayback } from "./player";

/**
 * Spotify: пользователь входит на странице Spotify в отдельном окне, дальше окно скрыто.
 * Sonora просит у него библиотеку и включает треки обычным веб-плеером Spotify
 * (src-tauri/src/sp.rs, shared/spotify-bridge.js).
 */
interface SpState {
  /** Пользователь подключал Spotify — окно поднимается вместе с приложением. */
  on: boolean;
  user: SpUser | null;
  /** Окно ещё открывается. */
  starting: boolean;
  error: string | null;
  mine: Track[] | null;
  mineError: string | null;
  lists: SpList[] | null;
  /** Откуда звук: сам Spotify или другие сервисы. */
  own: boolean;
}

let state: SpState = { on: false, user: null, starting: false, error: null, mine: null, mineError: null, lists: null, own: true };
const listeners = new Set<() => void>();
function set(patch: Partial<SpState>) {
  state = { ...state, ...patch };
  listeners.forEach((l) => l());
}
export function useSp() {
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => state,
  );
}

const USER = "sp_user";
const LIKES = "sp_likes";
const LISTS = "sp_lists";
const OWN = "sp_own_sound";
const read = async <T,>(key: string, def: T): Promise<T> => {
  try {
    const s = await api.getSetting(key);
    return s ? (JSON.parse(s) as T) : def;
  } catch {
    return def;
  }
};
const write = (key: string, v: unknown) => void api.setSetting(key, JSON.stringify(v)).catch(() => {});

// ---------- разговор с окном Spotify ----------

type Msg =
  | { t: "ready"; user: SpUser | null; error?: string }
  | { t: "reply"; id: number; ok: boolean; r?: unknown; error?: string }
  | SpPlayback;

let ready = false;
let waiters: (() => void)[] = [];
let seq = 0;
const pending = new Map<number, { ok: (v: unknown) => void; fail: (e: Error) => void }>();
/** Идёт вход: как только аккаунт появится, окно прячем. */
let loggingIn = false;

function whenReady(ms = 45_000) {
  if (ready) return Promise.resolve();
  return new Promise<void>((ok, fail) => {
    const t = window.setTimeout(() => fail(new Error("Spotify не загрузился — проверьте связь")), ms);
    waiters.push(() => {
      window.clearTimeout(t);
      ok();
    });
  });
}

export async function spCall<T>(method: string, args: Record<string, unknown> = {}, ms = 30_000): Promise<T> {
  await whenReady();
  const id = ++seq;
  return new Promise<T>((ok, fail) => {
    const t = window.setTimeout(() => {
      pending.delete(id);
      fail(new Error("Spotify долго не отвечает"));
    }, ms);
    const done = <A extends unknown[]>(f: (...a: A) => void) => (...a: A) => {
      window.clearTimeout(t);
      pending.delete(id);
      f(...a);
    };
    pending.set(id, { ok: done(ok as (v: unknown) => void), fail: done(fail) });
    invoke("sp_call", { id, method, args }).catch((e) => pending.get(id)?.fail(new Error(errText(e))));
  });
}

void listen<string>("sp-msg", ({ payload }) => {
  let m: Msg;
  try {
    m = JSON.parse(payload) as Msg;
  } catch {
    return;
  }
  if (m.t === "reply") {
    const p = pending.get(m.id);
    if (m.ok) p?.ok(m.r);
    else p?.fail(new Error(m.error ?? "Ошибка Spotify"));
  } else if (m.t === "ready") onReady(m.user, m.error);
  else spPlayback(m);
});

function onReady(user: SpUser | null, error?: string) {
  if (!user) {
    // Открытая страница без входа. Во время входа это нормально, иначе сессия закончилась.
    if (loggingIn) return;
    set({ starting: false, error: error ?? (state.on ? "Сессия Spotify закончилась — войдите снова" : null) });
    return;
  }
  ready = true;
  waiters.splice(0).forEach((f) => f());
  if (loggingIn) {
    loggingIn = false;
    void invoke("sp_hide");
  }
  write(USER, user);
  set({ on: true, user, starting: false, error: null });
  void spRefresh();
}

// Пользователь закрыл окно крестиком, не войдя.
void listen("sp-hidden", () => {
  if (loggingIn) {
    loggingIn = false;
    set({ starting: false });
  }
});

// ---------- вход и выход ----------

export async function spInit() {
  const [user, own] = await Promise.all([read<SpUser | null>(USER, null), read(OWN, true)]);
  set({ own });
  if (!user) return;
  const [mine, lists] = await Promise.all([read<Track[] | null>(LIKES, null), read<SpList[] | null>(LISTS, null)]);
  set({ on: true, user, mine, lists, starting: true });
  setSpLiked(new Set((mine ?? []).map((t) => t.id)));
  await start();
}

async function start() {
  set({ starting: true, error: null });
  try {
    await invoke("sp_start");
    await whenReady(60_000);
  } catch (e) {
    if (!ready) set({ starting: false, error: state.error ?? errText(e) });
  }
}

/** «Повторить», если окно не загрузилось. */
export async function spRetry() {
  ready = false;
  set({ starting: true, error: null });
  try {
    await invoke("sp_reload");
    await whenReady(60_000);
  } catch (e) {
    if (!ready) set({ starting: false, error: state.error ?? errText(e) });
  }
}

export async function spLogin() {
  loggingIn = true;
  ready = false;
  set({ starting: true, error: null });
  try {
    await invoke("sp_open_login");
  } catch (e) {
    loggingIn = false;
    set({ starting: false, error: errText(e) });
  }
}

export async function spLogout() {
  ready = false;
  loggingIn = false;
  pending.forEach((p) => p.fail(new Error("Вы вышли из Spotify")));
  spPlayback({ t: "error", id: "", text: "Вы вышли из Spotify" });
  set({ on: false, user: null, mine: null, lists: null, error: null, mineError: null, starting: false });
  setSpLiked(new Set());
  write(USER, null);
  write(LIKES, null);
  write(LISTS, null);
  await invoke("sp_logout").catch(() => {});
}

export const spShow = () => void invoke("sp_show").catch(() => {});

export function setSpOwn(own: boolean) {
  write(OWN, own);
  set({ own });
}

/** Может ли звук идти из самого Spotify. */
const spSounds = () => state.on && state.own && !!state.user?.sound && !(state.error && !ready);
connectSp({ call: spCall, sounds: spSounds });

// ---------- библиотека ----------

export async function spRefresh() {
  const save = (key: string, v: unknown) => state.on && write(key, v);
  await Promise.all([
    spCall<Track[]>("likes", {}, 120_000)
      .then((mine) => {
        set({ mine, mineError: null });
        setSpLiked(new Set(mine.map((t) => t.id)));
        save(LIKES, mine);
      })
      .catch((e) => set({ mineError: errText(e) })),
    spCall<SpList[]>("lists", {}, 60_000)
      .then((lists) => {
        set({ lists });
        save(LISTS, lists);
      })
      .catch(() => set({ lists: state.lists ?? [] })),
  ]);
}

/** Лайк сразу уходит в Spotify; если не вышло — возвращаем как было. */
export async function spToggleLike(t: Track) {
  if (!state.user) throw new Error("Сначала войдите в Spotify");
  const before = state.mine ?? [];
  const was = before.some((x) => x.id === t.id);
  const put = (mine: Track[]) => {
    set({ mine });
    setSpLiked(new Set(mine.map((x) => x.id)));
  };
  put(was ? before.filter((x) => x.id !== t.id) : [t, ...before]);
  try {
    await spCall("like", { id: t.id.slice(3), on: !was });
    write(LIKES, state.mine);
  } catch (e) {
    put(before);
    throw e;
  }
}
