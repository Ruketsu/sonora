import { useSyncExternalStore } from "react";
import { api, errText, ScUser, Track } from "./api";
import { setScLiked } from "./player";
import { scCheck, scProxyInit } from "./scNet";

/**
 * SoundCloud: поиск и потоки без входа, профиль — по публичной ссылке (лайки и плейлисты).
 * Сердечко в Sonora хранится на компьютере: в профиль без входа ничего не записать.
 */
interface ScState {
  user: ScUser | null;
  /** Своё и из профиля. */
  mine: Track[];
  loading: boolean;
  error: string | null;
}

let state: ScState = { user: null, mine: [], loading: false, error: null };
let own: Track[] = [];
let profile: Track[] = [];
const listeners = new Set<() => void>();
function set(patch: Partial<ScState>) {
  state = { ...state, ...patch };
  listeners.forEach((l) => l());
}

export function useSc() {
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => state,
  );
}

const USER = "sc_user";
const OWN = "sc_likes";
const PROFILE = "sc_profile";
const read = async <T,>(key: string, def: T): Promise<T> => {
  try {
    const s = await api.getSetting(key);
    return s ? (JSON.parse(s) as T) : def;
  } catch {
    return def;
  }
};
const write = (key: string, v: unknown) => void api.setSetting(key, JSON.stringify(v)).catch(() => {});

function sync() {
  const seen = new Set<string>();
  const mine = [...own, ...profile].filter((t) => !seen.has(t.id) && !!seen.add(t.id));
  set({ mine });
  setScLiked(seen);
}

export async function scInit() {
  void scProxyInit();
  own = await read<Track[]>(OWN, []);
  const user = await read<ScUser | null>(USER, null);
  if (user) profile = await read<Track[]>(PROFILE, []);
  set({ user });
  sync();
  if (user) void scRefresh();
  if (user || own.length) {
    void scCheck();
    window.addEventListener("online", () => void scCheck());
  }
}

export async function scRefresh() {
  const u = state.user;
  if (!u) return;
  set({ loading: true });
  try {
    const list = await api.scLikes(u.id);
    if (state.user?.id !== u.id) return; // профиль уже сменили
    profile = list;
    write(PROFILE, list);
    set({ error: null });
    sync();
  } catch (e) {
    set({ error: errText(e) });
  } finally {
    set({ loading: false });
  }
}

export function scConnect(user: ScUser) {
  profile = [];
  write(USER, user);
  set({ user, error: null });
  sync();
  void scRefresh();
}

export function scDisconnect() {
  profile = [];
  write(USER, null);
  write(PROFILE, []);
  set({ user: null, error: null });
  sync();
}

export function scToggleLike(t: Track) {
  if (own.some((x) => x.id === t.id)) own = own.filter((x) => x.id !== t.id);
  else if (profile.some((x) => x.id === t.id)) throw new Error("Этот лайк стоит в вашем профиле SoundCloud — снять его можно там");
  else own = [t, ...own];
  write(OWN, own);
  sync();
}
