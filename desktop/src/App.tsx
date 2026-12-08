import { ReactNode, useCallback, useEffect, useMemo, useState } from "react";
import { listen } from "@tauri-apps/api/event";
import { AccountStatus, api, errText, Playlist, playlistCover } from "./api";
import { Icon, Loader } from "./components";
import { Nav, NavContext, Route } from "./nav";
import { loadDownloads } from "./downloads";
import { Cat } from "./Cat";
import { Garland, Snow } from "./Festive";
import { UpdateToast } from "./UpdateToast";
import { LikesView } from "./LikesView";
import { SettingsView } from "./SettingsView";
import { LocalView } from "./LocalView";
import { VkGate, VkPlaylistView, VkView } from "./VkView";
import { useVk, vkCheck, vkLogout } from "./vk";
import { loadLikes, stop } from "./player";
import { Karaoke, LyricsPanel, Panel, PlayerBar, QueuePanel } from "./PlayerBar";
import { AlbumView, ArtistView, ChartView, CollectionView, HomeView, PlaylistView, SearchView } from "./views";

void loadDownloads();
void vkCheck();

function useOnline() {
  const [online, setOnline] = useState(navigator.onLine);
  useEffect(() => {
    const on = () => setOnline(true);
    const off = () => setOnline(false);
    window.addEventListener("online", on);
    window.addEventListener("offline", off);
    return () => {
      window.removeEventListener("online", on);
      window.removeEventListener("offline", off);
    };
  }, []);
  return online;
}

/** undefined — ещё проверяем, null — не вошли в Яндекс. */
type Account = AccountStatus | null | undefined;

/**
 * Приложение открывается сразу, без экрана входа: «Локально» работает без аккаунтов,
 * а вход в сервис предлагается только внутри его разделов.
 */
export default function App() {
  const [account, setAccount] = useState<Account>(undefined);
  const [authError, setAuthError] = useState<string | null>(null);

  const check = useCallback(() => {
    setAuthError(null);
    api
      .account()
      .then((a) => {
        setAccount(a);
        if (a) void loadLikes();
      })
      .catch((e) => {
        // Нет сети и нет сохранённого аккаунта — разделы Яндекса покажут ошибку с повтором.
        setAuthError(errText(e));
        setAccount(null);
      });
  }, []);

  useEffect(check, [check]);

  // Лайки с других устройств: обновляем при возвращении в окно и раз в 2 минуты.
  useEffect(() => {
    if (!account) return;
    const refresh = () => void loadLikes();
    window.addEventListener("focus", refresh);
    const t = setInterval(refresh, 120_000);
    return () => {
      window.removeEventListener("focus", refresh);
      clearInterval(t);
    };
  }, [account]);

  const onLogin = useCallback((a: AccountStatus) => {
    setAuthError(null);
    setAccount(a);
    void loadLikes();
  }, []);

  // Токен из окна входа Яндекса.
  useEffect(() => {
    const un = listen<string>("auth-token", async (e) => {
      try {
        onLogin(await api.loginWithToken(e.payload));
      } catch (err) {
        setAuthError(errText(err));
      }
    });
    return () => {
      void un.then((f) => f());
    };
  }, [onLogin]);

  const yandex: YandexAuth = {
    account,
    error: authError,
    onLogin,
    retry: check,
    onLogout: () => {
      stop();
      void api.logout().then(() => setAccount(null));
    },
  };

  return <Shell yandex={yandex} />;
}

interface YandexAuth {
  account: Account;
  error: string | null;
  onLogin: (a: AccountStatus) => void;
  retry: () => void;
  onLogout: () => void;
}

/** Вход в Яндекс внутри его разделов (не на весь экран). */
function YandexLogin({ auth }: { auth: YandexAuth }) {
  const [manual, setManual] = useState(false);
  const [token, setToken] = useState("");
  const [err, setErr] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const submit = async () => {
    setBusy(true);
    setErr(null);
    try {
      auth.onLogin(await api.loginWithToken(token));
    } catch (e) {
      setErr(errText(e));
    } finally {
      setBusy(false);
    }
  };

  const error = err || auth.error;
  return (
    <div className="service-login">
      <div className="logo">
        <Icon name="wave" size={44} />
      </div>
      <h2>Яндекс Музыка</h2>
      <p className="muted">
        Войдите, чтобы слушать Мою волну, коллекцию, плейлисты и поиск. Для полных треков нужна подписка Плюс.
      </p>
      <button className="btn primary big" onClick={() => api.openLoginWindow().catch((e) => setErr(errText(e)))}>
        Войти через Яндекс
      </button>
      <button className="link" onClick={() => setManual(!manual)}>
        У меня есть токен
      </button>
      {manual && (
        <div className="token-row">
          <input
            placeholder="OAuth-токен или ссылка с #access_token="
            value={token}
            onChange={(e) => setToken(e.target.value)}
            onKeyDown={(e) => e.key === "Enter" && submit()}
          />
          <button className="btn" disabled={!token || busy} onClick={submit}>
            Войти
          </button>
        </div>
      )}
      {error && (
        <p className="error-text">
          {error}{" "}
          <button className="link" onClick={auth.retry}>
            Повторить
          </button>
        </p>
      )}
      <p className="muted small">
        Пароль вводится только на странице Яндекса. Приложение хранит лишь токен доступа на этом компьютере.
      </p>
    </div>
  );
}

/** Показывает раздел Яндекса только после входа. */
function YandexGate({ auth, children }: { auth: YandexAuth; children: ReactNode }) {
  if (auth.account === undefined) return <Loader />;
  if (!auth.account) return <YandexLogin auth={auth} />;
  return <>{children}</>;
}

function Shell({ yandex }: { yandex: YandexAuth }) {
  const online = useOnline();
  const [stack, setStack] = useState<Route[]>(() => [navigator.onLine ? { name: "home" } : { name: "downloads" }]);
  const [panel, setPanel] = useState<Panel>(null);
  const [lists, setLists] = useState<Playlist[]>([]);
  const route = stack[stack.length - 1];
  const account = yandex.account;

  const nav: Nav = useMemo(
    () => ({
      route,
      canBack: stack.length > 1,
      go: (r) => {
        setStack((s) => (JSON.stringify(s[s.length - 1]) === JSON.stringify(r) ? s : [...s.slice(-30), r]));
        document.querySelector(".content")?.scrollTo(0, 0);
      },
      back: () => setStack((s) => (s.length > 1 ? s.slice(0, -1) : s)),
    }),
    [route, stack.length],
  );

  useEffect(() => {
    if (!account) return setLists([]);
    api.myPlaylists().then(setLists).catch(() => {});
  }, [route.name, account]);

  // Кнопка «назад» на мыши.
  useEffect(() => {
    const h = (e: MouseEvent) => e.button === 3 && nav.back();
    window.addEventListener("mouseup", h);
    return () => window.removeEventListener("mouseup", h);
  }, [nav]);

  // Раскрытый раздел меню следует за текущей страницей; повторное нажатие — сворачивает.
  const section = sectionOf(route);
  const [open, setOpen] = useState<SectionId | null>(section);
  useEffect(() => setOpen(sectionOf(route)), [route]);
  const toggle = (id: SectionId, home: Route) => {
    if (open === id && section === id) setOpen(null);
    else {
      setOpen(id);
      if (section !== id) nav.go(home);
    }
  };

  const name = account ? account.account.displayName || account.account.login || "Аккаунт" : null;
  const hasPlus = account?.plus?.hasPlus;

  return (
    <NavContext.Provider value={nav}>
      <div className={"shell" + (panel && panel !== "karaoke" ? " with-panel" : "")}>
        <aside className="sidebar">
          <Garland />
          <div className="brand">
            <Icon name="wave" size={26} /> Sonora
          </div>

          <div className="side-scroll">
            <SectionHead
              icon="heart"
              label="Мне нравится"
              active={section === "likes"}
              onClick={() => toggle("likes", { name: "likes" })}
            />

            <SectionHead
              icon="wave"
              label="Яндекс Музыка"
              active={section === "yandex"}
              expandable
              open={open === "yandex"}
              onClick={() => toggle("yandex", { name: "home" })}
            />
            <Sub open={open === "yandex"}>
              <NavItem icon="home" label="Главная" active={route.name === "home"} onClick={() => nav.go({ name: "home" })} />
              <NavItem icon="search" label="Поиск" active={route.name === "search"} onClick={() => nav.go({ name: "search" })} />
              <NavItem
                icon="heart"
                label="Мне нравится"
                active={route.name === "collection" && (route.tab ?? "tracks") === "tracks"}
                onClick={() => nav.go({ name: "collection", tab: "tracks" })}
              />
              <NavItem
                icon="library"
                label="Коллекция"
                active={route.name === "collection" && route.tab !== undefined && route.tab !== "tracks"}
                onClick={() => nav.go({ name: "collection", tab: "playlists" })}
              />
              {lists.map((p) => (
                <button
                  key={p.kind}
                  className={
                    "side-list" +
                    (route.name === "playlist" && route.kind === p.kind && route.owner === p.uid ? " on" : "")
                  }
                  onClick={() => nav.go({ name: "playlist", owner: p.uid, kind: p.kind })}
                >
                  {playlistCover(p, 50) ? <img src={playlistCover(p, 50)} alt="" /> : <span className="ph" />}
                  <span>{p.title}</span>
                </button>
              ))}
            </Sub>

            <SectionHead
              icon="music"
              label="VK Музыка"
              active={section === "vk"}
              expandable
              open={open === "vk"}
              onClick={() => toggle("vk", { name: "vk", tab: "mine" })}
            />
            <Sub open={open === "vk"}>
              {(
                [
                  ["mine", "Мои треки", "library"],
                  ["search", "Поиск", "search"],
                  ["playlists", "Плейлисты", "music"],
                  ["catalog", "Подборки", "home"],
                ] as const
              ).map(([tab, label, icon]) => (
                <NavItem
                  key={tab}
                  icon={icon}
                  label={label}
                  active={route.name === "vk" && (route.tab ?? "mine") === tab}
                  onClick={() => nav.go({ name: "vk", tab })}
                />
              ))}
            </Sub>

            <SectionHead
              icon="download"
              label="Локально"
              active={section === "local"}
              expandable
              open={open === "local"}
              onClick={() => toggle("local", { name: "downloads", tab: "all" })}
            />
            <Sub open={open === "local"}>
              {(
                [
                  ["all", "Все", "library"],
                  ["downloaded", "Скачанные", "download"],
                  ["files", "Мои файлы", "folder"],
                ] as const
              ).map(([tab, label, icon]) => (
                <NavItem
                  key={tab}
                  icon={icon}
                  label={label}
                  active={route.name === "downloads" && (route.tab ?? "all") === tab}
                  onClick={() => nav.go({ name: "downloads", tab })}
                />
              ))}
            </Sub>
          </div>

          <button className={"nav-item settings-link" + (route.name === "settings" ? " on" : "")} onClick={() => nav.go({ name: "settings" })}>
            <Icon name="settings" /> Настройки
          </button>
          <Accounts
            yandexName={name}
            hasPlus={!!hasPlus}
            yandexChecking={account === undefined}
            onYandexLogout={yandex.onLogout}
            onConnect={() => nav.go({ name: account ? "vk" : "home" })}
          />
        </aside>

        <main className="content">
          {!online && (
            <div className="offline-banner">
              <Icon name="offline" size={16} /> Нет интернета — доступны скачанные и свои треки.{" "}
              {route.name !== "downloads" && (
                <button className="link" onClick={() => nav.go({ name: "downloads" })}>
                  Открыть «Локально»
                </button>
              )}
            </div>
          )}
          {nav.canBack && (
            <button className="back-btn" onClick={nav.back} title="Назад">
              <Icon name="back" />
            </button>
          )}
          {route.name === "downloads" ? (
            <LocalView tab={route.tab} />
          ) : route.name === "likes" ? (
            <LikesView yandexReady={!!account} />
          ) : route.name === "settings" ? (
            <SettingsView />
          ) : route.name === "vk" ? (
            <VkGate>
              <VkView tab={route.tab} />
            </VkGate>
          ) : route.name === "vkPlaylist" ? (
            <VkGate>
              <VkPlaylistView key={route.ownerId + "_" + route.id} {...route} />
            </VkGate>
          ) : (
            <YandexGate auth={yandex}>
              <YandexRoute route={route} uid={account?.account.uid ?? ""} />
            </YandexGate>
          )}
        </main>

        {panel === "karaoke" ? (
          <Karaoke onClose={() => setPanel(null)} />
        ) : (
          panel && <aside className="right">{panel === "lyrics" ? <LyricsPanel onFull={() => setPanel("karaoke")} /> : <QueuePanel />}</aside>
        )}

        <PlayerBar panel={panel} setPanel={setPanel} />
        <Snow />
        <UpdateToast />
      </div>
    </NavContext.Provider>
  );
}

type SectionId = "likes" | "yandex" | "vk" | "local";

function sectionOf(r: Route): SectionId | null {
  if (r.name === "settings") return null;
  if (r.name === "likes") return "likes";
  if (r.name === "downloads") return "local";
  if (r.name === "vk" || r.name === "vkPlaylist") return "vk";
  return "yandex";
}

function SectionHead({
  icon,
  label,
  active,
  expandable,
  open,
  onClick,
}: {
  icon: string;
  label: string;
  active: boolean;
  expandable?: boolean;
  open?: boolean;
  onClick: () => void;
}) {
  return (
    <button className={"section-head" + (active ? " on" : "")} onClick={onClick}>
      <Icon name={icon} /> <span className="grow">{label}</span>
      {expandable && <span className={"chev" + (open ? " open" : "")}>›</span>}
    </button>
  );
}

/** Выезжающий список пунктов раздела. */
function Sub({ open, children }: { open: boolean; children: ReactNode }) {
  return (
    <div className={"sub" + (open ? " open" : "")}>
      <div>{children}</div>
    </div>
  );
}

function NavItem({ icon, label, active, onClick }: { icon: string; label: string; active: boolean; onClick: () => void }) {
  return (
    <button className={"nav-item" + (active ? " on" : "")} onClick={onClick}>
      <Icon name={icon} /> {label}
    </button>
  );
}

function YandexRoute({ route, uid }: { route: Route; uid: string }) {
  switch (route.name) {
    case "home":
      return <HomeView />;
    case "search":
      return <SearchView q={route.q} />;
    case "collection":
      return <CollectionView tab={route.tab} />;
    case "chart":
      return <ChartView />;
    case "playlist":
      return <PlaylistView key={route.owner + route.kind} owner={route.owner} kind={route.kind} myUid={uid} />;
    case "album":
      return <AlbumView key={route.id} id={route.id} />;
    case "artist":
      return <ArtistView key={route.id} id={route.id} />;
    default:
      return null;
  }
}

/** Блок внизу меню: котик и все подключённые сервисы, у каждого — свой «Выйти». */
function Accounts({
  yandexName,
  hasPlus,
  yandexChecking,
  onYandexLogout,
  onConnect,
}: {
  yandexName: string | null;
  hasPlus: boolean;
  yandexChecking: boolean;
  onYandexLogout: () => void;
  onConnect: () => void;
}) {
  const vk = useVk();
  const vkName = vk.user ? `${vk.user.first_name} ${vk.user.last_name}`.trim() : null;
  const none = !yandexName && !vkName && !yandexChecking && vk.user !== undefined;
  return (
    <div className="account">
      <span className="cat-login small">
        <Cat size={44} pick />
      </span>
      <div className="acc-list">
        {yandexName && (
          <div className="acc-row">
            <div className="grow">
              <div className="acc-name">{yandexName}</div>
              <div className={"acc-plus" + (hasPlus ? " on" : "")}>Яндекс · {hasPlus ? "Плюс активен" : "без Плюса — 30 сек"}</div>
            </div>
            <button className="link" onClick={onYandexLogout} title="Выйти из Яндекса">
              Выйти
            </button>
          </div>
        )}
        {vkName && (
          <div className="acc-row">
            <div className="grow">
              <div className="acc-name">{vkName}</div>
              <div className="acc-plus on">VK Музыка</div>
            </div>
            <button className="link" onClick={vkLogout} title="Выйти из VK">
              Выйти
            </button>
          </div>
        )}
        {none && (
          <button className="link small" onClick={onConnect}>
            Подключить музыку
          </button>
        )}
        {(yandexChecking || vk.user === undefined) && !yandexName && !vkName && <div className="muted small">Проверяю вход…</div>}
      </div>
    </div>
  );
}
