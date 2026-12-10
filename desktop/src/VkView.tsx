import { ReactNode, useEffect, useMemo, useState } from "react";
import { api, artistNames, errText, Track, VkItems, VkPlaylist, vkPlaylistCover, vkToTrack } from "./api";
import { SpotifyImportDialog, TransferDialog } from "./TransferDialog";
import { Async, Card, DownloadAll, ErrorBox, FilterInput, Icon, Loader, Section, TrackList, useAsync } from "./components";
import { useNav } from "./nav";
import { isVkWave, playTracks, startOwnWave, startVkWave, toggle, usePlayer } from "./player";
import { useVk, vkCheck, vkLoadMine } from "./vk";

type Tab = "mine" | "search" | "playlists" | "catalog";

/** Вход в VK внутри раздела: QR, номер или пароль — только на странице VK ID. */
/**
 * Вход в VK: QR-код сразу на экране — сканируете приложением VK на телефоне,
 * VK показывает «Запрос входа с нового устройства» и 6 цифр, их вводят здесь.
 * Запасной путь — страница VK ID в отдельном окне.
 */
function VkLogin() {
  const vk = useVk();
  const [err, setErr] = useState<string | null>(null);
  const [qr, setQr] = useState<{ authUrl: string; svg: string; login: string } | null>(null);
  const [status, setStatus] = useState("waiting");
  const [code, setCode] = useState("");
  const [checking, setChecking] = useState(false);

  const start = () => {
    setErr(null);
    setStatus("waiting");
    setCode("");
    api
      .vkQrStart()
      .then(setQr)
      .catch((e) => setErr(errText(e)));
  };
  useEffect(start, []);

  // Опрос статуса, пока ждём сканирования или кода.
  useEffect(() => {
    if (!qr) return;
    const t = window.setInterval(() => {
      if (checking) return;
      api
        .vkQrCheck(qr.login)
        .then((s) => {
          if (s.status === "done") return void vkCheck();
          if (s.status === "expired") return start();
          setStatus((cur) => (cur === "needCode" && s.status === "waiting" ? cur : s.status));
        })
        .catch(() => {});
    }, 2000);
    return () => window.clearInterval(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [qr, checking]);

  const submit = async () => {
    if (!qr) return;
    setChecking(true);
    setErr(null);
    try {
      const s = await api.vkQrCheck(qr.login, code);
      if (s.status === "done") await vkCheck();
      else if (s.status === "other") setErr(s.info ?? "VK не принял код");
      else setErr("VK не принял код — проверьте цифры");
    } catch (e) {
      setErr(errText(e));
    } finally {
      setChecking(false);
    }
  };

  return (
    <div className="service-login vk-login">
      <h2>VK Музыка</h2>
      <p className="muted">Войдите, чтобы слушать свои аудиозаписи, плейлисты, подборки и искать музыку.</p>
      <div className="vk-qr-row">
        <div className="vk-qr">{qr ? <span dangerouslySetInnerHTML={{ __html: qr.svg }} /> : <span className="spin" />}</div>
        <ol className="vk-steps">
          <li>Откройте приложение VK на телефоне и наведите камеру или сканер QR на код.</li>
          <li>VK покажет «Запрос входа с нового устройства» и 6 цифр.</li>
          <li>
            Введите их здесь:
            <div className="toolbar">
              <input
                className="filter vk-code"
                inputMode="numeric"
                placeholder="6 цифр из VK"
                value={code}
                onChange={(e) => setCode(e.target.value.replace(/\D/g, "").slice(0, 6))}
                onKeyDown={(e) => e.key === "Enter" && code.length === 6 && void submit()}
              />
              <button className="btn primary" disabled={code.length !== 6 || checking || !qr} onClick={() => void submit()}>
                {checking ? "Проверяю…" : "Войти"}
              </button>
            </div>
          </li>
        </ol>
      </div>
      {status === "scanned" && <p className="muted small">Код отсканирован — подтвердите вход в приложении VK.</p>}
      {(err || vk.error) && (
        <p className="error-text">
          {err || vk.error}{" "}
          <button className="link" onClick={start}>
            Новый код
          </button>
        </p>
      )}
      <p className="muted small">
        Не получается?{" "}
        <button className="link" onClick={() => api.vkOpenLogin().catch((e) => setErr(errText(e)))}>
          Войти через страницу VK
        </button>{" "}
        · пароль Sonora не видит, на компьютере хранится только токен доступа.
      </p>
    </div>
  );
}

export function VkGate({ children }: { children: ReactNode }) {
  const vk = useVk();
  if (vk.user === undefined) return <Loader />;
  if (!vk.user) return <VkLogin />;
  return <>{children}</>;
}

export function VkView({ tab = "mine" }: { tab?: Tab }) {
  // Вкладки раздела — в подвкладках над контентом, поиск — в шапке.
  return (
    <div className="page">
      <h1 className="page-title">VK Музыка</h1>
      <VkWaveCard />
      {tab === "mine" ? <Mine /> : tab === "search" ? <Search /> : tab === "playlists" ? <Playlists /> : <Catalog />}
    </div>
  );
}

type Sort = "added" | "artist" | "title" | "duration";

function Mine() {
  const vk = useVk();
  const [filter, setFilter] = useState("");
  const [transfer, setTransfer] = useState(false);
  const [sort, setSort] = useState<Sort>("added");
  const all = vk.mine;
  const shown = useMemo(() => {
    if (!all) return [];
    const q = filter.trim().toLowerCase();
    const list = q ? all.filter((t) => `${artistNames(t.artists)} ${t.title}`.toLowerCase().includes(q)) : [...all];
    const by = (f: (t: Track) => string | number) => list.sort((a, b) => (f(a) < f(b) ? -1 : f(a) > f(b) ? 1 : 0));
    if (sort === "artist") by((t) => artistNames(t.artists).toLowerCase());
    else if (sort === "title") by((t) => t.title.toLowerCase());
    else if (sort === "duration") by((t) => t.durationMs ?? 0);
    return list;
  }, [all, filter, sort]);

  if (vk.mineError && !all) return <ErrorBox text={vk.mineError} onRetry={() => void vkLoadMine()} />;
  if (!all) return <Loader />;
  return (
    <>
      <div className="wave-hero small">
        <div>
          <h2>Своя волна VK</h2>
          <p className="muted">По вашим {all.length} аудиозаписям — с учётом того, что вы слушаете чаще.</p>
        </div>
        <button className="btn primary big" disabled={!all.length} onClick={() => startOwnWave("Волна VK", all)}>
          <Icon name="wave" /> Слушать
        </button>
      </div>
      <div className="toolbar">
        <FilterInput placeholder="Фильтр по названию и исполнителю" value={filter} onChange={setFilter} />
        <select value={sort} onChange={(e) => setSort(e.target.value as Sort)}>
          <option value="added">Недавно добавленные</option>
          <option value="artist">По исполнителю</option>
          <option value="title">По названию</option>
          <option value="duration">По длительности</option>
        </select>
        <button className="btn" onClick={() => playTracks(shown, 0)} disabled={!shown.length}>
          <Icon name="play" size={18} /> Играть
        </button>
        <button className="btn" onClick={() => setTransfer(true)} disabled={!shown.length} title="Перенести все аудиозаписи в новый плейлист Яндекс Музыки">
          Перенести в Яндекс
        </button>
        <DownloadAll tracks={shown} />
      </div>
      {transfer && (
        <TransferDialog
          title="Мои аудиозаписи VK"
          target="Яндекс"
          run={() => api.transferVkToYandex(0, null, null, "Мои аудиозаписи VK")}
          onClose={() => setTransfer(false)}
        />
      )}
      <TrackList tracks={shown} showAlbum={false} />
    </>
  );
}

function Search() {
  const [text, setText] = useState("");
  const [query, setQuery] = useState("");
  useEffect(() => {
    const t = setTimeout(() => setQuery(text.trim()), 400);
    return () => clearTimeout(t);
  }, [text]);
  const res = useAsync(() => (query ? api.vkSearch(query).then((r) => r.items.map(vkToTrack)) : Promise.resolve(null)), [query]);
  return (
    <>
      <div className="search-bar">
        <Icon name="search" />
        <input autoFocus value={text} onChange={(e) => setText(e.target.value)} placeholder="Треки и исполнители в VK" />
        {text && (
          <button className="icon-btn" onClick={() => setText("")}>
            <Icon name="close" size={16} />
          </button>
        )}
      </div>
      {!query ? <div className="empty">Начните вводить запрос</div> : <Async state={res}>{(r) => r && <TrackList tracks={r} showAlbum={false} single />}</Async>}
    </>
  );
}

function Playlists() {
  const nav = useNav();
  const res = useAsync(() => api.vkPlaylists(), []);
  const [spotify, setSpotify] = useState(false);
  return (
    <>
      <div className="toolbar">
        <button className="btn" onClick={() => setSpotify(true)} title="Перенести публичный плейлист Spotify по ссылке">
          Импорт из Spotify
        </button>
      </div>
      {spotify && <SpotifyImportDialog defaultTarget="vk" onClose={() => setSpotify(false)} />}
      <PlaylistsGrid res={res} onOpen={(p) => nav.go({ name: "vkPlaylist", ownerId: p.owner_id, id: p.id, accessKey: p.access_key, title: p.title })} />
    </>
  );
}

function PlaylistsGrid({ res, onOpen }: { res: ReturnType<typeof useAsync<VkItems<VkPlaylist>>>; onOpen: (p: VkPlaylist) => void }) {
  return (
    <Async state={res}>
      {(r) =>
        r.items.length ? (
          <div className="grid">
            {r.items.map((p) => (
              <Card
                key={`${p.owner_id}_${p.id}`}
                image={vkPlaylistCover(p)}
                title={p.title}
                subtitle={`${p.count} треков`}
                onClick={() => onOpen(p)}
              />
            ))}
          </div>
        ) : (
          <div className="empty">Плейлистов пока нет</div>
        )
      }
    </Async>
  );
}

function Catalog() {
  const nav = useNav();
  const res = useAsync(() => api.vkCatalog(), []);
  return (
    <Async state={res}>
      {(blocks) =>
        blocks.length ? (
          <>
            {blocks.map((b, i) => {
              const tracks = b.audios.map(vkToTrack);
              return (
                <Section
                  key={i}
                  title={b.title}
                  action={
                    tracks.length ? (
                      <button className="btn" onClick={() => playTracks(tracks, 0)}>
                        <Icon name="play" size={18} /> Играть
                      </button>
                    ) : undefined
                  }
                >
                  {tracks.length > 0 && <TrackList tracks={tracks.slice(0, 10)} showAlbum={false} />}
                  {b.playlists.length > 0 && (
                    <div className="grid">
                      {b.playlists.map((p) => (
                        <Card
                          key={`${p.owner_id}_${p.id}`}
                          image={vkPlaylistCover(p)}
                          title={p.title}
                          subtitle={p.count ? `${p.count} треков` : undefined}
                          onClick={() =>
                            nav.go({ name: "vkPlaylist", ownerId: p.owner_id, id: p.id, accessKey: p.access_key, title: p.title })
                          }
                        />
                      ))}
                    </div>
                  )}
                </Section>
              );
            })}
          </>
        ) : (
          <div className="empty">VK не прислал подборок</div>
        )
      }
    </Async>
  );
}

export function VkPlaylistView({ ownerId, id, accessKey, title }: { ownerId: number; id: number; accessKey?: string | null; title: string }) {
  const res = useAsync(() => api.vkPlaylist(ownerId, id, accessKey).then((r) => r.items.map(vkToTrack)), [ownerId, id]);
  const [transfer, setTransfer] = useState(false);
  return (
    <div className="page">
      <h1 className="page-title">{title}</h1>
      <Async state={res}>
        {(tracks) => (
          <>
            <div className="toolbar">
              <button className="btn primary" onClick={() => playTracks(tracks, 0)} disabled={!tracks.length}>
                <Icon name="play" size={18} /> Слушать
              </button>
              <button className="btn" onClick={() => startOwnWave(`Волна: ${title}`, tracks)} disabled={!tracks.length}>
                <Icon name="wave" size={18} /> Своя волна
              </button>
              <button className="btn" onClick={() => setTransfer(true)} disabled={!tracks.length} title="Найти треки в Яндекс Музыке и сохранить в новый плейлист">
                Перенести в Яндекс
              </button>
              <DownloadAll tracks={tracks} />
            </div>
            {transfer && (
              <TransferDialog title={title} target="Яндекс" run={() => api.transferVkToYandex(ownerId, id, accessKey, title)} onClose={() => setTransfer(false)} />
            )}
            <TrackList tracks={tracks} showAlbum={false} />
          </>
        )}
      </Async>
    </div>
  );
}

/** Волна VK — рекомендации самого VK (VK Микс), отдельно от своей волны по моим трекам. */
function VkWaveCard() {
  const p = usePlayer();
  const on = isVkWave();
  return (
    <div className="wave-hero small">
      <div>
        <h2>Волна VK</h2>
        <p className="muted">Бесконечные рекомендации VK Микс — как в приложении VK Музыка.</p>
      </div>
      <button className="btn primary big" onClick={() => (on ? toggle() : void startVkWave())} disabled={p.loading && !on}>
        <Icon name={on && p.playing ? "pause" : "wave"} size={20} /> {on ? "Играет" : "Слушать"}
      </button>
    </div>
  );
}
