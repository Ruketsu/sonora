import { ReactNode, useEffect, useMemo, useState } from "react";
import { Album, api, Artist, artistCover, artistNames, cover, localToTrack, Playlist, playlistCover, Track, vkPlaylistCover, VkPlaylist } from "./api";
import { Card, Icon, Loader, TrackList, useAsync } from "./components";
import { getDownloadedList, useDownloads } from "./downloads";
import { useNav } from "./nav";
import { playTracks } from "./player";
import { useVk } from "./vk";
import { ChartPreview } from "./views";

type Src = "all" | "yandex" | "vk";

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
  const vkReady = !!vk.user;
  const [src, setSrc] = useState<Src>(() => (localStorage.getItem("coll_src") as Src) || "all");
  const pick = (s: Src) => {
    setSrc(s);
    localStorage.setItem("coll_src", s);
  };
  const ya = yandexReady && src !== "vk";
  const vkOn = vkReady && src !== "yandex";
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
            ] as const
          ).map(([k, label]) => (
            <button key={k} className={"chip" + (src === k ? " on" : "")} onClick={() => pick(k)}>
              {label}
            </button>
          ))}
        </div>
      </div>

      {!yandexReady && !vkReady && <div className="empty">Подключите Яндекс Музыку или VK в настройках — здесь появятся плейлисты, альбомы и исполнители.</div>}
      {loading && !yaLists.length && !(vkPl.data ?? []).length && <Loader />}

      {(yaLists.length > 0 || (vkOn && (vkPl.data ?? []).length > 0)) && (
        <Shelf title="Плейлисты" more="Все" onMore={() => (src === "vk" ? nav.go({ name: "vk", tab: "playlists" }) : nav.go({ name: "collection", tab: "playlists" }))}>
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
                onClick={() => nav.go({ name: "vkPlaylist", ownerId: p.owner_id, id: p.id, accessKey: p.access_key, title: p.title })}
              />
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

      {vkOn && (
        <Shelf title="VK Музыка">
          <button className="hub-link" onClick={() => nav.go({ name: "vk", tab: "mine" })}>
            <Icon name="music" size={22} /> Мои аудиозаписи
          </button>
          <button className="hub-link" onClick={() => nav.go({ name: "vk", tab: "catalog" })}>
            <Icon name="wave" size={22} /> Подборки VK
          </button>
          <button className="hub-link" onClick={() => nav.go({ name: "vk", tab: "search" })}>
            <Icon name="search" size={22} /> Поиск в VK
          </button>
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

/** «Медиатека»: три большие карточки (лайки, скачанное, свои файлы) и недавно прослушанное. */
export function LibraryView({ yandexReady }: { yandexReady: boolean }) {
  const nav = useNav();
  const vk = useVk();
  const dl = useDownloads();
  const likes = useAsync(() => (yandexReady ? api.likedTracks() : Promise.resolve([] as Track[])), [yandexReady]);
  const files = useAsync(() => api.localScan().then((l) => l.map(localToTrack)), []);
  const liked = useMemo(() => {
    const ya = likes.data ?? [];
    const seen = new Set(ya.map((t) => t.id));
    return [...ya, ...(vk.mine ?? []).filter((t) => !seen.has(t.id))];
  }, [likes.data, vk.mine]);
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
      sub: likes.loading && yandexReady ? "загружаю…" : `${liked.length} треков · ${[yandexReady && "Яндекс", vk.user && "VK"].filter(Boolean).join(", ") || "нет сервисов"}`,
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
      <section className="section">
        <div className="section-head">
          <h2>Недавно слушали</h2>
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
  if (mini) return null;
  const route = nav.route;
  return (
    <div className="side-pl">
      <div className="side-lbl">Плейлисты</div>
      <button className={"side-item" + (route.name === "likes" ? " on" : "")} onClick={() => nav.go({ name: "likes" })}>
        <span className="side-cov likes">
          <Icon name="heart" size={13} filled />
        </span>
        Мне нравится
      </button>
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
          onClick={() => nav.go({ name: "vkPlaylist", ownerId: p.owner_id, id: p.id, accessKey: p.access_key, title: p.title })}
          title={p.title}
        >
          <SideCover src={vkPlaylistCover(p)} />
          <span className="side-txt">{p.title}</span>
          <span className="src-tag vk">VK</span>
        </button>
      ))}
    </div>
  );
}

function SideCover({ src }: { src?: string }) {
  return <span className="side-cov">{src ? <img src={src} alt="" loading="lazy" /> : <Icon name="music" size={13} />}</span>;
}

