import { countText } from "./ListsView";
import { useEffect, useMemo, useState } from "react";
import { open, save } from "@tauri-apps/plugin-dialog";
import {
  api,
  artistNames,
  emptyRules,
  errText,
  fmtTime,
  isVk,
  localToTrack,
  Rules,
  SortBy,
  Summary,
  toSmartItem,
  Track,
  Wanted,
} from "./api";
import { isAutoDownload, setAutoDownload } from "./autodl";
import { Async, Chips, DownloadAll, FilterInput, Icon, Loader, TrackList, useAsync } from "./components";
import { download, getDownloaded, getDownloadedList, useDownloads } from "./downloads";
import { useNav } from "./nav";
import { playTracks, startOwnWave, usePlayer } from "./player";
import { useVk } from "./vk";
import { useSc } from "./sc";
import { useSp } from "./sp";

type Source = "all" | "yandex" | "vk" | "sc" | "sp";

/** Ключ для склейки одного и того же трека из разных сервисов. */
function dupKey(t: Track) {
  const n = (s: string) => s.toLowerCase().replace(/ё/g, "е").replace(/\(.*?\)|\[.*?\]/g, "").replace(/[^\p{L}\p{N}]+/gu, " ").trim();
  return `${n(t.artists[0]?.name ?? "")}|${n(t.title)}`;
}
type Sort = "added" | "artist" | "title" | "duration";

const SMART_KEY = "smart_playlists";
const NOVELTY_KEY = "likes_novelty";

/**
 * Общая вкладка «Мне нравится»: лайки всех подключённых сервисов (Яндекс + «Мои аудиозаписи» VK,
 * одинаковые треки склеиваются),
 * своя волна с долей «нового», «давно не слушал», умные плейлисты,
 * статистика, экспорт/импорт и автоскачивание новых лайков.
 */
export function LikesView({ yandexReady }: { yandexReady: boolean }) {
  const nav = useNav();
  const vk = useVk();
  const vkReady = !!vk.user;
  const likes = useAsync(() => (yandexReady ? api.likedTracks() : Promise.resolve([] as Track[])), [yandexReady]);
  // Разделы бывшего «Обзора» открываются из меню ⋮ поверх списка.
  const [sub, setSub] = useState<null | "wave" | "forgotten" | "never" | "smart">(null);
  const [source, setSource] = useState<Source>("all");

  // Яндекс + VK; трек VK, который уже есть в лайках Яндекса, не дублируем.
  const merged = useMemo(() => {
    const ya = likes.data ?? [];
    const seen = new Set(ya.map(dupKey));
    const vkOnly = (vk.mine ?? []).filter((t) => !seen.has(dupKey(t)));
    return { ya, vk: vk.mine ?? [], vkOnly, glued: (vk.mine?.length ?? 0) - vkOnly.length };
  }, [likes.data, vk.mine]);
  const sc = useSc();
  const sp = useSp();
  const spMine = sp.mine ?? [];
  // Те же песни в Spotify, что уже есть в Яндексе или VK, второй раз не показываем.
  const spOnly = useMemo(() => {
    const seen = new Set([...merged.ya, ...merged.vkOnly].map(dupKey));
    return (sp.mine ?? []).filter((t) => !seen.has(dupKey(t)));
  }, [merged, sp.mine]);
  const all = useMemo(
    () => (source === "yandex" ? merged.ya : source === "vk" ? merged.vk : source === "sc" ? sc.mine : source === "sp" ? spMine : [...merged.ya, ...merged.vkOnly, ...spOnly, ...sc.mine]),
    [source, merged, sc.mine, sp.mine, spOnly],
  );
  const ready = yandexReady || vkReady || sc.mine.length > 0 || !!sp.user;
  const loading = (yandexReady && likes.data == null) || (vkReady && vk.mine == null);

  return (
    <div className="page">
      <div className="likes-head">
        <h1 className="page-title">Мне нравится</h1>
        <Chips
          items={[
            ["all", `Все · ${merged.ya.length + merged.vkOnly.length + spOnly.length + sc.mine.length}`],
            ...(yandexReady ? ([["yandex", `Яндекс · ${merged.ya.length}`]] as const) : []),
            ...(vkReady ? ([["vk", `VK · ${merged.vk.length}`]] as const) : []),
            ...(sc.mine.length ? ([["sc", `SoundCloud · ${sc.mine.length}`]] as const) : []),
            ...(sp.user ? ([["sp", `Spotify · ${spMine.length}`]] as const) : []),
          ]}
          value={source}
          onPick={setSource}
        />
      </div>
      {!yandexReady && !vkReady ? null : (!yandexReady || !vkReady) && (
        <p className="muted small">
          {!yandexReady && (
            <button className="link" onClick={() => nav.go({ name: "home" })}>
              Подключить Яндекс Музыку
            </button>
          )}{" "}
          {!vkReady && (
            <button className="link" onClick={() => nav.go({ name: "vk" })}>
              Подключить VK
            </button>
          )}
        </p>
      )}

      {!ready ? (
        <div className="empty">Подключите сервис, чтобы здесь появились ваши лайки.</div>
      ) : likes.error && yandexReady && !likes.data ? (
        <Async state={likes}>{() => null}</Async>
      ) : loading && !all.length ? (
        <Loader />
      ) : sub ? (
        <>
          <button className="link back-link" onClick={() => setSub(null)}>
            ← Мне нравится
          </button>
          {sub === "wave" ? <WaveHero all={all} /> : sub === "smart" ? <SmartPlaylists all={all} /> : <PresetList all={all} preset={sub} />}
        </>
      ) : (
        <>
          {source === "all" && merged.glued > 0 && <p className="muted small">Одинаковые треки из Яндекса и VK склеены: {merged.glued}</p>}
          <AllLikes all={all} reload={likes.reload} onOpen={setSub} />
        </>
      )}
    </div>
  );
}

const itemsOf = (tracks: Track[]) => tracks.map((t) => toSmartItem(t, !!getDownloaded(t.id)));

// ---------- волна с ползунком «Знакомое ↔ Новое» ----------

function WaveHero({ all }: { all: Track[] }) {
  const p = usePlayer();
  const [novelty, setNovelty] = useState(0);
  useEffect(() => {
    api.getSetting(NOVELTY_KEY).then((v) => v && setNovelty(Number(v) || 0)).catch(() => {});
  }, []);
  const change = (v: number) => {
    setNovelty(v);
    api.setSetting(NOVELTY_KEY, String(v)).catch(() => {});
  };
  const waveOn = p.own?.title === "Волна по лайкам";
  return (
    <div className="wave-hero small">
      <div className="grow-col">
        <h2>Моя волна по лайкам</h2>
        <p className="muted">Любимые треки по истории и похожести. Сдвиньте вправо — подмешаю похожие, которых у вас нет.</p>
        <div className="novelty">
          <span>Знакомое</span>
          <input
            type="range"
            min={0}
            max={0.5}
            step={0.05}
            value={novelty}
            onChange={(e) => change(Number(e.target.value))}
            style={{ ["--p" as string]: `${(novelty / 0.5) * 100}%` }}
          />
          <span>Новое</span>
          <b>{Math.round(novelty * 100)}%</b>
        </div>
      </div>
      <button className="btn primary big" disabled={!all.length} onClick={() => startOwnWave("Волна по лайкам", all, novelty)}>
        <Icon name={waveOn && p.playing ? "pause" : "wave"} size={20} /> {waveOn ? "Играет" : "Запустить"}
      </button>
    </div>
  );
}

// ---------- все лайки: фильтр, сортировка, экспорт/импорт, автоскачивание ----------

function AllLikes({ all, reload, onOpen }: { all: Track[]; reload: () => void; onOpen: (s: "wave" | "forgotten" | "never" | "smart") => void }) {
  const p = usePlayer();
  const [filter, setFilter] = useState("");
  const [sort, setSort] = useState<Sort>("added");
  const [auto, setAuto] = useState(false);
  const [importing, setImporting] = useState<Wanted[] | null>(null);
  const [more, setMore] = useState(false);
  const [msg, setMsg] = useState<string | null>(null);

  useEffect(() => {
    isAutoDownload().then(setAuto);
  }, []);

  const shown = useMemo(() => {
    const f = filter.trim().toLowerCase();
    const filtered = f
      ? all.filter((t) => `${t.title} ${artistNames(t.artists)} ${t.albums[0]?.title ?? ""}`.toLowerCase().includes(f))
      : all;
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
  }, [all, filter, sort]);

  const toggleAuto = async () => {
    const on = !auto;
    await setAutoDownload(on, all.map((t) => t.id));
    setAuto(on);
    setMsg(on ? "Новые лайки будут скачиваться сами" : "Автоскачивание выключено");
  };

  const doExport = async (format: "csv" | "m3u") => {
    const path = await save({
      title: "Экспорт «Мне нравится»",
      defaultPath: `Мне нравится.${format}`,
      filters: [{ name: format.toUpperCase(), extensions: [format] }],
    });
    if (!path) return;
    try {
      await api.exportList(
        path,
        format,
        shown.map((t) => ({
          ...toSmartItem(t, !!getDownloaded(t.id)),
          location:
            getDownloaded(t.id)?.file ??
            (isVk(t) ? `https://vk.com/audio${t.id.slice(3)}` : (t.link ?? `https://music.yandex.ru/track/${t.id}`)),
        })),
      );
      setMsg(`Сохранено: ${countText(shown.length)} → ${path}`);
    } catch (e) {
      setMsg(errText(e));
    }
  };

  const doImport = async () => {
    const path = await open({ title: "Импорт списка", filters: [{ name: "Списки", extensions: ["csv", "m3u", "m3u8", "txt"] }] });
    if (!path || Array.isArray(path)) return;
    try {
      const list = await api.importParse(path);
      if (!list.length) setMsg("В файле не нашлось строк вида «Исполнитель - Название»");
      else setImporting(list);
    } catch (e) {
      setMsg(errText(e));
    }
  };

  const totalMs = shown.reduce((s, t) => s + (t.durationMs ?? 0), 0);
  return (
    <>
      <div className="toolbar likes-bar">
        <button className="btn primary" disabled={!shown.length} onClick={() => playTracks(shown, 0)}>
          <Icon name="play" size={18} /> Слушать
        </button>
        <button className="round-act" disabled={!shown.length} onClick={() => playTracks([...shown].sort(() => Math.random() - 0.5), 0)} title="Вперемешку">
          <Icon name="shuffle" size={18} />
        </button>
        <button
          className={"round-act" + (p.own?.title === "Волна по лайкам" ? " ok" : "")}
          disabled={!all.length}
          onClick={async () => startOwnWave("Волна по лайкам", all, Number(await api.getSetting(NOVELTY_KEY).catch(() => null)) || 0)}
          title="Волна по лайкам"
        >
          <Icon name="wave" size={18} />
        </button>
        <span className="muted small">
          {shown.length} · {fmtTime(totalMs / 1000)}
        </span>
        <span className="grow" />
        <FilterInput placeholder="Поиск в лайках" value={filter} onChange={setFilter} />
        <select className="select" value={sort} onChange={(e) => setSort(e.target.value as Sort)} title="Сортировка">
          <option value="added">Сначала новые</option>
          <option value="artist">По исполнителю</option>
          <option value="title">По названию</option>
          <option value="duration">По длительности</option>
        </select>
        <div className="more-wrap">
          <button className="icon-btn" onClick={() => setMore(!more)} title="Ещё">
            <Icon name="more" />
          </button>
          {more && (
            <div className="more-pop" onMouseLeave={() => setMore(false)}>
              <button onClick={() => { setMore(false); onOpen("wave"); }}>Волна: доля нового…</button>
              <button onClick={() => { setMore(false); onOpen("forgotten"); }}>Давно не слушал</button>
              <button onClick={() => { setMore(false); onOpen("never"); }}>Ещё не слушал</button>
              <button onClick={() => { setMore(false); onOpen("smart"); }}>Умные плейлисты</button>
              <button onClick={() => { setMore(false); download(all.filter((t) => t.available !== false)); setMsg(`Скачиваю ${countText(all.length)}`); }}>Скачать все лайки</button>
              <label className={"switch" + (auto ? " on" : "")} title="Новые лайки сразу скачиваются для офлайна">
                <input type="checkbox" checked={auto} onChange={toggleAuto} /> Автоскачивание новых
              </label>
              <button onClick={() => { setMore(false); void doExport("csv"); }}>Экспорт CSV</button>
              <button onClick={() => { setMore(false); void doExport("m3u"); }}>Экспорт M3U</button>
              <button onClick={() => { setMore(false); void doImport(); }}>Импорт…</button>
            </div>
          )}
        </div>
      </div>
      {msg && (
        <div className="note" onClick={() => setMsg(null)}>
          {msg}
        </div>
      )}
      <TrackList tracks={shown} />
      {importing && (
        <ImportDialog
          wanted={importing}
          likedIds={new Set(all.map((t) => t.id))}
          onClose={(added) => {
            setImporting(null);
            if (added) {
              setMsg(`Добавлено в «Мне нравится»: ${added}`);
              reload();
            }
          }}
        />
      )}
    </>
  );
}

// ---------- импорт: поиск каждого трека в Яндексе и лайк выбранных ----------

type Match = { wanted: Wanted; track: Track | null; pick: boolean };

function norm(s: string) {
  return s.toLowerCase().replace(/ё/g, "е").replace(/[^\p{L}\p{N}]+/gu, " ").trim();
}

function ImportDialog({ wanted, likedIds, onClose }: { wanted: Wanted[]; likedIds: Set<string>; onClose: (added: number) => void }) {
  const [matches, setMatches] = useState<Match[]>([]);
  const [done, setDone] = useState(0);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let alive = true;
    (async () => {
      const out: Match[] = [];
      for (const w of wanted.slice(0, 500)) {
        if (!alive) return;
        let track: Track | null = null;
        try {
          const r = await api.search(`${w.artist} ${w.title}`, "track", 0);
          const list = r.tracks?.results ?? [];
          // Предпочитаем совпадение названия; иначе — первый результат.
          track = list.find((t) => norm(t.title) === norm(w.title)) ?? list[0] ?? null;
        } catch {
          /* не нашли — оставим пустым */
        }
        out.push({ wanted: w, track, pick: !!track && !likedIds.has(track.id) });
        setDone(out.length);
        setMatches([...out]);
      }
    })();
    return () => {
      alive = false;
    };
  }, [wanted, likedIds]);

  const picked = matches.filter((m) => m.pick && m.track);
  const like = async () => {
    setBusy(true);
    let n = 0;
    for (const m of picked) {
      try {
        await api.setTrackLike(m.track!.id, true);
        n++;
      } catch {
        /* пропускаем */
      }
    }
    onClose(n);
  };

  return (
    <div className="modal-bg" onClick={() => !busy && onClose(0)}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <h2>Импорт в «Мне нравится»</h2>
        <p className="muted">
          Ищу в Яндекс Музыке: {done} из {Math.min(wanted.length, 500)}. Отметьте, что лайкнуть.
        </p>
        <div className="import-list">
          {matches.map((m, i) => (
            <label key={i} className={"import-row" + (m.track ? "" : " miss")}>
              <input
                type="checkbox"
                disabled={!m.track || likedIds.has(m.track.id)}
                checked={m.pick}
                onChange={() => setMatches((ms) => ms.map((x, j) => (j === i ? { ...x, pick: !x.pick } : x)))}
              />
              <span className="grow">
                {m.wanted.artist} — {m.wanted.title}
              </span>
              <span className="muted small">
                {!m.track
                  ? "не найдено"
                  : likedIds.has(m.track.id)
                    ? "уже в лайках"
                    : `${artistNames(m.track.artists)} — ${m.track.title}`}
              </span>
            </label>
          ))}
          {!matches.length && <Loader />}
        </div>
        <div className="toolbar">
          <button className="btn primary" disabled={!picked.length || busy} onClick={like}>
            {busy ? "Добавляю…" : `Лайкнуть ${picked.length}`}
          </button>
          <button className="btn" disabled={busy} onClick={() => onClose(0)}>
            Отмена
          </button>
        </div>
      </div>
    </div>
  );
}

// ---------- «Давно не слушал» / «Ещё не слушал» ----------

function PresetList({ all, preset }: { all: Track[]; preset: "forgotten" | "never" }) {
  const dl = useDownloads();
  const s = useAsync(async () => {
    const presets = await api.smartPresets();
    const rules = presets[preset === "forgotten" ? 0 : 1];
    return api.smartApply(itemsOf(all), rules);
  }, [all, preset, dl.done.size]);
  const byId = useMemo(() => new Map(all.map((t) => [t.id, t])), [all]);
  return (
    <Async state={s}>
      {(keys) => {
        const tracks = keys.map((k) => byId.get(k)).filter((t): t is Track => !!t);
        return (
          <>
            <p className="muted">
              {preset === "forgotten"
                ? "Лайки, которые вы слушали, но не возвращались к ним больше месяца — сначала самые давние."
                : "Лайкнуто, но в Sonora ещё ни разу не играло."}
            </p>
            <div className="toolbar">
              <button className="btn" disabled={!tracks.length} onClick={() => playTracks(tracks, 0)}>
                <Icon name="play" size={18} /> Слушать
              </button>
              <button
                className="btn"
                disabled={!tracks.length}
                onClick={() => startOwnWave(preset === "forgotten" ? "Волна: давно не слушал" : "Волна: ещё не слушал", tracks)}
              >
                <Icon name="wave" size={18} /> Волна по ним
              </button>
              <span className="muted">{tracks.length} треков</span>
            </div>
            {tracks.length ? (
              <TrackList tracks={tracks} />
            ) : (
              <div className="empty">
                {preset === "forgotten" ? "Таких пока нет — история прослушиваний только копится." : "Вы послушали все свои лайки!"}
              </div>
            )}
          </>
        );
      }}
    </Async>
  );
}

// ---------- умные плейлисты ----------

function SmartPlaylists({ all }: { all: Track[] }) {
  const [lists, setLists] = useState<Rules[] | null>(null);
  const [current, setCurrent] = useState<number | null>(null);
  const [editing, setEditing] = useState<{ index: number | null; rules: Rules } | null>(null);

  useEffect(() => {
    api
      .getSetting(SMART_KEY)
      .then((v) => setLists(v ? JSON.parse(v) : []))
      .catch(() => setLists([]));
  }, []);

  const persist = (next: Rules[]) => {
    setLists(next);
    api.setSetting(SMART_KEY, JSON.stringify(next)).catch(() => {});
  };

  if (!lists) return <Loader />;
  return (
    <>
      <div className="toolbar">
        <button className="btn primary" onClick={() => setEditing({ index: null, rules: emptyRules() })}>
          <Icon name="plus" size={16} /> Новый умный плейлист
        </button>
        {lists.length === 0 && <span className="muted">Плейлисты собираются сами по правилам — например, «рок 2000-х, давно не слушал».</span>}
      </div>
      <div className="smart-chips">
        {lists.map((r, i) => (
          <button key={i} className={"chip" + (current === i ? " on" : "")} onClick={() => setCurrent(i)}>
            {r.name}
          </button>
        ))}
      </div>
      {current !== null && lists[current] && (
        <SmartView
          key={current + JSON.stringify(lists[current])}
          all={all}
          rules={lists[current]}
          onEdit={() => setEditing({ index: current, rules: lists[current] })}
          onDelete={() => {
            if (!confirm(`Удалить умный плейлист «${lists[current].name}»?`)) return;
            persist(lists.filter((_, j) => j !== current));
            setCurrent(null);
          }}
        />
      )}
      {editing && (
        <RulesEditor
          initial={editing.rules}
          onClose={() => setEditing(null)}
          onSave={(r) => {
            const next = editing.index === null ? [...lists, r] : lists.map((x, j) => (j === editing.index ? r : x));
            persist(next);
            setCurrent(editing.index ?? next.length - 1);
            setEditing(null);
          }}
        />
      )}
    </>
  );
}

function SmartView({ all, rules, onEdit, onDelete }: { all: Track[]; rules: Rules; onEdit: () => void; onDelete: () => void }) {
  const s = useAsync(() => api.smartApply(itemsOf(all), rules), [all, rules]);
  const byId = useMemo(() => new Map(all.map((t) => [t.id, t])), [all]);
  return (
    <Async state={s}>
      {(keys) => {
        const tracks = keys.map((k) => byId.get(k)).filter((t): t is Track => !!t);
        return (
          <>
            <div className="toolbar">
              <button className="btn" disabled={!tracks.length} onClick={() => playTracks(tracks, 0)}>
                <Icon name="play" size={18} /> Слушать
              </button>
              <button className="btn" disabled={!tracks.length} onClick={() => startOwnWave(`Волна: ${rules.name}`, tracks)}>
                <Icon name="wave" size={18} /> Волна
              </button>
              <DownloadAll tracks={tracks} />
              <button className="btn" onClick={onEdit}>Правила</button>
              <button className="btn" onClick={onDelete} title="Удалить плейлист">
                <Icon name="trash" size={16} />
              </button>
              <span className="muted">{tracks.length} треков</span>
            </div>
            {tracks.length ? <TrackList tracks={tracks} /> : <div className="empty">Под правила пока ничего не подходит.</div>}
          </>
        );
      }}
    </Async>
  );
}

function numOrNull(v: string): number | null {
  const n = Number(v);
  return v.trim() === "" || !isFinite(n) ? null : n;
}

function RulesEditor({ initial, onSave, onClose }: { initial: Rules; onSave: (r: Rules) => void; onClose: () => void }) {
  const [r, setR] = useState<Rules>(initial);
  const upd = (patch: Partial<Rules>) => setR((x) => ({ ...x, ...patch }));
  const num = (k: keyof Rules) => (
    <input className="filter small-input" inputMode="numeric" value={(r[k] as number | null | undefined) ?? ""} onChange={(e) => upd({ [k]: numOrNull(e.target.value) } as Partial<Rules>)} />
  );
  return (
    <div className="modal-bg" onClick={onClose}>
      <div className="modal rules" onClick={(e) => e.stopPropagation()}>
        <h2>Умный плейлист</h2>
        <label>
          Название
          <input className="filter" value={r.name} onChange={(e) => upd({ name: e.target.value })} />
        </label>
        <label>
          Исполнитель содержит
          <input className="filter" value={r.artist ?? ""} onChange={(e) => upd({ artist: e.target.value || null })} />
        </label>
        <label>
          Исполнитель, название или альбом содержит
          <input className="filter" value={r.text ?? ""} onChange={(e) => upd({ text: e.target.value || null })} />
        </label>
        <div className="rule-row">
          <span>Год альбома от</span> {num("yearFrom")} <span>до</span> {num("yearTo")}
        </div>
        <div className="rule-row">
          <span>Длительность от (сек)</span> {num("minDurationSec")} <span>до</span> {num("maxDurationSec")}
        </div>
        <div className="rule-row">
          <span>Слушал не меньше (раз)</span> {num("minPlays")}
          <span>не слушал больше (дней)</span> {num("notPlayedDays")}
        </div>
        <div className="rule-row">
          <label className="check">
            <input type="checkbox" checked={r.neverPlayed} onChange={(e) => upd({ neverPlayed: e.target.checked })} /> ни разу не слушал
          </label>
          <label className="check">
            <input type="checkbox" checked={r.downloadedOnly} onChange={(e) => upd({ downloadedOnly: e.target.checked })} /> только скачанные
          </label>
        </div>
        <div className="rule-row">
          <span>Порядок</span>
          <select className="select" value={r.sort} onChange={(e) => upd({ sort: e.target.value as SortBy })}>
            <option value="original">как в лайках</option>
            <option value="mostPlayed">чаще слушаю</option>
            <option value="leastRecent">давно не слушал</option>
            <option value="random">случайно</option>
          </select>
          <span>не больше</span> {num("limit")} <span>треков</span>
        </div>
        <div className="toolbar">
          <button className="btn primary" disabled={!r.name.trim()} onClick={() => onSave({ ...r, name: r.name.trim() })}>
            Сохранить
          </button>
          <button className="btn" onClick={onClose}>
            Отмена
          </button>
        </div>
      </div>
    </div>
  );
}

// ---------- статистика ----------

/** Статистика прослушиваний — отдельная страница из Медиатеки (лайки, скачанное и свои файлы). */
export function StatsPage({ yandexReady }: { yandexReady: boolean }) {
  const vk = useVk();
  const dl = useDownloads();
  const likes = useAsync(() => (yandexReady ? api.likedTracks() : Promise.resolve([] as Track[])), [yandexReady]);
  const files = useAsync(() => api.localScan().then((l) => l.map(localToTrack)), []);
  // История — чтобы считались и треки, которых нет в лайках.
  const heard = useAsync(() => api.history(5000).then((l) => l.map((h) => JSON.parse(h.track) as Track)), []);
  const all = useMemo(() => {
    const seen = new Set<string>();
    return [...(likes.data ?? []), ...(vk.mine ?? []), ...getDownloadedList(), ...(files.data ?? []), ...(heard.data ?? [])].filter((t) => !seen.has(t.id) && !!seen.add(t.id));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [likes.data, vk.mine, dl.done, files.data, heard.data]);
  return (
    <div className="page">
      <h1 className="page-title">Статистика</h1>
      {yandexReady && !likes.data ? <Loader /> : <Stats all={all} />}
    </div>
  );
}

function Stats({ all }: { all: Track[] }) {
  const s = useAsync<Summary>(() => api.listenStats(itemsOf(all)), [all]);
  const byId = useMemo(() => new Map(all.map((t) => [t.id, t])), [all]);
  return (
    <Async state={s}>
      {(sum) => {
        const hours = sum.totalMs / 3_600_000;
        const maxMs = Math.max(1, ...sum.topArtists.map((a) => a.playedMs));
        const top = sum.topTracks.map((t) => ({ ...t, track: byId.get(t.key) })).filter((t) => t.track);
        return (
          <div className="stats">
            <div className="stat-tiles">
              <Tile value={hours >= 10 ? Math.round(hours).toString() : hours.toFixed(1)} label="часов музыки" />
              <Tile value={String(sum.totalPlays)} label="прослушиваний" />
              <Tile value={String(sum.playsWeek)} label="за неделю" />
              <Tile value={String(sum.playedTracks)} label="разных треков" />
            </div>
            {sum.since > 0 && <p className="muted">История с {new Date(sum.since * 1000).toLocaleDateString("ru-RU")}</p>}
            {sum.totalPlays === 0 ? (
              <div className="empty">Статистика появится, когда вы послушаете что-нибудь в Sonora.</div>
            ) : (
              <>
                {sum.topArtists.length > 0 && <h3 className="stats-h">Топ исполнителей</h3>}
                {sum.topArtists.map((a) => (
                  <div key={a.artist} className="bar-row">
                    <span className="bar-label">{a.artist}</span>
                    <span className="bar">
                      <span style={{ width: `${(a.playedMs / maxMs) * 100}%` }} />
                    </span>
                    <span className="muted small">{fmtTime(a.playedMs / 1000)}</span>
                  </div>
                ))}
                {top.length > 0 && <h3 className="stats-h">Чаще всего</h3>}
                {top.length > 0 && <TrackList tracks={top.map((t) => t.track!)} numbered />}
              </>
            )}
          </div>
        );
      }}
    </Async>
  );
}

function Tile({ value, label }: { value: string; label: string }) {
  return (
    <div className="tile">
      <b>{value}</b>
      <span className="muted">{label}</span>
    </div>
  );
}
