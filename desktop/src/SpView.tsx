import { countText } from "./ListsView";
import { ReactNode, useEffect, useState } from "react";
import { cover, fmtTime, SpFound, SpFull, SpList } from "./api";
import { Async, Card, Chips, Icon, Loader, MoreMenu, TrackList, useAsync } from "./components";
import { useNav } from "./nav";
import { startOwnWave } from "./player";
import { ServiceTracks } from "./ServiceTracks";
import { spCall, spLogin, spLogout, spRefresh, spRetry, setSpOwn, spShow, useSp } from "./sp";
import { Header, PlayAll } from "./views";

type Tab = "likes" | "playlists" | "search";
const TABS = [
  ["likes", "Любимые"],
  ["playlists", "Плейлисты и альбомы"],
  ["search", "Поиск"],
] as const;

export function SpView({ tab = "likes" }: { tab?: Tab }) {
  const nav = useNav();
  const sp = useSp();
  if (!sp.user) return <SpLogin />;
  return (
    <div className="page">
      <div className="page-head">
        <h1 className="page-title">Spotify</h1>
        <div className="head-side">
          <Chips items={TABS} value={tab} onPick={(k) => nav.go({ name: "sp", tab: k })} />
          <MoreMenu
            items={[
              { label: "Обновить", onClick: () => void spRefresh() },
              { label: "Показать окно Spotify", onClick: spShow },
              { label: "Выйти из Spotify", onClick: () => void spLogout(), danger: true },
            ]}
          />
        </div>
      </div>
      <SpBeta />
      <SpStatus />
      {tab === "search" ? (
        <Search />
      ) : tab === "playlists" ? (
        sp.lists ? sp.lists.length ? <Grid lists={sp.lists} /> : <div className="empty">В библиотеке пока нет плейлистов и альбомов</div> : <Loader />
      ) : (
        <ServiceTracks
          all={sp.mine}
          error={sp.mineError ?? sp.error}
          onRetry={() => void spRefresh()}
          waveTitle="Волна Spotify"
          hint="Ваши «Любимые треки». Сердечко в Sonora ставит и снимает лайк в самом Spotify."
          empty="Отмечайте треки сердечком — они появятся здесь и в Spotify"
          canSave={false}
        />
      )}
    </div>
  );
}

/** Предупреждение: Spotify ещё тестируется. */
function SpBeta() {
  return (
    <div className="sp-beta" role="note">
      <span className="sign">!</span>
      <div>
        <b>Spotify ещё тестируется</b>
        Возможны ошибки: трек может не включиться или лайк — не сохраниться.
      </div>
    </div>
  );
}

/** Полоска под заголовком: кто вошёл и откуда идёт звук. */
export function SpStatus() {
  const sp = useSp();
  if (!sp.user) return null;
  const { name, avatar, premium, sound } = sp.user;
  return (
    <div className="sp-bar">
      {avatar ? <img src={avatar} alt="" /> : <span className="acc-badge sp">SP</span>}
      <div className="grow">
        <b>
          {name} <span className={"sp-plan" + (premium ? " on" : "")}>{premium ? "Premium" : "Бесплатный"}</span>
        </b>
        <small className="muted">
          {sp.error ? (
            <>
              {sp.error}{" "}
              <button className="link" onClick={() => void (/войдите/.test(sp.error!) ? spLogin() : spRetry())}>
                {/войдите/.test(sp.error) ? "Войти" : "Повторить"}
              </button>
            </>
          ) : sp.starting ? (
            "Подключаюсь…"
          ) : !sound ? (
            "Защищённый звук здесь не поддерживается — треки ищутся в других сервисах"
          ) : !sp.own ? (
            "Треки ищутся в Яндексе, VK и SoundCloud"
          ) : premium ? (
            "Звук идёт из Spotify. Эквалайзер на него не действует"
          ) : (
            "Звук идёт из Spotify, между треками бывает его реклама. Эквалайзер на него не действует"
          )}
        </small>
      </div>
      {sound && (
        <div className="seg" title="Откуда играть треки Spotify">
          <button className={sp.own ? "on" : ""} onClick={() => setSpOwn(true)}>
            Звук Spotify
          </button>
          <button className={sp.own ? "" : "on"} onClick={() => setSpOwn(false)}>
            Другие сервисы
          </button>
        </div>
      )}
    </div>
  );
}

function Point({ icon, children }: { icon: string; children: ReactNode }) {
  return (
    <li>
      <Icon name={icon} size={17} /> <span>{children}</span>
    </li>
  );
}

function SpLogin() {
  const sp = useSp();
  return (
    <div className="page">
      <div className="service-login sp-login">
        <div className="sp-logo">
          <Icon name="wave" size={34} />
        </div>
        <h2>Spotify в Sonora</h2>
        <SpBeta />
        <ul>
          <Point icon="heart">Любимые треки, плейлисты, альбомы и поиск — рядом с остальной музыкой</Point>
          <Point icon="music">Подходит и бесплатный аккаунт, и Premium. На бесплатном остаётся реклама Spotify</Point>
          <Point icon="user">Вход на странице Spotify: пароль Sonora не видит</Point>
        </ul>
        <button className="btn primary" disabled={sp.starting} onClick={() => void spLogin()}>
          {sp.starting ? "Жду вход в окне Spotify…" : "Войти в Spotify"}
        </button>
        {sp.starting && (
          <button className="link" onClick={() => void spLogin()}>
            Открыть окно ещё раз
          </button>
        )}
        {sp.error && <p className="error-text">{sp.error}</p>}
        <p className="muted small">
          Это неофициальный способ: он может перестать работать после обновления Spotify, а сам Spotify вправе ограничить аккаунт. Если аккаунт важен, войдите в запасной.
        </p>
      </div>
    </div>
  );
}

function Grid({ lists }: { lists: SpList[] }) {
  const nav = useNav();
  return (
    <div className="grid">
      {lists.map((p) => (
        <Card key={p.uri} image={cover(p.cover)} title={p.title} subtitle={`${p.kind === "album" ? "Альбом" : "Плейлист"} · ${p.author}`} onClick={() => nav.go({ name: "spList", uri: p.uri })} />
      ))}
    </div>
  );
}

function Search() {
  const [text, setText] = useState("");
  const [query, setQuery] = useState("");
  useEffect(() => {
    const t = setTimeout(() => setQuery(text.trim()), 400);
    return () => clearTimeout(t);
  }, [text]);
  const res = useAsync(() => (query ? spCall<SpFound>("search", { q: query }) : Promise.resolve(null)), [query]);
  return (
    <>
      <div className="search-bar">
        <Icon name="search" />
        <input autoFocus value={text} onChange={(e) => setText(e.target.value)} placeholder="Треки и плейлисты в Spotify" />
        {text && (
          <button className="icon-btn" onClick={() => setText("")}>
            <Icon name="close" size={16} />
          </button>
        )}
      </div>
      {!query ? (
        <div className="empty">Начните вводить название трека, исполнителя или плейлиста</div>
      ) : (
        <Async state={res}>
          {(r) =>
            !r ? null : (
              <>
                {r.tracks.length ? <TrackList tracks={r.tracks} single /> : <div className="empty">Ничего не нашлось</div>}
                {r.lists.length > 0 && (
                  <>
                    <h2>Плейлисты</h2>
                    <Grid lists={r.lists} />
                  </>
                )}
              </>
            )
          }
        </Async>
      )}
    </>
  );
}

export function SpListView({ uri }: { uri: string }) {
  const res = useAsync(() => spCall<SpFull>("list", { uri }, 90_000), [uri]);
  const p = res.data;
  const tracks = p?.tracks ?? [];
  return (
    <div className="page">
      <Header
        image={cover(p?.cover)}
        type={uri.includes(":album:") ? "Альбом Spotify" : "Плейлист Spotify"}
        title={p?.title ?? "Загружаю…"}
        sub={p ? `${p.author} · ${countText(tracks.length)} · ${fmtTime(tracks.reduce((s, t) => s + (t.durationMs ?? 0), 0) / 1000)}` : undefined}
        actions={
          <>
            <PlayAll tracks={tracks} />
            <MoreMenu items={tracks.length ? [{ label: "Своя волна по плейлисту", onClick: () => void startOwnWave(`Волна: ${p!.title}`, tracks) }] : []} />
          </>
        }
      />
      <Async state={res}>{() => <TrackList tracks={tracks} />}</Async>
    </div>
  );
}
