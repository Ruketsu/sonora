import { CSSProperties, useEffect, useRef, useState } from "react";
import { Cat } from "./Cat";
import { useCatPrefs } from "./catPrefs";
import { Icon } from "./components";
import { Horizon } from "./Horizon";
import { currentTrack, toggle, usePlayer } from "./player";
import { ACCENTS, MODES, setUiPrefs, THEME_DEFS, themeDef, themeLook, themeVars, useUiPrefs } from "./theme";
import { SceneThumb, ThemeScene } from "./ThemeScene";

/** Выбор темы: тема открыта во весь экран, снизу лента остальных. */
export function ThemePage() {
  const ui = useUiPrefs();
  const cat = useCatPrefs();
  const p = usePlayer();
  const t = themeDef(ui.theme);
  const { look, light } = themeLook(t, ui.mode);
  const strip = useRef<HTMLDivElement>(null);
  const [ends, setEnds] = useState([true, true]);
  const pet = cat.wave !== false ? <Cat size={78} live /> : undefined;

  const measure = () => {
    const s = strip.current;
    if (s) setEnds([s.scrollLeft < 4, s.scrollLeft + s.clientWidth > s.scrollWidth - 4]);
  };
  useEffect(() => {
    const s = strip.current!;
    // Колёсико листает ленту вбок.
    const wheel = (e: WheelEvent) => {
      if (Math.abs(e.deltaX) > Math.abs(e.deltaY)) return;
      e.preventDefault();
      s.scrollLeft += e.deltaY;
    };
    s.addEventListener("wheel", wheel, { passive: false });
    const ro = new ResizeObserver(measure);
    ro.observe(s);
    return () => {
      s.removeEventListener("wheel", wheel);
      ro.disconnect();
    };
  }, []);
  useEffect(() => {
    strip.current?.querySelector(".on")?.scrollIntoView({ block: "nearest", inline: "center", behavior: "smooth" });
  }, [ui.theme]);
  const step = (k: number) => strip.current?.scrollBy({ left: k * strip.current.clientWidth * 0.8, behavior: "smooth" });

  return (
    <div className="page theme-page">
      <h1 className="page-title">Оформление</h1>
      <div className="theme-stage">
        {t.scene === "waves" ? <Horizon colors={["var(--accent)"]} playing={p.playing} rider={pet} /> : <ThemeScene id={t.id} look={look} playing={p.playing} rider={pet} />}
      </div>
      <div className="theme-mode">
        {t.day && t.night ? (
          <div className="seg">
            {MODES.map((m) => (
              <button key={m.id} className={ui.mode === m.id ? "on" : ""} onClick={() => setUiPrefs({ mode: m.id })}>
                {m.name}
              </button>
            ))}
          </div>
        ) : (
          <span className="theme-note">Эта тема всегда {light ? "светлая" : "тёмная"}</span>
        )}
      </div>
      <div className="theme-mid">
        <button className="wave-play" onClick={toggle} disabled={!currentTrack()} title={p.playing ? "Пауза" : "Слушать"}>
          <Icon name={p.playing ? "pause" : "play"} size={30} />
        </button>
        <div className="horizon-text">
          <h2 className="wave-title">{t.name}</h2>
          <p className="muted wave-sub">{t.desc}</p>
          {!look.accent && (
            <div className="swatches">
              {ACCENTS.map((a) => (
                <button key={a.id} className={"swatch" + (ui.accent === a.id ? " on" : "")} style={{ background: a.color, borderColor: a.color }} title={a.name} onClick={() => setUiPrefs({ accent: a.id })} />
              ))}
            </div>
          )}
        </div>
      </div>
      <div className="theme-dock">
        <button className="theme-arrow" disabled={ends[0]} onClick={() => step(-1)} title="Назад по темам">
          <Icon name="back" size={18} />
        </button>
        <div className="theme-strip" ref={strip} onScroll={measure}>
          {THEME_DEFS.map((x) => {
            const l = themeLook(x, ui.mode).look;
            return (
              <button key={x.id} className={"theme-tile" + (x.id === t.id ? " on" : "")} style={themeVars(x, l, ui.accent) as CSSProperties} onClick={() => setUiPrefs({ theme: x.id })}>
                <span className="theme-prev">
                  <SceneThumb id={x.id} look={l} />
                  <i>
                    <Icon name="play" size={11} />
                  </i>
                </span>
                <b>{x.name}</b>
              </button>
            );
          })}
        </div>
        <button className="theme-arrow" disabled={ends[1]} onClick={() => step(1)} title="Дальше по темам">
          <Icon name="chevron" size={18} />
        </button>
      </div>
    </div>
  );
}
