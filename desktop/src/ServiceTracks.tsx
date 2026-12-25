import { ReactNode, useMemo, useState } from "react";
import { artistNames, fmtTime, Track } from "./api";
import { ErrorBox, FilterInput, Icon, Loader, MoreMenu, TrackList } from "./components";
import { download } from "./downloads";
import { playTracks, startOwnWave, usePlayer } from "./player";

type Sort = "added" | "artist" | "title" | "duration";

/** Треки сервиса (VK, SoundCloud): «Слушать» и значки, поиск, сортировка, редкое — в меню ⋮. */
export function ServiceTracks({
  all,
  error,
  onRetry,
  waveTitle,
  hint,
  more = [],
  empty,
  canSave = true,
}: {
  all: Track[] | null;
  error: string | null;
  onRetry: () => void;
  waveTitle: string;
  hint: ReactNode;
  more?: { label: string; onClick: () => void }[];
  empty: string;
  canSave?: boolean;
}) {
  const p = usePlayer();
  const [filter, setFilter] = useState("");
  const [sort, setSort] = useState<Sort>("added");
  const shown = useMemo(() => {
    const q = filter.trim().toLowerCase();
    const list = q ? (all ?? []).filter((t) => `${artistNames(t.artists)} ${t.title}`.toLowerCase().includes(q)) : [...(all ?? [])];
    const by = (f: (t: Track) => string | number) => list.sort((a, b) => (f(a) < f(b) ? -1 : f(a) > f(b) ? 1 : 0));
    if (sort === "artist") by((t) => artistNames(t.artists).toLowerCase());
    else if (sort === "title") by((t) => t.title.toLowerCase());
    else if (sort === "duration") by((t) => t.durationMs ?? 0);
    return list;
  }, [all, filter, sort]);

  if (!all) return error ? <ErrorBox text={error} onRetry={onRetry} /> : <Loader />;
  return (
    <>
      <div className="toolbar likes-bar">
        <button className="btn primary" disabled={!shown.length} onClick={() => playTracks(shown, 0)}>
          <Icon name="play" size={18} /> Слушать
        </button>
        <button className="round-act" disabled={!shown.length} onClick={() => playTracks([...shown].sort(() => Math.random() - 0.5), 0)} title="Вперемешку">
          <Icon name="shuffle" size={18} />
        </button>
        <button className={"round-act" + (p.own?.title === waveTitle ? " ok" : "")} disabled={!all.length} onClick={() => void startOwnWave(waveTitle, all)} title={waveTitle}>
          <Icon name="wave" size={18} />
        </button>
        <span className="muted small">
          {shown.length} · {fmtTime(shown.reduce((s, t) => s + (t.durationMs ?? 0), 0) / 1000)}
        </span>
        <span className="grow" />
        <FilterInput placeholder="Найти в списке" value={filter} onChange={setFilter} />
        <select className="select" value={sort} onChange={(e) => setSort(e.target.value as Sort)} title="Сортировка">
          <option value="added">Сначала новые</option>
          <option value="artist">По исполнителю</option>
          <option value="title">По названию</option>
          <option value="duration">По длительности</option>
        </select>
        <MoreMenu items={[...(canSave && shown.length ? [{ label: "Скачать все", onClick: () => download(shown) }] : []), ...more]} />
      </div>
      <p className="muted small service-hint">{hint}</p>
      {shown.length ? <TrackList tracks={shown} showAlbum={false} /> : <div className="empty">{filter ? "Ничего не нашлось" : empty}</div>}
    </>
  );
}
