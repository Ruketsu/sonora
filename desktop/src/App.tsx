import { useCallback, useEffect, useMemo, useState } from "react";
import { listen } from "@tauri-apps/api/event";
import { AccountStatus, api, errText, Playlist, playlistCover } from "./api";
import { Icon, Loader } from "./components";
import { Nav, NavContext, Route } from "./nav";
import { loadDownloads } from "./downloads";
import { LocalView } from "./LocalView";
import { loadLikes, stop } from "./player";
import { LyricsPanel, Panel, PlayerBar, QueuePanel } from "./PlayerBar";
import {
  AlbumView,
  ArtistView,
  ChartView,
  CollectionView,
  HomeView,
  PlaylistView,
  SearchView,
} from "./views";

void loadDownloads();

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

export default function App() {
  const [account, setAccount] = useState<AccountStatus | null | undefined>(undefined);
  const [bootError, setBootError] = useState<string | null>(null);

  const boot = useCallback(() => {
    setBootError(null);
    api
      .account()
      .then((a) => {
        setAccount(a);
        if (a) void loadLikes();
      })
      .catch((e) => setBootError(errText(e)));
  }, []);

  useEffect(boot, [boot]);

  // Токен из окна входа Яндекса.
  useEffect(() => {
    const un = listen<string>("auth-token", async (e) => {
      try {
        const a = await api.loginWithToken(e.payload);
        setAccount(a);
        void loadLikes();
      } catch (err) {
        setBootError(errText(err));
      }
    });
    return () => {
      void un.then((f) => f());
    };
  }, []);

  if (bootError && account === undefined)
    return (
      <div className="center-screen">
        <p>{bootError}</p>
        <button className="btn primary" onClick={boot}>
          Повторить
        </button>
      </div>
    );
  if (account === undefined)
    return (
      <div className="center-screen">
        <Loader />
      </div>
    );
  if (!account) return <Login onLogin={(a) => (setAccount(a), void loadLikes())} error={bootError} />;
  return (
    <Shell
      account={account}
      onLogout={() => {
        stop();
        void api.logout().then(() => setAccount(null));
      }}
    />
  );
}

function Login({ onLogin, error }: { onLogin: (a: AccountStatus) => void; error: string | null }) {
  const [manual, setManual] = useState(false);
  const [token, setToken] = useState("");
  const [err, setErr] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const submit = async () => {
    setBusy(true);
    setErr(null);
    try {
      onLogin(await api.loginWithToken(token));
    } catch (e) {
      setErr(errText(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="center-screen login">
      <div className="logo">
        <Icon name="wave" size={56} />
      </div>
      <h1>Sonora</h1>
      <p className="muted">Сторонний клиент Яндекс Музыки. Для полных треков нужна подписка Плюс.</p>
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
      {(err || error) && <p className="error-text">{err || error}</p>}
      <p className="muted small">
        Пароль вводится только на странице Яндекса. Приложение хранит лишь токен доступа на этом компьютере.
      </p>
    </div>
  );
}

function Shell({ account, onLogout }: { account: AccountStatus; onLogout: () => void }) {
  const online = useOnline();
  const [stack, setStack] = useState<Route[]>(() => [navigator.onLine ? { name: "home" } : { name: "downloads" }]);
  const [panel, setPanel] = useState<Panel>(null);
  const [lists, setLists] = useState<Playlist[]>([]);
  const route = stack[stack.length - 1];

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
    api.myPlaylists().then(setLists).catch(() => {});
  }, [route.name]);

  // Кнопка «назад» на мыши.
  useEffect(() => {
    const h = (e: MouseEvent) => e.button === 3 && nav.back();
    window.addEventListener("mouseup", h);
    return () => window.removeEventListener("mouseup", h);
  }, [nav]);

  const name = account.account.displayName || account.account.login || "Аккаунт";
  const hasPlus = account.plus?.hasPlus;

  return (
    <NavContext.Provider value={nav}>
      <div className={"shell" + (panel ? " with-panel" : "")}>
        <aside className="sidebar">
          <div className="brand">
            <Icon name="wave" size={26} /> Sonora
          </div>
          <NavItem icon="home" label="Главная" active={route.name === "home"} onClick={() => nav.go({ name: "home" })} />
          <NavItem
            icon="search"
            label="Поиск"
            active={route.name === "search"}
            onClick={() => nav.go({ name: "search" })}
          />
          <NavItem
            icon="library"
            label="Коллекция"
            active={route.name === "collection"}
            onClick={() => nav.go({ name: "collection", tab: "tracks" })}
          />
          <NavItem
            icon="download"
            label="Локально"
            active={route.name === "downloads"}
            onClick={() => nav.go({ name: "downloads" })}
          />
          <div className="side-title">Мои плейлисты</div>
          <div className="side-lists">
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
          </div>
          <div className="account">
            <div>
              <div className="acc-name">{name}</div>
              <div className={"acc-plus" + (hasPlus ? " on" : "")}>{hasPlus ? "Плюс активен" : "Без Плюса — 30 сек"}</div>
            </div>
            <button className="link" onClick={onLogout}>
              Выйти
            </button>
          </div>
        </aside>

        <main className="content">
          {!online && (
            <div className="offline-banner">
              <Icon name="offline" size={16} /> Нет интернета — доступны скачанные треки.{" "}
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
          <RouteView route={route} uid={account.account.uid} />
        </main>

        {panel && <aside className="right">{panel === "lyrics" ? <LyricsPanel /> : <QueuePanel />}</aside>}

        <PlayerBar panel={panel} setPanel={setPanel} />
      </div>
    </NavContext.Provider>
  );
}

function NavItem({
  icon,
  label,
  active,
  onClick,
}: {
  icon: string;
  label: string;
  active: boolean;
  onClick: () => void;
}) {
  return (
    <button className={"nav-item" + (active ? " on" : "")} onClick={onClick}>
      <Icon name={icon} /> {label}
    </button>
  );
}

function RouteView({ route, uid }: { route: Route; uid: string }) {
  switch (route.name) {
    case "home":
      return <HomeView />;
    case "search":
      return <SearchView q={route.q} />;
    case "collection":
      return <CollectionView tab={route.tab} />;
    case "chart":
      return <ChartView />;
    case "downloads":
      return <LocalView />;
    case "playlist":
      return <PlaylistView key={route.owner + route.kind} owner={route.owner} kind={route.kind} myUid={uid} />;
    case "album":
      return <AlbumView key={route.id} id={route.id} />;
    case "artist":
      return <ArtistView key={route.id} id={route.id} />;
  }
}
