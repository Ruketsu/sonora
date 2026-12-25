import { countText } from "./ListsView";
import { ReactNode, useEffect, useState } from "react";
import { api, errText, fmtTime, VkItems, VkPlaylist, vkPlaylistCover, vkToTrack } from "./api";
import { LinkImportDialog, TransferDialog } from "./TransferDialog";
import { Async, Card, Chips, DownloadAll, Icon, Loader, MoreMenu, Section, TrackList, useAsync } from "./components";
import { useNav } from "./nav";
import { isVkWave, playTracks, startOwnWave, startVkWave, toggle, usePlayer } from "./player";
import { useVk, vkCheck, vkLoadMine, vkLogout } from "./vk";
import { Header, PlayAll } from "./views";
import { ServiceTracks } from "./ServiceTracks";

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

const TABS = [
  ["mine", "Мои аудио"],
  ["playlists", "Плейлисты"],
  ["catalog", "Подборки"],
  ["search", "Поиск"],
] as const;

export function VkView({ tab = "mine" }: { tab?: Tab }) {
  const nav = useNav();
  const [imp, setImp] = useState(false);
  return (
    <div className="page">
      <div className="page-head">
        <h1 className="page-title">VK Музыка</h1>
        <div className="head-side">
          <Chips items={TABS} value={tab} onPick={(k) => nav.go({ name: "vk", tab: k })} />
          <MoreMenu
            items={[
              { label: "Импорт по ссылке", onClick: () => setImp(true) },
              { label: "Обновить список", onClick: () => void vkLoadMine() },
              { label: "Выйти из VK", onClick: () => confirm("Выйти из VK? Скачанные треки останутся.") && vkLogout(), danger: true },
            ]}
          />
        </div>
      </div>
      {imp && <LinkImportDialog defaultTarget="vk" onClose={() => setImp(false)} />}
      {tab === "mine" ? <Mine /> : tab === "search" ? <Search /> : tab === "playlists" ? <Playlists /> : <Catalog />}
    </div>
  );
}

function Mine() {
  const vk = useVk();
  const [transfer, setTransfer] = useState(false);
  return (
    <>
      <ServiceTracks
        all={vk.mine}
        error={vk.mineError}
        onRetry={() => void vkLoadMine()}
        waveTitle="Своя волна VK"
        hint="Это и есть ваши лайки VK: сердечко у трека VK добавляет его сюда. В «Мне нравится» они собраны вместе с другими сервисами."
        more={vk.mine?.length ? [{ label: "Перенести в Яндекс", onClick: () => setTransfer(true) }] : []}
        empty="Здесь пока пусто"
      />
      {transfer && (
        <TransferDialog
          title="Мои аудиозаписи VK"
          target="Яндекс"
          run={() => api.transferVkToYandex(0, null, null, "Мои аудиозаписи VK")}
          onClose={() => setTransfer(false)}
        />
      )}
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
  return <PlaylistsGrid res={res} onOpen={(p) => nav.go({ name: "vkPlaylist", ownerId: p.owner_id, id: p.id, accessKey: p.access_key, title: p.title, cover: vkPlaylistCover(p) })} />;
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
                subtitle={`${countText(p.count)}`}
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
            <VkWaveCard />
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
                          subtitle={p.count ? `${countText(p.count)}` : undefined}
                          onClick={() =>
                            nav.go({ name: "vkPlaylist", ownerId: p.owner_id, id: p.id, accessKey: p.access_key, title: p.title, cover: vkPlaylistCover(p) })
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

export function VkPlaylistView({ ownerId, id, accessKey, title, cover }: { ownerId: number; id: number; accessKey?: string | null; title: string; cover?: string }) {
  const res = useAsync(() => api.vkPlaylist(ownerId, id, accessKey).then((r) => r.items.map(vkToTrack)), [ownerId, id]);
  const [transfer, setTransfer] = useState(false);
  const tracks = res.data ?? [];
  return (
    <div className="page">
      <Header
        image={cover ?? tracks.find((t) => t.coverUri)?.coverUri ?? undefined}
        type="Плейлист VK"
        title={title}
        sub={res.data ? `${countText(tracks.length)} · ${fmtTime(tracks.reduce((s, t) => s + (t.durationMs ?? 0), 0) / 1000)}` : undefined}
        actions={
          <>
            <PlayAll tracks={tracks} />
            <DownloadAll tracks={tracks} />
            <MoreMenu
              items={
                tracks.length
                  ? [
                      { label: "Своя волна по плейлисту", onClick: () => void startOwnWave(`Волна: ${title}`, tracks) },
                      { label: "Перенести в Яндекс", onClick: () => setTransfer(true) },
                    ]
                  : []
              }
            />
          </>
        }
      />
      {transfer && <TransferDialog title={title} target="Яндекс" run={() => api.transferVkToYandex(ownerId, id, accessKey, title)} onClose={() => setTransfer(false)} />}
      <Async state={res}>{(l) => <TrackList tracks={l} showAlbum={false} />}</Async>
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
