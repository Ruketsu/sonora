import { useSyncExternalStore } from "react";
import { listen } from "@tauri-apps/api/event";
import { api, errText, Track, VkUser, vkToTrack } from "./api";
import { setSubSource, setVkLiked } from "./player";

/** Состояние VK: undefined — проверяем вход, null — не вошли. */
interface VkState {
  user: VkUser | null | undefined;
  error: string | null;
  /** «Мои аудиозаписи» — они же лайки VK. */
  mine: Track[] | null;
  mineError: string | null;
}

let state: VkState = { user: undefined, error: null, mine: null, mineError: null };
const listeners = new Set<() => void>();
function set(patch: Partial<VkState>) {
  state = { ...state, ...patch };
  setSubSource("vk", !!state.user);
  listeners.forEach((l) => l());
}

export function useVk() {
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => state,
  );
}

const norm = (t: Track) => `${t.artists[0]?.name ?? ""}|${t.title}`.toLowerCase().trim();

/** Чужие треки (из поиска/каталога), добавленные к себе: id → id своей копии. */
const copies = new Map<string, string>();

function syncLiked() {
  const mine = state.mine ?? [];
  const ids = new Set(mine.map((t) => t.id));
  copies.forEach((_, orig) => ids.add(orig));
  setVkLiked(ids, new Set(mine.map(norm)));
}

export async function vkCheck() {
  set({ error: null });
  try {
    const user = await api.vkAccount();
    set({ user });
    if (user) void vkLoadMine();
  } catch (e) {
    set({ user: null, error: errText(e) });
  }
}

export async function vkLoadMine() {
  try {
    const list = await api.vkMy();
    set({ mine: list.map(vkToTrack), mineError: null });
    syncLiked();
  } catch (e) {
    set({ mineError: errText(e) });
  }
}

export function vkLogout() {
  void api.vkLogout();
  copies.clear();
  set({ user: null, mine: null });
  setVkLiked(new Set(), new Set());
}

function parse(id: string) {
  const [o, i] = id.slice(3).split("_");
  return { ownerId: Number(o), id: Number(i) };
}

/** Лайк VK = добавить в «Мои аудиозаписи», снять — удалить свою копию. */
export async function vkToggleLike(t: Track, liked: boolean) {
  const mine = state.mine ?? [];
  if (!liked) {
    const { ownerId, id } = parse(t.id);
    const accessKey = t.vkId?.split("_")[2] ?? null;
    const newId = await api.vkAdd(ownerId, id, accessKey);
    const uid = state.user?.id ?? 0;
    const copy: Track = { ...t, id: `vk:${uid}_${newId}`, vkId: `${uid}_${newId}` };
    if (copy.id !== t.id) copies.set(t.id, copy.id);
    set({ mine: [copy, ...mine] });
  } else {
    const key = norm(t);
    const own = mine.find((m) => m.id === t.id) ?? mine.find((m) => m.id === copies.get(t.id)) ?? mine.find((m) => norm(m) === key);
    if (own) {
      const { ownerId, id } = parse(own.id);
      await api.vkDelete(ownerId, id);
      set({ mine: mine.filter((m) => m.id !== own.id) });
    }
    copies.delete(t.id);
  }
  syncLiked();
}

// Окно входа сообщает об успехе; сервер — о протухшей сессии.
void listen("vk-login", () => void vkCheck());
void listen("vk-logout", () => {
  set({ user: null, mine: null, error: "Сессия VK истекла — войдите снова" });
  setVkLiked(new Set(), new Set());
});
