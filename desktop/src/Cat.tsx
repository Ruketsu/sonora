import { useState } from "react";
import { createPortal } from "react-dom";
import { CATS, setCatPrefs, useCatPrefs } from "./catPrefs";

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
}: {
  size?: number;
  style?: string;
  color?: string;
  emotion?: string;
  hat?: string;
  pick?: boolean;
}) {
  const prefs = useCatPrefs();
  const [open, setOpen] = useState(false);
  const s = CATS.styles.find((x) => x.id === (style ?? prefs.style)) ?? CATS.styles[0];
  const pal = CATS.palettes.find((x) => x.id === (color ?? prefs.color)) ?? CATS.palettes[0];
  const colors: Record<string, string> = { ...CATS.fixed, P: pal.P, L: pal.L, D: pal.D, O: pal.O };
  const emo = emotion ?? prefs.emotion ?? "normal";
  const face = emo !== "normal" ? s.faces?.[emo] : undefined;
  const erased = new Set((face ?? []).filter(([, , c]) => c === "-").map(([x, y]) => `${x},${y}`));
  const hatDef = CATS.hats?.find((h) => h.id === (hat ?? prefs.hat ?? "none"));
  const hatMap = hatDef?.map ?? [];

  const w = s.map[0].length;
  // Шапка может выступать над картой — сдвигаем всё вниз на её высоту.
  const [cx, top] = s.head ?? [Math.floor(w / 2), 0];
  const hx = cx - Math.floor((hatMap[0]?.length ?? 0) / 2);
  const hy = top - hatMap.length + 1;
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

  if (!pick) return svg;
  return (
    <>
      <button className="cat-pick" onClick={() => setOpen(true)} title="Эмоция и шапка">
        {svg}
      </button>
      {open && createPortal(<PetPicker onClose={() => setOpen(false)} />, document.body)}
    </>
  );
}

/** Окно выбора эмоции и шапки питомца. */
function PetPicker({ onClose }: { onClose: () => void }) {
  const prefs = useCatPrefs();
  const emo = prefs.emotion ?? "normal";
  const hat = prefs.hat ?? "none";
  const style = CATS.styles.find((x) => x.id === prefs.style) ?? CATS.styles[0];
  const moods = style.moods ?? CATS.emotions;
  return (
    <div className="modal-bg" onClick={onClose}>
      <div className="modal pet-picker" onClick={(e) => e.stopPropagation()}>
        <div className="pet-big">
          <Cat size={150} />
        </div>
        <h3>Эмоция</h3>
        {moods.length > 1 ? (
          <div className="pet-grid">
            {moods.map((e) => (
              <button key={e.id} className={"pet-opt" + (emo === e.id ? " on" : "")} onClick={() => setCatPrefs({ emotion: e.id })}>
                <Cat size={56} emotion={e.id} hat="none" />
                <span>{e.name}</span>
              </button>
            ))}
          </div>
        ) : (
          <p className="muted small">У этого питомца нет эмоций.</p>
        )}
        <h3>Шапка</h3>
        <div className="pet-grid">
          {CATS.hats.map((h) => (
            <button key={h.id} className={"pet-opt" + (hat === h.id ? " on" : "")} onClick={() => setCatPrefs({ hat: h.id })}>
              <Cat size={56} hat={h.id} emotion="normal" />
              <span>{h.name}</span>
            </button>
          ))}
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
