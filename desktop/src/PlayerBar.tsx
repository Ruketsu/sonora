import { useEffect, useMemo, useRef, useState } from "react";
import { api, artistNames, errText, fmtTime, isLocal, isVk, Lyrics } from "./api";
import { Icon, Loader } from "./components";
import { clearDlError, coverOf, useDownloads } from "./downloads";
import { useNav } from "./nav";
import {
  setSleep,
  clearError,
  cycleRepeat,
  dislikeCurrent,
  next,
  playAt,
  prev,
  removeFromQueue,
  seek,
  setVolume,
  toggle,
  toggleLike,
  isLiked,
  toggleMute,
  toggleShuffle,
  usePlayer,
} from "./player";

export type Panel = "lyrics" | "queue" | null;

export function PlayerBar({ panel, setPanel }: { panel: Panel; setPanel: (p: Panel) => void }) {
  const p = usePlayer();
  const nav = useNav();
  const t = p.queue[p.index];
  const [drag, setDrag] = useState<number | null>(null);
  const pos = drag ?? p.position;
  // Смена трека сбрасывает незавершённое перетаскивание полоски.
  useEffect(() => setDrag(null), [p.index, p.queue[p.index]?.id]);
  const dur = p.duration || (t?.durationMs ?? 0) / 1000;

  // Пробел — пауза, стрелки — перемотка (если фокус не в поле ввода).
  useEffect(() => {
    const h = (e: KeyboardEvent) => {
      const tag = (e.target as HTMLElement)?.tagName;
      if (tag === "INPUT" || tag === "TEXTAREA") return;
      if (e.code === "Space") {
        e.preventDefault();
        toggle();
      } else if (e.code === "ArrowRight" && e.ctrlKey) next();
      else if (e.code === "ArrowLeft" && e.ctrlKey) prev();
      else if (e.code === "ArrowRight") seek(p.position + 5);
      else if (e.code === "ArrowLeft") seek(p.position - 5);
    };
    window.addEventListener("keydown", h);
    return () => window.removeEventListener("keydown", h);
  }, [p.position]);

  const dl = useDownloads();
  const toast = p.error ?? (dl.lastError ? `Загрузка: ${dl.lastError}` : null);

  return (
    <footer className="player">
      {toast && (
        <div
          className="player-error"
          onClick={() => {
            clearError();
            clearDlError();
          }}
        >
          {toast} — нажмите, чтобы скрыть
        </div>
      )}
      <div className="player-track">
        {t ? (
          <>
            <img src={coverOf(t, 100)} alt="" />
            <div className="player-meta">
              <div className="player-title">{t.title}</div>
              <div className="player-artists">
                {t.artists.map((a, k) => (
                  <span key={a.id + k}>
                    {k > 0 && ", "}
                    {a.id ? <a onClick={() => nav.go({ name: "artist", id: a.id })}>{a.name}</a> : a.name}
                  </span>
                ))}
              </div>
            </div>
            {!isLocal(t) && (
              <button
                className={"icon-btn like" + (isLiked(t) ? " on" : "")}
                onClick={() => toggleLike(t)}
                title="Мне нравится"
              >
                <Icon name="heart" filled={isLiked(t)} />
              </button>
            )}
            {p.wave && (
              <button className="icon-btn" onClick={dislikeCurrent} title="Не рекомендовать">
                <Icon name="ban" />
              </button>
            )}
          </>
        ) : (
          <span className="muted">Ничего не играет</span>
        )}
      </div>

      <div className="player-center">
        <div className="controls">
          <button
            className={"icon-btn" + (p.shuffle ? " on" : "")}
            onClick={toggleShuffle}
            disabled={!!p.wave || !!p.own}
            title="Перемешать"
          >
            <Icon name="shuffle" size={18} />
          </button>
          <button className="icon-btn" onClick={prev} title="Назад">
            <Icon name="prev" />
          </button>
          <button className="play-btn" onClick={toggle} title={p.playing ? "Пауза" : "Играть"}>
            {p.loading ? <span className="spin" /> : <Icon name={p.playing ? "pause" : "play"} size={22} />}
          </button>
          <button className="icon-btn" onClick={() => next()} title="Дальше">
            <Icon name="next" />
          </button>
          <button
            className={"icon-btn repeat" + (p.repeat !== "off" ? " on" : "")}
            onClick={cycleRepeat}
            disabled={!!p.wave || !!p.own}
            title={p.repeat === "one" ? "Повтор трека" : p.repeat === "all" ? "Повтор очереди" : "Без повтора"}
          >
            <Icon name="repeat" size={18} />
            {p.repeat === "one" && <span className="dot">1</span>}
          </button>
        </div>
        <div className="seek">
          <span>{fmtTime(pos)}</span>
          <input
            type="range"
            min={0}
            max={dur || 1}
            step={0.1}
            value={Math.min(pos, dur || 1)}
            onChange={(e) => setDrag(Number(e.target.value))}
            onMouseUp={() => {
              if (drag != null) seek(drag);
              setDrag(null);
            }}
            onKeyUp={() => {
              if (drag != null) seek(drag);
              setDrag(null);
            }}
            style={{ ["--p" as string]: `${dur ? (pos / dur) * 100 : 0}%` }}
          />
          <span>{fmtTime(dur)}</span>
        </div>
        {(p.wave || p.own || p.offline) && (
          <div className="wave-label">
            {[p.offline ? "с диска" : null, p.wave?.title ?? p.own?.title].filter(Boolean).join(" · ")}
          </div>
        )}
      </div>

      <div className="player-right">
        <SleepButton />
        <button
          className={"icon-btn" + (panel === "lyrics" ? " on" : "")}
          onClick={() => setPanel(panel === "lyrics" ? null : "lyrics")}
          title="Текст песни"
        >
          <Icon name="lyrics" />
        </button>
        <button
          className={"icon-btn" + (panel === "queue" ? " on" : "")}
          onClick={() => setPanel(panel === "queue" ? null : "queue")}
          title="Очередь"
        >
          <Icon name="queue" />
        </button>
        <button className="icon-btn" onClick={toggleMute} title="Звук">
          <Icon name={p.muted || p.volume === 0 ? "mute" : "volume"} />
        </button>
        <input
          className="volume"
          type="range"
          min={0}
          max={1}
          step={0.01}
          value={p.muted ? 0 : p.volume}
          onChange={(e) => setVolume(Number(e.target.value))}
          onWheel={(e) => setVolume(p.volume + (e.deltaY < 0 ? 0.05 : -0.05))}
          style={{ ["--p" as string]: `${(p.muted ? 0 : p.volume) * 100}%` }}
        />
      </div>
    </footer>
  );
}

// ---------- таймер сна ----------

const SLEEP_OPTIONS = [5, 15, 30, 45, 60, 90, 120];

function SleepButton() {
  const p = usePlayer();
  const [open, setOpen] = useState(false);
  const [, tick] = useState(0);
  const ref = useRef<HTMLDivElement>(null);

  // Обновляем отображение оставшегося времени раз в секунду.
  useEffect(() => {
    if (p.sleep?.mode !== "time") return;
    const id = window.setInterval(() => tick((n) => n + 1), 1000);
    return () => window.clearInterval(id);
  }, [p.sleep]);

  useEffect(() => {
    if (!open) return;
    const h = (e: MouseEvent) => {
      if (ref.current && !ref.current.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener("mousedown", h);
    return () => document.removeEventListener("mousedown", h);
  }, [open]);

  const label =
    p.sleep?.mode === "time"
      ? fmtTime(Math.max(0, (p.sleep.at - Date.now()) / 1000))
      : p.sleep?.mode === "track"
        ? "конец трека"
        : null;

  const pick = (v: number | "track" | null) => {
    setSleep(v);
    setOpen(false);
  };

  return (
    <div className="sleep" ref={ref}>
      <button
        className={"icon-btn sleep-btn" + (p.sleep ? " on" : "")}
        onClick={() => setOpen(!open)}
        title="Таймер сна"
      >
        <Icon name="timer" />
        {label && <span className="sleep-left">{label}</span>}
      </button>
      {open && (
        <div className="menu sleep-menu">
          <div className="menu-head">Остановить воспроизведение</div>
          {SLEEP_OPTIONS.map((m) => (
            <button
              key={m}
              className={p.sleep?.mode === "time" && p.sleep.minutes === m ? "on" : ""}
              onClick={() => pick(m)}
            >
              через {m < 60 ? `${m} мин` : m % 60 ? `${Math.floor(m / 60)} ч ${m % 60} мин` : `${m / 60} ч`}
            </button>
          ))}
          <button className={p.sleep?.mode === "track" ? "on" : ""} onClick={() => pick("track")}>
            в конце трека
          </button>
          <button
            onClick={() => {
              const v = prompt("Через сколько минут остановить?", "40");
              const n = Number(v);
              if (v && n > 0) pick(n);
              else setOpen(false);
            }}
          >
            своё время…
          </button>
          {p.sleep && (
            <button className="danger" onClick={() => pick(null)}>
              Выключить таймер
            </button>
          )}
        </div>
      )}
    </div>
  );
}

// ---------- правая панель: очередь ----------

export function QueuePanel() {
  const p = usePlayer();
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    ref.current?.querySelector(".q-item.active")?.scrollIntoView({ block: "center" });
  }, [p.index]);
  return (
    <div className="side-panel" ref={ref}>
      <h3>Очередь{p.wave ? ` · ${p.wave.title}` : ""}</h3>
      {!p.queue.length && <div className="empty">Очередь пуста</div>}
      {p.queue.map((t, i) => (
        <div
          key={t.id + ":" + i}
          className={"q-item" + (i === p.index ? " active" : "") + (i < p.index ? " past" : "")}
          onDoubleClick={() => playAt(i)}
        >
          <img src={coverOf(t, 50)} alt="" />
          <div className="q-meta" onClick={() => playAt(i)}>
            <div className="q-title">{t.title}</div>
            <div className="q-artist">{artistNames(t.artists)}</div>
          </div>
          {i !== p.index && (
            <button className="icon-btn small" onClick={() => removeFromQueue(i)} title="Убрать">
              <Icon name="close" size={14} />
            </button>
          )}
        </div>
      ))}
    </div>
  );
}

// ---------- правая панель: текст ----------

function parseLrc(text: string) {
  const lines: { t: number; s: string }[] = [];
  for (const raw of text.split(/\r?\n/)) {
    const stamps = [...raw.matchAll(/\[(\d+):(\d+(?:\.\d+)?)\]/g)];
    if (!stamps.length) continue;
    const s = raw.replace(/\[[^\]]*\]/g, "").trim();
    for (const m of stamps) lines.push({ t: Number(m[1]) * 60 + Number(m[2]), s });
  }
  return lines.sort((a, b) => a.t - b.t);
}

export function LyricsPanel() {
  const p = usePlayer();
  const t = p.queue[p.index];
  const [lyr, setLyr] = useState<Lyrics | null | undefined>(undefined);
  const [err, setErr] = useState<string | null>(null);
  const box = useRef<HTMLDivElement>(null);

  useEffect(() => {
    setLyr(undefined);
    setErr(null);
    if (!t) return;
    if (isLocal(t) || isVk(t)) {
      setLyr(null); // у своих файлов текста из сервиса нет
      return;
    }
    let alive = true;
    api
      .lyrics(t.id)
      .then((l) => alive && setLyr(l))
      .catch((e) => alive && setErr(errText(e)));
    return () => {
      alive = false;
    };
  }, [t?.id]);

  const lrc = useMemo(() => (lyr?.synced ? parseLrc(lyr.text) : null), [lyr]);
  const cur = lrc ? lrc.findLastIndex((l) => l.t <= p.position + 0.3) : -1;

  useEffect(() => {
    box.current?.querySelector(".lrc.on")?.scrollIntoView({ block: "center", behavior: "smooth" });
  }, [cur]);

  return (
    <div className="side-panel lyrics" ref={box}>
      <h3>{t ? t.title : "Текст песни"}</h3>
      {!t ? (
        <div className="empty">Ничего не играет</div>
      ) : err ? (
        <div className="empty">{err}</div>
      ) : lyr === undefined ? (
        <Loader />
      ) : lyr === null ? (
        <div className="empty">Текста нет</div>
      ) : lrc ? (
        lrc.map((l, i) => (
          <div key={i} className={"lrc" + (i === cur ? " on" : "")} onClick={() => seek(l.t)}>
            {l.s || "♪"}
          </div>
        ))
      ) : (
        <pre className="plain-lyrics">{lyr.text}</pre>
      )}
    </div>
  );
}
