import { CATS, useCatPrefs } from "./catPrefs";

/**
 * Пиксельный котик. Стиль и цвет — из настроек (или явно переданные).
 * Карты пикселей и палитры — в shared/cats.json; глаза — отдельным слоем, чтобы котик моргал.
 */
export function Cat({ size = 72, style, color }: { size?: number; style?: string; color?: string }) {
  const prefs = useCatPrefs();
  const s = CATS.styles.find((x) => x.id === (style ?? prefs.style)) ?? CATS.styles[0];
  const pal = CATS.palettes.find((x) => x.id === (color ?? prefs.color)) ?? CATS.palettes[0];
  const colors: Record<string, string> = { ...CATS.fixed, P: pal.P, L: pal.L, D: pal.D, O: pal.O };
  const w = s.map[0].length;
  const h = s.map.length;

  return (
    <svg className="pixel-cat" width={size} height={(size * h) / w} viewBox={`0 0 ${w} ${h}`} shapeRendering="crispEdges" aria-hidden>
      {s.map.flatMap((row, y) =>
        [...row].map((c, x) => (colors[c] ? <rect key={`${x}-${y}`} x={x} y={y} width={1} height={1} fill={colors[c]} /> : null)),
      )}
      {s.eyes.length > 0 && (
        <>
          <g className="pixel-cat-eyes">
            {s.eyes.map(([x, y, c]) => (
              <rect key={`o${x}-${y}`} x={x} y={y} width={1} height={1} fill={colors[c]} />
            ))}
          </g>
          <g className="pixel-cat-blink">
            {s.blink.map(([x, y]) => (
              <rect key={`c${x}-${y}`} x={x} y={y} width={1} height={1} fill={colors.E} />
            ))}
          </g>
        </>
      )}
    </svg>
  );
}
