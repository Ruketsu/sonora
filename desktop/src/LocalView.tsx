import { useCallback, useEffect, useMemo, useState } from "react";
import { open } from "@tauri-apps/plugin-dialog";
import { api, artistNames, errText, fmtSize, fmtTime, LocalTrack, localToTrack, Track } from "./api";
import { Icon, Loader, TrackList } from "./components";
import { cancelQueued, removeAllDownloads, useDownloads } from "./downloads";
import { useNav } from "./nav";
import { playTracks, startOwnWave, usePlayer } from "./player";

type Tab = "all" | "downloaded" | "files";
type Sort = "added" | "artist" | "title" | "duration";

/**
 * «Локально»: скачанное из сервисов + свои файлы из выбранных папок.
 * Всё играет с диска; своя волна работает без интернета.
 */
export function LocalView({ tab: initial = "all" }: { tab?: Tab }) {
  const dl = useDownloads();
  const p = usePlayer();
  const nav = useNav();
  const tab = initial;
  const setTab = (t: Tab) => nav.go({ name: "downloads", tab: t });
  const [sort, setSort] = useState<Sort>("added");
  const [filter, setFilter] = useState("");
  const [folders, setFolders] = useState<string[]>([]);
  const [files, setFiles] = useState<LocalTrack[] | null>(null);
  const [scanning, setScanning] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [showFolders, setShowFolders] = useState(false);

  const rescan = useCallback(async () => {
    setScanning(true);
    setError(null);
    try {
      setFiles(await api.localScan());
    } catch (e) {
      setError(errText(e));
    } finally {
      setScanning(false);
    }
  }, []);

  useEffect(() => {
    api.localFolders().then(setFolders).catch(() => {});
    void rescan();
  }, [rescan]);

  const saveFolders = async (list: string[]) => {
    try {
      await api.setLocalFolders(list);
      setFolders(list);
      await rescan();
    } catch (e) {
      setError(errText(e));
    }
  };

  const addFolder = async () => {
    const picked = await open({ directory: true, multiple: true, title: "Папки с музыкой" });
    const list = Array.isArray(picked) ? picked : picked ? [picked] : [];
    if (list.length) await saveFolders([...folders, ...list]);
  };

  const downloaded = useMemo(() => [...dl.done.values()].sort((a, b) => b.added - a.added), [dl.done]);
  const own = useMemo(() => (files ?? []).map(localToTrack), [files]);
  const size = downloaded.reduce((s, d) => s + d.size, 0);
  const inQueue = [...dl.pending.values()].filter((s) => s === "queued" || s === "loading").length;

  const tracks: Track[] = useMemo(() => {
    const base =
      tab === "downloaded" ? downloaded.map((d) => d.track) : tab === "files" ? own : [...downloaded.map((d) => d.track), ...own];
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
  }, [tab, sort, filter, downloaded, own]);

  const all = useMemo(() => [...downloaded.map((d) => d.track), ...own], [downloaded, own]);
  const totalMs = tracks.reduce((s, t) => s + (t.durationMs ?? 0), 0);
  const waveOn = p.own?.title === "Волна по локальным";

  return (
    <div className="page">
      <h1 className="page-title">Локально</h1>
      <p className="muted">
        Играет с диска — без интернета и без трафика. Скачано {downloaded.length} ({fmtSize(size)}), своих файлов{" "}
        {files?.length ?? "…"}
        {inQueue > 0 && ` · в очереди на скачивание ${inQueue}`}
      </p>

      <div className="wave-hero small">
        <div>
          <h2>Моя волна по локальным</h2>
          <p className="muted">
            Подбирает следующий трек по вашей истории, лайкам и похожести — работает и без интернета.
          </p>
        </div>
        <button className="btn primary big" disabled={!all.length} onClick={() => startOwnWave("Волна по локальным", all)}>
          <Icon name={waveOn && p.playing ? "pause" : "wave"} size={20} /> {waveOn ? "Играет" : "Запустить"}
        </button>
      </div>

      <div className="tabs">
        {(
          [
            ["all", `Все (${all.length})`],
            ["downloaded", `Скачанные (${downloaded.length})`],
            ["files", `Мои файлы (${own.length})`],
          ] as const
        ).map(([k, label]) => (
          <button key={k} className={tab === k ? "on" : ""} onClick={() => setTab(k)}>
            {label}
          </button>
        ))}
      </div>

      <div className="toolbar">
        <button className="btn" disabled={!tracks.length} onClick={() => playTracks(tracks, 0)}>
          <Icon name="play" size={18} /> Слушать
        </button>
        <button
          className="btn"
          disabled={!tracks.length}
          onClick={() => playTracks([...tracks].sort(() => Math.random() - 0.5), 0)}
        >
          <Icon name="shuffle" size={18} /> Вперемешку
        </button>
        <input className="filter" placeholder="Фильтр" value={filter} onChange={(e) => setFilter(e.target.value)} />
        <select className="select" value={sort} onChange={(e) => setSort(e.target.value as Sort)} title="Сортировка">
          <option value="added">Сначала новые</option>
          <option value="artist">По исполнителю</option>
          <option value="title">По названию</option>
          <option value="duration">По длительности</option>
        </select>
        <button className={"btn" + (showFolders ? " on-plain" : "")} onClick={() => setShowFolders(!showFolders)}>
          <Icon name="folder" size={18} /> Папки ({folders.length})
        </button>
        <span className="muted">
          {tracks.length} · {fmtTime(totalMs / 1000)}
        </span>
      </div>

      {showFolders && (
        <div className="folders">
          {folders.length === 0 && <div className="muted">Папки не выбраны — добавьте папку со своей музыкой.</div>}
          {folders.map((f) => (
            <div key={f} className="folder-row">
              <Icon name="folder" size={16} />
              <span className="folder-path">{f}</span>
              <button className="icon-btn small" title="Убрать папку" onClick={() => saveFolders(folders.filter((x) => x !== f))}>
                <Icon name="close" size={14} />
              </button>
            </div>
          ))}
          <div className="toolbar">
            <button className="btn" onClick={addFolder}>
              <Icon name="plus" size={16} /> Добавить папку
            </button>
            <button className="btn" onClick={rescan} disabled={scanning}>
              {scanning ? "Сканирую…" : "Пересканировать"}
            </button>
            {inQueue > 0 && (
              <button className="btn" onClick={cancelQueued}>
                Остановить скачивание
              </button>
            )}
            {downloaded.length > 0 && (
              <button
                className="btn"
                onClick={() => {
                  if (confirm(`Удалить все скачанные треки (${fmtSize(size)})? Свои файлы не затрагиваются.`))
                    void removeAllDownloads();
                }}
              >
                <Icon name="trash" size={16} /> Удалить скачанное
              </button>
            )}
          </div>
        </div>
      )}

      {error && <div className="error-box">{error}</div>}
      {files === null && scanning ? (
        <Loader />
      ) : tracks.length ? (
        <TrackList tracks={tracks} />
      ) : (
        <div className="empty">
          {tab === "files"
            ? "Своих файлов пока нет. Нажмите «Папки» → «Добавить папку»."
            : "Пока пусто. Скачайте треки кнопкой «Скачать» или добавьте папку со своей музыкой."}
        </div>
      )}
    </div>
  );
}
