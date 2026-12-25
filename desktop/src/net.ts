import { useSyncExternalStore } from "react";
import { api } from "./api";

/**
 * Есть ли интернет. navigator.onLine врёт при VPN и виртуальных адаптерах,
 * поэтому при сбое проверяем сами, а пока сети нет — смотрим, не вернулась ли.
 */
let online = true;
let timer: number | undefined;
const listeners = new Set<() => void>();
const back = new Set<() => void>();

export const isOnline = () => online;
/** Сеть вернулась. */
export const onBackOnline = (f: () => void) => void back.add(f);

export async function checkNet(): Promise<boolean> {
  const ok = await api.netOk().catch(() => navigator.onLine);
  const was = online;
  online = ok;
  if (was !== ok) listeners.forEach((l) => l());
  if (ok) {
    window.clearInterval(timer);
    timer = undefined;
    if (!was) back.forEach((f) => f());
  } else timer ??= window.setInterval(() => void checkNet(), 15_000);
  return ok;
}

window.addEventListener("online", () => void checkNet());
window.addEventListener("offline", () => void checkNet());

export function useNetOnline() {
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => online,
  );
}
