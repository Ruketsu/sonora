import { useEffect, useMemo, useState } from "react";
import { api, artistNames, isLocal, isSc, isSp, isVk, Track } from "./api";
import { Chips, FilterInput, Icon, Loader, MoreMenu } from "./components";
import { coverOf } from "./downloads";
import { playTracks, usePlayer } from "./player";

type Src = "all" | "yandex" | "vk" | "sc" | "sp" | "files";
type Row = { t: Track; at: number; count: number };
const srcOf = (t: Track): Src => (isLocal(t) ? "files" : isVk(t) ? "vk" : isSc(t) ? "sc" : isSp(t) ? "sp" : "yandex");
const NAMES: [Src, string][] = [
  ["yandex", "Яндекс"],
  ["vk", "VK"],
  ["sc", "SoundCloud"],
  ["sp", "Spotify"],
  ["files", "Файлы"],
];

/** «Сегодня», «Вчера», «23 декабря», для прошлых лет — с годом. */
function dayTitle(d: Date) {
  const now = new Date();
  if (d.toDateString() === now.toDateString()) return "Сегодня";
  if (d.toDateString() === new Date(now.getFullYear(), now.getMonth(), now.getDate() - 1).toDateString()) return "Вчера";
  return d.toLocaleDateString("ru", { day: "numeric", month: "long", ...(d.getFullYear() === now.getFullYear() ? {} : { year: "numeric" }) });
}

/** История по дням: источники чипами, поиск, любой день — одной кнопкой. */
export function HistoryView() {
  const p = usePlayer();
  const [rows, setRows] = useState<Row[] | null>(null);
  const [src, setSrc] = useState<Src>("all");
  const [q, setQ] = useState("");
  const [limit, setLimit] = useState(200);
  const cur = p.queue[p.index];
  useEffect(() => {
    api
      .history(5000)
      .then((l) =>
        setRows(
          l.flatMap((h) => {
            try {
              return [{ t: JSON.parse(h.track) as Track, at: h.at, count: h.count }];
            } catch {
              return [];
            }
          }),
        ),
      )
      .catch(() => setRows([]));
  }, [cur?.id]);
  const present = useMemo(() => new Set((rows ?? []).map((r) => srcOf(r.t))), [rows]);
  const found = useMemo(() => {
    const f = q.trim().toLowerCase();
    return (rows ?? []).filter((r) => (src === "all" || srcOf(r.t) === src) && (!f || `${r.t.title} ${artistNames(r.t.artists)}`.toLowerCase().includes(f)));
  }, [rows, src, q]);
  const days = useMemo(() => {
    const m = new Map<string, { title: string; rows: Row[]; tracks: Track[] }>();
    for (const r of found) {
      const d = new Date(r.at * 1000);
      const key = d.toDateString();
      let day = m.get(key);
      if (!day) m.set(key, (day = { title: dayTitle(d), rows: [], tracks: [] }));
      day.rows.push(r);
      if (!day.tracks.some((t) => t.id === r.t.id)) day.tracks.push(r.t);
    }
    return [...m.entries()];
  }, [found]);

  let left = limit; // длинную историю показываем частями
  return (
    <div className="page">
      <div className="page-head">
        <h1 className="page-title">История</h1>
        <div className="head-side">
          {present.size > 1 && <Chips items={[["all", "Всё"], ...NAMES.filter(([k]) => present.has(k))] as [Src, string][]} value={src} onPick={setSrc} />}
          <FilterInput placeholder="Найти в истории" value={q} onChange={setQ} />
          {!!rows?.length && (
            <MoreMenu
              items={[
                {
                  label: "Очистить историю",
                  danger: true,
                  onClick: () => {
                    if (confirm("Очистить историю на этом компьютере? Лайки и статистика останутся.")) void api.historyClear().then(() => setRows([]));
                  },
                },
              ]}
            />
          )}
        </div>
      </div>
      {!rows ? <Loader /> : !days.length && <div className="empty">{rows.length ? "Ничего не нашлось" : "Здесь появятся треки, которые вы слушали"}</div>}
      {days.map(([key, day]) => {
        if (left <= 0) return null;
        const part = day.rows.slice(0, left);
        left -= part.length;
        return (
          <section key={key} className="hist-day">
            <div className="section-head">
              <h2>
                {day.title} <span className="muted small">{day.tracks.length}</span>
              </h2>
              <button className="link" onClick={() => playTracks(day.tracks, 0)}>
                ▶ Слушать день
              </button>
            </div>
            {part.map((r, i) => (
              <button key={i} className={"hist-row" + (cur?.id === r.t.id ? " on" : "")} onClick={() => playTracks(day.tracks, day.tracks.findIndex((t) => t.id === r.t.id))}>
                <span className="hist-cov">{coverOf(r.t, 100) ? <img src={coverOf(r.t, 100)} alt="" loading="lazy" /> : <Icon name="music" size={16} />}</span>
                <span className="hist-txt">
                  <b>{r.t.title}</b>
                  <small>{artistNames(r.t.artists)}</small>
                </span>
                {r.count > 1 && <span className="hist-n">×{r.count}</span>}
                <span className="muted small">{new Date(r.at * 1000).toLocaleTimeString("ru", { hour: "2-digit", minute: "2-digit" })}</span>
              </button>
            ))}
          </section>
        );
      })}
      {found.length > limit && (
        <button className="btn" style={{ marginTop: 16 }} onClick={() => setLimit(limit + 300)}>
          Показать ещё
        </button>
      )}
    </div>
  );
}
