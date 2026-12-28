import { ReactNode, useCallback, useEffect, useMemo, useState } from "react";
import { StatsPage } from "./LikesView";
import { ScPlaylistView, ScView } from "./ScView";
import { scInit } from "./sc";
import { spInit } from "./sp";
import { SpListView, SpView } from "./SpView";
import { useScProxy } from "./scNet";
import { HistoryView } from "./HistoryView";
import "./discord";
import "./remote";
import { listen } from "@tauri-apps/api/event";
import { AccountStatus, api, errText } from "./api";
import { Icon, Loader } from "./components";
import { Nav, NavContext, Route } from "./nav";
import { loadDownloads } from "./downloads";
import { Cat, HatToast } from "./Cat";
import { ListsView, MyListView } from "./ListsView";
import { ThemePage } from "./ThemePage";
import { UpdateToast } from "./UpdateToast";
import { SaveToast } from "./SaveToast";
import { RepeatView } from "./repeat";
import { LikesView } from "./LikesView";
import { SettingsView } from "./SettingsView";
import { SettingsHome } from "./SettingsHome";
import { LocalView } from "./LocalView";
import { VkGate, VkPlaylistView, VkView } from "./VkView";
import { vkCheck } from "./vk";
import { loadLikes, setEmptyPlay, stop, setSubSource } from "./player";
import { Karaoke, NowPlaying, NpTab, PlayerBar } from "./PlayerBar";
import { GlobalSearchBox, GlobalSearchView } from "./GlobalSearch";
import { homePlay, StationsPage, WaveHome } from "./Home";
import { CollectionHub, LibraryView, SidePlaylists } from "./Hub";
import { AlbumView, ArtistView, ChartView, CollectionView, PlaylistView, SearchView } from "./views";

void loadDownloads();
void scInit();
void spInit();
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
  useScProxy(); // смена прокси меняет адреса обложек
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
  useEffect(() => setSubSource("yandex", !!account?.plus?.hasPlus), [account]);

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
  const [stack, setStack] = useState<Route[]>(() => [navigator.onLine ? { name: "home" } : { name: "library" }]);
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

  // «Играть» без очереди и без Яндекса — волна из источников, выбранных на главной.
  useEffect(() => {
    setEmptyPlay(
      account
        ? null
        : () => {
            if (homePlay.run) return homePlay.run();
            homePlay.want = true;
            nav.go({ name: "home" });
          },
    );
  }, [account, nav]);

  // Кнопка «назад» на мыши.
  useEffect(() => {
    const h = (e: MouseEvent) => e.button === 3 && nav.back();
    window.addEventListener("mouseup", h);
    return () => window.removeEventListener("mouseup", h);
  }, [nav]);

  // Ctrl+F — поиск.
  useEffect(() => {
    const h = (e: KeyboardEvent) => {
      if (e.ctrlKey && e.code === "KeyF") {
        e.preventDefault();
        nav.go({ name: "find", q: "" });
      }
    };
    window.addEventListener("keydown", h);
    return () => window.removeEventListener("keydown", h);
  }, [nav]);

  const section = sectionOf(route);
  const name = account ? account.account.displayName || account.account.login || "Аккаунт" : null;
  const hasPlus = account?.plus?.hasPlus;
  // «Сейчас играет» справа: выезжает по нажатию на трек в плеере.
  const [npOpen, setNpOpen] = useState(false);
  const [npTab, setNpTab] = useState<NpTab>("queue");
  const [karaoke, setKaraoke] = useState(false);
  const [mini, setMiniState] = useState(() => localStorage.getItem("side_mini") === "1");
  const setMini = (v: boolean) => {
    setMiniState(v);
    try {
      localStorage.setItem("side_mini", v ? "1" : "0");
    } catch {
      /* не запомним */
    }
  };
  const openEq = () => nav.go({ name: "settings", sec: "sound" });

  const SECTIONS: { id: SectionId; label: string; icon: string; home: Route }[] = [
    { id: "home", label: "Главная", icon: "radio", home: { name: "home" } },
    { id: "collection", label: "Коллекция", icon: "grid", home: { name: "collection" } },
    { id: "library", label: "Медиатека", icon: "library", home: { name: "library" } },
  ];

  return (
    <NavContext.Provider value={nav}>
      <div className={"shell3" + (npOpen ? " with-np" : "") + (mini ? " side-mini" : "")}>
        <aside className="side">
          {mini ? (
            <span className="side-pet">
              <Cat size={34} pick live />
            </span>
          ) : (
            <div className="side-top">
              <button className={"side-ib" + (route.name === "settings" ? " on" : "")} onClick={() => nav.go({ name: "settings" })} title="Настройки">
                <Icon name="settings" size={18} />
              </button>
              <span className="side-pet">
                <Cat size={34} pick live />
              </span>
              <button className={"side-ib" + (route.name === "find" ? " on" : "")} onClick={() => nav.go({ name: "find", q: "" })} title="Поиск (Ctrl+F)">
                <Icon name="search" size={18} />
              </button>
            </div>
          )}
          <nav className="side-nav">
            {SECTIONS.map((x) => (
              <button key={x.id} className={"side-item big" + (section === x.id ? " on" : "")} onClick={() => nav.go(x.home)} title={x.label}>
                <Icon name={x.icon} size={18} />
                {!mini && <span>{x.label}</span>}
              </button>
            ))}
          </nav>
          <SidePlaylists yandexReady={!!account} mini={mini} />
          <div className="side-bottom">
            {mini && (
              <>
                <button className={"side-ib" + (route.name === "find" ? " on" : "")} onClick={() => nav.go({ name: "find", q: "" })} title="Поиск (Ctrl+F)">
                  <Icon name="search" size={18} />
                </button>
                <button className={"side-ib" + (route.name === "settings" ? " on" : "")} onClick={() => nav.go({ name: "settings" })} title="Настройки">
                  <Icon name="settings" size={18} />
                </button>
              </>
            )}
            <button className="side-collapse" onClick={() => setMini(!mini)} title={mini ? "Развернуть панель" : "Свернуть панель"}>
              <Icon name={mini ? "chevron" : "chevronLeft"} size={16} />
              {!mini && <span>Свернуть панель</span>}
            </button>
          </div>
        </aside>

        <main className="content">
          {!online && (
            <div className="offline-banner">
              <Icon name="offline" size={16} /> Нет интернета — доступны скачанные и свои треки.{" "}
              {route.name !== "library" && (
                <button className="link" onClick={() => nav.go({ name: "library" })}>
                  Открыть «Медиатеку»
                </button>
              )}
            </div>
          )}
          {nav.canBack && route.name !== "home" && (
            <button className="back-btn" onClick={nav.back} title="Назад">
              <Icon name="back" />
            </button>
          )}
          {route.name === "home" ? (
            <WaveHome yandexReady={!!account} />
          ) : route.name === "stations" ? (
            <YandexGate auth={yandex}>
              <StationsPage />
            </YandexGate>
          ) : route.name === "collection" && !route.tab ? (
            <CollectionHub yandexReady={!!account} />
          ) : route.name === "lists" ? (
            <ListsView yandexReady={!!account} />
          ) : route.name === "repeat" ? (
            <RepeatView />
          ) : route.name === "myList" ? (
            <MyListView key={route.id} id={route.id} />
          ) : route.name === "library" ? (
            <LibraryView yandexReady={!!account} />
          ) : route.name === "stats" ? (
            <StatsPage yandexReady={!!account} />
          ) : route.name === "history" ? (
            <HistoryView />
          ) : route.name === "downloads" ? (
            <LocalView tab={route.tab} />
          ) : route.name === "likes" ? (
            <LikesView yandexReady={!!account} />
          ) : route.name === "settings" ? (
            route.sec === "look" ? (
              <ThemePage />
            ) : route.sec ? (
              <SettingsView key={route.sec} start={route.sec} yandex={{ name, plus: !!hasPlus, checking: account === undefined, onLogout: yandex.onLogout }} />
            ) : (
              <SettingsHome yandex={{ name, plus: !!hasPlus, checking: account === undefined, onLogout: yandex.onLogout }} />
            )
          ) : route.name === "find" ? (
            <SearchPage q={route.q} yandexReady={!!account} />
          ) : route.name === "vk" ? (
            <VkGate>
              <VkView tab={route.tab} />
            </VkGate>
          ) : route.name === "vkPlaylist" ? (
            <VkGate>
              <VkPlaylistView key={route.ownerId + "_" + route.id} {...route} />
            </VkGate>
          ) : route.name === "sc" ? (
            <ScView tab={route.tab} />
          ) : route.name === "scPlaylist" ? (
            <ScPlaylistView key={route.id} id={route.id} />
          ) : route.name === "sp" ? (
            <SpView tab={route.tab} />
          ) : route.name === "spList" ? (
            <SpListView key={route.uri} uri={route.uri} />
          ) : (
            <YandexGate auth={yandex}>
              <YandexRoute route={route} uid={account?.account.uid ?? ""} />
            </YandexGate>
          )}
        </main>

        {npOpen && (
          <aside className="np-panel">
            <NowPlaying tab={npTab} setTab={setNpTab} onClose={() => setNpOpen(false)} onKaraoke={() => setKaraoke(true)} onEq={openEq} />
          </aside>
        )}

        {!npOpen && <PlayerBar onTrack={() => setNpOpen(true)} onKaraoke={() => setKaraoke(true)} onQueue={() => { setNpTab("queue"); setNpOpen(true); }} onEq={openEq} />}
        {karaoke && <Karaoke onClose={() => setKaraoke(false)} />}
        <UpdateToast />
        <HatToast />
        <SaveToast />
      </div>
    </NavContext.Provider>
  );
}

/** Поиск по всем сервисам: поле сверху, результаты ниже. */
function SearchPage({ q, yandexReady }: { q: string; yandexReady: boolean }) {
  return (
    <div className="search-page">
      <div className="search-top">
        <GlobalSearchBox autoFocus />
      </div>
      {q.trim() ? (
        <GlobalSearchView key={q} q={q} yandexReady={yandexReady} />
      ) : (
        <div className="page">
          <div className="empty">Ищите треки, исполнителей и альбомы сразу во всех подключённых сервисах и своих файлах.</div>
        </div>
      )}
    </div>
  );
}

type SectionId = "home" | "collection" | "library";

function sectionOf(r: Route): SectionId | null {
  if (r.name === "settings" || r.name === "find") return null;
  if (r.name === "home" || r.name === "stations") return "home";
  if (r.name === "library" || r.name === "likes" || r.name === "downloads" || r.name === "stats" || r.name === "history") return "library";
  return "collection";
}

function YandexRoute({ route, uid }: { route: Route; uid: string }) {
  switch (route.name) {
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

