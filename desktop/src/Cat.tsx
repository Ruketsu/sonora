import { useCallback, useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { CATS, checkHats, getListened, hatOpen, hideFreshHats, isPrize, setCatPrefs, useCatPrefs, useFreshHats, Hat } from "./catPrefs";
import { usePetMood } from "./petLive";

/**
 * Пиксельный питомец. Стиль, цвет, эмоция и шапка — из настроек (или явно переданные).
 * Карты, эмоции и шапки — в shared/cats.json (общий с Android). Глаза — отдельным слоем,
 * чтобы питомец моргал (только с обычной эмоцией). `pick` — по нажатию открыть выбор
 * эмоции и шапки.
 */
export function Cat({
  size = 72,
  style,
  color,
  emotion,
  hat,
  pick,
  live,
}: {
  size?: number;
  style?: string;
  color?: string;
  emotion?: string;
  hat?: string;
  pick?: boolean;
  /** Живёт под музыку: танцует, качается, дремлет. */
  live?: boolean;
}) {
  const prefs = useCatPrefs();
  const body = useRef<HTMLSpanElement>(null);
  const hop = useCallback(() => {
    body.current?.animate(
      [{ transform: "translateY(0) scaleY(0.94)" }, { transform: "translateY(-13%) scaleY(1.03)", offset: 0.4 }, { transform: "translateY(0) scaleY(0.95)", offset: 0.85 }, { transform: "none" }],
      { duration: 250, easing: "ease-out" },
    );
  }, []);
  const mood = usePetMood(!!live && prefs.live !== false, hop);
  const [open, setOpen] = useState(false);
  const s = CATS.styles.find((x) => x.id === (style ?? prefs.style)) ?? CATS.styles[0];
  const pal = CATS.palettes.find((x) => x.id === (color ?? prefs.color)) ?? CATS.palettes[0];
  const colors: Record<string, string> = { ...CATS.fixed, P: pal.P, L: pal.L, D: pal.D, O: pal.O };
  const emo = emotion ?? (mood === "sleep" ? "sleep" : mood === "joy" ? "love" : (prefs.emotion ?? "normal"));
  const face = emo !== "normal" ? s.faces?.[emo] : undefined;
  const erased = new Set((face ?? []).filter(([, , c]) => c === "-").map(([x, y]) => `${x},${y}`));
  const hatDef = CATS.hats?.find((h) => h.id === (hat ?? prefs.hat ?? "none"));
  const hatMap = hatDef?.map ?? [];

  const w = s.map[0].length;
  // Шапка может выступать над картой — сдвигаем всё вниз на её высоту.
  const [cx, top] = s.head ?? [Math.floor(w / 2), 0];
  const hx = cx - Math.floor((hatMap[0]?.length ?? 0) / 2);
  const hy = top - hatMap.length + 1 + (hatDef?.down ?? 0);
  const off = hatMap.length ? Math.max(0, -hy) : 0;
  const h = s.map.length + off;

  const svg = (
    <svg className="pixel-cat" width={size} height={(size * h) / w} viewBox={`0 ${-off} ${w} ${h}`} shapeRendering="crispEdges" aria-hidden>
      {s.map.flatMap((row, y) =>
        [...row].map((c, x) =>
          colors[c] && !erased.has(`${x},${y}`) ? <rect key={`${x}-${y}`} x={x} y={y} width={1} height={1} fill={colors[c]} /> : null,
        ),
      )}
      {s.eyes.length > 0 && (
        <>
          <g className={face ? undefined : "pixel-cat-eyes"}>
            {s.eyes.map(([x, y, c]) => (
              <rect key={`o${x}-${y}`} x={x} y={y} width={1} height={1} fill={colors[c]} />
            ))}
          </g>
          {!face && (
            <g className="pixel-cat-blink">
              {s.blink.map(([x, y]) => (
                <rect key={`c${x}-${y}`} x={x} y={y} width={1} height={1} fill={colors.E} />
              ))}
            </g>
          )}
        </>
      )}
      {/* Эмоция — и у питомцев без глаз (спящий котик). */}
      {face && (
        <g>
          {face.filter(([, , c]) => colors[c]).map(([x, y, c], i) => (
            <rect key={`f${i}`} x={x} y={y} width={1} height={1} fill={colors[c]} />
          ))}
        </g>
      )}
      {hatMap.flatMap((row, y) =>
        [...row].map((c, x) => (colors[c] ? <rect key={`h${x}-${y}`} x={hx + x} y={hy + y} width={1} height={1} fill={colors[c]} /> : null)),
      )}
    </svg>
  );

  const pet = live ? (
    <span className={"pet-live " + mood}>
      <span className="pet-body" ref={body}>
        {svg}
      </span>
      {(mood === "dance" || mood === "calm") && (
        <>
          <i className="pet-note a">♪</i>
          {mood === "dance" && <i className="pet-note b">♫</i>}
        </>
      )}
    </span>
  ) : (
    svg
  );
  if (!pick) return pet;
  return (
    <>
      <button className="cat-pick" onClick={() => setOpen(true)} title="Эмоция и шапка">
        {pet}
      </button>
      {open && createPortal(<PetPicker onClose={() => setOpen(false)} />, document.body)}
    </>
  );
}

const hoursText = (n: number) => `${n} ${n % 10 === 1 && n % 100 !== 11 ? "час" : n % 10 >= 2 && n % 10 <= 4 && (n % 100 < 12 || n % 100 > 14) ? "часа" : "часов"}`;
const need = (h: Hat) => (h.secret ? "секрет" : h.hours ? hoursText(h.hours) : `${h.nights} ночей подряд`);

/** Сколько наслушано и сколько осталось до следующей шапки. */
function HatProgress() {
  const [sec] = getListened();
  const next = CATS.hats.filter((h) => h.hours && !hatOpen(h)).sort((a, b) => a.hours! - b.hours!)[0];
  if (!next) return <p className="muted small">Наслушано {hoursText(Math.floor(sec / 3600))} — все шапки за часы открыты.</p>;
  const left = Math.max(1, Math.ceil(next.hours! - sec / 3600));
  return (
    <div className="hat-progress">
      <span>
        До «{next.secret ? "???" : next.name}» — {hoursText(left)}
      </span>
      <span className="muted">Наслушано {hoursText(Math.floor(sec / 3600))}</span>
      <div className="hat-bar">
        <i style={{ width: `${Math.min(100, (sec / 36 / next.hours!))}%` }} />
      </div>
    </div>
  );
}

/** «Новая шапка!» — в углу окна, само исчезает. */
export function HatToast() {
  const won = useFreshHats();
  useEffect(() => {
    if (!won.length) return;
    const t = setTimeout(hideFreshHats, 15_000);
    return () => clearTimeout(t);
  }, [won]);
  if (!won.length) return null;
  const last = won[won.length - 1];
  return (
    <div className="update-toast hat-toast" role="status">
      <Cat size={44} hat={last.id} emotion="happy" />
      <div className="grow">
        <b>{won.length > 1 ? "Новые шапки!" : "Новая шапка!"}</b>
        <div className="muted small">{won.map((h) => h.name).join(", ")} — за музыку вместе</div>
      </div>
      <button
        className="btn primary"
        onClick={() => {
          setCatPrefs({ hat: last.id });
          hideFreshHats();
        }}
      >
        Надеть
      </button>
      <button className="icon-btn" onClick={hideFreshHats} title="Закрыть">
        ✕
      </button>
    </div>
  );
}

/** Окно выбора эмоции и шапки питомца. */
function PetPicker({ onClose }: { onClose: () => void }) {
  const prefs = useCatPrefs();
  const emo = prefs.emotion ?? "normal";
  const hat = prefs.hat ?? "none";
  useEffect(() => void checkHats(), []);
  return (
    <div className="modal-bg" onClick={onClose}>
      <div className="modal pet-picker" onClick={(e) => e.stopPropagation()}>
        <div className="pet-big">
          <Cat size={150} />
        </div>
        <h3>Эмоция</h3>
        <div className="pet-grid">
          {CATS.emotions.map((e) => (
            <button key={e.id} className={"pet-opt" + (emo === e.id ? " on" : "")} onClick={() => setCatPrefs({ emotion: e.id })}>
              <Cat size={56} emotion={e.id} hat="none" />
              <span>{e.name}</span>
            </button>
          ))}
        </div>
        <h3>Шапка</h3>
        <HatProgress />
        <div className="pet-grid">
          {CATS.hats.map((h) => {
            const open = hatOpen(h);
            return (
              <button key={h.id} className={"pet-opt" + (hat === h.id ? " on" : "") + (open ? "" : " locked")} disabled={!open} onClick={() => setCatPrefs({ hat: h.id })}>
                {open || !h.secret ? <Cat size={56} hat={h.id} emotion="normal" /> : <b className="pet-q">?</b>}
                <span>{open || !h.secret ? h.name : "???"}</span>
                {isPrize(h) && <small>{open ? "награда" : need(h)}</small>}
              </button>
            );
          })}
        </div>
        <div className="toolbar" style={{ justifyContent: "flex-end", marginBottom: 0 }}>
          <button className="btn primary" onClick={onClose}>
            Готово
          </button>
        </div>
      </div>
    </div>
  );
}
