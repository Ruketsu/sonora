import { api, Track } from "./api";
import { download } from "./downloads";

/**
 * Автоскачивание НОВЫХ лайков. Чтобы при включении не скачать сразу всю
 * коллекцию, запоминаем, какие лайки уже были («seen»), и качаем только появившиеся после.
 */
const ENABLED = "auto_download_likes";
const SEEN = "auto_download_seen";

export async function isAutoDownload(): Promise<boolean> {
  try {
    return (await api.getSetting(ENABLED)) === "1";
  } catch {
    return false;
  }
}

/** Включение запоминает текущие лайки как уже известные. */
export async function setAutoDownload(on: boolean, currentLikedIds: string[]) {
  await api.setSetting(ENABLED, on ? "1" : "0");
  if (on) await api.setSetting(SEEN, JSON.stringify(currentLikedIds));
}

/** Скачивает лайки, которых не было при прошлой проверке (например, лайкнутые на телефоне). */
export async function syncAutoDownload(likedIds: string[]) {
  if (!(await isAutoDownload())) return;
  let seen: string[] = [];
  try {
    seen = JSON.parse((await api.getSetting(SEEN)) ?? "[]");
  } catch {
    /* повреждённое значение — считаем пустым */
  }
  const known = new Set(seen);
  const fresh = likedIds.filter((id) => !known.has(id));
  if (fresh.length) {
    const tracks = await api.tracksByIds(fresh.slice(0, 200));
    download(tracks);
  }
  await api.setSetting(SEEN, JSON.stringify(likedIds));
}

/** Лайк из приложения — скачиваем сразу. */
export async function onLiked(t: Track) {
  if (await isAutoDownload()) download([t]);
}
