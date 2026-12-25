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
const EVERY = 24 * 60 * 60 * 1000;

/** Автопроверка включена? (по умолчанию да) */
export function autoCheckOn() {
  return localStorage.getItem("update_auto") !== "0";
}
export function setAutoCheck(v: boolean) {
  localStorage.setItem("update_auto", v ? "1" : "0");
}
/** Когда последний раз проверяли (мс), 0 — ещё не проверяли. */
export function lastChecked() {
  return Number(localStorage.getItem(KEY) ?? 0);
}
export function markChecked() {
  localStorage.setItem(KEY, String(Date.now()));
}

/** Проверяли ли уже после этого запуска. */
let checkedThisRun = false;

/**
 * Тихая проверка при каждом запуске; если приложение не закрывают — ещё раз в сутки.
 * Без сети молча пропускаем и пробуем при следующем вызове.
 */
export async function checkIfDue(): Promise<Update | null> {
  if (!autoCheckOn()) return null;
  const last = Number(localStorage.getItem(KEY) ?? 0);
  if (checkedThisRun && Date.now() - last < EVERY) return null;
  try {
    const u = await check();
    checkedThisRun = true;
    localStorage.setItem(KEY, String(Date.now()));
    if (u && localStorage.getItem("update_dismissed") === u.version) return null;
    return u;
  } catch {
    return null;
  }
}
