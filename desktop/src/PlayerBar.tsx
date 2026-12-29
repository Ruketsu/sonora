import { useEffect, useMemo, useRef, useState } from "react";
import { api, artistNames, errText, fmtTime, isLocal, isYa, Lyrics, Track } from "./api";
import { Icon, Loader } from "./components";
import { clearDlError, coverOf, useDownloads } from "./downloads";
import { useNav } from "./nav";
import {
  setSleep,
  clearError,
  cycleRepeat,
  dislikeCurrent, dropTrackWave, isTrackWave,
  neverPlay,
  next,
  playAt,
  playTracks,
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

export type NpTab = "queue" | "lyrics" | "history";

/**
 * Плеер-«таблетка» поверх контента. Нажатие на трек открывает «Сейчас играет» справа;
 * пока панель открыта (compact), обложка и название показываются там, а здесь — только управление.
 */
export function PlayerBar({ onTrack, onKaraoke, onQueue, onEq }: { onTrack: () => void; onKaraoke: () => void; onQueue: () => void; onEq: () => void }) {
  const p = usePlayer();
  const nav = useNav();
  const t = p.queue[p.index];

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
    <footer className="player dock-player">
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
            <img src={coverOf(t, 100)} alt="" onClick={onTrack} title="Сейчас играет" style={{ cursor: "pointer" }} />
            <div className="player-meta" onClick={onTrack} title="Сейчас играет" style={{ cursor: "pointer" }}>
              <div className="player-title">
                {t.title}
                {p.ad && <span className="badge" title="Бесплатный Spotify: трек начнётся после рекламы">реклама Spotify</span>}
                {p.sub && <span className="badge" title={`Трек недоступен — играет такой же из ${p.sub}`}>из {p.sub}</span>}
              </div>
              <div className="player-line">
                <div className="player-artists">
                  {t.artists.map((a, k) => (
                    <span key={a.id + k}>
                      {k > 0 && ", "}
                      {a.id && isYa(t) ? <a onClick={() => nav.go({ name: "artist", id: a.id })}>{a.name}</a> : <a onClick={() => nav.go({ name: "find", q: a.name })}>{a.name}</a>}
                    </span>
                  ))}
                </div>
                {isTrackWave() && (
                  <button
                    className="wave-chip"
                    onClick={(e) => {
                      e.stopPropagation();
                      void dropTrackWave();
                    }}
                    title={`${p.wave?.title ?? p.own?.title} — убрать волну по треку`}
                  >
                    По треку <Icon name="close" size={11} />
                  </button>
                )}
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
            {(p.wave || p.own) && (
              <button className="icon-btn" onClick={() => (p.wave ? dislikeCurrent() : neverPlay(t))} title={p.wave ? "Не рекомендовать" : "Больше не ставить в волне"}>
                <Icon name="ban" />
              </button>
            )}
          </>
        ) : (
          <span className="muted">Ничего не играет</span>
        )}
      </div>

      <Transport />

      <div className="player-right">
        <button className="icon-btn" onClick={onKaraoke} title="Текст на весь экран">
          <Icon name="lyrics" />
        </button>
        <button className="icon-btn" onClick={onQueue} title="Очередь">
          <Icon name="queue" />
        </button>
        <SleepButton />
        <button className="icon-btn" onClick={onEq} title="Эквалайзер">
          <Icon name="eq" />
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

/** Кнопки управления и полоска времени — общие для нижнего плеера и панели справа. */
function Transport() {
  const p = usePlayer();
  const t = p.queue[p.index];
  const [drag, setDrag] = useState<number | null>(null);
  const pos = drag ?? p.position;
  // Смена трека сбрасывает незавершённое перетаскивание полоски.
  useEffect(() => setDrag(null), [p.index, p.queue[p.index]?.id]);
  const dur = p.duration || (t?.durationMs ?? 0) / 1000;
  return (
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
            <span>{[p.offline ? "с диска" : null, p.wave?.title ?? p.own?.title].filter(Boolean).join(" · ")}</span>
            {isTrackWave() && (
              <button className="wave-x" onClick={() => void dropTrackWave()} title="Убрать волну по треку" aria-label="Убрать волну по треку">
                <Icon name="close" size={12} />
              </button>
            )}
          </div>
        )}
    </div>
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

/** Панель «Сейчас играет»: обложка, трек, лайк и вкладки Очередь / Текст / История. */
export function NowPlaying({ tab, setTab, onClose, onKaraoke, onEq }: { tab: NpTab; setTab: (t: NpTab) => void; onClose: () => void; onKaraoke: () => void; onEq: () => void }) {
  const p = usePlayer();
  const nav = useNav();
  const t = p.queue[p.index];
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (tab === "queue") ref.current?.querySelector(".q-item.active")?.scrollIntoView({ block: "center" });
  }, [p.index, tab]);
  const art = t ? coverOf(t, 100) : undefined;
  return (
    <>
    {/* Фон панели — цвета обложки: сильно размытая картинка, плавно меняется с треком. */}
    {art && <div key={art} className="np-bg" style={{ backgroundImage: `url("${art}")` }} />}
    <div className="np" ref={ref}>
      <button className="icon-btn np-close" onClick={onClose} title="Свернуть">
        <Icon name="close" size={18} />
      </button>
      {t ? (
        <>
          <img className="np-cover" src={coverOf(t, 400)} alt="" />
          <div className="np-head">
            <div className="grow">
              <div className="np-title">{t.title}</div>
              <div className="np-artist">
                {t.artists.map((a, k) => (
                  <span key={a.id + k}>
                    {k > 0 && ", "}
                    {a.id && isYa(t) ? <a onClick={() => nav.go({ name: "artist", id: a.id })}>{a.name}</a> : <a onClick={() => nav.go({ name: "find", q: a.name })}>{a.name}</a>}
                  </span>
                ))}
              </div>
            </div>
            {!isLocal(t) && (
              <button className={"icon-btn like" + (isLiked(t) ? " on" : "")} onClick={() => toggleLike(t)} title="Мне нравится">
                <Icon name="heart" filled={isLiked(t)} />
              </button>
            )}
          </div>
          <Transport />
          <div className="np-icons">
            <button className={"icon-btn" + (tab === "lyrics" ? " on" : "")} onClick={() => setTab("lyrics")} title="Текст песни">
              <Icon name="lyrics" />
            </button>
            <button className={"icon-btn" + (tab === "queue" ? " on" : "")} onClick={() => setTab("queue")} title="Очередь">
              <Icon name="queue" />
            </button>
            <SleepButton />
            <button className="icon-btn" onClick={onEq} title="Эквалайзер">
              <Icon name="eq" />
            </button>
            <button className="icon-btn" onClick={onKaraoke} title="Текст на весь экран">
              <Icon name="expand" />
            </button>
          </div>
        </>
      ) : (
        <div className="empty">Ничего не играет</div>
      )}
      <div className="tabs q-tabs">
        {(
          [
            ["queue", "Очередь"],
            ["lyrics", "Текст"],
            ["history", "История"],
          ] as const
        ).map(([k, label]) => (
          <button key={k} className={tab === k ? "on" : ""} onClick={() => setTab(k)}>
            {label}
          </button>
        ))}
      </div>
      {tab === "queue" ? <QueueList /> : tab === "history" ? <HistoryList /> : <LyricsPanel onFull={onKaraoke} embedded />}
    </div>
    </>
  );
}

/** История прослушиваний: повторы подряд — одна строка со счётчиком. */
function HistoryList() {
  const p = usePlayer();
  const [items, setItems] = useState<{ t: Track; at: number; count: number }[] | null>(null);
  const cur = p.queue[p.index]?.id;
  useEffect(() => {
    api
      .history(200)
      .then((list) => setItems(list.flatMap((h) => { try { return [{ t: JSON.parse(h.track) as Track, at: h.at, count: h.count }]; } catch { return []; } })))
      .catch(() => setItems([]));
  }, [cur]);
  if (!items) return <Loader />;
  if (!items.length) return <div className="empty">Здесь появятся треки, которые вы слушали</div>;
  const when = (at: number) => {
    const d = new Date(at * 1000);
    const today = new Date().toDateString() === d.toDateString();
    return today ? d.toLocaleTimeString("ru", { hour: "2-digit", minute: "2-digit" }) : d.toLocaleDateString("ru", { day: "numeric", month: "short" });
  };
  return (
    <>
      {items.map(({ t, at, count }, i) => (
        <div key={t.id + ":" + i} className="q-item" onDoubleClick={() => playTracks([t], 0)}>
          <img src={coverOf(t, 50)} alt="" />
          <div className="q-meta" onClick={() => playTracks([t], 0)}>
            <div className="q-title">{t.title}</div>
            <div className="q-artist">{artistNames(t.artists)}</div>
          </div>
          <span className="q-when">
            {count > 1 && <b>×{count} </b>}
            {when(at)}
          </span>
        </div>
      ))}
      <button className="link small" onClick={() => api.historyClear().then(() => setItems([]))}>
        Очистить историю
      </button>
    </>
  );
}

function QueueList() {
  const p = usePlayer();
  return (
    <>
      {(p.wave || isTrackWave()) && (
        <div className="muted small wave-row">
          <span>{p.wave?.title ?? p.own?.title}</span>
          {isTrackWave() && (
            <button className="wave-x" onClick={() => void dropTrackWave()} title="Убрать волну по треку" aria-label="Убрать волну по треку">
              <Icon name="close" size={12} />
            </button>
          )}
        </div>
      )}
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
    </>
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

/** Текст текущего трека: undefined — грузится, null — текста нет. */
function useLyrics(t: Track | undefined) {
  const [lyr, setLyr] = useState<Lyrics | null | undefined>(undefined);
  const [err, setErr] = useState<string | null>(null);
  useEffect(() => {
    setLyr(undefined);
    setErr(null);
    if (!t) return;
    if (!isYa(t)) {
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
  return { lyr, err, lrc };
}

export function LyricsPanel({ onFull, embedded }: { onFull?: () => void; embedded?: boolean }) {
  const p = usePlayer();
  const t = p.queue[p.index];
  const { lyr, err, lrc } = useLyrics(t);
  const box = useRef<HTMLDivElement>(null);
  const cur = lrc ? lrc.findLastIndex((l) => l.t <= p.position + 0.3) : -1;

  useEffect(() => {
    box.current?.querySelector(".lrc.on")?.scrollIntoView({ block: "center", behavior: "smooth" });
  }, [cur]);

  return (
    <div className={embedded ? "lyrics embedded" : "side-panel lyrics"} ref={box}>
      <h3 className="lyrics-head">
        <span>{t ? t.title : "Текст песни"}</span>
        {onFull && lyr && (
          <button className="icon-btn" onClick={onFull} title="Текст на весь экран">
            <Icon name="expand" size={18} />
          </button>
        )}
      </h3>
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

/**
 * Текст на весь экран, как караоке: размытая обложка на фоне, крупные строки,
 * текущая строка «заливается» по мере пения, клик по строке — перемотка, Esc — закрыть.
 */
/** Текущая строка караоке: закрашивается по символам в порядке чтения, а не градиентом по всему блоку. */
function Sung({ text, fill }: { text: string; fill: number }) {
  const n = Math.max(0, Math.min(text.length, Math.floor(text.length * fill)));
  return (
    <>
      <span className="k-sung">{text.slice(0, n)}</span>
      <span className="k-rest">{text.slice(n)}</span>
    </>
  );
}

export function Karaoke({ onClose }: { onClose: () => void }) {
  const p = usePlayer();
  const t = p.queue[p.index];
  const { lyr, err, lrc } = useLyrics(t);
  const box = useRef<HTMLDivElement>(null);
  const cur = lrc ? lrc.findLastIndex((l) => l.t <= p.position + 0.3) : -1;
  const img = t ? coverOf(t, 800) : undefined;

  // Доля спетого в текущей строке — до начала следующей (или до конца трека).
  let fill = 0;
  if (lrc && cur >= 0) {
    const start = lrc[cur].t;
    const end = lrc[cur + 1]?.t ?? (p.duration || start + 5);
    fill = Math.min(1, Math.max(0, (p.position + 0.3 - start) / Math.max(0.5, end - start)));
  }

  useEffect(() => {
    const k = (e: KeyboardEvent) => e.key === "Escape" && onClose();
    window.addEventListener("keydown", k);
    return () => window.removeEventListener("keydown", k);
  }, [onClose]);

  useEffect(() => {
    box.current?.querySelector(".k-line.on")?.scrollIntoView({ block: "center", behavior: "smooth" });
  }, [cur]);

  return (
    <div className="karaoke">
      {img && <div className="k-bg" style={{ backgroundImage: `url("${img}")` }} />}
      <div className="k-shade" />
      <div className="k-top">
        {img && <img src={img} alt="" />}
        <div className="grow">
          <div className="k-title">{t?.title ?? "Ничего не играет"}</div>
          <div className="k-artist">{t ? artistNames(t.artists) : ""}</div>
        </div>
        <button className="icon-btn" onClick={onClose} title="Закрыть (Esc)">
          <Icon name="close" size={22} />
        </button>
      </div>
      <div className="k-lines" ref={box}>
        {!t ? null : err ? (
          <div className="k-empty">{err}</div>
        ) : lyr === undefined ? (
          <Loader />
        ) : lyr === null ? (
          <div className="k-empty">У этого трека нет текста</div>
        ) : lrc ? (
          <>
            <div className="k-pad" />
            {lrc.map((l, i) => (
              <div
                key={i}
                className={"k-line" + (i === cur ? " on" : i < cur ? " past" : "")}
                onClick={() => seek(l.t)}
              >
                {i === cur ? <Sung text={l.s || "♪"} fill={fill} /> : l.s || "♪"}
              </div>
            ))}
            <div className="k-pad" />
          </>
        ) : (
          <pre className="k-plain">{lyr.text}</pre>
        )}
      </div>
    </div>
  );
}
