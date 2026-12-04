import { useMemo, useState } from "react";
import { api, artistNames, fmtTime, Track } from "./api";
import { Async, DownloadAll, Icon, TrackList, useAsync } from "./components";
import { useNav } from "./nav";
import { playTracks, startOwnWave, usePlayer } from "./player";

type Sort = "added" | "artist" | "title" | "duration";

/**
 * Общая вкладка «Мне нравится»: лайки со всех подключённых сервисов
 * и своя волна по ним. Сейчас источник — Яндекс; VK добавится на своём этапе.
 */
export function LikesView({ yandexReady }: { yandexReady: boolean }) {
  const nav = useNav();
  const p = usePlayer();
  const likes = useAsync(() => (yandexReady ? api.likedTracks() : Promise.resolve([] as Track[])), [yandexReady]);
  const [filter, setFilter] = useState("");
  const [sort, setSort] = useState<Sort>("added");

  const shown = useMemo(() => {
    const base = likes.data ?? [];
    const f = filter.trim().toLowerCase();
    const filtered = f
      ? base.filter((t) => `${t.title} ${artistNames(t.artists)} ${t.albums[0]?.title ?? ""}`.toLowerCase().includes(f))
      : base;
    const by = (s: (t: Track) => string | number) => [...filtered].sort((a, b) => (s(a) > s(b) ? 1 : s(a) < s(b) ? -1 : 0));
    switch (sort) {
      case "artist":
        return by((t) => (t.artists[0]?.name ?? "").toLowerCase());
      case "title":
        return by((t) => t.title.toLowerCase());
      case "duration":
        return by((t) => t.durationMs ?? 0);
      default:
        return filtered;
    }
  }, [likes.data, filter, sort]);

  const all = likes.data ?? [];
  const waveOn = p.own?.title === "Волна по лайкам";
  const totalMs = shown.reduce((s, t) => s + (t.durationMs ?? 0), 0);

  return (
    <div className="page">
      <h1 className="page-title">Мне нравится</h1>
      <div className="sources">
        <span className={"source" + (yandexReady ? " on" : "")}>
          <Icon name={yandexReady ? "check" : "close"} size={14} /> Яндекс Музыка
          {!yandexReady && (
            <button className="link" onClick={() => nav.go({ name: "home" })}>
              войти
            </button>
          )}
        </span>
        <span className="source soon">VK Музыка — скоро</span>
      </div>

      {!yandexReady ? (
        <div className="empty">Подключите сервис, чтобы здесь появились ваши лайки.</div>
      ) : (
        <Async state={likes}>
          {() => (
            <>
              <div className="wave-hero small">
                <div>
                  <h2>Моя волна по лайкам</h2>
                  <p className="muted">Только ваши любимые треки, по истории прослушиваний и похожести.</p>
                </div>
                <button className="btn primary big" disabled={!all.length} onClick={() => startOwnWave("Волна по лайкам", all)}>
                  <Icon name={waveOn && p.playing ? "pause" : "wave"} size={20} /> {waveOn ? "Играет" : "Запустить"}
                </button>
              </div>
              <div className="toolbar">
                <button className="btn" disabled={!shown.length} onClick={() => playTracks(shown, 0)}>
                  <Icon name="play" size={18} /> Слушать
                </button>
                <button
                  className="btn"
                  disabled={!shown.length}
                  onClick={() => playTracks([...shown].sort(() => Math.random() - 0.5), 0)}
                >
                  <Icon name="shuffle" size={18} /> Вперемешку
                </button>
                <DownloadAll tracks={all} />
                <input className="filter" placeholder="Фильтр" value={filter} onChange={(e) => setFilter(e.target.value)} />
                <select className="select" value={sort} onChange={(e) => setSort(e.target.value as Sort)} title="Сортировка">
                  <option value="added">Сначала новые</option>
                  <option value="artist">По исполнителю</option>
                  <option value="title">По названию</option>
                  <option value="duration">По длительности</option>
                </select>
                <span className="muted">
                  {shown.length} · {fmtTime(totalMs / 1000)}
                </span>
              </div>
              <TrackList tracks={shown} />
            </>
          )}
        </Async>
      )}
    </div>
  );
}
