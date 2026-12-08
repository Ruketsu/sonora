import { useEffect, useState } from "react";
import { getVersion } from "@tauri-apps/api/app";
import { relaunch } from "@tauri-apps/plugin-process";
import { check, Update } from "@tauri-apps/plugin-updater";
import { api, errText } from "./api";
import { isAutoDownload, setAutoDownload } from "./autodl";
import { Cat } from "./Cat";
import { CATS, setCatPrefs, useCatPrefs } from "./catPrefs";
import { ACCENTS, SCALES, setUiPrefs, THEME_DEFS, THEMES, themeDef, useUiPrefs } from "./theme";

type UpdState =
  | { kind: "idle" }
  | { kind: "checking" }
  | { kind: "none" }
  | { kind: "found"; update: Update }
  | { kind: "loading"; got: number; total: number }
  | { kind: "error"; text: string };

export function SettingsView() {
  const cat = useCatPrefs();
  const ui = useUiPrefs();
  const [version, setVersion] = useState("");
  const [auto, setAuto] = useState(false);
  const [upd, setUpd] = useState<UpdState>({ kind: "idle" });

  useEffect(() => {
    getVersion().then(setVersion).catch(() => {});
    isAutoDownload().then(setAuto);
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
    try {
      await u.downloadAndInstall((ev) => {
        if (ev.event === "Started") total = ev.data.contentLength ?? 0;
        if (ev.event === "Progress") got += ev.data.chunkLength;
        setUpd({ kind: "loading", got, total });
      });
      await relaunch();
    } catch (e) {
      setUpd({ kind: "error", text: errText(e) });
    }
  };

  return (
    <div className="page settings">
      <h1 className="page-title">Настройки</h1>

      <section className="set-card">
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
                  {d?.snow && <b>❄</b>}
                </span>
                {t.name}
              </button>
            );
          })}
        </div>
        {themeDef(ui.theme).accent && <p className="muted small">В новогодней теме свои праздничные цвета — акцент не меняется.</p>}
        {themeDef(ui.theme).snow && (
          <label className={"switch" + (ui.snow !== false ? " on" : "")}>
            <input type="checkbox" checked={ui.snow !== false} onChange={() => setUiPrefs({ snow: ui.snow === false })} /> Снегопад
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
              {Math.round(s * 100)}%
            </button>
          ))}
        </div>
      </section>

      <section className="set-card">
        <h2>Питомец</h2>
        <div className="cat-preview">
          <Cat size={140} pick />
        </div>
        <h3>Стиль</h3>
        <div className="cat-grid">
          {CATS.styles.map((s) => (
            <button key={s.id} className={"cat-option" + (cat.style === s.id ? " on" : "")} onClick={() => setCatPrefs({ style: s.id })}>
              <Cat size={64} style={s.id} />
              <span>{s.name}</span>
            </button>
          ))}
        </div>
        <h3>Цвет</h3>
        <div className="swatches">
          {CATS.palettes.map((p) => (
            <button
              key={p.id}
              className={"swatch" + (cat.color === p.id ? " on" : "")}
              style={{ background: p.P, borderColor: p.O }}
              title={p.name}
              onClick={() => setCatPrefs({ color: p.id })}
            />
          ))}
        </div>
        <p className="muted small">Питомец живёт внизу меню и встречает там, где сервис ещё не подключён.</p>
      </section>

      <section className="set-card">
        <h2>Загрузки</h2>
        <label className={"switch" + (auto ? " on" : "")}>
          <input type="checkbox" checked={auto} onChange={toggleAuto} /> Автоскачивание новых лайков
        </label>
        <p className="muted small">Скачиваются только лайки, появившиеся после включения, — в том числе поставленные на телефоне.</p>
      </section>

      <section className="set-card">
        <h2>Обновления</h2>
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
          <p>
            Скачиваю… {upd.total ? `${Math.round((upd.got / upd.total) * 100)}%` : `${(upd.got / 1048576).toFixed(1)} МБ`}
          </p>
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
      </section>
    </div>
  );
}
