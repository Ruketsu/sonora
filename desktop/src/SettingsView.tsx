import { ReactNode, useEffect, useRef, useState } from "react";
import { useScDown, useScProxy } from "./scNet";
import { unblockArtist, unblockTrack, useBlocked } from "./blocked";
import { open as openDialog } from "@tauri-apps/plugin-dialog";
import { loadDownloads, useDownloads } from "./downloads";
import { ScLinkDialog, ScProxyDialog } from "./ScView";
import { spLogout, useSp } from "./sp";
import { scDisconnect, useSc } from "./sc";
import { getVersion } from "@tauri-apps/api/app";
import { relaunch } from "@tauri-apps/plugin-process";
import { check, Update } from "@tauri-apps/plugin-updater";
import { api, errText, DownloadOptions } from "./api";
import { FilterInput, Chips } from "./components";
import { useNav } from "./nav";
import { useVk, vkLogout } from "./vk";
import { setDiscordOn, useDiscordOn } from "./discord";
import { HOTKEYS, setHotkeysOn, setMiniOn, toggleMini, useHotkeys, useMiniOn } from "./remote";
import { isAutoDownload, setAutoDownload } from "./autodl";
import { takePendingInstall } from "./updates";
import { Cat } from "./Cat";
import { CATS, setCatPrefs, styleAvailable, useCatPrefs } from "./catPrefs";
import { EQ_BANDS, EQ_PRESETS, QUALITIES, setAudioPrefs, useAudioPrefs } from "./audioFx";
import { ACCENTS, autoScale, SCALES, setUiPrefs, THEME_DEFS, THEMES, themeDef, useUiPrefs } from "./theme";

type UpdState =
  | { kind: "idle" }
  | { kind: "checking" }
  | { kind: "none" }
  | { kind: "found"; update: Update }
  | { kind: "loading"; got: number; total: number }
  | { kind: "installing" }
  | { kind: "error"; text: string };

/** Разделы страницы: id, название и слова для поиска по настройкам. */
const SECTIONS: { id: string; title: string; words: string }[] = [
  { id: "look", title: "Оформление", words: "тема цвет акцент размер масштаб анимация снег светлая тёмная oled" },
  { id: "pet", title: "Питомец", words: "котик питомец стиль цвет эмоция шапка" },
  { id: "sound", title: "Звук", words: "звук переход кроссфейд эквалайзер пресет бас частоты качество битрейт трафик волна по треку" },
  { id: "keys", title: "Горячие клавиши и мини-плеер", words: "горячие клавиши мини-плеер" },
  { id: "never", title: "Не ставить в волне", words: "не ставить волна исполнитель трек скрыть" },
  { id: "accounts", title: "Аккаунты", words: "аккаунт вход выход яндекс vk вк плюс soundcloud саундклауд прокси proxy socks" },
  { id: "downloads", title: "Загрузки", words: "папка имя файла теги обложка загрузки скачивание автоскачивание лайки" },
  { id: "about", title: "О приложении", words: "версия обновление о приложении" },
];

export interface YandexAccountInfo {
  name: string | null;
  plus: boolean;
  checking: boolean;
  onLogout: () => void;
}

export function SettingsView({ yandex, start }: { yandex: YandexAccountInfo; start?: string }) {
  const cat = useCatPrefs();
  const ui = useUiPrefs();
  const audio = useAudioPrefs();
  const [query, setQuery] = useState("");
  const [active, setActive] = useState("look");
  const refs = useRef<Record<string, HTMLElement | null>>({});
  const lastFade = useRef(6);
  const q = query.trim().toLowerCase();
  // Открыт один раздел из главной настроек — показываем только его.
  const shown = start ? SECTIONS.filter((x) => x.id === start) : SECTIONS.filter((x) => !q || x.title.toLowerCase().includes(q) || x.words.includes(q));
  const visible = (id: string) => shown.some((x) => x.id === id);
  const [version, setVersion] = useState("");
  const [auto, setAuto] = useState(false);
  const [upd, setUpd] = useState<UpdState>({ kind: "idle" });

  // Подсветка чипа раздела, который сейчас на экране.
  useEffect(() => {
    const io = new IntersectionObserver(
      (es) => {
        const top = es.filter((e) => e.isIntersecting).sort((a, b) => a.boundingClientRect.top - b.boundingClientRect.top)[0];
        if (top) setActive(top.target.id.replace("set-", ""));
      },
      { rootMargin: "-120px 0px -55% 0px" },
    );
    Object.values(refs.current).forEach((el) => el && io.observe(el));
    return () => io.disconnect();
  }, [q]);

  const jump = (id: string) => {
    setActive(id);
    refs.current[id]?.scrollIntoView({ behavior: "smooth", block: "start" });
  };
  const sec = (id: string) => ({ id: `set-${id}`, ref: (el: HTMLElement | null) => void (refs.current[id] = el) });

  useEffect(() => {
    getVersion().then(setVersion).catch(() => {});
    isAutoDownload().then(setAuto);
    // Пришли из уведомления «Обновить» — сразу ставим.
    const u = takePendingInstall();
    if (u) void install(u);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const toggleAuto = async () => {
    const on = !auto;
    const ids = on ? await api.likedIds().catch(() => [] as string[]) : [];
    await setAutoDownload(on, ids);
    setAuto(on);
  };

  const checkUpdate = async () => {
    setUpd({ kind: "checking" });
    try {
      const u = await check();
      setUpd(u ? { kind: "found", update: u } : { kind: "none" });
    } catch (e) {
      setUpd({ kind: "error", text: errText(e) });
    }
  };

  const install = async (u: Update) => {
    let got = 0;
    let total = 0;
    let shown = 0;
    let last = 0;
    setUpd({ kind: "loading", got: 0, total: 0 });
    try {
      await u.downloadAndInstall((ev) => {
        if (ev.event === "Started") total = ev.data.contentLength ?? 0;
        if (ev.event === "Progress") got += ev.data.chunkLength;
        if (ev.event === "Finished") return setUpd({ kind: "installing" });
        // Не чаще 10 раз в секунду и только вперёд — без мельтешения цифр.
        const now = performance.now();
        if (now - last < 100 && ev.event === "Progress") return;
        last = now;
        shown = Math.max(shown, got);
        setUpd({ kind: "loading", got: shown, total });
      });
      setUpd({ kind: "installing" });
      await relaunch();
    } catch (e) {
      setUpd({ kind: "error", text: errText(e) });
    }
  };

  return (
    <div className="page settings">
      <div className="set-head">
        <h1 className="page-title">{start ? SECTIONS.find((x) => x.id === start)?.title ?? "Настройки" : "Настройки"}</h1>
        {!start && <FilterInput className="filter set-find" placeholder="Найти настройку" value={query} onChange={setQuery} />}
      </div>

      {!q && !start && (
        <div className="quick">
          <QuickTile
            icon="❄"
            title="Анимация"
            sub={themeDef(ui.theme).fx ? (ui.snow !== false ? "Вкл" : "Выкл") : "Нет в этой теме"}
            on={!!themeDef(ui.theme).fx && ui.snow !== false}
            disabled={!themeDef(ui.theme).fx}
            onClick={() => setUiPrefs({ snow: ui.snow === false })}
          />
          <QuickTile
            icon="🎚"
            title="Эквалайзер"
            sub={audio.eqOn ? audio.preset : "Выкл"}
            on={audio.eqOn}
            onClick={() => setAudioPrefs({ eqOn: !audio.eqOn })}
          />
          <QuickTile
            icon="〰"
            title="Переход"
            sub={audio.crossfade ? `${audio.crossfade} с` : "Выкл"}
            on={audio.crossfade > 0}
            onClick={() => {
              if (audio.crossfade) lastFade.current = audio.crossfade;
              setAudioPrefs({ crossfade: audio.crossfade ? 0 : lastFade.current || 6 });
            }}
          />
          <QuickTile icon="⬇" title="Автоскачивание" sub={auto ? "Новые лайки" : "Выкл"} on={auto} onClick={() => void toggleAuto()} />
        </div>
      )}

      {!start && <nav className="set-chips">
        {shown.map((x) => (
          <button key={x.id} className={"chip" + (active === x.id ? " on" : "")} onClick={() => jump(x.id)}>
            {x.title}
          </button>
        ))}
        {!shown.length && <span className="muted">Ничего не нашлось</span>}
      </nav>}

      {visible("look") && (
      <section className="set-card" {...sec("look")}>
        <h2>Оформление</h2>
        <h3>Тема</h3>
        <div className="theme-grid">
          {THEMES.map((t) => {
            const d = t.id === "system" ? null : THEME_DEFS.find((x) => x.id === t.id)!;
            const half = (x: string) => themeDef(x);
            return (
              <button key={t.id} className={"theme-tile" + (ui.theme === t.id ? " on" : "")} onClick={() => setUiPrefs({ theme: t.id })}>
                <span
                  className="theme-prev"
                  style={
                    d
                      ? { background: `linear-gradient(135deg, ${d.bg} 50%, ${d.bg3} 50%)` }
                      : { background: `linear-gradient(135deg, ${half("dark").bg} 50%, ${half("light").bg} 50%)` }
                  }
                >
                  <i style={{ background: d?.accent ?? "var(--accent)" }} />
                  <i style={{ background: d?.accent2 ?? "#3fd0c9" }} />
                  {d?.fx && <b>{{ snow: "❄", petals: "🌸", leaves: "🍂", fireflies: "✨", rain: "🌧" }[d.fx]}</b>}
                </span>
                {t.name}
              </button>
            );
          })}
        </div>
        {themeDef(ui.theme).accent && <p className="muted small">В этой теме свои цвета — акцент не меняется.</p>}
        {themeDef(ui.theme).fx && (
          <label className={"switch" + (ui.snow !== false ? " on" : "")}>
            <input type="checkbox" checked={ui.snow !== false} onChange={() => setUiPrefs({ snow: ui.snow === false })} /> Анимация темы
          </label>
        )}
        <h3>Акцентный цвет</h3>
        <div className="swatches">
          {ACCENTS.map((a) => (
            <button
              key={a.id}
              className={"swatch" + (ui.accent === a.id ? " on" : "")}
              style={{ background: a.color, borderColor: a.color }}
              title={a.name}
              onClick={() => setUiPrefs({ accent: a.id })}
            />
          ))}
        </div>
        <h3>Размер интерфейса</h3>
        <div className="seg">
          {SCALES.map((s) => (
            <button key={s} className={ui.scale === s ? "on" : ""} onClick={() => setUiPrefs({ scale: s })}>
              {s ? `${Math.round(s * 100)}%` : `Авто (${Math.round(autoScale() * 100)}%)`}
            </button>
          ))}
        </div>
      </section>
      )}

      {visible("pet") && (
      <section className="set-card" {...sec("pet")}>
        <h2>Питомец</h2>
        <div className="cat-preview">
          <Cat size={140} pick />
        </div>
        <label className={"switch" + (cat.live !== false ? " on" : "")}>
          <input type="checkbox" checked={cat.live !== false} onChange={() => setCatPrefs({ live: cat.live === false })} /> Реагирует на музыку
        </label>
        <p className="muted small">Прыгает в такт, качается под спокойное, дремлет на паузе и радуется лайкам.</p>
        <label className={"switch" + (cat.wave !== false ? " on" : "")}>
          <input type="checkbox" checked={cat.wave !== false} onChange={() => setCatPrefs({ wave: cat.wave === false })} /> Питомец на волне
        </label>
        <p className="muted small">Большой питомец на главной. Если выключить, останется только маленький в шапке.</p>
        <h3>Кто это</h3>
        {[...new Set(CATS.styles.filter((s) => styleAvailable(s.id, cat)).map((s) => s.group ?? ""))].map((g) => (
          <div key={g} className="swatch-group">
            {g && <span className="swatch-title">{g}</span>}
            <div className="cat-grid">
              {CATS.styles
                .filter((s) => styleAvailable(s.id, cat) && (s.group ?? "") === g)
                .map((s) => (
                  <button key={s.id} className={"cat-option" + (cat.style === s.id ? " on" : "")} onClick={() => setCatPrefs({ style: s.id })}>
                    {/* В выборе стиля — без эмоций и шапок: они только у выбранного питомца. */}
                    <Cat size={64} style={s.id} emotion="normal" hat="none" />
                    <span>{s.name}</span>
                  </button>
                ))}
            </div>
          </div>
        ))}
        <h3>Цвет</h3>
        {CATS.styles.find((s) => s.id === cat.style)?.fixedColors && (
          <p className="muted small">У этого питомца свои цвета — выбор цвета на него не действует.</p>
        )}
        {[...new Set(CATS.palettes.map((p) => p.group ?? ""))].map((g) => (
          <div key={g} className="swatch-group">
            {g && <span className="swatch-title">{g}</span>}
            <div className="swatches big">
              {CATS.palettes
                .filter((p) => (p.group ?? "") === g)
                .map((p) => (
                  <button
                    key={p.id}
                    className={"swatch" + (cat.color === p.id ? " on" : "")}
                    style={{ background: p.P, borderColor: p.O }}
                    title={p.name}
                    onClick={() => setCatPrefs({ color: p.id })}
                  />
                ))}
            </div>
          </div>
        ))}
        <p className="muted small">Питомец живёт в шапке и на волне главной. Нажмите на него, чтобы выбрать эмоцию и шапку: набор один для всех.</p>
      </section>
      )}

      {visible("sound") && <SoundCard sec={sec("sound")} />}

      {visible("keys") && <KeysCard sec={sec("keys")} />}

      {visible("never") && <NeverCard sec={sec("never")} />}

      {visible("accounts") && <AccountsCard sec={sec("accounts")} yandex={yandex} />}

      {visible("downloads") && (
      <section className="set-card" {...sec("downloads")}>
        <h2>Загрузки</h2>
        <DownloadFiles />
        <h3>Автоскачивание</h3>
        <label className={"switch" + (auto ? " on" : "")}>
          <input type="checkbox" checked={auto} onChange={toggleAuto} /> Автоскачивание новых лайков
        </label>
        <p className="muted small">Скачиваются только лайки, появившиеся после включения, — в том числе поставленные на телефоне.</p>
      </section>
      )}

      {visible("about") && (
      <section className="set-card" {...sec("about")}>
        <h2>О приложении</h2>
        <p>
          Версия <b>{version || "…"}</b>
        </p>
        {upd.kind === "found" ? (
          <div className="toolbar">
            <span>
              Доступна версия <b>{upd.update.version}</b>
            </span>
            <button className="btn primary" onClick={() => install(upd.update)}>
              Обновить и перезапустить
            </button>
          </div>
        ) : upd.kind === "loading" ? (
          <div className="upd-progress">
            <div className="upd-bar">
              <div
                className={"upd-fill" + (upd.total ? "" : " indeterminate")}
                style={upd.total ? { width: `${Math.min(100, (upd.got / upd.total) * 100)}%` } : undefined}
              />
            </div>
            <p className="muted small">
              Скачиваю обновление…{" "}
              {upd.total
                ? `${Math.min(100, Math.floor((upd.got / upd.total) * 100))}% · ${(upd.got / 1048576).toFixed(1)} из ${(upd.total / 1048576).toFixed(1)} МБ`
                : `${(upd.got / 1048576).toFixed(1)} МБ`}
            </p>
          </div>
        ) : upd.kind === "installing" ? (
          <div className="upd-progress">
            <div className="upd-bar">
              <div className="upd-fill indeterminate" />
            </div>
            <p className="muted small">Устанавливаю… Sonora перезапустится сама.</p>
          </div>
        ) : (
          <div className="toolbar">
            <button className="btn" onClick={checkUpdate} disabled={upd.kind === "checking"}>
              {upd.kind === "checking" ? "Проверяю…" : "Проверить обновления"}
            </button>
            {upd.kind === "none" && <span className="muted">У вас последняя версия</span>}
            {upd.kind === "error" && <span className="error-text">{upd.text}</span>}
          </div>
        )}
        {upd.kind === "found" && upd.update.body && <pre className="changelog">{upd.update.body}</pre>}
        <p className="muted small">
          Sonora — открытый проект:{" "}
          <a href="https://github.com/Ruketsu/sonora" target="_blank" rel="noreferrer">
            github.com/Ruketsu/sonora
          </a>
        </p>
      </section>
      )}
    </div>
  );
}

type SecProps = { id: string; ref: (el: HTMLElement | null) => void };

/** Крупная плитка быстрого переключателя. */
function QuickTile({ icon, title, sub, on, disabled, onClick }: { icon: string; title: string; sub: string; on: boolean; disabled?: boolean; onClick: () => void }) {
  return (
    <button className={"quick-tile" + (on ? " on" : "")} disabled={disabled} onClick={onClick}>
      <span className="quick-ico">{icon}</span>
      <b>{title}</b>
      <small>{sub}</small>
    </button>
  );
}

/** Аккаунты: Яндекс и VK — вход и выход в одном месте. */
const PATTERNS = [
  ["artistTitle", "Исполнитель - Название"],
  ["titleArtist", "Название - Исполнитель"],
  ["title", "Название"],
] as const;

/** Куда и как сохранять файлы скачанных треков. */
function DownloadFiles() {
  const dl = useDownloads();
  const [o, setO] = useState<DownloadOptions | null>(null);
  const [msg, setMsg] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    api.downloadOptions().then(setO).catch((e) => setMsg(errText(e)));
  }, []);
  if (!o) return msg ? <p className="error-text">{msg}</p> : null;
  const save = async (patch: Partial<DownloadOptions>) => {
    const { current: _, ...cur } = o;
    try {
      setO(await api.setDownloadOptions({ ...cur, ...patch }));
      setMsg(dl.done.size ? "Сохранено — действует на новые загрузки. Уже скачанное можно привести к этим правилам кнопкой ниже." : "Сохранено");
    } catch (e) {
      setMsg(errText(e));
    }
  };
  const pick = async () => {
    const dir = await openDialog({ directory: true, title: "Папка для музыки", defaultPath: o.current });
    if (typeof dir === "string") await save({ folder: dir });
  };
  const apply = async () => {
    setBusy(true);
    setMsg("Обрабатываю…");
    try {
      const [ok, bad] = await api.rearrangeDownloads();
      await loadDownloads();
      setMsg(`Готово: ${ok}${bad ? `, не удалось перенести: ${bad} (возможно, файл открыт)` : ""}`);
    } catch (e) {
      setMsg(errText(e));
    } finally {
      setBusy(false);
    }
  };
  return (
    <div className="dl-files">
      <div className="acc-line">
        <div className="grow">
          <b>Папка</b>
          <small className="muted">{o.current}</small>
        </div>
        <button className="btn" onClick={() => void api.openDownloadsFolder().catch((e) => setMsg(errText(e)))}>
          Открыть
        </button>
        <button className="btn" onClick={() => void pick()}>
          Изменить
        </button>
        {o.folder && (
          <button className="btn" onClick={() => void save({ folder: null })} title="Музыка\\Sonora">
            Сбросить
          </button>
        )}
      </div>
      <div className="acc-line">
        <div className="grow">
          <b>Имя файла</b>
        </div>
        <Chips items={PATTERNS} value={o.pattern} onPick={(pattern) => void save({ pattern })} />
      </div>
      <label className={"switch" + (o.tags ? " on" : "")}>
        <input type="checkbox" checked={o.tags} onChange={() => void save({ tags: !o.tags })} /> Обложка и теги в файле — видны в любом плеере
      </label>
      <label className={"switch" + (o.byArtist ? " on" : "")}>
        <input type="checkbox" checked={o.byArtist} onChange={() => void save({ byArtist: !o.byArtist })} /> Папки по исполнителям
      </label>
      {dl.done.size > 0 && (
        <button className="btn" disabled={busy} onClick={() => void apply()}>
          Применить к скачанному ({dl.done.size})
        </button>
      )}
      {msg && <p className="muted small">{msg}</p>}
      <p className="muted small">Треки SoundCloud не скачиваются: сервис этого не разрешает.</p>
    </div>
  );
}

function AccountsCard({ sec, yandex }: { sec: SecProps; yandex: YandexAccountInfo }) {
  const nav = useNav();
  const vk = useVk();
  const sc = useSc();
  const sp = useSp();
  const [scLink, setScLink] = useState(false);
  const [proxyOpen, setProxyOpen] = useState(false);
  const scProxy = useScProxy();
  const scDown = useScDown();
  const vkName = vk.user ? `${vk.user.first_name} ${vk.user.last_name}`.trim() : null;
  const discord = useDiscordOn();
  const row = (badge: ReactNode, title: ReactNode, sub: ReactNode, action: ReactNode) => (
    <div className="acc-line">
      {badge}
      <div className="grow">
        <b>{title}</b>
        <small className="muted">{sub}</small>
      </div>
      {action}
    </div>
  );
  return (
    <section className="set-card" {...sec}>
      <h2>Аккаунты</h2>
      {row(
        <span className="acc-badge ya">Я</span>,
        yandex.name ?? "Яндекс Музыка",
        yandex.checking ? "Проверяю вход…" : yandex.name ? (yandex.plus ? "Плюс активен" : "Без Плюса — 30 секунд трека") : "Не подключено",
        yandex.name ? (
          <button className="btn" onClick={yandex.onLogout}>
            Выйти
          </button>
        ) : (
          <button className="btn primary" onClick={() => nav.go({ name: "home" })} disabled={yandex.checking}>
            Войти
          </button>
        ),
      )}
      {row(
        <span className="acc-badge vk">VK</span>,
        vkName ?? "VK Музыка",
        vk.user === undefined ? "Проверяю вход…" : vkName ? "Подключено" : "Не подключено",
        vkName ? (
          <button className="btn" onClick={vkLogout}>
            Выйти
          </button>
        ) : (
          <button className="btn primary" onClick={() => nav.go({ name: "vk", tab: "mine" })}>
            Войти
          </button>
        ),
      )}
      {row(
        <span className="acc-badge sc">SC</span>,
        sc.user?.name ?? "SoundCloud",
        sc.user ? "Профиль подключён по ссылке" : "По ссылке на профиль, без пароля",
        sc.user ? (
          <button className="btn" onClick={scDisconnect}>
            Отключить
          </button>
        ) : (
          <button className="btn primary" onClick={() => setScLink(true)}>
            Подключить
          </button>
        ),
      )}
      {row(
        <span className="acc-badge sp">SP</span>,
        sp.user?.name ?? "Spotify",
        sp.error ?? (sp.user ? `${sp.user.premium ? "Premium" : "Бесплатный аккаунт"} · ${sp.own && sp.user.sound ? "звук из Spotify" : "звук из других сервисов"}` : "Подойдёт и бесплатный аккаунт"),
        sp.user ? (
          <>
            <button className="btn" onClick={() => nav.go({ name: "sp" })}>
              Открыть
            </button>
            <button className="btn" onClick={() => void spLogout()}>
              Выйти
            </button>
          </>
        ) : (
          <button className="btn primary" onClick={() => nav.go({ name: "sp" })}>
            Войти
          </button>
        ),
      )}
      {scLink && <ScLinkDialog onClose={() => setScLink(false)} />}
      {row(
        <span className="acc-badge sc">⇄</span>,
        "Прокси для SoundCloud",
        scProxy ? (scDown ? `${scProxy} · не отвечает` : `${scProxy} · включён`) : "Если SoundCloud закрыт в вашей сети. Яндекс и VK идут напрямую",
        <button className="btn" onClick={() => setProxyOpen(true)}>
          {scProxy ? "Изменить" : "Добавить"}
        </button>,
      )}
      {proxyOpen && <ScProxyDialog onClose={() => setProxyOpen(false)} />}
      {row(
        <span className="acc-badge ds">D</span>,
        "Статус в Discord",
        "«Слушает: трек — исполнитель» в профиле, пока на компьютере открыт Discord",
        <label className={"switch" + (discord ? " on" : "")}>
          <input type="checkbox" checked={discord} onChange={() => setDiscordOn(!discord)} />
        </label>,
      )}
      <p className="muted small">
        🔒 Пароли Sonora не видит: вход идёт на страницах Яндекса, VK и Spotify, на этом компьютере хранится только токен доступа.
      </p>
    </section>
  );
}

/** Плавный переход, качество, эквалайзер, горячие клавиши и мини-плеер. */
/** Треки и исполнители, которых волна обходит: посмотреть и вернуть. */
function NeverCard({ sec }: { sec: SecProps }) {
  const b = useBlocked();
  const line = (key: string, title: string, sub: string, back: () => void) => (
    <div key={key} className="acc-line">
      <div className="grow">
        <b>{title}</b>
        <small className="muted">{sub}</small>
      </div>
      <button className="btn" onClick={back}>
        Вернуть
      </button>
    </div>
  );
  return (
    <section className="set-card" {...sec}>
      <h2>Не ставить в волне</h2>
      <p className="muted small">Волна обходит эти треки и исполнителей. В альбомах, плейлистах и поиске они остаются. Добавить — через меню «⋮» у трека.</p>
      {b.artists.map((a) => line("a" + a, a, "Исполнитель", () => unblockArtist(a)))}
      {b.tracks.map((t) => line(t.id, t.title, t.artist, () => unblockTrack(t.id)))}
      {!b.artists.length && !b.tracks.length && <div className="empty">Здесь пока пусто</div>}
    </section>
  );
}

function SoundCard({ sec }: { sec: SecProps }) {
  const a = useAudioPrefs();
  const fmt = (hz: number) => (hz >= 1000 ? `${hz / 1000}к` : String(hz));
  return (
    <section className="set-card" {...sec}>
      <h2>Звук</h2>
      <h3>Плавный переход между треками</h3>
      <div className="toolbar">
        <input
          type="range"
          min={0}
          max={12}
          step={1}
          value={a.crossfade}
          onChange={(e) => setAudioPrefs({ crossfade: Number(e.target.value) })}
          aria-label="Длительность перехода"
        />
        <span>{a.crossfade ? `${a.crossfade} с` : "выключен"}</span>
      </div>
      <p className="muted small">Конец трека плавно затихает, следующий плавно нарастает.</p>

      <h3>Одинаковая громкость</h3>
      <label className={"switch" + (a.norm ? " on" : "")}>
        <input type="checkbox" checked={!!a.norm} onChange={() => setAudioPrefs({ norm: !a.norm })} /> Выравнивать громкость треков
      </label>
      <p className="muted small">Незнакомый трек Sonora выравнивает за первые секунды, а потом помнит его громкость.</p>

      <h3>Моя волна по треку</h3>
      <label className={"switch" + (a.autoWave !== false ? " on" : "")}>
        <input type="checkbox" checked={a.autoWave !== false} onChange={() => setAudioPrefs({ autoWave: a.autoWave === false })} /> Продолжать волной,
        когда треки закончились
      </label>
      <p className="muted small">
        Как в Яндексе: включили трек из поиска — после него пойдут похожие. Работает для Яндекса и VK; «Назад» вернёт к прежним трекам.
      </p>

      <h3>Качество потока Яндекса</h3>
      <div className="seg">
        {QUALITIES.map((q) => (
          <button key={q.kbps} className={(a.quality ?? 0) === q.kbps ? "on" : ""} onClick={() => setAudioPrefs({ quality: q.kbps })} title={q.hint}>
            {q.name}
          </button>
        ))}
      </div>
      <p className="muted small">
        {QUALITIES.find((q) => q.kbps === (a.quality ?? 0))?.hint}. Скачанные треки всегда в лучшем качестве; на VK не влияет — там один битрейт.
      </p>

      <h3>Эквалайзер</h3>
      <label className={"switch" + (a.eqOn ? " on" : "")}>
        <input type="checkbox" checked={a.eqOn} onChange={() => setAudioPrefs({ eqOn: !a.eqOn })} /> Включить
      </label>
      <div className="chips" style={{ marginTop: 8 }}>
        {Object.keys(EQ_PRESETS).map((p) => (
          <button
            key={p}
            className={"chip" + (a.preset === p ? " on" : "")}
            onClick={() => setAudioPrefs({ preset: p, gains: [...EQ_PRESETS[p]], eqOn: true })}
          >
            {p}
          </button>
        ))}
        {a.preset === "Свой" && <span className="chip on">Свой</span>}
      </div>
      <div className="eq">
        {EQ_BANDS.map((hz, i) => (
          <label key={hz} className="eq-band">
            <span className="eq-val">{(a.gains[i] > 0 ? "+" : "") + a.gains[i]}</span>
            <input
              type="range"
              min={-12}
              max={12}
              step={1}
              value={a.gains[i]}
              disabled={!a.eqOn}
              onChange={(e) => {
                const g = [...a.gains];
                g[i] = Number(e.target.value);
                setAudioPrefs({ gains: g, preset: "Свой" });
              }}
              aria-label={`${fmt(hz)} Гц`}
            />
            <span className="muted small">{fmt(hz)}</span>
          </label>
        ))}
      </div>

    </section>
  );
}

function KeysCard({ sec }: { sec: SecProps }) {
  const hk = useHotkeys();
  const miniOn = useMiniOn();
  return (
    <section className="set-card" {...sec}>
      <h2>Горячие клавиши и мини-плеер</h2>
      <label className={"switch" + (hk !== "off" ? " on" : "")}>
        <input type="checkbox" checked={hk !== "off"} onChange={() => setHotkeysOn(hk === "off")} /> Работают, даже когда Sonora свёрнута
      </label>
      <table className="hotkeys">
        <tbody>
          {HOTKEYS.map(([k, v]) => (
            <tr key={k}>
              <td>
                <kbd>{k}</kbd>
              </td>
              <td className="muted">{v}</td>
            </tr>
          ))}
        </tbody>
      </table>
      {hk.startsWith("busy:") && <p className="error-text small">Заняты другой программой: {hk.slice(5)}</p>}
      <label className={"switch" + (miniOn ? " on" : "")}>
        <input type="checkbox" checked={miniOn} onChange={() => setMiniOn(!miniOn)} /> Мини-плеер
      </label>
      <p className="muted small">Маленькое окно поверх остальных: обложка, трек и кнопки. Перетаскивается мышью.</p>
      {miniOn && (
        <button className="btn" onClick={toggleMini}>
          Открыть мини-плеер
        </button>
      )}
    </section>
  );
}

