import { ReactNode, useEffect, useRef, useState } from "react";
import { api, canDownload, errText, fmtTime, isSc, isSp, isLocal, isVk, isYa, Track } from "./api";
import { cancelDownloads, coverOf, download, removeDownload, saveAsFile, shareFile, showFile, useDownloads } from "./downloads";
import { AddDialog } from "./ListsView";
import { SRC_TAG, srcOf } from "./mylists";
import { useNav } from "./nav";
import { addToQueue, isLiked, playTracks, toggle, toggleLike, usePlayer, startTrackWave, neverPlay, neverPlayArtist } from "./player";

// ---------- иконки ----------

const PATHS: Record<string, string> = {
  chevron: "M9 6l6 6-6 6",
  chevronLeft: "M15 6l-6 6 6 6",
  grid: "M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z",
  radio: "M12 9.5a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5M5.6 5.6a9 9 0 0 0 0 12.8M18.4 5.6a9 9 0 0 1 0 12.8M8.5 8.5a5 5 0 0 0 0 7M15.5 8.5a5 5 0 0 1 0 7",
  eq: "M6 4v16M12 4v16M18 4v16M4 14h4M10 8h4M16 16h4",
  moon: "M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5z",
  play: "M8 5v14l11-7z",
  pause: "M6 5h4v14H6zM14 5h4v14h-4z",
  next: "M6 6l8.5 6L6 18zM16 6h2v12h-2z",
  prev: "M18 6l-8.5 6L18 18zM6 6h2v12H6z",
  heart: "M12 21s-7.5-4.6-9.6-9.3C.9 8.2 3.1 4.5 6.8 4.5c2 0 3.6 1.1 5.2 3 1.6-1.9 3.2-3 5.2-3 3.7 0 5.9 3.7 4.4 7.2C19.5 16.4 12 21 12 21z",
  shuffle: "M16 3h5v5M4 20 21 3M21 16v5h-5M15 15l6 6M4 4l5 5",
  repeat: "M17 1l4 4-4 4M3 11V9a4 4 0 0 1 4-4h14M7 23l-4-4 4-4M21 13v2a4 4 0 0 1-4 4H3",
  volume: "M11 5 6 9H2v6h4l5 4zM15.5 8.5a5 5 0 0 1 0 7M19 5a10 10 0 0 1 0 14",
  mute: "M11 5 6 9H2v6h4l5 4zM23 9l-6 6M17 9l6 6",
  home: "M3 11l9-8 9 8v10a1 1 0 0 1-1 1h-5v-7H9v7H4a1 1 0 0 1-1-1z",
  search: "M11 4a7 7 0 1 0 0 14 7 7 0 0 0 0-14zM21 21l-5-5",
  library: "M4 4h3v16H4zM10 4h3v16h-3zM16 5l3-1 3 15-3 1z",
  lyrics: "M4 6h16M4 12h10M4 18h7M18 14v6a2 2 0 1 1-2-2h2",
  queue: "M3 6h13M3 12h13M3 18h9M18 14v6l4-3z",
  more: "M5 12h.01M12 12h.01M19 12h.01",
  back: "M15 18l-6-6 6-6",
  ban: "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM5.6 5.6l12.8 12.8",
  plus: "M12 5v14M5 12h14",
  wave: "M2 13c3 0 3-6 6-6s3 10 6 10 3-12 6-12 2 8 2 8",
  close: "M6 6l12 12M18 6 6 18",
  expand: "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5",
  user: "M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM4 21a8 8 0 0 1 16 0",
  mic: "M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3zM5 11a7 7 0 0 0 14 0M12 18v3",
  trash: "M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13",
  download: "M12 3v12M7 10l5 5 5-5M5 21h14",
  check: "M5 12l5 5L20 7",
  timer: "M12 8v5l3 2M9 2h6M12 22a9 9 0 1 0 0-18 9 9 0 0 0 0 18z",
  folder: "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z",
  music: "M9 18V5l12-2v13M9 18a3 3 0 1 1-6 0 3 3 0 0 1 6 0zM21 16a3 3 0 1 1-6 0 3 3 0 0 1 6 0z",
  settings: "M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z",
  offline: "M2 2l20 20M8.5 16.4a5 5 0 0 1 7 0M5 12.9a10 10 0 0 1 5.2-2.8M19 12.9a10 10 0 0 0-2-1.5M2 8.8a15 15 0 0 1 4.2-2.6M22 8.8A15 15 0 0 0 10.7 5M12 20h.01",
};
const FILLED = new Set(["play", "pause", "next", "prev"]);

export function Icon({ name, size = 20, filled }: { name: string; size?: number; filled?: boolean }) {
  const fill = filled ?? FILLED.has(name);
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill={fill ? "currentColor" : "none"}
      stroke={fill ? "none" : "currentColor"}
      strokeWidth={2}
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden
    >
      <path d={PATHS[name]} />
    </svg>
  );
}

// ---------- загрузка данных ----------

export function useAsync<T>(fn: () => Promise<T>, deps: unknown[]) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [tick, setTick] = useState(0);
  useEffect(() => {
    let alive = true;
    setLoading(true);
    setError(null);
    fn()
      .then((d) => alive && setData(d))
      .catch((e) => alive && setError(errText(e)))
      .finally(() => alive && setLoading(false));
    return () => {
      alive = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, tick]);
  return { data, error, loading, reload: () => setTick((t) => t + 1), setData };
}

export function Loader() {
  return <div className="loader" />;
}

export function ErrorBox({ text, onRetry }: { text: string; onRetry?: () => void }) {
  return (
    <div className="error-box">
      <span>{text}</span>
      {onRetry && <button onClick={onRetry}>Повторить</button>}
    </div>
  );
}

export function Async<T>({
  state,
  children,
}: {
  state: { data: T | null; error: string | null; loading: boolean; reload: () => void };
  children: (d: T) => ReactNode;
}) {
  if (state.error) return <ErrorBox text={state.error} onRetry={state.reload} />;
  if (state.loading && state.data == null) return <Loader />;
  if (state.data == null) return null;
  return <>{children(state.data)}</>;
}

// ---------- карточки ----------

export function Card({
  image,
  title,
  subtitle,
  round,
  onClick,
}: {
  image?: string;
  title: string;
  subtitle?: string;
  round?: boolean;
  onClick: () => void;
}) {
  return (
    <button className="card" onClick={onClick} title={title}>
      <div className={"card-img" + (round ? " round" : "")}>
        {image ? <img src={image} alt="" loading="lazy" /> : <Icon name="wave" size={40} />}
      </div>
      <div className="card-title">{title}</div>
      {subtitle && <div className="card-sub">{subtitle}</div>}
    </button>
  );
}

export function Section({ title, children, action }: { title: string; children: ReactNode; action?: ReactNode }) {
  return (
    <section className="section">
      <div className="section-head">
        <h2>{title}</h2>
        {action}
      </div>
      {children}
    </section>
  );
}

// ---------- список треков ----------

export function TrackList({
  tracks,
  showAlbum = true,
  numbered = false,
  onRemove,
  single = false,
  tagged = false,
  onMove,
}: {
  tracks: Track[];
  showAlbum?: boolean;
  numbered?: boolean;
  /** Результаты поиска: играть только выбранный трек, дальше — волна по нему (как в Яндексе). */
  single?: boolean;
  /** Показывать, из какого сервиса трек. */
  tagged?: boolean;
  /** Можно перетаскивать: откуда → куда. */
  onMove?: (from: number, to: number) => void;
  onRemove?: (index: number) => void;
}) {
  const p = usePlayer();
  const dl = useDownloads();
  const nav = useNav();
  const [menu, setMenu] = useState<{ i: number; x: number; y: number } | null>(null);
  const [drag, setDrag] = useState<{ from: number; over: number } | null>(null);
  const cur = p.queue[p.index];

  if (!tracks.length) return <div className="empty">Здесь пока пусто</div>;

  return (
    <div className={"tracks" + (numbered ? "" : " plain") + (showAlbum ? "" : " noalbum")}>
      {tracks.map((t, i) => {
        const active = !!cur && (cur.id === t.id || !!t.also?.some((x) => x.id === cur.id));
        // Склеенная строка: сердечко относится к той копии, что уже в лайках.
        const loved = [t, ...(t.also ?? [])].find(isLiked);
        const srcs = [...new Set([t, ...(t.also ?? [])].map(srcOf))];
        const off = t.available === false;
        return (
          <div
            key={t.id + ":" + i}
            className={"track" + (active ? " active" : "") + (off ? " off" : "") + (drag && drag.over === i && drag.from !== i ? (drag.from < i ? " drop-after" : " drop-before") : "")}
            draggable={!!onMove}
            onDragStart={onMove && ((e) => {
              e.dataTransfer.effectAllowed = "move";
              setDrag({ from: i, over: i });
            })}
            onDragOver={onMove && ((e) => {
              e.preventDefault();
              if (drag && drag.over !== i) setDrag({ ...drag, over: i });
            })}
            onDragEnd={onMove && (() => setDrag(null))}
            onDrop={onMove && ((e) => {
              e.preventDefault();
              if (drag && drag.from !== i) onMove(drag.from, i);
              setDrag(null);
            })}
            onDoubleClick={() => (single ? playTracks([t]) : playTracks(tracks, i))}
            onContextMenu={(e) => {
              e.preventDefault();
              setMenu({ i, x: e.clientX, y: e.clientY });
            }}
          >
            <button
              className="track-num"
              onClick={() => (active ? toggle() : (single ? playTracks([t]) : playTracks(tracks, i)))}
              title={active && p.playing ? "Пауза" : off ? "Недоступен — попробуем найти в другом сервисе" : "Играть"}
            >
              <span className="n">{numbered ? i + 1 : ""}</span>
              <Icon name={active && p.playing ? "pause" : "play"} size={16} />
            </button>
            <img className="track-cover" src={coverOf(t, 100)} alt="" loading="lazy" />
            <div className="track-main">
              <div className="track-title">
                {t.title}
                {t.version && <span className="muted"> {t.version}</span>}
                {t.contentWarning === "explicit" && <span className="badge">E</span>}
                {t.preview && <span className="badge" title="SoundCloud отдаёт только отрывок этого трека">30 с</span>}
              </div>
              <div className="track-artists">
                {(tagged || srcs.length > 1) && srcs.map((k) => <span key={k} className={"src-tag " + k} title={SRC_TAG[k][1]}>{SRC_TAG[k][0]}</span>)}
                {t.artists.map((a, k) => (
                  <span key={a.id + k}>
                    {k > 0 && ", "}
                    {a.id ? <a onClick={() => nav.go({ name: "artist", id: a.id })}>{a.name}</a> : a.name}
                  </span>
                ))}
              </div>
            </div>
            {showAlbum && (
              <div className="track-album">
                {t.albums[0] &&
                  (t.albums[0].id ? (
                    <a onClick={() => nav.go({ name: "album", id: t.albums[0].id })}>{t.albums[0].title}</a>
                  ) : (
                    t.albums[0].title
                  ))}
              </div>
            )}
            {isLocal(t) && !t.also ? (
              <span className="icon-btn" title="Свой файл">
                <Icon name="folder" size={16} />
              </span>
            ) : (
              <button
                className={"icon-btn like" + (loved ? " on" : "")}
                onClick={() => toggleLike(loved ?? (isLocal(t) ? t.also![0] : t))}
                title="Мне нравится"
              >
                <Icon name="heart" size={18} filled={!!loved} />
              </button>
            )}
            <DlMark status={isLocal(t) || dl.done.has(t.id) ? "done" : dl.pending.get(t.id)} onCancel={() => cancelDownloads([t.id])} />
            <div className="track-dur">{fmtTime((t.durationMs ?? 0) / 1000)}</div>
            <button className="icon-btn" onClick={(e) => setMenu({ i, x: e.clientX, y: e.clientY })}>
              <Icon name="more" size={18} />
            </button>
          </div>
        );
      })}
      {menu && (
        <TrackMenu
          track={tracks[menu.i]}
          x={menu.x}
          y={menu.y}
          onClose={() => setMenu(null)}
          onRemove={onRemove ? () => onRemove(menu.i) : undefined}
          onPick={(copy) => (single ? playTracks([copy]) : playTracks(tracks.map((t, i) => (i === menu.i ? copy : t)), menu.i))}
        />
      )}
    </div>
  );
}

/** Значок состояния загрузки трека в строке списка. */
function DlMark({ status, onCancel }: { status?: "done" | "queued" | "loading" | "error"; onCancel?: () => void }) {
  if (!status) return <span className="dl-mark" />;
  const busy = status === "queued" || status === "loading";
  const title = { done: "Скачан", queued: "В очереди — нажмите, чтобы отменить", loading: "Скачивается — нажмите, чтобы отменить", error: "Ошибка загрузки" }[status];
  return (
    <span
      className={"dl-mark " + status + (busy ? " cancelable" : "")}
      title={title}
      onClick={
        busy && onCancel
          ? (e) => {
              e.stopPropagation();
              onCancel();
            }
          : undefined
      }
    >
      {status === "loading" ? <span className="spin tiny" /> : <Icon name={status === "done" ? "check" : status === "error" ? "close" : "download"} size={14} />}
      {busy && <span className="dl-x"><Icon name="close" size={12} /></span>}
    </span>
  );
}

/** Кнопка «Скачать все треки» для альбома/плейлиста/лайков: прогресс и отмена. Стоит справа, подальше от «Слушать». */
export function DownloadAll({ tracks }: { tracks: Track[] }) {
  const dl = useDownloads();
  const playable = tracks.filter(canDownload);
  const done = playable.filter((t) => dl.done.has(t.id)).length;
  const active = playable.filter((t) => {
    const s = dl.pending.get(t.id);
    return s === "queued" || s === "loading";
  }).length;
  const all = playable.length > 0 && done === playable.length;
  if (active > 0) {
    const pct = playable.length ? (done / playable.length) * 100 : 0;
    return (
      <button
        className="round-act dl-ring"
        style={{ ["--p" as string]: `${pct}%` }}
        onClick={() => cancelDownloads(playable.map((t) => t.id))}
        title={`Скачано ${done} из ${playable.length} — нажмите, чтобы отменить`}
      >
        <Icon name="close" size={14} />
      </button>
    );
  }
  return (
    <button
      className={"round-act" + (all ? " ok" : "")}
      disabled={!playable.length}
      onClick={() => !all && download(playable)}
      title={all ? "Все треки скачаны" : done > 0 ? `Скачать остальные (${done}/${playable.length} уже есть)` : "Скачать все треки"}
    >
      <Icon name={all ? "check" : "download"} size={18} />
    </button>
  );
}

/** Меню ⋮ с редкими действиями — подальше от «Слушать». */
export function MoreMenu({ items }: { items: { label: string; onClick: () => void; danger?: boolean }[] }) {
  const [open, setOpen] = useState(false);
  if (!items.length) return null;
  return (
    <div className="more-wrap">
      <button className="round-act" onClick={() => setOpen(!open)} title="Ещё">
        <Icon name="more" size={18} />
      </button>
      {open && (
        <>
          <div className="more-bg" onClick={() => setOpen(false)} />
          <div className="more-menu">
            {items.map((it) => (
              <button
                key={it.label}
                className={it.danger ? "danger" : ""}
                onClick={() => {
                  setOpen(false);
                  it.onClick();
                }}
              >
                {it.label}
              </button>
            ))}
          </div>
        </>
      )}
    </div>
  );
}

function TrackMenu({
  track,
  x,
  y,
  onClose,
  onRemove,
  onPick,
}: {
  track: Track;
  x: number;
  y: number;
  onClose: () => void;
  onRemove?: () => void;
  /** Включить копию трека из другого сервиса. */
  onPick?: (copy: Track) => void;
}) {
  const nav = useNav();
  const dl = useDownloads();
  const ref = useRef<HTMLDivElement>(null);
  const [adding, setAdding] = useState(false);
  const [msg, setMsg] = useState<string | null>(null);

  useEffect(() => {
    const h = (e: MouseEvent) => {
      if (ref.current && !ref.current.contains(e.target as Node)) onClose();
    };
    const k = (e: KeyboardEvent) => e.key === "Escape" && onClose();
    setTimeout(() => document.addEventListener("mousedown", h), 0);
    document.addEventListener("keydown", k);
    return () => {
      document.removeEventListener("mousedown", h);
      document.removeEventListener("keydown", k);
    };
  }, [onClose]);

  if (adding) return <AddDialog track={track} onClose={onClose} />;
  const left = Math.min(x, window.innerWidth - 240);
  const top = Math.min(y, window.innerHeight - 400);
  const act = (f: () => void) => () => {
    f();
    onClose();
  };

  return (
    <div className="menu" ref={ref} style={{ left, top }}>
      {msg ? (
        <div className="menu-msg">{msg}</div>
      ) : (
        <>
          <button onClick={act(() => addToQueue(track, true))}>Играть следующим</button>
          <button onClick={act(() => addToQueue(track))}>Добавить в очередь</button>
          {onPick && track.also?.map((c) => (
            <button key={c.id} onClick={act(() => onPick(c))}>
              {isLocal(c) ? "Включить свой файл" : `Включить из ${SRC_TAG[srcOf(c)][1]}${srcOf(c) === "yandex" ? "а" : ""}`}
            </button>
          ))}
          {/* Для своих файлов действия сервиса (скачать, плейлисты, похожие) не имеют смысла. */}
          {!isLocal(track) &&
            (dl.done.has(track.id) ? (
              <>
                {dl.done.get(track.id)!.place === "device" ? (
                  <button onClick={act(() => showFile(track.id))}>Показать файл</button>
                ) : (
                  <button onClick={act(() => saveAsFile(track.id))}>Сохранить файлом</button>
                )}
                <button onClick={act(() => shareFile(track.id))}>Поделиться файлом</button>
                <button onClick={act(() => void removeDownload(track.id))}>Удалить загрузку</button>
              </>
            ) : dl.pending.get(track.id) === "queued" || dl.pending.get(track.id) === "loading" ? (
              <button onClick={act(() => cancelDownloads([track.id]))}>Отменить скачивание</button>
            ) : canDownload(track) ? (
              <>
                <button onClick={act(() => download([track], true))}>Скачать в приложение</button>
                <button onClick={act(() => download([track], false))}>Сохранить файлом</button>
              </>
            ) : null)}
          {(isVk(track) || isSc(track) || isSp(track)) && <button onClick={act(() => void startTrackWave(track))}>Похожие треки</button>}
          <button onClick={() => setAdding(true)}>Добавить в плейлист…</button>
          {track.albums[0]?.id && (
            <button onClick={act(() => nav.go({ name: "album", id: track.albums[0].id }))}>К альбому</button>
          )}
          {track.artists[0]?.id && (
            <button onClick={act(() => nav.go({ name: "artist", id: track.artists[0].id }))}>
              К исполнителю
            </button>
          )}
          {isYa(track) && <button
            onClick={() =>
              api
                .similarTracks(track.id)
                .then((t) => {
                  if (t.length) playTracks(t, 0);
                  onClose();
                })
                .catch((e) => setMsg(errText(e)))
            }
          >
            Похожие треки
          </button>}
          <button onClick={act(() => neverPlay(track))}>Не ставить в волне</button>
          {track.artists[0]?.name && (
            <button onClick={act(() => neverPlayArtist(track.artists[0].name))}>Не ставить исполнителя</button>
          )}
          {onRemove && (
            <button className="danger" onClick={act(onRemove)}>
              Удалить из плейлиста
            </button>
          )}
        </>
      )}
    </div>
  );
}

/** Поле фильтра/поиска с крестиком «×» (появляется, когда есть текст; Esc тоже очищает). */
export function FilterInput({
  value,
  onChange,
  placeholder,
  className = "filter",
  autoFocus,
}: {
  value: string;
  onChange: (v: string) => void;
  placeholder?: string;
  className?: string;
  autoFocus?: boolean;
}) {
  const ref = useRef<HTMLInputElement>(null);
  return (
    <span className={"filter-wrap " + className}>
      <input
        ref={ref}
        autoFocus={autoFocus}
        placeholder={placeholder}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        onKeyDown={(e) => {
          if (e.key === "Escape" && value) {
            e.preventDefault();
            onChange("");
          }
        }}
      />
      {value && (
        <button
          type="button"
          className="filter-clear"
          title="Очистить"
          onMouseDown={(e) => e.preventDefault()}
          onClick={() => {
            onChange("");
            ref.current?.focus();
          }}
        >
          <Icon name="close" size={14} />
        </button>
      )}
    </span>
  );
}

/** Чипы выбора: раздел, источник. */
export function Chips<T extends string>({ items, value, onPick }: { items: readonly (readonly [T, string])[]; value: T; onPick: (k: T) => void }) {
  return (
    <div className="chips-row tight">
      {items.map(([k, label]) => (
        <button key={k} className={"chip" + (value === k ? " on" : "")} onClick={() => onPick(k)}>
          {label}
        </button>
      ))}
    </div>
  );
}
