import { useEffect, useMemo, useRef, useState, useSyncExternalStore } from "react";
import { Horizon } from "./Horizon";
import { ThemeScene } from "./ThemeScene";
import { themeDef, themeLook, useUiPrefs } from "./theme";
import { api, cover, localToTrack, StationInfo, Track } from "./api";
import { FilterInput, Icon, useAsync } from "./components";
import { getDownloadedList } from "./downloads";
import { useNav } from "./nav";
import { isMyWave, isVkWave, setWaveFilters, startOwnWave, startVkWave, startWave, toggle, usePlayer } from "./player";
import { useVk } from "./vk";
import { useSc } from "./sc";
import { useSp } from "./sp";
import { Cat } from "./Cat";
import { useCatPrefs } from "./catPrefs";
import { useScDown } from "./scNet";

/** Источники волны на главной. */
type Src = "yandex" | "vk" | "sc" | "sp" | "files";
const SRC: { key: Src; name: string; mark: string; color: string }[] = [
  { key: "yandex", name: "Яндекс", mark: "Я", color: "#ff8a1e" },
  { key: "vk", name: "VK", mark: "VK", color: "#3f7ee8" },
  { key: "sc", name: "SoundCloud", mark: "SC", color: "#e2471a" },
  { key: "sp", name: "Spotify", mark: "SP", color: "#1fb45a" },
  { key: "files", name: "Файлы", mark: "♪", color: "#2fa36b" },
];
const SEL_KEY = "wave_srcs";

/** Отмеченные источники; старый выбор «Общая · Яндекс · VK» переносится. */
let picked: Src[] = (() => {
  const all = SRC.map((s) => s.key);
  const saved = (localStorage.getItem(SEL_KEY) ?? "").split(",").filter((k): k is Src => all.includes(k as Src));
  const old = localStorage.getItem("wave_src") as Src | null;
  return saved.length ? saved : old && all.includes(old) ? [old] : all;
})();
const selListeners = new Set<() => void>();
function setPicked(s: Src[]) {
  picked = s;
  localStorage.setItem(SEL_KEY, s.join(","));
  selListeners.forEach((l) => l());
}
const usePicked = () =>
  useSyncExternalStore(
    (l) => {
      selListeners.add(l);
      return () => selListeners.delete(l);
    },
    () => picked,
  );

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

/** Кнопка «Играть» в плеере включает волну с главной; `want` — главная ещё не открыта. */
export const homePlay = { want: false, run: null as (() => void) | null };

/** Включить станцию Яндекса целиком (не фильтром) и запомнить её в недавних. */
export function playStation(s: StationInfo) {
  writeList(RECENT_KEY, [s.id, ...readList(RECENT_KEY).filter((x) => x !== s.id)].slice(0, 12));
  setPicked(["yandex"]);
  void startWave(s.id, s.name);
}

/** «Из чего волна»: одна кнопка, по нажатию — список с переключателями и подключением. */
function SourcePicker({ sel, connected, onToggle }: { sel: Src[]; connected: Src[]; onToggle: (k: Src) => void }) {
  const [open, setOpen] = useState(false);
  const box = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!open) return;
    const away = (e: MouseEvent) => !box.current?.contains(e.target as Node) && setOpen(false);
    const esc = (e: KeyboardEvent) => e.key === "Escape" && setOpen(false);
    document.addEventListener("mousedown", away);
    document.addEventListener("keydown", esc);
    return () => {
      document.removeEventListener("mousedown", away);
      document.removeEventListener("keydown", esc);
    };
  }, [open]);
  const on = SRC.filter((x) => sel.includes(x.key));
  const label = !on.length ? "Выберите источник" : on.length < 3 ? on.map((x) => x.name).join(" и ") : `${on.length} ${on.length < 5 ? "источника" : "источников"}`;
  return (
    <div className="src-picker" ref={box}>
      <button className="src-btn" onClick={() => setOpen(!open)} aria-expanded={open} title="Из чего собирать волну">
        {on.length > 0 && (
          <span className="src-stack">
            {on.map((x) => (
              <span key={x.key} className="src-ico" style={{ background: x.color }}>
                {x.mark}
              </span>
            ))}
          </span>
        )}
        {label}
        <span className={"src-arrow" + (open ? " up" : "")}>▾</span>
      </button>
      {open && (
        <div className="src-menu">
          {SRC.map((x) => {
            const ready = connected.includes(x.key);
            const active = sel.includes(x.key);
            const last = active && sel.length === 1;
            return (
              <button key={x.key} role={ready ? "switch" : undefined} aria-checked={ready ? active : undefined} disabled={last} title={last ? "Нужен хотя бы один источник" : undefined} onClick={() => onToggle(x.key)}>
                <span className="src-ico" style={{ background: x.color }}>
                  {x.mark}
                </span>
                <span className="src-name">{x.name}</span>
                {ready ? <span className={"src-sw" + (active ? " on" : "")} /> : <span className="src-link">Подключить</span>}
              </button>
            );
          })}
        </div>
      )}
    </div>
  );
}

export function WaveHome({ yandexReady }: { yandexReady: boolean }) {
  const cat = useCatPrefs();
  const ui = useUiPrefs();
  const nav = useNav();
  const p = usePlayer();
  const vk = useVk();
  const sc = useSc();
  const sp = useSp();
  const chosen = usePicked();
  const scDown = useScDown();
  const [filterOpen, setFilterOpen] = useState(false);
  const [hint, setHint] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const { fav } = useFavStations();
  const forYou = useAsync(() => (yandexReady ? api.stations() : Promise.resolve([] as StationInfo[])), [yandexReady]);
  const all = useAsync(() => (yandexReady ? api.stationsAll() : Promise.resolve([] as StationInfo[])), [yandexReady]);

  const connected: Src[] = SRC.map((x) => x.key).filter((k) => (k === "yandex" ? yandexReady : k === "vk" ? !!vk.user : k === "sc" ? !!sc.user || sc.mine.length > 0 : k === "sp" ? !!sp.user : true));
  const sel = connected.filter((k) => chosen.includes(k));
  const names = SRC.filter((x) => sel.includes(x.key)).map((x) => x.name);
  const only = sel.length === 1 ? sel[0] : null;
  const ownTitle = "Моя волна · " + (sel.length === connected.length && sel.length > 2 ? "всё вместе" : names.join(", "));
  // Один Яндекс или один VK — их собственная волна, любое сочетание — общая из вашей музыки.
  const mine = p.offlineWave || (only === "yandex" ? !!p.wave : only === "vk" ? isVkWave() && p.own?.title === "Волна VK" : sel.length > 0 && p.own?.title === ownTitle);
  const playingHere = mine && p.playing;

  const connect = (k: Src) => (k === "yandex" ? nav.go({ name: "collection", tab: "playlists" }) : k === "vk" ? nav.go({ name: "vk" }) : nav.go({ name: k === "sp" ? "sp" : "sc" }));
  const toggleSrc = (k: Src) => {
    setHint(null);
    if (!connected.includes(k)) {
      setPicked([...chosen.filter((x) => x !== k), k]);
      connect(k);
    } else if (!sel.includes(k)) setPicked([...sel, k]);
    else if (sel.length > 1) setPicked(sel.filter((x) => x !== k));
  };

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
    setHint(null);
    if (!sel.length) return connect(chosen[0]);
    if (mine && p.index >= 0) return toggle();
    if (only === "yandex") return void startWave();
    if (only === "vk") return void startVkWave();
    setBusy(true);
    try {
      const out = new Map<string, Track>();
      const add = (l: Track[]) => l.forEach((t) => t.available !== false && !t.preview && !out.has(t.id) && out.set(t.id, t));
      if (sel.includes("yandex")) add(await api.likedTracks().catch(() => [] as Track[]));
      if (sel.includes("vk")) add(vk.mine ?? []);
      if (sel.includes("sc")) add(sc.mine);
      if (sel.includes("sp")) add(sp.mine ?? []);
      if (sel.includes("files")) {
        add(getDownloadedList());
        add((await api.localScan().catch(() => [])).map(localToTrack));
      }
      // «Новое» подмешивается из Яндекса — только если он отмечен.
      if (out.size) await startOwnWave(ownTitle, [...out.values()], sel.includes("yandex") ? 0.3 : 0);
      else setHint("Здесь пока нет треков — отметьте ещё один источник");
    } finally {
      setBusy(false);
    }
  };

  useEffect(() => {
    homePlay.run = () => void play();
    if (homePlay.want) {
      homePlay.want = false;
      void play();
    }
    return () => {
      homePlay.run = null;
    };
  });

  const title = mine && p.wave && !isMyWave(p.wave.station) ? p.wave.title : "Моя волна";
  const sub = hint
    ? hint
    : p.offlineWave
      ? "Нет интернета — играет скачанное"
    : !sel.length
      ? `Подключите ${SRC.find((x) => x.key === chosen[0])?.name}, чтобы слушать`
      : scDown && sel.includes("sc")
        ? only === "sc"
          ? "SoundCloud недоступен в этой сети"
          : "SoundCloud недоступен — играем без него"
      : only === "yandex"
        ? p.waveFilters.length
          ? p.waveFilters.map((f) => f.name).join(" · ")
          : "По вашему вкусу в Яндекс Музыке"
        : only === "vk"
          ? "Рекомендации VK Музыки"
          : only === "sc"
            ? "Ваши лайки SoundCloud"
            : only === "sp"
              ? "Ваши любимые треки Spotify"
            : only === "files"
              ? "Скачанное и свои файлы, без интернета"
              : names.join(", ").replace(", Файлы", ", файлы") + " — вперемешку";
  const theme = themeDef(ui.theme);
  // «Простая» — волны в цвет источников, у остальных тем своя сцена.
  const waves = theme.scene === "waves";
  const rider = cat.wave !== false && <Cat size={78} pick live />;
  // Один источник — его цвет, два — переход между ними, больше — цвет темы.
  const colors = SRC.filter((x) => sel.includes(x.key)).map((x) => x.color);

  return (
    <div className={"page wave-home" + (waves ? "" : " scene-home")}>
      <SourcePicker sel={sel} connected={connected} onToggle={toggleSrc} />

      <div className="horizon">
        {waves ? (
          <Horizon colors={colors.length === 1 || colors.length === 2 ? colors : ["var(--accent)"]} playing={playingHere} rider={rider} />
        ) : (
          <ThemeScene id={theme.id} look={themeLook(theme, ui.mode).look} playing={p.playing} rider={rider} />
        )}
        <div className="horizon-row">
          <button className="wave-play" onClick={() => void play()} title={playingHere ? "Пауза" : "Слушать"}>
            {busy || (mine && p.loading) ? <span className="spin" /> : <Icon name={playingHere ? "pause" : "play"} size={30} />}
          </button>
          <div className="horizon-text">
            <h1 className="wave-title">{title}</h1>
            <p className="muted wave-sub">{sub}</p>
            {sel.includes("yandex") && (
              <button className="tune-btn" onClick={() => setFilterOpen(true)}>
                <Icon name="eq" size={15} /> {p.waveFilters.length ? `Фильтры: ${p.waveFilters.length}` : "Настроить"}
              </button>
            )}
          </div>
        </div>
      </div>

      {filterOpen && <FilterDialog all={all.data} onClose={() => setFilterOpen(false)} />}
      {sel.includes("yandex") && (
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

const FILTER_GROUPS = [
  ["Настроение", "mood"],
  ["Занятие", "activity"],
  ["Жанр", "genre"],
  ["Эпоха", "epoch"],
  ["Язык", "local-language"],
] as const;

/** «Настроить волну»: до трёх станций Яндекса сразу. */
function FilterDialog({ all, onClose }: { all: StationInfo[] | null; onClose: () => void }) {
  const p = usePlayer();
  const [pick, setPick] = useState(p.waveFilters);
  const [more, setMore] = useState<string[]>([]);
  return (
    <div className="modal-bg" onClick={onClose}>
      <div className="modal filter-modal" onClick={(e) => e.stopPropagation()}>
        <div className="filter-head">
          <div>
            <h2>Настроить волну</h2>
            <p className="muted small">До трёх сразу. Работает в волне Яндекса.</p>
          </div>
          <span className="grow" />
          {pick.length > 0 && (
            <button className="btn" onClick={() => setPick([])}>
              Сбросить
            </button>
          )}
          <button
            className="btn primary"
            onClick={() => {
              setPicked(["yandex"]);
              setWaveFilters(pick);
              onClose();
            }}
          >
            <Icon name="play" size={16} /> Слушать
          </button>
        </div>
        <div className="filter-body">
          {!all && <p className="muted">Загружаю станции…</p>}
          {FILTER_GROUPS.map(([name, kind]) => {
            const seen = new Set<string>();
            const list = (all ?? []).filter((s) => s.kind === kind && !seen.has(s.id) && !!seen.add(s.id));
            if (!list.length) return null;
            const open = more.includes(name);
            return (
              <section key={name}>
                <h4>{name}</h4>
                <div className="filter-chips">
                  {/* Выбранное видно всегда, даже если группа свёрнута. */}
                  {list
                    .filter((s, i) => open || i < 14 || pick.some((x) => x.id === s.id))
                    .map((s) => {
                      const on = pick.some((x) => x.id === s.id);
                      return (
                        <button key={s.id} className={"chip" + (on ? " on" : "")} onClick={() => setPick(on ? pick.filter((x) => x.id !== s.id) : [...pick, { id: s.id, name: s.name }].slice(-3))}>
                          {s.name}
                        </button>
                      );
                    })}
                  {list.length > 14 && (
                    <button className="link" onClick={() => setMore(open ? more.filter((x) => x !== name) : [...more, name])}>
                      {open ? "Свернуть" : `Ещё ${list.length - 14}`}
                    </button>
                  )}
                </div>
              </section>
            );
          })}
        </div>
      </div>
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
