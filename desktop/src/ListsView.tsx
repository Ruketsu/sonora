import { ReactNode, useEffect, useState } from "react";
import { createPortal } from "react-dom";
import { api, cover, errText, fmtTime, isLocal, isSp, isVk, isYa, Playlist, playlistCover, ScPlaylist, Track, VkPlaylist, vkPlaylistCover } from "./api";
import { Chips, DownloadAll, FilterInput, Icon, Loader, MoreMenu, TrackList, useAsync } from "./components";
import { coverOf } from "./downloads";
import { createList, hasTrack, moveTrack, MyList, removeAt, removeList, renameList, sourcesOf, SRC_TAG, SrcKey, toggleInList, useMyLists } from "./mylists";
import { useNav } from "./nav";
import { startOwnWave } from "./player";
import { useSc } from "./sc";
import { LinkImportDialog } from "./TransferDialog";
import { Header, PlayAll } from "./views";
import { useSp } from "./sp";
import { useVk } from "./vk";
import { REPEAT, RepeatPic, useRepeat } from "./repeat";

export function SrcTag({ k }: { k: SrcKey }) {
  return (
    <span className={"src-tag " + k} title={SRC_TAG[k][1]}>
      {SRC_TAG[k][0]}
    </span>
  );
}

/** Обложка из первых четырёх разных треков. */
export function Mosaic({ list, size = 200 }: { list: MyList; size?: number }) {
  const pics = [...new Set(list.tracks.map((t) => coverOf(t, size)).filter(Boolean))].slice(0, 4);
  if (!pics.length) return <Icon name="music" size={size > 120 ? 56 : 18} />;
  if (pics.length < 4) return <img src={pics[0]} alt="" loading="lazy" />;
  return (
    <span className="mosaic">
      {pics.map((p) => (
        <img key={p} src={p} alt="" loading="lazy" />
      ))}
    </span>
  );
}

export const countText = (n: number) => `${n} ${n % 10 === 1 && n % 100 !== 11 ? "трек" : n % 10 >= 2 && n % 10 <= 4 && (n % 100 < 12 || n % 100 > 14) ? "трека" : "треков"}`;

/** Строка плейлиста — одна и та же на странице «Плейлисты» и в окне «Добавить». */
function Row({ pic, title, sub, right, onClick, off }: { pic: ReactNode; title: string; sub: string; right?: ReactNode; onClick?: () => void; off?: boolean }) {
  return (
    <button className={"pl-row" + (off ? " off" : "")} onClick={onClick} disabled={off}>
      <span className="pl-pic">{pic}</span>
      <span className="pl-txt">
        <b>{title}</b>
        <small>{sub}</small>
      </span>
      {right}
    </button>
  );
}
const Pic = ({ src }: { src?: string }) => (src ? <img src={src} alt="" loading="lazy" /> : <Icon name="music" size={18} />);

/** «+ Новый плейлист»: название вводится прямо в строке. */
function NewRow({ onCreate }: { onCreate: (title: string) => void }) {
  const [on, setOn] = useState(false);
  const [text, setText] = useState("");
  if (!on)
    return (
      <button className="pl-row pl-new" onClick={() => setOn(true)}>
        <span className="pl-pic">
          <Icon name="plus" size={18} />
        </span>
        <span className="pl-txt">
          <b>Новый плейлист</b>
        </span>
      </button>
    );
  const done = () => {
    if (text.trim()) onCreate(text);
    setOn(false);
    setText("");
  };
  return (
    <form
      className="pl-row pl-new"
      onSubmit={(e) => {
        e.preventDefault();
        done();
      }}
    >
      <FilterInput value={text} onChange={setText} placeholder="Название плейлиста" autoFocus />
      <button className="btn primary" type="submit" disabled={!text.trim()}>
        Создать
      </button>
    </form>
  );
}

type Src = "all" | "sonora" | "yandex" | "vk" | "sc" | "sp";

/** «Плейлисты»: свои из любых сервисов и ниже — плейлисты каждого сервиса. */
export function ListsView({ yandexReady }: { yandexReady: boolean }) {
  const nav = useNav();
  const vk = useVk();
  const sc = useSc();
  const my = useMyLists();
  const sp = useSp();
  const repeat = useRepeat();
  const [src, setSrc] = useState<Src>("all");
  const [imp, setImp] = useState(false);
  const none = Promise.resolve([] as never[]);
  const ya = useAsync<Playlist[]>(() => (yandexReady ? Promise.all([api.myPlaylists(), api.likedPlaylists().catch(() => [])]).then((x) => x.flat()) : none), [yandexReady]);
  const vkPl = useAsync<VkPlaylist[]>(() => (vk.user ? api.vkPlaylists().then((r) => r.items) : none), [!!vk.user]);
  const scPl = useAsync<ScPlaylist[]>(() => (sc.user ? api.scPlaylists(sc.user.id) : none), [sc.user?.id]);
  const chips: [Src, string][] = [["all", "Все"], ["sonora", "Sonora"]];
  if (yandexReady) chips.push(["yandex", "Яндекс"]);
  if (vk.user) chips.push(["vk", "VK"]);
  if (sc.user) chips.push(["sc", "SoundCloud"]);
  if (sp.user) chips.push(["sp", "Spotify"]);
  const on = (k: Src) => src === "all" || src === k;
  const part = (k: Src, title: string, s: { loading: boolean; error?: string | null }, n: number, rows: ReactNode) =>
    on(k) && (
      <section className="pl-sec">
        <h3>{title}</h3>
        {s.loading && !n ? <Loader /> : s.error ? <p className="muted small">{s.error}</p> : n ? rows : <p className="muted small">Здесь пока пусто</p>}
      </section>
    );

  return (
    <div className="page">
      <div className="page-head">
        <h1 className="page-title">Плейлисты</h1>
        <Chips items={chips} value={src} onPick={setSrc} />
      </div>
      {on("sonora") && (
        <section className="pl-sec">
          <h3>Sonora — треки из любого сервиса</h3>
          <NewRow onCreate={(t) => void createList(t).then((id) => nav.go({ name: "myList", id }))} />
          <Row pic={<Icon name="download" size={18} />} title="Импорт по ссылке" sub="плейлист или альбом из Spotify и Apple Music" onClick={() => setImp(true)} />
          {imp && <LinkImportDialog defaultTarget="sonora" yandex={yandexReady} onClose={() => setImp(false)} />}
          {repeat.length > 0 && <Row pic={<RepeatPic list={repeat} size={100} />} title={REPEAT} sub={`${countText(repeat.length)} · собирается сам`} onClick={() => nav.go({ name: "repeat" })} />}
          {my.map((l) => (
            <Row
              key={l.id}
              pic={<Mosaic list={l} size={100} />}
              title={l.title}
              sub={countText(l.tracks.length)}
              right={
                <span className="pl-tags">
                  {sourcesOf(l).map((k) => (
                    <SrcTag key={k} k={k} />
                  ))}
                </span>
              }
              onClick={() => nav.go({ name: "myList", id: l.id })}
            />
          ))}
        </section>
      )}
      {yandexReady &&
        part("yandex", "Яндекс Музыка", ya, (ya.data ?? []).length, (ya.data ?? []).map((p) => (
          <Row key={p.uid + ":" + p.kind} pic={<Pic src={playlistCover(p, 100)} />} title={p.title} sub={p.trackCount != null ? countText(p.trackCount) : ""} onClick={() => nav.go({ name: "playlist", owner: p.uid, kind: p.kind })} />
        )))}
      {vk.user &&
        part("vk", "VK Музыка", vkPl, (vkPl.data ?? []).length, (vkPl.data ?? []).map((p) => (
          <Row
            key={p.owner_id + "_" + p.id}
            pic={<Pic src={vkPlaylistCover(p)} />}
            title={p.title}
            sub={countText(p.count)}
            onClick={() => nav.go({ name: "vkPlaylist", ownerId: p.owner_id, id: p.id, accessKey: p.access_key, title: p.title, cover: vkPlaylistCover(p) })}
          />
        )))}
      {sc.user &&
        part("sc", "SoundCloud", scPl, (scPl.data ?? []).length, (scPl.data ?? []).map((p) => (
          <Row key={p.id} pic={<Pic src={cover(p.cover)} />} title={p.title} sub={countText(p.count)} onClick={() => nav.go({ name: "scPlaylist", id: p.id })} />
        )))}
      {sp.user &&
        part("sp", "Spotify", { loading: !sp.lists }, (sp.lists ?? []).length, (sp.lists ?? []).map((p) => (
          <Row key={p.uri} pic={<Pic src={cover(p.cover)} />} title={p.title} sub={`${p.kind === "album" ? "альбом · " : ""}${p.author}`} onClick={() => nav.go({ name: "spList", uri: p.uri })} />
        )))}
    </div>
  );
}

/** Одно окно «Добавить в плейлист» для трека из любого места. */
export function AddDialog({ track, onClose }: { track: Track; onClose: () => void }) {
  const my = useMyLists();
  const own = isYa(track);
  const [ya, setYa] = useState<Playlist[] | null>(null);
  const [state, setState] = useState<Record<string, string>>({});
  useEffect(() => {
    api.myPlaylists().then(setYa).catch(() => setYa([]));
    const k = (e: KeyboardEvent) => e.key === "Escape" && onClose();
    window.addEventListener("keydown", k);
    return () => window.removeEventListener("keydown", k);
  }, []);
  const addYa = (p: Playlist) => {
    setState((s) => ({ ...s, [p.kind]: "…" }));
    api
      .playlistAddTrack(p.kind, track)
      .then(() => setState((s) => ({ ...s, [p.kind]: "ok" })))
      .catch((e) => setState((s) => ({ ...s, [p.kind]: errText(e) })));
  };
  return createPortal(
    <div className="modal-bg" onClick={onClose}>
      <div className="modal add-modal" onClick={(e) => e.stopPropagation()}>
        <h2>Добавить «{track.title}»</h2>
        <NewRow onCreate={(t) => void createList(t, [track])} />
        {my.length > 0 && <h4>Sonora — можно из любого сервиса</h4>}
        {my.map((l) => {
          const has = hasTrack(l, track);
          return (
            <Row
              key={l.id}
              pic={<Mosaic list={l} size={100} />}
              title={l.title}
              sub={has ? "уже внутри — нажмите, чтобы убрать" : countText(l.tracks.length)}
              right={<span className={"pl-mark" + (has ? " on" : "")}><Icon name={has ? "check" : "plus"} size={16} /></span>}
              onClick={() => void toggleInList(l.id, track)}
            />
          );
        })}
        {!!ya?.length && <h4>Яндекс — только его треки</h4>}
        {(ya ?? []).map((p) => {
          const st = state[p.kind];
          return (
            <Row
              key={p.kind}
              off={!own || st === "ok" || st === "…"}
              pic={<Pic src={playlistCover(p, 100)} />}
              title={p.title}
              sub={!own ? (isLocal(track) ? "это свой файл" : `этот трек из ${isVk(track) ? "VK" : isSp(track) ? "Spotify" : "SoundCloud"}`) : st === "ok" ? "добавлено" : st && st !== "…" ? st : countText(p.trackCount ?? 0)}
              right={own ? <span className={"pl-mark" + (st === "ok" ? " on" : "")}><Icon name={st === "ok" ? "check" : "plus"} size={16} /></span> : undefined}
              onClick={() => addYa(p)}
            />
          );
        })}
        <div className="toolbar" style={{ justifyContent: "flex-end", marginBottom: 0 }}>
          <button className="btn primary" onClick={onClose}>
            Готово
          </button>
        </div>
      </div>
    </div>,
    document.body,
  );
}

/** Страница плейлиста Sonora. */
export function MyListView({ id }: { id: string }) {
  const nav = useNav();
  const l = useMyLists().find((x) => x.id === id);
  const [name, setName] = useState<string | null>(null);
  if (!l) return <div className="page"><div className="empty">Такого плейлиста нет</div></div>;
  const src = sourcesOf(l).map((k) => SRC_TAG[k][1]).join(", ");
  return (
    <div className="page">
      {name !== null && (
        <div className="modal-bg" onClick={() => setName(null)}>
          <form
            className="modal add-modal"
            onClick={(e) => e.stopPropagation()}
            onSubmit={(e) => {
              e.preventDefault();
              void renameList(id, name);
              setName(null);
            }}
          >
            <h2>Название плейлиста</h2>
            <FilterInput value={name} onChange={setName} placeholder="Название" autoFocus />
            <div className="toolbar" style={{ justifyContent: "flex-end", marginBottom: 0 }}>
              <button className="btn primary" type="submit" disabled={!name.trim()}>
                Сохранить
              </button>
            </div>
          </form>
        </div>
      )}
      <Header
        image={l.tracks[0] && coverOf(l.tracks[0], 400)}
        art={<Mosaic list={l} />}
        type="Плейлист Sonora"
        title={l.title}
        sub={
          <>
            {countText(l.tracks.length)} · {fmtTime(l.tracks.reduce((s, t) => s + (t.durationMs ?? 0), 0) / 1000)}
            {src && <p className="desc">{src}</p>}
          </>
        }
        actions={
          <>
            <PlayAll tracks={l.tracks} />
            <button className="round-act" disabled={!l.tracks.length} onClick={() => void startOwnWave("Волна: " + l.title, l.tracks)} title="Своя волна по плейлисту">
              <Icon name="wave" size={18} />
            </button>
            <DownloadAll tracks={l.tracks} />
            <MoreMenu
              items={[
                { label: "Переименовать", onClick: () => setName(l.title) },
                {
                  label: "Удалить плейлист",
                  danger: true,
                  onClick: () => {
                    if (!confirm(`Удалить плейлист «${l.title}»? Сами треки останутся.`)) return;
                    void removeList(id);
                    nav.go({ name: "lists" });
                  },
                },
              ]}
            />
          </>
        }
      />
      {l.tracks.length ? (
        <TrackList tracks={l.tracks} tagged onRemove={(i) => void removeAt(id, i)} onMove={(a, b) => void moveTrack(id, a, b)} />
      ) : (
        <div className="empty">Добавляйте треки через меню «⋮» — из Яндекса, VK, SoundCloud и своих файлов.</div>
      )}
    </div>
  );
}
