import { countText } from "./ListsView";
import { useEffect, useState } from "react";
import { scSetProxy, useScProxy } from "./scNet";
import { cover, api, errText, fmtTime, ScPlaylist } from "./api";
import { Async, Card, Chips, Icon, MoreMenu, TrackList, useAsync } from "./components";
import { useNav } from "./nav";
import { playTracks, startOwnWave } from "./player";
import { scConnect, scDisconnect, scRefresh, useSc } from "./sc";
import { ServiceTracks } from "./ServiceTracks";
import { Header, PlayAll } from "./views";

type Tab = "likes" | "playlists" | "search";
const TABS = [
  ["likes", "Лайки"],
  ["playlists", "Плейлисты"],
  ["search", "Поиск"],
] as const;

export function ScView({ tab = "likes" }: { tab?: Tab }) {
  const nav = useNav();
  const sc = useSc();
  const [link, setLink] = useState(false);
  return (
    <div className="page">
      <div className="page-head">
        <h1 className="page-title">SoundCloud</h1>
        <div className="head-side">
          <Chips items={TABS} value={tab} onPick={(k) => nav.go({ name: "sc", tab: k })} />
          <MoreMenu
            items={[
              { label: sc.user ? "Сменить профиль" : "Подключить профиль", onClick: () => setLink(true) },
              ...(sc.user
                ? [
                    { label: "Обновить", onClick: () => void scRefresh() },
                    { label: "Отключить профиль", onClick: scDisconnect, danger: true },
                  ]
                : []),
            ]}
          />
        </div>
      </div>
      {tab === "search" ? (
        <Search />
      ) : tab === "playlists" ? (
        sc.user ? <Playlists userId={sc.user.id} /> : <Connect onClick={() => setLink(true)} />
      ) : !sc.user && !sc.mine.length ? (
        <Connect onClick={() => setLink(true)} />
      ) : (
        <ServiceTracks
          all={!sc.mine.length && sc.loading ? null : sc.mine}
          error={sc.error}
          onRetry={() => void scRefresh()}
          waveTitle="Волна SoundCloud"
          hint={
            <>
              {sc.user ? `Лайки профиля «${sc.user.name}» и то, что вы отметили в Sonora.` : "Треки, которые вы отметили сердечком в Sonora."}
              {sc.error && ` Не удалось обновить: ${sc.error}`}
            </>
          }
          empty="Отмечайте треки сердечком — они появятся здесь"
          canSave={false}
        />
      )}
      {link && <ScLinkDialog onClose={() => setLink(false)} />}
    </div>
  );
}

function Connect({ onClick }: { onClick: () => void }) {
  return (
    <div className="service-login">
      <h2>Подключите профиль</h2>
      <p className="muted">
        Пароль не нужен: вставьте ссылку на профиль, и здесь появятся его лайки и плейлисты. Профиль должен быть открытым. Искать музыку можно и без него.
      </p>
      <button className="btn primary" onClick={onClick}>
        Вставить ссылку
      </button>
    </div>
  );
}

/** Ссылка на профиль подключает его, ссылка на плейлист или трек — открывает. */
export function ScLinkDialog({ onClose }: { onClose: () => void }) {
  const nav = useNav();
  const [link, setLink] = useState("");
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const submit = async () => {
    setBusy(true);
    setErr(null);
    try {
      const r = await api.scResolve(link);
      if (r.user) scConnect(r.user);
      else if (r.playlist) nav.go({ name: "scPlaylist", id: r.playlist.id });
      else if (r.track) playTracks([r.track]);
      onClose();
    } catch (e) {
      setErr(errText(e));
      setBusy(false);
    }
  };
  return (
    <div className="modal-bg" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <h2>SoundCloud</h2>
        <p className="muted">Ссылка на профиль или его имя. Подойдёт и ссылка на плейлист или трек.</p>
        <input
          className="filter"
          style={{ width: "100%" }}
          autoFocus
          placeholder="soundcloud.com/имя"
          value={link}
          onChange={(e) => setLink(e.target.value)}
          onKeyDown={(e) => e.key === "Enter" && link.trim() && !busy && void submit()}
        />
        {err && <p className="error-text">{err}</p>}
        <div className="toolbar" style={{ justifyContent: "flex-end" }}>
          <button className="btn" onClick={onClose}>
            Отмена
          </button>
          <button className="btn primary" disabled={!link.trim() || busy} onClick={() => void submit()}>
            {busy ? "Проверяю…" : "Открыть"}
          </button>
        </div>
      </div>
    </div>
  );
}

/** Свой прокси только для SoundCloud. */
export function ScProxyDialog({ onClose }: { onClose: () => void }) {
  const now = useScProxy();
  const [text, setText] = useState("");
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const save = async (v: string) => {
    setBusy(true);
    setErr(null);
    try {
      await scSetProxy(v);
      onClose();
    } catch (e) {
      setErr(errText(e));
      setBusy(false);
    }
  };
  return (
    <div className="modal-bg" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <h2>Прокси для SoundCloud</h2>
        <p className="muted">HTTP или SOCKS5. Через него пойдёт только SoundCloud, Яндекс и VK останутся напрямую. Адрес и пароль хранятся только на этом компьютере.</p>
        {now && <p>Сейчас: {now}</p>}
        <input
          className="filter"
          style={{ width: "100%" }}
          autoFocus
          spellCheck={false}
          placeholder="адрес:порт или логин:пароль@адрес:порт"
          value={text}
          onChange={(e) => setText(e.target.value)}
          onKeyDown={(e) => e.key === "Enter" && text.trim() && !busy && void save(text)}
        />
        {err && <p className="error-text">{err}</p>}
        <div className="toolbar" style={{ justifyContent: "flex-end" }}>
          {now && (
            <button className="btn" disabled={busy} onClick={() => void save("")}>
              Выключить
            </button>
          )}
          <button className="btn" onClick={onClose}>
            Отмена
          </button>
          <button className="btn primary" disabled={!text.trim() || busy} onClick={() => void save(text)}>
            {busy ? "Проверяю…" : "Проверить и включить"}
          </button>
        </div>
      </div>
    </div>
  );
}

function Grid({ lists }: { lists: ScPlaylist[] }) {
  const nav = useNav();
  return (
    <div className="grid">
      {lists.map((p) => (
        <Card key={p.id} image={cover(p.cover)} title={p.title} subtitle={`${p.author} · ${p.count}`} onClick={() => nav.go({ name: "scPlaylist", id: p.id })} />
      ))}
    </div>
  );
}

function Playlists({ userId }: { userId: number }) {
  const res = useAsync(() => api.scPlaylists(userId), [userId]);
  return <Async state={res}>{(l) => (l.length ? <Grid lists={l} /> : <div className="empty">В профиле нет открытых плейлистов</div>)}</Async>;
}

function Search() {
  const [text, setText] = useState("");
  const [query, setQuery] = useState("");
  useEffect(() => {
    const t = setTimeout(() => setQuery(text.trim()), 400);
    return () => clearTimeout(t);
  }, [text]);
  const res = useAsync(() => (query ? api.scSearch(query) : Promise.resolve([])), [query]);
  const lists = useAsync(() => (query ? api.scSearchPlaylists(query) : Promise.resolve([])), [query]);
  return (
    <>
      <div className="search-bar">
        <Icon name="search" />
        <input autoFocus value={text} onChange={(e) => setText(e.target.value)} placeholder="Треки и плейлисты в SoundCloud" />
        {text && (
          <button className="icon-btn" onClick={() => setText("")}>
            <Icon name="close" size={16} />
          </button>
        )}
      </div>
      {!query ? (
        <div className="empty">Начните вводить запрос. Часть треков SoundCloud отдаёт отрывком — они помечены «30 с».</div>
      ) : (
        <>
          <Async state={res}>{(l) => (l.length ? <TrackList tracks={l} showAlbum={false} single /> : <div className="empty">Ничего не нашлось</div>)}</Async>
          {(lists.data ?? []).length > 0 && (
            <>
              <h2>Плейлисты</h2>
              <Grid lists={lists.data!} />
            </>
          )}
        </>
      )}
    </>
  );
}

export function ScPlaylistView({ id }: { id: number }) {
  const res = useAsync(() => api.scPlaylist(id), [id]);
  const p = res.data;
  const tracks = p?.tracks ?? [];
  return (
    <div className="page">
      <Header
        image={cover(p?.cover)}
        type="Плейлист SoundCloud"
        title={p?.title ?? "Загружаю…"}
        sub={p ? `${p.author} · ${countText(tracks.length)} · ${fmtTime(tracks.reduce((s, t) => s + (t.durationMs ?? 0), 0) / 1000)}` : undefined}
        actions={
          <>
            <PlayAll tracks={tracks} />
            <MoreMenu items={tracks.length ? [{ label: "Своя волна по плейлисту", onClick: () => void startOwnWave(`Волна: ${p!.title}`, tracks) }] : []} />
          </>
        }
      />
      <Async state={res}>{() => <TrackList tracks={tracks} showAlbum={false} />}</Async>
    </div>
  );
}
