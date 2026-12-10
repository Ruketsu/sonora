import { useEffect, useMemo, useState } from "react";
import {
  StationInfo,
  Album,
  api,
  Artist,
  artistCover,
  artistNames,
  cover,
  errText,
  fmtTime,
  Playlist,
  playlistCover,
  playlistTracks,
  Track,
} from "./api";
import { Async, Card, DownloadAll, FilterInput, Icon, Section, TrackList, useAsync } from "./components";
import { useNav } from "./nav";
import { SpotifyImportDialog, TransferDialog } from "./TransferDialog";
import { useVk } from "./vk";
import { clearWaveFilters, isMyWave, playTracks, startOwnWave, startWave, toggle, toggleWaveFilter, usePlayer } from "./player";

// ---------- общие сетки ----------

function AlbumGrid({ albums }: { albums: Album[] }) {
  const nav = useNav();
  if (!albums.length) return <div className="empty">Нет альбомов</div>;
  return (
    <div className="grid">
      {albums.map((a) => (
        <Card
          key={a.id}
          image={cover(a.coverUri)}
          title={a.title}
          subtitle={[a.year, artistNames(a.artists)].filter(Boolean).join(" · ")}
          onClick={() => nav.go({ name: "album", id: a.id })}
        />
      ))}
    </div>
  );
}

function PlaylistGrid({ lists }: { lists: Playlist[] }) {
  const nav = useNav();
  if (!lists.length) return <div className="empty">Нет плейлистов</div>;
  return (
    <div className="grid">
      {lists.map((p) => (
        <Card
          key={p.uid + ":" + p.kind}
          image={playlistCover(p)}
          title={p.title}
          subtitle={p.trackCount != null ? `${p.trackCount} треков` : p.owner?.name ?? undefined}
          onClick={() => nav.go({ name: "playlist", owner: p.uid, kind: p.kind })}
        />
      ))}
    </div>
  );
}

function ArtistGrid({ artists }: { artists: Artist[] }) {
  const nav = useNav();
  if (!artists.length) return <div className="empty">Нет исполнителей</div>;
  return (
    <div className="grid">
      {artists.map((a) => (
        <Card
          key={a.id}
          round
          image={artistCover(a)}
          title={a.name}
          subtitle={a.genres?.slice(0, 2).join(", ")}
          onClick={() => nav.go({ name: "artist", id: a.id })}
        />
      ))}
    </div>
  );
}

function Header({
  image,
  type,
  title,
  sub,
  round,
  actions,
}: {
  image?: string;
  type: string;
  title: string;
  sub?: React.ReactNode;
  round?: boolean;
  actions?: React.ReactNode;
}) {
  return (
    <div className="hero">
      <div className={"hero-img" + (round ? " round" : "")}>
        {image ? <img src={image} alt="" /> : <Icon name="wave" size={64} />}
      </div>
      <div className="hero-info">
        <div className="hero-type">{type}</div>
        <h1>{title}</h1>
        {sub && <div className="hero-sub">{sub}</div>}
        <div className="hero-actions">{actions}</div>
      </div>
    </div>
  );
}

function PlayAll({ tracks, shuffle }: { tracks: Track[]; shuffle?: boolean }) {
  return (
    <>
      <button className="btn primary" disabled={!tracks.length} onClick={() => playTracks(tracks, 0)}>
        <Icon name="play" size={18} /> Слушать
      </button>
      {shuffle !== false && (
        <button
          className="btn"
          disabled={!tracks.length}
          onClick={() => playTracks([...tracks].sort(() => Math.random() - 0.5), 0)}
        >
          <Icon name="shuffle" size={18} /> Вперемешку
        </button>
      )}
    </>
  );
}

const totalDuration = (tracks: Track[]) => tracks.reduce((s, t) => s + (t.durationMs ?? 0), 0) / 1000;

// ---------- Главная ----------

export function HomeView() {
  const nav = useNav();
  const p = usePlayer();
  const stations = useAsync(api.stations, []);
  const personal = useAsync(api.personalPlaylists, []);
  const releases = useAsync(api.newReleases, []);
  const newLists = useAsync(api.newPlaylists, []);
  const waveOn = isMyWave(p.wave?.station);

  return (
    <div className="page">
      <div className="wave-hero">
        <div className="wave-anim" data-on={waveOn && p.playing ? "1" : "0"}>
          {Array.from({ length: 5 }).map((_, i) => (
            <span key={i} />
          ))}
        </div>
        <div>
          <h1>Моя волна</h1>
          <p className="muted">Бесконечный поток под ваш вкус. Лайки и пропуски её настраивают.</p>
          {p.waveFilters.length > 0 && (
            <div className="wave-filters">
              {p.waveFilters.map((f) => (
                <button key={f.id} className="wave-filter" onClick={() => toggleWaveFilter(f)} title="Убрать фильтр">
                  {f.name} <Icon name="close" size={14} />
                </button>
              ))}
              <button className="link small" onClick={clearWaveFilters}>
                Сбросить
              </button>
            </div>
          )}
          <button className="btn primary big" onClick={() => (waveOn ? toggle() : startWave())}>
            <Icon name={waveOn && p.playing ? "pause" : "play"} size={20} />
            {waveOn ? "Волна играет" : "Запустить"}
          </button>
        </div>
      </div>

      <StationsSection forYou={stations.data ?? []} />

      <Section title="Собрано для вас">
        <Async state={personal}>{(d) => <PlaylistGrid lists={d} />}</Async>
      </Section>

      <Section
        title="Чарт"
        action={
          <button className="link" onClick={() => nav.go({ name: "chart" })}>
            Открыть
          </button>
        }
      >
        <ChartPreview />
      </Section>

      <Section title="Новые релизы">
        <Async state={releases}>{(d) => <AlbumGrid albums={d.slice(0, 18)} />}</Async>
      </Section>

      <Section title="Новые плейлисты">
        <Async state={newLists}>{(d) => <PlaylistGrid lists={d.slice(0, 12)} />}</Async>
      </Section>
    </div>
  );
}

export function ChartPreview() {
  const chart = useAsync(api.chart, []);
  return <Async state={chart}>{(c) => <TrackList tracks={playlistTracks(c).slice(0, 10)} numbered />}</Async>;
}

export function ChartView() {
  const chart = useAsync(api.chart, []);
  return (
    <div className="page">
      <Async state={chart}>
        {(c) => {
          const tracks = playlistTracks(c);
          return (
            <>
              <Header
                image={playlistCover(c, 400)}
                type="Чарт"
                title={c.title || "Чарт"}
                sub={`${tracks.length} треков`}
                actions={<PlayAll tracks={tracks} shuffle={false} />}
              />
              <TrackList tracks={tracks} numbered />
            </>
          );
        }}
      </Async>
    </div>
  );
}

// ---------- Поиск ----------

const SEARCH_TABS = [
  ["all", "Всё"],
  ["track", "Треки"],
  ["artist", "Исполнители"],
  ["album", "Альбомы"],
  ["playlist", "Плейлисты"],
  ["podcast", "Подкасты"],
] as const;

export function SearchView({ q }: { q?: string }) {
  const [text, setText] = useState(q ?? "");
  const [query, setQuery] = useState(q ?? "");
  const [tab, setTab] = useState<string>("all");
  const [suggest, setSuggest] = useState<string[]>([]);

  useEffect(() => {
    const t = setTimeout(() => setQuery(text.trim()), 400);
    return () => clearTimeout(t);
  }, [text]);

  useEffect(() => {
    if (text.trim().length < 2) return setSuggest([]);
    const t = setTimeout(() => api.searchSuggest(text.trim()).then(setSuggest).catch(() => {}), 200);
    return () => clearTimeout(t);
  }, [text]);

  const res = useAsync(() => (query ? api.search(query, tab, 0) : Promise.resolve(null)), [query, tab]);

  return (
    <div className="page">
      <div className="search-bar">
        <Icon name="search" />
        <input
          autoFocus
          value={text}
          onChange={(e) => setText(e.target.value)}
          placeholder="Треки, альбомы, исполнители, плейлисты"
          list="suggest"
        />
        <datalist id="suggest">
          {suggest.map((s) => (
            <option key={s} value={s} />
          ))}
        </datalist>
        {text && (
          <button className="icon-btn" onClick={() => setText("")}>
            <Icon name="close" size={16} />
          </button>
        )}
      </div>
      <div className="tabs">
        {SEARCH_TABS.map(([k, label]) => (
          <button key={k} className={tab === k ? "on" : ""} onClick={() => setTab(k)}>
            {label}
          </button>
        ))}
      </div>

      {!query ? (
        <div className="empty">Начните вводить запрос</div>
      ) : (
        <Async state={res}>
          {(r) =>
            r && (
              <>
                {r.misspellCorrected && r.misspellResult && (
                  <p className="muted">
                    Показаны результаты для «{r.misspellResult}»
                  </p>
                )}
                {r.tracks && r.tracks.results.length > 0 && (
                  <Section title="Треки">
                    <TrackList tracks={tab === "all" ? r.tracks.results.slice(0, 8) : r.tracks.results} single />
                  </Section>
                )}
                {r.artists && r.artists.results.length > 0 && (
                  <Section title="Исполнители">
                    <ArtistGrid artists={r.artists.results} />
                  </Section>
                )}
                {r.albums && r.albums.results.length > 0 && (
                  <Section title={tab === "podcast" ? "Подкасты" : "Альбомы"}>
                    <AlbumGrid albums={r.albums.results} />
                  </Section>
                )}
                {r.playlists && r.playlists.results.length > 0 && (
                  <Section title="Плейлисты">
                    <PlaylistGrid lists={r.playlists.results} />
                  </Section>
                )}
                {!r.tracks?.results.length &&
                  !r.artists?.results.length &&
                  !r.albums?.results.length &&
                  !r.playlists?.results.length && <div className="empty">Ничего не найдено</div>}
              </>
            )
          }
        </Async>
      )}
    </div>
  );
}

// ---------- Коллекция ----------

export function CollectionView({ tab = "tracks" }: { tab?: "tracks" | "playlists" | "albums" | "artists" }) {
  const nav = useNav();
  const tabs = [
    ["tracks", "Мне нравится"],
    ["playlists", "Плейлисты"],
    ["albums", "Альбомы"],
    ["artists", "Исполнители"],
  ] as const;
  return (
    <div className="page">
      <h1 className="page-title">Коллекция</h1>
      <div className="tabs">
        {tabs.map(([k, label]) => (
          <button key={k} className={tab === k ? "on" : ""} onClick={() => nav.go({ name: "collection", tab: k })}>
            {label}
          </button>
        ))}
      </div>
      {tab === "tracks" && <LikedTracks />}
      {tab === "playlists" && <MyPlaylists />}
      {tab === "albums" && <LikedAlbums />}
      {tab === "artists" && <LikedArtists />}
    </div>
  );
}

function LikedTracks() {
  const s = useAsync(api.likedTracks, []);
  const [filter, setFilter] = useState("");
  return (
    <Async state={s}>
      {(tracks) => {
        const f = filter.toLowerCase();
        const shown = f
          ? tracks.filter((t) => (t.title + " " + artistNames(t.artists)).toLowerCase().includes(f))
          : tracks;
        return (
          <>
            <YandexLikesWave tracks={tracks} />
            <div className="toolbar">
              <PlayAll tracks={shown} />
              <DownloadAll tracks={tracks} />
              <FilterInput placeholder="Фильтр" value={filter} onChange={setFilter} />
              <span className="muted">
                {tracks.length} треков · {fmtTime(totalDuration(tracks))}
              </span>
            </div>
            <TrackList tracks={shown} />
          </>
        );
      }}
    </Async>
  );
}

function MyPlaylists() {
  const mine = useAsync(api.myPlaylists, []);
  const liked = useAsync(api.likedPlaylists, []);
  const nav = useNav();
  const [spotify, setSpotify] = useState(false);
  const create = async () => {
    const title = prompt("Название плейлиста");
    if (!title) return;
    try {
      const p = await api.createPlaylist(title);
      nav.go({ name: "playlist", owner: p.uid, kind: p.kind });
    } catch (e) {
      alert(errText(e));
    }
  };
  return (
    <>
      <Section
        title="Мои плейлисты"
        action={
          <>
            <button className="btn" onClick={() => setSpotify(true)} title="Перенести публичный плейлист Spotify по ссылке">
              Импорт из Spotify
            </button>
            <button className="btn" onClick={create}>
              <Icon name="plus" size={16} /> Создать
            </button>
          </>
        }
      >
        <Async state={mine}>{(d) => <PlaylistGrid lists={d} />}</Async>
      </Section>
      {spotify && <SpotifyImportDialog defaultTarget="yandex" onClose={() => setSpotify(false)} />}
      <Section title="Понравившиеся">
        <Async state={liked}>{(d) => <PlaylistGrid lists={d} />}</Async>
      </Section>
    </>
  );
}

function LikedAlbums() {
  const s = useAsync(api.likedAlbums, []);
  return <Async state={s}>{(d) => <AlbumGrid albums={d} />}</Async>;
}

function LikedArtists() {
  const s = useAsync(api.likedArtists, []);
  return <Async state={s}>{(d) => <ArtistGrid artists={d} />}</Async>;
}

// ---------- Плейлист ----------

export function PlaylistView({ owner, kind, myUid }: { owner: string; kind: string; myUid: string }) {
  const s = useAsync(() => api.playlist(owner, kind), [owner, kind]);
  const nav = useNav();
  const [liked, setLiked] = useState(false);
  const [transfer, setTransfer] = useState(false);
  const vk = useVk();
  const mine = owner === myUid;

  return (
    <div className="page">
      <Async state={s}>
        {(pl) => {
          const tracks = playlistTracks(pl);
          const rename = async () => {
            const title = prompt("Новое название", pl.title);
            if (!title) return;
            try {
              s.setData({ ...pl, ...(await api.renamePlaylist(kind, title)), tracks: pl.tracks });
            } catch (e) {
              alert(errText(e));
            }
          };
          const remove = async () => {
            if (!confirm(`Удалить плейлист «${pl.title}»?`)) return;
            try {
              await api.deletePlaylist(kind);
              nav.go({ name: "collection", tab: "playlists" });
            } catch (e) {
              alert(errText(e));
            }
          };
          return (
            <>
              <Header
                image={playlistCover(pl, 400)}
                type="Плейлист"
                title={pl.title}
                sub={
                  <>
                    {pl.owner?.name && <span>{pl.owner.name} · </span>}
                    {tracks.length} треков · {fmtTime(totalDuration(tracks))}
                    {pl.description && <p className="desc">{pl.description}</p>}
                  </>
                }
                actions={
                  <>
                    <PlayAll tracks={tracks} />
                    <DownloadAll tracks={tracks} />
                    {vk.user && tracks.length > 0 && (
                      <button className="btn" onClick={() => setTransfer(true)} title="Найти треки в VK и сохранить в новый плейлист VK">
                        Перенести в VK
                      </button>
                    )}
                    {transfer && <TransferDialog title={pl.title} target="VK" run={() => api.transferToVk(owner, kind)} onClose={() => setTransfer(false)} />}
                    {mine ? (
                      <>
                        <button className="btn" onClick={rename}>
                          Переименовать
                        </button>
                        <button className="btn" onClick={remove} title="Удалить плейлист">
                          <Icon name="trash" size={18} />
                        </button>
                      </>
                    ) : (
                      <button
                        className={"btn" + (liked ? " on" : "")}
                        onClick={() =>
                          api
                            .setLike("playlist", `${pl.uid}:${pl.kind}`, !liked)
                            .then(() => setLiked(!liked))
                            .catch((e) => alert(errText(e)))
                        }
                      >
                        <Icon name="heart" size={18} filled={liked} />
                      </button>
                    )}
                  </>
                }
              />
              <TrackList
                tracks={tracks}
                onRemove={
                  mine
                    ? (i) =>
                        api
                          .playlistRemoveTrack(kind, i)
                          .then(() => s.reload())
                          .catch((e) => alert(errText(e)))
                    : undefined
                }
              />
            </>
          );
        }}
      </Async>
    </div>
  );
}

// ---------- Альбом ----------

export function AlbumView({ id }: { id: string }) {
  const s = useAsync(() => api.album(id), [id]);
  const nav = useNav();
  const [liked, setLiked] = useState(false);
  return (
    <div className="page">
      <Async state={s}>
        {(a) => {
          const volumes = a.volumes ?? [];
          const tracks = volumes.flat();
          return (
            <>
              <Header
                image={cover(a.coverUri, 400)}
                type={a.type === "single" ? "Сингл" : a.type === "podcast" ? "Подкаст" : "Альбом"}
                title={a.title + (a.version ? ` (${a.version})` : "")}
                sub={
                  <>
                    {a.artists.map((ar, k) => (
                      <span key={ar.id}>
                        {k > 0 && ", "}
                        <a onClick={() => nav.go({ name: "artist", id: ar.id })}>{ar.name}</a>
                      </span>
                    ))}
                    {a.year && <span> · {a.year}</span>}
                    {a.genre && <span> · {a.genre}</span>}
                    <span>
                      {" "}
                      · {tracks.length} треков · {fmtTime(totalDuration(tracks))}
                    </span>
                  </>
                }
                actions={
                  <>
                    <PlayAll tracks={tracks} />
                    <DownloadAll tracks={tracks} />
                    <button
                      className={"btn" + (liked ? " on" : "")}
                      onClick={() =>
                        api
                          .setLike("album", a.id, !liked)
                          .then(() => setLiked(!liked))
                          .catch((e) => alert(errText(e)))
                      }
                    >
                      <Icon name="heart" size={18} filled={liked} />
                    </button>
                  </>
                }
              />
              {volumes.map((v, i) => (
                <div key={i}>
                  {volumes.length > 1 && <h3 className="volume">Диск {i + 1}</h3>}
                  <TrackList tracks={v} showAlbum={false} numbered />
                </div>
              ))}
            </>
          );
        }}
      </Async>
    </div>
  );
}

// ---------- Исполнитель ----------

export function ArtistView({ id }: { id: string }) {
  const s = useAsync(() => api.artist(id), [id]);
  const [all, setAll] = useState<Track[] | null>(null);
  const [albums, setAlbums] = useState<Album[] | null>(null);
  const [liked, setLiked] = useState(false);
  useEffect(() => {
    setAll(null);
    setAlbums(null);
  }, [id]);

  return (
    <div className="page">
      <Async state={s}>
        {(b) => (
          <>
            <Header
              round
              image={artistCover(b.artist, 400)}
              type="Исполнитель"
              title={b.artist.name}
              sub={b.artist.genres?.join(", ")}
              actions={
                <>
                  <button className="btn primary" onClick={() => startWave(`artist:${id}`, b.artist.name)}>
                    <Icon name="wave" size={18} /> Волна по исполнителю
                  </button>
                  <PlayAll tracks={b.popularTracks} shuffle={false} />
                  <button
                    className={"btn" + (liked ? " on" : "")}
                    onClick={() =>
                      api
                        .setLike("artist", id, !liked)
                        .then(() => setLiked(!liked))
                        .catch((e) => alert(errText(e)))
                    }
                  >
                    <Icon name="heart" size={18} filled={liked} />
                  </button>
                </>
              }
            />
            <Section
              title="Популярные треки"
              action={
                !all && (
                  <button className="link" onClick={() => api.artistTracks(id, 0).then(setAll)}>
                    Все треки
                  </button>
                )
              }
            >
              <TrackList tracks={all ?? b.popularTracks.slice(0, 10)} />
            </Section>
            <Section
              title="Альбомы"
              action={
                !albums && (
                  <button className="link" onClick={() => api.artistAlbums(id, 0).then(setAlbums)}>
                    Все альбомы
                  </button>
                )
              }
            >
              <AlbumGrid albums={albums ?? b.albums} />
            </Section>
            {b.alsoAlbums.length > 0 && (
              <Section title="Сборники и участие">
                <AlbumGrid albums={b.alsoAlbums} />
              </Section>
            )}
            {b.similarArtists.length > 0 && (
              <Section title="Похожие исполнители">
                <ArtistGrid artists={b.similarArtists} />
              </Section>
            )}
          </>
        )}
      </Async>
    </div>
  );
}

// ---------- станции по категориям ----------

/** Вкладки станций: какие типы Яндекса в них попадают. */
const STATION_TABS: { id: string; name: string; kinds: string[] }[] = [
  { id: "foryou", name: "Для вас", kinds: ["personal"] },
  { id: "mood", name: "Настроение", kinds: ["mood", "mix-by-mood"] },
  { id: "activity", name: "Занятия", kinds: ["activity", "tempo", "mix-by-activity", "mix-by-tempo"] },
  { id: "genre", name: "Жанры", kinds: ["genre", "mix-by-genre"] },
  { id: "micro", name: "Поджанры", kinds: ["micro-genre", "mix-by-micro-genre"] },
  { id: "epoch", name: "Эпохи", kinds: ["epoch"] },
  { id: "lang", name: "Языки", kinds: ["local-language"] },
  { id: "more", name: "Подборки", kinds: ["editorial", "author"] },
];

function StationsSection({ forYou }: { forYou: StationInfo[] }) {
  const p = usePlayer();
  const all = useAsync(api.stationsAll, []);
  const [tab, setTab] = useState("foryou");
  const [q, setQ] = useState("");
  const list = useMemo(() => {
    const t = STATION_TABS.find((x) => x.id === tab)!;
    const fromAll = (all.data ?? []).filter((s) => t.kinds.includes(s.kind ?? ""));
    let res = tab === "foryou" ? [...forYou.filter((s) => s.id !== "user:onyourwave"), ...fromAll] : fromAll;
    const f = q.trim().toLowerCase();
    if (f) res = (all.data ?? []).filter((s) => s.name.toLowerCase().includes(f));
    const seen = new Set<string>();
    return res.filter((s) => !seen.has(s.id) && seen.add(s.id));
  }, [all.data, forYou, tab, q]);
  const total = all.data?.length ?? 0;
  const [recent, setRecent] = useState<string[]>(() => JSON.parse(localStorage.getItem("recent_stations") ?? "[]"));
  const play = (s: StationInfo) => {
    const r = [s.id, ...recent.filter((x) => x !== s.id)].slice(0, 8);
    setRecent(r);
    localStorage.setItem("recent_stations", JSON.stringify(r));
    toggleWaveFilter(s);
  };
  const byId = new Map([...forYou, ...(all.data ?? [])].map((s) => [s.id, s]));
  const recentList = recent.map((id) => byId.get(id)).filter((s): s is StationInfo => !!s);

  return (
    <Section
      title="Станции"
      action={
        <FilterInput
          className="filter station-search"
          placeholder={total ? `Поиск по ${total} станциям` : "Поиск станции"}
          value={q}
          onChange={setQ}
        />
      }
    >
      {!q && (
        <div className="tabs">
          {STATION_TABS.map((t) => (
            <button key={t.id} className={tab === t.id ? "on" : ""} onClick={() => setTab(t.id)}>
              {t.name}
            </button>
          ))}
        </div>
      )}
      {!q && recentList.length > 0 && (
        <>
          <div className="muted small station-sub">Недавние</div>
          <div className="station-row">
            {recentList.map((s) => (
              <StationTile key={s.id} s={s} on={p.waveFilters.some((f) => f.id === s.id)} onClick={() => play(s)} />
            ))}
          </div>
        </>
      )}
      <div className="station-grid">
        {list.map((s) => (
          <StationTile key={s.id} s={s} on={p.waveFilters.some((f) => f.id === s.id)} onClick={() => play(s)} />
        ))}
      </div>
      {!list.length && <div className="muted">{all.loading ? "Загружаю станции…" : "Ничего не нашлось"}</div>}
    </Section>
  );
}

/** Плитка станции: цвет станции фоном, иконка и название. */
/** Запасной значок, если картинка станции не загрузилась. */
const KIND_EMOJI: Record<string, string> = {
  personal: "💜", mood: "😊", "mix-by-mood": "😊", activity: "🏃", "mix-by-activity": "🏃", tempo: "⏱️", "mix-by-tempo": "⏱️",
  genre: "🎸", "mix-by-genre": "🎸", "micro-genre": "🎧", "mix-by-micro-genre": "🎧", epoch: "📻", "local-language": "🌐",
  editorial: "✨", author: "🎤",
};

function StationTile({ s, on, onClick }: { s: StationInfo; on: boolean; onClick: () => void }) {
  const [broken, setBroken] = useState(false);
  return (
    <button
      className={"station-tile" + (on ? " on" : "")}
      style={{ ["--st" as string]: s.color || "var(--accent)" }}
      onClick={onClick}
      title={on ? `Убрать «${s.name}» из Моей волны` : `Добавить «${s.name}» в Мою волну`}
    >
      {s.iconUri && !broken ? (
        <img src={cover(s.iconUri, 100)} alt="" loading="lazy" onError={() => setBroken(true)} />
      ) : (
        <em className="station-emoji">{KIND_EMOJI[s.kind ?? ""] ?? "🎵"}</em>
      )}
      <span>{s.name}</span>
      {on && <Icon name="check" size={18} />}
    </button>
  );
}

/** Своя волна по лайкам Яндекса — отдельно от общей «Мне нравится». */
const YA_LIKES_WAVE = "Волна по лайкам Яндекса";
function YandexLikesWave({ tracks }: { tracks: Track[] }) {
  const p = usePlayer();
  const on = p.own?.title === YA_LIKES_WAVE;
  return (
    <div className="wave-hero small">
      <div>
        <h2>Моя волна по лайкам</h2>
        <p className="muted">Только ваши лайки в Яндекс Музыке — по истории прослушиваний и похожести.</p>
      </div>
      <button className="btn primary big" disabled={!tracks.length} onClick={() => (on ? toggle() : void startOwnWave(YA_LIKES_WAVE, tracks))}>
        <Icon name={on && p.playing ? "pause" : "wave"} size={20} /> {on ? (p.playing ? "Пауза" : "Продолжить") : "Запустить"}
      </button>
    </div>
  );
}
