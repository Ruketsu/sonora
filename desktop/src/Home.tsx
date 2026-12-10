import { useMemo, useState } from "react";
import { Horizon } from "./Horizon";
import { api, cover, localToTrack, StationInfo, Track } from "./api";
import { FilterInput, Icon, useAsync } from "./components";
import { getDownloadedList } from "./downloads";
import { useNav } from "./nav";
import { isVkWave, startOwnWave, startVkWave, startWave, toggle, usePlayer } from "./player";
import { useVk } from "./vk";

/** Какая волна выбрана на главной: общая (все сервисы и файлы), Яндекса или VK. */
export type WaveSrc = "all" | "yandex" | "vk";
const SRC_KEY = "wave_src";
export const ALL_WAVE = "Моя волна · Общая";

const FAV_KEY = "fav_stations";
const RECENT_KEY = "recent_stations";

function readList(key: string): string[] {
  try {
    return JSON.parse(localStorage.getItem(key) ?? "[]");
  } catch {
    return [];
  }
}
function writeList(key: string, v: string[]) {
  try {
    localStorage.setItem(key, JSON.stringify(v));
  } catch {
    /* хранилище недоступно — просто не запомним */
  }
}

/** Избранные станции: общий список для главной и страницы «Все станции». */
export function useFavStations() {
  const [fav, setFav] = useState<string[]>(() => readList(FAV_KEY));
  const toggleFav = (id: string) => {
    const next = fav.includes(id) ? fav.filter((x) => x !== id) : [id, ...fav];
    setFav(next);
    writeList(FAV_KEY, next);
  };
  return { fav, toggleFav };
}

/** Включить станцию Яндекса целиком (не фильтром) и запомнить её в недавних. */
export function playStation(s: StationInfo) {
  writeList(RECENT_KEY, [s.id, ...readList(RECENT_KEY).filter((x) => x !== s.id)].slice(0, 12));
  localStorage.setItem(SRC_KEY, "yandex");
  void startWave(s.id, s.name);
}

/** Лайки всех сервисов + скачанное + свои файлы — набор для общей волны. */
async function allTracks(yandexReady: boolean, vkMine: Track[] | null | undefined): Promise<Track[]> {
  const out: Track[] = [];
  const seen = new Set<string>();
  const add = (t: Track) => {
    if (!seen.has(t.id)) {
      seen.add(t.id);
      out.push(t);
    }
  };
  if (yandexReady) (await api.likedTracks().catch(() => [] as Track[])).forEach(add);
  (vkMine ?? []).forEach(add);
  getDownloadedList().forEach(add);
  (await api.localScan().catch(() => [])).map(localToTrack).forEach(add);
  return out;
}

const SRC_COLOR: Record<WaveSrc, string> = { all: "var(--accent)", yandex: "#ff8a1e", vk: "#3f7ee8" };

export function WaveHome({ yandexReady }: { yandexReady: boolean }) {
  const nav = useNav();
  const p = usePlayer();
  const vk = useVk();
  const [src, setSrcState] = useState<WaveSrc>(() => (localStorage.getItem(SRC_KEY) as WaveSrc) || "all");
  const setSrc = (s: WaveSrc) => {
    setSrcState(s);
    localStorage.setItem(SRC_KEY, s);
  };
  const [busy, setBusy] = useState(false);
  const { fav } = useFavStations();
  const forYou = useAsync(() => (yandexReady ? api.stations() : Promise.resolve([] as StationInfo[])), [yandexReady]);
  const all = useAsync(() => (yandexReady ? api.stationsAll() : Promise.resolve([] as StationInfo[])), [yandexReady]);

  // Что сейчас играет: волна этого источника?
  const active: WaveSrc | null = p.wave ? "yandex" : isVkWave() ? "vk" : p.own?.title === ALL_WAVE ? "all" : null;
  const mine = active === src;
  const playingHere = mine && p.playing;

  const shelf = useMemo(() => {
    const byId = new Map([...(forYou.data ?? []), ...(all.data ?? [])].map((s) => [s.id, s]));
    const ids = [...fav, ...readList(RECENT_KEY)];
    const seen = new Set<string>();
    const res: { s: StationInfo; fav: boolean }[] = [];
    for (const id of ids) {
      const s = byId.get(id);
      if (s && !seen.has(id)) {
        seen.add(id);
        res.push({ s, fav: fav.includes(id) });
      }
    }
    // Мало своих — добавляем «для вас» от Яндекса.
    for (const s of forYou.data ?? []) {
      if (res.length >= 3) break;
      if (s.id !== "user:onyourwave" && !seen.has(s.id)) {
        seen.add(s.id);
        res.push({ s, fav: false });
      }
    }
    return res.slice(0, 3);
  }, [fav, forYou.data, all.data, p.wave?.station]);

  const play = async () => {
    if (mine) return toggle();
    if (src === "yandex") return void startWave();
    if (src === "vk") return void startVkWave();
    setBusy(true);
    try {
      const tracks = await allTracks(yandexReady, vk.mine);
      if (tracks.length) await startOwnWave(ALL_WAVE, tracks, 0.3);
    } finally {
      setBusy(false);
    }
  };

  const canPlay = src === "yandex" ? yandexReady : src === "vk" ? !!vk.user : true;
  const title = mine && p.wave && p.wave.station !== "user:onyourwave" && !p.wave.station.startsWith("wave:") ? p.wave.title : "Моя волна";
  const sub =
    src === "all"
      ? "Яндекс, VK и ваши файлы — вперемешку"
      : src === "yandex"
        ? yandexReady
          ? "По вашему вкусу в Яндекс Музыке"
          : "Войдите в Яндекс Музыку в настройках"
        : vk.user
          ? "Рекомендации VK Музыки"
          : "Подключите VK в настройках";

  return (
    <div className="page wave-home">
      <div className="seg big">
        {(
          [
            ["all", "Общая"],
            ["yandex", "Яндекс"],
            ["vk", "VK"],
          ] as const
        ).map(([k, label]) => (
          <button key={k} className={src === k ? "on " + k : ""} onClick={() => setSrc(k)}>
            {label}
          </button>
        ))}
      </div>

<div className="horizon">
        <Horizon color={SRC_COLOR[src]} playing={playingHere} />
        <div className="horizon-row">
          <button className="wave-play" onClick={() => (canPlay ? void play() : nav.go({ name: "settings" }))} title={playingHere ? "Пауза" : "Слушать"}>
            {busy || (mine && p.loading) ? <span className="spin" /> : <Icon name={playingHere ? "pause" : "play"} size={30} />}
          </button>
          <div className="horizon-text">
            <h1 className="wave-title">{title}</h1>
            <p className="muted wave-sub">{sub}</p>
          </div>
        </div>
      </div>

      {src !== "vk" && yandexReady && (
        <div className="wave-stations">
          <div className="st-row">
            {shelf.map(({ s, fav: f }) => (
              <StationCard key={s.id} s={s} star={f} on={p.wave?.station === s.id} onClick={() => playStation(s)} />
            ))}
          </div>
          <button className="all-st" onClick={() => nav.go({ name: "stations" })}>
            Все станции <Icon name="chevron" size={14} />
          </button>
        </div>
      )}
    </div>
  );
}

/** Карточка станции: цвет станции фоном, сверху метка (избранное/недавно). */
function StationCard({ s, star, on, onClick }: { s: StationInfo; star: boolean; on: boolean; onClick: () => void }) {
  return (
    <button className={"st-card" + (on ? " on" : "")} style={{ ["--st" as string]: s.color || "var(--accent)" }} onClick={onClick} title={s.name}>
      <small>{star ? "★ избранное" : "недавно"}</small>
      <span>{s.name}</span>
    </button>
  );
}

/** Вкладки «Все станции»: какие типы Яндекса в них попадают. */
const GROUPS: { id: string; name: string; kinds: string[] }[] = [
  { id: "fav", name: "Избранное", kinds: [] },
  { id: "mood", name: "Настроение", kinds: ["mood", "mix-by-mood"] },
  { id: "activity", name: "Занятие", kinds: ["activity", "tempo", "mix-by-activity", "mix-by-tempo"] },
  { id: "genre", name: "Жанр", kinds: ["genre", "mix-by-genre", "micro-genre", "mix-by-micro-genre"] },
  { id: "epoch", name: "Эпоха", kinds: ["epoch"] },
  { id: "lang", name: "Язык", kinds: ["local-language"] },
  { id: "more", name: "Подборки", kinds: ["personal", "editorial", "author"] },
];

/** Страница «Все станции»: группы, поиск, звёздочка — в избранное на главной. */
export function StationsPage() {
  const p = usePlayer();
  const all = useAsync(api.stationsAll, []);
  const { fav, toggleFav } = useFavStations();
  const [tab, setTab] = useState(() => (readList(FAV_KEY).length ? "fav" : "mood"));
  const [q, setQ] = useState("");
  const list = useMemo(() => {
    const data = all.data ?? [];
    const f = q.trim().toLowerCase();
    if (f) return data.filter((s) => s.name.toLowerCase().includes(f));
    if (tab === "fav") return fav.map((id) => data.find((s) => s.id === id)).filter((s): s is StationInfo => !!s);
    const g = GROUPS.find((x) => x.id === tab)!;
    const seen = new Set<string>();
    return data.filter((s) => g.kinds.includes(s.kind ?? "") && !seen.has(s.id) && seen.add(s.id));
  }, [all.data, tab, q, fav]);

  return (
    <div className="page">
      <div className="page-head">
        <h1 className="page-title">Станции</h1>
        <FilterInput className="filter" placeholder={all.data ? `Поиск по ${all.data.length} станциям` : "Поиск станции"} value={q} onChange={setQ} />
      </div>
      {!q && (
        <div className="chips-row">
          {GROUPS.map((g) => (
            <button key={g.id} className={"chip" + (tab === g.id ? " on" : "")} onClick={() => setTab(g.id)}>
              {g.name}
            </button>
          ))}
        </div>
      )}
      <div className="st-grid">
        {list.map((s) => (
          <div key={s.id} className={"st-tile" + (p.wave?.station === s.id ? " on" : "")} style={{ ["--st" as string]: s.color || "var(--accent)" }}>
            <button className="st-play" onClick={() => playStation(s)} title={`Включить «${s.name}»`}>
              {s.iconUri && <img src={cover(s.iconUri, 100)} alt="" loading="lazy" />}
              <span>{s.name}</span>
            </button>
            <button className={"st-star" + (fav.includes(s.id) ? " on" : "")} onClick={() => toggleFav(s.id)} title={fav.includes(s.id) ? "Убрать из избранного" : "В избранное — на главную"}>
              {fav.includes(s.id) ? "★" : "☆"}
            </button>
          </div>
        ))}
      </div>
      {!list.length && (
        <div className="empty">
          {all.loading ? "Загружаю станции…" : tab === "fav" && !q ? "Отметьте звёздочкой станции — они появятся здесь и на главной." : "Ничего не нашлось"}
        </div>
      )}
    </div>
  );
}
