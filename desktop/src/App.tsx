import { ReactNode, useCallback, useEffect, useMemo, useState } from "react";
import "./discord";
import "./remote";
import { listen } from "@tauri-apps/api/event";
import { AccountStatus, api, errText } from "./api";
import { Icon, Loader } from "./components";
import { Nav, NavContext, Route, useNav } from "./nav";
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
import { Karaoke, NowPlaying, NpTab, PlayerBar } from "./PlayerBar";
import { GlobalSearchBox, GlobalSearchView } from "./GlobalSearch";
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


  // Кнопка «назад» на мыши.
  useEffect(() => {
    const h = (e: MouseEvent) => e.button === 3 && nav.back();
    window.addEventListener("mouseup", h);
    return () => window.removeEventListener("mouseup", h);
  }, [nav]);

  const section = sectionOf(route);
  const name = account ? account.account.displayName || account.account.login || "Аккаунт" : null;
  const hasPlus = account?.plus?.hasPlus;
  // «Сейчас играет» справа: открывается нажатием на трек в плеере.
  const [npOpen, setNpOpen] = useState(false);
  const [npTab, setNpTab] = useState<NpTab>("queue");
  const [karaoke, setKaraoke] = useState(false);
  const [accOpen, setAccOpen] = useState(false);

  const SECTIONS: { id: SectionId; label: string; home: Route }[] = [
    { id: "likes", label: "Нравится", home: { name: "likes" } },
    { id: "yandex", label: "Яндекс", home: { name: "home" } },
    { id: "vk", label: "VK", home: { name: "vk", tab: "mine" } },
    { id: "local", label: "Локально", home: { name: "downloads", tab: "all" } },
  ];

  return (
    <NavContext.Provider value={nav}>
      <div className={"shell2" + (npOpen ? " with-np" : "")}>
        <header className="topbar">
          <Garland />
          <span className="top-pet">
            <Cat size={34} pick />
          </span>
          <nav className="top-tabs">
            {SECTIONS.map((x) => (
              <button key={x.id} className={"top-tab" + (section === x.id ? " on" : "")} onClick={() => nav.go(x.home)}>
                {x.label}
              </button>
            ))}
          </nav>
          <GlobalSearchBox />
          <button className={"icon-btn" + (route.name === "settings" ? " on" : "")} onClick={() => nav.go({ name: "settings" })} title="Настройки">
            <Icon name="settings" />
          </button>
          <div className="acc-menu">
            <button className="icon-btn" onClick={() => setAccOpen(!accOpen)} title="Аккаунты">
              <Icon name="user" />
            </button>
            {accOpen && (
              <div className="acc-pop" onMouseLeave={() => setAccOpen(false)}>
                <Accounts
                  yandexName={name}
                  hasPlus={!!hasPlus}
                  yandexChecking={account === undefined}
                  onYandexLogout={yandex.onLogout}
                  onConnect={() => {
                    setAccOpen(false);
                    nav.go({ name: account ? "vk" : "home" });
                  }}
                />
              </div>
            )}
          </div>
        </header>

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
          <SubTabs route={route} />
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
            <SettingsView yandex={{ name, plus: !!hasPlus, checking: account === undefined, onLogout: yandex.onLogout }} />
          ) : route.name === "find" ? (
            <GlobalSearchView key={route.q} q={route.q} yandexReady={!!account} />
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

        {npOpen && (
          <aside className="np-panel">
            <NowPlaying tab={npTab} setTab={setNpTab} onClose={() => setNpOpen(false)} onKaraoke={() => setKaraoke(true)} />
          </aside>
        )}

        <PlayerBar compact={npOpen} onTrack={() => setNpOpen(!npOpen)} onKaraoke={() => setKaraoke(true)} />
        {karaoke && <Karaoke onClose={() => setKaraoke(false)} />}
        <Snow />
        <UpdateToast />
      </div>
    </NavContext.Provider>
  );
}

/** Подразделы текущего раздела — тонкие вкладки над контентом. */
function SubTabs({ route }: { route: Route }) {
  const nav = useNav();
  const sec = sectionOf(route);
  const items: [string, boolean, Route][] =
    sec === "yandex"
      ? [
          ["Главная", route.name === "home", { name: "home" }],
          ["Нравится", route.name === "collection" && (route.tab ?? "tracks") === "tracks", { name: "collection", tab: "tracks" }],
          ["Коллекция", route.name === "collection" && !!route.tab && route.tab !== "tracks", { name: "collection", tab: "playlists" }],
          ["Чарт", route.name === "chart", { name: "chart" }],
        ]
      : sec === "vk"
        ? [
            ["Мои треки", route.name === "vk" && (route.tab ?? "mine") === "mine", { name: "vk", tab: "mine" }],
            ["Плейлисты", route.name === "vk" && route.tab === "playlists", { name: "vk", tab: "playlists" }],
            ["Подборки", route.name === "vk" && route.tab === "catalog", { name: "vk", tab: "catalog" }],
          ]
        : [];
  if (!items.length) return null;
  return (
    <div className="subtabs">
      {items.map(([label, on, r]) => (
        <button key={label} className={on ? "on" : ""} onClick={() => nav.go(r)}>
          {label}
        </button>
      ))}
    </div>
  );
}

type SectionId = "likes" | "yandex" | "vk" | "local";

function sectionOf(r: Route): SectionId | null {
  if (r.name === "settings" || r.name === "find") return null;
  if (r.name === "likes") return "likes";
  if (r.name === "downloads") return "local";
  if (r.name === "vk" || r.name === "vkPlaylist") return "vk";
  return "yandex";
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
