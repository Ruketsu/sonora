import { check, Update } from "@tauri-apps/plugin-updater";

/** Обновление, которое пользователь выбрал в уведомлении: настройки сразу начнут установку. */
export let pendingInstall: Update | null = null;
export function takePendingInstall() {
  const u = pendingInstall;
  pendingInstall = null;
  return u;
}
export function setPendingInstall(u: Update) {
  pendingInstall = u;
}

const KEY = "update_checked_at";
const EVERY = 12 * 60 * 60 * 1000;

/** Тихая проверка раз в 12 часов (между запусками тоже). Ошибки сети молча пропускаем. */
export async function checkIfDue(): Promise<Update | null> {
  const last = Number(localStorage.getItem(KEY) ?? 0);
  if (Date.now() - last < EVERY) return null;
  try {
    const u = await check();
    localStorage.setItem(KEY, String(Date.now()));
    if (u && localStorage.getItem("update_dismissed") === u.version) return null;
    return u;
  } catch {
    return null;
  }
}
