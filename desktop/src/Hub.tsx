import { ReactNode, useEffect, useMemo, useState } from "react";
import { Album, api, Artist, artistCover, artistNames, cover, localToTrack, Playlist, playlistCover, ScPlaylist, Track, vkPlaylistCover, VkPlaylist } from "./api";
import { Card, Icon, Loader, TrackList, useAsync } from "./components";
import { getDownloadedList, useDownloads } from "./downloads";
import { useNav } from "./nav";
import { playTracks } from "./player";
import { useVk } from "./vk";
import { useSc } from "./sc";
import { useSp } from "./sp";
import { ScLinkDialog } from "./ScView";
import { countText, Mosaic } from "./ListsView";
import { useMyLists } from "./mylists";
import { useMerged } from "./dupes";
import { REPEAT, useRepeat } from "./repeat";
import { ChartPreview } from "./views";

type Src = "all" | "yandex" | "vk" | "sc" | "sp";

/** Горизонтальная полка карточек с заголовком и ссылкой «Все ›». */
function Shelf({ title, more, onMore, children }: { title: string; more?: string; onMore?: () => void; children: ReactNode }) {
  return (
    <section className="shelf-sec">
      <div className="section-head">
        <h2>{title}</h2>
        {more && onMore && (
          <button className="link" onClick={onMore}>
            {more} ›
          </button>
        )}
      </div>
      <div className="shelf">{children}</div>
    </section>
  );
}

/**
 * «Коллекция»: плейлисты, альбомы и исполнители из всех сервисов полками,
 * ниже — чарт, новинки и подборки. Чипы оставляют один сервис.
 */
export function CollectionHub({ yandexReady }: { yandexReady: boolean }) {
  const nav = useNav();
  const vk = useVk();
  const my = useMyLists();
  const vkReady = !!vk.user;
  const [src, setSrc] = useState<Src>(() => (localStorage.getItem("coll_src") as Src) || "all");
  const pick = (s: Src) => {
    setSrc(s);
    localStorage.setItem("coll_src", s);
  };
  const ya = yandexReady && (src === "all" || src === "yandex");
  const vkOn = vkReady && (src === "all" || src === "vk");
  const sc = useSc();
  const scOn = src === "sc" || (src === "all" && (!!sc.user || sc.mine.length > 0));
  const sp = useSp();
  const spOn = src === "sp" || (src === "all" && !!sp.user);
  const scPl = useAsync(() => (sc.user ? api.scPlaylists(sc.user.id) : Promise.resolve([] as ScPlaylist[])), [sc.user?.id]);
  const [link, setLink] = useState(false);
  const none = Promise.resolve([] as never[]);
  const mine = useAsync(() => (yandexReady ? api.myPlaylists() : none), [yandexReady]);
  const likedPl = useAsync(() => (yandexReady ? api.likedPlaylists() : none), [yandexReady]);
  const albums = useAsync(() => (yandexReady ? api.likedAlbums() : none), [yandexReady]);
  const artists = useAsync(() => (yandexReady ? api.likedArtists() : none), [yandexReady]);
  const releases = useAsync(() => (yandexReady ? api.newReleases() : none), [yandexReady]);
  const personal = useAsync(() => (yandexReady ? api.personalPlaylists() : none), [yandexReady]);
  const vkPl = useAsync(() => (vkReady ? api.vkPlaylists().then((r) => r.items) : Promise.resolve([] as VkPlaylist[])), [vkReady]);

  const yaLists: Playlist[] = [...(mine.data ?? []), ...(likedPl.data ?? [])];
  const loading = (ya && mine.loading) || (vkOn && vkPl.loading);

  return (
    <div className="page">
      <div className="page-head">
        <h1 className="page-title">Коллекция</h1>
        <div className="chips-row tight">
          {(
            [
              ["all", "Все"],
              ["yandex", "Яндекс"],
              ["vk", "VK"],
              ["sc", "SoundCloud"],
              ["sp", "Spotify"],
            ] as const
          ).map(([k, label]) => (
            <button key={k} className={"chip" + (src === k ? " on" : "")} onClick={() => pick(k)}>
              {label}
            </button>
          ))}
        </div>
      </div>

      {link && <ScLinkDialog onClose={() => setLink(false)} />}
      {/* Треки сервисов — первыми и крупно: раньше их искали под плейлистами. */}
      {(vkOn || scOn || spOn || (src === "vk" && !vkReady)) && (
        <div className="lib-cards svc">
          {vkOn && (
            <ServiceCard cls="svc-vk" icon="music" title="Мои аудио VK" sub={vk.mine ? `${countText(vk.mine.length)} · они же лайки VK` : "загружаю…"} tracks={vk.mine ?? []} onOpen={() => nav.go({ name: "vk", tab: "mine" })} />
          )}
          {src === "vk" && !vkReady && <ServiceCard cls="svc-vk" icon="user" title="Войти в VK" sub="Свои аудио, плейлисты и подборки" onOpen={() => nav.go({ name: "vk" })} />}
          {scOn &&
            (!sc.user && !sc.mine.length ? (
              <ServiceCard cls="svc-sc" icon="plus" title="Подключить SoundCloud" sub="По ссылке на профиль, без пароля" onOpen={() => setLink(true)} />
            ) : (
              <ServiceCard cls="svc-sc" icon="heart" title="Лайки SoundCloud" sub={`${countText(sc.mine.length)}${sc.user ? ` · ${sc.user.name}` : ""}`} tracks={sc.mine} onOpen={() => nav.go({ name: "sc", tab: "likes" })} />
            ))}
          {spOn &&
            (sp.user ? (
              <ServiceCard cls="svc-sp" icon="heart" title="Любимое в Spotify" sub={sp.mine ? `${countText(sp.mine.length)} · ${sp.user.name}` : "загружаю…"} tracks={sp.mine ?? []} onOpen={() => nav.go({ name: "sp", tab: "likes" })} />
            ) : (
              <ServiceCard cls="svc-sp" icon="user" title="Войти в Spotify" sub="Подойдёт и бесплатный аккаунт" onOpen={() => nav.go({ name: "sp" })} />
            ))}
          {vkOn && <ServiceCard cls="svc-plain" icon="wave" title="Подборки VK" sub="Рекомендации и новинки" onOpen={() => nav.go({ name: "vk", tab: "catalog" })} />}
          {src === "sc" && <ServiceCard cls="svc-plain" icon="search" title="Поиск в SoundCloud" sub="Треки и плейлисты" onOpen={() => nav.go({ name: "sc", tab: "search" })} />}
          {src === "sp" && sp.user && <ServiceCard cls="svc-plain" icon="search" title="Поиск в Spotify" sub="Треки и плейлисты" onOpen={() => nav.go({ name: "sp", tab: "search" })} />}
        </div>
      )}

      {!yandexReady && !vkReady && !scOn && !spOn && <div className="empty">Подключите Яндекс Музыку, VK, SoundCloud или Spotify в настройках — здесь появятся плейлисты, альбомы и исполнители.</div>}
      {loading && !yaLists.length && !(vkPl.data ?? []).length && <Loader />}

      {(src === "all" || (ya && yaLists.length > 0) || (vkOn && (vkPl.data ?? []).length > 0) || (scOn && (scPl.data ?? []).length > 0) || (spOn && (sp.lists ?? []).length > 0)) && (
        <Shelf title="Плейлисты" more="Все" onMore={() => (src === "vk" ? nav.go({ name: "vk", tab: "playlists" }) : src === "sc" ? nav.go({ name: "sc", tab: "playlists" }) : src === "sp" ? nav.go({ name: "sp", tab: "playlists" }) : src === "all" ? nav.go({ name: "lists" }) : nav.go({ name: "collection", tab: "playlists" }))}>
          {src === "all" && (
            <>
              {my.map((l) => (
                <button key={l.id} className="card" onClick={() => nav.go({ name: "myList", id: l.id })} title={l.title}>
                  <div className="card-img">
                    <Mosaic list={l} />
                  </div>
                  <div className="card-title">{l.title}</div>
                  <div className="card-sub">Sonora · {countText(l.tracks.length)}</div>
                </button>
              ))}
              {!my.length && (
                <button className="card" onClick={() => nav.go({ name: "lists" })}>
                  <div className="card-img">
                    <Icon name="plus" size={40} />
                  </div>
                  <div className="card-title">Новый плейлист</div>
                  <div className="card-sub">из любых сервисов</div>
                </button>
              )}
            </>
          )}
          {ya &&
            yaLists.map((p) => (
              <Card
                key={"y" + p.uid + ":" + p.kind}
                image={playlistCover(p)}
                title={p.title}
                subtitle={`Яндекс${p.trackCount != null ? " · " + p.trackCount : ""}`}
                onClick={() => nav.go({ name: "playlist", owner: p.uid, kind: p.kind })}
              />
            ))}
          {vkOn &&
            (vkPl.data ?? []).map((p) => (
              <Card
                key={`v${p.owner_id}_${p.id}`}
                image={vkPlaylistCover(p)}
                title={p.title}
                subtitle={`VK · ${p.count}`}
                onClick={() => nav.go({ name: "vkPlaylist", ownerId: p.owner_id, id: p.id, accessKey: p.access_key, title: p.title, cover: vkPlaylistCover(p) })}
              />
            ))}
          {scOn &&
            (scPl.data ?? []).map((p) => (
              <Card key={"s" + p.id} image={cover(p.cover)} title={p.title} subtitle={`SoundCloud · ${p.count}`} onClick={() => nav.go({ name: "scPlaylist", id: p.id })} />
            ))}
          {spOn &&
            (sp.lists ?? []).map((p) => (
              <Card key={p.uri} image={cover(p.cover)} title={p.title} subtitle={`Spotify · ${p.kind === "album" ? "альбом" : p.author}`} onClick={() => nav.go({ name: "spList", uri: p.uri })} />
            ))}
        </Shelf>
      )}

      {ya && (albums.data ?? []).length > 0 && (
        <Shelf title="Альбомы" more="Все" onMore={() => nav.go({ name: "collection", tab: "albums" })}>
          {(albums.data as Album[]).map((a) => (
            <Card key={a.id} image={cover(a.coverUri)} title={a.title} subtitle={[artistNames(a.artists), a.year].filter(Boolean).join(" · ")} onClick={() => nav.go({ name: "album", id: a.id })} />
          ))}
        </Shelf>
      )}

      {ya && (artists.data ?? []).length > 0 && (
        <Shelf title="Исполнители" more="Все" onMore={() => nav.go({ name: "collection", tab: "artists" })}>
          {(artists.data as Artist[]).map((a) => (
            <Card key={a.id} round image={artistCover(a)} title={a.name} onClick={() => nav.go({ name: "artist", id: a.id })} />
          ))}
        </Shelf>
      )}

      {ya && (
        <section className="section">
          <div className="section-head">
            <h2>Чарт</h2>
            <button className="link" onClick={() => nav.go({ name: "chart" })}>
              Весь чарт ›
            </button>
          </div>
          <ChartPreview />
        </section>
      )}

      {ya && (releases.data ?? []).length > 0 && (
        <Shelf title="Новые релизы">
          {(releases.data as Album[]).slice(0, 20).map((a) => (
            <Card key={a.id} image={cover(a.coverUri)} title={a.title} subtitle={artistNames(a.artists)} onClick={() => nav.go({ name: "album", id: a.id })} />
          ))}
        </Shelf>
      )}

      {ya && (personal.data ?? []).length > 0 && (
        <Shelf title="Собрано для вас">
          {(personal.data as Playlist[]).map((p) => (
            <Card key={p.uid + ":" + p.kind} image={playlistCover(p)} title={p.title} onClick={() => nav.go({ name: "playlist", owner: p.uid, kind: p.kind })} />
          ))}
        </Shelf>
      )}
    </div>
  );
}

/** Крупная карточка сервиса: открыть список или сразу слушать. */
function ServiceCard({ cls, icon, title, sub, tracks, onOpen }: { cls: string; icon: string; title: string; sub: string; tracks?: Track[]; onOpen: () => void }) {
  return (
    <div className={"lib-card " + cls} onClick={onOpen} role="button">
      <span className="lib-ico">
        <Icon name={icon} size={24} />
      </span>
      <b>{title}</b>
      <span className="lib-sub">{sub}</span>
      {tracks && (
        <button
          className="lib-play"
          disabled={!tracks.length}
          onClick={(e) => {
            e.stopPropagation();
            playTracks(tracks);
          }}
          title="Слушать"
        >
          <Icon name="play" size={20} />
        </button>
      )}
    </div>
  );
}

/** «Медиатека»: три большие карточки (лайки, скачанное, свои файлы) и недавно прослушанное. */
export function LibraryView({ yandexReady }: { yandexReady: boolean }) {
  const nav = useNav();
  const vk = useVk();
  const sc = useSc();
  const sp = useSp();
  const dl = useDownloads();
  const likes = useAsync(() => (yandexReady ? api.likedTracks() : Promise.resolve([] as Track[])), [yandexReady]);
  const files = useAsync(() => api.localScan().then((l) => l.map(localToTrack)), []);
  const liked = useMerged(useMemo(() => [...(likes.data ?? []), ...(vk.mine ?? []), ...(sp.mine ?? []), ...sc.mine], [likes.data, vk.mine, sp.mine, sc.mine]));
  const repeat = useRepeat();
  const downloaded = useMemo(() => getDownloadedList(), [dl.done]);
  const [hist, setHist] = useState<Track[] | null>(null);
  useEffect(() => {
    api
      .history(12)
      .then((l) => setHist(l.flatMap((h) => { try { return [JSON.parse(h.track) as Track]; } catch { return []; } })))
      .catch(() => setHist([]));
  }, []);

  const cards: { key: string; title: string; sub: string; icon: string; cls: string; tracks: Track[]; open: () => void }[] = [
    {
      key: "likes",
      title: "Мне нравится",
      sub: likes.loading && yandexReady ? "загружаю…" : `${countText(liked.length)} · ${[yandexReady && "Яндекс", vk.user && "VK", sp.user && "Spotify", sc.mine.length > 0 && "SoundCloud"].filter(Boolean).join(", ") || "нет сервисов"}`,
      icon: "heart",
      cls: "lib-likes",
      tracks: liked,
      open: () => nav.go({ name: "likes" }),
    },
    {
      key: "dl",
      title: "На устройстве",
      sub: `${downloaded.length} скачано · ${files.data ? `${files.data.length} своих файлов` : "ищу файлы…"}`,
      icon: "download",
      cls: "lib-dl",
      tracks: [...downloaded, ...(files.data ?? [])],
      open: () => nav.go({ name: "downloads", tab: "all" }),
    },
    {
      key: "stats",
      title: "Статистика",
      sub: "Сколько слушали, топ исполнителей и треков",
      icon: "eq",
      cls: "lib-files",
      tracks: [],
      open: () => nav.go({ name: "stats" }),
    },
  ];

  return (
    <div className="page">
      <h1 className="page-title">Медиатека</h1>
      <div className="lib-cards">
        {cards.map((c) => (
          <div key={c.key} className={"lib-card " + c.cls} onClick={c.open} role="button">
            <span className="lib-ico">
              <Icon name={c.icon} size={24} filled={c.icon === "heart"} />
            </span>
            <b>{c.title}</b>
            <span className="lib-sub">{c.sub}</span>
            {c.key !== "stats" && <button
              className="lib-play"
              disabled={!c.tracks.length}
              onClick={(e) => {
                e.stopPropagation();
                playTracks(c.tracks);
              }}
              title="Слушать"
            >
              <Icon name="play" size={20} />
            </button>}
          </div>
        ))}
      </div>
      {repeat.length > 0 && (
        <section className="section">
          <div className="section-head">
            <h2>{REPEAT}</h2>
            <button className="link" onClick={() => nav.go({ name: "repeat" })}>
              Весь плейлист ›
            </button>
          </div>
          <TrackList tracks={repeat.slice(0, 5)} numbered />
        </section>
      )}
      <section className="section">
        <div className="section-head">
          <h2>Недавно слушали</h2>
          <button className="link" onClick={() => nav.go({ name: "history" })}>
            Вся история ›
          </button>
        </div>
        {hist == null ? <Loader /> : hist.length ? <TrackList tracks={hist} /> : <div className="empty">Здесь появятся треки, которые вы слушали</div>}
      </section>
    </div>
  );
}

/** Боковая панель: ваши плейлисты (Яндекс и VK). */
export function SidePlaylists({ yandexReady, mini }: { yandexReady: boolean; mini: boolean }) {
  const nav = useNav();
  const vk = useVk();
  const mine = useAsync(() => (yandexReady ? api.myPlaylists() : Promise.resolve([] as Playlist[])), [yandexReady]);
  const vkPl = useAsync(() => (vk.user ? api.vkPlaylists().then((r) => r.items) : Promise.resolve([] as VkPlaylist[])), [!!vk.user]);
  const sp = useSp();
  const my = useMyLists();
  const repeat = useRepeat();
  if (mini) return null;
  const route = nav.route;
  return (
    <div className="side-pl">
      <button className={"side-lbl link" + (route.name === "lists" ? " on" : "")} onClick={() => nav.go({ name: "lists" })} title="Все плейлисты">
        Плейлисты ›
      </button>
      <button className={"side-item" + (route.name === "likes" ? " on" : "")} onClick={() => nav.go({ name: "likes" })}>
        <span className="side-cov likes">
          <Icon name="heart" size={13} filled />
        </span>
        Мне нравится
      </button>
      {repeat.length > 0 && (
        <button className={"side-item" + (route.name === "repeat" ? " on" : "")} onClick={() => nav.go({ name: "repeat" })}>
          <span className="side-cov repeat">
            <Icon name="repeat" size={13} />
          </span>
          <span className="side-txt">{REPEAT}</span>
        </button>
      )}
      {my.map((l) => (
        <button key={l.id} className={"side-item" + (route.name === "myList" && route.id === l.id ? " on" : "")} onClick={() => nav.go({ name: "myList", id: l.id })} title={l.title}>
          <span className="side-cov">
            <Mosaic list={l} size={50} />
          </span>
          <span className="side-txt">{l.title}</span>
        </button>
      ))}
      {(mine.data ?? []).map((p) => (
        <button
          key={p.uid + ":" + p.kind}
          className={"side-item" + (route.name === "playlist" && route.kind === p.kind ? " on" : "")}
          onClick={() => nav.go({ name: "playlist", owner: p.uid, kind: p.kind })}
          title={p.title}
        >
          <SideCover src={playlistCover(p, 50)} />
          <span className="side-txt">{p.title}</span>
        </button>
      ))}
      {(vkPl.data ?? []).map((p) => (
        <button
          key={`${p.owner_id}_${p.id}`}
          className={"side-item" + (route.name === "vkPlaylist" && route.id === p.id ? " on" : "")}
          onClick={() => nav.go({ name: "vkPlaylist", ownerId: p.owner_id, id: p.id, accessKey: p.access_key, title: p.title, cover: vkPlaylistCover(p) })}
          title={p.title}
        >
          <SideCover src={vkPlaylistCover(p)} />
          <span className="side-txt">{p.title}</span>
          <span className="src-tag vk">VK</span>
        </button>
      ))}
      {(sp.lists ?? []).filter((p) => p.kind === "playlist").map((p) => (
        <button key={p.uri} className={"side-item" + (route.name === "spList" && route.uri === p.uri ? " on" : "")} onClick={() => nav.go({ name: "spList", uri: p.uri })} title={p.title}>
          <SideCover src={cover(p.cover)} />
          <span className="side-txt">{p.title}</span>
          <span className="src-tag sp">SP</span>
        </button>
      ))}
    </div>
  );
}

function SideCover({ src }: { src?: string }) {
  return <span className="side-cov">{src ? <img src={src} alt="" loading="lazy" /> : <Icon name="music" size={13} />}</span>;
}

