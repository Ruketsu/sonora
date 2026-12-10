import { useEffect, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import { emitTo, listen } from "@tauri-apps/api/event";

// Свои значки: components.tsx тянет за собой плеер, а мини-окну он не нужен.
const PATHS: Record<string, string> = {
  play: "M8 5v14l11-7z",
  pause: "M6 5h4v14H6zM14 5h4v14h-4z",
  next: "M6 6l8.5 6L6 18zM16 6h2v12h-2z",
  prev: "M18 6l-8.5 6L18 18zM6 6h2v12H6z",
  close: "M6 6l12 12M18 6 6 18",
  music: "M9 18V5l12-2v13M9 18a3 3 0 1 1-6 0 3 3 0 0 1 6 0zM21 16a3 3 0 1 1-6 0 3 3 0 0 1 6 0z",
};
const FILLED = new Set(["play", "pause", "next", "prev"]);

function Icon({ name, size = 20 }: { name: string; size?: number }) {
  const fill = FILLED.has(name);
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill={fill ? "currentColor" : "none"} stroke={fill ? "none" : "currentColor"} strokeWidth={2} strokeLinecap="round" strokeLinejoin="round">
      <path d={PATHS[name]} />
    </svg>
  );
}

interface MiniState {
  title: string | null;
  artist: string | null;
  cover: string | null;
  playing: boolean;
  position: number;
  duration: number;
}

/** Мини-плеер: маленькое окно поверх остальных; управляет главным окном через события. */
export function MiniPlayer() {
  const [s, setS] = useState<MiniState | null>(null);
  useEffect(() => {
    const un = listen<MiniState>("player-state", (e) => setS(e.payload));
    void emitTo("main", "mini-ready").catch(() => {});
    return () => void un.then((f) => f());
  }, []);
  const cmd = (a: string) => void emitTo("main", "mini-cmd", a).catch(() => {});
  const pct = s && s.duration ? Math.min(100, (s.position / s.duration) * 100) : 0;
  return (
    <div className="mini" data-tauri-drag-region>
      <div className="mini-cover" data-tauri-drag-region>
        {s?.cover ? <img src={s.cover} alt="" draggable={false} /> : <Icon name="music" size={22} />}
      </div>
      <div className="mini-text" data-tauri-drag-region>
        <b data-tauri-drag-region>{s?.title ?? "Ничего не играет"}</b>
        <small data-tauri-drag-region>{s?.artist ?? "Sonora"}</small>
        <div className="mini-bar">
          <div style={{ width: `${pct}%` }} />
        </div>
      </div>
      <div className="mini-btns">
        <button onClick={() => cmd("prev")} title="Предыдущий">
          <Icon name="prev" size={18} />
        </button>
        <button className="main" onClick={() => cmd("toggle")} title={s?.playing ? "Пауза" : "Играть"}>
          <Icon name={s?.playing ? "pause" : "play"} size={20} />
        </button>
        <button onClick={() => cmd("next")} title="Следующий">
          <Icon name="next" size={18} />
        </button>
        <button onClick={() => void invoke("mini_toggle")} title="Закрыть мини-плеер">
          <Icon name="close" size={14} />
        </button>
      </div>
    </div>
  );
}
